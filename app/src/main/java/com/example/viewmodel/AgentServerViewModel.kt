package com.example.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.agents.DeveloperSkillsCatalog
import com.example.agents.HarnessPattern
import com.example.agents.SkillPreset
import com.example.context.ContextEngine
import com.example.core.AppContainer
import com.example.data.local.AgentEntity
import com.example.data.local.BenchmarkResultEntity
import com.example.data.local.McpServerEntity
import com.example.data.local.MemoryItemEntity
import com.example.data.local.ServerBindMode
import com.example.data.local.SkillEntity
import com.example.data.local.WorkflowRunEntity
import com.example.hardware.ResourceProfile
import com.example.providers.GeminiAiService
import com.example.server.LocalAiServerService
import com.example.server.OpenCodeConfigGenerator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

private const val TAG = "AgentServerViewModel"

data class WorkflowStepNode(
    val id: String,
    val title: String,
    val nodeType: String, // INPUT, PLANNING, RETRIEVAL, HUMAN_APPROVAL, EXECUTION, VERIFICATION
    val status: String,   // PENDING, RUNNING, WAITING_FOR_APPROVAL, COMPLETED, FAILED, CANCELLED
    val output: String = "",
)

data class ActiveWorkflowState(
    val runId: String? = null,
    val agentName: String = "",
    val pattern: HarnessPattern = HarnessPattern.PLAN_APPROVE_BUILD_VERIFY,
    val activeSkillsCount: Int = 0,
    val objective: String = "",
    val overallState: String = "IDLE",
    val steps: List<WorkflowStepNode> = emptyList(),
    val finalOutput: String = "",
    val errorMessage: String? = null,
)

data class ServerProbeResult(
    val isTesting: Boolean = false,
    val lastProbeOutput: String? = null,
    val lastProbeSuccess: Boolean? = null,
)

class AgentServerViewModel(application: Application) : AndroidViewModel(application) {

    private val container = AppContainer.getInstance(application)
    private val dao = container.dao
    private val gemini = container.geminiAiService
    private val keyVault = container.keyVault
    private val hwProfiler = container.hardwareProfiler

    val agents = dao.observeAgents()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val workflowRuns = dao.observeWorkflowRuns()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val memories = dao.observeMemoryItems()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val mcpServers = dao.observeMcpServers()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val skills = dao.observeSkills()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val benchmarks = dao.observeBenchmarkResults()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val serverSnapshot = container.localAiServer.snapshot
    val auditLogs = container.localAiServer.auditLogs
    val runtimeStatus = container.localRuntime.statusFlow

    private val _activeWorkflow = MutableStateFlow(ActiveWorkflowState())
    val activeWorkflow: StateFlow<ActiveWorkflowState> = _activeWorkflow.asStateFlow()

    private val _serverToken = MutableStateFlow(keyVault.getOrCreateServerToken())
    val serverToken: StateFlow<String> = _serverToken.asStateFlow()

    private val _probeResult = MutableStateFlow(ServerProbeResult())
    val probeResult: StateFlow<ServerProbeResult> = _probeResult.asStateFlow()

    private val _isRunningBenchmark = MutableStateFlow(false)
    val isRunningBenchmark: StateFlow<Boolean> = _isRunningBenchmark.asStateFlow()

    private val _benchmarkBanner = MutableStateFlow<String?>(null)
    val benchmarkBanner: StateFlow<String?> = _benchmarkBanner.asStateFlow()

    private val _selectedHarnessPattern = MutableStateFlow(HarnessPattern.PLAN_APPROVE_BUILD_VERIFY)
    val selectedHarnessPattern: StateFlow<HarnessPattern> = _selectedHarnessPattern.asStateFlow()

    private var pendingAgentForResume: AgentEntity? = null
    private var pendingContextForResume: String = ""
    private var pendingSkillsBlockForResume: String = ""
    private var pendingPatternForResume: HarnessPattern = HarnessPattern.PLAN_APPROVE_BUILD_VERIFY

