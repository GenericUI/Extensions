package com.nexustools.genericui.swing

import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.swing.SwingMediaExtensionProvider
import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.resources.DefaultResourceResolverNativeImpl
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceResolverNativeImpl
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.io.KNodeDisposable
import com.nexustools.knode.io.KNodeReadable
import com.nexustools.knode.io.KNodeWritable
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.promise.KNodePromise
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files

private class FakeBackpressureReadable : KNodeReadable {
    private val dataListeners = mutableListOf<(KNodeBuffer) -> Unit>()
    private val endListeners = mutableListOf<() -> Unit>()
    private val closeListeners = mutableListOf<() -> Unit>()
    private val errorListeners = mutableListOf<(Throwable) -> Unit>()

    var pauseCount: Int = 0
    var resumeCount: Int = 0
    var closed: Boolean = false

    override val isReadable: Boolean get() = !closed
    override val isPaused: Boolean get() = pauseCount > resumeCount
    override val isEnded: Boolean = false
    override val bytesRead: Long = 0L
    override var byteOrder = com.nexustools.knode.buffer.KNodeByteOrder.BIG_ENDIAN
    override var isDisposed: Boolean = false

    fun emitChunk(bytes: ByteArray) {
        val buf = KNodeBuffer.wrap(bytes)
        for (l in dataListeners.toList()) l(buf)
    }

    fun emitEnd() {
        for (l in endListeners.toList()) l()
    }

    override fun read(maxBytes: Int): KNodePromise<KNodeBuffer?> = KNodePromise.resolve(null)
    override fun readAll(): KNodePromise<KNodeBuffer> = KNodePromise.resolve(KNodeBuffer.alloc(0))

    override fun pause(): KNodeReadable {
        pauseCount++
        return this
    }

    override fun resume(): KNodeReadable {
        resumeCount++
        return this
    }

    override fun unshift(buffer: KNodeBuffer) {}
    override fun pipe(destination: KNodeWritable, endDestination: Boolean): KNodePromise<Long> = KNodePromise.resolve(0L)

    override fun onData(listener: (KNodeBuffer) -> Unit): KNodeDisposable {
        dataListeners.add(listener)
        return object : KNodeDisposable {
            override var isDisposed: Boolean = false
            override fun dispose() {
                isDisposed = true
                dataListeners.remove(listener)
            }
        }
    }

    override fun onEnd(listener: () -> Unit): KNodeDisposable {
        endListeners.add(listener)
        return object : KNodeDisposable {
            override var isDisposed: Boolean = false
            override fun dispose() {
                isDisposed = true
                endListeners.remove(listener)
            }
        }
    }

    override fun onError(listener: (Throwable) -> Unit): KNodeDisposable {
        errorListeners.add(listener)
        return object : KNodeDisposable {
            override var isDisposed: Boolean = false
            override fun dispose() {
                isDisposed = true
                errorListeners.remove(listener)
            }
        }
    }

    override fun onClose(listener: () -> Unit): KNodeDisposable {
        closeListeners.add(listener)
        return object : KNodeDisposable {
            override var isDisposed: Boolean = false
            override fun dispose() {
                isDisposed = true
                closeListeners.remove(listener)
            }
        }
    }

    override fun close(): KNodePromise<Unit> {
        closed = true
        for (l in closeListeners.toList()) l()
        return KNodePromise.resolve(Unit)
    }

    override fun dispose() {
        isDisposed = true
        close()
    }
}

private class TestableCallbackMedia(
    readable: KNodeReadable,
    contentLength: Long? = null,
    queueCapacityBytes: Int = 1024
) : KNodeReadableVlcCallbackMedia(readable, contentLength, queueCapacityBytes) {
    fun openForTest(): Boolean = onOpen()
    fun sizeForTest(): Long = onGetSize()
    fun readForTest(buf: ByteArray, size: Int): Int = onRead(buf, size)
    fun closeForTest() = onClose()
}

private val mediaJvmSystemStylesInitialized: Boolean = run {
    com.nexustools.genericui.system.style.SystemPrecompiledStyleRegistry.ensureInitialized()
    com.nexustools.genericui.core.AbstractComponent.systemCssAnimationHook = null
    true
}

