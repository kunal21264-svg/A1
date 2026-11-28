package com.example.engine

import android.content.Context
import com.example.ai.MultiBrainRouter
import com.example.data.MayaDatabase
import com.example.data.MayaPreferences
import com.example.data.MayaRepository

/**
 * Lightweight standalone dependency graph shared across MainActivity and Android Services.
 */
class MayaCoreGraph private constructor(appContext: Context) {
    val database: MayaDatabase by lazy { MayaDatabase.getInstance(appContext) }
    val preferences: MayaPreferences by lazy { MayaPreferences(appContext) }
    val repository: MayaRepository by lazy { MayaRepository(database.mayaDao(), preferences) }
    val brainRouter: MultiBrainRouter by lazy { MultiBrainRouter(repository) }
    val appResolver: FuzzyAppResolver by lazy { FuzzyAppResolver(appContext, repository) }
    val telemetryEngine: DeviceTelemetryEngine by lazy { DeviceTelemetryEngine(appContext) }
    val offlineSkillRouter: OfflineSkillRouter by lazy { OfflineSkillRouter(telemetryEngine, appResolver, repository) }
    val voiceEngine: VoiceIoEngine by lazy { VoiceIoEngine(appContext) }
    val replayBuffer: VisualReplayBuffer by lazy { VisualReplayBuffer(appContext) }
    val orchestrator: AutonomousAgentOrchestrator by lazy {
        AutonomousAgentOrchestrator(
            context = appContext,
            repository = repository,
            brainRouter = brainRouter,
            appResolver = appResolver,
            telemetry = telemetryEngine,
            voiceEngine = voiceEngine,
            replayBuffer = replayBuffer
        )
    }

    companion object {
        @Volatile
        private var INSTANCE: MayaCoreGraph? = null

        fun get(context: Context): MayaCoreGraph {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: MayaCoreGraph(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
