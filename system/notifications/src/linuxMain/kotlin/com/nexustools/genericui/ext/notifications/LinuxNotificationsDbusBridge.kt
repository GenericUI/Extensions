@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.notifications

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ULongVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.cstr
import kotlinx.cinterop.interpretCPointer
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import platform.posix.RTLD_GLOBAL
import platform.posix.RTLD_NOW
import platform.posix.dlopen
import platform.posix.dlsym

/**
 * Self-contained dynamic loader for `libglib-2.0`, `libgobject-2.0`, and `libgio-2.0` symbols
 * required to invoke `org.freedesktop.Notifications` over D-Bus without touching `:desktop` internals.
 */
internal object LinuxNotificationsDbusBridge {
    private const val G_BUS_TYPE_SESSION = 2
    private const val G_DBUS_CALL_FLAGS_NONE = 0

    private val lock = NotificationsLock()
    private var loaded = false
    private var available = false

    private var fnErrorFree: CPointer<CFunction<(COpaquePointer?) -> Unit>>? = null
    private var fnObjectUnref: CPointer<CFunction<(COpaquePointer?) -> Unit>>? = null
    private var fnBusGetSync: CPointer<CFunction<(Int, COpaquePointer?, CPointer<COpaquePointerVar>?) -> COpaquePointer?>>? = null
    private var fnDbusCallSync: CPointer<CFunction<(COpaquePointer?, CPointer<ByteVar>?, CPointer<ByteVar>?, CPointer<ByteVar>?, CPointer<ByteVar>?, COpaquePointer?, COpaquePointer?, Int, Int, COpaquePointer?, CPointer<COpaquePointerVar>?) -> COpaquePointer?>>? = null
    private var fnDbusSignalSubscribe: CPointer<CFunction<(COpaquePointer?, CPointer<ByteVar>?, CPointer<ByteVar>?, CPointer<ByteVar>?, CPointer<ByteVar>?, CPointer<ByteVar>?, UInt, COpaquePointer?, COpaquePointer?, COpaquePointer?) -> UInt>>? = null
    private var fnDbusSignalUnsubscribe: CPointer<CFunction<(COpaquePointer?, UInt) -> Unit>>? = null

    private var fnVariantTypeNew: CPointer<CFunction<(CPointer<ByteVar>?) -> COpaquePointer?>>? = null
    private var fnVariantTypeFree: CPointer<CFunction<(COpaquePointer?) -> Unit>>? = null
    private var fnVariantNewString: CPointer<CFunction<(CPointer<ByteVar>?) -> COpaquePointer?>>? = null
    private var fnVariantNewByte: CPointer<CFunction<(UByte) -> COpaquePointer?>>? = null
    private var fnVariantNewUint32: CPointer<CFunction<(UInt) -> COpaquePointer?>>? = null
    private var fnVariantNewInt32: CPointer<CFunction<(Int) -> COpaquePointer?>>? = null
    private var fnVariantNewVariant: CPointer<CFunction<(COpaquePointer?) -> COpaquePointer?>>? = null
    private var fnVariantNewArray: CPointer<CFunction<(COpaquePointer?, CPointer<COpaquePointerVar>?, ULong) -> COpaquePointer?>>? = null
    private var fnVariantNewTuple: CPointer<CFunction<(CPointer<COpaquePointerVar>?, ULong) -> COpaquePointer?>>? = null
    private var fnVariantNewDictEntry: CPointer<CFunction<(COpaquePointer?, COpaquePointer?) -> COpaquePointer?>>? = null
    private var fnVariantGetChildValue: CPointer<CFunction<(COpaquePointer?, ULong) -> COpaquePointer?>>? = null
    private var fnVariantGetUint32: CPointer<CFunction<(COpaquePointer?) -> UInt>>? = null
    private var fnVariantGetString: CPointer<CFunction<(COpaquePointer?, CPointer<ULongVar>?) -> CPointer<ByteVar>?>>? = null
    private var fnVariantUnref: CPointer<CFunction<(COpaquePointer?) -> Unit>>? = null

