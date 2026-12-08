package app.leo.assistant.assistant.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionService
import android.util.Log
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.leo.assistant.LeoApplication
import app.leo.assistant.ocr.ScreenSearchActivity
import app.leo.assistant.ocr.ScreenSearchBridge
import app.leo.assistant.speech.recognition.SpeechListenState
import app.leo.assistant.storage.LeoPreferences
import app.leo.assistant.ui.MainActivity
import app.leo.assistant.ui.floating.CompactAssistantPanel
import app.leo.assistant.ui.theme.LeoTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

class LeoVoiceInteractionService : VoiceInteractionService() {

    override fun onReady() {
        super.onReady()
        instanceRef = WeakReference(this)
        runCatching { disabledShowContext = 0 }
    }

    override fun onShutdown() {
        instanceRef = null
        super.onShutdown()
    }

    fun triggerDirectScreenSearch(): Boolean = runCatching {
        val args = Bundle().apply {
            putBoolean(EXTRA_DIRECT_SCREEN_SEARCH, true)
        }
        showSession(
            args,
            VoiceInteractionSession.SHOW_WITH_ASSIST or VoiceInteractionSession.SHOW_WITH_SCREENSHOT
        )
        true
    }.getOrDefault(false)

    companion object {
        const val EXTRA_DIRECT_SCREEN_SEARCH = "extra_direct_screen_search"

        @Volatile
        private var instanceRef: WeakReference<LeoVoiceInteractionService>? = null

        fun isReady(): Boolean = instanceRef?.get() != null

        fun isConfiguredAsActiveService(context: Context): Boolean = runCatching {
            isActiveService(context, ComponentName(context, LeoVoiceInteractionService::class.java))
        }.getOrDefault(false)

        fun requestDirectScreenSearch(): Boolean =
            instanceRef?.get()?.triggerDirectScreenSearch() == true
    }
}

class LeoVoiceInteractionSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = LeoVoiceInteractionSession(this)
}

