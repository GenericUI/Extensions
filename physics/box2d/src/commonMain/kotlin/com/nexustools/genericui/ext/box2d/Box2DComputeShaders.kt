package com.nexustools.genericui.ext.box2d

/**
 * GLSL 450 compute shader sources for the 6-pass Box2D Vulkan Compute pipeline:
 * 1. `integrate_forces_aabb`
 * 2. `broadphase` (shared-memory tiled AABB + Morton code overlap)
 * 3. `narrowphase` (Circle-Circle, Circle-Polygon, Polygon-Polygon SAT + 2-point clipping, Edge)
 * 4. `solve_velocity` (lock-free atomicMax graph coloring + Gauss-Seidel/Jacobi impulse solver)
 * 5. `integrate_positions`
 * 6. `solve_position_and_export` (Baumgarte positional correction + final pose export)
 */
object Box2DComputeShaders {

    private const val COMMON_STRUCTS: String = """
        struct GpuBody {
            float posX;
            float posY;
            float angle;
            float invMass;
            float velX;
            float velY;
            float angularVel;
            float invInertia;
            float forceX;
            float forceY;
            float torque;
            float gravityScale;
            float linearDamping;
            float angularDamping;
            float localCenterX;
            float localCenterY;
        };

        struct GpuFixture {
            uint bodyIdx;
            uint shapeType;
            uint categoryBits;
            uint maskBits;
            int groupIndex;
            uint isSensor;
            uint vertCount;
            float radius;
            float friction;
            float restitution;
            float aabbMinX;
            float aabbMinY;
            float aabbMaxX;
            float aabbMaxY;
            uint mortonCode;
            uint pad1;
            vec2 verts[16];
            vec2 normals[16];
        };

        struct GpuManifold {
            uint bodyA;
            uint bodyB;
            uint fixA;
            uint fixB;
            float normalX;
            float normalY;
            float friction;
            float restitution;
            uint pointCount;
            uint isSensor;
            uint color;
            uint prio;
            float p0WorldX;
            float p0WorldY;
            float p0Depth;
            float p0NormalImpulse;
            float p0TangentImpulse;
            float p0LocalAX;
            float p0LocalAY;
            float p0LocalBX;
            float p0LocalBY;
            float p1WorldX;
            float p1WorldY;
            float p1Depth;
            float p1NormalImpulse;
            float p1TangentImpulse;
            float p1LocalAX;
            float p1LocalAY;
            float p1LocalBX;
            float p1LocalBY;
            float pad0;
            float pad1;
        };
    """

    const val INTEGRATE_FORCES_AABB_GLSL: String = """
        #version 450
        layout(local_size_x = 64) in;
        $COMMON_STRUCTS
        layout(std430, set = 0, binding = 0) buffer Bodies { GpuBody bodies[]; };
        layout(std430, set = 0, binding = 1) readonly buffer BodyFlags { uint bodyFlags[]; };
        layout(std430, set = 0, binding = 2) buffer Fixtures { GpuFixture fixtures[]; };
        layout(std430, set = 0, binding = 3) buffer Pairs { uint pairCount; uint pPad0; uint pPad1; uint pPad2; uvec2 pairs[]; };
        layout(std430, set = 0, binding = 4) buffer Manifolds { uint manifoldCount; uint mPad0; uint mPad1; uint mPad2; GpuManifold manifolds[]; };
        layout(push_constant) uniform Params {
            float dt;
            float gx;
            float gy;
            uint bodyCount;
            uint fixtureCount;
            uint phase;
            uint param0;
            uint param1;
        };

        uint expandBits(uint v) {
            v = (v | (v << 8u)) & 0x00FF00FFu;
            v = (v | (v << 4u)) & 0x0F0F0F0Fu;
            v = (v | (v << 2u)) & 0x33333333u;
            v = (v | (v << 1u)) & 0x55555555u;
            return v;
        }

        uint encodeMorton2D(float cx, float cy) {
            float nx = clamp((cx + 500.0) * 0.001, 0.0, 1.0);
            float ny = clamp((cy + 500.0) * 0.001, 0.0, 1.0);
            uint ix = min(65535u, uint(nx * 65535.0));
            uint iy = min(65535u, uint(ny * 65535.0));
            return (expandBits(iy) << 1u) | expandBits(ix);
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
                bool enabled = (flags & 8u) != 0u;
                bool fixedRot = (flags & 16u) != 0u;
                if (enabled && awake && bType == 2u) {
                    GpuBody b = bodies[i];
                    b.velX += dt * (gx * b.gravityScale + b.invMass * b.forceX);
                    b.velY += dt * (gy * b.gravityScale + b.invMass * b.forceY);
                    if (!fixedRot) {
                        b.angularVel += dt * b.invInertia * b.torque;
                    }
                    float linScale = 1.0 / (1.0 + dt * b.linearDamping);
                    float angScale = 1.0 / (1.0 + dt * b.angularDamping);
                    b.velX *= linScale;
                    b.velY *= linScale;
                    b.angularVel *= angScale;
                    bodies[i] = b;
                }
            }
            if (i < fixtureCount) {
                GpuFixture f = fixtures[i];
                GpuBody b = bodies[f.bodyIdx];
                float c = cos(b.angle);
                float s = sin(b.angle);
                if (f.shapeType == 0u) {
                    vec2 lp = f.verts[0];
                    float wx = (c * lp.x - s * lp.y) + b.posX;
                    float wy = (s * lp.x + c * lp.y) + b.posY;
                    f.aabbMinX = wx - f.radius;
                    f.aabbMinY = wy - f.radius;
                    f.aabbMaxX = wx + f.radius;
                    f.aabbMaxY = wy + f.radius;
                    f.mortonCode = encodeMorton2D(wx, wy);
                } else {
                    uint vc = max(1u, min(16u, f.vertCount));
                    vec2 v0 = f.verts[0];
                    float wx0 = (c * v0.x - s * v0.y) + b.posX;
                    float wy0 = (s * v0.x + c * v0.y) + b.posY;
                    float minX = wx0;
                    float minY = wy0;
                    float maxX = wx0;
                    float maxY = wy0;
                    for (uint k = 1u; k < vc; k++) {
                        vec2 vk = f.verts[k];
                        float wx = (c * vk.x - s * vk.y) + b.posX;
                        float wy = (s * vk.x + c * vk.y) + b.posY;
                        minX = min(minX, wx);
                        minY = min(minY, wy);
                        maxX = max(maxX, wx);
                        maxY = max(maxY, wy);
                    }
                    f.aabbMinX = minX - f.radius;
                    f.aabbMinY = minY - f.radius;
                    f.aabbMaxX = maxX + f.radius;
                    f.aabbMaxY = maxY + f.radius;
                    f.mortonCode = encodeMorton2D(0.5 * (minX + maxX), 0.5 * (minY + maxY));
                }
                fixtures[i] = f;
            }
        }
    """

