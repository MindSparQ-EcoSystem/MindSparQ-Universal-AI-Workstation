package com.example.server

import com.example.data.local.ServerBindMode
import com.example.hardware.HardwareProfiler
import com.example.providers.ChatTurn
import com.example.providers.GeminiAiService
import com.example.runtime.LlamaCppRuntime
import com.example.runtime.RuntimeLoadState
import com.example.security.SecureKeyVault
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

data class ServerAuditLogEntry(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val method: String,
    val path: String,
    val clientIp: String,
    val statusCode: Int,
    val latencyMs: Long,
    val detail: String,
)

data class LocalServerSnapshot(
    val isRunning: Boolean = false,
    val bindMode: ServerBindMode = ServerBindMode.USB_LOOPBACK,
    val port: Int = 8000,
    val startedAtMs: Long = 0L,
    val totalRequests: Int = 0,
    val rejectedAuthRequests: Int = 0,
    val activeConnections: Int = 0,
    val allowCloudRelay: Boolean = true,
    val lastError: String? = null,
) {
    val loopbackBaseUrl: String get() = "http://127.0.0.1:$port/v1"
    fun lanBaseUrl(lanIp: String?): String = "http://${lanIp ?: "127.0.0.1"}:$port/v1"
}

/**
 * Real OpenAI-compatible Local HTTP/1.1 Inference Gateway running on Android.
 * - Disabled by default; explicitly activated by user.
 * - Loopback (`127.0.0.1`) for ADB USB forwarding or LAN (`0.0.0.0`) for Wi-Fi/Hotspot.
 * - Constant-time Bearer token auth on all `/v1/` API routes; rejects unauthorized requests with HTTP 401.
 * - Supports SSE streaming (`text/event-stream`) and non-streaming `/v1/chat/completions`.
 */
