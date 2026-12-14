package com.example.providers

import android.graphics.Bitmap
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout

private const val TAG = "GeminiAiService"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val DEEP_REASONING_TIMEOUT_MS = 45_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class ChatTurn(
    val role: String, // "user" or "assistant"
    val text: String,
)

enum class QueryWeight {
    LIGHT,   // Greetings, simple short Q&A -> ultra-fast gemini-3.5-flash-lite (MINIMAL)
    MEDIUM,  // Standard chat, coding, multimodal -> gemini-4-hydrogen (LOW)
    HEAVY,   // Deep architecture, debugging, math, or user-forced deep reasoning -> gemini-4-hydrogen (MEDIUM/HIGH)
}

/**
 * Firebase AI Logic integration for MindSparQ AI.
 * Uses only officially supported Firebase AI Logic Gemini models:
 * - `gemini-4-hydrogen` (`ThinkingLevel.LOW` default, `MEDIUM`/`HIGH` for deep reasoning)
 * - `gemini-3.5-flash-lite` (`ThinkingLevel.MINIMAL`) for instant light replies & automatic failover
 * - `gemini-3.8-flash` (`ThinkingLevel.LOW`) general-use alternative
 */
class GeminiAiService {

    companion object {
        const val MODEL_GENERAL_PRIMARY = "gemini-4-hydrogen"
        const val MODEL_FAST_FALLBACK = "gemini-3.5-flash-lite"
        const val MODEL_FLASH_ALT = "gemini-3.8-flash"
        // Alias kept for compatibility with existing agent/DB references, mapped to supported Hydrogen model
        const val MODEL_HIGH_THINKING = "gemini-4-hydrogen"

        /**
         * Classifies query complexity so casual messages ("hi", "hello", short questions)
         * reply instantaneously without unnecessary deep thinking, while heavy engineering/math
         * prompts automatically scale up reasoning depth.
         */
        fun classifyQueryWeight(prompt: String, hasAttachment: Boolean): QueryWeight {
            if (hasAttachment) return QueryWeight.MEDIUM
            val clean = prompt.trim().lowercase()
            val words = clean.split(Regex("\\s+")).filter { it.isNotBlank() }

            val heavyKeywords = listOf(
                "architect", "architecture", "debug", "stacktrace", "exception", "refactor",
                "optimize", "algorithm", "proof", "theorem", "security audit", "threat model",
                "system design", "migration", "benchmark", "compare in detail", "step by step",
                "implement", "full code", "mcp server", "owasp", "database schema", "coroutine",
            )
            if (clean.length >= 260 || words.size >= 45 || clean.contains("```") || heavyKeywords.any { clean.contains(it) }) {
                return QueryWeight.HEAVY
            }

            val casualGreetings = setOf(
                "hi", "hii", "hello", "hey", "heyy", "yo", "sup", "namaste", "namaskar",
                "good morning", "good afternoon", "good evening", "how are you", "thanks",
                "thank you", "ok", "okay", "bye", "test", "ping", "k cha", "k xa", "kasto xa",
                "हाई", "हेलो", "नमस्ते", "हाई हेलो", "के छ",
            )
            if (clean in casualGreetings || (words.size <= 5 && clean.length <= 36 && !clean.contains("code"))) {
                return QueryWeight.LIGHT
            }

            return QueryWeight.MEDIUM
        }
    }

