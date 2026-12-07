package app.leo.assistant.ui.search

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.leo.assistant.commands.applications.InstalledAppResolver
import app.leo.assistant.commands.search.InstantKnowledgeCard
import app.leo.assistant.commands.search.LiveSearchEngine
import app.leo.assistant.commands.search.LiveSuggestionItem
import app.leo.assistant.commands.search.SearchAndWeatherExecutor
import app.leo.assistant.ocr.OfflineOcrProcessor
import app.leo.assistant.storage.LeoPreferences
import app.leo.assistant.ui.theme.LeoControlShape
import app.leo.assistant.ui.theme.LocalLeoMetrics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchAndOcrScreen(
    prefs: LeoPreferences,
    searchExecutor: SearchAndWeatherExecutor,
    liveSearchEngine: LiveSearchEngine,
    appResolver: InstalledAppResolver,
    ocrProcessor: OfflineOcrProcessor,
    openCameraImmediately: Boolean,
    onConsumedOpenCameraFlag: () -> Unit,
    onBack: () -> Unit,
    onRunAssistantPhrase: (String) -> Unit,
    onVoiceSearchRequested: () -> Unit
) {
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val metrics = LocalLeoMetrics.current
    val scope = rememberCoroutineScope()

    var searchQuery by remember { mutableStateOf("") }
    var localSuggestions by remember { mutableStateOf<List<LiveSuggestionItem>>(emptyList()) }
    var webSuggestions by remember { mutableStateOf<List<LiveSuggestionItem.WebSuggestion>>(emptyList()) }
    var knowledgeCard by remember { mutableStateOf<InstantKnowledgeCard?>(null) }
    var isFetchingCard by remember { mutableStateOf(false) }
    var statusFeedback by remember { mutableStateOf<String?>(null) }

    var showCameraViewfinder by remember { mutableStateOf(false) }
    var isProcessingOcr by remember { mutableStateOf(false) }
    var extractedText by remember { mutableStateOf("") }
    var ocrStatusNote by remember { mutableStateOf<String?>(null) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showCameraViewfinder = true
            ocrStatusNote = null
        } else {
            ocrStatusNote = "Camera permission needed."
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                isProcessingOcr = true
                val res = ocrProcessor.recognizeFromUri(uri)
                isProcessingOcr = false
                if (res.success) {
                    extractedText = res.text
                    ocrStatusNote = if (res.text.isBlank()) "No text found." else null
                } else {
                    ocrStatusNote = res.errorMessage
                }
            }
        }
    }

    val fallbackDocPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                isProcessingOcr = true
                val res = ocrProcessor.recognizeFromUri(uri)
                isProcessingOcr = false
                if (res.success) {
                    extractedText = res.text
                    ocrStatusNote = if (res.text.isBlank()) "No text found." else null
                } else {
                    ocrStatusNote = res.errorMessage
                }
            }
        }
    }

    fun requestCameraOcr() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            showCameraViewfinder = true
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    fun submitLiveSearch(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        keyboardController?.hide()
        knowledgeCard = null
        statusFeedback = null
        scope.launch {
            if (prefs.liveWebSuggestionsEnabled) {
                isFetchingCard = true
                val card = liveSearchEngine.fetchInstantKnowledgeCard(q)
                isFetchingCard = false
                if (card != null) {
                    knowledgeCard = card
                    return@launch
                }
            }
            val url = searchExecutor.buildSearchUrl(q, prefs, forceGoogle = false)
            val (_, msg) = searchExecutor.openUrl(url, prefs, q)
            statusFeedback = msg
        }
    }

    // Live instant local + debounced Google autocomplete as user types
    LaunchedEffect(searchQuery, prefs.liveWebSuggestionsEnabled) {
        val q = searchQuery.trim()
        knowledgeCard = null
        if (q.isEmpty()) {
            localSuggestions = emptyList()
            webSuggestions = emptyList()
            return@LaunchedEffect
        }
        localSuggestions = withContext(Dispatchers.Default) {
            liveSearchEngine.localLiveSuggestions(q)
        }
        if (prefs.liveWebSuggestionsEnabled && liveSearchEngine.shouldFetchWebSuggestions(q)) {
            delay(220L)
            webSuggestions = liveSearchEngine.fetchWebAutocomplete(q)
        } else {
            webSuggestions = emptyList()
        }
    }

    LaunchedEffect(openCameraImmediately) {
        if (openCameraImmediately) {
            onConsumedOpenCameraFlag()
            requestCameraOcr()
        }
    }

    if (showCameraViewfinder) {
        BackHandler { showCameraViewfinder = false }
        CameraOcrViewfinder(
            onCapturedFile = { tempFile ->
                showCameraViewfinder = false
                scope.launch {
                    isProcessingOcr = true
                    val res = ocrProcessor.recognizeFromFileAndDelete(tempFile)
                    isProcessingOcr = false
                    if (res.success) {
                        extractedText = res.text
                        ocrStatusNote = if (res.text.isBlank()) "No text found." else null
                    } else {
                        ocrStatusNote = res.errorMessage
                    }
                }
            },
            onError = { err ->
                showCameraViewfinder = false
                ocrStatusNote = err
            },
            onClose = { showCameraViewfinder = false }
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = metrics.horizontalPadding, vertical = 8.dp)
    ) {
        // Live Search top bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search ${prefs.searchProvider.label}, apps, math...") },
                singleLine = true,
                shape = LeoControlShape,
                trailingIcon = {
                    Row {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear")
                            }
                        }
                        IconButton(onClick = onVoiceSearchRequested) {
                            Icon(Icons.Rounded.Mic, contentDescription = "Voice")
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submitLiveSearch(searchQuery) }),
                modifier = Modifier.weight(1f)
            )
        }

        // Compact OCR / Lens icon bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { requestCameraOcr() },
                shape = LeoControlShape,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Camera OCR")
            }
            OutlinedButton(
                onClick = {
                    runCatching {
                        photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }.onFailure {
                        fallbackDocPicker.launch("image/*")
                    }
                },
                shape = LeoControlShape,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Image OCR")
            }
        }

        if (isFetchingCard || isProcessingOcr) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(vertical = 8.dp)
            ) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(modifier = Modifier.width(10.dp))
                Text(if (isProcessingOcr) "Scanning..." else "Searching...")
            }
        }

        statusFeedback?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
        ocrStatusNote?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary)
        }

        // Knowledge Card result
        knowledgeCard?.let { card ->
            Surface(
                shape = LeoControlShape,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shadowElevation = 0.dp,
                tonalElevation = 0.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(card.title, style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(card.summary, style = MaterialTheme.typography.bodyLarge)
                    Spacer(modifier = Modifier.height(10.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                val url = searchExecutor.buildSearchUrl(searchQuery, prefs, forceGoogle = true)
                                searchExecutor.openUrl(url, prefs, "Google")
                            },
                            shape = LeoControlShape
                        ) {
                            Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Google")
                        }
                        OutlinedButton(
                            onClick = {
                                searchExecutor.openUrl(card.sourceUrl, prefs, card.sourceLabel)
                            },
                            shape = LeoControlShape,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(card.sourceLabel)
                        }
                    }
                }
            }
        }

        // Extracted OCR Text Card
        if (extractedText.isNotBlank()) {
            Surface(
                shape = LeoControlShape,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shadowElevation = 0.dp,
                tonalElevation = 0.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "Long press to select part of text",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    SelectionContainer {
                        Text(extractedText, style = MaterialTheme.typography.bodyLarge)
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                ocrProcessor.copyToClipboard(extractedText)
                                ocrStatusNote = "Copied."
                            },
                            shape = LeoControlShape,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Copy")
                        }
                        OutlinedButton(
                            onClick = { ocrProcessor.shareText(extractedText) },
                            shape = LeoControlShape,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Share")
                        }
                        OutlinedButton(
                            onClick = {
                                val url = searchExecutor.buildSearchUrl(extractedText.take(200), prefs)
                                searchExecutor.openUrl(url, prefs, "OCR search")
                            },
                            shape = LeoControlShape,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Search")
                        }
                        OutlinedButton(
                            onClick = {
                                searchExecutor.openTranslation(extractedText.take(350), "en", prefs)
                            },
                            shape = LeoControlShape,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Icon(Icons.Rounded.Translate, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Translate")
                        }
                    }
                }
            }
        }

        // Live Suggestions list (local + Google autocomplete)
        val combined = localSuggestions + webSuggestions
        LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (searchQuery.isNotBlank()) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { submitLiveSearch(searchQuery) }
                            .padding(vertical = 12.dp, horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = "Search \"${searchQuery.trim()}\"",
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                }
            }

            items(combined) { item ->
                val icon = when (item) {
                    is LiveSuggestionItem.InstantCalc -> Icons.Rounded.Calculate
                    is LiveSuggestionItem.AppShortcut -> Icons.Rounded.Apps
                    is LiveSuggestionItem.ActionSuggestion -> Icons.Rounded.Bolt
                    is LiveSuggestionItem.WebSuggestion -> Icons.Rounded.Search
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            keyboardController?.hide()
                            when (item) {
                                is LiveSuggestionItem.InstantCalc -> {
                                    ocrProcessor.copyToClipboard(item.copyValue)
                                    statusFeedback = "Copied ${item.copyValue}"
                                }
                                is LiveSuggestionItem.AppShortcut -> {
                                    appResolver.launchApp(item.app)
                                }
                                is LiveSuggestionItem.ActionSuggestion -> {
                                    onRunAssistantPhrase(item.commandPhrase)
                                }
                                is LiveSuggestionItem.WebSuggestion -> {
                                    searchQuery = item.label
                                    submitLiveSearch(item.label)
                                }
                            }
                        }
                        .padding(vertical = 11.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(item.label, style = MaterialTheme.typography.bodyLarge)
                        Text(item.subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
            }
        }
    }
}

