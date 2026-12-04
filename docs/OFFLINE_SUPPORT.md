# Leo Assistant — Offline Architecture & Local Models

## 1. Speech Recognition (Strictly Zero Cloud Fallback)
Leo intentionally refuses to route speech through online recognition APIs:
1. **Bundled Vosk Offline Engine (Default)**:
   - Library: `com.alphacephei:vosk-android:0.3.75` (Apache 2.0, 16KB page-aligned native JNA).
   - Model: `vosk-model-small-en-us-0.15` (Apache 2.0, ~41 MB compressed / ~67 MB unpacked into `filesDir/vosk-model`).
   - Behavior: Initializes lazily on first voice activation or test; supports streaming partial transcription, end-of-speech timeout, and immediate audio release on stop/destroy.
2. **Android On-Device SpeechRecognizer (Optional)**:
   - Uses `SpeechRecognizer.createOnDeviceSpeechRecognizer(context)` (API 31+) only when `isOnDeviceRecognitionAvailable(context)` returns `true`.
   - On API 33+, inspects `checkRecognitionSupport()` for installed vs. pending offline English locales and exposes `triggerModelDownload()` inside Voice & Speech settings.
   - Never silently substitutes `SpeechRecognizer.createSpeechRecognizer()` (which may invoke cloud ASR).

## 2. Text-to-Speech
1. **Android `TextToSpeech`**: Inspects every installed engine (`tts.engines`) and filters `tts.voices` strictly using `Voice.isNetworkConnectionRequired`. Online voices are visibly flagged `(Online)` and never masqueraded as offline. Gender tags are shown **only** if reliably present in verified metadata; otherwise labeled `Engine Voice`.
2. **Optional Local Leo Voice Packs (`sherpa-onnx` Piper VITS)**:
   - Engine: `sherpa-onnx` 1.12.0 (Apache 2.0) bundled as a local AAR.
   - Voice Packs (MIT-licensed Piper models, downloaded only on user request via Settings -> Voice & Speech):
     - `vits-piper-en_US-amy-low` (Female, US English, MIT License, ~67 MB)
     - `vits-piper-en_US-danny-low` (Male, US English, MIT License, ~67 MB)
     - `vits-piper-en_US-lessac-low` (Female, US English, MIT License, ~67 MB)
   - Synthesizes PCM audio offline directly to `AudioTrack` with pitch/speed/volume controls.

## 3. On-Device OCR
- Uses `com.google.mlkit:text-recognition:16.0.1` (bundled static Latin model, zero Google Play Services dependency, zero network calls) paired with CameraX (`1.4.2`) and Android Photo/Document Picker.
- Images are processed purely in-memory / temporary cache and deleted immediately after extraction unless explicitly shared by the user.

## 4. Offline Commands
Device controls, alarms/timers, local reminders, stopwatch, math expression evaluator, unit conversions, date calculations, installed app lookup, and all 24+ Easter eggs execute 100% offline.
