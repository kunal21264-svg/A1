package com.example.ui.screens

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.MayaViewModel
import com.example.ui.components.StarkBadge
import com.example.ui.components.StarkPanelCard
import com.example.ui.components.StarkSectionHeader
import com.example.ui.components.TelemetryMeterRow
import com.example.ui.theme.LocalStarkColors

@Composable
fun DiagnosticsScreen(
    viewModel: MayaViewModel,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenDndSettings: () -> Unit,
    onOpenWriteSettings: () -> Unit,
    onRequestMicAndNotif: () -> Unit
) {
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val memories by viewModel.memories.collectAsStateWithLifecycle()
    val logs by viewModel.diagnosticLogs.collectAsStateWithLifecycle()
    val fuzzyResult by viewModel.fuzzyTestResult.collectAsStateWithLifecycle()
    val stark = LocalStarkColors.current

    var fuzzyQuery by remember { mutableStateOf("telegame") }
    var memTitle by remember { mutableStateOf("") }
    var memContent by remember { mutableStateOf("") }
    var isNickname by remember { mutableStateOf(true) }
    val recentLogs = remember(logs) { logs.take(25) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp),
        contentPadding = PaddingValues(top = 10.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Live Motorola Moto G57 Power Hardware Telemetry
        item {
            StarkPanelCard(borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)) {
                StarkSectionHeader(
                    title = "Live Hardware Telemetry",
                    subtitle = "${telemetry.deviceModel} · ${telemetry.androidVersion}",
                    icon = Icons.Default.Memory,
                    trailing = {
                        StarkBadge(
                            text = telemetry.thermalLabel,
                            color = if (telemetry.batteryTempC >= 41f) stark.crimson else stark.emerald,
                            containerColor = if (telemetry.batteryTempC >= 41f) stark.crimsonContainer else stark.emeraldContainer
                        )
                    }
                )
                Spacer(modifier = Modifier.height(10.dp))
                TelemetryMeterRow(
                    label = "Battery (${telemetry.chargingType})",
                    valueText = "${telemetry.batteryPercent}% · ${telemetry.batteryTempC}°C",
                    progress = telemetry.batteryPercent / 100f,
                    barColor = if (telemetry.batteryPercent <= 20) stark.crimson else stark.emerald
                )
                Spacer(modifier = Modifier.height(8.dp))
                TelemetryMeterRow(
                    label = "System RAM (LPDDR4x)",
                    valueText = "${"%.1f".format(telemetry.ramUsedGb)} / ${"%.1f".format(telemetry.ramTotalGb)} GB (${telemetry.ramUsagePercent}%)",
                    progress = telemetry.ramUsagePercent / 100f,
                    barColor = if (telemetry.ramUsagePercent >= 82) stark.gold else MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(8.dp))
                val storageUsed = (telemetry.storageTotalGb - telemetry.storageFreeGb).coerceAtLeast(0f)
                val storageRatio = if (telemetry.storageTotalGb > 0f) storageUsed / telemetry.storageTotalGb else 0f
                TelemetryMeterRow(
                    label = "Internal Storage",
                    valueText = "${"%.1f".format(telemetry.storageFreeGb)} GB free / ${"%.0f".format(telemetry.storageTotalGb)} GB",
                    progress = storageRatio,
                    barColor = stark.gold
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "CPU: ${telemetry.cpuCores} cores (${if (telemetry.cpuCurrentMhz > 0) "${telemetry.cpuCurrentMhz} MHz" else "Dynamic"}) · Display: ${telemetry.displaySummary} · Net: ${telemetry.networkLabel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // 2. Stark System Permission Calibration Matrix
        item {
            StarkPanelCard(borderColor = if (permissions.readyCount == 6) stark.emerald else stark.gold) {
                StarkSectionHeader(
                    title = "Stark System Calibration (${permissions.readyCount}/6)",
                    subtitle = "1-tap activation for full standalone Moto G57 Power device autonomy.",
                    icon = Icons.Default.Security
                )
                Spacer(modifier = Modifier.height(8.dp))
                CalibrationRow(
                    title = "Autonomous Hand Accessibility Service",
                    subtitle = "Physical Bezier taps, UI tree vision, Volume-Down <30ms abort, Auto-Game watcher",
                    granted = permissions.accessibilityEnabled,
                    onConfigure = onOpenAccessibilitySettings,
                    tag = "calibrate_accessibility_button"
                )
                CalibrationRow(
                    title = "Display Over Other Apps (Floating HUD)",
                    subtitle = "Draggable Arc-Reactor orb + 120Hz click-through Stark target brackets",
                    granted = permissions.overlayGranted,
                    onConfigure = onOpenOverlaySettings,
                    tag = "calibrate_overlay_button"
                )
                CalibrationRow(
                    title = "Live Voice Mic & HUD Notifications",
                    subtitle = "Hands-free continuous speech listening & foreground service stability",
                    granted = permissions.micGranted && permissions.notificationsGranted,
                    onConfigure = onRequestMicAndNotif,
                    tag = "calibrate_mic_button"
                )
                CalibrationRow(
                    title = "Do Not Disturb Policy Control",
                    subtitle = "Required for Stealth, Deep Focus & Competitive Gaming protocols",
                    granted = permissions.dndPolicyGranted,
                    onConfigure = onOpenDndSettings,
                    tag = "calibrate_dnd_button"
                )
                CalibrationRow(
                    title = "Modify System Settings (Brightness)",
                    subtitle = "Enables instant brightness calibration via voice or Stark protocols",
                    granted = permissions.writeSettingsGranted,
                    onConfigure = onOpenWriteSettings,
                    tag = "calibrate_brightness_button"
                )
            }
        }

        // 3. Universal Fuzzy App Resolver Tester
        item {
            StarkPanelCard {
                StarkSectionHeader(
                    title = "Universal Fuzzy App Resolver Tester",
                    subtitle = "Verify phonetic typo fixes like 'whatapp', 'telegame', 'chrone', 'spotfy'.",
                    icon = Icons.Default.Search
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = fuzzyQuery,
                        onValueChange = { fuzzyQuery = it },
                        label = { Text("App typo or nickname") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("fuzzy_tester_input")
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    OutlinedButton(onClick = { viewModel.testFuzzyAppQuery(fuzzyQuery, false) }) {
                        Text("Resolve")
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Button(onClick = { viewModel.testFuzzyAppQuery(fuzzyQuery, true) }) {
                        Text("Open")
                    }
                }
                fuzzyResult?.let { res ->
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = if (res.matched) {
                            "Matched \"${res.query}\" -> ${res.resolvedName} (${res.packageName}) · ${res.note}"
                        } else {
                            "No match for \"${res.query}\": ${res.note}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (res.matched) stark.emerald else stark.crimson
                    )
                }
            }
        }

        // 4. Local Room SQLite Long-Term Memory & Custom App Nicknames
        item {
            StarkPanelCard {
                StarkSectionHeader(
                    title = "Long-Term Room SQLite Memory (${memories.size})",
                    subtitle = "100% device-local facts & custom app nicknames (zero cloud login).",
                    icon = Icons.Default.Psychology
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { isNickname = true }) {
                        Text(if (isNickname) "● App Nickname" else "App Nickname")
                    }
                    OutlinedButton(onClick = { isNickname = false }) {
                        Text(if (!isNickname) "● Preference Fact" else "Preference Fact")
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = memTitle,
                    onValueChange = { memTitle = it },
                    label = { Text(if (isNickname) "Nickname (e.g. my chat app)" else "Memory Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = memContent,
                        onValueChange = { memContent = it },
                        label = { Text(if (isNickname) "Target App (e.g. telegram)" else "Fact Detail") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            if (memTitle.isNotBlank() && memContent.isNotBlank()) {
                                viewModel.addMemoryFact(
                                    category = if (isNickname) "APP_NICKNAME" else "PREFERENCE",
                                    title = memTitle,
                                    content = memContent
                                )
                                memTitle = ""
                                memContent = ""
                            }
                        }
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Save Memory")
                    }
                }
            }
        }

        items(memories, key = { it.id }) { mem ->
            StarkPanelCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "[${mem.category}] ${mem.keyTitle}",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = mem.content,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    IconButton(onClick = { viewModel.deleteMemoryFact(mem.id) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete Memory", tint = stark.crimson)
                    }
                }
            }
        }

        // 5. Live System & Execution Logs
        item(key = "logs_header") {
            StarkSectionHeader(
                title = "Live Stark System Logs (${logs.size})",
                subtitle = "Real-time hardware, router, protocol & hand engine trace",
                icon = Icons.Default.Timeline
            )
        }

        items(recentLogs, key = { it.id }) { entry ->
            StarkPanelCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "[${entry.tag}]",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (entry.isError) stark.crimson else MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = entry.time,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = entry.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun CalibrationRow(
    title: String,
    subtitle: String,
    granted: Boolean,
    onConfigure: () -> Unit,
    tag: String
) {
    val stark = LocalStarkColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (granted) Icons.Default.CheckCircle else Icons.Default.Warning,
            contentDescription = if (granted) "Enabled" else "Action Needed",
            tint = if (granted) stark.emerald else stark.gold,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(modifier = Modifier.width(8.dp))
        OutlinedButton(
            onClick = onConfigure,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            modifier = Modifier.testTag(tag)
        ) {
            Text(if (granted) "Ready" else "Enable", style = MaterialTheme.typography.labelSmall)
        }
    }
}
