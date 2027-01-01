<div align="center">

<img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="96" height="96" alt="OpenFlow Logo" />

# OpenFlow

**Privacy-first, offline-only Android keyboard with live wave dictation powered by TinyASR.**

![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B-2056DF?style=flat-square)
![ABI](https://img.shields.io/badge/ABI-arm64--v8a-1C1B18?style=flat-square)
![Internet Permission](https://img.shields.io/badge/Internet%20Permission-None-2E7D4F?style=flat-square)
![Built With](https://img.shields.io/badge/Built%20With-Kotlin%20%2B%20Views%2FXML-1C1B18?style=flat-square)

</div>

Repository: [https://github.com/tanmaydatta-15/OpenFlow-](https://github.com/tanmaydatta-15/OpenFlow-)

---

## Privacy Guarantee

- **Zero `INTERNET` permission** — explicitly stripped in `AndroidManifest.xml` using `tools:node="remove"` so Android enforces that OpenFlow can never open a network connection.
- **Strictly on-device storage** — preferences (`openflow_prefs`), local clipboard history (`openflow_clipboard`), personal dictionary entries, 16 kHz microphone audio, and imported TinyASR language packs remain exclusively inside app-private storage.

## Key Features

- **Minimal Typewriter Themes:** `Cream` (warm off-white paper `#F5F2EB`) and `Darkmatter` (pure `#000000` OLED) with automatic **Match Dark Mode** support.
- **Minimal Typing Keyboard:** Full 4-row QWERTY layout (`8dp` rounded keycaps, `5dp`/`8dp` gutters), optional number row, `?123` / `=\<` symbol pages, spacebar cursor-sliding, swipe-left backspace whole-word delete, long-press alternates and accents, built-in emoji picker, adjustable keyboard size (`85%`–`120%`), sounds with softness slider, and haptics.
- **Offline Voice Dictation (`TinyASR`):** Tap-to-speak and hold-to-speak modes, adjustable silence auto-stop (`0.5s`–`3.0s`), flush `48dp` top bar that morphs smoothly into 4 live RMS-driven Canvas wave styles (`Squiggles`, `Cursive`, `Script`, `Ribbon`), offline **Smart Cleanup** (`TextPolisher`), spoken punctuation commands, personal dictionary casing, optional preview strip, Raw/Fix undo toggle, and in-app SAF model pack importer (`.tzf` / `.onnx` / `.bin`).
- **Local Clipboard Drawer:** Pin important clips, paste in one tap, delete individual items, or clear unpinned history strictly offline.
- **Guided Onboarding & Grouped Settings:** Calm 6-step onboarding flow (language, privacy notice, live Cream vs Darkmatter preview, keyboard activation, microphone prompt, wave picker), replayable anytime from airy grouped Settings with a borderless typewriter test sandbox.

## Architecture: Hybrid Kotlin + Rust (TinyASR)

OpenFlow pairs a lightweight pure Android Views/XML UI (`com.tanmaydatta.openflow`) with a native C++/JNI bridge (`app/src/main/cpp/`) designed to load the **TinyASR** Rust speech-to-text engine (`libtinyasr.so`) dynamically at runtime via `dlopen`:

- **Kotlin / Android Views Layer:** Handles keyboard rendering, touch ergonomics, audio capture (`AudioRecord`, 16 kHz mono PCM), `TextPolisher`, local clipboard, onboarding, and grouped Settings with zero Compose runtime overhead.
- **Native Rust / C-API Layer (`TinyASR`):** Optional `arm64-v8a` native library compiled from [`dkaraush/tinyasr`](https://github.com/dkaraush/tinyasr) with `--features c-api`. CI gracefully builds and packages OpenFlow even if the optional native Rust rebuild falls back, printing exact compiler output without blocking APK releases.

## Installation & Setup

1. Download **`OpenFlow-arm64-v8a.apk`** from [Releases](https://github.com/tanmaydatta-15/OpenFlow-/releases) and install it on an `arm64-v8a` device running Android 8.0 (`minSdk 26`) or newer.
2. Open **OpenFlow** and step through the 6-step onboarding (or use **Keyboard Setup** in Settings):
   - Enable **OpenFlow** in Android System Keyboard Settings.
   - Select **OpenFlow** as your active input method.
   - Grant **Microphone** permission for offline 16 kHz voice capture.
3. *(Optional for voice dictation)* Download a compatible TinyASR language pack from [Hugging Face (`TelegramMessenger/TinyASR`)](https://huggingface.co/TelegramMessenger/TinyASR) and import the local `.tzf`, `.onnx`, or `.bin` file in **Settings → Dictation (TinyASR) → Import TinyASR Model Pack**.

## Building From Source

### Prerequisites
- **JDK 17**
- **Android SDK** (`compileSdk 36`, `build-tools 36.0.0`, `NDK 28.2.13676358`, `CMake 3.22.1`)
- *(Optional)* **Rust toolchain** (`aarch64-linux-android`) + `cargo-ndk` to compile the native TinyASR library from [`https://github.com/dkaraush/tinyasr`](https://github.com/dkaraush/tinyasr)

### Local Build
```bash
git clone https://github.com/tanmaydatta-15/OpenFlow-.git
cd OpenFlow-
./gradlew :app:assembleDebug --no-daemon
```

### Automated Release CI
Pushing to `main` (or triggering manually) runs `.github/workflows/release-apk.yml`, which sets up JDK 17, Android SDK/NDK/CMake, optionally compiles `dkaraush/tinyasr` for `arm64-v8a` (`continue-on-error: true` with clean fallback), verifies the toolchain and signing keystore, builds the R8-minified and resource-shrunk `OpenFlow-arm64-v8a.apk`, uploads the workflow artifact, and publishes the GitHub Release asset automatically.

## License

See repository settings on [GitHub](https://github.com/tanmaydatta-15/OpenFlow-) for licensing details.
