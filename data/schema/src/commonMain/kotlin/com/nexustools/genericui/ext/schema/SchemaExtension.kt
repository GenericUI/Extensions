package com.nexustools.genericui.ext.schema

import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.schema.ObjectSchema
import com.nexustools.knode.schema.SchemaColorConverter
import com.nexustools.knode.schema.SchemaDescriptor
import com.nexustools.knode.schema.SchemaRegistry
import com.nexustools.knode.schema.SchemaValueCodec
import kotlin.concurrent.Volatile

/**
 * Primary programmatic entry point and runtime installer for GenericUI's schema-driven forms and modal dialogs.
 */
object SchemaExtension {

    @Volatile
    private var installed: Boolean = false

    private object RgbaColorConverter : SchemaColorConverter {
        override fun canConvert(value: Any): Boolean = value is RgbaColor

        override fun toRgbaComponents(value: Any): IntArray? {
            val c = value as? RgbaColor ?: return null
            return intArrayOf(c.r, c.g, c.b, c.a)
        }

        override fun fromRgbaComponents(r: Int, g: Int, b: Int, a: Int): Any =
            RgbaColor(r, g, b, a)
    }

    init {
        install()
    }

    fun install() {
        if (installed && SchemaValueCodec.externalColorConverter() === RgbaColorConverter) {
            return
        }
        SchemaValueCodec.registerExternalColorConverter(RgbaColorConverter)
        installed = true
    }

    fun createForm(
        schema: ObjectSchema,
        layoutMode: SchemaLayoutMode = SchemaLayoutMode.STACKED,
        initialData: Map<String, Any?>? = null,
        labelTranslator: ((String) -> String)? = null,
        customRenderers: Map<String, SchemaCustomFieldRenderer> = emptyMap(),
        showHeader: Boolean = false,
        bezierPreviewFactories: Map<String, (values: List<Float>, onUpdate: (List<Float>) -> Unit) -> AbstractComponent> = emptyMap(),
        groupMountCallbacks: Map<String, (SchemaForm) -> Unit> = emptyMap()
    ): SchemaForm = SchemaForm(
        schema = schema,
        layoutMode = layoutMode,
        initialData = initialData,
        labelTranslator = labelTranslator,
        customRenderers = customRenderers,
        showHeader = showHeader,
        bezierPreviewFactories = bezierPreviewFactories,
        groupMountCallbacks = groupMountCallbacks
    )

    fun <T : Any> createForm(
        descriptor: SchemaDescriptor<T>,
        initialInstance: T = descriptor.defaultInstance(),
        layoutMode: SchemaLayoutMode = SchemaLayoutMode.STACKED,
        labelTranslator: ((String) -> String)? = null,
        customRenderers: Map<String, SchemaCustomFieldRenderer> = emptyMap(),
        showHeader: Boolean = false,
        bezierPreviewFactories: Map<String, (values: List<Float>, onUpdate: (List<Float>) -> Unit) -> AbstractComponent> = emptyMap(),
        groupMountCallbacks: Map<String, (SchemaForm) -> Unit> = emptyMap()
    ): SchemaForm = SchemaForm(
        schema = descriptor.schema,
        layoutMode = layoutMode,
        initialData = descriptor.toValueMap(initialInstance),
        labelTranslator = labelTranslator,
        customRenderers = customRenderers,
        showHeader = showHeader,
        bezierPreviewFactories = bezierPreviewFactories,
        groupMountCallbacks = groupMountCallbacks
    )

    inline fun <reified T : Any> createForm(
        initialInstance: T? = null,
        layoutMode: SchemaLayoutMode = SchemaLayoutMode.STACKED,
        noinline labelTranslator: ((String) -> String)? = null,
        customRenderers: Map<String, SchemaCustomFieldRenderer> = emptyMap(),
        showHeader: Boolean = false,
        bezierPreviewFactories: Map<String, (values: List<Float>, onUpdate: (List<Float>) -> Unit) -> AbstractComponent> = emptyMap(),
        groupMountCallbacks: Map<String, (SchemaForm) -> Unit> = emptyMap()
    ): SchemaForm {
        val descriptor = SchemaRegistry.getForClass<T>()
            ?: throw IllegalStateException("No SchemaDescriptor registered for ${T::class.simpleName}.")
        return createForm(
            descriptor = descriptor,
            initialInstance = initialInstance ?: descriptor.defaultInstance(),
            layoutMode = layoutMode,
            labelTranslator = labelTranslator,
            customRenderers = customRenderers,
            showHeader = showHeader,
            bezierPreviewFactories = bezierPreviewFactories,
            groupMountCallbacks = groupMountCallbacks
        )
    }

