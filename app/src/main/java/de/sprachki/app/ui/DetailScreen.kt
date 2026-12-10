package de.sprachki.app.ui

import android.media.MediaPlayer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.sprachki.app.SprachkiApp
import de.sprachki.app.data.ProcessingStatus
import de.sprachki.app.processing.ProcessRecordingWorker
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(app: SprachkiApp, recordingId: Long, onBack: () -> Unit, onOpenSettings: () -> Unit) {
    val recording by remember(recordingId) { app.repository.observe(recordingId) }.collectAsState(initial = null)
    val settings by app.settings.settings.collectAsState()
    val scope = rememberCoroutineScope()

    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        onDispose { player?.release() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(recording?.title ?: "Aufnahme") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") }
                },
                actions = {
                    IconButton(onClick = {
                        scope.launch {
                            app.repository.delete(recordingId)
                            onBack()
                        }
                    }) { Icon(Icons.Filled.Delete, "Löschen") }
                },
            )
        },
    ) { padding ->
        val rec = recording ?: return@Scaffold
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("${formatDuration(rec.durationMs)} · ${rec.inputLabel}", style = MaterialTheme.typography.bodyMedium)
            Text(
                "Status: ${rec.status.label()}" + (rec.statusMessage?.let { " – $it" } ?: ""),
                style = MaterialTheme.typography.bodyMedium,
                color = if (rec.status == ProcessingStatus.ERROR) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
            if (rec.status in setOf(ProcessingStatus.QUEUED, ProcessingStatus.TRANSCRIBING, ProcessingStatus.ANALYZING)) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    val p = player ?: MediaPlayer().apply {
                        setDataSource(rec.filePath)
                        prepare()
                        setOnCompletionListener { playing = false }
                    }.also { player = it }
                    if (p.isPlaying) p.pause() else p.start()
                    playing = p.isPlaying
                }) { Text(if (playing) "Pause" else "Abspielen") }

                val busy = rec.status in setOf(ProcessingStatus.QUEUED, ProcessingStatus.TRANSCRIBING, ProcessingStatus.ANALYZING)
                if (busy) {
                    OutlinedButton(onClick = { scope.launch { ProcessRecordingWorker.cancel(app, rec.id) } }) {
                        Text("Abbrechen")
                    }
                } else {
                    Button(onClick = {
                        if (settings.isComplete) {
                            scope.launch { ProcessRecordingWorker.enqueue(app, rec.id) }
                        } else {
                            onOpenSettings()
                        }
                    }) {
                        Text(
                            when {
                                rec.transcript == null -> "Transkribieren & auswerten"
                                rec.analysis == null -> "Auswerten"
                                else -> "Neu auswerten"
                            },
                        )
                    }
                }
            }
            if (rec.transcript == null && rec.status == ProcessingStatus.RECORDED) {
                Text(
                    "Noch nicht transkribiert. Die Aufnahme wird erst übertragen, wenn du auf „Transkribieren & auswerten“ tippst.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            rec.liveNotes?.let {
                HorizontalDivider()
                Text("Live während des Gesprächs", style = MaterialTheme.typography.titleMedium)
                SelectionContainer { MarkdownText(it) }
            }
            rec.analysis?.let {
                HorizontalDivider()
                Text("Auswertung", style = MaterialTheme.typography.titleMedium)
                SelectionContainer { MarkdownText(it) }
            }
            rec.transcript?.let {
                HorizontalDivider()
                Text("Transkript", style = MaterialTheme.typography.titleMedium)
                SelectionContainer { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}
