package com.nexustools.genericui.ext.engine.threading

import com.nexustools.genericui.ext.engine.scene.EntityBehavior
import com.nexustools.genericui.ext.engine.scene.GameScene
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val gameLoopDedicatedThreadJvmSuite: JestSuiteNode = jestSuite("GameLoopDedicatedThreadJvmTest") {

    it("asyncTickRunsOnDedicatedDaemonGameLogicThread") {

        val callerThread = Thread.currentThread()
        val scene = GameScene("JvmThreadTest")
        var tickThread: Thread? = null
        var onDedicated = false

        scene.createEntity("Runner").addModule(object : EntityBehavior() {
            override fun onTick(deltaSeconds: Float) {
                tickThread = Thread.currentThread()
                onDedicated = PlatformGameLogicThread.isOnDedicatedThread()
            }
        })

        val scheduler = GameLoopScheduler(scene = scene, targetTicksPerSecond = 60)
        val latch = CountDownLatch(1)
        scheduler.stepAsyncTickOnLogicThread(1f / 60f) {
            latch.countDown()
        }

        expect(latch.await(3, TimeUnit.SECONDS)).toBe(true)
        expect(onDedicated).toBe(true)
        expect(tickThread !== callerThread).toBe(true)
        expect(tickThread!!.isDaemon).toBe(true)
        expect(scheduler.lastTickExecutedOnDedicatedThread).toBe(true)

    }
}
