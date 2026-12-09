package de.sprachki.core

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.MessageCreateParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AnalysisException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Wertet ein Transkript mit Claude aus: Zusammenfassung, Kernpunkte, Entscheidungen, Aufgaben.
 * Das Ergebnis ist Markdown, das die App direkt anzeigt.
 */
class ConversationAnalyzer(
    private val client: AnthropicClient,
    private val model: String = DEFAULT_MODEL,
) {
    constructor(apiKey: String, model: String = DEFAULT_MODEL) : this(
        AnthropicOkHttpClient.builder().apiKey(apiKey).build(),
        model,
    )

    suspend fun analyze(transcript: Transcript, context: String? = null): String =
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
        val userPrompt = buildString {
            if (!context.isNullOrBlank()) {
                append("Hinweis zum Gespräch: ").append(context.trim()).append("\n\n")
            }
            append("<transkript>\n")
            append(transcript.toDialog())
            append("\n</transkript>")
        }
        return MessageCreateParams.builder()
            .model(model)
            .maxTokens(16_000L)
            .system(SYSTEM_PROMPT)
            .addUserMessage(userPrompt)
            // Serverseitiger Fallback, falls ein Sicherheitsfilter die Anfrage ablehnt.
            .fallbacksDefault()
            .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
            .build()
    }

    companion object {
        const val DEFAULT_MODEL = "claude-opus-5-5"

        val SYSTEM_PROMPT = """
            Du wertest Transkripte von Gesprächen aus, die automatisch per Spracherkennung erstellt wurden.
            Die Sprecher sind als "Sprecher A", "Sprecher B" usw. gekennzeichnet; die Erkennung kann Fehler enthalten.
            Wenn aus dem Gespräch hervorgeht, wer ein Sprecher ist, nenne den Namen zusätzlich in Klammern.

            Antworte auf Deutsch in Markdown mit genau diesen Abschnitten:
            ## Zusammenfassung
            Drei bis sechs Sätze: worum es ging und was herauskam.
            ## Kernpunkte
            Stichpunkte mit den wichtigsten Inhalten.
            ## Entscheidungen
            Getroffene Entscheidungen, oder "Keine" wenn es keine gab.
            ## Aufgaben
            Aufgaben als "- [ ] Was (Wer, bis wann)", soweit genannt; sonst "Keine".
            ## Offene Fragen
            Was ungeklärt blieb, oder "Keine".

            Erfinde nichts, was nicht im Transkript steht.
        """.trimIndent()
    }
}
