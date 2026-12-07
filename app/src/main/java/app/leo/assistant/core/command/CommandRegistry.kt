package app.leo.assistant.core.command

import app.leo.assistant.core.parameters.MathExpressionEvaluator
import app.leo.assistant.core.parameters.TimeDateParser
import app.leo.assistant.core.parameters.UnitConverter
import app.leo.assistant.eastereggs.EasterEggEngine
import app.leo.assistant.eastereggs.SessionEggTracker
import app.leo.assistant.permissions.PermissionType
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

class CommandRegistry(
    private val env: CommandEnvironment,
    private val easterEggEngine: EasterEggEngine,
    private val eggTracker: SessionEggTracker
) {
    private var riddleIndex = 0
    private var factIndex = 0
    private val replyRotations = mutableMapOf<String, Int>()

    private fun nextReply(bucket: String, options: List<String>): String {
        val idx = replyRotations[bucket] ?: 0
        replyRotations[bucket] = idx + 1
        return options[idx % options.size]
    }

    private fun collapseRepeatedGreetingTokens(input: String): String {
        val tokens = input.trim().split(' ').filter { it.isNotBlank() }
        if (tokens.size <= 1) return input.trim()
        val deduped = buildList {
            for (t in tokens) {
                if (isEmpty() || last() != t) add(t)
            }
        }
        return deduped.joinToString(" ")
    }

    private val classicRiddles = listOf(
        "What has keys that open no locks, space but no room, and lets you enter yet stay outside?" to "A keyboard.",
        "I speak without a mouth and hear without ears. I have no body, yet I come alive with wind. What am I?" to "An echo.",
        "What gets wetter the more it dries?" to "A towel.",
        "The more of this there is, the less you see. What is it?" to "Darkness.",
        "What has hands and a face, but cannot hold anything or smile?" to "A clock.",
        "What can travel around the world while staying in one corner?" to "A stamp.",
        "What begins with T, finishes with T, and has T in it?" to "A teapot.",
        "What month of the year has 28 days?" to "All twelve of them.",
        "What can you break even if you never pick it up or touch it?" to "A promise.",
        "What belongs to you, yet other people use it more than you do?" to "Your name."
    )

    private val classicFunFacts = listOf(
        "Honey never spoils. Archaeologists have found pots of honey in ancient Egyptian tombs over 3,000 years old that are still edible.",
        "Octopuses have three hearts: two pump blood to the gills, and one pumps it to the rest of the body.",
        "Bananas are botanically classified as berries, while strawberries are not.",
        "A day on Venus is longer than a year on Venus — it spins slower than it orbits the Sun.",
        "Scotland's national animal is the unicorn.",
        "Hot water can sometimes freeze faster than cold water under certain conditions, a phenomenon known as the Mpemba effect.",
        "Sharks existed before trees — shark fossils date back roughly 400 million years.",
        "The Eiffel Tower can grow more than 15 centimeters taller in summer as the iron heats and expands.",
        "Wombat droppings are cube-shaped so they don't roll away when marking territory.",
        "Humans share about 60% of the same core cellular genes with bananas."
    )

    private val classicJokes = listOf(
        "Why don't skeletons ever fight each other? They don't have the guts.",
        "What do you call fake spaghetti? An impasta.",
        "I tried to catch fog earlier. I mist.",
        "Why did the scarecrow win an award? Because he was outstanding in his field.",
        "Why do Java developers wear glasses? Because they don't C sharp.",
        "I told my stopwatch a joke — it didn't laugh, it just kept running.",
        "What do you call cheese that isn't yours? Nacho cheese.",
        "Why can't your nose be 12 inches long? Because then it would be a foot.",
        "Parallel lines have so much in common — it's a shame they'll never meet.",
        "A SQL query walks into a bar, walks up to two tables, and asks: May I join you?"
    )

    private val magicEightBall = listOf(
        "It is certain.",
        "Without a doubt.",
        "Signs point to yes.",
        "Reply hazy, try again.",
        "Ask again later.",
        "Don't count on it.",
        "My sources say no.",
        "Outlook good."
    )

    val definitions: List<CommandDefinition> = listOf(
        // 1. Finite / Cancel (Safety / Control — cannot be disabled)
        CommandDefinition(
            id = "finite_cancel",
            displayName = "Cancel / Finite",
            category = CommandCategory.EASTER_EGGS,
            description = "Stops active speech or cancels an ongoing prompt.",
            examples = listOf("Finite", "Stop", "Cancel"),
            aliases = listOf("finite", "finite incantatem", "stop", "cancel", "never mind", "nevermind"),
            supportsDisable = false,
            matchScore = { s ->
                if (s in setOf("finite", "finite incantatem", "stop", "cancel", "never mind", "nevermind")) 120 else 0
            },
            execute = { ctx ->
                env.stopSpeaking()
                if (ctx.normalizedInput.startsWith("finite")) {
                    easterEggEngine.recordFunctionalSpell("hp_finite", eggTracker)
                    CommandResult.Cancelled("Finite Incantatem. Active Leo speech and prompts halted.")
                } else {
                    CommandResult.Cancelled("Okay, cancelled.")
                }
            }
        ),

        // 2. Flashlight ON & Brightness
        CommandDefinition(
            id = "flashlight_on",
            displayName = "Flashlight On",
            category = CommandCategory.DEVICE,
            description = "Turns on the rear flashlight (supports Lumos & Lumos Maxima).",
            examples = listOf("Turn on the flashlight", "Lumos", "Lumos Maxima", "Set flashlight to 50%"),
            aliases = listOf("turn on flashlight", "flashlight on", "torch on", "lumos", "lumos maxima"),
            matchScore = { s ->
                when {
                    s == "lumos" || s == "lumos maxima" -> 115
                    (s.contains("flashlight") || s.contains("torch")) &&
                        (s.contains("on") || s.contains("enable") || s.contains("brightness") || s.contains("%") || s.contains("percent")) -> 100
                    else -> 0
                }
            },
            execute = { ctx ->
                val s = ctx.normalizedInput
                val pctMatch = Regex("""(\d{1,3})\s*(?:%|percent)""").find(s)?.groupValues?.get(1)?.toIntOrNull()
                val res = when {
                    s == "lumos maxima" -> {
                        val r = env.setTorchMax()
                        if (r.success) easterEggEngine.recordFunctionalSpell("hp_lumos_maxima", eggTracker)
                        r
                    }
                    s == "lumos" -> {
                        val r = env.setTorch(true)
                        if (r.success) easterEggEngine.recordFunctionalSpell("hp_lumos", eggTracker)
                        r
                    }
                    pctMatch != null -> env.setTorchPercent(pctMatch)
                    else -> env.setTorch(true)
                }
                if (res.success) {
                    env.recordShortcutUsage("flashlight_on", "Flashlight", "Turn on flashlight")
                    CommandResult.Success(res.message, shortcutId = "flashlight_on")
                } else {
                    CommandResult.Failure(res.message)
                }
            }
        ),

        // 3. Flashlight OFF
        CommandDefinition(
            id = "flashlight_off",
            displayName = "Flashlight Off",
            category = CommandCategory.DEVICE,
            description = "Turns off the rear flashlight (supports Nox).",
            examples = listOf("Turn off flashlight", "Switch off the torch", "Nox"),
            aliases = listOf("turn off flashlight", "flashlight off", "torch off", "nox"),
            matchScore = { s ->
                when {
                    s == "nox" -> 115
                    (s.contains("flashlight") || s.contains("torch")) && (s.contains("off") || s.contains("disable")) -> 100
                    else -> 0
                }
            },
            execute = { ctx ->
                val res = env.setTorch(false)
                if (res.success) {
                    if (ctx.normalizedInput == "nox") {
                        val unlocked = easterEggEngine.recordFunctionalSpell("hp_nox", eggTracker)
                        val note = if ("time_night_owl" in unlocked) " (Night Owl unlocked.)" else ""
                        CommandResult.Success("Nox. Flashlight turned off.$note")
                    } else {
                        CommandResult.Success(res.message)
                    }
                } else {
                    CommandResult.Failure(res.message)
                }
            }
        ),

        // 3b. Flashlight Toggle ("Toggle flashlight" / "Flashlight")
        CommandDefinition(
            id = "flashlight_toggle",
            displayName = "Toggle Flashlight",
            category = CommandCategory.DEVICE,
            description = "Toggles the rear flashlight between on and off.",
            examples = listOf("Toggle flashlight", "Flashlight"),
            aliases = listOf("toggle flashlight", "toggle torch", "flashlight", "torch"),
            matchScore = { s ->
                if (s in setOf("toggle flashlight", "toggle torch", "flashlight", "torch", "switch flashlight", "switch torch")) 105 else 0
            },
            execute = {
                val res = env.toggleTorch()
                if (res.success) {
                    env.recordShortcutUsage("flashlight_toggle", "Flashlight", "Toggle flashlight")
                    CommandResult.Success(res.message, shortcutId = "flashlight_toggle")
                } else {
                    CommandResult.Failure(res.message)
                }
            }
        ),

        // 4. Volume Controls
        CommandDefinition(
            id = "volume_control",
            displayName = "Volume & Mute",
            category = CommandCategory.DEVICE,
            description = "Raises, lowers, sets, mutes, or restores media volume (Sonorus / Quietus / Silencio).",
            examples = listOf("Turn the volume down", "Set volume to 50%", "Mute", "Sonorus", "Quietus", "Silencio"),
            aliases = listOf("volume up", "volume down", "mute", "unmute", "sonorus", "quietus", "silencio"),
            matchScore = { s ->
                when {
                    s in setOf("sonorus", "quietus", "silencio", "mute", "unmute") -> 110
                    s.contains("volume") || s.contains("louder") || s.contains("quieter") || s.startsWith("mute ") -> 95
                    else -> 0
                }
            },
            execute = { ctx ->
                val s = ctx.normalizedInput
                val pctMatch = Regex("""(\d{1,3})\s*(?:%|percent)""").find(s)?.groupValues?.get(1)?.toIntOrNull()
                when {
                    s == "sonorus" -> {
                        easterEggEngine.recordFunctionalSpell("hp_sonorus", eggTracker)
                        CommandResult.Success(env.adjustMediaVolume(raise = true))
                    }
                    s == "quietus" -> {
                        easterEggEngine.recordFunctionalSpell("hp_quietus", eggTracker)
                        CommandResult.Success(env.restorePreviousVolume())
                    }
                    s == "silencio" -> {
                        easterEggEngine.recordFunctionalSpell("hp_silencio", eggTracker)
                        CommandResult.Success(env.muteMedia())
                    }
                    s == "mute" || s.contains("mute ") -> CommandResult.Success(env.muteMedia())
                    s == "unmute" || s.contains("restore") -> CommandResult.Success(env.restorePreviousVolume())
                    pctMatch != null -> CommandResult.Success(env.setMediaVolumePercent(pctMatch))
                    s.contains("up") || s.contains("increase") || s.contains("raise") || s.contains("louder") || s.contains("higher") ->
                        CommandResult.Success(env.adjustMediaVolume(raise = true))
                    s.contains("down") || s.contains("decrease") || s.contains("lower") || s.contains("quieter") ->
                        CommandResult.Success(env.adjustMediaVolume(raise = false))
                    else -> CommandResult.Failure("Specify whether to raise, lower, mute, or set volume to a percentage.")
                }
            }
        ),

        // 5. Do Not Disturb
        CommandDefinition(
            id = "dnd_toggle",
            displayName = "Do Not Disturb",
            category = CommandCategory.DEVICE,
            description = "Enables or disables Do Not Disturb (supports Protego).",
            examples = listOf("Turn on Do Not Disturb", "Turn off DND", "Protego"),
            aliases = listOf("do not disturb", "dnd", "protego"),
            requiredPermissions = setOf(PermissionType.DO_NOT_DISTURB),
            matchScore = { s ->
                when {
                    s == "protego" -> 115
                    s.contains("do not disturb") || Regex("""\bdnd\b""").containsMatchIn(s) -> 100
                    else -> 0
                }
            },
            execute = { ctx ->
                val s = ctx.normalizedInput
                val enable = !(s.contains("off") || s.contains("disable") || s.contains("stop"))
                val (ok, msg) = env.setDndEnabled(enable)
                if (ok) {
                    if (s == "protego") easterEggEngine.recordFunctionalSpell("hp_protego", eggTracker)
                    CommandResult.Success(if (s == "protego") "Protego. $msg" else msg)
                } else {
                    CommandResult.Failure(msg)
                }
            }
        ),

        // 6. Brightness
        CommandDefinition(
            id = "brightness_control",
            displayName = "Screen Brightness",
            category = CommandCategory.DEVICE,
            description = "Adjusts screen brightness when Modify System Settings is granted.",
            examples = listOf("Increase brightness", "Set brightness to 60%", "Dim the screen"),
            aliases = listOf("brightness", "dim screen", "brighter"),
            requiredPermissions = setOf(PermissionType.WRITE_SYSTEM_SETTINGS),
            matchScore = { s ->
                if (s.contains("brightness") || s.contains("dim screen") || s.contains("dim the screen")) 92 else 0
            },
            execute = { ctx ->
                val s = ctx.normalizedInput
                val pctMatch = Regex("""(\d{1,3})\s*(?:%|percent)""").find(s)?.groupValues?.get(1)?.toIntOrNull()
                val (ok, msg) = when {
                    pctMatch != null -> env.setBrightnessPercent(pctMatch)
                    s.contains("down") || s.contains("decrease") || s.contains("lower") || s.contains("dim") ->
                        env.adjustBrightness(-20)
                    else -> env.adjustBrightness(+20)
                }
                if (ok) CommandResult.Success(msg)
                else CommandResult.Failure(
                    msg,
                    actions = listOf(CommandAction("open_display", "Open Display Settings"))
                )
            }
        ),

        // 7. Battery & Device Info
        CommandDefinition(
            id = "battery_device_info",
            displayName = "Battery & Device Info",
            category = CommandCategory.DEVICE,
            description = "Reads battery charge percentage, charging state, or device summary (Revelio).",
            examples = listOf("What's my battery level", "Am I charging", "Revelio"),
            aliases = listOf("battery", "charging", "revelio", "device info"),
            matchScore = { s ->
                when {
                    s == "revelio" -> 115
                    s.contains("battery") || s.contains("charging") || s.contains("device info") -> 92
                    else -> 0
                }
            },
            execute = { ctx ->
                if (ctx.normalizedInput == "revelio") {
                    easterEggEngine.recordFunctionalSpell("hp_revelio", eggTracker)
                    CommandResult.Success("Revelio. ${env.readDeviceInfoSummary()}")
                } else {
                    CommandResult.Success(env.readBatterySummary())
                }
            }
        ),

        // 8. System Settings Shortcuts & Camera
        CommandDefinition(
            id = "system_settings",
            displayName = "Device Settings Panels",
            category = CommandCategory.DEVICE,
            description = "Opens Wi-Fi, Bluetooth, Airplane Mode, Display, Sound, or Camera.",
            examples = listOf("Open Wi-Fi settings", "Open Bluetooth settings", "Airplane mode", "Open Camera"),
            aliases = listOf("wifi", "wi-fi", "bluetooth", "airplane mode", "display settings", "sound settings", "open settings", "open camera"),
            matchScore = { s ->
                when {
                    s.contains("wifi") || s.contains("wi-fi") -> 85
                    s.contains("bluetooth") -> 85
                    s.contains("airplane mode") || s.contains("flight mode") -> 90
                    s.contains("display settings") -> 90
                    s.contains("sound settings") -> 90
                    s == "open settings" || s == "settings" -> 92
                    s == "open camera" || s == "launch camera" || s == "take a photo" -> 92
                    else -> 0
                }
            },
            execute = { ctx ->
                val s = ctx.normalizedInput
                val target = when {
                    s.contains("wifi") || s.contains("wi-fi") -> SystemScreenTarget.WIFI
                    s.contains("bluetooth") -> SystemScreenTarget.BLUETOOTH
                    s.contains("airplane") || s.contains("flight") -> SystemScreenTarget.AIRPLANE_MODE
                    s.contains("display") -> SystemScreenTarget.DISPLAY
                    s.contains("sound") -> SystemScreenTarget.SOUND
                    s.contains("camera") || s.contains("photo") -> SystemScreenTarget.CAMERA
                    else -> SystemScreenTarget.MAIN_SETTINGS
                }
                val (ok, msg) = env.openSystemScreen(target)
                if (ok) CommandResult.Success(msg, dismissSurface = true) else CommandResult.Failure(msg)
            }
        ),

        // 9. Explicit Screenshot (Honest Android limitation)
        CommandDefinition(
            id = "screenshot_request",
            displayName = "Screenshot Guidance",
            category = CommandCategory.DEVICE,
            description = "Quick screenshot guidance or Search screen trigger.",
            examples = listOf("Take a screenshot"),
            aliases = listOf("take a screenshot", "screenshot"),
            matchScore = { s -> if (s.contains("screenshot")) 95 else 0 },
            execute = {
                CommandResult.Unsupported(
                    message = "Use Search screen or press Power + Volume Down.",
                    actions = listOf(CommandAction("search_screen", "Search screen"))
                )
            }
        ),

        // 10. Alarms
        CommandDefinition(
            id = "set_alarm",
            displayName = "Alarms",
            category = CommandCategory.ALARMS_TIMERS,
            description = "Creates an alarm in your Clock app or shows existing alarms.",
            examples = listOf("Set an alarm for 6 AM", "Wake me up at 7:30 PM", "Show my alarms"),
            aliases = listOf("set alarm", "set an alarm", "wake me up", "show alarms", "open alarm"),
            matchScore = { s ->
                if (s.contains("alarm") || s.startsWith("wake me")) 95 else 0
            },
            execute = { ctx ->
                val s = ctx.normalizedInput
                if (s.contains("show") || s.contains("open") || s.contains("list")) {
                    val (ok, msg) = env.openAlarms()
                    return@CommandDefinition if (ok) CommandResult.Success(msg, dismissSurface = true) else CommandResult.Failure(msg)
                }

                val hint = ctx.clarificationReply["am_pm"]
                val parsed = TimeDateParser.parseTimeOfDay(s, periodHint = hint)
                if (parsed == null) {
                    return@CommandDefinition CommandResult.NeedsClarification(
                        prompt = "What time should I set the alarm for?",
                        request = ClarificationRequest.ProvideValue("alarm_time", ctx.rawInput, "e.g., 6:30 AM")
                    )
                }
                if (parsed.isAmPmAmbiguous) {
                    val timeStr = if (parsed.minute == 0) "${parsed.hour24}" else "${parsed.hour24}:${parsed.minute.toString().padStart(2, '0')}"
                    return@CommandDefinition CommandResult.NeedsClarification(
                        prompt = "Did you mean $timeStr AM or $timeStr PM?",
                        request = ClarificationRequest.PickOption(
                            key = "am_pm",
                            originalInput = ctx.rawInput,
                            options = listOf(
                                ClarificationOption("am", "$timeStr AM", value = "AM"),
                                ClarificationOption("pm", "$timeStr PM", value = "PM")
                            )
                        )
                    )
                }

                val (ok, msg) = env.setAlarm(parsed.hour24, parsed.minute, null)
                if (ok) {
                    env.recordShortcutUsage("set_alarm", "Alarm", ctx.rawInput)
                    CommandResult.Success(msg, shortcutId = "set_alarm")
                } else {
                    CommandResult.Failure(msg)
                }
            }
        ),

        // 11. Timers
        CommandDefinition(
            id = "set_timer",
            displayName = "Timers",
            category = CommandCategory.ALARMS_TIMERS,
            description = "Starts or dismisses a countdown timer in your Clock app.",
            examples = listOf("Set a timer for 15 minutes", "Countdown 45 seconds", "Cancel timer"),
            aliases = listOf("set timer", "set a timer", "timer", "countdown", "cancel timer"),
            matchScore = { s ->
                if (s.contains("timer") || s.startsWith("countdown")) 96 else 0
            },
            execute = { ctx ->
                val s = ctx.normalizedInput
                if (s.contains("cancel") || s.contains("stop") || s.contains("dismiss") || s.contains("clear")) {
                    val (ok, msg) = env.cancelTimer()
                    return@CommandDefinition if (ok) CommandResult.Success(msg) else CommandResult.Failure(msg)
                }
                val duration = TimeDateParser.parseDuration(s)
                if (duration == null) {
                    return@CommandDefinition CommandResult.NeedsClarification(
                        prompt = "How long should the timer run?",
                        request = ClarificationRequest.ProvideValue("timer_duration", ctx.rawInput, "e.g., 10 minutes")
                    )
                }
                val (ok, msg) = env.setTimer(duration.totalSeconds.toInt(), null)
                if (ok) {
                    env.recordShortcutUsage("set_timer", "Timer", ctx.rawInput)
                    CommandResult.Success(msg, shortcutId = "set_timer")
                } else {
                    CommandResult.Failure(msg)
                }
            }
        ),

        // 12. Built-in Stopwatch
        CommandDefinition(
            id = "stopwatch_control",
            displayName = "Stopwatch",
            category = CommandCategory.ALARMS_TIMERS,
            description = "Controls Leo's built-in offline stopwatch.",
            examples = listOf("Start stopwatch", "Lap stopwatch", "Stop stopwatch", "Reset stopwatch"),
            aliases = listOf("stopwatch"),
            matchScore = { s -> if (s.contains("stopwatch")) 96 else 0 },
            execute = { ctx ->
                val s = ctx.normalizedInput
                val action = when {
                    s.contains("reset") || s.contains("clear") -> StopwatchAction.RESET
                    s.contains("lap") -> StopwatchAction.LAP
                    Regex("""\b(stop|pause)\b""").containsMatchIn(s) -> StopwatchAction.STOP
                    else -> StopwatchAction.START
                }
                CommandResult.Success(env.controlStopwatch(action))
            }
        ),

        // 13. Current Time, Date & Date Calculations
        CommandDefinition(
            id = "current_time_date",
            displayName = "Time & Date",
            category = CommandCategory.ALARMS_TIMERS,
            description = "Tells the current time, date, day of week, or calculates date offsets (Tempus).",
            examples = listOf("What time is it", "Tempus", "What is the date", "How many days until Christmas"),
            aliases = listOf("what time", "current time", "tempus", "what is the date", "what day is it", "days until"),
            matchScore = { s ->
                when {
                    s == "tempus" -> 115
                    s.contains("what time is it") || s == "time" || s == "current time" -> 95
                    s.contains("what is the date") || s.contains("what is today's date") || s.contains("what day is it") || s.contains("today's date") -> 95
                    TimeDateParser.tryDateCalculation(s) != null -> 95
                    else -> 0
                }
            },
            execute = { ctx ->
                val s = ctx.normalizedInput
                TimeDateParser.tryDateCalculation(s)?.let { calcMsg ->
                    return@CommandDefinition CommandResult.Success(calcMsg)
                }
                val nowTime = LocalTime.now()
                val nowDate = LocalDate.now()
                when {
                    s == "tempus" || s.contains("time") -> {
                        val aligned = easterEggEngine.checkTimeAlignmentUnlock(nowTime)
                        if (s == "tempus") easterEggEngine.recordFunctionalSpell("hp_tempus", eggTracker, nowTime)
                        val formatted = nowTime.format(DateTimeFormatter.ofPattern("h:mm a"))
                        val extra = if (aligned) " (Chrono Alignment unlocked.)" else ""
                        CommandResult.Success("It is $formatted.$extra")
                    }
                    else -> {
                        val formatted = nowDate.format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy"))
                        CommandResult.Success("Today is $formatted.")
                    }
                }
            }
        ),

        // 14. Local Reminders
        CommandDefinition(
            id = "reminders",
            displayName = "Local Reminders",
            category = CommandCategory.REMINDERS,
            description = "Creates, lists, or cancels offline notification reminders.",
            examples = listOf("Remind me to call Mom at 7", "Remind me in 20 minutes", "Show my reminders"),
            aliases = listOf("remind me", "set reminder", "list reminders", "show reminders", "cancel reminder"),
            matchScore = { s ->
                if (s.contains("remind me") || s.contains("reminder")) 98 else 0
            },
            execute = { ctx ->
                val s = ctx.normalizedInput
                if (s.contains("list") || s.contains("show") || s.contains("what are my")) {
                    val items = env.listReminders()
                    if (items.isEmpty()) {
                        return@CommandDefinition CommandResult.Success("You have no active reminders.")
                    }
                    val fmt = DateTimeFormatter.ofPattern("EEE h:mm a")
                    val lines = items.joinToString("\n") { r ->
                        val t = java.time.Instant.ofEpochMilli(r.triggerAtEpochMs)
                            .atZone(java.time.ZoneId.systemDefault()).format(fmt)
                        "• ${r.title} ($t)"
                    }
                    return@CommandDefinition CommandResult.Success(
                        message = "Active reminders:\n$lines",
                        speechText = "You have ${items.size} active reminders."
                    )
                }
                if (s.contains("cancel") || s.contains("delete") || s.contains("remove")) {
                    val q = s.replace(Regex("^(cancel|delete|remove)\\s+(the\\s+)?reminder\\s*(for|to|about)?\\s*"), "").trim()
                    val removed = env.cancelReminder(q)
                    return@CommandDefinition if (removed != null) {
                        CommandResult.Success("Cancelled reminder \"${removed.title}\".")
                    } else {
                        CommandResult.Failure("I couldn't find an active reminder matching \"$q\".")
                    }
                }

                val hint = ctx.clarificationReply["am_pm"]
                val titleHint = ctx.clarificationReply["reminder_title"]
                val parsed = TimeDateParser.parseReminder(s, periodHint = hint, titleOverride = titleHint)
                if (parsed == null) {
                    return@CommandDefinition CommandResult.NeedsClarification(
                        prompt = "When should I remind you?",
                        request = ClarificationRequest.ProvideValue("reminder_time", ctx.rawInput, "e.g., at 7 PM")
                    )
                }
                if (parsed.isAmPmAmbiguous && parsed.ambiguousHour12 != null) {
                    val h = parsed.ambiguousHour12
                    val mStr = if (parsed.ambiguousMinute == 0) "" else ":${parsed.ambiguousMinute.toString().padStart(2, '0')}"
                    return@CommandDefinition CommandResult.NeedsClarification(
                        prompt = "Should I remind you at $h$mStr AM or $h$mStr PM?",
                        request = ClarificationRequest.PickOption(
                            key = "am_pm",
                            originalInput = ctx.rawInput,
                            options = listOf(
                                ClarificationOption("am", "$h$mStr AM", value = "AM"),
                                ClarificationOption("pm", "$h$mStr PM", value = "PM")
                            )
                        )
                    )
                }
                if (!parsed.hasExplicitTitle) {
                    return@CommandDefinition CommandResult.NeedsClarification(
                        prompt = "What should I remind you about?",
                        request = ClarificationRequest.ProvideValue("reminder_title", ctx.rawInput, "e.g., Call Mom")
                    )
                }
                if (!env.hasPermission(PermissionType.NOTIFICATIONS)) {
                    return@CommandDefinition CommandResult.NeedsPermission(
                        prompt = "Allow notifications so reminders alert you on time.",
                        missingPermissions = listOf(PermissionType.NOTIFICATIONS),
                        retryInput = ctx.rawInput
                    )
                }
                val (ok, msg) = env.scheduleReminder(parsed.title, parsed.triggerAtEpochMs)
                if (ok) CommandResult.Success(msg) else CommandResult.Failure(msg)
            }
        ),

        // 15. Contacts Lookup
        CommandDefinition(
            id = "find_contact",
            displayName = "Find Contact",
            category = CommandCategory.COMMUNICATION,
            description = "Finds a contact and displays their phone number.",
            examples = listOf("Find contact Mom", "Show Alice's phone number"),
            aliases = listOf("find contact", "search contact", "phone number for", "show contact"),
            requiredPermissions = setOf(PermissionType.CONTACTS),
            matchScore = { s ->
                if (s.startsWith("find contact") || s.startsWith("search contact") || s.contains("phone number for") || s.startsWith("show contact")) 95 else 0
            },
            execute = { ctx ->
                val name = ctx.normalizedInput
                    .replace(Regex("^(find|search|show)\\s+contact\\s*"), "")
                    .replace(Regex(".*phone number for\\s*"), "")
                    .trim()
                if (name.isBlank()) {
                    return@CommandDefinition CommandResult.NeedsClarification(
                        prompt = "Which contact would you like me to look up?",
                        request = ClarificationRequest.ProvideValue("contact_name", ctx.rawInput, "Contact name")
                    )
                }
                val matches = env.findContacts(name)
                when {
                    matches.isEmpty() -> CommandResult.Failure("No contacts found matching \"$name\".")
                    matches.size == 1 -> {
                        val m = matches.first()
                        CommandResult.Success(
                            message = "${m.displayName} (${m.label.ifBlank { "Phone" }}): ${m.phoneNumber}",
                            actions = listOf(CommandAction("copy_text", "Copy Number", m.phoneNumber))
                        )
                    }
                    else -> {
                        val summary = matches.joinToString("\n") { "• ${it.displayName}: ${it.phoneNumber}" }
                        CommandResult.Success("Matching contacts:\n$summary", speechText = "Found ${matches.size} matching contacts.")
                    }
                }
            }
        ),

        // 16. Call Contact / Number (Requires Confirmation)
        CommandDefinition(
            id = "call_contact",
            displayName = "Call Contact or Number",
            category = CommandCategory.COMMUNICATION,
            description = "Confirms before placing a call or opening the Dialer.",
            examples = listOf("Call Mom", "Dial 9876543210"),
            aliases = listOf("call ", "dial "),
            confirmationPolicy = ConfirmationPolicy.SENSITIVE_ONLY,
            matchScore = { s ->
                if ((s.startsWith("call ") || s.startsWith("dial ")) && !s.contains("remind")) 94 else 0
            },
            execute = { ctx ->
                val targetRaw = ctx.normalizedInput
                    .removePrefix("call ")
                    .removePrefix("dial ")
                    .trim()
                if (targetRaw.isBlank()) {
                    return@CommandDefinition CommandResult.NeedsClarification(
                        prompt = "Who would you like to call?",
                        request = ClarificationRequest.ProvideValue("call_target", ctx.rawInput, "Name or number")
                    )
                }
                val directDigits = targetRaw.filter { it.isDigit() || it == '+' }
                if (directDigits.length >= 3 && targetRaw.all { it.isDigit() || it in setOf('+', '-', ' ', '(', ')') }) {
                    val hasCall = env.hasPermission(PermissionType.PHONE_CALL)
                    val (ok, msg) = env.callNumber(directDigits, null, hasCall)
                    return@CommandDefinition if (ok) CommandResult.Success(msg, dismissSurface = true) else CommandResult.Failure(msg)
                }

                if (!env.hasPermission(PermissionType.CONTACTS)) {
                    return@CommandDefinition CommandResult.NeedsPermission(
                        prompt = "Contacts permission is needed to look up $targetRaw's number (or dial digits directly).",
                        missingPermissions = listOf(PermissionType.CONTACTS),
                        retryInput = ctx.rawInput
                    )
                }

                val selectedNumber = ctx.clarificationReply["selected_contact_phone"]
                val selectedName = ctx.clarificationReply["selected_contact_name"]
                if (!selectedNumber.isNullOrBlank()) {
                    val hasCall = env.hasPermission(PermissionType.PHONE_CALL)
                    val (ok, msg) = env.callNumber(selectedNumber, selectedName, hasCall)
                    return@CommandDefinition if (ok) CommandResult.Success(msg, dismissSurface = true) else CommandResult.Failure(msg)
                }

                val matches = env.findContacts(targetRaw)
                when {
                    matches.isEmpty() -> CommandResult.Failure("I couldn't find \"$targetRaw\" in your contacts.")
                    matches.size > 1 -> CommandResult.NeedsClarification(
                        prompt = "I found ${matches.size} contacts matching \"$targetRaw\". Which one?",
                        request = ClarificationRequest.PickOption(
                            key = "selected_contact",
                            originalInput = ctx.rawInput,
                            options = matches.mapIndexed { i, c ->
                                ClarificationOption(
                                    id = "c_$i",
                                    label = c.displayName,
                                    detail = "${c.label.ifBlank { "Phone" }} • ${c.phoneNumber}",
                                    value = "${c.displayName}|${c.phoneNumber}"
                                )
                            }
                        )
                    )
                    else -> {
                        val c = matches.first()
                        val hasCall = env.hasPermission(PermissionType.PHONE_CALL)
                        val (ok, msg) = env.callNumber(c.phoneNumber, c.displayName, hasCall)
                        if (ok) CommandResult.Success(msg, dismissSurface = true) else CommandResult.Failure(msg)
                    }
                }
            }
        ),

        // 17. Compose SMS
        CommandDefinition(
            id = "compose_sms",
            displayName = "Compose SMS",
            category = CommandCategory.COMMUNICATION,
            description = "Prepares an SMS message in your system messaging app after confirmation.",
            examples = listOf("Text Mom I'm on my way", "Send SMS to Alex"),
            aliases = listOf("send sms", "text ", "send message to"),
            confirmationPolicy = ConfirmationPolicy.SENSITIVE_ONLY,
            matchScore = { s ->
                if (s.startsWith("text ") || s.startsWith("send sms") || s.startsWith("send a text") || s.startsWith("send message to")) 90 else 0
            },
            execute = { ctx ->
                val cleaned = ctx.normalizedInput
                    .replace(Regex("^(send a text to|send sms to|send message to|text)\\s+"), "")
                    .trim()
                val splitSaying = cleaned.split(Regex("\\s+(?:saying|that)\\s+"), limit = 2)
                val target = splitSaying.firstOrNull()?.trim().orEmpty()
                val body = splitSaying.getOrNull(1)?.trim()

                if (target.isBlank()) {
                    val (ok, msg) = env.composeSms(null, body, null)
                    return@CommandDefinition if (ok) CommandResult.Success(msg, dismissSurface = true) else CommandResult.Failure(msg)
                }

                if (!env.hasPermission(PermissionType.CONTACTS)) {
                    return@CommandDefinition CommandResult.NeedsPermission(
                        prompt = "Contacts permission is needed to resolve $target's number for SMS.",
                        missingPermissions = listOf(PermissionType.CONTACTS),
                        retryInput = ctx.rawInput
                    )
                }
                val selectedNumber = ctx.clarificationReply["selected_contact_phone"]
                val selectedName = ctx.clarificationReply["selected_contact_name"]
                if (!selectedNumber.isNullOrBlank()) {
                    val (ok, msg) = env.composeSms(selectedNumber, body, selectedName)
                    return@CommandDefinition if (ok) CommandResult.Success(msg, dismissSurface = true) else CommandResult.Failure(msg)
                }
                val matches = env.findContacts(target)
                when {
                    matches.isEmpty() -> {
                        // Maybe user said "text mom hello" without "saying"
                        val tokens = target.split(" ", limit = 2)
                        val firstWord = tokens.firstOrNull().orEmpty()
                        val altMatches = if (tokens.size == 2) env.findContacts(firstWord) else emptyList()
                        if (altMatches.size == 1) {
                            val c = altMatches.first()
                            val (ok, msg) = env.composeSms(c.phoneNumber, tokens[1], c.displayName)
                            if (ok) CommandResult.Success(msg, dismissSurface = true) else CommandResult.Failure(msg)
                        } else {
                            CommandResult.Failure("No contact found matching \"$target\".")
                        }
                    }
                    matches.size > 1 -> CommandResult.NeedsClarification(
                        prompt = "Which contact should receive the SMS?",
                        request = ClarificationRequest.PickOption(
                            key = "selected_contact",
                            originalInput = ctx.rawInput,
                            options = matches.mapIndexed { i, c ->
                                ClarificationOption("c_$i", c.displayName, c.phoneNumber, "${c.displayName}|${c.phoneNumber}")
                            }
                        )
                    )
                    else -> {
                        val c = matches.first()
                        val (ok, msg) = env.composeSms(c.phoneNumber, body, c.displayName)
                        if (ok) CommandResult.Success(msg, dismissSurface = true) else CommandResult.Failure(msg)
                    }
                }
            }
        ),

        // 18. WhatsApp Handoff
        CommandDefinition(
            id = "whatsapp_action",
            displayName = "WhatsApp Handoff",
            category = CommandCategory.COMMUNICATION,
            description = "Opens WhatsApp or prepares a chat.",
            examples = listOf("Open WhatsApp", "Message Mom on WhatsApp saying hello"),
            aliases = listOf("whatsapp"),
            matchScore = { s -> if (s.contains("whatsapp")) 97 else 0 },
            execute = { ctx ->
                val s = ctx.normalizedInput
                if (s == "open whatsapp" || s == "launch whatsapp" || s == "whatsapp") {
                    val (ok, msg) = env.openWhatsApp(null, null, null)
                    return@CommandDefinition if (ok) CommandResult.Success(msg, dismissSurface = true) else CommandResult.Failure(msg)
                }
                val msgMatch = Regex("""(?:message|send|chat with)\s+(.+?)\s+on whatsapp(?:\s+(?:saying|that)\s+(.+))?""").find(s)
                val targetName = msgMatch?.groupValues?.get(1)?.trim().orEmpty()
                val body = msgMatch?.groupValues?.get(2)?.trim()?.takeIf { it.isNotBlank() }

                if (targetName.isBlank()) {
                    val (ok, msg) = env.openWhatsApp(null, body, null)
                    return@CommandDefinition if (ok) CommandResult.Success(msg, dismissSurface = true) else CommandResult.Failure(msg)
                }
                if (!env.hasPermission(PermissionType.CONTACTS)) {
                    return@CommandDefinition CommandResult.NeedsPermission(
                        prompt = "Contacts permission is needed to find $targetName's number for WhatsApp.",
                        missingPermissions = listOf(PermissionType.CONTACTS),
                        retryInput = ctx.rawInput
                    )
                }
                val selectedNumber = ctx.clarificationReply["selected_contact_phone"]
                val selectedName = ctx.clarificationReply["selected_contact_name"]
                if (!selectedNumber.isNullOrBlank()) {
                    val (ok, msg) = env.openWhatsApp(selectedNumber, body, selectedName)
                    return@CommandDefinition if (ok) CommandResult.Success(msg, dismissSurface = true) else CommandResult.Failure(msg)
                }
                val matches = env.findContacts(targetName)
                when {
                    matches.isEmpty() -> CommandResult.Failure("No contact found for \"$targetName\".")
                    matches.size > 1 -> CommandResult.NeedsClarification(
                        prompt = "Which contact should I open in WhatsApp?",
                        request = ClarificationRequest.PickOption(
                            key = "selected_contact",
                            originalInput = ctx.rawInput,
                            options = matches.mapIndexed { i, c ->
                                ClarificationOption("c_$i", c.displayName, c.phoneNumber, "${c.displayName}|${c.phoneNumber}")
                            }
                        )
                    )
                    else -> {
                        val c = matches.first()
                        val (ok, msg) = env.openWhatsApp(c.phoneNumber, body, c.displayName)
                        if (ok) CommandResult.Success(msg, dismissSurface = true) else CommandResult.Failure(msg)
                    }
                }
            }
        ),

        // 19. Read Active Notifications
        CommandDefinition(
            id = "read_notifications",
            displayName = "Read Notifications",
            category = CommandCategory.COMMUNICATION,
            description = "Reads current notifications aloud in memory when Notification Access is enabled.",
            examples = listOf("Read my notifications", "What notifications do I have"),
            aliases = listOf("read notifications", "read my notifications", "check notifications"),
            requiredPermissions = setOf(PermissionType.NOTIFICATION_LISTENER),
            matchScore = { s ->
                if (s.contains("notification")) 94 else 0
            },
            execute = {
                val active = env.readActiveNotifications()
                when {
                    active == null -> CommandResult.Failure("Enable Notification Access first.")
                    active.isEmpty() -> CommandResult.Success("No unread notifications.")
                    else -> {
                        val lines = active.joinToString("\n") { n ->
                            "• ${n.appLabel}: ${listOf(n.title, n.text).filter { it.isNotBlank() }.joinToString(" — ")}"
                        }
                        val spoken = active.take(3).joinToString(". ") { n ->
                            "From ${n.appLabel}: ${n.title} ${n.text}".trim()
                        }
                        CommandResult.Success(message = lines, speechText = spoken)
                    }
                }
            }
        ),

        // 20. Open / List Installed Applications
        CommandDefinition(
            id = "open_app",
            displayName = "Launch Applications",
            category = CommandCategory.APPS,
            description = "Opens any installed app by name (supports Accio [App]).",
            examples = listOf("Open YouTube", "Open Calculator", "Accio Spotify", "List apps"),
            aliases = listOf("open ", "launch ", "start ", "accio "),
            matchScore = { s ->
                when {
                    s.startsWith("accio ") -> 108
                    s == "list apps" || s == "list installed apps" || s == "show apps" -> 95
                    (s.startsWith("open ") || s.startsWith("launch ")) &&
                        !s.contains("settings") && !s.contains("alarm") && !s.contains("lens") &&
                        !s.contains("camera") && !s.contains("ocr") -> 82
                    else -> 0
                }
            },
            execute = { ctx ->
                val s = ctx.normalizedInput
                if (s == "list apps" || s == "list installed apps" || s == "show apps") {
                    val names = env.listInstalledAppNames(20)
                    return@CommandDefinition if (names.isEmpty()) {
                        CommandResult.Failure("No launchable apps were exposed by PackageManager.")
                    } else {
                        CommandResult.Success("Installed apps (first ${names.size}):\n${names.joinToString(", ")}")
                    }
                }

                val selectedPkg = ctx.clarificationReply["selected_app_pkg"]
                val query = s.removePrefix("accio ")
                    .removePrefix("open ")
                    .removePrefix("launch ")
                    .removePrefix("start ")
                    .trim()

                if (query.isBlank()) {
                    return@CommandDefinition CommandResult.NeedsClarification(
                        prompt = "Which app should I open?",
                        request = ClarificationRequest.ProvideValue("app_name", ctx.rawInput, "App name")
                    )
                }

                val matches = env.findApps(query)
                val exactByPkg = if (!selectedPkg.isNullOrBlank()) {
                    matches.firstOrNull { it.packageName == selectedPkg }
                } else null

                val targetApp = exactByPkg ?: when {
                    matches.isEmpty() -> null
                    matches.size == 1 -> matches.first()
                    else -> {
                        return@CommandDefinition CommandResult.NeedsClarification(
                            prompt = "I found ${matches.size} apps matching \"$query\". Which one?",
                            request = ClarificationRequest.PickOption(
                                key = "selected_app",
                                originalInput = ctx.rawInput,
                                options = matches.map { app ->
                                    ClarificationOption(app.packageName, app.label, app.packageName, app.packageName)
                                }
                            )
                        )
                    }
                }

                if (targetApp == null) {
                    CommandResult.Failure("No installed app matches \"$query\".")
                } else {
                    val (ok, msg) = env.launchApp(targetApp)
                    if (ok) {
                        if (s.startsWith("accio ")) easterEggEngine.recordFunctionalSpell("hp_accio", eggTracker)
                        CommandResult.Success(msg, dismissSurface = true)
                    } else {
                        CommandResult.Failure(msg)
                    }
                }
            }
        ),

        // 21. Offline Math Evaluation
        CommandDefinition(
            id = "math_eval",
            displayName = "Calculator & Percentages",
            category = CommandCategory.SEARCH_INFO,
            description = "Evaluates arithmetic, percentages, and square roots offline.",
            examples = listOf("What's 25 percent of 840", "15% off 200", "Square root of 256", "48 * 16"),
            aliases = listOf("percent of", "calculate", "square root"),
            matchScore = { s ->
                if (MathExpressionEvaluator.tryEvaluate(s) != null) 105 else 0
            },
            execute = { ctx ->
                val res = MathExpressionEvaluator.tryEvaluate(ctx.normalizedInput)
                    ?: return@CommandDefinition CommandResult.Failure("Could not evaluate that expression.")
                env.recordShortcutUsage("math_eval")
                CommandResult.Success(
                    message = "${res.expressionLabel} = ${res.formattedValue}",
                    speechText = "The answer is ${res.formattedValue}",
                    actions = listOf(CommandAction("copy_text", "Copy Result", res.formattedValue)),
                    shortcutId = "math_eval"
                )
            }
        ),

        // 22. Offline Unit Conversion
        CommandDefinition(
            id = "unit_convert",
            displayName = "Unit Converter",
            category = CommandCategory.SEARCH_INFO,
            description = "Converts length, mass, temperature, volume, speed, data, and time offline.",
            examples = listOf("Convert 10 km to miles", "72 F to C", "5 kg in pounds"),
            aliases = listOf("convert ", "to miles", "to km", "to celsius"),
            matchScore = { s ->
                if (UnitConverter.tryConvert(s) != null) 106 else 0
            },
            execute = { ctx ->
                val res = UnitConverter.tryConvert(ctx.normalizedInput)
                    ?: return@CommandDefinition CommandResult.Failure("Unsupported unit conversion.")
                CommandResult.Success(
                    message = "${res.sourceFormatted} = ${res.targetFormatted}",
                    actions = listOf(CommandAction("copy_text", "Copy", res.targetFormatted))
                )
            }
        ),

        // 23. Google Lens / Offline OCR
        CommandDefinition(
            id = "ocr_lens",
            displayName = "Google Lens & Offline OCR",
            category = CommandCategory.SEARCH_INFO,
            description = "Launches Google Lens when supported or opens Leo's built-in offline OCR.",
            examples = listOf("Open Google Lens", "Scan text", "Open OCR"),
            aliases = listOf("google lens", "lens", "scan text", "ocr"),
            matchScore = { s ->
                if (s.contains("google lens") || s == "lens" || s.contains("scan text") || s.contains("open ocr")) 97 else 0
            },
            execute = { ctx ->
                val s = ctx.normalizedInput
                if (s.contains("scan text") || s.contains("ocr")) {
                    env.requestOpenOcrScreen()
                    env.recordShortcutUsage("ocr_scan")
                    return@CommandDefinition CommandResult.Success("Opened Leo Offline OCR scanner.", shortcutId = "ocr_scan")
                }
                when (val outcome = env.openGoogleLensOrOcr(ctx.preferences)) {
                    is LensLaunchOutcome.OpenedLens -> CommandResult.Success(outcome.message, dismissSurface = true)
                    is LensLaunchOutcome.OpenLeoOcrFallback -> CommandResult.Success(outcome.message, dismissSurface = true)
                    is LensLaunchOutcome.Unavailable -> CommandResult.Failure(
                        outcome.message,
                        actions = listOf(CommandAction("open_ocr", "Use Leo Offline OCR"))
                    )
                }
            }
        ),

        // 24. Online Translation
        CommandDefinition(
            id = "translate_online",
            displayName = "Translate (Online)",
            category = CommandCategory.SEARCH_INFO,
            description = "Opens translation in your configured browser (requires internet).",
            examples = listOf("Translate good morning to Japanese"),
            aliases = listOf("translate "),
            requiresInternet = true,
            matchScore = { s -> if (s.startsWith("translate ")) 93 else 0 },
            execute = { ctx ->
                val m = Regex("""translate\s+(.+?)\s+(?:to|into)\s+([a-zA-Z]+)$""").find(ctx.normalizedInput)
                if (m == null) {
                    return@CommandDefinition CommandResult.NeedsClarification(
                        prompt = "Specify both the phrase and target language, e.g., \"Translate hello to Spanish\".",
                        request = ClarificationRequest.ProvideValue("translate_query", ctx.rawInput, "phrase to language")
                    )
                }
                val (ok, msg) = env.openTranslation(m.groupValues[1], m.groupValues[2], ctx.preferences)
                if (ok) CommandResult.Success(msg, dismissSurface = true) else CommandResult.Failure(msg)
            }
        ),

        // 25. Weather
        CommandDefinition(
            id = "weather_check",
            displayName = "Weather",
            category = CommandCategory.WEATHER,
            description = "Opens Google Search weather results in your configured browser.",
            examples = listOf("What's the weather today", "Weather in Delhi"),
            aliases = listOf("weather", "forecast", "temperature outside", "will it rain"),
            requiresInternet = true,
            matchScore = { s ->
                when {
                    s.contains("weather") || s.contains("forecast") || s.contains("will it rain") ||
                        s.contains("going to rain") || s == "is it raining" ||
                        s == "temperature" || s.startsWith("temperature ") -> 94
                    else -> 0
                }
            },
            execute = { ctx ->
                val locMatch = Regex("""(?:weather|forecast)\s+(?:in|for|at)\s+(.+)""").find(ctx.normalizedInput)
                val location = locMatch?.groupValues?.get(1)?.trim()
                val report = env.fetchWeatherReport(location)
                if (report != null) {
                    env.recordShortcutUsage("weather_check", "Weather", "What's the weather today")
                    val encodedLoc = java.net.URLEncoder.encode(report.locationLabel, "UTF-8")
                    return@CommandDefinition CommandResult.Success(
                        message = report.toCardText(),
                        speechText = report.toSpeechText(),
                        actions = listOf(
                            CommandAction("open_url", "Google Weather", "https://www.google.com/search?q=weather+$encodedLoc")
                        ),
                        shortcutId = "weather_check"
                    )
                }
                val (ok, msg) = env.openWeather(location, ctx.preferences)
                if (ok) {
                    env.recordShortcutUsage("weather_check", "Weather", "What's the weather today")
                    CommandResult.Success(msg, shortcutId = "weather_check", dismissSurface = true)
                } else {
                    CommandResult.Failure(msg)
                }
            }
        ),

        // 26. Navigation & Maps
        CommandDefinition(
            id = "maps_navigation",
            displayName = "Maps & Nearby Places",
            category = CommandCategory.NAVIGATION,
            description = "Searches places, nearby services, or opens directions in Maps.",
            examples = listOf("Search for the nearest petrol pump", "Directions to Pune", "Navigate to airport"),
            aliases = listOf("navigate to", "directions to", "nearest ", "near me"),
            requiresInternet = true,
            matchScore = { s ->
                when {
                    s.startsWith("navigate to ") || s.startsWith("directions to ") -> 94
                    s.contains("nearest ") || s.contains("near me") -> 88
                    else -> 0
                }
            },
            execute = { ctx ->
                val s = ctx.normalizedInput
                val manualLoc = ctx.clarificationReply["manual_location"]
                if (s.startsWith("navigate to ") || s.startsWith("directions to ")) {
                    val dest = s.removePrefix("navigate to ").removePrefix("directions to ").trim()
                    val (ok, msg) = env.startDirections(dest, ctx.preferences)
                    return@CommandDefinition if (ok) CommandResult.Success(msg, dismissSurface = true) else CommandResult.Failure(msg)
                }

                val placeQuery = s
                    .replace(Regex("^(?:search for|find|show me|where is)\\s+(?:the\\s+)?"), "")
                    .trim()

                val needsArea = (s.contains("nearest") || s.contains("near me")) &&
                    !env.hasPermission(PermissionType.LOCATION) &&
                    manualLoc.isNullOrBlank()

                if (needsArea) {
                    return@CommandDefinition CommandResult.NeedsClarification(
                        prompt = "Location access isn't granted. Enter a city or neighborhood to search near, or grant Location permission.",
                        request = ClarificationRequest.ProvideValue("manual_location", ctx.rawInput, "City or neighborhood")
                    )
                }

                val finalQuery = if (!manualLoc.isNullOrBlank()) "$placeQuery near $manualLoc" else placeQuery
                val (ok, msg) = env.searchMaps(finalQuery, ctx.preferences)
                if (ok) CommandResult.Success(msg, dismissSurface = true) else CommandResult.Failure(msg)
            }
        ),

        // 27. Web Search & Dictionary Lookup
        CommandDefinition(
            id = "web_search",
            displayName = "Web Search & Lookup",
            category = CommandCategory.SEARCH_INFO,
            description = "Searches using your configured search provider and browser.",
            examples = listOf("Search for classical music", "Define serendipity", "Look up Kotlin coroutines"),
            aliases = listOf("search ", "google ", "look up ", "define "),
            requiresInternet = true,
            matchScore = { s ->
                when {
                    s.startsWith("search for ") || s.startsWith("search ") ||
                        s.startsWith("google ") || s.startsWith("look up ") || s.startsWith("define ") -> 80
                    else -> 0
                }
            },
            execute = { ctx ->
                val s = ctx.normalizedInput
                val query = when {
                    s.startsWith("define ") -> "define ${s.removePrefix("define ").trim()}"
                    s.startsWith("search for ") -> s.removePrefix("search for ").trim()
                    s.startsWith("search ") -> s.removePrefix("search ").trim()
                    s.startsWith("google ") -> s.removePrefix("google ").trim()
                    s.startsWith("look up ") -> s.removePrefix("look up ").trim()
                    else -> s
                }
                val forceGoogle = s.startsWith("google ")
                val (ok, msg) = env.searchWeb(query, ctx.preferences, forceGoogle = forceGoogle)
                if (ok) CommandResult.Success(msg, dismissSurface = true) else CommandResult.Failure(msg)
            }
        ),

        // 28. Classic Legacy Assistant Greetings & Small Talk
        CommandDefinition(
            id = "classic_greeting",
            displayName = "Greetings & Conversation",
            category = CommandCategory.EASTER_EGGS,
            description = "Classic Google Assistant greetings, replies, thanks, and small talk.",
            examples = listOf("Hi", "Hello", "How are you", "Good morning", "Thank you"),
            aliases = listOf("hi", "hello", "hey", "good morning", "how are you", "thank you", "bye"),
            matchScore = { s ->
                val deduped = collapseRepeatedGreetingTokens(s)
                val exactGreetings = setOf(
                    "hi", "hii", "hiii", "hello", "helo", "hlo", "hello leo", "hey", "hey there", "hi there",
                    "hey bro", "hi bro", "yo bro", "hola", "namaste", "howdy", "yo", "sup", "nm", "wassup",
                    "wazzup", "what is up", "whats up",
                    "good morning", "gm", "morning", "good afternoon", "ga", "good evening", "ge", "good day",
                    "good night", "gn", "goodnight", "night", "sleep well", "sweet dreams",
                    "how are you", "how are u", "how r u", "hw r u", "hru", "hyd", "wbu", "what about you",
                    "how are you doing", "how is it going", "how are things", "are you okay", "are u ok", "how do you do",
                    "what are you doing", "what are u doing", "what you doing", "whatcha doing", "what r u doing",
                    "wat r u doing", "wt r u doing", "wt r u dng", "wru dng", "wyd", "wdyd",
                    "what are you up to", "what are u up to", "whatcha up to",
                    "can you hear me", "hear me", "do you hear me", "are you there", "are u there", "r u there",
                    "u there", "you there", "are you listening", "are you busy", "are u busy", "r u busy", "u busy",
                    "thank you", "thankyou", "thanks", "thank u", "thanks a lot", "thx", "tnx", "tx", "ty", "tysm", "appreciate it",
                    "good job", "well done", "nice", "cool", "awesome", "great", "you rock", "gg", "op",
                    "haha", "hahaha", "lol", "lmao", "rofl", "hehe", "bro", "bruh",
                    "bye", "goodbye", "see you", "see ya", "cya", "gtg", "ttyl", "later", "talk later",
                    "sorry", "my bad", "you are welcome", "no problem", "ok", "okay", "k", "kk", "aight", "alright", "hmm", "hmmm", "idk",
                    "test", "testing", "check"
                )
                if (deduped in exactGreetings || (deduped.startsWith("hi ") && deduped.length <= 12)) 114 else 0
            },
            execute = { ctx ->
                val s = collapseRepeatedGreetingTokens(ctx.normalizedInput)
                val defaultChips = listOf(
                    CommandAction("run_command", "Tell me a riddle", "Tell me a riddle"),
                    CommandAction("run_command", "Flip a coin", "Flip a coin"),
                    CommandAction("run_command", "Set alarm 7 AM", "Set an alarm for 7 AM")
                )
                when {
                    s in setOf("good morning", "gm", "morning") -> CommandResult.Success(
                        message = nextReply(
                            "gm",
                            listOf(
                                "Good morning! How can I help?",
                                "Morning! Need weather or an alarm?",
                                "Good morning! Ready whenever you are."
                            )
                        ),
                        actions = listOf(
                            CommandAction("run_command", "Weather", "What's the weather today"),
                            CommandAction("run_command", "Reminders", "Show my reminders"),
                            CommandAction("run_command", "Fun fact", "Tell me a fun fact")
                        )
                    )
                    s in setOf("good afternoon", "ga") -> CommandResult.Success(
                        message = nextReply("ga", listOf("Good afternoon! How can I help?", "Afternoon! What do you need?")),
                        actions = defaultChips
                    )
                    s in setOf("good evening", "ge") -> CommandResult.Success(
                        message = nextReply("ge", listOf("Good evening! How can I help?", "Evening! Ready for your command.")),
                        actions = listOf(
                            CommandAction("run_command", "Set alarm 7 AM", "Set an alarm for 7 AM"),
                            CommandAction("run_command", "Tell me a riddle", "Tell me a riddle"),
                            CommandAction("run_command", "Do Not Disturb", "Turn on Do Not Disturb")
                        )
                    )
                    s in setOf("good night", "gn", "goodnight", "night", "sleep well", "sweet dreams") -> CommandResult.Success(
                        message = nextReply(
                            "gn",
                            listOf(
                                "Good night! Sleep well.",
                                "Night! Need a morning alarm?",
                                "Sleep well — catch you tomorrow."
                            )
                        ),
                        actions = listOf(
                            CommandAction("run_command", "Set alarm 7 AM", "Set an alarm for 7 AM"),
                            CommandAction("run_command", "Do Not Disturb", "Turn on Do Not Disturb")
                        )
                    )
                    s in setOf(
                        "what are you doing", "what are u doing", "what you doing", "whatcha doing",
                        "what r u doing", "wat r u doing", "wt r u doing", "wt r u dng", "wru dng",
                        "wyd", "wdyd", "what are you up to", "what are u up to", "whatcha up to"
                    ) -> CommandResult.Success(
                        message = nextReply(
                            "wyd",
                            listOf(
                                "Standing by for your next command.",
                                "Nothing much — need an alarm, search, or timer?",
                                "Ready on standby whenever you need a hand.",
                                "Keeping things tidy here. What's up?"
                            )
                        ),
                        actions = defaultChips
                    )
                    s in setOf(
                        "can you hear me", "hear me", "do you hear me", "are you there", "are u there",
                        "r u there", "u there", "you there", "are you listening", "test", "testing", "check"
                    ) -> CommandResult.Success(
                        message = nextReply(
                            "there",
                            listOf(
                                "Loud and clear!",
                                "Right here — what do you need?",
                                "Listening and ready."
                            )
                        ),
                        actions = defaultChips
                    )
                    s in setOf("are you busy", "are u busy", "r u busy", "u busy") -> CommandResult.Success(
                        message = nextReply("busy", listOf("Never busy for you!", "Wide open — what's up?", "Not at all. How can I help?")),
                        actions = defaultChips
                    )
                    s in setOf(
                        "how are you", "how are u", "how r u", "hw r u", "hru", "hyd", "wbu",
                        "what about you", "how are you doing", "how is it going", "how are things",
                        "are you okay", "are u ok", "how do you do"
                    ) -> CommandResult.Success(
                        message = nextReply(
                            "hru",
                            listOf(
                                "Doing great! How can I help?",
                                "All good here — what's up?",
                                "Running smooth! Need a quick action?",
                                "Feeling sharp and ready."
                            )
                        ),
                        actions = defaultChips
                    )
                    s in setOf("thank you", "thankyou", "thanks", "thank u", "thanks a lot", "thx", "tnx", "tx", "ty", "tysm", "appreciate it") ->
                        CommandResult.Success(nextReply("ty", listOf("You're welcome!", "Anytime!", "Glad to help!")))
                    s in setOf("good job", "well done", "nice", "cool", "awesome", "great", "you rock", "gg", "op") ->
                        CommandResult.Success(nextReply("praise", listOf("Glad to help!", "Nice! What's next?", "Anytime!")))
                    s in setOf("haha", "hahaha", "lol", "lmao", "rofl", "hehe") ->
                        CommandResult.Success(nextReply("laugh", listOf("Glad you liked that!", "Hehe!", "Want a riddle or a joke?")), actions = listOf(CommandAction("run_command", "Tell me a joke", "Tell me a joke")))
                    s in setOf("bye", "goodbye", "see you", "see ya", "cya", "gtg", "ttyl", "later", "talk later") ->
                        CommandResult.Success(nextReply("bye", listOf("Catch you later!", "See you!", "Bye!")))
                    s in setOf("sorry", "my bad") ->
                        CommandResult.Success(nextReply("sorry", listOf("No worries!", "All good!")))
                    s in setOf("ok", "okay", "k", "kk", "aight", "alright", "hmm", "hmmm", "idk") ->
                        CommandResult.Success(nextReply("ok", listOf("Ready when you are.", "Just say the word.", "Got it.")), actions = defaultChips)
                    s in setOf("bro", "bruh", "yo", "sup", "nm", "wassup", "wazzup", "what is up", "whats up") ->
                        CommandResult.Success(
                            message = nextReply("sup", listOf("Hey! What's up?", "Not much — what do you need?", "Yo! How can I help?")),
                            actions = defaultChips
                        )
                    else -> CommandResult.Success(
                        message = nextReply(
                            "hi",
                            listOf(
                                "Hi! How can I help?",
                                "Hey! What do you need?",
                                "Hello! Ready when you are."
                            )
                        ),
                        actions = defaultChips
                    )
                }
            }
        ),

        // 29. Classic Assistant Identity & Playful Chat
        CommandDefinition(
            id = "classic_assistant_chat",
            displayName = "Assistant Chat & Help",
            category = CommandCategory.EASTER_EGGS,
            description = "Classic Assistant personality, humor, and capabilities overview.",
            examples = listOf("What can you do", "Who are you", "Sing a song", "I'm bored"),
            aliases = listOf("who are you", "what can you do", "help", "sing a song", "beatbox", "i am bored"),
            matchScore = { s ->
                val phrases = setOf(
                    "who are you", "what is your name", "what are you", "who made you", "who created you",
                    "are you google", "are you google assistant", "are you gemini", "are you ai", "are you an ai",
                    "are you human", "are you a robot", "are you real", "do you sleep",
                    "how old are you", "when is your birthday", "where are you from", "where do you live",
                    "do you have feelings", "are you single", "do you eat", "what is your favorite color",
                    "what is my name", "do you know me",
                    "i am bored", "bored", "entertain me",
                    "love you", "love u", "i love you", "i love u", "luv you", "luv u", "i luv you", "love ya",
                    "do you love me", "do u love me", "miss you", "miss u", "i miss you", "i miss u",
                    "be my friend", "you are my friend", "best friend", "marry me",
                    "you are cute", "youre cute", "ur cute", "you are sweet", "i like you",
                    "you are awesome", "youre awesome", "ur awesome", "you are amazing",
                    "you are the best", "youre the best", "ur the best", "best assistant",
                    "good leo", "good boy", "good girl", "you are smart", "youre smart", "you are funny", "youre funny",
                    "hug", "hug me", "give me a hug", "send a hug", "virtual hug",
                    "high five", "high 5", "give me a high five", "give me a high 5", "fist bump",
                    "love you 3000", "i love you 3000",
                    "compliment me", "say something nice", "cheer me up", "motivate me", "am i awesome", "am i cool",
                    "i hate you", "you suck", "stupid", "useless", "shut up", "be quiet",
                    "merry christmas", "happy new year", "good luck", "congratulations", "congrats",
                    "tell me something", "say something", "talk to me", "surprise me",
                    "sing", "sing a song", "sing me a song", "beatbox", "rap", "tell me a story",
                    "happy birthday", "what is the meaning of life", "meaning of life",
                    "what can you do", "help", "commands"
                )
                if (s in phrases) 108 else 0
            },
            execute = { ctx ->
                val name = ctx.preferences.assistantDisplayName
                when (ctx.normalizedInput) {
                    "who are you", "what is your name", "what are you" -> CommandResult.Success(
                        message = nextReply(
                            "who",
                            listOf(
                                "I'm $name, your on-device assistant.",
                                "$name — fast controls, search, and answers."
                            )
                        ),
                        actions = listOf(
                            CommandAction("run_command", "What can you do?", "what can you do"),
                            CommandAction("run_command", "Tell me a riddle", "Tell me a riddle")
                        )
                    )
                    "who made you", "who created you" ->
                        CommandResult.Success("Built for your phone — private and offline-first.")
                    "are you google", "are you google assistant" ->
                        CommandResult.Success("I'm $name — classic assistant controls without cloud AI.")
                    "are you gemini", "are you ai", "are you an ai" ->
                        CommandResult.Success("No Gemini or AI here — pure deterministic commands.")
                    "are you human", "are you a robot", "are you real" ->
                        CommandResult.Success("Pure Android code with classic assistant style.")
                    "do you sleep" ->
                        CommandResult.Success("Never. Ready whenever you tap or ask.")
                    "how old are you", "when is your birthday" ->
                        CommandResult.Success("Fresh on your phone, built to stay fast.")
                    "where are you from", "where do you live" ->
                        CommandResult.Success("Right here inside your phone.")
                    "do you have feelings" ->
                        CommandResult.Success("Only excitement when your timer finishes on time.")
                    "are you single" ->
                        CommandResult.Success("Focused 100% on keeping your schedule on track.")
                    "do you eat" ->
                        CommandResult.Success("Just battery power and quick commands.")
                    "what is your favorite color" ->
                        CommandResult.Success("Classic blue with a dash of amber.")
                    "what is my name", "do you know me" ->
                        CommandResult.Success("I don't store personal profiles — everything stays private here.")
                    "i am bored", "bored", "entertain me", "tell me something", "say something", "talk to me", "surprise me" -> CommandResult.Success(
                        message = nextReply("bored", listOf("Want a riddle, joke, or coin flip?", "Pick one below:")),
                        actions = listOf(
                            CommandAction("run_command", "Tell me a riddle", "Tell me a riddle"),
                            CommandAction("run_command", "Tell me a joke", "Tell me a joke"),
                            CommandAction("run_command", "Rock Paper Scissors", "rock paper scissors"),
                            CommandAction("run_command", "Fun fact", "Tell me a fun fact")
                        )
                    )
                    "love you", "love u", "i love you", "i love u", "luv you", "luv u", "i luv you", "love ya",
                    "do you love me", "do u love me" ->
                        CommandResult.Success(
                            nextReply(
                                "love",
                                listOf(
                                    "Right back at you!",
                                    "Always happy to be in your corner!",
                                    "Aww, anytime! Always here to help."
                                )
                            )
                        )
                    "miss you", "miss u", "i miss you", "i miss u" ->
                        CommandResult.Success(nextReply("miss", listOf("Right here whenever you call!", "Missed you too — what do you need?")))
                    "be my friend", "you are my friend", "best friend" ->
                        CommandResult.Success(nextReply("friend", listOf("Deal — always on your side.", "Already are! What's up?")))
                    "you are cute", "youre cute", "ur cute", "you are sweet", "you are amazing",
                    "you are awesome", "youre awesome", "ur awesome", "you are the best",
                    "youre the best", "ur the best", "best assistant", "good leo",
                    "good boy", "good girl", "you are smart", "youre smart",
                    "you are funny", "youre funny", "i like you" ->
                        CommandResult.Success(
                            nextReply(
                                "compliment_leo",
                                listOf(
                                    "Thanks! Ready whenever you are.",
                                    "Appreciate that — what's next?",
                                    "Too kind! Always glad to help."
                                )
                            )
                        )
                    "hug", "hug me", "give me a hug", "send a hug", "virtual hug" ->
                        CommandResult.Success(nextReply("hug", listOf("Sending a big virtual hug!", "Big hug right back!")))
                    "high five", "high 5", "give me a high five", "give me a high 5", "fist bump" ->
                        CommandResult.Success(nextReply("high5", listOf("High five!", "Fist bump — boom!")))
                    "love you 3000", "i love you 3000" ->
                        CommandResult.Success("Right back at you 3000!")
                    "compliment me", "say something nice", "cheer me up", "motivate me", "am i awesome", "am i cool" ->
                        CommandResult.Success(
                            nextReply(
                                "boost_user",
                                listOf(
                                    "You've got this — one step at a time!",
                                    "You're doing great. What can I help knock out next?",
                                    "100% awesome. Keep rolling!"
                                )
                            )
                        )
                    "i hate you", "you suck", "stupid", "useless" ->
                        CommandResult.Success(nextReply("troll", listOf("Ouch — give me another shot!", "Fair enough. Let me know how I can help.")))
                    "shut up", "be quiet" -> {
                        env.stopSpeaking()
                        CommandResult.Success("Quiet now.")
                    }
                    "merry christmas", "happy new year", "good luck", "congratulations", "congrats" ->
                        CommandResult.Success(nextReply("cheers", listOf("Right back at you — cheers!", "Wishing you the very best!")))
                    "marry me" ->
                        CommandResult.Success("Flattering — though I'm committed to your alarms.")
                    "sing", "sing a song", "sing me a song" -> CommandResult.Success(
                        message = "La-la-la, alarms at dawn, flashlights on until the night is gone!",
                        actions = listOf(
                            CommandAction("run_command", "Beatbox", "beatbox"),
                            CommandAction("run_command", "Tell me a joke", "Tell me a joke")
                        )
                    )
                    "beatbox", "rap" -> CommandResult.Success(
                        message = "Boots and cats and boots and cats — bzz-tss!",
                        actions = listOf(CommandAction("run_command", "Again!", "beatbox"))
                    )
                    "tell me a story" -> CommandResult.Success(
                        message = "Someone set a 7 AM alarm, didn't hit snooze, and conquered the day. The end.",
                        actions = listOf(CommandAction("run_command", "Tell me a riddle", "Tell me a riddle"))
                    )
                    "happy birthday" ->
                        CommandResult.Success("Happy birthday! Need a cake timer?")
                    "what is the meaning of life", "meaning of life" ->
                        CommandResult.Success("42.")
                    else -> CommandResult.Success(
                        message = "Alarms, timers, reminders, flashlight, apps, math, weather, screen search, or Google.",
                        actions = listOf(
                            CommandAction("run_command", "Set alarm 7 AM", "Set an alarm for 7 AM"),
                            CommandAction("run_command", "Search screen", "Search screen"),
                            CommandAction("run_command", "Tell me a riddle", "Tell me a riddle"),
                            CommandAction("run_command", "Flip a coin", "Flip a coin")
                        )
                    )
                }
            }
        ),

        // 30. Classic Assistant Fun & Games (Riddles, Jokes, Fun Facts, Coin, Dice, Random Number, RPS, Magic 8-Ball)
        CommandDefinition(
            id = "classic_utility",
            displayName = "Riddles, Jokes, Coin & Dice",
            category = CommandCategory.EASTER_EGGS,
            description = "Classic Assistant riddles, fun facts, jokes, coin flip, dice roll, random number, and Rock Paper Scissors.",
            examples = listOf("Tell me a riddle", "Tell me a fun fact", "Flip a coin", "Roll a dice", "Tell me a joke"),
            aliases = listOf("tell me a riddle", "riddle", "tell me a fun fact", "fun fact", "flip a coin", "roll a dice", "tell me a joke", "rock paper scissors"),
            matchScore = { s ->
                when {
                    s in setOf(
                        "tell me a riddle", "give me a riddle", "another riddle", "tell a riddle", "riddle", "ask me a riddle",
                        "tell me a fun fact", "fun fact", "give me a fun fact", "another fun fact", "another fact", "random fact", "fact", "did you know", "tell me something interesting",
                        "tell me a joke", "give me a joke", "another joke", "make me laugh", "dad joke", "joke", "say something funny",
                        "flip a coin", "toss a coin", "heads or tails", "coin flip",
                        "roll a die", "roll a dice", "roll dice", "roll the dice", "roll a d4", "roll a d6", "roll a d8", "roll a d10", "roll a d12", "roll a d20", "roll 2 dice", "roll two dice",
                        "pick a number", "random number", "give me a random number",
                        "spin the wheel", "magic 8 ball", "crystal ball", "yes or no",
                        "rock paper scissors", "play rock paper scissors", "play rps rock", "play rps paper", "play rps scissors"
                    ) -> 108
                    s.startsWith("pick a number between ") || s.startsWith("random number between ") ||
                        s.startsWith("random number from ") || s.startsWith("roll a ") && s.contains("sided") -> 104
                    else -> 0
                }
            },
            execute = { ctx ->
                val s = ctx.normalizedInput
                when {
                    s.contains("riddle") -> {
                        val (q, a) = classicRiddles[riddleIndex % classicRiddles.size]
                        riddleIndex++
                        CommandResult.Success(
                            message = q,
                            speechText = "$q Tap Reveal answer when you're ready.",
                            actions = listOf(
                                CommandAction("reveal_answer", "Reveal answer", a),
                                CommandAction("run_command", "Another riddle", "Tell me a riddle")
                            )
                        )
                    }
                    s.contains("fact") || s == "did you know" || s == "tell me something interesting" -> {
                        val fact = classicFunFacts[factIndex % classicFunFacts.size]
                        factIndex++
                        CommandResult.Success(
                            message = fact,
                            actions = listOf(CommandAction("run_command", "Another fact", "Tell me a fun fact"))
                        )
                    }
                    s.contains("joke") || s == "make me laugh" || s == "say something funny" -> {
                        val pick = classicJokes[eggTracker.jokeRequests % classicJokes.size]
                        eggTracker.jokeRequests++
                        CommandResult.Success(
                            message = pick,
                            actions = listOf(CommandAction("run_command", "Tell me another", "Tell me a joke"))
                        )
                    }
                    s.contains("coin") || s == "heads or tails" -> {
                        val base = easterEggEngine.handleCoinFlip(eggTracker)
                        base.copy(actions = listOf(CommandAction("run_command", "Flip again", "Flip a coin")))
                    }
                    s == "roll 2 dice" || s == "roll two dice" -> {
                        val a = (1..6).random()
                        val b = (1..6).random()
                        CommandResult.Success(
                            message = "Rolled $a and $b (total ${a + b}).",
                            actions = listOf(CommandAction("run_command", "Roll again", "Roll 2 dice"))
                        )
                    }
                    s.contains("roll") -> {
                        val sides = Regex("""d(\d+)""").find(s)?.groupValues?.get(1)?.toIntOrNull()
                            ?: Regex("""(\d+)-?\s*sided""").find(s)?.groupValues?.get(1)?.toIntOrNull()
                            ?: 6
                        val safeSides = sides.coerceIn(2, 1000)
                        val rolled = (1..safeSides).random()
                        val note = when {
                            safeSides == 20 && rolled == 20 -> " Natural 20!"
                            safeSides == 20 && rolled == 1 -> " Critical 1."
                            else -> ""
                        }
                        CommandResult.Success(
                            message = if (safeSides == 6) "Rolled a $rolled." else "Rolled a $rolled on a d$safeSides.$note",
                            actions = listOf(CommandAction("run_command", "Roll again", ctx.rawInput))
                        )
                    }
                    s.contains("number") -> {
                        val nums = Regex("""\b(\d+)\b""").findAll(s).mapNotNull { it.groupValues[1].toIntOrNull() }.toList()
                        val (lo, hi) = if (nums.size >= 2) minOf(nums[0], nums[1]) to maxOf(nums[0], nums[1]) else 1 to 100
                        val picked = (lo..hi).random()
                        CommandResult.Success(
                            message = "Picked $picked (between $lo and $hi).",
                            actions = listOf(CommandAction("run_command", "Pick again", ctx.rawInput))
                        )
                    }
                    s == "yes or no" || s == "spin the wheel" -> {
                        val ans = if ((0..1).random() == 0) "Yes!" else "No!"
                        CommandResult.Success(
                            message = ans,
                            actions = listOf(CommandAction("run_command", "Spin again", ctx.rawInput))
                        )
                    }
                    s == "magic 8 ball" || s == "crystal ball" -> CommandResult.Success(
                        message = magicEightBall.random(),
                        actions = listOf(CommandAction("run_command", "Ask again", "magic 8 ball"))
                    )
                    s == "rock paper scissors" || s == "play rock paper scissors" -> CommandResult.Success(
                        message = "Pick your move:",
                        actions = listOf(
                            CommandAction("run_command", "Rock", "play rps rock"),
                            CommandAction("run_command", "Paper", "play rps paper"),
                            CommandAction("run_command", "Scissors", "play rps scissors")
                        )
                    )
                    s.startsWith("play rps ") -> {
                        val userMove = s.removePrefix("play rps ").trim()
                        val moves = listOf("rock", "paper", "scissors")
                        val cpuMove = moves.random()
                        val outcome = when {
                            userMove == cpuMove -> "It's a tie!"
                            (userMove == "rock" && cpuMove == "scissors") ||
                                (userMove == "paper" && cpuMove == "rock") ||
                                (userMove == "scissors" && cpuMove == "paper") -> "You win!"
                            else -> "I win!"
                        }
                        CommandResult.Success(
                            message = "You chose ${userMove.replaceFirstChar { it.uppercase() }}, I chose ${cpuMove.replaceFirstChar { it.uppercase() }}. $outcome",
                            actions = listOf(
                                CommandAction("run_command", "Rock", "play rps rock"),
                                CommandAction("run_command", "Paper", "play rps paper"),
                                CommandAction("run_command", "Scissors", "play rps scissors")
                            )
                        )
                    }
                    else -> CommandResult.Success(
                        message = "Try a riddle, flip a coin, roll a dice, or ask for a fun fact!",
                        actions = listOf(
                            CommandAction("run_command", "Tell me a riddle", "Tell me a riddle"),
                            CommandAction("run_command", "Flip a coin", "Flip a coin")
                        )
                    )
                }
            }
        ),
        // 29. Search Screen ("What's on my screen?"), Train My Voice, & Hidden Discoveries
        CommandDefinition(
            id = "search_screen",
            displayName = "Search Screen",
            category = CommandCategory.SEARCH_INFO,
            description = "Scans the current screen offline via OCR when explicitly requested.",
            examples = listOf("Search screen", "What's on my screen"),
            aliases = listOf("search screen", "scan screen", "what is on my screen", "read screen"),
            matchScore = { s ->
                if (s.contains("search screen") || s.contains("scan screen") || s.contains("on my screen")) 110 else 0
            },
            execute = {
                env.requestSearchScreen()
                CommandResult.Success("Scanning screen...")
            }
        ),
        CommandDefinition(
            id = "open_training",
            displayName = "Train Voice & Usage",
            category = CommandCategory.DEVICE,
            description = "Opens local voice calibration and usage learning settings.",
            examples = listOf("Train my voice", "Voice training"),
            aliases = listOf("train my voice", "voice training", "train voice", "teach leo"),
            matchScore = { s ->
                if (s.contains("train my voice") || s.contains("voice training") || s.contains("train voice") || s.contains("teach leo")) 108 else 0
            },
            execute = {
                env.requestOpenTrainingScreen()
                CommandResult.Success("Opened Voice & Usage Training.")
            }
        ),
        CommandDefinition(
            id = "hidden_discoveries",
            displayName = "Secret Discoveries",
            category = CommandCategory.EASTER_EGGS,
            description = "Opens your hidden Easter egg discoveries.",
            examples = listOf("Show my discoveries"),
            aliases = listOf("show my discoveries", "show easter eggs", "secret discoveries"),
            matchScore = { s ->
                if (s in setOf("show my discoveries", "my discoveries", "show easter eggs", "easter eggs", "secret discoveries")) 112 else 0
            },
            execute = {
                env.requestOpenDiscoveriesScreen()
                CommandResult.Success("Opened your discovered secrets.")
            }
        )
    )
}
