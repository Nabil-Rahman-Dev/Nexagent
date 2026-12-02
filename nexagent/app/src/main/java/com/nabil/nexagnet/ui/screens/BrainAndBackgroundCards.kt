package com.nabil.nexagnet.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nabil.nexagnet.automation.PermissionState
import com.nabil.nexagnet.domain.AutoReplyMode
import com.nabil.nexagnet.ui.NexAgentViewModel
import com.nabil.nexagnet.ui.components.NexCard
import com.nabil.nexagnet.ui.theme.AmberWarn
import com.nabil.nexagnet.ui.theme.TextSecondary

@Composable
private fun SettingSwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** Background agent behaviour: bubble, auto-close, follow-up listening, start/stop. */
@Composable
fun BackgroundAgentCard(viewModel: NexAgentViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val running by viewModel.voiceServiceRunning.collectAsStateWithLifecycle()
    val perms by viewModel.permissions.collectAsStateWithLifecycle()

    NexCard(accentBorder = true) {
        Text("Background Agent", style = MaterialTheme.typography.titleMedium)
        Text(
            if (running) "Running: voice, bubble and auto-reply stay active with the app closed."
            else "Stopped. Start it to use the floating bubble and hands-free voice.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (running) {
                OutlinedButton(onClick = { viewModel.stopBackgroundAgent() }) { Text("Stop agent") }
            } else {
                Button(onClick = { viewModel.startBackgroundAgent() }) { Text("Start agent") }
            }
        }
        Spacer(Modifier.height(12.dp))
        SettingSwitchRow(
            "Auto-close app on launch",
            "Opening NexAgent starts the background agent and closes the screen. Long-press the bubble to reopen.",
            settings.autoCloseOnLaunch,
            viewModel::setAutoCloseOnLaunch
        )
        Spacer(Modifier.height(10.dp))
        SettingSwitchRow(
            "Floating bubble",
            "Small draggable orb: tap to talk, long-press to open the app.",
            settings.floatingBubbleEnabled,
            viewModel::setFloatingBubbleEnabled
        )
        if (settings.floatingBubbleEnabled && perms.overlay != PermissionState.GRANTED) {
            Spacer(Modifier.height(6.dp))
            Text("Allow 'Display over other apps' in Permissions, otherwise the bubble cannot appear.", color = AmberWarn, style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.height(10.dp))
        SettingSwitchRow(
            "Keep listening after a reply",
            "After answering, listens a few more seconds so you can continue without the wake word.",
            settings.followUpListening,
            viewModel::setFollowUpListening
        )
    }
}

/** Custom brain profile + message auto-reply. */
@Composable
fun BrainAndAutoReplyCard(viewModel: NexAgentViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val perms by viewModel.permissions.collectAsStateWithLifecycle()
    var assistant by remember(settings.assistantName) { mutableStateOf(settings.assistantName) }
    var owner by remember(settings.ownerName) { mutableStateOf(settings.ownerName) }
    var persona by remember(settings.brainPersona) { mutableStateOf(settings.brainPersona) }

    NexCard {
        Text("Custom Brain", style = MaterialTheme.typography.titleMedium)
        Text(
            "Who the agent is and how it talks. It also remembers facts you tell it and your chat history.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = assistant, onValueChange = { assistant = it }, singleLine = true,
            label = { Text("Assistant name") }, modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = owner, onValueChange = { owner = it }, singleLine = true,
            label = { Text("Your name") }, modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = persona, onValueChange = { persona = it },
            label = { Text("Personality / style (optional)") },
            placeholder = { Text("e.g. Reply in Bangla, friendly and short. Call me Boss.") },
            minLines = 2, modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Button(onClick = { viewModel.saveBrainProfile(assistant, owner, persona) }) { Text("Save brain profile") }
    }

    Spacer(Modifier.height(12.dp))

    NexCard {
        Text("Message Auto-Reply", style = MaterialTheme.typography.titleMedium)
        Text(
            "Answers incoming WhatsApp / Messenger / Telegram / SMS chats from the notification. " +
                "Direct chats only; OTP and money messages are never answered; max 6 replies per contact per hour. " +
                "In Auto mode it also texts saved contacts who called and were missed, and tells you by voice what it did. " +
                "Message text is sent to Gemini (free-tier data may be used by Google to improve its products).",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AutoReplyMode.entries.forEach { mode ->
                FilterChip(
                    selected = settings.autoReplyMode == mode,
                    onClick = { viewModel.setAutoReplyMode(mode) },
                    label = { Text(mode.displayName, style = MaterialTheme.typography.labelSmall) }
                )
            }
        }
        Text(settings.autoReplyMode.description, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
        if (settings.autoReplyMode != AutoReplyMode.OFF && perms.notificationListener != PermissionState.GRANTED) {
            Spacer(Modifier.height(8.dp))
            Text("Notification Access is off. Auto-reply cannot see messages until you enable it.", color = AmberWarn, style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = {
                viewModel.openSystemSettings(viewModel.permissionManager.notificationListenerSettingsIntent())
            }) { Text("Open Notification Access") }
        }
        Spacer(Modifier.height(10.dp))
        SettingSwitchRow(
            "Mark replies as AI",
            "Adds a short '(AI assistant)' signature so people know it is not you typing.",
            settings.autoReplyDisclose,
            viewModel::setAutoReplyDisclose
        )
    }
}
