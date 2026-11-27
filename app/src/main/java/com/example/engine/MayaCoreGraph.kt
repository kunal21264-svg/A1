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
    val database: MayaDatabase = MayaDatabase.getInstance(appContext)
    val preferences: MayaPreferences = MayaPreferences(appContext)
    val repository: MayaRepository = MayaRepository(database.mayaDao(), preferences)
    val brainRouter: MultiBrainRouter = MultiBrainRouter(repository)
    val appResolver: FuzzyAppResolver = FuzzyAppResolver(appContext, repository)
    val telemetryEngine: DeviceTelemetryEngine = DeviceTelemetryEngine(appContext)
    val offlineSkillRouter: OfflineSkillRouter = OfflineSkillRouter(telemetryEngine, appResolver, repository)
    val voiceEngine: VoiceIoEngine = VoiceIoEngine(appContext)
    val replayBuffer: VisualReplayBuffer = VisualReplayBuffer(appContext)
    val orchestrator: AutonomousAgentOrchestrator = AutonomousAgentOrchestrator(
        context = appContext,
        repository = repository,
        brainRouter = brainRouter,
        appResolver = appResolver,
        telemetry = telemetryEngine,
        voiceEngine = voiceEngine,
        replayBuffer = replayBuffer
    )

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
