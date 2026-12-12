package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceLoader
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val webViewWave11FinalRenderBudgetSuite: JestSuiteNode = jestSuite("WebViewWave11FinalRenderBudgetTest") {

    it("capRemainingSubresourceBudgetPreservesCacheAndExhaustsUncachedNetworkFetchesWhenZero", timeoutMs = 15_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val loader = WebResourceLoader(allowFileAccess = false)
        val fetchCounts = LinkedHashMap<String, Int>()
        loader.customFetcher = { rawUrl, _ ->
            fetchCounts[rawUrl] = (fetchCounts[rawUrl] ?: 0) + 1
            WebResourceResult(
                url = rawUrl,
                status = 200,
                statusText = "OK",
                mimeType = "text/css",
                bytes = "body{}".encodeToByteArray()
            )
        }

        val cachedUrl = "https://wave11-budget.test/cached.css"
        val uncachedUrl = "https://wave11-budget.test/uncached.css"
        val secondUncachedUrl = "https://wave11-budget.test/uncached-2.css"

        // Outside an active session, capRemainingSubresourceBudget is a no-op.
        loader.capRemainingSubresourceBudget(0L)
        val preSessionRes = loader.loadSubresourceSync(cachedUrl)
        expect(preSessionRes.status).toBe(200)
        expect(fetchCounts[cachedUrl]).toBe(1)

        loader.beginSubresourceSession(budgetMs = 30_000L)
        try {
            val cachedFetch = loader.loadSubresourceSync(cachedUrl)
            expect(cachedFetch.status).toBe(200)
            expect(fetchCounts[cachedUrl]).toBe(2)

            // Cap remaining budget to 0ms; cached entry stays warm while uncached network fetches immediately exhaust.
            loader.capRemainingSubresourceBudget(0L)

            val cacheHit = loader.loadSubresourceSync(cachedUrl)
            expect(cacheHit.status).toBe(200)
            expect(cacheHit.decodeUtf8Text()).toBe("body{}")
            expect(fetchCounts[cachedUrl]).toBe(2)

            val exhausted = loader.loadSubresourceSync(uncachedUrl)
            expect(exhausted.status).toBe(408)
            expect(exhausted.statusText).toBe("Page Subresource Budget Exhausted")
            expect(fetchCounts[uncachedUrl] ?: 0).toBe(0)

            // Raising the cap argument does not expand an already-tightened budget.
            loader.capRemainingSubresourceBudget(5_000L)
            val stillExhausted = loader.loadSubresourceSync(secondUncachedUrl)
            expect(stillExhausted.status).toBe(408)
            expect(fetchCounts[secondUncachedUrl] ?: 0).toBe(0)
        } finally {
            loader.endSubresourceSession()
        }

        // After endSubresourceSession(), subresourceSessionActive is false and cache/budget state is cleared.
        val postSessionRes = loader.loadSubresourceSync(uncachedUrl)
        expect(postSessionRes.status).toBe(200)
        expect(fetchCounts[uncachedUrl]).toBe(1)
    }

    it("capRemainingSubresourceBudgetAccountsForElapsedNetworkTime", timeoutMs = 15_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val loader = WebResourceLoader(allowFileAccess = false)
        val fetchCounts = LinkedHashMap<String, Int>()
        loader.customFetcher = { rawUrl, _ ->
            fetchCounts[rawUrl] = (fetchCounts[rawUrl] ?: 0) + 1
            Thread.sleep(25L)
            WebResourceResult(
                url = rawUrl,
                status = 200,
                statusText = "OK",
                mimeType = "application/javascript",
                bytes = "1+1".encodeToByteArray()
            )
        }

        val firstUrl = "https://wave11-budget.test/first.js"
        val secondUrl = "https://wave11-budget.test/second.js"
        val thirdUrl = "https://wave11-budget.test/third.js"

        loader.beginSubresourceSession(budgetMs = 30_000L)
        try {
            expect(loader.loadSubresourceSync(firstUrl).status).toBe(200)
            expect(fetchCounts[firstUrl]).toBe(1)

            // Tightening to a positive remaining window still permits subsequent fetches within that cap.
            loader.capRemainingSubresourceBudget(5_000L)
            expect(loader.loadSubresourceSync(secondUrl).status).toBe(200)
            expect(fetchCounts[secondUrl]).toBe(1)

            // Tightening to 0ms after network elapsed time stops new uncached network fetches while preserving cache.
            loader.capRemainingSubresourceBudget(0L)
            expect(loader.loadSubresourceSync(firstUrl).status).toBe(200)
            expect(loader.loadSubresourceSync(secondUrl).status).toBe(200)
            expect(fetchCounts[firstUrl]).toBe(1)
            expect(fetchCounts[secondUrl]).toBe(1)

            val blocked = loader.loadSubresourceSync(thirdUrl)
            expect(blocked.status).toBe(408)
            expect(fetchCounts[thirdUrl] ?: 0).toBe(0)
        } finally {
            loader.endSubresourceSession()
        }
    }
}
