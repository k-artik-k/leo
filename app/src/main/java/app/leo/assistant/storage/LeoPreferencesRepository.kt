package app.leo.assistant.storage

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.leoPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "leo_preferences"
)

class LeoPreferencesRepository(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        val assistantDisplayName = stringPreferencesKey("assistant_display_name")
        val startScreen = stringPreferencesKey("start_screen")
        val autoListenOnSummon = booleanPreferencesKey("auto_listen_on_summon")
        val autoDismissAfterResponse = booleanPreferencesKey("auto_dismiss_after_response")
        val autoDismissDelaySec = intPreferencesKey("auto_dismiss_delay_sec")
        val showRecognizedSpeech = booleanPreferencesKey("show_recognized_speech")
        val showResponseText = booleanPreferencesKey("show_response_text")
        val speakResponsesAloud = booleanPreferencesKey("speak_responses_aloud")
        val confirmationMode = stringPreferencesKey("confirmation_mode")

        val themeMode = stringPreferencesKey("theme_mode")
        val accentColor = stringPreferencesKey("accent_color")
        val useDynamicColors = booleanPreferencesKey("use_dynamic_colors")
        val fontScale = floatPreferencesKey("font_scale")
        val uiDensity = stringPreferencesKey("ui_density")
        val animationIntensity = stringPreferencesKey("animation_intensity")
        val reducedMotion = booleanPreferencesKey("reduced_motion")
        val listeningAnimStyle = stringPreferencesKey("listening_anim_style")
        val speakingAnimStyle = stringPreferencesKey("speaking_anim_style")
        val soundEffectsEnabled = booleanPreferencesKey("sound_effects_enabled")
        val hapticFeedbackEnabled = booleanPreferencesKey("haptic_feedback_enabled")

        val floatingShortcutEnabled = booleanPreferencesKey("floating_shortcut_enabled")
        val floatingPanelEnabled = booleanPreferencesKey("floating_panel_enabled")
        val floatingPanelAlpha = floatPreferencesKey("floating_panel_alpha")
        val floatingPanelSizeFraction = floatPreferencesKey("floating_panel_size_fraction")
        val shortcutSizeDp = intPreferencesKey("shortcut_size_dp")
        val shortcutOpacity = floatPreferencesKey("shortcut_opacity")
        val preferredEdge = stringPreferencesKey("preferred_edge")
        val edgeSnappingEnabled = booleanPreferencesKey("edge_snapping_enabled")
        val autoHideShortcutInApp = booleanPreferencesKey("auto_hide_shortcut_in_app")
        val expandOnDrag = booleanPreferencesKey("expand_on_drag")
        val collapseOnDrag = booleanPreferencesKey("collapse_on_drag")
        val keepPanelVisibleDuringOps = booleanPreferencesKey("keep_panel_visible_during_ops")

        val speechEngine = stringPreferencesKey("speech_engine")
        val speechLocaleTag = stringPreferencesKey("speech_locale_tag")
        val listeningTimeoutSec = intPreferencesKey("listening_timeout_sec")
        val showPartialTranscription = booleanPreferencesKey("show_partial_transcription")
        val voskSensitivity = floatPreferencesKey("vosk_sensitivity")

        val ttsBackend = stringPreferencesKey("tts_backend")
        val ttsEnginePackage = stringPreferencesKey("tts_engine_package")
        val ttsVoiceName = stringPreferencesKey("tts_voice_name")
        val localVoicePackId = stringPreferencesKey("local_voice_pack_id")
        val ttsPitch = floatPreferencesKey("tts_pitch")
        val ttsSpeed = floatPreferencesKey("tts_speed")
        val ttsVolume = floatPreferencesKey("tts_volume")
        val normalizePronunciation = booleanPreferencesKey("normalize_pronunciation")

        val wakeWordEnabled = booleanPreferencesKey("wake_word_enabled")
        val wakeWordSensitivity = floatPreferencesKey("wake_word_sensitivity")
        val wakeWordPauseScreenOff = booleanPreferencesKey("wake_word_pause_screen_off")
        val listenAfterWakeWord = booleanPreferencesKey("listen_after_wake_word")

        val searchProvider = stringPreferencesKey("search_provider")
        val customSearchUrl = stringPreferencesKey("custom_search_url")
        val preferredBrowserPackage = stringPreferencesKey("preferred_browser_package")
        val fallbackToOcrWhenLensUnavailable = booleanPreferencesKey("fallback_to_ocr_lens")
        val liveWebSuggestionsEnabled = booleanPreferencesKey("live_web_suggestions")

        val disabledCommandIds = stringSetPreferencesKey("disabled_command_ids")
        val favoriteCommandIds = stringSetPreferencesKey("favorite_command_ids")
        val customAliasesJson = stringPreferencesKey("custom_aliases_json")
        val recentShortcutIdsJson = stringPreferencesKey("recent_shortcut_ids_json")

        val easterEggsEnabled = booleanPreferencesKey("easter_eggs_enabled")
        val easterEggSoundEnabled = booleanPreferencesKey("easter_egg_sound_enabled")

        val reminderStyle = stringPreferencesKey("reminder_style")
        val reminderSoundEnabled = booleanPreferencesKey("reminder_sound_enabled")
        val reminderVibrationEnabled = booleanPreferencesKey("reminder_vibration_enabled")
        val reminderLockscreenVisibility = stringPreferencesKey("reminder_lockscreen_visibility")
    }

    val preferences: Flow<LeoPreferences> = context.leoPrefsDataStore.data.map { prefs ->
        val defaults = LeoPreferences()
        LeoPreferences(
            assistantDisplayName = prefs[Keys.assistantDisplayName]?.takeIf { it.isNotBlank() } ?: defaults.assistantDisplayName,
            startScreen = enumValue(prefs[Keys.startScreen], defaults.startScreen),
            autoListenOnSummon = prefs[Keys.autoListenOnSummon] ?: defaults.autoListenOnSummon,
            autoDismissAfterResponse = prefs[Keys.autoDismissAfterResponse] ?: defaults.autoDismissAfterResponse,
            autoDismissDelaySec = (prefs[Keys.autoDismissDelaySec] ?: defaults.autoDismissDelaySec).coerceIn(2, 30),
            showRecognizedSpeech = prefs[Keys.showRecognizedSpeech] ?: defaults.showRecognizedSpeech,
            showResponseText = prefs[Keys.showResponseText] ?: defaults.showResponseText,
            speakResponsesAloud = prefs[Keys.speakResponsesAloud] ?: defaults.speakResponsesAloud,
            confirmationMode = enumValue(prefs[Keys.confirmationMode], defaults.confirmationMode),

            themeMode = enumValue(prefs[Keys.themeMode], defaults.themeMode),
            accentColor = enumValue(prefs[Keys.accentColor], defaults.accentColor),
            useDynamicColors = prefs[Keys.useDynamicColors] ?: defaults.useDynamicColors,
            fontScale = (prefs[Keys.fontScale] ?: defaults.fontScale).coerceIn(0.85f, 1.3f),
            uiDensity = enumValue(prefs[Keys.uiDensity], defaults.uiDensity),
            animationIntensity = enumValue(prefs[Keys.animationIntensity], defaults.animationIntensity),
            reducedMotion = prefs[Keys.reducedMotion] ?: defaults.reducedMotion,
            listeningAnimStyle = enumValue(prefs[Keys.listeningAnimStyle], defaults.listeningAnimStyle),
            speakingAnimStyle = enumValue(prefs[Keys.speakingAnimStyle], defaults.speakingAnimStyle),
            soundEffectsEnabled = prefs[Keys.soundEffectsEnabled] ?: defaults.soundEffectsEnabled,
            hapticFeedbackEnabled = prefs[Keys.hapticFeedbackEnabled] ?: defaults.hapticFeedbackEnabled,

            floatingShortcutEnabled = prefs[Keys.floatingShortcutEnabled] ?: defaults.floatingShortcutEnabled,
            floatingPanelEnabled = prefs[Keys.floatingPanelEnabled] ?: defaults.floatingPanelEnabled,
            floatingPanelAlpha = (prefs[Keys.floatingPanelAlpha] ?: defaults.floatingPanelAlpha).coerceIn(0.65f, 1.0f),
            floatingPanelSizeFraction = (prefs[Keys.floatingPanelSizeFraction] ?: defaults.floatingPanelSizeFraction).coerceIn(0.70f, 1.0f),
            shortcutSizeDp = (prefs[Keys.shortcutSizeDp] ?: defaults.shortcutSizeDp).coerceIn(44, 72),
            shortcutOpacity = (prefs[Keys.shortcutOpacity] ?: defaults.shortcutOpacity).coerceIn(0.35f, 1.0f),
            preferredEdge = enumValue(prefs[Keys.preferredEdge], defaults.preferredEdge),
            edgeSnappingEnabled = prefs[Keys.edgeSnappingEnabled] ?: defaults.edgeSnappingEnabled,
            autoHideShortcutInApp = prefs[Keys.autoHideShortcutInApp] ?: defaults.autoHideShortcutInApp,
            expandOnDrag = prefs[Keys.expandOnDrag] ?: defaults.expandOnDrag,
            collapseOnDrag = prefs[Keys.collapseOnDrag] ?: defaults.collapseOnDrag,
            keepPanelVisibleDuringOps = prefs[Keys.keepPanelVisibleDuringOps] ?: defaults.keepPanelVisibleDuringOps,

            speechEngine = enumValue(prefs[Keys.speechEngine], defaults.speechEngine),
            speechLocaleTag = prefs[Keys.speechLocaleTag] ?: defaults.speechLocaleTag,
            listeningTimeoutSec = (prefs[Keys.listeningTimeoutSec] ?: defaults.listeningTimeoutSec).coerceIn(3, 20),
            showPartialTranscription = prefs[Keys.showPartialTranscription] ?: defaults.showPartialTranscription,
            voskSensitivity = (prefs[Keys.voskSensitivity] ?: defaults.voskSensitivity).coerceIn(0.2f, 1.0f),

            ttsBackend = enumValue(prefs[Keys.ttsBackend], defaults.ttsBackend),
            ttsEnginePackage = prefs[Keys.ttsEnginePackage] ?: defaults.ttsEnginePackage,
            ttsVoiceName = prefs[Keys.ttsVoiceName] ?: defaults.ttsVoiceName,
            localVoicePackId = prefs[Keys.localVoicePackId] ?: defaults.localVoicePackId,
            ttsPitch = (prefs[Keys.ttsPitch] ?: defaults.ttsPitch).coerceIn(0.6f, 1.6f),
            ttsSpeed = (prefs[Keys.ttsSpeed] ?: defaults.ttsSpeed).coerceIn(0.6f, 1.8f),
            ttsVolume = (prefs[Keys.ttsVolume] ?: defaults.ttsVolume).coerceIn(0.1f, 1.0f),
            normalizePronunciation = prefs[Keys.normalizePronunciation] ?: defaults.normalizePronunciation,

            wakeWordEnabled = prefs[Keys.wakeWordEnabled] ?: defaults.wakeWordEnabled,
            wakeWordSensitivity = (prefs[Keys.wakeWordSensitivity] ?: defaults.wakeWordSensitivity).coerceIn(0.3f, 0.95f),
            wakeWordPauseScreenOff = prefs[Keys.wakeWordPauseScreenOff] ?: defaults.wakeWordPauseScreenOff,
            listenAfterWakeWord = prefs[Keys.listenAfterWakeWord] ?: defaults.listenAfterWakeWord,

            searchProvider = SearchProviderOption.fromId(prefs[Keys.searchProvider] ?: defaults.searchProvider.id),
            customSearchUrl = prefs[Keys.customSearchUrl] ?: defaults.customSearchUrl,
            preferredBrowserPackage = prefs[Keys.preferredBrowserPackage] ?: defaults.preferredBrowserPackage,
            fallbackToOcrWhenLensUnavailable = prefs[Keys.fallbackToOcrWhenLensUnavailable] ?: defaults.fallbackToOcrWhenLensUnavailable,
            liveWebSuggestionsEnabled = prefs[Keys.liveWebSuggestionsEnabled] ?: defaults.liveWebSuggestionsEnabled,

            disabledCommandIds = prefs[Keys.disabledCommandIds] ?: defaults.disabledCommandIds,
            favoriteCommandIds = prefs[Keys.favoriteCommandIds] ?: defaults.favoriteCommandIds,
            customAliases = decodeList(prefs[Keys.customAliasesJson]),
            recentShortcutIds = decodeStringList(prefs[Keys.recentShortcutIdsJson]),

            easterEggsEnabled = prefs[Keys.easterEggsEnabled] ?: defaults.easterEggsEnabled,
            easterEggSoundEnabled = prefs[Keys.easterEggSoundEnabled] ?: defaults.easterEggSoundEnabled,

            reminderStyle = enumValue(prefs[Keys.reminderStyle], defaults.reminderStyle),
            reminderSoundEnabled = prefs[Keys.reminderSoundEnabled] ?: defaults.reminderSoundEnabled,
            reminderVibrationEnabled = prefs[Keys.reminderVibrationEnabled] ?: defaults.reminderVibrationEnabled,
            reminderLockscreenVisibility = enumValue(prefs[Keys.reminderLockscreenVisibility], defaults.reminderLockscreenVisibility)
        )
    }

    suspend fun update(block: (LeoPreferences) -> LeoPreferences) {
        context.leoPrefsDataStore.edit { prefs ->
            val current = mapPrefs(prefs)
            val updated = block(current)
            writePrefs(prefs, updated)
        }
    }

    suspend fun setAssistantDisplayName(name: String) = update {
        it.copy(assistantDisplayName = name.trim().take(24).ifBlank { "Leo" })
    }

    suspend fun recordShortcutUsed(shortcutId: String) {
        update { current ->
            val next = (listOf(shortcutId) + current.recentShortcutIds.filterNot { it == shortcutId }).take(6)
            current.copy(recentShortcutIds = next)
        }
    }

    suspend fun resetFloatingWindowDefaults() {
        val d = LeoPreferences()
        update {
            it.copy(
                floatingShortcutEnabled = d.floatingShortcutEnabled,
                floatingPanelEnabled = d.floatingPanelEnabled,
                floatingPanelAlpha = d.floatingPanelAlpha,
                floatingPanelSizeFraction = d.floatingPanelSizeFraction,
                shortcutSizeDp = d.shortcutSizeDp,
                shortcutOpacity = d.shortcutOpacity,
                preferredEdge = d.preferredEdge,
                edgeSnappingEnabled = d.edgeSnappingEnabled,
                autoHideShortcutInApp = d.autoHideShortcutInApp,
                expandOnDrag = d.expandOnDrag,
                collapseOnDrag = d.collapseOnDrag,
                keepPanelVisibleDuringOps = d.keepPanelVisibleDuringOps
            )
        }
    }

    suspend fun restoreVoiceDefaults() {
        val d = LeoPreferences()
        update {
            it.copy(
                ttsBackend = d.ttsBackend,
                ttsEnginePackage = d.ttsEnginePackage,
                ttsVoiceName = d.ttsVoiceName,
                localVoicePackId = d.localVoicePackId,
                ttsPitch = d.ttsPitch,
                ttsSpeed = d.ttsSpeed,
                ttsVolume = d.ttsVolume,
                normalizePronunciation = d.normalizePronunciation
            )
        }
    }

    suspend fun resetAllPreferences() {
        context.leoPrefsDataStore.edit { it.clear() }
    }

    private fun mapPrefs(prefs: Preferences): LeoPreferences {
        val d = LeoPreferences()
        return LeoPreferences(
            assistantDisplayName = prefs[Keys.assistantDisplayName] ?: d.assistantDisplayName,
            startScreen = enumValue(prefs[Keys.startScreen], d.startScreen),
            autoListenOnSummon = prefs[Keys.autoListenOnSummon] ?: d.autoListenOnSummon,
            autoDismissAfterResponse = prefs[Keys.autoDismissAfterResponse] ?: d.autoDismissAfterResponse,
            autoDismissDelaySec = prefs[Keys.autoDismissDelaySec] ?: d.autoDismissDelaySec,
            showRecognizedSpeech = prefs[Keys.showRecognizedSpeech] ?: d.showRecognizedSpeech,
            showResponseText = prefs[Keys.showResponseText] ?: d.showResponseText,
            speakResponsesAloud = prefs[Keys.speakResponsesAloud] ?: d.speakResponsesAloud,
            confirmationMode = enumValue(prefs[Keys.confirmationMode], d.confirmationMode),
            themeMode = enumValue(prefs[Keys.themeMode], d.themeMode),
            accentColor = enumValue(prefs[Keys.accentColor], d.accentColor),
            useDynamicColors = prefs[Keys.useDynamicColors] ?: d.useDynamicColors,
            fontScale = prefs[Keys.fontScale] ?: d.fontScale,
            uiDensity = enumValue(prefs[Keys.uiDensity], d.uiDensity),
            animationIntensity = enumValue(prefs[Keys.animationIntensity], d.animationIntensity),
            reducedMotion = prefs[Keys.reducedMotion] ?: d.reducedMotion,
            listeningAnimStyle = enumValue(prefs[Keys.listeningAnimStyle], d.listeningAnimStyle),
            speakingAnimStyle = enumValue(prefs[Keys.speakingAnimStyle], d.speakingAnimStyle),
            soundEffectsEnabled = prefs[Keys.soundEffectsEnabled] ?: d.soundEffectsEnabled,
            hapticFeedbackEnabled = prefs[Keys.hapticFeedbackEnabled] ?: d.hapticFeedbackEnabled,
            floatingShortcutEnabled = prefs[Keys.floatingShortcutEnabled] ?: d.floatingShortcutEnabled,
            floatingPanelEnabled = prefs[Keys.floatingPanelEnabled] ?: d.floatingPanelEnabled,
            floatingPanelAlpha = prefs[Keys.floatingPanelAlpha] ?: d.floatingPanelAlpha,
            floatingPanelSizeFraction = prefs[Keys.floatingPanelSizeFraction] ?: d.floatingPanelSizeFraction,
            shortcutSizeDp = prefs[Keys.shortcutSizeDp] ?: d.shortcutSizeDp,
            shortcutOpacity = prefs[Keys.shortcutOpacity] ?: d.shortcutOpacity,
            preferredEdge = enumValue(prefs[Keys.preferredEdge], d.preferredEdge),
            edgeSnappingEnabled = prefs[Keys.edgeSnappingEnabled] ?: d.edgeSnappingEnabled,
            autoHideShortcutInApp = prefs[Keys.autoHideShortcutInApp] ?: d.autoHideShortcutInApp,
            expandOnDrag = prefs[Keys.expandOnDrag] ?: d.expandOnDrag,
            collapseOnDrag = prefs[Keys.collapseOnDrag] ?: d.collapseOnDrag,
            keepPanelVisibleDuringOps = prefs[Keys.keepPanelVisibleDuringOps] ?: d.keepPanelVisibleDuringOps,
            speechEngine = enumValue(prefs[Keys.speechEngine], d.speechEngine),
            speechLocaleTag = prefs[Keys.speechLocaleTag] ?: d.speechLocaleTag,
            listeningTimeoutSec = prefs[Keys.listeningTimeoutSec] ?: d.listeningTimeoutSec,
            showPartialTranscription = prefs[Keys.showPartialTranscription] ?: d.showPartialTranscription,
            voskSensitivity = prefs[Keys.voskSensitivity] ?: d.voskSensitivity,
            ttsBackend = enumValue(prefs[Keys.ttsBackend], d.ttsBackend),
            ttsEnginePackage = prefs[Keys.ttsEnginePackage] ?: d.ttsEnginePackage,
            ttsVoiceName = prefs[Keys.ttsVoiceName] ?: d.ttsVoiceName,
            localVoicePackId = prefs[Keys.localVoicePackId] ?: d.localVoicePackId,
            ttsPitch = prefs[Keys.ttsPitch] ?: d.ttsPitch,
            ttsSpeed = prefs[Keys.ttsSpeed] ?: d.ttsSpeed,
            ttsVolume = prefs[Keys.ttsVolume] ?: d.ttsVolume,
            normalizePronunciation = prefs[Keys.normalizePronunciation] ?: d.normalizePronunciation,
            wakeWordEnabled = prefs[Keys.wakeWordEnabled] ?: d.wakeWordEnabled,
            wakeWordSensitivity = prefs[Keys.wakeWordSensitivity] ?: d.wakeWordSensitivity,
            wakeWordPauseScreenOff = prefs[Keys.wakeWordPauseScreenOff] ?: d.wakeWordPauseScreenOff,
            listenAfterWakeWord = prefs[Keys.listenAfterWakeWord] ?: d.listenAfterWakeWord,
            searchProvider = SearchProviderOption.fromId(prefs[Keys.searchProvider] ?: d.searchProvider.id),
            customSearchUrl = prefs[Keys.customSearchUrl] ?: d.customSearchUrl,
            preferredBrowserPackage = prefs[Keys.preferredBrowserPackage] ?: d.preferredBrowserPackage,
            fallbackToOcrWhenLensUnavailable = prefs[Keys.fallbackToOcrWhenLensUnavailable] ?: d.fallbackToOcrWhenLensUnavailable,
            liveWebSuggestionsEnabled = prefs[Keys.liveWebSuggestionsEnabled] ?: d.liveWebSuggestionsEnabled,
            disabledCommandIds = prefs[Keys.disabledCommandIds] ?: d.disabledCommandIds,
            favoriteCommandIds = prefs[Keys.favoriteCommandIds] ?: d.favoriteCommandIds,
            customAliases = decodeList(prefs[Keys.customAliasesJson]),
            recentShortcutIds = decodeStringList(prefs[Keys.recentShortcutIdsJson]),
            easterEggsEnabled = prefs[Keys.easterEggsEnabled] ?: d.easterEggsEnabled,
            easterEggSoundEnabled = prefs[Keys.easterEggSoundEnabled] ?: d.easterEggSoundEnabled,
            reminderStyle = enumValue(prefs[Keys.reminderStyle], d.reminderStyle),
            reminderSoundEnabled = prefs[Keys.reminderSoundEnabled] ?: d.reminderSoundEnabled,
            reminderVibrationEnabled = prefs[Keys.reminderVibrationEnabled] ?: d.reminderVibrationEnabled,
            reminderLockscreenVisibility = enumValue(prefs[Keys.reminderLockscreenVisibility], d.reminderLockscreenVisibility)
        )
    }

    private fun writePrefs(prefs: androidx.datastore.preferences.core.MutablePreferences, u: LeoPreferences) {
        prefs[Keys.assistantDisplayName] = u.assistantDisplayName
        prefs[Keys.startScreen] = u.startScreen.name
        prefs[Keys.autoListenOnSummon] = u.autoListenOnSummon
        prefs[Keys.autoDismissAfterResponse] = u.autoDismissAfterResponse
        prefs[Keys.autoDismissDelaySec] = u.autoDismissDelaySec
        prefs[Keys.showRecognizedSpeech] = u.showRecognizedSpeech
        prefs[Keys.showResponseText] = u.showResponseText
        prefs[Keys.speakResponsesAloud] = u.speakResponsesAloud
        prefs[Keys.confirmationMode] = u.confirmationMode.name
        prefs[Keys.themeMode] = u.themeMode.name
        prefs[Keys.accentColor] = u.accentColor.name
        prefs[Keys.useDynamicColors] = u.useDynamicColors
        prefs[Keys.fontScale] = u.fontScale
        prefs[Keys.uiDensity] = u.uiDensity.name
        prefs[Keys.animationIntensity] = u.animationIntensity.name
        prefs[Keys.reducedMotion] = u.reducedMotion
        prefs[Keys.listeningAnimStyle] = u.listeningAnimStyle.name
        prefs[Keys.speakingAnimStyle] = u.speakingAnimStyle.name
        prefs[Keys.soundEffectsEnabled] = u.soundEffectsEnabled
        prefs[Keys.hapticFeedbackEnabled] = u.hapticFeedbackEnabled
        prefs[Keys.floatingShortcutEnabled] = u.floatingShortcutEnabled
        prefs[Keys.floatingPanelEnabled] = u.floatingPanelEnabled
        prefs[Keys.floatingPanelAlpha] = u.floatingPanelAlpha
        prefs[Keys.floatingPanelSizeFraction] = u.floatingPanelSizeFraction
        prefs[Keys.shortcutSizeDp] = u.shortcutSizeDp
        prefs[Keys.shortcutOpacity] = u.shortcutOpacity
        prefs[Keys.preferredEdge] = u.preferredEdge.name
        prefs[Keys.edgeSnappingEnabled] = u.edgeSnappingEnabled
        prefs[Keys.autoHideShortcutInApp] = u.autoHideShortcutInApp
        prefs[Keys.expandOnDrag] = u.expandOnDrag
        prefs[Keys.collapseOnDrag] = u.collapseOnDrag
        prefs[Keys.keepPanelVisibleDuringOps] = u.keepPanelVisibleDuringOps
        prefs[Keys.speechEngine] = u.speechEngine.name
        prefs[Keys.speechLocaleTag] = u.speechLocaleTag
        prefs[Keys.listeningTimeoutSec] = u.listeningTimeoutSec
        prefs[Keys.showPartialTranscription] = u.showPartialTranscription
        prefs[Keys.voskSensitivity] = u.voskSensitivity
        prefs[Keys.ttsBackend] = u.ttsBackend.name
        prefs[Keys.ttsEnginePackage] = u.ttsEnginePackage
        prefs[Keys.ttsVoiceName] = u.ttsVoiceName
        prefs[Keys.localVoicePackId] = u.localVoicePackId
        prefs[Keys.ttsPitch] = u.ttsPitch
        prefs[Keys.ttsSpeed] = u.ttsSpeed
        prefs[Keys.ttsVolume] = u.ttsVolume
        prefs[Keys.normalizePronunciation] = u.normalizePronunciation
        prefs[Keys.wakeWordEnabled] = u.wakeWordEnabled
        prefs[Keys.wakeWordSensitivity] = u.wakeWordSensitivity
        prefs[Keys.wakeWordPauseScreenOff] = u.wakeWordPauseScreenOff
        prefs[Keys.listenAfterWakeWord] = u.listenAfterWakeWord
        prefs[Keys.searchProvider] = u.searchProvider.id
        prefs[Keys.customSearchUrl] = u.customSearchUrl
        prefs[Keys.preferredBrowserPackage] = u.preferredBrowserPackage
        prefs[Keys.fallbackToOcrWhenLensUnavailable] = u.fallbackToOcrWhenLensUnavailable
        prefs[Keys.liveWebSuggestionsEnabled] = u.liveWebSuggestionsEnabled
        prefs[Keys.disabledCommandIds] = u.disabledCommandIds
        prefs[Keys.favoriteCommandIds] = u.favoriteCommandIds
        prefs[Keys.customAliasesJson] = json.encodeToString(u.customAliases)
        prefs[Keys.recentShortcutIdsJson] = json.encodeToString(u.recentShortcutIds)
        prefs[Keys.easterEggsEnabled] = u.easterEggsEnabled
        prefs[Keys.easterEggSoundEnabled] = u.easterEggSoundEnabled
        prefs[Keys.reminderStyle] = u.reminderStyle.name
        prefs[Keys.reminderSoundEnabled] = u.reminderSoundEnabled
        prefs[Keys.reminderVibrationEnabled] = u.reminderVibrationEnabled
        prefs[Keys.reminderLockscreenVisibility] = u.reminderLockscreenVisibility.name
    }

    private inline fun <reified T : Enum<T>> enumValue(raw: String?, default: T): T =
        raw?.let { runCatching { enumValueOf<T>(it) }.getOrNull() } ?: default

    private fun decodeList(raw: String?): List<CustomAliasEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<CustomAliasEntry>>(raw) }.getOrDefault(emptyList())
    }

    private fun decodeStringList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
    }
}
