package app.leo.assistant

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.leo.assistant.commands.device.FlashlightController
import app.leo.assistant.commands.search.BrowserDiscovery
import app.leo.assistant.commands.search.SearchAndWeatherExecutor
import app.leo.assistant.diagnostics.DiagnosticsCollector
import app.leo.assistant.ocr.OfflineOcrProcessor
import app.leo.assistant.permissions.LeoPermissionManager
import app.leo.assistant.speech.recognition.OfflineSpeechCoordinator
import app.leo.assistant.speech.synthesis.LeoTtsManager
import app.leo.assistant.storage.LeoPreferences
import app.leo.assistant.storage.LeoPreferencesRepository
import app.leo.assistant.storage.ReminderRecord
import app.leo.assistant.storage.ReminderStore
import app.leo.assistant.storage.SearchProviderOption
import app.leo.assistant.storage.ThemeMode
import app.leo.assistant.training.VoiceAndUsageTrainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import java.util.concurrent.Executors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AndroidIntegrationRobolectricTest {

    @Test
    fun preferencesRepository_persistsAndResetsCleanly() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = LeoPreferencesRepository(context)
        repo.resetAllPreferences()

        repo.update {
            it.copy(
                themeMode = ThemeMode.AMOLED,
                ttsSpeed = 1.35f,
                searchProvider = SearchProviderOption.DUCKDUCKGO
            )
        }
        val saved = repo.preferences.first()
        assertEquals(ThemeMode.AMOLED, saved.themeMode)
        assertEquals(1.35f, saved.ttsSpeed, 0.01f)
        assertEquals(SearchProviderOption.DUCKDUCKGO, saved.searchProvider)

        repo.resetAllPreferences()
        val reset = repo.preferences.first()
        assertEquals(ThemeMode.SYSTEM, reset.themeMode)
        assertEquals(SearchProviderOption.GOOGLE, reset.searchProvider)
    }

    @Test
    fun searchExecutor_formatsProviderUrlsAccurately() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val discovery = BrowserDiscovery(context)
        val executor = SearchAndWeatherExecutor(context, discovery)

        val ddgUrl = executor.buildSearchUrl(
            "petrol pump",
            LeoPreferences(searchProvider = SearchProviderOption.DUCKDUCKGO)
        )
        assertEquals("https://duckduckgo.com/?q=petrol%20pump", ddgUrl)

        val customUrl = executor.buildSearchUrl(
            "kotlin",
            LeoPreferences(
                searchProvider = SearchProviderOption.CUSTOM,
                customSearchUrl = "https://search.example.org/?q={query}"
            )
        )
        assertEquals("https://search.example.org/?q=kotlin", customUrl)
    }

    @Test
    fun ttsPronunciationNormalization_expandsTechnicalAbbreviations() {
        val spoken = LeoTtsManager.normalizeForSpeech("Speed is 60 km/h at 24 °C with DND on.")
        assertTrue(spoken.contains("kilometers per hour"))
        assertTrue(spoken.contains("degrees Celsius"))
        assertTrue(spoken.contains("Do Not Disturb"))
    }

    @Test
    fun diagnosticsReport_excludesSensitiveDataAndIncludesEngineStatus() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val collector = DiagnosticsCollector(
            context = context,
            permissionManager = LeoPermissionManager(context),
            speechCoordinator = OfflineSpeechCoordinator(context),
            ttsManager = LeoTtsManager(context),
            ocrProcessor = OfflineOcrProcessor(context),
            flashlightController = FlashlightController(context)
        )
        val snap = collector.collect(LeoPreferences())
        val report = collector.exportScrubbedReport(snap)
        assertTrue(report.contains("Leo Assistant Diagnostic Report"))
        assertTrue(report.contains("Configured Speech Engine:"))
        assertFalse(report.contains("Call Mom"))
        assertFalse(report.contains("9876543210"))
    }

    @Test
    fun reminderStore_persistsSortsAndCancelsLocally() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = ReminderStore(context)
        store.upsert(ReminderRecord(101, "Later task", 200_000L, true, 10L))
        store.upsert(ReminderRecord(102, "Earlier task", 100_000L, false, 10L))

        val list = store.getAll()
        assertEquals(2, list.size)
        assertEquals(102, list[0].id)
        assertEquals(101, list[1].id)

        store.remove(102)
        assertEquals(1, store.getAll().size)
        store.remove(101)
    }

    @Test
    fun voiceAndUsageTrainer_learnsCorrectionsAndTimeRankedShortcuts() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val trainer = VoiceAndUsageTrainer(context)
        trainer.resetAllTraining()

        trainer.addSpeechCorrection("set alarm for sex", "set alarm for 6")
        trainer.recordActionUsage("flashlight_on", "Flashlight", "Turn on flashlight", java.time.LocalTime.of(22, 0))
        trainer.recordActionUsage("flashlight_on", "Flashlight", "Turn on flashlight", java.time.LocalTime.of(22, 10))
        trainer.recordCalibratedVoiceSample(0.30f, 0.55f, "hey leo")

        val snap = trainer.state.first()
        assertEquals(1, snap.corrections.size)
        assertEquals("set alarm for 6", snap.corrections.first().intended)
        assertEquals(1, snap.voiceProfile.sampleCount)
        assertTrue(snap.voiceProfile.calibratedSilenceThreshold in 0.06f..0.22f)

        val ranked = trainer.topContextualShortcuts(snap, java.time.LocalTime.of(22, 30), limit = 3)
        assertEquals("Flashlight", ranked.first().first)
        trainer.resetAllTraining()
    }

    @Test
    fun screenSearchFileProviderAndLensIntent_resolveConfiguredPath() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val authority = "${context.packageName}.fileprovider"
        val provider = context.packageManager.resolveContentProvider(authority, android.content.pm.PackageManager.GET_META_DATA)
        org.junit.Assert.assertNotNull(provider)

        // Verify compiled file_paths.xml explicitly allows screen_search/ cache snapshots
        val xmlParser = context.resources.getXml(R.xml.file_paths)
        var hasScreenSearchRoot = false
        var event = xmlParser.eventType
        while (event != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            if (event == org.xmlpull.v1.XmlPullParser.START_TAG && xmlParser.name == "cache-path") {
                val p = xmlParser.getAttributeValue(null, "path")
                if (p == "screen_search/") hasScreenSearchRoot = true
            }
            event = xmlParser.next()
        }
        assertTrue(hasScreenSearchRoot)

        val uri = android.net.Uri.parse("content://$authority/screen_search/test_snap.jpg")
        val pm = org.robolectric.Shadows.shadowOf(context.packageManager)
        val ri = android.content.pm.ResolveInfo().apply {
            activityInfo = android.content.pm.ActivityInfo().apply {
                packageName = "com.google.android.googlequicksearchbox"
                name = "com.google.android.apps.search.lens.LensShareActivity"
                exported = true
            }
        }
        val probe = android.content.Intent(android.content.Intent.ACTION_SEND).apply { type = "image/jpeg" }
        @Suppress("DEPRECATION")
        pm.addResolveInfoForIntent(probe, ri)

        val executor = SearchAndWeatherExecutor(context, BrowserDiscovery(context))
        assertTrue(executor.canLaunchExternalLens())
        val (ok, _) = executor.searchImageInGoogleLens(uri)
        assertTrue(ok)
    }

    @Test
    fun ownerVoiceTrainingAndSpeakerMatching_enforcesOwnerProfile() = runTest {
        assertEquals(8, VoiceAndUsageTrainer.OWNER_TRAINING_SENTENCES.size)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val trainer = VoiceAndUsageTrainer(context)
        trainer.resetAllTraining()

        repeat(3) {
            trainer.recordCalibratedVoiceSample(rmsEnergy = 0.25f, bandRatio = 0.68f, phrase = "test", zcr = 0.08f)
        }
        trainer.setOwnerOnlyMode(true)
        val profile = trainer.state.first().voiceProfile
        assertTrue(profile.ownerOnlyMode)
        assertTrue(VoiceAndUsageTrainer.matchesOwnerVoice(profile, app.leo.assistant.training.AcousticSample(0.24f, 0.65f, 0.09f)))
        assertFalse(VoiceAndUsageTrainer.matchesOwnerVoice(profile, app.leo.assistant.training.AcousticSample(0.24f, 0.20f, 0.38f)))
        trainer.resetAllTraining()
    }

    @Test
    fun reminderNotificationDispatch_postsHighPriorityAlertWithSnoozeAndDoneActions() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val shadowApp = org.robolectric.Shadows.shadowOf(context as android.app.Application)
        shadowApp.grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val scheduler = app.leo.assistant.reminders.ReminderScheduler(context, ReminderStore(context))
        scheduler.showImmediateReminderNotification("Call Mom", LeoPreferences(), id = 4242)

        val nm = context.getSystemService(android.app.NotificationManager::class.java)
        val shadowNm = org.robolectric.Shadows.shadowOf(nm)
        val notif = shadowNm.getNotification(4242)
        org.junit.Assert.assertNotNull(notif)
        val actionTitles = notif.actions?.map { it.title.toString() }.orEmpty()
        assertTrue(actionTitles.contains("Snooze 10m"))
        assertTrue(actionTitles.contains("Done"))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun sessionCoordinator_blocksRevealSpamAndPausesAutoDismissWhileTyping() = runBlocking {
        val mainExecutor = Executors.newSingleThreadExecutor()
        val mainDispatcher = mainExecutor.asCoroutineDispatcher()
        Dispatchers.setMain(mainDispatcher)
        try {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val realApp = context as LeoApplication
            realApp.preferencesRepository.update {
                it.copy(
                    autoDismissAfterResponse = true,
                    autoDismissDelaySec = 2,
                    speakResponsesAloud = false
                )
            }
            var dismissCount = 0
            val coord = realApp.sessionCoordinator
            coord.endSession()
            coord.onRequestDismissSurface = { dismissCount++ }

            coord.submitInput("Tell me a riddle", isVoice = false)
            var waitLoops = 0
            while (waitLoops < 40 && coord.uiState.value.messages.none { m -> m.actions.any { a -> a.id == "reveal_answer" } }) {
                kotlinx.coroutines.delay(50)
                waitLoops++
            }
            val riddleMsg = coord.uiState.value.messages.last { m -> m.actions.any { a -> a.id == "reveal_answer" } }
            val revealAction = riddleMsg.actions.first { it.id == "reveal_answer" }

            // Spamming Reveal answer multiple times appends ONLY ONE answer
            coord.executeActionButton(revealAction, riddleMsg.id)
            coord.executeActionButton(revealAction, riddleMsg.id)
            coord.executeActionButton(revealAction, riddleMsg.id)
            kotlinx.coroutines.delay(150)

            val answerMsgs = coord.uiState.value.messages.filter { it.text.startsWith("Answer:") }
            assertEquals(1, answerMsgs.size)
            val updatedRiddle = coord.uiState.value.messages.first { it.id == riddleMsg.id }
            assertFalse(updatedRiddle.actions.any { it.id == "reveal_answer" })

            // While keyboard / user input is active, 2-second auto-dismiss MUST NOT fire
            coord.setUserInputActive(true)
            kotlinx.coroutines.delay(2600)
            assertEquals(0, dismissCount)
            assertEquals(null, coord.uiState.value.autoDismissCountdownSec)

            // Once idle and input closed, auto-dismiss completes cleanly after ~2s
            coord.setUserInputActive(false)
            var dismissLoops = 0
            while (dismissLoops < 40 && dismissCount == 0) {
                kotlinx.coroutines.delay(120)
                dismissLoops++
            }
            assertEquals(1, dismissCount)

            coord.endSession()
            realApp.preferencesRepository.resetAllPreferences()
        } finally {
            Dispatchers.resetMain()
            mainDispatcher.close()
        }
    }

    @Test
    fun wakeWordPrivacy_strictlyMatchesHeyLeoAndDefaultsScreenOffAndNoAutoListen() = runTest {
        val defaults = LeoPreferences()
        assertFalse(defaults.wakeWordEnabled)
        assertTrue(defaults.wakeWordPauseScreenOff)
        assertFalse(defaults.listenAfterWakeWord)

        val grammar = app.leo.assistant.assistant.activation.WakeWordMonitorService.buildStrictWakeGrammar("Leo")
        assertTrue(grammar.contains("hey leo"))
        assertFalse(grammar.contains("ok leo"))
        assertFalse(grammar.contains("\"leo\""))

        assertTrue(app.leo.assistant.assistant.activation.WakeWordMonitorService.matchesStrictWakePhrase("hey leo"))
        assertTrue(app.leo.assistant.assistant.activation.WakeWordMonitorService.matchesStrictWakePhrase("hey jarvis", "Jarvis"))
        assertFalse(app.leo.assistant.assistant.activation.WakeWordMonitorService.matchesStrictWakePhrase("ok leo"))
        assertFalse(app.leo.assistant.assistant.activation.WakeWordMonitorService.matchesStrictWakePhrase("leo"))
        assertFalse(app.leo.assistant.assistant.activation.WakeWordMonitorService.matchesStrictWakePhrase("call mom"))
        assertFalse(app.leo.assistant.assistant.activation.WakeWordMonitorService.matchesStrictWakePhrase("[unk]"))
    }
}
