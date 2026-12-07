package app.leo.assistant.permissions

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.leo.assistant.commands.communication.LeoNotificationListenerService
import app.leo.assistant.ocr.LeoScreenAccessibilityService

enum class PermissionType(
    val title: String,
    val purpose: String,
    val dependentFeatures: String,
    val runtimePermission: String? = null,
    val isSpecialAccess: Boolean = false
) {
    MICROPHONE(
        title = "Microphone",
        purpose = "Recognize offline voice commands and test speech input locally.",
        dependentFeatures = "Voice commands, Mic test, Opt-in Hey Leo foreground wake word",
        runtimePermission = Manifest.permission.RECORD_AUDIO
    ),
    CONTACTS(
        title = "Contacts",
        purpose = "Look up contact names and phone numbers when you ask to call or message someone.",
        dependentFeatures = "Find contact, Call by name, Compose SMS, WhatsApp contact lookup",
        runtimePermission = Manifest.permission.READ_CONTACTS
    ),
    PHONE_CALL(
        title = "Phone Calls",
        purpose = "Initiate confirmed calls directly or fall back to pre-filling the Dialer.",
        dependentFeatures = "Direct calling (optional; Dialer handoff works without it)",
        runtimePermission = Manifest.permission.CALL_PHONE
    ),
    CAMERA(
        title = "Camera",
        purpose = "Capture text through Leo's viewfinder for offline OCR.",
        dependentFeatures = "Camera OCR viewfinder (image picker works without it)",
        runtimePermission = Manifest.permission.CAMERA
    ),
    LOCATION(
        title = "Location",
        purpose = "Provide area context for 'near me' place searches without manual entry.",
        dependentFeatures = "Nearby places & local directions",
        runtimePermission = Manifest.permission.ACCESS_COARSE_LOCATION
    ),
    NOTIFICATIONS(
        title = "Notifications",
        purpose = "Deliver scheduled local reminders and show required foreground-service indicators.",
        dependentFeatures = "Local reminders, Floating shortcut service, Opt-in wake-word indicator",
        runtimePermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.POST_NOTIFICATIONS
        } else {
            null
        }
    ),
    OVERLAY(
        title = "Display Over Other Apps",
        purpose = "Show Leo's optional draggable shortcut bubble and compact floating overlay panel.",
        dependentFeatures = "Floating shortcut bubble, Cross-app floating overlay panel",
        isSpecialAccess = true
    ),
    DO_NOT_DISTURB(
        title = "Do Not Disturb Access",
        purpose = "Enable or disable Do Not Disturb (including Protego) and silent ringer mode.",
        dependentFeatures = "Do Not Disturb toggle, Protego spell",
        isSpecialAccess = true
    ),
    WRITE_SYSTEM_SETTINGS(
        title = "Modify System Settings",
        purpose = "Adjust screen brightness directly when requested.",
        dependentFeatures = "Direct brightness level commands",
        isSpecialAccess = true
    ),
    NOTIFICATION_LISTENER(
        title = "Notification Access",
        purpose = "Read currently active notifications aloud only when you explicitly ask.",
        dependentFeatures = "Read my notifications",
        isSpecialAccess = true
    ),
    EXACT_ALARMS(
        title = "Alarms & Reminders (Exact)",
        purpose = "Fire local reminders at the exact minute instead of approximate battery-batched timing.",
        dependentFeatures = "Exact-minute reminders",
        isSpecialAccess = true
    ),
    SCREEN_SEARCH_ACCESSIBILITY(
        title = "Accessibility Screen Search",
        purpose = "Optional service to snap screen without 'Start now'. Sideloaded APKs require App Info -> Allow restricted settings first.",
        dependentFeatures = "Zero-prompt Search screen (alternative: Set Default Assistant)",
        isSpecialAccess = true
    )
}

data class PermissionStatusInfo(
    val type: PermissionType,
    val isGranted: Boolean,
    val detailNote: String
)

class LeoPermissionManager(private val context: Context) {

