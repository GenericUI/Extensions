package com.nexustools.genericui.ext.canvas2d.remote

/**
 * Framed binary vector/state opcodes transmitted by `Canvas2DRemote` without pixel streaming.
 */
enum class Canvas2DRemoteCommandOp(val code: Byte) {
    RESET(1),
    SAVE(2),
    RESTORE(3),
    RESIZE(4),
    SCALE(5),
    ROTATE(6),
    TRANSLATE(7),
    TRANSFORM(8),
    SET_TRANSFORM(9),
    RESET_TRANSFORM(10),
    GLOBAL_ALPHA(11),
    FILL_COLOR(12),
    STROKE_COLOR(13),
    LINE_WIDTH(14),
    LINE_CAP(15),
    LINE_JOIN(16),
    SHADOW(17),
    CLEAR_SHADOW(18),
    CLEAR_RECT(19),
    FILL_RECT(20),
    STROKE_RECT(21),
    ROUND_RECT(22),
    BEGIN_PATH(23),
    CLOSE_PATH(24),
    MOVE_TO(25),
    LINE_TO(26),
    QUADRATIC_CURVE_TO(27),
    BEZIER_CURVE_TO(28),
    ARC(29),
    ELLIPSE(30),
    RECT(31),
    FILL(32),
    STROKE(33),
    CLIP(34),
    SET_FONT(35),
    TEXT_ALIGN(36),
    TEXT_BASELINE(37),
    FILL_TEXT(38),
    STROKE_TEXT(39),
    SWAP_BUFFERS(40);

    companion object {
        fun fromCode(code: Byte): Canvas2DRemoteCommandOp =
            entries.firstOrNull { it.code == code }
                ?: throw IllegalArgumentException("Unknown Canvas2DRemoteCommandOp: $code")
    }
}
