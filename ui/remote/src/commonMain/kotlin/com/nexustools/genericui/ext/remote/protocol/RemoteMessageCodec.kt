package com.nexustools.genericui.ext.remote.protocol

import com.nexustools.genericui.enums.window.DisplayCutoutMode
import com.nexustools.genericui.enums.window.TitleBarControlsPlacement
import com.nexustools.genericui.ext.remote.spi.RemoteClientCapabilitiesSnapshot
import com.nexustools.knode.codecs.ByteOrder
import com.nexustools.knode.codecs.ReadableByteBuffer
import com.nexustools.knode.codecs.WritableByteBuffer

/**
 * Encodes and decodes all [RemoteMessage] instances to/from [RemoteProtocolFrame] payloads
 * using `knode:extensions:binarycodecs`.
 */
object RemoteMessageCodec {

    fun encodeToFrame(message: RemoteMessage, sequence: Long): RemoteProtocolFrame {
        val writer = WritableByteBuffer(initialCapacity = 256, byteOrder = ByteOrder.BIG_ENDIAN)
        when (message) {
            is RemoteHelloMessage -> {
                writer.writeInt(message.protocolVersion)
                RemoteBinaryCodecHelpers.writeUtf8(writer, message.sessionToken)
                RemoteBinaryCodecHelpers.writeUtf8(writer, message.clientName)
                RemoteBinaryCodecHelpers.writeStringMap(writer, message.metadata)
            }
            is RemoteHelloAckMessage -> {
                writer.writeBoolean(message.accepted)
                writer.writeInt(message.protocolVersion)
                RemoteBinaryCodecHelpers.writeUtf8(writer, message.serverName)
                RemoteBinaryCodecHelpers.writeUtf8(writer, message.sessionId)
                RemoteBinaryCodecHelpers.writeNullableUtf8(writer, message.rejectionReason)
            }
            is RemoteCapabilitiesMessage -> {
                message.snapshot.writeTo(writer)
            }
            is RemoteCreateComponentMessage -> {
                RemoteBinaryCodecHelpers.writeUtf8(writer, message.componentId)
                writer.writeInt(message.kind.code)
                RemoteBinaryCodecHelpers.writeUtf8(writer, message.classPrefix)
                RemoteBinaryCodecHelpers.writeUtf8(writer, message.htmlTag)
                RemoteBinaryCodecHelpers.writeNullableUtf8(writer, message.extensionKey)
                writeProps(writer, message.initProps)
            }
            is RemoteTreeMutationMessage -> {
                writer.writeByte(message.mutationKind.code)
                RemoteBinaryCodecHelpers.writeUtf8(writer, message.parentId)
                RemoteBinaryCodecHelpers.writeNullableUtf8(writer, message.childId)
                writer.writeInt(message.index)
                RemoteBinaryCodecHelpers.writeNullableUtf8(writer, message.extraId)
            }
            is RemoteUpdatePropsMessage -> {
                RemoteBinaryCodecHelpers.writeUtf8(writer, message.componentId)
                writeProps(writer, message.props)
            }
            is RemoteUpdateStyleMessage -> {
                RemoteBinaryCodecHelpers.writeUtf8(writer, message.componentId)
                RemoteBinaryCodecHelpers.writeUtf8(writer, message.customClasses)
                writer.writeBoolean(message.visible)
                writer.writeBoolean(message.enabled)
                writer.writeBoolean(message.focusable)
                RemoteBinaryCodecHelpers.writeNullableUtf8(writer, message.tooltipText)
                RemoteBinaryCodecHelpers.writeStringMap(writer, message.attributes)
                writer.writeBoolean(message.stylePayload != null)
                message.stylePayload?.writeTo(writer)
            }
            is RemoteEventMessage -> {
                RemoteBinaryCodecHelpers.writeUtf8(writer, message.componentId)
                writer.writeByte(message.eventKind.code)
                RemoteBinaryCodecHelpers.writeNullableUtf8(writer, message.stringValue)
                writer.writeBoolean(message.boolValue)
                writer.writeInt(message.intValue)
                writer.writeDouble(message.doubleValue)
                writer.writeFloat(message.x)
                writer.writeFloat(message.y)
                writer.writeFloat(message.deltaX)
                writer.writeFloat(message.deltaY)
                writer.writeInt(message.button)
                RemoteBinaryCodecHelpers.writeUtf8(writer, message.key)
                writer.writeInt(message.keyCode)
                writer.writeBoolean(message.shiftKey)
                writer.writeBoolean(message.ctrlKey)
                writer.writeBoolean(message.altKey)
                writer.writeBoolean(message.metaKey)
                writer.writeInt(message.width)
                writer.writeInt(message.height)
            }
            is RemoteWindowChromeMessage -> {
                RemoteBinaryCodecHelpers.writeUtf8(writer, message.windowId)
                RemoteBinaryCodecHelpers.writeUtf8(writer, message.title)
                RemoteBinaryCodecHelpers.writeNullableUtf8(writer, message.windowIcon)
                writer.writeBoolean(message.fullscreen)
                RemoteBinaryCodecHelpers.writeUtf8(writer, message.cutoutMode.name)
                writer.writeBoolean(message.undecorated)
                writer.writeBoolean(message.alwaysOnTop)
                val tb = message.titleBar
                writer.writeBoolean(tb != null)
                if (tb != null) {
                    writer.writeBoolean(tb.embedMenuBar)
                    writer.writeBoolean(tb.showWindowTitle)
                    writer.writeBoolean(tb.showWindowIcon)
                    RemoteBinaryCodecHelpers.writeNullableInt(writer, tb.heightPx)
                    RemoteBinaryCodecHelpers.writeUtf8(writer, tb.controlsPlacement.name)
                    writer.writeBoolean(tb.customTitleBar)
                    writer.writeBoolean(tb.showMinimizeButton)
                    writer.writeBoolean(tb.showMaximizeButton)
                    writer.writeBoolean(tb.showCloseButton)
                    RemoteBinaryCodecHelpers.writeNullableUtf8(writer, tb.iconPath)
                    RemoteBinaryCodecHelpers.writeStringList(writer, tb.leadingComponentIds)
                    RemoteBinaryCodecHelpers.writeStringList(writer, tb.centerComponentIds)
                    RemoteBinaryCodecHelpers.writeStringList(writer, tb.trailingComponentIds)
                }
                RemoteBinaryCodecHelpers.writeNullableUtf8(writer, message.menuBarComponentId)
                RemoteBinaryCodecHelpers.writeNullableUtf8(writer, message.navBarComponentId)
                RemoteBinaryCodecHelpers.writeNullableUtf8(writer, message.bottomNavigationBarComponentId)
            }
            is RemoteExtensionCommandMessage -> {
                RemoteBinaryCodecHelpers.writeUtf8(writer, message.extensionKey)
                RemoteBinaryCodecHelpers.writeUtf8(writer, message.componentId)
                RemoteBinaryCodecHelpers.writeByteArray(writer, message.commandPayload)
            }
            is RemoteGoodbyeMessage -> {
                RemoteBinaryCodecHelpers.writeUtf8(writer, message.reason)
                writer.writeBoolean(message.clean)
            }
        }
        return RemoteProtocolFrame(
            messageType = message.messageType,
            sequence = sequence,
            payload = writer.toByteArray()
        )
    }

