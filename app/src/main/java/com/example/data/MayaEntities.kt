package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "brain_providers")
data class BrainProviderEntity(
    @PrimaryKey val id: String,
    val providerType: String,
    val displayName: String,
    val isEnabled: Boolean,
    val priorityOrder: Int,
    val baseUrl: String,
    /** Comma-separated ordered list of model IDs for automatic rotation */
    val modelsCsv: String,
    val autoRotateModels: Boolean = true,
    val autoRotateKeys: Boolean = true,
    val lastLatencyMs: Long = 0L,
    val lastStatusMessage: String = "Standby",
    val lastHealthy: Boolean = true
)

@Entity(tableName = "api_keys")
data class ApiKeyEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val providerId: String,
    val label: String,
    val apiKey: String,
    val isEnabled: Boolean = true,
    val usageCount: Int = 0,
    val lastError: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "memory_facts")
data class MemoryFactEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val category: String, // "PREFERENCE", "APP_NICKNAME", "TROUBLESHOOTING", "DEVICE"
    val keyTitle: String,
    val content: String,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "chat_messages")
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val role: String, // "USER", "MAYA", "SYSTEM"
    val text: String,
    val providerBadge: String = "",
    val latencyMs: Long = 0L,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "mission_logs")
data class MissionLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val missionUuid: String,
    val goal: String,
    val status: String,
    val totalSteps: Int,
    val summary: String,
    val providerUsed: String,
    val startedAt: Long,
    val endedAt: Long
)

@Entity(tableName = "macro_workflows")
data class MacroWorkflowEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val description: String,
    val category: String,
    /** JSON array of step objects: [{"type":"LAUNCH_APP","value":"telegram"}, ...] */
    val stepsJson: String,
    val isPinned: Boolean = false,
    val runCount: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "protocol_profiles")
data class ProtocolProfileEntity(
    @PrimaryKey val id: String,
    val name: String,
    val category: String, // "DAILY", "GAME"
    val description: String,
    val enableDnd: Boolean,
    val brightnessPercent: Int, // -1 = unchanged
    val mediaVolumePercent: Int, // -1 = unchanged
    val ringerMuted: Boolean,
    val compactHud: Boolean,
    /** Comma-separated package prefixes that auto-trigger this protocol */
    val boundPackagesCsv: String = "",
    val accentHex: String = "#22D3EE"
)
