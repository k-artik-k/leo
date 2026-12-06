package app.leo.assistant.commands.communication

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.lang.ref.WeakReference

data class ContactMatch(
    val displayName: String,
    val phoneNumber: String,
    val label: String
)

class ContactResolver(private val context: Context) {

    fun findContacts(query: String): List<ContactMatch> {
        val target = query.trim().lowercase()
        if (target.isBlank()) return emptyList()

        val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.TYPE
        )
        val matches = mutableListOf<Pair<ContactMatch, Int>>()

        runCatching {
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY)
                val numIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val typeIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.TYPE)

                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameIdx)?.trim() ?: continue
                    val number = cursor.getString(numIdx)?.trim() ?: continue
                    val typeInt = cursor.getInt(typeIdx)
                    val typeLabel = ContactsContract.CommonDataKinds.Phone.getTypeLabel(
                        context.resources,
                        typeInt,
                        ""
                    ).toString()

                    val lower = name.lowercase()
                    val score = when {
                        lower == target -> 100
                        lower.startsWith("$target ") -> 90
                        lower.startsWith(target) -> 82
                        lower.split(' ').any { it == target } -> 78
                        lower.contains(target) && target.length >= 2 -> 60
                        else -> 0
                    }
                    if (score > 0) {
                        matches += ContactMatch(name, number, typeLabel) to score
                    }
                }
            }
        }

        return matches
            .sortedByDescending { it.second }
            .distinctBy { "${it.first.displayName.lowercase()}:${it.first.phoneNumber.filter { c -> c.isDigit() || c == '+' }}" }
            .take(6)
            .map { it.first }
    }
}

class CommunicationExecutor(private val context: Context) {

    fun callNumber(number: String, displayName: String?, hasCallPhonePermission: Boolean): Pair<Boolean, String> {
        val clean = number.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
        if (clean.isBlank()) return false to "Invalid phone number."
        val targetLabel = displayName ?: clean
        val action = if (hasCallPhonePermission) Intent.ACTION_CALL else Intent.ACTION_DIAL
        val intent = Intent(action, Uri.parse("tel:${Uri.encode(clean)}")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (intent.resolveActivity(context.packageManager) == null) {
            return false to "No phone or dialer app is available on this device."
        }
        return runCatching {
            context.startActivity(intent)
            if (hasCallPhonePermission) {
                true to "Calling $targetLabel."
            } else {
                true to "Opened dialer with $targetLabel's number ($clean)."
            }
        }.getOrElse {
            false to "Could not launch phone dialer: ${it.message}"
        }
    }

    fun composeSms(numberOrEmpty: String?, messageBody: String?, displayName: String?): Pair<Boolean, String> {
        val target = numberOrEmpty.orEmpty().filter { it.isDigit() || it == '+' }
        val uri = if (target.isNotEmpty()) Uri.parse("smsto:${Uri.encode(target)}") else Uri.parse("smsto:")
        val intent = Intent(Intent.ACTION_SENDTO, uri).apply {
            if (!messageBody.isNullOrBlank()) putExtra("sms_body", messageBody)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (intent.resolveActivity(context.packageManager) == null) {
            return false to "No SMS messaging app is installed."
        }
        return runCatching {
            context.startActivity(intent)
            val who = displayName ?: target.ifBlank { "a contact" }
            true to "Opened SMS composer for $who."
        }.getOrElse {
            false to "Failed to open SMS composer: ${it.message}"
        }
    }

    fun installedWhatsAppPackage(): String? {
        val candidates = listOf("com.whatsapp", "com.whatsapp.w4b")
        for (pkg in candidates) {
            val installed = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.packageManager.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    context.packageManager.getPackageInfo(pkg, 0)
                }
                true
            }.getOrDefault(false)
            if (installed) return pkg
        }
        return null
    }

    fun openWhatsApp(phoneNumber: String?, messageBody: String?, displayName: String?): Pair<Boolean, String> {
        val pkg = installedWhatsAppPackage()
            ?: return false to "WhatsApp is not installed on this device."

        if (!phoneNumber.isNullOrBlank()) {
            val digits = phoneNumber.filter { it.isDigit() }
            if (digits.length >= 7) {
                val url = buildString {
                    append("https://wa.me/$digits")
                    if (!messageBody.isNullOrBlank()) {
                        append("?text=${Uri.encode(messageBody)}")
                    }
                }
                val uriIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    setPackage(pkg)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (uriIntent.resolveActivity(context.packageManager) != null) {
                    return runCatching {
                        context.startActivity(uriIntent)
                        val target = displayName ?: phoneNumber
                        true to "Opening WhatsApp chat for $target."
                    }.getOrElse {
                        false to "Could not open WhatsApp chat: ${it.message}"
                    }
                }
            }
        }

        if (!messageBody.isNullOrBlank()) {
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, messageBody)
                setPackage(pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (sendIntent.resolveActivity(context.packageManager) != null) {
                return runCatching {
                    context.startActivity(sendIntent)
                    true to "Opened WhatsApp to choose a recipient for your message."
                }.getOrElse { false to "Could not launch WhatsApp share." }
            }
        }

        val launch = context.packageManager.getLaunchIntentForPackage(pkg)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } ?: return false to "WhatsApp launcher activity was not found."

        return runCatching {
            context.startActivity(launch)
            true to "Opened WhatsApp."
        }.getOrElse { false to "Could not open WhatsApp." }
    }
}

data class ActiveNotificationSummary(
    val appLabel: String,
    val title: String,
    val text: String
)

/**
 * Strictly reads currently posted notifications in memory on explicit user request.
 * Never persists notification content.
 */
class LeoNotificationListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        instanceRef = WeakReference(this)
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        instanceRef = null
    }

    override fun onDestroy() {
        instanceRef = null
        super.onDestroy()
    }

    fun readActiveSummaries(): List<ActiveNotificationSummary> {
        val pm = packageManager
        val list: Array<StatusBarNotification> = runCatching { activeNotifications }.getOrNull() ?: return emptyList()
        return list
            .filter { it.packageName != packageName && !it.isOngoing }
            .mapNotNull { sbn ->
                val extras = sbn.notification?.extras ?: return@mapNotNull null
                val cleanTitle = extras.getCharSequence("android.title")?.toString()
                    ?.replace(Regex("[\\u0000-\\u001F]"), " ")?.trim()?.take(120).orEmpty()
                val cleanText = extras.getCharSequence("android.text")?.toString()
                    ?.replace(Regex("[\\u0000-\\u001F]"), " ")?.trim()?.take(240).orEmpty()
                if (cleanTitle.isBlank() && cleanText.isBlank()) return@mapNotNull null
                val appLabel = runCatching {
                    val ai = pm.getApplicationInfo(sbn.packageName, 0)
                    pm.getApplicationLabel(ai).toString()
                }.getOrDefault(sbn.packageName)
                ActiveNotificationSummary(appLabel, cleanTitle, cleanText)
            }
            .take(8)
    }

    companion object {
        @Volatile
        private var instanceRef: WeakReference<LeoNotificationListenerService>? = null

        fun getActiveSummaries(): List<ActiveNotificationSummary>? =
            instanceRef?.get()?.readActiveSummaries()
    }
}
