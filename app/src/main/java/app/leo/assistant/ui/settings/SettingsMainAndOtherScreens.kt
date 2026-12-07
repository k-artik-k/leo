package app.leo.assistant.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.leo.assistant.diagnostics.DiagnosticsCollector
import app.leo.assistant.permissions.LeoPermissionManager
import app.leo.assistant.permissions.PermissionType
import app.leo.assistant.reminders.ReminderScheduler
import app.leo.assistant.storage.AccentColorOption
import app.leo.assistant.storage.AnimationIntensity
import app.leo.assistant.storage.ConfirmationMode
import app.leo.assistant.storage.LeoPreferences
import app.leo.assistant.storage.ListeningAnimStyle
import app.leo.assistant.storage.LockscreenVisibilityOption
import app.leo.assistant.storage.PreferredEdge
import app.leo.assistant.storage.ReminderNotificationStyle
import app.leo.assistant.storage.SpeakingAnimStyle
import app.leo.assistant.storage.StartScreen
import app.leo.assistant.storage.ThemeMode
import app.leo.assistant.storage.UiDensity
import app.leo.assistant.ui.components.LeoBrandMark
import app.leo.assistant.ui.components.LeoListeningIndicator
import app.leo.assistant.ui.floating.FloatingAssistantOverlayService
import app.leo.assistant.ui.theme.LeoControlShape
import app.leo.assistant.ui.theme.LocalLeoMetrics
import kotlinx.coroutines.launch

