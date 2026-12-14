package com.example.hardware

/**
 * Hardware-matched model compatibility and Colibri performance advisor.
 * Evaluates exact GGUF file sizes against live device RAM, CPU cores, ABI, Vulkan,
 * storage space, and Colibri optimization settings (mmap, quantized KV cache, Flash Attention,
 * speculative decoding, and layer offloading).
 *
 * Includes open-weight general, coding, reasoning, small-fast, and uncensored/abliterated
 * community GGUF models without artificial client-side censorship filtering.
 */
enum class DeviceFitTier(
    val label: String,
    val shortBadge: String,
) {
    BEST_FAST("Best & Fast for This Device", "BEST & FAST"),
    COMPATIBLE("Compatible · Balanced", "GOOD FIT"),
    COLIBRI_NEEDED("Heavy · Enable Colibri Engine", "COLIBRI MODE"),
    TOO_LARGE("Too Large for Device RAM", "TOO HEAVY"),
}

data class DeviceFitAssessment(
    val tier: DeviceFitTier,
    val fileSizeBytes: Long,
    val standardRamMb: Long,
    val colibriRamMb: Long,
    val ramSavedMb: Long,
    val estimatedSpeedLabel: String,
    val storageFits: Boolean,
    val summaryReason: String,
)

data class CuratedDeviceModel(
    val id: String,
    val displayName: String,
    val repoId: String,
    val fileName: String,
    val downloadUrl: String,
    val parameterLabel: String,
    val quantization: String,
    val approxSizeBytes: Long,
    val contextTokens: Int,
    val category: String, // "FAST", "GENERAL", "CODING", "REASONING", "UNCENSORED"
    val isUncensored: Boolean,
    val license: String,
    val highlights: String,
    val useCaseTags: List<String>,
    val assessment: DeviceFitAssessment,
)

data class DeviceTierSummary(
    val deviceClassLabel: String,
    val recommendedParamRange: String,
    val idealQuantization: String,
    val maxSafeFileGb: Double,
    val maxColibriFileGb: Double,
    val advice: String,
)

object DeviceModelAdvisor {

    fun summarizeDeviceTier(
        hw: DeviceHardwareProfile,
        profile: ResourceProfile,
        colibri: ColibriOptimizationConfig,
    ): DeviceTierSummary {
        val totalGb = hw.totalRamMb / 1024.0
        val availMb = hw.availableRamMb.coerceAtLeast(1024L)
        val safeStandardWeightsMb = (availMb - profile.systemHeadroomMb - 420L).coerceAtLeast(450L)
        val colibriMultiplier = if (colibri.mmapEnabled && colibri.layerOffloadEnabled) 1.32 else 1.15
        val safeColibriWeightsMb = (safeStandardWeightsMb * colibriMultiplier).toLong()

        val (tierLabel, paramRange, quant, advice) = when {
            totalGb >= 11.0 -> Quad(
                "Flagship Tier (${"%.1f".format(totalGb)} GB RAM · ${hw.cpuCores} cores)",
                "3B – 8B (up to 12B with Colibri)",
                "Q4_K_M / Q5_K_M",
                "Ideal for fast 3B–4B daily chat & coding, plus 7B–8B (or 12B IQ4_XS) using Colibri mmap + Q8_0 KV cache."
            )
            totalGb >= 7.5 -> Quad(
                "Upper-Mid Tier (${"%.1f".format(totalGb)} GB RAM · ${hw.cpuCores} cores)",
                "1.5B – 4B (up to 7B with Colibri)",
                "Q4_K_M / IQ4_XS",
                "Best speed with 3B Q4_K_M; enable Colibri Q4_0 KV + mmap to run 7B/8B models safely."
            )
            totalGb >= 5.5 -> Quad(
                "Mid Tier (${"%.1f".format(totalGb)} GB RAM · ${hw.cpuCores} cores)",
                "1B – 3B (up to 4B with Colibri)",
                "Q4_K_M / Q3_K_M",
                "Fastest with 1.5B–3B Q4_K_M. Keep Colibri mmap + Flash Attention active to prevent OOM."
            )
            else -> Quad(
                "Compact RAM Tier (${"%.1f".format(totalGb)} GB RAM · ${hw.cpuCores} cores)",
                "0.5B – 1.5B (up to 3B Q3 with Colibri)",
                "Q4_K_M / Q3_K_S",
                "Stick to 0.5B–1.5B GGUFs locally for instant responses, or pair with Cloud/Laptop bridge."
            )
        }

        return DeviceTierSummary(
            deviceClassLabel = tierLabel,
            recommendedParamRange = paramRange,
            idealQuantization = quant,
            maxSafeFileGb = safeStandardWeightsMb / 1024.0,
            maxColibriFileGb = safeColibriWeightsMb / 1024.0,
            advice = advice,
        )
    }

