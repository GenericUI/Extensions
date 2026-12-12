package com.nexustools.genericui.ext.pip

import com.nexustools.genericui.core.AbstractComponent

/**
 * Domain-agnostic session source contract implemented by Fragments or stage views supplying
 * a PiP target component, aspect ratio, title, auto-enter eligibility, and PiP control callbacks.
 */
interface PipSessionSource {
    val pipTarget: AbstractComponent?
    val shouldAutoEnterPip: Boolean
    val pipAspectRatio: Pair<Int, Int>
    val pipTitle: String
    val pipActions: List<PipAction>
        get() = emptyList()

    fun onPipPrimaryAction() {}
    fun onPipCloseRequested() {}
    fun onPipDoubleClickRequested() {}
}
