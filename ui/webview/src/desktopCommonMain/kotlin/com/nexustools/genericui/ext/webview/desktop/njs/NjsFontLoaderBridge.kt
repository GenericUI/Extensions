package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.njs.runtime.AbstractArray
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.ArrayBuffer
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.Int8Array
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Symbol
import com.nexustools.njs.runtime.Uint8Array
import com.nexustools.njs.runtime.Undefined

/**
 * Implements the W3C CSS Font Loading API (`FontFace`, `FontFaceSet`, `document.fonts`) and
 * `@font-face` CSS rule extraction/registration for the isolated desktop WebView NJS runtime:
 * - `FontFace(family, source, descriptors?)` with `family`, `style`, `weight`, `stretch`,
 *   `unicodeRange`, `variant`, `featureSettings`, `display`, `status`, `loaded` Promise, and `load()`
 * - Binary font format detection (`TTF`, `OTF`, `WOFF`, `WOFF2`, `EOT`) from magic bytes & URLs
 * - Support for `url(...)`, `data:...;base64,...`, `ArrayBuffer`, and `ArrayBufferView` (`TypedArray` / `DataView`)
 * - `FontFaceSet` (`document.fonts`) with `Set`-like methods (`add`, `delete`, `clear`, `has`, `forEach`,
 *   `entries`, `keys`, `values`, `[Symbol.iterator]`, `size`), `status`, `ready`, `check()`, `load()`,
 *   and `onloading` / `onloadingdone` / `onloadingerror` event callbacks.
 */
