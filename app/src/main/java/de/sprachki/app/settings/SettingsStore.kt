package de.sprachki.app.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import de.sprachki.core.ConversationAnalyzer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class Settings(
    val assemblyAiKey: String = "",
    val anthropicKey: String = "",
    val euRegion: Boolean = true,
    val autoProcess: Boolean = true,
    val claudeModel: String = ConversationAnalyzer.DEFAULT_MODEL,
) {
    val isComplete: Boolean get() = assemblyAiKey.isNotBlank() && anthropicKey.isNotBlank()
}

/** Speichert API-Schlüssel und Optionen verschlüsselt (Android Keystore). */
class SettingsStore(context: Context) {

    private val prefs: SharedPreferences = EncryptedSharedPreferences.create(
        context,
        "sprachki_settings",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    val current: Settings get() = _settings.value

    fun save(settings: Settings) {
        prefs.edit {
            putString(KEY_ASSEMBLY, settings.assemblyAiKey.trim())
            putString(KEY_ANTHROPIC, settings.anthropicKey.trim())
            putBoolean(KEY_EU, settings.euRegion)
            putBoolean(KEY_AUTO, settings.autoProcess)
            putString(KEY_MODEL, settings.claudeModel.trim())
        }
        _settings.value = read()
    }

    private fun read() = Settings(
        assemblyAiKey = prefs.getString(KEY_ASSEMBLY, "").orEmpty(),
        anthropicKey = prefs.getString(KEY_ANTHROPIC, "").orEmpty(),
        euRegion = prefs.getBoolean(KEY_EU, true),
        autoProcess = prefs.getBoolean(KEY_AUTO, true),
        claudeModel = prefs.getString(KEY_MODEL, null)?.takeIf { it.isNotBlank() }
            ?: ConversationAnalyzer.DEFAULT_MODEL,
    )

    private companion object {
        const val KEY_ASSEMBLY = "assemblyai_key"
        const val KEY_ANTHROPIC = "anthropic_key"
        const val KEY_EU = "eu_region"
        const val KEY_AUTO = "auto_process"
        const val KEY_MODEL = "claude_model"
    }
}
