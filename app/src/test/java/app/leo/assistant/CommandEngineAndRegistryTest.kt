package app.leo.assistant

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import app.leo.assistant.commands.applications.InstalledAppInfo
import app.leo.assistant.commands.applications.InstalledAppResolver
import app.leo.assistant.commands.communication.ActiveNotificationSummary
import app.leo.assistant.commands.communication.ContactMatch
import app.leo.assistant.commands.device.TorchActionResult
import app.leo.assistant.commands.search.BrowserDiscovery
import app.leo.assistant.commands.search.InstantKnowledgeCard
import app.leo.assistant.commands.search.LiveSearchEngine
import app.leo.assistant.commands.search.SearchAndWeatherExecutor
import app.leo.assistant.core.command.ClarificationRequest
import app.leo.assistant.core.command.CommandEnvironment
import app.leo.assistant.core.command.CommandRegistry
import app.leo.assistant.core.command.CommandResult
import app.leo.assistant.core.command.LensLaunchOutcome
import app.leo.assistant.core.command.StopwatchAction
import app.leo.assistant.core.command.SystemScreenTarget
import app.leo.assistant.core.context.LeoNeuralContextEngine
import app.leo.assistant.core.context.SoftIntent
import app.leo.assistant.core.context.UserMood
import app.leo.assistant.core.execution.CommandEngine
import app.leo.assistant.core.parameters.MathExpressionEvaluator
import app.leo.assistant.core.parameters.TimeDateParser
import app.leo.assistant.core.parameters.UnitConverter
import app.leo.assistant.core.parser.MultiIntentSplitter
import app.leo.assistant.core.parser.TextNormalizer
import app.leo.assistant.eastereggs.EasterEggEngine
import app.leo.assistant.eastereggs.EasterEggRegistry
import app.leo.assistant.eastereggs.SessionEggTracker
import app.leo.assistant.permissions.PermissionType
import app.leo.assistant.storage.CustomAliasEntry
import app.leo.assistant.storage.EasterEggProgressStore
import app.leo.assistant.storage.LeoPreferences
import app.leo.assistant.storage.ReminderRecord
import app.leo.assistant.storage.SearchProviderOption
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

private class FakeCommandEnvironment : CommandEnvironment {
    val grantedPermissions = mutableSetOf<PermissionType>()
    var internetAvailable = true
    var torchOn = false
    var torchMaxCalled = false
    var dndEnabled = false
    var lastAlarm: Pair<Int, Int>? = null
    var lastTimerSeconds: Int? = null
    var lastCalledNumber: String? = null
    var lastWhatsAppTarget: Pair<String?, String?>? = null
    var lastLaunchedApp: String? = null
    var lastWeatherQuery: String? = null
    var scheduledReminders = mutableListOf<ReminderRecord>()
    var fakeContacts = mutableListOf<ContactMatch>()
    var fakeApps = mutableListOf<InstalledAppInfo>()
    var dndShouldFail = false

    override fun hasPermission(type: PermissionType) = type in grantedPermissions
    override fun isInternetConnected() = internetAvailable

    override fun setTorch(enabled: Boolean): TorchActionResult {
        torchOn = enabled
        return TorchActionResult(true, if (enabled) "Flashlight turned on." else "Flashlight turned off.")
    }

    override fun toggleTorch(): TorchActionResult = setTorch(!torchOn)

    override fun setTorchMax(): TorchActionResult {
        torchOn = true
        torchMaxCalled = true
        return TorchActionResult(true, "Flashlight set to maximum brightness.")
    }

    override fun setTorchPercent(percent: Int): TorchActionResult {
        torchOn = percent > 0
        return TorchActionResult(true, "Flashlight set to $percent%.")
    }

    override fun adjustMediaVolume(raise: Boolean) = if (raise) "Volume increased." else "Volume lowered."
    override fun setMediaVolumePercent(percent: Int) = "Media volume set to $percent%."
    override fun muteMedia() = "Media audio muted."
    override fun restorePreviousVolume() = "Media volume restored."
    override fun setDndEnabled(enabled: Boolean): Pair<Boolean, String> {
        if (dndShouldFail) return false to "DND failed"
        dndEnabled = enabled
        return true to if (enabled) "Do Not Disturb turned on." else "Do Not Disturb turned off."
    }

    override fun adjustBrightness(deltaPercent: Int) = true to "Brightness adjusted."
    override fun setBrightnessPercent(percent: Int) = true to "Brightness set to $percent%."
    override fun readBatterySummary() = "Battery is at 82% (not charging)."
    override fun readDeviceInfoSummary() = "Device: Infinix GT 10 Pro • Battery: 82%"
    override fun openSystemScreen(target: SystemScreenTarget) = true to "Opened ${target.name}."

    override fun setAlarm(hour24: Int, minute: Int, label: String?): Pair<Boolean, String> {
        lastAlarm = hour24 to minute
        return true to "Sent alarm for $hour24:$minute to Clock."
    }

    override fun openAlarms() = true to "Opened alarms."
    override fun setTimer(seconds: Int, label: String?): Pair<Boolean, String> {
        lastTimerSeconds = seconds
        return true to "Sent timer for $seconds seconds."
    }

