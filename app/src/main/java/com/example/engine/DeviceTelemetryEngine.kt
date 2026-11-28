package com.example.engine

import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import com.example.data.ProtocolProfileEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class TelemetrySnapshot(
    val deviceModel: String = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
    val androidVersion: String = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
    val batteryPercent: Int = 0,
    val batteryTempC: Float = 0f,
    val isCharging: Boolean = false,
    val chargingType: String = "Battery",
    val ramUsedGb: Float = 0f,
    val ramTotalGb: Float = 8f,
    val ramUsagePercent: Int = 0,
    val cpuCores: Int = Runtime.getRuntime().availableProcessors(),
    val cpuCurrentMhz: Int = 0,
    val cpuMaxMhz: Int = 0,
    val storageFreeGb: Float = 0f,
    val storageTotalGb: Float = 0f,
    val networkLabel: String = "Offline",
    val displaySummary: String = "1080×2400 · xxhdpi",
    val flashlightOn: Boolean = false,
    val mediaVolumePercent: Int = 50,
    val dndEnabled: Boolean = false,
    val thermalLabel: String = "Nominal"
)

data class PermissionMatrix(
    val accessibilityEnabled: Boolean,
    val overlayGranted: Boolean,
    val micGranted: Boolean,
    val notificationsGranted: Boolean,
    val dndPolicyGranted: Boolean,
    val writeSettingsGranted: Boolean
) {
    val readyCount: Int
        get() = listOf(
            accessibilityEnabled,
            overlayGranted,
            micGranted,
            notificationsGranted,
            dndPolicyGranted,
            writeSettingsGranted
        ).count { it }
}

/**
 * Real-time Motorola Moto G57 Power hardware telemetry & direct system control engine.
 * Reads authentic Android system metrics (BatteryManager, ActivityManager, sysfs CPU freq, StatFs)
 * and controls flashlight, volume, brightness, DND, and safe local diagnostic commands.
 */
class DeviceTelemetryEngine(private val context: Context) {

    @Volatile
    var isFlashlightOn: Boolean = false
        private set

    private val cachedCpuCores: Int = Runtime.getRuntime().availableProcessors()

    private val cachedCpuMaxMhz: Int by lazy {
        var maxMhz = 0
        for (i in 0 until cachedCpuCores) {
            readSysInt("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq")?.let { khz ->
                if (khz / 1000 > maxMhz) maxMhz = khz / 1000
            }
        }
        maxMhz
    }

    private val cachedTorchCameraId: String? by lazy {
        runCatching {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        }.getOrNull()
    }

    private val cachedDisplaySummary: String by lazy {
        val dm = context.resources.displayMetrics
        "${dm.widthPixels}×${dm.heightPixels} · ${dm.densityDpi}dpi"
    }

    fun captureTelemetry(): TelemetrySnapshot {
        // 1. Battery & Thermals
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val batteryPct = if (level >= 0 && scale > 0) (level * 100) / scale else 0
        val tempTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 300) ?: 300
        val tempC = tempTenths / 10f
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val plugged = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val chargeLabel = when (plugged) {
            BatteryManager.BATTERY_PLUGGED_AC -> "TurboPower AC"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
            else -> if (isCharging) "Charging" else "Discharging"
        }

        // 2. RAM Telemetry
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        val totalGb = memInfo.totalMem / (1024f * 1024f * 1024f)
        val availGb = memInfo.availMem / (1024f * 1024f * 1024f)
        val usedGb = (totalGb - availGb).coerceAtLeast(0f)
        val ramPct = if (totalGb > 0f) ((usedGb / totalGb) * 100).toInt().coerceIn(0, 100) else 0

        // 3. CPU Core Frequencies (safe sysfs readout, max freq cached once)
        val cores = cachedCpuCores
        var curMhzSum = 0
        var curMhzCount = 0
        for (i in 0 until cores) {
            readSysInt("/sys/devices/system/cpu/cpu$i/cpufreq/scaling_cur_freq")?.let { khz ->
                curMhzSum += khz / 1000
                curMhzCount++
            }
        }
        val avgCurMhz = if (curMhzCount > 0) curMhzSum / curMhzCount else 0
        val maxMhz = cachedCpuMaxMhz

        // 4. Storage
        val statFs = StatFs(Environment.getDataDirectory().path)
        val storageTotalGb = statFs.totalBytes / (1024f * 1024f * 1024f)
        val storageFreeGb = statFs.availableBytes / (1024f * 1024f * 1024f)

        // 5. Network
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        val netLabel = when {
            caps == null -> "Offline"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi Online"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "5G/LTE Mobile"
            else -> "Connected"
        }

        // 6. Display metrics (cached)
        val displayStr = cachedDisplaySummary

        // 7. Audio & DND
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val maxVol = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val curVol = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val volPct = ((curVol.toFloat() / maxVol.toFloat()) * 100).toInt()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val dndOn = nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL

        val thermal = when {
            tempC >= 43f -> "HIGH (${tempC}°C)"
            tempC >= 39f -> "Warm (${tempC}°C)"
            else -> "Nominal (${tempC}°C)"
        }

