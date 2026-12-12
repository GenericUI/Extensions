@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webview

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.NjsOriginStoragePersistence
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.compiler.RuntimeCompiler
import com.nexustools.njs.runtime.ArrayBuffer
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Uint8Array
import com.nexustools.njs.runtime.Uint8ClampedArray
import com.nexustools.njs.runtime.Undefined
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger

private fun createW14NetRuntime(
    jsErrors: MutableList<String> = ArrayList(),
    consoleMsgs: MutableList<String> = ArrayList(),
    storageEnabled: Boolean = true,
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
            WebViewCapabilities.FEATURE_WORKERS to true
        ),
        userAgentOverride = "Wave14NetAgent/1.0",
        onConsoleMessage = { lvl, msg, _, _ -> consoleMsgs.add("$lvl:$msg") },
        onJavaScriptError = { jsErrors.add(it) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = onHostBridgeCall,
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

private fun pumpW14Net(runtime: WebViewWorkerRuntime, expr: String, maxRounds: Int = 150) {
    for (i in 0 until maxRounds) {
        runtime.stepPeriodicTick(20f)
        runBlocking { delay(10L) }
        if (runtime.evaluateJavaScript(expr).second == "true") break
    }
}

@JestSuite
val wave14BridgeNetworkCryptoAndStorageCoverageSuite: JestSuiteNode = jestSuite("Wave14BridgeNetworkCryptoAndStorageCoverageTest") {

    it("covers NjsOriginStoragePersistence IDB persistence, disabled guards, and NJS BinaryValue edge cases", timeoutMs = 20_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val tempDir = Files.createTempDirectory("w14-origin-store")
        try {
            val persistence = NjsOriginStoragePersistence(
                storageEnabled = true,
                customStorageRootDir = tempDir.toAbsolutePath().toString()
            )
            val origin = "https://w14-persist.test:8443"

            // PersistedKey.Bin equals & hashCode branches
            val binA = NjsOriginStoragePersistence.PersistedKey.Bin(byteArrayOf(1, 2, 3))
            val binB = NjsOriginStoragePersistence.PersistedKey.Bin(byteArrayOf(1, 2, 3))
            val binC = NjsOriginStoragePersistence.PersistedKey.Bin(byteArrayOf(4, 5))
            expect(binA == binA).toBe(true)
            expect(binA == binB).toBe(true)
            expect(binA == binC).toBe(false)
            expect(binA.equals("not-bin")).toBe(false)
            expect(binA.hashCode() == binB.hashCode()).toBe(true)

            // loadIndexedDbDatabase & loadAllIndexedDbDatabases on missing dir/db
            expect(persistence.loadIndexedDbDatabase(origin, "missing") == null).toBe(true)
            expect(persistence.loadAllIndexedDbDatabases(origin).isEmpty()).toBe(true)
            expect(persistence.listIndexedDbDatabases(origin).isEmpty()).toBe(true)
            expect(persistence.deleteIndexedDbDatabase(origin, "missing")).toBe(false)

            // Save & reload complex database with all key types and keyPaths
            val db = NjsOriginStoragePersistence.PersistedDatabase(
                name = "db14",
                version = 3L,
                stores = listOf(
                    NjsOriginStoragePersistence.PersistedObjectStore(
                        name = "items",
                        keyPath = NjsOriginStoragePersistence.PersistedKeyPath(
                            NjsOriginStoragePersistence.KeyPathKind.COMPOUND,
                            listOf("a", "b")
                        ),
                        autoIncrement = false,
                        autoIncrementSeq = 0L,
                        indexes = listOf(
                            NjsOriginStoragePersistence.PersistedIndex(
                                name = "byTag",
                                keyPath = NjsOriginStoragePersistence.PersistedKeyPath(
                                    NjsOriginStoragePersistence.KeyPathKind.SINGLE,
                                    listOf("tag")
                                ),
                                multiEntry = true,
                                unique = false
                            )
                        ),
                        records = listOf(
                            NjsOriginStoragePersistence.PersistedRecord(
                                NjsOriginStoragePersistence.PersistedKey.Arr(
                                    listOf(
                                        NjsOriginStoragePersistence.PersistedKey.Num(1.0),
                                        NjsOriginStoragePersistence.PersistedKey.DateKey(1000.0),
                                        NjsOriginStoragePersistence.PersistedKey.Str("s"),
                                        binA
                                    )
                                ),
                                BinaryValue.ofObject(mapOf("tag" to BinaryValue.ofString("alpha")))
                            )
                        )
                    )
                )
            )
            persistence.saveIndexedDbDatabase(origin, db)
            val loaded = persistence.loadIndexedDbDatabase(origin, "db14")
            expect(loaded != null).toBe(true)
            expect(loaded!!.version).toEqual(3L)
            expect(loaded.stores.size).toEqual(1)
            expect(persistence.listIndexedDbDatabases(origin)).toEqual(listOf("db14" to 3L))

            // Non-.btf1 file in indexeddb directory is ignored by loadAllIndexedDbDatabases
            val originDir = persistence.originDirectoryPath(origin)
            val strayPath = java.io.File(java.io.File(originDir, "indexeddb"), "ignore.txt").toPath()
            Files.writeString(strayPath, "ignored")
            expect(persistence.loadAllIndexedDbDatabases(origin).size).toEqual(1)

            // localStorage + clearOriginStorage
            persistence.setLocalStorageItem(origin, "k1", "v1")
            persistence.removeLocalStorageItem(origin, "missing")
            persistence.removeLocalStorageItem(origin, "k1")
            expect(persistence.loadLocalStorage(origin).isEmpty()).toBe(true)
            expect(persistence.deleteIndexedDbDatabase(origin, "db14")).toBe(true)
            persistence.clearOriginStorage(origin)
            expect(Files.exists(java.io.File(originDir).toPath())).toBe(false)
            // Calling clearOriginStorage again when directory no longer exists
            persistence.clearOriginStorage(origin)

            // storageEnabled = false guards
            val disabled = NjsOriginStoragePersistence(
                storageEnabled = false,
                customStorageRootDir = tempDir.toAbsolutePath().toString()
            )
            disabled.saveLocalStorage(origin, mapOf("a" to "b"))
            disabled.setLocalStorageItem(origin, "a", "b")
            disabled.removeLocalStorageItem(origin, "a")
            disabled.clearLocalStorage(origin)
            expect(disabled.loadLocalStorage(origin).isEmpty()).toBe(true)
            disabled.saveIndexedDbDatabase(origin, db)
            expect(disabled.loadIndexedDbDatabase(origin, "db14") == null).toBe(true)
            expect(disabled.loadAllIndexedDbDatabases(origin).isEmpty()).toBe(true)
            expect(disabled.deleteIndexedDbDatabase(origin, "db14")).toBe(false)
            disabled.clearOriginStorage(origin)

            // jsValueToBinaryValue & binaryValueToJsValue edge cases
            val global = Global(RuntimeCompiler(WebViewDiskNjsCompilationCache(enableDiskPersistence = false))).apply {
                initStandards()
            }
            val undefBv = persistence.jsValueToBinaryValue(Undefined)
            expect(persistence.binaryValueToJsValue(global, undefBv) === Undefined).toBe(true)

            val clamped = Uint8ClampedArray.Instance(global, global.get("Uint8ClampedArray", Scopable.OR_NULL) as? Uint8ClampedArray, byteArrayOf(7, 8, 9))
            val clampedBv = persistence.jsValueToBinaryValue(clamped)
            val restoredClamped = persistence.binaryValueToJsValue(global, clampedBv) as Uint8ClampedArray.Instance
            expect(restoredClamped.length()).toEqual(3)

            // Standalone Uint8Array without bufferBacking + Uint8Array with bufferBacking
            val u8Standalone = Uint8Array.Instance(global, global.get("Uint8Array", Scopable.OR_NULL) as? Uint8Array, byteArrayOf(11, 22))
            val u8Bv = persistence.jsValueToBinaryValue(u8Standalone)
            expect(u8Bv.bytesOrNull()?.toList()).toEqual(listOf(11.toByte(), 22.toByte()))

            val abBacking = ArrayBuffer.Instance(global, null, byteArrayOf(31, 32, 33, 34))
            val u8Backed = Uint8Array.Instance(global, global.get("Uint8Array", Scopable.OR_NULL) as? Uint8Array, null, abBacking, 1, 2)
            val backedBv = persistence.jsValueToBinaryValue(u8Backed)
            expect(backedBv.bytesOrNull()?.toList()).toEqual(listOf(32.toByte(), 33.toByte()))

            // Polyfill ArrayBuffer shape (__bytes + byteLength, no size)
            val polyAb = GenericObject(global).apply {
                set("__bytes", u8Standalone)
                set("byteLength", global.wrap(2.0))
            }
            val polyBv = persistence.jsValueToBinaryValue(polyAb)
            val restoredAb = persistence.binaryValueToJsValue(global, polyBv)
            expect(restoredAb is ArrayBuffer.Instance).toBe(true)

            // Non-GenericObject BaseObject fallback
            val customBase = object : BaseObject by Undefined {
                override fun toString(): String = "custom-base-obj"
            }
            val customBv = persistence.jsValueToBinaryValue(customBase)
            expect(customBv.asString()).toEqual("custom-base-obj")
        } finally {
            try { tempDir.toFile().deleteRecursively() } catch (_: Throwable) {}
        }
    }

    it("covers NjsWritableStreamBridge TransformStream and WritableStream edge cases", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createW14NetRuntime(jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html><body><script>
                    window.__w14StreamDone = false;
                    var errs = 0;
                    function mustThrow(fn) { try { fn(); } catch (e) { errs++; } }
                    function runNoNewChecks() {
                        var cs = CountQueuingStrategy({ highWaterMark: 2 });
                        var bs = ByteLengthQueuingStrategy({ highWaterMark: 8 });
                        var u8 = new Uint8Array([1, 2, 3]);
                        var bsSz = bs.size(u8);
                        var bsNull = bs.size(null);
                        mustThrow(function() { WritableStreamDefaultController(); });
                        mustThrow(function() { TransformStreamDefaultController(); });
                        var wsCall = WritableStream();
                        var wrCall = WritableStreamDefaultWriter(wsCall);
                        wrCall.releaseLock();
                        var tsCall = TransformStream();
                        return cs.highWaterMark === 2 && bsSz === 3 && bsNull === undefined &&
                            typeof wsCall.getWriter === "function" && typeof tsCall.readable.getReader === "function";
                    }
                    var noNewOk = runNoNewChecks();

                    // Passthrough TransformStream + flush
                    var flushed = false;
                    var tsPass = new TransformStream({
                        flush: function(c) { flushed = true; c.enqueue("end"); }
                    });
                    var pw = tsPass.writable.getWriter();
                    var pr = tsPass.readable.getReader();
                    var passChunks = [];
                    function drainPass() {
                        return pr.read().then(function(r) {
                            if (r.done) return;
                            passChunks.push(r.value);
                            return drainPass();
                        });
                    }
                    var pDrain = drainPass();
                    pw.write("p1");
                    pw.write("p2");
                    pw.close();

                    // TransformStream readable.cancel invoking transformer.cancel (async) + writable.abort
                    var cancelReasons = [];
                    var tsCancel = new TransformStream({
                        cancel: function(reason) {
                            cancelReasons.push(reason);
                            return Promise.resolve();
                        }
                    });
                    var pRCancel = tsCancel.readable.cancel("r-cancel");

                    var tsAbort = new TransformStream({
                        cancel: function(reason) { cancelReasons.push(reason); }
                    });
                    var pWAbort = tsAbort.writable.abort("w-abort");

                    // TransformStream controller.error and writable.abort when cancel throws
                    var tsCancelThrow = new TransformStream({
                        cancel: function() { throw new Error("cancelBoom"); }
                    });
                    var pAbortThrow = tsCancelThrow.writable.abort("ab");
                    var tsRCancelThrow = new TransformStream({
                        cancel: function() { throw new Error("rcBoom"); }
                    });
                    var pRCancelThrow = tsRCancelThrow.readable.cancel("rc");

                    // WritableStream direct stream.close(), abort on closed stream, sink abort throwing synchronously
                    var wsDirect = new WritableStream({});
                    var pDirectClose = wsDirect.close().then(function() {
                        return wsDirect.abort("after-closed");
                    });
                    var wsAbortThrow = new WritableStream({
                        abort: function() { throw new Error("syncAbortErr"); }
                    });
                    var pSyncAbortRej = wsAbortThrow.abort("boom").catch(function(e) { return e.message; });

                    // TransformStream async transform rejection & sync throw in transform & flush
                    var tsSyncThrow = new TransformStream({
                        transform: function() { throw new Error("txSync"); }
                    });
                    var wSyncThrow = tsSyncThrow.writable.getWriter();
                    var pTxSync = wSyncThrow.write("x").catch(function(e) { return e.message; });
                    var rTxSync = tsSyncThrow.readable.getReader().read().catch(function(e) { return e.message; });

                    var tsFlushThrow = new TransformStream({
                        flush: function() { throw new Error("flSync"); }
                    });
                    var wFlThrow = tsFlushThrow.writable.getWriter();
                    var pFlSync = wFlThrow.close().catch(function(e) { return e.message; });
                    var rFlSync = tsFlushThrow.readable.getReader().read().catch(function(e) { return e.message; });

                    // TransformStream controller.enqueue after close
                    var tsTerm = new TransformStream({
                        start: function(c) {
                            c.terminate();
                            try { c.enqueue("late"); } catch (e) { errs++; }
                        }
                    });

                    // WritableStream async close rejection and sync write throw
                    var wsSyncWrite = new WritableStream({
                        write: function() { throw new Error("wrSync"); }
                    });
                    var wrSyncW = wsSyncWrite.getWriter();
                    var pWrSync = wrSyncW.write("a").catch(function(e) { return e.message; });

                    var wsAsyncCloseRej = new WritableStream({
                        close: function() { return Promise.reject(new Error("clRej")); }
                    });
                    var wrClRej = wsAsyncCloseRej.getWriter();
                    var pClRej = wrClRej.close().catch(function(e) { return e.message; });

                    Promise.all([
                        pDrain, pRCancel, pWAbort,
                        pAbortThrow.catch(function(e) { return e.message; }),
                        pRCancelThrow.catch(function(e) { return e.message; }),
                        pDirectClose, pSyncAbortRej, pTxSync, rTxSync, pFlSync, rFlSync, pWrSync, pClRej
                    ]).then(function(res) {
                        window.__w14StreamRes = [
                            errs, noNewOk, flushed, passChunks.join(","),
                            cancelReasons.join(","), res[3], res[4], res[6],
                            res[7], res[8], res[9], res[10], res[11], res[12]
                        ].join("|");
                        window.__w14StreamDone = true;
                    });
                </script></body></html>
            """.trimIndent()
            runtime.loadHtml(html, "https://w14-stream.test/index.html")
            pumpW14Net(runtime, "window.__w14StreamDone === true")
            val (_, out) = runtime.evaluateJavaScript("window.__w14StreamRes")
            expect(out).toEqual("3|true|true|p1,p2,end|r-cancel,w-abort|cancelBoom|rcBoom|syncAbortErr|txSync|txSync|flSync|flSync|wrSync|clRej")
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsWebCryptoBridge error branches, EC/RSA/Ed25519 JWK/SPKI/PKCS8, unwrapKey, deriveBits/Key", timeoutMs = 25_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createW14NetRuntime(jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html><body><script>
                    window.__w14CryptoDone = false;
                    var syncErrs = 0;
                    function mustThrow(fn) { try { fn(); } catch (e) { syncErrs++; } }
                    function runSyncChecks() {
                        mustThrow(function() { new SubtleCrypto(); });
                        mustThrow(function() { new Crypto(); });
                        mustThrow(function() { new CryptoKey(); });
                        mustThrow(function() { crypto.getRandomValues(); });
                        mustThrow(function() { crypto.getRandomValues(new Float32Array(2)); });
                        mustThrow(function() { crypto.getRandomValues({}); });
                        mustThrow(function() { crypto.getRandomValues(new Uint8Array(65537)); });
                        var u16 = new Uint16Array(2);
                        var u32 = new Uint32Array(2);
                        crypto.getRandomValues(u16);
                        crypto.getRandomValues(u32);
                        return u16.length === 2 && u32.length === 2;
                    }
                    var syncOk = runSyncChecks();
                    var rejCount = 0;
                    function expectReject(p) {
                        return p.then(function() { return false; }, function() { rejCount++; return true; });
                    }

                    var checks = [];
                    checks.push(expectReject(crypto.subtle.digest("SHA-256", "not-a-buffer")));
                    checks.push(expectReject(crypto.subtle.importKey("badfmt", new Uint8Array(16), "AES-GCM", true, ["encrypt"])));
                    checks.push(expectReject(crypto.subtle.importKey("raw", new Uint8Array(5), "AES-GCM", true, ["encrypt"])));
                    checks.push(expectReject(crypto.subtle.importKey("raw", new Uint8Array(16), "RSA-OAEP", true, ["encrypt"])));
                    checks.push(expectReject(crypto.subtle.importKey("spki", new Uint8Array(16), "ECDSA", true, ["verify"])));
                    checks.push(expectReject(crypto.subtle.importKey("spki", new Uint8Array(16), "AES-GCM", true, ["encrypt"])));
                    checks.push(expectReject(crypto.subtle.importKey("jwk", "not-obj", "HMAC", true, ["sign"])));
                    checks.push(expectReject(crypto.subtle.generateKey({ name: "RSA-OAEP", modulusLength: 512, hash: "SHA-256" }, true, ["encrypt", "decrypt"])));
                    checks.push(expectReject(crypto.subtle.generateKey({ name: "UNKNOWN" }, true, ["encrypt"])));
                    checks.push(expectReject(crypto.subtle.encrypt("AES-GCM", {}, new Uint8Array(4))));

                    // ECDSA P-384 + P-521 sign/verify + JWK export + SPKI/PKCS8 re-import + raw export
                    var pEc384 = crypto.subtle.generateKey({ name: "ECDSA", namedCurve: "P-384" }, true, ["sign", "verify"]).then(function(kp) {
                        return crypto.subtle.sign({ name: "ECDSA", hash: "SHA-384" }, kp.privateKey, new Uint8Array([1, 2, 3])).then(function(sig) {
                            return Promise.all([
                                crypto.subtle.verify({ name: "ECDSA", hash: "SHA-384" }, kp.publicKey, sig, new Uint8Array([1, 2, 3])),
                                expectReject(crypto.subtle.verify({ name: "ECDSA", hash: "SHA-384" }, kp.privateKey, sig, new Uint8Array([1, 2, 3]))),
                                expectReject(crypto.subtle.exportKey("raw", kp.privateKey)),
                                expectReject(crypto.subtle.exportKey("unknown", kp.publicKey)),
                                crypto.subtle.exportKey("jwk", kp.privateKey).then(function(jwk) {
                                    return Promise.all([
                                        crypto.subtle.importKey("jwk", jwk, { name: "ECDSA", namedCurve: "P-384" }, true, ["sign"]),
                                        expectReject(crypto.subtle.importKey("jwk", jwk, "HMAC", true, ["sign"]))
                                    ]);
                                })
                            ]);
                        });
                    });
                    checks.push(pEc384);

                    // Ed25519 sign/verify + JWK import error + raw export
                    var pEd = crypto.subtle.generateKey("Ed25519", true, ["sign", "verify"]).then(function(kp) {
                        return crypto.subtle.sign("Ed25519", kp.privateKey, new Uint8Array([4, 5])).then(function(sig) {
                            return Promise.all([
                                crypto.subtle.verify("Ed25519", kp.publicKey, sig, new Uint8Array([4, 5])),
                                expectReject(crypto.subtle.sign("Ed25519", kp.publicKey, new Uint8Array([4, 5]))),
                                expectReject(crypto.subtle.verify("Ed25519", kp.privateKey, sig, new Uint8Array([4, 5]))),
                                crypto.subtle.exportKey("raw", kp.publicKey).then(function(raw) { return raw.byteLength === 32; }),
                                expectReject(crypto.subtle.importKey("jwk", { kty: "OKP", crv: "Ed25519", x: "AA" }, "Ed25519", true, ["verify"]))
                            ]);
                        });
                    }, function() { return true; });
                    checks.push(pEd);

                    // RSASSA-PKCS1-v1_5 sign/verify + unwrapKey with jwk + AES-KW errors
                    var pRsa = crypto.subtle.generateKey({ name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, hash: "SHA-256" }, true, ["sign", "verify"]).then(function(kp) {
                        return crypto.subtle.sign("RSASSA-PKCS1-v1_5", kp.privateKey, new Uint8Array([7, 8])).then(function(sig) {
                            return Promise.all([
                                crypto.subtle.verify("RSASSA-PKCS1-v1_5", kp.publicKey, sig, new Uint8Array([7, 8])),
                                expectReject(crypto.subtle.sign("RSASSA-PKCS1-v1_5", kp.publicKey, new Uint8Array([7, 8]))),
                                expectReject(crypto.subtle.verify("RSASSA-PKCS1-v1_5", kp.privateKey, sig, new Uint8Array([7, 8]))),
                                expectReject(crypto.subtle.exportKey("raw", kp.publicKey)),
                                expectReject(crypto.subtle.importKey("jwk", { kty: "RSA", n: "AQAB", e: "AQAB", d: "AQAB" }, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, true, ["sign"]))
                            ]);
                        });
                    });
                    checks.push(pRsa);

                    // AES-KW + AES-GCM wrapKey/unwrapKey (jwk & raw) + AES-KW errors
                    var pSym = Promise.all([
                        crypto.subtle.generateKey({ name: "AES-KW", length: 256 }, true, ["wrapKey", "unwrapKey"]),
                        crypto.subtle.generateKey({ name: "AES-GCM", length: 256 }, true, ["wrapKey", "unwrapKey"]),
                        crypto.subtle.generateKey({ name: "AES-GCM", length: 128 }, true, ["encrypt", "decrypt"])
                    ]).then(function(keys) {
                        var kwKey = keys[0];
                        var gcmWrapKey = keys[1];
                        var aesKey = keys[2];
                        var iv = new Uint8Array(12);
                        return Promise.all([
                            crypto.subtle.wrapKey("jwk", aesKey, gcmWrapKey, { name: "AES-GCM", iv: iv }).then(function(wrappedJwk) {
                                return crypto.subtle.unwrapKey("jwk", wrappedJwk, gcmWrapKey, { name: "AES-GCM", iv: iv }, "AES-GCM", true, ["encrypt", "decrypt"]);
                            }),
                            crypto.subtle.wrapKey("raw", aesKey, kwKey, "AES-KW").then(function(wrappedRaw) {
                                return crypto.subtle.unwrapKey("raw", wrappedRaw, kwKey, "AES-KW", "AES-GCM", true, ["encrypt", "decrypt"]);
                            }),
                            expectReject(crypto.subtle.encrypt("AES-KW", kwKey, new Uint8Array(7))),
                            expectReject(crypto.subtle.decrypt("AES-KW", kwKey, new Uint8Array(7))),
                            expectReject(crypto.subtle.encrypt("AES-GCM", kwKey, new Uint8Array(8))),
                            expectReject(crypto.subtle.decrypt("AES-GCM", kwKey, new Uint8Array(8)))
                        ]);
                    });
                    checks.push(pSym);

                    var pDerive = crypto.subtle.importKey("raw", new Uint8Array([1, 2, 3, 4]), "PBKDF2", false, ["deriveBits", "deriveKey"]).then(function(baseKey) {
                        return Promise.all([
                            expectReject(crypto.subtle.deriveBits({ name: "PBKDF2", salt: new Uint8Array(4), iterations: 10, hash: "SHA-256" }, baseKey, 7)),
                            expectReject(crypto.subtle.deriveBits({ name: "HKDF", salt: new Uint8Array(4), info: new Uint8Array(2), hash: "SHA-256" }, baseKey, 128)),
                            crypto.subtle.deriveKey(
                                { name: "PBKDF2", salt: new Uint8Array(4), iterations: 10, hash: "SHA-256" },
                                baseKey,
                                { name: "HMAC", hash: "SHA-256" },
                                true,
                                ["sign", "verify"]
                            ).then(function(hmacKey) {
                                return crypto.subtle.verify("HMAC", hmacKey, new Uint8Array(32), new Uint8Array([1, 2]));
                            }),
                            expectReject(crypto.subtle.deriveKey(
                                { name: "PBKDF2", salt: new Uint8Array(4), iterations: 10, hash: "SHA-256" },
                                baseKey,
                                { name: "RSA-OAEP", hash: "SHA-256" },
                                true,
                                ["encrypt"]
                            ))
                        ]);
                    });
                    checks.push(pDerive);

                    Promise.all(checks).then(function() {
                        window.__w14CryptoRes = [syncErrs, syncOk, rejCount >= 18].join("|");
                        window.__w14CryptoDone = true;
                    });
                </script></body></html>
            """.trimIndent()
            runtime.loadHtml(html, "https://w14-crypto.test/index.html")
            pumpW14Net(runtime, "window.__w14CryptoDone === true", maxRounds = 200)
            val (_, out) = runtime.evaluateJavaScript("window.__w14CryptoRes")
            expect(out).toEqual("7|true|true")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsIndexedDbBridge cursor tie-breaks, key/tx errors, DOMStringList, and structured clone paths", timeoutMs = 20_000L) {
        val idbCleanup = NjsOriginStoragePersistence()
        idbCleanup.deleteIndexedDbDatabase("https://w14-idb.test", "w14IdbMain")
        idbCleanup.deleteIndexedDbDatabase("https://w14-idb.test", "w14AbortDb")
        val jsErrors = ArrayList<String>()
        val runtime = createW14NetRuntime(jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html><body><script>
                    window.__w14IdbDone = false;
                    var errs = 0;
                    function mustThrow(fn) { try { fn(); } catch (e) { errs++; } }
                    function runSyncIdbChecks() {
                        var ev = IDBVersionChangeEvent("upgradeneeded", { oldVersion: 1, newVersion: 2 });
                        var evOk = ev.type === "upgradeneeded" && ev.oldVersion === 1 && ev.newVersion === 2 && ev.dataLoss === "none";
                        mustThrow(function() { new IDBDatabase(); });
                        mustThrow(function() { IDBRequest(); });
                        return evOk;
                    }
                    var evOk = runSyncIdbChecks();

                    var openReq = indexedDB.open("w14IdbMain", 1);
                    openReq.onupgradeneeded = function(e) {
                        var db = e.target.result;
                        var sOut = db.createObjectStore("outStore", { autoIncrement: true });
                        sOut.createIndex("byK", "k", { unique: false });
                        var sKey = db.createObjectStore("kpStore", { keyPath: "id" });
                        var sComp = db.createObjectStore("compStore", { keyPath: ["a", "b"] });
                        var sPlain = db.createObjectStore("plainStore");
                        mustThrow(function() { db.deleteObjectStore("noSuchStore"); });
                        var names = db.objectStoreNames;
                        window.__w14ListCheck = names[0] !== undefined && names.item(0) !== null && names.contains("outStore") && names.length >= 4 && Array.from(names).length >= 4;
                    };

                    openReq.onsuccess = function(e) {
                        var db = e.target.result;
                        mustThrow(function() { db.createObjectStore("lateStore"); });
                        mustThrow(function() { db.deleteObjectStore("outStore"); });
                        var tx = db.transaction(["outStore", "kpStore", "compStore", "plainStore"], "readwrite");
                        var sOut = tx.objectStore("outStore");
                        var sKey = tx.objectStore("kpStore");
                        var sComp = tx.objectStore("compStore");
                        var sPlain = tx.objectStore("plainStore");
                        mustThrow(function() { sOut.index("missingIdx"); });
                        mustThrow(function() { sPlain.put({ x: 1 }); });
                        mustThrow(function() { sKey.put({ id: 1 }, 99); });
                        mustThrow(function() { sComp.put({ a: 1 }); });
                        mustThrow(function() { sOut.openCursor(null, "invalidDir"); });

                        // Explicit numeric key advancing autoIncrementSeq, clamped array key, cyclic object
                        var cyc = { name: "cyc" };
                        cyc.self = cyc;
                        var u8Sub = new Uint8Array(new ArrayBuffer(6), 1, 3);
                        u8Sub[0] = 9; u8Sub[1] = 8; u8Sub[2] = 7;
                        var clamped = new Uint8ClampedArray([5, 6]);
                        sOut.put({ k: "dup", dt: new Date(5000), buf: new ArrayBuffer(3), sub: u8Sub, cl: clamped, cyc: cyc }, 10);
                        sOut.put({ k: "dup", tag: "second" });
                        sOut.put({ k: "dup", tag: "third" });
                        sPlain.put({ val: "clamped-key" }, new Uint8ClampedArray([1, 2]));

                        // Reverse cursor with continue(targetKey)
                        var idx = sOut.index("byK");
                        var revItems = [];
                        var revReq = idx.openCursor(null, "prev");
                        var stepped = false;
                        revReq.onsuccess = function(ev) {
                            var c = ev.target.result;
                            if (c) {
                                revItems.push(c.primaryKey);
                                if (!stepped) {
                                    stepped = true;
                                    c.continue("dup");
                                } else {
                                    c.continue();
                                }
                            }
                        };

                        tx.oncomplete = function() {
                            mustThrow(function() { tx.abort(); });
                            mustThrow(function() { sOut.index("byK"); });
                            mustThrow(function() { sOut.put({ k: "late" }); });
                            mustThrow(function() { idx.get("dup"); });

                            // Readonly cursor update/delete throws ReadOnlyError; aborting upgradeneeded triggers AbortError
                            var roTx = db.transaction("outStore", "readonly");
                            var roStore = roTx.objectStore("outStore");
                            var roCur = roStore.openCursor();
                            roCur.onsuccess = function(cev) {
                                var c = cev.target.result;
                                if (c) {
                                    mustThrow(function() { c.update({ k: "x" }); });
                                    mustThrow(function() { c.delete(); });
                                }
                            };
                            roTx.oncomplete = function() {
                                db.close();
                                var abReq = indexedDB.open("w14AbortDb", 1);
                                abReq.onupgradeneeded = function(ue) {
                                    ue.target.transaction.abort();
                                };
                                abReq.onerror = function(ee) {
                                    window.__w14IdbRes = [errs, evOk, window.__w14ListCheck, revItems.join(","), ee.target.error.name].join("|");
                                    window.__w14IdbDone = true;
                                };
                            };
                        };
                    };
                </script></body></html>
            """.trimIndent()
            runtime.loadHtml(html, "https://w14-idb.test/index.html")
            pumpW14Net(runtime, "window.__w14IdbDone === true")
            val (_, out) = runtime.evaluateJavaScript("window.__w14IdbRes")
            expect(out).toEqual("16|true|true|12,11,10|AbortError")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
            idbCleanup.deleteIndexedDbDatabase("https://w14-idb.test", "w14IdbMain")
            idbCleanup.deleteIndexedDbDatabase("https://w14-idb.test", "w14AbortDb")
        }
    }

    it("covers NjsNetworkAndHostBridge CORS preflight, XHR abort/json, Request/Response streams, and iframe guards", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val consoleMsgs = ArrayList<String>()
        val runtime = createW14NetRuntime(jsErrors, consoleMsgs)
        try {
            val corsApiCalls = AtomicInteger(0)
            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                when {
                    reqUrl.endsWith("/cors-api") -> {
                        val n = corsApiCalls.incrementAndGet()
                        if (n == 1) {
                            WebResourceResult(
                                url = reqUrl,
                                status = 204,
                                statusText = "No Content",
                                mimeType = "text/plain",
                                headers = mapOf(
                                    "access-control-allow-origin" to "https://w14-net.test",
                                    "access-control-allow-methods" to "PUT, GET",
                                    "access-control-allow-headers" to "x-custom"
                                ),
                                bytes = ByteArray(0)
                            )
                        } else {
                            WebResourceResult(
                                url = reqUrl,
                                status = 200,
                                statusText = "OK",
                                mimeType = "text/plain",
                                headers = mapOf("access-control-allow-origin" to "https://w14-net.test"),
                                bytes = "cors-ok".encodeToByteArray()
                            )
                        }
                    }
                    reqUrl.endsWith("/cors-deny") -> {
                        WebResourceResult(
                            url = reqUrl,
                            status = 200,
                            statusText = "OK",
                            mimeType = "text/plain",
                            headers = emptyMap(),
                            bytes = "blocked".encodeToByteArray()
                        )
                    }
                    reqUrl.endsWith("/bad-json") -> {
                        WebResourceResult(
                            url = reqUrl,
                            status = 200,
                            statusText = "OK",
                            mimeType = "application/json",
                            bytes = "{not-json".encodeToByteArray()
                        )
                    }
                    reqUrl.endsWith("/hidden-frame.html") -> {
                        WebResourceResult(
                            url = reqUrl,
                            status = 200,
                            statusText = "OK",
                            mimeType = "text/html",
                            bytes = "<!DOCTYPE html><html><body><p id='hf'>Hidden14</p></body></html>".encodeToByteArray()
                        )
                    }
                    else -> WebResourceResult(reqUrl, 200, "OK", "text/plain", bytes = "plain-ok".encodeToByteArray())
                }
            }

            val html = """
                <!DOCTYPE html>
                <html>
                <head>
                    <meta http-equiv="Content-Security-Policy" content="default-src * 'unsafe-inline'; frame-src 'self' https://w14-net.test;">
                </head>
                <body>
                    <iframe id="ifrSelf" src="https://w14-net.test/index.html"></iframe>
                    <iframe id="ifrCsp" src="https://blocked-csp.test/frame.html"></iframe>
                    <iframe id="ifrHidden" src="/hidden-frame.html" style="display:none;"></iframe>
                    <script>
                        window.__w14NetDone = false;
                        var errs = 0;
                        function mustThrow(fn) { try { fn(); } catch (e) { errs++; } }
                        function runBodyAndHeadersChecks() {
                            var badIter = {};
                            badIter[Symbol.iterator] = function() {
                                var sent = false;
                                return {
                                    next: function() {
                                        if (!sent) { sent = true; return { value: ["only-one"], done: false }; }
                                        return { done: true };
                                    }
                                };
                            };
                            mustThrow(function() { new Headers(badIter); });
                            var hCall = Headers([["x-k", "v"]]);
                            var bCall = Blob(["ab"], { type: "TEXT/PLAIN" });
                            var fCall = File(["cd"], "f.txt", { type: "text/plain" });
                            var fdCall = FormData();
                            var frCall = FileReader();
                            var usp = new URLSearchParams("a=1&b=2");
                            var respUsp = new Response(usp);
                            var ct = respUsp.headers.get("content-type");
                            var req1 = new Request("https://w14-net.test/echo", { method: "POST", body: "abc" });
                            var req2 = new Request(req1);
                            mustThrow(function() { new Request(req1); });
                            window.postMessage("hi", { targetOrigin: "https://other.test" });
                            return hCall.get("x-k") === "v" && bCall.type === "text/plain" &&
                                fCall.name === "f.txt" && typeof fdCall.get === "function" &&
                                frCall.EMPTY === 0 && ct.indexOf("application/x-www-form-urlencoded") >= 0 &&
                                req2.url === "https://w14-net.test/echo";
                        }
                        var syncOk = runBodyAndHeadersChecks();

                        // CORS preflight fetch + denied CORS fetch + denied CORS XHR
                        var pCorsOk = fetch("https://api14.test/cors-api", {
                            method: "PUT",
                            headers: { "x-custom": "1" },
                            body: "payload"
                        }).then(function(r) { return r.text(); });

                        var pCorsDeny = fetch("https://api14.test/cors-deny", { mode: "cors" })
                            .then(function() { return "unexpected"; }, function() { return "cors-blocked"; });

                        // Stream pipeTo error path (missing getWriter)
                        var rsErrPipe = new ReadableStream({ start: function(c) { c.enqueue("a"); c.close(); } });
                        var pPipeErr = rsErrPipe.pipeTo({}).then(function() { return "unexpected"; }, function() { return "pipe-err"; });

                        // XHR invalid JSON response + XHR CORS block + XHR upload abort
                        var xhrJsonRes = "pending";
                        var xhrJson = new XMLHttpRequest();
                        xhrJson.open("GET", "https://w14-net.test/bad-json");
                        xhrJson.responseType = "json";
                        xhrJson.onload = function() {
                            xhrJsonRes = (xhrJson.response === null) ? "null-json" : "non-null";
                        };
                        xhrJson.send();

                        var xhrCorsRes = "pending";
                        var xhrCors = new XMLHttpRequest();
                        xhrCors.open("GET", "https://api14.test/cors-deny");
                        xhrCors.onerror = function() { xhrCorsRes = "xhr-cors-err"; };
                        xhrCors.send();

                        var xhrAbortedEvents = [];
                        var xhrAb = new XMLHttpRequest();
                        xhrAb.open("POST", "https://w14-net.test/slow");
                        xhrAb.upload.onloadstart = function() { xhrAb.abort(); };
                        xhrAb.upload.onabort = function() { xhrAbortedEvents.push("up-abort"); };
                        xhrAb.upload.onloadend = function() { xhrAbortedEvents.push("up-end"); };
                        xhrAb.onabort = function() { xhrAbortedEvents.push("xhr-abort"); };
                        xhrAb.send("upload-body");

                        Promise.all([pCorsOk, pCorsDeny, pPipeErr]).then(function(arr) {
                            window.__w14FetchParts = arr.join(",");
                            window.__w14NetReady = true;
                        });
                        window.__w14NetPoll = function() {
                            return window.__w14NetReady === true && xhrJsonRes !== "pending" && xhrCorsRes !== "pending" && xhrAbortedEvents.indexOf("xhr-abort") >= 0;
                        };
                        window.__w14NetSummary = function() {
                            return [errs, syncOk, window.__w14FetchParts, xhrJsonRes, xhrCorsRes, xhrAbortedEvents.join(",")].join("|");
                        };
                    </script>
                </body></html>
            """.trimIndent()
            runtime.loadHtml(html, "https://w14-net.test/index.html")
            pumpW14Net(runtime, "window.__w14NetPoll() === true")

            val (_, out) = runtime.evaluateJavaScript("window.__w14NetSummary()")
            expect(out).toEqual("2|true|cors-ok,cors-blocked,pipe-err|null-json|xhr-cors-err|up-abort,up-end,xhr-abort")
            expect(corsApiCalls.get()).toEqual(2)
            expect(consoleMsgs.any { it.contains("recursive self-referential <iframe>") }).toBe(true)
            expect(consoleMsgs.any { it.contains("Content-Security-Policy (frame-src)") }).toBe(true)
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }
}
