package de.sprachki.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Transkription über die AssemblyAI REST-API (Upload, Auftrag anlegen, Status abfragen).
 * Mit [euRegion] = true laufen Daten und Verarbeitung über die EU-Instanz.
 */
class AssemblyAiTranscriber(
    private val apiKey: String,
    euRegion: Boolean = true,
    private val languageCode: String = "de",
    private val pollIntervalMs: Long = 3_000,
    baseUrl: String? = null,
    private val http: OkHttpClient = defaultClient(),
) : Transcriber {

    private val baseUrl: String = (baseUrl ?: if (euRegion) EU_BASE_URL else US_BASE_URL).trimEnd('/')

    override suspend fun transcribe(audio: File, onStatus: (String) -> Unit): Transcript =
        withContext(Dispatchers.IO) {
            require(apiKey.isNotBlank()) { "AssemblyAI-Schlüssel fehlt" }
            onStatus("Audio wird hochgeladen")
            val uploadUrl = upload(audio)
            onStatus("Transkription gestartet")
            val id = createJob(uploadUrl)
            while (true) {
                val job = fetchJob(id)
                when (job.status) {
                    "completed" -> return@withContext job.toTranscript()
                    "error" -> throw TranscriptionException("AssemblyAI meldet Fehler: ${job.error ?: "unbekannt"}")
                    else -> onStatus("Transkription läuft (${job.status})")
                }
                delay(pollIntervalMs)
            }
            @Suppress("UNREACHABLE_CODE")
            error("unreachable")
        }

    private fun upload(audio: File): String {
        val request = Request.Builder()
            .url("$baseUrl/v2/upload")
            .header("authorization", apiKey)
            .post(audio.asRequestBody("application/octet-stream".toMediaType()))
            .build()
        val body = execute(request)
        return json.decodeFromString<UploadResponse>(body).uploadUrl
    }

    private fun createJob(audioUrl: String): String {
        val payload = json.encodeToString(
            CreateTranscriptRequest(audioUrl = audioUrl, speakerLabels = true, languageCode = languageCode),
        )
        val request = Request.Builder()
            .url("$baseUrl/v2/transcript")
            .header("authorization", apiKey)
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()
        return json.decodeFromString<TranscriptJob>(execute(request)).id
    }

    private fun fetchJob(id: String): TranscriptJob {
        val request = Request.Builder()
            .url("$baseUrl/v2/transcript/$id")
            .header("authorization", apiKey)
            .get()
            .build()
        return json.decodeFromString(execute(request))
    }

    private fun execute(request: Request): String =
        http.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw TranscriptionException("AssemblyAI HTTP ${response.code}: ${body.take(300)}")
            }
            body
        }

    @Serializable
    internal data class UploadResponse(@SerialName("upload_url") val uploadUrl: String)

    @Serializable
    internal data class CreateTranscriptRequest(
        @SerialName("audio_url") val audioUrl: String,
        @SerialName("speaker_labels") val speakerLabels: Boolean,
        @SerialName("language_code") val languageCode: String,
    )

    @Serializable
    internal data class TranscriptJob(
        val id: String,
        val status: String,
        val text: String? = null,
        val error: String? = null,
        val utterances: List<ApiUtterance>? = null,
    ) {
        fun toTranscript() = Transcript(
            text = text.orEmpty(),
            utterances = utterances.orEmpty().map { Utterance(it.speaker, it.text, it.start, it.end) },
        )
    }

    @Serializable
    internal data class ApiUtterance(
        val speaker: String,
        val text: String,
        val start: Long,
        val end: Long,
    )

    companion object {
        const val EU_BASE_URL = "https://api.eu.assemblyai.com"
        const val US_BASE_URL = "https://api.assemblyai.com"

        private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

        private fun defaultClient() = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.MINUTES)
            .readTimeout(2, TimeUnit.MINUTES)
            .build()
    }
}
