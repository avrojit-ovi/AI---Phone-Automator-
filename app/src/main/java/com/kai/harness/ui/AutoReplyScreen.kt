package com.kai.harness.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kai.harness.data.AutoReplyEntity
import com.kai.harness.data.MemoryEntity
import com.kai.harness.i18n.LocalLang
import com.kai.harness.service.KaiNotificationListener

@Composable
fun AutoReplyScreen(viewModel: HarnessViewModel) {
    val lang = LocalLang.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val replies by viewModel.replies.collectAsStateWithLifecycle()
    val memories by viewModel.memories.collectAsStateWithLifecycle()
    val messagingApps by viewModel.messagingApps.collectAsStateWithLifecycle()
    val permissions by PermissionStatus.state.collectAsStateWithLifecycle()
    val listening by KaiNotificationListener.connectedState.collectAsStateWithLifecycle()
    val lastRead by KaiNotificationListener.lastRead.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // Access is granted in the system screen, so read it again on every visit:
    // a stale "not granted" here looked like the permission did nothing.
    LaunchedEffect(Unit) {
        PermissionStatus.refresh(context)
        if (PermissionStatus.state.value.notificationAccess) viewModel.primeAutoReply()
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Text(lang["autoreply.title"], style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(
            lang["autoreply.subtitle"],
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        SectionTitle(lang["autoreply.mode"])
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                "OFF" to lang["autoreply.mode.off"],
                "AUTO" to lang["autoreply.mode.auto"],
                "APPROVE" to lang["autoreply.mode.approve"]
            ).forEach { (value, label) ->
                FilterChip(
                    selected = settings.autoReplyMode == value,
                    onClick = { viewModel.setAutoReplyMode(value) },
                    label = { Text(label) }
                )
            }
        }
        Text(
            when (settings.autoReplyMode) {
                "AUTO" -> lang["autoreply.mode.autoDesc"]
                "APPROVE" -> lang["autoreply.mode.approveDesc"]
                else -> lang["autoreply.mode.offDesc"]
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp)
        )

        val needsSetup = !permissions.notificationAccess || !listening
        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (needsSetup) MaterialTheme.colorScheme.secondaryContainer
                else MaterialTheme.colorScheme.surfaceVariant
            ),
            modifier = Modifier.padding(top = 12.dp)
        ) {
            Column(Modifier.padding(14.dp)) {
                Text(
                    if (permissions.notificationAccess) lang["autoreply.status.on"]
                    else lang["autoreply.noAccess.title"],
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    when {
                        !permissions.notificationAccess -> lang["autoreply.noAccess.desc"]
                        !listening -> lang["autoreply.status.notListening"]
                        else -> lang["autoreply.status.listening"]
                    },
                    style = MaterialTheme.typography.bodySmall
                )
                if (lastRead != null) {
                    Text(
                        lang.f(
                            "autoreply.lastRead",
                            (lastRead?.appLabel ?: "") + " · " + (lastRead?.sender ?: ""),
                            lastRead?.text.orEmpty()
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (permissions.notificationAccess && settings.autoReplyMode == "OFF") {
                    Text(
                        lang["autoreply.mode.offHint"],
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
                if (needsSetup) {
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                            }
                        },
                        modifier = Modifier.padding(top = 6.dp)
                    ) { Text(lang["autoreply.openSettings"]) }
                }
            }
        }

        SectionTitle(lang.f("autoreply.apps.found", messagingApps.size))
        if (messagingApps.isEmpty()) {
            Text(
                lang["autoreply.apps.none"],
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            messagingApps.forEach { app ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(app.label, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            app.packageName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = app.packageName !in settings.disabledApps,
                        onCheckedChange = { checked -> viewModel.setAppEnabled(app.packageName, checked) }
                    )
                }
            }
        }
        TextButton(onClick = viewModel::refreshMessagingApps) {
            Text(lang["autoreply.apps.rescan"])
        }

        SectionTitle(lang["autoreply.memory"])
        if (memories.isEmpty()) {
            Text(
                lang["autoreply.memory.empty"],
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            memories.take(20).forEach { memory ->
                MemoryRow(memory, onDelete = { viewModel.deleteMemory(memory) })
            }
        }

        SectionTitle(lang["autoreply.recent"])
        if (replies.isEmpty()) {
            Text(
                lang["autoreply.empty"],
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            replies.take(15).forEach { reply -> ReplyRow(reply) }
        }

        Spacer(Modifier.height(20.dp))
        Text(
            lang["autoreply.privacy"],
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ReplyRow(reply: AutoReplyEntity) {
    val lang = LocalLang.current
    val color = when (reply.status) {
        "SENT" -> MaterialTheme.colorScheme.primary
        "PENDING", "ASKED" -> MaterialTheme.colorScheme.tertiary
        "FAILED" -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${reply.appLabel} · ${reply.sender.ifBlank { lang["common.message"] }}",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                StatusPill(
                    when (reply.status) {
                        "SENT" -> lang["autoreply.status.sent"]
                        "PENDING" -> lang["autoreply.status.pending"]
                        "ASKED" -> lang["autoreply.status.asked"]
                        "SAVED" -> lang["autoreply.status.saved"]
                        "FAILED" -> lang["autoreply.status.failed"]
                        else -> lang["autoreply.status.skipped"]
                    },
                    color
                )
            }
            Text(
                lang.f("autoreply.incoming", reply.incoming),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (reply.status == "ASKED") {
                Text(
                    lang["autoreply.waiting"],
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
            } else {
                Text(lang.f("autoreply.outgoing", reply.outgoing), style = MaterialTheme.typography.bodySmall)
            }
            Text(
                TimeFmt.at(reply.createdAt, lang),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun MemoryRow(memory: MemoryEntity, onDelete: () -> Unit) {
    val lang = LocalLang.current
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (memory.contact.isBlank()) lang["autoreply.memory.anyone"] else memory.contact,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    lang.f("autoreply.memory.used", memory.uses),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                IconButton(onClick = onDelete) {
                    Icon(Icons.Filled.Delete, contentDescription = lang["common.delete"])
                }
            }
            if (memory.incoming.isNotBlank()) {
                Text(
                    lang.f("autoreply.memory.said", memory.incoming),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(lang.f("autoreply.outgoing", memory.reply), style = MaterialTheme.typography.bodySmall)
        }
    }
}
