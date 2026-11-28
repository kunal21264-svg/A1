package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ai.StarkPersona
import com.example.engine.MissionStatus
import com.example.ui.MayaViewModel
import com.example.ui.components.ArcReactorOrb
import com.example.ui.components.StarkBadge
import com.example.ui.components.StarkPanelCard
import com.example.ui.components.StarkSectionHeader
import com.example.ui.theme.LocalStarkColors

@Composable
fun CockpitScreen(
    viewModel: MayaViewModel,
    onOpenCalibration: () -> Unit,
    onRequestMicPermission: () -> Unit,
    onRequestLiveScreenCapture: () -> Unit
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val mission by viewModel.missionState.collectAsStateWithLifecycle()
    val messages by viewModel.chatMessages.collectAsStateWithLifecycle()
    val isListening by viewModel.isListening.collectAsStateWithLifecycle()
    val isThinking by viewModel.isThinking.collectAsStateWithLifecycle()
    val streamingReply by viewModel.streamingReply.collectAsStateWithLifecycle()
    val streamingRoute by viewModel.streamingRouteLabel.collectAsStateWithLifecycle()
    val isLiveMirroring by viewModel.isLiveMirroring.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()

    val stark = LocalStarkColors.current
    val listState = rememberLazyListState()
    var missionInput by remember { mutableStateOf("") }
    var chatInput by remember { mutableStateOf("") }

    val missionActive = mission.status != MissionStatus.IDLE &&
        mission.status != MissionStatus.COMPLETED &&
        mission.status != MissionStatus.ABORTED &&
        mission.status != MissionStatus.ERROR

    val visibleMessages = remember(messages) { messages.takeLast(24) }

    // Smoothly auto-scroll to newest chat message or live streaming reply
    LaunchedEffect(visibleMessages.size, isThinking) {
        val lastIndex = listState.layoutInfo.totalItemsCount - 1
        if (lastIndex >= 0 && (visibleMessages.size > 1 || isThinking)) {
            listState.animateScrollToItem(lastIndex)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 14.dp),
            contentPadding = PaddingValues(top = 10.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Isolated Hero Arc-Reactor Cockpit Banner (RMS & telemetry isolated so chat never recomposes!)
            item(key = "hero_banner") {
                HeroArcReactorBanner(
                    viewModel = viewModel,
                    selectedPersona = settings.persona,
                    isListening = isListening,
                    missionActive = missionActive,
                    isThinking = isThinking,
                    micGranted = permissions.micGranted,
                    onRequestMicPermission = onRequestMicPermission
                )
            }

            // 2. Permission Calibration Banner if Accessibility or Overlay is off
            if (!permissions.accessibilityEnabled || !permissions.overlayGranted) {
                item(key = "calibration_banner") {
                    StarkPanelCard(borderColor = stark.gold.copy(alpha = 0.7f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "System Calibration (${permissions.readyCount}/6 Ready)",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = stark.gold
                                )
                                Text(
                                    text = "Enable Accessibility Hand Engine & Floating HUD Overlay for physical taps across apps.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Button(
                                onClick = onOpenCalibration,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = stark.gold,
                                    contentColor = MaterialTheme.colorScheme.background
                                ),
                                modifier = Modifier.testTag("open_calibration_button")
                            ) {
                                Text("Calibrate")
                            }
                        }
                    }
                }
            }

            // 3. Destructive-Only Uninstall/Delete Gate Prompt (when paused)
            mission.destructiveGate?.let { gate ->
                item(key = "destructive_gate") {
                    StarkPanelCard(borderColor = stark.crimson) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = "Destructive Gate Warning",
                                tint = stark.crimson
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "DESTRUCTIVE ACTION CONFIRMATION",
                                style = MaterialTheme.typography.titleSmall,
                                color = stark.crimson
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "${gate.actionDescription}\nTarget: ${gate.targetLabel}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = { viewModel.decideDestructiveGate(false) },
                                colors = ButtonDefaults.buttonColors(containerColor = stark.crimson),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("gate_reject_button")
                            ) {
                                Text("Abort")
                            }
                            Button(
                                onClick = { viewModel.decideDestructiveGate(true) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = stark.gold,
                                    contentColor = MaterialTheme.colorScheme.background
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("gate_approve_button")
                            ) {
                                Text("Confirm Delete")
                            }
                        }
                    }
                }
            }

            // 4. Autonomous Human-Hand Mission Control Panel
            item(key = "mission_panel") {
                StarkPanelCard(
                    borderColor = if (missionActive) stark.gold else stark.borderSubtle
                ) {
                    StarkSectionHeader(
                        title = "Autonomous Human-Hand Mission",
                        subtitle = "Closed-loop up to ${settings.maxMissionSteps} steps · Volume-Down = <30ms Abort",
                        icon = Icons.Default.PanTool,
                        trailing = {
                            if (missionActive) {
                                Button(
                                    onClick = { viewModel.abortMissionAndSpeech() },
                                    colors = ButtonDefaults.buttonColors(containerColor = stark.crimson),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    modifier = Modifier.testTag("abort_mission_button")
                                ) {
                                    Icon(Icons.Default.StopCircle, contentDescription = "Abort Mission", modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("ABORT")
                                }
                            }
                        }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = missionInput,
                        onValueChange = { missionInput = it },
                        placeholder = {
                            Text("e.g. Open telegame and mute all chats one by one")
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("mission_goal_input"),
                        trailingIcon = {
                            IconButton(
                                onClick = {
                                    if (missionInput.isNotBlank()) {
                                        viewModel.startAutonomousMission(missionInput)
                                        missionInput = ""
                                    }
                                },
                                modifier = Modifier.testTag("launch_mission_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Bolt,
                                    contentDescription = "Launch Autonomous Hand Mission",
                                    tint = stark.gold
                                )
                            }
                        }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val presets = listOf(
                            "Open telegame & mute chats" to "Open telegame and mute notifications for unmuted chats one by one",
                            "Open chrone & search" to "Open chrone and search Snapdragon 6s Gen 4 gaming benchmarks",
                            "Open whatapp & draft" to "Open whatapp, find Mom, and type I will be home at 8"
                        )
                        presets.forEach { (label, fullGoal) ->
                            OutlinedButton(
                                onClick = { viewModel.startAutonomousMission(fullGoal) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(label, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }

                    if (mission.steps.isNotEmpty() || missionActive || mission.lastError != null) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${mission.status.name} · STEP ${mission.currentStep}/${mission.maxSteps}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (mission.status == MissionStatus.ERROR || mission.status == MissionStatus.ABORTED) {
                                            stark.crimson
                                        } else {
                                            stark.gold
                                        }
                                    )
                                    if (mission.completedTargets.isNotEmpty()) {
                                        Text(
                                            text = "${mission.completedTargets.size} tracked",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = stark.emerald
                                        )
                                    }
                                }
                                Text(
                                    text = mission.lastError ?: mission.statusBanner,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                mission.steps.takeLast(5).forEach { step ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = null,
                                            tint = if (step.verified) stark.emerald else stark.gold,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "#${step.stepNumber} [${step.toolName}] ${step.detail}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 5. Quick Live Vision & Offline Skills Row
            item(key = "quick_skills_row") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            if (isLiveMirroring) viewModel.stopLiveScreenMirroring() else onRequestLiveScreenCapture()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isLiveMirroring) stark.emerald else MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.background
                        ),
                        modifier = Modifier.testTag("cockpit_live_screen_button")
                    ) {
                        Icon(Icons.Default.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isLiveMirroring) "Screen LIVE ●" else "See My Screen Live")
                    }
                    OutlinedButton(
                        onClick = { viewModel.explainCurrentScreen() },
                        modifier = Modifier.testTag("quick_explain_screen_button")
                    ) {
                        Text("Explain Screen")
                    }
                    OutlinedButton(
                        onClick = { viewModel.toggleFlashlightQuick() },
                        modifier = Modifier.testTag("quick_flashlight_button")
                    ) {
                        Icon(Icons.Default.FlashlightOn, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Torch")
                    }
                    OutlinedButton(
                        onClick = { viewModel.sendChatOrCommand("System telemetry status") },
                        modifier = Modifier.testTag("quick_telemetry_button")
                    ) {
                        Text("0ms Telemetry")
                    }
                    OutlinedButton(
                        onClick = { viewModel.toggleLiveVoice() },
                        modifier = Modifier.testTag("quick_voice_button")
                    ) {
                        Icon(
                            imageVector = if (isListening) Icons.Default.MicOff else Icons.Default.Mic,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isListening) "Mute Mic" else "Live Voice")
                    }
                }
            }

            // 6. Conversational Neural Feed Header
            item(key = "chat_header") {
                StarkSectionHeader(
                    title = "Neural Command Stream",
                    subtitle = if (isThinking) "Streaming · ${streamingRoute.ifBlank { "Multi-Brain Pool" }}" else "Streaming AI Chat + 0ms Offline Skills",
                    trailing = {
                        IconButton(
                            onClick = { viewModel.clearChatHistory() },
                            modifier = Modifier.testTag("clear_chat_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteSweep,
                                contentDescription = "Clear Chat History",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                )
            }

            // 7. Chat Messages
            items(visibleMessages, key = { it.id }) { msg ->
                val isUser = msg.role == "USER"
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isUser) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        border = BorderStroke(
                            1.dp,
                            if (isUser) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                            else stark.borderSubtle
                        ),
                        modifier = Modifier.fillMaxWidth(0.92f)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (isUser) "YOU" else "M.A.Y.A.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isUser) MaterialTheme.colorScheme.primary else stark.gold,
                                    fontWeight = FontWeight.Bold
                                )
                                if (msg.providerBadge.isNotBlank()) {
                                    val latencyText = if (msg.latencyMs > 0) " · ${msg.latencyMs}ms" else ""
                                    Text(
                                        text = "${msg.providerBadge}$latencyText",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = msg.text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            // 8. Live Streaming / Thinking Bubble (immediate <1s feedback!)
            if (isThinking || streamingReply.isNotBlank()) {
                item(key = "live_streaming_bubble") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Start
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)),
                            modifier = Modifier.fillMaxWidth(0.92f)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(13.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "M.A.Y.A. LIVE",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = stark.emerald,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Text(
                                        text = streamingRoute.ifBlank { "Routing..." }.take(34),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = streamingReply.ifBlank { "Thinking..." },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }

        // 9. Pinned Bottom Chat & Quick Command Composer (always visible!)
        HorizontalDivider(color = stark.borderSubtle)
        Surface(
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = chatInput,
                    onValueChange = { chatInput = it },
                    placeholder = { Text("Ask M.A.Y.A. or issue any command...") },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 50.dp)
                        .testTag("chat_command_input"),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (chatInput.isNotBlank()) {
                                viewModel.sendChatOrCommand(chatInput)
                                chatInput = ""
                            }
                        }
                    )
                )
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = {
                        if (chatInput.isNotBlank()) {
                            viewModel.sendChatOrCommand(chatInput)
                            chatInput = ""
                        }
                    },
                    contentPadding = PaddingValues(14.dp),
                    modifier = Modifier.testTag("send_chat_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Send Command"
                    )
                }
            }
        }
    }
}

