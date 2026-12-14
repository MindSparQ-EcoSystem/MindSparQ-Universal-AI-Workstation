package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.hardware.ColibriOptimizationConfig
import com.example.hardware.KvCacheQuant
import com.example.hardware.ResourceProfile
import com.example.ui.theme.AppThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.mindSparqPrefs: DataStore<Preferences> by preferencesDataStore(name = "mindsparq_settings")

enum class RoutingMode(val displayName: String, val subtitle: String) {
    HYBRID("Hybrid Smart", "Routes by capability, privacy & connectivity"),
    CLOUD_ONLY("Cloud Only", "Gemini High-Thinking, OpenRouter & Kimi"),
    LOCAL_ONLY("Local Only", "Strict offline guard — never sends to cloud"),
    MANUAL("Manual", "Always use the explicitly chosen model"),
}

enum class ServerBindMode(val displayName: String, val host: String) {
    USB_LOOPBACK("USB Loopback (ADB)", "127.0.0.1"),
    WIFI_LAN("Wi-Fi / Hotspot LAN", "0.0.0.0"),
}

data class UserSettings(
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val resourceProfile: ResourceProfile = ResourceProfile.BALANCED,
    val routingMode: RoutingMode = RoutingMode.HYBRID,
    val highThinkingEnabled: Boolean = false,
    val includeMemoryContext: Boolean = true,
    val serverPort: Int = 8000,
    val serverBindMode: ServerBindMode = ServerBindMode.USB_LOOPBACK,
    val allowCloudGatewayRelay: Boolean = true,
    val customOpenAiBaseUrl: String = "https://api.openai.com/v1",
    val colibri: ColibriOptimizationConfig = ColibriOptimizationConfig(),
)

class UserPreferencesStore(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val RESOURCE_PROFILE = stringPreferencesKey("resource_profile")
        val ROUTING_MODE = stringPreferencesKey("routing_mode")
        val HIGH_THINKING = booleanPreferencesKey("high_thinking_enabled")
        val INCLUDE_MEMORY = booleanPreferencesKey("include_memory_context")
        val SERVER_PORT = intPreferencesKey("server_port")
        val SERVER_BIND_MODE = stringPreferencesKey("server_bind_mode")
        val CLOUD_GATEWAY_RELAY = booleanPreferencesKey("allow_cloud_gateway_relay")
        val CUSTOM_OPENAI_URL = stringPreferencesKey("custom_openai_base_url")
        val COLIBRI_MMAP = booleanPreferencesKey("colibri_mmap")
        val COLIBRI_KV_QUANT = stringPreferencesKey("colibri_kv_quant")
        val COLIBRI_FLASH_ATTN = booleanPreferencesKey("colibri_flash_attn")
        val COLIBRI_SPEC_DECODE = booleanPreferencesKey("colibri_spec_decode")
        val COLIBRI_LAYER_OFFLOAD = booleanPreferencesKey("colibri_layer_offload")
        val COLIBRI_CTX_COMPRESS = booleanPreferencesKey("colibri_ctx_compress")
    }

    val settingsFlow: Flow<UserSettings> = context.mindSparqPrefs.data.map { prefs ->
        UserSettings(
            themeMode = runCatching {
                AppThemeMode.valueOf(prefs[Keys.THEME_MODE] ?: AppThemeMode.DARK.name)
            }.getOrDefault(AppThemeMode.DARK),
            resourceProfile = runCatching {
                ResourceProfile.valueOf(prefs[Keys.RESOURCE_PROFILE] ?: ResourceProfile.BALANCED.name)
            }.getOrDefault(ResourceProfile.BALANCED),
            routingMode = runCatching {
                RoutingMode.valueOf(prefs[Keys.ROUTING_MODE] ?: RoutingMode.HYBRID.name)
            }.getOrDefault(RoutingMode.HYBRID),
            highThinkingEnabled = prefs[Keys.HIGH_THINKING] ?: false,
            includeMemoryContext = prefs[Keys.INCLUDE_MEMORY] ?: true,
            serverPort = prefs[Keys.SERVER_PORT] ?: 8000,
            serverBindMode = runCatching {
                ServerBindMode.valueOf(prefs[Keys.SERVER_BIND_MODE] ?: ServerBindMode.USB_LOOPBACK.name)
            }.getOrDefault(ServerBindMode.USB_LOOPBACK),
            allowCloudGatewayRelay = prefs[Keys.CLOUD_GATEWAY_RELAY] ?: true,
            customOpenAiBaseUrl = prefs[Keys.CUSTOM_OPENAI_URL] ?: "https://api.openai.com/v1",
            colibri = ColibriOptimizationConfig(
                mmapEnabled = prefs[Keys.COLIBRI_MMAP] ?: true,
                kvCacheQuant = runCatching {
                    KvCacheQuant.valueOf(prefs[Keys.COLIBRI_KV_QUANT] ?: KvCacheQuant.Q8_0.name)
                }.getOrDefault(KvCacheQuant.Q8_0),
                flashAttentionEnabled = prefs[Keys.COLIBRI_FLASH_ATTN] ?: true,
                speculativeDecodingEnabled = prefs[Keys.COLIBRI_SPEC_DECODE] ?: false,
                layerOffloadEnabled = prefs[Keys.COLIBRI_LAYER_OFFLOAD] ?: true,
                contextCompressionEnabled = prefs[Keys.COLIBRI_CTX_COMPRESS] ?: true,
            ),
        )
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.mindSparqPrefs.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setResourceProfile(profile: ResourceProfile) {
        context.mindSparqPrefs.edit { it[Keys.RESOURCE_PROFILE] = profile.name }
    }

    suspend fun setRoutingMode(mode: RoutingMode) {
        context.mindSparqPrefs.edit { it[Keys.ROUTING_MODE] = mode.name }
    }

    suspend fun setHighThinkingEnabled(enabled: Boolean) {
        context.mindSparqPrefs.edit { it[Keys.HIGH_THINKING] = enabled }
    }

    suspend fun setIncludeMemoryContext(enabled: Boolean) {
        context.mindSparqPrefs.edit { it[Keys.INCLUDE_MEMORY] = enabled }
    }

    suspend fun setServerPort(port: Int) {
        context.mindSparqPrefs.edit { it[Keys.SERVER_PORT] = port.coerceIn(1024, 65535) }
    }

    suspend fun setServerBindMode(mode: ServerBindMode) {
        context.mindSparqPrefs.edit { it[Keys.SERVER_BIND_MODE] = mode.name }
    }

    suspend fun setAllowCloudGatewayRelay(allowed: Boolean) {
        context.mindSparqPrefs.edit { it[Keys.CLOUD_GATEWAY_RELAY] = allowed }
    }

    suspend fun setCustomOpenAiBaseUrl(url: String) {
        context.mindSparqPrefs.edit { it[Keys.CUSTOM_OPENAI_URL] = url.trim().trimEnd('/') }
    }

    suspend fun updateColibriConfig(config: ColibriOptimizationConfig) {
        context.mindSparqPrefs.edit {
            it[Keys.COLIBRI_MMAP] = config.mmapEnabled
            it[Keys.COLIBRI_KV_QUANT] = config.kvCacheQuant.name
            it[Keys.COLIBRI_FLASH_ATTN] = config.flashAttentionEnabled
            it[Keys.COLIBRI_SPEC_DECODE] = config.speculativeDecodingEnabled
            it[Keys.COLIBRI_LAYER_OFFLOAD] = config.layerOffloadEnabled
            it[Keys.COLIBRI_CTX_COMPRESS] = config.contextCompressionEnabled
        }
    }
}
