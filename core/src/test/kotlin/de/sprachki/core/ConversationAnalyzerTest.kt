package de.sprachki.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ConversationAnalyzerTest {
    @Test
    fun requestContainsTranscriptAndModel() {
        val analyzer = ConversationAnalyzer(apiKey = "test")
        val params = analyzer.buildParams(
            Transcript("", listOf(Utterance("A", "Wir verschieben das Release.", 0, 1000))),
            context = "Teammeeting",
        )
        assertEquals(ConversationAnalyzer.DEFAULT_MODEL, params.model().asString())
        val json = params._body().toString()
        assertTrue(json.contains("Sprecher A: Wir verschieben das Release."), json)
        assertTrue(json.contains("Teammeeting"), json)
    }
}
