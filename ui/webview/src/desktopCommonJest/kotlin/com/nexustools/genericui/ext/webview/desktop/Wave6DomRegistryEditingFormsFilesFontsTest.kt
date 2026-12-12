package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.NjsFontLoaderBridge
import com.nexustools.genericui.ext.webview.desktop.njs.WebFileListBuilder
import com.nexustools.genericui.ext.webview.desktop.njs.WebFormInputValidator
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave6DomFormsRuntime(jsErrors: MutableList<String> = ArrayList()): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_CANVAS2D to true,
            WebViewCapabilities.FEATURE_SHADOW_DOM to true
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
val wave6DomRegistryEditingFormsFilesFontsSuite: JestSuiteNode = jestSuite("Wave6DomRegistryEditingFormsFilesFontsTest") {

    it("covers NjsFontLoaderBridge WOFF/OTF/TTF/EOT format detection, DataURL/local/array views, listeners, delete/clear, and load()", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave6DomFormsRuntime(jsErrors)
        try {
            runtime.loadHtml("<!DOCTYPE html><html><head></head><body>fonts</body></html>", "https://w6-fonts.test/")
            val ctx = runtime.pluginContext
            val woffBytes = byteArrayOf(0x77, 0x4F, 0x46, 0x46, 0x00, 0x01, 0x00, 0x00)
            val otfBytes = byteArrayOf(0x4F, 0x54, 0x54, 0x4F, 0x00, 0x01, 0x00, 0x00)
            val trueTtf = byteArrayOf(0x74, 0x72, 0x75, 0x65, 0x00, 0x01, 0x00, 0x00)
            val typ1Ttf = byteArrayOf(0x74, 0x79, 0x70, 0x31, 0x00, 0x01, 0x00, 0x00)
            val eotBytes = ByteArray(36).also { it[34] = 0x4C; it[35] = 0x50 }

            val bridge = NjsFontLoaderBridge(
                jsGlobal = ctx.jsGlobal,
                engine = ctx.engine,
                scheduler = null,
                windowObj = ctx.windowObj,
                resourceFetcher = { url, _ ->
                    when {
                        url.endsWith("throw.woff2") -> throw IllegalStateException("fetch-boom")
                        url.endsWith("ok.otf") -> WebResourceResult(url, 200, "OK", "font/otf", bytes = otfBytes)
                        else -> WebResourceResult(url, 404, "Not Found", "text/plain")
                    }
                }
            )
            bridge.install()

            expect(bridge.detectFontFormat(woffBytes)).toEqual(NjsFontLoaderBridge.FontFormat.WOFF)
            expect(bridge.detectFontFormat(otfBytes)).toEqual(NjsFontLoaderBridge.FontFormat.OTF)
            expect(bridge.detectFontFormat(trueTtf)).toEqual(NjsFontLoaderBridge.FontFormat.TTF)
            expect(bridge.detectFontFormat(typ1Ttf)).toEqual(NjsFontLoaderBridge.FontFormat.TTF)
            expect(bridge.detectFontFormat(eotBytes)).toEqual(NjsFontLoaderBridge.FontFormat.EOT)
            expect(bridge.detectFontFormat(byteArrayOf(), "a.woff2?v=1", null)).toEqual(NjsFontLoaderBridge.FontFormat.WOFF2)
            expect(bridge.detectFontFormat(byteArrayOf(), "a.woff", null)).toEqual(NjsFontLoaderBridge.FontFormat.WOFF)
            expect(bridge.detectFontFormat(byteArrayOf(), "a.otf", null)).toEqual(NjsFontLoaderBridge.FontFormat.OTF)
            expect(bridge.detectFontFormat(byteArrayOf(), "a.ttf", null)).toEqual(NjsFontLoaderBridge.FontFormat.TTF)
            expect(bridge.detectFontFormat(byteArrayOf(), "a.eot", null)).toEqual(NjsFontLoaderBridge.FontFormat.EOT)
            expect(bridge.detectFontFormat(byteArrayOf(), null, "font/woff2")).toEqual(NjsFontLoaderBridge.FontFormat.WOFF2)
            expect(bridge.detectFontFormat(byteArrayOf(), null, "application/octet-stream")).toEqual(NjsFontLoaderBridge.FontFormat.UNKNOWN)

            // CSS @font-face descriptors
            val regCount = bridge.registerCssFontFaceRules(
                """
                @font-face {
                    font-family: "W6Face";
                    src: url("ok.otf");
                    font-stretch: condensed;
                    unicode-range: U+00-7F;
                    font-variant: small-caps;
                    font-feature-settings: "liga" 1;
                    font-display: swap;
                }
                """.trimIndent(),
                "https://w6-fonts.test/"
            )
            expect(regCount).toEqual(1)

            // Data URL base64 encoding for OTF (OTTO\0\1\0\0 -> T1RUTwABAAA=)
            runtime.evaluateJavaScript(
                """
                (function() {
                    window.__fOut = { events: [] };
                    var illegalErr = '';
                    try { new FontFaceSet(); } catch (e) { illegalErr = e.name; }

                    var i8 = new Int8Array([0x77, 0x4F, 0x46, 0x46, 0, 1, 0, 0]);
                    var fBin = new FontFace('W6Bin', i8, {});
                    fBin.family = 'W6BinRenamed';
                    fBin.style = 'italic';
                    fBin.weight = '700';
                    fBin.stretch = 'expanded';
                    fBin.unicodeRange = 'U+00-FF';
                    fBin.variant = 'normal';
                    fBin.featureSettings = '"kern" 1';
                    fBin.display = 'fallback';

                    var u16 = new Uint16Array([0x4F54, 0x544F, 1, 0]);
                    var fU16 = new FontFace('W6U16', u16, {});

                    var dataFace = new FontFace('W6Data', 'url("data:font/otf;base64,T1RUTwABAAA=")', {});
                    var badDataFace = new FontFace('W6BadData', 'url("data:font/otf;base64,")', {});
                    var localFace = new FontFace('W6Local', 'local("Arial")', {});
                    var throwFace = new FontFace('W6Throw', 'url("https://w6-fonts.test/throw.woff2")', {});

                    var listener = function(e) { window.__fOut.events.push('L:' + e.type); };
                    document.fonts.onloading = function(e) { window.__fOut.events.push('P:' + e.type); };
                    document.fonts.addEventListener('loadingdone', listener);
                    document.fonts.addEventListener('loadingerror', listener);

                    document.fonts.add(fBin);
                    document.fonts.add(fU16);
                    document.fonts.add(dataFace);
                    document.fonts.add(localFace);

                    var deleted = document.fonts.delete(fU16);
                    var notDeleted = document.fonts.delete({});

                    var badResSaved = '';
                    dataFace.load().then(function() {
                        return document.fonts.load('bold 16px W6Face');
                    }).then(function(loadedList) {
                        return document.fonts.load('14px UnknownFam');
                    }).then(function(emptyList) {
                        return badDataFace.load().catch(function() { return 'bad-data-err'; });
                    }).then(function(badRes) {
                        badResSaved = badRes;
                        return throwFace.load().catch(function() { return 'throw-err'; });
                    }).then(function(throwRes) {
                        document.fonts.removeEventListener('loadingdone', listener);
                        document.fonts.clear();
                        window.__fOut.summary = [
                            illegalErr, fBin.family, fBin.weight, deleted, notDeleted,
                            dataFace.status, badResSaved, throwRes, document.fonts.size,
                            window.__fOut.events.length > 0
                        ].join('|');
                    });
                })()
                """.trimIndent()
            )
            runtime.stepPeriodicTick(16f)
            expect(runtime.evaluateJavaScript("window.__fOut.summary").second)
                .toEqual("TypeError|w6binrenamed|700|true|false|loaded|bad-data-err|throw-err|0|true")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers WebFileListBuilder File/Blob constructors, slice, payload builder, isFileList/unwrapFileList, and chooser guard", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave6DomFormsRuntime(jsErrors)
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body><input id='fi' type='file'></body></html>", "https://w6-files.test/")
            val jsGlobal = runtime.pluginContext.jsGlobal
            WebFileListBuilder.installConstructors(jsGlobal)

            // handleHostFileChooserRequest with non-open command and inactive UI loop
            expect(WebFileListBuilder.handleHostFileChooserRequest("other", null)).toBeNull()
            val closedChooser = WebFileListBuilder.handleHostFileChooserRequest(
                WebFileListBuilder.CMD_OPEN,
                BinaryValue.ofObject(mapOf("accept" to BinaryValue.ofString(".png,image/jpeg,txt"), "multiple" to BinaryValue.ofBoolean(true)))
            )
            expect(closedChooser?.arrayElements?.size).toEqual(0)

            // createFileObject, createFileListFromPayload, isFileList, unwrapFileList
            val f1 = WebFileListBuilder.createFileObject(jsGlobal, "hello.txt", "abcdef".encodeToByteArray(), "text/plain", 1234.0, "dir/hello.txt")
            val flFromFiles = WebFileListBuilder.createFileListFromFiles(jsGlobal, listOf(f1))
            expect(WebFileListBuilder.isFileList(flFromFiles)).toBe(true)
            expect(WebFileListBuilder.isFileList(null)).toBe(false)
            expect(WebFileListBuilder.unwrapFileList(flFromFiles).size).toEqual(1)
            expect(WebFileListBuilder.unwrapFileList(null).size).toEqual(0)

            val payload = BinaryValue.ofObject(
                mapOf(
                    "files" to BinaryValue.ofArray(
                        listOf(
                            BinaryValue.ofObject(
                                mapOf(
                                    "name" to BinaryValue.ofString("p.bin"),
                                    "mimeType" to BinaryValue.ofString("application/octet-stream"),
                                    "bytes" to BinaryValue.ofBytes(byteArrayOf(1, 2, 3, 4)),
                                    "lastModified" to BinaryValue.ofDouble(999.0),
                                    "webkitRelativePath" to BinaryValue.ofString("sub/p.bin")
                                )
                            ),
                            BinaryValue.ofString("ignored-non-object")
                        )
                    )
                )
            )
            val flPayload = WebFileListBuilder.createFileListFromPayload(jsGlobal, payload)
            expect(WebFileListBuilder.unwrapFileList(flPayload).size).toEqual(1)

            jsGlobal.set("__w6Fl", flPayload)
            val (_, jsOut) = runtime.evaluateJavaScript(
                """
                (function() {
                    var errMsg = '';
                    try { new File(['a']); } catch (e) { errMsg = e.name; }
                    try { new FileList(); } catch (e) { errMsg += '|' + e.name; }

                    var file = new File(['hello world'], 'greet.txt', { type: 'TEXT/PLAIN', lastModified: 42, webkitRelativePath: 'rel/greet.txt' });
                    var fSlice = file.slice(0, 5, 'text/csv');
                    var blob = new Blob(['0123456789'], { type: 'TEXT/HTML' });
                    var bSlice = blob.slice(-4, -1, 'text/plain');

                    var fi = document.getElementById('fi');
                    fi.files = window.__w6Fl;

                    window.__fAsync = '';
                    fSlice.text().then(function(t) {
                        return bSlice.text().then(function(bt) {
                            return file.arrayBuffer().then(function(ab) {
                                window.__fAsync = t + '|' + bt + '|' + ab.byteLength;
                            });
                        });
                    });

                    return [
                        errMsg, file.name, file.type, file.lastModified, file.webkitRelativePath,
                        fSlice.size, fSlice.type, bSlice.size, bSlice.type,
                        window.__w6Fl.length, window.__w6Fl.item(0).name, fi.files.length
                    ].join('|');
                })()
                """.trimIndent()
            )
            runtime.stepPeriodicTick(16f)
            expect(jsOut).toEqual("TypeError|TypeError|greet.txt|text/plain|42|rel/greet.txt|5|text/csv|3|text/plain|1|p.bin|1")
            expect(runtime.evaluateJavaScript("window.__fAsync").second).toEqual("hello|678|11")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers WebFormInputValidator & NjsFormControlsBridge temporal/range/selection/validity, RadioNodeList, optgroup disabled, and dialog", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave6DomFormsRuntime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body>
                    <form id="frm">
                        <input id="n1" name="n1" type="number" min="0" max="10" step="2" value="3">
                        <input id="r1" type="range" min="10" max="20" value="99">
                        <input id="d1" type="date" value="2025-05-15">
                        <input id="m1" type="month" value="2025-05">
                        <input id="w1" type="week" value="2025-W20">
                        <input id="t1" type="time" value="12:30:00">
                        <input id="dt1" type="datetime-local" value="2025-05-15T12:30">
                        <input id="cb1" type="checkbox" required>
                        <input id="rad1" name="rg" type="radio" required>
                        <input id="rad2" name="rg" type="radio">
                        <input id="fi1" type="file" required>
                        <select id="selM" multiple required><option id="oA">A</option></select>
                        <optgroup id="og" disabled><option id="oDis">D</option></optgroup>
                        <button id="btn" type="submit" formenctype="text/plain" formmethod="post" formaction="submit.php">Go</button>
                        <output id="outEl">0</output>
                        <fieldset id="fs"></fieldset>
                    </form>
                    <dialog id="dlg">hi</dialog>
                </body></html>
                """.trimIndent(),
                "https://w6-forms.test/app/"
            )
            val doc = runtime.engine.document
            val n1 = doc.getElementById("n1")!!
            val d1 = doc.getElementById("d1")!!
            val m1 = doc.getElementById("m1")!!
            val w1 = doc.getElementById("w1")!!
            val t1 = doc.getElementById("t1")!!
            val dt1 = doc.getElementById("dt1")!!
            val outEl = doc.getElementById("outEl")!!
            val fs = doc.getElementById("fs")!!

            expect(WebFormInputValidator.resolveInputType(outEl)).toEqual("output")
            expect(WebFormInputValidator.resolveInputType(fs)).toEqual("fieldset")

            // Temporal valueAsNumber & stepUp/stepDown
            expect(WebFormInputValidator.valueAsNumber(d1).isNaN()).toBe(false)
            expect(WebFormInputValidator.valueAsNumber(m1).isNaN()).toBe(false)
            expect(WebFormInputValidator.valueAsNumber(w1).isNaN()).toBe(false)
            expect(WebFormInputValidator.valueAsNumber(t1).isNaN()).toBe(false)
            expect(WebFormInputValidator.valueAsNumber(dt1).isNaN()).toBe(false)
            WebFormInputValidator.setValueAsDateEpochMs(m1, 1735689600000L)
            WebFormInputValidator.setValueAsDateEpochMs(w1, 1735689600000L)
            WebFormInputValidator.setValueAsDateEpochMs(t1, 45000000L)
            WebFormInputValidator.setValueAsNumber(n1, Double.NaN)
            expect(WebFormInputValidator.getValue(n1)).toEqual("")

            // Unsnapped stepUp / stepDown on number
            WebFormInputValidator.setValue(n1, "3")
            WebFormInputValidator.stepUp(n1, 1)
            expect(WebFormInputValidator.getValue(n1)).toEqual("4")
            WebFormInputValidator.setValue(n1, "3")
            WebFormInputValidator.stepDown(n1, 1)
            expect(WebFormInputValidator.getValue(n1)).toEqual("2")

            // resetFormControl sync reset
            n1.resetFormControl()
            expect(WebFormInputValidator.getValue(n1)).toEqual("3")

            // willValidate == false with customValidity
            WebFormInputValidator.setCustomValidity(outEl, "custom-msg")
            expect(WebFormInputValidator.evaluateValidity(outEl).valid).toBe(false)

            val (_, jsOut) = runtime.evaluateJavaScript(
                """
                (function() {
                    var frm = document.getElementById('frm');
                    var n1 = document.getElementById('n1');
                    n1.defaultValue = '7';
                    var oDis = document.getElementById('oDis');
                    var btn = document.getElementById('btn');
                    var dlg = document.getElementById('dlg');
                    dlg.open = true;
                    var dlgWasOpen = dlg.open;
                    dlg.open = false;

                    var cb1 = document.getElementById('cb1');
                    var fi1 = document.getElementById('fi1');
                    var selM = document.getElementById('selM');

                    var infErr = '';
                    try { n1.valueAsNumber = Infinity; } catch (e) { infErr = e.name; }

                    return [
                        n1.defaultValue,
                        oDis.disabled,
                        frm.elements.length > 5,
                        frm.elements[0].id,
                        frm.elements['rg'].length,
                        dlgWasOpen,
                        dlg.open,
                        btn.formEnctype,
                        btn.formMethod,
                        btn.formAction,
                        cb1.validity.valueMissing,
                        fi1.validity.valueMissing,
                        selM.validity.valueMissing,
                        infErr
                    ].join('|');
                })()
                """.trimIndent()
            )
            expect(jsOut).toEqual("7|true|true|n1|2|true|false|text/plain|post|https://w6-forms.test/app/submit.php|true|true|true|TypeError")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsDomNodeRegistry and NjsEditingAndSelectionBridge range boundaries, partial extraction, execCommand lists, and element metadata", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave6DomFormsRuntime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head><link id="lnk" rel="stylesheet" href="app.css"></head>
                <body>
                    <div id="host" contenteditable="true"><p id="p1">alpha <b>beta</b> gamma</p><p id="p2">delta</p></div>
                    <div id="domBox" accesskey="k" onclick="window.__clicked = (window.__clicked || 0) + 1;"><span>mid</span></div>
                </body>
                </html>
                """.trimIndent(),
                "https://w6-dom.test/sub/page.html"
            )
            val (_, out) = runtime.evaluateJavaScript(
                """
                (function() {
                    document.title = 'W6Title';
                    var lnk = document.getElementById('lnk');
                    var hrefBefore = lnk.href;
                    lnk.href = 'next.css';
                    var relVal = lnk.rel;

                    var box = document.getElementById('domBox');
                    var akLabel = box.accessKeyLabel;
                    box.click();
                    var span = box.firstChild;
                    var insBefore = document.createElement('i');
                    var insAfter = document.createElement('u');
                    span.insertAdjacentElement('beforebegin', insBefore);
                    span.insertAdjacentElement('afterend', insAfter);
                    var repl = document.createElement('em');
                    box.replaceChild(repl, insAfter);

                    // Selection & Range boundary + multi-node extract/clone/delete + surroundContents InvalidStateError
                    var host = document.getElementById('host');
                    var p1 = document.getElementById('p1');
                    var p2 = document.getElementById('p2');
                    var r = document.createRange();
                    r.setStartBefore(p1.firstChild);
                    r.setStartAfter(p1.firstChild);
                    r.setEndBefore(p2.firstChild);
                    r.setEndAfter(p2.firstChild);
                    r.setStart(p1.firstChild, 1);
                    r.setEnd(p2.firstChild, 2);

                    var invalidSurround = '';
                    try { r.surroundContents(document.createElement('div')); } catch (e) { invalidSurround = e.name; }

                    var cloned = r.cloneContents();
                    var extracted = r.extractContents();
                    var rDel = document.createRange();
                    rDel.selectNodeContents(host);
                    rDel.setStart(p1, 0);
                    rDel.setEnd(p2, 0);
                    rDel.deleteContents();

                    var sel = window.getSelection();
                    sel.collapse(p1, 0);
                    host.focus();
                    var qAll = document.queryCommandEnabled('selectAll');
                    var qCopy = document.queryCommandEnabled('copy');
                    var qBold = document.queryCommandEnabled('bold');
                    var qBad = document.queryCommandEnabled('nope');
                    document.execCommand('insertOrderedList');
                    sel.collapse();

                    return [
                        document.title,
                        document.URL,
                        document.documentURI,
                        hrefBefore,
                        lnk.href,
                        relVal,
                        akLabel.indexOf('K') >= 0,
                        window.__clicked,
                        box.children.length,
                        invalidSurround,
                        cloned.childNodes.length >= 1,
                        extracted.childNodes.length >= 1,
                        qAll, qCopy, qBold, qBad,
                        host.innerHTML.indexOf('<ol>') >= 0
                    ].join('|');
                })()
                """.trimIndent()
            )
            expect(out).toEqual("W6Title|https://w6-dom.test/sub/page.html|https://w6-dom.test/sub/page.html|https://w6-dom.test/sub/app.css|https://w6-dom.test/sub/next.css|stylesheet|true|1|3|InvalidStateError|true|true|true|true|true|false|true")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }
}
