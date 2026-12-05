package com.example.core.notifications

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * Thread-safe local store, rule matcher, search engine, and grouping processor
 * for Clipper's Intelligent Notification Inbox.
 */
object NotificationInboxStore {

    private val lock = Any()
    private val _notifications = MutableStateFlow<List<CapturedNotification>>(emptyList())
    val notifications: StateFlow<List<CapturedNotification>> = _notifications.asStateFlow()

    private val _rules = MutableStateFlow<List<NotificationRule>>(emptyList())
    val rules: StateFlow<List<NotificationRule>> = _rules.asStateFlow()

    @Volatile
    private var initialized = false

    fun ensureLoaded(context: Context) {
        if (initialized) return
        synchronized(lock) {
            if (initialized) return
            _notifications.value = loadNotificationsFromDisk(context)
            _rules.value = loadRulesFromDisk(context)
            initialized = true
        }
    }

    fun isNotificationAccessGranted(context: Context): Boolean {
        val enabledListeners = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners",
        ) ?: return false
        val expected = ComponentName(context, ClipperNotificationListenerService::class.java)
        return enabledListeners.split(':').any { raw ->
            val cn = ComponentName.unflattenFromString(raw.trim())
            cn != null && cn.packageName == expected.packageName && cn.className == expected.className
        }
    }

    /**
     * Pure deterministic rule application engine (tested directly in JVM unit tests).
     */
    fun applyRules(
        incoming: CapturedNotification,
        rules: List<NotificationRule>,
    ): CapturedNotification {
        var result = incoming
        val appHaystack = "${incoming.appLabel} ${incoming.packageName}".lowercase(Locale.US)
        val senderHaystack = "${incoming.senderName} ${incoming.title}".lowercase(Locale.US)
        val contentHaystack = "${incoming.title} ${incoming.text} ${incoming.senderName}".lowercase(Locale.US)
        val appliedTags = result.tags.toMutableSet()

        rules.filter { it.enabled }.forEach { rule ->
            val appOk = rule.matchApp.isBlank() || appHaystack.contains(rule.matchApp.trim().lowercase(Locale.US))
            val senderOk = rule.matchSender.isBlank() || senderHaystack.contains(rule.matchSender.trim().lowercase(Locale.US))
            val keywordOk = rule.matchKeyword.isBlank() || contentHaystack.contains(rule.matchKeyword.trim().lowercase(Locale.US))
            val hasAnyCondition = rule.matchApp.isNotBlank() || rule.matchSender.isNotBlank() || rule.matchKeyword.isNotBlank()

            if (hasAnyCondition && appOk && senderOk && keywordOk) {
                if (rule.customTag.isNotBlank()) appliedTags += rule.customTag.trim()
                when (rule.action) {
                    NotificationRuleAction.AUTO_SAVE -> result = result.copy(saved = true)
                    NotificationRuleAction.HIGHLIGHT_PRIORITY -> result = result.copy(highPriority = true)
                    NotificationRuleAction.MUTE_ARCHIVE -> result = result.copy(muted = true)
                    NotificationRuleAction.TAG_ONLY -> Unit
                }
            }
        }
        return result.copy(tags = appliedTags.toList())
    }

    fun recordIncoming(context: Context, raw: CapturedNotification) {
        ensureLoaded(context)
        synchronized(lock) {
            val processed = applyRules(raw, _rules.value)
            // Deduplicate rapid re-posts of identical content within 5 seconds
            val existing = _notifications.value
            val isDuplicate = existing.firstOrNull()?.let { latest ->
                latest.packageName == processed.packageName &&
                    latest.title == processed.title &&
                    latest.text == processed.text &&
                    kotlin.math.abs(latest.postedAtMs - processed.postedAtMs) < 5_000L
            } == true
            if (isDuplicate) return
            val updated = (listOf(processed) + existing).take(500)
            _notifications.value = updated
            saveNotificationsToDisk(context, updated)
        }
    }

    fun markSystemKeyIgnored(context: Context, systemKey: String) {
        ensureLoaded(context)
        synchronized(lock) {
            var changed = false
            val updated = _notifications.value.map { item ->
                if (item.systemKey == systemKey && item.removedAtMs == null) {
                    changed = true
                    item.copy(removedAtMs = System.currentTimeMillis(), wasIgnored = true)
                } else item
            }
            if (changed) {
                _notifications.value = updated
                saveNotificationsToDisk(context, updated)
            }
        }
    }

    fun toggleSaved(context: Context, id: String) {
        ensureLoaded(context)
        synchronized(lock) {
            val updated = _notifications.value.map {
                if (it.id == id) it.copy(saved = !it.saved) else it
            }
            _notifications.value = updated
            saveNotificationsToDisk(context, updated)
        }
    }

    fun setReminder(context: Context, id: String, triggerAtMs: Long?) {
        ensureLoaded(context)
        synchronized(lock) {
            val updated = _notifications.value.map {
                if (it.id == id) it.copy(reminderAtMs = triggerAtMs, wasIgnored = if (triggerAtMs == null) false else it.wasIgnored)
                else it
            }
            _notifications.value = updated
            saveNotificationsToDisk(context, updated)
        }
    }

    fun deleteNotification(context: Context, id: String) {
        ensureLoaded(context)
        synchronized(lock) {
            val updated = _notifications.value.filterNot { it.id == id }
            _notifications.value = updated
            saveNotificationsToDisk(context, updated)
        }
    }

    fun addRule(context: Context, rule: NotificationRule) {
        ensureLoaded(context)
        synchronized(lock) {
            val updatedRules = listOf(rule) + _rules.value
            _rules.value = updatedRules
            saveRulesToDisk(context, updatedRules)
            // Retroactively apply new rule to existing inbox items
            val reprocessed = _notifications.value.map { applyRules(it, listOf(rule)) }
            _notifications.value = reprocessed
            saveNotificationsToDisk(context, reprocessed)
        }
    }

    fun toggleRuleEnabled(context: Context, ruleId: String) {
        ensureLoaded(context)
        synchronized(lock) {
            val updated = _rules.value.map {
                if (it.id == ruleId) it.copy(enabled = !it.enabled) else it
            }
            _rules.value = updated
            saveRulesToDisk(context, updated)
        }
    }

    fun deleteRule(context: Context, ruleId: String) {
        ensureLoaded(context)
        synchronized(lock) {
            val updated = _rules.value.filterNot { it.id == ruleId }
            _rules.value = updated
            saveRulesToDisk(context, updated)
        }
    }

    /**
     * Pure deterministic search & grouping function for UI and tests.
     */
    fun filterAndGroup(
        items: List<CapturedNotification>,
        query: String,
        mode: NotificationGroupMode,
        nowMs: Long = System.currentTimeMillis(),
    ): List<NotificationGroup> {
        val q = query.trim().lowercase(Locale.US)
        val searched = if (q.isEmpty()) {
            items
        } else {
            items.filter { n ->
                n.title.lowercase(Locale.US).contains(q) ||
                    n.text.lowercase(Locale.US).contains(q) ||
                    n.appLabel.lowercase(Locale.US).contains(q) ||
                    n.senderName.lowercase(Locale.US).contains(q) ||
                    n.tags.any { it.lowercase(Locale.US).contains(q) }
            }
        }

        val modeFiltered = when (mode) {
            NotificationGroupMode.TIMELINE -> searched.filterNot { it.muted }
            NotificationGroupMode.BY_APP -> searched.filterNot { it.muted }
            NotificationGroupMode.BY_PERSON -> searched.filterNot { it.muted }
            NotificationGroupMode.SAVED -> searched.filter { it.saved }
            NotificationGroupMode.IGNORED_REMINDERS -> searched.filter { it.wasIgnored || it.reminderAtMs != null }
        }.sortedByDescending { it.postedAtMs }

        return when (mode) {
            NotificationGroupMode.BY_APP -> {
                modeFiltered.groupBy { it.appLabel.ifBlank { it.packageName } }
                    .entries
                    .sortedByDescending { it.value.firstOrNull()?.postedAtMs ?: 0L }
                    .map { (app, list) ->
                        NotificationGroup(
                            key = "app:$app",
                            title = app,
                            subtitle = "${list.size} notification(s)",
                            items = list,
                        )
                    }
            }

            NotificationGroupMode.BY_PERSON -> {
                modeFiltered.groupBy { it.senderName.ifBlank { it.title.ifBlank { it.appLabel } } }
                    .entries
                    .sortedByDescending { it.value.firstOrNull()?.postedAtMs ?: 0L }
                    .map { (person, list) ->
                        NotificationGroup(
                            key = "person:$person",
                            title = person,
                            subtitle = "${list.size} alert(s) across ${list.map { it.appLabel }.distinct().size} app(s)",
                            items = list,
                        )
                    }
            }

            NotificationGroupMode.IGNORED_REMINDERS -> {
                val due = modeFiltered.filter { it.reminderAtMs != null && it.reminderAtMs <= nowMs }
                val scheduled = modeFiltered.filter { it.reminderAtMs != null && it.reminderAtMs > nowMs }
                val ignored = modeFiltered.filter { it.reminderAtMs == null && it.wasIgnored }
                buildList {
                    if (due.isNotEmpty()) add(NotificationGroup("due", "Due Reminders", "${due.size} ready for follow-up", due))
                    if (scheduled.isNotEmpty()) add(NotificationGroup("sched", "Scheduled Reminders", "${scheduled.size} upcoming", scheduled))
                    if (ignored.isNotEmpty()) add(NotificationGroup("ign", "Dismissed / Ignored Alerts", "${ignored.size} alerts you cleared", ignored))
                }
            }

            NotificationGroupMode.TIMELINE,
            NotificationGroupMode.SAVED -> {
                if (modeFiltered.isEmpty()) emptyList()
                else listOf(
                    NotificationGroup(
                        key = mode.name,
                        title = if (mode == NotificationGroupMode.SAVED) "Saved Important Alerts" else "Recent Activity",
                        subtitle = "${modeFiltered.size} notification(s)",
                        items = modeFiltered,
                    ),
                )
            }
        }
    }

    private fun ensureDir(context: Context): File =
        File(context.filesDir, "notification_inbox").apply { if (!exists()) mkdirs() }

    private fun loadNotificationsFromDisk(context: Context): List<CapturedNotification> {
        val file = File(ensureDir(context), "history.json")
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val tagArr = o.optJSONArray("tags")
                    val tags = buildList {
                        if (tagArr != null) {
                            for (t in 0 until tagArr.length()) add(tagArr.getString(t))
                        }
                    }
                    add(
                        CapturedNotification(
                            id = o.optString("id"),
                            systemKey = o.optString("systemKey"),
                            packageName = o.optString("packageName"),
                            appLabel = o.optString("appLabel"),
                            senderName = o.optString("senderName"),
                            title = o.optString("title"),
                            text = o.optString("text"),
                            postedAtMs = o.optLong("postedAtMs"),
                            removedAtMs = if (o.has("removedAtMs") && !o.isNull("removedAtMs")) o.getLong("removedAtMs") else null,
                            wasIgnored = o.optBoolean("wasIgnored", false),
                            saved = o.optBoolean("saved", false),
                            highPriority = o.optBoolean("highPriority", false),
                            muted = o.optBoolean("muted", false),
                            reminderAtMs = if (o.has("reminderAtMs") && !o.isNull("reminderAtMs")) o.getLong("reminderAtMs") else null,
                            tags = tags,
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveNotificationsToDisk(context: Context, list: List<CapturedNotification>) {
        val arr = JSONArray()
        list.forEach { n ->
            arr.put(
                JSONObject().apply {
                    put("id", n.id)
                    put("systemKey", n.systemKey)
                    put("packageName", n.packageName)
                    put("appLabel", n.appLabel)
                    put("senderName", n.senderName)
                    put("title", n.title)
                    put("text", n.text)
                    put("postedAtMs", n.postedAtMs)
                    put("removedAtMs", n.removedAtMs)
                    put("wasIgnored", n.wasIgnored)
                    put("saved", n.saved)
                    put("highPriority", n.highPriority)
                    put("muted", n.muted)
                    put("reminderAtMs", n.reminderAtMs)
                    put("tags", JSONArray(n.tags))
                },
            )
        }
        File(ensureDir(context), "history.json").writeText(arr.toString(), Charsets.UTF_8)
    }

    private fun loadRulesFromDisk(context: Context): List<NotificationRule> {
        val file = File(ensureDir(context), "rules.json")
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val action = runCatching { NotificationRuleAction.valueOf(o.optString("action")) }
                        .getOrDefault(NotificationRuleAction.AUTO_SAVE)
                    add(
                        NotificationRule(
                            id = o.optString("id"),
                            name = o.optString("name"),
                            matchApp = o.optString("matchApp"),
                            matchSender = o.optString("matchSender"),
                            matchKeyword = o.optString("matchKeyword"),
                            action = action,
                            customTag = o.optString("customTag"),
                            enabled = o.optBoolean("enabled", true),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveRulesToDisk(context: Context, rules: List<NotificationRule>) {
        val arr = JSONArray()
        rules.forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("name", r.name)
                    put("matchApp", r.matchApp)
                    put("matchSender", r.matchSender)
                    put("matchKeyword", r.matchKeyword)
                    put("action", r.action.name)
                    put("customTag", r.customTag)
                    put("enabled", r.enabled)
                },
            )
        }
        File(ensureDir(context), "rules.json").writeText(arr.toString(), Charsets.UTF_8)
    }
}
