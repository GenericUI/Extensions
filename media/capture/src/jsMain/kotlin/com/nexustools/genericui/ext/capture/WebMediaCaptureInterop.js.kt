package com.nexustools.genericui.ext.capture

private const val CAPTURE_WORKLET_PROCESSOR_JS: String = """
class GenericUiPcmCaptureProcessor extends AudioWorkletProcessor {
  constructor(options) {
    super();
    const opts = (options && options.processorOptions) || {};
    this.targetChannels = Math.max(1, Math.min(2, opts.channels || 1));
  }
  process(inputs) {
    const input = inputs[0];
    if (!input || input.length === 0) return true;
    const frames = input[0].length;
    if (frames <= 0) return true;
    const srcCh = input.length;
    const dstCh = this.targetChannels;
    const pcm16 = new Int16Array(frames * dstCh);
    for (let f = 0; f < frames; f++) {
      if (dstCh === 1) {
        let sum = 0;
        for (let c = 0; c < srcCh; c++) sum += input[c][f];
        const s = Math.max(-1, Math.min(1, sum / srcCh));
        pcm16[f] = Math.round(s * 32767);
      } else {
        for (let c = 0; c < dstCh; c++) {
          const sc = c < srcCh ? c : 0;
          const s = Math.max(-1, Math.min(1, input[sc][f]));
          pcm16[f * dstCh + c] = Math.round(s * 32767);
        }
      }
    }
    this.port.postMessage(pcm16, [pcm16.buffer]);
    return true;
  }
}
registerProcessor('genericui-pcm-capture', GenericUiPcmCaptureProcessor);
"""

