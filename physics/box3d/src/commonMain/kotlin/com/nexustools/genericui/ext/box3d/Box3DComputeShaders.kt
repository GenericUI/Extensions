package com.nexustools.genericui.ext.box3d

/**
 * GLSL 450 compute shader sources for the 6-pass Box3D Vulkan Compute pipeline:
 * 1. `integrate_forces_aabb`
 * 2. `broadphase` (shared-memory tiled 3D AABB + Morton code overlap)
 * 3. `narrowphase` (Sphere-Sphere, Sphere-OBB, 15-axis OBB-OBB SAT + clipping, Capsule)
 * 4. `solve_velocity` (lock-free atomicMax graph coloring + 3D rotational/Coulomb impulse solver)
 * 5. `integrate_positions` (linear + quaternion angular velocity integration)
 * 6. `solve_position_and_export` (Baumgarte positional/rotational correction + pose export)
 */
object Box3DComputeShaders {

    private const val COMMON_STRUCTS: String = """
        struct GpuBody3D {
            float posX; float posY; float posZ; float invMass;
            float quatX; float quatY; float quatZ; float quatW;
            float velX; float velY; float velZ; float linearDamping;
            float angVelX; float angVelY; float angVelZ; float angularDamping;
            float forceX; float forceY; float forceZ; float gravityScale;
            float torqueX; float torqueY; float torqueZ; float pad0;
            float invIX; float invIY; float invIZ; float pad1;
        };

        struct GpuCollider3D {
            uint bodyIdx; uint shapeType; uint collisionGroups; uint solverGroups;
            uint isSensor; uint mortonCode; uint pad0; uint pad1;
            float localPosX; float localPosY; float localPosZ; float friction;
            float localQuatX; float localQuatY; float localQuatZ; float localQuatW;
            float extX; float extY; float extZ; float restitution;
            float aabbMinX; float aabbMinY; float aabbMinZ; float pad2;
            float aabbMaxX; float aabbMaxY; float aabbMaxZ; float pad3;
        };

        struct GpuContactPt3D {
            float worldX; float worldY; float worldZ; float depth;
            float normalImpulse; float tangentImp1; float tangentImp2; float localAX;
            float localAY; float localAZ; float localBX; float localBY;
            float localBZ; float pad0; float pad1; float pad2;
        };

        struct GpuManifold3D {
            uint bodyA; uint bodyB; uint colA; uint colB;
            float normalX; float normalY; float normalZ; float friction;
            float restitution; uint pointCount; uint color; uint prio;
            float t1X; float t1Y; float t1Z; float padT1;
            float t2X; float t2Y; float t2Z; float padT2;
            GpuContactPt3D pts[4];
        };
    """

    private const val QUAT_HELPERS: String = """
        vec4 quatMul(vec4 q1, vec4 q2) {
            return vec4(
                q1.w * q2.x + q1.x * q2.w + q1.y * q2.z - q1.z * q2.y,
                q1.w * q2.y - q1.x * q2.z + q1.y * q2.w + q1.z * q2.x,
                q1.w * q2.z + q1.x * q2.y - q1.y * q2.x + q1.z * q2.w,
                q1.w * q2.w - q1.x * q2.x - q1.y * q2.y - q1.z * q2.z
            );
        }

        vec4 quatNorm(vec4 q) {
            float len = length(q);
            return (len > 1e-6) ? (q / len) : vec4(0.0, 0.0, 0.0, 1.0);
        }

        vec3 quatRotate(vec4 q, vec3 v) {
            float ix =  q.w * v.x + q.y * v.z - q.z * v.y;
            float iy =  q.w * v.y + q.z * v.x - q.x * v.z;
            float iz =  q.w * v.z + q.x * v.y - q.y * v.x;
            float iw = -q.x * v.x - q.y * v.y - q.z * v.z;
            return vec3(
                ix * q.w + iw * -q.x + iy * -q.z - iz * -q.y,
                iy * q.w + iw * -q.y + iz * -q.x - ix * -q.z,
                iz * q.w + iw * -q.z + ix * -q.y - iy * -q.x
            );
        }

        vec3 quatInvRotate(vec4 q, vec3 v) {
            return quatRotate(vec4(-q.x, -q.y, -q.z, q.w), v);
        }

        vec3 applyWorldInvI(GpuBody3D b, uint flags, vec3 worldV) {
            if ((flags & 3u) != 2u) return vec3(0.0);
            vec4 q = vec4(b.quatX, b.quatY, b.quatZ, b.quatW);
            vec3 local = quatInvRotate(q, worldV);
            vec3 scaled = vec3(
                ((flags & 64u) != 0u) ? 0.0 : local.x * b.invIX,
                ((flags & 128u) != 0u) ? 0.0 : local.y * b.invIY,
                ((flags & 256u) != 0u) ? 0.0 : local.z * b.invIZ
            );
            return quatRotate(q, scaled);
        }
    """

    const val INTEGRATE_FORCES_AABB_GLSL: String = """
        #version 450
        layout(local_size_x = 64) in;
        $COMMON_STRUCTS
        $QUAT_HELPERS
        layout(std430, set = 0, binding = 0) buffer Bodies { GpuBody3D bodies[]; };
        layout(std430, set = 0, binding = 1) readonly buffer BodyFlags { uint bodyFlags[]; };
        layout(std430, set = 0, binding = 2) buffer Colliders { GpuCollider3D colliders[]; };
        layout(std430, set = 0, binding = 3) buffer Pairs { uint pairCount; uint pPad0; uint pPad1; uint pPad2; uvec2 pairs[]; };
        layout(std430, set = 0, binding = 4) buffer Manifolds { uint manifoldCount; uint mPad0; uint mPad1; uint mPad2; GpuManifold3D manifolds[]; };
        layout(push_constant) uniform Params {
            float dt;
            float gx;
            float gy;
            float gz;
            uint bodyCount;
            uint colliderCount;
            uint param0;
            uint param1;
        };

        uint expandBits3D(uint v) {
            v = min(v, 1023u);
            v = (v | (v << 16u)) & 0x030000FFu;
            v = (v | (v << 8u))  & 0x0300F00Fu;
            v = (v | (v << 4u))  & 0x030C30C3u;
            v = (v | (v << 2u))  & 0x09249249u;
            return v;
        }

        uint encodeMorton3D(vec3 p) {
            vec3 n = clamp((p + vec3(500.0)) * 0.001, vec3(0.0), vec3(1.0));
            uint ix = expandBits3D(uint(n.x * 1023.0));
            uint iy = expandBits3D(uint(n.y * 1023.0));
            uint iz = expandBits3D(uint(n.z * 1023.0));
            return (iz << 2u) | (iy << 1u) | ix;
        }

        void main() {
            uint i = gl_GlobalInvocationID.x;
            if (i == 0u) {
                pairCount = 0u;
                manifoldCount = 0u;
            }
            if (i < bodyCount) {
                uint flags = bodyFlags[i];
                uint bType = flags & 3u;
                bool awake = (flags & 4u) != 0u;
                if (awake && bType == 2u) {
                    GpuBody3D b = bodies[i];
                    if ((flags & 8u) == 0u) b.velX += (gx * b.gravityScale + b.forceX * b.invMass) * dt;
                    if ((flags & 16u) == 0u) b.velY += (gy * b.gravityScale + b.forceY * b.invMass) * dt;
                    if ((flags & 32u) == 0u) b.velZ += (gz * b.gravityScale + b.forceZ * b.invMass) * dt;

                    vec3 dOmega = applyWorldInvI(b, flags, vec3(b.torqueX, b.torqueY, b.torqueZ) * dt);
                    if ((flags & 64u) == 0u) b.angVelX += dOmega.x;
                    if ((flags & 128u) == 0u) b.angVelY += dOmega.y;
                    if ((flags & 256u) == 0u) b.angVelZ += dOmega.z;

                    float linD = 1.0 / (1.0 + dt * b.linearDamping);
                    float angD = 1.0 / (1.0 + dt * b.angularDamping);
                    b.velX *= linD; b.velY *= linD; b.velZ *= linD;
                    b.angVelX *= angD; b.angVelY *= angD; b.angVelZ *= angD;
                    if ((flags & 8u) != 0u) b.velX = 0.0;
                    if ((flags & 16u) != 0u) b.velY = 0.0;
                    if ((flags & 32u) != 0u) b.velZ = 0.0;
                    if ((flags & 64u) != 0u) b.angVelX = 0.0;
                    if ((flags & 128u) != 0u) b.angVelY = 0.0;
                    if ((flags & 256u) != 0u) b.angVelZ = 0.0;
                    bodies[i] = b;
                }
            }
            if (i < colliderCount) {
                GpuCollider3D c = colliders[i];
                GpuBody3D b = bodies[c.bodyIdx];
                vec4 bq = vec4(b.quatX, b.quatY, b.quatZ, b.quatW);
                vec4 lq = vec4(c.localQuatX, c.localQuatY, c.localQuatZ, c.localQuatW);
                vec3 wp = vec3(b.posX, b.posY, b.posZ) + quatRotate(bq, vec3(c.localPosX, c.localPosY, c.localPosZ));
                vec4 wq = quatNorm(quatMul(bq, lq));

                vec3 minV;
                vec3 maxV;
                if (c.shapeType == 1u) { // SPHERE
                    float r = c.extX;
                    minV = wp - vec3(r);
                    maxV = wp + vec3(r);
                } else if (c.shapeType == 2u) { // CAPSULE
                    float hh = c.extY;
                    float r = c.extX;
                    vec3 top = wp + quatRotate(wq, vec3(0.0, hh, 0.0));
                    vec3 bot = wp - quatRotate(wq, vec3(0.0, hh, 0.0));
                    minV = min(top, bot) - vec3(r);
                    maxV = max(top, bot) + vec3(r);
                } else { // BOX or CYLINDER
                    vec3 ax0 = abs(quatRotate(wq, vec3(1.0, 0.0, 0.0)));
                    vec3 ax1 = abs(quatRotate(wq, vec3(0.0, 1.0, 0.0)));
                    vec3 ax2 = abs(quatRotate(wq, vec3(0.0, 0.0, 1.0)));
                    vec3 ext = (c.shapeType == 3u) ? vec3(c.extX, c.extY, c.extX) : vec3(c.extX, c.extY, c.extZ);
                    vec3 worldExt = ax0 * ext.x + ax1 * ext.y + ax2 * ext.z;
                    minV = wp - worldExt;
                    maxV = wp + worldExt;
                }
                c.aabbMinX = minV.x; c.aabbMinY = minV.y; c.aabbMinZ = minV.z;
                c.aabbMaxX = maxV.x; c.aabbMaxY = maxV.y; c.aabbMaxZ = maxV.z;
                c.mortonCode = encodeMorton3D(wp);
                colliders[i] = c;
            }
        }
    """

