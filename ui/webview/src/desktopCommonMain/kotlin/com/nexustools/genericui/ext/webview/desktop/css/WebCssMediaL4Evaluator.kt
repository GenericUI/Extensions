package com.nexustools.genericui.ext.webview.desktop.css

/**
 * Evaluates CSS Media Queries Level 4 against viewport dimensions and color scheme,
 * supporting comma-separated OR query lists, `not`/`only`, `and` conjunctions,
 * range syntax (`(width >= 768px)`, `(600px <= width <= 1200px)`), `min-*`/`max-*`,
 * `orientation`, and `prefers-color-scheme`.
 */
object WebCssMediaL4Evaluator {

    fun matches(
        rawHeader: String?,
        viewportWidth: Int,
        viewportHeight: Int,
        prefersDark: Boolean = false
    ): Boolean {
        val trimmed = rawHeader?.trim().orEmpty()
        if (trimmed.isEmpty()) return true
        val queries = splitTopLevelCommas(trimmed)
        if (queries.isEmpty()) return true
        for (q in queries) {
            if (matchesSingleQuery(q, viewportWidth, viewportHeight, prefersDark)) {
                return true
            }
        }
        return false
    }

    private fun matchesSingleQuery(
        rawQuery: String,
        vw: Int,
        vh: Int,
        prefersDark: Boolean
    ): Boolean {
        var q = rawQuery.trim()
        if (q.isEmpty()) return true
        var negated = false
        val lower = q.lowercase()
        when {
            lower == "not all" || lower.startsWith("not ") -> {
                negated = true
                q = q.substring(4).trim()
            }
            lower.startsWith("only ") -> {
                q = q.substring(5).trim()
            }
        }
        val parts = splitTopLevelAnd(q)
        var result = true
        for (part in parts) {
            if (!matchesPart(part.trim(), vw, vh, prefersDark)) {
                result = false
                break
            }
        }
        return if (negated) !result else result
    }

    private fun matchesPart(rawPart: String, vw: Int, vh: Int, prefersDark: Boolean): Boolean {
        if (rawPart.isEmpty()) return true
        val lower = rawPart.lowercase()
        when (lower) {
            "all", "screen" -> return true
            "print", "speech" -> return false
        }
        if (rawPart.startsWith("(") && rawPart.endsWith(")")) {
            val inner = rawPart.substring(1, rawPart.length - 1).trim()
            // Nested boolean condition inside parens
            if (inner.startsWith("(") || inner.contains(") and (", ignoreCase = true) || inner.contains(") or (", ignoreCase = true)) {
                if (inner.startsWith("not ", ignoreCase = true)) {
                    return !matchesPart(inner.substring(4).trim(), vw, vh, prefersDark)
                }
                return matchesSingleQuery(inner, vw, vh, prefersDark)
            }
            return matchesFeatureExpr(inner, vw, vh, prefersDark)
        }
        return false
    }

    private fun matchesFeatureExpr(expr: String, vw: Int, vh: Int, prefersDark: Boolean): Boolean {
        val colonIdx = expr.indexOf(':')
        if (colonIdx > 0) {
            val feat = expr.substring(0, colonIdx).trim().lowercase()
            val value = expr.substring(colonIdx + 1).trim().lowercase()
            return when (feat) {
                "width" -> parsePx(value)?.let { vw.toDouble() == it } ?: false
                "min-width", "min-device-width" -> parsePx(value)?.let { vw.toDouble() >= it } ?: false
                "max-width", "max-device-width" -> parsePx(value)?.let { vw.toDouble() <= it } ?: false
                "height" -> parsePx(value)?.let { vh.toDouble() == it } ?: false
                "min-height", "min-device-height" -> parsePx(value)?.let { vh.toDouble() >= it } ?: false
                "max-height", "max-device-height" -> parsePx(value)?.let { vh.toDouble() <= it } ?: false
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
                "hover" -> value == "hover"
                "any-hover" -> value == "hover"
                "pointer" -> value == "fine"
                "any-pointer" -> value == "fine"
                "display-mode" -> value == "browser"
                "color" -> value.toIntOrNull()?.let { 8 >= it } ?: true
                "min-resolution" -> true
                else -> true
            }
        }

        // Media Queries L4 range syntax: e.g. `width >= 768px`, `600px <= width <= 1200px`
        val rangeTokens = tokenizeRangeComparison(expr)
        if (rangeTokens != null) {
            return evaluateRangeTokens(rangeTokens, vw, vh)
        }

        // Bare feature name e.g. (color), (hover), (grid)
        return when (expr.lowercase()) {
            "color", "hover", "any-hover", "pointer", "any-pointer", "scripting" -> true
            "monochrome", "grid", "inverted-colors" -> false
            else -> true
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

    private fun evaluateRangeTokens(tokens: List<String>, vw: Int, vh: Int): Boolean {
        fun resolveOperand(tok: String): Double? {
            return when (tok.lowercase()) {
                "width", "device-width" -> vw.toDouble()
                "height", "device-height" -> vh.toDouble()
                "aspect-ratio" -> if (vh == 0) 0.0 else vw.toDouble() / vh.toDouble()
                else -> parsePx(tok) ?: parseAspectRatio(tok)
            }
        }
        var idx = 0
        while (idx + 2 < tokens.size) {
            val a = resolveOperand(tokens[idx]) ?: return false
            val op = tokens[idx + 1]
            val b = resolveOperand(tokens[idx + 2]) ?: return false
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

    private fun parsePx(raw: String): Double? {
        val s = raw.trim().lowercase()
        return when {
            s.endsWith("px") -> s.dropLast(2).trim().toDoubleOrNull()
            s.endsWith("rem") -> s.dropLast(3).trim().toDoubleOrNull()?.times(16.0)
            s.endsWith("em") -> s.dropLast(2).trim().toDoubleOrNull()?.times(16.0)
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
        var start = 0
        for (i in input.indices) {
            when (input[i]) {
                '(' -> paren++
                ')' -> if (paren > 0) paren--
                ',' -> if (paren == 0) {
                    val seg = input.substring(start, i).trim()
                    if (seg.isNotEmpty()) out.add(seg)
                    start = i + 1
                }
            }
        }
        val tail = input.substring(start).trim()
        if (tail.isNotEmpty()) out.add(tail)
        return out
    }

    private fun splitTopLevelAnd(input: String): List<String> {
        val out = ArrayList<String>()
        var paren = 0
        var start = 0
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            when (ch) {
                '(' -> paren++
                ')' -> if (paren > 0) paren--
                else -> if (paren == 0 &&
                    (ch == ' ' || ch == '\t' || ch == '\n') &&
                    i + 4 < input.length &&
                    input.regionMatches(i + 1, "and", 0, 3, ignoreCase = true) &&
                    (input[i + 4].isWhitespace() || input[i + 4] == '(')
                ) {
                    val seg = input.substring(start, i).trim()
                    if (seg.isNotEmpty()) out.add(seg)
                    i += 4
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
