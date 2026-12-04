package app.leo.assistant.commands.device

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale

data class TorchActionResult(
    val success: Boolean,
    val message: String,
    val hardwareStrengthUsed: Boolean = false
)

class FlashlightController(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cameraManager = context.getSystemService(CameraManager::class.java)
    private val _isTorchOn = MutableStateFlow(false)
    val isTorchOn: StateFlow<Boolean> = _isTorchOn.asStateFlow()
    @Volatile
    private var backFlashCameraId: String? = null

    init {
        scope.launch {
            backFlashCameraId = findFlashCamera()?.first
            val mgr = cameraManager
            val targetId = backFlashCameraId
            if (mgr != null && targetId != null) {
                runCatching {
                    mgr.registerTorchCallback(
                        object : CameraManager.TorchCallback() {
                            override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                                if (cameraId == targetId) {
                                    _isTorchOn.value = enabled
                                }
                            }

                            override fun onTorchModeUnavailable(cameraId: String) {
                                if (cameraId == targetId) {
                                    _isTorchOn.value = false
                                }
                            }
                        },
                        Handler(Looper.getMainLooper())
                    )
                }
            }
        }
    }

    fun toggleTorch(): TorchActionResult = setTorch(!_isTorchOn.value)

    private fun findFlashCamera(): Pair<String, CameraCharacteristics>? {
        val mgr = cameraManager ?: return null
        for (id in mgr.cameraIdList) {
            val chars = runCatching { mgr.getCameraCharacteristics(id) }.getOrNull() ?: continue
            val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            val facing = chars.get(CameraCharacteristics.LENS_FACING)
            if (hasFlash && facing == CameraCharacteristics.LENS_FACING_BACK) {
                return id to chars
            }
        }
        for (id in mgr.cameraIdList) {
            val chars = runCatching { mgr.getCameraCharacteristics(id) }.getOrNull() ?: continue
            if (chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true) {
                return id to chars
            }
        }
        return null
    }

    fun isAvailable(): Boolean = findFlashCamera() != null

    fun supportsStrengthLevels(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        val (_, chars) = findFlashCamera() ?: return false
        val max = chars.get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) ?: 1
        return max > 1
    }

    fun setTorch(enabled: Boolean): TorchActionResult {
        val mgr = cameraManager ?: return TorchActionResult(false, "Camera hardware service is unavailable.")
        val (id, _) = findFlashCamera() ?: return TorchActionResult(false, "This device does not have a usable flashlight.")
        return runCatching {
            mgr.setTorchMode(id, enabled)
            _isTorchOn.value = enabled
            TorchActionResult(true, if (enabled) "Flashlight on." else "Flashlight off.")
        }.getOrElse { err ->
            TorchActionResult(false, "Could not change flashlight state: ${err.message ?: "hardware busy"}")
        }
    }

    fun setTorchMax(): TorchActionResult {
        val mgr = cameraManager ?: return TorchActionResult(false, "Camera hardware service is unavailable.")
        val (id, chars) = findFlashCamera() ?: return TorchActionResult(false, "This device does not have a usable flashlight.")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val max = chars.get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) ?: 1
            if (max > 1) {
                return runCatching {
                    mgr.turnOnTorchWithStrengthLevel(id, max)
                    TorchActionResult(
                        success = true,
                        message = "Flashlight set to maximum brightness (level $max of $max).",
                        hardwareStrengthUsed = true
                    )
                }.getOrElse {
                    setTorch(true)
                }
            }
        }
        val res = setTorch(true)
        return if (res.success) {
            res.copy(message = "Flashlight turned on (variable hardware torch strength is not supported on this device).")
        } else res
    }

    fun setTorchPercent(percent: Int): TorchActionResult {
        val mgr = cameraManager ?: return TorchActionResult(false, "Camera hardware service is unavailable.")
        val (id, chars) = findFlashCamera() ?: return TorchActionResult(false, "This device does not have a usable flashlight.")
        val clamped = percent.coerceIn(0, 100)
        if (clamped == 0) return setTorch(false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val max = chars.get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) ?: 1
            if (max > 1) {
                val level = ((clamped / 100f) * max).toInt().coerceIn(1, max)
                return runCatching {
                    mgr.turnOnTorchWithStrengthLevel(id, level)
                    TorchActionResult(
                        success = true,
                        message = "Flashlight brightness set to $clamped% (level $level of $max).",
                        hardwareStrengthUsed = true
                    )
                }.getOrElse { setTorch(true) }
            }
        }
        val fallback = setTorch(true)
        return if (fallback.success) {
            fallback.copy(message = "Flashlight turned on (hardware brightness levels are not exposed on this device).")
        } else fallback
    }
}

