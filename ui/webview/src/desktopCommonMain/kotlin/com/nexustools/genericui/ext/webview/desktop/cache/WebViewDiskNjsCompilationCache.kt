package com.nexustools.genericui.ext.webview.desktop.cache

import com.nexustools.genericui.ext.webview.desktop.engine.WorkerPlatformServices
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewWorkerLauncher
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEs6Preprocessor
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.KNode
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.codecs.ByteOrder
import com.nexustools.knode.codecs.ReadableByteBuffer
import com.nexustools.knode.codecs.WritableByteBuffer
import com.nexustools.knode.model.KNodeFsMkdirOptions
import com.nexustools.knode.runtime.KNodePlatformLock
import com.nexustools.njs.compiler.cache.NjsCodeRelocation
import com.nexustools.njs.compiler.cache.NjsCompilationCache
import com.nexustools.njs.compiler.cache.NjsCompilationCacheKey
import com.nexustools.njs.compiler.cache.NjsJvmClassCacheArtifact
import com.nexustools.njs.compiler.cache.NjsNativeCodeCacheArtifact
import com.nexustools.njs.compiler.cache.NjsRelocationKind
import com.nexustools.njs.compiler.cache.NjsSha256Hasher
import com.nexustools.njs.compiler.cache.NjsSymbolicShapeDescriptor
import kotlin.coroutines.cancellation.CancellationException

/**
 * Two-tier disk-backed [NjsCompilationCache] for desktop WebView worker processes:
 * - **L1**: Bounded in-memory LRU cache (`maxL1Entries`) shared across navigations in the worker.
 * - **L2**: Atomic persistent `.njscjvm` (`njs-jvm-v1/`) and `.njscnat` (`njs-native-v1/<arch>_<abi>/`)
 *   binary storage under `WorkerPlatformServices.createCacheDirectory("GenericUI", "webview-cache")`,
 *   protected by Castagnoli CRC32C checksums, bounded LRU disk eviction (`maxDiskBytes = 256 MiB`),
 *   and `NjsEs6Preprocessor.PREPROCESSOR_VERSION` cache key scoping.
 */
