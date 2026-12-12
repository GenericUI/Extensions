package com.nexustools.genericui.ext.servicenotifications

import com.nexustools.genericui.ext.notifications.NotificationInteractionKind
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerCodecRegistry
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerMessageCodec
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlin.reflect.KClass

internal data class ServiceNotificationsPollNowRequest(
    val reason: String = "manual"
)

internal data class ServiceNotificationsPauseRequest(
    val reason: String? = null
)

internal data class ServiceNotificationsResumeRequest(
    val pollImmediately: Boolean = false
)

internal data class ServiceNotificationsDismissRequest(
    val notificationId: String
)

internal data class ServiceNotificationsDismissAllRequest(
    val clearSeenIds: Boolean = false
)

internal data class ServiceNotificationsStatusRequest(
    val includeDetails: Boolean = true
)

internal data class ServiceNotificationsInteractionMessage(
    val kind: NotificationInteractionKind,
    val notificationId: String,
    val actionId: String? = null,
    val payload: Map<String, String> = emptyMap()
)

internal object ServiceNotificationsIpcIds {
    const val POLL_NOW: String = "servicenotifications.pollNow"
    const val PAUSE: String = "servicenotifications.pause"
    const val RESUME: String = "servicenotifications.resume"
    const val DISMISS: String = "servicenotifications.dismiss"
    const val DISMISS_ALL: String = "servicenotifications.dismissAll"
    const val STATUS: String = "servicenotifications.status"
    const val STATUS_REPLY: String = "servicenotifications.statusReply"
    const val INTERACTION: String = "servicenotifications.interaction"
}

internal object ServiceNotificationsCodecRegistrar {
    private val lock = KNodePlatformLock()
    private var registered: Boolean = false

    private object PollNowCodec : ServiceWorkerMessageCodec<ServiceNotificationsPollNowRequest> {
        override val typeId: String = ServiceNotificationsIpcIds.POLL_NOW
        override val messageClass: KClass<ServiceNotificationsPollNowRequest> =
            ServiceNotificationsPollNowRequest::class

        override fun encode(value: ServiceNotificationsPollNowRequest): BinaryValue =
            BinaryValue.ofObject(mapOf("reason" to BinaryValue.ofString(value.reason)))

        override fun decode(value: BinaryValue): ServiceNotificationsPollNowRequest =
            ServiceNotificationsPollNowRequest(reason = value["reason"]?.asString("manual") ?: "manual")
    }

    private object PauseCodec : ServiceWorkerMessageCodec<ServiceNotificationsPauseRequest> {
        override val typeId: String = ServiceNotificationsIpcIds.PAUSE
        override val messageClass: KClass<ServiceNotificationsPauseRequest> =
            ServiceNotificationsPauseRequest::class

        override fun encode(value: ServiceNotificationsPauseRequest): BinaryValue = BinaryValue.ofObject(
            mapOf("reason" to (value.reason?.let { BinaryValue.ofString(it) } ?: BinaryValue.Null))
        )

        override fun decode(value: BinaryValue): ServiceNotificationsPauseRequest {
            val raw = value["reason"]
            val reason = if (raw == null || raw.isNull) null else raw.asString()
            return ServiceNotificationsPauseRequest(reason = reason)
        }
    }

    private object ResumeCodec : ServiceWorkerMessageCodec<ServiceNotificationsResumeRequest> {
        override val typeId: String = ServiceNotificationsIpcIds.RESUME
        override val messageClass: KClass<ServiceNotificationsResumeRequest> =
            ServiceNotificationsResumeRequest::class

        override fun encode(value: ServiceNotificationsResumeRequest): BinaryValue =
            BinaryValue.ofObject(mapOf("pollImmediately" to BinaryValue.ofBoolean(value.pollImmediately)))

        override fun decode(value: BinaryValue): ServiceNotificationsResumeRequest =
            ServiceNotificationsResumeRequest(
                pollImmediately = value["pollImmediately"]?.asBoolean(false) ?: false
            )
    }

