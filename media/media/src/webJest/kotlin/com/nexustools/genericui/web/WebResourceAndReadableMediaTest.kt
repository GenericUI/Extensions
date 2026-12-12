package com.nexustools.genericui.web

import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.web.WebMediaExtensionProvider
import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.resources.DefaultResourceResolverNativeImpl
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceResolverNativeImpl
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.modules.stream.KNodeStream
import kotlinx.coroutines.delay

private fun makeBox(type: String, payload: ByteArray): ByteArray {
    val total = 8 + payload.size
    val out = ByteArray(total)
    out[0] = ((total ushr 24) and 0xFF).toByte()
    out[1] = ((total ushr 16) and 0xFF).toByte()
    out[2] = ((total ushr 8) and 0xFF).toByte()
    out[3] = (total and 0xFF).toByte()
    for (i in 0 until 4) out[4 + i] = type[i].code.toByte()
    payload.copyInto(out, 8)
    return out
}

@JestSuite
val webResourceAndReadableMediaSuite: JestSuiteNode = jestSuite("WebResourceAndReadableMediaTest") {

    beforeEach {
        MediaExtension.resetProvidersForTest()
        WebMediaExtensionProvider.install()
    }

    afterEach {
        MediaExtension.resetProvidersForTest()
    }

    it("setSourceResource sets hashed asset URL directly without preloading bytes", timeoutMs = 10_000L) {
        val videoRes = ResourceID(
            id = 0x7F070401,
            type = ResourceType.RAW,
            name = "intro_video",
            relativePath = "app/raw/intro_video.mp4"
        )
        val audioRes = ResourceID(
            id = 0x7F070402,
            type = ResourceType.RAW,
            name = "intro_audio",
            relativePath = "app/raw/intro_audio.mp3"
        )
        Resources.activeTable.registerResourceId(videoRes)
        Resources.activeTable.registerResourceId(audioRes)
        val prevFactory = GenericUI.activeFactory
        GenericUI.activeFactory = object : NativeFactory by WebNativeFactory() {
            override fun createResourceResolver(): ResourceResolverNativeImpl =
                object : DefaultResourceResolverNativeImpl() {
                    override fun resolveUrl(resId: ResourceID): String = when (resId.id) {
                        videoRes.id -> "app/raw/intro_video.mp4?sha1=deadbeef"
                        audioRes.id -> "app/raw/intro_audio.mp3?sha1=cafebabe"
                        else -> super.resolveUrl(resId)
                    }
                }
        }
        try {
            val video = WebVideoPlayerImpl()
            val audio = WebAudioPlayerImpl()

            video.setSourceResource(videoRes, MediaSourceOptions(seekOffsetSeconds = 1.5))
            audio.setSourceResource(audioRes, MediaSourceOptions(seekOffsetSeconds = 2.5))

            expect(video.nativeWidget.getAttribute("src")).toEqual("app/raw/intro_video.mp4?sha1=deadbeef")
            expect(audio.audioElement.getAttribute("src")).toEqual("app/raw/intro_audio.mp3?sha1=cafebabe")
            expect(video.getCurrentTimeSeconds()).toEqual(1.5)
            expect(audio.getCurrentTimeSeconds()).toEqual(2.5)
            expect(video.isMediaReady()).toBe(true)
            expect(audio.isMediaReady()).toBe(true)

            video.dispose()
            audio.dispose()
        } finally {
            GenericUI.activeFactory = prevFactory
        }
    }

    it("WebReadableMediaSession sniffs fragmented vs non-fragmented MP4 and container MIME types", timeoutMs = 10_000L) {
        val ftyp = makeBox("ftyp", byteArrayOf('i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte()))
        val mvhd = makeBox("mvhd", ByteArray(16))
        val mvex = makeBox("mvex", ByteArray(8))
        val fragmentedMoov = makeBox("moov", mvhd + mvex)
        val nonFragmentedMoov = makeBox("moov", mvhd)
        val mdatBeforeMoov = makeBox("mdat", ByteArray(32))

        val fragmentedMp4 = ftyp + fragmentedMoov
        val progressiveMp4 = ftyp + nonFragmentedMoov
        val tailMoovMp4 = ftyp + mdatBeforeMoov

        expect(WebReadableMediaSession.classifyMp4Container(fragmentedMp4)).toEqual(WebMp4Fragmentation.FRAGMENTED)
        expect(WebReadableMediaSession.isMseEligible("video/mp4", fragmentedMp4)).toBe(true)

        expect(WebReadableMediaSession.classifyMp4Container(progressiveMp4)).toEqual(WebMp4Fragmentation.NON_FRAGMENTED)
        expect(WebReadableMediaSession.isMseEligible("video/mp4", progressiveMp4)).toBe(false)

        expect(WebReadableMediaSession.classifyMp4Container(tailMoovMp4)).toEqual(WebMp4Fragmentation.NON_FRAGMENTED)
        expect(WebReadableMediaSession.isMseEligible("video/mp4", tailMoovMp4)).toBe(false)

        expect(WebReadableMediaSession.isMseEligible("video/webm", byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()))).toBe(true)
        expect(WebReadableMediaSession.isMseEligible("audio/mpeg", byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 4))).toBe(true)

        expect(WebReadableMediaSession.inferMimeTypeFromBytes(fragmentedMp4, isAudioElement = false)).toEqual("video/mp4")
        expect(WebReadableMediaSession.inferMimeTypeFromBytes(byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()), isAudioElement = true)).toEqual("audio/webm")
        expect(WebReadableMediaSession.inferMimeTypeFromBytes("OggS1234".encodeToByteArray(), isAudioElement = true)).toEqual("audio/ogg")
    }

    it("WebVideoPlayerImpl and WebAudioPlayerImpl stream KNodeReadable and clean up on setSource/dispose", timeoutMs = 10_000L) {
        val ftyp = makeBox("ftyp", byteArrayOf('i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte()))
        val mp4Payload = ftyp + makeBox("moov", makeBox("mvhd", ByteArray(16)))
        val mp3Payload = byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0, 0, 0, 0, 0)

        val video = WebVideoPlayerImpl()
        val audio = WebAudioPlayerImpl()

        val videoStream = KNodeStream.readableFromBytes(mp4Payload)
        val audioStream = KNodeStream.readableFromBytes(mp3Payload)

        video.setSourceReadable(videoStream, mimeType = "video/mp4", contentLength = mp4Payload.size.toLong())
        audio.setSourceReadable(audioStream, mimeType = "audio/mpeg", contentLength = mp3Payload.size.toLong())

        var tries = 0
        while ((video.nativeWidget.getAttribute("src").isNullOrBlank() || audio.audioElement.getAttribute("src").isNullOrBlank()) && tries < 40) {
            delay(15L)
            tries++
        }

        expect(video.nativeWidget.getAttribute("src")).toBeNotNull()
        expect(audio.audioElement.getAttribute("src")).toBeNotNull()
        expect(video.nativeWidget.getAttribute("data-stream-tier")).toEqual("blob")
        expect(audio.audioElement.getAttribute("data-stream-tier")).toEqual("blob")

        // Subsequent setSource clears active stream tier and revokes cleanly
        video.setSource("https://example.com/next.mp4")
        expect(video.nativeWidget.getAttribute("src")).toEqual("https://example.com/next.mp4")
        expect(video.nativeWidget.getAttribute("data-stream-tier")).toBeNull()

        video.dispose()
        audio.dispose()
        expect(video.nativeWidget.getAttribute("src")).toBeNull()
        expect(audio.audioElement.getAttribute("src")).toBeNull()
    }
}
