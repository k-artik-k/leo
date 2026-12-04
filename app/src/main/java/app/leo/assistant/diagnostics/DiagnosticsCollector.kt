package app.leo.assistant.diagnostics

import android.content.Context
import android.os.Build
import app.leo.assistant.BuildConfig
import app.leo.assistant.commands.device.FlashlightController
import app.leo.assistant.ocr.OfflineOcrProcessor
import app.leo.assistant.permissions.LeoPermissionManager
import app.leo.assistant.speech.recognition.OfflineSpeechCoordinator
import app.leo.assistant.speech.synthesis.LeoTtsManager
import app.leo.assistant.storage.LeoPreferences
import java.io.File

data class DiagnosticsSnapshot(
    val appVersion: String,
    val androidVersion: String,
    val deviceModel: String,
    val speechEngineLabel: String,
    val voskStatus: String,
    val androidOnDeviceStatus: String,
    val ttsStatus: String,
    val ocrStatus: String,
    val torchHardwareStatus: String,
    val voskDiskBytes: Long,
    val voicePackDiskBytes: Long,
    val tempCacheBytes: Long,
    val permissionLines: List<String>
)

class DiagnosticsCollector(
    private val context: Context,
    private val permissionManager: LeoPermissionManager,
    private val speechCoordinator: OfflineSpeechCoordinator,
    private val ttsManager: LeoTtsManager,
    private val ocrProcessor: OfflineOcrProcessor,
    private val flashlightController: FlashlightController
) {
    fun collect(prefs: LeoPreferences): DiagnosticsSnapshot {
        val voskBundled = speechCoordinator.voskModelManager.isBundledInAssets()
        val voskUnpacked = speechCoordinator.voskModelManager.isUnpacked()
        val voskDisk = speechCoordinator.voskModelManager.diskUsageBytes()
        val voicePackDisk = ttsManager.voicePackManager.totalDiskBytes()
        val cacheBytes = calculateCacheBytes()

        val torchStr = when {
            !flashlightController.isAvailable() -> "No flashlight hardware detected"
            flashlightController.supportsStrengthLevels() -> "Torch supported (variable strength API 33+ available)"
            else -> "Standard Torch on/off supported"
        }

        val permLines = permissionManager.getAllStatuses().map { status ->
            "${status.type.title}: ${if (status.isGranted) "GRANTED" else "NOT GRANTED"} (${status.detailNote})"
        }

        return DiagnosticsSnapshot(
            appVersion = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            androidVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
            speechEngineLabel = prefs.speechEngine.label,
            voskStatus = when {
                voskUnpacked -> "Bundled & unpacked locally"
                voskBundled -> "Bundled in app assets (unpacks on first mic use)"
                else -> "Missing asset model"
            },
            androidOnDeviceStatus = if (speechCoordinator.isAndroidOnDeviceAvailable()) {
                "Supported by device system recognizer"
            } else {
                "Unavailable on device (Vosk local engine recommended)"
            },
            ttsStatus = ttsManager.statusText.value,
            ocrStatus = if (ocrProcessor.isBundledEngineAvailable()) {
                "Bundled ML Kit Latin OCR ready (100% offline)"
            } else {
                "OCR unavailable"
            },
            torchHardwareStatus = torchStr,
            voskDiskBytes = voskDisk,
            voicePackDiskBytes = voicePackDisk,
            tempCacheBytes = cacheBytes,
            permissionLines = permLines
        )
    }

    fun clearTempCaches(): Long {
        val before = calculateCacheBytes()
        context.cacheDir.listFiles()?.forEach { child ->
            if (child.name != "diagnostics") {
                child.deleteRecursively()
            }
        }
        return before
    }

    /**
     * Generates a strictly privacy-scrubbed diagnostic report.
     * Excludes transcripts, contacts, reminders, notification text, and custom queries.
     */
    fun exportScrubbedReport(snapshot: DiagnosticsSnapshot): String = buildString {
        appendLine("=== Leo Assistant Diagnostic Report (Privacy-Scrubbed) ===")
        appendLine("Note: Transcripts, contacts, reminders, and personal inputs are excluded.")
        appendLine("App Version: ${snapshot.appVersion}")
        appendLine("OS: ${snapshot.androidVersion}")
        appendLine("Device: ${snapshot.deviceModel}")
        appendLine("Configured Speech Engine: ${snapshot.speechEngineLabel}")
        appendLine("Vosk Offline Model: ${snapshot.voskStatus} (${formatMb(snapshot.voskDiskBytes)})")
        appendLine("Android On-Device ASR: ${snapshot.androidOnDeviceStatus}")
        appendLine("TTS Status: ${snapshot.ttsStatus}")
        appendLine("Local Voice Packs Disk: ${formatMb(snapshot.voicePackDiskBytes)}")
        appendLine("OCR Engine: ${snapshot.ocrStatus}")
        appendLine("Flashlight Hardware: ${snapshot.torchHardwareStatus}")
        appendLine("Temp Cache: ${formatMb(snapshot.tempCacheBytes)}")
        appendLine("--- Permissions ---")
        snapshot.permissionLines.forEach { appendLine(it) }
    }

    private fun calculateCacheBytes(): Long =
        context.cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    companion object {
        fun formatMb(bytes: Long): String {
            if (bytes <= 0L) return "0.0 MB"
            return String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        }
    }
}
