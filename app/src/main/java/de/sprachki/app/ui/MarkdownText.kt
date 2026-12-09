package de.sprachki.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

/**
 * Zeigt das einfache Markdown der Auswertungen formatiert an:
 * Überschriften (#, ##, ###), Aufzählungen (-, *), Checkboxen (- [ ]), **fett** und _kursiv_.
 */
@Composable
fun MarkdownText(markdown: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        markdown.lines().forEach { raw ->
            val line = raw.trimEnd()
            val trimmed = line.trimStart()
            when {
                trimmed.isEmpty() -> Text("", style = MaterialTheme.typography.bodySmall)
                trimmed.startsWith("#") -> {
                    val level = trimmed.takeWhile { it == '#' }.length
                    val style = when (level) {
                        1 -> MaterialTheme.typography.titleLarge
                        2 -> MaterialTheme.typography.titleMedium
                        else -> MaterialTheme.typography.titleSmall
                    }
                    Text(inline(trimmed.drop(level).trim()), style = style, modifier = Modifier.padding(top = 8.dp))
                }
                trimmed.startsWith("- [ ]") || trimmed.startsWith("- [x]", ignoreCase = true) -> {
                    val done = !trimmed.startsWith("- [ ]")
                    Bullet(if (done) "☑" else "☐", trimmed.drop(5).trim(), indent(line))
                }
                trimmed.startsWith("- ") || trimmed.startsWith("* ") ->
                    Bullet("•", trimmed.drop(2), indent(line))
                trimmed.matches(Regex("^\\d+[.)] .*")) -> {
                    val number = trimmed.substringBefore(' ')
                    Bullet(number, trimmed.substringAfter(' '), indent(line))
                }
                else -> Text(inline(trimmed), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun Bullet(marker: String, text: String, indentLevel: Int) {
    Row(Modifier.padding(start = (indentLevel * 16).dp)) {
        Text(marker, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(24.dp))
        Text(inline(text), style = MaterialTheme.typography.bodyMedium)
    }
}

private fun indent(line: String): Int = (line.length - line.trimStart().length) / 2

/** Wandelt **fett**, __fett__, *kursiv* und _kursiv_ in formatierten Text um. */
internal fun inline(text: String): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < text.length) {
        val bold = text.startsWith("**", i) || text.startsWith("__", i)
        if (bold) {
            val marker = text.substring(i, i + 2)
            val end = text.indexOf(marker, i + 2)
            if (end > i + 2) {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(text.substring(i + 2, end)) }
                i = end + 2
                continue
            }
        }
        val c = text[i]
        if ((c == '*' || c == '_') && i + 1 < text.length && text[i + 1] != ' ') {
            val end = text.indexOf(c, i + 1)
            // Unterstriche mitten im Wort (z. B. Dateinamen) nicht als kursiv deuten.
            val wordBoundary = i == 0 || !text[i - 1].isLetterOrDigit()
            if (end > i + 1 && wordBoundary) {
                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(text.substring(i + 1, end)) }
                i = end + 1
                continue
            }
        }
        append(c)
        i++
    }
}
