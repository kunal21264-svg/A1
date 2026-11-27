package com.example.data

import com.example.ai.StarkPersona
import kotlinx.coroutines.flow.Flow

class MayaRepository(
    private val dao: MayaDao,
    private val prefs: MayaPreferences
) {
    val providers: Flow<List<BrainProviderEntity>> = dao.observeProviders()
    val apiKeys: Flow<List<ApiKeyEntity>> = dao.observeAllKeys()
    val memories: Flow<List<MemoryFactEntity>> = dao.observeMemoryFacts()
    val chatMessages: Flow<List<ChatMessageEntity>> = dao.observeChatMessages()
    val missionLogs: Flow<List<MissionLogEntity>> = dao.observeMissionLogs()
    val macros: Flow<List<MacroWorkflowEntity>> = dao.observeMacros()
    val protocols: Flow<List<ProtocolProfileEntity>> = dao.observeProtocols()
    val settings: Flow<MayaSettings> = prefs.settingsFlow

    suspend fun ensureSeeded() {
        dao.insertProvidersIfMissing(MayaDatabase.defaultProviders())
        dao.insertProtocolsIfMissing(MayaDatabase.defaultProtocols())
        if (dao.countMacros() == 0) {
            MayaDatabase.defaultMacros().forEach { dao.upsertMacro(it) }
        }
        if (dao.getRecentMemoryFacts().isEmpty()) {
            MayaDatabase.defaultMemories().forEach { dao.upsertMemoryFact(it) }
        }
        if (dao.getRecentChatMessages().isEmpty()) {
            dao.insertChatMessage(
                ChatMessageEntity(
                    role = "MAYA",
                    text = "Systems online, sir. M.A.Y.A. standalone core calibrated for your Motorola Moto G57 Power. Built-in Gemini AI is active and your Multi-Brain pool stands ready. Tap the Arc-Reactor or launch an autonomous hand mission anytime.",
                    providerBadge = "STARK CORE · 0ms"
                )
            )
        }
    }

    suspend fun getProvidersOnce(): List<BrainProviderEntity> = dao.getProvidersOnce()
    suspend fun getKeysForProvider(providerId: String): List<ApiKeyEntity> = dao.getKeysForProvider(providerId)
    suspend fun getRecentMemories(): List<MemoryFactEntity> = dao.getRecentMemoryFacts()
    suspend fun getAppNicknames(): List<MemoryFactEntity> = dao.getAppNicknames()
    suspend fun getProtocolsOnce(): List<ProtocolProfileEntity> = dao.getProtocolsOnce()

    suspend fun toggleProvider(providerId: String, enabled: Boolean) {
        val current = dao.getProvidersOnce().find { it.id == providerId } ?: return
        dao.upsertProvider(current.copy(isEnabled = enabled))
    }

    suspend fun promoteProviderToPrimary(providerId: String) {
        val list = dao.getProvidersOnce().toMutableList()
        val target = list.find { it.id == providerId } ?: return
        list.remove(target)
        list.add(0, target)
        val reindexed = list.mapIndexed { idx, p -> p.copy(priorityOrder = idx) }
        dao.updateProviders(reindexed)
    }

    suspend fun moveProviderPriority(providerId: String, delta: Int) {
        val list = dao.getProvidersOnce().toMutableList()
        val idx = list.indexOfFirst { it.id == providerId }
        if (idx == -1) return
        val newIdx = (idx + delta).coerceIn(0, list.lastIndex)
        if (idx == newIdx) return
        val item = list.removeAt(idx)
        list.add(newIdx, item)
        dao.updateProviders(list.mapIndexed { i, p -> p.copy(priorityOrder = i) })
    }

    suspend fun updateProviderConfig(
        providerId: String,
        baseUrl: String,
        modelsCsv: String,
        autoRotateModels: Boolean,
        autoRotateKeys: Boolean
    ) {
        val current = dao.getProvidersOnce().find { it.id == providerId } ?: return
        dao.upsertProvider(
            current.copy(
                baseUrl = baseUrl.trim(),
                modelsCsv = modelsCsv.trim(),
                autoRotateModels = autoRotateModels,
                autoRotateKeys = autoRotateKeys
            )
        )
    }

    suspend fun updateProviderHealth(
        providerId: String,
        latencyMs: Long,
        healthy: Boolean,
        message: String,
        discoveredModelsCsv: String? = null
    ) {
        val current = dao.getProvidersOnce().find { it.id == providerId } ?: return
        dao.upsertProvider(
            current.copy(
                lastLatencyMs = latencyMs,
                lastHealthy = healthy,
                lastStatusMessage = message,
                modelsCsv = discoveredModelsCsv?.takeIf { it.isNotBlank() } ?: current.modelsCsv
            )
        )
    }

    suspend fun addApiKey(providerId: String, label: String, apiKey: String) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) return
        dao.upsertApiKey(
            ApiKeyEntity(
                providerId = providerId,
                label = label.trim().ifBlank { "Key #${System.currentTimeMillis() % 1000}" },
                apiKey = cleanKey,
                isEnabled = true
            )
        )
        // Auto-enable provider when user adds their first key
        val provider = dao.getProvidersOnce().find { it.id == providerId }
        if (provider != null && !provider.isEnabled) {
            dao.upsertProvider(provider.copy(isEnabled = true))
        }
    }

    suspend fun deleteApiKey(keyId: Long) = dao.deleteApiKey(keyId)
    suspend fun setApiKeyEnabled(keyId: Long, enabled: Boolean) = dao.setApiKeyEnabled(keyId, enabled)
    suspend fun recordKeySuccess(keyId: Long) = dao.recordKeySuccess(keyId)
    suspend fun recordKeyError(keyId: Long, error: String) = dao.recordKeyError(keyId, error)

    suspend fun addMemoryFact(category: String, title: String, content: String) {
        if (title.isBlank() || content.isBlank()) return
        dao.upsertMemoryFact(MemoryFactEntity(category = category, keyTitle = title.trim(), content = content.trim()))
    }

    suspend fun deleteMemoryFact(id: Long) = dao.deleteMemoryFact(id)

    suspend fun appendChat(role: String, text: String, providerBadge: String = "", latencyMs: Long = 0L) {
        dao.insertChatMessage(
            ChatMessageEntity(
                role = role,
                text = text,
                providerBadge = providerBadge,
                latencyMs = latencyMs
            )
        )
    }

    suspend fun clearChat() = dao.clearChatHistory()

    suspend fun saveMissionLog(
        missionUuid: String,
        goal: String,
        status: String,
        totalSteps: Int,
        summary: String,
        providerUsed: String,
        startedAt: Long,
        endedAt: Long
    ) {
        dao.insertMissionLog(
            MissionLogEntity(
                missionUuid = missionUuid,
                goal = goal,
                status = status,
                totalSteps = totalSteps,
                summary = summary,
                providerUsed = providerUsed,
                startedAt = startedAt,
                endedAt = endedAt
            )
        )
    }

    suspend fun upsertMacro(macro: MacroWorkflowEntity) = dao.upsertMacro(macro)
    suspend fun deleteMacro(id: Long) = dao.deleteMacro(id)
    suspend fun incrementMacroRun(id: Long) = dao.incrementMacroRunCount(id)
    suspend fun updateProtocol(protocol: ProtocolProfileEntity) = dao.upsertProtocol(protocol)

    // Preferences pass-through
    suspend fun setHudOpacity(value: Float) = prefs.setHudOpacity(value)
    suspend fun setDarkTheme(dark: Boolean) = prefs.setDarkTheme(dark)
    suspend fun setPersona(persona: StarkPersona) = prefs.setPersona(persona)
    suspend fun setWakeWordEnabled(enabled: Boolean) = prefs.setWakeWordEnabled(enabled)
    suspend fun setAutoGameSwitchEnabled(enabled: Boolean) = prefs.setAutoGameSwitchEnabled(enabled)
    suspend fun setVoiceRepliesEnabled(enabled: Boolean) = prefs.setVoiceRepliesEnabled(enabled)
    suspend fun setHandDurationMs(ms: Int) = prefs.setHandDurationMs(ms)
    suspend fun setMaxMissionSteps(steps: Int) = prefs.setMaxMissionSteps(steps)
    suspend fun setActiveProtocolId(id: String) = prefs.setActiveProtocolId(id)
    suspend fun setHudPinned(pinned: Boolean) = prefs.setHudPinned(pinned)
}
