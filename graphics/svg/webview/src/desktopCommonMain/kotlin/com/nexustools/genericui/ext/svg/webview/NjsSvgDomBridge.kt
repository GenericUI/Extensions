package com.nexustools.genericui.ext.svg.webview

import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Undefined
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Installs W3C SVG DOM constructors, constants, geometry factory helpers, and element prototype
 * bindings (`SVGElement`, `SVGSVGElement`, `SVGForeignObjectElement`, `SVGFilterElement`,
 * `SVGFEColorMatrixElement`, `SVGFEGaussianBlurElement`, `SVGFEOffsetElement`,
 * `SVGFEDropShadowElement`, `SVGFEFloodElement`, `SVGFEBlendElement`, `SVGFECompositeElement`)
 * onto a desktop WebView NJS worker runtime.
 */
class NjsSvgDomBridge(
    private val context: WebViewWorkerPluginContext
) {
    private val jsGlobal = context.jsGlobal
    private val windowObj = context.windowObj
    private val registry = context.registry
    private val engine = context.engine

    fun install() {
        val elemProto = (jsGlobal.get("Element", Scopable.OR_NULL) as? BaseFunction)?.prototype()
        val svgElemCtor = (jsGlobal.get("SVGElement", Scopable.OR_NULL) as? BaseFunction)
            ?: createMarkerCtor("SVGElement", elemProto).also { exposeGlobal("SVGElement", it) }
        val svgElemProto = svgElemCtor.prototype() as? GenericObject
        val svgSvgCtor = (jsGlobal.get("SVGSVGElement", Scopable.OR_NULL) as? BaseFunction)
            ?: createMarkerCtor("SVGSVGElement", svgElemProto).also { exposeGlobal("SVGSVGElement", it) }
        val svgSvgProto = svgSvgCtor.prototype() as? GenericObject

        exposeGlobal("SVGElement", svgElemCtor)
        exposeGlobal("SVGSVGElement", svgSvgCtor)

        if (svgElemProto != null) {
            installSvgElementPrototype(svgElemProto)
        }
        if (svgSvgProto != null) {
            installSvgSvgPrototype(svgSvgProto)
        }

        val foreignObjectCtor = createMarkerCtor("SVGForeignObjectElement", svgElemProto)
        installSvgForeignObjectPrototype(foreignObjectCtor.prototype() as GenericObject)
        registerSvgCtor("SVGForeignObjectElement", listOf("foreignobject"), foreignObjectCtor)

        val filterCtor = createMarkerCtor("SVGFilterElement", svgElemProto)
        installSvgFilterPrototype(filterCtor.prototype() as GenericObject)
        registerSvgCtor("SVGFilterElement", listOf("filter"), filterCtor)

        val feColorMatrixCtor = createMarkerCtor("SVGFEColorMatrixElement", svgElemProto)
        installFeColorMatrixConstantsAndProto(feColorMatrixCtor)
        registerSvgCtor("SVGFEColorMatrixElement", listOf("fecolormatrix"), feColorMatrixCtor)

        val feGaussianBlurCtor = createMarkerCtor("SVGFEGaussianBlurElement", svgElemProto)
        installFeGaussianBlurProto(feGaussianBlurCtor.prototype() as GenericObject)
        registerSvgCtor("SVGFEGaussianBlurElement", listOf("fegaussianblur"), feGaussianBlurCtor)

        val feOffsetCtor = createMarkerCtor("SVGFEOffsetElement", svgElemProto)
        installFeOffsetProto(feOffsetCtor.prototype() as GenericObject)
        registerSvgCtor("SVGFEOffsetElement", listOf("feoffset"), feOffsetCtor)

        val feDropShadowCtor = createMarkerCtor("SVGFEDropShadowElement", svgElemProto)
        installFeDropShadowProto(feDropShadowCtor.prototype() as GenericObject)
        registerSvgCtor("SVGFEDropShadowElement", listOf("fedropshadow"), feDropShadowCtor)

        val feFloodCtor = createMarkerCtor("SVGFEFloodElement", svgElemProto)
        installFilterResultProto(feFloodCtor.prototype() as GenericObject)
        registerSvgCtor("SVGFEFloodElement", listOf("feflood"), feFloodCtor)

        val feBlendCtor = createMarkerCtor("SVGFEBlendElement", svgElemProto)
        installFeBlendConstantsAndProto(feBlendCtor)
        registerSvgCtor("SVGFEBlendElement", listOf("feblend"), feBlendCtor)

        val feCompositeCtor = createMarkerCtor("SVGFECompositeElement", svgElemProto)
        installFeCompositeConstantsAndProto(feCompositeCtor)
        registerSvgCtor("SVGFECompositeElement", listOf("fecomposite"), feCompositeCtor)
    }

    private fun installSvgElementPrototype(proto: GenericObject) {
        proto.setHidden("getBBox", fn("getBBox") { _this, _ ->
            val el = registry.unwrapElement(_this) ?: return@fn createSvgRect(0.0, 0.0, 0.0, 0.0)
            val local = computeLocalBBox(el)
            if (local != null) {
                local
            } else {
                val rect = engine.computeDomRect(el)
                createSvgRect(rect.x, rect.y, rect.width, rect.height)
            }
        })
        proto.defineProperty("ownerSVGElement", fn("get_ownerSVGElement") { _this, _ ->
            val el = registry.unwrapElement(_this) ?: return@fn Null
            var cur = el.parentElement
            while (cur != null) {
                if (cur.lowerTagName == "svg") return@fn registry.wrapElement(cur)
                cur = cur.parentElement
            }
            Null
        }, jsGlobal.NOOP)
        proto.defineProperty("viewportElement", fn("get_viewportElement") { _this, _ ->
            val el = registry.unwrapElement(_this) ?: return@fn Null
            var cur = el.parentElement
            while (cur != null) {
                if (cur.lowerTagName == "svg") return@fn registry.wrapElement(cur)
                cur = cur.parentElement
            }
            Null
        }, jsGlobal.NOOP)
    }

    private fun installSvgSvgPrototype(proto: GenericObject) {
        proto.setHidden("createSVGMatrix", fn("createSVGMatrix") { _, _ ->
            createSvgMatrix(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)
        })
        proto.setHidden("createSVGPoint", fn("createSVGPoint") { _, _ ->
            createSvgPoint(0.0, 0.0)
        })
        proto.setHidden("createSVGRect", fn("createSVGRect") { _, _ ->
            createSvgRect(0.0, 0.0, 0.0, 0.0)
        })
        proto.defineProperty("viewBox", fn("get_viewBox") { _this, _ ->
            val el = registry.unwrapElement(_this) ?: return@fn Null
            val parts = el.getAttribute("viewBox")?.trim()?.split(Regex("[\\s,]+"))?.mapNotNull { it.toDoubleOrNull() }
            val r = if (parts != null && parts.size >= 4) {
                createSvgRect(parts[0], parts[1], parts[2], parts[3])
            } else {
                createSvgRect(0.0, 0.0, 0.0, 0.0)
            }
            GenericObject(jsGlobal).apply {
                set("baseVal", r)
                set("animVal", r)
            }
        }, jsGlobal.NOOP)
    }

    private fun installSvgForeignObjectPrototype(proto: GenericObject) {
        defineAnimatedLength(proto, "x", 0.0)
        defineAnimatedLength(proto, "y", 0.0)
        defineAnimatedLength(proto, "width", 0.0)
        defineAnimatedLength(proto, "height", 0.0)
    }

    private fun installSvgFilterPrototype(proto: GenericObject) {
        defineAnimatedLength(proto, "x", -0.1)
        defineAnimatedLength(proto, "y", -0.1)
        defineAnimatedLength(proto, "width", 1.2)
        defineAnimatedLength(proto, "height", 1.2)
        defineAnimatedEnumString(proto, "filterUnits", "objectBoundingBox")
        defineAnimatedEnumString(proto, "primitiveUnits", "userSpaceOnUse")
    }

    private fun installFeColorMatrixConstantsAndProto(ctor: BaseFunction) {
        val constants = listOf(
            "SVG_FECOLORMATRIX_TYPE_UNKNOWN" to 0.0,
            "SVG_FECOLORMATRIX_TYPE_MATRIX" to 1.0,
            "SVG_FECOLORMATRIX_TYPE_SATURATE" to 2.0,
            "SVG_FECOLORMATRIX_TYPE_HUEROTATE" to 3.0,
            "SVG_FECOLORMATRIX_TYPE_LUMINANCETOALPHA" to 4.0
        )
        val proto = ctor.prototype() as GenericObject
        for ((name, value) in constants) {
            (ctor as? GenericObject)?.setHidden(name, jsGlobal.wrap(value))
            proto.setHidden(name, jsGlobal.wrap(value))
        }
        installFilterInputAndResult(proto)
        proto.defineProperty("type", fn("get_type") { _this, _ ->
            val el = registry.unwrapElement(_this)
            val code = when (el?.getAttribute("type")?.trim()?.lowercase()) {
                "matrix", null, "" -> 1.0
                "saturate" -> 2.0
                "huerotate" -> 3.0
                "luminancetoalpha" -> 4.0
                else -> 0.0
            }
            animatedVal(jsGlobal.wrap(code))
        }, jsGlobal.NOOP)
        proto.defineProperty("values", fn("get_values") { _this, _ ->
            val el = registry.unwrapElement(_this)
            val raw = el?.getAttribute("values").orEmpty()
            val nums = Regex("[-+]?(?:\\d*\\.\\d+|\\d+\\.?)(?:[eE][-+]?\\d+)?")
                .findAll(raw)
                .mapNotNull { it.value.toDoubleOrNull() }
                .map { v ->
                    GenericObject(jsGlobal).apply {
                        set("value", jsGlobal.wrap(v))
                    } as BaseObject?
                }
                .toList()
                .toTypedArray()
            val listObj = com.nexustools.njs.runtime.GenericArray(jsGlobal, jsGlobal.Array, nums).apply {
                setHidden("numberOfItems", jsGlobal.wrap(nums.size.toDouble()))
                setHidden("getItem", fn("getItem") { arrThis, p ->
                    val idx = p.getOrNull(0)?.toInt() ?: -1
                    (arrThis as? com.nexustools.njs.runtime.AbstractArray<*>)?.get(idx, Scopable.OR_NULL) ?: Null
                })
            }
            animatedVal(listObj)
        }, jsGlobal.NOOP)
    }

    private fun installFeGaussianBlurProto(proto: GenericObject) {
        installFilterInputAndResult(proto)
        proto.defineProperty("stdDeviationX", fn("get_sdX") { _this, _ ->
            val (sx, _) = readStdDeviation(registry.unwrapElement(_this), 0.0)
            animatedVal(jsGlobal.wrap(sx))
        }, jsGlobal.NOOP)
        proto.defineProperty("stdDeviationY", fn("get_sdY") { _this, _ ->
            val (_, sy) = readStdDeviation(registry.unwrapElement(_this), 0.0)
            animatedVal(jsGlobal.wrap(sy))
        }, jsGlobal.NOOP)
        defineAnimatedEnumString(proto, "edgeMode", "duplicate")
        proto.setHidden("setStdDeviation", fn("setStdDeviation") { _this, p ->
            val el = registry.unwrapElement(_this) ?: return@fn Undefined
            val sx = p.getOrNull(0)?.toDouble() ?: 0.0
            val sy = p.getOrNull(1)?.takeIf { it !== Undefined }?.toDouble() ?: sx
            el.setAttribute("stdDeviation", "$sx $sy")
            Undefined
        })
    }

    private fun installFeOffsetProto(proto: GenericObject) {
        installFilterInputAndResult(proto)
        defineAnimatedNumber(proto, "dx", 0.0)
        defineAnimatedNumber(proto, "dy", 0.0)
    }

    private fun installFeDropShadowProto(proto: GenericObject) {
        installFilterInputAndResult(proto)
        defineAnimatedNumber(proto, "dx", 2.0)
        defineAnimatedNumber(proto, "dy", 2.0)
        proto.defineProperty("stdDeviationX", fn("get_sdX") { _this, _ ->
            val (sx, _) = readStdDeviation(registry.unwrapElement(_this), 2.0)
            animatedVal(jsGlobal.wrap(sx))
        }, jsGlobal.NOOP)
        proto.defineProperty("stdDeviationY", fn("get_sdY") { _this, _ ->
            val (_, sy) = readStdDeviation(registry.unwrapElement(_this), 2.0)
            animatedVal(jsGlobal.wrap(sy))
        }, jsGlobal.NOOP)
        proto.setHidden("setStdDeviation", fn("setStdDeviation") { _this, p ->
            val el = registry.unwrapElement(_this) ?: return@fn Undefined
            val sx = p.getOrNull(0)?.toDouble() ?: 2.0
            val sy = p.getOrNull(1)?.takeIf { it !== Undefined }?.toDouble() ?: sx
            el.setAttribute("stdDeviation", "$sx $sy")
            Undefined
        })
    }

    private fun installFeBlendConstantsAndProto(ctor: BaseFunction) {
        val constants = listOf(
            "SVG_FEBLEND_MODE_UNKNOWN" to 0.0,
            "SVG_FEBLEND_MODE_NORMAL" to 1.0,
            "SVG_FEBLEND_MODE_MULTIPLY" to 2.0,
            "SVG_FEBLEND_MODE_SCREEN" to 3.0,
            "SVG_FEBLEND_MODE_DARKEN" to 4.0,
            "SVG_FEBLEND_MODE_LIGHTEN" to 5.0
        )
        val proto = ctor.prototype() as GenericObject
        for ((name, value) in constants) {
            (ctor as? GenericObject)?.setHidden(name, jsGlobal.wrap(value))
            proto.setHidden(name, jsGlobal.wrap(value))
        }
        installFilterInputAndResult(proto)
        defineAnimatedAttrString(proto, "in2", "in2", "")
        defineAnimatedEnumString(proto, "mode", "normal")
    }

    private fun installFeCompositeConstantsAndProto(ctor: BaseFunction) {
        val constants = listOf(
            "SVG_FECOMPOSITE_OPERATOR_UNKNOWN" to 0.0,
            "SVG_FECOMPOSITE_OPERATOR_OVER" to 1.0,
            "SVG_FECOMPOSITE_OPERATOR_IN" to 2.0,
            "SVG_FECOMPOSITE_OPERATOR_OUT" to 3.0,
            "SVG_FECOMPOSITE_OPERATOR_ATOP" to 4.0,
            "SVG_FECOMPOSITE_OPERATOR_XOR" to 5.0,
            "SVG_FECOMPOSITE_OPERATOR_ARITHMETIC" to 6.0
        )
        val proto = ctor.prototype() as GenericObject
        for ((name, value) in constants) {
            (ctor as? GenericObject)?.setHidden(name, jsGlobal.wrap(value))
            proto.setHidden(name, jsGlobal.wrap(value))
        }
        installFilterInputAndResult(proto)
        defineAnimatedAttrString(proto, "in2", "in2", "")
        defineAnimatedEnumString(proto, "operator", "over")
        defineAnimatedNumber(proto, "k1", 0.0)
        defineAnimatedNumber(proto, "k2", 0.0)
        defineAnimatedNumber(proto, "k3", 0.0)
        defineAnimatedNumber(proto, "k4", 0.0)
    }

    private fun installFilterInputAndResult(proto: GenericObject) {
        defineAnimatedAttrString(proto, "in1", "in", "SourceGraphic")
        installFilterResultProto(proto)
    }

    private fun installFilterResultProto(proto: GenericObject) {
        defineAnimatedAttrString(proto, "result", "result", "")
    }

    private fun defineAnimatedLength(proto: GenericObject, attrName: String, defaultValue: Double) {
        proto.defineProperty(attrName, fn("get_$attrName") { _this, _ ->
            val el = registry.unwrapElement(_this)
            val v = el?.getAttribute(attrName)?.trim()?.removeSuffix("px")?.toDoubleOrNull() ?: defaultValue
            val lenObj = GenericObject(jsGlobal).apply {
                set("value", jsGlobal.wrap(v))
                set("valueInSpecifiedUnits", jsGlobal.wrap(v))
                set("unitType", jsGlobal.wrap(1.0))
                set("valueAsString", jsGlobal.wrap(v.toString()))
            }
            animatedVal(lenObj)
        }, jsGlobal.NOOP)
    }

    private fun defineAnimatedNumber(proto: GenericObject, attrName: String, defaultValue: Double) {
        proto.defineProperty(attrName, fn("get_$attrName") { _this, _ ->
            val el = registry.unwrapElement(_this)
            val v = el?.getAttribute(attrName)?.trim()?.toDoubleOrNull() ?: defaultValue
            animatedVal(jsGlobal.wrap(v))
        }, jsGlobal.NOOP)
    }

    private fun defineAnimatedAttrString(proto: GenericObject, jsProp: String, attrName: String, defaultValue: String) {
        proto.defineProperty(jsProp, fn("get_$jsProp") { _this, _ ->
            val el = registry.unwrapElement(_this)
            val v = el?.getAttribute(attrName) ?: defaultValue
            animatedVal(jsGlobal.wrap(v))
        }, jsGlobal.NOOP)
    }

    private fun defineAnimatedEnumString(proto: GenericObject, attrName: String, defaultValue: String) {
        defineAnimatedAttrString(proto, attrName, attrName, defaultValue)
    }

    private fun animatedVal(value: BaseObject): GenericObject = GenericObject(jsGlobal).apply {
        set("baseVal", value)
        set("animVal", value)
    }

    private fun readStdDeviation(el: WebDomElement?, defaultVal: Double): Pair<Double, Double> {
        val raw = el?.getAttribute("stdDeviation") ?: return defaultVal to defaultVal
        val nums = Regex("[-+]?(?:\\d*\\.\\d+|\\d+\\.?)(?:[eE][-+]?\\d+)?")
            .findAll(raw)
            .mapNotNull { it.value.toDoubleOrNull() }
            .toList()
        val sx = nums.getOrNull(0) ?: defaultVal
        val sy = nums.getOrNull(1) ?: sx
        return sx to sy
    }

    private fun computeLocalBBox(el: WebDomElement): GenericObject? {
        fun dAttr(name: String): Double? = el.getAttribute(name)?.trim()?.removeSuffix("px")?.toDoubleOrNull()
        return when (el.lowerTagName) {
            "rect", "foreignobject", "image" -> createSvgRect(
                dAttr("x") ?: 0.0,
                dAttr("y") ?: 0.0,
                (dAttr("width") ?: 0.0).coerceAtLeast(0.0),
                (dAttr("height") ?: 0.0).coerceAtLeast(0.0)
            )
            "circle" -> {
                val cx = dAttr("cx") ?: 0.0
                val cy = dAttr("cy") ?: 0.0
                val r = (dAttr("r") ?: 0.0).coerceAtLeast(0.0)
                createSvgRect(cx - r, cy - r, r * 2.0, r * 2.0)
            }
            "ellipse" -> {
                val cx = dAttr("cx") ?: 0.0
                val cy = dAttr("cy") ?: 0.0
                val rx = (dAttr("rx") ?: 0.0).coerceAtLeast(0.0)
                val ry = (dAttr("ry") ?: 0.0).coerceAtLeast(0.0)
                createSvgRect(cx - rx, cy - ry, rx * 2.0, ry * 2.0)
            }
            "line" -> {
                val x1 = dAttr("x1") ?: 0.0
                val y1 = dAttr("y1") ?: 0.0
                val x2 = dAttr("x2") ?: 0.0
                val y2 = dAttr("y2") ?: 0.0
                createSvgRect(minOf(x1, x2), minOf(y1, y2), kotlin.math.abs(x2 - x1), kotlin.math.abs(y2 - y1))
            }
            else -> null
        }
    }

    private fun createSvgRect(x: Double, y: Double, w: Double, h: Double): GenericObject =
        GenericObject(jsGlobal).apply {
            set("x", jsGlobal.wrap(x))
            set("y", jsGlobal.wrap(y))
            set("width", jsGlobal.wrap(w))
            set("height", jsGlobal.wrap(h))
        }

    private fun createSvgPoint(x: Double, y: Double): GenericObject =
        GenericObject(jsGlobal).apply {
            set("x", jsGlobal.wrap(x))
            set("y", jsGlobal.wrap(y))
            setHidden("matrixTransform", fn("matrixTransform") { _this, p ->
                val m = p.getOrNull(0)
                val px = _this.get("x", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
                val py = _this.get("y", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
                val a = m?.get("a", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: 1.0
                val b = m?.get("b", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
                val c = m?.get("c", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
                val d = m?.get("d", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: 1.0
                val e = m?.get("e", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
                val f = m?.get("f", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
                createSvgPoint(a * px + c * py + e, b * px + d * py + f)
            })
        }

    private fun createSvgMatrix(a: Double, b: Double, c: Double, d: Double, e: Double, f: Double): GenericObject =
        GenericObject(jsGlobal).apply {
            set("a", jsGlobal.wrap(a))
            set("b", jsGlobal.wrap(b))
            set("c", jsGlobal.wrap(c))
            set("d", jsGlobal.wrap(d))
            set("e", jsGlobal.wrap(e))
            set("f", jsGlobal.wrap(f))

            fun mult(oa: Double, ob: Double, oc: Double, od: Double, oe: Double, of: Double) =
                createSvgMatrix(
                    a * oa + c * ob,
                    b * oa + d * ob,
                    a * oc + c * od,
                    b * oc + d * od,
                    a * oe + c * of + e,
                    b * oe + d * of + f
                )

            setHidden("multiply", fn("multiply") { _, p ->
                val m = p.getOrNull(0)
                val oa = m?.get("a", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: 1.0
                val ob = m?.get("b", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
                val oc = m?.get("c", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
                val od = m?.get("d", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: 1.0
                val oe = m?.get("e", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
                val of = m?.get("f", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
                mult(oa, ob, oc, od, oe, of)
            })
            setHidden("translate", fn("translate") { _, p ->
                val tx = p.getOrNull(0)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
                val ty = p.getOrNull(1)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
                mult(1.0, 0.0, 0.0, 1.0, tx, ty)
            })
            setHidden("scale", fn("scale") { _, p ->
                val s = p.getOrNull(0)?.takeIf { it !== Undefined }?.toDouble() ?: 1.0
                mult(s, 0.0, 0.0, s, 0.0, 0.0)
            })
            setHidden("scaleNonUniform", fn("scaleNonUniform") { _, p ->
                val sx = p.getOrNull(0)?.takeIf { it !== Undefined }?.toDouble() ?: 1.0
                val sy = p.getOrNull(1)?.takeIf { it !== Undefined }?.toDouble() ?: 1.0
                mult(sx, 0.0, 0.0, sy, 0.0, 0.0)
            })
            setHidden("rotate", fn("rotate") { _, p ->
                val rad = (p.getOrNull(0)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0) * PI / 180.0
                val cs = cos(rad)
                val sn = sin(rad)
                mult(cs, sn, -sn, cs, 0.0, 0.0)
            })
            setHidden("flipX", fn("flipX") { _, _ -> mult(-1.0, 0.0, 0.0, 1.0, 0.0, 0.0) })
            setHidden("flipY", fn("flipY") { _, _ -> mult(1.0, 0.0, 0.0, -1.0, 0.0, 0.0) })
            setHidden("skewX", fn("skewX") { _, p ->
                val rad = (p.getOrNull(0)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0) * PI / 180.0
                mult(1.0, 0.0, tan(rad), 1.0, 0.0, 0.0)
            })
            setHidden("skewY", fn("skewY") { _, p ->
                val rad = (p.getOrNull(0)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0) * PI / 180.0
                mult(1.0, tan(rad), 0.0, 1.0, 0.0, 0.0)
            })
            setHidden("inverse", fn("inverse") { _, _ ->
                val det = a * d - b * c
                if (det == 0.0) {
                    throw JSError.JavaException("InvalidStateError", "SVGMatrix is not invertible")
                }
                createSvgMatrix(
                    d / det,
                    -b / det,
                    -c / det,
                    a / det,
                    (c * f - d * e) / det,
                    (b * e - a * f) / det
                )
            })
        }

    private fun createMarkerCtor(name: String, parentProto: BaseObject?): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            init {
                if (parentProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(parentProto)
                }
            }
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor: $name")
            override fun construct(vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor: $name")
            override fun name(): String = name
        }

    private fun registerSvgCtor(ctorName: String, tags: List<String>, ctor: BaseFunction) {
        exposeGlobal(ctorName, ctor)
        for (tag in tags) {
            registry.registerHtmlTagConstructor(tag, ctor)
        }
    }

    private fun exposeGlobal(name: String, value: BaseObject) {
        jsGlobal.setHidden(name, value)
        windowObj.setHidden(name, value)
    }

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }
}
