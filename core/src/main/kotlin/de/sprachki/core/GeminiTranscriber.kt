package de.sprachki.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Transkription mit Sprechertrennung über Google Gemini.
 * Ablauf: Audio über die Files API hochladen, warten bis die Datei bereit ist,
 * dann per generateContent ein strukturiertes JSON-Transkript anfordern.
 * Funktioniert mit einem kostenlosen Schlüssel aus Google AI Studio.
 */
class GeminiTranscriber(
    private val apiKey: String,
    private val model: String = GeminiAnalyzer.DEFAULT_MODEL,
    baseUrl: String = GeminiAnalyzer.BASE_URL,
    private val pollIntervalMs: Long = 2_000,
    private val http: OkHttpClient = defaultClient(),
) : Transcriber {

    private val baseUrl = baseUrl.trimEnd('/')

    override suspend fun transcribe(audio: File, onStatus: (String) -> Unit): Transcript =
        withContext(Dispatchers.IO) {
            require(apiKey.isNotBlank()) { "Gemini-Schlüssel fehlt" }
            onStatus("Audio wird hochgeladen")
            val file = upload(audio, mimeTypeFor(audio))
            try {
                waitUntilActive(file)
                onStatus("Gemini transkribiert")
                val request = buildRequest(file).toString()
                val body = try {
                    post("$baseUrl/v1beta/models/$model:generateContent", request)
                } catch (e: QuotaExceededException) {
                    if (model == GeminiAnalyzer.LITE_MODEL) throw e
                    post("$baseUrl/v1beta/models/${GeminiAnalyzer.LITE_MODEL}:generateContent", request)
                }
                parseTranscript(body)
            } finally {
                runCatching { delete(file.name) }
            }
        }

    internal data class UploadedFile(val name: String, val uri: String, val mimeType: String, val state: String?)

    private fun upload(audio: File, mimeType: String): UploadedFile {
        val start = Request.Builder()
            .url("$baseUrl/upload/v1beta/files")
            .header("x-goog-api-key", apiKey)
            .header("X-Goog-Upload-Protocol", "resumable")
            .header("X-Goog-Upload-Command", "start")
            .header("X-Goog-Upload-Header-Content-Length", audio.length().toString())
            .header("X-Goog-Upload-Header-Content-Type", mimeType)
            .post(
                buildJsonObject { putJsonObject("file") { put("display_name", audio.name) } }
                    .toString().toRequestBody(JSON),
            )
            .build()
        val uploadUrl = http.newCall(start).execute().use { response ->
            if (!response.isSuccessful) throw error("Upload-Start", response.code, response.body?.string())
            response.header("x-goog-upload-url")?.trim()
                ?: throw TranscriptionException("Gemini hat keine Upload-Adresse geliefert")
        }

        val finalize = Request.Builder()
            .url(uploadUrl)
            .header("X-Goog-Upload-Offset", "0")
            .header("X-Goog-Upload-Command", "upload, finalize")
            .post(audio.asRequestBody(mimeType.toMediaType()))
            .build()
        val body = http.newCall(finalize).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw error("Upload", response.code, text)
            text
        }
        return parseFile(json.parseToJsonElement(body).jsonObject["file"]?.jsonObject
            ?: throw TranscriptionException("Unerwartete Upload-Antwort von Gemini"))
    }

    private suspend fun waitUntilActive(initial: UploadedFile) {
        var file = initial
        repeat(MAX_POLLS) {
            when (file.state) {
                null, "ACTIVE" -> return
                "FAILED" -> throw TranscriptionException("Gemini konnte die Audiodatei nicht verarbeiten")
            }
            delay(pollIntervalMs)
            file = parseFile(json.parseToJsonElement(get("$baseUrl/v1beta/${file.name}")).jsonObject)
        }
        throw TranscriptionException("Gemini hat die Audiodatei nicht rechtzeitig verarbeitet")
    }

    private fun delete(name: String) {
        val request = Request.Builder().url("$baseUrl/v1beta/$name").header("x-goog-api-key", apiKey).delete().build()
        http.newCall(request).execute().close()
    }

    internal fun buildRequest(file: UploadedFile): JsonObject = buildJsonObject {
        putJsonArray("contents") {
            addJsonObject {
                put("role", "user")
                putJsonArray("parts") {
                    addJsonObject {
                        putJsonObject("file_data") {
                            put("mime_type", file.mimeType)
                            put("file_uri", file.uri)
                        }
                    }
                    addJsonObject { put("text", PROMPT) }
                }
            }
        }
        putJsonObject("generationConfig") {
            put("responseMimeType", "application/json")
            put("maxOutputTokens", 65_536)
            putJsonObject("responseSchema") {
                put("type", "OBJECT")
                putJsonObject("properties") {
                    putJsonObject("utterances") {
                        put("type", "ARRAY")
                        putJsonObject("items") {
                            put("type", "OBJECT")
                            putJsonObject("properties") {
                                putJsonObject("speaker") { put("type", "STRING") }
                                putJsonObject("start") { put("type", "STRING") }
                                putJsonObject("text") { put("type", "STRING") }
                            }
                            putJsonArray("required") { add("speaker"); add("start"); add("text") }
                        }
                    }
                }
                putJsonArray("required") { add("utterances") }
            }
        }
    }

    internal fun parseTranscript(body: String): Transcript {
        val root = json.parseToJsonElement(body).jsonObject
        root["promptFeedback"]?.jsonObject?.get("blockReason")?.jsonPrimitive?.contentOrNull?.let {
            throw TranscriptionException("Gemini hat die Anfrage blockiert ($it)")
        }
        val candidate = (root["candidates"] as? JsonArray)?.firstOrNull()?.jsonObject
            ?: throw TranscriptionException("Leere Antwort von Gemini")
        val finishReason = candidate["finishReason"]?.jsonPrimitive?.contentOrNull
        val text = candidate["content"]?.jsonObject?.get("parts")?.jsonArray.orEmpty()
            .filter { it.jsonObject["thought"]?.jsonPrimitive?.contentOrNull != "true" }
            .mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
            .joinToString("")
        if (finishReason == "MAX_TOKENS") {
            throw TranscriptionException("Aufnahme ist zu lang für eine Gemini-Transkription in einem Schritt")
        }
        val utterances = try {
            json.parseToJsonElement(text).jsonObject["utterances"]?.jsonArray.orEmpty().map { element ->
                val obj = element.jsonObject
                val start = parseTimestamp(obj["start"]?.jsonPrimitive?.contentOrNull)
                Utterance(
                    speaker = obj["speaker"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifEmpty { "?" },
                    text = obj["text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty(),
                    startMs = start,
                    endMs = start,
                )
            }.filter { it.text.isNotEmpty() }
        } catch (e: IllegalArgumentException) {
            throw TranscriptionException("Gemini-Antwort war kein gültiges JSON (finishReason=$finishReason)", e)
        }
        // Endzeit eines Beitrags = Beginn des nächsten.
        val withEnds = utterances.mapIndexed { i, u -> u.copy(endMs = utterances.getOrNull(i + 1)?.startMs ?: u.startMs) }
        return Transcript(text = withEnds.joinToString(" ") { it.text }, utterances = withEnds)
    }

    private fun parseFile(obj: JsonObject) = UploadedFile(
        name = obj["name"]?.jsonPrimitive?.contentOrNull ?: throw TranscriptionException("Datei ohne Namen"),
        uri = obj["uri"]?.jsonPrimitive?.contentOrNull ?: throw TranscriptionException("Datei ohne URI"),
        mimeType = obj["mimeType"]?.jsonPrimitive?.contentOrNull ?: "audio/aac",
        state = obj["state"]?.jsonPrimitive?.contentOrNull,
    )

    private fun get(url: String): String = execute(Request.Builder().url(url).header("x-goog-api-key", apiKey).get().build())

    private fun post(url: String, body: String): String =
        execute(Request.Builder().url(url).header("x-goog-api-key", apiKey).post(body.toRequestBody(JSON)).build())

    private fun execute(request: Request): String = http.newCall(request).execute().use { response ->
        val text = response.body?.string().orEmpty()
        if (!response.isSuccessful) throw error("Anfrage", response.code, text)
        text
    }

    private fun error(step: String, code: Int, body: String?): Exception =
        if (code == 429) {
            QuotaExceededException(GeminiAnalyzer.quotaMessage(body.orEmpty()))
        } else {
            TranscriptionException("Gemini $step fehlgeschlagen (HTTP $code): ${body.orEmpty().take(300)}")
        }

    companion object {
        private const val MAX_POLLS = 90
        private val JSON = "application/json".toMediaType()
        private val json = Json { ignoreUnknownKeys = true }

        internal val PROMPT = """
            Transkribiere dieses Gespräch wortgetreu in der gesprochenen Sprache.
            Trenne die Sprecher und benenne sie in der Reihenfolge ihres ersten Auftretens mit A, B, C usw.
            Beginne bei jedem Sprecherwechsel einen neuen Eintrag. Gib als "start" den Beginn des Beitrags
            im Format MM:SS bzw. H:MM:SS an. Lass nichts weg und fasse nichts zusammen.
            Wenn nichts Verständliches gesprochen wird, gib eine leere Liste zurück.
        """.trimIndent()

        fun mimeTypeFor(file: File): String = when (file.extension.lowercase()) {
            "aac" -> "audio/aac"
            "mp3" -> "audio/mp3"
            "wav" -> "audio/wav"
            "ogg" -> "audio/ogg"
            "flac" -> "audio/flac"
            "m4a", "mp4" -> "audio/mp4"
            else -> "audio/aac"
        }

        /** "01:02" → 62000, "1:02:03" → 3723000, ungültig → 0. */
        internal fun parseTimestamp(value: String?): Long {
            val parts = value?.trim()?.split(":")?.map { it.toDoubleOrNull() ?: return 0 } ?: return 0
            val seconds = parts.fold(0.0) { acc, p -> acc * 60 + p }
            return (seconds * 1000).toLong()
        }

        private fun defaultClient() = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.MINUTES)
            .readTimeout(10, TimeUnit.MINUTES)
            .build()
    }
}
