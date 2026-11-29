package com.nexustools.genericui.ext.webview.desktop.engine

import com.nexustools.genericui.component.media.Canvas2D
import com.nexustools.genericui.component.media.Canvas3D
import com.nexustools.genericui.component.media.Canvas3DConfig
import com.nexustools.genericui.component.media.GLContextAttributes
import com.nexustools.genericui.component.media.GLContextVersion
import com.nexustools.genericui.component.media.VideoPlayer
import com.nexustools.genericui.ext.alien.AlienBootstrapPainter
import com.nexustools.genericui.ext.alien.AlienDirtyTile
import com.nexustools.genericui.ext.alien.AlienExtension
import com.nexustools.genericui.ext.alien.AlienRenderSession
import com.nexustools.genericui.ext.alien.AlienWidgetNode
import com.nexustools.genericui.ext.alien.impl.ImageAlienImpl
import com.nexustools.genericui.ext.canvas2d.alien.Canvas2DAlienImpl
import com.nexustools.genericui.ext.canvas3d.alien.AlienOffscreenGlContext
import com.nexustools.genericui.ext.canvas3d.alien.Canvas3DAlienImpl
import com.nexustools.genericui.ext.gpu.GpuAccelerationPolicy
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer2DContext
import com.nexustools.genericui.ext.media.alien.VideoPlayerAlienImpl
import com.nexustools.genericui.ext.svg.Svg
import com.nexustools.genericui.ext.svg.alien.SvgAlienImpl
import com.nexustools.genericui.ext.webview.desktop.dom.WebCssStyleSheetModel
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomDocument
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomNode
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomShadowRoot
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomText
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageColorSpace
import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.css.CssWhiteSpace
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.ext.webview.desktop.css.WebCssMediaL4Evaluator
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
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Coordinates the headless [AlienRenderSession], companion extensions (`SvgAlienImpl`,
 * `Canvas2DAlienImpl`, `Canvas3DAlienImpl`, `VideoPlayerAlienImpl`), [ImageLoader],
 * [WebCssCascadeResolver], and bidirectional [WebDomDocument] <-> [AlienWidgetNode] synchronization
 * inside an isolated desktop WebView worker OS process.
 */
