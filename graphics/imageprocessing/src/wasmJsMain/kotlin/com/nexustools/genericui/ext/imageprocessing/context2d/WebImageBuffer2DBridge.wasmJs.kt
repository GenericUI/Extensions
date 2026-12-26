@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.nexustools.genericui.ext.imageprocessing.context2d

import com.nexustools.genericui.web.WebBrowserDomBridge
import com.nexustools.genericui.web.WebDomElement

@JsFun("(peer, w, h) => { try { if (peer.width !== w) peer.width = w; if (peer.height !== h) peer.height = h; } catch (_e) {} }")
private external fun wasmEnsureCanvasSize(peer: JsAny, w: Int, h: Int)

@JsFun("(peer, newW, newH) => { " +
    "try { " +
    "  const oldW = peer.width | 0; const oldH = peer.height | 0; " +
    "  if ((oldW !== newW || oldH !== newH) && oldW > 0 && oldH > 0 && typeof peer.getContext === 'function') { " +
    "    const tmp = document.createElement('canvas'); " +
    "    tmp.width = oldW; tmp.height = oldH; " +
    "    const tmpCtx = tmp.getContext('2d'); " +
    "    if (tmpCtx) tmpCtx.drawImage(peer, 0, 0); " +
    "    return tmp; " +
    "  } " +
    "} catch (_e) {} " +
    "return null; }")
private external fun wasmSnapshotCanvasBeforeResize(peer: JsAny, newW: Int, newH: Int): JsAny?

@JsFun("(peer, newW, newH, snapshot) => { " +
    "try { " +
    "  if (peer.width !== newW) peer.width = newW; " +
    "  if (peer.height !== newH) peer.height = newH; " +
    "  if (snapshot && typeof peer.getContext === 'function') { " +
    "    const ctx = peer.getContext('2d'); " +
    "    if (ctx) ctx.drawImage(snapshot, 0, 0); " +
    "  } " +
    "} catch (_e) {} }")
private external fun wasmFinishResizeSurface2D(peer: JsAny, newW: Int, newH: Int, snapshot: JsAny?)

@JsFun("(peer, x, y, w, h, a, b, c, d, e, f) => { " +
    "try { " +
    "  if (typeof peer.getContext !== 'function') return; " +
    "  const ctx = peer.getContext('2d'); if (!ctx) return; " +
    "  ctx.save(); " +
    "  ctx.setTransform(a, b, c, d, e, f); " +
    "  ctx.clearRect(x, y, w, h); " +
    "  ctx.restore(); " +
    "} catch (_e) {} }")
private external fun wasmClearRect(
    peer: JsAny,
    x: Float,
    y: Float,
    w: Float,
    h: Float,
    a: Float,
    b: Float,
    c: Float,
    d: Float,
    e: Float,
    f: Float
)

@JsFun("(peer, x, y, w, h, fillCss, alpha, compOp, a, b, c, d, e, f) => { " +
    "try { " +
    "  if (typeof peer.getContext !== 'function') return; " +
    "  const ctx = peer.getContext('2d'); if (!ctx) return; " +
    "  ctx.save(); " +
    "  ctx.setTransform(a, b, c, d, e, f); " +
    "  ctx.globalAlpha = alpha; " +
    "  ctx.globalCompositeOperation = compOp; " +
    "  ctx.fillStyle = fillCss; " +
    "  ctx.fillRect(x, y, w, h); " +
    "  ctx.restore(); " +
    "} catch (_e) {} }")
private external fun wasmFillRect(
    peer: JsAny,
    x: Float,
    y: Float,
    w: Float,
    h: Float,
    fillCss: String,
    alpha: Float,
    compOp: String,
    a: Float,
    b: Float,
    c: Float,
    d: Float,
    e: Float,
    f: Float
)

@JsFun("(peer, x, y, w, h, strokeCss, lineWidth, lineCap, lineJoin, miterLimit, lineDashCsv, lineDashOffset, alpha, compOp, a, b, c, d, e, f) => { " +
    "try { " +
    "  if (typeof peer.getContext !== 'function') return; " +
    "  const ctx = peer.getContext('2d'); if (!ctx) return; " +
    "  ctx.save(); " +
    "  ctx.setTransform(a, b, c, d, e, f); " +
    "  ctx.globalAlpha = alpha; " +
    "  ctx.globalCompositeOperation = compOp; " +
    "  ctx.strokeStyle = strokeCss; " +
    "  ctx.lineWidth = lineWidth; " +
    "  ctx.lineCap = lineCap; " +
    "  ctx.lineJoin = lineJoin; " +
    "  ctx.miterLimit = miterLimit; " +
    "  if (typeof ctx.setLineDash === 'function') ctx.setLineDash(lineDashCsv ? lineDashCsv.split(',').map(Number) : []); " +
    "  ctx.lineDashOffset = lineDashOffset; " +
    "  ctx.strokeRect(x, y, w, h); " +
    "  ctx.restore(); " +
    "} catch (_e) {} }")
private external fun wasmStrokeRect(
    peer: JsAny,
    x: Float,
    y: Float,
    w: Float,
    h: Float,
    strokeCss: String,
    lineWidth: Float,
    lineCap: String,
    lineJoin: String,
    miterLimit: Float,
    lineDashCsv: String,
    lineDashOffset: Float,
    alpha: Float,
    compOp: String,
    a: Float,
    b: Float,
    c: Float,
    d: Float,
    e: Float,
    f: Float
)

