# Leo Assistant — Testing & Device Verification Guide

## 1. Automated Test Suite (`./gradlew testDebugUnitTest`)
- **Command Engine Tests**: Exact phrases, aliases, case/whitespace normalization, contractions, multi-intent splitting, partial failure reporting, unsupported commands, follow-up clarification, and session wipe verification.
- **Parser & Math Tests**: Percentage math (`25% of 840`, `15% off 200`), operator precedence, square roots, unit conversions across 7 categories, relative/absolute time & date parsing, duration parsing.
- **Easter Egg Tests**: Harry Potter spell -> command mappings, multi-step combo unlocks, time-window checks, registry uniqueness, and persistence serialization.
- **Storage & Diagnostics Tests**: Preferences defaults/roundtrip via DataStore + Robolectric, reminder exact/approximate state, privacy-scrubbed diagnostic report verification (ensuring zero transcript or PII leakage).
- **Android Integration Tests (Robolectric)**: Intent construction (`AlarmClock`, `ACTION_DIAL`, `ACTION_SENDTO`, browser filtering, search provider URL formatting), permission state mapping.

## 2. Offline Verification Checklist
1. Enable Airplane Mode (Wi-Fi & Mobile Data OFF).
2. Launch Leo -> tap Mic -> speak `"what is 25 percent of 840"`, `"lumos"`, `"set an alarm for 6 am"`, `"remind me in 10 minutes to stretch"`.
3. Verify Vosk offline transcription succeeds with no network error and zero cloud fallback.
4. Open Search -> Camera OCR / Pick Image -> extract text offline -> copy/search text.
5. Switch TTS to an offline Android voice (or downloaded Piper local pack) and verify Voice Preview plays offline.

## 3. Infinix GT 10 Pro (Android 14 / XOS) Checklist
- [ ] **Overlay & Shortcut**: Grant `Display over other apps`; verify floating bubble snaps to edges, opens compact panel, drags upward to expand into fullscreen Leo, and disappears immediately when disabled.
- [ ] **XOS Background & Phone Master**: Confirm reminder delivery and optional floating bubble stability after 15+ minutes idle; verify XOS battery optimization onboarding link opens correctly.
- [ ] **Clock Intents**: Test `"set an alarm for 6 am"` and `"set a timer for 15 minutes"` with stock XOS Clock; verify Leo accurately reflects whether Clock opened for confirmation.
- [ ] **Flashlight Hardware**: Test `"lumos"`, `"lumos maxima"`, and `"nox"`; inspect `FLASH_INFO_STRENGTH_MAXIMUM_LEVEL` behavior in Diagnostics.
- [ ] **System Assistant Role**: Request Default Assistant Role in Settings -> Activation; verify system assist gesture launches `LeoVoiceInteractionSession` cleanly without interfering with navigation gestures.
- [ ] **TTS Voices**: Verify installed system voices & offline badges match actual offline playback in Airplane Mode.
