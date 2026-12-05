package com.example.ui.features.notifications

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.notifications.CapturedNotification
import com.example.core.notifications.NotificationGroup
import com.example.core.notifications.NotificationGroupMode
import com.example.core.notifications.NotificationInboxStore
import com.example.core.notifications.NotificationRule
import com.example.core.notifications.NotificationRuleAction
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class NotificationInboxUiState(
    val accessGranted: Boolean = false,
    val searchQuery: String = "",
    val groupMode: NotificationGroupMode = NotificationGroupMode.TIMELINE,
    val groups: List<NotificationGroup> = emptyList(),
    val totalCount: Int = 0,
    val savedCount: Int = 0,
    val ignoredOrReminderCount: Int = 0,
    val rules: List<NotificationRule> = emptyList(),
    val showRulesSheet: Boolean = false,
    val statusMessage: String? = null,
)

class NotificationInboxViewModel(application: Application) : AndroidViewModel(application) {

    private val _query = MutableStateFlow("")
    private val _mode = MutableStateFlow(NotificationGroupMode.TIMELINE)
    private val _showRules = MutableStateFlow(false)
    private val _accessGranted = MutableStateFlow(false)
    private val _status = MutableStateFlow<String?>(null)

    private val _uiState = MutableStateFlow(NotificationInboxUiState())
    val uiState: StateFlow<NotificationInboxUiState> = _uiState.asStateFlow()

    init {
        NotificationInboxStore.ensureLoaded(application)
        refreshAccessStatus()
        viewModelScope.launch {
            combine(
                NotificationInboxStore.notifications,
                NotificationInboxStore.rules,
                _query,
                _mode,
                _accessGranted,
            ) { items, rules, query, mode, granted ->
                val groups = NotificationInboxStore.filterAndGroup(items, query, mode)
                NotificationInboxUiState(
                    accessGranted = granted,
                    searchQuery = query,
                    groupMode = mode,
                    groups = groups,
                    totalCount = items.size,
                    savedCount = items.count { it.saved },
                    ignoredOrReminderCount = items.count { it.wasIgnored || it.reminderAtMs != null },
                    rules = rules,
                    showRulesSheet = _showRules.value,
                    statusMessage = _status.value,
                )
            }.collect { next ->
                _uiState.value = next.copy(showRulesSheet = _showRules.value, statusMessage = _status.value)
            }
        }
    }

    fun refreshAccessStatus() {
        val granted = NotificationInboxStore.isNotificationAccessGranted(getApplication())
        _accessGranted.value = granted
        _uiState.update { it.copy(accessGranted = granted) }
    }

    fun updateSearchQuery(query: String) {
        _query.value = query
    }

    fun selectGroupMode(mode: NotificationGroupMode) {
        _mode.value = mode
    }

    fun toggleRulesPanel(show: Boolean) {
        _showRules.value = show
        _uiState.update { it.copy(showRulesSheet = show) }
    }

    fun toggleSaved(id: String) {
        NotificationInboxStore.toggleSaved(getApplication(), id)
    }

    fun scheduleReminder(id: String, minutesFromNow: Int) {
        val triggerMs = System.currentTimeMillis() + minutesFromNow * 60_000L
        NotificationInboxStore.setReminder(getApplication(), id, triggerMs)
        _status.value = "Reminder set for +${minutesFromNow}m."
        _uiState.update { it.copy(statusMessage = _status.value) }
    }

    fun clearReminder(id: String) {
        NotificationInboxStore.setReminder(getApplication(), id, null)
        _status.value = "Reminder cleared."
        _uiState.update { it.copy(statusMessage = _status.value) }
    }

    fun deleteItem(id: String) {
        NotificationInboxStore.deleteNotification(getApplication(), id)
    }

    fun createRule(
        name: String,
        matchApp: String,
        matchSender: String,
        matchKeyword: String,
        action: NotificationRuleAction,
        customTag: String,
    ) {
        if (matchApp.isBlank() && matchSender.isBlank() && matchKeyword.isBlank()) {
            _status.value = "Add at least one match filter (App, Sender, or Keyword)."
            _uiState.update { it.copy(statusMessage = _status.value) }
            return
        }
        val rule = NotificationRule(
            name = name.trim().ifEmpty { "Rule: ${matchKeyword.ifBlank { matchApp.ifBlank { matchSender } }}" },
            matchApp = matchApp.trim(),
            matchSender = matchSender.trim(),
            matchKeyword = matchKeyword.trim(),
            action = action,
            customTag = customTag.trim().ifEmpty { action.label },
        )
        NotificationInboxStore.addRule(getApplication(), rule)
        _status.value = "Rule \"${rule.name}\" active and applied."
        _uiState.update { it.copy(statusMessage = _status.value) }
    }

    fun toggleRule(ruleId: String) {
        NotificationInboxStore.toggleRuleEnabled(getApplication(), ruleId)
    }

    fun deleteRule(ruleId: String) {
        NotificationInboxStore.deleteRule(getApplication(), ruleId)
    }

    fun logManualReminderAlert(title: String, sender: String, text: String) {
        if (title.isBlank() && text.isBlank()) return
        val item = CapturedNotification(
            packageName = getApplication<Application>().packageName,
            appLabel = "Manual Follow-Up",
            senderName = sender.trim().ifBlank { "Self" },
            title = title.trim().ifBlank { "Alert Follow-Up" },
            text = text.trim(),
            wasIgnored = true,
            saved = true,
        )
        NotificationInboxStore.recordIncoming(getApplication(), item)
    }
}
