package app.leo.assistant.ui

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.leo.assistant.LeoApplication
import app.leo.assistant.assistant.activation.WakeWordMonitorService
import app.leo.assistant.assistant.service.LeoVoiceInteractionService
import app.leo.assistant.core.command.AndroidCommandEnvironment
import app.leo.assistant.ocr.ScreenSearchActivity
import app.leo.assistant.ocr.ScreenSearchBridge
import app.leo.assistant.permissions.PermissionType
import app.leo.assistant.storage.AnimationIntensity
import app.leo.assistant.storage.LeoPreferences
import app.leo.assistant.storage.StartScreen
import app.leo.assistant.training.TrainingSnapshot
import app.leo.assistant.ui.assistant.AssistantSheetActivity
import app.leo.assistant.ui.eastereggs.EasterEggsScreen
import app.leo.assistant.ui.explore.ExploreCommandsScreen
import app.leo.assistant.ui.floating.FloatingAssistantOverlayService
import app.leo.assistant.ui.home.HomeScreen
import app.leo.assistant.ui.search.SearchAndOcrScreen
import app.leo.assistant.ui.settings.ActivationSettingsScreen
import app.leo.assistant.ui.settings.AppearanceSettingsScreen
import app.leo.assistant.ui.settings.CommandsAndShortcutsSettingsScreen
import app.leo.assistant.ui.settings.EasterEggsSettingsScreen
import app.leo.assistant.ui.settings.FloatingWindowSettingsScreen
import app.leo.assistant.ui.settings.GeneralSettingsScreen
import app.leo.assistant.ui.settings.NotificationsRemindersSettingsScreen
import app.leo.assistant.ui.settings.PerformanceDiagnosticsSettingsScreen
import app.leo.assistant.ui.settings.PrivacyAndPermissionsSettingsScreen
import app.leo.assistant.ui.settings.SearchAndBrowserSettingsScreen
import app.leo.assistant.ui.settings.SettingsCategory
import app.leo.assistant.ui.settings.SettingsRootScreen
import app.leo.assistant.ui.settings.VoiceAndSpeechSettingsScreen
import app.leo.assistant.ui.theme.LeoTheme
import app.leo.assistant.ui.training.TrainingScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private enum class MainPage {
    ASSISTANT, SEARCH, TRAIN, SETTINGS, EXPLORE, HIDDEN_DISCOVERIES
}

class MainActivity : ComponentActivity() {

    private var openSessionSignal = mutableStateOf(false)
    private var openCameraOcrSignal = mutableStateOf(false)
    private var pendingRetryInput: String? = null
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private var pendingDirectScreenSearch = false
    private var directSearchFallbackRunnable: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntentExtras(intent)

        val app = application as LeoApplication
        lifecycleScope.launch {
            val prefs = app.preferencesRepository.preferences.first()
            FloatingAssistantOverlayService.syncWithPreferences(this@MainActivity, prefs)
            if (prefs.wakeWordEnabled && app.permissionManager.isGranted(PermissionType.MICROPHONE)) {
                WakeWordMonitorService.start(this@MainActivity)
            }
        }

        setContent {
            val prefs by app.preferencesRepository.preferences.collectAsStateWithLifecycle(LeoPreferences())
            val uiState by app.sessionCoordinator.uiState.collectAsStateWithLifecycle()
            val unlockedEggs by app.easterEggProgressStore.discoveries.collectAsStateWithLifecycle(emptyMap())
            val reminders by app.reminderStore.reminders.collectAsStateWithLifecycle(emptyList())
            val stopwatchState by app.stopwatchManager.state.collectAsStateWithLifecycle()
            val trainSnap by app.trainer.state.collectAsStateWithLifecycle(TrainingSnapshot())
            val isTorchOn by app.flashlightController.isTorchOn.collectAsStateWithLifecycle(false)

            var currentPage by remember {
                mutableStateOf(
                    when (prefs.startScreen) {
                        StartScreen.HOME -> MainPage.ASSISTANT
                        StartScreen.SEARCH -> MainPage.SEARCH
                        StartScreen.EXPLORE -> MainPage.EXPLORE
                    }
                )
            }
            var selectedSettingsCategory by remember { mutableStateOf<SettingsCategory?>(null) }
            val settingsScrollState = rememberScrollState()
            var triggerCameraOcr by remember { mutableStateOf(false) }

            val scope = rememberCoroutineScope()

            val runtimePermLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestMultiplePermissions()
            ) { result ->
                val allGranted = result.values.all { it }
                val retry = pendingRetryInput
                pendingRetryInput = null
                if (allGranted) {
                    if (!retry.isNullOrBlank()) {
                        app.sessionCoordinator.submitInput(retry)
                    } else if (app.permissionManager.isGranted(PermissionType.MICROPHONE)) {
                        app.sessionCoordinator.startListeningIfPermitted()
                    }
                }
            }

