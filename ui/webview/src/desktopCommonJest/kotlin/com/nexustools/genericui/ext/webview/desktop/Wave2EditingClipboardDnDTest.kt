package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewHostClipboard
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.NjsBomApisBridge
import com.nexustools.genericui.ext.webview.desktop.njs.NjsClipboardAndDnDBridge
import com.nexustools.genericui.ext.webview.desktop.njs.NjsCssomAndGeometryBridge
import com.nexustools.genericui.ext.webview.desktop.njs.NjsDomEventSystem
import com.nexustools.genericui.ext.webview.desktop.njs.NjsDomNodeRegistry
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEditingAndSelectionBridge
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEs6Polyfills
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEs6Preprocessor
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEventScheduler
import com.nexustools.genericui.ext.webview.desktop.njs.NjsNetworkAndHostBridge
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.compiler.RuntimeCompiler
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.Scope
import com.nexustools.njs.runtime.Undefined

private class Wave2TestRig {
    val jsErrors = ArrayList<String>()
    val ipcCalls = ArrayList<Pair<String, String>>()
    val global: Global
    val scheduler = NjsEventScheduler()
    val events: NjsDomEventSystem
    val engine = WebAlienDocumentEngine(800, 600, WebViewResolvedCapabilities())
    val registry: NjsDomNodeRegistry
    val cssom: NjsCssomAndGeometryBridge
    val bom: NjsBomApisBridge
    val network: NjsNetworkAndHostBridge
    val editing: NjsEditingAndSelectionBridge
    val clipboard: NjsClipboardAndDnDBridge
    private var clipboardFallbackText: String? = null
    private var scope: Scope

    init {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val cache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
        NjsPlatformCompilerBootstrap.ensureInitialized(cache)
        global = Global(RuntimeCompiler(cache)).apply { initStandards() }
        scope = Scope(global)
        val windowObj: GenericObject = global
        for (alias in listOf("window", "self", "globalThis", "top", "parent")) {
            windowObj.setHidden(alias, windowObj)
        }

        scheduler.onError = { t -> jsErrors.add(t.message ?: t::class.simpleName ?: "SchedulerError") }
        NjsEs6Polyfills.install(global, scheduler)
        events = NjsDomEventSystem(global, scheduler).apply {
            windowObject = windowObj
            attachEventTargetMethods(windowObj, windowObj)
            installConstructors()
        }
        registry = NjsDomNodeRegistry(global, engine, events).apply {
            windowObject = windowObj
            installConstructors()
        }
        cssom = NjsCssomAndGeometryBridge(global, engine, registry, events, windowObj).apply { install() }
        bom = NjsBomApisBridge(
            jsGlobal = global,
            engine = engine,
            scheduler = scheduler,
            events = events,
            registry = registry,
            windowObj = windowObj,
            userAgentOverride = null,
            onNavigateRequest = {},
            onReloadRequest = {},
            onConsoleLog = { _, _ -> }
        ).apply { install() }
        network = NjsNetworkAndHostBridge(
            jsGlobal = global,
            engine = engine,
            scheduler = scheduler,
            events = events,
            registry = registry,
            bomBridge = bom,
            windowObj = windowObj,
            onConsoleLog = { _, _ -> },
            onPostMessageToHost = {},
            onHostBridgeCall = { _, _ -> "{}" }
        ).apply { install() }
        editing = NjsEditingAndSelectionBridge(
            jsGlobal = global,
            engine = engine,
            registry = registry,
            events = events,
            scheduler = scheduler,
            windowObj = windowObj
        ).apply { install() }
        clipboard = NjsClipboardAndDnDBridge(
            jsGlobal = global,
            engine = engine,
            registry = registry,
            events = events,
            scheduler = scheduler,
            windowObj = windowObj,
            editingBridge = editing,
            onHostPluginRequest = { pluginId, command, payload ->
                ipcCalls.add(pluginId to command)
                if (pluginId == WebViewHostClipboard.PLUGIN_ID) {
                    try {
                        WebViewHostClipboard.handleHostClipboardRequest(command, payload)
                    } catch (_: UnsupportedBackendCapabilityException) {
                        when (command) {
                            WebViewHostClipboard.CMD_WRITE_TEXT -> {
                                clipboardFallbackText = payload?.get("text")?.takeIf { !it.isNull }?.asString() ?: ""
                                BinaryValue.ofObject(linkedMapOf("ok" to BinaryValue.ofBoolean(true)))
                            }
                            WebViewHostClipboard.CMD_READ_TEXT -> {
                                val text = clipboardFallbackText
                                BinaryValue.ofObject(linkedMapOf("text" to (text?.let { BinaryValue.ofString(it) } ?: BinaryValue.Null)))
                            }
                            else -> null
                        }
                    }
                } else {
                    null
                }
            }
        ).apply { install() }
    }

