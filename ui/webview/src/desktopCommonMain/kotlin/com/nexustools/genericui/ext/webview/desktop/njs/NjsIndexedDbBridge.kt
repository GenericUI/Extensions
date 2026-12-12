package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.njs.runtime.AbstractArray
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.ArrayBuffer
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.Date
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.JSBoolean
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.JSNumber
import com.nexustools.njs.runtime.JSString
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.NumberObject
import com.nexustools.njs.runtime.Or
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Uint8Array
import com.nexustools.njs.runtime.Uint8ClampedArray
import com.nexustools.njs.runtime.Undefined

/**
 * Standards-compliant W3C IndexedDB 2.0/3.0 runtime bridge for NJS WebViews:
 * - `window.indexedDB` / `IDBFactory` (`open`, `deleteDatabase`, `databases`, `cmp`)
 * - `IDBRequest`, `IDBOpenDBRequest`, `IDBVersionChangeEvent`, `DOMStringList`
 * - `IDBDatabase`, `IDBTransaction`, `IDBObjectStore`, `IDBIndex`, `IDBKeyRange`,
 *   `IDBCursor`, `IDBCursorWithValue`
 * - Per-origin isolated storage, W3C key collation order, single/dotted/compound array
 *   keyPaths, `autoIncrement`, `unique` & `multiEntry` indexes, and cursor iteration.
 */
