package com.nexustools.genericui.ext.webview

import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.FontWeight
import com.nexustools.genericui.enums.bootstrap.JustifyContent
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.bootstrap.TextAlignment
import com.nexustools.genericui.enums.css.CssBorderCollapse
import com.nexustools.genericui.enums.css.CssBorderStyle
import com.nexustools.genericui.enums.css.CssBoxSizing
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssFontStyle
import com.nexustools.genericui.enums.css.CssGenericFontFamily
import com.nexustools.genericui.enums.css.CssListStyleType
import com.nexustools.genericui.enums.css.CssTextDecoration
import com.nexustools.genericui.enums.css.CssUnit
import com.nexustools.genericui.enums.css.CssWhiteSpace
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CompiledSelectorSegment
import com.nexustools.genericui.style.css.CompiledStyleRule
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssFontFamily
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.genericui.style.css.PrecompiledStyleSheet

/**
 * Precompiled W3C HTML5 User-Agent stylesheet ([PrecompiledStyleSheet]) for `:extensions:ui:webview`.
 *
 * Synchronized with `src/commonMain/resources/styles/web.scss` via the `syncPrecompileWebViewUaScss`
 * Gradle task and constructed purely from typed [CompiledStyleRule] / [ComponentStyle] entries
 * with zero runtime CSS string parsing.
 */
object WebPrecompiledUaStyleSheet : PrecompiledStyleSheet {

    override val name: String = "web-ua"

    override val cssResourcePath: String = "styles/web.scss"

    // BEGIN_PRECOMPILED_WEB_UA_SCSS
    const val WEB_UA_SCSS_SOURCE: String = """
/* W3C HTML5 User-Agent Default Stylesheet for :extensions:ui:webview */

html {
    display: block;
    box-sizing: content-box;
    color: #000000;
    font-family: sans-serif;
    font-size: 16px;
    line-height: normal;
    overflow: visible;
}

body {
    display: block;
    margin: 8px;
    overflow: visible;
}

div, section, article, aside, header, footer, main, nav,
p, form, fieldset, blockquote, figure, figcaption, address,
dl, dd, dt, ul, ol, hgroup, search, details, summary, dialog, center {
    display: block;
    overflow: visible;
}

h1 {
    display: block;
    font-size: 2em;
    font-weight: 700;
    margin-top: 0.67em;
    margin-bottom: 0.67em;
    overflow: visible;
}

h2 {
    display: block;
    font-size: 1.5em;
    font-weight: 700;
    margin-top: 0.83em;
    margin-bottom: 0.83em;
    overflow: visible;
}

h3 {
    display: block;
    font-size: 1.17em;
    font-weight: 700;
    margin-top: 1em;
    margin-bottom: 1em;
    overflow: visible;
}

h4 {
    display: block;
    font-size: 1em;
    font-weight: 700;
    margin-top: 1.33em;
    margin-bottom: 1.33em;
    overflow: visible;
}

h5 {
    display: block;
    font-size: 0.83em;
    font-weight: 700;
    margin-top: 1.67em;
    margin-bottom: 1.67em;
    overflow: visible;
}

h6 {
    display: block;
    font-size: 0.67em;
    font-weight: 700;
    margin-top: 2.33em;
    margin-bottom: 2.33em;
    overflow: visible;
}

p {
    margin-top: 1em;
    margin-bottom: 1em;
}

ul, ol {
    margin-top: 1em;
    margin-bottom: 1em;
    padding-left: 40px;
}

ul {
    list-style-type: disc;
}

ol {
    list-style-type: decimal;
}

li {
    display: list-item;
    overflow: visible;
}

pre {
    display: block;
    font-family: monospace;
    white-space: pre;
    margin-top: 1em;
    margin-bottom: 1em;
    overflow: visible;
}

code, kbd, samp, tt {
    font-family: monospace;
}

a {
    color: #0000ee;
    text-decoration: underline;
    cursor: pointer;
}

hr {
    display: block;
    border-style: inset;
    border-width: 1px;
    margin-top: 0.5em;
    margin-bottom: 0.5em;
    margin-left: auto;
    margin-right: auto;
    overflow: hidden;
}

span, a, em, strong, b, i, u, s, small, sub, sup, label, abbr, cite, q, mark, time, ruby, rt {
    display: inline;
    overflow: visible;
}

mark {
    background-color: yellow;
    color: black;
}

rt {
    font-size: 50%;
}

strong, b {
    font-weight: 700;
}

em, i {
    font-style: italic;
}

u {
    text-decoration: underline;
}

s {
    text-decoration: line-through;
}

small {
    font-size: 0.833em;
}

table {
    display: table;
    border-collapse: separate;
    border-spacing: 2px;
    box-sizing: border-box;
    overflow: visible;
}

thead {
    display: table-header-group;
}

tbody {
    display: table-row-group;
}

tfoot {
    display: table-footer-group;
}

tr {
    display: table-row;
}

td, th {
    display: table-cell;
    padding: 1px;
}

th {
    font-weight: 700;
    text-align: center;
}

img, svg, canvas, video, audio, iframe, embed, object {
    display: inline-block;
    overflow: clip;
}

iframe {
    border-style: inset;
    border-width: 2px;
    overflow: auto;
}

button {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    text-align: center;
    box-sizing: border-box;
}

input, select, textarea {
    display: inline-block;
    box-sizing: border-box;
}

textarea {
    overflow: auto;
}

head, meta, link, title, style, script, template, source, track, option, datalist, param, rp {
    display: none;
}

dialog:not([open]) {
    display: none;
}

details:not([open]) > :not(summary) {
    display: none;
}

[hidden] {
    display: none;
}
"""
    // END_PRECOMPILED_WEB_UA_SCSS

