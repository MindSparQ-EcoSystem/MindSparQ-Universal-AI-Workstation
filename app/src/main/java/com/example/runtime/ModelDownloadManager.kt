package com.example.runtime

import android.content.Context
import android.os.StatFs
import com.example.data.local.DownloadEntity
import com.example.data.local.LocalModelEntity
import com.example.data.local.MindSparqDao
import com.example.security.SecureKeyVault
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

data class HfGgufRepoSummary(
    val repoId: String,
    val author: String,
    val downloads: Long,
    val likes: Int,
    val license: String,
    val gated: Boolean,
    val parameterLabel: String = "Unknown",
    val isUncensored: Boolean = false,
    val ggufFiles: List<HfGgufFileOption> = emptyList(),
    val minSizeBytes: Long = 0L,
    val maxSizeBytes: Long = 0L,
    val tags: List<String> = emptyList(),
)

data class HfGgufFileOption(
    val repoId: String,
    val fileName: String,
    val sizeBytes: Long,
    val quantization: String,
    val downloadUrl: String,
    val expectedSha256: String?,
)

data class ActiveTransferTelemetry(
    val downloadId: String,
    val displayName: String,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long,
    val etaSeconds: Long,
    val supportsRangeResume: Boolean,
    val parallelStreams: Int,
    val phaseLabel: String, // CONNECTING, RESOLVING, TURBO 4× STREAM, STREAMING, MERGING, VERIFYING SHA-256
) {
    val percent: Int
        get() = if (totalBytes > 0L) ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100) else 0
}

/**
 * Real Hugging Face Hub GGUF search + high-speed multi-connection (4× Turbo HTTP Range)
 * background resumable downloader using instant per-stream `.p0..p3` files (zero FUSE
 * pre-allocation stall), stable canonical URL persistence (never caches expiring CDN redirect
 * URLs), live Hugging Face repo/file auto-resolution on 401/404, optional encrypted HF token
 * support for gated repos, instant OkHttp socket cancellation on Pause/Cancel, and race-free
 * deletion of cancelled items. Performs zero client-side censorship filtering.
 */
