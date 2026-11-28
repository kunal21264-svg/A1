package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import com.example.ui.theme.LocalStarkColors
import org.json.JSONArray
import org.json.JSONObject

private data class DraftMacroStep(val type: String, val value: String)

@Composable
fun MacrosScreen(viewModel: MayaViewModel) {
    val macros by viewModel.macros.collectAsStateWithLifecycle()
    val deckOutput by viewModel.deckOutput.collectAsStateWithLifecycle()
    val stark = LocalStarkColors.current

    var showCreateDialog by remember { mutableStateOf(false) }
    var shellInput by remember { mutableStateOf("getprop ro.product.model") }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp),
        contentPadding = PaddingValues(top = 10.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Macro Workflow Studio Header
        item {
            StarkPanelCard(borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)) {
                StarkSectionHeader(
                    title = "Multi-Step Macro & Script Studio",
                    subtitle = "Chain fuzzy app launches, human-hand autonomous workflows, hardware controls, protocols & voice callouts.",
                    icon = Icons.Default.AutoFixHigh,
                    trailing = {
                        Button(
                            onClick = { showCreateDialog = true },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("create_macro_button")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("New Script")
                        }
                    }
                )
            }
        }

        // 2. Macro Cards
        items(macros, key = { it.id }) { macro ->
            val stepCount = remember(macro.stepsJson) {
                runCatching { JSONArray(macro.stepsJson).length() }.getOrDefault(1)
            }
            StarkPanelCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = macro.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            StarkBadge(
                                text = "$stepCount STEPS",
                                color = stark.gold,
                                containerColor = stark.goldContainer
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = macro.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "${macro.category} · Runs: ${macro.runCount}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = { viewModel.runMacro(macro) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("run_macro_${macro.id}")
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Execute Sequence")
                    }
                    IconButton(onClick = { viewModel.deleteMacro(macro.id) }) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Delete Macro",
                            tint = stark.crimson
                        )
                    }
                }
            }
        }

        // 3. On-Device Local System Command Deck
        item {
            Spacer(modifier = Modifier.height(4.dp))
            StarkPanelCard(borderColor = stark.gold.copy(alpha = 0.55f)) {
                StarkSectionHeader(
                    title = "Local Android Command Deck",
                    subtitle = "Safe on-device diagnostic utilities (zero PC bridge needed).",
                    icon = Icons.Default.Terminal
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("uname -a", "uptime", "df -h", "getprop ro.product.model", "ping -c 2 1.1.1.1").forEach { preset ->
                        OutlinedButton(
                            onClick = {
                                shellInput = preset
                                viewModel.runDeviceDeckCommand(preset)
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(preset, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = shellInput,
                        onValueChange = { shellInput = it },
                        singleLine = true,
                        label = { Text("Diagnostic Command") },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("command_deck_input")
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = { viewModel.runDeviceDeckCommand(shellInput) },
                        modifier = Modifier.testTag("command_deck_run_button")
                    ) {
                        Text("Run")
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.background,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = deckOutput,
                        style = MaterialTheme.typography.labelSmall,
                        color = stark.emerald,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }
    }

    // Create Multi-Step Macro Dialog
    if (showCreateDialog) {
        var name by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }
        var stepType by remember { mutableStateOf("LAUNCH_APP") }
        var stepValue by remember { mutableStateOf("") }
        val draftSteps = remember { mutableStateListOf<DraftMacroStep>() }

        val stepTypes = listOf("LAUNCH_APP", "AUTONOMOUS_MISSION", "PROTOCOL", "SPEAK", "WAIT_MS", "FLASHLIGHT", "VOLUME", "EXPLAIN_SCREEN")

        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("Create Multi-Step Script") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Workflow Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = desc,
                        onValueChange = { desc = it },
                        label = { Text("Description") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        stepTypes.forEach { t ->
                            FilterChip(
                                selected = stepType == t,
                                onClick = { stepType = t },
                                label = { Text(t, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = stepValue,
                            onValueChange = { stepValue = it },
                            label = { Text("Step Value / Goal") },
                            placeholder = { Text("e.g. telegram, on, 1000, or mission goal") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Button(
                            onClick = {
                                if (stepValue.isNotBlank()) {
                                    draftSteps.add(DraftMacroStep(stepType, stepValue.trim()))
                                    stepValue = ""
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                        ) {
                            Text("+")
                        }
                    }
                    if (draftSteps.isNotEmpty()) {
                        Text(
                            text = "Queued Steps (${draftSteps.size}):",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        draftSteps.forEachIndexed { idx, s ->
                            Text(
                                text = "${idx + 1}. [${s.type}] ${s.value}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (name.isNotBlank() && draftSteps.isNotEmpty()) {
                            val arr = JSONArray()
                            draftSteps.forEach { s ->
                                arr.put(JSONObject().put("type", s.type).put("value", s.value))
                            }
                            viewModel.createMacro(name, desc, "Custom", arr.toString())
                            showCreateDialog = false
                        }
                    }
                ) {
                    Text("Save Script")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) { Text("Cancel") }
            }
        )
    }
}
