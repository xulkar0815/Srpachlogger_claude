package de.sprachki.app.recording

import android.annotation.SuppressLint
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import de.sprachki.core.AutoGain
import de.sprachki.core.LiveAnalyzer
import de.sprachki.core.LiveFindings
import de.sprachki.core.LiveTranscriptionClient
import de.sprachki.core.LiveTranscriptionListener
import de.sprachki.core.QuotaExceededException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/** Was der Live-Bildschirm anzeigt. */
data class LiveState(
    val active: Boolean = false,
    val segments: List<String> = emptyList(),
    val interim: String = "",
    val findings: LiveFindings = LiveFindings(emptyList(), emptyList()),
    val analyzing: Boolean = false,
    /** Mikrofonpegel 0..1 für die Anzeige. */
    val level: Float = 0f,
    val error: String? = null,
) {
    val transcript: String get() = segments.joinToString("\n")
}

/**
 * Nimmt im Live-Modus über AudioRecord auf (PCM 16 kHz), schreibt eine WAV-Datei,
 * streamt das Audio zur Live-Transkription und wertet regelmäßig aus.
 */
class LiveSession(
    private val scope: CoroutineScope,
    private val geminiKey: String,
    private val analysisModel: String,
    private val output: File,
    private val useVoiceCommunication: Boolean,
    private val device: AudioDeviceInfo?,
) {
    private var record: AudioRecord? = null
    private var readJob: Job? = null
    private var analysisJob: Job? = null
    private var writer: WavWriter? = null
    private var client: LiveTranscriptionClient? = null

    @SuppressLint("MissingPermission") // Berechtigung wird vor dem Start in der Oberfläche geprüft.
    fun start() {
        _state.value = LiveState(active = true)
        val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val audioRecord = AudioRecord(
            if (useVoiceCommunication) MediaRecorder.AudioSource.VOICE_COMMUNICATION else MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuffer, CHUNK_BYTES * 4),
        )
        check(audioRecord.state == AudioRecord.STATE_INITIALIZED) { "Mikrofon konnte nicht geöffnet werden" }
        if (device != null) audioRecord.setPreferredDevice(device)
        record = audioRecord
        writer = WavWriter(output, SAMPLE_RATE)

        client = LiveTranscriptionClient(
            apiKey = geminiKey,
            listener = object : LiveTranscriptionListener {
                override fun onInterim(text: String) = _state.update { it.copy(interim = text) }
                override fun onFinal(text: String) =
                    _state.update { it.copy(segments = it.segments + text, interim = "", error = null) }
                override fun onError(message: String) = _state.update { it.copy(error = message) }
            },
        ).also { it.start() }

        audioRecord.startRecording()
        readJob = scope.launch(Dispatchers.IO) {
            val buffer = ByteArray(CHUNK_BYTES)
            val gain = AutoGain()
            var tick = 0
            while (isActive) {
                val n = audioRecord.read(buffer, 0, buffer.size)
                if (n <= 0) continue
                gain.process(buffer, n)
                if (++tick % 3 == 0) _state.update { it.copy(level = gain.level) }
                writer?.write(buffer, n)
                client?.sendPcm(buffer.copyOf(n))
            }
        }
        analysisJob = scope.launch(Dispatchers.IO) { analysisLoop() }
    }

    private suspend fun analysisLoop() {
        val analyzer = LiveAnalyzer(geminiKey, analysisModel)
        var analyzedChars = 0
        while (scope.isActive) {
            delay(ANALYSIS_INTERVAL_MS)
            val current = _state.value
            // Nur auswerten, wenn genug Neues gesagt wurde – spart Anfragen im Gratis-Tarif.
            if (current.transcript.length - analyzedChars < MIN_NEW_CHARS) continue
            analyzedChars = current.transcript.length
            _state.update { it.copy(analyzing = true) }
            try {
                val new = analyzer.update(current.transcript, current.findings)
                _state.update {
                    val tasks = it.findings.tasks + new.tasks.filter { t -> it.findings.tasks.none { k -> k.task.equals(t.task, true) } }
                    val answers = it.findings.answers +
                        new.answers.filter { a -> it.findings.answers.none { k -> k.question.equals(a.question, true) } }
                    it.copy(findings = LiveFindings(tasks, answers), analyzing = false)
                }
            } catch (e: QuotaExceededException) {
                _state.update {
                    it.copy(analyzing = false, error = "Google-Limit erreicht, Live-Auswertung pausiert. Das Transkript läuft weiter.")
                }
                return
            } catch (e: Exception) {
                Log.w(TAG, "Live-Auswertung fehlgeschlagen", e)
                _state.update { it.copy(analyzing = false, error = e.message) }
            }
        }
    }

    /** Beendet die Aufnahme und liefert das Ergebnis der Live-Auswertung als Markdown (oder null). */
    suspend fun stop(): String? {
        readJob?.cancel()
        analysisJob?.cancel()
        runCatching { record?.stop() }
        readJob?.join()
        record?.release()
        record = null
        writer?.close()
        writer = null
        client?.stop()
        client = null
        val final = _state.value
        _state.value = LiveState()
        return final.toMarkdown()
    }

    companion object {
        private const val TAG = "LiveSession"
        const val SAMPLE_RATE = 16_000
        private const val CHUNK_BYTES = SAMPLE_RATE * 2 / 10 // 100 ms
        private const val ANALYSIS_INTERVAL_MS = 90_000L
        private const val MIN_NEW_CHARS = 150

        private val _state = MutableStateFlow(LiveState())
        val state: StateFlow<LiveState> = _state.asStateFlow()
    }
}

fun LiveState.toMarkdown(): String? {
    if (findings.tasks.isEmpty() && findings.answers.isEmpty()) return null
    return buildString {
        if (findings.tasks.isNotEmpty()) {
            append("## Aufträge (live erkannt)\n")
            findings.tasks.forEach { t ->
                append("- [ ] ").append(t.task)
                val meta = listOfNotNull(t.owner, t.due)
                if (meta.isNotEmpty()) append(" (").append(meta.joinToString(", ")).append(")")
                append('\n')
            }
        }
        if (findings.answers.isNotEmpty()) {
            if (isNotEmpty()) append('\n')
            append("## Fragen & Antworten (live)\n")
            findings.answers.forEach { a -> append("**").append(a.question).append("**\n").append(a.answer).append("\n\n") }
        }
    }.trim()
}
