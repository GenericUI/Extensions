package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomNode
import com.nexustools.knode.runtime.KNodePlatformLock
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.JSError
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.roundToLong

/**
 * WHATWG HTML5 form control type normalization, value sanitization, `valueAsNumber`/`valueAsDate`,
 * `stepUp`/`stepDown`, `ValidityState` constraint validation, text selection range tracking, and
 * live control state backing for `<input>`, `<textarea>`, `<select>`, `<button>`, `<fieldset>`,
 * `<output>`, and CSS selector pseudo-classes (`:in-range`, `:out-of-range`, `:valid`, `:invalid`,
 * `:read-only`, `:read-write`).
 */
object WebFormInputValidator {

    data class ValidityFlags(
        val valueMissing: Boolean,
        val typeMismatch: Boolean,
        val patternMismatch: Boolean,
        val tooLong: Boolean,
        val tooShort: Boolean,
        val rangeUnderflow: Boolean,
        val rangeOverflow: Boolean,
        val stepMismatch: Boolean,
        val badInput: Boolean,
        val customError: Boolean,
        val valid: Boolean
    )

    private class ControlState(
        var dirtyValue: String? = null,
        var lastSyncedElValue: String? = null,
        var customValidity: String = "",
        var badInput: Boolean = false,
        var selectionStart: Int = 0,
        var selectionEnd: Int = 0,
        var selectionDirection: String = "none",
        var filesObject: BaseObject? = null,
        var fileCount: Int = 0,
        var firstFileName: String = ""
    )

    val KNOWN_INPUT_TYPES: Set<String> = setOf(
        "text", "search", "tel", "url", "email", "password",
        "date", "month", "week", "time", "datetime-local",
        "number", "range", "color", "checkbox", "radio", "file",
        "submit", "image", "reset", "button", "hidden"
    )

    private val TEXT_SELECTION_INPUT_TYPES: Set<String> = setOf(
        "text", "search", "url", "tel", "password"
    )

    private val NON_REQUIRED_INPUT_TYPES: Set<String> = setOf(
        "hidden", "range", "color", "submit", "reset", "button", "image"
    )

    private val READONLY_APPLICABLE_INPUT_TYPES: Set<String> = setOf(
        "text", "search", "url", "tel", "email", "password",
        "date", "month", "week", "time", "datetime-local", "number"
    )

    private val RANGE_CAPABLE_TYPES: Set<String> = setOf(
        "number", "range", "date", "month", "week", "time", "datetime-local"
    )

    private val STEP_CAPABLE_TYPES: Set<String> = RANGE_CAPABLE_TYPES

    private val VALUE_AS_DATE_TYPES: Set<String> = setOf(
        "date", "month", "week", "time"
    )

    private val COLOR_HEX_REGEX = Regex("^#[0-9a-fA-F]{6}$")
    private val EMAIL_REGEX = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")
    private val URL_SCHEME_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:.*$")
    private val DATE_REGEX = Regex("^(\\d{4,})-(\\d{2})-(\\d{2})$")
    private val MONTH_REGEX = Regex("^(\\d{4,})-(\\d{2})$")
    private val WEEK_REGEX = Regex("^(\\d{4,})-W(\\d{2})$")
    private val TIME_REGEX = Regex("^(\\d{2}):(\\d{2})(?::(\\d{2})(?:\\.(\\d{1,3}))?)?$")
    private val NUMBER_REGEX = Regex("^[+-]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)(?:[eE][+-]?\\d+)?$")

    private const val MS_PER_DAY: Long = 86_400_000L

    private val stateLock = KNodePlatformLock()
    private val statesByElement = LinkedHashMap<WebDomElement, ControlState>()

    private fun stateFor(el: WebDomElement): ControlState = stateLock.withLock {
        val st = statesByElement.getOrPut(el) { ControlState() }
        // Detect external WebDomElement.resetFormControl() calls that reset valueState to null.
        if (st.dirtyValue != null && st.lastSyncedElValue != null && el.value != st.lastSyncedElValue) {
            st.dirtyValue = null
            st.lastSyncedElValue = null
            st.badInput = false
            st.customValidity = ""
            st.selectionStart = 0
            st.selectionEnd = 0
            st.selectionDirection = "none"
        }
        st
    }

    fun clearAll() = stateLock.withLock {
        statesByElement.clear()
    }

    fun resetElement(el: WebDomElement) = stateLock.withLock {
        val st = statesByElement[el]
        if (st != null) {
            st.dirtyValue = null
            st.lastSyncedElValue = null
            st.customValidity = ""
            st.badInput = false
            st.selectionStart = 0
            st.selectionEnd = 0
            st.selectionDirection = "none"
            st.filesObject = null
            st.fileCount = 0
            st.firstFileName = ""
        }
        el.resetFormControl()
    }

    fun resolveInputType(el: WebDomElement): String = when (el.lowerTagName) {
        "input" -> {
            val raw = el.getAttribute("type")?.trim()?.lowercase()
            if (raw != null && raw in KNOWN_INPUT_TYPES) raw else "text"
        }
        "button" -> {
            when (el.getAttribute("type")?.trim()?.lowercase()) {
                "button" -> "button"
                "reset" -> "reset"
                else -> "submit"
            }
        }
        "textarea" -> "textarea"
        "select" -> if (el.hasAttribute("multiple")) "select-multiple" else "select-one"
        "output" -> "output"
        "fieldset" -> "fieldset"
        else -> el.lowerTagName
    }