            LaunchedEffect(openSessionSignal.value) {
                if (openSessionSignal.value) {
                    openSessionSignal.value = false
                    currentPage = MainPage.ASSISTANT
                }
            }

            LaunchedEffect(openCameraOcrSignal.value) {
                if (openCameraOcrSignal.value) {
                    openCameraOcrSignal.value = false
                    currentPage = MainPage.SEARCH
                    triggerCameraOcr = true
                }
            }

            LaunchedEffect(Unit) {
                app.commandEnvironment.uiEvents.collect { evt ->
                    when (evt) {
                        AndroidCommandEnvironment.EVENT_OPEN_OCR -> {
                            currentPage = MainPage.SEARCH
                            triggerCameraOcr = true
                        }
                        AndroidCommandEnvironment.EVENT_SEARCH_SCREEN -> {
                            launchDirectScreenSearch(app)
                        }
                        AndroidCommandEnvironment.EVENT_OPEN_TRAINING -> {
                            currentPage = MainPage.TRAIN
                        }
                        AndroidCommandEnvironment.EVENT_OPEN_DISCOVERIES -> {
                            currentPage = MainPage.HIDDEN_DISCOVERIES
                        }
                    }
                }
            }

            BackHandler(enabled = currentPage != MainPage.ASSISTANT) {
                when {
                    currentPage == MainPage.SETTINGS && selectedSettingsCategory != null -> {
                        selectedSettingsCategory = null
                    }
                    else -> {
                        currentPage = MainPage.ASSISTANT
                    }
                }
            }

