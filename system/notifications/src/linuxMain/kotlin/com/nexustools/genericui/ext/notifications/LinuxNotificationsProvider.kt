@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.notifications

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.system.BackendTarget
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.staticCFunction

/**
 * Self-contained Linux [NotificationProvider] for GTK and KDE desktops backed directly by the
 * freedesktop.org `org.freedesktop.Notifications` D-Bus service (`Notify`, `CloseNotification`,
 * `ActionInvoked`, `NotificationClosed`).
 */
internal class LinuxNotificationsProvider : DesktopNotificationsProvider(
    defaultBackendTarget = BackendTarget.Gtk
) {
    private val dbusIdByLocalId = LinkedHashMap<String, UInt>()
    private val localIdByDbusId = LinkedHashMap<UInt, String>()
    private val callbacksByLocalId = LinkedHashMap<String, (NotificationCallbackEvent) -> Unit>()

    private var sessionBus: COpaquePointer? = null
    private var actionSignalSubId: UInt = 0u
    private var closedSignalSubId: UInt = 0u
    private var selfRef: StableRef<LinuxNotificationsProvider>? = null
    private var nextFallbackId: UInt = 1u
    private var disposedState = false

    override fun onShowNotification(
        notification: LocalNotification,
        resolvedIcon: String?,
        channel: LocalNotificationChannel?,
        onCallback: (NotificationCallbackEvent) -> Unit
    ) {
        val existingReplacesId = lock.withLock {
            if (disposedState) return
            callbacksByLocalId[notification.id] = onCallback
            dbusIdByLocalId[notification.id] ?: 0u
        }

        val bus = ensureSessionBus() ?: return
        val params = buildNotifyParams(notification, resolvedIcon, existingReplacesId, channel) ?: return
        val reply = LinuxNotificationsDbusBridge.dbusCallSync(
            connection = bus,
            busName = NOTIFICATIONS_BUS_NAME,
            objectPath = NOTIFICATIONS_OBJECT_PATH,
            interfaceName = NOTIFICATIONS_INTERFACE,
            methodName = "Notify",
            parameters = params
        )
        if (reply != null) {
            val child = LinuxNotificationsDbusBridge.variantGetChildValue(reply, 0)
            val serverId = if (child != null) LinuxNotificationsDbusBridge.variantGetUint32(child) else 0u
            LinuxNotificationsDbusBridge.variantUnref(child)
            LinuxNotificationsDbusBridge.variantUnref(reply)

            val resolvedId = if (serverId != 0u) serverId else lock.withLock {
                nextFallbackId++
            }
            lock.withLock {
                dbusIdByLocalId[notification.id] = resolvedId
                localIdByDbusId[resolvedId] = notification.id
            }
        }
    }

    override fun onDismissNotification(notificationId: String) {
        val dbusId = lock.withLock {
            if (disposedState) return
            callbacksByLocalId.remove(notificationId)
            val id = dbusIdByLocalId.remove(notificationId)
            if (id != null) localIdByDbusId.remove(id)
            id
        } ?: return

        val bus = lock.withLock { sessionBus } ?: return
        val uintArg = LinuxNotificationsDbusBridge.variantNewUint32(dbusId) ?: return
        val tuple = LinuxNotificationsDbusBridge.variantNewTuple(listOf(uintArg)) ?: run {
            LinuxNotificationsDbusBridge.variantUnref(uintArg)
            return
        }
        val reply = LinuxNotificationsDbusBridge.dbusCallSync(
            connection = bus,
            busName = NOTIFICATIONS_BUS_NAME,
            objectPath = NOTIFICATIONS_OBJECT_PATH,
            interfaceName = NOTIFICATIONS_INTERFACE,
            methodName = "CloseNotification",
            parameters = tuple
        )
        LinuxNotificationsDbusBridge.variantUnref(reply)
    }

    fun dispose() {
        val (bus, sub1, sub2, ref) = lock.withLock {
            if (disposedState) return
            disposedState = true
            dbusIdByLocalId.clear()
            localIdByDbusId.clear()
            callbacksByLocalId.clear()
            val b = sessionBus
            val s1 = actionSignalSubId
            val s2 = closedSignalSubId
            val r = selfRef
            sessionBus = null
            actionSignalSubId = 0u
            closedSignalSubId = 0u
            selfRef = null
            CleanupTuple(b, s1, s2, r)
        }
        if (bus != null) {
            LinuxNotificationsDbusBridge.dbusSignalUnsubscribe(bus, sub1)
            LinuxNotificationsDbusBridge.dbusSignalUnsubscribe(bus, sub2)
            LinuxNotificationsDbusBridge.objectUnref(bus)
        }
        ref?.dispose()
    }

    private fun ensureSessionBus(): COpaquePointer? {
        lock.withLock {
            if (disposedState) return null
            sessionBus?.let { return it }
        }
        val bus = LinuxNotificationsDbusBridge.busGetSessionSync() ?: return null
        val ref = StableRef.create(this)
        val actionCb = staticCFunction {
                _: COpaquePointer?,
                _: CPointer<ByteVar>?,
                _: CPointer<ByteVar>?,
                _: CPointer<ByteVar>?,
                _: CPointer<ByteVar>?,
                parameters: COpaquePointer?,
                userData: COpaquePointer? ->
            if (userData != null && parameters != null) {
                val mgr = userData.asStableRef<LinuxNotificationsProvider>().get()
                mgr.handleActionInvokedSignal(parameters)
            }
        }
        val closedCb = staticCFunction {
                _: COpaquePointer?,
                _: CPointer<ByteVar>?,
                _: CPointer<ByteVar>?,
                _: CPointer<ByteVar>?,
                _: CPointer<ByteVar>?,
                parameters: COpaquePointer?,
                userData: COpaquePointer? ->
            if (userData != null && parameters != null) {
                val mgr = userData.asStableRef<LinuxNotificationsProvider>().get()
                mgr.handleNotificationClosedSignal(parameters)
            }
        }

        val subAction = LinuxNotificationsDbusBridge.dbusSignalSubscribe(
            connection = bus,
            interfaceName = NOTIFICATIONS_INTERFACE,
            member = "ActionInvoked",
            objectPath = NOTIFICATIONS_OBJECT_PATH,
            callback = actionCb,
            userData = ref.asCPointer()
        )
        val subClosed = LinuxNotificationsDbusBridge.dbusSignalSubscribe(
            connection = bus,
            interfaceName = NOTIFICATIONS_INTERFACE,
            member = "NotificationClosed",
            objectPath = NOTIFICATIONS_OBJECT_PATH,
            callback = closedCb,
            userData = ref.asCPointer()
        )

        val stored = lock.withLock {
            if (disposedState || sessionBus != null) {
                false
            } else {
                sessionBus = bus
                selfRef = ref
                actionSignalSubId = subAction
                closedSignalSubId = subClosed
                true
            }
        }
        if (!stored) {
            LinuxNotificationsDbusBridge.dbusSignalUnsubscribe(bus, subAction)
            LinuxNotificationsDbusBridge.dbusSignalUnsubscribe(bus, subClosed)
            LinuxNotificationsDbusBridge.objectUnref(bus)
            ref.dispose()
            return lock.withLock { sessionBus }
        }
        return bus
    }

    private fun handleActionInvokedSignal(parameters: COpaquePointer) {
        val idChild = LinuxNotificationsDbusBridge.variantGetChildValue(parameters, 0)
        val keyChild = LinuxNotificationsDbusBridge.variantGetChildValue(parameters, 1)
        val dbusId = if (idChild != null) LinuxNotificationsDbusBridge.variantGetUint32(idChild) else 0u
        val actionKey = LinuxNotificationsDbusBridge.variantGetString(keyChild) ?: ""
        LinuxNotificationsDbusBridge.variantUnref(idChild)
        LinuxNotificationsDbusBridge.variantUnref(keyChild)

        val cb = lock.withLock {
            val localId = localIdByDbusId[dbusId]
            if (localId != null) callbacksByLocalId[localId] else null
        }
        if (cb != null && actionKey.isNotEmpty()) {
            val event = if (actionKey == "default") {
                NotificationCallbackEvent(NotificationInteractionKind.CLICKED)
            } else {
                NotificationCallbackEvent(NotificationInteractionKind.ACTION, actionKey)
            }
            cb(event)
        }
    }

    private fun handleNotificationClosedSignal(parameters: COpaquePointer) {
        val idChild = LinuxNotificationsDbusBridge.variantGetChildValue(parameters, 0)
        val dbusId = if (idChild != null) LinuxNotificationsDbusBridge.variantGetUint32(idChild) else 0u
        LinuxNotificationsDbusBridge.variantUnref(idChild)

        val cb = lock.withLock {
            val localId = localIdByDbusId.remove(dbusId) ?: return@withLock null
            dbusIdByLocalId.remove(localId)
            callbacksByLocalId.remove(localId)
        }
        cb?.invoke(NotificationCallbackEvent(NotificationInteractionKind.DISMISSED))
    }

    private fun buildNotifyParams(
        notification: LocalNotification,
        resolvedIcon: String?,
        replacesId: UInt,
        channel: LocalNotificationChannel?
    ): COpaquePointer? {
        val strType = LinuxNotificationsDbusBridge.variantTypeNew("s") ?: return null
        val dictEntryType = LinuxNotificationsDbusBridge.variantTypeNew("{sv}") ?: run {
            LinuxNotificationsDbusBridge.variantTypeFree(strType)
            return null
        }
        try {
            val actionVariants = ArrayList<COpaquePointer>(notification.actions.size * 2)
            for (action in notification.actions) {
                LinuxNotificationsDbusBridge.variantNewString(action.id)?.let { actionVariants.add(it) }
                LinuxNotificationsDbusBridge.variantNewString(action.title)?.let { actionVariants.add(it) }
            }
            val actionsArray = LinuxNotificationsDbusBridge.variantNewArray(strType, actionVariants) ?: return null

            val hintsList = ArrayList<COpaquePointer>(1)
            val urgency: UByte = if (channel == null || channel.highImportance) 2u else 1u
            val urgKey = LinuxNotificationsDbusBridge.variantNewString("urgency")
            val urgByte = LinuxNotificationsDbusBridge.variantNewByte(urgency)
            val urgVal = LinuxNotificationsDbusBridge.variantNewVariant(urgByte)
            val urgEntry = LinuxNotificationsDbusBridge.variantNewDictEntry(urgKey, urgVal)
            if (urgEntry != null) hintsList.add(urgEntry)
            val hintsDict = LinuxNotificationsDbusBridge.variantNewArray(dictEntryType, hintsList) ?: return null

            val children = listOfNotNull(
                LinuxNotificationsDbusBridge.variantNewString(GenericUI.applicationName),
                LinuxNotificationsDbusBridge.variantNewUint32(replacesId),
                LinuxNotificationsDbusBridge.variantNewString(resolvedIcon ?: ""),
                LinuxNotificationsDbusBridge.variantNewString(notification.title),
                LinuxNotificationsDbusBridge.variantNewString(notification.body),
                actionsArray,
                hintsDict,
                LinuxNotificationsDbusBridge.variantNewInt32(-1)
            )
            if (children.size != 8) return null
            return LinuxNotificationsDbusBridge.variantNewTuple(children)
        } finally {
            LinuxNotificationsDbusBridge.variantTypeFree(strType)
            LinuxNotificationsDbusBridge.variantTypeFree(dictEntryType)
        }
    }

    private data class CleanupTuple(
        val bus: COpaquePointer?,
        val sub1: UInt,
        val sub2: UInt,
        val ref: StableRef<LinuxNotificationsProvider>?
    )

    private companion object {
        const val NOTIFICATIONS_BUS_NAME = "org.freedesktop.Notifications"
        const val NOTIFICATIONS_OBJECT_PATH = "/org/freedesktop/Notifications"
        const val NOTIFICATIONS_INTERFACE = "org.freedesktop.Notifications"
    }
}
