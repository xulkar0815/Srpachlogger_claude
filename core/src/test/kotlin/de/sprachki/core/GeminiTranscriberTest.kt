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

class GeminiTranscriberTest {
    private lateinit var server: MockWebServer
    private lateinit var audio: File

    @BeforeTest
    fun setUp() {
        server = MockWebServer().apply { start() }
        audio = File.createTempFile("aufnahme", ".aac").apply { writeBytes(byteArrayOf(1, 2, 3)) }
    }

    @AfterTest
    fun tearDown() {
        server.shutdown()
        audio.delete()
    }

    private fun transcriber() =
        GeminiTranscriber("g-key", model = "gemini-test", baseUrl = server.url("/").toString(), pollIntervalMs = 1)

    private fun enqueueUpload(state: String) {
        server.enqueue(MockResponse().addHeader("x-goog-upload-url", server.url("/upload-session/1").toString()))
        server.enqueue(
            MockResponse().setBody(
                """{"file":{"name":"files/abc","uri":"https://files.example/abc","mimeType":"audio/aac","state":"$state"}}""",
            ),
        )
    }

    @Test
    fun uploadsWaitsAndParsesUtterances() = runTest {
        enqueueUpload("PROCESSING")
        server.enqueue(MockResponse().setBody("""{"name":"files/abc","uri":"https://files.example/abc","mimeType":"audio/aac","state":"ACTIVE"}"""))
        val transcriptJson = """{"utterances":[{"speaker":"A","start":"00:01","text":"Guten Morgen."},{"speaker":"B","start":"1:00:05","text":"Hallo!"}]}"""
        server.enqueue(
            MockResponse().setBody(
                """{"candidates":[{"content":{"parts":[{"text":${kotlinx.serialization.json.JsonPrimitive(transcriptJson)}}]},"finishReason":"STOP"}]}""",
            ),
        )
        server.enqueue(MockResponse()) // DELETE

        val result = transcriber().transcribe(audio)

        assertEquals(listOf("A", "B"), result.utterances.map { it.speaker })
        assertEquals(1_000, result.utterances[0].startMs)
        assertEquals(3_605_000, result.utterances[1].startMs)
        assertEquals(3_605_000, result.utterances[0].endMs)

        val start = server.takeRequest()
        assertEquals("/upload/v1beta/files", start.path)
        assertEquals("start", start.getHeader("X-Goog-Upload-Command"))
        assertEquals("audio/aac", start.getHeader("X-Goog-Upload-Header-Content-Type"))
        assertEquals("upload, finalize", server.takeRequest().getHeader("X-Goog-Upload-Command"))
        assertEquals("/v1beta/files/abc", server.takeRequest().path)
        val generate = server.takeRequest()
        assertEquals("/v1beta/models/gemini-test:generateContent", generate.path)
        val body = generate.body.readUtf8()
        assertTrue(body.contains("https://files.example/abc"), body)
        assertTrue(body.contains("responseSchema"), body)
        val delete = server.takeRequest()
        assertEquals("DELETE", delete.method)
    }

    @Test
    fun failsWhenFileProcessingFails() = runTest {
        enqueueUpload("FAILED")
        server.enqueue(MockResponse()) // DELETE
        assertFailsWith<TranscriptionException> { transcriber().transcribe(audio) }
    }

    @Test
    fun parsesTimestamps() {
        assertEquals(62_000, GeminiTranscriber.parseTimestamp("01:02"))
        assertEquals(3_723_000, GeminiTranscriber.parseTimestamp("1:02:03"))
        assertEquals(0, GeminiTranscriber.parseTimestamp("kaputt"))
    }
}
