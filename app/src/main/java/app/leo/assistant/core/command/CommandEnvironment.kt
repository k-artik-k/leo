package app.leo.assistant.core.command

import app.leo.assistant.commands.applications.InstalledAppInfo
import app.leo.assistant.commands.communication.ActiveNotificationSummary
import app.leo.assistant.commands.communication.ContactMatch
import app.leo.assistant.commands.device.TorchActionResult
import app.leo.assistant.commands.search.InstantKnowledgeCard
import app.leo.assistant.commands.search.WeatherReport
import app.leo.assistant.permissions.PermissionType
import app.leo.assistant.storage.LeoPreferences
import app.leo.assistant.storage.ReminderRecord

interface CommandEnvironment {
    fun hasPermission(type: PermissionType): Boolean
    fun isInternetConnected(): Boolean

    // Device controls
    fun setTorch(enabled: Boolean): TorchActionResult
    fun toggleTorch(): TorchActionResult
    fun setTorchMax(): TorchActionResult
    fun setTorchPercent(percent: Int): TorchActionResult
    fun adjustMediaVolume(raise: Boolean): String
    fun setMediaVolumePercent(percent: Int): String
    fun muteMedia(): String
    fun restorePreviousVolume(): String
    fun setDndEnabled(enabled: Boolean): Pair<Boolean, String>
    fun adjustBrightness(deltaPercent: Int): Pair<Boolean, String>
    fun setBrightnessPercent(percent: Int): Pair<Boolean, String>
    fun readBatterySummary(): String
    fun readDeviceInfoSummary(): String
    fun openSystemScreen(target: SystemScreenTarget): Pair<Boolean, String>

    // Productivity & Reminders
    fun setAlarm(hour24: Int, minute: Int, label: String?): Pair<Boolean, String>
    fun openAlarms(): Pair<Boolean, String>
    fun setTimer(seconds: Int, label: String?): Pair<Boolean, String>
    fun cancelTimer(): Pair<Boolean, String>
    fun controlStopwatch(action: StopwatchAction): String
    suspend fun scheduleReminder(title: String, triggerAtEpochMs: Long): Pair<Boolean, String>
    suspend fun listReminders(): List<ReminderRecord>
    suspend fun cancelReminder(query: String): ReminderRecord?

    // Communication
    fun findContacts(query: String): List<ContactMatch>
    fun callNumber(number: String, displayName: String?, hasCallPermission: Boolean): Pair<Boolean, String>
    fun composeSms(numberOrEmpty: String?, messageBody: String?, displayName: String?): Pair<Boolean, String>
    fun openWhatsApp(phoneNumber: String?, messageBody: String?, displayName: String?): Pair<Boolean, String>
    fun readActiveNotifications(): List<ActiveNotificationSummary>?

    // Apps
    fun findApps(query: String): List<InstalledAppInfo>
    fun listInstalledAppNames(limit: Int = 25): List<String>
    fun launchApp(app: InstalledAppInfo): Pair<Boolean, String>

    // Search, Weather, Maps, Lens/OCR
    fun searchWeb(query: String, prefs: LeoPreferences, forceGoogle: Boolean = false): Pair<Boolean, String>
    fun openDirectUrl(url: String, prefs: LeoPreferences, label: String = "web"): Pair<Boolean, String>
    suspend fun fetchKnowledgeCard(query: String): InstantKnowledgeCard?
    suspend fun fetchWeatherReport(location: String?): WeatherReport? = null
    fun openWeather(location: String?, prefs: LeoPreferences): Pair<Boolean, String>
    fun openTranslation(phrase: String, targetLang: String, prefs: LeoPreferences): Pair<Boolean, String>
    fun openGoogleLensOrOcr(prefs: LeoPreferences): LensLaunchOutcome
    fun searchMaps(query: String, prefs: LeoPreferences): Pair<Boolean, String>
    fun startDirections(destination: String, prefs: LeoPreferences): Pair<Boolean, String>

    // Session & audio hooks
    fun stopSpeaking()
    fun requestOpenOcrScreen()
    fun requestSearchScreen()
    fun requestOpenTrainingScreen()
    fun requestOpenDiscoveriesScreen()
    suspend fun recordShortcutUsage(shortcutId: String, label: String = shortcutId, phrase: String = "")
}

enum class SystemScreenTarget {
    WIFI, BLUETOOTH, AIRPLANE_MODE, DISPLAY, SOUND, MAIN_SETTINGS, CAMERA
}

enum class StopwatchAction {
    START, STOP, LAP, RESET
}

sealed interface LensLaunchOutcome {
    data class OpenedLens(val message: String) : LensLaunchOutcome
    data class OpenLeoOcrFallback(val message: String) : LensLaunchOutcome
    data class Unavailable(val message: String) : LensLaunchOutcome
}
