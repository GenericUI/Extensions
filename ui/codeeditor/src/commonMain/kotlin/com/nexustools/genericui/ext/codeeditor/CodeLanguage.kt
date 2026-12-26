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
    val keywords: Set<String> = emptySet()
) {
    KOTLIN("Kotlin", listOf("kt", "kts"), keywords = KOTLIN_KEYWORDS),
    JAVA("Java", listOf("java"), keywords = JAVA_KEYWORDS),
    TYPESCRIPT("TypeScript", listOf("ts", "tsx"), keywords = TYPESCRIPT_KEYWORDS),
    JAVASCRIPT("JavaScript", listOf("js", "jsx", "mjs", "cjs"), keywords = JAVASCRIPT_KEYWORDS),
    PYTHON("Python", listOf("py", "pyw"), lineCommentPrefix = "#", blockCommentStart = "\"\"\"", blockCommentEnd = "\"\"\"", keywords = PYTHON_KEYWORDS),
    C("C", listOf("c", "h"), keywords = C_KEYWORDS),
    CPP("C++", listOf("cpp", "hpp", "cc", "cxx", "hxx"), keywords = CPP_KEYWORDS),
    CSHARP("C#", listOf("cs"), keywords = CSHARP_KEYWORDS),
    RUST("Rust", listOf("rs"), keywords = RUST_KEYWORDS),
    GO("Go", listOf("go"), keywords = GO_KEYWORDS),
    GLSL("GLSL", listOf("glsl", "vert", "frag", "comp"), keywords = GLSL_KEYWORDS),
    WGSL("WGSL", listOf("wgsl"), keywords = WGSL_KEYWORDS),
    XML("XML", listOf("xml", "plist", "csproj"), lineCommentPrefix = null, blockCommentStart = "<!--", blockCommentEnd = "-->", supportsXmlAttributes = true),
    SVG_XML("SVG XML", listOf("svg"), lineCommentPrefix = null, blockCommentStart = "<!--", blockCommentEnd = "-->", supportsXmlAttributes = true),
    HTML("HTML", listOf("html", "htm"), lineCommentPrefix = null, blockCommentStart = "<!--", blockCommentEnd = "-->", supportsXmlAttributes = true),
    CSS("CSS", listOf("css"), lineCommentPrefix = null, isStylesheetLanguage = true, keywords = DEFAULT_SCSS_KEYWORDS),
    SCSS("SCSS", listOf("scss", "sass"), isStylesheetLanguage = true, keywords = DEFAULT_SCSS_KEYWORDS),
    JSON("JSON", listOf("json", "jsonl"), lineCommentPrefix = null, blockCommentStart = null, blockCommentEnd = null, keywords = emptySet()),
    YAML("YAML", listOf("yaml", "yml"), lineCommentPrefix = "#", blockCommentStart = null, blockCommentEnd = null),
    TOML("TOML", listOf("toml"), lineCommentPrefix = "#", blockCommentStart = null, blockCommentEnd = null),
    MARKDOWN("Markdown", listOf("md", "markdown"), lineCommentPrefix = null, blockCommentStart = "<!--", blockCommentEnd = "-->"),
    SQL("SQL", listOf("sql"), lineCommentPrefix = "--", keywords = SQL_KEYWORDS),
    SHELL("Shell", listOf("sh", "bash", "zsh", "ps1"), lineCommentPrefix = "#", blockCommentStart = null, blockCommentEnd = null, keywords = SHELL_KEYWORDS),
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

private val KOTLIN_KEYWORDS: Set<String> = setOf(
    "abstract", "actual", "annotation", "as", "break", "by", "catch", "class", "companion",
    "const", "constructor", "continue", "crossinline", "data", "delegate", "do", "dynamic",
    "else", "enum", "expect", "external", "false", "field", "file", "final", "finally", "for",
    "fun", "get", "if", "import", "in", "infix", "init", "inline", "inner", "interface",
    "internal", "is", "it", "lateinit", "noinline", "null", "object", "open", "operator", "out",
    "override", "package", "param", "private", "property", "protected", "public", "receiver",
    "reified", "return", "sealed", "set", "setparam", "super", "suspend", "tailrec", "this",
    "throw", "true", "try", "typealias", "typeof", "val", "value", "var", "vararg", "when",
    "where", "while"
)

private val JAVA_KEYWORDS: Set<String> = setOf(
    "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "const",
    "continue", "default", "do", "double", "else", "enum", "extends", "false", "final", "finally",
    "float", "for", "goto", "if", "implements", "import", "instanceof", "int", "interface", "long",
    "native", "new", "null", "package", "permits", "private", "protected", "public", "record",
    "return", "sealed", "short", "static", "strictfp", "super", "switch", "synchronized", "this",
    "throw", "throws", "transient", "true", "try", "var", "void", "volatile", "while", "yield"
)

private val JAVASCRIPT_KEYWORDS: Set<String> = setOf(
    "async", "await", "break", "case", "catch", "class", "const", "continue", "debugger",
    "default", "delete", "do", "else", "export", "extends", "false", "finally", "for", "from",
    "function", "get", "if", "import", "in", "instanceof", "let", "new", "null", "of", "return",
    "set", "static", "super", "switch", "this", "throw", "true", "try", "typeof", "undefined",
    "var", "void", "while", "with", "yield"
)

private val TYPESCRIPT_KEYWORDS: Set<String> = JAVASCRIPT_KEYWORDS + setOf(
    "abstract", "any", "as", "asserts", "bigint", "boolean", "declare", "enum", "implements",
    "infer", "interface", "is", "keyof", "module", "namespace", "never", "number", "object",
    "override", "private", "protected", "public", "readonly", "require", "satisfies", "string",
    "symbol", "type", "unknown"
)

private val PYTHON_KEYWORDS: Set<String> = setOf(
    "False", "None", "True", "and", "as", "assert", "async", "await", "break", "case", "class",
    "continue", "def", "del", "elif", "else", "except", "finally", "for", "from", "global", "if",
    "import", "in", "is", "lambda", "match", "nonlocal", "not", "or", "pass", "raise", "return",
    "try", "type", "while", "with", "yield"
)

private val C_KEYWORDS: Set<String> = setOf(
    "auto", "break", "case", "char", "const", "continue", "default", "do", "double", "else",
    "enum", "extern", "float", "for", "goto", "if", "inline", "int", "long", "register",
    "restrict", "return", "short", "signed", "sizeof", "static", "struct", "switch", "typedef",
    "union", "unsigned", "void", "volatile", "while", "_Alignas", "_Alignof", "_Atomic", "_Bool",
    "_Complex", "_Generic", "_Imaginary", "_Noreturn", "_Static_assert", "_Thread_local"
)

private val CPP_KEYWORDS: Set<String> = C_KEYWORDS + setOf(
    "alignas", "alignof", "and", "asm", "bool", "catch", "char8_t", "char16_t", "char32_t",
    "class", "co_await", "co_return", "co_yield", "concept", "consteval", "constexpr",
    "constinit", "const_cast", "decltype", "delete", "dynamic_cast", "explicit", "export",
    "false", "friend", "mutable", "namespace", "new", "noexcept", "not", "nullptr", "operator",
    "or", "override", "private", "protected", "public", "reinterpret_cast", "requires",
    "static_assert", "static_cast", "template", "this", "thread_local", "throw", "true", "try",
    "typeid", "typename", "using", "virtual", "wchar_t"
)

private val CSHARP_KEYWORDS: Set<String> = setOf(
    "abstract", "as", "async", "await", "base", "bool", "break", "byte", "case", "catch", "char",
    "checked", "class", "const", "continue", "decimal", "default", "delegate", "do", "double",
    "dynamic", "else", "enum", "event", "explicit", "extern", "false", "finally", "fixed",
    "float", "for", "foreach", "get", "goto", "if", "implicit", "in", "init", "int", "interface",
    "internal", "is", "lock", "long", "namespace", "new", "null", "object", "operator", "out",
    "override", "params", "partial", "private", "protected", "public", "readonly", "record",
    "ref", "required", "return", "sbyte", "sealed", "set", "short", "sizeof", "stackalloc",
    "static", "string", "struct", "switch", "this", "throw", "true", "try", "typeof", "uint",
    "ulong", "unchecked", "unsafe", "ushort", "using", "var", "virtual", "void", "volatile",
    "when", "where", "while", "yield"
)

private val RUST_KEYWORDS: Set<String> = setOf(
    "as", "async", "await", "break", "const", "continue", "crate", "dyn", "else", "enum",
    "extern", "false", "fn", "for", "if", "impl", "in", "let", "loop", "match", "mod", "move",
    "mut", "pub", "ref", "return", "Self", "self", "static", "struct", "super", "trait", "true",
    "type", "unsafe", "use", "where", "while"
)

private val GO_KEYWORDS: Set<String> = setOf(
    "break", "case", "chan", "const", "continue", "default", "defer", "else", "fallthrough",
    "for", "func", "go", "goto", "if", "import", "interface", "map", "package", "range", "return",
    "select", "struct", "switch", "type", "var"
)

private val GLSL_KEYWORDS: Set<String> = setOf(
    "attribute", "bool", "break", "bvec2", "bvec3", "bvec4", "case", "centroid", "const",
    "continue", "default", "discard", "do", "double", "dvec2", "dvec3", "dvec4", "else", "false",
    "flat", "float", "for", "highp", "if", "in", "inout", "int", "invariant", "ivec2", "ivec3",
    "ivec4", "layout", "lowp", "mat2", "mat3", "mat4", "mediump", "noperspective", "out",
    "precision", "return", "sampler2D", "sampler3D", "samplerCube", "smooth", "struct", "switch",
    "true", "uint", "uniform", "uvec2", "uvec3", "uvec4", "varying", "vec2", "vec3", "vec4",
    "void", "while"
)

private val WGSL_KEYWORDS: Set<String> = setOf(
    "alias", "bool", "break", "case", "const", "continue", "continuing", "default", "diagnostic",
    "discard", "else", "enable", "f16", "f32", "false", "fn", "for", "i32", "if", "let", "loop",
    "mat2x2", "mat3x3", "mat4x4", "override", "private", "ptr", "requires", "return", "sampler",
    "storage", "struct", "switch", "texture_2d", "true", "u32", "uniform", "var", "vec2", "vec3",
    "vec4", "while", "workgroup"
)

private val SQL_KEYWORDS: Set<String> = setOf(
    "select", "from", "where", "insert", "into", "values", "update", "set", "delete",
    "create", "table", "drop", "alter", "index", "join", "inner", "left", "right", "outer",
    "on", "group", "by", "order", "asc", "desc", "limit", "offset", "having", "distinct",
    "and", "or", "not", "null", "primary", "key", "foreign", "references", "as", "union",
    "exists", "case", "when", "then", "else", "end", "begin", "commit", "rollback"
)

private val SHELL_KEYWORDS: Set<String> = setOf(
    "if", "then", "else", "elif", "fi", "for", "in", "while", "until", "do", "done", "case",
    "esac", "function", "return", "exit", "export", "local", "readonly", "unset", "shift",
    "break", "continue", "source", "trap"
)

private val DEFAULT_SCSS_KEYWORDS: Set<String> = setOf(
    "solid", "dashed", "dotted", "double", "none", "auto", "inherit", "initial", "unset",
    "flex", "grid", "block", "inline", "inline-block", "inline-flex", "hidden", "visible",
    "scroll", "pointer", "default", "bold", "normal", "lighter", "bolder", "center", "left",
    "right", "top", "bottom", "relative", "absolute", "fixed", "sticky", "ease", "ease-in",
    "ease-out", "ease-in-out", "linear", "infinite", "and", "or", "not", "only", "screen",
    "from", "to", "through", "in"
)
