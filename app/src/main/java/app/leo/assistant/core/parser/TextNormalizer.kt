package app.leo.assistant.core.parser

import app.leo.assistant.core.parameters.SpokenNumberNormalizer
import app.leo.assistant.storage.CustomAliasEntry
import app.leo.assistant.training.SpeechCorrectionRule

object TextNormalizer {

    private val contractions = listOf(
        Regex("\\bwhat's\\b") to "what is",
        Regex("\\bwhats\\b") to "what is",
        Regex("\\bwho's\\b") to "who is",
        Regex("\\bwhere's\\b") to "where is",
        Regex("\\bwhen's\\b") to "when is",
        Regex("\\bhow's\\b") to "how is",
        Regex("\\bit's\\b") to "it is",
        Regex("\\bi'm\\b") to "i am",
        Regex("\\bi've\\b") to "i have",
        Regex("\\bi'll\\b") to "i will",
        Regex("\\bi'd\\b") to "i would",
        Regex("\\bdon't\\b") to "do not",
        Regex("\\bcan't\\b") to "cannot",
        Regex("\\bwon't\\b") to "will not",
        Regex("\\blet's\\b") to "let us",
        Regex("\\bthere's\\b") to "there is"
    )

    fun normalize(
        raw: String,
        assistantName: String = "Leo",
        customAliases: List<CustomAliasEntry> = emptyList(),
        speechCorrections: List<SpeechCorrectionRule> = emptyList()
    ): String {
        var text = raw.trim()
            .replace('\u2019', '\'')
            .replace('\u2018', '\'')
            .replace('\u201C', '"')
            .replace('\u201D', '"')
            .replace(Regex("\\s+"), " ")
            .lowercase()

        val beforeWakeTrim = text
        // Strip polite / wake prefixes
        val safeName = Regex.escape(assistantName.trim().lowercase().ifBlank { "leo" })
        val wakePatterns = listOf(
            Regex("^(?:hey|ok|okay|hi|hello|yo)\\s+(?:leo|$safeName)[,.:!?\\s]*"),
            Regex("^(?:leo|$safeName)[,:]+\\s*"),
            Regex("^(?:please|can you|could you|would you)\\s+")
        )
        var changed = true
        while (changed) {
            changed = false
            for (pattern in wakePatterns) {
                val next = text.replace(pattern, "").trim()
                if (next != text) {
                    text = next
                    changed = true
                }
            }
        }

        // Bare wake greeting ("Hey Leo", "Hi Leo", "OK Leo", "Leo") should greet, not search the web.
        if (text.isBlank() && beforeWakeTrim.isNotBlank()) {
            return "hi"
        }

        // Apply learned local speech corrections first (e.g. misheard Vosk words)
        for (rule in speechCorrections) {
            val bad = rule.misheard.trim().lowercase()
            val good = rule.intended.trim().lowercase()
            if (bad.isNotBlank() && good.isNotBlank()) {
                if (text == bad) {
                    text = good
                } else {
                    text = text.replace(Regex("""\b${Regex.escape(bad)}\b"""), good)
                }
            }
        }

        // Apply custom user aliases before contraction cleanup if exact match
        val matchedAlias = customAliases.firstOrNull {
            it.alias.trim().lowercase() == text && it.targetPhrase.isNotBlank()
        }
        if (matchedAlias != null) {
            text = matchedAlias.targetPhrase.trim().lowercase()
        }

        for ((regex, replacement) in contractions) {
            text = text.replace(regex, replacement)
        }

        text = text.replace(Regex("[?!,;]+$"), "").trim()
        if (!Regex("""[a-z0-9]+\.[a-z]{2,}$""").containsMatchIn(text) && !text.endsWith("..")) {
            text = text.removeSuffix(".").trim()
        }
        text = SpokenNumberNormalizer.normalizeSpokenText(text)
        return text.replace(Regex("\\s+"), " ")
    }
}