        return TelemetrySnapshot(
            batteryPercent = batteryPct,
            batteryTempC = tempC,
            isCharging = isCharging,
            chargingType = chargeLabel,
            ramUsedGb = usedGb,
            ramTotalGb = totalGb,
            ramUsagePercent = ramPct,
            cpuCores = cores,
            cpuCurrentMhz = avgCurMhz,
            cpuMaxMhz = maxMhz,
            storageFreeGb = storageFreeGb,
            storageTotalGb = storageTotalGb,
            networkLabel = netLabel,
            displaySummary = displayStr,
            flashlightOn = isFlashlightOn,
            mediaVolumePercent = volPct,
            dndEnabled = dndOn,
            thermalLabel = thermal
        )
    }

    fun setFlashlight(enable: Boolean): Pair<Boolean, String> {
        return runCatching {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val torchCameraId = cachedTorchCameraId ?: return false to "No flashlight hardware detected"
            cm.setTorchMode(torchCameraId, enable)
            isFlashlightOn = enable
            MissionStateBus.log("HARDWARE", "Flashlight switched ${if (enable) "ON" else "OFF"}")
            true to "Flashlight ${if (enable) "engaged" else "disengaged"}, sir."
        }.getOrElse {
            false to "Flashlight error: ${it.localizedMessage}"
        }
    }

    fun setMediaVolumePercent(percent: Int): String {
        val clamped = percent.coerceIn(0, 100)
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val maxVol = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val target = ((clamped / 100f) * maxVol).toInt().coerceIn(0, maxVol)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        MissionStateBus.log("HARDWARE", "Media volume set to $clamped%")
        return "Media volume calibrated to $clamped%."
    }

    fun adjustMediaVolume(deltaSteps: Int): String {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val direction = if (deltaSteps >= 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        repeat(kotlin.math.abs(deltaSteps).coerceIn(1, 5)) {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)
        }
        val maxVol = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val pct = (audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100) / maxVol
        return "Media volume adjusted to $pct%."
    }

    fun setScreenBrightnessPercent(percent: Int): Pair<Boolean, String> {
        if (!Settings.System.canWrite(context)) {
            return false to "Grant 'Modify System Settings' in Telemetry tab to adjust screen brightness."
        }
        val clamped = percent.coerceIn(5, 100)
        val value = ((clamped / 100f) * 255f).toInt().coerceIn(12, 255)
        return runCatching {
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            )
            Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, value)
            MissionStateBus.log("HARDWARE", "Display brightness set to $clamped%")
            true to "Display brightness calibrated to $clamped%."
        }.getOrElse {
            false to "Brightness write failed: ${it.localizedMessage}"
        }
    }

    fun setDoNotDisturb(enable: Boolean): Pair<Boolean, String> {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.isNotificationPolicyAccessGranted) {
            return false to "Grant Do Not Disturb access in Telemetry tab for automatic DND control."
        }
        return runCatching {
            nm.setInterruptionFilter(
                if (enable) NotificationManager.INTERRUPTION_FILTER_PRIORITY
                else NotificationManager.INTERRUPTION_FILTER_ALL
            )
            MissionStateBus.log("HARDWARE", "Do Not Disturb set ${if (enable) "ON" else "OFF"}")
            true to "Do Not Disturb ${if (enable) "engaged" else "disengaged"}."
        }.getOrElse {
            false to "DND failed: ${it.localizedMessage}"
        }
    }

    fun applyStarkProtocol(protocol: ProtocolProfileEntity): List<String> {
        val notes = mutableListOf<String>()
        val (dndOk, dndMsg) = setDoNotDisturb(protocol.enableDnd)
        if (dndOk) notes.add(dndMsg)

        if (protocol.mediaVolumePercent >= 0) {
            notes.add(setMediaVolumePercent(protocol.mediaVolumePercent))
        }
        if (protocol.brightnessPercent in 1..100) {
            val (bOk, bMsg) = setScreenBrightnessPercent(protocol.brightnessPercent)
            if (bOk) notes.add(bMsg)
        }
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.isNotificationPolicyAccessGranted) {
            runCatching {
                audio.ringerMode = if (protocol.ringerMuted) {
                    AudioManager.RINGER_MODE_SILENT
                } else {
                    AudioManager.RINGER_MODE_NORMAL
                }
            }
        }
        MissionStateBus.log("PROTOCOL", "Activated ${protocol.name}: ${notes.joinToString(" | ")}")
        return notes
    }

    /**
     * Runs safe, whitelisted read-only Android diagnostic shell commands inside the Device Command Deck.
     */
    suspend fun runDiagnosticShellCommand(rawCommand: String): String = withContext(Dispatchers.IO) {
        val cmd = rawCommand.trim()
        if (cmd.isBlank()) return@withContext "Enter a diagnostic command (e.g. uname -a, uptime, df -h, getprop ro.product.model)."
        val tokens = cmd.split(WHITESPACE_REGEX)
        val firstToken = tokens.firstOrNull()?.lowercase().orEmpty()
        if (firstToken !in ALLOWED_SHELL_COMMANDS) {
            return@withContext "Blocked for device safety. Allowed diagnostic utilities: ${ALLOWED_SHELL_COMMANDS.joinToString(", ")}"
        }
        return@withContext runCatching {
            val safeTokens = if (firstToken == "ping" && "-c" !in tokens) {
                listOf("ping", "-c", "2") + tokens.drop(1)
            } else {
                tokens
            }
            val process = ProcessBuilder(safeTokens)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().readText().trim()
            process.waitFor()
            output.ifBlank { "(Command completed with empty output)" }.take(3000)
        }.getOrElse {
            "Execution error: ${it.localizedMessage}"
        }
    }

    private fun readSysInt(path: String): Int? = runCatching {
        File(path).takeIf { it.exists() && it.canRead() }?.readText()?.trim()?.toIntOrNull()
    }.getOrNull()

    companion object {
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val ALLOWED_SHELL_COMMANDS = setOf("uname", "uptime", "df", "getprop", "ping", "date", "id", "free", "pm", "dumpsys")
    }
}
