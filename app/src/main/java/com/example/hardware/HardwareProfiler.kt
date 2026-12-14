package com.example.hardware

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface

enum class ResourceProfile(
    val displayName: String,
    val description: String,
    val maxContextTokens: Int,
    val threadFraction: Float,
    val systemHeadroomMb: Long,
) {
    BATTERY_SAVER(
        displayName = "Battery Saver",
        description = "Smaller context, capped CPU threads, aggressive model unload",
        maxContextTokens = 2048,
        threadFraction = 0.4f,
        systemHeadroomMb = 2048L
    ),
    BALANCED(
        displayName = "Balanced",
        description = "Adaptive threads, controlled context, thermal-safe default",
        maxContextTokens = 4096,
        threadFraction = 0.65f,
        systemHeadroomMb = 1536L
    ),
    PERFORMANCE(
        displayName = "Performance",
        description = "Max safe CPU threads & context while honoring thermal guards",
        maxContextTokens = 8192,
        threadFraction = 0.85f,
        systemHeadroomMb = 1280L
    )
}

data class DeviceHardwareProfile(
    val manufacturer: String,
    val model: String,
    val deviceCode: String,
    val androidVersion: String,
    val apiLevel: Int,
    val primaryAbi: String,
    val supportedAbis: List<String>,
    val socHardware: String,
    val cpuCores: Int,
    val totalRamMb: Long,
    val availableRamMb: Long,
    val isLowMemory: Boolean,
    val totalStorageGb: Double,
    val freeStorageGb: Double,
    val vulkanSupported: Boolean,
    val vulkanComputeSupported: Boolean = false,
    val glesVersion: String = "OpenGL ES 3.x",
    val cpuCoreFreqMhz: List<Int> = emptyList(),
    val batteryPercent: Int,
    val batteryTempCelsius: Float,
    val isCharging: Boolean,
    val thermalStatusLabel: String,
    val thermalWarning: Boolean,
    val isOnline: Boolean,
    val lanIpAddress: String?,
) {
    val usedRamMb: Long get() = (totalRamMb - availableRamMb).coerceAtLeast(0L)
    val ramUsageFraction: Float get() = if (totalRamMb > 0) usedRamMb.toFloat() / totalRamMb.toFloat() else 0f
    val isArm64: Boolean get() = supportedAbis.any { it.contains("arm64", ignoreCase = true) }
}

enum class KvCacheQuant(
    val displayName: String,
    val kvMultiplier: Double,
    val description: String,
) {
    FP16("FP16 (Full)", 1.0, "Maximum precision, highest KV RAM usage"),
    Q8_0("Q8_0 (Colibri Balanced)", 0.52, "~48% less KV cache RAM with near-lossless accuracy"),
    Q4_0("Q4_0 (Colibri Turbo)", 0.28, "~72% less KV cache RAM for large models & long contexts"),
}

data class ColibriOptimizationConfig(
    val mmapEnabled: Boolean = true,
    val kvCacheQuant: KvCacheQuant = KvCacheQuant.Q8_0,
    val flashAttentionEnabled: Boolean = true,
    val speculativeDecodingEnabled: Boolean = false,
    val layerOffloadEnabled: Boolean = true,
    val contextCompressionEnabled: Boolean = true,
) {
    val activeTechniquesCount: Int
        get() = listOf(
            mmapEnabled,
            kvCacheQuant != KvCacheQuant.FP16,
            flashAttentionEnabled,
            speculativeDecodingEnabled,
            layerOffloadEnabled,
            contextCompressionEnabled,
        ).count { it }

    fun summaryLine(): String = buildList {
        if (mmapEnabled) add("mmap")
        add("KV:${kvCacheQuant.name}")
        if (flashAttentionEnabled) add("FlashAttn")
        if (layerOffloadEnabled) add("Offload")
        if (speculativeDecodingEnabled) add("SpecDecode")
        if (contextCompressionEnabled) add("CtxCompress")
    }.joinToString(" · ")
}

data class MemoryBudgetEstimate(
    val weightsMb: Long,
    val kvCacheMb: Long,
    val runtimeOverheadMb: Long,
    val workingBuffersMb: Long,
    val systemHeadroomMb: Long,
    val availableRamMb: Long,
    val standardTotalMb: Long = weightsMb + kvCacheMb + runtimeOverheadMb + workingBuffersMb + systemHeadroomMb,
    val colibriSavingsMb: Long = 0L,
    val colibriActive: Boolean = false,
) {
    val totalRequiredMb: Long
        get() = weightsMb + kvCacheMb + runtimeOverheadMb + workingBuffersMb + systemHeadroomMb

    val fitsSafely: Boolean
        get() = totalRequiredMb <= availableRamMb

    val deficitMb: Long
        get() = (totalRequiredMb - availableRamMb).coerceAtLeast(0L)
}

