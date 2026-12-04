package app.leo.assistant.core.command

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import app.leo.assistant.commands.applications.InstalledAppInfo
import app.leo.assistant.commands.applications.InstalledAppResolver
import app.leo.assistant.commands.communication.ActiveNotificationSummary
import app.leo.assistant.commands.communication.CommunicationExecutor
import app.leo.assistant.commands.communication.ContactMatch
import app.leo.assistant.commands.communication.ContactResolver
import app.leo.assistant.commands.communication.LeoNotificationListenerService
import app.leo.assistant.commands.device.AudioVolumeController
import app.leo.assistant.commands.device.BatteryInfoProvider
import app.leo.assistant.commands.device.BrightnessController
import app.leo.assistant.commands.device.DndController
import app.leo.assistant.commands.device.FlashlightController
import app.leo.assistant.commands.device.SystemSettingsLauncher
import app.leo.assistant.commands.device.TorchActionResult
import app.leo.assistant.commands.productivity.ClockAlarmExecutor
import app.leo.assistant.commands.productivity.StopwatchManager
import app.leo.assistant.commands.search.InstantKnowledgeCard
import app.leo.assistant.commands.search.LiveSearchEngine
import app.leo.assistant.commands.search.MapsNavigationExecutor
import app.leo.assistant.commands.search.SearchAndWeatherExecutor
import app.leo.assistant.commands.search.WeatherReport
import app.leo.assistant.permissions.LeoPermissionManager
import app.leo.assistant.permissions.PermissionType
import app.leo.assistant.reminders.ReminderScheduler
import app.leo.assistant.storage.LeoPreferences
import app.leo.assistant.storage.LeoPreferencesRepository
import app.leo.assistant.storage.ReminderRecord
import app.leo.assistant.storage.ReminderStore
import app.leo.assistant.training.VoiceAndUsageTrainer
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class AndroidCommandEnvironment(
    private val context: Context,
    private val permissionManager: LeoPermissionManager,
    private val flashlightController: FlashlightController,
    private val audioVolumeController: AudioVolumeController,
    private val dndController: DndController,
    private val brightnessController: BrightnessController,
    private val batteryInfoProvider: BatteryInfoProvider,
    private val settingsLauncher: SystemSettingsLauncher,
    private val clockExecutor: ClockAlarmExecutor,
    private val stopwatchManager: StopwatchManager,
    private val reminderScheduler: ReminderScheduler,
    private val reminderStore: ReminderStore,
    private val contactResolver: ContactResolver,
    private val communicationExecutor: CommunicationExecutor,
    private val appResolver: InstalledAppResolver,
    private val searchExecutor: SearchAndWeatherExecutor,
    private val liveSearchEngine: LiveSearchEngine,
    private val mapsExecutor: MapsNavigationExecutor,
    private val preferencesRepository: LeoPreferencesRepository,
    private val trainer: VoiceAndUsageTrainer,
    private val stopTtsCallback: () -> Unit
) : CommandEnvironment {

    private val _uiEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val uiEvents: SharedFlow<String> = _uiEvents.asSharedFlow()

    override fun hasPermission(type: PermissionType): Boolean = permissionManager.isGranted(type)

    override fun isInternetConnected(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    override fun setTorch(enabled: Boolean): TorchActionResult = flashlightController.setTorch(enabled)
    override fun toggleTorch(): TorchActionResult = flashlightController.toggleTorch()
    override fun setTorchMax(): TorchActionResult = flashlightController.setTorchMax()
    override fun setTorchPercent(percent: Int): TorchActionResult = flashlightController.setTorchPercent(percent)
    override fun adjustMediaVolume(raise: Boolean): String = audioVolumeController.adjustMediaVolume(raise)
    override fun setMediaVolumePercent(percent: Int): String = audioVolumeController.setMediaVolumePercent(percent)
    override fun muteMedia(): String = audioVolumeController.muteMedia()
    override fun restorePreviousVolume(): String = audioVolumeController.restorePreviousVolume()
    override fun setDndEnabled(enabled: Boolean): Pair<Boolean, String> = dndController.setDndEnabled(enabled)
    override fun adjustBrightness(deltaPercent: Int): Pair<Boolean, String> = brightnessController.adjustBrightness(deltaPercent)
    override fun setBrightnessPercent(percent: Int): Pair<Boolean, String> = brightnessController.setBrightnessPercent(percent)

    override fun readBatterySummary(): String {
        val status = batteryInfoProvider.readBatteryStatus()
            ?: return "Battery unavailable."
        val chg = if (status.isCharging) "charging" else "not charging"
        return "Battery is at ${status.percent}% ($chg)."
    }

    override fun readDeviceInfoSummary(): String = batteryInfoProvider.deviceSummary()

    override fun openSystemScreen(target: SystemScreenTarget): Pair<Boolean, String> = when (target) {
        SystemScreenTarget.WIFI -> settingsLauncher.openWifiPanel()
        SystemScreenTarget.BLUETOOTH -> settingsLauncher.openBluetoothSettings()
        SystemScreenTarget.AIRPLANE_MODE -> settingsLauncher.openAirplaneModeSettings()
        SystemScreenTarget.DISPLAY -> settingsLauncher.openDisplaySettings()
        SystemScreenTarget.SOUND -> settingsLauncher.openSoundSettings()
        SystemScreenTarget.MAIN_SETTINGS -> settingsLauncher.openMainSettings()
        SystemScreenTarget.CAMERA -> settingsLauncher.openSystemCamera()
    }

    override fun setAlarm(hour24: Int, minute: Int, label: String?): Pair<Boolean, String> =
        clockExecutor.setAlarm(hour24, minute, label)

    override fun openAlarms(): Pair<Boolean, String> = clockExecutor.openAlarms()
    override fun setTimer(seconds: Int, label: String?): Pair<Boolean, String> = clockExecutor.setTimer(seconds, label)
    override fun cancelTimer(): Pair<Boolean, String> = clockExecutor.dismissOrShowTimers()

    override fun controlStopwatch(action: StopwatchAction): String = when (action) {
        StopwatchAction.START -> stopwatchManager.start()
        StopwatchAction.STOP -> stopwatchManager.stop()
        StopwatchAction.LAP -> stopwatchManager.lap()
        StopwatchAction.RESET -> stopwatchManager.reset()
    }

    override suspend fun scheduleReminder(title: String, triggerAtEpochMs: Long): Pair<Boolean, String> {
        reminderScheduler.scheduleReminder(title, triggerAtEpochMs)
        val formatted = Instant.ofEpochMilli(triggerAtEpochMs)
            .atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("EEE h:mm a"))
        return true to "Reminder set: \"$title\" ($formatted)."
    }

    override suspend fun listReminders(): List<ReminderRecord> = reminderStore.getAll()
    override suspend fun cancelReminder(query: String): ReminderRecord? = reminderScheduler.cancelMatchingReminder(query)

    override fun findContacts(query: String): List<ContactMatch> = contactResolver.findContacts(query)
    override fun callNumber(number: String, displayName: String?, hasCallPermission: Boolean): Pair<Boolean, String> =
        communicationExecutor.callNumber(number, displayName, hasCallPermission)

    override fun composeSms(numberOrEmpty: String?, messageBody: String?, displayName: String?): Pair<Boolean, String> =
        communicationExecutor.composeSms(numberOrEmpty, messageBody, displayName)

    override fun openWhatsApp(phoneNumber: String?, messageBody: String?, displayName: String?): Pair<Boolean, String> =
        communicationExecutor.openWhatsApp(phoneNumber, messageBody, displayName)

    override fun readActiveNotifications(): List<ActiveNotificationSummary>? =
        LeoNotificationListenerService.getActiveSummaries()

    override fun findApps(query: String): List<InstalledAppInfo> = appResolver.findMatches(query)
    override fun listInstalledAppNames(limit: Int): List<String> =
        appResolver.listLaunchableApps().take(limit).map { it.label }

    override fun launchApp(app: InstalledAppInfo): Pair<Boolean, String> = appResolver.launchApp(app)

    override fun searchWeb(query: String, prefs: LeoPreferences, forceGoogle: Boolean): Pair<Boolean, String> {
        val url = searchExecutor.buildSearchUrl(query, prefs, forceGoogle)
        return searchExecutor.openUrl(url, prefs, "search")
    }

    override fun openDirectUrl(url: String, prefs: LeoPreferences, label: String): Pair<Boolean, String> =
        searchExecutor.openUrl(url, prefs, label)

    override suspend fun fetchKnowledgeCard(query: String): InstantKnowledgeCard? =
        liveSearchEngine.fetchInstantKnowledgeCard(query)

    override suspend fun fetchWeatherReport(location: String?): WeatherReport? =
        liveSearchEngine.fetchWeatherReport(location)

    override fun openWeather(location: String?, prefs: LeoPreferences): Pair<Boolean, String> =
        searchExecutor.openWeather(location, prefs)

    override fun openTranslation(phrase: String, targetLang: String, prefs: LeoPreferences): Pair<Boolean, String> =
        searchExecutor.openTranslation(phrase, targetLang, prefs)

    override fun openGoogleLensOrOcr(prefs: LeoPreferences): LensLaunchOutcome {
        val (ok, msg) = searchExecutor.launchGoogleLensOrReport()
        if (ok) return LensLaunchOutcome.OpenedLens(msg)
        return if (prefs.fallbackToOcrWhenLensUnavailable) {
            _uiEvents.tryEmit(EVENT_OPEN_OCR)
            LensLaunchOutcome.OpenLeoOcrFallback("Opened Camera OCR.")
        } else {
            LensLaunchOutcome.Unavailable(msg)
        }
    }

    override fun searchMaps(query: String, prefs: LeoPreferences): Pair<Boolean, String> =
        mapsExecutor.searchPlace(query, prefs)

    override fun startDirections(destination: String, prefs: LeoPreferences): Pair<Boolean, String> =
        mapsExecutor.startDirections(destination, prefs)

    override fun stopSpeaking() = stopTtsCallback()

    override fun requestOpenOcrScreen() {
        _uiEvents.tryEmit(EVENT_OPEN_OCR)
    }

    override fun requestSearchScreen() {
        _uiEvents.tryEmit(EVENT_SEARCH_SCREEN)
    }

    override fun requestOpenTrainingScreen() {
        _uiEvents.tryEmit(EVENT_OPEN_TRAINING)
    }

    override fun requestOpenDiscoveriesScreen() {
        _uiEvents.tryEmit(EVENT_OPEN_DISCOVERIES)
    }

    override suspend fun recordShortcutUsage(shortcutId: String, label: String, phrase: String) {
        preferencesRepository.recordShortcutUsed(shortcutId)
        if (phrase.isNotBlank()) {
            trainer.recordActionUsage(shortcutId, label, phrase)
        }
    }

    companion object {
        const val EVENT_OPEN_OCR = "OPEN_OCR"
        const val EVENT_SEARCH_SCREEN = "SEARCH_SCREEN"
        const val EVENT_OPEN_TRAINING = "OPEN_TRAINING"
        const val EVENT_OPEN_DISCOVERIES = "OPEN_DISCOVERIES"
    }
}
