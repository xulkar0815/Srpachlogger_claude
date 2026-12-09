package de.sprachki.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import de.sprachki.app.recording.LiveState

/** Live-Ansicht während der Aufnahme: Aufträge, Antworten und mitlaufendes Transkript. */
@Composable
fun LivePanel(state: LiveState, modifier: Modifier = Modifier) {
    val listState = rememberLazyListState()
    val itemCount = state.findings.tasks.size + state.findings.answers.size + state.segments.size + 4
    LaunchedEffect(state.segments.size, state.interim.isNotEmpty()) {
        listState.animateScrollToItem(maxOf(0, itemCount - 1))
    }

    LazyColumn(modifier, state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Live-Auswertung", style = MaterialTheme.typography.titleMedium)
                if (state.analyzing) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Mikro-Pegel", style = MaterialTheme.typography.bodySmall)
                LinearProgressIndicator(progress = { state.level }, modifier = Modifier.weight(1f))
            }
            state.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }

        if (state.findings.tasks.isNotEmpty()) {
            item { Text("Aufträge", style = MaterialTheme.typography.titleSmall) }
            items(state.findings.tasks) { task ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text("☐ ${task.task}", style = MaterialTheme.typography.bodyMedium)
                        val meta = listOfNotNull(task.owner, task.due)
                        if (meta.isNotEmpty()) Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        if (state.findings.answers.isNotEmpty()) {
            item { Text("Fragen & Antworten", style = MaterialTheme.typography.titleSmall) }
            items(state.findings.answers) { qa ->
                Card(
                    Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(qa.question, style = MaterialTheme.typography.labelLarge)
                        Text(qa.answer, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        item { Text("Transkript", style = MaterialTheme.typography.titleSmall) }
        if (state.segments.isEmpty() && state.interim.isEmpty()) {
            item { Text("Warte auf Sprache …", style = MaterialTheme.typography.bodySmall) }
        }
        items(state.segments) { segment -> Text(segment, style = MaterialTheme.typography.bodyMedium) }
        if (state.interim.isNotEmpty()) {
            item { Text(state.interim, style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic) }
        }
    }
}
