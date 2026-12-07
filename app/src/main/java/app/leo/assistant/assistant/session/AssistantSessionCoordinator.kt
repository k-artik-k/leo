package app.leo.assistant.assistant.session

import android.content.Context
import android.media.ToneGenerator
import app.leo.assistant.core.command.AndroidCommandEnvironment
import app.leo.assistant.core.command.ClarificationRequest
import app.leo.assistant.core.command.CommandAction
import app.leo.assistant.core.command.CommandResult
import app.leo.assistant.core.execution.CommandEngine
import app.leo.assistant.ocr.OfflineOcrProcessor
import app.leo.assistant.permissions.LeoPermissionManager
import app.leo.assistant.permissions.PermissionType
import app.leo.assistant.speech.recognition.OfflineSpeechCoordinator
import app.leo.assistant.speech.recognition.SpeechListenState
import app.leo.assistant.speech.synthesis.LeoTtsManager
import app.leo.assistant.storage.LeoPreferences
import app.leo.assistant.storage.LeoPreferencesRepository
import app.leo.assistant.training.VoiceAndUsageTrainer
import app.leo.assistant.ui.components.LeoFeedbackHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class MessageSender {
    USER, LEO
}

enum class MessageKind {
    NORMAL, SUCCESS, ERROR, UNSUPPORTED, CONFIRMATION, CLARIFICATION, PERMISSION
}

data class SessionMessage(
    val id: Long,
    val sender: MessageSender,
    val text: String,
    val kind: MessageKind = MessageKind.NORMAL,
    val actions: List<CommandAction> = emptyList(),
    val clarification: ClarificationRequest? = null,
    val missingPermissions: List<PermissionType> = emptyList(),
    val retryInput: String? = null,
    val hasPendingConfirmation: Boolean = false
)

data class AssistantUiState(
    val messages: List<SessionMessage> = emptyList(),
    val isListening: Boolean = false,
    val isInitializingSpeech: Boolean = false,
    val isSpeaking: Boolean = false,
    val partialTranscript: String = "",
    val audioLevel: Float = 0.08f,
    val speechError: String? = null,
    val needsSpeechModelDownload: Boolean = false,
    val autoDismissCountdownSec: Int? = null,
    val isInAppForeground: Boolean = false
)

/**
 * Shared ephemeral assistant session coordinator for fullscreen, sheet, overlay, and VoiceInteractionSession.
 * Conversation messages live strictly in memory and are destroyed when endSession() is called.
 */
