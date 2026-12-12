package com.nexustools.genericui.ext.webview.desktop.dom

import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val webDomHtml5ParsingAndSelectorsSuite: JestSuiteNode = jestSuite("WebDomHtml5ParsingAndSelectorsTest") {

    it("testWhatwgTokenizerContractsAcrossAll19Html5TestCases") {
        val doc = WebDomDocument("https://html5.test/")
        val divCtx = doc.createElement("div")

        fun parseIntoDiv(html: String): List<WebDomNode> =
            WebDomHtmlParser.parseFragment(html, divCtx, doc)

        val n1 = parseIntoDiv("<div<div>")
        expect((n1.first() as WebDomElement).nodeName).toEqual("DIV<DIV")

        val n2 = parseIntoDiv("<div foo<bar=''>")
        expect((n2.first() as WebDomElement).getAttributeNames().first()).toEqual("foo<bar")

        val n3 = parseIntoDiv("<div foo=`bar`>")
        expect((n3.first() as WebDomElement).getAttribute("foo")).toEqual("`bar`")

        val n4 = parseIntoDiv("<div \"foo=''>")
        expect((n4.first() as WebDomElement).getAttributeNames().first()).toEqual("\"foo")

        val n5 = parseIntoDiv("<a href='\nbar'></a>")
        expect((n5.first() as WebDomElement).getAttribute("href")).toEqual("\nbar")

        val n6 = parseIntoDiv("<!DOCTYPE html>")
        expect(n6.isEmpty()).toBe(true)

        val n7 = parseIntoDiv("\u000D")
        expect((n7.first() as WebDomText).nodeValue).toEqual("\u000A")

        val n7b = parseIntoDiv("a\r\nb\rc")
        expect((n7b.first() as WebDomText).nodeValue).toEqual("a\nb\nc")

        expect((parseIntoDiv("&lang;&rang;").first() as WebDomText).nodeValue).toEqual("\u27E8\u27E9")
        expect((parseIntoDiv("&apos;").first() as WebDomText).nodeValue).toEqual("'")
        expect((parseIntoDiv("&ImaginaryI;").first() as WebDomText).nodeValue).toEqual("\u2148")
        expect((parseIntoDiv("&Kopf;").first() as WebDomText).nodeValue).toEqual("\uD835\uDD42")
        expect((parseIntoDiv("&notinva;").first() as WebDomText).nodeValue).toEqual("\u2209")

        val n13 = parseIntoDiv("<?import namespace=\"foo\" implementation=\"#bar\">")
        expect(n13.first().nodeType).toEqual(WebDomNodeType.COMMENT_NODE)
        expect(n13.first().nodeValue).toEqual("?import namespace=\"foo\" implementation=\"#bar\"")

        val n14 = parseIntoDiv("<!--foo--bar-->")
        expect(n14.first().nodeType).toEqual(WebDomNodeType.COMMENT_NODE)
        expect(n14.first().nodeValue).toEqual("foo--bar")

        val n15 = parseIntoDiv("<![CDATA[x]]>")
        expect(n15.first().nodeType).toEqual(WebDomNodeType.COMMENT_NODE)
        expect(n15.first().nodeValue).toEqual("[CDATA[x]]")

        val svgCtx = doc.createElementNS(WebDomElement.SVG_NAMESPACE, "svg")
        val svgCdata = WebDomHtmlParser.parseFragment("<![CDATA[x]]>", svgCtx, doc)
        expect(svgCdata.first().nodeType).toEqual(WebDomNodeType.TEXT_NODE)
        expect(svgCdata.first().nodeValue).toEqual("x")

        val mathCtx = doc.createElementNS(WebDomElement.MATHML_NAMESPACE, "math")
        val mathCdata = WebDomHtmlParser.parseFragment("<![CDATA[y]]>", mathCtx, doc)
        expect(mathCdata.first().nodeType).toEqual(WebDomNodeType.TEXT_NODE)
        expect(mathCdata.first().nodeValue).toEqual("y")

        val n16 = parseIntoDiv("<textarea><!--</textarea>--></textarea>")
        expect(n16.first().firstChild?.nodeValue).toEqual("<!--")

        val n17 = parseIntoDiv("<textarea><!--</textarea>-->")
        expect(n17.first().firstChild?.nodeValue).toEqual("<!--")

        val n18 = parseIntoDiv("<style><!--</style>--></style>")
        expect(n18.first().firstChild?.nodeValue).toEqual("<!--")

        val n19 = parseIntoDiv("<style><!--</style>-->")
        expect(n19.first().firstChild?.nodeValue).toEqual("<!--")
    }

    it("testWhatwgTreeBuilderFragmentsFosterParentingAdoptionAgencyAndCompatMode") {
        val doc = WebDomDocument("https://tree.test/")

        // html context fragment with empty input creates HEAD and BODY
        val htmlCtx = doc.createElement("html")
        val htmlKids = WebDomHtmlParser.parseFragment("", htmlCtx, doc)
        expect(htmlKids.size).toEqual(2)
        expect(htmlKids[0].nodeName).toEqual("HEAD")
        expect(htmlKids[1].nodeName).toEqual("BODY")
        expect(htmlKids[0].nextSibling === htmlKids[1]).toBe(false) // detached until appended

        // table context fragment wraps <col> in <colgroup>
        val tableCtx = doc.createElement("table")
        val tableKids = WebDomHtmlParser.parseFragment("<col>", tableCtx, doc)
        expect(tableKids.size).toEqual(1)
        expect(tableKids[0].nodeName).toEqual("COLGROUP")
        expect(tableKids[0].firstChild?.nodeName).toEqual("COL")

        val divCtx = doc.createElement("div")

        // List whitespace preservation
        val listNodes = WebDomHtmlParser.parseFragment("<ul><li>A </li> <li>B</li></ul>", divCtx, doc)
        expect(listNodes.first().firstChild?.firstChild?.nodeValue).toEqual("A ")

        // Table foster parenting + <form> & <input type=hidden>
        val fosterNodes = WebDomHtmlParser.parseFragment(
            "<table><form><input type=hidden><input></form><div></div></table>",
            divCtx,
            doc
        )
        expect(fosterNodes.size).toEqual(3)
        expect(fosterNodes[0].nodeName).toEqual("INPUT")
        expect(fosterNodes[1].nodeName).toEqual("DIV")
        val tableNode = fosterNodes[2] as WebDomElement
        expect(tableNode.nodeName).toEqual("TABLE")
        expect(tableNode.firstChild?.nodeName).toEqual("FORM")
        expect(tableNode.firstChild?.firstChild).toBeNull()
        expect(tableNode.lastChild?.nodeName).toEqual("INPUT")
        expect((tableNode.lastChild as WebDomElement).getAttribute("type")).toEqual("hidden")

        // Adoption Agency Algorithm: <i>A<b>B<p></i>C</b>D
        val aaNodes = WebDomHtmlParser.parseFragment("<i>A<b>B<p></i>C</b>D", divCtx, doc)
        expect(aaNodes.size).toEqual(3)
        val firstI = aaNodes[0] as WebDomElement
        expect(firstI.nodeName).toEqual("I")
        expect(firstI.childNodes.size).toEqual(2)
        expect(firstI.childNodes[0].nodeValue).toEqual("A")
        expect(firstI.childNodes[1].nodeName).toEqual("B")
        expect(firstI.childNodes[1].firstChild?.nodeValue).toEqual("B")

        val emptyB = aaNodes[1] as WebDomElement
        expect(emptyB.nodeName).toEqual("B")
        expect(emptyB.firstChild).toBeNull()

        val p = aaNodes[2] as WebDomElement
        expect(p.nodeName).toEqual("P")
        expect(p.childNodes.size).toEqual(2)
        val bInP = p.childNodes[0] as WebDomElement
        expect(bInP.nodeName).toEqual("B")
        expect(bInP.childNodes.size).toEqual(2)
        expect(bInP.childNodes[0].nodeName).toEqual("I")
        expect(bInP.childNodes[0].firstChild).toBeNull()
        expect(bInP.childNodes[1].nodeValue).toEqual("C")
        expect(p.childNodes[1].nodeValue).toEqual("D")

        // Namespaces for HTML, SVG, MathML
        val htmlDiv = WebDomHtmlParser.parseFragment("<div></div>", divCtx, doc).first() as WebDomElement
        expect(htmlDiv.namespaceURI).toEqual(WebDomElement.HTML_NAMESPACE)
        val svgRoot = WebDomHtmlParser.parseFragment("<svg></svg>", divCtx, doc).first() as WebDomElement
        expect(svgRoot.namespaceURI).toEqual(WebDomElement.SVG_NAMESPACE)
        val mathRoot = WebDomHtmlParser.parseFragment("<math></math>", divCtx, doc).first() as WebDomElement
        expect(mathRoot.namespaceURI).toEqual(WebDomElement.MATHML_NAMESPACE)

        // compatMode checks
        val stdDoc = WebDomHtmlParser.toWebDomDocument(
            DomHandler.parseDocument("<!DOCTYPE html><html><body>ok</body></html>", WebDomHtmlParser.HTML_OPTIONS)
        )
        expect(stdDoc.compatMode).toEqual("CSS1Compat")

        val missingDoctypeDoc = WebDomHtmlParser.toWebDomDocument(
            DomHandler.parseDocument("<html><body>quirks</body></html>", WebDomHtmlParser.HTML_OPTIONS)
        )
        expect(missingDoctypeDoc.compatMode).toEqual("BackCompat")

        val badDoctypeDoc = WebDomHtmlParser.toWebDomDocument(
            DomHandler.parseDocument("<!DOCTYPE foo><html><body>quirks</body></html>", WebDomHtmlParser.HTML_OPTIONS)
        )
        expect(badDoctypeDoc.compatMode).toEqual("BackCompat")

        val oldHtml32Doc = WebDomHtmlParser.toWebDomDocument(
            DomHandler.parseDocument(
                "<!DOCTYPE HTML PUBLIC \"-//W3C//DTD HTML 3.2 Final//EN\"><html><body>quirks</body></html>",
                WebDomHtmlParser.HTML_OPTIONS
            )
        )
        expect(oldHtml32Doc.compatMode).toEqual("BackCompat")

        val strict401Doc = WebDomHtmlParser.toWebDomDocument(
            DomHandler.parseDocument(
                "<!DOCTYPE HTML PUBLIC \"-//W3C//DTD HTML 4.01//EN\" \"http://www.w3.org/TR/html4/strict.dtd\"><html><body>strict</body></html>",
                WebDomHtmlParser.HTML_OPTIONS
            )
        )
        expect(strict401Doc.compatMode).toEqual("CSS1Compat")
    }

    it("testHtml5FormAndEditingSelectorsInRangeOutOfRangeReadWriteReadOnlyRequiredOptional") {
        val doc = WebDomHtmlParser.toWebDomDocument(
            DomHandler.parseDocument("<!DOCTYPE html><html><head></head><body></body></html>", WebDomHtmlParser.HTML_OPTIONS)
        )
        val body = doc.body!!

        val plainDiv = doc.createElement("div")
        plainDiv.id = "plain"
        plainDiv.setAttribute("required", "true")
        body.appendChild(plainDiv)
        expect(WebDomSelectorMatcher.matches(plainDiv, ":required")).toBe(false)
        expect(WebDomSelectorMatcher.matches(plainDiv, ":optional")).toBe(false)
        expect(WebDomSelectorMatcher.matches(plainDiv, ":read-only")).toBe(true)
        expect(WebDomSelectorMatcher.matches(plainDiv, ":read-write")).toBe(false)

        val textInput = doc.createElement("input")
        textInput.id = "txt"
        textInput.setAttribute("type", "text")
        body.appendChild(textInput)
        expect(WebDomSelectorMatcher.matches(textInput, ":optional")).toBe(true)
        expect(WebDomSelectorMatcher.matches(textInput, ":required")).toBe(false)
        expect(WebDomSelectorMatcher.matches(textInput, ":read-write")).toBe(true)
        expect(WebDomSelectorMatcher.matches(textInput, ":read-only")).toBe(false)
        expect(WebDomSelectorMatcher.matches(textInput, ":in-range")).toBe(false)
        expect(WebDomSelectorMatcher.matches(textInput, ":out-of-range")).toBe(false)

        textInput.setAttribute("required", "true")
        expect(WebDomSelectorMatcher.matches(textInput, ":required")).toBe(true)
        expect(WebDomSelectorMatcher.matches(textInput, ":optional")).toBe(false)

        textInput.setAttribute("readonly", "readonly")
        expect(WebDomSelectorMatcher.matches(textInput, ":read-only")).toBe(true)
        expect(WebDomSelectorMatcher.matches(textInput, ":read-write")).toBe(false)

        val numInput = doc.createElement("input")
        numInput.id = "num"
        numInput.setAttribute("type", "number")
        numInput.setAttribute("min", "10")
        numInput.setAttribute("max", "20")
        numInput.setAttribute("value", "15")
        body.appendChild(numInput)
        expect(WebDomSelectorMatcher.matches(numInput, ":in-range")).toBe(true)
        expect(WebDomSelectorMatcher.matches(numInput, ":out-of-range")).toBe(false)

        numInput.setAttribute("value", "25")
        expect(WebDomSelectorMatcher.matches(numInput, ":out-of-range")).toBe(true)
        expect(WebDomSelectorMatcher.matches(numInput, ":in-range")).toBe(false)

        numInput.setAttribute("disabled", "")
        expect(WebDomSelectorMatcher.matches(numInput, ":out-of-range")).toBe(false)
        expect(WebDomSelectorMatcher.matches(numInput, ":in-range")).toBe(false)
        expect(WebDomSelectorMatcher.matches(numInput, ":read-only")).toBe(true)

        val ta = doc.createElement("textarea")
        body.appendChild(ta)
        expect(WebDomSelectorMatcher.matches(ta, ":read-write")).toBe(true)
        expect(WebDomSelectorMatcher.matches(ta, ":optional")).toBe(true)
        ta.setAttribute("readonly", "")
        expect(WebDomSelectorMatcher.matches(ta, ":read-only")).toBe(true)

        // Inherited contenteditable and nested contenteditable=false
        val editableHost = doc.createElement("div")
        editableHost.id = "editHost"
        editableHost.setAttribute("contenteditable", "true")
        val inheritedSpan = doc.createElement("span")
        val nestedFalse = doc.createElement("div")
        nestedFalse.id = "nestedFalse"
        nestedFalse.setAttribute("contenteditable", "false")
        val nestedSpan = doc.createElement("span")
        nestedFalse.appendChild(nestedSpan)
        editableHost.append(inheritedSpan, nestedFalse)
        body.appendChild(editableHost)

        expect(WebDomSelectorMatcher.querySelector(doc, "#editHost:read-write") === editableHost).toBe(true)
        expect(WebDomSelectorMatcher.matches(inheritedSpan, ":read-write")).toBe(true)
        expect(WebDomSelectorMatcher.querySelector(doc, "#nestedFalse:read-only") === nestedFalse).toBe(true)
        expect(WebDomSelectorMatcher.matches(nestedSpan, ":read-only")).toBe(true)
        expect(WebDomSelectorMatcher.matches(nestedSpan, ":read-write")).toBe(false)

        // document.designMode = "on" makes connected elements :read-write
        doc.designMode = "ON"
        expect(doc.designMode).toEqual("on")
        expect(WebDomSelectorMatcher.matches(plainDiv, ":read-write")).toBe(true)
        expect(WebDomSelectorMatcher.matches(plainDiv, ":read-only")).toBe(false)
        doc.designMode = "off"
        expect(doc.designMode).toEqual("off")
        expect(WebDomSelectorMatcher.matches(plainDiv, ":read-only")).toBe(true)
    }
}
