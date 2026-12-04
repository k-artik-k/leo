package app.leo.assistant.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.leo.assistant.assistant.session.AssistantUiState
import app.leo.assistant.commands.applications.InstalledAppResolver
import app.leo.assistant.commands.productivity.StopwatchManager
import app.leo.assistant.commands.productivity.StopwatchState
import app.leo.assistant.commands.search.LiveSearchEngine
import app.leo.assistant.commands.search.LiveSuggestionItem
import app.leo.assistant.core.command.CommandAction
import app.leo.assistant.permissions.PermissionType
import app.leo.assistant.storage.LeoPreferences
import app.leo.assistant.storage.ReminderRecord
import app.leo.assistant.ui.components.ClassicAssistantMessageRow
import app.leo.assistant.ui.components.GoogleAssistantBottomDock
import app.leo.assistant.ui.components.LeoBrandMark
import app.leo.assistant.ui.components.LeoClassicPalette
import app.leo.assistant.ui.components.LeoFeedbackHelper
import app.leo.assistant.ui.components.QuickCommandPill
import app.leo.assistant.ui.theme.LocalLeoMetrics
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Legacy Google Assistant Snapshot & Conversation Home:
 * - Centered 4-orb Assistant identity + clean navigation icons
 * - Instant embedded "Ask or search" pill with Live Search autocomplete & local tools
 * - Google Assistant Snapshot cards ("Hi, how can I help?", Quick Actions, Try Asking, Reminders)
 * - Inline classic Assistant conversation bubbles + shared 4-color bottom dock
 */
