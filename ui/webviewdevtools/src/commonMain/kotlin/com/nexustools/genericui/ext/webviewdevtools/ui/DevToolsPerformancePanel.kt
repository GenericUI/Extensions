package com.nexustools.genericui.ext.webviewdevtools.ui

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.content.Table
import com.nexustools.genericui.component.content.TableCell
import com.nexustools.genericui.component.content.TableColumn
import com.nexustools.genericui.component.content.TableRow
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.typography.Badge
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.ext.webviewdevtools.WebViewDevToolsController
import com.nexustools.genericui.style.css.CssLength

/**
 * Pure GenericUI DevTools Performance panel reporting FPS, layout/paint/composite frame times,
 * DOM/tile/heap metrics, cache hits, and host `-gpu` / `gpuprocess` telemetry when attached.
 */
class DevToolsPerformancePanel(
    private val controller: WebViewDevToolsController
) : VStack(gapPx = 8) {

    val refreshButton = Button(text = "Sample Metrics", type = BootstrapType.PRIMARY, size = BootstrapSize.SM)
    val screenshotButton = Button(text = "Capture Screenshot", type = BootstrapType.SECONDARY, size = BootstrapSize.SM)

    val fpsBadge = Badge(text = "FPS: -", type = BootstrapType.SUCCESS)
    val gpuBadge = Badge(text = "GPU: UNATTACHED", type = BootstrapType.SECONDARY)
    val screenshotStatus = Text(text = "")

    val metricsTable = Table().apply {
        style.width = CssLength.percent(100f)
        style.flexGrow = 1f
        setColumns(
            listOf(
                TableColumn(id = "metric", headerText = "Metric"),
                TableColumn(id = "value", headerText = "Value")
            )
        )
    }

    init {
        style.width = CssLength.percent(100f)
        style.height = CssLength.percent(100f)

        addChild(
            HStack(gapPx = 6).apply {
                addChild(refreshButton)
                addChild(screenshotButton)
                addChild(fpsBadge)
                addChild(gpuBadge)
            }
        )
        addChild(screenshotStatus)
        addChild(metricsTable)

        refreshButton.setOnClick {
            controller.launchAsync { controller.refreshPerformance() }
        }
        screenshotButton.setOnClick {
            controller.launchAsync {
                val b64 = controller.client.captureScreenshotBase64()
                screenshotStatus.text = if (b64.isNotEmpty()) {
                    "Captured PNG screenshot (${b64.length} base64 chars)"
                } else {
                    "Screenshot empty"
                }
            }
        }
    }

    fun render() {
        controller.withUiRenderLock {
            val m = controller.performanceSnapshot
            fpsBadge.text = "FPS: ${m.fps.toInt()}"
            gpuBadge.text = if (m.gpuActive) "GPU: ${m.gpuMode} (${m.gpuBackend})" else "GPU: ${m.gpuBackend}"

            val rows = listOf(
                "FPS" to "${m.fps}",
                "Layout Duration" to "${m.layoutMs} ms",
                "Paint Duration" to "${m.paintMs} ms",
                "Composite Duration" to "${m.compositeMs} ms",
                "DOM Nodes" to "${m.domNodeCount}",
                "Dirty Tiles" to "${m.dirtyTileCount}",
                "CSS Rules" to "${m.cssRuleCount}",
                "JS Heap Used" to "${m.jsHeapBytes} B",
                "NJS Cache Hits (L1 / L2)" to "${m.njsL1Hits} / ${m.njsL2Hits}",
                "GPU Execution Mode" to m.gpuMode,
                "GPU Backend / Adapter" to "${m.gpuBackend} / ${m.gpuAdapter}",
                "GPU VRAM" to "${m.gpuVramBytes} B",
                "GPU Restarts / Worker Restarts" to "${m.gpuRestartCount} / ${m.workerRestartCount}"
            ).mapIndexed { idx, (k, v) ->
                TableRow(id = "perf-$idx", cells = listOf(TableCell(k), TableCell(v)))
            }
            metricsTable.setRows(rows)
        }
    }
}
