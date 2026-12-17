@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.mediacontrols.windows

import com.nexustools.genericui.ext.mediacontrols.MediaControlAction
import com.nexustools.genericui.ext.mediacontrols.MediaControlButtonConfig
import com.nexustools.genericui.ext.mediacontrols.MediaControlEventSource
import com.nexustools.genericui.ext.mediacontrols.MediaControlListener
import com.nexustools.genericui.ext.mediacontrols.MediaControlMetadata
import com.nexustools.genericui.ext.mediacontrols.MediaControlSurface
import com.nexustools.genericui.ext.mediacontrols.MediaControlsCapabilities
import com.nexustools.genericui.ext.mediacontrols.MediaControlsNativeImpl
import com.nexustools.genericui.ext.mediacontrols.MediaControlsStateSupport
import com.nexustools.genericui.ext.mediacontrols.MediaPlaybackStatus
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.genericui.window.IWindow
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaque
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.LongVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.plus
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toLong
import kotlinx.cinterop.value
import platform.windows.DWORDVar
import platform.windows.FindWindowExW
import platform.windows.GetActiveWindow
import platform.windows.GetCurrentProcessId
import platform.windows.GetProcAddress
import platform.windows.GetWindowThreadProcessId
import platform.windows.HICON
import platform.windows.HRESULT
import platform.windows.HWND
import platform.windows.LPARAM
import platform.windows.LRESULT
import platform.windows.LoadLibraryW
import platform.windows.RegisterWindowMessageW
import platform.windows.UINT
import platform.windows.ULONG
import platform.windows.ULONGLONG
import platform.windows.WM_COMMAND
import platform.windows.WM_KEYDOWN
import platform.windows.WM_NCDESTROY
import platform.windows.WM_SYSKEYDOWN
import platform.windows.WPARAM
import com.nexustools.knode.runtime.KNodePlatformLock

private val winControlsLock = KNodePlatformLock()
private val activeWindowsMediaControlsInstances = mutableListOf<WindowsMediaControlsImpl>()
private var subclassedHwnd: HWND? = null
private var taskbarButtonCreatedMsgId: UInt = 0u
private const val MEDIA_CONTROLS_SUBCLASS_ID: ULong = 0x47554D43uL

private object Win32Comctl32Subclass {
    private var loaded = false
    private var fnSetWindowSubclass: CPointer<
        CFunction<(HWND?, CPointer<CFunction<(HWND?, UINT, WPARAM, LPARAM, ULong, ULong) -> LRESULT>>, ULong, ULong) -> Int>
        >? = null
    private var fnRemoveWindowSubclass: CPointer<
        CFunction<(HWND?, CPointer<CFunction<(HWND?, UINT, WPARAM, LPARAM, ULong, ULong) -> LRESULT>>, ULong) -> Int>
        >? = null
    private var fnDefSubclassProc: CPointer<CFunction<(HWND?, UINT, WPARAM, LPARAM) -> LRESULT>>? = null

    fun ensureLoaded(): Boolean = winControlsLock.withLock {
        if (loaded) {
            return@withLock fnSetWindowSubclass != null && fnRemoveWindowSubclass != null && fnDefSubclassProc != null
        }
        loaded = true
        val comctl = LoadLibraryW("comctl32.dll") ?: return@withLock false
        fnSetWindowSubclass = GetProcAddress(comctl, "SetWindowSubclass")?.reinterpret()
        fnRemoveWindowSubclass = GetProcAddress(comctl, "RemoveWindowSubclass")?.reinterpret()
        fnDefSubclassProc = GetProcAddress(comctl, "DefSubclassProc")?.reinterpret()
        fnSetWindowSubclass != null && fnRemoveWindowSubclass != null && fnDefSubclassProc != null
    }

    fun install(hwnd: HWND): Boolean {
        if (!ensureLoaded()) return false
        val fn = fnSetWindowSubclass ?: return false
        return fn.invoke(hwnd, staticCFunction(::win32MediaSubclassProc), MEDIA_CONTROLS_SUBCLASS_ID, 0uL) != 0
    }

    fun remove(hwnd: HWND) {
        val fn = fnRemoveWindowSubclass ?: return
        fn.invoke(hwnd, staticCFunction(::win32MediaSubclassProc), MEDIA_CONTROLS_SUBCLASS_ID)
    }

