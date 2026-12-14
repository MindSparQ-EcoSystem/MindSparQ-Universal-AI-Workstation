package com.example.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.agents.DeveloperSkillsCatalog
import com.example.context.ContextEngine
import com.example.core.AppContainer
import com.example.data.local.CatalogModelEntity
import com.example.data.local.ConversationEntity
import com.example.data.local.LocalModelEntity
import com.example.data.local.MemoryItemEntity
import com.example.data.local.MessageEntity
import com.example.data.local.RoutingMode
import com.example.data.local.SkillEntity
import com.example.data.local.UserSettings
import com.example.hardware.DeviceHardwareProfile
import com.example.hardware.ResourceProfile
import com.example.providers.ChatTurn
import com.example.providers.GeminiAiService
import com.example.providers.QueryWeight
import com.example.runtime.RuntimeLoadState
import com.example.security.SecureKeyVault
import com.example.ui.theme.AppThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

private const val TAG = "MindSparqViewModel"

data class ChatGenerationState(
    val isGenerating: Boolean = false,
    val streamingText: String = "",
    val activeModelLabel: String = "",
    val thinkingActive: Boolean = false,
    val lastContextTokensUsed: Int = 0,
    val lastContextMemoryCount: Int = 0,
    val errorMessage: String? = null,
)

data class StudioTaskState(
    val isRunning: Boolean = false,
    val output: String = "",
    val errorMessage: String? = null,
    val activeTaskLabel: String = "",
    val loadedDocumentName: String? = null,
    val loadedDocumentText: String = "",
)

@OptIn(ExperimentalCoroutinesApi::class)
class MindSparqViewModel(application: Application) : AndroidViewModel(application) {

    val container: AppContainer = AppContainer.getInstance(application)
    private val dao = container.dao
    private val prefs = container.preferences
    private val gemini = container.geminiAiService
    private val openAi = container.openAiClient
    private val keyVault = container.keyVault

