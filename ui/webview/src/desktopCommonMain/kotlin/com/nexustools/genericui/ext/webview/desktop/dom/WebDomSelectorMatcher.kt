package com.nexustools.genericui.ext.webview.desktop.dom

import com.nexustools.genericui.ext.webview.desktop.css.WebCompiledCompound
import com.nexustools.genericui.ext.webview.desktop.css.WebCompiledNthMatcher
import com.nexustools.genericui.ext.webview.desktop.css.WebCompiledSelector
import com.nexustools.genericui.ext.webview.desktop.css.WebCssStylesheetCompiler
import com.nexustools.genericui.ext.webview.desktop.njs.WebFormInputValidator
import com.nexustools.genericui.style.css.CssAttributeMatcher
import com.nexustools.genericui.style.css.CssAttributeOperator

/**
 * Full W3C Selectors Level 4 matcher and specificity calculator operating over [WebDomNode] /
 * [WebDomElement] trees, supporting both pre-compiled [WebCompiledSelector] chains and raw
 * CSS selector strings, all combinators (` `, `>`, `+`, `~`), attribute operators
 * (`=`, `~=`, `|=`, `^=`, `$=`, `*=`, `i`, `s`), structural pseudo-classes (`:nth-child`,
 * `:nth-last-child`, `:first-child`, `:last-child`, `:only-child`, `*-of-type`, `:empty`, `:root`),
 * functional pseudo-classes (`:is`, `:where`, `:not`, `:has`), and UI pseudo-classes.
 */
object WebDomSelectorMatcher {

    private val ATTR_OP_REGEX = Regex("^([a-zA-Z0-9_:\\-]+)\\s*([~|^$*]?=)\\s*(.+)$")
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val NON_REQUIRED_INPUT_TYPES = setOf("hidden", "range", "color", "submit", "reset", "button", "image")
    private val READONLY_APPLICABLE_INPUT_TYPES = setOf(
        "text", "search", "url", "tel", "email", "password",
        "date", "month", "week", "time", "datetime-local", "number"
    )
    private val RANGE_INPUT_TYPES = setOf("number", "range", "date", "month", "week", "time", "datetime-local")

    data class Specificity(val ids: Int, val attrsAndClasses: Int, val types: Int) : Comparable<Specificity> {
        operator fun plus(other: Specificity): Specificity =
            Specificity(ids + other.ids, attrsAndClasses + other.attrsAndClasses, types + other.types)

        override fun compareTo(other: Specificity): Int {
            if (ids != other.ids) return ids.compareTo(other.ids)
            if (attrsAndClasses != other.attrsAndClasses) return attrsAndClasses.compareTo(other.attrsAndClasses)
            return types.compareTo(other.types)
        }
    }

    internal data class ComplexSelectorChain(
        val compounds: List<String>,
        val combinators: List<Char>
    )

    internal class CompiledSelector internal constructor(
        internal val chains: List<Pair<ComplexSelectorChain, Specificity>>,
        internal val idKeys: Set<String>,
        internal val classKeys: Set<String>,
        internal val tagKeys: Set<String>,
        internal val needsUniversalBucket: Boolean
    )

    private const val MAX_SPECIFICITY_DEPTH: Int = 16

    fun querySelector(root: WebDomNode, selectors: String): WebDomElement? {
        val chains = splitTopLevelList(selectors, ',').mapNotNull { parseChain(it) }
        if (chains.isEmpty()) return null
        var match: WebDomElement? = null
        fun walk(node: WebDomNode) {
            if (match != null) return
            for (c in node.childNodes) {
                if (c is WebDomElement) {
                    if (chains.any { matchesChain(c, it, root) }) {
                        match = c
                        return
                    }
                    walk(c)
                }
                if (match != null) return
            }
        }
        walk(root)
        return match
    }

    fun querySelectorAll(root: WebDomNode, selectors: String): List<WebDomElement> {
        val chains = splitTopLevelList(selectors, ',').mapNotNull { parseChain(it) }
        if (chains.isEmpty()) return emptyList()
        val out = ArrayList<WebDomElement>()
        fun walk(node: WebDomNode) {
            for (c in node.childNodes) {
                if (c is WebDomElement) {
                    if (chains.any { matchesChain(c, it, root) }) {
                        out.add(c)
                    }
                    walk(c)
                }
            }
        }
        walk(root)
        return out
    }

    fun matches(element: WebDomElement, selectors: String, scopeRoot: WebDomNode? = null): Boolean {
        val chains = splitTopLevelList(selectors, ',').mapNotNull { parseChain(it) }
        if (chains.isEmpty()) return false
        return chains.any { matchesChain(element, it, scopeRoot) }
    }

    internal fun compileSelectorList(selectorList: String): CompiledSelector {
        val idKeys = LinkedHashSet<String>()
        val classKeys = LinkedHashSet<String>()
        val tagKeys = LinkedHashSet<String>()
        var needsUniversal = false

        val parsed = splitTopLevelList(selectorList, ',').mapNotNull { part ->
            val chain = parseChain(part) ?: return@mapNotNull null
            classifyRightmostBucketKey(
                compound = chain.compounds.last(),
                idKeys = idKeys,
                classKeys = classKeys,
                tagKeys = tagKeys,
                onUniversal = { needsUniversal = true }
            )
            chain to computeChainSpecificity(chain, depth = 0)
        }
        return CompiledSelector(
            chains = parsed,
            idKeys = idKeys,
            classKeys = classKeys,
            tagKeys = tagKeys,
            needsUniversalBucket = needsUniversal
        )
    }

