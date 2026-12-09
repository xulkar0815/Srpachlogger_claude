package de.sprachki.app.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import de.sprachki.core.Analyzer
import de.sprachki.core.ClaudeAnalyzer
import de.sprachki.core.AssemblyAiTranscriber
import de.sprachki.core.GeminiAnalyzer
import de.sprachki.core.GeminiTranscriber
import de.sprachki.core.Transcriber
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AiProvider(val label: String) {
    CLAUDE("Claude (Anthropic)"),
    GEMINI("Gemini (Google)"),
}

enum class TranscriptionProvider(val label: String) {
    ASSEMBLYAI("AssemblyAI"),
    GEMINI("Gemini (Google)"),
}

data class Settings(
    val transcriptionProvider: TranscriptionProvider = TranscriptionProvider.ASSEMBLYAI,
    val assemblyAiKey: String = "",
    val provider: AiProvider = AiProvider.CLAUDE,
    val anthropicKey: String = "",
    val claudeModel: String = ClaudeAnalyzer.DEFAULT_MODEL,
    val geminiKey: String = "",
    val geminiModel: String = GeminiAnalyzer.DEFAULT_MODEL,
    val euRegion: Boolean = true,
    val autoProcess: Boolean = true,
    val liveMode: Boolean = false,
) {
    /** Live-Modus braucht einen Gemini-Schlüssel. */
    val liveAvailable: Boolean get() = geminiKey.isNotBlank()

    private val providerKey: String
        get() = when (provider) {
            AiProvider.CLAUDE -> anthropicKey
            AiProvider.GEMINI -> geminiKey
        }

    private val transcriptionKey: String
        get() = when (transcriptionProvider) {
            TranscriptionProvider.ASSEMBLYAI -> assemblyAiKey
            TranscriptionProvider.GEMINI -> geminiKey
        }

    val isComplete: Boolean get() = transcriptionKey.isNotBlank() && providerKey.isNotBlank()

    /** Erstellt den Speech-to-Text-Dienst. */
    fun createTranscriber(): Transcriber = when (transcriptionProvider) {
        TranscriptionProvider.ASSEMBLYAI -> AssemblyAiTranscriber(assemblyAiKey, euRegion = euRegion)
        TranscriptionProvider.GEMINI -> GeminiTranscriber(geminiKey, geminiModel)
    }

    /** Erstellt den Auswerter für den gewählten KI-Anbieter. */
    fun createAnalyzer(): Analyzer = when (provider) {
        AiProvider.CLAUDE -> ClaudeAnalyzer(anthropicKey, claudeModel)
        AiProvider.GEMINI -> GeminiAnalyzer(geminiKey, geminiModel)
    }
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
            putString(KEY_PROVIDER, settings.provider.name)
            putString(KEY_TRANSCRIPTION, settings.transcriptionProvider.name)
            putBoolean(KEY_LIVE, settings.liveMode)
            putString(KEY_GEMINI, settings.geminiKey.trim())
            putString(KEY_GEMINI_MODEL, settings.geminiModel.trim())
        }
        _settings.value = read()
    }

    private fun read() = Settings(
        assemblyAiKey = prefs.getString(KEY_ASSEMBLY, "").orEmpty(),
        anthropicKey = prefs.getString(KEY_ANTHROPIC, "").orEmpty(),
        euRegion = prefs.getBoolean(KEY_EU, true),
        autoProcess = prefs.getBoolean(KEY_AUTO, true),
        claudeModel = prefs.getString(KEY_MODEL, null)?.takeIf { it.isNotBlank() }
            ?: ClaudeAnalyzer.DEFAULT_MODEL,
        liveMode = prefs.getBoolean(KEY_LIVE, false),
        transcriptionProvider = prefs.getString(KEY_TRANSCRIPTION, null)
            ?.let { name -> TranscriptionProvider.entries.firstOrNull { it.name == name } }
            ?: TranscriptionProvider.ASSEMBLYAI,
        provider = prefs.getString(KEY_PROVIDER, null)
            ?.let { name -> AiProvider.entries.firstOrNull { it.name == name } }
            ?: AiProvider.CLAUDE,
        geminiKey = prefs.getString(KEY_GEMINI, "").orEmpty(),
        geminiModel = prefs.getString(KEY_GEMINI_MODEL, null)?.takeIf { it.isNotBlank() }
            ?: GeminiAnalyzer.DEFAULT_MODEL,
    )

    private companion object {
        const val KEY_ASSEMBLY = "assemblyai_key"
        const val KEY_ANTHROPIC = "anthropic_key"
        const val KEY_EU = "eu_region"
        const val KEY_AUTO = "auto_process"
        const val KEY_MODEL = "claude_model"
        const val KEY_PROVIDER = "ai_provider"
        const val KEY_TRANSCRIPTION = "transcription_provider"
        const val KEY_LIVE = "live_mode"
        const val KEY_GEMINI = "gemini_key"
        const val KEY_GEMINI_MODEL = "gemini_model"
    }
}
