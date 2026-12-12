package com.nexustools.genericui.ext.xr

/**
 * Provider-created session descriptor returned by [XrProvider.requestSession].
 */
data class XrProviderSession(
    val sessionId: String,
    val mode: XrSessionMode,
    val environmentBlendMode: XrEnvironmentBlendMode = XrEnvironmentBlendMode.OPAQUE,
    val visibilityState: XrVisibilityState = XrVisibilityState.VISIBLE,
    val enabledFeatures: Set<String> = emptySet(),
    val supportedReferenceSpaces: Set<XrReferenceSpaceType> = setOf(
        XrReferenceSpaceType.VIEWER,
        XrReferenceSpaceType.LOCAL
    ),
    val boundsGeometry: List<XrPoint> = emptyList()
)