    private object DismissCodec : ServiceWorkerMessageCodec<ServiceNotificationsDismissRequest> {
        override val typeId: String = ServiceNotificationsIpcIds.DISMISS
        override val messageClass: KClass<ServiceNotificationsDismissRequest> =
            ServiceNotificationsDismissRequest::class

        override fun encode(value: ServiceNotificationsDismissRequest): BinaryValue =
            BinaryValue.ofObject(mapOf("notificationId" to BinaryValue.ofString(value.notificationId)))

        override fun decode(value: BinaryValue): ServiceNotificationsDismissRequest =
            ServiceNotificationsDismissRequest(
                notificationId = value["notificationId"]?.asString("") ?: ""
            )
    }

    private object DismissAllCodec : ServiceWorkerMessageCodec<ServiceNotificationsDismissAllRequest> {
        override val typeId: String = ServiceNotificationsIpcIds.DISMISS_ALL
        override val messageClass: KClass<ServiceNotificationsDismissAllRequest> =
            ServiceNotificationsDismissAllRequest::class

        override fun encode(value: ServiceNotificationsDismissAllRequest): BinaryValue =
            BinaryValue.ofObject(mapOf("clearSeenIds" to BinaryValue.ofBoolean(value.clearSeenIds)))

        override fun decode(value: BinaryValue): ServiceNotificationsDismissAllRequest =
            ServiceNotificationsDismissAllRequest(
                clearSeenIds = value["clearSeenIds"]?.asBoolean(false) ?: false
            )
    }

    private object StatusRequestCodec : ServiceWorkerMessageCodec<ServiceNotificationsStatusRequest> {
        override val typeId: String = ServiceNotificationsIpcIds.STATUS
        override val messageClass: KClass<ServiceNotificationsStatusRequest> =
            ServiceNotificationsStatusRequest::class

        override fun encode(value: ServiceNotificationsStatusRequest): BinaryValue =
            BinaryValue.ofObject(mapOf("includeDetails" to BinaryValue.ofBoolean(value.includeDetails)))

        override fun decode(value: BinaryValue): ServiceNotificationsStatusRequest =
            ServiceNotificationsStatusRequest(
                includeDetails = value["includeDetails"]?.asBoolean(true) ?: true
            )
    }

    private object StatusCodec : ServiceWorkerMessageCodec<ServiceNotificationStatus> {
        override val typeId: String = ServiceNotificationsIpcIds.STATUS_REPLY
        override val messageClass: KClass<ServiceNotificationStatus> = ServiceNotificationStatus::class

        override fun encode(value: ServiceNotificationStatus): BinaryValue = BinaryValue.ofObject(
            mapOf(
                "isSupported" to BinaryValue.ofBoolean(value.isSupported),
                "isRunning" to BinaryValue.ofBoolean(value.isRunning),
                "isPaused" to BinaryValue.ofBoolean(value.isPaused),
                "lastCursor" to (value.lastCursor?.let { BinaryValue.ofString(it) } ?: BinaryValue.Null),
                "pollSequence" to BinaryValue.ofLong(value.pollSequence),
                "lastSuccessfulPollEpochMs" to (value.lastSuccessfulPollEpochMs?.let { BinaryValue.ofLong(it) } ?: BinaryValue.Null),
                "consecutiveFailures" to BinaryValue.ofInt(value.consecutiveFailures),
                "lastError" to (value.lastError?.let { BinaryValue.ofString(it) } ?: BinaryValue.Null),
                "seenIdCount" to BinaryValue.ofInt(value.seenIdCount),
                "activeNotificationCount" to BinaryValue.ofInt(value.activeNotificationCount)
            )
        )

        override fun decode(value: BinaryValue): ServiceNotificationStatus {
            val cursorEl = value["lastCursor"]
            val epochEl = value["lastSuccessfulPollEpochMs"]
            val errEl = value["lastError"]
            return ServiceNotificationStatus(
                isSupported = value["isSupported"]?.asBoolean(false) ?: false,
                isRunning = value["isRunning"]?.asBoolean(false) ?: false,
                isPaused = value["isPaused"]?.asBoolean(false) ?: false,
                lastCursor = if (cursorEl == null || cursorEl.isNull) null else cursorEl.asString(),
                pollSequence = value["pollSequence"]?.asLong(0L) ?: 0L,
                lastSuccessfulPollEpochMs = if (epochEl == null || epochEl.isNull) null else epochEl.asLong(),
                consecutiveFailures = value["consecutiveFailures"]?.asInt(0) ?: 0,
                lastError = if (errEl == null || errEl.isNull) null else errEl.asString(),
                seenIdCount = value["seenIdCount"]?.asInt(0) ?: 0,
                activeNotificationCount = value["activeNotificationCount"]?.asInt(0) ?: 0
            )
        }
    }

