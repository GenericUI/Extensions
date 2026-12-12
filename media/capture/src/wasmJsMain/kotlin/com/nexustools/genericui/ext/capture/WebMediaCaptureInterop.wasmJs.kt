@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.nexustools.genericui.ext.capture

@JsFun("() => typeof navigator !== 'undefined' && !!navigator && !!navigator.mediaDevices && typeof navigator.mediaDevices.getUserMedia === 'function'")
private external fun wasmIsMediaDevicesSupported(): Boolean

@JsFun("() => typeof navigator !== 'undefined' && !!navigator && !!navigator.mediaDevices && typeof navigator.mediaDevices.getDisplayMedia === 'function'")
private external fun wasmIsDisplayMediaSupported(): Boolean

@JsFun("() => (typeof window !== 'undefined' && window.__genericUiCaptureDevices) ? String(window.__genericUiCaptureDevices) : ''")
private external fun wasmGetCachedDevices(): String

@JsFun("""(onComplete) => {
    if (typeof navigator === 'undefined' || !navigator || !navigator.mediaDevices || typeof navigator.mediaDevices.enumerateDevices !== 'function') {
        onComplete('');
        return;
    }
    navigator.mediaDevices.enumerateDevices().then(
        (devs) => {
            const rows = [];
            for (let i = 0; i < (devs ? devs.length : 0); i++) {
                const d = devs[i]; if (!d) continue;
                rows.push(String(d.deviceId || '') + '\u001F' + String(d.kind || '') + '\u001F' + String(d.label || '') + '\u001F' + String(d.groupId || ''));
            }
            const enc = rows.join('\u001E');
            if (typeof window !== 'undefined') window.__genericUiCaptureDevices = enc;
            onComplete(enc);
        },
        () => onComplete('')
    );
}""")
private external fun wasmRefreshDevices(onComplete: (String) -> Unit)

@JsFun("""(audio, video, audioDeviceId, videoDeviceId, width, height, frameRate, facingMode, sampleRate, channelCount, onSuccess, onError) => {
    if (typeof navigator === 'undefined' || !navigator || !navigator.mediaDevices || typeof navigator.mediaDevices.getUserMedia !== 'function') {
        onError('NotSupportedError', 'navigator.mediaDevices.getUserMedia is unavailable.');
        return;
    }
    const c = {};
    if (audio) {
        const a = {};
        if (audioDeviceId) a.deviceId = audioDeviceId;
        if (sampleRate > 0) a.sampleRate = sampleRate;
        if (channelCount > 0) a.channelCount = channelCount;
        c.audio = a;
    } else {
        c.audio = false;
    }
    if (video) {
        const v = {};
        if (videoDeviceId) v.deviceId = videoDeviceId;
        if (width > 0) v.width = width;
        if (height > 0) v.height = height;
        if (frameRate > 0) v.frameRate = frameRate;
        if (facingMode) v.facingMode = facingMode;
        c.video = v;
    } else {
        c.video = false;
    }
    navigator.mediaDevices.getUserMedia(c).then(
        (stream) => {
            const tracks = stream.getTracks();
            const map = (typeof window !== 'undefined') ? (window.__genericUiCaptureTracks = window.__genericUiCaptureTracks || {}) : {};
            const rows = [];
            for (let i = 0; i < tracks.length; i++) {
                const t = tracks[i]; if (!t) continue;
                const id = String(t.id || ('web-track-' + i));
                map[id] = t;
                const s = (typeof t.getSettings === 'function') ? (t.getSettings() || {}) : {};
                rows.push(id + '\u001F' + String(t.kind || 'audio') + '\u001F' + String(t.label || '') + '\u001F' + String(s.deviceId || '') + '\u001F' + String(s.sampleRate || 48000) + '\u001F' + String(s.channelCount || 1) + '\u001F' + String(s.width || 0) + '\u001F' + String(s.height || 0) + '\u001F' + String(s.frameRate || 30));
            }
            onSuccess(rows.join('\u001E'));
        },
        (err) => onError(String((err && err.name) || 'NotAllowedError'), String((err && err.message) || 'getUserMedia failed'))
    );
}""")
private external fun wasmRequestUserMedia(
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
    onSuccess: (String) -> Unit,
    onError: (String, String) -> Unit
)

