package com.nexustools.genericui.ext.canvas3d.webview

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createDeepCanvas3DRuntime(
    capabilities: WebViewResolvedCapabilities,
    jsErrors: MutableList<String>
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    Canvas3DWebViewExtension.register()
    return WebViewWorkerRuntime(
        initialWidth = 320,
        initialHeight = 240,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = capabilities,
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

@JestSuite
val canvas3DWebViewDeepCoverageSuite: JestSuiteNode = jestSuite("Canvas3DWebViewDeepCoverageTest") {

    beforeEach {
        Canvas3DWebViewExtension.unregister()
        Canvas3DWebViewExtension.register()
    }

    afterEach {
        Canvas3DWebViewExtension.register()
    }

    it("covers WebGL 1 state, shaders, buffers, textures, FBO/RBO, draw modes, readPixels, and context guards", timeoutMs = 30_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createDeepCanvas3DRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(
                WebViewCapabilities.FEATURE_WEBGL to true,
                WebViewCapabilities.FEATURE_CANVAS2D to true
            ),
            jsErrors = jsErrors
        )
        try {
            val html = """
                <!DOCTYPE html>
                <html><body>
                  <canvas id="c1" width="64" height="64"></canvas>
                  <canvas id="c2d" width="16" height="16"></canvas>
                  <canvas id="cother" width="16" height="16"></canvas>
                </body></html>
            """.trimIndent()
            runtime.loadHtml(html, "https://canvas3d-deep.test/webgl1.html")

            val result = runtime.evaluateJavaScript(
                """
                (function() {
                  function errName(fn) { try { fn(); return 'ok'; } catch (e) { return e.name; } }
                  var ctorErrs = [
                    errName(function() { new WebGLRenderingContext(); }),
                    errName(function() { WebGLRenderingContext(); }),
                    errName(function() { new WebGL2RenderingContext(); }),
                    errName(function() { WebGL2RenderingContext(); })
                  ].join(',');

                  var c2d = document.getElementById('c2d');
                  var ctx2d = c2d.getContext('2d');
                  ctx2d.fillStyle = '#ff0000';
                  ctx2d.fillRect(0, 0, 16, 16);
                  var blocked3dOn2d = c2d.getContext('webgl');

                  var c1 = document.getElementById('c1');
                  var gl = c1.getContext('webgl', { alpha: true, depth: true, stencil: true });
                  var sameGl = c1.getContext('webgl');
                  var mismatchGl2 = c1.getContext('webgl2');

                  var attrs = gl.getContextAttributes();
                  gl.viewport(0, 0, 64, 64);
                  gl.scissor(2, 2, 60, 60);
                  gl.clearColor(0.2, 0.4, 0.6, 1.0);
                  gl.clearDepth(1.0);
                  gl.clearStencil(0);
                  gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT | gl.STENCIL_BUFFER_BIT);

                  gl.enable(gl.BLEND);
                  gl.enable(gl.DEPTH_TEST);
                  gl.enable(gl.CULL_FACE);
                  gl.enable(gl.SCISSOR_TEST);
                  gl.enable(gl.STENCIL_TEST);
                  var blendEnabled = gl.isEnabled(gl.BLEND);
                  gl.disable(gl.SCISSOR_TEST);

                  gl.blendFunc(gl.SRC_COLOR, gl.ONE_MINUS_SRC_COLOR);
                  gl.blendFuncSeparate(gl.DST_ALPHA, gl.ONE_MINUS_DST_ALPHA, gl.DST_COLOR, gl.ONE_MINUS_DST_COLOR);
                  gl.blendEquation(gl.FUNC_SUBTRACT);
                  gl.blendEquation(gl.FUNC_REVERSE_SUBTRACT);
                  gl.blendEquation(0x8007);
                  gl.blendEquation(0x8008);
                  gl.blendEquation(gl.FUNC_ADD);
                  gl.blendColor(0.1, 0.2, 0.3, 0.4);

                  gl.depthFunc(gl.NEVER);
                  gl.depthFunc(gl.EQUAL);
                  gl.depthFunc(gl.LEQUAL);
                  gl.depthFunc(gl.GREATER);
                  gl.depthFunc(gl.NOTEQUAL);
                  gl.depthFunc(gl.GEQUAL);
                  gl.depthFunc(gl.ALWAYS);
                  gl.depthFunc(gl.LESS);
                  gl.depthMask(true);

                  gl.cullFace(gl.FRONT);
                  gl.cullFace(gl.FRONT_AND_BACK);
                  gl.cullFace(gl.BACK);
                  gl.frontFace(gl.CW);
                  gl.frontFace(gl.CCW);
                  gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, 1);
                  gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, 0);

                  var params = [
                    typeof gl.getParameter(gl.VENDOR),
                    typeof gl.getParameter(gl.RENDERER),
                    gl.getParameter(gl.VERSION),
                    gl.getParameter(gl.SHADING_LANGUAGE_VERSION),
                    gl.getParameter(gl.MAX_TEXTURE_SIZE),
                    gl.getParameter(gl.BLEND),
                    gl.getParameter(gl.CULL_FACE_MODE),
                    gl.getParameter(gl.FRONT_FACE),
                    gl.getParameter(gl.DEPTH_FUNC),
                    gl.getParameter(gl.VIEWPORT).length,
                    gl.getParameter(gl.SCISSOR_BOX).length,
                    gl.getParameter(0xFFFF),
                    gl.getError()
                  ].join('|');

                  var vs = gl.createShader(gl.VERTEX_SHADER);
                  gl.shaderSource(vs, 'attribute vec2 aPos; uniform vec2 uOff; void main() { gl_Position = vec4(aPos + uOff, 0.0, 1.0); }');
                  gl.compileShader(vs);
                  var fs = gl.createShader(gl.FRAGMENT_SHADER);
                  gl.shaderSource(fs, 'precision mediump float; uniform vec4 uCol; void main() { gl_FragColor = uCol; }');
                  gl.compileShader(fs);

                  var shType = gl.getShaderParameter(vs, 0x8B4F);
                  var shLog = typeof gl.getShaderInfoLog(vs);
                  var prog = gl.createProgram();
                  gl.attachShader(prog, vs);
                  gl.attachShader(prog, fs);
                  gl.linkProgram(prog);
                  var linkOk = gl.getProgramParameter(prog, gl.LINK_STATUS);
                  var progLog = typeof gl.getProgramInfoLog(prog);
                  gl.useProgram(prog);

                  var uOff = gl.getUniformLocation(prog, 'uOff');
                  var uCol = gl.getUniformLocation(prog, 'uCol');
                  gl.uniform1i(uOff, 0);
                  gl.uniform1f(uOff, 0.0);
                  gl.uniform2f(uOff, 0.0, 0.0);
                  gl.uniform3f(uOff, 0.0, 0.0, 0.0);
                  gl.uniform4f(uCol, 1.0, 0.0, 0.0, 1.0);
                  gl.uniform2fv(uOff, new Float32Array([0.0, 0.0]));
                  gl.uniform3fv(uOff, new Float32Array([0.0, 0.0, 0.0]));
                  gl.uniform4fv(uCol, new Float32Array([0.0, 1.0, 0.0, 1.0]));
                  gl.uniformMatrix3fv(uOff, false, new Float32Array([1,0,0, 0,1,0, 0,0,1]));
                  gl.uniformMatrix4fv(uOff, false, new Float32Array([1,0,0,0, 0,1,0,0, 0,0,1,0, 0,0,0,1]));

                  var vbo = gl.createBuffer();
                  gl.bindBuffer(gl.ARRAY_BUFFER, vbo);
                  gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1,-1, 1,-1, 0,1]), gl.STATIC_DRAW);
                  gl.bufferSubData(gl.ARRAY_BUFFER, 0, new Float32Array([-1,-1, 1,-1, 0,1]));
                  gl.bufferData(gl.ARRAY_BUFFER, new Uint16Array([0, 1, 2]), gl.DYNAMIC_DRAW);
                  gl.bufferData(gl.ARRAY_BUFFER, new Int16Array([0, 1, 2]), gl.STREAM_DRAW);
                  gl.bufferData(gl.ARRAY_BUFFER, new Uint32Array([0, 1, 2]), gl.STATIC_DRAW);
                  gl.bufferData(gl.ARRAY_BUFFER, new Int32Array([0, 1, 2]), gl.STATIC_DRAW);
                  gl.bufferData(gl.ARRAY_BUFFER, new Uint8Array([0, 1, 2]), gl.STATIC_DRAW);
                  gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1,-1, 1,-1, 0,1]), gl.STATIC_DRAW);

                  var ibo = gl.createBuffer();
                  gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, ibo);
                  gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, new Uint16Array([0, 1, 2]), gl.STATIC_DRAW);

                  var loc = gl.getAttribLocation(prog, 'aPos');
                  if (loc >= 0) {
                    gl.enableVertexAttribArray(loc);
                    gl.vertexAttribPointer(loc, 2, gl.FLOAT, false, 0, 0);
                    gl.vertexAttribPointer(loc, 2, gl.BYTE, false, 0, 0);
                    gl.vertexAttribPointer(loc, 2, gl.UNSIGNED_BYTE, false, 0, 0);
                    gl.vertexAttribPointer(loc, 2, gl.SHORT, false, 0, 0);
                    gl.vertexAttribPointer(loc, 2, gl.UNSIGNED_SHORT, false, 0, 0);
                    gl.vertexAttribPointer(loc, 2, gl.INT, false, 0, 0);
                    gl.vertexAttribPointer(loc, 2, gl.UNSIGNED_INT, false, 0, 0);
                    gl.vertexAttribPointer(loc, 2, gl.FLOAT, false, 0, 0);
                  }

                  var tex = gl.createTexture();
                  gl.activeTexture(gl.TEXTURE1);
                  gl.bindTexture(gl.TEXTURE_2D, tex);
                  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
                  gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, 4, 4, 0, gl.RGBA, gl.UNSIGNED_BYTE, new Uint8Array(4 * 4 * 4));
                  gl.generateMipmap(gl.TEXTURE_2D);
                  gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, c2d);

                  var fbo = gl.createFramebuffer();
                  gl.bindFramebuffer(gl.FRAMEBUFFER, fbo);
                  gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, tex, 0);
                  var fboStatus = gl.checkFramebufferStatus(gl.FRAMEBUFFER);
                  var rbo = gl.createRenderbuffer();
                  gl.bindRenderbuffer(gl.RENDERBUFFER, rbo);
                  gl.renderbufferStorage(gl.RENDERBUFFER, gl.DEPTH_COMPONENT16, 16, 16);
                  gl.framebufferRenderbuffer(gl.FRAMEBUFFER, gl.DEPTH_ATTACHMENT, gl.RENDERBUFFER, rbo);
                  gl.bindFramebuffer(gl.FRAMEBUFFER, null);

                  gl.drawArrays(gl.POINTS, 0, 3);
                  gl.drawArrays(gl.LINES, 0, 2);
                  gl.drawArrays(gl.LINE_LOOP, 0, 3);
                  gl.drawArrays(gl.LINE_STRIP, 0, 3);
                  gl.drawArrays(gl.TRIANGLE_STRIP, 0, 3);
                  gl.drawArrays(gl.TRIANGLE_FAN, 0, 3);
                  gl.drawArrays(gl.TRIANGLES, 0, 3);
                  gl.drawElements(gl.TRIANGLES, 3, gl.UNSIGNED_SHORT, 0);

                  var vao1 = gl.createVertexArray();
                  gl.bindVertexArray(vao1);
                  gl.bindBuffer(gl.ARRAY_BUFFER, vbo);
                  gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, ibo);
                  gl.vertexAttribDivisor(0, 1);
                  gl.drawArraysInstanced(gl.TRIANGLES, 0, 3, 2);
                  gl.drawElementsInstanced(gl.TRIANGLES, 3, gl.UNSIGNED_SHORT, 0, 2);
                  gl.bindVertexArray(null);
                  gl.deleteVertexArray(vao1);

                  var px = new Uint8Array(4 * 2 * 2);
                  gl.readPixels(0, 0, 2, 2, gl.RGBA, gl.UNSIGNED_BYTE, px);
                  gl.flush();
                  gl.finish();

                  if (loc >= 0) gl.disableVertexAttribArray(loc);
                  gl.deleteFramebuffer(fbo);
                  gl.deleteTexture(tex);
                  gl.deleteBuffer(vbo);
                  gl.deleteBuffer(ibo);
                  gl.deleteProgram(prog);
                  gl.deleteShader(vs);
                  gl.deleteShader(fs);

                  return [
                    ctorErrs,
                    blocked3dOn2d === null,
                    sameGl === gl,
                    mismatchGl2 === null,
                    attrs.stencil,
                    blendEnabled,
                    shType === gl.VERTEX_SHADER,
                    shLog,
                    linkOk,
                    progLog,
                    fboStatus === gl.FRAMEBUFFER_COMPLETE,
                    px.length,
                    params
                  ].join('::');
                })();
                """.trimIndent()
            ).second.orEmpty()

            expect(result.startsWith("TypeError,TypeError,TypeError,TypeError::true::true::true::true::true::true::string::true::string::true::16::")).toBe(true)
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers WebGL 2 prototype methods: VAO, instancing, 3D textures, UBO, FBO blitFramebuffer, multisample RBO, samplers, and sync", timeoutMs = 30_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createDeepCanvas3DRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_WEBGL to true),
            jsErrors = jsErrors
        )
        try {
            val html = """
                <!DOCTYPE html>
                <html><body>
                  <canvas id="c2" width="32" height="32"></canvas>
                </body></html>
            """.trimIndent()
            runtime.loadHtml(html, "https://canvas3d-deep.test/webgl2.html")

            val res2 = runtime.evaluateJavaScript(
                """
                (function() {
                  var c2 = document.getElementById('c2');
                  var gl2 = c2.getContext('webgl2');
                  if (!gl2) return 'no-gl2';

                  var vs = gl2.createShader(gl2.VERTEX_SHADER);
                  gl2.shaderSource(vs, 'attribute vec2 aPos; void main() { gl_Position = vec4(aPos, 0.0, 1.0); }');
                  gl2.compileShader(vs);
                  var fs = gl2.createShader(gl2.FRAGMENT_SHADER);
                  gl2.shaderSource(fs, 'precision mediump float; void main() { gl_FragColor = vec4(0.1, 0.8, 0.3, 1.0); }');
                  gl2.compileShader(fs);
                  var prog = gl2.createProgram();
                  gl2.attachShader(prog, vs);
                  gl2.attachShader(prog, fs);
                  gl2.linkProgram(prog);
                  gl2.useProgram(prog);

                  var vao = gl2.createVertexArray();
                  gl2.bindVertexArray(vao);
                  var isVao1 = gl2.isVertexArray(vao);
                  gl2.vertexAttribDivisor(0, 1);

                  var vbo = gl2.createBuffer();
                  gl2.bindBuffer(gl2.ARRAY_BUFFER, vbo);
                  gl2.bufferData(gl2.ARRAY_BUFFER, new Float32Array([-1,-1, 1,-1, 0,1]), gl2.STATIC_DRAW);
                  var ibo = gl2.createBuffer();
                  gl2.bindBuffer(gl2.ELEMENT_ARRAY_BUFFER, ibo);
                  gl2.bufferData(gl2.ELEMENT_ARRAY_BUFFER, new Uint8Array([0, 1, 2]), gl2.STATIC_DRAW);

                  gl2.drawArraysInstanced(gl2.TRIANGLES, 0, 3, 2);
                  gl2.drawElementsInstanced(gl2.TRIANGLES, 3, gl2.UNSIGNED_BYTE, 0, 2);
                  gl2.drawBuffers([gl2.COLOR_ATTACHMENT0, gl2.COLOR_ATTACHMENT1]);

                  // 2D & 3D texture storage and sub-image
                  var tex2 = gl2.createTexture();
                  gl2.bindTexture(gl2.TEXTURE_2D, tex2);
                  gl2.texStorage2D(gl2.TEXTURE_2D, 1, gl2.RGBA8, 16, 16);

                  var tex3 = gl2.createTexture();
                  gl2.bindTexture(gl2.TEXTURE_3D, tex3);
                  gl2.texStorage3D(gl2.TEXTURE_3D, 1, gl2.RGBA8, 4, 4, 2);
                  gl2.texImage3D(gl2.TEXTURE_3D, 0, gl2.RGBA8, 4, 4, 2, 0, gl2.RGBA, gl2.UNSIGNED_BYTE, new Uint8Array(4 * 4 * 2 * 4));
                  gl2.texSubImage3D(gl2.TEXTURE_3D, 0, 1, 1, 0, 2, 2, 1, gl2.RGBA, gl2.UNSIGNED_BYTE, new Uint8Array(2 * 2 * 1 * 4));

                  // UBO
                  var blockIdx = gl2.getUniformBlockIndex(prog, 'MissingBlock');
                  gl2.uniformBlockBinding(prog, 0, 0);
                  var ubo = gl2.createBuffer();
                  gl2.bindBuffer(gl2.UNIFORM_BUFFER, ubo);
                  gl2.bufferData(gl2.UNIFORM_BUFFER, new Float32Array([1, 2, 3, 4]), gl2.DYNAMIC_DRAW);
                  gl2.bindBufferBase(gl2.UNIFORM_BUFFER, 0, ubo);
                  gl2.bindBufferRange(gl2.UNIFORM_BUFFER, 0, ubo, 0, 16);

                  // BlitFramebuffer (same-size and resampled) + multisample RBO
                  var texRead = gl2.createTexture();
                  gl2.bindTexture(gl2.TEXTURE_2D, texRead);
                  gl2.texImage2D(gl2.TEXTURE_2D, 0, gl2.RGBA, 16, 16, 0, gl2.RGBA, gl2.UNSIGNED_BYTE, new Uint8Array(16 * 16 * 4));
                  var fboRead = gl2.createFramebuffer();
                  gl2.bindFramebuffer(gl2.READ_FRAMEBUFFER, fboRead);
                  gl2.framebufferTexture2D(gl2.READ_FRAMEBUFFER, gl2.COLOR_ATTACHMENT0, gl2.TEXTURE_2D, texRead, 0);

                  var texDraw = gl2.createTexture();
                  gl2.bindTexture(gl2.TEXTURE_2D, texDraw);
                  gl2.texImage2D(gl2.TEXTURE_2D, 0, gl2.RGBA, 8, 8, 0, gl2.RGBA, gl2.UNSIGNED_BYTE, new Uint8Array(8 * 8 * 4));
                  var fboDraw = gl2.createFramebuffer();
                  gl2.bindFramebuffer(gl2.DRAW_FRAMEBUFFER, fboDraw);
                  gl2.framebufferTexture2D(gl2.DRAW_FRAMEBUFFER, gl2.COLOR_ATTACHMENT0, gl2.TEXTURE_2D, texDraw, 0);

                  gl2.blitFramebuffer(0, 0, 16, 16, 0, 0, 8, 8, gl2.COLOR_BUFFER_BIT, gl2.NEAREST);
                  gl2.blitFramebuffer(0, 0, 8, 8, 0, 0, 8, 8, gl2.COLOR_BUFFER_BIT, gl2.NEAREST);

                  var rboMs = gl2.createRenderbuffer();
                  gl2.bindRenderbuffer(gl2.RENDERBUFFER, rboMs);
                  gl2.renderbufferStorageMultisample(gl2.RENDERBUFFER, 4, gl2.RGBA8, 8, 8);

                  var sampler = gl2.createSampler();
                  gl2.bindSampler(0, sampler);
                  gl2.deleteSampler(sampler);

                  var sync = gl2.fenceSync(gl2.SYNC_GPU_COMMANDS_COMPLETE, 0);
                  gl2.deleteSync(sync);

                  gl2.bindVertexArray(null);
                  gl2.deleteVertexArray(vao);
                  var isVao2 = gl2.isVertexArray(vao);

                  return [
                    isVao1,
                    isVao2,
                    blockIdx === gl2.INVALID_INDEX,
                    gl2.getParameter(gl2.VERSION)
                  ].join('|');
                })();
                """.trimIndent()
            ).second

            expect(res2).toEqual("true|false|true|WebGL 2.0 (Alien OpenGL ES 3.0)")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }
}
