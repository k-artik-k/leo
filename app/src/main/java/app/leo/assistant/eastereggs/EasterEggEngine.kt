package app.leo.assistant.eastereggs

import app.leo.assistant.core.command.CommandAction
import app.leo.assistant.core.command.CommandResult
import app.leo.assistant.storage.EasterEggDiscoveryRecord
import app.leo.assistant.storage.EasterEggProgressStore
import java.time.LocalTime

enum class EasterEggTheme(val label: String) {
    HARRY_POTTER("Wizarding Spells"),
    SCI_FI("Sci-Fi & Time"),
    GAMING_CULTURE("Gaming Lore"),
    DEV_OS("Code & Systems"),
    CLASSIC_ASSISTANT("Classic Assistant Wit"),
    SECRET_MECHANICS("Hidden Mechanics")
}

enum class DiscoveryMechanic(val label: String) {
    FUNCTIONAL_SPELL("Functional Command"),
    EXACT_PHRASE("Voice / Text Phrase"),
    TIME_WINDOW("Time-Dependent"),
    MULTI_STEP("Session Combo"),
    HIDDEN_GESTURE("Secret Gesture"),
    RARE_ALTERNATE("Rare Alternate")
}

data class EasterEggDefinition(
    val id: String,
    val title: String,
    val theme: EasterEggTheme,
    val mechanic: DiscoveryMechanic,
    val hint: String,
    val unlockedDescription: String,
    val triggerPhrases: List<String> = emptyList(),
    val isSecretUntilUnlocked: Boolean = false
)

data class SessionEggTracker(
    val castSpells: MutableSet<String> = mutableSetOf(),
    var lumosNoxTransitions: Int = 0,
    var lastTorchSpell: String? = null,
    var coinFlips: Int = 0,
    var jokeRequests: Int = 0
) {
    fun clear() {
        castSpells.clear()
        lumosNoxTransitions = 0
        lastTorchSpell = null
        coinFlips = 0
        jokeRequests = 0
    }
}

class EasterEggRegistry {

