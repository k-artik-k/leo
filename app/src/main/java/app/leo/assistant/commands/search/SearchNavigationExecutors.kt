package app.leo.assistant.commands.search

import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import app.leo.assistant.storage.LeoPreferences
import app.leo.assistant.storage.SearchProviderOption

data class InstalledBrowserInfo(
    val packageName: String,
    val label: String
)

class BrowserDiscovery(private val context: Context) {

    fun getInstalledBrowsers(): List<InstalledBrowserInfo> {
        val pm = context.packageManager
        val probeIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
        }
        val flags = PackageManager.MATCH_ALL
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(probeIntent, PackageManager.ResolveInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(probeIntent, flags)
        }
        return resolved
            .map { ri ->
                val pkg = ri.activityInfo.packageName
                val label = ri.loadLabel(pm).toString().trim().ifBlank { pkg }
                InstalledBrowserInfo(pkg, label)
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    fun isPackageInstalled(pkg: String): Boolean {
        if (pkg.isBlank() || pkg == CHOOSER_SENTINEL) return false
        return getInstalledBrowsers().any { it.packageName == pkg }
    }

    companion object {
        const val CHOOSER_SENTINEL = "CHOOSER"
    }
}

class SearchAndWeatherExecutor(
    private val context: Context,
    private val browserDiscovery: BrowserDiscovery
) {
    fun buildSearchUrl(query: String, prefs: LeoPreferences, forceGoogle: Boolean = false): String {
        val encoded = Uri.encode(query.trim())
        if (forceGoogle) {
            return "https://www.google.com/search?q=$encoded"
        }
        val prefsTemplate = when (prefs.searchProvider) {
            SearchProviderOption.CUSTOM -> sanitizeCustomTemplate(prefs.customSearchUrl)
                ?: SearchProviderOption.GOOGLE.urlTemplate
            else -> prefs.searchProvider.urlTemplate
        }
        val template = prefsTemplate
        return if (template.contains("{query}")) {
            template.replace("{query}", encoded)
        } else {
            "$template$encoded"
        }
    }

    private fun sanitizeCustomTemplate(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null
        val lower = trimmed.lowercase()
        if (!lower.startsWith("https://") && !lower.startsWith("http://")) return null
        val parsed = runCatching { Uri.parse(trimmed.replace("{query}", "test")) }.getOrNull() ?: return null
        if (parsed.host.isNullOrBlank()) return null
        return trimmed
    }

    fun isSafeWebUrl(url: String): Boolean {
        val trimmed = url.trim()
        val parsed = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return false
        val scheme = parsed.scheme?.lowercase() ?: return false
        return (scheme == "https" || scheme == "http") && !parsed.host.isNullOrBlank()
    }

    fun openUrl(url: String, prefs: LeoPreferences, labelForUser: String = "search"): Pair<Boolean, String> {
        if (!isSafeWebUrl(url)) {
            return false to "Blocked unsafe URL scheme for $labelForUser."
        }
        val uri = Uri.parse(url.trim())
        val baseIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        val installed = browserDiscovery.getInstalledBrowsers()
        if (installed.isEmpty()) {
            return false to "No web browser is installed on this device to open $labelForUser."
        }

        return when (val preferred = prefs.preferredBrowserPackage) {
            BrowserDiscovery.CHOOSER_SENTINEL -> {
                val chooser = Intent.createChooser(baseIntent, "Open with browser").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching {
                    context.startActivity(chooser)
                    true to "Opened browser chooser for $labelForUser."
                }.getOrElse { false to "Could not open browser chooser: ${it.message}" }
            }
            "" -> {
                runCatching {
                    context.startActivity(baseIntent)
                    true to "Opened $labelForUser in your default browser."
                }.getOrElse { false to "Could not open default browser: ${it.message}" }
            }
            else -> {
                val match = installed.firstOrNull { it.packageName == preferred }
                if (match != null) {
                    baseIntent.setPackage(match.packageName)
                    runCatching {
                        context.startActivity(baseIntent)
                        true to "Opened $labelForUser in ${match.label}."
                    }.getOrElse {
                        // Clean fallback to system default
                        baseIntent.setPackage(null)
                        runCatching {
                            context.startActivity(baseIntent)
                            true to "${match.label} could not open the link; opened in system browser instead."
                        }.getOrElse { false to "Could not open any browser." }
                    }
                } else {
                    runCatching {
                        context.startActivity(baseIntent)
                        true to "Configured browser is no longer installed; opened $labelForUser in system default browser."
                    }.getOrElse { false to "Configured browser is unavailable and default browser failed." }
                }
            }
        }
    }

    fun openWeather(location: String?, prefs: LeoPreferences): Pair<Boolean, String> {
        val query = if (location.isNullOrBlank()) "weather today" else "weather in ${location.trim()}"
        val googleUrl = buildSearchUrl(query, prefs, forceGoogle = true)
        val (ok, msg) = openUrl(googleUrl, prefs, labelForUser = "weather")
        return if (ok) {
            val where = location?.trim()?.takeIf { it.isNotBlank() }
            true to if (where != null) "Weather in $where" else "Today's weather"
        } else {
            false to msg
        }
    }

    fun openTranslation(phrase: String, targetLang: String, prefs: LeoPreferences): Pair<Boolean, String> {
        val url = "https://translate.google.com/?sl=auto&tl=${Uri.encode(targetLang)}&text=${Uri.encode(phrase)}&op=translate"
        return openUrl(url, prefs, labelForUser = "translation to $targetLang")
    }

    fun canLaunchExternalLens(): Boolean {
        val pm = context.packageManager
        if (pm.getLaunchIntentForPackage("com.google.ar.lens") != null) return true
        val lensSend = Intent(Intent.ACTION_SEND).apply { type = "image/*" }
        val resolved = queryImageShareTargets(lensSend)
        return resolved.any {
            val pkg = it.activityInfo.packageName
            pkg == "com.google.ar.lens" || pkg == "com.google.android.googlequicksearchbox"
        } || pm.getLaunchIntentForPackage("com.google.android.googlequicksearchbox") != null
    }

    fun launchGoogleLensOrReport(): Pair<Boolean, String> {
        val pm = context.packageManager
        // 1. Standalone Google Lens package if installed
        pm.getLaunchIntentForPackage("com.google.ar.lens")?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }?.let { lensLaunch ->
            if (runCatching { context.startActivity(lensLaunch); true }.getOrDefault(false)) {
                return true to "Opened Google Lens."
            }
        }
        // 2. Embedded Google Lens inside Google App (standard on Android 12-14)
        val embeddedCandidates = listOf(
            ComponentName("com.google.android.googlequicksearchbox", "com.google.android.apps.search.lens.LensActivity"),
            ComponentName("com.google.android.googlequicksearchbox", "com.google.android.apps.gsa.staticplugins.opa.lens.OpaLensActivity")
        )
        for (comp in embeddedCandidates) {
            val intent = Intent(Intent.ACTION_MAIN).apply {
                component = comp
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(intent); true }.getOrDefault(false)) {
                return true to "Opened Google Lens."
            }
        }
        val lensUri = Intent(Intent.ACTION_VIEW, Uri.parse("google://lens")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(lensUri); true }.getOrDefault(false)) {
            return true to "Opened Google Lens."
        }
        pm.getLaunchIntentForPackage("com.google.android.googlequicksearchbox")?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }?.let { googleLaunch ->
            if (runCatching { context.startActivity(googleLaunch); true }.getOrDefault(false)) {
                return true to "Opened Google App (tap Lens icon)."
            }
        }
        return false to "Google Lens is unavailable on this device."
    }

    /**
     * Shares a captured FileProvider image URI directly into Google Lens to perform Search Screen.
     */
    fun searchImageInGoogleLens(
        imageUri: Uri,
        callerContext: Context = context,
        launcher: ((Intent) -> Boolean)? = null
    ): Pair<Boolean, String> {
        val launchIntent: (Intent) -> Boolean = launcher ?: { intent ->
            runCatching {
                callerContext.startActivity(intent)
                true
            }.getOrDefault(false)
        }
        val baseSend = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, imageUri)
            clipData = ClipData.newRawUri("Screen snapshot", imageUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        val candidates = queryImageShareTargets(baseSend)
        // Prefer standalone Lens first, then Google App's Lens share activity
        val preferred = candidates.firstOrNull { it.activityInfo.packageName == "com.google.ar.lens" }
            ?: candidates.firstOrNull { ri ->
                val pkg = ri.activityInfo.packageName
                val cls = ri.activityInfo.name.lowercase()
                val label = ri.loadLabel(context.packageManager).toString().lowercase()
                pkg == "com.google.android.googlequicksearchbox" &&
                    (cls.contains("lens") || label.contains("lens") || label.contains("search"))
            }
            ?: candidates.firstOrNull { it.activityInfo.packageName == "com.google.android.googlequicksearchbox" }

        if (preferred != null) {
            val comp = ComponentName(preferred.activityInfo.packageName, preferred.activityInfo.name)
            runCatching {
                context.grantUriPermission(
                    preferred.activityInfo.packageName,
                    imageUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val targeted = Intent(baseSend).apply { component = comp }
            if (launchIntent(targeted)) {
                return true to "Opened snapshot in Google Lens."
            }
        }

        // Try direct Lens component / package fallback if package query didn't expose share activity
        for (pkg in listOf("com.google.ar.lens", "com.google.android.googlequicksearchbox")) {
            runCatching { context.grantUriPermission(pkg, imageUri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val pkgSend = Intent(baseSend).apply { setPackage(pkg) }
            if (launchIntent(pkgSend)) {
                return true to "Opened snapshot in Google Lens."
            }
        }

        // Final fallback: Android share sheet if non-empty
        if (candidates.isNotEmpty()) {
            val chooser = Intent.createChooser(baseSend, "Search screen with Google Lens").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            if (launchIntent(chooser)) {
                return true to "Choose Google Lens to search screen."
            }
        }
        return false to "Google Lens image share target not found."
    }

    private fun queryImageShareTargets(intent: Intent) = runCatching {
        val pm = context.packageManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
        }
    }.getOrDefault(emptyList())
}

class MapsNavigationExecutor(
    private val context: Context,
    private val searchExecutor: SearchAndWeatherExecutor
) {
    fun searchPlace(query: String, prefs: LeoPreferences): Pair<Boolean, String> {
        val q = query.trim()
        val geoIntent = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${Uri.encode(q)}")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (geoIntent.resolveActivity(context.packageManager) != null) {
            val ok = runCatching { context.startActivity(geoIntent); true }.getOrDefault(false)
            if (ok) return true to "Opened map search for \"$q\"."
        }
        val webUrl = "https://www.google.com/maps/search/?api=1&query=${Uri.encode(q)}"
        return searchExecutor.openUrl(webUrl, prefs, "map search for \"$q\"")
    }

    fun startDirections(destination: String, prefs: LeoPreferences): Pair<Boolean, String> {
        val dest = destination.trim()
        val navIntent = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=${Uri.encode(dest)}")).apply {
            setPackage("com.google.android.apps.maps")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (navIntent.resolveActivity(context.packageManager) != null) {
            val ok = runCatching { context.startActivity(navIntent); true }.getOrDefault(false)
            if (ok) return true to "Started directions to $dest in Google Maps."
        }
        return searchPlace(dest, prefs)
    }
}