@JsFun("(peer, text, x, y, hasMaxWidth, maxWidth, fontCss, fillCss, alignCss, baselineCss, alpha, compOp, a, b, c, d, e, f) => { " +
    "try { " +
    "  if (typeof peer.getContext !== 'function') return; " +
    "  const ctx = peer.getContext('2d'); if (!ctx) return; " +
    "  ctx.save(); " +
    "  ctx.setTransform(a, b, c, d, e, f); " +
    "  ctx.globalAlpha = alpha; " +
    "  ctx.globalCompositeOperation = compOp; " +
    "  ctx.font = fontCss; " +
    "  ctx.fillStyle = fillCss; " +
    "  ctx.textAlign = alignCss; " +
    "  ctx.textBaseline = baselineCss; " +
    "  if (hasMaxWidth) ctx.fillText(text, x, y, maxWidth); else ctx.fillText(text, x, y); " +
    "  ctx.restore(); " +
    "} catch (_e) {} }")
private external fun wasmFillText(
    peer: JsAny,
    text: String,
    x: Float,
    y: Float,
    hasMaxWidth: Boolean,
    maxWidth: Float,
    fontCss: String,
    fillCss: String,
    alignCss: String,
    baselineCss: String,
    alpha: Float,
    compOp: String,
    a: Float,
    b: Float,
    c: Float,
    d: Float,
    e: Float,
    f: Float
)

@JsFun("(peer, text, x, y, hasMaxWidth, maxWidth, fontCss, strokeCss, lineWidth, lineCap, lineJoin, miterLimit, lineDashCsv, lineDashOffset, alignCss, baselineCss, alpha, compOp, a, b, c, d, e, f) => { " +
    "try { " +
    "  if (typeof peer.getContext !== 'function') return; " +
    "  const ctx = peer.getContext('2d'); if (!ctx) return; " +
    "  ctx.save(); " +
    "  ctx.setTransform(a, b, c, d, e, f); " +
    "  ctx.globalAlpha = alpha; " +
    "  ctx.globalCompositeOperation = compOp; " +
    "  ctx.font = fontCss; " +
    "  ctx.strokeStyle = strokeCss; " +
    "  ctx.lineWidth = lineWidth; " +
    "  ctx.lineCap = lineCap; " +
    "  ctx.lineJoin = lineJoin; " +
    "  ctx.miterLimit = miterLimit; " +
    "  if (typeof ctx.setLineDash === 'function') ctx.setLineDash(lineDashCsv ? lineDashCsv.split(',').map(Number) : []); " +
    "  ctx.lineDashOffset = lineDashOffset; " +
    "  ctx.textAlign = alignCss; " +
    "  ctx.textBaseline = baselineCss; " +
    "  if (hasMaxWidth) ctx.strokeText(text, x, y, maxWidth); else ctx.strokeText(text, x, y); " +
    "  ctx.restore(); " +
    "} catch (_e) {} }")
private external fun wasmStrokeText(
    peer: JsAny,
    text: String,
    x: Float,
    y: Float,
    hasMaxWidth: Boolean,
    maxWidth: Float,
    fontCss: String,
    strokeCss: String,
    lineWidth: Float,
    lineCap: String,
    lineJoin: String,
    miterLimit: Float,
    lineDashCsv: String,
    lineDashOffset: Float,
    alignCss: String,
    baselineCss: String,
    alpha: Float,
    compOp: String,
    a: Float,
    b: Float,
    c: Float,
    d: Float,
    e: Float,
    f: Float
)

@JsFun("(peer, text, fontCss, fallback) => { " +
    "try { " +
    "  if (typeof peer.getContext !== 'function') return fallback; " +
    "  const ctx = peer.getContext('2d'); if (!ctx) return fallback; " +
    "  ctx.font = fontCss; " +
    "  const m = ctx.measureText(text); " +
    "  const w = (m && typeof m.width === 'number') ? m.width : -1; " +
    "  return w > 0 ? w : fallback; " +
    "} catch (_e) { return fallback; } }")
private external fun wasmMeasureTextWidth(peer: JsAny, text: String, fontCss: String, fallback: Float): Float

@JsFun("(peer, sourcePeer, sx, sy, sw, sh, dx, dy, dw, dh, alpha, compOp, smoothing, a, b, c, d, e, f) => { " +
    "try { " +
    "  if (typeof peer.getContext !== 'function') return false; " +
    "  const ctx = peer.getContext('2d'); if (!ctx) return false; " +
    "  ctx.save(); " +
    "  ctx.setTransform(a, b, c, d, e, f); " +
    "  ctx.globalAlpha = alpha; " +
    "  ctx.globalCompositeOperation = compOp; " +
    "  ctx.imageSmoothingEnabled = !!smoothing; " +
    "  ctx.drawImage(sourcePeer, sx, sy, sw, sh, dx, dy, dw, dh); " +
    "  ctx.restore(); " +
    "  return true; " +
    "} catch (_e) { return false; } }")
private external fun wasmDrawSurfacePeer(
    peer: JsAny,
    sourcePeer: JsAny,
    sx: Float,
    sy: Float,
    sw: Float,
    sh: Float,
    dx: Float,
    dy: Float,
    dw: Float,
    dh: Float,
    alpha: Float,
    compOp: String,
    smoothing: Boolean,
    a: Float,
    b: Float,
    c: Float,
    d: Float,
    e: Float,
    f: Float
): Boolean

@JsFun("(peer, w, h) => { " +
    "try { " +
    "  if (typeof peer.getContext !== 'function') return null; " +
    "  const ctx = peer.getContext('2d'); if (!ctx) return null; " +
    "  return ctx.createImageData(w, h); " +
    "} catch (_e) { return null; } }")
private external fun wasmCreateImageData(peer: JsAny, w: Int, h: Int): JsAny?

@JsFun("(imgData) => imgData.data")
private external fun wasmGetImageDataArray(imgData: JsAny): JsAny