class ModelDownloadManager(
    private val context: Context,
    private val dao: MindSparqDao,
    private val keyVault: SecureKeyVault,
) {
    private val downloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val activeCalls = ConcurrentHashMap<String, CopyOnWriteArrayList<Call>>()
    private val pausedIds = ConcurrentHashMap.newKeySet<String>()
    private val cancelledIds = ConcurrentHashMap.newKeySet<String>()

    private val _telemetry = MutableStateFlow<Map<String, ActiveTransferTelemetry>>(emptyMap())
    val telemetry: StateFlow<Map<String, ActiveTransferTelemetry>> = _telemetry.asStateFlow()

    val modelsDirectory: File
        get() = File(context.getExternalFilesDir(null) ?: context.filesDir, "gguf_models").apply {
            if (!exists()) mkdirs()
        }

    private fun readHfToken(): String? {
        val raw = keyVault.readSecret(SecureKeyVault.KEY_HUGGINGFACE_TOKEN)?.trim()
        if (raw.isNullOrBlank()) return null
        return raw.removePrefix("Bearer ").removePrefix("bearer ").trim().takeIf { it.isNotBlank() }
    }

    private fun buildRequestBuilder(url: String): Request.Builder {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", "MindSparQ-Android/1.0")
        // Attach optional HF Bearer token strictly on huggingface.co hosts.
        // OkHttp automatically strips Authorization on cross-host redirects to XetHub/S3 CDNs.
        val token = readHfToken()
        if (!token.isNullOrBlank() && url.startsWith("https://huggingface.co/", ignoreCase = true)) {
            builder.header("Authorization", "Bearer $token")
        }
        return builder
    }

    private fun registerCall(downloadId: String, call: Call) {
        activeCalls.computeIfAbsent(downloadId) { CopyOnWriteArrayList() }.add(call)
    }

    private fun unregisterCall(downloadId: String, call: Call) {
        activeCalls[downloadId]?.remove(call)
    }

    private fun cancelActiveCalls(downloadId: String) {
        activeCalls.remove(downloadId)?.forEach { call ->
            runCatching { call.cancel() }
        }
    }

    suspend fun searchHuggingFaceGguf(query: String): Result<List<HfGgufRepoSummary>> = withContext(Dispatchers.IO) {
        runCatching {
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            val url = "https://huggingface.co/api/models?search=$encoded&filter=gguf&sort=downloads&direction=-1&limit=12"
            val req = buildRequestBuilder(url).header("Accept", "application/json").build()
            val baseRepos = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("Hugging Face search HTTP ${resp.code}")
                val arr = JSONArray(resp.body?.string().orEmpty())
                val paramRegex = Regex("(?i)(\\d+(?:\\.\\d+)?[bBmM])(?![a-zA-Z])")
                val uncensoredKeywords = listOf(
                    "uncensor", "abliterat", "dolphin", "hermes", "unfilter",
                    "heretic", "obliterat", "darkidol", "lexi", "venice"
                )
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                        val tagsArr = obj.optJSONArray("tags")
                        var license = "See repo"
                        val tagList = mutableListOf<String>()
                        if (tagsArr != null) {
                            for (t in 0 until tagsArr.length()) {
                                val tag = tagsArr.optString(t)
                                tagList.add(tag)
                                if (tag.startsWith("license:")) {
                                    license = tag.removePrefix("license:")
                                }
                            }
                        }
                        val gatedAny = obj.opt("gated")
                        val isGated = gatedAny != null && gatedAny != false && gatedAny.toString() != "false"
                        val paramLabel = paramRegex.find(id)?.value?.uppercase() ?: "GGUF"
                        val combinedText = (id + " " + tagList.joinToString(" ")).lowercase()
                        val isUncensored = uncensoredKeywords.any { combinedText.contains(it) }
                        add(
                            HfGgufRepoSummary(
                                repoId = id,
                                author = id.substringBefore('/', "community"),
                                downloads = obj.optLong("downloads", 0L),
                                likes = obj.optInt("likes", 0),
                                license = license,
                                gated = isGated,
                                parameterLabel = paramLabel,
                                isUncensored = isUncensored,
                                tags = tagList.take(8),
                            )
                        )
                    }
                }
            }

            val hasToken = !readHfToken().isNullOrBlank()
            val enriched = coroutineScope {
                baseRepos.map { repo ->
                    async(Dispatchers.IO) {
                        val files = listRepoGgufFiles(repo.repoId).getOrDefault(emptyList())
                        val nonZeroSizes = files.map { it.sizeBytes }.filter { it > 0L }
                        repo.copy(
                            ggufFiles = files,
                            minSizeBytes = nonZeroSizes.minOrNull() ?: 0L,
                            maxSizeBytes = nonZeroSizes.maxOrNull() ?: 0L,
                        )
                    }
                }.awaitAll()
            }
            // Show open (non-gated) repos with real GGUF files first when no HF token is configured
            if (hasToken) {
                enriched.sortedByDescending { it.ggufFiles.isNotEmpty() }
            } else {
                enriched.sortedWith(
                    compareBy<HfGgufRepoSummary> { it.gated }
                        .thenByDescending { it.ggufFiles.isNotEmpty() }
                        .thenByDescending { it.downloads }
                )
            }
        }
    }

    suspend fun listRepoGgufFiles(repoId: String): Result<List<HfGgufFileOption>> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "https://huggingface.co/api/models/$repoId?blobs=true"
            val req = buildRequestBuilder(url).header("Accept", "application/json").build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("Hugging Face repo HTTP ${resp.code}")
                val obj = JSONObject(resp.body?.string().orEmpty())
                val siblings = obj.optJSONArray("siblings") ?: JSONArray()
                val quantRegex = Regex("(Q[2-8]_[01K](?:_[SML]|_XL)?|IQ[1-4]_[A-Z]+|F16|BF16)", RegexOption.IGNORE_CASE)
                buildList {
                    for (i in 0 until siblings.length()) {
                        val s = siblings.optJSONObject(i) ?: continue
                        val fileName = s.optString("rfilename")
                        if (!fileName.endsWith(".gguf", ignoreCase = true)) continue
                        // Skip split multi-shard mmproj/part files unless nothing else exists
                        if (fileName.contains("mmproj", ignoreCase = true)) continue
                        val lfs = s.optJSONObject("lfs")
                        val size = lfs?.optLong("size", 0L)?.takeIf { it > 0L } ?: s.optLong("size", 0L)
                        val sha256 = lfs?.optString("sha256", "")?.takeIf { it.isNotBlank() }
                        val quant = quantRegex.find(fileName)?.value?.uppercase() ?: "GGUF"
                        val encodedPath = fileName.split('/').joinToString("/") { seg ->
                            URLEncoder.encode(seg, "UTF-8").replace("+", "%20")
                        }
                        add(
                            HfGgufFileOption(
                                repoId = repoId,
                                fileName = fileName,
                                sizeBytes = size,
                                quantization = quant,
                                downloadUrl = "https://huggingface.co/$repoId/resolve/main/$encodedPath",
                                expectedSha256 = sha256,
                            )
                        )
                    }
                }.sortedBy { it.sizeBytes }
            }
        }
    }

    private data class RepoMetaCheck(
        val exists: Boolean,
        val gated: Boolean,
        val httpCode: Int,
    )

    private fun checkHfRepoMeta(repoId: String): RepoMetaCheck {
        return runCatching {
            val url = "https://huggingface.co/api/models/$repoId"
            val req = buildRequestBuilder(url).header("Accept", "application/json").build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    RepoMetaCheck(exists = false, gated = false, httpCode = resp.code)
                } else {
                    val obj = JSONObject(resp.body?.string().orEmpty())
                    val gatedAny = obj.opt("gated")
                    val isGated = gatedAny != null && gatedAny != false && gatedAny.toString() != "false"
                    RepoMetaCheck(exists = true, gated = isGated, httpCode = resp.code)
                }
            }
        }.getOrElse { RepoMetaCheck(exists = false, gated = false, httpCode = 0) }
    }

    private data class ParsedHfUrl(
        val repoId: String,
        val fileName: String,
        val desiredQuant: String?,
    )

    private fun parseHfResolveUrl(url: String): ParsedHfUrl? {
        val regex = Regex("^https://huggingface\\.co/([^/]+/[^/]+)/resolve/[^/]+/(.+?)(?:\\?.*)?$", RegexOption.IGNORE_CASE)
        val match = regex.find(url.trim()) ?: return null
        val repoId = match.groupValues[1]
        val fileName = match.groupValues[2]
        val quantRegex = Regex("(Q[2-8]_[01K](?:_[SML]|_XL)?|IQ[1-4]_[A-Z]+|F16|BF16)", RegexOption.IGNORE_CASE)
        val desiredQuant = quantRegex.find(fileName)?.value?.uppercase()
        return ParsedHfUrl(repoId = repoId, fileName = fileName, desiredQuant = desiredQuant)
    }

    private fun pickBestMatchingGguf(files: List<HfGgufFileOption>, desiredQuant: String?): HfGgufFileOption? {
        if (files.isEmpty()) return null
        if (!desiredQuant.isNullOrBlank()) {
            files.firstOrNull { it.quantization.equals(desiredQuant, ignoreCase = true) }?.let { return it }
        }
        val preferredOrder = listOf("Q4_K_M", "IQ4_XS", "Q4_K_S", "Q4_0", "Q5_K_M", "Q3_K_M", "Q4_K_L")
        for (q in preferredOrder) {
            files.firstOrNull { it.quantization.equals(q, ignoreCase = true) }?.let { return it }
        }
        return files.firstOrNull { it.sizeBytes > 0L } ?: files.first()
    }

    /**
     * Live self-healing resolver: if a Hugging Face repo filename has different casing/punctuation
     * or if an older curated repo was moved/renamed, resolves a real live open GGUF URL from
     * Hugging Face API automatically. Returns null if the repo is genuinely gated and needs a token.
     */
    private suspend fun tryAutoResolveHfFile(
        parsed: ParsedHfUrl,
        allowCrossRepoFallback: Boolean,
    ): HfGgufFileOption? {
        // Step 1: Query exact live file list inside the same repo
        val repoFiles = listRepoGgufFiles(parsed.repoId).getOrDefault(emptyList())
        if (repoFiles.isNotEmpty()) {
            val meta = checkHfRepoMeta(parsed.repoId)
            if (!meta.gated || !readHfToken().isNullOrBlank()) {
                return pickBestMatchingGguf(repoFiles, parsed.desiredQuant)
            }
            // Repo is genuinely gated and user has no token
            if (!allowCrossRepoFallback) return null
        }

        // Step 2: Check if the repo exists and is simply gated
        val meta = checkHfRepoMeta(parsed.repoId)
        if (meta.exists && meta.gated && readHfToken().isNullOrBlank() && !allowCrossRepoFallback) {
            return null
        }

        // Step 3: Repo was renamed/missing (or cross-repo fallback allowed) -> find open GGUF mirror on HF
        val repoShortName = parsed.repoId.substringAfter('/')
            .removeSuffix("-GGUF")
            .removeSuffix("-gguf")
            .replace('-', ' ')
            .replace('_', ' ')
            .trim()
        val searchQueries = listOfNotNull(
            "$repoShortName GGUF",
            repoShortName.replace("abliterated", "uncensored", ignoreCase = true)
                .takeIf { !it.equals(repoShortName, ignoreCase = true) }?.let { "$it GGUF" },
            repoShortName.split(' ').take(3).joinToString(" ").takeIf { it.isNotBlank() }?.let { "$it GGUF" },
        ).distinct()

        for (q in searchQueries) {
            val candidates = searchHuggingFaceGguf(q).getOrDefault(emptyList())
            val openMatch = candidates.firstOrNull { !it.gated && it.ggufFiles.isNotEmpty() }
            if (openMatch != null) {
                val chosen = pickBestMatchingGguf(openMatch.ggufFiles, parsed.desiredQuant)
                if (chosen != null) return chosen
            }
        }
        return null
    }

    fun startOrResumeDownload(
        @Suppress("UNUSED_PARAMETER") scope: CoroutineScope,
        displayName: String,
        sourceUrl: String,
        expectedTotalBytes: Long = 0L,
        expectedSha256: String? = null,
        license: String = "Unspecified",
        existingDownloadId: String? = null,
        autoResolveOpenFallback: Boolean = false,
    ) {
        val downloadId = existingDownloadId ?: UUID.randomUUID().toString()
        if (activeJobs[downloadId]?.isActive == true) return

        pausedIds.remove(downloadId)
        cancelledIds.remove(downloadId)

        var activeDisplayName = displayName
        var canonicalSourceUrl = sourceUrl.trim()
        var activeExpectedSha = expectedSha256

        fun safeFileFor(name: String): Pair<String, File> {
            val safe = name.substringAfterLast('/')
                .replace(Regex("[^a-zA-Z0-9._-]"), "_")
                .let { if (it.endsWith(".gguf", ignoreCase = true)) it else "$it.gguf" }
            return safe to File(modelsDirectory, safe)
        }

        var (safeFileName, targetFile) = safeFileFor(activeDisplayName)
        val initialSaved = readSavedDownloadedBytes(targetFile, numStreams = 4)

        emitTelemetry(
            ActiveTransferTelemetry(
                downloadId = downloadId,
                displayName = activeDisplayName,
                downloadedBytes = initialSaved,
                totalBytes = expectedTotalBytes,
                speedBytesPerSec = 0L,
                etaSeconds = 0L,
                supportsRangeResume = true,
                parallelStreams = 4,
                phaseLabel = "CONNECTING",
            )
        )
        ModelDownloadForegroundService.ensureStarted(context)

        val job = downloadScope.launch {
            var resolvedTotalBytes = expectedTotalBytes
            try {
                dao.upsertDownload(
                    DownloadEntity(
                        id = downloadId,
                        modelId = safeFileName.removeSuffix(".gguf"),
                        displayName = activeDisplayName,
                        sourceUrl = canonicalSourceUrl,
                        destinationPath = targetFile.absolutePath,
                        totalBytes = resolvedTotalBytes,
                        downloadedBytes = initialSaved,
                        status = "DOWNLOADING",
                        errorMessage = null,
                    )
                )

                // 1. Probe remote file (with automatic Hugging Face live file & open-repo self-healing on 401/404)
                val probe = try {
                    probeRemoteFile(downloadId, canonicalSourceUrl, expectedTotalBytes)
                } catch (probeErr: HttpStatusException) {
                    if ((probeErr.code == 401 || probeErr.code == 403 || probeErr.code == 404) &&
                        canonicalSourceUrl.startsWith("https://huggingface.co/", ignoreCase = true)
                    ) {
                        val parsed = parseHfResolveUrl(canonicalSourceUrl)
                        if (parsed != null) {
                            emitTelemetry(
                                ActiveTransferTelemetry(
                                    downloadId = downloadId,
                                    displayName = activeDisplayName,
                                    downloadedBytes = initialSaved,
                                    totalBytes = resolvedTotalBytes,
                                    speedBytesPerSec = 0L,
                                    etaSeconds = 0L,
                                    supportsRangeResume = true,
                                    parallelStreams = 4,
                                    phaseLabel = "RESOLVING OPEN REPO",
                                )
                            )
                            val resolved = tryAutoResolveHfFile(
                                parsed = parsed,
                                allowCrossRepoFallback = autoResolveOpenFallback || probeErr.code == 401 || probeErr.code == 404,
                            )
                            if (resolved != null && !resolved.downloadUrl.equals(canonicalSourceUrl, ignoreCase = true)) {
                                canonicalSourceUrl = resolved.downloadUrl
                                activeDisplayName = resolved.fileName.substringAfterLast('/')
                                activeExpectedSha = resolved.expectedSha256 ?: activeExpectedSha
                                if (resolved.sizeBytes > 0L) resolvedTotalBytes = resolved.sizeBytes
                                val updatedPair = safeFileFor(activeDisplayName)
                                if (updatedPair.second.absolutePath != targetFile.absolutePath) {
                                    deleteAllTransferFiles(targetFile)
                                    safeFileName = updatedPair.first
                                    targetFile = updatedPair.second
                                }
                                dao.upsertDownload(
                                    DownloadEntity(
                                        id = downloadId,
                                        modelId = safeFileName.removeSuffix(".gguf"),
                                        displayName = activeDisplayName,
                                        sourceUrl = canonicalSourceUrl,
                                        destinationPath = targetFile.absolutePath,
                                        totalBytes = resolvedTotalBytes,
                                        downloadedBytes = readSavedDownloadedBytes(targetFile, numStreams = 4),
                                        status = "DOWNLOADING",
                                        errorMessage = null,
                                    )
                                )
                                probeRemoteFile(downloadId, canonicalSourceUrl, resolvedTotalBytes)
                            } else {
                                throw buildFriendlyHttpException(probeErr, parsed)
                            }
                        } else {
                            throw buildFriendlyHttpException(probeErr, null)
                        }
                    } else {
                        throw buildFriendlyHttpException(probeErr, parseHfResolveUrl(canonicalSourceUrl))
                    }
                }

                if (downloadId in cancelledIds || downloadId in pausedIds) throw CancellationException("Transfer stopped")
                resolvedTotalBytes = probe.totalBytes.coerceAtLeast(resolvedTotalBytes)

                // 2. Disk-space pre-check
                val statFs = StatFs(modelsDirectory.path)
                val freeBytes = statFs.availableBytes
                val alreadyOnDisk = readSavedDownloadedBytes(targetFile, numStreams = 4)
                val additionalNeeded = (resolvedTotalBytes - alreadyOnDisk).coerceAtLeast(0L)
                if (resolvedTotalBytes > 0L && freeBytes < additionalNeeded + 256L * 1024L * 1024L) {
                    val errMsg = "Insufficient storage: need ${(resolvedTotalBytes / (1024 * 1024))} MB (+256 MB buffer), have ${(freeBytes / (1024 * 1024))} MB free."
                    dao.upsertDownload(
                        DownloadEntity(
                            id = downloadId,
                            modelId = safeFileName.removeSuffix(".gguf"),
                            displayName = activeDisplayName,
                            sourceUrl = canonicalSourceUrl,
                            destinationPath = targetFile.absolutePath,
                            totalBytes = resolvedTotalBytes,
                            downloadedBytes = alreadyOnDisk,
                            status = "FAILED",
                            errorMessage = errMsg,
                        )
                    )
                    return@launch
                }

                // 3. Try 4× Turbo Parallel Part-File Engine using canonicalSourceUrl (fresh CDN redirect per stream,
                //    never persisting expiring CDN URLs into SQLite!), with automatic single-stream fallback.
                val useTurbo = probe.supportsRange && resolvedTotalBytes >= 8L * 1024L * 1024L
                val finalBytes: Long = if (useTurbo) {
                    try {
                        downloadTurboPartFiles(
                            downloadId = downloadId,
                            displayName = activeDisplayName,
                            safeFileName = safeFileName,
                            canonicalSourceUrl = canonicalSourceUrl,
                            targetFile = targetFile,
                            totalBytes = resolvedTotalBytes,
                            numStreams = 4,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (downloadId in cancelledIds || downloadId in pausedIds) throw CancellationException("Stopped")
                        deletePartFiles(targetFile)
                        downloadSingleStreamResumable(
                            downloadId = downloadId,
                            displayName = activeDisplayName,
                            safeFileName = safeFileName,
                            canonicalSourceUrl = canonicalSourceUrl,
                            targetFile = targetFile,
                            expectedTotalBytes = resolvedTotalBytes,
                        )
                    }
                } else {
                    downloadSingleStreamResumable(
                        downloadId = downloadId,
                        displayName = activeDisplayName,
                        safeFileName = safeFileName,
                        canonicalSourceUrl = canonicalSourceUrl,
                        targetFile = targetFile,
                        expectedTotalBytes = resolvedTotalBytes,
                    )
                }

                if (downloadId in cancelledIds || downloadId in pausedIds) throw CancellationException("Transfer stopped")

                // 4. Verify GGUF binary header & SHA-256
                emitTelemetry(
                    ActiveTransferTelemetry(
                        downloadId = downloadId,
                        displayName = activeDisplayName,
                        downloadedBytes = finalBytes,
                        totalBytes = finalBytes,
                        speedBytesPerSec = 0L,
                        etaSeconds = 0L,
                        supportsRangeResume = probe.supportsRange,
                        parallelStreams = if (useTurbo) 4 else 1,
                        phaseLabel = "VERIFYING SHA-256",
                    )
                )
                dao.upsertDownload(
                    DownloadEntity(
                        id = downloadId,
                        modelId = safeFileName.removeSuffix(".gguf"),
                        displayName = activeDisplayName,
                        sourceUrl = canonicalSourceUrl,
                        destinationPath = targetFile.absolutePath,
                        totalBytes = finalBytes,
                        downloadedBytes = finalBytes,
                        status = "VERIFYING",
                    )
                )

                val inspection = GgufMetadataParser.inspectFile(targetFile, computeChecksum = true)
                val shaStatus = when {
                    !activeExpectedSha.isNullOrBlank() && inspection.sha256Checksum.equals(activeExpectedSha, ignoreCase = true) -> "VERIFIED"
                    !activeExpectedSha.isNullOrBlank() -> "MISMATCH"
                    inspection.sha256Checksum.isNotBlank() -> "COMPUTED"
                    else -> "PENDING"
                }

                if (!inspection.isValidGguf) {
                    dao.upsertDownload(
                        DownloadEntity(
                            id = downloadId,
                            modelId = safeFileName.removeSuffix(".gguf"),
                            displayName = activeDisplayName,
                            sourceUrl = canonicalSourceUrl,
                            destinationPath = targetFile.absolutePath,
                            totalBytes = finalBytes,
                            downloadedBytes = finalBytes,
                            status = "FAILED",
                            checksumStatus = shaStatus,
                            errorMessage = inspection.errorMessage ?: "Downloaded file is not a valid GGUF binary."
                        )
                    )
                    return@launch
                }

                dao.upsertLocalModel(
                    LocalModelEntity(
                        id = UUID.randomUUID().toString(),
                        modelId = inspection.modelName.lowercase().replace(Regex("[^a-z0-9._-]"), "-"),
                        displayName = inspection.modelName,
                        architecture = inspection.architecture,
                        quantization = inspection.quantization,
                        contextLength = inspection.contextLength,
                        fileUri = targetFile.toURI().toString(),
                        internalPath = targetFile.absolutePath,
                        fileSizeBytes = targetFile.length(),
                        checksumSha256 = inspection.sha256Checksum,
                        runtimeId = "llama.cpp",
                        loadStatus = "READY",
                        license = if (inspection.license != "Unspecified") inspection.license else license,
                        sourceUrl = canonicalSourceUrl,
                    )
                )

                if (downloadId !in cancelledIds) {
                    dao.upsertDownload(
                        DownloadEntity(
                            id = downloadId,
                            modelId = inspection.modelName,
                            displayName = activeDisplayName,
                            sourceUrl = canonicalSourceUrl,
                            destinationPath = targetFile.absolutePath,
                            totalBytes = targetFile.length(),
                            downloadedBytes = targetFile.length(),
                            status = "COMPLETED",
                            checksumStatus = shaStatus,
                        )
                    )
                }
            } catch (e: CancellationException) {
                withContext(NonCancellable) {
                    if (downloadId in cancelledIds) {
                        deleteAllTransferFiles(targetFile)
                        dao.deleteDownload(downloadId)
                    } else {
                        val saved = readSavedDownloadedBytes(targetFile, numStreams = 4)
                        dao.upsertDownload(
                            DownloadEntity(
                                id = downloadId,
                                modelId = safeFileName.removeSuffix(".gguf"),
                                displayName = activeDisplayName,
                                sourceUrl = canonicalSourceUrl,
                                destinationPath = targetFile.absolutePath,
                                totalBytes = resolvedTotalBytes.coerceAtLeast(saved),
                                downloadedBytes = saved,
                                status = "PAUSED",
                                errorMessage = null,
                            )
                        )
                    }
                }
                throw e
            } catch (e: Exception) {
                withContext(NonCancellable) {
                    if (downloadId in cancelledIds) {
                        deleteAllTransferFiles(targetFile)
                        dao.deleteDownload(downloadId)
                    } else if (downloadId in pausedIds) {
                        val saved = readSavedDownloadedBytes(targetFile, numStreams = 4)
                        dao.upsertDownload(
                            DownloadEntity(
                                id = downloadId,
                                modelId = safeFileName.removeSuffix(".gguf"),
                                displayName = activeDisplayName,
                                sourceUrl = canonicalSourceUrl,
                                destinationPath = targetFile.absolutePath,
                                totalBytes = resolvedTotalBytes.coerceAtLeast(saved),
                                downloadedBytes = saved,
                                status = "PAUSED",
                                errorMessage = null,
                            )
                        )
                    } else {
                        val saved = readSavedDownloadedBytes(targetFile, numStreams = 4)
                        dao.upsertDownload(
                            DownloadEntity(
                                id = downloadId,
                                modelId = safeFileName.removeSuffix(".gguf"),
                                displayName = activeDisplayName,
                                sourceUrl = canonicalSourceUrl,
                                destinationPath = targetFile.absolutePath,
                                totalBytes = resolvedTotalBytes.coerceAtLeast(saved),
                                downloadedBytes = saved,
                                status = "FAILED",
                                errorMessage = e.localizedMessage ?: "Connection interrupted — tap Resume to continue."
                            )
                        )
                    }
                }
            } finally {
                cancelActiveCalls(downloadId)
                activeJobs.remove(downloadId)
                _telemetry.value = _telemetry.value - downloadId
            }
        }
        activeJobs[downloadId] = job
    }

    private class HttpStatusException(val code: Int, message: String) : IOException(message)

    private fun buildFriendlyHttpException(err: HttpStatusException, parsed: ParsedHfUrl?): IllegalStateException {
        val hasToken = !readHfToken().isNullOrBlank()
        val msg = when (err.code) {
            401, 403 -> {
                val repoLabel = parsed?.repoId ?: "This repository"
                if (hasToken) {
                    "HTTP ${err.code}: $repoLabel rejected your Hugging Face token (you may need to accept its license on huggingface.co) or the file is private."
                } else {
                    "HTTP ${err.code}: $repoLabel is gated/restricted on Hugging Face. Add a free Hugging Face Token (hf_...) in Model Hub → Providers, or pick an open (non-gated) GGUF model."
                }
            }
            404 -> "HTTP 404: Model file was moved or renamed on the server. Search the model in Hugging Face Search above to pick an active file."
            429 -> "HTTP 429: Hugging Face rate-limit reached. Wait a moment and tap Fast Resume, or add a free HF Token in Providers."
            else -> "Server responded HTTP ${err.code}: ${err.message}"
        }
        return IllegalStateException(msg)
    }

    private data class RemoteProbe(
        val totalBytes: Long,
        val supportsRange: Boolean,
    )

    private fun probeRemoteFile(downloadId: String, url: String, fallbackSize: Long): RemoteProbe {
        val rangeReq = buildRequestBuilder(url)
            .header("Range", "bytes=0-0")
            .build()
        val call = client.newCall(rangeReq)
        registerCall(downloadId, call)
        try {
            call.execute().use { resp ->
                if (resp.code == 206) {
                    val contentRange = resp.header("Content-Range").orEmpty()
                    val totalFromRange = contentRange.substringAfter('/', "").toLongOrNull() ?: fallbackSize
                    return RemoteProbe(totalBytes = totalFromRange, supportsRange = true)
                }
                if (resp.isSuccessful) {
                    val len = resp.header("Content-Length")?.toLongOrNull()
                        ?: resp.body?.contentLength()?.takeIf { it > 0L }
                        ?: fallbackSize
                    val acceptsRanges = resp.header("Accept-Ranges").equals("bytes", ignoreCase = true)
                    return RemoteProbe(totalBytes = len, supportsRange = acceptsRanges)
                }
                // Some hosts reject `Range: bytes=0-0` with 400/405/416 -> fallback to HEAD
                if (resp.code == 400 || resp.code == 405 || resp.code == 416) {
                    return probeWithHead(downloadId, url, fallbackSize)
                }
                throw HttpStatusException(resp.code, resp.message)
            }
        } finally {
            unregisterCall(downloadId, call)
        }
    }

    private fun probeWithHead(downloadId: String, url: String, fallbackSize: Long): RemoteProbe {
        val headReq = buildRequestBuilder(url).head().build()
        val call = client.newCall(headReq)
        registerCall(downloadId, call)
        try {
            call.execute().use { resp ->
                if (resp.isSuccessful) {
                    val len = resp.header("Content-Length")?.toLongOrNull() ?: fallbackSize
                    val acceptsRanges = resp.header("Accept-Ranges").equals("bytes", ignoreCase = true)
                    return RemoteProbe(totalBytes = len, supportsRange = acceptsRanges)
                }
                throw HttpStatusException(resp.code, resp.message)
            }
        } finally {
            unregisterCall(downloadId, call)
        }
    }

    /**
     * Instant-start 4× parallel HTTP Range downloader writing into `.p0..p3` files.
     * Requests directly from canonicalSourceUrl so each stream receives a fresh CDN redirect
     * and Room never stores expiring signed CDN URLs.
     */
    private suspend fun downloadTurboPartFiles(
        downloadId: String,
        displayName: String,
        safeFileName: String,
        canonicalSourceUrl: String,
        targetFile: File,
        totalBytes: Long,
        numStreams: Int,
    ): Long = coroutineScope {
        val chunkSize = totalBytes / numStreams
        val parts = (0 until numStreams).map { idx ->
            val start = idx * chunkSize
            val end = if (idx == numStreams - 1) totalBytes - 1L else ((idx + 1) * chunkSize) - 1L
            val partFile = File(targetFile.parentFile, "${targetFile.name}.p$idx")
            Triple(partFile, start, end)
        }

        // If any existing part is corrupted/oversized, reset it cleanly
        parts.forEach { (partFile, start, end) ->
            val expectedLen = (end - start) + 1L
            if (partFile.exists() && partFile.length() > expectedLen) {
                runCatching { partFile.delete() }
            }
        }

        val initialCompleted = parts.sumOf { (f, _, _) -> if (f.exists()) f.length() else 0L }
        val totalDownloaded = AtomicLong(initialCompleted)
        val sessionStartBytes = initialCompleted
        val startMs = System.currentTimeMillis()
        val lastFlushMs = AtomicLong(0L)

        suspend fun flushProgress(force: Boolean = false) {
            if (downloadId in cancelledIds || downloadId in pausedIds) return
            val now = System.currentTimeMillis()
            val prev = lastFlushMs.get()
            if (!force && now - prev < 400L) return
            if (!lastFlushMs.compareAndSet(prev, now) && !force) return

            val downloaded = totalDownloaded.get().coerceAtMost(totalBytes)
            val elapsedSec = ((now - startMs) / 1000.0).coerceAtLeast(0.35)
            val sessionDelta = (downloaded - sessionStartBytes).coerceAtLeast(0L)
            val speed = (sessionDelta / elapsedSec).toLong()
            val eta = if (speed > 0L && totalBytes > downloaded) (totalBytes - downloaded) / speed else 0L

            emitTelemetry(
                ActiveTransferTelemetry(
                    downloadId = downloadId,
                    displayName = displayName,
                    downloadedBytes = downloaded,
                    totalBytes = totalBytes,
                    speedBytesPerSec = speed,
                    etaSeconds = eta,
                    supportsRangeResume = true,
                    parallelStreams = numStreams,
                    phaseLabel = "TURBO ${numStreams}× STREAM",
                )
            )
            dao.upsertDownload(
                DownloadEntity(
                    id = downloadId,
                    modelId = safeFileName.removeSuffix(".gguf"),
                    displayName = displayName,
                    sourceUrl = canonicalSourceUrl,
                    destinationPath = targetFile.absolutePath,
                    totalBytes = totalBytes,
                    downloadedBytes = downloaded,
                    status = "DOWNLOADING",
                )
            )
        }

        flushProgress(force = true)

        parts.mapIndexed { idx, (partFile, start, end) ->
            async(Dispatchers.IO) {
                val expectedLen = (end - start) + 1L
                val existingLen = if (partFile.exists()) partFile.length() else 0L
                if (existingLen >= expectedLen) return@async

                val rangeStart = start + existingLen
                val req = buildRequestBuilder(canonicalSourceUrl)
                    .header("Range", "bytes=$rangeStart-$end")
                    .build()

                val call = client.newCall(req)
                registerCall(downloadId, call)
                try {
                    call.execute().use { resp ->
                        if (resp.code != 206) {
                            throw IOException("Parallel chunk $idx rejected with HTTP ${resp.code}")
                        }
                        val stream = resp.body?.byteStream()
                            ?: throw IOException("Empty stream on chunk $idx")

                        FileOutputStream(partFile, existingLen > 0L).use { fos ->
                            val buffer = ByteArray(128 * 1024)
                            while (isActive && downloadId !in cancelledIds && downloadId !in pausedIds) {
                                val read = stream.read(buffer)
                                if (read <= 0) break
                                fos.write(buffer, 0, read)
                                totalDownloaded.addAndGet(read.toLong())
                                flushProgress(force = false)
                            }
                            fos.flush()
                        }
                    }
                } finally {
                    unregisterCall(downloadId, call)
                }
            }
        }.awaitAll()

        if (downloadId in cancelledIds || downloadId in pausedIds) {
            throw CancellationException("Stopped before merge")
        }

        emitTelemetry(
            ActiveTransferTelemetry(
                downloadId = downloadId,
                displayName = displayName,
                downloadedBytes = totalBytes,
                totalBytes = totalBytes,
                speedBytesPerSec = 0L,
                etaSeconds = 0L,
                supportsRangeResume = true,
                parallelStreams = numStreams,
                phaseLabel = "MERGING",
            )
        )
        dao.upsertDownload(
            DownloadEntity(
                id = downloadId,
                modelId = safeFileName.removeSuffix(".gguf"),
                displayName = displayName,
                sourceUrl = canonicalSourceUrl,
                destinationPath = targetFile.absolutePath,
                totalBytes = totalBytes,
                downloadedBytes = totalBytes,
                status = "MERGING",
            )
        )

        FileOutputStream(targetFile, false).use { out ->
            val buf = ByteArray(256 * 1024)
            parts.forEach { (partFile, _, _) ->
                FileInputStream(partFile).use { input ->
                    while (true) {
                        if (downloadId in cancelledIds) throw CancellationException("Cancelled during merge")
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                }
            }
            out.flush()
        }
        deletePartFiles(targetFile)
        targetFile.length()
    }

    private suspend fun downloadSingleStreamResumable(
        downloadId: String,
        displayName: String,
        safeFileName: String,
        canonicalSourceUrl: String,
        targetFile: File,
        expectedTotalBytes: Long,
    ): Long {
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.part")
        val existingBytes = if (tempFile.exists()) tempFile.length() else 0L
        val reqBuilder = buildRequestBuilder(canonicalSourceUrl)
        if (existingBytes > 0L) {
            reqBuilder.header("Range", "bytes=$existingBytes-")
        }

        val call = client.newCall(reqBuilder.build())
        registerCall(downloadId, call)
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 206) {
                    throw buildFriendlyHttpException(
                        HttpStatusException(resp.code, resp.message),
                        parseHfResolveUrl(canonicalSourceUrl),
                    )
                }
                val isPartial = resp.code == 206
                val contentLength = resp.body?.contentLength() ?: -1L
                val totalBytes = when {
                    isPartial && contentLength > 0L -> existingBytes + contentLength
                    contentLength > 0L -> contentLength
                    else -> expectedTotalBytes
                }
                val supportsRange = isPartial || resp.header("Accept-Ranges").equals("bytes", ignoreCase = true)
                val inputStream = resp.body?.byteStream()
                    ?: throw IllegalStateException("Empty download body")

                var downloaded = if (isPartial) existingBytes else 0L
                val startMs = System.currentTimeMillis()
                var lastUpdateMs = 0L

                FileOutputStream(tempFile, isPartial).use { fos ->
                    val buffer = ByteArray(128 * 1024)
                    while (downloadId !in cancelledIds && downloadId !in pausedIds) {
                        val read = inputStream.read(buffer)
                        if (read <= 0) break
                        fos.write(buffer, 0, read)
                        downloaded += read

                        val now = System.currentTimeMillis()
                        if (now - lastUpdateMs >= 400L) {
                            lastUpdateMs = now
                            val elapsedSec = ((now - startMs) / 1000.0).coerceAtLeast(0.35)
                            val sessionBytes = (downloaded - (if (isPartial) existingBytes else 0L)).coerceAtLeast(0L)
                            val speed = (sessionBytes / elapsedSec).toLong()
                            val eta = if (speed > 0L && totalBytes > downloaded) (totalBytes - downloaded) / speed else 0L

                            emitTelemetry(
                                ActiveTransferTelemetry(
                                    downloadId = downloadId,
                                    displayName = displayName,
                                    downloadedBytes = downloaded,
                                    totalBytes = totalBytes,
                                    speedBytesPerSec = speed,
                                    etaSeconds = eta,
                                    supportsRangeResume = supportsRange,
                                    parallelStreams = 1,
                                    phaseLabel = "STREAMING",
                                )
                            )
                            dao.upsertDownload(
                                DownloadEntity(
                                    id = downloadId,
                                    modelId = safeFileName.removeSuffix(".gguf"),
                                    displayName = displayName,
                                    sourceUrl = canonicalSourceUrl,
                                    destinationPath = targetFile.absolutePath,
                                    totalBytes = totalBytes,
                                    downloadedBytes = downloaded,
                                    status = "DOWNLOADING",
                                )
                            )
                        }
                    }
                    fos.flush()
                }
                if (downloadId in cancelledIds || downloadId in pausedIds) {
                    throw CancellationException("Single stream stopped")
                }
                if (targetFile.exists()) targetFile.delete()
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }
                return targetFile.length()
            }
        } finally {
            unregisterCall(downloadId, call)
        }
    }

    private fun deletePartFiles(targetFile: File) {
        val parent = targetFile.parentFile ?: return
        for (i in 0..7) {
            runCatching { File(parent, "${targetFile.name}.p$i").delete() }
        }
        runCatching { File(parent, "${targetFile.name}.msqpart").delete() }
    }

    private fun deleteAllTransferFiles(targetFile: File) {
        deletePartFiles(targetFile)
        val parent = targetFile.parentFile
        if (parent != null) {
            runCatching { File(parent, "${targetFile.name}.part").delete() }
        }
        runCatching { targetFile.delete() }
    }

    private fun readSavedDownloadedBytes(targetFile: File, numStreams: Int): Long {
        val parent = targetFile.parentFile ?: return 0L
        var partsSum = 0L
        for (i in 0 until numStreams) {
            val f = File(parent, "${targetFile.name}.p$i")
            if (f.exists()) partsSum += f.length()
        }
        if (partsSum > 0L) return partsSum
        val singlePart = File(parent, "${targetFile.name}.part")
        if (singlePart.exists()) return singlePart.length()
        return if (targetFile.exists()) targetFile.length() else 0L
    }

    private fun emitTelemetry(item: ActiveTransferTelemetry) {
        if (item.downloadId in cancelledIds || item.downloadId in pausedIds) return
        _telemetry.value = _telemetry.value + (item.downloadId to item)
    }

    fun pauseDownload(download: DownloadEntity) {
        pausedIds.add(download.id)
        cancelledIds.remove(download.id)
        cancelActiveCalls(download.id)
        activeJobs[download.id]?.cancel()
        activeJobs.remove(download.id)
        _telemetry.value = _telemetry.value - download.id
        downloadScope.launch {
            val target = File(download.destinationPath)
            val saved = readSavedDownloadedBytes(target, numStreams = 4).coerceAtLeast(download.downloadedBytes)
            dao.upsertDownload(
                download.copy(
                    downloadedBytes = saved,
                    status = "PAUSED",
                    errorMessage = null,
                )
            )
        }
    }

    suspend fun cancelAndDeleteDownload(download: DownloadEntity) = withContext(Dispatchers.IO) {
        cancelledIds.add(download.id)
        pausedIds.remove(download.id)
        cancelActiveCalls(download.id)
        val job = activeJobs.remove(download.id)
        job?.cancel()
        _telemetry.value = _telemetry.value - download.id
        if (job != null) {
            withTimeoutOrNull(1500L) { job.join() }
        }
        deleteAllTransferFiles(File(download.destinationPath))
        dao.deleteDownload(download.id)
    }
}
