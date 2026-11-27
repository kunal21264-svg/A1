package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.RemoveRedEye
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.StopScreenShare
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.MayaViewModel
import com.example.ui.components.StarkBadge
import com.example.ui.components.StarkPanelCard
import com.example.ui.components.StarkSectionHeader
import com.example.ui.theme.LocalStarkColors
import kotlin.math.roundToInt

@Composable
fun VisionHudScreen(
    viewModel: MayaViewModel,
    onOpenOverlaySettings: () -> Unit,
    onRequestLiveScreenCapture: () -> Unit
) {
    DisposableEffect(Unit) {
        viewModel.setVisionPreviewVisible(true)
        onDispose { viewModel.setVisionPreviewVisible(false) }
    }

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val hudRunning by viewModel.floatingHudRunning.collectAsStateWithLifecycle()
    val isLiveMirroring by viewModel.isLiveMirroring.collectAsStateWithLifecycle()
    val isLiveWatchActive by viewModel.isLiveWatchActive.collectAsStateWithLifecycle()
    val liveScreenFrame by viewModel.livePreviewThumbnail.collectAsStateWithLifecycle()
    val liveResolution by viewModel.liveCaptureResolution.collectAsStateWithLifecycle()
    val liveFramesCount by viewModel.liveFramesCount.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val replayFrames by viewModel.replayFrames.collectAsStateWithLifecycle()
    val clipboardAlert by viewModel.clipboardAlert.collectAsStateWithLifecycle()
    val latestExplanation by viewModel.latestScreenExplanation.collectAsStateWithLifecycle()
    val stark = LocalStarkColors.current

    var screenQuestion by remember { mutableStateOf("Explain what is on my screen and highlight important buttons.") }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp),
        contentPadding = PaddingValues(top = 10.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. TRUE LIVE SCREEN VISION ENGINE (MediaProjection + Continuous Watch Mode)
        item {
            StarkPanelCard(
                borderColor = if (isLiveMirroring) stark.emerald else stark.gold
            ) {
                StarkSectionHeader(
                    title = "Live Screen Vision Stream",
                    subtitle = "Grants real-time MediaProjection screen sight so M.A.Y.A. sees EVERY pixel & controls apps live.",
                    icon = Icons.Default.ScreenShare,
                    trailing = {
                        StarkBadge(
                            text = if (isLiveMirroring) "LIVE · $liveResolution" else "STANDBY",
                            color = if (isLiveMirroring) stark.emerald else stark.gold,
                            containerColor = if (isLiveMirroring) stark.emeraldContainer else stark.goldContainer
                        )
                    }
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (isLiveMirroring) {
                                viewModel.stopLiveScreenMirroring()
                            } else {
                                onRequestLiveScreenCapture()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isLiveMirroring) stark.crimson else stark.emerald,
                            contentColor = MaterialTheme.colorScheme.background
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("toggle_live_screen_vision_button")
                    ) {
                        Icon(
                            imageVector = if (isLiveMirroring) Icons.Default.StopScreenShare else Icons.Default.ScreenShare,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isLiveMirroring) "Stop Live Screen" else "Start Live Screen Vision")
                    }
                    OutlinedButton(
                        onClick = { viewModel.toggleLiveWatchMode() },
                        modifier = Modifier.testTag("toggle_live_watch_mode_button")
                    ) {
                        Text(if (isLiveWatchActive) "Stop Watch" else "Live Watch")
                    }
                }

                // Real-time mirrored preview monitor when active
                liveScreenFrame?.let { bmp ->
                    if (!bmp.isRecycled) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, stark.emerald.copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(8.dp)) {
                                Text(
                                    text = "LIVE VISION FEED · Frames captured: $liveFramesCount · Set-of-Mark 0..1000 Active",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = stark.emerald
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Live mirrored screen frame seen by M.A.Y.A.",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(190.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Floating Arc-Reactor HUD & Live Opacity Sync
        item {
            StarkPanelCard(
                borderColor = if (hudRunning) stark.emerald else MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            ) {
                StarkSectionHeader(
                    title = "Floating Arc-Reactor Mini HUD",
                    subtitle = "Tap orb over any app for MIC, LIVE Watch, SEE, ACT (type hand command), & Crimson STOP.",
                    icon = Icons.Default.Layers,
                    trailing = {
                        StarkBadge(
                            text = if (hudRunning) "ACTIVE" else "OFFLINE",
                            color = if (hudRunning) stark.emerald else MaterialTheme.colorScheme.onSurfaceVariant,
                            containerColor = if (hudRunning) stark.emeraldContainer else MaterialTheme.colorScheme.surfaceVariant
                        )
                    }
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (!permissions.overlayGranted) {
                                onOpenOverlaySettings()
                            } else {
                                viewModel.toggleFloatingHud()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (hudRunning) stark.crimson else MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("toggle_floating_hud_button")
                    ) {
                        Text(
                            if (!permissions.overlayGranted) "Grant Overlay Permission"
                            else if (hudRunning) "Stop Floating HUD"
                            else "Launch Floating HUD"
                        )
                    }
                    OutlinedButton(
                        onClick = { viewModel.triggerTestOverlayHighlights() },
                        modifier = Modifier.testTag("test_overlay_highlights_button")
                    ) {
                        Text("Test Highlights")
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Live HUD Opacity (Synced)", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "${(settings.hudOpacity * 100).roundToInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Slider(
                    value = settings.hudOpacity,
                    onValueChange = { viewModel.setHudOpacity(it) },
                    valueRange = 0.35f..1.0f,
                    modifier = Modifier.testTag("hud_opacity_slider")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Pin Floating HUD Position", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Locks the Arc-Reactor orb in place while gaming",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.hudPinned,
                        onCheckedChange = { viewModel.setHudPinned(it) }
                    )
                }
            }
        }

        // 3. Human-Hand Gesture Calibration
        item {
            StarkPanelCard {
                StarkSectionHeader(
                    title = "Autonomous Human-Hand Tuning",
                    subtitle = "Bezier curved touch glide, tap duration & max multi-step loop ceiling.",
                    icon = Icons.Default.TouchApp
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Physical Tap Duration", style = MaterialTheme.typography.bodyMedium)
                    Text("${settings.handDurationMs} ms", style = MaterialTheme.typography.labelMedium, color = stark.gold)
                }
                Slider(
                    value = settings.handDurationMs.toFloat(),
                    onValueChange = { viewModel.setHandDurationMs(it.roundToInt()) },
                    valueRange = 60f..180f
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Max Closed-Loop Mission Steps", style = MaterialTheme.typography.bodyMedium)
                    Text("${settings.maxMissionSteps} steps", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
                Slider(
                    value = settings.maxMissionSteps.toFloat(),
                    onValueChange = { viewModel.setMaxMissionSteps(it.roundToInt()) },
                    valueRange = 5f..30f
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Voice Narration & Spoken Callouts", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = settings.voiceRepliesEnabled,
                        onCheckedChange = { viewModel.setVoiceReplies(it) }
                    )
                }
            }
        }

        // 4. Live Screen Explainer + Hand Takeover
        item {
            StarkPanelCard {
                StarkSectionHeader(
                    title = "Live Screen Explainer & Hand Takeover",
                    subtitle = "Inspects live screen + UI tree, draws Stark brackets, narrates, and hands off to the Autonomous Hand.",
                    icon = Icons.Default.RemoveRedEye
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = screenQuestion,
                    onValueChange = { screenQuestion = it },
                    label = { Text("Vision Question") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { viewModel.explainCurrentScreen(screenQuestion) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("explain_screen_now_button")
                    ) {
                        Text("Scan & Explain")
                    }
                    OutlinedButton(
                        onClick = {
                            viewModel.startAutonomousMission("Fix or complete the primary highlighted action on screen: $screenQuestion")
                        },
                        modifier = Modifier.testTag("takeover_hand_button")
                    ) {
                        Icon(Icons.Default.PanTool, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Take Over")
                    }
                }
                if (!latestExplanation.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = latestExplanation.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        // 5. Smart Clipboard Error Copilot
        clipboardAlert?.let { alert ->
            item {
                StarkPanelCard(borderColor = stark.crimson) {
                    StarkSectionHeader(
                        title = "Clipboard Error Copilot · ${alert.category}",
                        subtitle = "Captured at ${alert.capturedAt}",
                        icon = Icons.Default.BugReport
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = alert.snippet,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 4
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { viewModel.analyzeClipboardAlert() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Diagnose & Fix")
                        }
                        OutlinedButton(onClick = { viewModel.dismissClipboardAlert() }) {
                            Text("Dismiss")
                        }
                    }
                }
            }
        }

        // 6. Rolling Visual Replay Memory (30-Frame Ring Buffer)
        item {
            StarkPanelCard {
                StarkSectionHeader(
                    title = "Rolling Visual Replay Memory (${replayFrames.size}/30)",
                    subtitle = "RAM-capped ring buffer for asking 'What did I miss?' without affecting 8 GB gaming headroom.",
                    icon = Icons.Default.History,
                    trailing = {
                        OutlinedButton(
                            onClick = { viewModel.askReplayMemory() },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("What did I miss?", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                )
                if (replayFrames.isEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "No screen snapshots recorded yet. Run Live Screen Vision or an Autonomous Mission to populate live replay frames.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        items(replayFrames.take(10), key = { it.id }) { frame ->
            StarkPanelCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(frame.packageName, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    Text("${frame.timestamp} · ${frame.elementCount} nodes", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(frame.keyTexts, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}