    fun decodeFromFrame(frame: RemoteProtocolFrame): RemoteMessage {
        val reader = ReadableByteBuffer(frame.payload, byteOrder = ByteOrder.BIG_ENDIAN)
        return when (frame.messageType) {
            RemoteMessageType.HELLO -> RemoteHelloMessage(
                protocolVersion = reader.nextInt(),
                sessionToken = RemoteBinaryCodecHelpers.readUtf8(reader),
                clientName = RemoteBinaryCodecHelpers.readUtf8(reader),
                metadata = RemoteBinaryCodecHelpers.readStringMap(reader)
            )
            RemoteMessageType.HELLO_ACK -> RemoteHelloAckMessage(
                accepted = reader.nextBoolean(),
                protocolVersion = reader.nextInt(),
                serverName = RemoteBinaryCodecHelpers.readUtf8(reader),
                sessionId = RemoteBinaryCodecHelpers.readUtf8(reader),
                rejectionReason = RemoteBinaryCodecHelpers.readNullableUtf8(reader)
            )
            RemoteMessageType.CAPABILITIES -> RemoteCapabilitiesMessage(
                snapshot = RemoteClientCapabilitiesSnapshot.readFrom(reader)
            )
            RemoteMessageType.CREATE_COMPONENT -> RemoteCreateComponentMessage(
                componentId = RemoteBinaryCodecHelpers.readUtf8(reader),
                kind = RemoteComponentKind.fromCode(reader.nextInt()),
                classPrefix = RemoteBinaryCodecHelpers.readUtf8(reader),
                htmlTag = RemoteBinaryCodecHelpers.readUtf8(reader),
                extensionKey = RemoteBinaryCodecHelpers.readNullableUtf8(reader),
                initProps = readProps(reader)
            )
            RemoteMessageType.TREE_MUTATION -> RemoteTreeMutationMessage(
                mutationKind = RemoteTreeMutationKind.fromCode(reader.nextByte()),
                parentId = RemoteBinaryCodecHelpers.readUtf8(reader),
                childId = RemoteBinaryCodecHelpers.readNullableUtf8(reader),
                index = reader.nextInt(),
                extraId = RemoteBinaryCodecHelpers.readNullableUtf8(reader)
            )
            RemoteMessageType.UPDATE_PROPS -> RemoteUpdatePropsMessage(
                componentId = RemoteBinaryCodecHelpers.readUtf8(reader),
                props = readProps(reader)
            )
            RemoteMessageType.UPDATE_STYLE -> RemoteUpdateStyleMessage(
                componentId = RemoteBinaryCodecHelpers.readUtf8(reader),
                customClasses = RemoteBinaryCodecHelpers.readUtf8(reader),
                visible = reader.nextBoolean(),
                enabled = reader.nextBoolean(),
                focusable = reader.nextBoolean(),
                tooltipText = RemoteBinaryCodecHelpers.readNullableUtf8(reader),
                attributes = RemoteBinaryCodecHelpers.readStringMap(reader),
                stylePayload = if (reader.nextBoolean()) RemoteStylePayload.readFrom(reader) else null
            )
            RemoteMessageType.EVENT -> RemoteEventMessage(
                componentId = RemoteBinaryCodecHelpers.readUtf8(reader),
                eventKind = RemoteEventKind.fromCode(reader.nextByte()),
                stringValue = RemoteBinaryCodecHelpers.readNullableUtf8(reader),
                boolValue = reader.nextBoolean(),
                intValue = reader.nextInt(),
                doubleValue = reader.nextDouble(),
                x = reader.nextFloat(),
                y = reader.nextFloat(),
                deltaX = reader.nextFloat(),
                deltaY = reader.nextFloat(),
                button = reader.nextInt(),
                key = RemoteBinaryCodecHelpers.readUtf8(reader),
                keyCode = reader.nextInt(),
                shiftKey = reader.nextBoolean(),
                ctrlKey = reader.nextBoolean(),
                altKey = reader.nextBoolean(),
                metaKey = reader.nextBoolean(),
                width = reader.nextInt(),
                height = reader.nextInt()
            )
            RemoteMessageType.WINDOW_CHROME -> {
                val windowId = RemoteBinaryCodecHelpers.readUtf8(reader)
                val title = RemoteBinaryCodecHelpers.readUtf8(reader)
                val windowIcon = RemoteBinaryCodecHelpers.readNullableUtf8(reader)
                val fullscreen = reader.nextBoolean()
                val cutoutName = RemoteBinaryCodecHelpers.readUtf8(reader)
                val cutoutMode = DisplayCutoutMode.entries.firstOrNull { it.name == cutoutName }
                    ?: DisplayCutoutMode.DEFAULT
                val undecorated = reader.nextBoolean()
                val alwaysOnTop = reader.nextBoolean()
                val hasTb = reader.nextBoolean()
                val tb = if (hasTb) {
                    val embedMenuBar = reader.nextBoolean()
                    val showWindowTitle = reader.nextBoolean()
                    val showWindowIcon = reader.nextBoolean()
                    val heightPx = RemoteBinaryCodecHelpers.readNullableInt(reader)
                    val placementName = RemoteBinaryCodecHelpers.readUtf8(reader)
                    val placement = TitleBarControlsPlacement.entries.firstOrNull { it.name == placementName }
                        ?: TitleBarControlsPlacement.PLATFORM_DEFAULT
                    val customTitleBar = reader.nextBoolean()
                    val showMinimize = reader.nextBoolean()
                    val showMaximize = reader.nextBoolean()
                    val showClose = reader.nextBoolean()
                    val iconPath = RemoteBinaryCodecHelpers.readNullableUtf8(reader)
                    val leadingIds = RemoteBinaryCodecHelpers.readStringList(reader)
                    val centerIds = RemoteBinaryCodecHelpers.readStringList(reader)
                    val trailingIds = RemoteBinaryCodecHelpers.readStringList(reader)
                    RemoteTitleBarSnapshot(
                        embedMenuBar = embedMenuBar,
                        showWindowTitle = showWindowTitle,
                        showWindowIcon = showWindowIcon,
                        heightPx = heightPx,
                        controlsPlacement = placement,
                        customTitleBar = customTitleBar,
                        showMinimizeButton = showMinimize,
                        showMaximizeButton = showMaximize,
                        showCloseButton = showClose,
                        iconPath = iconPath,
                        leadingComponentIds = leadingIds,
                        centerComponentIds = centerIds,
                        trailingComponentIds = trailingIds
                    )
                } else {
                    null
                }
                val menuBarId = RemoteBinaryCodecHelpers.readNullableUtf8(reader)
                val navBarId = RemoteBinaryCodecHelpers.readNullableUtf8(reader)
                val bottomNavId = RemoteBinaryCodecHelpers.readNullableUtf8(reader)
                RemoteWindowChromeMessage(
                    windowId = windowId,
                    title = title,
                    windowIcon = windowIcon,
                    fullscreen = fullscreen,
                    cutoutMode = cutoutMode,
                    undecorated = undecorated,
                    alwaysOnTop = alwaysOnTop,
                    titleBar = tb,
                    menuBarComponentId = menuBarId,
                    navBarComponentId = navBarId,
                    bottomNavigationBarComponentId = bottomNavId
                )
            }
            RemoteMessageType.EXTENSION_COMMAND -> RemoteExtensionCommandMessage(
                extensionKey = RemoteBinaryCodecHelpers.readUtf8(reader),
                componentId = RemoteBinaryCodecHelpers.readUtf8(reader),
                commandPayload = RemoteBinaryCodecHelpers.readByteArray(reader)
            )
            RemoteMessageType.GOODBYE -> RemoteGoodbyeMessage(
                reason = RemoteBinaryCodecHelpers.readUtf8(reader),
                clean = reader.nextBoolean()
            )
        }
    }

