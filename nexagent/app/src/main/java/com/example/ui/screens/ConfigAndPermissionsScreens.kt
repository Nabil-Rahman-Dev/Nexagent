package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.automation.PermissionState
import com.example.domain.GeminiModelOption
import com.example.ui.NexAgentViewModel
import com.example.ui.components.NexCard
import com.example.ui.components.PillTone
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.CrimsonStop
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.EmeraldActive
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.TextSecondary

@Composable
fun GeminiConfigScreen(viewModel: NexAgentViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val hasKey by viewModel.hasSavedApiKey.collectAsStateWithLifecycle()
    val maskedKey by viewModel.maskedApiKey.collectAsStateWithLifecycle()
    val testResult by viewModel.connectionTestResult.collectAsStateWithLifecycle()
    val isTesting by viewModel.isTestingConnection.collectAsStateWithLifecycle()

    var apiKeyInput by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var selectedModel by remember(settings.selectedModelId) {
        mutableStateOf(GeminiModelOption.fromId(settings.selectedModelId))
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack),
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
                    Text("BYOK Gemini API Status", style = MaterialTheme.typography.titleMedium)
                    StatusPill(
                        label = if (hasKey) "KEY ENCRYPTED" else "NOT CONFIGURED",
                        tone = if (hasKey) PillTone.SUCCESS else PillTone.WARNING
                    )
                }
                if (maskedKey != null) {
                    Spacer(Modifier.height(6.dp))
                    Text("Stored Key: $maskedKey", style = MaterialTheme.typography.labelSmall, color = CyberCyan)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Your API key is encrypted using hardware-backed Android Keystore (AES-256-GCM) and stored in private app storage. It is never logged or sent to any developer server.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
        }

        item {
            NexCard {
                Text(if (hasKey) "Update or Change API Key" else "Configure Gemini API Key", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = apiKeyInput,
                    onValueChange = { apiKeyInput = it },
                    label = { Text("Google Gemini API Key") },
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(
                                imageVector = if (showKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = "Show or hide API key"
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("gemini_api_key_input")
                )
                Spacer(Modifier.height(10.dp))
                Text("Select Gemini Model", style = MaterialTheme.typography.titleMedium)
                GeminiModelOption.entries.forEach { option ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selectedModel == option,
                            onClick = {
                                selectedModel = option
                                viewModel.setSelectedModel(option)
                            }
                        )
                        Column {
                            Text(option.displayName, style = MaterialTheme.typography.bodyLarge)
                            Text(option.description, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { viewModel.testGeminiConnection(apiKeyInput, selectedModel.modelId) },
                        enabled = !isTesting,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("gemini_test_connection_btn")
                    ) {
                        Text(if (isTesting) "Testing..." else "Test Connection")
                    }
                    Button(
                        onClick = {
                            if (apiKeyInput.isNotBlank()) {
                                viewModel.saveApiKey(apiKeyInput, selectedModel.modelId)
                                apiKeyInput = ""
                            } else {
                                viewModel.setSelectedModel(selectedModel)
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("gemini_save_key_btn")
                    ) {
                        Text("Save Config")
                    }
                }
                testResult?.let { res ->
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = res.statusMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (res.success) EmeraldActive else AmberWarn
                    )
                    res.error?.let { err ->
                        Text(
                            text = "Solution: ${err.solution}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                }
                if (hasKey) {
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { viewModel.deleteApiKey() },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = CrimsonStop),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("gemini_delete_key_btn")
                    ) {
                        Text("Delete Stored API Key")
                    }
                }
            }
        }

        item {
            NexCard {
                Text("Device Security Notice", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    "While NexAgent encrypts your key with Android Keystore AES-256-GCM, no mobile app can protect secrets if the Android OS itself is rooted or compromised. Always delete your key before selling or lending your device.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
        }
    }
}

@Composable
fun LocalAiSettingsScreen(viewModel: NexAgentViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val localStatus by viewModel.localAiStatus.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            NexCard(accentBorder = true) {
                Text("Hybrid Local AI Status", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusPill(label = "LOCAL ENGINE READY", tone = PillTone.SUCCESS)
                    StatusPill(
                        label = if (localStatus.aiCorePackageInstalled) "AICORE PRESENT" else "AICORE ABSENT",
                        tone = if (localStatus.aiCorePackageInstalled) PillTone.SUCCESS else PillTone.NEUTRAL
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(localStatus.geminiNanoNote, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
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
                        Text("Force Local-Only Mode", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Disable Cloud Gemini calls and route all commands strictly to the offline Local Engine.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = settings.localOnlyMode,
                        onCheckedChange = { viewModel.setLocalOnlyMode(it) },
                        modifier = Modifier.testTag("local_only_mode_switch")
                    )
                }
            }
        }

        item {
            NexCard {
                Text("Supported Offline Bilingual Commands", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    "• App Launch: \"Open YouTube\", \"ইউটিউব খোলো\"\n" +
                        "• Hardware: \"Turn on flashlight\", \"ফ্ল্যাশলাইট চালু করো\", \"Increase volume\", \"ভলিউম বাড়াও\"\n" +
                        "• Navigation: \"Go Home\", \"Go Back\", \"Take a screenshot\", \"Scroll down\"\n" +
                        "• Files & Photos: \"Find a downloaded PDF\", \"Search my gallery for a photo\"\n" +
                        "• Multi-Step: \"Open Chrome and search for Python tutorials\"",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
        }
    }
}

@Composable
fun PermissionsDashboardScreen(viewModel: NexAgentViewModel) {
    val perms by viewModel.permissions.collectAsStateWithLifecycle()

    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { viewModel.refreshSystemStatus() }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { viewModel.refreshSystemStatus() }

    LaunchedEffect(Unit) {
        viewModel.refreshSystemStatus()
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
                Text("OEM & Background Guidance", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(viewModel.permissionManager.getOemGuidance(), style = MaterialTheme.typography.bodyMedium, color = CyberCyan)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusPill(
                        label = if (perms.shizukuInstalled) "SHIZUKU DETECTED" else "SHIZUKU OPTIONAL",
                        tone = if (perms.shizukuInstalled) PillTone.INFO else PillTone.NEUTRAL
                    )
                    StatusPill(
                        label = if (perms.mediaProjectionReady) "PROJECTION READY" else "ON-DEMAND PROJECTION",
                        tone = if (perms.mediaProjectionReady) PillTone.SUCCESS else PillTone.NEUTRAL
                    )
                }
            }
        }

        items(perms.allItems, key = { it.id }) { item ->
            NexCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(item.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    StatusPill(
                        label = item.state.label.uppercase(),
                        tone = when (item.state) {
                            PermissionState.GRANTED -> PillTone.SUCCESS
                            PermissionState.DENIED -> if (item.isRequiredForCore) PillTone.ERROR else PillTone.WARNING
                            PermissionState.UNAVAILABLE -> PillTone.NEUTRAL
                        }
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(item.description, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        when (item.id) {
                            "mic" -> micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            "notifications" -> {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    viewModel.openSystemSettings(viewModel.permissionManager.appDetailsSettingsIntent())
                                }
                            }
                            "accessibility" -> viewModel.openSystemSettings(viewModel.permissionManager.accessibilitySettingsIntent())
                            "notification_listener" -> viewModel.openSystemSettings(viewModel.permissionManager.notificationListenerSettingsIntent())
                            "overlay" -> viewModel.openSystemSettings(viewModel.permissionManager.overlaySettingsIntent())
                            "battery" -> viewModel.openSystemSettings(viewModel.permissionManager.batteryOptimizationSettingsIntent())
                            "usage_stats" -> viewModel.openSystemSettings(viewModel.permissionManager.usageAccessSettingsIntent())
                            "write_settings" -> viewModel.openSystemSettings(viewModel.permissionManager.writeSettingsIntent())
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (item.state == PermissionState.GRANTED) "Review in Settings" else "Configure Permission")
                }
            }
        }

        item {
            NexCard {
                Text("MediaProjection Single-Frame Capture", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Grant on-demand screen pixel capture for Vision Agent inspection.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { viewModel.requestMediaProjectionConsent() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Request MediaProjection Consent")
                }
            }
        }
    }
}