class NjsFontLoaderBridge(
    private val jsGlobal: Global,
    private val engine: WebAlienDocumentEngine? = null,
    private val scheduler: NjsEventScheduler? = null,
    private val windowObj: GenericObject = jsGlobal,
    private val resourceFetcher: ((url: String, baseUrl: String?) -> WebResourceResult?)? =
        engine?.let { eng -> { url, base -> eng.resourceLoader.loadSubresourceSync(url, base ?: eng.document.url) } },
    private val onFontRegistered: ((LoadedFontRecord) -> Unit)? = null
) {
    enum class FontFormat(val cssName: String) {
        TTF("truetype"),
        OTF("opentype"),
        WOFF("woff"),
        WOFF2("woff2"),
        EOT("embedded-opentype"),
        UNKNOWN("unknown")
    }

    data class LoadedFontRecord(
        val family: String,
        val style: String,
        val weight: String,
        val stretch: String,
        val unicodeRange: String,
        val variant: String,
        val featureSettings: String,
        val format: FontFormat,
        val sourceUrl: String?,
        val bytes: ByteArray
    )

    private class FontFaceEntry(
        val jsObject: GenericObject,
        var family: String,
        var style: String,
        var weight: String,
        var stretch: String,
        var unicodeRange: String,
        var variant: String,
        var featureSettings: String,
        var display: String,
        val rawSource: BaseObject,
        val loadedPromise: JSPromise.Instance
    ) {
        var status: String = "unloaded"
        var format: FontFormat = FontFormat.UNKNOWN
        var loadedBytes: ByteArray? = null
        var sourceUrl: String? = null
    }

    private companion object {
        val AT_FONT_FACE_REGEX = Regex("@font-face\\s*\\{([^}]*)\\}", RegexOption.IGNORE_CASE)
        val CSS_PROP_REGEX = Regex("([a-zA-Z-]+)\\s*:\\s*([^;]+)")
        val CSS_URL_REGEX = Regex("url\\(\\s*['\"]?([^'\")\\s]+)['\"]?\\s*\\)", RegexOption.IGNORE_CASE)
        val FONT_SIZE_TOKEN_REGEX = Regex("^\\s*(?:(?:italic|oblique|normal|bold|bolder|lighter|\\d{3})\\s+)*\\d+(?:\\.\\d+)?(?:px|pt|em|rem|%)\\s*(?:/\\s*[^\\s]+\\s*)?(.+)$", RegexOption.IGNORE_CASE)
        val WHITESPACE_REGEX = Regex("\\s+")
        val SYSTEM_GENERIC_FAMILIES = setOf("serif", "sans-serif", "monospace", "cursive", "fantasy", "system-ui")
    }

    private val fontFaceEntries = ArrayList<FontFaceEntry>()
    private val fontFaceSetMembers = LinkedHashSet<FontFaceEntry>()
    private val loadedFontsByKey = LinkedHashMap<String, LoadedFontRecord>()
    private val fontSetListeners = LinkedHashMap<String, MutableList<BaseFunction>>()

    private lateinit var fontFaceCtor: AbstractFunction
    private lateinit var fontFaceSetCtor: AbstractFunction
    private lateinit var documentFontsObj: GenericObject
    private var readyPromise: JSPromise.Instance = createResolvedPromise(Undefined)
    private var readyPending: Boolean = false

    fun install(documentObj: GenericObject? = null) {
        fontFaceCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject = createFontFace(params)
            override fun name(): String = "FontFace"
        }

        fontFaceSetCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor")
            override fun construct(vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor")
            override fun name(): String = "FontFaceSet"
        }

        documentFontsObj = createFontFaceSetObject()
        readyPromise = createResolvedPromise(documentFontsObj)

        windowObj.setHidden("FontFace", fontFaceCtor)
        jsGlobal.setHidden("FontFace", fontFaceCtor)
        windowObj.setHidden("FontFaceSet", fontFaceSetCtor)
        jsGlobal.setHidden("FontFaceSet", fontFaceSetCtor)

        val targetDoc = documentObj
            ?: (windowObj.get("document", Scopable.OR_NULL) as? GenericObject)
            ?: (jsGlobal.get("document", Scopable.OR_NULL) as? GenericObject)
        targetDoc?.setHidden("fonts", documentFontsObj)
    }

    fun attachToDocumentObject(documentObj: GenericObject) {
        if (!::documentFontsObj.isInitialized) {
            install(documentObj)
        } else {
            documentObj.setHidden("fonts", documentFontsObj)
        }
    }

    fun getLoadedFonts(): List<LoadedFontRecord> = loadedFontsByKey.values.toList()

    fun isFamilyLoaded(family: String): Boolean {
        val norm = normalizeFamilyName(family)
        return loadedFontsByKey.values.any { normalizeFamilyName(it.family) == norm }
    }

    fun detectFontFormat(bytes: ByteArray, urlHint: String? = null, mimeType: String? = null): FontFormat {
        if (bytes.size >= 4) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            val b2 = bytes[2].toInt() and 0xFF
            val b3 = bytes[3].toInt() and 0xFF
            if (b0 == 0x77 && b1 == 0x4F && b2 == 0x46 && b3 == 0x32) return FontFormat.WOFF2 // "wOF2"
            if (b0 == 0x77 && b1 == 0x4F && b2 == 0x46 && b3 == 0x46) return FontFormat.WOFF  // "wOFF"
            if (b0 == 0x4F && b1 == 0x54 && b2 == 0x54 && b3 == 0x4F) return FontFormat.OTF   // "OTTO"
            if ((b0 == 0x00 && b1 == 0x01 && b2 == 0x00 && b3 == 0x00) ||
                (b0 == 0x74 && b1 == 0x72 && b2 == 0x75 && b3 == 0x65) ||
                (b0 == 0x74 && b1 == 0x79 && b2 == 0x70 && b3 == 0x31)
            ) {
                return FontFormat.TTF
            }
            if (bytes.size >= 36 && (bytes[34].toInt() and 0xFF) == 0x4C && (bytes[35].toInt() and 0xFF) == 0x50) {
                return FontFormat.EOT
            }
        }
        val path = urlHint?.substringBefore('?')?.substringBefore('#')?.lowercase().orEmpty()
        val mime = mimeType?.lowercase().orEmpty()
        return when {
            path.endsWith(".woff2") || mime.contains("woff2") -> FontFormat.WOFF2
            path.endsWith(".woff") || mime.contains("woff") -> FontFormat.WOFF
            path.endsWith(".otf") || mime.contains("opentype") -> FontFormat.OTF
            path.endsWith(".ttf") || mime.contains("truetype") || mime.contains("sfnt") -> FontFormat.TTF
            path.endsWith(".eot") || mime.contains("embedded-opentype") -> FontFormat.EOT
            else -> FontFormat.UNKNOWN
        }
    }

    /**
     * Parses CSS `@font-face` rules from [cssText] and registers each face into `document.fonts`.
     */
    fun registerCssFontFaceRules(cssText: String, baseUrl: String? = engine?.document?.url): Int {
        if (!::fontFaceCtor.isInitialized || cssText.isBlank()) return 0
        var count = 0
        for (match in AT_FONT_FACE_REGEX.findAll(cssText)) {
            val block = match.groupValues[1]
            var family = ""
            var src = ""
            var style = "normal"
            var weight = "normal"
            var stretch = "normal"
            var unicodeRange = "U+0-10FFFF"
            var variant = "normal"
            var featureSettings = "normal"
            var display = "auto"

            for (propMatch in CSS_PROP_REGEX.findAll(block)) {
                val prop = propMatch.groupValues[1].trim().lowercase()
                val rawVal = propMatch.groupValues[2].trim()
                when (prop) {
                    "font-family" -> family = normalizeFamilyName(rawVal)
                    "src" -> src = rawVal
                    "font-style" -> style = rawVal
                    "font-weight" -> weight = rawVal
                    "font-stretch" -> stretch = rawVal
                    "unicode-range" -> unicodeRange = rawVal
                    "font-variant" -> variant = rawVal
                    "font-feature-settings" -> featureSettings = rawVal
                    "font-display" -> display = rawVal
                }
            }
            if (family.isNotEmpty() && src.isNotEmpty()) {
                val resolvedSrc = resolveCssSrcUrl(src, baseUrl)
                val desc = GenericObject(jsGlobal).apply {
                    set("style", jsGlobal.wrap(style))
                    set("weight", jsGlobal.wrap(weight))
                    set("stretch", jsGlobal.wrap(stretch))
                    set("unicodeRange", jsGlobal.wrap(unicodeRange))
                    set("variant", jsGlobal.wrap(variant))
                    set("featureSettings", jsGlobal.wrap(featureSettings))
                    set("display", jsGlobal.wrap(display))
                }
                val face = fontFaceCtor.construct(jsGlobal.wrap(family), jsGlobal.wrap(resolvedSrc), desc)
                val entry = fontFaceEntries.firstOrNull { it.jsObject === face }
                if (entry != null) {
                    fontFaceSetMembers.add(entry)
                    count++
                }
            }
        }
        return count
    }

    private fun createFontFace(params: Array<out BaseObject>): GenericObject {
        if (params.size < 2) {
            throw JSError.JavaException("TypeError", "Failed to construct 'FontFace': 2 arguments required")
        }
        val family = normalizeFamilyName(params[0].toString())
        if (family.isEmpty()) {
            throw JSError.JavaException("SyntaxError", "Failed to construct 'FontFace': empty font family")
        }
        val sourceArg = params[1]
        val descArg = params.getOrNull(2)?.takeIf { it !== Undefined && it !== Null }

        fun descStr(key: String, defaultVal: String): String =
            descArg?.get(key, Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()?.trim()?.ifEmpty { defaultVal }
                ?: defaultVal

        val loadedPromise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
        val faceObj = GenericObject(fontFaceCtor, jsGlobal)
        val entry = FontFaceEntry(
            jsObject = faceObj,
            family = family,
            style = descStr("style", "normal"),
            weight = descStr("weight", "normal"),
            stretch = descStr("stretch", "normal"),
            unicodeRange = descStr("unicodeRange", "U+0-10FFFF"),
            variant = descStr("variant", "normal"),
            featureSettings = descStr("featureSettings", "normal"),
            display = descStr("display", "auto"),
            rawSource = sourceArg,
            loadedPromise = loadedPromise
        )
        fontFaceEntries.add(entry)

        fun bindStringProp(propName: String, getter: () -> String, setter: (String) -> Unit) {
            faceObj.defineProperty(
                propName,
                fn("get_$propName") { _, _ -> jsGlobal.wrap(getter()) },
                fn("set_$propName") { _, p ->
                    p.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString()?.let(setter)
                    Undefined
                }
            )
        }

        bindStringProp("family", { entry.family }, { entry.family = normalizeFamilyName(it) })
        bindStringProp("style", { entry.style }, { entry.style = it })
        bindStringProp("weight", { entry.weight }, { entry.weight = it })
        bindStringProp("stretch", { entry.stretch }, { entry.stretch = it })
        bindStringProp("unicodeRange", { entry.unicodeRange }, { entry.unicodeRange = it })
        bindStringProp("variant", { entry.variant }, { entry.variant = it })
        bindStringProp("featureSettings", { entry.featureSettings }, { entry.featureSettings = it })
        bindStringProp("display", { entry.display }, { entry.display = it })

        faceObj.defineProperty("status", fn("get_status") { _, _ -> jsGlobal.wrap(entry.status) }, jsGlobal.NOOP)
        faceObj.defineProperty("loaded", fn("get_loaded") { _, _ -> entry.loadedPromise }, jsGlobal.NOOP)
        faceObj.setHidden("load", fn("load") { _, _ -> loadFontEntry(entry) })

        // Binary ArrayBuffer/TypedArray sources load immediately per spec
        if (extractBinarySourceBytes(sourceArg) != null) {
            loadFontEntry(entry)
        }

        return faceObj
    }

    private fun loadFontEntry(entry: FontFaceEntry): JSPromise.Instance {
        if (entry.status == "loaded" || entry.status == "error") {
            return entry.loadedPromise
        }
        if (entry.status == "loading") {
            return entry.loadedPromise
        }
        entry.status = "loading"
        refreshReadyPromiseIfNeeded()
        dispatchFontSetEvent("loading", listOf(entry.jsObject))

        val binaryBytes = extractBinarySourceBytes(entry.rawSource)
        if (binaryBytes != null) {
            if (binaryBytes.isEmpty()) {
                failFontEntry(entry, "FontFace binary source is empty")
            } else {
                completeFontEntry(entry, binaryBytes, sourceUrl = null, mimeType = null)
            }
            return entry.loadedPromise
        }

        val rawText = entry.rawSource.toString().trim()
        val parsedUrl = extractFontUrlFromCssSrc(rawText)
        if (parsedUrl == null) {
            failFontEntry(entry, "Invalid FontFace source '$rawText'")
            return entry.loadedPromise
        }

        if (DataUrlCodec.isDataUrl(parsedUrl)) {
            val decoded = DataUrlCodec.decodeBytes(parsedUrl)
            val mime = DataUrlCodec.extractMimeType(parsedUrl)
            if (decoded == null || decoded.isEmpty()) {
                failFontEntry(entry, "Failed to decode data URL font source")
            } else {
                completeFontEntry(entry, decoded, sourceUrl = parsedUrl, mimeType = mime)
            }
            return entry.loadedPromise
        }

        val fetcher = resourceFetcher
        if (fetcher == null) {
            failFontEntry(entry, "No resource fetcher available to load '$parsedUrl'")
            return entry.loadedPromise
        }
        val fetched = try {
            fetcher(parsedUrl, engine?.document?.url)
        } catch (t: Throwable) {
            failFontEntry(entry, t.message ?: "Font fetch failed for '$parsedUrl'")
            return entry.loadedPromise
        }
        if (fetched == null || !fetched.ok || fetched.bytes.isEmpty()) {
            val statusDesc = fetched?.let { "${it.status} ${it.statusText}" } ?: "null response"
            failFontEntry(entry, "Failed to load font '$parsedUrl' ($statusDesc)")
            return entry.loadedPromise
        }
        completeFontEntry(entry, fetched.bytes, sourceUrl = fetched.url, mimeType = fetched.mimeType)
        return entry.loadedPromise
    }

    private fun completeFontEntry(
        entry: FontFaceEntry,
        bytes: ByteArray,
        sourceUrl: String?,
        mimeType: String?
    ) {
        val detected = detectFontFormat(bytes, sourceUrl, mimeType)
        entry.format = detected
        entry.loadedBytes = bytes.copyOf()
        entry.sourceUrl = sourceUrl
        entry.status = "loaded"

        val key = "${normalizeFamilyName(entry.family)}|${entry.style}|${entry.weight}|${entry.stretch}"
        val record = LoadedFontRecord(
            family = entry.family,
            style = entry.style,
            weight = entry.weight,
            stretch = entry.stretch,
            unicodeRange = entry.unicodeRange,
            variant = entry.variant,
            featureSettings = entry.featureSettings,
            format = detected,
            sourceUrl = sourceUrl,
            bytes = entry.loadedBytes!!
        )
        loadedFontsByKey[key] = record
        onFontRegistered?.invoke(record)

        entry.loadedPromise.resolve(entry.jsObject)
        dispatchFontSetEvent("loadingdone", listOf(entry.jsObject))
        resolveReadyIfIdle()
    }

    private fun failFontEntry(entry: FontFaceEntry, message: String) {
        entry.status = "error"
        val err = createDomException(message, "NetworkError")
        entry.loadedPromise.reject(err)
        dispatchFontSetEvent("loadingerror", listOf(entry.jsObject))
        resolveReadyIfIdle()
    }

    private fun createFontFaceSetObject(): GenericObject {
        val setObj = GenericObject(fontFaceSetCtor, jsGlobal)
        setObj.defineProperty("size", fn("get_size") { _, _ -> jsGlobal.wrap(fontFaceSetMembers.size.toDouble()) }, jsGlobal.NOOP)
        setObj.defineProperty("status", fn("get_status") { _, _ ->
            val isLoading = fontFaceSetMembers.any { it.status == "loading" }
            jsGlobal.wrap(if (isLoading) "loading" else "loaded")
        }, jsGlobal.NOOP)
        setObj.defineProperty("ready", fn("get_ready") { _, _ ->
            if (!readyPending && fontFaceSetMembers.none { it.status == "loading" }) {
                readyPromise = createResolvedPromise(setObj)
            }
            readyPromise
        }, jsGlobal.NOOP)

        setObj.setHidden("add", fn("add") { _, params ->
            val faceArg = params.getOrNull(0) as? GenericObject
                ?: throw JSError.JavaException("TypeError", "Failed to execute 'add' on 'FontFaceSet': parameter 1 is not of type 'FontFace'")
            val entry = fontFaceEntries.firstOrNull { it.jsObject === faceArg }
                ?: throw JSError.JavaException("TypeError", "Failed to execute 'add' on 'FontFaceSet': parameter 1 is not of type 'FontFace'")
            fontFaceSetMembers.add(entry)
            setObj
        })
        setObj.setHidden("delete", fn("delete") { _, params ->
            val faceArg = params.getOrNull(0) as? GenericObject ?: return@fn jsGlobal.wrap(false)
            val entry = fontFaceEntries.firstOrNull { it.jsObject === faceArg } ?: return@fn jsGlobal.wrap(false)
            jsGlobal.wrap(fontFaceSetMembers.remove(entry))
        })
        setObj.setHidden("clear", fn("clear") { _, _ ->
            fontFaceSetMembers.clear()
            Undefined
        })
        setObj.setHidden("has", fn("has") { _, params ->
            val faceArg = params.getOrNull(0) as? GenericObject ?: return@fn jsGlobal.wrap(false)
            val entry = fontFaceEntries.firstOrNull { it.jsObject === faceArg } ?: return@fn jsGlobal.wrap(false)
            jsGlobal.wrap(entry in fontFaceSetMembers)
        })
        setObj.setHidden("forEach", fn("forEach") { _, params ->
            val cb = params.getOrNull(0) as? BaseFunction
                ?: throw JSError.JavaException("TypeError", "FontFaceSet.forEach callback must be a function")
            val thisArg = params.getOrNull(1) ?: Undefined
            for (entry in fontFaceSetMembers.toList()) {
                cb.call(thisArg, entry.jsObject, entry.jsObject, setObj)
            }
            Undefined
        })
        setObj.setHidden("keys", fn("keys") { _, _ ->
            createSetIterator(fontFaceSetMembers.map { it.jsObject }, entriesMode = false)
        })
        val valuesFn = fn("values") { _, _ ->
            createSetIterator(fontFaceSetMembers.map { it.jsObject }, entriesMode = false)
        }
        setObj.setHidden("values", valuesFn)
        setObj.setHidden("entries", fn("entries") { _, _ ->
            createSetIterator(fontFaceSetMembers.map { it.jsObject }, entriesMode = true)
        })
        val iterSym = jsGlobal.Symbol.get("iterator", Scopable.OR_NULL) as? Symbol.Instance ?: jsGlobal.Symbol.iteratorSymbol
        setObj.set(iterSym, valuesFn)

        setObj.setHidden("check", fn("check") { _, params ->
            val fontSpec = params.getOrNull(0)?.toString().orEmpty()
            jsGlobal.wrap(checkFontSpecLoaded(fontSpec))
        })
        setObj.setHidden("load", fn("load") { _, params ->
            val fontSpec = params.getOrNull(0)?.toString().orEmpty()
            loadMatchingFontSpec(fontSpec)
        })

        setObj.setHidden("onloading", Null)
        setObj.setHidden("onloadingdone", Null)
        setObj.setHidden("onloadingerror", Null)
        setObj.setHidden("addEventListener", fn("addEventListener") { _, params ->
            val type = params.getOrNull(0)?.toString().orEmpty()
            val cb = params.getOrNull(1) as? BaseFunction ?: return@fn Undefined
            val list = fontSetListeners.getOrPut(type) { ArrayList() }
            if (cb !in list) list.add(cb)
            Undefined
        })
        setObj.setHidden("removeEventListener", fn("removeEventListener") { _, params ->
            val type = params.getOrNull(0)?.toString().orEmpty()
            val cb = params.getOrNull(1) as? BaseFunction ?: return@fn Undefined
            fontSetListeners[type]?.remove(cb)
            Undefined
        })
        return setObj
    }

    private fun checkFontSpecLoaded(fontSpec: String): Boolean {
        val families = parseFontFamiliesFromShorthand(fontSpec)
        if (families.isEmpty()) return false
        for (fam in families) {
            if (fam in SYSTEM_GENERIC_FAMILIES) return true
            val matching = fontFaceSetMembers.filter { normalizeFamilyName(it.family) == fam }
            if (matching.any { it.status == "loaded" }) return true
            if (loadedFontsByKey.values.any { normalizeFamilyName(it.family) == fam }) return true
        }
        return false
    }

    private fun loadMatchingFontSpec(fontSpec: String): JSPromise.Instance {
        val families = parseFontFamiliesFromShorthand(fontSpec)
        val matching = fontFaceSetMembers.filter { normalizeFamilyName(it.family) in families }
        val resultPromise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
        if (matching.isEmpty()) {
            resultPromise.resolve(GenericArray(jsGlobal))
            return resultPromise
        }
        val promises = matching.map { entry -> loadFontEntry(entry) }
        val out = arrayOfNulls<BaseObject>(promises.size)
        var doneCount = 0
        var failed = false
        for (i in promises.indices) {
            val idx = i
            promises[i].then(
                fn("fontLoadOk") { _, args ->
                    out[idx] = args.getOrNull(0) ?: matching[idx].jsObject
                    doneCount++
                    if (!failed && doneCount == promises.size) {
                        resultPromise.resolve(GenericArray(jsGlobal, jsGlobal.Array, out))
                    }
                    Undefined
                },
                fn("fontLoadErr") { _, args ->
                    if (!failed) {
                        failed = true
                        resultPromise.reject(args.getOrNull(0) ?: Undefined)
                    }
                    Undefined
                }
            )
        }
        return resultPromise
    }

    private fun parseFontFamiliesFromShorthand(fontSpec: String): List<String> {
        val trimmed = fontSpec.trim()
        if (trimmed.isEmpty()) return emptyList()
        val match = FONT_SIZE_TOKEN_REGEX.matchEntire(trimmed)
        val familyListRaw = match?.groupValues?.getOrNull(1) ?: trimmed
        return familyListRaw.split(',').mapNotNull { part ->
            normalizeFamilyName(part).takeIf { it.isNotEmpty() }
        }
    }

    private fun normalizeFamilyName(raw: String): String =
        raw.trim().trim('"', '\'').replace(WHITESPACE_REGEX, " ").lowercase().let { norm ->
            // Preserve case-insensitive matching while keeping readable lowercase key
            norm
        }

    private fun extractFontUrlFromCssSrc(raw: String): String? {
        if (raw.isEmpty()) return null
        val urlMatch = CSS_URL_REGEX.find(raw)
        if (urlMatch != null) {
            return urlMatch.groupValues[1].trim()
        }
        if (raw.startsWith("local(", ignoreCase = true)) {
            return null
        }
        return raw.trim('"', '\'').takeIf { it.isNotEmpty() }
    }

    private fun resolveCssSrcUrl(rawSrc: String, baseUrl: String?): String {
        val urlMatch = CSS_URL_REGEX.find(rawSrc) ?: return rawSrc
        val rawUrl = urlMatch.groupValues[1].trim()
        val resolved = engine?.resourceLoader?.resolveUrl(rawUrl, baseUrl) ?: rawUrl
        return "url(\"$resolved\")"
    }

    private fun extractBinarySourceBytes(source: BaseObject): ByteArray? {
        return when (source) {
            is ArrayBuffer.Instance -> if (source.isDetached) ByteArray(0) else source.bytes.copyOf()
            is Uint8Array.Instance -> {
                val len = source.length().coerceAtLeast(0)
                val backing = source.bufferBacking
                if (backing != null) {
                    if (backing.isDetached) ByteArray(0)
                    else backing.bytes.copyOfRange(source.bufferByteOffset, (source.bufferByteOffset + len).coerceAtMost(backing.bytes.size))
                } else {
                    source.arrayStorage?.copyOf(len) ?: ByteArray(0)
                }
            }
            is Int8Array.Instance -> {
                val len = source.length().coerceAtLeast(0)
                val backing = source.bufferBacking
                if (backing != null) {
                    if (backing.isDetached) ByteArray(0)
                    else backing.bytes.copyOfRange(source.bufferByteOffset, (source.bufferByteOffset + len).coerceAtMost(backing.bytes.size))
                } else {
                    source.arrayStorage?.copyOf(len) ?: ByteArray(0)
                }
            }
            is AbstractArray<*> -> {
                val buf = source.get("buffer", Scopable.OR_NULL) as? ArrayBuffer.Instance
                if (buf != null && !buf.isDetached) {
                    val off = source.get("byteOffset", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toInt() ?: 0
                    val blen = source.get("byteLength", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toInt() ?: buf.byteLength
                    buf.bytes.copyOfRange(off.coerceIn(0, buf.bytes.size), (off + blen).coerceIn(0, buf.bytes.size))
                } else {
                    val len = source.length().coerceAtLeast(0)
                    ByteArray(len) { i -> (source.get(i, Scopable.OR_NULL)?.toInt() ?: 0).toByte() }
                }
            }
            else -> {
                val buf = source.get("buffer", Scopable.OR_NULL) as? ArrayBuffer.Instance ?: return null
                if (buf.isDetached) return ByteArray(0)
                val off = source.get("byteOffset", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toInt() ?: 0
                val blen = source.get("byteLength", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toInt() ?: buf.byteLength
                buf.bytes.copyOfRange(off.coerceIn(0, buf.bytes.size), (off + blen).coerceIn(0, buf.bytes.size))
            }
        }
    }

    private fun refreshReadyPromiseIfNeeded() {
        if (!readyPending && ::documentFontsObj.isInitialized) {
            readyPromise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
            readyPending = true
        }
    }

    private fun resolveReadyIfIdle() {
        if (readyPending && fontFaceSetMembers.none { it.status == "loading" }) {
            readyPending = false
            readyPromise.resolve(documentFontsObj)
        }
    }

    private fun dispatchFontSetEvent(type: String, faces: List<GenericObject>) {
        if (!::documentFontsObj.isInitialized) return
        val evt = GenericObject(jsGlobal).apply {
            set("type", jsGlobal.wrap(type))
            set("target", documentFontsObj)
            set("currentTarget", documentFontsObj)
            set("fontfaces", GenericArray(jsGlobal, jsGlobal.Array, faces.map { it as BaseObject? }.toTypedArray()))
        }
        val handlerProp = "on$type"
        val propFn = documentFontsObj.get(handlerProp, Scopable.OR_NULL) as? BaseFunction
        val listeners = fontSetListeners[type]?.toList().orEmpty()
        if (propFn == null && listeners.isEmpty()) return
        val deliver = {
            propFn?.call(documentFontsObj, evt)
            for (cb in listeners) {
                cb.call(documentFontsObj, evt)
            }
        }
        if (scheduler != null) {
            scheduler.queueMicrotask(deliver)
        } else {
            deliver()
        }
    }

    private fun createSetIterator(items: List<GenericObject>, entriesMode: Boolean): GenericObject {
        var idx = 0
        val iter = GenericObject(jsGlobal)
        iter.setHidden("next", fn("next") { _, _ ->
            GenericObject(jsGlobal).apply {
                if (idx < items.size) {
                    val face = items[idx++]
                    val v: BaseObject = if (entriesMode) {
                        GenericArray(jsGlobal, jsGlobal.Array, arrayOf(face, face))
                    } else {
                        face
                    }
                    set("value", v)
                    set("done", jsGlobal.wrap(false))
                } else {
                    set("value", Undefined)
                    set("done", jsGlobal.wrap(true))
                }
            }
        })
        val iterSym = jsGlobal.Symbol.get("iterator", Scopable.OR_NULL) as? Symbol.Instance ?: jsGlobal.Symbol.iteratorSymbol
        iter.set(iterSym, fn("iterator") { _this, _ -> _this })
        return iter
    }

    private fun createResolvedPromise(value: BaseObject): JSPromise.Instance =
        JSPromise.Instance(jsGlobal, jsGlobal.Promise).apply { resolve(value) }

    private fun createDomException(message: String, name: String): BaseObject {
        val ctor = jsGlobal.get("DOMException", Scopable.OR_NULL) as? BaseFunction
        if (ctor != null) {
            return ctor.construct(jsGlobal.wrap(message), jsGlobal.wrap(name))
        }
        return JSError.Instance(
            jsGlobal.String!!, jsGlobal.Error, jsGlobal.Symbol.iteratorSymbol, jsGlobal.Number!!,
            name, message, "$name: $message", jsGlobal.resolveErrorPrototype(name)
        )
    }

    private inline fun fn(fnName: String, crossinline body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = fnName
        }
}
