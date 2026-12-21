package com.nexustools.genericui.ext.webview.desktop.engine

import com.nexustools.genericui.component.media.Canvas2D
import com.nexustools.genericui.ext.imageprocessing.codec.WebpLosslessEncoder
import com.nexustools.genericui.ext.alien.AlienBootstrapPainter
import com.nexustools.genericui.ext.alien.AlienDirtyTile
import com.nexustools.genericui.ext.alien.AlienExtension
import com.nexustools.genericui.ext.alien.AlienRenderSession
import com.nexustools.genericui.ext.alien.AlienWidgetNode
import com.nexustools.genericui.ext.alien.impl.AlienImpl
import com.nexustools.genericui.ext.alien.impl.ImageAlienImpl
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer2DContext
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFontStyle
import com.nexustools.genericui.ext.imageprocessing.context2d.PlatformFontEngine
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.WebViewHttpCacheConfig
import com.nexustools.genericui.ext.webview.desktop.dom.WebCssStyleSheetModel
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomDocument
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomNode
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomShadowRoot
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomText
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.plugin.Canvas2DWebViewFeaturePlugin
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewCoreFeaturePlugins
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageColorSpace
import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.css.CssWhiteSpace
import com.nexustools.genericui.enums.css.CssWordBreak
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.ext.webview.desktop.css.WebCssMediaL4Evaluator
import com.nexustools.genericui.ext.webview.desktop.css.WebCssStylesheetCompiler
import com.nexustools.genericui.ext.webview.desktop.css.WebResolvedElementStyle
import com.nexustools.genericui.ext.webview.desktop.css.cache.WebCssBinaryCache
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssBackgroundImage
import com.nexustools.genericui.style.css.CssContentValue
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.css.CssTransformOp
import com.nexustools.genericui.ext.webview.WebPrecompiledUaStyleSheet
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.time.TimeSource

/**
 * Coordinates the headless [AlienRenderSession], core `Canvas2DAlienImpl` & `ImageAlienImpl`,
 * [ImageLoader], [WebCssCascadeResolver], [WebViewFeaturePluginRegistry] extension hooks, and
 * bidirectional [WebDomDocument] <-> [AlienWidgetNode] synchronization inside an isolated desktop
 * WebView worker OS process.
 */
