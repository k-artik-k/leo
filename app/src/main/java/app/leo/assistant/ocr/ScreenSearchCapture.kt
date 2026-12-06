package app.leo.assistant.ocr

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.leo.assistant.LeoApplication
import app.leo.assistant.R
import app.leo.assistant.assistant.activation.RoleAssistantHelper
import app.leo.assistant.assistant.service.LeoVoiceInteractionService
import app.leo.assistant.reminders.LeoNotificationChannels
import app.leo.assistant.storage.LeoPreferences
import app.leo.assistant.ui.theme.LeoTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.lang.ref.WeakReference
import kotlin.coroutines.resume

data class ScreenScanOutcome(
    val snapshotUri: Uri? = null,
    val error: String? = null,
    val projectionExpired: Boolean = false,
    val lensLaunched: Boolean = false
)

/**
 * Shared coordinator for zero-overlap floating bubble suppression, VoiceInteraction assist
 * screenshots, and temporary JPEG snapshot export into Google Lens.
 */
object ScreenSearchBridge {
    private val _isCapturing = MutableStateFlow(false)
    val isCapturing: StateFlow<Boolean> = _isCapturing.asStateFlow()

    @Volatile
    private var assistBitmap: Bitmap? = null

    @Volatile
    private var assistBitmapCapturedAtMs: Long = 0L

    fun setCapturing(active: Boolean) {
        _isCapturing.value = active
    }

    @Synchronized
    fun setAssistScreenshot(rawBitmap: Bitmap?) {
        clearAssistScreenshot()
        if (rawBitmap == null || rawBitmap.isRecycled) return
        val software = runCatching { rawBitmap.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull() ?: return
        assistBitmap = software
        assistBitmapCapturedAtMs = System.currentTimeMillis()
    }

    @Synchronized
    fun consumeRecentAssistScreenshot(maxAgeMs: Long = 45_000L): Bitmap? {
        val bmp = assistBitmap
        val age = System.currentTimeMillis() - assistBitmapCapturedAtMs
        assistBitmap = null
        assistBitmapCapturedAtMs = 0L
        if (bmp == null || bmp.isRecycled || age > maxAgeMs) {
            runCatching { bmp?.recycle() }
            return null
        }
        return bmp
    }

    @Synchronized
    fun clearAssistScreenshot() {
        val prev = assistBitmap
        assistBitmap = null
        assistBitmapCapturedAtMs = 0L
        if (prev != null && !prev.isRecycled) {
            runCatching { prev.recycle() }
        }
    }

    suspend fun saveBitmapForLens(context: Context, bitmap: Bitmap): Uri? = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, "screen_search").apply { mkdirs() }
            dir.listFiles()?.forEach { old -> runCatching { old.delete() } }
            val outFile = File(dir, "screen_snap_${System.currentTimeMillis()}.jpg")
            FileOutputStream(outFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 92, fos)
                fos.flush()
            }
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
        }.getOrNull()
    }
}

/**
 * Sanctioned Android 11+ AccessibilityService enabling zero-prompt Search screen snapshots
 * (never shows "Start recording or casting?" after the user enables it once in Android Settings).
 * Never inspects window contents or receives accessibility events.
 */
class LeoScreenAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        serviceInfo = (serviceInfo ?: AccessibilityServiceInfo()).apply {
            feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            flags = AccessibilityServiceInfo.DEFAULT
            eventTypes = 0
        }
        instanceRef = WeakReference(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intentionally unused: zero event reading.
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        instanceRef = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instanceRef = null
        super.onDestroy()
    }

    suspend fun captureBitmap(): Result<Bitmap> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return Result.failure(IllegalStateException("Accessibility screenshots require Android 11+."))
        }
        return suspendCancellableCoroutine { cont ->
            runCatching {
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    mainExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            val hb = screenshot.hardwareBuffer
                            val soft = try {
                                val hw = Bitmap.wrapHardwareBuffer(hb, screenshot.colorSpace)
                                try {
                                    hw?.copy(Bitmap.Config.ARGB_8888, false)
                                } finally {
                                    runCatching { hw?.recycle() }
                                }
                            } catch (_: Throwable) {
                                null
                            } finally {
                                runCatching { hb.close() }
                            }
                            if (cont.isActive) {
                                if (soft != null) {
                                    cont.resume(Result.success(soft))
                                } else {
                                    cont.resume(Result.failure(IllegalStateException("Could not read screenshot buffer.")))
                                }
                            } else {
                                runCatching { soft?.recycle() }
                            }
                        }

                        override fun onFailure(errorCode: Int) {
                            if (cont.isActive) {
                                cont.resume(Result.failure(IllegalStateException("Screenshot failed (code $errorCode).")))
                            }
                        }
                    }
                )
            }.onFailure { err ->
                if (cont.isActive) cont.resume(Result.failure(err))
            }
        }
    }

    companion object {
        @Volatile
        private var instanceRef: WeakReference<LeoScreenAccessibilityService>? = null

        fun instance(): LeoScreenAccessibilityService? = instanceRef?.get()

        fun isConnected(): Boolean = instanceRef?.get() != null

        fun createSettingsIntent(context: Context): Intent {
            val compName = ComponentName(context, LeoScreenAccessibilityService::class.java).flattenToString()
            val args = Bundle().apply {
                putString(":settings:fragment_args_key", compName)
            }
            return Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                putExtra(":settings:fragment_args_key", compName)
                putExtra(":settings:show_fragment_args", args)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }
}

/**
 * Android 14 mediaProjection foreground service.
 * Keeps a single VirtualDisplay alive with `surface = null` when idle so subsequent
 * "Search screen" taps can re-attach without releasing the display.
 */
