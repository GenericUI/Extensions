package com.nexustools.genericui.ext.pip.android

import android.app.Activity
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import com.nexustools.genericui.android.AndroidActivityLifecycleObserver
import com.nexustools.genericui.android.AndroidBaseNativeImpl
import com.nexustools.genericui.android.AndroidDialogWindowImpl
import com.nexustools.genericui.android.AndroidExtensionRuntimeBridge
import com.nexustools.genericui.android.AndroidStandardDialogsImpl
import com.nexustools.genericui.android.AndroidViewHandle
import com.nexustools.genericui.android.GenericUiFragmentActivity
import com.nexustools.genericui.component.fragment.ChildFragmentHost
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.ext.pip.FragmentPipHelper
import com.nexustools.genericui.ext.pip.FragmentPipRegistry
import com.nexustools.genericui.ext.pip.PipAction
import com.nexustools.genericui.window.IWindow
import kotlinx.coroutines.CancellationException
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Activity-scoped Android Picture-in-Picture controller bound to a [GenericUiFragmentActivity].
 *
 * Implements Contract B (`onActivityCreated`, `onActivityDestroyed`, `enterFragmentPictureInPicture`,
 * `updatePictureInPictureParams`, `onUserLeaveHint`, `onPictureInPictureModeChanged`, `syncNow`),
 * builds API 26+/31+ `PictureInPictureParams` with [AndroidPipIconRenderer] `RemoteAction`s and
 * [AndroidPipSourceRectTracker] bounds, isolates `pipTarget`'s `View` in place via
 * [AndroidPipTargetIsolator], and detects PiP close (`✕`) vs fullscreen expand transitions.
 */
