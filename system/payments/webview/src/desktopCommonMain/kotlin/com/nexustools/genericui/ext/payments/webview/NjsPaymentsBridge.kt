package com.nexustools.genericui.ext.payments.webview

import com.nexustools.genericui.ext.payments.PaymentCurrencyAmount
import com.nexustools.genericui.ext.payments.PaymentDetailsInit
import com.nexustools.genericui.ext.payments.PaymentDetailsModifier
import com.nexustools.genericui.ext.payments.PaymentItem
import com.nexustools.genericui.ext.payments.PaymentMethodData
import com.nexustools.genericui.ext.payments.PaymentOptions
import com.nexustools.genericui.ext.payments.PaymentShippingOption
import com.nexustools.genericui.ext.payments.PaymentsUnsupportedException
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.knode.codecs.BinaryObjectCodec
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.njs.runtime.AbstractArray
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Undefined
import kotlinx.coroutines.CancellationException

/**
 * Installs W3C Payment Request API (`PaymentRequest`, `PaymentResponse`, `PaymentAddress`,
 * `PaymentRequestUpdateEvent`, `PaymentMethodChangeEvent`) onto an isolated desktop WebView NJS
 * worker runtime.
 */
internal class NjsPaymentsBridge(
    private val context: WebViewWorkerPluginContext
) {
    private val jsGlobal = context.jsGlobal

    private class RequestModel(
        val id: String,
        val methodDataPayload: BinaryValue,
        val detailsPayload: BinaryValue,
        val optionsPayload: BinaryValue,
        var shippingOption: String?,
        val shippingType: String,
        var shippingAddressJs: BaseObject = Null,
        var state: String = "created", // "created" | "interactive" | "closed"
        var hostRequestId: String? = null
    )

    private lateinit var paymentRequestCtor: AbstractFunction
    private lateinit var paymentResponseCtor: AbstractFunction
    private lateinit var paymentAddressCtor: AbstractFunction
    private lateinit var updateEventCtor: AbstractFunction
    private lateinit var methodChangeEventCtor: AbstractFunction

    private val activeModels = LinkedHashSet<RequestModel>()
    private var nextLocalReqSeq: Int = 1
    private var docEpoch: Int = 0
    private var pendingAsyncOps: Int = 0

    fun install() {
        val eventTargetProto = (jsGlobal.get("EventTarget", Scopable.OR_NULL) as? BaseFunction)?.prototype()
        val eventProto = (jsGlobal.get("Event", Scopable.OR_NULL) as? BaseFunction)?.prototype()

        paymentAddressCtor = illegalCtor("PaymentAddress")
        paymentResponseCtor = illegalCtor("PaymentResponse", eventTargetProto)
        updateEventCtor = buildUpdateEventCtor("PaymentRequestUpdateEvent", eventProto)
        methodChangeEventCtor = buildMethodChangeEventCtor(updateEventCtor.prototype())
        paymentRequestCtor = buildPaymentRequestCtor(eventTargetProto)

        for ((name, value) in listOf(
            "PaymentRequest" to paymentRequestCtor,
            "PaymentResponse" to paymentResponseCtor,
            "PaymentAddress" to paymentAddressCtor,
            "PaymentRequestUpdateEvent" to updateEventCtor,
            "PaymentMethodChangeEvent" to methodChangeEventCtor
        )) {
            jsGlobal.setHidden(name, value)
            context.windowObj.setHidden(name, value)
        }
    }

    fun hasPendingAsyncWork(): Boolean = pendingAsyncOps > 0

    fun resetForNewDocument() {
        docEpoch++
        pendingAsyncOps = 0
        for (model in activeModels.toList()) {
            if (model.state == "interactive") {
                val targetId = model.hostRequestId ?: model.id
                try {
                    context.sendHostPluginRequest(
                        PaymentsWebViewFeaturePlugin.PLUGIN_ID,
                        PaymentsWebViewFeaturePlugin.CMD_ABORT,
                        BinaryValue.ofObject(linkedMapOf("requestId" to BinaryValue.ofString(targetId)))
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (err: Error) {
                    throw err
                } catch (_: Exception) {
                    // Best-effort abort while resetting active payment models for a new document.
                }
            }
            model.state = "closed"
        }
        activeModels.clear()
    }

    private fun buildPaymentRequestCtor(eventTargetProto: BaseObject?): AbstractFunction {
        return object : AbstractFunction(jsGlobal) {
            init {
                if (eventTargetProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventTargetProto)
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)

            override fun construct(vararg params: BaseObject): BaseObject {
                val rawMethods = params.getOrNull(0)
                val rawDetails = params.getOrNull(1)
                val rawOptions = params.getOrNull(2)

                val parsed = parseAndValidateRequestArgs(rawMethods, rawDetails, rawOptions)
                val model = RequestModel(
                    id = parsed.id,
                    methodDataPayload = parsed.methodDataPayload,
                    detailsPayload = parsed.detailsPayload,
                    optionsPayload = parsed.optionsPayload,
                    shippingOption = parsed.selectedShippingOption,
                    shippingType = parsed.shippingType
                )
                activeModels.add(model)

                val reqObj = GenericObject(this, jsGlobal)
                context.events.attachEventTargetMethods(reqObj, reqObj)

                reqObj.defineReadOnly("id", jsGlobal.wrap(model.id))
                reqObj.defineProperty("shippingAddress", fn("get_shippingAddress") { _, _ -> model.shippingAddressJs }, jsGlobal.NOOP)
                reqObj.defineProperty("shippingOption", fn("get_shippingOption") { _, _ ->
                    model.shippingOption?.let { jsGlobal.wrap(it) } ?: Null
                }, jsGlobal.NOOP)
                reqObj.defineReadOnly("shippingType", jsGlobal.wrap(model.shippingType))

                reqObj.setHidden("onshippingaddresschange", Null)
                reqObj.setHidden("onshippingoptionchange", Null)
                reqObj.setHidden("onpaymentmethodchange", Null)

                reqObj.setHidden("canMakePayment", fn("canMakePayment") { _, _ ->
                    asyncHostPromise {
                        val res = context.sendHostPluginRequest(
                            PaymentsWebViewFeaturePlugin.PLUGIN_ID,
                            PaymentsWebViewFeaturePlugin.CMD_CAN_MAKE_PAYMENT,
                            BinaryValue.ofObject(linkedMapOf("methodData" to model.methodDataPayload))
                        )
                        val canPay = unwrapOkOrThrow(res).asBoolean(false)
                        jsGlobal.wrap(canPay)
                    }
                })

                reqObj.setHidden("hasEnrolledInstrument", fn("hasEnrolledInstrument") { _, _ ->
                    asyncHostPromise {
                        val res = context.sendHostPluginRequest(
                            PaymentsWebViewFeaturePlugin.PLUGIN_ID,
                            PaymentsWebViewFeaturePlugin.CMD_HAS_ENROLLED_INSTRUMENT,
                            BinaryValue.ofObject(linkedMapOf("methodData" to model.methodDataPayload))
                        )
                        val enrolled = unwrapOkOrThrow(res).asBoolean(false)
                        jsGlobal.wrap(enrolled)
                    }
                })

                reqObj.setHidden("show", fn("show") { _, _ ->
                    if (model.state != "created") {
                        return@fn rejectedPromise(createDomException("InvalidStateError", "PaymentRequest is not in 'created' state."))
                    }
                    model.state = "interactive"
                    asyncHostPromise {
                        val payload = BinaryValue.ofObject(
                            linkedMapOf(
                                "methodData" to model.methodDataPayload,
                                "details" to model.detailsPayload,
                                "options" to model.optionsPayload
                            )
                        )
                        val res = try {
                            context.sendHostPluginRequest(
                                PaymentsWebViewFeaturePlugin.PLUGIN_ID,
                                PaymentsWebViewFeaturePlugin.CMD_SHOW,
                                payload
                            )
                        } catch (t: Throwable) {
                            model.state = "closed"
                            throw t
                        }
                        val respVal = try {
                            unwrapOkOrThrow(res)
                        } catch (t: Throwable) {
                            model.state = "closed"
                            throw t
                        }
                        model.state = "closed"
                        val respReqId = respVal["requestId"]?.asString()?.takeIf { it.isNotEmpty() } ?: model.id
                        model.hostRequestId = respReqId
                        val respShippingOpt = respVal["shippingOption"]?.takeIf { !it.isNull }?.asString()
                        if (respShippingOpt != null) {
                            model.shippingOption = respShippingOpt
                        }
                        val addrObj = respVal["shippingAddress"]?.takeIf { !it.isNull }?.let { buildAddressObject(it) }
                        if (addrObj != null) {
                            model.shippingAddressJs = addrObj
                        }
                        buildResponseObject(respVal, addrObj ?: Null)
                    }
                })

                reqObj.setHidden("abort", fn("abort") { _, _ ->
                    if (model.state != "interactive") {
                        return@fn rejectedPromise(createDomException("InvalidStateError", "Cannot abort a PaymentRequest that is not interactive."))
                    }
                    model.state = "closed"
                    val targetId = model.hostRequestId ?: model.id
                    asyncHostPromise {
                        val res = context.sendHostPluginRequest(
                            PaymentsWebViewFeaturePlugin.PLUGIN_ID,
                            PaymentsWebViewFeaturePlugin.CMD_ABORT,
                            BinaryValue.ofObject(linkedMapOf("requestId" to BinaryValue.ofString(targetId)))
                        )
                        unwrapOkOrThrow(res)
                        Undefined
                    }
                })

                return reqObj
            }

            override fun name(): String = "PaymentRequest"
        }
    }

    private fun buildResponseObject(respVal: BinaryValue, addrJs: BaseObject): GenericObject {
        val requestId = respVal["requestId"]?.asString().orEmpty()
        val methodName = respVal["methodName"]?.asString().orEmpty()
        val shippingOption = respVal["shippingOption"]?.takeIf { !it.isNull }?.asString()
        val payerName = respVal["payerName"]?.takeIf { !it.isNull }?.asString()
        val payerEmail = respVal["payerEmail"]?.takeIf { !it.isNull }?.asString()
        val payerPhone = respVal["payerPhone"]?.takeIf { !it.isNull }?.asString()
        val detailsJs = plainToJsObject(respVal["details"]?.toPlainValue()) as? GenericObject ?: GenericObject(jsGlobal)

        var completeCalled = false
        val respObj = GenericObject(paymentResponseCtor, jsGlobal)
        context.events.attachEventTargetMethods(respObj, respObj)

        respObj.defineReadOnly("requestId", jsGlobal.wrap(requestId))
        respObj.defineReadOnly("methodName", jsGlobal.wrap(methodName))
        respObj.defineReadOnly("details", detailsJs)
        respObj.defineReadOnly("shippingAddress", addrJs)
        respObj.defineReadOnly("shippingOption", shippingOption?.let { jsGlobal.wrap(it) } ?: Null)
        respObj.defineReadOnly("payerName", payerName?.let { jsGlobal.wrap(it) } ?: Null)
        respObj.defineReadOnly("payerEmail", payerEmail?.let { jsGlobal.wrap(it) } ?: Null)
        respObj.defineReadOnly("payerPhone", payerPhone?.let { jsGlobal.wrap(it) } ?: Null)
        respObj.setHidden("onpayerdetailchange", Null)

        respObj.setHidden("complete", fn("complete") { _, params ->
            if (completeCalled) {
                return@fn rejectedPromise(createDomException("InvalidStateError", "PaymentResponse.complete() was already called."))
            }
            val rawStatus = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString() ?: "unknown"
            if (rawStatus !in setOf("success", "fail", "unknown")) {
                return@fn rejectedPromise(createDomException("TypeError", "Invalid PaymentComplete value '$rawStatus'."))
            }
            completeCalled = true
            asyncHostPromise {
                val res = context.sendHostPluginRequest(
                    PaymentsWebViewFeaturePlugin.PLUGIN_ID,
                    PaymentsWebViewFeaturePlugin.CMD_COMPLETE,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "requestId" to BinaryValue.ofString(requestId),
                            "status" to BinaryValue.ofString(rawStatus)
                        )
                    )
                )
                unwrapOkOrThrow(res)
                Undefined
            }
        })

        respObj.setHidden("retry", fn("retry") { _, _ ->
            if (completeCalled) {
                return@fn rejectedPromise(createDomException("InvalidStateError", "Cannot retry after PaymentResponse.complete()."))
            }
            asyncHostPromise { Undefined }
        })

        respObj.setHidden("toJSON", fn("toJSON") { _, _ ->
            GenericObject(jsGlobal).apply {
                set("requestId", jsGlobal.wrap(requestId))
                set("methodName", jsGlobal.wrap(methodName))
                set("details", detailsJs)
                set("shippingAddress", addrJs)
                set("shippingOption", shippingOption?.let { jsGlobal.wrap(it) } ?: Null)
                set("payerName", payerName?.let { jsGlobal.wrap(it) } ?: Null)
                set("payerEmail", payerEmail?.let { jsGlobal.wrap(it) } ?: Null)
                set("payerPhone", payerPhone?.let { jsGlobal.wrap(it) } ?: Null)
            }
        })
        return respObj
    }

    private fun buildAddressObject(addrVal: BinaryValue): GenericObject {
        val country = addrVal["country"]?.asString().orEmpty()
        val lines = addrVal["addressLine"]?.arrayElements?.mapNotNull { it.asString() }.orEmpty()
        val region = addrVal["region"]?.asString().orEmpty()
        val city = addrVal["city"]?.asString().orEmpty()
        val dependentLocality = addrVal["dependentLocality"]?.asString().orEmpty()
        val postalCode = addrVal["postalCode"]?.asString().orEmpty()
        val sortingCode = addrVal["sortingCode"]?.asString().orEmpty()
        val organization = addrVal["organization"]?.asString().orEmpty()
        val recipient = addrVal["recipient"]?.asString().orEmpty()
        val phone = addrVal["phone"]?.asString().orEmpty()

        val linesArr = GenericArray(jsGlobal, jsGlobal.Array, lines.map { jsGlobal.wrap(it) as BaseObject? }.toTypedArray())

        return GenericObject(paymentAddressCtor, jsGlobal).apply {
            defineReadOnly("country", jsGlobal.wrap(country))
            defineReadOnly("addressLine", linesArr)
            defineReadOnly("region", jsGlobal.wrap(region))
            defineReadOnly("city", jsGlobal.wrap(city))
            defineReadOnly("dependentLocality", jsGlobal.wrap(dependentLocality))
            defineReadOnly("postalCode", jsGlobal.wrap(postalCode))
            defineReadOnly("sortingCode", jsGlobal.wrap(sortingCode))
            defineReadOnly("organization", jsGlobal.wrap(organization))
            defineReadOnly("recipient", jsGlobal.wrap(recipient))
            defineReadOnly("phone", jsGlobal.wrap(phone))
            setHidden("toJSON", fn("toJSON") { _, _ ->
                GenericObject(jsGlobal).apply {
                    set("country", jsGlobal.wrap(country))
                    set("addressLine", linesArr)
                    set("region", jsGlobal.wrap(region))
                    set("city", jsGlobal.wrap(city))
                    set("dependentLocality", jsGlobal.wrap(dependentLocality))
                    set("postalCode", jsGlobal.wrap(postalCode))
                    set("sortingCode", jsGlobal.wrap(sortingCode))
                    set("organization", jsGlobal.wrap(organization))
                    set("recipient", jsGlobal.wrap(recipient))
                    set("phone", jsGlobal.wrap(phone))
                }
            })
        }
    }

    private fun buildUpdateEventCtor(name: String, eventProto: BaseObject?): AbstractFunction {
        return object : AbstractFunction(jsGlobal) {
            init {
                if (eventProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventProto)
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)

            override fun construct(vararg params: BaseObject): BaseObject {
                val type = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
                val evt = GenericObject(this, jsGlobal)
                evt.set("type", jsGlobal.wrap(type))
                evt.set("bubbles", jsGlobal.wrap(false))
                evt.set("cancelable", jsGlobal.wrap(false))
                evt.setHidden("updateWith", fn("updateWith") { _, _ -> Undefined })
                return evt
            }

            override fun name(): String = name
        }
    }

    private fun buildMethodChangeEventCtor(updateEventProto: BaseObject?): AbstractFunction {
        return object : AbstractFunction(jsGlobal) {
            init {
                if (updateEventProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(updateEventProto)
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)

            override fun construct(vararg params: BaseObject): BaseObject {
                val type = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
                val initDict = params.getOrNull(1) as? GenericObject
                val evt = GenericObject(this, jsGlobal)
                evt.set("type", jsGlobal.wrap(type))
                evt.set("bubbles", jsGlobal.wrap(false))
                evt.set("cancelable", jsGlobal.wrap(false))
                evt.set("methodName", initDict?.get("methodName", Scopable.OR_NULL) ?: jsGlobal.wrap(""))
                evt.set("methodDetails", initDict?.get("methodDetails", Scopable.OR_NULL) ?: Null)
                evt.setHidden("updateWith", fn("updateWith") { _, _ -> Undefined })
                return evt
            }

            override fun name(): String = "PaymentMethodChangeEvent"
        }
    }

    private data class ParsedRequestArgs(
        val id: String,
        val methodDataPayload: BinaryValue,
        val detailsPayload: BinaryValue,
        val optionsPayload: BinaryValue,
        val selectedShippingOption: String?,
        val shippingType: String
    )

    private fun parseAndValidateRequestArgs(
        rawMethods: BaseObject?,
        rawDetails: BaseObject?,
        rawOptions: BaseObject?
    ): ParsedRequestArgs {
        if (rawMethods == null || rawMethods === Undefined || rawMethods === Null) {
            throwDomError("TypeError", "PaymentRequest requires methodData array.")
        }
        val methodCount = arrayLength(rawMethods)
        if (methodCount == 0) {
            throwDomError("TypeError", "PaymentRequest requires at least one PaymentMethodData.")
        }
        val methods = ArrayList<PaymentMethodData>(methodCount)
        val methodVals = ArrayList<BinaryValue>(methodCount)
        for (i in 0 until methodCount) {
            val item = rawMethods.get(i, Scopable.OR_NULL) as? GenericObject
                ?: throwDomError("TypeError", "Invalid PaymentMethodData at index $i.")
            val supported = item.get("supportedMethods", Scopable.OR_NULL)
                ?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            val dataObj = item.get("data", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
            val dataMap = jsValueToPlain(dataObj) as? Map<*, *> ?: emptyMap<String, Any?>()
            val typedMap = LinkedHashMap<String, Any?>(dataMap.size)
            for ((k, v) in dataMap) {
                if (k != null) typedMap[k.toString()] = v
            }
            val m = PaymentMethodData(supported, typedMap)
            try {
                m.validate("payments-webview")
            } catch (e: PaymentsUnsupportedException) {
                throwDomError(e.errorName, e.message ?: "Invalid PaymentMethodData.")
            }
            methods.add(m)
            methodVals.add(
                BinaryValue.ofObject(
                    linkedMapOf(
                        "supportedMethods" to BinaryValue.ofString(supported),
                        "data" to BinaryObjectCodec.toValue(typedMap)
                    )
                )
            )
        }

        val detailsObj = rawDetails as? GenericObject
            ?: throwDomError("TypeError", "PaymentRequest requires PaymentDetailsInit.")
        val explicitId = detailsObj.get("id", Scopable.OR_NULL)
            ?.takeIf { it !== Undefined && it !== Null }?.toString()?.takeIf { it.isNotBlank() }
        val resolvedId = explicitId ?: "pay-wv-${nextLocalReqSeq++}"

        val totalObj = detailsObj.get("total", Scopable.OR_NULL) as? GenericObject
            ?: throwDomError("TypeError", "PaymentDetailsInit.total is required.")
        val totalItem = parseJsItem(totalObj)

        val displayItems = ArrayList<PaymentItem>()
        detailsObj.get("displayItems", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let { rawArr ->
            val len = arrayLength(rawArr)
            for (i in 0 until len) {
                val itObj = rawArr.get(i, Scopable.OR_NULL) as? GenericObject
                    ?: throwDomError("TypeError", "Invalid displayItem at index $i.")
                displayItems.add(parseJsItem(itObj))
            }
        }

        val shippingOptions = ArrayList<PaymentShippingOption>()
        detailsObj.get("shippingOptions", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let { rawArr ->
            val len = arrayLength(rawArr)
            for (i in 0 until len) {
                val optObj = rawArr.get(i, Scopable.OR_NULL) as? GenericObject
                    ?: throwDomError("TypeError", "Invalid shippingOption at index $i.")
                val id = optObj.get("id", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
                val label = optObj.get("label", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
                val amtObj = optObj.get("amount", Scopable.OR_NULL) as? GenericObject
                    ?: throwDomError("TypeError", "PaymentShippingOption.amount is required.")
                val selected = optObj.get("selected", Scopable.OR_NULL)?.toBool() == true
                shippingOptions.add(PaymentShippingOption(id = id, label = label, amount = parseJsAmount(amtObj), selected = selected))
            }
        }

        val modifiers = ArrayList<PaymentDetailsModifier>()
        detailsObj.get("modifiers", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let { rawArr ->
            val len = arrayLength(rawArr)
            for (i in 0 until len) {
                val modObj = rawArr.get(i, Scopable.OR_NULL) as? GenericObject ?: continue
                val sm = modObj.get("supportedMethods", Scopable.OR_NULL)?.toString().orEmpty()
                val modTotal = (modObj.get("total", Scopable.OR_NULL) as? GenericObject)?.let { parseJsItem(it) }
                modifiers.add(PaymentDetailsModifier(supportedMethods = sm, total = modTotal))
            }
        }

        val detailsInit = PaymentDetailsInit(
            id = resolvedId,
            total = totalItem,
            displayItems = displayItems,
            shippingOptions = shippingOptions,
            modifiers = modifiers
        )
        try {
            detailsInit.validate("payments-webview")
        } catch (e: PaymentsUnsupportedException) {
            throwDomError(e.errorName, e.message ?: "Invalid PaymentDetailsInit.")
        }

        val optsObj = rawOptions as? GenericObject
        val reqPayerName = optsObj?.get("requestPayerName", Scopable.OR_NULL)?.toBool() == true
        val reqPayerEmail = optsObj?.get("requestPayerEmail", Scopable.OR_NULL)?.toBool() == true
        val reqPayerPhone = optsObj?.get("requestPayerPhone", Scopable.OR_NULL)?.toBool() == true
        val reqShipping = optsObj?.get("requestShipping", Scopable.OR_NULL)?.toBool() == true
        val shippingType = optsObj?.get("shippingType", Scopable.OR_NULL)
            ?.takeIf { it !== Undefined && it !== Null }?.toString() ?: "shipping"
        val paymentOptions = PaymentOptions(
            requestPayerName = reqPayerName,
            requestPayerEmail = reqPayerEmail,
            requestPayerPhone = reqPayerPhone,
            requestShipping = reqShipping,
            shippingType = shippingType
        )
        try {
            paymentOptions.validate("payments-webview")
        } catch (e: PaymentsUnsupportedException) {
            throwDomError(e.errorName, e.message ?: "Invalid PaymentOptions.")
        }

        val detailsBin = BinaryValue.ofObject(
            linkedMapOf(
                "id" to BinaryValue.ofString(resolvedId),
                "total" to encodeItemBinary(totalItem),
                "displayItems" to BinaryValue.ofArray(displayItems.map(::encodeItemBinary)),
                "shippingOptions" to BinaryValue.ofArray(shippingOptions.map { opt ->
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "id" to BinaryValue.ofString(opt.id),
                            "label" to BinaryValue.ofString(opt.label),
                            "amount" to encodeAmountBinary(opt.amount),
                            "selected" to BinaryValue.ofBoolean(opt.selected)
                        )
                    )
                })
            )
        )
        val optionsBin = BinaryValue.ofObject(
            linkedMapOf(
                "requestPayerName" to BinaryValue.ofBoolean(reqPayerName),
                "requestPayerEmail" to BinaryValue.ofBoolean(reqPayerEmail),
                "requestPayerPhone" to BinaryValue.ofBoolean(reqPayerPhone),
                "requestShipping" to BinaryValue.ofBoolean(reqShipping),
                "shippingType" to BinaryValue.ofString(shippingType)
            )
        )
        val selectedShipOpt = shippingOptions.lastOrNull { it.selected }?.id
        return ParsedRequestArgs(
            id = resolvedId,
            methodDataPayload = BinaryValue.ofArray(methodVals),
            detailsPayload = detailsBin,
            optionsPayload = optionsBin,
            selectedShippingOption = selectedShipOpt,
            shippingType = shippingType
        )
    }

    private fun parseJsItem(obj: GenericObject): PaymentItem {
        val label = obj.get("label", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
        val amtObj = obj.get("amount", Scopable.OR_NULL) as? GenericObject
            ?: throwDomError("TypeError", "PaymentItem.amount is required.")
        val pending = obj.get("pending", Scopable.OR_NULL)?.toBool() == true
        return PaymentItem(label = label, amount = parseJsAmount(amtObj), pending = pending)
    }

    private fun parseJsAmount(obj: GenericObject): PaymentCurrencyAmount {
        val currency = obj.get("currency", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
        val value = obj.get("value", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
        return PaymentCurrencyAmount(currency = currency, value = value)
    }

    private fun encodeItemBinary(item: PaymentItem): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "label" to BinaryValue.ofString(item.label),
            "amount" to encodeAmountBinary(item.amount),
            "pending" to BinaryValue.ofBoolean(item.pending)
        )
    )

    private fun encodeAmountBinary(amount: PaymentCurrencyAmount): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "currency" to BinaryValue.ofString(amount.currency),
            "value" to BinaryValue.ofString(amount.value)
        )
    )

    private fun jsValueToPlain(value: BaseObject?): Any? {
        if (value == null || value === Undefined || value === Null) return null
        return when (value) {
            is com.nexustools.njs.runtime.JSBoolean.Instance -> value.value
            is com.nexustools.njs.runtime.JSNumber.Instance -> value.value
            is com.nexustools.njs.runtime.JSString.Instance -> value.string
            is AbstractArray<*> -> {
                val len = value.get("length").toInt().coerceAtLeast(0)
                List(len) { idx -> jsValueToPlain(value.get(idx, Scopable.OR_NULL)) }
            }
            is GenericObject -> {
                val map = LinkedHashMap<String, Any?>()
                for (k in value.keys()) {
                    map[k] = jsValueToPlain(value.get(k, Scopable.OR_NULL))
                }
                map
            }
            else -> value.toString()
        }
    }

    private fun plainToJsObject(plain: Any?): BaseObject = when (plain) {
        null -> Undefined
        is Boolean -> jsGlobal.wrap(plain)
        is Number -> jsGlobal.wrap(plain.toDouble())
        is String -> jsGlobal.wrap(plain)
        is List<*> -> GenericArray(jsGlobal, jsGlobal.Array, Array(plain.size) { idx -> plainToJsObject(plain[idx]) })
        is Map<*, *> -> {
            val obj = GenericObject(jsGlobal)
            for ((k, v) in plain) {
                if (k != null) obj.set(k.toString(), plainToJsObject(v))
            }
            obj
        }
        else -> jsGlobal.wrap(plain.toString())
    }

    private fun unwrapOkOrThrow(res: BinaryValue?): BinaryValue {
        if (res == null) {
            throwDomError("NotSupportedError", "Payments host plugin is unavailable.")
        }
        if (res["ok"]?.asBoolean(false) != true) {
            val errName = res["errorName"]?.asString() ?: "AbortError"
            val msg = res["message"]?.asString() ?: "Payment operation failed."
            throwDomError(errName, msg)
        }
        return res["data"] ?: BinaryValue.Null
    }

    private fun rejectedPromise(errorObj: BaseObject): JSPromise.Instance {
        val p = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
        context.scheduler.queueMicrotask {
            p.reject(errorObj)
        }
        return p
    }

    private fun asyncHostPromise(work: () -> BaseObject): JSPromise.Instance {
        val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
        val scheduledEpoch = docEpoch
        pendingAsyncOps++
        context.scheduler.queueMicrotask {
            pendingAsyncOps = (pendingAsyncOps - 1).coerceAtLeast(0)
            if (scheduledEpoch != docEpoch) return@queueMicrotask
            try {
                promise.resolve(work())
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Error) {
                throw err
            } catch (t: Throwable) {
                promise.reject(toJsError(t))
            }
        }
        return promise
    }

    private fun arrayLength(raw: BaseObject): Int = when (raw) {
        is AbstractArray<*> -> raw.get("length").toInt().coerceAtLeast(0)
        else -> raw.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt()?.coerceAtLeast(0) ?: 0
    }

    private fun GenericObject.defineReadOnly(name: String, value: BaseObject) {
        defineProperty(name, fn("get_$name") { _, _ -> value }, jsGlobal.NOOP)
    }

    private fun illegalCtor(ctorName: String, superProto: BaseObject? = null): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            init {
                if (superProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(superProto)
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor")

            override fun construct(vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor")

            override fun name(): String = ctorName
        }

    private fun createDomException(name: String, message: String): BaseObject {
        if (name == "TypeError" || name == "RangeError") {
            return JSError.Instance(
                jsGlobal.String!!,
                jsGlobal.Error,
                jsGlobal.Symbol.iteratorSymbol,
                jsGlobal.Number!!,
                name,
                message,
                "$name: $message"
            )
        }
        val ctor = jsGlobal.get("DOMException", Scopable.OR_NULL) as? BaseFunction
        return ctor?.construct(jsGlobal.wrap(message), jsGlobal.wrap(name))
            ?: JSError.Instance(
                jsGlobal.String!!,
                jsGlobal.Error,
                jsGlobal.Symbol.iteratorSymbol,
                jsGlobal.Number!!,
                name,
                message,
                "$name: $message"
            )
    }

    private fun throwDomError(name: String, message: String): Nothing {
        throw JSError.Thrown(createDomException(name, message))
    }

    private fun toJsError(t: Throwable): BaseObject = when (t) {
        is JSError.Thrown -> t.what
        else -> createDomException("AbortError", t.message ?: (t::class.simpleName ?: "AbortError"))
    }

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }
}
