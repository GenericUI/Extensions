package com.nexustools.genericui.ext.schema

import com.nexustools.genericui.component.form.SelectOption
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.knode.schema.SchemaOption
import com.nexustools.knode.schema.SchemaOptionResolver
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * Thread-safe GenericUI registry mapping custom field `rendererId`s, per-field
 * cubic-Bezier preview factories, and per-group mount callbacks to UI hooks decoupled
 * from pure-KNode schema specifications.
 */
@OptIn(ExperimentalAtomicApi::class)
object SchemaUiRendererRegistry {

    private data class HookKey(val schemaId: String, val nodeKey: String)

    private data class Snapshot(
        val customRenderers: Map<String, SchemaCustomFieldRenderer> = emptyMap(),
        val bezierPreviewFactories: Map<HookKey, (List<Float>, (List<Float>) -> Unit) -> AbstractComponent> = emptyMap(),
        val groupOnMountedCallbacks: Map<HookKey, (SchemaForm) -> Unit> = emptyMap()
    )

    private val state = AtomicReference(Snapshot())

    fun registerCustomRenderer(renderer: SchemaCustomFieldRenderer) {
        while (true) {
            val cur = state.load()
            val next = LinkedHashMap(cur.customRenderers).apply {
                put(renderer.rendererId, renderer)
            }
            if (state.compareAndSet(cur, cur.copy(customRenderers = next))) {
                return
            }
        }
    }

    fun unregisterCustomRenderer(rendererId: String) {
        while (true) {
            val cur = state.load()
            val next = LinkedHashMap(cur.customRenderers).apply { remove(rendererId) }
            if (state.compareAndSet(cur, cur.copy(customRenderers = next))) {
                return
            }
        }
    }

    fun getCustomRenderer(rendererId: String): SchemaCustomFieldRenderer? =
        state.load().customRenderers[rendererId]

    fun registerBezierPreviewFactory(
        schemaId: String,
        fieldKey: String,
        factory: (values: List<Float>, onUpdate: (List<Float>) -> Unit) -> AbstractComponent
    ) {
        val key = HookKey(schemaId, fieldKey)
        while (true) {
            val cur = state.load()
            val next = LinkedHashMap(cur.bezierPreviewFactories).apply {
                put(key, factory)
            }
            if (state.compareAndSet(cur, cur.copy(bezierPreviewFactories = next))) {
                return
            }
        }
    }

    fun unregisterBezierPreviewFactory(schemaId: String, fieldKey: String) {
        val key = HookKey(schemaId, fieldKey)
        while (true) {
            val cur = state.load()
            val next = LinkedHashMap(cur.bezierPreviewFactories).apply { remove(key) }
            if (state.compareAndSet(cur, cur.copy(bezierPreviewFactories = next))) {
                return
            }
        }
    }

    fun getBezierPreviewFactory(
        schemaId: String,
        fieldKey: String
    ): ((values: List<Float>, onUpdate: (List<Float>) -> Unit) -> AbstractComponent)? =
        state.load().bezierPreviewFactories[HookKey(schemaId, fieldKey)]

    fun registerGroupOnMounted(
        schemaId: String,
        groupKey: String,
        callback: (SchemaForm) -> Unit
    ) {
        val key = HookKey(schemaId, groupKey)
        while (true) {
            val cur = state.load()
            val next = LinkedHashMap(cur.groupOnMountedCallbacks).apply {
                put(key, callback)
            }
            if (state.compareAndSet(cur, cur.copy(groupOnMountedCallbacks = next))) {
                return
            }
        }
    }

    fun unregisterGroupOnMounted(schemaId: String, groupKey: String) {
        val key = HookKey(schemaId, groupKey)
        while (true) {
            val cur = state.load()
            val next = LinkedHashMap(cur.groupOnMountedCallbacks).apply { remove(key) }
            if (state.compareAndSet(cur, cur.copy(groupOnMountedCallbacks = next))) {
                return
            }
        }
    }

    fun getGroupOnMounted(schemaId: String, groupKey: String): ((SchemaForm) -> Unit)? =
        state.load().groupOnMountedCallbacks[HookKey(schemaId, groupKey)]

    internal fun coerceOptionsList(constraintValue: Any?): List<SchemaOption>? {
        val items = when (constraintValue) {
            is List<*> -> constraintValue
            is Collection<*> -> constraintValue.toList()
            is Array<*> -> constraintValue.toList()
            else -> return SchemaOptionResolver.coerceOptionsList(constraintValue)
        }
        val mapped = items.map { item ->
            if (item is SelectOption) {
                SchemaOption(value = item.value, label = item.label, disabled = item.disabled)
            } else {
                item
            }
        }
        return SchemaOptionResolver.coerceOptionsList(mapped)
    }

    fun clear() {
        state.store(Snapshot())
    }
}
