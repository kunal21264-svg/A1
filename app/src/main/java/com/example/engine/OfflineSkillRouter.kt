package com.example.engine

import com.example.data.MayaRepository
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class OfflineSkillResult(
    val handled: Boolean,
    val replyText: String = "",
    val badge: String = "OFFLINE SKILL · 0ms",
    val launchAutonomousGoal: String? = null,
    val explainLiveScreenQuery: String? = null
)

/**
 * Zero-Latency Offline Stark Skill Router + Smart Live Screen Control Dispatcher.
 * Handles 0ms hardware/telemetry/app skills locally AND routes any live screen explanation
 * or physical UI control intent directly to the Autonomous Human-Hand Engine.
 */
class OfflineSkillRouter(
    private val telemetry: DeviceTelemetryEngine,
    private val appResolver: FuzzyAppResolver,
    private val repository: MayaRepository
) {
    suspend fun tryHandle(rawInput: String, myPackageName: String = ""): OfflineSkillResult {
        val text = rawInput.trim()
        val lower = text.lowercase()

        // 1. Instant voice/text abort commands
        if (lower in ABORT_COMMANDS) {
            MissionStateBus.triggerInstantAbort("Voice/Text Command")
            return OfflineSkillResult(true, "Standing down immediately, sir.")
        }

        // 2. Explicit Live Screen Explanation requests
        if (EXPLAIN_SCREEN_REGEX.matches(lower)) {
            return OfflineSkillResult(
                handled = true,
                replyText = "Scanning your live screen now, sir.",
                badge = "LIVE VISION",
                explainLiveScreenQuery = text
            )
        }

        // 3. Time & Date
        if (TIME_DATE_REGEX.matches(lower)) {
            val now = DATE_FORMAT.get()!!.format(Date())
            return OfflineSkillResult(true, "It is currently $now, sir.")
        }

        // 4. Hardware Telemetry readout
        if (TELEMETRY_REGEX.matches(lower) &&
            !lower.contains("open ") && !lower.contains("search ") && !lower.contains("tap ") && !lower.contains("click ")
        ) {
            val t = telemetry.captureTelemetry()
            val cpuStr = if (t.cpuCurrentMhz > 0) "${t.cpuCurrentMhz} MHz" else "${t.cpuCores} cores active"
            return OfflineSkillResult(
                true,
                "Moto G57 Power telemetry: Battery ${t.batteryPercent}% (${t.chargingType}, ${t.batteryTempC}°C). " +
                    "RAM ${"%.1f".format(t.ramUsedGb)} / ${"%.1f".format(t.ramTotalGb)} GB (${t.ramUsagePercent}%). " +
                    "CPU $cpuStr · Storage ${"%.1f".format(t.storageFreeGb)} GB free · ${t.networkLabel}."
            )
        }

        // 5. Flashlight control
        if (lower.contains("flashlight") || lower.contains("torch")) {
            val enable = !lower.contains("off") && !lower.contains("disable")
            val (_, msg) = telemetry.setFlashlight(enable)
            return OfflineSkillResult(true, msg)
        }

        // 6. Volume control
        if (lower.contains("volume")) {
            val pctMatch = VOLUME_PCT_REGEX.find(lower)
            val msg = when {
                lower.contains("mute") || lower.contains("zero") -> telemetry.setMediaVolumePercent(0)
                lower.contains("max") || lower.contains("full") -> telemetry.setMediaVolumePercent(100)
                pctMatch != null -> telemetry.setMediaVolumePercent(pctMatch.groupValues[1].toInt())
                lower.contains("up") || lower.contains("increase") -> telemetry.adjustMediaVolume(2)
                lower.contains("down") || lower.contains("decrease") || lower.contains("lower") -> telemetry.adjustMediaVolume(-2)
                else -> null
            }
            if (msg != null) return OfflineSkillResult(true, msg)
        }

        // 7. Brightness control
        if (lower.contains("brightness")) {
            val pctMatch = NUMBER_REGEX.find(lower)
            val target = when {
                pctMatch != null -> pctMatch.groupValues[1].toInt()
                lower.contains("max") || lower.contains("full") -> 100
                lower.contains("low") || lower.contains("dim") -> 25
                else -> null
            }
            if (target != null) {
                val (_, msg) = telemetry.setScreenBrightnessPercent(target)
                return OfflineSkillResult(true, msg)
            }
        }

        // 8. Stark Protocol activation
        if (lower.contains("mode") || lower.contains("protocol") || lower.contains("thermal rescue")) {
            val protocols = repository.getProtocolsOnce()
            val matched = protocols.firstOrNull { p ->
                lower.contains(p.name.lowercase()) ||
                    (p.id == "stealth_quiet" && lower.contains("stealth")) ||
                    (p.id == "game_fps" && (lower.contains("fps") || lower.contains("gaming mode"))) ||
                    (p.id == "deep_focus_dev" && (lower.contains("focus") || lower.contains("dev mode"))) ||
                    (p.id == "normal_daily" && lower.contains("normal")) ||
                    (p.id == "thermal_rescue" && lower.contains("thermal rescue")) ||
                    (p.id == "morning_briefing" && lower.contains("morning"))
            }
            if (matched != null) {
                val notes = telemetry.applyStarkProtocol(matched)
                repository.setActiveProtocolId(matched.id)
                val detail = notes.joinToString(" ").ifBlank { "Profile calibrated." }
                return OfflineSkillResult(true, "${matched.name} activated, sir. $detail")
            }
        }

        // 9. Detect UI Control / Multi-Step Autonomous Hand Actions across ANY screen!
        val isMultiStep = lower.contains(" and ") || lower.contains(" then ") ||
            ACTION_VERBS.any { lower.contains(it) }

        val openPrefix = OPEN_PREFIX_REGEX.find(lower)
        if (openPrefix != null && !isMultiStep) {
            val targetApp = openPrefix.groupValues[2].trim()
            val res = appResolver.launchAppByName(targetApp)
            if (res.launched) {
                val typoNote = if (res.resolvedName.lowercase() != targetApp) " (resolved from \"$targetApp\")" else ""
                return OfflineSkillResult(true, "Launching ${res.resolvedName}$typoNote, sir.")
            }
        }

        val activeExternalApp = MissionStateBus.foregroundPackage.value.let { fg ->
            fg.isNotBlank() && myPackageName.isNotBlank() && fg != myPackageName
        }

        if (isMultiStep || (activeExternalApp && (lower.startsWith("do ") || lower.startsWith("hit ") || lower.startsWith("go ")))) {
            return OfflineSkillResult(
                handled = true,
                replyText = "Engaging live screen human-hand control for: \"$text\"",
                badge = "AUTONOMOUS HAND",
                launchAutonomousGoal = text
            )
        }

        return OfflineSkillResult(handled = false)
    }

    companion object {
        private val ABORT_COMMANDS = setOf("stop", "quiet", "shut up", "abort", "cancel mission", "stop maya")
        private val EXPLAIN_SCREEN_REGEX = Regex(".*(explain.*screen|what.?s on my screen|see my screen|read my screen|look at my screen|what am i looking at|what is this on screen).*")
        private val TIME_DATE_REGEX = Regex(".*(what time|current time|tell me the time|what is the date|today'?s date).*")
        private val TELEMETRY_REGEX = Regex(".*(battery|ram|memory|cpu|temp|temperature|telemetry|system status|hardware status).*")
        private val VOLUME_PCT_REGEX = Regex("(\\d{1,3})\\s*%?")
        private val NUMBER_REGEX = Regex("(\\d{1,3})")
        private val OPEN_PREFIX_REGEX = Regex("^(open|launch|start|run)\\s+(.+)$")
        private val ACTION_VERBS = listOf(
            "tap ", "click ", "press ", "scroll ", "swipe ", "type ", "search ", "mute ",
            "unmute ", "send ", "reply ", "play ", "pause ", "select ", "like ", "subscribe",
            "follow ", "turn on ", "turn off ", "go back", "close this", "open settings",
            "one by one", "mute all", "message ", "find ", "control ", "fix this"
        )
        private val DATE_FORMAT = object : ThreadLocal<SimpleDateFormat>() {
            override fun initialValue(): SimpleDateFormat =
                SimpleDateFormat("EEEE, MMMM d · h:mm a", Locale.US)
        }
    }
}
