package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ai.StarkPersona
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.mayaDataStore: DataStore<Preferences> by preferencesDataStore(name = "maya_stark_prefs")

data class MayaSettings(
    val hudOpacity: Float = 0.88f,
    val darkTheme: Boolean = true,
    val persona: StarkPersona = StarkPersona.CLASSIC_STARK_WIT,
    val wakeWordEnabled: Boolean = true,
    val autoGameSwitchEnabled: Boolean = true,
    val voiceRepliesEnabled: Boolean = true,
    val handDurationMs: Int = 95,
    val maxMissionSteps: Int = 25,
    val activeProtocolId: String = "normal_daily",
    val hudPinned: Boolean = false
)

class MayaPreferences(private val context: Context) {
    private object Keys {
        val HUD_OPACITY = floatPreferencesKey("hud_opacity")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val PERSONA = stringPreferencesKey("persona")
        val WAKE_WORD = booleanPreferencesKey("wake_word_enabled")
        val AUTO_GAME = booleanPreferencesKey("auto_game_switch")
        val VOICE_REPLIES = booleanPreferencesKey("voice_replies")
        val HAND_DURATION = intPreferencesKey("hand_duration_ms")
        val MAX_STEPS = intPreferencesKey("max_mission_steps")
        val ACTIVE_PROTOCOL = stringPreferencesKey("active_protocol_id")
        val HUD_PINNED = booleanPreferencesKey("hud_pinned")
    }

    val settingsFlow: Flow<MayaSettings> = context.mayaDataStore.data.map { prefs ->
        val personaName = prefs[Keys.PERSONA] ?: StarkPersona.CLASSIC_STARK_WIT.name
        val persona = runCatching { StarkPersona.valueOf(personaName) }
            .getOrDefault(StarkPersona.CLASSIC_STARK_WIT)
        MayaSettings(
            hudOpacity = (prefs[Keys.HUD_OPACITY] ?: 0.88f).coerceIn(0.35f, 1.0f),
            darkTheme = prefs[Keys.DARK_THEME] ?: true,
            persona = persona,
            wakeWordEnabled = prefs[Keys.WAKE_WORD] ?: true,
            autoGameSwitchEnabled = prefs[Keys.AUTO_GAME] ?: true,
            voiceRepliesEnabled = prefs[Keys.VOICE_REPLIES] ?: true,
            handDurationMs = (prefs[Keys.HAND_DURATION] ?: 95).coerceIn(55, 220),
            maxMissionSteps = (prefs[Keys.MAX_STEPS] ?: 25).coerceIn(5, 30),
            activeProtocolId = prefs[Keys.ACTIVE_PROTOCOL] ?: "normal_daily",
            hudPinned = prefs[Keys.HUD_PINNED] ?: false
        )
    }

    suspend fun setHudOpacity(value: Float) {
        context.mayaDataStore.edit { it[Keys.HUD_OPACITY] = value.coerceIn(0.35f, 1.0f) }
    }

    suspend fun setDarkTheme(dark: Boolean) {
        context.mayaDataStore.edit { it[Keys.DARK_THEME] = dark }
    }

    suspend fun setPersona(persona: StarkPersona) {
        context.mayaDataStore.edit { it[Keys.PERSONA] = persona.name }
    }

    suspend fun setWakeWordEnabled(enabled: Boolean) {
        context.mayaDataStore.edit { it[Keys.WAKE_WORD] = enabled }
    }

    suspend fun setAutoGameSwitchEnabled(enabled: Boolean) {
        context.mayaDataStore.edit { it[Keys.AUTO_GAME] = enabled }
    }

    suspend fun setVoiceRepliesEnabled(enabled: Boolean) {
        context.mayaDataStore.edit { it[Keys.VOICE_REPLIES] = enabled }
    }

    suspend fun setHandDurationMs(ms: Int) {
        context.mayaDataStore.edit { it[Keys.HAND_DURATION] = ms.coerceIn(55, 220) }
    }

    suspend fun setMaxMissionSteps(steps: Int) {
        context.mayaDataStore.edit { it[Keys.MAX_STEPS] = steps.coerceIn(5, 30) }
    }

    suspend fun setActiveProtocolId(protocolId: String) {
        context.mayaDataStore.edit { it[Keys.ACTIVE_PROTOCOL] = protocolId }
    }

    suspend fun setHudPinned(pinned: Boolean) {
        context.mayaDataStore.edit { it[Keys.HUD_PINNED] = pinned }
    }
}
