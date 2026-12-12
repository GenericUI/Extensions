package com.nexustools.genericui.ext.pip.android

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.Bundle
import android.util.Base64
import android.util.Rational
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.FrameLayout
import com.nexustools.genericui.android.AndroidActivityRegistry
import com.nexustools.genericui.android.AndroidBaseNativeImpl
import com.nexustools.genericui.android.AndroidExtensionRuntimeBridge
import com.nexustools.genericui.android.AndroidFileBrowserDialogImpl
import com.nexustools.genericui.android.AndroidPreferenceStoreImpl
import com.nexustools.genericui.android.AndroidViewHandle
import com.nexustools.genericui.android.GenericUiFragmentActivity
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.fragment.FragmentBundle
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.navigation.BottomNavigationBar
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.ext.pip.FragmentPipHelper
import com.nexustools.genericui.ext.pip.FragmentPipRegistry
import com.nexustools.genericui.ext.pip.PipAction
import com.nexustools.genericui.ext.pip.PipActionIcon
import com.nexustools.genericui.ext.pip.PipContentKind
import com.nexustools.genericui.ext.pip.PipRegistry
import com.nexustools.genericui.ext.pip.PipSessionConfig
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.window.TitleBar
import java.io.ByteArrayOutputStream
import com.nexustools.genericui.tests.android.AndroidHostTestKit
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class PlayerScreenFragment : Fragment() {
    val headerText = Text("Now Playing Header")
    val sidebarText = Text("Episode Queue Sidebar")
    val playerTarget = Container().apply {
        style.width = CssLength.px(320)
        style.height = CssLength.px(180)
    }
    val bodyRow = HStack().apply {
        addChild(sidebarText)
        addChild(playerTarget)
    }
    val rootStack = VStack().apply {
        addChild(headerText)
        addChild(bodyRow)
    }
    val bottomNav = BottomNavigationBar().apply {
        addItem("player", "Player")
        addItem("queue", "Queue")
    }

    val pipHelper = FragmentPipHelper(this).apply {
        pipTarget = playerTarget
    }

    var playingState: Boolean = true
    var pipEnabledState: Boolean = true
    var autoEnterBgState: Boolean = true
    var pauseActionCount: Int = 0
    var nextActionCount: Int = 0
    var closePauseRequestedCount: Int = 0
    val modeHistory = mutableListOf<Boolean>()

    init {
        pageTitle = "Pip Player"
        setTitleBar(TitleBar(showWindowTitle = true))
        setBottomNavigationBar(bottomNav)
        addChild(rootStack)

        pipHelper.isEnabledProvider = { pipEnabledState }
        pipHelper.shouldAutoEnterProvider = { playingState }
        pipHelper.configProvider = {
            PipSessionConfig(
                enabled = pipEnabledState,
                aspectRatioNumerator = 16,
                aspectRatioDenominator = 9,
                autoEnterOnBackground = autoEnterBgState,
                dispatchCloseActionOnDismiss = true
            )
        }
        pipHelper.aspectRatioProvider = { 16 to 9 }
        pipHelper.actionsProvider = {
            listOf(
                PipAction(
                    id = "play_pause",
                    label = if (playingState) "Pause" else "Play",
                    icon = if (playingState) PipActionIcon.PAUSE else PipActionIcon.PLAY,
                    isPrimary = true,
                    onTrigger = {
                        pauseActionCount++
                        playingState = !playingState
                    }
                ),
                PipAction(
                    id = "next",
                    label = "Next",
                    icon = PipActionIcon.NEXT,
                    onTrigger = {
                        nextActionCount++
                    }
                )
            )
        }
        pipHelper.onCloseRequested = {
            closePauseRequestedCount++
            playingState = false
        }
        pipHelper.onPipModeChanged = { inPip ->
            modeHistory.add(inPip)
        }
    }

    override fun onCreate(savedState: FragmentBundle?) {
        super.onCreate(savedState)
        FragmentPipRegistry.register(this, pipHelper)
    }

    override fun onStart() {
        super.onStart()
        pipHelper.bindWindow(hostingWindow)
    }

    override fun onDestroy() {
        pipHelper.unbindWindow()
        FragmentPipRegistry.unregister(this, pipHelper)
        pipHelper.dispose()
        super.onDestroy()
    }
}
private class PipHostTestActivity : GenericUiFragmentActivity() {
    val playerFragment = PlayerScreenFragment()
    val pipDelegate = AndroidPipActivityDelegate(this)