    fun defProc(hwnd: HWND?, msg: UINT, wParam: WPARAM, lParam: LPARAM): LRESULT {
        val fn = fnDefSubclassProc ?: return 0L
        return fn.invoke(hwnd, msg, wParam, lParam)
    }
}

@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
private fun win32MediaSubclassProc(
    hwnd: HWND?,
    msg: UINT,
    wParam: WPARAM,
    lParam: LPARAM,
    @Suppress("UNUSED_PARAMETER") uIdSubclass: ULong,
    @Suppress("UNUSED_PARAMETER") dwRefData: ULong
): LRESULT {
    val msgInt = msg.toInt()
    val snapshot = winControlsLock.withLock { activeWindowsMediaControlsInstances.toList() }
    if (taskbarButtonCreatedMsgId != 0u && msg == taskbarButtonCreatedMsgId) {
        for (instance in snapshot) {
            instance.onTaskbarButtonCreated(hwnd)
        }
    } else if (msgInt == WM_KEYDOWN || msgInt == WM_SYSKEYDOWN) {
        val vkCode = wParam.toInt()
        if (WindowsMediaControlsImpl.isMappedMediaVirtualKey(vkCode)) {
            val targets = snapshot.filter { it.isHardwareKeyDispatchActive() }
            if (targets.isNotEmpty()) {
                GenericUiThreading.runOnLogic {
                    for (instance in targets) {
                        instance.handleVirtualKey(vkCode)
                    }
                }
                return 0L
            }
        }
    } else if (msgInt == WindowsMediaControlsImpl.WM_APPCOMMAND) {
        val appCmd = ((lParam ushr 16) and 0x0FFFL).toInt()
        if (WindowsMediaControlsImpl.isMappedMediaAppCommand(appCmd)) {
            val targets = snapshot.filter { it.isActive() }
            if (targets.isNotEmpty()) {
                GenericUiThreading.runOnLogic {
                    for (instance in targets) {
                        instance.handleAppCommand(appCmd)
                    }
                }
                return 1L
            }
        }
    } else if (msgInt == WM_COMMAND) {
        val notifyCode = ((wParam.toLong() ushr 16) and 0xFFFFL).toInt()
        val buttonId = (wParam.toLong() and 0xFFFFL).toInt()
        if (notifyCode == WindowsMediaControlsImpl.THBN_CLICKED) {
            for (instance in snapshot) {
                instance.handleTaskbarButtonClick(buttonId)
            }
        }
    } else if (msgInt == WM_NCDESTROY && hwnd != null) {
        Win32Comctl32Subclass.remove(hwnd)
        winControlsLock.withLock {
            if (subclassedHwnd == hwnd) {
                subclassedHwnd = null
            }
        }
    }
    return Win32Comctl32Subclass.defProc(hwnd, msg, wParam, lParam)
}

/**
 * Windows (`mingwX64`) implementation of [MediaControlsNativeImpl].
 *
 * Binds per-HWND `SetWindowSubclass` (`comctl32.dll`) for `WM_APPCOMMAND`, `WM_KEYDOWN`/`WM_SYSKEYDOWN`
 * multimedia keys, and Windows Taskbar thumbnail preview transport buttons
 * (`ITaskbarList3::ThumbBarAddButtons` / `ThumbBarUpdateButtons`) for Previous (`1001`),
 * Play/Pause (`1002`), Next (`1003`), and Stop (`1004`).
 */