    fun ensureLoaded(): Boolean = lock.withLock {
        if (loaded) return available
        loaded = true

        val glib = openFirst("libglib-2.0.so.0", "libglib-2.0.so")
        val gobject = openFirst("libgobject-2.0.so.0", "libgobject-2.0.so")
        val gio = openFirst("libgio-2.0.so.0", "libgio-2.0.so")

        if (glib != null) {
            fnErrorFree = sym(glib, "g_error_free")?.reinterpret()
            fnVariantTypeNew = sym(glib, "g_variant_type_new")?.reinterpret()
            fnVariantTypeFree = sym(glib, "g_variant_type_free")?.reinterpret()
            fnVariantNewString = sym(glib, "g_variant_new_string")?.reinterpret()
            fnVariantNewByte = sym(glib, "g_variant_new_byte")?.reinterpret()
            fnVariantNewUint32 = sym(glib, "g_variant_new_uint32")?.reinterpret()
            fnVariantNewInt32 = sym(glib, "g_variant_new_int32")?.reinterpret()
            fnVariantNewVariant = sym(glib, "g_variant_new_variant")?.reinterpret()
            fnVariantNewArray = sym(glib, "g_variant_new_array")?.reinterpret()
            fnVariantNewTuple = sym(glib, "g_variant_new_tuple")?.reinterpret()
            fnVariantNewDictEntry = sym(glib, "g_variant_new_dict_entry")?.reinterpret()
            fnVariantGetChildValue = sym(glib, "g_variant_get_child_value")?.reinterpret()
            fnVariantGetUint32 = sym(glib, "g_variant_get_uint32")?.reinterpret()
            fnVariantGetString = sym(glib, "g_variant_get_string")?.reinterpret()
            fnVariantUnref = sym(glib, "g_variant_unref")?.reinterpret()
        }
        if (gobject != null) {
            fnObjectUnref = sym(gobject, "g_object_unref")?.reinterpret()
        }
        if (gio != null) {
            fnBusGetSync = sym(gio, "g_bus_get_sync")?.reinterpret()
            fnDbusCallSync = sym(gio, "g_dbus_connection_call_sync")?.reinterpret()
            fnDbusSignalSubscribe = sym(gio, "g_dbus_connection_signal_subscribe")?.reinterpret()
            fnDbusSignalUnsubscribe = sym(gio, "g_dbus_connection_signal_unsubscribe")?.reinterpret()
        }

        available = fnBusGetSync != null &&
            fnDbusCallSync != null &&
            fnDbusSignalSubscribe != null &&
            fnVariantNewTuple != null &&
            fnVariantUnref != null &&
            fnObjectUnref != null
        available
    }

    fun busGetSessionSync(): COpaquePointer? = memScoped {
        if (!ensureLoaded()) return@memScoped null
        val err = alloc<COpaquePointerVar>()
        err.value = null
        val bus = fnBusGetSync?.invoke(G_BUS_TYPE_SESSION, null, err.ptr)
        freeErrorIfPresent(err.ptr)
        bus
    }

    fun dbusCallSync(
        connection: COpaquePointer,
        busName: String,
        objectPath: String,
        interfaceName: String,
        methodName: String,
        parameters: COpaquePointer?,
        timeoutMs: Int = 5000
    ): COpaquePointer? = memScoped {
        val err = alloc<COpaquePointerVar>()
        err.value = null
        val res = fnDbusCallSync?.invoke(
            connection,
            busName.cstr.ptr,
            objectPath.cstr.ptr,
            interfaceName.cstr.ptr,
            methodName.cstr.ptr,
            parameters,
            null,
            G_DBUS_CALL_FLAGS_NONE,
            timeoutMs,
            null,
            err.ptr
        )
        freeErrorIfPresent(err.ptr)
        res
    }

