# Leo Assistant

**Leo Assistant** is a deterministic, local-first native Android personal assistant built with Kotlin and Jetpack Compose—inspired by the classic, fast, practical smartphone assistant experience, with **zero generative AI, zero LLMs, zero cloud command interpretation, and zero conversation history**.

## Highlights
- **Two Integrated Experiences**:
  - **Compact Floating Assistant** (`WindowManager` overlay when enabled, plus seamless `AssistantSheetActivity` fallback and Android `VoiceInteractionSession` support) with drag-up-to-expand, drag-down-to-collapse, swipe-to-dismiss, voice, and typing.
  - **Fullscreen Leo App** with Home dashboard, Search & Offline OCR, Explore Commands, Easter Eggs collection, and an 11-category searchable Settings Centre.
- **100% Offline Voice & OCR**:
  - **Speech Recognition**: Bundled Apache-2.0 **Vosk** offline English model (`vosk-model-small-en-us-0.15`) + optional Android On-Device `SpeechRecognizer` (API 31+/33+) with zero cloud fallback.
  - **Text-to-Speech**: System Android TTS engine/voice selector (strictly distinguishing online vs. offline voices) + optional MIT-licensed **Piper VITS** local voice packs powered by `sherpa-onnx`.
  - **On-Device OCR**: CameraX + Photo/Document Picker + bundled ML Kit Text Recognition (`16.0.1`).
- **Deterministic Command Engine**:
  - Multi-intent splitting, ambiguity clarification, in-session memory cleared on dismiss, contextual permissions, and real Android executions for device controls, alarms/timers/stopwatch, local reminders, contacts/calls/SMS/WhatsApp, installed apps, math/unit conversions, weather/web search, maps, and 24+ functional & secret Easter eggs.

## Build & Test
```powershell
.\gradlew.bat testDebugUnitTest
.\gradlew.bat assembleDebug
```
Debug APK output: `app\build\outputs\apk\debug\app-debug.apk`.

Install onto a connected Android 14 device via ADB:
```powershell
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

See [docs/PRODUCT_SPEC.md](docs/PRODUCT_SPEC.md), [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md), [docs/COMMAND_CATALOG.md](docs/COMMAND_CATALOG.md), [docs/SETTINGS_CATALOG.md](docs/SETTINGS_CATALOG.md), [docs/EASTER_EGGS.md](docs/EASTER_EGGS.md), [docs/PERMISSIONS.md](docs/PERMISSIONS.md), [docs/OFFLINE_SUPPORT.md](docs/OFFLINE_SUPPORT.md), and [docs/TESTING.md](docs/TESTING.md).
