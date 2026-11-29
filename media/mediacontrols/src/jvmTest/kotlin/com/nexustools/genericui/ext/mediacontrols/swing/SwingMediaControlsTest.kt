package com.nexustools.genericui.ext.mediacontrols.swing

import com.nexustools.genericui.ext.mediacontrols.MediaControlAction
import com.nexustools.genericui.ext.mediacontrols.MediaControlEvent
import com.nexustools.genericui.ext.mediacontrols.MediaControlEventSource
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val swingMediaControlsSuite: JestSuiteNode = jestSuite("SwingMediaControlsTest") {

    it("testSwingMultimediaKeyHandling") {

        val session = SwingMediaControlsProvider.createSession()
        val impl = session.nativeImpl as SwingMediaControlsImpl
        val events = mutableListOf<MediaControlEvent>()
        session.addListener { events.add(it) }
        session.activate()

        expect(impl.handleAwtKeyCodes(SwingMediaControlsImpl.RAW_VK_MEDIA_PLAY_PAUSE)).toBe(true)
        expect(impl.handleAwtKeyCodes(0, SwingMediaControlsImpl.XF86_AUDIO_NEXT)).toBe(true)

        expect(events.size).toEqual(2)
        expect(events[0].action).toEqual(MediaControlAction.PLAY_PAUSE)
        expect(events[0].source).toEqual(MediaControlEventSource.KEYBOARD_MEDIA_KEY)
        expect(events[1].action).toEqual(MediaControlAction.NEXT)

        session.dispose()

    }
}
