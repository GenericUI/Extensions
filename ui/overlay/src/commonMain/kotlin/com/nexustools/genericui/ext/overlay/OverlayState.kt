package com.nexustools.genericui.ext.overlay

/**
 * Domain-agnostic state snapshot rendered by an [AbstractOverlay] and its [OverlayElement]s.
 * Domain-specific state (such as [MediaOverlayState]) lives in typed facets accessed via
 * [getFacet] and [withFacet].
 */
data class OverlayState(
    val title: String = "",
    val subtitle: String = "",
    val statusText: String = "",
    val isLoading: Boolean = false,
    val isFullscreen: Boolean = false,
    val facets: Map<OverlayFacetKey<*>, Any> = emptyMap()
) {
    /**
     * Retrieves the typed facet value associated with [key], or `null` if absent.
     */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> getFacet(key: OverlayFacetKey<T>): T? = facets[key] as? T

    /**
     * Returns a copy of this state with [key] mapped to [value].
     */
    fun <T : Any> withFacet(key: OverlayFacetKey<T>, value: T): OverlayState =
        copy(facets = facets + (key to value))

    /**
     * Returns a copy of this state with any facet for [key] removed.
     */
    fun withoutFacet(key: OverlayFacetKey<*>): OverlayState =
        if (facets.containsKey(key)) copy(facets = facets - key) else this

    /**
     * Merges base fields and typed facets from [incoming] on top of this state snapshot.
     */
    @Suppress("UNCHECKED_CAST")
    internal fun mergeWith(incoming: OverlayState): OverlayState {
        val mergedFacets = if (facets.isEmpty()) {
            incoming.facets
        } else if (incoming.facets.isEmpty()) {
            facets
        } else {
            val combined = facets.toMutableMap()
            for ((rawKey, rawIncoming) in incoming.facets) {
                val existing = combined[rawKey]
                combined[rawKey] = if (existing != null) {
                    (rawKey as OverlayFacetKey<Any>).merge(existing, rawIncoming)
                } else {
                    rawIncoming
                }
            }
            combined.toMap()
        }
        return incoming.copy(
            title = incoming.title.ifBlank { title },
            subtitle = incoming.subtitle.ifBlank { subtitle },
            statusText = incoming.statusText.ifBlank { statusText },
            isLoading = incoming.isLoading || isLoading,
            isFullscreen = incoming.isFullscreen || isFullscreen,
            facets = mergedFacets
        )
    }
}
