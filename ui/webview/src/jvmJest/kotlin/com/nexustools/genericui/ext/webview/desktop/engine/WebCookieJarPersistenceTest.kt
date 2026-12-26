package com.nexustools.genericui.ext.webview.desktop.engine

import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import java.io.File

@JestSuite
fun webCookieJarPersistenceTest() = jestSuite("WebCookieJar Persistence") {
    it("persists cookies to cookies.btf1 and merges across instances") {
        val tmpDir = File(System.getProperty("java.io.tmpdir"), "gui-cookie-test-${System.nanoTime()}")
        tmpDir.mkdirs()
        try {
            val jar1 = WebCookieJar()
            jar1.configurePersistence(tmpDir.absolutePath, persistCookies = true)
            jar1.storeFromSetCookieHeader("https://example.com/", "session=abc123; Path=/; HttpOnly")
            expect(jar1.cookieHeaderForUrl("https://example.com/")).toBe("session=abc123")

            val cookieFile = File(tmpDir, "cookies.btf1")
            expect(cookieFile.exists()).toBe(true)

            val jar2 = WebCookieJar()
            jar2.configurePersistence(tmpDir.absolutePath, persistCookies = true)
            expect(jar2.cookieHeaderForUrl("https://example.com/")).toBe("session=abc123")
            expect(jar2.documentCookieString("https://example.com/")).toBe("")
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}
