package com.nabil.nexagnet.automation

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.speech.SpeechRecognizer
import android.view.accessibility.AccessibilityManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class PermissionState(val label: String) {
    GRANTED("Granted"),
    DENIED("Denied"),
    UNAVAILABLE("Unavailable")
}

data class PermissionItemStatus(
    val id: String,
    val title: String,
    val description: String,
    val state: PermissionState,
    val isRequiredForCore: Boolean,
    val detailNote: String = ""
)

data class SystemAutomationSnapshot(
    val microphone: PermissionState = PermissionState.DENIED,
    val notifications: PermissionState = PermissionState.DENIED,
    val accessibility: PermissionState = PermissionState.DENIED,
    val notificationListener: PermissionState = PermissionState.DENIED,
    val overlay: PermissionState = PermissionState.DENIED,
    val batteryUnrestricted: PermissionState = PermissionState.DENIED,
    val usageStats: PermissionState = PermissionState.DENIED,
    val writeSettings: PermissionState = PermissionState.DENIED,
    val mediaProjectionReady: Boolean = false,
    val speechRecognitionAvailable: Boolean = false,
    val aiCoreAvailable: Boolean = false,
    val shizukuInstalled: Boolean = false,
    val isOnline: Boolean = false,
    val deviceManufacturer: String = Build.MANUFACTURER
) {
    val allItems: List<PermissionItemStatus>
        get() = listOf(
            PermissionItemStatus(
                id = "mic",
                title = "Microphone (RECORD_AUDIO)",
                description = "Required for Tap-to-Talk, bilingual voice commands, and custom wake word.",
                state = microphone,
                isRequiredForCore = true
            ),
            PermissionItemStatus(
                id = "notifications",
                title = "Notifications (POST_NOTIFICATIONS)",
                description = "Required on Android 13+ for foreground voice listening controls and task alerts.",
                state = notifications,
                isRequiredForCore = true
            ),
            PermissionItemStatus(
                id = "accessibility",
                title = "Accessibility Service",
                description = "Enables screen reading, taps, swipes, scrolling, and non-password form entry.",
                state = accessibility,
                isRequiredForCore = false,
                detailNote = if (accessibility == PermissionState.GRANTED) "Connected" else "Enable NexAgent in Android Accessibility settings"
            ),
            PermissionItemStatus(
                id = "notification_listener",
                title = "Notification Access",
                description = "Allows reading and summarizing recent non-sensitive notifications on request.",
                state = notificationListener,
                isRequiredForCore = false
            ),
            PermissionItemStatus(
                id = "overlay",
                title = "Display Over Other Apps",
                description = "Needed for the floating NexAgent bubble that stays on screen after the app closes.",
                state = overlay,
                isRequiredForCore = false
            ),
            PermissionItemStatus(
                id = "battery",
                title = "Battery Optimization Unrestricted",
                description = "Reduces background kills on Android 14+ and Tecno HiOS / OEM devices.",
                state = batteryUnrestricted,
                isRequiredForCore = false,
                detailNote = "Manufacturer: $deviceManufacturer"
            ),
            PermissionItemStatus(
                id = "usage_stats",
                title = "Usage Access (UsageStatsManager)",
                description = "Optional foreground app awareness for smarter App Agent context.",
                state = usageStats,
                isRequiredForCore = false
            ),
            PermissionItemStatus(
                id = "write_settings",
                title = "Modify System Settings",
                description = "Allows direct screen brightness adjustment without opening Settings manually.",
                state = writeSettings,
                isRequiredForCore = false
            )
        )
}

class PermissionManager(private val context: Context) {

    private val _snapshot = MutableStateFlow(refreshNow())
    val snapshot: StateFlow<SystemAutomationSnapshot> = _snapshot.asStateFlow()

    fun refresh(): SystemAutomationSnapshot {
        val current = refreshNow()
        _snapshot.value = current
        return current
    }

    private fun refreshNow(): SystemAutomationSnapshot {
        val micState = if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            PermissionState.GRANTED
        } else {
            PermissionState.DENIED
        }

