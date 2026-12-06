package app.leo.assistant.speech.synthesis

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import app.leo.assistant.storage.LeoPreferences
import app.leo.assistant.storage.TtsBackendPreference
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsMatchaModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.UUID

data class SystemTtsEngineInfo(
    val packageName: String,
    val label: String
)

data class SystemTtsVoiceInfo(
    val name: String,
    val localeTag: String,
    val localeDisplay: String,
    val isOffline: Boolean,
    val genderLabel: String? // Null unless reliably declared; never fabricated
)

data class LocalPiperVoicePack(
    val id: String,
    val displayName: String,
    val genderLabel: String,
    val localeTag: String,
    val license: String,
    val downloadSizeMb: Int,
    val archiveUrl: String,
    val extractedFolderName: String,
    val onnxFileName: String
)

object LocalVoicePackCatalog {
    val packs: List<LocalPiperVoicePack> = listOf(
        LocalPiperVoicePack(
            id = "piper_en_us_amy_low",
            displayName = "Leo Voice — Amy (US Female)",
            genderLabel = "Female",
            localeTag = "en-US",
            license = "MIT License",
            downloadSizeMb = 64,
            archiveUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-en_US-amy-low.tar.bz2",
            extractedFolderName = "vits-piper-en_US-amy-low",
            onnxFileName = "en_US-amy-low.onnx"
        ),
        LocalPiperVoicePack(
            id = "piper_en_us_danny_low",
            displayName = "Leo Voice — Danny (US Male)",
            genderLabel = "Male",
            localeTag = "en-US",
            license = "MIT License",
            downloadSizeMb = 64,
            archiveUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-en_US-danny-low.tar.bz2",
            extractedFolderName = "vits-piper-en_US-danny-low",
            onnxFileName = "en_US-danny-low.onnx"
        ),
        LocalPiperVoicePack(
            id = "piper_en_us_lessac_low",
            displayName = "Leo Voice — Lessac (US Female)",
            genderLabel = "Female",
            localeTag = "en-US",
            license = "MIT License",
            downloadSizeMb = 64,
            archiveUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-en_US-lessac-low.tar.bz2",
            extractedFolderName = "vits-piper-en_US-lessac-low",
            onnxFileName = "en_US-lessac-low.onnx"
        )
    )
}

sealed interface VoicePackInstallState {
    data object NotInstalled : VoicePackInstallState
    data class Downloading(val progressFraction: Float, val statusLabel: String) : VoicePackInstallState
    data class Installed(val diskBytes: Long) : VoicePackInstallState
    data class Error(val message: String) : VoicePackInstallState
}

class LocalVoicePackManager(private val context: Context) {

    private val rootDir: File get() = File(context.filesDir, "voice_packs")

    private val _states = MutableStateFlow<Map<String, VoicePackInstallState>>(emptyMap())
    val states: StateFlow<Map<String, VoicePackInstallState>> = _states.asStateFlow()

