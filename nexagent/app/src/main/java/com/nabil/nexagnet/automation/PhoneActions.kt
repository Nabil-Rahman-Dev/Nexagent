package com.nabil.nexagnet.automation

import android.Manifest
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.Settings
import android.telephony.SmsManager
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/** Stateless Android actions used by the extended skill set. Every function reports (ok, message). */
object PhoneActions {

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    fun has(ctx: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(ctx, permission) == PackageManager.PERMISSION_GRANTED

    private fun start(ctx: Context, intent: Intent): Boolean =
        runCatching { ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }.getOrDefault(false)

    /** Opens the transparent permission prompt (works from the background because the overlay permission is held). */
    fun requestRuntimePermissions(ctx: Context, vararg permissions: String) {
        val i = Intent(ctx, PermissionRequestActivity::class.java)
            .putExtra(PermissionRequestActivity.EXTRA_PERMISSIONS, arrayOf(*permissions))
        start(ctx, i)
    }

    // ------------------------------------------------------------ contacts

    /** Returns (displayName, number) for the best contact match or null. Needs READ_CONTACTS. */
    fun findContact(ctx: Context, query: String): Pair<String, String>? {
        if (!has(ctx, Manifest.permission.READ_CONTACTS)) return null
        val q = query.trim()
        if (q.isEmpty()) return null
        val cols = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        val rows = mutableListOf<Pair<String, String>>()
        runCatching {
            ctx.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                cols,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
                arrayOf("%$q%"),
                null
            )?.use { c ->
                while (c.moveToNext() && rows.size < 20) rows.add(c.getString(0) to c.getString(1))
            }
        }
        return rows.firstOrNull { it.first.equals(q, true) }
            ?: rows.minByOrNull { it.first.length }
    }

    fun looksLikeNumber(s: String): Boolean = s.count { it.isDigit() } >= 5 && s.all { it.isDigit() || it in "+-() " }

    // ------------------------------------------------------------ calls & sms

    fun call(ctx: Context, number: String): Pair<Boolean, String> {
        val uri = Uri.parse("tel:${Uri.encode(number)}")
        return if (has(ctx, Manifest.permission.CALL_PHONE)) {
            if (start(ctx, Intent(Intent.ACTION_CALL, uri))) true to "Calling $number." else false to "Could not start the call."
        } else {
            val ok = start(ctx, Intent(Intent.ACTION_DIAL, uri))
            if (ok) true to "Opened dialer for $number (grant Phone permission to place calls directly)."
            else false to "No dialer available."
        }
    }

