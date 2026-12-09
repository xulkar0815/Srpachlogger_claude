package de.sprachki.core

/** Austauschbarer KI-Dienst, der ein Transkript auswertet und Markdown zurückgibt. */
interface Analyzer {
    suspend fun analyze(transcript: Transcript, context: String? = null): String
}

class AnalysisException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Der Anbieter hat wegen Kontingent/Rate-Limit abgelehnt (HTTP 429). Später erneut versuchen. */
class QuotaExceededException(message: String) : Exception(message)

/** Gemeinsamer Prompt für alle KI-Anbieter, damit die Auswertungen gleich aufgebaut sind. */
object AnalysisPrompt {
    val SYSTEM = """
        Du wertest Transkripte von Gesprächen aus, die automatisch per Spracherkennung erstellt wurden.
        Die Sprecher sind als "Sprecher A", "Sprecher B" usw. gekennzeichnet; die Erkennung kann Fehler enthalten.
        Wenn aus dem Gespräch hervorgeht, wer ein Sprecher ist, nenne den Namen zusätzlich in Klammern.

        Antworte auf Deutsch in Markdown mit genau diesen Abschnitten:
        ## Zusammenfassung
        Drei bis sechs Sätze: worum es ging und was herauskam.
        ## Kernpunkte
        Stichpunkte mit den wichtigsten Inhalten.
        ## Entscheidungen
        Getroffene Entscheidungen, oder "Keine" wenn es keine gab.
        ## Aufgaben
        Aufgaben als "- [ ] Was (Wer, bis wann)", soweit genannt; sonst "Keine".
        ## Antworten auf Fragen
        Beantworte jede Sachfrage, die im Gespräch gestellt wurde, direkt und knapp (höchstens drei Sätze),
        als "**Frage?**" gefolgt von der Antwort in der nächsten Zeile. Nutze dafür dein Allgemeinwissen.
        Wurde die Frage im Gespräch schon beantwortet, prüfe die Antwort und ergänze oder korrigiere sie
        bei Bedarf. Ist eine Antwort unsicher oder zeitabhängig, sag das dazu. Keine Fragen: "Keine".
        ## Offene Punkte
        Was ungeklärt blieb und sich nicht durch Wissen beantworten lässt (z. B. Entscheidungen, die noch
        ausstehen), oder "Keine".

        Für Zusammenfassung, Kernpunkte, Entscheidungen und Aufgaben gilt: Erfinde nichts, was nicht im
        Transkript steht.
    """.trimIndent()

    fun userMessage(transcript: Transcript, context: String?): String = buildString {
        if (!context.isNullOrBlank()) {
            append("Hinweis zum Gespräch: ").append(context.trim()).append("\n\n")
        }
        append("<transkript>\n")
        append(transcript.toDialog())
        append("\n</transkript>")
    }
}