    fun sanitizeValue(type: String, raw: String, el: WebDomElement): String = when (type) {
        "text", "search", "password", "tel" -> raw.replace("\r", "").replace("\n", "")
        "textarea" -> raw.replace("\r\n", "\n").replace("\r", "\n")
        "url" -> raw.replace("\r", "").replace("\n", "").trim()
        "email" -> {
            val noCrLf = raw.replace("\r", "").replace("\n", "")
            if (el.hasAttribute("multiple")) {
                noCrLf.split(',').joinToString(",") { it.trim() }
            } else {
                noCrLf.trim()
            }
        }
        "color" -> {
            val trimmed = raw.trim()
            if (COLOR_HEX_REGEX.matches(trimmed)) trimmed.lowercase() else "#000000"
        }
        "number" -> {
            val trimmed = raw.trim()
            if (trimmed.isNotEmpty() && NUMBER_REGEX.matches(trimmed)) {
                val d = trimmed.toDoubleOrNull()
                if (d != null && d.isFinite()) trimmed else ""
            } else {
                ""
            }
        }
        "range" -> sanitizeRangeValue(raw, el)
        "date" -> parseDateParts(raw.trim())?.let { (y, m, d) -> formatDate(y, m, d) } ?: ""
        "month" -> parseMonthParts(raw.trim())?.let { (y, m) -> formatMonth(y, m) } ?: ""
        "week" -> parseWeekParts(raw.trim())?.let { (y, w) -> formatWeek(y, w) } ?: ""
        "time" -> parseTimeMillis(raw.trim())?.let { formatTimeMillis(it, raw.trim()) } ?: ""
        "datetime-local" -> sanitizeDateTimeLocal(raw.trim())
        else -> raw
    }

    fun getValue(el: WebDomElement): String {
        val tag = el.lowerTagName
        if (tag == "select" || tag == "option") {
            return el.value
        }
        if (tag == "output") {
            return el.textContent
        }
        val type = resolveInputType(el)
        if (tag == "input" && type == "file") {
            return stateLock.withLock {
                val st = stateFor(el)
                if (st.fileCount > 0 && st.firstFileName.isNotEmpty()) {
                    "C:\\fakepath\\${st.firstFileName}"
                } else {
                    ""
                }
            }
        }
        stateLock.withLock { stateFor(el).dirtyValue }?.let { return it }
        if (tag == "textarea") {
            return sanitizeValue("textarea", el.value, el)
        }
        val rawVal = el.explicitValueState ?: el.getAttribute("value")
        if (tag == "input") {
            return when (type) {
                "checkbox", "radio" -> rawVal ?: "on"
                "color" -> sanitizeValue("color", rawVal ?: "", el)
                "range" -> sanitizeRangeValue(rawVal ?: "", el)
                "submit", "reset", "button", "image", "hidden" -> rawVal.orEmpty()
                else -> sanitizeValue(type, rawVal.orEmpty(), el)
            }
        }
        return rawVal.orEmpty()
    }

    fun setValue(el: WebDomElement, raw: String) {
        val tag = el.lowerTagName
        if (tag == "select") {
            el.value = raw
            return
        }
        if (tag == "option") {
            el.value = raw
            return
        }
        if (tag == "output") {
            el.textContent = raw
            return
        }
        val type = resolveInputType(el)
        if (tag == "input" && type == "file") {
            if (raw.isEmpty()) {
                stateLock.withLock {
                    val st = stateFor(el)
                    st.fileCount = 0
                    st.firstFileName = ""
                    st.filesObject = null
                    el.value = ""
                }
                return
            }
            throw JSError.JavaException(
                "InvalidStateError",
                "Failed to set the 'value' property on 'HTMLInputElement': This input element accepts a filename, which may only be programmatically set to the empty string."
            )
        }
        val sanitized = if (tag == "input" || tag == "textarea") {
            sanitizeValue(type, raw, el)
        } else {
            raw
        }
        stateLock.withLock {
            val st = stateFor(el)
            st.dirtyValue = sanitized
            st.badInput = false
            el.value = sanitized
            st.lastSyncedElValue = el.value
            val maxLen = sanitized.length
            st.selectionStart = st.selectionStart.coerceIn(0, maxLen)
            st.selectionEnd = st.selectionEnd.coerceIn(st.selectionStart, maxLen)
            el.selectionStartPos = st.selectionStart
            el.selectionEndPos = st.selectionEnd
        }
    }

    fun setBadInput(el: WebDomElement, bad: Boolean) = stateLock.withLock {
        stateFor(el).badInput = bad
    }

    fun setFilesState(el: WebDomElement, filesObj: BaseObject?, count: Int, firstName: String) = stateLock.withLock {
        val st = stateFor(el)
        st.filesObject = filesObj
        st.fileCount = count.coerceAtLeast(0)
        st.firstFileName = firstName
    }

    fun getFilesObject(el: WebDomElement): BaseObject? = stateLock.withLock { stateFor(el).filesObject }

    fun getFilesCount(el: WebDomElement): Int = stateLock.withLock { stateFor(el).fileCount }

    fun getFirstFileName(el: WebDomElement): String = stateLock.withLock { stateFor(el).firstFileName }

    fun valueAsNumber(el: WebDomElement): Double {
        if (el.lowerTagName != "input") return Double.NaN
        val type = resolveInputType(el)
        val v = getValue(el)
        if (v.isEmpty()) return Double.NaN
        return when (type) {
            "number", "range" -> v.toDoubleOrNull() ?: Double.NaN
            "date" -> parseDateEpochMs(v)?.toDouble() ?: Double.NaN
            "month" -> parseMonthParts(v)?.let { (y, m) -> ((y - 1970) * 12 + (m - 1)).toDouble() } ?: Double.NaN
            "week" -> parseWeekEpochMs(v)?.toDouble() ?: Double.NaN
            "time" -> parseTimeMillis(v)?.toDouble() ?: Double.NaN
            "datetime-local" -> parseDateTimeLocalEpochMs(v)?.toDouble() ?: Double.NaN
            else -> Double.NaN
        }
    }