class LocalAiHttpServer(
    private val keyVault: SecureKeyVault,
    private val hardwareProfiler: HardwareProfiler,
    private val localRuntime: LlamaCppRuntime,
    private val geminiAiService: GeminiAiService,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private val activeCount = AtomicInteger(0)

    private val _snapshot = MutableStateFlow(LocalServerSnapshot())
    val snapshot: StateFlow<LocalServerSnapshot> = _snapshot.asStateFlow()

    private val _auditLogs = MutableStateFlow<List<ServerAuditLogEntry>>(emptyList())
    val auditLogs: StateFlow<List<ServerAuditLogEntry>> = _auditLogs.asStateFlow()

    @Synchronized
    fun start(
        port: Int,
        bindMode: ServerBindMode,
        allowCloudRelay: Boolean,
    ): Result<Unit> {
        if (_snapshot.value.isRunning) return Result.success(Unit)
        keyVault.getOrCreateServerToken()

        return runCatching {
            val bindAddress = InetAddress.getByName(bindMode.host)
            val socket = ServerSocket(port, 32, bindAddress)
            serverSocket = socket
            _snapshot.value = LocalServerSnapshot(
                isRunning = true,
                bindMode = bindMode,
                port = port,
                startedAtMs = System.currentTimeMillis(),
                allowCloudRelay = allowCloudRelay,
                lastError = null,
            )
            appendAudit("SYSTEM", "/server/start", bindMode.host, 200, 0L, "Server started on ${bindMode.host}:$port")

            acceptJob = scope.launch {
                while (isActive && !socket.isClosed) {
                    try {
                        val client = socket.accept()
                        client.soTimeout = 30_000
                        launch { handleClient(client) }
                    } catch (_: SocketException) {
                        break
                    } catch (e: Exception) {
                        _snapshot.value = _snapshot.value.copy(lastError = e.localizedMessage)
                    }
                }
            }
        }.onFailure { err ->
            _snapshot.value = _snapshot.value.copy(isRunning = false, lastError = err.localizedMessage)
        }
    }

    @Synchronized
    fun stop() {
        val wasRunning = _snapshot.value.isRunning
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        _snapshot.value = _snapshot.value.copy(
            isRunning = false,
            activeConnections = 0,
        )
        if (wasRunning) {
            appendAudit("SYSTEM", "/server/stop", "127.0.0.1", 200, 0L, "Server stopped by user")
        }
    }

    fun updateCloudRelay(enabled: Boolean) {
        _snapshot.value = _snapshot.value.copy(allowCloudRelay = enabled)
    }

    fun clearLogs() {
        _auditLogs.value = emptyList()
    }

    private suspend fun handleClient(socket: Socket) {
        val startMs = System.currentTimeMillis()
        val clientIp = socket.inetAddress?.hostAddress ?: "unknown"
        _snapshot.value = _snapshot.value.copy(activeConnections = activeCount.incrementAndGet())

        try {
            socket.use { s ->
                val input = BufferedInputStream(s.getInputStream())
                val output = s.getOutputStream()

                val requestLine = readAsciiLine(input) ?: return
                val parts = requestLine.split(" ")
                if (parts.size < 2) {
                    writeJsonResponse(output, 400, "Bad Request", JSONObject().put("error", "Malformed HTTP request"))
                    return
                }
                val method = parts[0].uppercase()
                val rawPath = parts[1].substringBefore('?')

                val headers = mutableMapOf<String, String>()
                while (true) {
                    val line = readAsciiLine(input) ?: break
                    if (line.isEmpty()) break
                    val idx = line.indexOf(':')
                    if (idx > 0) {
                        headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                    }
                }

                val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
                if (contentLength > MAX_REQUEST_BYTES) {
                    writeJsonResponse(output, 413, "Payload Too Large", JSONObject().put("error", "Request exceeds 256KB safety limit"))
                    recordRequest(method, rawPath, clientIp, 413, startMs, "Payload too large")
                    return
                }
                val bodyBytes = if (contentLength > 0) {
                    ByteArray(contentLength).also { buf ->
                        var offset = 0
                        while (offset < contentLength) {
                            val r = input.read(buf, offset, contentLength - offset)
                            if (r <= 0) break
                            offset += r
                        }
                    }
                } else ByteArray(0)
                val bodyText = String(bodyBytes, Charsets.UTF_8)

                // Handle CORS preflight
                if (method == "OPTIONS") {
                    writeJsonResponse(output, 200, "OK", JSONObject().put("ok", true))
                    return
                }

                // Unauthenticated health probe
                if (method == "GET" && rawPath == "/health") {
                    val hw = hardwareProfiler.collectProfile()
                    val rt = localRuntime.getRuntimeStatus()
                    val json = JSONObject()
                        .put("status", "ok")
                        .put("service", "mindsparq-universal-ai")
                        .put("version", "1.0.0")
                        .put("device", "${hw.manufacturer} ${hw.model}")
                        .put("available_ram_mb", hw.availableRamMb)
                        .put("local_model_loaded", rt.state == RuntimeLoadState.LOADED)
                        .put("loaded_model", rt.loadedModelId ?: JSONObject.NULL)
                        .put("cloud_relay_enabled", _snapshot.value.allowCloudRelay)
                    writeJsonResponse(output, 200, "OK", json)
                    recordRequest(method, rawPath, clientIp, 200, startMs, "Health probe OK")
                    return
                }

                // Bearer token auth required for all /v1/* routes
                val authHeader = headers["authorization"].orEmpty()
                val providedToken = if (authHeader.startsWith("Bearer ", ignoreCase = true)) {
                    authHeader.substring(7).trim()
                } else null

                if (!keyVault.verifyServerToken(providedToken)) {
                    _snapshot.value = _snapshot.value.copy(
                        rejectedAuthRequests = _snapshot.value.rejectedAuthRequests + 1
                    )
                    writeJsonResponse(
                        output,
                        401,
                        "Unauthorized",
                        JSONObject().put(
                            "error",
                            JSONObject()
                                .put("message", "Unauthorized: invalid or missing MindSparQ Bearer token.")
                                .put("type", "authentication_error")
                        )
                    )
                    recordRequest(method, rawPath, clientIp, 401, startMs, "Rejected unauthorized token")
                    return
                }

                when {
                    method == "GET" && rawPath == "/v1/models" -> {
                        handleModels(output, clientIp, startMs)
                    }
                    method == "GET" && (rawPath == "/v1/server/status" || rawPath == "/v1/server/metrics") -> {
                        handleStatus(output, rawPath, clientIp, startMs)
                    }
                    method == "POST" && rawPath == "/v1/chat/completions" -> {
                        handleChatCompletions(output, bodyText, clientIp, startMs)
                    }
                    else -> {
                        writeJsonResponse(
                            output,
                            404,
                            "Not Found",
                            JSONObject().put("error", JSONObject().put("message", "Endpoint $method $rawPath is not supported."))
                        )
                        recordRequest(method, rawPath, clientIp, 404, startMs, "Unsupported route")
                    }
                }
            }
        } catch (e: Exception) {
            appendAudit("ERR", "/socket", clientIp, 500, System.currentTimeMillis() - startMs, e.localizedMessage ?: "Socket error")
        } finally {
            _snapshot.value = _snapshot.value.copy(activeConnections = activeCount.decrementAndGet().coerceAtLeast(0))
        }
    }

    private fun handleModels(output: OutputStream, clientIp: String, startMs: Long) {
        val data = JSONArray()
        val rt = localRuntime.getRuntimeStatus()
        val nowSec = System.currentTimeMillis() / 1000L

        if (rt.state == RuntimeLoadState.LOADED && rt.loadedModelId != null) {
            data.put(
                JSONObject()
                    .put("id", rt.loadedModelId)
                    .put("object", "model")
                    .put("created", nowSec)
                    .put("owned_by", "mindsparq-local-llama")
            )
        }
        if (_snapshot.value.allowCloudRelay) {
            listOf(
                GeminiAiService.MODEL_GENERAL_PRIMARY,
                GeminiAiService.MODEL_FLASH_ALT,
                GeminiAiService.MODEL_FAST_FALLBACK,
            ).forEach { id ->
                data.put(
                    JSONObject()
                        .put("id", id)
                        .put("object", "model")
                        .put("created", nowSec)
                        .put("owned_by", "mindsparq-gemini-relay")
                )
            }
        }
        val payload = JSONObject().put("object", "list").put("data", data)
        writeJsonResponse(output, 200, "OK", payload)
        recordRequest("GET", "/v1/models", clientIp, 200, startMs, "Returned ${data.length()} model(s)")
    }

    private fun handleStatus(output: OutputStream, path: String, clientIp: String, startMs: Long) {
        val hw = hardwareProfiler.collectProfile()
        val rt = localRuntime.getRuntimeStatus()
        val snap = _snapshot.value
        val payload = JSONObject()
            .put("running", snap.isRunning)
            .put("uptime_seconds", ((System.currentTimeMillis() - snap.startedAtMs) / 1000L).coerceAtLeast(0L))
            .put("total_requests", snap.totalRequests)
            .put("rejected_auth_requests", snap.rejectedAuthRequests)
            .put("ram_used_mb", hw.usedRamMb)
            .put("ram_available_mb", hw.availableRamMb)
            .put("thermal_status", hw.thermalStatusLabel)
            .put("battery_percent", hw.batteryPercent)
            .put("runtime_state", rt.state.name)
            .put("loaded_model", rt.loadedModelId ?: JSONObject.NULL)
        writeJsonResponse(output, 200, "OK", payload)
        recordRequest("GET", path, clientIp, 200, startMs, "Status snapshot")
    }

    private suspend fun handleChatCompletions(
        output: OutputStream,
        bodyText: String,
        clientIp: String,
        startMs: Long,
    ) {
        val reqJson = runCatching { JSONObject(bodyText) }.getOrNull()
        if (reqJson == null) {
            writeJsonResponse(output, 400, "Bad Request", JSONObject().put("error", JSONObject().put("message", "Invalid JSON request body")))
            recordRequest("POST", "/v1/chat/completions", clientIp, 400, startMs, "Invalid JSON")
            return
        }

        val requestedModel = reqJson.optString("model", GeminiAiService.MODEL_GENERAL_PRIMARY)
        val stream = reqJson.optBoolean("stream", false)
        val messagesArr = reqJson.optJSONArray("messages")
        if (messagesArr == null || messagesArr.length() == 0) {
            writeJsonResponse(output, 400, "Bad Request", JSONObject().put("error", JSONObject().put("message", "Missing non-empty 'messages' array")))
            recordRequest("POST", "/v1/chat/completions", clientIp, 400, startMs, "Missing messages")
            return
        }

        var systemPrompt: String? = null
        val history = mutableListOf<ChatTurn>()
        var lastUserPrompt = ""
        for (i in 0 until messagesArr.length()) {
            val m = messagesArr.optJSONObject(i) ?: continue
            val role = m.optString("role", "user")
            val content = m.optString("content", "")
            when {
                role == "system" -> systemPrompt = content
                i == messagesArr.length() - 1 && role == "user" -> lastUserPrompt = content
                else -> history.add(ChatTurn(role, content))
            }
        }
        if (lastUserPrompt.isBlank()) {
            lastUserPrompt = history.lastOrNull()?.text.orEmpty()
        }

        val rt = localRuntime.getRuntimeStatus()
        val useLocal = rt.state == RuntimeLoadState.LOADED &&
            (requestedModel == rt.loadedModelId || requestedModel == "local-model" || !requestedModel.startsWith("gemini-"))

        if (!useLocal && !_snapshot.value.allowCloudRelay) {
            writeJsonResponse(
                output,
                503,
                "Service Unavailable",
                JSONObject().put(
                    "error",
                    JSONObject().put(
                        "message",
                        "No local GGUF model is loaded and Hybrid Cloud Gateway Relay is disabled. Load a local model or enable Cloud Relay in MindSparQ Server settings."
                    )
                )
            )
            recordRequest("POST", "/v1/chat/completions", clientIp, 503, startMs, "Local model not loaded & relay disabled")
            return
        }

        val requestId = "chatcmpl-${UUID.randomUUID().toString().take(12)}"
        val createdSec = System.currentTimeMillis() / 1000L

        val tokenFlow = if (useLocal) {
            localRuntime.streamGenerate(lastUserPrompt, systemPrompt)
        } else {
            geminiAiService.streamChat(
                prompt = lastUserPrompt,
                history = history,
                systemInstruction = systemPrompt,
                requestedModelId = requestedModel,
                highThinking = false,
            )
        }

        try {
            if (stream) {
                val headers = buildString {
                    append("HTTP/1.1 200 OK\r\n")
                    append("Content-Type: text/event-stream; charset=utf-8\r\n")
                    append("Cache-Control: no-cache\r\n")
                    append("Connection: close\r\n")
                    append("Access-Control-Allow-Origin: *\r\n\r\n")
                }
                output.write(headers.toByteArray(Charsets.UTF_8))
                output.flush()

                tokenFlow.collect { delta ->
                    val chunkJson = JSONObject()
                        .put("id", requestId)
                        .put("object", "chat.completion.chunk")
                        .put("created", createdSec)
                        .put("model", requestedModel)
                        .put(
                            "choices",
                            JSONArray().put(
                                JSONObject()
                                    .put("index", 0)
                                    .put("delta", JSONObject().put("content", delta))
                                    .put("finish_reason", JSONObject.NULL)
                            )
                        )
                    output.write("data: $chunkJson\n\n".toByteArray(Charsets.UTF_8))
                    output.flush()
                }
                val finalChunk = JSONObject()
                    .put("id", requestId)
                    .put("object", "chat.completion.chunk")
                    .put("created", createdSec)
                    .put("model", requestedModel)
                    .put(
                        "choices",
                        JSONArray().put(
                            JSONObject()
                                .put("index", 0)
                                .put("delta", JSONObject())
                                .put("finish_reason", "stop")
                        )
                    )
                output.write("data: $finalChunk\n\ndata: [DONE]\n\n".toByteArray(Charsets.UTF_8))
                output.flush()
                recordRequest("POST", "/v1/chat/completions", clientIp, 200, startMs, "SSE streamed via $requestedModel")
            } else {
                val sb = StringBuilder()
                tokenFlow.collect { sb.append(it) }
                val text = sb.toString()
                val respJson = JSONObject()
                    .put("id", requestId)
                    .put("object", "chat.completion")
                    .put("created", createdSec)
                    .put("model", requestedModel)
                    .put(
                        "choices",
                        JSONArray().put(
                            JSONObject()
                                .put("index", 0)
                                .put("message", JSONObject().put("role", "assistant").put("content", text))
                                .put("finish_reason", "stop")
                        )
                    )
                    .put(
                        "usage",
                        JSONObject()
                            .put("prompt_tokens", (lastUserPrompt.length / 4).coerceAtLeast(1))
                            .put("completion_tokens", (text.length / 4).coerceAtLeast(1))
                            .put("total_tokens", ((lastUserPrompt.length + text.length) / 4).coerceAtLeast(2))
                    )
                writeJsonResponse(output, 200, "OK", respJson)
                recordRequest("POST", "/v1/chat/completions", clientIp, 200, startMs, "Completed via $requestedModel")
            }
        } catch (e: Exception) {
            if (!stream) {
                writeJsonResponse(
                    output,
                    500,
                    "Internal Server Error",
                    JSONObject().put("error", JSONObject().put("message", e.localizedMessage ?: "Inference failed"))
                )
            }
            recordRequest("POST", "/v1/chat/completions", clientIp, 500, startMs, e.localizedMessage ?: "Inference error")
        }
    }

    private fun recordRequest(
        method: String,
        path: String,
        clientIp: String,
        status: Int,
        startMs: Long,
        detail: String,
    ) {
        _snapshot.value = _snapshot.value.copy(totalRequests = _snapshot.value.totalRequests + 1)
        appendAudit(method, path, clientIp, status, System.currentTimeMillis() - startMs, detail)
    }

    private fun appendAudit(
        method: String,
        path: String,
        clientIp: String,
        status: Int,
        latencyMs: Long,
        detail: String,
    ) {
        val entry = ServerAuditLogEntry(
            method = method,
            path = path,
            clientIp = clientIp,
            statusCode = status,
            latencyMs = latencyMs,
            detail = detail,
        )
        _auditLogs.value = (listOf(entry) + _auditLogs.value).take(60)
    }

    private fun writeJsonResponse(output: OutputStream, status: Int, reason: String, body: JSONObject) {
        val bytes = body.toString().toByteArray(Charsets.UTF_8)
        val header = buildString {
            append("HTTP/1.1 $status $reason\r\n")
            append("Content-Type: application/json; charset=utf-8\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Headers: Authorization, Content-Type\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.UTF_8))
        output.write(bytes)
        output.flush()
    }

    private fun readAsciiLine(input: BufferedInputStream): String? {
        val baos = ByteArrayOutputStream()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (baos.size() == 0) null else baos.toString("UTF-8")
            }
            if (b == '\n'.code) {
                val str = baos.toString("UTF-8")
                return if (prev == '\r'.code && str.isNotEmpty()) str.dropLast(1) else str
            }
            baos.write(b)
            prev = b
        }
    }

    companion object {
        private const val MAX_REQUEST_BYTES = 256 * 1024
    }
}
