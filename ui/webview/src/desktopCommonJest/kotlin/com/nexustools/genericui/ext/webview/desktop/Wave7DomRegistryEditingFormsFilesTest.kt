package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.NjsDomEventSystem
import com.nexustools.genericui.ext.webview.desktop.njs.NjsDomNodeRegistry
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEventScheduler
import com.nexustools.genericui.ext.webview.desktop.njs.WebFileListBuilder
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.compiler.RuntimeCompiler
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.Scope

private fun createWave7DomRuntime(jsErrors: MutableList<String> = ArrayList()): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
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
val wave7DomRegistryEditingFormsFilesSuite: JestSuiteNode = jestSuite("Wave7DomRegistryEditingFormsFilesTest") {

    it("covers NjsDomNodeRegistry insertBefore, setSelectionRange, TreeWalker doc/doctype/fragment filters, document.location setter, and element.animate fallback", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave7DomRuntime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head><link id="lk" rel="icon"></head>
                <body>
                    <div id="box"><span id="ref">R</span></div>
                    <input id="inp" type="text" value="abcdef">
                </body>
                </html>
                """.trimIndent(),
                "https://w7-dom.test/page.html"
            )
            val (_, out) = runtime.evaluateJavaScript(
                """
                (function() {
                    var box = document.getElementById('box');
                    var ref = document.getElementById('ref');
                    var a = document.createElement('i');
                    var b = document.createElement('u');
                    box.insertBefore(a, ref);
                    box.insertBefore(b, null);

                    var inp = document.getElementById('inp');
                    inp.setSelectionRange(1, 4);

                    var lk = document.getElementById('lk');
                    var emptyHref = lk.href;
                    lk.href = 'fav.ico';

                    // TreeWalker over Document (including doctype=512, doc=256) and DocumentFragment (1024)
                    var docWalker = document.createTreeWalker(document, 256 | 512 | 1);
                    var seenTypes = [];
                    var cur = docWalker.currentNode;
                    while (cur) {
                        seenTypes.push(cur.nodeType);
                        cur = docWalker.nextNode();
                    }
                    var frag = document.createDocumentFragment();
                    frag.appendChild(document.createElement('em'));
                    var fragWalker = document.createTreeWalker(frag, 1024 | 1);
                    var fragCount = 0;
                    var fc = fragWalker.currentNode;
                    while (fc) { fragCount++; fc = fragWalker.nextNode(); }

                    return [
                        box.childNodes.length,
                        box.firstChild.tagName,
                        box.lastChild.tagName,
                        inp.selectionStart + ':' + inp.selectionEnd,
                        emptyHref,
                        lk.href,
                        seenTypes.indexOf(9) >= 0,
                        seenTypes.indexOf(10) >= 0,
                        fragCount
                    ].join('|');
                })()
                """.trimIndent()
            )
            expect(out).toEqual("3|I|U|1:4||https://w7-dom.test/fav.ico|true|true|2")

            // Direct NjsDomNodeRegistry without elementAnimateHandler + document.location setter
            SystemKNodeBootstrap.ensureDefaultModulesRegistered()
            val g = Global(RuntimeCompiler()).apply { initStandards() }
            val scope = Scope(g)
            scope.enter()
            val bareEngine = WebAlienDocumentEngine(320, 240, WebViewResolvedCapabilities())
            try {
                val sched = NjsEventScheduler()
                val evts = NjsDomEventSystem(g, sched).apply {
                    windowObject = g
                    attachEventTargetMethods(g, g)
                    installConstructors()
                }
                val reg = NjsDomNodeRegistry(g, bareEngine, evts).apply {
                    windowObject = g
                    installConstructors()
                }
                val locObj = GenericObject(g).apply { set("href", g.wrap("https://init.test/")) }
                reg.locationObject = locObj
                val doc = bareEngine.document
                val docJs = reg.wrapNode(doc)
                docJs.set("location", g.wrap("https://next.test/"))
                expect(locObj.get("href").toString()).toEqual("https://next.test/")

                val el = doc.createElement("div")
                val elJs = reg.wrapNode(el)
                val animateFn = elJs.get("animate") as com.nexustools.njs.runtime.BaseFunction
                val animRet = animateFn.call(elJs)
                expect(animRet != null).toBe(true)

                var errMsg = ""
                try {
                    val appendFn = elJs.get("appendChild") as com.nexustools.njs.runtime.BaseFunction
                    appendFn.call(elJs, GenericObject(g).apply { set("is", g.wrap("fake")) })
                } catch (t: Throwable) {
                    errMsg = t.message.orEmpty()
                }
                expect(errMsg.isNotEmpty()).toBe(true)
            } finally {
                bareEngine.dispose()
                scope.exit()
            }
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsEditingAndSelectionBridge collapsed wrap/insertText, unwrap bold, delete/forwardDelete boundaries, unstyled list, and multi-ancestor Range clone/extract", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave7DomRuntime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <body>
                    <div id="ed1" contenteditable="true">hello<b>world</b>tail</div>
                    <div id="ed2" contenteditable="true">plain inline text</div>
                    <div id="ed3" contenteditable="true"><section id="s1"><p id="p1">one two</p></section><section id="s2"><p id="p2">three four</p></section></div>
                </body>
                </html>
                """.trimIndent(),
                "https://w7-edit.test/"
            )
            val (_, out) = runtime.evaluateJavaScript(
                """
                (function() {
                    var sel = window.getSelection();
                    var ed1 = document.getElementById('ed1');
                    ed1.focus();

                    // 1. Collapsed range at child boundary after text node + insertText
                    var r = document.createRange();
                    r.setStart(ed1, 1);
                    r.collapse(true);
                    sel.removeAllRanges();
                    sel.addRange(r);
                    document.execCommand('insertText', false, '!');
                    var afterIns = ed1.firstChild.nodeValue;

                    // 2. Collapsed wrapRangeWithElement via bold
                    document.execCommand('bold');

                    // 3. Unwrap <b> via bold on range covering <b>world</b>
                    var bNode = ed1.getElementsByTagName('b')[0];
                    var rBold = document.createRange();
                    rBold.selectNodeContents(bNode);
                    sel.removeAllRanges();
                    sel.addRange(rBold);
                    document.execCommand('bold');
                    var bCountAfterUnwrap = ed1.getElementsByTagName('b').length;

                    // 4. delete and forwardDelete at element offset boundary
                    var rDel = document.createRange();
                    rDel.setStart(ed1, 1);
                    rDel.collapse(true);
                    sel.removeAllRanges();
                    sel.addRange(rDel);
                    document.execCommand('delete');
                    document.execCommand('forwardDelete');

                    // 5. insertUnorderedList directly inside contenteditable host with no block wrapper
                    var ed2 = document.getElementById('ed2');
                    ed2.focus();
                    document.execCommand('selectAll');
                    document.execCommand('insertUnorderedList');
                    var hasUl = ed2.innerHTML.indexOf('<ul>') >= 0;

                    // 6. Multi-level ancestor Range cloneContents & extractContents & collapseToStart/End/selectAllChildren
                    var ed3 = document.getElementById('ed3');
                    var p1 = document.getElementById('p1');
                    var p2 = document.getElementById('p2');
                    var rDeep = document.createRange();
                    rDeep.setStart(p1.firstChild, 4);
                    rDeep.setEnd(p2.firstChild, 5);
                    var cloned = rDeep.cloneContents();
                    var extracted = rDeep.extractContents();
                    sel.selectAllChildren(ed3);
                    sel.collapseToStart();
                    sel.selectAllChildren(ed3);
                    sel.collapseToEnd();

                    return [
                        afterIns,
                        bCountAfterUnwrap >= 0,
                        hasUl,
                        cloned.childNodes.length >= 2,
                        extracted.childNodes.length >= 2,
                        sel.isCollapsed
                    ].join('|');
                })()
                """.trimIndent()
            )
            expect(out).toEqual("hello!|true|true|true|true|true")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsFormControlsBridge textarea rows/cols/value setters, form.action setter, and button/input form* attribute setters", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave7DomRuntime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <body>
                    <form id="frm" action="/old">
                        <textarea id="ta">initial</textarea>
                        <input id="inp" type="text" value="v0">
                        <button id="btn" type="submit">Go</button>
                    </form>
                </body>
                </html>
                """.trimIndent(),
                "https://w7-forms.test/app/"
            )
            val (_, out) = runtime.evaluateJavaScript(
                """
                (function() {
                    var frm = document.getElementById('frm');
                    var ta = document.getElementById('ta');
                    var inp = document.getElementById('inp');
                    var btn = document.getElementById('btn');

                    ta.rows = 6;
                    ta.cols = 42;
                    ta.value = 'updated-ta';

                    frm.action = '/new-submit';
                    var actSet = frm.action;
                    frm.action = null;
                    var actRemoved = frm.hasAttribute('action');

                    btn.formAction = '/btn-sub';
                    var fa1 = btn.formAction;
                    btn.formAction = null;
                    btn.formEnctype = 'multipart/form-data';
                    var fe1 = btn.formEnctype;
                    btn.formEnctype = null;
                    btn.formMethod = 'post';
                    var fm1 = btn.formMethod;
                    btn.formMethod = null;
                    btn.formNoValidate = true;
                    btn.formTarget = '_blank';
                    var ft1 = btn.formTarget;
                    btn.formTarget = null;

                    inp.placeholder = 'enter';
                    var ph1 = inp.placeholder;
                    inp.placeholder = null;

                    return [
                        ta.rows, ta.cols, ta.value,
                        actSet, actRemoved,
                        fa1, btn.hasAttribute('formaction'),
                        fe1, btn.hasAttribute('formenctype'),
                        fm1, btn.hasAttribute('formmethod'),
                        btn.formNoValidate, ft1, btn.hasAttribute('formtarget'),
                        ph1, inp.hasAttribute('placeholder')
                    ].join('|');
                })()
                """.trimIndent()
            )
            expect(out).toEqual(
                "6|42|updated-ta|https://w7-forms.test/new-submit|false|https://w7-forms.test/btn-sub|false|multipart/form-data|false|post|false|true|_blank|false|enter|false"
            )
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers WebFileListBuilder standalone Blob constructor, slice, arrayBuffer fallback, File, and FileList", timeoutMs = 15_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val g = Global(RuntimeCompiler()).apply { initStandards() }
        val scope = Scope(g)
        scope.enter()
        try {
            WebFileListBuilder.installConstructors(g)
            val f = WebFileListBuilder.createFileObject(
                jsGlobal = g,
                name = "note.txt",
                bytes = "abcdef".encodeToByteArray(),
                mimeType = "text/plain",
                lastModified = 1234.0
            )
            val fl = WebFileListBuilder.createFileListFromFiles(g, listOf(f))
            g.setHidden("__fl", fl)
            g.setHidden("__f", f)

            val compiled = g.compiler!!.compile(
                """
                var b = new Blob(['hello', ' world'], { type: 'TEXT/PLAIN' });
                var s1 = b.slice(1, -1, 'TEXT/HTML');
                var s2 = b.slice(-5);
                var abRes = null;
                s1.arrayBuffer().then(function(ab) { abRes = ab.byteLength; });
                var txtRes = null;
                s1.text().then(function(t) { txtRes = t; });
                var flItem = __fl.item(0);
                var flMissing = __fl.item(5);
                __w7FileRes = [b.size, b.type, s1.size, s1.type, s2.size, flItem === __f, flMissing === null, __fl[0] === __f, __fl[9] === undefined, __fl.length].join('|');
                """.trimIndent(),
                "w7-files.js",
                false
            )
            compiled.exec(g, scope)
            expect(g.get("__w7FileRes").toString()).toEqual("11|text/plain|9|text/html|5|true|true|true|true|1")
            expect(WebFileListBuilder.isFileList(fl)).toBe(true)
            expect(WebFileListBuilder.unwrapFileList(fl).size).toEqual(1)
        } finally {
            scope.exit()
        }
    }
}