@JsFun("(u8, byteOffset, packedRgba) => { " +
    "u8[byteOffset] = packedRgba & 0xFF; " +
    "u8[byteOffset + 1] = (packedRgba >>> 8) & 0xFF; " +
    "u8[byteOffset + 2] = (packedRgba >>> 16) & 0xFF; " +
    "u8[byteOffset + 3] = (packedRgba >>> 24) & 0xFF; " +
    "}")
private external fun wasmWriteRgbaPixel(u8: JsAny, byteOffset: Int, packedRgba: Int)

@JsFun("(u8, byteOffset) => { " +
    "return ((u8[byteOffset] & 0xFF) | ((u8[byteOffset + 1] & 0xFF) << 8) | ((u8[byteOffset + 2] & 0xFF) << 16) | ((u8[byteOffset + 3] & 0xFF) << 24)) | 0; " +
    "}")
private external fun wasmReadRgbaPixel(u8: JsAny, byteOffset: Int): Int

@JsFun("(peer, imgData, dirtyX, dirtyY, dirtyW, dirtyH) => { " +
    "try { " +
    "  const ctx = peer.getContext('2d'); if (!ctx) return; " +
    "  ctx.putImageData(imgData, 0, 0, dirtyX, dirtyY, dirtyW, dirtyH); " +
    "} catch (_e) {} }")
private external fun wasmPutImageData(
    peer: JsAny,
    imgData: JsAny,
    dirtyX: Int,
    dirtyY: Int,
    dirtyW: Int,
    dirtyH: Int
)

@JsFun("(peer, x, y, w, h) => { " +
    "try { " +
    "  if (typeof peer.getContext !== 'function') return null; " +
    "  const ctx = peer.getContext('2d'); if (!ctx) return null; " +
    "  return ctx.getImageData(x, y, w, h); " +
    "} catch (_e) { return null; } }")
private external fun wasmGetImageData(peer: JsAny, x: Int, y: Int, w: Int, h: Int): JsAny?

@JsFun("(w, h) => { " +
    "try { " +
    "  const c = document.createElement('canvas'); c.width = w; c.height = h; return c; " +
    "} catch (_e) { return null; } }")
private external fun wasmCreateOffscreenCanvas(w: Int, h: Int): JsAny?

@JsFun("(peer, mimeType) => { " +
    "try { " +
    "  if (typeof peer.toDataURL === 'function') { " +
    "    const s = peer.toDataURL(mimeType); " +
    "    return typeof s === 'string' ? s : ''; " +
    "  } " +
    "} catch (_e) {} " +
    "return ''; }")
private external fun wasmToDataUrl(peer: JsAny, mimeType: String): String

@JsFun("(u8) => { " +
    "try { " +
    "  if (u8 && typeof u8.toBase64 === 'function') { " +
    "    const s = u8.toBase64(); " +
    "    if (typeof s === 'string') return s; " +
    "  } " +
    "  if (u8 && u8.buffer && typeof Uint8Array.prototype.toBase64 === 'function') { " +
    "    const v = new Uint8Array(u8.buffer, u8.byteOffset | 0, u8.byteLength | 0); " +
    "    const s = v.toBase64(); " +
    "    if (typeof s === 'string') return s; " +
    "  } " +
    "} catch (_e) {} " +
    "return ''; }")
private external fun wasmTryReadUint8Base64(u8: JsAny): String

@JsFun("(u8, b64) => { " +
    "try { " +
    "  if (u8 && typeof u8.setFromBase64 === 'function') { " +
    "    u8.setFromBase64(b64); " +
    "    return true; " +
    "  } " +
    "  if (u8 && u8.buffer && typeof Uint8Array.prototype.setFromBase64 === 'function') { " +
    "    const v = new Uint8Array(u8.buffer, u8.byteOffset | 0, u8.byteLength | 0); " +
    "    v.setFromBase64(b64); " +
    "    return true; " +
    "  } " +
    "} catch (_e) {} " +
    "return false; }")
private external fun wasmTryWriteUint8Base64(u8: JsAny, b64: String): Boolean

@JsFun("(peer, pathCmds, fillCss, fillRule, alpha, compOp, a, b, c, d, e, f) => { " +
    "try { " +
    "  if (!pathCmds || typeof peer.getContext !== 'function') return; " +
    "  const ctx = peer.getContext('2d'); if (!ctx) return; " +
    "  const t = pathCmds.trim(); if (!t) return; " +
    "  const tok = t.split(' '); " +
    "  ctx.save(); " +
    "  ctx.setTransform(a, b, c, d, e, f); " +
    "  ctx.globalAlpha = alpha; " +
    "  ctx.globalCompositeOperation = compOp; " +
    "  ctx.fillStyle = fillCss; " +
    "  ctx.beginPath(); " +
    "  let i = 0; " +
    "  while (i < tok.length) { " +
    "    const op = tok[i]; " +
    "    if (op === 'M' && i + 2 < tok.length) { ctx.moveTo(+tok[i+1], +tok[i+2]); i += 3; } " +
    "    else if (op === 'L' && i + 2 < tok.length) { ctx.lineTo(+tok[i+1], +tok[i+2]); i += 3; } " +
    "    else if (op === 'Q' && i + 4 < tok.length) { ctx.quadraticCurveTo(+tok[i+1], +tok[i+2], +tok[i+3], +tok[i+4]); i += 5; } " +
    "    else if (op === 'C' && i + 6 < tok.length) { ctx.bezierCurveTo(+tok[i+1], +tok[i+2], +tok[i+3], +tok[i+4], +tok[i+5], +tok[i+6]); i += 7; } " +
    "    else if (op === 'Z') { ctx.closePath(); i++; } " +
    "    else { i++; } " +
    "  } " +
    "  ctx.fill(fillRule); " +
    "  ctx.restore(); " +
    "} catch (_e) {} }")
