package de.sprachki.core

import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Einfache automatische Lautstärkeanpassung für PCM 16 bit mono (little endian).
 * Hebt leise, entfernte Sprecher an, damit die Spracherkennung sie versteht, ohne zu übersteuern.
 */
class AutoGain(
    private val targetRms: Double = 3_000.0, // ca. -21 dBFS
    private val maxGain: Double = 8.0,
    private val noiseFloorRms: Double = 120.0,
) {
    var gain: Double = 1.0
        private set

    /** Pegel des letzten Blocks vor der Verstärkung, 0.0 (still) bis 1.0 (voll). */
    var level: Float = 0f
        private set

    /** Verstärkt den Block [pcm] (0 bis [length]) direkt im Array. */
    fun process(pcm: ByteArray, length: Int = pcm.size) {
        val samples = length / 2
        if (samples == 0) return
        var sum = 0.0
        for (i in 0 until samples) {
            val s = sample(pcm, i)
            sum += s.toDouble() * s
        }
        val rms = sqrt(sum / samples)
        level = ((20 * log10(maxOf(rms, 1.0) / 32768.0) + 60) / 60).coerceIn(0.0, 1.0).toFloat()

        // Nur bei Sprache nachregeln, nicht Stille/Rauschen hochziehen.
        if (rms > noiseFloorRms) {
            val wanted = (targetRms / rms).coerceIn(1.0, maxGain)
            // Schnell leiser werden, langsam lauter werden.
            gain = if (wanted < gain) wanted else gain + (wanted - gain) * 0.05
        }
        if (gain == 1.0) return
        for (i in 0 until samples) {
            val v = (sample(pcm, i) * gain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            pcm[2 * i] = (v and 0xFF).toByte()
            pcm[2 * i + 1] = ((v shr 8) and 0xFF).toByte()
        }
    }

    private fun sample(pcm: ByteArray, i: Int): Int =
        (pcm[2 * i].toInt() and 0xFF) or (pcm[2 * i + 1].toInt() shl 8)
}
