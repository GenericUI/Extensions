package com.nexustools.genericui.component.media

import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.MediaScreenWakeController
import com.nexustools.genericui.nativeimpl.media.AudioPlayerNativeImpl
import com.nexustools.genericui.nativeimpl.system.ScreenWakeLockNativeImpl
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class RecordingWakeLockNativeImpl : ScreenWakeLockNativeImpl {
    override var isDisposed: Boolean = false
        private set

    private var held: Boolean = false
    var transitions: MutableList<Pair<Boolean, String>> = mutableListOf()

    override val isWakeLockHeld: Boolean
        get() = !isDisposed && held

    override fun setWakeLockEnabled(enabled: Boolean, reason: String) {
        if (isDisposed && enabled) return
        held = !isDisposed && enabled
        transitions.add(held to reason)
    }

    override fun dispose() {
        if (!isDisposed) {
            isDisposed = true
            held = false
        }
    }
}
private class ControllableAudioNativeImpl : AudioPlayerNativeImpl {
    override var isDisposed: Boolean = false
        private set
    private var playingState: Boolean = false
    private var keepScreenOnFlag: Boolean = true
    private var wakeToken: Long = MediaScreenWakeController.allocateToken()
    private var onEndedCallback: (() -> Unit)? = null
    private var onErrorCallback: ((String) -> Unit)? = null
    private var onPlayingChanged: ((Boolean) -> Unit)? = null

    private fun syncWake() {
        MediaScreenWakeController.setTokenActive(wakeToken, !isDisposed && keepScreenOnFlag && playingState)
    }

    override fun setSource(url: String, seekOffsetSeconds: Double) {}
    override fun play() {
        playingState = true
        syncWake()
        onPlayingChanged?.invoke(true)
    }
    override fun pause() {
        playingState = false
        syncWake()
        onPlayingChanged?.invoke(false)
    }
    override fun stop() {
        playingState = false
        syncWake()
        onPlayingChanged?.invoke(false)
    }
    override fun seekTo(seconds: Double) {}
    override fun getCurrentTimeSeconds(): Double = 0.0
    override fun getDurationSeconds(): Double = 60.0
    override fun isPlaying(): Boolean = playingState
    override fun setVolume(volume: Float) {}
    override fun getVolume(): Float = 1f
    override fun attachAudioAnalyzer(analyzer: AudioAnalyzer?) {}
    override fun setOnTimeUpdate(listener: ((Double) -> Unit)?) {}
    override fun setOnEnded(listener: (() -> Unit)?) { onEndedCallback = listener }
    override fun setOnError(listener: ((String) -> Unit)?) { onErrorCallback = listener }
    override fun setOnPlayingStateChanged(listener: ((Boolean) -> Unit)?) { onPlayingChanged = listener }
    override fun setKeepScreenOn(keepScreenOn: Boolean) {
        keepScreenOnFlag = keepScreenOn
        syncWake()
    }
    override fun isKeepScreenOn(): Boolean = keepScreenOnFlag
    override fun bindScreenWakeToken(token: Long) {
        if (token > 0L && token != wakeToken) {
            val prev = wakeToken
            wakeToken = token
            MediaScreenWakeController.releaseToken(prev)
            syncWake()
        }
    }

    fun simulateEnded() {
        playingState = false
        syncWake()
        onPlayingChanged?.invoke(false)
        onEndedCallback?.invoke()
    }

    fun simulateError(msg: String) {
        playingState = false
        syncWake()
        onPlayingChanged?.invoke(false)
        onErrorCallback?.invoke(msg)
    }

    override fun dispose() {
        isDisposed = true
        playingState = false
        MediaScreenWakeController.releaseToken(wakeToken)
    }
}