    fun setValueAsNumber(el: WebDomElement, v: Double) {
        if (el.lowerTagName != "input") {
            throw JSError.JavaException("InvalidStateError", "valueAsNumber is only supported on HTMLInputElement")
        }
        val type = resolveInputType(el)
        if (type !in RANGE_CAPABLE_TYPES) {
            throw JSError.JavaException(
                "InvalidStateError",
                "Failed to set the 'valueAsNumber' property on 'HTMLInputElement': This input element does not support 'valueAsNumber'."
            )
        }
        if (v.isNaN()) {
            setValue(el, "")
            return
        }
        if (!v.isFinite()) {
            throw JSError.JavaException(
                "TypeError",
                "Failed to set the 'valueAsNumber' property on 'HTMLInputElement': The provided double value is non-finite."
            )
        }
        val formatted = when (type) {
            "number", "range" -> formatNumber(v)
            "date" -> formatEpochMsAsDate(floor(v / MS_PER_DAY).toLong() * MS_PER_DAY)
            "month" -> formatMonthIndex(floor(v).toLong())
            "week" -> formatEpochMsAsWeek(v.toLong())
            "time" -> formatTimeMillis(normalizeTimeMs(v.toLong()))
            "datetime-local" -> formatEpochMsAsDateTimeLocal(v.toLong())
            else -> ""
        }
        setValue(el, formatted)
    }

    fun valueAsDateEpochMs(el: WebDomElement): Long? {
        if (el.lowerTagName != "input") return null
        val type = resolveInputType(el)
        if (type !in VALUE_AS_DATE_TYPES) return null
        val v = getValue(el)
        if (v.isEmpty()) return null
        return when (type) {
            "date" -> parseDateEpochMs(v)
            "month" -> parseMonthParts(v)?.let { (y, m) -> daysFromCivil(y, m, 1) * MS_PER_DAY }
            "week" -> parseWeekEpochMs(v)
            "time" -> parseTimeMillis(v)
            else -> null
        }
    }

    fun setValueAsDateEpochMs(el: WebDomElement, ms: Long?) {
        if (el.lowerTagName != "input") {
            throw JSError.JavaException("InvalidStateError", "valueAsDate is only supported on HTMLInputElement")
        }
        val type = resolveInputType(el)
        if (type !in VALUE_AS_DATE_TYPES) {
            throw JSError.JavaException(
                "InvalidStateError",
                "Failed to set the 'valueAsDate' property on 'HTMLInputElement': This input element does not support 'valueAsDate'."
            )
        }
        if (ms == null) {
            setValue(el, "")
            return
        }
        val formatted = when (type) {
            "date" -> formatEpochMsAsDate(ms)
            "month" -> {
                val days = floorDiv(ms, MS_PER_DAY)
                val (y, m, _) = civilFromDays(days)
                formatMonth(y, m)
            }
            "week" -> formatEpochMsAsWeek(ms)
            "time" -> formatTimeMillis(normalizeTimeMs(ms))
            else -> ""
        }
        setValue(el, formatted)
    }

    fun stepUp(el: WebDomElement, n: Int = 1) {
        applyStep(el, n.toLong())
    }

    fun stepDown(el: WebDomElement, n: Int = 1) {
        applyStep(el, -n.toLong())
    }

    private fun applyStep(el: WebDomElement, steps: Long) {
        if (el.lowerTagName != "input") {
            throw JSError.JavaException("InvalidStateError", "stepUp/stepDown is only supported on HTMLInputElement")
        }
        val type = resolveInputType(el)
        if (type !in STEP_CAPABLE_TYPES) {
            throw JSError.JavaException(
                "InvalidStateError",
                "Failed to execute step operation on 'HTMLInputElement': This form element is not steppable."
            )
        }
        val stepAttr = el.getAttribute("step")?.trim()
        if (stepAttr.equals("any", ignoreCase = true)) {
            throw JSError.JavaException(
                "InvalidStateError",
                "Failed to execute step operation on 'HTMLInputElement': This form element does not have an allowed value step."
            )
        }
        val allowedStep = resolveAllowedStep(type, stepAttr)
        val minVal = resolveComparableBound(el, type, "min")
        val maxVal = resolveComparableBound(el, type, "max")
        val stepBase = resolveStepBase(el, type, minVal)

        val current = valueAsNumber(el)
        val startVal = if (!current.isNaN()) {
            current
        } else {
            val candidate = if (steps >= 0L) (minVal ?: 0.0) else (maxVal ?: 0.0)
            if (steps == 0L) candidate else candidate - steps * allowedStep
        }

        var next = startVal + steps * allowedStep
        // Snap if current wasn't on a step boundary or floating-point drift occurred
        val stepCount = (next - stepBase) / allowedStep
        val snappedCount = round(stepCount)
        if (abs(stepCount - snappedCount) < 1e-6) {
            next = stepBase + snappedCount * allowedStep
        } else if (steps > 0L) {
            next = stepBase + floor((startVal - stepBase) / allowedStep + steps) * allowedStep
        } else if (steps < 0L) {
            next = stepBase + kotlin.math.ceil((startVal - stepBase) / allowedStep + steps) * allowedStep
        }

        if (minVal != null && next < minVal) {
            next = stepBase + kotlin.math.ceil((minVal - stepBase) / allowedStep) * allowedStep
            if (next < minVal) next = minVal
        }
        if (maxVal != null && next > maxVal) {
            next = stepBase + floor((maxVal - stepBase) / allowedStep) * allowedStep
            if (next > maxVal) next = maxVal
        }

        val cleanVal = if (type == "number" || type == "range") {
            roundToStepPrecision(next, allowedStep)
        } else {
            next
        }
        setValueAsNumber(el, cleanVal)
    }

