package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.njs.runtime.NjsExecutionBudgetExceededException

/**
 * Lexer-aware ES6+ source preprocessor transforming modern JavaScript syntax into NJS-native AST/JIT
 * compatible JavaScript without modifying `lib/NJS`:
 * - Backtick template literals (including arbitrarily nested `${expr}`)
 * - `class Name [extends Base]` declarations & expressions with `constructor`, `super(...)`, getters/setters, and `static` methods
 * - `async function` / `async (...) =>` / `await` via Promise CPS transformation
 * - Default function parameters (`function(a, b = 1)`)
 * - Array & object destructuring with rest elements (`const [a, ...rest] = arr`, `const { x, y = 1 } = obj`)
 */
object NjsEs6Preprocessor {

    const val PREPROCESSOR_VERSION: Int = 36

    private const val MAX_PREPROCESS_DEPTH: Int = 48

    private class PreprocessSession(
        private val deadlineCheck: (() -> Boolean)? = null
    ) {
        private var tempCounter: Int = 0
        private var iterCounter: Int = 0

        fun nextTemp(prefix: String = "__njsTmp"): String {
            tempCounter++
            return "$prefix$tempCounter"
        }

        fun checkBudget() {
            val check = deadlineCheck ?: return
            if ((++iterCounter and 0x7FF) == 0 && check()) {
                throw NjsExecutionBudgetExceededException()
            }
        }
    }

    fun preprocess(source: String, deadlineCheck: (() -> Boolean)? = null): String {
        if (!needsTransform(source)) return source
        val session = PreprocessSession(deadlineCheck)
        val pass1 = transformLexicalPass(source, 0, session)
        return transformModernOperatorsPass(pass1, session)
    }

    internal fun hasTopLevelAwait(source: String): Boolean =
        source.contains("await") && containsAwaitKeyword(source)

    private fun preprocessInternal(source: String, depth: Int, session: PreprocessSession): String {
        session.checkBudget()
        if (depth >= MAX_PREPROCESS_DEPTH || !needsLexicalTransform(source)) return source
        return transformLexicalPass(source, depth, session)
    }

    private fun needsLexicalTransform(src: String): Boolean =
        src.contains('`') ||
            src.contains("class ") ||
            src.contains("class{") ||
            src.contains("async ") ||
            src.contains("async(") ||
            src.contains("async[") ||
            src.contains("await ") ||
            src.contains("...") ||
            src.contains("for") ||
            src.contains('#') ||
            src.contains("=>") ||
            ((src.contains("const") || src.contains("let") || src.contains("var")) &&
                (src.contains('{') || src.contains('['))) ||
            (src.contains("function") && (src.contains('=') || src.contains('{') || src.contains('[')))

    private fun needsTransform(src: String): Boolean =
        needsLexicalTransform(src) ||
            src.contains("?.") ||
            src.contains("??") ||
            src.contains("||=") ||
            src.contains("&&=")

    private fun transformLexicalPass(src: String, depth: Int, session: PreprocessSession): String {
        val sb = StringBuilder(src.length + 64)
        var i = 0
        val len = src.length
        var lastSigChar: Char = ';'
        var lastIdent = ""

        while (i < len) {
            session.checkBudget()
            val c = src[i]
            // Line comment
            if (c == '/' && i + 1 < len && src[i + 1] == '/') {
                val end = src.indexOf('\n', i + 2).let { if (it < 0) len else it }
                sb.append(src, i, end)
                i = end
                continue
            }
            // Block comment
            if (c == '/' && i + 1 < len && src[i + 1] == '*') {
                val end = src.indexOf("*/", i + 2).let { if (it < 0) len else it + 2 }
                sb.append(src, i, end)
                i = end
                continue
            }
            // Single / Double quoted string
            if (c == '\'' || c == '"') {
                val end = scanQuotedString(src, i, c, session = session)
                sb.append(src, i, end)
                i = end
                lastSigChar = c
                lastIdent = ""
                continue
            }
            // Template literal `...${expr}...` (preserving tagged templates like tag`...` and (fn)`...`)
            if (c == '`') {
                val end = scanTemplateLiteralEnd(src, i, session)
                val inner = src.substring(i + 1, (end - 1).coerceAtLeast(i + 1))
                val isTagged = i > 0 &&
                    (isIdentPart(lastSigChar) || lastSigChar == ')' || lastSigChar == ']') &&
                    lastIdent !in NON_TAG_KEYWORDS
                if (isTagged) {
                    sb.append(desugarTaggedTemplateCallArgs(inner, depth, session))
                    lastSigChar = ')'
                } else {
                    sb.append(desugarTemplateLiteral(inner, depth, session))
                    lastSigChar = '"'
                }
                i = end
                lastIdent = ""
                continue
            }
            // Regex literal /pattern/flags when `/` starts an expression
            if (c == '/' && canStartRegexLiteral(lastSigChar, lastIdent)) {
                val end = scanRegexLiteralEnd(src, i, session)
                sb.append(src, i, end)
                i = end
                lastSigChar = '/'
                lastIdent = ""
                continue
            }

            // Check keywords: class, async, function, for (... of ...)
            if ((c == 'c' || c == 'a' || c == 'f') &&
                (i == 0 || !isIdentPart(src[i - 1])) &&
                lastSigChar != '.'
            ) {
                // for (... of ...) loop
                if (src.startsWith("for", i) && i + 3 < len && (src[i + 3].isWhitespace() || src[i + 3] == '(')) {
                    val consumed = tryTransformForOf(src, i, depth, session)
                    if (consumed != null && consumed.second > i) {
                        sb.append(consumed.first)
                        i = consumed.second
                        lastSigChar = '}'
                        lastIdent = ""
                        continue
                    }
                }
                // class declaration / expression
                if (src.startsWith("class", i) && i + 5 < len && (src[i + 5].isWhitespace() || src[i + 5] == '{')) {
                    val consumed = tryTransformClass(src, i, lastSigChar, lastIdent, depth, session)
                    if (consumed != null && consumed.second > i) {
                        sb.append(consumed.first)
                        i = consumed.second
                        lastSigChar = if (consumed.first.endsWith(";")) ';' else ')'
                        lastIdent = ""
                        continue
                    }
                }
                // async function / async arrow / async object method
                if (src.startsWith("async", i) && i + 5 < len && (src[i + 5].isWhitespace() || src[i + 5] == '(' || src[i + 5] == '[')) {
                    val consumed = tryTransformAsync(src, i, lastSigChar, depth, session)
                    if (consumed != null && consumed.second > i) {
                        sb.append(consumed.first)
                        i = consumed.second
                        lastSigChar = '}'
                        lastIdent = ""
                        continue
                    }
                }
                // function default parameters e.g. function foo(a, b = 10)
                if (src.startsWith("function", i) && i + 8 < len && (src[i + 8].isWhitespace() || src[i + 8] == '(' || src[i + 8] == '*')) {
                    val consumed = tryTransformFunctionDefaults(src, i, depth, session)
                    if (consumed != null && consumed.second > i) {
                        sb.append(consumed.first)
                        i = consumed.second
                        lastSigChar = '}'
                        lastIdent = ""
                        continue
                    }
                }
            }

            // Array/Object destructuring declarations: const/let/var [a, ...rest] = expr, ...;
            if ((c == 'c' || c == 'l' || c == 'v') &&
                (i == 0 || !isIdentPart(src[i - 1])) &&
                lastSigChar != '.'
            ) {
                val kw = when {
                    src.startsWith("const", i) && i + 5 < len && (src[i + 5].isWhitespace() || src[i + 5] == '{' || src[i + 5] == '[') -> "const"
                    src.startsWith("let", i) && i + 3 < len && (src[i + 3].isWhitespace() || src[i + 3] == '{' || src[i + 3] == '[') -> "let"
                    src.startsWith("var", i) && i + 3 < len && (src[i + 3].isWhitespace() || src[i + 3] == '{' || src[i + 3] == '[') -> "var"
                    else -> null
                }
                if (kw != null) {
                    val consumed = tryTransformDestructuringDecl(src, i, kw, depth, session)
                    if (consumed != null && consumed.second > i) {
                        sb.append(consumed.first)
                        i = consumed.second
                        lastSigChar = ')'
                        lastIdent = ""
                        continue
                    }
                }
            }

            // Arrow functions with destructuring / default / rest parameters: ({a: b = 1, ...r}) => ...
            if (c == '(' && (i == 0 || (!isIdentPart(lastSigChar) && lastSigChar != ')' && lastSigChar != ']') || lastIdent in NON_TAG_KEYWORDS)) {
                val consumed = tryTransformArrow(src, i, depth, session)
                if (consumed != null && consumed.second > i) {
                    sb.append(consumed.first)
                    i = consumed.second
                    lastSigChar = ')'
                    lastIdent = ""
                    continue
                }
            }

            if (isIdentPart(c)) {
                var endId = i + 1
                while (endId < len && isIdentPart(src[endId])) endId++
                sb.append(src, i, endId)
                lastIdent = if (lastSigChar == '.') "" else src.substring(i, endId)
                lastSigChar = src[endId - 1]
                i = endId
                continue
            }
            if ((c == '+' || c == '-') && i + 1 < len && src[i + 1] == c) {
                sb.append(c).append(c)
                lastSigChar = '0'
                lastIdent = ""
                i += 2
                continue
            }

            sb.append(c)
            if (!c.isWhitespace()) {
                lastSigChar = c
                lastIdent = ""
            }
            i++
        }
        return sb.toString()
    }

    private fun escapeTemplateChunkToJsString(
        chunk: String,
        preserveRawEscapes: Boolean,
        session: PreprocessSession? = null
    ): String {
        val sb = StringBuilder(chunk.length + 4)
        sb.append('"')
        var i = 0
        while (i < chunk.length) {
            session?.checkBudget()
            val c = chunk[i]
            if (!preserveRawEscapes && c == '\\' && i + 1 < chunk.length) {
                val next = chunk[i + 1]
                when (next) {
                    '`' -> sb.append('`')
                    '$' -> sb.append('$')
                    else -> sb.append('\\').append(next)
                }
                i += 2
                continue
            }
            when (c) {
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\\' -> sb.append("\\\\")
                else -> sb.append(c)
            }
            i++
        }
        sb.append('"')
        return sb.toString()
    }

    private fun desugarTaggedTemplateCallArgs(inner: String, depth: Int, session: PreprocessSession): String {
        val rawChunks = ArrayList<String>()
        val cookedChunks = ArrayList<String>()
        val exprArgs = ArrayList<String>()
        val rawBuf = StringBuilder()
        var i = 0
        while (i < inner.length) {
            session.checkBudget()
            val c = inner[i]
            if (c == '\\' && i + 1 < inner.length) {
                rawBuf.append(c).append(inner[i + 1])
                i += 2
                continue
            }
            if (c == '$' && i + 1 < inner.length && inner[i + 1] == '{') {
                val chunk = rawBuf.toString()
                cookedChunks.add(escapeTemplateChunkToJsString(chunk, preserveRawEscapes = false, session = session))
                rawChunks.add(escapeTemplateChunkToJsString(chunk, preserveRawEscapes = true, session = session))
                rawBuf.setLength(0)
                val exprEnd = findMatchingBraceInJs(inner, i + 1, session)
                val exprRaw = inner.substring(i + 2, exprEnd)
                exprArgs.add(preprocessInternal(exprRaw, depth + 1, session))
                i = (exprEnd + 1).coerceAtMost(inner.length)
                continue
            }
            rawBuf.append(c)
            i++
        }
        val tail = rawBuf.toString()
        cookedChunks.add(escapeTemplateChunkToJsString(tail, preserveRawEscapes = false, session = session))
        rawChunks.add(escapeTemplateChunkToJsString(tail, preserveRawEscapes = true, session = session))
        val cookedArr = "[" + cookedChunks.joinToString(", ") + "]"
        val rawArr = "[" + rawChunks.joinToString(", ") + "]"
        val templateObjExpr = "(function(__t){__t.raw=$rawArr;return __t;})($cookedArr)"
        return if (exprArgs.isEmpty()) {
            "($templateObjExpr)"
        } else {
            "($templateObjExpr, ${exprArgs.joinToString(", ")})"
        }
    }

    private fun desugarTemplateLiteral(inner: String, depth: Int, session: PreprocessSession): String {
        val parts = ArrayList<String>()
        val literal = StringBuilder()
        var i = 0
        while (i < inner.length) {
            session.checkBudget()
            val c = inner[i]
            if (c == '\\' && i + 1 < inner.length) {
                val next = inner[i + 1]
                when (next) {
                    '`' -> literal.append('`')
                    '$' -> literal.append('$')
                    else -> literal.append('\\').append(next)
                }
                i += 2
                continue
            }
            if (c == '$' && i + 1 < inner.length && inner[i + 1] == '{') {
                parts.add(quoteJsDoubleString(literal.toString()))
                literal.setLength(0)
                val exprEnd = findMatchingBraceInJs(inner, i + 1, session)
                val exprRaw = inner.substring(i + 2, exprEnd)
                parts.add("String(" + preprocessInternal(exprRaw, depth + 1, session) + ")")
                i = (exprEnd + 1).coerceAtMost(inner.length)
                continue
            }
            when (c) {
                '"' -> literal.append("\\\"")
                '\n' -> literal.append("\\n")
                '\r' -> literal.append("\\r")
                '\t' -> literal.append("\\t")
                '\\' -> literal.append("\\\\")
                else -> literal.append(c)
            }
            i++
        }
        parts.add(quoteJsDoubleString(literal.toString()))
        if (parts.size == 1) return parts[0]
        return "(" + parts.joinToString(" + ") + ")"
    }

    private fun quoteJsDoubleString(alreadyEscapedInner: String): String = "\"$alreadyEscapedInner\""

    private fun tryTransformClass(
        src: String,
        startIdx: Int,
        lastSigChar: Char,
        lastIdent: String,
        depth: Int,
        session: PreprocessSession
    ): Pair<String, Int>? {
        session.checkBudget()
        var i = startIdx + 5
        i = skipWs(src, i)
        val nameStart = i
        while (i < src.length && isIdentPart(src[i])) i++
        var className = src.substring(nameStart, i)
        if (className == "extends") {
            className = ""
            i = nameStart
        }
        i = skipWs(src, i)

        var superName: String? = null
        if (src.startsWith("extends", i) && i + 7 < src.length && src[i + 7].isWhitespace()) {
            i = skipWs(src, i + 7)
            val classBodyOpen = findClassBodyOpenBrace(src, i, session)
            if (classBodyOpen < 0) return null
            superName = src.substring(i, classBodyOpen).trim()
            i = classBodyOpen
        }
        i = skipWs(src, i)
        if (i >= src.length || src[i] != '{') return null
        val bodyClose = findMatchingBraceInJs(src, i, session)
        val classBody = src.substring(i + 1, bodyClose)

        val effectiveName = className.ifEmpty { session.nextTemp("__Class") }
        val superParam = session.nextTemp("__super")
        val rewrittenBody = rewritePrivateIdentifiers(classBody, effectiveName, session)
        val members = parseClassMembers(rewrittenBody, session)
        val sb = StringBuilder()
        val exprIntroKeyword = lastIdent == "return" || lastIdent == "throw" || lastIdent == "case" ||
            lastIdent == "yield" || lastIdent == "await" || lastIdent == "typeof" ||
            lastIdent == "void" || lastIdent == "delete" || lastIdent == "new" ||
            lastIdent == "in" || lastIdent == "of" || lastIdent == "instanceof" ||
            lastIdent == "else" || lastIdent == "default"
        val isStatement = className.isNotEmpty() &&
            (startIdx == 0 || lastSigChar == ';' || lastSigChar == '{' || lastSigChar == '}') &&
            !exprIntroKeyword
        if (isStatement) {
            sb.append("var ").append(className).append(" = ")
        } else {
            sb.append("(")
        }
        sb.append("(function(").append(superParam).append(") {\n")

        val ctor = members.firstOrNull { !it.isStatic && it.kind == "method" && it.name == "constructor" }
        val (ctorParams, ctorPrologue) = desugarParamsAndDefaults(ctor?.params.orEmpty(), depth + 1, session)
        val instanceFields = members.filter { !it.isStatic && it.kind == "field" }
        val preparedFields = instanceFields.map { f ->
            val keyExpr = f.computedKey?.let { preprocessInternal(it, depth + 1, session) }
            val initExpr = f.body.takeIf { it.isNotBlank() }?.let { preprocessInternal(it, depth + 1, session) } ?: "undefined"
            Triple(keyExpr, f.name, initExpr)
        }
        fun buildInstanceFieldInitCode(targetVar: String): String = buildString {
            for ((keyExpr, fName, initExpr) in preparedFields) {
                if (keyExpr != null) {
                    append("    ").append(targetVar).append("[").append(keyExpr).append("] = ").append(initExpr).append(";\n")
                } else {
                    append("    ").append(targetVar).append(".").append(fName).append(" = ").append(initExpr).append(";\n")
                }
            }
        }
        sb.append("  function ").append(effectiveName).append("(").append(ctorParams).append(") {\n")
        if (ctorPrologue.isNotEmpty()) {
            sb.append("    ").append(ctorPrologue).append("\n")
        }
        if (ctor == null) {
            if (superName != null) {
                sb.append("    var __self = this;\n")
                sb.append("    if (typeof ").append(superParam).append(" === \"function\") {\n")
                sb.append("      var __ret = __njs_super_construct(").append(superParam).append(", this, new.target, arguments);\n")
                sb.append("      if (__ret && (typeof __ret === \"object\" || typeof __ret === \"function\")) __self = __ret;\n")
                sb.append("    }\n")
                if (preparedFields.isNotEmpty()) {
                    sb.append(buildInstanceFieldInitCode("__self"))
                }
                sb.append("    if (__self !== this) return __self;\n")
            } else if (preparedFields.isNotEmpty()) {
                sb.append(buildInstanceFieldInitCode("this"))
            }
        } else {
            if (superName != null) {
                sb.append("    var __self = this;\n")
            }
            val preCtorBody = preprocessInternal(ctor.body, depth + 1, session)
            val ctorBodyTransformed = if (superName != null) {
                replaceSuperCalls(
                    rewriteDerivedConstructorBody(preCtorBody, session),
                    superParam,
                    isConstructor = true,
                    isStatic = false,
                    receiverExpr = "__self",
                    session = session
                )
            } else {
                preCtorBody
            }
            if (superName != null &&
                !ctorBodyTransformed.contains("__njs_super_construct($superParam") &&
                !ctorBodyTransformed.contains("$superParam.call(this") &&
                !ctorBodyTransformed.contains("$superParam.apply(this")
            ) {
                sb.append("    __self = __njs_super_construct(").append(superParam).append(", __self, new.target, arguments);\n")
            }
            val instanceFieldInitCode = if (preparedFields.isNotEmpty()) {
                buildInstanceFieldInitCode(if (superName != null) "__self" else "this")
            } else {
                ""
            }
            if (instanceFieldInitCode.isNotEmpty()) {
                val superCallIdx = ctorBodyTransformed.indexOf("__njs_super_construct($superParam").takeIf { it >= 0 }
                    ?: ctorBodyTransformed.indexOf("$superParam.")
                if (superCallIdx >= 0) {
                    val semiAfterSuper = ctorBodyTransformed.indexOf(';', superCallIdx).let { if (it < 0) ctorBodyTransformed.length else it + 1 }
                    sb.append("    ").append(ctorBodyTransformed.substring(0, semiAfterSuper)).append("\n")
                    sb.append(instanceFieldInitCode)
                    sb.append("    ").append(ctorBodyTransformed.substring(semiAfterSuper)).append("\n")
                } else {
                    sb.append(instanceFieldInitCode)
                    sb.append("    ").append(ctorBodyTransformed).append("\n")
                }
            } else {
                sb.append("    ").append(ctorBodyTransformed).append("\n")
            }
            if (superName != null) {
                sb.append("    if (__self !== this) return __self;\n")
            }
        }
        sb.append("  }\n")
        if (superName != null) {
            sb.append("  if (").append(superParam).append(") {\n")
            sb.append("    ").append(effectiveName).append(".prototype = Object.create(").append(superParam).append(".prototype);\n")
            sb.append("    ").append(effectiveName).append(".prototype.constructor = ").append(effectiveName).append(";\n")
            sb.append("    if (Object.setPrototypeOf) Object.setPrototypeOf(").append(effectiveName).append(", ").append(superParam).append(");\n")
            sb.append("  }\n")
        }
        val accessorPairs = LinkedHashMap<Triple<Boolean, String, String?>, Pair<String?, Pair<String, String>?>>()
        for (m in members) {
            session.checkBudget()
            if (!m.isStatic && m.kind == "method" && m.name == "constructor") continue
            if (m.kind == "field") {
                if (m.isStatic) {
                    val initExpr = m.body.takeIf { it.isNotBlank() }?.let { preprocessInternal(it, depth + 1, session) } ?: "undefined"
                    if (m.computedKey != null) {
                        sb.append("  ").append(effectiveName).append("[").append(preprocessInternal(m.computedKey, depth + 1, session)).append("] = ").append(initExpr).append(";\n")
                    } else {
                        sb.append("  ").append(effectiveName).append(".").append(m.name).append(" = ").append(initExpr).append(";\n")
                    }
                }
                continue
            }
            val (cleanParams, prologue) = desugarParamsAndDefaults(m.params, depth + 1, session)
            val preMethodBody = preprocessInternal(m.body, depth + 1, session)
            val replacedBody = if (superName != null) {
                replaceSuperCalls(preMethodBody, superParam, isConstructor = false, isStatic = m.isStatic, session = session)
            } else {
                preMethodBody
            }
            val mBody = if (m.isAsync) {
                val prologueHasAwait = prologue.isNotEmpty() && containsAwaitKeyword(prologue)
                val outerPrologue = if (prologue.isNotEmpty() && !prologueHasAwait) prologue else ""
                val rawCpsInput = if (prologueHasAwait) prologue + replacedBody else replacedBody
                val argsVar = if (rawCpsInput.contains("arguments") && containsAwaitKeyword(rawCpsInput)) {
                    session.nextTemp("__asyncArgs")
                } else {
                    null
                }
                val cpsInput = if (argsVar != null) rewriteFreeArgumentsInAsyncBody(rawCpsInput, argsVar, session) else rawCpsInput
                val argsDecl = if (argsVar != null) "  var $argsVar = arguments;\n" else ""
                "try {\n" + outerPrologue + argsDecl + "  return Promise.resolve((function() {\n" +
                    desugarAsyncBodyToPromiseChain(cpsInput, depth + 1, session) +
                    "\n}).apply(this, arguments)); } catch (__asyncErr) { return Promise.reject(__asyncErr); }"
            } else {
                prologue + replacedBody
            }
            val fnKeyword = if (m.isGenerator) "function*" else "function"
            val targetObj = if (m.isStatic) effectiveName else "$effectiveName.prototype"
            when (m.kind) {
                "method" -> {
                    if (m.computedKey != null) {
                        sb.append("  ").append(targetObj).append("[").append(preprocessInternal(m.computedKey, depth + 1, session)).append("] = ").append(fnKeyword).append("(").append(cleanParams).append(") { ").append(mBody).append(" };\n")
                    } else {
                        sb.append("  ").append(targetObj).append(".").append(m.name).append(" = ").append(fnKeyword).append("(").append(cleanParams).append(") { ").append(mBody).append(" };\n")
                    }
                }
                "get", "set" -> {
                    val key = Triple(m.isStatic, m.name, m.computedKey)
                    val prev = accessorPairs[key]
                    if (m.kind == "get") {
                        accessorPairs[key] = mBody to prev?.second
                    } else {
                        accessorPairs[key] = prev?.first to (cleanParams to mBody)
                    }
                }
            }
        }
        for ((key, accessors) in accessorPairs) {
            session.checkBudget()
            val (isStatic, name, computedKey) = key
            val targetObj = if (isStatic) effectiveName else "$effectiveName.prototype"
            val propKeyExpr = if (computedKey != null) preprocessInternal(computedKey, depth + 1, session) else "\"$name\""
            val descParts = ArrayList<String>(3)
            accessors.first?.let { gBody -> descParts.add("get: function() { $gBody }") }
            accessors.second?.let { (sParams, sBody) -> descParts.add("set: function($sParams) { $sBody }") }
            descParts.add("configurable: true")
            sb.append("  Object.defineProperty(").append(targetObj).append(", ").append(propKeyExpr).append(", { ")
                .append(descParts.joinToString(", ")).append(" });\n")
        }
        sb.append("  return ").append(effectiveName).append(";\n")
        val superExpr = superName?.let { preprocessInternal(it, depth + 1, session) } ?: "null"
        sb.append("})(").append(superExpr).append(")")
        if (isStatement) sb.append(";") else sb.append(")")
        return sb.toString() to (bodyClose + 1).coerceAtMost(src.length)
    }

