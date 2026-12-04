# Leo Assistant — Command Catalogue

All commands are parsed locally using deterministic rules, synonym dictionaries, regex extractors, and typed parameter parsers. Every command belongs to `CommandRegistry` with explicit permission, internet, and confirmation metadata.

## A. Device Controls (Offline)
- **Flashlight**: `"turn on flashlight"`, `"torch on"`, `"switch off flashlight"`, `"lumos"`, `"nox"`, `"lumos maxima"` (uses API 33+ torch strength where hardware supports it).
- **Volume & Audio**: `"turn volume up"`, `"louder"`, `"volume down"`, `"quieter"`, `"set volume to 60%"`, `"mute"`, `"unmute"`, `"sonorus"`, `"quietus"`, `"silencio"`.
- **Do Not Disturb**: `"turn on do not disturb"`, `"enable dnd"`, `"turn off do not disturb"`, `"protego"` (requires Notification Policy access).
- **Brightness**: `"increase brightness"`, `"decrease brightness"`, `"set brightness to 70%"` (requires `WRITE_SETTINGS` or opens Display settings).
- **Battery & Device Status**: `"battery level"`, `"am i charging"`, `"device info"`, `"revelio"`.
- **System Panels & Settings**: `"open wifi settings"`, `"open bluetooth"`, `"airplane mode"`, `"display settings"`, `"sound settings"`, `"open settings"`.
- **Camera**: `"open camera"`, `"take a photo"`.
- **Screenshot**: `"take a screenshot"` — transparently explains Android background screen-capture restrictions (no silent accessibility simulation).

## B. Alarms, Timers, Stopwatch & Time (Offline)
- **Alarms**: `"set an alarm for 6 am"`, `"wake me up at 7:30"`, `"set alarm for 8"` (prompts AM/PM clarification), `"show alarms"`.
- **Timers**: `"set a timer for 15 minutes"`, `"timer 45 seconds"`, `"cancel timer"`, `"dismiss timer"`.
- **Stopwatch**: `"start stopwatch"`, `"stop stopwatch"`, `"pause stopwatch"`, `"reset stopwatch"`, `"lap stopwatch"`.
- **Time & Date**: `"what time is it"`, `"tempus"`, `"what's the date"`, `"what day is it"`, `"how many days until dec 25"`, `"what date is 30 days from today"`.

## C. Local Reminders (Offline)
- `"remind me to call mom at 7"`, `"remind me in 20 minutes to check the oven"`, `"remind me tomorrow morning to pay rent"`, `"list reminders"`, `"cancel reminder ..."`.
- Uses local `AlarmManager` + `NotificationCompat` (no calendar dependency). Clearly distinguishes exact vs. approximate scheduling.

## D. Communication (Permission-Gated & Confirmed)
- **Contacts**: `"find contact Mom"`, `"show Alice's number"` (`READ_CONTACTS`, ambiguity picker on multiple matches).
- **Calls**: `"call Mom"`, `"dial 9876543210"` (always asks confirmation before placing call; uses `CALL_PHONE` or `ACTION_DIAL`).
- **SMS**: `"text Mom I'm on my way"`, `"send sms to Alex"` (always asks confirmation; opens system SMS composer via `ACTION_SENDTO`).
- **WhatsApp**: `"open whatsapp"`, `"message Mom on whatsapp saying hello"` (always asks confirmation; launches `com.whatsapp` / `wa.me` when installed).
- **Read Notifications**: `"read my notifications"` (requires explicit `NotificationListenerService` access; reads active notifications in memory only).

## E. Applications (Offline)
- `"open YouTube"`, `"launch Spotify"`, `"open Calculator"`, `"open Play Store"`, `"open Gallery"`, `"open Browser"`, `"accio Chrome"`.
- Ambiguous app names prompt in-session disambiguation.

## F. Search, Calculations, Conversions & Translation
- **Math (Offline)**: `"what's 25 percent of 840"`, `"15% off 200"`, `"(48 + 12) * 3"`, `"square root of 256"`, `"125 divided by 5"`.
- **Unit Conversions (Offline)**: `"convert 10 km to miles"`, `"72 f to c"`, `"5 kg in pounds"`, `"2 liters in ml"`, `"60 mph to km/h"`, `"512 mb to gb"`.
- **Web Search (Online)**: `"search for nearest petrol pump"`, `"search android permissions"`, `"define serendipity"` (uses configured Search Provider + Browser).
- **Translate (Online)**: `"translate good morning to japanese"` (opens selected search/translation URL in configured browser).
- **Google Lens / OCR**: `"open google lens"` (attempts verifiable Google package/Lens intent, falls back to Leo Offline Camera OCR), `"scan text"`.

## G. Weather (Online)
- `"what's the weather today"`, `"weather in Tokyo"`, `"will it rain tomorrow"`.
- Opens Google Search / Google App weather query using the user's configured browser/provider (does not promise Google's Weather Frog UI).

## H. Navigation & Maps (Online / Optional Location)
- `"navigate to Pune"`, `"directions to airport"`, `"nearest petrol pump"`, `"find coffee shops near me"`.
- Requests location only for proximity queries when permitted; otherwise prompts for or accepts a manual location and opens Google Maps or a `geo:` / browser map fallback.

## I. Multi-Action Commands
- Example: `"I'm leaving home. Remind me to call Mom at 7, check the weather, and turn on Do Not Disturb."`
- Splits into discrete ordered sub-commands, validates permissions/confirmations upfront, executes each independently, and reports per-step outcomes accurately.