class WebAlienDocumentEngine(
    initialWidth: Int,
    initialHeight: Int,
    val capabilities: WebViewResolvedCapabilities,
    allowFileAccess: Boolean,
    cssBinaryCache: WebCssBinaryCache = WebCssBinaryCache()
) {
    companion object {
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val VIEWBOX_SPLIT_REGEX = Regex("[\\s,]+")
        private val NUMBER_REGEX = Regex("-?\\d+(?:\\.\\d+)?")
    }

    val hostFactory: WorkerAlienHostFactory = WorkerAlienHostFactory()
    val session: AlienRenderSession = AlienRenderSession(
        hostFactory = hostFactory,
        initialWidth = initialWidth.coerceAtLeast(1),
        initialHeight = initialHeight.coerceAtLeast(1),
        offscreenOnly = true
    )

    val resourceLoader: WebResourceLoader = WebResourceLoader(
        allowFileAccess = allowFileAccess
    )

    val cssResolver: WebCssCascadeResolver = WebCssCascadeResolver(
        resourceLoader = resourceLoader,
        binaryCache = cssBinaryCache
    ) { level, msg ->
        onDiagnosticMessage?.invoke(level, msg)
    }
    val audioEngines: MutableList<WebAudioEngine> = ArrayList()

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

    var document: WebDomDocument = WebDomDocument("about:blank", capabilities.storage)
        private set

    var frameSequence: Long = 0L
        private set

    private val domToAlienImpl = LinkedHashMap<WebDomElement, Any>()
    private val alienToDom = LinkedHashMap<AlienWidgetNode, WebDomElement>()
    private val lastSyncedComputedStyle = LinkedHashMap<WebDomElement, ComputedStyle>()
    private val loadedStylesheetNodes = LinkedHashMap<WebDomElement, WebCssStyleSheetModel>()
    private val loadedMediaSrcByElement = LinkedHashMap<WebDomElement, String>()
    private val loadedSvgMarkupByElement = LinkedHashMap<WebDomElement, String>()
    private val beforePseudoNodes = LinkedHashMap<WebDomElement, AlienWidgetNode>()
    private val afterPseudoNodes = LinkedHashMap<WebDomElement, AlienWidgetNode>()
    internal val parsedTextTracksByMediaElement = LinkedHashMap<WebDomElement, MutableList<Pair<String, List<WebVttCue>>>>()

    var onImageEvent: ((WebDomElement, String) -> Unit)? = null
    var onMediaEvent: ((WebDomElement, String) -> Unit)? = null
    var onDiagnosticMessage: ((String, String) -> Unit)? = null

    private var styleDirty: Boolean = true
    private var domTreeDirty: Boolean = true
    private var lastStylesheetFingerprint: String = ""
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

    fun resolveDocumentBaseUrl(fallbackUrl: String = document.url): String {
        val baseEl = document.head?.children?.firstOrNull { it.lowerTagName == "base" && !it.getAttribute("href").isNullOrBlank() }
            ?: document.documentElement?.children?.firstOrNull { it.lowerTagName == "base" && !it.getAttribute("href").isNullOrBlank() }
        val href = baseEl?.getAttribute("href")?.trim()?.takeIf { it.isNotEmpty() } ?: return fallbackUrl
        return try {
            resourceLoader.resolveUrl(href, fallbackUrl)
        } catch (_: Throwable) {
            fallbackUrl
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
            } catch (_: Throwable) {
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

    fun ensureLayoutSynced() {
        if (styleDirty) {
            syncStylesheetsFromDom()
            styleDirty = false
        }
        if (domTreeDirty) {
            syncDomTreeToAlien()
            domTreeDirty = false
        }
        if (session.isLayoutDirty) {
            session.layoutEngine.performLayout(
                root = session.rootNode,
                viewportWidth = session.viewportWidth,
                viewportHeight = session.viewportHeight,
                updateTracker = session.repaintManager.updateTracker
            )
            session.isLayoutDirty = false
        }
        syncLayoutBoundsBackToDom()
    }

    fun hasPlayingMedia(): Boolean =
        domToAlienImpl.values.any { it is VideoPlayerAlienImpl && it.isPlaying() } ||
            audioEngines.isNotEmpty()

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

    fun stepAlienAnimationsAndLayout(deltaMs: Float) {
        val safeDt = deltaMs.coerceAtLeast(0f)
        if (safeDt <= 0f || !hasActiveAlienAnimations()) return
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
            ensureLayoutSynced()
        }
    }

    fun stepActiveMediaPlayback(deltaMs: Float) {
        val deltaSec = (deltaMs / 1000.0).coerceAtLeast(0.0)
        for (impl in domToAlienImpl.values) {
            if (impl is VideoPlayerAlienImpl && impl.isPlaying() && deltaSec > 0.0) {
                impl.stepHeadlessPlaybackIfNeeded(deltaSec)
            }
        }
        for (audioEngine in audioEngines) {
            audioEngine.pumpSamples(1024)
        }
    }

    fun renderAndConsumeDirtyTiles(deltaMs: Float = 0f, fullFrame: Boolean = false): List<AlienDirtyTile> {
        ensureLayoutSynced()
        if (deltaMs > 0f) {
            stepAlienAnimationsAndLayout(deltaMs)
        }
        stepActiveMediaPlayback(deltaMs)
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

    internal fun computeDomRect(element: WebDomElement): DomRect {
        ensureLayoutSynced()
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

    fun getComputedStyleMap(element: WebDomElement, pseudoElement: String? = null): Map<String, String> {
        ensureLayoutSynced()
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
        if (!capabilities.canvas2d) return null
        val w = (canvasElement.getAttribute("width")?.toIntOrNull() ?: 300).coerceAtLeast(1)
        val h = (canvasElement.getAttribute("height")?.toIntOrNull() ?: 150).coerceAtLeast(1)
        val existing = domToAlienImpl[canvasElement] as? Canvas2DAlienImpl
        if (existing != null) {
            canvasElement.activeContextKind = "2d"
            return existing.getRenderingContext()
        }
        if (canvasElement.activeContextKind == "webgl") return null
        val comp = Canvas2D(width = w, height = h, doubleBuffer = true, initialAntialias = true)
        val impl = (AlienExtension.createExtensionNativeImpl(comp, session, hostFactory) as? Canvas2DAlienImpl)
            ?: Canvas2DAlienImpl(canvasComponent = comp, doubleBuffer = true, session = session)
        impl.node.preferredSize = Size(w, h)
        domToAlienImpl[canvasElement] = impl
        canvasElement.backingCanvas2D = comp
        canvasElement.activeContextKind = "2d"
        bindAlienNodeToElement(canvasElement, impl.node)
        domTreeDirty = true
        return impl.getRenderingContext()
    }

    fun ensureWebGLContext(canvasElement: WebDomElement, version: Int, alpha: Boolean, depth: Boolean, stencil: Boolean): AlienOffscreenGlContext? {
        if (!capabilities.webgl) return null
        val w = (canvasElement.getAttribute("width")?.toIntOrNull() ?: 300).coerceAtLeast(1)
        val h = (canvasElement.getAttribute("height")?.toIntOrNull() ?: 150).coerceAtLeast(1)
        val existing = domToAlienImpl[canvasElement] as? Canvas3DAlienImpl
        if (existing != null) {
            canvasElement.activeContextKind = "webgl"
            return existing.getRenderingContext() as? AlienOffscreenGlContext
        }
        if (canvasElement.activeContextKind == "2d") return null
        val glAttrs = GLContextAttributes(
            version = if (version >= 2) GLContextVersion.ES_3_0 else GLContextVersion.ES_3_0,
            alpha = alpha,
            depth = depth,
            stencil = stencil
        )
        val comp = Canvas3D(
            backend = GpuBackendType.OPENGL_ES,
            acceleration = GpuAccelerationPolicy.HARDWARE_PREFERRED,
            config = Canvas3DConfig(gl = glAttrs),
            width = w,
            height = h
        )
        val impl = (AlienExtension.createExtensionNativeImpl(comp, session, hostFactory) as? Canvas3DAlienImpl)
            ?: Canvas3DAlienImpl(component = comp, session = session)
        impl.node.preferredSize = Size(w, h)
        domToAlienImpl[canvasElement] = impl
        canvasElement.backingCanvas3D = comp
        canvasElement.activeContextKind = "webgl"
        bindAlienNodeToElement(canvasElement, impl.node)
        domTreeDirty = true
        return impl.getRenderingContext() as? AlienOffscreenGlContext
    }

    fun canvasToDataUrl(canvasElement: WebDomElement, mimeType: String = "image/png", quality: Float = 0.92f): String {
        val impl2d = domToAlienImpl[canvasElement] as? Canvas2DAlienImpl
        val impl3d = domToAlienImpl[canvasElement] as? Canvas3DAlienImpl
        val buffer: ImageBuffer = when {
            impl2d != null -> impl2d.getRenderingContext().toImageBuffer()
            impl3d != null -> {
                impl3d.present()
                val rgba = impl3d.captureFrameToRgba()
                val w = impl3d.getSurfaceWidth()
                val h = impl3d.getSurfaceHeight()
                ImageBuffer(w, h, PixelFormat.RGBA_8888, ImageColorSpace.SRGB, rgba)
            }
            else -> {
                val w = (canvasElement.getAttribute("width")?.toIntOrNull() ?: 300).coerceAtLeast(1)
                val h = (canvasElement.getAttribute("height")?.toIntOrNull() ?: 150).coerceAtLeast(1)
                ImageBuffer(w, h, PixelFormat.RGBA_8888, ImageColorSpace.SRGB, ByteArray(w * h * 4))
            }
        }
        val cleanMime = mimeType.trim().lowercase()
        val format = when (cleanMime) {
            "image/jpeg", "image/jpg" -> ImageFormat.JPEG
            "image/webp" -> ImageFormat.PNG
            else -> ImageFormat.PNG
        }
        val opts = ImageEncodeOptions(
            format = format,
            quality = (quality * 100f).roundToInt().coerceIn(1, 100)
        )
        val encoded = ImageLoader.encode(buffer, opts)
        val actualMime = if (format == ImageFormat.JPEG) "image/jpeg" else "image/png"
        return DataUrlCodec.encodeBytes(encoded, actualMime)
    }

    fun resolveCanvasBackingBuffer(sourceElement: WebDomElement): ImageBuffer? {
        val impl2d = domToAlienImpl[sourceElement] as? Canvas2DAlienImpl
        if (impl2d != null) return impl2d.getRenderingContext().toImageBuffer()
        val impl3d = domToAlienImpl[sourceElement] as? Canvas3DAlienImpl
        if (impl3d != null) {
            impl3d.present()
            val rgba = impl3d.captureFrameToRgba()
            return ImageBuffer(impl3d.getSurfaceWidth(), impl3d.getSurfaceHeight(), PixelFormat.RGBA_8888, ImageColorSpace.SRGB, rgba)
        }
        if (sourceElement.lowerTagName == "img") {
            loadImageElementIfNeeded(sourceElement)
            return sourceElement.backingImageBuffer
        }
        if (sourceElement.lowerTagName == "video") {
            val vImpl = domToAlienImpl[sourceElement] as? VideoPlayerAlienImpl
            if (vImpl != null) return vImpl.copyLatestVideoFrame()
        }
        return null
    }

    fun loadImageElementIfNeeded(imgEl: WebDomElement) {
        val src = resolveImageSourceCandidate(imgEl)
        if (src.isEmpty()) return
        val loadedKey = loadedMediaSrcByElement[imgEl]
        if (loadedKey == src && imgEl.backingImageBuffer != null) return
        loadedMediaSrcByElement[imgEl] = src
        try {
            val res = resourceLoader.loadSubresourceSync(src, resolveDocumentBaseUrl())
            if (!res.ok) {
                imgEl.imageLoadedComplete = true
                imgEl.imageNaturalWidth = 0
                imgEl.imageNaturalHeight = 0
                onImageEvent?.invoke(imgEl, "error")
                return
            }
            val bytes = res.bytes
            val isSvg = res.mimeType.contains("svg", ignoreCase = true) ||
                src.endsWith(".svg", ignoreCase = true) ||
                (bytes.size >= 4 && bytes.decodeToString().trimStart().startsWith("<svg", ignoreCase = true))
            val buffer = if (isSvg) {
                val svg = Svg.fromXml(bytes.decodeToString())
                val natural = svg.resolveIntrinsicPixelSize()
                svg.renderToImageBuffer(natural.width.coerceAtLeast(1), natural.height.coerceAtLeast(1))
            } else {
                ImageLoader.loadFromBytes(bytes)
            }
            imgEl.backingImageBuffer = buffer
            imgEl.imageNaturalWidth = buffer.width
            imgEl.imageNaturalHeight = buffer.height
            imgEl.imageLoadedComplete = true
            (domToAlienImpl[imgEl] as? ImageAlienImpl)?.let { imgImpl ->
                imgImpl.node.intrinsicWidth = buffer.width.toFloat()
                imgImpl.node.intrinsicHeight = buffer.height.toFloat()
                if (!isSvg && (res.url.startsWith("http://", ignoreCase = true) ||
                        res.url.startsWith("https://", ignoreCase = true) ||
                        res.url.startsWith("file://", ignoreCase = true))
                ) {
                    imgImpl.setSourceUrl(res.url)
                }
                configureImageNodePaint(imgEl, imgImpl)
                imgImpl.node.markMeasureDirty()
            }
            onImageEvent?.invoke(imgEl, "load")
        } catch (t: Throwable) {
            imgEl.imageLoadedComplete = true
            imgEl.imageNaturalWidth = 0
            imgEl.imageNaturalHeight = 0
            onDiagnosticMessage?.invoke("warn", "Failed to decode <img> '$src': ${t.message}")
            onImageEvent?.invoke(imgEl, "error")
        }
    }

    private fun resolveImageSourceCandidate(imgEl: WebDomElement): String {
        val parent = imgEl.parentElement
        if (parent != null && parent.lowerTagName == "picture") {
            for (child in parent.children) {
                if (child === imgEl) break
                if (child.lowerTagName != "source") continue
                val mediaAttr = child.getAttribute("media")?.trim()
                if (!mediaAttr.isNullOrEmpty() &&
                    !WebCssMediaL4Evaluator.matches(mediaAttr, session.viewportWidth, session.viewportHeight)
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
                if (WebCssMediaL4Evaluator.matches(cond, session.viewportWidth, session.viewportHeight)) {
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

    fun loadMediaElementSource(mediaEl: WebDomElement): Pair<String?, WebWavDecoder.DecodedAudio?> {
        if (!capabilities.media) return null to null
        val vImpl = ensureVideoPlayerImpl(mediaEl)
        val explicitSrc = mediaEl.getAttribute("src")?.trim()?.takeIf { it.isNotEmpty() }
        val candidates = ArrayList<String>()
        if (explicitSrc != null) candidates.add(explicitSrc)
        for (c in mediaEl.children) {
            if (c.lowerTagName == "source") {
                val s = c.getAttribute("src")?.trim()?.takeIf { it.isNotEmpty() }
                val mime = c.getAttribute("type")?.trim()?.lowercase().orEmpty()
                if (s != null && (mime.isEmpty() || canPlayMimeType(mime).isNotEmpty())) {
                    candidates.add(s)
                }
            }
        }
        var chosenResolvedUrl: String? = null
        var decodedAudio: WebWavDecoder.DecodedAudio? = null
        val mediaBaseUrl = resolveDocumentBaseUrl()
        for (candidate in candidates) {
            val localFile = resourceLoader.resolveLocalFilePathIfAccessible(candidate, mediaBaseUrl)
            if (localFile != null) {
                chosenResolvedUrl = localFile
                val res = resourceLoader.loadSubresourceSync(candidate, mediaBaseUrl)
                if (res.ok) {
                    decodedAudio = WebWavDecoder.decodeOrNull(res.bytes)
                    vImpl.setSource(localFile)
                }
                break
            } else {
                val res = resourceLoader.loadSubresourceSync(candidate, mediaBaseUrl)
                if (res.ok && res.bytes.isNotEmpty()) {
                    chosenResolvedUrl = res.url
                    decodedAudio = WebWavDecoder.decodeOrNull(res.bytes)
                    vImpl.setSource(res.url)
                    break
                }
            }
        }
        // Load <track> WebVTT cues cleanly
        val trackList = parsedTextTracksByMediaElement.getOrPut(mediaEl) { ArrayList() }
        trackList.clear()
        for (c in mediaEl.children) {
            if (c.lowerTagName == "track") {
                val trackSrc = c.getAttribute("src")?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                val label = c.getAttribute("label")?.takeIf { it.isNotBlank() } ?: "Subtitles"
                val lang = c.getAttribute("srclang")?.takeIf { it.isNotBlank() } ?: "en"
                val resolvedTrack = resourceLoader.resolveLocalFilePathIfAccessible(trackSrc, mediaBaseUrl)
                    ?: resourceLoader.resolveUrl(trackSrc, mediaBaseUrl)
                vImpl.addExternalSubtitleTrack(label, lang, resolvedTrack)
                val res = resourceLoader.loadSubresourceSync(trackSrc, mediaBaseUrl)
                if (res.ok) {
                    val parsedCues = WebVttParser.parse(res.decodeUtf8Text())
                    trackList.add(label to parsedCues)
                } else {
                    onDiagnosticMessage?.invoke("warn", "Failed loading <track> '$trackSrc': ${res.status} ${res.statusText}")
                }
            }
        }
        return chosenResolvedUrl to decodedAudio
    }

    fun ensureVideoPlayerImpl(mediaEl: WebDomElement): VideoPlayerAlienImpl {
        val existing = domToAlienImpl[mediaEl] as? VideoPlayerAlienImpl
        if (existing != null) return existing
        val player = VideoPlayer()
        val impl = (AlienExtension.createExtensionNativeImpl(player, session, hostFactory) as? VideoPlayerAlienImpl)
            ?: VideoPlayerAlienImpl(session = session)
        impl.enableOffscreenFrameCapture(true)
        impl.setMuted(mediaEl.hasAttribute("muted"))
        impl.setLoop(mediaEl.hasAttribute("loop"))
        domToAlienImpl[mediaEl] = impl
        mediaEl.backingVideoPlayer = player
        bindAlienNodeToElement(mediaEl, impl.node)
        domTreeDirty = true
        return impl
    }

    fun canPlayMimeType(rawMime: String): String {
        val m = rawMime.trim().lowercase().substringBefore(';').trim()
        return when (m) {
            "video/mp4", "audio/mp4", "audio/wav", "audio/wave", "audio/x-wav", "audio/mpeg", "audio/ogg" -> "probably"
            "video/webm", "video/ogg", "audio/webm", "audio/aac", "audio/flac" -> "maybe"
            else -> ""
        }
    }

    private fun syncStylesheetsFromDom() {
        val activeModels = ArrayList<WebCssStyleSheetModel>()
        val seenSheets = HashSet<WebCssStyleSheetModel>()

        val docBaseUrl = resolveDocumentBaseUrl()
        fun collectFrom(node: WebDomNode) {
            for (c in node.childNodes) {
                if (resourceLoader.isAbortedProvider?.invoke() == true) return
                if (c is WebDomElement) {
                    if (c.lowerTagName == "style") {
                        val existing = loadedStylesheetNodes[c]
                        val text = c.textContent
                        val model = if (existing != null) {
                            if (existing.serializeCssText() != text && !existing.disabled) {
                                // Only replace if programmatic CSSOM rules weren't manually modified out-of-band
                            }
                            existing
                        } else {
                            WebCssStyleSheetModel(ownerNode = c, href = docBaseUrl, initialCss = text).also { m ->
                                m.onModified = { markStyleAndDomDirty() }
                                loadedStylesheetNodes[c] = m
                            }
                        }
                        if (seenSheets.add(model)) activeModels.add(model)
                    } else if (c.lowerTagName == "link") {
                        val relTokens = c.getAttribute("rel")?.trim()?.lowercase()?.split(WHITESPACE_REGEX).orEmpty()
                        if ("stylesheet" in relTokens && "alternate" !in relTokens) {
                            val href = c.getAttribute("href")?.trim().orEmpty()
                            if (href.isNotEmpty()) {
                                val existing = loadedStylesheetNodes[c]
                                val model = existing ?: run {
                                    if (resourceLoader.isAbortedProvider?.invoke() == true) return
                                    val res = resourceLoader.loadSubresourceSync(href, docBaseUrl)
                                    if (!res.ok) {
                                        onDiagnosticMessage?.invoke("warn", "Skipping stylesheet '$href': ${res.status} ${res.statusText}")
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
            append(session.viewportWidth).append('x').append(session.viewportHeight).append(';')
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
        return nonTransparentBg(document.documentElement) ?: nonTransparentBg(document.body) ?: RgbaColor.WHITE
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

    private fun syncDomTreeToAlien() {
        alienToDom.clear()
        session.rootNode.clearChildren()
        val canvasBg = resolveViewportCanvasBackground()
        val canvasBgImg = resolveViewportCanvasBackgroundImage()
        val rootStyle = ComponentStyle().apply {
            width = CssLength.px(session.viewportWidth.toFloat())
            minHeight = CssLength.px(session.viewportHeight.toFloat())
            height = CssLength.px(session.viewportHeight.toFloat())
            backgroundColor = canvasBg
            if (canvasBgImg != null) {
                backgroundImage = canvasBgImg
            }
        }
        session.rootNode.authorComputedStyle = rootStyle.toComputedStyle()
        val rootEl = document.documentElement ?: return
        val rootAlien = syncElementSubtree(rootEl, shadowScopeId = null)
        if (rootAlien != null) {
            session.rootNode.addChild(rootAlien)
        }
        session.requestLayoutAndRepaint()
    }

    private fun syncElementSubtree(
        element: WebDomElement,
        shadowScopeId: String?,
        activeShadowRoot: WebDomShadowRoot? = null
    ): AlienWidgetNode? {
        val tag = element.lowerTagName
        if (tag == "head" || tag == "meta" || tag == "link" || tag == "title" ||
            tag == "style" || tag == "script" || tag == "template" || tag == "source" || tag == "track" ||
            (tag == "noscript" && scriptingEnabled)
        ) {
            return null
        }

        val resolvedStyle = cssResolver.resolveElementStyle(element, session.viewportWidth, session.viewportHeight)
        val alienNode = obtainAlienNodeForElement(element, shadowScopeId, resolvedStyle)
        alienNode.clearChildren()
        alienToDom[alienNode] = element

        // Sync attributes, classes, and strongly-typed ComponentStyle/ComputedStyle directly
        syncElementAttributesAndStyleToAlien(element, alienNode, shadowScopeId, resolvedStyle)

        if (tag == "svg" || tag == "canvas" || tag == "img" || tag == "video" || tag == "audio") {
            return alienNode
        }

        if (tag != "input" && tag != "textarea" && tag != "select") {
            buildSyntheticPseudoElementNode(element, "before")?.let { alienNode.addChild(it) }
        }

        val shadowRoot = element.shadowRoot
        if (shadowRoot != null && capabilities.shadowDom) {
            for (srChild in shadowRoot.childNodes) {
                appendVisualNode(srChild, alienNode, shadowRoot.scopeId, shadowRoot)
            }
        } else {
            for (child in element.childNodes) {
                appendVisualNode(child, alienNode, shadowScopeId, activeShadowRoot = activeShadowRoot)
            }
        }

        if (tag != "input" && tag != "textarea" && tag != "select") {
            buildSyntheticPseudoElementNode(element, "after")?.let { alienNode.addChild(it) }
        }
        return alienNode
    }

    private fun buildSyntheticPseudoElementNode(
        hostElement: WebDomElement,
        pseudoName: String
    ): AlienWidgetNode? {
        val pseudoStyle = cssResolver.resolveElementStyle(
            hostElement,
            session.viewportWidth,
            session.viewportHeight,
            pseudoElement = pseudoName
        )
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
                val s = raw.trim()
                if (s.length >= 2 && ((s.first() == '"' && s.last() == '"') || (s.first() == '\'' && s.last() == '\''))) {
                    s.substring(1, s.length - 1)
                } else {
                    s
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
        pseudoNode.authorComputedStyle = if (pseudoStyle.mergedStyle.isEmpty()) null else pseudoStyle.computedStyle
        pseudoNode.customMeasure = { availW, _, _ ->
            val vStyle = pseudoNode.resolveVisualStyle()
            if (renderedText.isNotEmpty()) {
                val fontPx = vStyle.fontSizePx.coerceAtLeast(8f)
                val ctx = session.canvas2D.getContext()
                ctx.fontSizePx = fontPx
                ctx.fontFamily = vStyle.fontFamily
                ctx.fontWeight = vStyle.fontWeight
                val measuredW = ctx.measureTextWidth(renderedText).roundToInt().coerceAtLeast(1)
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
        when (node) {
            is WebDomElement -> {
                if (node.lowerTagName == "slot" && activeShadowRoot != null) {
                    val assigned = activeShadowRoot.assignedNodesForSlot(node, flatten = true)
                    for (dist in assigned) {
                        appendVisualNode(dist, parentAlien, shadowScopeId = null, activeShadowRoot = null)
                    }
                    return
                }
                val childAlien = syncElementSubtree(node, shadowScopeId, activeShadowRoot)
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
                if (normalized.isBlank() && parentWhiteSpace != CssWhiteSpace.PRE) {
                    return
                }
                val textNode = (node.alienNode ?: AlienWidgetNode(
                    componentClassPrefix = "web-text",
                    tagName = "#text",
                    session = session
                ).also { node.alienNode = it })
                textNode.customMeasure = { availW, _, _ ->
                    val pStyle = parentEl?.alienNode?.resolveVisualStyle() ?: textNode.resolveVisualStyle()
                    val fontPx = pStyle.fontSizePx.coerceAtLeast(8f)
                    val ctx = session.canvas2D.getContext()
                    ctx.fontSizePx = fontPx
                    ctx.fontFamily = pStyle.fontFamily
                    ctx.fontWeight = pStyle.fontWeight
                    val measuredW = ctx.measureTextWidth(normalized.trim()).roundToInt().coerceAtLeast(1)
                    val nowrap = parentWhiteSpace == CssWhiteSpace.NOWRAP
                    val lines = if (!nowrap && availW > 0 && measuredW > availW) {
                        ((measuredW + availW - 1) / availW).coerceAtLeast(1)
                    } else if (preserveWhitespace) {
                        normalized.count { it == '\n' } + 1
                    } else {
                        1
                    }
                    val finalW = if (!nowrap && availW > 0) min(measuredW, availW) else measuredW
                    val lineH = (fontPx * 1.35f).roundToInt().coerceAtLeast(14)
                    Size(finalW, lines * lineH)
                }
                textNode.customPaint = { ctx, bounds, _ ->
                    val pStyle = parentEl?.alienNode?.resolveVisualStyle() ?: textNode.resolveVisualStyle()
                    AlienBootstrapPainter.paintText(
                        ctx = ctx,
                        text = if (preserveWhitespace) txt else normalized.trim(),
                        contentBounds = bounds,
                        style = pStyle,
                        verticalCenter = false,
                        maxLines = null
                    )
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
        if (tag == "svg" && capabilities.svg) {
            val markup = prepareStyledSvgMarkup(element)
            val prevMarkup = loadedSvgMarkupByElement[element]
            val existing = domToAlienImpl[element] as? SvgAlienImpl
            if (existing != null && prevMarkup == markup) {
                return existing.node
            }
            val svgNode = try {
                val svgComp = Svg.fromXml(markup)
                val impl = existing ?: ((AlienExtension.createExtensionNativeImpl(svgComp, session, hostFactory) as? SvgAlienImpl)
                    ?: SvgAlienImpl(svgComponent = svgComp, session = session))
                impl.syncSvgScene(svgComp)
                element.backingSvg = svgComp
                domToAlienImpl[element] = impl
                loadedSvgMarkupByElement[element] = markup
                bindAlienNodeToElement(element, impl.node)
                impl.node
            } catch (t: Throwable) {
                onDiagnosticMessage?.invoke("warn", "Ignoring malformed inline <svg>: ${t.message}")
                loadedSvgMarkupByElement[element] = markup
                null
            }
            if (svgNode != null) {
                return svgNode
            }
        }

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
            val impl2d = domToAlienImpl[element] as? Canvas2DAlienImpl
            val impl3d = domToAlienImpl[element] as? Canvas3DAlienImpl
            if (impl2d != null) {
                if (impl2d.getSurfaceWidth() != w || impl2d.getSurfaceHeight() != h) {
                    impl2d.getRenderingContext().resizeSurface(w, h)
                }
                impl2d.node.preferredSize = Size(w, h)
                return impl2d.node
            }
            if (impl3d != null) {
                if (impl3d.getSurfaceWidth() != w || impl3d.getSurfaceHeight() != h) {
                    impl3d.resizeSurface(w, h)
                }
                impl3d.node.preferredSize = Size(w, h)
                return impl3d.node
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

        if ((tag == "video" || tag == "audio") && capabilities.media) {
            val impl = ensureVideoPlayerImpl(element)
            val key = element.getAttribute("src").orEmpty() + "|" + element.children.filter { it.lowerTagName == "source" }.joinToString(",") { it.getAttribute("src").orEmpty() }
            if (loadedMediaSrcByElement[element] != key && key.isNotEmpty() && key != "|") {
                loadedMediaSrcByElement[element] = key
                loadMediaElementSource(element)
            }
            if (tag == "audio" && !element.hasAttribute("controls")) {
                impl.node.preferredSize = Size(0, 0)
            } else {
                val wAttr = element.getAttribute("width")?.toIntOrNull()
                val hAttr = element.getAttribute("height")?.toIntOrNull()
                if (wAttr != null || hAttr != null) {
                    impl.node.preferredSize = Size(wAttr ?: 300, hAttr ?: 150)
                }
            }
            return impl.node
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
        val unused = resolvedStyle to shadowScopeId
        return node
    }

    private fun prepareStyledSvgMarkup(svgEl: WebDomElement): String {
        val localDefinedIds = HashSet<String>()
        val referencedExternalIds = LinkedHashSet<String>()
        fun collectIdsAndUseRefs(el: WebDomElement) {
            el.id.takeIf { it.isNotEmpty() }?.let { localDefinedIds.add(it) }
            if (el.lowerTagName == "use") {
                val rawHref = (el.getAttribute("href") ?: el.getAttribute("xlink:href"))?.trim().orEmpty()
                if (rawHref.startsWith("#")) {
                    referencedExternalIds.add(rawHref.substring(1))
                }
            }
            for (c in el.children) collectIdsAndUseRefs(c)
        }
        collectIdsAndUseRefs(svgEl)
        referencedExternalIds.removeAll(localDefinedIds)

        fun escapeAttr(v: String): String =
            v.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;")

        fun buildInjectedStyleMap(el: WebDomElement, parentColorCss: String): Pair<String, String> {
            val resolved = cssResolver.resolveElementStyle(el, session.viewportWidth, session.viewportHeight)
            val effectiveColor = resolved.mergedStyle.color?.toCssRgbaString() ?: parentColorCss
            val extra = resolved.resolvedExtraProperties
            val styleAdditions = LinkedHashMap<String, String>()
            for (svgProp in listOf("fill", "stroke", "stroke-width", "stroke-linecap", "stroke-linejoin", "fill-opacity", "stroke-opacity")) {
                extra[svgProp]?.takeIf { it.isNotBlank() }?.let { rawV ->
                    styleAdditions[svgProp] = rawV.replace(Regex("currentcolor", RegexOption.IGNORE_CASE), effectiveColor)
                }
            }
            resolved.mergedStyle.opacity?.let { op ->
                styleAdditions["opacity"] = op.toString()
            }
            if (resolved.mergedStyle.display == CssDisplay.NONE || extra["display"] == "none") {
                styleAdditions["display"] = "none"
            }
            resolved.mergedStyle.fontSize?.let {
                styleAdditions["font-size"] = "${resolved.fontSizePx}px"
            }
            val existingInline = el.getAttribute("style")?.trim().orEmpty()
            val mergedStyleStr = buildString {
                for ((k, v) in styleAdditions) {
                    append(k).append(':').append(v).append(';')
                }
                if (existingInline.isNotEmpty()) {
                    append(existingInline.replace(Regex("currentcolor", RegexOption.IGNORE_CASE), effectiveColor))
                }
            }
            return effectiveColor to mergedStyleStr
        }

        fun serializeSvgNode(node: WebDomNode, parentColorCss: String, rewriteSymbolToGroup: Boolean = false): String {
            if (node is WebDomText) {
                return node.data.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            }
            if (node !is WebDomElement) return ""
            val rawTag = node.tagName
            val isSym = rawTag.equals("symbol", ignoreCase = true)
            val outTag = if (rewriteSymbolToGroup && isSym) "g" else rawTag
            val (effectiveColor, injectedStyle) = buildInjectedStyleMap(node, parentColorCss)

            val sb = StringBuilder()
            sb.append('<').append(outTag)
            for ((k, v) in node.attributesMap) {
                if (k.equals("style", ignoreCase = true)) continue
                if (rewriteSymbolToGroup && isSym && (k.equals("viewBox", ignoreCase = true))) continue
                val cleanVal = if (k.equals("fill", ignoreCase = true) || k.equals("stroke", ignoreCase = true)) {
                    v.replace(Regex("currentcolor", RegexOption.IGNORE_CASE), effectiveColor)
                } else {
                    v
                }
                sb.append(' ').append(k).append("=\"").append(escapeAttr(cleanVal)).append('"')
            }
            if (injectedStyle.isNotEmpty()) {
                sb.append(" style=\"").append(escapeAttr(injectedStyle)).append('"')
            }
            sb.append('>')

            // If root <svg> references external cross-SVG <use href="#id"> symbols, inject them inside <defs>
            if (node === svgEl && referencedExternalIds.isNotEmpty()) {
                sb.append("<defs>")
                for (refId in referencedExternalIds) {
                    val targetDef = document.getElementById(refId) ?: continue
                    sb.append(serializeSvgNode(targetDef, effectiveColor, rewriteSymbolToGroup = true))
                }
                sb.append("</defs>")
            }

            // Rewrite <symbol> inside <svg>'s own <defs> too so SvgDocumentParser parses it as SvgGroup
            val childRewriteSym = rewriteSymbolToGroup || rawTag.equals("defs", ignoreCase = true)
            for (c in node.childNodes) {
                sb.append(serializeSvgNode(c, effectiveColor, childRewriteSym))
            }
            sb.append("</").append(outTag).append('>')
            return sb.toString()
        }

        val rootColor = cssResolver.resolveElementStyle(svgEl, session.viewportWidth, session.viewportHeight)
            .mergedStyle.color?.toCssRgbaString() ?: "rgb(0, 0, 0)"
        return serializeSvgNode(svgEl, rootColor)
    }

    private fun configureControlPaintAndMeasureIfNeeded(element: WebDomElement, node: AlienWidgetNode) {
        val tag = element.lowerTagName
        if (tag == "input" || tag == "button" || tag == "textarea" || tag == "select") {
            node.customMeasure = { _, _, style ->
                val isCheckRadio = tag == "input" && (element.inputType == "checkbox" || element.inputType == "radio")
                if (tag == "button" && element.childNodes.isNotEmpty()) {
                    // Measure from children when button has child content to avoid overriding flex/inline text layout
                    val fallbackText = element.textContent
                    val padX = style.padding.left + style.padding.right + 12
                    val padY = style.padding.top + style.padding.bottom + 8
                    val estW = max(36, (fallbackText.length * style.fontSizePx * 0.55f).roundToInt() + padX)
                    val estH = max(24, (style.fontSizePx * 1.4f).roundToInt() + padY)
                    Size(estW, estH)
                } else if (isCheckRadio) {
                    Size(16, 16)
                } else {
                    val textLabel = when (tag) {
                        "button" -> element.textContent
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
            node.customPaint = { ctx, bounds, style ->
                val resolved = element.cachedResolvedElementStyle
                val extra = resolved?.resolvedExtraProperties.orEmpty()
                val appearanceRaw = (extra["appearance"] ?: extra["-webkit-appearance"])?.trim()?.lowercase()
                val appearanceNone = appearanceRaw == "none"

                val authorHasBorder = (resolved?.authorStyle?.borderWidth != null ||
                    resolved?.authorStyle?.borderTopWidth != null ||
                    resolved?.inlineStyle?.borderWidth != null ||
                    resolved?.inlineStyle?.borderTopWidth != null)
                val authorHasBg = (resolved?.authorStyle?.backgroundColor != null ||
                    resolved?.authorStyle?.backgroundImage != null ||
                    resolved?.inlineStyle?.backgroundColor != null ||
                    resolved?.inlineStyle?.backgroundImage != null)

                val isCheckRadio = tag == "input" && (element.inputType == "checkbox" || element.inputType == "radio")

                // Draw subtle UA control frame ONLY when appearance != none and author hasn't styled border/background
                if (!appearanceNone && !isCheckRadio && bounds.width > 1 && bounds.height > 1) {
                    if (!authorHasBg) {
                        val defaultFill = if (tag == "button") RgbaColor(239, 239, 239, 255) else RgbaColor.WHITE
                        ctx.setFillColor(defaultFill)
                        ctx.fillRect(bounds.x.toFloat(), bounds.y.toFloat(), bounds.width.toFloat(), bounds.height.toFloat())
                    }
                    if (!authorHasBorder) {
                        ctx.setStrokeColor(if (element.isFocusedState) RgbaColor(0, 102, 204, 255) else RgbaColor(118, 118, 118, 255))
                        ctx.lineWidth = 1f
                        ctx.strokeRect(
                            bounds.x + 0.5f,
                            bounds.y + 0.5f,
                            (bounds.width - 1).coerceAtLeast(1).toFloat(),
                            (bounds.height - 1).coerceAtLeast(1).toFloat()
                        )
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
                                val phColor = phResolved.mergedStyle.color ?: RgbaColor(118, 118, 118, 255)
                                val phOpacity = phResolved.mergedStyle.opacity ?: 1f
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

    private fun bindAlienNodeToElement(element: WebDomElement, node: AlienWidgetNode) {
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

        val targetComputed = resolvedStyle.computedStyle
        if (lastSyncedComputedStyle[element] != targetComputed) {
            lastSyncedComputedStyle[element] = targetComputed
            node.authorComputedStyle = if (resolvedStyle.mergedStyle.isEmpty()) null else targetComputed
        }
        val disp = resolvedStyle.mergedStyle.display
        val extraDisp = resolvedStyle.resolvedExtraProperties["display"]
        node.visible = disp != CssDisplay.NONE && extraDisp != "none" && !element.hasAttribute("hidden")
        if (node.bounds.width > 0 && node.bounds.height > 0) {
            val sx = element.scrollLeftPx.roundToInt()
            val sy = element.scrollTopPx.roundToInt()
            if (node.scrollOffsetX != sx || node.scrollOffsetY != sy) {
                node.scrollTo(sx, sy)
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
                }
                node.shadowRoot?.let { walk(it) }
            }
            for (c in node.childNodes) walk(c)
        }
        document.documentElement?.let { walk(it) }
    }

    private fun installDocumentHooks(doc: WebDomDocument) {
        doc.cookieGetter = { resourceLoader.cookieJar.documentCookieString(doc.url) }
        doc.cookieSetter = { assignment -> resourceLoader.cookieJar.setDocumentCookie(doc.url, assignment) }
        doc.onDomChanged = {
            styleDirty = true
            domTreeDirty = true
            session.requestLayoutAndRepaint()
        }
        doc.elementFromPointProvider = { x, y -> hitTestElement(x, y) }
        doc.elementsFromPointProvider = { x, y -> hitTestElements(x, y) }
    }

    fun disposeDocumentResources() {
        for (impl in domToAlienImpl.values) {
            when (impl) {
                is Canvas2DAlienImpl -> impl.dispose()
                is Canvas3DAlienImpl -> impl.dispose()
                is SvgAlienImpl -> impl.dispose()
                is VideoPlayerAlienImpl -> impl.dispose()
                is ImageAlienImpl -> impl.dispose()
            }
        }
        domToAlienImpl.clear()
        alienToDom.clear()
        lastSyncedComputedStyle.clear()
        loadedStylesheetNodes.clear()
        loadedMediaSrcByElement.clear()
        loadedSvgMarkupByElement.clear()
        beforePseudoNodes.clear()
        afterPseudoNodes.clear()
        lastStylesheetFingerprint = ""
        for (ae in audioEngines) {
            ae.disposeAll()
        }
        audioEngines.clear()
    }

    fun dispose() {
        disposeDocumentResources()
        session.canvas2D.dispose()
    }
}
