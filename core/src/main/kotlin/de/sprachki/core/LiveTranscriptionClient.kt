package de.sprachki.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.Base64
import java.util.concurrent.TimeUnit

/** Ereignisse der Live-Transkription. Werden auf einem OkHttp-Thread aufgerufen. */
interface LiveTranscriptionListener {
    /** Vorläufiger Text des gerade gesprochenen Satzes (wird laufend ersetzt). */
    fun onInterim(text: String) {}

    /** Endgültiger Text eines Abschnitts (nach einer Sprechpause). */
    fun onFinal(text: String)

    fun onError(message: String) {}
}

/**
 * Live-Transkription über die Gemini Live API (WebSocket, PCM 16 kHz mono).
 * Eine Sitzung hält höchstens ca. 10 Minuten, deshalb wird nach [rotateAfterMs] oder bei einer
 * "goAway"-Meldung nahtlos eine neue Sitzung aufgebaut; die alte wird erst danach geschlossen.
 */
class LiveTranscriptionClient(
    private val apiKey: String,
    private val listener: LiveTranscriptionListener,
    private val model: String = DEFAULT_MODEL,
    private val languageCode: String = "de-DE",
    private val baseUrl: String = BASE_URL,
    private val rotateAfterMs: Long = 9 * 60 * 1000L,
    private val clock: () -> Long = System::currentTimeMillis,
    private val http: OkHttpClient = defaultClient(),
) {
    private inner class Session {
        @Volatile var ready = false
        @Volatile var closed = false
        val startedAt = clock()
        val pending = ArrayDeque<ByteArray>()
        lateinit var socket: WebSocket

        fun open() {
            val url = "$baseUrl/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$apiKey"
            socket = http.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send(setupMessage().toString())
                }

                override fun onMessage(webSocket: WebSocket, text: String) = handle(text)

                override fun onMessage(webSocket: WebSocket, bytes: okio.ByteString) = handle(bytes.utf8())

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    closed = true
                    if (this@Session === active && running) {
                        listener.onError("Live-Verbindung unterbrochen: ${t.message ?: response?.code}")
                        reconnect()
                    }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    closed = true
                    if (this@Session === active && running) reconnect()
                }
            })
        }

        private fun handle(text: String) {
            val msg = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
            if (msg.containsKey("setupComplete")) {
                synchronized(lock) {
                    ready = true
                    while (pending.isNotEmpty()) sendAudio(pending.removeFirst())
                    // Neue Sitzung ist bereit: alte sauber beenden.
                    if (this === active) retireOld()
                }
            }
            if (msg.containsKey("goAway")) rotate()
            val content = msg["serverContent"] as? JsonObject ?: return
            textOf(content, "interimInputTranscription")?.let { listener.onInterim(it) }
            textOf(content, "inputTranscription")?.let { if (it.isNotBlank()) listener.onFinal(it.trim()) }
        }

        fun send(pcm: ByteArray) {
            if (ready) sendAudio(pcm) else if (pending.size < MAX_PENDING_CHUNKS) pending.addLast(pcm)
        }

        private fun sendAudio(pcm: ByteArray) {
            socket.send(audioMessage(pcm))
        }

        fun finish() {
            if (closed) return
            runCatching { socket.send("""{"realtimeInput":{"audioStreamEnd":true}}""") }
            // Kurz warten lassen, damit letzte Abschnitte noch ankommen; dann schließen.
            Thread {
                Thread.sleep(FINISH_GRACE_MS)
                socket.close(1000, "fertig")
            }.apply { isDaemon = true }.start()
        }
    }

    private val lock = Any()
    @Volatile private var running = false
    private var active: Session? = null
    private var retiring: Session? = null

    fun start() {
        synchronized(lock) {
            running = true
            active = Session().also { it.open() }
        }
    }

    /** Ein Stück PCM-Audio (16 bit, 16 kHz, mono, little endian), idealerweise ca. 100 ms. */
    fun sendPcm(pcm: ByteArray) {
        synchronized(lock) {
            val session = active ?: return
            if (session.ready && clock() - session.startedAt > rotateAfterMs && retiring == null) rotateLocked()
            // Bis die neue Sitzung bereit ist, geht das Audio noch an die alte.
            val target = if (!session.ready && retiring != null) retiring!! else session
            target.send(pcm)
        }
    }

    fun stop() {
        synchronized(lock) {
            running = false
            retiring?.finish()
            active?.finish()
            retiring = null
            active = null
        }
    }

    private fun rotate() = synchronized(lock) { if (running && retiring == null) rotateLocked() }

    private fun rotateLocked() {
        retiring = active
        active = Session().also { it.open() }
    }

    private fun retireOld() {
        retiring?.finish()
        retiring = null
    }

    private fun reconnect() = synchronized(lock) {
        if (!running) return@synchronized
        active = Session().also { it.open() }
    }

    internal fun setupMessage(): JsonObject = buildJsonObject {
        putJsonObject("setup") {
            put("model", "models/$model")
            putJsonObject("generationConfig") { putJsonArray("responseModalities") { add("TEXT") } }
            putJsonObject("inputAudioTranscription") { putJsonArray("languageCodes") { add(languageCode) } }
        }
    }

    companion object {
        const val DEFAULT_MODEL = "gemini-3.5-transcribe-live"
        const val BASE_URL = "wss://generativelanguage.googleapis.com"
        private const val MAX_PENDING_CHUNKS = 200 // ca. 20 s Audio
        private const val FINISH_GRACE_MS = 4_000L
        private val json = Json { ignoreUnknownKeys = true }

        internal fun audioMessage(pcm: ByteArray): String =
            """{"realtimeInput":{"audio":{"data":"${Base64.getEncoder().encodeToString(pcm)}","mimeType":"audio/pcm;rate=16000"}}}"""

        private fun textOf(content: JsonObject, key: String): String? =
            (content[key] as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull

        private fun defaultClient() = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
    }
}
