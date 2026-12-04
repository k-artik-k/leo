package app.leo.assistant.core.parameters

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.pow
import kotlin.math.sqrt

data class MathResult(
    val expressionLabel: String,
    val formattedValue: String,
    val numericValue: Double
)

object MathExpressionEvaluator {

    private val percentOfRegex = Regex(
        """^(?:what is |calculate |compute )?(-?\d+(?:\.\d+)?)\s*(?:%|percent)\s+of\s+(-?\d+(?:\.\d+)?)$"""
    )
    private val percentOffRegex = Regex(
        """^(?:what is |calculate )?(-?\d+(?:\.\d+)?)\s*(?:%|percent)\s+off\s+(-?\d+(?:\.\d+)?)$"""
    )
    private val sqrtRegex = Regex(
        """^(?:what is |calculate )?(?:the )?(?:square root|sqrt)\s+(?:of\s+)?(-?\d+(?:\.\d+)?)$"""
    )

    fun tryEvaluate(normalized: String): MathResult? {
        var text = normalized.trim()
            .removePrefix("calculate ")
            .removePrefix("compute ")
            .removePrefix("what is ")
            .removePrefix("equals ")
            .trim()

        percentOfRegex.matchEntire(normalized.trim())?.let { m ->
            val pct = m.groupValues[1].toDoubleOrNull() ?: return null
            val base = m.groupValues[2].toDoubleOrNull() ?: return null
            val res = (pct / 100.0) * base
            return MathResult("${formatNumber(pct)}% of ${formatNumber(base)}", formatNumber(res), res)
        }

        percentOffRegex.matchEntire(normalized.trim())?.let { m ->
            val pct = m.groupValues[1].toDoubleOrNull() ?: return null
            val base = m.groupValues[2].toDoubleOrNull() ?: return null
            val res = base * (1.0 - pct / 100.0)
            return MathResult("${formatNumber(pct)}% off ${formatNumber(base)}", formatNumber(res), res)
        }

        sqrtRegex.matchEntire(normalized.trim())?.let { m ->
            val value = m.groupValues[1].toDoubleOrNull() ?: return null
            if (value < 0) return null
            val res = sqrt(value)
            return MathResult("sqrt(${formatNumber(value)})", formatNumber(res), res)
        }

        // Replace spoken math operators
        text = text
            .replace(Regex("\\bto the power of\\b"), "^")
            .replace(Regex("\\bpower\\b"), "^")
            .replace(Regex("\\bdivided by\\b"), "/")
            .replace(Regex("\\bover\\b"), "/")
            .replace(Regex("\\bmultiplied by\\b"), "*")
            .replace(Regex("\\btimes\\b"), "*")
            .replace(Regex("\\bx\\b"), "*")
            .replace(Regex("\\bplus\\b"), "+")
            .replace(Regex("\\bminus\\b"), "-")
            .replace(Regex("\\bmodulo\\b|\\bmod\\b"), "%")
            .trim()

        // Must look like an expression containing digits and at least one operator (or parens)
        if (!text.any { it.isDigit() }) return null
        if (!text.any { it in charArrayOf('+', '-', '*', '/', '^', '%') }) return null
        if (!text.all { it.isDigit() || it in charArrayOf('.', '+', '-', '*', '/', '^', '%', '(', ')', ' ') }) {
            return null
        }

        val value = runCatching { Parser(text).parse() }.getOrNull() ?: return null
        if (value.isNaN() || value.isInfinite()) return null
        return MathResult(text, formatNumber(value), value)
    }

    fun formatNumber(value: Double): String {
        val bd = BigDecimal.valueOf(value).setScale(6, RoundingMode.HALF_UP).stripTrailingZeros()
        val str = bd.toPlainString()
        return if (str == "-0") "0" else str
    }

    private class Parser(private val src: String) {
        private var pos = -1
        private var ch = -1

        private fun nextChar() {
            ch = if (++pos < src.length) src[pos].code else -1
        }

        private fun eat(target: Int): Boolean {
            while (ch == ' '.code) nextChar()
            if (ch == target) {
                nextChar()
                return true
            }
            return false
        }

        fun parse(): Double {
            nextChar()
            val x = parseExpression()
            while (ch == ' '.code) nextChar()
            require(pos >= src.length) { "Unexpected char" }
            return x
        }

        private fun parseExpression(): Double {
            var x = parseTerm()
            while (true) {
                when {
                    eat('+'.code) -> x += parseTerm()
                    eat('-'.code) -> x -= parseTerm()
                    else -> return x
                }
            }
        }

        private fun parseTerm(): Double {
            var x = parseFactor()
            while (true) {
                when {
                    eat('*'.code) -> x *= parseFactor()
                    eat('/'.code) -> {
                        val d = parseFactor()
                        require(d != 0.0) { "Division by zero" }
                        x /= d
                    }
                    eat('%'.code) -> {
                        val d = parseFactor()
                        require(d != 0.0) { "Modulo by zero" }
                        x %= d
                    }
                    else -> return x
                }
            }
        }

        private fun parseFactor(): Double {
            if (eat('+'.code)) return parseFactor()
            if (eat('-'.code)) return -parseFactor()
            val startPos = pos
            var x: Double
            if (eat('('.code)) {
                x = parseExpression()
                require(eat(')'.code)) { "Missing )" }
            } else if ((ch in '0'.code..'9'.code) || ch == '.'.code) {
                while ((ch in '0'.code..'9'.code) || ch == '.'.code) nextChar()
                x = src.substring(startPos, pos).toDouble()
            } else {
                throw IllegalArgumentException("Unexpected char")
            }
            if (eat('^'.code)) {
                x = x.pow(parseFactor())
            }
            return x
        }
    }
}
