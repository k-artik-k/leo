package app.leo.assistant.assistant.activation

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.Service
import android.app.role.RoleManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.service.quicksettings.TileService
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.leo.assistant.LeoApplication
import app.leo.assistant.R
import app.leo.assistant.permissions.PermissionType
import app.leo.assistant.reminders.LeoNotificationChannels
import app.leo.assistant.storage.LeoPreferences
import app.leo.assistant.training.VoiceAcousticProfile
import app.leo.assistant.training.VoiceAndUsageTrainer
import app.leo.assistant.ui.MainActivity
import app.leo.assistant.ui.assistant.AssistantSheetActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import kotlin.math.sqrt

class RoleAssistantHelper(private val context: Context) {

    fun isRoleAvailable(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val rm = context.getSystemService(RoleManager::class.java) ?: return false
        return rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT)
    }

    fun isDefaultAssistant(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val rm = context.getSystemService(RoleManager::class.java) ?: return false
        return rm.isRoleHeld(RoleManager.ROLE_ASSISTANT)
    }

    fun createRequestAssistantRoleIntent(): Intent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val rm = context.getSystemService(RoleManager::class.java) ?: return null
        return if (rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) {
            rm.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT)
        } else {
            null
        }
    }

    fun createVoiceInputSettingsIntent(): Intent =
        Intent(android.provider.Settings.ACTION_VOICE_INPUT_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
}

class LeoQuickSettingsTileService : TileService() {

    override fun onClick() {
        super.onClick()
        val intent = Intent(this, AssistantSheetActivity::class.java).apply {
            action = AssistantSheetActivity.ACTION_SUMMON
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(
                this,
                401,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            @SuppressLint("StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(intent)
        }
    }
}

/**
 * Opt-in foreground local wake-word listener ("Hey Leo").
 * Strictly disabled by default.
 * Privacy guarantees:
 * - Strict grammar matches ONLY "hey leo" (never decodes or logs other words).
 * - Energy gate skips feeding silent room audio into Vosk; PCM buffers are zeroed every read.
 * - Closes hardware AudioRecord while paused or when screen is off (configurable).
 * - Optional owner voice verification when trained.
 */
class WakeWordMonitorService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var monitorJob: Job? = null
    private var prefsJob: Job? = null
    private var trainerJob: Job? = null
    @Volatile
    private var running = false
    @Volatile
    private var activeRecorder: AudioRecord? = null
    @Volatile
    private var latestPrefs = LeoPreferences()
    @Volatile
    private var latestVoiceProfile = VoiceAcousticProfile()
    @Volatile
    private var isScreenInteractive = true
    @Volatile
    private var externalRecorderConflict = false
    private var audioManager: AudioManager? = null
    private var recordingCallback: AudioManager.AudioRecordingCallback? = null
    private var screenOffWakeLock: PowerManager.WakeLock? = null

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenInteractive = false
                    notifyStateChanged()
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    isScreenInteractive = true
                    notifyStateChanged()
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelfCleanly()
            return START_NOT_STICKY
        }

