package com.nexustools.genericui.ext.schema

import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.knode.schema.BooleanFieldSpec
import com.nexustools.knode.schema.ColorFieldSpec
import com.nexustools.knode.schema.CompoundNumberFieldSpec
import com.nexustools.knode.schema.CubicBezierFieldSpec
import com.nexustools.knode.schema.CustomFieldSpec
import com.nexustools.knode.schema.DoubleFieldSpec
import com.nexustools.knode.schema.IntFieldSpec
import com.nexustools.knode.schema.ObjectListFieldSpec
import com.nexustools.knode.schema.OrderedMultiSelectFieldSpec
import com.nexustools.knode.schema.PolymorphicRowListFieldSpec
import com.nexustools.knode.schema.SchemaEvalContext
import com.nexustools.knode.schema.SchemaFieldSpec
import com.nexustools.knode.schema.SelectFieldSpec
import com.nexustools.knode.schema.StringFieldSpec

internal object SchemaNodeControllerFactory {

    fun createFieldController(
        spec: SchemaFieldSpec,
        labelText: String,
        compactInline: Boolean,
        hostForm: SchemaForm?,
        labelTranslator: ((String) -> String)?,
        customRenderers: Map<String, SchemaCustomFieldRenderer>,
        evalContextProvider: () -> SchemaEvalContext,
        deferInitialOptionsLoad: Boolean = false,
        bezierPreviewFactories: Map<String, (values: List<Float>, onUpdate: (List<Float>) -> Unit) -> AbstractComponent> = emptyMap()
    ): SchemaFieldController = when (spec) {
        is BooleanFieldSpec -> BooleanSchemaFieldController(spec, labelText, compactInline)
        is IntFieldSpec -> IntSchemaFieldController(spec, labelText, compactInline)
        is DoubleFieldSpec -> DoubleSchemaFieldController(spec, labelText, compactInline)
        is CompoundNumberFieldSpec -> CompoundNumberSchemaFieldController(spec, labelText, compactInline)
        is StringFieldSpec -> StringSchemaFieldController(spec, labelText, compactInline)
        is ColorFieldSpec -> ColorSchemaFieldController(spec, labelText, compactInline)
        is SelectFieldSpec -> SelectSchemaFieldController(
            spec,
            labelText,
            compactInline,
            evalContextProvider(),
            deferInitialOptionsLoad = deferInitialOptionsLoad
        )
        is OrderedMultiSelectFieldSpec -> OrderedMultiSelectSchemaFieldController(
            spec,
            labelText,
            compactInline,
            evalContextProvider(),
            deferInitialOptionsLoad = deferInitialOptionsLoad
        )
        is PolymorphicRowListFieldSpec -> PolymorphicRowListSchemaFieldController(
            polySpec = spec,
            initialLabel = labelText,
            compactInline = compactInline,
            labelTranslator = labelTranslator,
            evalContextProvider = evalContextProvider,
            controllerFactory = { slotSpec, slotLabel, slotCompact ->
                createFieldController(
                    spec = slotSpec,
                    labelText = slotLabel,
                    compactInline = slotCompact,
                    hostForm = hostForm,
                    labelTranslator = labelTranslator,
                    customRenderers = customRenderers,
                    evalContextProvider = evalContextProvider,
                    bezierPreviewFactories = bezierPreviewFactories
                )
            }
        )
        is CubicBezierFieldSpec -> {
            val schemaId = hostForm?.schema?.id.orEmpty()
            val previewFactory = bezierPreviewFactories[spec.key]
                ?: SchemaUiRendererRegistry.getBezierPreviewFactory(schemaId, spec.key)
            CubicBezierSchemaFieldController(
                bezierSpec = spec,
                initialLabel = labelText,
                compactInline = compactInline,
                previewFactory = previewFactory
            )
        }
        is ObjectListFieldSpec -> ObjectListSchemaFieldController(
            listSpec = spec,
            initialLabel = labelText,
            compactInline = compactInline,
            labelTranslator = labelTranslator,
            customRenderers = customRenderers,
            evalContextProvider = evalContextProvider
        )
        is CustomFieldSpec -> {
            val renderer = customRenderers[spec.key]
                ?: customRenderers[spec.rendererId]
                ?: SchemaUiRendererRegistry.getCustomRenderer(spec.rendererId)
                ?: throw IllegalStateException(
                    "No SchemaCustomFieldRenderer registered for rendererId='${spec.rendererId}' (field '${spec.key}')."
                )
            val resolvedForm = hostForm
                ?: throw IllegalStateException(
                    "CustomFieldSpec '${spec.key}' requires a mounted host SchemaForm."
                )
            renderer.createFieldController(
                spec = spec,
                initialContext = evalContextProvider(),
                labelText = labelText,
                hostForm = resolvedForm
            )
        }
    }
}
