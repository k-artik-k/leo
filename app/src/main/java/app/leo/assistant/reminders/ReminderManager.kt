package app.leo.assistant.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.leo.assistant.LeoApplication
import app.leo.assistant.R
import app.leo.assistant.storage.LeoPreferences
import app.leo.assistant.storage.LockscreenVisibilityOption
import app.leo.assistant.storage.ReminderNotificationStyle
import app.leo.assistant.storage.ReminderRecord
import app.leo.assistant.storage.ReminderStore
import app.leo.assistant.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs

object LeoNotificationChannels {
    const val CHANNEL_REMINDERS_DEFAULT = "leo_reminders_default"
    const val CHANNEL_REMINDERS_HIGH = "leo_reminders_high"
    const val CHANNEL_SERVICES = "leo_services"

    fun ensureCreated(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return

        val remHigh = NotificationChannel(
            CHANNEL_REMINDERS_HIGH,
            context.getString(R.string.notification_channel_reminders_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.notification_channel_reminders_desc)
            enableVibration(true)
        }

        val remStd = NotificationChannel(
            CHANNEL_REMINDERS_DEFAULT,
            "Leo Reminders (Standard)",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.notification_channel_reminders_desc)
        }

        val svc = NotificationChannel(
            CHANNEL_SERVICES,
            context.getString(R.string.notification_channel_service_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.notification_channel_service_desc)
            setShowBadge(false)
        }

        nm.createNotificationChannels(listOf(remHigh, remStd, svc))
    }
}

data class ScheduledReminderResult(
    val record: ReminderRecord,
    val exactUsed: Boolean
)

