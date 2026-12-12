package com.nexustools.genericui.ext.aichat

/**
 * Execution lifecycle state displayed by [AiChatToolCallCard].
 */
enum class AiToolCallStatus(val label: String) {
    PENDING("Pending"),
    STREAMING_ARGS("Streaming arguments"),
    RUNNING("Running"),
    COMPLETED("Completed"),
    FAILED("Failed"),
    CANCELLED("Cancelled")
}