    override fun cancelTimer() = true to "Opened Clock to dismiss timer."
    override fun controlStopwatch(action: StopwatchAction) = "Stopwatch $action"

    override suspend fun scheduleReminder(title: String, triggerAtEpochMs: Long): Pair<Boolean, String> {
        scheduledReminders += ReminderRecord(scheduledReminders.size + 1, title, triggerAtEpochMs, true, 0L)
        return true to "Reminder set: \"$title\"."
    }

    override suspend fun listReminders() = scheduledReminders.toList()
    override suspend fun cancelReminder(query: String): ReminderRecord? {
        val m = scheduledReminders.firstOrNull { it.title.lowercase().contains(query.lowercase()) }
        if (m != null) scheduledReminders.remove(m)
        return m
    }

    override fun findContacts(query: String) = fakeContacts.filter { it.displayName.lowercase().contains(query.lowercase()) }
    override fun callNumber(number: String, displayName: String?, hasCallPermission: Boolean): Pair<Boolean, String> {
        lastCalledNumber = number
        return true to "Dialing $number"
    }

    override fun composeSms(numberOrEmpty: String?, messageBody: String?, displayName: String?) = true to "Opened SMS."
    override fun openWhatsApp(phoneNumber: String?, messageBody: String?, displayName: String?): Pair<Boolean, String> {
        lastWhatsAppTarget = phoneNumber to messageBody
        return true to "Opened WhatsApp."
    }
    override fun readActiveNotifications(): List<ActiveNotificationSummary> = emptyList()

    override fun findApps(query: String) = fakeApps.filter { it.label.lowercase().contains(query.lowercase()) }
    override fun listInstalledAppNames(limit: Int) = fakeApps.map { it.label }
    override fun launchApp(app: InstalledAppInfo): Pair<Boolean, String> {
        lastLaunchedApp = app.packageName
        return true to "Opened ${app.label}."
    }

    var lastSearchQuery: String? = null
    var searchScreenRequested = false
    var fakeKnowledgeCard: InstantKnowledgeCard? = null
    var fakeWeatherReport: app.leo.assistant.commands.search.WeatherReport? = null
    override suspend fun fetchWeatherReport(location: String?) = fakeWeatherReport
    override fun searchWeb(query: String, prefs: LeoPreferences, forceGoogle: Boolean): Pair<Boolean, String> {
        lastSearchQuery = query
        return true to "Searched for $query."
    }
    override fun openDirectUrl(url: String, prefs: LeoPreferences, label: String) = true to "Opened $label."
    override suspend fun fetchKnowledgeCard(query: String): InstantKnowledgeCard? = fakeKnowledgeCard
    override fun openWeather(location: String?, prefs: LeoPreferences): Pair<Boolean, String> {
        lastWeatherQuery = location ?: "today"
        return true to "Opened weather."
    }

    override fun openTranslation(phrase: String, targetLang: String, prefs: LeoPreferences) = true to "Opened translation."
    override fun openGoogleLensOrOcr(prefs: LeoPreferences) = LensLaunchOutcome.OpenLeoOcrFallback("Opened OCR.")
    override fun searchMaps(query: String, prefs: LeoPreferences) = true to "Opened Maps for $query."
    override fun startDirections(destination: String, prefs: LeoPreferences) = true to "Directions to $destination."
    override fun stopSpeaking() {}
    override fun requestOpenOcrScreen() {}
    override fun requestSearchScreen() { searchScreenRequested = true }
    override fun requestOpenTrainingScreen() {}
    override fun requestOpenDiscoveriesScreen() {}
    override suspend fun recordShortcutUsage(shortcutId: String, label: String, phrase: String) {}
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CommandEngineAndRegistryTest {

    private lateinit var context: Context
    private lateinit var env: FakeCommandEnvironment
    private lateinit var engine: CommandEngine

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        env = FakeCommandEnvironment().apply {
            grantedPermissions += PermissionType.NOTIFICATIONS
        }
        val eggStore = EasterEggProgressStore(context)
        val eggEngine = EasterEggEngine(EasterEggRegistry(), eggStore)
        val tracker = SessionEggTracker()
        val registry = CommandRegistry(env, eggEngine, tracker)
        engine = CommandEngine(env, registry, eggEngine, tracker)
    }

    @Test
    fun textNormalizer_stripsWakeWordsContractionsAndCustomAliases() {
        val norm = TextNormalizer.normalize(
            raw = "Hey Leo,   what's  25% of 840?!",
            assistantName = "Leo"
        )
        assertEquals("what is 25% of 840", norm)

        val aliased = TextNormalizer.normalize(
            raw = "Ok Leo, torch!",
            customAliases = listOf(CustomAliasEntry("torch!", "lumos"))
        )
        assertEquals("lumos", aliased)
    }