    fun selectHarnessPattern(pattern: HarnessPattern) {
        _selectedHarnessPattern.value = pattern
    }

    // ---- Advanced Agentic AI Harness Engine with Human Approval Checkpoint ----

    fun startGraphWorkflow(agent: AgentEntity, objective: String) {
        val cleanObj = objective.trim()
        if (cleanObj.isEmpty()) return

        val pattern = _selectedHarnessPattern.value
        val runId = UUID.randomUUID().toString()
        val titles = pattern.nodeTitles
        val initialSteps = listOf(
            WorkflowStepNode("n1", titles[0], "RETRIEVAL", "PENDING"),
            WorkflowStepNode("n2", titles[1], "PLANNING", "PENDING"),
            WorkflowStepNode("n3", titles[2], "HUMAN_APPROVAL", "PENDING"),
            WorkflowStepNode("n4", titles[3], "EXECUTION", "PENDING"),
            WorkflowStepNode("n5", titles[4], "VERIFICATION", "PENDING"),
        )
        pendingAgentForResume = agent
        pendingPatternForResume = pattern
        _activeWorkflow.value = ActiveWorkflowState(
            runId = runId,
            agentName = agent.name,
            pattern = pattern,
            objective = cleanObj,
            overallState = "RUNNING",
            steps = initialSteps,
        )

        viewModelScope.launch {
            try {
                // Node 1: Context, Enabled Skills & MCP Allowlist Loader
                updateStep(0, "RUNNING")
                val allMem = dao.getAllMemoryItemsSnapshot()
                val enabledSkills = dao.getEnabledSkillsSnapshot()
                val activeMcp = mcpServers.value.filter { it.enabled }
                val ctx = ContextEngine.assembleContext(cleanObj, allMem, budgetTokens = 1600)
                val skillsPrompt = DeveloperSkillsCatalog.buildActiveSkillsPrompt(enabledSkills)
                val mcpNote = if (activeMcp.isNotEmpty()) {
                    "Enabled MCP servers (allowlisted tools): " + activeMcp.joinToString("; ") { "${it.name} [${it.allowedTools}]" }
                } else ""
                pendingContextForResume = listOf(ctx.systemBlock, mcpNote).filter { it.isNotBlank() }.joinToString("\n\n")
                pendingSkillsBlockForResume = skillsPrompt
                _activeWorkflow.value = _activeWorkflow.value.copy(activeSkillsCount = enabledSkills.size)

                val retrievalSummary = buildString {
                    append("Harness: ${pattern.displayName} (${pattern.shortBadge})\n")
                    append("Loaded ${enabledSkills.size} active skills")
                    if (enabledSkills.isNotEmpty()) {
                        append(": ").append(enabledSkills.take(6).joinToString(", ") { it.name })
                        if (enabledSkills.size > 6) append(" +${enabledSkills.size - 6} more")
                    }
                    append("\n")
                    append(
                        if (ctx.matchedItems.isEmpty()) "Memory: 0 matched items (clean context)."
                        else "Memory: ${ctx.matchedItems.size} items (~${ctx.estimatedTokens} tokens)."
                    )
                    if (activeMcp.isNotEmpty()) {
                        append("\nMCP: ${activeMcp.size} enabled server(s) with strict allowlists.")
                    }
                }
                updateStep(0, "COMPLETED", retrievalSummary)
                persistWorkflowCheckpoint(runId, agent, cleanObj, "RUNNING", 1)

                // Node 2: Pattern-specific High-Thinking Plan using gemini-4-carbon (ThinkingLevel.HIGH)
                updateStep(1, "RUNNING")
                val patternPlanDirective = when (pattern) {
                    HarnessPattern.PLAN_APPROVE_BUILD_VERIFY ->
                        "Apply Karpathy's 'Think Before Coding' + Anthropic DAG planning: list explicit assumptions, simplest architecture, step-by-step file/API plan, risks, and verifiable success criteria."
                    HarnessPattern.EVALUATOR_OPTIMIZER ->
                        "Produce (a) an explicit evaluation rubric (correctness, simplicity, UX/UI craft, security) and (b) a strong initial implementation draft ready for critique."
                    HarnessPattern.ORCHESTRATOR_WORKERS ->
                        "Act as Orchestrator: decompose this objective into 3 clean parallel specialist tracks: [Track A: Architecture & Data], [Track B: Implementation & UX/UI], [Track C: AppSec, Edge Cases & Verification]."
                    HarnessPattern.SECURITY_CODE_AUDIT ->
                        "Perform STRIDE threat modeling, enumerate trust boundaries, and map OWASP Mobile/Web Top 10 & MCP/LLM prompt-injection attack vectors for this objective."
                }
                val enrichedSystem = listOf(agent.systemInstruction, skillsPrompt)
                    .filter { it.isNotBlank() }
                    .joinToString("\n\n")

                val planPrompt = buildString {
                    appendLine("Objective: $cleanObj")
                    if (pendingContextForResume.isNotBlank()) {
                        appendLine()
                        appendLine(pendingContextForResume)
                    }
                    appendLine()
                    appendLine(patternPlanDirective)
                }
                val planOutput = gemini.generateFull(
                    prompt = planPrompt,
                    systemInstruction = enrichedSystem,
                    requestedModelId = GeminiAiService.MODEL_HIGH_THINKING,
                    highThinking = true,
                )
                updateStep(1, "COMPLETED", planOutput)

                if (agent.requireApproval) {
                    updateStep(2, "WAITING_FOR_APPROVAL", "Awaiting human approval before executing ${titles[3]}.")
                    _activeWorkflow.value = _activeWorkflow.value.copy(overallState = "WAITING_FOR_APPROVAL")
                    persistWorkflowCheckpoint(runId, agent, cleanObj, "WAITING_FOR_APPROVAL", 2)
                } else {
                    updateStep(2, "COMPLETED", "Auto-approved per agent policy.")
                    continueAfterApproval()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Graph workflow planning failed", e)
                _activeWorkflow.value = _activeWorkflow.value.copy(
                    overallState = "FAILED",
                    errorMessage = e.localizedMessage ?: "Workflow planning failed."
                )
            }
        }
    }

    fun approveWorkflowAndContinue() {
        val current = _activeWorkflow.value
        if (current.overallState != "WAITING_FOR_APPROVAL") return
        updateStep(2, "COMPLETED", "Approved by user.")
        _activeWorkflow.value = _activeWorkflow.value.copy(overallState = "RUNNING")
        viewModelScope.launch { continueAfterApproval() }
    }

    fun rejectWorkflow() {
        val current = _activeWorkflow.value
        val runId = current.runId ?: return
        updateStep(2, "CANCELLED", "Rejected at Human Approval Gate.")
        _activeWorkflow.value = _activeWorkflow.value.copy(overallState = "CANCELLED")
        viewModelScope.launch {
            pendingAgentForResume?.let {
                persistWorkflowCheckpoint(runId, it, current.objective, "CANCELLED", 2)
            }
        }
    }

    private suspend fun continueAfterApproval() {
        val current = _activeWorkflow.value
        val runId = current.runId ?: return
        val agent = pendingAgentForResume ?: return
        val planText = current.steps.getOrNull(1)?.output.orEmpty()

        val pattern = pendingPatternForResume
        val enrichedSystem = listOf(agent.systemInstruction, pendingSkillsBlockForResume)
            .filter { it.isNotBlank() }
            .joinToString("\n\n")

        try {
            // Node 4: Pattern-specific Execution / Evaluation using Gemini High Thinking
            updateStep(3, "RUNNING")
            val execDirective = when (pattern) {
                HarnessPattern.PLAN_APPROVE_BUILD_VERIFY ->
                    "Execute the approved plan cleanly and thoroughly with surgical, production-ready code, UX specs, or architectural artifacts."
                HarnessPattern.EVALUATOR_OPTIMIZER ->
                    "Act as ruthless Evaluator: critique the initial draft against Karpathy simplicity, edge cases, UX/UI craft, and OWASP security. List concrete defects and exact improvements required."
                HarnessPattern.ORCHESTRATOR_WORKERS ->
                    "Execute all three specialist worker tracks (Architecture & Data, Implementation & UX/UI, Security & Verification) with concrete, compatible interfaces."
                HarnessPattern.SECURITY_CODE_AUDIT ->
                    "Produce severity-ranked vulnerability findings (Critical/High/Medium/Low) and minimal hardened remediation patches for each identified risk."
            }
            val execPrompt = buildString {
                appendLine(execDirective)
                appendLine("Objective: ${current.objective}")
                appendLine()
                appendLine("Approved Plan / Draft:")
                appendLine(planText)
                if (pendingContextForResume.isNotBlank()) {
                    appendLine()
                    appendLine(pendingContextForResume)
                }
            }
            val deliverable = gemini.generateFull(
                prompt = execPrompt,
                systemInstruction = enrichedSystem,
                requestedModelId = GeminiAiService.MODEL_HIGH_THINKING,
                highThinking = true,
            )
            updateStep(3, "COMPLETED", deliverable)
            persistWorkflowCheckpoint(runId, agent, current.objective, "RUNNING", 4)

            // Node 5: Verification Audit or Optimizer Final Synthesis
            updateStep(4, "RUNNING")
            val verifyDirective = when (pattern) {
                HarnessPattern.EVALUATOR_OPTIMIZER ->
                    "Act as Optimizer: incorporate EVERY valid critique from the Evaluator pass to synthesize the clean, final, production-ready solution + brief verification checklist."
                HarnessPattern.ORCHESTRATOR_WORKERS ->
                    "Merge all specialist worker outputs into one unified contract-verified blueprint and output a PASS/WARN integration checklist."
                HarnessPattern.SECURITY_CODE_AUDIT ->
                    "Output a Zero-Trust Verification Checklist (Keystore/Secrets, Auth/RBAC, Input Validation, MCP Allowlist, Prompt-Injection Isolation) with PASS/WARN statuses."
                HarnessPattern.PLAN_APPROVE_BUILD_VERIFY ->
                    "Audit the deliverable against the objective & active Karpathy/Security/UX skills. Output a rigorous PASS/WARN verification checklist."
            }
            val verifyPrompt = buildString {
                appendLine(verifyDirective)
                appendLine("Objective: ${current.objective}")
                appendLine()
                appendLine("Step 4 Output:")
                appendLine(deliverable.take(9000))
            }
            val auditResult = gemini.generateFull(
                prompt = verifyPrompt,
                systemInstruction = if (pattern == HarnessPattern.EVALUATOR_OPTIMIZER) enrichedSystem
                else "You are MindSparQ Verification Auditor. Be rigorous, specific, and concise.",
                requestedModelId = if (pattern == HarnessPattern.EVALUATOR_OPTIMIZER) GeminiAiService.MODEL_HIGH_THINKING
                else GeminiAiService.MODEL_GENERAL_PRIMARY,
                highThinking = pattern == HarnessPattern.EVALUATOR_OPTIMIZER,
            )
            updateStep(4, "COMPLETED", auditResult)

            val finalPayload = if (pattern == HarnessPattern.EVALUATOR_OPTIMIZER) auditResult else deliverable
            _activeWorkflow.value = _activeWorkflow.value.copy(
                overallState = "COMPLETED",
                finalOutput = finalPayload,
            )
            persistWorkflowCheckpoint(runId, agent, current.objective, "COMPLETED", 5, finalPayload)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Graph workflow execution failed", e)
            _activeWorkflow.value = _activeWorkflow.value.copy(
                overallState = "FAILED",
                errorMessage = e.localizedMessage ?: "Workflow execution failed."
            )
        }
    }

    private fun updateStep(index: Int, status: String, output: String? = null) {
        val list = _activeWorkflow.value.steps.toMutableList()
        if (index !in list.indices) return
        val existing = list[index]
        list[index] = existing.copy(status = status, output = output ?: existing.output)
        _activeWorkflow.value = _activeWorkflow.value.copy(steps = list)
    }

    private suspend fun persistWorkflowCheckpoint(
        runId: String,
        agent: AgentEntity,
        objective: String,
        state: String,
        stepIndex: Int,
        finalOutput: String = "",
    ) {
        val arr = JSONArray()
        _activeWorkflow.value.steps.forEach { node ->
            arr.put(
                JSONObject()
                    .put("id", node.id)
                    .put("title", node.title)
                    .put("status", node.status)
            )
        }
        dao.upsertWorkflowRun(
            WorkflowRunEntity(
                id = runId,
                workflowName = "${agent.name} Graph",
                agentId = agent.id,
                objective = objective,
                state = state,
                currentStepIndex = stepIndex,
                stepsJson = arr.toString(),
                finalOutput = finalOutput,
                completedAt = if (state == "COMPLETED" || state == "CANCELLED" || state == "FAILED") System.currentTimeMillis() else 0L
            )
        )
    }

    // ---- Memory, MCP & Skills ----

    fun addMemory(title: String, content: String, type: String, tags: String) {
        if (title.isBlank() || content.isBlank()) return
        viewModelScope.launch {
            dao.upsertMemoryItem(
                MemoryItemEntity(
                    id = UUID.randomUUID().toString(),
                    title = title.trim(),
                    content = content.trim(),
                    memoryType = type,
                    source = "Manual Entry",
                    tags = tags.trim(),
                    pinned = type == "PROJECT",
                )
            )
        }
    }

    fun toggleMemoryPin(item: MemoryItemEntity) {
        viewModelScope.launch { dao.upsertMemoryItem(item.copy(pinned = !item.pinned)) }
    }

    fun deleteMemory(id: String) {
        viewModelScope.launch { dao.deleteMemoryItem(id) }
    }

    fun addMcpServer(name: String, endpointUrl: String, transport: String, allowedTools: String) {
        if (name.isBlank() || endpointUrl.isBlank()) return
        viewModelScope.launch {
            dao.upsertMcpServer(
                McpServerEntity(
                    id = UUID.randomUUID().toString(),
                    name = name.trim(),
                    endpointUrl = endpointUrl.trim(),
                    transport = transport,
                    allowedTools = allowedTools.trim().ifBlank { "read_only" },
                    enabled = false,
                    lastStatus = "CONFIGURED",
                )
            )
        }
    }

    fun toggleMcpServer(server: McpServerEntity) {
        viewModelScope.launch {
            dao.upsertMcpServer(
                server.copy(
                    enabled = !server.enabled,
                    lastStatus = if (!server.enabled) "ENABLED" else "DISABLED"
                )
            )
        }
    }

    fun deleteMcpServer(id: String) {
        viewModelScope.launch { dao.deleteMcpServer(id) }
    }

    fun toggleSkill(skill: SkillEntity) {
        viewModelScope.launch { dao.upsertSkill(skill.copy(enabled = !skill.enabled)) }
    }

    fun applySkillPreset(preset: SkillPreset) {
        viewModelScope.launch {
            val all = skills.value
            all.forEach { skill ->
                val shouldEnable = preset == SkillPreset.ALL_PRO || preset.targetScopes.contains(skill.scope)
                if (skill.enabled != shouldEnable) {
                    dao.upsertSkill(skill.copy(enabled = shouldEnable))
                }
            }
        }
    }

    fun addCustomSkill(name: String, category: String, description: String, promptTemplate: String) {
        if (name.isBlank() || promptTemplate.isBlank()) return
        viewModelScope.launch {
            dao.upsertSkill(
                SkillEntity(
                    id = "skill_custom_${UUID.randomUUID().toString().take(8)}",
                    name = name.trim(),
                    version = "1.0.0",
                    scope = category.trim().uppercase().ifBlank { "APP_DEV" },
                    description = description.trim().ifBlank { "Custom developer skill injected into Chat, Studio & Agentic Harness." },
                    promptTemplate = promptTemplate.trim(),
                    permissions = "MODEL_ACCESS",
                    enabled = true,
                )
            )
        }
    }

    fun deleteSkill(skillId: String) {
        viewModelScope.launch { dao.deleteSkill(skillId) }
    }

    // ---- Local AI Server & OpenCode Bridge ----

    fun startLocalServer() {
        viewModelScope.launch {
            val s = container.preferences.settingsFlow.first()
            LocalAiServerService.start(
                context = getApplication(),
                port = s.serverPort,
                bindMode = s.serverBindMode,
                allowCloudRelay = s.allowCloudGatewayRelay,
            )
        }
    }

    fun stopLocalServer() {
        LocalAiServerService.stop(getApplication())
    }

    fun updateServerPort(port: Int) {
        viewModelScope.launch { container.preferences.setServerPort(port) }
    }

    fun updateServerBindMode(mode: ServerBindMode) {
        viewModelScope.launch { container.preferences.setServerBindMode(mode) }
    }

    fun updateCloudRelay(enabled: Boolean) {
        viewModelScope.launch {
            container.preferences.setAllowCloudGatewayRelay(enabled)
            container.localAiServer.updateCloudRelay(enabled)
        }
    }

    fun rotateServerToken() {
        _serverToken.value = keyVault.rotateServerToken()
    }

    fun getServerTokenHashPreview(): String = keyVault.sha256Hex(_serverToken.value).take(20) + "…"

    fun clearServerAuditLogs() = container.localAiServer.clearLogs()

    /**
     * Real loopback HTTP self-test calling `GET /health` AND authenticated `GET /v1/models`
     * plus an unauthenticated probe verifying HTTP 401 rejection.
     */
    fun runServerSelfTest(port: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            _probeResult.value = ServerProbeResult(isTesting = true)
            val client = OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .build()
            runCatching {
                val healthResp = client.newCall(
                    Request.Builder().url("http://127.0.0.1:$port/health").build()
                ).execute()
                val healthCode = healthResp.code
                val healthBody = healthResp.body?.string().orEmpty()
                healthResp.close()

                val unauthResp = client.newCall(
                    Request.Builder().url("http://127.0.0.1:$port/v1/models").build()
                ).execute()
                val unauthCode = unauthResp.code
                unauthResp.close()

                val authResp = client.newCall(
                    Request.Builder()
                        .url("http://127.0.0.1:$port/v1/models")
                        .header("Authorization", "Bearer ${_serverToken.value}")
                        .build()
                ).execute()
                val authCode = authResp.code
                val authBody = authResp.body?.string().orEmpty()
                authResp.close()

                val ok = healthCode == 200 && unauthCode == 401 && authCode == 200
                val summary = buildString {
                    appendLine("GET /health -> HTTP $healthCode")
                    appendLine("GET /v1/models (no token) -> HTTP $unauthCode ${if (unauthCode == 401) "(Auth Guard PASS)" else "(WARN)"}")
                    appendLine("GET /v1/models (Bearer token) -> HTTP $authCode")
                    appendLine()
                    appendLine("Health payload: ${healthBody.take(220)}")
                    appendLine("Models payload: ${authBody.take(220)}")
                }
                _probeResult.value = ServerProbeResult(
                    isTesting = false,
                    lastProbeOutput = summary,
                    lastProbeSuccess = ok,
                )
            }.onFailure { err ->
                _probeResult.value = ServerProbeResult(
                    isTesting = false,
                    lastProbeOutput = "Self-test failed: ${err.localizedMessage}. Start the Local AI Server first.",
                    lastProbeSuccess = false,
                )
            }
        }
    }

