package com.example.engine

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import com.example.data.MayaRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.min

data class InstalledAppEntry(
    val appName: String,
    val packageName: String,
    val normalizedName: String
)

data class AppResolutionResult(
    val matched: Boolean,
    val query: String,
    val resolvedName: String,
    val packageName: String,
    val confidence: Float,
    val launched: Boolean = false,
    val note: String = ""
)

/**
 * Universal Fuzzy Android App & System Shortcut Resolver.
 * Resolves phonetic misspellings ("whatapp" -> WhatsApp, "telegame" -> Telegram, "chrone" -> Chrome),
 * abbreviations ("yt", "insta", "calc"), and user-saved Room nicknames.
 */
class FuzzyAppResolver(
    private val context: Context,
    private val repository: MayaRepository
) {
    @Volatile
    private var cachedApps: List<InstalledAppEntry> = emptyList()

    fun refreshInstalledApps(): List<InstalledAppEntry> {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolved = pm.queryIntentActivities(mainIntent, PackageManager.MATCH_ALL)
        val apps = resolved.mapNotNull { info ->
            val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
            val label = info.loadLabel(pm)?.toString()?.trim().orEmpty()
            if (label.isBlank()) return@mapNotNull null
            InstalledAppEntry(
                appName = label,
                packageName = pkg,
                normalizedName = normalize(label)
            )
        }.distinctBy { it.packageName }.sortedBy { it.appName.lowercase() }
        cachedApps = apps
        return apps
    }

    suspend fun resolveApp(rawQuery: String): AppResolutionResult {
        val cleaned = normalize(rawQuery)
        if (cleaned.isBlank()) {
            return AppResolutionResult(false, rawQuery, "", "", 0f, note = "Empty app name")
        }

        val apps = cachedApps.ifEmpty {
            withContext(Dispatchers.IO) { refreshInstalledApps() }
        }

        // 1. Check custom user nicknames saved in Room SQLite first
        val customNicknames = repository.getAppNicknames()
        var effectiveQuery = cleaned
        for (nick in customNicknames) {
            val normKey = normalize(nick.keyTitle)
            if (normKey == cleaned || cleaned.contains(normKey)) {
                effectiveQuery = normalize(nick.content)
                break
            }
        }

        // 2. O(1) lookup in built-in phonetic typo alias table
        ALIAS_TO_CANONICAL[effectiveQuery]?.let { canonical ->
            effectiveQuery = canonical
        }

        // 3. Exact or substring match against installed apps
        apps.firstOrNull { it.normalizedName == effectiveQuery }?.let { exact ->
            return AppResolutionResult(true, rawQuery, exact.appName, exact.packageName, 1.0f, note = "Exact match")
        }
        apps.firstOrNull {
            it.normalizedName.contains(effectiveQuery) ||
                effectiveQuery.contains(it.normalizedName) ||
                it.packageName.lowercase().contains(effectiveQuery.replace(" ", ""))
        }?.let { sub ->
            return AppResolutionResult(true, rawQuery, sub.appName, sub.packageName, 0.92f, note = "Alias/Substring match")
        }

        // 4. Fuzzy Levenshtein similarity across installed apps + canonical aliases
        var bestApp: InstalledAppEntry? = null
        var bestScore = 0f

        for (app in apps) {
            val scoreDirect = similarity(effectiveQuery, app.normalizedName)
            val scorePkg = similarity(effectiveQuery, app.packageName.substringAfterLast('.').lowercase())
            val bestHere = maxOf(scoreDirect, scorePkg)
            if (bestHere > bestScore) {
                bestScore = bestHere
                bestApp = app
            }
        }

        if (bestApp != null && bestScore >= 0.56f) {
            return AppResolutionResult(
                matched = true,
                query = rawQuery,
                resolvedName = bestApp.appName,
                packageName = bestApp.packageName,
                confidence = bestScore,
                note = "Fuzzy typo corrected (${(bestScore * 100).toInt()}%)"
            )
        }

        return AppResolutionResult(
            matched = false,
            query = rawQuery,
            resolvedName = effectiveQuery,
            packageName = "",
            confidence = bestScore,
            note = "App '$rawQuery' not found among ${apps.size} installed apps"
        )
    }

    suspend fun launchAppByName(rawQuery: String): AppResolutionResult {
        val cleaned = normalize(rawQuery)
        // Handle Android Settings deep-links cleanly even if Settings isn't in standard launcher query
        if (cleaned in listOf("settings", "setings", "wifi settings", "bluetooth settings", "battery settings")) {
            val action = when {
                cleaned.contains("wifi") -> Settings.ACTION_WIFI_SETTINGS
                cleaned.contains("bluetooth") -> Settings.ACTION_BLUETOOTH_SETTINGS
                cleaned.contains("battery") -> Intent.ACTION_POWER_USAGE_SUMMARY
                else -> Settings.ACTION_SETTINGS
            }
            val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return runCatching {
                context.startActivity(intent)
                MissionStateBus.log("APP_RESOLVER", "Opened Android system screen: $action")
                AppResolutionResult(true, rawQuery, "Settings", "com.android.settings", 1f, launched = true, note = "System intent launched")
            }.getOrElse {
                AppResolutionResult(false, rawQuery, "Settings", "", 0f, launched = false, note = it.message ?: "Failed")
            }
        }

        val res = resolveApp(rawQuery)
        if (!res.matched) return res

        val launchIntent = context.packageManager.getLaunchIntentForPackage(res.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            ?: return res.copy(launched = false, note = "No launchable Activity for ${res.packageName}")

        return runCatching {
            context.startActivity(launchIntent)
            MissionStateBus.log("APP_RESOLVER", "Resolved '$rawQuery' -> ${res.resolvedName} (${res.packageName})")
            res.copy(launched = true)
        }.getOrElse {
            res.copy(launched = false, note = "Launch failed: ${it.localizedMessage}")
        }
    }

    fun openUrlInBrowser(url: String): Boolean {
        val safeUrl = if (url.startsWith("http://") || url.startsWith("https://")) url else "https://$url"
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun normalize(input: String): String =
        input.lowercase()
            .replace(NON_ALPHA_REGEX, " ")
            .replace(WHITESPACE_REGEX, " ")
            .trim()

    private fun similarity(a: String, b: String): Float {
        if (a.isEmpty() || b.isEmpty()) return 0f
        if (a == b) return 1f
        val maxLen = maxOf(a.length, b.length)
        // Quick length-difference lower bound pruning (cannot exceed 0.56f if length gap > 45%)
        if (abs(a.length - b.length).toFloat() / maxLen.toFloat() > 0.45f) return 0f
        val dist = levenshtein(a, b)
        return 1f - (dist.toFloat() / maxLen.toFloat())
    }

    private fun levenshtein(lhs: String, rhs: String): Int {
        val m = lhs.length
        val n = rhs.length
        val dp = IntArray(n + 1) { it }
        for (i in 1..m) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..n) {
                val temp = dp[j]
                val cost = if (lhs[i - 1] == rhs[j - 1]) 0 else 1
                dp[j] = min(min(dp[j] + 1, dp[j - 1] + 1), prev + cost)
                prev = temp
            }
        }
        return dp[n]
    }

    companion object {
        private val NON_ALPHA_REGEX = Regex("[^a-z0-9 ]")
        private val WHITESPACE_REGEX = Regex("\\s+")

        private val ALIAS_TO_CANONICAL: Map<String, String> = buildMap {
            val table = mapOf(
                "whatsapp" to listOf("whatapp", "watsap", "whatsap", "watsapp", "wa", "whats app", "wp"),
                "telegram" to listOf("telegame", "telegran", "telgram", "tg", "tele"),
                "chrome" to listOf("chrone", "crome", "chrom", "google chrome", "brouser", "browser"),
                "youtube" to listOf("yt", "utube", "youtub", "you tube"),
                "instagram" to listOf("insta", "instgram", "ig", "instagrm"),
                "spotify" to listOf("spotfy", "spotifi", "spoti"),
                "discord" to listOf("discrd", "discod", "dc"),
                "settings" to listOf("setings", "setting", "config", "system settings"),
                "camera" to listOf("cam", "camra", "photo"),
                "calculator" to listOf("calc", "calci", "calculater"),
                "gmail" to listOf("mail", "email", "g mail"),
                "maps" to listOf("gmaps", "google maps", "map", "navigation"),
                "messages" to listOf("sms", "msg", "text", "messaging"),
                "phone" to listOf("dialer", "call", "calls", "dial"),
                "play store" to listOf("playstore", "store", "play"),
                "clock" to listOf("alarm", "timer", "stopwatch"),
                "files" to listOf("file manager", "explorer", "my files"),
                "gallery" to listOf("photos", "pictures", "google photos"),
                "termux" to listOf("terminal", "shell", "cmd", "console"),
                "bgmi" to listOf("pubg", "battlegrounds", "bgmi"),
                "cod" to listOf("codm", "call of duty"),
                "free fire" to listOf("ff", "freefire")
            )
            for ((canonical, aliases) in table) {
                put(canonical, canonical)
                for (alias in aliases) put(alias, canonical)
            }
        }
    }
}
