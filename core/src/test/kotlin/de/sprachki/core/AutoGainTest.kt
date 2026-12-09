package de.sprachki.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AutoGainTest {
    private fun tone(amplitude: Int, samples: Int = 1600): ByteArray {
        val out = ByteArray(samples * 2)
        for (i in 0 until samples) {
            val v = (amplitude * sin(2 * PI * 440 * i / 16_000)).toInt()
            out[2 * i] = (v and 0xFF).toByte()
            out[2 * i + 1] = ((v shr 8) and 0xFF).toByte()
        }
        return out
    }

    private fun peak(pcm: ByteArray): Int = (0 until pcm.size / 2).maxOf {
        abs(((pcm[2 * it].toInt() and 0xFF) or (pcm[2 * it + 1].toInt() shl 8)).toShort().toInt())
    }

    @Test
    fun quietSpeechGetsLouderOverTime() {
        val agc = AutoGain()
        repeat(100) { agc.process(tone(600)) }
        val block = tone(600)
        agc.process(block)
        assertTrue(agc.gain > 4.0, "gain=${agc.gain}")
        assertTrue(peak(block) > 2_400)
    }

    @Test
    fun loudSpeechIsNotAmplifiedAndNeverClips() {
        val agc = AutoGain()
        val block = tone(30_000)
        agc.process(block)
        assertEquals(1.0, agc.gain)
        assertTrue(peak(block) <= Short.MAX_VALUE)
    }

    @Test
    fun silenceIsNotPumpedUp() {
        val agc = AutoGain()
        repeat(50) { agc.process(tone(50)) }
        assertEquals(1.0, agc.gain)
    }
}
