# Leo Assistant — Easter Egg Engine

Leo's Easter egg system (`app.leo.assistant.eastereggs`) is an independently extensible registry supporting functional spells, contextual triggers, multi-step sequences, time-window secrets, hidden UI gestures, and rare alternate responses. Discovery progress persists locally via `EasterEggProgressStore` (IDs + unlock timestamps only—never transcripts).

## Functional Harry Potter Spells (Real Android Actions)
| Spell | Trigger Variations | Real Action Executed |
| :--- | :--- | :--- |
| **Lumos** | `"lumos"` | Turns flashlight ON (`CameraManager.setTorchMode`) |
| **Nox** | `"nox"` | Turns flashlight OFF |
| **Lumos Maxima** | `"lumos maxima"` | Turns flashlight ON at maximum supported hardware strength (API 33+) |
| **Accio [App]** | `"accio youtube"`, `"accio camera"` | Launches the requested installed application |
| **Sonorus** | `"sonorus"` | Increases media volume |
| **Quietus** | `"quietus"` | Restores previous saved volume |
| **Silencio** | `"silencio"` | Mutes media / supported audio stream |
| **Tempus** | `"tempus"` | Speaks & displays precise current local time |
| **Revelio** | `"revelio"` | Reveals device model, battery, memory, & offline readiness summary |
| **Protego** | `"protego"` | Activates Do Not Disturb (if Notification Policy access is granted) |
| **Finite** | `"finite"`, `"finite incantatem"` | Stops active stopwatch / speaking / session prompt |

## Original Multi-Genre & Mechanics-Based Discoveries (24+ Total)
- **Voice / Exact Phrase**: Original nods to Star Wars (*"do a barrel roll"* / *"execute order 66"* / *"hello there"*), Marvel (*"i am iron man"* / *"assemble"*), Doctor Who (*"bigger on the inside"* / *"allons-y"*), Gaming (*"up up down down"* excluded — uses original quests like *"cake is a lie"* / *"fus ro dah"* / *"hey listen"*), Programming/OS (*"segfault"* / *"coffee break"* / *"rm -rf"* safe refusal), and classic assistant humor (*"tell me a joke"*, *"flip a coin"*, *"roll a d20"*, *"who are you"*).
- **Time-Dependent**: *"good night"* or *"nox"* between 00:00–04:00 unlocks **Night Owl**; asking time around **11:11** or **03:14** unlocks **Chrono Anomaly**.
- **Multi-Step Sequence**: Using *Lumos* then *Nox* three times in one session unlocks **Torch Marauder**; casting 3 distinct spells in one session unlocks **Honorary Prefect**.
- **Hidden Gestures**: Long-pressing the Leo emblem on Home/About 5 times unlocks **Inside the Clockwork** (original visual telemetry/chime); shaking or tapping the Version badge 7 times in Diagnostics unlocks **Zero Cloud Pledge**.
- **Rare Alternate Responses**: Deterministic seeded alternates when asking jokes or coins repeatedly in one session.

*(Spoilers and trigger phrases stay hidden behind encrypted-style hints in the Easter Eggs screen until unlocked!)*