    private data class ClassMemberSpec(
        val name: String,
        val computedKey: String?,
        val kind: String,
        val isStatic: Boolean,
        val params: String,
        val body: String,
        val isAsync: Boolean = false,
        val isGenerator: Boolean = false
    )

    private fun parseClassMembers(body: String, session: PreprocessSession): List<ClassMemberSpec> {
        val list = ArrayList<ClassMemberSpec>()
        var i = 0
        while (i < body.length) {
            session.checkBudget()
            i = skipWs(body, i)
            if (i >= body.length) break
            if (body[i] == ';') { i++; continue }
            var isStatic = false
            if (matchesKeywordAt(body, i, "static")) {
                val afterStatic = skipWs(body, i + 6)
                if (afterStatic < body.length && body[afterStatic] !in charArrayOf('(', '=', ';', '}')) {
                    isStatic = true
                    i = afterStatic
                }
            }
            var kind = "method"
            var isAsync = false
            var isGenerator = false
            if (matchesKeywordAt(body, i, "get")) {
                val afterGet = skipWs(body, i + 3)
                if (afterGet < body.length && body[afterGet] !in charArrayOf('(', '=', ';', '}')) {
                    kind = "get"
                    i = afterGet
                }
            } else if (matchesKeywordAt(body, i, "set")) {
                val afterSet = skipWs(body, i + 3)
                if (afterSet < body.length && body[afterSet] !in charArrayOf('(', '=', ';', '}')) {
                    kind = "set"
                    i = afterSet
                }
            } else if (matchesKeywordAt(body, i, "async")) {
                val afterAsync = skipWs(body, i + 5)
                if (afterAsync < body.length && body[afterAsync] !in charArrayOf('(', '=', ';', '}')) {
                    isAsync = true
                    i = afterAsync
                }
            }
            if (kind == "method" && i < body.length && body[i] == '*') {
                isGenerator = true
                i = skipWs(body, i + 1)
            }
            var computedKey: String? = null
            var name = ""
            if (i < body.length && body[i] == '[') {
                val closeB = findMatchingBracketInJs(body, i, session)
                computedKey = body.substring(i + 1, closeB)
                val afterBracket = (closeB + 1).coerceAtMost(body.length)
                i = skipWs(body, afterBracket)
                if (i >= body.length || (body[i] != '(' && body[i] != '=')) {
                    if ((afterBracket until i).any { body[it] == '\n' || body[it] == '\r' }) {
                        i = afterBracket
                    }
                }
            } else {
                val nStart = i
                while (i < body.length && isIdentPart(body[i])) i++
                name = body.substring(nStart, i)
                val afterName = i
                i = skipWs(body, i)
                if (i >= body.length || (body[i] != '(' && body[i] != '=')) {
                    if ((afterName until i).any { body[it] == '\n' || body[it] == '\r' }) {
                        i = afterName
                    }
                }
            }
            if (i >= body.length || body[i] != '(') {
                // Class field declaration: e.g. count = 0; or __priv_Foo_count = 0; or name;
                var initExpr = ""
                if (i < body.length && body[i] == '=') {
                    i++
                    val initStart = i
                    var pDepth = 0
                    var bDepth = 0
                    var cDepth = 0
                    while (i < body.length) {
                        session.checkBudget()
                        val fc = body[i]
                        if (fc == '\'' || fc == '"') { i = scanQuotedString(body, i, fc, session = session); continue }
                        if (fc == '`') { i = scanTemplateLiteralEnd(body, i, session); continue }
                        when (fc) {
                            '(' -> pDepth++
                            ')' -> if (pDepth > 0) pDepth--
                            '[' -> bDepth++
                            ']' -> if (bDepth > 0) bDepth--
                            '{' -> cDepth++
                            '}' -> if (cDepth > 0) cDepth--
                            ';', '\n' -> if (pDepth == 0 && bDepth == 0 && cDepth == 0) break
                        }
                        i++
                    }
                    initExpr = body.substring(initStart, i).trim()
                } else {
                    while (i < body.length && body[i] != ';' && body[i] != '\n') {
                        session.checkBudget()
                        i++
                    }
                }
                if (name.isNotEmpty() || computedKey != null) {
                    list.add(ClassMemberSpec(name, computedKey, "field", isStatic, "", initExpr))
                }
                if (i < body.length && (body[i] == ';' || body[i] == '\n')) i++
                continue
            }
            val closeP = findMatchingParenInJs(body, i, session)
            val params = body.substring(i + 1, closeP)
            i = skipWs(body, (closeP + 1).coerceAtMost(body.length))
            if (i >= body.length || body[i] != '{') break
            val closeBody = findMatchingBraceInJs(body, i, session)
            val mBody = body.substring(i + 1, closeBody)
            list.add(ClassMemberSpec(name, computedKey, kind, isStatic, params, mBody, isAsync, isGenerator))
            i = (closeBody + 1).coerceAtMost(body.length)
        }
        return list
    }

    private fun appendSuperCallArgs(
        sb: StringBuilder,
        calleePrefix: String,
        rawArgs: String,
        receiverExpr: String = "this"
    ) {
        val args = rawArgs.trim()
        val parts = if (args.isEmpty()) emptyList() else splitTopLevelArgs(args)
        if (parts.size == 1 && parts[0].trim().startsWith("...")) {
            val spreadExpr = parts[0].trim().removePrefix("...").trim()
            sb.append(calleePrefix).append(".apply(").append(receiverExpr).append(", ").append(spreadExpr).append(")")
        } else {
            sb.append(calleePrefix).append(".call(").append(receiverExpr).append(if (args.isNotEmpty()) ", $args" else "").append(")")
        }
    }

    /**
     * Rewrites derived constructor bodies so `this` references and top-level bare `return`
     * statements adopt the object returned by `super(...)` via `__self`, while leaving nested
     * `function`/`class` scopes intact and preserving arrow lexical binding.
     */
    private fun rewriteDerivedConstructorBody(body: String, session: PreprocessSession): String {
        val sb = StringBuilder(body.length)
        var i = 0
        var lastSigChar = '\u0000'
        var lastIdent = ""
        var braceDepth = 0
        var pendingArrowBody = false
        val arrowBraceDepths = ArrayList<Int>()
        while (i < body.length) {
            session.checkBudget()
            val c = body[i]
            if (c == '\'' || c == '"') {
                val end = scanQuotedString(body, i, c, session = session)
                sb.append(body, i, end)
                i = end
                lastSigChar = c
                lastIdent = ""
                pendingArrowBody = false
                continue
            }
            if (c == '`') {
                val end = scanTemplateLiteralEnd(body, i, session)
                sb.append(body, i, end)
                i = end
                lastSigChar = '`'
                lastIdent = ""
                pendingArrowBody = false
                continue
            }
            if (c == '/' && i + 1 < body.length && body[i + 1] == '/') {
                val nl = body.indexOf('\n', i + 2)
                val end = if (nl < 0) body.length else nl + 1
                sb.append(body, i, end)
                i = end
                continue
            }
            if (c == '/' && i + 1 < body.length && body[i + 1] == '*') {
                val close = body.indexOf("*/", i + 2)
                val end = if (close < 0) body.length else close + 2
                sb.append(body, i, end)
                i = end
                continue
            }
            if (c == '/' && canStartRegexLiteral(lastSigChar, lastIdent)) {
                val end = scanRegexLiteralEnd(body, i)
                sb.append(body, i, end)
                i = end
                lastSigChar = '/'
                lastIdent = ""
                pendingArrowBody = false
                continue
            }
            if (c == '=' && i + 1 < body.length && body[i + 1] == '>') {
                val nextOpen = skipWsAndComments(body, i + 2)
                pendingArrowBody = nextOpen < body.length && body[nextOpen] == '{'
                sb.append("=>")
                i += 2
                lastSigChar = '>'
                lastIdent = ""
                continue
            }
            if (c == '{') {
                braceDepth++
                if (pendingArrowBody) {
                    arrowBraceDepths.add(braceDepth)
                    pendingArrowBody = false
                }
                sb.append(c)
                i++
                lastSigChar = '{'
                lastIdent = ""
                continue
            }
            if (c == '}') {
                if (arrowBraceDepths.isNotEmpty() && arrowBraceDepths.last() == braceDepth) {
                    arrowBraceDepths.removeAt(arrowBraceDepths.lastIndex)
                }
                if (braceDepth > 0) braceDepth--
                pendingArrowBody = false
                sb.append(c)
                i++
                lastSigChar = '}'
                lastIdent = ""
                continue
            }
            if (isIdentPart(c)) {
                var endId = i + 1
                while (endId < body.length && isIdentPart(body[endId])) endId++
                val ident = body.substring(i, endId)
                pendingArrowBody = false
                if (!c.isDigit() && lastSigChar != '.') {
                    val afterIdent = skipWsAndComments(body, endId)
                    val isObjKey = afterIdent < body.length && body[afterIdent] == ':' &&
                        (lastSigChar == '{' || lastSigChar == ',')
                    if (!isObjKey) {
                        if (ident == "function") {
                            var k = afterIdent
                            if (k < body.length && body[k] == '*') k = skipWsAndComments(body, k + 1)
                            if (k < body.length && isIdentPart(body[k]) && !body[k].isDigit()) {
                                while (k < body.length && isIdentPart(body[k])) k++
                                k = skipWsAndComments(body, k)
                            }
                            if (k < body.length && body[k] == '(') {
                                val closeP = findMatchingParenInJs(body, k)
                                val bodyOpen = skipWsAndComments(body, closeP + 1)
                                if (bodyOpen < body.length && body[bodyOpen] == '{') {
                                    val bodyClose = findMatchingBraceInJs(body, bodyOpen)
                                    val copyEnd = (bodyClose + 1).coerceAtMost(body.length)
                                    sb.append(body, i, copyEnd)
                                    i = copyEnd
                                    lastSigChar = '}'
                                    lastIdent = ""
                                    continue
                                }
                            }
                        } else if (ident == "class") {
                            val openBrace = findClassBodyOpenBrace(body, endId)
                            if (openBrace >= 0) {
                                val bodyClose = findMatchingBraceInJs(body, openBrace)
                                val copyEnd = (bodyClose + 1).coerceAtMost(body.length)
                                sb.append("class")
                                sb.append(rewriteDerivedConstructorBody(body.substring(endId, openBrace), session))
                                sb.append(body, openBrace, copyEnd)
                                i = copyEnd
                                lastSigChar = '}'
                                lastIdent = ""
                                continue
                            }
                        } else if (ident == "this") {
                            sb.append("__self")
                            i = endId
                            lastSigChar = 'f'
                            lastIdent = ident
                            continue
                        } else if (ident == "return" && arrowBraceDepths.isEmpty()) {
                            val hasLineBreak = (endId until afterIdent).any { body[it] == '\n' || body[it] == '\r' }
                            val nextCh = body.getOrNull(afterIdent)
                            if (afterIdent >= body.length || hasLineBreak || nextCh == ';' || nextCh == '}') {
                                sb.append(if (nextCh == ';') "return __self" else "return __self;")
                                i = endId
                                lastSigChar = ';'
                                lastIdent = ""
                                continue
                            }
                        }
                    }
                }
                sb.append(ident)
                lastSigChar = ident.last()
                lastIdent = ident
                i = endId
                continue
            }
            if (!c.isWhitespace()) {
                pendingArrowBody = false
                lastSigChar = c
                lastIdent = ""
            }
            sb.append(c)
            i++
        }
        return sb.toString()
    }

    private fun replaceSuperCalls(
        body: String,
        superVar: String,
        isConstructor: Boolean,
        isStatic: Boolean = false,
        receiverExpr: String = "this",
        session: PreprocessSession? = null
    ): String {
        val sb = StringBuilder(body.length)
        val superTarget = if (isStatic) superVar else "$superVar.prototype"
        var i = 0
        while (i < body.length) {
            session?.checkBudget()
            val c = body[i]
            if (c == '\'' || c == '"') {
                val end = scanQuotedString(body, i, c, session = session)
                sb.append(body, i, end)
                i = end
                continue
            }
            if (c == '/' && i + 1 < body.length && body[i + 1] == '/') {
                val nl = body.indexOf('\n', i + 2)
                val end = if (nl < 0) body.length else nl + 1
                sb.append(body, i, end)
                i = end
                continue
            }
            if (c == '/' && i + 1 < body.length && body[i + 1] == '*') {
                val close = body.indexOf("*/", i + 2)
                val end = if (close < 0) body.length else close + 2
                sb.append(body, i, end)
                i = end
                continue
            }
            if (body.startsWith("super", i) && (i == 0 || !isIdentPart(body[i - 1])) &&
                (i + 5 >= body.length || !isIdentPart(body[i + 5]))
            ) {
                var prevIdx = i - 1
                while (prevIdx >= 0 && body[prevIdx].isWhitespace()) prevIdx--
                val precededByDot = prevIdx >= 0 && body[prevIdx] == '.'
                if (!precededByDot) {
                    var j = skipWsAndComments(body, i + 5)
                    if (isConstructor && j < body.length && body[j] == '(') {
                        val closeP = findMatchingParenInJs(body, j, session)
                        val innerArgs = replaceSuperCalls(
                            body.substring(j + 1, closeP).trim(),
                            superVar,
                            isConstructor = false,
                            isStatic = false,
                            receiverExpr = receiverExpr,
                            session = session
                        )
                        if (receiverExpr == "this") {
                            sb.append("__njs_super_construct(").append(superVar).append(", this, new.target, [").append(innerArgs).append("])")
                        } else {
                            sb.append("(").append(receiverExpr).append(" = __njs_super_construct(")
                                .append(superVar).append(", ").append(receiverExpr).append(", new.target, [").append(innerArgs).append("]))")
                        }
                        i = (closeP + 1).coerceAtMost(body.length)
                        continue
                    } else if (j < body.length && body[j] == '.') {
                        j = skipWsAndComments(body, j + 1)
                        val mStart = j
                        while (j < body.length && isIdentPart(body[j])) j++
                        val mName = body.substring(mStart, j)
                        if (mName.isNotEmpty()) {
                            val callStart = skipWsAndComments(body, j)
                            if (callStart < body.length && body[callStart] == '(') {
                                val closeP = findMatchingParenInJs(body, callStart)
                                appendSuperCallArgs(sb, "$superTarget.$mName", body.substring(callStart + 1, closeP), receiverExpr)
                                i = (closeP + 1).coerceAtMost(body.length)
                                continue
                            } else {
                                sb.append(superTarget).append(".").append(mName)
                                i = j
                                continue
                            }
                        }
                    } else if (j < body.length && body[j] == '[') {
                        val closeB = findMatchingBracketInJs(body, j)
                        val keyExpr = body.substring(j + 1, closeB).trim()
                        val callStart = skipWsAndComments(body, closeB + 1)
                        if (callStart < body.length && body[callStart] == '(') {
                            val closeP = findMatchingParenInJs(body, callStart)
                            appendSuperCallArgs(sb, "($superTarget)[$keyExpr]", body.substring(callStart + 1, closeP), receiverExpr)
                            i = (closeP + 1).coerceAtMost(body.length)
                            continue
                        } else {
                            sb.append("(").append(superTarget).append(")[").append(keyExpr).append("]")
                            i = (closeB + 1).coerceAtMost(body.length)
                            continue
                        }
                    }
                }
            }
            sb.append(c)
            i++
        }
        return sb.toString()
    }

    private fun paramsNeedDesugaring(rawParams: String): Boolean =
        rawParams.contains('=') || rawParams.contains("...") || rawParams.contains('{') || rawParams.contains('[')

    private fun probeArrowParamListClose(src: String, openParenIdx: Int, session: PreprocessSession? = null): Int {
        val len = src.length
        val maxLimit = (openParenIdx + 1025).coerceAtMost(len)
        var i = openParenIdx + 1
        var parenDepth = 1
        var braceDepth = 0
        var bracketDepth = 0
        var hasDesugarChar = false
        var lastSigChar = '('
        var lastIdent = ""
        var inTemplate = false
        var templateBraceStack: ArrayList<Int>? = null

        while (i < len) {
            session?.checkBudget()
            if (i - openParenIdx > 1024) return -1
            val c = src[i]
            if (inTemplate) {
                if (c == '\\') {
                    i += 2
                    continue
                }
                if (c == '$' && i + 1 < len && src[i + 1] == '{') {
                    (templateBraceStack ?: ArrayList<Int>().also { templateBraceStack = it }).add(braceDepth)
                    braceDepth++
                    inTemplate = false
                    lastSigChar = '{'
                    lastIdent = ""
                    i += 2
                    continue
                }
                if (c == '`') {
                    inTemplate = false
                    lastSigChar = '"'
                    lastIdent = ""
                    i++
                    continue
                }
                i++
                continue
            }

            if (c == '\'' || c == '"') {
                i = scanQuotedString(src, i, c, maxLimit)
                if (i - openParenIdx > 1024) return -1
                lastSigChar = c
                lastIdent = ""
                continue
            }
            if (c == '`') {
                inTemplate = true
                i++
                continue
            }
            if (c == '/' && i + 1 < len && src[i + 1] == '/') {
                val nl = src.indexOf('\n', i + 2)
                i = if (nl < 0) len else nl
                if (i - openParenIdx > 1024) return -1
                continue
            }
            if (c == '/' && i + 1 < len && src[i + 1] == '*') {
                val end = src.indexOf("*/", i + 2)
                i = if (end < 0) len else end + 2
                if (i - openParenIdx > 1024) return -1
                continue
            }
            if (c == '/' && canStartRegexLiteral(lastSigChar, lastIdent)) {
                i = scanRegexLiteralEnd(src, i)
                if (i - openParenIdx > 1024) return -1
                lastSigChar = '/'
                lastIdent = ""
                continue
            }

            when (c) {
                '(' -> parenDepth++
                ')' -> {
                    parenDepth--
                    if (parenDepth == 0) {
                        return if (hasDesugarChar) i else -1
                    }
                    if (parenDepth < 0) return -1
                }
                '{' -> {
                    braceDepth++
                    hasDesugarChar = true
                }
                '}' -> {
                    val stack = templateBraceStack
                    if (stack != null && stack.isNotEmpty() && braceDepth - 1 == stack.last()) {
                        stack.removeAt(stack.lastIndex)
                        braceDepth--
                        inTemplate = true
                        i++
                        continue
                    }
                    if (braceDepth > 0) braceDepth-- else return -1
                }
                '[' -> {
                    bracketDepth++
                    hasDesugarChar = true
                }
                ']' -> if (bracketDepth > 0) bracketDepth-- else return -1
                '=' -> hasDesugarChar = true
                ';' -> if (braceDepth == 0) return -1
                '.' -> if (i + 2 < len && src[i + 1] == '.' && src[i + 2] == '.') {
                    hasDesugarChar = true
                }
            }

            if (isIdentPart(c)) {
                var endId = i + 1
                while (endId < len && isIdentPart(src[endId])) endId++
                if (endId - openParenIdx > 1024) return -1
                val ident = src.substring(i, endId)
                if (braceDepth == 0 && bracketDepth == 0 && parenDepth == 1 && lastSigChar != '.' &&
                    ident in ARROW_ABORT_KEYWORDS
                ) {
                    return -1
                }
                lastIdent = ident
                lastSigChar = src[endId - 1]
                i = endId
                continue
            }
            if (!c.isWhitespace()) {
                lastSigChar = c
                lastIdent = ""
            }
            i++
        }
        return -1
    }

    private fun tryTransformArrow(src: String, startIdx: Int, depth: Int, session: PreprocessSession): Pair<String, Int>? {
        session.checkBudget()
        val closeP = probeArrowParamListClose(src, startIdx, session)
        if (closeP < 0 || closeP >= src.length) return null
        val afterP = skipWsAndComments(src, closeP + 1)
        if (!src.startsWith("=>", afterP)) return null
        val rawParams = src.substring(startIdx + 1, closeP)

        val bodyStart = skipWsAndComments(src, afterP + 2)
        val bodyText: String
        val endIdx: Int
        if (bodyStart < src.length && src[bodyStart] == '{') {
            val bodyClose = findMatchingBraceInJs(src, bodyStart, session)
            bodyText = preprocessInternal(src.substring(bodyStart + 1, bodyClose), depth + 1, session)
            endIdx = (bodyClose + 1).coerceAtMost(src.length)
        } else {
            val exprEnd = findArrowExprEnd(src, bodyStart, session)
            bodyText = "return " + preprocessInternal(src.substring(bodyStart, exprEnd).trim(), depth + 1, session) + ";"
            endIdx = exprEnd
        }

        val (cleanParams, prologue) = desugarParamsAndDefaults(rawParams, depth, session)
        val transformed = buildString {
            append("(function(").append(cleanParams).append(") {\n")
            if (prologue.isNotEmpty()) append(prologue)
            append(bodyText).append('\n')
            append("}).bind(this)")
        }
        return transformed to endIdx
    }

    private fun tryTransformFunctionDefaults(src: String, startIdx: Int, depth: Int, session: PreprocessSession): Pair<String, Int>? {
        session.checkBudget()
        var i = startIdx + 8
        i = skipWs(src, i)
        var isGenerator = false
        if (i < src.length && src[i] == '*') {
            isGenerator = true
            i = skipWs(src, i + 1)
        }
        val nStart = i
        while (i < src.length && isIdentPart(src[i])) {
            session.checkBudget()
            i++
        }
        val fnName = src.substring(nStart, i)
        i = skipWs(src, i)
        if (i >= src.length || src[i] != '(') return null
        val closeP = findMatchingParenInJs(src, i, session)
        val rawParams = src.substring(i + 1, closeP)
        if (!paramsNeedDesugaring(rawParams)) return null
        val next = skipWs(src, (closeP + 1).coerceAtMost(src.length))
        if (next >= src.length || src[next] != '{') return null
        val bodyClose = findMatchingBraceInJs(src, next, session)
        val rawBody = src.substring(next + 1, bodyClose)

        val (cleanParams, prologue) = desugarParamsAndDefaults(rawParams, depth, session)
        val transformed = buildString {
            append(if (isGenerator) "function*" else "function")
            if (fnName.isNotEmpty()) append(' ').append(fnName)
            append('(').append(cleanParams).append(") {\n")
            if (prologue.isNotEmpty()) append(prologue)
            append(preprocessInternal(rawBody, depth + 1, session)).append('\n')
            append('}')
        }
        return transformed to (bodyClose + 1).coerceAtMost(src.length)
    }

