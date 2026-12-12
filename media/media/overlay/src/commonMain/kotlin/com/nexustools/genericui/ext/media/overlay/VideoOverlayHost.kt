package com.nexustools.genericui.ext.media.overlay

import com.nexustools.genericui.component.media.SubtitleCue
import com.nexustools.genericui.component.media.VideoPlayer
import com.nexustools.genericui.ext.overlay.AbstractOverlay
import com.nexustools.genericui.ext.overlay.OverlayHostBox
import com.nexustools.genericui.ext.pip.PipContentKind
import com.nexustools.genericui.ext.pip.PipTarget

/**
 * Specialized [OverlayHostBox] wrapping a [VideoPlayer], binding its playback state and
 * actions through [VideoPlayerOverlayBinder], targeting the host container for fullscreen mode,
 * and advertising [PipContentKind.VIDEO] via [PipTarget].
 */
open class VideoOverlayHost(
    val videoPlayer: VideoPlayer = VideoPlayer(),
    initialOverlay: AbstractOverlay? = null
) : OverlayHostBox(content = videoPlayer, initialOverlay = initialOverlay), PipTarget {

    override val pipContentKind: PipContentKind
        get() = PipContentKind.VIDEO

    val binder: VideoPlayerOverlayBinder = VideoPlayerOverlayBinder(
        videoPlayer = videoPlayer,
        host = this
    )

    init {
        htmlTag = "genericui:video-overlay-host"
        addClass("genericui-video-overlay-host")
        fullscreenTarget = this
        if (id.isNullOrBlank()) {
            id = "genericui-video-overlay-host-${++instanceCounter}"
        }
    }

    override var forcedVisibility: Boolean?
        get() = super.forcedVisibility
        set(value) {
            val wasHidden = (super.forcedVisibility == false)
            super.forcedVisibility = value
            if (wasHidden && value != false && !isDisposed && !binder.isDisposed) {
                binder.syncStateFromPlayer()
            }
        }

    /**
     * Parses WebVTT (`.vtt`) or SubRip (`.srt`) content and attaches the resulting [SubtitleCue]s
     * to [videoPlayer], updating [state]'s active subtitle cue text.
     */
    fun loadSubtitleContent(vttOrSrtContent: String, trackId: String? = null): List<SubtitleCue> =
        binder.loadSubtitleContent(vttOrSrtContent, trackId)

    /**
     * Attaches pre-parsed [SubtitleCue]s to [videoPlayer].
     */
    fun attachSubtitleCues(cues: List<SubtitleCue>, trackId: String? = null) {
        binder.attachSubtitleCues(cues, trackId)
    }

    override fun dispose() {
        binder.dispose()
        super.dispose()
    }

    companion object {
        private var instanceCounter: Int = 0
    }
}

/**
 * Wraps this [VideoPlayer] in a [VideoOverlayHost] with [overlay] attached.
 */
fun VideoPlayer.attachVideoOverlay(overlay: AbstractOverlay): VideoOverlayHost =
    VideoOverlayHost(videoPlayer = this, initialOverlay = overlay)