    private fun classifyRightmostBucketKey(
        compound: String,
        idKeys: MutableSet<String>,
        classKeys: MutableSet<String>,
        tagKeys: MutableSet<String>,
        onUniversal: () -> Unit
    ) {
        var firstId: String? = null
        var firstClass: String? = null
        var leadingTag: String? = null
        var hasHost = false
        var i = 0
        while (i < compound.length) {
            val c = compound[i]
            when {
                c == '*' -> i++
                c == '#' -> {
                    val end = skipIdentifier(compound, i + 1)
                    if (end > i + 1 && firstId == null) {
                        firstId = unescapeCssIdent(compound.substring(i + 1, end))
                    }
                    i = end.coerceAtLeast(i + 1)
                }
                c == '.' -> {
                    val end = skipIdentifier(compound, i + 1)
                    if (end > i + 1 && firstClass == null) {
                        firstClass = unescapeCssIdent(compound.substring(i + 1, end))
                    }
                    i = end.coerceAtLeast(i + 1)
                }
                c == '[' -> {
                    i = skipBalanced(compound, i, '[', ']').coerceAtLeast(i + 1)
                }
                c == ':' -> {
                    val isDouble = i + 1 < compound.length && compound[i + 1] == ':'
                    val start = if (isDouble) i + 2 else i + 1
                    val nameEnd = skipIdentifier(compound, start)
                    val pName = compound.substring(start, nameEnd).lowercase()
                    if (pName == "host") hasHost = true
                    var next = nameEnd
                    if (next < compound.length && compound[next] == '(') {
                        next = skipBalanced(compound, next, '(', ')')
                    }
                    i = next.coerceAtLeast(i + 1)
                }
                else -> {
                    val end = skipIdentifier(compound, i)
                    if (end > i) {
                        if (leadingTag == null) {
                            leadingTag = unescapeCssIdent(compound.substring(i, end)).lowercase()
                        }
                        i = end
                    } else {
                        i++
                    }
                }
            }
        }
        when {
            hasHost -> onUniversal()
            firstId != null -> idKeys.add(firstId)
            firstClass != null -> classKeys.add(firstClass)
            leadingTag != null -> tagKeys.add(leadingTag)
            else -> onUniversal()
        }
    }

    internal fun maxMatchingSpecificity(element: WebDomElement, compiled: CompiledSelector): Specificity? {
        var best: Specificity? = null
        for ((chain, spec) in compiled.chains) {
            if (matchesChain(element, chain, null)) {
                if (best == null || spec > best) {
                    best = spec
                }
            }
        }
        return best
    }

    fun maxMatchingSpecificity(element: WebDomElement, selectorList: String): Specificity? =
        maxMatchingSpecificity(element, compileSelectorList(selectorList))

    /**
     * Evaluates a pre-compiled [WebCompiledSelector] chain against [element] with zero selector
     * string parsing, supporting combinators, attribute matchers, Selectors L4 pseudo-classes,
     * and Shadow DOM `:host` scope checks.
     */
    fun matchesCompiled(
        element: WebDomElement,
        selector: WebCompiledSelector,
        scopeRoot: WebDomNode? = null
    ): Boolean {
        if (selector.compounds.isEmpty()) return false
        return matchCompiledAt(element, selector, selector.compounds.lastIndex, scopeRoot)
    }

    fun matchesCompiledList(
        element: WebDomElement,
        selectors: List<WebCompiledSelector>,
        scopeRoot: WebDomNode? = null
    ): Boolean {
        for (sel in selectors) {
            if (matchesCompiled(element, sel, scopeRoot)) return true
        }
        return false
    }

    private fun matchCompiledAt(
        element: WebDomElement,
        selector: WebCompiledSelector,
        index: Int,
        scopeRoot: WebDomNode?
    ): Boolean {
        if (!matchesCompiledCompound(element, selector.compounds[index], scopeRoot)) return false
        if (index == 0) return true
        val comb = selector.combinators[index - 1]
        return when (comb) {
            '>' -> {
                val p = element.parentElement ?: return false
                matchCompiledAt(p, selector, index - 1, scopeRoot)
            }
            ' ' -> {
                var p = element.parentElement
                while (p != null) {
                    if (matchCompiledAt(p, selector, index - 1, scopeRoot)) return true
                    p = p.parentElement
                }
                false
            }
            '+' -> {
                val prev = element.previousElementSibling ?: return false
                matchCompiledAt(prev, selector, index - 1, scopeRoot)
            }
            '~' -> {
                var prev = element.previousElementSibling
                while (prev != null) {
                    if (matchCompiledAt(prev, selector, index - 1, scopeRoot)) return true
                    prev = prev.previousElementSibling
                }
                false
            }
            else -> false
        }
    }

