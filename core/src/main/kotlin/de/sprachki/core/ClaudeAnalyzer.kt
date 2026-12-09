package de.sprachki.core

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.MessageCreateParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Wertet ein Transkript mit Claude (Anthropic) aus: Zusammenfassung, Kernpunkte, Entscheidungen, Aufgaben.
 * Das Ergebnis ist Markdown, das die App direkt anzeigt.
 */
class ClaudeAnalyzer(
    private val client: AnthropicClient,
    private val model: String = DEFAULT_MODEL,
) : Analyzer {
    constructor(apiKey: String, model: String = DEFAULT_MODEL) : this(
        AnthropicOkHttpClient.builder().apiKey(apiKey).build(),
        model,
    )

    override suspend fun analyze(transcript: Transcript, context: String?): String =
        withContext(Dispatchers.IO) {
            val params = buildParams(transcript, context)
            val response = try {
                client.beta().messages().create(params)
            } catch (e: AnthropicServiceException) {
                throw AnalysisException("Claude API Fehler (HTTP ${e.statusCode()}): ${e.message}", e)
            }

            val stopReason = response.stopReason().orElse(null)
            if (stopReason == BetaStopReason.REFUSAL) {
                throw AnalysisException("Claude hat die Auswertung dieses Gesprächs abgelehnt.")
            }

            val text = response.content()
                .mapNotNull { block -> block.text().orElse(null)?.text() }
                .joinToString("\n")
                .trim()
            if (text.isEmpty()) throw AnalysisException("Leere Antwort von Claude (stop_reason=$stopReason)")
            if (stopReason == BetaStopReason.MAX_TOKENS) "$text\n\n_(Auswertung wurde wegen Längenlimit gekürzt.)_" else text
        }

    internal fun buildParams(transcript: Transcript, context: String?): MessageCreateParams {
        val userPrompt = AnalysisPrompt.userMessage(transcript, context)
        return MessageCreateParams.builder()
            .model(model)
            .maxTokens(16_000L)
            .system(AnalysisPrompt.SYSTEM)
            .addUserMessage(userPrompt)
            // Serverseitiger Fallback, falls ein Sicherheitsfilter die Anfrage ablehnt.
            .fallbacksDefault()
            .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
            .build()
    }

    companion object {
        const val DEFAULT_MODEL = "claude-opus-5-5"
    }
}
