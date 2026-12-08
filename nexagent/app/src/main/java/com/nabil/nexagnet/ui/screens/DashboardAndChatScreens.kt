package com.nabil.nexagnet.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Screenshot
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import com.nabil.nexagnet.ui.components.glass
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nabil.nexagnet.R
import com.nabil.nexagnet.automation.PermissionState
import com.nabil.nexagnet.domain.AgentRuntimeState
import com.nabil.nexagnet.ui.NexAgentViewModel
import com.nabil.nexagnet.ui.components.NexCard
import com.nabil.nexagnet.ui.components.PillTone
import com.nabil.nexagnet.ui.components.SectionHeader
import com.nabil.nexagnet.ui.components.StatusPill
import com.nabil.nexagnet.ui.navigation.NexRoute
import com.nabil.nexagnet.ui.theme.AmberWarn
import com.nabil.nexagnet.ui.theme.CrimsonStop
import com.nabil.nexagnet.ui.theme.CyberCyan
import com.nabil.nexagnet.ui.theme.DeepIndigo
import com.nabil.nexagnet.ui.theme.ElectricBlue
import com.nabil.nexagnet.ui.theme.ElevatedCardAlt
import com.nabil.nexagnet.ui.theme.ElevatedCardSurface
import com.nabil.nexagnet.ui.theme.EmeraldActive
import com.nabil.nexagnet.ui.theme.NeonViolet
import com.nabil.nexagnet.ui.theme.ObsidianBlack
import com.nabil.nexagnet.ui.theme.TextSecondary

