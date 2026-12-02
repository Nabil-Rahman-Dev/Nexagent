package com.nabil.nexagnet

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nabil.nexagnet.automation.AgentActivityBus
import com.nabil.nexagnet.automation.UiSystemLauncherRequest
import com.nabil.nexagnet.automation.VoiceListeningService
import com.nabil.nexagnet.automation.VoiceServiceState
import com.nabil.nexagnet.ui.NexAgentViewModel
import com.nabil.nexagnet.ui.components.GlassBackground
import com.nabil.nexagnet.ui.navigation.NexAgentRootNavigation
import com.nabil.nexagnet.ui.theme.NexAgentTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class MainActivity : ComponentActivity() {

    private var permissionResult: CompletableDeferred<Unit>? = null

    private val multiPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        permissionResult?.complete(Unit)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as NexAgentApp
        setContent {
            NexAgentTheme {
                val vm: NexAgentViewModel = viewModel(
                    factory = NexAgentViewModel.Factory(this, app.container)
                )

                val photoPickerLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.PickVisualMedia()
                ) { uri ->
                    if (uri != null) {
                        vm.saveMemoryEntry("CONTEXT_FACT", "last_picked_photo_uri", uri.toString())
                    }
                }

                val documentPickerLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) {
                        vm.saveMemoryEntry("CONTEXT_FACT", "last_picked_document_uri", uri.toString())
                        runCatching {
                            val openIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            startActivity(openIntent)
                        }
                    }
                }

                LaunchedEffect(Unit) {
                    vm.launcherRequests.collect { request ->
                        when (request) {
                            is UiSystemLauncherRequest.OpenPhotoPicker -> {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            }
                            is UiSystemLauncherRequest.OpenDocumentPicker -> {
                                documentPickerLauncher.launch(arrayOf(request.mimeType))
                            }
                        }
                    }
                }

                GlassBackground {
                    NexAgentRootNavigation(viewModel = vm)
                }
            }
        }

        launchBackgroundModeIfReady(app)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        AgentActivityBus.setAppInForeground(true)
    }

    override fun onStop() {
        AgentActivityBus.setAppInForeground(false)
        super.onStop()
    }

    /**
     * After setup is done, opening the app starts the background agent (floating bubble, wake word,
     * auto-reply) and closes this screen. Long-press the bubble or tap the notification to come back
     * (those open the app with EXTRA_STAY_OPEN so it stays visible).
     */
    private fun launchBackgroundModeIfReady(app: NexAgentApp) {
        val stayOpen = intent?.getBooleanExtra(EXTRA_STAY_OPEN, false) == true
        lifecycleScope.launch {
            val prefs = app.container.preferencesRepository.settingsFlow.first()
            if (!prefs.setupCompleted) return@launch

            // One-time request for the runtime permissions the agent's skills need (calls, SMS, contacts...).
            val sp = getSharedPreferences("nexagent_runtime", MODE_PRIVATE)
            if (!sp.getBoolean("asked_runtime_permissions", false)) {
                val wanted = buildList {
                    add(Manifest.permission.RECORD_AUDIO)
                    if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
                    add(Manifest.permission.READ_CONTACTS)
                    add(Manifest.permission.CALL_PHONE)
                    add(Manifest.permission.SEND_SMS)
                }.filter { ContextCompat.checkSelfPermission(this@MainActivity, it) != PackageManager.PERMISSION_GRANTED }
                sp.edit().putBoolean("asked_runtime_permissions", true).apply()
                if (wanted.isNotEmpty()) {
                    permissionResult = CompletableDeferred()
                    multiPermissionLauncher.launch(wanted.toTypedArray())
                    permissionResult?.await()
                }
            }

            val micGranted = ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            if (!micGranted) return@launch

            // Always bring the background agent up once setup is complete.
            VoiceListeningService.start(this@MainActivity)

            val overlayOk = Settings.canDrawOverlays(this@MainActivity) || !prefs.floatingBubbleEnabled
            if (prefs.autoCloseOnLaunch && !stayOpen && overlayOk) {
                val running = withTimeoutOrNull(2_500L) { VoiceServiceState.isRunning.first { it } } == true
                if (running) {
                    delay(400L)
                    finishAndRemoveTask()
                }
            }
        }
    }

    companion object {
        const val EXTRA_STAY_OPEN = "com.nabil.nexagnet.extra.STAY_OPEN"
    }
}