@JestSuite
val mediaScreenWakeLockSuite: JestSuiteNode = jestSuite("MediaScreenWakeLockTest") {
    lateinit var activeWakeLock: RecordingWakeLockNativeImpl

    beforeEach {

        MediaScreenWakeController.releaseAll()
        MediaExtension.resetProvidersForTest()
        activeWakeLock = RecordingWakeLockNativeImpl()
        MediaExtension.registerProviders(
            screenWakeLock = { activeWakeLock }
        )

    }

    afterEach {

        MediaScreenWakeController.releaseAll()
        MediaExtension.resetProvidersForTest()

    }


    it("testKeepScreenOnEnabledByDefaultAndTogglesWithVideoAndAudioPlayback") {

        val video = VideoPlayer("https://example.com/episode.mp4")
        val audio = AudioPlayer("https://example.com/music.mp3")

        expect(video.keepScreenOn).toBe(true)
        expect(audio.keepScreenOn).toBe(true)
        expect(video.getAttribute("data-keep-screen-on")).toEqual("true")

        // Idle loaded players must NOT hold screen wake lock
        expect(MediaScreenWakeController.activePlayerCount).toEqual(0)
        expect(MediaScreenWakeController.isKeepScreenOnActive).toBe(false)
        expect(MediaScreenWakeController.isNativeWakeLockHeld).toBe(false)
        expect(activeWakeLock.isWakeLockHeld).toBe(false)

        // Start VideoPlayer -> wake lock acquired
        video.play()
        expect(MediaScreenWakeController.activePlayerCount).toEqual(1)
        expect(MediaScreenWakeController.isKeepScreenOnActive).toBe(true)
        expect(MediaScreenWakeController.isNativeWakeLockHeld).toBe(true)
        expect(activeWakeLock.isWakeLockHeld).toBe(true)

        // Start AudioPlayer concurrently -> ref count is 2, wake lock remains held
        audio.play()
        expect(MediaScreenWakeController.activePlayerCount).toEqual(2)
        expect(activeWakeLock.isWakeLockHeld).toBe(true)

        // Pause VideoPlayer while AudioPlayer still plays -> wake lock MUST stay held
        video.pause()
        expect(MediaScreenWakeController.activePlayerCount).toEqual(1)
        expect(activeWakeLock.isWakeLockHeld).toBe(true)

        // Pause AudioPlayer -> all active players paused -> wake lock released immediately
        audio.pause()
        expect(MediaScreenWakeController.activePlayerCount).toEqual(0)
        expect(MediaScreenWakeController.isKeepScreenOnActive).toBe(false)
        expect(activeWakeLock.isWakeLockHeld).toBe(false)

        video.dispose()
        audio.dispose()

    }


    it("testDisablingKeepScreenOnMidPlaybackReleasesAndReEnablingReacquiresWakeLock") {

        val video = VideoPlayer("https://example.com/live.mp4")
        video.play()
        expect(video.isPlaying).toBe(true)
        expect(activeWakeLock.isWakeLockHeld).toBe(true)

        // Turn off keepScreenOn while still playing -> wake lock releases immediately, video stays playing
        video.keepScreenOn = false
        expect(video.getAttribute("data-keep-screen-on")).toEqual("false")
        expect(video.isPlaying).toBe(true)
        expect(MediaScreenWakeController.activePlayerCount).toEqual(0)
        expect(activeWakeLock.isWakeLockHeld).toBe(false)

        // Turn keepScreenOn back on while still playing -> wake lock re-acquires immediately
        video.keepScreenOn = true
        expect(video.getAttribute("data-keep-screen-on")).toEqual("true")
        expect(MediaScreenWakeController.activePlayerCount).toEqual(1)
        expect(activeWakeLock.isWakeLockHeld).toBe(true)

        // Dispose while playing -> releases immediately
        video.dispose()
        expect(MediaScreenWakeController.activePlayerCount).toEqual(0)
        expect(activeWakeLock.isWakeLockHeld).toBe(false)

    }


    it("testSharedTokenBindingPreventsDoubleCountingAndReleasesOnNativeEndOrError") {

        var latestAudioNative: ControllableAudioNativeImpl? = null
        MediaExtension.registerProviders(
            audioPlayer = {
                ControllableAudioNativeImpl().also { latestAudioNative = it }
            },
            screenWakeLock = { activeWakeLock }
        )
        try {
            val audio = AudioPlayer("https://example.com/track.flac")
            audio.play()
            // Must count as 1 active player (not 2!) thanks to bindScreenWakeToken
            expect(MediaScreenWakeController.activePlayerCount).toEqual(1)
            expect(activeWakeLock.isWakeLockHeld).toBe(true)

            // Natural end from native player releases wake lock immediately
            latestAudioNative?.simulateEnded()
            expect(audio.isPlaying).toBe(false)
            expect(MediaScreenWakeController.activePlayerCount).toEqual(0)
            expect(activeWakeLock.isWakeLockHeld).toBe(false)

            // Resume and simulate native playback error -> releases wake lock immediately
            audio.play()
            expect(MediaScreenWakeController.activePlayerCount).toEqual(1)
            expect(activeWakeLock.isWakeLockHeld).toBe(true)

            latestAudioNative?.simulateError("network lost")
            expect(audio.isPlaying).toBe(false)
            expect(MediaScreenWakeController.activePlayerCount).toEqual(0)
            expect(activeWakeLock.isWakeLockHeld).toBe(false)

            audio.dispose()
        } finally {
            MediaScreenWakeController.releaseAll()
            MediaExtension.resetProvidersForTest()
        }

    }
}
