package com.nexustools.genericui.ext.overlay

import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.feedback.Spinner
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.LayerAlignment
import com.nexustools.genericui.component.layout.LayerConstraint
import com.nexustools.genericui.component.layout.Spacer
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.AbstractContainer
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.BootstrapHeight
import com.nexustools.genericui.enums.bootstrap.BootstrapWidth
import com.nexustools.genericui.enums.bootstrap.DisplayMode
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.JustifyContent
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.bootstrap.SpacingScale
import com.nexustools.genericui.enums.bootstrap.TextOverflow
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssLength
import kotlin.math.roundToInt

/**
 * YouTube-style 3-zone player/stage overlay built atop [FadingOverlay].
 *
 * Structure:
 * - Unified `.overlay-fading-root` (`this`): embeds [windowTitleBar] (`zIndex = 25`) and
 *   [hudControlsContainer] (`zIndex = 10`, `data-overlay-role = "controls-layer"` containing
 *   [topBar], [centerZone], and [bottomBar]), fading atomically together when `"hidden"` is
 *   toggled by [autoHideController] (zero $\alpha^2$ double fade and zero sticky titlebar).
 * - Persistent stage layers ([subtitleBanner] `zIndex = 15`, [loadingSpinner] `zIndex = 18`):
 *   mounted via [addPersistentElement] into `OverlayHostBox.persistentOverlayRoot` at `opacity = 1`
 *   so captions and buffering indicators remain visible even while the HUD fades out.
 * - Registered popovers (`zIndex = 30`): managed via [registerPopoverLayer], [setPopoverOpen], and
 *   [closeAllPopovers], automatically pinning/unpinning [autoHideController].
 */
