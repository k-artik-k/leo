package app.leo.assistant.storage

import kotlinx.serialization.Serializable

enum class StartScreen(val label: String) {
    HOME("Home"),
    SEARCH("Search"),
    EXPLORE("Explore")
}

enum class ConfirmationMode(val label: String, val description: String) {
    SENSITIVE_ONLY("Sensitive actions only", "Confirm calls, messages, and high-impact actions"),
    ALWAYS("Always confirm", "Ask before executing actions"),
    MINIMAL("Minimal", "Only confirm calls and destructive changes")
}

enum class ThemeMode(val label: String) {
    SYSTEM("Follow system"),
    LIGHT("Light"),
    DARK("Dark"),
    AMOLED("AMOLED black")
}

enum class AccentColorOption(val label: String, val primaryHex: Long, val secondaryHex: Long) {
    CLASSIC_BLUE("Classic Google Blue", 0xFF1A73E8, 0xFFFBBC05),
    COBALT_TEAL("Cobalt Teal", 0xFF0D9488, 0xFF2563EB),
    WARM_AMBER("Warm Amber", 0xFFD97706, 0xFF1D4ED8),
    GRAPHITE("Slate Graphite", 0xFF475569, 0xFF0EA5E9),
    CRIMSON("Ruby Red", 0xFFDC2626, 0xFFF59E0B)
}

enum class UiDensity(val label: String) {
    COMPACT("Compact"),
    STANDARD("Standard"),
    COMFORTABLE("Comfortable")
}

enum class AnimationIntensity(val label: String) {
    FULL("Full"),
    SUBTLE("Subtle"),
    OFF("Minimal")
}

enum class ListeningAnimStyle(val label: String) {
    CLASSIC_BARS("Classic Resonance Bars"),
    PULSE_RING("Focused Ring"),
    MINIMAL_LINE("Clean Horizon Line")
}

enum class SpeakingAnimStyle(val label: String) {
    WAVE_DOTS("Cadence Dots"),
    BAR_EQUALIZER("Voice Bars"),
    STATIC_BADGE("Static Indicator")
}

enum class SpeechEnginePreference(val label: String, val description: String) {
    AUTO_ON_DEVICE("Auto (Best Offline)", "System on-device speech when installed, else local Vosk"),
    ANDROID_ON_DEVICE("Android On-Device", "System on-device SpeechRecognizer"),
    VOSK_OFFLINE("Vosk Local Offline", "Bundled offline English model")
}

enum class TtsBackendPreference(val label: String, val description: String) {
    ANDROID_SYSTEM("Android Text-to-Speech", "Voices provided by installed Android speech engines"),
    LOCAL_PIPER_PACK("Local Leo Voice Pack", "Offline Piper VITS neural voice pack via sherpa-onnx")
}

enum class SearchProviderOption(
    val id: String,
    val label: String,
    val urlTemplate: String
) {
    GOOGLE("google", "Google", "https://www.google.com/search?q={query}"),
    BING("bing", "Bing", "https://www.bing.com/search?q={query}"),
    DUCKDUCKGO("ddg", "DuckDuckGo", "https://duckduckgo.com/?q={query}"),
    BRAVE("brave", "Brave Search", "https://search.brave.com/search?q={query}"),
    CUSTOM("custom", "Custom Search URL", "https://www.google.com/search?q={query}");

    companion object {
        fun fromId(id: String): SearchProviderOption =
            entries.firstOrNull { it.id == id } ?: GOOGLE
    }
}

enum class PreferredEdge(val label: String) {
    RIGHT("Right edge"),
    LEFT("Left edge")
}

enum class ReminderNotificationStyle(val label: String) {
    STANDARD("Standard notification"),
    HIGH_PRIORITY("Heads-up alert")
}

enum class LockscreenVisibilityOption(val label: String) {
    PUBLIC("Show full reminder"),
    PRIVATE("Hide details on lock screen"),
    SECRET("Hide completely on lock screen")
}

@Serializable
data class CustomAliasEntry(
    val alias: String,
    val targetPhrase: String
)

