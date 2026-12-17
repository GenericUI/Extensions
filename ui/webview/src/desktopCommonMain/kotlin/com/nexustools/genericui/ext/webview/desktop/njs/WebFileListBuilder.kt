package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.component.dialog.FileOpenDialog
import com.nexustools.genericui.component.dialog.FileTypeFilter
import com.nexustools.genericui.component.dialog.SelectedFile
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewHostUiBridge
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.KNode
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.njs.runtime.AbstractArray
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Or
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Uint8Array
import com.nexustools.njs.runtime.Undefined
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlin.coroutines.cancellation.CancellationException

/**
 * Builds W3C `File` (`Blob` subclass) and `FileList` NJS objects, decodes IPC file-chooser
 * payloads into live `FileList` wrappers, and handles host-side `genericui.core.filechooser`
 * requests by opening [FileOpenDialog] when an interactive UI loop is active.
 */
object WebFileListBuilder {

    const val PLUGIN_ID: String = "genericui.core.filechooser"
    const val CMD_OPEN: String = "open"

    fun installConstructors(jsGlobal: Global) {
        val blobCtor = ensureBlobConstructor(jsGlobal)

        val fileCtor = object : AbstractFunction(jsGlobal) {
            init {
                (prototype() as? GenericObject)?.let { proto ->
                    proto.setPrototypeOf(blobCtor.prototype())
                    setToStringTag(jsGlobal, proto, "File")
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)

            override fun construct(vararg params: BaseObject): BaseObject {
                if (params.size < 2) {
                    throw JSError.JavaException(
                        "TypeError",
                        "Failed to construct 'File': 2 arguments required, but only ${params.size} present."
                    )
                }
                val bytes = collectPartsBytes(params.getOrNull(0))
                val fileName = params[1].toString()
                val opts = params.getOrNull(2)?.takeIf { it !== Undefined && it !== Null }
                val mime = opts?.get("type", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }
                    ?.toString()
                    ?.lowercase()
                    .orEmpty()
                val lastMod = opts?.get("lastModified", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }
                    ?.toDouble()
                    ?.takeIf { it.isFinite() }
                    ?: 0.0
                val relPath = opts?.get("webkitRelativePath", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }
                    ?.toString()
                    .orEmpty()
                return buildFileInstance(
                    jsGlobal = jsGlobal,
                    fileCtor = this,
                    blobCtor = blobCtor,
                    name = fileName,
                    bytes = bytes,
                    explicitSize = bytes.size.toLong(),
                    mimeType = mime,
                    lastModified = lastMod,
                    webkitRelativePath = relPath,
                    backingPath = null
                )
            }

            override fun name(): String = "File"
        }

        val fileListCtor = object : AbstractFunction(jsGlobal) {
            init {
                (prototype() as? GenericObject)?.let { proto ->
                    setToStringTag(jsGlobal, proto, "FileList")
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor")

            override fun construct(vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor")

            override fun name(): String = "FileList"
        }

        jsGlobal.setHidden("File", fileCtor)
        jsGlobal.setHidden("FileList", fileListCtor)
        (jsGlobal.get("window", Scopable.OR_NULL) as? GenericObject)?.let { win ->
            win.setHidden("File", fileCtor)
            win.setHidden("FileList", fileListCtor)
        }
    }

    fun handleHostFileChooserRequest(command: String, payload: BinaryValue?): BinaryValue? {
        if (command != CMD_OPEN) return null
        if (!WebViewHostUiBridge.isUiLoopActive()) {
            return BinaryValue.ofArray(emptyList())
        }
        val dialog = buildDialog(payload)
        val selectedFiles: List<SelectedFile> = if (WebViewHostUiBridge.isOnUiThread()) {
            showDialogSync(dialog)
        } else {
            val deferred = scheduleDialogOnUi(dialog)
            runBlocking { deferred.await() }
        }
        return encodeSelectedFiles(selectedFiles)
    }

    suspend fun handleHostFileChooserRequestSuspend(command: String, payload: BinaryValue?): BinaryValue? {
        if (command != CMD_OPEN) return null
        if (!WebViewHostUiBridge.isUiLoopActive()) {
            return BinaryValue.ofArray(emptyList())
        }
        val dialog = buildDialog(payload)
        val selectedFiles: List<SelectedFile> = if (WebViewHostUiBridge.isOnUiThread()) {
            showDialogSync(dialog)
        } else {
            scheduleDialogOnUi(dialog).await()
        }
        return encodeSelectedFiles(selectedFiles)
    }

    private fun buildDialog(payload: BinaryValue?): FileOpenDialog {
        val accept = payload?.get("accept")?.asString().orEmpty()
        val multiple = payload?.get("multiple")?.asBoolean(false) ?: false
        val title = payload?.get("title")?.asString()?.takeIf { it.isNotBlank() }
            ?: if (multiple) "Select Files" else "Select File"
        val filters = parseAcceptToFilters(accept)
        return FileOpenDialog(
            title = title,
            allowMultiple = multiple,
            filters = filters
        )
    }

    private fun showDialogSync(dialog: FileOpenDialog): List<SelectedFile> {
        var syncResult: List<SelectedFile> = emptyList()
        dialog.show(
            onSelected = { files -> syncResult = files },
            onCancelled = { syncResult = emptyList() }
        )
        return syncResult
    }

    private fun scheduleDialogOnUi(dialog: FileOpenDialog): CompletableDeferred<List<SelectedFile>> {
        val deferred = CompletableDeferred<List<SelectedFile>>()
        WebViewHostUiBridge.postToUi(requireUiLoop = true, forceAsync = false) {
            try {
                dialog.show(
                    onSelected = { files -> deferred.complete(files) },
                    onCancelled = { deferred.complete(emptyList()) }
                )
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) {
                    deferred.completeExceptionally(t)
                    throw t
                }
                println("[GenericUI WebView] FileOpenDialog failed: ${t.message}")
                deferred.complete(emptyList())
            }
        }
        return deferred
    }

    private fun encodeSelectedFiles(selectedFiles: List<SelectedFile>): BinaryValue {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val outItems = selectedFiles.map { sf ->
            val path = sf.pathOrUri
            val stats = try {
                if (path.isNotBlank() && KNode.fs.existsSync(path)) KNode.fs.statSync(path) else null
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                null
            }
            val size = stats?.size ?: sf.sizeBytes
            val lastMod = stats?.mtimeMs?.toLong() ?: 0L
            val mime = sf.mimeType?.takeIf { it.isNotBlank() }
                ?: DataUrlCodec.guessMimeType(sf.name)
            BinaryValue.ofObject(
                mapOf(
                    "path" to BinaryValue.ofString(path),
                    "name" to BinaryValue.ofString(sf.name),
                    "size" to BinaryValue.ofLong(size),
                    "lastModified" to BinaryValue.ofLong(lastMod),
                    "mimeType" to BinaryValue.ofString(mime)
                )
            )
        }
        return BinaryValue.ofArray(outItems)
    }

    fun createEmptyFileList(jsGlobal: Global): GenericObject =
        createFileListFromFiles(jsGlobal, emptyList())

    fun createFileListFromPayload(jsGlobal: Global, payload: BinaryValue?): GenericObject {
        if (payload == null || payload.isNull) {
            return createEmptyFileList(jsGlobal)
        }
        val items = when {
            payload.isArray -> payload.arrayElements
            payload.isObject || payload.isMap -> payload["files"]?.arrayElements.orEmpty()
            else -> emptyList()
        }
        val files = ArrayList<GenericObject>(items.size)
        for (item in items) {
            if (!item.isObject && !item.isMap) continue
            val path = item["path"]?.asString().orEmpty()
            val name = item["name"]?.asString()?.takeIf { it.isNotEmpty() }
                ?: path.substringAfterLast('/').substringAfterLast('\\')
            val mime = item["mimeType"]?.asString()
                ?: item["type"]?.asString()
                ?: DataUrlCodec.guessMimeType(name)
            val lastMod = item["lastModified"]?.asDouble(0.0) ?: 0.0
            val relPath = item["webkitRelativePath"]?.asString().orEmpty()
            val inlineBytes = item["bytes"]?.bytesOrNull()
            val explicitSize = item["size"]?.asLong(-1L)?.takeIf { it >= 0L }
            val loadedBytes = inlineBytes ?: readLocalBytesOrNull(path)
            val effectiveBytes = loadedBytes ?: ByteArray(0)
            val sizeVal = explicitSize ?: effectiveBytes.size.toLong()
            files.add(
                createFileObject(
                    jsGlobal = jsGlobal,
                    name = name,
                    bytes = effectiveBytes,
                    mimeType = mime,
                    lastModified = lastMod,
                    webkitRelativePath = relPath,
                    explicitSize = sizeVal,
                    backingPath = path.takeIf { it.isNotEmpty() && loadedBytes == null }
                )
            )
        }
        return createFileListFromFiles(jsGlobal, files)
    }

    fun createFileObject(
        jsGlobal: Global,
        name: String,
        bytes: ByteArray,
        mimeType: String = "",
        lastModified: Double = 0.0,
        webkitRelativePath: String = "",
        explicitSize: Long = bytes.size.toLong(),
        backingPath: String? = null
    ): GenericObject {
        val blobCtor = ensureBlobConstructor(jsGlobal)
        val fileCtor = (jsGlobal.get("File", Scopable.OR_NULL) as? BaseFunction) ?: run {
            installConstructors(jsGlobal)
            jsGlobal.get("File", Scopable.OR_NULL) as BaseFunction
        }
        return buildFileInstance(
            jsGlobal = jsGlobal,
            fileCtor = fileCtor,
            blobCtor = blobCtor,
            name = name,
            bytes = bytes,
            explicitSize = explicitSize,
            mimeType = mimeType.lowercase(),
            lastModified = lastModified,
            webkitRelativePath = webkitRelativePath,
            backingPath = backingPath
        )
    }

    fun createFileListFromFiles(jsGlobal: Global, files: List<GenericObject>): GenericObject {
        val listCtor = (jsGlobal.get("FileList", Scopable.OR_NULL) as? BaseFunction) ?: run {
            installConstructors(jsGlobal)
            jsGlobal.get("FileList", Scopable.OR_NULL) as BaseFunction
        }
        val snapshot = files.toList()
        val obj = object : GenericObject(listCtor.prototype(), jsGlobal) {
            init {
                setHidden("__isFileList", jsGlobal.wrap(true))
                setHidden("item", fn(jsGlobal, "item") { _, p ->
                    val idx = p.getOrNull(0)?.toInt() ?: -1
                    if (idx in snapshot.indices) snapshot[idx] else Null
                })
                set(jsGlobal.Symbol.iteratorSymbol, fn(jsGlobal, "[Symbol.iterator]") { _, _ ->
                    NjsEs6Polyfills.createJsIterator(jsGlobal, snapshot)
                })
            }

            override fun get(key: String, _this: BaseObject, or: Or<out BaseObject?>): BaseObject? {
                if (key == "length") return jsGlobal.wrap(snapshot.size.toDouble())
                val idx = key.toIntOrNull()
                if (idx != null) return if (idx in snapshot.indices) snapshot[idx] else Undefined
                return super.get(key, _this, or)
            }

            override fun get(index: Int, _this: BaseObject, or: Or<out BaseObject?>): BaseObject? =
                if (index in snapshot.indices) snapshot[index] else Undefined
        }
        return obj
    }

    fun isFileList(jsObj: BaseObject?): Boolean {
        if (jsObj == null || jsObj === Null || jsObj === Undefined) return false
        if (jsObj.get("__isFileList", Scopable.OR_NULL)?.toBool() == true) return true
        val flProto = (jsObj.get("constructor", Scopable.OR_NULL) as? BaseFunction)?.let { ctor ->
            ctor.name() == "FileList"
        } ?: false
        return flProto
    }

    fun unwrapFileList(jsObj: BaseObject?): List<GenericObject> {
        if (jsObj == null || jsObj === Null || jsObj === Undefined) return emptyList()
        val len = jsObj.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 0
        if (len <= 0) return emptyList()
        val out = ArrayList<GenericObject>(len)
        for (i in 0 until len) {
            val item = if (jsObj is AbstractArray<*>) {
                jsObj.get(i, Scopable.OR_NULL)
            } else {
                jsObj.get(i, jsObj, Scopable.OR_NULL)
            }
            if (item is GenericObject) out.add(item)
        }
        return out
    }

    private fun ensureBlobConstructor(jsGlobal: Global): BaseFunction {
        val existing = jsGlobal.get("Blob", Scopable.OR_NULL) as? BaseFunction
        if (existing != null) return existing
        val ctor = object : AbstractFunction(jsGlobal) {
            init {
                (prototype() as? GenericObject)?.let { setToStringTag(jsGlobal, it, "Blob") }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)

            override fun construct(vararg params: BaseObject): BaseObject {
                val bytes = collectPartsBytes(params.getOrNull(0))
                val mime = params.getOrNull(1)?.get("type", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }
                    ?.toString()
                    ?.lowercase()
                    .orEmpty()
                return buildBlobInstance(jsGlobal, this, bytes, mime)
            }

            override fun name(): String = "Blob"
        }
        jsGlobal.setHidden("Blob", ctor)
        (jsGlobal.get("window", Scopable.OR_NULL) as? GenericObject)?.setHidden("Blob", ctor)
        return ctor
    }

    private fun buildBlobInstance(
        jsGlobal: Global,
        ctor: BaseFunction,
        bytes: ByteArray,
        mimeType: String
    ): GenericObject {
        val rawUint8Ctor = jsGlobal.get("Uint8Array", Scopable.OR_NULL) as? Uint8Array
        val inst = GenericObject(ctor.prototype(), jsGlobal)
        inst.setHidden("__bytes", Uint8Array.Instance(jsGlobal, rawUint8Ctor, bytes))
        inst.defineProperty("size", fn(jsGlobal, "get_size") { _, _ ->
            jsGlobal.wrap(bytes.size.toDouble())
        }, jsGlobal.NOOP)
        inst.defineProperty("type", fn(jsGlobal, "get_type") { _, _ ->
            jsGlobal.wrap(mimeType)
        }, jsGlobal.NOOP)
        inst.setHidden("text", fn(jsGlobal, "text") { _, _ ->
            resolvedPromise(jsGlobal, jsGlobal.wrap(bytes.decodeToString()))
        })
        inst.setHidden("arrayBuffer", fn(jsGlobal, "arrayBuffer") { _, _ ->
            resolvedPromise(jsGlobal, createArrayBufferFromBytes(jsGlobal, bytes))
        })
        inst.setHidden("slice", fn(jsGlobal, "slice") { _, a ->
            val start = (a.getOrNull(0)?.toInt() ?: 0).let { if (it < 0) bytes.size + it else it }.coerceIn(0, bytes.size)
            val end = (a.getOrNull(1)?.takeIf { it !== Undefined }?.toInt() ?: bytes.size)
                .let { if (it < 0) bytes.size + it else it }.coerceIn(start, bytes.size)
            val contentType = a.getOrNull(2)?.takeIf { it !== Undefined }?.toString()?.lowercase() ?: mimeType
            val blobCtor = ensureBlobConstructor(jsGlobal)
            buildBlobInstance(jsGlobal, blobCtor, bytes.copyOfRange(start, end), contentType)
        })
        return inst
    }

    private fun buildFileInstance(
        jsGlobal: Global,
        fileCtor: BaseFunction,
        blobCtor: BaseFunction,
        name: String,
        bytes: ByteArray,
        explicitSize: Long,
        mimeType: String,
        lastModified: Double,
        webkitRelativePath: String,
        backingPath: String?
    ): GenericObject {
        val rawUint8Ctor = jsGlobal.get("Uint8Array", Scopable.OR_NULL) as? Uint8Array
        var cachedBytes: ByteArray = bytes
        var bytesLoaded = (backingPath == null)

        fun resolveBytes(): ByteArray {
            if (!bytesLoaded && backingPath != null) {
                bytesLoaded = true
                readLocalBytesOrNull(backingPath)?.let { cachedBytes = it }
            }
            return cachedBytes
        }

        val inst = GenericObject(fileCtor.prototype(), jsGlobal)
        inst.setHidden("__bytes", Uint8Array.Instance(jsGlobal, rawUint8Ctor, cachedBytes))
        inst.defineProperty("name", fn(jsGlobal, "get_name") { _, _ -> jsGlobal.wrap(name) }, jsGlobal.NOOP)
        inst.defineProperty("lastModified", fn(jsGlobal, "get_lastModified") { _, _ -> jsGlobal.wrap(lastModified) }, jsGlobal.NOOP)
        inst.defineProperty("webkitRelativePath", fn(jsGlobal, "get_webkitRelativePath") { _, _ -> jsGlobal.wrap(webkitRelativePath) }, jsGlobal.NOOP)
        inst.defineProperty("size", fn(jsGlobal, "get_size") { _, _ ->
            val sz = if (bytesLoaded) cachedBytes.size.toLong() else explicitSize
            jsGlobal.wrap(sz.toDouble())
        }, jsGlobal.NOOP)
        inst.defineProperty("type", fn(jsGlobal, "get_type") { _, _ -> jsGlobal.wrap(mimeType) }, jsGlobal.NOOP)
        inst.setHidden("text", fn(jsGlobal, "text") { _, _ ->
            val data = resolveBytes()
            resolvedPromise(jsGlobal, jsGlobal.wrap(data.decodeToString()))
        })
        inst.setHidden("arrayBuffer", fn(jsGlobal, "arrayBuffer") { _, _ ->
            val data = resolveBytes()
            resolvedPromise(jsGlobal, createArrayBufferFromBytes(jsGlobal, data))
        })
        inst.setHidden("slice", fn(jsGlobal, "slice") { _, a ->
            val data = resolveBytes()
            val start = (a.getOrNull(0)?.toInt() ?: 0).let { if (it < 0) data.size + it else it }.coerceIn(0, data.size)
            val end = (a.getOrNull(1)?.takeIf { it !== Undefined }?.toInt() ?: data.size)
                .let { if (it < 0) data.size + it else it }.coerceIn(start, data.size)
            val contentType = a.getOrNull(2)?.takeIf { it !== Undefined }?.toString()?.lowercase() ?: mimeType
            buildBlobInstance(jsGlobal, blobCtor, data.copyOfRange(start, end), contentType)
        })
        return inst
    }

    private fun collectPartsBytes(partsArg: BaseObject?): ByteArray {
        if (partsArg == null || partsArg === Undefined || partsArg === Null) return ByteArray(0)
        val len = partsArg.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt()
            ?: return ByteArray(0)
        val out = ArrayList<Byte>()
        for (i in 0 until len) {
            val part = if (partsArg is AbstractArray<*>) {
                partsArg.get(i, Scopable.OR_NULL) ?: Undefined
            } else {
                partsArg.get(i, partsArg, Scopable.OR_NULL) ?: Undefined
            }
            val partBytes = extractPartBytes(part)
            for (b in partBytes) out.add(b)
        }
        return out.toByteArray()
    }

    private fun extractPartBytes(part: BaseObject): ByteArray {
        if (part is Uint8Array.Instance) {
            return part.arrayStorage ?: ByteArray(0)
        }
        val hiddenBytes = part.get("__bytes", Scopable.OR_NULL)
        if (hiddenBytes is Uint8Array.Instance) {
            return hiddenBytes.arrayStorage ?: ByteArray(0)
        }
        return part.toString().encodeToByteArray()
    }

    private fun createArrayBufferFromBytes(jsGlobal: Global, bytes: ByteArray): BaseObject {
        val abCtor = jsGlobal.get("ArrayBuffer", Scopable.OR_NULL) as? BaseFunction
        val ab = abCtor?.construct(jsGlobal.wrap(bytes.size.toDouble()))
        if (ab != null) {
            val u8 = ab.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance
            val target = u8?.arrayStorage
            if (target != null && target.size >= bytes.size) {
                bytes.copyInto(target)
            }
            return ab
        }
        val rawUint8Ctor = jsGlobal.get("Uint8Array", Scopable.OR_NULL) as? Uint8Array
        return GenericObject(jsGlobal).apply {
            setHidden("byteLength", jsGlobal.wrap(bytes.size.toDouble()))
            setHidden("__bytes", Uint8Array.Instance(jsGlobal, rawUint8Ctor, bytes))
        }
    }

    private fun resolvedPromise(jsGlobal: Global, value: BaseObject): JSPromise.Instance {
        val p = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
        p.resolve(value)
        return p
    }

    private fun readLocalBytesOrNull(localPath: String): ByteArray? {
        if (localPath.isBlank()) return null
        return try {
            SystemKNodeBootstrap.ensureDefaultModulesRegistered()
            val fs = KNode.fs
            if (!fs.existsSync(localPath)) return null
            if (fs.statSync(localPath).isDirectory) return null
            fs.readFileSync(localPath).toByteArray()
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            println("[GenericUI WebView] File read error '$localPath': ${t.message}")
            null
        }
    }

    private fun parseAcceptToFilters(accept: String): List<FileTypeFilter> {
        val rawTokens = accept.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (rawTokens.isEmpty()) return emptyList()
        val extensions = ArrayList<String>()
        val mimeTypes = ArrayList<String>()
        for (tok in rawTokens) {
            when {
                tok.startsWith(".") -> extensions.add(tok.trimStart('.').lowercase())
                tok.contains('/') -> mimeTypes.add(tok.lowercase())
                else -> extensions.add(tok.lowercase())
            }
        }
        if (extensions.isEmpty() && mimeTypes.isEmpty()) return emptyList()
        return listOf(
            FileTypeFilter(
                description = "Accepted Files (${rawTokens.joinToString(", ")})",
                extensions = extensions,
                mimeTypes = mimeTypes
            )
        )
    }

    private fun setToStringTag(jsGlobal: Global, proto: GenericObject, tag: String) {
        val symTag = jsGlobal.Symbol.get("toStringTag", Scopable.OR_NULL) as? com.nexustools.njs.runtime.Symbol.Instance
        if (symTag != null) {
            proto.set(symTag, jsGlobal.wrap(tag))
        }
    }

    private fun fn(
        jsGlobal: Global,
        name: String,
        body: (BaseObject, Array<out BaseObject>) -> BaseObject
    ): AbstractFunction = object : AbstractFunction(jsGlobal) {
        override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
        override fun name(): String = name
    }
}