    fun createModal(
        schema: ObjectSchema,
        initialData: Map<String, Any?>? = null,
        layoutMode: SchemaLayoutMode = SchemaLayoutMode.STACKED,
        labelTranslator: ((String) -> String)? = null,
        customRenderers: Map<String, SchemaCustomFieldRenderer> = emptyMap(),
        modalTitle: String = schema.title,
        applyButtonText: String = "Apply",
        cancelButtonText: String = "Cancel",
        resetDefaultsButtonText: String = "Reset Defaults",
        showPresetSelector: Boolean = schema.presets.isNotEmpty(),
        showResetDefaultsButton: Boolean = true,
        headerSlot: AbstractComponent? = null,
        previewSlot: AbstractComponent? = null,
        validateOnApply: Boolean = true,
        closeOnApply: Boolean = true,
        onApply: ((SchemaForm, Map<String, Any?>) -> Unit)? = null,
        onCancel: ((SchemaForm) -> Unit)? = null
    ): SchemaModal = SchemaModal(
        schema = schema,
        initialData = initialData,
        layoutMode = layoutMode,
        labelTranslator = labelTranslator,
        customRenderers = customRenderers,
        modalTitle = modalTitle,
        applyButtonText = applyButtonText,
        cancelButtonText = cancelButtonText,
        resetDefaultsButtonText = resetDefaultsButtonText,
        showPresetSelector = showPresetSelector,
        showResetDefaultsButton = showResetDefaultsButton,
        headerSlot = headerSlot,
        previewSlot = previewSlot,
        validateOnApply = validateOnApply,
        closeOnApply = closeOnApply,
        onApply = onApply,
        onCancel = onCancel
    )

    fun <T : Any> createModal(
        descriptor: SchemaDescriptor<T>,
        initialInstance: T = descriptor.defaultInstance(),
        layoutMode: SchemaLayoutMode = SchemaLayoutMode.STACKED,
        labelTranslator: ((String) -> String)? = null,
        customRenderers: Map<String, SchemaCustomFieldRenderer> = emptyMap(),
        modalTitle: String = descriptor.schema.title,
        applyButtonText: String = "Apply",
        cancelButtonText: String = "Cancel",
        resetDefaultsButtonText: String = "Reset Defaults",
        headerSlot: AbstractComponent? = null,
        previewSlot: AbstractComponent? = null,
        validateOnApply: Boolean = true,
        closeOnApply: Boolean = true,
        onApply: ((T) -> Unit)? = null,
        onCancel: (() -> Unit)? = null
    ): SchemaModal = SchemaModal.forData(
        descriptor = descriptor,
        initialInstance = initialInstance,
        layoutMode = layoutMode,
        labelTranslator = labelTranslator,
        customRenderers = customRenderers,
        modalTitle = modalTitle,
        applyButtonText = applyButtonText,
        cancelButtonText = cancelButtonText,
        resetDefaultsButtonText = resetDefaultsButtonText,
        headerSlot = headerSlot,
        previewSlot = previewSlot,
        validateOnApply = validateOnApply,
        closeOnApply = closeOnApply,
        onApply = onApply,
        onCancel = onCancel
    )

    inline fun <reified T : Any> createModal(
        initialInstance: T? = null,
        layoutMode: SchemaLayoutMode = SchemaLayoutMode.STACKED,
        noinline labelTranslator: ((String) -> String)? = null,
        customRenderers: Map<String, SchemaCustomFieldRenderer> = emptyMap(),
        modalTitle: String? = null,
        applyButtonText: String = "Apply",
        cancelButtonText: String = "Cancel",
        resetDefaultsButtonText: String = "Reset Defaults",
        headerSlot: AbstractComponent? = null,
        previewSlot: AbstractComponent? = null,
        validateOnApply: Boolean = true,
        closeOnApply: Boolean = true,
        noinline onApply: ((T) -> Unit)? = null,
        noinline onCancel: (() -> Unit)? = null
    ): SchemaModal = SchemaModal.forData<T>(
        initialInstance = initialInstance,
        layoutMode = layoutMode,
        labelTranslator = labelTranslator,
        customRenderers = customRenderers,
        modalTitle = modalTitle,
        applyButtonText = applyButtonText,
        cancelButtonText = cancelButtonText,
        resetDefaultsButtonText = resetDefaultsButtonText,
        headerSlot = headerSlot,
        previewSlot = previewSlot,
        validateOnApply = validateOnApply,
        closeOnApply = closeOnApply,
        onApply = onApply,
        onCancel = onCancel
    )
}
