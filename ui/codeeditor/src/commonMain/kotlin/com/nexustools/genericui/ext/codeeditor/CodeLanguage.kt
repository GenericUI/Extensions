package com.nexustools.genericui.ext.codeeditor

/**
 * Built-in programming and markup language presets registered in [CodeLanguageRegistry].
 */
enum class CodeLanguage(
    val displayName: String,
    val extensions: List<String>,
    val lineCommentPrefix: String? = "//",
    val blockCommentStart: String? = "/*",
    val blockCommentEnd: String? = "*/",
    val isStylesheetLanguage: Boolean = false,
    val supportsXmlAttributes: Boolean = false,
    val keywords: Set<String> = DEFAULT_COMMON_KEYWORDS
) {
    KOTLIN("Kotlin", listOf("kt", "kts")),
    JAVA("Java", listOf("java")),
    TYPESCRIPT("TypeScript", listOf("ts", "tsx")),
    JAVASCRIPT("JavaScript", listOf("js", "jsx", "mjs", "cjs")),
    PYTHON("Python", listOf("py", "pyw"), lineCommentPrefix = "#", blockCommentStart = "\"\"\"", blockCommentEnd = "\"\"\""),
    C("C", listOf("c", "h")),
    CPP("C++", listOf("cpp", "hpp", "cc", "cxx", "hxx")),
    CSHARP("C#", listOf("cs")),
    RUST("Rust", listOf("rs")),
    GO("Go", listOf("go")),
    GLSL("GLSL", listOf("glsl", "vert", "frag", "comp")),
    WGSL("WGSL", listOf("wgsl")),
    XML("XML", listOf("xml", "plist", "csproj"), lineCommentPrefix = null, blockCommentStart = "<!--", blockCommentEnd = "-->", supportsXmlAttributes = true),
    SVG_XML("SVG XML", listOf("svg"), lineCommentPrefix = null, blockCommentStart = "<!--", blockCommentEnd = "-->", supportsXmlAttributes = true),
    HTML("HTML", listOf("html", "htm"), lineCommentPrefix = null, blockCommentStart = "<!--", blockCommentEnd = "-->", supportsXmlAttributes = true),
    CSS("CSS", listOf("css"), lineCommentPrefix = null, isStylesheetLanguage = true, keywords = DEFAULT_SCSS_KEYWORDS),
    SCSS("SCSS", listOf("scss", "sass"), isStylesheetLanguage = true, keywords = DEFAULT_SCSS_KEYWORDS),
    JSON("JSON", listOf("json", "jsonl"), lineCommentPrefix = null, blockCommentStart = null, blockCommentEnd = null, keywords = emptySet()),
    YAML("YAML", listOf("yaml", "yml"), lineCommentPrefix = "#", blockCommentStart = null, blockCommentEnd = null),
    TOML("TOML", listOf("toml"), lineCommentPrefix = "#", blockCommentStart = null, blockCommentEnd = null),
    MARKDOWN("Markdown", listOf("md", "markdown"), lineCommentPrefix = null, blockCommentStart = "<!--", blockCommentEnd = "-->"),
    SQL("SQL", listOf("sql"), lineCommentPrefix = "--", keywords = DEFAULT_SQL_KEYWORDS),
    SHELL("Shell", listOf("sh", "bash", "zsh", "ps1"), lineCommentPrefix = "#", blockCommentStart = null, blockCommentEnd = null),
    PLAIN_TEXT("Plain Text", listOf("txt", "log"), lineCommentPrefix = null, blockCommentStart = null, blockCommentEnd = null, keywords = emptySet());

    fun toDescriptor(): CodeLanguageDescriptor = CodeLanguageDescriptor(
        id = name,
        displayName = displayName,
        extensions = extensions,
        fenceTags = listOf(name.lowercase(), displayName.lowercase()) + extensions,
        lineCommentPrefix = lineCommentPrefix,
        blockCommentStart = blockCommentStart,
        blockCommentEnd = blockCommentEnd,
        keywords = keywords,
        isStylesheetLanguage = isStylesheetLanguage,
        supportsXmlAttributes = supportsXmlAttributes
    )

    companion object {
        fun fromIdOrNull(id: String): CodeLanguage? {
            val clean = id.trim()
            if (clean.isEmpty()) return null
            return entries.firstOrNull { it.name.equals(clean, ignoreCase = true) }
        }

        fun fromFileName(fileName: String): CodeLanguage {
            val ext = fileName.substringAfterLast('.', "").lowercase()
            if (ext.isEmpty()) return PLAIN_TEXT
            return entries.firstOrNull { ext in it.extensions } ?: PLAIN_TEXT
        }

        fun fromFenceTag(tag: String): CodeLanguage {
            val clean = tag.trim().lowercase()
            if (clean.isEmpty()) return PLAIN_TEXT
            return entries.firstOrNull {
                it.name.lowercase() == clean ||
                    it.displayName.lowercase() == clean ||
                    clean in it.extensions
            } ?: PLAIN_TEXT
        }
    }
}

private val DEFAULT_COMMON_KEYWORDS: Set<String> = setOf(
    "fun", "val", "var", "class", "interface", "object", "enum", "data", "sealed", "open",
    "override", "private", "protected", "public", "internal", "abstract", "final", "static",
    "const", "suspend", "inline", "reified", "companion", "init", "constructor", "package",
    "import", "return", "if", "else", "when", "switch", "case", "default", "for", "while",
    "do", "break", "continue", "try", "catch", "finally", "throw", "new", "this", "super",
    "is", "in", "as", "by", "where", "typealias", "expect", "actual", "function", "let",
    "async", "await", "yield", "export", "from", "extends", "implements", "typeof", "void",
    "def", "lambda", "pass", "with", "elif", "except", "raise", "fn", "mut", "impl", "trait",
    "struct", "pub", "mod", "use", "match", "loop", "move", "ref", "unsafe", "extern",
    "func", "chan", "defer", "go", "select", "map", "uniform", "varying", "attribute",
    "layout", "vec2", "vec3", "vec4", "mat3", "mat4", "sampler2D", "precision", "highp"
)

private val DEFAULT_SQL_KEYWORDS: Set<String> = setOf(
    "select", "from", "where", "insert", "into", "values", "update", "set", "delete",
    "create", "table", "drop", "alter", "index", "join", "inner", "left", "right", "outer",
    "on", "group", "by", "order", "asc", "desc", "limit", "offset", "having", "distinct",
    "and", "or", "not", "null", "primary", "key", "foreign", "references", "as"
)

private val DEFAULT_SCSS_KEYWORDS: Set<String> = setOf(
    "solid", "dashed", "dotted", "double", "none", "auto", "inherit", "initial", "unset",
    "flex", "grid", "block", "inline", "inline-block", "inline-flex", "hidden", "visible",
    "scroll", "pointer", "default", "bold", "normal", "lighter", "bolder", "center", "left",
    "right", "top", "bottom", "relative", "absolute", "fixed", "sticky", "ease", "ease-in",
    "ease-out", "ease-in-out", "linear", "infinite", "and", "or", "not", "only", "screen",
    "from", "to", "through", "in"
)
