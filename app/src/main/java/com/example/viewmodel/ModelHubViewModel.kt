package com.example.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.AppContainer
import com.example.data.local.CatalogModelEntity
import com.example.data.local.LocalModelEntity
import com.example.data.local.UserSettings
import com.example.hardware.ColibriOptimizationConfig
import com.example.hardware.CuratedDeviceModel
import com.example.hardware.DeviceHardwareProfile
import com.example.hardware.MemoryBudgetEstimate
import com.example.hardware.ResourceProfile
import com.example.runtime.GgufInspectionResult
import com.example.runtime.HfGgufFileOption
import com.example.runtime.HfGgufRepoSummary
import com.example.security.SecureKeyVault
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

data class ModelHubUiState(
    val isRefreshingCatalog: Boolean = false,
    val validatingModelId: String? = null,
    val isSearchingHf: Boolean = false,
    val hfSearchResults: List<HfGgufRepoSummary> = emptyList(),
    val selectedHfRepoId: String? = null,
    val hfRepoFiles: List<HfGgufFileOption> = emptyList(),
    val isLoadingRepoFiles: Boolean = false,
    val isImportingGguf: Boolean = false,
    val lastInspection: GgufInspectionResult? = null,
    val lastBudgetEstimate: MemoryBudgetEstimate? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

class ModelHubViewModel(application: Application) : AndroidViewModel(application) {

    private val container = AppContainer.getInstance(application)
    private val dao = container.dao
    private val keyVault = container.keyVault
    private val openAiClient = container.openAiClient
    private val gemini = container.geminiAiService
    private val downloadManager = container.downloadManager
    private val runtime = container.localRuntime
    private val hwProfiler = container.hardwareProfiler

    val settings: StateFlow<UserSettings> = container.preferences.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserSettings())

    private val _hardwareProfile = MutableStateFlow(hwProfiler.collectProfile())
    val hardwareProfile: StateFlow<DeviceHardwareProfile> = _hardwareProfile.asStateFlow()

    val providers = dao.observeProviders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val catalogModels = dao.observeCatalogModels()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val localModels = dao.observeLocalModels()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val downloads = dao.observeDownloads()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val activeTelemetry = downloadManager.telemetry
    val runtimeStatus = runtime.statusFlow

    private val _uiState = MutableStateFlow(ModelHubUiState())
    val uiState: StateFlow<ModelHubUiState> = _uiState.asStateFlow()

    fun refreshHardware() {
        _hardwareProfile.value = hwProfiler.collectProfile()
    }

    fun updateColibriConfig(config: ColibriOptimizationConfig) {
        viewModelScope.launch {
            container.preferences.updateColibriConfig(config)
        }
    }

    fun clearBanner() {
        _uiState.value = _uiState.value.copy(statusMessage = null, errorMessage = null)
    }

    fun getMaskedKey(alias: String): String = keyVault.getMaskedSecret(alias)
    fun hasKey(alias: String): Boolean = keyVault.hasSecret(alias)
    fun hasHfToken(): Boolean = keyVault.hasSecret(SecureKeyVault.KEY_HUGGINGFACE_TOKEN)

    fun saveHuggingFaceToken(rawToken: String) {
        viewModelScope.launch {
            runCatching {
                val cleaned = rawToken.trim().removePrefix("Bearer ").removePrefix("bearer ").trim()
                keyVault.saveSecret(SecureKeyVault.KEY_HUGGINGFACE_TOKEN, cleaned)
                _uiState.value = _uiState.value.copy(
                    statusMessage = if (cleaned.isBlank()) {
                        "Hugging Face token cleared (public open GGUFs still download without a token)."
                    } else {
                        "Hugging Face token encrypted & saved in Android Keystore. Gated repositories are now unlocked."
                    },
                    errorMessage = null,
                )
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    errorMessage = "Could not save Hugging Face token: ${err.localizedMessage}"
                )
            }
        }
    }

    fun saveProviderKey(providerId: String, alias: String, rawKey: String, customUrl: String? = null) {
        viewModelScope.launch {
            runCatching {
                keyVault.saveSecret(alias, rawKey.trim())
                if (providerId == "custom_openai" && !customUrl.isNullOrBlank()) {
                    container.preferences.setCustomOpenAiBaseUrl(customUrl)
                }
                val existing = dao.getProviderById(providerId)
                if (existing != null) {
                    dao.upsertProvider(
                        existing.copy(
                            baseUrl = customUrl?.trim()?.trimEnd('/')?.takeIf { it.isNotBlank() } ?: existing.baseUrl,
                            connectionState = if (rawKey.isBlank()) "UNVERIFIED" else "AVAILABLE",
                            updatedAt = System.currentTimeMillis(),
                            lastError = null,
                        )
                    )
                }
                _uiState.value = _uiState.value.copy(
                    statusMessage = if (rawKey.isBlank()) "API key removed from Android Keystore." else "API key encrypted & saved in Android Keystore.",
                    errorMessage = null
                )
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(errorMessage = "Keystore save failed: ${err.localizedMessage}")
            }
        }
    }

    /**
     * Live discovery from OpenRouter (`GET /api/v1/models`) and configured Kimi / Custom OpenAI endpoints.
     */
    fun refreshCloudCatalog(providerFilter: String = "openrouter") {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isRefreshingCatalog = true, errorMessage = null, statusMessage = null)
            when (providerFilter) {
                "openrouter" -> {
                    val key = keyVault.readSecret(SecureKeyVault.KEY_OPENROUTER_API)
                    openAiClient.fetchOpenRouterCatalog(key).fold(
                        onSuccess = { models ->
                            dao.deleteModelsByProvider("openrouter")
                            dao.upsertCatalogModels(models)
                            dao.getProviderById("openrouter")?.let { p ->
                                dao.upsertProvider(
                                    p.copy(
                                        connectionState = "VERIFIED",
                                        lastValidatedAt = System.currentTimeMillis(),
                                        lastError = null
                                    )
                                )
                            }
                            val freeCount = models.count { it.freeStatus == "FREE" }
                            _uiState.value = _uiState.value.copy(
                                isRefreshingCatalog = false,
                                statusMessage = "Synced ${models.size} live OpenRouter models ($freeCount metadata-verified free)."
                            )
                        },
                        onFailure = { err ->
                            dao.getProviderById("openrouter")?.let { p ->
                                dao.upsertProvider(p.copy(connectionState = "DEGRADED", lastError = err.localizedMessage))
                            }
                            _uiState.value = _uiState.value.copy(
                                isRefreshingCatalog = false,
                                errorMessage = "OpenRouter discovery failed: ${err.localizedMessage}"
                            )
                        }
                    )
                }
                "kimi" -> {
                    val key = keyVault.readSecret(SecureKeyVault.KEY_KIMI_API).orEmpty()
                    val provider = dao.getProviderById("kimi")
                    val baseUrl = provider?.baseUrl ?: "https://api.moonshot.ai/v1"
                    openAiClient.fetchOpenAiCompatibleModels("kimi", baseUrl, key).fold(
                        onSuccess = { models ->
                            dao.deleteModelsByProvider("kimi")
                            dao.upsertCatalogModels(models)
                            provider?.let {
                                dao.upsertProvider(it.copy(connectionState = "VERIFIED", lastValidatedAt = System.currentTimeMillis(), lastError = null))
                            }
                            _uiState.value = _uiState.value.copy(
                                isRefreshingCatalog = false,
                                statusMessage = "Discovered ${models.size} live Kimi models from $baseUrl."
                            )
                        },
                        onFailure = { err ->
                            provider?.let {
                                dao.upsertProvider(it.copy(connectionState = "UNAVAILABLE", lastError = err.localizedMessage))
                            }
                            _uiState.value = _uiState.value.copy(
                                isRefreshingCatalog = false,
                                errorMessage = "Kimi discovery failed: ${err.localizedMessage}"
                            )
                        }
                    )
                }
                "custom_openai" -> {
                    val key = keyVault.readSecret(SecureKeyVault.KEY_CUSTOM_OPENAI_API).orEmpty()
                    val provider = dao.getProviderById("custom_openai")
                    val baseUrl = provider?.baseUrl ?: "https://api.openai.com/v1"
                    openAiClient.fetchOpenAiCompatibleModels("custom_openai", baseUrl, key).fold(
                        onSuccess = { models ->
                            dao.deleteModelsByProvider("custom_openai")
                            dao.upsertCatalogModels(models)
                            provider?.let {
                                dao.upsertProvider(it.copy(connectionState = "VERIFIED", lastValidatedAt = System.currentTimeMillis(), lastError = null))
                            }
                            _uiState.value = _uiState.value.copy(
                                isRefreshingCatalog = false,
                                statusMessage = "Discovered ${models.size} models from custom endpoint."
                            )
                        },
                        onFailure = { err ->
                            _uiState.value = _uiState.value.copy(
                                isRefreshingCatalog = false,
                                errorMessage = "Custom endpoint sync failed: ${err.localizedMessage}"
                            )
                        }
                    )
                }
            }
        }
    }

    /**
     * Level-4 live inference validation for any selected catalog model.
     */
    fun validateModelLive(model: CatalogModelEntity) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(validatingModelId = model.id, errorMessage = null, statusMessage = null)
            dao.upsertCatalogModel(model.copy(availability = "VALIDATING"))

            val result = when (model.providerId) {
                "gemini" -> gemini.validateModelLive(model.modelId)
                "openrouter" -> openAiClient.validateModelLive(
                    "https://openrouter.ai/api/v1",
                    keyVault.readSecret(SecureKeyVault.KEY_OPENROUTER_API).orEmpty(),
                    model.modelId
                )
                "kimi" -> {
                    val url = dao.getProviderById("kimi")?.baseUrl ?: "https://api.moonshot.ai/v1"
                    openAiClient.validateModelLive(url, keyVault.readSecret(SecureKeyVault.KEY_KIMI_API).orEmpty(), model.modelId)
                }
                else -> {
                    val url = dao.getProviderById("custom_openai")?.baseUrl ?: "https://api.openai.com/v1"
                    openAiClient.validateModelLive(url, keyVault.readSecret(SecureKeyVault.KEY_CUSTOM_OPENAI_API).orEmpty(), model.modelId)
                }
            }

            result.fold(
                onSuccess = { latencyMs ->
                    dao.upsertCatalogModel(
                        model.copy(
                            availability = "VERIFIED",
                            verificationLevel = 4,
                            verifiedAt = System.currentTimeMillis(),
                        )
                    )
                    _uiState.value = _uiState.value.copy(
                        validatingModelId = null,
                        statusMessage = "Level-4 Verified: ${model.displayName} responded in ${latencyMs}ms."
                    )
                },
                onFailure = { err ->
                    dao.upsertCatalogModel(
                        model.copy(
                            availability = "UNAVAILABLE",
                            verificationLevel = 1,
                        )
                    )
                    _uiState.value = _uiState.value.copy(
                        validatingModelId = null,
                        errorMessage = "Validation failed for ${model.displayName}: ${err.localizedMessage}"
                    )
                }
            )
        }
    }

    // ---- SAF GGUF Import & Inspection ----

    fun importLocalGgufUri(uri: Uri, resourceProfile: ResourceProfile) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isImportingGguf = true, errorMessage = null, statusMessage = null)
            val ctx = getApplication<Application>()
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val inspection = runtime.inspectUri(ctx, uri)
            if (!inspection.isValidGguf) {
                _uiState.value = _uiState.value.copy(
                    isImportingGguf = false,
                    lastInspection = inspection,
                    errorMessage = inspection.errorMessage ?: "Invalid GGUF file."
                )
                return@launch
            }

            val colibri = settings.value.colibri
            val budget = hwProfiler.estimateMemoryBudget(
                modelFileBytes = inspection.fileSizeBytes,
                contextTokens = inspection.contextLength.coerceAtMost(resourceProfile.maxContextTokens),
                profile = resourceProfile,
                colibri = colibri,
            )

            dao.upsertLocalModel(
                LocalModelEntity(
                    id = UUID.randomUUID().toString(),
                    modelId = inspection.modelName.lowercase().replace(Regex("[^a-z0-9._-]"), "-"),
                    displayName = inspection.modelName,
                    architecture = inspection.architecture,
                    quantization = inspection.quantization,
                    contextLength = inspection.contextLength,
                    fileUri = uri.toString(),
                    internalPath = uri.toString(),
                    fileSizeBytes = inspection.fileSizeBytes,
                    checksumSha256 = inspection.sha256Checksum,
                    runtimeId = "llama.cpp",
                    loadStatus = if (budget.fitsSafely) "READY" else "INCOMPATIBLE",
                    license = inspection.license,
                )
            )

            _uiState.value = _uiState.value.copy(
                isImportingGguf = false,
                lastInspection = inspection,
                lastBudgetEstimate = budget,
                statusMessage = if (budget.fitsSafely) {
                    "Imported ${inspection.modelName} (${inspection.quantization}, GGUF v${inspection.ggufVersion}). Colibri RAM check passed (~${budget.totalRequiredMb} MB / ${budget.availableRamMb} MB free, saved ${budget.colibriSavingsMb} MB)."
                } else {
                    "Imported ${inspection.modelName} (${inspection.quantization}), but estimated RAM (~${budget.totalRequiredMb} MB) exceeds safe free headroom (${budget.availableRamMb} MB)."
                }
            )
        }
    }

    fun loadLocalModel(model: LocalModelEntity, profile: ResourceProfile) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(errorMessage = null, statusMessage = null)
            val result = runtime.loadModel(
                modelId = model.modelId,
                modelName = model.displayName,
                filePathOrUri = model.internalPath,
                fileSizeBytes = model.fileSizeBytes,
                quantization = model.quantization,
                contextTokens = model.contextLength,
                profile = profile,
                colibri = settings.value.colibri,
            )
            result.fold(
                onSuccess = { budget ->
                    dao.clearAllLoadedLocalModels()
                    dao.updateLocalModelStatus(model.id, "LOADED")
                    _uiState.value = _uiState.value.copy(
                        lastBudgetEstimate = budget,
                        statusMessage = "Loaded ${model.displayName} (~${budget.totalRequiredMb} MB budget · Colibri saved ${budget.colibriSavingsMb} MB)."
                    )
                },
                onFailure = { err ->
                    _uiState.value = _uiState.value.copy(errorMessage = err.localizedMessage)
                }
            )
        }
    }

    fun unloadLocalModel() {
        viewModelScope.launch {
            runtime.unloadModel()
            dao.clearAllLoadedLocalModels()
            _uiState.value = _uiState.value.copy(statusMessage = "Local model unloaded from RAM.")
        }
    }

    fun deleteLocalModel(model: LocalModelEntity) {
        viewModelScope.launch {
            if (model.internalPath.startsWith("/")) {
                runCatching { File(model.internalPath).delete() }
            }
            dao.deleteLocalModel(model.id)
            _uiState.value = _uiState.value.copy(statusMessage = "Removed ${model.displayName}.")
        }
    }

    // ---- Hugging Face GGUF Discovery & Resumable Downloads ----

    fun searchHuggingFace(query: String) {
        if (query.isBlank()) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isSearchingHf = true,
                selectedHfRepoId = null,
                hfRepoFiles = emptyList(),
                errorMessage = null
            )
            downloadManager.searchHuggingFaceGguf(query).fold(
                onSuccess = { repos ->
                    _uiState.value = _uiState.value.copy(isSearchingHf = false, hfSearchResults = repos)
                },
                onFailure = { err ->
                    _uiState.value = _uiState.value.copy(
                        isSearchingHf = false,
                        errorMessage = "Hugging Face search failed: ${err.localizedMessage}"
                    )
                }
            )
        }
    }

    fun inspectHuggingFaceRepo(repoId: String) {
        val cached = _uiState.value.hfSearchResults.firstOrNull { it.repoId == repoId }
        if (cached != null && cached.ggufFiles.isNotEmpty()) {
            val toggleOff = _uiState.value.selectedHfRepoId == repoId
            _uiState.value = _uiState.value.copy(
                selectedHfRepoId = if (toggleOff) null else repoId,
                hfRepoFiles = if (toggleOff) emptyList() else cached.ggufFiles,
                isLoadingRepoFiles = false,
            )
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(selectedHfRepoId = repoId, isLoadingRepoFiles = true, errorMessage = null)
            downloadManager.listRepoGgufFiles(repoId).fold(
                onSuccess = { files ->
                    _uiState.value = _uiState.value.copy(isLoadingRepoFiles = false, hfRepoFiles = files)
                },
                onFailure = { err ->
                    _uiState.value = _uiState.value.copy(
                        isLoadingRepoFiles = false,
                        errorMessage = "Could not list GGUF files in $repoId: ${err.localizedMessage}"
                    )
                }
            )
        }
    }

    fun startHuggingFaceDownload(fileOption: HfGgufFileOption, license: String) {
        downloadManager.startOrResumeDownload(
            scope = viewModelScope,
            displayName = fileOption.fileName,
            sourceUrl = fileOption.downloadUrl,
            expectedTotalBytes = fileOption.sizeBytes,
            expectedSha256 = fileOption.expectedSha256,
            license = license,
        )
        _uiState.value = _uiState.value.copy(
            statusMessage = "4× Turbo background download started: ${fileOption.fileName} (${fileOption.quantization}) — track live speed above."
        )
    }

    fun startCuratedDownload(model: CuratedDeviceModel) {
        downloadManager.startOrResumeDownload(
            scope = viewModelScope,
            displayName = model.fileName,
            sourceUrl = model.downloadUrl,
            expectedTotalBytes = model.approxSizeBytes,
            license = model.license,
            autoResolveOpenFallback = true,
        )
        _uiState.value = _uiState.value.copy(
            statusMessage = "4× Turbo background download started: ${model.displayName} (${model.quantization}) — fast resume & notification active."
        )
    }

    fun startDirectUrlDownload(url: String) {
        val clean = url.trim()
        if (!clean.startsWith("https://")) {
            _uiState.value = _uiState.value.copy(errorMessage = "Direct model downloads must use HTTPS.")
            return
        }
        val fileName = clean.substringAfterLast('/').substringBefore('?').ifBlank { "custom-model.gguf" }
        downloadManager.startOrResumeDownload(
            scope = viewModelScope,
            displayName = fileName,
            sourceUrl = clean,
        )
        _uiState.value = _uiState.value.copy(statusMessage = "4× Turbo HTTPS background download started: $fileName")
    }

    fun pauseDownload(download: com.example.data.local.DownloadEntity) {
        downloadManager.pauseDownload(download)
        _uiState.value = _uiState.value.copy(
            statusMessage = "Paused: ${download.displayName} (progress saved for Fast Resume)."
        )
    }

    fun resumeDownload(download: com.example.data.local.DownloadEntity) {
        downloadManager.startOrResumeDownload(
            scope = viewModelScope,
            displayName = download.displayName,
            sourceUrl = download.sourceUrl,
            expectedTotalBytes = download.totalBytes,
            existingDownloadId = download.id,
            autoResolveOpenFallback = true,
        )
        _uiState.value = _uiState.value.copy(
            statusMessage = "Resuming: ${download.displayName}…"
        )
    }

    fun cancelDownload(download: com.example.data.local.DownloadEntity) {
        viewModelScope.launch {
            downloadManager.cancelAndDeleteDownload(download)
            _uiState.value = _uiState.value.copy(
                statusMessage = "Cancelled & removed: ${download.displayName}",
                errorMessage = null,
            )
        }
    }
}
