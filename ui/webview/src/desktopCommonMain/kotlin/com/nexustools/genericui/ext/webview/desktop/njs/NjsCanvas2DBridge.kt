package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer2DContext
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferCompositeOperation
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFillRule
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferFontStyle
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferGradient2D
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferLineCap
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferLineJoin
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferPaintStyle
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferPath2D
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferPattern2D
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferPatternRepetition
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferTextAlign
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferTextBaseline
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.engine.WebCssCascadeResolver
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageColorSpace
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Uint8ClampedArray
import com.nexustools.njs.runtime.Undefined
import kotlin.math.roundToInt

/**
 * Full HTML5 `CanvasRenderingContext2D` + `Path2D` + `CanvasGradient` + `CanvasPattern` +
 * `ImageData` bridge backed by GenericUI's hardware-accelerated/Alien [ImageBuffer2DContext].
 */
class NjsCanvas2DBridge(
    private val jsGlobal: Global,
    private val engine: WebAlienDocumentEngine,
    private val registry: NjsDomNodeRegistry
) {
    private data class HitRegionRecord(
        val id: String,
        val control: WebDomElement?,
        val path: ImageBufferPath2D,
        val fillRule: ImageBufferFillRule,
        val polylines: List<FloatArray>,
        val minX: Float,
        val minY: Float,
        val maxX: Float,
        val maxY: Float
    )

    private val gradientMap = LinkedHashMap<BaseObject, ImageBufferGradient2D>()
    private val patternMap = LinkedHashMap<BaseObject, ImageBufferPattern2D>()
    private val path2DMap = LinkedHashMap<BaseObject, ImageBufferPath2D>()
    private val contextCache = LinkedHashMap<WebDomElement, GenericObject>()
    private val instanceMethods = LinkedHashMap<BaseObject, LinkedHashMap<String, AbstractFunction>>()
    private val hitRegionsByCanvas = LinkedHashMap<WebDomElement, MutableList<HitRegionRecord>>()

    private var canvas2DCtor: AbstractFunction? = null
    private var path2DCtor: AbstractFunction? = null
    private var imageDataCtor: AbstractFunction? = null
    private var canvasGradientCtor: AbstractFunction? = null
    private var canvasPatternCtor: AbstractFunction? = null

    var externalImageBitmapResolver: ((BaseObject) -> ImageBuffer?)? = null

    fun installConstructors() {
        val c2dCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw com.nexustools.njs.runtime.JSError.JavaException("TypeError", "Illegal constructor: CanvasRenderingContext2D")
            override fun construct(vararg params: BaseObject): BaseObject =
                throw com.nexustools.njs.runtime.JSError.JavaException("TypeError", "Illegal constructor: CanvasRenderingContext2D")
            override fun name(): String = "CanvasRenderingContext2D"
        }
        val gradCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw com.nexustools.njs.runtime.JSError.JavaException("TypeError", "Illegal constructor: CanvasGradient")
            override fun construct(vararg params: BaseObject): BaseObject =
                throw com.nexustools.njs.runtime.JSError.JavaException("TypeError", "Illegal constructor: CanvasGradient")
            override fun name(): String = "CanvasGradient"
        }
        val patCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw com.nexustools.njs.runtime.JSError.JavaException("TypeError", "Illegal constructor: CanvasPattern")
            override fun construct(vararg params: BaseObject): BaseObject =
                throw com.nexustools.njs.runtime.JSError.JavaException("TypeError", "Illegal constructor: CanvasPattern")
            override fun name(): String = "CanvasPattern"
        }
        val p2dCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val p = ImageBufferPath2D()
                val arg0 = params.getOrNull(0)
                if (arg0 != null && arg0 !== Undefined && arg0 !== Null) {
                    val existing = path2DMap[arg0]
                    if (existing != null) {
                        p.addPath(existing)
                    } else if (arg0.typeOf() == "string") {
                        applySvgPathCommands(p, arg0.toString())
                    }
                }
                return wrapPath2D(p, arg0?.takeIf { it.typeOf() == "string" }?.toString())
            }
            override fun name(): String = "Path2D"
        }
        val imgDataCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val arg0 = params.getOrNull(0)
                return if (arg0 is Uint8ClampedArray.Instance || arg0?.get("BYTES_PER_ELEMENT", Scopable.OR_NULL) != null) {
                    val len = arg0!!.get("length").toInt()
                    val w = (params.getOrNull(1)?.toInt() ?: 1).coerceAtLeast(1)
                    val h = (params.getOrNull(2)?.takeIf { it !== Undefined }?.toInt() ?: (len / (4 * w))).coerceAtLeast(1)
                    val bytes = ByteArray(w * h * 4)
                    for (i in 0 until minOf(len, bytes.size)) {
                        bytes[i] = arg0.get(i).toInt().coerceIn(0, 255).toByte()
                    }
                    wrapImageData(w, h, bytes)
                } else {
                    val w = (arg0?.toInt() ?: 1).coerceAtLeast(1)
                    val h = (params.getOrNull(1)?.toInt() ?: 1).coerceAtLeast(1)
                    wrapImageData(w, h, ByteArray(w * h * 4))
                }
            }
            override fun name(): String = "ImageData"
        }
        canvas2DCtor = c2dCtor
        canvasGradientCtor = gradCtor
        canvasPatternCtor = patCtor
        path2DCtor = p2dCtor
        imageDataCtor = imgDataCtor

        (c2dCtor.prototype() as? GenericObject)?.let { proto ->
            val methodNames = listOf(
                "save", "restore", "reset", "isContextLost",
                "scale", "rotate", "translate", "transform", "setTransform", "getTransform", "resetTransform",
                "createLinearGradient", "createRadialGradient", "createConicGradient", "createPattern",
                "setLineDash", "getLineDash",
                "clearRect", "fillRect", "strokeRect",
                "beginPath", "closePath", "moveTo", "lineTo", "quadraticCurveTo", "bezierCurveTo",
                "arcTo", "arc", "ellipse", "rect", "roundRect",
                "fill", "stroke", "clip", "isPointInPath", "isPointInStroke",
                "drawFocusIfNeeded", "addHitRegion", "removeHitRegion", "clearHitRegions",
                "fillText", "strokeText", "measureText",
                "drawImage", "createImageData", "getImageData", "putImageData"
            )
            for (mName in methodNames) {
                proto.setHidden(mName, fn(mName) { _this, params ->
                    instanceMethods[_this]?.get(mName)?.call(_this, *params) ?: Undefined
                })
            }
        }

        jsGlobal.setHidden("CanvasRenderingContext2D", c2dCtor)
        jsGlobal.setHidden("CanvasGradient", gradCtor)
        jsGlobal.setHidden("CanvasPattern", patCtor)
        jsGlobal.setHidden("Path2D", p2dCtor)
        jsGlobal.setHidden("ImageData", imgDataCtor)
    }

    fun hitTestRegion(canvasEl: WebDomElement, x: Float, y: Float): String? {
        val regions = hitRegionsByCanvas[canvasEl] ?: return null
        for (i in regions.lastIndex downTo 0) {
            val rec = regions[i]
            if (rec.polylines.isEmpty()) continue
            if (x < rec.minX || x > rec.maxX || y < rec.minY || y > rec.maxY) continue
            if (rec.path.containsPoint(x, y, rec.fillRule)) {
                return rec.id.takeIf { it.isNotEmpty() } ?: rec.control?.id?.takeIf { it.isNotEmpty() }
            }
        }
        return null
    }

    fun hitTestRegion(x: Float, y: Float): String? {
        val canvases = hitRegionsByCanvas.keys.toList()
        for (i in canvases.lastIndex downTo 0) {
            hitTestRegion(canvases[i], x, y)?.let { return it }
        }
        return null
    }

    fun getOrCreateContext2D(canvasEl: WebDomElement): BaseObject {
        contextCache[canvasEl]?.let { return it }
        val ctx = engine.ensureCanvas2DContext(canvasEl) ?: return Null
        val js = buildContext2DWrapper(
            ctx = ctx,
            canvasOwnerJsProvider = { registry.wrapNode(canvasEl) },
            canvasEl = canvasEl,
            onDirty = {
                canvasEl.alienNode?.invalidateBounds()
                engine.session.requestLayoutAndRepaint(canvasEl.alienNode?.bounds)
            }
        )
        contextCache[canvasEl] = js
        return js
    }

    fun createContext2DForBuffer(
        ownerJsObj: BaseObject,
        bufferProvider: () -> com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer,
        onDirty: () -> Unit
    ): GenericObject = buildContext2DWrapper(
        ctx = bufferProvider().getContext("2d"),
        canvasOwnerJsProvider = { ownerJsObj },
        canvasEl = null,
        onDirty = onDirty
    )

    private fun buildContext2DWrapper(
        ctx: ImageBuffer2DContext,
        canvasOwnerJsProvider: () -> BaseObject,
        canvasEl: WebDomElement?,
        onDirty: () -> Unit
    ): GenericObject {
        val js = canvas2DCtor?.let { GenericObject(it, jsGlobal) } ?: GenericObject(jsGlobal)
        val methodMap = instanceMethods.getOrPut(js) { LinkedHashMap() }
        val shadowPath = ImageBufferPath2D()

        fun registerMethod(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject) {
            val fObj = fn(name, body)
            js.setHidden(name, fObj)
            methodMap[name] = fObj
        }

        var fillStyleRaw: BaseObject = jsGlobal.wrap("#000000")
        var strokeStyleRaw: BaseObject = jsGlobal.wrap("#000000")
        var fontRaw: String = "10px sans-serif"

        fun markCanvasDirty() {
            onDirty()
        }

        js.defineProperty("canvas", fn("get_canvas") { _, _ -> canvasOwnerJsProvider() }, jsGlobal.NOOP)
        registerMethod("save") { _, _ -> ctx.save(); Undefined }
        registerMethod("restore") { _, _ -> ctx.restore(); Undefined }
        registerMethod("reset") { _, _ ->
            ctx.reset()
            shadowPath.reset()
            if (canvasEl != null) hitRegionsByCanvas[canvasEl]?.clear()
            markCanvasDirty()
            Undefined
        }
        registerMethod("isContextLost") { _, _ -> jsGlobal.wrap(ctx.isContextLost()) }

        // Transforms
        registerMethod("scale") { _, p ->
            ctx.scale(p.getOrNull(0)?.toDouble()?.toFloat() ?: 1f, p.getOrNull(1)?.toDouble()?.toFloat() ?: 1f)
            Undefined
        }
        registerMethod("rotate") { _, p ->
            ctx.rotate(p.getOrNull(0)?.toDouble()?.toFloat() ?: 0f)
            Undefined
        }
        registerMethod("translate") { _, p ->
            ctx.translate(p.getOrNull(0)?.toDouble()?.toFloat() ?: 0f, p.getOrNull(1)?.toDouble()?.toFloat() ?: 0f)
            Undefined
        }
        registerMethod("transform") { _, p ->
            ctx.transform(
                f(p, 0, 1f), f(p, 1, 0f), f(p, 2, 0f), f(p, 3, 1f), f(p, 4, 0f), f(p, 5, 0f)
            )
            Undefined
        }
        registerMethod("setTransform") { _, p ->
            val arg0 = p.getOrNull(0)
            if (arg0 is GenericObject && arg0.get("a", Scopable.OR_NULL) != null) {
                ctx.setTransform(
                    arg0.get("a").toDouble().toFloat(),
                    arg0.get("b").toDouble().toFloat(),
                    arg0.get("c").toDouble().toFloat(),
                    arg0.get("d").toDouble().toFloat(),
                    arg0.get("e").toDouble().toFloat(),
                    arg0.get("f").toDouble().toFloat()
                )
            } else {
                ctx.setTransform(
                    f(p, 0, 1f), f(p, 1, 0f), f(p, 2, 0f), f(p, 3, 1f), f(p, 4, 0f), f(p, 5, 0f)
                )
            }
            Undefined
        }
        registerMethod("getTransform") { _, _ ->
            val m = ctx.getTransform()
            GenericObject(jsGlobal).apply {
                set("a", jsGlobal.wrap(m.a.toDouble()))
                set("b", jsGlobal.wrap(m.b.toDouble()))
                set("c", jsGlobal.wrap(m.c.toDouble()))
                set("d", jsGlobal.wrap(m.d.toDouble()))
                set("e", jsGlobal.wrap(m.e.toDouble()))
                set("f", jsGlobal.wrap(m.f.toDouble()))
            }
        }
        registerMethod("resetTransform") { _, _ -> ctx.resetTransform(); Undefined }

        // Paint & Compositing state
        js.defineProperty("globalAlpha", fn("get_alpha") { _, _ -> jsGlobal.wrap(ctx.globalAlpha.toDouble()) },
            fn("set_alpha") { _, p ->
                val v = p.getOrNull(0)?.toDouble()?.toFloat()
                if (v != null && v.isFinite() && v in 0f..1f) ctx.globalAlpha = v
                Undefined
            })
        js.defineProperty("globalCompositeOperation", fn("get_gco") { _, _ -> jsGlobal.wrap(ctx.globalCompositeOperation.webValue) },
            fn("set_gco") { _, p -> ctx.globalCompositeOperation = ImageBufferCompositeOperation.fromWebValue(p.getOrNull(0)?.toString().orEmpty()); Undefined })
        js.defineProperty("imageSmoothingEnabled", fn("get_ise") { _, _ -> jsGlobal.wrap(ctx.imageSmoothingEnabled) },
            fn("set_ise") { _, p -> ctx.imageSmoothingEnabled = p.getOrNull(0)?.toBool() ?: true; Undefined })
        js.defineProperty("filter", fn("get_filter") { _, _ -> jsGlobal.wrap(ctx.filter) },
            fn("set_filter") { _, p -> ctx.filter = p.getOrNull(0)?.toString().orEmpty(); Undefined })

        js.defineProperty("fillStyle", fn("get_fillStyle") { _, _ -> fillStyleRaw },
            fn("set_fillStyle") { _, p ->
                val v = p.getOrNull(0) ?: return@fn Undefined
                val resolved = resolvePaintStyle(v)
                if (resolved != null) {
                    fillStyleRaw = v
                    ctx.fillStyle = resolved
                }
                Undefined
            })
        js.defineProperty("strokeStyle", fn("get_strokeStyle") { _, _ -> strokeStyleRaw },
            fn("set_strokeStyle") { _, p ->
                val v = p.getOrNull(0) ?: return@fn Undefined
                val resolved = resolvePaintStyle(v)
                if (resolved != null) {
                    strokeStyleRaw = v
                    ctx.strokeStyle = resolved
                }
                Undefined
            })

        // Gradients & Patterns
        registerMethod("createLinearGradient") { _, p ->
            wrapGradient(ctx.createLinearGradient(f(p, 0), f(p, 1), f(p, 2), f(p, 3)))
        }
        registerMethod("createRadialGradient") { _, p ->
            wrapGradient(ctx.createRadialGradient(f(p, 0), f(p, 1), f(p, 2), f(p, 3), f(p, 4), f(p, 5)))
        }
        registerMethod("createConicGradient") { _, p ->
            wrapGradient(ctx.createConicGradient(f(p, 0), f(p, 1), f(p, 2)))
        }
        registerMethod("createPattern") { _, p ->
            val srcObj = p.getOrNull(0)
            val srcEl = registry.unwrapElement(srcObj)
            val buf = (srcEl?.let { engine.resolveCanvasBackingBuffer(it) }
                ?: externalImageBitmapResolver?.invoke(srcObj ?: Undefined))
                ?: return@registerMethod Null
            val rep = ImageBufferPatternRepetition.fromWebValue(p.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.toString() ?: "repeat")
            val pattern = ctx.createPattern(buf, rep)
            (canvasPatternCtor?.let { GenericObject(it, jsGlobal) } ?: GenericObject(jsGlobal)).also { patObj ->
                patternMap[patObj] = pattern
            }
        }

        // Shadows
        js.defineProperty("shadowBlur", fn("get_sb") { _, _ -> jsGlobal.wrap(ctx.shadowBlur.toDouble()) },
            fn("set_sb") { _, p -> ctx.shadowBlur = f(p, 0).coerceAtLeast(0f); Undefined })
        js.defineProperty("shadowOffsetX", fn("get_sox") { _, _ -> jsGlobal.wrap(ctx.shadowOffsetX.toDouble()) },
            fn("set_sox") { _, p -> ctx.shadowOffsetX = f(p, 0); Undefined })
        js.defineProperty("shadowOffsetY", fn("get_soy") { _, _ -> jsGlobal.wrap(ctx.shadowOffsetY.toDouble()) },
            fn("set_soy") { _, p -> ctx.shadowOffsetY = f(p, 0); Undefined })
        js.defineProperty("shadowColor", fn("get_sc") { _, _ -> jsGlobal.wrap(formatRgbaCss(ctx.shadowColor)) },
            fn("set_sc") { _, p -> parseCssColor(p.getOrNull(0)?.toString().orEmpty())?.let { ctx.shadowColor = it }; Undefined })

        // Line styles & dashes
        js.defineProperty("lineWidth", fn("get_lw") { _, _ -> jsGlobal.wrap(ctx.lineWidth.toDouble()) },
            fn("set_lw") { _, p -> val v = f(p, 0); if (v > 0f) ctx.lineWidth = v; Undefined })
        js.defineProperty("lineCap", fn("get_lc") { _, _ -> jsGlobal.wrap(ctx.lineCap.webValue) },
            fn("set_lc") { _, p -> ctx.lineCap = ImageBufferLineCap.fromWebValue(p.getOrNull(0)?.toString().orEmpty()); Undefined })
        js.defineProperty("lineJoin", fn("get_lj") { _, _ -> jsGlobal.wrap(ctx.lineJoin.webValue) },
            fn("set_lj") { _, p -> ctx.lineJoin = ImageBufferLineJoin.fromWebValue(p.getOrNull(0)?.toString().orEmpty()); Undefined })
        js.defineProperty("miterLimit", fn("get_ml") { _, _ -> jsGlobal.wrap(ctx.miterLimit.toDouble()) },
            fn("set_ml") { _, p -> val v = f(p, 0); if (v > 0f) ctx.miterLimit = v; Undefined })
        js.defineProperty("lineDashOffset", fn("get_ldo") { _, _ -> jsGlobal.wrap(ctx.lineDashOffset.toDouble()) },
            fn("set_ldo") { _, p -> ctx.lineDashOffset = f(p, 0); Undefined })
        registerMethod("setLineDash") { _, p ->
            val arr = p.getOrNull(0) ?: return@registerMethod Undefined
            val len = arr.get("length").toInt().coerceAtLeast(0)
            val floats = FloatArray(len) { idx -> arr.get(idx).toDouble().toFloat() }
            ctx.setLineDash(floats)
            Undefined
        }
        registerMethod("getLineDash") { _, _ ->
            val arr = ctx.getLineDash()
            GenericArray(jsGlobal, jsGlobal.Array, arr.map { jsGlobal.wrap(it.toDouble()) as BaseObject? }.toTypedArray())
        }

        // Rectangles
        registerMethod("clearRect") { _, p ->
            ctx.clearRect(f(p, 0), f(p, 1), f(p, 2), f(p, 3)); markCanvasDirty(); Undefined
        }
        registerMethod("fillRect") { _, p ->
            ctx.fillRect(f(p, 0), f(p, 1), f(p, 2), f(p, 3)); markCanvasDirty(); Undefined
        }
        registerMethod("strokeRect") { _, p ->
            ctx.strokeRect(f(p, 0), f(p, 1), f(p, 2), f(p, 3)); markCanvasDirty(); Undefined
        }

        // Paths
        registerMethod("beginPath") { _, _ -> ctx.beginPath(); shadowPath.reset(); Undefined }
        registerMethod("closePath") { _, _ -> ctx.closePath(); shadowPath.closePath(); Undefined }
        registerMethod("moveTo") { _, p ->
            val x = f(p, 0); val y = f(p, 1)
            ctx.moveTo(x, y); shadowPath.moveTo(x, y); Undefined
        }
        registerMethod("lineTo") { _, p ->
            val x = f(p, 0); val y = f(p, 1)
            ctx.lineTo(x, y); shadowPath.lineTo(x, y); Undefined
        }
        registerMethod("quadraticCurveTo") { _, p ->
            val cpx = f(p, 0); val cpy = f(p, 1); val x = f(p, 2); val y = f(p, 3)
            ctx.quadraticCurveTo(cpx, cpy, x, y); shadowPath.quadraticCurveTo(cpx, cpy, x, y); Undefined
        }
        registerMethod("bezierCurveTo") { _, p ->
            val cp1x = f(p, 0); val cp1y = f(p, 1); val cp2x = f(p, 2); val cp2y = f(p, 3); val x = f(p, 4); val y = f(p, 5)
            ctx.bezierCurveTo(cp1x, cp1y, cp2x, cp2y, x, y); shadowPath.bezierCurveTo(cp1x, cp1y, cp2x, cp2y, x, y); Undefined
        }
        registerMethod("arcTo") { _, p ->
            val x1 = f(p, 0); val y1 = f(p, 1); val x2 = f(p, 2); val y2 = f(p, 3); val r = f(p, 4)
            ctx.arcTo(x1, y1, x2, y2, r); shadowPath.arcTo(x1, y1, x2, y2, r); Undefined
        }
        registerMethod("arc") { _, p ->
            val x = f(p, 0); val y = f(p, 1); val r = f(p, 2); val sa = f(p, 3); val ea = f(p, 4)
            val ccw = p.getOrNull(5)?.takeIf { it !== Undefined }?.toBool() ?: false
            ctx.arc(x, y, r, sa, ea, ccw)
            shadowPath.arc(x, y, r, sa, ea, ccw)
            Undefined
        }
        registerMethod("ellipse") { _, p ->
            val x = f(p, 0); val y = f(p, 1); val rx = f(p, 2); val ry = f(p, 3)
            val rot = f(p, 4); val sa = f(p, 5); val ea = f(p, 6, 6.2831855f)
            val ccw = p.getOrNull(7)?.takeIf { it !== Undefined }?.toBool() ?: false
            ctx.ellipse(x, y, rx, ry, rot, sa, ea, ccw)
            shadowPath.ellipse(x, y, rx, ry, rot, sa, ea, ccw)
            Undefined
        }
        registerMethod("rect") { _, p ->
            val x = f(p, 0); val y = f(p, 1); val w = f(p, 2); val h = f(p, 3)
            ctx.rect(x, y, w, h); shadowPath.rect(x, y, w, h); Undefined
        }
        registerMethod("roundRect") { _, p ->
            val x = f(p, 0); val y = f(p, 1); val w = f(p, 2); val h = f(p, 3)
            val rArg = p.getOrNull(4)
            val rVal = if (rArg is GenericArray) rArg.get(0).toDouble().toFloat() else f(p, 4)
            ctx.roundRect(x, y, w, h, rVal)
            shadowPath.roundRect(x, y, w, h, rVal)
            Undefined
        }
        registerMethod("fill") { _, p ->
            val arg0 = p.getOrNull(0)
            val path = arg0?.let { path2DMap[it] }
            if (path != null) {
                val rule = ImageBufferFillRule.fromWebValue(p.getOrNull(1)?.takeIf { it !== Undefined }?.toString() ?: "nonzero")
                ctx.fill(path, rule)
            } else {
                val rule = ImageBufferFillRule.fromWebValue(arg0?.takeIf { it !== Undefined }?.toString() ?: "nonzero")
                ctx.fill(rule)
            }
            markCanvasDirty()
            Undefined
        }
        registerMethod("stroke") { _, p ->
            val path = p.getOrNull(0)?.let { path2DMap[it] }
            if (path != null) ctx.stroke(path) else ctx.stroke()
            markCanvasDirty()
            Undefined
        }
        registerMethod("clip") { _, p ->
            val arg0 = p.getOrNull(0)
            val path = arg0?.let { path2DMap[it] }
            if (path != null) {
                val rule = ImageBufferFillRule.fromWebValue(p.getOrNull(1)?.takeIf { it !== Undefined }?.toString() ?: "nonzero")
                ctx.clip(path, rule)
            } else {
                val rule = ImageBufferFillRule.fromWebValue(arg0?.takeIf { it !== Undefined }?.toString() ?: "nonzero")
                ctx.clip(rule)
            }
            Undefined
        }
        registerMethod("isPointInPath") { _, p ->
            val path = p.getOrNull(0)?.let { path2DMap[it] }
            val hit = if (path != null) {
                val rule = ImageBufferFillRule.fromWebValue(p.getOrNull(3)?.takeIf { it !== Undefined }?.toString() ?: "nonzero")
                ctx.isPointInPath(path, f(p, 1), f(p, 2), rule)
            } else {
                val rule = ImageBufferFillRule.fromWebValue(p.getOrNull(2)?.takeIf { it !== Undefined }?.toString() ?: "nonzero")
                ctx.isPointInPath(f(p, 0), f(p, 1), rule)
            }
            jsGlobal.wrap(hit)
        }
        registerMethod("isPointInStroke") { _, p ->
            val path = p.getOrNull(0)?.let { path2DMap[it] }
            val hit = if (path != null) ctx.isPointInStroke(path, f(p, 1), f(p, 2)) else ctx.isPointInStroke(f(p, 0), f(p, 1))
            jsGlobal.wrap(hit)
        }

        // Focus ring & Hit Regions
        registerMethod("drawFocusIfNeeded") { _, p ->
            val arg0 = p.getOrNull(0)
            val explicitPath = arg0?.let { path2DMap[it] }
            val elemArg = if (explicitPath != null) p.getOrNull(1) else arg0
            val targetEl = registry.unwrapElement(elemArg) ?: return@registerMethod Undefined
            val doc = canvasEl?.ownerDocument ?: engine.document
            if (doc.activeElement === targetEl) {
                ctx.save()
                ctx.strokeStyle = ImageBufferPaintStyle.solid(RgbaColor(0x3B, 0x82, 0xF6, 0xFF))
                ctx.lineWidth = 2f
                ctx.setLineDash(floatArrayOf(2f, 2f))
                if (explicitPath != null) {
                    ctx.stroke(explicitPath)
                } else {
                    ctx.stroke()
                }
                ctx.restore()
                markCanvasDirty()
            }
            Undefined
        }
        registerMethod("addHitRegion") { _, p ->
            if (canvasEl == null) return@registerMethod Undefined
            val opts = p.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }
            val id = opts?.get("id", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            val controlEl = registry.unwrapElement(opts?.get("control", Scopable.OR_NULL))
            if (id.isEmpty() && controlEl == null) {
                return@registerMethod Undefined
            }
            val pathObj = opts?.get("path", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
            val sourcePath = pathObj?.let { path2DMap[it] } ?: shadowPath
            val fillRuleStr = opts?.get("fillRule", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString() ?: "nonzero"
            val fillRule = ImageBufferFillRule.fromWebValue(fillRuleStr)
            val transformedPath = ImageBufferPath2D().apply {
                addPath(sourcePath, ctx.getTransform())
            }
            val polylines = transformedPath.toPolylines()
            var minX = Float.POSITIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            for (poly in polylines) {
                var idx = 0
                while (idx + 1 < poly.size) {
                    val px = poly[idx]
                    val py = poly[idx + 1]
                    if (px < minX) minX = px
                    if (py < minY) minY = py
                    if (px > maxX) maxX = px
                    if (py > maxY) maxY = py
                    idx += 2
                }
            }
            val list = hitRegionsByCanvas.getOrPut(canvasEl) { ArrayList() }
            if (id.isNotEmpty()) list.removeAll { it.id == id }
            if (controlEl != null) list.removeAll { it.control === controlEl }
            list.add(
                HitRegionRecord(
                    id = id,
                    control = controlEl,
                    path = transformedPath,
                    fillRule = fillRule,
                    polylines = polylines,
                    minX = minX,
                    minY = minY,
                    maxX = maxX,
                    maxY = maxY
                )
            )
            Undefined
        }
        registerMethod("removeHitRegion") { _, p ->
            val id = p.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            if (id.isNotEmpty() && canvasEl != null) {
                hitRegionsByCanvas[canvasEl]?.removeAll { it.id == id }
            }
            Undefined
        }
        registerMethod("clearHitRegions") { _, _ ->
            if (canvasEl != null) hitRegionsByCanvas[canvasEl]?.clear()
            Undefined
        }

        // Typography & Text
        js.defineProperty("font", fn("get_font") { _, _ -> jsGlobal.wrap(fontRaw) },
            fn("set_font") { _, p ->
                val raw = p.getOrNull(0)?.toString().orEmpty()
                if (raw.isNotBlank()) {
                    fontRaw = raw
                    applyCssFontShorthand(ctx, raw)
                }
                Undefined
            })
        js.defineProperty("textAlign", fn("get_ta") { _, _ -> jsGlobal.wrap(ctx.textAlign.webValue) },
            fn("set_ta") { _, p -> ctx.textAlign = ImageBufferTextAlign.fromWebValue(p.getOrNull(0)?.toString().orEmpty()); Undefined })
        js.defineProperty("textBaseline", fn("get_tb") { _, _ -> jsGlobal.wrap(ctx.textBaseline.webValue) },
            fn("set_tb") { _, p -> ctx.textBaseline = ImageBufferTextBaseline.fromWebValue(p.getOrNull(0)?.toString().orEmpty()); Undefined })
        registerMethod("fillText") { _, p ->
            val maxW = p.getOrNull(3)?.takeIf { it !== Undefined }?.toDouble()?.toFloat()
            ctx.fillText(p.getOrNull(0)?.toString().orEmpty(), f(p, 1), f(p, 2), maxW)
            markCanvasDirty()
            Undefined
        }
        registerMethod("strokeText") { _, p ->
            val maxW = p.getOrNull(3)?.takeIf { it !== Undefined }?.toDouble()?.toFloat()
            ctx.strokeText(p.getOrNull(0)?.toString().orEmpty(), f(p, 1), f(p, 2), maxW)
            markCanvasDirty()
            Undefined
        }
        registerMethod("measureText") { _, p ->
            val metrics = ctx.measureText(p.getOrNull(0)?.toString().orEmpty())
            GenericObject(jsGlobal).apply {
                set("width", jsGlobal.wrap(metrics.width.toDouble()))
                set("actualBoundingBoxLeft", jsGlobal.wrap(metrics.actualBoundingBoxLeft.toDouble()))
                set("actualBoundingBoxRight", jsGlobal.wrap(metrics.actualBoundingBoxRight.toDouble()))
                set("actualBoundingBoxAscent", jsGlobal.wrap(metrics.actualBoundingBoxAscent.toDouble()))
                set("actualBoundingBoxDescent", jsGlobal.wrap(metrics.actualBoundingBoxDescent.toDouble()))
                set("fontBoundingBoxAscent", jsGlobal.wrap(metrics.fontBoundingBoxAscent.toDouble()))
                set("fontBoundingBoxDescent", jsGlobal.wrap(metrics.fontBoundingBoxDescent.toDouble()))
            }
        }

        // Images & Pixel Data
        registerMethod("drawImage") { _, p ->
            val srcObj = p.getOrNull(0)
            val srcEl = registry.unwrapElement(srcObj)
            val buf = (srcEl?.let { engine.resolveCanvasBackingBuffer(it) }
                ?: externalImageBitmapResolver?.invoke(srcObj ?: Undefined))
                ?: return@registerMethod Undefined
            when (p.size) {
                3 -> ctx.drawImage(buf, f(p, 1), f(p, 2))
                5 -> ctx.drawImage(buf, f(p, 1), f(p, 2), f(p, 3), f(p, 4))
                in 9..Int.MAX_VALUE -> ctx.drawImage(buf, f(p, 1), f(p, 2), f(p, 3), f(p, 4), f(p, 5), f(p, 6), f(p, 7), f(p, 8))
            }
            markCanvasDirty()
            Undefined
        }
        registerMethod("createImageData") { _, p ->
            val arg0 = p.getOrNull(0)
            val w: Int
            val h: Int
            if (arg0 is GenericObject && arg0.get("width", Scopable.OR_NULL) != null) {
                w = arg0.get("width").toInt().coerceAtLeast(1)
                h = arg0.get("height").toInt().coerceAtLeast(1)
            } else {
                w = (arg0?.toInt() ?: 1).coerceAtLeast(1)
                h = (p.getOrNull(1)?.toInt() ?: 1).coerceAtLeast(1)
            }
            wrapImageData(w, h, ByteArray(w * h * 4))
        }
        registerMethod("getImageData") { _, p ->
            val x = p.getOrNull(0)?.toInt() ?: 0
            val y = p.getOrNull(1)?.toInt() ?: 0
            val w = (p.getOrNull(2)?.toInt() ?: 1).coerceAtLeast(1)
            val h = (p.getOrNull(3)?.toInt() ?: 1).coerceAtLeast(1)
            val rgba = ctx.getImageDataRgba(x, y, w, h)
            wrapImageData(w, h, rgba)
        }
        registerMethod("putImageData") { _, p ->
            val imageData = p.getOrNull(0) ?: return@registerMethod Undefined
            val w = imageData.get("width").toInt().coerceAtLeast(1)
            val h = imageData.get("height").toInt().coerceAtLeast(1)
            val dataObj = imageData.get("data")
            val len = w * h * 4
            val rgba = ByteArray(len)
            if (dataObj is Uint8ClampedArray.Instance && dataObj.arrayStorage != null) {
                val src = dataObj.arrayStorage!!
                src.copyInto(rgba, 0, 0, minOf(len, src.size))
            } else {
                for (i in 0 until minOf(len, dataObj.get("length").toInt())) {
                    rgba[i] = dataObj.get(i).toInt().coerceIn(0, 255).toByte()
                }
            }
            val dx = p.getOrNull(1)?.toInt() ?: 0
            val dy = p.getOrNull(2)?.toInt() ?: 0
            if (p.size >= 7) {
                val dirtyX = p.getOrNull(3)?.toInt() ?: 0
                val dirtyY = p.getOrNull(4)?.toInt() ?: 0
                val dirtyW = p.getOrNull(5)?.toInt() ?: w
                val dirtyH = p.getOrNull(6)?.toInt() ?: h
                val imgBuf = ImageBuffer(w, h, PixelFormat.RGBA_8888, ImageColorSpace.SRGB, rgba)
                ctx.putImageData(imgBuf, dx, dy, dirtyX, dirtyY, dirtyW, dirtyH)
            } else {
                ctx.putImageDataRgba(rgba, w, h, dx, dy)
            }
            markCanvasDirty()
            Undefined
        }

        return js
    }

    private fun wrapImageData(width: Int, height: Int, rgba: ByteArray): GenericObject {
        val ctor = jsGlobal.get("Uint8ClampedArray", Scopable.OR_NULL)
        val clampedInst = if (ctor is com.nexustools.njs.runtime.BaseFunction) {
            ctor.construct(jsGlobal.wrap(rgba.size.toDouble()))
        } else {
            Uint8ClampedArray.Instance(jsGlobal, null, rgba.copyOf())
        }
        val destBytes = (clampedInst as? Uint8ClampedArray.Instance)?.arrayStorage
        if (destBytes != null) {
            rgba.copyInto(destBytes, 0, 0, minOf(rgba.size, destBytes.size))
        } else {
            for (i in rgba.indices) clampedInst.set(i, jsGlobal.wrap((rgba[i].toInt() and 0xFF).toDouble()))
        }
        return (imageDataCtor?.let { GenericObject(it, jsGlobal) } ?: GenericObject(jsGlobal)).apply {
            set("width", jsGlobal.wrap(width.toDouble()))
            set("height", jsGlobal.wrap(height.toDouble()))
            set("data", clampedInst)
        }
    }

    private fun wrapGradient(gradient: ImageBufferGradient2D): GenericObject {
        val js = canvasGradientCtor?.let { GenericObject(it, jsGlobal) } ?: GenericObject(jsGlobal)
        gradientMap[js] = gradient
        js.setHidden("addColorStop", fn("addColorStop") { _, p ->
            val off = f(p, 0)
            val col = parseCssColor(p.getOrNull(1)?.toString().orEmpty()) ?: RgbaColor.BLACK
            gradient.addColorStop(off, col)
            Undefined
        })
        return js
    }

    private fun wrapPath2D(path: ImageBufferPath2D, svgPathData: String?): GenericObject {
        val js = path2DCtor?.let { GenericObject(it, jsGlobal) } ?: GenericObject(jsGlobal)
        path2DMap[js] = path
        if (svgPathData != null) js.setHidden("__svgPath", jsGlobal.wrap(svgPathData))
        js.setHidden("moveTo", fn("moveTo") { _, p -> path.moveTo(f(p, 0), f(p, 1)); Undefined })
        js.setHidden("lineTo", fn("lineTo") { _, p -> path.lineTo(f(p, 0), f(p, 1)); Undefined })
        js.setHidden("quadraticCurveTo", fn("quadraticCurveTo") { _, p -> path.quadraticCurveTo(f(p, 0), f(p, 1), f(p, 2), f(p, 3)); Undefined })
        js.setHidden("bezierCurveTo", fn("bezierCurveTo") { _, p -> path.bezierCurveTo(f(p, 0), f(p, 1), f(p, 2), f(p, 3), f(p, 4), f(p, 5)); Undefined })
        js.setHidden("arcTo", fn("arcTo") { _, p -> path.arcTo(f(p, 0), f(p, 1), f(p, 2), f(p, 3), f(p, 4)); Undefined })
        js.setHidden("arc", fn("arc") { _, p -> path.arc(f(p, 0), f(p, 1), f(p, 2), f(p, 3), f(p, 4), p.getOrNull(5)?.toBool() ?: false); Undefined })
        js.setHidden("ellipse", fn("ellipse") { _, p ->
            path.ellipse(f(p, 0), f(p, 1), f(p, 2), f(p, 3), f(p, 4), f(p, 5), f(p, 6, 6.2831855f), p.getOrNull(7)?.toBool() ?: false)
            Undefined
        })
        js.setHidden("rect", fn("rect") { _, p -> path.rect(f(p, 0), f(p, 1), f(p, 2), f(p, 3)); Undefined })
        js.setHidden("roundRect", fn("roundRect") { _, p ->
            val rArg = p.getOrNull(4)
            val rVal = if (rArg is GenericArray) rArg.get(0).toDouble().toFloat() else f(p, 4)
            path.roundRect(f(p, 0), f(p, 1), f(p, 2), f(p, 3), rVal)
            Undefined
        })
        js.setHidden("addPath", fn("addPath") { _, p ->
            val other = p.getOrNull(0)?.let { path2DMap[it] }
            if (other != null) path.addPath(other)
            Undefined
        })
        js.setHidden("closePath", fn("closePath") { _, _ -> path.closePath(); Undefined })
        return js
    }

    private fun applySvgPathCommands(path: ImageBufferPath2D, d: String) {
        val tokens = Regex("[a-zA-Z]|[-+]?(?:\\d*\\.\\d+|\\d+\\.?)(?:[eE][-+]?\\d+)?")
            .findAll(d).map { it.value }.toList()
        var idx = 0
        var cmd = 'M'
        var curX = 0f
        var curY = 0f
        while (idx < tokens.size) {
            val tok = tokens[idx]
            if (tok.length == 1 && tok[0].isLetter()) {
                cmd = tok[0]
                idx++
                if (cmd == 'Z' || cmd == 'z') {
                    path.closePath()
                    continue
                }
            }
            fun nextNum(): Float = tokens.getOrNull(idx++)?.toFloatOrNull() ?: 0f
            when (cmd) {
                'M' -> { curX = nextNum(); curY = nextNum(); path.moveTo(curX, curY); cmd = 'L' }
                'm' -> { curX += nextNum(); curY += nextNum(); path.moveTo(curX, curY); cmd = 'l' }
                'L' -> { curX = nextNum(); curY = nextNum(); path.lineTo(curX, curY) }
                'l' -> { curX += nextNum(); curY += nextNum(); path.lineTo(curX, curY) }
                'H' -> { curX = nextNum(); path.lineTo(curX, curY) }
                'h' -> { curX += nextNum(); path.lineTo(curX, curY) }
                'V' -> { curY = nextNum(); path.lineTo(curX, curY) }
                'v' -> { curY += nextNum(); path.lineTo(curX, curY) }
                'C' -> {
                    val x1 = nextNum(); val y1 = nextNum(); val x2 = nextNum(); val y2 = nextNum()
                    curX = nextNum(); curY = nextNum()
                    path.bezierCurveTo(x1, y1, x2, y2, curX, curY)
                }
                'c' -> {
                    val x1 = curX + nextNum(); val y1 = curY + nextNum()
                    val x2 = curX + nextNum(); val y2 = curY + nextNum()
                    curX += nextNum(); curY += nextNum()
                    path.bezierCurveTo(x1, y1, x2, y2, curX, curY)
                }
                'Q' -> {
                    val cx = nextNum(); val cy = nextNum(); curX = nextNum(); curY = nextNum()
                    path.quadraticCurveTo(cx, cy, curX, curY)
                }
                'q' -> {
                    val cx = curX + nextNum(); val cy = curY + nextNum()
                    curX += nextNum(); curY += nextNum()
                    path.quadraticCurveTo(cx, cy, curX, curY)
                }
                else -> idx++
            }
        }
    }

    private fun resolvePaintStyle(v: BaseObject): ImageBufferPaintStyle? {
        gradientMap[v]?.let { return ImageBufferPaintStyle.gradient(it) }
        patternMap[v]?.let { return ImageBufferPaintStyle.pattern(it) }
        val color = parseCssColor(v.toString()) ?: return null
        return ImageBufferPaintStyle.solid(color)
    }

    private fun parseCssColor(raw: String): RgbaColor? {
        val norm = raw.trim()
        if (norm.isEmpty()) return null
        return RgbaColor.fromCss(norm)
    }

    private fun formatRgbaCss(c: RgbaColor): String =
        if (c.a >= 255) "rgb(${c.r}, ${c.g}, ${c.b})"
        else "rgba(${c.r}, ${c.g}, ${c.b}, ${((c.a / 255.0) * 100.0).roundToInt() / 100.0})"

    private fun applyCssFontShorthand(ctx: ImageBuffer2DContext, raw: String) {
        val italic = raw.contains("italic", ignoreCase = true) || raw.contains("oblique", ignoreCase = true)
        val weight = when {
            raw.contains("bold", ignoreCase = true) -> 700
            else -> Regex("\\b([1-9]00)\\b").find(raw)?.groupValues?.get(1)?.toIntOrNull() ?: 400
        }
        val sizeMatch = Regex("([0-9]+(?:\\.[0-9]+)?)px", RegexOption.IGNORE_CASE).find(raw)
        val sizePx = sizeMatch?.groupValues?.get(1)?.toFloatOrNull() ?: ctx.fontSizePx
        val afterSize = if (sizeMatch != null) raw.substring(sizeMatch.range.last + 1).trim() else "sans-serif"
        val family = afterSize.ifEmpty { "sans-serif" }
        ctx.setFont(family, sizePx, weight, italic)
    }

    private fun f(params: Array<out BaseObject>, idx: Int, defaultVal: Float = 0f): Float =
        params.getOrNull(idx)?.takeIf { it !== Undefined && it !== Null }?.toDouble()?.toFloat() ?: defaultVal

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }
}