@JsFun("""(video, audio, width, height, frameRate, onSuccess, onError) => {
    if (typeof navigator === 'undefined' || !navigator || !navigator.mediaDevices || typeof navigator.mediaDevices.getDisplayMedia !== 'function') {
        onError('NotSupportedError', 'navigator.mediaDevices.getDisplayMedia is unavailable.');
        return;
    }
    const c = { audio: !!audio };
    if (video) {
        const v = {};
        if (width > 0) v.width = width;
        if (height > 0) v.height = height;
        if (frameRate > 0) v.frameRate = frameRate;
        c.video = v;
    } else {
        c.video = true;
    }
    navigator.mediaDevices.getDisplayMedia(c).then(
        (stream) => {
            const tracks = stream.getTracks();
            const map = (typeof window !== 'undefined') ? (window.__genericUiCaptureTracks = window.__genericUiCaptureTracks || {}) : {};
            const rows = [];
            for (let i = 0; i < tracks.length; i++) {
                const t = tracks[i]; if (!t) continue;
                const id = String(t.id || ('web-display-' + i));
                map[id] = t;
                const s = (typeof t.getSettings === 'function') ? (t.getSettings() || {}) : {};
                rows.push(id + '\u001F' + String(t.kind || 'video') + '\u001F' + String(t.label || '') + '\u001F' + String(s.deviceId || '') + '\u001F' + String(s.sampleRate || 48000) + '\u001F' + String(s.channelCount || 1) + '\u001F' + String(s.width || 0) + '\u001F' + String(s.height || 0) + '\u001F' + String(s.frameRate || 30));
            }
            onSuccess(rows.join('\u001E'));
        },
        (err) => onError(String((err && err.name) || 'NotAllowedError'), String((err && err.message) || 'getDisplayMedia failed'))
    );
}""")
private external fun wasmRequestDisplayMedia(
    video: Boolean,
    audio: Boolean,
    width: Int,
    height: Int,
    frameRate: Double,
    onSuccess: (String) -> Unit,
    onError: (String, String) -> Unit
)

@JsFun("(trackId) => { if (typeof window !== 'undefined' && window.__genericUiCaptureTracks && window.__genericUiCaptureTracks[trackId]) { window.__genericUiCaptureTracks[trackId].stop(); delete window.__genericUiCaptureTracks[trackId]; } }")
private external fun wasmStopTrack(trackId: String)

@JsFun("(trackId, enabled) => { if (typeof window !== 'undefined' && window.__genericUiCaptureTracks && window.__genericUiCaptureTracks[trackId]) { window.__genericUiCaptureTracks[trackId].enabled = !!enabled; } }")
private external fun wasmSetTrackEnabled(trackId: String, enabled: Boolean)

@JsFun("(onChanged) => { if (typeof navigator !== 'undefined' && navigator && navigator.mediaDevices && typeof navigator.mediaDevices.addEventListener === 'function') { navigator.mediaDevices.addEventListener('devicechange', () => onChanged()); } }")
private external fun wasmInstallDeviceChangeListener(onChanged: () -> Unit)

internal actual object WebMediaCaptureInterop {
    actual fun isMediaDevicesSupported(): Boolean = wasmIsMediaDevicesSupported()
    actual fun isDisplayMediaSupported(): Boolean = wasmIsDisplayMediaSupported()
    actual fun enumerateCachedDevicesEncoded(): String = wasmGetCachedDevices()
    actual fun refreshDevices(onComplete: (encoded: String) -> Unit) = wasmRefreshDevices(onComplete)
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
    ) = wasmRequestUserMedia(
        audio,
        video,
        audioDeviceId,
        videoDeviceId,
        width,
        height,
        frameRate,
        facingMode,
        sampleRate,
        channelCount,
        onSuccess,
        onError
    )

    actual fun requestDisplayMedia(
        video: Boolean,
        audio: Boolean,
        width: Int,
        height: Int,
        frameRate: Double,
        onSuccess: (tracksEncoded: String) -> Unit,
        onError: (errorName: String, message: String) -> Unit
    ) = wasmRequestDisplayMedia(video, audio, width, height, frameRate, onSuccess, onError)

    actual fun stopTrack(trackId: String) = wasmStopTrack(trackId)
    actual fun setTrackEnabled(trackId: String, enabled: Boolean) = wasmSetTrackEnabled(trackId, enabled)
    actual fun installDeviceChangeListener(onChanged: () -> Unit) = wasmInstallDeviceChangeListener(onChanged)
}
