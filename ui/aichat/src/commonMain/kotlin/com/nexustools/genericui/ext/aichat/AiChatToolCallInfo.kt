package com.nexustools.genericui.ext.aichat

import com.nexustools.knode.codecs.BinaryValue

/**
 * UI presentation state for a single live or completed tool invocation rendered in [AiChatToolCallCard].
 */
data class AiChatToolCallInfo(
    val id: String,
    val name: String,
    val rawArgs: String = "{}",
    val partialArgs: BinaryValue = BinaryValue.ofObject(emptyMap()),
    val status: AiToolCallStatus = AiToolCallStatus.PENDING,
    val statusLabel: String = "",
    val resultText: String? = null,
    val errorMessage: String? = null,
    val previewBase64: String? = null,
    val durationMs: Long = 0L
)