data class LeoPreferences(
    // A. General
    val assistantDisplayName: String = "Leo",
    val startScreen: StartScreen = StartScreen.HOME,
    val autoListenOnSummon: Boolean = true,
    val autoDismissAfterResponse: Boolean = false,
    val autoDismissDelaySec: Int = 12,
    val showRecognizedSpeech: Boolean = true,
    val showResponseText: Boolean = true,
    val speakResponsesAloud: Boolean = true,
    val confirmationMode: ConfirmationMode = ConfirmationMode.SENSITIVE_ONLY,

    // B. Appearance
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val accentColor: AccentColorOption = AccentColorOption.CLASSIC_BLUE,
    val useDynamicColors: Boolean = false,
    val fontScale: Float = 1.0f,
    val uiDensity: UiDensity = UiDensity.STANDARD,
    val animationIntensity: AnimationIntensity = AnimationIntensity.FULL,
    val reducedMotion: Boolean = false,
    val listeningAnimStyle: ListeningAnimStyle = ListeningAnimStyle.CLASSIC_BARS,
    val speakingAnimStyle: SpeakingAnimStyle = SpeakingAnimStyle.WAVE_DOTS,
    val soundEffectsEnabled: Boolean = true,
    val hapticFeedbackEnabled: Boolean = true,

    // C. Floating Window
    val floatingShortcutEnabled: Boolean = false,
    val floatingPanelEnabled: Boolean = true,
    val floatingPanelAlpha: Float = 0.98f,
    val floatingPanelSizeFraction: Float = 0.96f,
    val shortcutSizeDp: Int = 56,
    val shortcutOpacity: Float = 0.90f,
    val preferredEdge: PreferredEdge = PreferredEdge.RIGHT,
    val edgeSnappingEnabled: Boolean = true,
    val autoHideShortcutInApp: Boolean = true,
    val expandOnDrag: Boolean = true,
    val collapseOnDrag: Boolean = true,
    val keepPanelVisibleDuringOps: Boolean = true,

    // D. Voice and Speech
    val speechEngine: SpeechEnginePreference = SpeechEnginePreference.AUTO_ON_DEVICE,
    val speechLocaleTag: String = "en-US",
    val listeningTimeoutSec: Int = 15,
    val showPartialTranscription: Boolean = true,
    val voskSensitivity: Float = 0.7f,

    val ttsBackend: TtsBackendPreference = TtsBackendPreference.ANDROID_SYSTEM,
    val ttsEnginePackage: String = "",
    val ttsVoiceName: String = "",
    val localVoicePackId: String = "",
    val ttsPitch: Float = 1.0f,
    val ttsSpeed: Float = 1.0f,
    val ttsVolume: Float = 1.0f,
    val normalizePronunciation: Boolean = true,

    // E. Activation
    val wakeWordEnabled: Boolean = false,
    val wakeWordSensitivity: Float = 0.65f,
    val wakeWordPauseScreenOff: Boolean = true,
    val listenAfterWakeWord: Boolean = false,

    // F. Search and Browser
    val searchProvider: SearchProviderOption = SearchProviderOption.GOOGLE,
    val customSearchUrl: String = "https://duckduckgo.com/?q={query}",
    val preferredBrowserPackage: String = "", // "" = System Default, "CHOOSER" = Always Ask
    val fallbackToOcrWhenLensUnavailable: Boolean = true,
    val liveWebSuggestionsEnabled: Boolean = true,

    // G. Commands and Shortcuts
    val disabledCommandIds: Set<String> = emptySet(),
    val favoriteCommandIds: Set<String> = setOf("flashlight_on", "set_alarm", "weather_check", "math_eval", "ocr_scan", "set_timer"),
    val customAliases: List<CustomAliasEntry> = emptyList(),
    val recentShortcutIds: List<String> = emptyList(),

    // I. Easter Eggs
    val easterEggsEnabled: Boolean = true,
    val easterEggSoundEnabled: Boolean = true,

    // J. Notifications and Reminders
    val reminderStyle: ReminderNotificationStyle = ReminderNotificationStyle.HIGH_PRIORITY,
    val reminderSoundEnabled: Boolean = true,
    val reminderVibrationEnabled: Boolean = true,
    val reminderLockscreenVisibility: LockscreenVisibilityOption = LockscreenVisibilityOption.PUBLIC
)
