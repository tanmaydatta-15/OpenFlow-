# OpenFlow

Standalone, 100% offline-first Android keyboard (`InputMethodService`) and voice-typing IME built with pure Android Views/XML (`arm64-v8a`, `minSdk 26`, `targetSdk 35`, R8 minified & resource-shrunk).

Repository: <https://github.com/tanmaydatta-15/OpenFlow->

## Privacy Guarantee

- **Zero `INTERNET` permission** — enforced in `AndroidManifest.xml` with `tools:node="remove"` so keystrokes, clipboard entries, and 16 kHz microphone audio never leave the device.
- **On-device storage only** — preferences (`openflow_prefs`), local clipboard history (`openflow_clipboard`), personal dictionary, and imported TinyASR packs stay in app-private storage.

## Features

- **Cream & Darkmatter OLED Themes**: Warm paper-light and pure `#000000` true-black themes with optional **Match Dark Mode**.
- **Full Typing Keyboard**:
  - QWERTY layout with optional number row, shift/caps lock, `?123` symbols, dynamic Enter/Send key, and adjustable keyboard size (`85%`–`120%`).
  - Auto-capitalize, double-space period, long-press top row for numbers/punctuation, long-press keys for accented letters, swipe-left on backspace to delete whole words, and spacebar cursor-sliding.
  - Built-in emoji picker page and local clipboard history drawer.
  - Independent haptics and soft key sound controls.
- **Offline Voice Dictation (`TinyASR`)**:
  - Tap-to-speak (adjustable `0.5s`–`3.0s` pause auto-stop) and Hold-to-speak modes.
  - 4 live RMS-driven animated wave styles: `Squiggles`, `Cursive`, `Script`, and `Ribbon`.
  - In-app file picker to import local `.tzf` language packs and `.onnx` Silero VAD models without internet access.
  - Offline **Smart Cleanup** (`TextPolisher`) with filler removal, spoken punctuation, personal dictionary casing/terms, optional preview strip, and one-tap **Undo / Raw / Fix** toggle.

## App Identity

- **App Name**: `OpenFlow`
- **Application ID**: `com.tanmaydatta.openflow`
- **Internal Namespace**: `com.tanmaydatta.openwhispr` (kept stable to preserve existing Kotlin & native TinyASR JNI bindings)
- **Target ABI**: `arm64-v8a`

## Building Locally

```bash
./gradlew :app:assembleDebug :app:testDebugUnitTest --no-daemon
```

Release APKs (`OpenFlow-arm64-v8a.apk`) are built automatically via GitHub Actions (`.github/workflows/release-apk.yml`), which compiles `TelegramMessenger/TinyASR` (`c-api`) for `arm64-v8a`, enables R8 minification & resource shrinking, and publishes the signed release artifact.

## Updating Your Local Git Remote

If you are working from an existing local checkout, point `origin` to the OpenFlow repository:

```bash
git remote set-url origin https://github.com/tanmaydatta-15/OpenFlow-.git
```

## License

See repository settings on [GitHub](https://github.com/tanmaydatta-15/OpenFlow-) for licensing details.
