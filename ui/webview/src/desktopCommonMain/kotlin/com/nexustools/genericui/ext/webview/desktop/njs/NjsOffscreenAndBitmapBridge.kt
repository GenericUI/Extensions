package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.imageprocessing.codec.WebpLosslessEncoder
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer as ProcessingImageBuffer
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer2DContext
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferCompositeOperation
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferPaintStyle
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageColorSpace
import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.njs.runtime.AbstractArray
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Uint8Array
import com.nexustools.njs.runtime.Uint8ClampedArray
import com.nexustools.njs.runtime.Undefined
import kotlin.math.roundToInt

/**
 * Installs HTML5 `ImageBitmap`, `createImageBitmap`, `ImageBitmapRenderingContext`,
 * `OffscreenCanvas` (including `"2d"` / `"bitmaprenderer"` contexts, `transferToImageBitmap`,
 * and `convertToBlob` with `image/png`, `image/jpeg`, and `image/webp` via [WebpLosslessEncoder]),
 * and `HTMLCanvasElement.transferControlToOffscreen()`.
 */
class NjsOffscreenAndBitmapBridge(
    private val jsGlobal: Global,
    private val engine: WebAlienDocumentEngine,
    private val registry: NjsDomNodeRegistry,
    private val createContext2DForBuffer: ((BaseObject, () -> ProcessingImageBuffer, () -> Unit) -> GenericObject)? = null
) {
    private class BitmapState(
        var buffer: ImageBuffer?,
        var closed: Boolean = false
    )

    private class OffscreenState(
        var backing: ProcessingImageBuffer,
        val linkedCanvas: WebDomElement? = null,
        val onDirty: () -> Unit
    ) {
        var contextKind: String? = null
        var context2dObj: GenericObject? = null
        var bitmapRendererObj: GenericObject? = null
    }

    private val bitmapStates = LinkedHashMap<BaseObject, BitmapState>()
    private val offscreenStates = LinkedHashMap<BaseObject, OffscreenState>()
    private val canvasBitmapContexts = LinkedHashMap<WebDomElement, GenericObject>()
    private val canvasToOffscreen = LinkedHashMap<WebDomElement, GenericObject>()

    private lateinit var imageBitmapCtor: AbstractFunction
    private lateinit var bitmapRenderingContextCtor: AbstractFunction
    private lateinit var offscreenCanvasCtor: AbstractFunction

    fun install() {
        imageBitmapCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor: ImageBitmap")
            override fun construct(vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor: ImageBitmap")
            override fun name(): String = "ImageBitmap"
        }

        bitmapRenderingContextCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor: ImageBitmapRenderingContext")
            override fun construct(vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor: ImageBitmapRenderingContext")
            override fun name(): String = "ImageBitmapRenderingContext"
        }

        offscreenCanvasCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val w = (params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 300).coerceAtLeast(1)
                val h = (params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 150).coerceAtLeast(1)
                val backing = ProcessingImageBuffer.create(width = w, height = h, doubleBuffer = false, antialias = true)
                return createOffscreenCanvasObject(
                    OffscreenState(backing = backing, linkedCanvas = null, onDirty = {})
                )
            }
            override fun name(): String = "OffscreenCanvas"
        }

        val createImageBitmapFn = fn("createImageBitmap") { _, params ->
            createImageBitmapPromise(params)
        }

        exposeGlobal("ImageBitmap", imageBitmapCtor)
        exposeGlobal("ImageBitmapRenderingContext", bitmapRenderingContextCtor)
        exposeGlobal("OffscreenCanvas", offscreenCanvasCtor)
        exposeGlobal("createImageBitmap", createImageBitmapFn)

        val canvasProto = (jsGlobal.get("HTMLCanvasElement", Scopable.OR_NULL) as? BaseFunction)?.prototype() as? GenericObject
        canvasProto?.setHidden("transferControlToOffscreen", fn("transferControlToOffscreen") { _this, _ ->
            val el = registry.unwrapElement(_this)
                ?: throw JSError.JavaException("TypeError", "Illegal invocation on HTMLCanvasElement")
            transferControlToOffscreen(el)
        })
        registry.registerElementBindHook("canvas") { el, js ->
            js.setHidden("transferControlToOffscreen", fn("transferControlToOffscreen") { _, _ ->
                transferControlToOffscreen(el)
            })
        }
    }

    fun getOrCreateBitmapRendererContext(canvasEl: WebDomElement): GenericObject {
        canvasBitmapContexts[canvasEl]?.let { return it }
        if (canvasEl.activeContextKind != null && canvasEl.activeContextKind != "bitmaprenderer") {
            throw JSError.JavaException("InvalidStateError", "Canvas already has a '${canvasEl.activeContextKind}' context")
        }
        val ctx2d = engine.ensureCanvas2DContext(canvasEl)
            ?: throw JSError.JavaException("InvalidStateError", "Unable to initialize canvas backing buffer")
        canvasEl.activeContextKind = "bitmaprenderer"
        val canvasWrapper = registry.wrapNode(canvasEl)
        val obj = createBitmapRenderingContextObject(
            canvasObj = canvasWrapper,
            getTargetContext2D = { ctx2d },
            onDirty = {
                canvasEl.alienNode?.invalidateBounds()
                engine.session.requestLayoutAndRepaint(canvasEl.alienNode?.bounds)
            }
        )
        canvasBitmapContexts[canvasEl] = obj
        return obj
    }

    fun transferControlToOffscreen(canvasEl: WebDomElement): GenericObject {
        if (canvasToOffscreen.containsKey(canvasEl) ||
            (canvasEl.activeContextKind != null && canvasEl.activeContextKind != "offscreen")
        ) {
            throw JSError.JavaException("InvalidStateError", "Cannot transfer control from a canvas that already has a context")
        }
        val ctx2d = engine.ensureCanvas2DContext(canvasEl)
            ?: throw JSError.JavaException("InvalidStateError", "Canvas2D capability is disabled")
        canvasEl.activeContextKind = "offscreen"
        val offscreen = createOffscreenCanvasObject(
            OffscreenState(
                backing = ctx2d.imageBuffer,
                linkedCanvas = canvasEl,
                onDirty = {
                    canvasEl.alienNode?.invalidateBounds()
                    engine.session.requestLayoutAndRepaint(canvasEl.alienNode?.bounds)
                }
            )
        )
        canvasToOffscreen[canvasEl] = offscreen
        return offscreen
    }

    fun unwrapOffscreenOrBitmapBuffer(obj: BaseObject?): ImageBuffer? {
        if (obj == null || obj === Null || obj === Undefined) return null
        bitmapStates[obj]?.let { st ->
            return if (!st.closed) st.buffer else null
        }
        offscreenStates[obj]?.let { st ->
            return st.backing.toImageBuffer()
        }
        return null
    }

    fun clearForNewDocument() {
        bitmapStates.clear()
        offscreenStates.clear()
        canvasBitmapContexts.clear()
        canvasToOffscreen.clear()
    }

    private fun createImageBitmapPromise(params: Array<out BaseObject>): JSPromise.Instance {
        val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
        try {
            val source = params.getOrNull(0)
            if (source == null || source === Undefined || source === Null) {
                promise.reject(makeError("TypeError", "createImageBitmap requires a valid image source"))
                return promise
            }

            var sx: Int? = null
            var sy: Int? = null
            var sw: Int? = null
            var sh: Int? = null
            var optionsObj: BaseObject? = null

            val p1 = params.getOrNull(1)
            if (p1 != null && p1 !== Undefined && p1 !== Null && p1.typeOf() == "number") {
                sx = p1.toInt()
                sy = params.getOrNull(2)?.toInt() ?: 0
                sw = params.getOrNull(3)?.toInt() ?: 0
                sh = params.getOrNull(4)?.toInt() ?: 0
                optionsObj = params.getOrNull(5)
                if (sw == 0 || sh == 0) {
                    promise.reject(makeError("RangeError", "Crop width and height must be non-zero"))
                    return promise
                }
            } else {
                optionsObj = p1
            }

            var buf = extractSourceImageBuffer(source)
                ?: run {
                    promise.reject(makeError("InvalidStateError", "Unsupported or unloaded createImageBitmap source"))
                    return promise
                }

            if (sx != null && sy != null && sw != null && sh != null) {
                val rx = if (sw < 0) sx + sw else sx
                val ry = if (sh < 0) sy + sh else sy
                val rw = kotlin.math.abs(sw).coerceAtLeast(1)
                val rh = kotlin.math.abs(sh).coerceAtLeast(1)
                buf = buf.crop(rx, ry, rw, rh)
            } else {
                buf = buf.copy()
            }

            if (optionsObj != null && optionsObj !== Undefined && optionsObj !== Null) {
                val rw = optionsObj.get("resizeWidth", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt()
                val rh = optionsObj.get("resizeHeight", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt()
                if (rw != null || rh != null) {
                    val targetW = (rw ?: ((buf.width.toDouble() * (rh ?: buf.height) / buf.height).roundToInt())).coerceAtLeast(1)
                    val targetH = (rh ?: ((buf.height.toDouble() * (rw ?: buf.width) / buf.width).roundToInt())).coerceAtLeast(1)
                    val quality = optionsObj.get("resizeQuality", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()?.lowercase()
                    buf = ImageLoader.resize(buf, targetW, targetH, antialiasing = quality != "pixelated")
                }
            }

            promise.resolve(wrapImageBitmap(buf))
        } catch (t: Throwable) {
            promise.reject(makeError("InvalidStateError", t.message ?: "Failed to create ImageBitmap"))
        }
        return promise
    }

    private fun extractSourceImageBuffer(source: BaseObject): ImageBuffer? {
        bitmapStates[source]?.let { st ->
            if (st.closed || st.buffer == null) {
                throw IllegalStateException("ImageBitmap is closed")
            }
            return st.buffer
        }
        offscreenStates[source]?.let { st ->
            return st.backing.toImageBuffer()
        }
        registry.unwrapElement(source)?.let { el ->
            return engine.resolveCanvasBackingBuffer(el)
        }
        // ImageData duck typing: { width, height, data }
        val dataProp = source.get("data", Scopable.OR_NULL)
        val wProp = source.get("width", Scopable.OR_NULL)
        val hProp = source.get("height", Scopable.OR_NULL)
        if (dataProp != null && dataProp !== Undefined && dataProp !== Null &&
            wProp != null && wProp !== Undefined && hProp != null && hProp !== Undefined
        ) {
            val w = wProp.toInt().coerceAtLeast(1)
            val h = hProp.toInt().coerceAtLeast(1)
            val expectedLen = w * h * 4
            val rgba = ByteArray(expectedLen)
            if (dataProp is Uint8ClampedArray.Instance && dataProp.arrayStorage != null) {
                val raw = dataProp.arrayStorage!!
                raw.copyInto(rgba, 0, 0, minOf(expectedLen, raw.size))
            } else {
                val len = dataProp.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toInt() ?: 0
                for (i in 0 until minOf(expectedLen, len)) {
                    rgba[i] = dataProp.get(i, Scopable.OR_NULL)?.toInt()?.coerceIn(0, 255)?.toByte() ?: 0
                }
            }
            return ImageBuffer(w, h, PixelFormat.RGBA_8888, ImageColorSpace.SRGB, rgba)
        }
        // Blob duck typing: __bytes (Uint8Array) + optional type
        val blobBytesObj = source.get("__bytes", Scopable.OR_NULL)
        if (blobBytesObj is Uint8Array.Instance && blobBytesObj.arrayStorage != null) {
            val bytes = blobBytesObj.arrayStorage!!
            val mime = source.get("type", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            if (mime.contains("svg", ignoreCase = true) || ImageFormat.detectFromHeader(bytes) == ImageFormat.SVG) {
                WebViewFeaturePluginRegistry.all().firstNotNullOfOrNull {
                    it.decodeCustomImageBytes(bytes, mime, "blob:image", engine)
                }?.let { return it }
            }
            return ImageLoader.loadFromBytes(bytes)
        }
        return null
    }

    private fun wrapImageBitmap(buffer: ImageBuffer): GenericObject {
        val state = BitmapState(buffer = buffer, closed = false)
        val js = GenericObject(imageBitmapCtor, jsGlobal)
        bitmapStates[js] = state
        js.defineProperty("width", fn("get_width") { _, _ ->
            jsGlobal.wrap(if (state.closed || state.buffer == null) 0.0 else state.buffer!!.width.toDouble())
        }, jsGlobal.NOOP)
        js.defineProperty("height", fn("get_height") { _, _ ->
            jsGlobal.wrap(if (state.closed || state.buffer == null) 0.0 else state.buffer!!.height.toDouble())
        }, jsGlobal.NOOP)
        js.setHidden("close", fn("close") { _, _ ->
            state.closed = true
            state.buffer = null
            Undefined
        })
        return js
    }

    private fun createBitmapRenderingContextObject(
        canvasObj: GenericObject,
        getTargetContext2D: () -> ImageBuffer2DContext,
        onDirty: () -> Unit
    ): GenericObject {
        val ctxObj = GenericObject(bitmapRenderingContextCtor, jsGlobal)
        ctxObj.defineProperty("canvas", fn("get_canvas") { _, _ -> canvasObj }, jsGlobal.NOOP)
        ctxObj.setHidden("transferFromImageBitmap", fn("transferFromImageBitmap") { _, p ->
            val arg0 = p.getOrNull(0)
            val ctx2d = getTargetContext2D()
            if (arg0 == null || arg0 === Null || arg0 === Undefined) {
                ctx2d.save()
                ctx2d.resetTransform()
                ctx2d.clearRect(0f, 0f, ctx2d.width.toFloat(), ctx2d.height.toFloat())
                ctx2d.restore()
                onDirty()
                return@fn Undefined
            }
            val st = bitmapStates[arg0]
                ?: throw JSError.JavaException("TypeError", "Expected an ImageBitmap instance")
            if (st.closed || st.buffer == null) {
                throw JSError.JavaException("InvalidStateError", "Cannot transfer a closed ImageBitmap")
            }
            val src = st.buffer!!.asRgba8888()
            ctx2d.save()
            ctx2d.resetTransform()
            ctx2d.globalAlpha = 1f
            ctx2d.globalCompositeOperation = ImageBufferCompositeOperation.SOURCE_OVER
            ctx2d.clearRect(0f, 0f, ctx2d.width.toFloat(), ctx2d.height.toFloat())
            if (src.width == ctx2d.width && src.height == ctx2d.height) {
                ctx2d.putImageData(src, 0, 0)
            } else {
                ctx2d.drawImage(src, 0f, 0f)
            }
            ctx2d.restore()
            st.closed = true
            st.buffer = null
            onDirty()
            Undefined
        })
        return ctxObj
    }

    private fun createOffscreenCanvasObject(state: OffscreenState): GenericObject {
        val js = GenericObject(offscreenCanvasCtor, jsGlobal)
        offscreenStates[js] = state

        js.defineProperty("width", fn("get_width") { _, _ ->
            jsGlobal.wrap(state.backing.width.toDouble())
        }, fn("set_width") { _, p ->
            val nextW = (p.getOrNull(0)?.toInt() ?: state.backing.width).coerceAtLeast(1)
            if (nextW != state.backing.width) {
                state.backing.resize(nextW, state.backing.height)
                state.linkedCanvas?.setAttribute("width", nextW.toString())
                state.onDirty()
            }
            Undefined
        })
        js.defineProperty("height", fn("get_height") { _, _ ->
            jsGlobal.wrap(state.backing.height.toDouble())
        }, fn("set_height") { _, p ->
            val nextH = (p.getOrNull(0)?.toInt() ?: state.backing.height).coerceAtLeast(1)
            if (nextH != state.backing.height) {
                state.backing.resize(state.backing.width, nextH)
                state.linkedCanvas?.setAttribute("height", nextH.toString())
                state.onDirty()
            }
            Undefined
        })

        js.setHidden("getContext", fn("getContext") { _, p ->
            val kind = p.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString()?.lowercase().orEmpty()
            if (state.contextKind != null && state.contextKind != kind) {
                return@fn Null
            }
            when (kind) {
                "2d" -> {
                    state.context2dObj?.let { return@fn it }
                    state.contextKind = "2d"
                    val created = createContext2DForBuffer?.invoke(js, { state.backing }, state.onDirty)
                        ?: buildFallbackContext2D(js, state)
                    state.context2dObj = created
                    created
                }
                "bitmaprenderer" -> {
                    state.bitmapRendererObj?.let { return@fn it }
                    state.contextKind = "bitmaprenderer"
                    val created = createBitmapRenderingContextObject(
                        canvasObj = js,
                        getTargetContext2D = { state.backing.getContext("2d") },
                        onDirty = state.onDirty
                    )
                    state.bitmapRendererObj = created
                    created
                }
                else -> Null
            }
        })

        js.setHidden("transferToImageBitmap", fn("transferToImageBitmap") { _, _ ->
            val snapshot = state.backing.toImageBuffer()
            val ctx2d = state.backing.getContext("2d")
            ctx2d.save()
            ctx2d.resetTransform()
            ctx2d.clearRect(0f, 0f, ctx2d.width.toFloat(), ctx2d.height.toFloat())
            ctx2d.restore()
            state.onDirty()
            wrapImageBitmap(snapshot)
        })

        js.setHidden("convertToBlob", fn("convertToBlob") { _, p ->
            val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
            try {
                val opts = p.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }
                val rawType = opts?.get("type", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }
                    ?.toString()?.trim()?.lowercase().orEmpty()
                val quality = opts?.get("quality", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }
                    ?.toDouble()?.toFloat()?.coerceIn(0f, 1f) ?: 0.92f
                val buf = state.backing.toImageBuffer()
                val (encodedBytes, resolvedMime) = when (rawType) {
                    "image/webp" -> WebpLosslessEncoder.encode(buf) to "image/webp"
                    "image/jpeg", "image/jpg" -> ImageLoader.encode(
                        buf,
                        ImageEncodeOptions(format = ImageFormat.JPEG, quality = (quality * 100f).roundToInt().coerceIn(1, 100))
                    ) to "image/jpeg"
                    else -> ImageLoader.encode(buf, ImageEncodeOptions(format = ImageFormat.PNG)) to "image/png"
                }
                promise.resolve(createJsBlob(encodedBytes, resolvedMime))
            } catch (t: Throwable) {
                promise.reject(makeError("EncodingError", t.message ?: "OffscreenCanvas.convertToBlob failed"))
            }
            promise
        })

        return js
    }

    private fun buildFallbackContext2D(canvasObj: GenericObject, state: OffscreenState): GenericObject {
        val ctx = state.backing.getContext("2d")
        val js = GenericObject(jsGlobal)
        var fillStyleRaw: BaseObject = jsGlobal.wrap("#000000")
        var strokeStyleRaw: BaseObject = jsGlobal.wrap("#000000")

        js.defineProperty("canvas", fn("get_canvas") { _, _ -> canvasObj }, jsGlobal.NOOP)
        js.defineProperty("fillStyle", fn("get_fs") { _, _ -> fillStyleRaw }, fn("set_fs") { _, p ->
            val v = p.getOrNull(0) ?: return@fn Undefined
            RgbaColor.fromCss(v.toString())?.let { col ->
                fillStyleRaw = v
                ctx.fillStyle = ImageBufferPaintStyle.solid(col)
            }
            Undefined
        })
        js.defineProperty("strokeStyle", fn("get_ss") { _, _ -> strokeStyleRaw }, fn("set_ss") { _, p ->
            val v = p.getOrNull(0) ?: return@fn Undefined
            RgbaColor.fromCss(v.toString())?.let { col ->
                strokeStyleRaw = v
                ctx.strokeStyle = ImageBufferPaintStyle.solid(col)
            }
            Undefined
        })
        js.defineProperty("globalAlpha", fn("get_ga") { _, _ -> jsGlobal.wrap(ctx.globalAlpha.toDouble()) }, fn("set_ga") { _, p ->
            p.getOrNull(0)?.toDouble()?.toFloat()?.takeIf { it.isFinite() && it in 0f..1f }?.let { ctx.globalAlpha = it }
            Undefined
        })
        js.defineProperty("lineWidth", fn("get_lw") { _, _ -> jsGlobal.wrap(ctx.lineWidth.toDouble()) }, fn("set_lw") { _, p ->
            val w = p.getOrNull(0)?.toDouble()?.toFloat() ?: 1f
            if (w > 0f) ctx.lineWidth = w
            Undefined
        })

        js.setHidden("save", fn("save") { _, _ -> ctx.save(); Undefined })
        js.setHidden("restore", fn("restore") { _, _ -> ctx.restore(); Undefined })
        js.setHidden("reset", fn("reset") { _, _ -> ctx.reset(); state.onDirty(); Undefined })
        js.setHidden("scale", fn("scale") { _, p -> ctx.scale(f(p, 0, 1f), f(p, 1, 1f)); Undefined })
        js.setHidden("rotate", fn("rotate") { _, p -> ctx.rotate(f(p, 0, 0f)); Undefined })
        js.setHidden("translate", fn("translate") { _, p -> ctx.translate(f(p, 0, 0f), f(p, 1, 0f)); Undefined })
        js.setHidden("clearRect", fn("clearRect") { _, p -> ctx.clearRect(f(p, 0), f(p, 1), f(p, 2), f(p, 3)); state.onDirty(); Undefined })
        js.setHidden("fillRect", fn("fillRect") { _, p -> ctx.fillRect(f(p, 0), f(p, 1), f(p, 2), f(p, 3)); state.onDirty(); Undefined })
        js.setHidden("strokeRect", fn("strokeRect") { _, p -> ctx.strokeRect(f(p, 0), f(p, 1), f(p, 2), f(p, 3)); state.onDirty(); Undefined })
        js.setHidden("beginPath", fn("beginPath") { _, _ -> ctx.beginPath(); Undefined })
        js.setHidden("closePath", fn("closePath") { _, _ -> ctx.closePath(); Undefined })
        js.setHidden("moveTo", fn("moveTo") { _, p -> ctx.moveTo(f(p, 0), f(p, 1)); Undefined })
        js.setHidden("lineTo", fn("lineTo") { _, p -> ctx.lineTo(f(p, 0), f(p, 1)); Undefined })
        js.setHidden("rect", fn("rect") { _, p -> ctx.rect(f(p, 0), f(p, 1), f(p, 2), f(p, 3)); Undefined })
        js.setHidden("fill", fn("fill") { _, _ -> ctx.fill(); state.onDirty(); Undefined })
        js.setHidden("stroke", fn("stroke") { _, _ -> ctx.stroke(); state.onDirty(); Undefined })
        js.setHidden("fillText", fn("fillText") { _, p ->
            ctx.fillText(p.getOrNull(0)?.toString().orEmpty(), f(p, 1), f(p, 2), p.getOrNull(3)?.takeIf { it !== Undefined }?.toDouble()?.toFloat())
            state.onDirty()
            Undefined
        })
        js.setHidden("drawImage", fn("drawImage") { _, p ->
            val srcObj = p.getOrNull(0) ?: return@fn Undefined
            val srcBuf = unwrapOffscreenOrBitmapBuffer(srcObj)
                ?: registry.unwrapElement(srcObj)?.let { engine.resolveCanvasBackingBuffer(it) }
                ?: return@fn Undefined
            when (p.size) {
                3 -> ctx.drawImage(srcBuf, f(p, 1), f(p, 2))
                5 -> ctx.drawImage(srcBuf, f(p, 1), f(p, 2), f(p, 3), f(p, 4))
                in 9..Int.MAX_VALUE -> ctx.drawImage(srcBuf, f(p, 1), f(p, 2), f(p, 3), f(p, 4), f(p, 5), f(p, 6), f(p, 7), f(p, 8))
            }
            state.onDirty()
            Undefined
        })
        js.setHidden("getImageData", fn("getImageData") { _, p ->
            val x = p.getOrNull(0)?.toInt() ?: 0
            val y = p.getOrNull(1)?.toInt() ?: 0
            val w = (p.getOrNull(2)?.toInt() ?: 1).coerceAtLeast(1)
            val h = (p.getOrNull(3)?.toInt() ?: 1).coerceAtLeast(1)
            val rgba = ctx.getImageDataRgba(x, y, w, h)
            val ctor = jsGlobal.get("Uint8ClampedArray", Scopable.OR_NULL)
            val clamped = if (ctor is BaseFunction) ctor.construct(jsGlobal.wrap(rgba.size.toDouble()))
            else Uint8ClampedArray.Instance(jsGlobal, null, rgba.copyOf())
            (clamped as? Uint8ClampedArray.Instance)?.arrayStorage?.let { rgba.copyInto(it, 0, 0, minOf(rgba.size, it.size)) }
            GenericObject(jsGlobal).apply {
                set("width", jsGlobal.wrap(w.toDouble()))
                set("height", jsGlobal.wrap(h.toDouble()))
                set("data", clamped)
            }
        })
        js.setHidden("putImageData", fn("putImageData") { _, p ->
            val imgData = p.getOrNull(0) ?: return@fn Undefined
            val w = imgData.get("width", Scopable.OR_NULL)?.toInt()?.coerceAtLeast(1) ?: 1
            val h = imgData.get("height", Scopable.OR_NULL)?.toInt()?.coerceAtLeast(1) ?: 1
            val dataObj = imgData.get("data", Scopable.OR_NULL) ?: return@fn Undefined
            val len = w * h * 4
            val rgba = ByteArray(len)
            if (dataObj is Uint8ClampedArray.Instance && dataObj.arrayStorage != null) {
                dataObj.arrayStorage!!.copyInto(rgba, 0, 0, minOf(len, dataObj.arrayStorage!!.size))
            } else {
                val arrLen = dataObj.get("length", Scopable.OR_NULL)?.toInt() ?: 0
                for (i in 0 until minOf(len, arrLen)) {
                    rgba[i] = dataObj.get(i, Scopable.OR_NULL)?.toInt()?.coerceIn(0, 255)?.toByte() ?: 0
                }
            }
            ctx.putImageDataRgba(rgba, w, h, p.getOrNull(1)?.toInt() ?: 0, p.getOrNull(2)?.toInt() ?: 0)
            state.onDirty()
            Undefined
        })
        return js
    }

    private fun createJsBlob(bytes: ByteArray, mimeType: String): BaseObject {
        val rawUint8Ctor = jsGlobal.get("Uint8Array", Scopable.OR_NULL) as? Uint8Array
        val u8 = Uint8Array.Instance(jsGlobal, rawUint8Ctor, bytes)
        val blobCtor = jsGlobal.get("Blob", Scopable.OR_NULL) as? BaseFunction
        if (blobCtor != null) {
            val parts = GenericArray(jsGlobal, jsGlobal.Array, arrayOf(u8))
            val opts = GenericObject(jsGlobal).apply { set("type", jsGlobal.wrap(mimeType)) }
            return blobCtor.construct(parts, opts)
        }
        return GenericObject(jsGlobal).apply {
            setHidden("__bytes", u8)
            setHidden("size", jsGlobal.wrap(bytes.size.toDouble()))
            setHidden("type", jsGlobal.wrap(mimeType))
            setHidden("arrayBuffer", fn("arrayBuffer") { _, _ ->
                JSPromise.Instance(jsGlobal, jsGlobal.Promise).apply {
                    val abCtor = jsGlobal.get("ArrayBuffer", Scopable.OR_NULL) as? BaseFunction
                    val ab = abCtor?.construct(jsGlobal.wrap(bytes.size.toDouble()))
                    if (ab != null) {
                        val storage = (ab.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance)?.arrayStorage
                        if (storage != null) bytes.copyInto(storage)
                        resolve(ab)
                    } else {
                        resolve(u8)
                    }
                }
            })
        }
    }

    private fun makeError(name: String, message: String): BaseObject =
        GenericObject(jsGlobal).apply {
            set("name", jsGlobal.wrap(name))
            set("message", jsGlobal.wrap(message))
        }

    private fun exposeGlobal(name: String, value: BaseObject) {
        jsGlobal.setHidden(name, value)
        (jsGlobal.get("window", Scopable.OR_NULL) as? GenericObject)?.setHidden(name, value)
    }

    private fun f(params: Array<out BaseObject>, idx: Int, defaultVal: Float = 0f): Float =
        params.getOrNull(idx)?.takeIf { it !== Undefined && it !== Null }?.toDouble()?.toFloat() ?: defaultVal

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }
}