    private fun matchesCompiledCompound(
        element: WebDomElement,
        compound: WebCompiledCompound,
        scopeRoot: WebDomNode?
    ): Boolean {
        val tag = compound.tagName
        if (tag != null && !element.lowerTagName.equals(tag, ignoreCase = true)) {
            return false
        }
        for (reqId in compound.ids) {
            if (element.id != reqId) return false
        }
        if (compound.classes.isNotEmpty()) {
            if (element.classOrder.isEmpty()) return false
            for (cls in compound.classes) {
                if (!element.classOrder.contains(cls)) return false
            }
        }
        for (attr in compound.attributes) {
            if (!matchesCompiledAttribute(element, attr)) return false
        }
        if (compound.pseudoMask != 0L && !matchesCompiledPseudoMask(element, compound.pseudoMask, scopeRoot)) {
            return false
        }
        if (compound.hostSelectors.isNotEmpty() && !matchesCompiledList(element, compound.hostSelectors, scopeRoot)) {
            return false
        }
        if (compound.slottedSelectors.isNotEmpty() && !matchesCompiledList(element, compound.slottedSelectors, scopeRoot)) {
            return false
        }
        for (nth in compound.nthMatchers) {
            if (!matchesCompiledNth(element, nth, scopeRoot)) return false
        }
        for (group in compound.isSelectorGroups) {
            if (!matchesCompiledList(element, group, scopeRoot)) return false
        }
        for (group in compound.whereSelectorGroups) {
            if (!matchesCompiledList(element, group, scopeRoot)) return false
        }
        if (compound.notSelectors.isNotEmpty() && matchesCompiledList(element, compound.notSelectors, scopeRoot)) {
            return false
        }
        for (group in compound.hasSelectorGroups) {
            if (!matchesCompiledHas(element, group)) return false
        }
        return true
    }

    private fun matchesCompiledAttribute(element: WebDomElement, matcher: CssAttributeMatcher): Boolean {
        if (matcher.operator == CssAttributeOperator.EXISTS) {
            return element.hasAttribute(matcher.name)
        }
        val actual = element.getAttribute(matcher.name) ?: return false
        val expected = matcher.value ?: return false
        val cmpActual = if (matcher.caseInsensitive) actual.lowercase() else actual
        val cmpExpected = if (matcher.caseInsensitive) expected.lowercase() else expected
        return when (matcher.operator) {
            CssAttributeOperator.EXISTS -> true
            CssAttributeOperator.EQUALS -> cmpActual == cmpExpected
            CssAttributeOperator.INCLUDES -> cmpExpected.isNotEmpty() &&
                !cmpExpected.any { it.isWhitespace() } &&
                cmpActual.split(WHITESPACE_REGEX).contains(cmpExpected)
            CssAttributeOperator.DASH_MATCH -> cmpActual == cmpExpected || cmpActual.startsWith("$cmpExpected-")
            CssAttributeOperator.PREFIX -> cmpExpected.isNotEmpty() && cmpActual.startsWith(cmpExpected)
            CssAttributeOperator.SUFFIX -> cmpExpected.isNotEmpty() && cmpActual.endsWith(cmpExpected)
            CssAttributeOperator.SUBSTRING -> cmpExpected.isNotEmpty() && cmpActual.contains(cmpExpected)
        }
    }

    private fun matchesCompiledPseudoMask(element: WebDomElement, mask: Long, scopeRoot: WebDomNode?): Boolean {
        if ((mask and WebCompiledCompound.PSEUDO_UNKNOWN_NEVER) != 0L) return false
        if ((mask and WebCompiledCompound.PSEUDO_ROOT) != 0L) {
            if (element.parentNode !is WebDomDocument && element !== element.ownerDocument?.documentElement) return false
        }
        if ((mask and WebCompiledCompound.PSEUDO_SCOPE) != 0L) {
            val expected = scopeRoot ?: element.ownerDocument?.documentElement
            if (element !== expected) return false
        }
        if ((mask and WebCompiledCompound.PSEUDO_EMPTY) != 0L) {
            if (element.childNodes.any { it is WebDomElement || (it is WebDomText && it.data.isNotEmpty()) }) return false
        }
        if ((mask and WebCompiledCompound.PSEUDO_HOVER) != 0L && !element.isHoveredState) return false
        if ((mask and (WebCompiledCompound.PSEUDO_FOCUS or WebCompiledCompound.PSEUDO_FOCUS_VISIBLE)) != 0L) {
            if (!element.isFocusedState && element.ownerDocument?.activeElement !== element) return false
        }
        if ((mask and WebCompiledCompound.PSEUDO_FOCUS_WITHIN) != 0L) {
            val active = element.ownerDocument?.activeElement
            if (active == null || !element.contains(active)) return false
        }
        if ((mask and WebCompiledCompound.PSEUDO_ACTIVE) != 0L && !element.isActiveState) return false
        if ((mask and WebCompiledCompound.PSEUDO_CHECKED) != 0L && !element.checked) return false
        if ((mask and WebCompiledCompound.PSEUDO_INDETERMINATE) != 0L && !element.isIndeterminateState) return false
        if ((mask and WebCompiledCompound.PSEUDO_DISABLED) != 0L && !element.isEffectivelyDisabled()) return false
        if ((mask and WebCompiledCompound.PSEUDO_ENABLED) != 0L) {
            val formTag = element.lowerTagName == "input" || element.lowerTagName == "button" ||
                element.lowerTagName == "select" || element.lowerTagName == "textarea" ||
                element.lowerTagName == "option"
            if (!formTag || element.isEffectivelyDisabled()) return false
        }
        if ((mask and WebCompiledCompound.PSEUDO_REQUIRED) != 0L && !isElementRequired(element)) return false
        if ((mask and WebCompiledCompound.PSEUDO_OPTIONAL) != 0L && !isElementOptional(element)) return false
        if ((mask and WebCompiledCompound.PSEUDO_VALID) != 0L && !element.isValidityValid()) return false
        if ((mask and WebCompiledCompound.PSEUDO_INVALID) != 0L && element.isValidityValid()) return false
        if ((mask and WebCompiledCompound.PSEUDO_LINK) != 0L) {
            if ((element.lowerTagName != "a" && element.lowerTagName != "area") || !element.hasAttribute("href")) return false
        }
        if ((mask and WebCompiledCompound.PSEUDO_FIRST_CHILD) != 0L) {
            if (element.previousElementSibling != null || element.parentNode == null) return false
        }
        if ((mask and WebCompiledCompound.PSEUDO_LAST_CHILD) != 0L) {
            if (element.nextElementSibling != null || element.parentNode == null) return false
        }
        if ((mask and WebCompiledCompound.PSEUDO_ONLY_CHILD) != 0L) {
            if (element.parentNode?.children?.size != 1) return false
        }
        if ((mask and WebCompiledCompound.PSEUDO_FIRST_OF_TYPE) != 0L) {
            val parent = element.parentNode ?: return false
            if (parent.children.firstOrNull { it.lowerTagName == element.lowerTagName } !== element) return false
        }
        if ((mask and WebCompiledCompound.PSEUDO_LAST_OF_TYPE) != 0L) {
            val parent = element.parentNode ?: return false
            if (parent.children.lastOrNull { it.lowerTagName == element.lowerTagName } !== element) return false
        }
        if ((mask and WebCompiledCompound.PSEUDO_ONLY_OF_TYPE) != 0L) {
            val parent = element.parentNode ?: return false
            if (parent.children.count { it.lowerTagName == element.lowerTagName } != 1) return false
        }
        if ((mask and WebCompiledCompound.PSEUDO_HOST) != 0L && element.shadowRoot == null) return false
        if ((mask and WebCompiledCompound.PSEUDO_SLOTTED) != 0L) {
            val hostSr = element.parentElement?.shadowRoot ?: return false
            if (scopeRoot is WebDomShadowRoot && hostSr !== scopeRoot) return false
        }
        return true
    }