class AudioVolumeController(private val context: Context) {

    private val audioManager = context.getSystemService(AudioManager::class.java)
    private var previousMusicVolume: Int? = null

    fun adjustMediaVolume(raise: Boolean): String {
        val am = audioManager ?: return "Audio service unavailable."
        val dir = if (raise) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI)
        val pct = currentMediaPercent()
        return "Volume $pct%."
    }

    fun setMediaVolumePercent(percent: Int): String {
        val am = audioManager ?: return "Audio service unavailable."
        val clamped = percent.coerceIn(0, 100)
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val current = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        if (current > 0) previousMusicVolume = current
        val target = ((clamped / 100f) * max).toInt().coerceIn(0, max)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, target, AudioManager.FLAG_SHOW_UI)
        return "Media volume set to ${currentMediaPercent()}%."
    }

    fun muteMedia(): String {
        val am = audioManager ?: return "Audio service unavailable."
        val current = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        if (current > 0) {
            previousMusicVolume = current
        }
        am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, AudioManager.FLAG_SHOW_UI)
        return "Media audio muted."
    }

    fun restorePreviousVolume(): String {
        val am = audioManager ?: return "Audio service unavailable."
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val target = (previousMusicVolume ?: (max / 2).coerceAtLeast(1)).coerceIn(1, max)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, target, AudioManager.FLAG_SHOW_UI)
        return "Media volume restored to ${currentMediaPercent()}%."
    }

    fun currentMediaPercent(): Int {
        val am = audioManager ?: return 0
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        return ((cur * 100f) / max).toInt().coerceIn(0, 100)
    }
}

class DndController(private val context: Context) {

    private val notificationManager = context.getSystemService(NotificationManager::class.java)

    fun hasPolicyAccess(): Boolean = notificationManager?.isNotificationPolicyAccessGranted == true

    fun setDndEnabled(enabled: Boolean): Pair<Boolean, String> {
        val nm = notificationManager ?: return false to "Notification service unavailable."
        if (!nm.isNotificationPolicyAccessGranted) {
            return false to "Do Not Disturb access is not granted."
        }
        val filter = if (enabled) {
            NotificationManager.INTERRUPTION_FILTER_PRIORITY
        } else {
            NotificationManager.INTERRUPTION_FILTER_ALL
        }
        nm.setInterruptionFilter(filter)
        return true to if (enabled) "Do Not Disturb turned on." else "Do Not Disturb turned off."
    }
}

class BrightnessController(private val context: Context) {

    fun canWriteSettings(): Boolean = Settings.System.canWrite(context)

    fun adjustBrightness(deltaPercent: Int): Pair<Boolean, String> {
        if (!Settings.System.canWrite(context)) {
            return false to "Modify System Settings permission is needed to change brightness directly."
        }
        val resolver = context.contentResolver
        val current = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 128)
        val currentPct = ((current * 100f) / 255f).toInt().coerceIn(0, 100)
        return setBrightnessPercent(currentPct + deltaPercent)
    }

    fun setBrightnessPercent(percent: Int): Pair<Boolean, String> {
        if (!Settings.System.canWrite(context)) {
            return false to "Modify System Settings permission is needed to set brightness directly."
        }
        val clamped = percent.coerceIn(5, 100)
        val raw = ((clamped / 100f) * 255f).toInt().coerceIn(10, 255)
        val resolver = context.contentResolver
        return runCatching {
            Settings.System.putInt(
                resolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            )
            Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, raw)
            true to "Screen brightness set to $clamped%."
        }.getOrElse {
            false to "System prevented modifying brightness (${it.message ?: "OEM restriction"})."
        }
    }
}

