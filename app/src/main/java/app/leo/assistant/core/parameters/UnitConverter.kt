package app.leo.assistant.core.parameters

data class ConversionResult(
    val sourceFormatted: String,
    val targetFormatted: String,
    val categoryLabel: String
)

object UnitConverter {

    private enum class Category { LENGTH, MASS, VOLUME, SPEED, DATA, TIME, TEMPERATURE }

    private data class UnitDef(
        val canonical: String,
        val displaySingular: String,
        val displayPlural: String,
        val category: Category,
        val toBaseFactor: Double // Base units: meter, gram, milliliter, m/s, byte, second
    )

    private val units: List<UnitDef> = listOf(
        // Length (base: meter)
        UnitDef("mm", "mm", "mm", Category.LENGTH, 0.001),
        UnitDef("cm", "cm", "cm", Category.LENGTH, 0.01),
        UnitDef("m", "meter", "meters", Category.LENGTH, 1.0),
        UnitDef("km", "km", "km", Category.LENGTH, 1000.0),
        UnitDef("in", "inch", "inches", Category.LENGTH, 0.0254),
        UnitDef("ft", "foot", "feet", Category.LENGTH, 0.3048),
        UnitDef("yd", "yard", "yards", Category.LENGTH, 0.9144),
        UnitDef("mi", "mile", "miles", Category.LENGTH, 1609.344),

        // Mass (base: gram)
        UnitDef("mg", "mg", "mg", Category.MASS, 0.001),
        UnitDef("g", "gram", "grams", Category.MASS, 1.0),
        UnitDef("kg", "kg", "kg", Category.MASS, 1000.0),
        UnitDef("oz", "ounce", "ounces", Category.MASS, 28.349523125),
        UnitDef("lb", "pound", "pounds", Category.MASS, 453.59237),

        // Volume (base: milliliter)
        UnitDef("ml", "ml", "ml", Category.VOLUME, 1.0),
        UnitDef("l", "liter", "liters", Category.VOLUME, 1000.0),
        UnitDef("cup", "cup", "cups", Category.VOLUME, 236.5882365),
        UnitDef("gal", "gallon", "gallons", Category.VOLUME, 3785.411784),

        // Speed (base: m/s)
        UnitDef("mps", "m/s", "m/s", Category.SPEED, 1.0),
        UnitDef("kmh", "km/h", "km/h", Category.SPEED, 1.0 / 3.6),
        UnitDef("mph", "mph", "mph", Category.SPEED, 0.44704),
        UnitDef("kt", "knot", "knots", Category.SPEED, 0.514444),

        // Data (base: byte, decimal SI / standard)
        UnitDef("b", "byte", "bytes", Category.DATA, 1.0),
        UnitDef("kb", "KB", "KB", Category.DATA, 1024.0),
        UnitDef("mb", "MB", "MB", Category.DATA, 1024.0 * 1024.0),
        UnitDef("gb", "GB", "GB", Category.DATA, 1024.0 * 1024.0 * 1024.0),
        UnitDef("tb", "TB", "TB", Category.DATA, 1024.0 * 1024.0 * 1024.0 * 1024.0),

        // Time (base: second)
        UnitDef("sec", "second", "seconds", Category.TIME, 1.0),
        UnitDef("min", "minute", "minutes", Category.TIME, 60.0),
        UnitDef("hr", "hour", "hours", Category.TIME, 3600.0),
        UnitDef("day", "day", "days", Category.TIME, 86400.0),
        UnitDef("wk", "week", "weeks", Category.TIME, 604800.0),

        // Temperature
        UnitDef("c", "°C", "°C", Category.TEMPERATURE, 1.0),
        UnitDef("f", "°F", "°F", Category.TEMPERATURE, 1.0),
        UnitDef("k", "K", "K", Category.TEMPERATURE, 1.0)
    )

