package com.nexustools.genericui.ext.media.remote

/**
 * Framed binary media control and telemetry opcodes for `:extensions:media:media:remote`.
 */
enum class MediaRemoteCommandOp(val code: Byte) {
    // Server -> Client playback commands
    SET_SOURCE(1),
    PLAY(2),
    PAUSE(3),
    STOP(4),
    SEEK_TO(5),
    SET_PLAYBACK_SPEED(6),
    SET_VOLUME(7),
    SET_MUTED(8),
    SET_RESIZE_MODE(9),
    SET_PRELOAD_MODE(10),
    SET_LOOP(11),
    SELECT_AUDIO_TRACK(12),
    ADD_EXTERNAL_SUBTITLE(13),
    SELECT_SUBTITLE_TRACK(14),
    SET_INTERNAL_SUBTITLES_ENABLED(15),

    // Client -> Server playback telemetry & state updates
    TELEMETRY_TIME_UPDATE(50),
    TELEMETRY_DURATION_CHANGED(51),
    TELEMETRY_PLAYING_STATE(52),
    TELEMETRY_BUFFERING_STATE(53),
    TELEMETRY_MEDIA_READY(54),
    TELEMETRY_ENDED(55),
    TELEMETRY_ERROR(56),
    TELEMETRY_FRAME_PRESENTED(57);

    companion object {
        fun fromCode(code: Byte): MediaRemoteCommandOp =
            entries.firstOrNull { it.code == code }
                ?: throw IllegalArgumentException("Unknown MediaRemoteCommandOp: $code")
    }
}