    private object InteractionCodec : ServiceWorkerMessageCodec<ServiceNotificationsInteractionMessage> {
        override val typeId: String = ServiceNotificationsIpcIds.INTERACTION
        override val messageClass: KClass<ServiceNotificationsInteractionMessage> =
            ServiceNotificationsInteractionMessage::class

        override fun encode(value: ServiceNotificationsInteractionMessage): BinaryValue = BinaryValue.ofObject(
            mapOf(
                "kind" to BinaryValue.ofString(value.kind.name),
                "notificationId" to BinaryValue.ofString(value.notificationId),
                "actionId" to (value.actionId?.let { BinaryValue.ofString(it) } ?: BinaryValue.Null),
                "payload" to BinaryValue.ofMap(value.payload.mapValues { (_, v) -> BinaryValue.ofString(v) })
            )
        )

        override fun decode(value: BinaryValue): ServiceNotificationsInteractionMessage {
            val kindName = value["kind"]?.asString(NotificationInteractionKind.CLICKED.name)
                ?: NotificationInteractionKind.CLICKED.name
            val kind = NotificationInteractionKind.entries.firstOrNull { it.name == kindName }
                ?: NotificationInteractionKind.CLICKED
            val actionEl = value["actionId"]
            val payloadMap = value["payload"]?.mapEntries?.mapValues { (_, v) -> v.asString("") ?: "" }
                ?: emptyMap()
            return ServiceNotificationsInteractionMessage(
                kind = kind,
                notificationId = value["notificationId"]?.asString("") ?: "",
                actionId = if (actionEl == null || actionEl.isNull) null else actionEl.asString(),
                payload = payloadMap
            )
        }
    }

    fun ensureRegistered() {
        lock.withLock {
            if (registered &&
                ServiceWorkerCodecRegistry.isTypeRegistered(ServiceNotificationsPollNowRequest::class) &&
                ServiceWorkerCodecRegistry.isTypeRegistered(ServiceNotificationStatus::class)
            ) {
                return@withLock
            }
            registered = true
            ServiceWorkerCodecRegistry.register(PollNowCodec)
            ServiceWorkerCodecRegistry.register(PauseCodec)
            ServiceWorkerCodecRegistry.register(ResumeCodec)
            ServiceWorkerCodecRegistry.register(DismissCodec)
            ServiceWorkerCodecRegistry.register(DismissAllCodec)
            ServiceWorkerCodecRegistry.register(StatusRequestCodec)
            ServiceWorkerCodecRegistry.register(StatusCodec)
            ServiceWorkerCodecRegistry.register(InteractionCodec)
        }
    }

    fun unregisterAll() {
        lock.withLock {
            registered = false
            ServiceWorkerCodecRegistry.unregister(ServiceNotificationsIpcIds.POLL_NOW)
            ServiceWorkerCodecRegistry.unregister(ServiceNotificationsIpcIds.PAUSE)
            ServiceWorkerCodecRegistry.unregister(ServiceNotificationsIpcIds.RESUME)
            ServiceWorkerCodecRegistry.unregister(ServiceNotificationsIpcIds.DISMISS)
            ServiceWorkerCodecRegistry.unregister(ServiceNotificationsIpcIds.DISMISS_ALL)
            ServiceWorkerCodecRegistry.unregister(ServiceNotificationsIpcIds.STATUS)
            ServiceWorkerCodecRegistry.unregister(ServiceNotificationsIpcIds.STATUS_REPLY)
            ServiceWorkerCodecRegistry.unregister(ServiceNotificationsIpcIds.INTERACTION)
        }
    }
}