@Composable
private fun CameraOcrViewfinder(
    onCapturedFile: (File) -> Unit,
    onError: (String) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var capturing by remember { mutableStateOf(false) }

    val previewView = remember {
        PreviewView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
    }

    DisposableEffect(lifecycleOwner) {
        val future = ProcessCameraProvider.getInstance(context)
        val executor = ContextCompat.getMainExecutor(context)
        future.addListener({
            runCatching {
                val provider = future.get()
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .build()
                imageCapture = capture
                provider.unbindAll()
                provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    capture
                )
            }.onFailure { err ->
                onError("Camera error: ${err.message}")
            }
        }, executor)

        onDispose {
            if (future.isDone) {
                runCatching { future.get().unbindAll() }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())

        IconButton(
            onClick = onClose,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(16.dp)
                .clip(LeoControlShape)
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f))
        ) {
            Icon(Icons.Rounded.Close, contentDescription = "Close")
        }

        Button(
            onClick = {
                val cap = imageCapture ?: return@Button
                if (capturing) return@Button
                capturing = true
                val ocrDir = File(context.cacheDir, "ocr").apply { mkdirs() }
                val tempFile = File(ocrDir, "capture_${System.currentTimeMillis()}.jpg")
                val opts = ImageCapture.OutputFileOptions.Builder(tempFile).build()
                cap.takePicture(
                    opts,
                    ContextCompat.getMainExecutor(context),
                    object : ImageCapture.OnImageSavedCallback {
                        override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                            onCapturedFile(tempFile)
                        }

                        override fun onError(exception: ImageCaptureException) {
                            capturing = false
                            runCatching { tempFile.delete() }
                            onError("Capture failed: ${exception.message}")
                        }
                    }
                )
            },
            shape = LeoControlShape,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 32.dp)
        ) {
            Icon(Icons.Rounded.CameraAlt, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text(if (capturing) "Scanning..." else "Scan")
        }
    }
}