internal class WindowsMediaControlsImpl : MediaControlsNativeImpl {
    companion object {
        const val VK_VOLUME_MUTE: Int = 0xAD
        const val VK_VOLUME_DOWN: Int = 0xAE
        const val VK_VOLUME_UP: Int = 0xAF
        const val VK_MEDIA_NEXT_TRACK: Int = 0xB0
        const val VK_MEDIA_PREV_TRACK: Int = 0xB1
        const val VK_MEDIA_STOP: Int = 0xB2
        const val VK_MEDIA_PLAY_PAUSE: Int = 0xB3

        const val WM_APPCOMMAND: Int = 0x0319
        const val APPCOMMAND_VOLUME_MUTE: Int = 8
        const val APPCOMMAND_VOLUME_DOWN: Int = 9
        const val APPCOMMAND_VOLUME_UP: Int = 10
        const val APPCOMMAND_MEDIA_NEXTTRACK: Int = 11
        const val APPCOMMAND_MEDIA_PREVIOUSTRACK: Int = 12
        const val APPCOMMAND_MEDIA_STOP: Int = 13
        const val APPCOMMAND_MEDIA_PLAY_PAUSE: Int = 14
        const val APPCOMMAND_MEDIA_PLAY: Int = 46
        const val APPCOMMAND_MEDIA_PAUSE: Int = 47
        const val APPCOMMAND_MEDIA_FAST_FORWARD: Int = 49
        const val APPCOMMAND_MEDIA_REWIND: Int = 50

        const val THBN_CLICKED: Int = 0x1800
        const val THUMB_BUTTON_PREVIOUS_ID: Int = 1001
        const val THUMB_BUTTON_PLAY_PAUSE_ID: Int = 1002
        const val THUMB_BUTTON_NEXT_ID: Int = 1003
        const val THUMB_BUTTON_STOP_ID: Int = 1004

        private const val THB_ICON: Int = 0x0002
        private const val THB_TOOLTIP: Int = 0x0004
        private const val THB_FLAGS: Int = 0x0008

        const val THBF_ENABLED: Int = 0x0000
        const val THBF_DISABLED: Int = 0x0001
        const val THBF_HIDDEN: Int = 0x0008

        private const val TBPF_NOPROGRESS: Int = 0x0000
        private const val TBPF_INDETERMINATE: Int = 0x0001
        private const val TBPF_NORMAL: Int = 0x0002
        private const val TBPF_PAUSED: Int = 0x0008

        private const val COINIT_APARTMENTTHREADED: UInt = 0x2u
        private const val CLSCTX_INPROC_SERVER: UInt = 0x1u
        private const val THUMBBUTTON_SIZE_X64: Int = 552

        internal fun mapVirtualKeyToAction(vkCode: Int): MediaControlAction? = when (vkCode) {
            VK_MEDIA_PLAY_PAUSE -> MediaControlAction.PLAY_PAUSE
            VK_MEDIA_STOP -> MediaControlAction.STOP
            VK_MEDIA_NEXT_TRACK -> MediaControlAction.NEXT
            VK_MEDIA_PREV_TRACK -> MediaControlAction.PREVIOUS
            VK_VOLUME_MUTE -> MediaControlAction.MUTE_TOGGLE
            VK_VOLUME_DOWN -> MediaControlAction.VOLUME_DOWN
            VK_VOLUME_UP -> MediaControlAction.VOLUME_UP
            else -> null
        }

        internal fun isMappedMediaVirtualKey(vkCode: Int): Boolean =
            mapVirtualKeyToAction(vkCode) != null

        internal fun mapAppCommandToAction(appCommand: Int): MediaControlAction? = when (appCommand) {
            APPCOMMAND_MEDIA_PLAY_PAUSE -> MediaControlAction.PLAY_PAUSE
            APPCOMMAND_MEDIA_PLAY -> MediaControlAction.PLAY
            APPCOMMAND_MEDIA_PAUSE -> MediaControlAction.PAUSE
            APPCOMMAND_MEDIA_STOP -> MediaControlAction.STOP
            APPCOMMAND_MEDIA_NEXTTRACK -> MediaControlAction.NEXT
            APPCOMMAND_MEDIA_PREVIOUSTRACK -> MediaControlAction.PREVIOUS
            APPCOMMAND_MEDIA_FAST_FORWARD -> MediaControlAction.FAST_FORWARD
            APPCOMMAND_MEDIA_REWIND -> MediaControlAction.REWIND
            APPCOMMAND_VOLUME_MUTE -> MediaControlAction.MUTE_TOGGLE
            APPCOMMAND_VOLUME_DOWN -> MediaControlAction.VOLUME_DOWN
            APPCOMMAND_VOLUME_UP -> MediaControlAction.VOLUME_UP
            else -> null
        }

        internal fun isMappedMediaAppCommand(appCommand: Int): Boolean =
            mapAppCommandToAction(appCommand) != null
    }

    override val capabilities: MediaControlsCapabilities = MediaControlsCapabilities(
        supportedSurfaces = setOf(
            MediaControlSurface.SYSTEM_TRANSPORT,
            MediaControlSurface.WINDOW_PREVIEW,
            MediaControlSurface.HARDWARE_KEYS
        )
    )

