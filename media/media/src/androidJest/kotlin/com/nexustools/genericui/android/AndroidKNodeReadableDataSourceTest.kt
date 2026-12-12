package com.nexustools.genericui.android

import android.content.Context
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.resources.DefaultResourceResolverNativeImpl
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceResolverNativeImpl
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.buffer.KNodeByteOrder
import com.nexustools.knode.io.KNodeDisposable
import com.nexustools.knode.io.KNodeReadable
import com.nexustools.knode.io.KNodeWritable
import com.nexustools.genericui.tests.android.AndroidHostTestKit
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.promise.KNodePromise
import java.io.ByteArrayOutputStream

private class AndroidFakeReadable : KNodeReadable {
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
    override var byteOrder: KNodeByteOrder = KNodeByteOrder.BIG_ENDIAN
    override var isDisposed: Boolean = false

    fun pushChunk(bytes: ByteArray) {
        val buf = KNodeBuffer.wrap(bytes)
        for (l in dataListeners.toList()) l(buf)
    }

    fun finish() {
        for (l in endListeners.toList()) l()
    }

    override fun read(maxBytes: Int): KNodePromise<KNodeBuffer?> = KNodePromise.resolve(null)
    override fun readAll(): KNodePromise<KNodeBuffer> = KNodePromise.resolve(KNodeBuffer.alloc(0))
    override fun pause(): KNodeReadable { pauseCount++; return this }
    override fun resume(): KNodeReadable { resumeCount++; return this }
    override fun unshift(buffer: KNodeBuffer) {}
    override fun pipe(destination: KNodeWritable, endDestination: Boolean): KNodePromise<Long> = KNodePromise.resolve(0L)

    override fun onData(listener: (KNodeBuffer) -> Unit): KNodeDisposable {
        dataListeners.add(listener)
        return object : KNodeDisposable {
            override var isDisposed: Boolean = false
            override fun dispose() { isDisposed = true; dataListeners.remove(listener) }
        }
    }

    override fun onEnd(listener: () -> Unit): KNodeDisposable {
        endListeners.add(listener)
        return object : KNodeDisposable {
            override var isDisposed: Boolean = false
            override fun dispose() { isDisposed = true; endListeners.remove(listener) }
        }
    }

    override fun onError(listener: (Throwable) -> Unit): KNodeDisposable {
        errorListeners.add(listener)
        return object : KNodeDisposable {
            override var isDisposed: Boolean = false
            override fun dispose() { isDisposed = true; errorListeners.remove(listener) }
        }
    }

    override fun onClose(listener: () -> Unit): KNodeDisposable {
        closeListeners.add(listener)
        return object : KNodeDisposable {
            override var isDisposed: Boolean = false
            override fun dispose() { isDisposed = true; closeListeners.remove(listener) }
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

private val mediaAndroidHostSystemStylesInitialized: Boolean = run {
    com.nexustools.genericui.system.style.SystemPrecompiledStyleRegistry.ensureInitialized()
    com.nexustools.genericui.core.AbstractComponent.systemCssAnimationHook = null
    true
}

@JestSuite
val androidKNodeReadableDataSourceSuite: JestSuiteNode = run {
    check(mediaAndroidHostSystemStylesInitialized)
    jestSuite("AndroidKNodeReadableDataSourceTest") {
        lateinit var app: Context

        beforeEach {
            MediaExtension.resetProvidersForTest()
            AndroidMediaProvider.install()
            app = AndroidHostTestKit.application()
            AndroidViewHandle.activeContext = app
        }

        afterEach {
            AndroidViewHandle.activeContext = null
            MediaExtension.resetProvidersForTest()
        }

        it("KNodeReadableDataSource supports offset-0 sniff buffer reopen and pause/resume backpressure") {
            val readable = AndroidFakeReadable()
            val ds = KNodeReadableDataSource(
                readable = readable,
                mimeType = "video/mp4",
                contentLength = 2048L,
                queueCapacityBytes = 1024,
                sniffBufferCapacity = 512
            )

            val len1 = ds.open(DataSpec(ds.sourceUri, 0L, C.LENGTH_UNSET.toLong()))
            expect(len1).toEqual(2048L)
            expect(readable.resumeCount).toEqual(1)

            val part1 = ByteArray(600) { (it and 0xFF).toByte() }
            val part2 = ByteArray(700) { ((it + 33) and 0xFF).toByte() }
            val part3 = ByteArray(748) { ((it + 99) and 0xFF).toByte() }
            readable.pushChunk(part1)
            readable.pushChunk(part2) // 1300 >= 1024 -> pause()
            expect(readable.pauseCount).toEqual(1)
            readable.pushChunk(part3)
            readable.finish()

            // Extractor sniff reads first 256 bytes, then closes and reopens at offset 0
            val sniffOut = ByteArray(256)
            val sniffRead = ds.read(sniffOut, 0, sniffOut.size)
            expect(sniffRead).toEqual(256)
            expect(sniffOut.toList()).toEqual(part1.copyOfRange(0, 256).toList())
            ds.close()
            expect(readable.closed).toBe(false) // DataSource.close() must NOT kill stream

            // Reopen at offset 0 serves sniff buffer + remaining queued chunks seamlessly
            ds.open(DataSpec(ds.sourceUri, 0L, C.LENGTH_UNSET.toLong()))
            val fullOut = ByteArrayOutputStream()
            val tmp = ByteArray(512)
            while (true) {
                val n = ds.read(tmp, 0, tmp.size)
                if (n == C.RESULT_END_OF_INPUT) break
                fullOut.write(tmp, 0, n)
            }
            val expected = part1 + part2 + part3
            expect(fullOut.toByteArray().toList()).toEqual(expected.toList())
            expect(readable.resumeCount >= 2).toBe(true)

            ds.close()
            ds.releaseStream()
            expect(readable.closed).toBe(true)
        }

        it("AndroidVideoPlayerImpl and AndroidAudioPlayerImpl accept ResourceID and KNodeReadable") {
            val resId = ResourceID(
                id = 0x7F070301,
                type = ResourceType.RAW,
                name = "android_clip",
                relativePath = "app/raw/android_clip.mp4"
            )
            Resources.activeTable.registerResourceId(resId)
            val prevFactory = GenericUI.activeFactory
            val androidResUrl = "android.resource://${app.packageName}/2131034112"
            GenericUI.activeFactory = object : NativeFactory by AndroidNativeFactory(app) {
                override fun createResourceResolver(): ResourceResolverNativeImpl =
                    object : DefaultResourceResolverNativeImpl() {
                        override fun resolveUrl(rId: ResourceID): String =
                            if (rId.id == resId.id) androidResUrl else super.resolveUrl(rId)
                    }
            }
            try {
                val video = AndroidVideoPlayerImpl()
                val audio = AndroidAudioPlayerImpl()

                video.setSourceResource(resId, MediaSourceOptions(durationOverrideSeconds = 12.0))
                audio.setSourceResource(resId, MediaSourceOptions(durationOverrideSeconds = 12.0))
                expect(video.getDurationSeconds()).toEqual(12.0)
                expect(audio.getDurationSeconds()).toEqual(12.0)

                val stream1 = AndroidFakeReadable()
                val stream2 = AndroidFakeReadable()
                video.setSourceReadable(stream1, mimeType = "video/mp4", contentLength = 1024L)
                audio.setSourceReadable(stream2, mimeType = "audio/mpeg", contentLength = 1024L)

                video.dispose()
                audio.dispose()
                expect(stream1.closed).toBe(true)
                expect(stream2.closed).toBe(true)
            } finally {
                GenericUI.activeFactory = prevFactory
            }
        }
    }
}
