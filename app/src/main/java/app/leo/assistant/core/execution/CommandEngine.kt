package app.leo.assistant.core.execution

import app.leo.assistant.core.command.ClarificationRequest
import app.leo.assistant.core.command.CommandAction
import app.leo.assistant.core.command.CommandDefinition
import app.leo.assistant.core.command.CommandEnvironment
import app.leo.assistant.core.command.CommandRegistry
import app.leo.assistant.core.command.CommandResult
import app.leo.assistant.core.command.ParsedCommandContext
import app.leo.assistant.core.command.PendingExecution
import app.leo.assistant.core.command.StepOutcome
import app.leo.assistant.core.command.requiresConfirmation
import app.leo.assistant.core.context.LeoNeuralContextEngine
import app.leo.assistant.core.context.UserMood
import app.leo.assistant.core.parser.MultiIntentSplitter
import app.leo.assistant.core.parser.TextNormalizer
import app.leo.assistant.eastereggs.EasterEggEngine
import app.leo.assistant.eastereggs.SessionEggTracker
import app.leo.assistant.storage.LeoPreferences
import app.leo.assistant.training.SpeechCorrectionRule

/**
 * Ephemeral in-memory session state only. Never persisted to disk.
 */
data class SessionInteractionState(
    var pendingClarification: ClarificationRequest? = null,
    val clarificationAnswers: MutableMap<String, String> = mutableMapOf(),
    var pendingConfirmation: PendingExecution? = null,
    var pendingMultiTail: List<String> = emptyList(),
    var lastPrefs: LeoPreferences? = null,
    var confirmationGrantedInSession: Boolean = false,
    var lastSpeechCorrections: List<SpeechCorrectionRule> = emptyList(),
    var lastExecutedCommandId: String? = null,
    var lastExecutedNormalizedInput: String? = null,
    var lastReminderTitle: String? = null,
    var activeRiddleAnswer: String? = null,
    var lastMathValue: Double? = null,
    var currentMood: UserMood = UserMood.CALM_NEUTRAL
) {
    fun clear() {
        pendingClarification = null
        clarificationAnswers.clear()
        pendingConfirmation = null
        pendingMultiTail = emptyList()
        lastPrefs = null
        confirmationGrantedInSession = false
        lastSpeechCorrections = emptyList()
        lastExecutedCommandId = null
        lastExecutedNormalizedInput = null
        lastReminderTitle = null
        activeRiddleAnswer = null
        lastMathValue = null
        currentMood = UserMood.CALM_NEUTRAL
    }
}

