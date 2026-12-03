package com.nabil.nexagnet.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nabil.nexagnet.ui.NexAgentViewModel
import com.nabil.nexagnet.ui.components.NexCard
import com.nabil.nexagnet.ui.theme.AmberWarn
import com.nabil.nexagnet.ui.theme.TextSecondary

private val voiceChoices = listOf(
    "Sulafat" to "Warm",
    "Achernar" to "Soft",
    "Vindemiatrix" to "Gentle",
    "Leda" to "Youthful",
    "Aoede" to "Breezy",
    "Kore" to "Clear"
)

/** Pick the assistant's voice and hear it. Failures are shown in plain words so they can be fixed. */
@Composable
fun VoicePickerCard(viewModel: NexAgentViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var testing by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }

    NexCard {
        Text("Assistant voice", style = MaterialTheme.typography.titleMedium)
        Text("Soft female voices. Tap one, then Test.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        Spacer(Modifier.height(10.dp))
        voiceChoices.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                row.forEach { (name, tag) ->
                    FilterChip(
                        selected = settings.voiceName == name,
                        onClick = { viewModel.setVoiceName(name) },
                        label = { Text("$name · $tag", style = MaterialTheme.typography.labelSmall, maxLines = 1) }
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = {
                testing = true
                status = null
                viewModel.testVoice("Hello, I am your assistant. আমি আপনার সাথে মিষ্টি করে কথা বলব।") { err ->
                    testing = false
                    failed = err != null
                    status = err ?: "Played."
                }
            },
            enabled = !testing
        ) { Text(if (testing) "Loading…" else "Test voice") }
        status?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, style = MaterialTheme.typography.bodySmall, color = if (failed) AmberWarn else TextSecondary)
        }
    }
}