    private fun matchesCompiledNth(
        element: WebDomElement,
        matcher: WebCompiledNthMatcher,
        scopeRoot: WebDomNode?
    ): Boolean {
        val parent = element.parentNode ?: return false
        var siblings = parent.children
        if (matcher.sameType) {
            siblings = siblings.filter { it.lowerTagName == element.lowerTagName }
        } else if (matcher.filterSelectors.isNotEmpty()) {
            if (!matchesCompiledList(element, matcher.filterSelectors, scopeRoot)) return false
            siblings = siblings.filter { matchesCompiledList(it, matcher.filterSelectors, scopeRoot) }
        }
        val rawIndex = siblings.indexOf(element)
        if (rawIndex < 0) return false
        val oneBased = if (matcher.fromEnd) siblings.size - rawIndex else rawIndex + 1
        return matcher.matchesIndex(oneBased)
    }

    private fun matchesCompiledHas(element: WebDomElement, hasSelectors: List<WebCompiledSelector>): Boolean {
        for (sel in hasSelectors) {
            when (sel.leadingCombinator) {
                '>' -> {
                    if (element.children.any { matchesCompiled(it, sel, element) }) return true
                }
                '+' -> {
                    val next = element.nextElementSibling
                    if (next != null && matchesCompiled(next, sel, element)) return true
                }
                '~' -> {
                    var sib = element.nextElementSibling
                    while (sib != null) {
                        if (matchesCompiled(sib, sel, element)) return true
                        sib = sib.nextElementSibling
                    }
                }
                else -> {
                    if (findMatchingDescendantCompiled(element, sel, element)) return true
                }
            }
        }
        return false
    }

    private fun findMatchingDescendantCompiled(
        root: WebDomElement,
        selector: WebCompiledSelector,
        scopeRoot: WebDomNode
    ): Boolean {
        for (child in root.childNodes) {
            if (child is WebDomElement) {
                if (matchesCompiled(child, selector, scopeRoot)) return true
                if (findMatchingDescendantCompiled(child, selector, scopeRoot)) return true
            }
        }
        return false
    }

    fun computeSpecificity(selector: String, depth: Int = 0): Specificity {
        if (depth >= MAX_SPECIFICITY_DEPTH) return Specificity(0, 0, 0)
        val chains = splitTopLevelList(selector, ',').mapNotNull { parseChain(it) }
        var best = Specificity(0, 0, 0)
        for (chain in chains) {
            val s = computeChainSpecificity(chain, depth)
            if (s > best) best = s
        }
        return best
    }

    private fun computeChainSpecificity(chain: ComplexSelectorChain, depth: Int = 0): Specificity {
        if (depth >= MAX_SPECIFICITY_DEPTH) return Specificity(0, 0, 0)
        var acc = Specificity(0, 0, 0)
        for (compound in chain.compounds) {
            acc += computeCompoundSpecificity(compound, depth)
        }
        return acc
    }

