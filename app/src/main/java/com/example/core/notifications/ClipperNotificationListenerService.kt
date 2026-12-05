package com.example.core.notifications

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Genuine Android NotificationListenerService capturing real device notifications
 * into Clipper's offline searchable Notification Inbox & History store.
 */
class ClipperNotificationListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        NotificationInboxStore.ensureLoaded(applicationContext)
        // Snapshot currently active status bar notifications once connected
        runCatching {
            activeNotifications?.forEach { sbn ->
                captureStatusBarNotification(sbn)
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        if (sbn != null) captureStatusBarNotification(sbn)
    }

    override fun onNotificationRemoved(
        sbn: StatusBarNotification?,
        rankingMap: RankingMap?,
        reason: Int,
    ) {
        super.onNotificationRemoved(sbn, rankingMap, reason)
        if (sbn == null) return
        // User swiped/cleared or timed out without clicking the notification
        if (reason == REASON_CANCEL || reason == REASON_CANCEL_ALL || reason == REASON_TIMEOUT) {
            NotificationInboxStore.markSystemKeyIgnored(applicationContext, sbn.key)
        }
    }

    private fun captureStatusBarNotification(sbn: StatusBarNotification) {
        val notification = sbn.notification ?: return
        // Skip noisy ongoing foreground service/progress bars
        if ((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) return

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val shortText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val bodyText = bigText.ifBlank { shortText }
        if (title.isBlank() && bodyText.isBlank()) return

        val conversationTitle = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim().orEmpty()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()
        val senderName = conversationTitle.ifBlank { title.substringBefore(':').trim().ifBlank { subText } }

        val pkg = sbn.packageName.orEmpty()
        val appLabel = runCatching {
            val ai = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(ai).toString()
        }.getOrDefault(pkg.substringAfterLast('.'))

        val captured = CapturedNotification(
            systemKey = sbn.key.orEmpty(),
            packageName = pkg,
            appLabel = appLabel,
            senderName = senderName.ifBlank { appLabel },
            title = title.ifBlank { appLabel },
            text = bodyText,
            postedAtMs = sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis(),
        )
        NotificationInboxStore.recordIncoming(applicationContext, captured)
    }
}