    fun loadHtml(html: String) {
        scheduler.clearAll()
        events.clearAll()
        registry.clearCache()
        cssom.resetStylesheets()
        editing.resetForNewDocument()
        clipboard.resetForNewDocument()

        val doc = WebDomHtmlParser.toWebDomDocument(
            DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
            url = "https://wave2.test/index.html",
            allowStorage = true
        )
        doc.readyState = "complete"
        engine.replaceDocument(doc)
        scope = Scope(global)
        bom.syncForNewDocument(doc.url, resetHistory = true)
        global.setHidden("document", registry.wrapNode(doc))
        engine.ensureLayoutSynced()
    }

    fun eval(js: String): BaseObject {
        val code = NjsEs6Preprocessor.preprocess(js)
        val res = global.compiler?.compile(code, engine.document.url, false)?.exec(global, scope) ?: Undefined
        pump()
        return res
    }

    fun pump() {
        for (i in 0 until 6) {
            scheduler.drainMicrotasks()
            val ran = scheduler.flushReadyTimersAndPump(maxTimers = 64)
            scheduler.drainMicrotasks()
            if (ran == 0) break
        }
        engine.ensureLayoutSynced()
    }

    fun dispose() {
        scheduler.clearAll()
        events.clearAll()
        engine.dispose()
    }
}

