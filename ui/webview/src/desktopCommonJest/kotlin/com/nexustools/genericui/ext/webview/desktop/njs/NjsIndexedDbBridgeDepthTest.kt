package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WorkerPlatformServices
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.KNode
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.model.KNodeFsRmOptions

private fun createIdbRuntime(
    storageEnabled: Boolean = false,
    jsErrors: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_STORAGE to storageEnabled),
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

private fun pumpIdbUntilDone(runtime: WebViewWorkerRuntime, expr: String, maxSteps: Int = 50) {
    for (i in 0 until maxSteps) {
        runtime.stepPeriodicTick(16f)
        if (runtime.evaluateJavaScript(expr).second == "true") break
    }
}

@JestSuite
val njsIndexedDbBridgeDepthSuite: JestSuiteNode = jestSuite("NjsIndexedDbBridgeDepthTest") {

    it("coversCmpKeyTypesKeyRangesUpgradesErrorsAndDatabaseLifecycle", timeoutMs = 20_000L) {
        val prevFactory = GenericUI.activeFactory
        val jsErrors = ArrayList<String>()
        val runtime = createIdbRuntime(storageEnabled = false, jsErrors = jsErrors)
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://idb-core.test/")

            runtime.evaluateJavaScript(
                """
                (function() {
                  window.__idb = { done: false };
                  function errName(fn) {
                    try { fn(); return 'NONE'; } catch (e) { return e && e.name ? e.name : 'ERR'; }
                  }
                  window.__idb.illegalCtor = errName(function() { new IDBKeyRange(); });

                  // 1. indexedDB.cmp collation order: number < Date < string < binary < array
                  var binA = new Uint8Array([1, 2]);
                  var binB = new Uint8Array([1, 3]);
                  var d0 = new Date(1000);
                  var d1 = new Date(2000);
                  window.__idb.cmpOrder = [
                    indexedDB.cmp(10, d0),
                    indexedDB.cmp(d0, 'a'),
                    indexedDB.cmp('a', binA),
                    indexedDB.cmp(binA, [1]),
                    indexedDB.cmp(binA, binB),
                    indexedDB.cmp([1, 'a'], [1, 'b']),
                    indexedDB.cmp([1], [1, 2]),
                    indexedDB.cmp(d1, d0),
                    indexedDB.cmp(42, 42)
                  ].join(',');
                  window.__idb.cmpBad = errName(function() { indexedDB.cmp(null, 1); });

                  // 2. IDBKeyRange variants and validation
                  var rOnly = IDBKeyRange.only(5);
                  var rLow = IDBKeyRange.lowerBound(10, true);
                  var rUp = IDBKeyRange.upperBound(20, false);
                  var rBound = IDBKeyRange.bound(10, 20, false, true);
                  window.__idb.ranges = [
                    rOnly.lower, rOnly.upper, rOnly.lowerOpen, rOnly.upperOpen,
                    rOnly.includes(5), rOnly.includes(6),
                    rLow.includes(10), rLow.includes(11),
                    rUp.includes(20), rUp.includes(21),
                    rBound.includes(10), rBound.includes(20)
                  ].join(',');
                  window.__idb.badRanges = [
                    errName(function() { IDBKeyRange.bound(20, 10); }),
                    errName(function() { IDBKeyRange.bound(10, 10, true, false); })
                  ].join(',');

                  // 3. Open v1, create stores, upgrade to v2, delete store/index, test VersionError, databases(), deleteDatabase()
                  var req1 = indexedDB.open('CoreDb', 1);
                  req1.onupgradeneeded = function(e) {
                    window.__idb.up1 = e.oldVersion + '->' + e.newVersion + ':' + (e instanceof IDBVersionChangeEvent);
                    var db = e.target.result;
                    var tx = e.target.transaction;
                    window.__idb.txMode = tx.mode + ':' + tx.durability;
                    var s1 = db.createObjectStore('notes', { keyPath: 'meta.id', autoIncrement: true });
                    s1.createIndex('byTag', 'tags', { multiEntry: true });
                    s1.createIndex('byTemp', 'temp', { unique: false });
                    db.createObjectStore('obsolete');
                    window.__idb.dupStoreErr = errName(function() { db.createObjectStore('notes'); });
                    window.__idb.badAutoIncErr = errName(function() { db.createObjectStore('bad', { keyPath: ['a', 'b'], autoIncrement: true }); });
                    window.__idb.badMultiErr = errName(function() { s1.createIndex('badIdx', ['a', 'b'], { multiEntry: true }); });
                  };
                  req1.onsuccess = function(e) {
                    var db = e.target.result;
                    var storeList = db.objectStoreNames;
                    var iterNames = [];
                    for (var n of storeList) iterNames.push(n);
                    window.__idb.v1Stores = storeList.length + ':' + storeList.contains('notes') + ':' + storeList.item(0) + ':' + iterNames.join('|');
                    window.__idb.outsideUpgradeErr = errName(function() { db.createObjectStore('late'); });
                    db.close();

                    // Upgrade to v2
                    var req2 = indexedDB.open('CoreDb', 2);
                    req2.onupgradeneeded = function(ev2) {
                      window.__idb.up2 = ev2.oldVersion + '->' + ev2.newVersion;
                      var db2 = ev2.target.result;
                      db2.deleteObjectStore('obsolete');
                      window.__idb.delMissingStore = errName(function() { db2.deleteObjectStore('missing'); });
                      var notesStore = ev2.target.transaction.objectStore('notes');
                      notesStore.deleteIndex('byTemp');
                      window.__idb.delMissingIdx = errName(function() { notesStore.deleteIndex('byTemp'); });
                      window.__idb.idxAfterDel = notesStore.indexNames.length + ':' + notesStore.indexNames.contains('byTag');
                    };
                    req2.onsuccess = function(ev2) {
                      var db2 = ev2.target.result;
                      var sawVersionChange = false;
                      db2.onversionchange = function(vce) {
                        sawVersionChange = (vce.oldVersion === 2 && vce.newVersion === null);
                        db2.close();
                      };

                      // Version downgrade check (v1 < v2 -> VersionError)
                      var reqDown = indexedDB.open('CoreDb', 1);
                      reqDown.onerror = function(de) {
                        de.preventDefault();
                        window.__idb.downErr = reqDown.error.name;
                        indexedDB.databases().then(function(list) {
                          window.__idb.dbList = list.map(function(d) { return d.name + '@' + d.version; }).join(',');
                          var delReq = indexedDB.deleteDatabase('CoreDb');
                          delReq.onsuccess = function(delEv) {
                            window.__idb.delEv = sawVersionChange + ':' + delEv.oldVersion + ':' + (delEv.newVersion === null);
                            indexedDB.databases().then(function(list2) {
                              window.__idb.afterDelCount = list2.length;
                              window.__idb.done = true;
                            });
                          };
                        });
                      };
                    };
                  };
                })();
                """.trimIndent()
            )

            pumpIdbUntilDone(runtime, "window.__idb.done")

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__idb.done").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__idb.illegalCtor").second).toBe("TypeError")
            expect(runtime.evaluateJavaScript("window.__idb.cmpOrder").second)
                .toBe("-1,-1,-1,-1,-1,-1,-1,1,0")
            expect(runtime.evaluateJavaScript("window.__idb.cmpBad").second).toBe("DataError")
            expect(runtime.evaluateJavaScript("window.__idb.ranges").second)
                .toBe("5,5,false,false,true,false,false,true,true,false,true,false")
            expect(runtime.evaluateJavaScript("window.__idb.badRanges").second).toBe("DataError,DataError")
            expect(runtime.evaluateJavaScript("window.__idb.up1").second).toBe("0->1:true")
            expect(runtime.evaluateJavaScript("window.__idb.txMode").second).toBe("versionchange:default")
            expect(runtime.evaluateJavaScript("window.__idb.dupStoreErr").second).toBe("ConstraintError")
            expect(runtime.evaluateJavaScript("window.__idb.badAutoIncErr").second).toBe("InvalidAccessError")
            expect(runtime.evaluateJavaScript("window.__idb.badMultiErr").second).toBe("InvalidAccessError")
            expect(runtime.evaluateJavaScript("window.__idb.v1Stores").second)
                .toBe("2:true:notes:notes|obsolete")
            expect(runtime.evaluateJavaScript("window.__idb.outsideUpgradeErr").second).toBe("InvalidStateError")
            expect(runtime.evaluateJavaScript("window.__idb.up2").second).toBe("1->2")
            expect(runtime.evaluateJavaScript("window.__idb.delMissingStore").second).toBe("NotFoundError")
            expect(runtime.evaluateJavaScript("window.__idb.delMissingIdx").second).toBe("NotFoundError")
            expect(runtime.evaluateJavaScript("window.__idb.idxAfterDel").second).toBe("1:true")
            expect(runtime.evaluateJavaScript("window.__idb.downErr").second).toBe("VersionError")
            expect(runtime.evaluateJavaScript("window.__idb.dbList").second).toBe("CoreDb@2")
            expect(runtime.evaluateJavaScript("window.__idb.delEv").second).toBe("true:2:true")
            expect(runtime.evaluateJavaScript("window.__idb.afterDelCount").second).toBe("0")
        } finally {
            runtime.dispose()
            GenericUI.activeFactory = prevFactory
        }
    }

    it("coversCrudIndexesCompoundKeysCloningErrorsTransactionsAndAllCursorModes", timeoutMs = 20_000L) {
        val prevFactory = GenericUI.activeFactory
        val jsErrors = ArrayList<String>()
        val runtime = createIdbRuntime(storageEnabled = false, jsErrors = jsErrors)
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://idb-crud.test/")

            runtime.evaluateJavaScript(
                """
                (function() {
                  window.__crud = { done: false };
                  var openReq = indexedDB.open('AppDb', 1);
                  openReq.onupgradeneeded = function(e) {
                    var db = e.target.result;
                    var users = db.createObjectStore('users', { keyPath: 'profile.id', autoIncrement: true });
                    users.createIndex('byEmail', 'email', { unique: true });
                    users.createIndex('byTag', 'tags', { multiEntry: true });
                    users.createIndex('byDeptRole', ['dept', 'role'], { unique: false });
                    db.createObjectStore('compound', { keyPath: ['org', 'seq'] });
                    db.createObjectStore('kv');
                  };
                  openReq.onsuccess = function(e) {
                    var db = e.target.result;
                    // Phase 1: Write records including autoIncrement nested keyPath, compound keyPath, out-of-line key, Blob/Date/TypedArray/cyclic
                    var tx1 = db.transaction(['users', 'compound', 'kv'], 'readwrite');
                    var users = tx1.objectStore('users');
                    var comp = tx1.objectStore('compound');
                    var kv = tx1.objectStore('kv');

                    var cyclic = { label: 'cyc' };
                    cyclic.self = cyclic;

                    users.add({ email: 'a@x.test', dept: 'eng', role: 'lead', tags: ['k8s', 'jvm', 'k8s'], profile: { name: 'Alice' } });
                    users.add({ email: 'b@x.test', dept: 'eng', role: 'dev', tags: ['jvm', 'ui'], profile: { name: 'Bob' } });
                    users.add({ email: 'c@x.test', dept: 'ops', role: 'dev', tags: ['linux'], profile: { name: 'Cara' } });
                    comp.put({ org: 'acme', seq: 10, val: 'ten' });
                    comp.put({ org: 'acme', seq: 20, val: 'twenty' });
                    kv.put({ val: 'initial-kv' }, 'updKey');
                    kv.put({
                      d: new Date(1700000000000),
                      u8: new Uint8Array([4, 5, 6]),
                      u8c: new Uint8ClampedArray([1, 255]),
                      ab: new Uint8Array([9, 8]).buffer,
                      blob: new Blob(['hi'], { type: 'text/plain' }),
                      cyc: cyclic
                    }, 'complex');

                    tx1.oncomplete = function() {
                      // Phase 2: Reads, Index queries, ReadOnlyError, ConstraintError preventDefault vs abort
                      var tx2 = db.transaction(['users', 'compound', 'kv'], 'readonly');
                      var u2 = tx2.objectStore('users');
                      var c2 = tx2.objectStore('compound');
                      var k2 = tx2.objectStore('kv');

                      try {
                        u2.put({ email: 'ro@x.test', profile: { id: 99 } });
                        window.__crud.roErr = 'NONE';
                      } catch (ex) {
                        window.__crud.roErr = ex.name;
                      }

                      u2.get(1).onsuccess = function(ev) { window.__crud.u1Name = ev.target.result.profile.name; };
                      u2.getKey(IDBKeyRange.bound(2, 3)).onsuccess = function(ev) { window.__crud.gk2 = ev.target.result; };
                      u2.getAll(IDBKeyRange.lowerBound(1), 2).onsuccess = function(ev) { window.__crud.uAllLen = ev.target.result.length; };
                      u2.getAllKeys(IDBKeyRange.upperBound(2)).onsuccess = function(ev) { window.__crud.uKeys = ev.target.result.join(','); };
                      u2.count().onsuccess = function(ev) { window.__crud.uCnt = ev.target.result; };

                      var byEmail = u2.index('byEmail');
                      var byTag = u2.index('byTag');
                      var byDeptRole = u2.index('byDeptRole');

                      byEmail.get('b@x.test').onsuccess = function(ev) { window.__crud.idxEmail = ev.target.result.profile.name; };
                      byEmail.getKey('c@x.test').onsuccess = function(ev) { window.__crud.idxEmailKey = ev.target.result; };
                      byTag.getAll('jvm').onsuccess = function(ev) { window.__crud.tagJvmCnt = ev.target.result.length; };
                      byTag.getAllKeys('jvm').onsuccess = function(ev) { window.__crud.tagJvmKeys = ev.target.result.join(','); };
                      byTag.count('k8s').onsuccess = function(ev) { window.__crud.tagK8sCnt = ev.target.result; };
                      byDeptRole.get(['eng', 'dev']).onsuccess = function(ev) { window.__crud.compIdx = ev.target.result.profile.name; };
                      c2.get(['acme', 20]).onsuccess = function(ev) { window.__crud.compStore = ev.target.result.val; };
                      k2.get('complex').onsuccess = function(ev) {
                        var v = ev.target.result;
                        window.__crud.cloned = (v.d instanceof Date) + ':' + v.u8[1] + ':' + v.u8c[1] + ':' + v.ab.byteLength + ':' + v.blob.size + ':' + (v.cyc.self === v.cyc);
                      };

                      tx2.oncomplete = function() {
                        // Phase 3: Cursors (store next, keyCursor prev, index nextunique/prevunique, continue(targetKey), advance, update, delete)
                        var tx3 = db.transaction(['users', 'kv'], 'readwrite');
                        var u3 = tx3.objectStore('users');
                        var kv3 = tx3.objectStore('kv');
                        var byTag3 = u3.index('byTag');

                        var storeFwd = [];
                        u3.openCursor(null, 'next').onsuccess = function(ev) {
                          var cur = ev.target.result;
                          if (cur) {
                            storeFwd.push(cur.key + ':' + cur.value.profile.name);
                            cur.continue();
                          } else {
                            window.__crud.storeFwd = storeFwd.join('|');
                          }
                        };

                        kv3.openCursor(IDBKeyRange.only('updKey'), 'next').onsuccess = function(ev) {
                          var cur = ev.target.result;
                          if (cur) {
                            cur.update({ val: 'updated-kv' }).onsuccess = function() {
                              kv3.get('updKey').onsuccess = function(gev) {
                                window.__crud.kvUpdated = gev.target.result.val;
                              };
                            };
                          }
                        };

                        var keyPrev = [];
                        u3.openKeyCursor(null, 'prev').onsuccess = function(ev) {
                          var cur = ev.target.result;
                          if (cur) {
                            keyPrev.push(cur.key + ':' + (cur.value === undefined));
                            cur.continue();
                          } else {
                            window.__crud.keyPrev = keyPrev.join('|');
                          }
                        };

                        var uniqTags = [];
                        byTag3.openKeyCursor(null, 'nextunique').onsuccess = function(ev) {
                          var cur = ev.target.result;
                          if (cur) {
                            uniqTags.push(cur.key);
                            cur.continue();
                          } else {
                            window.__crud.uniqTags = uniqTags.join(',');
                          }
                        };

                        var advRes = [];
                        var advStep = 0;
                        u3.openCursor(null, 'next').onsuccess = function(ev) {
                          var cur = ev.target.result;
                          if (cur) {
                            advRes.push(cur.key);
                            if (advStep === 0) { advStep++; cur.advance(2); }
                            else cur.continue();
                          } else {
                            window.__crud.advRes = advRes.join(',');
                          }
                        };

                        tx3.oncomplete = function() {
                          // Phase 4: cursor.delete() + cursor.continue(targetKey) + unique ConstraintError + tx.abort()
                          var tx4 = db.transaction(['users'], 'readwrite');
                          var u4 = tx4.objectStore('users');
                          var jumped = [];
                          u4.openCursor(null, 'next').onsuccess = function(ev) {
                            var cur = ev.target.result;
                            if (cur) {
                              jumped.push(cur.key + ':' + cur.value.profile.name);
                              if (cur.key === 1) cur.continue(3);
                              else { cur.delete(); cur.continue(); }
                            } else {
                              window.__crud.jumped = jumped.join('|');
                            }
                          };
                          tx4.oncomplete = function() {
                            var tx5 = db.transaction(['users'], 'readwrite');
                            var u5 = tx5.objectStore('users');
                            u5.count().onsuccess = function(ev) { window.__crud.afterDelCount = ev.target.result; };
                            // Trigger ConstraintError on unique index and let it abort tx5
                            var badReq = u5.add({ email: 'a@x.test', profile: { id: 10 } });
                            badReq.onerror = function() {
                              window.__crud.dupEmailErr = badReq.error.name;
                            };
                            tx5.onabort = function() {
                              window.__crud.tx5Aborted = true;
                              // Explicit abort on clean tx
                              var tx6 = db.transaction(['users'], 'readwrite');
                              tx6.objectStore('users').clear();
                              tx6.onabort = function() {
                                var tx7 = db.transaction(['users'], 'readonly');
                                tx7.objectStore('users').count().onsuccess = function(cEv) {
                                  window.__crud.finalCount = cEv.target.result;
                                };
                                tx7.oncomplete = function() {
                                  db.close();
                                  window.__crud.done = true;
                                };
                              };
                              tx6.abort();
                            };
                          };
                        };
                      };
                    };
                  };
                })();
                """.trimIndent()
            )

            pumpIdbUntilDone(runtime, "window.__crud.done")

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__crud.done").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__crud.roErr").second).toBe("ReadOnlyError")
            expect(runtime.evaluateJavaScript("window.__crud.u1Name").second).toBe("Alice")
            expect(runtime.evaluateJavaScript("window.__crud.gk2").second).toBe("2")
            expect(runtime.evaluateJavaScript("window.__crud.uAllLen").second).toBe("2")
            expect(runtime.evaluateJavaScript("window.__crud.uKeys").second).toBe("1,2")
            expect(runtime.evaluateJavaScript("window.__crud.uCnt").second).toBe("3")
            expect(runtime.evaluateJavaScript("window.__crud.idxEmail").second).toBe("Bob")
            expect(runtime.evaluateJavaScript("window.__crud.idxEmailKey").second).toBe("3")
            expect(runtime.evaluateJavaScript("window.__crud.tagJvmCnt").second).toBe("2")
            expect(runtime.evaluateJavaScript("window.__crud.tagJvmKeys").second).toBe("1,2")
            expect(runtime.evaluateJavaScript("window.__crud.tagK8sCnt").second).toBe("1")
            expect(runtime.evaluateJavaScript("window.__crud.compIdx").second).toBe("Bob")
            expect(runtime.evaluateJavaScript("window.__crud.compStore").second).toBe("twenty")
            expect(runtime.evaluateJavaScript("window.__crud.cloned").second).toBe("true:5:255:2:2:true")
            expect(runtime.evaluateJavaScript("window.__crud.storeFwd").second).toBe("1:Alice|2:Bob|3:Cara")
            expect(runtime.evaluateJavaScript("window.__crud.kvUpdated").second).toBe("updated-kv")
            expect(runtime.evaluateJavaScript("window.__crud.keyPrev").second).toBe("3:true|2:true|1:true")
            expect(runtime.evaluateJavaScript("window.__crud.uniqTags").second).toBe("jvm,k8s,linux,ui")
            expect(runtime.evaluateJavaScript("window.__crud.advRes").second).toBe("1,3")
            expect(runtime.evaluateJavaScript("window.__crud.jumped").second).toBe("1:Alice|3:Cara")
            expect(runtime.evaluateJavaScript("window.__crud.afterDelCount").second).toBe("2")
            expect(runtime.evaluateJavaScript("window.__crud.dupEmailErr").second).toBe("ConstraintError")
            expect(runtime.evaluateJavaScript("window.__crud.tx5Aborted").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__crud.finalCount").second).toBe("2")
        } finally {
            runtime.dispose()
            GenericUI.activeFactory = prevFactory
        }
    }

    it("persistsAndReloadsIndexedDbAcrossRuntimeInstancesInIsolatedTempDir", timeoutMs = 20_000L) {
        val prevFactory = GenericUI.activeFactory
        val jsErrors = ArrayList<String>()
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val base = WorkerPlatformServices.createCacheDirectory("GenericUI", "webview-cache")
        base.ensureDirectoryExists()
        val tempDir = KNode.fs.mkdtempSync("${base.directoryPath.trimEnd('/', '\\')}${base.fileSeparator}idb-persist-")
        try {
            val rt1 = createIdbRuntime(storageEnabled = true, jsErrors = jsErrors)
            try {
                rt1.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://persist-idb.test/")
                val ctx1 = rt1.pluginContext
                val bridge1 = NjsIndexedDbBridge(ctx1.jsGlobal, ctx1.engine, ctx1.scheduler, ctx1.events, ctx1.windowObj).apply {
                    originStoragePersistence = NjsOriginStoragePersistence(customStorageRootDir = tempDir, storageEnabled = true)
                    install()
                }
                rt1.evaluateJavaScript(
                    """
                    (function() {
                      window.__p1 = false;
                      var req = indexedDB.open('PersistDb', 1);
                      req.onupgradeneeded = function(e) {
                        var db = e.target.result;
                        var st = db.createObjectStore('docs', { keyPath: 'id', autoIncrement: true });
                        st.createIndex('byTitle', 'title', { unique: false });
                      };
                      req.onsuccess = function(e) {
                        var db = e.target.result;
                        var tx = db.transaction('docs', 'readwrite');
                        tx.objectStore('docs').put({ title: 'SavedDoc', payload: new Uint8Array([7, 8, 9]) });
                        tx.oncomplete = function() { db.close(); window.__p1 = true; };
                      };
                    })();
                    """.trimIndent()
                )
                pumpIdbUntilDone(rt1, "window.__p1")
                expect(rt1.evaluateJavaScript("window.__p1").second).toBe("true")
                // reference bridge1 to prevent dead var
                expect(bridge1.originStoragePersistence != null).toBe(true)
            } finally {
                rt1.dispose()
            }

            val rt2 = createIdbRuntime(storageEnabled = true, jsErrors = jsErrors)
            try {
                rt2.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://persist-idb.test/")
                val ctx2 = rt2.pluginContext
                NjsIndexedDbBridge(ctx2.jsGlobal, ctx2.engine, ctx2.scheduler, ctx2.events, ctx2.windowObj).apply {
                    originStoragePersistence = NjsOriginStoragePersistence(customStorageRootDir = tempDir, storageEnabled = true)
                    install()
                }
                rt2.evaluateJavaScript(
                    """
                    (function() {
                      window.__p2 = { done: false };
                      var req = indexedDB.open('PersistDb');
                      req.onsuccess = function(e) {
                        var db = e.target.result;
                        window.__p2.ver = db.version;
                        var tx = db.transaction('docs', 'readonly');
                        tx.objectStore('docs').get(1).onsuccess = function(gev) {
                          var rec = gev.target.result;
                          window.__p2.title = rec.title;
                          window.__p2.bytes = rec.payload[0] + ',' + rec.payload[1] + ',' + rec.payload[2];
                          db.close();
                          window.__p2.done = true;
                        };
                      };
                    })();
                    """.trimIndent()
                )
                pumpIdbUntilDone(rt2, "window.__p2.done")
                expect(jsErrors).toEqual(emptyList<String>())
                expect(rt2.evaluateJavaScript("window.__p2.done").second).toBe("true")
                expect(rt2.evaluateJavaScript("window.__p2.ver").second).toBe("1")
                expect(rt2.evaluateJavaScript("window.__p2.title").second).toBe("SavedDoc")
                expect(rt2.evaluateJavaScript("window.__p2.bytes").second).toBe("7,8,9")
            } finally {
                rt2.dispose()
            }
        } finally {
            KNode.fs.rmSync(tempDir, KNodeFsRmOptions(recursive = true, force = true))
            GenericUI.activeFactory = prevFactory
        }
    }
}