    const val BROADPHASE_GLSL: String = """
        #version 450
        layout(local_size_x = 64) in;
        $COMMON_STRUCTS
        layout(std430, set = 0, binding = 1) readonly buffer BodyFlags { uint bodyFlags[]; };
        layout(std430, set = 0, binding = 2) readonly buffer Colliders { GpuCollider3D colliders[]; };
        layout(std430, set = 0, binding = 3) buffer Pairs { uint pairCount; uint pPad0; uint pPad1; uint pPad2; uvec2 pairs[]; };
        layout(push_constant) uniform Params {
            float dt; float gx; float gy; float gz;
            uint bodyCount; uint colliderCount; uint maxPairs; uint param1;
        };

        shared float shMinX[64]; shared float shMinY[64]; shared float shMinZ[64];
        shared float shMaxX[64]; shared float shMaxY[64]; shared float shMaxZ[64];
        shared uint shBodyIdx[64]; shared uint shType[64];
        shared uint shColGrp[64]; shared uint shSolGrp[64];

        void main() {
            uint i = gl_GlobalInvocationID.x;
            uint localIdx = gl_LocalInvocationID.x;
            bool validA = i < colliderCount;

            uint bA = 0u; uint typeA = 0u; uint cgA = 0u; uint sgA = 0u;
            vec3 minA = vec3(0.0); vec3 maxA = vec3(0.0);
            if (validA) {
                GpuCollider3D cA = colliders[i];
                bA = cA.bodyIdx;
                typeA = bodyFlags[bA] & 3u;
                cgA = cA.collisionGroups;
                sgA = cA.solverGroups;
                minA = vec3(cA.aabbMinX, cA.aabbMinY, cA.aabbMinZ);
                maxA = vec3(cA.aabbMaxX, cA.aabbMaxY, cA.aabbMaxZ);
            }

            uint numTiles = (colliderCount + 63u) / 64u;
            for (uint tile = 0u; tile < numTiles; tile++) {
                uint j = tile * 64u + localIdx;
                if (j < colliderCount) {
                    GpuCollider3D cB = colliders[j];
                    shMinX[localIdx] = cB.aabbMinX; shMinY[localIdx] = cB.aabbMinY; shMinZ[localIdx] = cB.aabbMinZ;
                    shMaxX[localIdx] = cB.aabbMaxX; shMaxY[localIdx] = cB.aabbMaxY; shMaxZ[localIdx] = cB.aabbMaxZ;
                    shBodyIdx[localIdx] = cB.bodyIdx;
                    shType[localIdx] = bodyFlags[cB.bodyIdx] & 3u;
                    shColGrp[localIdx] = cB.collisionGroups;
                    shSolGrp[localIdx] = cB.solverGroups;
                }
                barrier();

                if (validA) {
                    uint tileEnd = min(64u, colliderCount - tile * 64u);
                    for (uint k = 0u; k < tileEnd; k++) {
                        uint jGlobal = tile * 64u + k;
                        if (jGlobal <= i) continue;
                        if (bA == shBodyIdx[k]) continue;
                        if (typeA == 0u && shType[k] == 0u) continue;
                        if ((cgA & shSolGrp[k]) == 0u && (shColGrp[k] & sgA) == 0u) continue;
                        if (maxA.x < shMinX[k] || minA.x > shMaxX[k] ||
                            maxA.y < shMinY[k] || minA.y > shMaxY[k] ||
                            maxA.z < shMinZ[k] || minA.z > shMaxZ[k]) continue;

                        uint outIdx = atomicAdd(pairCount, 1u);
                        if (outIdx < maxPairs) {
                            pairs[outIdx] = uvec2(i, jGlobal);
                        }
                    }
                }
                barrier();
            }
        }
    """