class HardwareProfiler(private val context: Context) {

    fun collectProfile(): DeviceHardwareProfile {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memInfo)

        val totalRamMb = memInfo.totalMem / (1024L * 1024L)
        val availRamMb = memInfo.availMem / (1024L * 1024L)

        val statFs = StatFs(Environment.getDataDirectory().path)
        val totalStorageGb = (statFs.blockCountLong * statFs.blockSizeLong) / (1024.0 * 1024.0 * 1024.0)
        val freeStorageGb = (statFs.availableBlocksLong * statFs.blockSizeLong) / (1024.0 * 1024.0 * 1024.0)

        val vulkanSupported = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL)
        } else {
            false
        }
        val vulkanComputeSupported = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_COMPUTE)
        } else {
            vulkanSupported
        }
        val glesVersion = runCatching {
            val reqGlEs = activityManager.deviceConfigurationInfo.glEsVersion
            if (reqGlEs.isNullOrBlank()) "OpenGL ES 3.x" else "OpenGL ES $reqGlEs"
        }.getOrDefault("OpenGL ES 3.x")

        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val batteryPct = if (level >= 0 && scale > 0) (level * 100) / scale else 0
        val tempTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val tempC = tempTenths / 10f
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val (thermalLabel, thermalWarn) = readThermalStatus(tempC)

        val socInfo = readSocInfo()
        val abis = Build.SUPPORTED_ABIS?.toList().orEmpty()
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val freqs = readCpuFrequenciesMhz(cores)

        return DeviceHardwareProfile(
            manufacturer = Build.MANUFACTURER.replaceFirstChar { it.uppercase() },
            model = Build.MODEL,
            deviceCode = Build.DEVICE,
            androidVersion = "Android ${Build.VERSION.RELEASE}",
            apiLevel = Build.VERSION.SDK_INT,
            primaryAbi = abis.firstOrNull() ?: "unknown",
            supportedAbis = abis,
            socHardware = socInfo,
            cpuCores = cores,
            totalRamMb = totalRamMb,
            availableRamMb = availRamMb,
            isLowMemory = memInfo.lowMemory,
            totalStorageGb = totalStorageGb,
            freeStorageGb = freeStorageGb,
            vulkanSupported = vulkanSupported,
            vulkanComputeSupported = vulkanComputeSupported,
            glesVersion = glesVersion,
            cpuCoreFreqMhz = freqs,
            batteryPercent = batteryPct,
            batteryTempCelsius = tempC,
            isCharging = isCharging,
            thermalStatusLabel = thermalLabel,
            thermalWarning = thermalWarn,
            isOnline = checkOnline(),
            lanIpAddress = detectLanIpv4(),
        )
    }

    private fun readCpuFrequenciesMhz(cores: Int): List<Int> {
        return (0 until cores.coerceAtMost(12)).mapNotNull { idx ->
            runCatching {
                val cur = File("/sys/devices/system/cpu/cpu$idx/cpufreq/scaling_cur_freq")
                val max = File("/sys/devices/system/cpu/cpu$idx/cpufreq/cpuinfo_max_freq")
                val khz = (if (cur.canRead()) cur.readText().trim().toLongOrNull() else null)
                    ?: (if (max.canRead()) max.readText().trim().toLongOrNull() else null)
                khz?.let { (it / 1000L).toInt() }
            }.getOrNull()
        }
    }

    /**
     * Safe model loading memory formula with optional Colibri optimization engine:
     * M_total = M_weights(mmap/offload) + M_KV(quantized) + M_runtime + M_buffers(FlashAttn) + M_headroom
     */
    fun estimateMemoryBudget(
        modelFileBytes: Long,
        contextTokens: Int,
        profile: ResourceProfile,
        colibri: ColibriOptimizationConfig = ColibriOptimizationConfig(),
        overrideAvailableRamMb: Long? = null,
    ): MemoryBudgetEstimate {
        val hw = collectProfile()
        val availRam = overrideAvailableRamMb ?: hw.availableRamMb
        val rawWeightsMb = (modelFileBytes / (1024L * 1024L)).coerceAtLeast(1L)

        // Baseline (unoptimized) calculation
        val kvScaleMbPer1k = when {
            rawWeightsMb > 4500L -> 168L
            rawWeightsMb > 2200L -> 112L
            else -> 64L
        }
        val baseKvMb = ((contextTokens.coerceAtLeast(512) / 1024.0) * kvScaleMbPer1k).toLong().coerceAtLeast(32L)
        val baseRuntimeMb = 180L
        val baseBuffersMb = (rawWeightsMb * 0.10).toLong().coerceIn(64L, 560L)
        val standardTotal = rawWeightsMb + baseKvMb + baseRuntimeMb + baseBuffersMb + profile.systemHeadroomMb

        // Colibri optimization layer calculation
        // mmap + layer streaming allows OS page cache to evict inactive weight pages cleanly
        val weightFactor = when {
            colibri.mmapEnabled && colibri.layerOffloadEnabled -> 0.78
            colibri.mmapEnabled -> 0.86
            else -> 1.0
        }
        val effectiveWeightsMb = (rawWeightsMb * weightFactor).toLong().coerceAtLeast(1L)
        val effectiveKvMb = (baseKvMb * colibri.kvCacheQuant.kvMultiplier).toLong().coerceAtLeast(24L)
        val flashFactor = if (colibri.flashAttentionEnabled) 0.60 else 1.0
        val effectiveBuffersMb = (baseBuffersMb * flashFactor).toLong().coerceAtLeast(48L)
        val draftOverheadMb = if (colibri.speculativeDecodingEnabled) 220L else 0L
        val effectiveRuntimeMb = baseRuntimeMb + draftOverheadMb

        val colibriTotal = effectiveWeightsMb + effectiveKvMb + effectiveRuntimeMb + effectiveBuffersMb + profile.systemHeadroomMb
        val savings = (standardTotal - colibriTotal).coerceAtLeast(0L)

        return MemoryBudgetEstimate(
            weightsMb = effectiveWeightsMb,
            kvCacheMb = effectiveKvMb,
            runtimeOverheadMb = effectiveRuntimeMb,
            workingBuffersMb = effectiveBuffersMb,
            systemHeadroomMb = profile.systemHeadroomMb,
            availableRamMb = availRam,
            standardTotalMb = standardTotal,
            colibriSavingsMb = savings,
            colibriActive = colibri.activeTechniquesCount > 0,
        )
    }

    fun recommendedThreadCount(profile: ResourceProfile): Int {
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(2)
        return (cores * profile.threadFraction).toInt().coerceIn(2, cores)
    }

    fun checkOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun readThermalStatus(batteryTempC: Float): Pair<String, Boolean> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            return when (pm.currentThermalStatus) {
                PowerManager.THERMAL_STATUS_NONE -> "Nominal" to false
                PowerManager.THERMAL_STATUS_LIGHT -> "Warm" to false
                PowerManager.THERMAL_STATUS_MODERATE -> "Moderate Throttle" to true
                PowerManager.THERMAL_STATUS_SEVERE -> "Severe Thermal" to true
                PowerManager.THERMAL_STATUS_CRITICAL -> "Critical Thermal" to true
                PowerManager.THERMAL_STATUS_EMERGENCY,
                PowerManager.THERMAL_STATUS_SHUTDOWN -> "Emergency Halt" to true
                else -> "Nominal" to false
            }
        }
        return if (batteryTempC >= 42f) "Warm (${batteryTempC}°C)" to true else "Nominal" to false
    }

    private fun readSocInfo(): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val soc = "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}".trim()
            if (soc.isNotBlank() && !soc.equals("unknown unknown", ignoreCase = true)) {
                return soc
            }
        }
        val cpuInfo = runCatching {
            File("/proc/cpuinfo").readLines()
                .firstOrNull { it.startsWith("Hardware", ignoreCase = true) }
                ?.substringAfter(":")
                ?.trim()
        }.getOrNull()
        return cpuInfo?.takeIf { it.isNotBlank() } ?: "${Build.HARDWARE} (${Build.BOARD})"
    }

    private fun detectLanIpv4(): String? {
        return runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList()?.firstNotNullOfOrNull { iface ->
                if (!iface.isUp || iface.isLoopback) return@firstNotNullOfOrNull null
                iface.inetAddresses.toList()
                    .filterIsInstance<Inet4Address>()
                    .firstOrNull { !it.isLoopbackAddress && it.isSiteLocalAddress }
                    ?.hostAddress
            }
        }.getOrNull()
    }
}