/**
 * Isolated Hero Banner Composable so high-frequency microphone RMS & telemetry updates
 * NEVER trigger recomposition of the chat feed or input box.
 */
@Composable
private fun HeroArcReactorBanner(
    viewModel: MayaViewModel,
    selectedPersona: StarkPersona,
    isListening: Boolean,
    missionActive: Boolean,
    isThinking: Boolean,
    micGranted: Boolean,
    onRequestMicPermission: () -> Unit
) {
    val partialTranscript by viewModel.partialTranscript.collectAsStateWithLifecycle()
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val lastRoute by viewModel.lastActiveRoute.collectAsStateWithLifecycle()
    val stark = LocalStarkColors.current

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        color = MaterialTheme.colorScheme.surface
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Image(
                painter = painterResource(id = R.drawable.img_stark_hud_banner_1795794082909),
                contentDescription = "M.A.Y.A. Stark Hologram Cockpit Backdrop",
                contentScale = ContentScale.Crop,
                alpha = 0.28f,
                modifier = Modifier.matchParentSize()
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Transparent,
                                MaterialTheme.colorScheme.background.copy(alpha = 0.85f)
                            )
                        )
                    )
            )
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "M.A.Y.A. STANDALONE",
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Moto G57 Power · ${telemetry.batteryPercent}% · ${telemetry.batteryTempC}°C · ${"%.1f".format(telemetry.ramUsedGb)}/${"%.0f".format(telemetry.ramTotalGb)}GB RAM",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        StarkBadge(
                            text = lastRoute.take(36),
                            color = stark.emerald,
                            containerColor = stark.emeraldContainer
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    ReactiveArcReactorOrb(
                        viewModel = viewModel,
                        isListening = isListening,
                        isActiveMission = missionActive,
                        isThinking = isThinking,
                        micGranted = micGranted,
                        onRequestMicPermission = onRequestMicPermission
                    )
                }

                if (isListening || partialTranscript.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = if (partialTranscript.isNotBlank()) "Hearing: \"$partialTranscript\"" else "Live Voice listening · Say a command or say 'Stop'...",
                        style = MaterialTheme.typography.labelMedium,
                        color = stark.emerald
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StarkPersona.entries.forEach { persona ->
                        val selected = selectedPersona == persona
                        FilterChip(
                            selected = selected,
                            onClick = { viewModel.setPersona(persona) },
                            label = {
                                Text(
                                    text = persona.shortLabel,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier.testTag("persona_${persona.name.lowercase()}")
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReactiveArcReactorOrb(
    viewModel: MayaViewModel,
    isListening: Boolean,
    isActiveMission: Boolean,
    isThinking: Boolean,
    micGranted: Boolean,
    onRequestMicPermission: () -> Unit
) {
    val rmsLevel by viewModel.rmsLevel.collectAsStateWithLifecycle()
    ArcReactorOrb(
        isListening = isListening,
        isActiveMission = isActiveMission,
        isThinking = isThinking,
        rmsLevel = rmsLevel,
        size = 86.dp,
        onClick = {
            if (!micGranted) {
                onRequestMicPermission()
            } else {
                viewModel.toggleLiveVoice()
            }
        }
    )
}
