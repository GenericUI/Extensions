package com.nexustools.genericui.ext.remote

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.form.CheckBox
import com.nexustools.genericui.component.form.TextField
import com.nexustools.genericui.component.dialog.FileBrowserCallback
import com.nexustools.genericui.component.dialog.FileBrowserRequest
import com.nexustools.genericui.component.dialog.FileTypeFilter
import com.nexustools.genericui.component.dialog.SelectedFile
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.fragment.helper.FragmentHostFragment
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.navigation.Navbar
import com.nexustools.genericui.component.shell.Menu
import com.nexustools.genericui.component.shell.MenuBar
import com.nexustools.genericui.component.shell.MenuItem
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.window.TitleBarControlsPlacement
import com.nexustools.genericui.exception.SystemTrayUnsupportedException
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.ext.remote.client.RemoteConnectFragment
import com.nexustools.genericui.ext.remote.client.RemoteFragment
import com.nexustools.genericui.ext.remote.protocol.RemoteCapabilitiesMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteFrameAccumulator
import com.nexustools.genericui.ext.remote.protocol.RemoteFrameCodec
import com.nexustools.genericui.ext.remote.protocol.RemoteHelloMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteMessageCodec
import com.nexustools.genericui.ext.remote.protocol.RemoteStylePayload
import com.nexustools.genericui.ext.remote.protocol.RemoteTransportKind
import com.nexustools.genericui.ext.remote.protocol.RemoteUpdateStyleMessage
import com.nexustools.genericui.ext.remote.server.RemoteUiServer
import com.nexustools.genericui.ext.remote.spi.RemoteClientCapabilitiesSnapshot
import com.nexustools.genericui.ext.remote.transport.RemoteConnectConfig
import com.nexustools.genericui.ext.remote.transport.RemoteServerConfig
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.permission.PermissionId
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.window.TitleBar
import com.nexustools.genericui.window.TitleCapabilities
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val remoteProtocolAndUiSuite: JestSuiteNode = jestSuite("RemoteProtocolAndUiTest") {

    it("encodes and decodes binary frames across chunked TCP-style reads", timeoutMs = 10000L) {
        val macCaps = RemoteClientCapabilitiesSnapshot(
            backendTarget = BackendTarget.MacOS,
            viewportWidth = 1440,
            viewportHeight = 900,
            displayDensityScale = 2.0f,
            supportsSystemMenuBar = true,
            supportsMultipleWindows = true,
            titleCapabilities = TitleCapabilities(
                isSupported = true,
                isEmulated = false,
                supportsCustomTitleBar = true,
                supportsCustomComponents = true,
                supportsLeadingComponents = true,
                supportsCenterComponents = true,
                supportsTrailingComponents = true,
                supportsEmbeddedMenuBar = false,
                supportsNavbarMenuBar = false,
                supportsWindowIcon = false,
                supportsWindowTitle = true,
                supportsMinimizeButton = true,
                supportsMaximizeButton = true,
                supportsCloseButton = true,
                supportsCollapseToggle = true,
                supportsControlsPlacement = false,
                supportsCustomHeight = true,
                supportsSystemAeroOrBackdrop = true,
                isToolWindowTitleBar = false,
                isTitleBarRequired = false,
                titleBarRendersAsNavbar = false,
                menuBarRendersAsNavbar = false,
                menuBarMergesIntoTitleNavbar = false,
                defaultControlsPlacement = TitleBarControlsPlacement.LEADING,
                prefersTranslucentCustomTitleBarBackdrop = true,
                usesNativeClientTitleBarControls = true
            ),
            supportedExtensions = setOf("canvas2d", "svg", "media")
        )

        val msg1 = RemoteHelloMessage(sessionToken = "tok-123", clientName = "macOS Desktop")
        val msg2 = RemoteCapabilitiesMessage(macCaps)
        val msg3 = RemoteUpdateStyleMessage(
            componentId = "cmp_9",
            customClasses = "card shadow",
            visible = true,
            enabled = true,
            stylePayload = RemoteStylePayload(
                widthPx = 320f,
                heightPx = 180f,
                gapPx = 12f,
                backgroundColorArgb = 0xFF1E293B.toInt(),
                textColorArgb = 0xFFF8FAFC.toInt()
            )
        )

        val stream = RemoteFrameCodec.encodeLengthPrefixed(RemoteMessageCodec.encodeToFrame(msg1, 1L)) +
            RemoteFrameCodec.encodeLengthPrefixed(RemoteMessageCodec.encodeToFrame(msg2, 2L)) +
            RemoteFrameCodec.encodeLengthPrefixed(RemoteMessageCodec.encodeToFrame(msg3, 3L))

        val acc = RemoteFrameAccumulator()
        val decoded = mutableListOf<Any>()
        var offset = 0
        while (offset < stream.size) {
            val end = (offset + 7).coerceAtMost(stream.size)
            for (frame in acc.feed(stream.copyOfRange(offset, end))) {
                decoded.add(RemoteMessageCodec.decodeFromFrame(frame))
            }
            offset = end
        }

        expect(decoded.size).toBe(3)
        val dHello = decoded[0] as RemoteHelloMessage
        val dCaps = decoded[1] as RemoteCapabilitiesMessage
        val dStyle = decoded[2] as RemoteUpdateStyleMessage

        expect(dHello.sessionToken).toBe("tok-123")
        expect(dCaps.snapshot.backendTarget).toBe(BackendTarget.MacOS)
        expect(dCaps.snapshot.supportsSystemMenuBar).toBe(true)
        expect(dCaps.snapshot.titleCapabilities.defaultControlsPlacement).toBe(TitleBarControlsPlacement.LEADING)
        expect(dCaps.snapshot.titleCapabilities.usesNativeClientTitleBarControls).toBe(true)
        expect(dCaps.snapshot.titleCapabilities.prefersTranslucentCustomTitleBarBackdrop).toBe(true)
        expect(dCaps.snapshot.supportedExtensions.contains("canvas2d")).toBe(true)
        expect(dStyle.customClasses).toBe("card shadow")
        expect(dStyle.stylePayload?.widthPx).toBe(320f)
        expect(dStyle.stylePayload?.backgroundColorArgb).toBe(0xFF1E293B.toInt())
    }

    it("negotiates macOS TitleCapabilities and hands off main window chrome via RemoteConnectFragment -> FragmentHostFragment -> RemoteFragment", timeoutMs = 10000L) {
        val prevFactory = GenericUI.activeFactory
        val macCaps = RemoteClientCapabilitiesSnapshot(
            backendTarget = BackendTarget.MacOS,
            viewportWidth = 1280,
            viewportHeight = 800,
            supportsSystemMenuBar = true,
            titleCapabilities = TitleCapabilities(
                isSupported = true,
                supportsCustomTitleBar = true,
                supportsCustomComponents = true,
                supportsLeadingComponents = true,
                supportsCenterComponents = true,
                supportsTrailingComponents = true,
                supportsEmbeddedMenuBar = false,
                defaultControlsPlacement = TitleBarControlsPlacement.LEADING,
                usesNativeClientTitleBarControls = true
            )
        )
        val clientFactory = RemoteTestRecordingFactory(macCaps)
        GenericUI.initialize(clientFactory)

        var recordedServerCaps: TitleCapabilities? = null
        var serverActionClicks = 0
        var serverTypedText = ""
        var serverCheckedState = false
        lateinit var serverCounterLabel: Text

        val server = RemoteUiServer(
            config = RemoteServerConfig(
                transport = RemoteTransportKind.IN_MEMORY,
                inMemoryEndpointName = "ui-handoff-ep",
                serverName = "MacStudio Server"
            )
        ) { session ->
            recordedServerCaps = session.clientCapabilities.titleCapabilities
            object : Fragment() {
                init {
                    pageTitle = "Remote Mac Studio"
                    val tb = TitleBar(showWindowTitle = true).apply {
                        addLeading(Button("Server TB Action").apply {
                            setOnClick { serverActionClicks++ }
                        })
                        addCenter(Text("Center Status"))
                    }
                    setTitleBar(tb)

                    val mb = MenuBar().apply {
                        addMenu(Menu("File").apply {
                            addItem(MenuItem("New Document") { serverActionClicks++ })
                        })
                    }
                    setMenuBar(mb)
                    setNavBar(Navbar(brandTitle = "RemoteNav"))

                    serverCounterLabel = Text("clicks=0")
                    val field = TextField(value = "", placeholder = "Type here").apply {
                        onValueChanged = { next ->
                            serverTypedText = next
                            serverCounterLabel.text = "typed=$next"
                        }
                    }
                    val toggle = CheckBox("Enable Pro Mode").apply {
                        onCheckedChanged = { checked -> serverCheckedState = checked }
                    }
                    val btn = Button("Trigger Remote Action").apply {
                        setOnClick {
                            serverActionClicks++
                            serverCounterLabel.text = "clicks=$serverActionClicks"
                        }
                    }
                    addChild(VStack().apply {
                        addChild(serverCounterLabel)
                        addChild(field)
                        addChild(toggle)
                        addChild(btn)
                    })
                }
            }
        }.start()

        val clientWindow = Window("Host Lobby", Size(1280, 800))
        val hostFragment = FragmentHostFragment()
        val connectFragment = RemoteConnectFragment(
            initialConfig = RemoteConnectConfig(
                transport = RemoteTransportKind.IN_MEMORY,
                inMemoryEndpointName = "ui-handoff-ep"
            )
        )
        hostFragment.setRootFragment(connectFragment)
        clientWindow.setFragment(hostFragment)
        clientWindow.show(clientFactory)

        try {
            val client = connectFragment.connectAndPush(connectFragment.buildConnectConfig())

            expect(recordedServerCaps?.defaultControlsPlacement).toBe(TitleBarControlsPlacement.LEADING)
            expect(recordedServerCaps?.usesNativeClientTitleBarControls).toBe(true)

            val activeFrag = hostFragment.currentFragment
            expect(activeFrag is RemoteFragment).toBe(true)
            val remoteFrag = activeFrag as RemoteFragment
            expect(remoteFrag.remoteClient === client).toBe(true)

            val recordedWin = clientFactory.lastCreatedWindow!!
            expect(recordedWin.recordedTitle).toBe("Remote Mac Studio")
            expect(recordedWin.recordedTitleBar != null).toBe(true)
            expect(recordedWin.recordedTitleBar?.controlsPlacement).toBe(TitleBarControlsPlacement.LEADING)
            expect(recordedWin.recordedTitleBar?.leadingComponents?.size).toBe(1)
            expect(recordedWin.recordedTitleBar?.centerComponents?.size).toBe(1)
            expect(recordedWin.recordedMenuBar != null).toBe(true)
            expect(recordedWin.recordedNavBar != null).toBe(true)

            // Click button on client -> triggers server action -> updates client label
            val clientButton = client.snapshotComponents().values
                .filterIsInstance<Button>()
                .first { it.text == "Trigger Remote Action" }
            clientButton.onClick?.invoke()
            expect(serverActionClicks).toBe(1)

            val clientLabel = client.snapshotComponents().values
                .filterIsInstance<Text>()
                .first { it.text.startsWith("clicks=") }
            expect(clientLabel.text).toBe("clicks=1")

            // Type text on client -> updates server TextField listener -> updates client label
            val clientField = client.snapshotComponents().values.filterIsInstance<TextField>().first()
            clientField.onValueChanged?.invoke("hello-remote")
            expect(serverTypedText).toBe("hello-remote")
            expect(clientLabel.text).toBe("typed=hello-remote")

            // Toggle checkbox on client -> updates server checkbox listener
            val clientCheck = client.snapshotComponents().values.filterIsInstance<CheckBox>().first()
            clientCheck.onCheckedChanged?.invoke(true)
            expect(serverCheckedState).toBe(true)

            // Pop back to ConnectFragment -> releases main window chrome cleanly while preserving forward entry
            hostFragment.popBackStack()
            expect(recordedWin.recordedTitleBar == null).toBe(true)
            expect(recordedWin.recordedMenuBar == null).toBe(true)
            expect(recordedWin.recordedNavBar == null).toBe(true)

            // Replace/destroy active stack -> calls RemoteFragment.onDestroy() and closes client session
            hostFragment.replaceFragment(
                RemoteConnectFragment(
                    initialConfig = RemoteConnectConfig(
                        transport = RemoteTransportKind.IN_MEMORY,
                        inMemoryEndpointName = "ui-handoff-ep"
                    )
                )
            )
            expect(client.isConnected).toBe(false)
        } finally {
            clientWindow.close()
            server.close()
            if (prevFactory != null) {
                GenericUI.initialize(prevFactory)
            }
        }
    }

    it("negotiates mobile/curses navbar chrome merger capability flags accurately") {
        val prevFactory = GenericUI.activeFactory
        val androidCaps = RemoteClientCapabilitiesSnapshot(
            backendTarget = BackendTarget.Android,
            viewportWidth = 412,
            viewportHeight = 915,
            supportsSystemMenuBar = false,
            titleCapabilities = TitleCapabilities(
                isSupported = true,
                titleBarRendersAsNavbar = true,
                menuBarRendersAsNavbar = true,
                menuBarMergesIntoTitleNavbar = true,
                defaultControlsPlacement = TitleBarControlsPlacement.PLATFORM_DEFAULT
            )
        )
        val clientFactory = RemoteTestRecordingFactory(androidCaps)
        GenericUI.initialize(clientFactory)

        var seenCapsOnServer: TitleCapabilities? = null
        val server = RemoteUiServer(
            config = RemoteServerConfig(
                transport = RemoteTransportKind.IN_MEMORY,
                inMemoryEndpointName = "android-navbar-ep"
            )
        ) { session ->
            seenCapsOnServer = session.clientCapabilities.titleCapabilities
            object : Fragment() {
                init {
                    pageTitle = "Mobile Remote"
                    setTitleBar(TitleBar(embedMenuBar = true))
                    setMenuBar(MenuBar().apply { addMenu(Menu("Settings")) })
                    addChild(Text("Mobile Body"))
                }
            }
        }.start()

        val clientWin = Window("Mobile Host", Size(412, 915))
        val host = FragmentHostFragment()
        clientWin.setFragment(host)
        clientWin.show(clientFactory)
        try {
            val frag = RemoteFragment()
            host.setRootFragment(frag)
            val client = com.nexustools.genericui.ext.remote.client.RemoteUiClient(
                RemoteConnectConfig(
                    transport = RemoteTransportKind.IN_MEMORY,
                    inMemoryEndpointName = "android-navbar-ep"
                ),
                androidCaps
            ).connect()
            frag.attachClient(client)

            expect(seenCapsOnServer?.titleBarRendersAsNavbar).toBe(true)
            expect(seenCapsOnServer?.menuBarRendersAsNavbar).toBe(true)
            expect(seenCapsOnServer?.menuBarMergesIntoTitleNavbar).toBe(true)
            expect(clientFactory.lastCreatedWindow?.recordedMenuBar != null).toBe(true)
            expect(clientFactory.lastCreatedWindow?.recordedTitleBar?.embedMenuBar).toBe(true)
        } finally {
            clientWin.close()
            server.close()
            if (prevFactory != null) {
                GenericUI.initialize(prevFactory)
            }
        }
    }

    it("fails honestly with UnsupportedBackendCapabilityException for un-relayed remote OS services", timeoutMs = 10000L) {
        val factory = RemoteTestRecordingFactory(RemoteClientCapabilitiesSnapshot(backendTarget = BackendTarget.Windows))
        expect(factory.supportsSystemTray).toBe(false)
        expect(factory.supportsSystemApplicationMenu).toBe(false)
        expect(factory.supportsScreenWakeLock).toBe(false)
        expect(factory.supportsClipboardService).toBe(false)
        expect(factory.isSplashScreenSupported).toBe(false)
        expect(factory.supportsDirectorySelection).toBe(false)
        expect(factory.supportsDirectFileSystemAccess).toBe(false)

        fun expectUnsupported(block: () -> Unit): UnsupportedBackendCapabilityException {
            var caught: UnsupportedBackendCapabilityException? = null
            try {
                block()
            } catch (e: UnsupportedBackendCapabilityException) {
                caught = e
            }
            expect(caught).toBeNotNull()
            return caught!!
        }

        val dialogs = factory.createStandardDialogs()
        expectUnsupported { dialogs.showAlert(null, "t", "m") {} }
        expectUnsupported { dialogs.showConfirm(null, "t", "m") {} }
        expectUnsupported { dialogs.showPrompt(null, "t", "m") {} }
        expectUnsupported { dialogs.showChoice(null, "t", "m", listOf("a")) {} }
        expectUnsupported { dialogs.showColorChooser(null, "t", RgbaColor.WHITE) {} }

        val fb = factory.createFileBrowserDialog()
        expectUnsupported {
            fb.showFileBrowser(
                null,
                FileBrowserRequest(),
                object : FileBrowserCallback {
                    override fun onFilesSelected(files: List<SelectedFile>, selectedFilter: FileTypeFilter?) {}
                    override fun onCancelled() {}
                }
            )
        }

        val perms = factory.createPermissionManager()
        expectUnsupported { perms.checkPermission(PermissionId("camera")) }
        expectUnsupported { perms.requestPermission(PermissionId("camera")) {} }

        val net = factory.createNetworkMonitor()
        expectUnsupported { net.isOnline() }
        expectUnsupported { net.setOnConnectivityChanged {} }

        val tray = factory.createSystemTray()
        expect(tray.isSupported).toBe(false)
        val trayEx = expectUnsupported { tray.setIcon("icon.png") }
        expect(trayEx is SystemTrayUnsupportedException).toBe(true)
    }
}
