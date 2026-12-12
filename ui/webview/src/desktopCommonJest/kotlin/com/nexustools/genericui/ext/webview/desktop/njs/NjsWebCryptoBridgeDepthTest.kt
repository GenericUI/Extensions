package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWebCryptoDepthRuntime(
    jsErrors: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities(),
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

private fun pumpUntilDone(runtime: WebViewWorkerRuntime, checkExpr: String, maxSteps: Int = 40) {
    for (i in 0 until maxSteps) {
        runtime.stepPeriodicTick(16f)
        if (runtime.evaluateJavaScript(checkExpr).second == "true") break
    }
}

@JestSuite
val njsWebCryptoBridgeDepthSuite: JestSuiteNode = jestSuite("NjsWebCryptoBridgeDepthTest") {

    it("coversRandomValuesTypedArraysDigestVariantsAndConstructorGuards", timeoutMs = 20_000L) {
        val prevFactory = GenericUI.activeFactory
        val jsErrors = ArrayList<String>()
        val runtime = createWebCryptoDepthRuntime(jsErrors)
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://crypto-depth.test/")

            runtime.evaluateJavaScript(
                """
                (function() {
                  window.__out = { done: false };
                  function isIllegal(fn) {
                    try { fn(); return false; } catch (e) { return e && e.name === 'TypeError'; }
                  }
                  window.__out.illegalCtors =
                    isIllegal(function() { new Crypto(); }) &&
                    isIllegal(function() { new SubtleCrypto(); }) &&
                    isIllegal(function() { new CryptoKey(); });
                  window.__out.tags =
                    Object.prototype.toString.call(crypto) + '|' +
                    Object.prototype.toString.call(crypto.subtle);

                  var uuid = crypto.randomUUID();
                  window.__out.uuidOk = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(uuid);

                  // Various TypedArrays + zero-length + subarray
                  var u8 = crypto.getRandomValues(new Uint8Array(8));
                  var i8 = crypto.getRandomValues(new Int8Array(8));
                  var u8c = crypto.getRandomValues(new Uint8ClampedArray(8));
                  var u16 = crypto.getRandomValues(new Uint16Array(8));
                  var i16 = crypto.getRandomValues(new Int16Array(8));
                  var u32 = crypto.getRandomValues(new Uint32Array(4));
                  var i32 = crypto.getRandomValues(new Int32Array(4));
                  var empty = crypto.getRandomValues(new Uint8Array(0));
                  var backing = new ArrayBuffer(12);
                  var sub = new Uint8Array(backing, 4, 4);
                  crypto.getRandomValues(sub);
                  var fullView = new Uint8Array(backing);
                  var untouchedPrefix = fullView[0] === 0 && fullView[1] === 0 && fullView[2] === 0 && fullView[3] === 0;
                  window.__out.typedOk = (u8.length === 8 && i8.length === 8 && u8c.length === 8 &&
                    u16.length === 8 && i16.length === 8 && u32.length === 4 && i32.length === 4 &&
                    empty.length === 0 && untouchedPrefix);

                  function catchName(fn) {
                    try { fn(); return 'NONE'; } catch (e) { return e && e.name ? e.name : 'ERR'; }
                  }
                  window.__out.errNoArg = catchName(function() { crypto.getRandomValues(); });
                  window.__out.errNull = catchName(function() { crypto.getRandomValues(null); });
                  window.__out.errFloat32 = catchName(function() { crypto.getRandomValues(new Float32Array(4)); });
                  window.__out.errFloat64 = catchName(function() { crypto.getRandomValues(new Float64Array(2)); });
                  window.__out.errQuota = catchName(function() { crypto.getRandomValues(new Uint8Array(65537)); });

                  function toHex(ab) {
                    var u = new Uint8Array(ab);
                    var s = '';
                    for (var i = 0; i < u.length; i++) {
                      var h = u[i].toString(16);
                      s += (h.length < 2 ? '0' + h : h);
                    }
                    return s;
                  }

                  var enc = new TextEncoder();
                  var abcBytes = enc.encode('abc');
                  var dvBuf = new ArrayBuffer(7);
                  var dvU8 = new Uint8Array(dvBuf);
                  dvU8.set([0x00, 0x61, 0x62, 0x63, 0xff], 0);
                  var dv = new DataView(dvBuf, 1, 3);

                  Promise.all([
                    crypto.subtle.digest('SHA-1', abcBytes),
                    crypto.subtle.digest({ name: 'SHA-256' }, abcBytes.buffer),
                    crypto.subtle.digest('SHA-384', dv),
                    crypto.subtle.digest('SHA-512', new Uint16Array([0])),
                    crypto.subtle.digest('SHA-256', new Uint32Array([0])),
                    crypto.subtle.digest('SHA-256', new Float32Array([1.0])),
                    crypto.subtle.digest('SHA-256', new Float64Array([1.0]))
                  ]).then(function(res) {
                    window.__out.sha1 = toHex(res[0]);
                    window.__out.sha256 = toHex(res[1]);
                    window.__out.sha384 = toHex(res[2]);
                    window.__out.sha512Len = res[3].byteLength;
                    window.__out.u32Len = res[4].byteLength;
                    window.__out.f32Len = res[5].byteLength;
                    window.__out.f64Len = res[6].byteLength;
                    return crypto.subtle.digest('MD5', abcBytes).then(
                      function() { window.__out.badDigest = 'OK'; },
                      function(e) { window.__out.badDigest = e.name; }
                    );
                  }).then(function() {
                    window.__out.done = true;
                  });
                })();
                """.trimIndent()
            )

            pumpUntilDone(runtime, "window.__out.done")

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__out.done").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__out.illegalCtors").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__out.tags").second).toBe("[object Crypto]|[object SubtleCrypto]")
            expect(runtime.evaluateJavaScript("window.__out.uuidOk").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__out.typedOk").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__out.errNoArg").second).toBe("TypeMismatchError")
            expect(runtime.evaluateJavaScript("window.__out.errNull").second).toBe("TypeMismatchError")
            expect(runtime.evaluateJavaScript("window.__out.errFloat32").second).toBe("TypeMismatchError")
            expect(runtime.evaluateJavaScript("window.__out.errFloat64").second).toBe("TypeMismatchError")
            expect(runtime.evaluateJavaScript("window.__out.errQuota").second).toBe("QuotaExceededError")
            expect(runtime.evaluateJavaScript("window.__out.sha1").second)
                .toBe("a9993e364706816aba3e25717850c26c9cd0d89d")
            expect(runtime.evaluateJavaScript("window.__out.sha256").second)
                .toBe("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
            expect(runtime.evaluateJavaScript("window.__out.sha384").second)
                .toBe("cb00753f45a35e8bb5a03d699ac65007272c32ab0eded1631a8b605a43ff5bed8086072ba1e7cc2358baeca134c825a7")
            expect(runtime.evaluateJavaScript("window.__out.sha512Len + ':' + window.__out.u32Len + ':' + window.__out.f32Len + ':' + window.__out.f64Len").second)
                .toBe("64:32:32:32")
            expect(runtime.evaluateJavaScript("window.__out.badDigest").second).toBe("NotSupportedError")
        } finally {
            runtime.dispose()
            GenericUI.activeFactory = prevFactory
        }
    }

    it("coversAesGcmCbcCtrKwWrapUnwrapAndSymmetricImportExport", timeoutMs = 20_000L) {
        val prevFactory = GenericUI.activeFactory
        val jsErrors = ArrayList<String>()
        val runtime = createWebCryptoDepthRuntime(jsErrors)
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://crypto-sym.test/")

            runtime.evaluateJavaScript(
                """
                (function() {
                  window.__sym = { done: false };
                  var enc = new TextEncoder();
                  var dec = new TextDecoder();
                  var msg = enc.encode('Symmetric payload crossing multiple 16-byte blocks cleanly!');

                  function rejectName(p) {
                    return p.then(function() { return 'OK'; }, function(e) { return e && e.name ? e.name : 'ERR'; });
                  }

                  // 1. AES-GCM 192 with 96-bit tag + key tag check
                  var gcmKey192, cbcKey, ctrKey, kwKey;
                  crypto.subtle.generateKey({ name: 'AES-GCM', length: 192 }, true, ['encrypt', 'decrypt', 'wrapKey', 'unwrapKey']).then(function(k) {
                    gcmKey192 = k;
                    window.__sym.keyTag = Object.prototype.toString.call(k);
                    window.__sym.keyProps = k.type + ':' + k.extractable + ':' + k.algorithm.name + ':' + k.algorithm.length + ':' + k.usages.join(',');
                    var iv = crypto.getRandomValues(new Uint8Array(12));
                    return crypto.subtle.encrypt({ name: 'AES-GCM', iv: iv, tagLength: 96 }, k, msg).then(function(ct) {
                      return crypto.subtle.decrypt({ name: 'AES-GCM', iv: iv, tagLength: 96 }, k, ct);
                    }).then(function(pt) {
                      window.__sym.gcm192Plain = dec.decode(new Uint8Array(pt));
                      return crypto.subtle.exportKey('jwk', k);
                    }).then(function(jwk) {
                      window.__sym.gcm192Alg = jwk.alg;
                      return crypto.subtle.importKey('jwk', jwk, { name: 'AES-GCM' }, true, ['encrypt', 'decrypt']);
                    });
                  }).then(function() {
                    // 2. AES-CBC 128 encrypt/decrypt + JWK round-trip
                    return crypto.subtle.generateKey({ name: 'AES-CBC', length: 128 }, true, ['encrypt', 'decrypt']);
                  }).then(function(k) {
                    cbcKey = k;
                    var iv = crypto.getRandomValues(new Uint8Array(16));
                    return crypto.subtle.encrypt({ name: 'AES-CBC', iv: iv }, k, msg).then(function(ct) {
                      return crypto.subtle.decrypt({ name: 'AES-CBC', iv: iv }, k, ct);
                    }).then(function(pt) {
                      window.__sym.cbcPlain = dec.decode(new Uint8Array(pt));
                      return crypto.subtle.exportKey('jwk', k);
                    }).then(function(jwk) {
                      window.__sym.cbcJwkAlg = jwk.alg;
                      return crypto.subtle.importKey('jwk', jwk, 'AES-CBC', true, ['decrypt']);
                    });
                  }).then(function() {
                    // 3. AES-CTR 256: both length=128 (native) and length=12 (bit-width counter carry)
                    return crypto.subtle.generateKey({ name: 'AES-CTR', length: 256 }, true, ['encrypt', 'decrypt']);
                  }).then(function(k) {
                    ctrKey = k;
                    var ctr128 = new Uint8Array(16);
                    ctr128[15] = 0xff;
                    var ctr12 = new Uint8Array(16);
                    ctr12[14] = 0x0f;
                    ctr12[15] = 0xff;
                    return Promise.all([
                      crypto.subtle.encrypt({ name: 'AES-CTR', counter: ctr128, length: 128 }, k, msg).then(function(ct) {
                        return crypto.subtle.decrypt({ name: 'AES-CTR', counter: ctr128, length: 128 }, k, ct);
                      }),
                      crypto.subtle.encrypt({ name: 'AES-CTR', counter: ctr12, length: 12 }, k, msg).then(function(ct) {
                        return crypto.subtle.decrypt({ name: 'AES-CTR', counter: ctr12, length: 12 }, k, ct);
                      }),
                      crypto.subtle.exportKey('jwk', k)
                    ]);
                  }).then(function(ctrRes) {
                    window.__sym.ctr128Plain = dec.decode(new Uint8Array(ctrRes[0]));
                    window.__sym.ctr12Plain = dec.decode(new Uint8Array(ctrRes[1]));
                    window.__sym.ctrJwkAlg = ctrRes[2].alg;
                    // 4. AES-KW wrapKey / unwrapKey (raw & jwk) + direct encrypt/decrypt
                    return crypto.subtle.generateKey({ name: 'AES-KW', length: 256 }, true, ['wrapKey', 'unwrapKey']);
                  }).then(function(k) {
                    kwKey = k;
                    return crypto.subtle.exportKey('jwk', k).then(function(kwJwk) {
                      window.__sym.kwJwkAlg = kwJwk.alg;
                      return crypto.subtle.wrapKey('raw', cbcKey, kwKey, 'AES-KW');
                    }).then(function(wrappedRaw) {
                      window.__sym.kwRawLen = wrappedRaw.byteLength;
                      return crypto.subtle.unwrapKey('raw', wrappedRaw, kwKey, 'AES-KW', { name: 'AES-CBC' }, true, ['encrypt', 'decrypt']);
                    }).then(function(unwrappedCbc) {
                      return crypto.subtle.exportKey('raw', unwrappedCbc);
                    }).then(function(unwrappedBytes) {
                      return crypto.subtle.exportKey('raw', cbcKey).then(function(origBytes) {
                        var a = new Uint8Array(unwrappedBytes), b = new Uint8Array(origBytes);
                        var eq = a.length === b.length;
                        for (var i = 0; i < a.length && eq; i++) if (a[i] !== b[i]) eq = false;
                        window.__sym.kwRawMatch = eq;
                      });
                    }).then(function() {
                      var wrapIv = crypto.getRandomValues(new Uint8Array(12));
                      return crypto.subtle.wrapKey('jwk', ctrKey, gcmKey192, { name: 'AES-GCM', iv: wrapIv }).then(function(wrappedJwk) {
                        return crypto.subtle.unwrapKey('jwk', wrappedJwk, gcmKey192, { name: 'AES-GCM', iv: wrapIv }, { name: 'AES-CTR' }, true, ['encrypt', 'decrypt']);
                      }).then(function(unwrappedCtr) {
                        window.__sym.unwrapJwkType = unwrappedCtr.type + ':' + unwrappedCtr.algorithm.name + ':' + unwrappedCtr.algorithm.length;
                      });
                    });
                  }).then(function() {
                    // 5. Error paths
                    return Promise.all([
                      rejectName(crypto.subtle.generateKey({ name: 'AES-GCM', length: 64 }, true, ['encrypt'])),
                      rejectName(crypto.subtle.generateKey({ name: 'AES-KW', length: 128 }, true, ['encrypt'])),
                      rejectName(crypto.subtle.generateKey({ name: 'AES-GCM', length: 128 }, true, [])),
                      rejectName(crypto.subtle.encrypt({ name: 'AES-CBC', iv: new Uint8Array(8) }, cbcKey, msg)),
                      rejectName(crypto.subtle.encrypt({ name: 'AES-CTR', counter: new Uint8Array(16), length: 200 }, ctrKey, msg)),
                      rejectName(crypto.subtle.encrypt({ name: 'AES-GCM', iv: new Uint8Array(12) }, cbcKey, msg)),
                      rejectName(crypto.subtle.encrypt({ name: 'AES-GCM', iv: new Uint8Array(12) }, kwKey, msg)),
                      rejectName(crypto.subtle.importKey('raw', new Uint8Array(10), 'AES-GCM', true, ['encrypt'])),
                      rejectName(crypto.subtle.importKey('jwk', { kty: 'oct', k: 'AAAAAAAAAAAAAAAAAAAAAA', ext: false }, 'AES-GCM', true, ['encrypt'])),
                      rejectName(crypto.subtle.exportKey('pkcs8', cbcKey))
                    ]);
                  }).then(function(errs) {
                    window.__sym.errs = errs.join('|');
                    window.__sym.done = true;
                  });
                })();
                """.trimIndent()
            )

            pumpUntilDone(runtime, "window.__sym.done")

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__sym.done").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__sym.keyTag").second).toBe("[object CryptoKey]")
            expect(runtime.evaluateJavaScript("window.__sym.keyProps").second)
                .toBe("secret:true:AES-GCM:192:encrypt,decrypt,wrapKey,unwrapKey")
            expect(runtime.evaluateJavaScript("window.__sym.gcm192Plain").second)
                .toBe("Symmetric payload crossing multiple 16-byte blocks cleanly!")
            expect(runtime.evaluateJavaScript("window.__sym.gcm192Alg").second).toBe("A192GCM")
            expect(runtime.evaluateJavaScript("window.__sym.cbcPlain").second)
                .toBe("Symmetric payload crossing multiple 16-byte blocks cleanly!")
            expect(runtime.evaluateJavaScript("window.__sym.cbcJwkAlg").second).toBe("A128CBC")
            expect(runtime.evaluateJavaScript("window.__sym.ctr128Plain").second)
                .toBe("Symmetric payload crossing multiple 16-byte blocks cleanly!")
            expect(runtime.evaluateJavaScript("window.__sym.ctr12Plain").second)
                .toBe("Symmetric payload crossing multiple 16-byte blocks cleanly!")
            expect(runtime.evaluateJavaScript("window.__sym.ctrJwkAlg").second).toBe("A256CTR")
            expect(runtime.evaluateJavaScript("window.__sym.kwJwkAlg").second).toBe("A256KW")
            expect(runtime.evaluateJavaScript("window.__sym.kwRawLen").second).toBe("24")
            expect(runtime.evaluateJavaScript("window.__sym.kwRawMatch").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__sym.unwrapJwkType").second).toBe("secret:AES-CTR:256")
            expect(runtime.evaluateJavaScript("window.__sym.errs").second)
                .toBe("OperationError|SyntaxError|SyntaxError|OperationError|OperationError|InvalidAccessError|InvalidAccessError|DataError|DataError|InvalidAccessError")
        } finally {
            runtime.dispose()
            GenericUI.activeFactory = prevFactory
        }
    }

    it("coversRsaEcdsaEcdhEd25519HmacAndKdfFullLifecycles", timeoutMs = 30_000L) {
        val prevFactory = GenericUI.activeFactory
        val jsErrors = ArrayList<String>()
        val runtime = createWebCryptoDepthRuntime(jsErrors)
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://crypto-asym.test/")

            runtime.evaluateJavaScript(
                """
                (function() {
                  window.__asym = { done: false };
                  var enc = new TextEncoder();
                  var payload = enc.encode('Sign and derive test message!');

                  // 1. HMAC SHA-384 + SHA-512 + JWK import/export
                  crypto.subtle.generateKey({ name: 'HMAC', hash: 'SHA-512', length: 256 }, true, ['sign', 'verify']).then(function(hmacKey) {
                    return crypto.subtle.exportKey('jwk', hmacKey).then(function(jwk) {
                      window.__asym.hmacAlg = jwk.alg;
                      return crypto.subtle.importKey('jwk', jwk, { name: 'HMAC', hash: 'SHA-512' }, true, ['sign', 'verify']);
                    }).then(function(reimported) {
                      return crypto.subtle.sign('HMAC', reimported, payload).then(function(sig) {
                        return crypto.subtle.verify('HMAC', hmacKey, sig, payload);
                      });
                    });
                  }).then(function(hmacOk) {
                    window.__asym.hmacOk = hmacOk;
                    // 2. RSASSA-PKCS1-v1_5 generate, sign, verify, SPKI/PKCS8/JWK round-trip
                    return crypto.subtle.generateKey(
                      { name: 'RSASSA-PKCS1-v1_5', modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: 'SHA-256' },
                      true,
                      ['sign', 'verify']
                    );
                  }).then(function(rsaPair) {
                    window.__asym.rsaProps = rsaPair.publicKey.type + ':' + rsaPair.privateKey.type + ':' + rsaPair.publicKey.algorithm.modulusLength;
                    return crypto.subtle.sign('RSASSA-PKCS1-v1_5', rsaPair.privateKey, payload).then(function(sig) {
                      return Promise.all([
                        crypto.subtle.verify('RSASSA-PKCS1-v1_5', rsaPair.publicKey, sig, payload),
                        crypto.subtle.verify('RSASSA-PKCS1-v1_5', rsaPair.publicKey, sig, enc.encode('tampered')),
                        crypto.subtle.exportKey('spki', rsaPair.publicKey),
                        crypto.subtle.exportKey('pkcs8', rsaPair.privateKey),
                        crypto.subtle.exportKey('jwk', rsaPair.privateKey),
                        crypto.subtle.exportKey('jwk', rsaPair.publicKey)
                      ]).then(function(r) {
                        window.__asym.rsaVerify = r[0] + ':' + r[1];
                        window.__asym.rsaJwkAlg = r[4].kty + ':' + r[4].alg + ':' + (typeof r[4].d === 'string') + ':' + (typeof r[5].d === 'undefined');
                        return Promise.all([
                          crypto.subtle.importKey('spki', r[2], { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' }, true, ['verify']),
                          crypto.subtle.importKey('pkcs8', r[3], { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' }, true, ['sign']),
                          crypto.subtle.importKey('jwk', r[4], { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' }, true, ['sign'])
                        ]).then(function(imp) {
                          return Promise.all([
                            crypto.subtle.verify('RSASSA-PKCS1-v1_5', imp[0], sig, payload),
                            crypto.subtle.sign('RSASSA-PKCS1-v1_5', imp[1], payload).then(function(s2) {
                              return crypto.subtle.verify('RSASSA-PKCS1-v1_5', rsaPair.publicKey, s2, payload);
                            }),
                            crypto.subtle.sign('RSASSA-PKCS1-v1_5', imp[2], payload).then(function(s3) {
                              return crypto.subtle.verify('RSASSA-PKCS1-v1_5', imp[0], s3, payload);
                            })
                          ]);
                        });
                      });
                    });
                  }).then(function(rsaRt) {
                    window.__asym.rsaRoundTrip = rsaRt[0] + ':' + rsaRt[1] + ':' + rsaRt[2];
                    // 3. RSA-OAEP & RSA-PSS keygen/export/import + NotSupportedError on encrypt/sign
                    return Promise.all([
                      crypto.subtle.generateKey({ name: 'RSA-OAEP', modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: 'SHA-256' }, true, ['encrypt', 'decrypt']),
                      crypto.subtle.generateKey({ name: 'RSA-PSS', modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: 'SHA-256' }, true, ['sign', 'verify'])
                    ]);
                  }).then(function(otherRsa) {
                    return Promise.all([
                      crypto.subtle.exportKey('jwk', otherRsa[0].publicKey),
                      crypto.subtle.exportKey('spki', otherRsa[1].publicKey),
                      crypto.subtle.encrypt({ name: 'RSA-OAEP' }, otherRsa[0].publicKey, payload).then(function() { return 'OK'; }, function(e) { return e.name; }),
                      crypto.subtle.sign({ name: 'RSA-PSS', saltLength: 32 }, otherRsa[1].privateKey, payload).then(function() { return 'OK'; }, function(e) { return e.name; })
                    ]);
                  }).then(function(otherRes) {
                    window.__asym.otherRsa = otherRes[0].kty + ':' + (otherRes[1].byteLength > 0) + ':' + otherRes[2] + ':' + otherRes[3];
                    // 4. ECDSA P-256 and P-384 sign/verify + raw/spki/pkcs8/jwk round-trip
                    return Promise.all([
                      crypto.subtle.generateKey({ name: 'ECDSA', namedCurve: 'P-256' }, true, ['sign', 'verify']),
                      crypto.subtle.generateKey({ name: 'ECDSA', namedCurve: 'P-384' }, true, ['sign', 'verify']),
                      crypto.subtle.generateKey({ name: 'ECDH', namedCurve: 'P-256' }, true, ['deriveKey', 'deriveBits'])
                    ]);
                  }).then(function(ecPairs) {
                    var p256 = ecPairs[0];
                    var p384 = ecPairs[1];
                    var ecdh = ecPairs[2];
                    return Promise.all([
                      crypto.subtle.sign({ name: 'ECDSA', hash: 'SHA-256' }, p256.privateKey, payload),
                      crypto.subtle.sign({ name: 'ECDSA', hash: 'SHA-384' }, p384.privateKey, payload),
                      crypto.subtle.exportKey('raw', p256.publicKey),
                      crypto.subtle.exportKey('jwk', p256.privateKey),
                      crypto.subtle.exportKey('jwk', p256.publicKey),
                      crypto.subtle.exportKey('pkcs8', p256.privateKey),
                      crypto.subtle.exportKey('spki', p256.publicKey),
                      crypto.subtle.exportKey('jwk', ecdh.privateKey),
                      crypto.subtle.exportKey('raw', ecdh.publicKey)
                    ]).then(function(r) {
                      window.__asym.ecSigLens = r[0].byteLength + ':' + r[1].byteLength + ':' + r[2].byteLength;
                      return Promise.all([
                        crypto.subtle.verify({ name: 'ECDSA', hash: 'SHA-256' }, p256.publicKey, r[0], payload),
                        crypto.subtle.verify({ name: 'ECDSA', hash: 'SHA-256' }, p256.publicKey, new Uint8Array(10), payload),
                        crypto.subtle.verify({ name: 'ECDSA', hash: 'SHA-384' }, p384.publicKey, r[1], payload),
                        crypto.subtle.importKey('raw', r[2], { name: 'ECDSA', namedCurve: 'P-256' }, true, ['verify']),
                        crypto.subtle.importKey('jwk', r[3], { name: 'ECDSA', namedCurve: 'P-256' }, true, ['sign']),
                        crypto.subtle.importKey('pkcs8', r[5], { name: 'ECDSA', namedCurve: 'P-256' }, true, ['sign']),
                        crypto.subtle.importKey('spki', r[6], { name: 'ECDSA', namedCurve: 'P-256' }, true, ['verify']),
                        crypto.subtle.importKey('jwk', r[7], { name: 'ECDH', namedCurve: 'P-256' }, true, ['deriveBits']),
                        crypto.subtle.importKey('raw', r[8], { name: 'ECDH', namedCurve: 'P-256' }, true, [])
                      ]).then(function(vr) {
                        return Promise.all([
                          crypto.subtle.verify({ name: 'ECDSA', hash: 'SHA-256' }, vr[3], r[0], payload),
                          crypto.subtle.sign({ name: 'ECDSA', hash: 'SHA-256' }, vr[4], payload).then(function(s) {
                            return crypto.subtle.verify({ name: 'ECDSA', hash: 'SHA-256' }, vr[6], s, payload);
                          }),
                          crypto.subtle.sign({ name: 'ECDSA', hash: 'SHA-256' }, vr[5], payload).then(function(s) {
                            return crypto.subtle.verify({ name: 'ECDSA', hash: 'SHA-256' }, p256.publicKey, s, payload);
                          })
                        ]).then(function(ecRt) {
                          window.__asym.ecVerify = vr[0] + ':' + vr[1] + ':' + vr[2] + ':' + ecRt[0] + ':' + ecRt[1] + ':' + ecRt[2];
                          window.__asym.ecdhOk = (vr[7].type === 'private' && vr[8].type === 'public');
                        });
                      });
                    });
                  }).then(function() {
                    // 5. Ed25519 (succeeds on JDK15+, or clean NotSupportedError)
                    return crypto.subtle.generateKey('Ed25519', true, ['sign', 'verify']).then(function(edPair) {
                      return crypto.subtle.sign('Ed25519', edPair.privateKey, payload).then(function(sig) {
                        return Promise.all([
                          crypto.subtle.verify('Ed25519', edPair.publicKey, sig, payload),
                          crypto.subtle.exportKey('raw', edPair.publicKey),
                          crypto.subtle.exportKey('jwk', edPair.privateKey)
                        ]).then(function(edR) {
                          return Promise.all([
                            crypto.subtle.importKey('raw', edR[1], 'Ed25519', true, ['verify']),
                            crypto.subtle.importKey('jwk', edR[2], 'Ed25519', true, ['sign'])
                          ]).then(function(edImp) {
                            return crypto.subtle.verify('Ed25519', edImp[0], sig, payload).then(function(ok2) {
                              window.__asym.edStatus = 'OK:' + edR[0] + ':' + ok2 + ':' + edR[2].kty + ':' + edR[2].crv;
                            });
                          });
                        });
                      });
                    }, function(e) {
                      window.__asym.edStatus = 'UNSUPPORTED:' + e.name;
                    });
                  }).then(function() {
                    // 6. HKDF + PBKDF2 deriveBits & deriveKey
                    return Promise.all([
                      crypto.subtle.importKey('raw', enc.encode('ikm-secret'), 'HKDF', false, ['deriveBits', 'deriveKey']),
                      crypto.subtle.importKey('raw', enc.encode('passphrase'), 'PBKDF2', false, ['deriveBits', 'deriveKey'])
                    ]);
                  }).then(function(kdfKeys) {
                    var hkdfKey = kdfKeys[0];
                    var pbkdfKey = kdfKeys[1];
                    return Promise.all([
                      crypto.subtle.deriveBits({ name: 'HKDF', hash: 'SHA-256', salt: enc.encode('s1'), info: enc.encode('i1') }, hkdfKey, 256),
                      crypto.subtle.deriveKey({ name: 'HKDF', hash: 'SHA-256', salt: enc.encode('s1'), info: enc.encode('i1') }, hkdfKey, { name: 'AES-GCM', length: 256 }, true, ['encrypt', 'decrypt']),
                      crypto.subtle.deriveKey({ name: 'PBKDF2', hash: 'SHA-256', salt: enc.encode('s2'), iterations: 10 }, pbkdfKey, { name: 'HMAC', hash: 'SHA-256', length: 256 }, true, ['sign', 'verify']),
                      crypto.subtle.importKey('raw', enc.encode('x'), 'PBKDF2', true, ['deriveBits']).then(function() { return 'OK'; }, function(e) { return e.name; }),
                      crypto.subtle.deriveBits({ name: 'PBKDF2', hash: 'SHA-256', salt: enc.encode('s2'), iterations: 1 }, pbkdfKey, 7).then(function() { return 'OK'; }, function(e) { return e.name; })
                    ]);
                  }).then(function(kdfRes) {
                    var iv = crypto.getRandomValues(new Uint8Array(12));
                    return Promise.all([
                      crypto.subtle.encrypt({ name: 'AES-GCM', iv: iv }, kdfRes[1], payload).then(function(ct) {
                        return crypto.subtle.decrypt({ name: 'AES-GCM', iv: iv }, kdfRes[1], ct);
                      }),
                      crypto.subtle.sign('HMAC', kdfRes[2], payload).then(function(sig) {
                        return crypto.subtle.verify('HMAC', kdfRes[2], sig, payload);
                      })
                    ]).then(function(useRes) {
                      window.__asym.kdfOk = (kdfRes[0].byteLength === 32) + ':' +
                        (new TextDecoder().decode(new Uint8Array(useRes[0])) === 'Sign and derive test message!') + ':' +
                        useRes[1] + ':' + kdfRes[3] + ':' + kdfRes[4];
                    });
                  }).then(function() {
                    window.__asym.done = true;
                  });
                })();
                """.trimIndent()
            )

            pumpUntilDone(runtime, "window.__asym.done", maxSteps = 80)

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__asym.done").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__asym.hmacAlg").second).toBe("HS512")
            expect(runtime.evaluateJavaScript("window.__asym.hmacOk").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__asym.rsaProps").second).toBe("public:private:2048")
            expect(runtime.evaluateJavaScript("window.__asym.rsaVerify").second).toBe("true:false")
            expect(runtime.evaluateJavaScript("window.__asym.rsaJwkAlg").second).toBe("RSA:RS256:true:true")
            expect(runtime.evaluateJavaScript("window.__asym.rsaRoundTrip").second).toBe("true:true:true")
            expect(runtime.evaluateJavaScript("window.__asym.otherRsa").second)
                .toBe("RSA:true:NotSupportedError:NotSupportedError")
            expect(runtime.evaluateJavaScript("window.__asym.ecSigLens").second).toBe("64:96:65")
            expect(runtime.evaluateJavaScript("window.__asym.ecVerify").second)
                .toBe("true:false:true:true:true:true")
            expect(runtime.evaluateJavaScript("window.__asym.ecdhOk").second).toBe("true")
            val edStatus = runtime.evaluateJavaScript("window.__asym.edStatus").second.orEmpty()
            expect(edStatus == "OK:true:true:OKP:Ed25519" || edStatus == "UNSUPPORTED:NotSupportedError").toBe(true)
            expect(runtime.evaluateJavaScript("window.__asym.kdfOk").second)
                .toBe("true:true:true:SyntaxError:OperationError")
        } finally {
            runtime.dispose()
            GenericUI.activeFactory = prevFactory
        }
    }
}
