package com.nexustools.genericui.ext.media

import com.nexustools.genericui.component.media.MediaSourceOptions

/**
 * Resolution output from [MediaSourceResolver]. When [resolvedUrl] is `null`, the player treats
 * the logical source as ready without opening a platform transport stream.
 */
data class ResolvedMediaSource(
    val resolvedUrl: String?,
    val options: MediaSourceOptions
)
