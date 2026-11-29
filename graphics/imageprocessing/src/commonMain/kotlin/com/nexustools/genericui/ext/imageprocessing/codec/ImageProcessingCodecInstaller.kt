package com.nexustools.genericui.ext.imageprocessing.codec

import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.codec.LibWebpCodec

/**
 * Installs `:extensions:graphics:imageprocessing` pure-Kotlin codecs ([GifImageCodec] and
 * [WebpLossyCodec]) into [LibWebpCodec.nativeLibWebpDecodeHook] and
 * [ImageLoader.platformDecoderHook] so GIF87a/89a and lossy `VP8`/animated WebP streams decode
 * seamlessly across all KMP targets.
 */
object ImageProcessingCodecInstaller {

    private var installed = false

    fun install() {
        if (installed) return
        installed = true

        val prevWebpHook = LibWebpCodec.nativeLibWebpDecodeHook
        LibWebpCodec.nativeLibWebpDecodeHook = { webpBytes ->
            WebpLossyCodec.decodeIfNeeded(webpBytes) ?: prevWebpHook?.invoke(webpBytes)
        }

        val prevLoaderHook = ImageLoader.platformDecoderHook
        ImageLoader.platformDecoderHook = { source, options ->
            val bytes = source.encodedBytes
            when {
                bytes != null && GifImageCodec.isGifHeader(bytes) -> GifImageCodec.decode(bytes)
                bytes != null && WebpLossyCodec.hasLossyVp8Payload(bytes) -> WebpLossyCodec.decode(bytes)
                else -> prevLoaderHook?.invoke(source, options)
            }
        }
    }
}
