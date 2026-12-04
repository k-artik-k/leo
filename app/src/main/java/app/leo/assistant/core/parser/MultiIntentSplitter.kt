package app.leo.assistant.core.parser

object MultiIntentSplitter {

    private val conversationalPreambles = listOf(
        Regex("^i am leaving home\\b[,.\\s]*"),
        Regex("^i am going to bed\\b[,.\\s]*"),
        Regex("^good morning\\b[,!\\s]+(?=.+)"),
        Regex("^alright\\b[,\\s]+(?=.+)"),
        Regex("^okay\\b[,\\s]+(?=.+)")
    )

    private val actionStarters = listOf(
        "turn ", "switch ", "enable ", "disable ", "set ", "start ", "stop ", "pause ", "reset ",
        "open ", "launch ", "close ", "cancel ", "dismiss ", "remind ", "check ", "what ", "call ",
        "dial ", "text ", "send ", "message ", "whatsapp ", "search ", "find ", "navigate ",
        "directions ", "calculate ", "convert ", "increase ", "decrease ", "raise ", "lower ",
        "mute", "unmute", "lumos", "nox", "protego", "sonorus", "quietus", "silencio", "tempus",
        "revelio", "accio ", "read ", "show ", "tell ", "scan ", "translate ", "battery"
    )

    fun split(normalizedInput: String): List<String> {
        var cleaned = normalizedInput.trim()
        for (preamble in conversationalPreambles) {
            cleaned = cleaned.replace(preamble, "").trim()
        }
        if (cleaned.isEmpty()) return emptyList()

        // Never split math/date/reminder phrases unless a new action verb clearly starts after separator
        val firstPass = cleaned.split(Regex("\\s*(?:;|\\.|\\band then\\b|\\bthen\\b)\\s*"))
            .map { it.trim().trimEnd(',') }
            .filter { it.isNotEmpty() }

        val finalParts = mutableListOf<String>()
        for (segment in firstPass) {
            splitOnCommaOrAnd(segment, finalParts)
        }
        return finalParts.filter { it.isNotBlank() }
    }

    private fun splitOnCommaOrAnd(segment: String, out: MutableList<String>) {
        // Split at ", and ", ",", or " and " only if right side begins with an action starter
        val separatorRegex = Regex(",\\s+and\\s+|,\\s+|\\s+and\\s+")
        val matches = separatorRegex.findAll(segment).toList()
        if (matches.isEmpty()) {
            out += segment
            return
        }

        var startIndex = 0
        for (match in matches) {
            val left = segment.substring(startIndex, match.range.first).trim()
            val right = segment.substring(match.range.last + 1).trim()
            val leftHasAction = startsWithAction(left) || left.contains("remind") || left.contains("weather") || left.contains("flashlight")
            val rightHasAction = startsWithAction(right)
            if (left.isNotEmpty() && leftHasAction && rightHasAction) {
                out += left
                startIndex = match.range.last + 1
            }
        }
        val tail = segment.substring(startIndex).trim()
        if (tail.isNotEmpty()) {
            out += tail
        }
    }

    private fun startsWithAction(clause: String): Boolean {
        val c = clause.trim()
        return actionStarters.any { c.startsWith(it) }
    }
}