    fun willValidate(el: WebDomElement): Boolean {
        if (el.isEffectivelyDisabled() || el.hasAttribute("readonly")) return false
        if (hasAncestorTag(el, "datalist")) return false
        return when (el.lowerTagName) {
            "input" -> resolveInputType(el) !in setOf("hidden", "button", "reset")
            "select", "textarea" -> true
            "button" -> resolveInputType(el) == "submit"
            else -> false
        }
    }

    fun getCustomValidity(el: WebDomElement): String = stateLock.withLock { stateFor(el).customValidity }

    fun setCustomValidity(el: WebDomElement, message: String) = stateLock.withLock {
        stateFor(el).customValidity = message
        el.setCustomValidity(message)
    }

    fun evaluateValidity(el: WebDomElement): ValidityFlags {
        val customError = getCustomValidity(el).isNotEmpty()
        if (!willValidate(el)) {
            return ValidityFlags(
                valueMissing = false,
                typeMismatch = false,
                patternMismatch = false,
                tooLong = false,
                tooShort = false,
                rangeUnderflow = false,
                rangeOverflow = false,
                stepMismatch = false,
                badInput = false,
                customError = customError,
                valid = !customError
            )
        }

        val tag = el.lowerTagName
        val type = resolveInputType(el)
        val v = getValue(el)
        val required = el.hasAttribute("required")

        val valueMissing = if (!required) {
            false
        } else when {
            tag == "input" && type == "checkbox" -> !el.checked
            tag == "input" && type == "radio" -> isRadioGroupMissing(el)
            tag == "input" && type == "file" -> getFilesCount(el) == 0
            tag == "select" -> {
                if (el.hasAttribute("multiple")) {
                    el.collectOptions().none { it.checked }
                } else {
                    v.isEmpty()
                }
            }
            tag == "button" -> false
            else -> v.isEmpty()
        }

        val typeMismatch = if (tag == "input" && v.isNotEmpty()) {
            when (type) {
                "email" -> {
                    if (el.hasAttribute("multiple")) {
                        val parts = v.split(',')
                        parts.any { !EMAIL_REGEX.matches(it.trim()) }
                    } else {
                        !EMAIL_REGEX.matches(v)
                    }
                }
                "url" -> !isValidUrlValue(v)
                else -> false
            }
        } else {
            false
        }

        val patternApplies = tag == "input" && type in setOf("text", "search", "url", "tel", "email", "password")
        val patternAttr = el.getAttribute("pattern")
        val patternMismatch = patternApplies && v.isNotEmpty() && !patternAttr.isNullOrEmpty() && run {
            try {
                !Regex("^(?:$patternAttr)$").matches(v)
            } catch (_: IllegalArgumentException) {
                false
            }
        }

        val lenApplies = tag == "textarea" || (tag == "input" && type in setOf("text", "search", "url", "tel", "email", "password"))
        val minLen = el.getAttribute("minlength")?.toIntOrNull()?.takeIf { it >= 0 }
        val maxLen = el.getAttribute("maxlength")?.toIntOrNull()?.takeIf { it >= 0 }
        val tooShort = lenApplies && minLen != null && minLen > 0 && v.isNotEmpty() && v.length < minLen
        val tooLong = lenApplies && maxLen != null && v.length > maxLen

        var rangeUnderflow = false
        var rangeOverflow = false
        var stepMismatch = false
        var badInput = stateLock.withLock { stateFor(el).badInput }

        if (tag == "input" && type in RANGE_CAPABLE_TYPES && v.isNotEmpty()) {
            val num = valueAsNumber(el)
            if (num.isNaN() || !num.isFinite()) {
                badInput = true
            } else {
                val minBound = resolveComparableBound(el, type, "min")
                val maxBound = resolveComparableBound(el, type, "max")
                if (minBound != null && num < minBound - 1e-9) rangeUnderflow = true
                if (maxBound != null && num > maxBound + 1e-9) rangeOverflow = true
                val stepAttr = el.getAttribute("step")?.trim()
                if (!stepAttr.equals("any", ignoreCase = true)) {
                    val stepVal = resolveAllowedStep(type, stepAttr)
                    if (stepVal > 0.0) {
                        val stepBase = resolveStepBase(el, type, minBound)
                        val rem = abs((num - stepBase) % stepVal)
                        val eps = if (type == "number" || type == "range") 1e-6 else 1e-3
                        if (rem > eps && abs(stepVal - rem) > eps) {
                            stepMismatch = true
                        }
                    }
                }
            }
        }

        val valid = !(valueMissing || typeMismatch || patternMismatch || tooLong || tooShort ||
            rangeUnderflow || rangeOverflow || stepMismatch || badInput || customError)
        return ValidityFlags(
            valueMissing = valueMissing,
            typeMismatch = typeMismatch,
            patternMismatch = patternMismatch,
            tooLong = tooLong,
            tooShort = tooShort,
            rangeUnderflow = rangeUnderflow,
            rangeOverflow = rangeOverflow,
            stepMismatch = stepMismatch,
            badInput = badInput,
            customError = customError,
            valid = valid
        )
    }

    fun validationMessage(el: WebDomElement): String {
        val custom = getCustomValidity(el)
        if (custom.isNotEmpty()) return custom
        val f = evaluateValidity(el)
        val type = resolveInputType(el)
        return when {
            f.badInput -> "Please enter a valid value."
            f.valueMissing -> "Please fill out this field."
            f.typeMismatch -> "Please enter a valid $type."
            f.patternMismatch -> "Please match the requested format."
            f.tooShort -> "Value is shorter than minimum length."
            f.tooLong -> "Value exceeds maximum length."
            f.rangeUnderflow -> "Value must be greater than or equal to ${el.getAttribute("min")}."
            f.rangeOverflow -> "Value must be less than or equal to ${el.getAttribute("max")}."
            f.stepMismatch -> "Please enter a valid value matching step."
            else -> ""
        }
    }

