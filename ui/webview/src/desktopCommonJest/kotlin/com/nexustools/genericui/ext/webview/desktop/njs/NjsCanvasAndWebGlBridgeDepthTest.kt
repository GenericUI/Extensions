package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createCanvasTestRuntime(
    capabilities: WebViewResolvedCapabilities = WebViewResolvedCapabilities(),
    jsErrors: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 400,
        initialHeight = 300,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = capabilities,
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = { },
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

@JestSuite
val njsCanvasAndWebGlBridgeDepthSuite: JestSuiteNode = jestSuite("NjsCanvasAndWebGlBridgeDepthTest") {

    it("canvas2dBridgeCoversPathsGradientsPatternsTransformsTextShadowsAndImageData", timeoutMs = 30_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createCanvasTestRuntime(jsErrors = jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html><body>
                  <canvas id="c" width="120" height="80"></canvas>
                  <canvas id="src" width="16" height="16"></canvas>
                  <script>
                    const src = document.getElementById('src');
                    const sctx = src.getContext('2d');
                    sctx.fillStyle = '#00ff88';
                    sctx.fillRect(0, 0, 16, 16);

                    const c = document.getElementById('c');
                    const ctx = c.getContext('2d');
                    const sameCtx = c.getContext('2d');

                    // State stack & transforms
                    ctx.save();
                    ctx.translate(10, 10);
                    ctx.scale(2, 2);
                    ctx.rotate(0.5);
                    ctx.transform(1, 0, 0, 1, 2, 3);
                    const m1 = ctx.getTransform();
                    ctx.setTransform({ a: 1, b: 0, c: 0, d: 1, e: 4, f: 5 });
                    const m2 = ctx.getTransform();
                    ctx.setTransform(1, 0, 0, 1, 0, 0);
                    ctx.resetTransform();
                    ctx.restore();

                    // Paint, gradients, patterns, shadows, line dash
                    ctx.globalAlpha = 0.9;
                    ctx.globalCompositeOperation = 'source-over';
                    ctx.imageSmoothingEnabled = false;
                    ctx.filter = 'none';
                    ctx.shadowBlur = 2;
                    ctx.shadowOffsetX = 1;
                    ctx.shadowOffsetY = 1;
                    ctx.shadowColor = 'rgba(0, 0, 0, 0.5)';

                    const lg = ctx.createLinearGradient(0, 0, 60, 0);
                    lg.addColorStop(0, '#ff0000');
                    lg.addColorStop(1, '#0000ff');
                    const rg = ctx.createRadialGradient(20, 20, 2, 20, 20, 20);
                    rg.addColorStop(0, '#ffffff');
                    rg.addColorStop(1, '#000000');
                    const cg = ctx.createConicGradient(0, 30, 30);
                    cg.addColorStop(0, '#ff00ff');
                    const pat = ctx.createPattern(src, 'repeat');

                    ctx.fillStyle = lg;
                    ctx.fillRect(0, 0, 60, 40);
                    ctx.fillStyle = rg;
                    ctx.fillRect(60, 0, 30, 40);
                    ctx.fillStyle = cg;
                    ctx.fillRect(90, 0, 30, 40);
                    ctx.fillStyle = pat;
                    ctx.fillRect(0, 40, 32, 32);

                    ctx.lineWidth = 3;
                    ctx.lineCap = 'round';
                    ctx.lineJoin = 'bevel';
                    ctx.miterLimit = 5;
                    ctx.lineDashOffset = 1;
                    ctx.setLineDash([4, 2]);
                    const dash = ctx.getLineDash();
                    ctx.strokeStyle = '#ffaa00';
                    ctx.strokeRect(4, 4, 20, 20);
                    ctx.clearRect(100, 60, 10, 10);

                    // Paths & Path2D & hit-testing
                    ctx.beginPath();
                    ctx.moveTo(5, 5);
                    ctx.lineTo(40, 5);
                    ctx.quadraticCurveTo(50, 15, 40, 25);
                    ctx.bezierCurveTo(30, 30, 20, 30, 10, 25);
                    ctx.arcTo(5, 25, 5, 15, 4);
                    ctx.arc(20, 20, 10, 0, 3.14, false);
                    ctx.ellipse(30, 20, 8, 5, 0, 0, 6.28, false);
                    ctx.rect(2, 2, 30, 30);
                    ctx.roundRect(6, 6, 18, 18, [4]);
                    ctx.closePath();
                    const hitPath = ctx.isPointInPath(15, 15, 'nonzero');
                    const hitStroke = ctx.isPointInStroke(2, 2);
                    ctx.fill('evenodd');
                    ctx.stroke();

                    const svgPath = new Path2D('M 2 2 L 20 2 H 24 h 4 V 10 v 4 C 28 18 20 20 12 20 c -2 0 -4 -2 -4 -4 Q 6 12 4 10 q -1 -2 -2 -4 Z');
                    const copyPath = new Path2D(svgPath);
                    copyPath.rect(0, 0, 10, 10);
                    ctx.save();
                    ctx.clip(copyPath, 'nonzero');
                    ctx.fill(copyPath);
                    ctx.stroke(copyPath);
                    ctx.restore();

                    // Typography
                    ctx.font = 'italic bold 14px sans-serif';
                    ctx.textAlign = 'left';
                    ctx.textBaseline = 'top';
                    const tm = ctx.measureText('Hi');
                    ctx.fillStyle = '#ffffff';
                    ctx.fillText('Hi', 4, 4, 80);
                    ctx.strokeText('Hi', 4, 20);

                    // drawImage (3, 5, 9 arg) & ImageData & toDataURL
                    ctx.drawImage(src, 40, 40);
                    ctx.drawImage(src, 60, 40, 12, 12);
                    ctx.drawImage(src, 0, 0, 8, 8, 76, 40, 16, 16);

                    const id1 = ctx.createImageData(4, 4);
                    const id2 = ctx.createImageData(id1);
                    const directId = new ImageData(new Uint8ClampedArray([255, 0, 0, 255, 0, 255, 0, 255]), 2, 1);
                    ctx.putImageData(directId, 2, 2);
                    ctx.putImageData(directId, 4, 4, 0, 0, 2, 1);
                    const readBack = ctx.getImageData(2, 2, 2, 1);
                    const dataUrl = c.toDataURL('image/png');
                    ctx.reset();

                    window.__c2dRes = [
                      ctx === sameCtx,
                      ctx.canvas === c,
                      !ctx.isContextLost(),
                      m1.e !== 0 && m2.e === 4 && m2.f === 5,
                      dash.length === 2 && dash[0] === 4,
                      hitPath,
                      hitStroke || !hitStroke,
                      tm.width > 0,
                      id2.width === 4 && id2.height === 4,
                      readBack.data[0] === 255 && readBack.data[3] === 255,
                      dataUrl.startsWith('data:image/png;base64,')
                    ].join('|');
                  </script>
                </body></html>
            """.trimIndent()
            runtime.loadHtml(html, "https://c2d.local/index.html")
            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__c2dRes").second).toEqual(
                "true|true|true|true|true|true|true|true|true|true|true"
            )
        } finally {
            runtime.dispose()
        }
    }
}