private external fun wasmFillPath(
    peer: JsAny,
    pathCmds: String,
    fillCss: String,
    fillRule: String,
    alpha: Float,
    compOp: String,
    a: Float,
    b: Float,
    c: Float,
    d: Float,
    e: Float,
    f: Float
)

@JsFun("(peer, pathCmds, strokeCss, lineWidth, lineCap, lineJoin, miterLimit, lineDashCsv, lineDashOffset, alpha, compOp, a, b, c, d, e, f) => { " +
    "try { " +
    "  if (!pathCmds || typeof peer.getContext !== 'function') return; " +
    "  const ctx = peer.getContext('2d'); if (!ctx) return; " +
    "  const t = pathCmds.trim(); if (!t) return; " +
    "  const tok = t.split(' '); " +
    "  ctx.save(); " +
    "  ctx.setTransform(a, b, c, d, e, f); " +
    "  ctx.globalAlpha = alpha; " +
    "  ctx.globalCompositeOperation = compOp; " +
    "  ctx.strokeStyle = strokeCss; " +
    "  ctx.lineWidth = lineWidth; " +
    "  ctx.lineCap = lineCap; " +
    "  ctx.lineJoin = lineJoin; " +
    "  ctx.miterLimit = miterLimit; " +
    "  if (typeof ctx.setLineDash === 'function') ctx.setLineDash(lineDashCsv ? lineDashCsv.split(',').map(Number) : []); " +
    "  ctx.lineDashOffset = lineDashOffset; " +
    "  ctx.beginPath(); " +
    "  let i = 0; " +
    "  while (i < tok.length) { " +
    "    const op = tok[i]; " +
    "    if (op === 'M' && i + 2 < tok.length) { ctx.moveTo(+tok[i+1], +tok[i+2]); i += 3; } " +
    "    else if (op === 'L' && i + 2 < tok.length) { ctx.lineTo(+tok[i+1], +tok[i+2]); i += 3; } " +
    "    else if (op === 'Q' && i + 4 < tok.length) { ctx.quadraticCurveTo(+tok[i+1], +tok[i+2], +tok[i+3], +tok[i+4]); i += 5; } " +
    "    else if (op === 'C' && i + 6 < tok.length) { ctx.bezierCurveTo(+tok[i+1], +tok[i+2], +tok[i+3], +tok[i+4], +tok[i+5], +tok[i+6]); i += 7; } " +
    "    else if (op === 'Z') { ctx.closePath(); i++; } " +
    "    else { i++; } " +
    "  } " +
    "  ctx.stroke(); " +
    "  ctx.restore(); " +
    "} catch (_e) {} }")
private external fun wasmStrokePath(
    peer: JsAny,
    pathCmds: String,
    strokeCss: String,
    lineWidth: Float,
    lineCap: String,
    lineJoin: String,
    miterLimit: Float,
    lineDashCsv: String,
    lineDashOffset: Float,
    alpha: Float,
    compOp: String,
    a: Float,
    b: Float,
    c: Float,
    d: Float,
    e: Float,
    f: Float
)

/**
 * Kotlin/WasmJS implementation of [WebImageBuffer2DBridge] operating on the browser's HTML5 `<canvas>`
 * 2D context (`CanvasRenderingContext2D`) when running in a browser DOM environment, with headless
 * attribute synchronization when `document` is absent.
 */
