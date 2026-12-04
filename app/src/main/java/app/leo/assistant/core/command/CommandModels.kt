package app.leo.assistant.core.command

import app.leo.assistant.permissions.PermissionType
import app.leo.assistant.storage.ConfirmationMode
import app.leo.assistant.storage.LeoPreferences

enum class CommandCategory(val title: String, val subtitle: String) {
    DEVICE("Device Controls", "Flashlight, volume, DND, brightness, battery, system settings"),
    ALARMS_TIMERS("Alarms, Timers & Time", "Clock alarms, timers, built-in stopwatch, time & date"),
    REMINDERS("Reminders", "Local scheduled reminder notifications"),
    COMMUNICATION("Communication", "Contacts, calls, SMS, WhatsApp, notification reading"),
    APPS("Applications", "Launch and search installed apps"),
    SEARCH_INFO("Search, Math & Tools", "Calculations, unit conversions, web search, translation, OCR"),
    WEATHER("Weather", "Weather search via Google / configured browser"),
    NAVIGATION("Navigation & Maps", "Places, nearby services, directions"),
    EASTER_EGGS("Spells & Discoveries", "Harry Potter mappings & classic assistant secrets")
}

enum class ConfirmationPolicy {
    NONE,
    SENSITIVE_ONLY,
    ALWAYS
}

data class CommandAction(
    val id: String,
    val label: String,
    val payload: String = ""
)

data class ClarificationOption(
    val id: String,
    val label: String,
    val detail: String = "",
    val value: String = label
)

sealed interface ClarificationRequest {
    data class PickOption(
        val key: String,
        val originalInput: String,
        val options: List<ClarificationOption>
    ) : ClarificationRequest

    data class ProvideValue(
        val key: String,
        val originalInput: String,
        val hint: String
    ) : ClarificationRequest
}

data class PendingExecution(
    val commandId: String,
    val displaySummary: String,
    val normalizedInput: String,
    val confirmedAction: suspend () -> CommandResult
)

data class StepOutcome(
    val commandLabel: String,
    val succeeded: Boolean,
    val message: String
)

sealed interface CommandResult {
    data class Success(
        val message: String,
        val speechText: String = message,
        val actions: List<CommandAction> = emptyList(),
        val shortcutId: String? = null,
        val eggUnlockedId: String? = null,
        val dismissSurface: Boolean = false
    ) : CommandResult

    data class PartialSuccess(
        val summary: String,
        val steps: List<StepOutcome>,
        val speechText: String = summary,
        val actions: List<CommandAction> = emptyList()
    ) : CommandResult

    data class NeedsClarification(
        val prompt: String,
        val request: ClarificationRequest,
        val speechText: String = prompt
    ) : CommandResult

    data class NeedsConfirmation(
        val prompt: String,
        val pending: PendingExecution,
        val speechText: String = prompt
    ) : CommandResult

    data class NeedsPermission(
        val prompt: String,
        val missingPermissions: List<PermissionType>,
        val retryInput: String,
        val speechText: String = prompt
    ) : CommandResult

    data class Failure(
        val message: String,
        val suggestion: String? = null,
        val actions: List<CommandAction> = emptyList(),
        val speechText: String = message
    ) : CommandResult

    data class Unsupported(
        val message: String,
        val alternative: String? = null,
        val actions: List<CommandAction> = emptyList(),
        val speechText: String = message
    ) : CommandResult

    data class Cancelled(
        val message: String = "Cancelled.",
        val speechText: String = message
    ) : CommandResult
}

data class ParsedCommandContext(
    val rawInput: String,
    val normalizedInput: String,
    val preferences: LeoPreferences,
    val clarificationReply: Map<String, String> = emptyMap(),
    val confirmationGranted: Boolean = false
)

fun ConfirmationPolicy.requiresConfirmation(mode: ConfirmationMode): Boolean = when (mode) {
    ConfirmationMode.ALWAYS -> true
    ConfirmationMode.SENSITIVE_ONLY -> this == ConfirmationPolicy.SENSITIVE_ONLY || this == ConfirmationPolicy.ALWAYS
    ConfirmationMode.MINIMAL -> this == ConfirmationPolicy.ALWAYS
}

data class CommandDefinition(
    val id: String,
    val displayName: String,
    val category: CommandCategory,
    val description: String,
    val examples: List<String>,
    val aliases: List<String>,
    val requiredPermissions: Set<PermissionType> = emptySet(),
    val requiresInternet: Boolean = false,
    val confirmationPolicy: ConfirmationPolicy = ConfirmationPolicy.NONE,
    val supportsDisable: Boolean = true,
    val matchScore: (String) -> Int,
    val execute: suspend (ParsedCommandContext) -> CommandResult
)