    private fun desugarParamsAndDefaults(rawParams: String, depth: Int, session: PreprocessSession): Pair<String, String> {
        if (rawParams.isBlank()) return "" to ""
        val parts = splitTopLevelArgs(rawParams, session)
        val cleanNames = ArrayList<String>()
        val prologue = StringBuilder()
        parts.forEachIndexed { idx, part ->
            session.checkBudget()
            val p = part.trim()
            if (p.isEmpty()) return@forEachIndexed
            if (p.startsWith("...")) {
                val restPattern = p.substring(3).trim()
                if (restPattern.startsWith("{") || restPattern.startsWith("[")) {
                    val tmp = session.nextTemp("__rest")
                    prologue.append("  var ").append(tmp)
                        .append(" = Array.prototype.slice.call(arguments, ").append(idx).append(");\n")
                    appendDesugaredParamBinding(prologue, restPattern, tmp, depth, session)
                } else {
                    prologue.append("  var ").append(restPattern)
                        .append(" = Array.prototype.slice.call(arguments, ").append(idx).append(");\n")
                }
            } else {
                val eq = findTopLevelAssignEq(p)
                val pPattern = (if (eq >= 0) p.substring(0, eq) else p).trim()
                val defVal = if (eq >= 0) preprocessInternal(p.substring(eq + 1).trim(), depth + 1, session) else null
                if (pPattern.startsWith("{") || pPattern.startsWith("[")) {
                    val tmp = session.nextTemp("__param")
                    cleanNames.add(tmp)
                    if (defVal != null) {
                        prologue.append("  if (").append(tmp).append(" === undefined) { ")
                            .append(tmp).append(" = ").append(defVal).append("; }\n")
                    }
                    appendDesugaredParamBinding(prologue, pPattern, tmp, depth, session)
                } else if (defVal != null) {
                    cleanNames.add(pPattern)
                    prologue.append("  if (").append(pPattern).append(" === undefined) { ")
                        .append(pPattern).append(" = ").append(defVal).append("; }\n")
                } else {
                    cleanNames.add(pPattern)
                }
            }
        }
        return cleanNames.joinToString(", ") to prologue.toString()
    }

    private fun appendDesugaredParamBinding(
        out: StringBuilder,
        pattern: String,
        tmpVar: String,
        depth: Int,
        session: PreprocessSession
    ) {
        val isArray = pattern.startsWith("[")
        val closeIdx = if (isArray) findMatchingBracketInJs(pattern, 0) else findMatchingBraceInJs(pattern, 0)
        val frags = ArrayList<String>()
        if (closeIdx == pattern.length - 1 &&
            appendDestructuringFragments(frags, isArray, pattern.substring(1, closeIdx), tmpVar, depth, session, patternDepth = 0) &&
            frags.isNotEmpty()
        ) {
            out.append("  let ").append(frags.joinToString(", ")).append(";\n")
        } else {
            out.append("  let ").append(pattern).append(" = ").append(tmpVar).append(";\n")
        }
    }

    private fun tryTransformAsync(
        src: String,
        startIdx: Int,
        lastSigChar: Char,
        depth: Int,
        session: PreprocessSession
    ): Pair<String, Int>? {
        session.checkBudget()
        var i = skipWs(src, startIdx + 5)
        val hasLineBreakAfterAsync = (startIdx + 5 until i).any { src[it] == '\n' || src[it] == '\r' }
        val canBeObjectMethod = !hasLineBreakAfterAsync && (lastSigChar == '{' || lastSigChar == ',')
        var fnName = ""
        val rawParams: String
        val bodyText: String
        val endIdx: Int
        var isArrow = false
        var isObjectMethod = false
        var methodPrefix = ""

        if (src.startsWith("function", i) && (i + 8 < src.length && (src[i + 8].isWhitespace() || src[i + 8] == '('))) {
            i = skipWs(src, i + 8)
            val nStart = i
            while (i < src.length && isIdentPart(src[i])) {
                session.checkBudget()
                i++
            }
            fnName = src.substring(nStart, i)
            i = skipWs(src, i)
            if (i >= src.length || src[i] != '(') return null
            val closeP = findMatchingParenInJs(src, i, session)
            rawParams = src.substring(i + 1, closeP)
            val bodyStart = skipWs(src, (closeP + 1).coerceAtMost(src.length))
            if (bodyStart >= src.length || src[bodyStart] != '{') return null
            val bodyClose = findMatchingBraceInJs(src, bodyStart, session)
            bodyText = src.substring(bodyStart + 1, bodyClose)
            endIdx = (bodyClose + 1).coerceAtMost(src.length)
        } else if (i < src.length && src[i] == '(') {
            isArrow = true
            val closeP = findMatchingParenInJs(src, i, session)
            rawParams = src.substring(i + 1, closeP)
            var j = skipWs(src, (closeP + 1).coerceAtMost(src.length))
            if (!src.startsWith("=>", j)) return null
            j = skipWs(src, j + 2)
            if (j < src.length && src[j] == '{') {
                val bodyClose = findMatchingBraceInJs(src, j, session)
                bodyText = src.substring(j + 1, bodyClose)
                endIdx = (bodyClose + 1).coerceAtMost(src.length)
            } else {
                val exprEnd = findArrowExprEnd(src, j, session)
                bodyText = "return " + src.substring(j, exprEnd).trim() + ";"
                endIdx = exprEnd
            }
        } else if (canBeObjectMethod && i < src.length && src[i] == '[') {
            val closeB = findMatchingBracketInJs(src, i, session)
            val keyExpr = src.substring(i + 1, closeB)
            val j = skipWs(src, (closeB + 1).coerceAtMost(src.length))
            if (j >= src.length || src[j] != '(') return null
            val closeP = findMatchingParenInJs(src, j, session)
            rawParams = src.substring(j + 1, closeP)
            val bodyStart = skipWs(src, (closeP + 1).coerceAtMost(src.length))
            if (bodyStart >= src.length || src[bodyStart] != '{') return null
            val bodyClose = findMatchingBraceInJs(src, bodyStart, session)
            bodyText = src.substring(bodyStart + 1, bodyClose)
            endIdx = (bodyClose + 1).coerceAtMost(src.length)
            isObjectMethod = true
            methodPrefix = "[${preprocessInternal(keyExpr, depth + 1, session)}]: "
        } else if (i < src.length && isIdentPart(src[i])) {
            var pEnd = i
            while (pEnd < src.length && isIdentPart(src[pEnd])) {
                session.checkBudget()
                pEnd++
            }
            val ident = src.substring(i, pEnd)
            var j = skipWs(src, pEnd)
            if (src.startsWith("=>", j)) {
                isArrow = true
                rawParams = ident
                j = skipWs(src, j + 2)
                if (j < src.length && src[j] == '{') {
                    val bodyClose = findMatchingBraceInJs(src, j, session)
                    bodyText = src.substring(j + 1, bodyClose)
                    endIdx = (bodyClose + 1).coerceAtMost(src.length)
                } else {
                    val exprEnd = findArrowExprEnd(src, j, session)
                    bodyText = "return " + src.substring(j, exprEnd).trim() + ";"
                    endIdx = exprEnd
                }
            } else if (canBeObjectMethod && j < src.length && src[j] == '(') {
                val closeP = findMatchingParenInJs(src, j, session)
                rawParams = src.substring(j + 1, closeP)
                val bodyStart = skipWs(src, (closeP + 1).coerceAtMost(src.length))
                if (bodyStart >= src.length || src[bodyStart] != '{') return null
                val bodyClose = findMatchingBraceInJs(src, bodyStart, session)
                bodyText = src.substring(bodyStart + 1, bodyClose)
                endIdx = (bodyClose + 1).coerceAtMost(src.length)
                isObjectMethod = true
                methodPrefix = "$ident: "
            } else {
                return null
            }
        } else {
            return null
        }

        val (cleanParams, prologue) = desugarParamsAndDefaults(rawParams, depth, session)
        val preprocessedBody = preprocessInternal(bodyText, depth + 1, session)
        val prologueHasAwait = prologue.isNotEmpty() && containsAwaitKeyword(prologue)
        val outerPrologue = if (prologue.isNotEmpty() && !prologueHasAwait) prologue else ""
        val rawCpsInput = if (prologueHasAwait) prologue + preprocessedBody else preprocessedBody
        val argsVar = if (!isArrow && rawCpsInput.contains("arguments") && containsAwaitKeyword(rawCpsInput)) {
            session.nextTemp("__asyncArgs")
        } else {
            null
        }
        val cpsInput = if (argsVar != null) rewriteFreeArgumentsInAsyncBody(rawCpsInput, argsVar, session) else rawCpsInput
        val paramNames = cleanParams
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        val (hoistedVars, cpsSource) = if (containsAwaitKeyword(cpsInput)) {
            hoistVarsInAsyncFunctionBody(cpsInput, paramNames, session)
        } else {
            emptyList<String>() to cpsInput
        }
        val cpsBody = desugarAsyncBodyToPromiseChain(cpsSource, depth + 1, session)
        val out = buildString {
            if (isArrow) append('(')
            if (isObjectMethod) append(methodPrefix)
            append("function")
            if (fnName.isNotEmpty()) append(' ').append(fnName)
            append('(').append(cleanParams).append(") {\n")
            append("  try {\n")
            if (outerPrologue.isNotEmpty()) append(outerPrologue)
            if (hoistedVars.isNotEmpty()) append("    var ").append(hoistedVars.joinToString(", ")).append(";\n")
            if (argsVar != null) append("    var ").append(argsVar).append(" = arguments;\n")
            append("    return Promise.resolve((function() {\n")
            append(cpsBody).append('\n')
            append("    }).apply(this, arguments));\n")
            append("  } catch (__asyncErr) {\n")
            append("    return Promise.reject(__asyncErr);\n")
            append("  }\n")
            append('}')
            if (isArrow) append(").bind(this)")
        }
        return out to endIdx
    }

    private fun isJsIdentStart(c: Char): Boolean =
        c in 'a'..'z' || c in 'A'..'Z' || c == '_' || c == '$'

    private fun hoistVarsInAsyncFunctionBody(
        body: String,
        paramNames: Set<String>,
        session: PreprocessSession
    ): Pair<List<String>, String> {
        val hoisted = LinkedHashSet<String>()
        val sb = StringBuilder(body.length)
        var i = 0
        var lastSigChar = ';'
        var lastIdent = ""
        while (i < body.length) {
            session.checkBudget()
            val c = body[i]
            if (c == '\'' || c == '"') {
                val end = scanQuotedString(body, i, c, session = session)
                sb.append(body, i, end)
                i = end; lastSigChar = c; lastIdent = ""; continue
            }
            if (c == '`') {
                val end = scanTemplateLiteralEnd(body, i, session)
                sb.append(body, i, end)
                i = end; lastSigChar = '`'; lastIdent = ""; continue
            }
            if (c == '/' && i + 1 < body.length && body[i + 1] == '/') {
                val end = body.indexOf('\n', i + 2).let { if (it < 0) body.length else it }
                sb.append(body, i, end)
                i = end; continue
            }
            if (c == '/' && i + 1 < body.length && body[i + 1] == '*') {
                val end = body.indexOf("*/", i + 2).let { if (it < 0) body.length else it + 2 }
                sb.append(body, i, end)
                i = end; continue
            }
            if (c == '/' && canStartRegexLiteral(lastSigChar, lastIdent)) {
                val end = scanRegexLiteralEnd(body, i, session)
                sb.append(body, i, end)
                i = end; lastSigChar = '/'; lastIdent = ""; continue
            }
            if (c == '=' && i + 1 < body.length && body[i + 1] == '>') {
                val bodyStart = skipWsAndComments(body, i + 2)
                if (bodyStart < body.length && body[bodyStart] == '{') {
                    val end = (findMatchingBraceInJs(body, bodyStart, session) + 1).coerceAtMost(body.length)
                    sb.append(body, i, end)
                    i = end; lastSigChar = '}'; lastIdent = ""; continue
                }
            }
            val nestedEnd = skipNestedScopeInAsyncScan(body, i, lastSigChar)
            if (nestedEnd > i) {
                sb.append(body, i, nestedEnd)
                i = nestedEnd; lastSigChar = ';'; lastIdent = ""; continue
            }
            if (matchesKeywordAt(body, i, "var") && lastSigChar != '.') {
                val afterVar = skipWsAndComments(body, i + 3)
                if (afterVar < body.length && isJsIdentStart(body[afterVar])) {
                    var firstIdEnd = afterVar + 1
                    while (firstIdEnd < body.length && isIdentPart(body[firstIdEnd])) firstIdEnd++
                    val afterFirstId = skipWsAndComments(body, firstIdEnd)
                    if (afterFirstId >= body.length || body[afterFirstId] != ':') {
                        collectVarStatementNames(body, afterVar, session, hoisted, paramNames)
                        if (sb.isNotEmpty() && isIdentPart(sb[sb.length - 1])) {
                            sb.append(' ')
                        }
                        i = afterVar
                        lastIdent = ""
                        continue
                    }
                }
            }
            if (isIdentPart(c)) {
                var end = i + 1
                while (end < body.length && isIdentPart(body[end])) end++
                sb.append(body, i, end)
                lastIdent = body.substring(i, end)
                lastSigChar = body[end - 1]
                i = end; continue
            }
            sb.append(c)
            if (!c.isWhitespace()) { lastSigChar = c; lastIdent = "" }
            i++
        }
        return hoisted.toList() to sb.toString()
    }

    private fun collectVarStatementNames(
        body: String,
        startIdx: Int,
        session: PreprocessSession,
        hoisted: MutableSet<String>,
        paramNames: Set<String>
    ) {
        var pos = startIdx
        while (pos < body.length) {
            session.checkBudget()
            pos = skipWsAndComments(body, pos)
            if (pos >= body.length || !isJsIdentStart(body[pos])) break
            var idEnd = pos + 1
            while (idEnd < body.length && isIdentPart(body[idEnd])) idEnd++
            val ident = body.substring(pos, idEnd)
            if (ident !in paramNames) {
                hoisted.add(ident)
            }
            pos = skipWsAndComments(body, idEnd)
            if (pos >= body.length) break
            if (body[pos] == '=') {
                pos++
                var paren = 0
                var bracket = 0
                var brace = 0
                var exprLastSig = '='
                var exprLastIdent = ""
                while (pos < body.length) {
                    session.checkBudget()
                    val ch = body[pos]
                    if (ch == '\'' || ch == '"') {
                        pos = scanQuotedString(body, pos, ch, session = session)
                        exprLastSig = ch; exprLastIdent = ""; continue
                    }
                    if (ch == '`') {
                        pos = scanTemplateLiteralEnd(body, pos, session)
                        exprLastSig = '`'; exprLastIdent = ""; continue
                    }
                    if (ch == '/' && pos + 1 < body.length && body[pos + 1] == '/') {
                        pos = body.indexOf('\n', pos + 2).let { if (it < 0) body.length else it }
                        continue
                    }
                    if (ch == '/' && pos + 1 < body.length && body[pos + 1] == '*') {
                        pos = body.indexOf("*/", pos + 2).let { if (it < 0) body.length else it + 2 }
                        continue
                    }
                    if (ch == '/' && canStartRegexLiteral(exprLastSig, exprLastIdent)) {
                        pos = scanRegexLiteralEnd(body, pos, session)
                        exprLastSig = '/'; exprLastIdent = ""; continue
                    }
                    if (ch == '\n' && paren == 0 && bracket == 0 && brace == 0) {
                        val canEndStmt = exprLastSig !in setOf('=', ',', '+', '-', '*', '/', '%', '&', '|', '^', '!', '~', '<', '>', '?', ':', '.') &&
                            exprLastIdent !in setOf("await", "typeof", "void", "delete", "new", "in", "instanceof", "of")
                        if (canEndStmt) {
                            val nextTok = skipWsAndComments(body, pos + 1)
                            if (nextTok < body.length && body[nextTok] !in setOf(',', ';', '.', '[', '(', '+', '-', '*', '/', '%', '&', '|', '^', '<', '>', '=', '?', ':', ')', '}')) {
                                return
                            }
                        }
                        pos++; continue
                    }
                    if (paren == 0 && bracket == 0 && brace == 0) {
                        if (ch == ',') {
                            pos++
                            break
                        }
                        if (ch == ';' || ch == ')' || ch == '}') {
                            return
                        }
                        if (matchesKeywordAt(body, pos, "in") || matchesKeywordAt(body, pos, "of")) {
                            return
                        }
                    }
                    when (ch) {
                        '(' -> paren++
                        ')' -> if (paren > 0) paren--
                        '[' -> bracket++
                        ']' -> if (bracket > 0) bracket--
                        '{' -> brace++
                        '}' -> if (brace > 0) brace--
                    }
                    if (isIdentPart(ch)) {
                        var end = pos + 1
                        while (end < body.length && isIdentPart(body[end])) end++
                        exprLastIdent = body.substring(pos, end)
                        exprLastSig = body[end - 1]
                        pos = end; continue
                    }
                    if (!ch.isWhitespace()) { exprLastSig = ch; exprLastIdent = "" }
                    pos++
                }
                if (pos >= body.length) return
                if (body[pos - 1] != ',') return
            } else if (body[pos] == ',') {
                pos++
            } else {
                break
            }
        }
    }

    private fun desugarAsyncBodyToPromiseChain(
        body: String,
        depth: Int = 0,
        session: PreprocessSession,
        fallthroughCode: String = "return Promise.resolve(undefined);"
    ): String {
        session.checkBudget()
        val stmts = splitTopLevelStatements(body, session)
        return compileStatementsCps(stmts, 0, depth, session, fallthroughCode)
    }

