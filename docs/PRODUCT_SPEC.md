# Leo Assistant — Product Specification & Feasibility Report

## 1. Vision & Core Principles
**Leo Assistant** is a deterministic, local-first, classic smartphone personal assistant for Android inspired by the responsiveness, clarity, and everyday utility of the original Google Assistant—without generative AI, LLMs, cloud interpretation, telemetry, or persistent conversation history.

### Non-Negotiable Constraints
1. **Zero Generative AI**: No LLMs, no Gemini/OpenAI/Claude APIs, no cloud NLP, no conversational chatbot loops.
2. **Offline-First Core**: Voice recognition, math/conversions, device toggles, app launch, reminders, OCR, and Easter eggs function completely offline without internet access.
3. **Zero Conversation Persistence**: Active session transcripts live solely in memory and are cleared when the session is dismissed or reset.
4. **Honest Execution Reporting**: Intents are never reported as silently completed when the target system app requires user confirmation or lacks `EXTRA_SKIP_UI` compliance.
5. **Contextual Permissions**: Permissions are requested strictly when the user invokes a dependent feature, never as an install-time wall.

---

## 2. Technical Feasibility Report (Android 14 / API 34 & Infinix GT 10 Pro XOS)

| Feature | Android Platform Mechanism | Feasibility | Platform / OEM Caveats (Infinix XOS Android 14) |
| :--- | :--- | :--- | :--- |
| **Offline Speech Recognition** | Bundled Vosk (`vosk-android` 0.3.75 + `vosk-model-small-en-us-0.15`) + Android `SpeechRecognizer.createOnDeviceSpeechRecognizer` (API 31+, `triggerModelDownload` API 33+) | **High (Guaranteed via Vosk)** | System `createOnDeviceSpeechRecognizer` depends on Google Speech Services & pre-downloaded language packs. Bundling Vosk guarantees offline recognition even on de-Googled or offline phones with zero cloud fallback. |
| **Offline Text-to-Speech** | Android `TextToSpeech` (engine/voice inspection checking `isNetworkConnectionRequired`) + optional downloadable `sherpa-onnx` Piper VITS packs | **High** | Some devices ship online-only system voices; Leo explicitly marks network-required voices and supports downloadable MIT-licensed Piper local voice packs (`amy-low`, `danny-low`, `lessac-low`). |
| **Floating Assistant Panel & Shortcut** | `WindowManager` `TYPE_APPLICATION_OVERLAY` (`SYSTEM_ALERT_WINDOW`) + fallback `AssistantSheetActivity` when overlay is disabled | **High** | Requires user-granted Overlay permission; XOS Phone Master may sleep overlay services unless battery optimization is exempted. Leo remains 100% functional via `AssistantSheetActivity` even without overlay permission. |
| **System Assistant Role** | `RoleManager.ROLE_ASSISTANT` + `VoiceInteractionService` + `VoiceInteractionSessionService` + `ACTION_ASSIST` | **High** | Third-party apps can hold `ROLE_ASSISTANT` when user grants it in Default Digital Assistant settings. Hardware DSP always-on hotword (`AlwaysOnHotwordDetector`) is privileged-only; foreground wake-word monitor is opt-in and off by default with persistent mic notification. |
| **Flashlight (`Lumos` / `Nox` / `Lumos Maxima`)** | `CameraManager.setTorchMode` + API 33 `turnOnTorchWithStrengthLevel` | **High** | Variable strength requires `FLASH_INFO_STRENGTH_MAXIMUM_LEVEL > 1` in `CameraCharacteristics`; devices without hardware brightness steps fall back to standard torch on/off and report honestly. |
| **Volume / Mute / DND** | `AudioManager` (`adjustStreamVolume`, `setStreamVolume`) + `NotificationManager.setInterruptionFilter` | **High** | DND (`Protego`) and silent ringer changes require `ACCESS_NOTIFICATION_POLICY` grant in Settings. |
| **Screen Brightness** | `Settings.System.SCREEN_BRIGHTNESS` (`WRITE_SETTINGS`) | **Moderate** | Requires special `WRITE_SETTINGS` user grant; falls back to opening `Settings.ACTION_DISPLAY_SETTINGS`. |
| **Wi-Fi / Bluetooth / Airplane Mode** | `Settings.Panel.ACTION_WIFI` / `Settings.ACTION_BLUETOOTH_SETTINGS` / `ACTION_AIRPLANE_MODE_SETTINGS` | **Platform Restricted** | Since Android 10 (API 29), apps cannot silently toggle Wi-Fi or Airplane Mode. Leo opens the official system quick panel or settings page directly and reports that honestly. |
| **Alarms & Timers** | `AlarmClock.ACTION_SET_ALARM`, `ACTION_SET_TIMER`, `ACTION_SHOW_ALARMS`, `ACTION_DISMISS_TIMER` | **High (OEM quirk)** | XOS Clock frequently ignores `EXTRA_SKIP_UI=true` and opens the Clock screen for final confirmation. Leo reports *"Opened your Clock app to set..."* rather than falsely claiming silent creation. |
| **Local Reminders** | `AlarmManager` (`setExactAndAllowWhileIdle` when `canScheduleExactAlarms()` is true, else `setAndAllowWhileIdle`) + `WorkManager` + `BOOT_COMPLETED` | **High** | Android 12+/14 restricts exact alarms; XOS battery killer can delay background alarms unless exempted. Leo distinguishes exact vs. approximate scheduling transparently in UI and diagnostics. |
| **Calls, SMS, WhatsApp** | `READ_CONTACTS`, `CALL_PHONE` (with `ACTION_DIAL` fallback), `ACTION_SENDTO` (`smsto:`), `https://wa.me/` / `com.whatsapp` | **High** | Always requires explicit confirmation before launching calls or pre-filled messages. Never silently sends SMS or abuses Accessibility Services. |
| **Notifications Reader** | `NotificationListenerService` (strictly disabled until user grants Notification Access) | **High** | Reads active notifications in memory on explicit request only; never logs or persists notification contents. |
| **Camera & Image OCR** | CameraX (`1.4.2`) + Photo/Document Picker + bundled ML Kit Text Recognition (`16.0.1`) | **High** | 100% offline, zero Play Services dependency, user-initiated images only—never inspects background screens. |
| **Google Lens & Weather** | `<queries>` package resolution (`com.google.android.googlequicksearchbox` / `com.google.ar.lens`) + Leo OCR fallback + Search/Browser weather query | **Moderate** | Google Lens internal activities are frequently non-exported on Android 14; Leo tries supported launch paths and cleanly falls back to Leo's Offline Camera OCR. Weather opens Google Search / selected browser without promising the Weather Frog card. |
| **Explicit Screenshot** | Unsupported without `MediaProjection` interactive screen-capture token | **Constrained** | Android forbids background/automatic screen reading and restricts silent screenshots to system services. Leo never simulates Accessibility clicks; screenshot command notifies user honestly and offers standard hardware/system guidance. |

---

## 3. Target Device Verification Scope (Infinix GT 10 Pro, Android 14 / XOS)
All build, unit, and logic tests run locally, while final on-device checks on Infinix GT 10 Pro specifically verify:
1. XOS Phone Master auto-start & battery exemption interaction with the optional Floating Shortcut service.
2. `AlarmClock.ACTION_SET_ALARM` / `ACTION_SET_TIMER` behavior with the preinstalled XOS Clock package.
3. Hardware flashlight strength levels (`FLASH_INFO_STRENGTH_MAXIMUM_LEVEL`).
4. Installed Android TTS engine voices & offline availability on XOS.
5. `RoleManager.ROLE_ASSISTANT` gesture invocation vs corner swipe gesture behavior.
