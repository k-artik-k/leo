package app.leo.assistant.training

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

private val Context.trainingDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "leo_local_training"
)

enum class DayBucket(val label: String) {
    MORNING("Morning"),
    AFTERNOON("Afternoon"),
    EVENING("Evening"),
    NIGHT("Night");

    companion object {
        fun current(time: LocalTime = LocalTime.now()): DayBucket = when (time.hour) {
            in 5..11 -> MORNING
            in 12..16 -> AFTERNOON
            in 17..21 -> EVENING
            else -> NIGHT
        }
    }
}

@Serializable
data class VoiceAcousticProfile(
    val sampleCount: Int = 0,
    val avgRms: Float = 0.08f,
    val calibratedSilenceThreshold: Float = 0.12f,
    val avgPitchBandRatio: Float = 0.5f,
    val avgZcr: Float = 0.10f,
    val ownerOnlyMode: Boolean = false,
    val lastCalibratedPhrase: String = "",
    val trainedAtEpochMs: Long = 0L
)

data class AcousticSample(
    val rmsEnergy: Float,
    val bandRatio: Float,
    val zeroCrossingRate: Float
)

@Serializable
data class SpeechCorrectionRule(
    val misheard: String,
    val intended: String
)

@Serializable
data class UsageStatEntry(
    val actionId: String,
    val label: String,
    val phrase: String,
    val totalCount: Int = 0,
    val bucketCounts: Map<String, Int> = emptyMap(),
    val lastUsedEpochMs: Long = 0L
)

data class TrainingSnapshot(
    val usageLearningEnabled: Boolean = true,
    val voiceProfile: VoiceAcousticProfile = VoiceAcousticProfile(),
    val corrections: List<SpeechCorrectionRule> = emptyList(),
    val usageStats: Map<String, UsageStatEntry> = emptyMap()
)

data class VoiceSampleCaptureResult(
    val success: Boolean,
    val recognizedText: String,
    val rmsEnergy: Float,
    val bandRatio: Float,
    val message: String
)

/**
 * 100% deterministic, zero-AI local training for:
 * 1) User voice calibration ("Hey Leo" enrollment & Vosk spoken-correction rules)
 * 2) Usage-based time-of-day shortcut ranking
 */