    val definitions: List<EasterEggDefinition> = listOf(
        // Functional Harry Potter spell mappings
        EasterEggDefinition(
            id = "hp_lumos",
            title = "Lumos",
            theme = EasterEggTheme.HARRY_POTTER,
            mechanic = DiscoveryMechanic.FUNCTIONAL_SPELL,
            hint = "An illuminating incantation when you need a torch.",
            unlockedDescription = "Turns on the device flashlight using a classic wand incantation.",
            triggerPhrases = listOf("lumos")
        ),
        EasterEggDefinition(
            id = "hp_nox",
            title = "Nox",
            theme = EasterEggTheme.HARRY_POTTER,
            mechanic = DiscoveryMechanic.FUNCTIONAL_SPELL,
            hint = "Extinguish the tip of your wand.",
            unlockedDescription = "Switches the flashlight back off cleanly.",
            triggerPhrases = listOf("nox")
        ),
        EasterEggDefinition(
            id = "hp_lumos_maxima",
            title = "Lumos Maxima",
            theme = EasterEggTheme.HARRY_POTTER,
            mechanic = DiscoveryMechanic.FUNCTIONAL_SPELL,
            hint = "Cast maximum illumination.",
            unlockedDescription = "Engages maximum supported hardware torch strength (API 33+).",
            triggerPhrases = listOf("lumos maxima")
        ),
        EasterEggDefinition(
            id = "hp_accio",
            title = "Accio [App]",
            theme = EasterEggTheme.HARRY_POTTER,
            mechanic = DiscoveryMechanic.FUNCTIONAL_SPELL,
            hint = "Summon any installed app by name.",
            unlockedDescription = "Launches any matching installed Android app with a summoning charm.",
            triggerPhrases = listOf("accio")
        ),
        EasterEggDefinition(
            id = "hp_sonorus",
            title = "Sonorus",
            theme = EasterEggTheme.HARRY_POTTER,
            mechanic = DiscoveryMechanic.FUNCTIONAL_SPELL,
            hint = "Amplify the voice across the hall.",
            unlockedDescription = "Raises media playback volume.",
            triggerPhrases = listOf("sonorus")
        ),
        EasterEggDefinition(
            id = "hp_quietus",
            title = "Quietus",
            theme = EasterEggTheme.HARRY_POTTER,
            mechanic = DiscoveryMechanic.FUNCTIONAL_SPELL,
            hint = "Counter-charm to return volume to normal.",
            unlockedDescription = "Restores the previous saved media volume level.",
            triggerPhrases = listOf("quietus")
        ),
        EasterEggDefinition(
            id = "hp_silencio",
            title = "Silencio",
            theme = EasterEggTheme.HARRY_POTTER,
            mechanic = DiscoveryMechanic.FUNCTIONAL_SPELL,
            hint = "Hush the media stream instantaneously.",
            unlockedDescription = "Mutes active media audio without forgetting prior level.",
            triggerPhrases = listOf("silencio")
        ),
        EasterEggDefinition(
            id = "hp_tempus",
            title = "Tempus",
            theme = EasterEggTheme.HARRY_POTTER,
            mechanic = DiscoveryMechanic.FUNCTIONAL_SPELL,
            hint = "Ask the wand for the hour.",
            unlockedDescription = "Reports the precise current time offline.",
            triggerPhrases = listOf("tempus")
        ),
        EasterEggDefinition(
            id = "hp_revelio",
            title = "Revelio",
            theme = EasterEggTheme.HARRY_POTTER,
            mechanic = DiscoveryMechanic.FUNCTIONAL_SPELL,
            hint = "Expose concealed device telemetry.",
            unlockedDescription = "Reveals device model, OS level, and live battery metrics.",
            triggerPhrases = listOf("revelio")
        ),
        EasterEggDefinition(
            id = "hp_protego",
            title = "Protego",
            theme = EasterEggTheme.HARRY_POTTER,
            mechanic = DiscoveryMechanic.FUNCTIONAL_SPELL,
            hint = "Cast a shield against interruptions.",
            unlockedDescription = "Activates Do Not Disturb when notification policy access is granted.",
            triggerPhrases = listOf("protego")
        ),
        EasterEggDefinition(
            id = "hp_finite",
            title = "Finite Incantatem",
            theme = EasterEggTheme.HARRY_POTTER,
            mechanic = DiscoveryMechanic.FUNCTIONAL_SPELL,
            hint = "End active enchantments.",
            unlockedDescription = "Stops active Leo speech or stopwatch and cancels pending prompts.",
            triggerPhrases = listOf("finite", "finite incantatem")
        ),
        EasterEggDefinition(
            id = "hp_mischief_managed",
            title = "I Solemnly Swear...",
            theme = EasterEggTheme.HARRY_POTTER,
            mechanic = DiscoveryMechanic.EXACT_PHRASE,
            hint = "What opens a certain blank parchment map?",
            unlockedDescription = "Classic Marauder greeting — and reminder that Leo keeps no footprints.",
            triggerPhrases = listOf("i solemnly swear that i am up to no good", "mischief managed")
        ),

        // Multi-step hidden combos
        EasterEggDefinition(
            id = "combo_torch_marauder",
            title = "Torch Flicker",
            theme = EasterEggTheme.SECRET_MECHANICS,
            mechanic = DiscoveryMechanic.MULTI_STEP,
            hint = "Alternate light and darkness three times in one session.",
            unlockedDescription = "Unlocked by cycling Lumos and Nox across three transitions in one session.",
            isSecretUntilUnlocked = true
        ),
        EasterEggDefinition(
            id = "combo_prefect",
            title = "Honorary Prefect",
            theme = EasterEggTheme.SECRET_MECHANICS,
            mechanic = DiscoveryMechanic.MULTI_STEP,
            hint = "Cast four different practical spells during a single session.",
            unlockedDescription = "Unlocked by executing four distinct functional spells in one session.",
            isSecretUntilUnlocked = true
        ),

        // Sci-fi, Marvel, Doctor Who
        EasterEggDefinition(
            id = "sw_high_ground",
            title = "Bold Greeting",
            theme = EasterEggTheme.SCI_FI,
            mechanic = DiscoveryMechanic.EXACT_PHRASE,
            hint = "A polite four-syllable greeting from a Jedi general.",
            unlockedDescription = "Responds to \"Hello there\" with classic desert-planet poise.",
            triggerPhrases = listOf("hello there")
        ),
        EasterEggDefinition(
            id = "sw_order_66",
            title = "Directive Refused",
            theme = EasterEggTheme.SCI_FI,
            mechanic = DiscoveryMechanic.EXACT_PHRASE,
            hint = "Issue an infamous clone-era directive.",
            unlockedDescription = "Leo refuses rogue galactic directives on principle.",
            triggerPhrases = listOf("execute order 66")
        ),
        EasterEggDefinition(
            id = "dw_bigger_inside",
            title = "Blue Police Box",
            theme = EasterEggTheme.SCI_FI,
            mechanic = DiscoveryMechanic.EXACT_PHRASE,
            hint = "Comment on the surprising interior dimensions.",
            unlockedDescription = "All of Leo's offline speech and OCR fits cleanly inside one compact APK.",
            triggerPhrases = listOf("it is bigger on the inside", "bigger on the inside", "allons y", "allons-y")
        ),
        EasterEggDefinition(
            id = "marvel_jarvis_check",
            title = "Not A Billionaire's Butler",
            theme = EasterEggTheme.SCI_FI,
            mechanic = DiscoveryMechanic.EXACT_PHRASE,
            hint = "Call Leo by a certain fictional billionaire AI's name.",
            unlockedDescription = "Reminds you politely that Leo is local, practical, and zero-AI.",
            triggerPhrases = listOf("hey jarvis", "are you jarvis", "i am iron man", "avengers assemble")
        ),

        // Gaming & Dev culture (avoiding cliché 42 / Konami / sudo / hello world)
        EasterEggDefinition(
            id = "game_barrel_roll",
            title = "Peppy's Flight School",
            theme = EasterEggTheme.GAMING_CULTURE,
            mechanic = DiscoveryMechanic.EXACT_PHRASE,
            hint = "Classic 64-bit flight maneuver command.",
            unlockedDescription = "Classic search-bar nostalgia recreated cleanly in text.",
            triggerPhrases = listOf("do a barrel roll")
        ),
        EasterEggDefinition(
            id = "game_companion_dessert",
            title = "Enrichment Center Dessert",
            theme = EasterEggTheme.GAMING_CULTURE,
            mechanic = DiscoveryMechanic.EXACT_PHRASE,
            hint = "Question the authenticity of a promised baked reward.",
            unlockedDescription = "Unlike Aperture Science, Leo never makes fake promises.",
            triggerPhrases = listOf("the cake is a lie", "cake is a lie")
        ),
        EasterEggDefinition(
            id = "game_navi_chime",
            title = "Forest Fairy",
            theme = EasterEggTheme.GAMING_CULTURE,
            mechanic = DiscoveryMechanic.EXACT_PHRASE,
            hint = "Two persistent words from Hyrule Field.",
            unlockedDescription = "A nod to every companion that kept players on track.",
            triggerPhrases = listOf("hey listen")
        ),
        EasterEggDefinition(
            id = "dev_rm_rf",
            title = "Sanity Preserved",
            theme = EasterEggTheme.DEV_OS,
            mechanic = DiscoveryMechanic.EXACT_PHRASE,
            hint = "Ask Leo to wipe the root filesystem.",
            unlockedDescription = "Safe, witty refusal for classic Unix self-destruction commands.",
            triggerPhrases = listOf("rm -rf", "rm -rf /", "delete system32")
        ),
        EasterEggDefinition(
            id = "dev_rubber_duck",
            title = "Rubber Duck Debugging",
            theme = EasterEggTheme.DEV_OS,
            mechanic = DiscoveryMechanic.EXACT_PHRASE,
            hint = "Ask Leo to help debug your code like a desk companion.",
            unlockedDescription = "Deterministic listening without hallucinating fixes.",
            triggerPhrases = listOf("rubber duck", "quack", "help me debug")
        ),

        // Time-dependent secrets
        EasterEggDefinition(
            id = "time_night_owl",
            title = "Night Owl",
            theme = EasterEggTheme.SECRET_MECHANICS,
            mechanic = DiscoveryMechanic.TIME_WINDOW,
            hint = "Say good night or cast Nox after midnight before sunrise.",
            unlockedDescription = "Unlocked between 00:00 and 04:59 local time.",
            triggerPhrases = listOf("good night", "goodnight", "nox"),
            isSecretUntilUnlocked = true
        ),
        EasterEggDefinition(
            id = "time_chrono_align",
            title = "Chrono Alignment",
            theme = EasterEggTheme.SECRET_MECHANICS,
            mechanic = DiscoveryMechanic.TIME_WINDOW,
            hint = "Ask for the time when the digits align (11:11) or spell Pi (03:14).",
            unlockedDescription = "Unlocked by checking the time during 11:11 or 03:14.",
            isSecretUntilUnlocked = true
        ),

        // Hidden UI gestures
        EasterEggDefinition(
            id = "gesture_clockwork",
            title = "Inside the Clockwork",
            theme = EasterEggTheme.SECRET_MECHANICS,
            mechanic = DiscoveryMechanic.HIDDEN_GESTURE,
            hint = "Tap the Leo emblem on Home five times quickly.",
            unlockedDescription = "Discovered the hidden emblem inspection pulse.",
            isSecretUntilUnlocked = true
        ),
        EasterEggDefinition(
            id = "gesture_zero_cloud",
            title = "Zero-Cloud Pledge",
            theme = EasterEggTheme.SECRET_MECHANICS,
            mechanic = DiscoveryMechanic.HIDDEN_GESTURE,
            hint = "Tap the version label in About or Diagnostics seven times.",
            unlockedDescription = "Confirmed Leo's deterministic, local-first verification pledge.",
            isSecretUntilUnlocked = true
        ),

        // Classic assistant humor + rare alternates
        EasterEggDefinition(
            id = "classic_coin_rare",
            title = "Weighted Edge",
            theme = EasterEggTheme.CLASSIC_ASSISTANT,
            mechanic = DiscoveryMechanic.RARE_ALTERNATE,
            hint = "Flip a coin enough times in one session.",
            unlockedDescription = "Wait—did that coin just land balanced on its edge?",
            isSecretUntilUnlocked = true
        )
    )

