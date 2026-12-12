package com.nexustools.genericui.component.system

import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.mediacontrols.MediaControlAction
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageSource
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.nativeimpl.system.MediaNotificationNativeImpl
import com.nexustools.genericui.nativeimpl.system.MediaSessionManagerNativeImpl
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class RecordingMediaNotificationNativeImpl : MediaNotificationNativeImpl {
    var configuredChannel: Triple<String, String, String>? = null
    var lastMetadata: Pair<MediaSessionMetadata, Double>? = null
    var lastPlayback: List<Any>? = null
    var lastActions: List<MediaNotificationAction> = emptyList()
    var lastShownId: Int? = null
    var lastCancelledId: Int? = null
    var callbacksSyncCount: Int = 0
    override var isDisposed: Boolean = false

    override fun configureChannel(channelId: String, channelName: String, description: String) {
        configuredChannel = Triple(channelId, channelName, description)
    }

    override fun updateMetadata(metadata: MediaSessionMetadata, durationSeconds: Double) {
        lastMetadata = metadata to durationSeconds
    }

    override fun updatePlaybackState(
        isPlaying: Boolean,
        isBuffering: Boolean,
        positionSeconds: Double,
        durationSeconds: Double
    ) {
        lastPlayback = listOf(isPlaying, isBuffering, positionSeconds, durationSeconds)
    }

    override fun setActions(actions: List<MediaNotificationAction>) {
        lastActions = actions
    }

    override fun setCallbacks(
        onPlay: (() -> Unit)?,
        onPause: (() -> Unit)?,
        onTogglePlayPause: (() -> Unit)?,
        onNext: (() -> Unit)?,
        onPrevious: (() -> Unit)?,
        onStop: (() -> Unit)?,
        onSeekTo: ((Double) -> Unit)?,
        onAction: ((String) -> Unit)?
    ) {
        callbacksSyncCount++
    }

    override fun show(notificationId: Int) {
        lastShownId = notificationId
    }

    override fun cancel(notificationId: Int) {
        lastCancelledId = notificationId
    }

    override fun dispose() {
        isDisposed = true
    }
}

private class RecordingMediaSessionManagerNativeImpl : MediaSessionManagerNativeImpl {
    var lastMetadata: MediaSessionMetadata? = null
    var lastState: Triple<Boolean, Double, Double>? = null
    var callbacksSetCount: Int = 0
    override var isDisposed: Boolean = false

    override fun updateMetadata(metadata: MediaSessionMetadata) {
        lastMetadata = metadata
    }

    override fun updatePlaybackState(isPlaying: Boolean, positionSeconds: Double, durationSeconds: Double) {
        lastState = Triple(isPlaying, positionSeconds, durationSeconds)
    }

    override fun setTransportCallbacks(
        onPlay: (() -> Unit)?,
        onPause: (() -> Unit)?,
        onNext: (() -> Unit)?,
        onPrevious: (() -> Unit)?,
        onSeekTo: ((Double) -> Unit)?
    ) {
        callbacksSetCount++
    }

    override fun dispose() {
        isDisposed = true
    }
}

