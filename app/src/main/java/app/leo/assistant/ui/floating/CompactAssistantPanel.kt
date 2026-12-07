package app.leo.assistant.ui.floating

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.leo.assistant.assistant.session.AssistantUiState
import app.leo.assistant.core.command.CommandAction
import app.leo.assistant.permissions.PermissionType
import app.leo.assistant.storage.LeoPreferences
import app.leo.assistant.ui.components.ClassicAssistantMessageRow
import app.leo.assistant.ui.components.GoogleAssistantBottomDock
import app.leo.assistant.ui.components.LeoBrandMark
import app.leo.assistant.ui.components.QuickCommandPill
import app.leo.assistant.ui.components.SearchScreenPill
import app.leo.assistant.ui.theme.LeoControlShape
import kotlin.math.abs

/**
 * Legacy Google Assistant compact bottom-sheet overlay.
 * Docks cleanly to the bottom edge with drag handle, horizontal suggestion strip,
 * rich answer cards, and the 4-color bottom dock.
 */
@Composable
fun CompactAssistantPanel(
    prefs: LeoPreferences,
    uiState: AssistantUiState,
    onMicToggle: () -> Unit,
    onSubmitText: (String) -> Unit,
    onClarificationReply: (String) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    onActionClick: (Long, CommandAction) -> Unit,
    onRequestPermissions: (List<PermissionType>, String?) -> Unit,
    onExpandToFullscreen: () -> Unit,
    onCollapseOrDismiss: () -> Unit,
    onSearchScreen: () -> Unit = {},
    onOpenLensOcr: () -> Unit = {},
    quickSuggestions: List<Pair<String, String>> = listOf(
        "Tell me a riddle" to "Tell me a riddle",
        "Flip a coin" to "Flip a coin",
        "Set alarm 7 AM" to "Set an alarm for 7 AM",
        "Weather" to "What's the weather today",
        "Tell me a joke" to "Tell me a joke"
    ),
    onRequestKeyboardFocus: (Boolean) -> Unit = {},
    onDownloadSpeechPack: () -> Unit = {},
    onUserInteraction: () -> Unit = {},
    onInputActiveChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showTextField by remember { mutableStateOf(false) }
    var textInput by remember { mutableStateOf("") }
    var expandedResponseArea by remember { mutableStateOf(false) }
    var dragAccumY by remember { mutableFloatStateOf(0f) }
    var dragAccumX by remember { mutableFloatStateOf(0f) }
    val msgListState = rememberLazyListState()
    val chipRowState = rememberLazyListState()
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(showTextField) {
        onRequestKeyboardFocus(showTextField)
        if (showTextField) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    LaunchedEffect(showTextField, textInput) {
        onInputActiveChanged(showTextField || textInput.isNotEmpty())
    }

    LaunchedEffect(msgListState.isScrollInProgress, chipRowState.isScrollInProgress) {
        if (msgListState.isScrollInProgress || chipRowState.isScrollInProgress) {
            onUserInteraction()
        }
    }

    DisposableEffect(Unit) {
        onDispose { onInputActiveChanged(false) }
    }

    LaunchedEffect(uiState.messages.size) {
        if (uiState.messages.isNotEmpty()) {
            msgListState.animateScrollToItem(uiState.messages.lastIndex)
        }
    }

    val panelBg = MaterialTheme.colorScheme.surface.copy(alpha = prefs.floatingPanelAlpha.coerceIn(0.92f, 1f))

    val mergedChips = remember(quickSuggestions) {
        val base = listOf(
            "Tell me a riddle" to "Tell me a riddle",
            "Flip a coin" to "Flip a coin",
            "Tell me a joke" to "Tell me a joke",
            "Set alarm 7 AM" to "Set an alarm for 7 AM",
            "Weather" to "What's the weather today",
            "Flashlight" to "Turn on flashlight"
        )
        (quickSuggestions.filter { it.second != "__SEARCH_SCREEN__" } + base)
            .distinctBy { it.second.lowercase() }
            .take(6)
    }

    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.BottomCenter
    ) {
        val sheetShape = RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp)
        Surface(
            modifier = Modifier
                .fillMaxWidth(prefs.floatingPanelSizeFraction.coerceIn(0.92f, 1.0f))
                .animateContentSize()
                .border(1.dp, MaterialTheme.colorScheme.outline, sheetShape)
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            awaitPointerEvent(PointerEventPass.Initial)
                            onUserInteraction()
                        }
                    }
                },
            shape = sheetShape,
            color = panelBg,
            tonalElevation = 0.dp,
            shadowElevation = 4.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 10.dp)
            ) {
                // Drag gesture confined to top handle + header so horizontal chips and messages scroll smoothly
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(prefs.expandOnDrag, prefs.collapseOnDrag) {
                            detectDragGestures(
                                onDragStart = {
                                    dragAccumY = 0f
                                    dragAccumX = 0f
                                },
                                onDrag = { _, dragAmount ->
                                    dragAccumY += dragAmount.y
                                    dragAccumX += dragAmount.x
                                },
                                onDragEnd = {
                                    when {
                                        prefs.expandOnDrag && dragAccumY < -115f -> onExpandToFullscreen()
                                        prefs.collapseOnDrag && dragAccumY > 95f -> onCollapseOrDismiss()
                                        abs(dragAccumX) > 155f -> onCollapseOrDismiss()
                                    }
                                    dragAccumY = 0f
                                    dragAccumX = 0f
                                }
                            )
                        }
                ) {
                    // Drag handle (tap handle or drag header to resize/expand cleanly)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onUserInteraction()
                                expandedResponseArea = !expandedResponseArea
                            }
                            .padding(vertical = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .width(36.dp)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(MaterialTheme.colorScheme.outline)
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    // Top header with Leo crest & conversational prompt
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            LeoBrandMark(size = 24.dp)
                            Spacer(modifier = Modifier.width(10.dp))
                            val headerText = when {
                                uiState.isInitializingSpeech -> "Listening..."
                                uiState.isListening && uiState.partialTranscript.isNotBlank() && prefs.showRecognizedSpeech ->
                                    uiState.partialTranscript
                                uiState.isListening -> "Listening..."
                                uiState.messages.isEmpty() -> "Hi, how can I help?"
                                else -> prefs.assistantDisplayName
                            }
                            Text(
                                text = headerText,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            uiState.autoDismissCountdownSec?.let { sec ->
                                Text(
                                    text = "${sec}s",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(end = 6.dp)
                                )
                            }
                            IconButton(onClick = onExpandToFullscreen, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Rounded.OpenInFull, contentDescription = "Open full screen", modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = onCollapseOrDismiss, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Rounded.Close, contentDescription = "Dismiss", modifier = Modifier.size(19.dp))
                            }
                        }
                    }
                }

                uiState.speechError?.let { err ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onMicToggle) { Text("Retry") }
                        if (uiState.needsSpeechModelDownload) {
                            TextButton(onClick = onDownloadSpeechPack) { Text("Download") }
                        }
                    }
                }

                // Conversation cards area when user has asked something
                if (uiState.messages.isNotEmpty()) {
                    val maxH = if (expandedResponseArea) 340.dp else 220.dp
                    LazyColumn(
                        state = msgListState,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = maxH)
                    ) {
                        items(uiState.messages, key = { it.id }) { msg ->
                            ClassicAssistantMessageRow(
                                msg = msg,
                                onClarificationReply = onClarificationReply,
                                onConfirm = onConfirm,
                                onCancel = onCancel,
                                onActionClick = onActionClick,
                                onRequestPermissions = onRequestPermissions,
                                onUserInteraction = onUserInteraction,
                                modifier = Modifier.animateItem()
                            )
                        }
                    }
                }

                // Always keep Search screen & quick suggestions 1 tap away in floating window
                Spacer(modifier = Modifier.height(6.dp))
                LazyRow(
                    state = chipRowState,
                    contentPadding = PaddingValues(horizontal = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        SearchScreenPill(onClick = onSearchScreen, horizontalPadding = 13.dp)
                    }
                    items(mergedChips, key = { it.first }) { (label, phrase) ->
                        QuickCommandPill(label = label, onClick = { onSubmitText(phrase) })
                    }
                }

                AnimatedVisibility(visible = showTextField) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = textInput,
                            onValueChange = {
                                textInput = it
                                onUserInteraction()
                            },
                            placeholder = { Text("Command...") },
                            shape = LeoControlShape,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(
                                onSend = {
                                    if (textInput.isNotBlank()) {
                                        onSubmitText(textInput)
                                        textInput = ""
                                    }
                                }
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(focusRequester)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        IconButton(
                            onClick = {
                                if (textInput.isNotBlank()) {
                                    onSubmitText(textInput)
                                    textInput = ""
                                }
                            }
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send")
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                // Bottom floating dock: Keyboard | 4-color Mic / Wave | Search screen + 4-color light bar
                GoogleAssistantBottomDock(
                    isListening = uiState.isListening || uiState.isInitializingSpeech,
                    isSpeaking = uiState.isSpeaking,
                    audioLevel = uiState.audioLevel,
                    listeningStyle = prefs.listeningAnimStyle,
                    speakingStyle = prefs.speakingAnimStyle,
                    showKeyboardActive = showTextField,
                    onToggleKeyboard = {
                        onUserInteraction()
                        showTextField = !showTextField
                    },
                    onMicClick = onMicToggle,
                    onOpenLens = onOpenLensOcr,
                    useSearchScreenAction = true,
                    onSearchScreen = onSearchScreen,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            }
        }
    }
}
