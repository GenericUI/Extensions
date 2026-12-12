package com.nexustools.genericui.ext.payments.web

internal expect object WebPaymentsInterop {
    fun isSupported(): Boolean

    fun canMakePayment(
        methodDataJson: String,
        detailsJson: String,
        optionsJson: String,
        onResult: (Boolean) -> Unit,
        onError: (String, String) -> Unit
    )

    fun hasEnrolledInstrument(
        methodDataJson: String,
        detailsJson: String,
        optionsJson: String,
        onResult: (Boolean) -> Unit,
        onError: (String, String) -> Unit
    )

    fun show(
        requestId: String,
        methodDataJson: String,
        detailsJson: String,
        optionsJson: String,
        onResult: (String) -> Unit,
        onError: (String, String) -> Unit
    )

    fun complete(
        requestId: String,
        status: String,
        onResult: () -> Unit,
        onError: (String, String) -> Unit
    )

    fun abort(
        requestId: String,
        onResult: () -> Unit,
        onError: (String, String) -> Unit
    )
}