    private val state = MediaControlsStateSupport(capabilities)
    private val iconFactory = Win32MediaThumbIconFactory()
    private var taskbarList3Ptr: COpaquePointer? = null
    private var lastSyncedTaskbarButtons: List<Triple<Int, String, Int>>? = null
    private var lastSyncedTaskbarPlaying: Boolean? = null
    private var lastSyncedTooltipText: String? = null
    private var lastSyncedProgressState: Int = -1
    private var lastSyncedProgressBucket: Long = -1L

    var targetHwnd: HWND? = null

    var taskbarButtonsAdded: Boolean = false
        private set

    var isWindowSubclassInstalled: Boolean = false
        private set

    val taskbarButtonCreatedMessageId: UInt
        get() = taskbarButtonCreatedMsgId

    override val isDisposed: Boolean
        get() = state.isDisposed

    private fun resolveActiveProcessHwnd(): HWND? {
        targetHwnd?.let { return it }
        val currentPid = GetCurrentProcessId()
        val active = GetActiveWindow()
        if (active != null) {
            val matchesPid = memScoped {
                val pidVar = alloc<DWORDVar>()
                GetWindowThreadProcessId(active, pidVar.ptr)
                pidVar.value == currentPid
            }
            if (matchesPid) {
                targetHwnd = active
                return active
            }
        }
        var candidate: HWND? = FindWindowExW(null, null, "GenericUIWin32HostWindowW", null)
        while (candidate != null) {
            val matchesPid = memScoped {
                val pidVar = alloc<DWORDVar>()
                GetWindowThreadProcessId(candidate, pidVar.ptr)
                pidVar.value == currentPid
            }
            if (matchesPid) {
                targetHwnd = candidate
                return candidate
            }
            candidate = FindWindowExW(null, candidate, "GenericUIWin32HostWindowW", null)
        }
        return null
    }

    private fun ensureActiveBindingsReady() {
        if (!isActive()) return
        if (subclassedHwnd == null || taskbarList3Ptr == null) {
            ensureWin32Bindings()
        }
        syncWindowSubclassState()
    }

    override fun bindWindow(window: IWindow?) {
        state.bindWindow(window)
        if (isActive()) {
            ensureWin32Bindings()
            syncWindowSubclassState()
            syncTaskbarButtons()
            syncTaskbarTooltipAndProgress()
        }
    }

    override fun setActive(active: Boolean) {
        if (isDisposed) return
        val wasActive = state.setActive(active)
        if (active && !wasActive) {
            winControlsLock.withLock {
                if (this !in activeWindowsMediaControlsInstances) {
                    activeWindowsMediaControlsInstances.add(this)
                }
            }
            ensureWin32Bindings()
            syncWindowSubclassState()
            syncTaskbarButtons()
            syncTaskbarTooltipAndProgress()
        } else if (!active && wasActive) {
            winControlsLock.withLock {
                activeWindowsMediaControlsInstances.remove(this)
            }
            syncWindowSubclassState()
            syncTaskbarButtons()
        }
    }

    override fun isActive(): Boolean = state.isActive()

    override fun setEnabledSurfaces(surfaces: Set<MediaControlSurface>) {
        state.setEnabledSurfaces(surfaces)
        if (isActive()) {
            ensureActiveBindingsReady()
        }
        syncWindowSubclassState()
        syncTaskbarButtons()
    }

    override fun updateMetadata(metadata: MediaControlMetadata) {
        state.updateMetadata(metadata)
        if (isActive()) {
            ensureActiveBindingsReady()
            syncTaskbarTooltipAndProgress()
        }
    }

    override fun updatePlaybackStatus(
        status: MediaPlaybackStatus,
        positionMs: Long,
        durationMs: Long,
        playbackRate: Float
    ) {
        state.updatePlaybackStatus(status, positionMs, durationMs, playbackRate)
        if (isActive()) {
            ensureActiveBindingsReady()
            syncTaskbarButtons()
            syncTaskbarTooltipAndProgress()
        }
    }

    override fun updateButtonConfig(config: MediaControlButtonConfig) {
        state.updateButtonConfig(config)
        if (isActive()) {
            ensureActiveBindingsReady()
            syncTaskbarButtons()
        }
    }