    private fun compileStatementsCps(
        stmts: List<String>,
        index: Int,
        depth: Int = 0,
        session: PreprocessSession,
        fallthroughCode: String = "return Promise.resolve(undefined);"
    ): String {
        session.checkBudget()
        if (index >= stmts.size) {
            return fallthroughCode
        }
        if (depth >= MAX_PREPROCESS_DEPTH) {
            val remaining = stmts.subList(index, stmts.size).joinToString(" ").trim()
            return if (remaining.isEmpty()) fallthroughCode
            else "try { $remaining; $fallthroughCode } catch (__syncErr) { return Promise.reject(__syncErr); }"
        }
        val rawStmt = stmts[index].trim()
        if (rawStmt.isEmpty()) return compileStatementsCps(stmts, index + 1, depth + 1, session, fallthroughCode)

        // Block statement `{ ... }` containing `await`
        if (rawStmt.startsWith("{") && findMatchingBraceInJs(rawStmt, 0, session) == rawStmt.length - 1 && containsAwaitKeyword(rawStmt)) {
            val innerStmts = splitTopLevelStatements(rawStmt.substring(1, rawStmt.length - 1), session)
            if (index + 1 >= stmts.size) {
                return compileStatementsCps(innerStmts, 0, depth + 1, session, fallthroughCode)
            }
            val contFn = session.nextTemp("__cont")
            val restCode = compileStatementsCps(stmts, index + 1, depth + 1, session, fallthroughCode)
            val innerCps = compileStatementsCps(innerStmts, 0, depth + 1, session, "return $contFn();")
            return "var $contFn = (function() { $restCode }).bind(this); $innerCps"
        }

        // `if (...) <cons> [else <alt>]` containing `await`
        if (matchesKeywordAt(rawStmt, 0, "if") && containsAwaitKeyword(rawStmt)) {
            val parsedIf = parseIfElseStatement(rawStmt)
            if (parsedIf != null) {
                val (cond, cons, alt) = parsedIf
                if (containsAwaitKeyword(cond)) {
                    val extracted = extractFirstInlineAwait(cond)
                    if (extracted != null && extracted.first.isNotEmpty()) {
                        val tmp = session.nextTemp("__aw")
                        val replacedIf = "if (${extracted.second.replace("__AWAIT_PLACEHOLDER__", tmp)}) $cons" +
                            if (alt != null) " else $alt" else ""
                        val expanded = ArrayList<String>()
                        expanded.add("var $tmp = await ${extracted.first};")
                        expanded.add(replacedIf)
                        for (k in index + 1 until stmts.size) expanded.add(stmts[k])
                        return compileStatementsCps(expanded, 0, depth + 1, session, fallthroughCode)
                    }
                }
                val hasRest = index + 1 < stmts.size
                val contPrefix = if (hasRest) {
                    val contFn = session.nextTemp("__cont")
                    val restCode = compileStatementsCps(stmts, index + 1, depth + 1, session, fallthroughCode)
                    contFn to "var $contFn = (function() { $restCode }).bind(this); "
                } else null
                val branchFallthrough = if (contPrefix != null) "return ${contPrefix.first}();" else fallthroughCode
                val consCps = compileStatementsCps(unwrapBlockOrSingleStatement(cons), 0, depth + 1, session, branchFallthrough)
                val altCps = if (alt != null) {
                    compileStatementsCps(unwrapBlockOrSingleStatement(alt), 0, depth + 1, session, branchFallthrough)
                } else {
                    branchFallthrough
                }
                return "${contPrefix?.second ?: ""}if ($cond) { $consCps } else { $altCps }"
            }
        }

        // `while (...) <body>` containing `await`
        if (matchesKeywordAt(rawStmt, 0, "while") && containsAwaitKeyword(rawStmt)) {
            val lp = skipWsAndComments(rawStmt, 5)
            if (lp < rawStmt.length && rawStmt[lp] == '(') {
                val rp = findMatchingParenInJs(rawStmt, lp)
                val cond = rawStmt.substring(lp + 1, rp).trim()
                val body = rawStmt.substring(rp + 1).trim()
                if (!containsAwaitKeyword(cond)) {
                    val loopFn = session.nextTemp("__while")
                    val afterLoop = compileStatementsCps(stmts, index + 1, depth + 1, session, fallthroughCode)
                    val bodyCps = compileStatementsCps(unwrapBlockOrSingleStatement(body), 0, depth + 1, session, "return $loopFn();")
                    return "var $loopFn = (function() { if (!($cond)) { $afterLoop } $bodyCps }).bind(this); return $loopFn();"
                }
            }
        }

        // `for (init; cond; step) <body>` containing `await`
        if (matchesKeywordAt(rawStmt, 0, "for") && containsAwaitKeyword(rawStmt)) {
            val lp = skipWsAndComments(rawStmt, 3)
            if (lp < rawStmt.length && rawStmt[lp] == '(') {
                val rp = findMatchingParenInJs(rawStmt, lp)
                val header = rawStmt.substring(lp + 1, rp)
                val semi1 = findTopLevelChar(header, ';')
                val semi2 = if (semi1 >= 0) {
                    val sub = findTopLevelChar(header.substring(semi1 + 1), ';')
                    if (sub >= 0) semi1 + 1 + sub else -1
                } else -1
                if (semi1 >= 0 && semi2 >= 0) {
                    val init = header.substring(0, semi1).trim()
                    val cond = header.substring(semi1 + 1, semi2).trim()
                    val step = header.substring(semi2 + 1).trim()
                    val body = rawStmt.substring(rp + 1).trim()
                    val loopFn = session.nextTemp("__forLoop")
                    val afterLoop = compileStatementsCps(stmts, index + 1, depth + 1, session, fallthroughCode)
                    val stepFallthrough = if (step.isEmpty()) "return $loopFn();" else "$step; return $loopFn();"
                    val bodyCps = compileStatementsCps(unwrapBlockOrSingleStatement(body), 0, depth + 1, session, stepFallthrough)
                    val initStmt = if (init.isEmpty()) "" else "$init; "
                    val condGuard = if (cond.isEmpty()) "" else "if (!($cond)) { $afterLoop } "
                    return "${initStmt}var $loopFn = (function() { $condGuard$bodyCps }).bind(this); return $loopFn();"
                }
            }
        }

        // Extract try { ... } catch (err) { ... } if it contains `await`
        if (matchesKeywordAt(rawStmt, 0, "try") && containsAwaitKeyword(rawStmt)) {
            val parsedTry = parseTryCatchFinally(rawStmt)
            if (parsedTry != null) {
                val (tryBody, catchVar, catchBody, finallyBody) = parsedTry
                val hasAfter = index + 1 < stmts.size || fallthroughCode != "return Promise.resolve(undefined);"
                val fallthroughTag = if (hasAfter) session.nextTemp("__tf") else null
                val innerFallthrough = if (fallthroughTag != null) {
                    "return Promise.resolve($fallthroughTag);"
                } else {
                    "return Promise.resolve(undefined);"
                }
                val tryPromise = desugarAsyncBodyToPromiseChain(tryBody, depth + 1, session, innerFallthrough)
                val catchCps = if (catchBody != null) {
                    val v = catchVar?.takeIf { it.isNotEmpty() } ?: session.nextTemp("__err")
                    "(function($v) { try { return Promise.resolve((function() { ${desugarAsyncBodyToPromiseChain(catchBody, depth + 1, session, innerFallthrough)} }).call(this)); } catch (__ce) { return Promise.reject(__ce); } }).bind(this)"
                } else {
                    "undefined"
                }
                val baseChain = "Promise.resolve((function() { try { $tryPromise } catch (__te) { return Promise.reject(__te); } }).call(this)).then(undefined, $catchCps)"
                val withFinally = if (finallyBody != null) {
                    val preFinally = preprocessInternal(finallyBody, depth + 1, session)
                    "$baseChain.then((function(__v) { $preFinally; return __v; }).bind(this), (function(__e) { $preFinally; return Promise.reject(__e); }).bind(this))"
                } else {
                    baseChain
                }
                return if (!hasAfter) {
                    "return $withFinally;"
                } else {
                    val afterFinally = compileStatementsCps(stmts, index + 1, depth + 1, session, fallthroughCode)
                    "var $fallthroughTag = {}; return $withFinally.then((function(__tr) { if (__tr !== $fallthroughTag) return __tr; $afterFinally }).bind(this));"
                }
            }
        }

        // Direct `return await expr`
        if (rawStmt.startsWith("return") && (rawStmt.length == 6 || !isIdentPart(rawStmt[6]))) {
            val expr = rawStmt.substring(6).trim().removeSuffix(";").trim()
            if (matchesKeywordAt(expr, 0, "await")) {
                val inner = expr.substring(5).trim()
                if (!containsAwaitKeyword(inner) && splitTopLevelByComma(inner).size <= 1) {
                    return "return Promise.resolve(($inner));"
                }
            }
            if (!containsAwaitKeyword(expr)) {
                return "return Promise.resolve((${expr.ifEmpty { "undefined" }}));"
            }
        }

        // Expand multi-declarator `var/let/const` containing `await` strictly left-to-right before any fast-path or hoisting
        val declKw = when {
            matchesKeywordAt(rawStmt, 0, "var") -> "var"
            matchesKeywordAt(rawStmt, 0, "let") -> "let"
            matchesKeywordAt(rawStmt, 0, "const") -> "const"
            else -> null
        }
        if (declKw != null && containsAwaitKeyword(rawStmt)) {
            val declRest = rawStmt.substring(declKw.length).trim().removeSuffix(";").trim()
            val declarators = splitTopLevelByComma(declRest)
            if (declarators.size >= 2) {
                val expanded = ArrayList<String>(declarators.size + stmts.size)
                for (decl in declarators) {
                    expanded.add("$declKw $decl;")
                }
                for (k in index + 1 until stmts.size) expanded.add(stmts[k])
                return compileStatementsCps(expanded, 0, depth + 1, session, fallthroughCode)
            }
        }

        // Variable declaration with `await`: `const/let/var x = await expr;`
        val declAwait = Regex("^(var|let|const)\\s+([a-zA-Z_\$][a-zA-Z0-9_\$]*)\\s*=\\s*await(?![a-zA-Z0-9_\$])\\s*(.+)$", RegexOption.DOT_MATCHES_ALL)
            .find(rawStmt.removeSuffix(";").trim())
        if (declAwait != null) {
            val varName = declAwait.groupValues[2]
            val rhsExpr = declAwait.groupValues[3].trim()
            if (!containsAwaitKeyword(rhsExpr) && splitTopLevelByComma(rhsExpr).size <= 1) {
                val rest = compileStatementsCps(stmts, index + 1, depth + 1, session, fallthroughCode)
                return "return Promise.resolve(($rhsExpr)).then((function($varName) { $rest }).bind(this));"
            }
        }

        val isCompoundControlFlow = rawStmt.startsWith("{") ||
            matchesKeywordAt(rawStmt, 0, "if") ||
            matchesKeywordAt(rawStmt, 0, "else") ||
            matchesKeywordAt(rawStmt, 0, "for") ||
            matchesKeywordAt(rawStmt, 0, "while") ||
            matchesKeywordAt(rawStmt, 0, "do") ||
            matchesKeywordAt(rawStmt, 0, "switch") ||
            matchesKeywordAt(rawStmt, 0, "try") ||
            matchesKeywordAt(rawStmt, 0, "function") ||
            matchesKeywordAt(rawStmt, 0, "class")
        val cleanSemi = rawStmt.removeSuffix(";").trim()

        // Top-level comma expression statement with `await`: expand strictly left-to-right before assign/bare await fast paths
        val isKeywordStmt = declKw != null ||
            isCompoundControlFlow ||
            matchesKeywordAt(rawStmt, 0, "return") ||
            matchesKeywordAt(rawStmt, 0, "throw")
        if (!isKeywordStmt && containsAwaitKeyword(rawStmt)) {
            var unwrapped = cleanSemi
            while (unwrapped.startsWith("(") && findMatchingParenInJs(unwrapped, 0) == unwrapped.length - 1) {
                unwrapped = unwrapped.substring(1, unwrapped.length - 1).trim()
            }
            val commaParts = splitTopLevelByComma(unwrapped)
            if (commaParts.size >= 2) {
                val expanded = ArrayList<String>(commaParts.size + stmts.size)
                for (part in commaParts) {
                    expanded.add(wrapExpressionStatementPart(part))
                }
                for (k in index + 1 until stmts.size) expanded.add(stmts[k])
                return compileStatementsCps(expanded, 0, depth + 1, session, fallthroughCode)
            }
        }

        // Assignment with `await`: `lhs = await expr;`
        val assignAwait = Regex("^([a-zA-Z_\$][a-zA-Z0-9_.\$\\[\\]]*)\\s*=\\s*await(?![a-zA-Z0-9_\$])\\s*(.+)$", RegexOption.DOT_MATCHES_ALL)
            .find(cleanSemi)
        if (assignAwait != null) {
            val lhs = assignAwait.groupValues[1]
            val rhsExpr = assignAwait.groupValues[2].trim()
            if (!containsAwaitKeyword(rhsExpr) && splitTopLevelByComma(rhsExpr).size <= 1) {
                val tmp = session.nextTemp("__aw")
                val rest = compileStatementsCps(stmts, index + 1, depth + 1, session, fallthroughCode)
                return "return Promise.resolve(($rhsExpr)).then((function($tmp) { $lhs = $tmp; $rest }).bind(this));"
            }
        }

        // Bare `await expr;`
        if (matchesKeywordAt(cleanSemi, 0, "await")) {
            val inner = cleanSemi.substring(5).trim()
            if (!containsAwaitKeyword(inner) && splitTopLevelByComma(inner).size <= 1) {
                val rest = compileStatementsCps(stmts, index + 1, depth + 1, session, fallthroughCode)
                return "return Promise.resolve(($inner)).then((function() { $rest }).bind(this));"
            }
        }

        // Embedded await inside expression/simple statement (never hoist across compound control flow)
        if (!isCompoundControlFlow && containsAwaitKeyword(rawStmt)) {
            val condExpanded = tryExpandConditionalAwaitStatement(rawStmt)
            if (condExpanded != null) {
                val expandedStmts = ArrayList<String>(condExpanded.size + stmts.size)
                expandedStmts.addAll(condExpanded)
                for (k in index + 1 until stmts.size) expandedStmts.add(stmts[k])
                return compileStatementsCps(expandedStmts, 0, depth + 1, session, fallthroughCode)
            }
            val extracted = extractFirstInlineAwait(rawStmt)
            if (extracted != null) {
                val (awaitedExpr, replacedStmt) = extracted
                if (awaitedExpr.isNotEmpty() && replacedStmt != rawStmt) {
                    val tmp = session.nextTemp("__aw")
                    val expandedStmts = ArrayList<String>()
                    expandedStmts.add("var $tmp = await $awaitedExpr;")
                    expandedStmts.add(replacedStmt.replace("__AWAIT_PLACEHOLDER__", tmp))
                    for (k in index + 1 until stmts.size) expandedStmts.add(stmts[k])
                    return compileStatementsCps(expandedStmts, 0, depth + 1, session, fallthroughCode)
                }
            }
        }

        // Normal synchronous statements grouped until next await-containing statement (always advance past index)
        val syncSb = StringBuilder()
        var j = index
        while (j < stmts.size) {
            session.checkBudget()
            val s = stmts[j].trim()
            if (s.isEmpty()) { j++; continue }
            if (j > index && (containsAwaitKeyword(s) || (s.startsWith("return") && (s.length == 6 || !isIdentPart(s[6]))))) {
                break
            }
            syncSb.append(s)
            if (!s.endsWith(";") && !s.endsWith("}")) syncSb.append(';')
            syncSb.append(' ')
            j++
        }
        val nextCps = compileStatementsCps(stmts, j.coerceAtLeast(index + 1), depth + 1, session, fallthroughCode)
        return if (syncSb.isEmpty()) {
            nextCps
        } else {
            "try { $syncSb $nextCps } catch (__syncErr) { return Promise.reject(__syncErr); }"
        }
    }

    private fun splitTopLevelByComma(src: String, session: PreprocessSession? = null): List<String> {
        val parts = ArrayList<String>()
        var i = 0
        var paren = 0
        var bracket = 0
        var brace = 0
        var lastStart = 0
        var lastSig = ';'
        var lastIdent = ""
        while (i < src.length) {
            session?.checkBudget()
            val c = src[i]
            if (c == '\'' || c == '"') {
                i = scanQuotedString(src, i, c, session = session)
                lastSig = c; lastIdent = ""; continue
            }
            if (c == '`') {
                i = scanTemplateLiteralEnd(src, i, session)
                lastSig = '`'; lastIdent = ""; continue
            }
            if (c == '/' && i + 1 < src.length && src[i + 1] == '/') {
                i = src.indexOf('\n', i + 2).let { if (it < 0) src.length else it }; continue
            }
            if (c == '/' && i + 1 < src.length && src[i + 1] == '*') {
                i = src.indexOf("*/", i + 2).let { if (it < 0) src.length else it + 2 }; continue
            }
            if (c == '/' && canStartRegexLiteral(lastSig, lastIdent)) {
                i = scanRegexLiteralEnd(src, i, session)
                lastSig = '/'; lastIdent = ""; continue
            }
            when (c) {
                '(' -> paren++
                ')' -> if (paren > 0) paren--
                '[' -> bracket++
                ']' -> if (bracket > 0) bracket--
                '{' -> brace++
                '}' -> if (brace > 0) brace--
                ',' -> if (paren == 0 && bracket == 0 && brace == 0) {
                    val part = src.substring(lastStart, i).trim()
                    if (part.isNotEmpty()) parts.add(part)
                    lastStart = i + 1
                }
            }
            if (isIdentPart(c)) {
                var end = i + 1
                while (end < src.length && isIdentPart(src[end])) end++
                lastIdent = src.substring(i, end)
                lastSig = src[end - 1]
                i = end; continue
            }
            if (!c.isWhitespace()) { lastSig = c; lastIdent = "" }
            i++
        }
        val tail = src.substring(lastStart).trim()
        if (tail.isNotEmpty()) parts.add(tail)
        return parts
    }

    private fun wrapExpressionStatementPart(rawPart: String): String {
        val part = rawPart.trim()
        if (part.isEmpty()) return ";"
        val needsParens = part.startsWith("{") ||
            matchesKeywordAt(part, 0, "function") ||
            matchesKeywordAt(part, 0, "class") ||
            (matchesKeywordAt(part, 0, "async") && matchesKeywordAt(part, skipWsAndComments(part, 5), "function"))
        return if (needsParens) "($part);" else "$part;"
    }

    private fun tryExpandConditionalAwaitStatement(rawStmt: String): List<String>? {
        var stmt = rawStmt.removeSuffix(";").trim()
        while (stmt.startsWith("(") && findMatchingParenInJs(stmt, 0) == stmt.length - 1) {
            stmt = stmt.substring(1, stmt.length - 1).trim()
        }
        if (stmt.isEmpty()) return null
        if (matchesKeywordAt(stmt, 0, "var") ||
            matchesKeywordAt(stmt, 0, "let") ||
            matchesKeywordAt(stmt, 0, "const") ||
            matchesKeywordAt(stmt, 0, "return") ||
            matchesKeywordAt(stmt, 0, "throw")
        ) {
            return null
        }

        // 1) Top-level comma operator: `a, b && await c` -> sequential statements
        val commaParts = splitTopLevelByComma(stmt)
        if (commaParts.size >= 2 && commaParts.any { containsAwaitKeyword(it) }) {
            return commaParts.map { wrapExpressionStatementPart(it) }
        }

        // Track top-level `=` so we only expand `cond ? q = await a : b` (`firstTernaryQ < eqIdx`),
        // never stripping outer `x = ...` assignments.
        val eqIdx = findTopLevelAssignEq(stmt)

        // Scan top level for ternary `? :` or rightmost `||` / `&&`
        var paren = 0
        var bracket = 0
        var brace = 0
        var lastSig = ';'
        var lastIdent = ""
        var firstTernaryQ = -1
        var matchingTernaryColon = -1
        var ternaryDepth = 0
        var lastOrIdx = -1
        var lastAndIdx = -1
        var i = 0
        while (i < stmt.length) {
            val c = stmt[i]
            if (c == '\'' || c == '"') {
                i = scanQuotedString(stmt, i, c)
                lastSig = c; lastIdent = ""; continue
            }
            if (c == '`') {
                i = scanTemplateLiteralEnd(stmt, i)
                lastSig = '`'; lastIdent = ""; continue
            }
            if (c == '/' && i + 1 < stmt.length && stmt[i + 1] == '/') {
                i = stmt.indexOf('\n', i + 2).let { if (it < 0) stmt.length else it }; continue
            }
            if (c == '/' && i + 1 < stmt.length && stmt[i + 1] == '*') {
                i = stmt.indexOf("*/", i + 2).let { if (it < 0) stmt.length else it + 2 }; continue
            }
            if (c == '/' && canStartRegexLiteral(lastSig, lastIdent)) {
                i = scanRegexLiteralEnd(stmt, i)
                lastSig = '/'; lastIdent = ""; continue
            }
            when (c) {
                '(' -> paren++
                ')' -> if (paren > 0) paren--
                '[' -> bracket++
                ']' -> if (bracket > 0) bracket--
                '{' -> brace++
                '}' -> if (brace > 0) brace--
            }
            if (paren == 0 && bracket == 0 && brace == 0) {
                if (c == '?' && (i + 1 >= stmt.length || (stmt[i + 1] != '.' && stmt[i + 1] != '?'))) {
                    if (firstTernaryQ < 0) firstTernaryQ = i
                    ternaryDepth++
                } else if (c == ':' && ternaryDepth > 0) {
                    ternaryDepth--
                    if (ternaryDepth == 0 && matchingTernaryColon < 0) {
                        matchingTernaryColon = i
                    }
                } else if (firstTernaryQ < 0) {
                    if (c == '|' && i + 1 < stmt.length && stmt[i + 1] == '|') {
                        lastOrIdx = i
                        lastSig = '|'; lastIdent = ""
                        i += 2; continue
                    }
                    if (c == '&' && i + 1 < stmt.length && stmt[i + 1] == '&') {
                        lastAndIdx = i
                        lastSig = '&'; lastIdent = ""
                        i += 2; continue
                    }
                }
            }
            if (isIdentPart(c)) {
                var end = i + 1
                while (end < stmt.length && isIdentPart(stmt[end])) end++
                lastIdent = stmt.substring(i, end)
                lastSig = stmt[end - 1]
                i = end; continue
            }
            if (!c.isWhitespace()) { lastSig = c; lastIdent = "" }
            i++
        }

        if (firstTernaryQ > 0 && matchingTernaryColon > firstTernaryQ && (eqIdx < 0 || firstTernaryQ < eqIdx)) {
            val cond = stmt.substring(0, firstTernaryQ).trim()
            val cons = stmt.substring(firstTernaryQ + 1, matchingTernaryColon).trim()
            val alt = stmt.substring(matchingTernaryColon + 1).trim()
            if (!containsAwaitKeyword(cond) && (containsAwaitKeyword(cons) || containsAwaitKeyword(alt))) {
                return listOf("if ($cond) { $cons; } else { $alt; }")
            }
        }
        if (eqIdx >= 0) return null
        if (lastOrIdx > 0) {
            val lhs = stmt.substring(0, lastOrIdx).trim()
            val rhs = stmt.substring(lastOrIdx + 2).trim()
            if (!containsAwaitKeyword(lhs) && containsAwaitKeyword(rhs)) {
                return listOf("if (!($lhs)) { $rhs; }")
            }
        }
        if (lastAndIdx > 0) {
            val lhs = stmt.substring(0, lastAndIdx).trim()
            val rhs = stmt.substring(lastAndIdx + 2).trim()
            if (!containsAwaitKeyword(lhs) && containsAwaitKeyword(rhs)) {
                return listOf("if ($lhs) { $rhs; }")
            }
        }
        return null
    }

    private fun unwrapBlockOrSingleStatement(stmt: String): List<String> {
        val t = stmt.trim()
        if (t.startsWith("{") && findMatchingBraceInJs(t, 0) == t.length - 1) {
            return splitTopLevelStatements(t.substring(1, t.length - 1))
        }
        return if (t.isEmpty()) emptyList() else listOf(t)
    }

    private fun parseIfElseStatement(rawStmt: String): Triple<String, String, String?>? {
        if (!matchesKeywordAt(rawStmt, 0, "if")) return null
        val lp = skipWsAndComments(rawStmt, 2)
        if (lp >= rawStmt.length || rawStmt[lp] != '(') return null
        val rp = findMatchingParenInJs(rawStmt, lp)
        if (rp >= rawStmt.length) return null
        val cond = rawStmt.substring(lp + 1, rp).trim()
        val consStart = skipWsAndComments(rawStmt, rp + 1)
        if (consStart >= rawStmt.length) return null
        val consEnd = findStatementEndInJs(rawStmt, consStart)
        val cons = rawStmt.substring(consStart, consEnd).trim()
        val afterCons = skipWsAndComments(rawStmt, consEnd)
        val alt = if (matchesKeywordAt(rawStmt, afterCons, "else")) {
            rawStmt.substring(skipWsAndComments(rawStmt, afterCons + 4)).trim()
        } else null
        return Triple(cond, cons, alt)
    }

    private fun scanDestructuringDeclEnd(src: String, start: Int, session: PreprocessSession): Int {
        var i = start
        var paren = 0
        var bracket = 0
        var brace = 0
        var prevSigChar = '\u0000'
        var lastSigChar = ';'
        var lastIdent = ""
        var atDeclStart = true
        var sawDestructuring = false
        while (i < src.length) {
            session.checkBudget()
            val c = src[i]
            if (c == '\'' || c == '"') {
                atDeclStart = false
                i = scanQuotedString(src, i, c, session = session)
                prevSigChar = lastSigChar; lastSigChar = c; lastIdent = ""
                continue
            }
            if (c == '`') {
                atDeclStart = false
                i = scanTemplateLiteralEnd(src, i, session)
                prevSigChar = lastSigChar; lastSigChar = '"'; lastIdent = ""
                continue
            }
            if (c == '/' && i + 1 < src.length && src[i + 1] == '/') {
                i = src.indexOf('\n', i + 2).let { if (it < 0) src.length else it }
                continue
            }
            if (c == '/' && i + 1 < src.length && src[i + 1] == '*') {
                i = src.indexOf("*/", i + 2).let { if (it < 0) src.length else it + 2 }
                continue
            }
            if (c == '/' && canStartRegexLiteral(lastSigChar, lastIdent)) {
                atDeclStart = false
                i = scanRegexLiteralEnd(src, i, session)
                prevSigChar = lastSigChar; lastSigChar = '/'; lastIdent = ""
                continue
            }
            if (paren == 0 && bracket == 0 && brace == 0) {
                if (c == ';') return if (sawDestructuring) i else -1
                if (c == '}') return if (sawDestructuring) i else -1
                if (c == '\n' && !isNewlineContinuation(src, i, lastSigChar, prevSigChar, lastIdent)) {
                    return if (sawDestructuring) i else -1
                }
                if (c == ',') {
                    atDeclStart = true
                    prevSigChar = lastSigChar
                    lastSigChar = ','
                    lastIdent = ""
                    i++
                    continue
                }
                if (!c.isWhitespace()) {
                    if (atDeclStart) {
                        if (c == '[' || c == '{') sawDestructuring = true
                        atDeclStart = false
                    }
                }
            }
            when (c) {
                '(' -> paren++
                ')' -> if (paren > 0) paren--
                '[' -> bracket++
                ']' -> if (bracket > 0) bracket--
                '{' -> brace++
                '}' -> if (brace > 0) brace--
            }
            if (isIdentPart(c)) {
                var idEnd = i + 1
                while (idEnd < src.length && isIdentPart(src[idEnd])) idEnd++
                lastIdent = src.substring(i, idEnd)
                prevSigChar = lastSigChar
                lastSigChar = src[idEnd - 1]
                i = idEnd
                continue
            }
            if (!c.isWhitespace()) {
                prevSigChar = lastSigChar
                lastSigChar = c
                lastIdent = ""
            }
            i++
        }
        return if (sawDestructuring) src.length else -1
    }

    private fun tryTransformDestructuringDecl(src: String, startIdx: Int, kw: String, depth: Int, session: PreprocessSession): Pair<String, Int>? {
        session.checkBudget()
        val listStart = skipWs(src, startIdx + kw.length)
        if (listStart >= src.length) return null
        val stmtEnd = scanDestructuringDeclEnd(src, listStart, session)
        if (stmtEnd <= listStart) return null
        val rawDeclList = src.substring(listStart, stmtEnd)
        val declarators = splitTopLevelDeclarators(rawDeclList, session)
        val hasDestructuring = declarators.any { d ->
            val t = d.trimStart()
            t.startsWith("[") || t.startsWith("{")
        }
        if (!hasDestructuring) return null

        val outKw = if (kw == "var") "var" else "let"
        val declFragments = ArrayList<String>(declarators.size * 2)
        for (rawDecl in declarators) {
            session.checkBudget()
            val decl = rawDecl.trim()
            if (decl.isEmpty()) continue
            if (decl[0] == '[' || decl[0] == '{') {
                val isArray = decl[0] == '['
                val closeIdx = if (isArray) findMatchingBracketInJs(decl, 0, session) else findMatchingBraceInJs(decl, 0, session)
                if (closeIdx <= 0 || closeIdx >= decl.length) return null
                val pattern = decl.substring(1, closeIdx)
                val eqIdx = skipWs(decl, closeIdx + 1)
                if (eqIdx >= decl.length || decl[eqIdx] != '=') return null
                val rhsRaw = decl.substring(eqIdx + 1).trim()
                if (rhsRaw.isEmpty()) return null
                val rhsExpr = preprocessInternal(rhsRaw, depth + 1, session)
                if (!appendDestructuringFragments(declFragments, isArray, pattern, rhsExpr, depth, session)) {
                    return null
                }
            } else {
                val eqIdx = findTopLevelAssignEq(decl)
                if (eqIdx >= 0) {
                    val lhs = decl.substring(0, eqIdx).trim()
                    val rhs = preprocessInternal(decl.substring(eqIdx + 1).trim(), depth + 1, session)
                    declFragments.add("$lhs = $rhs")
                } else {
                    declFragments.add(decl)
                }
            }
        }
        if (declFragments.isEmpty()) return null
        return "$outKw ${declFragments.joinToString(", ")}" to stmtEnd
    }