    private fun buildModel(
        modelName: String,
        level: ThinkingLevel,
        systemInstructionText: String? = null,
    ): GenerativeModel {
        val safeModelName = normalizeSupportedModelId(modelName)
        // Enforce SDK-supported ThinkingLevel per model (never MINIMAL on hydrogen/3.8-flash)
        val safeLevel = when {
            safeModelName == MODEL_FAST_FALLBACK -> level
            level == ThinkingLevel.MINIMAL -> ThinkingLevel.LOW
            else -> level
        }
        val sysContent = systemInstructionText?.takeIf { it.isNotBlank() }?.let {
            content { text(it) }
        }
        return Firebase.ai.generativeModel(
            modelName = safeModelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = safeLevel
                }
            },
            systemInstruction = sysContent
        )
    }

    private fun normalizeSupportedModelId(requested: String): String = when (requested) {
        MODEL_FAST_FALLBACK -> MODEL_FAST_FALLBACK
        MODEL_FLASH_ALT -> MODEL_FLASH_ALT
        MODEL_GENERAL_PRIMARY -> MODEL_GENERAL_PRIMARY
        else -> MODEL_GENERAL_PRIMARY
    }

    private val defaultGeneralPrimaryModel by lazy {
        buildModel(MODEL_GENERAL_PRIMARY, ThinkingLevel.LOW)
    }

    private val defaultFastFallbackModel by lazy {
        buildModel(MODEL_FAST_FALLBACK, ThinkingLevel.MINIMAL)
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }
        return false
    }

    /**
     * Streams tokens from Gemini using adaptive query-weight thinking & automatic failover
     * from `gemini-4-hydrogen` (LOW/MEDIUM) to `gemini-3.5-flash-lite` (MINIMAL).
     */
    fun streamChat(
        prompt: String,
        history: List<ChatTurn> = emptyList(),
        systemInstruction: String? = null,
        requestedModelId: String = MODEL_GENERAL_PRIMARY,
        highThinking: Boolean = false,
        attachedImage: Bitmap? = null,
    ): Flow<String> = flow {
        val weight = classifyQueryWeight(prompt, hasAttachment = attachedImage != null)

        // Adaptive selection: light conversational messages reply instantaneously unless user explicitly picked a specific non-fast model with deep reasoning
        val primaryName: String
        val primaryLevel: ThinkingLevel
        val primaryTimeoutMs: Long

        when {
            requestedModelId == MODEL_FAST_FALLBACK -> {
                primaryName = MODEL_FAST_FALLBACK
                primaryLevel = ThinkingLevel.MINIMAL
                primaryTimeoutMs = PRIMARY_TIMEOUT_MS
            }
            !highThinking && weight == QueryWeight.LIGHT && requestedModelId == MODEL_GENERAL_PRIMARY -> {
                primaryName = MODEL_FAST_FALLBACK
                primaryLevel = ThinkingLevel.MINIMAL
                primaryTimeoutMs = PRIMARY_TIMEOUT_MS
            }
            highThinking && weight == QueryWeight.HEAVY -> {
                primaryName = normalizeSupportedModelId(requestedModelId)
                primaryLevel = if (primaryName == MODEL_FAST_FALLBACK) ThinkingLevel.LOW else ThinkingLevel.MEDIUM
                primaryTimeoutMs = DEEP_REASONING_TIMEOUT_MS
            }
            else -> {
                primaryName = normalizeSupportedModelId(requestedModelId)
                primaryLevel = if (primaryName == MODEL_FAST_FALLBACK) ThinkingLevel.MINIMAL else ThinkingLevel.LOW
                primaryTimeoutMs = PRIMARY_TIMEOUT_MS
            }
        }

        val historyContents: List<Content> = history.map { turn ->
            val geminiRole = if (turn.role == "assistant" || turn.role == "model") "model" else "user"
            content(geminiRole) { text(turn.text) }
        }

        val userContent = content("user") {
            if (attachedImage != null) {
                image(attachedImage)
            }
            text(prompt)
        }

        val primaryModel = when {
            systemInstruction.isNullOrBlank() && primaryName == MODEL_GENERAL_PRIMARY && primaryLevel == ThinkingLevel.LOW -> defaultGeneralPrimaryModel
            systemInstruction.isNullOrBlank() && primaryName == MODEL_FAST_FALLBACK && primaryLevel == ThinkingLevel.MINIMAL -> defaultFastFallbackModel
            else -> buildModel(primaryName, primaryLevel, systemInstruction)
        }
        val fallbackModel = if (systemInstruction.isNullOrBlank()) {
            defaultFastFallbackModel
        } else {
            buildModel(MODEL_FAST_FALLBACK, ThinkingLevel.MINIMAL, systemInstruction)
        }

        var emittedPrimary = false
        try {
            withTimeout(primaryTimeoutMs) {
                val chat = primaryModel.startChat(history = historyContents)
                chat.sendMessageStream(userContent).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        emittedPrimary = true
                        emit(delta)
                    }
                }
            }
            if (emittedPrimary) return@flow
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            if (emittedPrimary) throw e
            Log.w(TAG, "Primary Gemini model ($primaryName) timed out; failing over to $MODEL_FAST_FALLBACK", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (emittedPrimary || !isTransientAiFailure(e)) {
                Log.e(TAG, "Primary Gemini generation failed ($primaryName)", e)
                throw e
            }
            Log.w(TAG, "Primary Gemini transient error; failing over to $MODEL_FAST_FALLBACK", e)
        }

        // Failover attempt on gemini-3.5-flash-lite (or secondary attempt if already on flash-lite)
        withTimeout(FALLBACK_TIMEOUT_MS) {
            val chat = fallbackModel.startChat(history = historyContents)
            chat.sendMessageStream(userContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) emit(delta)
            }
        }
    }

    /**
     * Collects full response for non-streaming operations (such as workflow nodes or local server relay).
     */
    suspend fun generateFull(
        prompt: String,
        history: List<ChatTurn> = emptyList(),
        systemInstruction: String? = null,
        requestedModelId: String = MODEL_GENERAL_PRIMARY,
        highThinking: Boolean = false,
        attachedImage: Bitmap? = null,
    ): String {
        val sb = StringBuilder()
        streamChat(
            prompt = prompt,
            history = history,
            systemInstruction = systemInstruction,
            requestedModelId = requestedModelId,
            highThinking = highThinking,
            attachedImage = attachedImage,
        ).collect { sb.append(it) }
        return sb.toString()
    }

    /**
     * Live Level-4 inference verification for Model Hub validation dashboard.
     * Returns latency in milliseconds if the model genuinely responds.
     */
    suspend fun validateModelLive(modelId: String): Result<Long> {
        val startMs = System.currentTimeMillis()
        return try {
            val safeId = normalizeSupportedModelId(modelId)
            val level = if (safeId == MODEL_FAST_FALLBACK) ThinkingLevel.MINIMAL else ThinkingLevel.LOW
            val model = buildModel(safeId, level)
            val text = withTimeout(PRIMARY_TIMEOUT_MS) {
                val sb = StringBuilder()
                model.generateContentStream("Reply with exactly: OK").collect { chunk ->
                    if (!chunk.text.isNullOrEmpty()) sb.append(chunk.text)
                }
                sb.toString()
            }
            if (text.isBlank()) {
                Result.failure(IllegalStateException("Empty validation response from $safeId"))
            } else {
                Result.success((System.currentTimeMillis() - startMs).coerceAtLeast(1L))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Live validation failed for $modelId", e)
            Result.failure(e)
        }
    }
}