actual object WebImageBuffer2DBridge {

    actual val isBrowserCanvasSupported: Boolean
        get() = WebBrowserDomBridge.isBrowserEnvironment

    private fun recordCanvasAttr(surfaceElement: WebDomElement, name: String, value: String) {
        if (isBrowserCanvasSupported) {
            surfaceElement.attributes[name] = value
        } else {
            surfaceElement.setAttribute(name, value)
        }
    }

    private fun resolveCanvasPeer(surfaceElement: WebDomElement): JsAny? {
        if (!isBrowserCanvasSupported) return null
        var peer = surfaceElement.nativeBrowserPeer as? JsAny
        if (peer == null) {
            WebBrowserDomBridge.createPeer(surfaceElement)
            peer = surfaceElement.nativeBrowserPeer as? JsAny
        }
        return peer
    }

    private fun copyBytesToImageData(rgbaBytes: ByteArray, imgData: JsAny, totalBytes: Int) {
        val u8 = wasmGetImageDataArray(imgData)
        val limit = minOf(rgbaBytes.size, totalBytes)
        if (limit > 0 && wasmTryWriteUint8Base64(u8, encodeBase64Bytes(rgbaBytes, limit))) {
            return
        }
        var i = 0
        while (i + 3 < limit) {
            val packed = (rgbaBytes[i].toInt() and 0xFF) or
                ((rgbaBytes[i + 1].toInt() and 0xFF) shl 8) or
                ((rgbaBytes[i + 2].toInt() and 0xFF) shl 16) or
                ((rgbaBytes[i + 3].toInt() and 0xFF) shl 24)
            wasmWriteRgbaPixel(u8, i, packed)
            i += 4
        }
    }

    actual fun ensureSurface2D(
        surfaceElement: WebDomElement,
        width: Int,
        height: Int,
        antialias: Boolean
    ) {
        val safeW = width.coerceAtLeast(1)
        val safeH = height.coerceAtLeast(1)
        surfaceElement.clientWidth = safeW
        surfaceElement.clientHeight = safeH
        surfaceElement.setAttribute("width", safeW.toString())
        surfaceElement.setAttribute("height", safeH.toString())
        surfaceElement.setAttribute("data-context-2d", "true")
        surfaceElement.setAttribute("data-antialias", antialias.toString())

        val peer = resolveCanvasPeer(surfaceElement) ?: return
        wasmEnsureCanvasSize(peer, safeW, safeH)
    }

    actual fun resizeSurface2D(surfaceElement: WebDomElement, width: Int, height: Int) {
        val safeW = width.coerceAtLeast(1)
        val safeH = height.coerceAtLeast(1)
        val peer = resolveCanvasPeer(surfaceElement)
        val snapshot = if (peer != null) wasmSnapshotCanvasBeforeResize(peer, safeW, safeH) else null

        surfaceElement.clientWidth = safeW
        surfaceElement.clientHeight = safeH
        surfaceElement.setAttribute("width", safeW.toString())
        surfaceElement.setAttribute("height", safeH.toString())

        if (peer != null) {
            wasmFinishResizeSurface2D(peer, safeW, safeH, snapshot)
        }
    }

    actual fun clearRect(
        surfaceElement: WebDomElement,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        transform: FloatArray
    ) {
        recordCanvasAttr(surfaceElement, "data-last-op", "clearRect")
        val peer = resolveCanvasPeer(surfaceElement) ?: return
        wasmClearRect(
            peer = peer,
            x = x,
            y = y,
            w = width,
            h = height,
            a = if (transform.size > 0) transform[0] else 1f,
            b = if (transform.size > 1) transform[1] else 0f,
            c = if (transform.size > 2) transform[2] else 0f,
            d = if (transform.size > 3) transform[3] else 1f,
            e = if (transform.size > 4) transform[4] else 0f,
            f = if (transform.size > 5) transform[5] else 0f
        )
    }

    actual fun fillRect(
        surfaceElement: WebDomElement,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        fillCss: String,
        globalAlpha: Float,
        compositeOp: String,
        transform: FloatArray
    ) {
        recordCanvasAttr(surfaceElement, "data-last-op", "fillRect")
        recordCanvasAttr(surfaceElement, "data-fill-style", fillCss)
        val peer = resolveCanvasPeer(surfaceElement) ?: return
        wasmFillRect(
            peer = peer,
            x = x,
            y = y,
            w = width,
            h = height,
            fillCss = fillCss,
            alpha = globalAlpha,
            compOp = compositeOp,
            a = if (transform.size > 0) transform[0] else 1f,
            b = if (transform.size > 1) transform[1] else 0f,
            c = if (transform.size > 2) transform[2] else 0f,
            d = if (transform.size > 3) transform[3] else 1f,
            e = if (transform.size > 4) transform[4] else 0f,
            f = if (transform.size > 5) transform[5] else 0f
        )
    }

    actual fun strokeRect(
        surfaceElement: WebDomElement,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        strokeCss: String,
        lineWidth: Float,
        lineCap: String,
        lineJoin: String,
        miterLimit: Float,
        globalAlpha: Float,
        compositeOp: String,
        transform: FloatArray,
        lineDash: FloatArray,
        lineDashOffset: Float
    ) {
        val dashCsv = lineDash.joinToString(",")
        recordCanvasAttr(surfaceElement, "data-last-op", "strokeRect")
        recordCanvasAttr(surfaceElement, "data-stroke-style", strokeCss)
        recordCanvasAttr(surfaceElement, "data-line-width", lineWidth.toString())
        recordCanvasAttr(surfaceElement, "data-line-dash", dashCsv)
        recordCanvasAttr(surfaceElement, "data-line-dash-offset", lineDashOffset.toString())
        val peer = resolveCanvasPeer(surfaceElement) ?: return
        wasmStrokeRect(
            peer = peer,
            x = x,
            y = y,
            w = width,
            h = height,
            strokeCss = strokeCss,
            lineWidth = lineWidth,
            lineCap = lineCap,
            lineJoin = lineJoin,
            miterLimit = miterLimit,
            lineDashCsv = dashCsv,
            lineDashOffset = lineDashOffset,
            alpha = globalAlpha,
            compOp = compositeOp,
            a = if (transform.size > 0) transform[0] else 1f,
            b = if (transform.size > 1) transform[1] else 0f,
            c = if (transform.size > 2) transform[2] else 0f,
            d = if (transform.size > 3) transform[3] else 1f,
            e = if (transform.size > 4) transform[4] else 0f,
            f = if (transform.size > 5) transform[5] else 0f
        )
    }

    actual fun fillPath(
        surfaceElement: WebDomElement,
        pathCommands: String,
        fillCss: String,
        fillRule: String,
        globalAlpha: Float,
        compositeOp: String,
        transform: FloatArray
    ) {
        recordCanvasAttr(surfaceElement, "data-last-op", "fillPath")
        recordCanvasAttr(surfaceElement, "data-fill-style", fillCss)
        val peer = resolveCanvasPeer(surfaceElement) ?: return
        if (pathCommands.isBlank()) return
        wasmFillPath(
            peer = peer,
            pathCmds = pathCommands,
            fillCss = fillCss,
            fillRule = fillRule,
            alpha = globalAlpha,
            compOp = compositeOp,
            a = if (transform.size > 0) transform[0] else 1f,
            b = if (transform.size > 1) transform[1] else 0f,
            c = if (transform.size > 2) transform[2] else 0f,
            d = if (transform.size > 3) transform[3] else 1f,
            e = if (transform.size > 4) transform[4] else 0f,
            f = if (transform.size > 5) transform[5] else 0f
        )
    }

    actual fun strokePath(
        surfaceElement: WebDomElement,
        pathCommands: String,
        strokeCss: String,
        lineWidth: Float,
        lineCap: String,
        lineJoin: String,
        miterLimit: Float,
        globalAlpha: Float,
        compositeOp: String,
        transform: FloatArray,
        lineDash: FloatArray,
        lineDashOffset: Float
    ) {
        val dashCsv = lineDash.joinToString(",")
        recordCanvasAttr(surfaceElement, "data-last-op", "strokePath")
        recordCanvasAttr(surfaceElement, "data-stroke-style", strokeCss)
        recordCanvasAttr(surfaceElement, "data-line-width", lineWidth.toString())
        recordCanvasAttr(surfaceElement, "data-line-dash", dashCsv)
        recordCanvasAttr(surfaceElement, "data-line-dash-offset", lineDashOffset.toString())
        val peer = resolveCanvasPeer(surfaceElement) ?: return
        if (pathCommands.isBlank()) return
        wasmStrokePath(
            peer = peer,
            pathCmds = pathCommands,
            strokeCss = strokeCss,
            lineWidth = lineWidth,
            lineCap = lineCap,
            lineJoin = lineJoin,
            miterLimit = miterLimit,
            lineDashCsv = dashCsv,
            lineDashOffset = lineDashOffset,
            alpha = globalAlpha,
            compOp = compositeOp,
            a = if (transform.size > 0) transform[0] else 1f,
            b = if (transform.size > 1) transform[1] else 0f,
            c = if (transform.size > 2) transform[2] else 0f,
            d = if (transform.size > 3) transform[3] else 1f,
            e = if (transform.size > 4) transform[4] else 0f,
            f = if (transform.size > 5) transform[5] else 0f
        )
    }

    actual fun fillText(
        surfaceElement: WebDomElement,
        text: String,
        x: Float,
        y: Float,
        maxWidth: Float?,
        fontCss: String,
        fillCss: String,
        textAlignCss: String,
        textBaselineCss: String,
        globalAlpha: Float,
        compositeOp: String,
        transform: FloatArray
    ) {
        recordCanvasAttr(surfaceElement, "data-last-op", "fillText")
        recordCanvasAttr(surfaceElement, "data-last-text", text)
        recordCanvasAttr(surfaceElement, "data-font", fontCss)
        recordCanvasAttr(surfaceElement, "data-fill-style", fillCss)
        val peer = resolveCanvasPeer(surfaceElement) ?: return
        wasmFillText(
            peer = peer,
            text = text,
            x = x,
            y = y,
            hasMaxWidth = maxWidth != null,
            maxWidth = maxWidth ?: 0f,
            fontCss = fontCss,
            fillCss = fillCss,
            alignCss = textAlignCss,
            baselineCss = textBaselineCss,
            alpha = globalAlpha,
            compOp = compositeOp,
            a = if (transform.size > 0) transform[0] else 1f,
            b = if (transform.size > 1) transform[1] else 0f,
            c = if (transform.size > 2) transform[2] else 0f,
            d = if (transform.size > 3) transform[3] else 1f,
            e = if (transform.size > 4) transform[4] else 0f,
            f = if (transform.size > 5) transform[5] else 0f
        )
    }

    actual fun strokeText(
        surfaceElement: WebDomElement,
        text: String,
        x: Float,
        y: Float,
        maxWidth: Float?,
        fontCss: String,
        strokeCss: String,
        lineWidth: Float,
        lineCap: String,
        lineJoin: String,
        miterLimit: Float,
        textAlignCss: String,
        textBaselineCss: String,
        globalAlpha: Float,
        compositeOp: String,
        transform: FloatArray,
        lineDash: FloatArray,
        lineDashOffset: Float
    ) {
        val dashCsv = lineDash.joinToString(",")
        recordCanvasAttr(surfaceElement, "data-last-op", "strokeText")
        recordCanvasAttr(surfaceElement, "data-last-text", text)
        recordCanvasAttr(surfaceElement, "data-font", fontCss)
        recordCanvasAttr(surfaceElement, "data-stroke-style", strokeCss)
        recordCanvasAttr(surfaceElement, "data-line-dash", dashCsv)
        recordCanvasAttr(surfaceElement, "data-line-dash-offset", lineDashOffset.toString())
        val peer = resolveCanvasPeer(surfaceElement) ?: return
        wasmStrokeText(
            peer = peer,
            text = text,
            x = x,
            y = y,
            hasMaxWidth = maxWidth != null,
            maxWidth = maxWidth ?: 0f,
            fontCss = fontCss,
            strokeCss = strokeCss,
            lineWidth = lineWidth,
            lineCap = lineCap,
            lineJoin = lineJoin,
            miterLimit = miterLimit,
            lineDashCsv = dashCsv,
            lineDashOffset = lineDashOffset,
            alignCss = textAlignCss,
            baselineCss = textBaselineCss,
            alpha = globalAlpha,
            compOp = compositeOp,
            a = if (transform.size > 0) transform[0] else 1f,
            b = if (transform.size > 1) transform[1] else 0f,
            c = if (transform.size > 2) transform[2] else 0f,
            d = if (transform.size > 3) transform[3] else 1f,
            e = if (transform.size > 4) transform[4] else 0f,
            f = if (transform.size > 5) transform[5] else 0f
        )
    }

    actual fun measureTextWidth(
        surfaceElement: WebDomElement,
        text: String,
        fontCss: String,
        fallbackEstimate: Float
    ): Float {
        recordCanvasAttr(surfaceElement, "data-last-measure-text", text)
        recordCanvasAttr(surfaceElement, "data-font", fontCss)
        val peer = resolveCanvasPeer(surfaceElement) ?: return fallbackEstimate
        return wasmMeasureTextWidth(peer, text, fontCss, fallbackEstimate)
    }

    actual fun drawSurfacePeer(
        surfaceElement: WebDomElement,
        sourcePeer: Any,
        sx: Float,
        sy: Float,
        sw: Float,
        sh: Float,
        dx: Float,
        dy: Float,
        dw: Float,
        dh: Float,
        globalAlpha: Float,
        compositeOp: String,
        imageSmoothingEnabled: Boolean,
        transform: FloatArray
    ): Boolean {
        recordCanvasAttr(surfaceElement, "data-last-op", "drawImage")
        val peer = resolveCanvasPeer(surfaceElement) ?: return false
        val rawPeer = (if (sourcePeer is WebDomElement) sourcePeer.nativeBrowserPeer else sourcePeer) as? JsAny
            ?: return false
        return wasmDrawSurfacePeer(
            peer = peer,
            sourcePeer = rawPeer,
            sx = sx,
            sy = sy,
            sw = sw,
            sh = sh,
            dx = dx,
            dy = dy,
            dw = dw,
            dh = dh,
            alpha = globalAlpha,
            compOp = compositeOp,
            smoothing = imageSmoothingEnabled,
            a = if (transform.size > 0) transform[0] else 1f,
            b = if (transform.size > 1) transform[1] else 0f,
            c = if (transform.size > 2) transform[2] else 0f,
            d = if (transform.size > 3) transform[3] else 1f,
            e = if (transform.size > 4) transform[4] else 0f,
            f = if (transform.size > 5) transform[5] else 0f
        )
    }

    actual fun drawRgbaBytes(
        surfaceElement: WebDomElement,
        rgbaBytes: ByteArray,
        srcWidth: Int,
        srcHeight: Int,
        sx: Float,
        sy: Float,
        sw: Float,
        sh: Float,
        dx: Float,
        dy: Float,
        dw: Float,
        dh: Float,
        globalAlpha: Float,
        compositeOp: String,
        imageSmoothingEnabled: Boolean,
        transform: FloatArray
    ): Boolean {
        recordCanvasAttr(surfaceElement, "data-last-op", "drawImage")
        val peer = resolveCanvasPeer(surfaceElement) ?: return false
        val safeW = srcWidth.coerceAtLeast(1)
        val safeH = srcHeight.coerceAtLeast(1)
        val tmpCanvas = wasmCreateOffscreenCanvas(safeW, safeH) ?: return false
        val imgData = wasmCreateImageData(tmpCanvas, safeW, safeH) ?: return false
        copyBytesToImageData(rgbaBytes, imgData, safeW * safeH * 4)
        wasmPutImageData(tmpCanvas, imgData, 0, 0, safeW, safeH)
        return wasmDrawSurfacePeer(
            peer = peer,
            sourcePeer = tmpCanvas,
            sx = sx,
            sy = sy,
            sw = sw,
            sh = sh,
            dx = dx,
            dy = dy,
            dw = dw,
            dh = dh,
            alpha = globalAlpha,
            compOp = compositeOp,
            smoothing = imageSmoothingEnabled,
            a = if (transform.size > 0) transform[0] else 1f,
            b = if (transform.size > 1) transform[1] else 0f,
            c = if (transform.size > 2) transform[2] else 0f,
            d = if (transform.size > 3) transform[3] else 1f,
            e = if (transform.size > 4) transform[4] else 0f,
            f = if (transform.size > 5) transform[5] else 0f
        )
    }

    actual fun putImageDataRgba(
        surfaceElement: WebDomElement,
        rgbaBytes: ByteArray,
        width: Int,
        height: Int,
        dirtyX: Int,
        dirtyY: Int,
        dirtyWidth: Int,
        dirtyHeight: Int
    ) {
        recordCanvasAttr(surfaceElement, "data-pixel-sync", "putImageData")
        recordCanvasAttr(surfaceElement, "data-byte-length", rgbaBytes.size.toString())
        recordCanvasAttr(surfaceElement, "data-last-op", "putImageData")
        val peer = resolveCanvasPeer(surfaceElement) ?: return
        val safeW = width.coerceAtLeast(1)
        val safeH = height.coerceAtLeast(1)
        val imgData = wasmCreateImageData(peer, safeW, safeH) ?: return
        copyBytesToImageData(rgbaBytes, imgData, safeW * safeH * 4)
        wasmPutImageData(peer, imgData, dirtyX, dirtyY, dirtyWidth, dirtyHeight)
    }

    actual fun getImageDataRgba(
        surfaceElement: WebDomElement,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        fallbackBytes: ByteArray
    ): ByteArray {
        recordCanvasAttr(surfaceElement, "data-pixel-sync", "getImageData")
        val peer = resolveCanvasPeer(surfaceElement) ?: return fallbackBytes
        val safeW = width.coerceAtLeast(1)
        val safeH = height.coerceAtLeast(1)
        val imgData = wasmGetImageData(peer, x, y, safeW, safeH) ?: return fallbackBytes
        val u8 = wasmGetImageDataArray(imgData)
        val totalBytes = safeW * safeH * 4
        val out = ByteArray(totalBytes)
        val b64 = wasmTryReadUint8Base64(u8)
        if (b64.isNotEmpty() && decodeBase64IntoBytes(b64, out) == totalBytes) {
            return out
        }
        var i = 0
        while (i + 3 < totalBytes) {
            val packed = wasmReadRgbaPixel(u8, i)
            out[i] = (packed and 0xFF).toByte()
            out[i + 1] = ((packed ushr 8) and 0xFF).toByte()
            out[i + 2] = ((packed ushr 16) and 0xFF).toByte()
            out[i + 3] = ((packed ushr 24) and 0xFF).toByte()
            i += 4
        }
        return out
    }

    actual fun toDataUrl(surfaceElement: WebDomElement, mimeType: String): String? {
        surfaceElement.setAttribute("data-last-export-mime", mimeType)
        val peer = resolveCanvasPeer(surfaceElement) ?: return null
        val url = wasmToDataUrl(peer, mimeType)
        return if (url.startsWith("data:")) url else null
    }
}

