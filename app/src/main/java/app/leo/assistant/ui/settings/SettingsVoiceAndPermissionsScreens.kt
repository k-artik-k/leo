package app.leo.assistant.ui.settings

import android.Manifest
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.leo.assistant.assistant.activation.RoleAssistantHelper
import app.leo.assistant.assistant.activation.WakeWordMonitorService
import app.leo.assistant.commands.search.BrowserDiscovery
import app.leo.assistant.commands.search.SearchAndWeatherExecutor
import app.leo.assistant.core.command.CommandDefinition
import app.leo.assistant.diagnostics.DiagnosticsCollector
import app.leo.assistant.permissions.LeoPermissionManager
import app.leo.assistant.permissions.PermissionType
import app.leo.assistant.speech.recognition.OfflineSpeechCoordinator
import app.leo.assistant.speech.recognition.SpeechListenState
import app.leo.assistant.speech.synthesis.LeoTtsManager
import app.leo.assistant.speech.synthesis.LocalVoicePackCatalog
import app.leo.assistant.speech.synthesis.VoicePackInstallState
import app.leo.assistant.storage.ConfirmationMode
import app.leo.assistant.storage.CustomAliasEntry
import app.leo.assistant.storage.LeoPreferences
import app.leo.assistant.storage.SearchProviderOption
import app.leo.assistant.storage.SpeechEnginePreference
import app.leo.assistant.storage.TtsBackendPreference
import app.leo.assistant.ui.assistant.AssistantSheetActivity
import app.leo.assistant.ui.components.LeoListeningIndicator
import app.leo.assistant.ui.theme.LeoControlShape
import app.leo.assistant.ui.theme.LocalLeoMetrics
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun VoiceAndSpeechSettingsScreen(
    prefs: LeoPreferences,
    onUpdatePrefs: suspend ((LeoPreferences) -> LeoPreferences) -> Unit,
    onRestoreVoiceDefaults: suspend () -> Unit,
    speechCoordinator: OfflineSpeechCoordinator,
    ttsManager: LeoTtsManager,
    permissionManager: LeoPermissionManager
) {
    val context = LocalContext.current
    val metrics = LocalLeoMetrics.current
    val scope = rememberCoroutineScope()

    val listenState by speechCoordinator.listenState.collectAsStateWithLifecycle()
    val engines by ttsManager.engines.collectAsStateWithLifecycle()
    val voices by ttsManager.voices.collectAsStateWithLifecycle()
    val ttsStatus by ttsManager.statusText.collectAsStateWithLifecycle()
    val packStates by ttsManager.voicePackManager.states.collectAsStateWithLifecycle()

    var androidInstalledLocales by remember { mutableStateOf<List<String>>(emptyList()) }
    var androidPendingLocales by remember { mutableStateOf<List<String>>(emptyList()) }
    var modelDownloadMsg by remember { mutableStateOf<String?>(null) }
    var runningOfflineTest by remember { mutableStateOf(false) }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            runningOfflineTest = true
            speechCoordinator.startListening(
                preferredEngine = prefs.speechEngine,
                localeTag = prefs.speechLocaleTag,
                timeoutSec = prefs.listeningTimeoutSec,
                showPartial = true
            )
        }
    }

    LaunchedEffect(prefs.speechLocaleTag) {
        ttsManager.initialize(prefs.ttsEnginePackage)
        val (inst, pend) = speechCoordinator.queryAndroidOnDeviceSupport(prefs.speechLocaleTag)
        androidInstalledLocales = inst
        androidPendingLocales = pend
    }

    DisposableEffect(Unit) {
        onDispose {
            if (runningOfflineTest) speechCoordinator.resetToIdle()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = metrics.horizontalPadding, vertical = 12.dp)
    ) {
        SettingsSectionTitle("Speech Recognition (Offline Only)")

        SettingsChipSelector(
            title = "Recognition Engine",
            subtitle = prefs.speechEngine.description,
            options = SpeechEnginePreference.entries,
            selected = prefs.speechEngine,
            labelOf = { it.label },
            onSelect = { opt -> scope.launch { onUpdatePrefs { it.copy(speechEngine = opt) } } }
        )

        SettingsChipSelector(
            title = "English Locale",
            subtitle = "Only verified supported English variants are exposed",
            options = listOf("en-US", "en-GB", "en-IN"),
            selected = prefs.speechLocaleTag,
            labelOf = { it },
            onSelect = { tag -> scope.launch { onUpdatePrefs { it.copy(speechLocaleTag = tag) } } }
        )

        // Offline model status block
        Surface(
            shape = LeoControlShape,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                val voskReady = speechCoordinator.voskModelManager.isBundledInAssets()
                val voskDisk = DiagnosticsCollector.formatMb(speechCoordinator.voskModelManager.diskUsageBytes())
                Text(
                    text = "Vosk Offline Model: ${if (voskReady) "Bundled (Apache 2.0, unpacked $voskDisk)" else "Missing"}",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.height(4.dp))
                val androidOnDeviceStr = when {
                    !speechCoordinator.isAndroidOnDeviceAvailable() -> "Unavailable on this ROM"
                    androidInstalledLocales.any { it.equals(prefs.speechLocaleTag, ignoreCase = true) } ->
                        "Installed (${prefs.speechLocaleTag})"
                    androidPendingLocales.isNotEmpty() ->
                        "Downloadable offline pack available"
                    else -> "Supported (check device speech engine)"
                }
                Text(
                    text = "Android On-Device (${prefs.speechLocaleTag}): $androidOnDeviceStr",
                    style = MaterialTheme.typography.bodyMedium
                )
                if (speechCoordinator.isAndroidOnDeviceAvailable()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = {
                            val (_, msg) = speechCoordinator.triggerAndroidModelDownload(prefs.speechLocaleTag)
                            modelDownloadMsg = msg
                        },
                        shape = LeoControlShape,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Text("Download System Offline Pack")
                    }
                }
                modelDownloadMsg?.let {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        SettingsSliderRow(
            title = "Listening Timeout",
            valueLabel = "${prefs.listeningTimeoutSec}s",
            value = prefs.listeningTimeoutSec.toFloat(),
            valueRange = 3f..20f,
            onValueChange = { v -> scope.launch { onUpdatePrefs { it.copy(listeningTimeoutSec = v.toInt()) } } }
        )
        SettingsSwitchRow(
            title = "Show Partial Transcription",
            subtitle = "Stream words as you speak locally",
            checked = prefs.showPartialTranscription,
            onCheckedChange = { c -> scope.launch { onUpdatePrefs { it.copy(showPartialTranscription = c) } } }
        )

        // Live Mic & Offline Recognition Test
        Surface(
            shape = LeoControlShape,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text("Microphone & Offline Recognition Test", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(6.dp))
                val isTestListening = listenState is SpeechListenState.Listening || listenState is SpeechListenState.InitializingModel
                val level = (listenState as? SpeechListenState.Listening)?.audioLevel ?: 0.08f
                LeoListeningIndicator(
                    isListening = isTestListening,
                    isSpeaking = false,
                    audioLevel = level,
                    listeningStyle = prefs.listeningAnimStyle,
                    speakingStyle = prefs.speakingAnimStyle
                )
                Spacer(modifier = Modifier.height(6.dp))
                val statusMsg = when (val st = listenState) {
                    is SpeechListenState.Idle -> "Tap Test Offline Speech and speak a phrase."
                    is SpeechListenState.InitializingModel -> "Unpacking local offline model..."
                    is SpeechListenState.Listening -> st.partialText.ifBlank { "Listening offline..." }
                    is SpeechListenState.Completed -> "Recognized offline: \"${st.finalText}\""
                    is SpeechListenState.Error -> st.reason
                }
                Text(statusMsg, style = MaterialTheme.typography.bodyMedium)
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (isTestListening) {
                                speechCoordinator.stopListening()
                            } else if (permissionManager.isGranted(PermissionType.MICROPHONE)) {
                                runningOfflineTest = true
                                speechCoordinator.startListening(
                                    preferredEngine = prefs.speechEngine,
                                    localeTag = prefs.speechLocaleTag,
                                    timeoutSec = prefs.listeningTimeoutSec,
                                    showPartial = true
                                )
                            } else {
                                micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        shape = LeoControlShape
                    ) {
                        Text(if (isTestListening) "Stop Test" else "Test Offline Speech")
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        SettingsSectionTitle("Text-to-Speech Output")
        Text(ttsStatus, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

        SettingsChipSelector(
            title = "Voice Output Backend",
            subtitle = prefs.ttsBackend.description,
            options = TtsBackendPreference.entries,
            selected = prefs.ttsBackend,
            labelOf = { it.label },
            onSelect = { b -> scope.launch { onUpdatePrefs { it.copy(ttsBackend = b) } } }
        )

        if (prefs.ttsBackend == TtsBackendPreference.ANDROID_SYSTEM) {
            if (engines.isNotEmpty()) {
                SettingsChipSelector(
                    title = "Installed Android TTS Engine",
                    options = engines.map { it.packageName },
                    selected = prefs.ttsEnginePackage.ifBlank { engines.first().packageName },
                    labelOf = { pkg -> engines.firstOrNull { it.packageName == pkg }?.label ?: pkg },
                    onSelect = { pkg ->
                        scope.launch { onUpdatePrefs { it.copy(ttsEnginePackage = pkg, ttsVoiceName = "") } }
                        ttsManager.initialize(pkg)
                    }
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text("Available System Voices", style = MaterialTheme.typography.titleMedium)
            if (voices.isEmpty()) {
                Text(
                    text = "No voices reported by this TTS engine yet. Install or select a local Leo Piper pack below.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                voices.take(18).forEach { v ->
                    val selected = prefs.ttsVoiceName == v.name
                    val meta = buildString {
                        append(v.localeTag)
                        append(if (v.isOffline) " • Offline" else " • Online only")
                        if (v.genderLabel != null) append(" • ${v.genderLabel}")
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(LeoControlShape)
                            .clickable {
                                scope.launch { onUpdatePrefs { it.copy(ttsVoiceName = v.name) } }
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selected,
                            onClick = { scope.launch { onUpdatePrefs { it.copy(ttsVoiceName = v.name) } } }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(v.name, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = meta,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (v.isOffline) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                }
            }
        } else {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Local Leo Voice Packs (Piper VITS via sherpa-onnx)",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = "Downloaded once over HTTPS and executed 100% offline with zero generative AI.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            LocalVoicePackCatalog.packs.forEach { pack ->
                val state = packStates[pack.id] ?: VoicePackInstallState.NotInstalled
                val isSelected = prefs.localVoicePackId == pack.id
                Surface(
                    shape = LeoControlShape,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        1.dp,
                        if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                    ),
                    tonalElevation = 0.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(pack.displayName, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "${pack.genderLabel} • ${pack.localeTag} • ${pack.license} • ~${pack.downloadSizeMb} MB",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            when (state) {
                                is VoicePackInstallState.NotInstalled -> {
                                    OutlinedButton(
                                        onClick = {
                                            scope.launch { ttsManager.voicePackManager.downloadAndInstall(pack) }
                                        },
                                        shape = LeoControlShape,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                    ) { Text("Download") }
                                }
                                is VoicePackInstallState.Downloading -> {
                                    Text("${(state.progressFraction * 100).toInt()}%", style = MaterialTheme.typography.labelLarge)
                                }
                                is VoicePackInstallState.Installed -> {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        FilledTonalButton(
                                            onClick = {
                                                scope.launch {
                                                    onUpdatePrefs {
                                                        it.copy(
                                                            ttsBackend = TtsBackendPreference.LOCAL_PIPER_PACK,
                                                            localVoicePackId = pack.id
                                                        )
                                                    }
                                                }
                                            },
                                            shape = LeoControlShape
                                        ) { Text(if (isSelected) "Active" else "Use") }
                                        IconButton(onClick = {
                                            ttsManager.voicePackManager.deletePack(pack.id)
                                            if (isSelected) {
                                                scope.launch { onUpdatePrefs { it.copy(localVoicePackId = "") } }
                                            }
                                        }) {
                                            Icon(Icons.Rounded.Delete, contentDescription = "Delete pack")
                                        }
                                    }
                                }
                                is VoicePackInstallState.Error -> {
                                    OutlinedButton(
                                        onClick = {
                                            scope.launch { ttsManager.voicePackManager.downloadAndInstall(pack) }
                                        },
                                        shape = LeoControlShape,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                    ) { Text("Retry") }
                                }
                            }
                        }
                        if (state is VoicePackInstallState.Downloading) {
                            Spacer(modifier = Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { state.progressFraction },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(state.statusLabel, style = MaterialTheme.typography.labelSmall)
                        } else if (state is VoicePackInstallState.Error) {
                            Text(state.message, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }

        SettingsSliderRow(
            title = "Voice Pitch",
            valueLabel = String.format(Locale.US, "%.2fx", prefs.ttsPitch),
            value = prefs.ttsPitch,
            valueRange = 0.6f..1.6f,
            onValueChange = { v -> scope.launch { onUpdatePrefs { it.copy(ttsPitch = v) } } }
        )
        SettingsSliderRow(
            title = "Speaking Speed",
            valueLabel = String.format(Locale.US, "%.2fx", prefs.ttsSpeed),
            value = prefs.ttsSpeed,
            valueRange = 0.6f..1.8f,
            onValueChange = { v -> scope.launch { onUpdatePrefs { it.copy(ttsSpeed = v) } } }
        )
        SettingsSliderRow(
            title = "Speech Volume",
            valueLabel = "${(prefs.ttsVolume * 100).toInt()}%",
            value = prefs.ttsVolume,
            valueRange = 0.1f..1.0f,
            onValueChange = { v -> scope.launch { onUpdatePrefs { it.copy(ttsVolume = v) } } }
        )
        SettingsSwitchRow(
            title = "Pronunciation Cleanup",
            subtitle = "Expand units and abbreviations (e.g., km/h -> kilometers per hour)",
            checked = prefs.normalizePronunciation,
            onCheckedChange = { c -> scope.launch { onUpdatePrefs { it.copy(normalizePronunciation = c) } } }
        )

        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = {
                    ttsManager.speak(
                        "Hello, I am ${prefs.assistantDisplayName}. Voice output is running with your selected settings.",
                        prefs
                    )
                },
                shape = LeoControlShape,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Preview Voice")
            }
            OutlinedButton(
                onClick = { scope.launch { onRestoreVoiceDefaults() } },
                shape = LeoControlShape,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.weight(1f)
            ) {
                Text("Restore Defaults")
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
fun ActivationSettingsScreen(
    prefs: LeoPreferences,
    onUpdatePrefs: suspend ((LeoPreferences) -> LeoPreferences) -> Unit,
    permissionManager: LeoPermissionManager
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val metrics = LocalLeoMetrics.current
    val scope = rememberCoroutineScope()
    val roleHelper = remember { RoleAssistantHelper(context) }
    var isDefaultAssistant by remember { mutableStateOf(roleHelper.isDefaultAssistant()) }
    var batteryUnrestricted by remember { mutableStateOf(permissionManager.isBatteryOptimizationIgnored()) }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isDefaultAssistant = roleHelper.isDefaultAssistant()
                batteryUnrestricted = permissionManager.isBatteryOptimizationIgnored()
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    val wakeStatus by WakeWordMonitorService.status.collectAsStateWithLifecycle()
    var showWakeWarningDialog by remember { mutableStateOf(false) }

    val roleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        isDefaultAssistant = roleHelper.isDefaultAssistant()
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            scope.launch {
                onUpdatePrefs { it.copy(wakeWordEnabled = true) }
                WakeWordMonitorService.start(context)
            }
        }
    }

    if (showWakeWarningDialog) {
        AlertDialog(
            onDismissRequest = { showWakeWarningDialog = false },
            title = { Text("Enable \"Hey Leo\" Wake Word?") },
            text = {
                Text(
                    "Listens offline only for \"Hey Leo\" — zero audio saved or uploaded."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showWakeWarningDialog = false
                    if (permissionManager.isGranted(PermissionType.MICROPHONE)) {
                        scope.launch {
                            onUpdatePrefs { it.copy(wakeWordEnabled = true) }
                            WakeWordMonitorService.start(context)
                        }
                    } else {
                        micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }) { Text("Enable") }
            },
            dismissButton = {
                TextButton(onClick = { showWakeWarningDialog = false }) { Text("Cancel") }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = metrics.horizontalPadding, vertical = 12.dp)
    ) {
        SettingsSectionTitle("System Assistant Integration")
        Surface(
            shape = LeoControlShape,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = if (isDefaultAssistant) "Leo is currently your Default Digital Assistant" else "Leo is not the system default assistant",
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Recommended: grant Android's Assistant Role to summon Leo from anywhere and capture Search Screen directly without Accessibility prompts or sideload restrictions.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val intent = roleHelper.createRequestAssistantRoleIntent()
                            if (intent != null) {
                                roleLauncher.launch(intent)
                            } else {
                                context.startActivity(roleHelper.createVoiceInputSettingsIntent())
                            }
                        },
                        shape = LeoControlShape
                    ) {
                        Text(if (isDefaultAssistant) "Manage Default Assistant" else "Set as Default Assistant")
                    }
                    OutlinedButton(
                        onClick = {
                            context.startActivity(Intent(context, AssistantSheetActivity::class.java).apply {
                                action = AssistantSheetActivity.ACTION_SUMMON
                            })
                        },
                        shape = LeoControlShape,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Text("Test Activation")
                    }
                }
            }
        }

        SettingsSectionTitle("Local Wake Word (Opt-In)")
        SettingsSwitchRow(
            title = "\"Hey Leo\" Wake Word",
            subtitle = "Detects only \"Hey Leo\" • $wakeStatus",
            checked = prefs.wakeWordEnabled,
            onCheckedChange = { enable ->
                if (enable) {
                    showWakeWarningDialog = true
                } else {
                    scope.launch { onUpdatePrefs { it.copy(wakeWordEnabled = false) } }
                    WakeWordMonitorService.stop(context)
                }
            }
        )
        SettingsSwitchRow(
            title = "Pause Mic When Screen Off",
            subtitle = "Turns mic off while phone is locked",
            checked = prefs.wakeWordPauseScreenOff,
            onCheckedChange = { c -> scope.launch { onUpdatePrefs { it.copy(wakeWordPauseScreenOff = c) } } }
        )
        SettingsSwitchRow(
            title = "Listen After \"Hey Leo\" Wakes",
            subtitle = "Off = wakes cleanly without keeping mic open",
            checked = prefs.listenAfterWakeWord,
            onCheckedChange = { c -> scope.launch { onUpdatePrefs { it.copy(listenAfterWakeWord = c) } } }
        )

        SettingsSectionTitle("Background Reliability & Supported Activation")
        Text(
            text = if (batteryUnrestricted) {
                "Background battery mode: Unrestricted (ready for multi-hour wake word & reminders)."
            } else {
                "Background battery mode: Optimized (grant Unrestricted battery access so Android won't pause wake word or reminders after long screen-off periods)."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = if (batteryUnrestricted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "• App icon & long-press Home shortcut (Ask Leo / Scan Text)\n" +
                "• Quick Settings Tile (add \"Ask Leo\" from your status bar tiles)\n" +
                "• Optional Movable Floating Shortcut (Settings -> Floating Window)\n" +
                "• Android Default Digital Assistant role\n\n" +
                "XOS / Android 14 note: Phone Master / OEM savers may pause foreground wake-word or floating services unless battery optimization is set to Unrestricted.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedButton(
            onClick = {
                runCatching { context.startActivity(permissionManager.createBatteryOptimizationSettingsIntent()) }
            },
            shape = LeoControlShape,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Text("Open Battery Optimization Settings")
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
fun SearchAndBrowserSettingsScreen(
    prefs: LeoPreferences,
    onUpdatePrefs: suspend ((LeoPreferences) -> LeoPreferences) -> Unit,
    browserDiscovery: BrowserDiscovery,
    searchExecutor: SearchAndWeatherExecutor
) {
    val metrics = LocalLeoMetrics.current
    val scope = rememberCoroutineScope()
    val installedBrowsers = remember { browserDiscovery.getInstalledBrowsers() }
    var customUrlInput by remember(prefs.customSearchUrl) { mutableStateOf(prefs.customSearchUrl) }
    var lensCheckResult by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = metrics.horizontalPadding, vertical = 12.dp)
    ) {
        SettingsSectionTitle("Search Provider")
        SettingsChipSelector(
            title = "Default Search Engine",
            options = SearchProviderOption.entries,
            selected = prefs.searchProvider,
            labelOf = { it.label },
            onSelect = { opt -> scope.launch { onUpdatePrefs { it.copy(searchProvider = opt) } } }
        )

        if (prefs.searchProvider == SearchProviderOption.CUSTOM) {
            OutlinedTextField(
                value = customUrlInput,
                onValueChange = { customUrlInput = it },
                label = { Text("Custom URL Template (use {query})") },
                singleLine = true,
                shape = LeoControlShape,
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
            )
            OutlinedButton(
                onClick = {
                    scope.launch { onUpdatePrefs { it.copy(customSearchUrl = customUrlInput.trim()) } }
                },
                shape = LeoControlShape,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Text("Save Custom Search URL")
            }
        }

        SettingsSectionTitle("Preferred Browser")
        Text(
            text = "Only browsers currently installed on this device are shown. Selecting Tor Browser opens links in Tor Browser, but does not route other apps or system commands through Tor.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))

        val browserOptions = buildList {
            add("" to "System Default Browser")
            add(BrowserDiscovery.CHOOSER_SENTINEL to "Always Ask (Android Chooser)")
            installedBrowsers.forEach { add(it.packageName to it.label) }
        }
        browserOptions.forEach { (pkg, label) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(LeoControlShape)
                    .clickable {
                        scope.launch { onUpdatePrefs { it.copy(preferredBrowserPackage = pkg) } }
                    }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = prefs.preferredBrowserPackage == pkg,
                    onClick = { scope.launch { onUpdatePrefs { it.copy(preferredBrowserPackage = pkg) } } }
                )
                Column {
                    Text(label, style = MaterialTheme.typography.bodyLarge)
                    if (pkg.isNotBlank() && pkg != BrowserDiscovery.CHOOSER_SENTINEL) {
                        Text(pkg, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        SettingsSectionTitle("Live Search & Instant Cards")
        SettingsSwitchRow(
            title = "Live Suggestions & Answer Cards",
            subtitle = "Instant Wikipedia / DuckDuckGo facts & search autocomplete",
            checked = prefs.liveWebSuggestionsEnabled,
            onCheckedChange = { c -> scope.launch { onUpdatePrefs { it.copy(liveWebSuggestionsEnabled = c) } } }
        )

        SettingsSectionTitle("Google Lens & Offline OCR Fallback")
        SettingsSwitchRow(
            title = "Fallback to Leo Camera OCR",
            subtitle = "Automatically launch Leo's offline OCR if Google Lens cannot be opened directly",
            checked = prefs.fallbackToOcrWhenLensUnavailable,
            onCheckedChange = { c -> scope.launch { onUpdatePrefs { it.copy(fallbackToOcrWhenLensUnavailable = c) } } }
        )
        OutlinedButton(
            onClick = {
                lensCheckResult = if (searchExecutor.canLaunchExternalLens()) {
                    "Standalone Google Lens launcher is installed and available."
                } else {
                    "Standalone Google Lens package is unavailable on this Android 14 device; Leo OCR fallback will handle \"Open Google Lens\"."
                }
            },
            shape = LeoControlShape,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Text("Check Google Lens Availability")
        }
        lensCheckResult?.let {
            Spacer(modifier = Modifier.height(6.dp))
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
fun CommandsAndShortcutsSettingsScreen(
    prefs: LeoPreferences,
    commands: List<CommandDefinition>,
    onUpdatePrefs: suspend ((LeoPreferences) -> LeoPreferences) -> Unit
) {
    val metrics = LocalLeoMetrics.current
    val scope = rememberCoroutineScope()
    var aliasFrom by remember { mutableStateOf("") }
    var aliasTo by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = metrics.horizontalPadding, vertical = 12.dp)
    ) {
        SettingsChipSelector(
            title = "Default Confirmation Behavior",
            options = ConfirmationMode.entries,
            selected = prefs.confirmationMode,
            labelOf = { it.label },
            onSelect = { m -> scope.launch { onUpdatePrefs { it.copy(confirmationMode = m) } } }
        )

        SettingsSectionTitle("Custom Command Aliases")
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = aliasFrom,
                onValueChange = { aliasFrom = it },
                placeholder = { Text("Phrase (e.g., light)") },
                singleLine = true,
                shape = LeoControlShape,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = aliasTo,
                onValueChange = { aliasTo = it },
                placeholder = { Text("Runs (e.g., lumos)") },
                singleLine = true,
                shape = LeoControlShape,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Button(
            onClick = {
                val cleanFrom = aliasFrom.trim()
                val cleanTo = aliasTo.trim()
                if (cleanFrom.isNotBlank() && cleanTo.isNotBlank()) {
                    scope.launch {
                        onUpdatePrefs { cur ->
                            val next = cur.customAliases.filterNot { it.alias.equals(cleanFrom, true) } +
                                CustomAliasEntry(cleanFrom, cleanTo)
                            cur.copy(customAliases = next)
                        }
                    }
                    aliasFrom = ""
                    aliasTo = ""
                }
            },
            shape = LeoControlShape,
            enabled = aliasFrom.isNotBlank() && aliasTo.isNotBlank()
        ) {
            Text("Add Custom Alias")
        }

        prefs.customAliases.forEach { entry ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("\"${entry.alias}\" -> \"${entry.targetPhrase}\"", style = MaterialTheme.typography.bodyMedium)
                IconButton(onClick = {
                    scope.launch {
                        onUpdatePrefs { cur -> cur.copy(customAliases = cur.customAliases - entry) }
                    }
                }) {
                    Icon(Icons.Rounded.Delete, contentDescription = "Remove alias")
                }
            }
        }

        SettingsSectionTitle("Supported Commands (Enable / Disable)")
        commands.forEach { def ->
            val enabled = def.id !in prefs.disabledCommandIds
            SettingsSwitchRow(
                title = def.displayName,
                subtitle = if (def.supportsDisable) def.description else "${def.description} (Core safety control — always active)",
                checked = enabled,
                enabled = def.supportsDisable,
                onCheckedChange = { shouldEnable ->
                    scope.launch {
                        onUpdatePrefs { cur ->
                            val next = if (shouldEnable) cur.disabledCommandIds - def.id else cur.disabledCommandIds + def.id
                            cur.copy(disabledCommandIds = next)
                        }
                    }
                }
            )
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PrivacyAndPermissionsSettingsScreen(
    permissionManager: LeoPermissionManager
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val metrics = LocalLeoMetrics.current
    var statuses by remember { mutableStateOf(permissionManager.getAllStatuses()) }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                statuses = permissionManager.getAllStatuses()
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val runtimePermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        statuses = permissionManager.getAllStatuses()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = metrics.horizontalPadding, vertical = 12.dp)
    ) {
        Text(
            text = "Leo never requests permissions on install, never persists transcripts, and never uploads audio or OCR images.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedButton(
            onClick = { statuses = permissionManager.getAllStatuses() },
            shape = LeoControlShape,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Text("Refresh Permission Status")
        }
        Spacer(modifier = Modifier.height(10.dp))

        statuses.forEach { status ->
            val mayHitRestrictedDialog = !status.isGranted && (
                status.type == PermissionType.SCREEN_SEARCH_ACCESSIBILITY ||
                    status.type == PermissionType.NOTIFICATION_LISTENER
                )
            Surface(
                shape = LeoControlShape,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                tonalElevation = 0.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 5.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(status.type.title, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = if (status.isGranted) "Granted" else "Not Granted",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (status.isGranted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(status.type.purpose, style = MaterialTheme.typography.bodyMedium)
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Used by: ${status.type.dependentFeatures}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (mayHitRestrictedDialog) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Sideloaded APK showing 'Restricted setting'? Open App Info -> 3-dot menu -> Allow restricted settings first.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (!status.isGranted && status.type.runtimePermission != null) {
                            FilledTonalButton(
                                onClick = {
                                    runtimePermLauncher.launch(status.type.runtimePermission)
                                },
                                shape = LeoControlShape
                            ) {
                                Text("Grant")
                            }
                        }
                        if (mayHitRestrictedDialog) {
                            OutlinedButton(
                                onClick = {
                                    runCatching { context.startActivity(permissionManager.createAppInfoIntent()) }
                                },
                                shape = LeoControlShape,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Text("1. App Info (Allow restricted)")
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                runCatching { context.startActivity(permissionManager.createSettingsIntent(status.type)) }
                            },
                            shape = LeoControlShape,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Text(
                                when {
                                    status.isGranted -> "Manage in Settings"
                                    mayHitRestrictedDialog -> "2. Open System Setting"
                                    else -> "Open System Setting"
                                }
                            )
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}
