package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.engine.WebViewKNodeBootstrap
import com.nexustools.genericui.ext.webview.desktop.engine.WorkerPlatformServices
import com.nexustools.genericui.ext.webview.desktop.security.WebCorsPolicyEvaluator
import com.nexustools.knode.KNode
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.buffer.KNodeBufferEncoding
import com.nexustools.knode.codecs.BinaryJson
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.codecs.BinaryValueKind
import com.nexustools.knode.model.KNodeFsMkdirOptions
import com.nexustools.knode.model.KNodeFsRmOptions
import com.nexustools.njs.runtime.AbstractArray
import com.nexustools.njs.runtime.ArrayBuffer
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.Date
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.JSBoolean
import com.nexustools.njs.runtime.JSNumber
import com.nexustools.njs.runtime.JSString
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.NumberObject
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Uint8Array
import com.nexustools.njs.runtime.Uint8ClampedArray
import com.nexustools.njs.runtime.Undefined
import kotlin.coroutines.cancellation.CancellationException

/**
 * Origin-isolated persistent disk storage engine for desktop WebViews backed by `knode:fs`
 * ([KNode.fs]) and `knode:binarycodecs` ([BinaryJson] `BTF1` envelopes / [BinaryValue]).
 *
 * Persists:
 * - `localStorage` string key/value pairs per sanitized origin key
 * - IndexedDB database metadata (version, object stores, keyPaths, autoIncrement counters,
 *   indexes) and records (`BinaryValue`-serialized values & typed W3C keys) per origin key
 *
 * Respects [storageEnabled] and uses atomic temp-file writes + `renameSync`.
 */
