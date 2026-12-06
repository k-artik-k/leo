package app.leo.assistant.core.parameters

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Month
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

data class ParsedTimeOfDay(
    val hour24: Int,
    val minute: Int,
    val isAmPmAmbiguous: Boolean = false
)

data class ParsedDuration(
    val totalSeconds: Long,
    val displayText: String
)

data class ParsedReminderSpec(
    val title: String,
    val triggerAtEpochMs: Long,
    val formattedWhen: String,
    val isAmPmAmbiguous: Boolean = false,
    val ambiguousHour12: Int? = null,
    val ambiguousMinute: Int = 0,
    val hasExplicitTitle: Boolean = true
)

object TimeDateParser {

    private val numberWords = mapOf(
        "one" to 1, "a" to 1, "an" to 1, "two" to 2, "three" to 3, "four" to 4,
        "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9,
        "ten" to 10, "eleven" to 11, "twelve" to 12, "fifteen" to 15,
        "twenty" to 20, "thirty" to 30, "forty five" to 45, "forty-five" to 45
    )

    fun parseDuration(text: String): ParsedDuration? {
        var totalSeconds = 0L
        var matchedAny = false

        if (text.contains("half an hour") || text.contains("half hour")) {
            totalSeconds += 1800
            matchedAny = true
        }
        if (text.contains("quarter hour") || text.contains("quarter of an hour")) {
            totalSeconds += 900
            matchedAny = true
        }

        val unitRegex = Regex("""(\d+|one|two|three|four|five|six|seven|eight|nine|ten|fifteen|twenty|thirty|a|an)\s*(hours?|hrs?|hr|h|minutes?|mins?|min|m|seconds?|secs?|sec|s)\b""")
        for (match in unitRegex.findAll(text.lowercase())) {
            val rawNum = match.groupValues[1]
            val num = rawNum.toLongOrNull() ?: numberWords[rawNum]?.toLong() ?: continue
            val unit = match.groupValues[2]
            matchedAny = true
            when {
                unit.startsWith("h") -> totalSeconds += num * 3600
                unit.startsWith("m") -> totalSeconds += num * 60
                unit.startsWith("s") -> totalSeconds += num
            }
        }

        if (!matchedAny || totalSeconds <= 0L) return null
        return ParsedDuration(totalSeconds, formatDuration(totalSeconds))
    }

    fun formatDuration(totalSeconds: Long): String {
        val h = totalSeconds / 3600
        val m = (totalSeconds % 3600) / 60
        val s = totalSeconds % 60
        val parts = mutableListOf<String>()
        if (h > 0) parts += "$h ${if (h == 1L) "hour" else "hours"}"
        if (m > 0) parts += "$m ${if (m == 1L) "minute" else "minutes"}"
        if (s > 0) parts += "$s ${if (s == 1L) "second" else "seconds"}"
        return parts.joinToString(" ")
    }

