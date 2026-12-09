package de.sprachki.app.ui

import de.sprachki.app.data.ProcessingStatus

fun formatDuration(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

fun ProcessingStatus.label(): String = when (this) {
    ProcessingStatus.RECORDED -> "Aufgenommen"
    ProcessingStatus.QUEUED -> "In Warteschlange"
    ProcessingStatus.TRANSCRIBING -> "Wird transkribiert"
    ProcessingStatus.ANALYZING -> "Wird ausgewertet"
    ProcessingStatus.DONE -> "Ausgewertet"
    ProcessingStatus.ERROR -> "Fehler"
}