    override val rawCss: String
        get() = WEB_UA_SCSS_SOURCE

    private fun tagRule(
        tag: String,
        sourceOrder: Int,
        configure: ComponentStyle.() -> Unit
    ): CompiledStyleRule = CompiledStyleRule(
        selector = tag,
        segments = listOf(CompiledSelectorSegment(tagName = tag)),
        style = ComponentStyle().apply(configure),
        specificity = 1,
        sourceOrder = sourceOrder
    )

    private fun tagRules(
        tags: List<String>,
        startOrder: Int,
        configure: ComponentStyle.() -> Unit
    ): List<CompiledStyleRule> = tags.mapIndexed { offset, tag ->
        tagRule(tag, startOrder + offset, configure)
    }

    override val compiledRules: List<CompiledStyleRule> by lazy {
        val rules = ArrayList<CompiledStyleRule>(96)
        var order = 0

        rules.add(tagRule("html", order++) {
            display = CssDisplay.BLOCK
            boxSizing = CssBoxSizing.CONTENT_BOX
            color = RgbaColor(0, 0, 0, 255)
            backgroundColor = RgbaColor(255, 255, 255, 255)
            fontFamily = CssFontFamily(genericFamily = CssGenericFontFamily.SANS_SERIF)
            fontSize = CssLength(16f, CssUnit.PX)
            lineHeight = CssLength.NORMAL
            overflow = OverflowBehavior.VISIBLE
        })

        rules.add(tagRule("body", order++) {
            display = CssDisplay.BLOCK
            margin = CssEdgeLengths.px(8)
            overflow = OverflowBehavior.VISIBLE
        })

        val blockContainerTags = listOf(
            "div", "section", "article", "aside", "header", "footer", "main", "nav",
            "p", "form", "fieldset", "blockquote", "figure", "figcaption", "address",
            "dl", "dd", "dt", "ul", "ol", "hgroup", "search", "details", "summary", "dialog", "center"
        )
        for (rule in tagRules(blockContainerTags, order) {
            display = CssDisplay.BLOCK
            overflow = OverflowBehavior.VISIBLE
        }) {
            rules.add(rule)
            order++
        }

        val headingSpecs = listOf(
            Triple("h1", 2.0f, 0.67f),
            Triple("h2", 1.5f, 0.83f),
            Triple("h3", 1.17f, 1.0f),
            Triple("h4", 1.0f, 1.33f),
            Triple("h5", 0.83f, 1.67f),
            Triple("h6", 0.67f, 2.33f)
        )
        for ((tag, emSize, emMargin) in headingSpecs) {
            rules.add(tagRule(tag, order++) {
                display = CssDisplay.BLOCK
                fontSize = CssLength(emSize, CssUnit.EM)
                fontWeight = FontWeight.BOLD
                marginTop = CssLength(emMargin, CssUnit.EM)
                marginBottom = CssLength(emMargin, CssUnit.EM)
                overflow = OverflowBehavior.VISIBLE
            })
        }

        rules.add(tagRule("p", order++) {
            marginTop = CssLength(1f, CssUnit.EM)
            marginBottom = CssLength(1f, CssUnit.EM)
        })

        for (tag in listOf("ul", "ol")) {
            rules.add(tagRule(tag, order++) {
                marginTop = CssLength(1f, CssUnit.EM)
                marginBottom = CssLength(1f, CssUnit.EM)
                paddingLeft = CssLength(40f, CssUnit.PX)
                listStyleType = if (tag == "ul") CssListStyleType.DISC else CssListStyleType.DECIMAL
            })
        }

        rules.add(tagRule("li", order++) {
            overflow = OverflowBehavior.VISIBLE
        })

        rules.add(tagRule("pre", order++) {
            display = CssDisplay.BLOCK
            fontFamily = CssFontFamily(genericFamily = CssGenericFontFamily.MONOSPACE)
            whiteSpace = CssWhiteSpace.PRE
            marginTop = CssLength(1f, CssUnit.EM)
            marginBottom = CssLength(1f, CssUnit.EM)
            overflow = OverflowBehavior.VISIBLE
        })

        for (tag in listOf("code", "kbd", "samp", "tt")) {
            rules.add(tagRule(tag, order++) {
                fontFamily = CssFontFamily(genericFamily = CssGenericFontFamily.MONOSPACE)
            })
        }

        rules.add(tagRule("a", order++) {
            color = RgbaColor(0, 0, 238, 255)
            textDecoration = CssTextDecoration.UNDERLINE
            cursor = CssCursor.POINTER
        })

        rules.add(tagRule("hr", order++) {
            display = CssDisplay.BLOCK
            borderStyle = CssBorderStyle.INSET
            borderWidth = CssEdgeLengths.px(1)
            marginTop = CssLength(0.5f, CssUnit.EM)
            marginBottom = CssLength(0.5f, CssUnit.EM)
            marginLeft = CssLength.AUTO
            marginRight = CssLength.AUTO
            overflow = OverflowBehavior.HIDDEN
        })

        val inlineTags = listOf(
            "span", "a", "em", "strong", "b", "i", "u", "s", "small",
            "sub", "sup", "label", "abbr", "cite", "q", "mark", "time", "ruby", "rt"
        )
        for (rule in tagRules(inlineTags, order) {
            display = CssDisplay.INLINE
            overflow = OverflowBehavior.VISIBLE
        }) {
            rules.add(rule)
            order++
        }

        rules.add(tagRule("mark", order++) {
            backgroundColor = RgbaColor(255, 255, 0, 255)
            color = RgbaColor(0, 0, 0, 255)
        })

        rules.add(tagRule("rt", order++) {
            fontSize = CssLength(50f, CssUnit.PERCENT)
        })

        for (tag in listOf("strong", "b")) {
            rules.add(tagRule(tag, order++) {
                fontWeight = FontWeight.BOLD
            })
        }

        for (tag in listOf("em", "i")) {
            rules.add(tagRule(tag, order++) {
                fontStyle = CssFontStyle.ITALIC
            })
        }

        rules.add(tagRule("u", order++) {
            textDecoration = CssTextDecoration.UNDERLINE
        })

        rules.add(tagRule("s", order++) {
            textDecoration = CssTextDecoration.LINE_THROUGH
        })

        rules.add(tagRule("small", order++) {
            fontSize = CssLength(0.833f, CssUnit.EM)
        })

        rules.add(tagRule("table", order++) {
            display = CssDisplay.TABLE
            borderCollapse = CssBorderCollapse.SEPARATE
            borderSpacing = CssLength(2f, CssUnit.PX)
            boxSizing = CssBoxSizing.BORDER_BOX
            overflow = OverflowBehavior.VISIBLE
        })

        rules.add(tagRule("tr", order++) {
            display = CssDisplay.TABLE_ROW
        })

        for (tag in listOf("td", "th")) {
            rules.add(tagRule(tag, order++) {
                display = CssDisplay.TABLE_CELL
                padding = CssEdgeLengths.px(1)
            })
        }

        rules.add(tagRule("th", order++) {
            fontWeight = FontWeight.BOLD
            textAlign = TextAlignment.CENTER
        })

        val replacedTags = listOf("img", "svg", "canvas", "video", "audio", "iframe", "embed", "object")
        for (rule in tagRules(replacedTags, order) {
            display = CssDisplay.INLINE_BLOCK
            overflow = OverflowBehavior.CLIP
        }) {
            rules.add(rule)
            order++
        }

        rules.add(tagRule("iframe", order++) {
            borderStyle = CssBorderStyle.INSET
            borderWidth = CssEdgeLengths.px(2)
            overflow = OverflowBehavior.AUTO
        })

        rules.add(tagRule("button", order++) {
            display = CssDisplay.INLINE_FLEX
            alignItems = AlignItems.CENTER
            justifyContent = JustifyContent.CENTER
            textAlign = TextAlignment.CENTER
            boxSizing = CssBoxSizing.BORDER_BOX
        })

        for (tag in listOf("input", "select", "textarea")) {
            rules.add(tagRule(tag, order++) {
                display = CssDisplay.INLINE_BLOCK
                boxSizing = CssBoxSizing.BORDER_BOX
            })
        }

        rules.add(tagRule("textarea", order++) {
            overflow = OverflowBehavior.AUTO
        })

        val hiddenTags = listOf(
            "head", "meta", "link", "title", "style", "script",
            "template", "source", "track", "option", "datalist", "param", "rp"
        )
        for (rule in tagRules(hiddenTags, order) {
            display = CssDisplay.NONE
        }) {
            rules.add(rule)
            order++
        }

        rules
    }

    override val styleSheet: CssStyleSheet by lazy {
        CssStyleSheet.precompiledFromCompiledRules(
            compiledRules = compiledRules,
            rawCss = rawCss
        )
    }
}
