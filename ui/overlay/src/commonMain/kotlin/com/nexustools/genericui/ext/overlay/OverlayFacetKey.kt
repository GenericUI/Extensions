package com.nexustools.genericui.ext.overlay

/**
 * Strongly typed key identifying a domain facet stored inside [OverlayState].
 */
interface OverlayFacetKey<T : Any> {
    /**
     * Merges an [existing] facet value with an [incoming] value when an overlay attaches to a host.
     */
    fun merge(existing: T, incoming: T): T = incoming
}
