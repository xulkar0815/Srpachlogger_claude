package de.sprachki.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import kotlinx.coroutines.launch
import de.sprachki.app.processing.ProcessRecordingWorker
import de.sprachki.app.data.ProcessingStatus
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import de.sprachki.app.SprachkiApp
import de.sprachki.app.data.Recording
import de.sprachki.app.recording.AudioInput
import de.sprachki.app.recording.AudioInputs
import de.sprachki.app.recording.LiveSession
import de.sprachki.app.update.Updater
import de.sprachki.app.recording.RecorderState
import de.sprachki.app.recording.RecordingService
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.os.SystemClock

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(app: SprachkiApp, onOpenRecording: (Long) -> Unit, onOpenSettings: () -> Unit) {
    val context = LocalContext.current
    val recordings by app.repository.observeAll().collectAsState(initial = emptyList())
    val recorderState by RecordingService.state.collectAsState()
    val settings by app.settings.settings.collectAsState()
    val liveState by LiveSession.state.collectAsState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { Updater.check() }

    var inputs by remember { mutableStateOf(AudioInputs.list(context)) }
    var selected by remember { mutableStateOf(AudioInputs.PHONE) }
    var showConsent by remember { mutableStateOf(false) }

    val permissions = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(Manifest.permission.BLUETOOTH_CONNECT)
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        inputs = AudioInputs.list(context)
        if (result[Manifest.permission.RECORD_AUDIO] == true) showConsent = true
    }

    fun onRecordPressed() {
        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) showConsent = true else permissionLauncher.launch(missing.toTypedArray())
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Sprachki Mikro") },
                actions = {
                    IconButton(onClick = onOpenSettings) { Icon(Icons.Filled.Settings, "Einstellungen") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(horizontal = 16.dp),
        ) {
            UpdateBanner()

            if (!settings.isComplete) {
                Card(Modifier.fillMaxWidth().padding(vertical = 8.dp).clickable(onClick = onOpenSettings)) {
                    Text(
                        "Für die Auswertung fehlen noch API-Schlüssel. Hier tippen, um sie einzutragen.",
                        Modifier.padding(16.dp),
                    )
                }
            }

            RecorderPanel(
                state = recorderState,
                inputs = inputs,
                selected = selected,
                onSelect = { selected = it },
                onRefreshInputs = { inputs = AudioInputs.list(context) },
                onRecord = ::onRecordPressed,
                onStop = { RecordingService.stop(context) },
            )

            if (liveState.active) {
                LivePanel(liveState, Modifier.fillMaxSize())
                return@Column
            }

            if (settings.liveAvailable) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Live-Auswertung", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Transkript, Aufträge und Antworten schon während des Gesprächs",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Switch(
                        checked = settings.liveMode,
                        enabled = recorderState !is RecorderState.Recording,
                        onCheckedChange = { app.settings.save(settings.copy(liveMode = it)) },
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Text("Aufnahmen", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            if (recordings.isEmpty()) {
                Text("Noch keine Aufnahmen.", style = MaterialTheme.typography.bodyMedium)
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(recordings, key = { it.id }) { rec ->
                    RecordingRow(
                        rec,
                        onClick = { onOpenRecording(rec.id) },
                        onProcess = {
                            if (settings.isComplete) {
                                scope.launch { ProcessRecordingWorker.enqueue(app, rec.id) }
                            } else {
                                onOpenSettings()
                            }
                        },
                    )
                }
            }
        }
    }

    if (showConsent) {
        ConsentDialog(
            onConfirm = {
                showConsent = false
                RecordingService.start(context, selected)
            },
            onDismiss = { showConsent = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecorderPanel(
    state: RecorderState,
    inputs: List<AudioInput>,
    selected: AudioInput,
    onSelect: (AudioInput) -> Unit,
    onRefreshInputs: () -> Unit,
    onRecord: () -> Unit,
    onStop: () -> Unit,
) {
    val recording = state as? RecorderState.Recording
    var elapsed by remember { mutableLongStateOf(0L) }
    LaunchedEffect(recording) {
        while (recording != null) {
            elapsed = SystemClock.elapsedRealtime() - recording.startedElapsed
            delay(500)
        }
        elapsed = 0
    }

    Card(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            var expanded by remember { mutableStateOf(false) }
            ExposedDropdownMenuBox(
                expanded = expanded && recording == null,
                onExpandedChange = {
                    if (recording == null) {
                        if (!expanded) onRefreshInputs()
                        expanded = it
                    }
                },
            ) {
                OutlinedTextField(
                    value = recording?.inputLabel ?: selected.label,
                    onValueChange = {},
                    readOnly = true,
                    enabled = recording == null,
                    label = { Text("Mikrofon") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                    modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                )
                ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    inputs.forEach { input ->
                        DropdownMenuItem(
                            text = { Text(input.label) },
                            onClick = {
                                onSelect(input)
                                expanded = false
                            },
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            FilledIconButton(
                onClick = if (recording == null) onRecord else onStop,
                modifier = Modifier.size(88.dp),
                colors = if (recording != null) {
                    IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.error)
                } else {
                    IconButtonDefaults.filledIconButtonColors()
                },
            ) {
                Icon(
                    if (recording == null) Icons.Filled.Mic else Icons.Filled.Stop,
                    contentDescription = if (recording == null) "Aufnahme starten" else "Aufnahme stoppen",
                    modifier = Modifier.size(44.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                when (state) {
                    is RecorderState.Recording -> "Aufnahme läuft · ${formatDuration(elapsed)}"
                    is RecorderState.Failed -> "Fehler: ${state.message}"
                    RecorderState.Idle -> "Bereit"
                },
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

@Composable
private fun RecordingRow(rec: Recording, onClick: () -> Unit, onProcess: () -> Unit) {
    val date = remember(rec.createdAt) {
        SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY).format(Date(rec.createdAt))
    }
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(Modifier.padding(12.dp)) {
            Text(rec.title, style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(date, style = MaterialTheme.typography.bodySmall)
                Text(formatDuration(rec.durationMs), style = MaterialTheme.typography.bodySmall)
                Text(rec.status.label(), style = MaterialTheme.typography.bodySmall)
            }
            if (rec.transcript == null && rec.status in setOf(ProcessingStatus.RECORDED, ProcessingStatus.ERROR)) {
                TextButton(onClick = onProcess, contentPadding = PaddingValues(0.dp)) {
                    Text("Transkribieren & auswerten")
                }
            }
        }
    }
}

@Composable
private fun ConsentDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    var confirmed by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Einverständnis") },
        text = {
            Column {
                Text(
                    "Gespräche dürfen nur aufgenommen werden, wenn alle Beteiligten zustimmen. " +
                        "Heimliche Aufnahmen sind in Deutschland strafbar (§ 201 StGB). " +
                        "Zur Auswertung wird die Aufnahme an die in den Einstellungen gewählten Dienste übertragen.",
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = confirmed, onCheckedChange = { confirmed = it })
                    Text("Alle Beteiligten sind einverstanden.")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = confirmed) { Text("Aufnahme starten") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}