        val notifState = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            ) PermissionState.GRANTED else PermissionState.DENIED
        } else {
            if (NotificationManagerCompat.from(context).areNotificationsEnabled()) {
                PermissionState.GRANTED
            } else {
                PermissionState.DENIED
            }
        }

        val accessibilityState = if (isAccessibilityServiceEnabled()) {
            PermissionState.GRANTED
        } else {
            PermissionState.DENIED
        }

        val notifListenerState = if (isNotificationListenerEnabled()) {
            PermissionState.GRANTED
        } else {
            PermissionState.DENIED
        }

        val overlayState = if (Settings.canDrawOverlays(context)) {
            PermissionState.GRANTED
        } else {
            PermissionState.DENIED
        }

        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val batteryState = if (powerManager?.isIgnoringBatteryOptimizations(context.packageName) == true) {
            PermissionState.GRANTED
        } else {
            PermissionState.DENIED
        }

        val usageState = if (hasUsageStatsPermission()) {
            PermissionState.GRANTED
        } else {
            PermissionState.DENIED
        }

        val writeSettingsState = if (Settings.System.canWrite(context)) {
            PermissionState.GRANTED
        } else {
            PermissionState.DENIED
        }

        val speechAvailable = runCatching {
            SpeechRecognizer.isRecognitionAvailable(context)
        }.getOrDefault(false)

        val aiCoreInstalled = isPackageInstalled("com.google.android.aicore")
        val shizukuInstalled = isPackageInstalled("moe.shizuku.privileged.api")

        return SystemAutomationSnapshot(
            microphone = micState,
            notifications = notifState,
            accessibility = accessibilityState,
            notificationListener = notifListenerState,
            overlay = overlayState,
            batteryUnrestricted = batteryState,
            usageStats = usageState,
            writeSettings = writeSettingsState,
            mediaProjectionReady = ScreenCaptureBridge.hasConsentGrant.value,
            speechRecognitionAvailable = speechAvailable,
            aiCoreAvailable = aiCoreInstalled,
            shizukuInstalled = shizukuInstalled,
            isOnline = checkInternetAvailable()
        )
    }

    fun isAccessibilityServiceEnabled(): Boolean {
        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        val enabledServices = am?.getEnabledAccessibilityServiceList(
            AccessibilityServiceInfo.FEEDBACK_ALL_MASK
        ) ?: emptyList()
        val expectedComponent = ComponentName(context, NexAgentAccessibilityService::class.java)
        if (enabledServices.any {
                it.resolveInfo?.serviceInfo?.let { si ->
                    si.packageName == expectedComponent.packageName && si.name == expectedComponent.className
                } == true
            }
        ) {
            return true
        }
        val secureSetting = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return secureSetting.contains(expectedComponent.flattenToString()) ||
            secureSetting.contains(expectedComponent.flattenToShortString())
    }

    fun isNotificationListenerEnabled(): Boolean {
        return NotificationManagerCompat.getEnabledListenerPackages(context)
            .contains(context.packageName)
    }

    private fun hasUsageStatsPermission(): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
            ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun isPackageInstalled(pkg: String): Boolean {
        return runCatching {
            context.packageManager.getPackageInfo(pkg, 0)
            true
        }.getOrDefault(false)
    }

    /**
     * True when the phone has ANY network that can carry internet traffic.
     *
     * NET_CAPABILITY_VALIDATED is deliberately NOT required: Android only sets it after its own
     * connectivity probe to Google succeeds, which regularly fails (or lags) on mobile/ISP networks,
     * private DNS, VPNs and captive portals even though the app's own HTTPS calls work fine.
     * Requiring it made NexAgent report "no internet" while the connection was perfectly usable.
     * The real request result (IOException) is the final judge, not this pre-check.
     */
    fun checkInternetAvailable(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true // cannot tell -> let the real request decide
        val active = cm.activeNetwork
        val activeCaps = active?.let { cm.getNetworkCapabilities(it) }
        if (activeCaps != null && activeCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            return true
        }
        @Suppress("DEPRECATION")
        return runCatching {
            cm.allNetworks.any { n ->
                cm.getNetworkCapabilities(n)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            }
        }.getOrDefault(true)
    }

    fun accessibilitySettingsIntent(): Intent =
        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun notificationListenerSettingsIntent(): Intent =
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun overlaySettingsIntent(): Intent =
        Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** One-tap system dialog "Allow NexAgent to always run in the background?" (falls back to the list screen). */
    fun batteryOptimizationSettingsIntent(): Intent =
        Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun usageAccessSettingsIntent(): Intent =
        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun writeSettingsIntent(): Intent =
        Intent(
            Settings.ACTION_MANAGE_WRITE_SETTINGS,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun appDetailsSettingsIntent(): Intent =
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun launchSettingsSafely(intent: Intent): Boolean {
        return runCatching {
            context.startActivity(intent)
            true
        }.recoverCatching { err ->
            if (intent.action != Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS) throw err
            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrElse {
            runCatching {
                context.startActivity(appDetailsSettingsIntent())
                true
            }.getOrDefault(false)
        }
    }

    fun getOemGuidance(): String {
        val mfr = Build.MANUFACTURER.lowercase()
        return when {
            mfr.contains("tecno") || mfr.contains("infinix") || mfr.contains("itel") ->
                "Tecno HiOS / Transsion detected: Open Phone Master -> App Management -> Auto-start & Battery Saver -> allow NexAgent to run in background."
            mfr.contains("xiaomi") || mfr.contains("redmi") || mfr.contains("poco") ->
                "MIUI/HyperOS detected: Enable Autostart and set Battery Saver to 'No restrictions' in App Info."
            mfr.contains("samsung") ->
                "One UI detected: Add NexAgent to 'Never auto sleeping apps' under Device Care -> Battery."
            else ->
                "On Android 14+, disable battery optimization for NexAgent if you use Always Listening mode. Background starts after force-stop are restricted by Android OS."
        }
    }
}
