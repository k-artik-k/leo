package app.leo.assistant.ocr

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.PendingIntent
import android.app.Service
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.leo.assistant.LeoApplication
import app.leo.assistant.R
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
    val projectionExpired: Boolean = false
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
        val software = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && rawBitmap.config == Bitmap.Config.HARDWARE) {
            runCatching { rawBitmap.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
        } else {
            runCatching { rawBitmap.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
        } ?: return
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
    }
}

/**
 * Android 14 mediaProjection foreground service.
 * Keeps a single VirtualDisplay alive with `surface = null` when idle so subsequent
 * "Search screen" taps snap immediately via surface re-attachment without killing the
 * Android 14 MediaProjection session or re-prompting "Start now?".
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
            .setContentText("Tap Stop anytime to end quick screen capture")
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
            // Drain any stale queued frame before arming the next capture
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
                // Detach surface instead of releasing VirtualDisplay so Android 14 keeps MediaProjection alive!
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
                        activeCallback?.invoke(ScreenScanOutcome(snapshotUri = savedUri))
                    } else {
                        activeCallback?.invoke(ScreenScanOutcome(error = msg))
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
 * Priority order:
 * 1) System Assistant screenshot (`VoiceInteractionSession.onHandleScreenshot`) — zero prompt
 * 2) Optional Accessibility screenshot (`LeoScreenAccessibilityService`) — zero prompt
 * 3) Active session `MediaProjection` reusable `VirtualDisplay` — zero re-prompt
 * 4) Initial OS `MediaProjection` consent prompt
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
            var errorMessage by remember { mutableStateOf<String?>(null) }
            var requestAttempt by remember { mutableIntStateOf(0) }
            val extTrigger = triggerSignal.intValue

            lateinit var launchConsentPrompt: () -> Unit

            val captureLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartActivityForResult()
            ) { res ->
                val data = res.data
                if (res.resultCode == RESULT_OK && data != null) {
                    ScreenSearchBridge.setCapturing(true)
                    ScreenCaptureService.activeCallback = { result ->
                        ScreenSearchBridge.setCapturing(false)
                        if (result.snapshotUri != null) {
                            finishAndRemoveTask()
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

                // 1. VoiceInteractionSession OS-supplied screenshot (if available) -> instant zero prompt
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

                // 2. Enabled Accessibility takeScreenshot() (Android 11+) -> instant zero prompt
                val accService = LeoScreenAccessibilityService.instance()
                if (accService != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    runCatching { moveTaskToBack(true) }
                    delay(340L)
                    val snapRes = accService.captureBitmap()
                    val bmp = snapRes.getOrNull()
                    if (bmp != null) {
                        val uri = ScreenSearchBridge.saveBitmapForLens(this@ScreenSearchActivity, bmp)
                        bmp.recycle()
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
                }

                // 3. Active MediaProjection session reuse -> zero re-prompt
                if (ScreenCaptureService.hasReusableProjection()) {
                    ScreenCaptureService.activeCallback = { result ->
                        if (result.snapshotUri != null) {
                            ScreenSearchBridge.setCapturing(false)
                            finishAndRemoveTask()
                        } else if (result.projectionExpired) {
                            launchConsentPrompt()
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
                } else {
                    launchConsentPrompt()
                }
            }

            if (errorMessage != null) {
                LeoTheme(prefs = prefs) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                            .imePadding(),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        Surface(
                            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                            color = MaterialTheme.colorScheme.surface,
                            shadowElevation = 10.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(18.dp)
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
                                Spacer(modifier = Modifier.height(14.dp))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(onClick = {
                                        errorMessage = null
                                        requestAttempt++
                                    }) {
                                        Text("Try again")
                                    }
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !LeoScreenAccessibilityService.isConnected()) {
                                        OutlinedButton(onClick = {
                                            runCatching {
                                                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                })
                                            }
                                            finishAndRemoveTask()
                                        }) {
                                            Text("No-Prompt Setup")
                                        }
                                    }
                                    OutlinedButton(onClick = {
                                        app.searchExecutor.launchGoogleLensOrReport()
                                        finishAndRemoveTask()
                                    }) {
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
}
