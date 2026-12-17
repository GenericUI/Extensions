package com.nexustools.genericui.ext.media.vlc

/**
 * LibVLC video deinterlacing mode passed to `--deinterlace` and `--deinterlace-mode`.
 *
 * Uses official VLC 3.0 instance semantics: `OFF` disables deinterlacing (`--deinterlace=0`),
 * while `AUTO` and named algorithms configure `--deinterlace=-1` (*Automatic*) so LibVLC applies
 * the selected filter only when decoded pictures are flagged interlaced.
 */
enum class VlcDeinterlaceMode(
    val id: String,
    val vlcState: Int,
    val vlcMode: String?,
    val displayName: String
) {
    OFF("off", 0, null, "Off"),
    AUTO("auto", -1, "auto", "Auto"),
    YADIF("yadif", -1, "yadif", "Yadif"),
    YADIF2X("yadif2x", -1, "yadif2x", "Yadif (2x)"),
    BLEND("blend", -1, "blend", "Blend"),
    BOB("bob", -1, "bob", "Bob"),
    LINEAR("linear", -1, "linear", "Linear"),
    X("x", -1, "x", "X");

    companion object {
        fun fromId(id: String): VlcDeinterlaceMode {
            val trimmed = id.trim()
            return entries.firstOrNull {
                it.id.equals(trimmed, ignoreCase = true) ||
                    it.name.equals(trimmed, ignoreCase = true)
            } ?: AUTO
        }
    }
}