            LeoTheme(prefs = prefs) {
                Scaffold { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .imePadding()
                    ) {
                        val motionMs = if (prefs.reducedMotion || prefs.animationIntensity == AnimationIntensity.OFF) 0 else 190
                        AnimatedContent(
                            targetState = currentPage,
                            transitionSpec = {
                                if (targetState == MainPage.ASSISTANT) {
                                    (slideInHorizontally(animationSpec = tween(motionMs)) { -it / 6 } + fadeIn(tween(motionMs)))
                                        .togetherWith(slideOutHorizontally(animationSpec = tween(motionMs)) { it / 6 } + fadeOut(tween(motionMs)))
                                } else {
                                    (slideInHorizontally(animationSpec = tween(motionMs)) { it / 6 } + fadeIn(tween(motionMs)))
                                        .togetherWith(slideOutHorizontally(animationSpec = tween(motionMs)) { -it / 6 } + fadeOut(tween(motionMs)))
                                }
                            },
                            label = "main_page_nav"
                        ) { targetPage ->
                        when (targetPage) {
                            MainPage.ASSISTANT -> {
                                val learned = remember(trainSnap) {
                                    app.trainer.topContextualShortcuts(trainSnap, limit = 4)
                                }
                                HomeScreen(
                                    prefs = prefs,
                                    uiState = uiState,
                                    stopwatchState = stopwatchState,
                                    reminders = reminders,
                                    learnedShortcuts = learned,
                                    isTorchOn = isTorchOn,
                                    liveSearchEngine = app.liveSearchEngine,
                                    appResolver = app.appResolver,
                                    onMicClick = { app.sessionCoordinator.toggleListening() },
                                    onSubmitCommand = { app.sessionCoordinator.submitInput(it) },
                                    onClarificationReply = { app.sessionCoordinator.submitInput(it, isClarificationAnswer = true) },
                                    onConfirm = { app.sessionCoordinator.confirmPending() },
                                    onCancel = { app.sessionCoordinator.cancelPending() },
                                    onActionClick = { msgId, act -> app.sessionCoordinator.executeActionButton(act, msgId) },
                                    onRequestPermissions = { missing, retry ->
                                        pendingRetryInput = retry
                                        val runtimePerms = missing.mapNotNull { it.runtimePermission }.toTypedArray()
                                        val special = missing.firstOrNull { it.isSpecialAccess }
                                        when {
                                            runtimePerms.isNotEmpty() -> runtimePermLauncher.launch(runtimePerms)
                                            special != null -> startActivity(app.permissionManager.createSettingsIntent(special))
                                        }
                                    },
                                    onClearSession = { app.sessionCoordinator.endSession() },
                                    onSummonSheet = {
                                        startActivity(Intent(this@MainActivity, AssistantSheetActivity::class.java).apply {
                                            action = AssistantSheetActivity.ACTION_SUMMON
                                        })
                                    },
                                    onSearchScreen = {
                                        launchDirectScreenSearch(app)
                                    },
                                    onOpenSearch = { currentPage = MainPage.SEARCH },
                                    onOpenExplore = { currentPage = MainPage.EXPLORE },
                                    onOpenOcr = {
                                        currentPage = MainPage.SEARCH
                                        triggerCameraOcr = true
                                    },
                                    onOpenTraining = { currentPage = MainPage.TRAIN },
                                    onOpenSettings = {
                                        selectedSettingsCategory = null
                                        currentPage = MainPage.SETTINGS
                                    },
                                    onCancelReminder = { id ->
                                        scope.launch { app.reminderScheduler.cancelReminder(id) }
                                    },
                                    onStopwatchAction = { act ->
                                        app.sessionCoordinator.submitInput("$act stopwatch")
                                    },
                                    onEmblemMultiTapUnlocked = {
                                        scope.launch { app.easterEggEngine.unlockDirect("gesture_clockwork") }
                                        currentPage = MainPage.HIDDEN_DISCOVERIES
                                    },
                                    onDownloadSpeechPack = { app.sessionCoordinator.downloadAndroidSpeechPack() }
                                )
                            }
                            MainPage.SEARCH -> {
                                SearchAndOcrScreen(
                                    prefs = prefs,
                                    searchExecutor = app.searchExecutor,
                                    liveSearchEngine = app.liveSearchEngine,
                                    appResolver = app.appResolver,
                                    ocrProcessor = app.ocrProcessor,
                                    openCameraImmediately = triggerCameraOcr,
                                    onConsumedOpenCameraFlag = { triggerCameraOcr = false },
                                    onBack = { currentPage = MainPage.ASSISTANT },
                                    onRunAssistantPhrase = { phrase ->
                                        currentPage = MainPage.ASSISTANT
                                        app.sessionCoordinator.submitInput(phrase)
                                    },
                                    onVoiceSearchRequested = {
                                        currentPage = MainPage.ASSISTANT
                                        app.sessionCoordinator.startListeningIfPermitted()
                                    }
                                )
                            }
                            MainPage.TRAIN -> {
                                Column(modifier = Modifier.fillMaxSize()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        IconButton(onClick = { currentPage = MainPage.ASSISTANT }) {
                                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                                        }
                                        Text("Train Leo", style = MaterialTheme.typography.titleLarge)
                                    }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                                    TrainingScreen(
                                        trainer = app.trainer,
                                        speechCoordinator = app.speechCoordinator,
                                        permissionManager = app.permissionManager
                                    )
                                }
                            }
                            MainPage.EXPLORE -> {
                                Column(modifier = Modifier.fillMaxSize()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        IconButton(onClick = { currentPage = MainPage.ASSISTANT }) {
                                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                                        }
                                        Text("Commands", style = MaterialTheme.typography.titleLarge)
                                    }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                                    ExploreCommandsScreen(
                                        commands = app.commandRegistry.definitions,
                                        prefs = prefs,
                                        onRunExample = { phrase ->
                                            currentPage = MainPage.ASSISTANT
                                            app.sessionCoordinator.submitInput(phrase)
                                        }
                                    )
                                }
                            }
                            MainPage.HIDDEN_DISCOVERIES -> {
                                Column(modifier = Modifier.fillMaxSize()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        IconButton(onClick = { currentPage = MainPage.ASSISTANT }) {
                                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                                        }
                                        Text("Discoveries", style = MaterialTheme.typography.titleLarge)
                                    }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                                    EasterEggsScreen(
                                        definitions = app.easterEggRegistry.definitions,
                                        unlockedRecords = unlockedEggs,
                                        prefs = prefs
                                    )
                                }
                            }
                            MainPage.SETTINGS -> {
                                SettingsRootScreen(
                                    prefs = prefs,
                                    selectedCategory = selectedSettingsCategory,
                                    onSelectCategory = {
                                        if (it == null && selectedSettingsCategory == null) {
                                            currentPage = MainPage.ASSISTANT
                                        } else {
                                            selectedSettingsCategory = it
                                        }
                                    },
                                    onBackRoot = { currentPage = MainPage.ASSISTANT },
                                    onUpdatePrefs = { block -> app.preferencesRepository.update(block) },
                                    onResetPreferences = { app.preferencesRepository.resetAllPreferences() },
                                    onResetFloatingDefaults = { app.preferencesRepository.resetFloatingWindowDefaults() },
                                    onRestoreVoiceDefaults = { app.preferencesRepository.restoreVoiceDefaults() },
                                    onClearEasterEggs = { app.easterEggProgressStore.clearAll() },
                                    unlockedEggCount = unlockedEggs.size,
                                    totalEggCount = app.easterEggRegistry.definitions.size,
                                    onUnlockZeroCloudEgg = {
                                        scope.launch { app.easterEggEngine.unlockDirect("gesture_zero_cloud") }
                                    },
                                    rootScrollState = settingsScrollState
                                ) { cat ->
                                    when (cat) {
                                        SettingsCategory.GENERAL -> GeneralSettingsScreen(
                                            prefs = prefs,
                                            onUpdatePrefs = { app.preferencesRepository.update(it) },
                                            onResetPreferences = { app.preferencesRepository.resetAllPreferences() },
                                            onClearEasterEggs = { app.easterEggProgressStore.clearAll() }
                                        )
                                        SettingsCategory.APPEARANCE -> AppearanceSettingsScreen(
                                            prefs = prefs,
                                            onUpdatePrefs = { app.preferencesRepository.update(it) }
                                        )
                                        SettingsCategory.FLOATING_WINDOW -> FloatingWindowSettingsScreen(
                                            prefs = prefs,
                                            onUpdatePrefs = { app.preferencesRepository.update(it) },
                                            onResetFloatingDefaults = { app.preferencesRepository.resetFloatingWindowDefaults() },
                                            permissionManager = app.permissionManager
                                        )
                                        SettingsCategory.VOICE_SPEECH -> VoiceAndSpeechSettingsScreen(
                                            prefs = prefs,
                                            onUpdatePrefs = { app.preferencesRepository.update(it) },
                                            onRestoreVoiceDefaults = { app.preferencesRepository.restoreVoiceDefaults() },
                                            speechCoordinator = app.speechCoordinator,
                                            ttsManager = app.ttsManager,
                                            permissionManager = app.permissionManager
                                        )
                                        SettingsCategory.ACTIVATION -> ActivationSettingsScreen(
                                            prefs = prefs,
                                            onUpdatePrefs = { app.preferencesRepository.update(it) },
                                            permissionManager = app.permissionManager
                                        )
                                        SettingsCategory.SEARCH_BROWSER -> SearchAndBrowserSettingsScreen(
                                            prefs = prefs,
                                            onUpdatePrefs = { app.preferencesRepository.update(it) },
                                            browserDiscovery = app.browserDiscovery,
                                            searchExecutor = app.searchExecutor
                                        )
                                        SettingsCategory.COMMANDS_SHORTCUTS -> CommandsAndShortcutsSettingsScreen(
                                            prefs = prefs,
                                            commands = app.commandRegistry.definitions,
                                            onUpdatePrefs = { app.preferencesRepository.update(it) }
                                        )
                                        SettingsCategory.PRIVACY_PERMISSIONS -> PrivacyAndPermissionsSettingsScreen(
                                            permissionManager = app.permissionManager
                                        )
                                        SettingsCategory.EASTER_EGGS -> EasterEggsSettingsScreen(
                                            prefs = prefs,
                                            unlockedEggCount = unlockedEggs.size,
                                            totalEggCount = app.easterEggRegistry.definitions.size,
                                            onUpdatePrefs = { app.preferencesRepository.update(it) },
                                            onClearEasterEggs = { app.easterEggProgressStore.clearAll() }
                                        )
                                        SettingsCategory.NOTIFICATIONS_REMINDERS -> NotificationsRemindersSettingsScreen(
                                            prefs = prefs,
                                            onUpdatePrefs = { app.preferencesRepository.update(it) },
                                            reminderScheduler = app.reminderScheduler,
                                            permissionManager = app.permissionManager
                                        )
                                        SettingsCategory.PERFORMANCE_DIAGNOSTICS -> PerformanceDiagnosticsSettingsScreen(
                                            prefs = prefs,
                                            diagnosticsCollector = app.diagnosticsCollector,
                                            onUnlockZeroCloudEgg = {
                                                scope.launch { app.easterEggEngine.unlockDirect("gesture_zero_cloud") }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntentExtras(intent)
    }

    override fun onResume() {
        super.onResume()
        pendingDirectScreenSearch = false
        directSearchFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
        directSearchFallbackRunnable = null
        val app = application as LeoApplication
        if (!FloatingAssistantOverlayService.isPanelActive) {
            app.sessionCoordinator.onRequestDismissSurface = null
        }
        app.sessionCoordinator.setAppForeground(true)
        lifecycleScope.launch {
            val prefs = app.preferencesRepository.preferences.first()
            FloatingAssistantOverlayService.syncWithPreferences(this@MainActivity, prefs)
        }
    }

    override fun onPause() {
        (application as LeoApplication).sessionCoordinator.setAppForeground(false)
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        val app = application as LeoApplication
        if (!isChangingConfigurations && !FloatingAssistantOverlayService.isPanelActive) {
            app.speechCoordinator.stopListening()
            app.ttsManager.stopSpeaking()
        }
        if (pendingDirectScreenSearch && !isChangingConfigurations) {
            pendingDirectScreenSearch = false
            directSearchFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
            directSearchFallbackRunnable = null
            // MainActivity is now stopped/off-screen; pause one frame before taking OS screenshot.
            mainHandler.postDelayed({ dispatchDirectScreenSearchAfterHide() }, 160L)
        }
    }

    private fun launchDirectScreenSearch(app: LeoApplication) {
        ScreenSearchBridge.setCapturing(true)
        if (LeoVoiceInteractionService.isReady()) {
            pendingDirectScreenSearch = true
            val moved = runCatching { moveTaskToBack(true) }.getOrDefault(false)
            if (!moved) {
                pendingDirectScreenSearch = false
                dispatchDirectScreenSearchAfterHide()
            } else {
                directSearchFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
                val fallback = Runnable {
                    if (pendingDirectScreenSearch) {
                        pendingDirectScreenSearch = false
                        dispatchDirectScreenSearchAfterHide()
                    }
                }
                directSearchFallbackRunnable = fallback
                mainHandler.postDelayed(fallback, 900L)
            }
        } else {
            val launched = runCatching {
                startActivity(Intent(this, ScreenSearchActivity::class.java).apply {
                    putExtra(ScreenSearchActivity.EXTRA_PRE_CAPTURE_DELAY_MS, 440L)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                })
                true
            }.getOrDefault(false)
            if (launched) {
                runCatching { moveTaskToBack(true) }
            } else {
                ScreenSearchBridge.setCapturing(false)
            }
        }
    }

    private fun dispatchDirectScreenSearchAfterHide() {
        if (!LeoVoiceInteractionService.requestDirectScreenSearch()) {
            val launched = runCatching {
                startActivity(Intent(applicationContext, ScreenSearchActivity::class.java).apply {
                    putExtra(ScreenSearchActivity.EXTRA_SKIP_ASSIST_SESSION, true)
                    putExtra(ScreenSearchActivity.EXTRA_PRE_CAPTURE_DELAY_MS, 280L)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                })
                true
            }.getOrDefault(false)
            if (!launched) {
                ScreenSearchBridge.setCapturing(false)
            }
        }
    }

    override fun onDestroy() {
        if (isFinishing) {
            (application as LeoApplication).sessionCoordinator.endSession()
        }
        super.onDestroy()
    }

    private fun handleIntentExtras(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(EXTRA_OPEN_ASSISTANT_SESSION, false)) {
            openSessionSignal.value = true
        }
        if (intent.action == ACTION_OPEN_OCR) {
            openCameraOcrSignal.value = true
        }
    }

    companion object {
        const val EXTRA_OPEN_ASSISTANT_SESSION = "extra_open_assistant_session"
        const val ACTION_OPEN_OCR = "app.leo.assistant.ACTION_OPEN_OCR"
    }
}