internal actual object WebMediaCaptureInterop {

    actual fun isMediaDevicesSupported(): Boolean = js(
        "typeof navigator !== 'undefined' && navigator !== null && typeof navigator.mediaDevices !== 'undefined' && navigator.mediaDevices !== null && typeof navigator.mediaDevices.getUserMedia === 'function'"
    ) as Boolean

    actual fun isDisplayMediaSupported(): Boolean = js(
        "typeof navigator !== 'undefined' && navigator !== null && typeof navigator.mediaDevices !== 'undefined' && navigator.mediaDevices !== null && typeof navigator.mediaDevices.getDisplayMedia === 'function'"
    ) as Boolean

    actual fun enumerateCachedDevicesEncoded(): String {
        val raw = js("typeof window !== 'undefined' && window.__genericUiCaptureDevices ? window.__genericUiCaptureDevices : ''")
        return (raw as? String).orEmpty()
    }

    actual fun refreshDevices(onComplete: (encoded: String) -> Unit) {
        if (!isMediaDevicesSupported()) {
            onComplete("")
            return
        }
        val promise: dynamic = js("navigator.mediaDevices.enumerateDevices()")
        if (promise != null && jsTypeOf(promise.then) == "function") {
            promise.then(
                { devs: dynamic ->
                    val len = (devs?.length as? Number)?.toInt() ?: 0
                    val rows = ArrayList<String>(len)
                    for (i in 0 until len) {
                        val d: dynamic = devs[i] ?: continue
                        val id = (d.deviceId as? String).orEmpty()
                        val kind = (d.kind as? String).orEmpty()
                        val label = (d.label as? String).orEmpty()
                        val group = (d.groupId as? String).orEmpty()
                        rows.add("$id\u001F$kind\u001F$label\u001F$group")
                    }
                    val encoded = rows.joinToString("\u001E")
                    js("if (typeof window !== 'undefined') { window.__genericUiCaptureDevices = encoded; }")
                    onComplete(encoded)
                    null
                },
                { _: dynamic ->
                    onComplete("")
                    null
                }
            )
        } else {
            onComplete("")
        }
    }

    actual fun requestUserMedia(
        audio: Boolean,
        video: Boolean,
        audioDeviceId: String,
        videoDeviceId: String,
        width: Int,
        height: Int,
        frameRate: Double,
        facingMode: String,
        sampleRate: Int,
        channelCount: Int,
        onSuccess: (tracksEncoded: String) -> Unit,
        onError: (errorName: String, message: String) -> Unit
    ) {
        if (!isMediaDevicesSupported()) {
            onError(MediaCaptureException.NOT_SUPPORTED_ERROR, "navigator.mediaDevices.getUserMedia is unavailable.")
            return
        }
        val constraints: dynamic = js("({})")
        if (audio) {
            val a: dynamic = js("({})")
            if (audioDeviceId.isNotEmpty()) a.deviceId = audioDeviceId
            if (sampleRate > 0) a.sampleRate = sampleRate
            if (channelCount > 0) a.channelCount = channelCount
            constraints.audio = a
        } else {
            constraints.audio = false
        }
        if (video) {
            val v: dynamic = js("({})")
            if (videoDeviceId.isNotEmpty()) v.deviceId = videoDeviceId
            if (width > 0) v.width = width
            if (height > 0) v.height = height
            if (frameRate > 0.0) v.frameRate = frameRate
            if (facingMode.isNotEmpty()) v.facingMode = facingMode
            constraints.video = v
        } else {
            constraints.video = false
        }
        val promise: dynamic = js("navigator.mediaDevices.getUserMedia(constraints)")
        handleStreamPromise(promise, onSuccess, onError)
    }

    actual fun requestDisplayMedia(
        video: Boolean,
        audio: Boolean,
        width: Int,
        height: Int,
        frameRate: Double,
        onSuccess: (tracksEncoded: String) -> Unit,
        onError: (errorName: String, message: String) -> Unit
    ) {
        if (!isDisplayMediaSupported()) {
            onError(MediaCaptureException.NOT_SUPPORTED_ERROR, "navigator.mediaDevices.getDisplayMedia is unavailable.")
            return
        }
        val constraints: dynamic = js("({})")
        constraints.audio = audio
        if (video) {
            val v: dynamic = js("({})")
            if (width > 0) v.width = width
            if (height > 0) v.height = height
            if (frameRate > 0.0) v.frameRate = frameRate
            constraints.video = v
        } else {
            constraints.video = true
        }
        val promise: dynamic = js("navigator.mediaDevices.getDisplayMedia(constraints)")
        handleStreamPromise(promise, onSuccess, onError)
    }

    private fun handleStreamPromise(
        promise: dynamic,
        onSuccess: (String) -> Unit,
        onError: (String, String) -> Unit
    ) {
        promise.then(
            { stream: dynamic ->
                val tracks: dynamic = stream.getTracks()
                val len = (tracks?.length as? Number)?.toInt() ?: 0
                val map: dynamic = js("((typeof window !== 'undefined' && (window.__genericUiCaptureTracks = window.__genericUiCaptureTracks || {})) || {})")
                val rows = ArrayList<String>(len)
                for (i in 0 until len) {
                    val t: dynamic = tracks[i] ?: continue
                    val id = (t.id as? String).orEmpty()
                    map[id] = t
                    val settings: dynamic = if (jsTypeOf(t.getSettings) == "function") t.getSettings() else null
                    val kind = (t.kind as? String) ?: "audio"
                    val label = (t.label as? String).orEmpty()
                    val deviceId = (settings?.deviceId as? String).orEmpty()
                    val sr = (settings?.sampleRate as? Number)?.toInt() ?: 48000
                    val ch = (settings?.channelCount as? Number)?.toInt() ?: 1
                    val w = (settings?.width as? Number)?.toInt() ?: 0
                    val h = (settings?.height as? Number)?.toInt() ?: 0
                    val fps = (settings?.frameRate as? Number)?.toDouble() ?: 30.0
                    rows.add("$id\u001F$kind\u001F$label\u001F$deviceId\u001F$sr\u001F$ch\u001F$w\u001F$h\u001F$fps")
                }
                onSuccess(rows.joinToString("\u001E"))
                null
            },
            { err: dynamic ->
                val errName = (err?.name as? String) ?: MediaCaptureException.NOT_ALLOWED_ERROR
                val msg = (err?.message as? String) ?: "Media capture request failed."
                onError(errName, msg)
                null
            }
        )
    }

    actual fun stopTrack(trackId: String) {
        js(
            "if (typeof window !== 'undefined') { " +
                "if (window.__genericUiCaptureAudioPipelines && window.__genericUiCaptureAudioPipelines[trackId]) { " +
                "var p = window.__genericUiCaptureAudioPipelines[trackId]; " +
                "p.stopped = true; " +
                "try { if (p.reader) p.reader.cancel(); } catch (_e) {} " +
                "try { if (p.node) { p.node.port.onmessage = null; p.node.disconnect(); } } catch (_e) {} " +
                "try { if (p.source) p.source.disconnect(); } catch (_e) {} " +
                "try { if (p.gain) p.gain.disconnect(); } catch (_e) {} " +
                "try { if (p.ctx && typeof p.ctx.close === 'function') p.ctx.close(); } catch (_e) {} " +
                "delete window.__genericUiCaptureAudioPipelines[trackId]; } " +
                "if (window.__genericUiCaptureTracks && window.__genericUiCaptureTracks[trackId]) { " +
                "window.__genericUiCaptureTracks[trackId].stop(); delete window.__genericUiCaptureTracks[trackId]; } }"
        )
    }

    actual fun setTrackEnabled(trackId: String, enabled: Boolean) {
        js(
            "if (typeof window !== 'undefined' && window.__genericUiCaptureTracks && window.__genericUiCaptureTracks[trackId]) { " +
                "window.__genericUiCaptureTracks[trackId].enabled = enabled; }"
        )
    }

    actual fun startAudioCapturePipeline(
        trackId: String,
        sampleRate: Int,
        channelCount: Int,
        onPcm16Frame: (sampleRate: Int, channelCount: Int, samples: ShortArray) -> Unit
    ) {
        val emitInt16: (Int, Int, dynamic) -> Unit = { sr, ch, int16Arr ->
            val len = (int16Arr?.length as? Number)?.toInt() ?: 0
            if (len > 0) {
                val samples = ShortArray(len)
                for (i in 0 until len) {
                    samples[i] = ((int16Arr[i] as Number).toInt()).toShort()
                }
                onPcm16Frame(sr, ch, samples)
            }
        }
        val workletSrc = CAPTURE_WORKLET_PROCESSOR_JS
        js(
            """
            (function() {
              if (typeof window === 'undefined') return;
              var tracks = window.__genericUiCaptureTracks;
              var track = tracks && tracks[trackId];
              if (!track || track.kind !== 'audio') return;
              var pipelines = (window.__genericUiCaptureAudioPipelines = window.__genericUiCaptureAudioPipelines || {});
              var pipeline = { stopped: false, reader: null, ctx: null, node: null, source: null, gain: null };
              pipelines[trackId] = pipeline;

              function startWorklet() {
                if (pipeline.stopped) return;
                var Ctor = window.AudioContext || window.webkitAudioContext;
                if (!Ctor || typeof AudioWorkletNode !== 'function' || typeof Blob !== 'function' || typeof URL === 'undefined' || typeof URL.createObjectURL !== 'function') {
                  return;
                }
                var ctx;
                try { ctx = new Ctor({ sampleRate: sampleRate }); } catch (_e) { ctx = new Ctor(); }
                pipeline.ctx = ctx;
                if (ctx.state === 'suspended' && typeof ctx.resume === 'function') {
                  try { ctx.resume(); } catch (_e) {}
                }
                var source = ctx.createMediaStreamSource(new MediaStream([track]));
                pipeline.source = source;
                var blob = new Blob([workletSrc], { type: 'application/javascript' });
                var blobUrl = URL.createObjectURL(blob);
                ctx.audioWorklet.addModule(blobUrl).then(function() {
                  URL.revokeObjectURL(blobUrl);
                  if (pipeline.stopped) {
                    try { if (typeof ctx.close === 'function') ctx.close(); } catch (_e) {}
                    return;
                  }
                  var targetCh = Math.max(1, Math.min(2, channelCount || 1));
                  var node = new AudioWorkletNode(ctx, 'genericui-pcm-capture', {
                    numberOfInputs: 1,
                    numberOfOutputs: 1,
                    channelCount: targetCh,
                    processorOptions: { channels: targetCh }
                  });
                  var gain = ctx.createGain();
                  gain.gain.value = 0;
                  node.port.onmessage = function(ev) {
                    if (!pipeline.stopped && ev && ev.data && ev.data.length > 0) {
                      emitInt16(ctx.sampleRate | 0, targetCh, ev.data);
                    }
                  };
                  source.connect(node);
                  node.connect(gain);
                  gain.connect(ctx.destination);
                  pipeline.node = node;
                  pipeline.gain = gain;
                }, function() {
                  URL.revokeObjectURL(blobUrl);
                });
              }

              if (typeof MediaStreamTrackProcessor === 'function') {
                try {
                  var processor = new MediaStreamTrackProcessor({ track: track });
                  var reader = processor.readable.getReader();
                  pipeline.reader = reader;
                  var firstRead = true;
                  function pump() {
                    if (pipeline.stopped) return;
                    reader.read().then(function(res) {
                      if (pipeline.stopped || !res || res.done) {
                        if (res && res.value && typeof res.value.close === 'function') res.value.close();
                        return;
                      }
                      var audioData = res.value;
                      var wasFirst = firstRead;
                      firstRead = false;
                      try {
                        var frames = audioData.numberOfFrames | 0;
                        var ch = Math.max(1, audioData.numberOfChannels | 0);
                        var sr = (audioData.sampleRate | 0) || sampleRate || 48000;
                        if (frames > 0) {
                          var targetCh = Math.max(1, Math.min(2, channelCount || ch));
                          var planar = [];
                          for (var c = 0; c < ch; c++) {
                            var plane = new Float32Array(frames);
                            audioData.copyTo(plane, { planeIndex: c, format: 'f32-planar' });
                            planar.push(plane);
                          }
                          var pcm16 = new Int16Array(frames * targetCh);
                          for (var f = 0; f < frames; f++) {
                            if (targetCh === 1) {
                              var sum = 0;
                              for (var ci = 0; ci < ch; ci++) sum += planar[ci][f];
                              var sv = Math.max(-1, Math.min(1, sum / ch));
                              pcm16[f] = Math.round(sv * 32767);
                            } else {
                              for (var co = 0; co < targetCh; co++) {
                                var sc = co < ch ? co : 0;
                                var svm = Math.max(-1, Math.min(1, planar[sc][f]));
                                pcm16[f * targetCh + co] = Math.round(svm * 32767);
                              }
                            }
                          }
                          emitInt16(sr, targetCh, pcm16);
                        }
                      } catch (_copyErr) {
                        if (wasFirst) {
                          if (typeof audioData.close === 'function') audioData.close();
                          try { reader.cancel(); } catch (_ce) {}
                          pipeline.reader = null;
                          startWorklet();
                          return;
                        }
                      }
                      if (typeof audioData.close === 'function') audioData.close();
                      pump();
                    }, function() {
                      if (!pipeline.stopped && firstRead) {
                        pipeline.reader = null;
                        startWorklet();
                      }
                    });
                  }
                  pump();
                  return;
                } catch (_procErr) {}
              }
              startWorklet();
            })();
            """
        )
    }

    actual fun installDeviceChangeListener(onChanged: () -> Unit) {
        if (!isMediaDevicesSupported()) return
        js("navigator.mediaDevices.addEventListener('devicechange', function() { onChanged(); })")
    }
}
