package app.leo.assistant.speech.recognition

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import app.leo.assistant.assistant.activation.WakeWordMonitorService
import app.leo.assistant.storage.SpeechEnginePreference
import app.leo.assistant.training.AcousticSample
import app.leo.assistant.training.VoiceAndUsageTrainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.math.sqrt

sealed interface SpeechListenState {
    data object Idle : SpeechListenState
    data object InitializingModel : SpeechListenState
    data class Listening(val partialText: String, val audioLevel: Float) : SpeechListenState
    data class Completed(val finalText: String, val acousticSample: AcousticSample? = null) : SpeechListenState
    data class Error(val reason: String, val needsModelDownload: Boolean = false) : SpeechListenState
}

data class SpeechEngineDiagnostics(
    val voskAssetBundled: Boolean,
    val voskUnpackedDirExists: Boolean,
    val voskModelBytesOnDisk: Long,
    val androidOnDeviceSupported: Boolean,
    val androidInstalledLocales: List<String>,
    val androidPendingLocales: List<String>,
    val activeEngine: SpeechEnginePreference
)

class VoskModelManager(private val context: Context) {

    val targetDir: File
        get() = File(context.filesDir, "vosk-model-en-us")

    fun isBundledInAssets(): Boolean {
        val list = runCatching { context.assets.list("vosk-model-en-us") }.getOrNull() ?: return false
        return list.isNotEmpty()
    }

    fun isUnpacked(): Boolean {
        val uuidFile = File(targetDir, "uuid")
        val confDir = File(targetDir, "conf")
        return targetDir.exists() && uuidFile.exists() && confDir.exists()
    }

    fun diskUsageBytes(): Long {
        if (!targetDir.exists()) return 0L
        return targetDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    suspend fun ensureModelUnpacked(): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val expectedUuid = context.assets.open("vosk-model-en-us/uuid").bufferedReader().use { it.readText().trim() }
            val currentUuidFile = File(targetDir, "uuid")
            val currentUuid = if (currentUuidFile.exists()) currentUuidFile.readText().trim() else ""
            if (isUnpacked() && currentUuid == expectedUuid) {
                return@runCatching targetDir
            }
            if (targetDir.exists()) {
                targetDir.deleteRecursively()
            }
            copyAssetDir("vosk-model-en-us", targetDir)
            targetDir
        }
    }

    private fun copyAssetDir(assetPath: String, destDir: File) {
        val entries = context.assets.list(assetPath) ?: emptyArray()
        if (entries.isEmpty()) {
            destDir.parentFile?.mkdirs()
            context.assets.open(assetPath).use { input ->
                FileOutputStream(destDir).use { output ->
                    input.copyTo(output)
                }
            }
        } else {
            destDir.mkdirs()
            for (child in entries) {
                copyAssetDir("$assetPath/$child", File(destDir, child))
            }
        }
    }

    fun clearUnpackedCache() {
        if (targetDir.exists()) targetDir.deleteRecursively()
    }
}

