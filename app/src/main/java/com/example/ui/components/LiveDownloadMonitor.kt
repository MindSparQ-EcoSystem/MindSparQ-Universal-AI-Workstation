package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.DownloadEntity
import com.example.runtime.ActiveTransferTelemetry
import com.example.runtime.ModelDownloadForegroundService
import com.example.ui.theme.AmberDarkBg
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.CoralDarkBg
import com.example.ui.theme.CoralError
import com.example.ui.theme.EmeraldDarkBg
import com.example.ui.theme.EmeraldOnline
import com.example.ui.theme.IndigoDarkBg
import com.example.ui.theme.IndigoThinking
import com.example.ui.theme.JetBrainsMonoFontFamily

/**
 * Persistent top live transfer strip shown whenever a GGUF model is actively downloading
 * across any Model Hub tab, so the user always sees live speed, percentage, and background state.
 */
@Composable
fun ActiveDownloadMiniStrip(
    downloads: List<DownloadEntity>,
    telemetry: Map<String, ActiveTransferTelemetry>,
    onTapOpenLocalTab: () -> Unit,
) {
    val active = downloads.firstOrNull {
        it.status == "DOWNLOADING" || it.status == "MERGING" || it.status == "VERIFYING"
    } ?: return
    val live = telemetry[active.id]
    val downloaded = live?.downloadedBytes ?: active.downloadedBytes
    val total = (live?.totalBytes ?: active.totalBytes).coerceAtLeast(0L)
    val fraction = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
    val pct = if (total > 0L) (fraction * 100f).toInt().coerceIn(0, 100) else 0
    val phase = live?.phaseLabel ?: when (active.status) {
        "VERIFYING" -> "VERIFYING SHA-256"
        "MERGING" -> "MERGING CHUNKS"
        else -> "CONNECTING"
    }
    val speedText = if (live != null && live.speedBytesPerSec > 0L) {
        "${formatBytes(live.speedBytesPerSec)}/s · ETA ${ModelDownloadForegroundService.formatEta(live.etaSeconds)}"
    } else {
        "Background download active"
    }

    Surface(
        onClick = onTapOpenLocalTab,
        color = IndigoDarkBg,
        contentColor = IndigoThinking,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("active_download_mini_strip"),
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Outlined.Bolt, contentDescription = null, modifier = Modifier.size(16.dp), tint = IndigoThinking)
                    Text(
                        text = active.displayName,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (total > 0L) "$pct% · $phase" else phase,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = IndigoThinking,
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            if (phase == "CONNECTING" || phase == "MERGING" || total <= 0L) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
            }
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = "${formatBytes(downloaded)} / ${if (total > 0L) formatBytes(total) else "resolving…"} · $speedText",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Full live GGUF download card pinned at the top of the GGUF Model Manager.
 * Displays 4× Turbo stream status, live MB/s speed, ETA, Fast Resume capability,
 * and Pause / Fast Resume / Cancel actions.
 */
@Composable
fun LiveDownloadCard(
    dl: DownloadEntity,
    live: ActiveTransferTelemetry?,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onOpenProviders: (() -> Unit)? = null,
) {
    val downloaded = live?.downloadedBytes ?: dl.downloadedBytes
    val total = (live?.totalBytes ?: dl.totalBytes).coerceAtLeast(0L)
    val fraction = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
    val pct = if (total > 0L) (fraction * 100f).toInt().coerceIn(0, 100) else 0
    val isActiveTransfer = dl.status == "DOWNLOADING" || dl.status == "MERGING" || dl.status == "VERIFYING"
    val phase = when (dl.status) {
        "DOWNLOADING" -> live?.phaseLabel ?: "CONNECTING"
        "MERGING" -> "MERGING 4× PARTS"
        "VERIFYING" -> "VERIFYING GGUF & SHA-256"
        "PAUSED" -> "PAUSED · FAST RESUME READY"
        "COMPLETED" -> "INSTALLED & VERIFIED"
        "FAILED" -> "FAILED · TAP RETRY"
        else -> dl.status
    }

    PrecisionCard(
        containerColor = if (dl.status == "DOWNLOADING") {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.surface
        },
        modifier = Modifier.testTag("live_download_card_${dl.id}"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = dl.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusPill(
                        text = phase,
                        containerColor = when (dl.status) {
                            "DOWNLOADING" -> IndigoDarkBg
                            "COMPLETED" -> EmeraldDarkBg
                            "PAUSED" -> AmberDarkBg
                            "FAILED" -> CoralDarkBg
                            else -> MaterialTheme.colorScheme.surfaceContainer
                        },
                        contentColor = when (dl.status) {
                            "DOWNLOADING" -> IndigoThinking
                            "COMPLETED" -> EmeraldOnline
                            "PAUSED" -> AmberWarn
                            "FAILED" -> CoralError
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        icon = when (dl.status) {
                            "DOWNLOADING" -> Icons.Outlined.Bolt
                            "COMPLETED" -> Icons.Outlined.CheckCircle
                            "FAILED" -> Icons.Outlined.ErrorOutline
                            else -> Icons.Outlined.CloudDownload
                        },
                    )
                    if (live?.supportsRangeResume == true || dl.status == "PAUSED") {
                        StatusPill(
                            text = "Fast Resume",
                            containerColor = EmeraldDarkBg,
                            contentColor = EmeraldOnline,
                        )
                    }
                }
            }
            if (dl.status == "DOWNLOADING" || dl.status == "PAUSED") {
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "$pct%",
                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (isActiveTransfer) {
            if (phase == "CONNECTING" || phase == "RESOLVING OPEN REPO" || dl.status == "MERGING" || dl.status == "VERIFYING" || total <= 0L) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
            }
            Spacer(modifier = Modifier.height(6.dp))
            val speedStr = when {
                dl.status == "MERGING" -> "Assembling final .gguf file…"
                dl.status == "VERIFYING" -> "Checking GGUF header & SHA-256…"
                phase == "RESOLVING OPEN REPO" -> "Resolving verified open Hugging Face mirror…"
                live != null && live.speedBytesPerSec > 0L ->
                    "${formatBytes(live.speedBytesPerSec)}/s · ETA ${ModelDownloadForegroundService.formatEta(live.etaSeconds)}"
                else -> "Connecting 4× parallel HTTP Range streams…"
            }
            Text(
                text = "${formatBytes(downloaded)} / ${if (total > 0L) formatBytes(total) else "resolving size…"} · $speedStr",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = "Runs in Android background foreground service · Safe to switch apps or lock screen",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else if (dl.status == "PAUSED") {
            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Checkpoint saved at ${formatBytes(downloaded)} / ${formatBytes(total)} · Resumes instantly without re-downloading",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = AmberWarn,
            )
        } else if (dl.status == "COMPLETED") {
            Text(
                text = "${formatBytes(downloaded)} · SHA-256: ${dl.checksumStatus} · Ready in Installed Local GGUF Models",
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = EmeraldOnline,
            )
        } else {
            Text(
                text = "${formatBytes(downloaded)} / ${formatBytes(total)} · Partial data preserved for Fast Resume",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (!dl.errorMessage.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(dl.errorMessage, style = MaterialTheme.typography.bodySmall, color = CoralError)
        }

        Spacer(modifier = Modifier.height(10.dp))
        val needsTokenHint = dl.status == "FAILED" && (
            dl.errorMessage?.contains("token", ignoreCase = true) == true ||
                dl.errorMessage?.contains("gated", ignoreCase = true) == true ||
                dl.errorMessage?.contains("401", ignoreCase = true) == true
            )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (dl.status == "DOWNLOADING") {
                OutlinedButton(
                    onClick = onPause,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("download_pause_btn_${dl.id}"),
                ) {
                    Icon(Icons.Outlined.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Pause")
                }
            } else if (dl.status == "PAUSED" || dl.status == "FAILED") {
                FilledTonalButton(
                    onClick = onResume,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("download_resume_btn_${dl.id}"),
                ) {
                    Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (dl.status == "FAILED") "Retry" else "Fast Resume")
                }
            }
            if (needsTokenHint && onOpenProviders != null) {
                OutlinedButton(
                    onClick = onOpenProviders,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("download_add_hf_token_btn_${dl.id}"),
                ) {
                    Icon(Icons.Outlined.Key, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("HF Token")
                }
            }
            OutlinedButton(
                onClick = onCancel,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.testTag("download_cancel_btn_${dl.id}"),
            ) {
                Icon(Icons.Outlined.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(if (dl.status == "COMPLETED") "Dismiss" else "Cancel")
            }
        }
    }
}
