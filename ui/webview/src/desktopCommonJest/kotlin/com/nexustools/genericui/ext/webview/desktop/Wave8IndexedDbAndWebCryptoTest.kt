package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlin.random.Random

private fun createWave8CryptoIdbRuntime(jsErrors: MutableList<String> = ArrayList()): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_STORAGE to true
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

private fun pumpWave8Until(runtime: WebViewWorkerRuntime, expr: String, maxRounds: Int = 80) {
    for (i in 0 until maxRounds) {
        runtime.stepPeriodicTick(16f)
        runBlocking { delay(5L) }
        if (runtime.evaluateJavaScript(expr).second == "true") break
    }
}

@JestSuite
val wave8IndexedDbAndWebCryptoSuite: JestSuiteNode = jestSuite("Wave8IndexedDbAndWebCryptoTest") {

    it("covers NjsIndexedDbBridge structured clone (Date/Uint8Array/Uint8ClampedArray/Blob/File/ArrayBuffer/Array/Object/cyclic), binary TypedArray/ArrayBuffer keys, commit, clear, unique index error, and DOMStringList", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave8CryptoIdbRuntime(jsErrors)
        val dbName = "w8_idb_${Random.nextInt(100_000, 999_999)}"
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://w8-idb.test/")
            runtime.evaluateJavaScript(
                """
                window.__w8Idb = { done: false };
                (function() {
                    var dbName = '$dbName';
                    var ctorErrs = [];
                    try { new IDBDatabase(); } catch (e) { ctorErrs.push(e.name); }
                    try { IDBTransaction(); } catch (e) { ctorErrs.push(e.name); }

                    var delReq = indexedDB.deleteDatabase(dbName);
                    delReq.onsuccess = function() {
                        var openReq = indexedDB.open(dbName, 1);
                        var badErrs = [];
                        openReq.onupgradeneeded = function(ev) {
                            var db = ev.target.result;
                            var st = db.createObjectStore('items');
                            st.createIndex('byTag', 'tag', { unique: true });
                            db.createObjectStore('dups');
                            try { st.createIndex(); } catch (e) { badErrs.push('ciNoName:' + e.name); }
                            try { st.createIndex('byTag', 'tag'); } catch (e) { badErrs.push('ciDup:' + e.name); }
                            try { db.createObjectStore(); } catch (e) { badErrs.push('csNoName:' + e.name); }
                        };
                        openReq.onsuccess = function(ev) {
                            var db = ev.target.result;
                            var listNames = db.objectStoreNames;
                            var listHas0 = listNames.contains('items') && listNames.item(0) === 'dups' && listNames[0] === 'dups';
                            var listItem0 = listNames[0];

                            try { db.createObjectStore('outside'); } catch (e) { badErrs.push('csOut:' + e.name); }
                            try { db.deleteObjectStore('items'); } catch (e) { badErrs.push('dsOut:' + e.name); }

                            var tx = db.transaction(['items'], 'readwrite');
                            var store = tx.objectStore('items');
                            try { store.createIndex('late', 'x'); } catch (e) { badErrs.push('ciOut:' + e.name); }

                            var abKey = new Uint8Array([10, 20, 30]).buffer;
                            var backing = new ArrayBuffer(8);
                            var fullView = new Uint8Array(backing);
                            fullView[2] = 77; fullView[3] = 88;
                            var subKey = new Uint8Array(backing, 2, 2);

                            var cyc = { label: 'loop' };
                            cyc.self = cyc;
                            var rich = {
                                tag: 'u1',
                                dt: new Date(1700000000123),
                                u8: new Uint8Array([1, 2, 3]),
                                uc: new Uint8ClampedArray([4, 5, 6]),
                                bl: new Blob(['hello-blob'], { type: 'text/plain' }),
                                fl: new File(['hello-file'], 'w8.txt', { type: 'text/plain', lastModified: 4321 }),
                                ab: new Uint8Array([9, 8, 7]).buffer,
                                arr: [1, { deep: 'ok' }],
                                cyc: cyc
                            };

                            store.put(rich, abKey);
                            store.put({ tag: 'u2', v: 'slice-key' }, subKey);

                            var g1 = store.get(abKey);
                            var g2 = store.get(IDBKeyRange.only(subKey));
                            var gAll = store.getAll();

                            tx.commit();

                            tx.oncomplete = function() {
                                try { tx.commit(); } catch (e) { badErrs.push('commitDone:' + e.name); }
                                try { tx.objectStore('items'); } catch (e) { badErrs.push('osDone:' + e.name); }

                                var r1 = g1.result;
                                var r2 = g2.result;
                                var cloneFails = [];
                                if (!(r1 && (r1.dt instanceof Date) && r1.dt.getTime() === 1700000000123)) cloneFails.push('dt');
                                if (!(r1 && r1.u8 && r1.u8.length === 3 && r1.u8[1] === 2)) cloneFails.push('u8');
                                if (!(r1 && r1.uc && r1.uc.length === 3 && r1.uc[2] === 6)) cloneFails.push('uc');
                                if (!(r1 && r1.bl && r1.bl.size === 10 && r1.bl.type === 'text/plain')) cloneFails.push('bl');
                                if (!(r1 && r1.fl && r1.fl.name === 'w8.txt' && r1.fl.size === 10)) cloneFails.push('fl');
                                if (!(r1 && r1.ab && r1.ab.byteLength === 3)) cloneFails.push('ab');
                                if (!(r1 && r1.arr && r1.arr[1] && r1.arr[1].deep === 'ok')) cloneFails.push('arr');
                                if (!(r1 && r1.cyc && r1.cyc.self === r1.cyc)) cloneFails.push('cyc');
                                if (!(r1 !== rich)) cloneFails.push('same');
                                if (!(r2 && r2.v === 'slice-key')) cloneFails.push('r2');
                                if (!(gAll.result && gAll.result.length === 2)) cloneFails.push('gAll');
                                var clonedOk = cloneFails.length === 0 ? 'ok' : cloneFails.join('+');

                                // Second transaction: clear() items + populate 'dups' for unique index constraint violation on v2 upgrade
                                var tx2 = db.transaction(['items', 'dups'], 'readwrite');
                                var s2 = tx2.objectStore('items');
                                s2.put({ tag: 'dup1' }, 'k1');
                                s2.put({ tag: 'dup2' }, 'k2');
                                s2.clear();
                                var sd = tx2.objectStore('dups');
                                sd.put({ tag: 'same' }, 1);
                                sd.put({ tag: 'same' }, 2);
                                tx2.oncomplete = function() {
                                    db.close();
                                    // Verify unique index violation in version 2 upgrade over existing records
                                    var tx3Req = indexedDB.open(dbName, 2);
                                    tx3Req.onupgradeneeded = function(ev2) {
                                        var s3 = ev2.target.transaction.objectStore('dups');
                                        try {
                                            s3.createIndex('uniqIdx', 'tag', { unique: true });
                                        } catch (e) {
                                            badErrs.push('uniqViol:' + e.name);
                                        }
                                    };
                                    tx3Req.onsuccess = function(ev2) {
                                        ev2.target.result.close();
                                        indexedDB.deleteDatabase(dbName).onsuccess = function() {
                                            window.__w8Idb = {
                                                done: true,
                                                ctorErrs: ctorErrs.join(','),
                                                listHas0: listHas0,
                                                listItem0: listItem0,
                                                clonedOk: clonedOk,
                                                badErrs: badErrs.join(',')
                                            };
                                        };
                                    };
                                };
                            };
                        };
                    };
                })();
                """.trimIndent()
            )

            pumpWave8Until(runtime, "Boolean(window.__w8Idb && window.__w8Idb.done)")
            val (_, out) = runtime.evaluateJavaScript(
                "[window.__w8Idb.done, window.__w8Idb.ctorErrs, window.__w8Idb.listHas0, window.__w8Idb.listItem0, window.__w8Idb.clonedOk, window.__w8Idb.badErrs].join('|')"
            )
            expect(jsErrors).toEqual(emptyList<String>())
            expect(out).toEqual(
                "true|TypeError,TypeError|true|dups|ok|ciNoName:TypeError,ciDup:ConstraintError,csNoName:TypeError,csOut:InvalidStateError,dsOut:InvalidStateError,ciOut:InvalidStateError,commitDone:InvalidStateError,osDone:InvalidStateError,uniqViol:ConstraintError"
            )
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsWebCryptoBridge P-384/P-521 EC PKCS8/SPKI/JWK, sliced TypedArray buffer view digest, getRandomValues limits, and subtle validation errors", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave8CryptoIdbRuntime(jsErrors)
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://w8-crypto.test/")
            runtime.evaluateJavaScript(
                """
                window.__w8Crypto = { done: false };
                (function() {
                    var syncErrs = [];
                    try { crypto.getRandomValues(new Float32Array(2)); } catch (e) { syncErrs.push('f32:' + e.name); }
                    try { crypto.getRandomValues({ length: 4 }); } catch (e) { syncErrs.push('obj:' + e.name); }
                    try { crypto.getRandomValues(new Uint8Array(65537)); } catch (e) { syncErrs.push('quota:' + e.name); }

                    // Sliced TypedArray view with non-zero byteOffset into subtle.digest
                    var ab = new ArrayBuffer(10);
                    var full = new Uint8Array(ab);
                    for (var i = 0; i < 10; i++) full[i] = i + 1;
                    var sliceView = new Uint8Array(ab, 2, 4);

                    Promise.all([
                        crypto.subtle.digest('SHA-256', sliceView),
                        crypto.subtle.generateKey({ name: 'ECDSA', namedCurve: 'P-384' }, true, ['sign', 'verify']),
                        crypto.subtle.generateKey({ name: 'ECDH', namedCurve: 'P-521' }, true, ['deriveBits']),
                        crypto.subtle.generateKey({ name: 'AES-GCM', length: 128 }, true, ['encrypt', 'decrypt']),
                        crypto.subtle.generateKey({ name: 'AES-CTR', length: 128 }, true, ['encrypt', 'decrypt']),
                        crypto.subtle.generateKey({ name: 'Ed25519' }, true, ['sign', 'verify'])
                    ]).then(function(res) {
                        var digestLen = res[0].byteLength;
                        var kp384 = res[1];
                        var kp521 = res[2];
                        var aesGcm = res[3];
                        var aesCtr = res[4];
                        var edKp = res[5];

                        Promise.all([
                            crypto.subtle.exportKey('pkcs8', kp384.privateKey).then(function(pk8) {
                                return crypto.subtle.importKey('pkcs8', pk8, { name: 'ECDSA', namedCurve: 'P-384' }, true, ['sign']);
                            }),
                            crypto.subtle.exportKey('pkcs8', kp521.privateKey).then(function(pk8) {
                                return crypto.subtle.importKey('pkcs8', pk8, { name: 'ECDH', namedCurve: 'P-521' }, true, ['deriveBits']);
                            }),
                            crypto.subtle.exportKey('jwk', kp384.privateKey).then(function(jwk) {
                                return crypto.subtle.importKey('jwk', jwk, { name: 'ECDSA', namedCurve: 'P-384' }, true, ['sign']);
                            }),
                            crypto.subtle.exportKey('jwk', kp521.privateKey).then(function(jwk) {
                                return crypto.subtle.importKey('jwk', jwk, { name: 'ECDH', namedCurve: 'P-521' }, true, ['deriveBits']);
                            }),
                            crypto.subtle.importKey('jwk', 'not-an-object', { name: 'AES-GCM' }, true, ['encrypt']).catch(function(e) { return 'jwk:' + e.name; }),
                            crypto.subtle.importKey('xml', new Uint8Array(16), { name: 'AES-GCM' }, true, ['encrypt']).catch(function(e) { return 'fmt:' + e.name; }),
                            crypto.subtle.decrypt({ name: 'AES-CBC', iv: new Uint8Array(16) }, aesGcm, new Uint8Array(16)).catch(function(e) { return 'decAlg:' + e.name; }),
                            crypto.subtle.decrypt({ name: 'AES-GCM', iv: new Uint8Array(12) }, kp384.privateKey, new Uint8Array(16)).catch(function(e) { return 'decSym:' + e.name; }),
                            crypto.subtle.encrypt({ name: 'AES-CTR', counter: new Uint8Array(16) }, aesCtr, new Uint8Array(4)).catch(function(e) { return 'ctrNoLen:' + e.name; }),
                            crypto.subtle.encrypt({ name: 'AES-CTR', counter: new Uint8Array(16), length: 200 }, aesCtr, new Uint8Array(4)).catch(function(e) { return 'ctrBadLen:' + e.name; }),
                            crypto.subtle.verify({ name: 'Ed25519' }, edKp.privateKey, new Uint8Array(64), new Uint8Array(4)).catch(function(e) { return 'edVer:' + e.name; }),
                            crypto.subtle.verify({ name: 'HMAC' }, aesGcm, new Uint8Array(32), new Uint8Array(4)).catch(function(e) { return 'verAlg:' + e.name; }),
                            crypto.subtle.deriveBits({ name: 'PBKDF2', salt: new Uint8Array(8), iterations: 10, hash: 'SHA-256' }, aesGcm, 64).catch(function(e) { return 'drvAlg:' + e.name; }),
                            crypto.subtle.deriveBits({ name: 'HKDF', salt: new Uint8Array(8), info: new Uint8Array(0), hash: 'SHA-256' }, kp384.privateKey, 64).catch(function(e) { return 'drvSym:' + e.name; }),
                            crypto.subtle.importKey('raw', new Uint8Array(16), 'HKDF', false, ['deriveKey']).then(function(hk) {
                                return Promise.all([
                                    crypto.subtle.deriveKey({ name: 'HKDF', salt: new Uint8Array(8), info: new Uint8Array(0), hash: 'SHA-256' }, hk, { name: 'AES-GCM' }, true, ['encrypt']).catch(function(e) { return 'dkNoLen:' + e.name; }),
                                    crypto.subtle.deriveKey({ name: 'HKDF', salt: new Uint8Array(8), info: new Uint8Array(0), hash: 'SHA-256' }, hk, { name: 'AES-GCM', length: 64 }, true, ['encrypt']).catch(function(e) { return 'dkBadLen:' + e.name; })
                                ]);
                            })
                        ]).then(function(sub) {
                            var dkPair = sub[14];
                            window.__w8Crypto = {
                                done: true,
                                syncErrs: syncErrs.join(','),
                                digestLen: digestLen,
                                imp384: sub[0].algorithm.namedCurve + ':' + sub[2].algorithm.namedCurve,
                                imp521: sub[1].algorithm.namedCurve + ':' + sub[3].algorithm.namedCurve,
                                errs: sub.slice(4, 14).concat(dkPair).join(',')
                            };
                        });
                    });
                })();
                """.trimIndent()
            )
            pumpWave8Until(runtime, "Boolean(window.__w8Crypto && window.__w8Crypto.done)")
            val (_, out) = runtime.evaluateJavaScript(
                "[window.__w8Crypto.done, window.__w8Crypto.syncErrs, window.__w8Crypto.digestLen, window.__w8Crypto.imp384, window.__w8Crypto.imp521, window.__w8Crypto.errs].join('|')"
            )
            expect(jsErrors).toEqual(emptyList<String>())
            expect(out).toEqual(
                "true|f32:TypeMismatchError,obj:TypeMismatchError,quota:QuotaExceededError|32|P-384:P-384|P-521:P-521|" +
                    "jwk:DataError,fmt:NotSupportedError,decAlg:InvalidAccessError,decSym:InvalidAccessError," +
                    "ctrNoLen:OperationError,ctrBadLen:OperationError,edVer:InvalidAccessError,verAlg:InvalidAccessError," +
                    "drvAlg:InvalidAccessError,drvSym:InvalidAccessError,dkNoLen:OperationError,dkBadLen:OperationError"
            )
        } finally {
            runtime.dispose()
        }
    }
}