class LeoVoiceInteractionSession(context: Context) :
    VoiceInteractionSession(context),
    LifecycleOwner,
    ViewModelStoreOwner,
    SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    override val viewModelStore = ViewModelStore()

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var isDirectScreenSearch = false
    private var directSearchHandled = false
    private var directSearchTimeoutJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
    }

    override fun onPrepareShow(args: Bundle?, showFlags: Int) {
        super.onPrepareShow(args, showFlags)
        isDirectScreenSearch = args?.getBoolean(LeoVoiceInteractionService.EXTRA_DIRECT_SCREEN_SEARCH, false) == true
        directSearchHandled = false
    }

    override fun onCreateContentView(): View {
        if (isDirectScreenSearch) {
            return View(context)
        }
        val app = context.applicationContext as LeoApplication
        val coordinator = app.sessionCoordinator
        coordinator.onRequestDismissSurface = { finish() }

        return ComposeView(context).apply {
            setViewTreeLifecycleOwner(this@LeoVoiceInteractionSession)
            setViewTreeViewModelStoreOwner(this@LeoVoiceInteractionSession)
            setViewTreeSavedStateRegistryOwner(this@LeoVoiceInteractionSession)
            setContent {
                val prefs by app.preferencesRepository.preferences.collectAsStateWithLifecycle(LeoPreferences())
                val uiState by coordinator.uiState.collectAsStateWithLifecycle()
                LeoTheme(prefs = prefs) {
                    CompactAssistantPanel(
                        prefs = prefs,
                        uiState = uiState,
                        onMicToggle = { coordinator.toggleListening() },
                        onSubmitText = { coordinator.submitInput(it) },
                        onClarificationReply = { coordinator.submitInput(it, isClarificationAnswer = true) },
                        onConfirm = { coordinator.confirmPending() },
                        onCancel = { coordinator.cancelPending() },
                        onActionClick = { msgId, act -> coordinator.executeActionButton(act, msgId) },
                        onRequestPermissions = { _, _ ->
                            val openApp = Intent(context, MainActivity::class.java).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            launchFromSession(openApp)
                            finish()
                        },
                        onExpandToFullscreen = {
                            val openApp = Intent(context, MainActivity::class.java).apply {
                                putExtra(MainActivity.EXTRA_OPEN_ASSISTANT_SESSION, true)
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            launchFromSession(openApp)
                            finish()
                        },
                        onSearchScreen = {
                            val cachedShot = ScreenSearchBridge.consumeRecentAssistScreenshot()
                            if (cachedShot != null && !cachedShot.isRecycled) {
                                ScreenSearchBridge.setCapturing(true)
                                coordinator.endSession()
                                shareScreenshotOrFallback(app, cachedShot, recycleInput = true)
                            } else {
                                ScreenSearchBridge.setCapturing(true)
                                coordinator.endSession()
                                launchFromSession(
                                    Intent(context, ScreenSearchActivity::class.java).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                )
                                finish()
                            }
                        },
                        onOpenLensOcr = {
                            coordinator.endSession()
                            val (ok, _) = app.searchExecutor.launchGoogleLensOrReport()
                            if (!ok) {
                                launchFromSession(
                                    Intent(context, MainActivity::class.java).apply {
                                        action = MainActivity.ACTION_OPEN_OCR
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                )
                            }
                            finish()
                        },
                        onCollapseOrDismiss = {
                            coordinator.dismissSurface()
                        },
                        onUserInteraction = { coordinator.notifyUserInteraction() },
                        onInputActiveChanged = { coordinator.setUserInputActive(it) }
                    )
                }
            }
        }
    }

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        if (args?.getBoolean(LeoVoiceInteractionService.EXTRA_DIRECT_SCREEN_SEARCH, false) == true) {
            isDirectScreenSearch = true
        }
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

        if (isDirectScreenSearch) {
            directSearchTimeoutJob?.cancel()
            directSearchTimeoutJob = scope.launch {
                delay(2400L)
                if (!directSearchHandled) {
                    directSearchHandled = true
                    ScreenSearchBridge.setCapturing(false)
                    launchFromSession(
                        Intent(context, ScreenSearchActivity::class.java).apply {
                            putExtra(ScreenSearchActivity.EXTRA_SKIP_ASSIST_SESSION, true)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                        }
                    )
                    finish()
                }
            }
            return
        }

        val app = context.applicationContext as LeoApplication
        scope.launch {
            val prefs = app.preferencesRepository.preferences.first()
            if (prefs.autoListenOnSummon) {
                app.sessionCoordinator.startListeningIfPermitted()
            }
        }
    }

    override fun onHandleScreenshot(screenshot: Bitmap?) {
        super.onHandleScreenshot(screenshot)
        Log.i(
            "LeoVoiceAssist",
            "onHandleScreenshot isDirect=$isDirectScreenSearch bmp=${screenshot?.width}x${screenshot?.height}"
        )
        if (!isDirectScreenSearch) {
            ScreenSearchBridge.setAssistScreenshot(screenshot)
            return
        }
        if (directSearchHandled) return
        directSearchHandled = true
        directSearchTimeoutJob?.cancel()

        val app = context.applicationContext as LeoApplication
        if (screenshot == null || screenshot.isRecycled) {
            ScreenSearchBridge.setCapturing(false)
            launchFromSession(
                Intent(context, ScreenSearchActivity::class.java).apply {
                    putExtra(ScreenSearchActivity.EXTRA_SKIP_ASSIST_SESSION, true)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                }
            )
            finish()
            return
        }

        val copyBmp = runCatching { screenshot.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
        if (copyBmp == null) {
            ScreenSearchBridge.setCapturing(false)
            launchFromSession(
                Intent(context, ScreenSearchActivity::class.java).apply {
                    putExtra(ScreenSearchActivity.EXTRA_SKIP_ASSIST_SESSION, true)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
            finish()
            return
        }
        shareScreenshotOrFallback(app, copyBmp, recycleInput = true)
    }

    private fun shareScreenshotOrFallback(
        app: LeoApplication,
        bitmap: Bitmap,
        recycleInput: Boolean
    ) {
        scope.launch {
            try {
                val uri = ScreenSearchBridge.saveBitmapForLens(context, bitmap)
                if (recycleInput && !bitmap.isRecycled) {
                    runCatching { bitmap.recycle() }
                }
                ScreenSearchBridge.setCapturing(false)
                if (uri != null) {
                    val (ok, msg) = app.searchExecutor.searchImageInGoogleLens(
                        uri,
                        callerContext = context,
                        launcher = ::launchFromSession
                    )
                    Log.i("LeoVoiceAssist", "searchImageInGoogleLens ok=$ok msg=$msg")
                    if (ok) {
                        runCatching { hide() }
                        finish()
                        return@launch
                    }
                }
                launchFromSession(
                    Intent(context, ScreenSearchActivity::class.java).apply {
                        putExtra(ScreenSearchActivity.EXTRA_SKIP_ASSIST_SESSION, true)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                    }
                )
                finish()
            } catch (_: Throwable) {
                ScreenSearchBridge.setCapturing(false)
                finish()
            }
        }
    }

    private fun launchFromSession(intent: Intent): Boolean {
        val target = Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            startAssistantActivity(target)
            true
        }.getOrElse {
            runCatching {
                context.startActivity(target)
                true
            }.getOrDefault(false)
        }
    }

    override fun onHide() {
        directSearchTimeoutJob?.cancel()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        val app = context.applicationContext as LeoApplication
        if (!isDirectScreenSearch) {
            app.sessionCoordinator.endSession()
            ScreenSearchBridge.clearAssistScreenshot()
        }
        super.onHide()
    }

    override fun onDestroy() {
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        viewModelStore.clear()
        scope.cancel()
        super.onDestroy()
    }
}

/**
 * Exposes Leo's offline Vosk speech recognition through Android's RecognitionService contract.
 * Strictly zero network requests.
 */
class LeoRecognitionService : RecognitionService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collectJob: Job? = null

    override fun onStartListening(recognizerIntent: Intent?, listener: Callback) {
        val app = application as LeoApplication
        collectJob?.cancel()
        collectJob = scope.launch {
            app.speechCoordinator.listenState.collect { state ->
                when (state) {
                    is SpeechListenState.Listening -> {
                        listener.rmsChanged(state.audioLevel * 10f)
                        if (state.partialText.isNotBlank()) {
                            val b = Bundle().apply {
                                putStringArrayList(
                                    android.speech.SpeechRecognizer.RESULTS_RECOGNITION,
                                    arrayListOf(state.partialText)
                                )
                            }
                            listener.partialResults(b)
                        }
                    }
                    is SpeechListenState.Completed -> {
                        val b = Bundle().apply {
                            putStringArrayList(
                                android.speech.SpeechRecognizer.RESULTS_RECOGNITION,
                                arrayListOf(state.finalText)
                            )
                        }
                        listener.results(b)
                    }
                    is SpeechListenState.Error -> {
                        listener.error(android.speech.SpeechRecognizer.ERROR_NO_MATCH)
                    }
                    else -> Unit
                }
            }
        }
        listener.readyForSpeech(Bundle())
        scope.launch {
            val prefs = app.preferencesRepository.preferences.first()
            app.speechCoordinator.startListening(
                preferredEngine = prefs.speechEngine,
                localeTag = prefs.speechLocaleTag,
                timeoutSec = prefs.listeningTimeoutSec,
                showPartial = prefs.showPartialTranscription
            )
        }
    }

    override fun onCancel(listener: Callback) {
        collectJob?.cancel()
        (application as LeoApplication).speechCoordinator.resetToIdle()
    }

    override fun onStopListening(listener: Callback) {
        (application as LeoApplication).speechCoordinator.stopListening()
    }

    override fun onDestroy() {
        collectJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }
}
