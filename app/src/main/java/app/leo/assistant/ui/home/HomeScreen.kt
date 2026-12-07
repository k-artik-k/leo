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
import androidx.compose.ui.unit.sp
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
import app.leo.assistant.ui.components.LeoFeedbackHelper
import app.leo.assistant.ui.components.QuickCommandPill
import app.leo.assistant.ui.theme.LocalLeoMetrics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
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
        liveLocal = withContext(Dispatchers.Default) {
            liveSearchEngine?.localLiveSuggestions(q).orEmpty()
        }
        if (prefs.liveWebSuggestionsEnabled && liveSearchEngine != null && liveSearchEngine.shouldFetchWebSuggestions(q)) {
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

    val cardShape = RoundedCornerShape(metrics.cornerRadius)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Utilitarian top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(cardShape)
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
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                LeoBrandMark(size = 22.dp)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = prefs.assistantDisplayName,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onOpenExplore) {
                    Icon(Icons.Rounded.Explore, contentDescription = "Explore commands")
                }
                IconButton(onClick = onSummonSheet) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Assistant sheet")
                }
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
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Single-row structured command & search field
        OutlinedTextField(
            value = queryInput,
            onValueChange = { queryInput = it },
            placeholder = { Text("Ask ${prefs.assistantDisplayName} or search...") },
            leadingIcon = {
                Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
            shape = cardShape,
            singleLine = true,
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
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = metrics.horizontalPadding, vertical = 10.dp)
        )

        // Center stage: Live Suggestions -> Active Conversation -> Utility Home
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (queryInput.isNotBlank()) {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = metrics.horizontalPadding, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(liveLocal) { item ->
                        Surface(
                            shape = cardShape,
                            color = MaterialTheme.colorScheme.surface,
                            shadowElevation = 0.dp,
                            tonalElevation = 0.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, cardShape)
                                .clip(cardShape)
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
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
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
                            shape = cardShape,
                            color = MaterialTheme.colorScheme.surface,
                            shadowElevation = 0.dp,
                            tonalElevation = 0.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, cardShape)
                                .clip(cardShape)
                                .clickable {
                                    keyboardController?.hide()
                                    queryInput = ""
                                    onSubmitCommand(webItem.label)
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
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
                            shape = cardShape,
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shadowElevation = 0.dp,
                            tonalElevation = 0.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, MaterialTheme.colorScheme.outline, cardShape)
                                .clip(cardShape)
                                .clickable {
                                    keyboardController?.hide()
                                    val q = queryInput.trim()
                                    queryInput = ""
                                    onSubmitCommand("Search $q")
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    "Search Google for \"${queryInput.trim()}\"",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            } else if (uiState.messages.isEmpty()) {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = metrics.horizontalPadding, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    // Live Stopwatch Card
                    if (stopwatchState.isRunning || stopwatchDisplayMs > 0L) {
                        item {
                            SnapshotCardSurface(shape = cardShape) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.Timer, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Text(
                                            text = StopwatchManager.formatMs(stopwatchDisplayMs),
                                            style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    Row {
                                        TextButton(shape = cardShape, onClick = { onStopwatchAction(if (stopwatchState.isRunning) "stop" else "start") }) {
                                            Text(if (stopwatchState.isRunning) "Pause" else "Resume")
                                        }
                                        TextButton(shape = cardShape, onClick = { onStopwatchAction("reset") }) { Text("Reset") }
                                    }
                                }
                            }
                        }
                    }

                    // Upcoming Reminders Card
                    if (reminders.isNotEmpty()) {
                        item {
                            SnapshotCardSurface(shape = cardShape) {
                                Text(
                                    text = "UP NEXT",
                                    style = MaterialTheme.typography.labelSmall,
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
                                            Icon(Icons.Rounded.Alarm, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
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

                    // Clean 2x2 Utility Grid
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "QUICK ACTIONS",
                                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.8.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = buildString {
                                    append("Offline Ready")
                                    if (reminders.isNotEmpty()) append(" · ${reminders.size} upcoming")
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                SnapshotQuickTile(
                                    title = "Search screen",
                                    icon = Icons.Rounded.Screenshot,
                                    shape = cardShape,
                                    onClick = onSearchScreen,
                                    modifier = Modifier.weight(1f)
                                )
                                SnapshotQuickTile(
                                    title = "Set alarm",
                                    icon = Icons.Rounded.Alarm,
                                    shape = cardShape,
                                    onClick = { onSubmitCommand("Set an alarm for 7 AM") },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                SnapshotQuickTile(
                                    title = "Weather",
                                    icon = Icons.Rounded.WbSunny,
                                    shape = cardShape,
                                    onClick = { onSubmitCommand("What's the weather today") },
                                    modifier = Modifier.weight(1f)
                                )
                                SnapshotQuickTile(
                                    title = if (isTorchOn) "Flashlight On" else "Flashlight",
                                    icon = Icons.Rounded.FlashlightOn,
                                    shape = cardShape,
                                    highlighted = isTorchOn,
                                    onClick = { onSubmitCommand("Toggle flashlight") },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    // Quick prompt tags
                    item {
                        Text(
                            text = "COMMANDS",
                            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.8.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(6.dp))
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
                    contentPadding = PaddingValues(horizontal = metrics.horizontalPadding, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(uiState.messages, key = { it.id }) { msg ->
                        ClassicAssistantMessageRow(
                            msg = msg,
                            onClarificationReply = onClarificationReply,
                            onConfirm = onConfirm,
                            onCancel = onCancel,
                            onActionClick = onActionClick,
                            onRequestPermissions = onRequestPermissions,
                            modifier = Modifier.animateItem()
                        )
                    }
                }
            }
        }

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
                    TextButton(shape = cardShape, onClick = onDownloadSpeechPack) { Text("Download") }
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
                    placeholder = { Text("Command...") },
                    shape = cardShape,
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

        // Flat, anchored utility footer
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier.fillMaxWidth()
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
private fun SnapshotCardSurface(
    shape: RoundedCornerShape,
    content: @Composable () -> Unit
) {
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            content()
        }
    }
}

@Composable
private fun SnapshotQuickTile(
    title: String,
    icon: ImageVector,
    shape: RoundedCornerShape,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false
) {
    val borderColor = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    val containerColor = if (highlighted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
    val iconColor = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        shape = shape,
        color = containerColor,
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
        modifier = modifier
            .border(width = 1.dp, color = borderColor, shape = shape)
            .clip(shape)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = iconColor, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