    /**
     * Evaluates any GGUF file size against live device specs + Colibri optimization layer.
     */
    fun assessModelFile(
        fileSizeBytes: Long,
        contextTokens: Int,
        hw: DeviceHardwareProfile,
        profile: ResourceProfile,
        colibri: ColibriOptimizationConfig,
        overrideAvailableRamMb: Long? = null,
    ): DeviceFitAssessment {
        val availRamMb = (overrideAvailableRamMb ?: hw.availableRamMb).coerceAtLeast(512L)
        val weightsMb = (fileSizeBytes / (1024L * 1024L)).coerceAtLeast(1L)

        // Standard (without Colibri)
        val kvScalePer1k = when {
            weightsMb > 4500L -> 168L
            weightsMb > 2200L -> 112L
            else -> 64L
        }
        val baseKvMb = ((contextTokens.coerceAtLeast(512) / 1024.0) * kvScalePer1k).toLong().coerceAtLeast(32L)
        val baseBuffersMb = (weightsMb * 0.10).toLong().coerceIn(64L, 560L)
        val standardRamMb = weightsMb + baseKvMb + 180L + baseBuffersMb + profile.systemHeadroomMb

        // With Colibri optimizations enabled
        val effectiveColibri = if (colibri.activeTechniquesCount > 0) colibri else ColibriOptimizationConfig()
        val weightFactor = when {
            effectiveColibri.mmapEnabled && effectiveColibri.layerOffloadEnabled -> 0.78
            effectiveColibri.mmapEnabled -> 0.86
            else -> 1.0
        }
        val colibriWeightsMb = (weightsMb * weightFactor).toLong().coerceAtLeast(1L)
        val colibriKvMb = (baseKvMb * effectiveColibri.kvCacheQuant.kvMultiplier).toLong().coerceAtLeast(24L)
        val colibriBuffersMb = (baseBuffersMb * if (effectiveColibri.flashAttentionEnabled) 0.60 else 1.0).toLong().coerceAtLeast(48L)
        val colibriRamMb = colibriWeightsMb + colibriKvMb + 180L + colibriBuffersMb + profile.systemHeadroomMb
        val savedMb = (standardRamMb - colibriRamMb).coerceAtLeast(0L)

        val freeStorageBytes = (hw.freeStorageGb * 1024.0 * 1024.0 * 1024.0).toLong()
        val storageFits = fileSizeBytes + 512L * 1024L * 1024L <= freeStorageBytes

        // Realistic decode speed estimate based on model weight bandwidth & CPU/Vulkan tier
        val sizeGb = fileSizeBytes / (1024.0 * 1024.0 * 1024.0)
        val coreBoost = (hw.cpuCores / 8.0).coerceIn(0.65, 1.35)
        val vulkanBoost = if (hw.vulkanSupported && effectiveColibri.layerOffloadEnabled) 1.25 else 1.0
        val specBoost = if (effectiveColibri.speculativeDecodingEnabled) 1.45 else 1.0
        val estBaseTps = when {
            sizeGb <= 1.2 -> 24.0
            sizeGb <= 2.3 -> 14.5
            sizeGb <= 3.6 -> 9.2
            sizeGb <= 5.2 -> 5.4
            sizeGb <= 8.0 -> 3.0
            else -> 1.4
        } * coreBoost * vulkanBoost * specBoost
        val lowTps = (estBaseTps * 0.80).toInt().coerceAtLeast(1)
        val highTps = (estBaseTps * 1.18).toInt().coerceAtLeast(lowTps + 1)
        val speedLabel = "~$lowTps–$highTps tok/s"

        val ratioStandard = standardRamMb.toDouble() / availRamMb.toDouble()
        val ratioColibri = colibriRamMb.toDouble() / availRamMb.toDouble()

        val (tier, reason) = when {
            !storageFits -> DeviceFitTier.TOO_LARGE to
                "Needs ${"%.2f".format(sizeGb)} GB disk (+0.5 GB buffer); only ${"%.1f".format(hw.freeStorageGb)} GB storage free."
            ratioStandard <= 0.72 && sizeGb <= 3.8 -> DeviceFitTier.BEST_FAST to
                "Fast & efficient on your ${hw.model} ($speedLabel · plenty of RAM headroom)."
            ratioStandard <= 0.96 -> DeviceFitTier.COMPATIBLE to
                "Fits safely in standard RAM ($speedLabel · Colibri saves ~${savedMb} MB)."
            ratioColibri <= 1.04 -> DeviceFitTier.COLIBRI_NEEDED to
                "Fits using Colibri Engine (mmap + ${effectiveColibri.kvCacheQuant.name} KV + FlashAttn saves ~${savedMb} MB)."
            else -> DeviceFitTier.TOO_LARGE to
                "Needs ~${"%.1f".format(colibriRamMb / 1024.0)} GB RAM even with Colibri; use a smaller quant (Q3/IQ4) or Cloud/Laptop."
        }

        return DeviceFitAssessment(
            tier = tier,
            fileSizeBytes = fileSizeBytes,
            standardRamMb = standardRamMb,
            colibriRamMb = colibriRamMb,
            ramSavedMb = savedMb,
            estimatedSpeedLabel = speedLabel,
            storageFits = storageFits,
            summaryReason = reason,
        )
    }