    private fun writeProps(writer: WritableByteBuffer, props: List<RemotePropEntry>) {
        writer.writeInt(props.size)
        for (prop in props) {
            RemoteBinaryCodecHelpers.writeUtf8(writer, prop.key)
            writer.writeByte(prop.kind.code)
            when (prop.kind) {
                RemotePropValueKind.NULL -> Unit
                RemotePropValueKind.STRING -> RemoteBinaryCodecHelpers.writeUtf8(writer, prop.stringValue.orEmpty())
                RemotePropValueKind.INT -> writer.writeInt(prop.intValue)
                RemotePropValueKind.LONG -> writer.writeLong(prop.longValue)
                RemotePropValueKind.FLOAT -> writer.writeFloat(prop.floatValue)
                RemotePropValueKind.DOUBLE -> writer.writeDouble(prop.doubleValue)
                RemotePropValueKind.BOOLEAN -> writer.writeBoolean(prop.boolValue)
                RemotePropValueKind.BYTES -> RemoteBinaryCodecHelpers.writeByteArray(writer, prop.bytesValue ?: ByteArray(0))
                RemotePropValueKind.STRING_LIST -> RemoteBinaryCodecHelpers.writeStringList(writer, prop.stringListValue.orEmpty())
                RemotePropValueKind.STRING_PAIR_LIST -> {
                    val pairs = prop.stringPairListValue.orEmpty()
                    writer.writeInt(pairs.size)
                    for ((a, b) in pairs) {
                        RemoteBinaryCodecHelpers.writeUtf8(writer, a)
                        RemoteBinaryCodecHelpers.writeUtf8(writer, b)
                    }
                }
                RemotePropValueKind.STRING_TRIPLE_LIST -> {
                    val triples = prop.stringTripleListValue.orEmpty()
                    writer.writeInt(triples.size)
                    for ((a, b, c) in triples) {
                        RemoteBinaryCodecHelpers.writeUtf8(writer, a)
                        RemoteBinaryCodecHelpers.writeUtf8(writer, b)
                        RemoteBinaryCodecHelpers.writeNullableUtf8(writer, c)
                    }
                }
                RemotePropValueKind.FLOAT_ARRAY -> {
                    val arr = prop.floatArrayValue ?: FloatArray(0)
                    writer.writeInt(arr.size)
                    for (v in arr) {
                        writer.writeFloat(v)
                    }
                }
                RemotePropValueKind.STRING_MATRIX -> {
                    val matrix = prop.stringMatrixValue.orEmpty()
                    writer.writeInt(matrix.size)
                    for (row in matrix) {
                        RemoteBinaryCodecHelpers.writeStringList(writer, row)
                    }
                }
            }
        }
    }