    private fun appendDestructuringFragments(
        out: MutableList<String>,
        isArray: Boolean,
        pattern: String,
        rhsExpr: String,
        depth: Int,
        session: PreprocessSession,
        patternDepth: Int = 0
    ): Boolean {
        session.checkBudget()
        if (patternDepth >= MAX_PREPROCESS_DEPTH) return false
        val tmp = session.nextTemp("__destr")
        if (isArray) {
            out.add("$tmp = Array.from($rhsExpr)")
            val items = splitTopLevelDeclarators(pattern, session)
            for ((idx, rawItem) in items.withIndex()) {
                session.checkBudget()
                val item = rawItem.trim()
                if (item.isEmpty()) continue
                if (item.startsWith("...")) {
                    val restTarget = item.substring(3).trim()
                    if (restTarget.isEmpty()) return false
                    if (!appendDestructuringTarget(out, restTarget, "$tmp.slice($idx)", depth, session, patternDepth)) return false
                } else {
                    val eqIdx = findTopLevelAssignEq(item, session)
                    val target = (if (eqIdx >= 0) item.substring(0, eqIdx) else item).trim()
                    if (target.isEmpty()) return false
                    val valExpr = if (eqIdx >= 0) {
                        val defVal = preprocessInternal(item.substring(eqIdx + 1).trim(), depth + 1, session)
                        "($tmp[$idx] !== undefined ? $tmp[$idx] : $defVal)"
                    } else {
                        "$tmp[$idx]"
                    }
                    if (!appendDestructuringTarget(out, target, valExpr, depth, session, patternDepth)) return false
                }
            }
        } else {
            out.add("$tmp = ($rhsExpr) || {}")
            val excludedKeys = ArrayList<String>()
            val items = splitTopLevelDeclarators(pattern, session)
            for (rawItem in items) {
                session.checkBudget()
                val item = rawItem.trim()
                if (item.isEmpty()) continue
                if (item.startsWith("...")) {
                    val restTarget = item.substring(3).trim()
                    if (restTarget.isEmpty()) return false
                    val exclCond = if (excludedKeys.isEmpty()) {
                        ""
                    } else {
                        excludedKeys.joinToString("") { " && __k !== $it" }
                    }
                    val restExpr = "(function(__o){ var __r = {}; for (var __k in __o) if (Object.prototype.hasOwnProperty.call(__o, __k)$exclCond) __r[__k] = __o[__k]; return __r; })($tmp)"
                    if (!appendDestructuringTarget(out, restTarget, restExpr, depth, session, patternDepth)) return false
                } else {
                    val eqIdx = findTopLevelAssignEq(item, session)
                    val beforeDefault = (if (eqIdx >= 0) item.substring(0, eqIdx) else item).trim()
                    val defVal = if (eqIdx >= 0) preprocessInternal(item.substring(eqIdx + 1).trim(), depth + 1, session) else null
                    val colonIdx = findTopLevelChar(beforeDefault, ':', session)
                    val rawKey = (if (colonIdx >= 0) beforeDefault.substring(0, colonIdx) else beforeDefault).trim()
                    val target = (if (colonIdx >= 0) beforeDefault.substring(colonIdx + 1) else rawKey).trim()
                    if (rawKey.isEmpty() || target.isEmpty()) return false
                    val access = when {
                        rawKey.startsWith("[") && rawKey.endsWith("]") -> {
                            val keyExpr = preprocessInternal(rawKey.substring(1, rawKey.length - 1).trim(), depth + 1, session)
                            excludedKeys.add("String($keyExpr)")
                            "$tmp[$keyExpr]"
                        }
                        rawKey.startsWith("\"") || rawKey.startsWith("'") || rawKey.first().isDigit() -> {
                            val litKey = if (rawKey.first().isDigit()) "\"$rawKey\"" else rawKey
                            excludedKeys.add(litKey)
                            "$tmp[$rawKey]"
                        }
                        else -> {
                            excludedKeys.add("\"$rawKey\"")
                            "$tmp.$rawKey"
                        }
                    }
                    val valExpr = if (defVal != null) "($access !== undefined ? $access : $defVal)" else access
                    if (!appendDestructuringTarget(out, target, valExpr, depth, session, patternDepth)) return false
                }
            }
        }
        return true
    }

    private fun appendDestructuringTarget(
        out: MutableList<String>,
        target: String,
        valExpr: String,
        depth: Int,
        session: PreprocessSession,
        patternDepth: Int = 0
    ): Boolean {
        val t = target.trim()
        return if ((t.startsWith("[") && t.endsWith("]")) || (t.startsWith("{") && t.endsWith("}"))) {
            appendDestructuringFragments(out, t.startsWith("["), t.substring(1, t.length - 1), valExpr, depth, session, patternDepth + 1)
        } else {
            if (t.isEmpty() || !(t[0].isLetter() || t[0] == '_' || t[0] == '$')) return false
            out.add("$t = $valExpr")
            true
        }
    }

    private fun splitTopLevelDeclarators(raw: String, session: PreprocessSession? = null): List<String> {
        val out = ArrayList<String>()
        var start = 0
        var i = 0
        var paren = 0
        var bracket = 0
        var brace = 0
        var lastSigChar = ';'
        var lastIdent = ""
        while (i < raw.length) {
            session?.checkBudget()
            val c = raw[i]
            if (c == '\'' || c == '"') {
                i = scanQuotedString(raw, i, c, session = session)
                lastSigChar = c; lastIdent = ""
                continue
            }
            if (c == '`') {
                i = scanTemplateLiteralEnd(raw, i, session)
                lastSigChar = '"'; lastIdent = ""
                continue
            }
            if (c == '/' && i + 1 < raw.length && raw[i + 1] == '/') {
                i = raw.indexOf('\n', i + 2).let { if (it < 0) raw.length else it + 1 }
                continue
            }
            if (c == '/' && i + 1 < raw.length && raw[i + 1] == '*') {
                i = raw.indexOf("*/", i + 2).let { if (it < 0) raw.length else it + 2 }
                continue
            }
            if (c == '/' && canStartRegexLiteral(lastSigChar, lastIdent)) {
                i = scanRegexLiteralEnd(raw, i, session)
                lastSigChar = '/'; lastIdent = ""
                continue
            }
            if (c == ',' && paren == 0 && bracket == 0 && brace == 0) {
                out.add(raw.substring(start, i))
                start = i + 1
                lastSigChar = ','
                lastIdent = ""
                i++
                continue
            }
            when (c) {
                '(' -> paren++
                ')' -> if (paren > 0) paren--
                '[' -> bracket++
                ']' -> if (bracket > 0) bracket--
                '{' -> brace++
                '}' -> if (brace > 0) brace--
            }
            if (isIdentPart(c)) {
                var endId = i + 1
                while (endId < raw.length && isIdentPart(raw[endId])) endId++
                lastIdent = raw.substring(i, endId)
                lastSigChar = raw[endId - 1]
                i = endId
                continue
            }
            if (!c.isWhitespace()) {
                lastSigChar = c
                lastIdent = ""
            }
            i++
        }
        out.add(raw.substring(start))
        return out
    }

    private fun parseTryCatchFinally(rawStmt: String): Tuple4<String, String?, String?, String?>? {
        var i = skipWs(rawStmt, 3)
        if (i >= rawStmt.length || rawStmt[i] != '{') return null
        val tryClose = findMatchingBraceInJs(rawStmt, i)
        val tryBody = rawStmt.substring(i + 1, tryClose)
        i = skipWs(rawStmt, tryClose + 1)
        var catchVar: String? = null
        var catchBody: String? = null
        var finallyBody: String? = null
        if (rawStmt.startsWith("catch", i)) {
            i = skipWs(rawStmt, i + 5)
            if (i < rawStmt.length && rawStmt[i] == '(') {
                val closeP = findMatchingParenInJs(rawStmt, i)
                catchVar = rawStmt.substring(i + 1, closeP).trim()
                i = skipWs(rawStmt, closeP + 1)
            }
            if (i < rawStmt.length && rawStmt[i] == '{') {
                val cClose = findMatchingBraceInJs(rawStmt, i)
                catchBody = rawStmt.substring(i + 1, cClose)
                i = skipWs(rawStmt, cClose + 1)
            }
        }
        if (rawStmt.startsWith("finally", i)) {
            i = skipWs(rawStmt, i + 7)
            if (i < rawStmt.length && rawStmt[i] == '{') {
                val fClose = findMatchingBraceInJs(rawStmt, i)
                finallyBody = rawStmt.substring(i + 1, fClose)
            }
        }
        return Tuple4(tryBody, catchVar, catchBody, finallyBody)
    }

    private data class Tuple4<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

    private fun isAwaitExpressionKeywordAt(text: String, idx: Int): Boolean {
        if (!matchesKeywordAt(text, idx, "await")) return false
        var prevNw = idx - 1
        while (prevNw >= 0 && text[prevNw].isWhitespace()) prevNw--
        if (prevNw >= 0 && text[prevNw] == '.') return false
        val nextNw = skipWsAndComments(text, idx + 5)
        if (nextNw >= text.length) return false
        val nc = text[nextNw]
        return nc != ':' && nc != ';' && nc != ',' && nc != ')' && nc != ']' && nc != '}'
    }

    /**
     * Rewrites free `arguments` references inside a non-arrow `async` function/method body
     * to a captured outer temp variable so post-`await` `.then(...)` continuations preserve
     * the async function's own `arguments` while leaving nested `function`/`class` scopes intact.
     */
    private fun rewriteFreeArgumentsInAsyncBody(
        body: String,
        argsVar: String,
        session: PreprocessSession
    ): String {
        val sb = StringBuilder(body.length)
        var i = 0
        var lastSigChar = ';'
        var lastIdent = ""
        while (i < body.length) {
            session.checkBudget()
            val c = body[i]
            if (c == '\'' || c == '"') {
                val end = scanQuotedString(body, i, c, session = session)
                sb.append(body, i, end)
                i = end
                lastSigChar = c; lastIdent = ""
                continue
            }
            if (c == '`') {
                val end = scanTemplateLiteralEnd(body, i, session)
                sb.append(body, i, end)
                i = end
                lastSigChar = '`'; lastIdent = ""
                continue
            }
            if (c == '/' && i + 1 < body.length && body[i + 1] == '/') {
                val nl = body.indexOf('\n', i + 2)
                val end = if (nl < 0) body.length else nl + 1
                sb.append(body, i, end)
                i = end
                continue
            }
            if (c == '/' && i + 1 < body.length && body[i + 1] == '*') {
                val close = body.indexOf("*/", i + 2)
                val end = if (close < 0) body.length else close + 2
                sb.append(body, i, end)
                i = end
                continue
            }
            if (c == '/' && canStartRegexLiteral(lastSigChar, lastIdent)) {
                val end = scanRegexLiteralEnd(body, i, session)
                sb.append(body, i, end)
                i = end
                lastSigChar = '/'; lastIdent = ""
                continue
            }
            if (lastSigChar != '.' && matchesKeywordAt(body, i, "function")) {
                val fnEnd = skipNestedScopeInAsyncScan(body, i, lastSigChar)
                if (fnEnd > i) {
                    sb.append(body, i, fnEnd)
                    i = fnEnd
                    lastSigChar = '}'; lastIdent = ""
                    continue
                }
            }
            if (lastSigChar != '.' && matchesKeywordAt(body, i, "class")) {
                val openBrace = findClassBodyOpenBrace(body, i + 5, session)
                if (openBrace >= 0) {
                    val bodyClose = findMatchingBraceInJs(body, openBrace, session)
                    val copyEnd = (bodyClose + 1).coerceAtMost(body.length)
                    sb.append("class")
                    sb.append(rewriteFreeArgumentsInAsyncBody(body.substring(i + 5, openBrace), argsVar, session))
                    sb.append(body, openBrace, copyEnd)
                    i = copyEnd
                    lastSigChar = '}'; lastIdent = ""
                    continue
                }
            }
            if (isIdentPart(c)) {
                var endId = i + 1
                while (endId < body.length && isIdentPart(body[endId])) endId++
                val ident = body.substring(i, endId)
                val afterId = skipWsAndComments(body, endId)
                val isObjKey = afterId < body.length && body[afterId] == ':' &&
                    (lastSigChar == '{' || lastSigChar == ',')
                if (ident == "arguments" && !c.isDigit() && lastSigChar != '.' && !isObjKey) {
                    sb.append(argsVar)
                    lastSigChar = argsVar.last()
                    lastIdent = argsVar
                } else {
                    sb.append(ident)
                    lastSigChar = ident.last()
                    lastIdent = ident
                }
                i = endId
                continue
            }
            if (!c.isWhitespace()) {
                lastSigChar = c; lastIdent = ""
            }
            sb.append(c)
            i++
        }
        return sb.toString()
    }

    private fun skipNestedScopeInAsyncScan(text: String, idx: Int, lastSigChar: Char): Int {
        if (lastSigChar == '.') return -1
        if (matchesKeywordAt(text, idx, "function")) {
            var cursor = skipWsAndComments(text, idx + 8)
            if (cursor < text.length && text[cursor] == '*') {
                cursor = skipWsAndComments(text, cursor + 1)
            }
            if (cursor < text.length && isIdentPart(text[cursor])) {
                while (cursor < text.length && isIdentPart(text[cursor])) cursor++
                cursor = skipWsAndComments(text, cursor)
            }
            if (cursor < text.length && text[cursor] == '(') {
                val rp = findMatchingParenInJs(text, cursor)
                val lb = skipWsAndComments(text, rp + 1)
                if (lb < text.length && text[lb] == '{') {
                    return (findMatchingBraceInJs(text, lb) + 1).coerceAtMost(text.length)
                }
            }
            return -1
        }
        if (matchesKeywordAt(text, idx, "class")) {
            val openBrace = findClassBodyOpenBrace(text, idx + 5)
            if (openBrace >= 0 && !containsAwaitKeyword(text.substring(idx + 5, openBrace))) {
                return (findMatchingBraceInJs(text, openBrace) + 1).coerceAtMost(text.length)
            }
            return -1
        }
        if (matchesKeywordAt(text, idx, "async")) {
            val k = skipWsAndComments(text, idx + 5)
            if (matchesKeywordAt(text, k, "function")) {
                return skipNestedScopeInAsyncScan(text, k, ';')
            }
            val hasLineBreakAfterAsync = (idx + 5 until k).any { text[it] == '\n' || text[it] == '\r' }
            if (k < text.length && text[k] == '(') {
                val rp = findMatchingParenInJs(text, k)
                val afterP = skipWsAndComments(text, rp + 1)
                if (text.startsWith("=>", afterP)) {
                    val bodyStart = skipWsAndComments(text, afterP + 2)
                    return if (bodyStart < text.length && text[bodyStart] == '{') {
                        (findMatchingBraceInJs(text, bodyStart) + 1).coerceAtMost(text.length)
                    } else {
                        findArrowExprEnd(text, bodyStart)
                    }
                }
            } else if (k < text.length && isIdentPart(text[k])) {
                var idEnd = k + 1
                while (idEnd < text.length && isIdentPart(text[idEnd])) idEnd++
                val afterId = skipWsAndComments(text, idEnd)
                if (text.startsWith("=>", afterId)) {
                    val bodyStart = skipWsAndComments(text, afterId + 2)
                    return if (bodyStart < text.length && text[bodyStart] == '{') {
                        (findMatchingBraceInJs(text, bodyStart) + 1).coerceAtMost(text.length)
                    } else {
                        findArrowExprEnd(text, bodyStart)
                    }
                }
                if (!hasLineBreakAfterAsync && (lastSigChar == '{' || lastSigChar == ',') &&
                    afterId < text.length && text[afterId] == '('
                ) {
                    val rp = findMatchingParenInJs(text, afterId)
                    val lb = skipWsAndComments(text, rp + 1)
                    if (lb < text.length && text[lb] == '{') {
                        return (findMatchingBraceInJs(text, lb) + 1).coerceAtMost(text.length)
                    }
                }
            } else if (!hasLineBreakAfterAsync && (lastSigChar == '{' || lastSigChar == ',') &&
                k < text.length && text[k] == '['
            ) {
                val rb = findMatchingBracketInJs(text, k)
                if (!containsAwaitKeyword(text.substring(k + 1, rb))) {
                    val afterB = skipWsAndComments(text, rb + 1)
                    if (afterB < text.length && text[afterB] == '(') {
                        val rp = findMatchingParenInJs(text, afterB)
                        val lb = skipWsAndComments(text, rp + 1)
                        if (lb < text.length && text[lb] == '{') {
                            return (findMatchingBraceInJs(text, lb) + 1).coerceAtMost(text.length)
                        }
                    }
                }
            }
        }
        return -1
    }

    private fun containsAwaitKeyword(text: String): Boolean {
        var i = 0
        var lastSigChar = ';'
        var lastIdent = ""
        while (i < text.length) {
            val c = text[i]
            if (c == '\'' || c == '"') {
                i = scanQuotedString(text, i, c)
                lastSigChar = c; lastIdent = ""
                continue
            }
            if (c == '`') {
                i = scanTemplateLiteralEnd(text, i)
                lastSigChar = '`'; lastIdent = ""
                continue
            }
            if (c == '/' && i + 1 < text.length && text[i + 1] == '/') {
                i = text.indexOf('\n', i + 2).let { if (it < 0) text.length else it }
                continue
            }
            if (c == '/' && i + 1 < text.length && text[i + 1] == '*') {
                i = text.indexOf("*/", i + 2).let { if (it < 0) text.length else it + 2 }
                continue
            }
            if (c == '/' && canStartRegexLiteral(lastSigChar, lastIdent)) {
                i = scanRegexLiteralEnd(text, i)
                lastSigChar = '/'; lastIdent = ""
                continue
            }
            if (c == '=' && i + 1 < text.length && text[i + 1] == '>') {
                val bodyStart = skipWsAndComments(text, i + 2)
                if (bodyStart < text.length && text[bodyStart] == '{') {
                    i = (findMatchingBraceInJs(text, bodyStart) + 1).coerceAtMost(text.length)
                    lastSigChar = '}'; lastIdent = ""
                    continue
                }
            }
            val nestedEnd = skipNestedScopeInAsyncScan(text, i, lastSigChar)
            if (nestedEnd > i) {
                i = nestedEnd
                lastSigChar = '}'; lastIdent = ""
                continue
            }
            if (isAwaitExpressionKeywordAt(text, i)) {
                return true
            }
            if (isIdentPart(c)) {
                var idEnd = i + 1
                while (idEnd < text.length && isIdentPart(text[idEnd])) idEnd++
                lastIdent = text.substring(i, idEnd)
                lastSigChar = text[idEnd - 1]
                i = idEnd
                continue
            }
            if (!c.isWhitespace()) {
                lastSigChar = c; lastIdent = ""
            }
            i++
        }
        return false
    }

    private fun extractFirstInlineAwait(stmt: String): Pair<String, String>? {
        var i = 0
        var lastSigChar = ';'
        var lastIdent = ""
        while (i < stmt.length) {
            val c = stmt[i]
            if (c == '\'' || c == '"') {
                i = scanQuotedString(stmt, i, c)
                lastSigChar = c; lastIdent = ""
                continue
            }
            if (c == '`') {
                i = scanTemplateLiteralEnd(stmt, i)
                lastSigChar = '`'; lastIdent = ""
                continue
            }
            if (c == '/' && i + 1 < stmt.length && stmt[i + 1] == '/') {
                i = stmt.indexOf('\n', i + 2).let { if (it < 0) stmt.length else it }
                continue
            }
            if (c == '/' && i + 1 < stmt.length && stmt[i + 1] == '*') {
                i = stmt.indexOf("*/", i + 2).let { if (it < 0) stmt.length else it + 2 }
                continue
            }
            if (c == '/' && canStartRegexLiteral(lastSigChar, lastIdent)) {
                i = scanRegexLiteralEnd(stmt, i)
                lastSigChar = '/'; lastIdent = ""
                continue
            }
            if (c == '=' && i + 1 < stmt.length && stmt[i + 1] == '>') {
                val bodyStart = skipWsAndComments(stmt, i + 2)
                if (bodyStart < stmt.length && stmt[bodyStart] == '{') {
                    i = (findMatchingBraceInJs(stmt, bodyStart) + 1).coerceAtMost(stmt.length)
                    lastSigChar = '}'; lastIdent = ""
                    continue
                }
            }
            val nestedEnd = skipNestedScopeInAsyncScan(stmt, i, lastSigChar)
            if (nestedEnd > i) {
                i = nestedEnd
                lastSigChar = '}'; lastIdent = ""
                continue
            }
            if (isAwaitExpressionKeywordAt(stmt, i)) {
                val exprStart = skipWsAndComments(stmt, i + 5)
                var j = exprStart
                var paren = 0
                var bracket = 0
                var brace = 0
                var ternaryDepth = 0
                var innerLastSig = ' '
                var innerLastIdent = ""
                while (j < stmt.length) {
                    val ch = stmt[j]
                    if (ch == '\'' || ch == '"') {
                        j = scanQuotedString(stmt, j, ch)
                        innerLastSig = ch; innerLastIdent = ""
                        continue
                    }
                    if (ch == '`') {
                        j = scanTemplateLiteralEnd(stmt, j)
                        innerLastSig = '`'; innerLastIdent = ""
                        continue
                    }
                    if (ch == '/' && j + 1 < stmt.length && stmt[j + 1] == '/') {
                        j = stmt.indexOf('\n', j + 2).let { if (it < 0) stmt.length else it }
                        continue
                    }
                    if (ch == '/' && j + 1 < stmt.length && stmt[j + 1] == '*') {
                        j = stmt.indexOf("*/", j + 2).let { if (it < 0) stmt.length else it + 2 }
                        continue
                    }
                    if (ch == '/' && canStartRegexLiteral(innerLastSig, innerLastIdent)) {
                        j = scanRegexLiteralEnd(stmt, j)
                        innerLastSig = '/'; innerLastIdent = ""
                        continue
                    }
                    if (ch == '=' && j + 1 < stmt.length && stmt[j + 1] == '>') {
                        val bodyStart = skipWsAndComments(stmt, j + 2)
                        if (bodyStart < stmt.length && stmt[bodyStart] == '{') {
                            j = (findMatchingBraceInJs(stmt, bodyStart) + 1).coerceAtMost(stmt.length)
                            innerLastSig = '}'; innerLastIdent = ""
                            continue
                        }
                    }
                    val innerNestedEnd = skipNestedScopeInAsyncScan(stmt, j, innerLastSig)
                    if (innerNestedEnd > j) {
                        j = innerNestedEnd
                        innerLastSig = '}'; innerLastIdent = ""
                        continue
                    }
                    when (ch) {
                        '(' -> paren++
                        ')' -> { if (paren == 0) break; paren-- }
                        '[' -> bracket++
                        ']' -> { if (bracket == 0) break; bracket-- }
                        '{' -> brace++
                        '}' -> { if (brace == 0) break; brace-- }
                        '?' -> if (paren == 0 && bracket == 0 && brace == 0 &&
                            !(j + 1 < stmt.length && (stmt[j + 1] == '.' || stmt[j + 1] == '?'))
                        ) {
                            ternaryDepth++
                        }
                        ':' -> if (paren == 0 && bracket == 0 && brace == 0) {
                            if (ternaryDepth > 0) ternaryDepth-- else break
                        }
                        ',', ';' -> if (paren == 0 && bracket == 0 && brace == 0) break
                    }
                    if (isIdentPart(ch)) {
                        var idEnd = j + 1
                        while (idEnd < stmt.length && isIdentPart(stmt[idEnd])) idEnd++
                        innerLastIdent = stmt.substring(j, idEnd)
                        innerLastSig = stmt[idEnd - 1]
                        j = idEnd
                        continue
                    }
                    if (!ch.isWhitespace()) {
                        innerLastSig = ch; innerLastIdent = ""
                    }
                    j++
                }
                val rawSlice = stmt.substring(exprStart, j)
                val awaitedExpr = rawSlice.trim()
                if (containsAwaitKeyword(awaitedExpr)) {
                    val nested = extractFirstInlineAwait(awaitedExpr)
                    if (nested != null && nested.first.isNotEmpty() && nested.second != awaitedExpr) {
                        val leadingWs = rawSlice.takeWhile { it.isWhitespace() }
                        val trailingWs = rawSlice.takeLastWhile { it.isWhitespace() }
                        val updatedSlice = leadingWs + nested.second + trailingWs
                        return nested.first to (stmt.substring(0, exprStart) + updatedSlice + stmt.substring(j))
                    }
                }
                val replaced = stmt.substring(0, i) + "__AWAIT_PLACEHOLDER__" + stmt.substring(j)
                return awaitedExpr to replaced
            }
            if (isIdentPart(c)) {
                var idEnd = i + 1
                while (idEnd < stmt.length && isIdentPart(stmt[idEnd])) idEnd++
                lastIdent = stmt.substring(i, idEnd)
                lastSigChar = stmt[idEnd - 1]
                i = idEnd
                continue
            }
            if (!c.isWhitespace()) {
                lastSigChar = c; lastIdent = ""
            }
            i++
        }
        return null
    }