    private fun computeCompoundSpecificity(compound: String, depth: Int = 0): Specificity {
        if (depth >= MAX_SPECIFICITY_DEPTH) return Specificity(0, 0, 0)
        var ids = 0
        var attrs = 0
        var types = 0
        var i = 0
        while (i < compound.length) {
            val c = compound[i]
            when {
                c == '#' -> {
                    ids++
                    i = skipIdentifier(compound, i + 1).coerceAtLeast(i + 1)
                }
                c == '.' -> {
                    attrs++
                    i = skipIdentifier(compound, i + 1).coerceAtLeast(i + 1)
                }
                c == '[' -> {
                    attrs++
                    i = skipBalanced(compound, i, '[', ']').coerceAtLeast(i + 1)
                }
                c == ':' -> {
                    val isPseudoElem = i + 1 < compound.length && compound[i + 1] == ':'
                    val start = if (isPseudoElem) i + 2 else i + 1
                    val nameEnd = skipIdentifier(compound, start)
                    val name = compound.substring(start, nameEnd).lowercase()
                    var next = nameEnd
                    var arg = ""
                    if (next < compound.length && compound[next] == '(') {
                        val endParen = skipBalanced(compound, next, '(', ')')
                        val argEnd = if (endParen > next + 1 && compound[endParen - 1] == ')') endParen - 1 else endParen
                        arg = if (argEnd > next + 1) compound.substring(next + 1, argEnd) else ""
                        next = endParen
                    }
                    if (isPseudoElem) {
                        types++
                    } else when (name) {
                        "where" -> Unit
                        "is", "not", "has" -> {
                            val sub = computeSpecificity(arg, depth + 1)
                            ids += sub.ids
                            attrs += sub.attrsAndClasses
                            types += sub.types
                        }
                        "nth-child", "nth-last-child" -> {
                            attrs++
                            val ofIdx = findTopLevelKeywordOf(arg)
                            if (ofIdx >= 0) {
                                val sub = computeSpecificity(arg.substring(ofIdx + 4), depth + 1)
                                ids += sub.ids
                                attrs += sub.attrsAndClasses
                                types += sub.types
                            }
                        }
                        else -> attrs++
                    }
                    i = next.coerceAtLeast(i + 1)
                }
                c == '*' -> i++
                else -> {
                    val next = skipIdentifier(compound, i)
                    if (next > i) {
                        types++
                        i = next
                    } else {
                        i++
                    }
                }
            }
        }
        return Specificity(ids, attrs, types)
    }

    private fun parseChain(raw: String): ComplexSelectorChain? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val compounds = ArrayList<String>()
        val combinators = ArrayList<Char>()
        val current = StringBuilder()
        var i = 0
        var paren = 0
        var bracket = 0
        var quote: Char? = null

        fun flushCurrent() {
            val s = current.toString().trim()
            if (s.isNotEmpty()) {
                compounds.add(s)
            }
            current.setLength(0)
        }

