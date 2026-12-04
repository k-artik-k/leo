package app.leo.assistant.core.parameters

object SpokenNumberNormalizer {

    private val smallWords = mapOf(
        "zero" to 0, "oh" to 0, "one" to 1, "two" to 2, "three" to 3, "four" to 4,
        "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9,
        "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13, "fourteen" to 14,
        "fifteen" to 15, "sixteen" to 16, "seventeen" to 17, "eighteen" to 18, "nineteen" to 19
    )

    private val tensWords = mapOf(
        "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50,
        "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90
    )

    private val numberTokenSet = smallWords.keys + tensWords.keys + setOf("hundred", "thousand")

    /**
     * Converts spoken time expressions and English number phrases emitted by offline ASR (e.g., Vosk)
     * into numeric forms ("six a m" -> "6 am", "seven thirty" -> "7:30", "twenty five" -> "25").
     */
    fun normalizeSpokenText(input: String): String {
        var text = input.trim().lowercase()
        if (text.isEmpty()) return text

        // Normalize meridiem tokens from Vosk or Google SpeechRecognizer ("p.m.", "p. m.", "a.m.", "a m")
        text = text
            .replace(Regex("""(?<=^|\s|\d)a\.?\s*m\.?(?=\s|$|[,.!?])"""), " am")
            .replace(Regex("""(?<=^|\s|\d)p\.?\s*m\.?(?=\s|$|[,.!?])"""), " pm")
            .replace(Regex("""\bo'clock\b|\bo clock\b"""), "")
            .replace(Regex("""\b(\d{1,2})\.(\d{2})\b(?=\s*(?:am|pm)\b)"""), "$1:$2")
            .replace(Regex("""\s+"""), " ")
            .trim()

        // Spoken clock idioms: "half past six" -> "6:30", "quarter past seven" -> "7:15", "quarter to eight" -> "7:45"
        text = text.replace(Regex("""\bhalf past ([a-z0-9]+)\b""")) { m ->
            val h = parseSingleSmallNumber(m.groupValues[1])
            if (h != null && h in 1..12) "$h:30" else m.value
        }
        text = text.replace(Regex("""\bquarter past ([a-z0-9]+)\b""")) { m ->
            val h = parseSingleSmallNumber(m.groupValues[1])
            if (h != null && h in 1..12) "$h:15" else m.value
        }
        text = text.replace(Regex("""\bquarter to ([a-z0-9]+)\b""")) { m ->
            val h = parseSingleSmallNumber(m.groupValues[1])
            if (h != null && h in 1..12) {
                val prev = if (h == 1) 12 else h - 1
                "$prev:45"
            } else m.value
        }

        // Convert runs of number words into digits (preserving time pairs like "seven thirty" -> "7 30")
        val tokens = text.split(" ")
        val out = mutableListOf<String>()
        var i = 0
        while (i < tokens.size) {
            val tok = tokens[i]
            if (tok in numberTokenSet) {
                // Keep "oh" as 0 only inside time context ("six oh five")
                if (tok == "oh" && (i == 0 || tokens[i - 1] !in numberTokenSet)) {
                    out += tok
                    i++
                    continue
                }
                val run = mutableListOf<String>()
                var j = i
                while (j < tokens.size && tokens[j] in numberTokenSet) {
                    run += tokens[j]
                    j++
                }
                out += convertNumberRun(run)
                i = j
            } else {
                out += tok
                i++
            }
        }
        var joined = out.joinToString(" ")

        // Join spoken clock "7 30 am" / "7 05" / "at 7 30" into "7:30 am"
        joined = joined.replace(
            Regex("""\b(\d{1,2})\s+(0\d|[1-5]\d)\s*(am|pm)?\b""")
        ) { m ->
            val h = m.groupValues[1].toIntOrNull()
            val min = m.groupValues[2]
            val mer = m.groupValues[3]
            if (h != null && h in 1..23) {
                if (mer.isNotEmpty()) "$h:$min $mer" else "$h:$min"
            } else {
                m.value
            }
        }

        return joined.replace(Regex("""\s+"""), " ").trim()
    }

    private fun parseSingleSmallNumber(token: String): Int? =
        token.toIntOrNull() ?: smallWords[token]

    private fun convertNumberRun(run: List<String>): List<String> {
        if (run.size == 2) {
            val first = smallWords[run[0]]
            val second = tensWords[run[1]] ?: smallWords[run[1]]
            // Clock pair: "seven thirty" -> "7" "30", "six fifteen" -> "6" "15", "ten forty" -> "10" "40"
            if (first != null && first in 1..12 && second != null && second in 10..59 && run[1] !in setOf("hundred", "thousand")) {
                return listOf(first.toString(), second.toString())
            }
            // Clock pair: "six oh five" handled in 3-token or "six zero five"
        }
        if (run.size == 3 && run[1] in setOf("oh", "zero")) {
            val h = smallWords[run[0]]
            val m = smallWords[run[2]]
            if (h != null && h in 1..12 && m != null && m in 0..9) {
                return listOf(h.toString(), "0$m")
            }
        }

        // Standard integer accumulator ("twenty five" -> 25, "eight hundred forty" -> 840)
        var total = 0
        var current = 0
        var hasValid = false
        for (tok in run) {
            when {
                tok in smallWords -> {
                    current += smallWords.getValue(tok)
                    hasValid = true
                }
                tok in tensWords -> {
                    current += tensWords.getValue(tok)
                    hasValid = true
                }
                tok == "hundred" -> {
                    current = (if (current == 0) 1 else current) * 100
                    hasValid = true
                }
                tok == "thousand" -> {
                    total += (if (current == 0) 1 else current) * 1000
                    current = 0
                    hasValid = true
                }
            }
        }
        return if (hasValid) listOf((total + current).toString()) else run
    }
}
