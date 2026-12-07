package app.leo.assistant.commands.applications

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock

data class InstalledAppInfo(
    val label: String,
    val packageName: String,
    val launchIntent: Intent
)

class InstalledAppResolver(private val context: Context) {

    private val commonAliases: Map<String, List<String>> = mapOf(
        "yt" to listOf("youtube"),
        "youtube" to listOf("youtube"),
        "wa" to listOf("whatsapp"),
        "whatsapp" to listOf("whatsapp"),
        "play store" to listOf("google play store", "play store"),
        "playstore" to listOf("google play store", "play store"),
        "store" to listOf("google play store", "play store"),
        "gallery" to listOf("gallery", "photos", "google photos", "ai gallery"),
        "photos" to listOf("photos", "google photos", "gallery"),
        "calc" to listOf("calculator"),
        "calculator" to listOf("calculator"),
        "settings" to listOf("settings"),
        "camera" to listOf("camera"),
        "maps" to listOf("maps", "google maps"),
        "clock" to listOf("clock"),
        "phone" to listOf("phone", "dialer"),
        "messages" to listOf("messages"),
        "gmail" to listOf("gmail"),
        "chrome" to listOf("chrome")
    )

    private val cacheLock = Any()
    @Volatile
    private var cachedApps: List<InstalledAppInfo> = emptyList()
    @Volatile
    private var cacheTimestampElapsedMs: Long = 0L

    fun invalidateCache() {
        synchronized(cacheLock) {
            cachedApps = emptyList()
            cacheTimestampElapsedMs = 0L
        }
    }

    fun listLaunchableApps(forceRefresh: Boolean = false): List<InstalledAppInfo> {
        val now = runCatching { SystemClock.elapsedRealtime() }.getOrDefault(0L)
        if (!forceRefresh && cachedApps.isNotEmpty() && now > 0L && (now - cacheTimestampElapsedMs) < 25_000L) {
            return cachedApps
        }
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(mainIntent, 0)
        }
        val loaded = resolveInfos
            .asSequence()
            .filter { it.activityInfo.packageName != context.packageName }
            .mapNotNull { ri ->
                val pkg = ri.activityInfo.packageName
                val launch = pm.getLaunchIntentForPackage(pkg) ?: return@mapNotNull null
                val label = ri.loadLabel(pm).toString().trim().ifBlank { pkg }
                InstalledAppInfo(label = label, packageName = pkg, launchIntent = launch)
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
            .toList()
        synchronized(cacheLock) {
            cachedApps = loaded
            cacheTimestampElapsedMs = now
        }
        return loaded
    }

    fun findMatches(rawQuery: String): List<InstalledAppInfo> {
        val q = rawQuery.trim().lowercase()
            .removePrefix("the ")
            .removeSuffix(" app")
            .trim()
        if (q.isEmpty()) return emptyList()

        val apps = listLaunchableApps()
        val aliasCandidates = commonAliases[q] ?: listOf(q)

        val scored = apps.mapNotNull { app ->
            val label = app.label.lowercase()
            var bestScore = 0
            for (term in aliasCandidates) {
                val score = when {
                    label == term -> 100
                    label.startsWith("$term ") || label.endsWith(" $term") -> 88
                    label.startsWith(term) -> 80
                    label.split(' ', '-', '_').any { it == term } -> 75
                    label.contains(term) && term.length >= 3 -> 55
                    else -> 0
                }
                if (score > bestScore) bestScore = score
            }
            if (bestScore > 0) app to bestScore else null
        }.sortedByDescending { it.second }

        if (scored.isEmpty()) return emptyList()
        val topScore = scored.first().second
        // Return exact single winner if score is 100 and clearly ahead, otherwise return top ambiguities
        val exactWinners = scored.filter { it.second == 100 }
        if (exactWinners.size == 1) return listOf(exactWinners.first().first)
        return scored.filter { it.second >= (topScore - 12).coerceAtLeast(55) }
            .take(5)
            .map { it.first }
    }

    fun launchApp(app: InstalledAppInfo): Pair<Boolean, String> {
        val intent = Intent(app.launchIntent).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true to "Opened ${app.label}."
        }.getOrElse {
            false to "Unable to open ${app.label}: ${it.message ?: "activity unavailable"}."
        }
    }
}