    fun parseTimeOfDay(text: String, periodHint: String? = null): ParsedTimeOfDay? {
        val lower = text.lowercase()
            .replace(Regex("""(?<=^|\s|\d)a\.?\s*m\.?(?=\s|$|[,.!?])"""), " am")
            .replace(Regex("""(?<=^|\s|\d)p\.?\s*m\.?(?=\s|$|[,.!?])"""), " pm")
            .replace(Regex("""\b([1-9]|1[0-2])([0-5]\d)\s*(am|pm)\b""")) { m ->
                "${m.groupValues[1]}:${m.groupValues[2]} ${m.groupValues[3]}"
            }
            .replace(Regex("""\s+"""), " ")
            .trim()

        val timeRegex = Regex("""\b(\d{1,2})(?:[:.](\d{2}))?\s*(am|pm)?(?=\s|$|[,.!?])""")
        val match = timeRegex.findAll(lower).firstOrNull { m ->
            val h = m.groupValues[1].toIntOrNull() ?: return@firstOrNull false
            h in 0..23
        } ?: return null

        val rawHour = match.groupValues[1].toInt()
        val minute = match.groupValues[2].toIntOrNull()?.coerceIn(0, 59) ?: 0
        val meridiemRaw = match.groupValues[3]

        val hasMorning = lower.contains("morning")
        val hasEveningOrNight = lower.contains("evening") || lower.contains("tonight") || lower.contains("night")
        val hasAfternoon = lower.contains("afternoon")

        val hintLower = periodHint?.trim()?.lowercase()
        val effectiveMeridiem = when {
            hintLower == "am" || hintLower == "pm" -> hintLower
            meridiemRaw.isNotEmpty() -> meridiemRaw
            hasMorning -> "am"
            hasEveningOrNight || hasAfternoon -> "pm"
            else -> ""
        }

        if (rawHour > 12 && effectiveMeridiem.isEmpty()) {
            return ParsedTimeOfDay(rawHour, minute, isAmPmAmbiguous = false)
        }

        return when (effectiveMeridiem) {
            "am" -> {
                val h24 = if (rawHour == 12) 0 else rawHour % 12
                ParsedTimeOfDay(h24, minute, isAmPmAmbiguous = false)
            }
            "pm" -> {
                val h24 = if (rawHour == 12) 12 else (rawHour % 12) + 12
                ParsedTimeOfDay(h24, minute, isAmPmAmbiguous = false)
            }
            else -> {
                if (rawHour in 1..12) {
                    ParsedTimeOfDay(rawHour, minute, isAmPmAmbiguous = true)
                } else {
                    ParsedTimeOfDay(rawHour, minute, isAmPmAmbiguous = false)
                }
            }
        }
    }