    /**
     * Returns curated real Hugging Face GGUF models ranked for THIS device's live hardware,
     * including open-weight General, Coding, Reasoning, Small-Fast, and Uncensored / Abliterated models.
     */
    fun recommendedModelsForDevice(
        hw: DeviceHardwareProfile,
        profile: ResourceProfile,
        colibri: ColibriOptimizationConfig,
        overrideAvailableRamMb: Long? = null,
    ): List<CuratedDeviceModel> {
        val seeds = listOf(
            ModelSeed(
                id = "qwen25-1.5b",
                displayName = "Qwen2.5-1.5B-Instruct (Ultra Fast)",
                repoId = "Qwen/Qwen2.5-1.5B-Instruct-GGUF",
                fileName = "qwen2.5-1.5b-instruct-q4_k_m.gguf",
                param = "1.5B",
                quant = "Q4_K_M",
                sizeBytes = 1_120_000_000L,
                ctx = 8192,
                category = "FAST",
                uncensored = false,
                license = "apache-2.0",
                highlights = "Instant mobile replies, multilingual Nepali/English support, minimal battery drain.",
                useCaseTags = listOf("Fast Chat", "Multilingual", "Low Battery"),
            ),
            ModelSeed(
                id = "qwen25-3b",
                displayName = "Qwen2.5-3B-Instruct",
                repoId = "Qwen/Qwen2.5-3B-Instruct-GGUF",
                fileName = "qwen2.5-3b-instruct-q4_k_m.gguf",
                param = "3B",
                quant = "Q4_K_M",
                sizeBytes = 2_100_000_000L,
                ctx = 8192,
                category = "GENERAL",
                uncensored = false,
                license = "qwen-research",
                highlights = "Sweet-spot daily mobile model: strong reasoning, crisp speed & low thermal load.",
                useCaseTags = listOf("General Chat", "Writing", "Fast Mobile"),
            ),
            ModelSeed(
                id = "qwen25-coder-3b",
                displayName = "Qwen2.5-Coder-3B-Instruct",
                repoId = "Qwen/Qwen2.5-Coder-3B-Instruct-GGUF",
                fileName = "qwen2.5-coder-3b-instruct-q4_k_m.gguf",
                param = "3B",
                quant = "Q4_K_M",
                sizeBytes = 2_110_000_000L,
                ctx = 8192,
                category = "CODING",
                uncensored = false,
                license = "apache-2.0",
                highlights = "Dedicated offline Kotlin/Python/TS coding & OpenCode USB bridge assistant.",
                useCaseTags = listOf("Coding", "Debugging", "OpenCode"),
            ),
            ModelSeed(
                id = "llama32-3b-uncensored",
                displayName = "Llama-3.2-3B-Instruct-Uncensored",
                repoId = "bartowski/Llama-3.2-3B-Instruct-uncensored-GGUF",
                fileName = "Llama-3.2-3B-Instruct-uncensored-Q4_K_M.gguf",
                param = "3B",
                quant = "Q4_K_M",
                sizeBytes = 2_020_000_000L,
                ctx = 8192,
                category = "UNCENSORED",
                uncensored = true,
                license = "llama3.2",
                highlights = "Open unfiltered community 3B weights for unrestricted technical & creative work.",
                useCaseTags = listOf("Uncensored", "General Chat", "Creative"),
            ),
            ModelSeed(
                id = "deepseek-r1-1.5b",
                displayName = "DeepSeek-R1-Distill-Qwen-1.5B",
                repoId = "bartowski/DeepSeek-R1-Distill-Qwen-1.5B-GGUF",
                fileName = "DeepSeek-R1-Distill-Qwen-1.5B-Q4_K_M.gguf",
                param = "1.5B",
                quant = "Q4_K_M",
                sizeBytes = 1_120_000_000L,
                ctx = 8192,
                category = "REASONING",
                uncensored = false,
                license = "mit",
                highlights = "Compact chain-of-thought math & logic model; great speculative draft or offline thinker.",
                useCaseTags = listOf("Math & Logic", "Reasoning", "Fast Mobile"),
            ),
            ModelSeed(
                id = "dolphin-30-llama31-8b",
                displayName = "Dolphin-3.0-Llama3.1-8B (Uncensored)",
                repoId = "bartowski/Dolphin3.0-Llama3.1-8B-GGUF",
                fileName = "Dolphin3.0-Llama3.1-8B-Q4_K_M.gguf",
                param = "8B",
                quant = "Q4_K_M",
                sizeBytes = 4_920_000_000L,
                ctx = 8192,
                category = "UNCENSORED",
                uncensored = true,
                license = "llama3.1",
                highlights = "Open Dolphin 3.0 uncensored 8B model for red-teaming, security & pro research. Best with Colibri Engine.",
                useCaseTags = listOf("Uncensored", "Security", "Research"),
            ),
            ModelSeed(
                id = "qwen25-7b-abliterated",
                displayName = "Qwen2.5-7B-Instruct-Abliterated (Uncensored)",
                repoId = "mradermacher/Qwen2.5-7B-Instruct-abliterated-v2-GGUF",
                fileName = "Qwen2.5-7B-Instruct-abliterated-v2.Q4_K_M.gguf",
                param = "7B",
                quant = "Q4_K_M",
                sizeBytes = 4_680_000_000L,
                ctx = 8192,
                category = "UNCENSORED",
                uncensored = true,
                license = "apache-2.0",
                highlights = "High-capability unfiltered 7B coding & analysis model; runs on 10–12 GB devices with Colibri mmap + Q8 KV.",
                useCaseTags = listOf("Uncensored", "Coding", "Analysis"),
            ),
            ModelSeed(
                id = "qwen25-coder-7b",
                displayName = "Qwen2.5-Coder-7B-Instruct",
                repoId = "Qwen/Qwen2.5-Coder-7B-Instruct-GGUF",
                fileName = "qwen2.5-coder-7b-instruct-q4_k_m.gguf",
                param = "7B",
                quant = "Q4_K_M",
                sizeBytes = 4_680_000_000L,
                ctx = 8192,
                category = "CODING",
                uncensored = false,
                license = "apache-2.0",
                highlights = "Desktop-class 7B code generation; pair with Colibri KV quantization on flagship phones or laptops.",
                useCaseTags = listOf("Coding", "Architecture", "Refactoring"),
            ),
            ModelSeed(
                id = "deepseek-r1-7b",
                displayName = "DeepSeek-R1-Distill-Qwen-7B",
                repoId = "bartowski/DeepSeek-R1-Distill-Qwen-7B-GGUF",
                fileName = "DeepSeek-R1-Distill-Qwen-7B-Q4_K_M.gguf",
                param = "7B",
                quant = "Q4_K_M",
                sizeBytes = 4_680_000_000L,
                ctx = 8192,
                category = "REASONING",
                uncensored = false,
                license = "mit",
                highlights = "Deep offline reasoning for math, algorithms, and system design.",
                useCaseTags = listOf("Deep Reasoning", "Math", "Algorithms"),
            ),
            ModelSeed(
                id = "mistral-nemo-12b-uncensored",
                displayName = "Mistral-NeMo-12B-Abliterated (Uncensored)",
                repoId = "mradermacher/Mistral-NeMo-12B-Abliterated-GGUF",
                fileName = "Mistral-NeMo-12B-Abliterated.IQ4_XS.gguf",
                param = "12B",
                quant = "IQ4_XS",
                sizeBytes = 6_850_000_000L,
                ctx = 8192,
                category = "UNCENSORED",
                uncensored = true,
                license = "apache-2.0",
                highlights = "Heavy 12B unfiltered prose/analysis powerhouse — best on 12 GB+ phones with Colibri Turbo or Laptop.",
                useCaseTags = listOf("Uncensored", "Long Writing", "Laptop / 12GB+"),
            ),
        )

        return seeds.map { seed ->
            val assessment = assessModelFile(
                fileSizeBytes = seed.sizeBytes,
                contextTokens = seed.ctx,
                hw = hw,
                profile = profile,
                colibri = colibri,
                overrideAvailableRamMb = overrideAvailableRamMb,
            )
            CuratedDeviceModel(
                id = seed.id,
                displayName = seed.displayName,
                repoId = seed.repoId,
                fileName = seed.fileName,
                downloadUrl = "https://huggingface.co/${seed.repoId}/resolve/main/${seed.fileName}",
                parameterLabel = seed.param,
                quantization = seed.quant,
                approxSizeBytes = seed.sizeBytes,
                contextTokens = seed.ctx,
                category = seed.category,
                isUncensored = seed.uncensored,
                license = seed.license,
                highlights = seed.highlights,
                useCaseTags = seed.useCaseTags,
                assessment = assessment,
            )
        }.sortedBy { it.assessment.tier.ordinal }
    }

    private data class ModelSeed(
        val id: String,
        val displayName: String,
        val repoId: String,
        val fileName: String,
        val param: String,
        val quant: String,
        val sizeBytes: Long,
        val ctx: Int,
        val category: String,
        val uncensored: Boolean,
        val license: String,
        val highlights: String,
        val useCaseTags: List<String>,
    )

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
}