    private val aliases: Map<String, String> = mapOf(
        "mm" to "mm", "millimeter" to "mm", "millimeters" to "mm", "millimetre" to "mm", "millimetres" to "mm",
        "cm" to "cm", "centimeter" to "cm", "centimeters" to "cm", "centimetre" to "cm", "centimetres" to "cm",
        "m" to "m", "meter" to "m", "meters" to "m", "metre" to "m", "metres" to "m",
        "km" to "km", "kilometer" to "km", "kilometers" to "km", "kilometre" to "km", "kilometres" to "km", "kms" to "km",
        "in" to "in", "inch" to "in", "inches" to "in",
        "ft" to "ft", "foot" to "ft", "feet" to "ft",
        "yd" to "yd", "yard" to "yd", "yards" to "yd",
        "mi" to "mi", "mile" to "mi", "miles" to "mi",
        "mg" to "mg", "milligram" to "mg", "milligrams" to "mg",
        "g" to "g", "gram" to "g", "grams" to "g",
        "kg" to "kg", "kgs" to "kg", "kilogram" to "kg", "kilograms" to "kg", "kilo" to "kg", "kilos" to "kg",
        "oz" to "oz", "ounce" to "oz", "ounces" to "oz",
        "lb" to "lb", "lbs" to "lb", "pound" to "lb", "pounds" to "lb",
        "ml" to "ml", "milliliter" to "ml", "milliliters" to "ml", "millilitre" to "ml",
        "l" to "l", "liter" to "l", "liters" to "l", "litre" to "l", "litres" to "l",
        "cup" to "cup", "cups" to "cup",
        "gal" to "gal", "gallon" to "gal", "gallons" to "gal",
        "m/s" to "mps", "mps" to "mps",
        "km/h" to "kmh", "kmh" to "kmh", "kph" to "kmh",
        "mph" to "mph",
        "knot" to "kt", "knots" to "kt",
        "b" to "b", "byte" to "b", "bytes" to "b",
        "kb" to "kb", "kilobyte" to "kb", "kilobytes" to "kb",
        "mb" to "mb", "megabyte" to "mb", "megabytes" to "mb",
        "gb" to "gb", "gigabyte" to "gb", "gigabytes" to "gb",
        "tb" to "tb", "terabyte" to "tb", "terabytes" to "tb",
        "s" to "sec", "sec" to "sec", "secs" to "sec", "second" to "sec", "seconds" to "sec",
        "min" to "min", "mins" to "min", "minute" to "min", "minutes" to "min",
        "h" to "hr", "hr" to "hr", "hrs" to "hr", "hour" to "hr", "hours" to "hr",
        "day" to "day", "days" to "day",
        "week" to "wk", "weeks" to "wk",
        "c" to "c", "celsius" to "c", "centigrade" to "c",
        "f" to "f", "fahrenheit" to "f",
        "k" to "k", "kelvin" to "k"
    )

    private val conversionRegex = Regex(
        """^(?:convert\s+|what is\s+|how many\s+[a-z\s]+\s+(?:is|are)\s+in\s+)?(-?\d+(?:\.\d+)?)\s*([a-zA-Z°/]+)\s+(?:to|in|into)\s+([a-zA-Z°/]+)$"""
    )

    private val reverseHowManyRegex = Regex(
        """^how many\s+([a-zA-Z°/]+)\s+(?:are )?in\s+(-?\d+(?:\.\d+)?)\s*([a-zA-Z°/]+)$"""
    )

    fun tryConvert(normalized: String): ConversionResult? {
        val cleaned = normalized.trim().replace("°", "")

        reverseHowManyRegex.matchEntire(cleaned)?.let { m ->
            val targetStr = m.groupValues[1]
            val value = m.groupValues[2].toDoubleOrNull() ?: return null
            val sourceStr = m.groupValues[3]
            return convert(value, sourceStr, targetStr)
        }

        conversionRegex.matchEntire(cleaned)?.let { m ->
            val value = m.groupValues[1].toDoubleOrNull() ?: return null
            val sourceStr = m.groupValues[2]
            val targetStr = m.groupValues[3]
            return convert(value, sourceStr, targetStr)
        }

        return null
    }

    private fun convert(value: Double, sourceRaw: String, targetRaw: String): ConversionResult? {
        val srcKey = aliases[sourceRaw.lowercase()] ?: return null
        val dstKey = aliases[targetRaw.lowercase()] ?: return null
        val src = units.firstOrNull { it.canonical == srcKey } ?: return null
        val dst = units.firstOrNull { it.canonical == dstKey } ?: return null
        if (src.category != dst.category) return null

        val outputValue = if (src.category == Category.TEMPERATURE) {
            convertTemperature(value, src.canonical, dst.canonical)
        } else {
            val base = value * src.toBaseFactor
            base / dst.toBaseFactor
        }

        val srcLabel = if (value == 1.0) src.displaySingular else src.displayPlural
        val dstLabel = if (outputValue == 1.0) dst.displaySingular else dst.displayPlural
        return ConversionResult(
            sourceFormatted = "${MathExpressionEvaluator.formatNumber(value)} $srcLabel",
            targetFormatted = "${MathExpressionEvaluator.formatNumber(outputValue)} $dstLabel",
            categoryLabel = src.category.name.lowercase().replaceFirstChar { it.uppercase() }
        )
    }

    private fun convertTemperature(value: Double, from: String, to: String): Double {
        val celsius = when (from) {
            "c" -> value
            "f" -> (value - 32.0) * 5.0 / 9.0
            "k" -> value - 273.15
            else -> value
        }
        return when (to) {
            "c" -> celsius
            "f" -> celsius * 9.0 / 5.0 + 32.0
            "k" -> celsius + 273.15
            else -> celsius
        }
    }
}
