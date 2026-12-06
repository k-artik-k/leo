package app.leo.assistant.ui.assistant

import android.content.Intent
import android.media.ToneGenerator
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.leo.assistant.LeoApplication
import app.leo.assistant.assistant.activation.WakeWordMonitorService
import app.leo.assistant.core.command.AndroidCommandEnvironment
import app.leo.assistant.ocr.ScreenSearchActivity
import app.leo.assistant.ocr.ScreenSearchBridge
import app.leo.assistant.permissions.PermissionType
import app.leo.assistant.storage.LeoPreferences
import app.leo.assistant.ui.MainActivity
import app.leo.assistant.ui.components.LeoFeedbackHelper
import app.leo.assistant.ui.floating.CompactAssistantPanel
import app.leo.assistant.ui.theme.LeoTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Compact bottom-sheet assistant surface.
 * Serves as the primary handler for ACTION_ASSIST, Quick Settings tile, Shortcuts,
 * and the zero-overlay-permission fallback.
 */
class AssistantSheetActivity : ComponentActivity() {

    private var retryInputAfterPerm: String? = null
    private var expandingToFullscreen = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as LeoApplication
        val coordinator = app.sessionCoordinator
        coordinator.onRequestDismissSurface = { finish() }
        WakeWordMonitorService.setAssistantAwakePause(true)

        lifecycleScope.launch {
            app.commandEnvironment.uiEvents.collect { evt ->
                if (evt == AndroidCommandEnvironment.EVENT_SEARCH_SCREEN) {
                    launchSearchScreenAndFinish(app)
                }
            }
        }

        handleSummonBehavior(intent, app)

        setContent {
            val prefs by app.preferencesRepository.preferences.collectAsStateWithLifecycle(LeoPreferences())
            val uiState by coordinator.uiState.collectAsStateWithLifecycle()
            var pendingSpecialPerm by remember { mutableStateOf<PermissionType?>(null) }

            val runtimeLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestMultiplePermissions()
            ) { results ->
                val allGranted = results.values.all { it }
                val retry = retryInputAfterPerm
                retryInputAfterPerm = null
                if (allGranted) {
                    if (!retry.isNullOrBlank()) {
                        coordinator.submitInput(retry, isClarificationAnswer = false)
                    } else if (app.permissionManager.isGranted(PermissionType.MICROPHONE)) {
                        coordinator.startListeningIfPermitted()
                    }
                }
            }

            LaunchedEffect(pendingSpecialPerm) {
                val special = pendingSpecialPerm ?: return@LaunchedEffect
                pendingSpecialPerm = null
                startActivity(app.permissionManager.createSettingsIntent(special))
            }

            LeoTheme(prefs = prefs) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.42f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            coordinator.dismissSurface()
                        }
                        .navigationBarsPadding()
                        .imePadding(),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    CompactAssistantPanel(
                        prefs = prefs,
                        uiState = uiState,
                        onMicToggle = { coordinator.toggleListening() },
                        onSubmitText = { coordinator.submitInput(it) },
                        onClarificationReply = { coordinator.submitInput(it, isClarificationAnswer = true) },
                        onConfirm = { coordinator.confirmPending() },
                        onCancel = { coordinator.cancelPending() },
                        onActionClick = { msgId, act -> coordinator.executeActionButton(act, msgId) },
                        onRequestPermissions = { missing, retry ->
                            retryInputAfterPerm = retry
                            val runtimePerms = missing.mapNotNull { it.runtimePermission }.toTypedArray()
                            val firstSpecial = missing.firstOrNull { it.isSpecialAccess }
                            when {
                                runtimePerms.isNotEmpty() -> runtimeLauncher.launch(runtimePerms)
                                firstSpecial != null -> pendingSpecialPerm = firstSpecial
                            }
                        },
                        onExpandToFullscreen = {
                            expandingToFullscreen = true
                            coordinator.onRequestDismissSurface = null
                            startActivity(Intent(this@AssistantSheetActivity, MainActivity::class.java).apply {
                                putExtra(MainActivity.EXTRA_OPEN_ASSISTANT_SESSION, true)
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                            })
                            finish()
                        },
                        onSearchScreen = {
                            coordinator.endSession()
                            launchSearchScreenAndFinish(app)
                        },
                        onOpenLensOcr = {
                            coordinator.endSession()
                            val (ok, _) = app.searchExecutor.launchGoogleLensOrReport()
                            if (!ok) {
                                startActivity(Intent(this@AssistantSheetActivity, MainActivity::class.java).apply {
                                    action = MainActivity.ACTION_OPEN_OCR
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                })
                            }
                            finish()
                        },
                        onCollapseOrDismiss = {
                            coordinator.dismissSurface()
                        },
                        onDownloadSpeechPack = { coordinator.downloadAndroidSpeechPack() },
                        onUserInteraction = { coordinator.notifyUserInteraction() },
                        onInputActiveChanged = { coordinator.setUserInputActive(it) },
                        modifier = Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { /* absorb tap inside panel */ }
                    )
                }
            }
        }
    }

    private fun launchSearchScreenAndFinish(app: LeoApplication) {
        ScreenSearchBridge.setCapturing(true)
        app.sessionCoordinator.onRequestDismissSurface = null
        startActivity(Intent(this, ScreenSearchActivity::class.java).apply {
            putExtra(ScreenSearchActivity.EXTRA_PRE_CAPTURE_DELAY_MS, 280L)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        })
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        WakeWordMonitorService.setAssistantAwakePause(true)
        handleSummonBehavior(intent, application as LeoApplication)
    }

    private fun handleSummonBehavior(intent: Intent?, app: LeoApplication) {
        val fromWakeWord = intent?.getBooleanExtra(EXTRA_FROM_WAKE_WORD, false) == true
        lifecycleScope.launch {
            val prefs = app.preferencesRepository.preferences.first()
            if (fromWakeWord) {
                // Only listen to "Hey Leo" then wake by default; do not open mic unless explicitly enabled
                if (prefs.listenAfterWakeWord) {
                    app.sessionCoordinator.startListeningIfPermitted()
                } else {
                    LeoFeedbackHelper.performHaptic(this@AssistantSheetActivity, prefs.hapticFeedbackEnabled)
                    LeoFeedbackHelper.playCue(prefs.soundEffectsEnabled, ToneGenerator.TONE_PROP_ACK)
                }
            } else if (prefs.autoListenOnSummon) {
                app.sessionCoordinator.startListeningIfPermitted()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        WakeWordMonitorService.setAssistantAwakePause(true)
    }

    override fun onStop() {
        WakeWordMonitorService.setAssistantAwakePause(false)
        super.onStop()
    }

    override fun onDestroy() {
        WakeWordMonitorService.setAssistantAwakePause(false)
        if (isFinishing && !expandingToFullscreen) {
            (application as LeoApplication).sessionCoordinator.endSession()
        }
        super.onDestroy()
    }

    companion object {
        const val ACTION_SUMMON = "app.leo.assistant.ACTION_SUMMON"
        const val EXTRA_FROM_WAKE_WORD = "extra_from_wake_word"
    }
}
