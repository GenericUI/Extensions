package com.nexustools.genericui.ext.aichat

import com.nexustools.genericui.exception.GenericUiException
import com.nexustools.genericui.util.ConfigDirectory
import com.nexustools.knode.aitooling.config.AiConfigStorage

/**
 * [AiConfigStorage] implementation persisting AI tooling JSON configuration inside a GenericUI
 * [ConfigDirectory].
 */
class ConfigDirectoryAiConfigStorage(
    val configDirectory: ConfigDirectory,
    val fileName: String = DEFAULT_FILE_NAME
) : AiConfigStorage {

    init {
        require(fileName.isNotBlank()) { "Config fileName must not be blank." }
    }

    override suspend fun readText(): String? =
        configDirectory.readTextAsync(fileName)

    override suspend fun writeText(content: String) {
        configDirectory.ensureExists()
        val ok = configDirectory.writeTextAsync(fileName, content)
        if (!ok) {
            throw GenericUiException(
                "Failed to write AI tooling configuration '$fileName' to '${configDirectory.directoryPath}'."
            )
        }
    }

    companion object {
        const val DEFAULT_FILE_NAME: String = "config.json"
    }
}