class WebAlienDocumentEngine(
    initialWidth: Int,
    initialHeight: Int,
    val capabilities: WebViewResolvedCapabilities = WebViewResolvedCapabilities(),
    allowFileAccess: Boolean = false,
    cssBinaryCache: WebCssBinaryCache = WebCssBinaryCache(),
    httpCacheConfig: WebViewHttpCacheConfig = WebViewHttpCacheConfig(),
    httpCacheDirectoryPath: String = ""
) {
    companion object {
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val VIEWBOX_SPLIT_REGEX = Regex("[\\s,]+")
        private val NUMBER_REGEX = Regex("-?\\d+(?:\\.\\d+)?")
        private val NON_VISUAL_TAGS = setOf("head", "meta", "link", "title", "style", "script", "template", "source", "track")
        private val REPLACED_CONTENT_TAGS = setOf("svg", "math", "canvas", "img", "video", "audio", "iframe")
        private val CONTROL_FORM_TAGS = setOf("input", "textarea", "select")
        private val BORDER_EXTRA_KEYS = setOf(
            "border", "border-style", "border-width",
            "border-top", "border-right", "border-bottom", "border-left",
            "border-top-style", "border-right-style", "border-bottom-style", "border-left-style",
            "border-top-width", "border-right-width", "border-bottom-width", "border-left-width"
        )
    }

    val hostFactory: WorkerAlienHostFactory = WorkerAlienHostFactory()
    val session: AlienRenderSession = AlienRenderSession(
        hostFactory = hostFactory,
        initialWidth = initialWidth.coerceAtLeast(1),
        initialHeight = initialHeight.coerceAtLeast(1),
        offscreenOnly = true
    )

    val resourceLoader: WebResourceLoader = WebResourceLoader(
        allowFileAccess = allowFileAccess,
        httpCacheConfig = httpCacheConfig,
        httpCacheDirectoryPath = httpCacheDirectoryPath
    )

    val cssResolver: WebCssCascadeResolver = WebCssCascadeResolver(
        resourceLoader = resourceLoader,
        binaryCache = cssBinaryCache
    ) { level, msg ->
        onDiagnosticMessage?.invoke(level, msg)
    }

    internal data class DomRect(
        val x: Double,
        val y: Double,
        val width: Double,
        val height: Double,
        val top: Double = y,
        val left: Double = x,
        val right: Double = x + width,
        val bottom: Double = y + height
    )

    var document: WebDomDocument = WebDomDocument(
        "about:blank",
        capabilities.isEnabled(WebViewCapabilities.FEATURE_STORAGE, true)
    )
        private set

    var frameSequence: Long = 0L
        private set

    var layoutSyncRevision: Long = 0L
        private set

    var contentInsets: EdgeInsets = EdgeInsets.ZERO
        private set

    private val domToAlienImpl = LinkedHashMap<WebDomElement, Any>()
    private val alienToDom = LinkedHashMap<AlienWidgetNode, WebDomElement>()
    private val lastSyncedComputedStyle = LinkedHashMap<WebDomElement, ComputedStyle>()
    private val loadedStylesheetNodes = LinkedHashMap<WebDomElement, WebCssStyleSheetModel>()
    private val loadedMediaSrcByElement = LinkedHashMap<WebDomElement, String>()
    private val decodedMaskImageCache = LinkedHashMap<String, ImageBuffer?>()
    private val beforePseudoNodes = LinkedHashMap<WebDomElement, AlienWidgetNode>()
    private val afterPseudoNodes = LinkedHashMap<WebDomElement, AlienWidgetNode>()
    private val iframeSubEngines = LinkedHashMap<WebDomElement, WebAlienDocumentEngine>()
    private var iframePaintDepth: Int = 0

    var onImageEvent: ((WebDomElement, String) -> Unit)? = null
    var onAsyncRemoteImageRequested: ((imgEl: WebDomElement, rawSrc: String, resolvedUrl: String, baseUrl: String) -> Unit)? = null
    var onMediaEvent: ((WebDomElement, String) -> Unit)? = null
    var onDiagnosticMessage: ((String, String) -> Unit)? = null
    internal var onDocumentMutated: (() -> Unit)? = null
    internal var onExecutionBudgetCheck: (() -> Unit)? = null

    private var styleDirty: Boolean = true
    private var domTreeDirty: Boolean = true
    private var lastStylesheetFingerprint: String = ""
    var prefersDarkColorScheme: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            cssResolver.prefersDarkColorScheme = value
            val iter = loadedMediaSrcByElement.entries.iterator()
            while (iter.hasNext()) {
                val el = iter.next().key
                if (el.parentElement?.lowerTagName == "picture") {
                    iter.remove()
                }
            }
            markStyleAndDomDirty()
        }
    var scriptingEnabled: Boolean = true
        set(value) {
            field = value
            cssResolver.scriptingEnabled = value
        }

    init {
        session.styleSheets.clear()
        session.styleSheets.add(WebPrecompiledUaStyleSheet)
        session.insertApplicationStyleSheets = -1
        installDocumentHooks(document)
    }

    fun resolveDocumentBaseUrl(rawUrl: String = document.url): String {
        val baseEl = document.head?.children?.firstOrNull { it.lowerTagName == "base" && !it.getAttribute("href").isNullOrBlank() }
            ?: document.documentElement?.children?.firstOrNull { it.lowerTagName == "base" && !it.getAttribute("href").isNullOrBlank() }
        val href = baseEl?.getAttribute("href")?.trim()?.takeIf { it.isNotEmpty() } ?: return rawUrl
        return try {
            resourceLoader.resolveUrl(href, rawUrl)
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            rawUrl
        }
    }

    fun extractFaviconUrl(baseUrl: String = document.url): String? {
        val docUrl = baseUrl.trim().ifBlank { document.url.trim() }
        val resolvedBase = resolveDocumentBaseUrl(docUrl.ifBlank { "about:blank" })
        val headRoot = document.head ?: document.documentElement
        var standardIconHref: String? = null
        var fallbackTouchHref: String? = null

        fun scanForFavicon(node: WebDomNode) {
            for (c in node.childNodes) {
                if (c is WebDomElement) {
                    val tag = c.lowerTagName
                    if (tag == "template" || tag == "noscript") continue
                    if (tag == "link") {
                        val href = c.getAttribute("href")?.trim()?.takeIf { it.isNotEmpty() }
                        val relRaw = c.getAttribute("rel")?.trim()?.lowercase().orEmpty()
                        if (href != null && relRaw.isNotEmpty()) {
                            val tokens = relRaw.split(WHITESPACE_REGEX)
                            val isAppleTouch = tokens.any { it == "apple-touch-icon" || it == "apple-touch-icon-precomposed" }
                            val isIcon = tokens.any { it == "icon" }
                            if (isIcon && !isAppleTouch && standardIconHref == null) {
                                standardIconHref = href
                            } else if (isAppleTouch && fallbackTouchHref == null) {
                                fallbackTouchHref = href
                            }
                        }
                    } else if (tag != "body") {
                        scanForFavicon(c)
                    }
                }
            }
        }
        if (headRoot != null) {
            scanForFavicon(headRoot)
        }
        val chosenHref = standardIconHref ?: fallbackTouchHref
        if (chosenHref != null) {
            return try {
                resourceLoader.resolveUrl(chosenHref, resolvedBase)
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                null
            }
        }
        if (docUrl.startsWith("http://", ignoreCase = true) || docUrl.startsWith("https://", ignoreCase = true)) {
            val schemeEnd = docUrl.indexOf("://")
            val scheme = docUrl.substring(0, schemeEnd).lowercase()
            val afterScheme = docUrl.substring(schemeEnd + 3)
            val authorityEnd = listOf(
                afterScheme.indexOf('/'),
                afterScheme.indexOf('?'),
                afterScheme.indexOf('#')
            ).filter { it >= 0 }.minOrNull() ?: afterScheme.length
            val authority = afterScheme.substring(0, authorityEnd)
            if (authority.isNotEmpty()) {
                return "$scheme://$authority/favicon.ico"
            }
        }
        return null
    }

    fun replaceDocument(newDoc: WebDomDocument) {
        disposeDocumentResources()
        document = newDoc
        installDocumentHooks(newDoc)
        session.insertApplicationStyleSheets = -1
        if (session.styleSheets.firstOrNull() !== WebPrecompiledUaStyleSheet) {
            session.styleSheets.clear()
            session.styleSheets.add(WebPrecompiledUaStyleSheet)
        }
        styleDirty = true
        domTreeDirty = true
        lastStylesheetFingerprint = ""
        session.repaintManager.markFullViewportDirty()
    }

    fun markStyleAndDomDirty() {
        styleDirty = true
        domTreeDirty = true
        session.requestLayoutAndRepaint()
    }

    fun markDomTreeDirty() {
        domTreeDirty = true
        session.requestLayoutAndRepaint()
    }

    fun markLayoutDirty() {
        session.requestLayoutAndRepaint()
    }

    fun attachIframeSubEngine(iframeEl: WebDomElement, subEngine: WebAlienDocumentEngine) {
        val prev = iframeSubEngines[iframeEl]
        if (prev != null && prev !== subEngine) {
            try {
                prev.onDocumentMutated = null
                prev.dispose()
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                println("[GenericUI WebView] Error disposing replaced iframe sub-engine: ${t.message}")
            }
        }
        iframeSubEngines[iframeEl] = subEngine
        subEngine.onDocumentMutated = {
            val aNode = iframeEl.alienNode
            if (aNode != null && aNode.bounds.width > 0 && aNode.bounds.height > 0) {
                session.repaintManager.markDirty(aNode.bounds, padPx = 4)
            } else {
                session.repaintManager.markFullViewportDirty()
            }
        }
        val node = iframeEl.alienNode ?: AlienWidgetNode(
            componentClassPrefix = "web-iframe",
            tagName = "iframe",
            session = session
        ).also { bindAlienNodeToElement(iframeEl, it) }
        configureIframePaintAndMeasure(iframeEl, node)
        node.markLayoutDirty()
        markDomTreeDirty()
        markLayoutDirty()
    }

    fun getIframeSubEngine(iframeEl: WebDomElement): WebAlienDocumentEngine? = iframeSubEngines[iframeEl]

    fun emitDiagnostic(level: String, message: String) {
        onDiagnosticMessage?.invoke(level, message)
    }

    fun emitMediaEvent(element: WebDomElement, eventName: String) {
        onMediaEvent?.invoke(element, eventName)
    }

    fun attachPluginAlienImpl(element: WebDomElement, impl: Any): AlienWidgetNode {
        val node = when (impl) {
            is AlienImpl -> impl.node
            is AlienWidgetNode -> impl
            else -> throw IllegalArgumentException(
                "Expected AlienImpl or AlienWidgetNode for plugin attachment, got ${impl::class.simpleName}"
            )
        }
        domToAlienImpl[element] = impl
        bindAlienNodeToElement(element, node)
        domTreeDirty = true
        return node
    }

    fun getPluginAlienImpl(element: WebDomElement): Any? = domToAlienImpl[element]

    fun removePluginAlienImpl(element: WebDomElement): Any? {
        val removed = domToAlienImpl.remove(element)
        if (removed != null) {
            element.alienNode?.let { alienToDom.remove(it) }
            if (removed is AlienImpl) {
                alienToDom.remove(removed.node)
            } else if (removed is AlienWidgetNode) {
                alienToDom.remove(removed)
            }
            domTreeDirty = true
        }
        return removed
    }

    fun resizeViewport(width: Int, height: Int) {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        if (session.viewportWidth != w || session.viewportHeight != h) {
            session.resizeViewport(w, h)
            styleDirty = true
            domTreeDirty = true
            session.repaintManager.markFullViewportDirty()
        }
    }

    fun setContentInsets(top: Float, right: Float, bottom: Float, left: Float) {
        val next = EdgeInsets(
            top = top.roundToInt().coerceAtLeast(0),
            right = right.roundToInt().coerceAtLeast(0),
            bottom = bottom.roundToInt().coerceAtLeast(0),
            left = left.roundToInt().coerceAtLeast(0)
        )
        if (contentInsets != next) {
            contentInsets = next
            session.rootNode.setScrollContentInsets(next)
            styleDirty = true
            domTreeDirty = true
            session.repaintManager.markFullViewportDirty()
        } else if (session.rootNode.scrollContentInsets != next) {
            session.rootNode.setScrollContentInsets(next)
        }
    }

    internal fun findDomElementForAlienNode(node: AlienWidgetNode): WebDomElement? = alienToDom[node]

    internal fun isStylesheetDirty(): Boolean = styleDirty

    internal fun isLayoutStateDirty(): Boolean = styleDirty || domTreeDirty || session.isLayoutDirty

    fun ensureStylesheetsSynced() {
        onExecutionBudgetCheck?.invoke()
        if (styleDirty) {
            val t = TimeSource.Monotonic.markNow()
            syncStylesheetsFromDom()
            styleDirty = false
            val syncStylesMs = t.elapsedNow().inWholeMilliseconds
            if (syncStylesMs > 2_000L) {
                onDiagnosticMessage?.invoke(
                    "warn",
                    "[LayoutPerf] url=${document.url} syncStyles=${syncStylesMs}ms syncDom=0ms layout=0ms"
                )
            }
        }
    }

    fun ensureLayoutSynced() {
        onExecutionBudgetCheck?.invoke()
        var syncStylesMs = 0L
        var didSync = false
        if (styleDirty) {
            val t = TimeSource.Monotonic.markNow()
            syncStylesheetsFromDom()
            styleDirty = false
            syncStylesMs = t.elapsedNow().inWholeMilliseconds
            didSync = true
        }
        var syncDomMs = 0L
        if (domTreeDirty) {
            val t = TimeSource.Monotonic.markNow()
            syncDomTreeToAlien()
            domTreeDirty = false
            syncDomMs = t.elapsedNow().inWholeMilliseconds
            didSync = true
        }
        var layoutMs = 0L
        if (session.isLayoutDirty) {
            val t = TimeSource.Monotonic.markNow()
            session.layoutEngine.performLayout(
                root = session.rootNode,
                viewportWidth = session.viewportWidth,
                viewportHeight = session.viewportHeight,
                updateTracker = session.repaintManager.updateTracker
            )
            session.isLayoutDirty = false
            layoutMs = t.elapsedNow().inWholeMilliseconds
            didSync = true
        }
        if (didSync) {
            syncLayoutBoundsBackToDom()
            layoutSyncRevision++
        }
        if (syncStylesMs > 2_000L || syncDomMs > 2_000L || layoutMs > 2_000L) {
            onDiagnosticMessage?.invoke(
                "warn",
                "[LayoutPerf] url=${document.url} syncStyles=${syncStylesMs}ms syncDom=${syncDomMs}ms layout=${layoutMs}ms"
            )
        }
    }

    fun hasActiveAlienAnimations(): Boolean {
        fun check(node: AlienWidgetNode): Boolean {
            if (node.transitionAnimator.isAnimating || node.hasContinuousAnimation) return true
            for (c in node.children) {
                if (check(c)) return true
            }
            return false
        }
        return check(session.rootNode)
    }

    fun stepAlienAnimationsAndLayout(deltaMs: Float, syncLayout: Boolean = true): Boolean {
        val safeDt = deltaMs.coerceAtLeast(0f)
        if (safeDt <= 0f || !hasActiveAlienAnimations()) return false
        var steppedAny = false
        fun stepTree(node: AlienWidgetNode) {
            if (!node.visible) return
            node.resolveVisualStyle()
            if (node.transitionAnimator.step(safeDt, hasContinuousAnimation = node.hasContinuousAnimation)) {
                steppedAny = true
                session.repaintManager.markDirty(node.bounds, padPx = 6)
            }
            for (c in node.children) {
                stepTree(c)
            }
        }
        val startedPass = session.activeStylePassId < 0L
        if (startedPass) session.beginStylePass()
        try {
            stepTree(session.rootNode)
        } finally {
            if (startedPass) session.endStylePass()
        }
        if (steppedAny) {
            session.requestLayoutAndRepaint()
            if (syncLayout) {
                ensureLayoutSynced()
            }
        }
        return steppedAny
    }

    fun renderAndConsumeDirtyTiles(deltaMs: Float = 0f, fullFrame: Boolean = false): List<AlienDirtyTile> {
        ensureLayoutSynced()
        if (deltaMs > 0f) {
            stepAlienAnimationsAndLayout(deltaMs)
        }
        if (fullFrame) {
            session.repaintManager.markFullViewportDirty()
        }
        val tiles = session.consumeDirtyTiles(tileSize = 128, deltaMs = 0f)
        if (tiles.isNotEmpty()) {
            frameSequence++
        }
        syncLayoutBoundsBackToDom()
        return tiles
    }

    fun inspectPaintPathAt(x: Int, y: Int): String {
        if (styleDirty || domTreeDirty || session.isLayoutDirty) {
            ensureLayoutSynced()
        }
        val repaintTrace = session.repaintManager.tracePaintAt(session, x, y)
        val buf = session.canvas2D.getContext().imageBuffer
        val pixelStr = if (x in 0 until buf.width && y in 0 until buf.height) {
            val px = buf.getPixel(x, y)
            "rgba(${px.r},${px.g},${px.b},${px.a})"
        } else {
            "oob(${buf.width}x${buf.height})"
        }
        val hit = session.eventDispatcher.elementFromPoint(x.toFloat(), y.toFloat())
        val maxReportLen = 2000
        if (hit == null) {
            val noHit = buildString {
                append("pt=(").append(x).append(',').append(y).append(") px=").append(pixelStr).append(" hit=null")
                if (repaintTrace.isNotEmpty()) {
                    append("\ntrace:\n").append(repaintTrace)
                }
            }
            return if (noHit.length > maxReportLen) noHit.substring(0, maxReportLen - 3) + "..." else noHit
        }

        val chain = ArrayList<AlienWidgetNode>()
        fun findChain(cur: AlienWidgetNode, target: AlienWidgetNode): Boolean {
            chain.add(cur)
            if (cur === target) return true
            for (c in cur.children) {
                if (findChain(c, target)) return true
            }
            chain.removeAt(chain.lastIndex)
            return false
        }
        if (!findChain(session.rootNode, hit)) {
            chain.clear()
            chain.add(hit)
        }

        fun resolveNodeClasses(node: AlienWidgetNode): String =
            (alienToDom[node]?.getAttribute("class")?.trim()?.takeIf { it.isNotEmpty() }
                ?: node.attributes["class"]?.trim()?.takeIf { it.isNotEmpty() }
                ?: node.styleSnapshot.customClasses.joinToString(" ").takeIf { it.isNotEmpty() }
                ?: "-").take(40)

        val header = "pt=($x,$y) px=$pixelStr chain=${chain.size}"
        val chainStartIdx = (chain.size - 8).coerceAtLeast(0)
        val chainLines = ArrayList<String>(chain.size - chainStartIdx)
        for (i in chainStartIdx until chain.size) {
            val node = chain[i]
            val st = node.lastResolvedVisualStyle ?: node.resolveVisualStyle()
            val cls = resolveNodeClasses(node)
            chainLines.add(
                buildString {
                    append("\n[").append(i).append("] ")
                        .append("tag=").append(node.tagName)
                        .append(" cls=").append(cls)
                        .append(" bounds=[").append(node.bounds.x).append(',').append(node.bounds.y)
                        .append(',').append(node.bounds.width).append(',').append(node.bounds.height).append(']')
                        .append(" nVis=").append(node.visible)
                        .append(" zClip=").append(node.suppressVisualPaintForZeroClip)
                        .append(" sDisp=").append(st.display)
                        .append(" sVis=").append(st.visible)
                        .append(" op=").append(st.opacity)
                        .append(" bg=").append(st.backgroundColor.toHex())
                        .append(" ov=").append(st.overflowX.name.lowercase()).append('/').append(st.overflowY.name.lowercase())
                        .append(" mask=").append(node.maskImageBuffer != null || st.maskImageBuffer != null)
                        .append(" cPaint=").append(node.customPaint != null)
                        .append(" kids=").append(node.children.size)
                }
            )
        }

        val sibLines = StringBuilder()
        var sibCount = 0
        for (i in 0 until chain.lastIndex) {
            if (sibCount >= 4) break
            val parent = chain[i]
            val hitAncestor = chain[i + 1]
            val hitDomIdx = parent.children.indexOfFirst { it === hitAncestor }
            for ((sibIdx, child) in parent.children.withIndex()) {
                if (sibCount >= 4) break
                if (child === hitAncestor || !child.visible || !child.bounds.contains(x, y)) continue
                val scs = child.lastResolvedVisualStyle ?: child.resolveVisualStyle()
                if (scs.backgroundColor.a > 0 || child.customPaint != null) {
                    sibCount++
                    sibLines.append("\nsib[").append(sibCount).append("] ")
                        .append("tag=").append(child.tagName)
                        .append(" cls=").append(resolveNodeClasses(child))
                        .append(" z=").append(scs.zIndex)
                        .append(" dom=").append(sibIdx).append("/hit=").append(hitDomIdx)
                        .append(" bounds=[").append(child.bounds.x).append(',').append(child.bounds.y)
                        .append(',').append(child.bounds.width).append(',').append(child.bounds.height).append(']')
                        .append(" bg=").append(scs.backgroundColor.toHex())
                        .append(" cPaint=").append(child.customPaint != null)
                }
            }
        }
        val sibBlock = sibLines.toString()
        val traceBlock = if (repaintTrace.isNotEmpty()) "\ntrace:\n$repaintTrace" else ""
        val minTraceReserve = minOf(traceBlock.length, 700)
        var chainLen = chainLines.sumOf { it.length }
        while (chainLines.size > 3 && header.length + chainLen + sibBlock.length + minTraceReserve > maxReportLen) {
            chainLen -= chainLines.removeAt(0).length
        }
        val prefix = buildString {
            append(header)
            for (line in chainLines) append(line)
            append(sibBlock)
        }
        if (traceBlock.isEmpty()) {
            return if (prefix.length > maxReportLen) prefix.substring(0, maxReportLen - 3) + "..." else prefix
        }
        val remaining = maxReportLen - prefix.length
        if (remaining >= traceBlock.length) {
            return prefix + traceBlock
        }
        if (remaining > 12) {
            return prefix + traceBlock.substring(0, remaining - 3) + "..."
        }
        val combined = prefix + traceBlock
        return if (combined.length > maxReportLen) combined.substring(0, maxReportLen - 3) + "..." else combined
    }

    internal fun computeDomRect(element: WebDomElement): DomRect {
        if (!element.isConnected) {
            return DomRect(0.0, 0.0, 0.0, 0.0)
        }
        ensureLayoutSynced()
        if (isHiddenByClosedDetails(element)) {
            return DomRect(0.0, 0.0, 0.0, 0.0)
        }
        val resolved = cssResolver.resolveElementStyle(element, session.viewportWidth, session.viewportHeight)
        if (resolved.mergedStyle.display == CssDisplay.NONE || resolved.resolvedExtraProperties["display"] == "none") {
            return DomRect(0.0, 0.0, 0.0, 0.0)
        }
        if (element.namespaceURI == WebDomElement.SVG_NAMESPACE && element.lowerTagName != "svg") {
            var ancestor = element.parentElement
            while (ancestor != null && ancestor.lowerTagName != "svg") {
                ancestor = ancestor.parentElement
            }
            if (ancestor != null) {
                val svgRect = computeDomRect(ancestor)
                val vbTokens = ancestor.getAttribute("viewBox")?.trim()?.split(VIEWBOX_SPLIT_REGEX)?.mapNotNull { it.toDoubleOrNull() }
                val vbMinX = if (vbTokens != null && vbTokens.size >= 4) vbTokens[0] else 0.0
                val vbMinY = if (vbTokens != null && vbTokens.size >= 4) vbTokens[1] else 0.0
                val vbW = if (vbTokens != null && vbTokens.size >= 4 && vbTokens[2] > 0.0) vbTokens[2] else svgRect.width.coerceAtLeast(1.0)
                val vbH = if (vbTokens != null && vbTokens.size >= 4 && vbTokens[3] > 0.0) vbTokens[3] else svgRect.height.coerceAtLeast(1.0)
                val scaleX = svgRect.width / vbW
                val scaleY = svgRect.height / vbH
                val local = computeSvgElementLocalBounds(element)
                if (local != null) {
                    return DomRect(
                        x = svgRect.x + (local.x - vbMinX) * scaleX,
                        y = svgRect.y + (local.y - vbMinY) * scaleY,
                        width = local.width * scaleX,
                        height = local.height * scaleY
                    )
                }
            }
        }
        if (element.namespaceURI == WebDomElement.MATHML_NAMESPACE && element.lowerTagName != "math") {
            WebMathMlLayoutBridge.computeChildRect(element, this)?.let { return it }
        }
        val node = element.alienNode
        val b = node?.bounds
        var x = (b?.x?.toDouble() ?: element.cachedLayoutX)
        var y = (b?.y?.toDouble() ?: element.cachedLayoutY)
        var w = (b?.width?.toDouble() ?: element.cachedLayoutWidth)
        var h = (b?.height?.toDouble() ?: element.cachedLayoutHeight)

        // Apply CSS transform effects (translate / scale / rotate) for W3C getBoundingClientRect()
        val t = resolved.mergedStyle.transform
        if (t != null && !t.isIdentity) {
            val (tx, ty) = t.resolveTranslationPx(w.roundToInt(), h.roundToInt())
            // AlienLayoutEngine already offsets absolute translate; for non-absolute apply visual transform rect
            val pos = resolved.mergedStyle.position
            if (pos != CssPosition.ABSOLUTE && pos != CssPosition.FIXED) {
                x += tx.toDouble()
                y += ty.toDouble()
            }
                val (sxVal, syVal) = t.resolveScale()
                val sx = sxVal.toDouble()
                val sy = syVal.toDouble()
                var rotDeg = 0.0
                for (op in t.operations) {
                    if (op is CssTransformOp.Rotate) {
                        rotDeg += (op.angle.resolveDegrees() ?: 0f).toDouble()
                    }
                }
                val cx = x + w * 0.5
                val cy = y + h * 0.5
                val scaledW = kotlin.math.abs(w * sx)
                val scaledH = kotlin.math.abs(h * sy)
                if (rotDeg != 0.0) {
                    val rad = kotlin.math.abs(rotDeg) * kotlin.math.PI / 180.0
                    val c = kotlin.math.abs(cos(rad))
                    val s = kotlin.math.abs(sin(rad))
                    w = scaledW * c + scaledH * s
                    h = scaledW * s + scaledH * c
                } else {
                    w = scaledW
                    h = scaledH
                }
                x = cx - w * 0.5
                y = cy - h * 0.5
        }
        return DomRect(x, y, w, h)
    }

    fun getComputedStyleMap(
        element: WebDomElement,
        pseudoElement: String? = null,
        requireLayout: Boolean = true
    ): Map<String, String> {
        if (requireLayout) {
            ensureLayoutSynced()
        } else {
            ensureStylesheetsSynced()
        }
        return cssResolver.resolveComputedMap(element, session.viewportWidth, session.viewportHeight, pseudoElement)
    }

    fun hitTestElement(x: Double, y: Double): WebDomElement? {
        ensureLayoutSynced()
        val hitNode = session.eventDispatcher.elementFromPoint(x.toFloat(), y.toFloat()) ?: return document.body
        var cur: AlienWidgetNode? = hitNode
        while (cur != null) {
            alienToDom[cur]?.let { return it }
            cur = cur.parent
        }
        return document.body
    }

    fun hitTestElements(x: Double, y: Double): List<WebDomElement> {
        val top = hitTestElement(x, y) ?: return emptyList()
        val chain = ArrayList<WebDomElement>()
        var cur: WebDomElement? = top
        while (cur != null) {
            chain.add(cur)
            cur = cur.parentElement
        }
        return chain
    }

    private fun computeSvgElementLocalBounds(el: WebDomElement): DomRect? {
        fun dAttr(name: String): Double? = el.getAttribute(name)?.trim()?.removeSuffix("px")?.toDoubleOrNull()
        return when (el.lowerTagName) {
            "circle" -> {
                val cx = dAttr("cx") ?: 0.0
                val cy = dAttr("cy") ?: 0.0
                val r = (dAttr("r") ?: 0.0).coerceAtLeast(0.0)
                DomRect(cx - r, cy - r, r * 2.0, r * 2.0)
            }
            "ellipse" -> {
                val cx = dAttr("cx") ?: 0.0
                val cy = dAttr("cy") ?: 0.0
                val rx = (dAttr("rx") ?: 0.0).coerceAtLeast(0.0)
                val ry = (dAttr("ry") ?: 0.0).coerceAtLeast(0.0)
                DomRect(cx - rx, cy - ry, rx * 2.0, ry * 2.0)
            }
            "rect" -> {
                val x = dAttr("x") ?: 0.0
                val y = dAttr("y") ?: 0.0
                val w = (dAttr("width") ?: 0.0).coerceAtLeast(0.0)
                val h = (dAttr("height") ?: 0.0).coerceAtLeast(0.0)
                DomRect(x, y, w, h)
            }
            "line" -> {
                val x1 = dAttr("x1") ?: 0.0
                val y1 = dAttr("y1") ?: 0.0
                val x2 = dAttr("x2") ?: 0.0
                val y2 = dAttr("y2") ?: 0.0
                val minX = min(x1, x2)
                val minY = min(y1, y2)
                DomRect(minX, minY, max(1.0, abs(x2 - x1)), max(1.0, abs(y2 - y1)))
            }
            "polygon", "polyline" -> {
                val nums = el.getAttribute("points")?.let { raw ->
                    NUMBER_REGEX.findAll(raw).mapNotNull { it.value.toDoubleOrNull() }.toList()
                }.orEmpty()
                if (nums.size < 2) return null
                var minX = Double.POSITIVE_INFINITY
                var minY = Double.POSITIVE_INFINITY
                var maxX = Double.NEGATIVE_INFINITY
                var maxY = Double.NEGATIVE_INFINITY
                var idx = 0
                while (idx + 1 < nums.size) {
                    val px = nums[idx]
                    val py = nums[idx + 1]
                    if (px < minX) minX = px
                    if (py < minY) minY = py
                    if (px > maxX) maxX = px
                    if (py > maxY) maxY = py
                    idx += 2
                }
                DomRect(minX, minY, (maxX - minX).coerceAtLeast(1.0), (maxY - minY).coerceAtLeast(1.0))
            }
            "path" -> {
                val nums = el.getAttribute("d")?.let { raw ->
                    NUMBER_REGEX.findAll(raw).mapNotNull { it.value.toDoubleOrNull() }.toList()
                }.orEmpty()
                if (nums.size < 2) return null
                var minX = Double.POSITIVE_INFINITY
                var minY = Double.POSITIVE_INFINITY
                var maxX = Double.NEGATIVE_INFINITY
                var maxY = Double.NEGATIVE_INFINITY
                var idx = 0
                while (idx + 1 < nums.size) {
                    val px = nums[idx]
                    val py = nums[idx + 1]
                    if (px < minX) minX = px
                    if (py < minY) minY = py
                    if (px > maxX) maxX = px
                    if (py > maxY) maxY = py
                    idx += 2
                }
                DomRect(minX, minY, (maxX - minX).coerceAtLeast(1.0), (maxY - minY).coerceAtLeast(1.0))
            }
            "text", "tspan" -> {
                val x = dAttr("x") ?: 0.0
                val y = dAttr("y") ?: 0.0
                val fontSize = (dAttr("font-size") ?: 14.0).coerceAtLeast(4.0)
                val len = el.textContent.length.coerceAtLeast(1)
                DomRect(x, (y - fontSize).coerceAtLeast(0.0), len * fontSize * 0.6, fontSize * 1.2)
            }
            "g", "svg" -> {
                var minX = Double.POSITIVE_INFINITY
                var minY = Double.POSITIVE_INFINITY
                var maxX = Double.NEGATIVE_INFINITY
                var maxY = Double.NEGATIVE_INFINITY
                var any = false
                for (child in el.children) {
                    val cb = computeSvgElementLocalBounds(child) ?: continue
                    any = true
                    if (cb.x < minX) minX = cb.x
                    if (cb.y < minY) minY = cb.y
                    if (cb.x + cb.width > maxX) maxX = cb.x + cb.width
                    if (cb.y + cb.height > maxY) maxY = cb.y + cb.height
                }
                if (!any) null else DomRect(minX, minY, (maxX - minX).coerceAtLeast(0.0), (maxY - minY).coerceAtLeast(0.0))
            }
            else -> null
        }
    }

    fun ensureCanvas2DContext(canvasElement: WebDomElement): ImageBuffer2DContext? {
        WebViewCoreFeaturePlugins.ensureRegistered()
        return Canvas2DWebViewFeaturePlugin.ensureCanvas2DContext(canvasElement, this)
    }

    fun encodeCanvasBytes(
        canvasElement: WebDomElement,
        mimeType: String = "image/png",
        quality: Float = 0.92f
    ): Pair<ByteArray, String> {
        val buffer: ImageBuffer = WebViewFeaturePluginRegistry.all().firstNotNullOfOrNull {
            it.captureCanvasToImageBuffer(canvasElement, this)
        }
            ?: run {
                val w = (canvasElement.getAttribute("width")?.toIntOrNull() ?: 300).coerceAtLeast(1)
                val h = (canvasElement.getAttribute("height")?.toIntOrNull() ?: 150).coerceAtLeast(1)
                ImageBuffer(w, h, PixelFormat.RGBA_8888, ImageColorSpace.SRGB, ByteArray(w * h * 4))
            }
        val cleanMime = mimeType.trim().lowercase()
        if (cleanMime == "image/webp") {
            return WebpLosslessEncoder.encode(buffer) to "image/webp"
        }
        val format = when (cleanMime) {
            "image/jpeg", "image/jpg" -> ImageFormat.JPEG
            else -> ImageFormat.PNG
        }
        val opts = ImageEncodeOptions(
            format = format,
            quality = (quality * 100f).roundToInt().coerceIn(1, 100)
        )
        val encoded = ImageLoader.encode(buffer, opts)
        val actualMime = if (format == ImageFormat.JPEG) "image/jpeg" else "image/png"
        return encoded to actualMime
    }

    fun canvasToDataUrl(canvasElement: WebDomElement, mimeType: String = "image/png", quality: Float = 0.92f): String {
        val (encoded, actualMime) = encodeCanvasBytes(canvasElement, mimeType, quality)
        return DataUrlCodec.encodeBytes(encoded, actualMime)
    }

    fun resolveCanvasBackingBuffer(sourceElement: WebDomElement): ImageBuffer? {
        if (sourceElement.lowerTagName == "img") {
            loadImageElementIfNeeded(sourceElement, allowAsync = false)
            return sourceElement.backingImageBuffer
        }
        for (plugin in WebViewFeaturePluginRegistry.all()) {
            plugin.captureCanvasToImageBuffer(sourceElement, this)?.let { return it }
        }
        return null
    }

    internal fun clearLoadedImageRecord(imgEl: WebDomElement) {
        loadedMediaSrcByElement.remove(imgEl)
    }

    fun applyLoadedImageResponse(
        imgEl: WebDomElement,
        requestedSrc: String,
        res: WebResourceResult,
        predecodedBuffer: ImageBuffer? = null
    ) {
        if (loadedMediaSrcByElement[imgEl] != requestedSrc) return
        try {
            if (!res.ok) {
                imgEl.imageLoadedComplete = true
                imgEl.imageNaturalWidth = 0
                imgEl.imageNaturalHeight = 0
                onImageEvent?.invoke(imgEl, "error")
                return
            }
            val bytes = res.bytes
            val customBuffer = if (predecodedBuffer != null) {
                null
            } else {
                WebViewFeaturePluginRegistry.all().firstNotNullOfOrNull {
                    it.decodeCustomImageBytes(bytes, res.mimeType, requestedSrc, this)
                }
            }
            if (predecodedBuffer == null &&
                customBuffer == null &&
                !capabilities.isEnabled(WebViewCapabilities.FEATURE_SVG, true)
            ) {
                val lowerSrcPath = requestedSrc.substringBefore('?').substringBefore('#').trim().lowercase()
                val isSvgResource = res.mimeType.contains("svg", ignoreCase = true) ||
                    lowerSrcPath.endsWith(".svg") ||
                    ImageFormat.detectFromHeader(bytes) == ImageFormat.SVG
                if (isSvgResource) {
                    throw IllegalStateException("SVG image decoding is disabled (capabilities.svg = false)")
                }
            }
            val buffer = predecodedBuffer ?: customBuffer ?: run {
                if (ImageFormat.detectFromHeader(bytes) == ImageFormat.UNKNOWN) {
                    throw IllegalArgumentException("Unsupported or corrupt image data for '$requestedSrc'")
                }
                ImageLoader.loadFromBytes(bytes)
            }
            imgEl.backingImageBuffer = buffer
            imgEl.imageNaturalWidth = buffer.width
            imgEl.imageNaturalHeight = buffer.height
            imgEl.imageLoadedComplete = true
            (domToAlienImpl[imgEl] as? ImageAlienImpl)?.let { imgImpl ->
                imgImpl.node.intrinsicWidth = buffer.width.toFloat()
                imgImpl.node.intrinsicHeight = buffer.height.toFloat()
                if (customBuffer == null && (res.url.startsWith("http://", ignoreCase = true) ||
                        res.url.startsWith("https://", ignoreCase = true) ||
                        res.url.startsWith("file://", ignoreCase = true))
                ) {
                    imgImpl.setSourceUrl(res.url)
                }
                configureImageNodePaint(imgEl, imgImpl)
                imgImpl.node.markMeasureDirty()
                session.requestLayoutAndRepaint(imgImpl.node.bounds)
            } ?: session.requestLayoutAndRepaint()
            onImageEvent?.invoke(imgEl, "load")
        } catch (t: Throwable) {
            imgEl.imageLoadedComplete = true
            imgEl.imageNaturalWidth = 0
            imgEl.imageNaturalHeight = 0
            onDiagnosticMessage?.invoke("warn", "Failed to decode <img> '$requestedSrc': ${t.message}")
            onImageEvent?.invoke(imgEl, "error")
        }
    }

    fun loadImageElementIfNeeded(imgEl: WebDomElement, allowAsync: Boolean = true) {
        val src = resolveImageSourceCandidate(imgEl)
        if (src.isEmpty()) return
        val loadedKey = loadedMediaSrcByElement[imgEl]
        if (loadedKey == src && (imgEl.backingImageBuffer != null || imgEl.imageLoadedComplete)) return
        if (allowAsync && loadedKey == src && onAsyncRemoteImageRequested != null) return

        val baseUrl = resolveDocumentBaseUrl()
        val cached = resourceLoader.getCachedSubresourceOrNull(src, baseUrl)
        if (cached != null) {
            loadedMediaSrcByElement[imgEl] = src
            applyLoadedImageResponse(imgEl, src, cached)
            return
        }

        val resolved = resourceLoader.resolveUrl(src, baseUrl)
        val asyncHook = onAsyncRemoteImageRequested
        if (allowAsync &&
            asyncHook != null &&
            resourceLoader.customFetcher == null &&
            (resolved.startsWith("http://", ignoreCase = true) || resolved.startsWith("https://", ignoreCase = true))
        ) {
            loadedMediaSrcByElement[imgEl] = src
            asyncHook.invoke(imgEl, src, resolved, baseUrl)
            return
        }

        loadedMediaSrcByElement[imgEl] = src
        val res = try {
            resourceLoader.loadSubresourceSync(src, baseUrl)
        } catch (t: Throwable) {
            WebResourceResult(
                url = resolved,
                status = 504,
                statusText = t.message ?: t::class.simpleName ?: "Subresource Fetch Error",
                mimeType = "text/plain"
            )
        }
        applyLoadedImageResponse(imgEl, src, res)
    }

    private fun resolveImageSourceCandidate(imgEl: WebDomElement): String {
        val parent = imgEl.parentElement
        if (parent != null && parent.lowerTagName == "picture") {
            for (child in parent.children) {
                if (child === imgEl) break
                if (child.lowerTagName != "source") continue
                val mediaAttr = child.getAttribute("media")?.trim()
                if (!mediaAttr.isNullOrEmpty() &&
                    !WebCssMediaL4Evaluator.matches(mediaAttr, session.viewportWidth, session.viewportHeight, prefersDark = prefersDarkColorScheme)
                ) {
                    continue
                }
                val typeAttr = child.getAttribute("type")?.trim()?.lowercase().orEmpty()
                if (typeAttr.isNotEmpty() && !isSupportedImageMimeType(typeAttr)) {
                    continue
                }
                val sourceSrcset = child.getAttribute("srcset")?.trim()
                if (!sourceSrcset.isNullOrEmpty()) {
                    val chosen = selectFromSrcset(sourceSrcset, child.getAttribute("sizes"))
                    if (!chosen.isNullOrEmpty()) return chosen
                }
                val sourceSrc = child.getAttribute("src")?.trim()
                if (!sourceSrc.isNullOrEmpty()) return sourceSrc
            }
        }
        val imgSrcset = imgEl.getAttribute("srcset")?.trim()
        if (!imgSrcset.isNullOrEmpty()) {
            val chosen = selectFromSrcset(imgSrcset, imgEl.getAttribute("sizes"))
            if (!chosen.isNullOrEmpty()) return chosen
        }
        return imgEl.getAttribute("src")?.trim().orEmpty()
    }

    private fun isSupportedImageMimeType(mime: String): Boolean {
        val clean = mime.substringBefore(';').trim().lowercase()
        return clean in setOf(
            "image/png", "image/jpeg", "image/jpg", "image/webp",
            "image/gif", "image/bmp", "image/svg+xml", "image/x-icon", "image/vnd.microsoft.icon"
        )
    }

    private fun selectFromSrcset(srcset: String, sizesAttr: String?): String? {
        val candidates = ArrayList<Pair<String, Float>>()
        var i = 0
        val len = srcset.length
        while (i < len) {
            while (i < len && (srcset[i].isWhitespace() || srcset[i] == ',')) i++
            if (i >= len) break
            val urlStart = i
            while (i < len && !srcset[i].isWhitespace() && srcset[i] != ',') i++
            var url = srcset.substring(urlStart, i)
            if (url.startsWith("data:", ignoreCase = true) && i < len && srcset[i] == ',') {
                // Keep comma inside data URLs up to whitespace or descriptor
                val restEnd = srcset.indexOfAny(charArrayOf(' ', '\t', '\n', '\r'), i).let { if (it < 0) len else it }
                url = srcset.substring(urlStart, restEnd)
                i = restEnd
            }
            while (i < len && srcset[i].isWhitespace()) i++
            var descriptor = ""
            if (i < len && srcset[i] != ',') {
                val descStart = i
                while (i < len && srcset[i] != ',') i++
                descriptor = srcset.substring(descStart, i).trim().lowercase()
            }
            val score = when {
                descriptor.endsWith("x") -> descriptor.dropLast(1).toFloatOrNull() ?: 1f
                descriptor.endsWith("w") -> {
                    val wPx = descriptor.dropLast(1).toFloatOrNull() ?: session.viewportWidth.toFloat()
                    val targetW = resolveSizesTargetWidthPx(sizesAttr)
                    wPx / targetW.coerceAtLeast(1f)
                }
                else -> 1f
            }
            if (url.isNotEmpty()) candidates.add(url to score)
        }
        if (candidates.isEmpty()) return null
        val exactOrLarger = candidates.filter { it.second >= 0.99f }.minByOrNull { it.second }
        return (exactOrLarger ?: candidates.maxByOrNull { it.second })?.first
    }

    private fun resolveSizesTargetWidthPx(sizesAttr: String?): Float {
        val vw = session.viewportWidth.toFloat().coerceAtLeast(1f)
        val raw = sizesAttr?.trim()?.takeIf { it.isNotEmpty() } ?: return vw
        for (part in raw.split(',')) {
            val trimmed = part.trim()
            val lastSpace = trimmed.lastIndexOfAny(charArrayOf(' ', '\t'))
            if (lastSpace > 0 && trimmed.startsWith("(")) {
                val cond = trimmed.substring(0, lastSpace).trim()
                val lenStr = trimmed.substring(lastSpace + 1).trim()
                if (WebCssMediaL4Evaluator.matches(cond, session.viewportWidth, session.viewportHeight, prefersDark = prefersDarkColorScheme)) {
                    WebCssMathEvaluator.evaluateLengthPx(lenStr, 16f, 16f, vw, vw, session.viewportHeight.toFloat())?.let {
                        return it.coerceAtLeast(1f)
                    }
                }
            } else if (!trimmed.startsWith("(")) {
                WebCssMathEvaluator.evaluateLengthPx(trimmed, 16f, 16f, vw, vw, session.viewportHeight.toFloat())?.let {
                    return it.coerceAtLeast(1f)
                }
            }
        }
        return vw
    }

    private fun configureImageNodePaint(imgEl: WebDomElement, imgImpl: ImageAlienImpl) {
        val resolved = imgEl.cachedResolvedElementStyle
        val fit = resolved?.mergedStyle?.objectFit ?: ObjectFit.FILL
        imgImpl.setObjectFit(fit)
        val posStr = resolved?.resolvedExtraProperties?.get("object-position") ?: "50% 50%"
        imgImpl.node.customPaint = { ctx, bounds, style ->
            val buf = imgEl.backingImageBuffer
            if (buf != null && buf.width > 0 && buf.height > 0 && bounds.width > 0 && bounds.height > 0) {
                ctx.save()
                ctx.setGlobalAlpha(style.opacity.coerceIn(0f, 1f))
                ctx.beginPath()
                ctx.moveTo(bounds.x.toFloat(), bounds.y.toFloat())
                ctx.lineTo((bounds.x + bounds.width).toFloat(), bounds.y.toFloat())
                ctx.lineTo((bounds.x + bounds.width).toFloat(), (bounds.y + bounds.height).toFloat())
                ctx.lineTo(bounds.x.toFloat(), (bounds.y + bounds.height).toFloat())
                ctx.closePath()
                ctx.clip()
                val bw = bounds.width.toFloat()
                val bh = bounds.height.toFloat()
                val iw = buf.width.toFloat()
                val ih = buf.height.toFloat()
                val (posXFrac, posYFrac) = parseObjectPosition(posStr)
                val (drawW, drawH) = when (fit) {
                    ObjectFit.FILL -> bw to bh
                    ObjectFit.NONE -> iw to ih
                    ObjectFit.COVER -> {
                        val s = max(bw / iw, bh / ih)
                        (iw * s) to (ih * s)
                    }
                    ObjectFit.SCALE_DOWN -> {
                        val s = min(1f, min(bw / iw, bh / ih))
                        (iw * s) to (ih * s)
                    }
                    ObjectFit.CONTAIN -> {
                        val s = min(bw / iw, bh / ih)
                        (iw * s) to (ih * s)
                    }
                }
                val drawX = bounds.x + (bw - drawW) * posXFrac
                val drawY = bounds.y + (bh - drawH) * posYFrac
                ctx.drawImage(buf, drawX, drawY, drawW, drawH)
                ctx.restore()
            } else {
                val alt = imgEl.getAttribute("alt")?.trim().orEmpty()
                if (alt.isNotEmpty()) {
                    AlienBootstrapPainter.paintText(
                        ctx = ctx,
                        text = alt,
                        contentBounds = bounds,
                        style = style,
                        verticalCenter = true,
                        maxLines = 1
                    )
                }
            }
        }
    }

    private fun parseObjectPosition(raw: String): Pair<Float, Float> {
        val tokens = raw.trim().lowercase().split(WHITESPACE_REGEX).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return 0.5f to 0.5f
        fun parseAxis(tok: String, isHorizontal: Boolean): Float = when (tok) {
            "left" -> 0f
            "top" -> 0f
            "center" -> 0.5f
            "right" -> 1f
            "bottom" -> 1f
            else -> if (tok.endsWith("%")) {
                (tok.dropLast(1).toFloatOrNull()?.div(100f) ?: 0.5f)
            } else {
                val axisSize = if (isHorizontal) 100f else 100f
                tok.removeSuffix("px").toFloatOrNull()?.div(axisSize)?.coerceIn(0f, 1f) ?: 0.5f
            }
        }
        val xTok = tokens.getOrNull(0) ?: "50%"
        val yTok = tokens.getOrNull(1) ?: if (xTok == "top" || xTok == "bottom") xTok else "50%"
        val x = if (xTok == "top" || xTok == "bottom") 0.5f else parseAxis(xTok, true)
        val y = if (tokens.size == 1 && (xTok == "left" || xTok == "right")) 0.5f else parseAxis(yTok, false)
        return x to y
    }

    fun loadStylesheetForLinkElement(el: WebDomElement, resolvedHref: String): Boolean {
        val existing = loadedStylesheetNodes[el]
        if (existing != null && existing.href == resolvedHref) {
            return true
        }
        val docBaseUrl = resolveDocumentBaseUrl()
        if (resourceLoader.isAbortedProvider?.invoke() == true) return false
        val res = resourceLoader.loadSubresourceSync(resolvedHref, docBaseUrl)
        if (!res.ok) {
            onDiagnosticMessage?.invoke("warn", "Skipping stylesheet '$resolvedHref': ${res.status} ${res.statusText}")
            return false
        }
        val css = res.decodeUtf8Text()
        WebCssStyleSheetModel(
            ownerNode = el,
            href = res.url,
            initialCss = css,
            etag = res.headers["etag"],
            lastModified = res.headers["last-modified"]
        ).also { m ->
            m.onModified = { markStyleAndDomDirty() }
            loadedStylesheetNodes[el] = m
        }
        markStyleAndDomDirty()
        return true
    }

    private fun syncStylesheetsFromDom() {
        val activeModels = ArrayList<WebCssStyleSheetModel>()
        val seenSheets = HashSet<WebCssStyleSheetModel>()
        val seenResolvedUrls = HashSet<String>()

        val docBaseUrl = resolveDocumentBaseUrl()
        fun collectFrom(node: WebDomNode) {
            for (c in node.childNodes) {
                if (resourceLoader.isAbortedProvider?.invoke() == true) return
                if (c is WebDomElement) {
                    val tag = c.lowerTagName
                    if (tag == "template" || (tag == "noscript" && scriptingEnabled)) continue
                    if (tag == "style") {
                        val mediaAttr = c.getAttribute("media")?.trim()
                        val mediaMatches = mediaAttr.isNullOrEmpty() || WebCssMediaL4Evaluator.matches(
                            mediaAttr,
                            session.viewportWidth,
                            session.viewportHeight,
                            prefersDark = prefersDarkColorScheme
                        )
                        val existing = loadedStylesheetNodes[c]
                        val model = if (existing != null) {
                            existing
                        } else {
                            WebCssStyleSheetModel(ownerNode = c, href = docBaseUrl, initialCss = c.textContent).also { m ->
                                m.onModified = { markStyleAndDomDirty() }
                                loadedStylesheetNodes[c] = m
                            }
                        }
                        if (mediaMatches && seenSheets.add(model)) activeModels.add(model)
                    } else if (tag == "link") {
                        val relTokens = c.getAttribute("rel")?.trim()?.lowercase()?.split(WHITESPACE_REGEX).orEmpty()
                        val mediaAttr = c.getAttribute("media")?.trim()
                        val mediaMatches = mediaAttr.isNullOrEmpty() || WebCssMediaL4Evaluator.matches(
                            mediaAttr,
                            session.viewportWidth,
                            session.viewportHeight,
                            prefersDark = prefersDarkColorScheme
                        )
                        if ("stylesheet" in relTokens && "alternate" !in relTokens && mediaMatches) {
                            val href = c.getAttribute("href")?.trim().orEmpty()
                            if (href.isNotEmpty()) {
                                val resolvedHref = resourceLoader.resolveUrl(href, docBaseUrl)
                                if (!seenResolvedUrls.add(resolvedHref)) {
                                    continue
                                }
                                val existing = loadedStylesheetNodes[c]?.takeIf { it.href == resolvedHref || it.href == href }
                                val model = existing ?: run {
                                    if (resourceLoader.isAbortedProvider?.invoke() == true) return
                                    val res = resourceLoader.loadSubresourceSync(resolvedHref, docBaseUrl)
                                    if (!res.ok) {
                                        onDiagnosticMessage?.invoke("warn", "Skipping stylesheet '$href': ${res.status} ${res.statusText}")
                                    }
                                    if (res.url != resolvedHref && !seenResolvedUrls.add(res.url)) {
                                        continue
                                    }
                                    val css = if (res.ok) res.decodeUtf8Text() else ""
                                    WebCssStyleSheetModel(
                                        ownerNode = c,
                                        href = res.url,
                                        initialCss = css,
                                        etag = res.headers["etag"],
                                        lastModified = res.headers["last-modified"]
                                    ).also { m ->
                                        m.onModified = { markStyleAndDomDirty() }
                                        loadedStylesheetNodes[c] = m
                                    }
                                }
                                model.href?.takeIf { it != resolvedHref }?.let { seenResolvedUrls.add(it) }
                                if (seenSheets.add(model)) activeModels.add(model)
                            }
                        }
                    } else {
                        collectFrom(c)
                    }
                }
            }
        }
        document.documentElement?.let { collectFrom(it) }
        if (resourceLoader.isAbortedProvider?.invoke() == true) return

        // Preserve any sheets manually pushed or modified
        for (existing in document.styleSheets) {
            if (seenSheets.add(existing) && (existing.ownerNode == null || existing.ownerNode!!.isConnected)) {
                activeModels.add(existing)
            }
        }
        document.styleSheets.clear()
        document.styleSheets.addAll(activeModels)
        val fingerprint = buildString {
            append(session.viewportWidth).append('x').append(session.viewportHeight)
                .append("|dark=").append(prefersDarkColorScheme).append(';')
            for (m in activeModels) {
                append(m.disabled).append('|').append(m.href.orEmpty()).append('|').append(m.revision).append('\n')
            }
            for (am in document.adoptedStyleSheets) {
                append("ADOPT:").append(am.disabled).append('|').append(am.revision).append('\n')
            }
            fun appendShadowStyles(n: WebDomNode) {
                if (n is WebDomElement && n.shadowRoot != null) {
                    val sr = n.shadowRoot!!
                    append("SR:").append(sr.scopeId).append(':')
                    for (sam in sr.adoptedStyleSheets) {
                        append("SA:").append(sam.disabled).append('|').append(sam.revision).append(';')
                    }
                    fun walkSr(sc: WebDomNode) {
                        for (ch in sc.childNodes) {
                            if (ch is WebDomElement) {
                                if (ch.lowerTagName == "style") append(ch.textContent).append('\n')
                                else walkSr(ch)
                            }
                        }
                    }
                    walkSr(sr)
                }
                for (c in n.childNodes) appendShadowStyles(c)
            }
            document.documentElement?.let { appendShadowStyles(it) }
        }
        if (fingerprint == lastStylesheetFingerprint && session.styleSheets.isNotEmpty()) {
            return
        }
        lastStylesheetFingerprint = fingerprint
        cssResolver.syncDocumentStyleSheets(document, session, session.viewportWidth, session.viewportHeight)
    }

    private fun resolveViewportCanvasBackground(): RgbaColor {
        fun nonTransparentBg(el: WebDomElement?): RgbaColor? {
            if (el == null) return null
            val style = cssResolver.resolveElementStyle(el, session.viewportWidth, session.viewportHeight)
            val bg = style.mergedStyle.backgroundColor ?: return null
            return if (bg.a <= 0) null else bg
        }
        nonTransparentBg(document.documentElement)?.let { return it }
        nonTransparentBg(document.body)?.let { return it }
        return if (cssResolver.isDocumentDarkColorScheme(document)) {
            RgbaColor(18, 18, 18, 255)
        } else {
            RgbaColor.WHITE
        }
    }

    private fun resolveViewportCanvasBackgroundImage(): CssBackgroundImage? {
        fun nonNoneBgImg(el: WebDomElement?): CssBackgroundImage? {
            if (el == null) return null
            val style = cssResolver.resolveElementStyle(el, session.viewportWidth, session.viewportHeight)
            val img = style.mergedStyle.backgroundImage ?: return null
            return if (img.isNone) null else img
        }
        return nonNoneBgImg(document.documentElement) ?: nonNoneBgImg(document.body)
    }

    private fun resolveViewportOverflowAxes(): Pair<OverflowBehavior, OverflowBehavior> {
        fun nonVisibleAxis(st: ComponentStyle?, isX: Boolean): OverflowBehavior? {
            st ?: return null
            val axis = if (isX) (st.overflowX ?: st.overflow) else (st.overflowY ?: st.overflow)
            return axis?.takeIf { it != OverflowBehavior.VISIBLE }
        }
        val htmlSt = document.documentElement?.let {
            cssResolver.resolveElementStyle(it, session.viewportWidth, session.viewportHeight).mergedStyle
        }
        val htmlX = nonVisibleAxis(htmlSt, isX = true)
        val htmlY = nonVisibleAxis(htmlSt, isX = false)
        if (htmlX != null || htmlY != null) {
            return (htmlX ?: OverflowBehavior.AUTO) to (htmlY ?: OverflowBehavior.AUTO)
        }
        val bodySt = document.body?.let {
            cssResolver.resolveElementStyle(it, session.viewportWidth, session.viewportHeight).mergedStyle
        }
        val bodyX = nonVisibleAxis(bodySt, isX = true)
        val bodyY = nonVisibleAxis(bodySt, isX = false)
        return (bodyX ?: OverflowBehavior.AUTO) to (bodyY ?: OverflowBehavior.AUTO)
    }

    private fun syncDomTreeToAlien() {
        alienToDom.clear()
        session.rootNode.clearChildren()
        session.rootNode.setScrollContentInsets(contentInsets)
        val canvasBg = resolveViewportCanvasBackground()
        val canvasBgImg = resolveViewportCanvasBackgroundImage()
        val (viewportOverflowX, viewportOverflowY) = resolveViewportOverflowAxes()
        val rootStyle = ComponentStyle().apply {
            width = CssLength.px(session.viewportWidth.toFloat())
            minHeight = CssLength.px(session.viewportHeight.toFloat())
            height = CssLength.px(session.viewportHeight.toFloat())
            overflowX = viewportOverflowX
            overflowY = viewportOverflowY
            backgroundColor = canvasBg
            if (canvasBgImg != null) {
                backgroundImage = canvasBgImg
            }
        }
        session.rootNode.authorComputedStyle = applyBackgroundGradientsToNode(
            session.rootNode,
            rootStyle.toComputedStyle()
        )
        val rootEl = document.documentElement ?: return
        val rootAlien = syncElementSubtree(rootEl, shadowScopeId = null)
        if (rootAlien != null) {
            session.rootNode.addChild(rootAlien)
        }
        session.requestLayoutAndRepaint()
    }

    private fun isNonVisualElement(element: WebDomElement): Boolean {
        val tag = element.lowerTagName
        return tag in NON_VISUAL_TAGS || (tag == "noscript" && scriptingEnabled)
    }

    private fun syncElementSubtree(
        element: WebDomElement,
        shadowScopeId: String?,
        activeShadowRoot: WebDomShadowRoot? = null,
        preResolvedStyle: WebResolvedElementStyle? = null
    ): AlienWidgetNode? {
        onExecutionBudgetCheck?.invoke()
        if (isNonVisualElement(element)) {
            return null
        }

        val tag = element.lowerTagName
        val resolvedStyle = preResolvedStyle ?: cssResolver.resolveElementStyle(element, session.viewportWidth, session.viewportHeight)
        val alienNode = obtainAlienNodeForElement(element, shadowScopeId, resolvedStyle)
        alienNode.clearChildren()
        alienToDom[alienNode] = element

        // Sync attributes, classes, and strongly-typed ComponentStyle/ComputedStyle directly
        syncElementAttributesAndStyleToAlien(element, alienNode, shadowScopeId, resolvedStyle)

        if (tag in REPLACED_CONTENT_TAGS) {
            return alienNode
        }

        if (tag !in CONTROL_FORM_TAGS) {
            buildSyntheticPseudoElementNode(element, "before")?.let { alienNode.addChild(it) }
        }

        val shadowRoot = element.shadowRoot
        if (shadowRoot != null && capabilities.isEnabled(WebViewCapabilities.FEATURE_SHADOW_DOM, true)) {
            for (srChild in shadowRoot.childNodes) {
                appendVisualNode(srChild, alienNode, shadowRoot.scopeId, shadowRoot)
            }
        } else {
            for (child in element.childNodes) {
                appendVisualNode(child, alienNode, shadowScopeId, activeShadowRoot = activeShadowRoot)
            }
        }

        if (tag !in CONTROL_FORM_TAGS) {
            buildSyntheticPseudoElementNode(element, "after")?.let { alienNode.addChild(it) }
        }
        return alienNode
    }

    private fun buildSyntheticPseudoElementNode(
        hostElement: WebDomElement,
        pseudoName: String
    ): AlienWidgetNode? {
        val pseudoStyle = cssResolver.resolvePseudoElementStyleIfMatched(
            hostElement,
            session.viewportWidth,
            session.viewportHeight,
            pseudoElement = pseudoName
        ) ?: return null
        val contentVal = pseudoStyle.mergedStyle.content
        val rawExtraContent = pseudoStyle.resolvedExtraProperties["content"]?.trim()
        if (contentVal == null && rawExtraContent == null) return null
        if (contentVal is CssContentValue.Normal || contentVal is CssContentValue.None) return null
        if (rawExtraContent.equals("none", ignoreCase = true) || rawExtraContent.equals("normal", ignoreCase = true)) {
            return null
        }

        val disp = pseudoStyle.mergedStyle.display
        val extraDisp = pseudoStyle.resolvedExtraProperties["display"]
        if (disp == CssDisplay.NONE || extraDisp == "none") return null

        val renderedText = when (contentVal) {
            is CssContentValue.Text -> contentVal.text
            is CssContentValue.Attr -> hostElement.getAttribute(contentVal.attributeName).orEmpty()
            else -> rawExtraContent?.let { raw ->
                val (parsed, _) = WebCssStylesheetCompiler.parseCssContentExpression(raw) { attrName ->
                    hostElement.getAttribute(attrName).orEmpty()
                }
                when (parsed) {
                    is CssContentValue.Text -> parsed.text
                    is CssContentValue.Attr -> hostElement.getAttribute(parsed.attributeName).orEmpty()
                    else -> ""
                }
            }.orEmpty()
        }

        val cache = if (pseudoName == "before") beforePseudoNodes else afterPseudoNodes
        val pseudoNode = cache.getOrPut(hostElement) {
            AlienWidgetNode(
                componentClassPrefix = "web-pseudo-$pseudoName",
                tagName = "::$pseudoName",
                session = session
            )
        }
        pseudoNode.clearChildren()
        pseudoNode.visible = true
        pseudoNode.suppressVisualPaintForZeroClip = isZeroAreaClip(pseudoStyle)
        pseudoNode.maskImageBuffer = resolveMaskImageBuffer(pseudoStyle.resolvedExtraProperties)
        pseudoNode.authorComputedStyle = if (pseudoStyle.mergedStyle.isEmpty()) {
            pseudoNode.extraBackgroundGradients = emptyList()
            null
        } else {
            applyBackgroundGradientsToNode(pseudoNode, pseudoStyle.computedStyle)
        }
        pseudoNode.customMeasure = { availW, _, _ ->
            val vStyle = pseudoNode.resolveVisualStyle()
            if (renderedText.isNotEmpty()) {
                val fontPx = vStyle.fontSizePx.coerceAtLeast(8f)
                val ctx = session.canvas2D.getContext()
                ctx.save()
                ctx.setFont(vStyle.fontFamily, fontPx, vStyle.fontWeight, vStyle.italic)
                ctx.letterSpacingPx = vStyle.letterSpacingPx
                ctx.wordSpacingPx = vStyle.wordSpacingPx
                val measuredW = ceil(ctx.measureTextWidth(renderedText)).toInt().coerceAtLeast(1)
                ctx.restore()
                val finalW = if (availW > 0) min(measuredW, availW) else measuredW
                val lineH = (fontPx * 1.35f).roundToInt().coerceAtLeast(14)
                Size(finalW + vStyle.padding.left + vStyle.padding.right, lineH + vStyle.padding.top + vStyle.padding.bottom)
            } else {
                Size(vStyle.padding.left + vStyle.padding.right, vStyle.padding.top + vStyle.padding.bottom)
            }
        }
        pseudoNode.customPaint = if (renderedText.isNotEmpty()) {
            { ctx, bounds, vStyle ->
                AlienBootstrapPainter.paintText(
                    ctx = ctx,
                    text = renderedText,
                    contentBounds = bounds,
                    style = vStyle,
                    verticalCenter = false,
                    maxLines = null
                )
            }
        } else {
            null
        }
        return pseudoNode
    }

    private fun appendVisualNode(
        node: WebDomNode,
        parentAlien: AlienWidgetNode,
        shadowScopeId: String?,
        activeShadowRoot: WebDomShadowRoot?
    ) {
        if (isHiddenByClosedDetails(node)) return
        when (node) {
            is WebDomElement -> {
                if (node.lowerTagName == "slot" && activeShadowRoot != null) {
                    val assigned = activeShadowRoot.assignedNodesForSlot(node, flatten = true)
                    for (dist in assigned) {
                        appendVisualNode(dist, parentAlien, shadowScopeId = null, activeShadowRoot = null)
                    }
                    return
                }
                if (isNonVisualElement(node)) return
                val resolvedStyle = cssResolver.resolveElementStyle(node, session.viewportWidth, session.viewportHeight)
                val tag = node.lowerTagName
                val isDisplayContents = node !== document.documentElement &&
                    tag !in REPLACED_CONTENT_TAGS &&
                    (resolvedStyle.mergedStyle.display == CssDisplay.CONTENTS ||
                        resolvedStyle.resolvedExtraProperties["display"] == "contents")
                if (isDisplayContents) {
                    node.alienNode?.let { alienToDom.remove(it) }
                    node.alienNode = null
                    if (node.hasAttribute("hidden")) return
                    if (tag !in CONTROL_FORM_TAGS) {
                        buildSyntheticPseudoElementNode(node, "before")?.let { parentAlien.addChild(it) }
                    }
                    val shadowRoot = node.shadowRoot
                    if (shadowRoot != null && capabilities.isEnabled(WebViewCapabilities.FEATURE_SHADOW_DOM, true)) {
                        for (srChild in shadowRoot.childNodes) {
                            appendVisualNode(srChild, parentAlien, shadowRoot.scopeId, shadowRoot)
                        }
                    } else {
                        for (child in node.childNodes) {
                            appendVisualNode(child, parentAlien, shadowScopeId, activeShadowRoot)
                        }
                    }
                    if (tag !in CONTROL_FORM_TAGS) {
                        buildSyntheticPseudoElementNode(node, "after")?.let { parentAlien.addChild(it) }
                    }
                    return
                }
                val childAlien = syncElementSubtree(node, shadowScopeId, activeShadowRoot, resolvedStyle)
                if (childAlien != null) {
                    parentAlien.addChild(childAlien)
                }
            }
            is WebDomText -> {
                val txt = node.data
                val parentEl = node.parentElement
                val parentWhiteSpace = parentEl?.cachedResolvedElementStyle?.mergedStyle?.whiteSpace
                    ?: parentEl?.computedStyleSnapshot?.get("white-space")?.let { CssWhiteSpace.fromCss(it) }
                val preserveWhitespace = parentWhiteSpace == CssWhiteSpace.PRE ||
                    parentWhiteSpace == CssWhiteSpace.PRE_WRAP ||
                    parentEl?.lowerTagName == "pre"
                val normalized = if (preserveWhitespace) txt else txt.replace(WHITESPACE_REGEX, " ")
                val parentDisp = parentAlien.resolveVisualStyle().display
                val parentIsFlexOrGrid = parentDisp == "flex" || parentDisp == "inline-flex" ||
                    parentDisp == "grid" || parentDisp == "inline-grid"
                if (normalized.isBlank() && (parentWhiteSpace != CssWhiteSpace.PRE || parentIsFlexOrGrid)) {
                    if (!preserveWhitespace && !parentIsFlexOrGrid && normalized.isNotEmpty()) {
                        val prevChild = parentAlien.children.lastOrNull()
                        if (prevChild != null) {
                            val prevDisp = prevChild.resolveVisualStyle().display
                            if (prevChild.tagName == "#text" ||
                                prevDisp == "inline" ||
                                prevDisp == "inline-block" ||
                                prevDisp == "inline-flex" ||
                                prevDisp == "inline-grid"
                            ) {
                                prevChild.attributes["data-trailing-space"] = "true"
                            }
                        }
                    }
                    return
                }
                val textNode = (node.alienNode ?: AlienWidgetNode(
                    componentClassPrefix = "web-text",
                    tagName = "#text",
                    session = session
                ).also { node.alienNode = it })
                if (preserveWhitespace) {
                    textNode.attributes.remove("data-leading-space")
                    textNode.attributes.remove("data-trailing-space")
                } else {
                    if (normalized.startsWith(' ')) {
                        textNode.attributes["data-leading-space"] = "true"
                    } else {
                        textNode.attributes.remove("data-leading-space")
                    }
                    if (normalized.endsWith(' ')) {
                        textNode.attributes["data-trailing-space"] = "true"
                    } else {
                        textNode.attributes.remove("data-trailing-space")
                    }
                }
                textNode.authorComputedStyle = if (parentEl != null && parentEl.alienNode == null) {
                    parentEl.cachedResolvedElementStyle?.computedStyle?.let { cs ->
                        ComputedStyle(
                            textColor = cs.textColor,
                            fontSize = cs.fontSize,
                            fontFamily = cs.fontFamily,
                            fontWeight = cs.fontWeight,
                            fontWeightNumeric = cs.fontWeightNumeric,
                            fontStyle = cs.fontStyle,
                            lineHeight = cs.lineHeight,
                            letterSpacing = cs.letterSpacing,
                            textAlign = cs.textAlign,
                            textDecoration = cs.textDecoration,
                            textTransform = cs.textTransform,
                            whiteSpace = cs.whiteSpace,
                            wordBreak = cs.wordBreak,
                            textShadow = cs.textShadow
                        )
                    }
                } else {
                    null
                }
                val displayText = if (preserveWhitespace) txt else normalized.trim()
                if (textNode.inlineFlowText != displayText || textNode.inlineFlowPreserveWhitespace != preserveWhitespace) {
                    textNode.inlineLineFragments = null
                }
                textNode.inlineFlowText = displayText
                textNode.inlineFlowPreserveWhitespace = preserveWhitespace
                textNode.customMeasure = { availW, _, _ ->
                    val pStyle = parentEl?.alienNode?.resolveVisualStyle() ?: textNode.resolveVisualStyle()
                    val fontPx = pStyle.fontSizePx.coerceAtLeast(8f)
                    val ctx = session.canvas2D.getContext()
                    ctx.save()
                    ctx.setFont(pStyle.fontFamily, fontPx, pStyle.fontWeight, pStyle.italic)
                    ctx.letterSpacingPx = pStyle.letterSpacingPx
                    ctx.wordSpacingPx = pStyle.wordSpacingPx
                    val measuredW = ceil(ctx.measureTextWidth(displayText)).toInt().coerceAtLeast(1)
                    val nowrap = parentWhiteSpace == CssWhiteSpace.NOWRAP ||
                        parentWhiteSpace == CssWhiteSpace.PRE
                    val fm = PlatformFontEngine.fontMetrics(
                        pStyle.fontFamily,
                        fontPx,
                        pStyle.fontWeight,
                        if (pStyle.italic) ImageBufferFontStyle.ITALIC else ImageBufferFontStyle.NORMAL
                    )
                    val lineH = (pStyle.lineHeightPx ?: max(fm.lineHeight, fontPx * 1.25f)).roundToInt()
                        .coerceAtLeast(ceil(fontPx).toInt().coerceAtLeast(1))
                    if (availW <= 0) {
                        val lineCount = if (preserveWhitespace && '\n' in displayText) {
                            displayText.count { it == '\n' } + 1
                        } else {
                            1
                        }
                        val intrinsicW = if (preserveWhitespace && '\n' in displayText) {
                            displayText.split('\n').maxOfOrNull { line ->
                                ceil(ctx.measureTextWidth(line)).toInt()
                            }?.coerceAtLeast(1) ?: 1
                        } else {
                            measuredW
                        }
                        ctx.restore()
                        Size(intrinsicW, lineCount * lineH)
                    } else if (nowrap || (!preserveWhitespace && measuredW <= availW)) {
                        val lineCount = if (preserveWhitespace && '\n' in displayText) {
                            displayText.count { it == '\n' } + 1
                        } else {
                            1
                        }
                        val singleW = if (preserveWhitespace && '\n' in displayText) {
                            displayText.split('\n').maxOfOrNull { line ->
                                ceil(ctx.measureTextWidth(line)).toInt()
                            }?.coerceAtLeast(1) ?: 1
                        } else {
                            measuredW
                        }
                        ctx.restore()
                        Size(if (nowrap) singleW else min(singleW, availW), lineCount * lineH)
                    } else {
                        val breakWords = pStyle.wordBreak == CssWordBreak.BREAK_ALL ||
                            pStyle.wordBreak == CssWordBreak.BREAK_WORD
                        val maxWidthF = availW.toFloat()
                        var lineCount = 0
                        var maxWrappedW = 0
                        for (para in displayText.split('\n')) {
                            if (preserveWhitespace) {
                                val pw = ceil(ctx.measureTextWidth(para)).toInt()
                                if (para.isEmpty() || pw <= availW) {
                                    lineCount++
                                    maxWrappedW = max(maxWrappedW, pw)
                                    continue
                                }
                            }
                            val words = para.split(WHITESPACE_REGEX).filter { it.isNotEmpty() }
                            if (words.isEmpty()) {
                                lineCount++
                                continue
                            }
                            var current = ""
                            for (word in words) {
                                val candidate = if (current.isEmpty()) word else "$current $word"
                                if (ctx.measureTextWidth(candidate) <= maxWidthF + 0.5f) {
                                    current = candidate
                                } else {
                                    if (current.isNotEmpty()) {
                                        lineCount++
                                        maxWrappedW = max(maxWrappedW, ceil(ctx.measureTextWidth(current)).toInt())
                                        current = ""
                                    }
                                    if (breakWords && ctx.measureTextWidth(word) > maxWidthF) {
                                        var chunk = ""
                                        for (ch in word) {
                                            val nextChunk = chunk + ch
                                            if (chunk.isNotEmpty() && ctx.measureTextWidth(nextChunk) > maxWidthF) {
                                                lineCount++
                                                maxWrappedW = max(maxWrappedW, ceil(ctx.measureTextWidth(chunk)).toInt())
                                                chunk = ch.toString()
                                            } else {
                                                chunk = nextChunk
                                            }
                                        }
                                        current = chunk
                                    } else {
                                        current = word
                                    }
                                }
                            }
                            if (current.isNotEmpty()) {
                                lineCount++
                                maxWrappedW = max(maxWrappedW, ceil(ctx.measureTextWidth(current)).toInt())
                            }
                        }
                        ctx.restore()
                        val safeLines = lineCount.coerceAtLeast(1)
                        Size(min(maxWrappedW.coerceAtLeast(1), availW), safeLines * lineH)
                    }
                }
                textNode.customPaint = { ctx, bounds, _ ->
                    val pStyle = parentEl?.alienNode?.resolveVisualStyle() ?: textNode.resolveVisualStyle()
                    val frags = textNode.inlineLineFragments
                    if (!frags.isNullOrEmpty()) {
                        for (frag in frags) {
                            AlienBootstrapPainter.paintText(
                                ctx = ctx,
                                text = frag.text,
                                contentBounds = frag.rect,
                                style = pStyle,
                                verticalCenter = false,
                                maxLines = 1
                            )
                        }
                    } else {
                        AlienBootstrapPainter.paintText(
                            ctx = ctx,
                            text = displayText,
                            contentBounds = bounds,
                            style = pStyle,
                            verticalCenter = false,
                            maxLines = null
                        )
                    }
                }
                parentAlien.addChild(textNode)
            }
        }
    }

    private fun obtainAlienNodeForElement(
        element: WebDomElement,
        shadowScopeId: String?,
        resolvedStyle: WebResolvedElementStyle
    ): AlienWidgetNode {
        val tag = element.lowerTagName
        if (tag == "img") {
            val existing = domToAlienImpl[element] as? ImageAlienImpl
            val impl = existing ?: ImageAlienImpl(session = session).also {
                domToAlienImpl[element] = it
                bindAlienNodeToElement(element, it.node)
            }
            loadImageElementIfNeeded(element)
            configureImageNodePaint(element, impl)
            return impl.node
        }

        if (tag == "canvas") {
            val w = (element.getAttribute("width")?.toIntOrNull() ?: 300).coerceAtLeast(1)
            val h = (element.getAttribute("height")?.toIntOrNull() ?: 150).coerceAtLeast(1)
            for (plugin in WebViewFeaturePluginRegistry.all()) {
                plugin.resizeCanvasBackingIfNeeded(element, w, h, this)?.let { pluginCanvasNode ->
                    return pluginCanvasNode
                }
            }
            // Do NOT eagerly lock <canvas> to 2d before JS calls getContext('2d' | 'webgl' | 'webgl2').
            val placeholder = element.alienNode ?: AlienWidgetNode(
                componentClassPrefix = "web-canvas",
                tagName = "canvas",
                session = session
            ).also { element.alienNode = it }
            placeholder.preferredSize = Size(w, h)
            return placeholder
        }

        if (tag == "iframe") {
            val node = element.alienNode ?: AlienWidgetNode(
                componentClassPrefix = "web-iframe",
                tagName = "iframe",
                session = session
            ).also { bindAlienNodeToElement(element, it) }
            configureIframePaintAndMeasure(element, node)
            return node
        }

        WebFormControlPainter.tryCreateOrUpdateAlienNode(element, this, resolvedStyle)?.let { formNode ->
            return formNode
        }
        WebMathMlLayoutBridge.tryCreateOrUpdateAlienNode(element, this, resolvedStyle)?.let { mathNode ->
            return mathNode
        }

        for (plugin in WebViewFeaturePluginRegistry.all()) {
            plugin.createAlienNodeForElement(element, this, resolvedStyle)?.let { pluginNode ->
                return pluginNode
            }
        }

        val node = element.alienNode ?: AlienWidgetNode(
            componentClassPrefix = if (tag == "body" || tag == "html") "" else "web-$tag",
            tagName = tag,
            session = session
        ).also {
            element.alienNode = it
            configureControlPaintAndMeasureIfNeeded(element, it)
        }
        @Suppress("UNUSED_VARIABLE")
        val unused = shadowScopeId
        return node
    }

    private fun parseHtmlPixelAttribute(raw: String?): Int? {
        val trimmed = raw?.trim()?.lowercase() ?: return null
        if (trimmed.isEmpty() || trimmed.endsWith("%")) return null
        val numStr = if (trimmed.endsWith("px")) trimmed.dropLast(2).trim() else trimmed
        return numStr.toIntOrNull()?.takeIf { it >= 0 }
            ?: numStr.toFloatOrNull()?.roundToInt()?.takeIf { it >= 0 }
    }

    private fun configureIframePaintAndMeasure(element: WebDomElement, node: AlienWidgetNode) {
        val wAttr = parseHtmlPixelAttribute(element.getAttribute("width"))
        val hAttr = parseHtmlPixelAttribute(element.getAttribute("height"))
        node.intrinsicWidth = wAttr?.toFloat() ?: 300f
        node.intrinsicHeight = hAttr?.toFloat() ?: 150f
        node.customMeasure = null
        node.customPaint = { ctx, bounds, style ->
            val insetL = style.padding.left + style.borderLeftWidthPx.roundToInt()
            val insetT = style.padding.top + style.borderTopWidthPx.roundToInt()
            val insetR = style.padding.right + style.borderRightWidthPx.roundToInt()
            val insetB = style.padding.bottom + style.borderBottomWidthPx.roundToInt()
            val innerX = bounds.x + insetL
            val innerY = bounds.y + insetT
            val innerW = (bounds.width - insetL - insetR).coerceAtLeast(1)
            val innerH = (bounds.height - insetT - insetB).coerceAtLeast(1)
            val sub = iframeSubEngines[element]
            if (sub != null && iframePaintDepth < 8) {
                iframePaintDepth++
                try {
                    if (sub.session.viewportWidth != innerW || sub.session.viewportHeight != innerH) {
                        sub.resizeViewport(innerW, innerH)
                    }
                    sub.ensureLayoutSynced()
                    sub.renderAndConsumeDirtyTiles(fullFrame = (sub.frameSequence == 0L))
                    ctx.save()
                    ctx.beginPath()
                    ctx.rect(innerX.toFloat(), innerY.toFloat(), innerW.toFloat(), innerH.toFloat())
                    ctx.clip()
                    ctx.drawImage(
                        sub.session.offscreenBuffer,
                        innerX.toFloat(),
                        innerY.toFloat(),
                        innerW.toFloat(),
                        innerH.toFloat()
                    )
                    ctx.restore()
                } finally {
                    iframePaintDepth--
                }
            }
        }
    }

    private fun configureControlPaintAndMeasureIfNeeded(element: WebDomElement, node: AlienWidgetNode) {
        val tag = element.lowerTagName
        if (tag == "input" || tag == "button" || tag == "textarea" || tag == "select") {
            if (tag == "input" || tag == "textarea" || tag == "select") {
                node.customMeasure = { _, _, style ->
                    val isCheckRadio = tag == "input" && (element.inputType == "checkbox" || element.inputType == "radio")
                    if (isCheckRadio) {
                        Size(16, 16)
                    } else {
                        val textLabel = when (tag) {
                            "input" -> element.value.ifEmpty { element.getAttribute("placeholder").orEmpty() }
                            "textarea" -> element.value.ifEmpty { element.getAttribute("placeholder").orEmpty() }
                            "select" -> (element.collectOptions().firstOrNull { it.checked }
                                ?: element.collectOptions().firstOrNull())?.textContent.orEmpty()
                            else -> ""
                        }
                        val padX = style.padding.left + style.padding.right + (if (tag == "select") 24 else 12)
                        val padY = style.padding.top + style.padding.bottom + 8
                        val estW = max(60, (textLabel.length * style.fontSizePx * 0.55f).roundToInt() + padX)
                        val estH = max(if (tag == "textarea") 48 else 24, (style.fontSizePx * 1.4f).roundToInt() + padY)
                        Size(estW, estH)
                    }
                }
            }
            node.customPaint = { ctx, bounds, style ->
                val resolved = element.cachedResolvedElementStyle
                val extra = resolved?.resolvedExtraProperties.orEmpty()
                val appearanceRaw = (extra["appearance"] ?: extra["-webkit-appearance"])?.trim()?.lowercase()
                val appearanceNone = appearanceRaw == "none"

                val authorHasBorder = resolved != null && (
                    resolved.authorStyle.borderWidth != null ||
                        resolved.authorStyle.borderTopWidth != null ||
                        resolved.authorStyle.borderRightWidth != null ||
                        resolved.authorStyle.borderBottomWidth != null ||
                        resolved.authorStyle.borderLeftWidth != null ||
                        resolved.authorStyle.borderStyle != null ||
                        resolved.authorStyle.borderTopStyle != null ||
                        resolved.authorStyle.borderRightStyle != null ||
                        resolved.authorStyle.borderBottomStyle != null ||
                        resolved.authorStyle.borderLeftStyle != null ||
                        resolved.inlineStyle.borderWidth != null ||
                        resolved.inlineStyle.borderTopWidth != null ||
                        resolved.inlineStyle.borderRightWidth != null ||
                        resolved.inlineStyle.borderBottomWidth != null ||
                        resolved.inlineStyle.borderLeftWidth != null ||
                        resolved.inlineStyle.borderStyle != null ||
                        resolved.inlineStyle.borderTopStyle != null ||
                        resolved.inlineStyle.borderRightStyle != null ||
                        resolved.inlineStyle.borderBottomStyle != null ||
                        resolved.inlineStyle.borderLeftStyle != null ||
                        BORDER_EXTRA_KEYS.any { it in extra }
                    )
                val authorHasBg = resolved != null && (
                    resolved.authorStyle.backgroundColor != null ||
                        resolved.authorStyle.backgroundImage != null ||
                        resolved.inlineStyle.backgroundColor != null ||
                        resolved.inlineStyle.backgroundImage != null ||
                        "background" in extra ||
                        "background-color" in extra ||
                        "background-image" in extra
                    )

                val isCheckRadio = tag == "input" && (element.inputType == "checkbox" || element.inputType == "radio")

                // Draw subtle UA control frame ONLY when appearance != none and author hasn't styled border/background
                if (!appearanceNone && !isCheckRadio && bounds.width > 1 && bounds.height > 1) {
                    val radii = AlienBootstrapPainter.resolveCornerRadii(
                        bounds.width.toFloat(),
                        bounds.height.toFloat(),
                        style
                    )
                    val hasRadius = radii.any { it > 0.5f }
                    if (!authorHasBg) {
                        val defaultFill = if (tag == "button") RgbaColor(239, 239, 239, 255) else RgbaColor.WHITE
                        ctx.setFillColor(defaultFill)
                        if (hasRadius) {
                            AlienBootstrapPainter.fillCornerRoundedRect(
                                ctx,
                                bounds.x.toFloat(),
                                bounds.y.toFloat(),
                                bounds.width.toFloat(),
                                bounds.height.toFloat(),
                                radii[0],
                                radii[1],
                                radii[2],
                                radii[3]
                            )
                        } else {
                            ctx.fillRect(bounds.x.toFloat(), bounds.y.toFloat(), bounds.width.toFloat(), bounds.height.toFloat())
                        }
                    }
                    if (!authorHasBorder) {
                        ctx.setStrokeColor(if (element.isFocusedState) RgbaColor(0, 102, 204, 255) else RgbaColor(118, 118, 118, 255))
                        ctx.lineWidth = 1f
                        if (hasRadius) {
                            AlienBootstrapPainter.strokeCornerRoundedRect(
                                ctx,
                                bounds.x + 0.5f,
                                bounds.y + 0.5f,
                                (bounds.width - 1).coerceAtLeast(1).toFloat(),
                                (bounds.height - 1).coerceAtLeast(1).toFloat(),
                                radii[0],
                                radii[1],
                                radii[2],
                                radii[3]
                            )
                        } else {
                            ctx.strokeRect(
                                bounds.x + 0.5f,
                                bounds.y + 0.5f,
                                (bounds.width - 1).coerceAtLeast(1).toFloat(),
                                (bounds.height - 1).coerceAtLeast(1).toFloat()
                            )
                        }
                    }
                }

                when {
                    tag == "button" -> {
                        // Child #text / descendant nodes render <button> text cleanly once; never double-paint!
                    }
                    isCheckRadio -> {
                        val isRadio = element.inputType == "radio"
                        val cx = bounds.x + bounds.width * 0.5f
                        val cy = bounds.y + bounds.height * 0.5f
                        val r = (min(bounds.width, bounds.height) * 0.5f - 1f).coerceAtLeast(3f)
                        if (!appearanceNone) {
                            ctx.lineWidth = 1.5f
                            if (isRadio) {
                                ctx.setStrokeColor(if (element.checked) RgbaColor(0, 120, 215, 255) else RgbaColor(118, 118, 118, 255))
                                ctx.beginPath()
                                ctx.arc(cx, cy, r, 0f, (PI * 2.0).toFloat())
                                ctx.stroke()
                                if (element.checked) {
                                    ctx.setFillColor(RgbaColor(0, 120, 215, 255))
                                    ctx.beginPath()
                                    ctx.arc(cx, cy, (r * 0.5f).coerceAtLeast(2f), 0f, (PI * 2.0).toFloat())
                                    ctx.fill()
                                }
                            } else if (element.checked) {
                                ctx.setFillColor(RgbaColor(0, 120, 215, 255))
                                ctx.fillRect(bounds.x.toFloat(), bounds.y.toFloat(), bounds.width.toFloat(), bounds.height.toFloat())
                                ctx.setStrokeColor(RgbaColor.WHITE)
                                ctx.beginPath()
                                ctx.moveTo(bounds.x + bounds.width * 0.22f, bounds.y + bounds.height * 0.52f)
                                ctx.lineTo(bounds.x + bounds.width * 0.44f, bounds.y + bounds.height * 0.74f)
                                ctx.lineTo(bounds.x + bounds.width * 0.80f, bounds.y + bounds.height * 0.28f)
                                ctx.stroke()
                            } else {
                                ctx.setStrokeColor(RgbaColor(118, 118, 118, 255))
                                ctx.strokeRect(bounds.x + 0.5f, bounds.y + 0.5f, (bounds.width - 1).toFloat(), (bounds.height - 1).toFloat())
                            }
                        }
                    }
                    tag == "select" -> {
                        val selectedText = (element.collectOptions().firstOrNull { it.checked }
                            ?: element.collectOptions().firstOrNull())?.textContent.orEmpty()
                        val textBounds = Rect(
                            bounds.x + 6,
                            bounds.y,
                            (bounds.width - if (appearanceNone) 12 else 22).coerceAtLeast(0),
                            bounds.height
                        )
                        if (selectedText.isNotEmpty() && textBounds.width > 0) {
                            AlienBootstrapPainter.paintText(
                                ctx = ctx,
                                text = selectedText,
                                contentBounds = textBounds,
                                style = style,
                                verticalCenter = true,
                                maxLines = 1
                            )
                        }
                        if (!appearanceNone && bounds.width > 16) {
                            val ax = bounds.x + bounds.width - 12f
                            val ay = bounds.y + bounds.height * 0.5f - 2f
                            ctx.setFillColor(style.textColor)
                            ctx.beginPath()
                            ctx.moveTo(ax, ay)
                            ctx.lineTo(ax + 7f, ay)
                            ctx.lineTo(ax + 3.5f, ay + 5f)
                            ctx.closePath()
                            ctx.fill()
                        }
                    }
                    else -> {
                        val rawVal = if (tag == "input" && element.inputType == "password") {
                            "*".repeat(element.value.length)
                        } else {
                            element.value
                        }
                        val placeholderText = element.getAttribute("placeholder").orEmpty()
                        val textToDraw = if (rawVal.isNotEmpty()) rawVal else placeholderText
                        if (textToDraw.isNotEmpty()) {
                            val drawStyle = if (rawVal.isEmpty()) {
                                val phResolved = cssResolver.resolveElementStyle(
                                    element,
                                    session.viewportWidth,
                                    session.viewportHeight,
                                    pseudoElement = "placeholder"
                                )
                                val phColor = phResolved.authorStyle.color ?: RgbaColor(117, 117, 117, 255)
                                val phOpacity = phResolved.authorStyle.opacity ?: 1f
                                style.copy(textColor = phColor, opacity = (style.opacity * phOpacity).coerceIn(0f, 1f))
                            } else {
                                style
                            }
                            val padBounds = Rect(
                                bounds.x + 6,
                                bounds.y + (if (tag == "textarea") 4 else 0),
                                (bounds.width - 12).coerceAtLeast(0),
                                (bounds.height - (if (tag == "textarea") 8 else 0)).coerceAtLeast(0)
                            )
                            AlienBootstrapPainter.paintText(
                                ctx = ctx,
                                text = textToDraw,
                                contentBounds = padBounds,
                                style = drawStyle,
                                verticalCenter = tag != "textarea",
                                maxLines = if (tag == "textarea") null else 1
                            )
                        }
                    }
                }
            }
        }
    }

    fun bindAlienNodeToElement(element: WebDomElement, node: AlienWidgetNode) {
        element.alienNode = node
        alienToDom[node] = element
    }

    private fun syncElementAttributesAndStyleToAlien(
        element: WebDomElement,
        node: AlienWidgetNode,
        shadowScopeId: String?,
        resolvedStyle: WebResolvedElementStyle
    ) {
        node.attributes.clear()
        for ((k, v) in element.attributesMap) {
            node.attributes[k] = v
        }
        if (shadowScopeId != null) {
            node.attributes["data-gui-shadow-scope"] = shadowScopeId
        }
        element.shadowRoot?.let { sr ->
            node.attributes["data-gui-shadow-host"] = sr.scopeId
        }
        node.styleSnapshot = node.styleSnapshot.copy(
            customClasses = element.classOrder.toSet(),
            componentPrefix = if (element.lowerTagName == "body" || element.lowerTagName == "html") "" else "web-${element.lowerTagName}"
        )
        node.hoveredState = element.isHoveredState
        node.focusedState = element.isFocusedState
        node.textContentForSelector = element.childNodes.any { it is WebDomText && it.data.isNotBlank() }

        val containTokens = resolvedStyle.resolvedExtraProperties["contain"]
            ?.trim()
            ?.lowercase()
            ?.split(WHITESPACE_REGEX)
            .orEmpty()
        val hasPaintContainment = "paint" in containTokens || "content" in containTokens || "strict" in containTokens

        val rawComputed = resolvedStyle.computedStyle
        val unobstructedViewportH = (session.viewportHeight - contentInsets.top - contentInsets.bottom).coerceAtLeast(1)
        val targetComputed = when {
            element === document.documentElement -> rawComputed.copy(
                overflow = OverflowBehavior.VISIBLE,
                overflowX = OverflowBehavior.VISIBLE,
                overflowY = OverflowBehavior.VISIBLE,
                width = rawComputed.width ?: CssLength.PERCENT_100,
                minHeight = rawComputed.minHeight ?: CssLength.px(unobstructedViewportH.toFloat())
            )
            element === document.body -> {
                val docSt = document.documentElement?.let {
                    cssResolver.resolveElementStyle(it, session.viewportWidth, session.viewportHeight).mergedStyle
                }
                val docHasOverflowX = (docSt?.overflowX ?: docSt?.overflow)?.let { it != OverflowBehavior.VISIBLE } == true
                val docHasOverflowY = (docSt?.overflowY ?: docSt?.overflow)?.let { it != OverflowBehavior.VISIBLE } == true
                val docHasOverflow = docHasOverflowX || docHasOverflowY
                rawComputed.copy(
                    overflow = if (!docHasOverflow) OverflowBehavior.VISIBLE else rawComputed.overflow,
                    overflowX = if (!docHasOverflow) OverflowBehavior.VISIBLE else rawComputed.overflowX,
                    overflowY = if (!docHasOverflow) OverflowBehavior.VISIBLE else rawComputed.overflowY,
                    width = rawComputed.width ?: CssLength.PERCENT_100,
                    minHeight = rawComputed.minHeight ?: CssLength.PERCENT_100
                )
            }
            else -> if (hasPaintContainment) {
                val baseOv = rawComputed.overflow
                val effX = rawComputed.overflowX ?: baseOv
                val effY = rawComputed.overflowY ?: baseOv
                rawComputed.copy(
                    overflowX = if (effX == null || effX == OverflowBehavior.VISIBLE) OverflowBehavior.CLIP else effX,
                    overflowY = if (effY == null || effY == OverflowBehavior.VISIBLE) OverflowBehavior.CLIP else effY
                )
            } else {
                rawComputed
            }
        }
        val hasAuthorStyle = !resolvedStyle.mergedStyle.isEmpty() ||
            hasPaintContainment ||
            element === document.documentElement ||
            element === document.body
        val effectiveComputed = applyBackgroundGradientsToNode(node, targetComputed)
        if (lastSyncedComputedStyle[element] != effectiveComputed) {
            lastSyncedComputedStyle[element] = effectiveComputed
            node.authorComputedStyle = if (hasAuthorStyle) effectiveComputed else null
        }
        node.maskImageBuffer = resolveMaskImageBuffer(resolvedStyle.resolvedExtraProperties)
        node.suppressVisualPaintForZeroClip = isZeroAreaClip(resolvedStyle)
        val disp = resolvedStyle.mergedStyle.display
        val extraDisp = resolvedStyle.resolvedExtraProperties["display"]
        node.visible = disp != CssDisplay.NONE &&
            extraDisp != "none" &&
            !element.hasAttribute("hidden") &&
            !isHiddenByClosedDetails(element)
        val scrollTargetNode = if (element === document.documentElement) session.rootNode else node
        if (scrollTargetNode.bounds.width > 0 && scrollTargetNode.bounds.height > 0 && scrollTargetNode.scrollHeight > 0) {
            val sx = element.scrollLeftPx.roundToInt()
            val sy = element.scrollTopPx.roundToInt()
            if (scrollTargetNode.scrollOffsetX != sx || scrollTargetNode.scrollOffsetY != sy) {
                scrollTargetNode.scrollTo(sx, sy)
                element.scrollLeftPx = scrollTargetNode.scrollOffsetX.toDouble()
                element.scrollTopPx = scrollTargetNode.scrollOffsetY.toDouble()
            }
        }
    }

    private fun syncLayoutBoundsBackToDom() {
        fun walk(node: WebDomNode) {
            if (node is WebDomElement) {
                val a = node.alienNode
                if (a != null) {
                    node.cachedLayoutX = a.bounds.x.toDouble()
                    node.cachedLayoutY = a.bounds.y.toDouble()
                    node.cachedLayoutWidth = a.bounds.width.toDouble()
                    node.cachedLayoutHeight = a.bounds.height.toDouble()
                } else {
                    node.cachedLayoutX = 0.0
                    node.cachedLayoutY = 0.0
                    node.cachedLayoutWidth = 0.0
                    node.cachedLayoutHeight = 0.0
                }
                node.shadowRoot?.let { walk(it) }
            }
            for (c in node.childNodes) walk(c)
        }
        document.documentElement?.let { docEl ->
            walk(docEl)
            docEl.scrollLeftPx = session.rootNode.scrollOffsetX.toDouble()
            docEl.scrollTopPx = session.rootNode.scrollOffsetY.toDouble()
        }
    }

    private fun installDocumentHooks(doc: WebDomDocument) {
        doc.cookieGetter = { resourceLoader.cookieJar.documentCookieString(doc.url) }
        doc.cookieSetter = { assignment -> resourceLoader.cookieJar.setDocumentCookie(doc.url, assignment) }
        doc.onDomChanged = {
            styleDirty = true
            domTreeDirty = true
            session.requestLayoutAndRepaint()
            onDocumentMutated?.invoke()
        }
        doc.elementFromPointProvider = { x, y -> hitTestElement(x, y) }
        doc.elementsFromPointProvider = { x, y -> hitTestElements(x, y) }
    }

    fun disposeDocumentResources() {
        for (subEngine in iframeSubEngines.values) {
            try {
                subEngine.onDocumentMutated = null
                subEngine.dispose()
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                println("[GenericUI WebView] Error disposing iframe sub-engine: ${t.message}")
            }
        }
        iframeSubEngines.clear()
        val plugins = WebViewFeaturePluginRegistry.all()
        for ((element, impl) in domToAlienImpl.toList()) {
            val handledByPlugin = plugins.any { it.disposeElementBacking(element, impl) }
            if (!handledByPlugin) {
                if (impl is ImageAlienImpl) {
                    impl.dispose()
                }
            }
        }
        domToAlienImpl.clear()
        alienToDom.clear()
        lastSyncedComputedStyle.clear()
        loadedStylesheetNodes.clear()
        loadedMediaSrcByElement.clear()
        decodedMaskImageCache.clear()
        beforePseudoNodes.clear()
        afterPseudoNodes.clear()
        lastStylesheetFingerprint = ""
        for (plugin in plugins) {
            plugin.onDocumentDisposed(this)
        }
    }

    private fun applyBackgroundGradientsToNode(
        node: AlienWidgetNode,
        computed: ComputedStyle
    ): ComputedStyle {
        val bgImg = computed.backgroundImage
        if (bgImg != null && bgImg.layers.isNotEmpty()) {
            node.extraBackgroundGradients = bgImg.layers.drop(1).mapNotNull { it.gradient }
            return computed.copy(backgroundImage = bgImg.layers.first())
        }
        node.extraBackgroundGradients = emptyList()
        return computed
    }

    private fun resolveMaskImageBuffer(extraProps: Map<String, String>): ImageBuffer? {
        val rawMask = extraProps["mask-image"]?.trim()?.takeIf { it.isNotEmpty() }
            ?: extraProps["-webkit-mask-image"]?.trim()?.takeIf { it.isNotEmpty() }
            ?: extraProps["mask"]?.trim()?.takeIf { it.isNotEmpty() }
            ?: return null
        if (rawMask.equals("none", ignoreCase = true)) return null
        val rawUrl = extractFirstCssUrl(rawMask) ?: return null
        if (rawUrl.isEmpty() || rawUrl.equals("none", ignoreCase = true)) return null

        val docBaseUrl = resolveDocumentBaseUrl()
        val resolvedUrl = resourceLoader.resolveUrl(rawUrl, docBaseUrl)
        if (decodedMaskImageCache.containsKey(resolvedUrl)) {
            return decodedMaskImageCache[resolvedUrl]
        }
        val decoded = try {
            val res = resourceLoader.loadSubresourceSync(resolvedUrl, docBaseUrl)
            if (!res.ok) {
                null
            } else {
                val bytes = res.bytes
                val customBuffer = WebViewFeaturePluginRegistry.all().firstNotNullOfOrNull {
                    it.decodeCustomImageBytes(bytes, res.mimeType, resolvedUrl, this)
                }
                if (customBuffer != null) {
                    customBuffer
                } else {
                    val lowerPath = resolvedUrl.substringBefore('?').substringBefore('#').trim().lowercase()
                    val isSvgResource = res.mimeType.contains("svg", ignoreCase = true) ||
                        lowerPath.endsWith(".svg") ||
                        ImageFormat.detectFromHeader(bytes) == ImageFormat.SVG
                    if (!capabilities.isEnabled(WebViewCapabilities.FEATURE_SVG, true) && isSvgResource) {
                        null
                    } else if (ImageFormat.detectFromHeader(bytes) == ImageFormat.UNKNOWN) {
                        null
                    } else {
                        ImageLoader.loadFromBytes(bytes)
                    }
                }
            }
        } catch (t: Throwable) {
            onDiagnosticMessage?.invoke("warn", "Failed to decode CSS mask-image '$resolvedUrl': ${t.message}")
            null
        }
        decodedMaskImageCache[resolvedUrl] = decoded
        return decoded
    }

    private fun extractFirstCssUrl(rawValue: String): String? {
        val idx = rawValue.indexOf("url(", ignoreCase = true)
        if (idx < 0) return null
        var i = idx + 4
        val len = rawValue.length
        while (i < len && rawValue[i].isWhitespace()) i++
        if (i >= len) return null
        val quote = rawValue[i]
        if (quote == '"' || quote == '\'') {
            i++
            val sb = StringBuilder()
            while (i < len) {
                val ch = rawValue[i]
                if (ch == '\\' && i + 1 < len) {
                    sb.append(rawValue[i + 1])
                    i += 2
                    continue
                }
                if (ch == quote) break
                sb.append(ch)
                i++
            }
            return sb.toString().trim()
        }
        var paren = 1
        val start = i
        while (i < len && paren > 0) {
            when (rawValue[i]) {
                '(' -> paren++
                ')' -> paren--
            }
            if (paren > 0) i++
        }
        return rawValue.substring(start, i).trim()
    }

    private fun isZeroAreaClip(resolvedStyle: WebResolvedElementStyle): Boolean {
        val extra = resolvedStyle.resolvedExtraProperties
        val rawClip = extra["clip"]?.trim()
        if (!rawClip.isNullOrEmpty() && !rawClip.equals("auto", ignoreCase = true)) {
            if (isZeroRectClip(rawClip, resolvedStyle.fontSizePx)) return true
        }
        val rawClipPath = (extra["clip-path"] ?: extra["-webkit-clip-path"])?.trim()
        if (!rawClipPath.isNullOrEmpty() && !rawClipPath.equals("none", ignoreCase = true)) {
            if (isZeroClipPath(rawClipPath, resolvedStyle)) return true
        }
        return false
    }

    private fun isZeroRectClip(rawClip: String, fontSizePx: Float): Boolean {
        if (!rawClip.startsWith("rect(", ignoreCase = true) || !rawClip.endsWith(")")) return false
        val inner = rawClip.substring(5, rawClip.length - 1).trim()
        val commaParts = inner.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val parts = if (commaParts.size == 4) commaParts else inner.split(WHITESPACE_REGEX).filter { it.isNotEmpty() }
        if (parts.size != 4) return false

        val rootFontPx = document.documentElement?.resolvedFontSizePx ?: 16f
        val vw = session.viewportWidth.toFloat()
        val vh = session.viewportHeight.toFloat()
        fun parseEdge(tok: String): Float? {
            val t = tok.trim()
            if (t.equals("auto", ignoreCase = true)) return null
            return WebCssMathEvaluator.evaluateLengthPx(t, fontSizePx, rootFontPx, 0f, vw, vh)
        }
        val top = parseEdge(parts[0])
        val right = parseEdge(parts[1])
        val bottom = parseEdge(parts[2])
        val left = parseEdge(parts[3])
        val effTop = top ?: 0f
        val effLeft = left ?: 0f
        return (bottom != null && bottom <= effTop) || (right != null && right <= effLeft)
    }

    private fun isZeroClipPath(rawClipPath: String, resolvedStyle: WebResolvedElementStyle): Boolean {
        val lower = rawClipPath.lowercase()
        val rootFontPx = document.documentElement?.resolvedFontSizePx ?: 16f
        val fontSizePx = resolvedStyle.fontSizePx
        val vw = session.viewportWidth.toFloat()
        val vh = session.viewportHeight.toFloat()

        if (lower.startsWith("inset(") && rawClipPath.endsWith(")")) {
            val inner = rawClipPath.substring(6, rawClipPath.length - 1).trim()
            val roundIdx = inner.indexOf(" round ", ignoreCase = true)
            val edgesRaw = (if (roundIdx >= 0) inner.substring(0, roundIdx) else inner).trim()
            if (edgesRaw.isEmpty()) return false
            val tokens = edgesRaw.split(WHITESPACE_REGEX).filter { it.isNotEmpty() }
            if (tokens.isEmpty() || tokens.size > 4) return false
            val topTok = tokens[0]
            val rightTok = tokens.getOrElse(1) { topTok }
            val bottomTok = tokens.getOrElse(2) { topTok }
            val leftTok = tokens.getOrElse(3) { rightTok }

            fun parsePct(tok: String): Float? =
                if (tok.endsWith("%")) tok.dropLast(1).toFloatOrNull() else null

            val topPct = parsePct(topTok)
            val bottomPct = parsePct(bottomTok)
            val leftPct = parsePct(leftTok)
            val rightPct = parsePct(rightTok)
            if (topPct != null && bottomPct != null && topPct + bottomPct >= 100f) return true
            if (leftPct != null && rightPct != null && leftPct + rightPct >= 100f) return true

            val boxW = resolvedStyle.mergedStyle.width?.resolvePx(
                com.nexustools.genericui.style.css.CssResolveContext(fontSizePx, rootFontPx, vw, vw, vh)
            )
            val boxH = resolvedStyle.mergedStyle.height?.resolvePx(
                com.nexustools.genericui.style.css.CssResolveContext(fontSizePx, rootFontPx, vh, vw, vh)
            )
            if (boxH != null && boxH > 0f) {
                val topPx = WebCssMathEvaluator.evaluateLengthPx(topTok, fontSizePx, rootFontPx, boxH, vw, vh)
                val bottomPx = WebCssMathEvaluator.evaluateLengthPx(bottomTok, fontSizePx, rootFontPx, boxH, vw, vh)
                if (topPx != null && bottomPx != null && topPx + bottomPx >= boxH) return true
            }
            if (boxW != null && boxW > 0f) {
                val leftPx = WebCssMathEvaluator.evaluateLengthPx(leftTok, fontSizePx, rootFontPx, boxW, vw, vh)
                val rightPx = WebCssMathEvaluator.evaluateLengthPx(rightTok, fontSizePx, rootFontPx, boxW, vw, vh)
                if (leftPx != null && rightPx != null && leftPx + rightPx >= boxW) return true
            }
            return false
        }

        if (lower.startsWith("circle(") && rawClipPath.endsWith(")")) {
            val inner = rawClipPath.substring(7, rawClipPath.length - 1).trim()
            val radiusTok = inner.substringBefore(" at ").trim()
            val rPx = WebCssMathEvaluator.evaluateLengthPx(radiusTok, fontSizePx, rootFontPx, 100f, vw, vh)
            return rPx != null && rPx <= 0f
        }

        if (lower.startsWith("ellipse(") && rawClipPath.endsWith(")")) {
            val inner = rawClipPath.substring(8, rawClipPath.length - 1).trim()
            val radiiToks = inner.substringBefore(" at ").trim().split(WHITESPACE_REGEX).filter { it.isNotEmpty() }
            if (radiiToks.size >= 2) {
                val rx = WebCssMathEvaluator.evaluateLengthPx(radiiToks[0], fontSizePx, rootFontPx, 100f, vw, vh)
                val ry = WebCssMathEvaluator.evaluateLengthPx(radiiToks[1], fontSizePx, rootFontPx, 100f, vw, vh)
                return (rx != null && rx <= 0f) || (ry != null && ry <= 0f)
            }
        }
        return false
    }

    private fun isHiddenByClosedDetails(node: WebDomNode): Boolean {
        var cur: WebDomNode = node
        var parent = cur.parentNode as? WebDomElement
        while (parent != null) {
            if (parent.lowerTagName == "details" && !parent.hasAttribute("open")) {
                val firstSummary = parent.children.firstOrNull { it.lowerTagName == "summary" }
                if (cur !== firstSummary) {
                    return true
                }
            }
            cur = parent
            parent = parent.parentElement
        }
        return false
    }

    fun dispose() {
        disposeDocumentResources()
        session.canvas2D.dispose()
    }
}