class AndroidPipActivityDelegate(
    val activity: GenericUiFragmentActivity
) {
    private val instanceId: Int = NEXT_INSTANCE_ID.incrementAndGet()
    private val actionIntentAction: String = "$ACTION_PREFIX.$instanceId"
    private val mainHandler: Handler? = try {
        Looper.getMainLooper()?.let { Handler(it) }
    } catch (err: Exception) {
        if (err is CancellationException) throw err
        null
    }

    private val isolator: AndroidPipTargetIsolator = AndroidPipTargetIsolator()
    private val sourceRectTracker: AndroidPipSourceRectTracker = AndroidPipSourceRectTracker { _, _ ->
        if (!destroyed && !isCurrentlyInPipMode && !isSyncingTracker) {
            syncNow()
        }
    }

    private var boundBackendRef: WeakReference<AndroidPipBackend>? = null
    private var attachedBackendHelper: FragmentPipHelper? = null
    private var lastTrackedTarget: AbstractComponent? = null
    private var receiverRegistered: Boolean = false
    private var createdHandled: Boolean = false
    private var destroyed: Boolean = false
    private var isSyncingTracker: Boolean = false
    private var closeDispatchedForCurrentExit: Boolean = false
    private var stalePlatformInPipFlag: Boolean = false
    private var lastHandledPipMode: Boolean? = null
    private var pendingCloseCheckRunnable: Runnable? = null

    private val lifecycleObserver: AndroidActivityLifecycleObserver = object : AndroidActivityLifecycleObserver {
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
            if (activity === this@AndroidPipActivityDelegate.activity) {
                this@AndroidPipActivityDelegate.onActivityCreated(savedInstanceState)
            }
        }

        override fun onActivityPaused(activity: Activity) {
            if (activity === this@AndroidPipActivityDelegate.activity) {
                this@AndroidPipActivityDelegate.onActivityPaused()
            }
        }

        override fun onActivityStopped(activity: Activity) {
            if (activity === this@AndroidPipActivityDelegate.activity) {
                this@AndroidPipActivityDelegate.onActivityStopped()
            }
        }

        override fun onActivityDestroyed(activity: Activity) {
            if (activity === this@AndroidPipActivityDelegate.activity) {
                this@AndroidPipActivityDelegate.onActivityDestroyed()
            }
        }

        override fun onPictureInPictureModeChanged(
            activity: Activity,
            isInPictureInPictureMode: Boolean,
            newConfig: Configuration?
        ) {
            if (activity === this@AndroidPipActivityDelegate.activity) {
                this@AndroidPipActivityDelegate.onPictureInPictureModeChanged(
                    isInPictureInPictureMode = isInPictureInPictureMode,
                    newConfig = newConfig
                )
            }
        }
    }

    @Volatile
    private var lastBuiltParamsObj: Any? = null

    val isPipSupportedOnDevice: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && try {
            activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        } catch (err: Exception) {
            if (err is CancellationException) throw err
            false
        }

    var isCurrentlyInPipMode: Boolean = false
        private set

    val currentPictureInPictureParams: PictureInPictureParams?
        @RequiresApi(Build.VERSION_CODES.O)
        get() = lastBuiltParamsObj as? PictureInPictureParams

    private val actionReceiver: BroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (destroyed || intent?.action != actionIntentAction) return
            val actionId = intent.getStringExtra(EXTRA_ACTION_ID) ?: return
            AndroidViewHandle.runOnMainThread {
                if (destroyed) return@runOnMainThread
                val helper = resolveActiveHelper() ?: return@runOnMainThread
                val matched = helper.resolveEffectiveActions().firstOrNull { it.id == actionId }
                    ?: return@runOnMainThread
                if (matched.enabled) {
                    matched.onTrigger()
                    syncNow()
                }
            }
        }
    }

    init {
        registerDelegate(activity, this)
        AndroidExtensionRuntimeBridge.registerActivityLifecycleObserver(lifecycleObserver)
    }

    fun onActivityCreated(savedInstanceState: Bundle?) {
        destroyed = false
        registerDelegate(activity, this)
        AndroidExtensionRuntimeBridge.registerActivityLifecycleObserver(lifecycleObserver)
        ensureReceiverRegistered()
        if (!createdHandled) {
            createdHandled = true
            syncNow()
            postOnMain {
                if (!destroyed) {
                    syncNow()
                }
            }
        }
    }

    fun onActivityDestroyed() {
        if (destroyed) return
        destroyed = true
        AndroidExtensionRuntimeBridge.unregisterActivityLifecycleObserver(lifecycleObserver)
        pendingCloseCheckRunnable?.let { mainHandler?.removeCallbacks(it) }
        pendingCloseCheckRunnable = null
        mainHandler?.removeCallbacksAndMessages(null)
        sourceRectTracker.detach()
        if (isolator.isIsolated) {
            isolator.restore(activity)
        }
        unregisterReceiverSafely()
        lastTrackedTarget = null
        lastHandledPipMode = null
        attachedBackendHelper = null
        boundBackendRef = null
        unregisterDelegate(activity, this)
    }

    fun enterFragmentPictureInPicture(): Boolean {
        if (destroyed || Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !isPipSupportedOnDevice) {
            return false
        }
        if (activity.isDestroyed || activity.isFinishing) {
            return false
        }
        ensureReceiverRegistered()
        val helper = resolveActiveHelper()
        if (helper != null && !helper.isEffectivelyEnabled()) {
            return false
        }
        if (helper != null) {
            ensureTrackerAttached(helper)
        }
        val (aspectW, aspectH) = helper?.resolveEffectiveAspectRatio() ?: (16 to 9)
        val autoEnterEligible = helper?.shouldAutoEnter() ?: false
        val params = buildPictureInPictureParams(
            helper = helper,
            autoEnterEligible = autoEnterEligible,
            aspectWidth = aspectW,
            aspectHeight = aspectH
        ) ?: return false
        lastBuiltParamsObj = params

        AndroidDialogWindowImpl.suspendDialogsForPip(activity)
        AndroidStandardDialogsImpl.suspendDialogsForPip(activity)
        markHierarchyEnteringPip(helper, true)
        val entered = try {
            activity.enterPictureInPictureMode(params)
        } catch (err: Exception) {
            if (err is CancellationException) throw err
            false
        }
        if (entered) {
            stalePlatformInPipFlag = false
        } else {
            markHierarchyEnteringPip(helper, false)
            AndroidDialogWindowImpl.restoreDialogsAfterPip(activity)
            AndroidStandardDialogsImpl.restoreDialogsAfterPip(activity)
        }
        return entered
    }

    fun updatePictureInPictureParams(
        autoEnterEligible: Boolean = false,
        aspectWidth: Int = 16,
        aspectHeight: Int = 9
    ) {
        if (destroyed || activity.isDestroyed) return
        ensureReceiverRegistered()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val helper = resolveActiveHelper()
        if (helper != null && !isCurrentlyInPipMode) {
            ensureTrackerAttached(helper)
        }
        val params = buildPictureInPictureParams(
            helper = helper,
            autoEnterEligible = autoEnterEligible,
            aspectWidth = aspectWidth,
            aspectHeight = aspectHeight
        ) ?: return
        lastBuiltParamsObj = params
        if (isPipSupportedOnDevice && !activity.isFinishing) {
            try {
                activity.setPictureInPictureParams(params)
            } catch (err: Exception) {
                if (err is CancellationException) throw err
            }
        }
    }

    private fun readSystemInPictureInPictureMode(): Boolean {
        if (stalePlatformInPipFlag || Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        return try {
            activity.isInPictureInPictureMode
        } catch (err: Exception) {
            if (err is CancellationException) throw err
            false
        }
    }

    fun onActivityPaused() {
        if (destroyed) return
        val systemInPip = readSystemInPictureInPictureMode()
        val helper = resolveActiveHelper()
        val autoEnterArmed = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            isPipSupportedOnDevice &&
            !activity.isFinishing &&
            !activity.isChangingConfigurations &&
            helper != null &&
            helper.isEffectivelyEnabled() &&
            helper.resolveEffectiveConfig().let { it.enabled && it.autoEnterOnBackground } &&
            helper.shouldAutoEnter()
        if (isCurrentlyInPipMode || systemInPip || autoEnterArmed) {
            markHierarchyEnteringPip(resolveRootHelper() ?: helper, true)
        }
    }

    fun onActivityStopped() {
        if (destroyed) return
        val systemInPip = readSystemInPictureInPictureMode()
        if (!isCurrentlyInPipMode && !systemInPip) {
            markHierarchyEnteringPip(resolveRootHelper() ?: resolveActiveHelper(), false)
        }
    }

    fun onUserLeaveHint() {
        if (destroyed || Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !isPipSupportedOnDevice) {
            return
        }
        val systemInPip = readSystemInPictureInPictureMode()
        if (isCurrentlyInPipMode || systemInPip) {
            return
        }
        val helper = resolveActiveHelper() ?: return
        val config = helper.resolveEffectiveConfig()
        if (helper.isEffectivelyEnabled() &&
            config.enabled &&
            config.autoEnterOnBackground &&
            helper.shouldAutoEnter()
        ) {
            enterFragmentPictureInPicture()
        }
    }

    fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration? = null
    ) {
        if (destroyed) return
        if (lastHandledPipMode == isInPictureInPictureMode && isCurrentlyInPipMode == isInPictureInPictureMode) {
            return
        }
        lastHandledPipMode = isInPictureInPictureMode
        val helper = resolveActiveHelper()
        val dispatchHelper = resolveRootHelper() ?: helper
        if (isInPictureInPictureMode) {
            AndroidDialogWindowImpl.suspendDialogsForPip(activity)
            AndroidStandardDialogsImpl.suspendDialogsForPip(activity)
            pendingCloseCheckRunnable?.let { mainHandler?.removeCallbacks(it) }
            pendingCloseCheckRunnable = null
            closeDispatchedForCurrentExit = false
            stalePlatformInPipFlag = false
            isCurrentlyInPipMode = true

            val targetComp = helper?.resolveEffectiveTarget()
            val targetView = resolveTargetAndroidView(targetComp)
            val initialTargetParent = targetView?.parent
            if (targetView != null) {
                isolator.isolateTarget(activity, targetView)
            }

            dispatchHelper?.dispatchPipModeChangedFromBackend(true)
            markHierarchyEnteringPip(dispatchHelper ?: helper, false)
            notifyOuterHostedFragmentIfDistinct(dispatchHelper ?: helper, true)

            val postDispatchTargetComp = resolveActiveHelper()?.resolveEffectiveTarget() ?: targetComp
            val postDispatchTargetView = resolveTargetAndroidView(postDispatchTargetComp) ?: targetView
            if (postDispatchTargetView != null) {
                val reparented = postDispatchTargetView !== targetView ||
                    postDispatchTargetView.parent !== initialTargetParent
                var hasHiddenAncestor = postDispatchTargetView.visibility != View.VISIBLE
                var ancestor = postDispatchTargetView.parent as? View
                while (!hasHiddenAncestor && ancestor != null && ancestor !== activity.rootLayout) {
                    if (ancestor.visibility != View.VISIBLE) {
                        hasHiddenAncestor = true
                    }
                    ancestor = ancestor.parent as? View
                }
                if (reparented || hasHiddenAncestor) {
                    isolator.isolateTarget(activity, postDispatchTargetView, forceReisolate = true)
                }
            }
        } else {
            val wasInPip = isCurrentlyInPipMode ||
                (helper?.isInPipMode == true) ||
                (dispatchHelper?.isInPipMode == true)
            isCurrentlyInPipMode = false
            closeDispatchedForCurrentExit = false
            stalePlatformInPipFlag = try {
                activity.isInPictureInPictureMode
            } catch (err: Exception) {
                if (err is CancellationException) throw err
                false
            }
            isolator.restore(activity)
            AndroidDialogWindowImpl.restoreDialogsAfterPip(activity)
            AndroidStandardDialogsImpl.restoreDialogsAfterPip(activity)

            markHierarchyEnteringPip(dispatchHelper ?: helper, false)
            dispatchHelper?.dispatchPipModeChangedFromBackend(false)
            notifyOuterHostedFragmentIfDistinct(dispatchHelper ?: helper, false)

            postOnMain {
                if (!destroyed && !isCurrentlyInPipMode) {
                    syncNow()
                }
            }

            if (wasInPip) {
                evaluatePipExitCloseState(dispatchHelper ?: helper)
            }
        }
    }

    fun syncNow() {
        if (destroyed || activity.isDestroyed) return
        ensureReceiverRegistered()
        val helper = resolveActiveHelper()
        if (helper == null) {
            lastTrackedTarget = null
            sourceRectTracker.detach()
            return
        }
        if (!isCurrentlyInPipMode) {
            ensureTrackerAttached(helper)
        }
        val (aspectW, aspectH) = helper.resolveEffectiveAspectRatio()
        val autoEnterEligible = helper.shouldAutoEnter()
        updatePictureInPictureParams(
            autoEnterEligible = autoEnterEligible,
            aspectWidth = aspectW,
            aspectHeight = aspectH
        )
    }

    internal fun attachBackend(backend: AndroidPipBackend, helper: FragmentPipHelper) {
        boundBackendRef = WeakReference(backend)
        attachedBackendHelper = helper
        if (!destroyed) {
            AndroidViewHandle.runOnMainThread {
                if (!destroyed) {
                    syncNow()
                }
            }
        }
    }

    internal fun detachBackend(backend: AndroidPipBackend) {
        if (boundBackendRef?.get() === backend) {
            boundBackendRef = null
            attachedBackendHelper = null
        }
    }

    internal fun exitPictureInPictureIfActive(): Boolean {
        if (destroyed || !isCurrentlyInPipMode) return false
        return try {
            val restoreIntent = Intent(activity, activity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            activity.startActivity(restoreIntent)
            true
        } catch (err: Exception) {
            if (err is CancellationException) throw err
            false
        }
    }

    internal fun resolveActiveHelper(): FragmentPipHelper? {
        val registryHelper = resolveHelperFromFragmentHierarchy(activity.hostedFragment)
            ?: FragmentPipRegistry.findForWindow(activity.activityWindow)
        val raw = registryHelper ?: attachedBackendHelper ?: return null
        return try {
            raw.effectiveHelper()
        } catch (err: Exception) {
            if (err is CancellationException) throw err
            raw
        }
    }

    private fun resolveRootHelper(): FragmentPipHelper? =
        activity.hostedFragment?.let { FragmentPipRegistry.findForFragment(it) }
            ?: FragmentPipRegistry.findForWindow(activity.activityWindow)
            ?: attachedBackendHelper

    private fun resolveHelperFromFragmentHierarchy(rootFragment: Fragment?): FragmentPipHelper? {
        var current: Fragment? = rootFragment
        var depth = 0
        val chain = mutableListOf<Fragment>()
        while (current != null && depth < 16) {
            chain.add(current)
            current = (current as? ChildFragmentHost)?.activeChildFragment
            depth++
        }
        for (frag in chain.asReversed()) {
            FragmentPipRegistry.findForFragment(frag)?.let { return it }
        }
        return null
    }

    private fun markHierarchyEnteringPip(helper: FragmentPipHelper?, entering: Boolean) {
        helper?.markEnteringPip(entering)
        attachedBackendHelper?.markEnteringPip(entering)
        FragmentPipRegistry.findForWindow(activity.activityWindow)?.markEnteringPip(entering)
        var current: Fragment? = activity.hostedFragment
        var depth = 0
        while (current != null && depth < 16) {
            FragmentPipRegistry.findForFragment(current)?.markEnteringPip(entering)
            current = (current as? ChildFragmentHost)?.activeChildFragment
            depth++
        }
    }

    private fun ensureTrackerAttached(helper: FragmentPipHelper) {
        val target = helper.resolveEffectiveTarget()
        val fallbackHost: View? = activity.contentContainer ?: activity.window?.decorView
        isSyncingTracker = true
        try {
            if (target !== lastTrackedTarget) {
                lastTrackedTarget = target
            }
            sourceRectTracker.track(
                component = target,
                fallbackHostView = fallbackHost,
                preferredAspectRatio = null
            )
            sourceRectTracker.refresh()
        } finally {
            isSyncingTracker = false
        }
    }

    private fun resolveTargetAndroidView(component: AbstractComponent?): View? {
        if (component == null) return null
        val impl = try {
            component.ensureNativeImpl()
        } catch (err: Exception) {
            if (err is CancellationException) throw err
            null
        } as? AndroidBaseNativeImpl
        return impl?.nativeWidget?.androidView
    }

    private fun notifyOuterHostedFragmentIfDistinct(helper: FragmentPipHelper?, inPip: Boolean) {
        val hosted = activity.hostedFragment ?: return
        if (helper == null || hosted !== helper.fragment) {
            try {
                hosted.presentationMode =
                    if (inPip) com.nexustools.genericui.window.WindowPresentationMode.COMPACT_FLOATING
                    else com.nexustools.genericui.window.WindowPresentationMode.NORMAL
            } catch (err: Exception) {
                if (err is CancellationException) throw err
            }
        }
    }

    private fun evaluatePipExitCloseState(helper: FragmentPipHelper?) {
        if (isActivityStoppedOrStopping()) {
            dispatchCloseOnce(helper)
            return
        }
        pendingCloseCheckRunnable?.let { mainHandler?.removeCallbacks(it) }
        val check = Runnable {
            pendingCloseCheckRunnable = null
            if (!destroyed && !isCurrentlyInPipMode && isActivityStoppedOrStopping()) {
                dispatchCloseOnce(resolveActiveHelper() ?: helper)
            }
        }
        pendingCloseCheckRunnable = check
        postOnMain(check)
    }

    private fun isActivityStoppedOrStopping(): Boolean {
        if (activity.isFinishing || activity.isDestroyed) return true
        val state = try {
            activity.lifecycle.currentState
        } catch (err: Exception) {
            if (err is CancellationException) throw err
            null
        } ?: return false
        return !state.isAtLeast(Lifecycle.State.STARTED)
    }

    private fun dispatchCloseOnce(helper: FragmentPipHelper?) {
        if (closeDispatchedForCurrentExit) return
        closeDispatchedForCurrentExit = true
        helper?.dispatchCloseRequestedFromBackend()
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun buildPictureInPictureParams(
        helper: FragmentPipHelper?,
        autoEnterEligible: Boolean,
        aspectWidth: Int,
        aspectHeight: Int
    ): PictureInPictureParams? = try {
        val builder = PictureInPictureParams.Builder()
        val rational = AndroidPipSourceRectTracker.clampAspectRatio(aspectWidth, aspectHeight)
        builder.setAspectRatio(rational)

        val rect = sourceRectTracker.currentSourceRect
        if (rect != null && !rect.isEmpty) {
            builder.setSourceRectHint(rect)
        }

        val actions = helper?.resolveEffectiveActions().orEmpty()
        builder.setActions(buildRemoteActions(actions))

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val enabled = helper?.isEffectivelyEnabled() ?: false
            val autoEnterBg = helper?.resolveEffectiveConfig()?.autoEnterOnBackground ?: false
            builder.setAutoEnterEnabled(enabled && autoEnterBg && autoEnterEligible)
            builder.setSeamlessResizeEnabled(true)
        }
        builder.build()
    } catch (err: Exception) {
        if (err is CancellationException) throw err
        null
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun buildRemoteActions(actions: List<PipAction>): List<RemoteAction> {
        if (actions.isEmpty()) return emptyList()
        val maxActions = try {
            activity.maxNumPictureInPictureActions
        } catch (err: Exception) {
            if (err is CancellationException) throw err
            0
        }
        val bounded = if (maxActions > 0) actions.take(maxActions) else actions
        val result = ArrayList<RemoteAction>(bounded.size)
        for ((index, action) in bounded.withIndex()) {
            val icon = AndroidPipIconRenderer.renderIcon(activity, action)
            val title = action.label.ifBlank { action.id }
            val intent = Intent(actionIntentAction).apply {
                setPackage(activity.packageName)
                putExtra(EXTRA_ACTION_ID, action.id)
            }
            val pendingIntent = PendingIntent.getBroadcast(
                activity,
                (instanceId shl 8) + index,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val remoteAction = RemoteAction(icon, title, title, pendingIntent).apply {
                isEnabled = action.enabled
            }
            result.add(remoteAction)
        }
        return result
    }

    private fun ensureReceiverRegistered() {
        if (receiverRegistered || destroyed || activity.isDestroyed) return
        try {
            ContextCompat.registerReceiver(
                activity,
                actionReceiver,
                IntentFilter(actionIntentAction),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            receiverRegistered = true
        } catch (err: Exception) {
            if (err is CancellationException) throw err
        }
    }

    private fun unregisterReceiverSafely() {
        if (!receiverRegistered) return
        receiverRegistered = false
        try {
            activity.unregisterReceiver(actionReceiver)
        } catch (err: Exception) {
            if (err is CancellationException) throw err
        }
    }

    private fun postOnMain(runnable: Runnable) {
        val handler = mainHandler
        if (handler != null) {
            handler.post(runnable)
        } else {
            AndroidViewHandle.runOnMainThread { runnable.run() }
        }
    }

    private fun postOnMain(block: () -> Unit) {
        val handler = mainHandler
        if (handler != null) {
            handler.post(block)
        } else {
            AndroidViewHandle.runOnMainThread(block)
        }
    }

    companion object {
        internal const val EXTRA_ACTION_ID: String = "com.nexustools.genericui.ext.pip.EXTRA_ACTION_ID"
        private const val ACTION_PREFIX: String = "com.nexustools.genericui.ext.pip.ACTION"
        private val NEXT_INSTANCE_ID: AtomicInteger = AtomicInteger(1)

        private val delegatesByActivity: MutableMap<GenericUiFragmentActivity, AndroidPipActivityDelegate> =
            Collections.synchronizedMap(WeakHashMap())

        private fun registerDelegate(
            activity: GenericUiFragmentActivity,
            delegate: AndroidPipActivityDelegate
        ) {
            delegatesByActivity[activity] = delegate
        }

        private fun unregisterDelegate(
            activity: GenericUiFragmentActivity,
            delegate: AndroidPipActivityDelegate
        ) {
            synchronized(delegatesByActivity) {
                if (delegatesByActivity[activity] === delegate) {
                    delegatesByActivity.remove(activity)
                }
            }
        }

        internal fun findForActivity(activity: Activity?): AndroidPipActivityDelegate? {
            val fragActivity = activity as? GenericUiFragmentActivity ?: return null
            return delegatesByActivity[fragActivity]
        }

        internal fun findForWindow(window: IWindow?): AndroidPipActivityDelegate? {
            if (window == null) return null
            synchronized(delegatesByActivity) {
                for ((act, delegate) in delegatesByActivity) {
                    if (!act.isDestroyed && act.activityWindow === window) {
                        return delegate
                    }
                }
            }
            return null
        }

        internal fun findForFragment(fragment: Fragment?): AndroidPipActivityDelegate? {
            if (fragment == null) return null
            synchronized(delegatesByActivity) {
                for ((act, delegate) in delegatesByActivity) {
                    if (!act.isDestroyed && containsFragment(act.hostedFragment, fragment)) {
                        return delegate
                    }
                }
            }
            return null
        }

        private fun containsFragment(root: Fragment?, target: Fragment): Boolean {
            var current: Fragment? = root
            var depth = 0
            while (current != null && depth < 16) {
                if (current === target) return true
                current = (current as? ChildFragmentHost)?.activeChildFragment
                depth++
            }
            return false
        }
    }
}
