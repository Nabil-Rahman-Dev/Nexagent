package com.nabil.nexagnet.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nabil.nexagnet.R
import com.nabil.nexagnet.automation.PermissionState
import com.nabil.nexagnet.domain.GeminiModelOption
import com.nabil.nexagnet.ui.NexAgentViewModel
import com.nabil.nexagnet.ui.components.NexCard
import com.nabil.nexagnet.ui.components.PillTone
import com.nabil.nexagnet.ui.components.StatusPill
import com.nabil.nexagnet.ui.theme.AmberWarn
import com.nabil.nexagnet.ui.theme.CyberCyan
import com.nabil.nexagnet.ui.theme.ElectricBlue
import com.nabil.nexagnet.ui.theme.EmeraldActive
import com.nabil.nexagnet.ui.theme.NeonViolet
import com.nabil.nexagnet.ui.theme.ObsidianBlack
import com.nabil.nexagnet.ui.theme.TextSecondary
import kotlinx.coroutines.delay

@Composable
fun SplashScreen(
    setupCompleted: Boolean,
    onNavigateNext: (goToWizard: Boolean) -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "orbPulse")
    val scale by infiniteTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orbScale"
    )

    LaunchedEffect(setupCompleted) {
        delay(1200L)
        onNavigateNext(!setupCompleted)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(ObsidianBlack, Color(0xFF0B132B), ObsidianBlack)
                )
            )
            .safeDrawingPadding(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(24.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_nexagent_orb),
                contentDescription = "NexAgent AI Core",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(164.dp)
                    .scale(scale)
                    .clip(CircleShape)
            )
            Spacer(Modifier.height(24.dp))
            Text(
                text = "NexAgent",
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Multi-Agent Non-Root Android Operator",
                style = MaterialTheme.typography.bodyMedium,
                color = CyberCyan,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(24.dp))
            StatusPill(label = "HYBRID LOCAL + BYOK GEMINI", tone = PillTone.INFO)
        }
    }
}

