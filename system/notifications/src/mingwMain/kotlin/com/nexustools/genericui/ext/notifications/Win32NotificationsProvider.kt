@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.notifications

import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.genericui.windows.Win32NativeWindowHost
import com.nexustools.genericui.windows.WindowsApplicationNativeImpl
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.set
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.wcstr
import platform.posix.memset
import platform.windows.CreateWindowExW
import platform.windows.DefWindowProcW
import platform.windows.DestroyWindow
import platform.windows.GetModuleHandleW
import platform.windows.HWND
import platform.windows.IDI_INFORMATION
import platform.windows.IsWindow
import platform.windows.LPARAM
import platform.windows.LRESULT
import platform.windows.LoadIconW
import platform.windows.NIF_ICON
import platform.windows.NIF_INFO
import platform.windows.NIF_MESSAGE
import platform.windows.NIF_TIP
import platform.windows.NIIF_INFO
import platform.windows.NIIF_WARNING
import platform.windows.NIM_ADD
import platform.windows.NIM_DELETE
import platform.windows.NIM_MODIFY
import platform.windows.NOTIFYICONDATAW
import platform.windows.RegisterClassExW
import platform.windows.Shell_NotifyIconW
import platform.windows.UINT
import platform.windows.WCHARVar
import platform.windows.WM_DESTROY
import platform.windows.WNDCLASSEXW
import platform.windows.WPARAM
import platform.windows.WS_EX_TOOLWINDOW
import platform.windows.WS_POPUP

private const val WIN32_NOTIFICATION_HOST_CLASS_NAME = "GenericUiExtNotificationsWin32Host"
private const val WIN32_WM_APP_NOTIFY_BALLOON: UInt = 0x8104u

private fun win32NotificationsHelperWndProc(
    hwnd: HWND?,
    msg: UINT,
    wParam: WPARAM,
    lParam: LPARAM
): LRESULT {
    when (msg.toInt()) {
        WIN32_WM_APP_NOTIFY_BALLOON.toInt() -> {
            Win32NotificationsProvider.handleNotificationCallback(lParam.toInt())
            return 0L
        }
        WM_DESTROY -> {
            Win32NotificationsProvider.onHelperHwndDestroyed(hwnd)
            return 0L
        }
    }
    return DefWindowProcW(hwnd, msg, wParam, lParam)
}

/**
 * Self-contained Windows [NotificationProvider] backed directly by `Shell_NotifyIconW`
 * (`NOTIFYICONDATAW` / `NIF_INFO` balloon & Windows Action Center toast notifications)
 * with its own dedicated message-only helper `HWND`.
 */