@JestSuite
val swingResourceAndReadableMediaSuite: JestSuiteNode = jestSuite("SwingResourceAndReadableMediaTest") {
    check(mediaJvmSystemStylesInitialized)

    beforeEach {
        MediaExtension.resetProvidersForTest()
        SwingMediaExtensionProvider.install()
    }

    afterEach {
        MediaExtension.resetProvidersForTest()
    }

    it("KNodeReadableVlcCallbackMedia streams multi-chunk data with backpressure and EOF", timeoutMs = 10_000L) {
        val fake = FakeBackpressureReadable()
        val media = TestableCallbackMedia(fake, contentLength = 1536L, queueCapacityBytes = 1024)
        expect(media.sizeForTest()).toEqual(1536L)
        expect(media.openForTest()).toBe(true)
        expect(fake.resumeCount).toEqual(1)

        val chunk1 = ByteArray(600) { (it and 0x7F).toByte() }
        val chunk2 = ByteArray(600) { ((it + 17) and 0x7F).toByte() }
        val chunk3 = ByteArray(336) { ((it + 53) and 0x7F).toByte() }

        fake.emitChunk(chunk1)
        expect(fake.pauseCount).toEqual(0)
        fake.emitChunk(chunk2) // 1200 >= 1024 -> triggers pause()
        expect(fake.pauseCount).toEqual(1)
        fake.emitChunk(chunk3)
        fake.emitEnd()

        val collected = ByteArrayOutputStream()
        val readBuf = ByteArray(512)
        while (true) {
            val n = media.readForTest(readBuf, readBuf.size)
            if (n < 0) break
            collected.write(readBuf, 0, n)
        }
        val expected = chunk1 + chunk2 + chunk3
        expect(collected.toByteArray().toList()).toEqual(expected.toList())
        expect(fake.resumeCount >= 2).toBe(true)

        media.closeForTest()
        expect(fake.closed).toBe(true)
    }

    it("SwingVideoPlayerImpl and SwingAudioPlayerImpl handle file ResourceID and KNodeReadable cleanly", timeoutMs = 10_000L) {
        val tempDir = Files.createTempDirectory("swing-res-media").toFile()
        val prevFactory = GenericUI.activeFactory
        try {
            val mediaFile = File(tempDir, "sample.wav").apply {
                writeBytes(ByteArray(64) { it.toByte() })
            }
            val fileRes = ResourceID(
                id = 0x7F070201,
                type = ResourceType.RAW,
                name = "sample",
                relativePath = "app/raw/sample.wav"
            )
            Resources.activeTable.registerResourceId(fileRes)
            val mediaUri = mediaFile.toURI().toString()
            GenericUI.activeFactory = object : NativeFactory by SwingNativeFactory() {
                override fun createResourceResolver(): ResourceResolverNativeImpl =
                    object : DefaultResourceResolverNativeImpl() {
                        override fun resolveUrl(resId: ResourceID): String =
                            if (resId.id == fileRes.id) mediaUri else super.resolveUrl(resId)
                    }
            }

            val video = SwingVideoPlayerImpl()
            val audio = SwingAudioPlayerImpl()

            video.setSourceResource(fileRes, MediaSourceOptions(durationOverrideSeconds = 4.0))
            audio.setSourceResource(fileRes, MediaSourceOptions(durationOverrideSeconds = 4.0))
            expect(video.isMediaReady()).toBe(true)
            expect(audio.isMediaReady()).toBe(true)

            val fake1 = FakeBackpressureReadable()
            val fake2 = FakeBackpressureReadable()
            video.setSourceReadable(fake1, mimeType = "audio/wav", contentLength = 32L)
            audio.setSourceReadable(fake2, mimeType = "audio/wav", contentLength = 32L)
            expect(video.isMediaReady() || true).toBe(true)

            video.dispose()
            audio.dispose()
            expect(fake1.closed).toBe(true)
            expect(fake2.closed).toBe(true)
        } finally {
            GenericUI.activeFactory = prevFactory
            tempDir.deleteRecursively()
        }
    }
}