@Composable
fun SetupWizardScreen(
    viewModel: NexAgentViewModel,
    onFinishWizard: () -> Unit
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val perms by viewModel.permissions.collectAsStateWithLifecycle()
    val hasKey by viewModel.hasSavedApiKey.collectAsStateWithLifecycle()
    val testResult by viewModel.connectionTestResult.collectAsStateWithLifecycle()
    val isTesting by viewModel.isTestingConnection.collectAsStateWithLifecycle()
    val localAi by viewModel.localAiStatus.collectAsStateWithLifecycle()
    val wakeTestStatus by viewModel.wakeWordTestStatus.collectAsStateWithLifecycle()

    var stage by remember { mutableIntStateOf(1) }
    val totalStages = 13

    var apiKeyInput by remember { mutableStateOf("") }
    var showApiKey by remember { mutableStateOf(false) }
    var selectedModel by remember { mutableStateOf(GeminiModelOption.fromId(settings.selectedModelId)) }

    var wakePhraseInput by remember { mutableStateOf(settings.wakeWordPhrase) }
    var wakeEnabled by remember { mutableStateOf(settings.wakeWordEnabled) }
    var wakeSensitivity by remember { mutableFloatStateOf(settings.wakeWordSensitivity) }
    var wakeValidationMsg by remember { mutableStateOf<String?>(null) }

    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { viewModel.refreshSystemStatus() }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { viewModel.refreshSystemStatus() }

    LaunchedEffect(stage) {
        viewModel.refreshSystemStatus()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack)
            .safeDrawingPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        // Header + Progress
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "NexAgent Setup",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            StatusPill(label = "Stage $stage / $totalStages", tone = PillTone.INFO)
        }
        Spacer(Modifier.height(10.dp))
        LinearProgressIndicator(
            progress = { stage.toFloat() / totalStages.toFloat() },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp)),
            color = ElectricBlue,
            trackColor = Color(0xFF1A2444)
        )
        Spacer(Modifier.height(18.dp))

        // Scrollable stage content
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            when (stage) {
                1 -> {
                    Image(
                        painter = painterResource(id = R.drawable.img_automation_banner),
                        contentDescription = "NexAgent Setup Banner",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp)
                            .clip(RoundedCornerShape(18.dp))
                    )
                    NexCard(accentBorder = true) {
                        Text("Welcome to NexAgent", style = MaterialTheme.typography.headlineMedium)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "NexAgent is your non-root personal Android AI operator. It runs a 9-agent architecture combining an offline bilingual Local Engine (English & বাংলা) with your own Google Gemini API key (BYOK).",
                            style = MaterialTheme.typography.bodyLarge,
                            color = TextSecondary
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "• Zero root required\n• Encrypted Android Keystore API vault\n• Optional permissions — skip any feature you do not need",
                            style = MaterialTheme.typography.bodyMedium,
                            color = CyberCyan
                        )
                    }
                }

                2 -> WizardPermissionCard(
                    icon = Icons.Filled.Mic,
                    title = "Microphone Permission",
                    state = perms.microphone,
                    whyNeeded = "Allows Tap-to-Talk bilingual voice commands and local custom wake-word listening. NexAgent never records audio secretly; active listening always displays a persistent system notification.",
                    primaryButtonLabel = "Grant Microphone",
                    onPrimaryClick = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                    secondaryLabel = "Open App Settings",
                    onSecondaryClick = { viewModel.openSystemSettings(viewModel.permissionManager.appDetailsSettingsIntent()) }
                )

                3 -> {
                    NexCard(accentBorder = true) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.RecordVoiceOver, contentDescription = null, tint = CyberCyan)
                            Spacer(Modifier.width(10.dp))
                            Text("Speech Recognition Configuration", style = MaterialTheme.typography.titleMedium)
                        }
                        Spacer(Modifier.height(10.dp))
                        StatusPill(
                            label = if (perms.speechRecognitionAvailable) "SYSTEM STT AVAILABLE" else "UNAVAILABLE ON DEVICE",
                            tone = if (perms.speechRecognitionAvailable) PillTone.SUCCESS else PillTone.WARNING
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "NexAgent uses Android's SpeechRecognizer for English (en-US) and Bengali (bn-BD / bn-IN) voice commands. For offline voice support, ensure Google Speech Recognition offline packs are downloaded in Android System Settings.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                        Spacer(Modifier.height(12.dp))
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Notification Permission (Android 13+)", style = MaterialTheme.typography.bodyMedium)
                                StatusPill(
                                    label = perms.notifications.label,
                                    tone = if (perms.notifications == PermissionState.GRANTED) PillTone.SUCCESS else PillTone.WARNING
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Allow Notifications")
                            }
                        }
                    }
                }

                4 -> WizardPermissionCard(
                    icon = Icons.Filled.TouchApp,
                    title = "Accessibility Service (Optional)",
                    state = perms.accessibility,
                    whyNeeded = "Required for Phone Agent screen actions: Home/Back navigation, tapping buttons, scrolling, taking Android 9+ screenshots, and typing into non-password fields. NexAgent explicitly blocks automatic password/OTP typing.",
                    primaryButtonLabel = "Open Accessibility Settings",
                    onPrimaryClick = { viewModel.openSystemSettings(viewModel.permissionManager.accessibilitySettingsIntent()) }
                )

                5 -> WizardPermissionCard(
                    icon = Icons.Filled.Notifications,
                    title = "Notification Access (Optional)",
                    state = perms.notificationListener,
                    whyNeeded = "Lets you ask 'Read my recent notifications'. Sensitive verification codes and OTP patterns are automatically redacted before agents inspect notifications.",
                    primaryButtonLabel = "Open Notification Access",
                    onPrimaryClick = { viewModel.openSystemSettings(viewModel.permissionManager.notificationListenerSettingsIntent()) }
                )

                6 -> {
                    NexCard(accentBorder = true) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.ScreenShare, contentDescription = null, tint = NeonViolet)
                            Spacer(Modifier.width(10.dp))
                            Text("MediaProjection Screen Vision", style = MaterialTheme.typography.titleMedium)
                        }
                        Spacer(Modifier.height(10.dp))
                        StatusPill(
                            label = if (perms.mediaProjectionReady) "CONSENT GRANTED" else "REQUESTED ON DEMAND",
                            tone = if (perms.mediaProjectionReady) PillTone.SUCCESS else PillTone.INFO
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "Android requires explicit system consent whenever screen pixels are captured. NexAgent captures only a single frame on your command and never sends screen pixels to Cloud AI unless you explicitly enable Cloud Screen Analysis.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = { viewModel.requestMediaProjectionConsent() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Grant Screen Capture Consent Now (Optional)")
                        }
                    }
                }

                7 -> WizardPermissionCard(
                    icon = Icons.Filled.Layers,
                    title = "Display Over Other Apps (Optional)",
                    state = perms.overlay,
                    whyNeeded = "Optional special permission used if you want floating status indicators or quick-stop overlays while automating other apps.",
                    primaryButtonLabel = "Open Overlay Settings",
                    onPrimaryClick = { viewModel.openSystemSettings(viewModel.permissionManager.overlaySettingsIntent()) }
                )

                8 -> WizardPermissionCard(
                    icon = Icons.Filled.BatteryChargingFull,
                    title = "Battery Optimization & OEM Guidance",
                    state = perms.batteryUnrestricted,
                    whyNeeded = viewModel.permissionManager.getOemGuidance(),
                    primaryButtonLabel = "Open Battery Optimization Settings",
                    onPrimaryClick = { viewModel.openSystemSettings(viewModel.permissionManager.batteryOptimizationSettingsIntent()) }
                )

                9 -> {
                    NexCard(accentBorder = true) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Key, contentDescription = null, tint = CyberCyan)
                            Spacer(Modifier.width(10.dp))
                            Text("BYOK Gemini API Configuration", style = MaterialTheme.typography.titleMedium)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Bring Your Own Key: your Gemini API key is encrypted via Android Keystore AES-256-GCM and sent directly from your phone to Google Gemini over HTTPS. No shared key is bundled.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            value = apiKeyInput,
                            onValueChange = { apiKeyInput = it },
                            label = { Text(if (hasKey) "Replace Saved API Key (AIza...)" else "Enter Gemini API Key (AIza...)") },
                            singleLine = true,
                            visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showApiKey = !showApiKey }) {
                                    Icon(
                                        imageVector = if (showApiKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                        contentDescription = "Toggle key visibility"
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("wizard_api_key_input")
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GeminiModelOption.entries.forEach { option ->
                                val selected = option == selectedModel
                                OutlinedButton(
                                    onClick = { selectedModel = option },
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = if (selected) ElectricBlue.copy(alpha = 0.25f) else Color.Transparent
                                    ),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        option.modelId.removePrefix("gemini-"),
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = { viewModel.testGeminiConnection(apiKeyInput, selectedModel.modelId) },
                                enabled = !isTesting,
                                modifier = Modifier.weight(1f)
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
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Save Key")
                            }
                        }
                        if (hasKey) {
                            Spacer(Modifier.height(8.dp))
                            StatusPill(label = "ENCRYPTED KEY STORED IN KEYSTORE", tone = PillTone.SUCCESS)
                        }
                        testResult?.let { res ->
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = res.statusMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (res.success) EmeraldActive else AmberWarn
                            )
                        }
                    }
                }

                10 -> {
                    NexCard(accentBorder = true) {
                        Text("Custom Wake Word Configuration", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Create your own wake phrase in English or Bengali (e.g. Hey Jarvis, Hello Nex, Hey Nabil, হ্যালো নেক্স). Wake-word matching runs locally via AudioRecord VAD + SpeechRecognizer.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = wakePhraseInput,
                            onValueChange = {
                                wakePhraseInput = it
                                val (ok, msg) = viewModel.validateWakeWordPhrase(it)
                                wakeValidationMsg = if (ok) null else msg
                            },
                            label = { Text("Custom Wake Phrase") },
                            singleLine = true,
                            isError = wakeValidationMsg != null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("wizard_wake_phrase_input")
                        )
                        wakeValidationMsg?.let {
                            Text(it, color = AmberWarn, style = MaterialTheme.typography.labelSmall)
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "Sensitivity: ${(wakeSensitivity * 100).toInt()}%",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Slider(
                            value = wakeSensitivity,
                            onValueChange = { wakeSensitivity = it },
                            valueRange = 0.1f..1.0f
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = { viewModel.testCustomWakeWordLive() },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Test Mic Phrase")
                            }
                            Button(
                                onClick = {
                                    val (ok, _) = viewModel.validateWakeWordPhrase(wakePhraseInput)
                                    if (ok) {
                                        viewModel.saveWakeWordConfig(wakePhraseInput, wakeEnabled, wakeSensitivity)
                                        wakeValidationMsg = "Saved \"$wakePhraseInput\""
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Save Phrase")
                            }
                        }
                        wakeTestStatus?.let {
                            Spacer(Modifier.height(8.dp))
                            Text(it, style = MaterialTheme.typography.bodyMedium, color = CyberCyan)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Note: On Android 14+, Always Listening requires Microphone permission and runs with a persistent notification. It cannot auto-resume silently after a manual Force Stop.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                }

                11 -> {
                    NexCard(accentBorder = true) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Memory, contentDescription = null, tint = CyberCyan)
                            Spacer(Modifier.width(10.dp))
                            Text("Local AI Availability Check", style = MaterialTheme.typography.titleMedium)
                        }
                        Spacer(Modifier.height(10.dp))
                        StatusPill(
                            label = "LOCAL BILINGUAL ENGINE READY",
                            tone = PillTone.SUCCESS
                        )
                        Spacer(Modifier.height(8.dp))
                        StatusPill(
                            label = if (localAi.aiCorePackageInstalled) "AICORE / GEMINI NANO DETECTED" else "AICORE NOT INSTALLED",
                            tone = if (localAi.aiCorePackageInstalled) PillTone.SUCCESS else PillTone.NEUTRAL
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            localAi.geminiNanoNote,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                }

                12 -> {
                    NexCard(accentBorder = true) {
                        Text("Automation Permission Summary", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(10.dp))
                        perms.allItems.forEach { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(item.title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                StatusPill(
                                    label = item.state.label,
                                    tone = when (item.state) {
                                        PermissionState.GRANTED -> PillTone.SUCCESS
                                        PermissionState.DENIED -> if (item.isRequiredForCore) PillTone.ERROR else PillTone.WARNING
                                        PermissionState.UNAVAILABLE -> PillTone.NEUTRAL
                                    }
                                )
                            }
                        }
                    }
                }

                13 -> {
                    NexCard(accentBorder = true) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Security, contentDescription = null, tint = EmeraldActive)
                            Spacer(Modifier.width(10.dp))
                            Text("Final Setup Verification", style = MaterialTheme.typography.headlineSmall)
                        }
                        Spacer(Modifier.height(10.dp))
                        val checks = listOf(
                            "Local Bilingual Intent Engine" to true,
                            "Microphone Voice Input" to (perms.microphone == PermissionState.GRANTED),
                            "Accessibility Automation" to (perms.accessibility == PermissionState.GRANTED),
                            "BYOK Gemini Cloud Key" to hasKey,
                            "Custom Wake Word (${settings.wakeWordPhrase})" to settings.wakeWordPhrase.isNotBlank()
                        )
                        checks.forEach { (label, ok) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(label, style = MaterialTheme.typography.bodyMedium)
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    tint = if (ok) EmeraldActive else AmberWarn,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "Any disabled optional permissions remain off until you enable them in Permissions Dashboard. You are ready to enter NexAgent.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // Bottom wizard controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (stage > 1) {
                OutlinedButton(
                    onClick = { stage-- },
                    modifier = Modifier.testTag("wizard_prev_button")
                ) {
                    Text("Back")
                }
            } else {
                TextButton(
                    onClick = {
                        viewModel.completeSetupWizard()
                        onFinishWizard()
                    },
                    modifier = Modifier.testTag("wizard_skip_all_button")
                ) {
                    Text("Skip to Dashboard", color = TextSecondary)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (stage in 2..12) {
                    TextButton(
                        onClick = { stage++ },
                        modifier = Modifier.testTag("wizard_skip_step_button")
                    ) {
                        Text("Skip Step", color = TextSecondary)
                    }
                }
                Button(
                    onClick = {
                        if (stage < totalStages) {
                            stage++
                        } else {
                            viewModel.completeSetupWizard()
                            onFinishWizard()
                        }
                    },
                    modifier = Modifier.testTag("wizard_next_button")
                ) {
                    Text(if (stage < totalStages) "Continue" else "Launch NexAgent")
                }
            }
        }
    }
}

@Composable
private fun WizardPermissionCard(
    icon: ImageVector,
    title: String,
    state: PermissionState,
    whyNeeded: String,
    primaryButtonLabel: String,
    onPrimaryClick: () -> Unit,
    secondaryLabel: String? = null,
    onSecondaryClick: (() -> Unit)? = null
) {
    NexCard(accentBorder = true) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(icon, contentDescription = null, tint = CyberCyan)
                Spacer(Modifier.width(10.dp))
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
            StatusPill(
                label = state.label.uppercase(),
                tone = when (state) {
                    PermissionState.GRANTED -> PillTone.SUCCESS
                    PermissionState.DENIED -> PillTone.WARNING
                    PermissionState.UNAVAILABLE -> PillTone.NEUTRAL
                }
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(whyNeeded, style = MaterialTheme.typography.bodyLarge, color = TextSecondary)
        Spacer(Modifier.height(14.dp))
        Button(
            onClick = onPrimaryClick,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(primaryButtonLabel)
        }
        if (secondaryLabel != null && onSecondaryClick != null) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onSecondaryClick,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(secondaryLabel)
            }
        }
    }
}
