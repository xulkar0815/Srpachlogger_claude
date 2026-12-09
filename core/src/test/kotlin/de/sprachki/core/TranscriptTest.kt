package de.sprachki.core

import kotlin.test.Test
import kotlin.test.assertEquals

class TranscriptTest {
    @Test
    fun dialogShowsSpeakersAndTimestamps() {
        val transcript = Transcript(
            text = "Hallo. Hi.",
            utterances = listOf(
                Utterance("A", "Hallo.", 0, 900),
                Utterance("B", "Hi.", 3_725_000, 3_726_000),
            ),
        )
        assertEquals("[00:00] Sprecher A: Hallo.\n[1:02:05] Sprecher B: Hi.", transcript.toDialog())
    }

    @Test
    fun dialogFallsBackToPlainText() {
        assertEquals("nur Text", Transcript("nur Text", emptyList()).toDialog())
    }
}
