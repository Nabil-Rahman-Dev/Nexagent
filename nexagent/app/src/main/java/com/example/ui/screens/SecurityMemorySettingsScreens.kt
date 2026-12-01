package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.PreferredLanguage
import com.example.ui.NexAgentViewModel
import com.example.ui.components.NexCard
import com.example.ui.components.PillTone
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.CrimsonStop
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.TextSecondary

@Composable
fun SecurityCenterScreen(viewModel: NexAgentViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val logs by viewModel.auditLogs.collectAsStateWithLifecycle()
    val emergencyHalted by viewModel.emergencyHalted.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            NexCard(accentBorder = true) {
                Text("Emergency Kill Switch", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Immediately halts all running automation tasks, speech recognition, and foreground microphone services.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        if (emergencyHalted) viewModel.resetEmergencyStop()
                        else viewModel.triggerEmergencyStop()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (emergencyHalted) AmberWarn else CrimsonStop
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (emergencyHalted) "Reset Emergency Halt" else "TRIGGER EMERGENCY STOP")
                }
            }
        }

        item {
            NexCard {
                Text("Privacy & Tool Guardrails", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Require Confirmation for Sensitive Actions", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Pause before drafting messages, capturing screen frames, or external shares.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = settings.requireConfirmationForSensitive,
                        onCheckedChange = { viewModel.setRequireConfirmation(it) }
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Allow Cloud Screen Analysis", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Explicit consent required before attaching screen context to Gemini Cloud requests.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = settings.allowCloudScreenAnalysis,
                        onCheckedChange = { viewModel.setAllowCloudScreenAnalysis(it) }
                    )
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Security Audit Log (${logs.size})", style = MaterialTheme.typography.titleMedium)
                if (logs.isNotEmpty()) {
                    OutlinedButton(onClick = { viewModel.clearAuditLogs() }) {
                        Text("Clear Logs")
                    }
                }
            }
        }

        items(logs, key = { it.id }) { log ->
            NexCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("${log.agentName} • ${log.skillId}", style = MaterialTheme.typography.labelSmall, color = CyberCyan)
                    StatusPill(
                        label = log.decision,
                        tone = when (log.decision) {
                            "ALLOWED", "CONFIRMED" -> PillTone.SUCCESS
                            "BLOCKED", "DENIED" -> PillTone.ERROR
                            else -> PillTone.INFO
                        }
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(log.detail, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
            }
        }
    }
}

@Composable
fun MemoryManagerScreen(viewModel: NexAgentViewModel) {
    val memories by viewModel.memories.collectAsStateWithLifecycle()
    var search by remember { mutableStateOf("") }
    var newKey by remember { mutableStateOf("") }
    var newValue by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("PREFERENCE") }

    val filtered = remember(memories, search) {
        if (search.isBlank()) memories
        else memories.filter {
            it.memoryKey.contains(search, true) || it.memoryValue.contains(search, true)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            NexCard(accentBorder = true) {
                Text("Memory Agent (Room + DataStore)", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Stores preferences, contact nicknames, and command habits locally. Passwords, PINs, and OTPs are automatically rejected.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = newKey,
                    onValueChange = { newKey = it },
                    label = { Text("Memory Key (e.g. best_friend_name)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = newValue,
                    onValueChange = { newValue = it },
                    label = { Text("Memory Value") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("PREFERENCE", "CONTACT_NICKNAME", "CUSTOM_ROUTINE").forEach { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                            label = { Text(cat.take(10), style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        if (newKey.isNotBlank() && newValue.isNotBlank()) {
                            viewModel.saveMemoryEntry(selectedCategory, newKey, newValue)
                            newKey = ""
                            newValue = ""
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Save Memory Entry")
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    label = { Text("Search memories...") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                if (memories.isNotEmpty()) {
                    OutlinedButton(onClick = { viewModel.clearAllMemories() }) {
                        Text("Clear")
                    }
                }
            }
        }

        items(filtered, key = { it.id }) { entry ->
            NexCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(entry.category, style = MaterialTheme.typography.labelSmall, color = CyberCyan)
                        Text(entry.memoryKey, style = MaterialTheme.typography.titleMedium)
                        Text(entry.memoryValue, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                    }
                    IconButton(onClick = { viewModel.deleteMemoryEntry(entry.id) }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete memory", tint = CrimsonStop)
                    }
                }
            }
        }
    }
}

@Composable
fun GeneralSettingsScreen(
    viewModel: NexAgentViewModel,
    onLaunchSetupWizard: () -> Unit
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val perms by viewModel.permissions.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { BackgroundAgentCard(viewModel) }

        item { BrainAndAutoReplyCard(viewModel) }

        item {
            NexCard {
                Text("Preferred Command Language", style = MaterialTheme.typography.titleMedium)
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

        item {
            NexCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Voice Feedback (Text-to-Speech)", style = MaterialTheme.typography.titleMedium)
                        Text("Speak command outcomes aloud after voice interactions.", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                    }
                    Switch(
                        checked = settings.voiceFeedbackEnabled,
                        onCheckedChange = { viewModel.setVoiceFeedbackEnabled(it) }
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Optional Shizuku Integration", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (perms.shizukuInstalled) "Shizuku package detected on device." else "Shizuku not installed (optional non-root bridge).",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = settings.shizukuIntegrationEnabled,
                        enabled = perms.shizukuInstalled,
                        onCheckedChange = { viewModel.setShizukuEnabled(it) }
                    )
                }
            }
        }

        item {
            NexCard {
                Text("First-Launch Setup Wizard", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Re-open the 13-stage guided setup wizard to adjust permissions, BYOK Gemini key, or wake word.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        viewModel.reopenSetupWizard()
                        onLaunchSetupWizard()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rerun_wizard_button")
                ) {
                    Text("Re-run Setup Wizard")
                }
            }
        }
    }
}

@Composable
fun AboutScreen() {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            NexCard(accentBorder = true) {
                Text("NexAgent v1.0.0", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Clean Architecture + MVVM • 9-Agent Multi-Agent Orchestrator • Non-Root Android Automation",
                    style = MaterialTheme.typography.bodyMedium,
                    color = CyberCyan
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "NexAgent operates without Root access by combining Android AccessibilityService, NotificationListenerService, MediaProjection, SpeechRecognizer, TextToSpeech, Room, DataStore, WorkManager, and Android Keystore AES-256-GCM encryption.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
        }
        item {
            NexCard {
                Text("Completed vs Platform-Dependent Capabilities", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    "✓ Completed: 9-agent orchestration, 24+ schema-validated skills, BYOK Gemini REST client (gemini-3.6-flash free default with automatic fallback), Keystore AES-256-GCM vault, bilingual English/Bengali Local Engine, Accessibility UI automation, Photo/Document Picker, Room memory & audit logs.\n\n" +
                        "• Device/OS Dependent: Google AICore (Gemini Nano) requires compatible hardware; Always-Listening wake word respects Android 14+ microphone FGS rules and OEM battery settings; silent Wi-Fi toggling and cross-app password entry are restricted by Android OS security.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
        }
    }
}
