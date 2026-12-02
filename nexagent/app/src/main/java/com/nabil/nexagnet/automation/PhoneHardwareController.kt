package com.nabil.nexagnet.automation

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import com.nabil.nexagnet.security.SecurityPolicyValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

sealed class UiSystemLauncherRequest {
    data object OpenPhotoPicker : UiSystemLauncherRequest()
    data class OpenDocumentPicker(val mimeType: String) : UiSystemLauncherRequest()
}

data class WebPageSummaryResult(
    val url: String,
    val title: String,
    val extractedText: String
)

class PhoneHardwareController(private val context: Context) {

    private var torchEnabled = false

    private val _launcherRequests = MutableSharedFlow<UiSystemLauncherRequest>(extraBufferCapacity = 4)
    val launcherRequests: SharedFlow<UiSystemLauncherRequest> = _launcherRequests.asSharedFlow()

    private val webClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val knownAppAliases: Map<String, List<String>> = mapOf(
        "youtube" to listOf("com.google.android.youtube"),
        "ইউটিউব" to listOf("com.google.android.youtube"),
        "whatsapp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
        "হোয়াটসঅ্যাপ" to listOf("com.whatsapp", "com.whatsapp.w4b"),
        "chrome" to listOf("com.android.chrome"),
        "ক্রোম" to listOf("com.android.chrome"),
        "browser" to listOf("com.android.chrome", "org.mozilla.firefox"),
        "gallery" to listOf("com.google.android.apps.photos", "com.android.gallery3d", "com.transsion.gallery"),
        "photos" to listOf("com.google.android.apps.photos"),
        "গ্যালারি" to listOf("com.google.android.apps.photos", "com.transsion.gallery"),
        "camera" to listOf("com.android.camera", "com.transsion.camera", "com.google.android.GoogleCamera"),
        "ক্যামেরা" to listOf("com.android.camera", "com.transsion.camera"),
        "settings" to listOf("com.android.settings"),
        "সেটিংস" to listOf("com.android.settings"),
        "files" to listOf("com.google.android.apps.nbu.files", "com.android.documentsui"),
        "ফাইল" to listOf("com.google.android.apps.nbu.files", "com.android.documentsui"),
        "maps" to listOf("com.google.android.apps.maps"),
        "gmail" to listOf("com.google.android.gm"),
        "calculator" to listOf("com.google.android.calculator", "com.android.calculator2", "com.transsion.calculator"),
        "calendar" to listOf("com.google.android.calendar"),
        "phone" to listOf("com.google.android.dialer", "com.android.dialer"),
        "messages" to listOf("com.google.android.apps.messaging", "com.android.mms")
    )

    fun openInstalledApp(appQuery: String): Pair<Boolean, String> {
        val clean = appQuery.trim().lowercase()
        if (clean.isEmpty()) return false to "App name cannot be empty."

        val pm = context.packageManager

        // 1. Check known package aliases first
        val aliasPackages = knownAppAliases.entries
            .firstOrNull { (alias, _) -> clean == alias || clean.contains(alias) }
            ?.value.orEmpty()

        for (pkg in aliasPackages) {
            val launch = pm.getLaunchIntentForPackage(pkg)
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val started = runCatching { context.startActivity(launch); true }.getOrDefault(false)
                if (started) return true to "Opened $appQuery ($pkg)."
            }
        }

        // 2. Query launchable activities matching label
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val launchables = pm.queryIntentActivities(mainIntent, PackageManager.MATCH_ALL)
        val matched = launchables.firstOrNull { ri ->
            val label = ri.loadLabel(pm).toString().lowercase()
            val pkg = ri.activityInfo.packageName.lowercase()
            label == clean || label.contains(clean) || pkg.contains(clean)
        }

