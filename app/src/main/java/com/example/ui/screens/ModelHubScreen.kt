package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeveloperBoard
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Laptop
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.CatalogModelEntity
import com.example.hardware.ColibriOptimizationConfig
import com.example.hardware.CuratedDeviceModel
import com.example.hardware.DeviceFitTier
import com.example.hardware.DeviceHardwareProfile
import com.example.hardware.DeviceModelAdvisor
import com.example.hardware.KvCacheQuant
import com.example.hardware.ResourceProfile
import com.example.runtime.HfGgufFileOption
import com.example.runtime.HfGgufRepoSummary
import com.example.security.SecureKeyVault
import com.example.ui.components.ActiveDownloadMiniStrip
import com.example.ui.components.DeviceFitPill
import com.example.ui.components.LiveDownloadCard
import com.example.ui.components.ModelPurposeHelper
import com.example.ui.components.PrecisionCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.UseCaseTagRow
import com.example.ui.components.bringIntoViewOnFocus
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
import com.example.viewmodel.ModelHubViewModel

@Composable
fun ModelHubScreen(
    viewModel: ModelHubViewModel,
    resourceProfile: ResourceProfile,
    initialTab: Int = 0,
    onUseModelInChat: (providerId: String, modelId: String) -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val hardware by viewModel.hardwareProfile.collectAsStateWithLifecycle()
    val catalogModels by viewModel.catalogModels.collectAsStateWithLifecycle()
    val localModels by viewModel.localModels.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val telemetry by viewModel.activeTelemetry.collectAsStateWithLifecycle()
    val runtimeStatus by viewModel.runtimeStatus.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(initialTab) }
    LaunchedEffect(initialTab) { selectedTab = initialTab }

    val context = LocalContext.current
    var catalogFilter by remember { mutableStateOf("ALL") }
    var catalogQuery by remember { mutableStateOf("") }
    var hfQuery by remember { mutableStateOf("Qwen2.5-3B GGUF") }
    var directUrl by remember { mutableStateOf("") }
    var curatedFilter by remember { mutableStateOf("ALL") }
    var quantFilter by remember { mutableStateOf("ALL") }
    var evaluateForLaptop by remember { mutableStateOf(false) }
    var showColibriControls by remember { mutableStateOf(false) }

    val quantFilters = remember {
        listOf("ALL", "Q2_K", "Q3_K_M", "IQ4_XS", "Q4_K_M", "Q5_K_M", "Q6_K", "Q8_0")
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> /* Background download runs cleanly regardless of notification toggle */ }

    fun ensureNotificationThen(action: () -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        action()
    }

    val colibri = settings.colibri
    val targetAvailRamMb: Long? = if (evaluateForLaptop) 8192L else null

    val deviceSummary = remember(hardware, resourceProfile, colibri) {
        DeviceModelAdvisor.summarizeDeviceTier(hardware, resourceProfile, colibri)
    }

    val curatedModels = remember(hardware, resourceProfile, colibri, targetAvailRamMb) {
        DeviceModelAdvisor.recommendedModelsForDevice(
            hw = hardware,
            profile = resourceProfile,
            colibri = colibri,
            overrideAvailableRamMb = targetAvailRamMb,
        )
    }

    val filteredCurated = remember(curatedModels, curatedFilter, quantFilter) {
        val byCategory = when (curatedFilter) {
            "BEST" -> curatedModels.filter { it.assessment.tier == DeviceFitTier.BEST_FAST || it.assessment.tier == DeviceFitTier.COMPATIBLE }
            "UNCENSORED" -> curatedModels.filter { it.isUncensored }
            "CODING" -> curatedModels.filter { it.category == "CODING" }
            "REASONING" -> curatedModels.filter { it.category == "REASONING" }
            "FAST" -> curatedModels.filter { it.category == "FAST" || it.assessment.tier == DeviceFitTier.BEST_FAST }
            else -> curatedModels
        }
        if (quantFilter == "ALL") byCategory else byCategory.filter { matchesQuantLevel(it.quantization, quantFilter) }
    }

    val ggufPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.importLocalGgufUri(uri, resourceProfile)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = selectedTab) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text("Local & Device (${localModels.size})", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier.testTag("tab_local_gguf")
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text("Cloud Catalog", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier.testTag("tab_cloud_catalog")
            )
            Tab(
                selected = selectedTab == 2,
                onClick = { selectedTab = 2 },
                text = { Text("Providers", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier.testTag("tab_providers")
            )
        }

        // Live persistent transfer bar visible across all tabs when downloading
        ActiveDownloadMiniStrip(
            downloads = downloads,
            telemetry = telemetry,
            onTapOpenLocalTab = { selectedTab = 0 },
        )

        if (!uiState.statusMessage.isNullOrBlank()) {
            Surface(color = EmeraldDarkBg, contentColor = EmeraldOnline, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = uiState.statusMessage!!,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = { viewModel.clearBanner() },
                        modifier = Modifier.testTag("dismiss_hub_status_btn"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Dismiss message",
                            tint = EmeraldOnline,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
        if (!uiState.errorMessage.isNullOrBlank()) {
            Surface(color = CoralDarkBg, contentColor = CoralError, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = uiState.errorMessage!!,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = { viewModel.clearBanner() },
                        modifier = Modifier.testTag("dismiss_hub_error_btn"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Dismiss error",
                            tint = CoralError,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        when (selectedTab) {
            0 -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 64.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // 0. Live 4x Turbo Background Downloads & Fast Resume (pinned at top!)
                    if (downloads.isNotEmpty()) {
                        item {
                            SectionHeader(
                                title = "Active & Background Downloads",
                                subtitle = "4× Turbo multi-stream · Fast Resume checkpoints · Runs in background",
                            )
                        }
                        items(downloads, key = { "dl_${it.id}" }) { dl ->
                            LiveDownloadCard(
                                dl = dl,
                                live = telemetry[dl.id],
                                onPause = { viewModel.pauseDownload(dl) },
                                onResume = { ensureNotificationThen { viewModel.resumeDownload(dl) } },
                                onCancel = { viewModel.cancelDownload(dl) },
                                onOpenProviders = { selectedTab = 2 },
                            )
                        }
                    }

                    // 1. Hardware Compatibility Profile & Colibri Engine Card
                    item {
                        PrecisionCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Outlined.DeveloperBoard, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Column {
                                        Text(
                                            text = "${hardware.manufacturer} ${hardware.model}",
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${formatMbToGb(hardware.availableRamMb)} free / ${formatMbToGb(hardware.totalRamMb)} RAM · ${hardware.cpuCores} cores · ${"%.1f".format(hardware.freeStorageGb)} GB disk",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                                IconButton(onClick = { viewModel.refreshHardware() }) {
                                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh device specs")
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            // Target Device Switcher: This Phone vs Laptop Bridge
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = !evaluateForLaptop,
                                    onClick = { evaluateForLaptop = false },
                                    label = { Text("This Phone") },
                                    leadingIcon = { Icon(Icons.Outlined.PhoneAndroid, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    modifier = Modifier.testTag("target_this_phone_chip"),
                                )
                                FilterChip(
                                    selected = evaluateForLaptop,
                                    onClick = { evaluateForLaptop = true },
                                    label = { Text("Laptop Bridge (10 GB)") },
                                    leadingIcon = { Icon(Icons.Outlined.Laptop, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    modifier = Modifier.testTag("target_laptop_chip"),
                                )
                            }

                            Spacer(modifier = Modifier.height(8.dp))
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = if (evaluateForLaptop) {
                                            "Laptop Target (~8 GB free RAM) · Best: 3B–8B (up to 12B with Colibri)"
                                        } else {
                                            "${deviceSummary.deviceClassLabel} · Best: ${deviceSummary.recommendedParamRange}"
                                        },
                                        style = MaterialTheme.typography.labelLarge,
                                        color = EmeraldOnline,
                                    )
                                    Text(
                                        text = "Ideal Quant: ${deviceSummary.idealQuantization} · Max safe GGUF: ${"%.1f".format(deviceSummary.maxSafeFileGb)} GB (up to ${"%.1f".format(deviceSummary.maxColibriFileGb)} GB with Colibri Engine)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = deviceSummary.advice,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            // Colibri Fast-Inference Optimization Engine Strip
                            Surface(
                                onClick = { showColibriControls = !showColibriControls },
                                color = IndigoDarkBg,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("colibri_toggle_panel"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(Icons.Outlined.Bolt, contentDescription = null, tint = IndigoThinking, modifier = Modifier.size(18.dp))
                                        Column {
                                            Text(
                                                "Colibri Large-Model Optimization (${colibri.activeTechniquesCount}/6 active)",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = IndigoThinking,
                                            )
                                            Text(
                                                colibri.summaryLine(),
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    Icon(
                                        if (showColibriControls) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                        contentDescription = "Toggle Colibri settings",
                                        tint = IndigoThinking,
                                    )
                                }
                            }

                            if (showColibriControls) {
                                Spacer(modifier = Modifier.height(10.dp))
                                ColibriInlineEditor(
                                    config = colibri,
                                    onUpdate = { viewModel.updateColibriConfig(it) },
                                )
                            }
                        }
                    }

                    // 2. Hugging Face GGUF Live Search (Unfiltered · Exact File Sizes + RAM Fit)
                    item {
                        PrecisionCard {
                            SectionHeader(
                                title = "Search Any GGUF Model (Unfiltered)",
                                subtitle = "Shows exact file sizes (GB/MB), quantizations, RAM needed & device compatibility"
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                StatusPill(
                                    text = "No Censorship Filter",
                                    containerColor = AmberDarkBg,
                                    contentColor = AmberWarn,
                                    icon = Icons.Outlined.LockOpen,
                                )
                                StatusPill(
                                    text = "Live Exact Sizes",
                                    containerColor = EmeraldDarkBg,
                                    contentColor = EmeraldOnline,
                                )
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                val quickSearches = listOf(
                                    "Qwen2.5-3B GGUF" to "Qwen 3B",
                                    "abliterated GGUF" to "Uncensored / Abliterated",
                                    "dolphin llama GGUF" to "Dolphin Uncensored",
                                    "Qwen2.5-Coder GGUF" to "Coder",
                                    "DeepSeek-R1 GGUF" to "DeepSeek R1",
                                    "Llama-3.2-3B GGUF" to "Llama 3.2",
                                )
                                items(quickSearches) { (queryStr, label) ->
                                    FilterChip(
                                        selected = hfQuery.equals(queryStr, ignoreCase = true),
                                        onClick = {
                                            hfQuery = queryStr
                                            viewModel.searchHuggingFace(queryStr)
                                        },
                                        label = { Text(label) },
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = hfQuery,
                                    onValueChange = { hfQuery = it },
                                    placeholder = { Text("Search any model (e.g. dolphin, qwen, mistral, abliterated)...") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(onSearch = { viewModel.searchHuggingFace(hfQuery) }),
                                    modifier = Modifier
                                        .weight(1f)
                                        .bringIntoViewOnFocus()
                                        .testTag("hf_search_input"),
                                )
                                Button(
                                    onClick = { viewModel.searchHuggingFace(hfQuery) },
                                    enabled = !uiState.isSearchingHf && hfQuery.isNotBlank(),
                                    modifier = Modifier.testTag("hf_search_btn"),
                                ) {
                                    if (uiState.isSearchingHf) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                    } else {
                                        Icon(Icons.Outlined.Search, contentDescription = "Search Hugging Face")
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "Quantization Level Filter:",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(quantFilters) { q ->
                                    FilterChip(
                                        selected = quantFilter == q,
                                        onClick = { quantFilter = q },
                                        label = { Text(if (q == "ALL") "All Quants" else q) },
                                        modifier = Modifier.testTag("quant_filter_$q"),
                                    )
                                }
                            }

                            if (uiState.isSearchingHf) {
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    "Fetching models & exact GGUF quantization sizes from Hugging Face...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }

                            if (uiState.hfSearchResults.isNotEmpty()) {
                                val displayedRepos = if (quantFilter == "ALL") {
                                    uiState.hfSearchResults
                                } else {
                                    uiState.hfSearchResults.filter { repo ->
                                        repo.ggufFiles.isEmpty() || repo.ggufFiles.any { matchesQuantLevel(it.quantization, quantFilter) }
                                    }
                                }
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    "${displayedRepos.size} of ${uiState.hfSearchResults.size} GGUF repos${if (quantFilter != "ALL") " matching $quantFilter" else ""}:",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                if (displayedRepos.isEmpty()) {
                                    Text(
                                        "No search results contain $quantFilter. Tap 'All Quants' to see all available quantizations.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                } else {
                                    displayedRepos.forEach { repo ->
                                        HfRepoRichCard(
                                            repo = repo,
                                            isExpanded = uiState.selectedHfRepoId == repo.repoId,
                                            quantFilter = quantFilter,
                                            hasHfToken = viewModel.hasHfToken(),
                                            hardware = hardware,
                                            resourceProfile = resourceProfile,
                                            colibri = colibri,
                                            targetAvailRamMb = targetAvailRamMb,
                                            onToggleExpand = { viewModel.inspectHuggingFaceRepo(repo.repoId) },
                                            onDownloadFile = { opt ->
                                                ensureNotificationThen { viewModel.startHuggingFaceDownload(opt, repo.license) }
                                            },
                                            onOpenProviders = { selectedTab = 2 },
                                        )
                                        Spacer(modifier = Modifier.height(10.dp))
                                    }
                                }
                            }
                        }
                    }

                    // 3. Recommended Models Matched to THIS Phone
                    item {
                        SectionHeader(
                            title = if (evaluateForLaptop) "Recommended for Laptop Bridge" else "Best Models For Your Phone",
                            subtitle = "Ranked by speed, efficiency & live RAM fit (includes open & uncensored weights)"
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val chips = listOf(
                                "ALL" to "All (${curatedModels.size})",
                                "BEST" to "Best & Fast",
                                "UNCENSORED" to "Uncensored / Open",
                                "CODING" to "Coding",
                                "REASONING" to "Reasoning",
                                "FAST" to "Ultra Fast",
                            )
                            items(chips) { (key, label) ->
                                FilterChip(
                                    selected = curatedFilter == key,
                                    onClick = { curatedFilter = key },
                                    label = { Text(label) },
                                )
                            }
                        }
                    }

                    if (filteredCurated.isEmpty()) {
                        item {
                            PrecisionCard {
                                Text(
                                    "No curated models match filter ($curatedFilter / $quantFilter). Tap 'All Quants' to view all recommended weights.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        items(filteredCurated, key = { it.id }) { curated ->
                            CuratedDeviceModelCard(
                                model = curated,
                                onDownload = { ensureNotificationThen { viewModel.startCuratedDownload(curated) } },
                                onInspectRepo = {
                                    hfQuery = curated.repoId
                                    viewModel.searchHuggingFace(curated.repoId)
                                }
                            )
                        }
                    }

                    // 4. Local GGUF Registry & SAF Import
                    if (localModels.isNotEmpty()) {
                        item { SectionHeader(title = "Installed Local GGUF Models", subtitle = "${localModels.size} verified files") }
                        items(localModels, key = { it.id }) { local ->
                            val fit = remember(local.fileSizeBytes, hardware, resourceProfile, colibri) {
                                DeviceModelAdvisor.assessModelFile(
                                    fileSizeBytes = local.fileSizeBytes,
                                    contextTokens = local.contextLength.coerceAtMost(resourceProfile.maxContextTokens),
                                    hw = hardware,
                                    profile = resourceProfile,
                                    colibri = colibri,
                                )
                            }
                            PrecisionCard {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(local.displayName, style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            "${local.architecture} · ${local.quantization} · ctx ${local.contextLength} · ${formatBytes(local.fileSizeBytes)}",
                                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            "Colibri RAM: ~${formatMbToGb(fit.colibriRamMb)} (saves ${fit.ramSavedMb} MB) · ${fit.estimatedSpeedLabel}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                    DeviceFitPill(tier = fit.tier)
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (local.loadStatus == "LOADED") {
                                        OutlinedButton(onClick = { viewModel.unloadLocalModel() }) { Text("Unload") }
                                    } else {
                                        FilledTonalButton(onClick = { viewModel.loadLocalModel(local, resourceProfile) }) {
                                            Text("Load & Verify RAM")
                                        }
                                    }
                                    IconButton(onClick = { viewModel.deleteLocalModel(local) }) {
                                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete local model")
                                    }
                                }
                            }
                        }
                    }

                    // 5. SAF Import & Direct HTTPS URL
                    item {
                        PrecisionCard {
                            SectionHeader(
                                title = "Import Local .gguf or Direct URL",
                                subtitle = "Internal Storage, Downloads, SD Card & USB OTG via SAF"
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = runtimeStatus.statusDetail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Button(
                                onClick = { ggufPicker.launch(arrayOf("*/*")) },
                                enabled = !uiState.isImportingGguf,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("import_gguf_saf_btn"),
                            ) {
                                if (uiState.isImportingGguf) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                } else {
                                    Icon(Icons.Outlined.FolderOpen, contentDescription = null)
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Select .gguf File from Device (SAF)")
                            }

                            uiState.lastBudgetEstimate?.let { budget ->
                                Spacer(modifier = Modifier.height(10.dp))
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Text(
                                            text = "Colibri Safe Memory Budget (${resourceProfile.displayName}):",
                                            style = MaterialTheme.typography.labelLarge,
                                        )
                                        Text(
                                            text = "Weights ${budget.weightsMb} + KV ${budget.kvCacheMb} + Runtime ${budget.runtimeOverheadMb} + Buffers ${budget.workingBuffersMb} + Headroom ${budget.systemHeadroomMb} = ${budget.totalRequiredMb} MB (saved ${budget.colibriSavingsMb} MB) vs ${budget.availableRamMb} MB free",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (budget.fitsSafely) EmeraldOnline else CoralError,
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = directUrl,
                                    onValueChange = { directUrl = it },
                                    placeholder = { Text("Direct HTTPS .gguf URL...") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .weight(1f)
                                        .bringIntoViewOnFocus(),
                                )
                                OutlinedButton(
                                    onClick = {
                                        val targetUrl = directUrl
                                        ensureNotificationThen { viewModel.startDirectUrlDownload(targetUrl) }
                                        directUrl = ""
                                    },
                                    enabled = directUrl.startsWith("https://"),
                                ) {
                                    Text("Turbo Fetch")
                                }
                            }
                        }
                    }
                }
            }

            1 -> {
                val uncensoredTokens = remember {
                    listOf("dolphin", "hermes", "uncensor", "abliterat", "venice", "mythomax", "noromaid", "midnight", "wizardlm")
                }
                val filtered = remember(catalogModels, catalogFilter, catalogQuery) {
                    catalogModels.filter { m ->
                        val matchesFilter = when (catalogFilter) {
                            "GEMINI" -> m.providerId == "gemini"
                            "OPENROUTER" -> m.providerId == "openrouter"
                            "FREE" -> m.freeStatus == "FREE" || m.freeStatus == "INCLUDED"
                            "UNCENSORED" -> {
                                val text = "${m.modelId} ${m.displayName}".lowercase()
                                uncensoredTokens.any { text.contains(it) }
                            }
                            "VERIFIED" -> m.availability == "VERIFIED"
                            else -> true
                        }
                        val q = catalogQuery.trim()
                        val matchesQuery = q.isEmpty() ||
                            m.displayName.contains(q, ignoreCase = true) ||
                            m.modelId.contains(q, ignoreCase = true) ||
                            m.family.contains(q, ignoreCase = true)
                        matchesFilter && matchesQuery
                    }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 64.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedTextField(
                                value = catalogQuery,
                                onValueChange = { catalogQuery = it },
                                placeholder = { Text("Search cloud models (dolphin, deepseek, gemini, qwen)...") },
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .bringIntoViewOnFocus(),
                                shape = RoundedCornerShape(12.dp),
                            )
                            FilledTonalButton(
                                onClick = { viewModel.refreshCloudCatalog("openrouter") },
                                enabled = !uiState.isRefreshingCatalog,
                                modifier = Modifier.testTag("sync_openrouter_btn"),
                            ) {
                                if (uiState.isRefreshingCatalog) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Sync Live")
                            }
                        }
                    }

                    item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val chips = listOf(
                                "ALL" to "All (${catalogModels.size})",
                                "GEMINI" to "Gemini",
                                "OPENROUTER" to "OpenRouter",
                                "FREE" to "Free / Included",
                                "UNCENSORED" to "Uncensored / Open",
                                "VERIFIED" to "Verified",
                            )
                            items(chips) { (key, label) ->
                                FilterChip(
                                    selected = catalogFilter == key,
                                    onClick = { catalogFilter = key },
                                    label = { Text(label) },
                                )
                            }
                        }
                    }

                    if (filtered.isEmpty()) {
                        item {
                            PrecisionCard {
                                Text(
                                    text = if (catalogFilter == "UNCENSORED") {
                                        "Tap 'Sync Live' above to pull all live OpenRouter models (including Dolphin, Hermes, Venice & open-weight models) with zero filtering."
                                    } else {
                                        "No cloud models match your current filter."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    items(filtered.take(80), key = { it.id }) { model ->
                        CatalogModelCard(
                            model = model,
                            isValidating = uiState.validatingModelId == model.id,
                            onValidate = { viewModel.validateModelLive(model) },
                            onUse = { onUseModelInChat(model.providerId, model.modelId) }
                        )
                    }
                }
            }

            2 -> ProvidersVaultTab(viewModel = viewModel)
        }
    }
}

private fun matchesQuantLevel(quantization: String, filter: String): Boolean {
    if (filter == "ALL") return true
    val q = quantization.uppercase()
    val f = filter.uppercase()
    return q == f || q.startsWith(f.substringBefore("_") + "_") && f.startsWith("Q2") || q.contains(f)
}

@Composable
private fun HfRepoRichCard(
    repo: HfGgufRepoSummary,
    isExpanded: Boolean,
    quantFilter: String,
    hasHfToken: Boolean,
    hardware: DeviceHardwareProfile,
    resourceProfile: ResourceProfile,
    colibri: ColibriOptimizationConfig,
    targetAvailRamMb: Long?,
    onToggleExpand: () -> Unit,
    onDownloadFile: (HfGgufFileOption) -> Unit,
    onOpenProviders: () -> Unit,
) {
    val visibleFiles = remember(repo.ggufFiles, quantFilter) {
        if (quantFilter == "ALL") repo.ggufFiles else repo.ggufFiles.filter { matchesQuantLevel(it.quantization, quantFilter) }
    }

    // Pick best balanced quant (prefer active filter match, then Q4_K_M, IQ4_XS, Q4_K_S, Q4_0, Q5_K_M, Q3_K_M)
    val bestVariant = remember(visibleFiles, repo.ggufFiles) {
        val pool = if (visibleFiles.isNotEmpty()) visibleFiles else repo.ggufFiles
        val preferredOrder = listOf("Q4_K_M", "IQ4_XS", "Q4_K_S", "Q4_0", "Q5_K_M", "Q3_K_M")
        preferredOrder.firstNotNullOfOrNull { q ->
            pool.firstOrNull { it.quantization.equals(q, ignoreCase = true) && it.sizeBytes > 0L }
        } ?: pool.firstOrNull { it.sizeBytes > 0L } ?: pool.firstOrNull()
    }

    val bestFit = remember(bestVariant, hardware, resourceProfile, colibri, targetAvailRamMb) {
        bestVariant?.takeIf { it.sizeBytes > 0L }?.let { opt ->
            DeviceModelAdvisor.assessModelFile(
                fileSizeBytes = opt.sizeBytes,
                contextTokens = resourceProfile.maxContextTokens,
                hw = hardware,
                profile = resourceProfile,
                colibri = colibri,
                overrideAvailableRamMb = targetAvailRamMb,
            )
        }
    }

    PrecisionCard(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = repo.repoId,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    StatusPill(
                        text = repo.parameterLabel,
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    if (repo.gated && !hasHfToken) {
                        StatusPill(
                            text = "Gated · Needs Token",
                            containerColor = CoralDarkBg,
                            contentColor = CoralError,
                            icon = Icons.Outlined.Key,
                        )
                    } else if (!repo.gated) {
                        StatusPill(
                            text = "Open · 1-Tap",
                            containerColor = EmeraldDarkBg,
                            contentColor = EmeraldOnline,
                        )
                    }
                    if (repo.isUncensored) {
                        StatusPill(
                            text = "Uncensored",
                            containerColor = AmberDarkBg,
                            contentColor = AmberWarn,
                            icon = Icons.Outlined.LockOpen,
                        )
                    }
                    if (bestFit != null) {
                        DeviceFitPill(tier = bestFit.tier)
                    }
                }
                val repoTags = remember(repo.repoId, repo.tags, repo.isUncensored) {
                    ModelPurposeHelper.tagsForHfRepo(repo)
                }
                Spacer(modifier = Modifier.height(6.dp))
                UseCaseTagRow(tags = repoTags)
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Exact Size Range + Metadata
        val sizeSummary = when {
            repo.minSizeBytes > 0L && repo.maxSizeBytes > repo.minSizeBytes ->
                "Size Range: ${formatBytes(repo.minSizeBytes)} – ${formatBytes(repo.maxSizeBytes)} (${repo.ggufFiles.size} GGUF files)"
            repo.minSizeBytes > 0L ->
                "File Size: ${formatBytes(repo.minSizeBytes)} (${repo.ggufFiles.size} GGUF file)"
            else ->
                "Tap Inspect to fetch exact file sizes"
        }
        Text(
            text = sizeSummary,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = "License: ${repo.license} · ${repo.downloads} downloads · ${repo.likes} likes${if (repo.gated) " · GATED" else ""}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (bestVariant != null && bestFit != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Recommended Quant: ${bestVariant.quantization} · ${formatBytes(bestVariant.sizeBytes)} · ${bestFit.estimatedSpeedLabel}",
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "RAM: Standard ~${formatMbToGb(bestFit.standardRamMb)} → Colibri ~${formatMbToGb(bestFit.colibriRamMb)} (saves ${bestFit.ramSavedMb} MB)",
                        style = MaterialTheme.typography.labelSmall,
                        color = EmeraldOnline,
                    )
                    Text(
                        text = bestFit.summaryReason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (repo.gated && !hasHfToken) {
                FilledTonalButton(
                    onClick = onOpenProviders,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Outlined.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Add HF Token")
                }
            } else if (bestVariant != null) {
                FilledTonalButton(
                    onClick = { onDownloadFile(bestVariant) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Download ${bestVariant.quantization}")
                }
            }
            OutlinedButton(
                onClick = onToggleExpand,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Icon(
                    if (isExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(if (isExpanded) "Hide Sizes" else "All Quants (${repo.ggufFiles.size})")
            }
        }

        if (isExpanded && visibleFiles.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(8.dp))
            visibleFiles.forEach { fileOpt ->
                val optFit = if (fileOpt.sizeBytes > 0L) {
                    DeviceModelAdvisor.assessModelFile(
                        fileSizeBytes = fileOpt.sizeBytes,
                        contextTokens = resourceProfile.maxContextTokens,
                        hw = hardware,
                        profile = resourceProfile,
                        colibri = colibri,
                        overrideAvailableRamMb = targetAvailRamMb,
                    )
                } else null

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${fileOpt.quantization} · ${formatBytes(fileOpt.sizeBytes)}",
                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = fileOpt.fileName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (optFit != null) {
                            Text(
                                text = "${optFit.tier.shortBadge} · Colibri RAM ~${formatMbToGb(optFit.colibriRamMb)} · ${optFit.estimatedSpeedLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = when (optFit.tier) {
                                    DeviceFitTier.BEST_FAST -> EmeraldOnline
                                    DeviceFitTier.COMPATIBLE -> MaterialTheme.colorScheme.primary
                                    DeviceFitTier.COLIBRI_NEEDED -> IndigoThinking
                                    DeviceFitTier.TOO_LARGE -> CoralError
                                },
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    FilledTonalButton(
                        onClick = { onDownloadFile(fileOpt) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Icon(Icons.Outlined.CloudDownload, contentDescription = "Download ${fileOpt.quantization}", modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun CuratedDeviceModelCard(
    model: CuratedDeviceModel,
    onDownload: () -> Unit,
    onInspectRepo: () -> Unit,
) {
    PrecisionCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(model.displayName, style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "${model.parameterLabel} · ${model.quantization} · ${formatBytes(model.approxSizeBytes)} · ${model.assessment.estimatedSpeedLabel}",
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            DeviceFitPill(tier = model.assessment.tier)
        }

        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StatusPill(
                text = model.category,
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                contentColor = MaterialTheme.colorScheme.onSurface,
            )
            if (model.isUncensored) {
                StatusPill(
                    text = "Uncensored / Open",
                    containerColor = AmberDarkBg,
                    contentColor = AmberWarn,
                    icon = Icons.Outlined.LockOpen,
                )
            }
            StatusPill(
                text = "Colibri ~${formatMbToGb(model.assessment.colibriRamMb)}",
                containerColor = IndigoDarkBg,
                contentColor = IndigoThinking,
            )
        }

        Spacer(modifier = Modifier.height(6.dp))
        UseCaseTagRow(tags = model.useCaseTags)
        Spacer(modifier = Modifier.height(6.dp))
        Text(model.highlights, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "${model.assessment.summaryReason} (Standard RAM ~${formatMbToGb(model.assessment.standardRamMb)} → saves ${model.assessment.ramSavedMb} MB)",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(modifier = Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onDownload,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Download (${formatBytes(model.approxSizeBytes)})")
            }
            OutlinedButton(
                onClick = onInspectRepo,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Icon(Icons.Outlined.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Other Quants")
            }
        }
    }
}

@Composable
fun ColibriInlineEditor(
    config: ColibriOptimizationConfig,
    onUpdate: (ColibriOptimizationConfig) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "KV Cache Quantization (reduces RAM for larger models & long context):",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(KvCacheQuant.entries) { q ->
                FilterChip(
                    selected = config.kvCacheQuant == q,
                    onClick = { onUpdate(config.copy(kvCacheQuant = q)) },
                    label = { Text(q.displayName) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = IndigoDarkBg,
                        selectedLabelColor = IndigoThinking,
                    ),
                )
            }
        }
        ColibriSwitchRow(
            title = "Memory Mapping (mmap)",
            subtitle = "Stream weights from flash page cache instead of pinning 100% in RAM",
            checked = config.mmapEnabled,
            onCheckedChange = { onUpdate(config.copy(mmapEnabled = it)) },
        )
        ColibriSwitchRow(
            title = "Flash Attention",
            subtitle = "Cuts activation buffer RAM by ~40% on long prompts",
            checked = config.flashAttentionEnabled,
            onCheckedChange = { onUpdate(config.copy(flashAttentionEnabled = it)) },
        )
        ColibriSwitchRow(
            title = "Adaptive Layer / Vulkan Offload",
            subtitle = "Split heavy layers across CPU + Vulkan GPU & storage budget",
            checked = config.layerOffloadEnabled,
            onCheckedChange = { onUpdate(config.copy(layerOffloadEnabled = it)) },
        )
        ColibriSwitchRow(
            title = "Speculative Decoding (Draft + Target)",
            subtitle = "Pair a tiny draft model (0.5B–1.5B) to speed up 7B–12B generation",
            checked = config.speculativeDecodingEnabled,
            onCheckedChange = { onUpdate(config.copy(speculativeDecodingEnabled = it)) },
        )
        ColibriSwitchRow(
            title = "Automatic Context Compression",
            subtitle = "Token-budget & compress long chat history for mobile efficiency",
            checked = config.contextCompressionEnabled,
            onCheckedChange = { onUpdate(config.copy(contextCompressionEnabled = it)) },
        )
    }
}

@Composable
private fun ColibriSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun CatalogModelCard(
    model: CatalogModelEntity,
    isValidating: Boolean,
    onValidate: () -> Unit,
    onUse: () -> Unit,
) {
    PrecisionCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(model.displayName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${model.providerId} · ${model.modelId}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            StatusPill(
                text = model.availability,
                containerColor = when (model.availability) {
                    "VERIFIED" -> EmeraldDarkBg
                    "UNAVAILABLE" -> CoralDarkBg
                    else -> MaterialTheme.colorScheme.surfaceContainer
                },
                contentColor = when (model.availability) {
                    "VERIFIED" -> EmeraldOnline
                    "UNAVAILABLE" -> CoralError
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                icon = if (model.availability == "VERIFIED") Icons.Outlined.CheckCircle else null,
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StatusPill(
                text = model.freeStatus,
                containerColor = if (model.freeStatus == "FREE" || model.freeStatus == "INCLUDED") EmeraldDarkBg else MaterialTheme.colorScheme.surfaceContainer,
                contentColor = if (model.freeStatus == "FREE" || model.freeStatus == "INCLUDED") EmeraldOnline else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            StatusPill(
                text = "ctx ${model.contextLength / 1024}k",
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                contentColor = MaterialTheme.colorScheme.onSurface,
            )
            StatusPill(
                text = "L${model.verificationLevel}",
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            if (model.supportsThinking) {
                StatusPill(
                    text = "Thinking",
                    containerColor = IndigoDarkBg,
                    contentColor = IndigoThinking,
                )
            }
        }

        val modelTags = remember(model.id, model.displayName, model.inputModalities, model.toolCalling) {
            ModelPurposeHelper.tagsForCatalogModel(model)
        }
        Spacer(modifier = Modifier.height(6.dp))
        UseCaseTagRow(tags = modelTags)
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "${model.pricingSummary} · Inputs: ${model.inputModalities} · Tools: ${model.toolCalling}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(modifier = Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = onUse) {
                Text("Use in Chat")
            }
            OutlinedButton(onClick = onValidate, enabled = !isValidating) {
                if (isValidating) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Validating...")
                } else {
                    Text("Validate Live")
                }
            }
        }
    }
}

@Composable
private fun ProvidersVaultTab(viewModel: ModelHubViewModel) {
    var hfToken by remember { mutableStateOf("") }
    var openRouterKey by remember { mutableStateOf("") }
    var kimiKey by remember { mutableStateOf("") }
    var customUrl by remember { mutableStateOf("https://api.openai.com/v1") }
    var customKey by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 64.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            PrecisionCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.VerifiedUser, contentDescription = null, tint = EmeraldOnline)
                    Text("Google Gemini (Firebase AI Logic)", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "Authenticated via Firebase App Check attestation without client API keys. Supports Gemini 4 Hydrogen, Gemini 3.8 Flash, and Gemini 3.5 Flash-Lite with adaptive query-weight routing.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            PrecisionCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column {
                        Text("Hugging Face Access Token (Optional)", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Public open GGUF repos work with 0 login. Add a free hf_... token only for gated Meta/Gemma repos.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "Android Keystore Vault: ${viewModel.getMaskedKey(SecureKeyVault.KEY_HUGGINGFACE_TOKEN)}",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = hfToken,
                    onValueChange = { hfToken = it },
                    label = { Text("Paste hf_... Read Token (leave blank to clear)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewOnFocus()
                        .testTag("hf_token_input"),
                )
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = {
                        viewModel.saveHuggingFaceToken(hfToken)
                        hfToken = ""
                    },
                    modifier = Modifier.testTag("save_hf_token_btn"),
                ) {
                    Text("Encrypt & Save HF Token")
                }
            }
        }

        item {
            ProviderKeyCard(
                title = "OpenRouter API (Unfiltered Catalog)",
                endpoint = "https://openrouter.ai/api/v1",
                maskedValue = viewModel.getMaskedKey(SecureKeyVault.KEY_OPENROUTER_API),
                keyInput = openRouterKey,
                onKeyChange = { openRouterKey = it },
                onSave = {
                    viewModel.saveProviderKey("openrouter", SecureKeyVault.KEY_OPENROUTER_API, openRouterKey)
                    openRouterKey = ""
                },
                onSync = { viewModel.refreshCloudCatalog("openrouter") },
            )
        }

        item {
            ProviderKeyCard(
                title = "Moonshot AI / Kimi API",
                endpoint = "https://api.moonshot.ai/v1",
                maskedValue = viewModel.getMaskedKey(SecureKeyVault.KEY_KIMI_API),
                keyInput = kimiKey,
                onKeyChange = { kimiKey = it },
                onSave = {
                    viewModel.saveProviderKey("kimi", SecureKeyVault.KEY_KIMI_API, kimiKey)
                    kimiKey = ""
                },
                onSync = { viewModel.refreshCloudCatalog("kimi") },
            )
        }

        item {
            PrecisionCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Custom OpenAI-Compatible Endpoint (Ollama / LM Studio / vLLM)", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    "Stored Key (Android Keystore AES-256-GCM): ${viewModel.getMaskedKey(SecureKeyVault.KEY_CUSTOM_OPENAI_API)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = customUrl,
                    onValueChange = { customUrl = it },
                    label = { Text("Base URL") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewOnFocus(),
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = customKey,
                    onValueChange = { customKey = it },
                    label = { Text("Bearer API Key") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewOnFocus(),
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            viewModel.saveProviderKey("custom_openai", SecureKeyVault.KEY_CUSTOM_OPENAI_API, customKey, customUrl)
                            customKey = ""
                        }
                    ) { Text("Encrypt & Save") }
                    OutlinedButton(onClick = { viewModel.refreshCloudCatalog("custom_openai") }) { Text("Discover Models") }
                }
            }
        }
    }
}

@Composable
private fun ProviderKeyCard(
    title: String,
    endpoint: String,
    maskedValue: String,
    keyInput: String,
    onKeyChange: (String) -> Unit,
    onSave: () -> Unit,
    onSync: () -> Unit,
) {
    PrecisionCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(endpoint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            "Android Keystore Vault: $maskedValue",
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = keyInput,
            onValueChange = onKeyChange,
            label = { Text("Enter or rotate API key (blank to clear)") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .bringIntoViewOnFocus(),
        )
        Spacer(modifier = Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onSave) { Text("Encrypt & Save") }
            OutlinedButton(onClick = onSync) { Text("Sync Catalog") }
        }
    }
}
