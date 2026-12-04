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
    var lastSpeechCorrections: List<SpeechCorrectionRule> = emptyList()
) {
    fun clear() {
        pendingClarification = null
        clarificationAnswers.clear()
        pendingConfirmation = null
        pendingMultiTail = emptyList()
        lastPrefs = null
        confirmationGrantedInSession = false
        lastSpeechCorrections = emptyList()
    }
}

class CommandEngine(
    private val env: CommandEnvironment,
    private val registry: CommandRegistry,
    private val easterEggEngine: EasterEggEngine,
    private val eggTracker: SessionEggTracker
) {
    val sessionState = SessionInteractionState()

    fun clearSession() {
        sessionState.clear()
        eggTracker.clear()
    }

    suspend fun confirmPendingAction(): CommandResult {
        val pending = sessionState.pendingConfirmation
            ?: return CommandResult.Cancelled("Nothing pending to confirm.")
        val prefs = sessionState.lastPrefs
        sessionState.pendingConfirmation = null
        sessionState.confirmationGrantedInSession = true
        val firstResult = pending.confirmedAction()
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
                        else -> pendingClarification.options.firstOrNull { opt ->
                            opt.label.equals(normalized, ignoreCase = true) ||
                                opt.value.equals(normalized, ignoreCase = true)
                        }?.value ?: when (normalized) {
                            "1", "first", "one" -> pendingClarification.options.getOrNull(0)?.value
                            "2", "second", "two" -> pendingClarification.options.getOrNull(1)?.value
                            "3", "third", "three" -> pendingClarification.options.getOrNull(2)?.value
                            else -> null
                        }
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

        // Check non-command Easter eggs first if enabled
        if (prefs.easterEggsEnabled) {
            easterEggEngine.tryHandleNonCommandEgg(normalized, eggTracker)?.let { return it }
        }

        // Score all definitions deterministically
        val scored = registry.definitions
            .map { def -> def to def.matchScore(normalized) }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }

        val bestDef: CommandDefinition? = scored.firstOrNull()?.first
        if (bestDef == null) {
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
            normalizedInput = normalized,
            preferences = prefs,
            clarificationReply = answersSnapshot,
            confirmationGranted = confirmationGranted
        )

        // Confirmation policy check
        val needsConfirm = !confirmationGranted &&
            bestDef.confirmationPolicy.requiresConfirmation(prefs.confirmationMode) &&
            bestDef.id != "finite_cancel"

        if (needsConfirm && !isReadOnlyLookup(bestDef.id, normalized)) {
            val pending = PendingExecution(
                commandId = bestDef.id,
                displaySummary = "${bestDef.displayName}: \"$rawClause\"",
                normalizedInput = normalized,
                confirmedAction = { bestDef.execute(ctx.copy(confirmationGranted = true)) }
            )
            sessionState.pendingConfirmation = pending
            return CommandResult.NeedsConfirmation(
                prompt = "Confirm: $rawClause?",
                pending = pending
            )
        }

        val result = bestDef.execute(ctx)
        recordInteractiveState(result)
        return result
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