    fun isInRange(el: WebDomElement): Boolean? {
        if (el.lowerTagName != "input" || !willValidate(el)) return null
        val type = resolveInputType(el)
        if (type !in RANGE_CAPABLE_TYPES) return null
        val minBound = resolveComparableBound(el, type, "min")
        val maxBound = resolveComparableBound(el, type, "max")
        if (minBound == null && maxBound == null) return null
        val v = getValue(el)
        if (v.isEmpty()) return true
        val num = valueAsNumber(el)
        if (num.isNaN() || !num.isFinite()) return null
        return !(minBound != null && num < minBound - 1e-9) && !(maxBound != null && num > maxBound + 1e-9)
    }

    fun isValidControl(el: WebDomElement): Boolean? {
        return when (el.lowerTagName) {
            "input", "select", "textarea", "button" -> evaluateValidity(el).valid
            "form", "fieldset" -> {
                var allValid = true
                fun walk(n: WebDomNode) {
                    for (c in n.childNodes) {
                        if (c is WebDomElement) {
                            if (c.lowerTagName in setOf("input", "select", "textarea", "button") &&
                                !evaluateValidity(c).valid
                            ) {
                                allValid = false
                            }
                            walk(c)
                        }
                    }
                }
                walk(el)
                allValid
            }
            else -> null
        }
    }

    fun isReadOnlyControl(el: WebDomElement): Boolean = when (el.lowerTagName) {
        "input" -> resolveInputType(el) !in READONLY_APPLICABLE_INPUT_TYPES ||
            el.hasAttribute("readonly") ||
            el.isEffectivelyDisabled()
        "textarea" -> el.hasAttribute("readonly") || el.isEffectivelyDisabled()
        else -> !isEditableElement(el)
    }

    fun supportsSelection(el: WebDomElement): Boolean = when (el.lowerTagName) {
        "textarea" -> true
        "input" -> resolveInputType(el) in TEXT_SELECTION_INPUT_TYPES
        else -> false
    }

    fun selectionStart(el: WebDomElement): Int? = stateLock.withLock {
        if (!supportsSelection(el)) return null
        val len = getValue(el).length
        stateFor(el).selectionStart.coerceIn(0, len)
    }

    fun selectionEnd(el: WebDomElement): Int? = stateLock.withLock {
        if (!supportsSelection(el)) return null
        val len = getValue(el).length
        stateFor(el).selectionEnd.coerceIn(0, len)
    }

    fun selectionDirection(el: WebDomElement): String? = stateLock.withLock {
        if (!supportsSelection(el)) return null
        stateFor(el).selectionDirection
    }

    fun setSelectionStart(el: WebDomElement, start: Int) = stateLock.withLock {
        requireSelectable(el, "selectionStart")
        val st = stateFor(el)
        val len = getValue(el).length
        st.selectionStart = start.coerceIn(0, len)
        if (st.selectionEnd < st.selectionStart) st.selectionEnd = st.selectionStart
        el.selectionStartPos = st.selectionStart
        el.selectionEndPos = st.selectionEnd
    }

    fun setSelectionEnd(el: WebDomElement, end: Int) = stateLock.withLock {
        requireSelectable(el, "selectionEnd")
        val st = stateFor(el)
        val len = getValue(el).length
        st.selectionEnd = end.coerceIn(0, len)
        if (st.selectionStart > st.selectionEnd) st.selectionStart = st.selectionEnd
        el.selectionStartPos = st.selectionStart
        el.selectionEndPos = st.selectionEnd
    }

    fun setSelectionDirection(el: WebDomElement, direction: String) = stateLock.withLock {
        requireSelectable(el, "selectionDirection")
        stateFor(el).selectionDirection = normalizeDirection(direction)
    }

    fun setSelectionRange(el: WebDomElement, start: Int, end: Int, direction: String = "none") = stateLock.withLock {
        requireSelectable(el, "setSelectionRange")
        val st = stateFor(el)
        val len = getValue(el).length
        val clampedStart = start.coerceIn(0, len)
        val clampedEnd = end.coerceIn(0, len)
        st.selectionStart = minOf(clampedStart, clampedEnd)
        st.selectionEnd = maxOf(clampedStart, clampedEnd)
        st.selectionDirection = normalizeDirection(direction)
        el.selectionStartPos = st.selectionStart
        el.selectionEndPos = st.selectionEnd
    }

    fun setRangeText(
        el: WebDomElement,
        replacement: String,
        start: Int? = null,
        end: Int? = null,
        selectMode: String = "preserve"
    ) = stateLock.withLock {
        requireSelectable(el, "setRangeText")
        val st = stateFor(el)
        val current = getValue(el)
        val len = current.length
        val oldSelStart = st.selectionStart.coerceIn(0, len)
        val oldSelEnd = st.selectionEnd.coerceIn(oldSelStart, len)

        val repStart = (start ?: oldSelStart).coerceIn(0, len)
        val repEnd = (end ?: if (start == null) oldSelEnd else repStart).coerceIn(repStart, len)

        val updated = current.substring(0, repStart) + replacement + current.substring(repEnd)
        setValue(el, updated)

        val newLen = getValue(el).length
        val repLen = replacement.length
        val delta = repLen - (repEnd - repStart)

        when (selectMode.lowercase()) {
            "select" -> setSelectionRange(el, repStart, (repStart + repLen).coerceIn(0, newLen), st.selectionDirection)
            "start" -> setSelectionRange(el, repStart, repStart, st.selectionDirection)
            "end" -> {
                val pos = (repStart + repLen).coerceIn(0, newLen)
                setSelectionRange(el, pos, pos, st.selectionDirection)
            }
            "preserve" -> {
                val newStart = when {
                    oldSelStart < repStart -> oldSelStart
                    oldSelStart > repEnd -> (oldSelStart + delta).coerceIn(0, newLen)
                    else -> repStart
                }
                val newEnd = when {
                    oldSelEnd < repStart -> oldSelEnd
                    oldSelEnd > repEnd -> (oldSelEnd + delta).coerceIn(0, newLen)
                    else -> (repStart + repLen).coerceIn(0, newLen)
                }
                setSelectionRange(el, newStart, newEnd, st.selectionDirection)
            }
            else -> throw JSError.JavaException(
                "TypeError",
                "Failed to execute 'setRangeText': The provided value '$selectMode' is not a valid enum value of type SelectionMode."
            )
        }
    }

