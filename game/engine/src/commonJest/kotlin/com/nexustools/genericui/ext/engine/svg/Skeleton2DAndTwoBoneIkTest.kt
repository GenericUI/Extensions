package com.nexustools.genericui.ext.engine.svg

import com.nexustools.genericui.ext.engine.animation.AnimationScheduler
import kotlin.math.PI
import kotlin.math.hypot
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val skeleton2DAndTwoBoneIkSuite: JestSuiteNode = jestSuite("Skeleton2DAndTwoBoneIkTest") {

    it("skeletonUpdatesTopologicalForwardKinematicsOutOfOrder") {

        // Deliberately pass child before parent to verify topological ordering
        val forearm = Bone2D("forearm", lengthPx = 30f, localX = 40f, localY = 0f, localAngleRad = 0f, parentName = "upperArm")
        val upperArm = Bone2D("upperArm", lengthPx = 40f, localX = 10f, localY = 20f, localAngleRad = 0f, parentName = null)
        val skeleton = Skeleton2D(listOf(forearm, upperArm), rootOffsetX = 100f, rootOffsetY = 50f)

        expect(kotlin.math.abs((upperArm.worldX) - (110f)) <= (1e-3f)).toBe(true)
        expect(kotlin.math.abs((upperArm.worldY) - (70f)) <= (1e-3f)).toBe(true)
        expect(kotlin.math.abs((forearm.worldX) - (150f)) <= (1e-3f)).toBe(true)
        expect(kotlin.math.abs((forearm.worldY) - (70f)) <= (1e-3f)).toBe(true)
        expect(kotlin.math.abs((forearm.tipX) - (180f)) <= (1e-3f)).toBe(true)
        expect(kotlin.math.abs((forearm.tipY) - (70f)) <= (1e-3f)).toBe(true)

        upperArm.localAngleRad = (PI * 0.5).toFloat()
        skeleton.updateWorldTransforms()
        expect(kotlin.math.abs((forearm.worldX) - (110f)) <= (1e-3f)).toBe(true)
        expect(kotlin.math.abs((forearm.worldY) - (110f)) <= (1e-3f)).toBe(true)
        expect(kotlin.math.abs((forearm.tipX) - (110f)) <= (1e-3f)).toBe(true)
        expect(kotlin.math.abs((forearm.tipY) - (140f)) <= (1e-3f)).toBe(true)

    }


    it("twoBoneIkSolverConvergesWithinHalfPixelAcrossReachableTargets") {

        val skeleton = HumanoidSkeleton2DFactory.create(rootOffsetX = 128f, rootOffsetY = 140f)
        val upper = skeleton.getBone("upperArmR")!!
        val lower = skeleton.getBone("forearmR")!!

        val targetX = upper.worldX + 26f
        val targetY = upper.worldY + 22f

        val result = TwoBoneIkSolver2D.applyToBones(
            skeleton = skeleton,
            upperBoneName = "upperArmR",
            lowerBoneName = "forearmR",
            targetX = targetX,
            targetY = targetY,
            bendDirection = 1f
        )

        expect(result).toBeNotNull(); if (result == null) throw AssertionError("Expected result to be non-null")
        expect(result.reachedTarget).toBe(true)
        val errorPx = hypot(lower.tipX - targetX, lower.tipY - targetY)
        expect(errorPx < 0.5f).toBe(true)

    }


    it("humanoidAnimatorDrivesArmAndLegPosesAndExportsValidSvgMarkup") {

        val skeleton = HumanoidSkeleton2DFactory.create(rootOffsetX = 128f, rootOffsetY = 128f)
        expect(skeleton.getBone("pelvis")).toBeNotNull()
        expect(skeleton.getBone("torso")).toBeNotNull()
        expect(skeleton.getBone("head")).toBeNotNull()
        expect(skeleton.getBone("upperArmL")).toBeNotNull()
        expect(skeleton.getBone("forearmL")).toBeNotNull()
        expect(skeleton.getBone("upperArmR")).toBeNotNull()
        expect(skeleton.getBone("forearmR")).toBeNotNull()
        expect(skeleton.getBone("thighL")).toBeNotNull()
        expect(skeleton.getBone("shinL")).toBeNotNull()
        expect(skeleton.getBone("thighR")).toBeNotNull()
        expect(skeleton.getBone("shinR")).toBeNotNull()

        val animator = SkeletalAnimator2D(skeleton)
        val walk = HumanoidSkeleton2DFactory.createWalkClip(durationSeconds = 0.8f)
        val scheduler = AnimationScheduler()
        animator.play(walk, scheduler = scheduler)

        val legStartX = skeleton.getBone("shinL")!!.tipX
        scheduler.evaluateAtVBlank(1L, 0.0)
        val pose0Angle = skeleton.getBone("thighL")!!.localAngleRad
        scheduler.evaluateAtVBlank(2L, 200.0)
        val poseQuarterAngle = skeleton.getBone("thighL")!!.localAngleRad
        val legQuarterX = skeleton.getBone("shinL")!!.tipX

        expect(pose0Angle != poseQuarterAngle).toBe(true)
        expect(legStartX != legQuarterX).toBe(true)

        val svg = skeleton.exportSvgMarkup(256, 256)
        expect(svg.startsWith("<svg ")).toBe(true)
        expect(svg.contains("viewBox=\"0 0 256 256\"")).toBe(true)
        expect(svg.contains("data-bone=\"head\"")).toBe(true)
        expect(svg.contains("data-bone=\"thighL\"")).toBe(true)
        expect(svg.endsWith("</svg>")).toBe(true)

    }
}
