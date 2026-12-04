# Leo Assistant — Software Architecture

## 1. Module & Package Topology
Leo uses a single `:app` Android module under `app.leo.assistant` with strict unidirectional layering (`UI -> ViewModel / SessionController -> Domain / Engine -> Platform Integrations`).

```text
app/src/main/java/app/leo/assistant/
├── LeoApplication.kt                # App container (lazy singleton dependencies, zero heavy blocking on main thread)
├── core/
│   ├── command/                     # CommandDefinition, CommandRegistry, CommandResult, ConfirmationPolicy
│   ├── intent/                      # Deterministic IntentId catalogue & synonym weights
│   ├── parser/                      # TextNormalizer, MultiIntentSplitter, DeterministicMatcher
│   ├── parameters/                  # TimeDateParser, DurationParser, MathExpressionEvaluator, UnitConverter, EntityExtractor
│   └── execution/                   # CommandEngine pipeline, SessionState (in-memory only), AmbiguityResolver
├── assistant/
│   ├── service/                     # LeoVoiceInteractionService, LeoVoiceInteractionSessionService, LeoVoiceInteractionSession
│   ├── session/                     # AssistantSessionCoordinator (shared by fullscreen, overlay, sheet, system session)
│   └── activation/                  # RoleAssistantHelper, LeoQuickSettingsTile, WakeWordMonitorService
├── speech/
│   ├── recognition/                 # SpeechRecognizerEngine interface, VoskOfflineRecognizer, AndroidOnDeviceRecognizer
│   ├── synthesis/                   # TtsEngineManager, AndroidTtsBackend, SherpaPiperTtsBackend
│   └── models/                      # LocalVoicePackCatalog, ModelDownloader (tar.bz2 / zip), StorageInspector
├── commands/
│   ├── device/                      # FlashlightController, AudioVolumeController, DeviceSettingsLauncher, BatteryInfoProvider
│   ├── communication/               # ContactResolver, CallSmsWhatsAppExecutor, LeoNotificationListenerService
│   ├── productivity/                # ClockAlarmExecutor, StopwatchManager, ReminderCommandHandler
│   ├── applications/                # InstalledAppResolver, AppLauncher
│   ├── search/                      # SearchProviderCatalog, BrowserDiscovery, WebSearchWeatherExecutor, GoogleLensLauncher
│   └── navigation/                  # MapsNavigationExecutor
├── permissions/                     # PermissionType, LeoPermissionManager (contextual requests & dashboard state)
├── eastereggs/                      # EasterEggRegistry, EasterEggEngine, HarryPotterSpellEngine, SecretCollection
├── ocr/                             # OfflineOcrProcessor (ML Kit bundled), CameraOcrScreen, OcrPostActions
├── reminders/                       # ReminderScheduler (AlarmManager exact/approx + WorkManager), ReminderReceiver, BootReceiver
├── storage/                         # LeoPreferencesRepository (DataStore), ReminderStore, EasterEggProgressStore
├── diagnostics/                     # DiagnosticsCollector (privacy-scrubbed report export)
└── ui/
    ├── theme/                       # Original Leo color tokens (Light/Dark/AMOLED/Dynamic), typography, density, motion
    ├── components/                  # LeoWaveformIndicator, LeoMicButton, CommandChip, ConfirmationCard, ActionResultCard
    ├── home/                        # HomeScreen (dashboard, quick shortcuts, active stopwatch, voice/text entry)
    ├── assistant/                   # FullscreenAssistantScreen, AssistantSheetActivity (no-overlay fallback)
    ├── floating/                    # FloatingAssistantOverlayService (compact WindowManager panel + draggable edge-snap bubble)
    ├── search/                      # SearchScreen, CameraOcrActivity/Screen, image picker OCR results
    ├── explore/                     # ExploreCommandsScreen (searchable categories & live examples)
    ├── eastereggs/                  # EasterEggsScreen (progress tracker, locked silhouettes, unlocked lore)
    └── settings/                    # SettingsHomeScreen + 11 dedicated category sub-screens
```

## 2. Core Data Flow (Zero Persistence of Transcripts)
1. **Input**: Speech transcript (from Vosk or on-device `SpeechRecognizer`) or typed text enters `AssistantSessionCoordinator`.
2. **Pipeline** (`CommandEngine`):
   - `TextNormalizer`: trims, normalizes Unicode/punctuation, strips wake prefixes (`"hey leo"`, `"ok leo"`, `"leo"`), expands contractions (`"what's"` -> `"what is"`).
   - **Follow-up / Ambiguity Check**: If the active in-memory `SessionContext` is awaiting clarification (contact selection, AM/PM disambiguation, app choice, confirmation yes/no, or missing parameter), resolve against the pending prompt first.
   - **Easter Egg Priority Check**: Exact & contextual Easter egg hooks run safely without overriding confirmation/permission guards (`Lumos` -> real torch on, `Finite` -> cancel active timer/session, etc.).
   - **Multi-Intent Splitter**: Splits compound clauses (`"and"`, `"then"`, commas between independent verbs) while preserving clauses belonging to single commands (e.g., `"remind me to call mom and buy milk at 7"`).
   - **Deterministic Matcher & Parameter Extractor**: Scores against `CommandRegistry` patterns, aliases, regexes, and parameter extractors (`TimeDateParser`, `DurationParser`, `MathExpressionEvaluator`, `UnitConverter`, `InstalledAppResolver`, `ContactResolver`).
   - **Permission & Confirmation Gates**: Inspects `requiredPermissions` and `ConfirmationPolicy`. Emits structured `CommandOutcome.NeedsPermission`, `CommandOutcome.NeedsConfirmation`, or `CommandOutcome.NeedsClarification` rather than failing silently.
   - **Execution & Result**: Executes real platform action and emits `CommandOutcome.Success`, `PartialSuccess`, `Failure`, `Unsupported`, or `Cancelled`.
3. **Teardown**: Calling `dismiss()` or closing the session wipes `SessionContext` messages, pending clarifications, and raw transcript references from memory.

## 3. Dependency Decisions
| Library | Version | Purpose | License |
| :--- | :--- | :--- | :--- |
| `com.alphacephei:vosk-android` | `0.3.75` | Local offline speech recognition (16KB page-aligned JNA) | Apache 2.0 |
| `vosk-model-small-en-us-0.15` | `0.15` | Bundled offline English acoustic & language model (~41 MB) | Apache 2.0 |
| `sherpa-onnx` AAR (`app/libs/sherpa-onnx-1.12.0.aar`) | `1.12.0` | Optional local neural Piper TTS voice pack runtime | Apache 2.0 |
| `com.google.mlkit:text-recognition` | `16.0.1` | Bundled offline OCR (zero network/Play Services) | Google ML Kit / Apache 2.0 |
| `androidx.camera:camera-*` | `1.4.2` | CameraX viewfinder & image capture for OCR | Apache 2.0 |
| `androidx.datastore:datastore-preferences` | `1.1.2` | Local settings, reminder metadata, Easter egg progress | Apache 2.0 |
| `org.apache.commons:commons-compress` | `1.27.1` | Pure-Java extraction for downloaded `.tar.bz2` voice packs | Apache 2.0 |
| `androidx.compose.*` | BOM `2025.01.00` | Declarative UI & compact overlay surfaces | Apache 2.0 |
