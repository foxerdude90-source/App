package com.example.ui.features.notifications

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Rule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.notifications.CapturedNotification
import com.example.core.notifications.NotificationGroupMode
import com.example.core.notifications.NotificationRuleAction
import com.example.ui.theme.ClipperIndigo
import com.example.ui.theme.ClipperIndigoSoft
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkObsidian
import com.example.ui.theme.InkSlate
import com.example.ui.theme.ClipperAmber
import com.example.ui.theme.ClipperEmerald
import com.example.ui.theme.ClipperRose
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSnow
import com.example.ui.theme.StudioWhite
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun NotificationInboxScreen(
    viewModel: NotificationInboxViewModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val timeFormatter = remember { SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()) }

    LaunchedEffect(Unit) {
        viewModel.refreshAccessStatus()
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(StudioSnow)
            .testTag("notification_inbox_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Notification Listener Permission & Status Card
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = StudioWhite,
                border = BorderStroke(1.dp, if (state.accessGranted) ClipperEmerald.copy(alpha = 0.4f) else StudioBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(
                            imageVector = Icons.Filled.NotificationsActive,
                            contentDescription = null,
                            tint = if (state.accessGranted) ClipperEmerald else ClipperIndigo,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (state.accessGranted) "Live Notification Capture Active" else "Enable Notification Access",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = InkObsidian,
                            )
                            Text(
                                text = "${state.totalCount} indexed · ${state.savedCount} saved · ${state.ignoredOrReminderCount} ignored/reminders",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSlate,
                            )
                        }
                        IconButton(onClick = viewModel::refreshAccessStatus) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Refresh status", tint = ClipperIndigo)
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!state.accessGranted) {
                            Button(
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                        )
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("notification_grant_access_button"),
                            ) {
                                Text("Open Notification Settings")
                            }
                        }
                        OutlinedButton(
                            onClick = { viewModel.toggleRulesPanel(!state.showRulesSheet) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("notification_rules_toggle_button"),
                        ) {
                            Icon(Icons.Filled.Rule, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (state.showRulesSheet) "Hide Rules (${state.rules.size})" else "Rules (${state.rules.size})")
                        }
                    }
                }
            }
        }

        state.statusMessage?.let { msg ->
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ClipperIndigoSoft,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = ClipperIndigo,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }
        }

        // Custom Rules Builder (Collapsible inline panel)
        if (state.showRulesSheet) {
            item {
                NotificationRulesEditorCard(
                    rules = state.rules,
                    onCreateRule = viewModel::createRule,
                    onToggleRule = viewModel::toggleRule,
                    onDeleteRule = viewModel::deleteRule,
                )
            }
        }

        // Search input
        item {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = viewModel::updateSearchQuery,
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = "Search notifications") },
                placeholder = { Text("Search old notifications by person, app, or text...") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("notification_search_input"),
            )
        }

        // Grouping Mode Chips
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NotificationGroupMode.entries.forEach { mode ->
                    FilterChip(
                        selected = state.groupMode == mode,
                        onClick = { viewModel.selectGroupMode(mode) },
                        label = { Text(mode.label) },
                        modifier = Modifier.testTag("notification_mode_${mode.name.lowercase()}"),
                    )
                }
            }
        }

        if (state.groups.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = StudioWhite,
                    border = BorderStroke(1.dp, StudioBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "No notifications captured yet",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = InkObsidian,
                        )
                        Text(
                            text = "Grant Notification Access above so Clipper automatically archives incoming alerts locally, groups them by person or app, applies your custom rules, and tracks ignored alerts.",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSlate,
                        )
                    }
                }
            }
        } else {
            state.groups.forEach { group ->
                item(key = "header_${group.key}") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = group.title,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = InkObsidian,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = group.subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = InkMuted,
                        )
                    }
                }
                items(group.items, key = { it.id }) { notif ->
                    NotificationItemCard(
                        item = notif,
                        formattedTime = timeFormatter.format(Date(notif.postedAtMs)),
                        formattedReminder = notif.reminderAtMs?.let { timeFormatter.format(Date(it)) },
                        onToggleSave = { viewModel.toggleSaved(notif.id) },
                        onRemind15m = { viewModel.scheduleReminder(notif.id, 15) },
                        onRemind1h = { viewModel.scheduleReminder(notif.id, 60) },
                        onClearReminder = { viewModel.clearReminder(notif.id) },
                        onDelete = { viewModel.deleteItem(notif.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun NotificationRulesEditorCard(
    rules: List<com.example.core.notifications.NotificationRule>,
    onCreateRule: (String, String, String, String, NotificationRuleAction, String) -> Unit,
    onToggleRule: (String) -> Unit,
    onDeleteRule: (String) -> Unit,
) {
    var ruleName by remember { mutableStateOf("") }
    var matchApp by remember { mutableStateOf("") }
    var matchSender by remember { mutableStateOf("") }
    var matchKeyword by remember { mutableStateOf("") }
    var customTag by remember { mutableStateOf("VIP") }
    var selectedAction by remember { mutableStateOf(NotificationRuleAction.AUTO_SAVE) }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = StudioWhite,
        border = BorderStroke(1.dp, ClipperIndigo.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Custom Notification Rules",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = InkObsidian,
            )
            OutlinedTextField(
                value = ruleName,
                onValueChange = { ruleName = it },
                label = { Text("Rule name (e.g., Bank OTPs & Alerts)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = matchApp,
                    onValueChange = { matchApp = it },
                    label = { Text("App contains") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = matchSender,
                    onValueChange = { matchSender = it },
                    label = { Text("Person / Sender") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = matchKeyword,
                    onValueChange = { matchKeyword = it },
                    label = { Text("Keyword contains") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = customTag,
                    onValueChange = { customTag = it },
                    label = { Text("Tag") },
                    singleLine = true,
                    modifier = Modifier.weight(0.7f),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                NotificationRuleAction.entries.forEach { act ->
                    FilterChip(
                        selected = selectedAction == act,
                        onClick = { selectedAction = act },
                        label = { Text(act.label) },
                    )
                }
            }
            Button(
                onClick = {
                    onCreateRule(ruleName, matchApp, matchSender, matchKeyword, selectedAction, customTag)
                    ruleName = ""
                    matchApp = ""
                    matchSender = ""
                    matchKeyword = ""
                },
                colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Add Notification Rule")
            }

            rules.forEach { rule ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = StudioSnow,
                    border = BorderStroke(1.dp, StudioBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(rule.name, style = MaterialTheme.typography.labelLarge, color = InkObsidian)
                            Text(
                                "${rule.action.label} • #${rule.customTag}",
                                style = MaterialTheme.typography.labelSmall,
                                color = ClipperIndigo,
                            )
                        }
                        Switch(checked = rule.enabled, onCheckedChange = { onToggleRule(rule.id) })
                        IconButton(onClick = { onDeleteRule(rule.id) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete rule", tint = ClipperRose)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NotificationItemCard(
    item: CapturedNotification,
    formattedTime: String,
    formattedReminder: String?,
    onToggleSave: () -> Unit,
    onRemind15m: () -> Unit,
    onRemind1h: () -> Unit,
    onClearReminder: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = StudioWhite,
        border = BorderStroke(
            width = 1.dp,
            color = if (item.highPriority) ClipperAmber else StudioBorder,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${item.appLabel}  •  ${item.senderName}",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = ClipperIndigo,
                    )
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = InkObsidian,
                    )
                }
                IconButton(onClick = onToggleSave) {
                    Icon(
                        imageVector = if (item.saved) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                        contentDescription = "Save notification",
                        tint = if (item.saved) ClipperIndigo else InkMuted,
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = ClipperRose)
                }
            }

            if (item.text.isNotBlank()) {
                Text(text = item.text, style = MaterialTheme.typography.bodySmall, color = InkSlate)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = buildString {
                        append(formattedTime)
                        if (item.wasIgnored) append("  •  Ignored")
                        if (item.tags.isNotEmpty()) append("  •  ${item.tags.joinToString(" ") { "#$it" }}")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (item.wasIgnored) ClipperAmber else InkMuted,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (formattedReminder != null) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color(0xFFFEF3C7),
                    ) {
                        Text(
                            text = "Remind: $formattedReminder",
                            style = MaterialTheme.typography.labelSmall,
                            color = InkObsidian,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                    OutlinedButton(onClick = onClearReminder, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                        Text("Done", style = MaterialTheme.typography.labelSmall)
                    }
                } else {
                    OutlinedButton(onClick = onRemind15m, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                        Icon(Icons.Filled.Alarm, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Remind 15m", style = MaterialTheme.typography.labelSmall)
                    }
                    OutlinedButton(onClick = onRemind1h, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                        Text("Remind 1h", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}
