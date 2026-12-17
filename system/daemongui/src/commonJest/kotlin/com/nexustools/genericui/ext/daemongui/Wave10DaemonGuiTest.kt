package com.nexustools.genericui.ext.daemongui

import com.nexustools.genericui.core.GenericUiAppDescriptor
import com.nexustools.genericui.ext.daemongui.res.GeneratedResourceRegistry
import com.nexustools.genericui.ext.daemongui.res.R
import com.nexustools.genericui.ext.daemongui.res.RC
import com.nexustools.genericui.ext.daemongui.res.Resource
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonProcessHandle
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonProcessSpawner
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSpec
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSupervisor
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerExtension
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.knode.daemon.DaemonLifecycleState
import com.nexustools.knode.daemon.DaemonLogBuffer
import com.nexustools.knode.daemon.DaemonLogLevel
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.schema.ObjectSchema
import com.nexustools.knode.schema.StringFieldSpec

private class W10DaemonProcessHandle : DaemonProcessHandle {
    override val pid: Long? = 1010L
    override var isAlive: Boolean = true
    override fun writeStdin(bytes: ByteArray): Boolean = true
    override fun onStdoutLine(listener: (String) -> Unit): () -> Unit = {}
    override fun onStderrLine(listener: (String) -> Unit): () -> Unit = {}
    override fun onExit(listener: (Int?, String?) -> Unit): () -> Unit = {}
    override fun kill(signal: String): Boolean {
        isAlive = false
        return true
    }
    override fun close() {}
}

private class W10DaemonProcessSpawner : DaemonProcessSpawner {
    override val isSupported: Boolean = true
    override fun spawn(spec: DaemonSpec): DaemonProcessHandle = W10DaemonProcessHandle()
}

@JestSuite
val wave10DaemonGuiSuite: JestSuiteNode = jestSuite("Wave10DaemonGuiTest") {

    beforeEach {
        ServiceWorkerExtension.resetForTests()
        DaemonGuiExtension.resetForTesting()
    }

    afterEach {
        ServiceWorkerExtension.resetForTests()
        DaemonGuiExtension.resetForTesting()
    }

    it("covers DaemonGui remaining branch combinations and generated resources", timeoutMs = 10_000L) {
        // DaemonGuiExtension.install repeated call + onBeforeAppPrepare when name != "Daemon" or appName blank
        DaemonGuiExtension.install(DaemonGuiOptions(daemonDisplayName = "CustomName"))
        DaemonGuiExtension.install(DaemonGuiOptions(daemonDisplayName = "CustomName"))
        DaemonGuiExtension.onBeforeAppPrepare(GenericUiAppDescriptor(appName = "IgnoredName"))
        expect(DaemonGuiExtension.options.daemonDisplayName).toEqual("CustomName")

        DaemonGuiExtension.resetForTesting()
        DaemonGuiExtension.onBeforeAppPrepare(GenericUiAppDescriptor(appName = ""))
        expect(DaemonGuiExtension.options.daemonDisplayName).toEqual("Daemon")

        // DaemonDashboardFragment branches: blank displayName, pause/resume from PAUSED and RUNNING, reason blank
        val sup = DaemonSupervisor(processSpawner = W10DaemonProcessSpawner())
        sup.configure(
            DaemonSpec(
                daemonId = "w10-d",
                displayName = "",
                executablePath = "/bin/w10",
                healthCheckIntervalMs = 0L
            )
        )
        val dash = DaemonDashboardFragment(sup)
        dash.bindSupervisor(sup)
        sup.start()
        dash.pauseResumeButton.triggerClick() // RUNNING -> PAUSED
        expect(sup.state).toEqual(DaemonLifecycleState.PAUSED)
        dash.pauseResumeButton.triggerClick() // PAUSED -> RUNNING
        expect(sup.state).toEqual(DaemonLifecycleState.RUNNING)
        sup.stop("")
        dash.onDestroy()

        // DaemonLogViewerFragment branches: setFollowTailEnabled(false/true), export with no listener, severity/search
        val logs = DaemonLogBuffer()
        val logViewer = DaemonLogViewerFragment(logs)
        logViewer.setFollowTailEnabled(false)
        logViewer.setFollowTailEnabled(false) // already false
        logViewer.exportButton.triggerClick() // onExportRequested == null
        logViewer.appendLog(DaemonLogLevel.INFO, "src", "hello")
        logViewer.setFollowTailEnabled(true)
        logViewer.setSeverityFilter(DaemonLogLevel.INFO) // already INFO
        logViewer.setSearchFilter("") // already empty
        logViewer.onDestroy()

        // DaemonSettingsFragment branches: null schemaForm, resetChanges, invalid validation
        val emptySettings = DaemonSettingsFragment(initialSchema = null)
        expect(emptySettings.saveAndApply()).toBe(false)
        emptySettings.resetChanges()
        emptySettings.onDestroy()

        val schema = ObjectSchema(
            id = "w10_cfg",
            title = "",
            nodes = listOf(StringFieldSpec(key = "host", label = "Host", defaultValue = "", required = true))
        )
        val settings = DaemonSettingsFragment(initialSchema = schema, initialValues = mapOf("host" to ""))
        expect(settings.saveAndApply()).toBe(false)
        settings.onDestroy()

        // DaemonCursesSession dispose twice & navigateTo after dispose
        val curses = DaemonCursesSession(supervisor = sup)
        curses.dispose()
        curses.dispose()
        curses.navigateTo("logs")
        sup.dispose()

        // Generated R / RC / Resource / GeneratedResourceRegistry
        GeneratedResourceRegistry.ensureInitialized()
        expect(R === Resource).toBe(true)
        expect(RC.drawable === Resource.drawable).toBe(true)
        expect(RC.string === Resource.string).toBe(true)
        expect(RC.color === Resource.color).toBe(true)
        expect(RC.dimen === Resource.dimen).toBe(true)
        expect(RC.integer === Resource.integer).toBe(true)
        expect(RC.bool === Resource.bool).toBe(true)
        expect(RC.raw === Resource.raw).toBe(true)
        expect(RC.font === Resource.font).toBe(true)
        expect(RC.xml === Resource.xml).toBe(true)
        expect(RC.style === Resource.style).toBe(true)

        val strId = ResourceID(0x709F0601, ResourceType.STRING, "w10_dg_str")
        val rawId = ResourceID(0x709F0602, ResourceType.RAW, "w10_dg_raw")
        expect(Resource.getString(strId)).toEqual("w10_dg_str")
        expect(RC.getString(strId)).toEqual("w10_dg_str")
        expect(RC.getString(strId, "arg1")).toEqual("w10_dg_str")
        expect(Resource.getColor(strId)).toEqual(RC.getColor(strId))
        expect(Resource.getDimenPx(strId)).toEqual(RC.getDimen(strId))
        expect(Resource.getInteger(strId)).toEqual(0)
        expect(Resource.getBool(strId)).toBe(false)
        expect(Resource.getUrl(rawId).isNotEmpty()).toBe(true)
        expect(rawId.getUrl()).toEqual(Resource.getUrl(rawId))
        expect(RC.getDrawable(rawId)).toBeNull()
        expect(Resource.getBytes(rawId)).toBeNull()
        expect(Resource.openReadable(rawId)).toBeNull()
        expect(Resource.openStream(rawId)).toBeNull()
        expect(Resource.getImageBuffer(rawId)).toBeNotNull()
    }
}
