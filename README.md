<div align="center">
<p><img src="docs/assets/app-icon.png" width="112" height="112" alt="OneTap Voice" /></p>
<h1>OneTap Voice</h1>

<p><strong>A voice keyboard that never leaves your phone.</strong><br />Tap the capsule, speak, and the text is already in the field — no network, no round trip, no account.</p>

<p>
  <img src="https://img.shields.io/badge/Platform-Android%208.0%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Android 8.0+" />
  <img src="https://img.shields.io/badge/Kotlin%20%2B%20Rust-JNI-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin + Rust" />
  <img src="https://img.shields.io/badge/Inference-100%25%20on--device-FF5A36?style=for-the-badge" alt="100% on-device" />
  <img src="https://img.shields.io/badge/Network-no%20permission-18181B?style=for-the-badge" alt="No network permission" />
</p>

<p>
  <a href="https://github.com/jimk2024/OneTap-Voice/stargazers"><img src="https://img.shields.io/github/stars/jimk2024/OneTap-Voice?style=for-the-badge&logo=github&label=Stars&color=FF5A36" alt="Stars" /></a>
  <a href="https://github.com/jimk2024/OneTap-Voice/forks"><img src="https://img.shields.io/github/forks/jimk2024/OneTap-Voice?style=for-the-badge&logo=github&label=Forks&color=18181B" alt="Forks" /></a>
  <a href="https://github.com/jimk2024/OneTap-Voice/issues"><img src="https://img.shields.io/github/issues/jimk2024/OneTap-Voice?style=for-the-badge&logo=github&label=Issues" alt="Issues" /></a>
  <a href="https://github.com/jimk2024/OneTap-Voice/commits/main"><img src="https://img.shields.io/github/last-commit/jimk2024/OneTap-Voice?style=for-the-badge&logo=github&label=Last%20commit" alt="Last commit" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPL--3.0-3DA639?style=for-the-badge&logo=gnu&logoColor=white" alt="GPL-3.0" /></a>
</p>

<p>
  <a href="README.zh-CN.md">简体中文</a> ·
  <a href="#screenshots">Screenshots</a> ·
  <a href="#how-it-works">How it works</a> ·
  <a href="#quick-start">Build</a> ·
  <a href="https://github.com/jimk2024/OneTap-Voice/issues">Issues</a>
</p>
</div>

## Powered by TinyASR

> [!IMPORTANT]
> **All speech recognition in this project is done by the open-source TinyASR model — none of the acoustic or language modelling is ours.** OneTap Voice is the Android keyboard, the audio pipeline and the JNI/Rust bridge around it.