    private val packIoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        packIoScope.launch { refreshStates() }
    }

    fun refreshStates() {
        val map = LocalVoicePackCatalog.packs.associate { pack ->
            val dir = packDir(pack)
            val onnx = File(dir, pack.onnxFileName)
            val tokens = File(dir, "tokens.txt")
            val state = if (onnx.exists() && tokens.exists()) {
                VoicePackInstallState.Installed(folderBytes(dir))
            } else {
                VoicePackInstallState.NotInstalled
            }
            pack.id to state
        }
        _states.value = map
    }

    fun packDir(pack: LocalPiperVoicePack): File = File(rootDir, pack.extractedFolderName)

    fun isInstalled(packId: String): Boolean =
        _states.value[packId] is VoicePackInstallState.Installed

    fun totalDiskBytes(): Long = folderBytes(rootDir)

    suspend fun downloadAndInstall(pack: LocalPiperVoicePack) = withContext(Dispatchers.IO) {
        updatePackState(pack.id, VoicePackInstallState.Downloading(0.02f, "Connecting..."))
        val tempTar = File(context.cacheDir, "${pack.id}.tar.bz2")
        try {
            rootDir.mkdirs()
            val conn = openSafeHttpsConnection(pack.archiveUrl)
            val totalBytes = conn.contentLengthLong.coerceAtLeast(1L)
            var downloaded = 0L
            conn.inputStream.use { input ->
                FileOutputStream(tempTar).use { out ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        downloaded += n
                        if (downloaded > MAX_ARCHIVE_BYTES) {
                            throw SecurityException("Voice pack exceeds maximum allowed download size")
                        }
                        out.write(buf, 0, n)
                        val frac = (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 0.8f)
                        updatePackState(pack.id, VoicePackInstallState.Downloading(frac, "Downloading ${(downloaded / (1024 * 1024))} MB..."))
                    }
                }
            }
            conn.disconnect()

            updatePackState(pack.id, VoicePackInstallState.Downloading(0.85f, "Unpacking offline voice pack..."))
            val targetDir = packDir(pack)
            if (targetDir.exists()) targetDir.deleteRecursively()
            val canonicalRootPrefix = rootDir.canonicalFile.path + File.separator
            var totalExtracted = 0L

            tempTar.inputStream().use { fis ->
                BufferedInputStream(fis).use { bis ->
                    BZip2CompressorInputStream(bis).use { bzip ->
                        TarArchiveInputStream(bzip).use { tar ->
                            var entry = tar.nextEntry
                            val copyBuf = ByteArray(16 * 1024)
                            while (entry != null) {
                                if (entry.isSymbolicLink || entry.isLink) {
                                    throw SecurityException("Blocked archive link entry")
                                }
                                val outFile = File(rootDir, entry.name)
                                val outCanonical = outFile.canonicalFile.path
                                // Guard against Zip-Slip path traversal using separator boundary
                                if (!outCanonical.startsWith(canonicalRootPrefix) &&
                                    outCanonical != rootDir.canonicalFile.path
                                ) {
                                    throw SecurityException("Invalid archive path")
                                }
                                if (entry.isDirectory) {
                                    outFile.mkdirs()
                                } else {
                                    outFile.parentFile?.mkdirs()
                                    FileOutputStream(outFile).use { fos ->
                                        while (true) {
                                            val n = tar.read(copyBuf)
                                            if (n <= 0) break
                                            totalExtracted += n
                                            if (totalExtracted > MAX_UNPACKED_BYTES) {
                                                throw SecurityException("Voice pack exceeds maximum unpacked size")
                                            }
                                            fos.write(copyBuf, 0, n)
                                        }
                                    }
                                }
                                entry = tar.nextEntry
                            }
                        }
                    }
                }
            }
            refreshStates()
        } catch (e: Exception) {
            updatePackState(pack.id, VoicePackInstallState.Error(e.message ?: "Download failed"))
        } finally {
            runCatching { tempTar.delete() }
        }
    }

    fun deletePack(packId: String) {
        val pack = LocalVoicePackCatalog.packs.firstOrNull { it.id == packId } ?: return
        val dir = packDir(pack)
        if (dir.exists()) dir.deleteRecursively()
        refreshStates()
    }

    private fun updatePackState(id: String, state: VoicePackInstallState) {
        _states.value = _states.value.toMutableMap().apply { put(id, state) }
    }

    private fun folderBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private fun openSafeHttpsConnection(startUrl: String): HttpURLConnection {
        var current = startUrl
        repeat(5) {
            val url = URL(current)
            if (!url.protocol.equals("https", ignoreCase = true)) {
                throw SecurityException("Blocked non-HTTPS voice pack URL")
            }
            val conn = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 30_000
            }
            conn.connect()
            val code = conn.responseCode
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location")?.trim()
                conn.disconnect()
                if (loc.isNullOrBlank()) throw IllegalStateException("Empty redirect location")
                current = URL(url, loc).toString()
            } else if (code in 200..299) {
                return conn
            } else {
                conn.disconnect()
                throw IllegalStateException("HTTP $code downloading voice pack")
            }
        }
        throw IllegalStateException("Too many redirects downloading voice pack")
    }

    private companion object {
        const val MAX_ARCHIVE_BYTES = 180L * 1024L * 1024L
        const val MAX_UNPACKED_BYTES = 260L * 1024L * 1024L
    }
}