    private fun splitTopLevelStatements(body: String, session: PreprocessSession? = null): List<String> {
        val out = ArrayList<String>()
        var pos = skipWsAndComments(body, 0)
        while (pos < body.length) {
            session?.checkBudget()
            val rawEnd = findStatementEndInJs(body, pos, session = session)
            val end = if (rawEnd <= pos) (pos + 1).coerceAtMost(body.length) else rawEnd
            val stmt = body.substring(pos, end).trim()
            if (stmt.isNotEmpty() && stmt != ";") {
                out.add(stmt)
            }
            pos = skipWsAndComments(body, end)
        }
        return out
    }

    private fun isNewlineContinuation(
        src: String,
        newlinePos: Int,
        lastSigChar: Char,
        prevSigChar: Char,
        lastIdent: String
    ): Boolean {
        val endsWithContinuationOp = when {
            lastSigChar == '?' || lastSigChar == ':' || lastSigChar == ',' || lastSigChar == '.' ||
                lastSigChar == '=' || lastSigChar == '*' || lastSigChar == '%' || lastSigChar == '&' ||
                lastSigChar == '|' || lastSigChar == '^' || lastSigChar == '~' || lastSigChar == '!' ||
                lastSigChar == '<' || lastSigChar == '>' || lastSigChar == '/' -> true
            lastSigChar == '+' && prevSigChar != '+' -> true
            lastSigChar == '-' && prevSigChar != '-' -> true
            lastIdent == "typeof" || lastIdent == "void" || lastIdent == "delete" ||
                lastIdent == "in" || lastIdent == "instanceof" || lastIdent == "new" ||
                lastIdent == "await" || lastIdent == "case" || lastIdent == "else" -> true
            else -> false
        }
        if (endsWithContinuationOp) return true
        var k = newlinePos + 1
        while (k < src.length) {
            val nc = src[k]
            if (nc.isWhitespace()) { k++; continue }
            if (nc == '/' && k + 1 < src.length && src[k + 1] == '/') {
                k = src.indexOf('\n', k + 2).let { if (it < 0) src.length else it + 1 }
                continue
            }
            if (nc == '/' && k + 1 < src.length && src[k + 1] == '*') {
                k = src.indexOf("*/", k + 2).let { if (it < 0) src.length else it + 2 }
                continue
            }
            return nc == '.' || nc == '?' || nc == ':' || nc == ',' ||
                src.startsWith("&&", k) || src.startsWith("||", k) || src.startsWith("=>", k)
        }
        return false
    }

    private fun scanStatementBoundary(
        src: String,
        start: Int,
        includeTerminatorSemicolonAndBlock: Boolean,
        session: PreprocessSession? = null
    ): Int {
        var i = start
        var paren = 0
        var bracket = 0
        var brace = 0
        var prevSigChar = '\u0000'
        var lastSigChar = ';'
        var lastIdent = ""
        while (i < src.length) {
            session?.checkBudget()
            val c = src[i]
            if (c == '\'' || c == '"') {
                i = scanQuotedString(src, i, c, session = session)
                prevSigChar = lastSigChar; lastSigChar = c; lastIdent = ""
                continue
            }
            if (c == '`') {
                i = scanTemplateLiteralEnd(src, i, session)
                prevSigChar = lastSigChar; lastSigChar = '"'; lastIdent = ""
                continue
            }
            if (c == '/' && i + 1 < src.length && src[i + 1] == '/') {
                i = src.indexOf('\n', i + 2).let { if (it < 0) src.length else it }
                continue
            }
            if (c == '/' && i + 1 < src.length && src[i + 1] == '*') {
                i = src.indexOf("*/", i + 2).let { if (it < 0) src.length else it + 2 }
                continue
            }
            if (c == '/' && canStartRegexLiteral(lastSigChar, lastIdent)) {
                i = scanRegexLiteralEnd(src, i, session)
                prevSigChar = lastSigChar; lastSigChar = '/'; lastIdent = ""
                continue
            }
            when (c) {
                '(' -> paren++
                ')' -> if (paren > 0) paren--
                '[' -> bracket++
                ']' -> if (bracket > 0) bracket--
                '{' -> brace++
                '}' -> if (brace > 0) brace-- else if (paren == 0 && bracket == 0) return i
                ';' -> if (paren == 0 && bracket == 0 && brace == 0) {
                    return if (includeTerminatorSemicolonAndBlock) i + 1 else i
                }
                '\n' -> if (paren == 0 && bracket == 0 && brace == 0 &&
                    !isNewlineContinuation(src, i, lastSigChar, prevSigChar, lastIdent)
                ) {
                    return i
                }
            }
            if (isIdentPart(c)) {
                var idEnd = i + 1
                while (idEnd < src.length && isIdentPart(src[idEnd])) idEnd++
                lastIdent = src.substring(i, idEnd)
                prevSigChar = lastSigChar
                lastSigChar = src[idEnd - 1]
                i = idEnd
                continue
            }
            if (!c.isWhitespace()) {
                prevSigChar = lastSigChar
                lastSigChar = c
                lastIdent = ""
            }
            i++
        }
        return src.length
    }

    private fun findStatementExprEnd(src: String, start: Int): Int =
        scanStatementBoundary(src, start, includeTerminatorSemicolonAndBlock = false)

    private fun findArrowExprEnd(src: String, start: Int, session: PreprocessSession? = null): Int {
        var i = start
        var paren = 0
        var bracket = 0
        var brace = 0
        var ternaryDepth = 0
        var prevSigChar = '\u0000'
        var lastSigChar = ';'
        var lastIdent = ""
        while (i < src.length) {
            session?.checkBudget()
            val c = src[i]
            if (c == '\'' || c == '"') {
                i = scanQuotedString(src, i, c, session = session)
                prevSigChar = lastSigChar; lastSigChar = c; lastIdent = ""
                continue
            }
            if (c == '`') {
                i = scanTemplateLiteralEnd(src, i, session)
                prevSigChar = lastSigChar; lastSigChar = '"'; lastIdent = ""
                continue
            }
            if (c == '/' && i + 1 < src.length && src[i + 1] == '/') {
                i = src.indexOf('\n', i + 2).let { if (it < 0) src.length else it }
                continue
            }
            if (c == '/' && i + 1 < src.length && src[i + 1] == '*') {
                i = src.indexOf("*/", i + 2).let { if (it < 0) src.length else it + 2 }
                continue
            }
            if (c == '/' && canStartRegexLiteral(lastSigChar, lastIdent)) {
                i = scanRegexLiteralEnd(src, i, session)
                prevSigChar = lastSigChar; lastSigChar = '/'; lastIdent = ""
                continue
            }
            when (c) {
                '(' -> paren++
                ')' -> if (paren == 0) return i else paren--
                '[' -> bracket++
                ']' -> if (bracket == 0) return i else bracket--
                '{' -> brace++
                '}' -> if (brace == 0) return i else brace--
                '?' -> {
                    if (i + 1 < src.length && src[i + 1] == '?') {
                        prevSigChar = lastSigChar; lastSigChar = '?'; lastIdent = ""
                        i += 2
                        continue
                    }
                    if (i + 1 < src.length && src[i + 1] == '.' && !(i + 2 < src.length && src[i + 2].isDigit())) {
                        prevSigChar = lastSigChar; lastSigChar = '.'; lastIdent = ""
                        i += 2
                        continue
                    }
                    if (paren == 0 && bracket == 0 && brace == 0) {
                        ternaryDepth++
                    }
                }
                ':' -> if (paren == 0 && bracket == 0 && brace == 0) {
                    if (ternaryDepth > 0) ternaryDepth-- else return i
                }
                ',', ';' -> if (paren == 0 && bracket == 0 && brace == 0) return i
                '\n' -> if (paren == 0 && bracket == 0 && brace == 0 &&
                    !isNewlineContinuation(src, i, lastSigChar, prevSigChar, lastIdent)
                ) {
                    return i
                }
            }
            if (isIdentPart(c)) {
                var idEnd = i + 1
                while (idEnd < src.length && isIdentPart(src[idEnd])) idEnd++
                lastIdent = src.substring(i, idEnd)
                prevSigChar = lastSigChar
                lastSigChar = src[idEnd - 1]
                i = idEnd
                continue
            }
            if (!c.isWhitespace()) {
                prevSigChar = lastSigChar
                lastSigChar = c
                lastIdent = ""
            }
            i++
        }
        return src.length
    }

    private fun scanQuotedString(
        src: String,
        start: Int,
        quote: Char,
        maxEnd: Int = src.length,
        session: PreprocessSession? = null
    ): Int {
        var i = start + 1
        val limit = maxEnd.coerceAtMost(src.length)
        while (i < limit) {
            session?.checkBudget()
            val c = src[i]
            if (c == '\\') { i += 2; continue }
            if (c == quote) return i + 1
            i++
        }
        return limit
    }

    private fun scanTemplateLiteralEnd(src: String, start: Int, session: PreprocessSession? = null): Int {
        var i = start + 1
        while (i < src.length) {
            session?.checkBudget()
            val c = src[i]
            if (c == '\\') { i += 2; continue }
            if (c == '$' && i + 1 < src.length && src[i + 1] == '{') {
                val close = findMatchingBraceInJs(src, i + 1, session)
                i = (close + 1).coerceAtMost(src.length)
                continue
            }
            if (c == '`') return i + 1
            i++
        }
        return src.length
    }

    private fun scanRegexLiteralEnd(src: String, start: Int, session: PreprocessSession? = null): Int {
        var i = start + 1
        var inCharClass = false
        while (i < src.length) {
            session?.checkBudget()
            val c = src[i]
            if (c == '\\') { i += 2; continue }
            if (c == '[') inCharClass = true
            else if (c == ']' && inCharClass) inCharClass = false
            else if (c == '/' && !inCharClass) {
                i++
                while (i < src.length && src[i].isLetter()) i++
                return i
            }
            if (c == '\n') return start + 1
            i++
        }
        return src.length
    }

    private fun canStartRegexLiteral(prevSigChar: Char, prevIdent: String): Boolean {
        if (prevIdent in setOf(
                "return", "typeof", "throw", "case", "in", "instanceof", "delete", "void", "else",
                "yield", "await", "of", "do", "default"
            )
        ) {
            return true
        }
        return prevSigChar in charArrayOf('(', '[', '{', ',', ';', '=', ':', '?', '&', '|', '!', '~', '+', '-', '*', '/', '%', '<', '>', '^')
    }

    private fun findMatchingBraceInJs(src: String, openIdx: Int, session: PreprocessSession? = null): Int =
        findMatchingPairInJs(src, openIdx, '{', '}', session)

    private fun findMatchingParenInJs(src: String, openIdx: Int, session: PreprocessSession? = null): Int =
        findMatchingPairInJs(src, openIdx, '(', ')', session)

    private fun findMatchingBracketInJs(src: String, openIdx: Int, session: PreprocessSession? = null): Int =
        findMatchingPairInJs(src, openIdx, '[', ']', session)

    private fun findMatchingPairInJs(
        src: String,
        openIdx: Int,
        open: Char,
        close: Char,
        session: PreprocessSession? = null
    ): Int {
        var depth = 0
        var i = openIdx
        var lastSigChar: Char = ';'
        var lastIdent = ""
        while (i < src.length) {
            session?.checkBudget()
            val c = src[i]
            if (c == '\'' || c == '"') {
                i = scanQuotedString(src, i, c, session = session)
                lastSigChar = c
                lastIdent = ""
                continue
            }
            if (c == '`') {
                i = scanTemplateLiteralEnd(src, i, session)
                lastSigChar = '"'
                lastIdent = ""
                continue
            }
            if (c == '/' && i + 1 < src.length && src[i + 1] == '/') {
                i = src.indexOf('\n', i + 2).let { if (it < 0) src.length else it }
                continue
            }
            if (c == '/' && i + 1 < src.length && src[i + 1] == '*') {
                i = src.indexOf("*/", i + 2).let { if (it < 0) src.length else it + 2 }
                continue
            }
            if (c == '/' && canStartRegexLiteral(lastSigChar, lastIdent)) {
                i = scanRegexLiteralEnd(src, i, session)
                lastSigChar = '/'
                lastIdent = ""
                continue
            }
            if (c == open) {
                depth++
                lastSigChar = c
                lastIdent = ""
            } else if (c == close) {
                depth--
                if (depth == 0) return i
                lastSigChar = c
                lastIdent = ""
            } else if (isIdentPart(c)) {
                var endId = i + 1
                while (endId < src.length && isIdentPart(src[endId])) endId++
                lastIdent = src.substring(i, endId)
                lastSigChar = src[endId - 1]
                i = endId
                continue
            } else if (!c.isWhitespace()) {
                lastSigChar = c
                lastIdent = ""
            }
            i++
        }
        return src.length
    }

    private fun splitTopLevelArgs(raw: String, session: PreprocessSession? = null): List<String> {
        val out = ArrayList<String>()
        var start = 0
        var i = 0
        var paren = 0
        var bracket = 0
        var brace = 0
        while (i < raw.length) {
            session?.checkBudget()
            val c = raw[i]
            if (c == '\'' || c == '"') { i = scanQuotedString(raw, i, c, session = session); continue }
            if (c == '`') { i = scanTemplateLiteralEnd(raw, i, session); continue }
            if (c == '/' && i + 1 < raw.length && raw[i + 1] == '/') {
                i = raw.indexOf('\n', i + 2).let { if (it < 0) raw.length else it + 1 }
                continue
            }
            if (c == '/' && i + 1 < raw.length && raw[i + 1] == '*') {
                i = raw.indexOf("*/", i + 2).let { if (it < 0) raw.length else it + 2 }
                continue
            }
            when (c) {
                '(' -> paren++
                ')' -> if (paren > 0) paren--
                '[' -> bracket++
                ']' -> if (bracket > 0) bracket--
                '{' -> brace++
                '}' -> if (brace > 0) brace--
                ',' -> if (paren == 0 && bracket == 0 && brace == 0) {
                    out.add(raw.substring(start, i))
                    start = i + 1
                }
            }
            i++
        }
        out.add(raw.substring(start))
        return out
    }

    private fun findTopLevelAssignEq(raw: String, session: PreprocessSession? = null): Int {
        var i = 0
        var paren = 0
        var bracket = 0
        var brace = 0
        while (i < raw.length) {
            session?.checkBudget()
            val c = raw[i]
            if (c == '\'' || c == '"') { i = scanQuotedString(raw, i, c, session = session); continue }
            if (c == '`') { i = scanTemplateLiteralEnd(raw, i, session); continue }
            if (c == '/' && i + 1 < raw.length && raw[i + 1] == '/') {
                i = raw.indexOf('\n', i + 2).let { if (it < 0) raw.length else it + 1 }
                continue
            }
            if (c == '/' && i + 1 < raw.length && raw[i + 1] == '*') {
                i = raw.indexOf("*/", i + 2).let { if (it < 0) raw.length else it + 2 }
                continue
            }
            if (c == '=' && paren == 0 && bracket == 0 && brace == 0) {
                val prev = if (i > 0) raw[i - 1] else '\u0000'
                val next = if (i + 1 < raw.length) raw[i + 1] else '\u0000'
                if (prev != '!' && prev != '=' && prev != '<' && prev != '>' && next != '=' && next != '>') {
                    return i
                }
            }
            when (c) {
                '(' -> paren++
                ')' -> if (paren > 0) paren--
                '[' -> bracket++
                ']' -> if (bracket > 0) bracket--
                '{' -> brace++
                '}' -> if (brace > 0) brace--
            }
            i++
        }
        return -1
    }

    private fun findTopLevelChar(raw: String, ch: Char, session: PreprocessSession? = null): Int {
        var i = 0
        var paren = 0
        var bracket = 0
        var brace = 0
        while (i < raw.length) {
            session?.checkBudget()
            val c = raw[i]
            if (c == '\'' || c == '"') { i = scanQuotedString(raw, i, c, session = session); continue }
            if (c == '`') { i = scanTemplateLiteralEnd(raw, i, session); continue }
            if (c == '/' && i + 1 < raw.length && raw[i + 1] == '/') {
                i = raw.indexOf('\n', i + 2).let { if (it < 0) raw.length else it + 1 }
                continue
            }
            if (c == '/' && i + 1 < raw.length && raw[i + 1] == '*') {
                i = raw.indexOf("*/", i + 2).let { if (it < 0) raw.length else it + 2 }
                continue
            }
            if (c == ch && paren == 0 && bracket == 0 && brace == 0) return i
            when (c) {
                '(' -> paren++
                ')' -> if (paren > 0) paren--
                '[' -> bracket++
                ']' -> if (bracket > 0) bracket--
                '{' -> brace++
                '}' -> if (brace > 0) brace--
            }
            i++
        }
        return -1
    }

    private fun skipWs(src: String, start: Int): Int {
        var i = start
        while (i < src.length && src[i].isWhitespace()) i++
        return i
    }

    private fun isIdentPart(c: Char): Boolean = c.isLetterOrDigit() || c == '_' || c == '$'

    private fun rewritePrivateIdentifiers(body: String, className: String, session: PreprocessSession? = null): String {
        if (!body.contains('#')) return body
        val prefix = "__priv_${className}_"
        val sb = StringBuilder(body.length)
        var i = 0
        while (i < body.length) {
            session?.checkBudget()
            val c = body[i]
            if (c == '\'' || c == '"') {
                val end = scanQuotedString(body, i, c, session = session)
                sb.append(body, i, end)
                i = end
                continue
            }
            if (c == '`') {
                val end = scanTemplateLiteralEnd(body, i, session)
                sb.append(body, i, end)
                i = end
                continue
            }
            if (c == '/' && i + 1 < body.length && body[i + 1] == '/') {
                val end = body.indexOf('\n', i + 2).let { if (it < 0) body.length else it }
                sb.append(body, i, end)
                i = end
                continue
            }
            if (c == '/' && i + 1 < body.length && body[i + 1] == '*') {
                val end = body.indexOf("*/", i + 2).let { if (it < 0) body.length else it + 2 }
                sb.append(body, i, end)
                i = end
                continue
            }
            if (c == '#' && i + 1 < body.length && isIdentPart(body[i + 1])) {
                var j = i + 1
                while (j < body.length && isIdentPart(body[j])) j++
                sb.append(prefix).append(body, i + 1, j)
                i = j
                continue
            }
            sb.append(c)
            i++
        }
        return sb.toString()
    }

    private fun tryTransformForOf(src: String, startIdx: Int, depth: Int, session: PreprocessSession): Pair<String, Int>? {
        session.checkBudget()
        var i = skipWs(src, startIdx + 3)
        if (i >= src.length || src[i] != '(') return null
        val closeParen = findMatchingParenInJs(src, i, session)
        if (closeParen >= src.length) return null
        val header = src.substring(i + 1, closeParen).trim()
        val ofIdx = findTopLevelKeywordOf(header, session)
        if (ofIdx < 0) return null

        val lhsRaw = header.substring(0, ofIdx).trim()
        val iterExpr = preprocessInternal(header.substring(ofIdx + 2).trim(), depth + 1, session)
        val afterParen = skipWs(src, closeParen + 1)
        val (rawBody, bodyEnd) = if (afterParen < src.length && src[afterParen] == '{') {
            val closeB = findMatchingBraceInJs(src, afterParen, session)
            src.substring(afterParen + 1, closeB) to (closeB + 1).coerceAtMost(src.length)
        } else {
            val stmtEnd = findStatementEndInJs(src, afterParen, session = session)
            src.substring(afterParen, stmtEnd) to stmtEnd
        }

        val arrVar = session.nextTemp("__forOfArr")
        val idxVar = session.nextTemp("__forOfIdx")
        val declKw = when {
            lhsRaw.startsWith("const") && lhsRaw.length > 5 && (lhsRaw[5].isWhitespace() || lhsRaw[5] == '{' || lhsRaw[5] == '[') -> "const"
            lhsRaw.startsWith("let") && lhsRaw.length > 3 && (lhsRaw[3].isWhitespace() || lhsRaw[3] == '{' || lhsRaw[3] == '[') -> "let"
            lhsRaw.startsWith("var") && lhsRaw.length > 3 && (lhsRaw[3].isWhitespace() || lhsRaw[3] == '{' || lhsRaw[3] == '[') -> "var"
            else -> null
        }
        val declAssign = if (declKw != null) {
            val target = lhsRaw.substring(declKw.length).trim()
            if (target.startsWith("{") || target.startsWith("[")) {
                val outKw = if (declKw == "var") "var" else "let"
                val isArr = target.startsWith("[")
                val closeIdx = if (isArr) findMatchingBracketInJs(target, 0, session) else findMatchingBraceInJs(target, 0, session)
                val frags = ArrayList<String>()
                if (closeIdx == target.length - 1 &&
                    appendDestructuringFragments(frags, isArr, target.substring(1, closeIdx), "$arrVar[$idxVar]", depth, session, patternDepth = 0) &&
                    frags.isNotEmpty()
                ) {
                    "$outKw ${frags.joinToString(", ")};"
                } else {
                    preprocessInternal("$declKw $target = $arrVar[$idxVar];", depth + 1, session)
                }
            } else {
                "$declKw $target = $arrVar[$idxVar];"
            }
        } else {
            "$lhsRaw = $arrVar[$idxVar];"
        }
        val transformedBody = preprocessInternal(rawBody, depth + 1, session)
        val out = "{ var $arrVar = __njsToArray($iterExpr); for (var $idxVar = 0; $idxVar < $arrVar.length; $idxVar++) { $declAssign $transformedBody } }"
        return out to bodyEnd
    }

    private fun findTopLevelKeywordOf(header: String, session: PreprocessSession? = null): Int {
        var paren = 0
        var bracket = 0
        var brace = 0
        var i = 0
        while (i + 2 < header.length) {
            session?.checkBudget()
            val c = header[i]
            if (c == '\'' || c == '"') { i = scanQuotedString(header, i, c, session = session); continue }
            if (c == '`') { i = scanTemplateLiteralEnd(header, i, session); continue }
            when (c) {
                '(' -> paren++
                ')' -> if (paren > 0) paren--
                '[' -> bracket++
                ']' -> if (bracket > 0) bracket--
                '{' -> brace++
                '}' -> if (brace > 0) brace--
                'o' -> if (paren == 0 && bracket == 0 && brace == 0 &&
                    header.startsWith("of", i) &&
                    (i == 0 || header[i - 1].isWhitespace() || header[i - 1] == ']' || header[i - 1] == '}') &&
                    i + 2 < header.length &&
                    (header[i + 2].isWhitespace() || header[i + 2] == '[' || header[i + 2] == '{' || header[i + 2] == '(')
                ) {
                    return i
                }
            }
            i++
        }
        return -1
    }

    private fun matchesKeywordAt(src: String, pos: Int, keyword: String): Boolean {
        if (pos < 0 || pos + keyword.length > src.length) return false
        if (!src.startsWith(keyword, pos)) return false
        if (pos > 0 && isIdentPart(src[pos - 1])) return false
        val end = pos + keyword.length
        return end >= src.length || !isIdentPart(src[end])
    }

    private fun skipWsAndComments(src: String, start: Int): Int {
        var i = start
        while (i < src.length) {
            if (src[i].isWhitespace()) {
                i++
            } else if (src[i] == '/' && i + 1 < src.length && src[i + 1] == '/') {
                val nl = src.indexOf('\n', i + 2)
                i = if (nl < 0) src.length else nl + 1
            } else if (src[i] == '/' && i + 1 < src.length && src[i + 1] == '*') {
                val end = src.indexOf("*/", i + 2)
                i = if (end < 0) src.length else end + 2
            } else {
                break
            }
        }
        return i
    }

