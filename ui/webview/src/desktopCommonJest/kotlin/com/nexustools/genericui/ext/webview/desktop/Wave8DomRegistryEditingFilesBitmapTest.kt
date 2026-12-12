package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.engine.WorkerPlatformServices
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEventScheduler
import com.nexustools.genericui.ext.webview.desktop.njs.WebFileListBuilder
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.KNode
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.model.KNodeFsRmOptions
import com.nexustools.njs.compiler.RuntimeCompiler
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.Scope
import com.nexustools.njs.runtime.Undefined
import kotlin.random.Random

private fun createWave8DomRuntime(jsErrors: MutableList<String> = ArrayList()): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_SHADOW_DOM to true,
            WebViewCapabilities.FEATURE_CANVAS2D to true
        ),
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { jsErrors.add(it) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

@JestSuite
val wave8DomRegistryEditingFilesBitmapSuite: JestSuiteNode = jestSuite("Wave8DomRegistryEditingFilesBitmapTest") {

    it("covers NjsDomNodeRegistry TreeWalker traversal methods, select/meter/label/base/canvas/validity/DOMTokenList/elementFromPoint/node error diagnostics", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave8DomRuntime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                    <base id="bs">
                </head>
                <body style="margin:0;padding:0;">
                    <div id="hitBox" style="width:120px;height:40px;">hit</div>
                    <div id="twRoot"><a id="tw1">1</a><b id="tw2">2</b><i id="tw3">3</i></div>
                    <select id="sel">
                        <option id="opt0" value="a">A</option>
                        <option id="opt1" value="b">B</option>
                    </select>
                    <textarea id="ta">hello world</textarea>
                    <meter id="mtr" min="0" max="100" low="20" high="80" optimum="50" value="40"></meter>
                    <label id="lblFor" for="ta">L1</label>
                    <label id="lblWrap"><span><input id="wrapInp" type="text" value="ok"></span></label>
                    <canvas id="cv"></canvas>
                    <div id="tok" class="c1 c2 c3">t</div>
                    <div id="remHost"><span id="remKid">k</span></div>
                </body>
                </html>
                """.trimIndent(),
                "https://w8-dom.test/app/page.html"
            )
            runtime.renderDirtyTiles()

            val (_, out) = runtime.evaluateJavaScript(
                """
                (function() {
                    // TreeWalker firstChild, nextSibling, lastChild, previousSibling, parentNode
                    var tw = document.createTreeWalker(document.getElementById('twRoot'), 1);
                    var fc = tw.firstChild();
                    var ns = tw.nextSibling();
                    var pn = tw.parentNode();
                    var lc = tw.lastChild();
                    var ps = tw.previousSibling();
                    var pnAtRoot = tw.parentNode() && tw.parentNode();

                    // Select selectedOptions / selectedIndex getter+setter
                    var sel = document.getElementById('sel');
                    var idx0 = sel.selectedIndex;
                    var optsLen = sel.selectedOptions.length;
                    sel.selectedIndex = 1;
                    var idx1 = sel.selectedIndex;

                    // Textarea selectionStart/selectionEnd/setSelectionRange
                    var ta = document.getElementById('ta');
                    ta.selectionStart = 2;
                    ta.selectionEnd = 7;
                    var sRange1 = ta.selectionStart + ':' + ta.selectionEnd;
                    ta.setSelectionRange(1, 5);
                    var sRange2 = ta.selectionStart + ':' + ta.selectionEnd;

                    // Meter low/high/optimum/labels
                    var mtr = document.getElementById('mtr');
                    mtr.low = 15;
                    mtr.high = 85;
                    mtr.optimum = 60;
                    var mtrStr = [mtr.low, mtr.high, mtr.optimum, mtr.labels.length].join(',');

                    // Label.control (for-id and nested)
                    var lc1 = document.getElementById('lblFor').control === ta;
                    var lc2 = document.getElementById('lblWrap').control === document.getElementById('wrapInp');

                    // Base.href getter/setter (unset, string, null)
                    var bs = document.getElementById('bs');
                    var bsDef = bs.href;
                    bs.href = '/sub/';
                    var bsSet = bs.href;
                    bs.href = null;
                    var bsReset = bs.hasAttribute('href');

                    // Canvas width/height getters+setters
                    var cv = document.getElementById('cv');
                    var cvDef = cv.width + 'x' + cv.height;
                    cv.width = 410;
                    cv.height = 220;
                    var cvSet = cv.width + 'x' + cv.height;

                    // setCustomValidity / checkValidity / reportValidity
                    var wrapInp = document.getElementById('wrapInp');
                    var invalidFired = 0;
                    wrapInp.addEventListener('invalid', function() { invalidFired++; });
                    wrapInp.setCustomValidity('bad-input');
                    var chkBad = wrapInp.checkValidity();
                    var repBad = wrapInp.reportValidity();
                    wrapInp.setCustomValidity('');
                    var chkOk = wrapInp.checkValidity();

                    // DOMTokenList .value, [0], remove
                    var tok = document.getElementById('tok');
                    var tokVal = tok.classList.value;
                    var tok0 = tok.classList[0];
                    var tokMissing = tok.classList[99];
                    tok.classList.remove('c2');

                    // elementFromPoint / elementsFromPoint
                    var efp = document.elementFromPoint(10, 10);
                    var efps = document.elementsFromPoint(10, 10);

                    // baseURI, parentNode, parentElement, removeChild
                    var remHost = document.getElementById('remHost');
                    var remKid = document.getElementById('remKid');
                    var bUri = remKid.baseURI;
                    var hadParent = remKid.parentNode === remHost && remKid.parentElement === remHost;
                    var removed = remHost.removeChild(remKid);

                    // requireDomElement error diagnostics (null, undefined, plain obj)
                    var errKinds = [];
                    [null, undefined, { nodeType: 1, is: 'fake', node: true }].forEach(function(bad) {
                        try { document.body.insertAdjacentElement('beforeend', bad); } catch (e) { errKinds.push(e.name); }
                    });

                    return [
                        fc.id, ns.id, pn.id, lc.id, ps.id, pnAtRoot === null,
                        idx0, optsLen, idx1,
                        sRange1, sRange2,
                        mtrStr,
                        lc1, lc2,
                        bsDef, bsSet, bsReset,
                        cvDef, cvSet,
                        invalidFired, chkBad, repBad, chkOk,
                        tokVal, tok0, tokMissing === undefined, tok.classList.length,
                        efp !== null, efps.length > 0,
                        bUri, hadParent, removed === remKid,
                        errKinds.join(',')
                    ].join('|');
                })()
                """.trimIndent()
            )
            expect(jsErrors).toEqual(emptyList<String>())
            expect(out).toEqual(
                "tw1|tw2|twRoot|tw3|tw2|true|" +
                    "0|1|1|" +
                    "2:7|1:5|" +
                    "15,85,60,0|" +
                    "true|true|" +
                    "https://w8-dom.test/app/page.html|https://w8-dom.test/sub|false|" +
                    "300x150|410x220|" +
                    "2|false|false|true|" +
                    "c1 c2 c3|c1|true|2|" +
                    "true|true|" +
                    "https://w8-dom.test/app/page.html|true|true|" +
                    "TypeError,TypeError,TypeError"
            )
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsEditingAndSelectionBridge Range constructor, collapse(false), extract/delete/cloneContents across deep nodes, execCommand justify/lists/removeFormat, and queryCommandState", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave8DomRuntime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <body>
                    <div id="ed" contenteditable="true"><p id="p1"><b>bold</b><i>ital</i><u>und</u><s>stk</s></p><p id="p2">second</p></div>
                    <div id="edFlat" contenteditable="true">flatText</div>
                    <div id="deep"><span id="dLeft"><em>L1</em><em>L2</em></span><span id="dMid">M</span><span id="dRight"><u>R1</u><u>R2</u></span></div>
                </body>
                </html>
                """.trimIndent(),
                "https://w8-edit.test/index.html"
            )
            val (_, out) = runtime.evaluateJavaScript(
                """
                (function() {
                    // 1. new Range(), startContainer/startOffset/endContainer/endOffset, collapse(false)
                    var r = new Range();
                    var p1 = document.getElementById('p1');
                    r.setStart(p1, 0);
                    r.setEnd(p1, 2);
                    var rInfo = [r.startContainer === p1, r.startOffset, r.endContainer === p1, r.endOffset].join(',');
                    r.collapse(false);
                    var colEnd = r.collapsed + ':' + r.startOffset + ':' + r.endOffset;

                    // 2. queryCommandState across bold, italic, underline, strikethrough, justifyleft, justifycenter, justifyright
                    var sel = window.getSelection();
                    var qStates = [];
                    ['b', 'i', 'u', 's'].forEach(function(tag) {
                        var el = p1.getElementsByTagName(tag)[0];
                        var tr = document.createRange();
                        tr.setStart(el.firstChild, 0);
                        tr.setEnd(el.firstChild, 2);
                        sel.removeAllRanges();
                        sel.addRange(tr);
                        qStates.push(
                            document.queryCommandState('bold') + ',' +
                            document.queryCommandState('italic') + ',' +
                            document.queryCommandState('underline') + ',' +
                            document.queryCommandState('strikethrough')
                        );
                    });

                    // 3. justifyLeft, justifyRight, justifyFull + queryCommandState('justifyleft')
                    document.execCommand('justifyleft');
                    var jLeft = document.queryCommandState('justifyleft');
                    document.execCommand('justifyright');
                    var jRight = p1.style.textAlign;
                    document.execCommand('justifyfull');
                    var jFull = p1.style.textAlign;

                    // 4. removeFormat over selection containing <b>, <i>, <u>, <s>
                    var rAll = document.createRange();
                    rAll.selectNodeContents(p1);
                    sel.removeAllRanges();
                    sel.addRange(rAll);
                    document.execCommand('removeFormat');
                    var remBoldCount = p1.getElementsByTagName('b').length;

                    // 5. insertUnorderedList on host with direct text child (no enclosing block)
                    var edFlat = document.getElementById('edFlat');
                    var rf = document.createRange();
                    rf.selectNodeContents(edFlat.firstChild);
                    sel.removeAllRanges();
                    sel.addRange(rf);
                    document.execCommand('insertUnorderedList');
                    var hasUl = edFlat.getElementsByTagName('ul').length > 0;

                    // 6. Cross-tree cloneContents, extractContents, deleteContents hitting buildLeft / buildRight multi-depth branches
                    var dLeft = document.getElementById('dLeft');
                    var dRight = document.getElementById('dRight');
                    var dr = document.createRange();
                    dr.setStart(dLeft.firstChild.firstChild, 1);
                    dr.setEnd(dRight.lastChild.firstChild, 1);
                    var clonedFrag = dr.cloneContents();
                    var extractedFrag = dr.extractContents();
                    var deep = document.getElementById('deep');
                    var dr2 = document.createRange();
                    dr2.setStart(deep, 0);
                    dr2.setEnd(deep, deep.childNodes.length);
                    dr2.deleteContents();

                    return [
                        rInfo, colEnd,
                        qStates[0], qStates[1], qStates[2], qStates[3],
                        jLeft, jRight, jFull,
                        remBoldCount, hasUl,
                        clonedFrag.childNodes.length > 0,
                        extractedFrag.childNodes.length > 0,
                        deep.childNodes.length
                    ].join('|');
                })()
                """.trimIndent()
            )
            expect(jsErrors).toEqual(emptyList<String>())
            expect(out).toEqual(
                "true,0,true,2|true:2:2|" +
                    "true,false,false,false|false,true,false,false|false,false,true,false|false,false,false,true|" +
                    "true|right|justify|" +
                    "0|true|" +
                    "true|true|0"
            )
        } finally {
            runtime.dispose()
        }
    }

    it("covers WebFileListBuilder local backing file reading, null payload, illegal constructors, and NjsOffscreenAndBitmapBridge ImageData/crop/resize/close/transfer/convertToBlob", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave8DomRuntime(jsErrors)
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val cacheBase = WorkerPlatformServices.createCacheDirectory("GenericUI", "webview-cache")
        cacheBase.ensureDirectoryExists()
        val tempDir = KNode.fs.mkdtempSync("${cacheBase.directoryPath.trimEnd('/', '\\')}${cacheBase.fileSeparator}w8-files-")
        val tmpPath = "${tempDir.trimEnd('/', '\\')}${cacheBase.fileSeparator}w8_tmp_${Random.nextInt(100_000, 999_999)}.txt"
        try {
            KNode.fs.writeFileSync(tmpPath, KNodeBuffer.from("w8-local-file-bytes"))

            // 1. Standalone WebFileListBuilder without pre-installing constructors + null payload + local file payload + ArrayBuffer fallback
            val g = Global(RuntimeCompiler()).apply { initStandards() }
            val scope = Scope(g)
            scope.enter()
            try {
                expect(WebFileListBuilder.handleHostFileChooserRequest("unknown_cmd", null) == null).toBe(true)
                val emptyFl = WebFileListBuilder.createFileListFromPayload(g, null)
                expect(WebFileListBuilder.unwrapFileList(emptyFl).isEmpty()).toBe(true)

                val autoFile = WebFileListBuilder.createFileObject(g, "auto.txt", "abc".encodeToByteArray())
                val autoFl = WebFileListBuilder.createFileListFromFiles(g, listOf(autoFile))
                expect(WebFileListBuilder.isFileList(autoFl)).toBe(true)

                val payload = BinaryValue.ofArray(
                    listOf(
                        BinaryValue.ofObject(
                            mapOf(
                                "path" to BinaryValue.ofString(tmpPath),
                                "size" to BinaryValue.ofLong(19L)
                            )
                        )
                    )
                )
                val diskFl = WebFileListBuilder.createFileListFromPayload(g, payload)
                g.setHidden("__diskFl", diskFl)
                g.set("ArrayBuffer", Undefined)
                val compiled = g.compiler!!.compile(
                    """
                    var f0 = __diskFl[0];
                    var calledFile = File(['xy'], 'called.txt');
                    var flErr = '';
                    try { FileList(); } catch (e) { flErr = e.name; }
                    var txtDone = '';
                    var abLen = -1;
                    f0.text().then(function(t) { txtDone = t; });
                    f0.arrayBuffer().then(function(ab) { abLen = ab.byteLength; });
                    __w8DiskPre = [f0.name.indexOf('.txt') > 0, calledFile.name, flErr].join('|');
                    """.trimIndent(),
                    "w8-files.js",
                    false
                )
                compiled.exec(g, scope)
                NjsEventScheduler().drainMicrotasks()
                val compiledAfter = g.compiler!!.compile(
                    "__w8DiskRes = [__w8DiskPre, txtDone, abLen].join('|');",
                    "w8-files-after.js",
                    false
                )
                compiledAfter.exec(g, scope)
                expect(g.get("__w8DiskRes").toString()).toEqual("true|called.txt|TypeError|w8-local-file-bytes|19")
            } finally {
                scope.exit()
            }

            // 2. NjsOffscreenAndBitmapBridge: ImageBitmap/ImageBitmapRenderingContext errors, ImageData crop+resize, offscreen transferControlToOffscreen, close, transferFromImageBitmap, convertToBlob.arrayBuffer()
            runtime.loadHtml(
                "<!DOCTYPE html><html><body><canvas id='cv1' width='8' height='8'></canvas><canvas id='cv2' width='8' height='8'></canvas><canvas id='cv3' width='8' height='8'></canvas></body></html>",
                "https://w8-bmp.test/"
            )
            runtime.evaluateJavaScript(
                """
                window.__w8Bmp = { done: false };
                (function() {
                    var errs = [];
                    try { new ImageBitmap(); } catch (e) { errs.push('IB:' + e.name); }
                    try { ImageBitmap(); } catch (e) { errs.push('IBc:' + e.name); }
                    try { new ImageBitmapRenderingContext(); } catch (e) { errs.push('IBRC:' + e.name); }
                    try { ImageBitmapRenderingContext(); } catch (e) { errs.push('IBRCc:' + e.name); }
                    try { HTMLCanvasElement.prototype.transferControlToOffscreen.call({}); } catch (e) { errs.push('TCTO:' + e.name); }

                    var u8Data = new Uint8ClampedArray(4 * 4 * 4);
                    for (var i = 0; i < u8Data.length; i++) u8Data[i] = 200;
                    var arrData = [];
                    for (var j = 0; j < 2 * 2 * 4; j++) arrData.push(150);

                    var cv1 = document.getElementById('cv1');
                    var off = cv1.transferControlToOffscreen();
                    var offCtx = off.getContext('2d');
                    offCtx.fillStyle = '#ff0000';
                    offCtx.fillRect(0, 0, 8, 8);

                    var cv2 = document.getElementById('cv2');
                    var ctx2 = cv2.getContext('2d');
                    ctx2.fillStyle = '#00ff00';
                    ctx2.fillRect(0, 0, 8, 8);
                    try { cv2.transferControlToOffscreen(); } catch (e) { errs.push('TCTO2:' + e.name); }

                    var cv3 = document.getElementById('cv3');
                    var bCtx = cv3.getContext('bitmaprenderer');
                    bCtx.transferFromImageBitmap(null);
                    try { bCtx.transferFromImageBitmap({}); } catch (e) { errs.push('TFIB:' + e.name); }

                    Promise.all([
                        createImageBitmap({ width: 4, height: 4, data: u8Data }, 3, 3, -2, -2, { resizeWidth: 3, resizeQuality: 'pixelated' }),
                        createImageBitmap({ width: 2, height: 2, data: arrData }),
                        createImageBitmap(off),
                        createImageBitmap(cv2),
                        off.convertToBlob({ type: 'image/png' }).then(function(blob) { return blob.arrayBuffer(); })
                    ]).then(function(vals) {
                        var b0 = vals[0];
                        var b1 = vals[1];
                        var bOff = vals[2];
                        var bCv = vals[3];
                        var blobAb = vals[4];
                        b0.close();
                        try { bCtx.transferFromImageBitmap(b0); } catch (e) { errs.push('TFIBclosed:' + e.name); }

                        Promise.all([
                            createImageBitmap(b1).then(function(c) { return c.width + 'x' + c.height; }),
                            createImageBitmap(b0).catch(function(e) { return 'closed-err:' + (e.name || 'err'); }),
                            createImageBitmap({ width: 2, height: 2, data: arrData }, 0, 0, 0, 2).catch(function(e) { return e.name; }),
                            createImageBitmap({}).catch(function(e) { return e.name; }),
                            createImageBitmap(null).catch(function(e) { return e.name; })
                        ]).then(function(sub) {
                            window.__w8Bmp = {
                                done: true,
                                errs: errs.join(','),
                                b1Size: b1.width + 'x' + b1.height,
                                bOffSize: bOff.width + 'x' + bOff.height,
                                bCvSize: bCv.width + 'x' + bCv.height,
                                blobLen: blobAb.byteLength,
                                sub: sub.join(',')
                            };
                        });
                    });
                })();
                """.trimIndent()
            )
            for (i in 0 until 20) {
                runtime.stepPeriodicTick(16f)
                if (runtime.evaluateJavaScript("Boolean(window.__w8Bmp && window.__w8Bmp.done)").second == "true") break
            }
            val (_, bmpOut) = runtime.evaluateJavaScript(
                "[window.__w8Bmp.done, window.__w8Bmp.errs, window.__w8Bmp.b1Size, window.__w8Bmp.bOffSize, window.__w8Bmp.bCvSize, window.__w8Bmp.blobLen > 0, window.__w8Bmp.sub].join('|')"
            )
            expect(jsErrors).toEqual(emptyList<String>())
            expect(bmpOut).toEqual(
                "true|IB:TypeError,IBc:TypeError,IBRC:TypeError,IBRCc:TypeError,TCTO:TypeError,TCTO2:InvalidStateError,TFIB:TypeError,TFIBclosed:InvalidStateError|2x2|8x8|8x8|true|2x2,closed-err:InvalidStateError,RangeError,InvalidStateError,TypeError"
            )
        } finally {
            try {
                KNode.fs.rmSync(tempDir, KNodeFsRmOptions(recursive = true, force = true))
            } catch (_: Throwable) {
            }
            runtime.dispose()
        }
    }
}
