package com.nexustools.genericui.component.system

import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.mediacontrols.MediaControlAction
import com.nexustools.genericui.nativeimpl.system.MediaNotificationNativeImpl

/**
 * First-class multiplatform media playback and casting notification manager.
 *
 * On Android, integrates with `android.media.session.MediaSession`, `Notification.MediaStyle`,
 * `NotificationChannel`, and foreground `Service.startForeground(..., FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)`.
 */
class MediaNotification(
    initialChannelId: String = "genericui_media_playback",
    initialChannelName: String = "Media Playback",
    initialDescription: String = "Ongoing media playback and casting controls"
) : Disposable {

    private var disposed: Boolean = false

    private var nativeImpl: MediaNotificationNativeImpl? =
        MediaExtension.createMediaNotificationNative()

    var channelId: String = initialChannelId
        private set

    var channelName: String = initialChannelName
        private set

    var channelDescription: String = initialDescription
        private set

    var metadata: MediaSessionMetadata = MediaSessionMetadata(title = "")
        private set

    var isPlaying: Boolean = false
        private set

    var isBuffering: Boolean = false
        private set

    var positionSeconds: Double = 0.0
        private set

    var durationSeconds: Double = 0.0
        private set

    var actions: List<MediaNotificationAction> = emptyList()
        private set

    var isShowing: Boolean = false
        private set

    var activeNotificationId: Int = 1001
        private set

    var onPlay: (() -> Unit)? = null
        set(value) {
            field = value
            syncCallbacksToNative()
        }

    var onPause: (() -> Unit)? = null
        set(value) {
            field = value
            syncCallbacksToNative()
        }

    var onTogglePlayPause: (() -> Unit)? = null
        set(value) {
            field = value
            syncCallbacksToNative()
        }

    var onNext: (() -> Unit)? = null
        set(value) {
            field = value
            syncCallbacksToNative()
        }

    var onPrevious: (() -> Unit)? = null
        set(value) {
            field = value
            syncCallbacksToNative()
        }

    var onStop: (() -> Unit)? = null
        set(value) {
            field = value
            syncCallbacksToNative()
        }

    var onSeekTo: ((Double) -> Unit)? = null
        set(value) {
            field = value
            syncCallbacksToNative()
        }

    var onAction: ((String) -> Unit)? = null
        set(value) {
            field = value
            syncCallbacksToNative()
        }

    init {
        nativeImpl?.configureChannel(channelId, channelName, channelDescription)
    }

    fun configureChannel(channelId: String, channelName: String, description: String = "") {
        this.channelId = channelId
        this.channelName = channelName
        this.channelDescription = description
        ensureNativeImpl()?.configureChannel(channelId, channelName, description)
    }

    fun updateMetadata(metadata: MediaSessionMetadata, durationSeconds: Double = this.durationSeconds) {
        this.metadata = metadata
        if (durationSeconds >= 0.0) {
            this.durationSeconds = durationSeconds
        }
        ensureNativeImpl()?.updateMetadata(metadata, this.durationSeconds)
    }

    fun updatePlaybackState(
        isPlaying: Boolean,
        isBuffering: Boolean = false,
        positionSeconds: Double = this.positionSeconds,
        durationSeconds: Double = this.durationSeconds
    ) {
        this.isPlaying = isPlaying
        this.isBuffering = isBuffering
        this.positionSeconds = positionSeconds.coerceAtLeast(0.0)
        this.durationSeconds = durationSeconds.coerceAtLeast(0.0)
        ensureNativeImpl()?.updatePlaybackState(
            isPlaying = this.isPlaying,
            isBuffering = this.isBuffering,
            positionSeconds = this.positionSeconds,
            durationSeconds = this.durationSeconds
        )
    }

    fun setActions(actions: List<MediaNotificationAction>) {
        this.actions = actions.toList()
        ensureNativeImpl()?.setActions(this.actions)
    }

    fun setCallbacks(
        onPlay: (() -> Unit)? = this.onPlay,
        onPause: (() -> Unit)? = this.onPause,
        onTogglePlayPause: (() -> Unit)? = this.onTogglePlayPause,
        onNext: (() -> Unit)? = this.onNext,
        onPrevious: (() -> Unit)? = this.onPrevious,
        onStop: (() -> Unit)? = this.onStop,
        onSeekTo: ((Double) -> Unit)? = this.onSeekTo,
        onAction: ((String) -> Unit)? = this.onAction
    ) {
        this.onPlay = onPlay
        this.onPause = onPause
        this.onTogglePlayPause = onTogglePlayPause
        this.onNext = onNext
        this.onPrevious = onPrevious
        this.onStop = onStop
        this.onSeekTo = onSeekTo
        this.onAction = onAction
        syncCallbacksToNative()
    }

    fun show(notificationId: Int = activeNotificationId) {
        activeNotificationId = notificationId
        isShowing = true
        ensureNativeImpl()?.show(notificationId)
    }

    internal fun internalNativeImpl(): MediaNotificationNativeImpl? = ensureNativeImpl()

    internal fun markForegroundAttached(notificationId: Int) {
        activeNotificationId = notificationId
        isShowing = true
    }

    fun cancel(notificationId: Int = activeNotificationId) {
        isShowing = false
        nativeImpl?.cancel(notificationId)
    }

    /**
     * Triggers an action by its [actionId], invoking both the matching standard transport callback
     * (via [MediaNotificationAction.standardAction] or canonical transport IDs) and [onAction] if registered.
     */
    fun triggerAction(actionId: String) {
        val resolvedAction = actions.firstOrNull { it.id.equals(actionId, ignoreCase = true) }
            ?.standardAction
            ?: resolveStandardControlAction(actionId)
        when (resolvedAction) {
            MediaControlAction.PLAY -> (onPlay ?: onTogglePlayPause)?.invoke()
            MediaControlAction.PAUSE -> (onPause ?: onTogglePlayPause)?.invoke()
            MediaControlAction.PLAY_PAUSE -> {
                val toggle = onTogglePlayPause
                if (toggle != null) {
                    toggle.invoke()
                } else if (isPlaying) {
                    onPause?.invoke()
                } else {
                    onPlay?.invoke()
                }
            }
            MediaControlAction.NEXT -> onNext?.invoke()
            MediaControlAction.PREVIOUS -> onPrevious?.invoke()
            MediaControlAction.STOP -> onStop?.invoke()
            else -> Unit
        }
        onAction?.invoke(actionId)
    }

    private fun ensureNativeImpl(): MediaNotificationNativeImpl? {
        if (disposed) return null
        nativeImpl?.let { return it }
        val created = MediaExtension.createMediaNotificationNative() ?: return null
        nativeImpl = created
        syncStateToNative(created)
        return created
    }

    private fun syncStateToNative(target: MediaNotificationNativeImpl) {
        target.configureChannel(channelId, channelName, channelDescription)
        target.setCallbacks(
            onPlay = onPlay,
            onPause = onPause,
            onTogglePlayPause = onTogglePlayPause,
            onNext = onNext,
            onPrevious = onPrevious,
            onStop = onStop,
            onSeekTo = onSeekTo,
            onAction = onAction
        )
        if (actions.isNotEmpty()) {
            target.setActions(actions)
        }
        if (metadata.title.isNotEmpty() ||
            metadata.artist.isNotEmpty() ||
            metadata.album.isNotEmpty() ||
            metadata.artworkUrl != null
        ) {
            target.updateMetadata(metadata, durationSeconds)
        }
        if (isPlaying || isBuffering || positionSeconds > 0.0 || durationSeconds > 0.0) {
            target.updatePlaybackState(
                isPlaying = isPlaying,
                isBuffering = isBuffering,
                positionSeconds = positionSeconds,
                durationSeconds = durationSeconds
            )
        }
    }

    private fun syncCallbacksToNative() {
        ensureNativeImpl()?.setCallbacks(
            onPlay = onPlay,
            onPause = onPause,
            onTogglePlayPause = onTogglePlayPause,
            onNext = onNext,
            onPrevious = onPrevious,
            onStop = onStop,
            onSeekTo = onSeekTo,
            onAction = onAction
        )
    }

    override fun dispose() {
        disposed = true
        isShowing = false
        nativeImpl?.dispose()
        nativeImpl = null
    }

    companion object {
        internal fun resolveStandardControlAction(actionId: String): MediaControlAction? = when (actionId.lowercase()) {
            "play" -> MediaControlAction.PLAY
            "pause" -> MediaControlAction.PAUSE
            "play_pause", "toggle_play_pause", "toggle" -> MediaControlAction.PLAY_PAUSE
            "next", "skip_next" -> MediaControlAction.NEXT
            "prev", "previous", "skip_previous" -> MediaControlAction.PREVIOUS
            "stop" -> MediaControlAction.STOP
            else -> null
        }
    }
}