    private fun readProps(reader: ReadableByteBuffer): List<RemotePropEntry> {
        val count = reader.nextInt()
        require(count in 0..10_000) { "Invalid prop count: $count" }
        return List(count) {
            val key = RemoteBinaryCodecHelpers.readUtf8(reader)
            val kind = RemotePropValueKind.fromCode(reader.nextByte())
            when (kind) {
                RemotePropValueKind.NULL -> RemotePropEntry.ofNull(key)
                RemotePropValueKind.STRING -> RemotePropEntry.ofString(key, RemoteBinaryCodecHelpers.readUtf8(reader))
                RemotePropValueKind.INT -> RemotePropEntry.ofInt(key, reader.nextInt())
                RemotePropValueKind.LONG -> RemotePropEntry.ofLong(key, reader.nextLong())
                RemotePropValueKind.FLOAT -> RemotePropEntry.ofFloat(key, reader.nextFloat())
                RemotePropValueKind.DOUBLE -> RemotePropEntry.ofDouble(key, reader.nextDouble())
                RemotePropValueKind.BOOLEAN -> RemotePropEntry.ofBoolean(key, reader.nextBoolean())
                RemotePropValueKind.BYTES -> RemotePropEntry.ofBytes(key, RemoteBinaryCodecHelpers.readByteArray(reader))
                RemotePropValueKind.STRING_LIST -> RemotePropEntry.ofStringList(key, RemoteBinaryCodecHelpers.readStringList(reader))
                RemotePropValueKind.STRING_PAIR_LIST -> {
                    val n = reader.nextInt()
                    require(n in 0..100_000) { "Invalid pair list count: $n" }
                    val pairs = List(n) {
                        RemoteBinaryCodecHelpers.readUtf8(reader) to RemoteBinaryCodecHelpers.readUtf8(reader)
                    }
                    RemotePropEntry.ofStringPairs(key, pairs)
                }
                RemotePropValueKind.STRING_TRIPLE_LIST -> {
                    val n = reader.nextInt()
                    require(n in 0..100_000) { "Invalid triple list count: $n" }
                    val triples = List(n) {
                        Triple(
                            RemoteBinaryCodecHelpers.readUtf8(reader),
                            RemoteBinaryCodecHelpers.readUtf8(reader),
                            RemoteBinaryCodecHelpers.readNullableUtf8(reader)
                        )
                    }
                    RemotePropEntry.ofStringTriples(key, triples)
                }
                RemotePropValueKind.FLOAT_ARRAY -> {
                    val n = reader.nextInt()
                    require(n in 0..100_000) { "Invalid float array count: $n" }
                    val arr = FloatArray(n) { reader.nextFloat() }
                    RemotePropEntry.ofFloatArray(key, arr)
                }
                RemotePropValueKind.STRING_MATRIX -> {
                    val rowsCount = reader.nextInt()
                    require(rowsCount in 0..100_000) { "Invalid matrix row count: $rowsCount" }
                    val matrix = List(rowsCount) { RemoteBinaryCodecHelpers.readStringList(reader) }
                    RemotePropEntry.ofStringMatrix(key, matrix)
                }
            }
        }
    }
}
