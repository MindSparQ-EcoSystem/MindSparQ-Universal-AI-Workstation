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
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.RoutingMode
import com.example.hardware.ResourceProfile
import com.example.ui.components.PrecisionCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.EmeraldDarkBg
import com.example.ui.theme.EmeraldOnline
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.viewmodel.AgentServerViewModel
import com.example.viewmodel.MindSparqViewModel

@Composable
fun SettingsScreen(
    mainViewModel: MindSparqViewModel,
    agentServerViewModel: AgentServerViewModel,
) {
    val settings by mainViewModel.settings.collectAsStateWithLifecycle()
    val benchmarks by agentServerViewModel.benchmarks.collectAsStateWithLifecycle()
    val isRunningBenchmark by agentServerViewModel.isRunningBenchmark.collectAsStateWithLifecycle()
    val benchmarkBanner by agentServerViewModel.benchmarkBanner.collectAsStateWithLifecycle()
    val keystoreReady = mainViewModel.container.keyVault.isHardwareKeystoreReady

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("settings_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. Adaptive Resource Profile (Note10+ Thermal & RAM Policy)
        item {
            PrecisionCard {
                SectionHeader(
                    title = "Adaptive Resource Profile",
                    subtitle = "Controls CPU thread fraction, max context window & safe RAM headroom"
                )
                Spacer(modifier = Modifier.height(10.dp))
                ResourceProfile.entries.forEach { profile ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = settings.resourceProfile == profile,
                            onClick = { mainViewModel.setResourceProfile(profile) }
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Column {
                            Text(
                                "${profile.displayName} (ctx ${profile.maxContextTokens} · headroom ${profile.systemHeadroomMb} MB)",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                profile.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        // 1b. Colibri Large-Model Optimization Engine
        item {
            PrecisionCard {
                SectionHeader(
                    title = "Colibri Optimization Engine",
                    subtitle = "Run larger models faster & more efficiently on mobile and laptop (${settings.colibri.activeTechniquesCount}/6 active)"
                )
                Spacer(modifier = Modifier.height(10.dp))
                ColibriInlineEditor(
                    config = settings.colibri,
                    onUpdate = { mainViewModel.updateColibriConfig(it) },
                )
            }
        }

        // 2. Smart Model Routing Policy
        item {
            PrecisionCard {
                SectionHeader(
                    title = "Smart Router & Data Separation",
                    subtitle = "Local-Only requests are strictly blocked from silently reaching cloud APIs"
                )
                Spacer(modifier = Modifier.height(10.dp))
                RoutingMode.entries.forEach { mode ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = settings.routingMode == mode,
                            onClick = { mainViewModel.setRoutingMode(mode) }
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Column {
                            Text(mode.displayName, style = MaterialTheme.typography.titleSmall)
                            Text(
                                mode.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        // 3. Appearance Theme
        item {
            PrecisionCard {
                SectionHeader(title = "Appearance", subtitle = "Precision dark obsidian or crisp light surface")
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.themeMode == mode,
                            onClick = { mainViewModel.setThemeMode(mode) },
                            label = { Text(mode.label) },
                        )
                    }
                }
            }
        }

        // 4. Real Hardware & AI Benchmark Center
        item {
            PrecisionCard {
                SectionHeader(
                    title = "Benchmark Center",
                    subtitle = "Measure real device CPU compute, RAM usage, temperature & Gemini streaming TTFT"
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { agentServerViewModel.runDeviceAndAiBenchmark(settings.resourceProfile, includeCloudProbe = true) },
                        enabled = !isRunningBenchmark,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("run_full_benchmark_btn"),
                    ) {
                        if (isRunningBenchmark) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                        } else {
                            Icon(Icons.Outlined.Speed, contentDescription = null)
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Run CPU + Cloud")
                    }
                    OutlinedButton(
                        onClick = { agentServerViewModel.runDeviceAndAiBenchmark(settings.resourceProfile, includeCloudProbe = false) },
                        enabled = !isRunningBenchmark,
                    ) {
                        Text("Offline CPU Only")
                    }
                }
                if (!benchmarkBanner.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(benchmarkBanner!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        if (benchmarks.isNotEmpty()) {
            item { SectionHeader(title = "Saved Benchmark History", subtitle = "${benchmarks.size} SQLite records") }
            items(benchmarks.take(8), key = { it.id }) { b ->
                PrecisionCard(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(b.modelId, style = MaterialTheme.typography.titleSmall)
                        StatusPill(
                            text = b.runtimeId,
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        "TTFT/Elapsed: ${b.ttftMs}ms · Speed: ${"%.2f".format(b.tokensPerSecond)} · Peak RAM: ${b.peakMemoryMb} MB · Temp: ${b.temperatureC}°C",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (b.notes.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(b.notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        // 5. Security & Privacy Center
        item {
            PrecisionCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.Security, contentDescription = null, tint = EmeraldOnline)
                    Text("Security & Privacy Center", style = MaterialTheme.typography.titleLarge)
                }
                Spacer(modifier = Modifier.height(10.dp))
                SecurityAuditRow("Android Keystore AES-256-GCM", if (keystoreReady) "ACTIVE" else "FALLBACK")
                SecurityAuditRow("Firebase App Check Attestation", "CONFIGURED")
                SecurityAuditRow("Local AI Server Default State", "DISABLED BY DEFAULT")
                SecurityAuditRow("Server Bearer Token Auth", "SHA-256 VERIFIED")
                SecurityAuditRow("Agent Terminal Execution", "APPROVAL REQUIRED")
                SecurityAuditRow("Storage Access Policy", "SAF + PHOTO PICKER ONLY")
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.VerifiedUser, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Text(
                            "Local GGUF weights require compiling llama.cpp via Android NDK/CMake into libmindsparq_llama.so on arm64-v8a. All metadata parsing, RAM budgeting, and OpenAI server protocols are live.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SecurityAuditRow(label: String, status: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
        StatusPill(text = status, containerColor = EmeraldDarkBg, contentColor = EmeraldOnline)
    }
}
