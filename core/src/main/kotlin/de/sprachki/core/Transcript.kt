package de.sprachki.core

/** Ein Redebeitrag eines Sprechers mit Zeitstempeln in Millisekunden. */
data class Utterance(
    val speaker: String,
    val text: String,
    val startMs: Long,
    val endMs: Long,
)

/** Ergebnis einer Transkription mit Sprechertrennung. */
data class Transcript(
    val text: String,
    val utterances: List<Utterance>,
) {
    /**
     * Lesbare Form mit Sprecher und Zeitmarke je Beitrag, z. B.
     * "[00:12] Sprecher A: Guten Morgen".
     */
    fun toDialog(): String =
        if (utterances.isEmpty()) {
            text
        } else {
            utterances.joinToString("\n") { "[${formatTimestamp(it.startMs)}] Sprecher ${it.speaker}: ${it.text}" }
        }
}

internal fun formatTimestamp(ms: Long): String {
    val totalSeconds = ms / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%02d:%02d".format(minutes, seconds)
    }
}

/** Austauschbarer Speech-to-Text-Dienst. */
interface Transcriber {
    suspend fun transcribe(audio: java.io.File, onStatus: (String) -> Unit = {}): Transcript
}

class TranscriptionException(message: String, cause: Throwable? = null) : Exception(message, cause)