internal class Win32NotificationsProvider : DesktopNotificationsProvider(
    defaultBackendTarget = BackendTarget.Windows
) {
    private var iconInstalled: Boolean = false
    private var registeredHwnd: HWND? = null
    private var activeNotificationId: String? = null
    private var activeCallback: ((NotificationCallbackEvent) -> Unit)? = null
    private var activePrimaryActionId: String? = null

    init {
        companionLock.withLock {
            activeProvider = this
        }
    }

    override fun onShowNotification(
        notification: LocalNotification,
        resolvedIcon: String?,
        channel: LocalNotificationChannel?,
        onCallback: (NotificationCallbackEvent) -> Unit
    ) {
        lock.withLock {
            activeNotificationId = notification.id
            activeCallback = onCallback
            activePrimaryActionId = notification.actions.firstOrNull()?.id
        }

        if (!WindowsApplicationNativeImpl.interactiveWin32GuiEnabled) return
        val hwnd = resolveOrCreateNotificationHwnd() ?: return

        memScoped {
            val prevHwnd = registeredHwnd
            if (iconInstalled && prevHwnd != null && prevHwnd != hwnd && IsWindow(prevHwnd) != 0) {
                val delNid = alloc<NOTIFYICONDATAW>()
                memset(delNid.ptr, 0, sizeOf<NOTIFYICONDATAW>().toULong())
                delNid.cbSize = sizeOf<NOTIFYICONDATAW>().toUInt()
                delNid.hWnd = prevHwnd
                delNid.uID = NOTIFICATION_ICON_UID
                Shell_NotifyIconW(NIM_DELETE.toUInt(), delNid.ptr)
                iconInstalled = false
                registeredHwnd = null
            }

            if (!iconInstalled) {
                val addNid = alloc<NOTIFYICONDATAW>()
                memset(addNid.ptr, 0, sizeOf<NOTIFYICONDATAW>().toULong())
                addNid.cbSize = sizeOf<NOTIFYICONDATAW>().toUInt()
                addNid.hWnd = hwnd
                addNid.uID = NOTIFICATION_ICON_UID
                addNid.uCallbackMessage = WIN32_WM_APP_NOTIFY_BALLOON
                addNid.hIcon = Win32NativeWindowHost.appIconSmall ?: LoadIconW(null, IDI_INFORMATION)
                copyUtf16Truncated(
                    src = notification.title.ifBlank { "Notification" },
                    dst = addNid.szTip,
                    maxChars = 127
                )
                addNid.uFlags = (NIF_MESSAGE or NIF_ICON or NIF_TIP).toUInt()
                if (Shell_NotifyIconW(NIM_ADD.toUInt(), addNid.ptr) != 0) {
                    iconInstalled = true
                    registeredHwnd = hwnd
                }
            }

            val nid = alloc<NOTIFYICONDATAW>()
            memset(nid.ptr, 0, sizeOf<NOTIFYICONDATAW>().toULong())
            nid.cbSize = sizeOf<NOTIFYICONDATAW>().toUInt()
            nid.hWnd = hwnd
            nid.uID = NOTIFICATION_ICON_UID
            nid.uCallbackMessage = WIN32_WM_APP_NOTIFY_BALLOON
            nid.uFlags = NIF_INFO.toUInt()
            copyUtf16Truncated(notification.title, nid.szInfoTitle, 63)
            copyUtf16Truncated(notification.body, nid.szInfo, 255)
            nid.dwInfoFlags = if (channel?.highImportance == true) NIIF_WARNING.toUInt() else NIIF_INFO.toUInt()
            Shell_NotifyIconW(NIM_MODIFY.toUInt(), nid.ptr)
        }
    }

    override fun onDismissNotification(notificationId: String) {
        val clearBalloon = lock.withLock {
            if (activeNotificationId == notificationId) {
                activeNotificationId = null
                activeCallback = null
                activePrimaryActionId = null
                true
            } else {
                false
            }
        }
        if (clearBalloon && iconInstalled) {
            val hwnd = registeredHwnd
            if (hwnd != null && IsWindow(hwnd) != 0) {
                memScoped {
                    val nid = alloc<NOTIFYICONDATAW>()
                    memset(nid.ptr, 0, sizeOf<NOTIFYICONDATAW>().toULong())
                    nid.cbSize = sizeOf<NOTIFYICONDATAW>().toUInt()
                    nid.hWnd = hwnd
                    nid.uID = NOTIFICATION_ICON_UID
                    nid.uFlags = NIF_INFO.toUInt()
                    nid.szInfo[0] = 0u
                    nid.szInfoTitle[0] = 0u
                    Shell_NotifyIconW(NIM_MODIFY.toUInt(), nid.ptr)
                }
            }
        }
    }

    fun dispose() {
        if (iconInstalled) {
            val hwnd = registeredHwnd
            if (hwnd != null && IsWindow(hwnd) != 0) {
                memScoped {
                    val nid = alloc<NOTIFYICONDATAW>()
                    memset(nid.ptr, 0, sizeOf<NOTIFYICONDATAW>().toULong())
                    nid.cbSize = sizeOf<NOTIFYICONDATAW>().toUInt()
                    nid.hWnd = hwnd
                    nid.uID = NOTIFICATION_ICON_UID
                    Shell_NotifyIconW(NIM_DELETE.toUInt(), nid.ptr)
                }
            }
            iconInstalled = false
            registeredHwnd = null
        }
        lock.withLock {
            activeNotificationId = null
            activeCallback = null
            activePrimaryActionId = null
        }
        if (activeProvider === this) {
            activeProvider = null
        }
        destroyHelperHwnd()
    }

    private fun dispatchBalloonClick() {
        val (cb, actionId) = lock.withLock { activeCallback to activePrimaryActionId }
        cb ?: return
        val callbackEvent = if (actionId != null) {
            NotificationCallbackEvent(NotificationInteractionKind.ACTION, actionId)
        } else {
            NotificationCallbackEvent(NotificationInteractionKind.CLICKED)
        }
        GenericUiThreading.runOnLogic {
            cb.invoke(callbackEvent)
        }
    }

    private fun handleBalloonClosed() {
        val cb = lock.withLock {
            val existing = activeCallback
            activeNotificationId = null
            activeCallback = null
            activePrimaryActionId = null
            existing
        } ?: return
        GenericUiThreading.runOnLogic {
            cb.invoke(NotificationCallbackEvent(NotificationInteractionKind.DISMISSED))
        }
    }

    internal companion object {
        private const val NOTIFICATION_ICON_UID = 2002u
        private const val NIN_BALLOONHIDE = 0x0403
        private const val NIN_BALLOONTIMEOUT = 0x0404
        private const val NIN_BALLOONUSERCLICK = 0x0405
        private val companionLock = NotificationsLock()
        private var activeProvider: Win32NotificationsProvider? = null
        private var helperClassRegistered: Boolean = false
        private var helperHwnd: HWND? = null

        internal fun onHelperHwndDestroyed(hwnd: HWND?) {
            companionLock.withLock {
                if (hwnd == null || hwnd == helperHwnd) {
                    helperHwnd = null
                }
            }
        }

        internal fun handleNotificationCallback(eventCode: Int) {
            val provider = companionLock.withLock { activeProvider } ?: return
            when (eventCode and 0xFFFF) {
                NIN_BALLOONUSERCLICK -> provider.dispatchBalloonClick()
                NIN_BALLOONTIMEOUT, NIN_BALLOONHIDE -> provider.handleBalloonClosed()
            }
        }

        private fun resolveOrCreateNotificationHwnd(): HWND? = companionLock.withLock {
            helperHwnd?.takeIf { IsWindow(it) != 0 }?.let { return@withLock it }

            val hInstance = GetModuleHandleW(null)
            memScoped {
                if (!helperClassRegistered) {
                    val wc = alloc<WNDCLASSEXW>()
                    memset(wc.ptr, 0, sizeOf<WNDCLASSEXW>().toULong())
                    wc.cbSize = sizeOf<WNDCLASSEXW>().toUInt()
                    wc.lpfnWndProc = staticCFunction(::win32NotificationsHelperWndProc)
                    wc.hInstance = hInstance
                    wc.lpszClassName = WIN32_NOTIFICATION_HOST_CLASS_NAME.wcstr.ptr
                    RegisterClassExW(wc.ptr)
                    helperClassRegistered = true
                }
            }
            val created = CreateWindowExW(
                dwExStyle = WS_EX_TOOLWINDOW.toUInt(),
                lpClassName = WIN32_NOTIFICATION_HOST_CLASS_NAME,
                lpWindowName = "GenericUI Notifications Host",
                dwStyle = WS_POPUP,
                X = 0,
                Y = 0,
                nWidth = 0,
                nHeight = 0,
                hWndParent = null,
                hMenu = null,
                hInstance = hInstance,
                lpParam = null
            )
            helperHwnd = created
            created
        }

        private fun destroyHelperHwnd() {
            val hwnd = companionLock.withLock {
                val h = helperHwnd
                helperHwnd = null
                h
            } ?: return
            if (IsWindow(hwnd) != 0) {
                DestroyWindow(hwnd)
            }
        }

        private fun copyUtf16Truncated(
            src: String,
            dst: CPointer<WCHARVar>,
            maxChars: Int
        ) {
            val count = minOf(src.length, maxChars)
            for (i in 0 until count) {
                dst[i] = src[i].code.toUShort()
            }
            dst[count] = 0u
        }
    }
}
