package de.sprachki.core

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class GeminiAnalyzerTest {
    private lateinit var server: MockWebServer
    private val transcript = Transcript("", listOf(Utterance("A", "Wir verschieben das Release.", 0, 1000)))

    @BeforeTest
    fun setUp() {
        server = MockWebServer().apply { start() }
    }

    @AfterTest
    fun tearDown() = server.shutdown()

    private fun analyzer() = GeminiAnalyzer("g-key", model = "gemini-test", baseUrl = server.url("/").toString())

    @Test
    fun sendsPromptAndReturnsText() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"candidates":[{"content":{"role":"model","parts":[
                   {"text":"denke nach","thought":true},
                   {"text":"## Zusammenfassung\nRelease verschoben."}]},"finishReason":"STOP"}]}""",
            ),
        )

        val result = analyzer().analyze(transcript, "Teammeeting")

        assertEquals("## Zusammenfassung\nRelease verschoben.", result)
        val request = server.takeRequest()
        assertEquals("/v1beta/models/gemini-test:generateContent", request.path)
        assertEquals("g-key", request.getHeader("x-goog-api-key"))
        val body = request.body.readUtf8()
        assertTrue(body.contains("Sprecher A: Wir verschieben das Release."), body)
        assertTrue(body.contains("systemInstruction"), body)
    }

    @Test
    fun reportsBlockedPrompt() = runTest {
        server.enqueue(MockResponse().setBody("""{"promptFeedback":{"blockReason":"SAFETY"}}"""))
        val e = assertFailsWith<AnalysisException> { analyzer().analyze(transcript, null) }
        assertTrue(e.message!!.contains("SAFETY"))
    }

    @Test
    fun fallsBackToLiteModelOnQuotaError() = runTest {
        server.enqueue(MockResponse().setResponseCode(429).setBody("""{"error":{"message":"Quota exceeded","status":"RESOURCE_EXHAUSTED"}}"""))
        server.enqueue(MockResponse().setBody("""{"candidates":[{"content":{"parts":[{"text":"ok"}]},"finishReason":"STOP"}]}"""))

        assertEquals("ok", analyzer().analyze(transcript, null))
        server.takeRequest()
        assertEquals("/v1beta/models/${GeminiAnalyzer.LITE_MODEL}:generateContent", server.takeRequest().path)
    }

    @Test
    fun reportsQuotaWhenFallbackIsAlsoLimited() = runTest {
        repeat(2) {
            server.enqueue(MockResponse().setResponseCode(429).setBody("""{"error":{"message":"Quota exceeded","status":"RESOURCE_EXHAUSTED"}}"""))
        }
        val e = assertFailsWith<QuotaExceededException> { analyzer().analyze(transcript, null) }
        assertTrue(e.message!!.contains("Quota exceeded"), e.message)
    }
}
