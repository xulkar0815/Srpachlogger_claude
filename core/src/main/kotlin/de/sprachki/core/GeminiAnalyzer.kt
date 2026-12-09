package de.sprachki.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.json.addJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Wertet ein Transkript mit Google Gemini aus (REST, generateContent).
 * Funktioniert auch mit einem kostenlosen API-Schlüssel aus Google AI Studio.
 */
class GeminiAnalyzer(
    private val apiKey: String,
    private val model: String = DEFAULT_MODEL,
    baseUrl: String = BASE_URL,
    private val http: OkHttpClient = defaultClient(),
) : Analyzer {

    private val baseUrl = baseUrl.trimEnd('/')

    override suspend fun analyze(transcript: Transcript, context: String?): String =
        withContext(Dispatchers.IO) {
            require(apiKey.isNotBlank()) { "Gemini-Schlüssel fehlt" }
            val request = Request.Builder()
                .url("$baseUrl/v1beta/models/$model:generateContent")
                .header("x-goog-api-key", apiKey)
                .post(buildBody(transcript, context).toString().toRequestBody("application/json".toMediaType()))
                .build()
            val body = http.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val hint = if (response.code == 429) " (Kontingent des Gratis-Tarifs erschöpft? Später erneut versuchen.)" else ""
                    throw AnalysisException("Gemini API Fehler (HTTP ${response.code})$hint: ${text.take(300)}")
                }
                text
            }
            parseResponse(body)
        }

    internal fun buildBody(transcript: Transcript, context: String?): JsonObject = buildJsonObject {
        putJsonObject("systemInstruction") {
            putJsonArray("parts") { addJsonObject { put("text", AnalysisPrompt.SYSTEM) } }
        }
        putJsonArray("contents") {
            addJsonObject {
                put("role", "user")
                putJsonArray("parts") { addJsonObject { put("text", AnalysisPrompt.userMessage(transcript, context)) } }
            }
        }
    }

    internal fun parseResponse(body: String): String {
        val root = json.parseToJsonElement(body).jsonObject
        val blockReason = root["promptFeedback"]?.jsonObject?.get("blockReason")?.jsonPrimitive?.contentOrNull
        if (blockReason != null) throw AnalysisException("Gemini hat die Anfrage blockiert ($blockReason).")

        val candidate = (root["candidates"] as? JsonArray)?.firstOrNull()?.jsonObject
            ?: throw AnalysisException("Leere Antwort von Gemini")
        val finishReason = candidate["finishReason"]?.jsonPrimitive?.contentOrNull
        val text = candidate["content"]?.jsonObject?.get("parts")?.jsonArray.orEmpty()
            .mapNotNull { part ->
                val obj = part.jsonObject
                // Gedanken-Teile (thought = true) nicht anzeigen.
                if (obj["thought"]?.jsonPrimitive?.contentOrNull == "true") null
                else obj["text"]?.jsonPrimitive?.contentOrNull
            }
            .joinToString("")
            .trim()
        if (text.isEmpty()) throw AnalysisException("Leere Antwort von Gemini (finishReason=$finishReason)")
        return if (finishReason == "MAX_TOKENS") "$text\n\n_(Auswertung wurde wegen Längenlimit gekürzt.)_" else text
    }

    companion object {
        /** Alias, der immer auf das aktuelle Flash-Modell zeigt. */
        const val DEFAULT_MODEL = "gemini-flash-latest"
        const val BASE_URL = "https://generativelanguage.googleapis.com"

        private val json = Json { ignoreUnknownKeys = true }

        private fun defaultClient() = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.MINUTES)
            .build()
    }
}
