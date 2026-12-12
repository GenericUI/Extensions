package com.nexustools.genericui.ext.webview.desktop.css

import com.nexustools.genericui.ext.webview.desktop.engine.WebCssMathEvaluator

/**
 * Evaluates CSS Media Queries Level 4 against viewport dimensions and color scheme,
 * supporting comma-separated OR query lists, `not`/`only`, `and`/`or` conjunctions,
 * range syntax (`(width >= 768px)`, `(600px <= width <= 1200px)`, `(40rem <= width <= 80rem)`),
 * `min-*`/`max-*`, `rem`/`em` (16px base), `orientation`, and `prefers-color-scheme`.
 */
object WebCssMediaL4Evaluator {

    private val MEDIA_PREFIX_REGEX = Regex("""^@media\b""", RegexOption.IGNORE_CASE)

    fun matches(
        rawHeader: String?,
        viewportWidth: Int,
        viewportHeight: Int,
        prefersDark: Boolean = false,
        devicePixelRatio: Double = 2.0
    ): Boolean {
        val trimmed = rawHeader?.trim()?.replace(MEDIA_PREFIX_REGEX, "")?.trim().orEmpty()
        if (trimmed.isEmpty()) return true
        val queries = splitTopLevelCommas(trimmed)
        if (queries.isEmpty()) return true
        for (q in queries) {
            if (matchesSingleQuery(q, viewportWidth, viewportHeight, prefersDark, devicePixelRatio)) {
                return true
            }
        }
        return false
    }

    private fun matchesSingleQuery(
        rawQuery: String,
        vw: Int,
        vh: Int,
        prefersDark: Boolean,
        devicePixelRatio: Double
    ): Boolean {
        var q = rawQuery.trim()
        if (q.isEmpty()) return true
        var negated = false
        val lower = q.lowercase()
        when {
            lower == "not all" || lower.startsWith("not ") || lower.startsWith("not(") -> {
                negated = true
                q = q.substring(3).trim()
            }
            lower.startsWith("only ") -> {
                q = q.substring(5).trim()
            }
        }
        val orBranches = splitTopLevelKeyword(q, "or")
        val baseMatch = if (orBranches.size > 1) {
            orBranches.any { branch ->
                matchesAndConjunction(branch, vw, vh, prefersDark, devicePixelRatio)
            }
        } else {
            matchesAndConjunction(q, vw, vh, prefersDark, devicePixelRatio)
        }
        return if (negated) !baseMatch else baseMatch
    }

    private fun matchesAndConjunction(
        q: String,
        vw: Int,
        vh: Int,
        prefersDark: Boolean,
        devicePixelRatio: Double
    ): Boolean {
        val parts = splitTopLevelKeyword(q, "and")
        if (parts.isEmpty()) return false
        for (part in parts) {
            if (!matchesPart(part.trim(), vw, vh, prefersDark, devicePixelRatio)) {
                return false
            }
        }
        return true
    }

    private fun matchesPart(
        rawPart: String,
        vw: Int,
        vh: Int,
        prefersDark: Boolean,
        devicePixelRatio: Double
    ): Boolean {
        if (rawPart.isEmpty()) return true
        val lower = rawPart.lowercase()
        when (lower) {
            "all", "screen" -> return true
            "print", "speech" -> return false
        }
        if (lower.startsWith("not ") || lower.startsWith("not(")) {
            return !matchesPart(rawPart.substring(3).trim(), vw, vh, prefersDark, devicePixelRatio)
        }
        if (rawPart.startsWith("(") && rawPart.endsWith(")")) {
            val inner = rawPart.substring(1, rawPart.length - 1).trim()
            if (inner.startsWith("not ", ignoreCase = true) || inner.startsWith("not(", ignoreCase = true)) {
                return !matchesPart(inner.substring(3).trim(), vw, vh, prefersDark, devicePixelRatio)
            }
            // Nested boolean condition inside parens
            if (inner.startsWith("(") ||
                splitTopLevelKeyword(inner, "and").size > 1 ||
                splitTopLevelKeyword(inner, "or").size > 1
            ) {
                return matchesSingleQuery(inner, vw, vh, prefersDark, devicePixelRatio)
            }
            return matchesFeatureExpr(inner, vw, vh, prefersDark, devicePixelRatio)
        }
        return false
    }