@Composable
fun HomeScreen(
    prefs: LeoPreferences,
    uiState: AssistantUiState,
    stopwatchState: StopwatchState,
    reminders: List<ReminderRecord>,
    learnedShortcuts: List<Pair<String, String>>,
    isTorchOn: Boolean = false,
    liveSearchEngine: LiveSearchEngine? = null,
    appResolver: InstalledAppResolver? = null,
    onMicClick: () -> Unit,
    onSubmitCommand: (String) -> Unit,
    onClarificationReply: (String) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    onActionClick: (Long, CommandAction) -> Unit,
    onRequestPermissions: (List<PermissionType>, String?) -> Unit,
    onClearSession: () -> Unit,
    onSummonSheet: () -> Unit,
    onSearchScreen: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenExplore: () -> Unit = onOpenSearch,
    onOpenOcr: () -> Unit,
    onOpenTraining: () -> Unit,
    onOpenSettings: () -> Unit,
    onCancelReminder: (Int) -> Unit,
    onStopwatchAction: (String) -> Unit,
    onEmblemMultiTapUnlocked: () -> Unit,
    onDownloadSpeechPack: () -> Unit
) {
    val metrics = LocalLeoMetrics.current
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    var showBottomTypeBar by remember { mutableStateOf(false) }
    var queryInput by remember { mutableStateOf("") }
    var dockInput by remember { mutableStateOf("") }
    var emblemTapCount by remember { mutableIntStateOf(0) }
    var lastTapMs by remember { mutableLongStateOf(0L) }
    val listState = rememberLazyListState()

    BackHandler(enabled = queryInput.isNotBlank() || showBottomTypeBar || uiState.messages.isNotEmpty()) {
        when {
            queryInput.isNotBlank() -> queryInput = ""
            showBottomTypeBar -> showBottomTypeBar = false
            uiState.messages.isNotEmpty() -> onClearSession()
        }
    }

    var liveLocal by remember { mutableStateOf<List<LiveSuggestionItem>>(emptyList()) }
    var liveWeb by remember { mutableStateOf<List<LiveSuggestionItem.WebSuggestion>>(emptyList()) }

    LaunchedEffect(queryInput) {
        val q = queryInput.trim()
        if (q.isEmpty()) {
            liveLocal = emptyList()
            liveWeb = emptyList()
            return@LaunchedEffect
        }
        liveLocal = liveSearchEngine?.localLiveSuggestions(q).orEmpty()
        if (prefs.liveWebSuggestionsEnabled && q.length >= 2 && liveSearchEngine != null) {
            delay(200L)
            if (queryInput.trim() == q) {
                liveWeb = liveSearchEngine.fetchWebAutocomplete(q)
            }
        } else {
            liveWeb = emptyList()
        }
    }

    var stopwatchDisplayMs by remember { mutableLongStateOf(stopwatchState.currentElapsedMs()) }
    LaunchedEffect(stopwatchState) {
        stopwatchDisplayMs = stopwatchState.currentElapsedMs()
        while (stopwatchState.isRunning) {
            delay(100L)
            stopwatchDisplayMs = stopwatchState.currentElapsedMs()
        }
    }

    LaunchedEffect(uiState.messages.size) {
        if (uiState.messages.isNotEmpty()) {
            listState.animateScrollToItem(uiState.messages.lastIndex)
        }
    }

    val classicTryPrompts = remember(learnedShortcuts) {
        val core = listOf(
            "Tell me a riddle" to "Tell me a riddle",
            "Flip a coin" to "Flip a coin",
            "Roll a dice" to "Roll a dice",
            "Fun fact" to "Tell me a fun fact",
            "Tell me a joke" to "Tell me a joke",
            "25% of 840" to "What's 25% of 840",
            "Rock Paper Scissors" to "rock paper scissors",
            "Help" to "what can you do"
        )
        (learnedShortcuts + core).distinctBy { it.second.lowercase() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 6.dp, bottom = 10.dp)
    ) {
        // Classic Google Assistant top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onOpenExplore) {
                    Icon(Icons.Rounded.Explore, contentDescription = "Explore commands")
                }
                IconButton(onClick = onSummonSheet) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Assistant sheet")
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .clickable {
                        val now = System.currentTimeMillis()
                        if (now - lastTapMs > 1800L) emblemTapCount = 0
                        lastTapMs = now
                        emblemTapCount++
                        if (emblemTapCount >= 5) {
                            emblemTapCount = 0
                            LeoFeedbackHelper.performHaptic(context, prefs.hapticFeedbackEnabled, heavy = true)
                            onEmblemMultiTapUnlocked()
                        }
                    }
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                LeoBrandMark(size = 24.dp)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = prefs.assistantDisplayName,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Medium
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (uiState.messages.isNotEmpty()) {
                    IconButton(onClick = onClearSession) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = "New chat")
                    }
                } else {
                    IconButton(onClick = onOpenTraining) {
                        Icon(Icons.Rounded.GraphicEq, contentDescription = "Voice training")
                    }
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Rounded.Settings, contentDescription = "Settings")
                }
            }
        }

        // Embedded Classic Search / Ask pill with live local + Google autocomplete results
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = metrics.horizontalPadding, vertical = 6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = queryInput,
                    onValueChange = { queryInput = it },
                    placeholder = { Text("Ask ${prefs.assistantDisplayName}...") },
                    leadingIcon = {
                        Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    },
                    trailingIcon = {
                        if (queryInput.isNotBlank()) {
                            IconButton(onClick = { queryInput = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear")
                            }
                        } else {
                            IconButton(onClick = onOpenSearch) {
                                Icon(Icons.Rounded.OpenInBrowser, contentDescription = "Full search & OCR")
                            }
                        }
                    },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (queryInput.isNotBlank()) {
                                val text = queryInput.trim()
                                queryInput = ""
                                onSubmitCommand(text)
                            }
                        }
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Main center stage: Live Search Suggestions -> Active Conversation -> Snapshot Home
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (queryInput.isNotBlank()) {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = metrics.horizontalPadding, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(liveLocal) { item ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    when (item) {
                                        is LiveSuggestionItem.InstantCalc -> {
                                            keyboardController?.hide()
                                            onSubmitCommand(queryInput.trim())
                                            queryInput = ""
                                        }
                                        is LiveSuggestionItem.AppShortcut -> {
                                            keyboardController?.hide()
                                            appResolver?.launchApp(item.app)
                                            queryInput = ""
                                        }
                                        is LiveSuggestionItem.ActionSuggestion -> {
                                            keyboardController?.hide()
                                            queryInput = ""
                                            onSubmitCommand(item.commandPhrase)
                                        }
                                        is LiveSuggestionItem.WebSuggestion -> {
                                            keyboardController?.hide()
                                            queryInput = ""
                                            onSubmitCommand("Search ${item.label}")
                                        }
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val icon = when (item) {
                                    is LiveSuggestionItem.InstantCalc -> Icons.Rounded.Calculate
                                    is LiveSuggestionItem.AppShortcut -> Icons.Rounded.Apps
                                    is LiveSuggestionItem.ActionSuggestion -> Icons.Rounded.Bolt
                                    is LiveSuggestionItem.WebSuggestion -> Icons.Rounded.Search
                                }
                                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(item.label, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        item.subtitle,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    items(liveWeb) { webItem ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    keyboardController?.hide()
                                    queryInput = ""
                                    onSubmitCommand(webItem.label)
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(webItem.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }

                    item {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    keyboardController?.hide()
                                    val q = queryInput.trim()
                                    queryInput = ""
                                    onSubmitCommand("Search $q")
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    "Search Google for \"${queryInput.trim()}\"",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }
                }
            } else if (uiState.messages.isEmpty()) {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = metrics.horizontalPadding, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    // Clean greeting header
                    item {
                        Text(
                            text = "Hi, how can I help?",
                            style = MaterialTheme.typography.headlineLarge,
                            modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                        )
                    }

                    // Live Stopwatch Snapshot Card
                    if (stopwatchState.isRunning || stopwatchDisplayMs > 0L) {
                        item {
                            SnapshotCardSurface {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.Timer, contentDescription = null, tint = LeoClassicPalette.Blue)
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Text(
                                            text = StopwatchManager.formatMs(stopwatchDisplayMs),
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    Row {
                                        TextButton(onClick = { onStopwatchAction(if (stopwatchState.isRunning) "stop" else "start") }) {
                                            Text(if (stopwatchState.isRunning) "Pause" else "Resume")
                                        }
                                        TextButton(onClick = { onStopwatchAction("reset") }) { Text("Reset") }
                                    }
                                }
                            }
                        }
                    }

                    // Upcoming Reminders Snapshot Card
                    if (reminders.isNotEmpty()) {
                        item {
                            SnapshotCardSurface {
                                Text(
                                    text = "Up next",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                reminders.forEachIndexed { idx, rem ->
                                    if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    val whenStr = Instant.ofEpochMilli(rem.triggerAtEpochMs)
                                        .atZone(ZoneId.systemDefault())
                                        .format(DateTimeFormatter.ofPattern("EEE, h:mm a"))
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                            Icon(Icons.Rounded.Alarm, contentDescription = null, modifier = Modifier.size(18.dp), tint = LeoClassicPalette.Blue)
                                            Spacer(modifier = Modifier.width(10.dp))
                                            Column {
                                                Text(rem.title, style = MaterialTheme.typography.bodyLarge)
                                                Text(whenStr, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                        IconButton(onClick = { onCancelReminder(rem.id) }) {
                                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete reminder")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 2x2 Action Tiles
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                SnapshotQuickTile(
                                    title = "Search screen",
                                    icon = Icons.Rounded.Screenshot,
                                    badgeColor = LeoClassicPalette.Blue,
                                    onClick = onSearchScreen,
                                    modifier = Modifier.weight(1f)
                                )
                                SnapshotQuickTile(
                                    title = "Set alarm",
                                    icon = Icons.Rounded.Alarm,
                                    badgeColor = LeoClassicPalette.Yellow,
                                    onClick = { onSubmitCommand("Set an alarm for 7 AM") },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                SnapshotQuickTile(
                                    title = "Weather",
                                    icon = Icons.Rounded.WbSunny,
                                    badgeColor = LeoClassicPalette.Red,
                                    onClick = { onSubmitCommand("What's the weather today") },
                                    modifier = Modifier.weight(1f)
                                )
                                SnapshotQuickTile(
                                    title = if (isTorchOn) "Flashlight On" else "Flashlight",
                                    icon = Icons.Rounded.FlashlightOn,
                                    badgeColor = if (isTorchOn) LeoClassicPalette.Yellow else LeoClassicPalette.Green,
                                    highlighted = isTorchOn,
                                    onClick = { onSubmitCommand("Toggle flashlight") },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    // Quick prompt chips
                    item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(classicTryPrompts, key = { it.first }) { (label, phrase) ->
                                QuickCommandPill(label = label, onClick = { onSubmitCommand(phrase) })
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(horizontal = metrics.horizontalPadding, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(uiState.messages, key = { it.id }) { msg ->
                        ClassicAssistantMessageRow(
                            msg = msg,
                            onClarificationReply = onClarificationReply,
                            onConfirm = onConfirm,
                            onCancel = onCancel,
                            onActionClick = onActionClick,
                            onRequestPermissions = onRequestPermissions
                        )
                    }
                }
            }
        }

        // Live speech partial / error banner
        if (uiState.isListening && uiState.partialTranscript.isNotBlank() && prefs.showRecognizedSpeech) {
            Text(
                text = "\"${uiState.partialTranscript}\"",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = metrics.horizontalPadding, vertical = 4.dp)
            )
        }
        uiState.speechError?.let { err ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = metrics.horizontalPadding, vertical = 2.dp)
            ) {
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f)
                )
                if (uiState.needsSpeechModelDownload) {
                    TextButton(onClick = onDownloadSpeechPack) { Text("Download") }
                }
            }
        }

        AnimatedVisibility(visible = showBottomTypeBar) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = metrics.horizontalPadding, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = dockInput,
                    onValueChange = { dockInput = it },
                    placeholder = { Text("Ask ${prefs.assistantDisplayName}...") },
                    shape = RoundedCornerShape(24.dp),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (dockInput.isNotBlank()) {
                                onSubmitCommand(dockInput)
                                dockInput = ""
                            }
                        }
                    ),
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(6.dp))
                IconButton(
                    onClick = {
                        if (dockInput.isNotBlank()) {
                            onSubmitCommand(dockInput)
                            dockInput = ""
                        }
                    }
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send")
                }
            }
        }

        // Shared Classic Google Assistant bottom dock
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            shadowElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(28.dp))
        ) {
            GoogleAssistantBottomDock(
                isListening = uiState.isListening || uiState.isInitializingSpeech,
                isSpeaking = uiState.isSpeaking,
                audioLevel = uiState.audioLevel,
                listeningStyle = prefs.listeningAnimStyle,
                speakingStyle = prefs.speakingAnimStyle,
                showKeyboardActive = showBottomTypeBar,
                onToggleKeyboard = { showBottomTypeBar = !showBottomTypeBar },
                onMicClick = onMicClick,
                onOpenLens = onOpenOcr,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun SnapshotCardSurface(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            content()
        }
    }
}

@Composable
private fun SnapshotQuickTile(
    title: String,
    icon: ImageVector,
    badgeColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (highlighted) badgeColor.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surface,
        modifier = modifier
            .border(
                width = if (highlighted) 1.5.dp else 1.dp,
                color = if (highlighted) badgeColor else MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(18.dp)
            )
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(badgeColor.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = badgeColor, modifier = Modifier.size(18.dp))
            }
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
