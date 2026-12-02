package com.kai.harness.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kai.harness.automation.ActionSpec
import com.kai.harness.automation.displayTitle
import com.kai.harness.automation.triggerLabel
import com.kai.harness.data.AutomationEntity
import com.kai.harness.i18n.LocalLang

@Composable
fun AutomationsScreen(viewModel: HarnessViewModel) {
    val lang = LocalLang.current
    val automations by viewModel.automations.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<AutomationEntity?>(null) }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(16.dp)) {
            Text(
                lang["automations.title"],
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                lang.f("automations.count", automations.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (settings.killSwitch) {
            Text(
                lang["automations.killSwitchWarning"],
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        if (automations.isEmpty()) {
            Column(Modifier.padding(24.dp)) {
                Text(lang["automations.empty.title"], style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    lang["automations.empty.subtitle"],
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(automations, key = { it.id }) { entity ->
                    AutomationCard(
                        entity = entity,
                        onToggle = { viewModel.toggleAutomation(entity) },
                        onRun = { viewModel.runAutomation(entity) },
                        onEdit = { editing = entity }
                    )
                }
            }
        }
    }

    editing?.let { entity ->
        AutomationEditDialog(
            entity = entity,
            onDismiss = { editing = null },
            onSave = { updated ->
                viewModel.saveAutomation(updated)
                editing = null
            },
            onDelete = {
                viewModel.deleteAutomation(entity)
                editing = null
            }
        )
    }
}

@Composable
private fun AutomationCard(
    entity: AutomationEntity,
    onToggle: () -> Unit,
    onRun: () -> Unit,
    onEdit: () -> Unit
) {
    val lang = LocalLang.current
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        entity.displayTitle(lang),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        entity.triggerLabel(lang),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Switch(checked = entity.enabled, onCheckedChange = { onToggle() })
            }
            Spacer(Modifier.height(6.dp))
            ActionSpec.fromJsonList(entity.actionJson).take(3).forEach { action ->
                Text(
                    "• ${action.describe(lang)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    lang.f("automations.lastRun", TimeFmt.at(entity.lastRunAt, lang)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onRun) { Text(lang["common.runNow"]) }
                TextButton(onClick = onEdit) { Text(lang["common.edit"]) }
            }
        }
    }
}

@Composable
private fun AutomationEditDialog(
    entity: AutomationEntity,
    onDismiss: () -> Unit,
    onSave: (AutomationEntity) -> Unit,
    onDelete: () -> Unit
) {
    val lang = LocalLang.current
    var title by remember { mutableStateOf(entity.displayTitle(lang)) }
    var type by remember { mutableStateOf(entity.triggerType) }
    var hour by remember { mutableStateOf(if (entity.hour >= 0) entity.hour.toString() else "8") }
    var minute by remember { mutableStateOf(entity.minute.toString()) }
    var interval by remember { mutableStateOf(entity.intervalMinutes.toString()) }
    var requiresUnlock by remember { mutableStateOf(entity.requiresUnlock) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(lang["automations.editTitle"]) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(lang["automations.name"]) },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "NOW" to lang["trigger.now"],
                        "DAILY" to lang["automations.type.daily"],
                        "ONCE" to lang["automations.type.once"],
                        "INTERVAL" to lang["automations.type.interval"]
                    ).forEach { (value, label) ->
                        FilterChip(
                            selected = type == value,
                            onClick = { type = value },
                            label = { Text(label, style = MaterialTheme.typography.bodySmall) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (type == "NOW") {
                    // One-shot from chat: no time to set, just run it from the list.
                } else if (type == "INTERVAL") {
                    OutlinedTextField(
                        value = interval,
                        onValueChange = { interval = it.filter(Char::isDigit).take(4) },
                        label = { Text(lang["automations.intervalMinutes"]) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = hour,
                            onValueChange = { hour = it.filter(Char::isDigit).take(2) },
                            label = { Text(lang["automations.hour"]) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = minute,
                            onValueChange = { minute = it.filter(Char::isDigit).take(2) },
                            label = { Text(lang["automations.minute"]) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        lang["automations.unlockRow"],
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(checked = requiresUnlock, onCheckedChange = { requiresUnlock = it })
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    lang["automations.actions"] + "\n" + ActionSpec.fromJsonList(entity.actionJson)
                        .joinToString("\n") { "• ${it.describe(lang)}" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val validHour = hour.toIntOrNull()?.coerceIn(0, 23) ?: 8
                val validMinute = minute.toIntOrNull()?.coerceIn(0, 59) ?: 0
                val validInterval = interval.toIntOrNull()?.coerceAtLeast(1) ?: 30
                onSave(
                    entity.copy(
                        title = title.ifBlank { entity.title },
                        triggerType = type,
                        hour = if (type == "INTERVAL") entity.hour else validHour,
                        minute = if (type == "INTERVAL") entity.minute else validMinute,
                        intervalMinutes = if (type == "INTERVAL") validInterval else entity.intervalMinutes,
                        requiresUnlock = requiresUnlock
                    )
                )
            }) { Text(lang["common.save"]) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDelete) {
                    Text(lang["common.delete"], color = MaterialTheme.colorScheme.error)
                }
                Spacer(Modifier.width(4.dp))
                TextButton(onClick = onDismiss) { Text(lang["common.cancel"]) }
            }
        }
    )
}
