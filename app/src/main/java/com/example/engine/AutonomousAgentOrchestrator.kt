package com.example.engine

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import android.view.WindowManager
import com.example.ai.BrainRequest
import com.example.ai.MultiBrainRouter
import com.example.ai.StarkPersona
import com.example.data.MacroWorkflowEntity
import com.example.data.MayaRepository
import com.example.service.MayaAccessibilityService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private const val TAG = "AutonomousOrchestrator"

/**
 * 6-Stage Closed-Loop Live Screen Vision & Human-Hand Autonomous Engine (up to 30 steps).
 * - Sees the live screen via MediaProjection (LiveScreenMirrorBus) + Android Accessibility multi-window tree
 * - Draws numbered Set-of-Mark boxes + 0..1000 coordinate grid onto the frame sent to Vision AI
 * - Executes physical Bezier human-hand gestures using BOTH semantic node targets AND exact 0..1000 normalized screen coordinates
 * - Includes Continuous Live Screen Watch Mode (Gemini-Live-style real-time screen commentary + Stark highlights)
 * - Pauses ONLY for destructive uninstall or file/data deletion; Volume-Down aborts in <30ms
 */
class AutonomousAgentOrchestrator(
    private val context: Context,
    private val repository: MayaRepository,
    private val brainRouter: MultiBrainRouter,
    private val appResolver: FuzzyAppResolver,
    private val telemetry: DeviceTelemetryEngine,
    private val voiceEngine: VoiceIoEngine,
    private val replayBuffer: VisualReplayBuffer
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val timeFmt = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat("HH:mm:ss", Locale.US)
    }

    private var activeMissionJob: Job? = null
    private var liveWatchJob: Job? = null
    private var pendingGateDeferred: CompletableDeferred<Boolean>? = null
    private var autoGameActiveProtocolId: String? = null

    init {
        MissionStateBus.onInstantAbortRequested = {
            abortImmediately("Global Kill-Switch")
        }
        MissionStateBus.onGateDecision = { approved ->
            pendingGateDeferred?.complete(approved)
            pendingGateDeferred = null
        }
        MissionStateBus.onHudExplainScreenRequested = {
            scope.launch {
                explainLiveScreen("Explain what is currently visible on my screen and highlight key interactive controls or warnings.")
            }
        }
        MissionStateBus.onHudLiveWatchToggleRequested = {
            toggleLiveWatchMode()
        }
        MissionStateBus.onHudDirectMissionRequested = { goal ->
            startMission(goal)
        }
        MissionStateBus.onForegroundAppChanged = { pkg ->
            scope.launch { handleForegroundPackageForGameMode(pkg) }
        }
    }

    fun abortImmediately(reason: String = "User Abort") {
        activeMissionJob?.cancel(CancellationException(reason))
        activeMissionJob = null
        stopLiveWatchMode()
        pendingGateDeferred?.complete(false)
        pendingGateDeferred = null
        voiceEngine.stopSpeakingImmediately()
        MissionStateBus.clearOverlayVisuals()
        MissionStateBus.updateMission { current ->
            if (current.status != MissionStatus.IDLE && current.status != MissionStatus.COMPLETED) {
                current.copy(
                    status = MissionStatus.ABORTED,
                    statusBanner = "Mission halted (<30ms) · $reason",
                    destructiveGate = null
                )
            } else {
                current.copy(destructiveGate = null)
            }
        }
    }

    /**
     * Continuous Live Screen Watch Mode (like Gemini Live Screen Share):
     * Observes screen changes every ~4 seconds while you browse other apps/games,
     * highlights key elements on the click-through HUD, and narrates screen updates live.
     */
    fun toggleLiveWatchMode(): Boolean {
        return if (LiveScreenMirrorBus.liveWatchModeActive.value) {
            stopLiveWatchMode()
            false
        } else {
            startLiveWatchMode()
            true
        }
    }

    fun startLiveWatchMode() {
        liveWatchJob?.cancel()
        LiveScreenMirrorBus.setLiveWatchModeActive(true)
        MissionStateBus.log("LIVE_WATCH", "Continuous Live Screen Watch Mode ENGAGED")

        liveWatchJob = scope.launch {
            val settings = repository.settings.first()
            if (settings.voiceRepliesEnabled) {
                voiceEngine.speak("Live screen vision engaged, sir. Switch to any app and I will watch and guide you.", settings.persona)
            }

            var lastObservedTreeHash = 0
            var lastObservedFrameHash = 0L

            while (LiveScreenMirrorBus.liveWatchModeActive.value) {
                try {
                    // Yield immediately if user is chatting or an active autonomous hand mission is running
                    val missionRunning = MissionStateBus.missionState.value.status.let { st ->
                        st != MissionStatus.IDLE && st != MissionStatus.COMPLETED &&
                            st != MissionStatus.ABORTED && st != MissionStatus.ERROR
                    }
                    if (!LiveScreenMirrorBus.isChatPriorityActive && !missionRunning) {
                        val accessibility = MayaAccessibilityService.instance
                        val snapshot = accessibility?.captureUiSnapshot()
                        val frameHash = LiveScreenMirrorBus.latestFrameHash.value
                        val activePkg = snapshot?.packageName ?: MissionStateBus.foregroundPackage.value

                        val isExternalScreen = activePkg != context.packageName
                        val treeChanged = snapshot != null && snapshot.treeHash != 0 && snapshot.treeHash != lastObservedTreeHash
                        val visualChanged = frameHash != 0L && frameHash != lastObservedFrameHash

                        if (isExternalScreen && (treeChanged || visualChanged)) {
                            lastObservedTreeHash = snapshot?.treeHash ?: lastObservedTreeHash
                            lastObservedFrameHash = frameHash
                            explainLiveScreen(
                                question = "Briefly narrate what changed on screen in 1-2 crisp sentences and highlight up to 2 key buttons.",
                                speakResult = true,
                                appendToChat = false
                            )
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Live watch cycle fault: ${e.message}")
                }
                delay(3500L)
            }
        }
    }

    fun stopLiveWatchMode() {
        liveWatchJob?.cancel()
        liveWatchJob = null
        LiveScreenMirrorBus.setLiveWatchModeActive(false)
        MissionStateBus.clearOverlayVisuals()
    }

    fun startMission(rawGoal: String, customMaxSteps: Int? = null) {
        val goal = rawGoal.trim()
        if (goal.isBlank()) return

        abortImmediately("Replacing with new mission")

        val missionUuid = UUID.randomUUID().toString().take(8)
        val startedAt = System.currentTimeMillis()

        activeMissionJob = scope.launch {
            val settings = repository.settings.first()
            val maxSteps = (customMaxSteps ?: settings.maxMissionSteps).coerceIn(5, 30)
            val completedTargets = linkedSetOf<String>()
            val stepLogs = mutableListOf<MissionStepEntry>()
            var lastProvider = ""

            MissionStateBus.updateMission {
                AutonomousMissionState(
                    missionId = missionUuid,
                    goal = goal,
                    status = MissionStatus.OBSERVING,
                    currentStep = 0,
                    maxSteps = maxSteps,
                    statusBanner = "Initializing live vision & human hand for: $goal",
                    steps = emptyList(),
                    completedTargets = emptySet()
                )
            }

            if (settings.voiceRepliesEnabled) {
                voiceEngine.speak("Initiating live autonomous control, sir.", settings.persona)
            }

            val accessibility = MayaAccessibilityService.instance
            if (accessibility == null) {
                val msg = "Enable 'M.A.Y.A. Autonomous Hand Engine' in Android Accessibility Settings so M.A.Y.A. can tap and control your live screen."
                MissionStateBus.updateMission {
                    it.copy(
                        status = MissionStatus.ERROR,
                        statusBanner = "Accessibility Hand Engine offline",
                        lastError = msg
                    )
                }
                repository.appendChat("MAYA", msg, "ACCESSIBILITY REQUIRED")
                return@launch
            }

            try {
                // Stage 1: Typo-tolerant app launch if goal names an app to open
                val openMatch = OPEN_GOAL_REGEX.find(goal)
                if (openMatch != null) {
                    val rawApp = openMatch.groupValues[1]
                    val resolved = appResolver.launchAppByName(rawApp)
                    if (resolved.launched) {
                        val step = MissionStepEntry(
                            stepNumber = 1,
                            timestamp = timeFmt.get()!!.format(Date()),
                            observedApp = resolved.resolvedName,
                            toolName = "open_app",
                            detail = "Resolved \"$rawApp\" -> ${resolved.resolvedName}",
                            verified = true,
                            providerUsed = "Fuzzy Resolver"
                        )
                        stepLogs.add(step)
                        MissionStateBus.updateMission {
                            it.copy(
                                currentStep = 1,
                                statusBanner = "Opened ${resolved.resolvedName}",
                                steps = stepLogs.toList()
                            )
                        }
                        delay(750L)
                    }
                } else {
                    // If user launched a mission like "tap youtube" from inside M.A.Y.A., step back to Home first
                    val initialSnap = accessibility.captureUiSnapshot()
                    if (initialSnap.packageName == context.packageName) {
                        accessibility.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                        delay(500L)
                    }
                }

                // Closed-loop Observe (Live Vision + UI Tree) -> Plan -> Gate -> Highlight -> Physical Hand Act -> Verify
                var stepNumber = stepLogs.size + 1
                var consecutiveStalls = 0
                var finalSummary = "Sequence reached max step limit ($maxSteps)."
                val (screenW, screenH) = accessibility.getRealScreenSize()

                while (stepNumber <= maxSteps) {
                    MissionStateBus.updateMission {
                        it.copy(
                            status = MissionStatus.OBSERVING,
                            currentStep = stepNumber,
                            statusBanner = "Scanning live screen..."
                        )
                    }

                    val beforeSnapshot = accessibility.captureUiSnapshot()
                    replayBuffer.recordSnapshot(beforeSnapshot)

                    val rawBitmap = accessibility.captureScreenBitmap()
                    val annotatedBitmap = rawBitmap?.let { bmp ->
                        LiveScreenMirrorBus.annotateWithSetOfMark(bmp, beforeSnapshot.nodes, screenW, screenH)
                    }

                    MissionStateBus.updateMission {
                        it.copy(
                            status = MissionStatus.PLANNING,
                            statusBanner = if (annotatedBitmap != null) {
                                "Fast-lane vision planning (${beforeSnapshot.nodes.size} nodes)..."
                            } else {
                                "Planning on ${beforeSnapshot.nodes.size} UI nodes..."
                            }
                        )
                    }

                    val planPrompt = buildStepPlannerPrompt(
                        goal = goal,
                        snapshot = beforeSnapshot,
                        screenW = screenW,
                        screenH = screenH,
                        hasVisionImage = annotatedBitmap != null,
                        stepNumber = stepNumber,
                        maxSteps = maxSteps,
                        completedTargets = completedTargets,
                        recentSteps = stepLogs.takeLast(5)
                    )

                    val brainResp = try {
                        brainRouter.generate(
                            BrainRequest(
                                prompt = planPrompt,
                                systemInstruction = AGENT_SYSTEM_PROMPT,
                                imageBitmap = annotatedBitmap,
                                requireJson = true,
                                preferFastModel = true,
                                temperature = 0.1f,
                                maxTokens = 320
                            )
                        )
                    } finally {
                        if (annotatedBitmap != null && annotatedBitmap !== rawBitmap && !annotatedBitmap.isRecycled) {
                            annotatedBitmap.recycle()
                        }
                        if (rawBitmap != null && !rawBitmap.isRecycled) {
                            rawBitmap.recycle()
                        }
                    }
                    lastProvider = "${brainResp.providerName} · ${brainResp.modelUsed}"

                    val actionObj = parseJsonObjectSafe(brainResp.text)
                    val tool = actionObj.optString("tool", "done").lowercase()
                    val targetIndex = actionObj.optInt("node_index", -1)
                    val xNorm = actionObj.optDouble("x_norm", -1.0).toFloat()
                    val yNorm = actionObj.optDouble("y_norm", -1.0).toFloat()
                    val endXNorm = actionObj.optDouble("end_x_norm", -1.0).toFloat()
                    val endYNorm = actionObj.optDouble("end_y_norm", -1.0).toFloat()
                    val textArg = actionObj.optString("text", "")
                    val appArg = actionObj.optString("app_name", "")
                    val completedItem = actionObj.optString("mark_completed_item", "")
                    val reason = actionObj.optString("reason", "Executing step $stepNumber")
                    val spokenNote = actionObj.optString("spoken_note", "")

                    if (completedItem.isNotBlank()) {
                        completedTargets.add(completedItem)
                    }

                    if (tool == "done") {
                        finalSummary = reason.ifBlank { "Mission objective verified complete." }
                        stepLogs.add(
                            MissionStepEntry(
                                stepNumber = stepNumber,
                                timestamp = timeFmt.get()!!.format(Date()),
                                observedApp = beforeSnapshot.packageName.substringAfterLast('.'),
                                toolName = "done",
                                detail = finalSummary,
                                verified = true,
                                providerUsed = lastProvider
                            )
                        )
                        MissionStateBus.clearOverlayVisuals()
                        MissionStateBus.updateMission {
                            it.copy(
                                status = MissionStatus.COMPLETED,
                                currentStep = stepNumber,
                                statusBanner = finalSummary,
                                activeProvider = lastProvider,
                                steps = stepLogs.toList(),
                                completedTargets = completedTargets.toSet()
                            )
                        }
                        if (settings.voiceRepliesEnabled) {
                            voiceEngine.speak(spokenNote.ifBlank { finalSummary }, settings.persona)
                        }
                        break
                    }

                    val targetNode = beforeSnapshot.nodes.firstOrNull { it.index == targetIndex }
                    val targetLabel = targetNode?.bestLabel ?: textArg.ifBlank { appArg }.ifBlank { tool }

                    // Stage 4: Destructive-Only Gate (ONLY pause for Uninstall or File/Data Deletion)
                    if (isDestructiveUninstallOrDelete(tool, targetLabel, reason, beforeSnapshot.packageName)) {
                        val gatePrompt = DestructiveGatePrompt(
                            actionDescription = reason,
                            targetLabel = targetLabel,
                            reason = "Destructive uninstall/file-deletion action detected. Confirm to proceed."
                        )
                        MissionStateBus.updateMission {
                            it.copy(
                                status = MissionStatus.AWAITING_DESTRUCTIVE_GATE,
                                statusBanner = "Paused at Destructive Gate: $targetLabel",
                                destructiveGate = gatePrompt
                            )
                        }
                        if (settings.voiceRepliesEnabled) {
                            voiceEngine.speak(
                                "Pausing for your confirmation, sir. This action will delete or uninstall $targetLabel.",
                                settings.persona
                            )
                        }
                        val gateDeferred = CompletableDeferred<Boolean>()
                        pendingGateDeferred = gateDeferred
                        val approved = gateDeferred.await()
                        MissionStateBus.updateMission { it.copy(destructiveGate = null) }
                        if (!approved) {
                            abortImmediately("Rejected at Destructive Gate")
                            return@launch
                        }
                    }

                    // Stage 5: Render Stark Targeting Bracket (either exact node bounds OR visual x_norm/y_norm box!)
                    val highlightBox = when {
                        targetNode != null -> OverlayHighlight(
                            id = "step_$stepNumber",
                            label = "STEP $stepNumber · ${targetNode.bestLabel.take(26)}",
                            left = targetNode.bounds.left.toFloat(),
                            top = targetNode.bounds.top.toFloat(),
                            right = targetNode.bounds.right.toFloat(),
                            bottom = targetNode.bounds.bottom.toFloat(),
                            tone = HighlightTone.GOLD
                        )
                        xNorm in 1f..999f && yNorm in 1f..999f -> {
                            val cx = (xNorm / 1000f) * screenW
                            val cy = (yNorm / 1000f) * screenH
                            OverlayHighlight(
                                id = "step_$stepNumber",
                                label = "STEP $stepNumber · ${reason.take(24)}",
                                left = (cx - 64f).coerceAtLeast(8f),
                                top = (cy - 64f).coerceAtLeast(8f),
                                right = (cx + 64f).coerceAtMost(screenW - 8f),
                                bottom = (cy + 64f).coerceAtMost(screenH - 8f),
                                tone = HighlightTone.GOLD
                            )
                        }
                        else -> null
                    }
                    if (highlightBox != null) {
                        MissionStateBus.setHighlights(listOf(highlightBox))
                    }

                    MissionStateBus.updateMission {
                        it.copy(
                            status = MissionStatus.EXECUTING,
                            statusBanner = reason.take(64),
                            activeProvider = lastProvider
                        )
                    }

                    val handMs = settings.handDurationMs.toLong()
                    var actionDispatched = executeAtomicTool(
                        tool = tool,
                        accessibility = accessibility,
                        targetNode = targetNode,
                        xNorm = xNorm,
                        yNorm = yNorm,
                        endXNorm = endXNorm,
                        endYNorm = endYNorm,
                        textArg = textArg,
                        appArg = appArg,
                        reason = reason,
                        tapDurationMs = handMs
                    )

                    // Stage 6: Verification & Self-Healing Retry
                    MissionStateBus.updateMission {
                        it.copy(status = MissionStatus.VERIFYING, statusBanner = "Verifying live screen...")
                    }
                    delay(380L)
                    val afterSnapshot = accessibility.captureUiSnapshot()
                    var verified = afterSnapshot.treeHash != beforeSnapshot.treeHash ||
                        afterSnapshot.packageName != beforeSnapshot.packageName ||
                        tool in setOf("wait", "toggle_flashlight", "set_volume")

                    if (!verified && targetNode != null && (tool == "tap_node" || tool == "tap_coords")) {
                        MissionStateBus.log("SELF_HEAL", "Retrying semantic click on '${targetNode.bestLabel}'")
                        val semanticOk = accessibility.clickNodeSemanticByBounds(targetNode.bounds)
                        delay(280L)
                        val retrySnapshot = accessibility.captureUiSnapshot()
                        verified = semanticOk || retrySnapshot.treeHash != beforeSnapshot.treeHash
                        actionDispatched = actionDispatched || semanticOk
                    }

                    if (!verified) consecutiveStalls++ else consecutiveStalls = 0

                    stepLogs.add(
                        MissionStepEntry(
                            stepNumber = stepNumber,
                            timestamp = timeFmt.get()!!.format(Date()),
                            observedApp = beforeSnapshot.packageName.substringAfterLast('.'),
                            toolName = tool,
                            detail = "$reason${if (!verified) " (visual verify pending)" else ""}",
                            verified = verified && actionDispatched,
                            providerUsed = lastProvider
                        )
                    )

                    MissionStateBus.updateMission {
                        it.copy(
                            steps = stepLogs.toList(),
                            completedTargets = completedTargets.toSet()
                        )
                    }

                    if (consecutiveStalls >= 3) {
                        accessibility.scrollScreen(forward = true)
                        consecutiveStalls = 0
                        delay(500L)
                    }

                    stepNumber++
                }

                if (MissionStateBus.missionState.value.status != MissionStatus.COMPLETED) {
                    MissionStateBus.clearOverlayVisuals()
                    MissionStateBus.updateMission {
                        it.copy(status = MissionStatus.COMPLETED, statusBanner = finalSummary)
                    }
                }

                repository.saveMissionLog(
                    missionUuid = missionUuid,
                    goal = goal,
                    status = MissionStateBus.missionState.value.status.name,
                    totalSteps = stepLogs.size,
                    summary = finalSummary,
                    providerUsed = lastProvider,
                    startedAt = startedAt,
                    endedAt = System.currentTimeMillis()
                )
                repository.appendChat("MAYA", "Mission finished (${stepLogs.size} steps): $finalSummary", lastProvider)
            } catch (e: CancellationException) {
                MissionStateBus.clearOverlayVisuals()
                repository.saveMissionLog(
                    missionUuid = missionUuid,
                    goal = goal,
                    status = "ABORTED",
                    totalSteps = stepLogs.size,
                    summary = "Aborted immediately by user",
                    providerUsed = lastProvider,
                    startedAt = startedAt,
                    endedAt = System.currentTimeMillis()
                )
            } catch (e: Exception) {
                Log.e(TAG, "Autonomous mission error", e)
                MissionStateBus.clearOverlayVisuals()
                val err = e.localizedMessage ?: "Unexpected mission error"
                MissionStateBus.updateMission {
                    it.copy(
                        status = MissionStatus.ERROR,
                        statusBanner = "Mission error",
                        lastError = err
                    )
                }
                repository.appendChat("MAYA", "Autonomous mission error: $err", "ERROR")
            }
        }
    }

    /**
     * Live Screen Explainer: sees your live screen via MediaProjection OR Accessibility takeScreenshot,
     * annotates with Set-of-Mark + 0..1000 grid, draws glowing Stark brackets (supporting BOTH node bounds
     * AND normalized visual boxes!), and narrates in J.A.R.V.I.S. executive voice.
     */
    suspend fun explainLiveScreen(
        question: String,
        speakResult: Boolean = true,
        appendToChat: Boolean = true
    ): String {
        val settings = repository.settings.first()
        val accessibility = MayaAccessibilityService.instance
        val snapshot = accessibility?.captureUiSnapshot()
        val (screenW, screenH) = accessibility?.getRealScreenSize() ?: getFallbackScreenSize()

        val rawBitmap: Bitmap? = LiveScreenMirrorBus.getFreshFrameCopy()
            ?: accessibility?.captureScreenBitmap()

        if (snapshot != null) {
            replayBuffer.recordSnapshot(snapshot)
        }

        if (rawBitmap == null && (snapshot == null || snapshot.nodes.isEmpty())) {
            val guide = "Live vision needs either 'See My Screen Live' (MediaProjection) OR 'M.A.Y.A. Autonomous Hand Engine' enabled in Accessibility Settings."
            MissionStateBus.setLatestScreenExplanation(guide)
            return guide
        }

        val annotatedBitmap = rawBitmap?.let { bmp ->
            LiveScreenMirrorBus.annotateWithSetOfMark(bmp, snapshot?.nodes.orEmpty(), screenW, screenH)
        }

        val uiSummary = snapshot?.nodes?.take(36)?.joinToString("\n") { n ->
            val cxNorm = ((n.bounds.exactCenterX() / screenW.toFloat()) * 1000).toInt()
            val cyNorm = ((n.bounds.exactCenterY() / screenH.toFloat()) * 1000).toInt()
            "[#${n.index}] ($cxNorm,$cyNorm) \"${n.bestLabel.take(40)}\" ${if (n.isClickable) "CLICK" else ""}"
        } ?: "Direct live screenshot (0..1000 grid)."

        val prompt = """
            User request: $question
            Active package: ${snapshot?.packageName ?: MissionStateBus.foregroundPackage.value}
            Screen: ${screenW}x${screenH} (0..1000 grid)
            UI nodes:
            $uiSummary

            Return strictly valid JSON:
            {
              "explanation": "Crisp 1-2 sentence explanation of what is live on screen.",
              "highlights": [
                {"node_index": 3, "left_norm": 100, "top_norm": 200, "right_norm": 900, "bottom_norm": 300, "label": "Tag", "tone": "CYAN|EMERALD|GOLD|CRIMSON"}
              ]
            }
        """.trimIndent()

        return try {
            val resp = try {
                brainRouter.generate(
                    BrainRequest(
                        prompt = prompt,
                        systemInstruction = settings.persona.systemPrompt + " Always output concise valid JSON.",
                        imageBitmap = annotatedBitmap,
                        requireJson = true,
                        preferFastModel = true,
                        maxTokens = 420
                    )
                )
            } finally {
                if (annotatedBitmap != null && annotatedBitmap !== rawBitmap && !annotatedBitmap.isRecycled) {
                    annotatedBitmap.recycle()
                }
                if (rawBitmap != null && !rawBitmap.isRecycled) {
                    rawBitmap.recycle()
                }
            }
            val json = parseJsonObjectSafe(resp.text)
            val explanation = json.optString("explanation").ifBlank { resp.text }
            val boxes = mutableListOf<OverlayHighlight>()
            val arr = json.optJSONArray("highlights")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val idx = item.optInt("node_index", -1)
                    val node = snapshot?.nodes?.firstOrNull { it.index == idx }
                    val tone = runCatching {
                        HighlightTone.valueOf(item.optString("tone", "CYAN").uppercase())
                    }.getOrDefault(HighlightTone.CYAN)

                    if (node != null) {
                        boxes.add(
                            OverlayHighlight(
                                id = "explain_$i",
                                label = item.optString("label", node.bestLabel).take(26),
                                left = node.bounds.left.toFloat(),
                                top = node.bounds.top.toFloat(),
                                right = node.bounds.right.toFloat(),
                                bottom = node.bounds.bottom.toFloat(),
                                tone = tone
                            )
                        )
                    } else {
                        val ln = item.optDouble("left_norm", -1.0).toFloat()
                        val tn = item.optDouble("top_norm", -1.0).toFloat()
                        val rn = item.optDouble("right_norm", -1.0).toFloat()
                        val bn = item.optDouble("bottom_norm", -1.0).toFloat()
                        if (ln >= 0f && tn >= 0f && rn > ln && bn > tn) {
                            boxes.add(
                                OverlayHighlight(
                                    id = "explain_vis_$i",
                                    label = item.optString("label", "Target").take(26),
                                    left = (ln / 1000f) * screenW,
                                    top = (tn / 1000f) * screenH,
                                    right = (rn / 1000f) * screenW,
                                    bottom = (bn / 1000f) * screenH,
                                    tone = tone
                                )
                            )
                        }
                    }
                }
            }
            MissionStateBus.setHighlights(boxes)
            MissionStateBus.setLatestScreenExplanation(explanation)
            if (appendToChat) {
                repository.appendChat("MAYA", explanation, "${resp.providerName} · ${resp.modelUsed}", resp.latencyMs)
            }
            if (speakResult && settings.voiceRepliesEnabled) {
                voiceEngine.speak(explanation, settings.persona)
            }
            explanation
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val err = "Screen analysis failed: ${e.localizedMessage}"
            MissionStateBus.setLatestScreenExplanation(err)
            err
        }
    }

    fun executeMacro(macro: MacroWorkflowEntity) {
        scope.launch {
            repository.incrementMacroRun(macro.id)
            val settings = repository.settings.first()
            MissionStateBus.log("MACRO", "Executing workflow: ${macro.name}")

            val stepsArray = runCatching { JSONArray(macro.stepsJson) }.getOrNull() ?: return@launch
            for (i in 0 until stepsArray.length()) {
                val obj = stepsArray.optJSONObject(i) ?: continue
                val type = obj.optString("type").uppercase()
                val value = obj.optString("value")
                when (type) {
                    "LAUNCH_APP" -> appResolver.launchAppByName(value)
                    "WAIT_MS" -> delay(value.toLongOrNull()?.coerceIn(200L, 10_000L) ?: 1000L)
                    "SPEAK" -> voiceEngine.speak(value, settings.persona)
                    "FLASHLIGHT" -> telemetry.setFlashlight(value.equals("on", true) || value == "true")
                    "VOLUME" -> telemetry.setMediaVolumePercent(value.toIntOrNull() ?: 50)
                    "BRIGHTNESS" -> telemetry.setScreenBrightnessPercent(value.toIntOrNull() ?: 60)
                    "PROTOCOL" -> {
                        val proto = repository.getProtocolsOnce().firstOrNull { it.id == value }
                        if (proto != null) {
                            telemetry.applyStarkProtocol(proto)
                            repository.setActiveProtocolId(proto.id)
                        }
                    }
                    "EXPLAIN_SCREEN" -> explainLiveScreen(value.ifBlank { "Explain what is on my screen." })
                    "AUTONOMOUS_MISSION" -> {
                        startMission(value)
                        return@launch
                    }
                }
                delay(280L)
            }
            repository.appendChat("MAYA", "Macro \"${macro.name}\" completed (${stepsArray.length()} steps).", "MACRO ENGINE")
        }
    }

    private suspend fun executeAtomicTool(
        tool: String,
        accessibility: MayaAccessibilityService,
        targetNode: AccessibilityUiNode?,
        xNorm: Float,
        yNorm: Float,
        endXNorm: Float,
        endYNorm: Float,
        textArg: String,
        appArg: String,
        reason: String,
        tapDurationMs: Long
    ): Boolean {
        return when (tool) {
            "open_app" -> appResolver.launchAppByName(appArg.ifBlank { textArg }).launched
            "tap_node" -> {
                when {
                    targetNode != null -> accessibility.tapHumanLike(
                        x = targetNode.bounds.exactCenterX(),
                        y = targetNode.bounds.exactCenterY(),
                        label = targetNode.bestLabel.take(22),
                        tapDurationMs = tapDurationMs
                    )
                    xNorm in 1f..999f && yNorm in 1f..999f -> accessibility.tapNormalized(
                        xNorm = xNorm,
                        yNorm = yNorm,
                        label = reason.take(22),
                        tapDurationMs = tapDurationMs
                    )
                    else -> false
                }
            }
            "tap_coords" -> {
                if (xNorm in 1f..999f && yNorm in 1f..999f) {
                    accessibility.tapNormalized(xNorm, yNorm, reason.take(22), tapDurationMs)
                } else false
            }
            "long_press" -> {
                if (targetNode != null) {
                    accessibility.longPressHumanLike(
                        targetNode.bounds.exactCenterX(),
                        targetNode.bounds.exactCenterY(),
                        "Hold ${targetNode.bestLabel.take(16)}"
                    )
                } else if (xNorm in 1f..999f && yNorm in 1f..999f) {
                    accessibility.tapNormalized(xNorm, yNorm, "Hold ${reason.take(16)}", tapDurationMs = 580L)
                } else false
            }
            "swipe" -> {
                if (xNorm in 1f..999f && yNorm in 1f..999f && endXNorm in 1f..999f && endYNorm in 1f..999f) {
                    accessibility.swipeNormalized(xNorm, yNorm, endXNorm, endYNorm, reason.take(22))
                } else {
                    accessibility.scrollScreen(forward = true)
                }
            }
            "type_text" -> {
                if (targetNode != null) {
                    accessibility.tapHumanLike(
                        targetNode.bounds.exactCenterX(),
                        targetNode.bounds.exactCenterY(),
                        "Focus Input",
                        tapDurationMs
                    )
                    delay(260L)
                } else if (xNorm in 1f..999f && yNorm in 1f..999f) {
                    accessibility.tapNormalized(xNorm, yNorm, "Focus Input", tapDurationMs)
                    delay(260L)
                }
                accessibility.typeTextSmart(textArg)
            }
            "scroll_forward", "scroll_down" -> accessibility.scrollScreen(forward = true)
            "scroll_backward", "scroll_up" -> accessibility.scrollScreen(forward = false)
            "press_back" -> accessibility.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            "press_home" -> accessibility.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            "open_recents" -> accessibility.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
            "open_notifications" -> accessibility.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
            "toggle_flashlight" -> telemetry.setFlashlight(textArg.equals("on", true)).first
            "set_volume" -> {
                telemetry.setMediaVolumePercent(textArg.toIntOrNull() ?: 50)
                true
            }
            "wait" -> {
                delay(textArg.toLongOrNull()?.coerceIn(300L, 4000L) ?: 1000L)
                true
            }
            else -> false
        }
    }

    private fun isDestructiveUninstallOrDelete(
        tool: String,
        targetLabel: String,
        reason: String,
        packageName: String
    ): Boolean {
        if (tool in setOf("scroll_forward", "scroll_backward", "wait", "press_back", "press_home", "open_app")) {
            return false
        }
        val combined = "$targetLabel $reason $packageName".lowercase()
        val destructiveKeywords = listOf(
            "uninstall",
            "delete file",
            "delete permanently",
            "erase all",
            "factory reset",
            "format storage",
            "clear all data",
            "remove app"
        )
        return destructiveKeywords.any { combined.contains(it) } ||
            (packageName.contains("packageinstaller") && combined.contains("ok"))
    }

    private suspend fun handleForegroundPackageForGameMode(pkg: String) {
        val settings = repository.settings.first()
        if (!settings.autoGameSwitchEnabled) return
        val protocols = repository.getProtocolsOnce()
        val matchedGame = protocols.firstOrNull { proto ->
            proto.category == "GAME" && proto.boundPackagesCsv.split(",")
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .any { bound -> pkg.startsWith(bound, ignoreCase = true) }
        }
        if (matchedGame != null && autoGameActiveProtocolId != matchedGame.id) {
            autoGameActiveProtocolId = matchedGame.id
            telemetry.applyStarkProtocol(matchedGame)
            repository.setActiveProtocolId(matchedGame.id)
            replayBuffer.clearReplay()
            MissionStateBus.log("AUTO_GAME", "Detected ${pkg.substringAfterLast('.')} -> Activated ${matchedGame.name}")
            if (settings.voiceRepliesEnabled) {
                voiceEngine.speak("${matchedGame.name} engaged automatically.", StarkPersona.TACTICAL_COMBAT_HUD)
            }
        } else if (matchedGame == null && autoGameActiveProtocolId != null && pkg != context.packageName) {
            autoGameActiveProtocolId = null
            val normal = protocols.firstOrNull { it.id == "normal_daily" } ?: return
            telemetry.applyStarkProtocol(normal)
            repository.setActiveProtocolId(normal.id)
            MissionStateBus.log("AUTO_GAME", "Game closed -> Reverted to Normal Daily Mode")
        }
    }

    private fun getFallbackScreenSize(): Pair<Int, Int> {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.currentWindowMetrics.bounds
            b.width().coerceAtLeast(1) to b.height().coerceAtLeast(1)
        } else {
            val dm = context.resources.displayMetrics
            dm.widthPixels.coerceAtLeast(1) to dm.heightPixels.coerceAtLeast(1)
        }
    }

    private fun buildStepPlannerPrompt(
        goal: String,
        snapshot: ScreenSnapshot,
        screenW: Int,
        screenH: Int,
        hasVisionImage: Boolean,
        stepNumber: Int,
        maxSteps: Int,
        completedTargets: Set<String>,
        recentSteps: List<MissionStepEntry>
    ): String {
        val nodesText = snapshot.nodes.take(38).joinToString("\n") { n ->
            val cxNorm = ((n.bounds.exactCenterX() / screenW.toFloat()) * 1000).toInt()
            val cyNorm = ((n.bounds.exactCenterY() / screenH.toFloat()) * 1000).toInt()
            "[#${n.index}] ($cxNorm,$cyNorm) \"${n.bestLabel.take(36)}\" " +
                "${if (n.isClickable) "CLICK " else ""}${if (n.isEditable) "EDIT " else ""}${if (n.isScrollable) "SCROLL " else ""}${if (n.isChecked) "CHECKED" else ""}"
        }
        val doneList = if (completedTargets.isEmpty()) "none" else completedTargets.joinToString(", ")
        val history = recentSteps.joinToString(" -> ") { "#${it.stepNumber}:${it.toolName}(${it.detail.take(35)})" }
        return """
            MISSION GOAL: $goal
            STEP: $stepNumber / $maxSteps
            ACTIVE APP PACKAGE: ${snapshot.packageName}
            LIVE SCREEN IMAGE ATTACHED: $hasVisionImage (annotated with numbered cyan [#index] boxes and 0..1000 grid)
            ALREADY PROCESSED ITEMS (never repeat): $doneList
            RECENT STEPS: ${history.ifBlank { "none" }}
            VISIBLE ANDROID UI NODES (with normalized 0..1000 center coordinates):
            $nodesText

            Choose the exact next atomic human-hand action to complete the goal.
        """.trimIndent()
    }

    private fun parseJsonObjectSafe(raw: String): JSONObject {
        val trimmed = raw.trim()
        runCatching { return JSONObject(trimmed) }
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        if (start >= 0 && end > start) {
            runCatching { return JSONObject(trimmed.substring(start, end + 1)) }
        }
        return JSONObject().put("tool", "done").put("reason", trimmed.take(180))
    }

    companion object {
        private val OPEN_GOAL_REGEX = Regex("^(?:open|launch|go to|start)\\s+([a-zA-Z0-9._-]+)", RegexOption.IGNORE_CASE)
        private const val AGENT_SYSTEM_PROMPT = """
            You are M.A.Y.A., an autonomous live-screen Android control agent running on a Motorola Moto G57 Power.
            You receive BOTH the live screenshot annotated with numbered [#index] Set-of-Mark boxes & a 0..1000 coordinate grid AND the Accessibility UI node list.
            Respond ONLY with valid JSON:
            {
              "tool": "open_app|tap_node|tap_coords|long_press|swipe|type_text|scroll_forward|scroll_backward|press_back|press_home|open_recents|open_notifications|toggle_flashlight|set_volume|wait|done",
              "node_index": 5,
              "x_norm": 500,
              "y_norm": 500,
              "end_x_norm": -1,
              "end_y_norm": -1,
              "text": "",
              "app_name": "",
              "mark_completed_item": "",
              "reason": "Short action summary",
              "spoken_note": "Brief spoken completion summary if tool is done"
            }
            CRITICAL RULES:
            - Prefer tap_node with visible [#index] whenever an interactive node matches.
            - If the button/icon is visible in the live screenshot (e.g. game HUD, WebView, icon without label), use tap_coords with exact normalized 0..1000 coordinates (x_norm, y_norm) read from the image grid!
            - Always fill BOTH node_index (if matched) AND x_norm/y_norm as backup coordinates.
            - Track already handled list items in mark_completed_item so loops never repeat items.
            - Return tool="done" as soon as the user's goal is achieved.
        """
    }
}