class NjsOriginStoragePersistence(
    customStorageRootDir: String? = null,
    var storageEnabled: Boolean = true
) {
    enum class KeyPathKind {
        NONE,
        SINGLE,
        COMPOUND
    }

    data class PersistedKeyPath(
        val kind: KeyPathKind,
        val paths: List<String> = emptyList()
    )

    sealed class PersistedKey {
        data class Num(val value: Double) : PersistedKey()
        data class DateKey(val timestamp: Double) : PersistedKey()
        data class Str(val value: String) : PersistedKey()
        class Bin(val bytes: ByteArray) : PersistedKey() {
            override fun equals(other: Any?): Boolean =
                this === other || (other is Bin && bytes.contentEquals(other.bytes))

            override fun hashCode(): Int = bytes.contentHashCode()
        }
        data class Arr(val items: List<PersistedKey>) : PersistedKey()
    }

    data class PersistedIndex(
        val name: String,
        val keyPath: PersistedKeyPath,
        val multiEntry: Boolean,
        val unique: Boolean
    )

    data class PersistedRecord(
        val key: PersistedKey,
        val value: BinaryValue
    )

    data class PersistedObjectStore(
        val name: String,
        val keyPath: PersistedKeyPath,
        val autoIncrement: Boolean,
        val autoIncrementSeq: Long,
        val indexes: List<PersistedIndex>,
        val records: List<PersistedRecord>
    )

    data class PersistedDatabase(
        val name: String,
        val version: Long,
        val stores: List<PersistedObjectStore>
    )

    private var resolvedRootDir: String? = customStorageRootDir?.trim()?.takeIf { it.isNotEmpty() }?.trimEnd('/', '\\')
    private var tmpWriteSeq: Long = 1L
    private val localStorageCache = HashMap<String, Pair<Double, LinkedHashMap<String, String>>>()
    private val indexedDbCache = HashMap<String, Pair<Double, PersistedDatabase>>()

    init {
        WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
    }

    fun storageRootPath(): String {
        resolvedRootDir?.let { return it }
        val baseDir = WorkerPlatformServices.createCacheDirectory("GenericUI", "webview-origin-storage")
        baseDir.ensureDirectoryExists()
        return baseDir.directoryPath.trimEnd('/', '\\').also { resolvedRootDir = it }
    }

    fun normalizeOriginKey(originOrUrl: String): String {
        val trimmed = originOrUrl.trim()
        if (trimmed.startsWith("file://", ignoreCase = true)) return "file://"
        return WebCorsPolicyEvaluator.normalizeOrigin(trimmed)
    }

    fun originDirectoryPath(originOrUrl: String): String {
        val originKey = normalizeOriginKey(originOrUrl)
        val digestHex = KNode.crypto.createHash("sha256")
            .update(originKey)
            .digest(KNodeBufferEncoding.HEX)
            .take(20)
        val readablePrefix = buildString(24) {
            for (ch in originKey.lowercase()) {
                if (length >= 24) break
                if (ch in 'a'..'z' || ch in '0'..'9') append(ch)
                else if (ch == '.' || ch == '-' || ch == ':') append('_')
            }
        }.trim('_').ifEmpty { "origin" }
        val dirName = "${readablePrefix}_$digestHex"
        return joinPath(joinPath(storageRootPath(), "origins"), dirName)
    }

    // --- localStorage persistence ---

    fun loadLocalStorage(origin: String): LinkedHashMap<String, String> {
        val out = LinkedHashMap<String, String>()
        if (!storageEnabled) return out
        val filePath = localStorageFilePath(origin)
        if (!existsSilently(filePath)) {
            localStorageCache.remove(filePath)
            return out
        }
        val mtimeMs = statMtimeMs(filePath)
        if (mtimeMs != null) {
            localStorageCache[filePath]?.let { (cachedMtime, cachedMap) ->
                if (cachedMtime == mtimeMs) {
                    out.putAll(cachedMap)
                    return out
                }
            }
        }
        val bytes = readBytesSilently(filePath) ?: return out
        val root = BinaryJson.decodeBtf1OrNull(bytes) ?: return out
        if (!root.isMap && !root.isObject) return out
        val entriesBv = root["entries"] ?: root
        if (!entriesBv.isMap && !entriesBv.isObject) return out
        for ((k, v) in entriesBv.mapEntries) {
            out[k] = v.asString() ?: ""
        }
        if (mtimeMs != null) {
            localStorageCache[filePath] = mtimeMs to LinkedHashMap(out)
        }
        return out
    }

    fun loadLocalStorageInto(origin: String, target: MutableMap<String, String>): MutableMap<String, String> {
        target.clear()
        target.putAll(loadLocalStorage(origin))
        return target
    }

    fun saveLocalStorage(origin: String, items: Map<String, String>) {
        if (!storageEnabled) return
        val originDir = originDirectoryPath(origin)
        ensureDirExists(originDir)
        val entriesMap = LinkedHashMap<String, BinaryValue>(items.size)
        for ((k, v) in items) {
            entriesMap[k] = BinaryValue.ofString(v)
        }
        val envelope = BinaryValue.ofObject(
            mapOf(
                "formatVersion" to BinaryValue.ofInt(FORMAT_VERSION),
                "origin" to BinaryValue.ofString(normalizeOriginKey(origin)),
                "entries" to BinaryValue.ofMap(entriesMap)
            )
        )
        val filePath = localStorageFilePath(origin)
        if (writeAtomicBytes(filePath, BinaryJson.encodeBtf1Value(envelope))) {
            statMtimeMs(filePath)?.let { mtimeMs ->
                localStorageCache[filePath] = mtimeMs to LinkedHashMap(items)
            }
        }
    }

    fun setLocalStorageItem(origin: String, key: String, value: String) {
        if (!storageEnabled) return
        val map = loadLocalStorage(origin)
        map[key] = value
        saveLocalStorage(origin, map)
    }

    fun removeLocalStorageItem(origin: String, key: String) {
        if (!storageEnabled) return
        val map = loadLocalStorage(origin)
        if (map.remove(key) != null) {
            saveLocalStorage(origin, map)
        }
    }

    fun clearLocalStorage(origin: String) {
        if (!storageEnabled) return
        val filePath = localStorageFilePath(origin)
        localStorageCache.remove(filePath)
        if (existsSilently(filePath)) {
            deleteFileSilently(filePath)
        }
    }

    // --- IndexedDB persistence ---

    fun saveIndexedDbDatabase(origin: String, database: PersistedDatabase) {
        if (!storageEnabled) return
        val idbDir = indexedDbDirectoryPath(origin)
        ensureDirExists(idbDir)
        val encoded = BinaryJson.encodeBtf1Value(encodeDatabase(database))
        val path = indexedDbFilePath(origin, database.name)
        if (writeAtomicBytes(path, encoded)) {
            statMtimeMs(path)?.let { mtimeMs ->
                indexedDbCache[path] = mtimeMs to database
            }
        }
    }

    fun loadIndexedDbDatabase(origin: String, dbName: String): PersistedDatabase? {
        if (!storageEnabled) return null
        val path = indexedDbFilePath(origin, dbName)
        if (!existsSilently(path)) {
            indexedDbCache.remove(path)
            return null
        }
        val mtimeMs = statMtimeMs(path)
        if (mtimeMs != null) {
            indexedDbCache[path]?.let { (cachedMtime, cachedDb) ->
                if (cachedMtime == mtimeMs) return cachedDb
            }
        }
        val bytes = readBytesSilently(path) ?: return null
        val bv = BinaryJson.decodeBtf1OrNull(bytes) ?: return null
        return decodeDatabaseOrNull(bv)?.also { decoded ->
            if (mtimeMs != null) {
                indexedDbCache[path] = mtimeMs to decoded
            }
        }
    }

    fun loadAllIndexedDbDatabases(origin: String): List<PersistedDatabase> {
        if (!storageEnabled) return emptyList()
        val idbDir = indexedDbDirectoryPath(origin)
        if (!existsSilently(idbDir)) return emptyList()
        val files = try {
            KNode.fs.readdirSync(idbDir)
        } catch (t: Throwable) {
            rethrowFatal(t)
            return emptyList()
        }
        val out = ArrayList<PersistedDatabase>()
        for (name in files.sorted()) {
            if (!name.endsWith(".btf1")) continue
            val path = joinPath(idbDir, name)
            val bytes = readBytesSilently(path) ?: continue
            val bv = BinaryJson.decodeBtf1OrNull(bytes) ?: continue
            decodeDatabaseOrNull(bv)?.let { out.add(it) }
        }
        return out
    }

    fun listIndexedDbDatabases(origin: String): List<Pair<String, Long>> =
        loadAllIndexedDbDatabases(origin).map { it.name to it.version }

    fun deleteIndexedDbDatabase(origin: String, dbName: String): Boolean {
        if (!storageEnabled) return false
        val path = indexedDbFilePath(origin, dbName)
        if (!existsSilently(path)) return false
        return deleteFileSilently(path)
    }

    fun clearOriginStorage(origin: String) {
        if (!storageEnabled) return
        val originDir = originDirectoryPath(origin)
        if (existsSilently(originDir)) {
            try {
                KNode.fs.rmSync(originDir, KNodeFsRmOptions(recursive = true, force = true))
            } catch (t: Throwable) {
                rethrowFatal(t)
                println("[GenericUI WebView] Failed clearing origin storage '$originDir': ${t.message}")
            }
        }
    }

    // --- NJS <-> BinaryValue structured serialization helpers ---

    fun jsValueToBinaryValue(
        value: BaseObject,
        seen: MutableList<BaseObject> = ArrayList()
    ): BinaryValue {
        if (value === Undefined) {
            return BinaryValue.ofObject(mapOf(SPECIAL_TAG_KEY to BinaryValue.ofString("undefined")))
        }
        if (value === Null) return BinaryValue.Null
        if (value is JSBoolean.Instance) return BinaryValue.ofBoolean(value.value)
        if (value is JSNumber.Instance) return BinaryValue.ofDouble(value.value)
        if (value is JSString.Instance) return BinaryValue.ofString(value.string)
        if (value is NumberObject && value !is GenericObject) return BinaryValue.ofDouble(value.toDouble())
        if (value is Date.Instance) return BinaryValue.ofDate(value.timestamp.toLong())

        if (value is ArrayBuffer.Instance) {
            return BinaryValue.ofObject(
                mapOf(
                    SPECIAL_TAG_KEY to BinaryValue.ofString("ArrayBuffer"),
                    "bytes" to BinaryValue.ofBytes(if (value.isDetached) ByteArray(0) else value.bytes.copyOf())
                )
            )
        }
        if (value is Uint8ClampedArray.Instance) {
            val bytes = value.arrayStorage?.copyOf() ?: ByteArray(value.length()) { i ->
                (value.get(i, Scopable.OR_NULL)?.toInt() ?: 0).toByte()
            }
            return BinaryValue.ofObject(
                mapOf(
                    SPECIAL_TAG_KEY to BinaryValue.ofString("Uint8ClampedArray"),
                    "bytes" to BinaryValue.ofBytes(bytes)
                )
            )
        }
        if (value is Uint8Array.Instance) {
            val backing = value.bufferBacking
            val bytes = if (backing != null) {
                if (backing.isDetached) ByteArray(0)
                else backing.bytes.copyOfRange(value.bufferByteOffset, value.bufferByteOffset + value.length())
            } else {
                value.arrayStorage?.copyOf() ?: ByteArray(value.length()) { i ->
                    (value.get(i, Scopable.OR_NULL)?.toInt() ?: 0).toByte()
                }
            }
            return BinaryValue.ofBytes(bytes)
        }

        val polyAbBytes = (value.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance)?.arrayStorage
        if (polyAbBytes != null && value.get("byteLength", Scopable.OR_NULL) != null && value.get("size", Scopable.OR_NULL) == null) {
            return BinaryValue.ofObject(
                mapOf(
                    SPECIAL_TAG_KEY to BinaryValue.ofString("ArrayBuffer"),
                    "bytes" to BinaryValue.ofBytes(polyAbBytes.copyOf())
                )
            )
        }

        if (seen.any { it === value }) {
            return BinaryValue.Null
        }
        seen.add(value)
        try {
            if (value is AbstractArray<*>) {
                val len = value.length()
                val items = ArrayList<BinaryValue>(len)
                for (i in 0 until len) {
                    val elem = value.get(i, Scopable.OR_NULL) ?: Undefined
                    items.add(jsValueToBinaryValue(elem, seen))
                }
                return BinaryValue.ofArray(items)
            }
            if (value is GenericObject) {
                val map = LinkedHashMap<String, BinaryValue>()
                for (k in value.ownPropertyNames()) {
                    val prop = value.getProperty(k)
                    if (prop != null && prop.enumerable()) {
                        val v = value.get(k, Scopable.OR_NULL) ?: Undefined
                        if (v !is BaseFunction) {
                            map[k] = jsValueToBinaryValue(v, seen)
                        }
                    }
                }
                return BinaryValue.ofObject(map)
            }
        } finally {
            seen.removeAt(seen.lastIndex)
        }
        return BinaryValue.ofString(value.toString())
    }

    fun binaryValueToJsValue(jsGlobal: Global, bv: BinaryValue): BaseObject {
        return when (bv.kind) {
            BinaryValueKind.NULL -> Null
            BinaryValueKind.BOOLEAN -> jsGlobal.wrap(bv.booleanValue == true)
            BinaryValueKind.INT8, BinaryValueKind.INT16, BinaryValueKind.INT32,
            BinaryValueKind.INT64, BinaryValueKind.UINT64, BinaryValueKind.FLOAT32,
            BinaryValueKind.FLOAT64, BinaryValueKind.UID -> jsGlobal.wrap(bv.asDouble())
            BinaryValueKind.STRING -> jsGlobal.wrap(bv.stringValue ?: "")
            BinaryValueKind.DATE -> {
                val ms = (bv.dateEpochMillis ?: 0L).toDouble()
                val dateCtor = jsGlobal.get("Date", Scopable.OR_NULL) as? Date
                if (dateCtor != null) {
                    Date.Instance(dateCtor, jsGlobal.Symbol.iteratorSymbol, jsGlobal.String!!, jsGlobal.Number!!, ms)
                } else {
                    jsGlobal.wrap(ms)
                }
            }
            BinaryValueKind.BYTES -> {
                val u8Ctor = jsGlobal.get("Uint8Array", Scopable.OR_NULL) as? Uint8Array
                Uint8Array.Instance(jsGlobal, u8Ctor, bv.bytesOrNull() ?: ByteArray(0))
            }
            BinaryValueKind.ARRAY -> {
                val arr = GenericArray(jsGlobal, jsGlobal.Array, arrayOfNulls(bv.arrayElements.size))
                for (i in bv.arrayElements.indices) {
                    arr.set(i, binaryValueToJsValue(jsGlobal, bv.arrayElements[i]))
                }
                arr
            }
            BinaryValueKind.MAP, BinaryValueKind.OBJECT -> {
                val tag = bv[SPECIAL_TAG_KEY]?.asString()
                when (tag) {
                    "undefined" -> Undefined
                    "ArrayBuffer" -> {
                        val raw = bv["bytes"]?.bytesOrNull() ?: ByteArray(0)
                        val abCtor = jsGlobal.get("ArrayBuffer", Scopable.OR_NULL) as? BaseFunction
                        val ab = abCtor?.construct(jsGlobal.wrap(raw.size.toDouble()))
                        if (ab is ArrayBuffer.Instance) {
                            raw.copyInto(ab.bytes)
                            ab
                        } else if (ab != null) {
                            val u8 = ab.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance
                            if (u8?.arrayStorage != null) raw.copyInto(u8.arrayStorage!!)
                            ab
                        } else {
                            ArrayBuffer.Instance(jsGlobal, null, raw)
                        }
                    }
                    "Uint8ClampedArray" -> {
                        val raw = bv["bytes"]?.bytesOrNull() ?: ByteArray(0)
                        val ctor = jsGlobal.get("Uint8ClampedArray", Scopable.OR_NULL) as? Uint8ClampedArray
                        Uint8ClampedArray.Instance(jsGlobal, ctor, raw)
                    }
                    else -> {
                        val obj = GenericObject(jsGlobal)
                        for ((k, child) in bv.mapEntries) {
                            obj.set(k, binaryValueToJsValue(jsGlobal, child))
                        }
                        obj
                    }
                }
            }
        }
    }

    // --- BinaryValue codecs for PersistedDatabase ---

    private fun encodeDatabase(db: PersistedDatabase): BinaryValue {
        return BinaryValue.ofObject(
            mapOf(
                "formatVersion" to BinaryValue.ofInt(FORMAT_VERSION),
                "name" to BinaryValue.ofString(db.name),
                "version" to BinaryValue.ofLong(db.version),
                "stores" to BinaryValue.ofArray(db.stores.map(::encodeStore))
            )
        )
    }

    private fun decodeDatabaseOrNull(bv: BinaryValue): PersistedDatabase? {
        if (!bv.isObject && !bv.isMap) return null
        val fmt = bv["formatVersion"]?.asInt(-1) ?: -1
        if (fmt != FORMAT_VERSION) return null
        val name = bv["name"]?.asString() ?: return null
        val version = bv["version"]?.asLong(1L) ?: 1L
        val storesArr = bv["stores"]?.arrayElements.orEmpty()
        val stores = storesArr.mapNotNull(::decodeStoreOrNull)
        return PersistedDatabase(name = name, version = version, stores = stores)
    }

    private fun encodeStore(store: PersistedObjectStore): BinaryValue = BinaryValue.ofObject(
        mapOf(
            "name" to BinaryValue.ofString(store.name),
            "keyPath" to encodeKeyPath(store.keyPath),
            "autoIncrement" to BinaryValue.ofBoolean(store.autoIncrement),
            "autoIncrementSeq" to BinaryValue.ofLong(store.autoIncrementSeq),
            "indexes" to BinaryValue.ofArray(store.indexes.map(::encodeIndex)),
            "records" to BinaryValue.ofArray(store.records.map(::encodeRecord))
        )
    )

    private fun decodeStoreOrNull(bv: BinaryValue): PersistedObjectStore? {
        val name = bv["name"]?.asString() ?: return null
        val keyPath = bv["keyPath"]?.let(::decodeKeyPathOrNull) ?: PersistedKeyPath(KeyPathKind.NONE)
        val autoIncrement = bv["autoIncrement"]?.asBoolean(false) ?: false
        val autoIncrementSeq = bv["autoIncrementSeq"]?.asLong(0L) ?: 0L
        val indexes = bv["indexes"]?.arrayElements.orEmpty().mapNotNull(::decodeIndexOrNull)
        val records = bv["records"]?.arrayElements.orEmpty().mapNotNull(::decodeRecordOrNull)
        return PersistedObjectStore(name, keyPath, autoIncrement, autoIncrementSeq, indexes, records)
    }

    private fun encodeIndex(idx: PersistedIndex): BinaryValue = BinaryValue.ofObject(
        mapOf(
            "name" to BinaryValue.ofString(idx.name),
            "keyPath" to encodeKeyPath(idx.keyPath),
            "multiEntry" to BinaryValue.ofBoolean(idx.multiEntry),
            "unique" to BinaryValue.ofBoolean(idx.unique)
        )
    )

    private fun decodeIndexOrNull(bv: BinaryValue): PersistedIndex? {
        val name = bv["name"]?.asString() ?: return null
        val keyPath = bv["keyPath"]?.let(::decodeKeyPathOrNull) ?: PersistedKeyPath(KeyPathKind.NONE)
        val multiEntry = bv["multiEntry"]?.asBoolean(false) ?: false
        val unique = bv["unique"]?.asBoolean(false) ?: false
        return PersistedIndex(name, keyPath, multiEntry, unique)
    }

    private fun encodeKeyPath(kp: PersistedKeyPath): BinaryValue = BinaryValue.ofObject(
        mapOf(
            "kind" to BinaryValue.ofString(kp.kind.name),
            "paths" to BinaryValue.ofArray(kp.paths.map { BinaryValue.ofString(it) })
        )
    )

    private fun decodeKeyPathOrNull(bv: BinaryValue): PersistedKeyPath? {
        val kindStr = bv["kind"]?.asString() ?: return null
        val kind = when (kindStr) {
            KeyPathKind.NONE.name -> KeyPathKind.NONE
            KeyPathKind.SINGLE.name -> KeyPathKind.SINGLE
            KeyPathKind.COMPOUND.name -> KeyPathKind.COMPOUND
            else -> KeyPathKind.NONE
        }
        val paths = bv["paths"]?.arrayElements.orEmpty().mapNotNull { it.asString() }
        return PersistedKeyPath(kind, paths)
    }

    private fun encodeRecord(rec: PersistedRecord): BinaryValue = BinaryValue.ofObject(
        mapOf(
            "key" to encodeKey(rec.key),
            "value" to rec.value
        )
    )

    private fun decodeRecordOrNull(bv: BinaryValue): PersistedRecord? {
        val key = bv["key"]?.let(::decodeKeyOrNull) ?: return null
        val value = bv["value"] ?: BinaryValue.Null
        return PersistedRecord(key, value)
    }

    private fun encodeKey(key: PersistedKey): BinaryValue = when (key) {
        is PersistedKey.Num -> BinaryValue.ofObject(
            mapOf("t" to BinaryValue.ofString("n"), "v" to BinaryValue.ofDouble(key.value))
        )
        is PersistedKey.DateKey -> BinaryValue.ofObject(
            mapOf("t" to BinaryValue.ofString("d"), "v" to BinaryValue.ofDouble(key.timestamp))
        )
        is PersistedKey.Str -> BinaryValue.ofObject(
            mapOf("t" to BinaryValue.ofString("s"), "v" to BinaryValue.ofString(key.value))
        )
        is PersistedKey.Bin -> BinaryValue.ofObject(
            mapOf("t" to BinaryValue.ofString("b"), "v" to BinaryValue.ofBytes(key.bytes))
        )
        is PersistedKey.Arr -> BinaryValue.ofObject(
            mapOf("t" to BinaryValue.ofString("a"), "v" to BinaryValue.ofArray(key.items.map(::encodeKey)))
        )
    }

    private fun decodeKeyOrNull(bv: BinaryValue): PersistedKey? {
        return when (bv["t"]?.asString()) {
            "n" -> PersistedKey.Num(bv["v"]?.asDouble() ?: return null)
            "d" -> PersistedKey.DateKey(bv["v"]?.asDouble() ?: return null)
            "s" -> PersistedKey.Str(bv["v"]?.asString() ?: return null)
            "b" -> PersistedKey.Bin(bv["v"]?.bytesOrNull() ?: return null)
            "a" -> {
                val arr = bv["v"]?.arrayElements ?: return null
                val items = ArrayList<PersistedKey>(arr.size)
                for (el in arr) {
                    items.add(decodeKeyOrNull(el) ?: return null)
                }
                PersistedKey.Arr(items)
            }
            else -> null
        }
    }

    // --- Filesystem helpers ---

    private fun localStorageFilePath(origin: String): String =
        joinPath(originDirectoryPath(origin), "localStorage.btf1")

    private fun indexedDbDirectoryPath(origin: String): String =
        joinPath(originDirectoryPath(origin), "indexeddb")

    private fun indexedDbFilePath(origin: String, dbName: String): String {
        val dbHash = KNode.crypto.createHash("sha256")
            .update(dbName)
            .digest(KNodeBufferEncoding.HEX)
            .take(24)
        return joinPath(indexedDbDirectoryPath(origin), "$dbHash.btf1")
    }

    private fun rethrowFatal(t: Throwable) {
        if (t is CancellationException || t is Error) throw t
    }

    private fun ensureDirExists(dir: String): Boolean = try {
        WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
        if (!KNode.fs.existsSync(dir)) {
            KNode.fs.mkdirSync(dir, KNodeFsMkdirOptions(recursive = true))
        }
        true
    } catch (t: Throwable) {
        rethrowFatal(t)
        false
    }

    private fun writeAtomicBytes(targetPath: String, bytes: ByteArray): Boolean {
        val seq = tmpWriteSeq++
        val tmpPath = "$targetPath.$seq.tmp"
        return try {
            WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
            KNode.fs.writeFileSync(tmpPath, KNodeBuffer.wrap(bytes))
            KNode.fs.renameSync(tmpPath, targetPath)
            true
        } catch (t: Throwable) {
            rethrowFatal(t)
            deleteFileSilently(tmpPath)
            false
        }
    }

    private fun readBytesSilently(path: String): ByteArray? = try {
        WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
        KNode.fs.readFileSync(path).toByteArray()
    } catch (t: Throwable) {
        rethrowFatal(t)
        null
    }

    private fun existsSilently(path: String): Boolean = try {
        WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
        KNode.fs.existsSync(path)
    } catch (t: Throwable) {
        rethrowFatal(t)
        false
    }

    private fun statMtimeMs(path: String): Double? = try {
        WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
        KNode.fs.statSync(path).mtimeMs
    } catch (t: Throwable) {
        rethrowFatal(t)
        null
    }

    private fun deleteFileSilently(path: String): Boolean = try {
        if (KNode.fs.existsSync(path)) {
            KNode.fs.unlinkSync(path)
            true
        } else {
            false
        }
    } catch (t: Throwable) {
        rethrowFatal(t)
        false
    }

    private fun joinPath(dir: String, child: String): String {
        val sep = if (dir.contains('\\')) '\\' else '/'
        return "${dir.trimEnd('/', '\\')}$sep$child"
    }

    private companion object {
        private const val FORMAT_VERSION: Int = 1
        private const val SPECIAL_TAG_KEY: String = "__njsSpecial"
    }
}