open class YoutubePlayerOverlay(
    val config: YoutubeOverlayConfig = YoutubeOverlayConfig(),
    tagName: String = "genericui:youtube-overlay",
    classPrefix: String = "gui-overlay overlay-fading-root player-overlay"
) : FadingOverlay(
    tagName = tagName,
    classPrefix = classPrefix,
    autoHideSpec = config.autoHideSpec
), ResponsiveOverlayLayoutTarget, MediaOverlayControlsSurface, OverlayFullscreenTarget {

    var onStopClick: (() -> Unit)? = null
    var onFullscreenToggle: ((Boolean) -> Unit)? = null
    override var onCursorVisibilityChanged: ((Boolean) -> Unit)? = null
    var isScrubbingProvider: (() -> Boolean)? = null
    var responsiveDifferenceSpec: HybridOverlayDifferenceSpec = HybridOverlayDifferenceSpec()

    var isCursorVisible: Boolean = true
        private set

    val isHudVisible: Boolean
        get() = autoHideController.isOverlayVisible

    var isLoading: Boolean = false
        private set

    var timelinePlacement: YoutubeTimelinePlacement = config.timelinePlacement
        private set

    override val timelineSlot: AbstractContainer
        get() = timelineContainer

    override val leftAccessorySlot: AbstractContainer
        get() = leftAccessoryContainer

    open override val isScrubbing: Boolean
        get() = isScrubbingProvider?.invoke() == true || timelineContainer.getAttribute("data-scrubbing") == "true"

    private val registeredPopovers = linkedMapOf<String, AbstractComponent>()
    private val openPopoverIds = linkedSetOf<String>()
    private var cursorVisibilityInitialized: Boolean = false
    private var suppressCursorHideOnce: Boolean = false
    private var lastSyncedState: OverlayState = OverlayState()
    private var dispatchingFullscreenToggle: Boolean = false
    private var handlingFullscreenButtonEvent: Boolean = false
    private var lastContainerWidthDp: Int = 0
    private var lastContainerHeightDp: Int = 0
    private var edgeSeekChainTargetSec: Double = 0.0
    var currentScaledMetrics: OverlayScaledMetrics? = null
        private set

    val isAnyPopoverOpen: Boolean
        get() = openPopoverIds.isNotEmpty() || registeredPopovers.values.any { it.isVisible }

    // -------------------------------------------------------------------------
    // Persistent Layers (zIndex = 15 / 16 / 18 in OverlayHostBox.persistentOverlayRoot)
    // -------------------------------------------------------------------------

    val leftSeekFeedbackLabel: Text = Text("« 10s").apply {
        id = "overlay-seek-feedback-left-label"
        addClass("overlay-double-tap-seek-label fw-bold text-white")
        maxLines = 1
    }

    val leftSeekFeedbackPill: StyledContainer = StyledContainer(
        classPrefix = "overlay-double-tap-seek-pill"
    ).apply {
        id = "overlay-seek-feedback-left"
        addClass("overlay-double-tap-seek-pill overlay-double-tap-seek-left")
        setAttribute("data-overlay-role", "seek-feedback-left")
        addChild(leftSeekFeedbackLabel)
        isVisible = false
    }

    val rightSeekFeedbackLabel: Text = Text("10s »").apply {
        id = "overlay-seek-feedback-right-label"
        addClass("overlay-double-tap-seek-label fw-bold text-white")
        maxLines = 1
    }

    val rightSeekFeedbackPill: StyledContainer = StyledContainer(
        classPrefix = "overlay-double-tap-seek-pill"
    ).apply {
        id = "overlay-seek-feedback-right"
        addClass("overlay-double-tap-seek-pill overlay-double-tap-seek-right")
        setAttribute("data-overlay-role", "seek-feedback-right")
        addChild(rightSeekFeedbackLabel)
        isVisible = false
    }

    val subtitleBannerLabel: Text = Text("").apply {
        id = "subtitle-banner-label"
        addClass("subtitle-banner-label text-center fw-semibold")
        bootstrap.textAlignment = com.nexustools.genericui.enums.bootstrap.TextAlignment.CENTER
        maxLines = null
    }

    val subtitleBanner: StyledContainer = StyledContainer(
        classPrefix = "subtitle-banner"
    ).apply {
        id = "subtitle-banner"
        addClass("subtitle-banner text-center fw-semibold")
        setAttribute("data-overlay-role", "caption-banner")
        addChild(subtitleBannerLabel)
        isVisible = false
    }

    // -------------------------------------------------------------------------
    // Auto-Hiding 3-Zone HUD Layer (zIndex = 10 inside unified fading root)
    // -------------------------------------------------------------------------

    val hudControlsContainer: StyledContainer = StyledContainer(
        classPrefix = "player-overlay-controls-layer"
    ).apply {
        id = "player-overlay-controls-layer"
        addClass("player-overlay-controls-layer")
        setAttribute("data-overlay-role", "controls-layer")
        bootstrap.apply {
            padding = SpacingScale.S0
            width = BootstrapWidth.W_100
            height = BootstrapHeight.H_100
            display = DisplayMode.FLEX
            flexDirection = FlexDirection.COLUMN
            justifyContent = JustifyContent.BETWEEN
        }
    }

    // -------------------------------------------------------------------------
    // 1. Top Bar
    // -------------------------------------------------------------------------

    val titleLabel: Text = Text(DEFAULT_TITLE).apply {
        id = "now-playing-show"
        addClass("player-title-label fw-semibold text-truncate")
        bootstrap.textOverflow = TextOverflow.ELLIPSIS
        maxLines = 1
    }

    val subtitleLabel: Text = Text("").apply {
        id = "now-playing-episode"
        addClass("player-subtitle-label small text-white-50 text-truncate")
        bootstrap.textOverflow = TextOverflow.ELLIPSIS
        maxLines = 1
    }

    val statusLabel: Text = Text("").apply {
        id = "now-playing-status"
        addClass("small text-info player-status-label text-truncate")
        bootstrap.textOverflow = TextOverflow.ELLIPSIS
        maxLines = 1
        isVisible = false
    }

    val titleStack: VStack = VStack(gapPx = 2).apply {
        addClass("now-playing-info")
        bootstrap.alignItems = AlignItems.START
        addChild(titleLabel)
        addChild(subtitleLabel)
        addChild(statusLabel)
    }

    val topBadgesContainer: HStack = HStack(gapPx = 6).apply {
        addClass("player-overlay-top-badges")
        bootstrap.alignItems = AlignItems.CENTER
    }

    val topRightActionsRow: HStack = HStack(gapPx = 8).apply {
        addClass("player-overlay-top-actions")
        bootstrap.alignItems = AlignItems.CENTER
    }

    val topBar: StyledContainer = StyledContainer(
        classPrefix = "player-overlay-top"
    ).apply {
        addClass("player-overlay-top")
        setAttribute("data-overlay-role", "top-bar")
        bootstrap.display = DisplayMode.FLEX
        bootstrap.flexDirection = FlexDirection.ROW
        bootstrap.alignItems = AlignItems.CENTER
        bootstrap.justifyContent = JustifyContent.BETWEEN
        isVisible = config.showTopBar
        addChild(titleStack)
        addChild(topBadgesContainer)
        addChild(topRightActionsRow)
    }

    // -------------------------------------------------------------------------
    // 2. Center Zone
    // -------------------------------------------------------------------------

    val loadingSpinner: Spinner = Spinner().apply {
        id = "player-spinner"
        addClass("player-spinner")
        isVisible = false
    }

    val centerPreviousButton: OverlayControlButton = OverlayControlButtons.previous(
        variant = OverlayButtonVariant.CENTER_SECONDARY,
        accentColor = config.accentColor,
        backdropFilter = config.centerButtonBackdropFilter
    ).apply {
        id = "btn-center-previous"
        isVisible = config.showCenterPreviousNext
    }

    val centerRewindButton: OverlayControlButton = OverlayControlButtons.rewind(
        variant = OverlayButtonVariant.CENTER_SECONDARY,
        accentColor = config.accentColor,
        backdropFilter = config.centerButtonBackdropFilter
    ).apply {
        id = "btn-center-rewind"
        isVisible = config.showCenterRewindFastForward
    }

    val centerPlayPauseButton: OverlayPlayPauseButton = OverlayControlButtons.playPause(
        isPlaying = false,
        variant = OverlayButtonVariant.CENTER_PRIMARY,
        accentColor = config.accentColor,
        backdropFilter = config.centerButtonBackdropFilter
    ).apply {
        id = "btn-center-play-pause"
        setAttribute("data-overlay-role", "primary-center-action")
        isVisible = config.showCenterPlayPause
    }

    /**
     * Fixed-width primary center slot so hiding [centerPlayPauseButton] during loading never
     * collapses sibling transport buttons inward.
     */
    val centerPrimarySlot: HStack = HStack(gapPx = 0).apply {
        id = "center-primary-slot"
        addClass("player-center-primary-slot")
        bootstrap.alignItems = AlignItems.CENTER
        bootstrap.justifyContent = JustifyContent.CENTER
        style.overflow = OverflowBehavior.VISIBLE
        isVisible = config.showCenterPlayPause
        addChild(centerPlayPauseButton)
    }

    val centerStopButton: OverlayControlButton = OverlayControlButtons.stop(
        variant = OverlayButtonVariant.CENTER_SECONDARY,
        accentColor = config.accentColor,
        backdropFilter = config.centerButtonBackdropFilter
    ).apply {
        id = "btn-center-stop"
        isVisible = config.showCenterStop
    }

    val centerFastForwardButton: OverlayControlButton = OverlayControlButtons.fastForward(
        variant = OverlayButtonVariant.CENTER_SECONDARY,
        accentColor = config.accentColor,
        backdropFilter = config.centerButtonBackdropFilter
    ).apply {
        id = "btn-center-fast-forward"
        isVisible = config.showCenterRewindFastForward
    }

    val centerNextButton: OverlayControlButton = OverlayControlButtons.next(
        variant = OverlayButtonVariant.CENTER_SECONDARY,
        accentColor = config.accentColor,
        backdropFilter = config.centerButtonBackdropFilter
    ).apply {
        id = "btn-center-next"
        isVisible = config.showCenterPreviousNext
    }

    val centerTransportRow: HStack = HStack(gapPx = 20).apply {
        id = "center-transport-row"
        bootstrap.alignItems = AlignItems.CENTER
        bootstrap.justifyContent = JustifyContent.CENTER
        style.overflow = OverflowBehavior.VISIBLE
        isVisible = config.showCenterTransport
        addChild(centerPreviousButton)
        addChild(centerRewindButton)
        addChild(centerPrimarySlot)
        addChild(centerStopButton)
        addChild(centerFastForwardButton)
        addChild(centerNextButton)
    }

    val centerZone: HStack = HStack(gapPx = 16).apply {
        id = "player-overlay-center"
        addClass("player-overlay-center flex-grow-1 w-100")
        setAttribute("data-overlay-role", "center-zone")
        bootstrap.alignItems = AlignItems.CENTER
        bootstrap.justifyContent = JustifyContent.CENTER
        style.overflow = OverflowBehavior.VISIBLE
        addChild(centerTransportRow)
    }

    // -------------------------------------------------------------------------
    // 3. Bottom Bar
    // -------------------------------------------------------------------------

    val seekHoverLabel: Text = Text("0:00").apply {
        id = "seek-hover-label"
        addClass("seek-hover-label small fw-semibold")
    }

    val seekHoverBubble: StyledContainer = StyledContainer(
        classPrefix = "seek-hover-bubble"
    ).apply {
        id = "seek-hover-bubble"
        addClass("seek-hover-bubble seek-hover-bubble-above")
        setAttribute("data-overlay-role", "hover-bubble")
        addChild(seekHoverLabel)
        isVisible = false
    }

    val timelineContainer: StyledContainer = StyledContainer(
        classPrefix = "player-timeline-container"
    ).apply {
        id = "player-timeline-container"
        addClass("player-timeline-container")
        setAttribute("data-overlay-role", "seek-container")
        bootstrap.display = DisplayMode.FLEX
        bootstrap.flexDirection = FlexDirection.COLUMN
        bootstrap.width = BootstrapWidth.W_100
    }

    private val timelineSpacer: Spacer = Spacer.vertical(6)

    val previousButton: OverlayControlButton = OverlayControlButtons.previous(
        variant = OverlayButtonVariant.CIRCLE_PILL,
        accentColor = config.accentColor
    ).apply {
        id = "btn-previous"
        isVisible = config.showPrevious
    }

    val playPauseButton: OverlayPlayPauseButton = OverlayControlButtons.playPause(
        isPlaying = false,
        variant = OverlayButtonVariant.CIRCLE_PILL,
        accentColor = config.accentColor
    ).apply {
        id = "btn-play-pause"
        isVisible = config.showPlayPause
    }

    val stopButton: OverlayControlButton = OverlayControlButtons.stop(
        variant = OverlayButtonVariant.CIRCLE_PILL,
        accentColor = config.accentColor
    ).apply {
        id = "btn-stop"
        isVisible = config.showStop
    }

    val rewindButton: OverlayControlButton = OverlayControlButtons.rewind(
        variant = OverlayButtonVariant.CIRCLE_PILL,
        accentColor = config.accentColor
    ).apply {
        id = "btn-rewind"
        isVisible = config.showRewind
    }

    val fastForwardButton: OverlayControlButton = OverlayControlButtons.fastForward(
        variant = OverlayButtonVariant.CIRCLE_PILL,
        accentColor = config.accentColor
    ).apply {
        id = "btn-fast-forward"
        isVisible = config.showFastForward
    }

    val nextButton: OverlayControlButton = OverlayControlButtons.next(
        variant = OverlayButtonVariant.CIRCLE_PILL,
        accentColor = config.accentColor
    ).apply {
        id = "btn-next"
        isVisible = config.showNext
    }

    val leftAccessoryContainer: HStack = HStack(gapPx = 8).apply {
        addClass("player-left-accessories")
        bootstrap.alignItems = AlignItems.CENTER
    }

    val timeAccessoryContainer: HStack = HStack(gapPx = 6).apply {
        addClass("player-time-accessories")
        bootstrap.alignItems = AlignItems.CENTER
    }

    val timePillContainer: StyledContainer = OverlayControlButtons.createTimePill(
        initialText = "0:00 / --:--",
        id = "time-pill"
    ).apply {
        isVisible = config.showTimePill
        addChild(timeAccessoryContainer)
    }

    val timeReadoutLabel: Text = timePillContainer.children.firstOrNull { it is Text } as? Text
        ?: Text("0:00 / --:--").also { timePillContainer.addChild(it, 0) }

    val leftControlsRow: HStack = HStack(gapPx = 8).apply {
        addClass("player-controls-left")
        setAttribute("data-overlay-role", "controls-left")
        bootstrap.alignItems = AlignItems.CENTER
        addChild(previousButton)
        addChild(playPauseButton)
        addChild(stopButton)
        addChild(rewindButton)
        addChild(fastForwardButton)
        addChild(nextButton)
        addChild(leftAccessoryContainer)
        addChild(timePillContainer)
    }

    val rightBadgesContainer: HStack = HStack(gapPx = 6).apply {
        addClass("player-right-badges")
        bootstrap.alignItems = AlignItems.CENTER
    }

    val rightPillAccessoryRow: HStack = HStack(gapPx = 4).apply {
        addClass("player-right-pill-accessories")
        bootstrap.alignItems = AlignItems.CENTER
    }

    val fullscreenButton: OverlayFullscreenButton = OverlayControlButtons.fullscreenToggle(
        isFullscreen = false,
        variant = OverlayButtonVariant.INNER_PILL,
        accentColor = config.accentColor
    ).apply {
        id = "btn-fullscreen"
        isVisible = config.showFullscreen
    }

    val rightControlsPill: StyledContainer = OverlayControlButtons.createControlsPill(
        role = "controls-right",
        id = "right-controls-pill"
    ).apply {
        addChild(rightPillAccessoryRow)
        addChild(fullscreenButton)
    }

    val rightControlsRow: HStack = HStack(gapPx = 8).apply {
        addClass("player-controls-right")
        setAttribute("data-overlay-role", "controls-right")
        bootstrap.alignItems = AlignItems.CENTER
        addChild(rightBadgesContainer)
        addChild(rightControlsPill)
    }

    val controlsRow: HStack = HStack(gapPx = 8).apply {
        addClass("player-controls-row")
        setAttribute("data-overlay-role", "controls-row")
        bootstrap.alignItems = AlignItems.CENTER
        addChild(leftControlsRow)
        addChild(Spacer(widthPx = 8, weight = 1f).apply { addClass("ms-auto") })
        addChild(rightControlsRow)
    }

    val bottomBar: StyledContainer = StyledContainer(
        classPrefix = "player-overlay-bottom"
    ).apply {
        addClass("player-overlay-bottom")
        setAttribute("data-overlay-role", "bottom-bar")
        bootstrap.display = DisplayMode.FLEX
        bootstrap.flexDirection = FlexDirection.COLUMN
    }

    init {
        setAttribute("hudVisible", "true")
        setAttribute("popupOpen", "false")
        setAttribute("data-playing", "false")
        setAttribute("data-fullscreen", "false")

        if (config.centerButtonBackdropFilter == null) {
            setCenterTransportBackdropFilter(
                filter = null,
                fillColor = config.centerButtonFillColor,
                borderColor = config.centerButtonBorderColor
            )
        }

        updateActions(OverlayActions(onToggleFullscreen = { requestFullscreenToggle() }))
        wireDefaultTransportListeners()
        setTimelinePlacement(config.timelinePlacement)
        applySquareBoxSize(centerPrimarySlot, 64)
        applySquareBoxSize(loadingSpinner, 64)

        hudControlsContainer.addChild(topBar)
        hudControlsContainer.addChild(centerZone)
        hudControlsContainer.addChild(bottomBar)

        registerTopBarInsetTarget(
            object : OverlayTopBarInsetTarget {
                override fun onWindowTitleBarInsetChanged(heightPx: Int) {
                    applyTopBarWindowTitleBarInset(heightPx)
                }
            }
        )

        MediaOverlayShortcuts.install(
            router = inputRouter,
            skipDeltaSec = config.skipDeltaSeconds
        )
        inputRouter.onSurfaceClick = {
            val mediaState = MediaOverlayState.from(state)
            val mediaActions = MediaOverlayActions.from(actions)
            if (mediaActions.hasPlayPauseHandler) {
                mediaActions.triggerPlayPause(mediaState.isPlaying)
            } else {
                actions.onPrimaryAction?.invoke()
            }
        }
        inputRouter.bindStageSurface(
            component = hudControlsContainer,
            stateProvider = { state },
            actionsProvider = { actions }
        )
        inputRouter.bindStageSurface(
            component = centerZone,
            stateProvider = { state },
            actionsProvider = { actions }
        )
        isolateInteractiveBuiltInControls()

        inputRouter.edgeDoubleTapEnabled = config.doubleTapSeekDeltaSeconds > 0.0
        inputRouter.stageWidthProvider = {
            lastContainerWidthDp.takeIf { it > 0 }?.toFloat()
                ?: getBounds().width.takeIf { it > 0 }?.toFloat()
                ?: 0f
        }
        inputRouter.onEdgeDoubleTap = { edge, tapCount ->
            handleEdgeDoubleTapSeek(edge, tapCount)
        }
        inputRouter.onEdgeTapChainEnded = { edge, _ ->
            updateEdgeDoubleTapSeekFeedbackVisuals(edge, 0.0, active = false)
        }

        autoHideController.targetComponent = this
        autoHideController.extraHiddenClass = "hud-cursor-hidden"
        autoHideController.onVisibilityChanged = { visible, _ ->
            syncHudVisibilityVisuals(visible)
        }

        inputRouter.registerShortcut(
            OverlayShortcutBinding(
                id = "close_popovers_escape",
                key = "Escape",
                allowRepeat = false,
                enabled = { isAnyPopoverOpen }
            ) { _, _ ->
                if (isAnyPopoverOpen) {
                    closeAllPopovers()
                }
            }
        )

        addElement(
            OverlayElement(
                component = hudControlsContainer,
                constraint = LayerConstraint.fill(zIndex = 10, passThroughPointerEvents = false),
                elementId = "controls-layer"
            )
        )
        addPersistentElement(
            OverlayElement(
                component = subtitleBanner,
                constraint = LayerConstraint.float(
                    alignment = LayerAlignment.BOTTOM_CENTER,
                    leftPercent = 50f,
                    bottomPx = 18,
                    zIndex = 15,
                    passThroughPointerEvents = true
                ),
                elementId = "subtitle-banner"
            )
        )
        addPersistentElement(
            OverlayElement(
                component = leftSeekFeedbackPill,
                constraint = LayerConstraint.float(
                    alignment = LayerAlignment.CENTER,
                    leftPercent = 20f,
                    zIndex = 16,
                    passThroughPointerEvents = true
                ),
                elementId = "seek-feedback-left"
            )
        )
        addPersistentElement(
            OverlayElement(
                component = rightSeekFeedbackPill,
                constraint = LayerConstraint.float(
                    alignment = LayerAlignment.CENTER,
                    leftPercent = 80f,
                    zIndex = 16,
                    passThroughPointerEvents = true
                ),
                elementId = "seek-feedback-right"
            )
        )
        addPersistentElement(
            OverlayElement(
                component = loadingSpinner,
                constraint = LayerConstraint.float(
                    alignment = LayerAlignment.CENTER,
                    zIndex = 18,
                    passThroughPointerEvents = true
                ),
                elementId = "loading-spinner"
            )
        )
        lastSyncedState = state
    }

    private fun wireDefaultTransportListeners() {
        val handlePlayPause: () -> Unit = {
            autoHideController.notifyUserActivity()
            MediaOverlayActions.from(actions).triggerPlayPause(playPauseButton.isPlaying)
        }
        playPauseButton.onPlayPauseToggle = handlePlayPause
        centerPlayPauseButton.onPlayPauseToggle = handlePlayPause

        val handlePrevious: () -> Unit = {
            autoHideController.notifyUserActivity()
            MediaOverlayActions.from(actions).onPrevious?.invoke()
        }
        previousButton.onClick = handlePrevious
        centerPreviousButton.onClick = handlePrevious

        val handleNext: () -> Unit = {
            autoHideController.notifyUserActivity()
            MediaOverlayActions.from(actions).onNext?.invoke()
        }
        nextButton.onClick = handleNext
        centerNextButton.onClick = handleNext

        val handleStop: () -> Unit = {
            autoHideController.notifyUserActivity()
            val stopHandler = onStopClick ?: MediaOverlayActions.from(actions).onStop
            if (stopHandler != null) {
                stopHandler.invoke()
            } else {
                actions.onAction?.invoke("stop", null)
            }
        }
        stopButton.onClick = handleStop
        centerStopButton.onClick = handleStop

        val handleRewind: () -> Unit = {
            autoHideController.notifyUserActivity()
            val delta = config.skipDeltaSeconds.coerceAtLeast(0.0)
            val mediaActions = MediaOverlayActions.from(actions)
            if (mediaActions.onSkipDeltaSec != null) {
                mediaActions.onSkipDeltaSec.invoke(-delta)
            } else {
                val mediaState = MediaOverlayState.from(state)
                mediaActions.onSeekToSec?.invoke((mediaState.positionSec - delta).coerceAtLeast(0.0))
            }
        }
        rewindButton.onClick = handleRewind
        centerRewindButton.onClick = handleRewind

        val handleFastForward: () -> Unit = {
            autoHideController.notifyUserActivity()
            val delta = config.skipDeltaSeconds.coerceAtLeast(0.0)
            val mediaActions = MediaOverlayActions.from(actions)
            if (mediaActions.onSkipDeltaSec != null) {
                mediaActions.onSkipDeltaSec.invoke(delta)
            } else {
                val mediaState = MediaOverlayState.from(state)
                val target = mediaState.positionSec + delta
                val clamped = if (mediaState.durationSec > 0.0) target.coerceAtMost(mediaState.durationSec) else target
                mediaActions.onSeekToSec?.invoke(clamped)
            }
        }
        fastForwardButton.onClick = handleFastForward
        centerFastForwardButton.onClick = handleFastForward

        fullscreenButton.onFullscreenToggle = { nextFs ->
            if (!handlingFullscreenButtonEvent) {
                handlingFullscreenButtonEvent = true
                val wasDispatching = dispatchingFullscreenToggle
                dispatchingFullscreenToggle = true
                try {
                    autoHideController.notifyUserActivity()
                    applyFullscreenVisuals(nextFs)
                    updateState(state.copy(isFullscreen = nextFs))
                    lastSyncedState = lastSyncedState.copy(isFullscreen = nextFs)
                    onFullscreenToggle?.invoke(nextFs)
                    if (!wasDispatching) {
                        actions.onToggleFullscreen?.invoke()
                    }
                } finally {
                    dispatchingFullscreenToggle = wasDispatching
                    handlingFullscreenButtonEvent = false
                }
            }
        }
    }

    private fun isolateInteractiveBuiltInControls() {
        listOf(
            previousButton,
            centerPreviousButton,
            playPauseButton,
            centerPlayPauseButton,
            stopButton,
            centerStopButton,
            rewindButton,
            centerRewindButton,
            fastForwardButton,
            centerFastForwardButton,
            nextButton,
            centerNextButton,
            fullscreenButton,
            timelineContainer,
            leftAccessoryContainer,
            topRightActionsRow,
            rightPillAccessoryRow
        ).forEach { inputRouter.isolateInteractiveComponent(it) }
    }

    override fun updateActions(newActions: OverlayActions) {
        val effective = if (newActions.onToggleFullscreen == null) {
            newActions.copy(onToggleFullscreen = { requestFullscreenToggle() })
        } else {
            newActions
        }
        super.updateActions(effective)
    }

    fun requestFullscreenToggle() {
        if (dispatchingFullscreenToggle) return
        val nextFs = !state.isFullscreen
        dispatchingFullscreenToggle = true
        try {
            autoHideController.notifyUserActivity()
            applyFullscreenVisuals(nextFs)
            updateState(state.copy(isFullscreen = nextFs))
            lastSyncedState = lastSyncedState.copy(isFullscreen = nextFs)
            onFullscreenToggle?.invoke(nextFs)
            if (!handlingFullscreenButtonEvent) {
                actions.onToggleFullscreen?.invoke()
            }
        } finally {
            dispatchingFullscreenToggle = false
        }
    }

    fun showHud(scheduleHide: Boolean = true) {
        autoHideController.showOverlay(scheduleHide = scheduleHide)
    }

    fun hideHud(
        instant: Boolean = false,
        hideCursor: Boolean = autoHideController.spec.hideCursorWhenOverlayHidden
    ) {
        suppressCursorHideOnce = !hideCursor
        autoHideController.suppressExtraHiddenClassOnce = !hideCursor
        try {
            autoHideController.hideOverlay(instant = instant)
            if (!hideCursor) {
                addClass(AutoHideController.KEEP_CURSOR_CLASS)
            }
        } finally {
            suppressCursorHideOnce = false
            autoHideController.suppressExtraHiddenClassOnce = false
        }
    }

    override fun notifyUserActivity() {
        autoHideController.notifyUserActivity()
    }

    fun setTimelinePlacement(placement: YoutubeTimelinePlacement) {
        timelinePlacement = placement
        setAttribute("data-timeline-placement", placement.name)
        bottomBar.clearChildren()
        bottomBar.addChild(seekHoverBubble)
        when (placement) {
            YoutubeTimelinePlacement.ABOVE_CONTROLS -> {
                bottomBar.removeClass("player-overlay-bottom-timeline-below")
                bottomBar.addClass("player-overlay-bottom-timeline-above")
                timelineContainer.removeClass("player-timeline-flush-bottom")
                timelineSpacer.isVisible = true
                seekHoverBubble.removeClass("seek-hover-bubble-below")
                seekHoverBubble.addClass("seek-hover-bubble-above")
                bottomBar.addChild(timelineContainer)
                bottomBar.addChild(timelineSpacer)
                bottomBar.addChild(controlsRow)
            }
            YoutubeTimelinePlacement.BELOW_CONTROLS -> {
                bottomBar.removeClass("player-overlay-bottom-timeline-above")
                bottomBar.addClass("player-overlay-bottom-timeline-below")
                timelineContainer.addClass("player-timeline-flush-bottom")
                timelineSpacer.isVisible = false
                seekHoverBubble.removeClass("seek-hover-bubble-above")
                seekHoverBubble.addClass("seek-hover-bubble-below")
                bottomBar.addChild(controlsRow)
                bottomBar.addChild(timelineSpacer)
                bottomBar.addChild(timelineContainer)
            }
        }
    }

    fun showTimelineHover(fraction: Double, label: String) {
        val clampedFraction = fraction.coerceIn(0.0, 1.0)
        val pctTenths = (clampedFraction * 1000.0).roundToInt().coerceIn(20, 980)
        val pct = pctTenths / 10f
        if (seekHoverLabel.text != label) {
            seekHoverLabel.text = label
        }
        val targetLeft = CssLength.percent(pct)
        if (seekHoverBubble.style.left != targetLeft) {
            seekHoverBubble.style.left = targetLeft
        }
        val pctAttr = "${pctTenths / 10}.${pctTenths % 10}"
        if (seekHoverBubble.getAttribute("layerLeftPercent") != pctAttr) {
            seekHoverBubble.setAttribute("layerLeftPercent", pctAttr)
        }
        if (!seekHoverBubble.isVisible) {
            seekHoverBubble.isVisible = true
        }
    }

    fun hideTimelineHover() {
        if (seekHoverBubble.isVisible) {
            seekHoverBubble.isVisible = false
        }
    }

    override fun showScrubPreview(fraction: Double, label: String) {
        showTimelineHover(fraction, label)
    }

    override fun hideScrubPreview() {
        hideTimelineHover()
    }

    override fun setFormattedTime(text: String) {
        setTimeText(text)
    }

    override fun setMediaPlaybackState(playing: Boolean) {
        setPlayingState(playing)
    }

    override fun notifyPointerLeftStage() {
        inputRouter.handlePointerLeave()
    }

    override fun onOverlayFullscreenChanged(isFullscreen: Boolean) {
        applyFullscreenVisuals(isFullscreen)
    }

    override fun applyResponsiveLayoutMode(mode: HybridOverlayLayoutMode) {
        val spec = responsiveDifferenceSpec
        setAttribute("data-overlay-layout-mode", mode.name)
        when (mode) {
            HybridOverlayLayoutMode.SMALL_MOBILE_PORTRAIT -> {
                setTimelinePlacement(spec.compactTimelinePlacement)
                centerTransportRow.isVisible = spec.showCenterTransportInCompact
                centerRewindButton.isVisible = spec.showCenterRewindFastForwardInCompact
                centerFastForwardButton.isVisible = spec.showCenterRewindFastForwardInCompact
                centerPrimarySlot.isVisible = true
                centerPlayPauseButton.isVisible = !isLoading
                centerPreviousButton.isVisible = spec.showCenterPreviousNextInCompact
                centerNextButton.isVisible = spec.showCenterPreviousNextInCompact
                centerStopButton.isVisible = spec.showCenterStopInCompact

                setCenterTransportBackdropFilter(
                    filter = spec.compactCenterBackdropFilter,
                    fillColor = spec.compactCenterFillColor,
                    borderColor = spec.compactCenterBorderColor
                )

                if (spec.hideDuplicateBottomTransportInCompact) {
                    playPauseButton.isVisible = false
                    rewindButton.isVisible = false
                    fastForwardButton.isVisible = false
                } else {
                    playPauseButton.isVisible = config.showPlayPause
                    rewindButton.isVisible = config.showRewind
                    fastForwardButton.isVisible = config.showFastForward
                }
            }
            HybridOverlayLayoutMode.MEDIUM_LARGE -> {
                setTimelinePlacement(spec.mediumLargeTimelinePlacement)
                playPauseButton.isVisible = config.showPlayPause
                rewindButton.isVisible = config.showRewind
                fastForwardButton.isVisible = config.showFastForward
                previousButton.isVisible = config.showPrevious
                nextButton.isVisible = config.showNext
                stopButton.isVisible = config.showStop

                centerTransportRow.isVisible = spec.showCenterTransportInMediumLarge
                centerRewindButton.isVisible =
                    !spec.hideCenterSecondaryInMediumLarge && config.showCenterRewindFastForward
                centerFastForwardButton.isVisible =
                    !spec.hideCenterSecondaryInMediumLarge && config.showCenterRewindFastForward
                centerPreviousButton.isVisible =
                    !spec.hideCenterSecondaryInMediumLarge && config.showCenterPreviousNext
                centerNextButton.isVisible =
                    !spec.hideCenterSecondaryInMediumLarge && config.showCenterPreviousNext
                centerStopButton.isVisible =
                    !spec.hideCenterSecondaryInMediumLarge && config.showCenterStop
                centerPrimarySlot.isVisible =
                    config.showCenterPlayPause || isLoading
                centerPlayPauseButton.isVisible =
                    !isLoading && config.showCenterPlayPause

                setCenterTransportBackdropFilter(
                    filter = spec.mediumLargeCenterBackdropFilter,
                    fillColor = spec.mediumLargeCenterFillColor,
                    borderColor = spec.mediumLargeCenterBorderColor
                )
            }
        }
    }

    fun setMediaDisplay(title: String, subtitle: String = "", status: String = "") {
        titleLabel.text = title
        subtitleLabel.text = subtitle
        statusLabel.text = status
        statusLabel.isVisible = status.isNotBlank()
        val synced = state.copy(title = title, subtitle = subtitle, statusText = status)
        syncStateWithoutNotify(synced)
        lastSyncedState = synced
    }

    fun setTimeText(text: String) {
        if (timeReadoutLabel.text != text) {
            timeReadoutLabel.text = text
        }
    }

    fun setPlayingState(playing: Boolean) {
        if (playPauseButton.isPlaying == playing &&
            centerPlayPauseButton.isPlaying == playing &&
            getAttribute("data-playing") == playing.toString() &&
            MediaOverlayState.from(state).isPlaying == playing
        ) {
            return
        }
        applyPlayingStateVisuals(playing)
        val synced = MediaOverlayState.applyTo(
            state,
            MediaOverlayState.from(state).copy(isPlaying = playing)
        )
        syncStateWithoutNotify(synced)
        lastSyncedState = synced
    }

    fun setFullscreenState(fullscreen: Boolean) {
        hideTimelineHover()
        applyFullscreenVisuals(fullscreen)
        val synced = state.copy(isFullscreen = fullscreen)
        syncStateWithoutNotify(synced)
        lastSyncedState = synced
    }

    fun setLoadingState(loading: Boolean, message: String? = null) {
        applyLoadingStateVisuals(loading, message)
        val nextStatus = message ?: if (!loading) "" else state.statusText
        val synced = state.copy(
            isLoading = loading,
            statusText = nextStatus
        )
        syncStateWithoutNotify(synced)
        lastSyncedState = synced
    }

    open fun setSubtitleCueText(cueText: String?) {
        val cleaned = cueText?.trim().orEmpty()
        if (subtitleBannerLabel.text != cleaned) {
            subtitleBannerLabel.text = cleaned
        }
        val shouldShow = cleaned.isNotBlank()
        if (subtitleBanner.isVisible != shouldShow) {
            subtitleBanner.isVisible = shouldShow
        }
        setAttribute("subtitleText", cleaned)
        val synced = MediaOverlayState.applyTo(
            state,
            MediaOverlayState.from(state).copy(subtitleCueText = cleaned)
        )
        syncStateWithoutNotify(synced)
        lastSyncedState = synced
    }

    fun addTopBadge(badge: AbstractComponent) {
        topBadgesContainer.addChild(badge)
    }

    fun addTopRightAction(component: AbstractComponent) {
        inputRouter.isolateInteractiveComponent(component)
        topRightActionsRow.addChild(component)
        currentScaledMetrics?.let { applyScaledControlMetrics(it) }
    }

    fun addRightPillButton(button: AbstractComponent) {
        inputRouter.isolateInteractiveComponent(button)
        rightPillAccessoryRow.addChild(button)
        currentScaledMetrics?.let { applyScaledControlMetrics(it) }
    }

    fun setCenterTransportBackdropFilter(
        filter: CssFilter?,
        fillColor: RgbaColor? = null,
        borderColor: RgbaColor? = null
    ) {
        val centerButtons = listOf(
            centerPreviousButton,
            centerRewindButton,
            centerPlayPauseButton,
            centerStopButton,
            centerFastForwardButton,
            centerNextButton
        )
        for (btn in centerButtons) {
            if (filter != null) {
                btn.applyFrostedGlassStyle(
                    filter = filter,
                    fillColor = fillColor ?: OverlayControlButton.DEFAULT_FROSTED_FILL_COLOR,
                    borderColor = borderColor ?: OverlayControlButton.DEFAULT_FROSTED_BORDER_COLOR
                )
            } else {
                btn.clearFrostedGlassStyle(
                    fillColor = fillColor ?: OverlayControlButton.DEFAULT_CENTER_FILL_COLOR,
                    borderColor = borderColor ?: OverlayControlButton.DEFAULT_CIRCLE_BORDER_COLOR
                )
            }
        }
    }

    fun registerPopoverLayer(
        id: String,
        component: AbstractComponent,
        constraint: LayerConstraint = LayerConstraint.float(
            alignment = LayerAlignment.BOTTOM_END,
            rightPx = 12,
            bottomPx = 58,
            zIndex = 30,
            passThroughPointerEvents = false
        ),
        initiallyOpen: Boolean = false
    ): AbstractComponent {
        val normalizedId = id.trim()
        require(normalizedId.isNotEmpty()) { "Popover id must not be blank" }
        val existing = registeredPopovers[normalizedId]
        if (existing != null && existing !== component) {
            removeElement(existing)
            openPopoverIds.remove(normalizedId)
        }
        registeredPopovers[normalizedId] = component
        inputRouter.isolateInteractiveComponent(component)
        component.isVisible = initiallyOpen
        val previousOutsideDismiss = component.onPopupOutsideClickDismiss
        component.hookMouseWhenPopupVisible = true
        component.onPopupOutsideClickDismiss = {
            setPopoverOpen(normalizedId, false)
            previousOutsideDismiss?.invoke()
        }
        if (initiallyOpen) {
            openPopoverIds.add(normalizedId)
        } else {
            openPopoverIds.remove(normalizedId)
        }
        addElement(
            OverlayElement(
                component = component,
                constraint = constraint,
                elementId = "popover-$normalizedId"
            ),
            constraint
        )
        syncPopoverPinState()
        return component
    }

    fun unregisterPopoverLayer(id: String): Boolean {
        val normalizedId = id.trim()
        val removed = registeredPopovers.remove(normalizedId) ?: return false
        openPopoverIds.remove(normalizedId)
        removeElement(removed)
        syncPopoverPinState()
        return true
    }

    fun isPopoverOpen(id: String): Boolean {
        val normalizedId = id.trim()
        return normalizedId in openPopoverIds || registeredPopovers[normalizedId]?.isVisible == true
    }

    fun setPopoverOpen(id: String, open: Boolean, closeOthers: Boolean = true) {
        val normalizedId = id.trim()
        if (normalizedId.isEmpty()) return
        if (open) {
            if (closeOthers) {
                for ((otherId, otherComp) in registeredPopovers) {
                    if (otherId != normalizedId) {
                        otherComp.isVisible = false
                        openPopoverIds.remove(otherId)
                    }
                }
                openPopoverIds.retainAll(setOf(normalizedId))
            }
            openPopoverIds.add(normalizedId)
            registeredPopovers[normalizedId]?.isVisible = true
        } else {
            openPopoverIds.remove(normalizedId)
            registeredPopovers[normalizedId]?.isVisible = false
        }
        syncPopoverPinState()
    }

    fun togglePopover(id: String, closeOthers: Boolean = true): Boolean {
        val next = !isPopoverOpen(id)
        setPopoverOpen(id, next, closeOthers = closeOthers)
        return next
    }

    fun closeAllPopovers() {
        openPopoverIds.clear()
        for (component in registeredPopovers.values) {
            component.isVisible = false
        }
        syncPopoverPinState()
    }

    override fun notifyTargetResize(widthPx: Int, heightPx: Int) {
        super.notifyTargetResize(widthPx, heightPx)
        if (widthPx > 0 && heightPx > 0) {
            lastContainerWidthDp = widthPx
            lastContainerHeightDp = heightPx
            val metrics = OverlayControlScaleCurve.compute(
                containerWidthDp = widthPx,
                containerHeightDp = heightPx,
                isTouchPrimary = inputRouter.isTouchPrimaryMode
            )
            applyScaledControlMetrics(metrics)
        }
    }

    fun applyScaledControlMetrics(metrics: OverlayScaledMetrics) {
        currentScaledMetrics = metrics

        fun applySquareSize(comp: AbstractComponent, sizeDp: Int) {
            val len = CssLength.px(sizeDp)
            val rad = CssCornerRadii.px(sizeDp / 2f)
            if (comp.style.width != len) comp.style.width = len
            if (comp.style.height != len) comp.style.height = len
            if (comp.style.minWidth != len) comp.style.minWidth = len
            if (comp.style.minHeight != len) comp.style.minHeight = len
            if (comp.style.borderRadius != rad) comp.style.borderRadius = rad
        }

        val bottomTransportButtons = listOf(
            previousButton,
            playPauseButton,
            stopButton,
            rewindButton,
            fastForwardButton,
            nextButton
        )
        for (btn in bottomTransportButtons) {
            if (btn.hasClass("player-pill-inner-btn")) {
                applySquareSize(btn, metrics.pillInnerButtonDp)
            } else {
                applySquareSize(btn, metrics.circleButtonDp)
            }
        }
        fun applyLeftControlMetric(child: AbstractComponent) {
            if (child === leftAccessoryContainer || child === timePillContainer || child in bottomTransportButtons) return
            when {
                child.hasClass("expanding-volume-slider") -> {
                    val hLen = CssLength.px(metrics.circleButtonDp)
                    val hRad = CssCornerRadii.px(metrics.circleButtonDp / 2f)
                    if (child.style.height != hLen) child.style.height = hLen
                    if (child.style.minHeight != hLen) child.style.minHeight = hLen
                    if (child.style.minWidth != hLen) child.style.minWidth = hLen
                    if (child.style.borderRadius != hRad) child.style.borderRadius = hRad
                }
                child.hasClass("player-pill-inner-btn") -> applySquareSize(child, metrics.pillInnerButtonDp)
                child.hasClass("player-circle-btn") || child is StyledButton -> applySquareSize(child, metrics.circleButtonDp)
            }
        }
        for (child in leftControlsRow.children) {
            applyLeftControlMetric(child)
        }
        for (child in leftAccessoryContainer.children) {
            applyLeftControlMetric(child)
        }
        for (child in topRightActionsRow.children) {
            if (child.hasClass("player-circle-btn") || child is StyledButton) {
                applySquareSize(child, metrics.circleButtonDp)
            }
        }
        applySquareSize(fullscreenButton, metrics.pillInnerButtonDp)
        for (child in rightPillAccessoryRow.children) {
            if (child.hasClass("player-pill-inner-btn") || child is StyledButton) {
                applySquareSize(child, metrics.pillInnerButtonDp)
            }
        }
        for (centerSec in listOf(
            centerPreviousButton,
            centerRewindButton,
            centerStopButton,
            centerFastForwardButton,
            centerNextButton
        )) {
            applySquareSize(centerSec, metrics.secondaryButtonDp)
        }
        applySquareSize(centerPlayPauseButton, metrics.primaryButtonDp)
        applySquareBoxSize(centerPrimarySlot, metrics.primaryButtonDp)
        applySquareBoxSize(loadingSpinner, metrics.primaryButtonDp)

        val pillH = CssLength.px(metrics.pillHeightDp)
        val pillRadius = CssCornerRadii.px(metrics.pillHeightDp / 2f)
        val pillHPad = CssLength.px(metrics.pillHorizontalPaddingDp)
        val pillVPad = CssLength.px(((metrics.pillHeightDp - metrics.pillInnerButtonDp) / 2).coerceAtLeast(2))
        if (rightControlsPill.style.height != pillH) rightControlsPill.style.height = pillH
        if (rightControlsPill.style.minHeight != pillH) rightControlsPill.style.minHeight = pillH
        if (rightControlsPill.style.borderRadius != pillRadius) rightControlsPill.style.borderRadius = pillRadius
        if (rightControlsPill.style.paddingLeft != pillHPad) rightControlsPill.style.paddingLeft = pillHPad
        if (rightControlsPill.style.paddingRight != pillHPad) rightControlsPill.style.paddingRight = pillHPad
        if (rightControlsPill.style.paddingTop != pillVPad) rightControlsPill.style.paddingTop = pillVPad
        if (rightControlsPill.style.paddingBottom != pillVPad) rightControlsPill.style.paddingBottom = pillVPad

        val timePad = CssLength.px(metrics.captionPillHorizontalPaddingDp)
        if (timePillContainer.style.height != pillH) timePillContainer.style.height = pillH
        if (timePillContainer.style.minHeight != pillH) timePillContainer.style.minHeight = pillH
        if (timePillContainer.style.borderRadius != pillRadius) timePillContainer.style.borderRadius = pillRadius
        if (timePillContainer.style.paddingLeft != timePad) timePillContainer.style.paddingLeft = timePad
        if (timePillContainer.style.paddingRight != timePad) timePillContainer.style.paddingRight = timePad

        timeReadoutLabel.style.fontSize = CssLength.px(metrics.captionFontSizePx)
        titleLabel.style.fontSize = CssLength.px(metrics.titleFontSizePx)
        subtitleLabel.style.fontSize = CssLength.px(metrics.subtitleFontSizePx)
        statusLabel.style.fontSize = CssLength.px(metrics.statusFontSizePx)

        val topVPad = CssLength.px(metrics.topBarPaddingVerticalDp)
        val topHPad = CssLength.px(metrics.topBarPaddingHorizontalDp)
        topBar.style.paddingTop = topVPad
        topBar.style.paddingBottom = topVPad
        topBar.style.paddingLeft = topHPad
        topBar.style.paddingRight = topHPad

        val botHPad = CssLength.px(metrics.bottomBarPaddingHorizontalDp)
        controlsRow.style.paddingLeft = botHPad
        controlsRow.style.paddingRight = botHPad

        topRightActionsRow.gapPx = metrics.topActionGapDp
        centerTransportRow.gapPx = metrics.primaryClusterGapDp
        rightPillAccessoryRow.gapPx = metrics.rightPillGapDp

        val feedbackFont = CssLength.px(metrics.feedbackFontSizePx)
        val feedbackPadH = CssLength.px(metrics.feedbackPaddingHorizontalDp)
        val feedbackPadV = CssLength.px(metrics.feedbackPaddingVerticalDp)
        for (pill in listOf(leftSeekFeedbackPill, rightSeekFeedbackPill)) {
            pill.style.paddingLeft = feedbackPadH
            pill.style.paddingRight = feedbackPadH
            pill.style.paddingTop = feedbackPadV
            pill.style.paddingBottom = feedbackPadV
        }
        leftSeekFeedbackLabel.style.fontSize = feedbackFont
        rightSeekFeedbackLabel.style.fontSize = feedbackFont
    }

    private fun handleEdgeDoubleTapSeek(edge: HorizontalEdge, tapCount: Int) {
        val step = config.doubleTapSeekDeltaSeconds.coerceAtLeast(1.0)
        val signedStep = if (edge == HorizontalEdge.LEFT) -step else step
        val mediaState = MediaOverlayState.from(state)
        val mediaActions = MediaOverlayActions.from(actions)
        val basePos = if (tapCount <= 1) mediaState.positionSec else edgeSeekChainTargetSec
        val rawNext = (basePos + signedStep).coerceAtLeast(0.0)
        val clampedTarget = if (mediaState.durationSec > 0.0) rawNext.coerceAtMost(mediaState.durationSec) else rawNext
        edgeSeekChainTargetSec = clampedTarget
        if (mediaActions.onSeekToSec != null) {
            mediaActions.onSeekToSec.invoke(clampedTarget)
        } else {
            mediaActions.onSkipDeltaSec?.invoke(signedStep)
        }
        updateEdgeDoubleTapSeekFeedbackVisuals(edge, signedStep * tapCount.coerceAtLeast(1), active = true)
    }

    private fun updateEdgeDoubleTapSeekFeedbackVisuals(
        edge: HorizontalEdge,
        accumulatedDeltaSec: Double,
        active: Boolean
    ) {
        if (!active) {
            if (leftSeekFeedbackPill.isVisible) leftSeekFeedbackPill.isVisible = false
            if (rightSeekFeedbackPill.isVisible) rightSeekFeedbackPill.isVisible = false
            return
        }
        val absSec = kotlin.math.abs(accumulatedDeltaSec).roundToInt().coerceAtLeast(1)
        when (edge) {
            HorizontalEdge.LEFT -> {
                leftSeekFeedbackLabel.text = "« ${absSec}s"
                leftSeekFeedbackPill.isVisible = true
                if (rightSeekFeedbackPill.isVisible) rightSeekFeedbackPill.isVisible = false
            }
            HorizontalEdge.RIGHT -> {
                rightSeekFeedbackLabel.text = "${absSec}s »"
                rightSeekFeedbackPill.isVisible = true
                if (leftSeekFeedbackPill.isVisible) leftSeekFeedbackPill.isVisible = false
            }
        }
    }

    override fun onStateUpdated(state: OverlayState, actions: OverlayActions) {
        val prev = lastSyncedState
        val prevMedia = MediaOverlayState.from(prev)
        val media = MediaOverlayState.from(state)
        if (prev.title != state.title || prev.subtitle != state.subtitle || prev.statusText != state.statusText) {
            if (state.title.isNotBlank() || prev.title.isNotBlank()) {
                titleLabel.text = state.title.ifBlank { DEFAULT_TITLE }
            }
            subtitleLabel.text = state.subtitle
            statusLabel.text = state.statusText
            statusLabel.isVisible = state.statusText.isNotBlank()
        }
        if (prevMedia.isPlaying != media.isPlaying) {
            applyPlayingStateVisuals(media.isPlaying)
        }
        if (prev.isFullscreen != state.isFullscreen) {
            applyFullscreenVisuals(state.isFullscreen)
        }
        if (prev.isLoading != state.isLoading || (state.isLoading && prev.statusText != state.statusText)) {
            applyLoadingStateVisuals(
                loading = state.isLoading,
                message = state.statusText.takeIf { it.isNotBlank() }
            )
        }
        if (prevMedia.positionSec != media.positionSec || prevMedia.durationSec != media.durationSec) {
            setTimeText(media.formattedTimePair)
        }
        if (prevMedia.subtitleCueText != media.subtitleCueText) {
            setSubtitleCueText(media.subtitleCueText)
        }
        lastSyncedState = state
    }

    private fun applyPlayingStateVisuals(playing: Boolean) {
        if (playPauseButton.isPlaying != playing) playPauseButton.isPlaying = playing
        if (centerPlayPauseButton.isPlaying != playing) centerPlayPauseButton.isPlaying = playing
        val playingAttr = playing.toString()
        if (getAttribute("data-playing") != playingAttr) setAttribute("data-playing", playingAttr)
    }

    private fun applyFullscreenVisuals(fullscreen: Boolean) {
        fullscreenButton.isFullscreen = fullscreen
        setAttribute("data-fullscreen", fullscreen.toString())
    }

    private fun applySquareBoxSize(comp: AbstractComponent, sizeDp: Int) {
        val len = CssLength.px(sizeDp)
        if (comp.style.width != len) comp.style.width = len
        if (comp.style.height != len) comp.style.height = len
        if (comp.style.minWidth != len) comp.style.minWidth = len
        if (comp.style.minHeight != len) comp.style.minHeight = len
    }

    private fun applyLoadingStateVisuals(loading: Boolean, message: String?) {
        isLoading = loading
        loadingSpinner.isVisible = loading
        centerPlayPauseButton.isVisible = !loading && config.showCenterPlayPause
        centerPrimarySlot.isVisible = config.showCenterPlayPause || loading
        if (message != null) {
            statusLabel.text = message
            statusLabel.isVisible = message.isNotBlank()
        } else if (!loading) {
            statusLabel.text = ""
            statusLabel.isVisible = false
        }
    }

    private fun syncPopoverPinState() {
        val anyOpen = isAnyPopoverOpen
        setAttribute("popupOpen", anyOpen.toString())
        autoHideController.setPinned(POPOVER_PIN_REASON, anyOpen)
        if (anyOpen && autoHideController.forcedVisibility != false) {
            autoHideController.showOverlay(scheduleHide = false)
        }
    }

    private fun applyTopBarWindowTitleBarInset(offsetPx: Int) {
        val targetMargin = if (offsetPx > 0) CssLength.px(offsetPx) else CssLength.ZERO
        if (topBar.style.marginTop != targetMargin) {
            topBar.style.marginTop = targetMargin
        }
        topBar.setAttribute("data-titlebar-offset-px", offsetPx.toString())
    }

    override fun syncTopBarWindowTitleBarOffset() {
        applyTopBarWindowTitleBarInset(windowTitleBar.effectiveHeightPx)
        super.syncTopBarWindowTitleBarOffset()
    }

    private fun syncHudVisibilityVisuals(visible: Boolean) {
        val visAttr = visible.toString()
        if (getAttribute("hudVisible") != visAttr) {
            setAttribute("hudVisible", visAttr)
        }
        if (visible) {
            applyCursorVisibility(true)
        } else {
            hideTimelineHover()
            if (autoHideController.forcedVisibility == false) {
                closeAllPopovers()
            }
            val shouldHideCursor = !suppressCursorHideOnce &&
                autoHideController.forcedVisibility == null &&
                autoHideController.spec.hideCursorWhenOverlayHidden
            applyCursorVisibility(!shouldHideCursor)
        }
        val shouldShowSub = subtitleBannerLabel.text.isNotBlank()
        if (subtitleBanner.isVisible != shouldShowSub) {
            subtitleBanner.isVisible = shouldShowSub
        }
    }

    private fun applyCursorVisibility(visible: Boolean) {
        if (cursorVisibilityInitialized && isCursorVisible == visible) return
        cursorVisibilityInitialized = true
        isCursorVisible = visible
        if (visible) {
            removeClass("hud-cursor-hidden")
            removeClass(AutoHideController.KEEP_CURSOR_CLASS)
        } else {
            addClass("hud-cursor-hidden")
            removeClass(AutoHideController.KEEP_CURSOR_CLASS)
        }
        onCursorVisibilityChanged?.invoke(visible)
    }

    override var forcedVisibility: Boolean?
        get() = super.forcedVisibility
        set(value) {
            if (value == false) {
                closeAllPopovers()
                hideTimelineHover()
            }
            super.forcedVisibility = value
        }

    override fun dispose() {
        openPopoverIds.clear()
        registeredPopovers.clear()
        super.dispose()
    }

    companion object {
        const val DEFAULT_TITLE: String = ""
        const val POPOVER_PIN_REASON: String = "popover-open"
    }
}
