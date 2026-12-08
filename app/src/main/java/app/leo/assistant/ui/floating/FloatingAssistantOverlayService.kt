package app.leo.assistant.ui.floating

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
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
import app.leo.assistant.R
import app.leo.assistant.assistant.service.LeoVoiceInteractionService
import app.leo.assistant.core.command.AndroidCommandEnvironment
import app.leo.assistant.ocr.ScreenSearchActivity
import app.leo.assistant.ocr.ScreenSearchBridge
import app.leo.assistant.reminders.LeoNotificationChannels
import app.leo.assistant.storage.LeoPreferences
import app.leo.assistant.storage.PreferredEdge
import app.leo.assistant.training.TrainingSnapshot
import app.leo.assistant.ui.MainActivity
import app.leo.assistant.ui.assistant.AssistantSheetActivity
import app.leo.assistant.ui.components.LeoBrandMark
import app.leo.assistant.ui.theme.LeoTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Optional floating Leo shortcut bubble & cross-app compact assistant panel.
 * Starts ONLY when user explicitly enables Floating Shortcut AND overlay permission is granted.
 */
class FloatingAssistantOverlayService :
    Service(),
    LifecycleOwner,
    ViewModelStoreOwner,
    SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    override val viewModelStore = ViewModelStore()

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var windowManager: WindowManager

    private var bubbleView: View? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var lastBubbleX: Int? = null
    private var lastBubbleY: Int? = null
    private var panelView: View? = null
    private var panelParams: WindowManager.LayoutParams? = null

    private var latestPrefs = LeoPreferences()

    override fun onCreate() {
        super.onCreate()
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        windowManager = getSystemService(WindowManager::class.java)

        LeoNotificationChannels.ensureCreated(this)
        val stopPending = PendingIntent.getService(
            this,
            601,
            Intent(this, FloatingAssistantOverlayService::class.java).apply { action = ACTION_HIDE_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openAppPending = PendingIntent.getActivity(
            this,
            602,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, LeoNotificationChannels.CHANNEL_SERVICES)
            .setSmallIcon(R.drawable.ic_leo_shortcut)
            .setContentTitle("Leo Floating Shortcut")
            .setContentText("Tap bubble to open Leo anywhere")
            .setOngoing(true)
            .setContentIntent(openAppPending)
            .addAction(0, "Disable", stopPending)
            .build()

        val fgsStarted = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIF_ID, notification)
            }
            true
        }.getOrDefault(false)
        if (!fgsStarted) {
            stopSelf()
            return
        }

        val app = application as LeoApplication
        serviceScope.launch {
            combine(
                app.preferencesRepository.preferences,
                app.sessionCoordinator.uiState,
                ScreenSearchBridge.isCapturing
            ) { prefs, ui, capturing ->
                Triple(prefs, ui.isInAppForeground, capturing)
            }.collectLatest { (prefs, inApp, capturing) ->
                latestPrefs = prefs
                if (!prefs.floatingShortcutEnabled || !Settings.canDrawOverlays(this@FloatingAssistantOverlayService)) {
                    stopSelf()
                    return@collectLatest
                }
                val shouldHideBubble = (prefs.autoHideShortcutInApp && inApp) || panelView != null || capturing
                if (shouldHideBubble) {
                    removeBubble()
                } else {
                    ensureBubbleShown(prefs)
                }
            }
        }
        serviceScope.launch {
            app.commandEnvironment.uiEvents.collect { evt ->
                if (evt == AndroidCommandEnvironment.EVENT_SEARCH_SCREEN && panelView != null) {
                    launchSearchScreenFromOverlay(app)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_HIDE_STOP -> {
                val app = application as LeoApplication
                serviceScope.launch {
                    app.preferencesRepository.update { it.copy(floatingShortcutEnabled = false) }
                    stopSelf()
                }
                return START_NOT_STICKY
            }
            ACTION_SHOW_PANEL -> {
                showPanel()
            }
        }
        return START_NOT_STICKY
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun ensureBubbleShown(prefs: LeoPreferences) {
        if (!Settings.canDrawOverlays(this)) return
        val sizePx = (prefs.shortcutSizeDp * resources.displayMetrics.density).toInt()
        val displayWidth = resources.displayMetrics.widthPixels

        if (bubbleView != null && bubbleParams != null) {
            bubbleParams?.apply {
                width = sizePx
                height = sizePx
            }
            runCatching { windowManager.updateViewLayout(bubbleView, bubbleParams) }
            return
        }

        val initialX = lastBubbleX ?: if (prefs.preferredEdge == PreferredEdge.RIGHT) {
            displayWidth - sizePx - 18
        } else {
            18
        }
        val initialY = lastBubbleY ?: (resources.displayMetrics.heightPixels / 2)

        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initialX.coerceIn(0, (displayWidth - sizePx).coerceAtLeast(0))
            y = initialY.coerceIn(80, (resources.displayMetrics.heightPixels - sizePx - 80).coerceAtLeast(80))
        }

        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop.coerceAtLeast(16)
        val view = object : FrameLayout(this) {
            override fun onInterceptTouchEvent(ev: MotionEvent?): Boolean = true
        }.apply {
            setViewTreeLifecycleOwner(this@FloatingAssistantOverlayService)
            setViewTreeViewModelStoreOwner(this@FloatingAssistantOverlayService)
            setViewTreeSavedStateRegistryOwner(this@FloatingAssistantOverlayService)

            val composeView = ComposeView(this@FloatingAssistantOverlayService).apply {
                setViewTreeLifecycleOwner(this@FloatingAssistantOverlayService)
                setViewTreeViewModelStoreOwner(this@FloatingAssistantOverlayService)
                setViewTreeSavedStateRegistryOwner(this@FloatingAssistantOverlayService)
                setContent {
                    val livePrefs by (application as LeoApplication).preferencesRepository.preferences
                        .collectAsStateWithLifecycle(prefs)
                    LeoTheme(prefs = livePrefs) {
                        val bubbleShape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp)
                        Surface(
                            modifier = Modifier
                                .fillMaxSize()
                                .alpha(livePrefs.shortcutOpacity),
                            shape = bubbleShape,
                            color = MaterialTheme.colorScheme.surface,
                            shadowElevation = 2.dp,
                            tonalElevation = 0.dp
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .border(1.dp, MaterialTheme.colorScheme.outline, bubbleShape)
                                    .background(MaterialTheme.colorScheme.surface, bubbleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                LeoBrandMark(size = (livePrefs.shortcutSizeDp * 0.56f).dp)
                            }
                        }
                    }
                }
            }
            addView(
                composeView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )

            var startRawX = 0f
            var startRawY = 0f
            var startX = 0
            var startY = 0
            var moved = false

            setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startRawX = event.rawX
                        startRawY = event.rawY
                        startX = params.x
                        startY = params.y
                        moved = false
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - startRawX).toInt()
                        val dy = (event.rawY - startRawY).toInt()
                        if (abs(dx) > touchSlop || abs(dy) > touchSlop) moved = true
                        if (moved) {
                            params.x = (startX + dx).coerceIn(0, (displayWidth - params.width).coerceAtLeast(0))
                            params.y = (startY + dy).coerceIn(80, (resources.displayMetrics.heightPixels - params.height - 80).coerceAtLeast(80))
                            lastBubbleX = params.x
                            lastBubbleY = params.y
                            runCatching { windowManager.updateViewLayout(this, params) }
                        }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!moved) {
                            onBubbleTapped()
                        } else if (latestPrefs.edgeSnappingEnabled) {
                            val mid = displayWidth / 2
                            params.x = if (params.x + params.width / 2 >= mid) {
                                displayWidth - params.width - 18
                            } else {
                                18
                            }
                            lastBubbleX = params.x
                            lastBubbleY = params.y
                            runCatching { windowManager.updateViewLayout(this, params) }
                        } else {
                            lastBubbleX = params.x
                            lastBubbleY = params.y
                        }
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> true
                    else -> false
                }
            }
        }

        runCatching {
            windowManager.addView(view, params)
            bubbleView = view
            bubbleParams = params
        }
    }

    private fun onBubbleTapped() {
        if (latestPrefs.floatingPanelEnabled && Settings.canDrawOverlays(this)) {
            showPanel()
        } else {
            val intent = Intent(this, AssistantSheetActivity::class.java).apply {
                action = AssistantSheetActivity.ACTION_SUMMON
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { startActivity(intent) }
        }
    }

    private fun showPanel() {
        if (panelView != null || !Settings.canDrawOverlays(this)) return
        removeBubble()

        val app = application as LeoApplication
        val coordinator = app.sessionCoordinator
        val dismissCallback: () -> Unit = { hidePanel() }
        coordinator.onRequestDismissSurface = dismissCallback

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            @Suppress("DEPRECATION")
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }

        val panelRoot = object : FrameLayout(this) {
            override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
                if (ev.action == MotionEvent.ACTION_OUTSIDE) {
                    coordinator.endSession()
                    hidePanel()
                    return true
                }
                return super.dispatchTouchEvent(ev)
            }

            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    coordinator.endSession()
                    hidePanel()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }
        panelRoot.apply {
            isFocusableInTouchMode = true
            setViewTreeLifecycleOwner(this@FloatingAssistantOverlayService)
            setViewTreeViewModelStoreOwner(this@FloatingAssistantOverlayService)
            setViewTreeSavedStateRegistryOwner(this@FloatingAssistantOverlayService)
            setOnApplyWindowInsetsListener { v, insets ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val imeBottom = insets.getInsets(WindowInsets.Type.ime()).bottom
                    val navBottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom
                    val targetY = if (imeBottom > 0) (imeBottom - navBottom).coerceAtLeast(0) else 0
                    if (params.y != targetY && v.isAttachedToWindow) {
                        params.y = targetY
                        runCatching { windowManager.updateViewLayout(v, params) }
                    }
                }
                insets
            }
            val composeView = ComposeView(this@FloatingAssistantOverlayService).apply {
                setViewTreeLifecycleOwner(this@FloatingAssistantOverlayService)
                setViewTreeViewModelStoreOwner(this@FloatingAssistantOverlayService)
                setViewTreeSavedStateRegistryOwner(this@FloatingAssistantOverlayService)
                setContent {
                    val prefs by app.preferencesRepository.preferences.collectAsStateWithLifecycle(latestPrefs)
                    val uiState by coordinator.uiState.collectAsStateWithLifecycle()
                    val trainSnap by app.trainer.state.collectAsStateWithLifecycle(TrainingSnapshot())
                    val suggestions = app.trainer.topContextualShortcuts(trainSnap, limit = 3)
                    LeoTheme(prefs = prefs) {
                        CompactAssistantPanel(
                            prefs = prefs,
                            uiState = uiState,
                            onMicToggle = { coordinator.toggleListening() },
                            onSubmitText = { coordinator.submitInput(it, isVoice = false) },
                            onClarificationReply = { coordinator.submitInput(it, isVoice = false, isClarificationAnswer = true) },
                            onConfirm = { coordinator.confirmPending() },
                            onCancel = { coordinator.cancelPending() },
                            onActionClick = { msgId, act -> coordinator.executeActionButton(act, msgId) },
                            onRequestPermissions = { _, _ ->
                                startActivity(Intent(this@FloatingAssistantOverlayService, AssistantSheetActivity::class.java).apply {
                                    action = AssistantSheetActivity.ACTION_SUMMON
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                })
                                hidePanelAfterLaunch()
                            },
                            onExpandToFullscreen = {
                                startActivity(Intent(this@FloatingAssistantOverlayService, MainActivity::class.java).apply {
                                    putExtra(MainActivity.EXTRA_OPEN_ASSISTANT_SESSION, true)
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                })
                                hidePanelAfterLaunch()
                            },
                            onSearchScreen = {
                                launchSearchScreenFromOverlay(app)
                            },
                            onOpenLensOcr = {
                                launchSearchScreenFromOverlay(app)
                            },
                            quickSuggestions = suggestions,
                            onCollapseOrDismiss = {
                                coordinator.endSession()
                                hidePanel()
                            },
                            onRequestKeyboardFocus = { enableInput ->
                                params.flags = if (enableInput) {
                                    params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
                                } else {
                                    params.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                }
                                // Must update WindowManager using the root WindowManager-attached panelRoot, not composeView!
                                if (panelRoot.isAttachedToWindow) {
                                    runCatching { windowManager.updateViewLayout(panelRoot, params) }
                                }
                                if (enableInput) {
                                    panelRoot.requestFocus()
                                    panelRoot.post {
                                        val imm = getSystemService(InputMethodManager::class.java)
                                        imm?.showSoftInput(panelRoot, InputMethodManager.SHOW_IMPLICIT)
                                    }
                                } else {
                                    params.y = 0
                                    if (panelRoot.isAttachedToWindow) {
                                        runCatching { windowManager.updateViewLayout(panelRoot, params) }
                                    }
                                }
                            },
                            onDownloadSpeechPack = { coordinator.downloadAndroidSpeechPack() },
                            onUserInteraction = { coordinator.notifyUserInteraction() },
                            onInputActiveChanged = { coordinator.setUserInputActive(it) },
                            modifier = Modifier.navigationBarsPadding()
                        )
                    }
                }
            }
            addView(
                composeView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                )
            )
        }

        runCatching {
            windowManager.addView(panelRoot, params)
            panelView = panelRoot
            panelParams = params
            isPanelActive = true
            if (latestPrefs.autoListenOnSummon) {
                coordinator.startListeningIfPermitted()
            }
        }
    }

    private fun launchSearchScreenFromOverlay(app: LeoApplication) {
        ScreenSearchBridge.setCapturing(true)
        app.sessionCoordinator.endSession()
        if (LeoVoiceInteractionService.isReady()) {
            // Dismiss the overlay immediately so SystemUI captures the app underneath cleanly.
            hidePanel(restoreBubble = false)
            Handler(Looper.getMainLooper()).postDelayed({
                if (!LeoVoiceInteractionService.requestDirectScreenSearch()) {
                    val fallbackIntent = Intent(this, ScreenSearchActivity::class.java).apply {
                        putExtra(ScreenSearchActivity.EXTRA_SKIP_ASSIST_SESSION, true)
                        putExtra(ScreenSearchActivity.EXTRA_PRE_CAPTURE_DELAY_MS, 260L)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                    }
                    if (!runCatching { startActivity(fallbackIntent); true }.getOrDefault(false)) {
                        ScreenSearchBridge.setCapturing(false)
                    }
                }
            }, 160L)
            return
        }

        val capIntent = Intent(this, ScreenSearchActivity::class.java).apply {
            putExtra(ScreenSearchActivity.EXTRA_PRE_CAPTURE_DELAY_MS, 320L)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        }
        // Start ScreenSearchActivity while panelView (TYPE_APPLICATION_OVERLAY) is still attached
        // so Android 14+ BAL permits the launch, then remove panelView well before capture starts.
        val launched = runCatching {
            startActivity(capIntent)
            true
        }.getOrDefault(false)
        if (launched) {
            hidePanelAfterLaunch(restoreBubble = false, delayMs = 80L)
        } else {
            ScreenSearchBridge.setCapturing(false)
            hidePanel(restoreBubble = false)
        }
    }

    private fun hidePanelAfterLaunch(restoreBubble: Boolean = true, delayMs: Long = 80L) {
        Handler(Looper.getMainLooper()).postDelayed({
            hidePanel(restoreBubble = restoreBubble)
        }, delayMs)
    }

    private fun hidePanel(restoreBubble: Boolean = true) {
        panelView?.let { runCatching { windowManager.removeView(it) } }
        panelView = null
        panelParams = null
        isPanelActive = false
        (application as? LeoApplication)?.sessionCoordinator?.onRequestDismissSurface = null
        if (restoreBubble && latestPrefs.floatingShortcutEnabled && Settings.canDrawOverlays(this)) {
            ensureBubbleShown(latestPrefs)
        }
    }

    private fun removeBubble() {
        bubbleParams?.let {
            lastBubbleX = it.x
            lastBubbleY = it.y
        }
        bubbleView?.let { runCatching { windowManager.removeView(it) } }
        bubbleView = null
        bubbleParams = null
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        removeBubble()
        panelView?.let { runCatching { windowManager.removeView(it) } }
        panelView = null
        isPanelActive = false
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        viewModelStore.clear()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_HIDE_STOP = "app.leo.assistant.OVERLAY_STOP"
        const val ACTION_SHOW_PANEL = "app.leo.assistant.OVERLAY_SHOW_PANEL"
        private const val NOTIF_ID = 8421

        @Volatile
        var isPanelActive: Boolean = false

        fun syncWithPreferences(context: Context, prefs: LeoPreferences) {
            if (prefs.floatingShortcutEnabled && Settings.canDrawOverlays(context)) {
                runCatching {
                    context.startForegroundService(Intent(context, FloatingAssistantOverlayService::class.java))
                }
            } else {
                runCatching {
                    context.stopService(Intent(context, FloatingAssistantOverlayService::class.java))
                }
            }
        }
    }
}