    @Test
    fun mathAndUnitConversions_workOfflineAccurately() {
        val pct = MathExpressionEvaluator.tryEvaluate("what is 25 percent of 840")
        assertNotNull(pct)
        assertEquals("210", pct!!.formattedValue)

        val expr = MathExpressionEvaluator.tryEvaluate("(12 + 8) * 3 - 5")
        assertNotNull(expr)
        assertEquals("55", expr!!.formattedValue)

        val dist = UnitConverter.tryConvert("convert 10 km to miles")
        assertNotNull(dist)
        assertTrue(dist!!.targetFormatted.startsWith("6.21"))

        val temp = UnitConverter.tryConvert("72 f to c")
        assertNotNull(temp)
        assertTrue(temp!!.targetFormatted.startsWith("22.22"))

        // Incompatible units rejected cleanly
        assertNull(UnitConverter.tryConvert("convert 10 km to kg"))
    }

    @Test
    fun multiIntentSplitter_splitsCompoundCommandsWhilePreservingSingleReminder() {
        val parts = MultiIntentSplitter.split(
            "i am leaving home. remind me to call mom at 7 pm, check the weather, and turn on do not disturb"
        )
        assertEquals(3, parts.size)
        assertEquals("remind me to call mom at 7 pm", parts[0])
        assertEquals("check the weather", parts[1])
        assertEquals("turn on do not disturb", parts[2])

        val single = MultiIntentSplitter.split("remind me to buy milk and bread at 6 pm")
        assertEquals(1, single.size)
    }

    @Test
    fun alarmAmbiguousTime_triggersClarificationAndCompletesOnReply() = runTest {
        val prefs = LeoPreferences()
        val first = engine.processInput("Set an alarm for 3:30", prefs)
        assertTrue(first is CommandResult.NeedsClarification)
        val req = (first as CommandResult.NeedsClarification).request as ClarificationRequest.PickOption
        assertEquals("am_pm", req.key)

        val second = engine.processInput("PM", prefs, isClarificationAnswer = true)
        assertTrue(second is CommandResult.Success)
        assertEquals(15 to 30, env.lastAlarm)
    }

    @Test
    fun alarmExplicitMeridiemFormats_neverAskAmPmClarification() = runTest {
        val prefs = LeoPreferences()
        val formats = listOf(
            "set an alarm for 3:30 pm",
            "set an alarm for 3:30 p.m.",
            "set an alarm for 3.30 pm",
            "set an alarm for 3.30 p.m.",
            "set an alarm for three thirty p.m."
        )
        for (phrase in formats) {
            env.lastAlarm = null
            val res = engine.processInput(phrase, prefs)
            assertTrue("Expected direct Success for '$phrase', got $res", res is CommandResult.Success)
            assertEquals("Wrong hour/min for '$phrase'", 15 to 30, env.lastAlarm)
        }
    }

    @Test
    fun callContact_handlesPermissionAmbiguityAndConfirmation() = runTest {
        val prefs = LeoPreferences()
        env.grantedPermissions += PermissionType.CONTACTS
        env.fakeContacts += listOf(
            ContactMatch("Mom", "+919876543210", "Mobile"),
            ContactMatch("Mom Work", "+911122334455", "Work")
        )

        // First asks for confirmation (sensitive action)
        val confirmStep = engine.processInput("Call Mom", prefs)
        assertTrue(confirmStep is CommandResult.NeedsConfirmation)

        // Confirming reaches disambiguation because 2 contacts match
        val clarifyStep = engine.confirmPendingAction()
        assertTrue(clarifyStep is CommandResult.NeedsClarification)

        val chosen = engine.processInput("Mom|+919876543210", prefs, isClarificationAnswer = true)
        assertTrue(chosen is CommandResult.Success)
        assertEquals("+919876543210", env.lastCalledNumber)
    }

    @Test
    fun multiActionCommand_reportsPartialSuccessHonestlyWhenOneStepFails() = runTest {
        env.grantedPermissions += PermissionType.DO_NOT_DISTURB
        env.dndShouldFail = true
        val prefs = LeoPreferences()

        val result = engine.processInput(
            "Remind me in 15 minutes to stretch, check the weather, and turn on Do Not Disturb",
            prefs
        )
        assertTrue(result is CommandResult.PartialSuccess)
        val partial = result as CommandResult.PartialSuccess
        assertEquals(3, partial.steps.size)
        assertTrue(partial.steps[0].succeeded)
        assertTrue(partial.steps[1].succeeded)
        assertTrue(!partial.steps[2].succeeded)
    }

    @Test
    fun offlineMode_blocksOnlineCommandsWithoutCloudFallbackWhileLocalMathWorks() = runTest {
        env.internetAvailable = false
        val prefs = LeoPreferences()

        val weather = engine.processInput("What's the weather today", prefs)
        assertTrue(weather is CommandResult.Failure)
        assertTrue((weather as CommandResult.Failure).message.contains("offline", ignoreCase = true))

        val math = engine.processInput("What's 25 percent of 840", prefs)
        assertTrue(math is CommandResult.Success)
        assertTrue((math as CommandResult.Success).message.contains("210"))
    }

    @Test
    fun appAmbiguity_disambiguatesAndLaunchesSelectedApp() = runTest {
        env.fakeApps += listOf(
            InstalledAppInfo("Chrome", "com.android.chrome", Intent()),
            InstalledAppInfo("Chrome Beta", "com.chrome.beta", Intent())
        )
        val prefs = LeoPreferences()
        val first = engine.processInput("Open Chrome", prefs)
        assertTrue(first is CommandResult.NeedsClarification)

        val second = engine.processInput("com.android.chrome", prefs, isClarificationAnswer = true)
        assertTrue(second is CommandResult.Success)
        assertEquals("com.android.chrome", env.lastLaunchedApp)
    }