    private fun requireSelectable(el: WebDomElement, apiName: String) {
        if (!supportsSelection(el)) {
            throw JSError.JavaException(
                "InvalidStateError",
                "Failed to access '$apiName': The input element's type ('${resolveInputType(el)}') does not support selection."
            )
        }
    }

    private fun normalizeDirection(dir: String): String = when (dir.lowercase()) {
        "forward" -> "forward"
        "backward" -> "backward"
        else -> "none"
    }

    private fun isEditableElement(el: WebDomElement): Boolean {
        if (el.isConnected && el.ownerDocument?.designMode?.equals("on", ignoreCase = true) == true) {
            return true
        }
        var cur: WebDomElement? = el
        while (cur != null) {
            val attr = cur.getAttribute("contenteditable")
            if (attr != null) {
                val norm = attr.trim().lowercase()
                if (norm == "false") return false
                if (norm.isEmpty() || norm == "true" || norm == "plaintext-only") return true
            }
            cur = cur.parentElement
        }
        return false
    }

    private fun hasAncestorTag(el: WebDomElement, tag: String): Boolean {
        var cur = el.parentElement
        while (cur != null) {
            if (cur.lowerTagName == tag) return true
            cur = cur.parentElement
        }
        return false
    }

    private fun isRadioGroupMissing(el: WebDomElement): Boolean {
        val radioName = el.getAttribute("name").orEmpty()
        if (radioName.isEmpty()) return !el.checked
        val scopeRoot: WebDomNode = el.findOwningForm() ?: el.getRootNode(false)
        var anyChecked = el.checked
        fun walk(n: WebDomNode) {
            for (c in n.childNodes) {
                if (c is WebDomElement) {
                    if (c.lowerTagName == "input" &&
                        resolveInputType(c) == "radio" &&
                        c.getAttribute("name") == radioName &&
                        c.checked
                    ) {
                        anyChecked = true
                    }
                    walk(c)
                }
            }
        }
        walk(scopeRoot)
        return !anyChecked
    }