    fun parseReminder(
        normalized: String,
        now: LocalDateTime = LocalDateTime.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        periodHint: String? = null,
        titleOverride: String? = null
    ): ParsedReminderSpec? {
        // Strip leading "remind me to " / "remind me "
        var body = normalized
            .removePrefix("set a reminder to ")
            .removePrefix("set reminder to ")
            .removePrefix("set a reminder ")
            .removePrefix("set reminder ")
            .removePrefix("remind me to ")
            .removePrefix("remind me ")
            .trim()
        if (body.isBlank()) return null

        val explicitOverride = titleOverride?.trim()?.takeIf { it.isNotBlank() }

        // Case 1: relative "in X minutes/hours..."
        val inDurationRegex = Regex("""\bin\s+((?:half an hour|quarter hour|(?:\d+|one|two|three|four|five|six|seven|eight|nine|ten|fifteen|twenty|thirty|a|an)\s*(?:hours?|hrs?|hr|minutes?|mins?|min|seconds?|secs?|sec)(?:\s+(?:and\s+)?(?:\d+|one|two|three|four|five|six|seven|eight|nine|ten|fifteen|twenty|thirty)\s*(?:minutes?|mins?|seconds?|secs?))?))\b""")
        inDurationRegex.find(body)?.let { match ->
            val dur = parseDuration(match.groupValues[1])
            if (dur != null) {
                val extractedTitle = (body.removeRange(match.range).trim())
                    .removePrefix("to ")
                    .removePrefix("about ")
                    .removePrefix("for ")
                    .trim()
                val hasReason = explicitOverride != null || extractedTitle.isNotBlank()
                val finalTitle = explicitOverride ?: extractedTitle.ifBlank { "Reminder" }
                val target = now.plusSeconds(dur.totalSeconds)
                return ParsedReminderSpec(
                    title = finalTitle.replaceFirstChar { it.uppercase() },
                    triggerAtEpochMs = target.atZone(zoneId).toInstant().toEpochMilli(),
                    formattedWhen = target.format(DateTimeFormatter.ofPattern("h:mm a")),
                    hasExplicitTitle = hasReason
                )
            }
        }

        // Case 2: tomorrow / today + optional time
        val isTomorrow = body.contains("tomorrow")
        var targetDate = if (isTomorrow) now.toLocalDate().plusDays(1) else now.toLocalDate()
        var cleaned = body.replace(Regex("\\b(tomorrow|today)\\b"), "").trim()

        val hasMorning = cleaned.contains("morning")
        val hasAfternoon = cleaned.contains("afternoon")
        val hasEvening = cleaned.contains("evening") || cleaned.contains("tonight")

        // Prioritize explicit clock phrases ("at 7 pm", "for 8:30", "7pm") over standalone numbers ("buy 2 milks at 7 pm")
        val explicitAnchoredTimeRegex = Regex("""\b(?:(?:at|for)\s+\d{1,2}(?:[:.]\d{2})?\s*(?:a\.?m\.?|p\.?m\.?)?|\d{1,2}[:.]\d{2}\s*(?:a\.?m\.?|p\.?m\.?)?|\d{1,2}\s*(?:a\.?m\.?|p\.?m\.?))(?=\s|$|[,.!?])""")
        val bareTimeRegex = Regex("""\b\d{1,2}(?=\s|$|[,.!?])""")
        val timeMatch = explicitAnchoredTimeRegex.find(cleaned) ?: bareTimeRegex.find(cleaned)
        if (timeMatch != null) {
            val parsed = parseTimeOfDay(timeMatch.value, periodHint = when {
                periodHint != null -> periodHint
                hasMorning -> "am"
                hasAfternoon || hasEvening -> "pm"
                else -> null
            })
            if (parsed != null) {
                cleaned = cleaned.removeRange(timeMatch.range)
                    .replace(Regex("\\b(in the morning|in the evening|in the afternoon|tonight|at|for)\\b"), "")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                    .removePrefix("to ")
                    .removePrefix("about ")
                    .trim()

                val hasReason = explicitOverride != null || cleaned.isNotBlank()
                val finalTitle = explicitOverride ?: cleaned.ifBlank { "Reminder" }

                if (parsed.isAmPmAmbiguous) {
                    return ParsedReminderSpec(
                        title = finalTitle.replaceFirstChar { it.uppercase() },
                        triggerAtEpochMs = 0L,
                        formattedWhen = "",
                        isAmPmAmbiguous = true,
                        ambiguousHour12 = parsed.hour24,
                        ambiguousMinute = parsed.minute,
                        hasExplicitTitle = hasReason
                    )
                }

                var targetDateTime = LocalDateTime.of(targetDate, LocalTime.of(parsed.hour24, parsed.minute))
                if (!isTomorrow && !targetDateTime.isAfter(now)) {
                    targetDateTime = targetDateTime.plusDays(1)
                }
                return ParsedReminderSpec(
                    title = finalTitle.replaceFirstChar { it.uppercase() },
                    triggerAtEpochMs = targetDateTime.atZone(zoneId).toInstant().toEpochMilli(),
                    formattedWhen = formatFriendlyDateTime(targetDateTime, now.toLocalDate()),
                    hasExplicitTitle = hasReason
                )
            }
        }

        // Case 3: "tomorrow morning/afternoon/evening" without explicit clock digit
        if (isTomorrow || hasMorning || hasAfternoon || hasEvening) {
            val defaultTime = when {
                hasMorning -> LocalTime.of(9, 0)
                hasAfternoon -> LocalTime.of(14, 0)
                hasEvening -> LocalTime.of(19, 0)
                else -> LocalTime.of(9, 0)
            }
            cleaned = cleaned
                .replace(Regex("\\b(in the morning|morning|in the afternoon|afternoon|in the evening|evening|tonight|at|for)\\b"), "")
                .replace(Regex("\\s+"), " ")
                .trim()
                .removePrefix("to ")
                .removePrefix("about ")
                .trim()
            val hasReason = explicitOverride != null || cleaned.isNotBlank()
            val finalTitle = explicitOverride ?: cleaned.ifBlank { "Reminder" }
            var targetDateTime = LocalDateTime.of(targetDate, defaultTime)
            if (!isTomorrow && !targetDateTime.isAfter(now)) {
                targetDateTime = targetDateTime.plusDays(1)
            }
            return ParsedReminderSpec(
                title = finalTitle.replaceFirstChar { it.uppercase() },
                triggerAtEpochMs = targetDateTime.atZone(zoneId).toInstant().toEpochMilli(),
                formattedWhen = formatFriendlyDateTime(targetDateTime, now.toLocalDate()),
                hasExplicitTitle = hasReason
            )
        }

        return null
    }