        if (matched != null) {
            val launch = pm.getLaunchIntentForPackage(matched.activityInfo.packageName)
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val started = runCatching { context.startActivity(launch); true }.getOrDefault(false)
                if (started) {
                    val label = matched.loadLabel(pm).toString()
                    return true to "Opened $label."
                }
            }
        }

        // Fallback for settings explicitly
        if (clean.contains("setting") || clean.contains("সেটিং")) {
            val intent = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(intent); true }.getOrDefault(false)) {
                return true to "Opened Android Settings."
            }
        }

        return false to "No launchable app found matching '$appQuery'."
    }

    fun adjustVolume(action: String, levelPercent: Int? = null): Pair<Boolean, String> {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return false to "AudioManager unavailable."
        val stream = AudioManager.STREAM_MUSIC
        val max = am.getStreamMaxVolume(stream).coerceAtLeast(1)
        val current = am.getStreamVolume(stream)

        return when (action.lowercase()) {
            "up", "increase", "বাড়াও" -> {
                am.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                val updated = am.getStreamVolume(stream)
                true to "Media volume increased ($updated/$max)."
            }
            "down", "decrease", "কমাও" -> {
                am.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                val updated = am.getStreamVolume(stream)
                true to "Media volume decreased ($updated/$max)."
            }
            "mute", "মিউট" -> {
                am.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                true to "Media volume muted."
            }
            "unmute" -> {
                am.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
                true to "Media volume unmuted."
            }
            "set" -> {
                val pct = (levelPercent ?: 50).coerceIn(0, 100)
                val target = ((pct / 100f) * max).toInt().coerceIn(0, max)
                am.setStreamVolume(stream, target, AudioManager.FLAG_SHOW_UI)
                true to "Media volume set to $pct% ($target/$max)."
            }
            else -> true to "Current media volume is $current/$max."
        }
    }

    fun setFlashlight(turnOn: Boolean?): Pair<Boolean, String> {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return false to "CameraManager unavailable."

        return runCatching {
            val cameraId = cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return false to "No hardware flashlight found on this device."

            val nextState = turnOn ?: !torchEnabled
            cm.setTorchMode(cameraId, nextState)
            torchEnabled = nextState
            true to if (nextState) "Flashlight turned ON." else "Flashlight turned OFF."
        }.getOrElse { err ->
            false to "Flashlight control failed: ${err.localizedMessage ?: "hardware busy"}"
        }
    }

    fun setBrightness(percent: Int): Pair<Boolean, String> {
        if (!Settings.System.canWrite(context)) {
            return false to "Modify System Settings permission is not granted."
        }
        val clamped = percent.coerceIn(5, 100)
        val brightness255 = ((clamped / 100f) * 255f).toInt().coerceIn(10, 255)
        return runCatching {
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            )
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS,
                brightness255
            )
            true to "Screen brightness set to $clamped%."
        }.getOrElse {
            false to "Failed to adjust brightness: ${it.localizedMessage}"
        }
    }

    fun openWifiSettings(): Pair<Boolean, String> {
        val intent = Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return if (runCatching { context.startActivity(intent); true }.getOrDefault(false)) {
            true to "Opened Wi-Fi settings (Android 10+ restricts silent background Wi-Fi toggling)."
        } else {
            false to "Could not open Wi-Fi settings."
        }
    }

    fun openBluetoothSettings(): Pair<Boolean, String> {
        val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return if (runCatching { context.startActivity(intent); true }.getOrDefault(false)) {
            true to "Opened Bluetooth settings."
        } else {
            false to "Could not open Bluetooth settings."
        }
    }

    fun openWebSearch(query: String, preferredBrowser: String? = null): Pair<Boolean, String> {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val uri = Uri.parse("https://www.google.com/search?q=$encoded")
        val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!preferredBrowser.isNullOrBlank() && preferredBrowser.equals("chrome", true)) {
            intent.setPackage("com.android.chrome")
        }
        val launched = runCatching { context.startActivity(intent); true }.getOrElse {
            intent.setPackage(null)
            runCatching { context.startActivity(intent); true }.getOrDefault(false)
        }
        return if (launched) {
            true to "Opened web search for \"$query\"."
        } else {
            false to "No browser available to handle search."
        }
    }

    fun openPublicUrl(rawUrl: String): Pair<Boolean, String> {
        val normalized = if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) {
            rawUrl.trim()
        } else {
            "https://${rawUrl.trim()}"
        }
        if (!SecurityPolicyValidator.isSafePublicHttpsUrl(normalized)) {
            return false to "Blocked unsafe or non-public URL."
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(normalized))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return if (runCatching { context.startActivity(intent); true }.getOrDefault(false)) {
            true to "Opened $normalized in browser."
        } else {
            false to "No browser found to open URL."
        }
    }

    suspend fun fetchPublicWebPageText(rawUrl: String): Result<WebPageSummaryResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val normalized = if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) {
                    rawUrl.trim()
                } else {
                    "https://${rawUrl.trim()}"
                }
                require(SecurityPolicyValidator.isSafePublicHttpsUrl(normalized)) {
                    "URL blocked by Security Policy."
                }
                val req = Request.Builder()
                    .url(normalized)
                    .header("User-Agent", "NexAgent-Android/1.0")
                    .get()
                    .build()
                webClient.newCall(req).execute().use { resp ->
                    require(resp.isSuccessful) { "HTTP ${resp.code} while fetching page." }
                    val html = resp.body?.string().orEmpty().take(120_000)
                    val title = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                        .find(html)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                    val cleaned = html
                        .replace(Regex("<script[^>]*>.*?</script>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
                        .replace(Regex("<style[^>]*>.*?</style>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
                        .replace(Regex("<[^>]+>"), " ")
                        .replace(Regex("\\s+"), " ")
                        .trim()
                        .take(3500)
                    WebPageSummaryResult(
                        url = normalized,
                        title = title.ifBlank { normalized },
                        extractedText = cleaned
                    )
                }
            }
        }

    fun prepareMessageDraft(recipient: String, messageBody: String): Pair<Boolean, String> {
        val intent = if (recipient.isNotBlank() && recipient.any { it.isDigit() }) {
            Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(recipient)}")).apply {
                putExtra("sms_body", messageBody)
            }
        } else {
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, messageBody)
            }
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return if (runCatching { context.startActivity(intent); true }.getOrDefault(false)) {
            true to "Prepared message draft in your messaging app. Review and tap Send manually."
        } else {
            false to "No messaging app found to prepare draft."
        }
    }

    fun requestPhotoPicker(): Pair<Boolean, String> {
        val sent = _launcherRequests.tryEmit(UiSystemLauncherRequest.OpenPhotoPicker)
        return if (sent) {
            true to "Launched zero-permission Android Photo Picker."
        } else {
            false to "Unable to trigger Photo Picker from background."
        }
    }

    fun requestDocumentPicker(mimeType: String = "application/pdf"): Pair<Boolean, String> {
        val sent = _launcherRequests.tryEmit(UiSystemLauncherRequest.OpenDocumentPicker(mimeType))
        return if (sent) {
            true to "Opened Storage Access Framework picker for $mimeType."
        } else {
            false to "Unable to open document picker."
        }
    }
}