    const val BROADPHASE_GLSL: String = """
        #version 450
        layout(local_size_x = 64) in;
        $COMMON_STRUCTS
        layout(std430, set = 0, binding = 1) readonly buffer BodyFlags { uint bodyFlags[]; };
        layout(std430, set = 0, binding = 2) readonly buffer Fixtures { GpuFixture fixtures[]; };
        layout(std430, set = 0, binding = 3) buffer Pairs { uint pairCount; uint pPad0; uint pPad1; uint pPad2; uvec2 pairs[]; };
        layout(push_constant) uniform Params {
            float dt;
            float gx;
            float gy;
            uint bodyCount;
            uint fixtureCount;
            uint maxPairs;
            uint param0;
            uint param1;
        };

        shared float shMinX[64];
        shared float shMinY[64];
        shared float shMaxX[64];
        shared float shMaxY[64];
        shared uint shBodyIdx[64];
        shared uint shFlags[64];
        shared uint shCat[64];
        shared uint shMask[64];
        shared int shGroup[64];

        void main() {
            uint i = gl_GlobalInvocationID.x;
            uint localIdx = gl_LocalInvocationID.x;
            bool validA = i < fixtureCount;

            uint bA = 0u;
            uint flagsA = 0u;
            uint typeA = 0u;
            bool enabledA = false;
            float minAX = 0.0; float minAY = 0.0; float maxAX = 0.0; float maxAY = 0.0;
            uint catA = 0u; uint maskA = 0u; int grpA = 0;

            if (validA) {
                GpuFixture fA = fixtures[i];
                bA = fA.bodyIdx;
                flagsA = bodyFlags[bA];
                typeA = flagsA & 3u;
                enabledA = (flagsA & 8u) != 0u;
                minAX = fA.aabbMinX; minAY = fA.aabbMinY;
                maxAX = fA.aabbMaxX; maxAY = fA.aabbMaxY;
                catA = fA.categoryBits;
                maskA = fA.maskBits;
                grpA = fA.groupIndex;
            }

            uint numTiles = (fixtureCount + 63u) / 64u;
            for (uint tile = 0u; tile < numTiles; tile++) {
                uint j = tile * 64u + localIdx;
                if (j < fixtureCount) {
                    GpuFixture fB = fixtures[j];
                    shMinX[localIdx] = fB.aabbMinX;
                    shMinY[localIdx] = fB.aabbMinY;
                    shMaxX[localIdx] = fB.aabbMaxX;
                    shMaxY[localIdx] = fB.aabbMaxY;
                    shBodyIdx[localIdx] = fB.bodyIdx;
                    shFlags[localIdx] = bodyFlags[fB.bodyIdx];
                    shCat[localIdx] = fB.categoryBits;
                    shMask[localIdx] = fB.maskBits;
                    shGroup[localIdx] = fB.groupIndex;
                }
                barrier();

                if (validA && enabledA) {
                    uint tileEnd = min(64u, fixtureCount - tile * 64u);
                    for (uint k = 0u; k < tileEnd; k++) {
                        uint jGlobal = tile * 64u + k;
                        if (jGlobal <= i) continue;
                        uint bB = shBodyIdx[k];
                        if (bA == bB) continue;
                        uint flagsB = shFlags[k];
                        if ((flagsB & 8u) == 0u) continue;
                        uint typeB = flagsB & 3u;
                        if (typeA == 0u && typeB == 0u) continue;

                        int grpB = shGroup[k];
                        bool filterPass;
                        if (grpA == grpB && grpA != 0) {
                            filterPass = grpA > 0;
                        } else {
                            filterPass = ((maskA & shCat[k]) != 0u) && ((catA & shMask[k]) != 0u);
                        }
                        if (!filterPass) continue;

                        if (maxAX < shMinX[k] || minAX > shMaxX[k] || maxAY < shMinY[k] || minAY > shMaxY[k]) {
                            continue;
                        }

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
        layout(std430, set = 0, binding = 0) readonly buffer Bodies { GpuBody bodies[]; };
        layout(std430, set = 0, binding = 2) readonly buffer Fixtures { GpuFixture fixtures[]; };
        layout(std430, set = 0, binding = 3) readonly buffer Pairs { uint pairCount; uint pPad0; uint pPad1; uint pPad2; uvec2 pairs[]; };
        layout(std430, set = 0, binding = 4) buffer Manifolds { uint manifoldCount; uint mPad0; uint mPad1; uint mPad2; GpuManifold manifolds[]; };
        layout(push_constant) uniform Params {
            float dt;
            float gx;
            float gy;
            uint bodyCount;
            uint fixtureCount;
            uint maxPairs;
            uint maxManifolds;
            uint param1;
        };

        vec2 xfMul(vec2 pos, float angle, vec2 v) {
            float c = cos(angle);
            float s = sin(angle);
            return vec2(c * v.x - s * v.y + pos.x, s * v.x + c * v.y + pos.y);
        }

        vec2 xfMulTrans(vec2 pos, float angle, vec2 v) {
            float c = cos(angle);
            float s = sin(angle);
            vec2 d = v - pos;
            return vec2(c * d.x + s * d.y, -s * d.x + c * d.y);
        }

        vec2 rotMul(float angle, vec2 v) {
            float c = cos(angle);
            float s = sin(angle);
            return vec2(c * v.x - s * v.y, s * v.x + c * v.y);
        }

        vec2 rotMulTrans(float angle, vec2 v) {
            float c = cos(angle);
            float s = sin(angle);
            return vec2(c * v.x + s * v.y, -s * v.x + c * v.y);
        }

        uint hashPair(uint idx, uint a, uint b) {
            uint h = idx * 747796405u + a * 2891336453u + b * 277803737u + 1u;
            h = ((h >> ((h >> 28u) + 4u)) ^ h) * 277803737u;
            h = (h >> 22u) ^ h;
            uint low = (idx + 1u) & 0xFFFFFu;
            return ((h & 0x7FFu) << 20u) | low;
        }

        int clipSegment(vec2 v0, vec2 v1, vec2 n, float offset, out vec2 o0, out vec2 o1) {
            float d0 = dot(n, v0) - offset;
            float d1 = dot(n, v1) - offset;
            int cnt = 0;
            vec2 arr0 = vec2(0.0);
            vec2 arr1 = vec2(0.0);
            if (d0 <= 0.0) { arr0 = v0; cnt = 1; }
            if (d1 <= 0.0) {
                if (cnt == 0) arr0 = v1; else arr1 = v1;
                cnt++;
            }
            if (d0 * d1 < 0.0 && cnt < 2) {
                float interp = d0 / (d0 - d1);
                vec2 mid = v0 + (v1 - v0) * interp;
                if (cnt == 0) arr0 = mid; else arr1 = mid;
                cnt++;
            }
            o0 = arr0;
            o1 = arr1;
            return cnt;
        }

        float findMaxSep(
            vec2 pos1, float ang1, uint vc1, vec2 verts1[16], vec2 norms1[16],
            vec2 pos2, float ang2, uint vc2, vec2 verts2[16],
            out uint bestEdge
        ) {
            bestEdge = 0u;
            float maxSep = -1e20;
            for (uint i = 0u; i < vc1; i++) {
                vec2 n1W = rotMul(ang1, norms1[i]);
                vec2 v1W = xfMul(pos1, ang1, verts1[i]);
                vec2 n1In2 = rotMulTrans(ang2, n1W);
                float bestDot = 1e20;
                vec2 sup = verts2[0];
                for (uint j = 0u; j < vc2; j++) {
                    float d = dot(verts2[j], n1In2);
                    if (d < bestDot) {
                        bestDot = d;
                        sup = verts2[j];
                    }
                }
                vec2 supW = xfMul(pos2, ang2, sup);
                float sep = dot(supW - v1W, n1W);
                if (sep > maxSep) {
                    maxSep = sep;
                    bestEdge = i;
                }
            }
            return maxSep;
        }

        void main() {
            uint pIdx = gl_GlobalInvocationID.x;
            uint totalPairs = min(pairCount, maxPairs);
            if (pIdx >= totalPairs) return;

            uvec2 pair = pairs[pIdx];
            uint fixAIdx = pair.x;
            uint fixBIdx = pair.y;
            GpuFixture fA = fixtures[fixAIdx];
            GpuFixture fB = fixtures[fixBIdx];
            GpuBody bA = bodies[fA.bodyIdx];
            GpuBody bB = bodies[fB.bodyIdx];

            GpuManifold m;
            m.bodyA = fA.bodyIdx;
            m.bodyB = fB.bodyIdx;
            m.fixA = fixAIdx;
            m.fixB = fixBIdx;
            m.friction = sqrt(fA.friction * fB.friction);
            m.restitution = max(fA.restitution, fB.restitution);
            m.isSensor = (fA.isSensor != 0u || fB.isSensor != 0u) ? 1u : 0u;
            m.color = 0xFFFFFFFFu;
            uint prioKey = ((fixAIdx & 0x7FFFu) << 15u) | (fixBIdx & 0x7FFFu);
            m.prio = 0x7FFFFFFFu - prioKey;
            m.p0NormalImpulse = 0.0; m.p0TangentImpulse = 0.0;
            m.p1NormalImpulse = 0.0; m.p1TangentImpulse = 0.0;
            m.pad0 = 0.0; m.pad1 = 0.0;
            m.pointCount = 0u;

            uint tA = fA.shapeType;
            uint tB = fB.shapeType;

            if (tA == 0u && tB == 0u) {
                vec2 pA = xfMul(vec2(bA.posX, bA.posY), bA.angle, fA.verts[0]);
                vec2 pB = xfMul(vec2(bB.posX, bB.posY), bB.angle, fB.verts[0]);
                vec2 d = pB - pA;
                float distSq = dot(d, d);
                float rSum = fA.radius + fB.radius;
                if (distSq > rSum * rSum) return;
                float dist = sqrt(distSq);
                vec2 normal = dist > 1e-6 ? d / dist : vec2(0.0, 1.0);
                float depth = rSum - dist;
                vec2 surfA = pA + normal * fA.radius;
                vec2 surfB = pB - normal * fB.radius;
                vec2 wp = 0.5 * (surfA + surfB);
                vec2 la = xfMulTrans(vec2(bA.posX, bA.posY), bA.angle, surfA);
                vec2 lb = xfMulTrans(vec2(bB.posX, bB.posY), bB.angle, surfB);
                m.normalX = normal.x; m.normalY = normal.y;
                m.pointCount = 1u;
                m.p0WorldX = wp.x; m.p0WorldY = wp.y; m.p0Depth = depth;
                m.p0LocalAX = la.x; m.p0LocalAY = la.y; m.p0LocalBX = lb.x; m.p0LocalBY = lb.y;
            } else if ((tA == 0u && tB == 1u) || (tA == 1u && tB == 0u)) {
                bool flip = (tA == 1u);
                GpuBody bc = flip ? bB : bA;
                GpuBody bp = flip ? bA : bB;
                GpuFixture fc = flip ? fB : fA;
                GpuFixture fp = flip ? fA : fB;
                uint vc = min(16u, fp.vertCount);
                if (vc < 2u) return;

                vec2 cWorld = xfMul(vec2(bc.posX, bc.posY), bc.angle, fc.verts[0]);
                vec2 cLocal = xfMulTrans(vec2(bp.posX, bp.posY), bp.angle, cWorld);
                uint normalIdx = 0u;
                float maxSep = -1e20;
                for (uint i = 0u; i < vc; i++) {
                    float s = dot(fp.normals[i], cLocal - fp.verts[i]);
                    if (s > fc.radius) return;
                    if (s > maxSep) { maxSep = s; normalIdx = i; }
                }
                vec2 v1 = fp.verts[normalIdx];
                vec2 v2 = fp.verts[(normalIdx + 1u) % vc];
                vec2 localClosest;
                vec2 localNormal;
                float depth;
                if (maxSep < 1e-6) {
                    localNormal = fp.normals[normalIdx];
                    localClosest = cLocal - localNormal * maxSep;
                    depth = fc.radius - maxSep;
                } else {
                    vec2 edge = v2 - v1;
                    float edgeLenSq = dot(edge, edge);
                    float u = edgeLenSq > 1e-10 ? clamp(dot(cLocal - v1, edge) / edgeLenSq, 0.0, 1.0) : 0.0;
                    localClosest = v1 + edge * u;
                    vec2 diff = cLocal - localClosest;
                    float distSq = dot(diff, diff);
                    if (distSq > fc.radius * fc.radius) return;
                    float dist = sqrt(distSq);
                    localNormal = dist > 1e-6 ? diff / dist : fp.normals[normalIdx];
                    depth = fc.radius - dist;
                }
                vec2 worldClosest = xfMul(vec2(bp.posX, bp.posY), bp.angle, localClosest);
                vec2 nPolyToCircle = rotMul(bp.angle, localNormal);
                vec2 nAtoB = flip ? nPolyToCircle : -nPolyToCircle;
                vec2 surfC = cWorld - nPolyToCircle * fc.radius;
                vec2 wp = 0.5 * (worldClosest + surfC);
                vec2 la = flip ? xfMulTrans(vec2(bA.posX, bA.posY), bA.angle, worldClosest)
                               : xfMulTrans(vec2(bA.posX, bA.posY), bA.angle, surfC);
                vec2 lb = flip ? xfMulTrans(vec2(bB.posX, bB.posY), bB.angle, surfC)
                               : xfMulTrans(vec2(bB.posX, bB.posY), bB.angle, worldClosest);
                m.normalX = nAtoB.x; m.normalY = nAtoB.y;
                m.pointCount = 1u;
                m.p0WorldX = wp.x; m.p0WorldY = wp.y; m.p0Depth = depth;
                m.p0LocalAX = la.x; m.p0LocalAY = la.y; m.p0LocalBX = lb.x; m.p0LocalBY = lb.y;
            } else if ((tA == 2u && tB == 0u) || (tA == 0u && tB == 2u)) {
                bool flip = (tA == 0u);
                GpuBody be = flip ? bB : bA;
                GpuBody bc = flip ? bA : bB;
                GpuFixture fe = flip ? fB : fA;
                GpuFixture fc = flip ? fA : fB;
                vec2 w1 = xfMul(vec2(be.posX, be.posY), be.angle, fe.verts[0]);
                vec2 w2 = xfMul(vec2(be.posX, be.posY), be.angle, fe.verts[1]);
                vec2 cWorld = xfMul(vec2(bc.posX, bc.posY), bc.angle, fc.verts[0]);
                vec2 seg = w2 - w1;
                float segLenSq = dot(seg, seg);
                float u = segLenSq > 1e-10 ? clamp(dot(cWorld - w1, seg) / segLenSq, 0.0, 1.0) : 0.0;
                vec2 closest = w1 + seg * u;
                vec2 diff = cWorld - closest;
                float distSq = dot(diff, diff);
                float rSum = fc.radius + fe.radius;
                if (distSq > rSum * rSum) return;
                float dist = sqrt(distSq);
                vec2 nEdgeToCircle = dist > 1e-6 ? diff / dist : normalize(vec2(-seg.y, seg.x));
                float depth = rSum - dist;
                vec2 surfE = closest + nEdgeToCircle * fe.radius;
                vec2 surfC = cWorld - nEdgeToCircle * fc.radius;
                vec2 wp = 0.5 * (surfE + surfC);
                vec2 nAtoB = flip ? -nEdgeToCircle : nEdgeToCircle;
                vec2 la = flip ? xfMulTrans(vec2(bA.posX, bA.posY), bA.angle, surfC)
                               : xfMulTrans(vec2(bA.posX, bA.posY), bA.angle, surfE);
                vec2 lb = flip ? xfMulTrans(vec2(bB.posX, bB.posY), bB.angle, surfE)
                               : xfMulTrans(vec2(bB.posX, bB.posY), bB.angle, surfC);
                m.normalX = nAtoB.x; m.normalY = nAtoB.y;
                m.pointCount = 1u;
                m.p0WorldX = wp.x; m.p0WorldY = wp.y; m.p0Depth = depth;
                m.p0LocalAX = la.x; m.p0LocalAY = la.y; m.p0LocalBX = lb.x; m.p0LocalBY = lb.y;
            } else {
                // Polygon-Polygon or Edge-Polygon
                uint vcA = min(16u, fA.vertCount);
                uint vcB = min(16u, fB.vertCount);
                if (vcA < 2u || vcB < 2u) return;
                float extraRadius = (tA == 2u ? fA.radius : 0.0) + (tB == 2u ? fB.radius : 0.0);

                vec2 posA = vec2(bA.posX, bA.posY);
                vec2 posB = vec2(bB.posX, bB.posY);
                uint edgeA = 0u;
                float sepA = findMaxSep(posA, bA.angle, vcA, fA.verts, fA.normals, posB, bB.angle, vcB, fB.verts, edgeA);
                if (sepA > extraRadius) return;
                uint edgeB = 0u;
                float sepB = findMaxSep(posB, bB.angle, vcB, fB.verts, fB.normals, posA, bA.angle, vcA, fA.verts, edgeB);
                if (sepB > extraRadius) return;

                bool flip = (sepB > sepA + 1e-4);
                vec2 posRef = flip ? posB : posA;
                float angRef = flip ? bB.angle : bA.angle;
                uint vcRef = flip ? vcB : vcA;
                uint refEdge = flip ? edgeB : edgeA;
                vec2 refV1L = flip ? fB.verts[refEdge] : fA.verts[refEdge];
                vec2 refV2L = flip ? fB.verts[(refEdge + 1u) % vcRef] : fA.verts[(refEdge + 1u) % vcRef];
                vec2 refNL = flip ? fB.normals[refEdge] : fA.normals[refEdge];

                vec2 posInc = flip ? posA : posB;
                float angInc = flip ? bA.angle : bB.angle;
                uint vcInc = flip ? vcA : vcB;

                vec2 refV1 = xfMul(posRef, angRef, refV1L);
                vec2 refV2 = xfMul(posRef, angRef, refV2L);
                vec2 refNW = rotMul(angRef, refNL);
                vec2 tangent = refV2 - refV1;
                float tLen = length(tangent);
                if (tLen < 1e-7) return;
                tangent /= tLen;

                vec2 refNInInc = rotMulTrans(angInc, refNW);
                uint incEdge = 0u;
                float minDot = 1e20;
                for (uint i = 0u; i < vcInc; i++) {
                    vec2 inN = flip ? fA.normals[i] : fB.normals[i];
                    float d = dot(refNInInc, inN);
                    if (d < minDot) { minDot = d; incEdge = i; }
                }

                vec2 incV0L = flip ? fA.verts[incEdge] : fB.verts[incEdge];
                vec2 incV1L = flip ? fA.verts[(incEdge + 1u) % vcInc] : fB.verts[(incEdge + 1u) % vcInc];
                vec2 inc0 = xfMul(posInc, angInc, incV0L);
                vec2 inc1 = xfMul(posInc, angInc, incV1L);

                const float sideEps = 1e-4;
                vec2 c10; vec2 c11;
                if (clipSegment(inc0, inc1, -tangent, -dot(refV1, tangent) + sideEps, c10, c11) < 2) return;
                vec2 c20; vec2 c21;
                if (clipSegment(c10, c11, tangent, dot(refV2, tangent) + sideEps, c20, c21) < 2) return;

                vec2 mNormal = flip ? -refNW : refNW;
                m.normalX = mNormal.x;
                m.normalY = mNormal.y;

                vec2 cps[2];
                cps[0] = c20;
                cps[1] = c21;
                for (uint k = 0u; k < 2u; k++) {
                    vec2 cp = cps[k];
                    float sep = dot(cp - refV1, refNW) - extraRadius;
                    if (sep <= 0.0) {
                        float depth = -sep;
                        vec2 surfRef = cp - refNW * (sep + extraRadius);
                        vec2 surfInc = cp - refNW * extraRadius;
                        vec2 wp = 0.5 * (surfRef + surfInc);
                        vec2 la = flip ? xfMulTrans(posA, bA.angle, surfInc) : xfMulTrans(posA, bA.angle, surfRef);
                        vec2 lb = flip ? xfMulTrans(posB, bB.angle, surfRef) : xfMulTrans(posB, bB.angle, surfInc);
                        if (m.pointCount == 0u) {
                            m.p0WorldX = wp.x; m.p0WorldY = wp.y; m.p0Depth = depth;
                            m.p0LocalAX = la.x; m.p0LocalAY = la.y; m.p0LocalBX = lb.x; m.p0LocalBY = lb.y;
                        } else {
                            m.p1WorldX = wp.x; m.p1WorldY = wp.y; m.p1Depth = depth;
                            m.p1LocalAX = la.x; m.p1LocalAY = la.y; m.p1LocalBX = lb.x; m.p1LocalBY = lb.y;
                        }
                        m.pointCount++;
                    }
                }
            }

            if (m.pointCount > 0u) {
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
        layout(std430, set = 0, binding = 0) buffer Bodies { GpuBody bodies[]; };
        layout(std430, set = 0, binding = 1) readonly buffer BodyFlags { uint bodyFlags[]; };
        layout(std430, set = 0, binding = 4) buffer Manifolds { uint manifoldCount; uint mPad0; uint mPad1; uint mPad2; GpuManifold manifolds[]; };
        layout(std430, set = 0, binding = 5) buffer Scratch { int scratchInts[]; };
        layout(push_constant) uniform Params {
            float dt;
            float paramF;
            uint bodyCount;
            uint maxManifolds;
            uint mode;
            uint targetColor;
            uint param0;
            uint param1;
        };

        const float FIXED_SCALE = 65536.0;

        vec2 getWorldCenter(GpuBody b) {
            float c = cos(b.angle);
            float s = sin(b.angle);
            return vec2(
                (c * b.localCenterX - s * b.localCenterY) + b.posX,
                (s * b.localCenterX + c * b.localCenterY) + b.posY
            );
        }

        void main() {
            uint i = gl_GlobalInvocationID.x;
            uint mCount = min(manifoldCount, maxManifolds);

            if (mode == 0u) {
                // Graph coloring phase A: uncolored active manifolds propose priority on dynamic bodies
                if (i >= mCount) return;
                GpuManifold m = manifolds[i];
                if (m.isSensor != 0u || m.color != 0xFFFFFFFFu) return;
                int prio = int(m.prio);
                if ((bodyFlags[m.bodyA] & 3u) == 2u) {
                    atomicMax(scratchInts[m.bodyA * 4u], prio);
                }
                if ((bodyFlags[m.bodyB] & 3u) == 2u) {
                    atomicMax(scratchInts[m.bodyB * 4u], prio);
                }
                return;
            }

            if (mode == 1u) {
                // Graph coloring phase B: claim targetColor if winner on both dynamic bodies
                if (i >= mCount) return;
                GpuManifold m = manifolds[i];
                if (m.isSensor != 0u || m.color != 0xFFFFFFFFu) return;
                int prio = int(m.prio);
                bool dynA = (bodyFlags[m.bodyA] & 3u) == 2u;
                bool dynB = (bodyFlags[m.bodyB] & 3u) == 2u;
                bool winA = !dynA || (scratchInts[m.bodyA * 4u] == prio);
                bool winB = !dynB || (scratchInts[m.bodyB * 4u] == prio);
                if (winA && winB) {
                    manifolds[i].color = targetColor;
                }
                return;
            }

            if (mode == 2u) {
                // Graph-colored Gauss-Seidel velocity solve (race-free direct float writes)
                if (i >= mCount) return;
                GpuManifold m = manifolds[i];
                if (m.isSensor != 0u || m.color != targetColor) return;

                GpuBody bA = bodies[m.bodyA];
                GpuBody bB = bodies[m.bodyB];
                float invMA = bA.invMass;
                float invMB = bB.invMass;
                float invIA = ((bodyFlags[m.bodyA] & 16u) != 0u) ? 0.0 : bA.invInertia;
                float invIB = ((bodyFlags[m.bodyB] & 16u) != 0u) ? 0.0 : bB.invInertia;
                if (invMA + invMB + invIA + invIB <= 0.0) return;

                vec2 wcA = getWorldCenter(bA);
                vec2 wcB = getWorldCenter(bB);
                vec2 normal = vec2(m.normalX, m.normalY);
                vec2 tangent = vec2(normal.y, -normal.x);

                for (uint pt = 0u; pt < m.pointCount; pt++) {
                    vec2 wp = (pt == 0u) ? vec2(m.p0WorldX, m.p0WorldY) : vec2(m.p1WorldX, m.p1WorldY);
                    float oldJn = (pt == 0u) ? m.p0NormalImpulse : m.p1NormalImpulse;
                    float oldJt = (pt == 0u) ? m.p0TangentImpulse : m.p1TangentImpulse;

                    vec2 rA = wp - wcA;
                    vec2 rB = wp - wcB;
                    vec2 vA = vec2(bA.velX - bA.angularVel * rA.y, bA.velY + bA.angularVel * rA.x);
                    vec2 vB = vec2(bB.velX - bB.angularVel * rB.y, bB.velY + bB.angularVel * rB.x);
                    vec2 rv = vB - vA;

                    float vn = dot(rv, normal);
                    float rnA = rA.x * normal.y - rA.y * normal.x;
                    float rnB = rB.x * normal.y - rB.y * normal.x;
                    float kN = invMA + invMB + invIA * rnA * rnA + invIB * rnB * rnB;
                    float massN = (kN > 1e-8) ? (1.0 / kN) : 0.0;

                    float bounceBias = (vn < -0.5) ? (-m.restitution * vn) : 0.0;
                    float dJn = massN * (-vn + bounceBias);
                    float newJn = max(0.0, oldJn + dJn);
                    float deltaJn = newJn - oldJn;

                    vec2 P = normal * deltaJn;
                    bA.velX -= P.x * invMA;
                    bA.velY -= P.y * invMA;
                    bA.angularVel -= invIA * (rA.x * P.y - rA.y * P.x);
                    bB.velX += P.x * invMB;
                    bB.velY += P.y * invMB;
                    bB.angularVel += invIB * (rB.x * P.y - rB.y * P.x);

                    vec2 tvA = vec2(bA.velX - bA.angularVel * rA.y, bA.velY + bA.angularVel * rA.x);
                    vec2 tvB = vec2(bB.velX - bB.angularVel * rB.y, bB.velY + bB.angularVel * rB.x);
                    vec2 trv = tvB - tvA;
                    float vt = dot(trv, tangent);
                    float rtA = rA.x * tangent.y - rA.y * tangent.x;
                    float rtB = rB.x * tangent.y - rB.y * tangent.x;
                    float kT = invMA + invMB + invIA * rtA * rtA + invIB * rtB * rtB;
                    float massT = (kT > 1e-8) ? (1.0 / kT) : 0.0;

                    float dJt = -vt * massT;
                    float maxJt = m.friction * newJn;
                    float newJt = clamp(oldJt + dJt, -maxJt, maxJt);
                    float deltaJt = newJt - oldJt;

                    vec2 Pt = tangent * deltaJt;
                    bA.velX -= Pt.x * invMA;
                    bA.velY -= Pt.y * invMA;
                    bA.angularVel -= invIA * (rA.x * Pt.y - rA.y * Pt.x);
                    bB.velX += Pt.x * invMB;
                    bB.velY += Pt.y * invMB;
                    bB.angularVel += invIB * (rB.x * Pt.y - rB.y * Pt.x);

                    if (pt == 0u) {
                        m.p0NormalImpulse = newJn;
                        m.p0TangentImpulse = newJt;
                    } else {
                        m.p1NormalImpulse = newJn;
                        m.p1TangentImpulse = newJt;
                    }
                }

                bool dynA = (bodyFlags[m.bodyA] & 3u) == 2u;
                bool dynB = (bodyFlags[m.bodyB] & 3u) == 2u;
                if (dynA) {
                    bodies[m.bodyA] = bA;
                }
                if (dynB) {
                    bodies[m.bodyB] = bB;
                }
                manifolds[i] = m;
                return;
            }

            if (mode == 3u) {
                // Jacobi fallback for any overflow manifolds (m.color == 0xFFFFFFFFu)
                if (i >= mCount) return;
                GpuManifold m = manifolds[i];
                if (m.isSensor != 0u || m.color != 0xFFFFFFFFu) return;

                GpuBody bA = bodies[m.bodyA];
                GpuBody bB = bodies[m.bodyB];
                float invMA = bA.invMass;
                float invMB = bB.invMass;
                float invIA = ((bodyFlags[m.bodyA] & 16u) != 0u) ? 0.0 : bA.invInertia;
                float invIB = ((bodyFlags[m.bodyB] & 16u) != 0u) ? 0.0 : bB.invInertia;
                if (invMA + invMB + invIA + invIB <= 0.0) return;

                vec2 wcA = getWorldCenter(bA);
                vec2 wcB = getWorldCenter(bB);
                vec2 normal = vec2(m.normalX, m.normalY);
                vec2 tangent = vec2(normal.y, -normal.x);
                vec2 dvA = vec2(0.0); float dwA = 0.0;
                vec2 dvB = vec2(0.0); float dwB = 0.0;

                for (uint pt = 0u; pt < m.pointCount; pt++) {
                    vec2 wp = (pt == 0u) ? vec2(m.p0WorldX, m.p0WorldY) : vec2(m.p1WorldX, m.p1WorldY);
                    float oldJn = (pt == 0u) ? m.p0NormalImpulse : m.p1NormalImpulse;
                    float oldJt = (pt == 0u) ? m.p0TangentImpulse : m.p1TangentImpulse;

                    vec2 rA = wp - wcA;
                    vec2 rB = wp - wcB;
                    vec2 vA = vec2(bA.velX + dvA.x - (bA.angularVel + dwA) * rA.y, bA.velY + dvA.y + (bA.angularVel + dwA) * rA.x);
                    vec2 vB = vec2(bB.velX + dvB.x - (bB.angularVel + dwB) * rB.y, bB.velY + dvB.y + (bB.angularVel + dwB) * rB.x);
                    vec2 rv = vB - vA;

                    float vn = dot(rv, normal);
                    float rnA = rA.x * normal.y - rA.y * normal.x;
                    float rnB = rB.x * normal.y - rB.y * normal.x;
                    float kN = invMA + invMB + invIA * rnA * rnA + invIB * rnB * rnB;
                    float massN = (kN > 1e-8) ? (1.0 / kN) : 0.0;
                    float bounceBias = (vn < -0.5) ? (-m.restitution * vn) : 0.0;
                    float dJn = massN * (-vn + bounceBias);
                    float newJn = max(0.0, oldJn + dJn);
                    float deltaJn = newJn - oldJn;

                    vec2 P = normal * deltaJn;
                    dvA -= P * invMA;
                    dwA -= invIA * (rA.x * P.y - rA.y * P.x);
                    dvB += P * invMB;
                    dwB += invIB * (rB.x * P.y - rB.y * P.x);

                    vec2 tvA = vec2(bA.velX + dvA.x - (bA.angularVel + dwA) * rA.y, bA.velY + dvA.y + (bA.angularVel + dwA) * rA.x);
                    vec2 tvB = vec2(bB.velX + dvB.x - (bB.angularVel + dwB) * rB.y, bB.velY + dvB.y + (bB.angularVel + dwB) * rB.x);
                    float vt = dot(tvB - tvA, tangent);
                    float rtA = rA.x * tangent.y - rA.y * tangent.x;
                    float rtB = rB.x * tangent.y - rB.y * tangent.x;
                    float kT = invMA + invMB + invIA * rtA * rtA + invIB * rtB * rtB;
                    float massT = (kT > 1e-8) ? (1.0 / kT) : 0.0;
                    float maxJt = m.friction * newJn;
                    float newJt = clamp(oldJt - vt * massT, -maxJt, maxJt);
                    float deltaJt = newJt - oldJt;

                    vec2 Pt = tangent * deltaJt;
                    dvA -= Pt * invMA;
                    dwA -= invIA * (rA.x * Pt.y - rA.y * Pt.x);
                    dvB += Pt * invMB;
                    dwB += invIB * (rB.x * Pt.y - rB.y * Pt.x);

                    if (pt == 0u) {
                        m.p0NormalImpulse = newJn;
                        m.p0TangentImpulse = newJt;
                    } else {
                        m.p1NormalImpulse = newJn;
                        m.p1TangentImpulse = newJt;
                    }
                }
                manifolds[i] = m;

                if (invMA > 0.0 || invIA > 0.0) {
                    atomicAdd(scratchInts[m.bodyA * 4u + 0u], int(round(dvA.x * FIXED_SCALE)));
                    atomicAdd(scratchInts[m.bodyA * 4u + 1u], int(round(dvA.y * FIXED_SCALE)));
                    atomicAdd(scratchInts[m.bodyA * 4u + 2u], int(round(dwA * FIXED_SCALE)));
                    atomicAdd(scratchInts[m.bodyA * 4u + 3u], 1);
                }
                if (invMB > 0.0 || invIB > 0.0) {
                    atomicAdd(scratchInts[m.bodyB * 4u + 0u], int(round(dvB.x * FIXED_SCALE)));
                    atomicAdd(scratchInts[m.bodyB * 4u + 1u], int(round(dvB.y * FIXED_SCALE)));
                    atomicAdd(scratchInts[m.bodyB * 4u + 2u], int(round(dwB * FIXED_SCALE)));
                    atomicAdd(scratchInts[m.bodyB * 4u + 3u], 1);
                }
                return;
            }

            if (mode == 4u) {
                // Apply Jacobi velocity deltas and clear scratch
                if (i >= bodyCount) return;
                int cnt = scratchInts[i * 4u + 3u];
                if (cnt > 0) {
                    float scale = 1.0 / (FIXED_SCALE * float(cnt));
                    bodies[i].velX += float(scratchInts[i * 4u + 0u]) * scale;
                    bodies[i].velY += float(scratchInts[i * 4u + 1u]) * scale;
                    bodies[i].angularVel += float(scratchInts[i * 4u + 2u]) * scale;
                    scratchInts[i * 4u + 0u] = 0;
                    scratchInts[i * 4u + 1u] = 0;
                    scratchInts[i * 4u + 2u] = 0;
                    scratchInts[i * 4u + 3u] = 0;
                }
            }
        }
    """