@JestSuite
val mediaNotificationAndSessionSuite: JestSuiteNode = jestSuite("MediaNotificationAndSessionTest") {
    beforeEach {
        MediaExtension.resetProvidersForTest()
    }

    afterEach {
        MediaExtension.resetProvidersForTest()
    }

    it("covers MediaNotification lifecycle, ImageSource/MediaControlAction actions, callbacks, and MediaSessionManager", timeoutMs = 10_000L) {
        val fakeNotif = RecordingMediaNotificationNativeImpl()
        val fakeSession = RecordingMediaSessionManagerNativeImpl()
        MediaExtension.registerProviders(
            mediaNotification = { fakeNotif },
            mediaSessionManager = { fakeSession }
        )

        val notif = MediaNotification(
            initialChannelId = "ch-1",
            initialChannelName = "Player",
            initialDescription = "Audio controls"
        )
        expect(fakeNotif.configuredChannel).toEqual(Triple("ch-1", "Player", "Audio controls"))

        notif.configureChannel("ch-2", "Podcasts", "Podcast playback")
        expect(notif.channelId).toEqual("ch-2")
        expect(notif.channelName).toEqual("Podcasts")
        expect(notif.channelDescription).toEqual("Podcast playback")

        val meta = MediaSessionMetadata(title = "Episode 1", artist = "Host", album = "Show")
        notif.updateMetadata(meta, durationSeconds = 180.0)
        expect(notif.metadata).toEqual(meta)
        expect(notif.durationSeconds).toEqual(180.0)
        expect(fakeNotif.lastMetadata).toEqual(meta to 180.0)

        notif.updatePlaybackState(isPlaying = true, isBuffering = true, positionSeconds = -5.0, durationSeconds = 200.0)
        expect(notif.isPlaying).toBe(true)
        expect(notif.isBuffering).toBe(true)
        expect(notif.positionSeconds).toEqual(0.0)
        expect(notif.durationSeconds).toEqual(200.0)

        val playIcon = ImageSource.fromBuffer(ImageBuffer(4, 4, PixelFormat.RGBA_8888))
        val actions = listOf(
            MediaNotificationAction(
                id = "play_pause",
                title = "Play/Pause",
                icon = playIcon,
                showInCompactView = true,
                standardAction = MediaControlAction.PLAY_PAUSE
            ),
            MediaNotificationAction(
                id = "next",
                title = "Next",
                icon = null,
                showInCompactView = false,
                standardAction = MediaControlAction.NEXT
            ),
            MediaNotificationAction(
                id = "disconnect",
                title = "Disconnect",
                icon = null,
                showInCompactView = false,
                standardAction = MediaControlAction.STOP
            )
        )
        notif.setActions(actions)
        expect(notif.actions).toEqual(actions)
        expect(fakeNotif.lastActions).toEqual(actions)

        var plays = 0
        var pauses = 0
        var toggles = 0
        var nexts = 0
        var prevs = 0
        var stops = 0
        var sought = -1.0
        val customActions = mutableListOf<String>()

        notif.onPlay = { plays++ }
        notif.onPause = { pauses++ }
        notif.onNext = { nexts++ }
        notif.onPrevious = { prevs++ }
        notif.onStop = { stops++ }
        notif.onSeekTo = { sought = it }
        notif.onAction = { customActions.add(it) }

        // Toggle without explicit onTogglePlayPause routes based on isPlaying
        notif.triggerAction("toggle")
        expect(pauses).toEqual(1)
        notif.updatePlaybackState(isPlaying = false)
        notif.triggerAction("play_pause")
        expect(plays).toEqual(1)
        notif.triggerAction("play")
        notif.triggerAction("pause")
        notif.triggerAction("next")
        notif.triggerAction("skip_previous")
        notif.triggerAction("stop")
        // Configured standardAction = MediaControlAction.STOP routes cleanly without raw string special-casing
        notif.triggerAction("disconnect")
        notif.triggerAction("bookmark")
        expect(plays).toEqual(2)
        expect(pauses).toEqual(2)
        expect(nexts).toEqual(1)
        expect(prevs).toEqual(1)
        expect(stops).toEqual(2)
        expect(customActions.contains("bookmark")).toBe(true)

        // With explicit onTogglePlayPause registered, setCallbacks delegates toggle directly
        notif.setCallbacks(
            onPlay = { plays++ },
            onPause = { pauses++ },
            onTogglePlayPause = { toggles++ },
            onNext = { nexts++ },
            onPrevious = { prevs++ },
            onStop = { stops++ },
            onSeekTo = { sought = it },
            onAction = { customActions.add(it) }
        )
        notif.triggerAction("toggle_play_pause")
        notif.onSeekTo?.invoke(42.0)
        expect(toggles).toEqual(1)
        expect(sought).toEqual(42.0)

        notif.show(2002)
        expect(notif.isShowing).toBe(true)
        expect(notif.activeNotificationId).toEqual(2002)
        expect(fakeNotif.lastShownId).toEqual(2002)

        notif.cancel(2002)
        expect(notif.isShowing).toBe(false)
        expect(fakeNotif.lastCancelledId).toEqual(2002)

        notif.dispose()
        expect(fakeNotif.isDisposed).toBe(true)

        // MediaSessionManager coverage
        val session = MediaSessionManager()
        session.updateMetadata(meta)
        session.updatePlaybackState(isPlaying = true, positionSeconds = 12.0, durationSeconds = 200.0)
        session.setTransportCallbacks(onPlay = {}, onPause = {}, onNext = {}, onPrevious = {}, onSeekTo = {})
        expect(fakeSession.lastMetadata).toEqual(meta)
        expect(fakeSession.lastState).toEqual(Triple(true, 12.0, 200.0))
        expect(fakeSession.callbacksSetCount).toEqual(1)
        session.dispose()
        expect(fakeSession.isDisposed).toBe(true)
    }
}
