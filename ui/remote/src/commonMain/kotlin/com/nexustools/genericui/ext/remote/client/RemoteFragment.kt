package com.nexustools.genericui.ext.remote.client

import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.fragment.FragmentBundle
import com.nexustools.genericui.component.navigation.BottomNavigationBar
import com.nexustools.genericui.component.navigation.Navbar
import com.nexustools.genericui.component.shell.MenuBar
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.enums.window.DisplayCutoutMode
import com.nexustools.genericui.ext.remote.spi.RemoteClientCapabilitiesSnapshot
import com.nexustools.genericui.ext.remote.transport.RemoteConnectConfig
import com.nexustools.genericui.enums.bootstrap.SpacingScale
import com.nexustools.genericui.enums.css.CssUnit
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.genericui.window.TitleBar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * [Fragment] hosting a live remote GenericUI session ([RemoteUiClient]).
 *
 * Designed to sit cleanly inside a parent [com.nexustools.genericui.component.fragment.helper.FragmentHostFragment]:
 * uses standard [Fragment] lifecycle ([hostingWindow], [attachedWindow], [setTitleBar],
 * [setMenuBar], [setNavBar], [setBottomNavigationBar], [setFullscreen]) so the remote server's
 * chrome renders natively on the host platform and releases cleanly in [onDestroy].
 */
open class RemoteFragment(
    client: RemoteUiClient? = null,
    private val connectConfig: RemoteConnectConfig? = null,
    private val disconnectOnDestroy: Boolean = true
) : Fragment() {

    private var activeClient: RemoteUiClient? = client
    private var mountedRemoteRoot: AbstractComponent? = null
    private var appliedChromeActive: Boolean = false
    private var appliedFullscreen: Boolean = false

    init {
        style.width = CssLength(100f, CssUnit.PERCENT)
        style.height = CssLength(100f, CssUnit.PERCENT)
        style.flexGrow = 1f
        bootstrap.setPadding(SpacingScale.S0)
    }

    val remoteClient: RemoteUiClient?
        get() = activeClient

    fun attachClient(client: RemoteUiClient) {
        if (activeClient === client) {
            client.attachToFragment(this)
            return
        }
        activeClient?.detachFragment(this)
        activeClient = client
        client.attachToFragment(this)
    }

    override fun onCreate(savedState: FragmentBundle?) {
        super.onCreate(savedState)
        val existing = activeClient
        if (existing != null) {
            existing.attachToFragment(this)
            return
        }
        val cfg = connectConfig
        if (cfg != null) {
            val caps = RemoteClientCapabilitiesSnapshot.capture(window = hostingWindow)
            val created = RemoteUiClient(cfg, caps)
            activeClient = created
            GenericUiThreading.logicScope.launch {
                try {
                    created.connect()
                    created.attachToFragment(this@RemoteFragment)
                } catch (err: Throwable) {
                    if (err is CancellationException || err is Error) throw err
                    created.onError?.invoke(err)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val client = activeClient ?: return
        client.attachToFragment(this)
        if (pageTitle.isNotBlank()) {
            hostingWindow?.setTitle(pageTitle)
        }
    }

    internal fun mountRemoteRoot(root: AbstractComponent) {
        if (mountedRemoteRoot === root && root.parent === this) return
        mountedRemoteRoot?.let { previous ->
            if (previous.parent === this) {
                removeChild(previous)
            }
        }
        mountedRemoteRoot = root
        root.style.width = CssLength(100f, CssUnit.PERCENT)
        root.style.flexGrow = 1f
        addChild(root)
    }

    internal fun applyRemoteChrome(
        title: String,
        windowIcon: String?,
        fullscreen: Boolean,
        cutoutMode: DisplayCutoutMode,
        titleBar: TitleBar?,
        menuBar: MenuBar?,
        navBar: Navbar?,
        bottomNavigationBar: BottomNavigationBar?
    ) {
        appliedChromeActive = true
        pageTitle = title
        val win = attachedWindow
        val iWin = hostingWindow

        if (title.isNotBlank()) {
            iWin?.setTitle(title)
            win?.setTitle(title)
        }
        if (windowIcon != null) {
            win?.setWindowIcon(windowIcon)
        }

        setNavBar(navBar)
        setBottomNavigationBar(bottomNavigationBar)

        setTitleBar(titleBar)
        if (titleBar == null) {
            iWin?.setTitleBar(null)
        }

        setMenuBar(menuBar)
        if (menuBar == null) {
            win?.setMenuBar(null)
        }

        if (fullscreen || appliedFullscreen) {
            appliedFullscreen = fullscreen
            setFullscreen(fullscreen, cutoutMode)
        }
    }

    private fun releaseRemoteChrome() {
        if (!appliedChromeActive) return
        val win = attachedWindow
        val iWin = hostingWindow
        setNavBar(null)
        setBottomNavigationBar(null)
        setMenuBar(null)
        setTitleBar(null)
        win?.setMenuBar(null)
        win?.setNavBar(null)
        win?.setBottomNavigationBar(null)
        iWin?.setTitleBar(null)
        if (appliedFullscreen) {
            setFullscreen(false)
            appliedFullscreen = false
        }
        appliedChromeActive = false
    }

    override fun onStop() {
        releaseRemoteChrome()
        activeClient?.detachFragment(this)
        super.onStop()
    }

    override fun onDestroy() {
        releaseRemoteChrome()
        mountedRemoteRoot?.let { root ->
            if (root.parent === this) {
                removeChild(root)
            }
        }
        mountedRemoteRoot = null
        val client = activeClient
        client?.detachFragment(this)
        if (disconnectOnDestroy) {
            client?.close()
        }
        super.onDestroy()
    }
}
