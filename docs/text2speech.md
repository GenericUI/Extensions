# GenericUI Text-to-Speech Extension (`:extensions:media:text2speech`)

> **Core Extensions Index**: [`docs/extensions.md`](../../docs/extensions.md) · **Remote Companion**: `:extensions:media:text2speech:remote`

`:extensions:media:text2speech` provides native OS text-to-speech synthesis across GenericUI targets while strictly obeying each platform's configured system default voice, language, rate, pitch, and volume whenever `SpeechOptions` fields are left `null`.

---

## 1. Gradle Configuration

```kotlin
genericui {
    extensions {
        text2speech()
        // Optional: automatically wires :extensions:media:text2speech:remote
        // remote()
    }
}
```

When enabled on Android, `Text2SpeechExtensionContributor` automatically emits `<queries><intent><action android:name="android.intent.action.TTS_SERVICE" /></intent></queries>` into the generated `AndroidManifest.xml` for Android 11+ (API 30+) engine discovery.

---

## 2. Public API (`com.nexustools.genericui.ext.text2speech`)

- **`Text2Speech`**: Entry point for probing runtime support (`isSupported()`, `capabilities()`, `requireSupported()`) and speaking via `defaultEngine()` (`speak(...)`, `speakAsync(...)`, `stop()`, `listVoices()`, `defaultVoice()`, `defaultSettings()`).
- **`Text2SpeechEngine`**: Stateful synthesis engine with non-throwing capability inspection (`isSupported`, `capabilities`, `status`) and fail-fast operations throwing `Text2SpeechUnsupportedException` whenever `!isSupported`.
- **`SpeechOptions`**: Nullable `voiceId`, `languageTag`, `rate`, `pitch`, `volume`, and `queueMode` (`QUEUE` / `FLUSH`). Leaving parameters `null` preserves OS defaults cleanly (and restores snapshotted OS defaults after overridden utterances on stateful engines).
- **`SpeechUtteranceHandle`**: Tracks `QUEUED -> SPEAKING -> COMPLETED / CANCELLED / ERROR` with `awaitCompletion()` and `cancel()`.

```kotlin
if (Text2Speech.isSupported()) {
    val handle = Text2Speech.speak("Hello using system defaults")
    handle.awaitCompletion()
}
```

---

## 3. Platform Backends & Runtime Detection

| Backend | Implementation | Runtime Probe & Default Settings |
| :--- | :--- | :--- |
| **Windows (`mingwX64`)** | SAPI 5 COM (`ISpVoice` / `SPCAT_VOICES` via `ole32.dll` STA worker) | Probes `CoCreateInstance(CLSID_SpVoice)`; snapshots & restores Windows Speech voice/rate/volume when `null` |
| **macOS / iOS / iPadOS** | Apple `AVFAudio.AVSpeechSynthesizer` | Checks `AVSpeechSynthesisVoice.speechVoices()`; leaves `voice`/`rate`/`pitchMultiplier`/`volume` at OS defaults when `null` |
| **Android** | `android.speech.tts.TextToSpeech` | Checks `TTS_SERVICE` package query + `OnInitListener`; honors `TTS_DEFAULT_RATE`/`TTS_DEFAULT_PITCH` & `defaultVoice`; `pause()`/`resume()` throw `UnsupportedBackendCapabilityException` |
| **Linux (GTK & KDE)** | `espeak-ng` -> `espeak` (`dlopen` `libespeak-ng.so.1`/`libespeak.so.1` or CLI fallback) | Returns `isSupported = false` and throws `Text2SpeechUnsupportedException` if neither `espeak-ng` nor `espeak` is installed; omits flags / restores parameters when `null` |
| **Web (`js`, `wasmJs`)** | W3C `window.speechSynthesis` | Probes `window.speechSynthesis` + `SpeechSynthesisUtterance`; leaves unset overrides to browser/OS defaults |
| **Swing (`jvm`)** | Host-native dispatcher (`System.Speech` SAPI on Windows, `/usr/bin/say` on macOS, `espeak-ng`/`espeak` on Linux) | Probes host driver at runtime; throws `Text2SpeechUnsupportedException` on unsupported hosts |
| **Curses (`curses`)** | `UnsupportedText2SpeechProvider` | Always `isSupported = false`; every operational call throws `Text2SpeechUnsupportedException` |
| **Remote (`:remote`)** | `Text2SpeechRemoteExtension` | Relays `SpeechOptions` and reflects connected client capabilities/support over `:extensions:ui:remote` |