@JestSuite
val wave2EditingClipboardDnDSuite: JestSuiteNode = jestSuite("Wave2EditingClipboardDnDTest") {

    it("implements full W3C Range creation, boundaries, clone, extract, delete, insert, surround, and rects", timeoutMs = 30_000L) {
        val rig = Wave2TestRig()
        try {
            rig.loadHtml(
                """
                <!DOCTYPE html>
                <html><body>
                  <div id="box"><p id="p1">Hello <b>world</b>!</p></div>
                </body></html>
                """.trimIndent()
            )
            val result = rig.eval(
                """
                (function() {
                  const p1 = document.getElementById('p1');
                  const r = document.createRange();
                  const constantsOk = Range.START_TO_START === 0 &&
                    Range.START_TO_END === 1 &&
                    Range.END_TO_END === 2 &&
                    Range.END_TO_START === 3 &&
                    (r instanceof Range);

                  const tHello = p1.firstChild;
                  const bEl = p1.querySelector('b');
                  const tWorld = bEl.firstChild;
                  r.setStart(tHello, 3);
                  r.setEnd(tWorld, 3);

                  const beforeText = r.toString();
                  const ancestorOk = r.commonAncestorContainer === p1;
                  const notCollapsed = r.collapsed === false;

                  const cloned = r.cloneContents();
                  const clonedText = cloned.textContent;

                  const r2 = r.cloneRange();
                  const cmpSame = r.compareBoundaryPoints(Range.START_TO_START, r2) === 0;
                  const cmpOrder = r.compareBoundaryPoints(Range.START_TO_END, r2) === 1;

                  const extracted = r.extractContents();
                  const extractedText = extracted.textContent;
                  const afterExtractDom = p1.textContent;
                  const collapsedAfterExtract = r.collapsed === true;

                  const ins = document.createElement('span');
                  ins.textContent = '[X]';
                  r.insertNode(ins);

                  const rWrap = document.createRange();
                  rWrap.selectNode(ins);
                  const mark = document.createElement('mark');
                  rWrap.surroundContents(mark);
                  const surroundedOk = mark.outerHTML === '<mark><span>[X]</span></mark>';

                  const rDel = document.createRange();
                  rDel.selectNode(mark);
                  rDel.deleteContents();
                  const rect = r.getBoundingClientRect();
                  const rects = r.getClientRects();
                  r.detach();

                  return [
                    constantsOk,
                    beforeText === 'lo wor',
                    ancestorOk,
                    notCollapsed,
                    clonedText === 'lo wor',
                    cmpSame,
                    cmpOrder,
                    extractedText === 'lo wor',
                    afterExtractDom === 'Helld!',
                    collapsedAfterExtract,
                    surroundedOk,
                    p1.textContent === 'Helld!',
                    typeof rect.width === 'number' && Array.isArray(rects)
                  ].join('|');
                })();
                """.trimIndent()
            ).toString()
            expect(rig.jsErrors).toEqual(emptyList<String>())
            expect(result).toEqual("true|true|true|true|true|true|true|true|true|true|true|true|true")
        } finally {
            rig.dispose()
        }
    }

    it("implements W3C Selection API, forward/backward extend, and selectionchange events", timeoutMs = 30_000L) {
        val rig = Wave2TestRig()
        try {
            rig.loadHtml(
                """
                <!DOCTYPE html>
                <html><body>
                  <div id="wrap"><span id="s1">Alpha</span> <span id="s2">Beta</span></div>
                </body></html>
                """.trimIndent()
            )
            val result = rig.eval(
                """
                (function() {
                  let changeCount = 0;
                  document.addEventListener('selectionchange', () => { changeCount++; });

                  const sel = window.getSelection();
                  const docSelSame = sel === document.getSelection();
                  const initOk = sel.type === 'None' && sel.rangeCount === 0 && sel.isCollapsed === true;

                  const s1 = document.getElementById('s1');
                  const s2 = document.getElementById('s2');
                  const t1 = s1.firstChild;
                  const t2 = s2.firstChild;

                  const r = document.createRange();
                  r.setStart(t1, 0);
                  r.setEnd(t1, 5);
                  sel.addRange(r);
                  const addedOk = sel.rangeCount === 1 && sel.type === 'Range' && sel.toString() === 'Alpha' && sel.getRangeAt(0) === r;

                  sel.extend(t2, 2);
                  const extendedOk = sel.toString() === 'Alpha Be' && sel.anchorNode === t1 && sel.focusNode === t2 && sel.focusOffset === 2;

                  // Backward selection via setBaseAndExtent
                  sel.setBaseAndExtent(t2, 4, t1, 2);
                  const backwardOk = sel.anchorNode === t2 && sel.anchorOffset === 4 && sel.focusNode === t1 && sel.focusOffset === 2 && sel.toString() === 'pha Beta';

                  const containsS1 = sel.containsNode(s1, true);
                  sel.collapseToStart();
                  const collapsedStartOk = sel.isCollapsed === true && sel.type === 'Caret';

                  sel.selectAllChildren(s2);
                  const selectAllOk = sel.toString() === 'Beta';
                  sel.deleteFromDocument();
                  const deletedOk = s2.textContent === '';

                  sel.removeAllRanges();
                  const clearedOk = sel.rangeCount === 0 && sel.type === 'None';

                  return [
                    docSelSame,
                    initOk,
                    addedOk,
                    extendedOk,
                    backwardOk,
                    containsS1,
                    collapsedStartOk,
                    selectAllOk,
                    deletedOk,
                    clearedOk,
                    changeCount >= 5
                  ].join('|');
                })();
                """.trimIndent()
            ).toString()
            expect(rig.jsErrors).toEqual(emptyList<String>())
            expect(result).toEqual("true|true|true|true|true|true|true|true|true|true|true")
        } finally {
            rig.dispose()
        }
    }

    it("supports contentEditable, designMode, keyboard input events, and undo/redo stack", timeoutMs = 30_000L) {
        val rig = Wave2TestRig()
        try {
            rig.loadHtml(
                """
                <!DOCTYPE html>
                <html><body>
                  <div id="ed" contenteditable="true">Hi</div>
                  <div id="locked" contenteditable="false">NoEdit</div>
                </body></html>
                """.trimIndent()
            )
            rig.eval(
                """
                window.__edLogs = [];
                const ed = document.getElementById('ed');
                ed.addEventListener('beforeinput', (e) => {
                  window.__edLogs.push('before:' + e.inputType + ':' + (e.data || ''));
                  if (e.data === '!') e.preventDefault();
                });
                ed.addEventListener('input', (e) => {
                  window.__edLogs.push('input:' + e.inputType + ':' + (e.data || ''));
                });
                """.trimIndent()
            )
            val ed = rig.engine.document.getElementById("ed")!!
            val locked = rig.engine.document.getElementById("locked")!!

            expect(rig.editing.isElementEditable(ed)).toBe(true)
            expect(rig.editing.isElementEditable(locked)).toBe(false)

            // Focus ed and type " there", blocked "!", Backspace, Enter, "yo"
            rig.engine.document.activeElement = ed
            expect(rig.editing.handleKeyInput(ed, " ", " ", ctrl = false, shift = false, alt = false, meta = false)).toBe(true)
            expect(rig.editing.handleKeyInput(ed, "t", "t", ctrl = false, shift = false, alt = false, meta = false)).toBe(true)
            expect(rig.editing.handleKeyInput(ed, "!", "!", ctrl = false, shift = false, alt = false, meta = false)).toBe(true)
            expect(ed.textContent).toEqual("Hi t")

            // Backspace deletes 't'
            expect(rig.editing.handleKeyInput(ed, "Backspace", "", ctrl = false, shift = false, alt = false, meta = false)).toBe(true)
            expect(ed.textContent).toEqual("Hi ")

            // Undo restores 't', Redo deletes 't' again
            expect(rig.editing.handleKeyInput(ed, "z", "", ctrl = true, shift = false, alt = false, meta = false)).toBe(true)
            expect(ed.textContent).toEqual("Hi t")
            expect(rig.editing.handleKeyInput(ed, "y", "", ctrl = true, shift = false, alt = false, meta = false)).toBe(true)
            expect(ed.textContent).toEqual("Hi ")

            // Enter inserts <br>
            expect(rig.editing.handleKeyInput(ed, "Enter", "", ctrl = false, shift = false, alt = false, meta = false)).toBe(true)
            expect(ed.children.any { it.lowerTagName == "br" }).toBe(true)

            // designMode makes locked element editable too
            rig.eval("document.designMode = 'on';")
            expect(rig.editing.isElementEditable(locked)).toBe(true)
            expect(rig.jsErrors).toEqual(emptyList<String>())
        } finally {
            rig.dispose()
        }
    }

    it("executes document.execCommand and queryCommand* formatting and block operations", timeoutMs = 30_000L) {
        val rig = Wave2TestRig()
        try {
            rig.loadHtml(
                """
                <!DOCTYPE html>
                <html><body>
                  <div id="rich" contenteditable="true">Hello World</div>
                </body></html>
                """.trimIndent()
            )
            val result = rig.eval(
                """
                (function() {
                  const rich = document.getElementById('rich');
                  rich.focus();
                  const supportedOk = document.queryCommandSupported('bold') &&
                    document.queryCommandSupported('insertHTML') &&
                    document.queryCommandSupported('formatBlock') &&
                    !document.queryCommandSupported('nonExistentCommand');
                  const enabledOk = document.queryCommandEnabled('bold') === true &&
                    document.queryCommandIndeterm('bold') === false;

                  // Select "Hello"
                  const sel = window.getSelection();
                  const r = document.createRange();
                  r.setStart(rich.firstChild, 0);
                  r.setEnd(rich.firstChild, 5);
                  sel.removeAllRanges();
                  sel.addRange(r);

                  document.execCommand('bold');
                  const boldOn = document.queryCommandState('bold') === true && rich.querySelector('b') !== null;

                  document.execCommand('italic');
                  const italicOn = document.queryCommandState('italic') === true && rich.querySelector('i') !== null;

                  document.execCommand('foreColor', false, '#ff0000');
                  const colorVal = document.queryCommandValue('foreColor');

                  document.execCommand('createLink', false, 'https://example.com');
                  const linkEl = rich.querySelector('a');
                  const linkOk = linkEl !== null && linkEl.getAttribute('href') === 'https://example.com';

                  document.execCommand('unlink');
                  const unlinkedOk = rich.querySelector('a') === null;

                  document.execCommand('removeFormat');
                  const removedFormatOk = rich.querySelector('b') === null && rich.querySelector('i') === null;

                  document.execCommand('justifyCenter');
                  const centeredOk = document.queryCommandState('justifyCenter') === true;

                  document.execCommand('insertUnorderedList');
                  const ulOk = document.queryCommandState('insertUnorderedList') === true && rich.querySelector('ul > li') !== null;

                  document.execCommand('formatBlock', false, '<h2>');
                  const h2Ok = rich.querySelector('h2') !== null && document.queryCommandValue('formatBlock') === 'h2';

                  document.execCommand('insertText', false, 'Updated');
                  const textOk = rich.textContent.includes('Updated');

                  document.execCommand('undo');
                  const undoOk = !rich.textContent.includes('Updated');

                  return [
                    supportedOk,
                    enabledOk,
                    boldOn,
                    italicOn,
                    colorVal === '#ff0000',
                    linkOk,
                    unlinkedOk,
                    removedFormatOk,
                    centeredOk,
                    ulOk,
                    h2Ok,
                    textOk,
                    undoOk
                  ].join('|');
                })();
                """.trimIndent()
            ).toString()
            expect(rig.jsErrors).toEqual(emptyList<String>())
            expect(result).toEqual("true|true|true|true|true|true|true|true|true|true|true|true|true")
        } finally {
            rig.dispose()
        }
    }

    it("bridges navigator.clipboard IPC, ClipboardItem, ClipboardEvent, and Ctrl+C/X/V", timeoutMs = 30_000L) {
        val rig = Wave2TestRig()
        try {
            // Direct IPC handler verification (native clipboard when available, or honest UnsupportedBackendCapabilityException when headless)
            try {
                val writeReply = WebViewHostClipboard.handleHostClipboardRequest(
                    WebViewHostClipboard.CMD_WRITE_TEXT,
                    BinaryValue.ofObject(mapOf("text" to BinaryValue.ofString("direct-ipc-hello")))
                )
                expect(writeReply?.get("ok")?.asBoolean(false)).toBe(true)
                val readReply = WebViewHostClipboard.handleHostClipboardRequest(WebViewHostClipboard.CMD_READ_TEXT, null)
                expect(readReply?.get("text")?.asString()).toEqual("direct-ipc-hello")
            } catch (unsupported: UnsupportedBackendCapabilityException) {
                expect(unsupported.capability.contains("Clipboard")).toBe(true)
            }

            rig.loadHtml(
                """
                <!DOCTYPE html>
                <html><body>
                  <div id="pad" contenteditable="true">CopyMe</div>
                </body></html>
                """.trimIndent()
            )

            // Async navigator.clipboard + ClipboardItem
            rig.eval(
                """
                window.__clipOut = '';
                const item = new ClipboardItem({ 'text/plain': new Blob(['item-payload'], { type: 'text/plain' }) });
                item.getType('text/plain').then((blob) => blob.text()).then((t) => {
                  window.__itemText = t;
                });
                navigator.clipboard.writeText('ipc-clipboard-text').then(() => {
                  return navigator.clipboard.readText();
                }).then((txt) => {
                  window.__clipOut = txt;
                });
                """.trimIndent()
            )
            expect(rig.eval("window.__itemText").toString()).toEqual("item-payload")
            expect(rig.eval("window.__clipOut").toString()).toEqual("ipc-clipboard-text")
            expect(rig.ipcCalls.any { it.first == WebViewHostClipboard.PLUGIN_ID && it.second == WebViewHostClipboard.CMD_WRITE_TEXT }).toBe(true)
            expect(rig.ipcCalls.any { it.first == WebViewHostClipboard.PLUGIN_ID && it.second == WebViewHostClipboard.CMD_READ_TEXT }).toBe(true)

            // ClipboardEvent + Ctrl+C / Ctrl+X / Ctrl+V
            rig.eval(
                """
                window.__clipEvents = [];
                const pad = document.getElementById('pad');
                pad.focus();
                pad.addEventListener('copy', (e) => {
                  window.__clipEvents.push('copy:' + e.clipboardData.getData('text/plain'));
                });
                pad.addEventListener('cut', (e) => {
                  window.__clipEvents.push('cut:' + e.clipboardData.getData('text/plain'));
                });
                pad.addEventListener('paste', (e) => {
                  window.__clipEvents.push('paste:' + e.clipboardData.getData('text/plain'));
                });
                const sel = window.getSelection();
                sel.selectAllChildren(pad);
                """.trimIndent()
            )
            val pad = rig.engine.document.getElementById("pad")!!
            expect(rig.clipboard.handleKeyShortcut(pad, "c", ctrl = true, shift = false, alt = false, meta = false)).toBe(true)
            expect(rig.clipboard.handleKeyShortcut(pad, "x", ctrl = true, shift = false, alt = false, meta = false)).toBe(true)
            expect(pad.textContent).toEqual("")
            expect(rig.clipboard.handleKeyShortcut(pad, "v", ctrl = true, shift = false, alt = false, meta = false)).toBe(true)
            expect(pad.textContent).toEqual("CopyMe")
            expect(rig.eval("window.__clipEvents.join('|')").toString()).toEqual("copy:CopyMe|cut:CopyMe|paste:CopyMe")
            expect(rig.jsErrors).toEqual(emptyList<String>())
        } finally {
            rig.dispose()
        }
    }

    it("drives HTML5 pointer dragstart, drag, dragenter, dragover, drop, and dragend with DataTransfer", timeoutMs = 30_000L) {
        val rig = Wave2TestRig()
        try {
            rig.loadHtml(
                """
                <!DOCTYPE html>
                <html><body>
                  <div id="src" draggable="true">DragSource</div>
                  <div id="dst">DropZone</div>
                </body></html>
                """.trimIndent()
            )
            rig.eval(
                """
                window.__dndLog = [];
                const src = document.getElementById('src');
                const dst = document.getElementById('dst');

                src.addEventListener('dragstart', (e) => {
                  e.dataTransfer.effectAllowed = 'move';
                  e.dataTransfer.setData('text/plain', 'payload-42');
                  e.dataTransfer.setData('text/custom', 'extra-meta');
                  window.__dndLog.push('dragstart:' + (e instanceof DragEvent));
                });
                src.addEventListener('drag', () => {
                  if (!window.__dndLog.includes('drag')) window.__dndLog.push('drag');
                });
                dst.addEventListener('dragenter', (e) => {
                  window.__dndLog.push('dragenter:' + e.dataTransfer.types.includes('text/plain'));
                });
                dst.addEventListener('dragover', (e) => {
                  e.preventDefault();
                  e.dataTransfer.dropEffect = 'move';
                  if (!window.__dndLog.includes('dragover')) window.__dndLog.push('dragover');
                });
                dst.addEventListener('drop', (e) => {
                  e.preventDefault();
                  window.__dndLog.push('drop:' + e.dataTransfer.getData('text/plain') + ':' + e.dataTransfer.getData('text/custom'));
                });
                src.addEventListener('dragend', (e) => {
                  window.__dndLog.push('dragend:' + e.dataTransfer.dropEffect);
                });
                """.trimIndent()
            )

            val src = rig.engine.document.getElementById("src")!!
            val dst = rig.engine.document.getElementById("dst")!!

            // Pointer down on source
            rig.clipboard.onPointerDown(10.0, 10.0, 0, src)
            // Move 2px (< 4px threshold): must NOT start drag
            expect(rig.clipboard.onPointerMove(12.0, 10.0, 0, src)).toBe(false)
            // Move 10px (>= 4px threshold) over dst
            expect(rig.clipboard.onPointerMove(20.0, 50.0, 0, dst)).toBe(true)
            // Pointer up on dst triggers drop + dragend
            expect(rig.clipboard.onPointerUp(20.0, 50.0, 0, dst)).toBe(true)

            expect(rig.eval("window.__dndLog.join('|')").toString())
                .toEqual("dragstart:true|drag|dragenter:true|dragover|drop:payload-42:extra-meta|dragend:move")
            expect(rig.jsErrors).toEqual(emptyList<String>())
        } finally {
            rig.dispose()
        }
    }
}
