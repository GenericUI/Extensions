package com.nexustools.genericui.ext.pip

import kotlin.jvm.JvmInline

/**
 * Extensible Picture-in-Picture content kind identifier used by [PipTarget], [PipCapabilities],
 * and [PipRegistry] target classifiers.
 */
@JvmInline
value class PipContentKind(val id: String) {
    companion object {
        val VIDEO: PipContentKind = PipContentKind("video")
        val CANVAS: PipContentKind = PipContentKind("canvas")
        val GENERIC: PipContentKind = PipContentKind("generic")
    }
}