    override fun setListener(listener: MediaControlListener?) {
        state.setListener(listener)
    }

    override fun simulateMediaKeyEvent(
        action: MediaControlAction,
        source: MediaControlEventSource,
        seekPositionMs: Long?
    ) {
        state.dispatchEvent(action, source, seekPositionMs)
    }

    internal fun isHardwareKeyDispatchActive(): Boolean =
        isActive() && state.isSurfaceEnabled(MediaControlSurface.HARDWARE_KEYS)

    fun handleVirtualKey(vkCode: Int): Boolean {
        if (!isHardwareKeyDispatchActive()) return false
        val action = mapVirtualKeyToAction(vkCode) ?: return false
        return state.dispatchWithCrossSourceDedupe(action, MediaControlEventSource.KEYBOARD_MEDIA_KEY)
    }

    fun handleAppCommand(appCommand: Int): Boolean {
        if (!isActive()) return false
        val action = mapAppCommandToAction(appCommand) ?: return false
        return state.dispatchWithCrossSourceDedupe(action, MediaControlEventSource.SYSTEM_TRANSPORT)
    }

    fun handleTaskbarButtonClick(buttonId: Int): Boolean {
        if (!isActive() || !state.isSurfaceEnabled(MediaControlSurface.WINDOW_PREVIEW)) return false
        val cfg = state.currentButtonConfig
        val action = when (buttonId) {
            THUMB_BUTTON_PREVIOUS_ID -> if (cfg.previousEnabled) MediaControlAction.PREVIOUS else return false
            THUMB_BUTTON_PLAY_PAUSE_ID -> if (cfg.playPauseEnabled) {
                if (state.currentPlaybackStatus == MediaPlaybackStatus.PLAYING) {
                    MediaControlAction.PAUSE
                } else {
                    MediaControlAction.PLAY
                }
            } else {
                return false
            }
            THUMB_BUTTON_NEXT_ID -> if (cfg.nextEnabled) MediaControlAction.NEXT else return false
            THUMB_BUTTON_STOP_ID -> if (cfg.stopEnabled) MediaControlAction.STOP else return false
            else -> return false
        }
        return state.dispatchEvent(action, MediaControlEventSource.TASKBAR_THUMBNAIL_TOOLBAR)
    }

    internal fun onTaskbarButtonCreated(hwnd: HWND?) {
        taskbarButtonsAdded = false
        lastSyncedTaskbarButtons = null
        lastSyncedTaskbarPlaying = null
        lastSyncedTooltipText = null
        lastSyncedProgressState = -1
        lastSyncedProgressBucket = -1L
        if (isActive() && hwnd != null) {
            ensureTaskbarListComInitialized()
            syncTaskbarButtons()
            syncTaskbarTooltipAndProgress()
        }
    }

    internal fun resolveTaskbarButtonIcon(buttonId: Int): HICON? = when (buttonId) {
        THUMB_BUTTON_PREVIOUS_ID -> iconFactory.getPrevIcon()
        THUMB_BUTTON_PLAY_PAUSE_ID -> if (state.currentPlaybackStatus == MediaPlaybackStatus.PLAYING) {
            iconFactory.getPauseIcon()
        } else {
            iconFactory.getPlayIcon()
        }
        THUMB_BUTTON_NEXT_ID -> iconFactory.getNextIcon()
        THUMB_BUTTON_STOP_ID -> iconFactory.getStopIcon()
        else -> null
    }