    const val INTEGRATE_POSITIONS_GLSL: String = """
        #version 450
        layout(local_size_x = 64) in;
        $COMMON_STRUCTS
        layout(std430, set = 0, binding = 0) buffer Bodies { GpuBody bodies[]; };
        layout(std430, set = 0, binding = 1) readonly buffer BodyFlags { uint bodyFlags[]; };
        layout(push_constant) uniform Params {
            float dt;
            float gx;
            float gy;
            uint bodyCount;
            uint fixtureCount;
            uint phase;
            uint param0;
            uint param1;
        };

        void main() {
            uint i = gl_GlobalInvocationID.x;
            if (i >= bodyCount) return;

            GpuBody b = bodies[i];
            uint flags = bodyFlags[i];
            uint bType = flags & 3u;
            bool awake = (flags & 4u) != 0u;
            bool enabled = (flags & 8u) != 0u;
            bool fixedRot = (flags & 16u) != 0u;

            if (enabled && awake && bType != 0u) {
                b.posX += b.velX * dt;
                b.posY += b.velY * dt;
                if (!fixedRot) {
                    b.angle += b.angularVel * dt;
                }
            }
            b.forceX = 0.0;
            b.forceY = 0.0;
            b.torque = 0.0;
            bodies[i] = b;
        }
    """

