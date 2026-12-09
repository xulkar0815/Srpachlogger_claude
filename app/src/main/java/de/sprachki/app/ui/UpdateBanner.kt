package de.sprachki.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import de.sprachki.app.update.UpdateState
import de.sprachki.app.update.Updater
import kotlinx.coroutines.launch

/** Hinweis auf eine neue App-Version mit Knopf zum Installieren. */
@Composable
fun UpdateBanner(modifier: Modifier = Modifier) {
    val state by Updater.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val content: (@Composable () -> Unit)? = when (val s = state) {
        UpdateState.Idle -> null
        is UpdateState.Available -> {
            {
                Text("Neue Version verfügbar: ${s.info.versionName}", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { scope.launch { Updater.downloadAndInstall(context, s.info) } }) {
                        Text("Installieren")
                    }
                    TextButton(onClick = { Updater.dismiss() }) { Text("Später") }
                }
            }
        }
        is UpdateState.Downloading -> {
            {
                Text("Update wird geladen …", style = MaterialTheme.typography.titleSmall)
                LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth())
            }
        }
        is UpdateState.Failed -> {
            {
                Text(s.message, style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { Updater.dismiss() }) { Text("OK") }
            }
        }
    }
    if (content != null) {
        Card(
            modifier.fillMaxWidth().padding(vertical = 8.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
        }
    }
}