data class BatteryStatus(
    val percent: Int,
    val isCharging: Boolean,
    val chargingSource: String,
    val temperatureC: Float
)

class BatteryInfoProvider(private val context: Context) {

    fun readBatteryStatus(): BatteryStatus? {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return null
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val pct = if (level >= 0) (level * 100) / scale else 0
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val source = when (plugged) {
            BatteryManager.BATTERY_PLUGGED_AC -> "AC charger"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
            else -> "Battery"
        }
        val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
        return BatteryStatus(pct, charging, source, tempTenths / 10f)
    }

    fun deviceSummary(): String {
        val bat = readBatteryStatus()
        val batStr = if (bat != null) {
            val chg = if (bat.isCharging) "charging via ${bat.chargingSource}" else "discharging"
            "${bat.percent}% ($chg, ${String.format(Locale.US, "%.1f", bat.temperatureC)}°C)"
        } else {
            "unavailable"
        }
        return "Device: ${Build.MANUFACTURER} ${Build.MODEL} • Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) • Battery: $batStr"
    }
}

class SystemSettingsLauncher(private val context: Context) {

    fun openWifiPanel(): Pair<Boolean, String> {
        val panelIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Intent(Settings.Panel.ACTION_WIFI)
        } else {
            Intent(Settings.ACTION_WIFI_SETTINGS)
        }
        return launchWithFallback(
            primary = panelIntent,
            fallback = Intent(Settings.ACTION_WIFI_SETTINGS),
            successMsg = "Opened Wi-Fi settings (Android requires manual toggle for Wi-Fi)."
        )
    }

    fun openBluetoothSettings(): Pair<Boolean, String> =
        launchSimple(Intent(Settings.ACTION_BLUETOOTH_SETTINGS), "Opened Bluetooth settings.")

    fun openAirplaneModeSettings(): Pair<Boolean, String> =
        launchSimple(
            Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS),
            "Opened Airplane Mode settings (Android does not allow third-party apps to toggle Airplane Mode directly)."
        )

    fun openDisplaySettings(): Pair<Boolean, String> =
        launchSimple(Intent(Settings.ACTION_DISPLAY_SETTINGS), "Opened Display settings.")

    fun openSoundSettings(): Pair<Boolean, String> =
        launchSimple(Intent(Settings.ACTION_SOUND_SETTINGS), "Opened Sound & vibration settings.")

    fun openMainSettings(): Pair<Boolean, String> =
        launchSimple(Intent(Settings.ACTION_SETTINGS), "Opened device Settings.")

    fun openSystemCamera(): Pair<Boolean, String> =
        launchSimple(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA), "Opened Camera.")

    private fun launchSimple(intent: Intent, msg: String): Pair<Boolean, String> {
        val ready = intent.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        return if (ready.resolveActivity(context.packageManager) != null) {
            runCatching {
                context.startActivity(ready)
                true to msg
            }.getOrElse { false to "Could not launch system screen: ${it.message}" }
        } else {
            false to "No compatible system activity found."
        }
    }

    private fun launchWithFallback(primary: Intent, fallback: Intent, successMsg: String): Pair<Boolean, String> {
        val p = primary.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        if (p.resolveActivity(context.packageManager) != null) {
            val ok = runCatching { context.startActivity(p); true }.getOrDefault(false)
            if (ok) return true to successMsg
        }
        return launchSimple(fallback, successMsg)
    }
}
