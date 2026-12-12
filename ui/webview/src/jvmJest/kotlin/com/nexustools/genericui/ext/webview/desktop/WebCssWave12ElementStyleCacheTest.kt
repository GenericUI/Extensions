package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val webCssWave12ElementStyleCacheSuite: JestSuiteNode = jestSuite("WebCssWave12ElementStyleCacheTest") {

    it("resolvingUnchangedElementReturnsCachedInstanceAndUnrelatedBranchMutationKeepsSiblingCached") {
        val html = """
            <!DOCTYPE html>
            <html>
            <head>
              <style>
                .box { color: rgb(10, 20, 30); z-index: 5; }
                .box.alt { color: rgb(40, 50, 60); }
              </style>
            </head>
            <body>
              <div id="branch-a">
                <span id="target-a" class="box">A</span>
              </div>
              <div id="branch-b">
                <span id="target-b" class="box">B</span>
              </div>
            </body>
            </html>
        """.trimIndent()

        val engine = WebAlienDocumentEngine(
            initialWidth = 800,
            initialHeight = 600,
            capabilities = WebViewResolvedCapabilities(),
            allowFileAccess = false
        )
        try {
            val doc = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
                "https://wave12-cache-hit.test/"
            )
            engine.replaceDocument(doc)
            engine.ensureLayoutSynced()

            val targetA = doc.getElementById("target-a")!!
            val targetB = doc.getElementById("target-b")!!

            val resolvedA1 = engine.cssResolver.resolveElementStyle(targetA, 800, 600)
            val resolvedA2 = engine.cssResolver.resolveElementStyle(targetA, 800, 600)
            expect(resolvedA1 === resolvedA2).toBe(true)

            val resolvedB1 = engine.cssResolver.resolveElementStyle(targetB, 800, 600)
            // Mutate unrelated branch B; branch A must remain cached by reference identity.
            targetB.addClass("alt")

            val resolvedA3 = engine.cssResolver.resolveElementStyle(targetA, 800, 600)
            expect(resolvedA3 === resolvedA1).toBe(true)

            val resolvedB2 = engine.cssResolver.resolveElementStyle(targetB, 800, 600)
            expect(resolvedB2 === resolvedB1).toBe(false)
            expect(resolvedB2.mergedStyle.color).toEqual(RgbaColor(40, 50, 60, 255))
        } finally {
            engine.dispose()
        }
    }

    it("mutatingParentInlineStyleInvalidatesDescendantsAndPropagatesInheritedColor") {
        val html = """
            <!DOCTYPE html>
            <html>
            <head><style></style></head>
            <body>
              <div id="parent" style="color: rgb(1, 2, 3);">
                <div id="middle">
                  <span id="leaf">Leaf</span>
                </div>
              </div>
            </body>
            </html>
        """.trimIndent()

        val engine = WebAlienDocumentEngine(
            initialWidth = 800,
            initialHeight = 600,
            capabilities = WebViewResolvedCapabilities(),
            allowFileAccess = false
        )
        try {
            val doc = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
                "https://wave12-inherit.test/"
            )
            engine.replaceDocument(doc)
            engine.ensureLayoutSynced()

            val parent = doc.getElementById("parent")!!
            val leaf = doc.getElementById("leaf")!!

            val initialLeaf = engine.cssResolver.resolveElementStyle(leaf, 800, 600)
            expect(initialLeaf.mergedStyle.color).toEqual(RgbaColor(1, 2, 3, 255))

            parent.setInlineStyleProperty("color", "rgb(4, 5, 6)")

            val updatedLeaf = engine.cssResolver.resolveElementStyle(leaf, 800, 600)
            expect(updatedLeaf === initialLeaf).toBe(false)
            expect(updatedLeaf.mergedStyle.color).toEqual(RgbaColor(4, 5, 6, 255))
        } finally {
            engine.dispose()
        }
    }

    it("mutatingClassInvalidatesFollowingSiblingsMatchingAdjacentAndGeneralSiblingCombinators") {
        val html = """
            <!DOCTYPE html>
            <html>
            <head>
              <style>
                .trigger.on + .adj { color: rgb(200, 10, 20); }
                .trigger.on ~ .gen { z-index: 42; }
              </style>
            </head>
            <body>
              <div id="trigger" class="trigger">T</div>
              <div id="adj" class="adj">Adj</div>
              <div id="mid">Mid</div>
              <div id="gen" class="gen">Gen</div>
            </body>
            </html>
        """.trimIndent()

        val engine = WebAlienDocumentEngine(
            initialWidth = 800,
            initialHeight = 600,
            capabilities = WebViewResolvedCapabilities(),
            allowFileAccess = false
        )
        try {
            val doc = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
                "https://wave12-siblings.test/"
            )
            engine.replaceDocument(doc)
            engine.ensureLayoutSynced()

            val trigger = doc.getElementById("trigger")!!
            val adj = doc.getElementById("adj")!!
            val gen = doc.getElementById("gen")!!

            val adjBefore = engine.cssResolver.resolveElementStyle(adj, 800, 600)
            val genBefore = engine.cssResolver.resolveElementStyle(gen, 800, 600)
            expect(adjBefore.authorStyle.color).toBe(null)
            expect(genBefore.authorStyle.zIndex).toBe(null)

            trigger.addClass("on")

            val adjAfter = engine.cssResolver.resolveElementStyle(adj, 800, 600)
            val genAfter = engine.cssResolver.resolveElementStyle(gen, 800, 600)
            expect(adjAfter === adjBefore).toBe(false)
            expect(genAfter === genBefore).toBe(false)
            expect(adjAfter.authorStyle.color).toEqual(RgbaColor(200, 10, 20, 255))
            expect(genAfter.authorStyle.zIndex).toBe(42)

            trigger.removeClass("on")

            val adjReset = engine.cssResolver.resolveElementStyle(adj, 800, 600)
            val genReset = engine.cssResolver.resolveElementStyle(gen, 800, 600)
            expect(adjReset.authorStyle.color).toBe(null)
            expect(genReset.authorStyle.zIndex).toBe(null)
        } finally {
            engine.dispose()
        }
    }

    it("insertingRemovingChildAndMutatingHasDescendantInvalidatesStructuralAndHasCaches") {
        val html = """
            <!DOCTYPE html>
            <html>
            <head>
              <style>
                .slot:empty { z-index: 11; }
                .list > .item:last-child { color: rgb(7, 8, 9); }
                .card:has(.active) { position: relative; z-index: 99; }
              </style>
            </head>
            <body>
              <div id="slot" class="slot"></div>
              <div id="list" class="list">
                <div id="item1" class="item">1</div>
                <div id="item2" class="item">2</div>
              </div>
              <div id="card" class="card">
                <span id="badge">off</span>
              </div>
            </body>
            </html>
        """.trimIndent()

        val engine = WebAlienDocumentEngine(
            initialWidth = 800,
            initialHeight = 600,
            capabilities = WebViewResolvedCapabilities(),
            allowFileAccess = false
        )
        try {
            val doc = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
                "https://wave12-structural-has.test/"
            )
            engine.replaceDocument(doc)
            engine.ensureLayoutSynced()

            expect(doc.hasAnyHasStyleRule).toBe(true)

            val slot = doc.getElementById("slot")!!
            val item1 = doc.getElementById("item1")!!
            val item2 = doc.getElementById("item2")!!
            val card = doc.getElementById("card")!!
            val badge = doc.getElementById("badge")!!

            val slotEmpty = engine.cssResolver.resolveElementStyle(slot, 800, 600)
            expect(slotEmpty.authorStyle.zIndex).toBe(11)

            val insertedText = doc.createTextNode("filled")
            slot.appendChild(insertedText)
            val slotFilled = engine.cssResolver.resolveElementStyle(slot, 800, 600)
            expect(slotFilled === slotEmpty).toBe(false)
            expect(slotFilled.authorStyle.zIndex).toBe(null)

            slot.removeChild(insertedText)
            val slotEmptyAgain = engine.cssResolver.resolveElementStyle(slot, 800, 600)
            expect(slotEmptyAgain.authorStyle.zIndex).toBe(11)

            val item1Before = engine.cssResolver.resolveElementStyle(item1, 800, 600)
            expect(item1Before.authorStyle.color).toBe(null)
            expect(engine.cssResolver.resolveElementStyle(item2, 800, 600).authorStyle.color)
                .toEqual(RgbaColor(7, 8, 9, 255))

            val list = doc.getElementById("list")!!
            list.removeChild(item2)
            val item1After = engine.cssResolver.resolveElementStyle(item1, 800, 600)
            expect(item1After === item1Before).toBe(false)
            expect(item1After.authorStyle.color).toEqual(RgbaColor(7, 8, 9, 255))

            val cardBefore = engine.cssResolver.resolveElementStyle(card, 800, 600)
            expect(cardBefore.authorStyle.position).toBe(null)
            expect(cardBefore.authorStyle.zIndex).toBe(null)

            badge.addClass("active")
            val cardAfter = engine.cssResolver.resolveElementStyle(card, 800, 600)
            expect(cardAfter === cardBefore).toBe(false)
            expect(cardAfter.authorStyle.position).toBe(CssPosition.RELATIVE)
            expect(cardAfter.authorStyle.zIndex).toBe(99)
        } finally {
            engine.dispose()
        }
    }
}