    private fun matchesFeatureExpr(
        expr: String,
        vw: Int,
        vh: Int,
        prefersDark: Boolean,
        devicePixelRatio: Double
    ): Boolean {
        val colonIdx = expr.indexOf(':')
        if (colonIdx > 0) {
            val feat = expr.substring(0, colonIdx).trim().lowercase()
            val value = expr.substring(colonIdx + 1).trim().lowercase()
            return when (feat) {
                "width" -> parsePx(value, vw, vh)?.let { vw.toDouble() == it } ?: false
                "min-width", "min-device-width" -> parsePx(value, vw, vh)?.let { vw.toDouble() >= it } ?: false
                "max-width", "max-device-width" -> parsePx(value, vw, vh)?.let { vw.toDouble() <= it } ?: false
                "height" -> parsePx(value, vw, vh)?.let { vh.toDouble() == it } ?: false
                "min-height", "min-device-height" -> parsePx(value, vw, vh)?.let { vh.toDouble() >= it } ?: false
                "max-height", "max-device-height" -> parsePx(value, vw, vh)?.let { vh.toDouble() <= it } ?: false
                "orientation" -> when (value) {
                    "portrait" -> vh >= vw
                    "landscape" -> vw > vh
                    else -> false
                }
                "prefers-color-scheme" -> when (value) {
                    "dark" -> prefersDark
                    "light" -> !prefersDark
                    else -> false
                }
                "prefers-reduced-motion" -> value == "no-preference"
                "prefers-contrast" -> value == "no-preference"
                "prefers-reduced-transparency" -> value == "no-preference"
                "forced-colors" -> value == "none"
                "-ms-high-contrast" -> value == "none"
                "inverted-colors" -> value == "none"
                "dynamic-range" -> value == "standard"
                "color-gamut" -> value == "srgb"
                "update" -> value == "fast"
                "overflow-block" -> value == "scroll"
                "overflow-inline" -> value == "scroll"
                "scripting" -> value == "enabled"
                "hover" -> value == "hover"
                "any-hover" -> value == "hover"
                "pointer" -> value == "fine"
                "any-pointer" -> value == "fine"
                "display-mode" -> value == "browser"
                "color" -> value.toIntOrNull()?.let { 8 >= it } ?: true
                "min-resolution", "-webkit-min-device-pixel-ratio" -> parseResolutionDppx(value)?.let { devicePixelRatio >= it } ?: false
                "max-resolution", "-webkit-max-device-pixel-ratio" -> parseResolutionDppx(value)?.let { devicePixelRatio <= it } ?: false
                "resolution", "-webkit-device-pixel-ratio" -> parseResolutionDppx(value)?.let { devicePixelRatio == it } ?: false
                else -> false
            }
        }

        // Media Queries L4 range syntax: e.g. `width >= 768px`, `600px <= width <= 1200px`, `40rem <= width`
        val rangeTokens = tokenizeRangeComparison(expr)
        if (rangeTokens != null) {
            return evaluateRangeTokens(rangeTokens, vw, vh, devicePixelRatio)
        }

        // Bare feature name e.g. (color), (hover), (grid)
        return when (expr.lowercase()) {
            "color", "hover", "any-hover", "pointer", "any-pointer", "scripting", "overflow-block", "overflow-inline", "update" -> true
            "monochrome", "grid", "inverted-colors", "forced-colors", "-ms-high-contrast" -> false
            else -> false
        }
    }

    private fun parseResolutionDppx(raw: String): Double? {
        val s = raw.trim().lowercase()
        return when {
            s.endsWith("dppx") -> s.dropLast(4).trim().toDoubleOrNull()
            s.endsWith("dpi") -> s.dropLast(3).trim().toDoubleOrNull()?.div(96.0)
            s.endsWith("dpcm") -> s.dropLast(4).trim().toDoubleOrNull()?.div(37.79527559)
            s.endsWith("x") -> s.dropLast(1).trim().toDoubleOrNull()
            else -> s.toDoubleOrNull()
        }
    }

    private fun tokenizeRangeComparison(expr: String): List<String>? {
        val opRegex = Regex("""(<=|>=|<|>|=)""")
        val matches = opRegex.findAll(expr).toList()
        if (matches.isEmpty()) return null
        val out = ArrayList<String>(matches.size * 2 + 1)
        var cursor = 0
        for (m in matches) {
            val left = expr.substring(cursor, m.range.first).trim()
            if (left.isEmpty()) return null
            out.add(left)
            out.add(m.value)
            cursor = m.range.last + 1
        }
        val tail = expr.substring(cursor).trim()
        if (tail.isEmpty()) return null
        out.add(tail)
        return out
    }

    private fun evaluateRangeTokens(tokens: List<String>, vw: Int, vh: Int, devicePixelRatio: Double): Boolean {
        fun resolveOperand(tok: String, isAspect: Boolean = false, isResolution: Boolean = false): Double? {
            return when (tok.lowercase()) {
                "width", "device-width" -> vw.toDouble()
                "height", "device-height" -> vh.toDouble()
                "aspect-ratio", "device-aspect-ratio" -> if (vh == 0) 0.0 else vw.toDouble() / vh.toDouble()
                "resolution", "-webkit-device-pixel-ratio" -> devicePixelRatio
                else -> when {
                    isResolution -> parseResolutionDppx(tok)
                    isAspect -> parseAspectRatio(tok) ?: parsePx(tok, vw, vh)
                    else -> parsePx(tok, vw, vh) ?: parseAspectRatio(tok)
                }
            }
        }
        var idx = 0
        while (idx + 2 < tokens.size) {
            val leftTok = tokens[idx]
            val op = tokens[idx + 1]
            val rightTok = tokens[idx + 2]
            val isAspect = leftTok.equals("aspect-ratio", true) || rightTok.equals("aspect-ratio", true) ||
                leftTok.equals("device-aspect-ratio", true) || rightTok.equals("device-aspect-ratio", true)
            val isRes = leftTok.equals("resolution", true) || rightTok.equals("resolution", true) ||
                leftTok.equals("-webkit-device-pixel-ratio", true) || rightTok.equals("-webkit-device-pixel-ratio", true)
            val a = resolveOperand(leftTok, isAspect, isRes) ?: return false
            val b = resolveOperand(rightTok, isAspect, isRes) ?: return false
            val ok = when (op) {
                "<" -> a < b
                "<=" -> a <= b
                ">" -> a > b
                ">=" -> a >= b
                "=" -> a == b
                else -> false
            }
            if (!ok) return false
            idx += 2
        }
        return true
    }

