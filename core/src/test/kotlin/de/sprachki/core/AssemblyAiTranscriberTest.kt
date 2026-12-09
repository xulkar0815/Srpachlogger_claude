package de.sprachki.core

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AssemblyAiTranscriberTest {
    private lateinit var server: MockWebServer
    private lateinit var audio: File

    @BeforeTest
    fun setUp() {
        server = MockWebServer().apply { start() }
        audio = File.createTempFile("aufnahme", ".m4a").apply { writeBytes(byteArrayOf(1, 2, 3)) }
    }

    @AfterTest
    fun tearDown() {
        server.shutdown()
        audio.delete()
    }

    private fun transcriber() = AssemblyAiTranscriber(
        apiKey = "test-key",
        baseUrl = server.url("/").toString(),
        pollIntervalMs = 1,
    )

    @Test
    fun uploadsCreatesJobAndPollsUntilCompleted() = runTest {
        server.enqueue(MockResponse().setBody("""{"upload_url":"https://cdn.example/a"}"""))
        server.enqueue(MockResponse().setBody("""{"id":"t1","status":"queued"}"""))
        server.enqueue(MockResponse().setBody("""{"id":"t1","status":"processing"}"""))
        server.enqueue(
            MockResponse().setBody(
                """{"id":"t1","status":"completed","text":"Hallo Welt","utterances":[
                   {"speaker":"A","text":"Hallo","start":0,"end":500,"confidence":0.9,"words":[]},
                   {"speaker":"B","text":"Welt","start":600,"end":900,"confidence":0.9,"words":[]}]}""",
            ),
        )

        val result = transcriber().transcribe(audio)

        assertEquals(listOf("A", "B"), result.utterances.map { it.speaker })
        assertEquals("Hallo Welt", result.text)

        val upload = server.takeRequest()
        assertEquals("/v2/upload", upload.path)
        assertEquals("test-key", upload.getHeader("authorization"))
        val create = server.takeRequest()
        assertEquals("/v2/transcript", create.path)
        val body = create.body.readUtf8()
        assertTrue(body.contains("\"speaker_labels\":true"), body)
        assertTrue(body.contains("\"language_code\":\"de\""), body)
        assertEquals("/v2/transcript/t1", server.takeRequest().path)
    }

    @Test
    fun reportsApiError() = runTest {
        server.enqueue(MockResponse().setBody("""{"upload_url":"https://cdn.example/a"}"""))
        server.enqueue(MockResponse().setBody("""{"id":"t1","status":"queued"}"""))
        server.enqueue(MockResponse().setBody("""{"id":"t1","status":"error","error":"Audio zu kurz"}"""))

        val e = assertFailsWith<TranscriptionException> { transcriber().transcribe(audio) }
        assertTrue(e.message!!.contains("Audio zu kurz"))
    }
}
