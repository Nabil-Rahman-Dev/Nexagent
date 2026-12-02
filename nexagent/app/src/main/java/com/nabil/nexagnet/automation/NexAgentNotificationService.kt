package com.nabil.nexagnet.automation

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.nabil.nexagnet.security.SecurityPolicyValidator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AgentNotificationItem(
    val key: String,
    val packageName: String,
    val appName: String,
    val title: String,
    val text: String,
    val postTime: Long
)

object NotificationBridge {
    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _recentNotifications = MutableStateFlow<List<AgentNotificationItem>>(emptyList())
    val recentNotifications: StateFlow<List<AgentNotificationItem>> = _recentNotifications.asStateFlow()

    fun setConnected(connected: Boolean) {
        _isConnected.value = connected
    }

    fun updateList(items: List<AgentNotificationItem>) {
        _recentNotifications.value = items
    }
}

class NexAgentNotificationService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        NotificationBridge.setConnected(true)
        refreshActiveNotifications()
    }

    override fun onListenerDisconnected() {
        NotificationBridge.setConnected(false)
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        refreshActiveNotifications()
        if (sbn != null) {
            runCatching {
                (application as? com.nabil.nexagnet.NexAgentApp)?.container?.autoReplyEngine?.onNotification(sbn)
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        refreshActiveNotifications()
    }

    private fun refreshActiveNotifications() {
        val active = runCatching { activeNotifications }.getOrNull() ?: return
        val pm = applicationContext.packageManager
        val items = active
            .filter { it.packageName != packageName }
            .sortedByDescending { it.postTime }
            .take(25)
            .map { sbn ->
                val extras = sbn.notification.extras
                val rawTitle = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
                val rawText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
                val appLabel = runCatching {
                    val ai = pm.getApplicationInfo(sbn.packageName, 0)
                    pm.getApplicationLabel(ai).toString()
                }.getOrDefault(sbn.packageName)

                AgentNotificationItem(
                    key = sbn.key,
                    packageName = sbn.packageName,
                    appName = appLabel,
                    title = SecurityPolicyValidator.redactSensitiveText(rawTitle),
                    text = SecurityPolicyValidator.redactSensitiveText(rawText),
                    postTime = sbn.postTime
                )
            }
        NotificationBridge.updateList(items)
    }
}
