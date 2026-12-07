package app.leo.assistant

import android.app.Application
import app.leo.assistant.assistant.session.AssistantSessionCoordinator
import app.leo.assistant.commands.applications.InstalledAppResolver
import app.leo.assistant.commands.communication.CommunicationExecutor
import app.leo.assistant.commands.communication.ContactResolver
import app.leo.assistant.commands.device.AudioVolumeController
import app.leo.assistant.commands.device.BatteryInfoProvider
import app.leo.assistant.commands.device.BrightnessController
import app.leo.assistant.commands.device.DndController
import app.leo.assistant.commands.device.FlashlightController
import app.leo.assistant.commands.device.SystemSettingsLauncher
import app.leo.assistant.commands.productivity.ClockAlarmExecutor
import app.leo.assistant.commands.productivity.StopwatchManager
import app.leo.assistant.commands.search.BrowserDiscovery
import app.leo.assistant.commands.search.LiveSearchEngine
import app.leo.assistant.commands.search.MapsNavigationExecutor
import app.leo.assistant.commands.search.SearchAndWeatherExecutor
import app.leo.assistant.core.command.AndroidCommandEnvironment
import app.leo.assistant.core.command.CommandRegistry
import app.leo.assistant.core.context.LeoNeuralContextEngine
import app.leo.assistant.core.execution.CommandEngine
import app.leo.assistant.diagnostics.DiagnosticsCollector
import app.leo.assistant.eastereggs.EasterEggEngine
import app.leo.assistant.eastereggs.EasterEggRegistry
import app.leo.assistant.eastereggs.SessionEggTracker
import app.leo.assistant.ocr.OfflineOcrProcessor
import app.leo.assistant.permissions.LeoPermissionManager
import app.leo.assistant.reminders.LeoNotificationChannels
import app.leo.assistant.reminders.ReminderScheduler
import app.leo.assistant.speech.recognition.OfflineSpeechCoordinator
import app.leo.assistant.speech.synthesis.LeoTtsManager
import app.leo.assistant.storage.EasterEggProgressStore
import app.leo.assistant.storage.LeoPreferencesRepository
import app.leo.assistant.storage.ReminderStore
import app.leo.assistant.training.VoiceAndUsageTrainer

class LeoApplication : Application() {

    val preferencesRepository by lazy { LeoPreferencesRepository(this) }
    val easterEggProgressStore by lazy { EasterEggProgressStore(this) }
    val reminderStore by lazy { ReminderStore(this) }
    val trainer by lazy { VoiceAndUsageTrainer(this) }

    val permissionManager by lazy { LeoPermissionManager(this) }
    val speechCoordinator by lazy { OfflineSpeechCoordinator(this) }
    val ttsManager by lazy { LeoTtsManager(this) }
    val ocrProcessor by lazy { OfflineOcrProcessor(this) }

    val flashlightController by lazy { FlashlightController(this) }
    val audioVolumeController by lazy { AudioVolumeController(this) }
    val dndController by lazy { DndController(this) }
    val brightnessController by lazy { BrightnessController(this) }
    val batteryInfoProvider by lazy { BatteryInfoProvider(this) }
    val settingsLauncher by lazy { SystemSettingsLauncher(this) }
    val clockExecutor by lazy { ClockAlarmExecutor(this) }
    val stopwatchManager by lazy { StopwatchManager() }
    val reminderScheduler by lazy { ReminderScheduler(this, reminderStore) }

    val contactResolver by lazy { ContactResolver(this) }
    val communicationExecutor by lazy { CommunicationExecutor(this) }
    val appResolver by lazy { InstalledAppResolver(this) }
    val browserDiscovery by lazy { BrowserDiscovery(this) }
    val searchExecutor by lazy { SearchAndWeatherExecutor(this, browserDiscovery) }
    val liveSearchEngine by lazy { LiveSearchEngine(appResolver, this) }
    val mapsExecutor by lazy { MapsNavigationExecutor(this, searchExecutor) }

    val easterEggRegistry by lazy { EasterEggRegistry() }
    val easterEggEngine by lazy { EasterEggEngine(easterEggRegistry, easterEggProgressStore) }
    val sessionEggTracker by lazy { SessionEggTracker() }
    val neuralContextEngine by lazy { LeoNeuralContextEngine() }

    val commandEnvironment by lazy {
        AndroidCommandEnvironment(
            context = this,
            permissionManager = permissionManager,
            flashlightController = flashlightController,
            audioVolumeController = audioVolumeController,
            dndController = dndController,
            brightnessController = brightnessController,
            batteryInfoProvider = batteryInfoProvider,
            settingsLauncher = settingsLauncher,
            clockExecutor = clockExecutor,
            stopwatchManager = stopwatchManager,
            reminderScheduler = reminderScheduler,
            reminderStore = reminderStore,
            contactResolver = contactResolver,
            communicationExecutor = communicationExecutor,
            appResolver = appResolver,
            searchExecutor = searchExecutor,
            liveSearchEngine = liveSearchEngine,
            mapsExecutor = mapsExecutor,
            preferencesRepository = preferencesRepository,
            trainer = trainer,
            stopTtsCallback = { ttsManager.stopSpeaking() }
        )
    }

    val commandRegistry by lazy {
        CommandRegistry(commandEnvironment, easterEggEngine, sessionEggTracker)
    }

    val commandEngine by lazy {
        CommandEngine(commandEnvironment, commandRegistry, easterEggEngine, sessionEggTracker, neuralContextEngine)
    }

    val sessionCoordinator by lazy {
        AssistantSessionCoordinator(
            context = this,
            preferencesRepository = preferencesRepository,
            speechCoordinator = speechCoordinator,
            ttsManager = ttsManager,
            commandEngine = commandEngine,
            commandEnvironment = commandEnvironment,
            permissionManager = permissionManager,
            ocrProcessor = ocrProcessor,
            trainer = trainer
        )
    }

    val diagnosticsCollector by lazy {
        DiagnosticsCollector(
            context = this,
            permissionManager = permissionManager,
            speechCoordinator = speechCoordinator,
            ttsManager = ttsManager,
            ocrProcessor = ocrProcessor,
            flashlightController = flashlightController
        )
    }

    override fun onCreate() {
        super.onCreate()
        LeoNotificationChannels.ensureCreated(this)
    }
}
