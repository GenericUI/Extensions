package com.nexustools.genericui.component.media

/**
 * Descriptor used to create a [VKComputePipeline].
 */
data class VKComputePipelineDescriptor(
    val computeShader: VKShaderModule,
    val entryPoint: String = "main",
    val bindings: List<VKBindingLayout> = emptyList(),
    val pushConstantSizeBytes: Int = 0,
    val specializationConstants: Map<Int, Int> = emptyMap(),
    val label: String? = null
)