private val WASM_B64_CHARS: CharArray =
    "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray()

private val WASM_B64_DECODE: IntArray = IntArray(128) { -1 }.apply {
    for (i in 0..25) {
        this['A'.code + i] = i
        this['a'.code + i] = i + 26
    }
    for (i in 0..9) {
        this['0'.code + i] = i + 52
    }
    this['+'.code] = 62
    this['/'.code] = 63
}

private const val WASM_B64_ENCODE_CHUNK_BYTES: Int = 3072
private const val WASM_B64_DECODE_CHUNK_CHARS: Int = 4096

private fun encodeBase64Chunk(
    bytes: ByteArray,
    startByte: Int,
    endByte: Int,
    outChars: CharArray,
    startChar: Int
): Int {
    val chars = WASM_B64_CHARS
    var i = startByte
    var outIdx = startChar
    while (i + 2 < endByte) {
        val b0 = bytes[i].toInt() and 0xFF
        val b1 = bytes[i + 1].toInt() and 0xFF
        val b2 = bytes[i + 2].toInt() and 0xFF
        outChars[outIdx++] = chars[(b0 ushr 2) and 0x3F]
        outChars[outIdx++] = chars[((b0 and 0x03) shl 4) or (b1 ushr 4)]
        outChars[outIdx++] = chars[((b1 and 0x0F) shl 2) or (b2 ushr 6)]
        outChars[outIdx++] = chars[b2 and 0x3F]
        i += 3
    }
    if (i < endByte) {
        val b0 = bytes[i].toInt() and 0xFF
        val has1 = i + 1 < endByte
        val b1 = if (has1) (bytes[i + 1].toInt() and 0xFF) else 0
        outChars[outIdx++] = chars[(b0 ushr 2) and 0x3F]
        outChars[outIdx++] = chars[((b0 and 0x03) shl 4) or (b1 ushr 4)]
        outChars[outIdx++] = if (has1) chars[(b1 and 0x0F) shl 2] else '='
        outChars[outIdx++] = '='
    }
    return outIdx
}

