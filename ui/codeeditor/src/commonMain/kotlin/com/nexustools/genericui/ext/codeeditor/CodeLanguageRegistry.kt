package com.nexustools.genericui.ext.codeeditor

/**
 * Open registry mapping language identifiers, file extensions, and markdown fence tags to
 * [CodeLanguageDescriptor] instances for [SyntaxTokenizer] and [IdeCodeEditor].
 *
 * Pre-populated with every built-in [CodeLanguage] preset while allowing callers to register
 * custom languages or override rules at runtime without editing closed `when` switches.
 */
object CodeLanguageRegistry {
    private val descriptors = linkedMapOf<String, CodeLanguageDescriptor>()

    init {
        restoreDefaults()
    }

    fun register(descriptor: CodeLanguageDescriptor) {
        descriptors[descriptor.id.trim().lowercase()] = descriptor
    }

    fun unregister(id: String): CodeLanguageDescriptor? =
        descriptors.remove(id.trim().lowercase())

    fun findById(id: String): CodeLanguageDescriptor? =
        descriptors[id.trim().lowercase()]

    fun forLanguage(language: CodeLanguage): CodeLanguageDescriptor =
        descriptors[language.name.lowercase()] ?: language.toDescriptor()

    fun fromFileName(fileName: String): CodeLanguageDescriptor {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (ext.isNotEmpty()) {
            descriptors.values.firstOrNull { desc ->
                desc.extensions.any { it.equals(ext, ignoreCase = true) }
            }?.let { return it }
        }
        return forLanguage(CodeLanguage.PLAIN_TEXT)
    }

    fun fromFenceTag(tag: String): CodeLanguageDescriptor {
        val clean = tag.trim().lowercase()
        if (clean.isNotEmpty()) {
            descriptors.values.firstOrNull { desc ->
                desc.id.equals(clean, ignoreCase = true) ||
                    desc.displayName.equals(clean, ignoreCase = true) ||
                    desc.fenceTags.any { it.equals(clean, ignoreCase = true) } ||
                    desc.extensions.any { it.equals(clean, ignoreCase = true) }
            }?.let { return it }
        }
        return forLanguage(CodeLanguage.PLAIN_TEXT)
    }

    fun registeredLanguages(): List<CodeLanguageDescriptor> =
        descriptors.values.toList()

    fun restoreDefaults() {
        descriptors.clear()
        for (entry in CodeLanguage.entries) {
            register(entry.toDescriptor())
        }
    }
}