    fun generateOpenCodeJson(port: Int, bindMode: ServerBindMode, lanIp: String?): String {
        val rt = runtimeStatus.value
        val activeModelId = rt.loadedModelId ?: GeminiAiService.MODEL_GENERAL_PRIMARY
        val activeModelName = rt.loadedModelName ?: "MindSparQ Gemini Gateway"
        val ctx = if (rt.loadedModelId != null) rt.activeContextTokens else 32768
        return OpenCodeConfigGenerator.generateOpenCodeJson(
            port = port,
            bindMode = bindMode,
            lanIp = lanIp,
            activeModelId = activeModelId,
            activeModelDisplayName = activeModelName,
            contextLimit = ctx,
            outputLimit = 4096,
            supportsTools = rt.loadedModelId == null, // Honest tool-calling flag until local tool tests pass
        )
    }

    fun generateAdbCommands(port: Int, revealToken: Boolean): String {
        val tok = if (revealToken) _serverToken.value else "${_serverToken.value.take(8)}••••••••"
        return OpenCodeConfigGenerator.generateAdbBridgeCommands(port, tok)
    }

    // ---- Real Hardware & Cloud Latency Benchmark Runner ----

    fun runDeviceAndAiBenchmark(profile: ResourceProfile, includeCloudProbe: Boolean) {
        if (_isRunningBenchmark.value) return
        viewModelScope.launch {
            _isRunningBenchmark.value = true
            _benchmarkBanner.value = null
            try {
                val hw = hwProfiler.collectProfile()
                val cpuMetrics = container.localRuntime.benchmark(profile)
                dao.insertBenchmarkResult(
                    BenchmarkResultEntity(
                        id = UUID.randomUUID().toString(),
                        modelId = cpuMetrics.modelId,
                        runtimeId = cpuMetrics.runtimeId,
                        deviceProfile = "${hw.manufacturer} ${hw.model} (${profile.displayName})",
                        loadTimeMs = cpuMetrics.loadTimeMs,
                        ttftMs = cpuMetrics.ttftMs,
                        tokensPerSecond = cpuMetrics.tokensPerSecond,
                        peakMemoryMb = cpuMetrics.peakMemoryMb,
                        temperatureC = hw.batteryTempCelsius,
                        notes = cpuMetrics.notes,
                    )
                )

                if (includeCloudProbe && hw.isOnline) {
                    val startMs = System.currentTimeMillis()
                    var ttftMs = 0L
                    val sb = StringBuilder()
                    gemini.streamChat(
                        prompt = "Write a 3-sentence technical summary of GGUF quantization for mobile LLMs.",
                        requestedModelId = GeminiAiService.MODEL_GENERAL_PRIMARY,
                        highThinking = false,
                    ).collect { chunk ->
                        if (ttftMs == 0L) ttftMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                        sb.append(chunk)
                    }
                    val totalMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                    val tokens = ContextEngine.estimateTokens(sb.toString()).coerceAtLeast(1)
                    val tps = tokens / (totalMs / 1000.0)
                    val hwAfter = hwProfiler.collectProfile()
                    dao.insertBenchmarkResult(
                        BenchmarkResultEntity(
                            id = UUID.randomUUID().toString(),
                            modelId = GeminiAiService.MODEL_GENERAL_PRIMARY,
                            runtimeId = "firebase-ai-logic",
                            deviceProfile = "${hwAfter.manufacturer} ${hwAfter.model} (Cloud)",
                            loadTimeMs = 0L,
                            ttftMs = ttftMs,
                            tokensPerSecond = tps,
                            peakMemoryMb = hwAfter.usedRamMb,
                            temperatureC = hwAfter.batteryTempCelsius,
                            notes = "Measured live Gemini streaming ($tokens est. tokens in ${totalMs}ms)",
                        )
                    )
                }

                _benchmarkBanner.value = "Benchmark completed and saved to SQLite history."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _benchmarkBanner.value = "Benchmark error: ${e.localizedMessage}"
            } finally {
                _isRunningBenchmark.value = false
            }
        }
    }
}