private fun encodeBase64Bytes(bytes: ByteArray, len: Int): String {
    if (len <= 0) return ""
    val safeLen = minOf(len, bytes.size)
    val outChars = CharArray(((safeLen + 2) / 3) * 4)
    var bytePos = 0
    var charPos = 0
    while (bytePos < safeLen) {
        val chunkEnd = minOf(safeLen, bytePos + WASM_B64_ENCODE_CHUNK_BYTES)
        charPos = encodeBase64Chunk(bytes, bytePos, chunkEnd, outChars, charPos)
        bytePos = chunkEnd
    }
    return outChars.concatToString(0, charPos)
}

private fun decodeBase64Chunk(
    b64: String,
    startChar: Int,
    endChar: Int,
    out: ByteArray,
    startByte: Int
): Int {
    val lut = WASM_B64_DECODE
    var i = startChar
    var outIdx = startByte
    val outLen = out.size
    while (i + 3 < endChar && outIdx < outLen) {
        val c0 = b64[i].code
        val c1 = b64[i + 1].code
        val c2 = b64[i + 2].code
        val c3 = b64[i + 3].code
        if (c0 >= 128 || c1 >= 128) return -1
        val v0 = lut[c0]
        val v1 = lut[c1]
        if (v0 < 0 || v1 < 0) return -1
        out[outIdx++] = ((v0 shl 2) or (v1 ushr 4)).toByte()
        if (c2 == '='.code) {
            break
        }
        if (c2 >= 128) return -1
        val v2 = lut[c2]
        if (v2 < 0) return -1
        if (outIdx < outLen) {
            out[outIdx++] = (((v1 and 0x0F) shl 4) or (v2 ushr 2)).toByte()
        }
        if (c3 == '='.code) {
            break
        }
        if (c3 >= 128) return -1
        val v3 = lut[c3]
        if (v3 < 0) return -1
        if (outIdx < outLen) {
            out[outIdx++] = (((v2 and 0x03) shl 6) or v3).toByte()
        }
        i += 4
    }
    return outIdx
}

