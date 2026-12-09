package de.sprachki.core

import kotlinx.coroutines.test.runTest
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LiveTest {
    private lateinit var server: MockWebServer

    @BeforeTest
    fun setUp() {
        server = MockWebServer().apply { start() }
    }

    @AfterTest
    fun tearDown() = server.shutdown()

    @Test
    fun liveClientSendsSetupThenAudioAndReportsTranscripts() {
        val received = CopyOnWriteArrayList<String>()
        val gotAudio = CountDownLatch(1)
        server.enqueue(
            MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    received += text
                    if (text.contains("\"setup\"")) {
                        webSocket.send("""{"setupComplete":{}}""")
                    } else if (text.contains("realtimeInput") && text.contains("audio/pcm")) {
                        webSocket.send("""{"serverContent":{"interimInputTranscription":{"text":"Wir mach"}}}""")
                        webSocket.send("""{"serverContent":{"inputTranscription":{"text":" Wir machen das bis Freitag. "}}}""")
                        gotAudio.countDown()
                    }
                }

                override fun onOpen(webSocket: WebSocket, response: Response) {}
            }),
        )

        val finals = CopyOnWriteArrayList<String>()
        val interims = CopyOnWriteArrayList<String>()
        val gotFinal = CountDownLatch(1)
        val client = LiveTranscriptionClient(
            apiKey = "k",
            baseUrl = server.url("/").toString().trimEnd('/').replace("http", "ws"),
            listener = object : LiveTranscriptionListener {
                override fun onInterim(text: String) { interims += text }
                override fun onFinal(text: String) { finals += text; gotFinal.countDown() }
            },
        )
        client.start()
        client.sendPcm(ByteArray(3200)) // wird gepuffert, bis setupComplete kommt
        assertTrue(gotAudio.await(5, TimeUnit.SECONDS), "Audio kam nicht an: $received")
        assertTrue(gotFinal.await(5, TimeUnit.SECONDS))
        client.stop()

        assertTrue(received.first().contains("gemini-3.5-transcribe-live"), received.first())
        assertTrue(received.first().contains("de-DE"))
        assertEquals(listOf("Wir machen das bis Freitag."), finals)
        assertEquals(listOf("Wir mach"), interims)
        assertTrue(server.takeRequest().path!!.contains("BidiGenerateContent?key=k"))
    }

    @Test
    fun liveAnalyzerParsesNewTasksAndAnswers() = runTest {
        val payload = """{"tasks":[{"task":"Angebot schicken","owner":"Sebastian","due":"Freitag"},{"task":"  "}],
            "answers":[{"question":"Wie hoch ist die Zugspitze?","answer":"Etwa 2962 Meter."}]}"""
        server.enqueue(
            MockResponse().setBody(
                """{"candidates":[{"content":{"parts":[{"text":${kotlinx.serialization.json.JsonPrimitive(payload)}}]}}]}""",
            ),
        )
        val analyzer = LiveAnalyzer("k", model = "m", baseUrl = server.url("/").toString())
        val known = LiveFindings(listOf(LiveTask("Termin festlegen", null, null)), emptyList())

        val result = analyzer.update("… Transkript …", known)

        assertEquals(listOf(LiveTask("Angebot schicken", "Sebastian", "Freitag")), result.tasks)
        assertEquals("Etwa 2962 Meter.", result.answers.single().answer)
        val body = server.takeRequest().body.readUtf8()
        assertTrue(body.contains("Termin festlegen"), body)
        assertTrue(body.contains("responseSchema"), body)
    }
}
