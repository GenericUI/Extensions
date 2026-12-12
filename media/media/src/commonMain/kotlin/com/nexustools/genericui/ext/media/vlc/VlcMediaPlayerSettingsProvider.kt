package com.nexustools.genericui.ext.media.vlc

import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.MediaPlayerSettingsProvider
import com.nexustools.genericui.ext.media.MediaPlayerSettingsSchemaFactory
import com.nexustools.genericui.ext.media.MediaPlayerSettingsTarget
import com.nexustools.knode.schema.ObjectSchema

/**
 * [MediaPlayerSettingsProvider] exposing [MediaExtension.vlcConfiguration] schemas and
 * runtime settings when a LibVLC backend is active.
 */
class VlcMediaPlayerSettingsProvider : MediaPlayerSettingsProvider {
    override fun hasConfigurableSettings(target: MediaPlayerSettingsTarget): Boolean =
        MediaExtension.supportsVlcConfiguration

    override fun buildSettingsSchema(target: MediaPlayerSettingsTarget): ObjectSchema =
        MediaPlayerSettingsSchemaFactory.buildVlcSettingsSchema(target)

    override fun getSettingsValues(): Map<String, Any?> =
        MediaPlayerSettingsSchemaFactory.toValueMap(MediaExtension.vlcConfiguration)

    override fun applySettingsValues(values: Map<String, Any?>) {
        MediaExtension.vlcConfiguration = MediaPlayerSettingsSchemaFactory.fromValueMap(
            values = values,
            base = MediaExtension.vlcConfiguration
        )
    }
}
