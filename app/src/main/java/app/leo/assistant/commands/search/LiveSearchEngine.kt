package app.leo.assistant.commands.search

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.LocationManager
import androidx.core.content.ContextCompat
import app.leo.assistant.commands.applications.InstalledAppInfo
import app.leo.assistant.commands.applications.InstalledAppResolver
import app.leo.assistant.core.parameters.MathExpressionEvaluator
import app.leo.assistant.core.parameters.UnitConverter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URLEncoder
import java.net.URL
import java.util.Locale
import kotlin.math.roundToInt

sealed interface LiveSuggestionItem {
    val label: String
    val subtitle: String

    data class InstantCalc(
        override val label: String,
        override val subtitle: String,
        val copyValue: String
    ) : LiveSuggestionItem

    data class AppShortcut(
        val app: InstalledAppInfo,
        override val label: String = app.label,
        override val subtitle: String = "Open app"
    ) : LiveSuggestionItem

    data class ActionSuggestion(
        override val label: String,
        override val subtitle: String,
        val commandPhrase: String
    ) : LiveSuggestionItem

    data class WebSuggestion(
        override val label: String,
        override val subtitle: String = "Google search"
    ) : LiveSuggestionItem
}

data class InstantKnowledgeCard(
    val title: String,
    val summary: String,
    val sourceLabel: String,
    val sourceUrl: String
)

data class WeatherReport(
    val locationLabel: String,
    val tempC: Int,
    val feelsLikeC: Int,
    val conditionLabel: String,
    val highC: Int?,
    val lowC: Int?,
    val humidityPercent: Int?,
    val windKmh: Int?
) {
    fun toCardText(): String {
        val main = "$locationLabel · $tempC°C · $conditionLabel"
        val details = buildList {
            add("Feels like $feelsLikeC°C")
            if (highC != null && lowC != null) add("H:$highC° L:$lowC°")
            if (humidityPercent != null) add("Humidity $humidityPercent%")
            if (windKmh != null) add("Wind $windKmh km/h")
        }.joinToString(" · ")
        return "$main\n$details"
    }

    fun toSpeechText(): String =
        "It's currently $tempC degrees Celsius and ${conditionLabel.lowercase()} in $locationLabel."
}