    private fun parsePx(raw: String, vw: Int = 1024, vh: Int = 768): Double? {
        val s = raw.trim().lowercase()
        if (s.startsWith("calc(") || s.startsWith("min(") || s.startsWith("max(") || s.startsWith("clamp(")) {
            return WebCssMathEvaluator.evaluateLengthPx(
                rawValue = s,
                fontSizePx = 16f,
                rootFontSizePx = 16f,
                percentBasePx = vw.toFloat(),
                viewportWidthPx = vw.toFloat(),
                viewportHeightPx = vh.toFloat()
            )?.toDouble()
        }
        return when {
            s.endsWith("px") -> s.dropLast(2).trim().toDoubleOrNull()
            s.endsWith("rem") -> s.dropLast(3).trim().toDoubleOrNull()?.times(16.0)
            s.endsWith("em") -> s.dropLast(2).trim().toDoubleOrNull()?.times(16.0)
            s.endsWith("pt") -> s.dropLast(2).trim().toDoubleOrNull()?.times(96.0 / 72.0)
            s.endsWith("pc") -> s.dropLast(2).trim().toDoubleOrNull()?.times(16.0)
            s.endsWith("in") -> s.dropLast(2).trim().toDoubleOrNull()?.times(96.0)
            s.endsWith("cm") -> s.dropLast(2).trim().toDoubleOrNull()?.times(96.0 / 2.54)
            s.endsWith("mm") -> s.dropLast(2).trim().toDoubleOrNull()?.times(96.0 / 25.4)
            s.endsWith("vw") -> s.dropLast(2).trim().toDoubleOrNull()?.times(vw / 100.0)
            s.endsWith("vh") -> s.dropLast(2).trim().toDoubleOrNull()?.times(vh / 100.0)
            s == "0" -> 0.0
            else -> s.toDoubleOrNull()
        }
    }

    private fun parseAspectRatio(raw: String): Double? {
        val slash = raw.indexOf('/')
        if (slash <= 0) return null
        val w = raw.substring(0, slash).trim().toDoubleOrNull() ?: return null
        val h = raw.substring(slash + 1).trim().toDoubleOrNull() ?: return null
        return if (h == 0.0) null else w / h
    }

    private fun splitTopLevelCommas(input: String): List<String> {
        val out = ArrayList<String>()
        var paren = 0
        var quote: Char? = null
        var start = 0
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (quote != null) {
                if (ch == '\\' && i + 1 < input.length) { i += 2; continue }
                if (ch == quote) quote = null
            } else {
                when (ch) {
                    '\'', '"' -> quote = ch
                    '(' -> paren++
                    ')' -> if (paren > 0) paren--
                    ',' -> if (paren == 0) {
                        val seg = input.substring(start, i).trim()
                        if (seg.isNotEmpty()) out.add(seg)
                        start = i + 1
                    }
                }
            }
            i++
        }
        val tail = input.substring(start).trim()
        if (tail.isNotEmpty()) out.add(tail)
        return out
    }

    private fun splitTopLevelKeyword(input: String, keyword: String): List<String> {
        val out = ArrayList<String>()
        var paren = 0
        var quote: Char? = null
        var start = 0
        var i = 0
        val kwLen = keyword.length
        while (i < input.length) {
            val ch = input[i]
            if (quote != null) {
                if (ch == '\\' && i + 1 < input.length) { i += 2; continue }
                if (ch == quote) quote = null
                i++
                continue
            }
            when (ch) {
                '\'', '"' -> quote = ch
                '(' -> paren++
                ')' -> if (paren > 0) paren--
            }
            if (paren == 0) {
                val validLeft = (ch.isWhitespace() || ch == ')')
                val kwStart = if (ch.isWhitespace()) i + 1 else if (ch == ')') i + 1 else -1
                if (validLeft && kwStart >= 0 && kwStart + kwLen < input.length &&
                    input.regionMatches(kwStart, keyword, 0, kwLen, ignoreCase = true) &&
                    (input[kwStart + kwLen].isWhitespace() || input[kwStart + kwLen] == '(')
                ) {
                    val splitEnd = if (ch == ')') i + 1 else i
                    val seg = input.substring(start, splitEnd).trim()
                    if (seg.isNotEmpty()) out.add(seg)
                    i = kwStart + kwLen
                    while (i < input.length && input[i].isWhitespace()) i++
                    start = i
                    continue
                }
            }
            i++
        }
        val tail = input.substring(start).trim()
        if (tail.isNotEmpty()) out.add(tail)
        return out
    }
}