class ScreenCaptureService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var timeoutRunnable: Runnable? = null

    private var reusableDisplay: VirtualDisplay? = null
    private var reusableReader: ImageReader? = null
    private var readerWidth: Int = 0
    private var readerHeight: Int = 0
    @Volatile
    private var awaitingFrame: Boolean = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_PROJECTION) {
            teardownProjection()
            ScreenSearchBridge.setCapturing(false)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        ensureForegroundStarted()

        val isRecapture = intent?.action == ACTION_RECAPTURE
        if (isRecapture) {
            val existing = activeProjection
            if (existing == null) {
                finishRequestWithError("Screen capture expired.", expired = true)
                return START_NOT_STICKY
            }
            mainHandler.postDelayed({ captureSingleFrame(existing) }, 280L)
            return START_NOT_STICKY
        }

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        val dataIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }

        if (resultCode == 0 || dataIntent == null) {
            finishRequestWithError("Screen capture permission was not granted.")
            ScreenSearchBridge.setCapturing(false)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val mpm = getSystemService(MediaProjectionManager::class.java)
        val projection = runCatching { mpm?.getMediaProjection(resultCode, dataIntent) }.getOrNull()
        if (projection == null) {
            finishRequestWithError("Could not start screen capture.")
            ScreenSearchBridge.setCapturing(false)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        teardownProjection()
        activeProjection = projection
        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                cleanupVirtualDisplayAndReader()
                activeProjection = null
                awaitingFrame = false
                timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
                timeoutRunnable = null
                ScreenSearchBridge.setCapturing(false)
                activeCallback?.invoke(ScreenScanOutcome(error = "Screen capture stopped.", projectionExpired = true))
                activeCallback = null
                runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
                stopSelf()
            }
        }, mainHandler)

        // Wait briefly so Android's consent dialog and Leo panel disappear before snapping
        mainHandler.postDelayed({
            val live = activeProjection ?: return@postDelayed
            captureSingleFrame(live)
        }, 500L)

        return START_NOT_STICKY
    }

    private fun ensureForegroundStarted() {
        LeoNotificationChannels.ensureCreated(this)
        val stopPending = PendingIntent.getService(
            this,
            8426,
            Intent(this, ScreenCaptureService::class.java).apply { action = ACTION_STOP_PROJECTION },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, LeoNotificationChannels.CHANNEL_SERVICES)
            .setSmallIcon(R.drawable.ic_leo_shortcut)
            .setContentTitle("Leo Search Screen Ready")
            .setContentText("Tap Stop anytime to end screen capture")
            .setOngoing(true)
            .addAction(0, "Stop", stopPending)
            .build()

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            } else {
                startForeground(NOTIF_ID, notification)
            }
        }
    }

    private fun resolveRealScreenMetrics(): Triple<Int, Int, Int> {
        val wm = getSystemService(WindowManager::class.java)
        val density = resources.displayMetrics.densityDpi.coerceAtLeast(160)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && wm != null) {
            val bounds = wm.maximumWindowMetrics.bounds
            if (bounds.width() > 0 && bounds.height() > 0) {
                return Triple(bounds.width(), bounds.height(), density)
            }
        }
        val dm = resources.displayMetrics
        return Triple(dm.widthPixels.coerceAtLeast(480), dm.heightPixels.coerceAtLeast(800), density)
    }

    private fun ensureReaderAndDisplay(projection: MediaProjection, width: Int, height: Int, density: Int): ImageReader? {
        if (reusableReader != null && readerWidth == width && readerHeight == height && reusableDisplay != null) {
            runCatching {
                while (true) {
                    val stale = reusableReader?.acquireLatestImage() ?: break
                    stale.close()
                }
            }
            return reusableReader
        }

        reusableReader?.let { runCatching { it.close() } }
        val newReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        newReader.setOnImageAvailableListener({ r ->
            if (!awaitingFrame) {
                runCatching { r.acquireLatestImage()?.close() }
                return@setOnImageAvailableListener
            }
            val image = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
            awaitingFrame = false
            timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            timeoutRunnable = null

            val bitmap: Bitmap? = try {
                val plane = image.planes[0]
                val buffer = plane.buffer
                buffer.rewind()
                val pixelStride = plane.pixelStride.coerceAtLeast(4)
                val rowStride = plane.rowStride
                val rowPadding = (rowStride - pixelStride * readerWidth).coerceAtLeast(0)
                val bufWidth = (readerWidth + rowPadding / pixelStride).coerceAtLeast(readerWidth)
                val full = Bitmap.createBitmap(bufWidth, readerHeight, Bitmap.Config.ARGB_8888)
                full.copyPixelsFromBuffer(buffer)
                Bitmap.createBitmap(full, 0, 0, readerWidth, readerHeight).also {
                    if (it !== full) full.recycle()
                }
            } catch (_: Throwable) {
                null
            } finally {
                image.close()
                runCatching { reusableDisplay?.surface = null }
            }

            if (bitmap == null) {
                finishRequestWithError("Failed to read screen frame.")
                return@setOnImageAvailableListener
            }

            serviceScope.launch {
                val savedUri = ScreenSearchBridge.saveBitmapForLens(this@ScreenCaptureService, bitmap)
                bitmap.recycle()
                if (savedUri != null) {
                    val app = application as LeoApplication
                    val (ok, msg) = app.searchExecutor.searchImageInGoogleLens(savedUri, callerContext = this@ScreenCaptureService)
                    ScreenSearchBridge.setCapturing(false)
                    if (ok) {
                        activeCallback?.invoke(ScreenScanOutcome(snapshotUri = savedUri, lensLaunched = true))
                    } else {
                        activeCallback?.invoke(ScreenScanOutcome(snapshotUri = savedUri, error = msg, lensLaunched = false))
                    }
                } else {
                    ScreenSearchBridge.setCapturing(false)
                    activeCallback?.invoke(ScreenScanOutcome(error = "Could not save temporary snapshot."))
                }
                activeCallback = null
            }
        }, mainHandler)

        readerWidth = width
        readerHeight = height
        reusableReader = newReader

        val existingVd = reusableDisplay
        if (existingVd != null) {
            val resizedOk = runCatching {
                existingVd.resize(width, height, density)
                true
            }.getOrDefault(false)
            if (resizedOk) return newReader
            runCatching { existingVd.release() }
            reusableDisplay = null
        }

        val vd = runCatching {
            projection.createVirtualDisplay(
                "LeoSearchScreen",
                width,
                height,
                density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                newReader.surface,
                null,
                mainHandler
            )
        }.getOrNull()

        if (vd == null) {
            runCatching { newReader.close() }
            reusableReader = null
            return null
        }
        reusableDisplay = vd
        return newReader
    }

    private fun captureSingleFrame(projection: MediaProjection) {
        val (rawW, rawH, density) = resolveRealScreenMetrics()
        val width = (rawW and 1.inv()).coerceAtLeast(480)
        val height = (rawH and 1.inv()).coerceAtLeast(800)

        timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        val timeout = Runnable {
            if (awaitingFrame) {
                awaitingFrame = false
                runCatching { reusableDisplay?.surface = null }
                ScreenSearchBridge.setCapturing(false)
                finishRequestWithError("Snapshot timed out. Try again.", expired = true)
                teardownProjection()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        timeoutRunnable = timeout
        mainHandler.postDelayed(timeout, 4000L)

        val reader = ensureReaderAndDisplay(projection, width, height, density)
        if (reader == null) {
            awaitingFrame = false
            timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            timeoutRunnable = null
            teardownProjection()
            ScreenSearchBridge.setCapturing(false)
            finishRequestWithError("Capture token expired.", expired = true)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        awaitingFrame = true
        runCatching {
            reusableDisplay?.surface = reader.surface
            // Trigger fresh frame composite even on completely static screens
            reusableDisplay?.resize(width, height, density)
        }.onFailure {
            awaitingFrame = false
            timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            timeoutRunnable = null
            teardownProjection()
            ScreenSearchBridge.setCapturing(false)
            finishRequestWithError("Capture token expired.", expired = true)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun finishRequestWithError(msg: String, expired: Boolean = false) {
        awaitingFrame = false
        timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        timeoutRunnable = null
        ScreenSearchBridge.setCapturing(false)
        activeCallback?.invoke(ScreenScanOutcome(error = msg, projectionExpired = expired))
        activeCallback = null
    }

    private fun cleanupVirtualDisplayAndReader() {
        runCatching { reusableDisplay?.release() }
        reusableDisplay = null
        runCatching { reusableReader?.close() }
        reusableReader = null
        readerWidth = 0
        readerHeight = 0
    }

    private fun teardownProjection() {
        awaitingFrame = false
        cleanupVirtualDisplayAndReader()
        val p = activeProjection
        activeProjection = null
        runCatching { p?.stop() }
    }

    override fun onDestroy() {
        timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        teardownProjection()
        activeCallback = null
        ScreenSearchBridge.setCapturing(false)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val ACTION_RECAPTURE = "app.leo.assistant.ACTION_RECAPTURE"
        const val ACTION_STOP_PROJECTION = "app.leo.assistant.ACTION_STOP_PROJECTION"
        private const val NOTIF_ID = 8425

        @Volatile
        var activeProjection: MediaProjection? = null

        @Volatile
        var activeCallback: ((ScreenScanOutcome) -> Unit)? = null

        fun hasReusableProjection(): Boolean = activeProjection != null
    }
}

/**
 * Classic Google Assistant "Search screen":
 * 1) Assistant OS screenshot (when invoked via Digital Assistant) -> instant zero prompt
 * 2) Leo Instant Screen Search Accessibility Service -> instant zero prompt everywhere
 * 3) Active session MediaProjection reuse -> instant zero re-prompt
 * 4) Clear one-time Accessibility setup card or per-session OS consent
 */
class ScreenSearchActivity : ComponentActivity() {

    private var triggerSignal = mutableIntStateOf(0)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        triggerSignal.intValue++
    }

    @OptIn(ExperimentalLayoutApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ScreenSearchBridge.setCapturing(true)
        val app = application as LeoApplication
        val mpm = getSystemService(MediaProjectionManager::class.java)

        setContent {
            val prefs by app.preferencesRepository.preferences.collectAsStateWithLifecycle(LeoPreferences())
            val lifecycleOwner = LocalLifecycleOwner.current
            val roleHelper = remember { RoleAssistantHelper(this@ScreenSearchActivity) }
            var errorMessage by remember { mutableStateOf<String?>(null) }
            var showDirectSetupSheet by remember { mutableStateOf(false) }
            var openedAccessibilityForSetup by remember { mutableStateOf(false) }
            var openedRoleForSetup by remember { mutableStateOf(false) }
            var requestAttempt by remember { mutableIntStateOf(0) }
            val extTrigger = triggerSignal.intValue

            DisposableEffect(lifecycleOwner) {
                val obs = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        val accReady = openedAccessibilityForSetup && LeoScreenAccessibilityService.isConnected()
                        val roleReady = openedRoleForSetup && (LeoVoiceInteractionService.isReady() || roleHelper.isDefaultAssistant())
                        openedAccessibilityForSetup = false
                        openedRoleForSetup = false
                        if (accReady || roleReady) {
                            showDirectSetupSheet = false
                            errorMessage = null
                            requestAttempt++
                        }
                    }
                }
                lifecycleOwner.lifecycle.addObserver(obs)
                onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
            }

            lateinit var launchConsentPrompt: () -> Unit

            val roleSetupLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartActivityForResult()
            ) {
                if (LeoVoiceInteractionService.isReady() || roleHelper.isDefaultAssistant()) {
                    showDirectSetupSheet = false
                    errorMessage = null
                    requestAttempt++
                }
            }

            val captureLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartActivityForResult()
            ) { res ->
                val data = res.data
                if (res.resultCode == RESULT_OK && data != null) {
                    ScreenSearchBridge.setCapturing(true)
                    ScreenCaptureService.activeCallback = { result ->
                        ScreenSearchBridge.setCapturing(false)
                        if (result.snapshotUri != null) {
                            val launched = result.lensLaunched ||
                                app.searchExecutor.searchImageInGoogleLens(result.snapshotUri, callerContext = this@ScreenSearchActivity).first
                            if (launched) {
                                finishAndRemoveTask()
                            } else {
                                errorMessage = result.error ?: "Google Lens unavailable on this device."
                            }
                        } else {
                            errorMessage = result.error ?: "Could not capture screen."
                        }
                    }
                    val svcIntent = Intent(this, ScreenCaptureService::class.java).apply {
                        putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, res.resultCode)
                        putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data)
                    }
                    val started = runCatching {
                        startForegroundService(svcIntent)
                        true
                    }.onFailure { err ->
                        ScreenCaptureService.activeCallback = null
                        ScreenSearchBridge.setCapturing(false)
                        errorMessage = "Could not start capture: ${err.message}"
                    }.getOrDefault(false)
                    if (started) {
                        Handler(Looper.getMainLooper()).post {
                            runCatching { moveTaskToBack(true) }
                        }
                    }
                } else {
                    ScreenSearchBridge.setCapturing(false)
                    finishAndRemoveTask()
                }
            }

            launchConsentPrompt = {
                showDirectSetupSheet = false
                val capIntent = mpm?.createScreenCaptureIntent()
                if (capIntent != null) {
                    captureLauncher.launch(capIntent)
                } else {
                    ScreenSearchBridge.setCapturing(false)
                    errorMessage = "Screen capture unavailable."
                }
            }

            LaunchedEffect(requestAttempt, extTrigger) {
                ScreenSearchBridge.setCapturing(true)
                val preDelayMs = intent?.getLongExtra(EXTRA_PRE_CAPTURE_DELAY_MS, 240L) ?: 240L

                // 1. VoiceInteractionSession OS screenshot -> instant zero prompt
                val assistBmp = ScreenSearchBridge.consumeRecentAssistScreenshot()
                if (assistBmp != null) {
                    val uri = ScreenSearchBridge.saveBitmapForLens(this@ScreenSearchActivity, assistBmp)
                    assistBmp.recycle()
                    ScreenSearchBridge.setCapturing(false)
                    if (uri != null) {
                        val (ok, msg) = app.searchExecutor.searchImageInGoogleLens(uri, callerContext = this@ScreenSearchActivity)
                        if (ok) {
                            finishAndRemoveTask()
                            return@LaunchedEffect
                        } else {
                            errorMessage = msg
                            return@LaunchedEffect
                        }
                    }
                }

                // 2. Active Default Digital Assistant VoiceInteraction session -> OS screenshot without Restricted Setting lock
                val skipAssist = intent?.getBooleanExtra(EXTRA_SKIP_ASSIST_SESSION, false) == true
                if (!skipAssist && LeoVoiceInteractionService.isReady()) {
                    delay(preDelayMs.coerceAtLeast(180L))
                    if (LeoVoiceInteractionService.requestDirectScreenSearch()) {
                        finishAndRemoveTask()
                        return@LaunchedEffect
                    }
                }

                // 3. Enabled Accessibility takeScreenshot() (Android 11+) -> instant zero prompt without losing foreground BAL
                val accService = LeoScreenAccessibilityService.instance()
                if (accService != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    delay(preDelayMs)
                    var snapRes = accService.captureBitmap()
                    if (snapRes.isFailure) {
                        // Android rate-limits consecutive takeScreenshot() calls (~1s interval); retry once cleanly
                        delay(750L)
                        snapRes = accService.captureBitmap()
                    }
                    val bmp = snapRes.getOrNull()
                    if (bmp != null) {
                        val uri = ScreenSearchBridge.saveBitmapForLens(this@ScreenSearchActivity, bmp)
                        bmp.recycle()
                        ScreenSearchBridge.setCapturing(false)
                        if (uri != null) {
                            val (ok, msg) = app.searchExecutor.searchImageInGoogleLens(uri, callerContext = this@ScreenSearchActivity)
                            val finalOk = if (!ok) {
                                app.searchExecutor.searchImageInGoogleLens(uri, callerContext = accService).first
                            } else true
                            if (finalOk) {
                                finishAndRemoveTask()
                                return@LaunchedEffect
                            } else {
                                errorMessage = msg
                                return@LaunchedEffect
                            }
                        } else {
                            errorMessage = "Could not save screen snapshot."
                            return@LaunchedEffect
                        }
                    } else {
                        ScreenSearchBridge.setCapturing(false)
                        errorMessage = snapRes.exceptionOrNull()?.message ?: "Screen capture failed. Try again."
                        return@LaunchedEffect
                    }
                }

                // 4. Active MediaProjection session reuse -> zero re-prompt
                if (ScreenCaptureService.hasReusableProjection()) {
                    ScreenCaptureService.activeCallback = { result ->
                        if (result.snapshotUri != null) {
                            ScreenSearchBridge.setCapturing(false)
                            val launched = result.lensLaunched ||
                                app.searchExecutor.searchImageInGoogleLens(result.snapshotUri, callerContext = this@ScreenSearchActivity).first
                            if (launched) {
                                finishAndRemoveTask()
                            } else {
                                errorMessage = result.error ?: "Google Lens unavailable on this device."
                            }
                        } else if (result.projectionExpired) {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !LeoScreenAccessibilityService.isConnected()) {
                                ScreenSearchBridge.setCapturing(false)
                                showDirectSetupSheet = true
                            } else {
                                launchConsentPrompt()
                            }
                        } else {
                            ScreenSearchBridge.setCapturing(false)
                            errorMessage = result.error ?: "Could not capture screen."
                        }
                    }
                    val recapture = Intent(this@ScreenSearchActivity, ScreenCaptureService::class.java).apply {
                        action = ScreenCaptureService.ACTION_RECAPTURE
                    }
                    val started = runCatching {
                        startForegroundService(recapture)
                        true
                    }.getOrDefault(false)
                    if (started) {
                        Handler(Looper.getMainLooper()).post {
                            runCatching { moveTaskToBack(true) }
                        }
                    } else {
                        launchConsentPrompt()
                    }
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    // Offer Default Assistant (zero Restricted Setting) + 1-tap Capture Once + sideload Accessibility steps
                    ScreenSearchBridge.setCapturing(false)
                    showDirectSetupSheet = true
                } else {
                    launchConsentPrompt()
                }
            }

            if (showDirectSetupSheet && errorMessage == null) {
                LeoTheme(prefs = prefs) {
                    val sheetShape = RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp)
                    val btnShape = RoundedCornerShape(6.dp)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                            .imePadding(),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        Surface(
                            shape = sheetShape,
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, MaterialTheme.colorScheme.outline, sheetShape)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Search screen", style = MaterialTheme.typography.titleLarge)
                                    IconButton(onClick = { finishAndRemoveTask() }) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Close")
                                    }
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Choose how Leo snaps your screen cleanly without Android's 'Restricted setting' lock:",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (!roleHelper.isDefaultAssistant()) {
                                        Button(
                                            shape = btnShape,
                                            onClick = {
                                                openedRoleForSetup = true
                                                val roleIntent = roleHelper.createRequestAssistantRoleIntent()
                                                if (roleIntent != null) {
                                                    roleSetupLauncher.launch(roleIntent)
                                                } else {
                                                    startActivity(roleHelper.createVoiceInputSettingsIntent())
                                                }
                                            }
                                        ) {
                                            Text("Set Default Assistant")
                                        }
                                    }
                                    OutlinedButton(
                                        shape = btnShape,
                                        onClick = { launchConsentPrompt() }
                                    ) {
                                        Text("Capture Once")
                                    }
                                }
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = "Or use Accessibility service (if greyed out / 'Restricted setting' on sideloaded APK, open App Info -> 3 dots -> Allow restricted settings first):",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        shape = btnShape,
                                        onClick = {
                                            openedAccessibilityForSetup = true
                                            runCatching {
                                                startActivity(
                                                    Intent(
                                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                        Uri.parse("package:$packageName")
                                                    ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                                                )
                                            }
                                        }
                                    ) {
                                        Text("1. App Info")
                                    }
                                    OutlinedButton(
                                        shape = btnShape,
                                        onClick = {
                                            openedAccessibilityForSetup = true
                                            runCatching {
                                                startActivity(LeoScreenAccessibilityService.createSettingsIntent(this@ScreenSearchActivity))
                                            }
                                        }
                                    ) {
                                        Text("2. Accessibility")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (errorMessage != null) {
                LeoTheme(prefs = prefs) {
                    val sheetShape = RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp)
                    val btnShape = RoundedCornerShape(6.dp)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                            .imePadding(),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        Surface(
                            shape = sheetShape,
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, MaterialTheme.colorScheme.outline, sheetShape)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Search screen", style = MaterialTheme.typography.titleLarge)
                                    IconButton(onClick = { finishAndRemoveTask() }) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Close")
                                    }
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = errorMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        shape = btnShape,
                                        onClick = {
                                            errorMessage = null
                                            requestAttempt++
                                        }
                                    ) {
                                        Text("Try again")
                                    }
                                    OutlinedButton(
                                        shape = btnShape,
                                        onClick = { launchConsentPrompt() }
                                    ) {
                                        Text("Capture Screen")
                                    }
                                    OutlinedButton(
                                        shape = btnShape,
                                        onClick = {
                                            app.searchExecutor.launchGoogleLensOrReport()
                                            finishAndRemoveTask()
                                        }
                                    ) {
                                        Text("Open Lens")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        if (isFinishing) {
            ScreenSearchBridge.setCapturing(false)
        }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_PRE_CAPTURE_DELAY_MS = "extra_pre_capture_delay_ms"
        const val EXTRA_SKIP_ASSIST_SESSION = "extra_skip_assist_session"
    }
}
