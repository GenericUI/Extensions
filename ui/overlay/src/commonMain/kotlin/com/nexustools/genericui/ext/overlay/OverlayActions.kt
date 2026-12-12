package com.nexustools.genericui.ext.overlay

/**
 * Domain-agnostic action callbacks invoked by an [AbstractOverlay], its [OverlayElement]s,
 * and [OverlayInputRouter]. Domain-specific callbacks (such as [MediaOverlayActions]) live in
 * typed action facets accessed via [getFacet] and [withFacet].
 */
data class OverlayActions(
    val onPrimaryAction: (() -> Unit)? = null,
    val onSecondaryAction: (() -> Unit)? = null,
    val onToggleFullscreen: (() -> Unit)? = null,
    val onAction: ((actionId: String, payload: Any?) -> Unit)? = null,
    val facets: Map<OverlayActionFacetKey<*>, Any> = emptyMap()
) {
    /**
     * Retrieves the typed action facet associated with [key], or `null` if absent.
     */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> getFacet(key: OverlayActionFacetKey<T>): T? = facets[key] as? T

    /**
     * Returns a copy of these actions with [key] mapped to [value].
     */
    fun <T : Any> withFacet(key: OverlayActionFacetKey<T>, value: T): OverlayActions =
        copy(facets = facets + (key to value))

    /**
     * Returns a copy of these actions with any facet for [key] removed.
     */
    fun withoutFacet(key: OverlayActionFacetKey<*>): OverlayActions =
        if (facets.containsKey(key)) copy(facets = facets - key) else this

    /**
     * Merges callbacks and typed action facets from [incoming], falling back to callbacks in `this`.
     */
    @Suppress("UNCHECKED_CAST")
    internal fun mergeWith(incoming: OverlayActions): OverlayActions {
        val mergedFacets = if (facets.isEmpty()) {
            incoming.facets
        } else if (incoming.facets.isEmpty()) {
            facets
        } else {
            val combined = facets.toMutableMap()
            for ((rawKey, rawIncoming) in incoming.facets) {
                val existing = combined[rawKey]
                combined[rawKey] = if (existing != null) {
                    (rawKey as OverlayActionFacetKey<Any>).merge(existing, rawIncoming)
                } else {
                    rawIncoming
                }
            }
            combined.toMap()
        }
        return OverlayActions(
            onPrimaryAction = incoming.onPrimaryAction ?: onPrimaryAction,
            onSecondaryAction = incoming.onSecondaryAction ?: onSecondaryAction,
            onToggleFullscreen = incoming.onToggleFullscreen ?: onToggleFullscreen,
            onAction = incoming.onAction ?: onAction,
            facets = mergedFacets
        )
    }
}
