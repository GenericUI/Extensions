package com.nexustools.genericui.ext.webview.desktop.dom

import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val webDomAndShadowTreeDepthSuite: JestSuiteNode = jestSuite("WebDomAndShadowTreeDepthTest") {

    it("testNodeTraversalMutationsNormalizeCloneComparePositionAndErrors") {
        val doc = WebDomDocument("https://dom.example.org:8443/app/index.html")
        val mutations = ArrayList<WebDomMutationRecord>()
        val connectedTags = ArrayList<String>()
        val disconnectedTags = ArrayList<String>()
        val dynamicScripts = ArrayList<String>()
        var domChangedCount = 0

        doc.onMutation = { mutations.add(it) }
        doc.onElementConnected = { connectedTags.add(it.lowerTagName) }
        doc.onElementDisconnected = { disconnectedTags.add(it.lowerTagName) }
        doc.onDynamicScriptInserted = { dynamicScripts.add(it.id) }
        doc.onDomChanged = { domChangedCount++ }

        val html = doc.createElement("html")
        val head = doc.createElement("head")
        val body = doc.createElement("body")
        html.append(head, body)
        doc.appendChild(html)

        expect(doc.documentElement === html).toBe(true)
        expect(doc.scrollingElement === html).toBe(true)
        expect(doc.getDomain()).toEqual("dom.example.org")

        doc.title = "First Title"
        expect(doc.title).toEqual("First Title")
        doc.title = "Updated Title"
        expect(doc.title).toEqual("Updated Title")

        val p1 = doc.createElement("p")
        val p2 = doc.createElement("p")
        val p3 = doc.createElement("p")
        val comment = doc.createComment("note")
        expect(comment.length).toEqual(4)
        expect(comment.nodeValue).toEqual("note")
        comment.nodeValue = "updated"
        expect(comment.serializeOuterHtml()).toEqual("<!--updated-->")

        val t1 = doc.createTextNode("Hello ")
        val t2 = doc.createTextNode("World & <Tag>")
        val tEmpty = doc.createTextNode("")
        expect(t1.wholeText).toEqual("Hello ")
        expect(t1.length).toEqual(6)
        expect(t2.serializeOuterHtml()).toEqual("World &amp; &lt;Tag&gt;")

        p1.append(t1, t2, tEmpty)
        expect(p1.hasChildNodes()).toBe(true)
        p1.normalize()
        expect(p1.childNodes.size).toEqual(1)
        expect(p1.textContent).toEqual("Hello World & <Tag>")

        // splitText
        val merged = p1.firstChild as WebDomText
        val secondHalf = merged.splitText(6)
        expect(merged.data).toEqual("Hello ")
        expect(secondHalf.data).toEqual("World & <Tag>")
        secondHalf.nodeValue = "DOM"
        expect(p1.textContent).toEqual("Hello DOM")

        // prepend / before / after / replaceChild / replaceWith / remove
        body.append(p2)
        body.prepend(p1)
        p2.after(comment)
        p2.before(p3)
        expect(body.childElementCount).toEqual(3)
        expect(body.firstElementChild === p1).toBe(true)
        expect(body.lastElementChild === p2).toBe(true)
        expect(p1.nextElementSibling === p3).toBe(true)
        expect(p2.previousElementSibling === p3).toBe(true)
        expect(comment.previousSibling === p2).toBe(true)
        expect(p2.nextSibling === comment).toBe(true)

        val p4 = doc.createElement("span")
        body.replaceChild(p4, p3)
        expect(p4.parentNode === body).toBe(true)
        expect(p3.parentNode).toBeNull()
        expect(body.replaceChild(p4, p4) === p4).toBe(true)

        val p5 = doc.createElement("em")
        p4.replaceWith(p5)
        expect(p5.parentNode === body).toBe(true)
        p5.remove()
        expect(p5.parentNode).toBeNull()

        // DocumentFragment insertion & getElementById
        val frag = doc.createDocumentFragment()
        val fDiv = doc.createElement("div")
        fDiv.id = "frag-div"
        val fScript = doc.createElement("script")
        fScript.id = "dyn-js"
        frag.append(fDiv, fScript)
        expect(frag.getElementById("frag-div") === fDiv).toBe(true)
        expect(frag.getElementById("missing")).toBeNull()
        body.appendChild(frag)
        expect(frag.childNodes.isEmpty()).toBe(true)
        expect(dynamicScripts).toEqual(listOf("dyn-js"))

        // Template deep clone + importNode + adoptNode
        val tpl = doc.createElement("template")
        tpl.innerHTML = "<b id='tpl-b'>Bold</b>"
        expect(tpl.innerHTML).toEqual("<b id=\"tpl-b\">Bold</b>")
        val clonedTpl = tpl.cloneNode(deep = true) as WebDomElement
        expect(clonedTpl.templateContent.getElementById("tpl-b")?.textContent).toEqual("Bold")

        val otherDoc = WebDomDocument("https://other.test/")
        val imported = otherDoc.importNode(clonedTpl, deep = true) as WebDomElement
        expect(imported.ownerDocument === otherDoc).toBe(true)
        val foreign = otherDoc.createElement("article")
        foreign.appendChild(otherDoc.createTextNode("Adopted"))
        val adopted = doc.adoptNode(foreign)
        expect(adopted.ownerDocument === doc).toBe(true)
        expect(adopted.firstChild?.ownerDocument === doc).toBe(true)

        // compareDocumentPosition
        val detached = doc.createElement("div")
        expect(body.compareDocumentPosition(body)).toEqual(0)
        expect(body.compareDocumentPosition(detached)).toEqual(33)
        expect(body.compareDocumentPosition(p1)).toEqual(20)
        expect(p1.compareDocumentPosition(body)).toEqual(10)
        expect(p1.compareDocumentPosition(p2)).toEqual(4)
        expect(p2.compareDocumentPosition(p1)).toEqual(2)

        // Hierarchy errors
        var errSelf = false
        try { p1.appendChild(body) } catch (_: IllegalArgumentException) { errSelf = true }
        expect(errSelf).toBe(true)
        var errRef = false
        try { body.insertBefore(detached, detached) } catch (_: IllegalArgumentException) { errRef = true }
        expect(errRef).toBe(true)
        var errRem = false
        try { body.removeChild(detached) } catch (_: IllegalArgumentException) { errRem = true }
        expect(errRem).toBe(true)

        expect(mutations.isNotEmpty()).toBe(true)
        expect(connectedTags.contains("script")).toBe(true)
        expect(disconnectedTags.contains("em")).toBe(true)
        expect(domChangedCount > 0).toBe(true)
    }

    it("testElementAttributesClassesInlineStyleFormsTablesAndSerialization") {
        val doc = WebDomDocument("https://forms.test/")
        val html = doc.createElement("html")
        val body = doc.createElement("body")
        html.appendChild(body)
        doc.appendChild(html)

        // Cookie store fallback & max-age expiry
        doc.cookieString = "session=xyz; Path=/"
        doc.cookieString = "temp=1; Path=/"
        expect(doc.cookieString).toEqual("session=xyz; temp=1")
        doc.cookieString = "temp=1; Max-Age=0"
        expect(doc.cookieString).toEqual("session=xyz")

        // Element attributes, classes, inline style
        val box = doc.createElement("div")
        box.id = "main-box"
        box.addClass("alpha", "beta", "gamma")
        expect(box.className).toEqual("alpha beta gamma")
        box.removeClass("beta")
        expect(box.replaceClass("gamma", "delta")).toBe(true)
        expect(box.toggleClass("active")).toBe(true)
        expect(box.toggleClass("active", force = false)).toBe(false)
        expect(box.classOrder).toEqual(listOf("alpha", "delta"))

        expect(box.toggleAttribute("hidden")).toBe(true)
        expect(box.hasAttribute("hidden")).toBe(true)
        expect(box.toggleAttribute("hidden", force = false)).toBe(false)
        expect(box.getAttributeNames().contains("class")).toBe(true)

        box.setInlineStyleProperty("backgroundColor", "#112233", "important")
        box.setInlineStyleProperty("--custom-gap", "16px")
        expect(box.getInlineStyleProperty("background-color")).toEqual("#112233")
        expect(box.getInlineStylePriority("background-color")).toEqual("important")
        expect(box.cssText().contains("background-color: #112233 !important")).toBe(true)
        expect(box.removeInlineStyleProperty("background-color")).toEqual("#112233")
        box.setCssText("color: #ff0000; padding: 8px !important")
        expect(box.getInlineStyleProperty("color")).toEqual("#ff0000")
        expect(box.getInlineStylePriority("padding")).toEqual("important")

        // outerHTML replacement
        val outerHost = doc.createElement("section")
        outerHost.id = "outer-host"
        val victim = doc.createElement("span")
        outerHost.appendChild(victim)
        body.append(box, outerHost)
        victim.outerHTML = "<p class='replaced'>Replaced</p>"
        expect(outerHost.firstElementChild?.lowerTagName).toEqual("p")
        expect(outerHost.firstElementChild?.closest("#outer-host") === outerHost).toBe(true)

        // Form controls & W3C constraint validation
        val form = doc.createElement("form")
        form.id = "reg-form"
        val fieldset = doc.createElement("fieldset")
        fieldset.setAttribute("disabled", "")
        val legend = doc.createElement("legend")
        val insideLegend = doc.createElement("input")
        insideLegend.setAttribute("type", "text")
        legend.appendChild(insideLegend)
        val outsideLegend = doc.createElement("input")
        outsideLegend.setAttribute("type", "text")
        fieldset.append(legend, outsideLegend)
        expect(insideLegend.isEffectivelyDisabled()).toBe(false)
        expect(outsideLegend.isEffectivelyDisabled()).toBe(true)
        expect(insideLegend.isFocusable()).toBe(true)
        expect(outsideLegend.isFocusable()).toBe(false)

        val email = doc.createElement("input")
        email.setAttribute("type", "email")
        email.setAttribute("required", "")
        email.setAttribute("minlength", "5")
        email.setAttribute("maxlength", "20")
        form.append(fieldset, email)
        expect(email.findOwningForm() === form).toBe(true)
        expect(email.isValidityValid()).toBe(false)
        expect(email.computeValidationMessage().isNotEmpty()).toBe(true) // valueMissing

        email.value = "bad"
        expect(email.computeValidityFlags()["typeMismatch"]).toBe(true)
        expect(email.computeValidityFlags()["tooShort"]).toBe(true)

        email.value = "user@example.com"
        expect(email.isValidityValid()).toBe(true)
        email.setCustomValidity("Taken")
        expect(email.isValidityValid()).toBe(false)
        expect(email.computeValidationMessage()).toEqual("Taken")
        email.resetFormControl()
        expect(email.isValidityValid()).toBe(false) // required & empty again

        val num = doc.createElement("input")
        num.inputType = "number"
        num.setAttribute("min", "10")
        num.setAttribute("max", "100")
        num.setAttribute("step", "5")
        num.value = "abc"
        expect(num.computeValidityFlags()["badInput"]).toBe(true)
        num.value = "5"
        expect(num.computeValidityFlags()["rangeUnderflow"]).toBe(true)
        num.value = "105"
        expect(num.computeValidityFlags()["rangeOverflow"]).toBe(true)
        num.value = "12"
        expect(num.computeValidityFlags()["stepMismatch"]).toBe(true)
        num.value = "15"
        expect(num.isValidityValid()).toBe(true)

        val radio1 = doc.createElement("input").apply {
            setAttribute("type", "radio"); setAttribute("name", "grp"); setAttribute("required", "")
        }
        val radio2 = doc.createElement("input").apply {
            setAttribute("type", "radio"); setAttribute("name", "grp")
        }
        form.append(radio1, radio2)
        expect(radio1.computeValidityFlags()["valueMissing"]).toBe(true)
        radio2.checked = true
        expect(radio1.computeValidityFlags()["valueMissing"]).toBe(false)
        radio1.checked = true
        expect(radio2.checked).toBe(false)

        val select = doc.createElement("select")
        val opt1 = doc.createElement("option").apply { setAttribute("value", "a"); textContent = "A" }
        val opt2 = doc.createElement("option").apply { setAttribute("value", "b"); textContent = "B" }
        select.append(opt1, opt2)
        expect(select.value).toEqual("a")
        select.value = "b"
        expect(opt2.checked).toBe(true)
        expect(opt1.checked).toBe(false)

        // Table rows ordering: thead -> tbody/tr -> tfoot
        val table = doc.createElement("table")
        val tfoot = doc.createElement("tfoot").apply { appendChild(doc.createElement("tr").apply { id = "r-foot" }) }
        val tbody = doc.createElement("tbody").apply { appendChild(doc.createElement("tr").apply { id = "r-body" }) }
        val thead = doc.createElement("thead").apply { appendChild(doc.createElement("tr").apply { id = "r-head" }) }
        table.append(tfoot, tbody, thead)
        expect(table.tableRows().map { it.id }).toEqual(listOf("r-head", "r-body", "r-foot"))

        // Query & Document queries
        body.append(form, select, table)
        expect(doc.getElementsByTagName("*").isNotEmpty()).toBe(true)
        expect(doc.getElementsByClassName("alpha delta").single() === box).toBe(true)
        expect(doc.getElementsByName("grp").size).toEqual(2)
        doc.elementFromPointProvider = { x, _ -> if (x < 50.0) box else null }
        doc.elementsFromPointProvider = { _, _ -> listOf(box, body) }
        expect(doc.elementFromPoint(10.0, 10.0) === box).toBe(true)
        expect(doc.elementsFromPoint(10.0, 10.0).size).toEqual(2)
    }

    it("testShadowDomSlotsNestedFlatteningNamespacesAndXmlCdataParsing") {
        val doc = WebDomDocument("https://shadow.test/")
        val html = doc.createElement("html")
        val body = doc.createElement("body")
        html.appendChild(body)
        doc.appendChild(html)

        val host = doc.createElement("my-card")
        host.id = "card-host"
        val headerLight = doc.createElement("h2").apply { setAttribute("slot", "header"); textContent = "Title" }
        val defaultLight = doc.createElement("p").apply { textContent = "Body" }
        host.append(headerLight, defaultLight)
        body.appendChild(host)

        val sr = host.attachShadow("open", delegatesFocus = true)
        expect(sr.mode).toEqual("open")
        expect(sr.delegatesFocus).toBe(true)
        sr.innerHTML = "<slot name='header'>Fallback Header</slot><slot name='empty'>Fallback Empty</slot><slot></slot>"

        // Duplicate attachShadow or invalid mode must throw
        var dupThrew = false
        try { host.attachShadow("closed") } catch (_: IllegalStateException) { dupThrew = true }
        expect(dupThrew).toBe(true)

        val badHost = doc.createElement("div")
        var modeThrew = false
        try { badHost.attachShadow("invalid") } catch (_: IllegalArgumentException) { modeThrew = true }
        expect(modeThrew).toBe(true)

        val assignments = sr.getSlotAssignments()
        expect(assignments["header"]?.single() === headerLight).toBe(true)
        expect(assignments[""]?.single() === defaultLight).toBe(true)

        val headerSlot = sr.querySelector("slot[name='header']")!!
        val emptySlot = sr.querySelector("slot[name='empty']")!!
        val defaultSlot = sr.children.last()
        expect(sr.assignedNodesForSlot(headerSlot).single() === headerLight).toBe(true)
        expect(sr.assignedNodesForSlot(emptySlot, flatten = false).isEmpty()).toBe(true)
        expect(sr.assignedNodesForSlot(emptySlot, flatten = true).single().textContent).toEqual("Fallback Empty")
        expect(sr.assignedNodesForSlot(defaultSlot).single() === defaultLight).toBe(true)

        // getRootNode(composed = false) vs getRootNode(composed = true)
        expect(headerSlot.getRootNode(composed = false) === sr).toBe(true)
        expect(headerSlot.getRootNode(composed = true) === doc).toBe(true)

        // ShadowRoot cannot be cloned directly
        var srCloneThrew = false
        try { sr.cloneNode(false) } catch (_: UnsupportedOperationException) { srCloneThrew = true }
        expect(srCloneThrew).toBe(true)

        // SVG namespace + fragment parsing + XML mode with DOCTYPE and CDATA
        val svgEl = doc.createElementNS(WebDomElement.SVG_NAMESPACE, "svg:svg")
        svgEl.setAttribute("viewBox", "0 0 24 24")
        expect(svgEl.getAttributeNames()).toContain("viewBox")
        val svgFrags = WebDomHtmlParser.parseFragment("<circle cx='12' cy='12' r='10'/><linearGradient id='g'/>", svgEl, doc)
        expect(svgFrags.size).toEqual(2)
        expect((svgFrags[0] as WebDomElement).namespaceURI).toEqual(WebDomElement.SVG_NAMESPACE)
        expect((svgFrags[1] as WebDomElement).nodeName).toEqual("linearGradient")

        val xmlRaw = """
            <!DOCTYPE svg>
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 10 10">
              <title><![CDATA[Vector <Title>]]></title>
            </svg>
            <!-- trailing -->
        """.trimIndent()
        val xmlDoc = WebDomHtmlParser.toWebDomDocument(
            DomHandler.parseDocument(xmlRaw, WebDomHtmlParser.XML_OPTIONS),
            url = "https://xml.test/icon.svg",
            xmlMode = true
        )
        expect(xmlDoc.doctype?.name).toEqual("svg")
        expect(xmlDoc.documentElement?.namespaceURI).toEqual(WebDomElement.SVG_NAMESPACE)
        expect(xmlDoc.documentElement?.querySelector("title")?.textContent).toEqual("Vector <Title>")
    }
}