    /**
     * Returns the current resolved state of the 4 Windows Taskbar thumbnail buttons
     * (`id`, `tooltip`, `flags`) for deterministic inspection and testing.
     */
    fun resolveTaskbarButtonsSnapshot(): List<Triple<Int, String, Int>> {
        val enabled = isActive() && state.isSurfaceEnabled(MediaControlSurface.WINDOW_PREVIEW)
        val cfg = state.currentButtonConfig
        val isPlaying = state.currentPlaybackStatus == MediaPlaybackStatus.PLAYING

        val prevFlags = when {
            !enabled -> THBF_HIDDEN or THBF_DISABLED
            cfg.previousEnabled -> THBF_ENABLED
            else -> THBF_DISABLED
        }
        val playPauseFlags = when {
            !enabled -> THBF_HIDDEN or THBF_DISABLED
            cfg.playPauseEnabled -> THBF_ENABLED
            else -> THBF_DISABLED
        }
        val playPauseTip = if (isPlaying) cfg.pauseTooltip else cfg.playTooltip
        val nextFlags = when {
            !enabled -> THBF_HIDDEN or THBF_DISABLED
            cfg.nextEnabled -> THBF_ENABLED
            else -> THBF_DISABLED
        }
        val stopFlags = when {
            !enabled || !cfg.stopEnabled -> THBF_HIDDEN or THBF_DISABLED
            else -> THBF_ENABLED
        }

        return listOf(
            Triple(THUMB_BUTTON_PREVIOUS_ID, cfg.previousTooltip, prevFlags),
            Triple(THUMB_BUTTON_PLAY_PAUSE_ID, playPauseTip, playPauseFlags),
            Triple(THUMB_BUTTON_NEXT_ID, cfg.nextTooltip, nextFlags),
            Triple(THUMB_BUTTON_STOP_ID, cfg.stopTooltip, stopFlags)
        )
    }

    private fun ensureWin32Bindings() {
        if (taskbarButtonCreatedMsgId == 0u) {
            taskbarButtonCreatedMsgId = RegisterWindowMessageW("TaskbarButtonCreated")
        }
        val hwnd = resolveActiveProcessHwnd()
        if (hwnd != null) {
            winControlsLock.withLock {
                if (subclassedHwnd != hwnd) {
                    subclassedHwnd?.let { old -> Win32Comctl32Subclass.remove(old) }
                    if (Win32Comctl32Subclass.install(hwnd)) {
                        subclassedHwnd = hwnd
                    }
                }
            }
            ensureTaskbarListComInitialized()
        }
    }

    private fun syncWindowSubclassState() {
        val anyNeedsSubclass = winControlsLock.withLock { activeWindowsMediaControlsInstances.isNotEmpty() }
        if (anyNeedsSubclass) {
            val hwnd = resolveActiveProcessHwnd()
            if (hwnd != null) {
                winControlsLock.withLock {
                    if (subclassedHwnd != hwnd) {
                        subclassedHwnd?.let { old -> Win32Comctl32Subclass.remove(old) }
                        if (Win32Comctl32Subclass.install(hwnd)) {
                            subclassedHwnd = hwnd
                        }
                    }
                }
            }
            isWindowSubclassInstalled = winControlsLock.withLock { subclassedHwnd != null }
        } else {
            winControlsLock.withLock {
                subclassedHwnd?.let { old ->
                    Win32Comctl32Subclass.remove(old)
                    subclassedHwnd = null
                }
            }
            isWindowSubclassInstalled = false
        }
    }

    private fun writeGuidBytes(
        dst: CPointer<ByteVar>,
        data1: UInt,
        data2: UShort,
        data3: UShort,
        b0: Int,
        b1: Int,
        b2: Int,
        b3: Int,
        b4: Int,
        b5: Int,
        b6: Int,
        b7: Int
    ) {
        dst.reinterpret<UIntVar>().pointed.value = data1
        (dst + 4)!!.reinterpret<UShortVar>().pointed.value = data2
        (dst + 6)!!.reinterpret<UShortVar>().pointed.value = data3
        dst[8] = b0.toByte()
        dst[9] = b1.toByte()
        dst[10] = b2.toByte()
        dst[11] = b3.toByte()
        dst[12] = b4.toByte()
        dst[13] = b5.toByte()
        dst[14] = b6.toByte()
        dst[15] = b7.toByte()
    }