    private fun findStatementEndInJs(
        src: String,
        start: Int,
        depth: Int = 0,
        session: PreprocessSession? = null
    ): Int {
        session?.checkBudget()
        val pos = skipWsAndComments(src, start)
        if (pos >= src.length || depth > 64) {
            return scanStatementBoundary(src, pos.coerceAtMost(src.length), includeTerminatorSemicolonAndBlock = true, session = session)
        }
        val c = src[pos]
        if (c == '{') {
            return (findMatchingBraceInJs(src, pos, session) + 1).coerceAtMost(src.length)
        }
        if (c == ';') return pos + 1
        if (matchesKeywordAt(src, pos, "if")) {
            val lp = skipWsAndComments(src, pos + 2)
            if (lp < src.length && src[lp] == '(') {
                val rp = findMatchingParenInJs(src, lp, session)
                val consEnd = findStatementEndInJs(src, rp + 1, depth + 1, session)
                val afterCons = skipWsAndComments(src, consEnd)
                if (matchesKeywordAt(src, afterCons, "else")) {
                    return findStatementEndInJs(src, afterCons + 4, depth + 1, session)
                }
                return consEnd
            }
        }
        if (matchesKeywordAt(src, pos, "for")) {
            var lp = skipWsAndComments(src, pos + 3)
            if (matchesKeywordAt(src, lp, "await")) {
                lp = skipWsAndComments(src, lp + 5)
            }
            if (lp < src.length && src[lp] == '(') {
                val rp = findMatchingParenInJs(src, lp, session)
                return findStatementEndInJs(src, rp + 1, depth + 1, session)
            }
        }
        if (matchesKeywordAt(src, pos, "while") || matchesKeywordAt(src, pos, "with")) {
            val kwLen = if (src.startsWith("while", pos)) 5 else 4
            val lp = skipWsAndComments(src, pos + kwLen)
            if (lp < src.length && src[lp] == '(') {
                val rp = findMatchingParenInJs(src, lp, session)
                return findStatementEndInJs(src, rp + 1, depth + 1, session)
            }
        }
        if (matchesKeywordAt(src, pos, "do")) {
            val bodyEnd = findStatementEndInJs(src, pos + 2, depth + 1, session)
            val afterBody = skipWsAndComments(src, bodyEnd)
            if (matchesKeywordAt(src, afterBody, "while")) {
                val lp = skipWsAndComments(src, afterBody + 5)
                if (lp < src.length && src[lp] == '(') {
                    val rp = findMatchingParenInJs(src, lp, session)
                    val afterParen = skipWsAndComments(src, rp + 1)
                    return if (afterParen < src.length && src[afterParen] == ';') afterParen + 1 else (rp + 1).coerceAtMost(src.length)
                }
            }
            return bodyEnd
        }
        if (matchesKeywordAt(src, pos, "switch")) {
            val lp = skipWsAndComments(src, pos + 6)
            if (lp < src.length && src[lp] == '(') {
                val rp = findMatchingParenInJs(src, lp, session)
                val lb = skipWsAndComments(src, rp + 1)
                if (lb < src.length && src[lb] == '{') {
                    return (findMatchingBraceInJs(src, lb, session) + 1).coerceAtMost(src.length)
                }
            }
        }
        if (matchesKeywordAt(src, pos, "try")) {
            val lb = skipWsAndComments(src, pos + 3)
            if (lb < src.length && src[lb] == '{') {
                var end = (findMatchingBraceInJs(src, lb, session) + 1).coerceAtMost(src.length)
                var next = skipWsAndComments(src, end)
                if (matchesKeywordAt(src, next, "catch")) {
                    var catchBlock = skipWsAndComments(src, next + 5)
                    if (catchBlock < src.length && src[catchBlock] == '(') {
                        catchBlock = skipWsAndComments(src, findMatchingParenInJs(src, catchBlock, session) + 1)
                    }
                    if (catchBlock < src.length && src[catchBlock] == '{') {
                        end = (findMatchingBraceInJs(src, catchBlock, session) + 1).coerceAtMost(src.length)
                        next = skipWsAndComments(src, end)
                    }
                }
                if (matchesKeywordAt(src, next, "finally")) {
                    val finBlock = skipWsAndComments(src, next + 7)
                    if (finBlock < src.length && src[finBlock] == '{') {
                        end = (findMatchingBraceInJs(src, finBlock, session) + 1).coerceAtMost(src.length)
                    }
                }
                return end
            }
        }
        if (matchesKeywordAt(src, pos, "async") && matchesKeywordAt(src, skipWsAndComments(src, pos + 5), "function")) {
            val fnPos = skipWsAndComments(src, pos + 5)
            return findFunctionDeclEnd(src, fnPos, session)
        }
        if (matchesKeywordAt(src, pos, "function")) {
            return findFunctionDeclEnd(src, pos, session)
        }
        if (matchesKeywordAt(src, pos, "class")) {
            val lb = findClassBodyOpenBrace(src, pos + 5, session)
            if (lb >= 0) {
                return (findMatchingBraceInJs(src, lb, session) + 1).coerceAtMost(src.length)
            }
        }
        if (isIdentPart(c)) {
            var idEnd = pos + 1
            while (idEnd < src.length && isIdentPart(src[idEnd])) idEnd++
            val colon = skipWsAndComments(src, idEnd)
            if (colon < src.length && src[colon] == ':') {
                return findStatementEndInJs(src, colon + 1, depth + 1, session)
            }
        }
        return scanStatementBoundary(src, pos, includeTerminatorSemicolonAndBlock = true, session = session)
    }

    private fun findFunctionDeclEnd(src: String, fnKeywordPos: Int, session: PreprocessSession? = null): Int {
        var cursor = skipWsAndComments(src, fnKeywordPos + 8)
        if (cursor < src.length && src[cursor] == '*') {
            cursor = skipWsAndComments(src, cursor + 1)
        }
        if (cursor < src.length && isIdentPart(src[cursor])) {
            while (cursor < src.length && isIdentPart(src[cursor])) cursor++
            cursor = skipWsAndComments(src, cursor)
        }
        if (cursor < src.length && src[cursor] == '(') {
            val rp = findMatchingParenInJs(src, cursor, session)
            val lb = skipWsAndComments(src, rp + 1)
            if (lb < src.length && src[lb] == '{') {
                return (findMatchingBraceInJs(src, lb, session) + 1).coerceAtMost(src.length)
            }
        }
        return scanStatementBoundary(src, fnKeywordPos, includeTerminatorSemicolonAndBlock = true, session = session)
    }

    private fun findClassBodyOpenBrace(src: String, start: Int, session: PreprocessSession? = null): Int {
        var i = start
        var p = 0
        var b = 0
        while (i < src.length) {
            session?.checkBudget()
            val ch = src[i]
            if (ch == '\'' || ch == '"') { i = scanQuotedString(src, i, ch, session = session); continue }
            if (ch == '`') { i = scanTemplateLiteralEnd(src, i, session); continue }
            if (ch == '/' && i + 1 < src.length && src[i + 1] == '/') {
                i = src.indexOf('\n', i + 2).let { if (it < 0) src.length else it }
                continue
            }
            if (ch == '/' && i + 1 < src.length && src[i + 1] == '*') {
                i = src.indexOf("*/", i + 2).let { if (it < 0) src.length else it + 2 }
                continue
            }
            when (ch) {
                '(' -> p++
                ')' -> if (p > 0) p--
                '[' -> b++
                ']' -> if (b > 0) b--
                '{' -> if (p == 0 && b == 0) return i
                ';' -> if (p == 0 && b == 0) return -1
            }
            i++
        }
        return -1
    }

    private class RegexTrackedBuffer(capacity: Int = 64) {
        val sb = StringBuilder(capacity)
        private val regexStartByLastIdx = HashMap<Int, Int>()
        private val regexLastIndices = ArrayList<Int>()
        private val commentStartByLastIdx = HashMap<Int, Int>()
        private val commentLastIndices = ArrayList<Int>()

        val length: Int get() = sb.length

        fun append(c: Char): RegexTrackedBuffer { sb.append(c); return this }
        fun append(s: String): RegexTrackedBuffer { sb.append(s); return this }
        fun append(s: CharSequence, start: Int, end: Int): RegexTrackedBuffer { sb.append(s, start, end); return this }

        fun appendRegex(s: CharSequence, start: Int, end: Int): RegexTrackedBuffer {
            val sbStart = sb.length
            sb.append(s, start, end)
            if (end > start + 1) {
                val lastIdx = sb.length - 1
                regexStartByLastIdx[lastIdx] = sbStart
                regexLastIndices.add(lastIdx)
            }
            return this
        }

        fun appendComment(s: CharSequence, start: Int, end: Int): RegexTrackedBuffer {
            val sbStart = sb.length
            sb.append(s, start, end)
            if (end > start) {
                val lastIdx = sb.length - 1
                commentStartByLastIdx[lastIdx] = sbStart
                commentLastIndices.add(lastIdx)
            }
            return this
        }

        fun appendTracked(other: RegexTrackedBuffer): RegexTrackedBuffer {
            val offset = sb.length
            sb.append(other.sb)
            for (lastIdx in other.regexLastIndices) {
                val shiftedLast = offset + lastIdx
                regexStartByLastIdx[shiftedLast] = offset + other.regexStartByLastIdx.getValue(lastIdx)
                regexLastIndices.add(shiftedLast)
            }
            for (lastIdx in other.commentLastIndices) {
                val shiftedLast = offset + lastIdx
                commentStartByLastIdx[shiftedLast] = offset + other.commentStartByLastIdx.getValue(lastIdx)
                commentLastIndices.add(shiftedLast)
            }
            return this
        }

        fun slice(start: Int, end: Int): RegexTrackedBuffer {
            val out = RegexTrackedBuffer((end - start).coerceAtLeast(16))
            out.sb.append(sb, start, end)
            copyTrackedRange(regexLastIndices, regexStartByLastIdx, out.regexLastIndices, out.regexStartByLastIdx, start, end)
            copyTrackedRange(commentLastIndices, commentStartByLastIdx, out.commentLastIndices, out.commentStartByLastIdx, start, end)
            return out
        }

        fun truncate(newLen: Int) {
            sb.setLength(newLen)
            truncateTracked(regexLastIndices, regexStartByLastIdx, newLen)
            truncateTracked(commentLastIndices, commentStartByLastIdx, newLen)
        }

        private fun copyTrackedRange(
            srcIndices: ArrayList<Int>,
            srcMap: HashMap<Int, Int>,
            dstIndices: ArrayList<Int>,
            dstMap: HashMap<Int, Int>,
            start: Int,
            end: Int
        ) {
            if (srcIndices.isEmpty()) return
            val pos = srcIndices.binarySearch(start).let { if (it < 0) -(it + 1) else it }
            for (k in pos until srcIndices.size) {
                val lastIdx = srcIndices[k]
                if (lastIdx >= end) break
                val itemStart = srcMap.getValue(lastIdx)
                if (itemStart >= start) {
                    val shifted = lastIdx - start
                    dstMap[shifted] = itemStart - start
                    dstIndices.add(shifted)
                }
            }
        }

        private fun truncateTracked(indices: ArrayList<Int>, map: HashMap<Int, Int>, newLen: Int) {
            while (indices.isNotEmpty() && indices.last() >= newLen) {
                map.remove(indices.removeAt(indices.lastIndex))
            }
        }

        fun regexStartAtLast(idx: Int): Int? = regexStartByLastIdx[idx]
        fun commentStartAtLast(idx: Int): Int? = commentStartByLastIdx[idx]
    }

    private fun transformModernOperatorsPass(src: String, session: PreprocessSession): String {
        if (!src.contains("?.") && !src.contains("??") && !src.contains("||=") && !src.contains("&&=")) {
            return src
        }
        var current = transformOptionalChainingAndLogicalAssignBuf(src, session).sb.toString()
        if (current.contains("??")) {
            current = transformNullishCoalescingBuf(current, session).sb.toString()
        }
        return current
    }

    private fun transformOptionalChainingAndLogicalAssignBuf(src: String, session: PreprocessSession): RegexTrackedBuffer {
        val buf = RegexTrackedBuffer(src.length)
        var i = 0
        val len = src.length
        var lastSigChar: Char = ';'
        var lastIdent = ""
        while (i < len) {
            session.checkBudget()
            val c = src[i]
            if (c == '\'' || c == '"') {
                val end = scanQuotedString(src, i, c, session = session)
                buf.append(src, i, end)
                i = end
                lastSigChar = c
                lastIdent = ""
                continue
            }
            if (c == '`') {
                val end = scanTemplateLiteralEnd(src, i, session)
                buf.append(src, i, end)
                i = end
                lastSigChar = '"'
                lastIdent = ""
                continue
            }
            if (c == '/' && i + 1 < len && src[i + 1] == '/') {
                val end = src.indexOf('\n', i + 2).let { if (it < 0) len else it }
                buf.appendComment(src, i, end)
                i = end
                continue
            }
            if (c == '/' && i + 1 < len && src[i + 1] == '*') {
                val end = src.indexOf("*/", i + 2).let { if (it < 0) len else it + 2 }
                buf.appendComment(src, i, end)
                i = end
                continue
            }
            if (c == '/' && canStartRegexLiteral(lastSigChar, lastIdent)) {
                val end = scanRegexLiteralEnd(src, i, session)
                buf.appendRegex(src, i, end)
                i = end
                lastSigChar = '/'
                lastIdent = ""
                continue
            }
            // Optional chaining: a?.b, a?.[k], a?.(args), including `delete a?.b?.c`
            if (c == '?' && i + 1 < len && src[i + 1] == '.' && !(i + 2 < len && src[i + 2].isDigit())) {
                val recvBuf = extractLeftMemberBase(buf)
                if (recvBuf != null) {
                    val isDeleteOp = extractTrailingDeleteKeyword(buf)
                    val chainSteps = ArrayList<Triple<String, Boolean, RegexTrackedBuffer>>() // kind (.|[]|()), isOptional, content
                    var cursor = i
                    while (cursor < len) {
                        session.checkBudget()
                        val nextDot = skipWsAndComments(src, cursor)
                        val stepStart = if (nextDot < len && (src[nextDot] == '?' || (src[nextDot] == '.' && !src.startsWith("...", nextDot)))) {
                            nextDot
                        } else {
                            cursor
                        }
                        if (src[stepStart] == '?' && stepStart + 1 < len && src[stepStart + 1] == '.' && !(stepStart + 2 < len && src[stepStart + 2].isDigit())) {
                            cursor = stepStart + 2
                            when {
                                cursor < len && src[cursor] == '[' -> {
                                    val closeB = findMatchingBracketInJs(src, cursor, session)
                                    val idx = transformOptionalChainingAndLogicalAssignBuf(src.substring(cursor + 1, closeB), session)
                                    chainSteps.add(Triple("[]", true, idx))
                                    cursor = (closeB + 1).coerceAtMost(len)
                                }
                                cursor < len && src[cursor] == '(' -> {
                                    val closeP = findMatchingParenInJs(src, cursor, session)
                                    val args = transformOptionalChainingAndLogicalAssignBuf(src.substring(cursor + 1, closeP), session)
                                    chainSteps.add(Triple("()", true, args))
                                    cursor = (closeP + 1).coerceAtMost(len)
                                }
                                else -> {
                                    val idStart = cursor
                                    while (cursor < len && isIdentPart(src[cursor])) cursor++
                                    val propBuf = RegexTrackedBuffer(cursor - idStart).apply { append(src, idStart, cursor) }
                                    chainSteps.add(Triple(".", true, propBuf))
                                }
                            }
                        } else if (src[stepStart] == '.' && !src.startsWith("...", stepStart)) {
                            cursor = stepStart + 1
                            val idStart = cursor
                            while (cursor < len && isIdentPart(src[cursor])) cursor++
                            val propBuf = RegexTrackedBuffer(cursor - idStart).apply { append(src, idStart, cursor) }
                            chainSteps.add(Triple(".", false, propBuf))
                        } else if (src[cursor] == '[') {
                            val closeB = findMatchingBracketInJs(src, cursor, session)
                            val idx = transformOptionalChainingAndLogicalAssignBuf(src.substring(cursor + 1, closeB), session)
                            chainSteps.add(Triple("[]", false, idx))
                            cursor = (closeB + 1).coerceAtMost(len)
                        } else if (src[cursor] == '(') {
                            val closeP = findMatchingParenInJs(src, cursor, session)
                            val args = transformOptionalChainingAndLogicalAssignBuf(src.substring(cursor + 1, closeP), session)
                            chainSteps.add(Triple("()", false, args))
                            cursor = (closeP + 1).coerceAtMost(len)
                        } else {
                            break
                        }
                    }
                    val vVar = session.nextTemp("__opt")
                    val prevVar = session.nextTemp("__prev")
                    val recvExpr = recvBuf.sb.toString().trim()
                    val splitRecv = if (chainSteps.firstOrNull()?.first == "()") {
                        splitTrailingMemberAccess(recvExpr)
                    } else null
                    val built = RegexTrackedBuffer(recvBuf.length + 128)
                    if (splitRecv != null) {
                        val (mKind, baseExpr, memberExpr) = splitRecv
                        val initAccess = if (mKind == ".") "$prevVar.$memberExpr" else "$prevVar[$memberExpr]"
                        built.append("(function(){ var ").append(prevVar).append(" = ")
                        val baseSliceEnd = recvBuf.sb.indexOf(baseExpr).let { if (it >= 0) it + baseExpr.length else -1 }
                        if (baseSliceEnd >= 0) {
                            val baseStart = recvBuf.sb.indexOf(baseExpr)
                            built.appendTracked(recvBuf.slice(baseStart, baseSliceEnd))
                        } else {
                            built.append(baseExpr)
                        }
                        built.append("; var ").append(vVar).append(" = ").append(initAccess).append(";")
                    } else {
                        built.append("(function(){ var ").append(prevVar).append(" = undefined; var ").append(vVar).append(" = ")
                        built.appendTracked(recvBuf)
                        built.append(";")
                    }
                    val nullRet = if (isDeleteOp) "true" else "undefined"
                    for ((stepIdx, step) in chainSteps.withIndex()) {
                        val (kind, isOpt, argBuf) = step
                        val isLast = stepIdx == chainSteps.lastIndex
                        session.checkBudget()
                        if (isOpt) {
                            built.append(" if (").append(vVar).append(" == null) return ").append(nullRet).append(";")
                        }
                        when (kind) {
                            "." -> {
                                if (isDeleteOp && isLast) {
                                    built.append(" return delete ").append(vVar).append(".")
                                    built.appendTracked(argBuf)
                                    built.append(";")
                                } else {
                                    built.append(" ").append(prevVar).append(" = ").append(vVar).append("; ").append(vVar).append(" = ").append(vVar).append(".")
                                    built.appendTracked(argBuf)
                                    built.append(";")
                                }
                            }
                            "[]" -> {
                                if (isDeleteOp && isLast) {
                                    built.append(" return delete ").append(vVar).append("[")
                                    built.appendTracked(argBuf)
                                    built.append("];")
                                } else {
                                    built.append(" ").append(prevVar).append(" = ").append(vVar).append("; ").append(vVar).append(" = ").append(vVar).append("[")
                                    built.appendTracked(argBuf)
                                    built.append("];")
                                }
                            }
                            "()" -> {
                                built.append(" if (typeof ").append(vVar).append(" !== \"function\") return ").append(nullRet).append(";")
                                built.append(" ").append(vVar).append(" = ").append(vVar).append(".call(").append(prevVar)
                                if (argBuf.sb.isNotBlank()) {
                                    built.append(", ")
                                    built.appendTracked(argBuf)
                                }
                                built.append("); ")
                                built.append(prevVar).append(" = undefined;")
                            }
                        }
                    }
                    if (!isDeleteOp || chainSteps.lastOrNull()?.first == "()" || chainSteps.isEmpty()) {
                        built.append(" return ").append(if (isDeleteOp) "true" else vVar).append(";")
                    }
                    built.append(" }).call(this)")
                    buf.appendTracked(built)
                    i = cursor
                    lastSigChar = ')'
                    lastIdent = ""
                    continue
                }
            }
            // Logical assignment operators: ||=, &&=, ??=
            if (i + 2 < len && src[i + 2] == '=' &&
                ((c == '|' && src[i + 1] == '|') || (c == '&' && src[i + 1] == '&') || (c == '?' && src[i + 1] == '?'))
            ) {
                val lhsBuf = extractLeftMemberBase(buf)
                if (lhsBuf != null) {
                    val op = src.substring(i, i + 3)
                    val rhsEnd = findRightExpressionEnd(src, i + 3, stopAtNullish = false, session = session)
                    val rhsRaw = src.substring(i + 3, rhsEnd).trim()
                    val rhsBuf = transformOptionalChainingAndLogicalAssignBuf(rhsRaw, session)
                    val built = RegexTrackedBuffer(lhsBuf.length * 3 + rhsBuf.length + 64)
                    when (op) {
                        "||=" -> {
                            built.append("((").appendTracked(lhsBuf).append(") || (")
                            built.appendTracked(lhsBuf).append(" = (").appendTracked(rhsBuf).append(")))")
                        }
                        "&&=" -> {
                            built.append("((").appendTracked(lhsBuf).append(") && (")
                            built.appendTracked(lhsBuf).append(" = (").appendTracked(rhsBuf).append(")))")
                        }
                        else -> {
                            built.append("(((").appendTracked(lhsBuf).append(") !== null && (")
                            built.appendTracked(lhsBuf).append(") !== undefined) ? (")
                            built.appendTracked(lhsBuf).append(") : (")
                            built.appendTracked(lhsBuf).append(" = (").appendTracked(rhsBuf).append(")))")
                        }
                    }
                    buf.appendTracked(built)
                    i = rhsEnd
                    lastSigChar = ')'
                    lastIdent = ""
                    continue
                }
            }
            if (isIdentPart(c)) {
                var endId = i + 1
                while (endId < len && isIdentPart(src[endId])) endId++
                buf.append(src, i, endId)
                lastIdent = if (lastSigChar == '.') "" else src.substring(i, endId)
                lastSigChar = src[endId - 1]
                i = endId
                continue
            }
            if ((c == '+' || c == '-') && i + 1 < len && src[i + 1] == c) {
                buf.append(c).append(c)
                lastSigChar = '0'
                lastIdent = ""
                i += 2
                continue
            }
            buf.append(c)
            if (!c.isWhitespace()) {
                lastSigChar = c
                lastIdent = ""
            }
            i++
        }
        return buf
    }

    private fun transformNullishCoalescingBuf(src: String, session: PreprocessSession): RegexTrackedBuffer {
        val buf = RegexTrackedBuffer(src.length)
        var i = 0
        val len = src.length
        var lastSigChar: Char = ';'
        var lastIdent = ""
        while (i < len) {
            session.checkBudget()
            val c = src[i]
            if (c == '\'' || c == '"') {
                val end = scanQuotedString(src, i, c, session = session)
                buf.append(src, i, end)
                i = end
                lastSigChar = c
                lastIdent = ""
                continue
            }
            if (c == '`') {
                val end = scanTemplateLiteralEnd(src, i, session)
                buf.append(src, i, end)
                i = end
                lastSigChar = '"'
                lastIdent = ""
                continue
            }
            if (c == '/' && i + 1 < len && src[i + 1] == '/') {
                val end = src.indexOf('\n', i + 2).let { if (it < 0) len else it }
                buf.appendComment(src, i, end)
                i = end
                continue
            }
            if (c == '/' && i + 1 < len && src[i + 1] == '*') {
                val end = src.indexOf("*/", i + 2).let { if (it < 0) len else it + 2 }
                buf.appendComment(src, i, end)
                i = end
                continue
            }
            if (c == '/' && canStartRegexLiteral(lastSigChar, lastIdent)) {
                val end = scanRegexLiteralEnd(src, i, session)
                buf.appendRegex(src, i, end)
                i = end
                lastSigChar = '/'
                lastIdent = ""
                continue
            }
            if (c == '?' && i + 1 < len && src[i + 1] == '?' && (i + 2 >= len || src[i + 2] != '=')) {
                val lhsBuf = extractLeftExpression(buf)
                val rhsEnd = findRightExpressionEnd(src, i + 2, stopAtNullish = true, session = session)
                val rhsBuf = transformNullishCoalescingBuf(src.substring(i + 2, rhsEnd).trim(), session)
                val tmp = session.nextTemp("__nc")
                val built = RegexTrackedBuffer(lhsBuf.length + rhsBuf.length + 64)
                built.append("((function(").append(tmp).append("){ return (").append(tmp)
                    .append(" !== null && ").append(tmp).append(" !== undefined) ? ").append(tmp)
                    .append(" : (").appendTracked(rhsBuf).append("); }).call(this, ")
                if (lhsBuf.length == 0) built.append("undefined") else built.appendTracked(lhsBuf)
                built.append("))")
                buf.appendTracked(built)
                i = rhsEnd
                lastSigChar = ')'
                lastIdent = ""
                continue
            }
            if (isIdentPart(c)) {
                var endId = i + 1
                while (endId < len && isIdentPart(src[endId])) endId++
                buf.append(src, i, endId)
                lastIdent = if (lastSigChar == '.') "" else src.substring(i, endId)
                lastSigChar = src[endId - 1]
                i = endId
                continue
            }
            if ((c == '+' || c == '-') && i + 1 < len && src[i + 1] == c) {
                buf.append(c).append(c)
                lastSigChar = '0'
                lastIdent = ""
                i += 2
                continue
            }
            buf.append(c)
            if (!c.isWhitespace()) {
                lastSigChar = c
                lastIdent = ""
            }
            i++
        }
        return buf
    }