    @Test
    fun sessionClear_wipesPendingStateCleanly() = runTest {
        val prefs = LeoPreferences()
        engine.processInput("Set an alarm for 7", prefs)
        assertNotNull(engine.sessionState.pendingClarification)

        engine.clearSession()
        assertNull(engine.sessionState.pendingClarification)
        assertNull(engine.sessionState.pendingConfirmation)
        assertTrue(engine.sessionState.clarificationAnswers.isEmpty())
    }

    @Test
    fun dateParsing_supportsRelativeAndDaysUntil() {
        val today = LocalDate.of(2026, 12, 4)
        val until = TimeDateParser.tryDateCalculation("how many days until dec 25", today)
        assertEquals("21 days until December 25, 2026.", until)

        val rem = TimeDateParser.parseReminder(
            "remind me in 20 minutes to check the oven",
            now = LocalDateTime.of(2026, 12, 4, 10, 0)
        )
        assertNotNull(rem)
        assertEquals("Check the oven", rem!!.title)
    }

    @Test
    fun functionalSpells_executeRealDeviceAndAppActions() = runTest {
        val prefs = LeoPreferences()
        env.fakeApps += InstalledAppInfo("YouTube", "com.google.android.youtube", Intent())

        assertTrue(engine.processInput("Lumos", prefs) is CommandResult.Success)
        assertTrue(env.torchOn)

        assertTrue(engine.processInput("Lumos Maxima", prefs) is CommandResult.Success)
        assertTrue(env.torchMaxCalled)

        assertTrue(engine.processInput("Nox", prefs) is CommandResult.Success)
        assertTrue(!env.torchOn)

        assertTrue(engine.processInput("Accio YouTube", prefs) is CommandResult.Success)
        assertEquals("com.google.android.youtube", env.lastLaunchedApp)

        assertTrue(engine.processInput("Finite", prefs) is CommandResult.Cancelled)
    }

    @Test
    fun disabledCommandsAndWebFallback_behaveLikeClassicAssistant() = runTest {
        val prefs = LeoPreferences(disabledCommandIds = setOf("flashlight_on", "finite_cancel"))
        val blocked = engine.processInput("Turn on flashlight", prefs)
        assertTrue(blocked is CommandResult.Failure)

        // Core safety cancel cannot be disabled even if listed in disabledCommandIds
        val cancelRes = engine.processInput("Finite", prefs)
        assertTrue(cancelRes is CommandResult.Cancelled)

        // General unknown questions automatically search Google when online
        env.internetAvailable = true
        val webFallback = engine.processInput("Who won the 2022 World Cup", prefs)
        assertTrue(webFallback is CommandResult.Success)
        assertEquals("Who won the 2022 World Cup", env.lastSearchQuery)

        // When offline, reports cleanly without silent fallback
        env.internetAvailable = false
        val offlineFallback = engine.processInput("Who won the 2022 World Cup", prefs)
        assertTrue(offlineFallback is CommandResult.Failure)
    }

    @Test
    fun spokenVoskWordNumbers_parseAlarmsTimersAndMathAccurately() = runTest {
        val prefs = LeoPreferences()

        val alarmWord = engine.processInput("set an alarm for six a m", prefs)
        assertTrue(alarmWord is CommandResult.Success)
        assertEquals(6 to 0, env.lastAlarm)

        val alarmHalfPast = engine.processInput("set alarm for seven thirty p m", prefs)
        assertTrue(alarmHalfPast is CommandResult.Success)
        assertEquals(19 to 30, env.lastAlarm)

        val timerWord = engine.processInput("set a timer for fifteen minutes", prefs)
        assertTrue(timerWord is CommandResult.Success)
        assertEquals(900, env.lastTimerSeconds)

        val mathWord = engine.processInput("what is twenty five percent of eight hundred forty", prefs)
        assertTrue(mathWord is CommandResult.Success)
        assertTrue((mathWord as CommandResult.Success).message.contains("210"))
    }

    @Test
    fun searchScreenCommand_triggersScreenScanHook() = runTest {
        val prefs = LeoPreferences()
        val res = engine.processInput("Search screen", prefs)
        assertTrue(res is CommandResult.Success)
        assertTrue(env.searchScreenRequested)
    }

    @Test
    fun instantKnowledgeCard_answersFactualQuestionsInlineWithGoogleAction() = runTest {
        val prefs = LeoPreferences(liveWebSuggestionsEnabled = true)
        env.internetAvailable = true
        env.fakeKnowledgeCard = InstantKnowledgeCard(
            title = "Nikola Tesla",
            summary = "Nikola Tesla was an inventor and electrical engineer.",
            sourceLabel = "Wikipedia",
            sourceUrl = "https://en.wikipedia.org/wiki/Nikola_Tesla"
        )
        val res = engine.processInput("Who is Nikola Tesla", prefs)
        assertTrue(res is CommandResult.Success)
        val ok = res as CommandResult.Success
        assertTrue(ok.message.contains("Nikola Tesla"))
        assertTrue(ok.actions.any { it.id == "search_web" })
        assertTrue(ok.actions.any { it.id == "open_url" })
    }

