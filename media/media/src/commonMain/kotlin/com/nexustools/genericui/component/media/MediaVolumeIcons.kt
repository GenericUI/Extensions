package com.nexustools.genericui.component.media

import com.nexustools.genericui.component.media.res.GeneratedResourceRegistry
import com.nexustools.genericui.component.media.res.R
import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.resources.ResourceID

/**
 * Exposes `:extensions:media:media`'s layered 3-wave speaker vector drawables from [R.drawable].
 */
object MediaVolumeIcons {
    init {
        GeneratedResourceRegistry.ensureInitialized(Resources.activeTable)
    }

    val speaker: ResourceID get() = R.drawable.ic_volume_speaker
    val muteCross: ResourceID get() = R.drawable.ic_volume_mute_cross
    val wave1: ResourceID get() = R.drawable.ic_volume_wave_1
    val wave2: ResourceID get() = R.drawable.ic_volume_wave_2
    val wave3: ResourceID get() = R.drawable.ic_volume_wave_3
}