    private fun isValidUrlValue(v: String): Boolean {
        if (v.any { it.isWhitespace() }) return false
        if (!URL_SCHEME_REGEX.matches(v)) return false
        val lower = v.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            val after = v.substringAfter("://")
            val host = after.substringBefore('/').substringBefore('?').substringBefore('#')
            return host.isNotEmpty()
        }
        return true
    }

    private fun sanitizeRangeValue(raw: String, el: WebDomElement): String {
        val minVal = el.getAttribute("min")?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: 0.0
        val rawMax = el.getAttribute("max")?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: 100.0
        val maxVal = if (rawMax < minVal) minVal else rawMax

        val parsed = raw.trim().takeIf { it.isNotEmpty() && NUMBER_REGEX.matches(it) }?.toDoubleOrNull()?.takeIf { it.isFinite() }
        var v = parsed ?: (minVal + (maxVal - minVal) / 2.0)
        if (v < minVal) v = minVal
        if (v > maxVal) v = maxVal

        val stepAttr = el.getAttribute("step")?.trim()
        if (!stepAttr.equals("any", ignoreCase = true)) {
            val step = stepAttr?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 } ?: 1.0
            val stepBase = el.getAttribute("min")?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: 0.0
            var snapped = stepBase + round((v - stepBase) / step) * step
            if (snapped < minVal) {
                snapped = stepBase + kotlin.math.ceil((minVal - stepBase) / step) * step
            }
            if (snapped > maxVal) {
                snapped = stepBase + floor((maxVal - stepBase) / step) * step
            }
            if (snapped in minVal..maxVal) {
                v = roundToStepPrecision(snapped, step)
            }
        }
        return formatNumber(v)
    }

    private fun resolveAllowedStep(type: String, stepAttr: String?): Double {
        val parsed = stepAttr?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
        return when (type) {
            "number", "range" -> parsed ?: 1.0
            "date" -> (parsed ?: 1.0) * MS_PER_DAY
            "month" -> parsed ?: 1.0
            "week" -> (parsed ?: 1.0) * 7.0 * MS_PER_DAY
            "time", "datetime-local" -> (parsed ?: 60.0) * 1000.0
            else -> 1.0
        }
    }

    private fun resolveComparableBound(el: WebDomElement, type: String, attrName: String): Double? {
        val raw = el.getAttribute(attrName)?.trim()
        val parsed = when (type) {
            "number" -> raw?.takeIf { it.isNotEmpty() }?.toDoubleOrNull()?.takeIf { it.isFinite() }
            "range" -> {
                val minFallback = el.getAttribute("min")?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: 0.0
                if (attrName == "min") {
                    raw?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: 0.0
                } else {
                    val m = raw?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: 100.0
                    if (m < minFallback) minFallback else m
                }
            }
            "date" -> raw?.let { parseDateEpochMs(it)?.toDouble() }
            "month" -> raw?.let { parseMonthParts(it)?.let { (y, m) -> ((y - 1970) * 12 + (m - 1)).toDouble() } }
            "week" -> raw?.let { parseWeekEpochMs(it)?.toDouble() }
            "time" -> raw?.let { parseTimeMillis(it)?.toDouble() }
            "datetime-local" -> raw?.let { parseDateTimeLocalEpochMs(it)?.toDouble() }
            else -> null
        }
        return parsed
    }

    private fun resolveStepBase(el: WebDomElement, type: String, minBound: Double?): Double {
        if (minBound != null) return minBound
        val rawVal = el.getAttribute("value")?.trim()
        if (!rawVal.isNullOrEmpty()) {
            when (type) {
                "number", "range" -> rawVal.toDoubleOrNull()?.takeIf { it.isFinite() }?.let { return it }
                "date" -> parseDateEpochMs(rawVal)?.let { return it.toDouble() }
                "month" -> parseMonthParts(rawVal)?.let { (y, m) -> return ((y - 1970) * 12 + (m - 1)).toDouble() }
                "week" -> parseWeekEpochMs(rawVal)?.let { return it.toDouble() }
                "time" -> parseTimeMillis(rawVal)?.let { return it.toDouble() }
                "datetime-local" -> parseDateTimeLocalEpochMs(rawVal)?.let { return it.toDouble() }
            }
        }
        return when (type) {
            "week" -> -259_200_000.0 // 1969-12-29 Monday of ISO week 1970-W01
            else -> 0.0
        }
    }

    private fun roundToStepPrecision(value: Double, step: Double): Double {
        val stepStr = step.toString()
        val dot = stepStr.indexOf('.')
        val decimals = if (dot >= 0 && !stepStr.contains('e', ignoreCase = true)) {
            (stepStr.length - dot - 1).coerceIn(0, 10)
        } else {
            6
        }
        val factor = 10.0.pow(decimals)
        return round(value * factor) / factor
    }

    private fun formatNumber(v: Double): String {
        if (!v.isFinite()) return ""
        val clean = if (v == 0.0) 0.0 else v
        val asLong = clean.roundToLong()
        return if (abs(clean - asLong.toDouble()) < 1e-12) {
            asLong.toString()
        } else {
            clean.toString().removeSuffix(".0")
        }
    }

    // -------------------------------------------------------------------------
    // Pure Kotlin proleptic Gregorian & ISO-8601 calendar helpers
    // -------------------------------------------------------------------------

    private fun isLeapYear(year: Int): Boolean =
        (year % 4 == 0) && (year % 100 != 0 || year % 400 == 0)

    private fun daysInMonth(year: Int, month: Int): Int = when (month) {
        1, 3, 5, 7, 8, 10, 12 -> 31
        4, 6, 9, 11 -> 30
        2 -> if (isLeapYear(year)) 29 else 28
        else -> 0
    }

    private fun daysFromCivil(year: Int, month: Int, day: Int): Long {
        val y = year.toLong() - if (month <= 2) 1L else 0L
        val era = (if (y >= 0) y else y - 399L) / 400L
        val yoe = y - era * 400L
        val m = month.toLong()
        val doy = (153L * (m + if (m > 2) -3L else 9L) + 2L) / 5L + day.toLong() - 1L
        val doe = yoe * 365L + yoe / 4L - yoe / 100L + doy
        return era * 146097L + doe - 719468L
    }

    private fun civilFromDays(z: Long): Triple<Int, Int, Int> {
        val shifted = z + 719468L
        val era = (if (shifted >= 0L) shifted else shifted - 146096L) / 146097L
        val doe = shifted - era * 146097L
        val yoe = (doe - doe / 1460L + doe / 36524L - doe / 146096L) / 365L
        var y = yoe + era * 400L
        val doy = doe - (365L * yoe + yoe / 4L - yoe / 100L)
        val mp = (5L * doy + 2L) / 153L
        val d = doy - (153L * mp + 2L) / 5L + 1L
        val m = mp + if (mp < 10L) 3L else -9L
        if (m <= 2L) y += 1L
        return Triple(y.toInt(), m.toInt(), d.toInt())
    }

    private fun dayOfWeekFromDays(days: Long): Int {
        // 1970-01-01 (days = 0) was Thursday (4). Returns 1 = Mon .. 7 = Sun.
        return ((days + 3L).mod(7L)).toInt() + 1
    }

    private fun isoWeeksInYear(year: Int): Int {
        val jan1Dow = dayOfWeekFromDays(daysFromCivil(year, 1, 1))
        return if (jan1Dow == 4 || (jan1Dow == 3 && isLeapYear(year))) 53 else 52
    }

    private fun mondayDaysOfIsoWeek(year: Int, week: Int): Long {
        val jan4Days = daysFromCivil(year, 1, 4)
        val jan4Dow = dayOfWeekFromDays(jan4Days)
        val week1Monday = jan4Days - (jan4Dow - 1)
        return week1Monday + (week - 1) * 7L
    }

    private fun parseDateParts(s: String): Triple<Int, Int, Int>? {
        val m = DATE_REGEX.matchEntire(s) ?: return null
        val y = m.groupValues[1].toIntOrNull()?.takeIf { it >= 1 } ?: return null
        val mo = m.groupValues[2].toIntOrNull()?.takeIf { it in 1..12 } ?: return null
        val d = m.groupValues[3].toIntOrNull()?.takeIf { it in 1..daysInMonth(y, mo) } ?: return null
        return Triple(y, mo, d)
    }

    private fun parseMonthParts(s: String): Pair<Int, Int>? {
        val m = MONTH_REGEX.matchEntire(s) ?: return null
        val y = m.groupValues[1].toIntOrNull()?.takeIf { it >= 1 } ?: return null
        val mo = m.groupValues[2].toIntOrNull()?.takeIf { it in 1..12 } ?: return null
        return y to mo
    }

    private fun parseWeekParts(s: String): Pair<Int, Int>? {
        val m = WEEK_REGEX.matchEntire(s) ?: return null
        val y = m.groupValues[1].toIntOrNull()?.takeIf { it >= 1 } ?: return null
        val w = m.groupValues[2].toIntOrNull()?.takeIf { it in 1..isoWeeksInYear(y) } ?: return null
        return y to w
    }

    private fun parseTimeMillis(s: String): Long? {
        val m = TIME_REGEX.matchEntire(s) ?: return null
        val hh = m.groupValues[1].toIntOrNull()?.takeIf { it in 0..23 } ?: return null
        val mm = m.groupValues[2].toIntOrNull()?.takeIf { it in 0..59 } ?: return null
        val ss = m.groupValues[3].takeIf { it.isNotEmpty() }?.toIntOrNull()?.takeIf { it in 0..59 } ?: 0
        val fracRaw = m.groupValues[4]
        val ms = when (fracRaw.length) {
            0 -> 0
            1 -> fracRaw.toInt() * 100
            2 -> fracRaw.toInt() * 10
            else -> fracRaw.substring(0, 3).toInt()
        }
        return ((hh * 3600L + mm * 60L + ss) * 1000L) + ms
    }

    private fun parseDateEpochMs(s: String): Long? =
        parseDateParts(s)?.let { (y, m, d) -> daysFromCivil(y, m, d) * MS_PER_DAY }

    private fun parseWeekEpochMs(s: String): Long? =
        parseWeekParts(s)?.let { (y, w) -> mondayDaysOfIsoWeek(y, w) * MS_PER_DAY }

    private fun sanitizeDateTimeLocal(raw: String): String {
        val sepIdx = raw.indexOfAny(charArrayOf('T', 't', ' '))
        if (sepIdx <= 0) return ""
        val dateStr = raw.substring(0, sepIdx)
        val timeStr = raw.substring(sepIdx + 1)
        val dp = parseDateParts(dateStr) ?: return ""
        val tm = parseTimeMillis(timeStr) ?: return ""
        return "${formatDate(dp.first, dp.second, dp.third)}T${formatTimeMillis(tm, timeStr)}"
    }

    private fun parseDateTimeLocalEpochMs(s: String): Long? {
        val sepIdx = s.indexOfAny(charArrayOf('T', 't', ' '))
        if (sepIdx <= 0) return null
        val dateMs = parseDateEpochMs(s.substring(0, sepIdx)) ?: return null
        val timeMs = parseTimeMillis(s.substring(sepIdx + 1)) ?: return null
        return dateMs + timeMs
    }

    private fun formatDate(y: Int, m: Int, d: Int): String =
        "${y.toString().padStart(4, '0')}-${m.toString().padStart(2, '0')}-${d.toString().padStart(2, '0')}"

    private fun formatMonth(y: Int, m: Int): String =
        "${y.toString().padStart(4, '0')}-${m.toString().padStart(2, '0')}"

    private fun formatWeek(y: Int, w: Int): String =
        "${y.toString().padStart(4, '0')}-W${w.toString().padStart(2, '0')}"

    private fun formatEpochMsAsDate(ms: Long): String {
        val days = floorDiv(ms, MS_PER_DAY)
        val (y, m, d) = civilFromDays(days)
        return formatDate(y, m, d)
    }

    private fun formatMonthIndex(monthsSinceEpoch: Long): String {
        val total = 1970L * 12L + monthsSinceEpoch
        val y = floorDiv(total, 12L).toInt().coerceAtLeast(1)
        val m = (total.mod(12L)).toInt() + 1
        return formatMonth(y, m)
    }

    private fun formatEpochMsAsWeek(ms: Long): String {
        val days = floorDiv(ms, MS_PER_DAY)
        val (y, _, _) = civilFromDays(days)
        val nextW1 = mondayDaysOfIsoWeek(y + 1, 1)
        val curW1 = mondayDaysOfIsoWeek(y, 1)
        val isoYear = when {
            days >= nextW1 -> y + 1
            days < curW1 -> y - 1
            else -> y
        }
        val isoWeek = ((days - mondayDaysOfIsoWeek(isoYear, 1)) / 7L).toInt() + 1
        return formatWeek(isoYear, isoWeek)
    }

    private fun formatEpochMsAsDateTimeLocal(ms: Long): String {
        val days = floorDiv(ms, MS_PER_DAY)
        val timeMs = ms - days * MS_PER_DAY
        val (y, m, d) = civilFromDays(days)
        return "${formatDate(y, m, d)}T${formatTimeMillis(timeMs)}"
    }

    private fun normalizeTimeMs(ms: Long): Long = ms.mod(MS_PER_DAY)

    private fun formatTimeMillis(ms: Long, preserveHint: String? = null): String {
        val clamped = normalizeTimeMs(ms)
        val totalSecs = clamped / 1000L
        val hh = (totalSecs / 3600L).toInt().toString().padStart(2, '0')
        val mm = ((totalSecs % 3600L) / 60L).toInt().toString().padStart(2, '0')
        val ss = (totalSecs % 60L).toInt()
        val frac = (clamped % 1000L).toInt()
        if (preserveHint != null) {
            val dotIdx = preserveHint.indexOf('.')
            if (dotIdx >= 0 && frac > 0) {
                val rawFrac = preserveHint.substring(dotIdx + 1)
                val fracStr = frac.toString().padStart(3, '0').substring(0, rawFrac.length.coerceIn(1, 3))
                return "$hh:$mm:${ss.toString().padStart(2, '0')}.$fracStr"
            }
            if (preserveHint.count { it == ':' } >= 2 && frac == 0) {
                return "$hh:$mm:${ss.toString().padStart(2, '0')}"
            }
        }
        return when {
            frac > 0 -> "$hh:$mm:${ss.toString().padStart(2, '0')}.${frac.toString().padStart(3, '0').trimEnd('0')}"
            ss > 0 -> "$hh:$mm:${ss.toString().padStart(2, '0')}"
            else -> "$hh:$mm"
        }
    }

    private fun floorDiv(a: Long, b: Long): Long {
        var r = a / b
        if ((a xor b) < 0L && r * b != a) r--
        return r
    }
}