    @Test
    fun legacyAssistantGreetingsRiddlesAndGames_respondLocallyWithoutWebSearch() = runTest {
        val prefs = LeoPreferences()
        env.internetAvailable = true

        for (greeting in listOf("hi", "Hello", "Hey Leo", "OK Leo", "Good morning", "thank you", "bye")) {
            env.lastSearchQuery = null
            val res = engine.processInput(greeting, prefs)
            assertTrue("Expected greeting '$greeting' to succeed locally", res is CommandResult.Success)
            assertNull("Greeting '$greeting' must NOT open web search", env.lastSearchQuery)
        }

        val riddle = engine.processInput("Tell me a riddle", prefs) as CommandResult.Success
        assertTrue(riddle.actions.any { it.id == "reveal_answer" })
        assertTrue(riddle.actions.any { it.id == "run_command" })
        assertNull(env.lastSearchQuery)

        val fact = engine.processInput("Tell me a fun fact", prefs)
        assertTrue(fact is CommandResult.Success)

        val coin = engine.processInput("Flip a coin", prefs) as CommandResult.Success
        assertTrue(coin.actions.any { it.id == "run_command" })

        val dice = engine.processInput("Roll 2 dice", prefs) as CommandResult.Success
        assertTrue(dice.message.contains("total"))

        val randNum = engine.processInput("Pick a number between 5 and 10", prefs) as CommandResult.Success
        assertTrue(randNum.message.contains("between 5 and 10"))

        val rps = engine.processInput("Rock paper scissors", prefs) as CommandResult.Success
        assertEquals(3, rps.actions.size)

        assertTrue(env.fakeApps.size >= 0)
        // Verify opening YouTube sets dismissSurface = true so mini launcher closes right away
        val ytApp = InstalledAppInfo("YouTube", "com.google.android.youtube", Intent())
        env.fakeApps += ytApp
        val launchRes = engine.processInput("Open YouTube", prefs) as CommandResult.Success
        assertTrue(launchRes.dismissSurface)

        // Short casual nonsense must not hijack Chrome
        env.lastSearchQuery = null
        val shortUnknown = engine.processInput("blorp", prefs)
        assertTrue(shortUnknown is CommandResult.Unsupported)
        assertNull(env.lastSearchQuery)
    }

    @Test
    fun flashlightToggle_turnsOnAndOffAlternatingly() = runTest {
        val prefs = LeoPreferences()
        assertTrue(!env.torchOn)
        val first = engine.processInput("Toggle flashlight", prefs)
        assertTrue(first is CommandResult.Success)
        assertTrue(env.torchOn)

        val second = engine.processInput("Flashlight", prefs)
        assertTrue(second is CommandResult.Success)
        assertTrue(!env.torchOn)
    }

    @Test
    fun reminderMissingReason_asksForReasonAndNotificationPermission() = runTest {
        val prefs = LeoPreferences()
        // Without reason -> asks AM/PM first, then reason!
        val askAmPm = engine.processInput("Set a reminder for 7", prefs)
        assertTrue(askAmPm is CommandResult.NeedsClarification)

        val askReason = engine.processInput("PM", prefs, isClarificationAnswer = true)
        assertTrue(askReason is CommandResult.NeedsClarification)
        val reasonReq = (askReason as CommandResult.NeedsClarification).request as ClarificationRequest.ProvideValue
        assertEquals("reminder_title", reasonReq.key)

        val done = engine.processInput("Buy milk", prefs, isClarificationAnswer = true)
        assertTrue(done is CommandResult.Success)
        assertEquals("Buy milk", env.scheduledReminders.last().title)

        // Weather answers directly inside Leo/Mini Launcher when weather report is available
        env.fakeWeatherReport = app.leo.assistant.commands.search.WeatherReport(
            locationLabel = "Bengaluru, IN",
            tempC = 26,
            feelsLikeC = 27,
            conditionLabel = "Partly cloudy",
            highC = 28,
            lowC = 19,
            humidityPercent = 58,
            windKmh = 11
        )
        val weatherDirect = engine.processInput("What's the weather today", prefs) as CommandResult.Success
        assertTrue(weatherDirect.message.contains("26°C"))
        assertTrue(weatherDirect.message.contains("Bengaluru"))
        assertNull(env.lastWeatherQuery) // Did not kick user out to browser!
        assertTrue(!weatherDirect.dismissSurface) // Keeps mini launcher open to read weather card!

        // When notification permission missing -> prompts permission cleanly
        env.grantedPermissions.remove(PermissionType.NOTIFICATIONS)
        val needPerm = engine.processInput("Remind me in 10 minutes to stretch", prefs)
        assertTrue(needPerm is CommandResult.NeedsPermission)
    }