class NjsIndexedDbBridge(
    private val jsGlobal: Global,
    private val engine: WebAlienDocumentEngine,
    private val scheduler: NjsEventScheduler,
    private val events: NjsDomEventSystem,
    private val windowObj: GenericObject
) {
    private sealed class KeyPathSpec {
        object None : KeyPathSpec()
        data class Single(val path: String) : KeyPathSpec()
        data class Compound(val paths: List<String>) : KeyPathSpec()
    }

    private sealed class KeyVal {
        abstract val rank: Int
        data class Num(val value: Double) : KeyVal() {
            override val rank: Int = 1
        }
        data class DateVal(val timestamp: Double) : KeyVal() {
            override val rank: Int = 2
        }
        data class Str(val value: String) : KeyVal() {
            override val rank: Int = 3
        }
        class Bin(val bytes: ByteArray) : KeyVal() {
            override val rank: Int = 4
        }
        data class Arr(val items: List<KeyVal>) : KeyVal() {
            override val rank: Int = 5
        }
    }

    private data class KeyRangeSpec(
        val lower: KeyVal?,
        val upper: KeyVal?,
        val lowerOpen: Boolean,
        val upperOpen: Boolean
    )

    private data class StoredRecord(
        val key: KeyVal,
        val value: BaseObject
    )

    private data class IndexEntry(
        val indexKey: KeyVal,
        val primaryKey: KeyVal,
        val record: StoredRecord
    )

    private class IndexState(
        val name: String,
        val keyPath: KeyPathSpec,
        val multiEntry: Boolean,
        val unique: Boolean
    )

    private class StoreState(
        val name: String,
        val keyPath: KeyPathSpec,
        val autoIncrement: Boolean
    ) {
        var autoIncrementSeq: Long = 0L
        val records = ArrayList<StoredRecord>()
        val indexes = LinkedHashMap<String, IndexState>()
    }

    private class DbState(
        val name: String,
        var version: Long
    ) {
        val stores = LinkedHashMap<String, StoreState>()
        val activeConnections = ArrayList<GenericObject>()
    }

    private class TransactionController(
        val dbState: DbState,
        val dbObj: GenericObject,
        val scopeStoreNames: List<String>,
        val mode: String,
        val txObj: GenericObject
    ) {
        var active: Boolean = true
        var finished: Boolean = false
        var aborted: Boolean = false
        var errorObj: BaseObject = Null
        var pendingRequests: Int = 0
        var autoCommitScheduled: Boolean = false
        var onCompleteInternal: (() -> Unit)? = null
        val storeWrappers = LinkedHashMap<String, GenericObject>()
    }

    private val databasesByOrigin = LinkedHashMap<String, LinkedHashMap<String, DbState>>()
    private val loadedOriginsFromPersistence = HashSet<String>()
    var originStoragePersistence: NjsOriginStoragePersistence? = null

    private lateinit var idbFactoryCtor: AbstractFunction
    private lateinit var idbRequestCtor: AbstractFunction
    private lateinit var idbOpenDbRequestCtor: AbstractFunction
    private lateinit var idbDatabaseCtor: AbstractFunction
    private lateinit var idbTransactionCtor: AbstractFunction
    private lateinit var idbObjectStoreCtor: AbstractFunction
    private lateinit var idbIndexCtor: AbstractFunction
    private lateinit var idbKeyRangeCtor: AbstractFunction
    private lateinit var idbCursorCtor: AbstractFunction
    private lateinit var idbCursorWithValueCtor: AbstractFunction
    private lateinit var idbVersionChangeEventCtor: AbstractFunction
    private lateinit var domStringListCtor: AbstractFunction
    private lateinit var idbFactoryInstance: GenericObject

    private val keyRangeByObject = ArrayList<Pair<BaseObject, KeyRangeSpec>>()

    private fun findKeyRange(obj: BaseObject?): KeyRangeSpec? {
        if (obj == null) return null
        for (i in keyRangeByObject.lastIndex downTo 0) {
            if (keyRangeByObject[i].first === obj) return keyRangeByObject[i].second
        }
        return null
    }

    fun install() {
        val eventCtor = jsGlobal.get("Event", Scopable.OR_NULL) as? BaseFunction
        val eventTargetCtor = jsGlobal.get("EventTarget", Scopable.OR_NULL) as? BaseFunction

        domStringListCtor = makeNonConstructableCtor("DOMStringList")
        (domStringListCtor.prototype() as? GenericObject)?.let { p ->
            p.setHidden("contains", fn("contains") { _, _ -> jsGlobal.wrap(false) })
            p.setHidden("item", fn("item") { _, _ -> Null })
            p.defineProperty("length", fn("get_length") { _, _ -> jsGlobal.wrap(0.0) }, jsGlobal.NOOP)
        }

        idbVersionChangeEventCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventCtor != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventCtor.prototype())
                }
            }
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val type = params.getOrNull(0)?.toString().orEmpty()
                val initDict = params.getOrNull(1)
                val evt = events.createSimpleEvent(
                    type = type,
                    bubbles = initDict?.get("bubbles", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false,
                    cancelable = initDict?.get("cancelable", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false,
                    composed = false
                )
                evt.setPrototypeOf(prototype())
                evt.setHidden("constructor", this)
                val oldV = initDict?.get("oldVersion", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toDouble() ?: 0.0
                val newV = initDict?.get("newVersion", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null } ?: Null
                evt.set("oldVersion", jsGlobal.wrap(oldV))
                evt.set("newVersion", newV)
                evt.set("dataLoss", initDict?.get("dataLoss", Scopable.OR_NULL)?.takeIf { it !== Undefined } ?: jsGlobal.wrap("none"))
                evt.set("dataLossMessage", initDict?.get("dataLossMessage", Scopable.OR_NULL)?.takeIf { it !== Undefined } ?: jsGlobal.wrap(""))
                return evt
            }
            override fun name(): String = "IDBVersionChangeEvent"
        }

        idbRequestCtor = makeNonConstructableCtor("IDBRequest", eventTargetCtor?.prototype())
        (idbRequestCtor.prototype() as? GenericObject)?.let { p ->
            for (k in listOf("result", "error", "source", "transaction", "readyState", "onsuccess", "onerror")) {
                p.setHidden(k, Undefined)
            }
        }

        idbOpenDbRequestCtor = makeNonConstructableCtor("IDBOpenDBRequest", idbRequestCtor.prototype())
        (idbOpenDbRequestCtor.prototype() as? GenericObject)?.let { p ->
            for (k in listOf("onblocked", "onupgradeneeded")) {
                p.setHidden(k, Undefined)
            }
        }

        idbDatabaseCtor = makeNonConstructableCtor("IDBDatabase", eventTargetCtor?.prototype())
        (idbDatabaseCtor.prototype() as? GenericObject)?.let { p ->
            for (k in listOf("name", "version", "objectStoreNames", "onabort", "onclose", "onerror", "onversionchange")) {
                p.setHidden(k, Undefined)
            }
            for (m in listOf("transaction", "close", "createObjectStore", "deleteObjectStore")) {
                p.setHidden(m, fn(m) { _, _ -> Undefined })
            }
        }

        idbTransactionCtor = makeNonConstructableCtor("IDBTransaction", eventTargetCtor?.prototype())
        (idbTransactionCtor.prototype() as? GenericObject)?.let { p ->
            for (k in listOf("db", "mode", "objectStoreNames", "error", "durability", "onabort", "oncomplete", "onerror")) {
                p.setHidden(k, Undefined)
            }
            for (m in listOf("objectStore", "abort", "commit")) {
                p.setHidden(m, fn(m) { _, _ -> Undefined })
            }
        }

        idbObjectStoreCtor = makeNonConstructableCtor("IDBObjectStore")
        (idbObjectStoreCtor.prototype() as? GenericObject)?.let { p ->
            for (k in listOf("name", "keyPath", "indexNames", "transaction", "autoIncrement")) {
                p.setHidden(k, Undefined)
            }
            for (m in listOf(
                "put", "add", "delete", "clear", "get", "getKey", "getAll", "getAllKeys",
                "count", "openCursor", "openKeyCursor", "index", "createIndex", "deleteIndex"
            )) {
                p.setHidden(m, fn(m) { _, _ -> Undefined })
            }
        }

        idbIndexCtor = makeNonConstructableCtor("IDBIndex")
        (idbIndexCtor.prototype() as? GenericObject)?.let { p ->
            for (k in listOf("name", "objectStore", "keyPath", "multiEntry", "unique")) {
                p.setHidden(k, Undefined)
            }
            for (m in listOf("get", "getKey", "getAll", "getAllKeys", "count", "openCursor", "openKeyCursor")) {
                p.setHidden(m, fn(m) { _, _ -> Undefined })
            }
        }

        idbKeyRangeCtor = makeNonConstructableCtor("IDBKeyRange")
        (idbKeyRangeCtor.prototype() as? GenericObject)?.let { p ->
            for (k in listOf("lower", "upper", "lowerOpen", "upperOpen")) {
                p.setHidden(k, Undefined)
            }
            p.setHidden("includes", fn("includes") { _this, args ->
                val spec = findKeyRange(_this)
                    ?: throw JSError.Thrown(domException("TypeError", "Invalid IDBKeyRange receiver"))
                val key = parseKeyOrThrow(args.getOrNull(0))
                jsGlobal.wrap(keyInRange(key, spec))
            })
        }
        idbKeyRangeCtor.setHidden("only", fn("only") { _, args ->
            val k = parseKeyOrThrow(args.getOrNull(0))
            createKeyRangeObj(KeyRangeSpec(k, k, lowerOpen = false, upperOpen = false))
        })
        idbKeyRangeCtor.setHidden("lowerBound", fn("lowerBound") { _, args ->
            val lower = parseKeyOrThrow(args.getOrNull(0))
            val open = args.getOrNull(1)?.takeIf { it !== Undefined }?.toBool() ?: false
            createKeyRangeObj(KeyRangeSpec(lower, null, lowerOpen = open, upperOpen = false))
        })
        idbKeyRangeCtor.setHidden("upperBound", fn("upperBound") { _, args ->
            val upper = parseKeyOrThrow(args.getOrNull(0))
            val open = args.getOrNull(1)?.takeIf { it !== Undefined }?.toBool() ?: false
            createKeyRangeObj(KeyRangeSpec(null, upper, lowerOpen = false, upperOpen = open))
        })
        idbKeyRangeCtor.setHidden("bound", fn("bound") { _, args ->
            val lower = parseKeyOrThrow(args.getOrNull(0))
            val upper = parseKeyOrThrow(args.getOrNull(1))
            val cmp = compareKeys(lower, upper)
            if (cmp > 0) {
                throw JSError.Thrown(domException("DataError", "The lower key is greater than the upper key."))
            }
            val lowerOpen = args.getOrNull(2)?.takeIf { it !== Undefined }?.toBool() ?: false
            val upperOpen = args.getOrNull(3)?.takeIf { it !== Undefined }?.toBool() ?: false
            if (cmp == 0 && (lowerOpen || upperOpen)) {
                throw JSError.Thrown(domException("DataError", "Equal bounds cannot have open flags."))
            }
            createKeyRangeObj(KeyRangeSpec(lower, upper, lowerOpen, upperOpen))
        })

        idbCursorCtor = makeNonConstructableCtor("IDBCursor")
        (idbCursorCtor.prototype() as? GenericObject)?.let { p ->
            for (k in listOf("source", "direction", "key", "primaryKey", "request")) {
                p.setHidden(k, Undefined)
            }
            for (m in listOf("advance", "continue", "continuePrimaryKey", "update", "delete")) {
                p.setHidden(m, fn(m) { _, _ -> Undefined })
            }
        }

        idbCursorWithValueCtor = makeNonConstructableCtor("IDBCursorWithValue", idbCursorCtor.prototype())
        (idbCursorWithValueCtor.prototype() as? GenericObject)?.let { p ->
            p.setHidden("value", Undefined)
        }

        idbFactoryCtor = makeNonConstructableCtor("IDBFactory")
        (idbFactoryCtor.prototype() as? GenericObject)?.let { p ->
            for (m in listOf("open", "deleteDatabase", "databases", "cmp")) {
                p.setHidden(m, fn(m) { _, _ -> Undefined })
            }
        }

        idbFactoryInstance = createIdbFactoryObject()

        val exports = listOf(
            "DOMStringList" to domStringListCtor,
            "IDBVersionChangeEvent" to idbVersionChangeEventCtor,
            "IDBRequest" to idbRequestCtor,
            "IDBOpenDBRequest" to idbOpenDbRequestCtor,
            "IDBDatabase" to idbDatabaseCtor,
            "IDBTransaction" to idbTransactionCtor,
            "IDBObjectStore" to idbObjectStoreCtor,
            "IDBIndex" to idbIndexCtor,
            "IDBKeyRange" to idbKeyRangeCtor,
            "IDBCursor" to idbCursorCtor,
            "IDBCursorWithValue" to idbCursorWithValueCtor,
            "IDBFactory" to idbFactoryCtor
        )
        for ((name, ctor) in exports) {
            windowObj.setHidden(name, ctor)
            jsGlobal.setHidden(name, ctor)
        }
        windowObj.setHidden("indexedDB", idbFactoryInstance)
        jsGlobal.setHidden("indexedDB", idbFactoryInstance)
    }

    private fun makeNonConstructableCtor(name: String, parentProto: BaseObject? = null): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            init {
                if (parentProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(parentProto)
                }
            }
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.Thrown(domException("TypeError", "Illegal constructor"))
            override fun construct(vararg params: BaseObject): BaseObject =
                throw JSError.Thrown(domException("TypeError", "Illegal constructor"))
            override fun name(): String = name
        }

    private fun currentOriginKey(): String {
        val url = engine.document.url.trim()
        val scheme = url.substringBefore("://", "").lowercase()
        if (scheme == "http" || scheme == "https") {
            val rest = url.substringAfter("://")
            val authority = rest.substringBefore('/')
            return "$scheme://$authority"
        }
        return if (url.startsWith("file://", ignoreCase = true)) "file://" else "null"
    }

    private fun originDatabases(): LinkedHashMap<String, DbState> {
        val origin = currentOriginKey()
        val map = databasesByOrigin.getOrPut(origin) { LinkedHashMap() }
        val persistence = originStoragePersistence
        if (persistence != null && engine.capabilities.isEnabled(WebViewCapabilities.FEATURE_STORAGE, true) && origin != "null" && loadedOriginsFromPersistence.add(origin)) {
            for (persistedDb in persistence.loadAllIndexedDbDatabases(origin)) {
                if (!map.containsKey(persistedDb.name)) {
                    map[persistedDb.name] = fromPersistedDatabase(persistence, persistedDb)
                }
            }
        }
        return map
    }

    private fun persistDbIfSupported(origin: String, dbState: DbState) {
        val persistence = originStoragePersistence ?: return
        if (!engine.capabilities.isEnabled(WebViewCapabilities.FEATURE_STORAGE, true) || origin == "null") return
        persistence.saveIndexedDbDatabase(origin, toPersistedDatabase(persistence, dbState))
    }

    private fun toPersistedKeyPath(spec: KeyPathSpec): NjsOriginStoragePersistence.PersistedKeyPath = when (spec) {
        KeyPathSpec.None -> NjsOriginStoragePersistence.PersistedKeyPath(NjsOriginStoragePersistence.KeyPathKind.NONE)
        is KeyPathSpec.Single -> NjsOriginStoragePersistence.PersistedKeyPath(NjsOriginStoragePersistence.KeyPathKind.SINGLE, listOf(spec.path))
        is KeyPathSpec.Compound -> NjsOriginStoragePersistence.PersistedKeyPath(NjsOriginStoragePersistence.KeyPathKind.COMPOUND, spec.paths)
    }

    private fun fromPersistedKeyPath(spec: NjsOriginStoragePersistence.PersistedKeyPath): KeyPathSpec = when (spec.kind) {
        NjsOriginStoragePersistence.KeyPathKind.NONE -> KeyPathSpec.None
        NjsOriginStoragePersistence.KeyPathKind.SINGLE -> KeyPathSpec.Single(spec.paths.firstOrNull().orEmpty())
        NjsOriginStoragePersistence.KeyPathKind.COMPOUND -> KeyPathSpec.Compound(spec.paths)
    }

    private fun toPersistedKey(k: KeyVal): NjsOriginStoragePersistence.PersistedKey = when (k) {
        is KeyVal.Num -> NjsOriginStoragePersistence.PersistedKey.Num(k.value)
        is KeyVal.DateVal -> NjsOriginStoragePersistence.PersistedKey.DateKey(k.timestamp)
        is KeyVal.Str -> NjsOriginStoragePersistence.PersistedKey.Str(k.value)
        is KeyVal.Bin -> NjsOriginStoragePersistence.PersistedKey.Bin(k.bytes.copyOf())
        is KeyVal.Arr -> NjsOriginStoragePersistence.PersistedKey.Arr(k.items.map { toPersistedKey(it) })
    }

    private fun fromPersistedKey(k: NjsOriginStoragePersistence.PersistedKey): KeyVal = when (k) {
        is NjsOriginStoragePersistence.PersistedKey.Num -> KeyVal.Num(k.value)
        is NjsOriginStoragePersistence.PersistedKey.DateKey -> KeyVal.DateVal(k.timestamp)
        is NjsOriginStoragePersistence.PersistedKey.Str -> KeyVal.Str(k.value)
        is NjsOriginStoragePersistence.PersistedKey.Bin -> KeyVal.Bin(k.bytes.copyOf())
        is NjsOriginStoragePersistence.PersistedKey.Arr -> KeyVal.Arr(k.items.map { fromPersistedKey(it) })
    }

    private fun toPersistedDatabase(persistence: NjsOriginStoragePersistence, db: DbState): NjsOriginStoragePersistence.PersistedDatabase =
        NjsOriginStoragePersistence.PersistedDatabase(
            name = db.name,
            version = db.version,
            stores = db.stores.values.map { st ->
                NjsOriginStoragePersistence.PersistedObjectStore(
                    name = st.name,
                    keyPath = toPersistedKeyPath(st.keyPath),
                    autoIncrement = st.autoIncrement,
                    autoIncrementSeq = st.autoIncrementSeq,
                    indexes = st.indexes.values.map { ix ->
                        NjsOriginStoragePersistence.PersistedIndex(
                            name = ix.name,
                            keyPath = toPersistedKeyPath(ix.keyPath),
                            multiEntry = ix.multiEntry,
                            unique = ix.unique
                        )
                    },
                    records = st.records.map { rec ->
                        NjsOriginStoragePersistence.PersistedRecord(
                            key = toPersistedKey(rec.key),
                            value = persistence.jsValueToBinaryValue(rec.value)
                        )
                    }
                )
            }
        )

    private fun fromPersistedDatabase(persistence: NjsOriginStoragePersistence, db: NjsOriginStoragePersistence.PersistedDatabase): DbState =
        DbState(db.name, db.version).apply {
            for (st in db.stores) {
                val store = StoreState(st.name, fromPersistedKeyPath(st.keyPath), st.autoIncrement).apply {
                    autoIncrementSeq = st.autoIncrementSeq
                    for (ix in st.indexes) {
                        indexes[ix.name] = IndexState(ix.name, fromPersistedKeyPath(ix.keyPath), ix.multiEntry, ix.unique)
                    }
                    for (rec in st.records) {
                        records.add(StoredRecord(fromPersistedKey(rec.key), persistence.binaryValueToJsValue(jsGlobal, rec.value)))
                    }
                }
                stores[store.name] = store
            }
        }

    private fun createIdbFactoryObject(): GenericObject {
        val factory = GenericObject(idbFactoryCtor, jsGlobal)

        factory.setHidden("cmp", fn("cmp") { _, args ->
            val a = parseKeyOrThrow(args.getOrNull(0))
            val b = parseKeyOrThrow(args.getOrNull(1))
            val cmp = compareKeys(a, b)
            jsGlobal.wrap(when {
                cmp < 0 -> -1.0
                cmp > 0 -> 1.0
                else -> 0.0
            })
        })

        factory.setHidden("databases", fn("databases") { _, _ ->
            val dbs = originDatabases().values.map { db ->
                GenericObject(jsGlobal).apply {
                    set("name", jsGlobal.wrap(db.name))
                    set("version", jsGlobal.wrap(db.version.toDouble()))
                } as BaseObject?
            }.toTypedArray()
            resolvedPromise(GenericArray(jsGlobal, jsGlobal.Array, dbs))
        })

        factory.setHidden("open", fn("open") { _, args ->
            val dbName = args.getOrNull(0)?.takeIf { it !== Undefined }?.toString()
                ?: throw JSError.Thrown(domException("TypeError", "indexedDB.open requires a database name"))
            val rawVer = args.getOrNull(1)
            val requestedVersion: Long? = if (rawVer == null || rawVer === Undefined) {
                null
            } else {
                val d = rawVer.toDouble()
                if (d.isNaN() || d.isInfinite() || d < 1.0) {
                    throw JSError.Thrown(domException("TypeError", "Invalid IndexedDB version: $d"))
                }
                d.toLong()
            }

            val reqState = RequestBox(idbOpenDbRequestCtor, isOpenRequest = true)
            scheduler.queueMicrotask {
                val originMap = originDatabases()
                val existing = originMap[dbName]
                val targetVersion = requestedVersion ?: existing?.version ?: 1L
                val oldVersion = existing?.version ?: 0L

                if (existing != null && requestedVersion != null && requestedVersion < existing.version) {
                    reqState.fail(
                        domException("VersionError", "Requested version ($requestedVersion) is less than existing version (${existing.version})."),
                        tx = null,
                        db = null
                    )
                    return@queueMicrotask
                }

                val dbState = existing ?: DbState(dbName, targetVersion).also { originMap[dbName] = it }
                val dbObj = createDatabaseObject(dbState)
                dbState.activeConnections.add(dbObj)

                val needsUpgrade = existing == null || (requestedVersion != null && requestedVersion > oldVersion)
                if (needsUpgrade) {
                    dbState.version = targetVersion
                    val storeNamesList = dbState.stores.keys.toList()
                    val txCtrl = TransactionController(
                        dbState = dbState,
                        dbObj = dbObj,
                        scopeStoreNames = storeNamesList,
                        mode = "versionchange",
                        txObj = GenericObject(idbTransactionCtor, jsGlobal)
                    )
                    wireTransactionObject(txCtrl)
                    reqState.transaction = txCtrl.txObj
                    reqState.result = dbObj
                    reqState.readyState = "done"

                    txCtrl.onCompleteInternal = {
                        reqState.transaction = Null
                        if (!txCtrl.aborted) {
                            events.dispatchSimpleEvent(reqState.obj, "success", bubbles = false, cancelable = false)
                        } else {
                            reqState.result = Undefined
                            reqState.error = if (txCtrl.errorObj !== Null) {
                                txCtrl.errorObj
                            } else {
                                domException("AbortError", "Upgrade transaction was aborted.")
                            }
                            events.dispatchSimpleEvent(reqState.obj, "error", bubbles = true, cancelable = true)
                        }
                    }

                    val evt = idbVersionChangeEventCtor.construct(
                        jsGlobal.wrap("upgradeneeded"),
                        GenericObject(jsGlobal).apply {
                            set("oldVersion", jsGlobal.wrap(oldVersion.toDouble()))
                            set("newVersion", jsGlobal.wrap(targetVersion.toDouble()))
                            set("bubbles", jsGlobal.wrap(false))
                            set("cancelable", jsGlobal.wrap(false))
                        }
                    ) as GenericObject
                    events.dispatchEventObject(reqState.obj, evt)
                    scheduleAutoCommit(txCtrl)
                } else {
                    reqState.succeed(dbObj, tx = null, db = null)
                }
            }
            reqState.obj
        })

        factory.setHidden("deleteDatabase", fn("deleteDatabase") { _, args ->
            val dbName = args.getOrNull(0)?.takeIf { it !== Undefined }?.toString()
                ?: throw JSError.Thrown(domException("TypeError", "deleteDatabase requires a database name"))
            val reqState = RequestBox(idbOpenDbRequestCtor, isOpenRequest = true)
            scheduler.queueMicrotask {
                val originMap = originDatabases()
                val originKey = currentOriginKey()
                val existing = originMap.remove(dbName)
                if (engine.capabilities.isEnabled(WebViewCapabilities.FEATURE_STORAGE, true) && originKey != "null") {
                    originStoragePersistence?.deleteIndexedDbDatabase(originKey, dbName)
                }
                val oldVersion = existing?.version ?: 0L
                if (existing != null) {
                    for (conn in existing.activeConnections.toList()) {
                        val vcEvt = idbVersionChangeEventCtor.construct(
                            jsGlobal.wrap("versionchange"),
                            GenericObject(jsGlobal).apply {
                                set("oldVersion", jsGlobal.wrap(oldVersion.toDouble()))
                                set("newVersion", Null)
                            }
                        ) as GenericObject
                        events.dispatchEventObject(conn, vcEvt)
                    }
                    existing.activeConnections.clear()
                }
                reqState.readyState = "done"
                reqState.result = Undefined
                val successEvt = idbVersionChangeEventCtor.construct(
                    jsGlobal.wrap("success"),
                    GenericObject(jsGlobal).apply {
                        set("oldVersion", jsGlobal.wrap(oldVersion.toDouble()))
                        set("newVersion", Null)
                    }
                ) as GenericObject
                events.dispatchEventObject(reqState.obj, successEvt)
            }
            reqState.obj
        })

        return factory
    }

    private fun createDomStringList(namesProvider: () -> List<String>): GenericObject {
        val listObj = GenericObject(domStringListCtor, jsGlobal)
        listObj.defineProperty("length", fn("get_length") { _, _ ->
            jsGlobal.wrap(namesProvider().size.toDouble())
        }, jsGlobal.NOOP)
        listObj.setHidden("contains", fn("contains") { _, args ->
            val target = args.getOrNull(0)?.toString().orEmpty()
            jsGlobal.wrap(namesProvider().contains(target))
        })
        listObj.setHidden("item", fn("item") { _, args ->
            val idx = args.getOrNull(0)?.toInt() ?: -1
            val items = namesProvider()
            if (idx in items.indices) jsGlobal.wrap(items[idx]) else Null
        })
        listObj.setArrayOverride(object : GenericObject.ArrayOverride {
            override fun get(i: Int, _this: BaseObject, or: Or<out BaseObject?>): BaseObject? {
                val items = namesProvider()
                return if (i in items.indices) jsGlobal.wrap(items[i]) else Undefined
            }
            override fun delete(i: Int, _this: BaseObject, or: Or<Boolean>): Boolean = false
            override fun set(i: Int, value: BaseObject, _this: BaseObject, or: Or<Unit>) {}
            override fun has(i: Int, _this: BaseObject): Boolean = i in namesProvider().indices
            override fun length(_this: BaseObject): Int = namesProvider().size
        })
        listObj.set(jsGlobal.Symbol.iteratorSymbol, fn("iterator") { _, _ ->
            NjsEs6Polyfills.createJsIterator(jsGlobal, namesProvider().map { jsGlobal.wrap(it) })
        })
        return listObj
    }

    private fun createDatabaseObject(dbState: DbState): GenericObject {
        val dbObj = GenericObject(idbDatabaseCtor, jsGlobal)
        var closed = false
        var activeUpgradeTx: TransactionController? = null

        events.attachEventTargetMethods(dbObj, dbObj)
        for (h in listOf("onabort", "onclose", "onerror", "onversionchange")) {
            dbObj.setHidden(h, Null)
        }
        dbObj.defineProperty("name", fn("get_name") { _, _ -> jsGlobal.wrap(dbState.name) }, jsGlobal.NOOP)
        dbObj.defineProperty("version", fn("get_version") { _, _ -> jsGlobal.wrap(dbState.version.toDouble()) }, jsGlobal.NOOP)
        dbObj.defineProperty("objectStoreNames", fn("get_objectStoreNames") { _, _ ->
            createDomStringList { dbState.stores.keys.sorted() }
        }, jsGlobal.NOOP)

        dbObj.setHidden("close", fn("close") { _, _ ->
            if (!closed) {
                closed = true
                dbState.activeConnections.remove(dbObj)
            }
            Undefined
        })

        dbObj.setHidden("createObjectStore", fn("createObjectStore") { _, args ->
            val upgradeTx = activeUpgradeTx
                ?: findVersionChangeTx(dbObj)
                ?: throw JSError.Thrown(domException("InvalidStateError", "createObjectStore may only be called inside an upgradeneeded handler."))
            if (!upgradeTx.active) {
                throw JSError.Thrown(domException("TransactionInactiveError", "Upgrade transaction is not active."))
            }
            val storeName = args.getOrNull(0)?.takeIf { it !== Undefined }?.toString()
                ?: throw JSError.Thrown(domException("TypeError", "Object store name is required."))
            if (dbState.stores.containsKey(storeName)) {
                throw JSError.Thrown(domException("ConstraintError", "Object store '$storeName' already exists."))
            }
            val opts = args.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }
            val keyPathSpec = parseKeyPathSpec(opts?.get("keyPath", Scopable.OR_NULL))
            val autoIncrement = opts?.get("autoIncrement", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
            if (autoIncrement && (keyPathSpec is KeyPathSpec.Compound || (keyPathSpec is KeyPathSpec.Single && keyPathSpec.path.isEmpty()))) {
                throw JSError.Thrown(domException("InvalidAccessError", "autoIncrement cannot be used with compound or empty keyPath."))
            }
            val storeState = StoreState(storeName, keyPathSpec, autoIncrement)
            dbState.stores[storeName] = storeState
            getOrCreateStoreWrapper(upgradeTx, storeState)
        })

        dbObj.setHidden("deleteObjectStore", fn("deleteObjectStore") { _, args ->
            val upgradeTx = activeUpgradeTx
                ?: findVersionChangeTx(dbObj)
                ?: throw JSError.Thrown(domException("InvalidStateError", "deleteObjectStore may only be called inside an upgradeneeded handler."))
            if (!upgradeTx.active) {
                throw JSError.Thrown(domException("TransactionInactiveError", "Upgrade transaction is not active."))
            }
            val storeName = args.getOrNull(0)?.toString().orEmpty()
            if (dbState.stores.remove(storeName) == null) {
                throw JSError.Thrown(domException("NotFoundError", "Object store '$storeName' does not exist."))
            }
            upgradeTx.storeWrappers.remove(storeName)
            Undefined
        })

        dbObj.setHidden("transaction", fn("transaction") { _, args ->
            if (closed) {
                throw JSError.Thrown(domException("InvalidStateError", "The database connection is closing."))
            }
            val rawNames = args.getOrNull(0)
            val storeNames = parseStoreNames(rawNames)
            if (storeNames.isEmpty()) {
                throw JSError.Thrown(domException("InvalidAccessError", "No object stores specified for transaction."))
            }
            for (name in storeNames) {
                if (!dbState.stores.containsKey(name)) {
                    throw JSError.Thrown(domException("NotFoundError", "Object store '$name' was not found."))
                }
            }
            val mode = args.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.toString() ?: "readonly"
            if (mode != "readonly" && mode != "readwrite") {
                throw JSError.Thrown(domException("TypeError", "Invalid transaction mode '$mode'."))
            }
            val txCtrl = TransactionController(
                dbState = dbState,
                dbObj = dbObj,
                scopeStoreNames = storeNames.distinct(),
                mode = mode,
                txObj = GenericObject(idbTransactionCtor, jsGlobal)
            )
            wireTransactionObject(txCtrl)
            scheduleAutoCommit(txCtrl)
            txCtrl.txObj
        })

        dbObj.setHidden("__setUpgradeTx", fn("__setUpgradeTx") { _, _ -> Undefined })
        setUpgradeTx(dbObj, null)
        activeUpgradeTx = null
        return dbObj
    }

    private val dbToUpgradeTx = ArrayList<Pair<GenericObject, TransactionController?>>()

    private fun setUpgradeTx(dbObj: GenericObject, ctrl: TransactionController?) {
        val idx = dbToUpgradeTx.indexOfFirst { it.first === dbObj }
        if (idx >= 0) dbToUpgradeTx[idx] = dbObj to ctrl
        else dbToUpgradeTx.add(dbObj to ctrl)
    }

    private fun findVersionChangeTx(dbObj: GenericObject): TransactionController? {
        for (i in dbToUpgradeTx.lastIndex downTo 0) {
            if (dbToUpgradeTx[i].first === dbObj) return dbToUpgradeTx[i].second
        }
        return null
    }

    private fun wireTransactionObject(ctrl: TransactionController) {
        val tx = ctrl.txObj
        if (ctrl.mode == "versionchange") {
            setUpgradeTx(ctrl.dbObj, ctrl)
        }
        events.attachEventTargetMethods(tx, tx)
        for (h in listOf("onabort", "oncomplete", "onerror")) {
            tx.setHidden(h, Null)
        }
        tx.defineProperty("db", fn("get_db") { _, _ -> ctrl.dbObj }, jsGlobal.NOOP)
        tx.defineProperty("mode", fn("get_mode") { _, _ -> jsGlobal.wrap(ctrl.mode) }, jsGlobal.NOOP)
        tx.defineProperty("durability", fn("get_durability") { _, _ -> jsGlobal.wrap("default") }, jsGlobal.NOOP)
        tx.defineProperty("error", fn("get_error") { _, _ -> ctrl.errorObj }, jsGlobal.NOOP)
        tx.defineProperty("objectStoreNames", fn("get_objectStoreNames") { _, _ ->
            if (ctrl.mode == "versionchange") {
                createDomStringList { ctrl.dbState.stores.keys.sorted() }
            } else {
                val sortedScope = ctrl.scopeStoreNames.sorted()
                createDomStringList { sortedScope }
            }
        }, jsGlobal.NOOP)

        tx.setHidden("objectStore", fn("objectStore") { _, args ->
            if (ctrl.finished) {
                throw JSError.Thrown(domException("InvalidStateError", "The transaction has finished."))
            }
            val storeName = args.getOrNull(0)?.takeIf { it !== Undefined }?.toString()
                ?: throw JSError.Thrown(domException("TypeError", "objectStore requires a name."))
            val inScope = ctrl.mode == "versionchange" || ctrl.scopeStoreNames.contains(storeName)
            val storeState = ctrl.dbState.stores[storeName]
            if (!inScope || storeState == null) {
                throw JSError.Thrown(domException("NotFoundError", "Object store '$storeName' is not in transaction scope."))
            }
            getOrCreateStoreWrapper(ctrl, storeState)
        })

        tx.setHidden("abort", fn("abort") { _, _ ->
            if (ctrl.finished || ctrl.aborted) {
                throw JSError.Thrown(domException("InvalidStateError", "Transaction is already finished or aborted."))
            }
            ctrl.aborted = true
            ctrl.active = false
            ctrl.finished = true
            if (ctrl.mode == "versionchange" && findVersionChangeTx(ctrl.dbObj) === ctrl) {
                setUpgradeTx(ctrl.dbObj, null)
            }
            scheduler.queueMicrotask {
                dispatchWithBubbling(tx, "abort", bubbles = true, cancelable = false, parentTargets = listOf(ctrl.dbObj))
                ctrl.onCompleteInternal?.invoke()
            }
            Undefined
        })

        tx.setHidden("commit", fn("commit") { _, _ ->
            if (ctrl.finished) {
                throw JSError.Thrown(domException("InvalidStateError", "Transaction has already finished."))
            }
            scheduleAutoCommit(ctrl)
            Undefined
        })
    }

    private fun scheduleAutoCommit(ctrl: TransactionController) {
        if (ctrl.finished || ctrl.autoCommitScheduled) return
        ctrl.autoCommitScheduled = true
        scheduler.queueMicrotask {
            ctrl.autoCommitScheduled = false
            if (ctrl.finished || ctrl.aborted) return@queueMicrotask
            if (ctrl.pendingRequests > 0) return@queueMicrotask
            ctrl.active = false
            ctrl.finished = true
            if (ctrl.mode == "versionchange" && findVersionChangeTx(ctrl.dbObj) === ctrl) {
                setUpgradeTx(ctrl.dbObj, null)
            }
            events.dispatchSimpleEvent(ctrl.txObj, "complete", bubbles = false, cancelable = false)
            if (!ctrl.aborted && ctrl.mode != "readonly") {
                persistDbIfSupported(currentOriginKey(), ctrl.dbState)
            }
            ctrl.onCompleteInternal?.invoke()
        }
    }

    private fun getOrCreateStoreWrapper(ctrl: TransactionController, store: StoreState): GenericObject {
        return ctrl.storeWrappers.getOrPut(store.name) {
            val obj = GenericObject(idbObjectStoreCtor, jsGlobal)
            obj.defineProperty("name", fn("get_name") { _, _ -> jsGlobal.wrap(store.name) }, jsGlobal.NOOP)
            obj.defineProperty("keyPath", fn("get_keyPath") { _, _ -> keyPathToJs(store.keyPath) }, jsGlobal.NOOP)
            obj.defineProperty("autoIncrement", fn("get_autoIncrement") { _, _ -> jsGlobal.wrap(store.autoIncrement) }, jsGlobal.NOOP)
            obj.defineProperty("transaction", fn("get_transaction") { _, _ -> ctrl.txObj }, jsGlobal.NOOP)
            obj.defineProperty("indexNames", fn("get_indexNames") { _, _ ->
                createDomStringList { store.indexes.keys.sorted() }
            }, jsGlobal.NOOP)

            fun requireWritable() {
                if (!ctrl.active || ctrl.finished || ctrl.aborted) {
                    throw JSError.Thrown(domException("TransactionInactiveError", "The transaction is inactive."))
                }
                if (ctrl.mode == "readonly") {
                    throw JSError.Thrown(domException("ReadOnlyError", "The transaction is read-only."))
                }
            }

            fun requireActive() {
                if (!ctrl.active || ctrl.finished || ctrl.aborted) {
                    throw JSError.Thrown(domException("TransactionInactiveError", "The transaction is inactive."))
                }
            }

            fun writeRecord(rawValue: BaseObject?, explicitKeyObj: BaseObject?, overwrite: Boolean): GenericObject {
                requireWritable()
                val clonedValue = cloneJsValue(rawValue ?: Undefined)
                val primaryKey = resolvePrimaryKey(store, clonedValue, explicitKeyObj)
                return enqueueStoreRequest(ctrl, obj) {
                    insertOrUpdateRecord(store, primaryKey, clonedValue, overwrite)
                }
            }

            obj.setHidden("put", fn("put") { _, args ->
                writeRecord(args.getOrNull(0), args.getOrNull(1), overwrite = true)
            })
            obj.setHidden("add", fn("add") { _, args ->
                writeRecord(args.getOrNull(0), args.getOrNull(1), overwrite = false)
            })
            obj.setHidden("delete", fn("delete") { _, args ->
                requireWritable()
                val range = parseQueryRange(args.getOrNull(0), allowUndefined = false)
                    ?: throw JSError.Thrown(domException("DataError", "A valid key or IDBKeyRange is required for delete."))
                enqueueStoreRequest(ctrl, obj) {
                    store.records.removeAll { keyInRange(it.key, range) }
                    Undefined
                }
            })
            obj.setHidden("clear", fn("clear") { _, _ ->
                requireWritable()
                enqueueStoreRequest(ctrl, obj) {
                    store.records.clear()
                    Undefined
                }
            })
            obj.setHidden("get", fn("get") { _, args ->
                requireActive()
                val range = parseQueryRange(args.getOrNull(0), allowUndefined = false)
                    ?: throw JSError.Thrown(domException("DataError", "A valid key or IDBKeyRange is required for get."))
                enqueueStoreRequest(ctrl, obj) {
                    val found = store.records.firstOrNull { keyInRange(it.key, range) }
                    if (found != null) cloneJsValue(found.value) else Undefined
                }
            })
            obj.setHidden("getKey", fn("getKey") { _, args ->
                requireActive()
                val range = parseQueryRange(args.getOrNull(0), allowUndefined = false)
                    ?: throw JSError.Thrown(domException("DataError", "A valid key or IDBKeyRange is required for getKey."))
                enqueueStoreRequest(ctrl, obj) {
                    val found = store.records.firstOrNull { keyInRange(it.key, range) }
                    if (found != null) keyValToJs(found.key) else Undefined
                }
            })
            obj.setHidden("getAll", fn("getAll") { _, args ->
                requireActive()
                val range = parseQueryRange(args.getOrNull(0), allowUndefined = true)
                val limit = parseOptionalCount(args.getOrNull(1))
                enqueueStoreRequest(ctrl, obj) {
                    val matched = filterRecords(store.records, range, limit)
                    GenericArray(jsGlobal, jsGlobal.Array, matched.map { cloneJsValue(it.value) as BaseObject? }.toTypedArray())
                }
            })
            obj.setHidden("getAllKeys", fn("getAllKeys") { _, args ->
                requireActive()
                val range = parseQueryRange(args.getOrNull(0), allowUndefined = true)
                val limit = parseOptionalCount(args.getOrNull(1))
                enqueueStoreRequest(ctrl, obj) {
                    val matched = filterRecords(store.records, range, limit)
                    GenericArray(jsGlobal, jsGlobal.Array, matched.map { keyValToJs(it.key) as BaseObject? }.toTypedArray())
                }
            })
            obj.setHidden("count", fn("count") { _, args ->
                requireActive()
                val range = parseQueryRange(args.getOrNull(0), allowUndefined = true)
                enqueueStoreRequest(ctrl, obj) {
                    val cnt = if (range == null) store.records.size else store.records.count { keyInRange(it.key, range) }
                    jsGlobal.wrap(cnt.toDouble())
                }
            })
            obj.setHidden("openCursor", fn("openCursor") { _, args ->
                requireActive()
                val range = parseQueryRange(args.getOrNull(0), allowUndefined = true)
                val dir = parseDirection(args.getOrNull(1))
                startStoreCursor(ctrl, store, obj, range, dir, keyOnly = false)
            })
            obj.setHidden("openKeyCursor", fn("openKeyCursor") { _, args ->
                requireActive()
                val range = parseQueryRange(args.getOrNull(0), allowUndefined = true)
                val dir = parseDirection(args.getOrNull(1))
                startStoreCursor(ctrl, store, obj, range, dir, keyOnly = true)
            })

            obj.setHidden("createIndex", fn("createIndex") { _, args ->
                if (ctrl.mode != "versionchange" || !ctrl.active) {
                    throw JSError.Thrown(domException("InvalidStateError", "createIndex may only be called inside an active versionchange transaction."))
                }
                val idxName = args.getOrNull(0)?.takeIf { it !== Undefined }?.toString()
                    ?: throw JSError.Thrown(domException("TypeError", "Index name is required."))
                if (store.indexes.containsKey(idxName)) {
                    throw JSError.Thrown(domException("ConstraintError", "Index '$idxName' already exists."))
                }
                val idxKeyPath = parseKeyPathSpec(args.getOrNull(1))
                if (idxKeyPath is KeyPathSpec.None) {
                    throw JSError.Thrown(domException("TypeError", "Index keyPath is required."))
                }
                val opts = args.getOrNull(2)?.takeIf { it !== Undefined && it !== Null }
                val unique = opts?.get("unique", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
                val multiEntry = opts?.get("multiEntry", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
                if (multiEntry && idxKeyPath is KeyPathSpec.Compound) {
                    throw JSError.Thrown(domException("InvalidAccessError", "multiEntry cannot be used with compound keyPath."))
                }
                val idxState = IndexState(idxName, idxKeyPath, multiEntry, unique)
                if (unique) {
                    val entries = collectIndexEntries(store, idxState)
                    for (i in 1 until entries.size) {
                        if (compareKeys(entries[i - 1].indexKey, entries[i].indexKey) == 0) {
                            throw JSError.Thrown(domException("ConstraintError", "Duplicate key violates unique index '$idxName'."))
                        }
                    }
                }
                store.indexes[idxName] = idxState
                createIndexWrapper(ctrl, store, obj, idxState)
            })

            obj.setHidden("deleteIndex", fn("deleteIndex") { _, args ->
                if (ctrl.mode != "versionchange" || !ctrl.active) {
                    throw JSError.Thrown(domException("InvalidStateError", "deleteIndex may only be called inside an active versionchange transaction."))
                }
                val idxName = args.getOrNull(0)?.toString().orEmpty()
                if (store.indexes.remove(idxName) == null) {
                    throw JSError.Thrown(domException("NotFoundError", "Index '$idxName' does not exist."))
                }
                Undefined
            })

            obj.setHidden("index", fn("index") { _, args ->
                if (ctrl.finished) {
                    throw JSError.Thrown(domException("InvalidStateError", "Transaction has finished."))
                }
                val idxName = args.getOrNull(0)?.toString().orEmpty()
                val idxState = store.indexes[idxName]
                    ?: throw JSError.Thrown(domException("NotFoundError", "Index '$idxName' was not found."))
                createIndexWrapper(ctrl, store, obj, idxState)
            })

            obj
        }
    }

    private fun createIndexWrapper(
        ctrl: TransactionController,
        store: StoreState,
        storeObj: GenericObject,
        idxState: IndexState
    ): GenericObject {
        val idxObj = GenericObject(idbIndexCtor, jsGlobal)
        idxObj.defineProperty("name", fn("get_name") { _, _ -> jsGlobal.wrap(idxState.name) }, jsGlobal.NOOP)
        idxObj.defineProperty("objectStore", fn("get_objectStore") { _, _ -> storeObj }, jsGlobal.NOOP)
        idxObj.defineProperty("keyPath", fn("get_keyPath") { _, _ -> keyPathToJs(idxState.keyPath) }, jsGlobal.NOOP)
        idxObj.defineProperty("multiEntry", fn("get_multiEntry") { _, _ -> jsGlobal.wrap(idxState.multiEntry) }, jsGlobal.NOOP)
        idxObj.defineProperty("unique", fn("get_unique") { _, _ -> jsGlobal.wrap(idxState.unique) }, jsGlobal.NOOP)

        fun requireActive() {
            if (!ctrl.active || ctrl.finished || ctrl.aborted || !store.indexes.containsKey(idxState.name)) {
                throw JSError.Thrown(domException("InvalidStateError", "Index or transaction is no longer valid."))
            }
        }

        idxObj.setHidden("get", fn("get") { _, args ->
            requireActive()
            val range = parseQueryRange(args.getOrNull(0), allowUndefined = false)
                ?: throw JSError.Thrown(domException("DataError", "A valid key or IDBKeyRange is required for index.get."))
            enqueueStoreRequest(ctrl, idxObj) {
                val found = collectIndexEntries(store, idxState).firstOrNull { keyInRange(it.indexKey, range) }
                if (found != null) cloneJsValue(found.record.value) else Undefined
            }
        })
        idxObj.setHidden("getKey", fn("getKey") { _, args ->
            requireActive()
            val range = parseQueryRange(args.getOrNull(0), allowUndefined = false)
                ?: throw JSError.Thrown(domException("DataError", "A valid key or IDBKeyRange is required for index.getKey."))
            enqueueStoreRequest(ctrl, idxObj) {
                val found = collectIndexEntries(store, idxState).firstOrNull { keyInRange(it.indexKey, range) }
                if (found != null) keyValToJs(found.primaryKey) else Undefined
            }
        })
        idxObj.setHidden("getAll", fn("getAll") { _, args ->
            requireActive()
            val range = parseQueryRange(args.getOrNull(0), allowUndefined = true)
            val limit = parseOptionalCount(args.getOrNull(1))
            enqueueStoreRequest(ctrl, idxObj) {
                val entries = collectIndexEntries(store, idxState)
                    .filter { range == null || keyInRange(it.indexKey, range) }
                    .let { if (limit != null) it.take(limit) else it }
                GenericArray(jsGlobal, jsGlobal.Array, entries.map { cloneJsValue(it.record.value) as BaseObject? }.toTypedArray())
            }
        })
        idxObj.setHidden("getAllKeys", fn("getAllKeys") { _, args ->
            requireActive()
            val range = parseQueryRange(args.getOrNull(0), allowUndefined = true)
            val limit = parseOptionalCount(args.getOrNull(1))
            enqueueStoreRequest(ctrl, idxObj) {
                val entries = collectIndexEntries(store, idxState)
                    .filter { range == null || keyInRange(it.indexKey, range) }
                    .let { if (limit != null) it.take(limit) else it }
                GenericArray(jsGlobal, jsGlobal.Array, entries.map { keyValToJs(it.primaryKey) as BaseObject? }.toTypedArray())
            }
        })
        idxObj.setHidden("count", fn("count") { _, args ->
            requireActive()
            val range = parseQueryRange(args.getOrNull(0), allowUndefined = true)
            enqueueStoreRequest(ctrl, idxObj) {
                val entries = collectIndexEntries(store, idxState)
                val cnt = if (range == null) entries.size else entries.count { keyInRange(it.indexKey, range) }
                jsGlobal.wrap(cnt.toDouble())
            }
        })
        idxObj.setHidden("openCursor", fn("openCursor") { _, args ->
            requireActive()
            val range = parseQueryRange(args.getOrNull(0), allowUndefined = true)
            val dir = parseDirection(args.getOrNull(1))
            startIndexCursor(ctrl, store, idxObj, idxState, range, dir, keyOnly = false)
        })
        idxObj.setHidden("openKeyCursor", fn("openKeyCursor") { _, args ->
            requireActive()
            val range = parseQueryRange(args.getOrNull(0), allowUndefined = true)
            val dir = parseDirection(args.getOrNull(1))
            startIndexCursor(ctrl, store, idxObj, idxState, range, dir, keyOnly = true)
        })
        return idxObj
    }

    private fun startStoreCursor(
        ctrl: TransactionController,
        store: StoreState,
        sourceObj: GenericObject,
        range: KeyRangeSpec?,
        direction: String,
        keyOnly: Boolean
    ): GenericObject {
        val entries = buildStoreCursorList(store, range, direction)
        return runCursorRequest(ctrl, store, sourceObj, entries, direction, keyOnly) {
            buildStoreCursorList(store, range, direction)
        }
    }

    private fun startIndexCursor(
        ctrl: TransactionController,
        store: StoreState,
        sourceObj: GenericObject,
        idxState: IndexState,
        range: KeyRangeSpec?,
        direction: String,
        keyOnly: Boolean
    ): GenericObject {
        val entries = buildIndexCursorList(store, idxState, range, direction)
        return runCursorRequest(ctrl, store, sourceObj, entries, direction, keyOnly) {
            buildIndexCursorList(store, idxState, range, direction)
        }
    }

    private data class CursorEntry(
        val key: KeyVal,
        val primaryKey: KeyVal,
        val value: BaseObject
    )

    private fun buildStoreCursorList(store: StoreState, range: KeyRangeSpec?, direction: String): List<CursorEntry> {
        val filtered = store.records.filter { range == null || keyInRange(it.key, range) }
            .map { CursorEntry(it.key, it.key, it.value) }
        return if (direction.startsWith("prev")) filtered.asReversed() else filtered
    }

    private fun buildIndexCursorList(
        store: StoreState,
        idxState: IndexState,
        range: KeyRangeSpec?,
        direction: String
    ): List<CursorEntry> {
        var entries = collectIndexEntries(store, idxState)
            .filter { range == null || keyInRange(it.indexKey, range) }
        if (direction.startsWith("prev")) {
            entries = entries.asReversed()
        }
        if (direction == "nextunique" || direction == "prevunique") {
            val uniqueList = ArrayList<IndexEntry>()
            for (e in entries) {
                if (uniqueList.none { compareKeys(it.indexKey, e.indexKey) == 0 }) {
                    uniqueList.add(e)
                }
            }
            entries = uniqueList
        }
        return entries.map { CursorEntry(it.indexKey, it.primaryKey, it.record.value) }
    }

    private fun runCursorRequest(
        ctrl: TransactionController,
        store: StoreState,
        sourceObj: GenericObject,
        initialEntries: List<CursorEntry>,
        direction: String,
        keyOnly: Boolean,
        refreshEntries: () -> List<CursorEntry>
    ): GenericObject {
        val req = RequestBox(idbRequestCtor, isOpenRequest = false)
        req.source = sourceObj
        req.transaction = ctrl.txObj

        var entries = initialEntries
        var cursorPos = 0
        var gotValue = false

        val ctor = if (keyOnly) idbCursorCtor else idbCursorWithValueCtor
        val cursorObj = GenericObject(ctor, jsGlobal)
        cursorObj.defineProperty("source", fn("get_source") { _, _ -> sourceObj }, jsGlobal.NOOP)
        cursorObj.defineProperty("direction", fn("get_direction") { _, _ -> jsGlobal.wrap(direction) }, jsGlobal.NOOP)
        cursorObj.defineProperty("request", fn("get_request") { _, _ -> req.obj }, jsGlobal.NOOP)
        cursorObj.defineProperty("key", fn("get_key") { _, _ ->
            entries.getOrNull(cursorPos)?.let { keyValToJs(it.key) } ?: Undefined
        }, jsGlobal.NOOP)
        cursorObj.defineProperty("primaryKey", fn("get_primaryKey") { _, _ ->
            entries.getOrNull(cursorPos)?.let { keyValToJs(it.primaryKey) } ?: Undefined
        }, jsGlobal.NOOP)
        if (!keyOnly) {
            cursorObj.defineProperty("value", fn("get_value") { _, _ ->
                entries.getOrNull(cursorPos)?.let { cloneJsValue(it.value) } ?: Undefined
            }, jsGlobal.NOOP)
        }

        fun scheduleStep(moveAction: () -> Unit) {
            if (!ctrl.active || ctrl.finished || ctrl.aborted) {
                throw JSError.Thrown(domException("TransactionInactiveError", "Transaction is not active."))
            }
            ctrl.pendingRequests++
            req.readyState = "pending"
            req.result = Undefined
            req.error = Null
            scheduler.queueMicrotask {
                try {
                    if (ctrl.aborted) {
                        req.fail(domException("AbortError", "Transaction aborted"), ctrl, ctrl.dbObj)
                    } else {
                        moveAction()
                        if (cursorPos in entries.indices) {
                            gotValue = true
                            req.succeed(cursorObj, ctrl, ctrl.dbObj)
                        } else {
                            gotValue = false
                            req.succeed(Null, ctrl, ctrl.dbObj)
                        }
                    }
                } catch (t: Throwable) {
                    val err = (t as? JSError.Thrown)?.what ?: domException("UnknownError", t.message ?: "Cursor error")
                    req.fail(err, ctrl, ctrl.dbObj)
                } finally {
                    ctrl.pendingRequests = (ctrl.pendingRequests - 1).coerceAtLeast(0)
                    if (ctrl.pendingRequests == 0 && !ctrl.aborted && !ctrl.finished) {
                        scheduleAutoCommit(ctrl)
                    }
                }
            }
        }

        cursorObj.setHidden("continue", fn("continue") { _, args ->
            if (!gotValue) throw JSError.Thrown(domException("InvalidStateError", "Cursor is not currently positioned at a record."))
            val targetKeyArg = args.getOrNull(0)
            val targetKey = if (targetKeyArg != null && targetKeyArg !== Undefined) parseKeyOrThrow(targetKeyArg) else null
            gotValue = false
            scheduleStep {
                val curEntry = entries.getOrNull(cursorPos)
                entries = refreshEntries()
                val isReverse = direction.startsWith("prev")
                cursorPos = if (targetKey != null) {
                    entries.indexOfFirst { entry ->
                        val cmpTarget = compareKeys(entry.key, targetKey)
                        val pastTarget = if (isReverse) cmpTarget <= 0 else cmpTarget >= 0
                        val pastCur = if (curEntry == null) true else {
                            val cmpKey = compareKeys(entry.key, curEntry.key)
                            if (isReverse) {
                                cmpKey < 0 || (cmpKey == 0 && compareKeys(entry.primaryKey, curEntry.primaryKey) < 0)
                            } else {
                                cmpKey > 0 || (cmpKey == 0 && compareKeys(entry.primaryKey, curEntry.primaryKey) > 0)
                            }
                        }
                        pastTarget && pastCur
                    }.let { if (it < 0) entries.size else it }
                } else {
                    if (curEntry == null) entries.size
                    else entries.indexOfFirst { entry ->
                        val cmpKey = compareKeys(entry.key, curEntry.key)
                        if (isReverse) {
                            cmpKey < 0 || (cmpKey == 0 && compareKeys(entry.primaryKey, curEntry.primaryKey) < 0)
                        } else {
                            cmpKey > 0 || (cmpKey == 0 && compareKeys(entry.primaryKey, curEntry.primaryKey) > 0)
                        }
                    }.let { if (it < 0) entries.size else it }
                }
            }
            Undefined
        })

        cursorObj.setHidden("advance", fn("advance") { _, args ->
            if (!gotValue) throw JSError.Thrown(domException("InvalidStateError", "Cursor is not currently positioned at a record."))
            val count = args.getOrNull(0)?.toInt() ?: 0
            if (count <= 0) throw JSError.Thrown(domException("TypeError", "Cursor.advance count must be positive."))
            gotValue = false
            scheduleStep {
                cursorPos += count
            }
            Undefined
        })

        cursorObj.setHidden("update", fn("update") { _, args ->
            if (!gotValue) throw JSError.Thrown(domException("InvalidStateError", "Cursor has no current record."))
            if (ctrl.mode == "readonly") throw JSError.Thrown(domException("ReadOnlyError", "Transaction is readonly."))
            val cur = entries.getOrNull(cursorPos)
                ?: throw JSError.Thrown(domException("InvalidStateError", "Cursor out of bounds."))
            val newVal = cloneJsValue(args.getOrNull(0) ?: Undefined)
            val explicitKey = if (store.keyPath is KeyPathSpec.None) keyValToJs(cur.primaryKey) else null
            val newKey = resolvePrimaryKey(store, newVal, explicitKey)
            if (compareKeys(newKey, cur.primaryKey) != 0) {
                throw JSError.Thrown(domException("DataError", "Cannot change primary key in cursor.update."))
            }
            enqueueStoreRequest(ctrl, sourceObj) {
                insertOrUpdateRecord(store, cur.primaryKey, newVal, overwrite = true)
            }
        })

        cursorObj.setHidden("delete", fn("delete") { _, _ ->
            if (!gotValue) throw JSError.Thrown(domException("InvalidStateError", "Cursor has no current record."))
            if (ctrl.mode == "readonly") throw JSError.Thrown(domException("ReadOnlyError", "Transaction is readonly."))
            val cur = entries.getOrNull(cursorPos)
                ?: throw JSError.Thrown(domException("InvalidStateError", "Cursor out of bounds."))
            enqueueStoreRequest(ctrl, sourceObj) {
                store.records.removeAll { compareKeys(it.key, cur.primaryKey) == 0 }
                Undefined
            }
        })

        // Initial positioning step (refresh after preceding queued writes/deletes in this transaction)
        scheduleStep { entries = refreshEntries() }
        return req.obj
    }

    private fun enqueueStoreRequest(
        ctrl: TransactionController,
        sourceObj: GenericObject,
        work: () -> BaseObject
    ): GenericObject {
        val req = RequestBox(idbRequestCtor, isOpenRequest = false)
        req.source = sourceObj
        req.transaction = ctrl.txObj
        ctrl.pendingRequests++
        scheduler.queueMicrotask {
            try {
                if (ctrl.aborted) {
                    req.fail(domException("AbortError", "Transaction aborted"), ctrl, ctrl.dbObj)
                } else {
                    val res = work()
                    req.succeed(res, ctrl, ctrl.dbObj)
                }
            } catch (t: Throwable) {
                val errObj = (t as? JSError.Thrown)?.what ?: domException("UnknownError", t.message ?: "IndexedDB error")
                req.fail(errObj, ctrl, ctrl.dbObj)
            } finally {
                ctrl.pendingRequests = (ctrl.pendingRequests - 1).coerceAtLeast(0)
                if (ctrl.pendingRequests == 0 && !ctrl.aborted && !ctrl.finished) {
                    scheduleAutoCommit(ctrl)
                }
            }
        }
        return req.obj
    }

    private fun insertOrUpdateRecord(
        store: StoreState,
        primaryKey: KeyVal,
        clonedValue: BaseObject,
        overwrite: Boolean
    ): BaseObject {
        val existingIdx = findRecordIndex(store.records, primaryKey)
        if (!overwrite && existingIdx >= 0) {
            throw JSError.Thrown(domException("ConstraintError", "Key already exists in the object store."))
        }
        // Check unique indexes before mutating store
        for (idx in store.indexes.values) {
            if (!idx.unique) continue
            val newIdxKeys = extractIndexKeysForValue(clonedValue, idx)
            for (nk in newIdxKeys) {
                val existingEntries = collectIndexEntries(store, idx)
                val conflict = existingEntries.any {
                    compareKeys(it.indexKey, nk) == 0 && compareKeys(it.primaryKey, primaryKey) != 0
                }
                if (conflict) {
                    throw JSError.Thrown(domException("ConstraintError", "Duplicate value violates unique index '${idx.name}'."))
                }
            }
        }
        val rec = StoredRecord(primaryKey, clonedValue)
        if (existingIdx >= 0) {
            store.records[existingIdx] = rec
        } else {
            val insPos = -(existingIdx + 1)
            store.records.add(insPos, rec)
        }
        return keyValToJs(primaryKey)
    }

    private fun findRecordIndex(records: List<StoredRecord>, key: KeyVal): Int {
        var lo = 0
        var hi = records.lastIndex
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val cmp = compareKeys(records[mid].key, key)
            when {
                cmp < 0 -> lo = mid + 1
                cmp > 0 -> hi = mid - 1
                else -> return mid
            }
        }
        return -(lo + 1)
    }

    private fun collectIndexEntries(store: StoreState, idx: IndexState): List<IndexEntry> {
        val list = ArrayList<IndexEntry>()
        for (rec in store.records) {
            val keys = extractIndexKeysForValue(rec.value, idx)
            for (k in keys) {
                list.add(IndexEntry(k, rec.key, rec))
            }
        }
        list.sortWith { a, b ->
            val cmp = compareKeys(a.indexKey, b.indexKey)
            if (cmp != 0) cmp else compareKeys(a.primaryKey, b.primaryKey)
        }
        return list
    }

    private fun extractIndexKeysForValue(value: BaseObject, idx: IndexState): List<KeyVal> {
        return when (val kp = idx.keyPath) {
            is KeyPathSpec.None -> emptyList()
            is KeyPathSpec.Single -> {
                val raw = evaluateKeyPathSegment(value, kp.path) ?: return emptyList()
                if (idx.multiEntry && raw is AbstractArray<*>) {
                    val out = ArrayList<KeyVal>()
                    for (i in 0 until raw.length()) {
                        val kv = tryParseKey(raw.get(i)) ?: continue
                        if (out.none { compareKeys(it, kv) == 0 }) out.add(kv)
                    }
                    out
                } else {
                    val kv = tryParseKey(raw) ?: return emptyList()
                    listOf(kv)
                }
            }
            is KeyPathSpec.Compound -> {
                val items = ArrayList<KeyVal>(kp.paths.size)
                for (p in kp.paths) {
                    val raw = evaluateKeyPathSegment(value, p) ?: return emptyList()
                    val kv = tryParseKey(raw) ?: return emptyList()
                    items.add(kv)
                }
                listOf(KeyVal.Arr(items))
            }
        }
    }

    private fun resolvePrimaryKey(store: StoreState, value: BaseObject, explicitKeyObj: BaseObject?): KeyVal {
        val hasExplicit = explicitKeyObj != null && explicitKeyObj !== Undefined
        when (val kp = store.keyPath) {
            is KeyPathSpec.None -> {
                if (hasExplicit) {
                    val kv = parseKeyOrThrow(explicitKeyObj)
                    if (store.autoIncrement && kv is KeyVal.Num && kv.value > store.autoIncrementSeq) {
                        store.autoIncrementSeq = kv.value.toLong()
                    }
                    return kv
                }
                if (store.autoIncrement) {
                    store.autoIncrementSeq++
                    return KeyVal.Num(store.autoIncrementSeq.toDouble())
                }
                throw JSError.Thrown(domException("DataError", "Object store has no keyPath and no key was provided."))
            }
            is KeyPathSpec.Single -> {
                if (hasExplicit) {
                    throw JSError.Thrown(domException("DataError", "Cannot specify out-of-line key when keyPath is set."))
                }
                val raw = evaluateKeyPathSegment(value, kp.path)
                val parsed = if (raw != null && raw !== Undefined) tryParseKey(raw) else null
                if (parsed != null) {
                    if (store.autoIncrement && parsed is KeyVal.Num && parsed.value > store.autoIncrementSeq) {
                        store.autoIncrementSeq = parsed.value.toLong()
                    }
                    return parsed
                }
                if (store.autoIncrement && value is GenericObject) {
                    store.autoIncrementSeq++
                    val gen = store.autoIncrementSeq.toDouble()
                    assignKeyPathSegment(value, kp.path, jsGlobal.wrap(gen))
                    return KeyVal.Num(gen)
                }
                throw JSError.Thrown(domException("DataError", "Failed to extract key from value using keyPath '${kp.path}'."))
            }
            is KeyPathSpec.Compound -> {
                if (hasExplicit) {
                    throw JSError.Thrown(domException("DataError", "Cannot specify out-of-line key when keyPath is set."))
                }
                val items = ArrayList<KeyVal>(kp.paths.size)
                for (p in kp.paths) {
                    val raw = evaluateKeyPathSegment(value, p)
                    val kv = tryParseKey(raw)
                        ?: throw JSError.Thrown(domException("DataError", "Failed to extract compound key part '$p'."))
                    items.add(kv)
                }
                return KeyVal.Arr(items)
            }
        }
    }

    private fun evaluateKeyPathSegment(root: BaseObject, path: String): BaseObject? {
        if (path.isEmpty()) return root
        var cur: BaseObject = root
        for (part in path.split('.')) {
            if (cur === Undefined || cur === Null) return null
            val next = cur.get(part, Scopable.OR_NULL) ?: return null
            cur = next
        }
        return if (cur === Undefined) null else cur
    }

    private fun assignKeyPathSegment(root: GenericObject, path: String, keyJs: BaseObject) {
        val parts = path.split('.')
        var cur: GenericObject = root
        for (i in 0 until parts.lastIndex) {
            val part = parts[i]
            val existing = cur.get(part, Scopable.OR_NULL) as? GenericObject
            if (existing != null) {
                cur = existing
            } else {
                val created = GenericObject(jsGlobal)
                cur.set(part, created)
                cur = created
            }
        }
        cur.set(parts.last(), keyJs)
    }

    private fun parseKeyPathSpec(raw: BaseObject?): KeyPathSpec {
        if (raw == null || raw === Undefined || raw === Null) return KeyPathSpec.None
        if (raw is AbstractArray<*>) {
            val list = ArrayList<String>(raw.length())
            for (i in 0 until raw.length()) {
                list.add(raw.get(i).toString())
            }
            return KeyPathSpec.Compound(list)
        }
        return KeyPathSpec.Single(raw.toString())
    }

    private fun keyPathToJs(spec: KeyPathSpec): BaseObject = when (spec) {
        is KeyPathSpec.None -> Null
        is KeyPathSpec.Single -> jsGlobal.wrap(spec.path)
        is KeyPathSpec.Compound -> GenericArray(jsGlobal, jsGlobal.Array, spec.paths.map { jsGlobal.wrap(it) as BaseObject? }.toTypedArray())
    }

    private fun parseStoreNames(raw: BaseObject?): List<String> {
        if (raw == null || raw === Undefined || raw === Null) return emptyList()
        if (raw is JSString.Instance) return listOf(raw.string)
        val lenObj = raw.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
        if (raw is AbstractArray<*> || lenObj != null) {
            val len = lenObj?.toInt()?.coerceAtLeast(0) ?: 0
            val out = ArrayList<String>(len)
            for (i in 0 until len) {
                out.add(raw.get(i).toString())
            }
            return out
        }
        return listOf(raw.toString())
    }

    private fun parseDirection(raw: BaseObject?): String {
        val dir = raw?.takeIf { it !== Undefined && it !== Null }?.toString() ?: "next"
        if (dir != "next" && dir != "nextunique" && dir != "prev" && dir != "prevunique") {
            throw JSError.Thrown(domException("TypeError", "Invalid cursor direction '$dir'."))
        }
        return dir
    }

    private fun parseOptionalCount(raw: BaseObject?): Int? {
        if (raw == null || raw === Undefined || raw === Null) return null
        val c = raw.toDouble()
        if (c.isNaN() || c < 0) return null
        return c.toInt().coerceAtLeast(0)
    }

    private fun parseQueryRange(raw: BaseObject?, allowUndefined: Boolean): KeyRangeSpec? {
        if (raw == null || raw === Undefined || raw === Null) {
            return if (allowUndefined) null else null
        }
        findKeyRange(raw)?.let { return it }
        val key = parseKeyOrThrow(raw)
        return KeyRangeSpec(key, key, lowerOpen = false, upperOpen = false)
    }

    private fun createKeyRangeObj(spec: KeyRangeSpec): GenericObject {
        val obj = GenericObject(idbKeyRangeCtor, jsGlobal)
        obj.defineProperty("lower", fn("get_lower") { _, _ -> spec.lower?.let(::keyValToJs) ?: Undefined }, jsGlobal.NOOP)
        obj.defineProperty("upper", fn("get_upper") { _, _ -> spec.upper?.let(::keyValToJs) ?: Undefined }, jsGlobal.NOOP)
        obj.defineProperty("lowerOpen", fn("get_lowerOpen") { _, _ -> jsGlobal.wrap(spec.lowerOpen) }, jsGlobal.NOOP)
        obj.defineProperty("upperOpen", fn("get_upperOpen") { _, _ -> jsGlobal.wrap(spec.upperOpen) }, jsGlobal.NOOP)
        keyRangeByObject.add(obj to spec)
        return obj
    }

    private fun parseKeyOrThrow(raw: BaseObject?): KeyVal =
        tryParseKey(raw) ?: throw JSError.Thrown(domException("DataError", "The parameter is not a valid IndexedDB key."))

    private fun tryParseKey(raw: BaseObject?): KeyVal? {
        if (raw == null || raw === Undefined || raw === Null) return null
        return when (raw) {
            is JSNumber.Instance -> raw.toDouble().takeIf { !it.isNaN() }?.let { KeyVal.Num(it) }
            is Date.Instance -> raw.timestamp.takeIf { !it.isNaN() }?.let { KeyVal.DateVal(it) }
            is JSString.Instance -> KeyVal.Str(raw.string)
            is ArrayBuffer.Instance -> if (!raw.isDetached) KeyVal.Bin(raw.bytes.copyOf()) else null
            is Uint8ClampedArray.Instance -> {
                val len = raw.length()
                val backing = raw.bufferBacking
                if (backing != null) {
                    if (backing.isDetached) null
                    else KeyVal.Bin(backing.bytes.copyOfRange(raw.bufferByteOffset, (raw.bufferByteOffset + len).coerceAtMost(backing.bytes.size)))
                } else {
                    KeyVal.Bin((raw.arrayStorage ?: ByteArray(0)).copyOf())
                }
            }
            is Uint8Array.Instance -> {
                val len = raw.length()
                val backing = raw.bufferBacking
                if (backing != null) {
                    if (backing.isDetached) null
                    else KeyVal.Bin(backing.bytes.copyOfRange(raw.bufferByteOffset, (raw.bufferByteOffset + len).coerceAtMost(backing.bytes.size)))
                } else {
                    KeyVal.Bin((raw.arrayStorage ?: ByteArray(0)).copyOf())
                }
            }
            is AbstractArray<*> -> {
                val items = ArrayList<KeyVal>(raw.length())
                for (i in 0 until raw.length()) {
                    val elem = tryParseKey(raw.get(i)) ?: return null
                    items.add(elem)
                }
                KeyVal.Arr(items)
            }
            else -> {
                val directBytes = (raw.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance)?.arrayStorage
                if (directBytes != null) {
                    KeyVal.Bin(directBytes.copyOf())
                } else {
                    val bufBytes = (raw.get("buffer", Scopable.OR_NULL)?.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance)?.arrayStorage
                    if (bufBytes != null) {
                        val offset = (raw.get("byteOffset", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 0)
                            .coerceIn(0, bufBytes.size)
                        val byteLen = (raw.get("byteLength", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt()
                            ?: (bufBytes.size - offset)).coerceIn(0, bufBytes.size - offset)
                        KeyVal.Bin(bufBytes.copyOfRange(offset, offset + byteLen))
                    } else null
                }
            }
        }
    }

    private fun compareKeys(a: KeyVal, b: KeyVal): Int {
        if (a.rank != b.rank) return a.rank.compareTo(b.rank)
        return when (a) {
            is KeyVal.Num -> a.value.compareTo((b as KeyVal.Num).value)
            is KeyVal.DateVal -> a.timestamp.compareTo((b as KeyVal.DateVal).timestamp)
            is KeyVal.Str -> a.value.compareTo((b as KeyVal.Str).value)
            is KeyVal.Bin -> {
                val bBytes = (b as KeyVal.Bin).bytes
                val minLen = minOf(a.bytes.size, bBytes.size)
                for (i in 0 until minLen) {
                    val ua = a.bytes[i].toInt() and 0xFF
                    val ub = bBytes[i].toInt() and 0xFF
                    if (ua != ub) return ua.compareTo(ub)
                }
                a.bytes.size.compareTo(bBytes.size)
            }
            is KeyVal.Arr -> {
                val bItems = (b as KeyVal.Arr).items
                val minLen = minOf(a.items.size, bItems.size)
                for (i in 0 until minLen) {
                    val cmp = compareKeys(a.items[i], bItems[i])
                    if (cmp != 0) return cmp
                }
                a.items.size.compareTo(bItems.size)
            }
        }
    }

    private fun keyInRange(key: KeyVal, range: KeyRangeSpec): Boolean {
        range.lower?.let { lower ->
            val cmp = compareKeys(key, lower)
            if (if (range.lowerOpen) cmp <= 0 else cmp < 0) return false
        }
        range.upper?.let { upper ->
            val cmp = compareKeys(key, upper)
            if (if (range.upperOpen) cmp >= 0 else cmp > 0) return false
        }
        return true
    }

    private fun filterRecords(records: List<StoredRecord>, range: KeyRangeSpec?, limit: Int?): List<StoredRecord> {
        val out = ArrayList<StoredRecord>()
        for (rec in records) {
            if (range != null && !keyInRange(rec.key, range)) continue
            out.add(rec)
            if (limit != null && out.size >= limit) break
        }
        return out
    }

    private fun keyValToJs(key: KeyVal): BaseObject = when (key) {
        is KeyVal.Num -> jsGlobal.wrap(key.value)
        is KeyVal.DateVal -> {
            val dateCtor = jsGlobal.get("Date", Scopable.OR_NULL) as? Date
            if (dateCtor != null) {
                Date.Instance(dateCtor, jsGlobal.Symbol.iteratorSymbol, jsGlobal.String!!, jsGlobal.Number!!, key.timestamp)
            } else jsGlobal.wrap(key.timestamp)
        }
        is KeyVal.Str -> jsGlobal.wrap(key.value)
        is KeyVal.Bin -> {
            val u8Ctor = jsGlobal.get("Uint8Array", Scopable.OR_NULL) as? Uint8Array
            Uint8Array.Instance(jsGlobal, u8Ctor, key.bytes.copyOf())
        }
        is KeyVal.Arr -> GenericArray(jsGlobal, jsGlobal.Array, key.items.map { keyValToJs(it) as BaseObject? }.toTypedArray())
    }

    private fun cloneJsValue(
        value: BaseObject,
        seen: MutableList<Pair<BaseObject, BaseObject>> = ArrayList()
    ): BaseObject {
        if (value === Undefined || value === Null ||
            value is JSBoolean.Instance || value is JSNumber.Instance || value is JSString.Instance || (value is NumberObject && value !is GenericObject)
        ) {
            return value
        }
        seen.firstOrNull { it.first === value }?.second?.let { return it }
        if (value is Date.Instance) {
            val dateCtor = jsGlobal.get("Date", Scopable.OR_NULL) as? Date
            if (dateCtor != null) {
                val cloned = Date.Instance(dateCtor, jsGlobal.Symbol.iteratorSymbol, jsGlobal.String!!, jsGlobal.Number!!, value.timestamp)
                seen.add(value to cloned)
                return cloned
            }
            return value
        }
        if (value is ArrayBuffer.Instance) {
            val copy = value.bytes.copyOf()
            val abCtor = jsGlobal.get("ArrayBuffer", Scopable.OR_NULL) as? BaseFunction
            val constructed = abCtor?.construct(jsGlobal.wrap(copy.size.toDouble()))
            if (constructed is ArrayBuffer.Instance) {
                copy.copyInto(constructed.bytes)
                (constructed.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance)?.arrayStorage?.let { copy.copyInto(it) }
                seen.add(value to constructed)
                return constructed
            }
            val ab = ArrayBuffer.Instance(jsGlobal, abCtor as? ArrayBuffer, copy)
            seen.add(value to ab)
            return ab
        }
        if (value is Uint8ClampedArray.Instance) {
            val rawCtor = jsGlobal.get("Uint8ClampedArray", Scopable.OR_NULL) as? BaseFunction
            val backing = value.bufferBacking
            val copy = if (backing != null) {
                val len = value.length()
                backing.bytes.copyOfRange(value.bufferByteOffset, (value.bufferByteOffset + len).coerceAtMost(backing.bytes.size))
            } else {
                (value.arrayStorage ?: ByteArray(0)).copyOf()
            }
            return Uint8ClampedArray.Instance(jsGlobal, rawCtor as? Uint8ClampedArray, copy).also { inst ->
                if (rawCtor != null && rawCtor !is Uint8ClampedArray) {
                    inst.setPrototypeOf(rawCtor.prototype())
                }
                seen.add(value to inst)
            }
        }
        if (value is Uint8Array.Instance) {
            val rawCtor = jsGlobal.get("Uint8Array", Scopable.OR_NULL) as? BaseFunction
            val backing = value.bufferBacking
            val copy = if (backing != null) {
                val len = value.length()
                backing.bytes.copyOfRange(value.bufferByteOffset, (value.bufferByteOffset + len).coerceAtMost(backing.bytes.size))
            } else {
                (value.arrayStorage ?: ByteArray(0)).copyOf()
            }
            return Uint8Array.Instance(jsGlobal, rawCtor as? Uint8Array, copy).also { inst ->
                if (rawCtor != null && rawCtor !is Uint8Array) {
                    inst.setPrototypeOf(rawCtor.prototype())
                }
                seen.add(value to inst)
            }
        }
        val blobCtor = jsGlobal.get("Blob", Scopable.OR_NULL) as? BaseFunction
        val fileCtor = jsGlobal.get("File", Scopable.OR_NULL) as? BaseFunction
        val blobProto = blobCtor?.prototype()
        val fileProto = fileCtor?.prototype()
        val valueProto = value.prototypeOf()
        val isFile = fileProto != null && valueProto === fileProto
        val isBlob = !isFile && blobProto != null && (valueProto === blobProto || valueProto?.prototypeOf() === blobProto)
        if (isFile || isBlob) {
            val rawBytesObj = value.get("__bytes", Scopable.OR_NULL)
            val rawBytes = when (rawBytesObj) {
                is Uint8Array.Instance -> {
                    val backing = rawBytesObj.bufferBacking
                    if (backing != null) {
                        val len = rawBytesObj.length()
                        backing.bytes.copyOfRange(rawBytesObj.bufferByteOffset, (rawBytesObj.bufferByteOffset + len).coerceAtMost(backing.bytes.size))
                    } else {
                        rawBytesObj.arrayStorage ?: ByteArray(0)
                    }
                }
                else -> ByteArray(0)
            }
            val rawU8Ctor = jsGlobal.get("Uint8Array", Scopable.OR_NULL) as? BaseFunction
            val u8Copy = Uint8Array.Instance(jsGlobal, rawU8Ctor as? Uint8Array, rawBytes.copyOf()).also { inst ->
                if (rawU8Ctor != null && rawU8Ctor !is Uint8Array) {
                    inst.setPrototypeOf(rawU8Ctor.prototype())
                }
            }
            val parts = GenericArray(jsGlobal, jsGlobal.Array, arrayOf(u8Copy))
            val mimeType = value.get("type", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            val cloned = if (isFile) {
                val fileName = value.get("name", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
                val lastMod = value.get("lastModified", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toDouble() ?: 0.0
                val opts = GenericObject(jsGlobal).apply {
                    set("type", jsGlobal.wrap(mimeType))
                    set("lastModified", jsGlobal.wrap(lastMod))
                }
                fileCtor!!.construct(parts, jsGlobal.wrap(fileName), opts)
            } else {
                val opts = GenericObject(jsGlobal).apply {
                    set("type", jsGlobal.wrap(mimeType))
                }
                blobCtor!!.construct(parts, opts)
            }
            seen.add(value to cloned)
            return cloned
        }
        val abBytes = (value.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance)?.arrayStorage
        if (abBytes != null) {
            val copy = abBytes.copyOf()
            val abCtor = jsGlobal.get("ArrayBuffer", Scopable.OR_NULL) as? BaseFunction
            val ab = abCtor?.construct(jsGlobal.wrap(copy.size.toDouble()))
            val targetU8 = (ab?.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance)?.arrayStorage
            if (ab != null && targetU8 != null) {
                copy.copyInto(targetU8)
                seen.add(value to ab)
                return ab
            }
        }
        if (value is AbstractArray<*>) {
            val len = value.length()
            val arr = GenericArray(jsGlobal, jsGlobal.Array, arrayOfNulls(len))
            seen.add(value to arr)
            for (i in 0 until len) {
                arr.set(i, cloneJsValue(value.get(i), seen))
            }
            return arr
        }
        if (value is GenericObject) {
            val clone = GenericObject(jsGlobal)
            seen.add(value to clone)
            for (k in value.ownPropertyNames()) {
                val prop = value.getProperty(k)
                if (prop != null && prop.enumerable()) {
                    val v = value.get(k, Scopable.OR_NULL) ?: Undefined
                    if (v !is BaseFunction) {
                        clone.set(k, cloneJsValue(v, seen))
                    }
                }
            }
            return clone
        }
        return value
    }

    private fun dispatchWithBubbling(
        targetObj: GenericObject,
        type: String,
        bubbles: Boolean,
        cancelable: Boolean,
        parentTargets: List<GenericObject>
    ): GenericObject {
        val evt = events.createSimpleEvent(type, bubbles = bubbles, cancelable = cancelable, composed = false)
        events.dispatchEventObject(targetObj, evt)
        if (bubbles && !evt.get("__stopProp").toBool() && !evt.get("__stopImm").toBool()) {
            for (parent in parentTargets) {
                if (evt.get("__stopProp").toBool() || evt.get("__stopImm").toBool()) break
                evt.setHidden("eventPhase", jsGlobal.wrap(3.0))
                evt.setHidden("target", targetObj)
                evt.setHidden("currentTarget", parent)
                val parentEvt = events.createSimpleEvent(type, bubbles = false, cancelable = cancelable, composed = false)
                parentEvt.setHidden("target", targetObj)
                events.dispatchEventObject(parent, parentEvt)
                if (parentEvt.get("defaultPrevented").toBool() && cancelable) {
                    evt.setHidden("defaultPrevented", jsGlobal.wrap(true))
                }
                if (parentEvt.get("__stopProp").toBool() || parentEvt.get("__stopImm").toBool()) {
                    evt.setHidden("__stopProp", jsGlobal.wrap(true))
                }
            }
        }
        return evt
    }

    private inner class RequestBox(ctor: AbstractFunction, isOpenRequest: Boolean) {
        val obj: GenericObject = GenericObject(ctor, jsGlobal)
        var result: BaseObject = Undefined
        var error: BaseObject = Null
        var source: BaseObject = Null
        var transaction: BaseObject = Null
        var readyState: String = "pending"

        init {
            events.attachEventTargetMethods(obj, obj)
            obj.setHidden("onsuccess", Null)
            obj.setHidden("onerror", Null)
            if (isOpenRequest) {
                obj.setHidden("onblocked", Null)
                obj.setHidden("onupgradeneeded", Null)
            }
            obj.defineProperty("result", fn("get_result") { _, _ -> result }, jsGlobal.NOOP)
            obj.defineProperty("error", fn("get_error") { _, _ -> error }, jsGlobal.NOOP)
            obj.defineProperty("source", fn("get_source") { _, _ -> source }, jsGlobal.NOOP)
            obj.defineProperty("transaction", fn("get_transaction") { _, _ -> transaction }, jsGlobal.NOOP)
            obj.defineProperty("readyState", fn("get_readyState") { _, _ -> jsGlobal.wrap(readyState) }, jsGlobal.NOOP)
        }

        fun succeed(value: BaseObject, tx: TransactionController?, db: GenericObject?) {
            readyState = "done"
            result = value
            error = Null
            events.dispatchSimpleEvent(obj, "success", bubbles = false, cancelable = false)
        }

        fun fail(errObj: BaseObject, tx: TransactionController?, db: GenericObject?) {
            readyState = "done"
            result = Undefined
            error = errObj
            val parents = ArrayList<GenericObject>(2)
            if (tx != null) {
                tx.errorObj = errObj
                parents.add(tx.txObj)
            }
            if (db != null) parents.add(db)
            val evt = dispatchWithBubbling(obj, "error", bubbles = true, cancelable = true, parentTargets = parents)
            if (tx != null && !evt.get("defaultPrevented").toBool() && !tx.aborted && !tx.finished) {
                tx.aborted = true
                tx.active = false
                tx.finished = true
                if (tx.mode == "versionchange" && findVersionChangeTx(tx.dbObj) === tx) {
                    setUpgradeTx(tx.dbObj, null)
                }
                dispatchWithBubbling(tx.txObj, "abort", bubbles = true, cancelable = false, parentTargets = listOf(tx.dbObj))
                tx.onCompleteInternal?.invoke()
            }
        }
    }

    private fun domException(name: String, message: String): BaseObject {
        if (name == "TypeError") {
            return JSError.Instance(
                jsGlobal.String!!, jsGlobal.Error, jsGlobal.Symbol.iteratorSymbol, jsGlobal.Number!!,
                "TypeError", message, message
            )
        }
        return (jsGlobal.get("DOMException", Scopable.OR_NULL) as? BaseFunction)
            ?.construct(jsGlobal.wrap(message), jsGlobal.wrap(name))
            ?: JSError.Instance(
                jsGlobal.String!!, jsGlobal.Error, jsGlobal.Symbol.iteratorSymbol, jsGlobal.Number!!,
                name, message, message
            )
    }

    private fun resolvedPromise(value: BaseObject): BaseObject {
        val fnObj = fn("resolveImmediate") { _, execArgs ->
            val resolve = execArgs[0] as BaseFunction
            resolve.call(Undefined, value)
            Undefined
        }
        return jsGlobal.Promise.construct(fnObj)
    }

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }
}
