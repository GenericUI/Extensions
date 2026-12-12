package com.nexustools.genericui.ext.media.overlay

import com.nexustools.genericui.component.composite.Composite
import com.nexustools.genericui.component.media.ExpandingVolumeSlider
import com.nexustools.genericui.component.media.SeekBar
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.AbstractContainer
import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.ext.overlay.AbstractOverlay
import com.nexustools.genericui.ext.overlay.MediaOverlayActions
import com.nexustools.genericui.ext.overlay.MediaOverlayControlsSurface
import com.nexustools.genericui.ext.overlay.MediaOverlayState
import com.nexustools.genericui.ext.overlay.OverlayState
import com.nexustools.genericui.ext.overlay.OverlayTimeFormatter
import kotlin.math.roundToInt

/**
 * Attaches `:extensions:media:media`'s [SeekBar] (with hover timestamp preview via
 * [MediaOverlayControlsSurface.showScrubPreview]) and optional 3-wave [ExpandingVolumeSlider]
 * into any [MediaOverlayControlsSurface] while staying synchronized with [AbstractOverlay.state]
 * via [AbstractOverlay.addStateObserver].
 */
class MediaOverlayControlsBinder(
    val surface: MediaOverlayControlsSurface,
    val overlay: AbstractOverlay = surface as? AbstractOverlay
        ?: throw IllegalArgumentException(
            "Provided MediaOverlayControlsSurface must implement AbstractOverlay unless overlay is explicitly supplied."
        ),
    val includeVolumeSlider: Boolean = true,
    expandedVolumeWidthPx: Int = 92
) : Disposable {

    private var disposedState: Boolean = false
    private var isInternalSync: Boolean = false
    private var currentDurationSec: Double = MediaOverlayState.from(overlay.state)
        .durationSec
        .takeIf { it.isFinite() && it > 0.0 }
        ?: 0.0
    private var lastSyncedVolumePercent: Int = Int.MIN_VALUE
    private var lastSyncedMuted: Boolean? = null
    private val stateObserverDisposable: Disposable

    override val isDisposed: Boolean
        get() = disposedState

    val seekBar: SeekBar = SeekBar(
        value = 0.0,
        min = 0.0,
        max = 100.0,
        step = 0.25
    ).apply {
        addClass("media-overlay-seekbar")
    }

    val volumeSlider: ExpandingVolumeSlider? = if (includeVolumeSlider) {
        val initialMedia = MediaOverlayState.from(overlay.state)
        ExpandingVolumeSlider(
            value = initialMedia.volumePercent.toDouble(),
            muted = initialMedia.isMuted,
            expandedSliderWidthPx = expandedVolumeWidthPx
        )
    } else {
        null
    }

    init {
        isolateSubtree(seekBar)
        volumeSlider?.let { vol ->
            isolateSubtree(vol)
        }
        surface.timelineSlot.addChild(seekBar)
        volumeSlider?.let { surface.leftAccessorySlot.addChild(it) }

        seekBar.onSeekStart = {
            if (!disposedState) {
                surface.timelineSlot.setAttribute("data-scrubbing", "true")
                overlay.autoHideController.notifyUserActivity()
            }
        }
        seekBar.onValueChanged = { targetSec ->
            if (!isInternalSync && !disposedState) {
                overlay.autoHideController.notifyUserActivity()
                if (seekBar.isScrubbing && currentDurationSec > 0.0) {
                    val hoverLabel = OverlayTimeFormatter.formatPosition(targetSec, currentDurationSec)
                    surface.showScrubPreview(seekBar.playedFraction.toDouble(), hoverLabel)
                    surface.setFormattedTime(
                        OverlayTimeFormatter.formatPositionAndDuration(targetSec, currentDurationSec)
                    )
                }
                MediaOverlayActions.from(overlay.actions).onSeekToSec?.invoke(targetSec)
            }
        }
        seekBar.onSeekCommit = { targetSec ->
            if (!disposedState) {
                surface.timelineSlot.setAttribute("data-scrubbing", "false")
                overlay.autoHideController.notifyUserActivity()
                surface.hideScrubPreview()
                MediaOverlayActions.from(overlay.actions).onSeekToSec?.invoke(targetSec)
            }
        }
        seekBar.onTrackHoverMove = { fraction, _ ->
            if (!disposedState) {
                val dur = currentDurationSec
                if (dur > 0.0) {
                    val clamped = fraction.coerceIn(0.0, 1.0)
                    val hoverLabel = OverlayTimeFormatter.formatPosition(clamped * dur, dur)
                    surface.showScrubPreview(clamped, hoverLabel)
                } else {
                    surface.hideScrubPreview()
                }
            }
        }
        seekBar.onTrackHoverExit = {
            if (!disposedState) {
                surface.hideScrubPreview()
            }
        }

        volumeSlider?.let { vol ->
            vol.onValueChanged = { pct ->
                if (!isInternalSync && !disposedState) {
                    overlay.autoHideController.notifyUserActivity()
                    MediaOverlayActions.from(overlay.actions).onVolumeChange?.invoke(pct.roundToInt().coerceIn(0, 100))
                }
            }
            vol.onMuteToggle = {
                if (!isInternalSync && !disposedState) {
                    overlay.autoHideController.notifyUserActivity()
                    MediaOverlayActions.from(overlay.actions).onMuteToggle?.invoke()
                }
            }
            vol.onExpandedChanged = {
                if (!disposedState) {
                    overlay.autoHideController.notifyUserActivity()
                }
            }
        }

        stateObserverDisposable = overlay.addStateObserver { state, _ ->
            syncState(state)
        }
        syncState(overlay.state)
    }

    private fun isolateSubtree(component: AbstractComponent) {
        overlay.inputRouter.isolateInteractiveComponent(component)
        if (component is Composite) {
            for (child in component.internalCompositeChildren()) {
                isolateSubtree(child)
            }
        } else if (component is AbstractContainer) {
            for (child in component.children) {
                isolateSubtree(child)
            }
        }
    }

    fun syncState(state: OverlayState) {
        if (disposedState) return
        val media = MediaOverlayState.from(state)
        val dur = if (media.durationSec.isFinite() && media.durationSec > 0.0) media.durationSec else 0.0
        currentDurationSec = dur
        isInternalSync = true
        try {
            if (dur > 0.0) {
                val targetValue = if (seekBar.isScrubbing) seekBar.value else media.positionSec.coerceIn(0.0, dur)
                seekBar.updateProgressAndBuffer(
                    currentValue = targetValue,
                    maxValue = dur,
                    bufferedEndValue = media.bufferedEndSec.coerceIn(0.0, dur),
                    ranges = media.bufferedRanges.map { it.startSec to it.endSec }
                )
            } else {
                seekBar.updateProgressAndBuffer(
                    currentValue = 0.0,
                    maxValue = 100.0,
                    bufferedEndValue = 0.0,
                    ranges = emptyList()
                )
            }
            volumeSlider?.let { vol ->
                if (!vol.isScrubbing && (media.volumePercent != lastSyncedVolumePercent || media.isMuted != lastSyncedMuted)) {
                    lastSyncedVolumePercent = media.volumePercent
                    lastSyncedMuted = media.isMuted
                    vol.updateVolumeState(media.volumePercent.toDouble(), media.isMuted)
                }
            }
        } finally {
            isInternalSync = false
        }
    }

    fun updateVolumeState(volumePercent: Int, muted: Boolean) {
        if (disposedState) return
        if (volumePercent == lastSyncedVolumePercent && muted == lastSyncedMuted) return
        lastSyncedVolumePercent = volumePercent
        lastSyncedMuted = muted
        isInternalSync = true
        try {
            volumeSlider?.updateVolumeState(volumePercent.toDouble(), muted)
        } finally {
            isInternalSync = false
        }
    }

    override fun dispose() {
        if (disposedState) return
        disposedState = true
        stateObserverDisposable.dispose()
        surface.timelineSlot.setAttribute("data-scrubbing", "false")
        surface.timelineSlot.removeChild(seekBar)
        volumeSlider?.let { vol ->
            surface.leftAccessorySlot.removeChild(vol)
            vol.dispose()
        }
    }
}