class WebViewDiskNjsCompilationCache(
    customDiskCacheRoot: String? = null,
    private val maxL1Entries: Int = 128,
    private val maxDiskBytes: Long = 256L * 1024L * 1024L,
    private val enableDiskPersistence: Boolean = true,
    private val preprocessorVersion: Int = NjsEs6Preprocessor.PREPROCESSOR_VERSION
) : NjsCompilationCache {

    private companion object {
        private const val JVM_DIR_NAME: String = "njs-jvm-v1"
        private const val NATIVE_DIR_NAME: String = "njs-native-v1"
        private const val MAX_CLASS_COUNT: Int = 65_536
        private const val MAX_ENTRY_BYTES: Int = 64 * 1024 * 1024
        private const val MIN_NJSCJVM_BYTES: Int = 4 + 2 + 2 + 8 + 32 + 2 + 4 + 4
        private const val MIN_NJSCNAT_BYTES: Int = 4 + 2 + 2 + 4 + 4 + 8 + 32 + 4 + 16 + 4 + 4
        private const val IMMEDIATE_INDEX_THRESHOLD: Int = 256
        private const val INCREMENTAL_INDEX_BATCH_SIZE: Int = 8
    }

    private val stateLock = KNodePlatformLock()
    private val l1JvmCache = LinkedHashMap<String, NjsJvmClassCacheArtifact>(32)
    private val l1NativeCache = LinkedHashMap<String, NjsNativeCodeCacheArtifact>(32)
    private val diskAccessSeq = LinkedHashMap<String, Long>()
    private val diskSizesByPath = LinkedHashMap<String, Long>()
    private val pendingIndexPaths = ArrayDeque<String>()
    private var cachedTotalDiskBytes: Long = 0L
    private var diskDirEnumerated: Boolean = false
    internal var diskIndexLoaded: Boolean = false
        private set
    internal val indexedDiskEntryCount: Int
        get() = withLock { diskSizesByPath.size }
    private var accessCounter: Long = 1L
    private var tmpWriteSeq: Long = 1L
    private var resolvedRootPath: String? = customDiskCacheRoot?.takeIf { it.isNotBlank() }
    private var jvmDirPrepared: Boolean = false
    private var lastNativeArchAbiSubdir: String? = null

    /** Number of L1 in-memory cache hits. */
    var l1Hits: Int = 0
        private set

    /** Number of L2 disk cache hits promoted into L1. */
    var l2Hits: Int = 0
        private set

    /** Number of `.njscjvm` / `.njscnat` artifacts atomically written to disk. */
    var diskWrites: Int = 0
        private set

    /** Number of corrupt or version-mismatched artifacts rejected and cleaned up. */
    var corruptRejections: Int = 0
        private set

    /** Number of L1 or L2 entries evicted due to capacity bounds. */
    var evictions: Int = 0
        private set

    override fun getJvmArtifact(key: NjsCompilationCacheKey): NjsJvmClassCacheArtifact? {
        val fileKey = computeFileKey(key)
        val shouldCheckDisk = withLock {
            val l1 = l1JvmCache[fileKey]
            if (l1 != null && l1.sourceSha256Hex == key.sourceSha256Hex) {
                l1JvmCache.remove(fileKey)
                l1JvmCache[fileKey] = l1
                l1Hits++
                return l1
            }
            enableDiskPersistence
        }
        if (!shouldCheckDisk) return null

        val dir = ensureJvmDirReady() ?: return null
        val filePath = joinPath(dir, "$fileKey.njscjvm")
        if (!fileExistsSafe(filePath)) return null

        val bytes = readFileSafe(filePath)
        val decoded = if (bytes != null) decodeJvmArtifactOrNull(bytes) else null
        if (decoded == null || decoded.sourceSha256Hex != key.sourceSha256Hex) {
            deleteFileOnDisk(filePath)
            withLock {
                corruptRejections++
                removeDiskTrackingLocked(filePath)
            }
            return null
        }

        withLock {
            diskAccessSeq[filePath] = nextSeq()
            putL1Jvm(fileKey, decoded)
            l2Hits++
        }
        return decoded
    }

    override fun putJvmArtifact(key: NjsCompilationCacheKey, artifact: NjsJvmClassCacheArtifact) {
        val fileKey = computeFileKey(key)
        val persist = withLock {
            putL1Jvm(fileKey, artifact)
            enableDiskPersistence
        }
        if (!persist) return

        val dir = ensureJvmDirReady() ?: return
        val filePath = joinPath(dir, "$fileKey.njscjvm")
        val encoded = try {
            encodeJvmArtifact(artifact)
        } catch (t: Throwable) {
            rethrowFatal(t)
            println("[GenericUI WebView] Failed to encode JVM cache artifact '$fileKey': ${t.message}")
            return
        }
        val tmpSeq = withLock { tmpWriteSeq++ }
        if (!writeAtomicFile(filePath, encoded, tmpSeq)) return

        withLock {
            diskAccessSeq[filePath] = nextSeq()
            diskWrites++
            recordDiskFileSizeLocked(filePath, encoded.size.toLong())
        }
        syncDiskIndexAndEnforceBudget(advanceIndex = true)
    }

    override fun getNativeArtifact(key: NjsCompilationCacheKey): NjsNativeCodeCacheArtifact? {
        val fileKey = computeFileKey(key)
        val (shouldCheckDisk, preferredSubdir) = withLock {
            val l1 = l1NativeCache[fileKey]
            if (l1 != null && l1.sourceSha256Hex == key.sourceSha256Hex) {
                l1NativeCache.remove(fileKey)
                l1NativeCache[fileKey] = l1
                l1Hits++
                return l1
            }
            enableDiskPersistence to lastNativeArchAbiSubdir
        }
        if (!shouldCheckDisk) return null

        val nativeBaseDir = nativeBaseDirectoryPath() ?: return null
        val (candidateFile, matchedSubdir) = locateNativeArtifactPath(nativeBaseDir, "$fileKey.njscnat", preferredSubdir)
            ?: return null
        if (matchedSubdir != null) {
            withLock { lastNativeArchAbiSubdir = matchedSubdir }
        }

        val bytes = readFileSafe(candidateFile)
        val decoded = if (bytes != null) decodeNativeArtifactOrNull(bytes) else null
        if (decoded == null || decoded.sourceSha256Hex != key.sourceSha256Hex) {
            deleteFileOnDisk(candidateFile)
            withLock {
                corruptRejections++
                removeDiskTrackingLocked(candidateFile)
            }
            return null
        }

        withLock {
            diskAccessSeq[candidateFile] = nextSeq()
            putL1Native(fileKey, decoded)
            l2Hits++
        }
        return decoded
    }

    override fun putNativeArtifact(key: NjsCompilationCacheKey, artifact: NjsNativeCodeCacheArtifact) {
        val fileKey = computeFileKey(key)
        val archAbi = archAbiSubdirName(artifact.cpuArch, artifact.osAbi)
        val persist = withLock {
            putL1Native(fileKey, artifact)
            if (!enableDiskPersistence) {
                false
            } else {
                lastNativeArchAbiSubdir = archAbi
                true
            }
        }
        if (!persist) return

        val dir = ensureNativeArchDirReady(archAbi) ?: return
        val filePath = joinPath(dir, "$fileKey.njscnat")
        val encoded = try {
            encodeNativeArtifact(artifact)
        } catch (t: Throwable) {
            rethrowFatal(t)
            println("[GenericUI WebView] Failed to encode native cache artifact '$fileKey': ${t.message}")
            return
        }
        val tmpSeq = withLock { tmpWriteSeq++ }
        if (!writeAtomicFile(filePath, encoded, tmpSeq)) return

        withLock {
            diskAccessSeq[filePath] = nextSeq()
            diskWrites++
            recordDiskFileSizeLocked(filePath, encoded.size.toLong())
        }
        syncDiskIndexAndEnforceBudget(advanceIndex = true)
    }

    override fun invalidate(key: NjsCompilationCacheKey) {
        val fileKey = computeFileKey(key)
        val (persist, preferredSubdir) = withLock {
            l1JvmCache.remove(fileKey)
            l1NativeCache.remove(fileKey)
            enableDiskPersistence to lastNativeArchAbiSubdir
        }
        if (!persist) return

        val removedPaths = ArrayList<String>(2)
        jvmCacheDirectoryPath()?.let { jDir ->
            val p = joinPath(jDir, "$fileKey.njscjvm")
            deleteFileOnDisk(p)
            removedPaths.add(p)
        }
        nativeBaseDirectoryPath()?.let { nDir ->
            val found = locateNativeArtifactPath(nDir, "$fileKey.njscnat", preferredSubdir)?.first
            if (found != null) {
                deleteFileOnDisk(found)
                removedPaths.add(found)
            }
        }
        if (removedPaths.isNotEmpty()) {
            withLock {
                for (path in removedPaths) {
                    removeDiskTrackingLocked(path)
                }
            }
        }
    }

    override fun clearAll() {
        val persist = withLock {
            l1JvmCache.clear()
            l1NativeCache.clear()
            diskAccessSeq.clear()
            diskSizesByPath.clear()
            pendingIndexPaths.clear()
            cachedTotalDiskBytes = 0L
            diskDirEnumerated = false
            diskIndexLoaded = false
            jvmDirPrepared = false
            enableDiskPersistence
        }
        if (!persist) return

        jvmCacheDirectoryPath()?.let { deleteFilesInDirSafe(it, ".njscjvm") }
        nativeBaseDirectoryPath()?.let { nDir ->
            try {
                SystemKNodeBootstrap.ensureDefaultModulesRegistered()
                if (KNode.fs.existsSync(nDir)) {
                    for (sub in KNode.fs.readdirSync(nDir)) {
                        val subPath = joinPath(nDir, sub)
                        if (isDirSafe(subPath)) {
                            deleteFilesInDirSafe(subPath, ".njscnat")
                        }
                    }
                }
            } catch (t: Throwable) {
                rethrowFatal(t)
                println("[GenericUI WebView] Failed to clear native cache dir '$nDir': ${t.message}")
            }
        }
    }

    /** Clears only the L1 in-memory LRU cache without deleting L2 disk files. */
    fun clearMemoryCache() {
        withLock {
            l1JvmCache.clear()
            l1NativeCache.clear()
        }
    }

    /** Resets telemetry counters without deleting cached artifacts. */
    fun resetStats() {
        withLock {
            l1Hits = 0
            l2Hits = 0
            diskWrites = 0
            corruptRejections = 0
            evictions = 0
        }
    }

    /** Computes the filesystem-safe disk cache key scoped by URL, SHA-256, ABI, and preprocessor version. */
    fun computeFileKey(key: NjsCompilationCacheKey): String {
        val urlHash16 = NjsSha256Hasher.sha256Hex(key.canonicalUrl.trim()).take(16)
        val scopeToken = "${key.inFunction}:${key.isNodeModule}:${key.engineAbiVersion}:pre_v$preprocessorVersion"
        val scopeHash8 = NjsSha256Hasher.sha256Hex(scopeToken).take(8)
        return "${urlHash16}_${key.sourceSha256Hex.take(16)}_$scopeHash8"
    }

    /** Returns the resolved root directory for WebView disk caches. */
    fun cacheRootPath(): String? {
        if (!enableDiskPersistence) return null
        val existing = withLock { resolvedRootPath }
        if (existing != null) return existing
        return try {
            val baseDir = WorkerPlatformServices.createCacheDirectory("GenericUI", "webview-cache")
            baseDir.ensureDirectoryExists()
            val trimmed = baseDir.directoryPath.trimEnd('/', '\\')
            withLock {
                resolvedRootPath ?: trimmed.also { resolvedRootPath = it }
            }
        } catch (t: Throwable) {
            rethrowFatal(t)
            println("[GenericUI WebView] Failed to resolve disk cache directory: ${t.message}")
            null
        }
    }

    /** Returns `<cacheRoot>/njs-jvm-v1`. */
    fun jvmCacheDirectoryPath(): String? {
        val root = cacheRootPath() ?: return null
        return joinPath(root, JVM_DIR_NAME)
    }

    /** Returns `<cacheRoot>/njs-native-v1`. */
    fun nativeBaseDirectoryPath(): String? {
        val root = cacheRootPath() ?: return null
        return joinPath(root, NATIVE_DIR_NAME)
    }

    /** Returns `<cacheRoot>/njs-native-v1/<arch>_<abi>`. */
    fun nativeCacheDirectoryPath(cpuArch: Byte, osAbi: Byte): String? {
        val base = nativeBaseDirectoryPath() ?: return null
        return joinPath(base, archAbiSubdirName(cpuArch, osAbi))
    }

    private fun nextSeq(): Long = accessCounter++

    private fun putL1Jvm(fileKey: String, artifact: NjsJvmClassCacheArtifact) {
        l1JvmCache[fileKey] = artifact
        while (l1JvmCache.size > maxL1Entries && maxL1Entries > 0) {
            val eldest = l1JvmCache.keys.firstOrNull() ?: break
            l1JvmCache.remove(eldest)
            evictions++
        }
    }

    private fun putL1Native(fileKey: String, artifact: NjsNativeCodeCacheArtifact) {
        l1NativeCache[fileKey] = artifact
        while (l1NativeCache.size > maxL1Entries && maxL1Entries > 0) {
            val eldest = l1NativeCache.keys.firstOrNull() ?: break
            l1NativeCache.remove(eldest)
            evictions++
        }
    }

    private fun ensureJvmDirReady(): String? {
        val dir = jvmCacheDirectoryPath() ?: return null
        if (withLock { jvmDirPrepared }) return dir
        return if (ensureDirExists(dir)) {
            withLock { jvmDirPrepared = true }
            dir
        } else {
            null
        }
    }

    private fun ensureNativeArchDirReady(archAbi: String): String? {
        val base = nativeBaseDirectoryPath() ?: return null
        val dir = joinPath(base, archAbi)
        return if (ensureDirExists(dir)) dir else null
    }

    private fun ensureDirExists(dir: String): Boolean {
        return try {
            SystemKNodeBootstrap.ensureDefaultModulesRegistered()
            if (!KNode.fs.existsSync(dir)) {
                KNode.fs.mkdirSync(dir, KNodeFsMkdirOptions(recursive = true))
            }
            true
        } catch (t: Throwable) {
            rethrowFatal(t)
            println("[GenericUI WebView] Failed to prepare cache directory '$dir': ${t.message}")
            false
        }
    }

    private fun locateNativeArtifactPath(
        nativeBaseDir: String,
        fileName: String,
        preferredSubdir: String?
    ): Pair<String, String?>? {
        preferredSubdir?.let { preferred ->
            val candidate = joinPath(joinPath(nativeBaseDir, preferred), fileName)
            if (fileExistsSafe(candidate)) return candidate to null
        }
        return try {
            SystemKNodeBootstrap.ensureDefaultModulesRegistered()
            if (!KNode.fs.existsSync(nativeBaseDir)) return null
            for (entry in KNode.fs.readdirSync(nativeBaseDir)) {
                val subDir = joinPath(nativeBaseDir, entry)
                if (!isDirSafe(subDir)) continue
                val candidate = joinPath(subDir, fileName)
                if (fileExistsSafe(candidate)) {
                    return candidate to entry
                }
            }
            null
        } catch (t: Throwable) {
            rethrowFatal(t)
            println("[GenericUI WebView] Failed scanning native cache dir '$nativeBaseDir': ${t.message}")
            null
        }
    }

    private fun writeAtomicFile(targetPath: String, bytes: ByteArray, tmpSeq: Long): Boolean {
        val pid = try {
            WebViewWorkerLauncher.currentOsProcessId()
        } catch (t: Throwable) {
            rethrowFatal(t)
            0L
        }
        val tmpPath = "$targetPath.$pid.$tmpSeq.tmp"
        return try {
            SystemKNodeBootstrap.ensureDefaultModulesRegistered()
            KNode.fs.writeFileSync(tmpPath, KNodeBuffer.wrap(bytes))
            KNode.fs.renameSync(tmpPath, targetPath)
            true
        } catch (t: Throwable) {
            rethrowFatal(t)
            deleteFileOnDisk(tmpPath)
            println("[GenericUI WebView] Failed atomic cache write '$targetPath': ${t.message}")
            false
        }
    }

    private fun enumerateDiskPathsOutsideLock(): List<String> {
        val discovered = ArrayList<String>()
        try {
            SystemKNodeBootstrap.ensureDefaultModulesRegistered()
            jvmCacheDirectoryPath()?.let { jDir ->
                if (KNode.fs.existsSync(jDir)) {
                    for (name in KNode.fs.readdirSync(jDir)) {
                        if (name.endsWith(".njscjvm")) {
                            discovered.add(joinPath(jDir, name))
                        }
                    }
                }
            }
            nativeBaseDirectoryPath()?.let { nDir ->
                if (KNode.fs.existsSync(nDir)) {
                    for (sub in KNode.fs.readdirSync(nDir)) {
                        val subDir = joinPath(nDir, sub)
                        if (!isDirSafe(subDir)) continue
                        for (name in KNode.fs.readdirSync(subDir)) {
                            if (name.endsWith(".njscnat")) {
                                discovered.add(joinPath(subDir, name))
                            }
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            rethrowFatal(t)
            println("[GenericUI WebView] Failed to enumerate disk cache paths: ${t.message}")
        }
        return discovered
    }

    private fun syncDiskIndexAndEnforceBudget(advanceIndex: Boolean) {
        if (maxDiskBytes <= 0L) return
        val needsEnum = withLock { !diskDirEnumerated && !diskIndexLoaded }
        if (needsEnum) {
            val enumerated = enumerateDiskPathsOutsideLock()
            withLock {
                if (!diskDirEnumerated) {
                    pendingIndexPaths.clear()
                    for (p in enumerated) {
                        if (!diskSizesByPath.containsKey(p)) {
                            pendingIndexPaths.addLast(p)
                        }
                    }
                    diskDirEnumerated = true
                    if (pendingIndexPaths.isEmpty()) {
                        diskIndexLoaded = true
                    }
                }
            }
        }

        if (advanceIndex) {
            val batch = withLock {
                if (diskIndexLoaded) {
                    emptyList()
                } else {
                    val limit = if (pendingIndexPaths.size <= IMMEDIATE_INDEX_THRESHOLD) {
                        pendingIndexPaths.size
                    } else {
                        INCREMENTAL_INDEX_BATCH_SIZE
                    }
                    val collected = ArrayList<String>(limit)
                    while (collected.size < limit && pendingIndexPaths.isNotEmpty()) {
                        collected.add(pendingIndexPaths.removeFirst())
                    }
                    collected
                }
            }
            if (batch.isNotEmpty()) {
                val measured = LinkedHashMap<String, Long>(batch.size)
                for (p in batch) {
                    val sz = fileSizeOrNullSafe(p)
                    if (sz != null) {
                        measured[p] = sz
                    }
                }
                withLock {
                    for ((p, sz) in measured) {
                        if (!diskSizesByPath.containsKey(p)) {
                            diskSizesByPath[p] = sz
                            cachedTotalDiskBytes += sz
                        }
                    }
                    if (pendingIndexPaths.isEmpty()) {
                        diskIndexLoaded = true
                    }
                }
            } else {
                withLock {
                    if (diskDirEnumerated && pendingIndexPaths.isEmpty()) {
                        diskIndexLoaded = true
                    }
                }
            }
        }

        val pathsToEvict = withLock {
            if (cachedTotalDiskBytes <= maxDiskBytes) {
                emptyList()
            } else {
                val sorted = diskSizesByPath.entries
                    .map { (p, sz) -> Triple(p, diskAccessSeq[p] ?: 0L, sz) }
                    .sortedBy { it.second }
                val selected = ArrayList<String>()
                var projectedBytes = cachedTotalDiskBytes
                for ((path, _, sz) in sorted) {
                    if (projectedBytes <= maxDiskBytes) break
                    selected.add(path)
                    projectedBytes = (projectedBytes - sz).coerceAtLeast(0L)
                }
                selected
            }
        }
        if (pathsToEvict.isNotEmpty()) {
            for (path in pathsToEvict) {
                deleteFileOnDisk(path)
            }
            withLock {
                for (path in pathsToEvict) {
                    if (removeDiskTrackingLocked(path)) {
                        evictions++
                    }
                }
            }
        }
    }

    private fun recordDiskFileSizeLocked(path: String, sizeBytes: Long) {
        if (maxDiskBytes <= 0L) return
        val prev = diskSizesByPath.put(path, sizeBytes) ?: 0L
        cachedTotalDiskBytes = (cachedTotalDiskBytes - prev + sizeBytes).coerceAtLeast(0L)
    }

    private fun removeDiskTrackingLocked(path: String): Boolean {
        diskAccessSeq.remove(path)
        val prev = diskSizesByPath.remove(path) ?: return false
        cachedTotalDiskBytes = (cachedTotalDiskBytes - prev).coerceAtLeast(0L)
        return true
    }

    private fun encodeJvmArtifact(artifact: NjsJvmClassCacheArtifact): ByteArray {
        require(artifact.classes.isNotEmpty()) { "NjsJvmClassCacheArtifact must contain at least 1 class" }
        val entryBytes = artifact.entryClassName.encodeToByteArray()
        require(entryBytes.isNotEmpty() && entryBytes.size <= 0xFFFF)
        val shaBytes = hexToBytes32(artifact.sourceSha256Hex)

        val out = WritableByteBuffer(2048, ByteOrder.LITTLE_ENDIAN)
        out.writeByte('N'.code.toByte())
        out.writeByte('J'.code.toByte())
        out.writeByte('V'.code.toByte())
        out.writeByte('M'.code.toByte())
        out.writeShort((artifact.formatVersion and 0xFFFF).toShort())
        out.writeShort((artifact.minJvmClassMajor and 0xFFFF).toShort())
        out.writeLong(artifact.njsRuntimeAbiHash)
        out.writeBytes(shaBytes, 0, 32)
        out.writeShort((entryBytes.size and 0xFFFF).toShort())
        out.writeBytes(entryBytes, 0, entryBytes.size)

        val sortedClasses = artifact.classes.entries.sortedBy { it.key }
        out.writeInt(sortedClasses.size)
        for ((name, bytes) in sortedClasses) {
            val nameBytes = name.encodeToByteArray()
            require(nameBytes.isNotEmpty() && nameBytes.size <= 0xFFFF)
            out.writeShort((nameBytes.size and 0xFFFF).toShort())
            out.writeBytes(nameBytes, 0, nameBytes.size)
            out.writeInt(bytes.size)
            if (bytes.isNotEmpty()) {
                out.writeBytes(bytes, 0, bytes.size)
            }
        }
        val payload = out.toByteArray()
        val crc = NjsSha256Hasher.crc32c(payload, 0, payload.size)
        out.writeInt(crc)
        return out.toByteArray()
    }

    private fun decodeJvmArtifactOrNull(bytes: ByteArray): NjsJvmClassCacheArtifact? {
        if (bytes.size < MIN_NJSCJVM_BYTES) return null
        if (bytes[0] != 'N'.code.toByte() ||
            bytes[1] != 'J'.code.toByte() ||
            bytes[2] != 'V'.code.toByte() ||
            bytes[3] != 'M'.code.toByte()
        ) {
            return null
        }
        return try {
            val payloadEnd = bytes.size - 4
            val reader = ReadableByteBuffer(bytes, ByteOrder.LITTLE_ENDIAN)
            reader.position = payloadEnd
            val expectedCrc = reader.nextInt()
            val actualCrc = NjsSha256Hasher.crc32c(bytes, 0, payloadEnd)
            if (expectedCrc != actualCrc) return null

            reader.position = 4
            val formatVersion = reader.nextShort().toInt() and 0xFFFF
            if (formatVersion != NjsJvmClassCacheArtifact.FORMAT_VERSION) return null
            val minJvmClassMajor = reader.nextShort().toInt() and 0xFFFF
            val njsRuntimeAbiHash = reader.nextLong()
            val shaBytes = reader.nextBytes(32)
            val sourceSha256Hex = NjsSha256Hasher.toHex(shaBytes)

            val entryLen = reader.nextShort().toInt() and 0xFFFF
            if (entryLen <= 0 || reader.position + entryLen > payloadEnd) return null
            val entryClassName = reader.nextString(entryLen, "utf8")
            if (entryClassName.isBlank()) return null

            if (reader.position + 4 > payloadEnd) return null
            val classCount = reader.nextInt()
            if (classCount <= 0 || classCount > MAX_CLASS_COUNT) return null

            val classes = LinkedHashMap<String, ByteArray>(classCount)
            for (i in 0 until classCount) {
                if (reader.position + 2 > payloadEnd) return null
                val nameLen = reader.nextShort().toInt() and 0xFFFF
                if (nameLen <= 0 || reader.position + nameLen > payloadEnd) return null
                val className = reader.nextString(nameLen, "utf8")
                if (className.isBlank()) return null

                if (reader.position + 4 > payloadEnd) return null
                val bytesLen = reader.nextInt()
                if (bytesLen <= 0 || bytesLen > MAX_ENTRY_BYTES || reader.position + bytesLen > payloadEnd) return null
                val classBytes = reader.nextBytes(bytesLen)
                classes[className] = classBytes
            }
            if (reader.position != payloadEnd) return null
            if (!classes.containsKey(entryClassName)) return null

            NjsJvmClassCacheArtifact(
                sourceSha256Hex = sourceSha256Hex,
                entryClassName = entryClassName,
                minJvmClassMajor = minJvmClassMajor,
                njsRuntimeAbiHash = njsRuntimeAbiHash,
                classes = classes,
                crc32c = expectedCrc,
                formatVersion = formatVersion
            )
        } catch (t: Throwable) {
            rethrowFatal(t)
            null
        }
    }

    private fun encodeNativeArtifact(artifact: NjsNativeCodeCacheArtifact): ByteArray {
        val shaBytes = hexToBytes32(artifact.sourceSha256Hex)
        val out = WritableByteBuffer(2048, ByteOrder.LITTLE_ENDIAN)
        out.writeByte('N'.code.toByte())
        out.writeByte('J'.code.toByte())
        out.writeByte('S'.code.toByte())
        out.writeByte('C'.code.toByte())
        out.writeShort((artifact.formatVersion and 0xFFFF).toShort())
        out.writeShort((artifact.flags and 0xFFFF).toShort())
        out.writeByte(artifact.cpuArch)
        out.writeByte(artifact.osAbi)
        out.writeByte(artifact.pointerWidth)
        out.writeByte(0)
        out.writeInt(artifact.requiredCpuFeatures)
        out.writeLong(artifact.njsRuntimeAbiHash)
        out.writeBytes(shaBytes, 0, 32)
        out.writeInt(artifact.unitCount)

        writeByteArrayBlock(out, artifact.ignitionSectionBytes)
        writeByteArrayBlock(out, artifact.feedbackSectionBytes)
        writeByteArrayBlock(out, artifact.nativeSectionBytes)

        out.writeInt(artifact.symbolicShapes.size)
        for (shape in artifact.symbolicShapes) {
            out.writeInt(shape.symbolicShapeId)
            writeNullableString(out, shape.prototypeKind)
            out.writeInt(shape.propertyNames.size)
            for (prop in shape.propertyNames) {
                writeString(out, prop)
            }
        }

        out.writeInt(artifact.relocations.size)
        for (reloc in artifact.relocations) {
            out.writeInt(reloc.codeOffset)
            out.writeByte(reloc.kind.code.toByte())
            out.writeInt(reloc.symbolId)
            out.writeLong(reloc.addend)
        }

        val rawPayload = artifact.rawPayload
        if (rawPayload == null) {
            out.writeInt(-1)
        } else {
            out.writeInt(rawPayload.size)
            if (rawPayload.isNotEmpty()) out.writeBytes(rawPayload, 0, rawPayload.size)
        }
        out.writeInt(artifact.crc32c)

        val payload = out.toByteArray()
        val crc = NjsSha256Hasher.crc32c(payload, 0, payload.size)
        out.writeInt(crc)
        return out.toByteArray()
    }

    private fun decodeNativeArtifactOrNull(bytes: ByteArray): NjsNativeCodeCacheArtifact? {
        if (bytes.size < MIN_NJSCNAT_BYTES) return null
        if (bytes[0] != 'N'.code.toByte() ||
            bytes[1] != 'J'.code.toByte() ||
            bytes[2] != 'S'.code.toByte() ||
            bytes[3] != 'C'.code.toByte()
        ) {
            return null
        }
        return try {
            val payloadEnd = bytes.size - 4
            val reader = ReadableByteBuffer(bytes, ByteOrder.LITTLE_ENDIAN)
            reader.position = payloadEnd
            val expectedCrc = reader.nextInt()
            val actualCrc = NjsSha256Hasher.crc32c(bytes, 0, payloadEnd)
            if (expectedCrc != actualCrc) return null

            reader.position = 4
            val formatVersion = reader.nextShort().toInt() and 0xFFFF
            if (formatVersion != NjsNativeCodeCacheArtifact.FORMAT_VERSION) return null
            val flags = reader.nextShort().toInt() and 0xFFFF
            val cpuArch = reader.nextByte()
            val osAbi = reader.nextByte()
            val pointerWidth = reader.nextByte()
            reader.nextByte() // reserved
            val requiredCpuFeatures = reader.nextInt()
            val njsRuntimeAbiHash = reader.nextLong()
            val shaBytes = reader.nextBytes(32)
            val sourceSha256Hex = NjsSha256Hasher.toHex(shaBytes)
            val unitCount = reader.nextInt()

            val ignitionBytes = readByteArrayBlock(reader, payloadEnd) ?: return null
            val feedbackBytes = readByteArrayBlock(reader, payloadEnd) ?: return null
            val nativeBytes = readByteArrayBlock(reader, payloadEnd) ?: return null

            if (reader.position + 4 > payloadEnd) return null
            val shapeCount = reader.nextInt()
            if (shapeCount < 0 || shapeCount > MAX_CLASS_COUNT) return null
            val shapes = ArrayList<NjsSymbolicShapeDescriptor>(shapeCount)
            for (i in 0 until shapeCount) {
                if (reader.position + 4 > payloadEnd) return null
                val shapeId = reader.nextInt()
                val protoKind = readNullableString(reader, payloadEnd)
                if (reader.position + 4 > payloadEnd) return null
                val propCount = reader.nextInt()
                if (propCount < 0 || propCount > 10_000) return null
                val props = ArrayList<String>(propCount)
                for (j in 0 until propCount) {
                    props.add(readString(reader, payloadEnd))
                }
                shapes.add(NjsSymbolicShapeDescriptor(shapeId, props, protoKind))
            }

            if (reader.position + 4 > payloadEnd) return null
            val relocCount = reader.nextInt()
            if (relocCount < 0 || relocCount > 1_000_000) return null
            val relocs = ArrayList<NjsCodeRelocation>(relocCount)
            for (i in 0 until relocCount) {
                if (reader.position + 17 > payloadEnd) return null
                val codeOffset = reader.nextInt()
                val kindCode = reader.nextByte().toInt() and 0xFF
                val kind = NjsRelocationKind.fromCode(kindCode) ?: return null
                val symbolId = reader.nextInt()
                val addend = reader.nextLong()
                relocs.add(NjsCodeRelocation(codeOffset, kind, symbolId, addend))
            }

            if (reader.position + 4 > payloadEnd) return null
            val rawLen = reader.nextInt()
            val rawPayload = when {
                rawLen == -1 -> null
                rawLen < 0 || rawLen > MAX_ENTRY_BYTES || reader.position + rawLen > payloadEnd -> return null
                rawLen == 0 -> ByteArray(0)
                else -> reader.nextBytes(rawLen)
            }
            if (reader.position + 4 > payloadEnd) return null
            val artifactCrc32c = reader.nextInt()
            if (reader.position != payloadEnd) return null

            NjsNativeCodeCacheArtifact(
                sourceSha256Hex = sourceSha256Hex,
                cpuArch = cpuArch,
                osAbi = osAbi,
                pointerWidth = pointerWidth,
                requiredCpuFeatures = requiredCpuFeatures,
                njsRuntimeAbiHash = njsRuntimeAbiHash,
                formatVersion = formatVersion,
                flags = flags,
                unitCount = unitCount,
                ignitionSectionBytes = ignitionBytes,
                feedbackSectionBytes = feedbackBytes,
                nativeSectionBytes = nativeBytes,
                symbolicShapes = shapes,
                relocations = relocs,
                rawPayload = rawPayload,
                crc32c = artifactCrc32c
            )
        } catch (t: Throwable) {
            rethrowFatal(t)
            null
        }
    }

    private fun writeByteArrayBlock(out: WritableByteBuffer, bytes: ByteArray) {
        out.writeInt(bytes.size)
        if (bytes.isNotEmpty()) out.writeBytes(bytes, 0, bytes.size)
    }

    private fun readByteArrayBlock(reader: ReadableByteBuffer, limit: Int): ByteArray? {
        if (reader.position + 4 > limit) return null
        val len = reader.nextInt()
        if (len < 0 || len > MAX_ENTRY_BYTES || reader.position + len > limit) return null
        return if (len == 0) ByteArray(0) else reader.nextBytes(len)
    }

    private fun writeString(out: WritableByteBuffer, value: String) {
        val bytes = value.encodeToByteArray()
        out.writeInt(bytes.size)
        if (bytes.isNotEmpty()) out.writeBytes(bytes, 0, bytes.size)
    }

    private fun writeNullableString(out: WritableByteBuffer, value: String?) {
        if (value == null) {
            out.writeInt(-1)
        } else {
            writeString(out, value)
        }
    }

    private fun readString(reader: ReadableByteBuffer, limit: Int): String {
        if (reader.position + 4 > limit) throw IllegalStateException("Truncated string length")
        val len = reader.nextInt()
        if (len < 0 || len > MAX_ENTRY_BYTES || reader.position + len > limit) {
            throw IllegalStateException("Invalid string length: $len")
        }
        return if (len == 0) "" else reader.nextString(len, "utf8")
    }

    private fun readNullableString(reader: ReadableByteBuffer, limit: Int): String? {
        if (reader.position + 4 > limit) throw IllegalStateException("Truncated nullable string length")
        val len = reader.nextInt()
        if (len == -1) return null
        if (len < 0 || len > MAX_ENTRY_BYTES || reader.position + len > limit) {
            throw IllegalStateException("Invalid nullable string length: $len")
        }
        return if (len == 0) "" else reader.nextString(len, "utf8")
    }

    private fun archAbiSubdirName(cpuArch: Byte, osAbi: Byte): String {
        val archLabel = when (cpuArch.toInt()) {
            1 -> "x86_64"
            2 -> "arm64"
            else -> "arch${cpuArch.toInt() and 0xFF}"
        }
        val abiLabel = when (osAbi.toInt()) {
            1 -> "win64"
            2 -> "sysv_linux"
            3 -> "darwin_arm64"
            4 -> "darwin_x64"
            else -> "abi${osAbi.toInt() and 0xFF}"
        }
        return "${archLabel}_$abiLabel"
    }

    private fun hexToBytes32(hex: String): ByteArray {
        require(hex.length == 64) { "Expected 64-char SHA-256 hex string" }
        val out = ByteArray(32)
        for (i in 0 until 32) {
            val hi = hexDigit(hex[i * 2])
            val lo = hexDigit(hex[i * 2 + 1])
            require(hi >= 0 && lo >= 0) { "Invalid hex character" }
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    private fun hexDigit(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }

    private fun joinPath(dir: String, child: String): String {
        val sep = if (dir.contains('\\')) '\\' else '/'
        return "${dir.trimEnd('/', '\\')}$sep$child"
    }

    private fun rethrowFatal(t: Throwable) {
        if (t is CancellationException || t is Error) throw t
    }

    private fun fileExistsSafe(path: String): Boolean {
        return try {
            SystemKNodeBootstrap.ensureDefaultModulesRegistered()
            KNode.fs.existsSync(path)
        } catch (t: Throwable) {
            rethrowFatal(t)
            false
        }
    }

    private fun isDirSafe(path: String): Boolean {
        return try {
            KNode.fs.existsSync(path) && KNode.fs.statSync(path).isDirectory
        } catch (t: Throwable) {
            rethrowFatal(t)
            false
        }
    }

    private fun fileSizeOrNullSafe(path: String): Long? {
        return try {
            SystemKNodeBootstrap.ensureDefaultModulesRegistered()
            if (!KNode.fs.existsSync(path)) return null
            KNode.fs.statSync(path).size
        } catch (t: Throwable) {
            rethrowFatal(t)
            null
        }
    }

    private fun readFileSafe(path: String): ByteArray? {
        return try {
            SystemKNodeBootstrap.ensureDefaultModulesRegistered()
            if (!KNode.fs.existsSync(path)) return null
            KNode.fs.readFileSync(path).toByteArray()
        } catch (t: Throwable) {
            rethrowFatal(t)
            null
        }
    }

    private fun deleteFileOnDisk(path: String) {
        try {
            SystemKNodeBootstrap.ensureDefaultModulesRegistered()
            if (KNode.fs.existsSync(path)) {
                KNode.fs.unlinkSync(path)
            }
        } catch (t: Throwable) {
            rethrowFatal(t)
        }
    }

    private fun deleteFilesInDirSafe(dir: String, suffix: String) {
        try {
            SystemKNodeBootstrap.ensureDefaultModulesRegistered()
            if (!KNode.fs.existsSync(dir)) return
            for (name in KNode.fs.readdirSync(dir)) {
                if (name.endsWith(suffix)) {
                    deleteFileOnDisk(joinPath(dir, name))
                }
            }
        } catch (t: Throwable) {
            rethrowFatal(t)
            println("[GenericUI WebView] Failed to clean cache dir '$dir': ${t.message}")
        }
    }

    private inline fun <T> withLock(block: () -> T): T {
        return stateLock.withLock(block)
    }
}
