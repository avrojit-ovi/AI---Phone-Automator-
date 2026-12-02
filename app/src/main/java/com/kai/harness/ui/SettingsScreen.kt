package com.kai.harness.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kai.harness.ai.AiProvider
import com.kai.harness.i18n.AppLanguage
import com.kai.harness.i18n.LocalLang

@Composable
fun SettingsScreen(
    viewModel: HarnessViewModel,
    onOpenLogs: () -> Unit,
    onOpenPermissions: () -> Unit
) {
    val lang = LocalLang.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val permissions by PermissionStatus.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val provider = settings.provider

    var keyDraft by remember(provider) { mutableStateOf("") }
    var keyError by remember(provider) { mutableStateOf(false) }
    var modelDraft by remember(provider, settings.model) { mutableStateOf(settings.model) }
    var museDraft by remember(provider) { mutableStateOf(settings.museBaseUrl) }
    var showPinDialog by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Text(lang["settings.title"], style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)

        SectionTitle(lang["settings.language"])
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(Modifier.padding(14.dp)) {
                Text(
                    lang["settings.languageDesc"],
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 8.dp)
                ) {
                    AppLanguage.entries.forEach { language ->
                        FilterChip(
                            selected = settings.language == language,
                            onClick = { viewModel.setLanguage(language) },
                            label = { Text(language.nativeLabel) }
                        )
                    }
                }
            }
        }

        SectionTitle(lang["settings.section.ai"])
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(Modifier.padding(14.dp)) {
                var expanded by remember { mutableStateOf(false) }
                OutlinedButton(
                    onClick = { expanded = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(provider.displayLabel(lang), modifier = Modifier.weight(1f))
                    Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
                }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    AiProvider.entries.forEach { option ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    option.displayLabel(lang) + when {
                                        option.id in settings.configuredProviders -> " · ${lang["settings.savedKeys"]}"
                                        option.free -> " · ${lang["common.free"]}"
                                        else -> ""
                                    }
                                )
                            },
                            onClick = {
                                viewModel.setProvider(option)
                                expanded = false
                            }
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = modelDraft,
                    onValueChange = { modelDraft = it },
                    label = { Text(lang["settings.model"]) },
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(
                    onClick = { viewModel.setModel(provider, modelDraft) },
                    modifier = Modifier.align(Alignment.End)
                ) { Text(lang["settings.saveModel"]) }

                if (provider.needsKey) {
                    val saved = viewModel.keyPreview(provider)
                    OutlinedTextField(
                        value = keyDraft,
                        onValueChange = { keyDraft = it },
                        label = { Text(lang["settings.apiKey"]) },
                        placeholder = { Text(lang["settings.keyPlaceholder"]) },
                        // supportingText, not placeholder: a Material placeholder is
                        // only drawn while the field has focus, so a saved key looked
                        // gone every time the app was reopened.
                        supportingText = if (saved.isBlank()) null else {
                            { Text(lang.f("settings.keySaved", saved)) }
                        },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(onClick = {
                            keyError = !viewModel.setApiKey(provider, keyDraft)
                            if (!keyError) keyDraft = ""
                        }) { Text(lang["settings.saveKey"]) }
                        TextButton(onClick = {
                            viewModel.setApiKey(provider, "")
                            keyDraft = ""
                        }) { Text(lang["settings.clear"], color = MaterialTheme.colorScheme.error) }
                        TextButton(onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(providerUrl(provider)))
                                )
                            }
                        }) { Text(lang["settings.getKey"]) }
                    }
                    if (keyError) {
                        Text(
                            lang["settings.keySaveFailed"],
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    Text(
                        provider.hintFor(lang),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        lang["settings.localNoKey"],
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (provider == AiProvider.MUSE) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = museDraft,
                        onValueChange = { museDraft = it },
                        label = { Text(lang["settings.museUrl"]) },
                        placeholder = { Text("https://your-endpoint/v1") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(
                        onClick = { viewModel.setMuseBaseUrl(museDraft) },
                        modifier = Modifier.align(Alignment.End)
                    ) { Text(lang["settings.saveUrl"]) }
                }

                Text(
                    lang["settings.encryptionNote"],
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }

        FreeKeyGuide()

        SectionTitle(lang["settings.section.security"])
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(lang["settings.killSwitch"], style = MaterialTheme.typography.titleSmall)
                        Text(
                            lang["settings.killSwitchDesc"],
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.killSwitch,
                        onCheckedChange = { viewModel.toggleKillSwitch() }
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(lang["settings.pin"], style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (settings.hasPin) lang["settings.pinSet"] else lang["settings.pinUnset"],
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(onClick = { showPinDialog = true }) {
                        Text(if (settings.hasPin) lang["settings.change"] else lang["settings.set"])
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(lang["settings.unlock"], style = MaterialTheme.typography.titleSmall)
                        Text(
                            lang["settings.unlockDesc"],
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.unlockEnabled,
                        onCheckedChange = { viewModel.setUnlockEnabled(it) },
                        enabled = settings.hasPin && permissions.deviceAdmin
                    )
                }
                if (!settings.hasPin || !permissions.deviceAdmin) {
                    Text(
                        lang["settings.unlockHint"],
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
            }
        }

        SectionTitle(lang["settings.section.permissions"])
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(Modifier.padding(14.dp)) {
                PermissionLine(lang["settings.permission.accessibility"], permissions.accessibility)
                PermissionLine(lang["settings.permission.notifications"], permissions.notificationAccess)
                PermissionLine(lang["settings.permission.admin"], permissions.deviceAdmin)
                PermissionLine(lang["settings.permission.overlay"], permissions.overlay)
                PermissionLine(lang["settings.permission.battery"], permissions.battery)
                PermissionLine(lang["settings.permission.notif"], permissions.notifications)
                OutlinedButton(
                    onClick = onOpenPermissions,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                ) { Text(lang["settings.openPermissionSetup"]) }
            }
        }

        SectionTitle(lang["settings.section.logs"])
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(Modifier.padding(14.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onOpenLogs, modifier = Modifier.weight(1f)) {
                        Text(lang["settings.viewLogs"])
                    }
                    OutlinedButton(onClick = viewModel::clearChat, modifier = Modifier.weight(1f)) {
                        Text(lang["settings.clearChat"])
                    }
                }
                OutlinedButton(
                    onClick = viewModel::clearLogs,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                ) { Text(lang["settings.clearLogs"]) }
            }
        }

        SectionTitle(lang["settings.section.privacy"])
        Text(
            lang["settings.privacyBody"],
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(24.dp))
    }

    if (showPinDialog) {
        PinDialog(
            onDismiss = { showPinDialog = false },
            onSave = { pin ->
                viewModel.setPin(pin)
                showPinDialog = false
            }
        )
    }
}

