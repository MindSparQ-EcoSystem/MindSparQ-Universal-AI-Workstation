package com.example.ui.screens

import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.DeveloperBoard
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.hardware.DeviceModelAdvisor
import com.example.ui.components.DeviceFitPill
import com.example.ui.components.PrecisionCard
import com.example.ui.components.RamGaugeBar
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.formatBytes
import com.example.ui.components.formatMbToGb
import com.example.ui.theme.AmberDarkBg
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.CoralDarkBg
import com.example.ui.theme.CoralError
import com.example.ui.theme.EmeraldDarkBg
import com.example.ui.theme.EmeraldOnline
import com.example.ui.theme.IndigoDarkBg
import com.example.ui.theme.IndigoThinking
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.viewmodel.AgentServerViewModel
import com.example.viewmodel.MindSparqViewModel
import kotlinx.coroutines.delay

@Composable
fun HardwareProfilerScreen(
    mainViewModel: MindSparqViewModel,
    agentServerViewModel: AgentServerViewModel,
    onOpenGgufManager: () -> Unit,
) {
    val hw by mainViewModel.hardwareProfile.collectAsStateWithLifecycle()
    val settings by mainViewModel.settings.collectAsStateWithLifecycle()
    val benchmarks by agentServerViewModel.benchmarks.collectAsStateWithLifecycle()
    val isRunningBenchmark by agentServerViewModel.isRunningBenchmark.collectAsStateWithLifecycle()
    val benchmarkBanner by agentServerViewModel.benchmarkBanner.collectAsStateWithLifecycle()

    var livePollingEnabled by remember { mutableStateOf(true) }
    val ramHistory = remember { mutableStateListOf<Float>() }

    // Real-time 1.5s hardware telemetry loop while screen is visible
    LaunchedEffect(livePollingEnabled) {
        while (livePollingEnabled) {
            mainViewModel.refreshHardwareProfile()
            val usage = mainViewModel.hardwareProfile.value.ramUsageFraction.coerceIn(0.05f, 1f)
            if (ramHistory.size >= 24) ramHistory.removeAt(0)
            ramHistory.add(usage)
            delay(1500L)
        }
    }

    val tierSummary = remember(hw, settings.resourceProfile, settings.colibri) {
        DeviceModelAdvisor.summarizeDeviceTier(hw, settings.resourceProfile, settings.colibri)
    }

    val quantFitSamples = remember(hw, settings.resourceProfile, settings.colibri) {
        listOf(
            Triple("1.5B · Q4_K_M", 1_120_000_000L, "Ultra-fast mobile chat & draft model"),
            Triple("3B · Q4_K_M", 2_100_000_000L, "Daily assistant, coding & RAG sweet spot"),
            Triple("7B · Q4_K_M", 4_680_000_000L, "Pro coding, uncensored & reasoning"),
            Triple("8B · IQ4_XS", 4_350_000_000L, "Compact 8B quant with Colibri savings"),
            Triple("12B · IQ4_XS", 6_850_000_000L, "Heavy prose / desktop-tier model"),
            Triple("7B · Q8_0", 7_700_000_000L, "Near-lossless 8-bit quantization"),
        ).map { (label, bytes, desc) ->
            Triple(
                label to desc,
                bytes,
                DeviceModelAdvisor.assessModelFile(
                    fileSizeBytes = bytes,
                    contextTokens = settings.resourceProfile.maxContextTokens,
                    hw = hw,
                    profile = settings.resourceProfile,
                    colibri = settings.colibri,
                )
            )
        }
    }

    val barPrimary = MaterialTheme.colorScheme.primary
    val barTrack = MaterialTheme.colorScheme.surfaceContainerHigh
    val barWarn = AmberWarn
    val barError = CoralError

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("hardware_profiler_screen"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 56.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. Live Device Header & Telemetry Control
        item {
            PrecisionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            Icons.Outlined.DeveloperBoard,
                            contentDescription = "Device Hardware",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(26.dp),
                        )
                        Column {
                            Text("${hw.manufacturer} ${hw.model}", style = MaterialTheme.typography.titleLarge)
                            Text(
                                "${hw.androidVersion} (API ${hw.apiLevel}) · ${hw.deviceCode}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    IconButton(onClick = { mainViewModel.refreshHardwareProfile() }) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh metrics", tint = MaterialTheme.colorScheme.primary)
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        StatusPill(
                            text = if (livePollingEnabled) "LIVE 1.5s TELEMETRY" else "PAUSED",
                            containerColor = if (livePollingEnabled) EmeraldDarkBg else MaterialTheme.colorScheme.surfaceContainer,
                            contentColor = if (livePollingEnabled) EmeraldOnline else MaterialTheme.colorScheme.onSurfaceVariant,
                            dotColor = if (livePollingEnabled) EmeraldOnline else MaterialTheme.colorScheme.outline,
                        )
                        StatusPill(
                            text = if (hw.isArm64) "ARM64-v8a" else hw.primaryAbi,
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    Switch(
                        checked = livePollingEnabled,
                        onCheckedChange = { livePollingEnabled = it },
                        modifier = Modifier.testTag("hardware_live_toggle"),
                    )
                }
            }
        }

        // 2. Real-Time RAM & Memory Pressure Sparkline
        item {
            PrecisionCard {
                SectionHeader(
                    title = "Memory & RAM Budget",
                    subtitle = if (hw.isLowMemory) "LOW MEMORY PRESSURE DETECTED" else "Live Android ActivityManager telemetry"
                )
                Spacer(modifier = Modifier.height(12.dp))
                RamGaugeBar(
                    usedMb = hw.usedRamMb,
                    totalMb = hw.totalRamMb,
                    availableMb = hw.availableRamMb,
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    "Live RAM Utilization Trend (last ${ramHistory.size} samples)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(62.dp)
                ) {
                    val slotCount = 24
                    val gap = 4.dp.toPx()
                    val barW = ((size.width - gap * (slotCount - 1)) / slotCount).coerceAtLeast(3f)
                    for (i in 0 until slotCount) {
                        val x = i * (barW + gap)
                        drawRoundRect(
                            color = barTrack,
                            topLeft = Offset(x, 0f),
                            size = Size(barW, size.height),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                        )
                        val sampleIdx = i - (slotCount - ramHistory.size)
                        if (sampleIdx in ramHistory.indices) {
                            val frac = ramHistory[sampleIdx].coerceIn(0.05f, 1f)
                            val h = size.height * frac
                            val c = when {
                                frac > 0.85f -> barError
                                frac > 0.72f -> barWarn
                                else -> barPrimary
                            }
                            drawRoundRect(
                                color = c,
                                topLeft = Offset(x, size.height - h),
                                size = Size(barW, h),
                                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    MetricBlock("Max Standard GGUF", "${"%.1f".format(tierSummary.maxSafeFileGb)} GB")
                    MetricBlock("Max Colibri GGUF", "${"%.1f".format(tierSummary.maxColibriFileGb)} GB")
                    MetricBlock("Free Storage", "${"%.1f".format(hw.freeStorageGb)} GB")
                }
            }
        }

        // 3. CPU, SoC & GPU Capabilities
        item {
            PrecisionCard {
                SectionHeader(
                    title = "CPU & GPU Acceleration",
                    subtitle = hw.socHardware,
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    MetricBlock("CPU Cores", "${hw.cpuCores} threads")
                    MetricBlock("Active Profile Threads", "${mainViewModel.container.hardwareProfiler.recommendedThreadCount(settings.resourceProfile)}")
                    MetricBlock("Graphics API", hw.glesVersion)
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusPill(
                        text = if (hw.vulkanSupported) "Vulkan Hardware: YES" else "Vulkan: NO",
                        containerColor = if (hw.vulkanSupported) EmeraldDarkBg else CoralDarkBg,
                        contentColor = if (hw.vulkanSupported) EmeraldOnline else CoralError,
                        icon = Icons.Outlined.Memory,
                    )
                    StatusPill(
                        text = if (hw.vulkanComputeSupported) "Vulkan Compute: YES" else "CPU SIMD Fallback",
                        containerColor = if (hw.vulkanComputeSupported) IndigoDarkBg else MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = if (hw.vulkanComputeSupported) IndigoThinking else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (hw.cpuCoreFreqMhz.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Core Clocks (MHz): " + hw.cpuCoreFreqMhz.mapIndexed { idx, mhz -> "C$idx:${mhz}" }.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "ABIs: ${hw.supportedAbis.joinToString(", ")} · Storage: ${"%.1f".format(hw.freeStorageGb)} / ${"%.1f".format(hw.totalStorageGb)} GB free",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // 4. Real-Time Thermal & Battery Safety Guard
        item {
            PrecisionCard {
                SectionHeader(
                    title = "Thermal & Battery Safety",
                    subtitle = "Prevents thermal throttling and battery sag during local inference"
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        StatusPill(
                            text = hw.thermalStatusLabel,
                            containerColor = if (hw.thermalWarning) CoralDarkBg else EmeraldDarkBg,
                            contentColor = if (hw.thermalWarning) CoralError else EmeraldOnline,
                            icon = Icons.Outlined.Thermostat,
                        )
                        StatusPill(
                            text = "${hw.batteryTempCelsius}°C",
                            containerColor = if (hw.batteryTempCelsius >= 40f) AmberDarkBg else MaterialTheme.colorScheme.surfaceContainer,
                            contentColor = if (hw.batteryTempCelsius >= 40f) AmberWarn else MaterialTheme.colorScheme.onSurface,
                        )
                        StatusPill(
                            text = "${hw.batteryPercent}%${if (hw.isCharging) " ⚡" else ""}",
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            icon = Icons.Outlined.BatteryChargingFull,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = if (hw.thermalWarning) {
                        "Thermal Guard ACTIVE: Pause heavy local generation or switch to Battery Saver profile until temperature drops below 40°C."
                    } else {
                        "Thermal headroom nominal. Safe for sustained GGUF quantization benchmarks and Colibri inference."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (hw.thermalWarning) CoralError else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // 5. Quantization & Model Size Fit Matrix for THIS Phone
        item {
            PrecisionCard {
                SectionHeader(
                    title = "Model Selection & Quantization Matrix",
                    subtitle = "${tierSummary.deviceClassLabel} · Colibri: ${settings.colibri.summaryLine()}",
                    trailing = {
                        FilledTonalButton(
                            onClick = onOpenGgufManager,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Icon(Icons.Outlined.Hub, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("GGUF Hub")
                        }
                    }
                )
                Spacer(modifier = Modifier.height(10.dp))
                quantFitSamples.forEachIndexed { idx, (labelAndDesc, bytes, fit) ->
                    val (label, desc) = labelAndDesc
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "$label (${formatBytes(bytes)}) · ${fit.estimatedSpeedLabel}",
                                style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            )
                            Text(
                                text = "$desc · Colibri RAM ~${formatMbToGb(fit.colibriRamMb)} (saves ${fit.ramSavedMb} MB)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        DeviceFitPill(tier = fit.tier)
                    }
                    if (idx < quantFitSamples.lastIndex) HorizontalDivider()
                }
            }
        }

        // 6. Real-Time Compute Benchmark Runner
        item {
            PrecisionCard {
                SectionHeader(
                    title = "Performance Benchmark",
                    subtitle = "Measure actual FP32 compute throughput & live Gemini streaming latency"
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { agentServerViewModel.runDeviceAndAiBenchmark(settings.resourceProfile, includeCloudProbe = false) },
                        enabled = !isRunningBenchmark,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("hw_run_cpu_bench_btn"),
                    ) {
                        if (isRunningBenchmark) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                        } else {
                            Icon(Icons.Outlined.Speed, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Run Device CPU Test")
                    }
                    OutlinedButton(
                        onClick = { agentServerViewModel.runDeviceAndAiBenchmark(settings.resourceProfile, includeCloudProbe = true) },
                        enabled = !isRunningBenchmark,
                    ) {
                        Icon(Icons.Outlined.Bolt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("CPU + Cloud")
                    }
                }
                if (!benchmarkBanner.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(benchmarkBanner!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        if (benchmarks.isNotEmpty()) {
            item { SectionHeader(title = "Recent Device Benchmarks", subtitle = "${benchmarks.size} saved runs") }
            items(benchmarks.take(5), key = { it.id }) { b ->
                PrecisionCard(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(b.modelId, style = MaterialTheme.typography.titleSmall)
                        StatusPill(
                            text = "${"%.2f".format(b.tokensPerSecond)} ${if (b.runtimeId == "llama.cpp") "GFLOP/s" else "tok/s"}",
                            containerColor = EmeraldDarkBg,
                            contentColor = EmeraldOnline,
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        "Time/TTFT: ${b.ttftMs}ms · Peak RAM: ${b.peakMemoryMb} MB · Temp: ${b.temperatureC}°C",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun MetricBlock(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFontFamily),
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
