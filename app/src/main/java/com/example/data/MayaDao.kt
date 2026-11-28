package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface MayaDao {
    // --- Brain Providers ---
    @Query("SELECT * FROM brain_providers ORDER BY priorityOrder ASC")
    fun observeProviders(): Flow<List<BrainProviderEntity>>

    @Query("SELECT * FROM brain_providers ORDER BY priorityOrder ASC")
    suspend fun getProvidersOnce(): List<BrainProviderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProvider(provider: BrainProviderEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertProvidersIfMissing(providers: List<BrainProviderEntity>)

    @Update
    suspend fun updateProviders(providers: List<BrainProviderEntity>)

    // --- API Keys ---
    @Query("SELECT * FROM api_keys ORDER BY createdAt ASC")
    fun observeAllKeys(): Flow<List<ApiKeyEntity>>

    @Query("SELECT * FROM api_keys WHERE providerId = :providerId ORDER BY createdAt ASC")
    suspend fun getKeysForProvider(providerId: String): List<ApiKeyEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertApiKey(key: ApiKeyEntity): Long

    @Query("DELETE FROM api_keys WHERE id = :keyId")
    suspend fun deleteApiKey(keyId: Long)

    @Query("UPDATE api_keys SET isEnabled = :enabled WHERE id = :keyId")
    suspend fun setApiKeyEnabled(keyId: Long, enabled: Boolean)

    @Query("UPDATE api_keys SET usageCount = usageCount + 1, lastError = '' WHERE id = :keyId")
    suspend fun recordKeySuccess(keyId: Long)

    @Query("UPDATE api_keys SET lastError = :error WHERE id = :keyId")
    suspend fun recordKeyError(keyId: Long, error: String)

    // --- Long-Term Memory Facts & App Nicknames ---
    @Query("SELECT * FROM memory_facts ORDER BY updatedAt DESC")
    fun observeMemoryFacts(): Flow<List<MemoryFactEntity>>

    @Query("SELECT * FROM memory_facts ORDER BY updatedAt DESC LIMIT 30")
    suspend fun getRecentMemoryFacts(): List<MemoryFactEntity>

    @Query("SELECT * FROM memory_facts WHERE category = 'APP_NICKNAME'")
    suspend fun getAppNicknames(): List<MemoryFactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMemoryFact(fact: MemoryFactEntity): Long

    @Query("DELETE FROM memory_facts WHERE id = :factId")
    suspend fun deleteMemoryFact(factId: Long)

    // --- Conversation History (bounded to latest 40 for constant RAM & fast Compose diffing) ---
    @Query("SELECT * FROM (SELECT * FROM chat_messages ORDER BY timestamp DESC LIMIT 40) ORDER BY timestamp ASC")
    fun observeChatMessages(): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages ORDER BY timestamp DESC LIMIT 12")
    suspend fun getRecentChatMessages(): List<ChatMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChatMessage(message: ChatMessageEntity): Long

    @Query("DELETE FROM chat_messages")
    suspend fun clearChatHistory()

    // --- Mission Logs ---
    @Query("SELECT * FROM mission_logs ORDER BY startedAt DESC LIMIT 50")
    fun observeMissionLogs(): Flow<List<MissionLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMissionLog(log: MissionLogEntity): Long

    // --- Macro Workflows ---
    @Query("SELECT * FROM macro_workflows ORDER BY isPinned DESC, runCount DESC, createdAt DESC")
    fun observeMacros(): Flow<List<MacroWorkflowEntity>>

    @Query("SELECT COUNT(*) FROM macro_workflows")
    suspend fun countMacros(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMacro(macro: MacroWorkflowEntity): Long

    @Query("DELETE FROM macro_workflows WHERE id = :macroId")
    suspend fun deleteMacro(macroId: Long)

    @Query("UPDATE macro_workflows SET runCount = runCount + 1 WHERE id = :macroId")
    suspend fun incrementMacroRunCount(macroId: Long)

    // --- Stark Protocols ---
    @Query("SELECT * FROM protocol_profiles ORDER BY category ASC, name ASC")
    fun observeProtocols(): Flow<List<ProtocolProfileEntity>>

    @Query("SELECT * FROM protocol_profiles")
    suspend fun getProtocolsOnce(): List<ProtocolProfileEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertProtocolsIfMissing(protocols: List<ProtocolProfileEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProtocol(protocol: ProtocolProfileEntity)
}
