package com.example.ui

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.BrainRequest
import com.example.ai.ProviderTestResult
import com.example.ai.SlotCooldownInfo
import com.example.ai.StarkPersona
import com.example.data.ApiKeyEntity
import com.example.data.BrainProviderEntity
import com.example.data.ChatMessageEntity
import com.example.data.MacroWorkflowEntity
import com.example.data.MayaSettings
import com.example.data.MemoryFactEntity
import com.example.data.MissionLogEntity
import com.example.data.ProtocolProfileEntity
import com.example.engine.AppResolutionResult
import com.example.engine.AutonomousMissionState
import com.example.engine.ClipboardAlert
import com.example.engine.DiagnosticLogEntry
import com.example.engine.HandCursorState
import com.example.engine.HighlightTone
import com.example.engine.MayaCoreGraph
import com.example.engine.MissionStateBus
import com.example.engine.OverlayHighlight
import com.example.engine.PermissionMatrix
import com.example.engine.ReplayFrameSummary
import com.example.engine.TelemetrySnapshot
import com.example.service.FloatingHudService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MayaViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext: Context = application.applicationContext
    private val graph: MayaCoreGraph = MayaCoreGraph.get(appContext)
    private val repository = graph.repository

    val settings: StateFlow<MayaSettings> = repository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), MayaSettings())

    val providers: StateFlow<List<BrainProviderEntity>> = repository.providers
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val apiKeys: StateFlow<List<ApiKeyEntity>> = repository.apiKeys
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val memories: StateFlow<List<MemoryFactEntity>> = repository.memories
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val chatMessages: StateFlow<List<ChatMessageEntity>> = repository.chatMessages
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val missionLogs: StateFlow<List<MissionLogEntity>> = repository.missionLogs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val macros: StateFlow<List<MacroWorkflowEntity>> = repository.macros
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val protocols: StateFlow<List<ProtocolProfileEntity>> = repository.protocols
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val missionState: StateFlow<AutonomousMissionState> = MissionStateBus.missionState
    val accessibilityConnected: StateFlow<Boolean> = MissionStateBus.accessibilityConnected
    val floatingHudRunning: StateFlow<Boolean> = MissionStateBus.floatingHudRunning
    val foregroundPackage: StateFlow<String> = MissionStateBus.foregroundPackage
    val diagnosticLogs: StateFlow<List<DiagnosticLogEntry>> = MissionStateBus.diagnosticLogs
    val latestScreenExplanation: StateFlow<String?> = MissionStateBus.latestScreenExplanation

    val isLiveMirroring: StateFlow<Boolean> = com.example.engine.LiveScreenMirrorBus.isMirroringActive
    val isLiveWatchActive: StateFlow<Boolean> = com.example.engine.LiveScreenMirrorBus.liveWatchModeActive
    val livePreviewThumbnail: StateFlow<android.graphics.Bitmap?> = com.example.engine.LiveScreenMirrorBus.previewThumbnail
    val liveCaptureResolution: StateFlow<String> = com.example.engine.LiveScreenMirrorBus.captureResolution
    val liveFramesCount: StateFlow<Long> = com.example.engine.LiveScreenMirrorBus.framesCapturedCount

    val isListening: StateFlow<Boolean> = graph.voiceEngine.isListening
    val isSpeaking: StateFlow<Boolean> = graph.voiceEngine.isSpeaking
    val rmsLevel: StateFlow<Float> = graph.voiceEngine.rmsLevel
    val partialTranscript: StateFlow<String> = graph.voiceEngine.partialTranscript

    val activeCooldowns: StateFlow<List<SlotCooldownInfo>> = graph.brainRouter.activeCooldowns
    val lastActiveRoute: StateFlow<String> = graph.brainRouter.lastActiveRoute

    val replayFrames: StateFlow<List<ReplayFrameSummary>> = graph.replayBuffer.frames
    val clipboardAlert: StateFlow<ClipboardAlert?> = graph.replayBuffer.clipboardAlert

    private val _telemetry = MutableStateFlow(TelemetrySnapshot())
    val telemetry: StateFlow<TelemetrySnapshot> = _telemetry.asStateFlow()

    private val _permissions = MutableStateFlow(checkPermissions())
    val permissions: StateFlow<PermissionMatrix> = _permissions.asStateFlow()

    private val _isThinking = MutableStateFlow(false)
    val isThinking: StateFlow<Boolean> = _isThinking.asStateFlow()

    private val _streamingReply = MutableStateFlow("")
    val streamingReply: StateFlow<String> = _streamingReply.asStateFlow()

    private val _streamingRouteLabel = MutableStateFlow("")
    val streamingRouteLabel: StateFlow<String> = _streamingRouteLabel.asStateFlow()

    private val _testingProviderId = MutableStateFlow<String?>(null)
    val testingProviderId: StateFlow<String?> = _testingProviderId.asStateFlow()

    private val _lastTestResults = MutableStateFlow<Map<String, ProviderTestResult>>(emptyMap())
    val lastTestResults: StateFlow<Map<String, ProviderTestResult>> = _lastTestResults.asStateFlow()

    private val _deckOutput = MutableStateFlow("M.A.Y.A. Local Device Command Deck ready.\nTry: uname -a · uptime · df -h · getprop ro.product.model")
    val deckOutput: StateFlow<String> = _deckOutput.asStateFlow()

    private val _fuzzyTestResult = MutableStateFlow<AppResolutionResult?>(null)
    val fuzzyTestResult: StateFlow<AppResolutionResult?> = _fuzzyTestResult.asStateFlow()

    private val _statusToast = MutableStateFlow<String?>(null)
    val statusToast: StateFlow<String?> = _statusToast.asStateFlow()

    private var activeChatJob: kotlinx.coroutines.Job? = null
    private val isAppForeground = MutableStateFlow(true)

    init {
        viewModelScope.launch {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                repository.ensureSeeded()
                // Initialize orchestrator callbacks off the main thread for instant cold start
                graph.orchestrator
                graph.appResolver.refreshInstalledApps()
                _telemetry.value = graph.telemetryEngine.captureTelemetry()
            }
            _permissions.value = checkPermissions()
        }

        // Bind Floating HUD quick voice callback
        MissionStateBus.onHudVoiceToggleRequested = {
            toggleLiveVoice()
        }

        // Lifecycle-aware 8-second telemetry refresh: pauses completely when app is backgrounded
        viewModelScope.launch {
            while (true) {
                delay(8000L)
                if (!isAppForeground.value) continue
                val snap = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    graph.telemetryEngine.captureTelemetry()
                }
                _telemetry.value = snap
                _permissions.value = checkPermissions()
                graph.brainRouter.refreshCooldownSnapshot()
            }
        }
    }

    fun setAppForeground(foreground: Boolean) {
        isAppForeground.value = foreground
        if (foreground) {
            refreshDiagnostics()
        }
    }

    fun setVisionPreviewVisible(visible: Boolean) {
        com.example.engine.LiveScreenMirrorBus.isPreviewScreenVisible = visible
    }

    fun onLiveScreenPermissionGranted(resultCode: Int, data: android.content.Intent) {
        com.example.service.LiveScreenCaptureService.start(appContext, resultCode, data)
        if (Settings.canDrawOverlays(appContext) && !floatingHudRunning.value) {
            FloatingHudService.start(appContext)
        }
        _statusToast.value = "Live Screen Vision ONLINE · Switch to any app to see & control it live!"
    }

    fun stopLiveScreenMirroring() {
        graph.orchestrator.stopLiveWatchMode()
        com.example.service.LiveScreenCaptureService.stop(appContext)
        _statusToast.value = "Live Screen Vision stopped."
    }

    fun toggleLiveWatchMode() {
        val active = graph.orchestrator.toggleLiveWatchMode()
        _statusToast.value = if (active) {
            "Continuous Live Watch ENGAGED · M.A.Y.A. is seeing your screen live!"
        } else {
            "Continuous Live Watch paused."
        }
    }

    fun clearToast() {
        _statusToast.value = null
    }

    fun refreshDiagnostics() {
        viewModelScope.launch {
            val snap = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                graph.telemetryEngine.captureTelemetry()
            }
            _telemetry.value = snap
            _permissions.value = checkPermissions()
            graph.replayBuffer.scanClipboardForErrors()
            graph.brainRouter.refreshCooldownSnapshot()
        }
    }

    fun sendChatOrCommand(rawInput: String) {
        val text = rawInput.trim()
        if (text.isBlank()) return

        activeChatJob?.cancel()
        activeChatJob = viewModelScope.launch {
            repository.appendChat("USER", text)
            val currentSettings = settings.value

            // 1. Try 0ms zero-quota Offline Skill Router & Screen-Action Detector off Main thread
            val offline = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                graph.offlineSkillRouter.tryHandle(text, appContext.packageName)
            }
            if (offline.handled) {
                repository.appendChat("MAYA", offline.replyText, offline.badge, 0L)
                if (currentSettings.voiceRepliesEnabled && offline.explainLiveScreenQuery == null) {
                    graph.voiceEngine.speak(offline.replyText, currentSettings.persona)
                }
                if (offline.explainLiveScreenQuery != null) {
                    explainCurrentScreen(offline.explainLiveScreenQuery)
                } else if (offline.launchAutonomousGoal != null) {
                    graph.orchestrator.startMission(offline.launchAutonomousGoal)
                }
                return@launch
            }

            // 2. Priority-locked Streaming Chat via Multi-Brain Router (<1s TTFT)
            com.example.engine.LiveScreenMirrorBus.isChatPriorityActive = true
            _isThinking.value = true
            _streamingReply.value = ""
            _streamingRouteLabel.value = "Connecting neural route..."
            var liveFrame: android.graphics.Bitmap? = null
            try {
                val (memoriesText, historyPairs, capturedFrame) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val mems = repository.getRecentMemories()
                        .take(8)
                        .joinToString("\n") { "- [${it.category}] ${it.keyTitle}: ${it.content}" }

                    val recentMsgs = chatMessages.value
                        .takeLast(7)
                        .dropLast(1) // exclude the just-inserted user message
                        .map { it.role to it.text }

                    val lower = text.lowercase()
                    val wantsLiveVisual = com.example.engine.LiveScreenMirrorBus.isMirroringActive.value &&
                        (lower.contains("screen") || lower.contains("this") || lower.contains("look") ||
                            lower.contains("see") || lower.contains("here") || lower.contains("what is"))
                    val frame = if (wantsLiveVisual) {
                        com.example.engine.LiveScreenMirrorBus.getFreshFrameCopy()
                    } else null

                    Triple(mems, recentMsgs, frame)
                }
                liveFrame = capturedFrame

                val t = _telemetry.value
                val deviceCtx = "Moto G57 Power live state: Battery ${t.batteryPercent}% (${t.batteryTempC}°C), " +
                    "RAM ${"%.1f".format(t.ramUsedGb)}/${"%.1f".format(t.ramTotalGb)} GB, Network=${t.networkLabel}."

                val systemPrompt = buildString {
                    appendLine(currentSettings.persona.systemPrompt)
                    appendLine(deviceCtx)
                    if (memoriesText.isNotBlank()) {
                        appendLine("Long-term local memories:")
                        appendLine(memoriesText)
                    }
                }

                val response = graph.brainRouter.generateStream(
                    request = BrainRequest(
                        prompt = text,
                        systemInstruction = systemPrompt,
                        imageBitmap = liveFrame,
                        conversationHistory = historyPairs,
                        temperature = 0.45f,
                        maxTokens = 650
                    ),
                    onRouteAttempt = { route ->
                        _streamingRouteLabel.value = route
                    },
                    onToken = { partial ->
                        _streamingReply.value = partial
                    }
                )

                val badge = "${response.providerName} · ${response.modelUsed}"
                repository.appendChat("MAYA", response.text, badge, response.latencyMs)
                if (currentSettings.voiceRepliesEnabled) {
                    graph.voiceEngine.speak(response.text, currentSettings.persona)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val err = e.localizedMessage ?: "All configured AI providers failed. Check Brains tab or network."
                repository.appendChat("MAYA", err, "ROUTER FAULT")
                _statusToast.value = err.take(140)
            } finally {
                liveFrame?.takeIf { !it.isRecycled }?.recycle()
                _streamingReply.value = ""
                _streamingRouteLabel.value = ""
                _isThinking.value = false
                com.example.engine.LiveScreenMirrorBus.isChatPriorityActive = false
            }
        }
    }

    fun startAutonomousMission(goal: String) {
        if (goal.isBlank()) return
        viewModelScope.launch {
            repository.appendChat("USER", "[AUTONOMOUS HAND] $goal")
            graph.orchestrator.startMission(goal)
        }
    }

    fun abortMissionAndSpeech() {
        graph.orchestrator.abortImmediately("Cockpit Stop Button")
    }

    fun decideDestructiveGate(approved: Boolean) {
        MissionStateBus.submitGateDecision(approved)
    }

    fun toggleLiveVoice() {
        if (isListening.value) {
            graph.voiceEngine.stopListening()
        } else {
            val wakeOnly = settings.value.wakeWordEnabled
            graph.voiceEngine.startListening(
                continuous = true,
                wakeWordOnly = false // Direct tap listens immediately; wake-word toggle governs hands-free mode
            ) { spoken ->
                sendChatOrCommand(spoken)
            }
            _statusToast.value = if (wakeOnly) {
                "Live Voice active · Speak command or say 'Stop' anytime"
            } else {
                "Live Voice listening..."
            }
        }
    }

    fun toggleFloatingHud() {
        if (!Settings.canDrawOverlays(appContext)) {
            _statusToast.value = "Grant 'Display over other apps' first in Calibration."
            return
        }
        if (floatingHudRunning.value) {
            FloatingHudService.stop(appContext)
            _statusToast.value = "Floating Arc-Reactor HUD stopped."
        } else {
            FloatingHudService.start(appContext)
            _statusToast.value = "Floating Arc-Reactor HUD launched!"
        }
    }

    fun triggerTestOverlayHighlights() {
        if (!floatingHudRunning.value && Settings.canDrawOverlays(appContext)) {
            FloatingHudService.start(appContext)
        }
        viewModelScope.launch {
            delay(300L)
            val dm = appContext.resources.displayMetrics
            val w = dm.widthPixels.toFloat()
            val h = dm.heightPixels.toFloat()
            MissionStateBus.setHighlights(
                listOf(
                    OverlayHighlight("demo_1", "ARC CYAN · ACTION CONTROL", w * 0.08f, h * 0.22f, w * 0.92f, h * 0.30f, HighlightTone.CYAN),
                    OverlayHighlight("demo_2", "EMERALD · TELEMETRY NOMINAL", w * 0.08f, h * 0.36f, w * 0.62f, h * 0.44f, HighlightTone.EMERALD),
                    OverlayHighlight("demo_3", "STARK GOLD · AUTONOMOUS TARGET", w * 0.34f, h * 0.50f, w * 0.92f, h * 0.58f, HighlightTone.GOLD),
                    OverlayHighlight("demo_4", "CRIMSON · ERROR / GATE", w * 0.10f, h * 0.64f, w * 0.88f, h * 0.72f, HighlightTone.CRIMSON)
                )
            )
            MissionStateBus.setHandCursor(
                HandCursorState(
                    visible = true,
                    startX = w * 0.2f,
                    startY = h * 0.80f,
                    targetX = w * 0.63f,
                    targetY = h * 0.54f,
                    actionLabel = "Human Hand Target Preview",
                    isSwiping = false,
                    pulseTimestampMs = System.currentTimeMillis()
                )
            )
            _statusToast.value = "Stark 4-tone Click-Through Highlights & Hand Preview active (4s)"
            delay(4200L)
            MissionStateBus.clearOverlayVisuals()
        }
    }

    fun explainCurrentScreen(question: String = "Explain what is on my screen right now and highlight key controls.") {
        viewModelScope.launch {
            _isThinking.value = true
            try {
                graph.orchestrator.explainLiveScreen(question)
            } finally {
                _isThinking.value = false
            }
        }
    }

    fun askReplayMemory(question: String = "What happened on my screen recently? Summarize any errors or important changes.") {
        viewModelScope.launch {
            val replayCtx = graph.replayBuffer.buildReplayContextPrompt()
            sendChatOrCommand("$question\n\nRecent Visual Replay History:\n$replayCtx")
        }
    }

    fun analyzeClipboardAlert() {
        val alert = clipboardAlert.value ?: return
        graph.replayBuffer.dismissClipboardAlert()
        sendChatOrCommand("Diagnose this copied ${alert.category} and give me the exact fix:\n\n${alert.snippet}")
    }

    fun dismissClipboardAlert() = graph.replayBuffer.dismissClipboardAlert()

    // --- Multi-Brain Provider & Multi-Key Pool Actions ---
    fun toggleProvider(providerId: String, enabled: Boolean) {
        viewModelScope.launch { repository.toggleProvider(providerId, enabled) }
    }

    fun promoteProviderToPrimary(providerId: String) {
        viewModelScope.launch {
            repository.promoteProviderToPrimary(providerId)
            _statusToast.value = "Promoted provider to #1 Primary."
        }
    }

    fun moveProviderPriority(providerId: String, delta: Int) {
        viewModelScope.launch { repository.moveProviderPriority(providerId, delta) }
    }

    fun updateProviderConfig(
        providerId: String,
        baseUrl: String,
        modelsCsv: String,
        autoRotateModels: Boolean,
        autoRotateKeys: Boolean
    ) {
        viewModelScope.launch {
            repository.updateProviderConfig(providerId, baseUrl, modelsCsv, autoRotateModels, autoRotateKeys)
            _statusToast.value = "Provider configuration saved."
        }
    }

    fun addApiKey(providerId: String, label: String, apiKey: String) {
        viewModelScope.launch {
            repository.addApiKey(providerId, label, apiKey)
            _statusToast.value = "API key added to rotation pool."
        }
    }

    fun toggleApiKey(keyId: Long, enabled: Boolean) {
        viewModelScope.launch { repository.setApiKeyEnabled(keyId, enabled) }
    }

    fun deleteApiKey(keyId: Long) {
        viewModelScope.launch { repository.deleteApiKey(keyId) }
    }

    fun testProvider(provider: BrainProviderEntity) {
        viewModelScope.launch {
            _testingProviderId.value = provider.id
            try {
                val res = graph.brainRouter.testProvider(provider)
                _lastTestResults.value = _lastTestResults.value + (provider.id to res)
                _statusToast.value = "${provider.displayName}: ${res.message}"
            } finally {
                _testingProviderId.value = null
            }
        }
    }

    fun testAllEnabledProviders() {
        viewModelScope.launch {
            val enabled = providers.value.filter { it.isEnabled }
            for (p in enabled) {
                _testingProviderId.value = p.id
                val res = graph.brainRouter.testProvider(p)
                _lastTestResults.value = _lastTestResults.value + (p.id to res)
            }
            _testingProviderId.value = null
            _statusToast.value = "Live connection sweep finished (${enabled.size} active providers)."
        }
    }

    fun discoverProviderModels(provider: BrainProviderEntity) {
        viewModelScope.launch {
            _testingProviderId.value = provider.id
            try {
                val found = graph.brainRouter.discoverModels(provider)
                _statusToast.value = if (found.isNotEmpty()) {
                    "Discovered ${found.size} live models on ${provider.displayName}"
                } else {
                    "No models discovered at ${provider.baseUrl}. Check server/port."
                }
            } finally {
                _testingProviderId.value = null
            }
        }
    }

    fun clearAllCooldowns() {
        graph.brainRouter.clearAllCooldowns()
        _statusToast.value = "All 60s provider/model cooldowns cleared."
    }

    // --- Protocols, Macros, Memory & Settings ---
    fun activateProtocol(protocol: ProtocolProfileEntity) {
        viewModelScope.launch {
            val notes = graph.telemetryEngine.applyStarkProtocol(protocol)
            repository.setActiveProtocolId(protocol.id)
            if (protocol.id == "thermal_rescue") {
                graph.replayBuffer.clearReplay()
            }
            _telemetry.value = graph.telemetryEngine.captureTelemetry()
            val msg = "${protocol.name} engaged. ${notes.joinToString(" ")}"
            _statusToast.value = msg
            if (settings.value.voiceRepliesEnabled) {
                graph.voiceEngine.speak("${protocol.name} activated, sir.", settings.value.persona)
            }
        }
    }

    fun updateProtocolPackages(protocol: ProtocolProfileEntity, packagesCsv: String) {
        viewModelScope.launch {
            repository.updateProtocol(protocol.copy(boundPackagesCsv = packagesCsv.trim()))
            _statusToast.value = "Updated Auto-Game bindings for ${protocol.name}."
        }
    }

    fun runMacro(macro: MacroWorkflowEntity) {
        graph.orchestrator.executeMacro(macro)
        _statusToast.value = "Running workflow: ${macro.name}"
    }

    fun createMacro(name: String, description: String, category: String, stepsJson: String) {
        if (name.isBlank() || stepsJson.isBlank()) return
        viewModelScope.launch {
            repository.upsertMacro(
                MacroWorkflowEntity(
                    name = name.trim(),
                    description = description.trim().ifBlank { "Custom multi-step M.A.Y.A. workflow" },
                    category = category.ifBlank { "Custom" },
                    stepsJson = stepsJson.trim(),
                    isPinned = true
                )
            )
            _statusToast.value = "Saved custom workflow \"$name\"."
        }
    }

    fun deleteMacro(id: Long) {
        viewModelScope.launch { repository.deleteMacro(id) }
    }

    fun runDeviceDeckCommand(command: String) {
        viewModelScope.launch {
            _deckOutput.value = "$ $command\nRunning..."
            val out = graph.telemetryEngine.runDiagnosticShellCommand(command)
            _deckOutput.value = "$ $command\n$out"
        }
    }

    fun testFuzzyAppQuery(query: String, launchImmediately: Boolean) {
        viewModelScope.launch {
            val res = if (launchImmediately) {
                graph.appResolver.launchAppByName(query)
            } else {
                graph.appResolver.resolveApp(query)
            }
            _fuzzyTestResult.value = res
        }
    }

    fun addMemoryFact(category: String, title: String, content: String) {
        viewModelScope.launch {
            repository.addMemoryFact(category, title, content)
            _statusToast.value = "Saved to local Room SQLite memory."
        }
    }

    fun deleteMemoryFact(id: Long) {
        viewModelScope.launch { repository.deleteMemoryFact(id) }
    }

    fun clearChatHistory() {
        viewModelScope.launch { repository.clearChat() }
    }

    fun toggleFlashlightQuick() {
        viewModelScope.launch {
            val next = !graph.telemetryEngine.isFlashlightOn
            val (_, msg) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                graph.telemetryEngine.setFlashlight(next)
            }
            _telemetry.value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                graph.telemetryEngine.captureTelemetry()
            }
            _statusToast.value = msg
        }
    }

    // Settings mutators
    fun setHudOpacity(value: Float) = viewModelScope.launch { repository.setHudOpacity(value) }
    fun setDarkTheme(dark: Boolean) = viewModelScope.launch { repository.setDarkTheme(dark) }
    fun setPersona(persona: StarkPersona) = viewModelScope.launch { repository.setPersona(persona) }
    fun setWakeWordEnabled(enabled: Boolean) = viewModelScope.launch { repository.setWakeWordEnabled(enabled) }
    fun setAutoGameSwitch(enabled: Boolean) = viewModelScope.launch { repository.setAutoGameSwitchEnabled(enabled) }
    fun setVoiceReplies(enabled: Boolean) = viewModelScope.launch { repository.setVoiceRepliesEnabled(enabled) }
    fun setHandDurationMs(ms: Int) = viewModelScope.launch { repository.setHandDurationMs(ms) }
    fun setMaxMissionSteps(steps: Int) = viewModelScope.launch { repository.setMaxMissionSteps(steps) }
    fun setHudPinned(pinned: Boolean) = viewModelScope.launch { repository.setHudPinned(pinned) }

    private fun checkPermissions(): PermissionMatrix {
        val overlay = Settings.canDrawOverlays(appContext)
        val mic = ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        val notif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else true
        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val dnd = nm.isNotificationPolicyAccessGranted
        val writeSettings = Settings.System.canWrite(appContext)
        val enabledServices = runCatching {
            Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        }.getOrNull().orEmpty()
        val a11yRunning = com.example.service.MayaAccessibilityService.instance != null ||
            MissionStateBus.accessibilityConnected.value ||
            enabledServices.contains("MayaAccessibilityService", ignoreCase = true)
        return PermissionMatrix(
            accessibilityEnabled = a11yRunning,
            overlayGranted = overlay,
            micGranted = mic,
            notificationsGranted = notif,
            dndPolicyGranted = dnd,
            writeSettingsGranted = writeSettings
        )
    }
}