class LeoTtsManager(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val voicePackManager = LocalVoicePackManager(context)

    private var androidTts: TextToSpeech? = null
    private var currentAndroidEngine: String = ""
    private var isAndroidReady = false
    private var pendingAndroidSpeak: Pair<String, LeoPreferences>? = null

    private var sherpaTts: OfflineTts? = null
    private var loadedPackId: String? = null
    private var activeAudioTrack: AudioTrack? = null
    private var speakJob: Job? = null

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _engines = MutableStateFlow<List<SystemTtsEngineInfo>>(emptyList())
    val engines: StateFlow<List<SystemTtsEngineInfo>> = _engines.asStateFlow()

    private val _voices = MutableStateFlow<List<SystemTtsVoiceInfo>>(emptyList())
    val voices: StateFlow<List<SystemTtsVoiceInfo>> = _voices.asStateFlow()

    private val _statusText = MutableStateFlow("Initializing Android Text-to-Speech...")
    val statusText: StateFlow<String> = _statusText.asStateFlow()

    fun initialize(enginePackage: String = "") {
        if (androidTts != null && enginePackage == currentAndroidEngine && isAndroidReady) {
            refreshVoicesAndEngines()
            return
        }
        releaseAndroidTts()
        currentAndroidEngine = enginePackage
        isAndroidReady = false
        val listener = TextToSpeech.OnInitListener { status ->
            if (status == TextToSpeech.SUCCESS) {
                isAndroidReady = true
                attachUtteranceListener()
                refreshVoicesAndEngines()
                val queued = pendingAndroidSpeak
                pendingAndroidSpeak = null
                if (queued != null) {
                    speakWithAndroidTts(queued.first, queued.second)
                }
            } else {
                isAndroidReady = false
                pendingAndroidSpeak = null
                _isSpeaking.value = false
                _statusText.value = "Android TTS engine unavailable on this device."
            }
        }
        androidTts = if (enginePackage.isNotBlank()) {
            TextToSpeech(context, listener, enginePackage)
        } else {
            TextToSpeech(context, listener)
        }
    }

    private fun attachUtteranceListener() {
        androidTts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                _isSpeaking.value = true
            }

            override fun onDone(utteranceId: String?) {
                _isSpeaking.value = false
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                _isSpeaking.value = false
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                _isSpeaking.value = false
            }
        })
    }

    fun refreshVoicesAndEngines() {
        val tts = androidTts ?: return
        scope.launch(Dispatchers.IO) {
            val engList = runCatching { tts.engines }.getOrNull().orEmpty().map {
                SystemTtsEngineInfo(it.name, it.label)
            }
            _engines.value = engList

            val voiceList = runCatching { tts.voices }.getOrNull().orEmpty()
                .filter { it.locale != null }
                .map { v ->
                    SystemTtsVoiceInfo(
                        name = v.name,
                        localeTag = v.locale.toLanguageTag(),
                        localeDisplay = v.locale.getDisplayName(Locale.getDefault()),
                        isOffline = !v.isNetworkConnectionRequired,
                        genderLabel = extractReliableGenderOrNull(v)
                    )
                }
                .sortedWith(
                    compareByDescending<SystemTtsVoiceInfo> { it.localeTag.startsWith("en") }
                        .thenByDescending { it.isOffline }
                        .thenBy { it.localeTag }
                        .thenBy { it.name }
                )
            _voices.value = voiceList
            val offlineEnCount = voiceList.count { it.isOffline && it.localeTag.startsWith("en") }
            _statusText.value = if (voiceList.isEmpty()) {
                "No voices exposed by current Android TTS engine."
            } else {
                "Ready • ${voiceList.size} system voices ($offlineEnCount offline English)"
            }
        }
    }

    /**
     * Never invents male/female labels when the TTS engine does not expose reliable gender metadata.
     */
    private fun extractReliableGenderOrNull(voice: Voice): String? {
        val features = voice.features ?: emptySet()
        for (f in features) {
            val lower = f.lowercase()
            if (lower.contains("female")) return "Female"
            if (lower.contains("male")) return "Male"
        }
        val n = voice.name.lowercase()
        return when {
            n.contains("#female") || n.contains("-female") -> "Female"
            n.contains("#male") || n.contains("-male") -> "Male"
            else -> null
        }
    }

    fun speak(rawText: String, prefs: LeoPreferences) {
        if (rawText.isBlank()) return
        stopSpeaking()
        val text = if (prefs.normalizePronunciation) normalizeForSpeech(rawText) else rawText

        if (prefs.ttsBackend == TtsBackendPreference.LOCAL_PIPER_PACK &&
            prefs.localVoicePackId.isNotBlank() &&
            voicePackManager.isInstalled(prefs.localVoicePackId)
        ) {
            speakWithPiperPack(text, prefs)
            return
        }

        speakWithAndroidTts(text, prefs)
    }

    private fun speakWithAndroidTts(text: String, prefs: LeoPreferences) {
        if (prefs.ttsEnginePackage.isNotBlank() && prefs.ttsEnginePackage != currentAndroidEngine) {
            pendingAndroidSpeak = text to prefs
            initialize(prefs.ttsEnginePackage)
            return
        }
        if (!isAndroidReady || androidTts == null) {
            pendingAndroidSpeak = text to prefs
            initialize(prefs.ttsEnginePackage)
            return
        }
        val tts = androidTts ?: return

        if (prefs.ttsVoiceName.isNotBlank()) {
            val selected = runCatching { tts.voices }.getOrNull()?.firstOrNull { it.name == prefs.ttsVoiceName }
            if (selected != null) {
                runCatching { tts.voice = selected }
            }
        }
        tts.setPitch(prefs.ttsPitch.coerceIn(0.6f, 1.6f))
        tts.setSpeechRate(prefs.ttsSpeed.coerceIn(0.6f, 1.8f))

        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, prefs.ttsVolume.coerceIn(0.1f, 1.0f))
        }
        _isSpeaking.value = true
        val rc = tts.speak(text, TextToSpeech.QUEUE_FLUSH, params, UUID.randomUUID().toString())
        if (rc != TextToSpeech.SUCCESS) {
            _isSpeaking.value = false
        }
    }

    private fun speakWithPiperPack(text: String, prefs: LeoPreferences) {
        val pack = LocalVoicePackCatalog.packs.firstOrNull { it.id == prefs.localVoicePackId }
        if (pack == null) {
            speakWithAndroidTts(text, prefs)
            return
        }
        speakJob = scope.launch {
            _isSpeaking.value = true
            try {
                val pcmPair = withContext(Dispatchers.IO) {
                    val tts = ensureSherpaTts(pack) ?: return@withContext null
                    val audio = tts.generate(
                        text = text,
                        sid = 0,
                        speed = prefs.ttsSpeed.coerceIn(0.6f, 1.8f)
                    )
                    audio.samples to audio.sampleRate
                }
                if (pcmPair == null || pcmPair.first.isEmpty()) {
                    _isSpeaking.value = false
                    speakWithAndroidTts(text, prefs)
                    return@launch
                }
                playFloatAudio(pcmPair.first, pcmPair.second, prefs.ttsVolume)
            } finally {
                _isSpeaking.value = false
            }
        }
    }

    private fun ensureSherpaTts(pack: LocalPiperVoicePack): OfflineTts? {
        if (loadedPackId == pack.id && sherpaTts != null) return sherpaTts
        sherpaTts?.let { runCatching { it.release() } }
        sherpaTts = null
        loadedPackId = null

        val dir = voicePackManager.packDir(pack)
        val modelFile = File(dir, pack.onnxFileName)
        val tokensFile = File(dir, "tokens.txt")
        val espeakDir = File(dir, "espeak-ng-data")
        if (!modelFile.exists() || !tokensFile.exists()) return null

        val vitsConfig = OfflineTtsVitsModelConfig(
            model = modelFile.absolutePath,
            lexicon = "",
            tokens = tokensFile.absolutePath,
            dataDir = if (espeakDir.exists()) espeakDir.absolutePath else "",
            dictDir = "",
            noiseScale = 0.667f,
            noiseScaleW = 0.8f,
            lengthScale = 1.0f
        )
        val modelConfig = OfflineTtsModelConfig(
            vits = vitsConfig,
            matcha = OfflineTtsMatchaModelConfig(),
            kokoro = OfflineTtsKokoroModelConfig(),
            numThreads = 2,
            debug = false,
            provider = "cpu"
        )
        val config = OfflineTtsConfig(
            model = modelConfig,
            ruleFsts = "",
            ruleFars = "",
            maxNumSentences = 1,
            silenceScale = 0.2f
        )
        return runCatching {
            val instance = OfflineTts(assetManager = null, config = config)
            sherpaTts = instance
            loadedPackId = pack.id
            instance
        }.getOrNull()
    }

    private suspend fun playFloatAudio(samples: FloatArray, sampleRate: Int, volume: Float) =
        withContext(Dispatchers.IO) {
            val pcm16 = ShortArray(samples.size) { idx ->
                (samples[idx].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            }
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(pcm16.size * 2)

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()

            activeAudioTrack = track
            runCatching {
                track.setVolume(volume.coerceIn(0.1f, 1.0f))
                track.write(pcm16, 0, pcm16.size)
                track.play()
                val durationMs = ((pcm16.size.toDouble() / sampleRate) * 1000.0).toLong() + 120L
                kotlinx.coroutines.delay(durationMs)
            }
            runCatching { track.stop() }
            runCatching { track.release() }
            if (activeAudioTrack === track) activeAudioTrack = null
        }

    fun stopSpeaking() {
        pendingAndroidSpeak = null
        speakJob?.cancel()
        speakJob = null
        activeAudioTrack?.let { track ->
            runCatching { track.pause() }
            runCatching { track.flush() }
            runCatching { track.release() }
        }
        activeAudioTrack = null
        androidTts?.let { runCatching { it.stop() } }
        _isSpeaking.value = false
    }

    fun release() {
        stopSpeaking()
        releaseAndroidTts()
        sherpaTts?.let { runCatching { it.release() } }
        sherpaTts = null
    }

    private fun releaseAndroidTts() {
        androidTts?.let {
            runCatching { it.stop() }
            runCatching { it.shutdown() }
        }
        androidTts = null
        isAndroidReady = false
    }

    companion object {
        fun normalizeForSpeech(text: String): String = text
            .replace("km/h", "kilometers per hour")
            .replace("mph", "miles per hour")
            .replace("°C", " degrees Celsius")
            .replace("°F", " degrees Fahrenheit")
            .replace("DND", "Do Not Disturb")
            .replace("OCR", "O C R")
    }
}