    const val NARROWPHASE_GLSL: String = """
        #version 450
        layout(local_size_x = 64) in;
        $COMMON_STRUCTS
        $QUAT_HELPERS
        layout(std430, set = 0, binding = 0) readonly buffer Bodies { GpuBody3D bodies[]; };
        layout(std430, set = 0, binding = 2) readonly buffer Colliders { GpuCollider3D colliders[]; };
        layout(std430, set = 0, binding = 3) readonly buffer Pairs { uint pairCount; uint pPad0; uint pPad1; uint pPad2; uvec2 pairs[]; };
        layout(std430, set = 0, binding = 4) buffer Manifolds { uint manifoldCount; uint mPad0; uint mPad1; uint mPad2; GpuManifold3D manifolds[]; };
        layout(push_constant) uniform Params {
            float dt; float gx; float gy; float gz;
            uint bodyCount; uint colliderCount; uint maxPairs; uint maxManifolds;
        };

        uint hashPair(uint idx, uint a, uint b) {
            uint h = idx * 747796405u + a * 2891336453u + b * 277803737u + 1u;
            h = ((h >> ((h >> 28u) + 4u)) ^ h) * 277803737u;
            h = (h >> 22u) ^ h;
            uint low = (idx + 1u) & 0xFFFFFu;
            return ((h & 0x7FFu) << 20u) | low;
        }

        void closestPtsSegments(vec3 p0, vec3 p1, vec3 q0, vec3 q1, out vec3 cA, out vec3 cB) {
            vec3 d1 = p1 - p0;
            vec3 d2 = q1 - q0;
            vec3 r = p0 - q0;
            float a = dot(d1, d1);
            float e = dot(d2, d2);
            float f = dot(d2, r);
            float s = 0.0; float t = 0.0;
            if (a <= 1e-8 && e <= 1e-8) { cA = p0; cB = q0; return; }
            if (a <= 1e-8) { t = clamp(f / e, 0.0, 1.0); }
            else {
                float c = dot(d1, r);
                if (e <= 1e-8) { s = clamp(-c / a, 0.0, 1.0); }
                else {
                    float b = dot(d1, d2);
                    float denom = a * e - b * b;
                    s = (denom != 0.0) ? clamp((b * f - c * e) / denom, 0.0, 1.0) : 0.0;
                    t = (b * s + f) / e;
                    if (t < 0.0) { t = 0.0; s = clamp(-c / a, 0.0, 1.0); }
                    else if (t > 1.0) { t = 1.0; s = clamp((b - c) / a, 0.0, 1.0); }
                }
            }
            cA = p0 + d1 * s;
            cB = q0 + d2 * t;
        }

        int clipPolyPlane(vec3 polyIn[8], int countIn, vec3 n, float off, out vec3 polyOut[8]) {
            int outCnt = 0;
            if (countIn <= 0) return 0;
            vec3 prev = polyIn[countIn - 1];
            float prevD = dot(n, prev) - off;
            for (int idx = 0; idx < countIn; idx++) {
                vec3 curr = polyIn[idx];
                float currD = dot(n, curr) - off;
                if (currD <= 0.0) {
                    if (prevD > 0.0 && outCnt < 8) {
                        float t = prevD / (prevD - currD);
                        polyOut[outCnt++] = prev + (curr - prev) * t;
                    }
                    if (outCnt < 8) polyOut[outCnt++] = curr;
                } else if (prevD <= 0.0 && outCnt < 8) {
                    float t = prevD / (prevD - currD);
                    polyOut[outCnt++] = prev + (curr - prev) * t;
                }
                prev = curr;
                prevD = currD;
            }
            return outCnt;
        }

        void addContactPt(inout GpuManifold3D m, vec3 pA, vec3 pB, float depth, vec3 bpA, vec4 bqA, vec3 bpB, vec4 bqB) {
            if (m.pointCount >= 4u) return;
            uint idx = m.pointCount++;
            vec3 mid = 0.5 * (pA + pB);
            vec3 la = quatInvRotate(bqA, pA - bpA);
            vec3 lb = quatInvRotate(bqB, pB - bpB);
            m.pts[idx].worldX = mid.x; m.pts[idx].worldY = mid.y; m.pts[idx].worldZ = mid.z;
            m.pts[idx].depth = depth;
            m.pts[idx].normalImpulse = 0.0; m.pts[idx].tangentImp1 = 0.0; m.pts[idx].tangentImp2 = 0.0;
            m.pts[idx].localAX = la.x; m.pts[idx].localAY = la.y; m.pts[idx].localAZ = la.z;
            m.pts[idx].localBX = lb.x; m.pts[idx].localBY = lb.y; m.pts[idx].localBZ = lb.z;
            m.pts[idx].pad0 = 0.0; m.pts[idx].pad1 = 0.0; m.pts[idx].pad2 = 0.0;
        }

        void main() {
            uint pIdx = gl_GlobalInvocationID.x;
            uint totalPairs = min(pairCount, maxPairs);
            if (pIdx >= totalPairs) return;

            uvec2 pair = pairs[pIdx];
            GpuCollider3D cA = colliders[pair.x];
            GpuCollider3D cB = colliders[pair.y];
            if (cA.isSensor != 0u || cB.isSensor != 0u) return;

            GpuBody3D bA = bodies[cA.bodyIdx];
            GpuBody3D bB = bodies[cB.bodyIdx];
            vec3 bpA = vec3(bA.posX, bA.posY, bA.posZ);
            vec4 bqA = vec4(bA.quatX, bA.quatY, bA.quatZ, bA.quatW);
            vec3 bpB = vec3(bB.posX, bB.posY, bB.posZ);
            vec4 bqB = vec4(bB.quatX, bB.quatY, bB.quatZ, bB.quatW);

            vec3 wpA = bpA + quatRotate(bqA, vec3(cA.localPosX, cA.localPosY, cA.localPosZ));
            vec4 wqA = quatNorm(quatMul(bqA, vec4(cA.localQuatX, cA.localQuatY, cA.localQuatZ, cA.localQuatW)));
            vec3 wpB = bpB + quatRotate(bqB, vec3(cB.localPosX, cB.localPosY, cB.localPosZ));
            vec4 wqB = quatNorm(quatMul(bqB, vec4(cB.localQuatX, cB.localQuatY, cB.localQuatZ, cB.localQuatW)));

            GpuManifold3D m;
            m.bodyA = cA.bodyIdx; m.bodyB = cB.bodyIdx;
            m.colA = pair.x; m.colB = pair.y;
            m.friction = sqrt(cA.friction * cB.friction);
            m.restitution = max(cA.restitution, cB.restitution);
            m.pointCount = 0u;
            m.color = 0xFFFFFFFFu;
            uint prioKey = ((pair.x & 0x7FFFu) << 15u) | (pair.y & 0x7FFFu);
            m.prio = 0x7FFFFFFFu - prioKey;
            m.padT1 = 0.0; m.padT2 = 0.0;

            vec3 normal = vec3(0.0, 1.0, 0.0);
            uint tA = cA.shapeType;
            uint tB = cB.shapeType;

            if (tA == 1u && tB == 1u) { // SPHERE-SPHERE
                vec3 d = wpB - wpA;
                float distSq = dot(d, d);
                float rSum = cA.extX + cB.extX;
                if (distSq >= rSum * rSum) return;
                float dist = sqrt(distSq);
                normal = (dist > 1e-6) ? (d / dist) : vec3(0.0, 1.0, 0.0);
                float depth = rSum - dist;
                addContactPt(m, wpA + normal * cA.extX, wpB - normal * cB.extX, depth, bpA, bqA, bpB, bqB);
            } else if ((tA == 1u && tB == 0u) || (tA == 0u && tB == 1u)) { // SPHERE-BOX
                bool flip = (tA == 0u);
                vec3 sPos = flip ? wpB : wpA;
                float sRad = flip ? cB.extX : cA.extX;
                vec3 boxPos = flip ? wpA : wpB;
                vec4 boxQ = flip ? wqA : wqB;
                vec3 boxExt = flip ? vec3(cA.extX, cA.extY, cA.extZ) : vec3(cB.extX, cB.extY, cB.extZ);

                vec3 localC = quatInvRotate(boxQ, sPos - boxPos);
                vec3 clamped = clamp(localC, -boxExt, boxExt);
                vec3 diffL = localC - clamped;
                float distSq = dot(diffL, diffL);
                if (distSq >= sRad * sRad) return;

                vec3 nBoxToSph;
                vec3 closestW;
                float depth;
                if (distSq > 1e-10) {
                    float dist = sqrt(distSq);
                    nBoxToSph = normalize(quatRotate(boxQ, diffL / dist));
                    closestW = boxPos + quatRotate(boxQ, clamped);
                    depth = sRad - dist;
                } else {
                    float dx = boxExt.x - abs(localC.x);
                    float dy = boxExt.y - abs(localC.y);
                    float dz = boxExt.z - abs(localC.z);
                    vec3 lN;
                    vec3 fPos = localC;
                    if (dx <= dy && dx <= dz) {
                        float sx = (localC.x >= 0.0) ? 1.0 : -1.0;
                        lN = vec3(sx, 0.0, 0.0); fPos.x = sx * boxExt.x; depth = sRad + dx;
                    } else if (dy <= dx && dy <= dz) {
                        float sy = (localC.y >= 0.0) ? 1.0 : -1.0;
                        lN = vec3(0.0, sy, 0.0); fPos.y = sy * boxExt.y; depth = sRad + dy;
                    } else {
                        float sz = (localC.z >= 0.0) ? 1.0 : -1.0;
                        lN = vec3(0.0, 0.0, sz); fPos.z = sz * boxExt.z; depth = sRad + dz;
                    }
                    nBoxToSph = normalize(quatRotate(boxQ, lN));
                    closestW = boxPos + quatRotate(boxQ, fPos);
                }
                vec3 ptS = sPos - nBoxToSph * sRad;
                normal = flip ? nBoxToSph : -nBoxToSph;
                if (flip) addContactPt(m, closestW, ptS, depth, bpA, bqA, bpB, bqB);
                else addContactPt(m, ptS, closestW, depth, bpA, bqA, bpB, bqB);
            } else if (tA == 0u && tB == 0u) { // BOX-BOX 15-axis SAT
                vec3 axA[3];
                axA[0] = normalize(quatRotate(wqA, vec3(1.0, 0.0, 0.0)));
                axA[1] = normalize(quatRotate(wqA, vec3(0.0, 1.0, 0.0)));
                axA[2] = normalize(quatRotate(wqA, vec3(0.0, 0.0, 1.0)));
                vec3 axB[3];
                axB[0] = normalize(quatRotate(wqB, vec3(1.0, 0.0, 0.0)));
                axB[1] = normalize(quatRotate(wqB, vec3(0.0, 1.0, 0.0)));
                axB[2] = normalize(quatRotate(wqB, vec3(0.0, 0.0, 1.0)));
                float eA[3]; eA[0] = cA.extX; eA[1] = cA.extY; eA[2] = cA.extZ;
                float eB[3]; eB[0] = cB.extX; eB[1] = cB.extY; eB[2] = cB.extZ;
                vec3 t = wpB - wpA;

                float minPen = 1e20;
                int bestIdx = -1;
                vec3 bestAxis = vec3(0.0, 1.0, 0.0);

                for (int idx = 0; idx < 15; idx++) {
                    vec3 cand;
                    float bias = 1.0;
                    float addBias = 0.0;
                    if (idx < 3) {
                        cand = axA[idx];
                    } else if (idx < 6) {
                        cand = axB[idx - 3];
                        addBias = 1e-4;
                    } else {
                        int eIdx = idx - 6;
                        cand = cross(axA[eIdx / 3], axB[eIdx % 3]);
                        bias = 1.01;
                        addBias = 1e-4;
                    }
                    float lenSq = dot(cand, cand);
                    if (lenSq < 1e-8) continue;
                    vec3 n = cand / sqrt(lenSq);
                    float rA = eA[0] * abs(dot(n, axA[0])) + eA[1] * abs(dot(n, axA[1])) + eA[2] * abs(dot(n, axA[2]));
                    float rB = eB[0] * abs(dot(n, axB[0])) + eB[1] * abs(dot(n, axB[1])) + eB[2] * abs(dot(n, axB[2]));
                    float pen = (rA + rB) - abs(dot(t, n));
                    if (pen <= 0.0) return;
                    if (pen * bias + addBias < minPen) {
                        minPen = pen;
                        bestIdx = idx;
                        bestAxis = (dot(t, n) >= 0.0) ? n : -n;
                    }
                }
                if (bestIdx < 0) return;
                normal = bestAxis;

                if (bestIdx < 6) {
                    bool refIsA = (bestIdx < 3);
                    vec3 refC = refIsA ? wpA : wpB;
                    vec3 incC = refIsA ? wpB : wpA;
                    vec3 refAx[3]; vec3 incAx[3];
                    float refE[3]; float incE[3];
                    for (int k = 0; k < 3; k++) {
                        refAx[k] = refIsA ? axA[k] : axB[k];
                        incAx[k] = refIsA ? axB[k] : axA[k];
                        refE[k] = refIsA ? eA[k] : eB[k];
                        incE[k] = refIsA ? eB[k] : eA[k];
                    }
                    int refLocal = refIsA ? bestIdx : (bestIdx - 3);
                    vec3 refN = refIsA ? bestAxis : -bestAxis;
                    int uIdx = (refLocal + 1) % 3;
                    int vIdx = (refLocal + 2) % 3;
                    vec3 refFC = refC + refN * refE[refLocal];

                    int incFace = 0; float incSign = 1.0; float maxAD = -1.0;
                    for (int k = 0; k < 3; k++) {
                        float d = dot(incAx[k], refN);
                        if (abs(d) > maxAD) {
                            maxAD = abs(d); incFace = k; incSign = (d > 0.0) ? -1.0 : 1.0;
                        }
                    }
                    int iU = (incFace + 1) % 3;
                    int iV = (incFace + 2) % 3;
                    vec3 incFC = incC + incAx[incFace] * (incSign * incE[incFace]);
                    vec3 incU = incAx[iU] * incE[iU];
                    vec3 incV = incAx[iV] * incE[iV];

                    vec3 pA_arr[8]; vec3 pB_arr[8];
                    pA_arr[0] = incFC - incU - incV;
                    pA_arr[1] = incFC + incU - incV;
                    pA_arr[2] = incFC + incU + incV;
                    pA_arr[3] = incFC - incU + incV;
                    int cnt = 4;

                    const float sideEps = 1e-4;
                    cnt = clipPolyPlane(pA_arr, cnt,  refAx[uIdx], dot(refFC,  refAx[uIdx]) + refE[uIdx] + sideEps, pB_arr);
                    cnt = clipPolyPlane(pB_arr, cnt, -refAx[uIdx], dot(refFC, -refAx[uIdx]) + refE[uIdx] + sideEps, pA_arr);
                    cnt = clipPolyPlane(pA_arr, cnt,  refAx[vIdx], dot(refFC,  refAx[vIdx]) + refE[vIdx] + sideEps, pB_arr);
                    cnt = clipPolyPlane(pB_arr, cnt, -refAx[vIdx], dot(refFC, -refAx[vIdx]) + refE[vIdx] + sideEps, pA_arr);

                    float refD = dot(refFC, refN);
                    vec3 keptPt[8];
                    vec3 keptRef[8];
                    float keptDepth[8];
                    int keptCnt = 0;
                    for (int k = 0; k < cnt; k++) {
                        vec3 pt = pA_arr[k];
                        float sep = dot(pt, refN) - refD;
                        if (sep <= 1e-4) {
                            bool dup = false;
                            for (int e = 0; e < keptCnt; e++) {
                                vec3 diff = pt - keptPt[e];
                                if (dot(diff, diff) < 1e-4) {
                                    dup = true;
                                    break;
                                }
                            }
                            if (dup || keptCnt >= 8) continue;
                            keptPt[keptCnt] = pt;
                            keptRef[keptCnt] = pt - refN * sep;
                            keptDepth[keptCnt] = max(0.0, -sep);
                            keptCnt++;
                        }
                    }
                    if (keptCnt <= 4) {
                        for (int k = 0; k < keptCnt; k++) {
                            if (refIsA) addContactPt(m, keptRef[k], keptPt[k], keptDepth[k], bpA, bqA, bpB, bqB);
                            else addContactPt(m, keptPt[k], keptRef[k], keptDepth[k], bpA, bqA, bpB, bqB);
                        }
                    } else {
                        int idxs[4];
                        idxs[0] = 0;
                        idxs[1] = keptCnt / 4;
                        idxs[2] = keptCnt / 2;
                        idxs[3] = (3 * keptCnt) / 4;
                        for (int s = 0; s < 4; s++) {
                            int k = idxs[s];
                            if (refIsA) addContactPt(m, keptRef[k], keptPt[k], keptDepth[k], bpA, bqA, bpB, bqB);
                            else addContactPt(m, keptPt[k], keptRef[k], keptDepth[k], bpA, bqA, bpB, bqB);
                        }
                    }
                    if (m.pointCount == 0u) {
                        addContactPt(m, wpA + bestAxis * minPen, wpB, minPen, bpA, bqA, bpB, bqB);
                    }
                } else {
                    int eIdx = bestIdx - 6;
                    int aE = eIdx / 3;
                    int bE = eIdx % 3;
                    vec3 pA_c = wpA;
                    vec3 pB_c = wpB;
                    for (int k = 0; k < 3; k++) {
                        if (k != aE) pA_c += axA[k] * (((dot(axA[k], bestAxis) >= 0.0) ? 1.0 : -1.0) * eA[k]);
                        if (k != bE) pB_c += axB[k] * (((dot(axB[k], -bestAxis) >= 0.0) ? 1.0 : -1.0) * eB[k]);
                    }
                    vec3 c1; vec3 c2;
                    closestPtsSegments(pA_c - axA[aE] * eA[aE], pA_c + axA[aE] * eA[aE],
                                       pB_c - axB[bE] * eB[bE], pB_c + axB[bE] * eB[bE], c1, c2);
                    addContactPt(m, c1, c2, minPen, bpA, bqA, bpB, bqB);
                }
            } else if ((tA == 2u && tB == 1u) || (tA == 1u && tB == 2u)) { // CAPSULE-SPHERE
                bool flip = (tA == 1u);
                vec3 capP = flip ? wpB : wpA; vec4 capQ = flip ? wqB : wqA;
                float capR = flip ? cB.extX : cA.extX; float capHH = flip ? cB.extY : cA.extY;
                vec3 sphP = flip ? wpA : wpB; float sphR = flip ? cA.extX : cB.extX;
                vec3 a0 = capP - quatRotate(capQ, vec3(0.0, capHH, 0.0));
                vec3 a1 = capP + quatRotate(capQ, vec3(0.0, capHH, 0.0));
                vec3 seg = a1 - a0;
                float l2 = dot(seg, seg);
                float u = (l2 > 1e-10) ? clamp(dot(sphP - a0, seg) / l2, 0.0, 1.0) : 0.5;
                vec3 closest = a0 + seg * u;
                vec3 d = sphP - closest;
                float distSq = dot(d, d);
                float rSum = capR + sphR;
                if (distSq >= rSum * rSum) return;
                float dist = sqrt(distSq);
                vec3 nC2S = (dist > 1e-6) ? (d / dist) : vec3(0.0, 1.0, 0.0);
                float depth = rSum - dist;
                vec3 ptC = closest + nC2S * capR;
                vec3 ptS = sphP - nC2S * sphR;
                normal = flip ? -nC2S : nC2S;
                if (flip) addContactPt(m, ptS, ptC, depth, bpA, bqA, bpB, bqB);
                else addContactPt(m, ptC, ptS, depth, bpA, bqA, bpB, bqB);
            } else {
                // Capsule-Capsule / Cylinder / OBB fallback using AABB overlap normal
                vec3 minA = vec3(cA.aabbMinX, cA.aabbMinY, cA.aabbMinZ);
                vec3 maxA = vec3(cA.aabbMaxX, cA.aabbMaxY, cA.aabbMaxZ);
                vec3 minB = vec3(cB.aabbMinX, cB.aabbMinY, cB.aabbMinZ);
                vec3 maxB = vec3(cB.aabbMaxX, cB.aabbMaxY, cB.aabbMaxZ);
                float ox = min(maxA.x, maxB.x) - max(minA.x, minB.x);
                float oy = min(maxA.y, maxB.y) - max(minA.y, minB.y);
                float oz = min(maxA.z, maxB.z) - max(minA.z, minB.z);
                if (ox <= 0.0 || oy <= 0.0 || oz <= 0.0) return;
                float depth;
                if (ox <= oy && ox <= oz) { depth = ox; normal = vec3(wpB.x >= wpA.x ? 1.0 : -1.0, 0.0, 0.0); }
                else if (oy <= ox && oy <= oz) { depth = oy; normal = vec3(0.0, wpB.y >= wpA.y ? 1.0 : -1.0, 0.0); }
                else { depth = oz; normal = vec3(0.0, 0.0, wpB.z >= wpA.z ? 1.0 : -1.0); }
                vec3 mid = 0.25 * (minA + maxA + minB + maxB);
                addContactPt(m, mid + normal * (0.5 * depth), mid - normal * (0.5 * depth), depth, bpA, bqA, bpB, bqB);
            }

            if (m.pointCount > 0u) {
                vec3 ref = (abs(normal.x) < 0.577) ? vec3(1.0, 0.0, 0.0) : vec3(0.0, 1.0, 0.0);
                vec3 t1 = normalize(cross(normal, ref));
                vec3 t2 = normalize(cross(normal, t1));
                m.normalX = normal.x; m.normalY = normal.y; m.normalZ = normal.z;
                m.t1X = t1.x; m.t1Y = t1.y; m.t1Z = t1.z;
                m.t2X = t2.x; m.t2Y = t2.y; m.t2Z = t2.z;
                uint outIdx = atomicAdd(manifoldCount, 1u);
                if (outIdx < maxManifolds) {
                    manifolds[outIdx] = m;
                }
            }
        }
    """

