package com.nexustools.genericui.ext.overlay

/**
 * Strongly typed key identifying a domain action facet stored inside [OverlayActions].
 */
interface OverlayActionFacetKey<T : Any> {
    /**
     * Merges an [existing] action facet with an [incoming] action facet when an overlay attaches to a host.
     */
    fun merge(existing: T, incoming: T): T = incoming
}