    override fun createFragment(): Fragment = playerFragment

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pipDelegate.onActivityCreated(savedInstanceState)
    }

    public override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        pipDelegate.onUserLeaveHint()
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        pipDelegate.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
    }

    override fun onDestroy() {
        pipDelegate.onActivityDestroyed()
        super.onDestroy()
    }
}

@JestSuite
val androidPipExtensionRobolectricSuite: JestSuiteNode = jestSuite("AndroidPipExtensionRobolectricTest") {
            lateinit var context: Context

            beforeEach {

                Application.current?.dispose()
                GenericUI.activeFactory = null
                context = AndroidHostTestKit.application()
                AndroidViewHandle.activeContext = context
                AndroidPreferenceStoreImpl.applicationContext = context
                AndroidFileBrowserDialogImpl.activeHostActivity = null
                AndroidActivityRegistry.clear()
                FragmentPipRegistry.clearForTest()
                PipRegistry.resetForTest()

            }

            afterEach {

                Application.current?.dispose()
                GenericUI.activeFactory = null
                AndroidViewHandle.activeContext = null
                AndroidPreferenceStoreImpl.applicationContext = null
                AndroidFileBrowserDialogImpl.activeHostActivity = null
                AndroidActivityRegistry.clear()
                FragmentPipRegistry.clearForTest()
                PipRegistry.resetForTest()

            }


            it("androidPipProviderRegistrationAndCapabilitiesReportingOnRobolectric", timeoutMs = 10_000L) {

                AndroidHostTestKit.setSystemFeature(context.packageManager, PackageManager.FEATURE_PICTURE_IN_PICTURE, false)
                AndroidPipProvider.register()
                AndroidPipProvider.register()
                expect(PipRegistry.hasRegisteredFactory()).toBe(true)

                val unsupportedCaps = PipRegistry.capabilities()
                expect(unsupportedCaps.isSupported).toBe(false)
                expect(unsupportedCaps.supportsInPlaceWindowPip).toBe(true)
                expect(unsupportedCaps.supportsAutoEnterOnBackground).toBe(true)
                expect(unsupportedCaps.supportsCustomControlOverlay).toBe(false)
                expect(PipContentKind.VIDEO in unsupportedCaps.supportedContentKinds).toBe(true)
                expect(PipContentKind.CANVAS in unsupportedCaps.supportedContentKinds).toBe(true)
                expect(PipContentKind.GENERIC in unsupportedCaps.supportedContentKinds).toBe(true)

                AndroidHostTestKit.setSystemFeature(context.packageManager, PackageManager.FEATURE_PICTURE_IN_PICTURE, true)
                val supportedCaps = PipRegistry.capabilities()
                expect(supportedCaps.isSupported).toBe(true)
                expect(PipRegistry.supportsComponent(Container())).toBe(true)

            }


            it("iconRendererGeneratesCrispVectorBitmapsAndResolvesCustomDataUri", timeoutMs = 10_000L) {

                val hashes = LinkedHashSet<Int>()
                for (icon in PipActionIcon.entries) {
                    val bmp = AndroidPipIconRenderer.renderBitmap(context, icon, sizePx = 64)
                    expect(bmp.width).toEqual(64)
                    expect(bmp.height).toEqual(64)

                    var hasOpaquePixel = false
                    var hash = 17
                    for (y in 0 until bmp.height) {
                        for (x in 0 until bmp.width) {
                            val px = bmp.getPixel(x, y)
                            hash = 31 * hash + px
                            if (Color.alpha(px) > 0) {
                                hasOpaquePixel = true
                            }
                        }
                    }
                    expect(hasOpaquePixel).toBe(true)
                    hashes.add(hash)

                    val androidIcon = AndroidPipIconRenderer.renderIcon(
                        context = context,
                        action = PipAction(id = "act_${icon.name}", label = icon.name, icon = icon),
                        sizePx = 64
                    )
                    expect(androidIcon).toBeNotNull(); if (androidIcon == null) throw AssertionError("Expected androidIcon to be non-null")
                }
                expect(hashes.size >= PipActionIcon.entries.size - 1).toBe(true)

                // Custom data:image/png;base64 URI must decode and scale cleanly
                val customSrc = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).apply {
                    eraseColor(Color.CYAN)
                }
                val baos = ByteArrayOutputStream()
                expect(customSrc.compress(Bitmap.CompressFormat.PNG, 100, baos)).toBe(true)
                val dataUri = "data:image/png;base64," + Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)

                val customRendered = AndroidPipIconRenderer.renderBitmap(
                    context = context,
                    icon = PipActionIcon.CUSTOM,
                    customResourceUri = dataUri,
                    sizePx = 48
                )
                expect(customRendered.width).toEqual(48)
                expect(customRendered.height).toEqual(48)
                expect(customRendered.getPixel(24, 24)).toEqual(Color.CYAN)

                // Built-in GenericUI SVG drawable URI ("res://drawable/loading") also resolves
                val loadingResBmp = AndroidPipIconRenderer.renderBitmap(
                    context = context,
                    icon = PipActionIcon.CUSTOM,
                    customResourceUri = "res://drawable/loading",
                    sizePx = 48
                )
                expect(loadingResBmp.width).toEqual(48)
                expect(loadingResBmp.height).toEqual(48)

            }


            it("sourceRectTrackerComputesWindowSpaceRectClampsExtremeAspectRatiosAndDeduplicates", timeoutMs = 10_000L) {

                expect(AndroidPipSourceRectTracker.clampAspectRatio(1000, 100)).toEqual(Rational(239, 100))
                expect(AndroidPipSourceRectTracker.clampAspectRatio(100, 1000)).toEqual(Rational(100, 239))
                expect(AndroidPipSourceRectTracker.clampAspectRatio(239, 100)).toEqual(Rational(239, 100))
                expect(AndroidPipSourceRectTracker.clampAspectRatio(100, 239)).toEqual(Rational(100, 239))
                expect(AndroidPipSourceRectTracker.clampAspectRatio(1600, 900)).toEqual(Rational(16, 9))
                expect(AndroidPipSourceRectTracker.clampAspectRatio(0, 0)).toEqual(Rational(16, 9))

                val activityController = AndroidHostTestKit.buildActivity(PipHostTestActivity::class.java).setup()
                val activity = activityController.get()
                AndroidHostTestKit.idleLooper(activity.mainLooper)

                val parentHost = FrameLayout(activity)
                val trackedView = View(activity)
                parentHost.addView(
                    trackedView,
                    FrameLayout.LayoutParams(320, 180).apply {
                        leftMargin = 40
                        topMargin = 60
                    }
                )
                activity.setContentView(parentHost)
                AndroidHostTestKit.idleLooper(activity.mainLooper)

                val recorded = mutableListOf<Pair<Rect, Rational>>()
                val tracker = AndroidPipSourceRectTracker { rect, rational ->
                    recorded.add(Rect(rect) to rational)
                }
                tracker.trackView(trackedView)

                parentHost.measure(
                    MeasureSpec.makeMeasureSpec(1080, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(1920, MeasureSpec.EXACTLY)
                )
                parentHost.layout(0, 0, 1080, 1920)
                AndroidHostTestKit.idleLooper(activity.mainLooper)

                val expectedCoords = IntArray(2)
                trackedView.getLocationInWindow(expectedCoords)
                val firstUpdate = recorded.lastOrNull()
                expect(firstUpdate).toBeNotNull(); if (firstUpdate == null) throw AssertionError("Expected firstUpdate to be non-null")
                expect(firstUpdate.first).toEqual(Rect(expectedCoords[0], expectedCoords[1], expectedCoords[0] + 320, expectedCoords[1] + 180))
                expect(firstUpdate.second).toEqual(Rational(16, 9))

                val countAfterFirstLayout = recorded.size
                tracker.refresh()
                expect(recorded.size).toEqual(countAfterFirstLayout)

                // Extreme wide (10:1 -> clamped to 239:100)
                trackedView.layoutParams = FrameLayout.LayoutParams(1000, 100).apply {
                    leftMargin = 10
                    topMargin = 20
                }
                parentHost.measure(
                    MeasureSpec.makeMeasureSpec(1080, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(1920, MeasureSpec.EXACTLY)
                )
                parentHost.layout(0, 0, 1080, 1920)
                AndroidHostTestKit.idleLooper(activity.mainLooper)
                val wideUpdate = recorded.last()
                expect(wideUpdate.first.width()).toEqual(1000)
                expect(wideUpdate.first.height()).toEqual(100)
                expect(wideUpdate.second).toEqual(Rational(239, 100))

                // Extreme tall (1:10 -> clamped to 100:239)
                trackedView.layoutParams = FrameLayout.LayoutParams(100, 1000).apply {
                    leftMargin = 10
                    topMargin = 20
                }
                parentHost.measure(
                    MeasureSpec.makeMeasureSpec(1080, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(1920, MeasureSpec.EXACTLY)
                )
                parentHost.layout(0, 0, 1080, 1920)
                AndroidHostTestKit.idleLooper(activity.mainLooper)
                val tallUpdate = recorded.last()
                expect(tallUpdate.first.width()).toEqual(100)
                expect(tallUpdate.first.height()).toEqual(1000)
                expect(tallUpdate.second).toEqual(Rational(100, 239))

                // After detach(), further layout mutations must not emit callbacks
                val countBeforeDetach = recorded.size
                tracker.detach()
                trackedView.layoutParams = FrameLayout.LayoutParams(500, 500)
                parentHost.measure(
                    MeasureSpec.makeMeasureSpec(1080, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(1920, MeasureSpec.EXACTLY)
                )
                parentHost.layout(0, 0, 1080, 1920)
                AndroidHostTestKit.idleLooper(activity.mainLooper)
                expect(recorded.size).toEqual(countBeforeDetach)

                activityController.pause().stop().destroy()

            }


            it("targetIsolatorHidesChromeAndSiblingsInPlaceWithoutDetachingAndRestoresExactState", timeoutMs = 10_000L) {

                val controller = AndroidHostTestKit.buildActivity(PipHostTestActivity::class.java).setup()
                val activity = controller.get()
                AndroidHostTestKit.idleLooper(activity.mainLooper)

                val frag = activity.playerFragment
                val targetView = (frag.playerTarget.ensureNativeImpl() as? AndroidBaseNativeImpl)?.nativeWidget?.androidView
                val headerView = (frag.headerText.ensureNativeImpl() as? AndroidBaseNativeImpl)?.nativeWidget?.androidView
                val sidebarView = (frag.sidebarText.ensureNativeImpl() as? AndroidBaseNativeImpl)?.nativeWidget?.androidView
                val bodyRowView = (frag.bodyRow.ensureNativeImpl() as? AndroidBaseNativeImpl)?.nativeWidget?.androidView as? ViewGroup
                expect(targetView).toBeNotNull(); if (targetView == null) throw AssertionError("Expected targetView to be non-null")
                expect(headerView).toBeNotNull(); if (headerView == null) throw AssertionError("Expected headerView to be non-null")
                expect(sidebarView).toBeNotNull(); if (sidebarView == null) throw AssertionError("Expected sidebarView to be non-null")
                expect(bodyRowView).toBeNotNull(); if (bodyRowView == null) throw AssertionError("Expected bodyRowView to be non-null")

                val expectedParent = targetView.parent
                expect(expectedParent).toBeNotNull(); if (expectedParent == null) throw AssertionError("Expected expectedParent to be non-null")
                bodyRowView.setPadding(12, 16, 12, 16)
                val origWidth = targetView.layoutParams.width
                val origHeight = targetView.layoutParams.height
                expect(activity.toolbarView?.visibility).toEqual(View.VISIBLE)
                expect(activity.bottomNavigationView?.visibility).toEqual(View.VISIBLE)
                expect(headerView.visibility).toEqual(View.VISIBLE)
                expect(sidebarView.visibility).toEqual(View.VISIBLE)

                val isolator = AndroidPipTargetIsolator()
                isolator.isolateTarget(activity, targetView)

                expect(isolator.isIsolated).toBe(true)
                expect(targetView.parent === expectedParent).toBe(true)
                expect(targetView.visibility).toEqual(View.VISIBLE)
                expect(targetView.layoutParams.width).toEqual(ViewGroup.LayoutParams.MATCH_PARENT)
                expect(targetView.layoutParams.height).toEqual(ViewGroup.LayoutParams.MATCH_PARENT)
                expect(activity.toolbarView?.visibility).toEqual(View.GONE)
                expect(activity.bottomNavigationView?.visibility).toEqual(View.GONE)
                expect(headerView.visibility).toEqual(View.GONE)
                expect(sidebarView.visibility).toEqual(View.GONE)
                expect(bodyRowView.paddingLeft).toEqual(0)
                expect(bodyRowView.paddingTop).toEqual(0)
                expect(bodyRowView.paddingRight).toEqual(0)
                expect(bodyRowView.paddingBottom).toEqual(0)

                // Repeated isolateTarget call must remain idempotent without losing original snapshot
                isolator.isolateTarget(activity, targetView)
                expect(targetView.parent === expectedParent).toBe(true)

                isolator.restore(activity)
                AndroidHostTestKit.idleLooper(activity.mainLooper)

                expect(isolator.isIsolated).toBe(false)
                expect(targetView.parent === expectedParent).toBe(true)
                expect(targetView.layoutParams.width).toEqual(origWidth)
                expect(targetView.layoutParams.height).toEqual(origHeight)
                expect(activity.toolbarView?.visibility).toEqual(View.VISIBLE)
                expect(activity.bottomNavigationView?.visibility).toEqual(View.VISIBLE)
                expect(headerView.visibility).toEqual(View.VISIBLE)
                expect(sidebarView.visibility).toEqual(View.VISIBLE)
                expect(bodyRowView.paddingLeft).toEqual(12)
                expect(bodyRowView.paddingTop).toEqual(16)
                expect(bodyRowView.paddingRight).toEqual(12)
                expect(bodyRowView.paddingBottom).toEqual(16)

                controller.pause().stop().destroy()

            }


            it("activityDelegateBuildsParamsFiresRemoteActionReceiverTriggersUserLeaveHintAndTracksPipLifecycle", timeoutMs = 10_000L) {

                AndroidHostTestKit.setSystemFeature(context.packageManager, PackageManager.FEATURE_PICTURE_IN_PICTURE, true)
                AndroidPipProvider.register()

                val controller = AndroidHostTestKit.buildActivity(PipHostTestActivity::class.java).setup()
                val activity = controller.get()
                AndroidHostTestKit.idleLooper(activity.mainLooper)

                val frag = activity.playerFragment
                val root = activity.rootLayout
                expect(root).toBeNotNull(); if (root == null) throw AssertionError("Expected root to be non-null")
                root.measure(
                    MeasureSpec.makeMeasureSpec(1080, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(1920, MeasureSpec.EXACTLY)
                )
                root.layout(0, 0, 1080, 1920)
                AndroidHostTestKit.idleLooper(activity.mainLooper)

                val targetView = (frag.playerTarget.ensureNativeImpl() as? AndroidBaseNativeImpl)?.nativeWidget?.androidView
                expect(targetView).toBeNotNull(); if (targetView == null) throw AssertionError("Expected targetView to be non-null")
                val originalTargetParent = targetView.parent
                expect(originalTargetParent).toBeNotNull(); if (originalTargetParent == null) throw AssertionError("Expected originalTargetParent to be non-null")

                activity.pipDelegate.syncNow()
                AndroidHostTestKit.idleLooper(activity.mainLooper)

                val params = activity.pipDelegate.currentPictureInPictureParams
                expect(params).toBeNotNull(); if (params == null) throw AssertionError("Expected params to be non-null")
                expect(params.aspectRatio).toEqual(Rational(16, 9))
                expect(params.sourceRectHint).toBeNotNull()
                expect(params.sourceRectHint!!.isEmpty).toBe(false)
                expect(params.isAutoEnterEnabled).toBe(true)
                expect(params.isSeamlessResizeEnabled).toBe(true)
                expect(params.actions.size).toEqual(2)
                expect(params.actions[0].title.toString()).toEqual("Pause")
                expect(params.actions[1].title.toString()).toEqual("Next")

                // Fire RemoteAction broadcast through PendingIntent -> BroadcastReceiver -> PipAction.onTrigger()
                val pausePendingIntent = params.actions[0].actionIntent
                expect(AndroidHostTestKit.isBroadcastPendingIntent(pausePendingIntent)).toBe(true)
                val pauseSavedIntent = AndroidHostTestKit.savedIntent(pausePendingIntent)
                expect(pauseSavedIntent).toBeNotNull(); if (pauseSavedIntent == null) throw AssertionError("Expected pauseSavedIntent to be non-null")
                activity.sendBroadcast(pauseSavedIntent)
                AndroidHostTestKit.idleLooper(activity.mainLooper)

                expect(frag.pauseActionCount).toEqual(1)
                expect(frag.playingState).toBe(false)
                // syncNow() ran after action triggered, so action label should have toggled to "Play" and autoEnter disabled
                val updatedParams = activity.pipDelegate.currentPictureInPictureParams
                expect(updatedParams).toBeNotNull(); if (updatedParams == null) throw AssertionError("Expected updatedParams to be non-null")
                expect(updatedParams.actions[0].title.toString()).toEqual("Play")
                expect(updatedParams.isAutoEnterEnabled).toBe(false)

                val nextPendingIntent = updatedParams.actions[1].actionIntent
                val nextSavedIntent = AndroidHostTestKit.savedIntent(nextPendingIntent)
                expect(nextSavedIntent).toBeNotNull(); if (nextSavedIntent == null) throw AssertionError("Expected nextSavedIntent to be non-null")
                activity.sendBroadcast(nextSavedIntent)
                AndroidHostTestKit.idleLooper(activity.mainLooper)
                expect(frag.nextActionCount).toEqual(1)

                // When paused, onUserLeaveHint must NOT enter PiP
                activity.onUserLeaveHint()
                expect(frag.pipHelper.isEnteringPip).toBe(false)

                // When playing + enabled + autoEnterOnBackground, onUserLeaveHint MUST trigger PiP entry
                frag.playingState = true
                frag.pipHelper.notifyStateChanged()
                AndroidHostTestKit.idleLooper(activity.mainLooper)
                activity.onUserLeaveHint()
                expect(frag.pipHelper.isEnteringPip).toBe(true)

                // Enter PiP mode callback: isolates targetView in-place and updates helper/delegate state
                activity.onPictureInPictureModeChanged(true, Configuration(activity.resources.configuration))
                AndroidHostTestKit.idleLooper(activity.mainLooper)
                expect(activity.pipDelegate.isCurrentlyInPipMode).toBe(true)
                expect(frag.pipHelper.isInPipMode).toBe(true)
                expect(frag.pipHelper.isEnteringPip).toBe(false)
                expect(targetView.parent === originalTargetParent).toBe(true)
                expect(activity.toolbarView?.visibility).toEqual(View.GONE)

                // Expand back to fullscreen (Activity still STARTED/RESUMED) -> must NOT invoke onCloseRequested
                activity.onPictureInPictureModeChanged(false, Configuration(activity.resources.configuration))
                AndroidHostTestKit.idleLooper(activity.mainLooper)
                expect(activity.pipDelegate.isCurrentlyInPipMode).toBe(false)
                expect(frag.pipHelper.isInPipMode).toBe(false)
                expect(frag.closePauseRequestedCount).toEqual(0)
                expect(activity.toolbarView?.visibility).toEqual(View.VISIBLE)

                // Re-enter PiP via onUserLeaveHint, then simulate PiP close ('✕') while Activity transitions to STOPPED
                expect(frag.playingState).toBe(true)
                activity.onUserLeaveHint()
                activity.onPictureInPictureModeChanged(true, Configuration(activity.resources.configuration))
                AndroidHostTestKit.idleLooper(activity.mainLooper)
                expect(activity.pipDelegate.isCurrentlyInPipMode).toBe(true)

                controller.pause().stop()
                activity.onPictureInPictureModeChanged(false, Configuration(activity.resources.configuration))
                AndroidHostTestKit.idleLooper(activity.mainLooper)
                expect(activity.pipDelegate.isCurrentlyInPipMode).toBe(false)
                expect(frag.closePauseRequestedCount).toEqual(1)
                expect(frag.playingState).toBe(false)
                expect(frag.modeHistory).toEqual(listOf(true, false, true, false))

                // Verify AndroidExtensionRuntimeBridge dispatches PiP mode transitions cleanly and unregisters on destroy
                controller.resume()
                frag.playingState = true
                activity.pipDelegate.updatePictureInPictureParams(autoEnterEligible = true, aspectWidth = 16, aspectHeight = 9)
                AndroidExtensionRuntimeBridge.notifyPictureInPictureModeChanged(
                    activity = activity,
                    isInPictureInPictureMode = true,
                    newConfig = Configuration(activity.resources.configuration)
                )
                AndroidHostTestKit.idleLooper(activity.mainLooper)
                expect(activity.pipDelegate.isCurrentlyInPipMode).toBe(true)

                val beforeDestroyObservers = AndroidExtensionRuntimeBridge.registeredLifecycleObservers().size
                controller.destroy()
                expect(AndroidExtensionRuntimeBridge.registeredLifecycleObservers().size < beforeDestroyObservers).toBe(true)

            }
}
