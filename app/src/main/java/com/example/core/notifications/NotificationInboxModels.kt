package com.example.core.notifications

import java.util.UUID

enum class NotificationRuleAction(val label: String) {
    AUTO_SAVE("Auto-Save"),
    HIGHLIGHT_PRIORITY("Mark Priority"),
    TAG_ONLY("Apply Tag"),
    MUTE_ARCHIVE("Mute / Archive"),
}

enum class NotificationGroupMode(val label: String) {
    TIMELINE("All Inbox"),
    BY_APP("By App"),
    BY_PERSON("By Person"),
    SAVED("Saved"),
    IGNORED_REMINDERS("Ignored & Reminders"),
}

data class NotificationRule(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val matchApp: String = "",
    val matchSender: String = "",
    val matchKeyword: String = "",
    val action: NotificationRuleAction = NotificationRuleAction.AUTO_SAVE,
    val customTag: String = "Important",
    val enabled: Boolean = true,
)

data class CapturedNotification(
    val id: String = UUID.randomUUID().toString(),
    val systemKey: String = "",
    val packageName: String,
    val appLabel: String,
    val senderName: String,
    val title: String,
    val text: String,
    val postedAtMs: Long = System.currentTimeMillis(),
    val removedAtMs: Long? = null,
    val wasIgnored: Boolean = false,
    val saved: Boolean = false,
    val highPriority: Boolean = false,
    val muted: Boolean = false,
    val reminderAtMs: Long? = null,
    val tags: List<String> = emptyList(),
)

data class NotificationGroup(
    val key: String,
    val title: String,
    val subtitle: String,
    val items: List<CapturedNotification>,
)