    const val SOLVE_VELOCITY_GLSL: String = """
        #version 450
        layout(local_size_x = 64) in;
        $COMMON_STRUCTS
        $QUAT_HELPERS
        layout(std430, set = 0, binding = 0) buffer Bodies { GpuBody3D bodies[]; };
        layout(std430, set = 0, binding = 1) readonly buffer BodyFlags { uint bodyFlags[]; };
        layout(std430, set = 0, binding = 4) buffer Manifolds { uint manifoldCount; uint mPad0; uint mPad1; uint mPad2; GpuManifold3D manifolds[]; };
        layout(std430, set = 0, binding = 5) buffer Scratch { int scratchInts[]; };
        layout(push_constant) uniform Params {
            float dt; float paramF;
            uint bodyCount; uint maxManifolds;
            uint mode; uint targetColor;
            uint param0; uint param1;
        };

        const float FIXED_SCALE = 65536.0;

        void main() {
            uint i = gl_GlobalInvocationID.x;
            uint mCount = min(manifoldCount, maxManifolds);

            if (mode == 0u) {
                if (i >= mCount) return;
                GpuManifold3D m = manifolds[i];
                if (m.color != 0xFFFFFFFFu) return;
                int prio = int(m.prio);
                if ((bodyFlags[m.bodyA] & 3u) == 2u) atomicMax(scratchInts[m.bodyA * 8u], prio);
                if ((bodyFlags[m.bodyB] & 3u) == 2u) atomicMax(scratchInts[m.bodyB * 8u], prio);
                return;
            }

            if (mode == 1u) {
                if (i >= mCount) return;
                GpuManifold3D m = manifolds[i];
                if (m.color != 0xFFFFFFFFu) return;
                int prio = int(m.prio);
                bool dynA = (bodyFlags[m.bodyA] & 3u) == 2u;
                bool dynB = (bodyFlags[m.bodyB] & 3u) == 2u;
                bool winA = !dynA || (scratchInts[m.bodyA * 8u] == prio);
                bool winB = !dynB || (scratchInts[m.bodyB * 8u] == prio);
                if (winA && winB) manifolds[i].color = targetColor;
                return;
            }

            if (mode == 2u) {
                if (i >= mCount) return;
                GpuManifold3D m = manifolds[i];
                if (m.color != targetColor) return;

                uint fA = bodyFlags[m.bodyA];
                uint fB = bodyFlags[m.bodyB];
                bool dynA = (fA & 3u) == 2u;
                bool dynB = (fB & 3u) == 2u;
                GpuBody3D bA = bodies[m.bodyA];
                GpuBody3D bB = bodies[m.bodyB];
                float invMA = bA.invMass;
                float invMB = bB.invMass;
                vec3 n = vec3(m.normalX, m.normalY, m.normalZ);
                vec3 t1 = vec3(m.t1X, m.t1Y, m.t1Z);
                vec3 t2 = vec3(m.t2X, m.t2Y, m.t2Z);
                vec3 posA = vec3(bA.posX, bA.posY, bA.posZ);
                vec3 posB = vec3(bB.posX, bB.posY, bB.posZ);
                vec3 vA = vec3(bA.velX, bA.velY, bA.velZ);
                vec3 vB = vec3(bB.velX, bB.velY, bB.velZ);
                vec3 wA = vec3(bA.angVelX, bA.angVelY, bA.angVelZ);
                vec3 wB = vec3(bB.angVelX, bB.angVelY, bB.angVelZ);

                for (uint pt = 0u; pt < m.pointCount; pt++) {
                    vec3 wp = vec3(m.pts[pt].worldX, m.pts[pt].worldY, m.pts[pt].worldZ);
                    vec3 rA = wp - posA;
                    vec3 rB = wp - posB;
                    vec3 rv = (vB + cross(wB, rB)) - (vA + cross(wA, rA));
                    float vn = dot(rv, n);
                    vec3 rnA = cross(rA, n);
                    vec3 rnB = cross(rB, n);
                    float kN = invMA + invMB + dot(rnA, applyWorldInvI(bA, fA, rnA)) + dot(rnB, applyWorldInvI(bB, fB, rnB));
                    float massN = (kN > 1e-8) ? (1.0 / kN) : 0.0;
                    float bounceBias = (vn < -0.5) ? (-m.restitution * vn) : 0.0;
                    float dJn = massN * (-vn + bounceBias);
                    float newJn = max(0.0, m.pts[pt].normalImpulse + dJn);
                    float deltaJn = newJn - m.pts[pt].normalImpulse;
                    m.pts[pt].normalImpulse = newJn;

                    vec3 pN = n * deltaJn;
                    if (dynA) {
                        if ((fA & 8u) == 0u) vA.x -= pN.x * invMA;
                        if ((fA & 16u) == 0u) vA.y -= pN.y * invMA;
                        if ((fA & 32u) == 0u) vA.z -= pN.z * invMA;
                        wA -= applyWorldInvI(bA, fA, cross(rA, pN));
                    }
                    if (dynB) {
                        if ((fB & 8u) == 0u) vB.x += pN.x * invMB;
                        if ((fB & 16u) == 0u) vB.y += pN.y * invMB;
                        if ((fB & 32u) == 0u) vB.z += pN.z * invMB;
                        wB += applyWorldInvI(bB, fB, cross(rB, pN));
                    }

                    vec3 trv = (vB + cross(wB, rB)) - (vA + cross(wA, rA));
                    vec3 rt1A = cross(rA, t1); vec3 rt1B = cross(rB, t1);
                    float kT1 = invMA + invMB + dot(rt1A, applyWorldInvI(bA, fA, rt1A)) + dot(rt1B, applyWorldInvI(bB, fB, rt1B));
                    vec3 rt2A = cross(rA, t2); vec3 rt2B = cross(rB, t2);
                    float kT2 = invMA + invMB + dot(rt2A, applyWorldInvI(bA, fA, rt2A)) + dot(rt2B, applyWorldInvI(bB, fB, rt2B));

                    float dJt1 = (kT1 > 1e-8) ? (-dot(trv, t1) / kT1) : 0.0;
                    float dJt2 = (kT2 > 1e-8) ? (-dot(trv, t2) / kT2) : 0.0;
                    float newJt1 = m.pts[pt].tangentImp1 + dJt1;
                    float newJt2 = m.pts[pt].tangentImp2 + dJt2;
                    float maxJt = m.friction * newJn;
                    float magSq = newJt1 * newJt1 + newJt2 * newJt2;
                    if (magSq > maxJt * maxJt && magSq > 1e-12) {
                        float sc = maxJt / sqrt(magSq);
                        newJt1 *= sc;
                        newJt2 *= sc;
                    }
                    float deltaJt1 = newJt1 - m.pts[pt].tangentImp1;
                    float deltaJt2 = newJt2 - m.pts[pt].tangentImp2;
                    m.pts[pt].tangentImp1 = newJt1;
                    m.pts[pt].tangentImp2 = newJt2;

                    vec3 pF = t1 * deltaJt1 + t2 * deltaJt2;
                    if (dynA) {
                        if ((fA & 8u) == 0u) vA.x -= pF.x * invMA;
                        if ((fA & 16u) == 0u) vA.y -= pF.y * invMA;
                        if ((fA & 32u) == 0u) vA.z -= pF.z * invMA;
                        wA -= applyWorldInvI(bA, fA, cross(rA, pF));
                    }
                    if (dynB) {
                        if ((fB & 8u) == 0u) vB.x += pF.x * invMB;
                        if ((fB & 16u) == 0u) vB.y += pF.y * invMB;
                        if ((fB & 32u) == 0u) vB.z += pF.z * invMB;
                        wB += applyWorldInvI(bB, fB, cross(rB, pF));
                    }
                }

                if (dynA) {
                    bA.velX = vA.x; bA.velY = vA.y; bA.velZ = vA.z;
                    bA.angVelX = wA.x; bA.angVelY = wA.y; bA.angVelZ = wA.z;
                    bodies[m.bodyA] = bA;
                }
                if (dynB) {
                    bB.velX = vB.x; bB.velY = vB.y; bB.velZ = vB.z;
                    bB.angVelX = wB.x; bB.angVelY = wB.y; bB.angVelZ = wB.z;
                    bodies[m.bodyB] = bB;
                }
                manifolds[i] = m;
                return;
            }

            if (mode == 3u) {
                if (i >= mCount) return;
                GpuManifold3D m = manifolds[i];
                if (m.color != 0xFFFFFFFFu) return;

                uint fA = bodyFlags[m.bodyA];
                uint fB = bodyFlags[m.bodyB];
                bool dynA = (fA & 3u) == 2u;
                bool dynB = (fB & 3u) == 2u;
                GpuBody3D bA = bodies[m.bodyA];
                GpuBody3D bB = bodies[m.bodyB];
                float invMA = bA.invMass;
                float invMB = bB.invMass;
                vec3 n = vec3(m.normalX, m.normalY, m.normalZ);
                vec3 t1 = vec3(m.t1X, m.t1Y, m.t1Z);
                vec3 t2 = vec3(m.t2X, m.t2Y, m.t2Z);
                vec3 posA = vec3(bA.posX, bA.posY, bA.posZ);
                vec3 posB = vec3(bB.posX, bB.posY, bB.posZ);
                vec3 dvA = vec3(0.0); vec3 dwA = vec3(0.0);
                vec3 dvB = vec3(0.0); vec3 dwB = vec3(0.0);
                vec3 vA0 = vec3(bA.velX, bA.velY, bA.velZ);
                vec3 vB0 = vec3(bB.velX, bB.velY, bB.velZ);
                vec3 wA0 = vec3(bA.angVelX, bA.angVelY, bA.angVelZ);
                vec3 wB0 = vec3(bB.angVelX, bB.angVelY, bB.angVelZ);

                for (uint pt = 0u; pt < m.pointCount; pt++) {
                    vec3 wp = vec3(m.pts[pt].worldX, m.pts[pt].worldY, m.pts[pt].worldZ);
                    vec3 rA = wp - posA;
                    vec3 rB = wp - posB;
                    vec3 rv = ((vB0 + dvB) + cross(wB0 + dwB, rB)) - ((vA0 + dvA) + cross(wA0 + dwA, rA));
                    float vn = dot(rv, n);
                    vec3 rnA = cross(rA, n); vec3 rnB = cross(rB, n);
                    float kN = invMA + invMB + dot(rnA, applyWorldInvI(bA, fA, rnA)) + dot(rnB, applyWorldInvI(bB, fB, rnB));
                    float massN = (kN > 1e-8) ? (1.0 / kN) : 0.0;
                    float bounceBias = (vn < -0.5) ? (-m.restitution * vn) : 0.0;
                    float newJn = max(0.0, m.pts[pt].normalImpulse + massN * (-vn + bounceBias));
                    float deltaJn = newJn - m.pts[pt].normalImpulse;
                    m.pts[pt].normalImpulse = newJn;

                    vec3 pN = n * deltaJn;
                    if (dynA) {
                        if ((fA & 8u) == 0u) dvA.x -= pN.x * invMA;
                        if ((fA & 16u) == 0u) dvA.y -= pN.y * invMA;
                        if ((fA & 32u) == 0u) dvA.z -= pN.z * invMA;
                        dwA -= applyWorldInvI(bA, fA, cross(rA, pN));
                    }
                    if (dynB) {
                        if ((fB & 8u) == 0u) dvB.x += pN.x * invMB;
                        if ((fB & 16u) == 0u) dvB.y += pN.y * invMB;
                        if ((fB & 32u) == 0u) dvB.z += pN.z * invMB;
                        dwB += applyWorldInvI(bB, fB, cross(rB, pN));
                    }

                    vec3 trv = ((vB0 + dvB) + cross(wB0 + dwB, rB)) - ((vA0 + dvA) + cross(wA0 + dwA, rA));
                    vec3 rt1A = cross(rA, t1); vec3 rt1B = cross(rB, t1);
                    float kT1 = invMA + invMB + dot(rt1A, applyWorldInvI(bA, fA, rt1A)) + dot(rt1B, applyWorldInvI(bB, fB, rt1B));
                    vec3 rt2A = cross(rA, t2); vec3 rt2B = cross(rB, t2);
                    float kT2 = invMA + invMB + dot(rt2A, applyWorldInvI(bA, fA, rt2A)) + dot(rt2B, applyWorldInvI(bB, fB, rt2B));

                    float newJt1 = m.pts[pt].tangentImp1 + ((kT1 > 1e-8) ? (-dot(trv, t1) / kT1) : 0.0);
                    float newJt2 = m.pts[pt].tangentImp2 + ((kT2 > 1e-8) ? (-dot(trv, t2) / kT2) : 0.0);
                    float maxJt = m.friction * newJn;
                    float magSq = newJt1 * newJt1 + newJt2 * newJt2;
                    if (magSq > maxJt * maxJt && magSq > 1e-12) {
                        float sc = maxJt / sqrt(magSq);
                        newJt1 *= sc; newJt2 *= sc;
                    }
                    float deltaJt1 = newJt1 - m.pts[pt].tangentImp1;
                    float deltaJt2 = newJt2 - m.pts[pt].tangentImp2;
                    m.pts[pt].tangentImp1 = newJt1;
                    m.pts[pt].tangentImp2 = newJt2;

                    vec3 pF = t1 * deltaJt1 + t2 * deltaJt2;
                    if (dynA) {
                        if ((fA & 8u) == 0u) dvA.x -= pF.x * invMA;
                        if ((fA & 16u) == 0u) dvA.y -= pF.y * invMA;
                        if ((fA & 32u) == 0u) dvA.z -= pF.z * invMA;
                        dwA -= applyWorldInvI(bA, fA, cross(rA, pF));
                    }
                    if (dynB) {
                        if ((fB & 8u) == 0u) dvB.x += pF.x * invMB;
                        if ((fB & 16u) == 0u) dvB.y += pF.y * invMB;
                        if ((fB & 32u) == 0u) dvB.z += pF.z * invMB;
                        dwB += applyWorldInvI(bB, fB, cross(rB, pF));
                    }
                }
                manifolds[i] = m;

                if (dynA) {
                    uint base = m.bodyA * 8u;
                    atomicAdd(scratchInts[base + 0u], int(round(dvA.x * FIXED_SCALE)));
                    atomicAdd(scratchInts[base + 1u], int(round(dvA.y * FIXED_SCALE)));
                    atomicAdd(scratchInts[base + 2u], int(round(dvA.z * FIXED_SCALE)));
                    atomicAdd(scratchInts[base + 3u], int(round(dwA.x * FIXED_SCALE)));
                    atomicAdd(scratchInts[base + 4u], int(round(dwA.y * FIXED_SCALE)));
                    atomicAdd(scratchInts[base + 5u], int(round(dwA.z * FIXED_SCALE)));
                    atomicAdd(scratchInts[base + 6u], 1);
                }
                if (dynB) {
                    uint base = m.bodyB * 8u;
                    atomicAdd(scratchInts[base + 0u], int(round(dvB.x * FIXED_SCALE)));
                    atomicAdd(scratchInts[base + 1u], int(round(dvB.y * FIXED_SCALE)));
                    atomicAdd(scratchInts[base + 2u], int(round(dvB.z * FIXED_SCALE)));
                    atomicAdd(scratchInts[base + 3u], int(round(dwB.x * FIXED_SCALE)));
                    atomicAdd(scratchInts[base + 4u], int(round(dwB.y * FIXED_SCALE)));
                    atomicAdd(scratchInts[base + 5u], int(round(dwB.z * FIXED_SCALE)));
                    atomicAdd(scratchInts[base + 6u], 1);
                }
                return;
            }

            if (mode == 4u) {
                if (i >= bodyCount) return;
                uint base = i * 8u;
                int cnt = scratchInts[base + 6u];
                if (cnt > 0) {
                    float sc = 1.0 / (FIXED_SCALE * float(cnt));
                    bodies[i].velX += float(scratchInts[base + 0u]) * sc;
                    bodies[i].velY += float(scratchInts[base + 1u]) * sc;
                    bodies[i].velZ += float(scratchInts[base + 2u]) * sc;
                    bodies[i].angVelX += float(scratchInts[base + 3u]) * sc;
                    bodies[i].angVelY += float(scratchInts[base + 4u]) * sc;
                    bodies[i].angVelZ += float(scratchInts[base + 5u]) * sc;
                    for (uint k = 0u; k < 7u; k++) scratchInts[base + k] = 0;
                }
            }
        }
    """

