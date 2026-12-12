package com.nexustools.genericui.ext.media.webview

import com.nexustools.genericui.ext.media.alien.VideoPlayerAlienImpl
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Or
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Undefined

/**
 * W3C `AudioTrack`, `AudioTrackList`, `VideoTrack`, `VideoTrackList`, and `TrackEvent` NJS bindings
 * synchronized with `VideoPlayerAlienImpl`, loaded media metadata, and MSE `SourceBuffer`s.
 */
class WebMediaTrackListController(
    private val context: WebViewWorkerPluginContext
) {
    internal data class TrackDescriptor(
        val id: String,
        val kind: String,
        val label: String,
        val language: String,
        val isAudio: Boolean,
        val defaultActive: Boolean,
        val sourceBufferJs: GenericObject? = null
    )

    private class AudioTrackEntry(
        val id: String,
        val kind: String,
        val label: String,
        val language: String,
        var enabled: Boolean,
        var sourceBufferJs: GenericObject?,
        val jsObj: GenericObject
    )

    private class VideoTrackEntry(
        val id: String,
        val kind: String,
        val label: String,
        val language: String,
        var selected: Boolean,
        var sourceBufferJs: GenericObject?,
        val jsObj: GenericObject
    )

    private class ElementTrackState(
        val element: WebDomElement,
        var playerImpl: VideoPlayerAlienImpl?,
        val audioEntries: MutableList<AudioTrackEntry> = ArrayList(),
        val videoEntries: MutableList<VideoTrackEntry> = ArrayList(),
        var mseAudioDescs: List<TrackDescriptor>? = null,
        var mseVideoDescs: List<TrackDescriptor>? = null,
        var hasLoadedMediaFlag: Boolean = false
    ) {
        lateinit var audioTrackListJs: GenericObject
        lateinit var videoTrackListJs: GenericObject
    }

    private val jsGlobal = context.jsGlobal
    private val stateByElement = LinkedHashMap<WebDomElement, ElementTrackState>()

    private lateinit var audioTrackCtor: AbstractFunction
    private lateinit var audioTrackListCtor: AbstractFunction
    private lateinit var videoTrackCtor: AbstractFunction
    private lateinit var videoTrackListCtor: AbstractFunction
    private lateinit var trackEventCtor: AbstractFunction

    fun install() {
        val eventTargetProto = (jsGlobal.get("EventTarget", Scopable.OR_NULL) as? BaseFunction)?.prototype()
        val eventCtor = jsGlobal.get("Event", Scopable.OR_NULL) as? BaseFunction

        audioTrackCtor = markerCtor("AudioTrack")
        videoTrackCtor = markerCtor("VideoTrack")
        audioTrackListCtor = markerCtor("AudioTrackList", eventTargetProto)
        videoTrackListCtor = markerCtor("VideoTrackList", eventTargetProto)

        trackEventCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventCtor != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventCtor.prototype())
                }
            }
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val type = params.getOrNull(0)?.takeIf { it !== Undefined }?.toString().orEmpty()
                val initDict = params.getOrNull(1)
                val evt = if (eventCtor != null) {
                    (eventCtor.construct(jsGlobal.wrap(type), initDict ?: Undefined) as? GenericObject)
                        ?: GenericObject(this, jsGlobal)
                } else {
                    GenericObject(this, jsGlobal)
                }
                evt.setPrototypeOf(prototype())
                val trackObj = initDict?.get("track", Scopable.OR_NULL)?.takeIf { it !== Undefined } ?: Null
                evt.setHidden("track", trackObj)
                return evt
            }
            override fun name(): String = "TrackEvent"
        }

        bindGlobalAndWindow("AudioTrack", audioTrackCtor)
        bindGlobalAndWindow("AudioTrackList", audioTrackListCtor)
        bindGlobalAndWindow("VideoTrack", videoTrackCtor)
        bindGlobalAndWindow("VideoTrackList", videoTrackListCtor)
        bindGlobalAndWindow("TrackEvent", trackEventCtor)
    }

    fun attachTrackLists(
        el: WebDomElement,
        js: GenericObject,
        playerImpl: VideoPlayerAlienImpl?,
        onBeforeRead: (() -> Unit)? = null
    ) {
        val state = stateByElement.getOrPut(el) {
            ElementTrackState(el, playerImpl).also { st ->
                st.audioTrackListJs = buildAudioTrackListObject(st)
                st.videoTrackListJs = buildVideoTrackListObject(st)
            }
        }
        state.playerImpl = playerImpl

        playerImpl?.setOnTracksChanged {
            syncFromPlayerAndSources(el, playerImpl, hasLoadedMedia = state.hasLoadedMediaFlag)
        }

        js.defineProperty("audioTracks", fn("get_audioTracks") { _, _ ->
            onBeforeRead?.invoke()
            state.audioTrackListJs
        }, jsGlobal.NOOP)
        js.defineProperty("videoTracks", fn("get_videoTracks") { _, _ ->
            onBeforeRead?.invoke()
            state.videoTrackListJs
        }, jsGlobal.NOOP)

        syncFromPlayerAndSources(el, playerImpl, hasLoadedMedia = state.hasLoadedMediaFlag)
    }

    fun syncFromPlayerAndSources(
        el: WebDomElement,
        playerImpl: VideoPlayerAlienImpl?,
        hasLoadedMedia: Boolean = false
    ) {
        val state = stateByElement[el] ?: return
        state.playerImpl = playerImpl
        if (hasLoadedMedia) {
            state.hasLoadedMediaFlag = true
        }

        val mseAudio = state.mseAudioDescs
        val desiredAudio: List<TrackDescriptor> = if (mseAudio != null) {
            mseAudio
        } else {
            val playerTracks = playerImpl?.getAudioTracks().orEmpty()
            playerTracks.mapIndexed { idx, info ->
                TrackDescriptor(
                    id = info.id.ifBlank { "audio-$idx" },
                    kind = if (info.isDefault || idx == 0) "main" else "alternative",
                    label = info.label.ifBlank { "Audio ${idx + 1}" },
                    language = info.language.ifBlank { "und" },
                    isAudio = true,
                    defaultActive = info.isSelected || idx == 0
                )
            }
        }

        val mseVideo = state.mseVideoDescs
        val desiredVideo: List<TrackDescriptor> = if (mseVideo != null) {
            mseVideo
        } else if (el.lowerTagName == "video" &&
            playerImpl != null &&
            (playerImpl.getNaturalVideoWidth() > 0 || (state.hasLoadedMediaFlag && playerImpl.getDurationSeconds() > 0.0 && playerImpl.getAudioTracks().isEmpty()))
        ) {
            listOf(
                TrackDescriptor(
                    id = "video-0",
                    kind = "main",
                    label = "Video 1",
                    language = "und",
                    isAudio = false,
                    defaultActive = true
                )
            )
        } else {
            emptyList()
        }

        reconcileAudioTracks(state, desiredAudio)
        reconcileVideoTracks(state, desiredVideo)
    }

    internal fun setMseTracks(
        el: WebDomElement,
        audioDescs: List<TrackDescriptor>,
        videoDescs: List<TrackDescriptor>
    ) {
        val state = stateByElement[el] ?: return
        state.mseAudioDescs = audioDescs
        state.mseVideoDescs = videoDescs
        syncFromPlayerAndSources(el, state.playerImpl, hasLoadedMedia = state.hasLoadedMediaFlag)
    }

    internal fun clearMseTracks(el: WebDomElement) {
        val state = stateByElement[el] ?: return
        state.mseAudioDescs = null
        state.mseVideoDescs = null
        syncFromPlayerAndSources(el, state.playerImpl, hasLoadedMedia = state.hasLoadedMediaFlag)
    }

    fun clearAll() {
        stateByElement.clear()
    }

    private fun reconcileAudioTracks(state: ElementTrackState, desired: List<TrackDescriptor>) {
        val desiredIds = desired.map { it.id }.toSet()
        val removed = state.audioEntries.filter { it.id !in desiredIds }
        if (removed.isNotEmpty()) {
            state.audioEntries.removeAll { it.id !in desiredIds }
            for (entry in removed) {
                dispatchTrackEvent(state.audioTrackListJs, "removetrack", entry.jsObj)
            }
        }

        val existingById = state.audioEntries.associateBy { it.id }
        val added = ArrayList<AudioTrackEntry>()
        for (desc in desired) {
            val existing = existingById[desc.id]
            if (existing != null) {
                existing.sourceBufferJs = desc.sourceBufferJs
            } else {
                val entry = createAudioTrackEntry(state, desc)
                state.audioEntries.add(entry)
                added.add(entry)
            }
        }
        for (entry in added) {
            dispatchTrackEvent(state.audioTrackListJs, "addtrack", entry.jsObj)
        }
    }

    private fun reconcileVideoTracks(state: ElementTrackState, desired: List<TrackDescriptor>) {
        val desiredIds = desired.map { it.id }.toSet()
        val removed = state.videoEntries.filter { it.id !in desiredIds }
        if (removed.isNotEmpty()) {
            state.videoEntries.removeAll { it.id !in desiredIds }
            for (entry in removed) {
                dispatchTrackEvent(state.videoTrackListJs, "removetrack", entry.jsObj)
            }
        }

        val existingById = state.videoEntries.associateBy { it.id }
        val added = ArrayList<VideoTrackEntry>()
        for (desc in desired) {
            val existing = existingById[desc.id]
            if (existing != null) {
                existing.sourceBufferJs = desc.sourceBufferJs
            } else {
                val hasSelected = state.videoEntries.any { it.selected }
                val shouldSelect = desc.defaultActive && !hasSelected
                val entry = createVideoTrackEntry(state, desc.copy(defaultActive = shouldSelect))
                state.videoEntries.add(entry)
                added.add(entry)
            }
        }
        for (entry in added) {
            dispatchTrackEvent(state.videoTrackListJs, "addtrack", entry.jsObj)
        }
    }

    private fun createAudioTrackEntry(
        state: ElementTrackState,
        desc: TrackDescriptor
    ): AudioTrackEntry {
        val js = GenericObject(audioTrackCtor, jsGlobal)
        lateinit var entry: AudioTrackEntry
        entry = AudioTrackEntry(
            id = desc.id,
            kind = desc.kind,
            label = desc.label,
            language = desc.language,
            enabled = desc.defaultActive,
            sourceBufferJs = desc.sourceBufferJs,
            jsObj = js
        )
        js.defineProperty("id", fn("get_id") { _, _ -> jsGlobal.wrap(entry.id) }, jsGlobal.NOOP)
        js.defineProperty("kind", fn("get_kind") { _, _ -> jsGlobal.wrap(entry.kind) }, jsGlobal.NOOP)
        js.defineProperty("label", fn("get_label") { _, _ -> jsGlobal.wrap(entry.label) }, jsGlobal.NOOP)
        js.defineProperty("language", fn("get_language") { _, _ -> jsGlobal.wrap(entry.language) }, jsGlobal.NOOP)
        js.defineProperty("sourceBuffer", fn("get_sourceBuffer") { _, _ -> entry.sourceBufferJs ?: Null }, jsGlobal.NOOP)
        js.defineProperty(
            "enabled",
            fn("get_enabled") { _, _ -> jsGlobal.wrap(entry.enabled) },
            fn("set_enabled") { _, p ->
                val next = p.getOrNull(0)?.toBool() ?: false
                if (entry.enabled != next) {
                    entry.enabled = next
                    if (next) {
                        state.playerImpl?.selectAudioTrack(entry.id)
                    }
                    context.events.dispatchSimpleEvent(
                        state.audioTrackListJs,
                        "change",
                        bubbles = false,
                        cancelable = false
                    )
                }
                Undefined
            }
        )
        return entry
    }

    private fun createVideoTrackEntry(
        state: ElementTrackState,
        desc: TrackDescriptor
    ): VideoTrackEntry {
        val js = GenericObject(videoTrackCtor, jsGlobal)
        lateinit var entry: VideoTrackEntry
        entry = VideoTrackEntry(
            id = desc.id,
            kind = desc.kind,
            label = desc.label,
            language = desc.language,
            selected = desc.defaultActive,
            sourceBufferJs = desc.sourceBufferJs,
            jsObj = js
        )
        js.defineProperty("id", fn("get_id") { _, _ -> jsGlobal.wrap(entry.id) }, jsGlobal.NOOP)
        js.defineProperty("kind", fn("get_kind") { _, _ -> jsGlobal.wrap(entry.kind) }, jsGlobal.NOOP)
        js.defineProperty("label", fn("get_label") { _, _ -> jsGlobal.wrap(entry.label) }, jsGlobal.NOOP)
        js.defineProperty("language", fn("get_language") { _, _ -> jsGlobal.wrap(entry.language) }, jsGlobal.NOOP)
        js.defineProperty("sourceBuffer", fn("get_sourceBuffer") { _, _ -> entry.sourceBufferJs ?: Null }, jsGlobal.NOOP)
        js.defineProperty(
            "selected",
            fn("get_selected") { _, _ -> jsGlobal.wrap(entry.selected) },
            fn("set_selected") { _, p ->
                val next = p.getOrNull(0)?.toBool() ?: false
                if (next) {
                    var changed = !entry.selected
                    for (other in state.videoEntries) {
                        if (other !== entry && other.selected) {
                            other.selected = false
                            changed = true
                        }
                    }
                    entry.selected = true
                    if (changed) {
                        context.events.dispatchSimpleEvent(
                            state.videoTrackListJs,
                            "change",
                            bubbles = false,
                            cancelable = false
                        )
                    }
                } else if (entry.selected) {
                    entry.selected = false
                    context.events.dispatchSimpleEvent(
                        state.videoTrackListJs,
                        "change",
                        bubbles = false,
                        cancelable = false
                    )
                }
                Undefined
            }
        )
        return entry
    }

    private fun buildAudioTrackListObject(state: ElementTrackState): GenericObject {
        val listJs = object : GenericObject(audioTrackListCtor, jsGlobal) {
            override fun get(key: String, _this: BaseObject, or: Or<out BaseObject?>): BaseObject? {
                val idx = key.toIntOrNull()
                if (idx != null && idx >= 0 && idx < state.audioEntries.size) {
                    return state.audioEntries[idx].jsObj
                }
                return super.get(key, _this, or)
            }

            override fun get(index: Int, _this: BaseObject, or: Or<out BaseObject?>): BaseObject? =
                if (index in state.audioEntries.indices) state.audioEntries[index].jsObj else Undefined
        }
        context.events.attachEventTargetMethods(listJs, listJs)
        listJs.setHidden("onchange", Null)
        listJs.setHidden("onaddtrack", Null)
        listJs.setHidden("onremovetrack", Null)
        listJs.defineProperty("length", fn("get_length") { _, _ ->
            jsGlobal.wrap(state.audioEntries.size.toDouble())
        }, jsGlobal.NOOP)
        listJs.setHidden("getTrackById", fn("getTrackById") { _, p ->
            val id = p.getOrNull(0)?.toString().orEmpty()
            state.audioEntries.firstOrNull { it.id == id }?.jsObj ?: Null
        })
        listJs.set(jsGlobal.Symbol.iteratorSymbol, fn("iterator") { _, _ ->
            createJsIterator(state.audioEntries.map { it.jsObj })
        })
        return listJs
    }

    private fun buildVideoTrackListObject(state: ElementTrackState): GenericObject {
        val listJs = object : GenericObject(videoTrackListCtor, jsGlobal) {
            override fun get(key: String, _this: BaseObject, or: Or<out BaseObject?>): BaseObject? {
                val idx = key.toIntOrNull()
                if (idx != null && idx >= 0 && idx < state.videoEntries.size) {
                    return state.videoEntries[idx].jsObj
                }
                return super.get(key, _this, or)
            }

            override fun get(index: Int, _this: BaseObject, or: Or<out BaseObject?>): BaseObject? =
                if (index in state.videoEntries.indices) state.videoEntries[index].jsObj else Undefined
        }
        context.events.attachEventTargetMethods(listJs, listJs)
        listJs.setHidden("onchange", Null)
        listJs.setHidden("onaddtrack", Null)
        listJs.setHidden("onremovetrack", Null)
        listJs.defineProperty("length", fn("get_length") { _, _ ->
            jsGlobal.wrap(state.videoEntries.size.toDouble())
        }, jsGlobal.NOOP)
        listJs.defineProperty("selectedIndex", fn("get_selectedIndex") { _, _ ->
            jsGlobal.wrap(state.videoEntries.indexOfFirst { it.selected }.toDouble())
        }, jsGlobal.NOOP)
        listJs.setHidden("getTrackById", fn("getTrackById") { _, p ->
            val id = p.getOrNull(0)?.toString().orEmpty()
            state.videoEntries.firstOrNull { it.id == id }?.jsObj ?: Null
        })
        listJs.set(jsGlobal.Symbol.iteratorSymbol, fn("iterator") { _, _ ->
            createJsIterator(state.videoEntries.map { it.jsObj })
        })
        return listJs
    }

    private fun dispatchTrackEvent(target: GenericObject, type: String, trackJs: GenericObject) {
        val evt = trackEventCtor.construct(
            jsGlobal.wrap(type),
            GenericObject(jsGlobal).apply { set("track", trackJs) }
        ) as GenericObject
        context.events.dispatchEventObject(target, evt)
    }

    private fun createJsIterator(items: List<BaseObject>): GenericObject {
        val iter = GenericObject(jsGlobal)
        var cursor = 0
        iter.setHidden("next", fn("next") { _, _ ->
            val step = GenericObject(jsGlobal)
            if (cursor < items.size) {
                step.set("value", items[cursor++])
                step.set("done", jsGlobal.wrap(false))
            } else {
                step.set("value", Undefined)
                step.set("done", jsGlobal.wrap(true))
            }
            step
        })
        iter.set(jsGlobal.Symbol.iteratorSymbol, fn("selfIter") { _this, _ -> _this })
        return iter
    }

    private fun bindGlobalAndWindow(name: String, value: BaseObject) {
        jsGlobal.setHidden(name, value)
        if (context.windowObj !== jsGlobal) {
            context.windowObj.setHidden(name, value)
        }
    }

    private fun markerCtor(name: String, parentProto: BaseObject? = null): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            init {
                if (parentProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(parentProto)
                }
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
