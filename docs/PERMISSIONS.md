# Leo Assistant — Permissions & Privacy Model

Leo requests **zero permissions on first launch** and persists **zero conversation history**.

## Permission Matrix

| Permission / Special Access | Used For | Requested When | Fallback if Denied |
| :--- | :--- | :--- | :--- |
| `RECORD_AUDIO` | Voice commands, mic test, opt-in foreground wake word | User taps microphone or opens Mic Test | Full keyboard text command mode remains active |
| `READ_CONTACTS` | Resolving contact names for calls, SMS, WhatsApp | User invokes a contact/call/message command | User can enter or speak phone digits directly |
| `CALL_PHONE` | Direct call initiation after confirmation | User confirms placing a call | Opens system Dialer prefilled (`ACTION_DIAL`) |
| `CAMERA` | Live viewfinder OCR | User opens Camera OCR | User can select images from Android Photo Picker |
| `ACCESS_COARSE_LOCATION` / `ACCESS_FINE_LOCATION` | "Nearest ..." place searches | User asks a proximity query | Prompts for manual city/area input |
| `POST_NOTIFICATIONS` (API 33+) | Local reminder alerts & foreground service notifications | User sets a reminder or tests notifications | Reminders are stored and shown inside the app |
| `SYSTEM_ALERT_WINDOW` (Special) | Draggable floating shortcut & overlay panel over other apps | User enables Floating Shortcut / Panel in Settings | `AssistantSheetActivity` provides bottom-sheet UI everywhere |
| `ACCESS_NOTIFICATION_POLICY` (Special) | Do Not Disturb (`Protego`) & ringer silent toggle | User asks to enable/disable DND | Deep-links to DND settings screen |
| `WRITE_SETTINGS` (Special) | Screen brightness commands | User requests brightness level change | Opens Android Display settings |
| `BIND_NOTIFICATION_LISTENER_SERVICE` (Special) | Reading active notifications aloud on explicit request | User enables & requests "read notifications" | Reports disabled and links to Notification Access |
| `SCHEDULE_EXACT_ALARM` (API 31+/33+) | Exact-minute local reminders | User creates reminder if system restricts exact alarms | Schedules via approximate `setAndAllowWhileIdle` and notifies user |

## Data Persistence Boundaries
- **Stored**: Settings (`DataStore`), local reminders (title, epoch timestamp, ID), Easter egg discovery IDs + timestamps, installed local model/voice pack files.
- **Never Stored**: Raw microphone audio, voice transcripts, typed command history, OCR photos, contact lists, or notification content.
