package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ai.ProviderType
import com.example.data.ApiKeyEntity
import com.example.data.BrainProviderEntity
import com.example.ui.MayaViewModel
import com.example.ui.components.StarkBadge
import com.example.ui.components.StarkPanelCard
import com.example.ui.components.StarkSectionHeader
import com.example.ui.theme.LocalStarkColors

@Composable
fun BrainsScreen(viewModel: MayaViewModel) {
    val providers by viewModel.providers.collectAsStateWithLifecycle()
    val allKeys by viewModel.apiKeys.collectAsStateWithLifecycle()
    val cooldowns by viewModel.activeCooldowns.collectAsStateWithLifecycle()
    val testingId by viewModel.testingProviderId.collectAsStateWithLifecycle()
    val lastRoute by viewModel.lastActiveRoute.collectAsStateWithLifecycle()
    val stark = LocalStarkColors.current

    var addKeyProvider by remember { mutableStateOf<BrainProviderEntity?>(null) }
    var editConfigProvider by remember { mutableStateOf<BrainProviderEntity?>(null) }
    val keysByProvider = remember(allKeys) { allKeys.groupBy { it.providerId } }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp),
        contentPadding = PaddingValues(top = 10.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header & Global Pool Actions
        item(key = "brains_header") {
            StarkPanelCard(borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)) {
                StarkSectionHeader(
                    title = "Quota-Proof Multi-Brain Router",
                    subtitle = "Toggle any provider ON/OFF, pin #1 Primary, stack multiple keys & auto-rotate models on low quota.",
                    icon = Icons.Default.Hub
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Active Route: $lastRoute",
                    style = MaterialTheme.typography.labelMedium,
                    color = stark.emerald
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { viewModel.testAllEnabledProviders() },
                        enabled = testingId == null,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("test_all_providers_button")
                    ) {
                        Icon(Icons.Default.NetworkCheck, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Test All Active")
                    }
                    OutlinedButton(
                        onClick = { viewModel.clearAllCooldowns() },
                        modifier = Modifier.testTag("clear_cooldowns_button")
                    ) {
                        Text("Reset 60s Cooldowns")
                    }
                }
            }
        }

        // Active 60s Per-Slot Cooldowns (only when slots are cooling down)
        if (cooldowns.isNotEmpty()) {
            item(key = "brains_cooldowns") {
                StarkPanelCard(borderColor = stark.gold) {
                    Text(
                        text = "ISOLATED 60s SLOT COOLDOWNS (${cooldowns.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = stark.gold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    cooldowns.forEach { slot ->
                        Text(
                            text = "• ${slot.providerId} / ${slot.model} (${slot.keyLabel}) — ${slot.remainingSeconds}s left (${slot.reason})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Provider Cards
        itemsIndexed(providers, key = { _, p -> p.id }) { index, provider ->
            val type = remember(provider.providerType) {
                runCatching { ProviderType.valueOf(provider.providerType) }
                    .getOrDefault(ProviderType.FREELLMAPI)
            }
            val providerKeys = keysByProvider[provider.id].orEmpty()
            val isTesting = testingId == provider.id

            ProviderPoolCard(
                rank = index + 1,
                provider = provider,
                type = type,
                keys = providerKeys,
                isTesting = isTesting,
                onToggleEnabled = { viewModel.toggleProvider(provider.id, it) },
                onPromotePrimary = { viewModel.promoteProviderToPrimary(provider.id) },
                onMoveUp = { viewModel.moveProviderPriority(provider.id, -1) },
                onMoveDown = { viewModel.moveProviderPriority(provider.id, 1) },
                onAddKey = { addKeyProvider = provider },
                onEditConfig = { editConfigProvider = provider },
                onTest = { viewModel.testProvider(provider) },
                onDiscover = { viewModel.discoverProviderModels(provider) },
                onToggleKey = { keyId, enabled -> viewModel.toggleApiKey(keyId, enabled) },
                onDeleteKey = { keyId -> viewModel.deleteApiKey(keyId) }
            )
        }
    }

    // Add API Key Dialog (supports multiple keys per provider)
    addKeyProvider?.let { target ->
        var label by remember(target.id) { mutableStateOf("Key #${allKeys.count { it.providerId == target.id } + 1}") }
        var keyVal by remember(target.id) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { addKeyProvider = null },
            title = { Text("Add API Key · ${target.displayName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = if (target.id == "freellmapi") {
                            "Paste your unified freellmapi-... key from FreeLLMAPI (http://127.0.0.1:31415/v1)."
                        } else {
                            "Add multiple keys under the same provider for automatic quota rotation."
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = label,
                        onValueChange = { label = it },
                        label = { Text("Key Label") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = keyVal,
                        onValueChange = { keyVal = it },
                        label = { Text("API Key") },
                        placeholder = { Text(if (target.id == "freellmapi") "freellmapi-18..." else "Paste key...") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("dialog_api_key_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.addApiKey(target.id, label, keyVal)
                        addKeyProvider = null
                    },
                    modifier = Modifier.testTag("dialog_save_key_button")
                ) {
                    Text("Save Key")
                }
            },
            dismissButton = {
                TextButton(onClick = { addKeyProvider = null }) { Text("Cancel") }
            }
        )
    }

    // Edit Base URL & Multi-Model Rotation List Dialog
    editConfigProvider?.let { target ->
        var baseUrl by remember(target.id) { mutableStateOf(target.baseUrl) }
        var modelsCsv by remember(target.id) { mutableStateOf(target.modelsCsv) }
        var rotateModels by remember(target.id) { mutableStateOf(target.autoRotateModels) }
        var rotateKeys by remember(target.id) { mutableStateOf(target.autoRotateKeys) }

        AlertDialog(
            onDismissRequest = { editConfigProvider = null },
            title = { Text("Configure · ${target.displayName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (target.providerType != ProviderType.FIREBASE_AI_LOGIC.name) {
                        OutlinedTextField(
                            value = baseUrl,
                            onValueChange = { baseUrl = it },
                            label = { Text("Base URL") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    OutlinedTextField(
                        value = modelsCsv,
                        onValueChange = { modelsCsv = it },
                        label = { Text("Models (comma-separated rotation order)") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = rotateModels, onCheckedChange = { rotateModels = it })
                        Text("Auto-rotate models on low quota / 429", style = MaterialTheme.typography.bodySmall)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = rotateKeys, onCheckedChange = { rotateKeys = it })
                        Text("Auto-rotate multiple API keys", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.updateProviderConfig(target.id, baseUrl, modelsCsv, rotateModels, rotateKeys)
                    editConfigProvider = null
                }) {
                    Text("Save Config")
                }
            },
            dismissButton = {
                TextButton(onClick = { editConfigProvider = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ProviderPoolCard(
    rank: Int,
    provider: BrainProviderEntity,
    type: ProviderType,
    keys: List<ApiKeyEntity>,
    isTesting: Boolean,
    onToggleEnabled: (Boolean) -> Unit,
    onPromotePrimary: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onAddKey: () -> Unit,
    onEditConfig: () -> Unit,
    onTest: () -> Unit,
    onDiscover: () -> Unit,
    onToggleKey: (Long, Boolean) -> Unit,
    onDeleteKey: (Long) -> Unit
) {
    val stark = LocalStarkColors.current
    val borderColor = when {
        rank == 1 && provider.isEnabled -> MaterialTheme.colorScheme.primary
        provider.isEnabled -> stark.borderSubtle
        else -> stark.borderSubtle.copy(alpha = 0.45f)
    }

    StarkPanelCard(borderColor = borderColor) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StarkBadge(
                        text = "#$rank",
                        color = if (rank == 1) stark.gold else MaterialTheme.colorScheme.primary,
                        containerColor = if (rank == 1) stark.goldContainer else MaterialTheme.colorScheme.primaryContainer
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = provider.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = type.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = provider.isEnabled,
                onCheckedChange = onToggleEnabled,
                modifier = Modifier.testTag("provider_switch_${provider.id}")
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Health + Latency + Models Info
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = provider.lastStatusMessage,
                style = MaterialTheme.typography.labelSmall,
                color = if (provider.lastHealthy) stark.emerald else stark.crimson,
                modifier = Modifier.weight(1f)
            )
            if (provider.lastLatencyMs > 0L) {
                StarkBadge(
                    text = "${provider.lastLatencyMs}ms",
                    color = stark.emerald,
                    containerColor = stark.emeraldContainer
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Models: ${provider.modelsCsv}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary
        )
        if (type.supportsCustomBaseUrl) {
            Text(
                text = "Endpoint: ${provider.baseUrl}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Priority & Control Toolbar
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (rank > 1) {
                OutlinedButton(
                    onClick = onPromotePrimary,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Default.Star, contentDescription = "Set Primary", modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Set #1", style = MaterialTheme.typography.labelSmall)
                }
            }
            IconButton(onClick = onMoveUp, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.ArrowUpward, contentDescription = "Move Priority Up", modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = onMoveDown, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.ArrowDownward, contentDescription = "Move Priority Down", modifier = Modifier.size(18.dp))
            }
            Spacer(modifier = Modifier.weight(1f))
            OutlinedButton(
                onClick = onEditConfig,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text("Models", style = MaterialTheme.typography.labelSmall)
            }
            if (type.supportsModelDiscovery) {
                IconButton(onClick = onDiscover, enabled = !isTesting, modifier = Modifier.size(38.dp)) {
                    Icon(Icons.Default.Refresh, contentDescription = "Auto-Discover Models", tint = stark.gold)
                }
            }
            Button(
                onClick = onTest,
                enabled = !isTesting,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.testTag("test_provider_${provider.id}")
            ) {
                if (isTesting) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                } else {
                    Text("Test", style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        // Multi-Key Pool Section
        if (type.requiresApiKey || keys.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = stark.borderSubtle.copy(alpha = 0.6f))
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Key,
                        contentDescription = null,
                        tint = stark.gold,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "API Key Pool (${keys.count { it.isEnabled }}/${keys.size} active)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                OutlinedButton(
                    onClick = onAddKey,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.testTag("add_key_${provider.id}")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Add Key", style = MaterialTheme.typography.labelSmall)
                }
            }

            keys.forEach { key ->
                val masked = if (key.apiKey.length > 12) {
                    "${key.apiKey.take(8)}••••${key.apiKey.takeLast(4)}"
                } else {
                    "••••••••"
                }
                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, stark.borderSubtle.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${key.label} · $masked",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (key.lastError.isNotBlank()) "Last fault: ${key.lastError}" else "Calls: ${key.usageCount} · Healthy",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (key.lastError.isNotBlank()) stark.crimson else stark.emerald
                            )
                        }
                        Switch(
                            checked = key.isEnabled,
                            onCheckedChange = { onToggleKey(key.id, it) }
                        )
                        IconButton(onClick = { onDeleteKey(key.id) }) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Delete API Key",
                                tint = stark.crimson,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