class LiveSearchEngine(
    private val appResolver: InstalledAppResolver,
    private val context: Context? = null
) {
    private val quickCommands = listOf(
        "Turn on flashlight" to "Device",
        "Turn off flashlight" to "Device",
        "Set an alarm for 7 AM" to "Clock",
        "Set a timer for 5 minutes" to "Clock",
        "What's the weather today" to "Weather",
        "Battery level" to "Device",
        "Open Wi-Fi settings" to "Settings",
        "Open Bluetooth settings" to "Settings",
        "Turn on Do Not Disturb" to "Device"
    )

    fun localLiveSuggestions(query: String): List<LiveSuggestionItem> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val items = mutableListOf<LiveSuggestionItem>()

        MathExpressionEvaluator.tryEvaluate(q.lowercase())?.let { math ->
            items += LiveSuggestionItem.InstantCalc(
                label = "= ${math.formattedValue}",
                subtitle = math.expressionLabel,
                copyValue = math.formattedValue
            )
        }

        UnitConverter.tryConvert(q.lowercase())?.let { conv ->
            items += LiveSuggestionItem.InstantCalc(
                label = "= ${conv.targetFormatted}",
                subtitle = conv.sourceFormatted,
                copyValue = conv.targetFormatted
            )
        }

        appResolver.findMatches(q).take(3).forEach { app ->
            items += LiveSuggestionItem.AppShortcut(app = app)
        }

        val lower = q.lowercase()
        quickCommands.filter { it.first.lowercase().contains(lower) }.take(2).forEach { (cmd, cat) ->
            items += LiveSuggestionItem.ActionSuggestion(label = cmd, subtitle = cat, commandPhrase = cmd)
        }

        return items
    }

    fun shouldFetchWebSuggestions(rawQuery: String): Boolean {
        val q = rawQuery.trim().lowercase()
        if (q.length < 3 || q.length > 100) return false
        if (MathExpressionEvaluator.tryEvaluate(q) != null) return false
        if (UnitConverter.tryConvert(q) != null) return false
        val localPrefixes = listOf(
            "call ", "dial ", "text ", "send sms", "send message", "whatsapp",
            "remind ", "set alarm", "set an alarm", "alarm ", "set timer", "set a timer",
            "timer ", "stopwatch", "flashlight", "torch", "volume", "brightness", "mute",
            "unmute", "do not disturb", "dnd", "open ", "launch ", "toggle ", "turn on",
            "turn off", "switch on", "switch off", "cancel ", "battery", "wifi", "wi-fi",
            "bluetooth", "lumos", "nox", "protego", "sonorus", "quietus", "silencio"
        )
        if (localPrefixes.any { q.startsWith(it) }) return false
        if (q.contains("password") || q.contains("passcode") || q.contains("pin ") || q.contains("otp")) return false
        return true
    }

    suspend fun fetchWebAutocomplete(query: String): List<LiveSuggestionItem.WebSuggestion> =
        withContext(Dispatchers.IO) {
            val q = query.trim()
            if (!shouldFetchWebSuggestions(q)) return@withContext emptyList()
            withTimeoutOrNull(1800L) {
                runCatching {
                    val encoded = URLEncoder.encode(q, "UTF-8")
                    val endpoint = "https://suggestqueries.google.com/complete/search?client=firefox&q=$encoded"
                    val body = httpGet(endpoint, timeoutMs = 1500) ?: return@runCatching emptyList()
                    val arr = JSONArray(body)
                    val list = arr.optJSONArray(1) ?: return@runCatching emptyList()
                    buildList {
                        for (i in 0 until minOf(list.length(), 5)) {
                            val item = list.optString(i).trim()
                            if (item.isNotBlank() && !item.equals(q, ignoreCase = true)) {
                                add(LiveSuggestionItem.WebSuggestion(label = item))
                            }
                        }
                    }
                }.getOrDefault(emptyList())
            } ?: emptyList()
        }

    /**
     * Fetches deterministic public encyclopedia / DuckDuckGo instant facts (zero AI/LLM).
     */
    suspend fun fetchInstantKnowledgeCard(rawQuery: String): InstantKnowledgeCard? =
        withContext(Dispatchers.IO) {
            val cleaned = cleanTopicQuery(rawQuery)
            if (cleaned.isBlank()) return@withContext null

            withTimeoutOrNull(2600L) {
                coroutineScope {
                    val ddgDeferred = async { queryDuckDuckGoInstant(rawQuery) }
                    val wikiDeferred = async { queryWikipediaSummary(cleaned) }

                    val ddg = ddgDeferred.await()
                    if (ddg != null) return@coroutineScope ddg
                    wikiDeferred.await()
                }
            }
        }

    private fun queryDuckDuckGoInstant(rawQuery: String): InstantKnowledgeCard? {
        val encoded = URLEncoder.encode(rawQuery.trim(), "UTF-8")
        val url = "https://api.duckduckgo.com/?q=$encoded&format=json&no_html=1&skip_disambig=1"
        val jsonStr = httpGet(url, timeoutMs = 2000) ?: return null
        val obj = runCatching { JSONObject(jsonStr) }.getOrNull() ?: return null

        val answer = obj.optString("Answer", "").trim()
        val abstractText = obj.optString("AbstractText", "").trim()
        val heading = obj.optString("Heading", "").trim()
        val abstractUrl = obj.optString("AbstractURL", "").trim()
        val source = obj.optString("AbstractSource", "Instant Answer").trim()

        val text = answer.ifBlank { abstractText }
        if (text.isBlank()) return null

        return InstantKnowledgeCard(
            title = heading.ifBlank { rawQuery.trim() },
            summary = trimToSentences(text, 2),
            sourceLabel = source.ifBlank { "Web" },
            sourceUrl = abstractUrl.ifBlank { "https://www.google.com/search?q=$encoded" }
        )
    }

    private fun queryWikipediaSummary(topic: String): InstantKnowledgeCard? {
        val encodedSearch = URLEncoder.encode(topic, "UTF-8")
        val searchUrl = "https://en.wikipedia.org/w/api.php?action=opensearch&limit=1&namespace=0&format=json&search=$encodedSearch"
        val searchBody = httpGet(searchUrl, timeoutMs = 1800) ?: return null
        val arr = runCatching { JSONArray(searchBody) }.getOrNull() ?: return null
        val titles = arr.optJSONArray(1) ?: return null
        val bestTitle = titles.optString(0).trim()
        if (bestTitle.isBlank()) return null

        val slug = URLEncoder.encode(bestTitle.replace(' ', '_'), "UTF-8").replace("+", "%20")
        val summaryUrl = "https://en.wikipedia.org/api/rest_v1/page/summary/$slug"
        val summaryBody = httpGet(summaryUrl, timeoutMs = 1800) ?: return null
        val obj = runCatching { JSONObject(summaryBody) }.getOrNull() ?: return null
        if (obj.optString("type") == "disambiguation") return null

        val extract = obj.optString("extract", "").trim()
        if (extract.isBlank()) return null
        val title = obj.optString("title", bestTitle).trim()
        val pageUrl = obj.optJSONObject("content_urls")
            ?.optJSONObject("desktop")
            ?.optString("page")
            ?.takeIf { it.isNotBlank() }
            ?: "https://en.wikipedia.org/wiki/$slug"

        return InstantKnowledgeCard(
            title = title,
            summary = trimToSentences(extract, 2),
            sourceLabel = "Wikipedia",
            sourceUrl = pageUrl
        )
    }

    private fun cleanTopicQuery(raw: String): String = raw.trim()
        .replace(Regex("^(who is|who was|who are|what is|what was|what are|tell me about|where is|define)\\s+(?:the\\s+|a\\s+|an\\s+)?", RegexOption.IGNORE_CASE), "")
        .trim()
        .trimEnd('?', '.')

    private fun trimToSentences(text: String, maxSentences: Int): String {
        val parts = text.split(Regex("(?<=[.!?])\\s+"))
        val joined = parts.take(maxSentences).joinToString(" ").trim()
        return if (joined.length > 260) "${joined.take(257)}..." else joined
    }

    /**
     * Fetches deterministic weather directly inside Leo via Open-Meteo (zero API key, zero AI).
     */
    suspend fun fetchWeatherReport(locationQuery: String?): WeatherReport? =
        withContext(Dispatchers.IO) {
            withTimeoutOrNull(3200L) {
                val resolved: Triple<Double, Double, String>? = if (!locationQuery.isNullOrBlank()) {
                    geocodeLocationOpenMeteo(locationQuery.trim())
                } else {
                    getDeviceLocationCoordinates() ?: fetchIpCoarseLocation()
                }
                val (lat, lon, placeName) = resolved ?: return@withTimeoutOrNull null
                fetchOpenMeteoWeather(lat, lon, placeName)
            }
        }

    private fun geocodeLocationOpenMeteo(query: String): Triple<Double, Double, String>? {
        val enc = URLEncoder.encode(query, "UTF-8")
        val body = httpGet("https://geocoding-api.open-meteo.com/v1/search?name=$enc&count=1&language=en&format=json", 1800)
            ?: return null
        val obj = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val results = obj.optJSONArray("results") ?: return null
        val first = results.optJSONObject(0) ?: return null
        val lat = first.optDouble("latitude", Double.NaN)
        val lon = first.optDouble("longitude", Double.NaN)
        if (lat.isNaN() || lon.isNaN()) return null
        val name = first.optString("name", query).trim().ifBlank { query }
        val country = first.optString("country_code", "").trim()
        val label = if (country.isNotBlank() && !name.equals(country, true)) "$name, $country" else name
        return Triple(lat, lon, label)
    }

    @SuppressLint("MissingPermission")
    private fun getDeviceLocationCoordinates(): Triple<Double, Double, String>? {
        val ctx = context ?: return null
        val hasFine = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) return null
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return null
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
        val loc = providers.firstNotNullOfOrNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }
            ?: return null
        val geocodedName = resolveLocalityWithAndroidGeocoder(ctx, loc.latitude, loc.longitude)
        val placeLabel = geocodedName ?: "Current Location"
        return Triple(loc.latitude, loc.longitude, placeLabel)
    }

    private fun resolveLocalityWithAndroidGeocoder(ctx: Context, lat: Double, lon: Double): String? {
        if (!Geocoder.isPresent()) return null
        return runCatching {
            @Suppress("DEPRECATION")
            val results = Geocoder(ctx, Locale.getDefault()).getFromLocation(lat, lon, 1)
            val addr = results?.firstOrNull() ?: return@runCatching null
            val city = addr.locality ?: addr.subAdminArea ?: addr.adminArea
            val cc = addr.countryCode
            when {
                !city.isNullOrBlank() && !cc.isNullOrBlank() -> "$city, $cc"
                !city.isNullOrBlank() -> city
                else -> addr.countryName
            }
        }.getOrNull()
    }

    private fun fetchIpCoarseLocation(): Triple<Double, Double, String>? {
        val body = httpGet("https://get.geojs.io/v1/ip/geo.json", 1600) ?: return null
        val obj = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val lat = obj.optString("latitude", "").toDoubleOrNull() ?: return null
        val lon = obj.optString("longitude", "").toDoubleOrNull() ?: return null
        val city = obj.optString("city", "").trim().ifBlank { obj.optString("country", "Your Area").trim() }
        return Triple(lat, lon, city.ifBlank { "Your Area" })
    }

    private fun fetchOpenMeteoWeather(lat: Double, lon: Double, label: String): WeatherReport? {
        val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
            "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m" +
            "&daily=temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=1"
        val body = httpGet(url, 2000) ?: return null
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val current = root.optJSONObject("current") ?: return null
        val temp = current.optDouble("temperature_2m", Double.NaN)
        if (temp.isNaN()) return null
        val feels = current.optDouble("apparent_temperature", temp)
        val humidity = if (current.has("relative_humidity_2m")) current.optInt("relative_humidity_2m") else null
        val wind = if (current.has("wind_speed_10m")) current.optDouble("wind_speed_10m").roundToInt() else null
        val wmoCode = current.optInt("weather_code", -1)

        val daily = root.optJSONObject("daily")
        val maxArr = daily?.optJSONArray("temperature_2m_max")
        val minArr = daily?.optJSONArray("temperature_2m_min")
        val high = if (maxArr != null && maxArr.length() > 0) maxArr.optDouble(0).takeIf { !it.isNaN() }?.roundToInt() else null
        val low = if (minArr != null && minArr.length() > 0) minArr.optDouble(0).takeIf { !it.isNaN() }?.roundToInt() else null

        return WeatherReport(
            locationLabel = label,
            tempC = temp.roundToInt(),
            feelsLikeC = feels.roundToInt(),
            conditionLabel = mapWmoCodeToLabel(wmoCode),
            highC = high,
            lowC = low,
            humidityPercent = humidity,
            windKmh = wind
        )
    }

    private fun mapWmoCodeToLabel(code: Int): String = when (code) {
        0 -> "Clear sky"
        1 -> "Mainly clear"
        2 -> "Partly cloudy"
        3 -> "Overcast"
        45, 48 -> "Foggy"
        51, 53, 55, 56, 57 -> "Drizzle"
        61, 63, 65, 66, 67, 80, 81, 82 -> "Rain"
        71, 73, 75, 77, 85, 86 -> "Snow"
        95, 96, 99 -> "Thunderstorm"
        else -> "Fair"
    }

    private fun httpGet(urlStr: String, timeoutMs: Int): String? = runCatching {
        val url = URL(urlStr)
        if (!url.protocol.equals("https", ignoreCase = true)) return@runCatching null
        val conn = (url.openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            setRequestProperty("User-Agent", "LeoAssistant/1.0 (Android)")
        }
        try {
            if (conn.responseCode in 200..299) {
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                val maxBytes = 512 * 1024
                conn.inputStream.use { input ->
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        val allowed = minOf(n, maxBytes - total)
                        if (allowed <= 0) break
                        out.write(buf, 0, allowed)
                        total += allowed
                    }
                }
                out.toString(Charsets.UTF_8.name())
            } else null
        } finally {
            conn.disconnect()
        }
    }.getOrNull()
}