class OfflineSpeechCoordinator(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val voskModelManager = VoskModelManager(context)

    private val _listenState = MutableStateFlow<SpeechListenState>(SpeechListenState.Idle)
    val listenState: StateFlow<SpeechListenState> = _listenState.asStateFlow()

    private var voskModel: Model? = null
    private var voskJob: Job? = null
    private var stoppingJob: Job? = null
    private val sessionSeq = AtomicLong(0L)
    @Volatile
    private var voskActive = false
    @Volatile
    var calibratedSilenceRmsThreshold: Float = 0.11f

    private var androidRecognizer: SpeechRecognizer? = null

    fun hasMicrophoneHardware(): Boolean =
        context.packageManager.hasSystemFeature("android.hardware.microphone")

    fun isAndroidOnDeviceAvailable(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        } else {
            false
        }

    suspend fun queryAndroidOnDeviceSupport(localeTag: String = "en-US"): Pair<List<String>, List<String>> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !isAndroidOnDeviceAvailable()) {
            return emptyList<String>() to emptyList()
        }
        return suspendCancellableCoroutine { cont ->
            val rec = runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(context) }.getOrNull()
            if (rec == null) {
                cont.resume(emptyList<String>() to emptyList())
                return@suspendCancellableCoroutine
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
            }
            runCatching {
                rec.checkRecognitionSupport(
                    intent,
                    context.mainExecutor,
                    object : RecognitionSupportCallback {
                        override fun onSupportResult(support: RecognitionSupport) {
                            runCatching { rec.destroy() }
                            if (cont.isActive) {
                                cont.resume(support.installedOnDeviceLanguages to support.pendingOnDeviceLanguages)
                            }
                        }

                        override fun onError(error: Int) {
                            runCatching { rec.destroy() }
                            if (cont.isActive) cont.resume(emptyList<String>() to emptyList())
                        }
                    }
                )
            }.onFailure {
                runCatching { rec.destroy() }
                if (cont.isActive) cont.resume(emptyList<String>() to emptyList())
            }
        }
    }

    fun triggerAndroidModelDownload(localeTag: String = "en-US"): Pair<Boolean, String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return false to "Programmatic offline pack download requires Android 13 or newer. Use Vosk Offline instead."
        }
        if (!isAndroidOnDeviceAvailable()) {
            return false to "Android on-device speech service is unavailable on this device. Vosk Local Offline handles offline speech independently."
        }
        val rec = runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(context) }.getOrNull()
            ?: return false to "Could not bind to system on-device SpeechRecognizer."
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
        }
        return runCatching {
            rec.triggerModelDownload(intent)
            true to "Requested offline $localeTag speech pack download from the system speech service."
        }.getOrElse {
            false to "System speech service declined model download (${it.message})."
        }.also {
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                runCatching { rec.destroy() }
            }, 1000L)
        }
    }

    fun startListening(
        preferredEngine: SpeechEnginePreference,
        localeTag: String,
        timeoutSec: Int,
        showPartial: Boolean,
        requireOwnerVoiceCheck: Boolean = false
    ) {
        if (!hasMicrophoneHardware()) {
            _listenState.value = SpeechListenState.Error("No microphone hardware detected on this device.")
            return
        }
        stopListening()
        WakeWordMonitorService.setPausedForForegroundMic(true)
        val mySeq = sessionSeq.incrementAndGet()
        if (requireOwnerVoiceCheck) {
            // Owner voice gate requires direct PCM DSP features unavailable from external system SpeechRecognizer
            startVoskListening(mySeq, timeoutSec, showPartial)
            return
        }
        when (preferredEngine) {
            SpeechEnginePreference.AUTO_ON_DEVICE -> startAutoBestOffline(mySeq, localeTag, timeoutSec, showPartial)
            SpeechEnginePreference.VOSK_OFFLINE -> startVoskListening(mySeq, timeoutSec, showPartial)
            SpeechEnginePreference.ANDROID_ON_DEVICE -> startAndroidOnDeviceListening(localeTag, showPartial, fallbackToVoskOnError = false, mySeq = mySeq, timeoutSec = timeoutSec)
        }
    }

    private fun startAutoBestOffline(mySeq: Long, localeTag: String, timeoutSec: Int, showPartial: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && isAndroidOnDeviceAvailable()) {
            // Try system on-device SpeechRecognizer first (high accuracy + proper numbers),
            // automatically falling back to bundled Vosk ONLY if offline language pack isn't installed.
            startAndroidOnDeviceListening(
                localeTag = localeTag,
                showPartial = showPartial,
                fallbackToVoskOnError = true,
                mySeq = mySeq,
                timeoutSec = timeoutSec
            )
        } else {
            startVoskListening(mySeq, timeoutSec, showPartial)
        }
    }

    @SuppressLint("MissingPermission")
    private fun startVoskListening(mySeq: Long, timeoutSec: Int, showPartial: Boolean) {
        voskActive = true
        val prevJob = voskJob
        val prevStopping = stoppingJob
        voskJob = scope.launch {
            runCatching { prevJob?.cancelAndJoin() }
            runCatching { prevStopping?.cancelAndJoin() }
            kotlinx.coroutines.delay(140L)
            if (sessionSeq.get() != mySeq) return@launch
            if (voskModel == null) {
                _listenState.value = SpeechListenState.InitializingModel
                val dirResult = voskModelManager.ensureModelUnpacked()
                val dir = dirResult.getOrElse { err ->
                    voskActive = false
                    _listenState.value = SpeechListenState.Error(
                        "Failed to prepare offline Vosk speech model: ${err.message}"
                    )
                    return@launch
                }
                val loaded = withContext(Dispatchers.IO) {
                    runCatching { Model(dir.absolutePath) }
                }.getOrElse { err ->
                    voskActive = false
                    _listenState.value = SpeechListenState.Error(
                        "Failed to load local Vosk speech model: ${err.message}"
                    )
                    return@launch
                }
                voskModel = loaded
            }

            if (!voskActive) return@launch
            val model = voskModel ?: return@launch

            withContext(Dispatchers.IO) {
                val sampleRate = 16000
                val minBuf = AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                if (minBuf <= 0) {
                    _listenState.value = SpeechListenState.Error("Unable to initialize 16kHz microphone capture.")
                    voskActive = false
                    return@withContext
                }
                val bufferSize = maxOf(minBuf * 2, 4096)
                val audioRecord = runCatching {
                    AudioRecord(
                        MediaRecorder.AudioSource.VOICE_RECOGNITION,
                        sampleRate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        bufferSize
                    )
                }.getOrNull()

                if (audioRecord == null || audioRecord.state != AudioRecord.STATE_INITIALIZED) {
                    runCatching { audioRecord?.release() }
                    _listenState.value = SpeechListenState.Error("Microphone could not be opened (busy or permission denied).")
                    voskActive = false
                    return@withContext
                }

                val recognizer = runCatching { Recognizer(model, sampleRate.toFloat()) }.getOrNull()
                if (recognizer == null) {
                    audioRecord.release()
                    _listenState.value = SpeechListenState.Error("Offline speech recognizer could not be created.")
                    voskActive = false
                    return@withContext
                }

                val buffer = ByteArray(bufferSize)
                val capturedSamples = ArrayList<Short>(sampleRate * 2)
                var latestPartial = ""
                var lastSpeechMs = System.currentTimeMillis()
                val startedMs = lastSpeechMs
                var heardAnySpeech = false
                val rmsThresh = calibratedSilenceRmsThreshold.coerceIn(0.06f, 0.22f)
                val timeoutMs = timeoutSec.coerceIn(5, 30) * 1000L

                fun extractLiveAcoustic(): AcousticSample? =
                    if (capturedSamples.size >= 800) {
                        VoiceAndUsageTrainer.computeAcousticSignature(capturedSamples.toShortArray(), sampleRate)
                    } else null

                _listenState.value = SpeechListenState.Listening("", 0.1f)
                runCatching { audioRecord.startRecording() }.onFailure {
                    recognizer.close()
                    audioRecord.release()
                    _listenState.value = SpeechListenState.Error("Microphone stream interrupted.")
                    voskActive = false
                    return@withContext
                }

                try {
                    while (voskActive && sessionSeq.get() == mySeq) {
                        val read = audioRecord.read(buffer, 0, buffer.size)
                        val now = System.currentTimeMillis()
                        if (read > 0) {
                            val rms = computeRmsNormalized(buffer, read)
                            if (rms > rmsThresh) {
                                lastSpeechMs = now
                            }
                            if ((rms > 0.025f || latestPartial.isNotBlank()) && capturedSamples.size < sampleRate * 2) {
                                var i = 0
                                while (i + 1 < read && capturedSamples.size < sampleRate * 2) {
                                    val s = ((buffer[i + 1].toInt() shl 8) or (buffer[i].toInt() and 0xFF)).toShort()
                                    capturedSamples.add(s)
                                    i += 2
                                }
                            }

                            val hasFinal = recognizer.acceptWaveForm(buffer, read)
                            if (hasFinal) {
                                val text = extractJsonField(recognizer.result, "text")
                                if (text.isNotBlank()) {
                                    _listenState.value = SpeechListenState.Completed(text, extractLiveAcoustic())
                                    voskActive = false
                                    break
                                }
                            } else {
                                val partial = extractJsonField(recognizer.partialResult, "partial")
                                if (partial.isNotBlank()) {
                                    heardAnySpeech = true
                                    if (partial != latestPartial) {
                                        latestPartial = partial
                                        lastSpeechMs = now
                                    }
                                }
                                _listenState.value = SpeechListenState.Listening(
                                    partialText = if (showPartial) latestPartial else "",
                                    audioLevel = rms
                                )
                            }
                        } else if (read < 0) {
                            _listenState.value = SpeechListenState.Error("Audio capture interrupted.")
                            voskActive = false
                            break
                        } else {
                            kotlinx.coroutines.delay(10L)
                        }

                        val silenceElapsed = now - lastSpeechMs
                        val totalElapsed = now - startedMs
                        // Wait 2.6s after partial words so natural pauses mid-sentence don't get cut short
                        if ((heardAnySpeech && silenceElapsed > 2600L) || (!heardAnySpeech && totalElapsed > timeoutMs)) {
                            val finalJson = recognizer.finalResult
                            val finalText = extractJsonField(finalJson, "text").ifBlank { latestPartial }
                            if (finalText.isBlank()) {
                                _listenState.value = SpeechListenState.Error("Didn't catch that.")
                            } else {
                                _listenState.value = SpeechListenState.Completed(finalText, extractLiveAcoustic())
                            }
                            voskActive = false
                            break
                        }
                    }

                    // If stopped manually mid-phrase, harvest buffered transcription
                    if (!voskActive && _listenState.value is SpeechListenState.Listening) {
                        val harvested = extractJsonField(recognizer.finalResult, "text").ifBlank { latestPartial }
                        _listenState.value = if (harvested.isNotBlank()) {
                            SpeechListenState.Completed(harvested, extractLiveAcoustic())
                        } else {
                            SpeechListenState.Idle
                        }
                    }
                } finally {
                    // Explicitly destroy audio buffers and native recognizer without saving raw audio
                    buffer.fill(0)
                    capturedSamples.clear()
                    runCatching { audioRecord.stop() }
                    runCatching { audioRecord.release() }
                    runCatching { recognizer.close() }
                    WakeWordMonitorService.setPausedForForegroundMic(false)
                }
            }
        }
    }

    private fun startAndroidOnDeviceListening(
        localeTag: String,
        showPartial: Boolean,
        fallbackToVoskOnError: Boolean = false,
        mySeq: Long = sessionSeq.get(),
        timeoutSec: Int = 8
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !isAndroidOnDeviceAvailable()) {
            if (fallbackToVoskOnError) {
                startVoskListening(mySeq, timeoutSec, showPartial)
                return
            }
            // Strictly NEVER fall back to cloud SpeechRecognizer
            _listenState.value = SpeechListenState.Error(
                reason = "System on-device speech unavailable. Using Vosk Offline is recommended.",
                needsModelDownload = false
            )
            return
        }

        val recognizer = runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(context) }.getOrNull()
        if (recognizer == null) {
            if (fallbackToVoskOnError) {
                startVoskListening(mySeq, timeoutSec, showPartial)
                return
            }
            _listenState.value = SpeechListenState.Error("Could not start system on-device SpeechRecognizer.")
            return
        }
        androidRecognizer = recognizer
        _listenState.value = SpeechListenState.Listening("", 0.12f)

        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (sessionSeq.get() != mySeq) return
                _listenState.value = SpeechListenState.Listening("", 0.15f)
            }

            override fun onBeginningOfSpeech() {}

            override fun onRmsChanged(rmsdB: Float) {
                if (sessionSeq.get() != mySeq) return
                val normalized = ((rmsdB + 2f) / 12f).coerceIn(0.08f, 1f)
                val cur = _listenState.value
                if (cur is SpeechListenState.Listening) {
                    _listenState.value = cur.copy(audioLevel = normalized)
                }
            }

            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                destroyAndroidRecognizer()
                if (sessionSeq.get() != mySeq) return
                val keepAsUserPrompt = error == SpeechRecognizer.ERROR_NO_MATCH ||
                    error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                    error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS
                if (fallbackToVoskOnError && !keepAsUserPrompt) {
                    startVoskListening(mySeq, timeoutSec, showPartial)
                    return
                }
                WakeWordMonitorService.setPausedForForegroundMic(false)
                val (msg, needsDl) = when (error) {
                    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                    SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                        "Offline $localeTag pack not downloaded." to true
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                        "Didn't catch that." to false
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                        "Mic permission needed." to false
                    SpeechRecognizer.ERROR_AUDIO ->
                        "Mic busy." to false
                    else ->
                        "Speech error ($error)." to false
                }
                _listenState.value = SpeechListenState.Error(msg, needsDl)
            }

            override fun onResults(results: Bundle?) {
                val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val text = list?.firstOrNull()?.trim().orEmpty()
                destroyAndroidRecognizer()
                if (sessionSeq.get() != mySeq) return
                WakeWordMonitorService.setPausedForForegroundMic(false)
                _listenState.value = if (text.isNotBlank()) {
                    SpeechListenState.Completed(text)
                } else {
                    SpeechListenState.Error("Didn't catch anything.")
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                if (!showPartial || sessionSeq.get() != mySeq) return
                val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                val cur = _listenState.value
                if (cur is SpeechListenState.Listening && text.isNotBlank()) {
                    _listenState.value = cur.copy(partialText = text)
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, showPartial)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
        runCatching {
            recognizer.startListening(intent)
        }.onFailure {
            destroyAndroidRecognizer()
            if (fallbackToVoskOnError && sessionSeq.get() == mySeq) {
                startVoskListening(mySeq, timeoutSec, showPartial)
            } else {
                WakeWordMonitorService.setPausedForForegroundMic(false)
                _listenState.value = SpeechListenState.Error("Speech service unavailable.")
            }
        }
    }

    fun stopListening() {
        voskActive = false
        val job = voskJob
        voskJob = null
        if (job != null && job.isActive) {
            val stopWait = scope.launch {
                runCatching { job.cancelAndJoin() }
            }
            stoppingJob = stopWait
        }
        androidRecognizer?.let {
            runCatching { it.stopListening() }
            destroyAndroidRecognizer()
        }
        WakeWordMonitorService.setPausedForForegroundMic(false)
    }

    suspend fun awaitStop() {
        voskActive = false
        val job = voskJob
        voskJob = null
        runCatching { job?.cancelAndJoin() }
        val pendingStop = stoppingJob
        stoppingJob = null
        runCatching { pendingStop?.cancelAndJoin() }
        androidRecognizer?.let {
            runCatching { it.stopListening() }
            destroyAndroidRecognizer()
        }
    }

    fun resetToIdle() {
        stopListening()
        _listenState.value = SpeechListenState.Idle
    }

    private fun destroyAndroidRecognizer() {
        androidRecognizer?.let { runCatching { it.destroy() } }
        androidRecognizer = null
    }

    fun release() {
        stopListening()
        voskModel?.let { runCatching { it.close() } }
        voskModel = null
    }

    private fun computeRmsNormalized(buffer: ByteArray, length: Int): Float {
        var sumSq = 0.0
        var samples = 0
        var i = 0
        while (i + 1 < length) {
            val sample = ((buffer[i + 1].toInt() shl 8) or (buffer[i].toInt() and 0xFF)).toShort()
            val norm = sample / 32768.0
            sumSq += norm * norm
            samples++
            i += 2
        }
        if (samples == 0) return 0.08f
        val rms = sqrt(sumSq / samples).toFloat()
        return (rms * 4.8f).coerceIn(0.08f, 1f)
    }

    private fun extractJsonField(jsonStr: String, field: String): String =
        runCatching { JSONObject(jsonStr).optString(field, "").trim() }.getOrDefault("")
}
