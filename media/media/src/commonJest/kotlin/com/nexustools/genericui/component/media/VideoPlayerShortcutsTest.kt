package com.nexustools.genericui.component.media

import com.nexustools.genericui.component.form.TextField
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.event.InputFocusManager
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.abs

@JestSuite
val videoPlayerShortcutsSuite: JestSuiteNode = jestSuite("VideoPlayerShortcutsTest") {
    beforeEach {
        InputFocusManager.reset()
    }

    afterEach {
        InputFocusManager.reset()
    }

    it("bareVideoPlayerDefaultShortcutsHandlePlaybackSeekVolumeMuteFullscreenAndRepeatRules", timeoutMs = 10_000L) {
        GenericUiThreading.runOnLogic {
            val window = Window("Bare VideoPlayer Shortcuts")
        val player = VideoPlayer().apply {
            setSource(
                "https://example.com/bare.mp4",
                MediaSourceOptions(seekOffsetSeconds = 10.0, durationOverrideSeconds = 100.0)
            )
            volume = 0.08f
        }
        window.setContent(VStack().apply { addChild(player) })

        try {
            // Space and K toggle play/pause (repeats ignored)
            val spaceEvent = KeyEvent(key = " ", code = "Space")
            expect(window.dispatchShortcutKeyDown(spaceEvent)).toBe(true)
            expect(spaceEvent.isPropagationStopped).toBe(true)
            expect(spaceEvent.isDefaultPrevented).toBe(true)
            expect(player.isPlaying).toBe(true)

            expect(window.dispatchShortcutKeyDown(KeyEvent(key = " ", code = "Space", isRepeat = true))).toBe(false)
            expect(player.isPlaying).toBe(true)

            expect(window.dispatchShortcutKeyDown(KeyEvent(key = "k"))).toBe(true)
            expect(player.isPlaying).toBe(false)

            // ArrowLeft / J / ArrowRight / L seek by keyboardSeekStepSeconds (default 5.0s, repeats allowed)
            expect(window.dispatchShortcutKeyDown(KeyEvent(key = "ArrowRight"))).toBe(true)
            expect(abs(player.currentTimeSeconds - 15.0) < 0.001).toBe(true)
            expect(window.dispatchShortcutKeyDown(KeyEvent(key = "l", isRepeat = true))).toBe(true)
            expect(abs(player.currentTimeSeconds - 20.0) < 0.001).toBe(true)
            expect(window.dispatchShortcutKeyDown(KeyEvent(key = "ArrowLeft"))).toBe(true)
            expect(abs(player.currentTimeSeconds - 15.0) < 0.001).toBe(true)
            expect(window.dispatchShortcutKeyDown(KeyEvent(key = "j", isRepeat = true))).toBe(true)
            expect(abs(player.currentTimeSeconds - 10.0) < 0.001).toBe(true)

            // Custom keyboardSeekStepSeconds & keyboardVolumeStep
            player.keyboardSeekStepSeconds = 12.0
            expect(window.dispatchShortcutKeyDown(KeyEvent(key = "ArrowRight"))).toBe(true)
            expect(abs(player.currentTimeSeconds - 22.0) < 0.001).toBe(true)

            // ArrowDown clamps to 0 and auto-mutes at <= 0f; ArrowUp unmutes and clamps to 1f
            expect(window.dispatchShortcutKeyDown(KeyEvent(key = "ArrowDown"))).toBe(true)
            expect(abs(player.volume - 0.03f) < 0.001f).toBe(true)
            expect(player.isMuted).toBe(false)

            expect(window.dispatchShortcutKeyDown(KeyEvent(key = "ArrowDown", isRepeat = true))).toBe(true)
            expect(abs(player.volume - 0.0f) < 0.001f).toBe(true)
            expect(player.isMuted).toBe(true)

            expect(window.dispatchShortcutKeyDown(KeyEvent(key = "ArrowUp"))).toBe(true)
            expect(abs(player.volume - 0.05f) < 0.001f).toBe(true)
            expect(player.isMuted).toBe(false)

            player.volume = 0.98f
            expect(window.dispatchShortcutKeyDown(KeyEvent(key = "ArrowUp", isRepeat = true))).toBe(true)
            expect(abs(player.volume - 1.0f) < 0.001f).toBe(true)

            // M toggles mute (no repeat); F toggles fullscreen (no repeat)
            expect(window.dispatchShortcutKeyDown(KeyEvent(key = "m"))).toBe(true)
            expect(player.isMuted).toBe(true)
            expect(window.dispatchShortcutKeyDown(KeyEvent(key = "m", isRepeat = true))).toBe(false)
            expect(player.isMuted).toBe(true)

            expect(window.dispatchShortcutKeyDown(KeyEvent(key = "f"))).toBe(true)
            expect(player.isFullscreen()).toBe(true)
            expect(window.dispatchShortcutKeyDown(KeyEvent(key = "f", isRepeat = true))).toBe(false)
            expect(player.isFullscreen()).toBe(true)
            expect(window.dispatchShortcutKeyDown(KeyEvent(key = "f"))).toBe(true)
            expect(player.isFullscreen()).toBe(false)

            // Respects keyboardShortcutsEnabled, isVisible, and isEnabled
            player.keyboardShortcutsEnabled = false
            expect(window.dispatchShortcutKeyDown(KeyEvent(key = " ", code = "Space"))).toBe(false)
            player.keyboardShortcutsEnabled = true

            player.isVisible = false
            expect(window.dispatchShortcutKeyDown(KeyEvent(key = " ", code = "Space"))).toBe(false)
            player.isVisible = true

            player.isEnabled = false
            expect(window.dispatchShortcutKeyDown(KeyEvent(key = " ", code = "Space"))).toBe(false)
            player.isEnabled = true
        } finally {
            window.dispose()
        }
        }
    }

    it("videoPlayerShortcutHandlerDelegationInputFocusSuppressionAndFocusedSliderIsolation", timeoutMs = 10_000L) {
        GenericUiThreading.runOnLogic {
            val window = Window("Delegation & Suppression")
        val root = VStack()
        val player = VideoPlayer().apply {
            setSource(
                "https://example.com/delegated.mp4",
                MediaSourceOptions(seekOffsetSeconds = 20.0, durationOverrideSeconds = 100.0)
            )
        }
        val textField = TextField(placeholder = "Search")
        val seekBar = SeekBar(value = 20.0, min = 0.0, max = 100.0, step = 1.0)
        val volumeSlider = ExpandingVolumeSlider(value = 50.0, muted = false)
        root.addChild(player)
        root.addChild(textField)
        root.addChild(seekBar)
        root.addChild(volumeSlider)
        window.setContent(root)

        val log = mutableListOf<String>()
        var wakeCalls = 0
        var allowFullscreenHandler = true
        player.shortcutHandler = object : VideoPlayerShortcutHandler {
            override fun onTogglePlayPause(): Boolean {
                log.add("play_pause")
                return true
            }
            override fun onSeekRelative(deltaSeconds: Double): Boolean {
                log.add("seek:$deltaSeconds")
                return true
            }
            override fun onAdjustVolume(deltaFraction: Float): Boolean {
                log.add("vol:$deltaFraction")
                return true
            }
            override fun onToggleMute(): Boolean {
                log.add("mute")
                return true
            }
            override fun onToggleFullscreen(): Boolean {
                log.add("fs:$allowFullscreenHandler")
                return allowFullscreenHandler
            }
            override fun onWakeOverlay() {
                wakeCalls++
            }
        }

        try {
            expect(window.dispatchShortcutKeyDown(KeyEvent(key = "k"))).toBe(true)
            expect(window.dispatchShortcutKeyDown(KeyEvent(key = "ArrowLeft"))).toBe(true)
            expect(window.dispatchShortcutKeyDown(KeyEvent(key = "ArrowUp"))).toBe(true)
            expect(window.dispatchShortcutKeyDown(KeyEvent(key = "m"))).toBe(true)
            expect(window.dispatchShortcutKeyDown(KeyEvent(key = "f"))).toBe(true)
            expect(log).toEqual(listOf("play_pause", "seek:-5.0", "vol:0.05", "mute", "fs:true"))
            expect(wakeCalls).toEqual(5)

            // Returning false from handler leaves event unconsumed and skips onWakeOverlay()
            allowFullscreenHandler = false
            expect(window.dispatchShortcutKeyDown(KeyEvent(key = "f"))).toBe(false)
            expect(wakeCalls).toEqual(5)
            allowFullscreenHandler = true

            // InputFocusManager text-input focus suppresses all media shortcuts
            textField.isFocused = true
            expect(InputFocusManager.isTypingInTextInput).toBe(true)
            expect(window.dispatchShortcutKeyDown(KeyEvent(key = " ", code = "Space"))).toBe(false)
            expect(window.dispatchShortcutKeyDown(KeyEvent(key = "ArrowRight"))).toBe(false)
            expect(window.dispatchShortcutKeyDown(KeyEvent(key = "f"))).toBe(false)
            expect(wakeCalls).toEqual(5)
            textField.isFocused = false
            expect(InputFocusManager.isTypingInTextInput).toBe(false)

            // Focused SeekBar: Window.dispatchShortcutKeyDown defers arrow keys to SeekBar, never firing VideoPlayer seek
            seekBar.isFocused = true
            val rightArrow = KeyEvent(key = "ArrowRight")
            expect(window.dispatchShortcutKeyDown(rightArrow)).toBe(false)
            window.triggerKeyDown(rightArrow)
            expect(rightArrow.isPropagationStopped).toBe(true)
            expect(rightArrow.isDefaultPrevented).toBe(true)
            expect(abs(seekBar.value - 21.0) < 0.001).toBe(true)
            expect(wakeCalls).toEqual(5)
            seekBar.isFocused = false

            // Focused ExpandingVolumeSlider inner StyledSlider: arrow up adjusts slider without firing VideoPlayer volume
            volumeSlider.internalVolumeSlider().isFocused = true
            val upArrow = KeyEvent(key = "ArrowUp")
            expect(window.dispatchShortcutKeyDown(upArrow)).toBe(false)
            window.triggerKeyDown(upArrow)
            expect(upArrow.isPropagationStopped).toBe(true)
            expect(upArrow.isDefaultPrevented).toBe(true)
            expect(abs(volumeSlider.value - 51.0) < 0.001).toBe(true)
            expect(wakeCalls).toEqual(5)
            volumeSlider.internalVolumeSlider().isFocused = false
        } finally {
            window.dispose()
        }
        }
    }
}