@Composable
private fun PermissionLine(label: String, granted: Boolean) {
    Row(
        modifier = Modifier.padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (granted) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (granted) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun FreeKeyGuide() {
    val lang = LocalLang.current
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.padding(top = 10.dp)
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(
                lang["settings.freeGuide.title"],
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
            Text(
                lang["settings.freeGuide.body"],
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

@Composable
private fun PinDialog(onDismiss: () -> Unit, onSave: (String) -> Unit) {
    val lang = LocalLang.current
    var pin by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(lang["settings.pinDialog.title"]) },
        text = {
            Column {
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it.filter(Char::isDigit).take(12) },
                    label = { Text(lang["settings.pinDialog.label"]) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    lang["settings.pinDialog.desc"],
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(pin) }, enabled = pin.length >= 4) { Text(lang["common.save"]) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(lang["common.cancel"]) } }
    )
}

private fun providerUrl(provider: AiProvider): String = when (provider) {
    AiProvider.GEMINI -> "https://aistudio.google.com/apikey"
    AiProvider.GROQ -> "https://console.groq.com/keys"
    AiProvider.OPENROUTER -> "https://openrouter.ai/keys"
    AiProvider.OPENAI -> "https://platform.openai.com/api-keys"
    AiProvider.CLAUDE -> "https://console.anthropic.com/settings/keys"
    AiProvider.GROK -> "https://console.x.ai"
    else -> "https://aistudio.google.com/apikey"
}
