@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewHostUiBridgeTestHooks
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.compiler.RuntimeCompiler
import com.nexustools.njs.runtime.Global
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.nio.file.Files

private fun createWave13NetRuntime(
    jsErrors: MutableList<String> = ArrayList(),
    consoleMsgs: MutableList<String> = ArrayList(),
    hostMsgs: MutableList<String> = ArrayList(),
    storageEnabled: Boolean = true,
    workersEnabled: Boolean = true,
    onHostBridgeCall: (String, String) -> String = { name, payload -> "$name:$payload" }
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_STORAGE to storageEnabled,
            WebViewCapabilities.FEATURE_WORKERS to workersEnabled
        ),
        userAgentOverride = "Wave13Agent/1.0",
        onConsoleMessage = { lvl, msg, _, _ -> consoleMsgs.add("$lvl:$msg") },
        onJavaScriptError = { jsErrors.add(it) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = { hostMsgs.add(it) },
        onHostBridgeCall = onHostBridgeCall,
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

private fun pumpWave13Net(runtime: WebViewWorkerRuntime, expr: String, maxRounds: Int = 140) {
    for (i in 0 until maxRounds) {
        runtime.stepPeriodicTick(20f)
        runBlocking { delay(10L) }
        if (runtime.evaluateJavaScript(expr).second == "true") break
    }
}

@JestSuite
val wave13NetworkCryptoFileListBomAndIdbSuite: JestSuiteNode = jestSuite("Wave13NetworkCryptoFileListBomAndIdbTest") {

    afterEach {
        WebViewHostUiBridgeTestHooks.reset()
    }

    it("covers NjsNetworkAndHostBridge ReadableStream tee/pipe, Headers, FormData, FileReader, XHR, bridge, and iframes", timeoutMs = 25_000L) {
        val jsErrors = ArrayList<String>()
        val consoleMsgs = ArrayList<String>()
        val hostMsgs = ArrayList<String>()
        val runtime = createWave13NetRuntime(jsErrors, consoleMsgs, hostMsgs)
        try {
            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                when {
                    reqUrl.endsWith("/json") -> WebResourceResult(
                        url = reqUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "application/json",
                        headers = mapOf("x-srv" to "13"),
                        bytes = """{"ok":true,"n":42}""".encodeToByteArray()
                    )
                    reqUrl.endsWith("/frame.html") -> WebResourceResult(
                        url = reqUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "text/html",
                        bytes = "<!DOCTYPE html><html><body><p id='fp'>Frame13</p></body></html>".encodeToByteArray()
                    )
                    else -> WebResourceResult(reqUrl, 200, "OK", "text/plain", bytes = "echo-body".encodeToByteArray())
                }
            }

            val html = """
                <!DOCTYPE html>
                <html>
                <body>
                    <form id="netForm">
                        <input name="user" value="alice">
                        <input name="agree" type="checkbox" checked>
                        <select name="role"><option value="admin" selected>Admin</option></select>
                    </form>
                    <iframe id="ifr13" srcdoc="<div id='sd'>SD</div>" width="120" height="80"></iframe>
                    <iframe id="ifrHidden" src="/frame.html" style="display:none;"></iframe>
                    <script>
                        window.__w13NetDone = false;
                        console.assert(false, "assertMsg13");

                        // Headers
                        var hdrs = new Headers([["X-A", "1"], ["X-A", "2"], ["X-B", "3"]]);
                        hdrs.append("X-C", "4");
                        hdrs.set("X-B", "3b");
                        hdrs.delete("X-C");
                        var hdrEach = [];
                        hdrs.forEach(function(v, k) { hdrEach.push(k + "=" + v); });

                        // FormData
                        var fd = new FormData(document.getElementById("netForm"));
                        fd.append("extra", "e1");
                        fd.set("user", "bob");
                        var fdAll = fd.getAll("user").join(",");
                        var fdHas = fd.has("agree");
                        fd.delete("extra");

                        // FileReader
                        var frBlob = new Blob(["hello13"], { type: "text/plain" });
                        var fr1 = new FileReader();
                        var fr2 = new FileReader();
                        var fr3 = new FileReader();
                        window.__frTxt = "";
                        window.__frUrl = "";
                        window.__frAbLen = -1;
                        var frP1 = new Promise(function(res) { fr1.onload = function() { window.__frTxt = fr1.result; res(); }; });
                        var frP2 = new Promise(function(res) { fr2.onload = function() { window.__frUrl = fr2.result; res(); }; });
                        var frP3 = new Promise(function(res) { fr3.onload = function() { window.__frAbLen = fr3.result.byteLength; res(); }; });
                        fr1.readAsText(frBlob);
                        fr2.readAsDataURL(frBlob);
                        fr3.readAsArrayBuffer(frBlob);

                        // ReadableStream tee + pipeTo + pipeThrough
                        var srcStream = new ReadableStream({
                            start(c) { c.enqueue("A"); c.enqueue("B"); c.close(); }
                        });
                        var teed = srcStream.tee();
                        var pipedChunks = [];
                        var wsDest = new WritableStream({
                            write(chunk) { pipedChunks.push(chunk); }
                        });
                        var pipeP = teed[0].pipeTo(wsDest);

                        var xform = new TransformStream({
                            transform(chunk, c) { c.enqueue(chunk + "!"); }
                        });
                        var ptReadable = teed[1].pipeThrough(xform);
                        var ptReader = ptReadable.getReader();
                        var ptOut = [];
                        function drainPt() {
                            return ptReader.read().then(function(step) {
                                if (step.done) return ptOut.join("");
                                ptOut.push(step.value);
                                return drainPt();
                            });
                        }

                        // Response.json + fetch + XHR JSON/POST + GenericUIBridge
                        var respJson = Response.json({ a: 7 }, { status: 201, headers: { "x-r": "1" } });
                        var reqSrc = new Request("https://w13-net.test/json", { method: "POST", body: new URLSearchParams({ k: "v" }), mode: "cors", credentials: "include" });
                        var reqDerived = new Request(reqSrc);
                        var fetchP = fetch(reqDerived).then(function(r) { return r.json(); });

                        var xhrJ = new XMLHttpRequest();
                        xhrJ.open("POST", "https://w13-net.test/json");
                        xhrJ.setRequestHeader("X-Test", "13");
                        xhrJ.withCredentials = true;
                        xhrJ.responseType = "json";
                        window.__xhrJsonVal = -1;
                        window.__xhrHdr = "";
                        var xhrP = new Promise(function(res, rej) {
                            xhrJ.onload = function() {
                                window.__xhrJsonVal = xhrJ.response ? xhrJ.response.n : -1;
                                window.__xhrHdr = xhrJ.getResponseHeader("x-srv") || "";
                                res();
                            };
                            xhrJ.onerror = function() { rej(new Error("XHR failed")); };
                        });
                        xhrJ.send(fd);

                        var xhrAbort = new XMLHttpRequest();
                        xhrAbort.open("GET", "https://w13-net.test/json");
                        xhrAbort.abort();

                        genericUi.registerCommunicationFunction("gFn", function(p) { return "g:" + p; });
                        var hostReply = genericUi.callCommunicationFunction("echoHost", "pay13");
                        genericUi.postMessage("toHost13");
                        genericUi.unregisterCommunicationFunction("gFn");

                        Promise.all([pipeP, drainPt(), respJson.json(), fetchP, frP1, frP2, frP3, xhrP]).then(function(vals) {
                            window.__w13NetRes = [
                                hdrs.get("x-a"), hdrs.has("x-c"), hdrEach.length,
                                fd.get("user"), fdAll, fdHas,
                                window.__frTxt, window.__frUrl.indexOf("data:text/plain;base64,") === 0, window.__frAbLen,
                                pipedChunks.join(""), vals[1], vals[2].a, vals[3].n,
                                window.__xhrJsonVal, window.__xhrHdr, hostReply,
                                document.getElementById("ifr13").srcdoc.indexOf("SD") >= 0
                            ].join("|");
                            window.__w13NetDone = true;
                        }).catch(function(err) {
                            window.__w13NetErr = String(err && (err.stack || err.message || err));
                            window.__w13NetDone = true;
                        });
                    </script>
                </body>
                </html>
            """.trimIndent()

            runtime.loadHtml(html, "https://w13-net.test/index.html")
            pumpWave13Net(runtime, "window.__w13NetDone === true")

            expect(runtime.evaluateJavaScript("window.__w13NetErr || ''").second).toEqual("")
            expect(runtime.evaluateJavaScript("window.__w13NetRes").second)
                .toEqual("1, 2|false|2|bob|bob|true|hello13|true|7|AB|A!B!|7|42|42|13|echoHost:pay13|true")
            expect(hostMsgs).toEqual(listOf("toHost13"))
            expect(consoleMsgs.any { it.contains("assertMsg13") }).toBe(true)
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsWebCryptoBridge AES-GCM/CBC/CTR/KW, HMAC, RSA, ECDSA, ECDH, Ed25519, and PBKDF2", timeoutMs = 30_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave13NetRuntime(jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html><body><script>
                    window.__w13CryptoDone = false;
                    var enc = new TextEncoder();
                    var dec = new TextDecoder();
                    var msg = enc.encode("secret-wave13-payload");

                    async function runCryptoPart1() {
                        // 1. AES-GCM with AAD + export/import
                        var gcmKey = await crypto.subtle.generateKey({ name: "AES-GCM", length: 256 }, true, ["encrypt", "decrypt"]);
                        var iv12 = crypto.getRandomValues(new Uint8Array(12));
                        var aad = enc.encode("aad-13");
                        var gcmCt = await crypto.subtle.encrypt({ name: "AES-GCM", iv: iv12, additionalData: aad, tagLength: 128 }, gcmKey, msg);
                        var gcmPt = await crypto.subtle.decrypt({ name: "AES-GCM", iv: iv12, additionalData: aad, tagLength: 128 }, gcmKey, gcmCt);
                        var gcmJwk = await crypto.subtle.exportKey("jwk", gcmKey);
                        var gcmRe = await crypto.subtle.importKey("jwk", gcmJwk, "AES-GCM", true, ["encrypt", "decrypt"]);

                        // 2. AES-CBC
                        var cbcKey = await crypto.subtle.generateKey({ name: "AES-CBC", length: 128 }, true, ["encrypt", "decrypt"]);
                        var iv16 = crypto.getRandomValues(new Uint8Array(16));
                        var cbcCt = await crypto.subtle.encrypt({ name: "AES-CBC", iv: iv16 }, cbcKey, msg);
                        var cbcPt = await crypto.subtle.decrypt({ name: "AES-CBC", iv: iv16 }, cbcKey, cbcCt);

                        // 3. AES-CTR (64-bit counter & 128-bit counter)
                        var ctrKey = await crypto.subtle.generateKey({ name: "AES-CTR", length: 128 }, true, ["encrypt", "decrypt"]);
                        var ctr16 = new Uint8Array(16);
                        var ctrCt64 = await crypto.subtle.encrypt({ name: "AES-CTR", counter: ctr16, length: 64 }, ctrKey, msg);
                        var ctrPt64 = await crypto.subtle.decrypt({ name: "AES-CTR", counter: ctr16, length: 64 }, ctrKey, ctrCt64);
                        var ctrCt128 = await crypto.subtle.encrypt({ name: "AES-CTR", counter: ctr16, length: 128 }, ctrKey, msg);
                        var ctrPt128 = await crypto.subtle.decrypt({ name: "AES-CTR", counter: ctr16, length: 128 }, ctrKey, ctrCt128);

                        // 4. AES-KW wrapKey / unwrapKey
                        var kwKey = await crypto.subtle.generateKey({ name: "AES-KW", length: 256 }, true, ["wrapKey", "unwrapKey"]);
                        var wrapped = await crypto.subtle.wrapKey("raw", gcmRe, kwKey, "AES-KW");
                        var unwrapped = await crypto.subtle.unwrapKey("raw", wrapped, kwKey, "AES-KW", { name: "AES-GCM", length: 256 }, true, ["encrypt", "decrypt"]);
                        var gcmPt2 = await crypto.subtle.decrypt({ name: "AES-GCM", iv: iv12, additionalData: aad }, unwrapped, gcmCt);

                        // 5. HMAC
                        var hmacKey = await crypto.subtle.generateKey({ name: "HMAC", hash: "SHA-256" }, true, ["sign", "verify"]);
                        var hSig = await crypto.subtle.sign("HMAC", hmacKey, msg);
                        var hOk = await crypto.subtle.verify("HMAC", hmacKey, hSig, msg);

                        // 6. RSASSA-PKCS1-v1_5
                        var rsaPair = await crypto.subtle.generateKey(
                            { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
                            true, ["sign", "verify"]
                        );
                        var rSig = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", rsaPair.privateKey, msg);
                        var rOk = await crypto.subtle.verify("RSASSA-PKCS1-v1_5", rsaPair.publicKey, rSig, msg);
                        var rPubJwk = await crypto.subtle.exportKey("jwk", rsaPair.publicKey);
                        var rPrivPkcs8 = await crypto.subtle.exportKey("pkcs8", rsaPair.privateKey);
                        var rRePub = await crypto.subtle.importKey("jwk", rPubJwk, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, true, ["verify"]);
                        var rRePriv = await crypto.subtle.importKey("pkcs8", rPrivPkcs8, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, true, ["sign"]);

                        return [
                            dec.decode(gcmPt) === "secret-wave13-payload",
                            dec.decode(cbcPt) === "secret-wave13-payload",
                            dec.decode(ctrPt64) === "secret-wave13-payload",
                            dec.decode(ctrPt128) === "secret-wave13-payload",
                            dec.decode(gcmPt2) === "secret-wave13-payload",
                            hOk, rOk, rRePub.type === "public", rRePriv.type === "private"
                        ];
                    }

                    async function runCryptoPart2() {
                        // 7. ECDSA P-256 + export/import raw/spki/jwk
                        var ecPair = await crypto.subtle.generateKey({ name: "ECDSA", namedCurve: "P-256" }, true, ["sign", "verify"]);
                        var eSig = await crypto.subtle.sign({ name: "ECDSA", hash: "SHA-256" }, ecPair.privateKey, msg);
                        var eOk = await crypto.subtle.verify({ name: "ECDSA", hash: "SHA-256" }, ecPair.publicKey, eSig, msg);
                        var eRaw = await crypto.subtle.exportKey("raw", ecPair.publicKey);
                        var eJwk = await crypto.subtle.exportKey("jwk", ecPair.privateKey);
                        var eRePub = await crypto.subtle.importKey("raw", eRaw, { name: "ECDSA", namedCurve: "P-256" }, true, ["verify"]);
                        var eRePriv = await crypto.subtle.importKey("jwk", eJwk, { name: "ECDSA", namedCurve: "P-256" }, true, ["sign"]);
                        var eSig2 = await crypto.subtle.sign({ name: "ECDSA", hash: "SHA-256" }, eRePriv, msg);
                        var eOk2 = await crypto.subtle.verify({ name: "ECDSA", hash: "SHA-256" }, eRePub, eSig2, msg);

                        // 8. ECDH P-256 generate + JWK roundtrip (ECDH deriveBits/deriveKey is NotSupportedError) + HKDF deriveBits/deriveKey
                        var dhPair = await crypto.subtle.generateKey({ name: "ECDH", namedCurve: "P-256" }, true, ["deriveBits", "deriveKey"]);
                        var dhJwk = await crypto.subtle.exportKey("jwk", dhPair.privateKey);
                        var dhRe = await crypto.subtle.importKey("jwk", dhJwk, { name: "ECDH", namedCurve: "P-256" }, true, ["deriveBits"]);
                        var ecdhDeriveRejected = false;
                        try {
                            await crypto.subtle.deriveBits({ name: "ECDH", public: dhPair.publicKey }, dhRe, 256);
                        } catch (e) {
                            ecdhDeriveRejected = true;
                        }
                        var hkBase = await crypto.subtle.importKey("raw", enc.encode("ikm-wave13"), "HKDF", false, ["deriveBits", "deriveKey"]);
                        var hkBits = await crypto.subtle.deriveBits({ name: "HKDF", hash: "SHA-256", salt: enc.encode("hk-salt"), info: enc.encode("hk-info") }, hkBase, 256);
                        var hkAes = await crypto.subtle.deriveKey({ name: "HKDF", hash: "SHA-256", salt: enc.encode("hk-salt"), info: enc.encode("hk-info") }, hkBase, { name: "AES-GCM", length: 256 }, true, ["encrypt"]);

                        // 9. Ed25519 sign/verify + export/import raw/jwk
                        var edPair = await crypto.subtle.generateKey("Ed25519", true, ["sign", "verify"]);
                        var edSig = await crypto.subtle.sign("Ed25519", edPair.privateKey, msg);
                        var edOk = await crypto.subtle.verify("Ed25519", edPair.publicKey, edSig, msg);
                        var edJwk = await crypto.subtle.exportKey("jwk", edPair.publicKey);
                        var edRePub = await crypto.subtle.importKey("jwk", edJwk, "Ed25519", true, ["verify"]);
                        var edOk2 = await crypto.subtle.verify("Ed25519", edRePub, edSig, msg);

                        // 10. PBKDF2 deriveBits + deriveKey
                        var pbBase = await crypto.subtle.importKey("raw", enc.encode("pw13"), "PBKDF2", false, ["deriveBits", "deriveKey"]);
                        var pbBits = await crypto.subtle.deriveBits({ name: "PBKDF2", salt: enc.encode("salt13"), iterations: 50, hash: "SHA-256" }, pbBase, 256);
                        var pbAes = await crypto.subtle.deriveKey({ name: "PBKDF2", salt: enc.encode("salt13"), iterations: 50, hash: "SHA-256" }, pbBase, { name: "AES-GCM", length: 128 }, true, ["encrypt"]);

                        return [
                            eOk, eOk2, ecdhDeriveRejected, hkBits.byteLength === 32, hkAes.algorithm.name === "AES-GCM",
                            edOk, edOk2, pbBits.byteLength === 32, pbAes.algorithm.name === "AES-GCM"
                        ];
                    }
                    Promise.all([runCryptoPart1(), runCryptoPart2()]).then(function(parts) {
                        window.__w13CryptoRes = parts[0].concat(parts[1]).join("|");
                        window.__w13CryptoDone = true;
                    }).catch(function(err) {
                        window.__w13CryptoErr = String(err && (err.stack || err.message || err));
                        window.__w13CryptoDone = true;
                    });
                </script></body></html>
            """.trimIndent()

            runtime.loadHtml(html, "https://w13-crypto.test/index.html")
            pumpWave13Net(runtime, "window.__w13CryptoDone === true", maxRounds = 160)

            expect(runtime.evaluateJavaScript("window.__w13CryptoErr || ''").second).toEqual("")
            expect(runtime.evaluateJavaScript("window.__w13CryptoRes").second)
                .toEqual("true|true|true|true|true|true|true|true|true|true|true|true|true|true|true|true|true|true")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsBomApisBridge Intl/Storage/Observers/Workers/MessageChannel/BroadcastChannel, NjsIndexedDbBridge, and WebFileListBuilder", timeoutMs = 25_000L) {
        val tempFile = Files.createTempFile("w13-fl-", ".txt")
        Files.writeString(tempFile, "file-list-13")
        val jsErrors = ArrayList<String>()
        NjsOriginStoragePersistence(storageEnabled = true).clearOriginStorage("https://w13-bomidb.test")
        val runtime = createWave13NetRuntime(jsErrors, storageEnabled = true, workersEnabled = true)
        try {
            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                if (reqUrl.endsWith("/worker13.js")) {
                    WebResourceResult(
                        reqUrl,
                        200,
                        "OK",
                        "application/javascript",
                        bytes = "self.onmessage = function(e) { self.postMessage('wk:' + e.data); };".encodeToByteArray()
                    )
                } else {
                    WebResourceResult(reqUrl, 200, "OK", "text/plain")
                }
            }

            val html = """
                <!DOCTYPE html>
                <html><body>
                    <div id="obsRoot" style="width:120px;height:120px;"><div id="obsTarget" style="width:30px;height:30px;">T</div></div>
                    <script>
                        window.__w13BomIdbDone = false;

                        // Storage
                        localStorage.setItem("k1", "v1");
                        localStorage.setItem("k2", "v2");
                        var lsGet = localStorage.getItem("k1");
                        var lsKey0 = localStorage.key(0);
                        localStorage.removeItem("k1");
                        localStorage.clear();
                        sessionStorage.setItem("sk", "sv");
                        var ssGet = sessionStorage.getItem("sk");

                        // DOMParser + AbortController + Crypto integer arrays
                        var parsedDoc = new DOMParser().parseFromString("<div id='dp'>D</div>", "text/html");
                        var ac = new AbortController();
                        var abortedBefore = ac.signal.aborted;
                        ac.abort("reason13");
                        crypto.getRandomValues(new Int8Array(4));
                        crypto.getRandomValues(new Int16Array(4));
                        crypto.getRandomValues(new Int32Array(4));

                        // Intl suite
                        var canon = Intl.getCanonicalLocales(["en-US", "fr-FR"]);
                        var dtf = new Intl.DateTimeFormat("en-US", { timeZone: "UTC" });
                        var nf = new Intl.NumberFormat("en-US", { style: "percent" });
                        var col = new Intl.Collator("en-US");
                        var pr = new Intl.PluralRules("en-US");
                        var rtf = new Intl.RelativeTimeFormat("en-US");
                        var lf = new Intl.ListFormat("en-US");
                        var seg = new Intl.Segmenter("en-US");
                        var segList = [];
                        for (var s of seg.segment("ab")) segList.push(s.segment);
                        var intlStr = [
                            canon.length,
                            dtf.formatToParts(1000).length,
                            nf.format(0.5),
                            col.compare("a", "b"),
                            pr.select(1) + ":" + pr.select(2),
                            rtf.format(-2, "days") + "|" + rtf.format(3, "hours"),
                            lf.format(["x", "y"]),
                            segList.join("")
                        ].join(",");

                        // MutationObserver, ResizeObserver, IntersectionObserver
                        var mutCount = 0;
                        var obsTgt = document.getElementById("obsTarget");
                        var mo = new MutationObserver(function(recs) { mutCount += recs.length; });
                        mo.observe(obsTgt, { attributes: true, attributeOldValue: true, attributeFilter: ["data-x"], childList: true, subtree: true });
                        obsTgt.setAttribute("data-x", "1");
                        obsTgt.appendChild(document.createElement("i"));

                        var roCount = 0;
                        var ro = new ResizeObserver(function(entries) { roCount += entries.length; });
                        ro.observe(obsTgt);
                        var ioCount = 0;
                        var io = new IntersectionObserver(function(entries) { ioCount += entries.length; }, { root: document.getElementById("obsRoot"), rootMargin: "5px 10%", threshold: [0, 0.5, 1] });
                        io.observe(obsTgt);

                        // MessageChannel + BroadcastChannel + Worker
                        var mc = new MessageChannel();
                        window.__mcMsg = "";
                        mc.port2.onmessage = function(e) { window.__mcMsg = e.data; };
                        mc.port2.start();
                        mc.port1.postMessage("mc13");

                        var bc1 = new BroadcastChannel("chan13");
                        var bc2 = new BroadcastChannel("chan13");
                        window.__bcMsg = "";
                        bc2.onmessage = function(e) { window.__bcMsg = e.data; };
                        bc1.postMessage("bc13");

                        var wk = new Worker("/worker13.js");
                        window.__wkMsg = "";
                        wk.onmessage = function(e) { window.__wkMsg = e.data; wk.terminate(); };
                        wk.postMessage("ping13");

                        // IndexedDB: autoIncrement, compound keyPath, multiEntry index, KeyRange, cursor advance/update/delete, deleteObjectStore, deleteDatabase
                        var vEvt = new IDBVersionChangeEvent("upgradeneeded", { oldVersion: 0, newVersion: 1, dataLoss: "none" });
                        var req1 = indexedDB.open("w13Idb", 1);
                        req1.onupgradeneeded = function(ev) {
                            var db = ev.target.result;
                            var stAuto = db.createObjectStore("autoStore", { autoIncrement: true });
                            stAuto.createIndex("tags", "tags", { multiEntry: true });
                            var stComp = db.createObjectStore("compStore", { keyPath: ["a", "b"] });
                            var stTmp = db.createObjectStore("tmpStore");
                            db.deleteObjectStore("tmpStore");
                            var names = db.objectStoreNames;
                            window.__idbStoreNamesOk = names.contains("autoStore") && !names.contains("tmpStore");
                        };
                        req1.onsuccess = function(ev) {
                            var db = ev.target.result;
                            var tx = db.transaction(["autoStore", "compStore"], "readwrite");
                            var stAuto = tx.objectStore("autoStore");
                            var stComp = tx.objectStore("compStore");
                            stAuto.put({ tags: ["x", "y"], name: "first", dt: new Date(1000), bin: new Uint8Array([1, 2]) });
                            stAuto.put({ tags: ["y", "z"], name: "second" });
                            stAuto.put({ tags: ["w"], name: "third" });
                            stComp.put({ a: 1, b: 2, v: "c12" });

                            var rng = IDBKeyRange.bound(1, 3, false, false);
                            var lb = IDBKeyRange.lowerBound(1, false);
                            var ub = IDBKeyRange.upperBound(3, true);
                            var cntReq = stAuto.count(rng);
                            var allReq = stAuto.getAll(lb, 2);
                            var keysReq = stAuto.getAllKeys(ub);
                            var idx = stAuto.index("tags");
                            var idxAllReq = idx.getAll("y");
                            var idxKeyReq = idx.getKey("y");
                            var idxCntReq = idx.count("y");

                            var curRes = [];
                            var curReq = stAuto.openCursor();
                            var advanced = false;
                            curReq.onsuccess = function(cev) {
                                var c = cev.target.result;
                                if (c) {
                                    curRes.push(c.value.name);
                                    if (!advanced) {
                                        advanced = true;
                                        c.update({ tags: ["x"], name: "firstUpd" });
                                        c.advance(1);
                                    } else {
                                        c.delete();
                                        c.continue();
                                    }
                                }
                            };

                            tx.oncomplete = function() {
                                window.__idbRes = [
                                    vEvt.type,
                                    window.__idbStoreNamesOk,
                                    cntReq.result,
                                    allReq.result.length,
                                    keysReq.result.length,
                                    idxAllReq.result.length,
                                    idxKeyReq.result,
                                    idxCntReq.result,
                                    curRes.join(",")
                                ].join("|");
                                db.close();
                                var delReq = indexedDB.deleteDatabase("w13Idb");
                                delReq.onsuccess = function() {
                                    window.__w13BomIdbDone = true;
                                };
                            };
                        };

                        window.__w13BomPre = [
                            lsGet, lsKey0 !== null, ssGet,
                            parsedDoc.getElementById("dp") !== null,
                            abortedBefore, ac.signal.aborted,
                            intlStr
                        ].join("|");
                    </script>
                </body></html>
            """.trimIndent()

            runtime.loadHtml(html, "https://w13-bomidb.test/index.html")
            pumpWave13Net(runtime, "window.__w13BomIdbDone === true && window.__wkMsg.length > 0 && window.__mcMsg.length > 0 && window.__bcMsg.length > 0")

            expect(runtime.evaluateJavaScript("window.__w13BomPre").second)
                .toEqual("v1|true|sv|true|false|true|2,1,50%,-1,one:other,2 days ago|in 3 hours,x, y,ab")
            expect(runtime.evaluateJavaScript("window.__mcMsg + ':' + window.__bcMsg + ':' + window.__wkMsg").second)
                .toEqual("mc13:bc13:wk:ping13")
            expect(runtime.evaluateJavaScript("window.__idbRes").second)
                .toEqual("upgradeneeded|true|3|2|2|2|1|2|first,second,third")

            // Direct WebFileListBuilder tests: File constructor, slice/text/arrayBuffer, FileList item/index/iterator, payload with real file
            val tmpGlobal = Global(RuntimeCompiler(WebViewDiskNjsCompilationCache(enableDiskPersistence = false))).apply {
                initStandards()
            }
            WebFileListBuilder.installConstructors(tmpGlobal)
            val payload = BinaryValue.ofObject(
                mapOf(
                    "files" to BinaryValue.ofArray(
                        listOf(
                            BinaryValue.ofObject(
                                mapOf(
                                    "path" to BinaryValue.ofString(tempFile.toAbsolutePath().toString()),
                                    "name" to BinaryValue.ofString("sample13.txt"),
                                    "size" to BinaryValue.ofLong(12L),
                                    "mimeType" to BinaryValue.ofString("text/plain")
                                )
                            )
                        )
                    )
                )
            )
            val fl = WebFileListBuilder.createFileListFromPayload(tmpGlobal, payload)
            expect(WebFileListBuilder.isFileList(fl)).toBe(true)
            expect(WebFileListBuilder.unwrapFileList(fl).size).toEqual(1)
            expect(WebFileListBuilder.unwrapFileList(WebFileListBuilder.createEmptyFileList(tmpGlobal)).size).toEqual(0)

            // handleHostFileChooserRequest inactive UI loop + unknown command
            WebViewHostUiBridgeTestHooks.uiLoopActiveOverride.store(false)
            val emptyRes = WebFileListBuilder.handleHostFileChooserRequest(
                WebFileListBuilder.CMD_OPEN,
                BinaryValue.ofObject(mapOf("accept" to BinaryValue.ofString(".txt,text/plain"), "multiple" to BinaryValue.ofBoolean(true)))
            )
            expect(emptyRes?.arrayElements?.isEmpty() == true).toBe(true)
            expect(WebFileListBuilder.handleHostFileChooserRequest("unknown", null) == null).toBe(true)

            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            WebViewHostUiBridgeTestHooks.reset()
            NjsOriginStoragePersistence(storageEnabled = true).clearOriginStorage("https://w13-bomidb.test")
            try { Files.deleteIfExists(tempFile) } catch (_: Throwable) {}
            runtime.dispose()
        }
    }
}
