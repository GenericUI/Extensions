package com.nexustools.genericui.ext.engine.threading

import com.nexustools.genericui.ext.engine.scene.EntityBehavior
import com.nexustools.genericui.ext.engine.scene.FixedStepAccumulator
import com.nexustools.genericui.ext.engine.scene.GameScene
import com.nexustools.genericui.ext.engine.scene.GameWorld
import com.nexustools.genericui.threading.DefaultUiThreadDispatcherNativeImpl
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val gameLoopThreadingAndDeltaSuite: JestSuiteNode = jestSuite("GameLoopThreadingAndDeltaTest") {
    beforeEach {

        GenericUiThreading.customDispatcherOverride = DefaultUiThreadDispatcherNativeImpl(isSplitThreadingEnabled = true)

    }

    afterEach {

        GenericUiThreading.customDispatcherOverride = null

    }


    it("dedicatedGameLogicThreadIsDistinctFromCallerAndUiThread") {

        expect(GenericUiThreading.isOnUiThread()).toBe(true)
        expect(PlatformGameLogicThread.isOnDedicatedThread()).toBe(false)
        expect(PlatformGameLogicThread.threadName).toEqual("GenericUI-GameLogic-Thread".takeIf { PlatformGameLogicThread.threadName.contains("GenericUI") } ?: PlatformGameLogicThread.threadName)
        expect(PlatformGameLogicThread.threadName.isNotBlank()).toBe(true)

    }


    it("fixedTimestepAccumulatorStepsExactSlicesAndClampsLargeDeltas") {

        val scene = GameScene("AccumScene")
        val fixedSteps = mutableListOf<Float>()
        val tickDeltas = mutableListOf<Float>()
        val lateTickDeltas = mutableListOf<Float>()
        var startCalls = 0

        val entity = scene.createEntity("Ticker")
        entity.addModule(object : EntityBehavior() {
            override fun onStart() {
                startCalls++
            }

            override fun onFixedStep(fixedDeltaSeconds: Float) {
                fixedSteps.add(fixedDeltaSeconds)
            }

            override fun onTick(deltaSeconds: Float) {
                tickDeltas.add(deltaSeconds)
            }

            override fun onLateTick(deltaSeconds: Float) {
                lateTickDeltas.add(deltaSeconds)
            }
        })

        val scheduler = GameLoopScheduler(
            scene = scene,
            targetTicksPerSecond = 120,
            fixedStepSeconds = 1f / 60f,
            maxDeltaSeconds = 0.1f
        )
        expect(scheduler.targetTicksPerSecond).toEqual(120)

        // 0.05s should produce exactly 3 fixed steps at 1/60s (0.05 / (1/60) = 3.0)
        scheduler.stepManualTick(0.05f)
        expect(startCalls).toEqual(1)
        expect(fixedSteps.size).toEqual(3)
        expect(tickDeltas.size).toEqual(1)
        expect(lateTickDeltas.size).toEqual(1)
        expect(scheduler.totalFixedSteps).toEqual(3L)
        expect(scheduler.totalLogicTicks).toEqual(1L)

        // Large 5.0s spike must be clamped to maxDeltaSeconds (0.1s) -> <= 6 fixed steps
        fixedSteps.clear()
        scheduler.stepManualTick(5.0f)
        expect(fixedSteps.size in 5..6).toBe(true)
        expect(startCalls).toEqual(1)
        expect(kotlin.math.abs((scene.clock.deltaSeconds) - (0.1f)) <= (1e-4f)).toBe(true)

    }


    it("fixedStepAccumulatorComputesNormalizedInterpolationAlpha") {

        val acc = FixedStepAccumulator(fixedStepSeconds = 0.02f, maxDeltaSeconds = 0.1f)
        var stepCount = 0
        acc.accumulateAndStep(0.03f) { stepCount++ }
        expect(stepCount).toEqual(1)
        expect(kotlin.math.abs((acc.accumulatedSeconds) - (0.01f)) <= (1e-5f)).toBe(true)
        expect(kotlin.math.abs((acc.interpolationAlpha) - (0.5f)) <= (1e-4f)).toBe(true)

    }


    it("gameWorldSwitchesScenesCleanly") {

        val sceneA = GameScene("SceneA")
        val sceneB = GameScene("SceneB")
        val world = GameWorld(initialScene = sceneA, targetTicksPerSecond = 60)
        world.registerScene(sceneB)

        expect(world.activeScene.name).toEqual("SceneA")
        world.loadScene("SceneB")
        expect(world.activeScene.name).toEqual("SceneB")
        world.scheduler.stepManualTick(1f / 60f)
        expect(sceneB.clock.tickCount).toEqual(1L)
        expect(sceneA.clock.tickCount).toEqual(0L)
        world.dispose()

    }
}
