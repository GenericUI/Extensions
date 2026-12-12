package com.nexustools.genericui.ext.media

import com.nexustools.genericui.component.media.MediaSourceOptions

/**
 * Hook resolving logical playback URLs and [MediaSourceOptions] prior to platform transport
 * opening, intended for tests or custom host URL translation.
 */
fun interface MediaSourceResolver {
    fun resolve(url: String, options: MediaSourceOptions): ResolvedMediaSource
}