class VoiceAndUsageTrainer(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        val usageLearningEnabled = booleanPreferencesKey("usage_learning_enabled")
        val voiceProfileJson = stringPreferencesKey("voice_profile_json")
        val correctionsJson = stringPreferencesKey("speech_corrections_json")
        val usageStatsJson = stringPreferencesKey("usage_stats_json")
        val calibratedThreshold = floatPreferencesKey("calibrated_threshold")
    }

    val state: Flow<TrainingSnapshot> = context.trainingDataStore.data.map { prefs ->
        TrainingSnapshot(
            usageLearningEnabled = prefs[Keys.usageLearningEnabled] ?: true,
            voiceProfile = decodeProfile(prefs[Keys.voiceProfileJson]),
            corrections = decodeCorrections(prefs[Keys.correctionsJson]),
            usageStats = decodeUsage(prefs[Keys.usageStatsJson])
        )
    }

    suspend fun setUsageLearningEnabled(enabled: Boolean) {
        context.trainingDataStore.edit { it[Keys.usageLearningEnabled] = enabled }
    }

    suspend fun addSpeechCorrection(misheard: String, intended: String) {
        val m = misheard.trim().lowercase()
        val t = intended.trim()
        if (m.isBlank() || t.isBlank()) return
        context.trainingDataStore.edit { prefs ->
            val current = decodeCorrections(prefs[Keys.correctionsJson])
                .filterNot { it.misheard == m } + SpeechCorrectionRule(m, t)
            prefs[Keys.correctionsJson] = json.encodeToString(current)
        }
    }

    suspend fun removeSpeechCorrection(misheard: String) {
        context.trainingDataStore.edit { prefs ->
            val next = decodeCorrections(prefs[Keys.correctionsJson])
                .filterNot { it.misheard.equals(misheard, ignoreCase = true) }
            prefs[Keys.correctionsJson] = json.encodeToString(next)
        }
    }

    suspend fun recordActionUsage(
        actionId: String,
        label: String,
        phrase: String,
        nowTime: LocalTime = LocalTime.now(),
        nowMs: Long = System.currentTimeMillis()
    ) {
        context.trainingDataStore.edit { prefs ->
            val enabled = prefs[Keys.usageLearningEnabled] ?: true
            if (!enabled) return@edit
            val map = decodeUsage(prefs[Keys.usageStatsJson]).toMutableMap()
            val bucket = DayBucket.current(nowTime).name
            val existing = map[actionId]
            val updated = if (existing == null) {
                UsageStatEntry(
                    actionId = actionId,
                    label = label,
                    phrase = phrase,
                    totalCount = 1,
                    bucketCounts = mapOf(bucket to 1),
                    lastUsedEpochMs = nowMs
                )
            } else {
                val buckets = existing.bucketCounts.toMutableMap()
                buckets[bucket] = (buckets[bucket] ?: 0) + 1
                existing.copy(
                    label = label,
                    phrase = phrase,
                    totalCount = existing.totalCount + 1,
                    bucketCounts = buckets,
                    lastUsedEpochMs = nowMs
                )
            }
            map[actionId] = updated
            prefs[Keys.usageStatsJson] = json.encodeToString(map)
        }
    }

    suspend fun recordCalibratedVoiceSample(
        rmsEnergy: Float,
        bandRatio: Float,
        phrase: String,
        zcr: Float = 0.10f
    ) {
        context.trainingDataStore.edit { prefs ->
            val cur = decodeProfile(prefs[Keys.voiceProfileJson])
            val n = cur.sampleCount
            val nextRms = ((cur.avgRms * n) + rmsEnergy) / (n + 1)
            val nextRatio = ((cur.avgPitchBandRatio * n) + bandRatio) / (n + 1)
            val nextZcr = ((cur.avgZcr * n) + zcr) / (n + 1)
            val nextThresh = (nextRms * 0.52f).coerceIn(0.06f, 0.22f)
            val nextProfile = cur.copy(
                sampleCount = n + 1,
                avgRms = nextRms,
                calibratedSilenceThreshold = nextThresh,
                avgPitchBandRatio = nextRatio,
                avgZcr = nextZcr,
                lastCalibratedPhrase = phrase,
                trainedAtEpochMs = System.currentTimeMillis()
            )
            prefs[Keys.voiceProfileJson] = json.encodeToString(nextProfile)
            prefs[Keys.calibratedThreshold] = nextThresh
        }
    }

    suspend fun setOwnerOnlyMode(enabled: Boolean) {
        context.trainingDataStore.edit { prefs ->
            val cur = decodeProfile(prefs[Keys.voiceProfileJson])
            prefs[Keys.voiceProfileJson] = json.encodeToString(cur.copy(ownerOnlyMode = enabled))
        }
    }

    suspend fun getCalibratedThreshold(): Float =
        context.trainingDataStore.data.first()[Keys.calibratedThreshold] ?: 0.12f

    suspend fun resetAllTraining() {
        context.trainingDataStore.edit { it.clear() }
    }

    /**
     * Ranks top quick shortcuts for the current time of day using local usage frequencies.
     */
    fun topContextualShortcuts(
        snapshot: TrainingSnapshot,
        nowTime: LocalTime = LocalTime.now(),
        limit: Int = 5
    ): List<Pair<String, String>> {
        val defaults = listOf(
            "Alarm 7 AM" to "Set an alarm for 7 AM",
            "Flashlight" to "Turn on flashlight",
            "Weather" to "What's the weather today",
            "Timer 5m" to "Set a timer for 5 minutes",
            "Battery" to "Battery level"
        )
        if (!snapshot.usageLearningEnabled || snapshot.usageStats.isEmpty()) {
            return defaults.take(limit)
        }
        val bucket = DayBucket.current(nowTime).name
        val learned = snapshot.usageStats.values
            .sortedByDescending { entry ->
                val bucketWeight = (entry.bucketCounts[bucket] ?: 0) * 3
                bucketWeight + entry.totalCount
            }
            .take(limit)
            .map { it.label to it.phrase }

        return (learned + defaults)
            .distinctBy { it.first }
            .take(limit)
    }

    /**
     * Captures one short spoken voice enrollment sample (~2.6s), computes local DSP voice features
     * (RMS energy + Goertzel spectral energy ratio), and checks Vosk recognition. Zero AI/cloud.
     */
    @SuppressLint("MissingPermission")
    suspend fun captureVoiceEnrollmentSample(
        modelDir: java.io.File,
        targetPhrase: String = "hey leo"
    ): VoiceSampleCaptureResult = withContext(Dispatchers.IO) {
        val sampleRate = 16000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) {
            return@withContext VoiceSampleCaptureResult(false, "", 0f, 0.5f, "Microphone unavailable.")
        }
        val bufSize = maxOf(minBuf * 2, 4096)
        val recorder = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufSize
            )
        }.getOrNull() ?: return@withContext VoiceSampleCaptureResult(false, "", 0f, 0.5f, "Unable to open microphone.")

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return@withContext VoiceSampleCaptureResult(false, "", 0f, 0.5f, "Microphone permission denied or busy.")
        }

        val model = runCatching { Model(modelDir.absolutePath) }.getOrNull()
        val recognizer = model?.let { runCatching { Recognizer(it, sampleRate.toFloat()) }.getOrNull() }

        val pcmCollected = ArrayList<Short>(sampleRate * 3)
        val byteBuf = ByteArray(bufSize)

        runCatching { recorder.startRecording() }.onFailure {
            recognizer?.close()
            model?.close()
            recorder.release()
            return@withContext VoiceSampleCaptureResult(false, "", 0f, 0.5f, "Could not start recording.")
        }

        val startMs = System.currentTimeMillis()
        var recognized = ""
        try {
            while (System.currentTimeMillis() - startMs < 2600L) {
                val read = recorder.read(byteBuf, 0, byteBuf.size)
                if (read > 0) {
                    recognizer?.acceptWaveForm(byteBuf, read)
                    var i = 0
                    while (i + 1 < read) {
                        val s = ((byteBuf[i + 1].toInt() shl 8) or (byteBuf[i].toInt() and 0xFF)).toShort()
                        pcmCollected.add(s)
                        i += 2
                    }
                }
            }
            recognized = recognizer?.let {
                runCatching { JSONObject(it.finalResult).optString("text", "").trim() }.getOrDefault("")
            }.orEmpty()
        } finally {
            byteBuf.fill(0)
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
            runCatching { recognizer?.close() }
            runCatching { model?.close() }
        }

        if (pcmCollected.isEmpty()) {
            return@withContext VoiceSampleCaptureResult(false, "", 0f, 0.5f, "No audio captured.")
        }

        val samples = pcmCollected.toShortArray()
        val sig = computeAcousticSignature(samples, sampleRate)
        if (sig.rmsEnergy < 0.025f) {
            return@withContext VoiceSampleCaptureResult(
                false,
                recognized,
                sig.rmsEnergy,
                sig.bandRatio,
                "Voice too quiet. Speak clearly."
            )
        }

        recordCalibratedVoiceSample(sig.rmsEnergy, sig.bandRatio, recognized.ifBlank { targetPhrase }, sig.zeroCrossingRate)
        val heardNote = if (recognized.isNotBlank()) "Heard \"$recognized\"" else "Sample saved"
        VoiceSampleCaptureResult(
            success = true,
            recognizedText = recognized,
            rmsEnergy = sig.rmsEnergy,
            bandRatio = sig.bandRatio,
            message = "$heardNote • ${(sig.rmsEnergy * 100).toInt()}%"
        )
    }

    companion object {
        val OWNER_TRAINING_SENTENCES = listOf(
            "Hey Leo, set an alarm for seven AM",
            "Turn on the flashlight and mute volume",
            "What is the weather forecast for today",
            "Remind me to drink water in thirty minutes",
            "Open YouTube and search for classic music",
            "What is twenty five percent of eight hundred forty",
            "Tell me a riddle or flip a coin",
            "Search screen and read my notifications"
        )

        fun computeAcousticSignature(samples: ShortArray, sampleRate: Int = 16000): AcousticSample {
            if (samples.isEmpty()) return AcousticSample(0f, 0.5f, 0.1f)
            var sum = 0.0
            var crossings = 0
            for (i in samples.indices) {
                val n = samples[i] / 32768.0
                sum += n * n
                if (i > 0 && ((samples[i - 1] >= 0 && samples[i] < 0) || (samples[i - 1] < 0 && samples[i] >= 0))) {
                    crossings++
                }
            }
            val rms = (sqrt(sum / samples.size) * 4.5).toFloat().coerceIn(0f, 1f)
            val zcr = (crossings.toFloat() / samples.size.coerceAtLeast(1)).coerceIn(0.01f, 0.8f)

            val window = samples.take(4096)
            val low = goertzelMagnitude(window, 300.0, sampleRate)
            val high = goertzelMagnitude(window, 1800.0, sampleRate)
            val bandRatio = (low / (low + high + 1e-6)).toFloat().coerceIn(0.05f, 0.95f)
            return AcousticSample(rms, bandRatio, zcr)
        }

        fun matchesOwnerVoice(profile: VoiceAcousticProfile, sample: AcousticSample): Boolean {
            if (!profile.ownerOnlyMode || profile.sampleCount < 3) return true
            if (sample.rmsEnergy < 0.02f) return false
            val bandDiff = abs(sample.bandRatio - profile.avgPitchBandRatio)
            val zcrDiff = abs(sample.zeroCrossingRate - profile.avgZcr)
            return bandDiff <= 0.24f && zcrDiff <= 0.15f
        }

        private fun goertzelMagnitude(samples: List<Short>, targetFreq: Double, sampleRate: Int): Double {
            val omega = 2.0 * Math.PI * targetFreq / sampleRate
            val coeff = 2.0 * cos(omega)
            var q0 = 0.0
            var q1 = 0.0
            var q2 = 0.0
            for (s in samples) {
                q0 = coeff * q1 - q2 + (s / 32768.0)
                q2 = q1
                q1 = q0
            }
            val real = q1 - q2 * cos(omega)
            val imag = q2 * sin(omega)
            return abs(sqrt(real * real + imag * imag))
        }
    }

    private fun decodeProfile(raw: String?): VoiceAcousticProfile =
        if (raw.isNullOrBlank()) VoiceAcousticProfile()
        else runCatching { json.decodeFromString<VoiceAcousticProfile>(raw) }.getOrDefault(VoiceAcousticProfile())

    private fun decodeCorrections(raw: String?): List<SpeechCorrectionRule> =
        if (raw.isNullOrBlank()) emptyList()
        else runCatching { json.decodeFromString<List<SpeechCorrectionRule>>(raw) }.getOrDefault(emptyList())

    private fun decodeUsage(raw: String?): Map<String, UsageStatEntry> =
        if (raw.isNullOrBlank()) emptyMap()
        else runCatching { json.decodeFromString<Map<String, UsageStatEntry>>(raw) }.getOrDefault(emptyMap())
}