    @Test
    fun repeatedGreetingsAndMicChecks_respondLocallyWithoutWebSearch() = runTest {
        val prefs = LeoPreferences()
        env.internetAvailable = true
        for (phrase in listOf("hello hello", "hi hi", "testing testing", "can you hear me", "are you listening", "are you there")) {
            env.lastSearchQuery = null
            val res = engine.processInput(phrase, prefs)
            assertTrue("Failed '$phrase': $res", res is CommandResult.Success)
            assertNull("Must not open Chrome for '$phrase'", env.lastSearchQuery)
        }
    }

    @Test
    fun textShorthandAndCasualPhrases_returnVariedNonGenericReplies() = runTest {
        val prefs = LeoPreferences()
        env.internetAvailable = true

        val wydFirst = engine.processInput("wt r u dng", prefs) as CommandResult.Success
        val wydSecond = engine.processInput("what are you doing", prefs) as CommandResult.Success
        assertNull(env.lastSearchQuery)
        assertTrue(wydFirst.message != wydSecond.message)

        for (chat in listOf(
            "wyd", "hru", "hyd", "wbu", "gm", "gn", "thx", "lol", "u there", "bruh", "tell me something",
            "love you", "love u", "i love u", "miss u", "do you love me", "high five", "hug",
            "love you 3000", "compliment me", "you are awesome", "good leo", "how old are you"
        )) {
            env.lastSearchQuery = null
            val res = engine.processInput(chat, prefs)
            assertTrue("Expected casual phrase '$chat' to succeed locally, got $res", res is CommandResult.Success)
            assertNull("Casual phrase '$chat' must NOT trigger web search", env.lastSearchQuery)
        }
    }

    @Test
    fun spokenClarificationFollowup_handlesReminderReasonWithoutDialing() = runTest {
        val prefs = LeoPreferences()
        env.grantedPermissions += PermissionType.CONTACTS
        env.fakeContacts += ContactMatch("Mom", "+919876543210", "Mobile")

        val askReason = engine.processInput("Remind me at 7 PM", prefs)
        assertTrue(askReason is CommandResult.NeedsClarification)

        // Simulates user speaking or typing "Call Mom" in bottom box (isClarificationAnswer = false)
        val created = engine.processInput("Call Mom", prefs, isClarificationAnswer = false)
        assertTrue("Expected reminder to be created, got $created", created is CommandResult.Success)
        assertEquals("Call Mom", env.scheduledReminders.last().title)
        assertNull(env.lastCalledNumber)
    }

    @Test
    fun compactTimeAndNaturalWeatherPhrases_resolveCleanly() = runTest {
        val prefs = LeoPreferences()
        val alarm = engine.processInput("Set an alarm for 330 pm", prefs)
        assertTrue(alarm is CommandResult.Success)
        assertEquals(15 to 30, env.lastAlarm)

        env.internetAvailable = true
        env.fakeWeatherReport = app.leo.assistant.commands.search.WeatherReport(
            locationLabel = "Pune, IN",
            tempC = 28,
            feelsLikeC = 29,
            conditionLabel = "Clear",
            highC = 31,
            lowC = 20,
            humidityPercent = 40,
            windKmh = 9
        )
        val rain = engine.processInput("Is it going to rain", prefs) as CommandResult.Success
        assertTrue(rain.message.contains("Pune"))
    }

    @Test
    fun contextualFollowUps_resolveFlashlightVolumeDndBrightnessStopwatchReminders() = runTest {
        val prefs = LeoPreferences()
        env.grantedPermissions += setOf(
            PermissionType.DO_NOT_DISTURB,
            PermissionType.WRITE_SYSTEM_SETTINGS,
            PermissionType.NOTIFICATIONS
        )

        // Flashlight contextual follow-ups
        assertTrue(engine.processInput("Turn on flashlight", prefs) is CommandResult.Success)
        assertTrue(env.torchOn)
        val torchOff = engine.processInput("Turn it off", prefs)
        assertTrue("Expected torchOff Success, got $torchOff", torchOff is CommandResult.Success)
        assertFalse(env.torchOn)
        assertNull("Contextual 'Turn it off' must not trigger web search", env.lastSearchQuery)

        val torchBackOn = engine.processInput("Now turn it back on please", prefs)
        assertTrue(torchBackOn is CommandResult.Success)
        assertTrue(env.torchOn)

        // Do Not Disturb contextual follow-up
        assertTrue(engine.processInput("Turn on Do Not Disturb", prefs) is CommandResult.Success)
        assertTrue(env.dndEnabled)
        assertTrue(engine.processInput("Turn it off", prefs) is CommandResult.Success)
        assertFalse(env.dndEnabled)

        // Volume contextual follow-ups
        assertEquals("Volume increased.", (engine.processInput("Volume up", prefs) as CommandResult.Success).message)
        assertEquals("Volume lowered.", (engine.processInput("Turn it down", prefs) as CommandResult.Success).message)
        assertEquals("Media volume set to 45%.", (engine.processInput("Set it to 45%", prefs) as CommandResult.Success).message)
        assertEquals("Media audio muted.", (engine.processInput("Mute it", prefs) as CommandResult.Success).message)
        assertEquals("Media volume restored.", (engine.processInput("Turn it back on", prefs) as CommandResult.Success).message)
        assertNull(env.lastSearchQuery)

        // Brightness contextual follow-ups
        assertEquals("Brightness adjusted.", (engine.processInput("Increase brightness", prefs) as CommandResult.Success).message)
        assertEquals("Brightness adjusted.", (engine.processInput("Make it dimmer", prefs) as CommandResult.Success).message)
        assertEquals("Brightness set to 65%.", (engine.processInput("65%", prefs) as CommandResult.Success).message)

        // Stopwatch contextual follow-ups
        assertEquals("Stopwatch START", (engine.processInput("Start stopwatch", prefs) as CommandResult.Success).message)
        assertEquals("Stopwatch LAP", (engine.processInput("Lap it", prefs) as CommandResult.Success).message)
        assertEquals("Stopwatch STOP", (engine.processInput("Stop it", prefs) as CommandResult.Success).message)
        assertEquals("Stopwatch RESET", (engine.processInput("Reset it", prefs) as CommandResult.Success).message)

        // Reminder creation -> contextual cancellation
        assertTrue(engine.processInput("Remind me in 10 minutes to stretch", prefs) is CommandResult.Success)
        assertEquals(1, env.scheduledReminders.size)
        val cancelledRem = engine.processInput("Cancel it", prefs) as CommandResult.Success
        assertTrue(cancelledRem.message.contains("stretch", ignoreCase = true))
        assertTrue(env.scheduledReminders.isEmpty())

        // Clearing session clears contextual memory
        assertTrue(engine.processInput("Turn on flashlight", prefs) is CommandResult.Success)
        assertTrue(env.torchOn)
        engine.clearSession()
        engine.processInput("Turn it off", prefs)
        assertTrue("Cleared session must not turn off flashlight on 'Turn it off'", env.torchOn)
    }

