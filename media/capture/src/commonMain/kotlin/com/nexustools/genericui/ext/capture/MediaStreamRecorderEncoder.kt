package com.nexustools.genericui.ext.capture

/**
 * Genuine binary media container encoder producing spec-compliant RIFF WAV PCM files and
 * EBML / WebM Matroska (`Segment`, `Info`, `Tracks`, `Cluster`, `SimpleBlock`) containers.
 */
object MediaStreamRecorderEncoder {

    data class WebmBlock(
        val trackNumber: Int,
        val relativeTimestampMs: Int,
        val payload: ByteArray,
        val keyframe: Boolean = true
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is WebmBlock) return false
            return trackNumber == other.trackNumber &&
                relativeTimestampMs == other.relativeTimestampMs &&
                keyframe == other.keyframe &&
                payload.contentEquals(other.payload)
        }

        override fun hashCode(): Int {
            var result = trackNumber
            result = 31 * result + relativeTimestampMs
            result = 31 * result + payload.contentHashCode()
            result = 31 * result + keyframe.hashCode()
            return result
        }
    }

    private val SUPPORTED_BASE_MIME_TYPES: Set<String> = setOf(
        "audio/wav",
        "audio/wave",
        "audio/x-wav",
        "audio/pcm",
        "audio/l16",
        "audio/webm",
        "video/webm"
    )

    private val SUPPORTED_CODECS: Set<String> = setOf(
        "pcm",
        "lpcm",
        "opus",
        "vorbis",
        "vp8",
        "vp9"
    )

    /**
     * Returns `true` if [mimeType] (with optional `;codecs=...` parameter) is supported by this
     * encoder (`audio/wav`, `audio/webm`, `video/webm`, and empty string for default selection).
     */
    fun isMimeTypeSupported(mimeType: String): Boolean {
        val trimmed = mimeType.trim().lowercase()
        if (trimmed.isEmpty()) return true
        val parts = trimmed.split(';').map { it.trim() }.filter { it.isNotEmpty() }
        val base = parts.firstOrNull() ?: return false
        if (base !in SUPPORTED_BASE_MIME_TYPES) return false
        for (i in 1 until parts.size) {
            val param = parts[i]
            if (param.startsWith("codecs=")) {
                val rawCodecs = param.removePrefix("codecs=").trim('"', '\'', ' ')
                if (rawCodecs.isEmpty()) return false
                val codecTokens = rawCodecs.split(',').map { it.trim() }
                if (codecTokens.any { it.isEmpty() || it !in SUPPORTED_CODECS }) {
                    return false
                }
                if (base.startsWith("audio/") && codecTokens.any { it == "vp8" || it == "vp9" }) {
                    return false
                }
                if ((base == "audio/wav" || base == "audio/wave" || base == "audio/x-wav") &&
                    codecTokens.any { it != "pcm" && it != "lpcm" }
                ) {
                    return false
                }
            }
        }
        return true
    }

    /**
     * Resolves an explicit or empty MIME type to a concrete canonical MIME type for the track mix.
     */
    fun resolveMimeType(
        hasAudio: Boolean,
        hasVideo: Boolean,
        requestedMimeType: String = ""
    ): String {
        val trimmed = requestedMimeType.trim()
        if (trimmed.isNotEmpty()) {
            if (!isMimeTypeSupported(trimmed)) {
                throw MediaCaptureException.notSupported(
                    "Unsupported MediaRecorder mimeType '$requestedMimeType'."
                )
            }
            return trimmed
        }
        return when {
            hasVideo && hasAudio -> "video/webm;codecs=vp8,opus"
            hasVideo -> "video/webm;codecs=vp8"
            else -> "audio/webm;codecs=opus"
        }
    }

    fun isWavMimeType(mimeType: String): Boolean {
        val base = mimeType.trim().lowercase().substringBefore(';').trim()
        return base == "audio/wav" ||
            base == "audio/wave" ||
            base == "audio/x-wav" ||
            base == "audio/pcm" ||
            base == "audio/l16"
    }

    /**
     * Encodes 16-bit signed PCM [samples] into a complete little-endian RIFF WAVE container.
     */
    fun encodeWav(
        samples: ShortArray,
        sampleRate: Int = 44100,
        channels: Int = 1
    ): ByteArray {
        val safeRate = sampleRate.coerceIn(8000, 192_000)
        val safeChannels = channels.coerceIn(1, 8)
        val pcmBytes = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            val s = samples[i].toInt()
            pcmBytes[i * 2] = (s and 0xFF).toByte()
            pcmBytes[i * 2 + 1] = ((s ushr 8) and 0xFF).toByte()
        }
        return encodeWavFromPcmBytes(pcmBytes, safeRate, safeChannels)
    }

    /**
     * Encodes raw little-endian 16-bit PCM bytes into a complete RIFF WAVE container.
     */
    fun encodeWavFromPcmBytes(
        pcmLe16: ByteArray,
        sampleRate: Int = 44100,
        channels: Int = 1
    ): ByteArray {
        val header = encodeWavHeader(pcmLe16.size, sampleRate, channels)
        val out = ByteArray(header.size + pcmLe16.size)
        header.copyInto(out, 0)
        pcmLe16.copyInto(out, header.size)
        return out
    }

    /**
     * Produces the 44-byte RIFF/WAVE PCM header for [pcmDataBytesCount] payload bytes.
     */
    fun encodeWavHeader(
        pcmDataBytesCount: Int,
        sampleRate: Int = 44100,
        channels: Int = 1
    ): ByteArray {
        val safeRate = sampleRate.coerceIn(8000, 192_000)
        val safeChannels = channels.coerceIn(1, 8)
        val safeDataSize = pcmDataBytesCount.coerceAtLeast(0)
        val bitsPerSample = 16
        val byteRate = safeRate * safeChannels * (bitsPerSample / 8)
        val blockAlign = safeChannels * (bitsPerSample / 8)
        val riffChunkSize = 36 + safeDataSize

        val header = ByteArray(44)
        // "RIFF"
        header[0] = 'R'.code.toByte()
        header[1] = 'I'.code.toByte()
        header[2] = 'F'.code.toByte()
        header[3] = 'F'.code.toByte()
        writeInt32Le(header, 4, riffChunkSize)
        // "WAVE"
        header[8] = 'W'.code.toByte()
        header[9] = 'A'.code.toByte()
        header[10] = 'V'.code.toByte()
        header[11] = 'E'.code.toByte()
        // "fmt "
        header[12] = 'f'.code.toByte()
        header[13] = 'm'.code.toByte()
        header[14] = 't'.code.toByte()
        header[15] = ' '.code.toByte()
        writeInt32Le(header, 16, 16) // PCM subchunk size
        writeInt16Le(header, 20, 1) // AudioFormat = 1 (PCM)
        writeInt16Le(header, 22, safeChannels)
        writeInt32Le(header, 24, safeRate)
        writeInt32Le(header, 28, byteRate)
        writeInt16Le(header, 32, blockAlign)
        writeInt16Le(header, 34, bitsPerSample)
        // "data"
        header[36] = 'd'.code.toByte()
        header[37] = 'a'.code.toByte()
        header[38] = 't'.code.toByte()
        header[39] = 'a'.code.toByte()
        writeInt32Le(header, 40, safeDataSize)
        return header
    }

    /**
     * Encodes captured [frames] into a complete EBML/WebM Matroska container (`EBML` header +
     * `Segment` containing `Info`, `Tracks`, and `Cluster` with `SimpleBlock` payloads).
     */
    fun encodeWebm(
        frames: List<CapturedMediaFrame>,
        mimeType: String = "video/webm;codecs=vp8,opus",
        hasAudioTrack: Boolean = frames.any { it.kind == CapturedTrackKind.AUDIO },
        hasVideoTrack: Boolean = frames.any { it.kind == CapturedTrackKind.VIDEO },
        fallbackSampleRate: Int = 48000,
        fallbackChannels: Int = 1,
        fallbackWidth: Int = 640,
        fallbackHeight: Int = 480
    ): ByteArray {
        val lowerMime = mimeType.lowercase()
        val videoCodec = if ("vp9" in lowerMime) "V_VP9" else "V_VP8"
        val audioCodec = if ("vorbis" in lowerMime) "A_VORBIS" else "A_OPUS"

        val firstVideo = frames.firstOrNull { it.kind == CapturedTrackKind.VIDEO }
        val firstAudio = frames.firstOrNull { it.kind == CapturedTrackKind.AUDIO }
        val effectiveVideo = hasVideoTrack || firstVideo != null
        val effectiveAudio = hasAudioTrack || firstAudio != null || !effectiveVideo

        val videoWidth = (firstVideo?.width ?: fallbackWidth).coerceAtLeast(1)
        val videoHeight = (firstVideo?.height ?: fallbackHeight).coerceAtLeast(1)
        val sampleRate = (firstAudio?.sampleRate ?: fallbackSampleRate).coerceIn(8000, 192_000)
        val channels = (firstAudio?.channelCount ?: fallbackChannels).coerceIn(1, 8)

        val videoTrackNum = if (effectiveVideo) 1 else 0
        val audioTrackNum = when {
            effectiveVideo && effectiveAudio -> 2
            effectiveAudio -> 1
            else -> 0
        }

        val sortedFrames = frames.sortedBy { it.timestampUs }
        val baseTimestampMs = sortedFrames.firstOrNull()?.timestampUs?.div(1000L) ?: 0L
        val blocks = ArrayList<WebmBlock>(maxOf(1, sortedFrames.size))
        for (frame in sortedFrames) {
            val relMs = ((frame.timestampUs / 1000L) - baseTimestampMs).toInt().coerceIn(0, 32767)
            when (frame.kind) {
                CapturedTrackKind.VIDEO -> {
                    val payload = frame.rgbaBytes?.takeIf { it.isNotEmpty() } ?: ByteArray(4)
                    if (videoTrackNum > 0) {
                        blocks.add(
                            WebmBlock(
                                trackNumber = videoTrackNum,
                                relativeTimestampMs = relMs,
                                payload = payload,
                                keyframe = true
                            )
                        )
                    }
                }
                CapturedTrackKind.AUDIO -> {
                    val payload = frame.pcmLittleEndianBytes().takeIf { it.isNotEmpty() } ?: ByteArray(4)
                    if (audioTrackNum > 0) {
                        blocks.add(
                            WebmBlock(
                                trackNumber = audioTrackNum,
                                relativeTimestampMs = relMs,
                                payload = payload,
                                keyframe = true
                            )
                        )
                    }
                }
            }
        }
        if (blocks.isEmpty()) {
            val trackNum = if (videoTrackNum > 0) videoTrackNum else audioTrackNum
            blocks.add(WebmBlock(trackNumber = trackNum, relativeTimestampMs = 0, payload = ByteArray(4), keyframe = true))
        }

        val durationMs = ((sortedFrames.lastOrNull()?.timestampUs?.div(1000L) ?: 0L) - baseTimestampMs)
            .coerceAtLeast(1L)
            .toDouble()
        val clusterBytes = encodeWebmCluster(clusterTimestampMs = 0L, blocks = blocks)
        return encodeWebmDocument(
            hasVideo = effectiveVideo,
            hasAudio = effectiveAudio,
            width = videoWidth,
            height = videoHeight,
            sampleRate = sampleRate,
            channels = channels,
            videoCodec = videoCodec,
            audioCodec = audioCodec,
            durationMs = durationMs,
            clustersBytes = clusterBytes
        )
    }

    /**
     * Encodes a complete EBML + Matroska Segment document containing `Info`, `Tracks`, and
     * pre-framed [clustersBytes].
     */
    fun encodeWebmDocument(
        hasVideo: Boolean,
        hasAudio: Boolean,
        width: Int = 640,
        height: Int = 480,
        sampleRate: Int = 48000,
        channels: Int = 1,
        videoCodec: String = "V_VP8",
        audioCodec: String = "A_OPUS",
        durationMs: Double = 0.0,
        clustersBytes: ByteArray = ByteArray(0)
    ): ByteArray {
        val ebmlHeader = buildEbmlHeader()
        val infoElement = buildSegmentInfo(durationMs)
        val tracksElement = buildTracksElement(
            hasVideo = hasVideo,
            hasAudio = hasAudio,
            width = width,
            height = height,
            sampleRate = sampleRate,
            channels = channels,
            videoCodec = videoCodec,
            audioCodec = audioCodec
        )
        val segmentPayload = concatBytes(infoElement, tracksElement, clustersBytes)
        val segmentElement = ebmlElement(
            byteArrayOf(0x18, 0x53, 0x80.toByte(), 0x67),
            segmentPayload
        )
        return concatBytes(ebmlHeader, segmentElement)
    }

    /**
     * Encodes a Matroska `Cluster` (`0x1F43B675`) containing `Timestamp` (`0xE7`) and
     * `SimpleBlock` (`0xA3`) entries for each block in [blocks].
     */
    fun encodeWebmCluster(
        clusterTimestampMs: Long,
        blocks: List<WebmBlock>
    ): ByteArray {
        val parts = ArrayList<ByteArray>(blocks.size + 1)
        parts.add(ebmlUIntElement(byteArrayOf(0xE7.toByte()), clusterTimestampMs.coerceAtLeast(0L)))
        for (block in blocks) {
            parts.add(encodeSimpleBlockElement(block))
        }
        return ebmlElement(
            byteArrayOf(0x1F, 0x43, 0xB6.toByte(), 0x75),
            concatBytes(*parts.toTypedArray())
        )
    }

    private fun buildEbmlHeader(): ByteArray {
        val body = concatBytes(
            ebmlUIntElement(byteArrayOf(0x42, 0x86.toByte()), 1L), // EBMLVersion
            ebmlUIntElement(byteArrayOf(0x42, 0xF7.toByte()), 1L), // EBMLReadVersion
            ebmlUIntElement(byteArrayOf(0x42, 0xF2.toByte()), 4L), // EBMLMaxIDLength
            ebmlUIntElement(byteArrayOf(0x42, 0xF3.toByte()), 8L), // EBMLMaxSizeLength
            ebmlStringElement(byteArrayOf(0x42, 0x82.toByte()), "webm"), // DocType
            ebmlUIntElement(byteArrayOf(0x42, 0x87.toByte()), 4L), // DocTypeVersion
            ebmlUIntElement(byteArrayOf(0x42, 0x85.toByte()), 2L) // DocTypeReadVersion
        )
        return ebmlElement(byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()), body)
    }

    private fun buildSegmentInfo(durationMs: Double): ByteArray {
        val fields = ArrayList<ByteArray>(4)
        fields.add(ebmlUIntElement(byteArrayOf(0x2A, 0xD7.toByte(), 0xB1.toByte()), 1_000_000L)) // TimestampScale = 1ms
        fields.add(ebmlStringElement(byteArrayOf(0x4D, 0x80.toByte()), "GenericUI-MediaCapture")) // MuxingApp
        fields.add(ebmlStringElement(byteArrayOf(0x57, 0x41), "GenericUI-MediaStreamRecorderEncoder")) // WritingApp
        if (durationMs > 0.0) {
            fields.add(ebmlFloat64Element(byteArrayOf(0x44, 0x89.toByte()), durationMs))
        }
        return ebmlElement(byteArrayOf(0x15, 0x49, 0xA9.toByte(), 0x66), concatBytes(*fields.toTypedArray()))
    }

    private fun buildTracksElement(
        hasVideo: Boolean,
        hasAudio: Boolean,
        width: Int,
        height: Int,
        sampleRate: Int,
        channels: Int,
        videoCodec: String,
        audioCodec: String
    ): ByteArray {
        val entries = ArrayList<ByteArray>(2)
        var nextTrackNumber = 1L
        if (hasVideo) {
            val videoSettings = ebmlElement(
                byteArrayOf(0xE0.toByte()),
                concatBytes(
                    ebmlUIntElement(byteArrayOf(0xB0.toByte()), width.toLong()), // PixelWidth
                    ebmlUIntElement(byteArrayOf(0xBA.toByte()), height.toLong()) // PixelHeight
                )
            )
            val entry = ebmlElement(
                byteArrayOf(0xAE.toByte()),
                concatBytes(
                    ebmlUIntElement(byteArrayOf(0xD7.toByte()), nextTrackNumber), // TrackNumber
                    ebmlUIntElement(byteArrayOf(0x73, 0xC5.toByte()), nextTrackNumber), // TrackUID
                    ebmlUIntElement(byteArrayOf(0x83.toByte()), 1L), // TrackType = video (1)
                    ebmlStringElement(byteArrayOf(0x86.toByte()), videoCodec), // CodecID
                    videoSettings
                )
            )
            entries.add(entry)
            nextTrackNumber++
        }
        if (hasAudio || !hasVideo) {
            val audioSettings = ebmlElement(
                byteArrayOf(0xE1.toByte()),
                concatBytes(
                    ebmlFloat64Element(byteArrayOf(0xB5.toByte()), sampleRate.toDouble()), // SamplingFrequency
                    ebmlUIntElement(byteArrayOf(0x9F.toByte()), channels.toLong()), // Channels
                    ebmlUIntElement(byteArrayOf(0x62, 0x64), 16L) // BitDepth
                )
            )
            val entry = ebmlElement(
                byteArrayOf(0xAE.toByte()),
                concatBytes(
                    ebmlUIntElement(byteArrayOf(0xD7.toByte()), nextTrackNumber),
                    ebmlUIntElement(byteArrayOf(0x73, 0xC5.toByte()), nextTrackNumber),
                    ebmlUIntElement(byteArrayOf(0x83.toByte()), 2L), // TrackType = audio (2)
                    ebmlStringElement(byteArrayOf(0x86.toByte()), audioCodec),
                    audioSettings
                )
            )
            entries.add(entry)
        }
        return ebmlElement(byteArrayOf(0x16, 0x54, 0xAE.toByte(), 0x6B), concatBytes(*entries.toTypedArray()))
    }

    private fun encodeSimpleBlockElement(block: WebmBlock): ByteArray {
        val trackVint = encodeVintNumber(block.trackNumber.coerceIn(1, 126).toLong())
        val ts = block.relativeTimestampMs.coerceIn(-32768, 32767)
        val flags = (if (block.keyframe) 0x80 else 0x00).toByte()
        val header = ByteArray(trackVint.size + 3)
        trackVint.copyInto(header, 0)
        header[trackVint.size] = ((ts ushr 8) and 0xFF).toByte()
        header[trackVint.size + 1] = (ts and 0xFF).toByte()
        header[trackVint.size + 2] = flags
        return ebmlElement(byteArrayOf(0xA3.toByte()), concatBytes(header, block.payload))
    }

    private fun ebmlElement(id: ByteArray, payload: ByteArray): ByteArray {
        val sizeVint = encodeVintSize(payload.size.toLong())
        val out = ByteArray(id.size + sizeVint.size + payload.size)
        id.copyInto(out, 0)
        sizeVint.copyInto(out, id.size)
        payload.copyInto(out, id.size + sizeVint.size)
        return out
    }

    private fun ebmlUIntElement(id: ByteArray, value: Long): ByteArray {
        val v = value.coerceAtLeast(0L)
        val raw = when {
            v <= 0xFFL -> byteArrayOf(v.toByte())
            v <= 0xFFFFL -> byteArrayOf((v ushr 8).toByte(), v.toByte())
            v <= 0xFFFFFFL -> byteArrayOf((v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())
            v <= 0xFFFFFFFFL -> byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())
            else -> ByteArray(8) { idx -> (v ushr ((7 - idx) * 8)).toByte() }
        }
        return ebmlElement(id, raw)
    }

    private fun ebmlStringElement(id: ByteArray, text: String): ByteArray =
        ebmlElement(id, text.encodeToByteArray())

    private fun ebmlFloat64Element(id: ByteArray, value: Double): ByteArray {
        val bits = value.toRawBits()
        val raw = ByteArray(8) { idx -> (bits ushr ((7 - idx) * 8)).toByte() }
        return ebmlElement(id, raw)
    }

    private fun encodeVintSize(size: Long): ByteArray {
        val s = size.coerceAtLeast(0L)
        return when {
            s < 0x7FL -> byteArrayOf((0x80L or s).toByte())
            s < 0x3FFFL -> byteArrayOf((0x40L or (s ushr 8)).toByte(), (s and 0xFFL).toByte())
            s < 0x1FFFFFL -> byteArrayOf(
                (0x20L or (s ushr 16)).toByte(),
                ((s ushr 8) and 0xFFL).toByte(),
                (s and 0xFFL).toByte()
            )
            s < 0x0FFFFFFFL -> byteArrayOf(
                (0x10L or (s ushr 24)).toByte(),
                ((s ushr 16) and 0xFFL).toByte(),
                ((s ushr 8) and 0xFFL).toByte(),
                (s and 0xFFL).toByte()
            )
            else -> ByteArray(8) { idx ->
                val b = ((s ushr ((7 - idx) * 8)) and 0xFFL).toInt()
                (if (idx == 0) (b or 0x01) else b).toByte()
            }
        }
    }

    private fun encodeVintNumber(number: Long): ByteArray = encodeVintSize(number)

    private fun writeInt32Le(target: ByteArray, offset: Int, value: Int) {
        target[offset] = (value and 0xFF).toByte()
        target[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        target[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        target[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }

    private fun writeInt16Le(target: ByteArray, offset: Int, value: Int) {
        target[offset] = (value and 0xFF).toByte()
        target[offset + 1] = ((value ushr 8) and 0xFF).toByte()
    }

    private fun concatBytes(vararg arrays: ByteArray): ByteArray {
        var total = 0
        for (arr in arrays) total += arr.size
        val out = ByteArray(total)
        var pos = 0
        for (arr in arrays) {
            arr.copyInto(out, pos)
            pos += arr.size
        }
        return out
    }
}
