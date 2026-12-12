package com.nexustools.genericui.ext.pip

/**
 * Typed capability contract implemented by components that can be showcased inside a
 * Picture-in-Picture window or floating PiP host.
 */
interface PipTarget {
    val pipContentKind: PipContentKind
    val isPipEligible: Boolean
        get() = true
}