    @Test
    fun stressTest_100MixedCommands_zeroCrashesAndConsistentState() = runTest {
        val prefs = LeoPreferences()
        val corpus = listOf(
            "hi", "hello hello", "set an alarm for 3:30 pm", "set a timer for 2 minutes",
            "toggle flashlight", "25% of 840", "10 km to miles", "tell me a riddle",
            "flip a coin", "roll a dice", "tell me a joke", "tell me a fun fact",
            "rock paper scissors", "what time is it", "lumos", "nox",
            "remind me in 5 minutes to drink water", "what can you do", "bruh", "thank you"
        )
        for (i in 0 until 100) {
            val res = engine.processInput(corpus[i % corpus.size], prefs)
            assertNotNull(res)
            assertTrue(
                "Unexpected failure at $i: ${corpus[i % corpus.size]} -> $res",
                res is CommandResult.Success || res is CommandResult.Unsupported || res is CommandResult.Cancelled
            )
            if (i % 17 == 0) engine.clearSession()
        }
    }

    @Test
    fun multiIntentSplitter_preservesDecimalsAndDomainsWhileSplittingSentences() {
        assertEquals(listOf("convert 3.5 km to miles"), MultiIntentSplitter.split("convert 3.5 km to miles"))
        assertEquals(listOf("12.5 * 4"), MultiIntentSplitter.split("12.5 * 4"))
        assertEquals(listOf("search wikipedia.org"), MultiIntentSplitter.split("search wikipedia.org"))
        val two = MultiIntentSplitter.split("turn on flashlight. open youtube")
        assertEquals(2, two.size)
        assertEquals("turn on flashlight", two[0])
        assertEquals("open youtube", two[1])
    }

    @Test
    fun timeDateParser_prefersAnchoredTimeOverBareQuantityAndSupportsWordDurations() {
        val zone = ZoneId.systemDefault()
        val now = LocalDateTime.of(2026, 12, 4, 10, 0)
        val anchored = TimeDateParser.parseReminder("remind me to buy 2 milks at 7 pm", now = now, zoneId = zone)
        assertNotNull(anchored)
        val anchoredDt = Instant.ofEpochMilli(anchored!!.triggerAtEpochMs).atZone(zone).toLocalDateTime()
        assertEquals(19, anchoredDt.hour)
        assertEquals(0, anchoredDt.minute)
        assertTrue(anchored.title.contains("buy 2 milks", ignoreCase = true))

        val wordDuration = TimeDateParser.parseReminder("remind me in five minutes to stretch", now = now, zoneId = zone)
        assertNotNull(wordDuration)
        val wordDt = Instant.ofEpochMilli(wordDuration!!.triggerAtEpochMs).atZone(zone).toLocalDateTime()
        assertEquals(10, wordDt.hour)
        assertEquals(5, wordDt.minute)
        assertEquals("Stretch", wordDuration.title)
    }

    @Test
    fun searchExecutor_blocksDangerousSchemesAndAllowsHttps() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val executor = SearchAndWeatherExecutor(ctx, BrowserDiscovery(ctx))
        assertFalse(executor.isSafeWebUrl("javascript:alert(1)"))
        assertFalse(executor.isSafeWebUrl("file:///etc/passwd"))
        assertFalse(executor.isSafeWebUrl("intent://scan/#Intent;end"))
        assertTrue(executor.isSafeWebUrl("https://en.wikipedia.org/wiki/Nikola_Tesla"))