class AssistantSessionCoordinator(
    private val context: Context,
    private val preferencesRepository: LeoPreferencesRepository,
    private val speechCoordinator: OfflineSpeechCoordinator,
    private val ttsManager: LeoTtsManager,
    private val commandEngine: CommandEngine,
    private val commandEnvironment: AndroidCommandEnvironment,
    private val permissionManager: LeoPermissionManager,
    private val ocrProcessor: OfflineOcrProcessor,
    private val trainer: VoiceAndUsageTrainer
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _uiState = MutableStateFlow(AssistantUiState())
    val uiState: StateFlow<AssistantUiState> = _uiState.asStateFlow()

    private var currentPrefs = LeoPreferences()
    private var currentCorrections = emptyList<app.leo.assistant.training.SpeechCorrectionRule>()
    private var currentVoiceProfile = app.leo.assistant.training.VoiceAcousticProfile()
    private var messageCounter = 1L
    private var autoDismissJob: Job? = null
    private var activeAutoDismissPrefs: LeoPreferences? = null
    private var isUserInputActive: Boolean = false
    @Volatile
    private var lastUserInteractionMs: Long = System.currentTimeMillis()
    private var lastProcessedSpeechRef: String? = null
    private var lastProcessedSpeechAtMs: Long = 0L
    private var lastTurnWasVoice: Boolean = false
    private val executionMutex = Mutex()

    var onRequestDismissSurface: (() -> Unit)? = null

    init {
        scope.launch {
            preferencesRepository.preferences.collect { prefs ->
                currentPrefs = prefs
                ttsManager.initialize(prefs.ttsEnginePackage)
            }
        }
        scope.launch {
            trainer.state.collect { trainState ->
                currentCorrections = trainState.corrections
                currentVoiceProfile = trainState.voiceProfile
                speechCoordinator.calibratedSilenceRmsThreshold =
                    trainState.voiceProfile.calibratedSilenceThreshold
            }
        }
        scope.launch {
            speechCoordinator.listenState.collect { listen ->
                when (listen) {
                    is SpeechListenState.Idle -> {
                        _uiState.value = _uiState.value.copy(
                            isListening = false,
                            isInitializingSpeech = false,
                            partialTranscript = "",
                            audioLevel = 0.08f
                        )
                    }
                    is SpeechListenState.InitializingModel -> {
                        _uiState.value = _uiState.value.copy(
                            isListening = true,
                            isInitializingSpeech = true,
                            speechError = null,
                            needsSpeechModelDownload = false
                        )
                    }
                    is SpeechListenState.Listening -> {
                        _uiState.value = _uiState.value.copy(
                            isListening = true,
                            isInitializingSpeech = false,
                            partialTranscript = listen.partialText,
                            audioLevel = listen.audioLevel,
                            speechError = null
                        )
                    }
                    is SpeechListenState.Completed -> {
                        _uiState.value = _uiState.value.copy(
                            isListening = false,
                            isInitializingSpeech = false,
                            partialTranscript = ""
                        )
                        val text = listen.finalText
                        val sample = listen.acousticSample
                        val ownerGateActive = currentVoiceProfile.ownerOnlyMode && currentVoiceProfile.sampleCount >= 3
                        val now = System.currentTimeMillis()
                        val isDuplicate = text == lastProcessedSpeechRef && (now - lastProcessedSpeechAtMs) < 700L
                        if (ownerGateActive && (sample == null || !VoiceAndUsageTrainer.matchesOwnerVoice(currentVoiceProfile, sample))) {
                            appendLeoMessage("Voice didn't match owner profile.", MessageKind.ERROR)
                        } else if (text.isNotBlank() && !isDuplicate) {
                            lastProcessedSpeechRef = text
                            lastProcessedSpeechAtMs = now
                            submitInput(text, isVoice = true)
                        }
                    }
                    is SpeechListenState.Error -> {
                        _uiState.value = _uiState.value.copy(
                            isListening = false,
                            isInitializingSpeech = false,
                            partialTranscript = "",
                            speechError = listen.reason,
                            needsSpeechModelDownload = listen.needsModelDownload
                        )
                    }
                }
            }
        }
        scope.launch {
            ttsManager.isSpeaking.collect { speaking ->
                _uiState.value = _uiState.value.copy(isSpeaking = speaking)
            }
        }
    }

    fun setAppForeground(inForeground: Boolean) {
        _uiState.value = _uiState.value.copy(isInAppForeground = inForeground)
    }

    fun notifyUserInteraction() {
        lastUserInteractionMs = System.currentTimeMillis()
        if (_uiState.value.autoDismissCountdownSec != null) {
            _uiState.value = _uiState.value.copy(autoDismissCountdownSec = null)
        }
    }

    fun setUserInputActive(active: Boolean) {
        isUserInputActive = active
        notifyUserInteraction()
        if (!active) {
            val prefs = activeAutoDismissPrefs
            if (prefs != null && prefs.autoDismissAfterResponse &&
                autoDismissJob?.isActive != true && _uiState.value.messages.isNotEmpty()
            ) {
                scheduleAutoDismissIfEnabled(prefs)
            }
        }
    }

    fun startListeningIfPermitted() {
        notifyUserInteraction()
        cancelAutoDismiss()
        if (!permissionManager.isGranted(PermissionType.MICROPHONE)) {
            appendLeoMessage(
                text = "Allow mic access to speak.",
                kind = MessageKind.PERMISSION,
                missingPermissions = listOf(PermissionType.MICROPHONE)
            )
            return
        }
        ttsManager.stopSpeaking()
        LeoFeedbackHelper.performHaptic(context, currentPrefs.hapticFeedbackEnabled)
        LeoFeedbackHelper.playCue(currentPrefs.soundEffectsEnabled, ToneGenerator.TONE_PROP_BEEP)
        val ownerGateActive = currentVoiceProfile.ownerOnlyMode && currentVoiceProfile.sampleCount >= 3
        speechCoordinator.startListening(
            preferredEngine = currentPrefs.speechEngine,
            localeTag = currentPrefs.speechLocaleTag,
            timeoutSec = currentPrefs.listeningTimeoutSec,
            showPartial = currentPrefs.showPartialTranscription,
            requireOwnerVoiceCheck = ownerGateActive
        )
    }

    fun toggleListening() {
        if (_uiState.value.isListening) {
            speechCoordinator.stopListening()
        } else {
            startListeningIfPermitted()
        }
    }

    fun submitInput(rawInput: String, isVoice: Boolean = false, isClarificationAnswer: Boolean = false) {
        val text = rawInput.trim()
        if (text.isEmpty()) return
        notifyUserInteraction()
        cancelAutoDismiss()
        speechCoordinator.resetToIdle()
        resolvePriorPromptsInMessages()
        if (!isClarificationAnswer) {
            lastTurnWasVoice = isVoice
        } else if (isVoice) {
            lastTurnWasVoice = true
        }
        val allowSpeechReply = isVoice || (isClarificationAnswer && lastTurnWasVoice)

        scope.launch {
            executionMutex.withLock {
                val prefs = preferencesRepository.preferences.first()
                currentPrefs = prefs

                if (!isVoice || prefs.showRecognizedSpeech) {
                    appendMessage(
                        SessionMessage(
                            id = messageCounter++,
                            sender = MessageSender.USER,
                            text = text
                        )
                    )
                }

                val result = commandEngine.processInput(
                    rawInput = text,
                    prefs = prefs,
                    isClarificationAnswer = isClarificationAnswer,
                    speechCorrections = currentCorrections
                )
                handleCommandResult(result, prefs, allowSpeech = allowSpeechReply)
            }
        }
    }

    fun confirmPending() {
        notifyUserInteraction()
        cancelAutoDismiss()
        resolvePriorPromptsInMessages()
        scope.launch {
            executionMutex.withLock {
                val prefs = preferencesRepository.preferences.first()
                val result = commandEngine.confirmPendingAction()
                handleCommandResult(result, prefs, allowSpeech = lastTurnWasVoice)
            }
        }
    }

    fun cancelPending() {
        notifyUserInteraction()
        cancelAutoDismiss()
        resolvePriorPromptsInMessages()
        ttsManager.stopSpeaking()
        scope.launch {
            executionMutex.withLock {
                val result = commandEngine.cancelPendingAction()
                val prefs = preferencesRepository.preferences.first()
                handleCommandResult(result, prefs, allowSpeech = false)
            }
        }
    }

    fun executeActionButton(action: CommandAction, sourceMessageId: Long? = null) {
        notifyUserInteraction()
        when (action.id) {
            "copy_text" -> {
                ocrProcessor.copyToClipboard(action.payload)
                appendLeoMessage("Copied \"${action.payload}\" to clipboard.", MessageKind.SUCCESS)
            }
            "run_command" -> {
                if (action.payload.startsWith("play rps ")) {
                    consumeActionOnMessage(sourceMessageId) { it.id == "run_command" && it.payload.startsWith("play rps ") }
                }
                submitInput(action.payload)
            }
            "reveal_answer" -> {
                val targetMsg = resolveRevealMessage(sourceMessageId) ?: return
                consumeActionOnMessage(targetMsg.id) { it.id == "reveal_answer" }
                commandEngine.markRiddleResolved()
                val ans = "Answer: ${action.payload}"
                appendLeoMessage(ans, MessageKind.SUCCESS)
            }
            "search_web" -> {
                val (ok, msg) = commandEnvironment.searchWeb(action.payload, currentPrefs)
                if (ok) {
                    onRequestDismissSurface?.invoke()
                } else {
                    appendLeoMessage(msg, MessageKind.ERROR)
                }
            }
            "open_url" -> {
                val (ok, msg) = commandEnvironment.openDirectUrl(action.payload, currentPrefs, action.label)
                if (ok) {
                    onRequestDismissSurface?.invoke()
                } else {
                    appendLeoMessage(msg, MessageKind.ERROR)
                }
            }
            "open_ocr" -> {
                onRequestDismissSurface?.invoke()
                commandEnvironment.requestOpenOcrScreen()
            }
            "search_screen" -> {
                commandEnvironment.requestSearchScreen()
            }
            "open_display" -> {
                val (ok, msg) = commandEnvironment.openSystemScreen(app.leo.assistant.core.command.SystemScreenTarget.DISPLAY)
                appendLeoMessage(msg, if (ok) MessageKind.SUCCESS else MessageKind.ERROR)
            }
            "clear_session" -> endSession()
        }
    }

    fun downloadAndroidSpeechPack() {
        val (_, msg) = speechCoordinator.triggerAndroidModelDownload(currentPrefs.speechLocaleTag)
        appendLeoMessage(msg, MessageKind.NORMAL)
    }

    fun dismissSurface() {
        endSession()
        onRequestDismissSurface?.invoke()
    }

    fun endSession() {
        cancelAutoDismiss()
        activeAutoDismissPrefs = null
        isUserInputActive = false
        speechCoordinator.resetToIdle()
        ttsManager.stopSpeaking()
        commandEngine.clearSession()
        lastTurnWasVoice = false
        _uiState.value = AssistantUiState(isInAppForeground = _uiState.value.isInAppForeground)
    }

    private fun handleCommandResult(result: CommandResult, prefs: LeoPreferences, allowSpeech: Boolean) {
        val speakNow = allowSpeech && prefs.speakResponsesAloud
        when (result) {
            is CommandResult.Success -> {
                if (result.eggUnlockedId != null && prefs.easterEggSoundEnabled) {
                    LeoFeedbackHelper.playCue(true, ToneGenerator.TONE_PROP_ACK)
                }
                if (prefs.showResponseText) {
                    appendLeoMessage(result.message, MessageKind.SUCCESS, actions = result.actions)
                }
                if (speakNow) {
                    ttsManager.speak(result.speechText, prefs)
                }
                if (result.dismissSurface && onRequestDismissSurface != null) {
                    // External app/link launched: dismiss mini launcher or sheet immediately without waiting
                    cancelAutoDismiss()
                    scope.launch {
                        delay(150L)
                        commandEngine.clearSession()
                        _uiState.value = AssistantUiState(isInAppForeground = _uiState.value.isInAppForeground)
                        onRequestDismissSurface?.invoke()
                    }
                } else {
                    scheduleAutoDismissIfEnabled(prefs)
                }
            }
            is CommandResult.PartialSuccess -> {
                if (prefs.showResponseText) {
                    appendLeoMessage(result.summary, MessageKind.NORMAL, actions = result.actions)
                }
                if (speakNow) {
                    ttsManager.speak(result.speechText, prefs)
                }
            }
            is CommandResult.NeedsClarification -> {
                appendLeoMessage(
                    text = result.prompt,
                    kind = MessageKind.CLARIFICATION,
                    clarification = result.request
                )
                if (speakNow) ttsManager.speak(result.speechText, prefs)
            }
            is CommandResult.NeedsConfirmation -> {
                appendLeoMessage(
                    text = result.prompt,
                    kind = MessageKind.CONFIRMATION,
                    hasPendingConfirmation = true
                )
                if (speakNow) ttsManager.speak(result.speechText, prefs)
            }
            is CommandResult.NeedsPermission -> {
                appendLeoMessage(
                    text = result.prompt,
                    kind = MessageKind.PERMISSION,
                    missingPermissions = result.missingPermissions,
                    retryInput = result.retryInput
                )
                if (speakNow) ttsManager.speak(result.speechText, prefs)
            }
            is CommandResult.Failure -> {
                val combined = listOfNotNull(result.message, result.suggestion).joinToString("\n")
                appendLeoMessage(combined, MessageKind.ERROR, actions = result.actions)
                if (speakNow) ttsManager.speak(result.speechText, prefs)
            }
            is CommandResult.Unsupported -> {
                val combined = listOfNotNull(result.message, result.alternative).joinToString("\n")
                appendLeoMessage(combined, MessageKind.UNSUPPORTED, actions = result.actions)
                if (speakNow) ttsManager.speak(result.speechText, prefs)
            }
            is CommandResult.Cancelled -> {
                appendLeoMessage(result.message, MessageKind.NORMAL)
            }
        }
    }

    private fun appendLeoMessage(
        text: String,
        kind: MessageKind,
        actions: List<CommandAction> = emptyList(),
        clarification: ClarificationRequest? = null,
        missingPermissions: List<PermissionType> = emptyList(),
        retryInput: String? = null,
        hasPendingConfirmation: Boolean = false
    ) {
        appendMessage(
            SessionMessage(
                id = messageCounter++,
                sender = MessageSender.LEO,
                text = text,
                kind = kind,
                actions = actions,
                clarification = clarification,
                missingPermissions = missingPermissions,
                retryInput = retryInput,
                hasPendingConfirmation = hasPendingConfirmation
            )
        )
    }

    private fun appendMessage(msg: SessionMessage) {
        val current = _uiState.value.messages
        _uiState.value = _uiState.value.copy(
            messages = (current + msg).takeLast(14),
            speechError = null
        )
    }

    private fun resolveRevealMessage(sourceMessageId: Long?): SessionMessage? {
        val msgs = _uiState.value.messages
        val target = if (sourceMessageId != null) {
            msgs.firstOrNull { it.id == sourceMessageId }
        } else {
            msgs.lastOrNull { m -> m.actions.any { it.id == "reveal_answer" } }
        } ?: return null
        return if (target.actions.any { it.id == "reveal_answer" }) target else null
    }

    private fun consumeActionOnMessage(sourceMessageId: Long?, predicate: (CommandAction) -> Boolean) {
        if (sourceMessageId == null) return
        val updated = _uiState.value.messages.map { m ->
            if (m.id == sourceMessageId) {
                m.copy(actions = m.actions.filterNot(predicate))
            } else m
        }
        _uiState.value = _uiState.value.copy(messages = updated)
    }

    private fun resolvePriorPromptsInMessages() {
        val current = _uiState.value.messages
        if (current.none { it.hasPendingConfirmation || it.clarification != null || it.missingPermissions.isNotEmpty() }) return
        _uiState.value = _uiState.value.copy(
            messages = current.map { m ->
                if (m.hasPendingConfirmation || m.clarification != null || m.missingPermissions.isNotEmpty()) {
                    m.copy(
                        hasPendingConfirmation = false,
                        clarification = null,
                        missingPermissions = emptyList()
                    )
                } else m
            }
        )
    }

    private fun scheduleAutoDismissIfEnabled(prefs: LeoPreferences) {
        activeAutoDismissPrefs = prefs
        if (!prefs.autoDismissAfterResponse) {
            cancelAutoDismiss()
            return
        }
        autoDismissJob?.cancel()
        val delaySec = prefs.autoDismissDelaySec.coerceAtLeast(2)
        autoDismissJob = scope.launch {
            var idleElapsedSec = 0
            while (true) {
                val now = System.currentTimeMillis()
                val inUse = ttsManager.isSpeaking.value ||
                    _uiState.value.isListening ||
                    _uiState.value.isInitializingSpeech ||
                    isUserInputActive ||
                    (now - lastUserInteractionMs) < 1200L
                if (inUse) {
                    idleElapsedSec = 0
                    if (_uiState.value.autoDismissCountdownSec != null) {
                        _uiState.value = _uiState.value.copy(autoDismissCountdownSec = null)
                    }
                    delay(250L)
                    continue
                }

                val remaining = delaySec - idleElapsedSec
                if (remaining <= 0) break
                _uiState.value = _uiState.value.copy(autoDismissCountdownSec = remaining)
                delay(1000L)

                val afterNow = System.currentTimeMillis()
                val interactedDuringTick = ttsManager.isSpeaking.value ||
                    _uiState.value.isListening ||
                    _uiState.value.isInitializingSpeech ||
                    isUserInputActive ||
                    (afterNow - lastUserInteractionMs) < 1200L
                if (interactedDuringTick) {
                    idleElapsedSec = 0
                    _uiState.value = _uiState.value.copy(autoDismissCountdownSec = null)
                } else {
                    idleElapsedSec++
                }
            }
            _uiState.value = _uiState.value.copy(autoDismissCountdownSec = null)
            onRequestDismissSurface?.invoke()
        }
    }

    private fun cancelAutoDismiss() {
        autoDismissJob?.cancel()
        autoDismissJob = null
        _uiState.value = _uiState.value.copy(autoDismissCountdownSec = null)
    }
}
