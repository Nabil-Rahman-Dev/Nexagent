package com.nabil.nexagnet.ui.screens

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nabil.nexagnet.ui.NexAgentViewModel
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nabil.nexagnet.ui.components.glass
import com.nabil.nexagnet.ui.navigation.NexRoute
import com.nabil.nexagnet.ui.theme.CyberCyan
import com.nabil.nexagnet.ui.theme.TextSecondary

private data class HubItem(val title: String, val subtitle: String, val icon: ImageVector, val route: String)
private data class HubGroup(val title: String, val items: List<HubItem>)

private val hubGroups = listOf(
    HubGroup(
        "Assistant",
        listOf(
            HubItem("Voice", "Listening mode and speech", Icons.Filled.Mic, NexRoute.VOICE_ASSISTANT),
            HubItem("Wake word", "Name that wakes the assistant", Icons.Filled.GraphicEq, NexRoute.WAKE_WORD),
            HubItem("Routines", "Teach a task once, repeat or loop it", Icons.Filled.Repeat, NexRoute.MACROS),
            HubItem("Auto reply", "Answers messages and missed calls", Icons.AutoMirrored.Filled.Reply, NexRoute.AUTO_REPLY),
            HubItem("Skills", "What the assistant can do", Icons.Filled.Extension, NexRoute.SKILLS)
        )
    ),
    HubGroup(
        "Intelligence",
        listOf(
            HubItem("Gemini key", "Cloud AI connection and model", Icons.Filled.Key, NexRoute.GEMINI_CONFIG),
            HubItem("Offline mode", "Works without internet", Icons.Filled.Memory, NexRoute.LOCAL_AI)
        )
    ),
    HubGroup(
        "Privacy & access",
        listOf(
            HubItem("Permissions", "Access the assistant needs", Icons.Filled.VerifiedUser, NexRoute.PERMISSIONS),
            HubItem("Security", "Confirmations and activity log", Icons.Filled.Security, NexRoute.SECURITY),
            HubItem("Memory", "What the assistant remembers", Icons.Filled.Memory, NexRoute.MEMORY),
            HubItem("History", "Past commands", Icons.Filled.History, NexRoute.HISTORY)
        )
    ),
    HubGroup(
        "App",
        listOf(
            HubItem("General", "Language and preferences", Icons.Filled.Settings, NexRoute.GENERAL),
            HubItem("About", "Version and info", Icons.Filled.Info, NexRoute.ABOUT)
        )
    )
)

@Composable
fun SettingsHubScreen(viewModel: NexAgentViewModel, onNavigate: (String) -> Unit) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val lastCall by com.nabil.nexagnet.ai.brain.BrainMetrics.last.collectAsStateWithLifecycle()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            Column(modifier = Modifier.fillMaxWidth().glass(radius = 20.dp).padding(horizontal = 16.dp, vertical = 6.dp)) {
                QuickSwitch(
                    title = "Always listening",
                    subtitle = "No wake word. Say \"stop listening\" to pause.",
                    checked = settings.handsFree,
                    onChange = { viewModel.setHandsFree(it) }
                )
                QuickSwitch(
                    title = "Ask before risky actions",
                    subtitle = if (settings.requireConfirmationForSensitive) "Send, pay and delete wait for your OK" else "Off: it does exactly what you say",
                    checked = settings.requireConfirmationForSensitive,
                    onChange = { viewModel.setRequireConfirmation(it) }
                )
            }
        }
        hubGroups.forEach { group ->
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = group.title.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        modifier = Modifier.padding(start = 6.dp)
                    )
                    Column(modifier = Modifier.fillMaxWidth().glass(radius = 20.dp)) {
                        group.items.forEach { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onNavigate(item.route) }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(CyberCyan.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(item.icon, contentDescription = null, tint = CyberCyan, modifier = Modifier.size(20.dp))
                                }
                                Spacer(Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                                    Text(item.subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                }
                                Icon(
                                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = TextSecondary
                                )
                            }
                        }
                    }
                }
            }
        }
        lastCall?.let { stat ->
            item {
                val tokens = listOfNotNull(stat.promptTokens, stat.outputTokens).sum()
                Text(
                    "Last AI call: " + "%.1f".format(stat.latencyMs / 1000.0) + " s" +
                        (if (tokens > 0) " - $tokens tokens" else "") + " - " + stat.model,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    modifier = Modifier.padding(start = 6.dp, top = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun QuickSwitch(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