    fun dbusSignalSubscribe(
        connection: COpaquePointer,
        interfaceName: String,
        member: String,
        objectPath: String,
        callback: COpaquePointer,
        userData: COpaquePointer?
    ): UInt = memScoped {
        fnDbusSignalSubscribe?.invoke(
            connection,
            null,
            interfaceName.cstr.ptr,
            member.cstr.ptr,
            objectPath.cstr.ptr,
            null,
            0u,
            callback,
            userData,
            null
        ) ?: 0u
    }

    fun dbusSignalUnsubscribe(connection: COpaquePointer?, subscriptionId: UInt) {
        if (connection != null && subscriptionId != 0u) {
            fnDbusSignalUnsubscribe?.invoke(connection, subscriptionId)
        }
    }

    fun objectUnref(obj: COpaquePointer?) {
        if (obj != null) fnObjectUnref?.invoke(obj)
    }

    fun variantTypeNew(typeString: String): COpaquePointer? = memScoped {
        fnVariantTypeNew?.invoke(typeString.cstr.ptr)
    }

    fun variantTypeFree(vtype: COpaquePointer?) {
        if (vtype != null) fnVariantTypeFree?.invoke(vtype)
    }

    fun variantNewString(value: String): COpaquePointer? = memScoped {
        fnVariantNewString?.invoke(value.cstr.ptr)
    }

    fun variantNewByte(value: UByte): COpaquePointer? = fnVariantNewByte?.invoke(value)
    fun variantNewUint32(value: UInt): COpaquePointer? = fnVariantNewUint32?.invoke(value)
    fun variantNewInt32(value: Int): COpaquePointer? = fnVariantNewInt32?.invoke(value)
    fun variantNewVariant(child: COpaquePointer?): COpaquePointer? = child?.let { fnVariantNewVariant?.invoke(it) }

    fun variantNewArray(childType: COpaquePointer?, children: List<COpaquePointer>): COpaquePointer? = memScoped {
        val fn = fnVariantNewArray ?: return@memScoped null
        if (children.isEmpty()) {
            fn.invoke(childType, null, 0.convert())
        } else {
            val arr = allocArray<COpaquePointerVar>(children.size)
            for (i in children.indices) {
                arr[i] = children[i]
            }
            fn.invoke(childType, arr, children.size.convert())
        }
    }

    fun variantNewTuple(children: List<COpaquePointer>): COpaquePointer? = memScoped {
        val fn = fnVariantNewTuple ?: return@memScoped null
        if (children.isEmpty()) {
            fn.invoke(null, 0.convert())
        } else {
            val arr = allocArray<COpaquePointerVar>(children.size)
            for (i in children.indices) {
                arr[i] = children[i]
            }
            fn.invoke(arr, children.size.convert())
        }
    }

    fun variantNewDictEntry(key: COpaquePointer?, value: COpaquePointer?): COpaquePointer? =
        if (key != null && value != null) fnVariantNewDictEntry?.invoke(key, value) else null

    fun variantGetChildValue(container: COpaquePointer?, index: Int): COpaquePointer? =
        if (container != null) fnVariantGetChildValue?.invoke(container, index.convert()) else null

    fun variantGetUint32(variant: COpaquePointer?): UInt =
        if (variant != null) fnVariantGetUint32?.invoke(variant) ?: 0u else 0u

    fun variantGetString(variant: COpaquePointer?): String? =
        variant?.let { fnVariantGetString?.invoke(it, null)?.toKString() }

    fun variantUnref(variant: COpaquePointer?) {
        if (variant != null) fnVariantUnref?.invoke(variant)
    }

    private fun openFirst(vararg candidates: String): COpaquePointer? {
        for (name in candidates) {
            val handle = dlopen(name, RTLD_NOW or RTLD_GLOBAL)
            if (handle != null) return handle
        }
        return null
    }

    private fun sym(handle: COpaquePointer?, name: String): COpaquePointer? =
        if (handle == null) null else dlsym(handle, name)

    private fun freeErrorIfPresent(errVarPtr: CPointer<COpaquePointerVar>) {
        val errPtr = errVarPtr.pointed.value ?: return
        fnErrorFree?.invoke(errPtr)
        errVarPtr.pointed.value = null
    }
}
