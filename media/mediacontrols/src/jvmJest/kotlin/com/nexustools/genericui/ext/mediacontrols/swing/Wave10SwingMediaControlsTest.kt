package com.nexustools.genericui.ext.mediacontrols.swing

import com.nexustools.genericui.ext.mediacontrols.MediaControlAction
import com.nexustools.genericui.ext.mediacontrols.MediaControlEvent
import com.nexustools.genericui.ext.mediacontrols.MediaControlListener
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.event.KeyEvent
import javax.swing.JPanel

@JestSuite
val wave10SwingMediaControlsSuite: JestSuiteNode = jestSuite("Wave10SwingMediaControlsTest") {

    it("covers SwingMediaControlsImpl headless sync branch, keyEventDispatcher lambda, and active dispose cleanup", timeoutMs = 10_000L) {
        val headlessImpl = SwingMediaControlsImpl()
        headlessImpl.headlessOverrideForTests = true
        headlessImpl.setActive(true)
        expect(headlessImpl.isActive()).toBe(true)
        headlessImpl.dispose()

        val activeImpl = SwingMediaControlsImpl()
        val events = ArrayList<MediaControlEvent>()
        activeImpl.setListener(MediaControlListener { events.add(it) })
        activeImpl.headlessOverrideForTests = false
        activeImpl.setActive(true)

        val panel = JPanel()
        val pressedMatch = KeyEvent(
            panel,
            KeyEvent.KEY_PRESSED,
            System.currentTimeMillis(),
            0,
            KeyEvent.VK_AGAIN,
            KeyEvent.CHAR_UNDEFINED
        )
        val released = KeyEvent(
            panel,
            KeyEvent.KEY_RELEASED,
            System.currentTimeMillis(),
            0,
            KeyEvent.VK_AGAIN,
            KeyEvent.CHAR_UNDEFINED
        )
        expect(activeImpl.dispatchKeyEventForTests(pressedMatch)).toBe(true)
        expect(activeImpl.dispatchKeyEventForTests(released)).toBe(false)
        expect(events.size).toEqual(1)
        expect(events[0].action).toEqual(MediaControlAction.PLAY_PAUSE)

        // Dispose directly while active so dispatcherInstalled cleanup runs
        activeImpl.dispose()
        expect(activeImpl.isDisposed).toBe(true)
    }
}
