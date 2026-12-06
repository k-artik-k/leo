package app.leo.assistant.ui.assistant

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.leo.assistant.assistant.session.AssistantUiState
import app.leo.assistant.core.command.CommandAction
import app.leo.assistant.permissions.PermissionType
import app.leo.assistant.storage.LeoPreferences
import androidx.compose.foundation.shape.RoundedCornerShape
import app.leo.assistant.ui.components.ClassicAssistantMessageRow
import app.leo.assistant.ui.components.LeoListeningIndicator
import app.leo.assistant.ui.components.LeoMicControl
import app.leo.assistant.ui.components.QuickCommandPill
import app.leo.assistant.ui.theme.LeoControlShape

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FullscreenAssistantScreen(
    prefs: LeoPreferences,
    uiState: AssistantUiState,
    onBack: () -> Unit,
    onClearSession: () -> Unit,
    onMicToggle: () -> Unit,
    onSubmitText: (String) -> Unit,
    onClarificationReply: (String) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    onActionClick: (Long, CommandAction) -> Unit,
    onRequestPermissions: (List<PermissionType>, String?) -> Unit,
    onDownloadSpeechPack: () -> Unit
) {
    var inputText by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(uiState.messages.size) {
        if (uiState.messages.isNotEmpty()) {
            listState.animateScrollToItem(uiState.messages.lastIndex)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Ephemeral session top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to Home")
                }
                Column {
                    Text(
                        text = prefs.assistantDisplayName,
                        style = MaterialTheme.typography.titleLarge
                    )
                }
            }
            TextButton(onClick = onClearSession) {
                Icon(Icons.Rounded.DeleteSweep, contentDescription = null)
                Spacer(modifier = Modifier.width(4.dp))
                Text("Wipe")
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        // Messages area
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item { Spacer(modifier = Modifier.height(6.dp)) }

            if (uiState.messages.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "How can I help?",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            QuickCommandPill("Set alarm 7 AM", { onSubmitText("Set an alarm for 7 AM") })
                            QuickCommandPill("What time is it", { onSubmitText("What time is it") })
                            QuickCommandPill("10 km to miles", { onSubmitText("Convert 10 km to miles") })
                            QuickCommandPill("Weather", { onSubmitText("What's the weather today") })
                        }
                    }
                }
            }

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

            item { Spacer(modifier = Modifier.height(8.dp)) }
        }

        // Speech partial / error feedback
        if (uiState.isListening || uiState.isSpeaking || uiState.speechError != null) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    LeoListeningIndicator(
                        isListening = uiState.isListening,
                        isSpeaking = uiState.isSpeaking,
                        audioLevel = uiState.audioLevel,
                        listeningStyle = prefs.listeningAnimStyle,
                        speakingStyle = prefs.speakingAnimStyle
                    )
                    if (uiState.partialTranscript.isNotBlank() && prefs.showRecognizedSpeech) {
                        Text(
                            text = "\"${uiState.partialTranscript}\"",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    uiState.speechError?.let { err ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.weight(1f)
                            )
                            if (uiState.needsSpeechModelDownload) {
                                TextButton(onClick = onDownloadSpeechPack) { Text("Download Pack") }
                            }
                        }
                    }
                }
            }
        }

        // Bottom input bar
        Surface(tonalElevation = 0.dp, shadowElevation = 0.dp, color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = { Text("Type command...") },
                    shape = LeoControlShape,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (inputText.isNotBlank()) {
                                onSubmitText(inputText)
                                inputText = ""
                            }
                        }
                    ),
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(6.dp))
                IconButton(
                    onClick = {
                        if (inputText.isNotBlank()) {
                            onSubmitText(inputText)
                            inputText = ""
                        }
                    }
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send")
                }
                Spacer(modifier = Modifier.width(4.dp))
                LeoMicControl(
                    isListening = uiState.isListening,
                    onClick = onMicToggle,
                    size = 48.dp
                )
            }
        }
    }
}
