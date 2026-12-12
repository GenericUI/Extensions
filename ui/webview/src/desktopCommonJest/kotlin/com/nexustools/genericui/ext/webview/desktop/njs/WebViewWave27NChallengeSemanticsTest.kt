package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebViewKNodeBootstrap
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave27Runtime(
    jsErrors: MutableList<String> = ArrayList(),
    consoleLogs: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities(),
        userAgentOverride = null,
        onConsoleMessage = { lvl, msg, _, _ -> consoleLogs.add("$lvl:$msg") },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

@JestSuite
val webViewWave27NChallengeSemanticsSuite: JestSuiteNode =
    jestSuite("WebViewWave27NChallengeSemanticsTest") {

        it("dateIsoTimezoneOffsetsDividedAsArrayIndexAndPow", timeoutMs = 30_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave27Runtime(jsErrors = jsErrors)
            try {
                val html = """
                    <!DOCTYPE html>
                    <html><body>
                      <script>
                        window.__w27T1Done = false;
                        window.__w27T1Errors = [];
                        (function () {
                          function check(label, actual, expected) {
                            if (actual !== expected) {
                              window.__w27T1Errors.push(label + ": got " + String(actual) + " expected " + String(expected));
                            }
                          }
                          try {
                            check("offset-0645", new Date("1969-12-31T17:16:20.000-06:45") / 1000, 80);
                            check("offset+0700", new Date("1970-01-01T06:59:51.000+07:00") / 1000, -9);
                            check("offset+0200", new Date("1970-01-01T02:00:03.000+02:00") / 1000, 3);
                            check("offset-0330", new Date("1969-12-31T20:30:29.000-03:30") / 1000, 29);
                            check("offset+0915", new Date("1970-01-01T09:15:41.000+09:15") / 1000, 41);
                            check("offset-1100", new Date("1969-12-31T13:01:28.000-11:00") / 1000, 88);
                            check("offset-0700", new Date("1969-12-31T17:01:14.000-07:00") / 1000, 74);

                            var indexed = (function (d) {
                              var arr = ["z0", "z1", "z2", "ok"];
                              return arr[new d("1970-01-01T02:00:03.000+02:00") / 1000];
                            }(Date));
                            check("dateParamArrayIndex", indexed, "ok");

                            var powExpr = 3 - 0 * 7 ** (new Date("1970-01-01T02:00:03.000+02:00") / 1000);
                            check("powWithDateDiv1000", powExpr, 3);
                          } catch (e) {
                            window.__w27T1Errors.push("exception: " + String(e));
                          }
                          window.__w27T1Done = true;
                        })();
                      </script>
                    </body></html>
                """.trimIndent()
                runtime.loadHtml(html, "https://wave27.test/date-iso-offsets.html")
                runtime.stepPeriodicTick(16f)

                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__w27T1Done").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__w27T1Errors.join(' | ')").second).toBe("")
            } finally {
                runtime.dispose()
            }
        }

        it("switchWithMiddleDefaultFallthroughAndContinueInForLoop", timeoutMs = 30_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave27Runtime(jsErrors = jsErrors)
            try {
                val html = """
                    <!DOCTYPE html>
                    <html><body>
                      <script>
                        window.__w27T2Done = false;
                        window.__w27T2Errors = [];
                        (function () {
                          function check(label, actual, expected) {
                            if (actual !== expected) {
                              window.__w27T2Errors.push(label + ": got " + String(actual) + " expected " + String(expected));
                            }
                          }
                          try {
                            var k = 46, l = [];
                            for (; l.length < 5 && ++k < 200; ) {
                              switch (k) {
                                case 48: k = 49;
                                default: l.push(String.fromCharCode(k));
                                case 91:
                                case 92: break;
                                case 50: k = 51; continue;
                                case 52: l.push("!");
                              }
                            }
                            check("l.join", l.join(""), "/1!56");
                            check("k", k, 54);
                          } catch (e) {
                            window.__w27T2Errors.push("exception: " + String(e));
                          }
                          window.__w27T2Done = true;
                        })();
                      </script>
                    </body></html>
                """.trimIndent()
                runtime.loadHtml(html, "https://wave27.test/switch-middle-default.html")
                runtime.stepPeriodicTick(16f)

                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__w27T2Done").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__w27T2Errors.join(' | ')").second).toBe("")
            } finally {
                runtime.dispose()
            }
        }

        it("regexLiteralsWithSlashInCharClassAndLoneBracesInArray", timeoutMs = 30_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave27Runtime(jsErrors = jsErrors)
            try {
                val html = """
                    <!DOCTYPE html>
                    <html><body>
                      <script>
                        window.__w27T3Done = false;
                        window.__w27T3Errors = [];
                        (function () {
                          function check(label, actual, expected) {
                            if (actual !== expected) {
                              window.__w27T3Errors.push(label + ": got " + String(actual) + " expected " + String(expected));
                            }
                          }
                          try {
                            var arr = [1, /();[/,-88,/,]{/, 2, /()'[,](({()\/){)}[}]/, 3];
                            check("arr.length", arr.length, 5);
                            check("arr[0]", arr[0], 1);
                            check("arr[2]", arr[2], 2);
                            check("arr[4]", arr[4], 3);
                            check("arr[1] instanceof RegExp", arr[1] instanceof RegExp, true);
                            check("arr[3] instanceof RegExp", arr[3] instanceof RegExp, true);
                            check("arr[1].test(';/{')", arr[1].test(";/{"), true);
                            check("arr[1].test(';')", arr[1].test(";"), false);
                            check("arr[3].test(\"',{/{}}\")", arr[3].test("',{/{}}"), true);
                            check("arr[3].test(\"'\")", arr[3].test("'"), false);
                          } catch (e) {
                            window.__w27T3Errors.push("exception: " + String(e));
                          }
                          window.__w27T3Done = true;
                        })();
                      </script>
                    </body></html>
                """.trimIndent()
                runtime.loadHtml(html, "https://wave27.test/regex-charclass-braces.html")
                runtime.stepPeriodicTick(16f)

                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__w27T3Done").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__w27T3Errors.join(' | ')").second).toBe("")
            } finally {
                runtime.dispose()
            }
        }

        it("arrayRotationSpliceForEachThisArgAndIndirectCommaCall", timeoutMs = 30_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave27Runtime(jsErrors = jsErrors)
            try {
                val html = """
                    <!DOCTYPE html>
                    <html><body>
                      <script>
                        window.__w27T4Done = false;
                        window.__w27T4Errors = [];
                        (function () {
                          function check(label, actual, expected) {
                            if (actual !== expected) {
                              window.__w27T4Errors.push(label + ": got " + String(actual) + " expected " + String(expected));
                            }
                          }
                          try {
                            var rot = function (arr, c) {
                              arr.splice(-((c % arr.length + arr.length) % arr.length)).reverse().forEach(function (m) {
                                arr.unshift(m);
                              });
                            };

                            var d0 = ["a", "b", "c", "d", "e"];
                            rot(d0, 0);
                            check("rot(0)", d0.join(""), "abcde");

                            var d3 = ["a", "b", "c", "d", "e"];
                            rot(d3, 3);
                            check("rot(3)", d3.join(""), "cdeab");

                            var s = ["x", "y", "z"];
                            s.splice(0, 1, s.splice(2, 1, s[0])[0]);
                            check("nestedSpliceSwap", s.join(""), "zyx");

                            var table = ["a", "b", "c", "d"];
                            var q = table.length;
                            var e = ["b", "c"];
                            var seed = "ad";
                            var thisArr = seed.split("");
                            var r = e.forEach(function (u, v, z) {
                              this.push(z[v] = table[(table.indexOf(u) - table.indexOf(this[v]) + v + q--) % table.length]);
                            }, thisArr);
                            check("forEachReturn", r, undefined);
                            check("forEachMutatedTarget", e.join(""), "bd");
                            check("forEachMutatedThisArg", thisArr.join(""), "adbd");
                            check("forEachCounterQ", q, 2);

                            var box = [0, function (a, b) {
                              return {
                                notBox: this !== box,
                                defaultThis: this === undefined || this === globalThis,
                                sum: a + b
                              };
                            }];
                            var callRes = (0, box[1])(10, 20);
                            check("commaCall.notBox", callRes.notBox, true);
                            check("commaCall.defaultThis", callRes.defaultThis, true);
                            check("commaCall.sum", callRes.sum, 30);

                            var f = [0];
                            f[1] = f;
                            f[1][0] = 42;
                            check("selfRefArray", f[0], 42);

                            check("typeofUndeclared", typeof __undeclared_guard_var__, "undefined");
                          } catch (e) {
                            window.__w27T4Errors.push("exception: " + String(e));
                          }
                          window.__w27T4Done = true;
                        })();
                      </script>
                    </body></html>
                """.trimIndent()
                runtime.loadHtml(html, "https://wave27.test/array-rot-comma-call.html")
                runtime.stepPeriodicTick(16f)

                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__w27T4Done").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__w27T4Errors.join(' | ')").second).toBe("")
            } finally {
                runtime.dispose()
            }
        }
    }