private fun decodeBase64IntoBytes(b64: String, out: ByteArray): Int {
    if (b64.isEmpty() || out.isEmpty()) return 0
    val totalLen = b64.length
    var charPos = 0
    var bytePos = 0
    val alignedEnd = totalLen - (totalLen and 3)
    while (charPos < alignedEnd && bytePos < out.size) {
        val chunkEnd = minOf(alignedEnd, charPos + WASM_B64_DECODE_CHUNK_CHARS)
        val nextPos = decodeBase64Chunk(b64, charPos, chunkEnd, out, bytePos)
        if (nextPos < 0) {
            bytePos = -1
            break
        }
        bytePos = nextPos
        charPos = chunkEnd
    }
    if (bytePos >= 0 && charPos >= alignedEnd) {
        if (charPos < totalLen && bytePos < out.size) {
            return decodeBase64ScalarTail(b64, charPos, out, bytePos)
        }
        return bytePos
    }
    return decodeBase64ScalarTail(b64, 0, out, 0)
}

private fun decodeBase64ScalarTail(b64: String, startChar: Int, out: ByteArray, startByte: Int): Int {
    val lut = WASM_B64_DECODE
    var acc = 0
    var bits = 0
    var written = startByte
    var i = startChar
    val n = b64.length
    while (i < n) {
        val code = b64[i].code
        i++
        if (code == '='.code) break
        if (code == ' '.code || code == '\n'.code || code == '\r'.code || code == '\t'.code) continue
        if (code >= 128) break
        val v = lut[code]
        if (v < 0) break
        acc = (acc shl 6) or v
        bits += 6
        if (bits >= 8) {
            bits -= 8
            if (written < out.size) {
                out[written++] = ((acc ushr bits) and 0xFF).toByte()
            } else {
                break
            }
        }
    }
    return written
}
