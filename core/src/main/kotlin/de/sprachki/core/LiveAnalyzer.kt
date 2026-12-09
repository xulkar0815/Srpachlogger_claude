package de.sprachki.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

data class LiveTask(val task: String, val owner: String?, val due: String?)
data class LiveAnswer(val question: String, val answer: String)
data class LiveFindings(val tasks: List<LiveTask>, val answers: List<LiveAnswer>)

/**
 * Wertet ein laufendes Gespräch zwischendurch aus: neue Aufträge und Antworten auf neu gestellte Fragen.
 * Bekannte Einträge werden mitgeschickt, damit nur Neues zurückkommt.
 */
class LiveAnalyzer(
    private val apiKey: String,
    private val model: String = GeminiAnalyzer.DEFAULT_MODEL,
    baseUrl: String = GeminiAnalyzer.BASE_URL,
    private val http: OkHttpClient = defaultClient(),
) {
    private val baseUrl = baseUrl.trimEnd('/')

    suspend fun update(transcriptSoFar: String, known: LiveFindings): LiveFindings = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("$baseUrl/v1beta/models/$model:generateContent")
            .header("x-goog-api-key", apiKey)
            .post(buildBody(transcriptSoFar, known).toString().toRequestBody("application/json".toMediaType()))
            .build()
        val body = http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val hint = if (response.code == 429) " (Gratis-Kontingent erschöpft?)" else ""
                throw AnalysisException("Live-Auswertung fehlgeschlagen (HTTP ${response.code})$hint")
            }
            text
        }
        parse(body)
    }

    internal fun buildBody(transcript: String, known: LiveFindings): JsonObject = buildJsonObject {
        putJsonObject("systemInstruction") {
            putJsonArray("parts") { addJsonObject { put("text", SYSTEM) } }
        }
        putJsonArray("contents") {
            addJsonObject {
                put("role", "user")
                putJsonArray("parts") {
                    addJsonObject {
                        put("text", buildString {
                            append("Bereits erfasste Aufträge:\n")
                            if (known.tasks.isEmpty()) append("- keine\n")
                            known.tasks.forEach { append("- ").append(it.task).append('\n') }
                            append("\nBereits beantwortete Fragen:\n")
                            if (known.answers.isEmpty()) append("- keine\n")
                            known.answers.forEach { append("- ").append(it.question).append('\n') }
                            append("\n<transkript>\n").append(transcript).append("\n</transkript>")
                        })
                    }
                }
            }
        }
        putJsonObject("generationConfig") {
            put("responseMimeType", "application/json")
            putJsonObject("responseSchema") {
                put("type", "OBJECT")
                putJsonObject("properties") {
                    putJsonObject("tasks") {
                        put("type", "ARRAY")
                        putJsonObject("items") {
                            put("type", "OBJECT")
                            putJsonObject("properties") {
                                putJsonObject("task") { put("type", "STRING") }
                                putJsonObject("owner") { put("type", "STRING") }
                                putJsonObject("due") { put("type", "STRING") }
                            }
                            putJsonArray("required") { add("task") }
                        }
                    }
                    putJsonObject("answers") {
                        put("type", "ARRAY")
                        putJsonObject("items") {
                            put("type", "OBJECT")
                            putJsonObject("properties") {
                                putJsonObject("question") { put("type", "STRING") }
                                putJsonObject("answer") { put("type", "STRING") }
                            }
                            putJsonArray("required") { add("question"); add("answer") }
                        }
                    }
                }
                putJsonArray("required") { add("tasks"); add("answers") }
            }
        }
    }

    internal fun parse(body: String): LiveFindings {
        val root = json.parseToJsonElement(body).jsonObject
        val candidate = (root["candidates"] as? JsonArray)?.firstOrNull()?.jsonObject
            ?: return LiveFindings(emptyList(), emptyList())
        val text = candidate["content"]?.jsonObject?.get("parts")?.jsonArray.orEmpty()
            .filter { it.jsonObject["thought"]?.jsonPrimitive?.contentOrNull != "true" }
            .mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
            .joinToString("")
        val obj = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
            ?: return LiveFindings(emptyList(), emptyList())
        fun JsonObject.str(key: String) = this[key]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        val tasks = obj["tasks"]?.jsonArray.orEmpty().mapNotNull { el ->
            val o = el.jsonObject
            o.str("task")?.let { LiveTask(it, o.str("owner"), o.str("due")) }
        }
        val answers = obj["answers"]?.jsonArray.orEmpty().mapNotNull { el ->
            val o = el.jsonObject
            val q = o.str("question") ?: return@mapNotNull null
            val a = o.str("answer") ?: return@mapNotNull null
            LiveAnswer(q, a)
        }
        return LiveFindings(tasks, answers)
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        val SYSTEM = """
            Du hörst einem laufenden Gespräch zu und bekommst das bisherige Live-Transkript (ohne Sprechertrennung,
            kann Erkennungsfehler enthalten). Liefere nur NEUE Einträge, die noch nicht in den Listen stehen:
            - tasks: konkrete Aufträge, Aufgaben oder Zusagen ("ich schicke dir bis Freitag ..."). Mit owner (wer) und
              due (bis wann), soweit genannt. Keine vagen Absichten.
            - answers: Sachfragen, die im Gespräch gestellt wurden und die du verlässlich beantworten kannst.
              Antworte auf Deutsch in höchstens drei Sätzen. Rhetorische Fragen, Fragen nach persönlichen Dingen der
              Beteiligten und Fragen, die du nicht sicher beantworten kannst, lässt du weg.
            Wenn es nichts Neues gibt, gib leere Listen zurück.
        """.trimIndent()

        private fun defaultClient() = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .build()
    }
}
