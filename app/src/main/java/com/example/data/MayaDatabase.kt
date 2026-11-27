package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.ai.ProviderType

@Database(
    entities = [
        BrainProviderEntity::class,
        ApiKeyEntity::class,
        MemoryFactEntity::class,
        ChatMessageEntity::class,
        MissionLogEntity::class,
        MacroWorkflowEntity::class,
        ProtocolProfileEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class MayaDatabase : RoomDatabase() {
    abstract fun mayaDao(): MayaDao

    companion object {
        @Volatile
        private var INSTANCE: MayaDatabase? = null

        fun getInstance(context: Context): MayaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MayaDatabase::class.java,
                    "maya_stark_standalone.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }

        fun defaultProviders(): List<BrainProviderEntity> = listOf(
            BrainProviderEntity(
                id = "firebase_gemini",
                providerType = ProviderType.FIREBASE_AI_LOGIC.name,
                displayName = "Built-in Gemini AI (Zero-Key)",
                isEnabled = true,
                priorityOrder = 0,
                baseUrl = "firebase://ai-logic",
                modelsCsv = "gemini-3.8-flash,gemini-3.5-flash-lite",
                autoRotateModels = true,
                autoRotateKeys = true,
                lastStatusMessage = "Ready · App Check Secured"
            ),
            BrainProviderEntity(
                id = "freellmapi",
                providerType = ProviderType.FREELLMAPI.name,
                displayName = "FreeLLMAPI Gateway (:31415)",
                isEnabled = true,
                priorityOrder = 1,
                baseUrl = "http://127.0.0.1:31415/v1",
                modelsCsv = "auto",
                autoRotateModels = true,
                autoRotateKeys = true,
                lastStatusMessage = "Add unified freellmapi key & discover models"
            ),
            BrainProviderEntity(
                id = "gemini_direct",
                providerType = ProviderType.GEMINI_DIRECT.name,
                displayName = "Gemini Direct Multi-Key Pool",
                isEnabled = false,
                priorityOrder = 2,
                baseUrl = "https://generativelanguage.googleapis.com/v1beta",
                modelsCsv = "gemini-3.8-flash,gemini-3.5-flash-lite",
                autoRotateModels = true,
                autoRotateKeys = true,
                lastStatusMessage = "Add 1+ Gemini keys to activate rotation"
            ),
            BrainProviderEntity(
                id = "groq_pool",
                providerType = ProviderType.GROQ.name,
                displayName = "Groq LPU Fast Pool",
                isEnabled = false,
                priorityOrder = 3,
                baseUrl = "https://api.groq.com/openai/v1",
                modelsCsv = "llama-3.3-70b-versatile,llama-3.1-8b-instant,qwen-qwq-32b",
                autoRotateModels = true,
                autoRotateKeys = true,
                lastStatusMessage = "Add 1+ Groq keys for ultra-fast fallback"
            ),
            BrainProviderEntity(
                id = "openrouter_free",
                providerType = ProviderType.OPENROUTER.name,
                displayName = "OpenRouter :free Pool",
                isEnabled = false,
                priorityOrder = 4,
                baseUrl = "https://openrouter.ai/api/v1",
                modelsCsv = "meta-llama/llama-3.3-70b-instruct:free,qwen/qwen-2.5-72b-instruct:free,google/gemma-3-27b-it:free",
                autoRotateModels = true,
                autoRotateKeys = true,
                lastStatusMessage = "Add OpenRouter key(s) to rotate free models"
            ),
            BrainProviderEntity(
                id = "ollama_local",
                providerType = ProviderType.OLLAMA_CUSTOM.name,
                displayName = "Ollama / Termux Local LLM",
                isEnabled = false,
                priorityOrder = 5,
                baseUrl = "http://127.0.0.1:11434",
                modelsCsv = "qwen2.5:3b,llama3.2:3b",
                autoRotateModels = true,
                autoRotateKeys = false,
                lastStatusMessage = "Local Termux or LAN Ollama server"
            )
        )

        fun defaultProtocols(): List<ProtocolProfileEntity> = listOf(
            ProtocolProfileEntity(
                id = "normal_daily",
                name = "Normal Daily Mode",
                category = "DAILY",
                description = "Balanced everyday Moto G57 Power profile with full HUD feedback and standard audio.",
                enableDnd = false,
                brightnessPercent = -1,
                mediaVolumePercent = 65,
                ringerMuted = false,
                compactHud = false,
                accentHex = "#22D3EE"
            ),
            ProtocolProfileEntity(
                id = "deep_focus_dev",
                name = "Deep Focus & Dev Mode",
                category = "DAILY",
                description = "Silences distractions via Do Not Disturb, dims display to eye-comfort level, and enables Systems Engineer cadence.",
                enableDnd = true,
                brightnessPercent = 45,
                mediaVolumePercent = 30,
                ringerMuted = true,
                compactHud = true,
                boundPackagesCsv = "com.termux,com.aide.ui,com.github.android",
                accentHex = "#22D3EE"
            ),
            ProtocolProfileEntity(
                id = "morning_briefing",
                name = "Morning Stark Briefing",
                category = "DAILY",
                description = "Spoken telemetry status (7000mAh battery, thermals, RAM), crisp daylight brightness, and priority readiness.",
                enableDnd = false,
                brightnessPercent = 80,
                mediaVolumePercent = 75,
                ringerMuted = false,
                compactHud = false,
                accentHex = "#F59E0B"
            ),
            ProtocolProfileEntity(
                id = "stealth_quiet",
                name = "Stealth Quiet Mode",
                category = "DAILY",
                description = "Instant zero-sound lockdown: mutes media & ringer, activates DND, lowers brightness to 22%.",
                enableDnd = true,
                brightnessPercent = 22,
                mediaVolumePercent = 0,
                ringerMuted = true,
                compactHud = true,
                accentHex = "#94A3B8"
            ),
            ProtocolProfileEntity(
                id = "ultra_7000mah",
                name = "7000mAh Endurance Saver",
                category = "DAILY",
                description = "Maximizes Moto G57 Power Silicon-Carbon endurance with dimmed HUD, low brightness, and zero idle polling.",
                enableDnd = false,
                brightnessPercent = 30,
                mediaVolumePercent = 40,
                ringerMuted = false,
                compactHud = true,
                accentHex = "#34D399"
            ),
            ProtocolProfileEntity(
                id = "game_fps",
                name = "Competitive FPS (120Hz)",
                category = "GAME",
                description = "Tactical Combat HUD for BGMI, CODM, Free Fire & Valorant Mobile: DND ON, crisp brightness, compact orb, thermal watch.",
                enableDnd = true,
                brightnessPercent = 90,
                mediaVolumePercent = 85,
                ringerMuted = true,
                compactHud = true,
                boundPackagesCsv = "com.pubg.imobile,com.activision.callofduty.shooter,com.dts.freefireth,com.dts.freefiremax,com.tencent.ig",
                accentHex = "#F59E0B"
            ),
            ProtocolProfileEntity(
                id = "game_rpg",
                name = "Open-World RPG",
                category = "GAME",
                description = "Sustained Snapdragon 6s Gen 4 thermal pacing for Genshin Impact, Wuthering Waves & GTA with immersive audio.",
                enableDnd = true,
                brightnessPercent = 82,
                mediaVolumePercent = 80,
                ringerMuted = true,
                compactHud = true,
                boundPackagesCsv = "com.miHoYo.GenshinImpact,com.kurogame.wutheringwaves.global,com.rockstargames.gtasa",
                accentHex = "#F59E0B"
            ),
            ProtocolProfileEntity(
                id = "game_moba",
                name = "Strategy & MOBA",
                category = "GAME",
                description = "Zero notification interruptions for Mobile Legends, Wild Rift & Clash with quick voice tactical callouts.",
                enableDnd = true,
                brightnessPercent = 85,
                mediaVolumePercent = 75,
                ringerMuted = true,
                compactHud = true,
                boundPackagesCsv = "com.mobile.legends,com.riotgames.league.wildrift,com.supercell.clashroyale",
                accentHex = "#22D3EE"
            ),
            ProtocolProfileEntity(
                id = "thermal_rescue",
                name = "Emergency Thermal & RAM Rescue",
                category = "GAME",
                description = "Immediate thermal cooldown response: cuts display brightness to 35%, enables DND, clears replay buffer, and audits RAM pressure.",
                enableDnd = true,
                brightnessPercent = 35,
                mediaVolumePercent = 45,
                ringerMuted = true,
                compactHud = true,
                accentHex = "#F87171"
            )
        )

        fun defaultMacros(): List<MacroWorkflowEntity> = listOf(
            MacroWorkflowEntity(
                name = "Morning Stark Launch Sequence",
                description = "Activates Morning Briefing, reads live Moto G57 Power telemetry, and opens Chrome news feed.",
                category = "Daily",
                isPinned = true,
                stepsJson = """[
                  {"type":"PROTOCOL","value":"morning_briefing","label":"Activate Morning Stark Briefing"},
                  {"type":"SPEAK","value":"Good morning, sir. All Moto G57 Power diagnostics nominal. Launching your briefing.","label":"J.A.R.V.I.S. Greeting"},
                  {"type":"LAUNCH_APP","value":"chrome","label":"Launch Chrome"}
                ]""".trimIndent()
            ),
            MacroWorkflowEntity(
                name = "Telegram Mute-All Sweep",
                description = "Opens Telegram with typo-tolerant resolver and runs an autonomous multi-step loop to mute active chats.",
                category = "Autonomous",
                isPinned = true,
                stepsJson = """[
                  {"type":"LAUNCH_APP","value":"telegram","label":"Launch Telegram"},
                  {"type":"WAIT_MS","value":"1200","label":"Wait for chats to render"},
                  {"type":"AUTONOMOUS_MISSION","value":"Mute notifications for unmuted chats one by one in Telegram","label":"Run Human-Hand Loop"}
                ]""".trimIndent()
            ),
            MacroWorkflowEntity(
                name = "Competitive 120Hz Game Prep",
                description = "Engages Competitive FPS protocol, clears replay cache, silences ringer, and announces combat readiness.",
                category = "Gaming",
                isPinned = true,
                stepsJson = """[
                  {"type":"PROTOCOL","value":"game_fps","label":"Activate Competitive FPS Profile"},
                  {"type":"SPEAK","value":"Combat HUD engaged. Notifications locked, thermals monitored. Good hunting, sir.","label":"Tactical Announcement"}
                ]""".trimIndent()
            ),
            MacroWorkflowEntity(
                name = "Night Stealth Lockdown",
                description = "Switches off flashlight, engages Stealth Quiet Mode, and lowers media volume to 0%.",
                category = "Daily",
                isPinned = false,
                stepsJson = """[
                  {"type":"FLASHLIGHT","value":"off","label":"Ensure Flashlight OFF"},
                  {"type":"PROTOCOL","value":"stealth_quiet","label":"Engage Stealth Quiet Mode"},
                  {"type":"SPEAK","value":"Stealth protocol active. Standing by in low power.","label":"Quiet Confirmation"}
                ]""".trimIndent()
            ),
            MacroWorkflowEntity(
                name = "Live Screen Audit & Fix",
                description = "Explains current screen elements with glowing Stark brackets and checks clipboard for code errors.",
                category = "Developer",
                isPinned = false,
                stepsJson = """[
                  {"type":"EXPLAIN_SCREEN","value":"Analyze current screen elements, warnings, and recommend next action","label":"Run Live Vision Scan"}
                ]""".trimIndent()
            )
        )

        fun defaultMemories(): List<MemoryFactEntity> = listOf(
            MemoryFactEntity(
                category = "DEVICE",
                keyTitle = "Primary Mobile Unit",
                content = "Motorola Moto G57 Power · Snapdragon 6s Gen 4 · 6.72\" FHD+ 120Hz · 8 GB RAM · 7000 mAh battery."
            ),
            MemoryFactEntity(
                category = "PREFERENCE",
                keyTitle = "Autonomy Safety Gate",
                content = "Pause autonomous hand ONLY for app uninstalls or file/data deletions; execute all other multi-step workflows smoothly."
            ),
            MemoryFactEntity(
                category = "APP_NICKNAME",
                keyTitle = "my work browser",
                content = "chrome"
            )
        )
    }
}