@Composable
fun SettingsRootScreen(
    prefs: LeoPreferences,
    selectedCategory: SettingsCategory?,
    onSelectCategory: (SettingsCategory?) -> Unit,
    onBackRoot: () -> Unit = {},
    onUpdatePrefs: suspend ((LeoPreferences) -> LeoPreferences) -> Unit,
    onResetPreferences: suspend () -> Unit,
    onResetFloatingDefaults: suspend () -> Unit,
    onRestoreVoiceDefaults: suspend () -> Unit,
    onClearEasterEggs: suspend () -> Unit,
    unlockedEggCount: Int,
    totalEggCount: Int,
    onUnlockZeroCloudEgg: () -> Unit,
    rootScrollState: ScrollState = rememberScrollState(),
    contentForCategory: @Composable (SettingsCategory) -> Unit
) {
    val metrics = LocalLeoMetrics.current
    var searchQuery by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = {
                if (selectedCategory != null) onSelectCategory(null) else onBackRoot()
            }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            Text(
                text = selectedCategory?.title ?: "Settings",
                style = MaterialTheme.typography.titleLarge
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        val motionMs = if (metrics.reducedMotion) 0 else 180
        AnimatedContent(
            targetState = selectedCategory,
            transitionSpec = {
                if (targetState != null) {
                    (slideInHorizontally(animationSpec = tween(motionMs)) { it / 5 } + fadeIn(tween(motionMs)))
                        .togetherWith(slideOutHorizontally(animationSpec = tween(motionMs)) { -it / 8 } + fadeOut(tween(motionMs)))
                } else {
                    (slideInHorizontally(animationSpec = tween(motionMs)) { -it / 5 } + fadeIn(tween(motionMs)))
                        .togetherWith(slideOutHorizontally(animationSpec = tween(motionMs)) { it / 8 } + fadeOut(tween(motionMs)))
                }
            },
            label = "settings_nav"
        ) { activeCat ->
            if (activeCat == null) {
                val q = searchQuery.trim().lowercase()
                val visibleCategories = SettingsCategory.entries.filter { it != SettingsCategory.EASTER_EGGS }
                val matches = remember(q) {
                    if (q.isEmpty()) visibleCategories
                    else visibleCategories.filter { cat ->
                        cat.title.lowercase().contains(q) ||
                            cat.subtitle.lowercase().contains(q) ||
                            cat.keywords.any { it.contains(q) }
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rootScrollState)
                        .padding(horizontal = metrics.horizontalPadding, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search settings") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        singleLine = true,
                        shape = LeoControlShape,
                        modifier = Modifier.fillMaxWidth()
                    )
                    matches.forEach { cat ->
                        SettingsCategoryRow(cat, onClick = { onSelectCategory(cat) })
                    }
                    if (matches.isEmpty()) {
                        Text(
                            text = "No settings categories match \"$searchQuery\".",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 12.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(20.dp))
                }
            } else {
                contentForCategory(activeCat)
            }
        }
    }
}

@Composable
fun GeneralSettingsScreen(
    prefs: LeoPreferences,
    onUpdatePrefs: suspend ((LeoPreferences) -> LeoPreferences) -> Unit,
    onResetPreferences: suspend () -> Unit,
    onClearEasterEggs: suspend () -> Unit
) {
    val metrics = LocalLeoMetrics.current
    val scope = rememberCoroutineScope()
    var nameDraft by remember(prefs.assistantDisplayName) { mutableStateOf(prefs.assistantDisplayName) }
    var showResetPrefsConfirm by remember { mutableStateOf(false) }
    var showClearEggsConfirm by remember { mutableStateOf(false) }

    if (showResetPrefsConfirm) {
        ConfirmDangerDialog(
            title = "Reset all preferences?",
            body = "This restores all General, Appearance, Voice, Floating Window, and Browser settings to defaults.",
            confirmLabel = "Reset",
            onConfirm = {
                showResetPrefsConfirm = false
                scope.launch { onResetPreferences() }
            },
            onDismiss = { showResetPrefsConfirm = false }
        )
    }

    if (showClearEggsConfirm) {
        ConfirmDangerDialog(
            title = "Clear Easter egg discoveries?",
            body = "This resets your unlocked Easter eggs collection back to zero.",
            confirmLabel = "Clear",
            onConfirm = {
                showClearEggsConfirm = false
                scope.launch { onClearEasterEggs() }
            },
            onDismiss = { showClearEggsConfirm = false }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = metrics.horizontalPadding, vertical = 12.dp)
    ) {
        SettingsSectionTitle("Identity & Startup")
        OutlinedTextField(
            value = nameDraft,
            onValueChange = { nameDraft = it },
            label = { Text("Assistant Display Name") },
            singleLine = true,
            shape = LeoControlShape,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(6.dp))
        OutlinedButton(
            onClick = {
                val clean = nameDraft.trim().take(24).ifBlank { "Leo" }
                scope.launch { onUpdatePrefs { it.copy(assistantDisplayName = clean) } }
            },
            shape = LeoControlShape,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) { Text("Save Name") }

        SettingsChipSelector(
            title = "Start Screen",
            options = StartScreen.entries,
            selected = prefs.startScreen,
            labelOf = { it.label },
            onSelect = { scr -> scope.launch { onUpdatePrefs { it.copy(startScreen = scr) } } }
        )

        SettingsSectionTitle("Assistant Behavior")
        SettingsSwitchRow(
            title = "Auto-Listen When Summoned",
            subtitle = "Start listening immediately when the floating sheet or system assistant opens",
            checked = prefs.autoListenOnSummon,
            onCheckedChange = { c -> scope.launch { onUpdatePrefs { it.copy(autoListenOnSummon = c) } } }
        )
        SettingsSwitchRow(
            title = "Auto-Dismiss After Response",
            subtitle = "Close floating panel when idle",
            checked = prefs.autoDismissAfterResponse,
            onCheckedChange = { c -> scope.launch { onUpdatePrefs { it.copy(autoDismissAfterResponse = c) } } }
        )
        if (prefs.autoDismissAfterResponse) {
            SettingsSliderRow(
                title = "Auto-Dismiss Delay",
                valueLabel = "${prefs.autoDismissDelaySec}s",
                value = prefs.autoDismissDelaySec.toFloat(),
                valueRange = 2f..20f,
                onValueChange = { v -> scope.launch { onUpdatePrefs { it.copy(autoDismissDelaySec = v.toInt()) } } }
            )
        }
        SettingsSwitchRow(
            title = "Show Recognized Speech",
            checked = prefs.showRecognizedSpeech,
            onCheckedChange = { c -> scope.launch { onUpdatePrefs { it.copy(showRecognizedSpeech = c) } } }
        )
        SettingsSwitchRow(
            title = "Show Response Text",
            checked = prefs.showResponseText,
            onCheckedChange = { c -> scope.launch { onUpdatePrefs { it.copy(showResponseText = c) } } }
        )
        SettingsSwitchRow(
            title = "Speak Responses Aloud",
            checked = prefs.speakResponsesAloud,
            onCheckedChange = { c -> scope.launch { onUpdatePrefs { it.copy(speakResponsesAloud = c) } } }
        )
        SettingsChipSelector(
            title = "Confirmation Policy",
            options = ConfirmationMode.entries,
            selected = prefs.confirmationMode,
            labelOf = { it.label },
            onSelect = { m -> scope.launch { onUpdatePrefs { it.copy(confirmationMode = m) } } }
        )

        SettingsSwitchRow(
            title = "Easter Eggs",
            checked = prefs.easterEggsEnabled,
            onCheckedChange = { c -> scope.launch { onUpdatePrefs { it.copy(easterEggsEnabled = c) } } }
        )

        SettingsSectionTitle("Reset & About")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = { showResetPrefsConfirm = true },
                shape = LeoControlShape,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) { Text("Reset Preferences") }
            OutlinedButton(
                onClick = { showClearEggsConfirm = true },
                shape = LeoControlShape,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) { Text("Clear Easter Eggs") }
        }
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = "Leo Assistant • Classic deterministic Android assistant. Zero generative AI, zero cloud NLP, zero analytics.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppearanceSettingsScreen(
    prefs: LeoPreferences,
    onUpdatePrefs: suspend ((LeoPreferences) -> LeoPreferences) -> Unit
) {
    val metrics = LocalLeoMetrics.current
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = metrics.horizontalPadding, vertical = 12.dp)
    ) {
        // Live appearance preview
        Surface(
            shape = LeoControlShape,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LeoBrandMark(size = 26.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Live Appearance Preview", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(modifier = Modifier.height(8.dp))
                LeoListeningIndicator(
                    isListening = true,
                    isSpeaking = false,
                    audioLevel = 0.65f,
                    listeningStyle = prefs.listeningAnimStyle,
                    speakingStyle = prefs.speakingAnimStyle
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Sample response typography (${prefs.uiDensity.label} density, ${prefs.themeMode.label}).",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        SettingsSectionTitle("Theme & Colors")
        SettingsChipSelector(
            title = "Theme Mode",
            options = ThemeMode.entries,
            selected = prefs.themeMode,
            labelOf = { it.label },
            onSelect = { m -> scope.launch { onUpdatePrefs { it.copy(themeMode = m) } } }
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SettingsSwitchRow(
                title = "Use Dynamic Wallpaper Colors",
                subtitle = "Follow Android Material You palette when available",
                checked = prefs.useDynamicColors,
                onCheckedChange = { c -> scope.launch { onUpdatePrefs { it.copy(useDynamicColors = c) } } }
            )
        }

        Text("Accent Color", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 6.dp))
        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AccentColorOption.entries.forEach { acc ->
                val selected = prefs.accentColor == acc && !prefs.useDynamicColors
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(LeoControlShape)
                        .background(Color(acc.primaryHex))
                        .border(
                            width = if (selected) 2.5.dp else 1.dp,
                            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
                            shape = LeoControlShape
                        )
                        .clickable {
                            scope.launch { onUpdatePrefs { it.copy(accentColor = acc, useDynamicColors = false) } }
                        }
                )
            }
        }

        SettingsSectionTitle("Typography & Density")
        SettingsSliderRow(
            title = "Text Scale",
            valueLabel = "${(prefs.fontScale * 100).toInt()}%",
            value = prefs.fontScale,
            valueRange = 0.85f..1.30f,
            onValueChange = { v -> scope.launch { onUpdatePrefs { it.copy(fontScale = v) } } }
        )
        SettingsChipSelector(
            title = "UI Density",
            options = UiDensity.entries,
            selected = prefs.uiDensity,
            labelOf = { it.label },
            onSelect = { d -> scope.launch { onUpdatePrefs { it.copy(uiDensity = d) } } }
        )

        SettingsSectionTitle("Motion, Voice Visuals & Feedback")
        SettingsChipSelector(
            title = "Animation Intensity",
            options = AnimationIntensity.entries,
            selected = prefs.animationIntensity,
            labelOf = { it.label },
            onSelect = { a -> scope.launch { onUpdatePrefs { it.copy(animationIntensity = a) } } }
        )
        SettingsSwitchRow(
            title = "Reduced Motion",
            checked = prefs.reducedMotion,
            onCheckedChange = { c -> scope.launch { onUpdatePrefs { it.copy(reducedMotion = c) } } }
        )
        SettingsChipSelector(
            title = "Listening Animation",
            options = ListeningAnimStyle.entries,
            selected = prefs.listeningAnimStyle,
            labelOf = { it.label },
            onSelect = { s -> scope.launch { onUpdatePrefs { it.copy(listeningAnimStyle = s) } } }
        )
        SettingsChipSelector(
            title = "Speaking Animation",
            options = SpeakingAnimStyle.entries,
            selected = prefs.speakingAnimStyle,
            labelOf = { it.label },
            onSelect = { s -> scope.launch { onUpdatePrefs { it.copy(speakingAnimStyle = s) } } }
        )
        SettingsSwitchRow(
            title = "Haptic Feedback",
            checked = prefs.hapticFeedbackEnabled,
            onCheckedChange = { c -> scope.launch { onUpdatePrefs { it.copy(hapticFeedbackEnabled = c) } } }
        )
        SettingsSwitchRow(
            title = "Sound Effects",
            checked = prefs.soundEffectsEnabled,
            onCheckedChange = { c -> scope.launch { onUpdatePrefs { it.copy(soundEffectsEnabled = c) } } }
        )
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
fun FloatingWindowSettingsScreen(
    prefs: LeoPreferences,
    onUpdatePrefs: suspend ((LeoPreferences) -> LeoPreferences) -> Unit,
    onResetFloatingDefaults: suspend () -> Unit,
    permissionManager: LeoPermissionManager
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val metrics = LocalLeoMetrics.current
    val scope = rememberCoroutineScope()
    var hasOverlay by remember { mutableStateOf(permissionManager.isGranted(PermissionType.OVERLAY)) }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasOverlay = permissionManager.isGranted(PermissionType.OVERLAY)
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = metrics.horizontalPadding, vertical = 12.dp)
    ) {
        Surface(
            shape = LeoControlShape,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = if (hasOverlay) "Overlay Permission: Granted" else "Overlay Permission: Not Granted",
                    style = MaterialTheme.typography.titleMedium,
                    color = if (hasOverlay) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
                )
                Text(
                    text = "Required only for the movable shortcut bubble and cross-app overlay panel. Leo stays fully usable via its bottom sheet without this permission.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedButton(
                    onClick = {
                        context.startActivity(permissionManager.createSettingsIntent(PermissionType.OVERLAY))
                    },
                    shape = LeoControlShape,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Text(if (hasOverlay) "Manage Overlay Access" else "Grant Display Over Other Apps")
                }
            }
        }

        SettingsSectionTitle("Floating Controls")
        SettingsSwitchRow(
            title = "Enable Floating Shortcut Bubble",
            subtitle = "Shows a movable Leo button over other apps",
            checked = prefs.floatingShortcutEnabled && hasOverlay,
            onCheckedChange = { enable ->
                if (enable && !hasOverlay) {
                    context.startActivity(permissionManager.createSettingsIntent(PermissionType.OVERLAY))
                } else {
                    scope.launch {
                        var updatedPrefs = prefs
                        onUpdatePrefs {
                            val next = it.copy(floatingShortcutEnabled = enable)
                            updatedPrefs = next
                            next
                        }
                        FloatingAssistantOverlayService.syncWithPreferences(context, updatedPrefs)
                    }
                }
            }
        )
        SettingsSwitchRow(
            title = "Use Overlay Panel Mode",
            subtitle = "Render the compact assistant over other apps when overlay permission is granted",
            checked = prefs.floatingPanelEnabled,
            onCheckedChange = { c -> scope.launch { onUpdatePrefs { it.copy(floatingPanelEnabled = c) } } }
        )

        SettingsSliderRow(
            title = "Shortcut Size",
            valueLabel = "${prefs.shortcutSizeDp} dp",
            value = prefs.shortcutSizeDp.toFloat(),
            valueRange = 44f..72f,
            onValueChange = { v -> scope.launch { onUpdatePrefs { it.copy(shortcutSizeDp = v.toInt()) } } }
        )
        SettingsSliderRow(
            title = "Shortcut Opacity",
            valueLabel = "${(prefs.shortcutOpacity * 100).toInt()}%",
            value = prefs.shortcutOpacity,
            valueRange = 0.35f..1.0f,
            onValueChange = { v -> scope.launch { onUpdatePrefs { it.copy(shortcutOpacity = v) } } }
        )
        SettingsChipSelector(
            title = "Preferred Edge",
            options = PreferredEdge.entries,
            selected = prefs.preferredEdge,
            labelOf = { it.label },
            onSelect = { e -> scope.launch { onUpdatePrefs { it.copy(preferredEdge = e) } } }
        )
        SettingsSwitchRow(
            title = "Snap Bubble to Screen Edges",
            checked = prefs.edgeSnappingEnabled,
            onCheckedChange = { c -> scope.launch { onUpdatePrefs { it.copy(edgeSnappingEnabled = c) } } }
        )
        SettingsSwitchRow(
            title = "Auto-Hide Bubble Inside Leo",
            checked = prefs.autoHideShortcutInApp,
            onCheckedChange = { c -> scope.launch { onUpdatePrefs { it.copy(autoHideShortcutInApp = c) } } }
        )

        SettingsSectionTitle("Panel Geometry & Gestures")
        SettingsSliderRow(
            title = "Panel Opacity",
            valueLabel = "${(prefs.floatingPanelAlpha * 100).toInt()}%",
            value = prefs.floatingPanelAlpha,
            valueRange = 0.75f..1.0f,
            onValueChange = { v -> scope.launch { onUpdatePrefs { it.copy(floatingPanelAlpha = v) } } }
        )
        SettingsSliderRow(
            title = "Panel Width",
            valueLabel = "${(prefs.floatingPanelSizeFraction * 100).toInt()}%",
            value = prefs.floatingPanelSizeFraction,
            valueRange = 0.78f..1.0f,
            onValueChange = { v -> scope.launch { onUpdatePrefs { it.copy(floatingPanelSizeFraction = v) } } }
        )
        SettingsSwitchRow(
            title = "Drag Up to Expand Fullscreen",
            checked = prefs.expandOnDrag,
            onCheckedChange = { c -> scope.launch { onUpdatePrefs { it.copy(expandOnDrag = c) } } }
        )
        SettingsSwitchRow(
            title = "Drag Down to Collapse",
            checked = prefs.collapseOnDrag,
            onCheckedChange = { c -> scope.launch { onUpdatePrefs { it.copy(collapseOnDrag = c) } } }
        )
        SettingsSwitchRow(
            title = "Keep Panel Visible During Actions",
            checked = prefs.keepPanelVisibleDuringOps,
            onCheckedChange = { c -> scope.launch { onUpdatePrefs { it.copy(keepPanelVisibleDuringOps = c) } } }
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedButton(
            onClick = { scope.launch { onResetFloatingDefaults() } },
            shape = LeoControlShape,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Text("Reset Floating Window Settings")
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
fun EasterEggsSettingsScreen(
    prefs: LeoPreferences,
    unlockedEggCount: Int,
    totalEggCount: Int,
    onUpdatePrefs: suspend ((LeoPreferences) -> LeoPreferences) -> Unit,
    onClearEasterEggs: suspend () -> Unit
) {
    val metrics = LocalLeoMetrics.current
    val scope = rememberCoroutineScope()
    var confirmClear by remember { mutableStateOf(false) }

    if (confirmClear) {
        ConfirmDangerDialog(
            title = "Reset Easter egg discoveries?",
            body = "All unlocked discoveries will lock again.",
            confirmLabel = "Reset",
            onConfirm = {
                confirmClear = false
                scope.launch { onClearEasterEggs() }
            },
            onDismiss = { confirmClear = false }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = metrics.horizontalPadding, vertical = 12.dp)
    ) {
        Text("Discovered: $unlockedEggCount / $totalEggCount", style = MaterialTheme.typography.titleMedium)
        Spacer(modifier = Modifier.height(8.dp))
        SettingsSwitchRow(
            title = "Enable Easter Eggs",
            subtitle = "Allow hidden phrase, time-window, and combo discoveries",
            checked = prefs.easterEggsEnabled,
            onCheckedChange = { c -> scope.launch { onUpdatePrefs { it.copy(easterEggsEnabled = c) } } }
        )
        SettingsSwitchRow(
            title = "Discovery Chime",
            checked = prefs.easterEggSoundEnabled,
            onCheckedChange = { c -> scope.launch { onUpdatePrefs { it.copy(easterEggSoundEnabled = c) } } }
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedButton(
            onClick = { confirmClear = true },
            shape = LeoControlShape,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Text("Reset Discovery Progress")
        }
    }
}

@Composable
fun NotificationsRemindersSettingsScreen(
    prefs: LeoPreferences,
    onUpdatePrefs: suspend ((LeoPreferences) -> LeoPreferences) -> Unit,
    reminderScheduler: ReminderScheduler,
    permissionManager: LeoPermissionManager
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val metrics = LocalLeoMetrics.current
    val scope = rememberCoroutineScope()
    var notifGranted by remember { mutableStateOf(permissionManager.isGranted(PermissionType.NOTIFICATIONS)) }
    var exactGranted by remember { mutableStateOf(reminderScheduler.canScheduleExact()) }
    var testNotice by remember { mutableStateOf<String?>(null) }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notifGranted = permissionManager.isGranted(PermissionType.NOTIFICATIONS)
                exactGranted = reminderScheduler.canScheduleExact()
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            reminderScheduler.showImmediateReminderNotification("Test reminder from Leo", prefs)
            testNotice = "Sent test reminder notification."
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = metrics.horizontalPadding, vertical = 12.dp)
    ) {
        Surface(
            shape = LeoControlShape,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text("Notifications: ${if (notifGranted) "Allowed" else "Not Granted"}", style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = "Exact Alarm Scheduling: ${if (exactGranted) "Enabled" else "Approximate fallback only"}",
                    style = MaterialTheme.typography.bodyMedium
                )
                if (!exactGranted) {
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = {
                            context.startActivity(permissionManager.createSettingsIntent(PermissionType.EXACT_ALARMS))
                        },
                        shape = LeoControlShape,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Text("Allow Exact Alarms")
                    }
                }
            }
        }

        SettingsChipSelector(
            title = "Reminder Notification Style",
            options = ReminderNotificationStyle.entries,
            selected = prefs.reminderStyle,
            labelOf = { it.label },
            onSelect = { st -> scope.launch { onUpdatePrefs { it.copy(reminderStyle = st) } } }
        )
        SettingsSwitchRow(
            title = "Reminder Sound",
            checked = prefs.reminderSoundEnabled,
            onCheckedChange = { c -> scope.launch { onUpdatePrefs { it.copy(reminderSoundEnabled = c) } } }
        )
        SettingsSwitchRow(
            title = "Reminder Vibration",
            checked = prefs.reminderVibrationEnabled,
            onCheckedChange = { c -> scope.launch { onUpdatePrefs { it.copy(reminderVibrationEnabled = c) } } }
        )
        SettingsChipSelector(
            title = "Lock Screen Visibility",
            options = LockscreenVisibilityOption.entries,
            selected = prefs.reminderLockscreenVisibility,
            labelOf = { it.label },
            onSelect = { v -> scope.launch { onUpdatePrefs { it.copy(reminderLockscreenVisibility = v) } } }
        )

        Spacer(modifier = Modifier.height(10.dp))
        Button(
            onClick = {
                if (notifGranted || PermissionType.NOTIFICATIONS.runtimePermission == null) {
                    reminderScheduler.showImmediateReminderNotification("Test reminder from Leo", prefs)
                    testNotice = "Sent test reminder notification."
                } else {
                    notifPermLauncher.launch(PermissionType.NOTIFICATIONS.runtimePermission)
                }
            },
            shape = LeoControlShape
        ) {
            Text("Send Test Reminder Notification")
        }
        testNotice?.let {
            Spacer(modifier = Modifier.height(6.dp))
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
fun PerformanceDiagnosticsSettingsScreen(
    prefs: LeoPreferences,
    diagnosticsCollector: DiagnosticsCollector,
    onUnlockZeroCloudEgg: () -> Unit
) {
    val context = LocalContext.current
    val metrics = LocalLeoMetrics.current
    var snapshot by remember(prefs) { mutableStateOf(diagnosticsCollector.collect(prefs)) }
    var actionMsg by remember { mutableStateOf<String?>(null) }
    var versionTaps by remember { mutableIntStateOf(0) }
    var lastTap by remember { mutableLongStateOf(0L) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = metrics.horizontalPadding, vertical = 12.dp)
    ) {
        Surface(
            shape = LeoControlShape,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Leo Version: ${snapshot.appVersion}",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.clickable {
                        val now = System.currentTimeMillis()
                        if (now - lastTap > 2000L) versionTaps = 0
                        lastTap = now
                        versionTaps++
                        if (versionTaps >= 7) {
                            versionTaps = 0
                            onUnlockZeroCloudEgg()
                            actionMsg = "Zero-Cloud Pledge discovery unlocked in Easter Eggs!"
                        }
                    }
                )
                Text("System: ${snapshot.androidVersion} (${snapshot.deviceModel})", style = MaterialTheme.typography.bodyMedium)
                Text("Active Speech Engine: ${snapshot.speechEngineLabel}", style = MaterialTheme.typography.bodyMedium)
                Text("Vosk Model: ${snapshot.voskStatus}", style = MaterialTheme.typography.bodyMedium)
                Text("Android On-Device ASR: ${snapshot.androidOnDeviceStatus}", style = MaterialTheme.typography.bodyMedium)
                Text("TTS Engine: ${snapshot.ttsStatus}", style = MaterialTheme.typography.bodyMedium)
                Text("OCR Engine: ${snapshot.ocrStatus}", style = MaterialTheme.typography.bodyMedium)
                Text("Flashlight: ${snapshot.torchHardwareStatus}", style = MaterialTheme.typography.bodyMedium)
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        Text("Local Storage Usage", style = MaterialTheme.typography.titleMedium)
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "• Vosk Speech Model (unpacked): ${DiagnosticsCollector.formatMb(snapshot.voskDiskBytes)}\n" +
                "• Local Piper Voice Packs: ${DiagnosticsCollector.formatMb(snapshot.voicePackDiskBytes)}\n" +
                "• Temporary Cache: ${DiagnosticsCollector.formatMb(snapshot.tempCacheBytes)}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = {
                    val freed = diagnosticsCollector.clearTempCaches()
                    snapshot = diagnosticsCollector.collect(prefs)
                    actionMsg = "Cleared ${DiagnosticsCollector.formatMb(freed)} of temporary cache."
                },
                shape = LeoControlShape,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Text("Clear Temp Cache")
            }
            Button(
                onClick = {
                    val report = diagnosticsCollector.exportScrubbedReport(snapshot)
                    val cm = context.getSystemService(ClipboardManager::class.java)
                    cm?.setPrimaryClip(ClipData.newPlainText("Leo Diagnostics", report))
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, report)
                    }
                    context.startActivity(Intent.createChooser(share, "Share Privacy-Scrubbed Diagnostics"))
                    actionMsg = "Copied & opened share sheet for privacy-scrubbed report."
                },
                shape = LeoControlShape
            ) {
                Text("Export Scrubbed Report")
            }
        }
        actionMsg?.let {
            Spacer(modifier = Modifier.height(8.dp))
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}