class CommandEngine(
    private val env: CommandEnvironment,
    private val registry: CommandRegistry,
    private val easterEggEngine: EasterEggEngine,
    private val eggTracker: SessionEggTracker,
    val neuralContextEngine: LeoNeuralContextEngine = LeoNeuralContextEngine()
) {
    val sessionState = SessionInteractionState()

    fun clearSession() {
        sessionState.clear()
        eggTracker.clear()
    }

    fun markRiddleResolved() {
        sessionState.activeRiddleAnswer = null
    }

    suspend fun confirmPendingAction(): CommandResult {
        val pending = sessionState.pendingConfirmation
            ?: return CommandResult.Cancelled("Nothing pending to confirm.")
        val prefs = sessionState.lastPrefs
        sessionState.pendingConfirmation = null
        sessionState.confirmationGrantedInSession = true
        val firstResult = pending.confirmedAction()
        recordExecutedCommandContext(pending.commandId, pending.normalizedInput, firstResult)
        recordInteractiveState(firstResult)
        if (firstResult is CommandResult.NeedsClarification ||
            firstResult is CommandResult.NeedsConfirmation ||
            firstResult is CommandResult.NeedsPermission
        ) {
            return firstResult
        }
        return appendRemainingMultiIntents(firstResult, prefsFromLast = prefs)
    }

    fun cancelPendingAction(): CommandResult {
        sessionState.clear()
        return CommandResult.Cancelled("Cancelled.")
    }

    suspend fun processInput(
        rawInput: String,
        prefs: LeoPreferences,
        isClarificationAnswer: Boolean = false,
        speechCorrections: List<SpeechCorrectionRule> = emptyList()
    ): CommandResult {
        sessionState.lastPrefs = prefs
        sessionState.lastSpeechCorrections = speechCorrections
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return CommandResult.Failure("Tap mic or type a command.")
        }

        val normalized = TextNormalizer.normalize(
            raw = trimmed,
            assistantName = prefs.assistantDisplayName,
            customAliases = prefs.customAliases,
            speechCorrections = speechCorrections
        )

        // 1. Check active confirmation response ("yes" / "no")
        sessionState.pendingConfirmation?.let { pending ->
            when {
                normalized in setOf("yes", "yeah", "yep", "confirm", "do it", "proceed", "ok", "okay", "sure") -> {
                    sessionState.pendingConfirmation = null
                    sessionState.confirmationGrantedInSession = true
                    val res = pending.confirmedAction()
                    recordExecutedCommandContext(pending.commandId, pending.normalizedInput, res)
                    recordInteractiveState(res)
                    if (res is CommandResult.NeedsClarification ||
                        res is CommandResult.NeedsConfirmation ||
                        res is CommandResult.NeedsPermission
                    ) {
                        return res
                    }
                    return appendRemainingMultiIntents(res, prefs)
                }
                normalized in setOf("no", "nope", "cancel", "stop", "never mind", "nevermind", "finite") -> {
                    sessionState.clear()
                    return CommandResult.Cancelled("Okay, cancelled ${pending.displaySummary}.")
                }
            }
        }

        // 2. Check active clarification follow-up
        val pendingClarification = sessionState.pendingClarification
        if (pendingClarification != null && isClarificationAnswer) {
            sessionState.pendingClarification = null
            when (pendingClarification) {
                is ClarificationRequest.PickOption -> {
                    if (pendingClarification.key == "selected_contact" && trimmed.contains("|")) {
                        val parts = trimmed.split("|", limit = 2)
                        sessionState.clarificationAnswers["selected_contact_name"] = parts[0]
                        sessionState.clarificationAnswers["selected_contact_phone"] = parts[1]
                    } else if (pendingClarification.key == "selected_app") {
                        sessionState.clarificationAnswers["selected_app_pkg"] = trimmed
                    } else {
                        sessionState.clarificationAnswers[pendingClarification.key] = trimmed
                    }
                    val res = executeSingleClause(
                        rawClause = pendingClarification.originalInput,
                        prefs = prefs,
                        answersSnapshot = sessionState.clarificationAnswers.toMap(),
                        confirmationGranted = sessionState.confirmationGrantedInSession
                    )
                    return appendRemainingMultiIntentsIfComplete(res, prefs)
                }
                is ClarificationRequest.ProvideValue -> {
                    sessionState.clarificationAnswers[pendingClarification.key] = trimmed
                    val res = if (pendingClarification.key == "manual_location" ||
                        pendingClarification.key == "reminder_title"
                    ) {
                        executeSingleClause(
                            rawClause = pendingClarification.originalInput,
                            prefs = prefs,
                            answersSnapshot = sessionState.clarificationAnswers.toMap(),
                            confirmationGranted = sessionState.confirmationGrantedInSession
                        )
                    } else {
                        val combined = "${pendingClarification.originalInput} $trimmed"
                        executeSingleClause(
                            rawClause = combined,
                            prefs = prefs,
                            answersSnapshot = sessionState.clarificationAnswers.toMap(),
                            confirmationGranted = sessionState.confirmationGrantedInSession
                        )
                    }
                    return appendRemainingMultiIntentsIfComplete(res, prefs)
                }
            }
        } else if (pendingClarification != null) {
            if (normalized in setOf("cancel", "stop", "never mind", "nevermind", "finite", "finite incantatem")) {
                sessionState.clear()
                return CommandResult.Cancelled("Cancelled.")
            }
            when (pendingClarification) {
                is ClarificationRequest.PickOption -> {
                    val chosenOption = when (pendingClarification.key) {
                        "am_pm" -> when {
                            normalized == "am" || normalized.contains("morning") -> "AM"
                            normalized == "pm" || normalized.contains("evening") || normalized.contains("night") -> "PM"
                            else -> null
                        }
                        else -> resolvePickOptionChoice(normalized, pendingClarification.options)
                    }
                    if (chosenOption != null) {
                        sessionState.pendingClarification = null
                        if (pendingClarification.key == "selected_contact" && chosenOption.contains("|")) {
                            val parts = chosenOption.split("|", limit = 2)
                            sessionState.clarificationAnswers["selected_contact_name"] = parts[0]
                            sessionState.clarificationAnswers["selected_contact_phone"] = parts[1]
                        } else if (pendingClarification.key == "selected_app") {
                            sessionState.clarificationAnswers["selected_app_pkg"] = chosenOption
                        } else {
                            sessionState.clarificationAnswers[pendingClarification.key] = chosenOption
                        }
                        val res = executeSingleClause(
                            rawClause = pendingClarification.originalInput,
                            prefs = prefs,
                            answersSnapshot = sessionState.clarificationAnswers.toMap(),
                            confirmationGranted = sessionState.confirmationGrantedInSession
                        )
                        return appendRemainingMultiIntentsIfComplete(res, prefs)
                    }
                }
                is ClarificationRequest.ProvideValue -> {
                    val shouldTreatAsAnswer = when (pendingClarification.key) {
                        // Spoken/typed answers like "Call Mom" for a reminder reason must never accidentally dial Mom
                        "reminder_title", "manual_location", "app_name", "contact_name", "call_target" -> true
                        "alarm_time" -> app.leo.assistant.core.parameters.TimeDateParser.parseTimeOfDay(normalized) != null
                        "timer_duration" -> app.leo.assistant.core.parameters.TimeDateParser.parseDuration(normalized) != null
                        "reminder_time" -> app.leo.assistant.core.parameters.TimeDateParser.parseReminder("remind me $normalized") != null
                        else -> false
                    }
                    if (shouldTreatAsAnswer) {
                        sessionState.pendingClarification = null
                        sessionState.clarificationAnswers[pendingClarification.key] = trimmed
                        val res = if (pendingClarification.key == "manual_location" ||
                            pendingClarification.key == "reminder_title"
                        ) {
                            executeSingleClause(
                                rawClause = pendingClarification.originalInput,
                                prefs = prefs,
                                answersSnapshot = sessionState.clarificationAnswers.toMap(),
                                confirmationGranted = sessionState.confirmationGrantedInSession
                            )
                        } else {
                            val combined = "${pendingClarification.originalInput} $trimmed"
                            executeSingleClause(
                                rawClause = combined,
                                prefs = prefs,
                                answersSnapshot = sessionState.clarificationAnswers.toMap(),
                                confirmationGranted = sessionState.confirmationGrantedInSession
                            )
                        }
                        return appendRemainingMultiIntentsIfComplete(res, prefs)
                    }
                }
            }
            // Fresh unrelated command replaces stale clarification
            sessionState.clear()
        }

        // 3. Multi-intent splitting
        val clauses = MultiIntentSplitter.split(normalized)
        if (clauses.size > 1) {
            return executeMultiClausePlan(clauses, prefs)
        }

        val single = if (clauses.size == 1 && clauses[0] == normalized) {
            trimmed
        } else {
            clauses.firstOrNull() ?: trimmed
        }
        return executeSingleClause(single, prefs, emptyMap(), confirmationGranted = false)
    }

    private suspend fun executeMultiClausePlan(
        clauses: List<String>,
        prefs: LeoPreferences
    ): CommandResult {
        val steps = mutableListOf<StepOutcome>()
        val collectedActions = mutableListOf<CommandAction>()

        for ((index, clause) in clauses.withIndex()) {
            val result = executeSingleClause(clause, prefs, emptyMap(), confirmationGranted = false)
            when (result) {
                is CommandResult.Success -> {
                    steps += StepOutcome(clause, true, result.message)
                    collectedActions += result.actions
                }
                is CommandResult.NeedsConfirmation,
                is CommandResult.NeedsClarification,
                is CommandResult.NeedsPermission -> {
                    // Pause cleanly on interactive gate, preserve remaining tail if confirmed
                    sessionState.pendingMultiTail = clauses.drop(index + 1)
                    return if (steps.isEmpty()) {
                        result
                    } else {
                        val prior = steps.joinToString("; ") { "${if (it.succeeded) "Done" else "Failed"}: ${it.message}" }
                        when (result) {
                            is CommandResult.NeedsConfirmation -> result.copy(prompt = "$prior\n\nNext: ${result.prompt}")
                            is CommandResult.NeedsClarification -> result.copy(prompt = "$prior\n\nNext: ${result.prompt}")
                            is CommandResult.NeedsPermission -> result.copy(prompt = "$prior\n\nNext: ${result.prompt}")
                            else -> result
                        }
                    }
                }
                is CommandResult.Failure -> steps += StepOutcome(clause, false, result.message)
                is CommandResult.Unsupported -> steps += StepOutcome(clause, false, result.message)
                is CommandResult.Cancelled -> steps += StepOutcome(clause, false, result.message)
                is CommandResult.PartialSuccess -> steps += result.steps
            }
        }

        val okCount = steps.count { it.succeeded }
        val summary = steps.joinToString("\n") { step ->
            val mark = if (step.succeeded) "✓" else "✕"
            "$mark ${step.message}"
        }
        return when {
            okCount == steps.size -> CommandResult.Success(summary, actions = collectedActions)
            okCount == 0 -> CommandResult.Failure(summary, actions = collectedActions)
            else -> CommandResult.PartialSuccess(
                summary = "$okCount of ${steps.size} actions completed:\n$summary",
                steps = steps,
                actions = collectedActions
            )
        }
    }

    private suspend fun appendRemainingMultiIntents(
        firstResult: CommandResult,
        prefsFromLast: LeoPreferences?
    ): CommandResult {
        val tail = sessionState.pendingMultiTail
        if (tail.isEmpty() || prefsFromLast == null) return firstResult
        sessionState.pendingMultiTail = emptyList()
        val tailResult = executeMultiClausePlan(tail, prefsFromLast)
        val firstMsg = when (firstResult) {
            is CommandResult.Success -> firstResult.message
            is CommandResult.Failure -> firstResult.message
            else -> ""
        }
        val tailMsg = when (tailResult) {
            is CommandResult.Success -> tailResult.message
            is CommandResult.PartialSuccess -> tailResult.summary
            is CommandResult.Failure -> tailResult.message
            else -> ""
        }
        return CommandResult.PartialSuccess(
            summary = listOf(firstMsg, tailMsg).filter { it.isNotBlank() }.joinToString("\n"),
            steps = listOf(StepOutcome("Confirmed action", firstResult is CommandResult.Success, firstMsg))
        )
    }

    private suspend fun executeSingleClause(
        rawClause: String,
        prefs: LeoPreferences,
        answersSnapshot: Map<String, String>,
        confirmationGranted: Boolean
    ): CommandResult {
        val normalized = TextNormalizer.normalize(
            raw = rawClause,
            assistantName = prefs.assistantDisplayName,
            customAliases = prefs.customAliases,
            speechCorrections = sessionState.lastSpeechCorrections
        )

        val analysis = neuralContextEngine.analyze(
            normalizedInput = normalized,
            lastCommandId = sessionState.lastExecutedCommandId,
            sessionMood = sessionState.currentMood
        )
        sessionState.currentMood = analysis.mood.mood

        // Check non-command Easter eggs first if enabled
        if (prefs.easterEggsEnabled) {
            easterEggEngine.tryHandleNonCommandEgg(normalized, eggTracker)?.let { return it }
        }

        // Score all definitions deterministically; resolve contextual follow-ups first when continuing math or when direct score misses
        var effectiveNormalized = normalized
        val forcedContextual = if (sessionState.lastExecutedCommandId in setOf("math_eval", "unit_convert") &&
            sessionState.lastMathValue != null &&
            isExplicitMathContinuationPrefix(normalized)
        ) {
            resolveMathFollowUp(normalized)
        } else null

        var scored = if (forcedContextual != null) {
            effectiveNormalized = forcedContextual
            registry.definitions
                .map { def -> def to def.matchScore(effectiveNormalized) }
                .filter { it.second > 0 }
                .sortedByDescending { it.second }
        } else {
            registry.definitions
                .map { def -> def to def.matchScore(effectiveNormalized) }
                .filter { it.second > 0 }
                .sortedByDescending { it.second }
        }

        if (scored.isEmpty()) {
            val contextual = resolveContextualFollowUp(normalized)
            if (contextual != null) {
                effectiveNormalized = contextual
                scored = registry.definitions
                    .map { def -> def to def.matchScore(effectiveNormalized) }
                    .filter { it.second > 0 }
                    .sortedByDescending { it.second }
            }
        }

        // Check active riddle answer guess before falling back to fuzzy neural intent or search
        if (scored.isEmpty() && sessionState.activeRiddleAnswer != null) {
            neuralContextEngine.tryEvaluateRiddleGuess(normalized, sessionState.activeRiddleAnswer)?.let { guessRes ->
                sessionState.activeRiddleAnswer = null
                return guessRes
            }
        }

        // Compact on-device neural intent classification for indirect/typo phrasings (never fires high-risk actions)
        var moderateSuggestion: Pair<String, String>? = null
        if (scored.isEmpty()) {
            val neuralIntent = analysis.bestIntent
            if (neuralIntent != null) {
                if (neuralIntent.confidence >= 0.72f) {
                    effectiveNormalized = neuralIntent.intent.canonicalCommand
                    scored = registry.definitions
                        .map { def -> def to def.matchScore(effectiveNormalized) }
                        .filter { it.second > 0 }
                        .sortedByDescending { it.second }
                    if (scored.isNotEmpty()) {
                        neuralContextEngine.reinforceIntent(neuralIntent.intent)
                    }
                } else if (neuralIntent.confidence >= 0.46f) {
                    moderateSuggestion = neuralIntent.intent.displayLabel to neuralIntent.intent.canonicalCommand
                }
            }
        }

        val bestDef: CommandDefinition? = scored.firstOrNull()?.first
        if (bestDef == null) {
            neuralContextEngine.tryBuildMoodResponse(normalized, analysis)?.let { return it }
            if (moderateSuggestion != null) {
                return CommandResult.Unsupported(
                    message = "Did you mean \"${moderateSuggestion.first}\"?",
                    actions = listOf(
                        CommandAction("run_command", moderateSuggestion.first, moderateSuggestion.second),
                        CommandAction("search_web", "Search Google", rawClause)
                    )
                )
            }

            val looksSearchable = isLikelySearchQuery(rawClause, normalized)
            if (!env.isInternetConnected()) {
                return if (looksSearchable) {
                    CommandResult.Failure(
                        message = "Offline. Connect to search \"$rawClause\".",
                        actions = listOf(CommandAction("search_web", "Try Search", rawClause))
                    )
                } else {
                    CommandResult.Unsupported(
                        message = "Sorry, I'm not sure how to help with \"$rawClause\".",
                        actions = listOf(CommandAction("run_command", "What can you do?", "what can you do"))
                    )
                }
            }
            if (prefs.liveWebSuggestionsEnabled && looksSearchable) {
                val card = env.fetchKnowledgeCard(rawClause)
                if (card != null) {
                    return CommandResult.Success(
                        message = "${card.title}\n${card.summary}",
                        speechText = card.summary,
                        actions = listOf(
                            CommandAction("search_web", "Google", rawClause),
                            CommandAction("open_url", card.sourceLabel, card.sourceUrl)
                        )
                    )
                }
            }
            if (!looksSearchable) {
                return CommandResult.Unsupported(
                    message = "Sorry, I don't have a command for \"$rawClause\" yet.",
                    actions = listOf(
                        CommandAction("search_web", "Search Google", rawClause),
                        CommandAction("run_command", "What can you do?", "what can you do")
                    )
                )
            }
            val (ok, msg) = env.searchWeb(rawClause, prefs, forceGoogle = false)
            return if (ok) {
                CommandResult.Success(
                    message = "Searching ${prefs.searchProvider.label} for \"$rawClause\".",
                    speechText = "Here are results for $rawClause.",
                    actions = listOf(CommandAction("search_web", "Open again", rawClause)),
                    dismissSurface = true
                )
            } else {
                CommandResult.Failure(msg)
            }
        }

        if (bestDef.supportsDisable && bestDef.id in prefs.disabledCommandIds) {
            return CommandResult.Failure("\"${bestDef.displayName}\" is currently disabled in Commands & Shortcuts settings.")
        }

        // Check permissions upfront
        val missingPerms = bestDef.requiredPermissions.filter { !env.hasPermission(it) }
        if (missingPerms.isNotEmpty()) {
            val permTitles = missingPerms.joinToString(" & ") { it.title }
            return CommandResult.NeedsPermission(
                prompt = "$permTitles access is required for ${bestDef.displayName}.",
                missingPermissions = missingPerms,
                retryInput = rawClause
            )
        }

        // Check explicit network policy for online-only commands
        if (bestDef.requiresInternet && !env.isInternetConnected()) {
            return CommandResult.Failure(
                message = "${bestDef.displayName} needs an internet connection, and the device appears offline.",
                suggestion = "Offline commands (alarms, flashlight, math, reminders, OCR) remain available."
            )
        }

        val ctx = ParsedCommandContext(
            rawInput = rawClause,
            normalizedInput = effectiveNormalized,
            preferences = prefs,
            clarificationReply = answersSnapshot,
            confirmationGranted = confirmationGranted
        )

        // Confirmation policy check
        val needsConfirm = !confirmationGranted &&
            bestDef.confirmationPolicy.requiresConfirmation(prefs.confirmationMode) &&
            bestDef.id != "finite_cancel"

        if (needsConfirm && !isReadOnlyLookup(bestDef.id, effectiveNormalized)) {
            val pending = PendingExecution(
                commandId = bestDef.id,
                displaySummary = "${bestDef.displayName}: \"$rawClause\"",
                normalizedInput = effectiveNormalized,
                confirmedAction = { bestDef.execute(ctx.copy(confirmationGranted = true)) }
            )
            sessionState.pendingConfirmation = pending
            return CommandResult.NeedsConfirmation(
                prompt = "Confirm: $rawClause?",
                pending = pending
            )
        }

        val rawResult = bestDef.execute(ctx)
        val result = if (rawResult is CommandResult.Success) {
            val tunedMsg = neuralContextEngine.humanizeSuccessReply(
                commandId = bestDef.id,
                baseMessage = rawResult.message,
                mood = sessionState.currentMood
            )
            if (tunedMsg != rawResult.message) {
                rawResult.copy(message = tunedMsg, speechText = tunedMsg)
            } else rawResult
        } else rawResult
        recordExecutedCommandContext(bestDef.id, effectiveNormalized, result)
        recordInteractiveState(result)
        return result
    }

    private suspend fun recordExecutedCommandContext(
        commandId: String,
        normalizedInput: String,
        result: CommandResult
    ) {
        if (result !is CommandResult.Success) return
        if (commandId == "finite_cancel") return
        sessionState.lastExecutedCommandId = commandId
        sessionState.lastExecutedNormalizedInput = normalizedInput
        val revealAction = result.actions.firstOrNull { it.id == "reveal_answer" }
        sessionState.activeRiddleAnswer = if (commandId == "classic_utility" && revealAction != null) {
            revealAction.payload
        } else if (commandId == "classic_utility") {
            null
        } else {
            sessionState.activeRiddleAnswer
        }
        if (commandId == "math_eval" || commandId == "unit_convert") {
            val numericStr = result.actions.firstOrNull { it.id == "copy_text" }?.payload?.replace(",", "")
            sessionState.lastMathValue = numericStr?.toDoubleOrNull()
        }
        if (commandId == "reminders") {
            val isList = normalizedInput.contains("list") || normalizedInput.contains("show") || normalizedInput.contains("what are my")
            val isCancel = normalizedInput.contains("cancel") || normalizedInput.contains("delete") || normalizedInput.contains("remove")
            if (isCancel) {
                sessionState.lastReminderTitle = null
            } else if (!isList) {
                sessionState.lastReminderTitle =
                    sessionState.clarificationAnswers["reminder_title"]?.takeIf { it.isNotBlank() }
                        ?: env.listReminders().lastOrNull()?.title
            }
        }
    }

    private suspend fun resolveContextualFollowUp(normalized: String): String? {
        val lastId = sessionState.lastExecutedCommandId ?: return null
        val s = stripContextualFillers(normalized)
        if (s.isBlank()) return null

        val nonRepeatableIds = setOf(
            "make_call", "send_sms", "whatsapp_action", "reminders", "set_alarm", "set_timer"
        )
        if (s in setOf("again", "do it again", "do that again", "repeat", "repeat that", "one more time")) {
            val prev = sessionState.lastExecutedNormalizedInput
            if (!prev.isNullOrBlank() && lastId !in nonRepeatableIds) {
                return prev
            }
        }

        return when (lastId) {
            "flashlight_on", "flashlight_off", "flashlight_toggle" -> {
                val pctMatch = PERCENT_FOLLOW_UP_REGEX.matchEntire(s)
                when {
                    pctMatch != null -> "set flashlight to ${pctMatch.groupValues[1]}%"
                    s in setOf("max", "maximum", "brighter", "make it brighter", "full") -> "lumos maxima"
                    s in setOf("dim", "dimmer", "lower", "half") -> "set flashlight to 50%"
                    s in setOf(
                        "turn off", "turn it off", "switch off", "switch it off", "shut off", "shut it off",
                        "power off", "disable", "disable it", "off", "nox"
                    ) -> "turn off flashlight"
                    s in setOf(
                        "turn on", "turn it on", "turn it back on", "switch on", "switch it on", "switch it back on",
                        "enable", "enable it", "on", "back on", "lumos"
                    ) -> "turn on flashlight"
                    s in setOf("toggle", "toggle it", "switch", "switch it", "flip", "flip it") -> "toggle flashlight"
                    else -> null
                }
            }
            "dnd_toggle" -> when (s) {
                "turn off", "turn it off", "switch off", "switch it off", "disable", "disable it",
                "off", "stop it" -> "turn off do not disturb"
                "turn on", "turn it on", "turn it back on", "switch on", "switch it on",
                "enable", "enable it", "on", "back on" -> "turn on do not disturb"
                else -> null
            }
            "volume_control" -> {
                val pctMatch = PERCENT_FOLLOW_UP_REGEX.matchEntire(s)
                when {
                    pctMatch != null -> "set volume to ${pctMatch.groupValues[1]}%"
                    s in setOf(
                        "turn up", "turn it up", "up", "louder", "make it louder", "higher",
                        "increase", "increase it", "raise", "raise it", "more", "a bit louder", "little louder"
                    ) -> "volume up"
                    s in setOf(
                        "turn down", "turn it down", "down", "lower", "lower it", "make it lower",
                        "quieter", "make it quieter", "softer", "make it softer", "decrease",
                        "decrease it", "less", "a bit quieter", "little quieter"
                    ) -> "volume down"
                    s in setOf("mute", "mute it", "silence", "silence it", "turn off", "turn it off", "off") -> "mute"
                    s in setOf("unmute", "unmute it", "restore", "restore it", "turn on", "turn it on", "turn it back on", "on") -> "unmute"
                    else -> null
                }
            }
            "brightness_control" -> {
                val pctMatch = PERCENT_FOLLOW_UP_REGEX.matchEntire(s)
                when {
                    pctMatch != null -> "set brightness to ${pctMatch.groupValues[1]}%"
                    s in setOf("turn up", "turn it up", "up", "brighter", "make it brighter", "higher", "increase", "increase it", "more") ->
                        "increase brightness"
                    s in setOf(
                        "turn down", "turn it down", "down", "dim", "dim it", "dimmer", "make it dimmer",
                        "darker", "make it darker", "lower", "lower it", "decrease", "decrease it", "less"
                    ) -> "decrease brightness"
                    else -> null
                }
            }
            "stopwatch_control" -> when (s) {
                "stop it", "pause", "pause it", "halt" -> "stop stopwatch"
                "lap", "lap it", "split", "mark" -> "lap stopwatch"
                "reset", "reset it", "clear", "clear it" -> "reset stopwatch"
                "start", "start it", "resume", "resume it", "continue" -> "start stopwatch"
                else -> null
            }
            "set_timer" -> when (s) {
                "cancel it", "stop it", "dismiss", "dismiss it", "clear it", "delete it", "turn it off", "turn off" ->
                    "cancel timer"
                else -> null
            }
            "reminders" -> when (s) {
                "cancel it", "delete it", "remove it", "clear it", "undo", "undo it" -> {
                    val title = sessionState.lastReminderTitle
                    if (!title.isNullOrBlank()) "cancel reminder $title" else "list reminders"
                }
                "show them", "list them", "show all", "list all" -> "list reminders"
                else -> null
            }
            "math_eval", "unit_convert" -> resolveMathFollowUp(s)
            "classic_utility" -> if (s in setOf("another", "another one", "one more", "more")) {
                sessionState.lastExecutedNormalizedInput
            } else null
            "weather_check" -> {
                val cityMatch = Regex("""^(?:what about|how about|and in|and for|in)\s+(.+)$""").matchEntire(s)
                val target = cityMatch?.groupValues?.get(1)?.trim()
                when {
                    !target.isNullOrBlank() && target !in setOf("today", "tonight", "tomorrow") -> "weather in $target"
                    s in setOf("today", "tonight", "tomorrow", "refresh", "update it", "check again") -> "weather"
                    else -> null
                }
            }
            else -> null
        }
    }

    private fun isExplicitMathContinuationPrefix(normalized: String): Boolean =
        normalized.startsWith("+") ||
            normalized.startsWith("-") ||
            normalized.startsWith("*") ||
            normalized.startsWith("/") ||
            Regex("""^(?:plus|minus|add|subtract|times|multiply|divided by|divide by|double|half|halve|twice|square root|sqrt)\b""")
                .containsMatchIn(normalized)

    private fun resolveMathFollowUp(s: String): String? {
        val last = sessionState.lastMathValue ?: return null
        val base = if (last % 1.0 == 0.0) last.toLong().toString() else last.toString()
        return when {
            s in setOf("double", "double it", "double that", "twice", "times 2", "multiply by 2", "x2") -> "$base * 2"
            s in setOf("half", "half it", "half of it", "half of that", "halve it", "divide by 2") -> "$base / 2"
            s in setOf("square root", "sqrt", "square root of that", "root") -> "square root of $base"
            else -> {
                val opMatch = Regex("""^(plus|\+|add|minus|-|subtract|times|\*|x|multiply by|divided by|divide by|/)\s+(-?\d+(?:\.\d+)?)$""").matchEntire(s)
                if (opMatch != null) {
                    val opSym = when (opMatch.groupValues[1]) {
                        "plus", "+", "add" -> "+"
                        "minus", "-", "subtract" -> "-"
                        "times", "*", "x", "multiply by" -> "*"
                        else -> "/"
                    }
                    "$base $opSym ${opMatch.groupValues[2]}"
                } else null
            }
        }
    }

    private fun resolvePickOptionChoice(
        normalized: String,
        options: List<app.leo.assistant.core.command.ClarificationOption>
    ): String? {
        options.firstOrNull { opt ->
            opt.label.equals(normalized, ignoreCase = true) ||
                opt.value.equals(normalized, ignoreCase = true)
        }?.let { return it.value }

        Regex("""\b(first|1st|second|2nd|third|3rd|fourth|4th)\b""").find(normalized)?.let { match ->
            val idx = when (match.groupValues[1]) {
                "first", "1st" -> 0
                "second", "2nd" -> 1
                "third", "3rd" -> 2
                "fourth", "4th" -> 3
                else -> -1
            }
            options.getOrNull(idx)?.let { return it.value }
        }

        val clean = normalized
            .removePrefix("the ")
            .removePrefix("pick ")
            .removePrefix("choose ")
            .removePrefix("option ")
            .removeSuffix(" one")
            .removeSuffix(" 1")
            .trim()
        when (clean) {
            "1", "one" -> return options.getOrNull(0)?.value
            "2", "two" -> return options.getOrNull(1)?.value
            "3", "three" -> return options.getOrNull(2)?.value
            "4", "four" -> return options.getOrNull(3)?.value
        }
        val partialMatches = options.filter { opt ->
            clean.length >= 2 && (
                opt.label.lowercase().contains(clean) ||
                    opt.detail.lowercase().contains(clean)
                )
        }
        return if (partialMatches.size == 1) partialMatches.first().value else null
    }

    private fun stripContextualFillers(normalized: String): String {
        var s = normalized.trim()
        val prefixes = listOf(
            "please ", "now ", "just ", "can you ", "could you ", "would you ", "ok ", "okay ", "go ahead and "
        )
        var changed = true
        while (changed) {
            changed = false
            for (p in prefixes) {
                if (s.startsWith(p)) {
                    s = s.removePrefix(p).trim()
                    changed = true
                }
            }
        }
        for (suf in listOf(" please", " now")) {
            if (s != suf.trim() && s.endsWith(suf)) {
                s = s.removeSuffix(suf).trim()
            }
        }
        return s
    }

    private companion object {
        val PERCENT_FOLLOW_UP_REGEX =
            Regex("""^(?:(?:set|make|change|turn|put)\s+(?:it\s+)?)?(?:to\s+)?(\d{1,3})\s*(?:%|percent)?$""")
    }

    private fun isLikelySearchQuery(rawClause: String, normalized: String): Boolean {
        val trimmed = rawClause.trim()
        if (trimmed.endsWith("?")) return true
        val words = normalized.split(' ').filter { it.isNotBlank() }
        if (words.size >= 3) return true
        val first = words.firstOrNull().orEmpty()
        return first in setOf(
            "who", "what", "where", "when", "why", "how",
            "define", "meaning", "weather", "translate", "distance",
            "population", "capital", "price", "score", "news", "wiki", "wikipedia"
        )
    }

    private fun recordInteractiveState(result: CommandResult) {
        when (result) {
            is CommandResult.NeedsClarification -> sessionState.pendingClarification = result.request
            is CommandResult.NeedsConfirmation -> sessionState.pendingConfirmation = result.pending
            is CommandResult.NeedsPermission -> Unit // Preserve clarificationAnswers & tail across permission grant retry
            else -> {
                sessionState.clarificationAnswers.clear()
                sessionState.confirmationGrantedInSession = false
            }
        }
    }

    private suspend fun appendRemainingMultiIntentsIfComplete(
        result: CommandResult,
        prefs: LeoPreferences
    ): CommandResult {
        if (result is CommandResult.NeedsClarification ||
            result is CommandResult.NeedsConfirmation ||
            result is CommandResult.NeedsPermission
        ) {
            return result
        }
        return appendRemainingMultiIntents(result, prefs)
    }

    private fun isReadOnlyLookup(commandId: String, normalized: String): Boolean =
        (commandId == "whatsapp_action" && (normalized == "open whatsapp" || normalized == "whatsapp"))
}
