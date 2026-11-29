package com.nexustools.genericui.ext.daemongui

import com.nexustools.genericui.component.fragment.Fragment
import kotlin.reflect.KClass

/**
 * Metadata descriptor for fragments registered into [DaemonGuiExtension].
 */
data class DaemonGuiFragmentDescriptor(
    val id: String,
    val label: String,
    val route: String,
    val fragmentClass: KClass<out Fragment>,
    val showInTray: Boolean = true
)
