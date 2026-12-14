package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.ServerBindMode
import com.example.data.local.UserSettings
import com.example.hardware.DeviceHardwareProfile
import com.example.ui.components.MonospaceCodeCard
import com.example.ui.components.PrecisionCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.copyToClipboard
import com.example.ui.theme.CoralDarkBg
import com.example.ui.theme.CoralError
import com.example.ui.theme.EmeraldDarkBg
import com.example.ui.theme.EmeraldOnline
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.viewmodel.AgentServerViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ServerBridgeScreen(
    viewModel: AgentServerViewModel,
    settings: UserSettings,
    hardware: DeviceHardwareProfile,
) {
    val context = LocalContext.current
    val server by viewModel.serverSnapshot.collectAsStateWithLifecycle()
    val auditLogs by viewModel.auditLogs.collectAsStateWithLifecycle()
    val token by viewModel.serverToken.collectAsStateWithLifecycle()
    val probe by viewModel.probeResult.collectAsStateWithLifecycle()

    var revealToken by remember { mutableStateOf(false) }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        viewModel.startLocalServer()
    }

    val startServerSafely = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.startLocalServer()
        }
    }

    val openCodeJson = remember(settings.serverPort, settings.serverBindMode, hardware.lanIpAddress, server.isRunning) {
        viewModel.generateOpenCodeJson(settings.serverPort, settings.serverBindMode, hardware.lanIpAddress)
    }
    val adbCommands = remember(settings.serverPort, revealToken, token) {
        viewModel.generateAdbCommands(settings.serverPort, revealToken)
    }
    val timeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("server_bridge_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. Master Local AI Server Control Card
        item {
            PrecisionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(
                            Icons.Outlined.Dns,
                            contentDescription = "Local AI Server",
                            tint = if (server.isRunning) EmeraldOnline else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(26.dp),
                        )
                        Column {
                            Text("Mobile AI Server", style = MaterialTheme.typography.titleLarge)
                            Text(
                                text = if (server.isRunning) {
                                    "Listening on ${server.bindMode.host}:${server.port}"
                                } else {
                                    "Disabled by default · Start explicitly for laptop clients"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (server.isRunning) EmeraldOnline else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    StatusPill(
                        text = if (server.isRunning) "ONLINE" else "STOPPED",
                        containerColor = if (server.isRunning) EmeraldDarkBg else MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = if (server.isRunning) EmeraldOnline else MaterialTheme.colorScheme.onSurfaceVariant,
                        dotColor = if (server.isRunning) EmeraldOnline else MaterialTheme.colorScheme.outline,
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Bind Mode Selection
                Text("Transport Binding", style = MaterialTheme.typography.labelLarge)
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ServerBindMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.serverBindMode == mode,
                            onClick = { if (!server.isRunning) viewModel.updateServerBindMode(mode) },
                            label = { Text(mode.displayName) },
                            enabled = !server.isRunning,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Hybrid Gemini Gateway Relay", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Allow authenticated OpenCode clients to use Gemini via this phone when no local GGUF is loaded",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = settings.allowCloudGatewayRelay,
                        onCheckedChange = { viewModel.updateCloudRelay(it) },
                    )
                }

                if (!server.lastError.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(server.lastError!!, style = MaterialTheme.typography.bodySmall, color = CoralError)
                }

                Spacer(modifier = Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (server.isRunning) {
                        Button(
                            onClick = { viewModel.stopLocalServer() },
                            colors = ButtonDefaults.buttonColors(containerColor = CoralError),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("stop_server_btn"),
                        ) {
                            Icon(Icons.Outlined.PowerSettingsNew, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Stop Server")
                        }
                    } else {
                        Button(
                            onClick = startServerSafely,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("start_server_btn"),
                        ) {
                            Icon(Icons.Outlined.PowerSettingsNew, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Start AI Server")
                        }
                    }

                    FilledTonalButton(
                        onClick = { viewModel.runServerSelfTest(settings.serverPort) },
                        enabled = !probe.isTesting,
                        modifier = Modifier.testTag("server_selftest_btn"),
                    ) {
                        if (probe.isTesting) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Outlined.HealthAndSafety, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Self-Test")
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "Requests: ${server.totalRequests}",
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                    )
                    Text(
                        "401 Blocked: ${server.rejectedAuthRequests}",
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = if (server.rejectedAuthRequests > 0) CoralError else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "LAN IP: ${hardware.lanIpAddress ?: "Loopback"}",
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                if (!probe.lastProbeOutput.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Surface(
                        color = if (probe.lastProbeSuccess == true) EmeraldDarkBg else CoralDarkBg,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = probe.lastProbeOutput!!,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (probe.lastProbeSuccess == true) EmeraldOnline else CoralError,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            }
        }

        // 2. Bearer Authentication Token Card
        item {
            PrecisionCard {
                SectionHeader(
                    title = "Server Access Token",
                    subtitle = "Required as Authorization: Bearer <token> on all /v1/* endpoints"
                )
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = if (revealToken) token else "${token.take(8)}••••••••••••••••••••",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { revealToken = !revealToken }, modifier = Modifier.size(34.dp)) {
                            Icon(
                                if (revealToken) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = "Toggle token visibility",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        IconButton(onClick = { copyToClipboard(context, "Server Token", token) }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy token", modifier = Modifier.size(18.dp))
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "SHA-256 Hash: ${viewModel.getServerTokenHashPreview()}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(onClick = { viewModel.rotateServerToken() }) {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Rotate")
                    }
                }
            }
        }

        // 3. OpenCode Configuration Generator
        item {
            PrecisionCard {
                SectionHeader(
                    title = "OpenCode Configuration",
                    subtitle = "Generated from live active model metadata & transport mode",
                    trailing = {
                        IconButton(
                            onClick = {
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "application/json"
                                    putExtra(Intent.EXTRA_TEXT, openCodeJson)
                                }
                                context.startActivity(Intent.createChooser(intent, "Export opencode.json"))
                            }
                        ) {
                            Icon(Icons.Outlined.Share, contentDescription = "Export opencode.json")
                        }
                    }
                )
                Spacer(modifier = Modifier.height(10.dp))
                MonospaceCodeCard(title = "opencode.json", code = openCodeJson)
            }
        }

        // 4. ADB USB Bridge Commands
        item {
            PrecisionCard {
                SectionHeader(
                    title = "USB Bridge (ADB Port Forwarding)",
                    subtitle = "Connect Laptop to Note10+ over USB-C without Internet"
                )
                Spacer(modifier = Modifier.height(10.dp))
                MonospaceCodeCard(title = "terminal (Linux / Windows)", code = adbCommands)
            }
        }

        // 5. Real-Time Server Audit Log
        item {
            SectionHeader(
                title = "API Audit Logs",
                subtitle = "${auditLogs.size} recent events",
                trailing = {
                    if (auditLogs.isNotEmpty()) {
                        OutlinedButton(onClick = { viewModel.clearServerAuditLogs() }) { Text("Clear") }
                    }
                }
            )
        }

        if (auditLogs.isEmpty()) {
            item {
                PrecisionCard {
                    Text(
                        "No API calls recorded yet. Start the server and tap Self-Test or connect via ADB.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            items(auditLogs.take(20), key = { it.id }) { log ->
                PrecisionCard(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "${log.method} ${log.path}",
                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFontFamily),
                        )
                        StatusPill(
                            text = "HTTP ${log.statusCode}",
                            containerColor = if (log.statusCode in 200..299) EmeraldDarkBg else CoralDarkBg,
                            contentColor = if (log.statusCode in 200..299) EmeraldOnline else CoralError,
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        "${timeFormat.format(Date(log.timestampMs))} · ${log.clientIp} · ${log.latencyMs}ms · ${log.detail}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
