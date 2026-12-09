package de.sprachki.app.recording

import java.io.File
import java.io.RandomAccessFile

/** Schreibt PCM 16 bit mono als WAV-Datei; der Kopf wird beim Schließen mit der Länge ergänzt. */
class WavWriter(file: File, private val sampleRate: Int) {
    private val raf = RandomAccessFile(file, "rw").apply {
        setLength(0)
        write(ByteArray(HEADER_SIZE))
    }
    private var dataBytes = 0L

    fun write(pcm: ByteArray, length: Int = pcm.size) {
        raf.write(pcm, 0, length)
        dataBytes += length
    }

    fun close() {
        raf.seek(0)
        raf.write(header(dataBytes))
        raf.close()
    }

    private fun header(dataLen: Long): ByteArray {
        val byteRate = sampleRate * 2
        val b = java.nio.ByteBuffer.allocate(HEADER_SIZE).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt((36 + dataLen).toInt()).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
        b.putInt(sampleRate).putInt(byteRate).putShort(2).putShort(16)
        b.put("data".toByteArray()).putInt(dataLen.toInt())
        return b.array()
    }

    private companion object {
        const val HEADER_SIZE = 44
    }
}