    const val SOLVE_POSITION_EXPORT_GLSL: String = """
        #version 450
        layout(local_size_x = 64) in;
        $COMMON_STRUCTS
        layout(std430, set = 0, binding = 0) buffer Bodies { GpuBody bodies[]; };
        layout(std430, set = 0, binding = 1) readonly buffer BodyFlags { uint bodyFlags[]; };
        layout(std430, set = 0, binding = 4) readonly buffer Manifolds { uint manifoldCount; uint mPad0; uint mPad1; uint mPad2; GpuManifold manifolds[]; };
        layout(std430, set = 0, binding = 5) buffer Scratch { int scratchInts[]; };
        layout(std430, set = 0, binding = 6) writeonly buffer ExportPoses { float exportData[]; };
        layout(push_constant) uniform Params {
            float dt;
            float paramF;
            uint bodyCount;
            uint maxManifolds;
            uint mode;
            uint targetColor;
            uint param0;
            uint param1;
        };

        const float FIXED_SCALE = 65536.0;

        vec2 xfMul(vec2 pos, float angle, vec2 v) {
            float c = cos(angle);
            float s = sin(angle);
            return vec2(c * v.x - s * v.y + pos.x, s * v.x + c * v.y + pos.y);
        }

        vec2 getWorldCenter(GpuBody b) {
            return xfMul(vec2(b.posX, b.posY), b.angle, vec2(b.localCenterX, b.localCenterY));
        }

        void main() {
            uint i = gl_GlobalInvocationID.x;
            uint mCount = min(manifoldCount, maxManifolds);

            if (mode == 0u) {
                // Graph-colored Baumgarte position solve
                if (i >= mCount) return;
                GpuManifold m = manifolds[i];
                if (m.isSensor != 0u || m.color != targetColor) return;

                GpuBody bA = bodies[m.bodyA];
                GpuBody bB = bodies[m.bodyB];
                float invMA = bA.invMass;
                float invMB = bB.invMass;
                bool dynA = (bodyFlags[m.bodyA] & 3u) == 2u;
                bool dynB = (bodyFlags[m.bodyB] & 3u) == 2u;
                bool fixRotA = (bodyFlags[m.bodyA] & 16u) != 0u;
                bool fixRotB = (bodyFlags[m.bodyB] & 16u) != 0u;
                float invIA = fixRotA ? 0.0 : bA.invInertia;
                float invIB = fixRotB ? 0.0 : bB.invInertia;
                if (invMA + invMB + invIA + invIB <= 0.0) return;

                vec2 normal = vec2(m.normalX, m.normalY);
                for (uint pt = 0u; pt < m.pointCount; pt++) {
                    vec2 la = (pt == 0u) ? vec2(m.p0LocalAX, m.p0LocalAY) : vec2(m.p1LocalAX, m.p1LocalAY);
                    vec2 lb = (pt == 0u) ? vec2(m.p0LocalBX, m.p0LocalBY) : vec2(m.p1LocalBX, m.p1LocalBY);
                    vec2 wA = xfMul(vec2(bA.posX, bA.posY), bA.angle, la);
                    vec2 wB = xfMul(vec2(bB.posX, bB.posY), bB.angle, lb);
                    float sep = dot(wB - wA, normal);
                    float c = clamp(0.4 * (sep + 0.005), -0.2, 0.0);
                    if (c >= 0.0) continue;

                    vec2 wcA = getWorldCenter(bA);
                    vec2 wcB = getWorldCenter(bB);
                    vec2 rA = wA - wcA;
                    vec2 rB = wB - wcB;
                    float rnA = rA.x * normal.y - rA.y * normal.x;
                    float rnB = rB.x * normal.y - rB.y * normal.x;
                    float k = invMA + invMB + invIA * rnA * rnA + invIB * rnB * rnB;
                    if (k <= 1e-8) continue;

                    float imp = -c / k;
                    vec2 P = normal * imp;
                    if (dynA) {
                        bA.posX -= P.x * invMA;
                        bA.posY -= P.y * invMA;
                        if (!fixRotA) bA.angle -= invIA * (rA.x * P.y - rA.y * P.x);
                    }
                    if (dynB) {
                        bB.posX += P.x * invMB;
                        bB.posY += P.y * invMB;
                        if (!fixRotB) bB.angle += invIB * (rB.x * P.y - rB.y * P.x);
                    }
                }
                if (dynA) {
                    bodies[m.bodyA] = bA;
                }
                if (dynB) {
                    bodies[m.bodyB] = bB;
                }
                return;
            }

            if (mode == 1u) {
                // Jacobi position solve for overflow manifolds (color == 0xFFFFFFFFu)
                if (i >= mCount) return;
                GpuManifold m = manifolds[i];
                if (m.isSensor != 0u || m.color != 0xFFFFFFFFu) return;

                GpuBody bA = bodies[m.bodyA];
                GpuBody bB = bodies[m.bodyB];
                float invMA = bA.invMass;
                float invMB = bB.invMass;
                bool dynA = (bodyFlags[m.bodyA] & 3u) == 2u;
                bool dynB = (bodyFlags[m.bodyB] & 3u) == 2u;
                bool fixRotA = (bodyFlags[m.bodyA] & 16u) != 0u;
                bool fixRotB = (bodyFlags[m.bodyB] & 16u) != 0u;
                float invIA = fixRotA ? 0.0 : bA.invInertia;
                float invIB = fixRotB ? 0.0 : bB.invInertia;
                if (invMA + invMB + invIA + invIB <= 0.0) return;

                vec2 normal = vec2(m.normalX, m.normalY);
                vec2 dpA = vec2(0.0); float daA = 0.0;
                vec2 dpB = vec2(0.0); float daB = 0.0;
                for (uint pt = 0u; pt < m.pointCount; pt++) {
                    vec2 la = (pt == 0u) ? vec2(m.p0LocalAX, m.p0LocalAY) : vec2(m.p1LocalAX, m.p1LocalAY);
                    vec2 lb = (pt == 0u) ? vec2(m.p0LocalBX, m.p0LocalBY) : vec2(m.p1LocalBX, m.p1LocalBY);
                    vec2 wA = xfMul(vec2(bA.posX + dpA.x, bA.posY + dpA.y), bA.angle + daA, la);
                    vec2 wB = xfMul(vec2(bB.posX + dpB.x, bB.posY + dpB.y), bB.angle + daB, lb);
                    float sep = dot(wB - wA, normal);
                    float c = clamp(0.4 * (sep + 0.005), -0.2, 0.0);
                    if (c >= 0.0) continue;

                    vec2 wcA = xfMul(vec2(bA.posX + dpA.x, bA.posY + dpA.y), bA.angle + daA, vec2(bA.localCenterX, bA.localCenterY));
                    vec2 wcB = xfMul(vec2(bB.posX + dpB.x, bB.posY + dpB.y), bB.angle + daB, vec2(bB.localCenterX, bB.localCenterY));
                    vec2 rA = wA - wcA;
                    vec2 rB = wB - wcB;
                    float rnA = rA.x * normal.y - rA.y * normal.x;
                    float rnB = rB.x * normal.y - rB.y * normal.x;
                    float k = invMA + invMB + invIA * rnA * rnA + invIB * rnB * rnB;
                    if (k <= 1e-8) continue;

                    float imp = -c / k;
                    vec2 P = normal * imp;
                    if (dynA) {
                        dpA -= P * invMA;
                        if (!fixRotA) daA -= invIA * (rA.x * P.y - rA.y * P.x);
                    }
                    if (dynB) {
                        dpB += P * invMB;
                        if (!fixRotB) daB += invIB * (rB.x * P.y - rB.y * P.x);
                    }
                }
                if (dynA) {
                    atomicAdd(scratchInts[m.bodyA * 4u + 0u], int(round(dpA.x * FIXED_SCALE)));
                    atomicAdd(scratchInts[m.bodyA * 4u + 1u], int(round(dpA.y * FIXED_SCALE)));
                    atomicAdd(scratchInts[m.bodyA * 4u + 2u], int(round(daA * FIXED_SCALE)));
                    atomicAdd(scratchInts[m.bodyA * 4u + 3u], 1);
                }
                if (dynB) {
                    atomicAdd(scratchInts[m.bodyB * 4u + 0u], int(round(dpB.x * FIXED_SCALE)));
                    atomicAdd(scratchInts[m.bodyB * 4u + 1u], int(round(dpB.y * FIXED_SCALE)));
                    atomicAdd(scratchInts[m.bodyB * 4u + 2u], int(round(daB * FIXED_SCALE)));
                    atomicAdd(scratchInts[m.bodyB * 4u + 3u], 1);
                }
                return;
            }

            if (mode == 2u) {
                // Apply Jacobi position deltas and clear scratch
                if (i >= bodyCount) return;
                int cnt = scratchInts[i * 4u + 3u];
                if (cnt > 0) {
                    float scale = 1.0 / (FIXED_SCALE * float(cnt));
                    bodies[i].posX += float(scratchInts[i * 4u + 0u]) * scale;
                    bodies[i].posY += float(scratchInts[i * 4u + 1u]) * scale;
                    bodies[i].angle += float(scratchInts[i * 4u + 2u]) * scale;
                    scratchInts[i * 4u + 0u] = 0;
                    scratchInts[i * 4u + 1u] = 0;
                    scratchInts[i * 4u + 2u] = 0;
                    scratchInts[i * 4u + 3u] = 0;
                }
                return;
            }

            // mode == 3u: Export compact pose + velocity (6 floats per body)
            if (i >= bodyCount) return;
            GpuBody b = bodies[i];
            uint base = i * 6u;
            exportData[base + 0u] = b.posX;
            exportData[base + 1u] = b.posY;
            exportData[base + 2u] = b.angle;
            exportData[base + 3u] = b.velX;
            exportData[base + 4u] = b.velY;
            exportData[base + 5u] = b.angularVel;
        }
    """
}
