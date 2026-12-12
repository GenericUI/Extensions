package com.nexustools.genericui.ext.overlay

/**
 * Installs standard media playback and viewport keyboard shortcuts onto an [OverlayInputRouter]:
 * - `Space` / `K`: Play/Pause
 * - `ArrowLeft` / `J`: Skip backward [skipDeltaSec]
 * - `ArrowRight` / `L`: Skip forward [skipDeltaSec]
 * - `ArrowUp`: Volume `+[volumeStep]%`
 * - `ArrowDown`: Volume `-[volumeStep]%`
 * - `M`: Toggle mute
 * - `F`: Toggle fullscreen
 */
object MediaOverlayShortcuts {
    const val DEFAULT_SKIP_DELTA_SEC: Double = 5.0
    const val DEFAULT_VOLUME_STEP: Int = 5

    fun install(
        router: OverlayInputRouter,
        skipDeltaSec: Double = DEFAULT_SKIP_DELTA_SEC,
        volumeStep: Int = DEFAULT_VOLUME_STEP
    ) {
        val safeSkip = skipDeltaSec.coerceAtLeast(0.0)
        val safeVolumeStep = volumeStep.coerceAtLeast(1)

        val playPauseAction: (OverlayState, OverlayActions) -> Unit = { state, actions ->
            val mediaState = MediaOverlayState.from(state)
            val mediaActions = MediaOverlayActions.from(actions)
            if (mediaActions.hasPlayPauseHandler) {
                mediaActions.triggerPlayPause(mediaState.isPlaying)
            } else {
                actions.onPrimaryAction?.invoke()
            }
        }
        router.registerShortcut(
            OverlayShortcutBinding(id = "play_pause_space", key = "Space", allowRepeat = false, action = playPauseAction)
        )
        router.registerShortcut(
            OverlayShortcutBinding(id = "play_pause_k", key = "k", allowRepeat = false, action = playPauseAction)
        )

        val seekBackwardAction: (OverlayState, OverlayActions) -> Unit = { state, actions ->
            val mediaState = MediaOverlayState.from(state)
            val mediaActions = MediaOverlayActions.from(actions)
            if (mediaActions.onSkipDeltaSec != null) {
                mediaActions.onSkipDeltaSec.invoke(-safeSkip)
            } else {
                mediaActions.onSeekToSec?.invoke((mediaState.positionSec - safeSkip).coerceAtLeast(0.0))
            }
        }
        router.registerShortcut(
            OverlayShortcutBinding(id = "seek_backward_left", key = "ArrowLeft", action = seekBackwardAction)
        )
        router.registerShortcut(
            OverlayShortcutBinding(id = "seek_backward_j", key = "j", action = seekBackwardAction)
        )

        val seekForwardAction: (OverlayState, OverlayActions) -> Unit = { state, actions ->
            val mediaState = MediaOverlayState.from(state)
            val mediaActions = MediaOverlayActions.from(actions)
            if (mediaActions.onSkipDeltaSec != null) {
                mediaActions.onSkipDeltaSec.invoke(safeSkip)
            } else {
                val nextPos = mediaState.positionSec + safeSkip
                val clamped = if (mediaState.durationSec > 0.0) nextPos.coerceAtMost(mediaState.durationSec) else nextPos
                mediaActions.onSeekToSec?.invoke(clamped)
            }
        }
        router.registerShortcut(
            OverlayShortcutBinding(id = "seek_forward_right", key = "ArrowRight", action = seekForwardAction)
        )
        router.registerShortcut(
            OverlayShortcutBinding(id = "seek_forward_l", key = "l", action = seekForwardAction)
        )

        router.registerShortcut(
            OverlayShortcutBinding(id = "volume_up", key = "ArrowUp") { state, actions ->
                val mediaState = MediaOverlayState.from(state)
                val mediaActions = MediaOverlayActions.from(actions)
                mediaActions.onVolumeChange?.invoke((mediaState.volumePercent + safeVolumeStep).coerceIn(0, 100))
            }
        )
        router.registerShortcut(
            OverlayShortcutBinding(id = "volume_down", key = "ArrowDown") { state, actions ->
                val mediaState = MediaOverlayState.from(state)
                val mediaActions = MediaOverlayActions.from(actions)
                mediaActions.onVolumeChange?.invoke((mediaState.volumePercent - safeVolumeStep).coerceIn(0, 100))
            }
        )
        router.registerShortcut(
            OverlayShortcutBinding(id = "mute_toggle", key = "m", allowRepeat = false) { _, actions ->
                MediaOverlayActions.from(actions).onMuteToggle?.invoke()
            }
        )
        router.registerShortcut(
            OverlayShortcutBinding(id = "fullscreen_toggle", key = "f", allowRepeat = false) { _, actions ->
                actions.onToggleFullscreen?.invoke()
            }
        )
    }
}
