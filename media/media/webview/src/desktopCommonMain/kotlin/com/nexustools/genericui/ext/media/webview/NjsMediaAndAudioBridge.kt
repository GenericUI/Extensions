package com.nexustools.genericui.ext.media.webview

import kotlin.coroutines.cancellation.CancellationException

import com.nexustools.genericui.ext.media.alien.VideoPlayerAlienImpl
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.Float32Array
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Uint8Array
import com.nexustools.njs.runtime.Undefined

/**
 * NJS bindings for `HTMLMediaElement`, `HTMLVideoElement`, `HTMLAudioElement`, `HTMLTrackElement`,
 * `Audio` constructor, WebVTT `TextTrack`s, and Web Audio (`AudioContext`, `webkitAudioContext`,
 * `OfflineAudioContext`, `OscillatorNode`, `GainNode`, `AnalyserNode`, `AudioBuffer`,
 * `AudioBufferSourceNode`, `MediaElementAudioSourceNode`) powered by GenericUI's
 * `VideoPlayerAlienImpl` and `AudioAnalyzer`.
 */
class NjsMediaAndAudioBridge(
    private val context: WebViewWorkerPluginContext,
    private val trackListController: WebMediaTrackListController = WebMediaTrackListController(context),
    private val mediaSourceBridge: NjsMediaSourceBridge = NjsMediaSourceBridge(context, trackListController)
) {
    private val jsGlobal = context.jsGlobal
    private val decodedAudioByMedia = LinkedHashMap<WebDomElement, WebWavDecoder.DecodedAudio?>()
    private val currentSrcByMedia = LinkedHashMap<WebDomElement, String>()
    private val sourceSignatureByMedia = LinkedHashMap<WebDomElement, String>()
    private val readyStateByMedia = LinkedHashMap<WebDomElement, Int>()
    private val endedByMedia = LinkedHashMap<WebDomElement, Boolean>()
    private val pendingTimeUpdateElements = HashSet<WebDomElement>()
    private val dispatchingEndedElements = HashSet<WebDomElement>()
    private val pendingAsyncReadyMedia = LinkedHashMap<WebDomElement, VideoPlayerAlienImpl>()

    fun hasPendingAsyncReadiness(): Boolean = pendingAsyncReadyMedia.isNotEmpty()

    fun clearDocumentState() {
        decodedAudioByMedia.clear()
        currentSrcByMedia.clear()
        sourceSignatureByMedia.clear()
        readyStateByMedia.clear()
        endedByMedia.clear()
        pendingTimeUpdateElements.clear()
        dispatchingEndedElements.clear()
        pendingAsyncReadyMedia.clear()
    }

    fun pumpAsyncMediaReadiness() {
        if (pendingAsyncReadyMedia.isEmpty()) return
        for ((el, impl) in pendingAsyncReadyMedia.toList()) {
            if (!el.isConnected || impl.isDisposed) {
                pendingAsyncReadyMedia.remove(el)
                continue
            }
            val isVideo = el.lowerTagName == "video"
            val ready = impl.isMediaReady() &&
                (!isVideo || (impl.getNaturalVideoWidth() > 0 &&
                    impl.getDurationSeconds() > 0.0 &&
                    (impl.videoFrameVersion > 0L || !impl.isPlaying())))
            if (!ready) continue
            pendingAsyncReadyMedia.remove(el)
            readyStateByMedia[el] = 4
            trackListController.syncFromPlayerAndSources(el, impl, hasLoadedMedia = true)
            context.events.dispatchSimpleEvent(el, "loadedmetadata")
            context.events.dispatchSimpleEvent(el, "loadeddata")
            context.events.dispatchSimpleEvent(el, "canplay")
            context.events.dispatchSimpleEvent(el, "canplaythrough")
        }
    }

    fun install() {
        installElementConstructorsAndHooks()
        installAudioElementConstructor()
        installAudioContextConstructors()
    }

    private fun installElementConstructorsAndHooks() {
        val htmlElemCtor = jsGlobal.get("HTMLElement", Scopable.OR_NULL) as? BaseFunction
        val mediaCtor = markerCtor("HTMLMediaElement", htmlElemCtor)
        val videoCtor = markerCtor("HTMLVideoElement", mediaCtor)
        val audioCtor = markerCtor("HTMLAudioElement", mediaCtor)
        val trackCtor = markerCtor("HTMLTrackElement", htmlElemCtor).apply {
            val trackProto = prototype() as? GenericObject
            for ((constName, constVal) in listOf("NONE" to 0.0, "LOADING" to 1.0, "LOADED" to 2.0, "ERROR" to 3.0)) {
                setHidden(constName, jsGlobal.wrap(constVal))
                trackProto?.setHidden(constName, jsGlobal.wrap(constVal))
            }
        }

        bindGlobalAndWindow("HTMLMediaElement", mediaCtor)
        bindGlobalAndWindow("HTMLVideoElement", videoCtor)
        bindGlobalAndWindow("HTMLAudioElement", audioCtor)
        bindGlobalAndWindow("HTMLTrackElement", trackCtor)

        context.registry.registerHtmlTagConstructor("video", videoCtor)
        context.registry.registerHtmlTagConstructor("audio", audioCtor)
        context.registry.registerHtmlTagConstructor("track", trackCtor)

        context.registry.registerElementBindHook("video") { el, js -> attachMediaApis(el, js) }
        context.registry.registerElementBindHook("audio") { el, js -> attachMediaApis(el, js) }
        context.registry.registerElementBindHook("track") { el, js -> attachTrackApis(el, js) }
    }

    private fun installAudioElementConstructor() {
        val audioCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val audio = context.engine.document.createElement("audio")
                audio.setAttribute("preload", "auto")
                params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString()?.let { src ->
                    audio.setAttribute("src", src)
                }
                return context.registry.wrapNode(audio)
            }
            override fun name(): String = "Audio"
        }
        bindGlobalAndWindow("Audio", audioCtor)
    }

    private fun attachTrackApis(el: WebDomElement, js: GenericObject) {
        val validKinds = setOf("subtitles", "captions", "descriptions", "chapters", "metadata")
        fun resolvedKind(): String {
            val raw = el.getAttribute("kind")?.trim()?.lowercase().orEmpty()
            return if (raw in validKinds) raw else "subtitles"
        }
        js.defineProperty(
            "kind",
            fn("get_kind") { _, _ -> jsGlobal.wrap(resolvedKind()) },
            fn("set_kind") { _, p -> el.setAttribute("kind", p.getOrNull(0)?.toString().orEmpty()); Undefined }
        )
        js.defineProperty(
            "src",
            fn("get_src") { _, _ -> jsGlobal.wrap(resolveElementUrlAttr(el, "src")) },
            fn("set_src") { _, p ->
                val v = p.getOrNull(0)
                if (v == null || v === Null || v === Undefined) el.removeAttribute("src")
                else el.setAttribute("src", v.toString())
                Undefined
            }
        )
        defineStringAttrProp(el, js, "srclang")
        defineStringAttrProp(el, js, "label")
        defineBoolAttrProp(el, js, "default")
        js.defineProperty(
            "readyState",
            fn("get_readyState") { _, _ ->
                val hasSrc = !el.getAttribute("src").isNullOrBlank()
                jsGlobal.wrap(if (hasSrc) 2.0 else 0.0)
            },
            jsGlobal.NOOP
        )
        var trackMode = "disabled"
        val trackObj = GenericObject(jsGlobal).apply {
            defineProperty("kind", fn("get_trackKind") { _, _ -> jsGlobal.wrap(resolvedKind()) }, jsGlobal.NOOP)
            defineProperty("label", fn("get_trackLabel") { _, _ -> jsGlobal.wrap(el.getAttribute("label").orEmpty()) }, jsGlobal.NOOP)
            defineProperty("language", fn("get_trackLang") { _, _ -> jsGlobal.wrap(el.getAttribute("srclang").orEmpty()) }, jsGlobal.NOOP)
            defineProperty("id", fn("get_trackId") { _, _ -> jsGlobal.wrap(el.id) }, jsGlobal.NOOP)
            defineProperty(
                "mode",
                fn("get_trackMode") { _, _ -> jsGlobal.wrap(trackMode) },
                fn("set_trackMode") { _, p ->
                    val m = p.getOrNull(0)?.toString()
                    if (m == "disabled" || m == "hidden" || m == "showing") trackMode = m
                    Undefined
                }
            )
            setHidden("cues", GenericArray(jsGlobal))
            setHidden("activeCues", GenericArray(jsGlobal))
        }
        js.defineProperty("track", fn("get_track") { _, _ -> trackObj }, jsGlobal.NOOP)
    }

    private fun attachMediaApis(el: WebDomElement, js: GenericObject) {
        val mediaEnabled = context.capabilities.isEnabled(WebViewCapabilities.FEATURE_MEDIA, false)
        val playerImpl = if (mediaEnabled) {
            WebMediaElementController.ensureVideoPlayerImpl(el, context.engine)
        } else {
            null
        }

        fun findMseSourceCandidate(): String? {
            val explicit = el.getAttribute("src")?.trim()?.takeIf { it.isNotEmpty() }
            if (explicit != null && mediaSourceBridge.isMediaSourceUrl(explicit)) return explicit
            for (c in el.children) {
                if (c.lowerTagName == "source") {
                    val s = c.getAttribute("src")?.trim()?.takeIf { it.isNotEmpty() }
                    if (s != null && mediaSourceBridge.isMediaSourceUrl(s)) return s
                }
            }
            return null
        }

        fun syncSourceAndNotify(forceReload: Boolean = true) {
            val sig = WebMediaElementController.computeMediaSourceKey(el)
            sourceSignatureByMedia[el] = sig
            el.setPluginAttachment(WebMediaElementController.KEY_PLAY_REQUESTED, el.hasAttribute("autoplay"))
            if (!context.capabilities.isEnabled(WebViewCapabilities.FEATURE_MEDIA, false)) {
                readyStateByMedia[el] = 0
                return
            }
            val mseUrl = findMseSourceCandidate()
            if (mseUrl != null) {
                currentSrcByMedia[el] = mseUrl
                decodedAudioByMedia[el] = null
                readyStateByMedia[el] = 1
                endedByMedia[el] = false
                mediaSourceBridge.attachMediaElement(mseUrl, el, playerImpl) { resolvedSource, _ ->
                    val firstReady = (readyStateByMedia[el] ?: 0) < 4
                    currentSrcByMedia[el] = resolvedSource
                    readyStateByMedia[el] = 4
                    endedByMedia[el] = false
                    trackListController.syncFromPlayerAndSources(el, playerImpl, hasLoadedMedia = true)
                    if (firstReady) {
                        context.scheduler.queueMicrotask {
                            context.events.dispatchSimpleEvent(el, "loadedmetadata")
                            context.events.dispatchSimpleEvent(el, "loadeddata")
                            context.events.dispatchSimpleEvent(el, "canplay")
                            context.events.dispatchSimpleEvent(el, "canplaythrough")
                        }
                    }
                }
                return
            }

            mediaSourceBridge.detachMediaElement(el)
            val (resolved, decodedWav) = try {
                WebMediaElementController.loadMediaElementSource(el, context.engine, forceReload = forceReload)
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                if (t is Error) throw t
                context.engine.emitDiagnostic(
                    "warn",
                    "Failed loading media source for <${el.lowerTagName}>: ${t.message ?: t::class.simpleName}"
                )
                null to null
            }
            if (resolved != null) {
                currentSrcByMedia[el] = resolved
                decodedAudioByMedia[el] = decodedWav
                endedByMedia[el] = false
                if (el.hasAttribute("autoplay") && playerImpl != null && !playerImpl.isPlaying()) {
                    playerImpl.play()
                }
                val isVideo = el.lowerTagName == "video"
                val readyNow = decodedWav != null ||
                    playerImpl == null ||
                    (playerImpl.isMediaReady() &&
                        (!isVideo || (playerImpl.getNaturalVideoWidth() > 0 &&
                            playerImpl.getDurationSeconds() > 0.0 &&
                            (playerImpl.videoFrameVersion > 0L || !playerImpl.isPlaying()))))
                if (readyNow) {
                    pendingAsyncReadyMedia.remove(el)
                    readyStateByMedia[el] = 4
                    trackListController.syncFromPlayerAndSources(el, playerImpl, hasLoadedMedia = true)
                    context.scheduler.queueMicrotask {
                        context.events.dispatchSimpleEvent(el, "loadedmetadata")
                        context.events.dispatchSimpleEvent(el, "loadeddata")
                        context.events.dispatchSimpleEvent(el, "canplay")
                        context.events.dispatchSimpleEvent(el, "canplaythrough")
                    }
                } else {
                    readyStateByMedia[el] = 1
                    pendingAsyncReadyMedia[el] = playerImpl
                }
            }
        }

        fun ensureSourceSynced() {
            val sig = WebMediaElementController.computeMediaSourceKey(el)
            if (sourceSignatureByMedia[el] != sig) {
                syncSourceAndNotify(forceReload = false)
            }
        }

        playerImpl?.setOnEnded {
            if (mediaSourceBridge.handlePlayerPlaybackFinished(el)) {
                return@setOnEnded
            }
            endedByMedia[el] = true
            el.setPluginAttachment(WebMediaElementController.KEY_PLAY_REQUESTED, false)
            if (dispatchingEndedElements.add(el)) {
                context.scheduler.setTimeout(0.0) {
                    dispatchingEndedElements.remove(el)
                    if (el.isConnected) {
                        context.events.dispatchSimpleEvent(el, "ended")
                    }
                }
            }
        }
        playerImpl?.setOnTimeUpdate {
            if (pendingTimeUpdateElements.add(el)) {
                context.scheduler.setTimeout(0.0) {
                    pendingTimeUpdateElements.remove(el)
                    if (el.isConnected) {
                        context.events.dispatchSimpleEvent(el, "timeupdate")
                    }
                }
            }
        }

        js.defineProperty(
            "src",
            fn("get_src") { _, _ -> jsGlobal.wrap(currentSrcByMedia[el] ?: el.getAttribute("src").orEmpty()) },
            fn("set_src") { _, p ->
                el.setAttribute("src", p.getOrNull(0)?.toString().orEmpty())
                syncSourceAndNotify()
                Undefined
            }
        )
        js.defineProperty(
            "currentSrc",
            fn("get_currentSrc") { _, _ ->
                ensureSourceSynced()
                jsGlobal.wrap(currentSrcByMedia[el].orEmpty())
            },
            jsGlobal.NOOP
        )
        js.defineProperty(
            "readyState",
            fn("get_readyState") { _, _ ->
                ensureSourceSynced()
                pumpAsyncMediaReadiness()
                val base = readyStateByMedia[el] ?: if (currentSrcByMedia[el] != null) 4 else 0
                val effective = if (base in 1..2 && mediaSourceBridge.getMediaSourceBufferedRanges(el).isNotEmpty()) {
                    3
                } else {
                    base
                }
                jsGlobal.wrap(effective.toDouble())
            },
            jsGlobal.NOOP
        )
        js.defineProperty(
            "networkState",
            fn("get_networkState") { _, _ ->
                jsGlobal.wrap(if (currentSrcByMedia[el] != null) 1.0 else 0.0)
            },
            jsGlobal.NOOP
        )
        js.defineProperty(
            "duration",
            fn("get_duration") { _, _ ->
                ensureSourceSynced()
                val d = if (mediaSourceBridge.hasAttachedMediaSource(el)) {
                    mediaSourceBridge.getMediaSourceDuration(el) ?: Double.NaN
                } else {
                    playerImpl?.getDurationSeconds()?.takeIf { it > 0.0 }
                        ?: decodedAudioByMedia[el]?.durationSeconds?.takeIf { it > 0.0 }
                        ?: if (currentSrcByMedia[el] != null) 1.0 else Double.NaN
                }
                jsGlobal.wrap(d)
            },
            jsGlobal.NOOP
        )
        val bufferedObj = mediaSourceBridge.createTimeRangesObject {
            ensureSourceSynced()
            if (mediaSourceBridge.hasAttachedMediaSource(el)) {
                mediaSourceBridge.getMediaSourceBufferedRanges(el)
            } else {
                val playerRanges = playerImpl?.getBufferedRanges().orEmpty()
                if (playerRanges.isNotEmpty()) {
                    playerRanges
                } else {
                    val dur = playerImpl?.getDurationSeconds()?.takeIf { it > 0.0 }
                        ?: decodedAudioByMedia[el]?.durationSeconds?.takeIf { it > 0.0 }
                        ?: 0.0
                    if (currentSrcByMedia[el] != null && dur > 0.0) listOf(0.0 to dur) else emptyList()
                }
            }
        }
        js.defineProperty("buffered", fn("get_buffered") { _, _ -> bufferedObj }, jsGlobal.NOOP)
        js.defineProperty(
            "currentTime",
            fn("get_ct") { _, _ ->
                jsGlobal.wrap(
                    mediaSourceBridge.getMediaSourceCurrentTimeSeconds(
                        el,
                        playerImpl?.getCurrentTimeSeconds() ?: 0.0
                    )
                )
            },
            fn("set_ct") { _, p ->
                val sec = (p.getOrNull(0)?.toDouble() ?: 0.0).coerceAtLeast(0.0)
                val effectiveSeek = mediaSourceBridge.handlePlayerSeek(el, sec)
                playerImpl?.seekTo(effectiveSeek)
                context.events.dispatchSimpleEvent(el, "seeked")
                context.events.dispatchSimpleEvent(el, "timeupdate")
                Undefined
            }
        )
        js.defineProperty(
            "paused",
            fn("get_paused") { _, _ ->
                val activePlaying = playerImpl?.isPlaying() == true ||
                    (el.getPluginAttachment(WebMediaElementController.KEY_PLAY_REQUESTED) as? Boolean) == true
                jsGlobal.wrap(!activePlaying)
            },
            jsGlobal.NOOP
        )
        js.defineProperty(
            "ended",
            fn("get_ended") { _, _ -> jsGlobal.wrap(endedByMedia[el] ?: false) },
            jsGlobal.NOOP
        )
        js.defineProperty(
            "volume",
            fn("get_volume") { _, _ -> jsGlobal.wrap((playerImpl?.getVolume() ?: 1.0f).toDouble()) },
            fn("set_volume") { _, p ->
                playerImpl?.setVolume((p.getOrNull(0)?.toDouble() ?: 1.0).toFloat().coerceIn(0f, 1f))
                context.events.dispatchSimpleEvent(el, "volumechange")
                Undefined
            }
        )
        js.defineProperty(
            "muted",
            fn("get_muted") { _, _ -> jsGlobal.wrap(el.hasAttribute("muted") || (playerImpl?.isMuted() == true)) },
            fn("set_muted") { _, p ->
                val m = p.getOrNull(0)?.toBool() ?: false
                if (m) el.setAttribute("muted", "") else el.removeAttribute("muted")
                playerImpl?.setMuted(m)
                context.events.dispatchSimpleEvent(el, "volumechange")
                Undefined
            }
        )
        js.defineProperty(
            "playbackRate",
            fn("get_pr") { _, _ -> jsGlobal.wrap((playerImpl?.getPlaybackSpeed() ?: 1.0f).toDouble()) },
            fn("set_pr") { _, p ->
                playerImpl?.setPlaybackSpeed((p.getOrNull(0)?.toDouble() ?: 1.0).toFloat().coerceIn(0.1f, 16f))
                context.events.dispatchSimpleEvent(el, "ratechange")
                Undefined
            }
        )
        js.defineProperty(
            "loop",
            fn("get_loop") { _, _ -> jsGlobal.wrap(el.hasAttribute("loop") || (playerImpl?.isLoop() == true)) },
            fn("set_loop") { _, p ->
                val l = p.getOrNull(0)?.toBool() ?: false
                if (l) el.setAttribute("loop", "") else el.removeAttribute("loop")
                playerImpl?.setLoop(l)
                Undefined
            }
        )
        defineBoolAttrProp(el, js, "autoplay")
        defineBoolAttrProp(el, js, "controls")
        js.defineProperty(
            "preload",
            fn("get_preload") { _, _ -> jsGlobal.wrap(el.getAttribute("preload") ?: "auto") },
            fn("set_preload") { _, p -> el.setAttribute("preload", p.getOrNull(0)?.toString().orEmpty()); Undefined }
        )
        defineStringAttrProp(el, js, "poster")
        js.defineProperty(
            "videoWidth",
            fn("get_vw") { _, _ ->
                ensureSourceSynced()
                pumpAsyncMediaReadiness()
                val naturalW = playerImpl?.getNaturalVideoWidth() ?: 0
                val resolvedW = when {
                    naturalW > 0 -> naturalW
                    el in pendingAsyncReadyMedia -> 0
                    else -> 320
                }
                jsGlobal.wrap(resolvedW.toDouble())
            },
            jsGlobal.NOOP
        )
        js.defineProperty(
            "videoHeight",
            fn("get_vh") { _, _ ->
                ensureSourceSynced()
                pumpAsyncMediaReadiness()
                val naturalH = playerImpl?.getNaturalVideoHeight() ?: 0
                val resolvedH = when {
                    naturalH > 0 -> naturalH
                    el in pendingAsyncReadyMedia -> 0
                    else -> 240
                }
                jsGlobal.wrap(resolvedH.toDouble())
            },
            jsGlobal.NOOP
        )
        js.defineProperty(
            "textTracks",
            fn("get_textTracks") { _, _ ->
                ensureSourceSynced()
                val tracks = WebMediaElementController.getParsedTextTracks(el)
                val jsTracks = tracks.map { (label, cues) ->
                    GenericObject(jsGlobal).apply {
                        set("label", jsGlobal.wrap(label))
                        set("kind", jsGlobal.wrap("subtitles"))
                        set("mode", jsGlobal.wrap("showing"))
                        val jsCues = cues.map { cue ->
                            GenericObject(jsGlobal).apply {
                                set("id", jsGlobal.wrap(cue.id))
                                set("startTime", jsGlobal.wrap(cue.startTimeSeconds))
                                set("endTime", jsGlobal.wrap(cue.endTimeSeconds))
                                set("text", jsGlobal.wrap(cue.text))
                            } as BaseObject?
                        }.toTypedArray()
                        set("cues", GenericArray(jsGlobal, jsGlobal.Array, jsCues))
                    } as BaseObject?
                }.toTypedArray()
                GenericArray(jsGlobal, jsGlobal.Array, jsTracks)
            },
            jsGlobal.NOOP
        )

        trackListController.attachTrackLists(el, js, playerImpl) { ensureSourceSynced() }

        js.defineProperty(
            "mediaKeys",
            fn("get_mediaKeys") { _, _ -> mediaSourceBridge.getAttachedMediaKeys(el) },
            jsGlobal.NOOP
        )
        js.setHidden("setMediaKeys", fn("setMediaKeys") { _, p ->
            mediaSourceBridge.setElementMediaKeys(el, p.getOrNull(0))
        })
        js.setHidden("onencrypted", Null)

        js.setHidden("load", fn("load") { _, _ -> syncSourceAndNotify(); Undefined })
        js.setHidden("canPlayType", fn("canPlayType") { _, p ->
            val mime = p.getOrNull(0)?.toString().orEmpty()
            jsGlobal.wrap(
                if (context.capabilities.isEnabled(WebViewCapabilities.FEATURE_MEDIA, false)) {
                    WebMediaCodecCapabilities.canPlayType(mime)
                } else {
                    ""
                }
            )
        })
        js.setHidden("play", fn("play") { _, _ ->
            ensureSourceSynced()
            endedByMedia[el] = false
            el.setPluginAttachment(WebMediaElementController.KEY_PLAY_REQUESTED, true)
            playerImpl?.play()
            context.events.dispatchSimpleEvent(el, "play")
            context.events.dispatchSimpleEvent(el, "playing")
            JSPromise.Instance(jsGlobal, jsGlobal.Promise).apply { resolve(Undefined) }
        })
        js.setHidden("pause", fn("pause") { _, _ ->
            el.setPluginAttachment(WebMediaElementController.KEY_PLAY_REQUESTED, false)
            playerImpl?.pause()
            context.events.dispatchSimpleEvent(el, "pause")
            Undefined
        })
    }

    private fun installAudioContextConstructors() {
        val audioCtxCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                requireMediaEnabled()
                val sr = params.getOrNull(0)?.get("sampleRate", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }
                    ?.toDouble()
                    ?.takeIf { it.isFinite() && it > 0.0 }
                    ?: 44100.0
                val audioEngine = WebAudioEngine(sr)
                WebMediaElementController.registerAudioEngine(context.engine, audioEngine)
                return wrapAudioContext(audioEngine, this)
            }
            override fun name(): String = "AudioContext"
        }

        val offlineAudioCtxCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                requireMediaEnabled()
                val arg0 = params.getOrNull(0)
                val numChannels: Int
                val renderLength: Int
                val sampleRate: Double
                if (arg0 is GenericObject && arg0.get("length", Scopable.OR_NULL) != null) {
                    numChannels = (arg0.get("numberOfChannels", Scopable.OR_NULL)
                        ?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 1).coerceAtLeast(1)
                    renderLength = (arg0.get("length", Scopable.OR_NULL)
                        ?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 1).coerceAtLeast(1)
                    sampleRate = (arg0.get("sampleRate", Scopable.OR_NULL)
                        ?.takeIf { it !== Undefined && it !== Null }?.toDouble() ?: 44100.0).coerceAtLeast(1.0)
                } else {
                    numChannels = (arg0?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 1).coerceAtLeast(1)
                    renderLength = (params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 1)
                        .coerceAtLeast(1)
                    sampleRate = (params.getOrNull(2)?.takeIf { it !== Undefined && it !== Null }?.toDouble() ?: 44100.0)
                        .coerceAtLeast(1.0)
                }

                val audioEngine = WebAudioEngine(sampleRate)
                WebMediaElementController.registerAudioEngine(context.engine, audioEngine)
                val js = wrapAudioContext(audioEngine, this)
                js.setHidden("length", jsGlobal.wrap(renderLength.toDouble()))
                js.setHidden("startRendering", fn("startRendering") { _, _ ->
                    val mono = audioEngine.destination.renderMonoBlock(renderLength, 0L)
                    audioEngine.sampleClock += renderLength
                    audioEngine.state = "closed"
                    val channelArrays = Array(numChannels) { mono.copyOf() }
                    val renderedModel = WebAudioEngine.AudioBufferModel(
                        numberOfChannels = numChannels,
                        length = renderLength,
                        bufferSampleRate = sampleRate.toInt(),
                        channelData = channelArrays
                    )
                    val wrappedBuffer = wrapAudioBuffer(renderedModel)
                    context.events.dispatchSimpleEvent(js, "complete", bubbles = false) { evt ->
                        evt.set("renderedBuffer", wrappedBuffer)
                    }
                    JSPromise.Instance(jsGlobal, jsGlobal.Promise).apply {
                        resolve(wrappedBuffer)
                    }
                })
                return js
            }
            override fun name(): String = "OfflineAudioContext"
        }

        bindGlobalAndWindow("AudioContext", audioCtxCtor)
        bindGlobalAndWindow("webkitAudioContext", audioCtxCtor)
        bindGlobalAndWindow("OfflineAudioContext", offlineAudioCtxCtor)
    }

    private fun requireMediaEnabled() {
        if (!context.capabilities.isEnabled(WebViewCapabilities.FEATURE_MEDIA, false)) {
            throw JSError.JavaException(
                "NotSupportedError",
                "Web Audio is disabled by runtime capabilities"
            )
        }
    }

    private fun wrapAudioContext(audioEngine: WebAudioEngine, ctor: BaseFunction): GenericObject {
        val nodeToKotlin = LinkedHashMap<BaseObject, WebAudioEngine.Node>()
        val js = GenericObject(ctor, jsGlobal)
        context.events.attachEventTargetMethods(js, js)
        val destJs = GenericObject(jsGlobal).apply {
            nodeToKotlin[this] = audioEngine.destination
        }

        fun wireNodeMethods(nodeJs: GenericObject, kNode: WebAudioEngine.Node) {
            nodeToKotlin[nodeJs] = kNode
            nodeJs.setHidden("connect", fn("connect") { _, p ->
                val targetJs = p.getOrNull(0) ?: return@fn Undefined
                val targetNode = nodeToKotlin[targetJs] ?: return@fn targetJs
                kNode.connect(targetNode)
                audioEngine.pumpSamples(1024)
                targetJs
            })
            nodeJs.setHidden("disconnect", fn("disconnect") { _, p ->
                val targetNode = p.getOrNull(0)?.let { nodeToKotlin[it] }
                kNode.disconnect(targetNode)
                Undefined
            })
        }

        fun makeAudioParam(getter: () -> Double, setter: (Double) -> Unit): GenericObject =
            GenericObject(jsGlobal).apply {
                defineProperty(
                    "value",
                    fn("get_val") { _, _ -> jsGlobal.wrap(getter()) },
                    fn("set_val") { _, p ->
                        setter(p.getOrNull(0)?.toDouble() ?: 0.0)
                        audioEngine.pumpSamples(1024)
                        Undefined
                    }
                )
                setHidden("setValueAtTime", fn("setValueAtTime") { _this, p ->
                    setter(p.getOrNull(0)?.toDouble() ?: 0.0)
                    audioEngine.pumpSamples(1024)
                    _this
                })
                setHidden("linearRampToValueAtTime", fn("linearRamp") { _this, p ->
                    setter(p.getOrNull(0)?.toDouble() ?: 0.0)
                    _this
                })
            }

        js.defineProperty("state", fn("get_state") { _, _ -> jsGlobal.wrap(audioEngine.state) }, jsGlobal.NOOP)
        js.setHidden("sampleRate", jsGlobal.wrap(audioEngine.sampleRate))
        js.defineProperty(
            "currentTime",
            fn("get_ct") { _, _ -> jsGlobal.wrap(audioEngine.sampleClock.toDouble() / audioEngine.sampleRate) },
            jsGlobal.NOOP
        )
        js.setHidden("destination", destJs)

        js.setHidden("resume", fn("resume") { _, _ ->
            audioEngine.state = "running"
            audioEngine.pumpSamples(1024)
            JSPromise.Instance(jsGlobal, jsGlobal.Promise).apply { resolve(Undefined) }
        })
        js.setHidden("suspend", fn("suspend") { _, _ ->
            audioEngine.state = "suspended"
            JSPromise.Instance(jsGlobal, jsGlobal.Promise).apply { resolve(Undefined) }
        })
        js.setHidden("close", fn("close") { _, _ ->
            audioEngine.state = "closed"
            audioEngine.disposeAll()
            JSPromise.Instance(jsGlobal, jsGlobal.Promise).apply { resolve(Undefined) }
        })

        js.setHidden("createOscillator", fn("createOscillator") { _, _ ->
            val osc = audioEngine.createOscillator()
            val oscJs = GenericObject(jsGlobal)
            wireNodeMethods(oscJs, osc)
            oscJs.defineProperty(
                "type",
                fn("get_type") { _, _ -> jsGlobal.wrap(osc.type) },
                fn("set_type") { _, p -> osc.type = p.getOrNull(0)?.toString() ?: "sine"; Undefined }
            )
            oscJs.setHidden("frequency", makeAudioParam({ osc.frequencyHz }, { osc.frequencyHz = it }))
            oscJs.setHidden("detune", makeAudioParam({ osc.detuneCents }, { osc.detuneCents = it }))
            oscJs.setHidden("start", fn("start") { _, p ->
                osc.start(p.getOrNull(0)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0)
                audioEngine.pumpSamples(2048)
                Undefined
            })
            oscJs.setHidden("stop", fn("stop") { _, p ->
                osc.stop(p.getOrNull(0)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0)
                Undefined
            })
            oscJs
        })

        js.setHidden("createGain", fn("createGain") { _, _ ->
            val gain = audioEngine.createGain()
            val gainJs = GenericObject(jsGlobal)
            wireNodeMethods(gainJs, gain)
            gainJs.setHidden("gain", makeAudioParam({ gain.gainValue }, { gain.gainValue = it }))
            gainJs
        })

        js.setHidden("createAnalyser", fn("createAnalyser") { _, _ ->
            val analyser = audioEngine.createAnalyser()
            val anJs = GenericObject(jsGlobal)
            wireNodeMethods(anJs, analyser)
            anJs.defineProperty(
                "fftSize",
                fn("get_fft") { _, _ -> jsGlobal.wrap(analyser.fftSize.toDouble()) },
                fn("set_fft") { _, p -> analyser.fftSize = p.getOrNull(0)?.toInt() ?: 2048; Undefined }
            )
            anJs.defineProperty(
                "frequencyBinCount",
                fn("get_fbc") { _, _ -> jsGlobal.wrap(analyser.frequencyBinCount.toDouble()) },
                jsGlobal.NOOP
            )
            anJs.defineProperty(
                "smoothingTimeConstant",
                fn("get_stc") { _, _ -> jsGlobal.wrap(analyser.smoothingTimeConstant.toDouble()) },
                fn("set_stc") { _, p ->
                    analyser.smoothingTimeConstant = p.getOrNull(0)?.toDouble()?.toFloat() ?: 0.8f
                    Undefined
                }
            )
            anJs.setHidden("getByteTimeDomainData", fn("getByteTimeDomainData") { _, p ->
                analyser.ensureFreshSamples()
                val arr = p.getOrNull(0) ?: return@fn Undefined
                val len = arr.get("length").toInt().coerceAtLeast(0)
                val dest = ByteArray(len)
                analyser.analyzer.getByteTimeDomainData(dest)
                for (i in 0 until len) arr.set(i, jsGlobal.wrap((dest[i].toInt() and 0xFF).toDouble()))
                Undefined
            })
            anJs.setHidden("getFloatTimeDomainData", fn("getFloatTimeDomainData") { _, p ->
                analyser.ensureFreshSamples()
                val arr = p.getOrNull(0) ?: return@fn Undefined
                val len = arr.get("length").toInt().coerceAtLeast(0)
                val dest = FloatArray(len)
                analyser.analyzer.getFloatTimeDomainData(dest)
                for (i in 0 until len) arr.set(i, jsGlobal.wrap(dest[i].toDouble()))
                Undefined
            })
            anJs.setHidden("getByteFrequencyData", fn("getByteFrequencyData") { _, p ->
                analyser.ensureFreshSamples()
                val arr = p.getOrNull(0) ?: return@fn Undefined
                val len = arr.get("length").toInt().coerceAtLeast(0)
                val dest = ByteArray(len)
                analyser.analyzer.getByteFrequencyData(dest)
                for (i in 0 until len) arr.set(i, jsGlobal.wrap((dest[i].toInt() and 0xFF).toDouble()))
                Undefined
            })
            anJs.setHidden("getFloatFrequencyData", fn("getFloatFrequencyData") { _, p ->
                analyser.ensureFreshSamples()
                val arr = p.getOrNull(0) ?: return@fn Undefined
                val len = arr.get("length").toInt().coerceAtLeast(0)
                val dest = FloatArray(len)
                analyser.analyzer.getFloatFrequencyData(dest)
                for (i in 0 until len) arr.set(i, jsGlobal.wrap(dest[i].toDouble()))
                Undefined
            })
            anJs
        })

        js.setHidden("createBuffer", fn("createBuffer") { _, p ->
            val ch = p.getOrNull(0)?.toInt() ?: 1
            val len = p.getOrNull(1)?.toInt() ?: 0
            val rate = p.getOrNull(2)?.toInt() ?: audioEngine.sampleRate.toInt()
            wrapAudioBuffer(audioEngine.createBuffer(ch, len, rate))
        })

        js.setHidden("createBufferSource", fn("createBufferSource") { _, _ ->
            val bs = audioEngine.createBufferSource()
            val bsJs = GenericObject(jsGlobal)
            wireNodeMethods(bsJs, bs)
            bsJs.defineProperty(
                "buffer",
                fn("get_buf") { _, _ -> Null },
                fn("set_buf") { _, p ->
                    val arg0 = p.getOrNull(0)
                    val ch0 = arg0?.get("getChannelData", Scopable.OR_NULL) as? BaseFunction
                    if (ch0 != null) {
                        val nCh = arg0.get("numberOfChannels").toInt().coerceAtLeast(1)
                        val len = arg0.get("length").toInt().coerceAtLeast(0)
                        val sr = arg0.get("sampleRate").toInt().coerceAtLeast(1)
                        val arrs = Array(nCh) { c ->
                            val jsData = ch0.call(arg0, jsGlobal.wrap(c.toDouble()))
                            FloatArray(len) { idx -> jsData.get(idx).toDouble().toFloat() }
                        }
                        bs.buffer = WebAudioEngine.AudioBufferModel(nCh, len, sr, arrs)
                    }
                    Undefined
                }
            )
            bsJs.defineProperty(
                "loop",
                fn("get_loop") { _, _ -> jsGlobal.wrap(bs.loop) },
                fn("set_loop") { _, p -> bs.loop = p.getOrNull(0)?.toBool() ?: false; Undefined }
            )
            bsJs.setHidden("start", fn("start") { _, p ->
                bs.start(p.getOrNull(0)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0)
                audioEngine.pumpSamples(2048)
                Undefined
            })
            bsJs.setHidden("stop", fn("stop") { _, _ -> bs.stop(); Undefined })
            bsJs
        })

        js.setHidden("createMediaElementSource", fn("createMediaElementSource") { _, p ->
            val mediaEl = context.registry.unwrapElement(p.getOrNull(0))
                ?: throw IllegalArgumentException("Invalid media element")
            val srcNode = audioEngine.createMediaElementSource(mediaEl)
            srcNode.decodedAudio = decodedAudioByMedia[mediaEl]
                ?: WebMediaElementController.loadMediaElementSource(mediaEl, context.engine).second
            val srcJs = GenericObject(jsGlobal)
            wireNodeMethods(srcJs, srcNode)
            srcJs
        })

        js.setHidden("decodeAudioData", fn("decodeAudioData") { _, p ->
            val abObj = p.getOrNull(0)
            val u8 = abObj?.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance
            val rawBytes = u8?.arrayStorage ?: ByteArray(0)
            val decoded = audioEngine.decodeAudioData(rawBytes)
            val prom = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
            if (decoded != null) prom.resolve(wrapAudioBuffer(decoded))
            else prom.reject(jsGlobal.wrap("EncodingError: Unable to decode audio buffer"))
            prom
        })

        return js
    }

    private fun wrapAudioBuffer(model: WebAudioEngine.AudioBufferModel): GenericObject =
        GenericObject(jsGlobal).apply {
            setHidden("numberOfChannels", jsGlobal.wrap(model.numberOfChannels.toDouble()))
            setHidden("length", jsGlobal.wrap(model.length.toDouble()))
            setHidden("sampleRate", jsGlobal.wrap(model.bufferSampleRate.toDouble()))
            setHidden("duration", jsGlobal.wrap(model.duration))
            setHidden("getChannelData", fn("getChannelData") { _, p ->
                val ch = (p.getOrNull(0)?.toInt() ?: 0).coerceIn(0, model.channelData.lastIndex)
                Float32Array.Instance(jsGlobal, jsGlobal.get("Float32Array") as? Float32Array, model.channelData[ch])
            })
        }

    private fun bindGlobalAndWindow(name: String, value: BaseObject) {
        jsGlobal.setHidden(name, value)
        if (context.windowObj !== jsGlobal) {
            context.windowObj.setHidden(name, value)
        }
    }

    private fun resolveElementUrlAttr(el: WebDomElement, attrName: String): String {
        val raw = el.getAttribute(attrName) ?: return ""
        val baseUrl = context.engine.resolveDocumentBaseUrl(el.ownerDocument?.url ?: context.engine.document.url)
        return context.engine.resourceLoader.resolveUrl(raw, baseUrl)
    }

    private fun defineStringAttrProp(
        el: WebDomElement,
        js: GenericObject,
        propName: String,
        attrName: String = propName.lowercase()
    ) {
        js.defineProperty(
            propName,
            fn("get_$propName") { _, _ -> jsGlobal.wrap(el.getAttribute(attrName).orEmpty()) },
            fn("set_$propName") { _, p ->
                val v = p.getOrNull(0)
                if (v == null || v === Null || v === Undefined) el.removeAttribute(attrName)
                else el.setAttribute(attrName, v.toString())
                Undefined
            }
        )
    }

    private fun defineBoolAttrProp(
        el: WebDomElement,
        js: GenericObject,
        propName: String,
        attrName: String = propName.lowercase()
    ) {
        js.defineProperty(
            propName,
            fn("get_$propName") { _, _ -> jsGlobal.wrap(el.hasAttribute(attrName)) },
            fn("set_$propName") { _, p ->
                if (p.getOrNull(0)?.toBool() == true) el.setAttribute(attrName, "")
                else el.removeAttribute(attrName)
                Undefined
            }
        )
    }

    private fun markerCtor(name: String, parent: BaseFunction? = null): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            init {
                if (parent != null) (prototype() as? GenericObject)?.setPrototypeOf(parent.prototype())
            }
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = Undefined
            override fun name(): String = name
        }

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }
}
