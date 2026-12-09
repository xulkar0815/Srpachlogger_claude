package de.sprachki.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import de.sprachki.app.SprachkiApp
import de.sprachki.app.settings.AiProvider

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(app: SprachkiApp, onBack: () -> Unit) {
    var draft by remember { mutableStateOf(app.settings.current) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Einstellungen") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Die Schlüssel werden verschlüsselt nur auf diesem Gerät gespeichert.",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedTextField(
                value = draft.assemblyAiKey,
                onValueChange = { draft = draft.copy(assemblyAiKey = it) },
                label = { Text("AssemblyAI API-Schlüssel") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Text("KI für die Auswertung", style = MaterialTheme.typography.titleSmall)
            AiProvider.entries.forEach { provider ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .selectable(selected = draft.provider == provider, onClick = { draft = draft.copy(provider = provider) }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = draft.provider == provider, onClick = { draft = draft.copy(provider = provider) })
                    Text(provider.label)
                }
            }

            when (draft.provider) {
                AiProvider.CLAUDE -> {
                    OutlinedTextField(
                        value = draft.anthropicKey,
                        onValueChange = { draft = draft.copy(anthropicKey = it) },
                        label = { Text("Anthropic API-Schlüssel") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = draft.claudeModel,
                        onValueChange = { draft = draft.copy(claudeModel = it) },
                        label = { Text("Claude-Modell") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                AiProvider.GEMINI -> {
                    OutlinedTextField(
                        value = draft.geminiKey,
                        onValueChange = { draft = draft.copy(geminiKey = it) },
                        label = { Text("Gemini API-Schlüssel (Google AI Studio)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = draft.geminiModel,
                        onValueChange = { draft = draft.copy(geminiModel = it) },
                        label = { Text("Gemini-Modell") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "Den kostenlosen Schlüssel gibt es unter aistudio.google.com → Get API key. " +
                            "Der Gratis-Tarif hat ein Tageslimit an Anfragen.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            SwitchRow(
                "Transkription in der EU (AssemblyAI EU-Region)",
                draft.euRegion,
            ) { draft = draft.copy(euRegion = it) }
            SwitchRow(
                "Nach jeder Aufnahme automatisch auswerten",
                draft.autoProcess,
            ) { draft = draft.copy(autoProcess = it) }

            Button(
                onClick = {
                    app.settings.save(draft)
                    onBack()
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Speichern") }
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