        val unsafePrefs = LeoPreferences(
            searchProvider = SearchProviderOption.CUSTOM,
            customSearchUrl = "javascript:alert({query})"
        )
        val url = executor.buildSearchUrl("hello", unsafePrefs)
        assertTrue("Unsafe template must fall back to HTTPS Google URL, got $url", url.startsWith("https://www.google.com/search?q="))
    }

    @Test
    fun liveSearchEngine_filtersPrivateLocalCommandsFromWebAutocomplete() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val liveEngine = LiveSearchEngine(InstalledAppResolver(ctx), ctx)
        assertFalse(liveEngine.shouldFetchWebSuggestions("call mom"))
        assertFalse(liveEngine.shouldFetchWebSuggestions("remind me to pay rent"))
        assertFalse(liveEngine.shouldFetchWebSuggestions("25 * 4"))
        assertFalse(liveEngine.shouldFetchWebSuggestions("my wifi password"))
        assertTrue(liveEngine.shouldFetchWebSuggestions("eiffel tower height"))
    }

    @Test
    fun neuralContextEngine_classifiesMoodAndIndirectIntentsAndHandlesMoodRepliesWithoutWebHijack() = runTest {
        val prefs = LeoPreferences()
        val neural = LeoNeuralContextEngine()

        // Mood detection accuracy across emotional phrasings
        val tiredAnalysis = neural.analyze("i am so exhausted after a long day")
        assertEquals(UserMood.TIRED_STRESSED, tiredAnalysis.mood.mood)

        val frustratedAnalysis = neural.analyze("ugh nothing is working why does this happen")
        assertEquals(UserMood.FRUSTRATED, frustratedAnalysis.mood.mood)

        val happyAnalysis = neural.analyze("had a great day finished my work")
        assertEquals(UserMood.WARM_AFFECTIONATE, happyAnalysis.mood.mood)

        // End-to-end: tired message must answer warmly locally (NEVER hijack Chrome search)
        env.internetAvailable = true
        env.lastSearchQuery = null
        val tiredRes = engine.processInput("I am so exhausted today", prefs) as CommandResult.Success
        assertNull("Mood statement must never open web search", env.lastSearchQuery)
        assertTrue(tiredRes.actions.any { it.payload.contains("Do Not Disturb", ignoreCase = true) })

        // Fuzzy/indirect neural intent resolution: "it is too dark in here" -> FLASHLIGHT_ON
        assertFalse(env.torchOn)
        val fuzzyTorch = neural.analyze("it is too dark in here")
        assertEquals(SoftIntent.FLASHLIGHT_ON, fuzzyTorch.bestIntent?.intent)
        val torchRes = engine.processInput("it is too dark in here", prefs) as CommandResult.Success
        assertTrue("Expected flashlight to turn on via neural intent, got $torchRes", env.torchOn)
    }

    @Test
    fun riddleGuessingAndMathFollowUps_resolveNaturallyInContext() = runTest {
        val prefs = LeoPreferences()
        env.internetAvailable = true
        env.lastSearchQuery = null

        val riddle = engine.processInput("Tell me a riddle", prefs) as CommandResult.Success
        assertTrue(riddle.message.contains("keys", ignoreCase = true))
        val guessOk = engine.processInput("Is it a keyboard?", prefs) as CommandResult.Success
        assertTrue(guessOk.message.contains("keyboard", ignoreCase = true))
        assertNull(env.lastSearchQuery)

        // Stateful math chaining
        val calc1 = engine.processInput("25% of 840", prefs) as CommandResult.Success
        assertTrue(calc1.message.contains("210"))
        val doubled = engine.processInput("double it", prefs) as CommandResult.Success
        assertTrue("Expected 420, got ${doubled.message}", doubled.message.contains("420"))
        val plusEighty = engine.processInput("plus 80", prefs) as CommandResult.Success
        assertTrue("Expected 500, got ${plusEighty.message}", plusEighty.message.contains("500"))
        val halved = engine.processInput("half of that", prefs) as CommandResult.Success
        assertTrue("Expected 250, got ${halved.message}", halved.message.contains("250"))
    }

    @Test
    fun whatsappAmbiguousContact_resolvesClarificationWithFuzzyChoiceAndNormalizesTrailingPeriod() = runTest {
        val prefs = LeoPreferences()
        env.grantedPermissions += PermissionType.CONTACTS
        env.fakeContacts += ContactMatch("Mom Home", "1112223333", "Home")
        env.fakeContacts += ContactMatch("Mom Work", "4445556666", "Work")

        val ask = engine.processInput("Message Mom on WhatsApp saying dinner is ready", prefs)
        assertTrue("Expected Clarification for 2 Moms, got $ask", ask is CommandResult.NeedsClarification)

        // Spoken natural follow-up "the second one" picks Mom Work cleanly without looping
        val picked = engine.processInput("the second one", prefs)
        assertTrue("Expected WhatsApp Success after choosing option, got $picked", picked is CommandResult.Success)
        assertEquals("4445556666" to "dinner is ready", env.lastWhatsAppTarget)

        // Trailing period must not trigger web search on simple command
        env.lastSearchQuery = null
        val hiDot = engine.processInput("hi.", prefs)
        assertTrue(hiDot is CommandResult.Success)
        assertNull(env.lastSearchQuery)
    }
}
