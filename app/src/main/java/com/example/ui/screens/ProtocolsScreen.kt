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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.example.data.ProtocolProfileEntity
import com.example.ui.MayaViewModel
import com.example.ui.components.StarkBadge
import com.example.ui.components.StarkPanelCard
import com.example.ui.components.StarkSectionHeader
import com.example.ui.theme.LocalStarkColors

@Composable
fun ProtocolsScreen(viewModel: MayaViewModel) {
    val protocols by viewModel.protocols.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val foregroundPkg by viewModel.foregroundPackage.collectAsStateWithLifecycle()
    val stark = LocalStarkColors.current

    var editingProtocol by remember { mutableStateOf<ProtocolProfileEntity?>(null) }

    val dailyProtocols = remember(protocols) { protocols.filter { it.category == "DAILY" } }
    val gameProtocols = remember(protocols) { protocols.filter { it.category == "GAME" } }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp),
        contentPadding = PaddingValues(top = 10.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Auto-Game Foreground Detector Card
        item {
            StarkPanelCard(borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Auto-Game Foreground Detector",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Event-driven (zero battery drain): switches to matching Game Profile on launch, clears replay cache, and reverts to Normal Daily Mode on exit.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Foreground: $foregroundPkg",
                            style = MaterialTheme.typography.labelSmall,
                            color = stark.emerald
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = settings.autoGameSwitchEnabled,
                        onCheckedChange = { viewModel.setAutoGameSwitch(it) },
                        modifier = Modifier.testTag("auto_game_switch")
                    )
                }
            }
        }

        // Daily Protocols Header
        item {
            StarkSectionHeader(
                title = "Normal & Daily Protocols (${dailyProtocols.size})",
                subtitle = "Instant Moto G57 Power system calibration",
                icon = Icons.Default.Tune
            )
        }

        items(dailyProtocols, key = { it.id }) { proto ->
            ProtocolCard(
                protocol = proto,
                isActive = settings.activeProtocolId == proto.id,
                onActivate = { viewModel.activateProtocol(proto) },
                onEditBindings = { editingProtocol = proto }
            )
        }

        // Game-to-Game Protocols Header
        item {
            Spacer(modifier = Modifier.height(4.dp))
            StarkSectionHeader(
                title = "Game-to-Game Combat Protocols (${gameProtocols.size})",
                subtitle = "120Hz display, DND lock & Snapdragon thermal watch",
                icon = Icons.Default.SportsEsports
            )
        }

        items(gameProtocols, key = { it.id }) { proto ->
            ProtocolCard(
                protocol = proto,
                isActive = settings.activeProtocolId == proto.id,
                onActivate = { viewModel.activateProtocol(proto) },
                onEditBindings = { editingProtocol = proto }
            )
        }
    }

    editingProtocol?.let { target ->
        var csv by remember(target.id) { mutableStateOf(target.boundPackagesCsv) }
        AlertDialog(
            onDismissRequest = { editingProtocol = null },
            title = { Text("Auto-Trigger Packages · ${target.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Enter comma-separated Android package names or prefixes (e.g. com.pubg.imobile, com.dts.freefiremax).",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = csv,
                        onValueChange = { csv = it },
                        label = { Text("Bound Packages") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.updateProtocolPackages(target, csv)
                    editingProtocol = null
                }) {
                    Text("Save Bindings")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingProtocol = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ProtocolCard(
    protocol: ProtocolProfileEntity,
    isActive: Boolean,
    onActivate: () -> Unit,
    onEditBindings: () -> Unit
) {
    val stark = LocalStarkColors.current
    val accentColor = when {
        protocol.id == "thermal_rescue" -> stark.crimson
        protocol.category == "GAME" -> stark.gold
        isActive -> stark.emerald
        else -> MaterialTheme.colorScheme.primary
    }

    StarkPanelCard(
        borderColor = if (isActive) accentColor else stark.borderSubtle
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = protocol.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (isActive) {
                        Spacer(modifier = Modifier.width(8.dp))
                        StarkBadge(
                            text = "ACTIVE",
                            color = stark.emerald,
                            containerColor = stark.emeraldContainer
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = protocol.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StarkBadge(
                text = if (protocol.enableDnd) "DND ON" else "DND OFF",
                color = if (protocol.enableDnd) stark.gold else MaterialTheme.colorScheme.onSurfaceVariant,
                containerColor = if (protocol.enableDnd) stark.goldContainer else MaterialTheme.colorScheme.surfaceVariant
            )
            if (protocol.brightnessPercent in 1..100) {
                StarkBadge(
                    text = "BRI ${protocol.brightnessPercent}%",
                    color = MaterialTheme.colorScheme.primary,
                    containerColor = MaterialTheme.colorScheme.primaryContainer
                )
            }
            if (protocol.mediaVolumePercent >= 0) {
                StarkBadge(
                    text = "VOL ${protocol.mediaVolumePercent}%",
                    color = stark.emerald,
                    containerColor = stark.emeraldContainer
                )
            }
            Spacer(modifier = Modifier.weight(1f))
            IconButton(onClick = onEditBindings) {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = "Edit Auto-Trigger Packages",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Button(
                onClick = onActivate,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isActive) stark.emerald else accentColor,
                    contentColor = MaterialTheme.colorScheme.background
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                modifier = Modifier.testTag("activate_protocol_${protocol.id}")
            ) {
                Text(if (isActive) "Re-Apply" else "Engage", style = MaterialTheme.typography.labelSmall)
            }
        }

        if (protocol.boundPackagesCsv.isNotBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Auto-triggers: ${protocol.boundPackagesCsv}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2
            )
        }
    }
}
