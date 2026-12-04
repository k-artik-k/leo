package app.leo.assistant.commands.productivity

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.provider.AlarmClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

class ClockAlarmExecutor(private val context: Context) {

    private val knownClockPackages = listOf(
        "com.google.android.deskclock",
        "com.transsion.deskclock",
        "com.android.deskclock",
        "com.mediatek.deskclock",
        "com.sec.android.app.clockpackage"
    )

    private fun resolveClockHandler(intent: Intent): String? {
        val pm = context.packageManager
        val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(
                intent,
                android.content.pm.PackageManager.ResolveInfoFlags.of(
                    android.content.pm.PackageManager.MATCH_DEFAULT_ONLY.toLong()
                )
            )
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
        }
        val first = list.firstOrNull() ?: return null
        return first.loadLabel(pm).toString().ifBlank { "Clock" }
    }

    private fun fallbackOpenClockPackage(): String? {
        val pm = context.packageManager
        for (pkg in knownClockPackages) {
            val launch = pm.getLaunchIntentForPackage(pkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (launch != null) {
                val ok = runCatching { context.startActivity(launch); true }.getOrDefault(false)
                if (ok) return pkg
            }
        }
        return null
    }

    private fun launchClockActionWithSkipUiFallback(
        baseIntent: Intent,
        skipUiSuccessMsg: String,
        uiFallbackMsg: String
    ): Pair<Boolean, String>? {
        val candidates = listOf(baseIntent) + knownClockPackages.map { pkg ->
            Intent(baseIntent).setPackage(pkg)
        }
        // First try silent/skip-UI scheduling, then retry with skipUi = false so OEM Clock opens pre-filled
        for (skipUi in listOf(true, false)) {
            for (candidate in candidates) {
                val attempt = Intent(candidate).apply {
                    putExtra(AlarmClock.EXTRA_SKIP_UI, skipUi)
                }
                if (skipUi && resolveClockHandler(attempt) == null && candidate.`package` == null) continue
                if (runCatching { context.startActivity(attempt); true }.getOrDefault(false)) {
                    return true to (if (skipUi) skipUiSuccessMsg else uiFallbackMsg)
                }
            }
        }
        return null
    }

    fun setAlarm(hour24: Int, minute: Int, label: String?): Pair<Boolean, String> {
        val formattedTime = format12h(hour24, minute)
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour24.coerceIn(0, 23))
            putExtra(AlarmClock.EXTRA_MINUTES, minute.coerceIn(0, 59))
            if (!label.isNullOrBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        launchClockActionWithSkipUiFallback(
            baseIntent = intent,
            skipUiSuccessMsg = "Alarm set for $formattedTime.",
            uiFallbackMsg = "Confirm $formattedTime alarm in Clock."
        )?.let { return it }

        return if (fallbackOpenClockPackage() != null) {
            true to "Opened Clock for $formattedTime."
        } else {
            false to "No Clock app found."
        }
    }

    fun setTimer(seconds: Int, label: String?): Pair<Boolean, String> {
        val safeSeconds = seconds.coerceAtLeast(1)
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, safeSeconds)
            if (!label.isNullOrBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        launchClockActionWithSkipUiFallback(
            baseIntent = intent,
            skipUiSuccessMsg = "Timer set.",
            uiFallbackMsg = "Opened Clock timer."
        )?.let { return it }
        return false to "No Clock app found."
    }

    fun dismissOrShowTimers(): Pair<Boolean, String> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val dismissIntent = Intent(AlarmClock.ACTION_DISMISS_TIMER).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (resolveClockHandler(dismissIntent) != null &&
                runCatching { context.startActivity(dismissIntent); true }.getOrDefault(false)
            ) {
                return true to "Opened Clock to dismiss timer."
            }
        }
        val showTimers = Intent(AlarmClock.ACTION_SHOW_TIMERS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (resolveClockHandler(showTimers) != null &&
            runCatching { context.startActivity(showTimers); true }.getOrDefault(false)
        ) {
            return true to "Opened Clock timers."
        }
        return if (fallbackOpenClockPackage() != null) {
            true to "Opened Clock."
        } else {
            false to "No Clock app found."
        }
    }

    fun openAlarms(): Pair<Boolean, String> {
        val intent = Intent(AlarmClock.ACTION_SHOW_ALARMS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (resolveClockHandler(intent) != null &&
            runCatching { context.startActivity(intent); true }.getOrDefault(false)
        ) {
            return true to "Opened alarms."
        }
        return if (fallbackOpenClockPackage() != null) {
            true to "Opened Clock."
        } else {
            false to "No Clock app available."
        }
    }

    private fun format12h(hour24: Int, minute: Int): String {
        val period = if (hour24 >= 12) "PM" else "AM"
        val h12 = when {
            hour24 == 0 -> 12
            hour24 > 12 -> hour24 - 12
            else -> hour24
        }
        return String.format(Locale.US, "%d:%02d %s", h12, minute, period)
    }
}

data class StopwatchState(
    val isRunning: Boolean = false,
    val accumulatedMs: Long = 0L,
    val startedAtElapsedMs: Long = 0L,
    val lapsMs: List<Long> = emptyList()
) {
    fun currentElapsedMs(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Long =
        if (isRunning) accumulatedMs + (nowElapsedMs - startedAtElapsedMs).coerceAtLeast(0L) else accumulatedMs
}

class StopwatchManager {
    private val _state = MutableStateFlow(StopwatchState())
    val state: StateFlow<StopwatchState> = _state.asStateFlow()

    fun start(): String {
        val cur = _state.value
        if (cur.isRunning) return "Stopwatch is already running at ${formatMs(cur.currentElapsedMs())}."
        _state.value = cur.copy(isRunning = true, startedAtElapsedMs = SystemClock.elapsedRealtime())
        return if (cur.accumulatedMs > 0L) {
            "Stopwatch resumed at ${formatMs(cur.accumulatedMs)}."
        } else {
            "Stopwatch started."
        }
    }

    fun stop(): String {
        val cur = _state.value
        val elapsed = cur.currentElapsedMs()
        if (!cur.isRunning && elapsed == 0L) return "Stopwatch is not running."
        _state.value = cur.copy(isRunning = false, accumulatedMs = elapsed)
        return "Stopwatch stopped at ${formatMs(elapsed)}."
    }

    fun lap(): String {
        val cur = _state.value
        val elapsed = cur.currentElapsedMs()
        if (!cur.isRunning && elapsed == 0L) return "Start the stopwatch first before recording a lap."
        val nextLaps = cur.lapsMs + elapsed
        _state.value = cur.copy(lapsMs = nextLaps)
        return "Lap ${nextLaps.size} recorded at ${formatMs(elapsed)}."
    }

    fun reset(): String {
        _state.value = StopwatchState()
        return "Stopwatch reset to 00:00.0."
    }

    companion object {
        fun formatMs(ms: Long): String {
            val totalTenths = ms / 100L
            val tenths = totalTenths % 10
            val totalSeconds = totalTenths / 10
            val seconds = totalSeconds % 60
            val minutes = (totalSeconds / 60) % 60
            val hours = totalSeconds / 3600
            return if (hours > 0) {
                String.format(Locale.US, "%d:%02d:%02d.%d", hours, minutes, seconds, tenths)
            } else {
                String.format(Locale.US, "%02d:%02d.%d", minutes, seconds, tenths)
            }
        }
    }
}
