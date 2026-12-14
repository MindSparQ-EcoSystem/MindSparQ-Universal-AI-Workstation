package com.example.core

import android.content.Context
import com.example.agents.DeveloperSkillsCatalog
import com.example.data.local.AgentEntity
import com.example.data.local.CatalogModelEntity
import com.example.data.local.MindSparqDatabase
import com.example.data.local.ProviderEntity
import com.example.data.local.SkillEntity
import com.example.data.local.UserPreferencesStore
import com.example.hardware.HardwareProfiler
import com.example.providers.GeminiAiService
import com.example.providers.OpenAiProviderClient
import com.example.runtime.LlamaCppRuntime
import com.example.runtime.ModelDownloadManager
import com.example.security.SecureKeyVault
import com.example.server.LocalAiHttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Simple Constructor-Injection AppContainer owning singletons for the MindSparQ core engine.
 */
class AppContainer private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val initScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: MindSparqDatabase = MindSparqDatabase.getInstance(appContext)
    val dao = database.dao()
    val preferences = UserPreferencesStore(appContext)
    val keyVault = SecureKeyVault(appContext)
    val hardwareProfiler = HardwareProfiler(appContext)
    val geminiAiService = GeminiAiService()
    val openAiClient = OpenAiProviderClient()
    val localRuntime = LlamaCppRuntime(appContext, hardwareProfiler)
    val downloadManager = ModelDownloadManager(appContext, dao, keyVault)
    val localAiServer = LocalAiHttpServer(keyVault, hardwareProfiler, localRuntime, geminiAiService)

    init {
        initScope.launch {
            seedInitialCatalogIfNeeded()
            localRuntime.initialize()
        }
    }

    private suspend fun seedInitialCatalogIfNeeded() {
        val now = System.currentTimeMillis()
        dao.insertProvidersIfMissing(
            listOf(
                ProviderEntity(
                    id = "gemini",
                    name = "Google Gemini (Firebase AI Logic)",
                    type = "FIREBASE_GEMINI",
                    baseUrl = "firebase://ai-logic",
                    authType = "APP_CHECK",
                    enabled = true,
                    connectionState = "AVAILABLE",
                    lastValidatedAt = now,
                ),
                ProviderEntity(
                    id = "openrouter",
                    name = "OpenRouter",
                    type = "OPENROUTER",
                    baseUrl = "https://openrouter.ai/api/v1",
                    authType = "BEARER_KEY",
                    enabled = true,
                    connectionState = if (keyVault.hasSecret(SecureKeyVault.KEY_OPENROUTER_API)) "AVAILABLE" else "UNVERIFIED",
                ),
                ProviderEntity(
                    id = "kimi",
                    name = "Moonshot AI / Kimi",
                    type = "KIMI",
                    baseUrl = "https://api.moonshot.ai/v1",
                    authType = "BEARER_KEY",
                    enabled = true,
                    connectionState = if (keyVault.hasSecret(SecureKeyVault.KEY_KIMI_API)) "AVAILABLE" else "UNVERIFIED",
                ),
                ProviderEntity(
                    id = "custom_openai",
                    name = "Custom OpenAI-Compatible",
                    type = "CUSTOM_OPENAI",
                    baseUrl = "https://api.openai.com/v1",
                    authType = "BEARER_KEY",
                    enabled = true,
                    connectionState = if (keyVault.hasSecret(SecureKeyVault.KEY_CUSTOM_OPENAI_API)) "AVAILABLE" else "UNVERIFIED",
                ),
                ProviderEntity(
                    id = "local_llama",
                    name = "Local GGUF Runtime (llama.cpp)",
                    type = "LOCAL_RUNTIME",
                    baseUrl = "local://llama.cpp",
                    authType = "NONE",
                    enabled = true,
                    connectionState = "AVAILABLE",
                )
            )
        )

        // Seed officially supported Firebase AI Logic Gemini catalog entries (purges any legacy invalid model IDs)
        dao.deleteModelsByProvider("gemini")
        val geminiModels = listOf(
            CatalogModelEntity(
                id = "gemini::${GeminiAiService.MODEL_GENERAL_PRIMARY}",
                providerId = "gemini",
                modelId = GeminiAiService.MODEL_GENERAL_PRIMARY,
                displayName = "Gemini 4 Hydrogen",
                family = "Gemini 4",
                contextLength = 1048576,
                inputModalities = "text,image,audio,document",
                outputModalities = "text",
                toolCalling = "TRUE",
                structuredOutput = "TRUE",
                streaming = true,
                supportsThinking = true,
                freeStatus = "INCLUDED",
                pricingSummary = "Best All-Round · Coding, Chat, Vision & Reasoning",
                license = "Google AI Terms",
                availability = "AVAILABLE",
                verificationLevel = 2,
                verifiedAt = now,
            ),
            CatalogModelEntity(
                id = "gemini::${GeminiAiService.MODEL_FLASH_ALT}",
                providerId = "gemini",
                modelId = GeminiAiService.MODEL_FLASH_ALT,
                displayName = "Gemini 3.8 Flash",
                family = "Gemini 3.8",
                contextLength = 1048576,
                inputModalities = "text,image,audio,document",
                outputModalities = "text",
                toolCalling = "TRUE",
                structuredOutput = "TRUE",
                streaming = true,
                supportsThinking = true,
                freeStatus = "INCLUDED",
                pricingSummary = "Balanced Speed · Multimodal, Docs & General Q&A",
                license = "Google AI Terms",
                availability = "AVAILABLE",
                verificationLevel = 2,
                verifiedAt = now,
            ),
            CatalogModelEntity(
                id = "gemini::${GeminiAiService.MODEL_FAST_FALLBACK}",
                providerId = "gemini",
                modelId = GeminiAiService.MODEL_FAST_FALLBACK,
                displayName = "Gemini 3.5 Flash-Lite",
                family = "Gemini 3.5",
                contextLength = 1048576,
                inputModalities = "text,image",
                outputModalities = "text",
                toolCalling = "TRUE",
                structuredOutput = "TRUE",
                streaming = true,
                supportsThinking = true,
                freeStatus = "INCLUDED",
                pricingSummary = "Instant Replies · Quick Chat, Summaries & Light Tasks",
                license = "Google AI Terms",
                availability = "AVAILABLE",
                verificationLevel = 2,
                verifiedAt = now,
            )
        )
        dao.upsertCatalogModels(geminiModels)

        dao.insertAgentsIfMissing(
            listOf(
                AgentEntity(
                    id = "agent_architect",
                    name = "Systems Architect",
                    roleTag = "ARCHITECTURE",
                    objective = "Design modular Android/Desktop architectures, API schemas, and migration plans with deep reasoning.",
                    systemInstruction = "You are MindSparQ Principal Systems Architect. Break complex engineering goals into verified interfaces, data contracts, risk analyses, and concrete implementation steps.",
                    preferredModelId = GeminiAiService.MODEL_HIGH_THINKING,
                    permissionScope = "MODEL_ACCESS,READ_FILES",
                    requireApproval = true,
                    maxIterations = 4,
                ),
                AgentEntity(
                    id = "agent_coding",
                    name = "Coding & Refactor Agent",
                    roleTag = "CODING",
                    objective = "Write, refactor, debug, and generate unit tests for Kotlin, Python, Rust, and TypeScript code.",
                    systemInstruction = "You are MindSparQ Coding Agent. Provide clean, production-grade code with explicit error handling, edge-case coverage, and concise technical explanations.",
                    preferredModelId = GeminiAiService.MODEL_HIGH_THINKING,
                    permissionScope = "MODEL_ACCESS,READ_FILES",
                    requireApproval = true,
                    maxIterations = 5,
                ),
                AgentEntity(
                    id = "agent_research",
                    name = "Deep Research Analyst",
                    roleTag = "RESEARCH",
                    objective = "Synthesize technical comparisons, structured evidence tables, and verified source summaries.",
                    systemInstruction = "You are MindSparQ Research Analyst. Clearly distinguish verified facts from assumptions, build structured comparison matrices, and cite provided local memory sources accurately.",
                    preferredModelId = GeminiAiService.MODEL_HIGH_THINKING,
                    permissionScope = "MODEL_ACCESS,READ_FILES",
                    requireApproval = true,
                    maxIterations = 4,
                ),
                AgentEntity(
                    id = "agent_document",
                    name = "Document & RAG Analyst",
                    roleTag = "DOCUMENTS",
                    objective = "Analyze imported local documents, extract action items, translate, and answer grounded questions.",
                    systemInstruction = "You are MindSparQ Document Analyst. Ground answers strictly in the supplied document context and project memory items.",
                    preferredModelId = GeminiAiService.MODEL_GENERAL_PRIMARY,
                    permissionScope = "MODEL_ACCESS,READ_FILES",
                    requireApproval = false,
                    maxIterations = 3,
                ),
                AgentEntity(
                    id = "agent_debug",
                    name = "Runtime Debugger",
                    roleTag = "DEBUGGING",
                    objective = "Diagnose crash stacktraces, Gradle/NDK build failures, memory budgets, and network errors.",
                    systemInstruction = "You are MindSparQ Debugging Specialist. Pinpoint root causes systematically and provide minimal, reversible fixes.",
                    preferredModelId = GeminiAiService.MODEL_HIGH_THINKING,
                    permissionScope = "MODEL_ACCESS,READ_FILES",
                    requireApproval = true,
                    maxIterations = 4,
                )
            ) + DeveloperSkillsCatalog.defaultAgents()
        )

        dao.insertSkillsIfMissing(
            listOf(
                SkillEntity(
                    id = "skill_opencode_audit",
                    name = "OpenCode Provider Audit",
                    version = "1.0.0",
                    scope = "GLOBAL",
                    description = "Validates OpenAI-compatible provider schemas, context limits, and tool-calling constraints for OpenCode.",
                    promptTemplate = "Audit the provided OpenCode configuration and verify context limits, endpoint URLs, and safe tool-calling flags.",
                    permissions = "MODEL_ACCESS",
                    enabled = true,
                ),
                SkillEntity(
                    id = "skill_gguf_budget",
                    name = "Note10+ RAM & Quant Advisor",
                    version = "1.0.0",
                    scope = "PROJECT",
                    description = "Recommends safe GGUF quantization (Q4_K_M / Q5_K_M) and context window sizing for 12GB Android devices.",
                    promptTemplate = "Given the user's device available RAM, thermal headroom, and target model size, recommend safe GGUF quantization and context parameters.",
                    permissions = "MODEL_ACCESS",
                    enabled = true,
                ),
                SkillEntity(
                    id = "skill_kotlin_review",
                    name = "Kotlin Compose Security Review",
                    version = "1.0.0",
                    scope = "GLOBAL",
                    description = "Reviews Android Kotlin/Compose code for Keystore safety, coroutine cancellation, and Play policy compliance.",
                    promptTemplate = "Perform a strict Android security and lifecycle review on the provided Kotlin code.",
                    permissions = "MODEL_ACCESS,READ_FILES",
                    enabled = true,
                )
            ) + DeveloperSkillsCatalog.defaultSkills()
        )
    }

    companion object {
        @Volatile
        private var INSTANCE: AppContainer? = null

        fun getInstance(context: Context): AppContainer {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: AppContainer(context).also { INSTANCE = it }
            }
        }
    }
}
