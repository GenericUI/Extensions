package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.style.ThemeScope
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.genericui.style.css.PrecompiledStyleSheet
import kotlin.reflect.KClass

/**
 * Common contract implemented by all Alien root containers and fragments ([AlienContainer],
 * [AlienFragment], [AlienScrollFragment], [AlienFragmentHostFragment]).
 *
 * - Starts with the precompiled Bootstrap 5.3 stylesheet ([AlienPrecompiledBootstrapStyleSheet],
 *   identified by [BOOTSTRAP_STYLE_SHEET_ID]) active by default at index `0`.
 * - Allows callers to remove the default Bootstrap stylesheet via `removeStyleSheet(IAlien.BOOTSTRAP_STYLE_SHEET_ID)`
 *   (or `removeStyleSheet(AlienPrecompiledBootstrapStyleSheet)`) and add/remove custom stylesheets
 *   by path, [ResourceID], [PrecompiledStyleSheet], or [CssStyleSheet].
 * - Provides [insertApplicationStyleSheets] (`1` by default) to control where application/window
 *   stylesheets (`$ApplicationStyleSheets`) are inserted into the Alien stylesheet cascade
 *   (`[Bootstrap, $ApplicationStyleSheets, AllAdditionalStyleSheets...]` when `1`, disabled when `-1`).
 */
interface IAlien : ThemeScope {

    val isAlienModeActive: Boolean
        get() = !AlienExtension.platformBridge.isWebPassThrough

    val renderSession: AlienRenderSession?

    val alienSession: AlienRenderSession?
        get() = renderSession

    /**
     * Controls the index at which application/window stylesheets (`$ApplicationStyleSheets`) are
     * inserted into this [IAlien]'s stylesheet cascade (`1` by default):
     * - `1` (default): `[Bootstrap, $ApplicationStyleSheets, AllAdditionalStyleSheets...]`
     * - `0`: `[$ApplicationStyleSheets, Bootstrap, AllAdditionalStyleSheets...]`
     * - `-1` (or `< 0`): Application stylesheets are disabled for this [IAlien].
     */
    var insertApplicationStyleSheets: Int

    /**
     * Optional Kotlin-configured [ThemeMode] override for this [IAlien] root container/fragment
     * and child components such as `WebView`. When `null` (default), inherits from the active
     * GenericUI `Application` / system theme.
     */
    override var themeMode: ThemeMode?

    override fun addThemeModeListener(listener: (ThemeMode?) -> Unit): Disposable

    override fun removeThemeModeListener(listener: (ThemeMode?) -> Unit)

    fun addStyleSheet(styleSheetPath: String)

    fun addStyleSheet(styleSheetResourceId: ResourceID)

    fun addStyleSheet(styleSheet: PrecompiledStyleSheet)

    fun addStyleSheet(styleSheet: CssStyleSheet)

    fun removeStyleSheet(styleSheetPath: String): Boolean

    fun removeStyleSheet(styleSheetResourceId: ResourceID): Boolean

    fun removeStyleSheet(styleSheet: PrecompiledStyleSheet): Boolean

    fun removeStyleSheet(styleSheet: CssStyleSheet): Boolean

    fun hasStyleSheet(styleSheetPath: String): Boolean

    fun hasStyleSheet(styleSheetResourceId: ResourceID): Boolean

    fun hasStyleSheet(styleSheet: PrecompiledStyleSheet): Boolean

    fun hasStyleSheet(styleSheet: CssStyleSheet): Boolean =
        getStyleSheets().any { it.styleSheet === styleSheet }

    fun getStyleSheets(): List<PrecompiledStyleSheet>

    fun getStyleSheetPaths(): List<String>

    val isBootstrapStyleSheetEnabled: Boolean
        get() = hasStyleSheet(BOOTSTRAP_STYLE_SHEET_ID)

    fun getOrCreateRenderSession(): AlienRenderSession?

    fun resizeAlienViewport(width: Int, height: Int)

    fun repaintAlien(deltaMs: Float = 16.67f)

    fun requestAlienRepaint() {
        repaintAlien()
    }

    /**
     * Renders the Alien canvas layer and exports it as an [ImageBuffer].
     */
    fun exportCanvasImage(deltaMs: Float = 0f): ImageBuffer

    /**
     * Renders and exports this Alien surface as an [ImageBuffer], optionally compositing
     * any registered underlay slots beneath transparent cutouts.
     */
    suspend fun exportImage(deltaMs: Float = 0f, compositeUnderlays: Boolean = true): ImageBuffer

    /**
     * Renders and exports this Alien surface encoded according to [options].
     */
    suspend fun exportImageBytes(
        options: ImageEncodeOptions = ImageEncodeOptions(),
        deltaMs: Float = 0f,
        compositeUnderlays: Boolean = true
    ): ByteArray

    fun <T : NativeImpl<*>> registerAlienComponentImpl(
        componentClass: KClass<*>,
        creator: (AbstractComponent) -> T
    )

    companion object {
        /**
         * Canonical [ResourceID] for the default precompiled Bootstrap 5.3 stylesheet
         * ([AlienPrecompiledBootstrapStyleSheet]) attached to every [IAlien] by default.
         *
         * Pass this ID to [removeStyleSheet] to disable the default Bootstrap stylesheet on an
         * [AlienContainer] or [AlienFragment], or to [addStyleSheet] to re-enable it.
         */
        val BOOTSTRAP_STYLE_SHEET_ID: ResourceID
            get() = com.nexustools.genericui.ext.alien.res.R.style.bootstrap

        val BOOTSTRAP_RESOURCE_ID: ResourceID
            get() = BOOTSTRAP_STYLE_SHEET_ID
    }
}
