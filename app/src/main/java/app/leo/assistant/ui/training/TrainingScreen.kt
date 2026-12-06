package app.leo.assistant.ui.training

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.leo.assistant.assistant.activation.WakeWordMonitorService
import app.leo.assistant.permissions.LeoPermissionManager
import app.leo.assistant.permissions.PermissionType
import app.leo.assistant.speech.recognition.OfflineSpeechCoordinator
import app.leo.assistant.training.TrainingSnapshot
import app.leo.assistant.training.VoiceAndUsageTrainer
import app.leo.assistant.ui.theme.LeoControlShape
import app.leo.assistant.ui.theme.LocalLeoMetrics
import kotlinx.coroutines.launch

@Composable
fun TrainingScreen(
    trainer: VoiceAndUsageTrainer,
    speechCoordinator: OfflineSpeechCoordinator,
    permissionManager: LeoPermissionManager
) {
    val metrics = LocalLeoMetrics.current
    val scope = rememberCoroutineScope()
    val snap by trainer.state.collectAsStateWithLifecycle(TrainingSnapshot())

    var isCapturingSample by remember { mutableStateOf(false) }
    var trainingMsg by remember { mutableStateOf<String?>(null) }
    val sentences = VoiceAndUsageTrainer.OWNER_TRAINING_SENTENCES
    var sentenceIndex by remember { mutableStateOf(0) }
    var targetPhrase by remember { mutableStateOf(sentences.first()) }
    var misheardInput by remember { mutableStateOf("") }
    var intendedInput by remember { mutableStateOf("") }

    fun selectSentence(nextIdx: Int) {
        val wrapped = ((nextIdx % sentences.size) + sentences.size) % sentences.size
        sentenceIndex = wrapped
        targetPhrase = sentences[wrapped]
    }

    fun startSampleRecording() {
        scope.launch {
            isCapturingSample = true
            trainingMsg = "Speak: \"$targetPhrase\""
            WakeWordMonitorService.setPausedForForegroundMic(true)
            try {
                speechCoordinator.awaitStop()
                kotlinx.coroutines.delay(140L)
                val modelDir = speechCoordinator.voskModelManager.ensureModelUnpacked().getOrNull()
                if (modelDir == null) {
                    isCapturingSample = false
                    trainingMsg = "Offline speech model unavailable."
                    return@launch
                }
                val res = trainer.captureVoiceEnrollmentSample(modelDir, targetPhrase)
                isCapturingSample = false
                trainingMsg = res.message
                if (res.success && sentenceIndex < sentences.lastIndex) {
                    selectSentence(sentenceIndex + 1)
                }
            } finally {
                WakeWordMonitorService.setPausedForForegroundMic(false)
            }
        }
    }

    val micLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startSampleRecording()
        else trainingMsg = "Microphone permission needed."
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = metrics.horizontalPadding, vertical = 14.dp)
    ) {
        Text("Train Leo", style = MaterialTheme.typography.headlineSmall)
        Spacer(modifier = Modifier.height(12.dp))

        // 1. Voice calibration & enrollment
        Surface(
            shape = LeoControlShape,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Voice Calibration", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (snap.voiceProfile.sampleCount == 0) {
                        "0/${sentences.size} sentences trained"
                    } else {
                        "${snap.voiceProfile.sampleCount} samples • ${(snap.voiceProfile.calibratedSilenceThreshold * 100).toInt()}% mic"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Sentence ${sentenceIndex + 1} of ${sentences.size}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(4.dp))
                OutlinedTextField(
                    value = targetPhrase,
                    onValueChange = { targetPhrase = it },
                    singleLine = false,
                    shape = LeoControlShape,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { selectSentence(sentenceIndex - 1) },
                        shape = LeoControlShape,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) { Text("Prev") }
                    OutlinedButton(
                        onClick = { selectSentence(sentenceIndex + 1) },
                        shape = LeoControlShape,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) { Text("Next") }
                    Button(
                        onClick = {
                            if (isCapturingSample) return@Button
                            if (permissionManager.isGranted(PermissionType.MICROPHONE)) {
                                startSampleRecording()
                            } else {
                                micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        shape = LeoControlShape,
                        enabled = !isCapturingSample
                    ) {
                        if (isCapturingSample) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Listening...")
                        } else {
                            Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Record")
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Respond Only to Owner", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = if (snap.voiceProfile.sampleCount >= 3) {
                                "Checks voice signature offline"
                            } else {
                                "Record at least 3 sentences first"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = snap.voiceProfile.ownerOnlyMode && snap.voiceProfile.sampleCount >= 3,
                        enabled = snap.voiceProfile.sampleCount >= 3,
                        onCheckedChange = { enabled ->
                            scope.launch { trainer.setOwnerOnlyMode(enabled) }
                        }
                    )
                }
                trainingMsg?.let {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // 2. Teach speech corrections
        Text("Speech Corrections", style = MaterialTheme.typography.titleMedium)
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = misheardInput,
                onValueChange = { misheardInput = it },
                placeholder = { Text("Misheard") },
                singleLine = true,
                shape = LeoControlShape,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = intendedInput,
                onValueChange = { intendedInput = it },
                placeholder = { Text("Meant") },
                singleLine = true,
                shape = LeoControlShape,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedButton(
            onClick = {
                scope.launch {
                    trainer.addSpeechCorrection(misheardInput, intendedInput)
                    misheardInput = ""
                    intendedInput = ""
                }
            },
            shape = LeoControlShape,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            enabled = misheardInput.isNotBlank() && intendedInput.isNotBlank()
        ) {
            Text("Save Correction")
        }

        snap.corrections.forEach { rule ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .clip(LeoControlShape)
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outline, LeoControlShape)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("\"${rule.misheard}\" -> \"${rule.intended}\"", style = MaterialTheme.typography.bodyMedium)
                IconButton(onClick = { scope.launch { trainer.removeSpeechCorrection(rule.misheard) } }) {
                    Icon(Icons.Rounded.Delete, contentDescription = "Delete")
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Spacer(modifier = Modifier.height(14.dp))

        // 3. Usage-based learning (zero AI)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text("Adapt to My Usage", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Ranks your shortcuts locally by time of day (no AI)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = snap.usageLearningEnabled,
                onCheckedChange = { enabled ->
                    scope.launch { trainer.setUsageLearningEnabled(enabled) }
                }
            )
        }

        if (snap.usageStats.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            Text("Learned Habits", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Spacer(modifier = Modifier.height(6.dp))
            snap.usageStats.values.sortedByDescending { it.totalCount }.take(6).forEach { entry ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(entry.label, style = MaterialTheme.typography.bodyMedium)
                    Text("${entry.totalCount}×", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        OutlinedButton(
            onClick = {
                scope.launch {
                    trainer.resetAllTraining()
                    trainingMsg = "Training data cleared."
                }
            },
            shape = LeoControlShape,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Text("Reset Training Data")
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}