    private fun ensureTaskbarListComInitialized() {
        if (taskbarList3Ptr != null) return
        val ole32 = LoadLibraryW("ole32.dll") ?: return
        val coInitProc = GetProcAddress(ole32, "CoInitializeEx")
        val coCreateProc = GetProcAddress(ole32, "CoCreateInstance") ?: return
        val coInitFn = coInitProc?.reinterpret<CFunction<(COpaquePointer?, UInt) -> HRESULT>>()
        val coCreateFn = coCreateProc.reinterpret<CFunction<(COpaquePointer?, COpaquePointer?, UInt, COpaquePointer?, CPointer<COpaquePointerVar>?) -> HRESULT>>()

        memScoped {
            coInitFn?.invoke(null, COINIT_APARTMENTTHREADED)
            val clsid = allocArray<ByteVar>(16)
            writeGuidBytes(clsid, 0x56FDF344u, 0xFD6Du, 0x11D0u, 0x95, 0x8A, 0x00, 0x60, 0x97, 0xC9, 0xA0, 0x90)

            val iid = allocArray<ByteVar>(16)
            writeGuidBytes(iid, 0xEA1AFB91u, 0x9E28u, 0x4B86u, 0x90, 0xE9, 0x9E, 0x9F, 0x8A, 0x5E, 0xEF, 0xAF)

            val outPtr = alloc<COpaquePointerVar>()
            val hr = coCreateFn(clsid, null, CLSCTX_INPROC_SERVER, iid, outPtr.ptr)
            val created = outPtr.value
            if (hr >= 0 && created != null) {
                val vtable = created.reinterpret<CPointerVar<CPointerVar<COpaque>>>().pointed.value
                if (vtable != null) {
                    val hrInitFn = (vtable + 3)!!.pointed.value?.reinterpret<CFunction<(COpaquePointer?) -> HRESULT>>()
                    val initRes = hrInitFn?.invoke(created) ?: -1
                    if (initRes >= 0) {
                        taskbarList3Ptr = created
                    } else {
                        val releaseFn = (vtable + 2)!!.pointed.value?.reinterpret<CFunction<(COpaquePointer?) -> ULONG>>()
                        releaseFn?.invoke(created)
                    }
                }
            }
        }
    }

    private fun syncTaskbarButtons() {
        val hwnd = resolveActiveProcessHwnd() ?: return
        ensureTaskbarListComInitialized()
        val comPtr = taskbarList3Ptr ?: return
        val vtable = comPtr.reinterpret<CPointerVar<CPointerVar<COpaque>>>().pointed.value ?: return
        val buttons = resolveTaskbarButtonsSnapshot()
        val isPlaying = state.currentPlaybackStatus == MediaPlaybackStatus.PLAYING
        if (taskbarButtonsAdded && lastSyncedTaskbarButtons == buttons && lastSyncedTaskbarPlaying == isPlaying) return

        memScoped {
            val rawBuffer = allocArray<ByteVar>(buttons.size * THUMBBUTTON_SIZE_X64)
            for ((index, entry) in buttons.withIndex()) {
                val base = (rawBuffer + (index * THUMBBUTTON_SIZE_X64))!!
                val icon = resolveTaskbarButtonIcon(entry.first)
                val dwMaskPtr = base.reinterpret<UIntVar>()
                dwMaskPtr.pointed.value = (
                    THB_TOOLTIP or THB_FLAGS or (if (icon != null) THB_ICON else 0)
                    ).toUInt()

                val iIdPtr = (base + 4)!!.reinterpret<UIntVar>()
                iIdPtr.pointed.value = entry.first.toUInt()

                val iBitmapPtr = (base + 8)!!.reinterpret<UIntVar>()
                iBitmapPtr.pointed.value = 0u

                val hIconPtr = (base + 16)!!.reinterpret<LongVar>()
                hIconPtr.pointed.value = icon?.toLong() ?: 0L

                val szTipPtr = (base + 24)!!.reinterpret<UShortVar>()
                val tip = entry.second
                val maxChars = tip.length.coerceAtMost(259)
                for (cIdx in 0 until maxChars) {
                    szTipPtr[cIdx] = tip[cIdx].code.toUShort()
                }
                szTipPtr[maxChars] = 0u

                val dwFlagsPtr = (base + 544)!!.reinterpret<IntVar>()
                dwFlagsPtr.pointed.value = entry.third
            }

            val slotIndex = if (!taskbarButtonsAdded) 15 else 16
            val thumbFn = (vtable + slotIndex)!!.pointed.value
                ?.reinterpret<CFunction<(COpaquePointer?, HWND?, UINT, COpaquePointer?) -> HRESULT>>()
            val hr = thumbFn?.invoke(comPtr, hwnd, buttons.size.convert(), rawBuffer) ?: -1
            if (hr >= 0) {
                taskbarButtonsAdded = true
                lastSyncedTaskbarButtons = buttons
                lastSyncedTaskbarPlaying = isPlaying
            }
        }
    }

