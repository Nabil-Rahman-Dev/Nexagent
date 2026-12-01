package com.example.ui.screens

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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.automation.PermissionState
import com.example.domain.AgentRuntimeState
import com.example.ui.NexAgentViewModel
import com.example.ui.components.NexCard
import com.example.ui.components.PillTone
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.navigation.NexRoute
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.CrimsonStop
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.DeepIndigo
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElevatedCardAlt
import com.example.ui.theme.ElevatedCardSurface
import com.example.ui.theme.EmeraldActive
import com.example.ui.theme.NeonViolet
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.TextSecondary

@Composable
fun HomeDashboardScreen(
    viewModel: NexAgentViewModel,
    onNavigate: (String) -> Unit
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val perms by viewModel.permissions.collectAsStateWithLifecycle()
    val agents by viewModel.agentStatuses.collectAsStateWithLifecycle()
    val activeTasks by viewModel.activeTasks.collectAsStateWithLifecycle()
    val hasKey by viewModel.hasSavedApiKey.collectAsStateWithLifecycle()
    val voiceRunning by viewModel.voiceServiceRunning.collectAsStateWithLifecycle()
    val emergencyHalted by viewModel.emergencyHalted.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.refreshSystemStatus()
    }

    val activeAgentCount = agents.count { it.state == AgentRuntimeState.ACTIVE }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Hero Banner Card
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(ElevatedCardSurface)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_automation_banner),
                    contentDescription = "NexAgent Command Core",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(155.dp),
                    alpha = 0.45f
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "NEXAGENT CORE",
                                style = MaterialTheme.typography.labelSmall,
                                color = CyberCyan
                            )
                            Text(
                                text = "Personal AI Operator",
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        StatusPill(
                            label = if (emergencyHalted) "HALTED" else "ONLINE",
                            tone = if (emergencyHalted) PillTone.ERROR else PillTone.SUCCESS
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { onNavigate(NexRoute.AI_CHAT) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("dashboard_open_chat_btn")
                        ) {
                            Icon(Icons.Filled.Chat, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("AI Command")
                        }
                        Button(
                            onClick = { onNavigate(NexRoute.VOICE_ASSISTANT) },
                            colors = ButtonDefaults.buttonColors(containerColor = NeonViolet),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("dashboard_open_voice_btn")
                        ) {
                            Icon(Icons.Filled.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Voice")
                        }
                    }
                }
            }
        }

        // Emergency Halt Banner if triggered
        if (emergencyHalted) {
            item {
                NexCard(accentBorder = true) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Emergency STOP Active", color = CrimsonStop, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "All background listening and running tasks were halted.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                        }
                        Button(onClick = { viewModel.resetEmergencyStop() }) {
                            Text("Resume")
                        }
                    }
                }
            }
        }

        // Telemetry Matrix (AI, Cloud, Local, Wake Word, Listening, Agents, Tasks, Mic)
        item {
            SectionHeader("System Telemetry", "Live non-root automation & hybrid AI status")
            Spacer(Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TelemetryTile(
                        title = "Cloud Gemini",
                        value = when {
                            settings.localOnlyMode -> "Local Only"
                            hasKey && perms.isOnline -> settings.selectedModelId.removePrefix("gemini-")
                            hasKey -> "Offline"
                            else -> "No BYOK Key"
                        },
                        tone = if (hasKey && perms.isOnline && !settings.localOnlyMode) PillTone.SUCCESS else PillTone.WARNING,
                        modifier = Modifier.weight(1f),
                        onClick = { onNavigate(NexRoute.GEMINI_CONFIG) }
                    )
                    TelemetryTile(
                        title = "Local AI Engine",
                        value = "Bilingual Ready",
                        tone = PillTone.SUCCESS,
                        modifier = Modifier.weight(1f),
                        onClick = { onNavigate(NexRoute.LOCAL_AI) }
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TelemetryTile(
                        title = "Wake Word",
                        value = if (settings.wakeWordEnabled) "\"${settings.wakeWordPhrase}\"" else "Disabled",
                        tone = if (settings.wakeWordEnabled) PillTone.INFO else PillTone.NEUTRAL,
                        modifier = Modifier.weight(1f),
                        onClick = { onNavigate(NexRoute.WAKE_WORD) }
                    )
                    TelemetryTile(
                        title = "Listening / Mic",
                        value = if (voiceRunning) "Active FGS" else if (perms.microphone == PermissionState.GRANTED) settings.listeningMode.displayName else "Mic Denied",
                        tone = if (voiceRunning) PillTone.SUCCESS else if (perms.microphone == PermissionState.GRANTED) PillTone.INFO else PillTone.ERROR,
                        modifier = Modifier.weight(1f),
                        onClick = { onNavigate(NexRoute.VOICE_ASSISTANT) }
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TelemetryTile(
                        title = "Active Agents",
                        value = "$activeAgentCount / 9 Active",
                        tone = if (activeAgentCount > 0) PillTone.INFO else PillTone.NEUTRAL,
                        modifier = Modifier.weight(1f),
                        onClick = { onNavigate(NexRoute.AGENTS) }
                    )
                    TelemetryTile(
                        title = "Running Tasks",
                        value = "${activeTasks.size} Running",
                        tone = if (activeTasks.isNotEmpty()) PillTone.WARNING else PillTone.NEUTRAL,
                        modifier = Modifier.weight(1f),
                        onClick = { onNavigate(NexRoute.RUNNING_TASKS) }
                    )
                }
            }
        }

        // Quick Actions
        item {
            SectionHeader("Quick Actions", "Instant bilingual device operations")
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                QuickActionChip("Flashlight", Icons.Filled.FlashlightOn) {
                    viewModel.sendCommand("Toggle flashlight")
                }
                QuickActionChip("Notifications", Icons.Filled.Notifications) {
                    viewModel.sendCommand("Read my recent notifications")
                    onNavigate(NexRoute.AI_CHAT)
                }
                QuickActionChip("Screenshot", Icons.Filled.Screenshot) {
                    viewModel.sendCommand("Take a screenshot")
                }
                QuickActionChip("Find PDF", Icons.Filled.AutoAwesome) {
                    viewModel.sendCommand("Find a downloaded PDF")
                }
                QuickActionChip("ইউটিউব খোলো", Icons.Filled.PlayArrow) {
                    viewModel.sendCommand("ইউটিউব খোলো")
                }
            }
        }

        // Command Deck: Navigation to all 17 modules
        item {
            SectionHeader("Control Modules", "Access all agents, skills, security, and system controls")
            Spacer(Modifier.height(6.dp))
            val modules = listOf(
                Triple("9 Agents", Icons.Filled.Psychology, NexRoute.AGENTS),
                Triple("Skills Registry", Icons.Filled.Extension, NexRoute.SKILLS),
                Triple("Running Tasks", Icons.Filled.PlayArrow, NexRoute.RUNNING_TASKS),
                Triple("History", Icons.Filled.History, NexRoute.HISTORY),
                Triple("Gemini BYOK", Icons.Filled.Key, NexRoute.GEMINI_CONFIG),
                Triple("Local AI", Icons.Filled.Memory, NexRoute.LOCAL_AI),
                Triple("Wake Word", Icons.Filled.GraphicEq, NexRoute.WAKE_WORD),
                Triple("Permissions", Icons.Filled.VerifiedUser, NexRoute.PERMISSIONS),
                Triple("Security Center", Icons.Filled.Security, NexRoute.SECURITY),
                Triple("Memory", Icons.Filled.Build, NexRoute.MEMORY),
                Triple("Settings", Icons.Filled.Settings, NexRoute.SETTINGS),
                Triple("About", Icons.Filled.Info, NexRoute.ABOUT)
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                modules.chunked(3).forEach { rowItems ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowItems.forEach { (label, icon, route) ->
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { onNavigate(route) }
                                    .testTag("module_${route}"),
                                color = ElevatedCardSurface,
                                shape = RoundedCornerShape(14.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF233058))
                            ) {
                                Column(
                                    modifier = Modifier.padding(vertical = 14.dp, horizontal = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Icon(icon, contentDescription = label, tint = CyberCyan, modifier = Modifier.size(22.dp))
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryTile(
    title: String,
    value: String,
    tone: PillTone,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    NexCard(modifier = modifier, onClick = onClick) {
        Text(title, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        Spacer(Modifier.height(6.dp))
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Spacer(Modifier.height(6.dp))
        StatusPill(
            label = when (tone) {
                PillTone.SUCCESS -> "READY"
                PillTone.WARNING -> "ATTN"
                PillTone.ERROR -> "ACTION"
                PillTone.INFO -> "ACTIVE"
                PillTone.NEUTRAL -> "IDLE"
            },
            tone = tone
        )
    }
}

@Composable
private fun QuickActionChip(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    AssistChip(
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = CyberCyan) }
    )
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
            .background(ObsidianBlack)
    ) {
        // Optional Vision attach bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = attachScreenVision,
                onClick = {
                    if (settings.allowCloudScreenAnalysis) {
                        attachScreenVision = !attachScreenVision
                    }
                },
                enabled = settings.allowCloudScreenAnalysis,
                label = {
                    Text(
                        if (settings.allowCloudScreenAnalysis) "Attach Screen Context" else "Screen Vision Locked (Security)",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            )
            if (messages.isNotEmpty()) {
                IconButton(onClick = { viewModel.clearConversation() }) {
                    Icon(Icons.Filled.DeleteSweep, contentDescription = "Clear Chat", tint = TextSecondary)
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
                NexCard(accentBorder = true) {
                    Text("Ask NexAgent in English or বাংলা", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Try multi-step automation or quick device actions:",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                    val samples = listOf(
                        "Open YouTube and search for Kotlin tutorials",
                        "Turn on my flashlight",
                        "Read my recent notifications",
                        "ক্রোম খোলো এবং Python tutorials সার্চ করো",
                        "ভলিউম বাড়াও"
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
                            color = if (isUser) DeepIndigo else ElevatedCardSurface,
                            shape = RoundedCornerShape(
                                topStart = 18.dp,
                                topEnd = 18.dp,
                                bottomStart = if (isUser) 18.dp else 4.dp,
                                bottomEnd = if (isUser) 4.dp else 18.dp
                            ),
                            border = androidx.compose.foundation.BorderStroke(
                                1.dp,
                                if (isUser) ElectricBlue.copy(alpha = 0.6f) else Color(0xFF25325B)
                            ),
                            modifier = Modifier.fillMaxWidth(0.88f)
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                if (!isUser) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = msg.routeMode,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = CyberCyan
                                        )
                                        if (msg.agentTrace.isNotBlank()) {
                                            Text(
                                                text = msg.agentTrace,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = TextSecondary
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(6.dp))
                                }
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
                .background(ElevatedCardAlt)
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
                placeholder = { Text("Command in English or বাংলা...") },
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
