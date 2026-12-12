package com.nexustools.genericui.ext.canvas3d.webview

import com.nexustools.genericui.ext.canvas3d.alien.Canvas3DAlienImpl
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.KNode
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createCanvas3DTestRuntime(
    capabilities: WebViewResolvedCapabilities,
    jsErrors: MutableList<String> = ArrayList(),
    initialWidth: Int = 1024,
    initialHeight: Int = 768
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    Canvas3DWebViewExtension.register()
    return WebViewWorkerRuntime(
        initialWidth = initialWidth,
        initialHeight = initialHeight,
        enableJavaScript = true,
        allowFileAccess = true,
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

private fun loadWebViewSuiteHtml(suiteFileName: String): Pair<String, String> {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    val prefixes = listOf("", "../", "../../", "../../../", "../../../../", "../../../../../", "../../../../../../")
    val subDirs = listOf(
        "src/desktopCommonJest/resources/webview-suite",
        "extensions/graphics/canvas3d/webview/src/desktopCommonJest/resources/webview-suite",
        "build/processedResources/jvm/test/webview-suite"
    )
    for (prefix in prefixes) {
        for (subDir in subDirs) {
            val candidate = "$prefix$subDir/$suiteFileName"
            if (KNode.fs.existsSync(candidate)) {
                val html = KNode.fs.readFileSync(candidate).toByteArray().decodeToString()
                return html to "https://canvas3d-suite.local/$suiteFileName"
            }
        }
    }
    error("Could not locate webview-suite/$suiteFileName in desktopCommonTest resources")
}

private fun hasNonUniformRenderedPixels(buffer: ImageBuffer): Boolean {
    val rgba = buffer.toRgba8888().bytes
    if (rgba.size < 8) return false
    val r0 = rgba[0]
    val g0 = rgba[1]
    val b0 = rgba[2]
    var i = 4
    while (i + 3 < rgba.size) {
        if (rgba[i] != r0 || rgba[i + 1] != g0 || rgba[i + 2] != b0) {
            return true
        }
        i += 16
    }
    return false
}

private fun runHtmlSuiteAndVerify(suiteFileName: String) {
    val (html, baseUrl) = loadWebViewSuiteHtml(suiteFileName)
    val jsErrors = ArrayList<String>()
    val runtime = createCanvas3DTestRuntime(
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_WEBGL to true,
            WebViewCapabilities.FEATURE_CANVAS2D to true
        ),
        jsErrors = jsErrors
    )
    try {
        runtime.loadHtml(html, baseUrl)
        val probeExpr =
            "(function () {" +
                " var s = window.__suiteSummary;" +
                " if (!s) return '';" +
                " return s.passed + '|' + s.total + '|' + s.failed + '|' + JSON.stringify(s.failures || []);" +
                "})();"
        var summaryLine: String? = null
        for (attempt in 0 until 120) {
            val res = runtime.evaluateJavaScript(probeExpr).second
            if (!res.isNullOrBlank()) {
                summaryLine = res
                break
            }
            runtime.stepPeriodicTick(16f)
        }
        expect(jsErrors).toEqual(emptyList<String>())
        expect(summaryLine).toBeNotNull()
        val parts = summaryLine!!.split('|', limit = 4)
        expect(parts.size >= 3).toBe(true)
        val passed = parts[0].toInt()
        val total = parts[1].toInt()
        val failed = parts[2].toInt()
        val failures = parts.getOrElse(3) { "[]" }
        expect(total > 0).toBe(true)
        if (failed != 0) {
            throw AssertionError("Suite '$suiteFileName' had $failed/$total failure(s): $failures")
        }
        expect(failed).toEqual(0)
        expect(passed).toEqual(total)

        runtime.renderDirtyTiles()
        expect(hasNonUniformRenderedPixels(runtime.engine.session.offscreenBuffer)).toBe(true)
    } finally {
        runtime.dispose()
    }
}

@JestSuite
val canvas3DWebViewCompanionSuite: JestSuiteNode = jestSuite("Canvas3DWebViewCompanionTest") {

    it("registersCanvas3DWebViewExtensionIdempotentlyAndEnforcesWebglCapabilityGating", timeoutMs = 30_000L) {
        Canvas3DWebViewExtension.register()
        Canvas3DWebViewExtension.register()
        expect(WebViewFeaturePluginRegistry.find("genericui.canvas3d")).toBe(Canvas3DWebViewFeaturePlugin)
        expect(WebViewFeaturePluginRegistry.all().count { it.pluginId == "genericui.canvas3d" }).toBe(1)

        // Default resolved capabilities gate WebGL off unless explicitly enabled.
        expect(WebViewResolvedCapabilities().isEnabled(WebViewCapabilities.FEATURE_WEBGL)).toBe(false)

        val jsErrors = ArrayList<String>()
        val gatedRuntime = createCanvas3DTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(
                WebViewCapabilities.FEATURE_WEBGL to false,
                WebViewCapabilities.FEATURE_CANVAS2D to true
            ),
            jsErrors = jsErrors,
            initialWidth = 320,
            initialHeight = 240
        )
        try {
            val html = """
                <!DOCTYPE html>
                <html><body>
                  <canvas id="c" width="64" height="64"></canvas>
                  <script>
                    const c = document.getElementById('c');
                    const gl1 = c.getContext('webgl');
                    const glExp1 = c.getContext('experimental-webgl');
                    const gl2 = c.getContext('webgl2');
                    const glExp2 = c.getContext('experimental-webgl2');
                    const c2d = c.getContext('2d');
                    window.__gatedRes = [
                      gl1 === null,
                      glExp1 === null,
                      gl2 === null,
                      glExp2 === null,
                      typeof WebGLRenderingContext === 'undefined',
                      typeof WebGL2RenderingContext === 'undefined',
                      c2d !== null
                    ].join('|');
                  </script>
                </body></html>
            """.trimIndent()
            gatedRuntime.loadHtml(html, "https://webgl-gated.local/")
            expect(jsErrors).toEqual(emptyList<String>())
            expect(gatedRuntime.evaluateJavaScript("window.__gatedRes").second).toEqual(
                "true|true|true|true|true|true|true"
            )
            val canvasEl = gatedRuntime.engine.document.getElementById("c")!!
            expect(
                Canvas3DWebViewFeaturePlugin.createCanvasContext(
                    canvasElement = canvasEl,
                    contextId = "webgl2",
                    attrs = null,
                    context = gatedRuntime.pluginContext
                )
            ).toBeNull()
        } finally {
            gatedRuntime.dispose()
        }
    }

    it("supportsWebGl1AndWebGl2ShadersBuffersTexturesFboCaptureResizeAndDisposal", timeoutMs = 30_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createCanvas3DTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(
                WebViewCapabilities.FEATURE_WEBGL to true,
                WebViewCapabilities.FEATURE_CANVAS2D to true
            ),
            jsErrors = jsErrors,
            initialWidth = 400,
            initialHeight = 300
        )
        try {
            val html = """
                <!DOCTYPE html>
                <html><body>
                  <canvas id="gl1c" width="32" height="32"></canvas>
                  <canvas id="gl2c" width="64" height="64"></canvas>
                  <canvas id="tex2d" width="8" height="8"></canvas>
                  <canvas id="copy2d" width="32" height="32"></canvas>
                  <script>
                    let ctorErr1 = false;
                    try { new WebGLRenderingContext(); } catch (e) { ctorErr1 = true; }
                    let ctorErr2 = false;
                    try { new WebGL2RenderingContext(); } catch (e) { ctorErr2 = true; }

                    const c1 = document.getElementById('gl1c');
                    const gl1 = c1.getContext('webgl');
                    const gl1Exp = c1.getContext('experimental-webgl');
                    gl1.clearColor(0.0, 0.5, 1.0, 1.0);
                    gl1.clear(gl1.COLOR_BUFFER_BIT);
                    const gl1Px = new Uint8Array(4);
                    gl1.readPixels(16, 16, 1, 1, gl1.RGBA, gl1.UNSIGNED_BYTE, gl1Px);
                    const gl1Url = c1.toDataURL('image/png');

                    // Copy rendered WebGL canvas into 2D canvas via drawImage -> captureCanvasToImageBuffer
                    const copyCtx = document.getElementById('copy2d').getContext('2d');
                    copyCtx.drawImage(c1, 0, 0);
                    const copiedPx = copyCtx.getImageData(16, 16, 1, 1).data;

                    // Resize WebGL <canvas> attributes -> resizeCanvasBackingIfNeeded
                    c1.width = 48;
                    c1.height = 40;

                    // WebGL 2 full pipeline + FBO + Canvas2D texture source
                    const tex2d = document.getElementById('tex2d');
                    const tctx = tex2d.getContext('2d');
                    tctx.fillStyle = '#00ff00';
                    tctx.fillRect(0, 0, 8, 8);

                    const c2 = document.getElementById('gl2c');
                    const gl2 = c2.getContext('webgl2', { alpha: true, depth: true, stencil: true });
                    const gl2Same = c2.getContext('experimental-webgl2');

                    const vs = gl2.createShader(gl2.VERTEX_SHADER);
                    gl2.shaderSource(vs, 'attribute vec2 aPos; uniform mat4 uMat; void main() { gl_Position = uMat * vec4(aPos, 0.0, 1.0); }');
                    gl2.compileShader(vs);

                    const fs = gl2.createShader(gl2.FRAGMENT_SHADER);
                    gl2.shaderSource(fs, 'precision mediump float; uniform sampler2D uTex; void main() { gl_FragColor = texture2D(uTex, vec2(0.5, 0.5)); }');
                    gl2.compileShader(fs);

                    const prog = gl2.createProgram();
                    gl2.attachShader(prog, vs);
                    gl2.attachShader(prog, fs);
                    gl2.linkProgram(prog);
                    gl2.useProgram(prog);

                    const vao = gl2.createVertexArray();
                    gl2.bindVertexArray(vao);
                    const vbo = gl2.createBuffer();
                    gl2.bindBuffer(gl2.ARRAY_BUFFER, vbo);
                    gl2.bufferData(gl2.ARRAY_BUFFER, new Float32Array([-1,-1, 1,-1, 1,1, -1,1]), gl2.STATIC_DRAW);
                    const ibo = gl2.createBuffer();
                    gl2.bindBuffer(gl2.ELEMENT_ARRAY_BUFFER, ibo);
                    gl2.bufferData(gl2.ELEMENT_ARRAY_BUFFER, new Uint16Array([0,1,2, 0,2,3]), gl2.STATIC_DRAW);
                    const aPos = gl2.getAttribLocation(prog, 'aPos');
                    gl2.enableVertexAttribArray(aPos);
                    gl2.vertexAttribPointer(aPos, 2, gl2.FLOAT, false, 0, 0);
                    gl2.uniformMatrix4fv(gl2.getUniformLocation(prog, 'uMat'), false, new Float32Array([1,0,0,0, 0,1,0,0, 0,0,1,0, 0,0,0,1]));
                    gl2.uniform1i(gl2.getUniformLocation(prog, 'uTex'), 0);

                    const tex = gl2.createTexture();
                    gl2.activeTexture(gl2.TEXTURE0);
                    gl2.bindTexture(gl2.TEXTURE_2D, tex);
                    gl2.texParameteri(gl2.TEXTURE_2D, gl2.TEXTURE_MIN_FILTER, gl2.NEAREST);
                    gl2.texParameteri(gl2.TEXTURE_2D, gl2.TEXTURE_MAG_FILTER, gl2.NEAREST);
                    gl2.texImage2D(gl2.TEXTURE_2D, 0, gl2.RGBA, gl2.RGBA, gl2.UNSIGNED_BYTE, tex2d);

                    gl2.viewport(0, 0, 64, 64);
                    gl2.clearColor(0, 0, 0, 1);
                    gl2.clear(gl2.COLOR_BUFFER_BIT);
                    gl2.drawElementsInstanced(gl2.TRIANGLES, 6, gl2.UNSIGNED_SHORT, 0, 1);

                    const mainPx = new Uint8Array(4);
                    gl2.readPixels(32, 32, 1, 1, gl2.RGBA, gl2.UNSIGNED_BYTE, mainPx);

                    const fboTex = gl2.createTexture();
                    gl2.bindTexture(gl2.TEXTURE_2D, fboTex);
                    gl2.texStorage2D(gl2.TEXTURE_2D, 1, gl2.RGBA8, 16, 16);
                    const fbo = gl2.createFramebuffer();
                    gl2.bindFramebuffer(gl2.FRAMEBUFFER, fbo);
                    gl2.framebufferTexture2D(gl2.FRAMEBUFFER, gl2.COLOR_ATTACHMENT0, gl2.TEXTURE_2D, fboTex, 0);
                    gl2.viewport(0, 0, 16, 16);
                    gl2.clearColor(1, 0, 0, 1);
                    gl2.clear(gl2.COLOR_BUFFER_BIT);
                    const fboPx = new Uint8Array(4);
                    gl2.readPixels(8, 8, 1, 1, gl2.RGBA, gl2.UNSIGNED_BYTE, fboPx);
                    gl2.bindFramebuffer(gl2.FRAMEBUFFER, null);

                    window.__glCompanionRes = [
                      ctorErr1 && ctorErr2,
                      gl1 instanceof WebGLRenderingContext,
                      gl1 === gl1Exp,
                      gl1Px[1] > 120 && gl1Px[2] === 255 && gl1Px[3] === 255,
                      gl1Url.startsWith('data:image/png;base64,'),
                      copiedPx[1] > 120 && copiedPx[2] === 255 && copiedPx[3] === 255,
                      gl2 instanceof WebGL2RenderingContext,
                      gl2 === gl2Same,
                      gl2.getShaderParameter(vs, gl2.COMPILE_STATUS) && gl2.getProgramParameter(prog, gl2.LINK_STATUS),
                      mainPx[1] > 200 && mainPx[3] === 255,
                      fboPx[0] === 255 && fboPx[1] === 0 && fboPx[3] === 255,
                      gl2.getError() === gl2.NO_ERROR
                    ].join('|');
                  </script>
                </body></html>
            """.trimIndent()

            runtime.loadHtml(html, "https://webgl-companion.local/index.html")
            runtime.renderDirtyTiles()
            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__glCompanionRes").second).toEqual(
                List(12) { "true" }.joinToString("|")
            )

            // Verify resized backing & attachment on c1, plus clean disposal
            val c1El = runtime.engine.document.getElementById("gl1c")!!
            val c1Impl = runtime.engine.getPluginAlienImpl(c1El) as? Canvas3DAlienImpl
            expect(c1Impl).toBeNotNull()
            expect(c1Impl!!.getSurfaceWidth()).toBe(48)
            expect(c1Impl.getSurfaceHeight()).toBe(40)
            expect(runtime.evaluateJavaScript("document.getElementById('gl1c').getContext('webgl').drawingBufferWidth").second).toEqual("48")
            expect(c1El.getPluginAttachment(Canvas3DWebViewFeaturePlugin.pluginId)).toBeNotNull()

            expect(Canvas3DWebViewFeaturePlugin.disposeElementBacking(c1El, c1Impl)).toBe(true)
            expect(c1El.getPluginAttachment(Canvas3DWebViewFeaturePlugin.pluginId)).toBeNull()
        } finally {
            runtime.dispose()
        }
    }

    it("passesSuite12WebGlShadersBuffersDepthAndScissor", timeoutMs = 30_000L) {
        runHtmlSuiteAndVerify("12-canvas3d-webgl-shaders-buffers-and-rendering.html")
    }

    it("passesSuite13WebGlTexturesFramebuffersBlendingAndAnimation", timeoutMs = 30_000L) {
        runHtmlSuiteAndVerify("13-canvas3d-webgl-textures-framebuffers-and-animation.html")
    }
}