    private fun syncTaskbarTooltipAndProgress() {
        val hwnd = resolveActiveProcessHwnd() ?: return
        val comPtr = taskbarList3Ptr ?: return
        val vtable = comPtr.reinterpret<CPointerVar<CPointerVar<COpaque>>>().pointed.value ?: return

        val meta = state.currentMetadata
        val tooltipText = buildString {
            if (meta.title.isNotBlank()) append(meta.title)
            if (meta.artist.isNotBlank()) {
                if (isNotEmpty()) append(" - ")
                append(meta.artist)
            }
        }
        val durationMs = state.currentDurationMs
        val positionMs = state.currentPositionMs
        val targetProgressState = when (state.currentPlaybackStatus) {
            MediaPlaybackStatus.STOPPED -> TBPF_NOPROGRESS
            MediaPlaybackStatus.LOADING -> TBPF_INDETERMINATE
            MediaPlaybackStatus.PLAYING -> if (durationMs > 0L) TBPF_NORMAL else TBPF_NOPROGRESS
            MediaPlaybackStatus.PAUSED -> if (durationMs > 0L) TBPF_PAUSED else TBPF_NOPROGRESS
        }
        val targetBucket = if (durationMs > 0L && (targetProgressState == TBPF_NORMAL || targetProgressState == TBPF_PAUSED)) {
            (positionMs.coerceAtLeast(0L) * 200L) / durationMs.coerceAtLeast(1L)
        } else {
            -1L
        }
        val needTooltip = tooltipText != lastSyncedTooltipText
        val needProgressState = targetProgressState != lastSyncedProgressState
        val needProgressValue = targetBucket >= 0L && (needProgressState || targetBucket != lastSyncedProgressBucket)
        if (!needTooltip && !needProgressState && !needProgressValue) return

        memScoped {
            if (needTooltip) {
                val tipWide = allocArray<UShortVar>(tooltipText.length + 1)
                for (i in tooltipText.indices) {
                    tipWide[i] = tooltipText[i].code.toUShort()
                }
                tipWide[tooltipText.length] = 0u

                val setTooltipFn = (vtable + 19)!!.pointed.value
                    ?.reinterpret<CFunction<(COpaquePointer?, HWND?, CPointer<UShortVar>?) -> HRESULT>>()
                setTooltipFn?.invoke(comPtr, hwnd, if (tooltipText.isNotEmpty()) tipWide else null)
                lastSyncedTooltipText = tooltipText
            }

            if (needProgressState) {
                val setProgressStateFn = (vtable + 10)!!.pointed.value
                    ?.reinterpret<CFunction<(COpaquePointer?, HWND?, Int) -> HRESULT>>()
                setProgressStateFn?.invoke(comPtr, hwnd, targetProgressState)
                lastSyncedProgressState = targetProgressState
            }
            if (needProgressValue) {
                val setProgressValueFn = (vtable + 9)!!.pointed.value
                    ?.reinterpret<CFunction<(COpaquePointer?, HWND?, ULONGLONG, ULONGLONG) -> HRESULT>>()
                setProgressValueFn?.invoke(
                    comPtr,
                    hwnd,
                    positionMs.coerceAtLeast(0L).toULong(),
                    durationMs.coerceAtLeast(1L).toULong()
                )
                lastSyncedProgressBucket = targetBucket
            }
        }
    }

    override fun dispose() {
        if (isDisposed) return
        winControlsLock.withLock {
            activeWindowsMediaControlsInstances.remove(this)
        }
        state.markDisposed()
        syncWindowSubclassState()
        val comPtr = taskbarList3Ptr
        taskbarList3Ptr = null
        taskbarButtonsAdded = false
        lastSyncedTaskbarButtons = null
        lastSyncedTaskbarPlaying = null
        lastSyncedTooltipText = null
        lastSyncedProgressState = -1
        lastSyncedProgressBucket = -1L
        if (comPtr != null) {
            val vtable = comPtr.reinterpret<CPointerVar<CPointerVar<COpaque>>>().pointed.value
            val releaseFn = vtable?.let { (it + 2)?.pointed?.value?.reinterpret<CFunction<(COpaquePointer?) -> ULONG>>() }
            releaseFn?.invoke(comPtr)
        }
        iconFactory.destroyIcons()
    }
}