        val app = application as LeoApplication
        LeoNotificationChannels.ensureCreated(this)
        val stopPending = PendingIntent.getService(
            this,
            502,
            Intent(this, WakeWordMonitorService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openPending = PendingIntent.getActivity(
            this,
            503,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, LeoNotificationChannels.CHANNEL_SERVICES)
            .setSmallIcon(R.drawable.ic_leo_shortcut)
            .setContentTitle("\"Hey Leo\" wake ready")
            .setContentText("Only detects \"Hey Leo\" locally — zero audio stored")
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(true)
            .setContentIntent(openPending)
            .addAction(0, "Stop", stopPending)
            .build()

        val fgsOk = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIF_ID, notification)
            }
            true
        }.getOrDefault(false)
        if (!fgsOk) {
            _status.value = "Blocked in background"
            stopSelf()
            return START_NOT_STICKY
        }

        if (!app.permissionManager.isGranted(PermissionType.MICROPHONE)) {
            _status.value = "Blocked: Microphone permission required"
            stopSelfCleanly()
            return START_NOT_STICKY
        }

        val pm = getSystemService(PowerManager::class.java)
        isScreenInteractive = pm?.isInteractive ?: true

        if (!running) {
            running = true
            audioManager = getSystemService(AudioManager::class.java)
            runCatching {
                val filter = IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_OFF)
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_USER_PRESENT)
                }
                // Protected system-only broadcasts require RECEIVER_EXPORTED on Android 13/14 OEMs
                ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val cb = object : AudioManager.AudioRecordingCallback() {
                    override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>?) {
                        val ownSessionId = activeRecorder?.audioSessionId ?: -1
                        val someoneElseRecording = configs.orEmpty().any { cfg ->
                            cfg.clientAudioSessionId != ownSessionId && cfg.isClientSilenced.not()
                        }
                        if (externalRecorderConflict != someoneElseRecording) {
                            externalRecorderConflict = someoneElseRecording
                            notifyStateChanged()
                        }
                    }
                }
                recordingCallback = cb
                runCatching {
                    audioManager?.registerAudioRecordingCallback(cb, Handler(Looper.getMainLooper()))
                }
            }
            prefsJob = serviceScope.launch {
                app.preferencesRepository.preferences.collectLatest { p ->
                    latestPrefs = p
                    notifyStateChanged()
                    if (!p.wakeWordEnabled) {
                        stopSelfCleanly()
                    }
                }
            }
            trainerJob = serviceScope.launch {
                app.trainer.state.collectLatest { snap ->
                    latestVoiceProfile = snap.voiceProfile
                }
            }
            startLocalWakeLoop(app, pm)
        }
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun startLocalWakeLoop(app: LeoApplication, powerManager: PowerManager?) {
        monitorJob = serviceScope.launch {
            _status.value = "Preparing local wake detector..."
            val modelDir = app.speechCoordinator.voskModelManager.ensureModelUnpacked().getOrNull()
            if (modelDir == null) {
                _status.value = "Offline speech model unavailable"
                stopSelfCleanly()
                return@launch
            }
            val model = runCatching { Model(modelDir.absolutePath) }.getOrNull()
            if (model == null) {
                _status.value = "Failed to open local Vosk model"
                stopSelfCleanly()
                return@launch
            }

            val sampleRate = 16000
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            val bufSize = maxOf(minBuf * 2, 4096)

            // Strict Hey-only grammar: zero general speech decoding or ambient word capture
            var configuredName = latestPrefs.assistantDisplayName
            var recognizer = runCatching {
                Recognizer(model, sampleRate.toFloat(), buildStrictWakeGrammar(configuredName))
            }.getOrNull()
            if (recognizer == null) {
                model.close()
                stopSelfCleanly()
                return@launch
            }

            var liveRecorder: AudioRecord? = null
            val buffer = ByteArray(bufSize)
            val ringCap = (sampleRate * 14) / 10
            val wakeRing = ShortArray(ringCap)
            var ringHead = 0
            var ringCount = 0
            var lastVoiceMs = 0L
            var lastTriggerMs = 0L

            fun clearWakeRing() {
                if (ringCount > 0) {
                    wakeRing.fill(0)
                    ringHead = 0
                    ringCount = 0
                }
            }

            fun snapshotWakeRing(): ShortArray {
                if (ringCount == 0) return ShortArray(0)
                val out = ShortArray(ringCount)
                val start = if (ringCount < ringCap) 0 else ringHead
                for (idx in 0 until ringCount) {
                    out[idx] = wakeRing[(start + idx) % ringCap]
                }
                return out
            }

            fun closeLiveRecorder() {
                if (liveRecorder != null) {
                    runCatching { liveRecorder?.stop() }
                    runCatching { liveRecorder?.release() }
                    liveRecorder = null
                    activeRecorder = null
                }
            }

            fun updateScreenOffWakeLock(shouldHold: Boolean) {
                if (shouldHold) {
                    if (screenOffWakeLock == null && powerManager != null) {
                        screenOffWakeLock = runCatching {
                            powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LeoAssistant:WakeWordScreenOff").apply {
                                setReferenceCounted(false)
                            }
                        }.getOrNull()
                    }
                    runCatching {
                        if (screenOffWakeLock?.isHeld == false) screenOffWakeLock?.acquire(6 * 60 * 60 * 1000L)
                    }
                } else {
                    runCatching {
                        if (screenOffWakeLock?.isHeld == true) screenOffWakeLock?.release()
                    }
                }
            }

            try {
                while (running) {
                    val prefs = latestPrefs
                    val interactiveNow = powerManager?.isInteractive ?: isScreenInteractive
                    isScreenInteractive = interactiveNow
                    val shouldPauseMic = pausedForCapture ||
                        pausedWhileAwake ||
                        externalRecorderConflict ||
                        (prefs.wakeWordPauseScreenOff && !interactiveNow)

                    if (shouldPauseMic) {
                        updateScreenOffWakeLock(false)
                        closeLiveRecorder()
                        clearWakeRing()
                        _status.value = when {
                            externalRecorderConflict -> "Mic paused (in use by another app)"
                            prefs.wakeWordPauseScreenOff && !isScreenInteractive -> "Mic off (screen off)"
                            pausedWhileAwake || pausedForCapture -> "Mic paused (Leo active)"
                            else -> "Paused"
                        }
                        awaitNextStateSignal(maxWaitMs = if (!interactiveNow && prefs.wakeWordPauseScreenOff) 15_000L else 400L)
                        continue
                    }

                    // Keep partial wake lock ONLY when screen is off AND user explicitly allows screen-off listening
                    updateScreenOffWakeLock(!prefs.wakeWordPauseScreenOff && !interactiveNow)

                    if (prefs.assistantDisplayName != configuredName) {
                        configuredName = prefs.assistantDisplayName
                        runCatching { recognizer?.close() }
                        recognizer = runCatching {
                            Recognizer(model, sampleRate.toFloat(), buildStrictWakeGrammar(configuredName))
                        }.getOrNull()
                        if (recognizer == null) break
                    }

                    if (liveRecorder == null) {
                        val reopened = runCatching {
                            AudioRecord(
                                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                                sampleRate,
                                AudioFormat.CHANNEL_IN_MONO,
                                AudioFormat.ENCODING_PCM_16BIT,
                                bufSize
                            )
                        }.getOrNull()
                        if (reopened == null || reopened.state != AudioRecord.STATE_INITIALIZED) {
                            runCatching { reopened?.release() }
                            _status.value = "Waiting for microphone..."
                            kotlinx.coroutines.delay(350L)
                            continue
                        }
                        val startedOk = runCatching { reopened.startRecording(); true }.getOrDefault(false)
                        if (!startedOk) {
                            reopened.release()
                            kotlinx.coroutines.delay(350L)
                            continue
                        }
                        liveRecorder = reopened
                        activeRecorder = reopened
                        val wakeLabel = strictWakePhrase(configuredName).replaceFirstChar { it.uppercase() }
                        _status.value = "Listening only for \"$wakeLabel\" (zero audio saved)"
                    }

                    val read = liveRecorder?.read(buffer, 0, buffer.size) ?: -1
                    if (read > 0) {
                        val now = System.currentTimeMillis()
                        val rms = computeRms(buffer, read)
                        val energyThreshold = (0.075f - prefs.wakeWordSensitivity * 0.052f).coerceIn(0.02f, 0.065f)
                        val hasSpeechEnergy = rms >= energyThreshold
                        if (hasSpeechEnergy) {
                            lastVoiceMs = now
                            // Keep only transient 1.4s circular ring solely for owner acoustic check (O(1) overwrite)
                            var i = 0
                            while (i + 1 < read) {
                                val s = ((buffer[i + 1].toInt() shl 8) or (buffer[i].toInt() and 0xFF)).toShort()
                                wakeRing[ringHead] = s
                                ringHead = (ringHead + 1) % ringCap
                                if (ringCount < ringCap) ringCount++
                                i += 2
                            }
                        }

                        if (!hasSpeechEnergy && now - lastVoiceMs > 1400L) {
                            // Ambient silence: wipe buffer immediately and do not decode room sound
                            buffer.fill(0)
                            if (now - lastVoiceMs in 1400L..2500L && ringCount > 0) {
                                clearWakeRing()
                                recognizer?.reset()
                            }
                            continue
                        }

                        val rec = recognizer ?: break
                        val done = rec.acceptWaveForm(buffer, read)
                        // Wipe raw PCM bytes immediately after recognition feed
                        buffer.fill(0)

                        val text = if (done) {
                            extract(rec.result, "text")
                        } else {
                            extract(rec.partialResult, "partial")
                        }

                        if (matchesStrictWakePhrase(text, configuredName)) {
                            val profile = latestVoiceProfile
                            val ownerOk = if (profile.ownerOnlyMode && profile.sampleCount >= 3) {
                                if (ringCount >= 600) {
                                    val snap = snapshotWakeRing()
                                    val sig = VoiceAndUsageTrainer.computeAcousticSignature(snap, sampleRate)
                                    snap.fill(0)
                                    VoiceAndUsageTrainer.matchesOwnerVoice(profile, sig)
                                } else {
                                    false
                                }
                            } else {
                                true
                            }

                            clearWakeRing()
                            rec.reset()

                            if (ownerOk && now - lastTriggerMs > 3000L) {
                                lastTriggerMs = now
                                // Immediately release mic before waking Leo so zero extra audio is captured
                                closeLiveRecorder()
                                setAssistantAwakePause(true)
                                launch(Dispatchers.Main) {
                                    val summon = Intent(this@WakeWordMonitorService, AssistantSheetActivity::class.java).apply {
                                        action = AssistantSheetActivity.ACTION_SUMMON
                                        putExtra(AssistantSheetActivity.EXTRA_FROM_WAKE_WORD, true)
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    val launched = runCatching { startActivity(summon); true }.getOrDefault(false)
                                    if (!launched) {
                                        setAssistantAwakePause(false)
                                    }
                                }
                            }
                        } else if (done) {
                            clearWakeRing()
                            rec.reset()
                        }
                    } else if (read < 0) {
                        buffer.fill(0)
                        clearWakeRing()
                        closeLiveRecorder()
                        runCatching { recognizer?.reset() }
                        _status.value = "Waiting for microphone..."
                        delay(850L)
                    } else {
                        buffer.fill(0)
                        delay(15L)
                    }
                }
            } finally {
                updateScreenOffWakeLock(false)
                screenOffWakeLock = null
                buffer.fill(0)
                clearWakeRing()
                closeLiveRecorder()
                runCatching { recognizer?.close() }
                runCatching { model.close() }
                _status.value = "Disabled"
            }
        }
    }

    private fun computeRms(buffer: ByteArray, length: Int): Float {
        var sumSq = 0.0
        var samples = 0
        var i = 0
        while (i + 1 < length) {
            val s = ((buffer[i + 1].toInt() shl 8) or (buffer[i].toInt() and 0xFF)).toShort()
            val norm = s / 32768.0
            sumSq += norm * norm
            samples++
            i += 2
        }
        if (samples == 0) return 0f
        return (sqrt(sumSq / samples).toFloat() * 4.5f).coerceIn(0f, 1f)
    }

    private fun extract(json: String, field: String): String =
        runCatching { JSONObject(json).optString(field, "").lowercase() }.getOrDefault("")

    private fun stopSelfCleanly() {
        running = false
        notifyStateChanged()
        monitorJob?.cancel()
        prefsJob?.cancel()
        trainerJob?.cancel()
        _status.value = "Disabled"
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        running = false
        notifyStateChanged()
        runCatching { unregisterReceiver(screenReceiver) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            recordingCallback?.let { cb ->
                runCatching { audioManager?.unregisterAudioRecordingCallback(cb) }
            }
            recordingCallback = null
        }
        runCatching {
            if (screenOffWakeLock?.isHeld == true) screenOffWakeLock?.release()
        }
        screenOffWakeLock = null
        monitorJob?.cancel()
        prefsJob?.cancel()
        trainerJob?.cancel()
        serviceScope.cancel()
        _status.value = "Disabled"
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "app.leo.assistant.WAKE_STOP"
        private const val NOTIF_ID = 8420

        private val _status = MutableStateFlow("Disabled")
        val status: StateFlow<String> = _status.asStateFlow()

        @Volatile
        private var pausedForCapture: Boolean = false

        @Volatile
        private var pausedWhileAwake: Boolean = false

        private val wakeSignalChannel = Channel<Unit>(Channel.CONFLATED)

        private fun notifyStateChanged() {
            wakeSignalChannel.trySend(Unit)
        }

        private suspend fun awaitNextStateSignal(maxWaitMs: Long) {
            withTimeoutOrNull(maxWaitMs) { wakeSignalChannel.receive() }
        }

        fun setPausedForForegroundMic(paused: Boolean) {
            pausedForCapture = paused
            notifyStateChanged()
        }

        fun setAssistantAwakePause(paused: Boolean) {
            pausedWhileAwake = paused
            notifyStateChanged()
        }

        fun isPausedForForegroundMic(): Boolean = pausedForCapture || pausedWhileAwake

        fun strictWakePhrase(displayName: String = "Leo"): String {
            val clean = displayName.trim().lowercase().replace(Regex("[^a-z0-9 ]"), "").ifBlank { "leo" }
            return "hey $clean"
        }

        fun buildStrictWakeGrammar(displayName: String = "Leo"): String {
            val entries = linkedSetOf("hey leo", strictWakePhrase(displayName), "[unk]")
            return JSONArray(entries.toList()).toString()
        }

        fun matchesStrictWakePhrase(recognized: String, displayName: String = "Leo"): Boolean {
            val norm = recognized.trim().lowercase().replace(Regex("\\s+"), " ")
            if (norm.isEmpty()) return false
            val target = strictWakePhrase(displayName)
            return norm == "hey leo" || norm == target
        }

        fun start(context: Context) {
            val intent = Intent(context, WakeWordMonitorService::class.java)
            runCatching { context.startForegroundService(intent) }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, WakeWordMonitorService::class.java)) }
        }
    }
}