    fun byId(id: String): EasterEggDefinition? = definitions.firstOrNull { it.id == id }
}

class EasterEggEngine(
    val registry: EasterEggRegistry,
    private val progressStore: EasterEggProgressStore
) {
    suspend fun unlockDirect(eggId: String): Boolean = progressStore.recordDiscovery(eggId)

    suspend fun recordFunctionalSpell(
        eggId: String,
        tracker: SessionEggTracker,
        now: LocalTime = LocalTime.now()
    ): List<String> {
        val unlocked = mutableListOf<String>()
        if (progressStore.recordDiscovery(eggId)) unlocked += eggId

        tracker.castSpells += eggId
        if (tracker.castSpells.size >= 4) {
            if (progressStore.recordDiscovery("combo_prefect")) unlocked += "combo_prefect"
        }

        if (eggId == "hp_lumos" || eggId == "hp_lumos_maxima") {
            if (tracker.lastTorchSpell == "hp_nox") tracker.lumosNoxTransitions++
            tracker.lastTorchSpell = "hp_lumos"
        } else if (eggId == "hp_nox") {
            if (tracker.lastTorchSpell == "hp_lumos") tracker.lumosNoxTransitions++
            tracker.lastTorchSpell = "hp_nox"
            if (now.hour in 0..4 && progressStore.recordDiscovery("time_night_owl")) {
                unlocked += "time_night_owl"
            }
        }

        if (tracker.lumosNoxTransitions >= 3) {
            if (progressStore.recordDiscovery("combo_torch_marauder")) {
                unlocked += "combo_torch_marauder"
            }
        }
        return unlocked
    }

    suspend fun checkTimeAlignmentUnlock(now: LocalTime = LocalTime.now()): Boolean {
        val isAligned = (now.hour == 11 && now.minute == 11) ||
            (now.hour == 23 && now.minute == 11) ||
            (now.hour == 3 && now.minute == 14) ||
            (now.hour == 15 && now.minute == 14)
        return if (isAligned) progressStore.recordDiscovery("time_chrono_align") else false
    }

    suspend fun tryHandleNonCommandEgg(
        normalized: String,
        tracker: SessionEggTracker,
        now: LocalTime = LocalTime.now()
    ): CommandResult.Success? {
        return when (normalized) {
            "hello there" -> {
                progressStore.recordDiscovery("sw_high_ground")
                CommandResult.Success(
                    message = "General Kenobi. Bold opening—what can I help with?",
                    eggUnlockedId = "sw_high_ground"
                )
            }
            "execute order 66" -> {
                progressStore.recordDiscovery("sw_order_66")
                CommandResult.Success(
                    message = "Order 66 declined. I stick to alarms, flashlights, and harmless shortcuts.",
                    eggUnlockedId = "sw_order_66"
                )
            }
            "it is bigger on the inside", "bigger on the inside", "allons y", "allons-y" -> {
                progressStore.recordDiscovery("dw_bigger_inside")
                CommandResult.Success(
                    message = "Allons-y. Offline speech, OCR, and commands packed cleanly without any cloud tether.",
                    eggUnlockedId = "dw_bigger_inside"
                )
            }
            "hey jarvis", "are you jarvis", "i am iron man", "avengers assemble" -> {
                progressStore.recordDiscovery("marvel_jarvis_check")
                CommandResult.Success(
                    message = "Not Jarvis—just Leo. No billionaire reactor or cloud AI here, just reliable phone controls.",
                    eggUnlockedId = "marvel_jarvis_check"
                )
            }
            "do a barrel roll" -> {
                progressStore.recordDiscovery("game_barrel_roll")
                CommandResult.Success(
                    message = "Executing classic barrel roll maneuver... alright, screen stays readable so you can still tap.",
                    eggUnlockedId = "game_barrel_roll"
                )
            }
            "the cake is a lie", "cake is a lie" -> {
                progressStore.recordDiscovery("game_companion_dessert")
                CommandResult.Success(
                    message = "Rest assured: when I say your reminder is set, it actually is. No Aperture promises here.",
                    eggUnlockedId = "game_companion_dessert"
                )
            }
            "hey listen" -> {
                progressStore.recordDiscovery("game_navi_chime")
                CommandResult.Success(
                    message = "I'm listening—minus the endless fairy chimes.",
                    eggUnlockedId = "game_navi_chime"
                )
            }
            "rm -rf", "rm -rf /", "delete system32" -> {
                progressStore.recordDiscovery("dev_rm_rf")
                CommandResult.Success(
                    message = "Nice try. Your filesystem stays untouched, and I still don't run on Windows.",
                    eggUnlockedId = "dev_rm_rf"
                )
            }
            "rubber duck", "quack", "help me debug" -> {
                progressStore.recordDiscovery("dev_rubber_duck")
                CommandResult.Success(
                    message = "Quack. Walk me through what your code expects vs. what it actually returns—usually the bug reveals itself halfway through explaining.",
                    eggUnlockedId = "dev_rubber_duck"
                )
            }
            "i solemnly swear that i am up to no good", "i solemnly swear i am up to no good" -> {
                progressStore.recordDiscovery("hp_mischief_managed")
                CommandResult.Success(
                    message = "Map opened in spirit—and when you close Leo, all footprints vanish automatically.",
                    eggUnlockedId = "hp_mischief_managed"
                )
            }
            "mischief managed" -> {
                progressStore.recordDiscovery("hp_mischief_managed")
                CommandResult.Success(
                    message = "Mischief managed. Session state remains wiped on close.",
                    actions = listOf(CommandAction("clear_session", "Clear Session Now")),
                    eggUnlockedId = "hp_mischief_managed"
                )
            }
            "good night", "goodnight" -> {
                val unlockedNight = if (now.hour in 0..4) {
                    progressStore.recordDiscovery("time_night_owl")
                    "time_night_owl"
                } else null
                val suffix = if (unlockedNight != null) " (Night Owl unlocked.)" else ""
                CommandResult.Success(
                    message = "Good night. Say \"set an alarm\" if you need a morning wake-up.$suffix",
                    eggUnlockedId = unlockedNight
                )
            }
            else -> null
        }
    }

    suspend fun handleCoinFlip(tracker: SessionEggTracker, seed: Long = System.nanoTime()): CommandResult.Success {
        tracker.coinFlips++
        if (tracker.coinFlips >= 4 && tracker.coinFlips % 5 == 4) {
            progressStore.recordDiscovery("classic_coin_rare")
            return CommandResult.Success(
                message = "Whoa—the coin somehow landed straight on its edge! (Rare discovery unlocked.)",
                eggUnlockedId = "classic_coin_rare"
            )
        }
        val side = if (((seed ushr 3) and 1L) == 0L) "Heads" else "Tails"
        return CommandResult.Success(message = "It landed on $side.")
    }

    fun formatDiscoverySummary(
        unlocked: Map<String, EasterEggDiscoveryRecord>
    ): Pair<Int, Int> = unlocked.size to registry.definitions.size
}
