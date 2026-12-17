package com.nexustools.genericui.ext.webview.desktop.css.cache

import com.nexustools.genericui.ext.webview.desktop.css.WebCompiledImportRef
import com.nexustools.genericui.ext.webview.desktop.css.WebCompiledStyleSheet
import com.nexustools.genericui.ext.webview.desktop.css.WebCssStylesheetCompiler
import com.nexustools.genericui.ext.webview.desktop.engine.WorkerPlatformServices
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.KNode
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.model.KNodeFsMkdirOptions
import kotlin.coroutines.cancellation.CancellationException

/**
 * Two-tier CSS compiled stylesheet cache:
 * - **L1**: In-memory bounded LRU map (`maxL1Entries`).
 * - **L2**: Atomic persistent `.guic` + `.meta` binary cache stored in
 *   `WorkerPlatformServices.createCacheDirectory("GenericUI", "webview-cache")/css-bin-v1`,
 *   with SHA-256 content validation, `@import` hash revalidation, `ETag`/`Last-Modified` metadata,
 *   CRC32C + enum-schema rejection, and bounded LRU disk eviction.
 */
class WebCssBinaryCache(
    customDiskCacheDir: String? = null,
    private val maxL1Entries: Int = 128,
    private val maxDiskBytes: Long = 32L * 1024L * 1024L,
    private val enableDiskPersistence: Boolean = true
) {

    private companion object {
        private const val IMMEDIATE_INDEX_THRESHOLD: Int = 128
        private const val INCREMENTAL_INDEX_BATCH_SIZE: Int = 32
    }

    private class L1Entry(
        val key: String,
        val sheet: WebCompiledStyleSheet,
        val etag: String?,
        val lastModified: String?,
        var accessSeq: Long
    )

    private val l1Cache = LinkedHashMap<String, L1Entry>(32)
    private val diskSizesByKey = LinkedHashMap<String, Long>()
    private val diskAccessSeqByKey = LinkedHashMap<String, Long>()
    private var cachedTotalDiskBytes: Long = 0L
    private val pendingIndexKeys = ArrayDeque<String>()
    private var diskDirEnumerated: Boolean = false
    internal var diskIndexLoaded: Boolean = false
        private set
    internal val indexedDiskEntryCount: Int
        get() = diskSizesByKey.size
    private var accessCounter: Long = 1L
    private var resolvedDirPath: String? = customDiskCacheDir?.takeIf { it.isNotBlank() }
    private var dirPrepared: Boolean = false

    /** Number of full CSS compiles performed due to L1 & L2 cache misses or invalidations. */
    var cssParseCount: Int = 0
        private set

    /** Number of L1 in-memory cache hits. */
    var l1Hits: Int = 0
        private set

    /** Number of L2 binary disk cache hits promoted into L1. */
    var l2Hits: Int = 0
        private set

    /** Number of `.guic` binary entries written atomically to disk. */
    var diskWrites: Int = 0
        private set

    /** Number of cache entries evicted (L1 + L2). */
    var evictions: Int = 0
        private set

    /** Number of corrupt/schema-mismatched `.guic` payloads rejected on load. */
    var corruptRejections: Int = 0
        private set

    /**
     * Resolves a compiled stylesheet for [sourceUrl] + [cssText], returning cached [WebCompiledStyleSheet]
     * from L1/L2 when content SHA-256 and `@import` hashes match, or compiling and persisting on miss.
     */
    fun getOrCompile(
        sourceUrl: String,
        cssText: String,
        etag: String? = null,
        lastModified: String? = null,
        originOrder: Int = 0,
        scopeId: String? = null,
        importResolver: ((rawImportSpec: String, baseUrl: String) -> Pair<WebCompiledImportRef, String>?)? = null,
        importHashValidator: ((WebCompiledImportRef) -> Boolean)? = null
    ): WebCompiledStyleSheet {
        val shaHex = WebCssEnumSchemaHash.sha256Hex(cssText.encodeToByteArray())
        val key = computeCacheKey(sourceUrl, shaHex, originOrder, scopeId)

        // L1 lookup
        val l1Hit = l1Cache[key]
        if (l1Hit != null &&
            l1Hit.sheet.sourceSha256Hex == shaHex &&
            areImportsValid(l1Hit.sheet.imports, importHashValidator)
        ) {
            l1Cache.remove(key)
            l1Cache[key] = l1Hit
            l1Hit.accessSeq = nextAccessSeq()
            l1Hits++
            return l1Hit.sheet
        }

        // L2 disk lookup
        if (enableDiskPersistence) {
            val diskLoaded = tryLoadFromDisk(key, shaHex, importHashValidator)
            if (diskLoaded != null) {
                putL1(key, diskLoaded, etag, lastModified)
                l2Hits++
                return diskLoaded
            }
        }

        // Compile miss
        val compiled = WebCssStylesheetCompiler.compileStyleSheet(
            cssText = cssText,
            baseUrl = sourceUrl,
            sourceSha256Hex = shaHex,
            originOrder = originOrder,
            scopeId = scopeId,
            importResolver = importResolver
        )
        cssParseCount++
        putL1(key, compiled, etag, lastModified)
        if (enableDiskPersistence) {
            writeToDiskAtomic(key, compiled, etag, lastModified)
        }
        return compiled
    }

    /**
     * Looks up cached conditional HTTP validators (`ETag`, `Last-Modified`) for [sourceUrl] if present.
     */
    fun getCachedHttpValidators(
        sourceUrl: String,
        originOrder: Int = 0,
        scopeId: String? = null
    ): Pair<String?, String?>? {
        if (sourceUrl.isBlank()) return null
        val key = computeCacheKey(sourceUrl, "", originOrder, scopeId)
        l1Cache[key]?.let { entry ->
            if (entry.etag != null || entry.lastModified != null) {
                return entry.etag to entry.lastModified
            }
        }
        val meta = readMetadataFromDisk(key) ?: return null
        if (meta.etag == null && meta.lastModified == null) return null
        return meta.etag to meta.lastModified
    }

    /**
     * Clears only the L1 in-memory LRU cache (useful to force L2 disk cache validation in tests).
     */
    fun clearMemoryCache() {
        l1Cache.clear()
    }

    /**
     * Resets telemetry counters without deleting cached artifacts.
     */
    fun resetStats() {
        cssParseCount = 0
        l1Hits = 0
        l2Hits = 0
        diskWrites = 0
        evictions = 0
        corruptRejections = 0
    }

    /**
     * Computes the deterministic filesystem-safe cache key for [sourceUrl] / [shaHex].
     */
    fun computeCacheKey(
        sourceUrl: String,
        shaHex: String,
        originOrder: Int = 0,
        scopeId: String? = null
    ): String {
        val normUrl = sourceUrl.trim()
        val identity = if (normUrl.isEmpty() || normUrl == "about:blank" || normUrl.startsWith("inline:")) {
            "inline:$shaHex:$originOrder:${scopeId.orEmpty()}"
        } else {
            "url:$normUrl:$originOrder:${scopeId.orEmpty()}"
        }
        return WebCssEnumSchemaHash.sha256Hex(identity.encodeToByteArray())
    }

    /**
     * Returns the absolute L2 cache directory path `<cacheRoot>/css-bin-v1`.
     */
    fun cacheDirectoryPath(): String? {
        if (!enableDiskPersistence) return null
        val existing = resolvedDirPath
        if (existing != null) return existing
        return try {
            val baseDir = WorkerPlatformServices.createCacheDirectory("GenericUI", "webview-cache")
            baseDir.ensureDirectoryExists()
            val sep = baseDir.fileSeparator
            val rootTrimmed = baseDir.directoryPath.trimEnd('/', '\\')
            val full = "$rootTrimmed${sep}css-bin-v1"
            resolvedDirPath = full
            full
        } catch (t: Throwable) {
            rethrowFatal(t)
            null
        }
    }

    private fun nextAccessSeq(): Long = accessCounter++

    private fun areImportsValid(
        imports: List<WebCompiledImportRef>,
        validator: ((WebCompiledImportRef) -> Boolean)?
    ): Boolean {
        if (imports.isEmpty() || validator == null) return true
        for (imp in imports) {
            if (!validator(imp)) return false
        }
        return true
    }

    private fun putL1(
        key: String,
        sheet: WebCompiledStyleSheet,
        etag: String?,
        lastModified: String?
    ) {
        l1Cache[key] = L1Entry(key, sheet, etag, lastModified, nextAccessSeq())
        while (l1Cache.size > maxL1Entries && maxL1Entries > 0) {
            val eldest = l1Cache.keys.firstOrNull() ?: break
            l1Cache.remove(eldest)
            evictions++
        }
    }

    private fun ensureDiskDirReady(): String? {
        val dir = cacheDirectoryPath() ?: return null
        if (dirPrepared) return dir
        return try {
            SystemKNodeBootstrap.ensureDefaultModulesRegistered()
            if (!KNode.fs.existsSync(dir)) {
                KNode.fs.mkdirSync(dir, KNodeFsMkdirOptions(recursive = true))
            }
            dirPrepared = true
            dir
        } catch (t: Throwable) {
            rethrowFatal(t)
            null
        }
    }

    private fun guicPath(dir: String, key: String): String = joinPath(dir, "$key.guic")
    private fun metaPath(dir: String, key: String): String = joinPath(dir, "$key.meta")

    private fun joinPath(dir: String, fileName: String): String {
        val sep = if (dir.contains('\\')) '\\' else '/'
        return "${dir.trimEnd('/', '\\')}$sep$fileName"
    }

    private fun readMetadataFromDisk(key: String): WebCssCacheMetadata? {
        val dir = ensureDiskDirReady() ?: return null
        val path = metaPath(dir, key)
        return try {
            if (!KNode.fs.existsSync(path)) return null
            val bytes = KNode.fs.readFileSync(path).toByteArray()
            WebCssCacheMetadata.decodeOrNull(bytes)
        } catch (t: Throwable) {
            rethrowFatal(t)
            null
        }
    }

    private fun tryLoadFromDisk(
        key: String,
        expectedShaHex: String,
        importHashValidator: ((WebCompiledImportRef) -> Boolean)?
    ): WebCompiledStyleSheet? {
        val dir = ensureDiskDirReady() ?: return null
        val binFile = guicPath(dir, key)
        val metaFile = metaPath(dir, key)
        return try {
            if (!KNode.fs.existsSync(binFile)) return null
            val binBytes = KNode.fs.readFileSync(binFile).toByteArray()
            val decoded = WebCssBinaryCodec.decodeOrNull(binBytes)
            if (decoded == null) {
                corruptRejections++
                deleteFilesSilently(binFile, metaFile)
                removeTrackedDiskEntry(key)
                return null
            }
            if (decoded.sourceSha256Hex != expectedShaHex) {
                deleteFilesSilently(binFile, metaFile)
                removeTrackedDiskEntry(key)
                return null
            }
            if (!areImportsValid(decoded.imports, importHashValidator)) {
                deleteFilesSilently(binFile, metaFile)
                removeTrackedDiskEntry(key)
                return null
            }
            // Refresh LRU sequence in metadata if present
            val existingMeta = readMetadataFromDisk(key)
            val seq = nextAccessSeq()
            diskAccessSeqByKey[key] = seq
            if (!diskSizesByKey.containsKey(key)) {
                val sz = binBytes.size.toLong()
                diskSizesByKey[key] = sz
                cachedTotalDiskBytes += sz
            }
            val updatedMeta = (existingMeta ?: WebCssCacheMetadata(
                cacheKey = key,
                sourceUrl = decoded.sourceUrl,
                sourceSha256Hex = decoded.sourceSha256Hex,
                imports = decoded.imports,
                binarySizeBytes = binBytes.size.toLong(),
                lastAccessSeq = seq
            )).copy(lastAccessSeq = seq, binarySizeBytes = binBytes.size.toLong())
            writeAtomicFile(metaFile, updatedMeta.encode())
            decoded
        } catch (t: Throwable) {
            rethrowFatal(t)
            corruptRejections++
            deleteFilesSilently(binFile, metaFile)
            removeTrackedDiskEntry(key)
            null
        }
    }

    private fun writeToDiskAtomic(
        key: String,
        sheet: WebCompiledStyleSheet,
        etag: String?,
        lastModified: String?
    ) {
        val dir = ensureDiskDirReady() ?: return
        val binFile = guicPath(dir, key)
        val metaFile = metaPath(dir, key)
        try {
            val encoded = WebCssBinaryCodec.encode(sheet)
            if (!writeAtomicFile(binFile, encoded)) return
            val seq = nextAccessSeq()
            val encodedSize = encoded.size.toLong()
            val meta = WebCssCacheMetadata(
                cacheKey = key,
                sourceUrl = sheet.sourceUrl,
                sourceSha256Hex = sheet.sourceSha256Hex,
                etag = etag,
                lastModified = lastModified,
                imports = sheet.imports,
                binarySizeBytes = encodedSize,
                lastAccessSeq = seq
            )
            writeAtomicFile(metaFile, meta.encode())
            diskWrites++
            val prev = diskSizesByKey.put(key, encodedSize) ?: 0L
            cachedTotalDiskBytes = (cachedTotalDiskBytes - prev + encodedSize).coerceAtLeast(0L)
            diskAccessSeqByKey[key] = seq
            advanceDiskIndexBatch(dir, INCREMENTAL_INDEX_BATCH_SIZE)
            enforceDiskBudget(dir)
        } catch (t: Throwable) {
            rethrowFatal(t)
            println("[GenericUI WebView] Failed CSS cache write '$key': ${t.message}")
        }
    }

    private fun writeAtomicFile(targetPath: String, bytes: ByteArray): Boolean {
        val tmpPath = "$targetPath.tmp"
        return try {
            KNode.fs.writeFileSync(tmpPath, KNodeBuffer.wrap(bytes))
            KNode.fs.renameSync(tmpPath, targetPath)
            true
        } catch (t: Throwable) {
            rethrowFatal(t)
            try {
                if (KNode.fs.existsSync(tmpPath)) KNode.fs.unlinkSync(tmpPath)
            } catch (t2: Throwable) {
                rethrowFatal(t2)
            }
            false
        }
    }

    private fun ensureDiskIndexEnumerated(dir: String) {
        if (diskDirEnumerated) return
        pendingIndexKeys.clear()
        try {
            val files = KNode.fs.readdirSync(dir)
            for (name in files) {
                if (!name.endsWith(".guic")) continue
                val key = name.removeSuffix(".guic")
                if (!diskSizesByKey.containsKey(key)) {
                    pendingIndexKeys.addLast(key)
                }
            }
        } catch (t: Throwable) {
            rethrowFatal(t)
        }
        diskDirEnumerated = true
    }

    private fun advanceDiskIndexBatch(dir: String, batchLimit: Int) {
        if (diskIndexLoaded) return
        ensureDiskIndexEnumerated(dir)
        val limit = if (pendingIndexKeys.size <= IMMEDIATE_INDEX_THRESHOLD) {
            pendingIndexKeys.size
        } else {
            batchLimit.coerceAtLeast(1)
        }
        var processed = 0
        while (processed < limit && pendingIndexKeys.isNotEmpty()) {
            val key = pendingIndexKeys.removeFirst()
            processed++
            if (!diskSizesByKey.containsKey(key)) {
                val gPath = guicPath(dir, key)
                try {
                    if (KNode.fs.existsSync(gPath)) {
                        val sz = KNode.fs.statSync(gPath).size
                        diskSizesByKey[key] = sz
                        cachedTotalDiskBytes += sz
                    }
                } catch (t: Throwable) {
                    rethrowFatal(t)
                }
            }
        }
        if (pendingIndexKeys.isEmpty()) {
            diskIndexLoaded = true
        }
    }

    private fun removeTrackedDiskEntry(key: String) {
        diskSizesByKey.remove(key)?.let { prev ->
            cachedTotalDiskBytes = (cachedTotalDiskBytes - prev).coerceAtLeast(0L)
        }
        diskAccessSeqByKey.remove(key)
    }

    private fun enforceDiskBudget(dir: String) {
        if (maxDiskBytes <= 0L) return
        if (cachedTotalDiskBytes <= maxDiskBytes) return
        try {
            val sortedKeys = diskSizesByKey.keys.sortedBy { k ->
                diskAccessSeqByKey[k]
                    ?: readMetadataFromDisk(k)?.lastAccessSeq?.also { diskAccessSeqByKey[k] = it }
                    ?: 0L
            }
            for (key in sortedKeys) {
                if (cachedTotalDiskBytes <= maxDiskBytes) break
                val size = diskSizesByKey.remove(key) ?: 0L
                diskAccessSeqByKey.remove(key)
                deleteFilesSilently(guicPath(dir, key), metaPath(dir, key))
                cachedTotalDiskBytes = (cachedTotalDiskBytes - size).coerceAtLeast(0L)
                evictions++
            }
        } catch (t: Throwable) {
            rethrowFatal(t)
        }
    }

    private fun deleteFilesSilently(vararg paths: String) {
        for (p in paths) {
            try {
                if (KNode.fs.existsSync(p)) KNode.fs.unlinkSync(p)
            } catch (t: Throwable) {
                rethrowFatal(t)
            }
        }
    }

    private fun rethrowFatal(t: Throwable) {
        if (t is CancellationException || t is Error) throw t
    }
}
