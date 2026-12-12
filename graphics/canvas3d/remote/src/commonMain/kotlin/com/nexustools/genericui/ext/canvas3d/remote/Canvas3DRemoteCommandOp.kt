package com.nexustools.genericui.ext.canvas3d.remote

/**
 * Framed binary OpenGL ES / scene draw command opcodes for `:extensions:graphics:canvas3d:remote`.
 */
enum class Canvas3DRemoteCommandOp(val code: Byte) {
    VIEWPORT(1),
    SCISSOR(2),
    CLEAR_COLOR(3),
    CLEAR_DEPTH(4),
    CLEAR_STENCIL(5),
    CLEAR(6),
    ENABLE(7),
    DISABLE(8),
    BLEND_FUNC(9),
    BLEND_FUNC_SEPARATE(10),
    BLEND_EQUATION(11),
    DEPTH_FUNC(12),
    DEPTH_MASK(13),
    CULL_FACE(14),
    FRONT_FACE(15),
    CREATE_SHADER(16),
    DELETE_SHADER(17),
    CREATE_PROGRAM(18),
    USE_PROGRAM(19),
    DELETE_PROGRAM(20),
    REGISTER_UNIFORM(21),
    UNIFORM_1I(22),
    UNIFORM_1F(23),
    UNIFORM_2F(24),
    UNIFORM_3F(25),
    UNIFORM_4F(26),
    UNIFORM_MAT3(27),
    UNIFORM_MAT4(28),
    CREATE_BUFFER(29),
    BIND_BUFFER(30),
    BUFFER_DATA_FLOAT(31),
    BUFFER_DATA_INT(32),
    BUFFER_DATA_SHORT(33),
    BUFFER_DATA_BYTE(34),
    DELETE_BUFFER(35),
    ENABLE_VERTEX_ATTRIB(36),
    DISABLE_VERTEX_ATTRIB(37),
    VERTEX_ATTRIB_POINTER(38),
    CREATE_TEXTURE(39),
    BIND_TEXTURE(40),
    ACTIVE_TEXTURE(41),
    TEX_IMAGE_2D(42),
    TEX_PARAMETERS(43),
    GENERATE_MIPMAP(44),
    DELETE_TEXTURE(45),
    DRAW_ARRAYS(46),
    DRAW_ELEMENTS(47),
    DRAW_ARRAYS_INSTANCED(48),
    DRAW_ELEMENTS_INSTANCED(49),
    FLUSH(50),
    FINISH(51),
    REGISTER_ATTRIB(52),
    CREATE_FRAMEBUFFER(53),
    BIND_FRAMEBUFFER(54),
    FRAMEBUFFER_TEXTURE_2D(55),
    DELETE_FRAMEBUFFER(56);

    companion object {
        fun fromCode(code: Byte): Canvas3DRemoteCommandOp =
            entries.firstOrNull { it.code == code }
                ?: throw IllegalArgumentException("Unknown Canvas3DRemoteCommandOp: $code")
    }
}