    private val ARROW_ABORT_KEYWORDS = setOf(
        "return", "var", "let", "const", "if", "for", "while",
        "switch", "try", "catch", "throw", "break", "continue"
    )

    private val NON_TAG_KEYWORDS = setOf(
        "return", "throw", "case", "yield", "await", "typeof", "void",
        "delete", "in", "of", "instanceof", "else", "new", "default", "do",
        "export", "import"
    )

    private val NON_MEMBER_KEYWORDS = setOf(
        "else", "return", "throw", "case", "do", "typeof", "void", "delete",
        "new", "in", "of", "instanceof", "await", "yield", "if", "while",
        "for", "with", "switch", "catch", "var", "let", "const", "function", "class"
    )

    private val CONTROL_FLOW_HEADER_KEYWORDS = setOf(
        "if", "while", "for", "with", "switch", "catch"
    )

    private val NULLISH_STOP_KEYWORDS = setOf(
        "return", "throw", "case", "else", "do", "yield", "await",
        "typeof", "void", "delete", "new", "in", "instanceof", "of",
        "var", "let", "const"
    )

    private fun skipQuotedStringBackward(sb: CharSequence, quoteIdx: Int): Int {
        val quote = sb[quoteIdx]
        var j = quoteIdx - 1
        while (j >= 0) {
            val ch = sb[j]
            if (ch == '\n') {
                var backslashes = 0
                var k = if (j > 0 && sb[j - 1] == '\r') j - 2 else j - 1
                while (k >= 0 && sb[k] == '\\') {
                    backslashes++
                    k--
                }
                if (backslashes % 2 == 0) {
                    return quoteIdx - 1
                }
            }
            if (ch == quote) {
                var backslashes = 0
                var k = j - 1
                while (k >= 0 && sb[k] == '\\') {
                    backslashes++
                    k--
                }
                if (backslashes % 2 == 0) {
                    return j - 1
                }
            }
            j--
        }
        return quoteIdx - 1
    }

    private val STATEMENT_BLOCK_PREFIX_KEYWORDS = setOf("else", "try", "finally", "do")

    private fun isStatementBlockCloseBrace(buf: RegexTrackedBuffer, closeBraceIdx: Int): Boolean {
        val sb = buf.sb
        var depth = 1
        var j = closeBraceIdx - 1
        while (j >= 0 && depth > 0) {
            buf.regexStartAtLast(j)?.let { j = it - 1; continue }
            buf.commentStartAtLast(j)?.let { j = it - 1; continue }
            val ch = sb[j]
            when (ch) {
                '\'', '"' -> {
                    j = skipQuotedStringBackward(sb, j)
                    continue
                }
                '}' -> depth++
                '{' -> depth--
            }
            j--
        }
        if (depth != 0) return true
        var prevIdx = j
        while (prevIdx >= 0) {
            val cStart = buf.commentStartAtLast(prevIdx)
            if (cStart != null) { prevIdx = cStart - 1; continue }
            if (sb[prevIdx].isWhitespace()) { prevIdx--; continue }
            break
        }
        if (prevIdx < 0) return true
        val prevChar = sb[prevIdx]
        if (prevChar == ';' || prevChar == '{' || prevChar == '}') return true
        if (prevChar == ')' && isControlFlowHeaderCloseParen(buf, prevIdx)) return true
        if (isIdentPart(prevChar)) {
            var wordStart = prevIdx
            while (wordStart > 0 && isIdentPart(sb[wordStart - 1])) wordStart--
            val word = sb.subSequence(wordStart, prevIdx + 1).toString()
            if (word in STATEMENT_BLOCK_PREFIX_KEYWORDS) return true
        }
        return false
    }

    private fun isControlFlowHeaderCloseParen(buf: RegexTrackedBuffer, closeParenIdx: Int): Boolean {
        val sb = buf.sb
        var depth = 1
        var j = closeParenIdx - 1
        while (j >= 0 && depth > 0) {
            buf.regexStartAtLast(j)?.let { j = it - 1; continue }
            buf.commentStartAtLast(j)?.let { j = it - 1; continue }
            when (val ch = sb[j]) {
                '\'', '"' -> {
                    j = skipQuotedStringBackward(sb, j)
                    continue
                }
                ')' -> depth++
                '(' -> depth--
            }
            j--
        }
        if (depth != 0) return false
        while (j >= 0) {
            val cStart = buf.commentStartAtLast(j)
            if (cStart != null) { j = cStart - 1; continue }
            if (sb[j].isWhitespace()) { j--; continue }
            break
        }
        if (j < 0 || !isIdentPart(sb[j])) return false
        val wordEnd = j + 1
        var wordStart = j
        while (wordStart > 0 && isIdentPart(sb[wordStart - 1])) wordStart--
        val word = sb.subSequence(wordStart, wordEnd).toString()
        return word in CONTROL_FLOW_HEADER_KEYWORDS
    }

    private val NON_CALL_PREFIX_KEYWORDS = setOf(
        "return", "throw", "typeof", "void", "delete", "await", "yield",
        "case", "else", "in", "instanceof", "of"
    )

    private fun splitTrailingMemberAccess(expr: String): Triple<String, String, String>? {
        var paren = 0
        var bracket = 0
        var brace = 0
        var lastSig = ';'
        var lastIdent = ""
        var lastOpKind: String? = null
        var lastOpIdx = -1
        var p = 0
        while (p < expr.length) {
            val c = expr[p]
            if (c == '\'' || c == '"') {
                p = scanQuotedString(expr, p, c)
                lastSig = c; lastIdent = ""
                continue
            }
            if (c == '`') {
                p = scanTemplateLiteralEnd(expr, p)
                lastSig = '`'; lastIdent = ""
                continue
            }
            if (c == '/' && p + 1 < expr.length && expr[p + 1] == '/') {
                p = expr.indexOf('\n', p + 2).let { if (it < 0) expr.length else it }
                continue
            }
            if (c == '/' && p + 1 < expr.length && expr[p + 1] == '*') {
                p = expr.indexOf("*/", p + 2).let { if (it < 0) expr.length else it + 2 }
                continue
            }
            if (c == '/' && canStartRegexLiteral(lastSig, lastIdent)) {
                p = scanRegexLiteralEnd(expr, p)
                lastSig = '/'; lastIdent = ""
                continue
            }
            if (paren == 0 && bracket == 0 && brace == 0) {
                when (c) {
                    '.' -> {
                        val isSpread = p + 2 < expr.length && expr[p + 1] == '.' && expr[p + 2] == '.'
                        val afterQ = p > 0 && expr[p - 1] == '?'
                        if (!isSpread && !afterQ) {
                            lastOpKind = "."
                            lastOpIdx = p
                        }
                        lastSig = '.'; lastIdent = ""; p++; continue
                    }
                    '[' -> {
                        val closeB = findMatchingBracketInJs(expr, p)
                        if (closeB == expr.length - 1) {
                            lastOpKind = "[]"
                            lastOpIdx = p
                            break
                        }
                        lastOpKind = null
                        lastSig = ']'; lastIdent = ""
                        p = if (closeB < expr.length) closeB + 1 else expr.length
                        continue
                    }
                    '(' -> {
                        val closeP = findMatchingParenInJs(expr, p)
                        lastOpKind = null
                        lastSig = ')'; lastIdent = ""
                        p = if (closeP < expr.length) closeP + 1 else expr.length
                        continue
                    }
                    '{' -> {
                        brace++
                        lastOpKind = null
                        lastSig = '{'; lastIdent = ""; p++; continue
                    }
                    '+', '-', '*', '/', '%', '=', '!', '<', '>', '&', '|', '^', '~', '?', ':', ',', ';' -> {
                        lastOpKind = null
                        lastSig = c; lastIdent = ""; p++; continue
                    }
                }
            } else {
                when (c) {
                    '(' -> paren++
                    ')' -> if (paren > 0) paren--
                    '[' -> bracket++
                    ']' -> if (bracket > 0) bracket--
                    '{' -> brace++
                    '}' -> if (brace > 0) brace--
                }
            }
            if (isIdentPart(c)) {
                var end = p + 1
                while (end < expr.length && isIdentPart(expr[end])) end++
                lastIdent = expr.substring(p, end)
                lastSig = expr[end - 1]
                p = end
                continue
            }
            if (!c.isWhitespace()) {
                lastSig = c
                lastIdent = ""
            }
            p++
        }
        return when (lastOpKind) {
            "." -> if (lastOpIdx > 0) {
                val prop = expr.substring(lastOpIdx + 1).trim()
                if (prop.isNotEmpty() && !prop[0].isDigit() && prop.all { isIdentPart(it) }) {
                    Triple(".", expr.substring(0, lastOpIdx).trim(), prop)
                } else null
            } else null
            "[]" -> if (lastOpIdx > 0) {
                val memberExpr = expr.substring(lastOpIdx + 1, expr.length - 1).trim()
                if (memberExpr.isNotEmpty()) Triple("[]", expr.substring(0, lastOpIdx).trim(), memberExpr) else null
            } else null
            else -> null
        }
    }

    private fun extractTrailingDeleteKeyword(buf: RegexTrackedBuffer): Boolean {
        val sb = buf.sb
        var end = sb.length
        while (end > 0) {
            val cStart = buf.commentStartAtLast(end - 1)
            if (cStart != null) { end = cStart; continue }
            if (sb[end - 1].isWhitespace()) { end--; continue }
            break
        }
        val kw = "delete"
        if (end < kw.length || !sb.regionMatches(end - kw.length, kw, 0, kw.length)) return false
        val kwStart = end - kw.length
        if (kwStart > 0 && isIdentPart(sb[kwStart - 1])) return false
        var prev = kwStart - 1
        while (prev >= 0) {
            val cStart = buf.commentStartAtLast(prev)
            if (cStart != null) { prev = cStart - 1; continue }
            if (sb[prev].isWhitespace()) { prev--; continue }
            break
        }
        if (prev >= 0 && sb[prev] == '.') return false
        buf.truncate(kwStart)
        return true
    }

    private fun extractLeftMemberBase(buf: RegexTrackedBuffer): RegexTrackedBuffer? {
        val sb = buf.sb
        var end = sb.length
        while (end > 0) {
            val cStart = buf.commentStartAtLast(end - 1)
            if (cStart != null) { end = cStart; continue }
            if (sb[end - 1].isWhitespace()) { end--; continue }
            break
        }
        if (end == 0) return null
        val tailChar = sb[end - 1]
        val endsWithRegex = buf.regexStartAtLast(end - 1) != null
        val endsWithString = tailChar == '\'' || tailChar == '"'
        if (tailChar != ')' && tailChar != ']' && !isIdentPart(tailChar) && !endsWithString && !endsWithRegex) return null
        var i = end - 1
        while (i >= 0) {
            val regexStart = buf.regexStartAtLast(i)
            if (regexStart != null) {
                i = regexStart - 1
                continue
            }
            val commentStart = buf.commentStartAtLast(i)
            if (commentStart != null) {
                var nw = commentStart - 1
                while (nw >= 0) {
                    val cs = buf.commentStartAtLast(nw)
                    if (cs != null) { nw = cs - 1; continue }
                    if (sb[nw].isWhitespace()) { nw--; continue }
                    break
                }
                var nextNonWs = i + 1
                while (nextNonWs < end && sb[nextNonWs].isWhitespace()) nextNonWs++
                if ((nextNonWs < end && sb[nextNonWs] == '.') || (nw >= 0 && sb[nw] == '.')) {
                    i = nw
                    continue
                } else {
                    break
                }
            }
            val ch = sb[i]
            when {
                ch == '\'' || ch == '"' -> {
                    i = skipQuotedStringBackward(sb, i)
                }
                ch == ')' || ch == ']' -> {
                    if (ch == ')' && isControlFlowHeaderCloseParen(buf, i)) {
                        break
                    }
                    val open = if (ch == ')') '(' else '['
                    var depth = 1
                    i--
                    while (i >= 0 && depth > 0) {
                        val rStart = buf.regexStartAtLast(i)
                        if (rStart != null) {
                            i = rStart - 1
                            continue
                        }
                        val cStart = buf.commentStartAtLast(i)
                        if (cStart != null) {
                            i = cStart - 1
                            continue
                        }
                        val inner = sb[i]
                        if (inner == '\'' || inner == '"') {
                            i = skipQuotedStringBackward(sb, i)
                            continue
                        }
                        if (inner == ch) depth++ else if (inner == open) depth--
                        i--
                    }
                    if (ch == ')' && depth == 0 && i >= 0) {
                        var wEnd = i
                        while (wEnd >= 0) {
                            val cs = buf.commentStartAtLast(wEnd)
                            if (cs != null) { wEnd = cs - 1; continue }
                            if (sb[wEnd].isWhitespace()) { wEnd--; continue }
                            break
                        }
                        if (wEnd >= 0 && isIdentPart(sb[wEnd])) {
                            var wStart = wEnd
                            while (wStart > 0 && isIdentPart(sb[wStart - 1])) wStart--
                            val hasDotPrefix = wStart > 0 && sb[wStart - 1] == '.'
                            if (!hasDotPrefix && sb.subSequence(wStart, wEnd + 1).toString() in NON_CALL_PREFIX_KEYWORDS) {
                                break
                            }
                        }
                    }
                    continue
                }
                ch == '.' -> {
                    if ((i > 0 && sb[i - 1] == '.') || (i + 1 < end && sb[i + 1] == '.')) {
                        break
                    }
                    i--
                }
                isIdentPart(ch) -> i--
                ch.isWhitespace() -> {
                    var nw = i
                    while (nw >= 0) {
                        val cs = buf.commentStartAtLast(nw)
                        if (cs != null) { nw = cs - 1; continue }
                        if (sb[nw].isWhitespace()) { nw--; continue }
                        break
                    }
                    var nextNonWs = i + 1
                    while (nextNonWs < end && sb[nextNonWs].isWhitespace()) nextNonWs++
                    if ((nextNonWs < end && sb[nextNonWs] == '.') || (nw >= 0 && sb[nw] == '.')) {
                        i = nw
                    } else {
                        break
                    }
                }
                else -> break
            }
        }
        var start = i + 1
        while (start < end && sb[start].isWhitespace()) start++
        if (start >= end) return null
        // Include leading `new ` in `new Foo()?.bar`
        var nwBefore = start - 1
        if (nwBefore >= 0 && sb[nwBefore].isWhitespace()) {
            while (nwBefore >= 0 && sb[nwBefore].isWhitespace()) nwBefore--
            if (nwBefore >= 2 && sb.regionMatches(nwBefore - 2, "new", 0, 3) &&
                (nwBefore - 2 == 0 || !isIdentPart(sb[nwBefore - 3]))
            ) {
                start = nwBefore - 2
            }
        }
        val expr = sb.substring(start, end).trim()
        if (expr.isEmpty() || expr in NON_MEMBER_KEYWORDS) return null
        val sliced = buf.slice(start, end)
        buf.truncate(start)
        return sliced
    }

    private fun extractLeftExpression(buf: RegexTrackedBuffer): RegexTrackedBuffer {
        val sb = buf.sb
        var end = sb.length
        while (end > 0) {
            val cStart = buf.commentStartAtLast(end - 1)
            if (cStart != null) { end = cStart; continue }
            if (sb[end - 1].isWhitespace()) { end--; continue }
            break
        }
        var i = end - 1
        var p = 0
        var b = 0
        var br = 0
        var sawNonWs = false
        var firstNonWsAfter = '\u0000'
        var sawNewlineBeforeNonWs = false
        while (i >= 0) {
            val regexStart = buf.regexStartAtLast(i)
            if (regexStart != null) {
                i = regexStart - 1
                sawNonWs = true
                firstNonWsAfter = '/'
                sawNewlineBeforeNonWs = false
                continue
            }
            val commentStart = buf.commentStartAtLast(i)
            if (commentStart != null) {
                i = commentStart - 1
                continue
            }
            val ch = sb[i]
            if (ch == '\'' || ch == '"') {
                i = skipQuotedStringBackward(sb, i)
                sawNonWs = true
                firstNonWsAfter = ch
                sawNewlineBeforeNonWs = false
                continue
            }
            if (p == 0 && b == 0 && br == 0 && ch == ')' && isControlFlowHeaderCloseParen(buf, i)) {
                break
            }
            if (p == 0 && b == 0 && br == 0 && ch == '}') {
                if (isStatementBlockCloseBrace(buf, i)) {
                    break
                }
                if (sawNonWs && (isIdentPart(firstNonWsAfter) || firstNonWsAfter == '\'' ||
                        firstNonWsAfter == '"' || firstNonWsAfter == '!' || firstNonWsAfter == '~')
                ) {
                    break
                }
                if (sawNewlineBeforeNonWs && firstNonWsAfter != '.' && firstNonWsAfter != '[') {
                    break
                }
            }
            when (ch) {
                ')' -> p++
                '(' -> if (p > 0) p-- else break
                ']' -> b++
                '[' -> if (b > 0) b-- else break
                '}' -> br++
                '{' -> if (br > 0) br-- else break
                ',', ';', ':', '?' -> if (p == 0 && b == 0 && br == 0) break
                '=' -> if (p == 0 && b == 0 && br == 0) {
                    val isRelationalOrEquality = (i > 0 && sb[i - 1] in charArrayOf('=', '!', '<', '>')) ||
                        (i + 1 < end && sb[i + 1] == '=')
                    if (!isRelationalOrEquality) break
                }
                '>' -> if (p == 0 && b == 0 && br == 0 && i > 0 && sb[i - 1] == '=') break
                '&', '|' -> if (p == 0 && b == 0 && br == 0 && i > 0 && sb[i - 1] == ch) break
            }
            if (p == 0 && b == 0 && br == 0 && isIdentPart(ch) && (i + 1 >= end || !isIdentPart(sb[i + 1]))) {
                var wStart = i
                while (wStart > 0 && isIdentPart(sb[wStart - 1])) wStart--
                val prevNonIdentDot = wStart > 0 && sb[wStart - 1] == '.'
                val word = sb.subSequence(wStart, i + 1).toString()
                if (!prevNonIdentDot && word in NULLISH_STOP_KEYWORDS) {
                    break
                }
            }
            if (ch == '\n') {
                if (sawNonWs && p == 0 && b == 0 && br == 0) {
                    sawNewlineBeforeNonWs = true
                }
            } else if (!ch.isWhitespace()) {
                sawNonWs = true
                firstNonWsAfter = ch
                sawNewlineBeforeNonWs = false
            }
            i--
        }
        val start = i + 1
        var cutPos = start
        while (cutPos < end && sb[cutPos].isWhitespace()) cutPos++
        val sliced = if (cutPos < end) buf.slice(cutPos, end) else RegexTrackedBuffer(0)
        buf.truncate(cutPos)
        return sliced
    }

    private fun findRightExpressionEnd(
        src: String,
        start: Int,
        stopAtNullish: Boolean,
        session: PreprocessSession? = null
    ): Int {
        var i = start
        var p = 0
        var b = 0
        var br = 0
        var ternaryDepth = 0
        var lastSigChar: Char = '='
        var lastIdent = ""
        while (i < src.length) {
            session?.checkBudget()
            val ch = src[i]
            if (ch == '\'' || ch == '"') {
                i = scanQuotedString(src, i, ch, session = session)
                lastSigChar = ch
                lastIdent = ""
                continue
            }
            if (ch == '`') {
                i = scanTemplateLiteralEnd(src, i, session)
                lastSigChar = '"'
                lastIdent = ""
                continue
            }
            if (ch == '/' && i + 1 < src.length && src[i + 1] == '/') {
                val eol = src.indexOf('\n', i + 2)
                if (p == 0 && b == 0 && br == 0) {
                    var prevNw = i - 1
                    while (prevNw >= start && src[prevNw].isWhitespace()) prevNw--
                    if (prevNw >= start) {
                        if (eol < 0) return i
                        val lastCh = src[prevNw]
                        val prevTwoQ = lastCh == '?' && prevNw - 1 >= start && src[prevNw - 1] == '?'
                        val nextNonWs = skipWs(src, eol + 1)
                        val continuesDot = nextNonWs < src.length && src[nextNonWs] == '.'
                        if (!continuesDot && lastCh != '.' && lastCh != ',' && lastCh != '(' &&
                            lastCh != '+' && !prevTwoQ && lastCh != '?' && lastCh != ':'
                        ) {
                            return i
                        }
                    }
                }
                i = if (eol < 0) src.length else eol + 1
                continue
            }
            if (ch == '/' && i + 1 < src.length && src[i + 1] == '*') {
                i = src.indexOf("*/", i + 2).let { if (it < 0) src.length else it + 2 }
                continue
            }
            if (ch == '/' && canStartRegexLiteral(lastSigChar, lastIdent)) {
                i = scanRegexLiteralEnd(src, i, session)
                lastSigChar = '/'
                lastIdent = ""
                continue
            }
            when (ch) {
                '(' -> p++
                ')' -> if (p > 0) p-- else return i
                '[' -> b++
                ']' -> if (b > 0) b-- else return i
                '{' -> br++
                '}' -> if (br > 0) br-- else return i
                ',', ';' -> if (p == 0 && b == 0 && br == 0) return i
                '?' -> if (p == 0 && b == 0 && br == 0) {
                    if (!stopAtNullish && i + 1 < src.length && src[i + 1] == '.') {
                        // continue over optional chaining on RHS
                    } else if (!stopAtNullish && i + 1 < src.length && src[i + 1] == '?') {
                        // continue over nullish coalescing on RHS of logical assignment
                    } else if (!stopAtNullish) {
                        ternaryDepth++
                    } else {
                        return i
                    }
                }
                ':' -> if (p == 0 && b == 0 && br == 0) {
                    if (!stopAtNullish && ternaryDepth > 0) {
                        ternaryDepth--
                    } else {
                        return i
                    }
                }
                '&', '|' -> if (stopAtNullish && p == 0 && b == 0 && br == 0 && i + 1 < src.length && src[i + 1] == ch) return i
                '\n' -> if (p == 0 && b == 0 && br == 0) {
                    var prevNw = i - 1
                    while (prevNw >= start && src[prevNw].isWhitespace()) prevNw--
                    if (prevNw >= start) {
                        val lastCh = src[prevNw]
                        val prevTwoQ = lastCh == '?' && prevNw - 1 >= start && src[prevNw - 1] == '?'
                        val nextNonWs = skipWs(src, i + 1)
                        val continuesDot = nextNonWs < src.length && src[nextNonWs] == '.'
                        if (!continuesDot && lastCh != '.' && lastCh != ',' && lastCh != '(' &&
                            lastCh != '+' && !prevTwoQ && lastCh != '?' && lastCh != ':'
                        ) {
                            return i
                        }
                    }
                }
            }
            if (isIdentPart(ch)) {
                var endId = i + 1
                while (endId < src.length && isIdentPart(src[endId])) endId++
                lastIdent = if (lastSigChar == '.') "" else src.substring(i, endId)
                lastSigChar = src[endId - 1]
                i = endId
                continue
            }
            if ((ch == '+' || ch == '-') && i + 1 < src.length && src[i + 1] == ch) {
                lastSigChar = '0'
                lastIdent = ""
                i += 2
                continue
            }
            if (!ch.isWhitespace()) {
                lastSigChar = ch
                lastIdent = ""
            }
            i++
        }
        return src.length
    }
}
