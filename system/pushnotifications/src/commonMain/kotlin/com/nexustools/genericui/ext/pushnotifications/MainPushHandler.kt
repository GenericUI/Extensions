package com.nexustools.genericui.ext.pushnotifications

/**
 * Marks the primary [PushBackgroundHandler] implementation discovered by build-time codegen
 * and headless platform receivers/services.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
annotation class MainPushHandler
