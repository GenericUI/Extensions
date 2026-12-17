package com.nexustools.genericui.ext.daemongui

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.typography.Heading
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.SpacingScale
import com.nexustools.genericui.ext.schema.SchemaForm
import com.nexustools.genericui.ext.schema.SchemaLayoutMode
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.daemon.DaemonIpcBridge
import com.nexustools.knode.schema.ObjectSchema
import com.nexustools.knode.schema.SchemaValidationResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.coroutines.suspendCoroutine
import kotlin.coroutines.resume

/**
 * Built-in daemon settings [Fragment] backed by [SchemaForm] (from [DaemonGuiOptions.settingsSchema]
 * or [DaemonGuiExtension.settingsSchema]), providing live validation, dirty tracking, and
 * Save & Apply persistence over [DaemonIpcBridge].
 */
open class DaemonSettingsFragment(
    initialSchema: ObjectSchema? = null,
    initialValues: Map<String, Any?>? = null,
    var ipcBridge: DaemonIpcBridge? = null
) : Fragment() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val titleHeading: Heading = Heading("Daemon Settings", level = 4)
    val statusText: Text = Text("No schema configured")
    val saveButton: Button = Button("Save & Apply", type = BootstrapType.PRIMARY, size = BootstrapSize.SM)
    val resetButton: Button = Button("Reset", type = BootstrapType.SECONDARY, size = BootstrapSize.SM)

    private val formHost = VStack(SpacingScale.S2)

    var schemaForm: SchemaForm? = null
        private set

    var onSaved: ((Map<String, Any?>) -> Unit)? = null
    var onDirtyChanged: ((Boolean) -> Unit)? = null

    val isDirty: Boolean
        get() = schemaForm?.isChanged == true

    init {
        routeKey = "settings"
        pageTitle = "Daemon Settings"
        addClass("gui-daemon-settings")

        val root = VStack(SpacingScale.S3).apply {
            addChild(titleHeading)
            addChild(statusText)
            addChild(formHost)
            addChild(
                HStack(SpacingScale.S2).apply {
                    addChild(saveButton)
                    addChild(resetButton)
                }
            )
        }
        addChild(root)

        saveButton.onClick = {
            scope.launch {
                saveAndApply()
            }
        }
        resetButton.onClick = {
            resetChanges()
        }

        val resolvedSchema = initialSchema ?: DaemonGuiExtension.resolveSettingsSchema()
        if (resolvedSchema != null) {
            setSchema(resolvedSchema, initialValues)
        } else {
            syncActionButtons()
        }
    }

    fun setSchema(
        schema: ObjectSchema,
        initialValues: Map<String, Any?>? = null
    ) {
        formHost.clearChildren()
        val form = SchemaForm(
            schema = schema,
            layoutMode = SchemaLayoutMode.STACKED,
            initialData = initialValues,
            showHeader = true
        )
        form.onChange { _, _ ->
            syncActionButtons()
            onDirtyChanged?.invoke(isDirty)
        }
        schemaForm = form
        formHost.addChild(form)
        statusText.text = if (schema.title.isNotBlank()) schema.title else "Ready"
        syncActionButtons()
    }

    fun validate(): SchemaValidationResult {
        val form = schemaForm ?: return SchemaValidationResult.VALID
        return form.validateDetailed()
    }

    suspend fun saveAndApply(): Boolean {
        val form = schemaForm ?: return false
        val validation = runOnUiSuspending { form.validateDetailed() }
        if (!validation.isValid) {
            val summary = validation.allErrors.firstOrNull() ?: "Please fix validation errors."
            runOnUiSuspending {
                form.setError(summary)
                statusText.text = summary
            }
            return false
        }

        val values = runOnUiSuspending { form.getData() }
        val bridge = ipcBridge
        if (bridge != null) {
            val ok = bridge.updateConfig(values)
            if (!ok) {
                val err = "Failed to apply settings over IPC."
                runOnUiSuspending {
                    form.setError(err)
                    statusText.text = err
                }
                return false
            }
        }

        runOnUiSuspending {
            form.save()
            form.setBannerMessage("Settings applied successfully.", BootstrapType.SUCCESS)
            statusText.text = "Saved"
            syncActionButtons()
            onDirtyChanged?.invoke(false)
            onSaved?.invoke(values)
        }
        return true
    }

    private suspend fun <T> runOnUiSuspending(block: () -> T): T {
        if (!GenericUiThreading.isSplitThreadingEnabled || GenericUiThreading.isOnUiThread()) {
            return block()
        }
        return suspendCoroutine { cont ->
            GenericUiThreading.runOnUi {
                cont.resume(block())
            }
        }
    }

    fun resetChanges() {
        schemaForm?.reset()
        statusText.text = "Changes discarded"
        syncActionButtons()
        onDirtyChanged?.invoke(false)
    }

    private fun syncActionButtons() {
        val hasForm = schemaForm != null
        val dirty = isDirty
        saveButton.isEnabled = hasForm
        resetButton.isEnabled = hasForm && dirty
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
