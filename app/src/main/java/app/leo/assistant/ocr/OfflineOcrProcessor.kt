package app.leo.assistant.ocr

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume

data class OcrExtractionResult(
    val success: Boolean,
    val text: String = "",
    val blockCount: Int = 0,
    val errorMessage: String? = null
)

class OfflineOcrProcessor(private val context: Context) {

    // Bundled static Latin text recognizer: 100% offline, zero Play Services dependency.
    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    fun isBundledEngineAvailable(): Boolean = true

    suspend fun recognizeFromUri(uri: Uri): OcrExtractionResult {
        val image = runCatching { InputImage.fromFilePath(context, uri) }.getOrElse {
            return OcrExtractionResult(false, errorMessage = "Unable to load selected image: ${it.message}")
        }
        return processInputImage(image)
    }

    suspend fun recognizeFromFileAndDelete(file: File): OcrExtractionResult {
        val image = runCatching { InputImage.fromFilePath(context, Uri.fromFile(file)) }.getOrElse {
            runCatching { file.delete() }
            return OcrExtractionResult(false, errorMessage = "Unable to decode captured image.")
        }
        return try {
            processInputImage(image)
        } finally {
            // Never retain OCR photographs on disk after recognition
            runCatching { file.delete() }
        }
    }

    private suspend fun processInputImage(image: InputImage): OcrExtractionResult =
        suspendCancellableCoroutine { cont ->
            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    val cleaned = visionText.text.trim()
                    if (cleaned.isBlank()) {
                        cont.resume(
                            OcrExtractionResult(
                                success = true,
                                text = "",
                                blockCount = 0
                            )
                        )
                    } else {
                        cont.resume(
                            OcrExtractionResult(
                                success = true,
                                text = cleaned,
                                blockCount = visionText.textBlocks.size
                            )
                        )
                    }
                }
                .addOnFailureListener { err ->
                    cont.resume(
                        OcrExtractionResult(
                            success = false,
                            errorMessage = err.message ?: "Offline OCR recognition failed."
                        )
                    )
                }
        }

    fun copyToClipboard(text: String) {
        val cm = context.getSystemService(ClipboardManager::class.java) ?: return
        cm.setPrimaryClip(ClipData.newPlainText("Leo Extracted Text", text))
    }

    fun shareText(text: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        val chooser = Intent.createChooser(intent, "Share extracted text").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(chooser) }
    }

    fun close() {
        runCatching { recognizer.close() }
    }
}