@Composable
fun HomeDashboardScreen(
    viewModel: NexAgentViewModel,
    onNavigate: (String) -> Unit
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val perms by viewModel.permissions.collectAsStateWithLifecycle()
    val hasKey by viewModel.hasSavedApiKey.collectAsStateWithLifecycle()
    val voiceRunning by viewModel.voiceServiceRunning.collectAsStateWithLifecycle()
    val emergencyHalted by viewModel.emergencyHalted.collectAsStateWithLifecycle()
    val isRecording by viewModel.isRecordingSpeech.collectAsStateWithLifecycle()
    val partial by viewModel.partialTranscript.collectAsStateWithLifecycle()
    val voiceError by viewModel.voiceError.collectAsStateWithLifecycle()
    val wakeTelemetry = viewModel.wakeWordTelemetry.collectAsStateWithLifecycle()
    val activity by com.nabil.nexagnet.automation.AgentActivityBus.state.collectAsStateWithLifecycle()
    val history by viewModel.taskHistory.collectAsStateWithLifecycle()
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current

    LaunchedEffect(Unit) { viewModel.refreshSystemStatus() }

    val micGranted = perms.microphone == PermissionState.GRANTED
    val accessGranted = perms.accessibility == PermissionState.GRANTED
    val cloudReady = hasKey && !settings.localOnlyMode

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        item {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = when {
                        isRecording || activity == com.nabil.nexagnet.automation.AgentActivityState.LISTENING -> "Listening"
                        activity == com.nabil.nexagnet.automation.AgentActivityState.THINKING -> "Working on it"
                        activity == com.nabil.nexagnet.automation.AgentActivityState.SPEAKING -> "Speaking"
                        else -> "How can I help?"
                    },
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = when {
                        voiceError != null -> voiceError.orEmpty()
                        partial.isNotBlank() -> partial
                        voiceRunning -> "Say \"${settings.wakeWordPhrase}\" or tap the mic"
                        else -> "Tap the mic and speak in English or বাংলা"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (voiceError != null) AmberWarn else TextSecondary,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
        }

        // Normal = quick chat-like answers. Task = big jobs planned and finished properly.
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilterChip(
                    selected = settings.assistantMode == com.nabil.nexagnet.domain.AssistantMode.NORMAL,
                    onClick = { viewModel.setAssistantMode(com.nabil.nexagnet.domain.AssistantMode.NORMAL) },
                    label = { Text("Normal") }
                )
                FilterChip(
                    selected = settings.assistantMode == com.nabil.nexagnet.domain.AssistantMode.TASK,
                    onClick = { viewModel.setAssistantMode(com.nabil.nexagnet.domain.AssistantMode.TASK) },
                    label = { Text("Task") }
                )
            }
        }

        // Mic orb: the one primary action on the home screen
        item {
            Box(
                modifier = Modifier
                    .size(190.dp)
                    .graphicsLayer {
                        // Read here (draw phase) so audio-level updates never recompose the whole screen.
                        val s = if (isRecording) 1.10f else 1.0f + (wakeTelemetry.value.currentAudioLevel * 0.10f)
                        scaleX = s
                        scaleY = s
                    }
                    .clip(CircleShape)
                    .clickable(enabled = !emergencyHalted) {
                        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                        if (isRecording) viewModel.stopTapToTalk() else viewModel.startTapToTalk()
                    }
                    .testTag("home_mic_orb"),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_nexagent_orb),
                    contentDescription = "Talk",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Icon(
                    Icons.Filled.Mic,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(48.dp)
                )
            }
        }

        // Only show a status/setup card when something needs attention
        val needsAttention = emergencyHalted || !micGranted || !accessGranted || !cloudReady
        if (needsAttention) {
            item {
                NexCard(accentBorder = emergencyHalted, onClick = {
                    if (emergencyHalted) viewModel.resetEmergencyStop()
                    else onNavigate(if (!micGranted || !accessGranted) NexRoute.PERMISSIONS else NexRoute.GEMINI_CONFIG)
                }) {
                    Text(
                        text = when {
                            emergencyHalted -> "Stopped"
                            !micGranted -> "Microphone permission needed"
                            !accessGranted -> "Turn on Accessibility"
                            settings.localOnlyMode -> "Running offline"
                            else -> "Add your Gemini key for smarter answers"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (emergencyHalted) CrimsonStop else Color.Unspecified
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = when {
                            emergencyHalted -> "Tap to resume the assistant."
                            !micGranted -> "Tap to grant access."
                            !accessGranted -> "Needed to tap, type and scroll inside apps. Tap to enable."
                            settings.localOnlyMode -> "Basic commands only. Tap to change."
                            else -> "Tap to set it up."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }
        }

        // Quick commands
        item {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Quick commands", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
                val quick = listOf(
                    Triple("Flashlight", Icons.Filled.FlashlightOn, "Toggle flashlight"),
                    Triple("Screenshot", Icons.Filled.Screenshot, "Take a screenshot"),
                    Triple("WhatsApp", Icons.Filled.Chat, "Open WhatsApp"),
                    Triple("YouTube", Icons.Filled.PlayArrow, "Open YouTube"),
                    Triple("Alarm", Icons.Filled.Notifications, "Set an alarm for 7 AM"),
                    Triple("Notifications", Icons.Filled.AutoAwesome, "Read my recent notifications")
                )
                quick.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        row.forEach { (label, icon, cmd) ->
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .glass(radius = 18.dp)
                                    .clickable {
                                        viewModel.sendCommand(cmd)
                                        onNavigate(NexRoute.AI_CHAT)
                                    }
                                    .padding(vertical = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(icon, contentDescription = null, tint = CyberCyan, modifier = Modifier.size(24.dp))
                                Spacer(Modifier.height(6.dp))
                                Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }

        // Recent activity
        if (history.isNotEmpty()) {
            item {
                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Recent", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
                    history.sortedByDescending { it.updatedAt }.take(3).forEach { rec ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .glass(radius = 16.dp)
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                rec.title,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                rec.state.lowercase().replace('_', ' '),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AiChatScreen(
    viewModel: NexAgentViewModel
) {
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val isRecording by viewModel.isRecordingSpeech.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()

    var input by remember { mutableStateOf("") }
    var attachScreenVision by remember { mutableStateOf(false) }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
    ) {
        if (messages.isNotEmpty() || settings.allowCloudScreenAnalysis) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (settings.allowCloudScreenAnalysis) {
                    FilterChip(
                        selected = attachScreenVision,
                        onClick = { attachScreenVision = !attachScreenVision },
                        label = { Text("Use screen", style = MaterialTheme.typography.labelSmall) }
                    )
                } else {
                    Spacer(Modifier.width(1.dp))
                }
                if (messages.isNotEmpty()) {
                    IconButton(onClick = { viewModel.clearConversation() }) {
                        Icon(Icons.Filled.DeleteSweep, contentDescription = "Clear chat", tint = TextSecondary)
                    }
                }
            }
        }

        if (messages.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Ask me anything", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "English or বাংলা",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(16.dp))
                    val samples = listOf(
                        "Open YouTube and search Kotlin tutorials",
                        "Turn on my flashlight",
                        "ভলিউম বাড়াও",
                        "ক্রোম খোলো"
                    )
                    samples.forEach { sample ->
                        AssistChip(
                            onClick = { viewModel.sendCommand(sample, includeScreenVision = attachScreenVision) },
                            label = { Text(sample) },
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(messages, key = { it.id }) { msg ->
                    val isUser = msg.role == "USER"
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                    ) {
                        Surface(
                            color = if (isUser) DeepIndigo.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.08f),
                            shape = RoundedCornerShape(
                                topStart = 18.dp,
                                topEnd = 18.dp,
                                bottomStart = if (isUser) 18.dp else 4.dp,
                                bottomEnd = if (isUser) 4.dp else 18.dp
                            ),
                            border = androidx.compose.foundation.BorderStroke(
                                1.dp,
                                if (isUser) ElectricBlue.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.18f)
                            ),
                            modifier = Modifier.fillMaxWidth(0.88f)
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Text(
                                    text = msg.content,
                                    style = MaterialTheme.typography.bodyLarge
                                )
                            }
                        }
                    }
                }
            }
        }

        // Composer
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.White.copy(alpha = 0.07f))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(
                onClick = {
                    if (isRecording) viewModel.stopTapToTalk()
                    else viewModel.startTapToTalk { transcript -> input = transcript }
                },
                modifier = Modifier.testTag("chat_mic_button")
            ) {
                Icon(
                    Icons.Filled.Mic,
                    contentDescription = "Voice input",
                    tint = if (isRecording) CrimsonStop else CyberCyan
                )
            }
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("Type a command...") },
                modifier = Modifier
                    .weight(1f)
                    .testTag("chat_command_input"),
                maxLines = 3
            )
            IconButton(
                onClick = {
                    val cmd = input.trim()
                    if (cmd.isNotEmpty()) {
                        input = ""
                        viewModel.sendCommand(cmd, includeScreenVision = attachScreenVision)
                    }
                },
                modifier = Modifier.testTag("chat_send_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send command", tint = ElectricBlue)
            }
        }
    }
}