    const val INTEGRATE_POSITIONS_GLSL: String = """
        #version 450
        layout(local_size_x = 64) in;
        $COMMON_STRUCTS
        $QUAT_HELPERS
        layout(std430, set = 0, binding = 0) buffer Bodies { GpuBody3D bodies[]; };
        layout(std430, set = 0, binding = 1) readonly buffer BodyFlags { uint bodyFlags[]; };
        layout(push_constant) uniform Params {
            float dt; float gx; float gy; float gz;
            uint bodyCount; uint colliderCount; uint param0; uint param1;
        };

        void main() {
            uint i = gl_GlobalInvocationID.x;
            if (i >= bodyCount) return;

            GpuBody3D b = bodies[i];
            uint flags = bodyFlags[i];
            uint bType = flags & 3u;
            bool awake = (flags & 4u) != 0u;

            if (awake && bType != 0u) {
                if ((flags & 8u) == 0u) b.posX += b.velX * dt;
                if ((flags & 16u) == 0u) b.posY += b.velY * dt;
                if ((flags & 32u) == 0u) b.posZ += b.velZ * dt;

                vec3 omega = vec3(
                    ((flags & 64u) != 0u) ? 0.0 : b.angVelX,
                    ((flags & 128u) != 0u) ? 0.0 : b.angVelY,
                    ((flags & 256u) != 0u) ? 0.0 : b.angVelZ
                );
                float halfDt = 0.5 * dt;
                vec4 q = vec4(b.quatX, b.quatY, b.quatZ, b.quatW);
                vec4 dq = quatMul(vec4(omega * halfDt, 0.0), q);
                q = quatNorm(q + dq);
                b.quatX = q.x; b.quatY = q.y; b.quatZ = q.z; b.quatW = q.w;
            }
            b.forceX = 0.0; b.forceY = 0.0; b.forceZ = 0.0;
            b.torqueX = 0.0; b.torqueY = 0.0; b.torqueZ = 0.0;
            bodies[i] = b;
        }
    """

