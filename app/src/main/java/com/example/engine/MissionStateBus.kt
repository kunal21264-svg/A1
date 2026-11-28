package com.example.engine

import android.graphics.Rect
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

enum class MissionStatus {
    IDLE,
    OBSERVING,
    PLANNING,
    EXECUTING,
    VERIFYING,
    AWAITING_DESTRUCTIVE_GATE,
    COMPLETED,
    ABORTED,
    ERROR
}

enum class HighlightTone {
    CYAN,    // Interactive button/control
    EMERALD, // Verified / HUD meter
    GOLD,    // Warning / active autonomous target
    CRIMSON  // Destructive / error traceback
}

data class OverlayHighlight(
    val id: String,
    val label: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val tone: HighlightTone = HighlightTone.CYAN
)

data class HandCursorState(
    val visible: Boolean = false,
    val startX: Float = 0f,
    val startY: Float = 0f,
    val targetX: Float = 0f,
    val targetY: Float = 0f,
    val actionLabel: String = "",
    val isSwiping: Boolean = false,
    val pulseTimestampMs: Long = 0L
)

data class MissionStepEntry(
    val stepNumber: Int,
    val timestamp: String,
    val observedApp: String,
    val toolName: String,
    val detail: String,
    val verified: Boolean,
    val providerUsed: String
)

data class DestructiveGatePrompt(
    val actionDescription: String,
    val targetLabel: String,
    val reason: String
)

data class AutonomousMissionState(
    val missionId: String = "",
    val goal: String = "",
    val status: MissionStatus = MissionStatus.IDLE,
    val currentStep: Int = 0,
    val maxSteps: Int = 25,
    val statusBanner: String = "Standing by · Ready for autonomous hand mission",
    val activeProvider: String = "",
    val steps: List<MissionStepEntry> = emptyList(),
    val completedTargets: Set<String> = emptySet(),
    val destructiveGate: DestructiveGatePrompt? = null,
    val lastError: String? = null
)

data class AccessibilityUiNode(
    val index: Int,
    val text: String,
    val contentDesc: String,
    val viewId: String,
    val className: String,
    val bounds: Rect,
    val isClickable: Boolean,
    val isEditable: Boolean,
    val isScrollable: Boolean,
    val isChecked: Boolean
) {
    val bestLabel: String
        get() = text.ifBlank { contentDesc }.ifBlank { viewId.substringAfterLast('/') }.ifBlank { className.substringAfterLast('.') }
}

data class ScreenSnapshot(
    val packageName: String,
    val nodes: List<AccessibilityUiNode>,
    val treeHash: Int,
    val capturedAtMs: Long = System.currentTimeMillis()
)

data class DiagnosticLogEntry(
    val id: Long = 0L,
    val time: String,
    val tag: String,
    val message: String,
    val isError: Boolean = false
)

/**
 * Shared real-time StateFlow bus synchronizing MainActivity Compose UI,
 * MayaAccessibilityService, FloatingHudService, and AutonomousAgentOrchestrator.
 */
object MissionStateBus {
    private val nextLogId = AtomicLong(0L)
    private val timeFormat = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat("HH:mm:ss", Locale.US)
    }

    private val _missionState = MutableStateFlow(AutonomousMissionState())
    val missionState: StateFlow<AutonomousMissionState> = _missionState.asStateFlow()

    private val _highlights = MutableStateFlow<List<OverlayHighlight>>(emptyList())
    val highlights: StateFlow<List<OverlayHighlight>> = _highlights.asStateFlow()

    private val _handCursor = MutableStateFlow(HandCursorState())
    val handCursor: StateFlow<HandCursorState> = _handCursor.asStateFlow()

    private val _accessibilityConnected = MutableStateFlow(false)
    val accessibilityConnected: StateFlow<Boolean> = _accessibilityConnected.asStateFlow()

    private val _floatingHudRunning = MutableStateFlow(false)
    val floatingHudRunning: StateFlow<Boolean> = _floatingHudRunning.asStateFlow()

    private val _foregroundPackage = MutableStateFlow("com.example")
    val foregroundPackage: StateFlow<String> = _foregroundPackage.asStateFlow()

    private val _diagnosticLogs = MutableStateFlow<List<DiagnosticLogEntry>>(emptyList())
    val diagnosticLogs: StateFlow<List<DiagnosticLogEntry>> = _diagnosticLogs.asStateFlow()

    private val _latestScreenExplanation = MutableStateFlow<String?>(null)
    val latestScreenExplanation: StateFlow<String?> = _latestScreenExplanation.asStateFlow()

    @Volatile
    var onInstantAbortRequested: (() -> Unit)? = null

    @Volatile
    var onGateDecision: ((Boolean) -> Unit)? = null

    @Volatile
    var onHudExplainScreenRequested: (() -> Unit)? = null

    @Volatile
    var onHudVoiceToggleRequested: (() -> Unit)? = null

    @Volatile
    var onHudLiveWatchToggleRequested: (() -> Unit)? = null

    @Volatile
    var onHudDirectMissionRequested: ((String) -> Unit)? = null

    @Volatile
    var onForegroundAppChanged: ((String) -> Unit)? = null

    fun updateMission(transform: (AutonomousMissionState) -> AutonomousMissionState) {
        _missionState.update(transform)
    }

    fun setHighlights(boxes: List<OverlayHighlight>) {
        _highlights.value = boxes
    }

    fun clearOverlayVisuals() {
        _highlights.value = emptyList()
        _handCursor.value = HandCursorState(visible = false)
    }

    fun setHandCursor(state: HandCursorState) {
        _handCursor.value = state
    }

    fun setAccessibilityConnected(connected: Boolean) {
        _accessibilityConnected.value = connected
        log("ACCESSIBILITY", if (connected) "Human-Hand Accessibility Engine ONLINE" else "Accessibility Engine disconnected")
    }

    fun setFloatingHudRunning(running: Boolean) {
        _floatingHudRunning.value = running
    }

    fun setForegroundPackage(pkg: String) {
        if (pkg.isNotBlank() && pkg != _foregroundPackage.value) {
            _foregroundPackage.value = pkg
            onForegroundAppChanged?.invoke(pkg)
        }
    }

    fun setLatestScreenExplanation(text: String?) {
        _latestScreenExplanation.value = text
    }

    fun triggerInstantAbort(source: String) {
        log("ABORT", "Instant <30ms abort triggered by $source", isError = true)
        clearOverlayVisuals()
        onInstantAbortRequested?.invoke()
    }

    fun submitGateDecision(approved: Boolean) {
        onGateDecision?.invoke(approved)
    }

    fun log(tag: String, message: String, isError: Boolean = false) {
        val entry = DiagnosticLogEntry(
            id = nextLogId.incrementAndGet(),
            time = timeFormat.get()!!.format(Date()),
            tag = tag,
            message = message,
            isError = isError
        )
        _diagnosticLogs.update { current ->
            (listOf(entry) + current).take(80)
        }
    }
}
