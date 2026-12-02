package com.nabil.nexagnet.ui.screens

import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nabil.nexagnet.R
import com.nabil.nexagnet.domain.ListeningMode
import com.nabil.nexagnet.domain.PreferredLanguage
import com.nabil.nexagnet.ui.NexAgentViewModel
import com.nabil.nexagnet.ui.components.NexCard
import com.nabil.nexagnet.ui.components.PillTone
import com.nabil.nexagnet.ui.components.StatusPill
import com.nabil.nexagnet.ui.theme.AmberWarn
import com.nabil.nexagnet.ui.theme.CrimsonStop
import com.nabil.nexagnet.ui.theme.CyberCyan
import com.nabil.nexagnet.ui.theme.ElectricBlue
import com.nabil.nexagnet.ui.theme.EmeraldActive
import com.nabil.nexagnet.ui.theme.NeonViolet
import com.nabil.nexagnet.ui.theme.ObsidianBlack
import com.nabil.nexagnet.ui.theme.TextSecondary

@Composable
fun VoiceAssistantScreen(viewModel: NexAgentViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val isRecording by viewModel.isRecordingSpeech.collectAsStateWithLifecycle()
    val partialTranscript by viewModel.partialTranscript.collectAsStateWithLifecycle()
    val voiceError by viewModel.voiceError.collectAsStateWithLifecycle()
    val voiceServiceRunning by viewModel.voiceServiceRunning.collectAsStateWithLifecycle()

    // Orb scale is driven by the mic level but read only in the layer phase, so the screen does not recompose.
    val orb = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(1f) }
    androidx.compose.runtime.LaunchedEffect(isRecording) {
        if (isRecording) {
            orb.animateTo(1.12f)
        } else {
            viewModel.wakeWordTelemetry
                .map { it.currentAudioLevel }
                .distinctUntilChanged()
                .collect { orb.animateTo(1.0f + it * 0.14f) }
        }
    }
    val headphonesConnected = remember(isRecording, settings.listeningMode) {
        viewModel.isHeadphoneConnected()
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            NexCard(accentBorder = true) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Image(
                            painter = painterResource(id = R.drawable.img_nexagent_orb),
                            contentDescription = "Voice Agent Orb",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(148.dp)
                                .graphicsLayer { scaleX = orb.value; scaleY = orb.value }
                                .clip(CircleShape)
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    StatusPill(
                        label = when {
                            isRecording -> "LISTENING TO COMMAND..."
                            voiceServiceRunning -> "ALWAYS LISTENING FGS ACTIVE"
                            else -> "TAP TO TALK READY"
                        },
                        tone = if (isRecording || voiceServiceRunning) PillTone.SUCCESS else PillTone.INFO
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = if (partialTranscript.isNotBlank()) "\"$partialTranscript\"" else "Say a command in English or বাংলা...",
                        style = MaterialTheme.typography.titleMedium,
                        color = if (partialTranscript.isNotBlank()) CyberCyan else TextSecondary
                    )
                    voiceError?.let { err ->
                        Spacer(Modifier.height(6.dp))
                        Text(err, style = MaterialTheme.typography.bodyMedium, color = AmberWarn)
                    }
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = {
                            if (isRecording) viewModel.stopTapToTalk()
                            else viewModel.startTapToTalk()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isRecording) CrimsonStop else ElectricBlue
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("voice_tap_to_talk_button")
                    ) {
                        Icon(
                            if (isRecording) Icons.Filled.Stop else Icons.Filled.Mic,
                            contentDescription = null
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(if (isRecording) "Stop Listening" else "Tap to Talk")
                    }
                }
            }
        }

        item {
            NexCard {
                Text("Listening Mode", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                ListeningMode.entries.forEach { mode ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(mode.displayName, style = MaterialTheme.typography.bodyLarge)
                            Text(mode.description, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                        }
                        FilterChip(
                            selected = settings.listeningMode == mode,
                            onClick = { viewModel.setListeningMode(mode) },
                            label = { Text(if (settings.listeningMode == mode) "Active" else "Select") }
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Headphones, contentDescription = null, tint = CyberCyan, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (headphonesConnected) "Wired / Bluetooth headset connected" else "No headset connected",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (headphonesConnected) EmeraldActive else TextSecondary
                    )
                }
            }
        }

        item {
            NexCard {
                Text("Voice Recognition Language", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PreferredLanguage.entries.forEach { lang ->
                        FilterChip(
                            selected = settings.preferredLanguage == lang,
                            onClick = { viewModel.setPreferredLanguage(lang) },
                            label = { Text(lang.displayName, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun WakeWordSettingsScreen(viewModel: NexAgentViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val telemetry by viewModel.wakeWordTelemetry.collectAsStateWithLifecycle()
    val testStatus by viewModel.wakeWordTestStatus.collectAsStateWithLifecycle()
    val serviceRunning by viewModel.voiceServiceRunning.collectAsStateWithLifecycle()

    var phrase by remember(settings.wakeWordPhrase) { mutableStateOf(settings.wakeWordPhrase) }
    var enabled by remember(settings.wakeWordEnabled) { mutableStateOf(settings.wakeWordEnabled) }
    var sensitivity by remember(settings.wakeWordSensitivity) { mutableFloatStateOf(settings.wakeWordSensitivity) }
    var simulatedTestInput by remember { mutableStateOf("") }
    var validationError by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            NexCard(accentBorder = true) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Custom Wake Word Engine", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Local VAD + SpeechRecognizer phrase matcher (EN & বাংলা)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = enabled,
                        onCheckedChange = { enabled = it },
                        modifier = Modifier.testTag("wake_word_enable_switch")
                    )
                }
                Spacer(Modifier.height(10.dp))
                StatusPill(
                    label = if (serviceRunning) "FOREGROUND SERVICE RUNNING" else "SERVICE STANDBY",
                    tone = if (serviceRunning) PillTone.SUCCESS else PillTone.NEUTRAL
                )
                Spacer(Modifier.height(10.dp))
                Text("Live Audio Level", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { telemetry.currentAudioLevel },
                    modifier = Modifier.fillMaxWidth(),
                    color = NeonViolet
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "False activations blocked: ${telemetry.falseActivationsBlocked}",
                    style = MaterialTheme.typography.labelSmall,
                    color = CyberCyan
                )
            }
        }

        item {
            NexCard {
                Text("Phrase Configuration", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = phrase,
                    onValueChange = {
                        phrase = it
                        val (ok, msg) = viewModel.validateWakeWordPhrase(it)
                        validationError = if (ok) null else msg
                    },
                    label = { Text("Wake Phrase (e.g. Hey Jarvis, Hello Nex, হ্যালো নেক্স)") },
                    isError = validationError != null,
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("wake_phrase_settings_input")
                )
                validationError?.let {
                    Text(it, color = AmberWarn, style = MaterialTheme.typography.labelSmall)
                }
                Spacer(Modifier.height(10.dp))
                Text("Detection Sensitivity: ${(sensitivity * 100).toInt()}%", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = sensitivity,
                    onValueChange = { sensitivity = it },
                    valueRange = 0.1f..1.0f
                )
                Button(
                    onClick = {
                        val (ok, _) = viewModel.validateWakeWordPhrase(phrase)
                        if (ok) {
                            viewModel.saveWakeWordConfig(phrase, enabled, sensitivity)
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("save_wake_word_button")
                ) {
                    Text("Save Wake Word Configuration")
                }
            }
        }

        item {
            NexCard {
                Text("Test Custom Wake Phrase", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { viewModel.testCustomWakeWordLive() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Test Live with Microphone")
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = simulatedTestInput,
                        onValueChange = { simulatedTestInput = it },
                        label = { Text("Dry-run phrase check") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = { viewModel.testWakeWordWithText(simulatedTestInput) }) {
                        Text("Verify")
                    }
                }
                testStatus?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = CyberCyan)
                }
            }
        }

        item {
            NexCard {
                Text("Android 14+ & OEM Restrictions", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    "• Always Listening uses a declared microphone foreground service with a persistent notification.\n" +
                        "• Android 14+ blocks silent microphone background restarts after force-stop or reboot until the user interacts.\n" +
                        "• Custom phrases match via local audio VAD + Android SpeechRecognizer; accuracy depends on quietness and installed offline speech packs.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
        }
    }
}