    fun isGranted(type: PermissionType): Boolean = when (type) {
        PermissionType.MICROPHONE -> hasRuntime(Manifest.permission.RECORD_AUDIO)
        PermissionType.CONTACTS -> hasRuntime(Manifest.permission.READ_CONTACTS)
        PermissionType.PHONE_CALL -> hasRuntime(Manifest.permission.CALL_PHONE)
        PermissionType.CAMERA -> hasRuntime(Manifest.permission.CAMERA)
        PermissionType.LOCATION ->
            hasRuntime(Manifest.permission.ACCESS_FINE_LOCATION) ||
                hasRuntime(Manifest.permission.ACCESS_COARSE_LOCATION)
        PermissionType.NOTIFICATIONS ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                hasRuntime(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                NotificationManagerCompat.from(context).areNotificationsEnabled()
            }
        PermissionType.OVERLAY -> Settings.canDrawOverlays(context)
        PermissionType.DO_NOT_DISTURB -> {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm?.isNotificationPolicyAccessGranted == true
        }
        PermissionType.WRITE_SYSTEM_SETTINGS -> Settings.System.canWrite(context)
        PermissionType.NOTIFICATION_LISTENER -> isNotificationListenerEnabled()
        PermissionType.EXACT_ALARMS -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val am = context.getSystemService(AlarmManager::class.java)
                am?.canScheduleExactAlarms() == true
            } else {
                true
            }
        }
        PermissionType.SCREEN_SEARCH_ACCESSIBILITY -> isScreenSearchAccessibilityEnabled()
    }

    fun getStatus(type: PermissionType): PermissionStatusInfo {
        val granted = isGranted(type)
        val detail = when (type) {
            PermissionType.EXACT_ALARMS -> if (granted) {
                "Exact minute scheduling active"
            } else {
                "Approximate scheduling fallback active"
            }
            PermissionType.PHONE_CALL -> if (granted) {
                "Direct call placement permitted (still requires confirmation)"
            } else {
                "Uses system Dialer pre-fill without placing call directly"
            }
            PermissionType.OVERLAY -> if (granted) {
                "Overlay shortcut & panel permitted"
            } else {
                "Not granted (in-app sheet fallback remains active)"
            }
            PermissionType.SCREEN_SEARCH_ACCESSIBILITY -> if (granted) {
                "Zero-prompt instant Search screen active"
            } else {
                "Optional: avoids repeated 'Start now' prompt on Android 14"
            }
            else -> if (granted) "Granted" else "Not granted"
        }
        return PermissionStatusInfo(type, granted, detail)
    }

    fun getAllStatuses(): List<PermissionStatusInfo> = PermissionType.entries.map(::getStatus)

    fun createSettingsIntent(type: PermissionType): Intent {
        val pkgUri = Uri.parse("package:${context.packageName}")
        return when (type) {
            PermissionType.OVERLAY -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkgUri)
            PermissionType.DO_NOT_DISTURB -> Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
            PermissionType.WRITE_SYSTEM_SETTINGS -> Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, pkgUri)
            PermissionType.NOTIFICATION_LISTENER -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            PermissionType.EXACT_ALARMS -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkgUri)
            } else {
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)
            }
            PermissionType.NOTIFICATIONS -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
            PermissionType.SCREEN_SEARCH_ACCESSIBILITY -> LeoScreenAccessibilityService.createSettingsIntent(context)
            else -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)
        }.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun createAppInfoIntent(): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun createBatteryOptimizationSettingsIntent(): Intent =
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun isBatteryOptimizationIgnored(): Boolean {
        val pm = context.getSystemService(PowerManager::class.java) ?: return true
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    private fun hasRuntime(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private fun isNotificationListenerEnabled(): Boolean {
        val flat = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ) ?: return false
        val target = ComponentName(context, LeoNotificationListenerService::class.java).flattenToString()
        val shortTarget = ComponentName(context, LeoNotificationListenerService::class.java).flattenToShortString()
        return flat.split(':').any { it.equals(target, ignoreCase = true) || it.equals(shortTarget, ignoreCase = true) }
    }

    private fun isScreenSearchAccessibilityEnabled(): Boolean {
        if (LeoScreenAccessibilityService.isConnected()) return true
        val am = context.getSystemService(AccessibilityManager::class.java)
        val enabledList = runCatching {
            am?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        }.getOrNull().orEmpty()
        val expectedCls = LeoScreenAccessibilityService::class.java.name
        if (enabledList.any {
                it.resolveInfo?.serviceInfo?.packageName == context.packageName &&
                    it.resolveInfo?.serviceInfo?.name == expectedCls
            }
        ) {
            return true
        }
        val flat = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val target = ComponentName(context, LeoScreenAccessibilityService::class.java).flattenToString()
        val shortTarget = ComponentName(context, LeoScreenAccessibilityService::class.java).flattenToShortString()
        return flat.split(':').any { it.equals(target, ignoreCase = true) || it.equals(shortTarget, ignoreCase = true) }
    }
}