| Component | Detail |
|---|---|
| Recognizer | [TinyASR](https://github.com/TelegramMessenger/TinyASR) by Telegram Messenger |
| Architecture | Zipformer2 streaming encoder-decoder + full-context second pass + Silero VAD |
| Bundled model | `zh.tzf.gz` — quantized TinyASR model for Chinese (`zh-Hans` + `zh-Hant`), 37 MB, running on-device. English shares its vocabulary, so English dictation works too |
| Runtime | [`tinyasr`](https://crates.io/crates/tinyasr) 0.1 crate, cross-compiled to `arm64-v8a` / `x86_64` |
| License | runtime: GPL-3.0-or-later · model: TinyASR’s own license exception |

What this repository adds on top of it: the input-method UI in Compose, the 16 kHz capture and streaming feed that keeps the audio thread non-blocking, the JNI bridge with cross-thread partial callbacks, model installation, and the two-pass commit/composing logic.

If you only care about recognition quality, credit and issues belong upstream in the TinyASR repository; if the keyboard behaves oddly, it is ours.

## Screenshots

<table>
<tr>
<td width="50%" valign="top">
<p align="center"><strong>Idle — one capsule in the middle</strong></p>
<img src="docs/assets/keyboard-idle.png" alt="Idle keyboard" />
</td>
<td width="50%" valign="top">
<p align="center"><strong>Recording — the brand capsule, live waveform</strong></p>
<img src="docs/assets/keyboard-recording.png" alt="Recording keyboard" />
</td>
</tr>
</table>

<table>
<tr>
<td width="50%" valign="top">
<p align="center"><strong>Settings (English)</strong></p>
<img src="docs/assets/settings-en.png" alt="Settings in English" />
</td>
<td width="50%" valign="top">
<p align="center"><strong>Settings (中文)</strong></p>
<img src="docs/assets/settings-zh.png" alt="Settings in Chinese" />
</td>
</tr>
</table>

<details>
<summary><strong>More screenshots</strong></summary>

<table>
<tr>
<td width="50%" valign="top">
<p align="center"><strong>Launcher — Orange capsule on a dark adaptive icon</strong></p>
<img src="docs/assets/launcher.png" alt="App icon in the launcher" />
</td>
<td width="50%" valign="top">
<p align="center"><strong>Recording state, full panel</strong></p>
<img src="docs/assets/keyboard-recording.png" alt="Recording keyboard, full panel" />
</td>
</tr>
</table>
</details>

## Why OneTap Voice?

Typing Chinese on a phone keyboard is a two-handed, eyes-down job. Speech is faster — but almost every voice keyboard sends your audio to a server, which means a network round trip, a privacy trade, and a failure mode the moment you are on a plane or in a basement.

OneTap Voice removes the round trip. A 37 MB quantized Chinese model (TinyASR) runs inside the keyboard process, decodes while you speak, and writes the text into whatever app you are in. The app has **no `INTERNET` permission at all** — not a promise in a policy, an impossibility at the manifest level.

The keyboard itself is deliberately minimal: one capsule in the middle, two round buttons on the side, a gear in the corner. Nothing else moves, and the panel never changes height, so the app behind it never jumps while you talk.

## Features

- **🟠 One capsule, three states** — idle, recording, polishing. The recording state is the app's own logo: an orange capsule with a live waveform.
- **🖐️ Tap or hold** — tap once to start and once more to stop, or hold the capsule and release to send. Switchable, remembered across sessions.
- **↩️ Swipe up to cancel** — while holding, slide up past 56 dp and the capsule flips to “Release to cancel”. Let go and nothing is written.
- **⌨️ Text appears as you speak** — the first pass streams partials straight into the input field through `setComposingText`, so long dictation never gets clipped by the keyboard.
- **✨ Second pass polishing** — releasing the capsule runs a full-context pass for punctuation and corrections, then commits with `commitText`.
- **🔒 No network, no analytics** — no `INTERNET` permission. Audio is captured, decoded and discarded on the device.
- **🎨 Two palettes** — orange/white (default) and black/green, applied without changing layout or sizes.
- **🤚 Left / right hand** — right-hand mode mirrors the side buttons across the centre line.
- **⚙️ Gear in the corner** — jumps straight to settings from any app.
- **🗣️ Chinese and English dictation** — the bundled model is Chinese-first (`zh-Hans` + `zh-Hant`); English runs through the same vocabulary and comes back already punctuated and capitalised.
- **🌏 English and Chinese UI** — follows the system language automatically.
- **📴 Fully offline model install** — the model ships in the APK and is unpacked into private storage on first launch.

### Two ways to talk

The same capsule has to communicate two different contracts, so the difference is layered instead of hidden behind a menu:

| | Hold mode | Tap mode |
|---|---|---|
| Idle label | `Hold to talk` | `Tap to talk` |
| While recording | Waveform only — the capsule stays a pure logo | Waveform plus a small white **stop square** on the right |
| Footer hint | `Release to send` | `Tap again to stop` |
| How it ends | Release the finger | Tap the capsule again |
| Cancel | Swipe up before releasing | — |

## How it works

```mermaid
flowchart LR
    A["AudioRecord<br/>16 kHz · mono · PCM16"] --> B["20 ms frames<br/>RMS → 0..1 amplitude"]
    B --> C["JNI bridge<br/>libtinyasr_jni.so"]
    C --> D["TinyASR runtime<br/>libtinyasr_android.so<br/>Zipformer2 streaming + Silero VAD"]
    D -->|partials| E["setComposingText<br/>live draft in the field"]
    D -->|finish| F["Full-context second pass<br/>punctuation and fixes"]
    F --> G["commitText<br/>final text on screen"]
```

1. **Capture.** `AudioRecorderManager` reads 16 kHz / mono / PCM 16-bit from `AudioRecord` in 20 ms frames, computes RMS, maps it to `0..1` for the waveform, and forwards the frame to the engine.
2. **Feed without blocking.** `tinyasr_feed()` only converts `i16 → f32` and enqueues; decoding happens on the Rust recognizer thread. The audio thread never waits for the decoder, so the UI stays smooth.
3. **Stream.** The first pass emits `Commit` / `Replace` / `Partial` events. They are folded into one cumulative draft string and pushed to Kotlin through a JNI callback, which replaces the composing region — cumulative text means no duplication, even if the decoder rewrites earlier words.
4. **Polish.** `finish()` drains the queue, runs the full-context second pass, returns the final text, and the service commits it over the composing draft.
5. **Stay quiet.** Every notice (missing permission, no speech detected, model still loading) reuses the single footer line and clears itself after 2.5 s, so the panel height is constant in every state.

## Tech stack

| Layer | Choice |
|---|---|
| UI | Jetpack Compose (BOM 2024.09.03), Material 3, custom theme |
| Keyboard framework | `InputMethodService` + `LifecycleOwner` / `SavedStateRegistryOwner` bridge for Compose |
| Audio | `AudioRecord`, 16 kHz, mono, PCM 16-bit, 20 ms frames |
| Native bridge | C++ JNI layer, `libtinyasr_jni.so` |
| ASR runtime | Rust, [`tinyasr`](https://crates.io/crates/tinyasr) 0.1 — Zipformer2 streaming + full-context second pass + Silero VAD |
| Build | AGP 8.7.2, Kotlin 2.0.21, Gradle 8.11.1, JDK 17, NDK 28 |
| SDK | `minSdk` 26 · `targetSdk` 35 · ABIs `arm64-v8a`, `x86_64` |

## Project structure

```
onekey/
├── app/src/main/
│   ├── java/com/example/onetapvoice/
│   │   ├── OneTapImeService.kt        # IME lifecycle, state machine, commit/composing
│   │   ├── OneTapVoiceKeyboard.kt     # Compose panel: capsule, buttons, footer, gestures
│   │   ├── AudioRecorderManager.kt    # AudioRecord + RMS amplitude flow
│   │   ├── TinyAsrEngine.kt           # engine interface + NativeTinyAsrEngine
│   │   ├── AsrEngineProvider.kt       # picks the engine once model + libs exist
│   │   ├── ModelInstaller.kt          # unpacks assets/*.gz into filesDir
│   │   ├── KeyboardPalette.kt         # orange-white / black-green
│   │   ├── HandMode.kt                # left / right hand preference
│   │   └── MainActivity.kt            # onboarding + settings
│   ├── cpp/tinyasr_jni.cpp            # JNI symbols, callback plumbing
│   ├── assets/tinyasr/                # zh.tzf.gz (37 MB) + silero_vad.onnx.gz
│   └── res/                           # values (EN), values-zh (中文), icons
├── native/
│   ├── tinyasr-android/               # Rust cdylib wrapping the tinyasr crate
│   └── build-android.ps1              # cargo cross-compile → NDK clang++ for JNI
└── docs/assets/                       # screenshots used by this README
```

## Quick start

### Get the code

```bash
git clone https://github.com/jimk2024/OneTap-Voice.git
cd OneTap-Voice
```

### Prerequisites

- JDK 17 and Android SDK 35
- NDK 28 (`$ANDROID_HOME/ndk/28.0.13004108`)
- Rust **stable ≥ 1.89** — the `tinyasr` crate enables AVX-512 target features
- Android targets installed:

```bash
rustup target add aarch64-linux-android x86_64-linux-android
```

### Build

```bash
# 1. Native libraries (written into app/src/main/jniLibs/)
powershell -File native/build-android.ps1            # arm64-v8a only
powershell -File native/build-android.ps1 -Abi all   # + x86_64 for emulators

# 2. APK
./gradlew assembleDebug
# → app/build/outputs/apk/debug/app-debug.apk  (≈ 68 MB, model included)
```

The model files are checked into `app/src/main/assets/tinyasr/`:

| File | Size | Purpose |
|---|---|---|
| `zh.tzf.gz` | 37 MB | Quantized Chinese acoustic + language model |
| `silero_vad.onnx.gz` | 1.9 MB | Voice activity detection |

`ModelInstaller` unpacks them into private storage on first launch (streaming, `.part` → atomic rename), so the APK’s compressed copy is never re-read afterwards.

### Run

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk

# enable and select the keyboard
adb shell ime enable com.example.onetapvoice/.OneTapImeService
adb shell ime set    com.example.onetapvoice/.OneTapImeService

# microphone permission
adb shell pm grant com.example.onetapvoice android.permission.RECORD_AUDIO
```

Then open any text field. First launch asks for the microphone and walks through the three system steps; after that the gear in the keyboard corner goes straight back to that page.

## Adding another language

TinyASR ships several multilingual models. Drop any `*.tzf.gz` next to the Chinese one, then point the provider at it:

```kotlin
// AsrEngineProvider.kt
private val MODEL_ASSET = "en-es-it-pt.tzf.gz"
private val LANGUAGES = listOf("en", "es", "it", "pt")
```

A wrong language code is not fatal — the engine falls back to every language the model declares.

## Notes on performance

Measured on an x86_64 emulator (so treat these as ballpark, not benchmarks):

- model load ≈ 0.5–0.9 s, done in the background when the keyboard is created
- 2 decode threads, `low_cpu` profile, 640 ms streaming chunk
- APK 68.4 MB; the model is stored uncompressed to avoid a second copy at runtime

**Recognition accuracy has not been benchmarked in this repository** — the emulator has no microphone input, so end-to-end transcription must be verified on a real device.

## Privacy

- No `INTERNET` permission in the manifest, so the app cannot phone home even if it wanted to.
- Audio exists only in RAM: captured → decoded → discarded. Nothing is written to disk.
- No analytics, no crash reporting, no identifiers.

## Limitations

- Only the Chinese model is bundled. English works because it shares that model's vocabulary — there is no dedicated English model, so English accuracy is not benchmarked.
- No punctuation editing UI — the second pass decides punctuation.
- No swipe typing, no clipboard tools, no emoji panel. It is a voice key, not a full keyboard.
- The project is GPL-3.0 and the recognizer is GPL-3.0-or-later, so a closed-source build is not an option without swapping the engine behind `TinyAsrEngine`.

## License

[GPL-3.0](LICENSE) © 2026 [jimk2024](https://github.com/jimk2024)

This project is distributed under the GNU General Public License v3.0 — the same license family as the recognizer it wraps, so there is no mixed-licensing gap to reason about.

Third-party components:

| Component | License |
|---|---|
| [`tinyasr`](https://crates.io/crates/tinyasr) runtime | GPL-3.0-or-later |
| Chinese model `zh.tzf.gz` | TinyASR model distribution, own license exception — review before redistributing |
| [Silero VAD](https://github.com/snakers4/silero-vad) | MIT |
| Jetpack Compose, Material Icons | Apache-2.0 |

Attribution: the recognition stack is the work of [Telegram Messenger’s TinyASR](https://github.com/TelegramMessenger/TinyASR); see [Powered by TinyASR](#powered-by-tinyasr) for the exact boundary between upstream and this repository.

## Acknowledgements

- **[TinyASR](https://github.com/TelegramMessenger/TinyASR)** — the recognizer behind every word this keyboard types: Zipformer2 streaming decoding, the full-context second pass, the quantized Chinese model and its Rust runtime are all upstream work by Telegram Messenger.
- [Silero VAD](https://github.com/snakers4/silero-vad) for the voice activity model.
- The Compose team for an input method that is genuinely pleasant to build.
