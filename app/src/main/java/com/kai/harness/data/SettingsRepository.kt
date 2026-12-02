package com.kai.harness.data

import android.content.Context
import com.kai.harness.ai.AiProvider
import com.kai.harness.i18n.AppLanguage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SettingsSnapshot(
    val provider: AiProvider = AiProvider.GEMINI,
    val model: String = AiProvider.GEMINI.defaultModel,
    val configuredProviders: Set<String> = emptySet(),
    /** OFF | AUTO | APPROVE */
    val autoReplyMode: String = "OFF",
    /** True once reply mode was offered automatically after notification access. */
    val autoReplyPrimed: Boolean = false,
    /** Reply is on for every app that offers one, except these switched-off ones. */
    val disabledApps: Set<String> = emptySet(),
    val killSwitch: Boolean = false,
    val onboarded: Boolean = false,
    val unlockEnabled: Boolean = false,
    val hasPin: Boolean = false,
    val museBaseUrl: String = "",
    val language: AppLanguage = AppLanguage.ENGLISH
)

/**
 * Settings facade. Non-secret switches live in plain prefs; API keys and the
 * device PIN go through [SecureVault] (Android Keystore, AES-GCM).
 */
class SettingsRepository private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("kai_settings", Context.MODE_PRIVATE)
    private val vault = SecureVault(appContext)

    private val _state = MutableStateFlow(load())
    val state: StateFlow<SettingsSnapshot> = _state.asStateFlow()

    fun snapshot(): SettingsSnapshot = _state.value

    private fun load(): SettingsSnapshot {
        val provider = AiProvider.fromId(prefs.getString("provider", AiProvider.GEMINI.id))
        val configured = AiProvider.entries
            .filter { it.needsKey && !vault.getSecret("key_${it.id}").isNullOrBlank() }
            .map { it.id }
            .toSet()
        return SettingsSnapshot(
            provider = provider,
            model = storedModel(provider),
            configuredProviders = configured,
            autoReplyMode = prefs.getString("autoreply_mode", "OFF") ?: "OFF",
            autoReplyPrimed = prefs.getBoolean("autoreply_primed", false),
            disabledApps = prefs.getStringSet("autoreply_disabled", emptySet()) ?: emptySet(),
            killSwitch = prefs.getBoolean("kill_switch", false),
            onboarded = prefs.getBoolean("onboarded", false),
            unlockEnabled = prefs.getBoolean("unlock_enabled", false),
            hasPin = !vault.getSecret("device_pin").isNullOrBlank(),
            museBaseUrl = prefs.getString("muse_base", "") ?: "",
            language = AppLanguage.fromId(prefs.getString("language", AppLanguage.ENGLISH.id))
        )
    }

    private fun update(block: (SettingsSnapshot) -> SettingsSnapshot) {
        _state.value = block(_state.value)
    }

    fun setProvider(provider: AiProvider) {
        prefs.edit().putString("provider", provider.id).apply()
        update { it.copy(provider = provider, model = modelFor(provider)) }
    }

    fun modelFor(provider: AiProvider): String = storedModel(provider)

    /** Reads the saved model, swapping a retired one for the provider default. */
    private fun storedModel(provider: AiProvider): String {
        val saved = prefs.getString("model_${provider.id}", null)
        if (saved != null && AiProvider.isRetiredModel(provider, saved)) {
            prefs.edit().putString("model_${provider.id}", provider.defaultModel).apply()
            return provider.defaultModel
        }
        return saved ?: provider.defaultModel
    }

    fun setModel(provider: AiProvider, model: String) {
        val clean = model.trim().ifBlank { provider.defaultModel }
        prefs.edit().putString("model_${provider.id}", clean).apply()
        update { if (it.provider == provider) it.copy(model = clean) else it }
    }

    /** Returns false when the key could not be encrypted, so the UI can say so. */
    fun setApiKey(provider: AiProvider, key: String): Boolean {
        val clean = key.trim()
        if (clean.isEmpty()) {
            vault.remove("key_${provider.id}")
        } else if (!vault.putSecret("key_${provider.id}", clean)) {
            return false
        }
        update {
            it.copy(
                configuredProviders = if (clean.isEmpty()) it.configuredProviders - provider.id
                else it.configuredProviders + provider.id
            )
        }
        return true
    }

    fun apiKey(provider: AiProvider): String = vault.getSecret("key_${provider.id}").orEmpty()

    fun maskedKey(provider: AiProvider): String {
        val key = apiKey(provider)
        if (key.isBlank()) return ""
        return if (key.length <= 8) "•".repeat(key.length) else key.take(4) + "…" + key.takeLast(4)
    }

    fun setAutoReplyMode(mode: String) {
        prefs.edit().putString("autoreply_mode", mode).apply()
        update { it.copy(autoReplyMode = mode) }
    }

    /**
     * Notification access just became available: switch reply mode from OFF to
     * AUTO once, so an incoming message is actually answered instead of being
     * silently ignored. A later "Off" by the user is never overridden again.
     */
    fun primeAutoReply(): Boolean {
        if (snapshot().autoReplyPrimed) return false
        prefs.edit().putBoolean("autoreply_primed", true).apply()
        update { it.copy(autoReplyPrimed = true) }
        if (snapshot().autoReplyMode != "OFF") return false
        setAutoReplyMode("AUTO")
        return true
    }

    fun setAppEnabled(pkg: String, enabled: Boolean) {
        val disabled = snapshot().disabledApps
        val next = if (enabled) disabled - pkg else disabled + pkg
        if (next == disabled) return
        prefs.edit().putStringSet("autoreply_disabled", next).apply()
        update { it.copy(disabledApps = next) }
    }

    fun setKillSwitch(enabled: Boolean) {
        prefs.edit().putBoolean("kill_switch", enabled).apply()
        update { it.copy(killSwitch = enabled) }
    }

    fun setOnboarded(value: Boolean) {
        prefs.edit().putBoolean("onboarded", value).apply()
        update { it.copy(onboarded = value) }
    }

    fun setUnlockEnabled(value: Boolean) {
        prefs.edit().putBoolean("unlock_enabled", value).apply()
        update { it.copy(unlockEnabled = value) }
    }

    /** PIN is only stored encrypted and only used locally for screen unlock. */
    fun setPin(pin: String) {
        val clean = pin.trim()
        if (clean.isEmpty()) vault.remove("device_pin") else vault.putSecret("device_pin", clean)
        update { it.copy(hasPin = clean.isNotEmpty()) }
    }

    fun pin(): String = vault.getSecret("device_pin").orEmpty()

    fun setMuseBaseUrl(url: String) {
        prefs.edit().putString("muse_base", url.trim()).apply()
        update { it.copy(museBaseUrl = url.trim()) }
    }

    fun setLanguage(language: AppLanguage) {
        prefs.edit().putString("language", language.id).apply()
        update { it.copy(language = language) }
    }

    companion object {
        @Volatile
        private var instance: SettingsRepository? = null

        fun get(context: Context): SettingsRepository = instance ?: synchronized(this) {
            instance ?: SettingsRepository(context).also { instance = it }
        }
    }
}