class ReminderScheduler(
    private val context: Context,
    private val store: ReminderStore
) {
    private val alarmManager = context.getSystemService(AlarmManager::class.java)

    fun canScheduleExact(): Boolean {
        val am = alarmManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            am.canScheduleExactAlarms()
        } else {
            true
        }
    }

    suspend fun scheduleReminder(title: String, triggerAtEpochMs: Long): ScheduledReminderResult {
        LeoNotificationChannels.ensureCreated(context)
        val rawHash = ((System.currentTimeMillis() xor title.hashCode().toLong()).toInt() and 0x7FFFFFFF)
        val id = if (rawHash < 1001) rawHash + 1001 else rawHash
        val exact = canScheduleExact()
        val record = ReminderRecord(
            id = id,
            title = title,
            triggerAtEpochMs = triggerAtEpochMs,
            isExactScheduled = exact,
            createdAtEpochMs = System.currentTimeMillis()
        )
        store.upsert(record)
        schedulePlatformAlarm(record, exact)
        return ScheduledReminderResult(record, exact)
    }

    suspend fun rescheduleAllFromStore() {
        val now = System.currentTimeMillis()
        val exact = canScheduleExact()
        for (record in store.getAll()) {
            if (record.triggerAtEpochMs > now) {
                schedulePlatformAlarm(record, exact)
            } else {
                store.remove(record.id)
            }
        }
    }

    suspend fun cancelReminder(id: Int): Boolean {
        val existing = store.getAll().firstOrNull { it.id == id } ?: return false
        val pi = buildPendingIntent(existing)
        alarmManager?.cancel(pi)
        pi.cancel()
        store.remove(id)
        return true
    }

    suspend fun cancelMatchingReminder(query: String): ReminderRecord? {
        val q = query.trim().lowercase()
        val all = store.getAll()
        val match = if (q.isBlank()) {
            all.firstOrNull()
        } else {
            all.firstOrNull { it.title.lowercase().contains(q) }
        } ?: return null
        cancelReminder(match.id)
        return match
    }

    private fun schedulePlatformAlarm(record: ReminderRecord, exact: Boolean) {
        val am = alarmManager ?: return
        val pi = buildPendingIntent(record)
        val showIntent = PendingIntent.getActivity(
            context,
            record.id + 50000,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        if (exact) {
            runCatching {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, record.triggerAtEpochMs, pi)
                return
            }
        }
        // Fallback to setAlarmClock (fires reliably on exact minute even under Android 14/XOS Doze without exact-alarm permission)
        runCatching {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(record.triggerAtEpochMs, showIntent), pi)
            return
        }
        runCatching {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, record.triggerAtEpochMs, pi)
        }
    }

    private fun buildPendingIntent(record: ReminderRecord): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra(ReminderReceiver.EXTRA_REMINDER_ID, record.id)
            putExtra(ReminderReceiver.EXTRA_REMINDER_TITLE, record.title)
        }
        return PendingIntent.getBroadcast(
            context,
            record.id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun showImmediateReminderNotification(title: String, prefs: LeoPreferences, id: Int = 9999) {
        LeoNotificationChannels.ensureCreated(context)
        val channelId = if (prefs.reminderStyle == ReminderNotificationStyle.HIGH_PRIORITY) {
            LeoNotificationChannels.CHANNEL_REMINDERS_HIGH
        } else {
            LeoNotificationChannels.CHANNEL_REMINDERS_DEFAULT
        }
        val visibility = when (prefs.reminderLockscreenVisibility) {
            LockscreenVisibilityOption.PUBLIC -> NotificationCompat.VISIBILITY_PUBLIC
            LockscreenVisibilityOption.PRIVATE -> NotificationCompat.VISIBILITY_PRIVATE
            LockscreenVisibilityOption.SECRET -> NotificationCompat.VISIBILITY_SECRET
        }
        val tapIntent = PendingIntent.getActivity(
            context,
            id,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val snoozeIntent = PendingIntent.getBroadcast(
            context,
            (id and 0x3FFFFFFF) + 100000,
            Intent(context, ReminderReceiver::class.java).apply {
                action = ReminderReceiver.ACTION_SNOOZE
                putExtra(ReminderReceiver.EXTRA_REMINDER_ID, id)
                putExtra(ReminderReceiver.EXTRA_REMINDER_TITLE, title)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val dismissIntent = PendingIntent.getBroadcast(
            context,
            (id and 0x3FFFFFFF) + 200000,
            Intent(context, ReminderReceiver::class.java).apply {
                action = ReminderReceiver.ACTION_DISMISS
                putExtra(ReminderReceiver.EXTRA_REMINDER_ID, id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_leo_shortcut)
            .setContentTitle("Leo Reminder")
            .setContentText(title)
            .setStyle(NotificationCompat.BigTextStyle().bigText(title))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(visibility)
            .setContentIntent(tapIntent)
            .addAction(0, "Snooze 10m", snoozeIntent)
            .addAction(0, "Done", dismissIntent)
            .setAutoCancel(true)
            .setPriority(
                if (prefs.reminderStyle == ReminderNotificationStyle.HIGH_PRIORITY) {
                    NotificationCompat.PRIORITY_HIGH
                } else {
                    NotificationCompat.PRIORITY_DEFAULT
                }
            )

        if (!prefs.reminderSoundEnabled && !prefs.reminderVibrationEnabled) {
            builder.setSilent(true)
        } else {
            var defaults = 0
            if (prefs.reminderSoundEnabled) defaults = defaults or NotificationCompat.DEFAULT_SOUND
            if (prefs.reminderVibrationEnabled) defaults = defaults or NotificationCompat.DEFAULT_VIBRATE
            builder.setDefaults(defaults)
        }

        val canNotify = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        if (canNotify) {
            runCatching {
                NotificationManagerCompat.from(context).notify(id, builder.build())
            }
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        val id = intent.getIntExtra(EXTRA_REMINDER_ID, 1001)
        val title = intent.getStringExtra(EXTRA_REMINDER_TITLE) ?: "Reminder"
        val action = intent.action

        if (action == ACTION_DISMISS) {
            runCatching { NotificationManagerCompat.from(context).cancel(id) }
            pendingResult.finish()
            return
        }

        val pm = context.getSystemService(PowerManager::class.java)
        val wl = runCatching {
            pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LeoAssistant:ReminderDispatch")?.apply {
                setReferenceCounted(false)
                acquire(10_000L)
            }
        }.getOrNull()

        val app = context.applicationContext as? LeoApplication
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                if (action == ACTION_SNOOZE) {
                    runCatching { NotificationManagerCompat.from(context).cancel(id) }
                    app?.reminderScheduler?.scheduleReminder(
                        title = title,
                        triggerAtEpochMs = System.currentTimeMillis() + 10 * 60_000L
                    )
                } else if (app != null) {
                    val prefs = app.preferencesRepository.preferences.first()
                    app.reminderScheduler.showImmediateReminderNotification(title, prefs, id)
                    app.reminderStore.remove(id)
                }
            } finally {
                runCatching { if (wl?.isHeld == true) wl.release() }
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val EXTRA_REMINDER_ID = "reminder_id"
        const val EXTRA_REMINDER_TITLE = "reminder_title"
        const val ACTION_SNOOZE = "app.leo.assistant.REMINDER_SNOOZE"
        const val ACTION_DISMISS = "app.leo.assistant.REMINDER_DISMISS"
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action !in setOf(
                Intent.ACTION_BOOT_COMPLETED,
                "android.intent.action.QUICKBOOT_POWERON",
                Intent.ACTION_MY_PACKAGE_REPLACED,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED
            )
        ) {
            return
        }
        val pendingResult = goAsync()
        val app = context.applicationContext as? LeoApplication
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                app?.reminderScheduler?.rescheduleAllFromStore()
            } finally {
                pendingResult.finish()
            }
        }
    }
}