        while (i < text.length) {
            val c = text[i]
            if (quote != null) {
                current.append(c)
                if (c == '\\' && i + 1 < text.length) {
                    current.append(text[++i])
                } else if (c == quote) {
                    quote = null
                }
                i++
                continue
            }
            if (c == '\\') {
                val escEnd = WebCssStylesheetCompiler.scanCssEscapeEnd(text, i)
                current.append(text, i, escEnd)
                i = escEnd
                continue
            }
            if (c == '\'' || c == '"') {
                quote = c
                current.append(c)
                i++
                continue
            }
            when (c) {
                '(' -> { paren++; current.append(c) }
                ')' -> { if (paren > 0) paren--; current.append(c) }
                '[' -> { bracket++; current.append(c) }
                ']' -> { if (bracket > 0) bracket--; current.append(c) }
                '>', '+', '~' -> if (paren == 0 && bracket == 0) {
                    flushCurrent()
                    if (compounds.size > combinators.size) {
                        combinators.add(c)
                    } else if (combinators.isNotEmpty()) {
                        combinators[combinators.lastIndex] = c
                    }
                } else {
                    current.append(c)
                }
                else -> if (paren == 0 && bracket == 0 && c.isWhitespace()) {
                    if (current.isNotEmpty()) {
                        flushCurrent()
                        if (compounds.size > combinators.size) {
                            combinators.add(' ')
                        }
                    }
                } else {
                    current.append(c)
                }
            }
            i++
        }
        flushCurrent()
        while (combinators.size >= compounds.size && combinators.isNotEmpty()) {
            combinators.removeAt(combinators.lastIndex)
        }
        if (compounds.isEmpty() || combinators.size != compounds.size - 1) return null
        return ComplexSelectorChain(compounds, combinators)
    }

    private fun matchesChain(element: WebDomElement, chain: ComplexSelectorChain, scopeRoot: WebDomNode?): Boolean {
        return matchAt(element, chain, chain.compounds.lastIndex, scopeRoot)
    }

    private fun matchAt(
        element: WebDomElement,
        chain: ComplexSelectorChain,
        index: Int,
        scopeRoot: WebDomNode?
    ): Boolean {
        if (!matchesCompound(element, chain.compounds[index], scopeRoot)) return false
        if (index == 0) return true
        val comb = chain.combinators[index - 1]
        return when (comb) {
            '>' -> {
                val p = element.parentElement ?: return false
                matchAt(p, chain, index - 1, scopeRoot)
            }
            ' ' -> {
                var p = element.parentElement
                while (p != null) {
                    if (matchAt(p, chain, index - 1, scopeRoot)) return true
                    p = p.parentElement
                }
                false
            }
            '+' -> {
                val prev = element.previousElementSibling ?: return false
                matchAt(prev, chain, index - 1, scopeRoot)
            }
            '~' -> {
                var prev = element.previousElementSibling
                while (prev != null) {
                    if (matchAt(prev, chain, index - 1, scopeRoot)) return true
                    prev = prev.previousElementSibling
                }
                false
            }
            else -> false
        }
    }

    private fun matchesCompound(element: WebDomElement, compound: String, scopeRoot: WebDomNode?): Boolean {
        var i = 0
        while (i < compound.length) {
            val c = compound[i]
            when {
                c == '*' -> i++
                c == '#' -> {
                    val end = skipIdentifier(compound, i + 1)
                    if (end <= i + 1) return false
                    val targetId = unescapeCssIdent(compound.substring(i + 1, end))
                    if (element.id != targetId) return false
                    i = end
                }
                c == '.' -> {
                    val end = skipIdentifier(compound, i + 1)
                    if (end <= i + 1) return false
                    val cls = unescapeCssIdent(compound.substring(i + 1, end))
                    if (!element.classOrder.contains(cls)) return false
                    i = end
                }
                c == '[' -> {
                    val end = skipBalanced(compound, i, '[', ']').coerceAtLeast(i + 1)
                    val exprEnd = if (end > i + 1 && compound[end - 1] == ']') end - 1 else end
                    val expr = if (exprEnd > i + 1) compound.substring(i + 1, exprEnd) else ""
                    if (!matchesAttribute(element, expr)) return false
                    i = end
                }
                c == ':' -> {
                    val isDoubleColon = i + 1 < compound.length && compound[i + 1] == ':'
                    val start = if (isDoubleColon) i + 2 else i + 1
                    val nameEnd = skipIdentifier(compound, start)
                    if (nameEnd <= start) return false
                    val name = unescapeCssIdent(compound.substring(start, nameEnd)).lowercase()
                    var next = nameEnd
                    var arg: String? = null
                    if (next < compound.length && compound[next] == '(') {
                        val endParen = skipBalanced(compound, next, '(', ')')
                        val argEnd = if (endParen > next + 1 && compound[endParen - 1] == ')') endParen - 1 else endParen
                        arg = if (argEnd > next + 1) compound.substring(next + 1, argEnd) else ""
                        next = endParen
                    }
                    if (isDoubleColon) {
                        if (name == "slotted") {
                            val hostSr = element.parentElement?.shadowRoot ?: return false
                            if (scopeRoot is WebDomShadowRoot && hostSr !== scopeRoot) return false
                            if (arg.isNullOrBlank() || !matches(element, arg, scopeRoot)) return false
                        }
                    } else if (!matchesPseudoClass(element, name, arg, scopeRoot)) {
                        return false
                    }
                    i = next.coerceAtLeast(i + 1)
                }
                else -> {
                    val end = skipIdentifier(compound, i)
                    val tag = unescapeCssIdent(compound.substring(i, end))
                    if (tag.isEmpty()) return false
                    if (!element.lowerTagName.equals(tag, ignoreCase = true)) return false
                    i = end
                }
            }
        }
        return true
    }

    private fun matchesAttribute(element: WebDomElement, expr: String): Boolean {
        val raw = expr.trim()
        if (raw.isEmpty()) return false
        val opMatch = ATTR_OP_REGEX.find(raw)
        if (opMatch == null) {
            return element.hasAttribute(raw)
        }
        val attrName = opMatch.groupValues[1]
        val op = opMatch.groupValues[2]
        var rest = opMatch.groupValues[3].trim()
        var caseInsensitive = false
        if (rest.length >= 2 && (rest.endsWith(" i", ignoreCase = true) || rest.endsWith(" s", ignoreCase = true))) {
            val flag = rest.last().lowercaseChar()
            caseInsensitive = (flag == 'i')
            rest = rest.dropLast(1).trim()
        }
        val expected = stripQuotes(rest)
        val actual = element.getAttribute(attrName) ?: return false
        val cmpActual = if (caseInsensitive) actual.lowercase() else actual
        val cmpExpected = if (caseInsensitive) expected.lowercase() else expected
        return when (op) {
            "=" -> cmpActual == cmpExpected
            "~=" -> cmpExpected.isNotEmpty() && !cmpExpected.any { it.isWhitespace() } &&
                cmpActual.split(WHITESPACE_REGEX).contains(cmpExpected)
            "|=" -> cmpActual == cmpExpected || cmpActual.startsWith("$cmpExpected-")
            "^=" -> cmpExpected.isNotEmpty() && cmpActual.startsWith(cmpExpected)
            "$=" -> cmpExpected.isNotEmpty() && cmpActual.endsWith(cmpExpected)
            "*=" -> cmpExpected.isNotEmpty() && cmpActual.contains(cmpExpected)
            else -> false
        }
    }

    private fun matchesPseudoClass(
        element: WebDomElement,
        name: String,
        arg: String?,
        scopeRoot: WebDomNode?
    ): Boolean {
        return when (name) {
            "root" -> element.parentNode is WebDomDocument || element === element.ownerDocument?.documentElement
            "scope" -> if (scopeRoot != null) element === scopeRoot else element === element.ownerDocument?.documentElement
            "empty" -> element.childNodes.none { it is WebDomElement || (it is WebDomText && it.data.isNotEmpty()) }
            "hover" -> element.isHoveredState
            "focus", "focus-visible" -> element.isFocusedState || element.ownerDocument?.activeElement === element
            "focus-within" -> {
                val active = element.ownerDocument?.activeElement
                active != null && element.contains(active)
            }
            "active" -> element.isActiveState
            "fullscreen", "-webkit-full-screen" -> element.isFullscreenState
            "checked" -> element.checked
            "indeterminate" -> element.isIndeterminateState
            "disabled" -> element.isEffectivelyDisabled()
            "enabled" -> (element.lowerTagName == "input" || element.lowerTagName == "button" ||
                element.lowerTagName == "select" || element.lowerTagName == "textarea" ||
                element.lowerTagName == "option") && !element.isEffectivelyDisabled()
            "required" -> isElementRequired(element)
            "optional" -> isElementOptional(element)
            "in-range" -> (WebFormInputValidator.isInRange(element) ?: (evaluateRangeState(element) > 0))
            "out-of-range" -> when (val inRange = WebFormInputValidator.isInRange(element)) {
                null -> evaluateRangeState(element) < 0
                else -> !inRange
            }
            "read-write" -> !WebFormInputValidator.isReadOnlyControl(element) || isElementEditable(element)
            "read-only" -> WebFormInputValidator.isReadOnlyControl(element) && !isElementEditable(element)
            "valid" -> WebFormInputValidator.isValidControl(element) ?: element.isValidityValid()
            "invalid" -> !(WebFormInputValidator.isValidControl(element) ?: element.isValidityValid())
            "link" -> (element.lowerTagName == "a" || element.lowerTagName == "area") && element.hasAttribute("href")
            "first-child" -> element.previousElementSibling == null && element.parentNode != null
            "last-child" -> element.nextElementSibling == null && element.parentNode != null
            "only-child" -> element.parentNode?.children?.size == 1
            "first-of-type" -> element.parentNode != null && element.parentNode!!.children.firstOrNull { it.lowerTagName == element.lowerTagName } === element
            "last-of-type" -> element.parentNode != null && element.parentNode!!.children.lastOrNull { it.lowerTagName == element.lowerTagName } === element
            "only-of-type" -> element.parentNode != null && element.parentNode!!.children.count { it.lowerTagName == element.lowerTagName } == 1
            "nth-child" -> matchesNth(element, arg.orEmpty(), fromEnd = false, sameType = false, scopeRoot = scopeRoot)
            "nth-last-child" -> matchesNth(element, arg.orEmpty(), fromEnd = true, sameType = false, scopeRoot = scopeRoot)
            "nth-of-type" -> matchesNth(element, arg.orEmpty(), fromEnd = false, sameType = true, scopeRoot = scopeRoot)
            "nth-last-of-type" -> matchesNth(element, arg.orEmpty(), fromEnd = true, sameType = true, scopeRoot = scopeRoot)
            "is", "where", "matches" -> !arg.isNullOrBlank() && matches(element, arg, scopeRoot)
            "not" -> {
                if (arg.isNullOrBlank()) {
                    false
                } else {
                    val chains = splitTopLevelList(arg, ',').mapNotNull { parseChain(it) }
                    chains.isNotEmpty() && chains.none { matchesChain(element, it, scopeRoot) }
                }
            }
            "has" -> !arg.isNullOrBlank() && matchesHas(element, arg)
            "host" -> {
                val isHost = element.shadowRoot != null
                if (!isHost) false else if (arg == null) true else if (arg.isBlank()) false else matches(element, arg, scopeRoot)
            }
            else -> false
        }
    }

    private fun matchesHas(element: WebDomElement, relativeSelectorList: String): Boolean {
        val parts = splitTopLevelList(relativeSelectorList, ',')
        for (rawPart in parts) {
            val part = rawPart.trim()
            if (part.isEmpty()) continue
            when {
                part.startsWith(">") -> {
                    val inner = part.substring(1).trim()
                    if (element.children.any { matches(it, inner, element) }) return true
                }
                part.startsWith("+") -> {
                    val inner = part.substring(1).trim()
                    val next = element.nextElementSibling
                    if (next != null && matches(next, inner, element)) return true
                }
                part.startsWith("~") -> {
                    val inner = part.substring(1).trim()
                    var sib = element.nextElementSibling
                    while (sib != null) {
                        if (matches(sib, inner, element)) return true
                        sib = sib.nextElementSibling
                    }
                }
                else -> {
                    if (querySelector(element, part) != null) return true
                }
            }
        }
        return false
    }

    private fun matchesNth(
        element: WebDomElement,
        rawArg: String,
        fromEnd: Boolean,
        sameType: Boolean,
        scopeRoot: WebDomNode?
    ): Boolean {
        val parent = element.parentNode ?: return false
        val ofIdx = findTopLevelKeywordOf(rawArg)
        val expr = if (ofIdx >= 0) rawArg.substring(0, ofIdx).trim() else rawArg.trim()
        val filterSelector = if (ofIdx >= 0) rawArg.substring(ofIdx + 4).trim() else null

        var siblings = parent.children
        if (sameType) {
            siblings = siblings.filter { it.lowerTagName == element.lowerTagName }
        } else if (!filterSelector.isNullOrEmpty()) {
            if (!matches(element, filterSelector, scopeRoot)) return false
            siblings = siblings.filter { matches(it, filterSelector, scopeRoot) }
        }
        val rawIndex = siblings.indexOf(element)
        if (rawIndex < 0) return false
        val oneBased = if (fromEnd) siblings.size - rawIndex else rawIndex + 1
        return matchesAnPlusB(oneBased, expr)
    }

    private fun matchesAnPlusB(index: Int, rawExpr: String): Boolean {
        val s = rawExpr.replace(WHITESPACE_REGEX, "").lowercase()
        if (s == "odd") return index % 2 == 1
        if (s == "even") return index % 2 == 0
        s.toIntOrNull()?.let { return index == it }
        if (!s.contains('n')) return false
        val nIdx = s.indexOf('n')
        val aPart = s.substring(0, nIdx)
        val bPart = s.substring(nIdx + 1)
        val a = when (aPart) {
            "", "+" -> 1
            "-" -> -1
            else -> aPart.toIntOrNull() ?: return false
        }
        val b = if (bPart.isEmpty()) 0 else bPart.toIntOrNull() ?: return false
        if (a == 0) return index == b
        val diff = index - b
        if (a > 0) return diff >= 0 && diff % a == 0
        return diff <= 0 && diff % (-a) == 0
    }

    private fun splitTopLevelList(input: String, delimiter: Char): List<String> {
        val out = ArrayList<String>()
        var start = 0
        var paren = 0
        var bracket = 0
        var quote: Char? = null
        var i = 0
        while (i < input.length) {
            val c = input[i]
            if (quote != null) {
                if (c == '\\' && i + 1 < input.length) {
                    i += 2
                    continue
                }
                if (c == quote) quote = null
            } else if (c == '\\') {
                i += if (i + 1 < input.length) 2 else 1
                continue
            } else {
                when (c) {
                    '\'', '"' -> quote = c
                    '(' -> paren++
                    ')' -> if (paren > 0) paren--
                    '[' -> bracket++
                    ']' -> if (bracket > 0) bracket--
                    delimiter -> if (paren == 0 && bracket == 0) {
                        out.add(input.substring(start, i))
                        start = i + 1
                    }
                }
            }
            i++
        }
        out.add(input.substring(start))
        return out
    }

    private fun findTopLevelKeywordOf(arg: String): Int {
        var paren = 0
        var bracket = 0
        var quote: Char? = null
        var i = 0
        while (i + 3 < arg.length) {
            val c = arg[i]
            if (quote != null) {
                if (c == '\\' && i + 1 < arg.length) {
                    i += 2
                    continue
                }
                if (c == quote) quote = null
            } else if (c == '\\') {
                i += if (i + 1 < arg.length) 2 else 1
                continue
            } else {
                when (c) {
                    '\'', '"' -> quote = c
                    '(' -> paren++
                    ')' -> if (paren > 0) paren--
                    '[' -> bracket++
                    ']' -> if (bracket > 0) bracket--
                    else -> if (paren == 0 && bracket == 0 && c.isWhitespace() &&
                        arg.regionMatches(i + 1, "of", 0, 2, ignoreCase = true) &&
                        i + 3 < arg.length && arg[i + 3].isWhitespace()
                    ) {
                        return i
                    }
                }
            }
            i++
        }
        return -1
    }

    private fun skipIdentifier(text: String, start: Int): Int =
        WebCssStylesheetCompiler.scanCssIdent(text, start)

    private fun skipBalanced(text: String, start: Int, open: Char, close: Char): Int {
        var depth = 0
        var quote: Char? = null
        var i = start
        while (i < text.length) {
            val c = text[i]
            if (quote != null) {
                if (c == '\\' && i + 1 < text.length) {
                    i += 2
                    continue
                }
                if (c == quote) quote = null
            } else if (c == '\\') {
                i += if (i + 1 < text.length) 2 else 1
                continue
            } else {
                when (c) {
                    '\'', '"' -> quote = c
                    open -> depth++
                    close -> {
                        depth--
                        if (depth == 0) return i + 1
                    }
                }
            }
            i++
        }
        return text.length
    }

    private fun stripQuotes(s: String): String =
        if (s.length >= 2 && ((s.first() == '"' && s.last() == '"') || (s.first() == '\'' && s.last() == '\''))) {
            s.substring(1, s.length - 1)
        } else {
            s
        }

    private fun supportsRequiredConstraint(element: WebDomElement): Boolean = when (element.lowerTagName) {
        "select", "textarea" -> true
        "input" -> element.inputType !in NON_REQUIRED_INPUT_TYPES
        else -> false
    }

    private fun isElementRequired(element: WebDomElement): Boolean =
        supportsRequiredConstraint(element) && element.hasAttribute("required")

    private fun isElementOptional(element: WebDomElement): Boolean =
        supportsRequiredConstraint(element) && !element.hasAttribute("required")

    private fun evaluateRangeState(element: WebDomElement): Int {
        if (element.lowerTagName != "input" || !element.willValidate()) return 0
        val type = element.inputType
        if (type !in RANGE_INPUT_TYPES) return 0
        if (type == "number" || type == "range") {
            val minVal = element.getAttribute("min")?.trim()?.toDoubleOrNull()
                ?: if (type == "range") 0.0 else null
            val maxVal = element.getAttribute("max")?.trim()?.toDoubleOrNull()
                ?: if (type == "range") 100.0 else null
            if (minVal == null && maxVal == null) return 0
            val raw = element.value.trim()
            if (raw.isEmpty()) return 1
            val num = raw.toDoubleOrNull() ?: return 0
            if (!num.isFinite()) return 0
            val under = minVal != null && num < minVal
            val over = maxVal != null && num > maxVal
            return if (under || over) -1 else 1
        }
        val minStr = element.getAttribute("min")?.trim()?.takeIf { it.isNotEmpty() }
        val maxStr = element.getAttribute("max")?.trim()?.takeIf { it.isNotEmpty() }
        if (minStr == null && maxStr == null) return 0
        val raw = element.value.trim()
        if (raw.isEmpty()) return 1
        val under = minStr != null && raw < minStr
        val over = maxStr != null && raw > maxStr
        return if (under || over) -1 else 1
    }

    private fun isElementReadWrite(element: WebDomElement): Boolean = when (element.lowerTagName) {
        "input" -> element.inputType in READONLY_APPLICABLE_INPUT_TYPES &&
            !element.hasAttribute("readonly") &&
            !element.isEffectivelyDisabled()
        "textarea" -> !element.hasAttribute("readonly") &&
            !element.isEffectivelyDisabled()
        else -> isElementEditable(element)
    }

    private fun isElementEditable(element: WebDomElement): Boolean {
        if (element.isConnected && element.ownerDocument?.designMode?.equals("on", ignoreCase = true) == true) {
            return true
        }
        var cur: WebDomElement? = element
        while (cur != null) {
            val attr = cur.getAttribute("contenteditable")
            if (attr != null) {
                val normalized = attr.trim().lowercase()
                if (normalized == "false") return false
                if (normalized.isEmpty() || normalized == "true" || normalized == "plaintext-only") {
                    return true
                }
            }
            cur = cur.parentElement
        }
        return false
    }

    private fun unescapeCssIdent(s: String): String =
        WebCssStylesheetCompiler.decodeCssStringEscapes(s)
}