    fun tryDateCalculation(normalized: String, today: LocalDate = LocalDate.now()): String? {
        // "what date is 45 days from today"
        val daysFromToday = Regex("""(?:what date|what day) is (\d+) days? (?:from today|from now|later)""")
        daysFromToday.find(normalized)?.let { m ->
            val days = m.groupValues[1].toLongOrNull() ?: return null
            val target = today.plusDays(days)
            val formatted = target.format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy"))
            return "$days days from today is $formatted."
        }

        val daysAgo = Regex("""(?:what date|what day) was (\d+) days? ago""")
        daysAgo.find(normalized)?.let { m ->
            val days = m.groupValues[1].toLongOrNull() ?: return null
            val target = today.minusDays(days)
            val formatted = target.format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy"))
            return "$days days ago was $formatted."
        }

        // "how many days until <month> <day>" or "christmas" / "new year"
        val untilRegex = Regex("""how many days (?:until|till|to|left until)\s+(.+)""")
        untilRegex.find(normalized)?.let { m ->
            val targetRaw = m.groupValues[1].trim()
            val targetDate = parseSimpleMonthDay(targetRaw, today) ?: return null
            val adjusted = if (targetDate.isBefore(today)) targetDate.plusYears(1) else targetDate
            val diff = ChronoUnit.DAYS.between(today, adjusted)
            val label = adjusted.format(DateTimeFormatter.ofPattern("MMMM d, yyyy"))
            return if (diff == 0L) "$label is today." else "$diff ${if (diff == 1L) "day" else "days"} until $label."
        }

        return null
    }

    private fun parseSimpleMonthDay(raw: String, today: LocalDate): LocalDate? {
        if (raw.contains("christmas")) return LocalDate.of(today.year, Month.DECEMBER, 25)
        if (raw.contains("new year")) return LocalDate.of(today.year + 1, Month.JANUARY, 1)
        if (raw.contains("halloween")) return LocalDate.of(today.year, Month.OCTOBER, 31)

        val monthNames = mapOf(
            "jan" to Month.JANUARY, "january" to Month.JANUARY,
            "feb" to Month.FEBRUARY, "february" to Month.FEBRUARY,
            "mar" to Month.MARCH, "march" to Month.MARCH,
            "apr" to Month.APRIL, "april" to Month.APRIL,
            "may" to Month.MAY,
            "jun" to Month.JUNE, "june" to Month.JUNE,
            "jul" to Month.JULY, "july" to Month.JULY,
            "aug" to Month.AUGUST, "august" to Month.AUGUST,
            "sep" to Month.SEPTEMBER, "sept" to Month.SEPTEMBER, "september" to Month.SEPTEMBER,
            "oct" to Month.OCTOBER, "october" to Month.OCTOBER,
            "nov" to Month.NOVEMBER, "november" to Month.NOVEMBER,
            "dec" to Month.DECEMBER, "december" to Month.DECEMBER
        )

        val md = Regex("""([a-z]+)\s+(\d{1,2})(?:st|nd|rd|th)?(?:\s+(\d{4}))?""").matchEntire(raw)
        if (md != null) {
            val month = monthNames[md.groupValues[1]] ?: return null
            val day = md.groupValues[2].toIntOrNull() ?: return null
            val year = md.groupValues[3].toIntOrNull() ?: today.year
            return runCatching { LocalDate.of(year, month, day) }.getOrNull()
        }
        return null
    }

    private fun formatFriendlyDateTime(target: LocalDateTime, today: LocalDate): String {
        val timeFmt = target.format(DateTimeFormatter.ofPattern("h:mm a"))
        return when (target.toLocalDate()) {
            today -> "today at $timeFmt"
            today.plusDays(1) -> "tomorrow at $timeFmt"
            else -> "${target.format(DateTimeFormatter.ofPattern("EEE, MMM d"))} at $timeFmt"
        }
    }
}