    const val SOLVE_POSITION_EXPORT_GLSL: String = """
        #version 450
        layout(local_size_x = 64) in;
        $COMMON_STRUCTS
        $QUAT_HELPERS
        layout(std430, set = 0, binding = 0) buffer Bodies { GpuBody3D bodies[]; };
        layout(std430, set = 0, binding = 1) readonly buffer BodyFlags { uint bodyFlags[]; };
        layout(std430, set = 0, binding = 4) readonly buffer Manifolds { uint manifoldCount; uint mPad0; uint mPad1; uint mPad2; GpuManifold3D manifolds[]; };
        layout(std430, set = 0, binding = 5) buffer Scratch { int scratchInts[]; };
        layout(std430, set = 0, binding = 6) writeonly buffer ExportPoses { float exportData[]; };
        layout(push_constant) uniform Params {
            float dt; float paramF;
            uint bodyCount; uint maxManifolds;
            uint mode; uint targetColor;
            uint param0; uint param1;
        };

        const float FIXED_SCALE = 65536.0;

        void main() {
            uint i = gl_GlobalInvocationID.x;
            uint mCount = min(manifoldCount, maxManifolds);

            if (mode == 0u) {
                if (i >= mCount) return;
                GpuManifold3D m = manifolds[i];
                if (m.color != targetColor) return;

                uint fA = bodyFlags[m.bodyA];
                uint fB = bodyFlags[m.bodyB];
                bool dynA = (fA & 3u) == 2u;
                bool dynB = (fB & 3u) == 2u;
                GpuBody3D bA = bodies[m.bodyA];
                GpuBody3D bB = bodies[m.bodyB];
                float invMA = bA.invMass;
                float invMB = bB.invMass;
                vec3 n = vec3(m.normalX, m.normalY, m.normalZ);

                for (uint pt = 0u; pt < m.pointCount; pt++) {
                    vec3 posA = vec3(bA.posX, bA.posY, bA.posZ);
                    vec4 qA = vec4(bA.quatX, bA.quatY, bA.quatZ, bA.quatW);
                    vec3 posB = vec3(bB.posX, bB.posY, bB.posZ);
                    vec4 qB = vec4(bB.quatX, bB.quatY, bB.quatZ, bB.quatW);

                    vec3 la = vec3(m.pts[pt].localAX, m.pts[pt].localAY, m.pts[pt].localAZ);
                    vec3 lb = vec3(m.pts[pt].localBX, m.pts[pt].localBY, m.pts[pt].localBZ);
                    vec3 wA = posA + quatRotate(qA, la);
                    vec3 wB = posB + quatRotate(qB, lb);
                    float sep = dot(wB - wA, n);
                    float c = clamp(0.35 * (sep + 0.005), -0.2, 0.0);
                    if (c >= 0.0) continue;

                    vec3 rA = wA - posA;
                    vec3 rB = wB - posB;
                    vec3 rnA = cross(rA, n);
                    vec3 rnB = cross(rB, n);
                    float k = invMA + invMB + dot(rnA, applyWorldInvI(bA, fA, rnA)) + dot(rnB, applyWorldInvI(bB, fB, rnB));
                    if (k <= 1e-8) continue;

                    vec3 p = n * (-c / k);
                    if (dynA) {
                        if ((fA & 8u) == 0u) bA.posX -= p.x * invMA;
                        if ((fA & 16u) == 0u) bA.posY -= p.y * invMA;
                        if ((fA & 32u) == 0u) bA.posZ -= p.z * invMA;
                        vec3 dThA = applyWorldInvI(bA, fA, -cross(rA, p));
                        vec4 nqA = quatNorm(qA + quatMul(vec4(0.5 * dThA, 0.0), qA));
                        bA.quatX = nqA.x; bA.quatY = nqA.y; bA.quatZ = nqA.z; bA.quatW = nqA.w;
                    }
                    if (dynB) {
                        if ((fB & 8u) == 0u) bB.posX += p.x * invMB;
                        if ((fB & 16u) == 0u) bB.posY += p.y * invMB;
                        if ((fB & 32u) == 0u) bB.posZ += p.z * invMB;
                        vec3 dThB = applyWorldInvI(bB, fB, cross(rB, p));
                        vec4 nqB = quatNorm(qB + quatMul(vec4(0.5 * dThB, 0.0), qB));
                        bB.quatX = nqB.x; bB.quatY = nqB.y; bB.quatZ = nqB.z; bB.quatW = nqB.w;
                    }
                }
                if (dynA) bodies[m.bodyA] = bA;
                if (dynB) bodies[m.bodyB] = bB;
                return;
            }

            if (mode == 1u) {
                if (i >= mCount) return;
                GpuManifold3D m = manifolds[i];
                if (m.color != 0xFFFFFFFFu) return;

                uint fA = bodyFlags[m.bodyA];
                uint fB = bodyFlags[m.bodyB];
                bool dynA = (fA & 3u) == 2u;
                bool dynB = (fB & 3u) == 2u;
                GpuBody3D bA = bodies[m.bodyA];
                GpuBody3D bB = bodies[m.bodyB];
                float invMA = bA.invMass;
                float invMB = bB.invMass;
                vec3 n = vec3(m.normalX, m.normalY, m.normalZ);

                vec3 dpA = vec3(0.0); vec3 dthA = vec3(0.0);
                vec3 dpB = vec3(0.0); vec3 dthB = vec3(0.0);
                vec4 qA0 = vec4(bA.quatX, bA.quatY, bA.quatZ, bA.quatW);
                vec4 qB0 = vec4(bB.quatX, bB.quatY, bB.quatZ, bB.quatW);

                for (uint pt = 0u; pt < m.pointCount; pt++) {
                    vec3 posA = vec3(bA.posX, bA.posY, bA.posZ) + dpA;
                    vec3 posB = vec3(bB.posX, bB.posY, bB.posZ) + dpB;
                    vec3 la = vec3(m.pts[pt].localAX, m.pts[pt].localAY, m.pts[pt].localAZ);
                    vec3 lb = vec3(m.pts[pt].localBX, m.pts[pt].localBY, m.pts[pt].localBZ);
                    vec3 wA = posA + quatRotate(qA0, la);
                    vec3 wB = posB + quatRotate(qB0, lb);
                    float sep = dot(wB - wA, n);
                    float c = clamp(0.35 * (sep + 0.005), -0.2, 0.0);
                    if (c >= 0.0) continue;

                    vec3 rA = wA - posA;
                    vec3 rB = wB - posB;
                    vec3 rnA = cross(rA, n);
                    vec3 rnB = cross(rB, n);
                    float k = invMA + invMB + dot(rnA, applyWorldInvI(bA, fA, rnA)) + dot(rnB, applyWorldInvI(bB, fB, rnB));
                    if (k <= 1e-8) continue;

                    vec3 p = n * (-c / k);
                    if (dynA) {
                        if ((fA & 8u) == 0u) dpA.x -= p.x * invMA;
                        if ((fA & 16u) == 0u) dpA.y -= p.y * invMA;
                        if ((fA & 32u) == 0u) dpA.z -= p.z * invMA;
                        dthA -= applyWorldInvI(bA, fA, cross(rA, p));
                    }
                    if (dynB) {
                        if ((fB & 8u) == 0u) dpB.x += p.x * invMB;
                        if ((fB & 16u) == 0u) dpB.y += p.y * invMB;
                        if ((fB & 32u) == 0u) dpB.z += p.z * invMB;
                        dthB += applyWorldInvI(bB, fB, cross(rB, p));
                    }
                }
                if (dynA) {
                    uint base = m.bodyA * 8u;
                    atomicAdd(scratchInts[base + 0u], int(round(dpA.x * FIXED_SCALE)));
                    atomicAdd(scratchInts[base + 1u], int(round(dpA.y * FIXED_SCALE)));
                    atomicAdd(scratchInts[base + 2u], int(round(dpA.z * FIXED_SCALE)));
                    atomicAdd(scratchInts[base + 3u], int(round(dthA.x * FIXED_SCALE)));
                    atomicAdd(scratchInts[base + 4u], int(round(dthA.y * FIXED_SCALE)));
                    atomicAdd(scratchInts[base + 5u], int(round(dthA.z * FIXED_SCALE)));
                    atomicAdd(scratchInts[base + 6u], 1);
                }
                if (dynB) {
                    uint base = m.bodyB * 8u;
                    atomicAdd(scratchInts[base + 0u], int(round(dpB.x * FIXED_SCALE)));
                    atomicAdd(scratchInts[base + 1u], int(round(dpB.y * FIXED_SCALE)));
                    atomicAdd(scratchInts[base + 2u], int(round(dpB.z * FIXED_SCALE)));
                    atomicAdd(scratchInts[base + 3u], int(round(dthB.x * FIXED_SCALE)));
                    atomicAdd(scratchInts[base + 4u], int(round(dthB.y * FIXED_SCALE)));
                    atomicAdd(scratchInts[base + 5u], int(round(dthB.z * FIXED_SCALE)));
                    atomicAdd(scratchInts[base + 6u], 1);
                }
                return;
            }

            if (mode == 2u) {
                if (i >= bodyCount) return;
                uint base = i * 8u;
                int cnt = scratchInts[base + 6u];
                if (cnt > 0) {
                    float sc = 1.0 / (FIXED_SCALE * float(cnt));
                    bodies[i].posX += float(scratchInts[base + 0u]) * sc;
                    bodies[i].posY += float(scratchInts[base + 1u]) * sc;
                    bodies[i].posZ += float(scratchInts[base + 2u]) * sc;
                    vec3 dTh = vec3(
                        float(scratchInts[base + 3u]) * sc,
                        float(scratchInts[base + 4u]) * sc,
                        float(scratchInts[base + 5u]) * sc
                    );
                    vec4 q = vec4(bodies[i].quatX, bodies[i].quatY, bodies[i].quatZ, bodies[i].quatW);
                    q = quatNorm(q + quatMul(vec4(0.5 * dTh, 0.0), q));
                    bodies[i].quatX = q.x; bodies[i].quatY = q.y; bodies[i].quatZ = q.z; bodies[i].quatW = q.w;
                    for (uint k = 0u; k < 7u; k++) scratchInts[base + k] = 0;
                }
                return;
            }

            // mode == 3u: Export compact pose + velocity (16 floats per body)
            if (i >= bodyCount) return;
            GpuBody3D b = bodies[i];
            uint base = i * 16u;
            exportData[base + 0u] = b.posX;
            exportData[base + 1u] = b.posY;
            exportData[base + 2u] = b.posZ;
            exportData[base + 3u] = b.quatX;
            exportData[base + 4u] = b.quatY;
            exportData[base + 5u] = b.quatZ;
            exportData[base + 6u] = b.quatW;
            exportData[base + 7u] = b.velX;
            exportData[base + 8u] = b.velY;
            exportData[base + 9u] = b.velZ;
            exportData[base + 10u] = b.angVelX;
            exportData[base + 11u] = b.angVelY;
            exportData[base + 12u] = b.angVelZ;
            exportData[base + 13u] = 0.0;
            exportData[base + 14u] = 0.0;
            exportData[base + 15u] = 0.0;
        }
    """
}
