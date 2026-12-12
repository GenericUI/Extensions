package com.nexustools.genericui.ext.aichat

import com.nexustools.genericui.util.SecureCredentialStore
import com.nexustools.knode.aitooling.config.AiSecretStore

/**
 * [AiSecretStore] adapter delegating API keys and OAuth tokens marked `secret = true` in
 * `AiToolingSettingsSchema` to GenericUI's OS-backed [SecureCredentialStore].
 */
class SecureCredentialStoreAiSecretStore(
    val store: SecureCredentialStore
) : AiSecretStore {

    override suspend fun get(account: String): String? =
        store.get(account)

    override suspend fun set(account: String, secret: String) {
        store.set(account, secret)
    }

    override suspend fun delete(account: String) {
        store.delete(account)
    }
}