    val settings: StateFlow<UserSettings> = prefs.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserSettings())

    val conversations: StateFlow<List<ConversationEntity>> = dao.observeConversations()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val catalogModels: StateFlow<List<CatalogModelEntity>> = dao.observeCatalogModels()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val localModels: StateFlow<List<LocalModelEntity>> = dao.observeLocalModels()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val memories: StateFlow<List<MemoryItemEntity>> = dao.observeMemoryItems()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val providers = dao.observeProviders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val downloads = dao.observeDownloads()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val skills: StateFlow<List<SkillEntity>> = dao.observeSkills()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val runtimeStatus = container.localRuntime.statusFlow
    val serverSnapshot = container.localAiServer.snapshot

    private val _hardwareProfile = MutableStateFlow(container.hardwareProfiler.collectProfile())
    val hardwareProfile: StateFlow<DeviceHardwareProfile> = _hardwareProfile.asStateFlow()

    private val _activeConversationId = MutableStateFlow<String?>(null)
    val activeConversationId: StateFlow<String?> = _activeConversationId.asStateFlow()

    val activeMessages: StateFlow<List<MessageEntity>> = _activeConversationId
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else dao.observeMessages(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _selectedProviderId = MutableStateFlow("gemini")
    val selectedProviderId: StateFlow<String> = _selectedProviderId.asStateFlow()

    private val _selectedModelId = MutableStateFlow(GeminiAiService.MODEL_GENERAL_PRIMARY)
    val selectedModelId: StateFlow<String> = _selectedModelId.asStateFlow()

    private val _chatState = MutableStateFlow(ChatGenerationState())
    val chatState: StateFlow<ChatGenerationState> = _chatState.asStateFlow()

    private val _studioState = MutableStateFlow(StudioTaskState())
    val studioState: StateFlow<StudioTaskState> = _studioState.asStateFlow()

    private val _pendingAttachmentName = MutableStateFlow<String?>(null)
    val pendingAttachmentName: StateFlow<String?> = _pendingAttachmentName.asStateFlow()

    private val _pendingAttachmentText = MutableStateFlow<String?>(null)
    private val _pendingImageBitmap = MutableStateFlow<Bitmap?>(null)
    val pendingImageBitmap: StateFlow<Bitmap?> = _pendingImageBitmap.asStateFlow()

    private var activeGenerationJob: Job? = null
    private var activeStudioJob: Job? = null

    fun refreshHardwareProfile() {
        _hardwareProfile.value = container.hardwareProfiler.collectProfile()
    }

    fun selectConversation(conversationId: String?) {
        _activeConversationId.value = conversationId
        _chatState.value = _chatState.value.copy(errorMessage = null)
        if (conversationId != null) {
            viewModelScope.launch {
                val conv = dao.getConversationById(conversationId)
                if (conv != null) {
                    _selectedProviderId.value = conv.providerId
                    _selectedModelId.value = if (conv.modelId == "gemini-4-carbon") {
                        GeminiAiService.MODEL_GENERAL_PRIMARY
                    } else {
                        conv.modelId
                    }
                }
            }
        }
    }

    fun startNewConversation() {
        _activeConversationId.value = null
        clearAttachments()
        _chatState.value = ChatGenerationState()
    }

    fun dismissChatError() {
        _chatState.value = _chatState.value.copy(errorMessage = null)
    }

    fun selectProviderAndModel(providerId: String, modelId: String) {
        _selectedProviderId.value = providerId
        _selectedModelId.value = if (modelId == "gemini-4-carbon") GeminiAiService.MODEL_GENERAL_PRIMARY else modelId
    }

    fun setHighThinking(enabled: Boolean) {
        viewModelScope.launch {
            prefs.setHighThinkingEnabled(enabled)
        }
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch { prefs.setThemeMode(mode) }
    }

    fun setResourceProfile(profile: ResourceProfile) {
        viewModelScope.launch { prefs.setResourceProfile(profile) }
    }

    fun setRoutingMode(mode: RoutingMode) {
        viewModelScope.launch { prefs.setRoutingMode(mode) }
    }

    fun setIncludeMemoryContext(enabled: Boolean) {
        viewModelScope.launch { prefs.setIncludeMemoryContext(enabled) }
    }

    fun updateColibriConfig(config: com.example.hardware.ColibriOptimizationConfig) {
        viewModelScope.launch { prefs.updateColibriConfig(config) }
    }

    fun attachImageUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val ctx = getApplication<Application>()
                ctx.contentResolver.openInputStream(uri)?.use { stream ->
                    val raw = BitmapFactory.decodeStream(stream) ?: return@use
                    val scaled = scaleBitmapSafely(raw, 1280)
                    _pendingImageBitmap.value = scaled
                    _pendingAttachmentName.value = queryDisplayName(uri) ?: "Attached image"
                }
            }.onFailure { err ->
                _chatState.value = _chatState.value.copy(errorMessage = "Could not load image: ${err.localizedMessage}")
            }
        }
    }

    fun attachDocumentUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val ctx = getApplication<Application>()
                val name = queryDisplayName(uri) ?: "document.txt"
                val text = ctx.contentResolver.openInputStream(uri)?.use { stream ->
                    val bytes = stream.readBytes()
                    String(bytes.take(80_000).toByteArray(), Charsets.UTF_8)
                }.orEmpty()
                _pendingAttachmentName.value = name
                _pendingAttachmentText.value = text
            }.onFailure { err ->
                _chatState.value = _chatState.value.copy(errorMessage = "Failed to read attachment: ${err.localizedMessage}")
            }
        }
    }

    fun clearAttachments() {
        _pendingAttachmentName.value = null
        _pendingAttachmentText.value = null
        _pendingImageBitmap.value = null
    }

    fun sendMessage(rawUserInput: String) {
        val trimmed = rawUserInput.trim()
        if (trimmed.isEmpty() || _chatState.value.isGenerating) return

        val currentSettings = settings.value
        val routing = currentSettings.routingMode
        val providerId = _selectedProviderId.value
        val modelId = _selectedModelId.value
        val attachedBitmap = _pendingImageBitmap.value
        val attachedDocName = _pendingAttachmentName.value
        val attachedDocText = _pendingAttachmentText.value

        // Privacy Guard: Never silently send a LOCAL_ONLY request to a cloud provider
        val localLoaded = runtimeStatus.value.state == RuntimeLoadState.LOADED
        if (routing == RoutingMode.LOCAL_ONLY && !localLoaded) {
            _chatState.value = _chatState.value.copy(
                errorMessage = "Local Only privacy guard active: no local GGUF model is loaded in llama.cpp. Load a local model or switch Routing Mode to Hybrid/Cloud."
            )
            return
        }

        val effectiveProvider = when {
            routing == RoutingMode.LOCAL_ONLY -> "local_llama"
            providerId == "local_llama" && !localLoaded && routing == RoutingMode.HYBRID -> "gemini"
            else -> providerId
        }

        val executionMode = when {
            effectiveProvider == "local_llama" -> "LOCAL"
            attachedDocText != null || currentSettings.includeMemoryContext -> "HYBRID"
            else -> "CLOUD"
        }

        val queryWeight = GeminiAiService.classifyQueryWeight(
            prompt = trimmed,
            hasAttachment = attachedBitmap != null || !attachedDocText.isNullOrBlank(),
        )
        val useDeepReasoning = effectiveProvider == "gemini" &&
            currentSettings.highThinkingEnabled &&
            queryWeight == QueryWeight.HEAVY

        val effectiveModel = when {
            effectiveProvider == "local_llama" -> runtimeStatus.value.loadedModelId ?: "local-gguf"
            effectiveProvider == "gemini" && !currentSettings.highThinkingEnabled && queryWeight == QueryWeight.LIGHT && modelId == GeminiAiService.MODEL_GENERAL_PRIMARY ->
                GeminiAiService.MODEL_FAST_FALLBACK
            effectiveProvider == "gemini" && (modelId == "gemini-4-carbon" || !modelId.startsWith("gemini-")) ->
                GeminiAiService.MODEL_GENERAL_PRIMARY
            else -> modelId
        }

        clearAttachments()
        _chatState.value = ChatGenerationState(
            isGenerating = true,
            streamingText = "",
            activeModelLabel = effectiveModel,
            thinkingActive = useDeepReasoning,
            errorMessage = null,
        )

        activeGenerationJob?.cancel()
        activeGenerationJob = viewModelScope.launch {
            val startMs = System.currentTimeMillis()
            try {
                // Ensure conversation exists
                val convId = _activeConversationId.value ?: UUID.randomUUID().toString().also { newId ->
                    val title = trimmed.take(46).let { if (trimmed.length > 46) "$it…" else it }
                    dao.upsertConversation(
                        ConversationEntity(
                            id = newId,
                            title = title,
                            executionMode = executionMode,
                            providerId = effectiveProvider,
                            modelId = effectiveModel,
                        )
                    )
                    _activeConversationId.value = newId
                }

                val previousMessages = dao.getMessagesSnapshot(convId)
                val history = previousMessages.takeLast(16).map { ChatTurn(it.role, it.content) }

                // Assemble Context Engineering block from local Memory items
                val allMem = if (currentSettings.includeMemoryContext) dao.getAllMemoryItemsSnapshot() else emptyList()
                val assembled = ContextEngine.assembleContext(
                    query = trimmed,
                    allMemories = allMem,
                    budgetTokens = currentSettings.resourceProfile.maxContextTokens / 3
                )
                _chatState.value = _chatState.value.copy(
                    lastContextTokensUsed = assembled.estimatedTokens,
                    lastContextMemoryCount = assembled.matchedItems.size,
                )

                val attachmentSummary = when {
                    attachedBitmap != null -> "Image: ${attachedDocName ?: "photo"}"
                    attachedDocText != null -> "Doc: ${attachedDocName ?: "file"} (${attachedDocText.length} chars)"
                    else -> null
                }

                val userMsg = MessageEntity(
                    id = UUID.randomUUID().toString(),
                    conversationId = convId,
                    role = "user",
                    content = trimmed,
                    modelUsed = effectiveModel,
                    executionMode = executionMode,
                    thinkingUsed = useDeepReasoning,
                    attachmentSummary = attachmentSummary,
                    tokenUsage = ContextEngine.estimateTokens(trimmed),
                )
                dao.upsertMessage(userMsg)

                val fullPrompt = if (!attachedDocText.isNullOrBlank()) {
                    "Attached local file ($attachedDocName):\n```\n${attachedDocText.take(24_000)}\n```\n\nUser request:\n$trimmed"
                } else {
                    trimmed
                }

                // Only inject heavy developer skills & RAG when the query actually warrants depth
                val activeSkillsBlock = if (queryWeight != QueryWeight.LIGHT) {
                    DeveloperSkillsCatalog.buildActiveSkillsPrompt(dao.getEnabledSkillsSnapshot())
                } else ""

                val baseSystem = buildString {
                    append("You are MindSparQ AI, a clear, helpful, and concise assistant. ")
                    append("Match your response length and depth to the user's question: reply warmly and briefly to simple greetings or casual messages, and provide thorough structured answers for technical or complex requests.")
                    if (activeSkillsBlock.isNotBlank()) {
                        append("\n\n").append(activeSkillsBlock)
                    }
                    if (queryWeight != QueryWeight.LIGHT && assembled.systemBlock.isNotBlank()) {
                        append("\n\n").append(assembled.systemBlock)
                    }
                }

                val tokenFlow = when (effectiveProvider) {
                    "local_llama" -> container.localRuntime.streamGenerate(fullPrompt, baseSystem)
                    "gemini" -> gemini.streamChat(
                        prompt = fullPrompt,
                        history = history,
                        systemInstruction = baseSystem,
                        requestedModelId = effectiveModel,
                        highThinking = useDeepReasoning,
                        attachedImage = attachedBitmap,
                    )
                    "openrouter" -> {
                        val key = keyVault.readSecret(SecureKeyVault.KEY_OPENROUTER_API).orEmpty()
                        openAi.streamChatCompletion(
                            baseUrl = "https://openrouter.ai/api/v1",
                            apiKey = key,
                            modelId = effectiveModel,
                            history = history,
                            userPrompt = fullPrompt,
                            systemPrompt = baseSystem,
                        )
                    }
                    "kimi" -> {
                        val key = keyVault.readSecret(SecureKeyVault.KEY_KIMI_API).orEmpty()
                        openAi.streamChatCompletion(
                            baseUrl = "https://api.moonshot.ai/v1",
                            apiKey = key,
                            modelId = effectiveModel,
                            history = history,
                            userPrompt = fullPrompt,
                            systemPrompt = baseSystem,
                        )
                    }
                    else -> {
                        val key = keyVault.readSecret(SecureKeyVault.KEY_CUSTOM_OPENAI_API).orEmpty()
                        openAi.streamChatCompletion(
                            baseUrl = currentSettings.customOpenAiBaseUrl,
                            apiKey = key,
                            modelId = effectiveModel,
                            history = history,
                            userPrompt = fullPrompt,
                            systemPrompt = baseSystem,
                        )
                    }
                }

                val acc = StringBuilder()
                tokenFlow.collect { delta ->
                    acc.append(delta)
                    _chatState.value = _chatState.value.copy(streamingText = acc.toString())
                }

                val finalReply = acc.toString().trim()
                if (finalReply.isBlank()) {
                    _chatState.value = _chatState.value.copy(
                        isGenerating = false,
                        errorMessage = "Model returned an empty response."
                    )
                    return@launch
                }

                val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                val outTokens = ContextEngine.estimateTokens(finalReply)
                dao.upsertMessage(
                    MessageEntity(
                        id = UUID.randomUUID().toString(),
                        conversationId = convId,
                        role = "assistant",
                        content = finalReply,
                        modelUsed = effectiveModel,
                        executionMode = executionMode,
                        thinkingUsed = useDeepReasoning,
                        tokenUsage = outTokens,
                        latencyMs = latency,
                    )
                )

                val existingConv = dao.getConversationById(convId)
                if (existingConv != null) {
                    dao.upsertConversation(
                        existingConv.copy(
                            providerId = effectiveProvider,
                            modelId = effectiveModel,
                            executionMode = executionMode,
                            totalTokensEstimated = existingConv.totalTokensEstimated + userMsg.tokenUsage + outTokens,
                            updatedAt = System.currentTimeMillis(),
                        )
                    )
                }

                _chatState.value = _chatState.value.copy(
                    isGenerating = false,
                    streamingText = "",
                    errorMessage = null,
                )
            } catch (e: CancellationException) {
                _chatState.value = _chatState.value.copy(isGenerating = false)
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Chat generation failed", e)
                _chatState.value = _chatState.value.copy(
                    isGenerating = false,
                    streamingText = "",
                    errorMessage = e.localizedMessage ?: "Generation failed."
                )
            }
        }
    }

    fun stopGeneration() {
        activeGenerationJob?.cancel()
        container.localRuntime.cancel()
        _chatState.value = _chatState.value.copy(isGenerating = false)
    }

    fun deleteConversation(id: String) {
        viewModelScope.launch {
            if (_activeConversationId.value == id) _activeConversationId.value = null
            dao.deleteConversation(id)
        }
    }

    fun togglePinConversation(conv: ConversationEntity) {
        viewModelScope.launch { dao.setConversationPinned(conv.id, !conv.pinned) }
    }

    fun renameConversation(id: String, newTitle: String) {
        if (newTitle.isBlank()) return
        viewModelScope.launch { dao.renameConversation(id, newTitle.trim()) }
    }

    suspend fun exportConversationMarkdown(convId: String): String {
        val conv = dao.getConversationById(convId) ?: return ""
        val msgs = dao.getMessagesSnapshot(convId)
        return buildString {
            appendLine("# ${conv.title}")
            appendLine("- **Mode:** ${conv.executionMode}")
            appendLine("- **Provider:** ${conv.providerId}")
            appendLine("- **Model:** ${conv.modelId}")
            appendLine()
            msgs.forEach { m ->
                appendLine("### ${if (m.role == "user") "User" else "MindSparQ (${m.modelUsed})"}")
                appendLine(m.content)
                appendLine()
            }
        }
    }

    // ---- Studio Tasks (Coding, Document, Vision, Audio Transcript Analysis) ----

    fun loadStudioDocument(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val name = queryDisplayName(uri) ?: "document.txt"
                val content = getApplication<Application>().contentResolver.openInputStream(uri)?.use { stream ->
                    String(stream.readBytes().take(120_000).toByteArray(), Charsets.UTF_8)
                }.orEmpty()
                _studioState.value = _studioState.value.copy(
                    loadedDocumentName = name,
                    loadedDocumentText = content,
                    errorMessage = null,
                )
            }.onFailure { err ->
                _studioState.value = _studioState.value.copy(
                    errorMessage = "Could not load document: ${err.localizedMessage}"
                )
            }
        }
    }

    fun saveStudioDocumentToMemory() {
        val name = _studioState.value.loadedDocumentName ?: return
        val text = _studioState.value.loadedDocumentText.takeIf { it.isNotBlank() } ?: return
        viewModelScope.launch {
            dao.upsertMemoryItem(
                MemoryItemEntity(
                    id = UUID.randomUUID().toString(),
                    title = name,
                    content = text.take(4000),
                    memoryType = "DOCUMENT_RAG",
                    source = "Document Studio ($name)",
                    tags = "document,rag,local",
                    pinned = false,
                )
            )
        }
    }

    fun runStudioPrompt(
        taskLabel: String,
        systemInstruction: String,
        prompt: String,
        useHighThinking: Boolean,
        imageBitmap: Bitmap? = null,
    ) {
        if (prompt.isBlank()) return
        activeStudioJob?.cancel()
        _studioState.value = _studioState.value.copy(
            isRunning = true,
            output = "",
            errorMessage = null,
            activeTaskLabel = taskLabel,
        )
        activeStudioJob = viewModelScope.launch {
            try {
                val activeSkillsBlock = DeveloperSkillsCatalog.buildActiveSkillsPrompt(
                    dao.getEnabledSkillsSnapshot()
                )
                val enrichedSystem = if (activeSkillsBlock.isNotBlank()) {
                    "$systemInstruction\n\n$activeSkillsBlock"
                } else {
                    systemInstruction
                }
                val acc = StringBuilder()
                gemini.streamChat(
                    prompt = prompt,
                    systemInstruction = enrichedSystem,
                    requestedModelId = if (useHighThinking) GeminiAiService.MODEL_HIGH_THINKING else GeminiAiService.MODEL_GENERAL_PRIMARY,
                    highThinking = useHighThinking,
                    attachedImage = imageBitmap,
                ).collect { delta ->
                    acc.append(delta)
                    _studioState.value = _studioState.value.copy(output = acc.toString())
                }
                _studioState.value = _studioState.value.copy(isRunning = false)
            } catch (e: CancellationException) {
                _studioState.value = _studioState.value.copy(isRunning = false)
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Studio task failed", e)
                _studioState.value = _studioState.value.copy(
                    isRunning = false,
                    errorMessage = e.localizedMessage ?: "Studio generation failed."
                )
            }
        }
    }

    fun cancelStudioTask() {
        activeStudioJob?.cancel()
        _studioState.value = _studioState.value.copy(isRunning = false)
    }

    private fun queryDisplayName(uri: Uri): String? {
        return getApplication<Application>().contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (c.moveToFirst() && idx >= 0) c.getString(idx) else null
        }
    }

    private fun scaleBitmapSafely(bitmap: Bitmap, maxDim: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= maxDim && h <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / maxOf(w, h).toFloat()
        return Bitmap.createScaledBitmap(
            bitmap,
            (w * ratio).toInt().coerceAtLeast(1),
            (h * ratio).toInt().coerceAtLeast(1),
            true
        )
    }
}