    fun sendSms(ctx: Context, number: String, text: String): Pair<Boolean, String> {
        if (!has(ctx, Manifest.permission.SEND_SMS)) {
            requestRuntimePermissions(ctx, Manifest.permission.SEND_SMS)
            val draft = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(number)}")).putExtra("sms_body", text)
            val ok = start(ctx, draft)
            return if (ok) true to "SMS permission missing, so I opened a draft to $number instead. Tap send." else false to "SMS is not available."
        }
        return runCatching {
            val sms = if (android.os.Build.VERSION.SDK_INT >= 31) {
                ctx.getSystemService(SmsManager::class.java)
            } else {
                @Suppress("DEPRECATION") SmsManager.getDefault()
            }
            val parts = sms.divideMessage(text)
            sms.sendMultipartTextMessage(number, null, parts, null, null)
            true to "SMS sent to $number."
        }.getOrElse { false to "SMS failed: ${it.localizedMessage}" }
    }

    // ------------------------------------------------------------ alarms, timers, calendar

    fun setAlarm(ctx: Context, hour: Int, minute: Int, label: String): Pair<Boolean, String> {
        val i = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, hour.coerceIn(0, 23))
            .putExtra(AlarmClock.EXTRA_MINUTES, minute.coerceIn(0, 59))
            .putExtra(AlarmClock.EXTRA_MESSAGE, label)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        return if (start(ctx, i)) true to "Alarm set for %02d:%02d.".format(hour, minute) else false to "No clock app to set the alarm."
    }

    fun setTimer(ctx: Context, seconds: Int, label: String): Pair<Boolean, String> {
        val i = Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, seconds.coerceIn(1, 86_400))
            .putExtra(AlarmClock.EXTRA_MESSAGE, label)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        return if (start(ctx, i)) true to "Timer set for $seconds seconds." else false to "No clock app to set the timer."
    }

    fun addCalendarEvent(ctx: Context, title: String, startIso: String, durationMin: Int): Pair<Boolean, String> {
        val start = runCatching {
            LocalDateTime.parse(startIso.trim()).atZone(ZoneId.systemDefault())
        }.recoverCatching {
            ZonedDateTime.parse(startIso.trim())
        }.getOrNull() ?: return false to "Could not understand the date/time '$startIso' (use yyyy-MM-ddTHH:mm)."
        val begin = start.toInstant().toEpochMilli()
        val i = Intent(Intent.ACTION_INSERT)
            .setData(CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, title)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, begin + durationMin.coerceAtLeast(5) * 60_000L)
        return if (start(ctx, i)) true to "Opened calendar to save '$title'. Tap Save to confirm." else false to "No calendar app found."
    }

    // ------------------------------------------------------------ media, ringer, settings

    fun mediaControl(ctx: Context, action: String): Pair<Boolean, String> {
        val code = when (action.lowercase()) {
            "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
            "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "toggle", "play_pause" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous", "prev" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "stop" -> KeyEvent.KEYCODE_MEDIA_STOP
            else -> return false to "Unknown media action '$action'."
        }
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false to "AudioManager unavailable."
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        return true to "Media: $action."
    }

    fun setRingerMode(ctx: Context, mode: String): Pair<Boolean, String> {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false to "AudioManager unavailable."
        val target = when (mode.lowercase()) {
            "normal", "loud" -> AudioManager.RINGER_MODE_NORMAL
            "vibrate" -> AudioManager.RINGER_MODE_VIBRATE
            "silent" -> AudioManager.RINGER_MODE_SILENT
            else -> return false to "Unknown ringer mode '$mode'."
        }
        return runCatching {
            am.ringerMode = target
            true to "Ringer mode set to $mode."
        }.getOrElse {
            false to "Android blocked changing to '$mode' (silent needs Do Not Disturb access). Try 'vibrate'."
        }
    }

    fun openSettingsPage(ctx: Context, page: String): Pair<Boolean, String> {
        val action = when (page.lowercase()) {
            "wifi" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "display", "brightness" -> Settings.ACTION_DISPLAY_SETTINGS
            "sound", "volume" -> Settings.ACTION_SOUND_SETTINGS
            "battery" -> Intent.ACTION_POWER_USAGE_SUMMARY
            "apps" -> Settings.ACTION_APPLICATION_SETTINGS
            "location" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            "storage" -> Settings.ACTION_INTERNAL_STORAGE_SETTINGS
            "airplane" -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
            "data", "mobile_data" -> Settings.ACTION_DATA_ROAMING_SETTINGS
            "nfc" -> Settings.ACTION_NFC_SETTINGS
            "accessibility" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            "date", "time" -> Settings.ACTION_DATE_SETTINGS
            "language" -> Settings.ACTION_LOCALE_SETTINGS
            "notifications" -> Settings.ACTION_APP_NOTIFICATION_SETTINGS
            "security" -> Settings.ACTION_SECURITY_SETTINGS
            "hotspot" -> "android.settings.TETHER_SETTINGS"
            "internet_panel" -> if (android.os.Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_INTERNET_CONNECTIVITY else Settings.ACTION_WIRELESS_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        val intent = Intent(action)
        if (action == Settings.ACTION_APP_NOTIFICATION_SETTINGS) {
            intent.putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
        }
        return if (start(ctx, intent)) true to "Opened $page settings." else false to "Could not open $page settings."
    }

    // ------------------------------------------------------------ web & maps & youtube

    fun playOnYoutube(ctx: Context, query: String): Pair<Boolean, String> {
        val i = Intent(Intent.ACTION_SEARCH).setPackage("com.google.android.youtube")
            .putExtra(SearchManager.QUERY, query)
        if (start(ctx, i)) return true to "Searching YouTube for \"$query\"."
        val web = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://www.youtube.com/results?search_query=${URLEncoder.encode(query, "UTF-8")}")
        )
        return if (start(ctx, web)) true to "Opened YouTube search for \"$query\"." else false to "No app can open YouTube."
    }

    fun navigateTo(ctx: Context, destination: String): Pair<Boolean, String> {
        val gmm = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=${Uri.encode(destination)}"))
            .setPackage("com.google.android.apps.maps")
        if (start(ctx, gmm)) return true to "Navigating to $destination."
        val geo = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${Uri.encode(destination)}"))
        return if (start(ctx, geo)) true to "Showing $destination on the map." else false to "No maps app found."
    }

    /** Best-effort web lookup through DuckDuckGo's HTML endpoint (no API key). */
    fun webLookup(query: String): Pair<Boolean, String> {
        return runCatching {
            val url = "https://html.duckduckgo.com/html/?q=${URLEncoder.encode(query, "UTF-8")}"
            val req = Request.Builder().url(url)
                .header("User-Agent", "Mozilla/5.0 (Android) NexAgent/1.0").build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return false to "Search service returned HTTP ${resp.code}."
                val html = resp.body?.string().orEmpty()
                val titles = Regex("""class="result__a"[^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL)
                    .findAll(html).map { clean(it.groupValues[1]) }.toList()
                val snippets = Regex("""class="result__snippet"[^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL)
                    .findAll(html).map { clean(it.groupValues[1]) }.toList()
                if (titles.isEmpty()) return false to "No results found."
                val lines = titles.take(5).mapIndexed { idx, t -> "${idx + 1}. $t — ${snippets.getOrNull(idx).orEmpty()}" }
                true to lines.joinToString("\n")
            }
        }.getOrElse { false to "Web lookup failed: ${it.localizedMessage}" }
    }

    private fun clean(s: String): String = s.replace(Regex("<[^>]+>"), "")
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#x27;", "'").replace("&lt;", "<").replace("&gt;", ">")
        .replace(Regex("\\s+"), " ").trim()

    // ------------------------------------------------------------ status

    fun deviceStatus(ctx: Context): String {
        val b = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = b?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = b?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val status = b?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val caps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        val net = when {
            caps == null -> "offline"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile data"
            else -> "connected"
        }
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val vol = am?.let { "${it.getStreamVolume(AudioManager.STREAM_MUSIC)}/${it.getStreamMaxVolume(AudioManager.STREAM_MUSIC)}" } ?: "?"
        return "Battery ${if (level >= 0) level * 100 / scale else -1}%${if (charging) " (charging)" else ""}; network: $net; " +
            "media volume $vol; time ${ZonedDateTime.now()}"
    }
}
