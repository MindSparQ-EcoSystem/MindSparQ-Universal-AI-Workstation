package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.DeveloperBoard
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.hardware.DeviceModelAdvisor
import com.example.runtime.RuntimeLoadState
import com.example.ui.components.DeviceFitPill
import com.example.ui.components.PrecisionCard
import com.example.ui.components.RamGaugeBar
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.UseCaseTagRow
import com.example.ui.components.formatBytes
import com.example.ui.theme.AmberDarkBg
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.CoralDarkBg
import com.example.ui.theme.CoralError
import com.example.ui.theme.EmeraldDarkBg
import com.example.ui.theme.EmeraldOnline
import com.example.ui.theme.IndigoDarkBg
import com.example.ui.theme.IndigoThinking
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.viewmodel.MindSparqViewModel

@Composable
fun HomeDashboardScreen(
    viewModel: MindSparqViewModel,
    onNavigateToChat: () -> Unit,
    onNavigateToModels: () -> Unit,
    onNavigateToDeviceModels: () -> Unit,
    onNavigateToHardware: () -> Unit,
    onNavigateToAgents: () -> Unit,
    onNavigateToServer: () -> Unit,
    onNavigateToStudio: () -> Unit,
    onOpenConversation: (String) -> Unit,
) {
    val hw by viewModel.hardwareProfile.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val runtime by viewModel.runtimeStatus.collectAsStateWithLifecycle()
    val server by viewModel.serverSnapshot.collectAsStateWithLifecycle()
    val providers by viewModel.providers.collectAsStateWithLifecycle()
    val localModels by viewModel.localModels.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val conversations by viewModel.conversations.collectAsStateWithLifecycle()
    val selectedModel by viewModel.selectedModelId.collectAsStateWithLifecycle()
    val deviceSummary = remember(hw, settings.resourceProfile, settings.colibri) {
        DeviceModelAdvisor.summarizeDeviceTier(hw, settings.resourceProfile, settings.colibri)
    }
    val topRecommended = remember(hw, settings.resourceProfile, settings.colibri) {
        DeviceModelAdvisor.recommendedModelsForDevice(hw, settings.resourceProfile, settings.colibri).take(3)
    }

    val accentGlow = MaterialTheme.colorScheme.primary
    val cyanGlow = MaterialTheme.colorScheme.secondary

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("home_dashboard_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. Hero Workstation Status Banner
        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.large)
                    .drawBehind {
                        drawRect(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    accentGlow.copy(alpha = 0.22f),
                                    cyanGlow.copy(alpha = 0.08f),
                                    Color.Transparent,
                                ),
                                center = Offset(size.width * 0.85f, size.height * 0.15f),
                                radius = size.maxDimension * 0.85f,
                            )
                        )
                    },
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.large,
                tonalElevation = 1.dp,
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "MindSparQ Universal AI",
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "One Workspace · Local Runtime · Mobile Server",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        StatusPill(
                            text = if (server.isRunning) "SERVER :${server.port}" else "SERVER OFF",
                            containerColor = if (server.isRunning) EmeraldDarkBg else MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = if (server.isRunning) EmeraldOnline else MaterialTheme.colorScheme.onSurfaceVariant,
                            dotColor = if (server.isRunning) EmeraldOnline else MaterialTheme.colorScheme.outline,
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StatusPill(
                            text = if (settings.highThinkingEnabled) "Deep Reasoning" else "Adaptive Fast",
                            containerColor = if (settings.highThinkingEnabled) IndigoDarkBg else MaterialTheme.colorScheme.surfaceContainer,
                            contentColor = if (settings.highThinkingEnabled) IndigoThinking else MaterialTheme.colorScheme.onSurfaceVariant,
                            icon = Icons.Outlined.Psychology,
                        )
                        StatusPill(
                            text = settings.routingMode.displayName,
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            icon = Icons.Outlined.Hub,
                        )
                        StatusPill(
                            text = if (hw.isOnline) "Online" else "Offline",
                            containerColor = if (hw.isOnline) EmeraldDarkBg else CoralDarkBg,
                            contentColor = if (hw.isOnline) EmeraldOnline else CoralError,
                            icon = if (hw.isOnline) Icons.Outlined.CloudDone else Icons.Outlined.CloudOff,
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Active Model: $selectedModel",
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        // 2. Quick Actions Grid
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                QuickActionTile(
                    title = "New Chat",
                    subtitle = "Adaptive AI",
                    icon = Icons.AutoMirrored.Outlined.Chat,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("quick_new_chat"),
                    onClick = {
                        viewModel.startNewConversation()
                        onNavigateToChat()
                    }
                )
                QuickActionTile(
                    title = "Models & GGUF",
                    subtitle = "${localModels.size} local",
                    icon = Icons.Outlined.FolderOpen,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("quick_models"),
                    onClick = onNavigateToModels,
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                QuickActionTile(
                    title = "AI Server",
                    subtitle = if (server.isRunning) "Port ${server.port}" else "USB / OpenCode",
                    icon = Icons.Outlined.Dns,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("quick_server"),
                    onClick = onNavigateToServer,
                )
                QuickActionTile(
                    title = "Graph Agents",
                    subtitle = "Approval DAG",
                    icon = Icons.Outlined.AccountTree,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("quick_agents"),
                    onClick = onNavigateToAgents,
                )
            }
        }

        // 3. Hardware & Note10+ Device Audit Card
        item {
            PrecisionCard(onClick = onNavigateToHardware) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeveloperBoard,
                            contentDescription = "Hardware Audit",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Column {
                            Text(
                                text = "${hw.manufacturer} ${hw.model}",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "${hw.androidVersion} (API ${hw.apiLevel}) · ${hw.primaryAbi} · ${hw.cpuCores} cores",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    IconButton(
                        onClick = { viewModel.refreshHardwareProfile() },
                        modifier = Modifier.testTag("refresh_hardware_btn"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Refresh hardware telemetry",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                RamGaugeBar(
                    usedMb = hw.usedRamMb,
                    totalMb = hw.totalRamMb,
                    availableMb = hw.availableRamMb,
                )
                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    HardwareMetricChip("SoC", hw.socHardware.take(18))
                    HardwareMetricChip("Storage", "${"%.1f".format(hw.freeStorageGb)} GB free")
                    HardwareMetricChip("Thermal", "${hw.thermalStatusLabel} (${hw.batteryTempCelsius}°C)")
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StatusPill(
                        text = if (hw.vulkanSupported) "Vulkan Capable" else "CPU Only",
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        icon = Icons.Outlined.Memory,
                    )
                    StatusPill(
                        text = "Profile: ${settings.resourceProfile.displayName}",
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        icon = Icons.Outlined.Thermostat,
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Tap for Live Hardware Profiler, Thermal & Quant Matrix →",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        // 3b. Best Models For THIS Phone + Colibri Optimization Summary
        item {
            PrecisionCard(onClick = onNavigateToDeviceModels) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.Bolt, contentDescription = null, tint = IndigoThinking)
                        Text("Best Models For This Phone", style = MaterialTheme.typography.titleMedium)
                    }
                    StatusPill(
                        text = "Colibri ${settings.colibri.activeTechniquesCount}/6",
                        containerColor = IndigoDarkBg,
                        contentColor = IndigoThinking,
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Sweet Spot: ${deviceSummary.recommendedParamRange} (${deviceSummary.idealQuantization}) · ${settings.colibri.summaryLine()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(modifier = Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    topRecommended.forEach { rec ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(rec.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${formatBytes(rec.approxSizeBytes)} · ${rec.quantization} · ${rec.assessment.estimatedSpeedLabel}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(modifier = Modifier.height(3.dp))
                                UseCaseTagRow(tags = rec.useCaseTags.take(3))
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            DeviceFitPill(tier = rec.assessment.tier)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Tap to explore all device-matched & uncensored GGUFs →",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        // 4. Local Runtime & Provider Connectivity
        item {
            PrecisionCard {
                SectionHeader(
                    title = "Runtime & Providers",
                    subtitle = runtime.backendName,
                    trailing = {
                        FilledTonalButton(
                            onClick = onNavigateToStudio,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Studios", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = runtime.statusDetail,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (runtime.state == RuntimeLoadState.LOADED) EmeraldOnline else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    providers.forEach { p ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = p.name,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            val verified = p.connectionState == "VERIFIED" || p.connectionState == "AVAILABLE"
                            StatusPill(
                                text = p.connectionState,
                                containerColor = if (verified) EmeraldDarkBg else MaterialTheme.colorScheme.surfaceContainer,
                                contentColor = if (verified) EmeraldOnline else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        // 5. Active & Paused Downloads (shows exact model name + status)
        val activeDownloads = downloads.filter { it.status == "DOWNLOADING" || it.status == "PAUSED" || it.status == "MERGING" || it.status == "VERIFYING" }
        if (activeDownloads.isNotEmpty()) {
            item {
                PrecisionCard(onClick = onNavigateToModels) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Outlined.Download, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            text = "Model Downloads (${activeDownloads.size})",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        activeDownloads.take(3).forEach { dl ->
                            val isPaused = dl.status == "PAUSED"
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = dl.displayName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                StatusPill(
                                    text = dl.status,
                                    containerColor = if (isPaused) AmberDarkBg else EmeraldDarkBg,
                                    contentColor = if (isPaused) AmberWarn else EmeraldOnline,
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Tap to resume, pause, or remove →",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        // 6. Recent Conversations
        item {
            SectionHeader(
                title = "Recent Conversations",
                subtitle = if (conversations.isEmpty()) "Start a local, cloud, or hybrid session" else "${conversations.size} saved in SQLite"
            )
        }

        if (conversations.isEmpty()) {
            item {
                PrecisionCard(onClick = onNavigateToChat) {
                    Text(
                        text = "No conversations yet. Tap here to start chatting with Gemini 4 Hydrogen or your local models.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            items(conversations.take(5), key = { it.id }) { conv ->
                PrecisionCard(
                    onClick = {
                        onOpenConversation(conv.id)
                    }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = conv.title,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${conv.providerId} · ${conv.modelId}",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        StatusPill(
                            text = conv.executionMode,
                            containerColor = when (conv.executionMode) {
                                "LOCAL" -> EmeraldDarkBg
                                "HYBRID" -> MaterialTheme.colorScheme.secondaryContainer
                                else -> MaterialTheme.colorScheme.primaryContainer
                            },
                            contentColor = when (conv.executionMode) {
                                "LOCAL" -> EmeraldOnline
                                "HYBRID" -> MaterialTheme.colorScheme.onSecondaryContainer
                                else -> MaterialTheme.colorScheme.onPrimaryContainer
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickActionTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PrecisionCard(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        onClick = onClick,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HardwareMetricChip(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
