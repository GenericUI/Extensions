package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.NjsBomApisBridge
import com.nexustools.genericui.ext.webview.desktop.njs.WebFileListBuilder
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Uint8ClampedArray
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

private fun createWave6Runtime(
    jsErrors: MutableList<String> = ArrayList(),
    consoleLogs: MutableList<String> = ArrayList(),
    storageEnabled: Boolean = false
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_STORAGE to storageEnabled,
            WebViewCapabilities.FEATURE_CANVAS2D to true,
            WebViewCapabilities.FEATURE_SHADOW_DOM to true
        ),
        userAgentOverride = null,
        onConsoleMessage = { lvl, msg, _, _ -> consoleLogs.add("$lvl:$msg") },
        onJavaScriptError = { jsErrors.add(it) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

private fun pumpWave6UntilDone(runtime: WebViewWorkerRuntime, expr: String, maxRounds: Int = 50) {
    for (i in 0 until maxRounds) {
        runtime.stepPeriodicTick(16f)
        runBlocking { delay(5L) }
        if (runtime.evaluateJavaScript(expr).second == "true") break
    }
}

@JestSuite
val wave6CryptoIdbNetworkBomSuite: JestSuiteNode = jestSuite("Wave6CryptoIdbNetworkBomTest") {

    it("covers NjsWebCryptoBridge Ed25519 SPKI/PKCS8/OKP JWK, RSA SHA-1/384/512 JWK, EC/oct JWK errors, AES-CTR guards, and array-like usages", timeoutMs = 25_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave6Runtime(jsErrors)
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://w6-crypto.test/")
            runtime.evaluateJavaScript(
                """
                (function() {
                    window.__w6c = { done: false };
                    function rejName(p) {
                        return p.then(function() { return 'OK'; }, function(e) { return e && e.name ? e.name : 'ERR'; });
                    }
                    var msg = new TextEncoder().encode('w6-crypto-msg');

                    // Ed25519 SPKI/PKCS8/JWK round-trip + sign/verify
                    crypto.subtle.generateKey({ name: 'Ed25519' }, true, ['sign', 'verify']).then(function(edPair) {
                        return Promise.all([
                            crypto.subtle.exportKey('spki', edPair.publicKey),
                            crypto.subtle.exportKey('pkcs8', edPair.privateKey),
                            crypto.subtle.exportKey('jwk', edPair.publicKey),
                            crypto.subtle.exportKey('jwk', edPair.privateKey)
                        ]).then(function(exp) {
                            return Promise.all([
                                crypto.subtle.importKey('spki', exp[0], 'Ed25519', true, ['verify']),
                                crypto.subtle.importKey('pkcs8', exp[1], 'Ed25519', true, ['sign']),
                                crypto.subtle.importKey('jwk', exp[2], 'Ed25519', true, ['verify']),
                                crypto.subtle.importKey('jwk', exp[3], 'Ed25519', true, ['sign'])
                            ]).then(function(imp) {
                                return crypto.subtle.sign('Ed25519', imp[1], msg).then(function(sig) {
                                    return crypto.subtle.verify('Ed25519', imp[2], sig, msg);
                                });
                            });
                        });
                    }).then(function(edOk) {
                        window.__w6c.edOk = edOk;
                        // RSA SHA-1 / SHA-384 / SHA-512 JWK export + import
                        return Promise.all([
                            crypto.subtle.generateKey({ name: 'RSASSA-PKCS1-v1_5', modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: 'SHA-1' }, true, ['sign', 'verify']),
                            crypto.subtle.generateKey({ name: 'RSASSA-PKCS1-v1_5', modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: 'SHA-384' }, true, ['sign', 'verify']),
                            crypto.subtle.generateKey({ name: 'RSASSA-PKCS1-v1_5', modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: 'SHA-512' }, true, ['sign', 'verify'])
                        ]).then(function(pairs) {
                            return Promise.all([
                                crypto.subtle.exportKey('jwk', pairs[0].publicKey),
                                crypto.subtle.exportKey('jwk', pairs[1].privateKey),
                                crypto.subtle.exportKey('jwk', pairs[2].publicKey)
                            ]).then(function(jwks) {
                                window.__w6c.rsaAlgs = jwks[0].alg + '|' + jwks[1].alg + '|' + jwks[2].alg;
                                return Promise.all([
                                    crypto.subtle.importKey('jwk', jwks[0], { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-1' }, true, ['verify']),
                                    crypto.subtle.importKey('jwk', jwks[1], { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-384' }, true, ['sign'])
                                ]);
                            });
                        });
                    }).then(function() {
                        // Array-like usages + AES-CTR + JWK validation error paths
                        return crypto.subtle.generateKey({ name: 'AES-CTR', length: 128 }, true, { length: 2, 0: 'encrypt', 1: 'decrypt' }).then(function(ctrKey) {
                            return Promise.all([
                                rejName(crypto.subtle.encrypt({ name: 'AES-CTR', counter: new Uint8Array(8), length: 64 }, ctrKey, msg)),
                                rejName(crypto.subtle.encrypt({ name: 'AES-CTR', counter: new Uint8Array(16) }, ctrKey, msg)),
                                rejName(crypto.subtle.encrypt({ name: 'AES-CTR', counter: new Uint8Array(16), length: 0 }, ctrKey, msg)),
                                rejName(crypto.subtle.importKey('jwk', { kty: 'oct' }, 'AES-GCM', true, ['encrypt'])),
                                rejName(crypto.subtle.importKey('jwk', { kty: 'oct', k: '!!!' }, 'AES-GCM', true, ['encrypt'])),
                                rejName(crypto.subtle.importKey('jwk', { kty: 'EC' }, { name: 'ECDSA', namedCurve: 'P-256' }, true, ['verify'])),
                                rejName(crypto.subtle.importKey('jwk', { kty: 'EC', crv: 'P-256', x: 'AA' }, { name: 'ECDSA', namedCurve: 'P-256' }, true, ['verify'])),
                                rejName(crypto.subtle.importKey('jwk', { kty: 'RSA', n: 'AA' }, { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' }, true, ['verify'])),
                                rejName(crypto.subtle.importKey('jwk', { kty: 'RSA', n: 'AA', e: 'AQAB', d: 'AA' }, { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' }, true, ['sign'])),
                                rejName(crypto.subtle.importKey('jwk', { kty: 'OKP', crv: 'X25519', x: 'AA' }, 'Ed25519', true, ['verify'])),
                                rejName(crypto.subtle.importKey('jwk', { kty: 'OKP', crv: 'Ed25519' }, 'Ed25519', true, ['verify']))
                            ]);
                        });
                    }).then(function(errs) {
                        window.__w6c.errs = errs.join('|');
                        window.__w6c.done = true;
                    });
                })();
                """.trimIndent()
            )
            pumpWave6UntilDone(runtime, "window.__w6c.done", maxRounds = 60)
            expect(runtime.evaluateJavaScript("window.__w6c.done").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__w6c.edOk").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__w6c.rsaAlgs").second).toEqual("RS1|RS384|RS512")
            expect(runtime.evaluateJavaScript("window.__w6c.errs").second)
                .toEqual("OperationError|OperationError|OperationError|DataError|DataError|DataError|DataError|DataError|DataError|DataError|DataError")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsIndexedDbBridge upgrade abort, DOMStringList, store.delete, IDBIndex props, cursor props, and cloneJsValue types", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave6Runtime(jsErrors, storageEnabled = false)
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://w6-idb.test/")
            WebFileListBuilder.installConstructors(runtime.pluginContext.jsGlobal)
            runtime.evaluateJavaScript(
                """
                (function() {
                    window.__w6idb = { done: false };
                    // 1. Aborted upgrade transaction -> req.onerror with AbortError
                    var abortReq = indexedDB.open('AbortDb', 1);
                    abortReq.onupgradeneeded = function(e) {
                        var db = e.target.result;
                        db.createObjectStore('tmp');
                        e.target.transaction.abort();
                    };
                    abortReq.onerror = function(e) {
                        e.preventDefault();
                        window.__w6idb.abortErr = abortReq.error ? abortReq.error.name : 'NONE';

                        // 2. Open real DB and test cloneJsValue + delete + DOMStringList + IDBIndex + cursor
                        var req = indexedDB.open('CloneDb', 1);
                        req.onupgradeneeded = function(ev) {
                            var db = ev.target.result;
                            var st = db.createObjectStore('items');
                            st.createIndex('byTag', 'tag', { unique: false, multiEntry: true });
                            window.__w6idb.upStoreNames = ev.target.transaction.objectStoreNames[0] + ':' + ev.target.transaction.objectStoreNames.length;
                        };
                        req.onsuccess = function(ev) {
                            var db = ev.target.result;
                            var tx = db.transaction(['items'], 'readwrite');
                            var st = tx.objectStore('items');
                            var idx = st.index('byTag');
                            window.__w6idb.idxProps = idx.name + ':' + (idx.objectStore === st) + ':' + idx.keyPath + ':' + idx.multiEntry + ':' + idx.unique;
                            var txNamesIter = [...tx.objectStoreNames].join(',');

                            var badDelErr = '';
                            try { st.delete(null); } catch (de) { badDelErr = de.name; }

                            var binKey = new Uint8Array([1, 2, 3]);
                            st.put({
                                tag: ['a', 'b'],
                                d: new Date(1700000000000),
                                u8: new Uint8Array([4, 5]),
                                u8c: new Uint8ClampedArray([6, 255]),
                                f: new File(['abc'], 'f.txt', { type: 'text/plain', lastModified: 7 }),
                                b: new Blob(['xy'], { type: 'text/csv' }),
                                ab: new Uint8Array([9, 8]).buffer,
                                arr: [1, { nested: true }]
                            }, binKey);
                            st.put({ tag: ['del'], v: 2 }, 'k-del');
                            st.delete('k-del');

                            var curInfo = '';
                            tx.oncomplete = function() {
                                var txR = db.transaction(['items'], 'readonly');
                                var stR = txR.objectStore('items');
                                var cReq = stR.openCursor();
                                cReq.onsuccess = function(ce) {
                                    var c = ce.target.result;
                                    if (c) {
                                        curInfo = (c.source === stR) + ':' + c.direction + ':' + (c.value.d instanceof Date) + ':' + (c.value.u8 instanceof Uint8Array) + ':' + c.value.f.name + ':' + c.value.b.size + ':' + c.value.ab.byteLength + ':' + c.value.arr[1].nested;
                                    }
                                };
                                var gDel = stR.get('k-del');
                                gDel.onsuccess = function() {
                                    window.__w6idb.delResultUndef = (gDel.result === undefined);
                                };
                                txR.oncomplete = function() {
                                    window.__w6idb.summary = [
                                        window.__w6idb.abortErr,
                                        window.__w6idb.upStoreNames,
                                        window.__w6idb.idxProps,
                                        txNamesIter,
                                        badDelErr,
                                        curInfo,
                                        window.__w6idb.delResultUndef
                                    ].join('|');
                                    window.__w6idb.done = true;
                                };
                            };
                        };
                    };
                })();
                """.trimIndent()
            )
            pumpWave6UntilDone(runtime, "window.__w6idb.done", maxRounds = 60)
            expect(runtime.evaluateJavaScript("window.__w6idb.done").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__w6idb.summary").second)
                .toEqual("AbortError|items:1|byTag:true:tag:true:false|items|DataError|true:next:true:true:f.txt:2:2:true|true")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsNetworkAndHostBridge FormData/File fetch, Request stream clone, CORS preflight, XHR JSON/XML, pipeTo, and iframe src/srcdoc/CSP", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val consoleLogs = ArrayList<String>()
        val runtime = createWave6Runtime(jsErrors, consoleLogs)
        try {
            var uploadCount = 0
            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                when {
                    reqUrl == "https://api.other.test/cors-ok" -> WebResourceResult(
                        url = reqUrl, status = 200, statusText = "OK", mimeType = "application/json",
                        headers = mapOf(
                            "access-control-allow-origin" to "https://w6-net.test",
                            "access-control-allow-methods" to "POST, GET, OPTIONS",
                            "access-control-allow-headers" to "x-custom",
                            "access-control-expose-headers" to "x-exposed",
                            "x-exposed" to "exp-val"
                        ),
                        bytes = """{"ok":true}""".encodeToByteArray()
                    )
                    reqUrl == "https://api.other.test/cors-deny" -> WebResourceResult(
                        url = reqUrl, status = 403, statusText = "Forbidden", mimeType = "text/plain"
                    )
                    reqUrl == "https://w6-net.test/upload" -> {
                        uploadCount++
                        WebResourceResult(reqUrl, 200, "OK", "text/plain", bytes = "uploaded".encodeToByteArray())
                    }
                    reqUrl == "https://w6-net.test/doc.xml" -> WebResourceResult(
                        reqUrl, 200, "OK", "application/xml",
                        headers = mapOf("content-type" to "application/xml"),
                        bytes = "<root><item id='x'>hi</item></root>".encodeToByteArray()
                    )
                    reqUrl == "https://w6-net.test/bad.json" -> WebResourceResult(
                        reqUrl, 200, "OK", "application/json", bytes = "{broken".encodeToByteArray()
                    )
                    reqUrl == "https://w6-net.test/frame.html" -> WebResourceResult(
                        reqUrl, 200, "OK", "text/html", bytes = "<html><body><p>sub</p></body></html>".encodeToByteArray()
                    )
                    else -> WebResourceResult(reqUrl, 404, "Not Found", "text/plain")
                }
            }

            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                    <meta http-equiv="Content-Security-Policy" content="default-src 'self' 'unsafe-inline' https://api.other.test; frame-src https://w6-net.test;">
                </head>
                <body>
                    <iframe id="ifr"></iframe>
                    <iframe id="ifrBlock"></iframe>
                </body>
                </html>
                """.trimIndent(),
                "https://w6-net.test/page.html"
            )

            runtime.evaluateJavaScript(
                """
                (function() {
                    window.__w6n = { done: false };
                    // 1. FormData with File + Headers from iterable + Response.blob
                    var fd = new FormData();
                    fd.append('field', 'val');
                    fd.append('up', new File(['file-bytes'], 'up.txt', { type: 'text/plain' }));
                    var hdrs = new Headers([['X-One', '1'], ['X-One', '2']]);

                    // 2. Request with ReadableStream + clone
                    var rs = new ReadableStream({
                        start: function(c) {
                            c.enqueue(new Uint8Array([65, 66]));
                            c.close();
                        }
                    });
                    var req = new Request('https://w6-net.test/upload', { method: 'POST', body: rs });
                    var clonedReq = req.clone();

                    // 3. ReadableStream.pipeTo(WritableStream)
                    var piped = [];
                    var pipeRs = new ReadableStream({
                        start: function(c) { c.enqueue('p1'); c.enqueue('p2'); c.close(); }
                    });
                    var pipeWs = new WritableStream({
                        write: function(ch) { piped.push(ch); }
                    });

                    // 4. Iframe srcdoc, src, self-referential src, and CSP-blocked src
                    var ifr = document.getElementById('ifr');
                    ifr.srcdoc = '<b>sd</b>';
                    var sdVal = ifr.srcdoc;
                    ifr.src = 'frame.html';
                    var srcVal = ifr.src;
                    ifr.src = 'https://w6-net.test/page.html';
                    document.getElementById('ifrBlock').src = 'https://evil.invalid/bad.html';

                    // 5. XHR JSON, invalid JSON, XML document, CORS preflight allow & deny
                    var xhrXml = new XMLHttpRequest();
                    xhrXml.open('GET', 'https://w6-net.test/doc.xml', false);
                    xhrXml.responseType = 'document';
                    xhrXml.send();
                    var xmlTag = xhrXml.responseXML && xhrXml.responseXML.documentElement ? xhrXml.responseXML.documentElement.tagName : 'NONE';

                    var xhrBadJson = new XMLHttpRequest();
                    xhrBadJson.open('GET', 'https://w6-net.test/bad.json', false);
                    xhrBadJson.responseType = 'json';
                    xhrBadJson.send();

                    var xhrCors = new XMLHttpRequest();
                    xhrCors.open('POST', 'https://api.other.test/cors-ok', false);
                    xhrCors.setRequestHeader('X-Custom', 'abc');
                    xhrCors.send('hi');

                    var xhrDenyErr = false;
                    var xhrDeny = new XMLHttpRequest();
                    xhrDeny.addEventListener('error', function() { xhrDenyErr = true; });
                    xhrDeny.open('POST', 'https://api.other.test/cors-deny', false);
                    xhrDeny.setRequestHeader('X-Custom', 'abc');
                    xhrDeny.send('hi');
                    xhrDenyErr = xhrDenyErr && xhrDeny.status === 0;

                    fetch('https://w6-net.test/upload', { method: 'POST', body: fd, headers: hdrs }).then(function(r) {
                        return r.blob();
                    }).then(function(blob) {
                        return fetch('https://api.other.test/cors-ok', {
                            method: 'POST',
                            headers: { 'X-Custom': 'yes' },
                            body: '1'
                        }).then(function(cr) {
                            return cr.json().then(function(cj) {
                                return fetch('https://api.other.test/cors-deny', {
                                    method: 'POST',
                                    headers: { 'X-Custom': 'no' },
                                    body: '1'
                                }).then(function() { return 'unexpected'; }, function() { return 'cors-denied'; }).then(function(denyStatus) {
                                    return pipeRs.pipeTo(pipeWs).then(function() {
                                        window.__w6n.summary = [
                                            hdrs.get('x-one'),
                                            clonedReq.url,
                                            sdVal,
                                            srcVal,
                                            xmlTag,
                                            xhrBadJson.response === null,
                                            xhrCors.status,
                                            xhrDenyErr,
                                            blob.size,
                                            cj.ok,
                                            cr.headers.get('x-exposed'),
                                            denyStatus,
                                            piped.join(',')
                                        ].join('|');
                                        window.__w6n.done = true;
                                    });
                                });
                            });
                        });
                    });
                })();
                """.trimIndent()
            )
            pumpWave6UntilDone(runtime, "window.__w6n.done", maxRounds = 50)
            expect(runtime.evaluateJavaScript("window.__w6n.done").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__w6n.summary").second)
                .toEqual("1, 2|https://w6-net.test/upload|<b>sd</b>|frame.html|ROOT|true|200|true|8|true|exp-val|cors-denied|p1,p2")
            expect(uploadCount).toEqual(1)
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsBomApisBridge anchor/location/URLSearchParams/PerformanceObserver/MutationObserver/IntersectionObserver and byte extraction", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave6Runtime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body>
                    <a id="anc" href="blob:https://w6-bom.test/item-1">link</a>
                    <div id="mut">hello</div>
                </body></html>
                """.trimIndent(),
                "https://w6-bom.test/start"
            )
            val ctx = runtime.pluginContext
            val bomDirect = NjsBomApisBridge(
                jsGlobal = ctx.jsGlobal,
                engine = ctx.engine,
                scheduler = ctx.scheduler,
                events = ctx.events,
                registry = ctx.registry,
                windowObj = ctx.windowObj,
                userAgentOverride = null,
                onNavigateRequest = {},
                onReloadRequest = {},
                onConsoleLog = { _, _ -> }
            )
            val clamped = Uint8ClampedArray.Instance(ctx.jsGlobal, ctx.jsGlobal.get("Uint8ClampedArray") as? Uint8ClampedArray, byteArrayOf(7, 8, 9))
            expect(bomDirect.extractByteArrayFromJs(clamped).toList()).toEqual(listOf<Byte>(7, 8, 9))
            val arrLike = GenericObject(ctx.jsGlobal).apply {
                set("length", ctx.jsGlobal.wrap(2.0))
                set(0, ctx.jsGlobal.wrap(11.0))
                set(1, ctx.jsGlobal.wrap(22.0))
            }
            expect(bomDirect.extractByteArrayFromJs(arrLike).toList()).toEqual(listOf<Byte>(11, 22))
            val jsArr = GenericArray(ctx.jsGlobal, ctx.jsGlobal.Array, arrayOf(ctx.jsGlobal.wrap(3.0), ctx.jsGlobal.wrap(4.0)))
            expect(bomDirect.extractByteArrayFromJs(jsArr).toList()).toEqual(listOf<Byte>(3, 4))

            val (_, out) = runtime.evaluateJavaScript(
                """
                (function() {
                    var anc = document.getElementById('anc');
                    var blobHref = anc.href;
                    anc.href = 'data:text/plain,abc';
                    var dataHref = anc.href;
                    anc.protocol = 'https';

                    location.href = '#sec1';
                    var afterHash = location.hash;

                    var usp = new URLSearchParams('a=hello+world%2F%ZZ');
                    var uspA = usp.get('a');

                    performance.mark('s1');
                    performance.mark('e1');
                    var meas = performance.measure('m1', 's1', 'e1');
                    var po = new PerformanceObserver(function() {});
                    po.observe({ entryTypes: ['measure'] });
                    var poRecs = po.takeRecords().length;
                    po.disconnect();

                    var moErr = '';
                    var mo = new MutationObserver(function() {});
                    try { mo.observe(document.getElementById('mut'), {}); } catch (e) { moErr = e.name; }
                    mo.observe(document.getElementById('mut'), { attributeOldValue: true, characterDataOldValue: true });
                    mo.disconnect();

                    var io = new IntersectionObserver(function() {}, { threshold: { length: 2, 0: 0, 1: 0.5 } });
                    io.observe(document.getElementById('mut'));
                    io.disconnect();

                    return [
                        blobHref,
                        dataHref,
                        afterHash,
                        uspA,
                        meas.name,
                        poRecs,
                        Array.isArray(PerformanceObserver.supportedEntryTypes),
                        moErr
                    ].join('|');
                })()
                """.trimIndent()
            )
            expect(out).toEqual("blob:https://w6-bom.test/item-1|data:text/plain,abc|#sec1|hello world/%ZZ|m1|0|true|TypeError")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }
}
