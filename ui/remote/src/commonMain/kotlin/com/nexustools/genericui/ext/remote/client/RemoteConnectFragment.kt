package com.nexustools.genericui.ext.remote.client

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.form.Select
import com.nexustools.genericui.component.form.SelectOption
import com.nexustools.genericui.component.form.TextField
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.fragment.FragmentBundle
import com.nexustools.genericui.component.fragment.helper.FragmentHostFragment
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.SpacingScale
import com.nexustools.genericui.ext.remote.protocol.RemoteTransportKind
import com.nexustools.genericui.ext.remote.spi.RemoteClientCapabilitiesSnapshot
import com.nexustools.genericui.ext.remote.transport.RemoteConnectConfig
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.enums.css.CssUnit
import com.nexustools.genericui.threading.GenericUiThreading
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Ready-to-use GenericUI connection [Fragment] allowing the user to pick transport (`IN_MEMORY`,
 * `TCP`, `TLS`, `IPC`, `WEBSOCKET`), configure endpoint/token, and connect — pushing a
 * [RemoteFragment] onto the enclosing [FragmentHostFragment] or invoking [onConnected].
 */
open class RemoteConnectFragment(
    private val initialConfig: RemoteConnectConfig = RemoteConnectConfig(),
    private val titleText: String = "Connect to Remote GenericUI Session",
    private val onQuickLoopbackRequested: (() -> RemoteConnectConfig)? = null,
    private val onConnected: ((RemoteUiClient, RemoteConnectConfig) -> Unit)? = null
) : Fragment() {

    private val transportSelect = Select(
        options = RemoteTransportKind.entries.map { SelectOption(it.name, it.name) },
        selectedValue = initialConfig.transport.name
    )
    private val hostInput = TextField(value = initialConfig.host, placeholder = "127.0.0.1", label = "Host")
    private val portInput = TextField(value = initialConfig.port.toString(), placeholder = "9440", label = "Port")
    private val endpointInput = TextField(
        value = when (initialConfig.transport) {
            RemoteTransportKind.WEBSOCKET -> initialConfig.wsUrl
            RemoteTransportKind.IPC -> initialConfig.ipcChannelName
            RemoteTransportKind.IN_MEMORY -> initialConfig.inMemoryEndpointName
            else -> ""
        },
        placeholder = "Channel / URL / Endpoint",
        label = "Endpoint / Channel / WS URL"
    )
    private val tokenInput = TextField(
        value = initialConfig.sessionToken,
        placeholder = "Optional token",
        passwordMode = true,
        label = "Session Token"
    )
    private val statusLabel = Text("Ready to connect.", paragraph = true)
    private val connectButton = Button("Connect", type = BootstrapType.PRIMARY)
    private val loopbackButton = Button("Quick Local Loopback", type = BootstrapType.SECONDARY, outline = true)

    private var selectedTransport: RemoteTransportKind = initialConfig.transport

    init {
        pageTitle = "Remote UI Connect"
    }

    override fun onCreate(savedState: FragmentBundle?) {
        super.onCreate(savedState)

        val root = VStack(gap = SpacingScale.S3).apply {
            style.width = CssLength(100f, CssUnit.PERCENT)
            style.maxWidth = CssLength(520f, CssUnit.PX)
            bootstrap.setPadding(SpacingScale.S4)
        }

        val heading = Text(titleText, paragraph = true).apply {
            style.fontSize = CssLength(20f, CssUnit.PX)
            style.fontWeightNumeric = 700
        }

        transportSelect.onSelectionChanged = { chosen ->
            selectedTransport = RemoteTransportKind.entries.firstOrNull { it.name == chosen }
                ?: RemoteTransportKind.TCP
        }

        connectButton.setOnClick {
            connectWithConfig(buildConnectConfig())
        }

        val quickLoopback = onQuickLoopbackRequested
        if (quickLoopback != null) {
            loopbackButton.setOnClick {
                val cfg = quickLoopback()
                connectWithConfig(cfg)
            }
        } else {
            loopbackButton.isVisible = false
        }

        val actionRow = HStack(gap = SpacingScale.S2).apply {
            addChild(connectButton)
            if (quickLoopback != null) {
                addChild(loopbackButton)
            }
        }

        root.addChild(heading)
        root.addChild(Text("Transport Protocol"))
        root.addChild(transportSelect)
        root.addChild(hostInput)
        root.addChild(portInput)
        root.addChild(endpointInput)
        root.addChild(tokenInput)
        root.addChild(actionRow)
        root.addChild(statusLabel)

        addChild(root)
    }

    fun buildConnectConfig(): RemoteConnectConfig {
        val parsedPort = portInput.value.trim().toIntOrNull() ?: initialConfig.port
        val ep = endpointInput.value.trim()
        return initialConfig.copy(
            transport = selectedTransport,
            host = hostInput.value.trim().ifEmpty { "127.0.0.1" },
            port = parsedPort,
            ipcChannelName = if (selectedTransport == RemoteTransportKind.IPC && ep.isNotEmpty()) ep else initialConfig.ipcChannelName,
            wsUrl = if (selectedTransport == RemoteTransportKind.WEBSOCKET && ep.isNotEmpty()) ep else initialConfig.wsUrl,
            inMemoryEndpointName = if (selectedTransport == RemoteTransportKind.IN_MEMORY && ep.isNotEmpty()) ep else initialConfig.inMemoryEndpointName,
            sessionToken = tokenInput.value
        )
    }

    fun connectWithConfig(config: RemoteConnectConfig) {
        statusLabel.text = "Connecting via ${config.transport.name}..."
        connectButton.isEnabled = false
        GenericUiThreading.logicScope.launch {
            val caps = RemoteClientCapabilitiesSnapshot.capture(window = hostingWindow)
            val client = RemoteUiClient(config, caps)
            try {
                val connected = client.connect()
                GenericUiThreading.runOnUi {
                    connectButton.isEnabled = true
                    statusLabel.text = "Connected to ${connected.serverName}."
                    val customCallback = onConnected
                    if (customCallback != null) {
                        customCallback(connected, config)
                    } else {
                        val host = fragmentHost as? FragmentHostFragment
                        if (host != null) {
                            host.pushFragment(RemoteFragment(client = connected))
                        } else {
                            fragmentHost?.pushFragment(RemoteFragment(client = connected))
                        }
                    }
                }
            } catch (err: Throwable) {
                if (err is CancellationException || err is Error) throw err
                GenericUiThreading.runOnUi {
                    connectButton.isEnabled = true
                    statusLabel.text = "Connection failed: ${err.message ?: err::class.simpleName}"
                }
            }
        }
    }

    suspend fun connectAndPush(config: RemoteConnectConfig): RemoteUiClient {
        val caps = RemoteClientCapabilitiesSnapshot.capture(window = hostingWindow)
        val client = RemoteUiClient(config, caps).connect()
        client.flushPendingUiUpdates()
        statusLabel.text = "Connected to ${client.serverName}."
        val customCallback = onConnected
        if (customCallback != null) {
            customCallback(client, config)
        } else {
            fragmentHost?.pushFragment(RemoteFragment(client = client))
        }
        client.flushPendingUiUpdates()
        return client
    }
}
