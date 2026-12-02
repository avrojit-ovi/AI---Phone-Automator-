package com.kai.harness.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kai.harness.ai.AiProvider
import com.kai.harness.data.AttachmentStore
import com.kai.harness.data.ChatAttachment
import com.kai.harness.data.ChatEntity
import com.kai.harness.data.ChatMessageEntity
import com.kai.harness.i18n.LocalLang
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(viewModel: HarnessViewModel, onOpenPermissions: () -> Unit) {
    val lang = LocalLang.current
    val context = LocalContext.current
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val chats by viewModel.chats.collectAsStateWithLifecycle()
    val activeChatId by viewModel.activeChatId.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val sending by viewModel.sending.collectAsStateWithLifecycle()
    val awaiting by viewModel.awaitingReply.collectAsStateWithLifecycle()
    var input by rememberSaveable { mutableStateOf("") }
    var chatsOpen by rememberSaveable { mutableStateOf(false) }
    var pendingAttachment by remember { mutableStateOf<ChatAttachment?>(null) }
    var attachError by remember { mutableStateOf(false) }
    var attachMenu by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val sheetState = rememberModalBottomSheetState()

    val activeChat = chats.firstOrNull { it.id == activeChatId }

    fun accept(attachment: ChatAttachment?) {
        if (attachment == null) {
            attachError = true
        } else {
            // Replacing the pick deletes the previous copy, it is not referenced anymore.
            pendingAttachment?.let { AttachmentStore.delete(it.path) }
            pendingAttachment = attachment
        }
    }

    val mediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) accept(AttachmentStore.save(context, uri))
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) accept(AttachmentStore.save(context, uri))
    }

    fun submit() {
        if (input.isBlank() && pendingAttachment == null) return
        if (sending) return
        viewModel.send(input, pendingAttachment)
        input = ""
        pendingAttachment = null
        attachError = false
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    if (chatsOpen) {
        ModalBottomSheet(onDismissRequest = { chatsOpen = false }, sheetState = sheetState) {
            ChatListSheet(
                chats = chats,
                activeId = activeChatId,
                onOpen = { id ->
                    viewModel.selectChat(id)
                    chatsOpen = false
                },
                onNew = {
                    viewModel.newChat()
                    chatsOpen = false
                },
                onDelete = { viewModel.deleteChat(it) }
            )
            Spacer(Modifier.height(18.dp))
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(start = 8.dp, end = 6.dp, top = 14.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { chatsOpen = true }) {
                Icon(
                    Icons.AutoMirrored.Filled.Chat,
                    contentDescription = lang["chat.chats"],
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    activeChat?.title?.takeIf { it.isNotBlank() } ?: "K.AI Harness",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val providerTag = settings.provider.displayLabel(lang) +
                        if (settings.provider.free) " · ${lang["common.free"]}" else ""
                    StatusPill(providerTag, MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.size(6.dp))
                    StatusPill(
                        if (settings.killSwitch) lang["common.allOff"] else lang["common.active"],
                        if (settings.killSwitch) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.secondary
                    )
                }
            }
            IconButton(onClick = viewModel::newChat) {
                Icon(
                    Icons.Filled.Add,
                    contentDescription = lang["chat.newChat"],
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            IconButton(onClick = viewModel::toggleKillSwitch) {
                Icon(
                    Icons.Filled.PowerSettingsNew,
                    contentDescription = "Kill switch",
                    tint = if (settings.killSwitch) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.primary
                )
            }
        }

        if (sending) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }

        if (messages.isEmpty()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    Icons.Filled.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(42.dp)
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    lang["chat.empty.title"],
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    lang["chat.empty.subtitle"],
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(20.dp))
                listOf(
                    lang["chat.suggestion1"],
                    lang["chat.suggestion2"],
                    lang["chat.suggestion3"],
                    lang["chat.suggestion4"]
                ).forEach { suggestion ->
                    OutlinedButton(
                        onClick = { viewModel.send(suggestion) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                    ) {
                        Text(suggestion, style = MaterialTheme.typography.bodySmall)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    lang["chat.tip"],
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(onClick = onOpenPermissions, modifier = Modifier.padding(top = 8.dp)) {
                    Text(lang["chat.permissionSetup"])
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(messages, key = { it.id }) { message -> MessageBubble(message) }
            }
        }

        awaiting?.let { pending ->
            Surface(
                color = MaterialTheme.colorScheme.tertiaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            lang.f("chat.pendingReply", pending.sender.ifBlank { pending.appLabel }),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        Text(
                            "“${pending.incoming.take(160)}”",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                    TextButton(onClick = { viewModel.cancelAwaitingReply(pending) }) {
                        Text(
                            lang["chat.pendingReplyCancel"],
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .imePadding()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            pendingAttachment?.let { attachment ->
                AttachmentChip(
                    attachment = attachment,
                    label = attachment.name,
                    onRemove = {
                        AttachmentStore.delete(attachment.path)
                        pendingAttachment = null
                    }
                )
                Spacer(Modifier.height(6.dp))
            }
            if (attachError) {
                Text(
                    lang["chat.attachmentTooBig"],
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
            }
            Row(verticalAlignment = Alignment.Bottom) {
                IconButton(onClick = { attachMenu = !attachMenu }) {
                    Icon(
                        Icons.Filled.AttachFile,
                        contentDescription = lang["chat.attach"],
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                if (attachMenu) {
                    androidx.compose.material3.DropdownMenu(
                        expanded = true,
                        onDismissRequest = { attachMenu = false }
                    ) {
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text(lang["chat.attachPhoto"]) },
                            leadingIcon = { Icon(Icons.Filled.Movie, contentDescription = null) },
                            onClick = {
                                attachMenu = false
                                mediaPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                )
                            }
                        )
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text(lang["chat.attachFile"]) },
                            leadingIcon = { Icon(Icons.Filled.Description, contentDescription = null) },
                            onClick = {
                                attachMenu = false
                                filePicker.launch(arrayOf("*/*"))
                            }
                        )
                    }
                }
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text(lang["chat.input.placeholder"]) },
                    maxLines = 4,
                    shape = RoundedCornerShape(22.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { submit() })
                )
                Spacer(Modifier.size(8.dp))
                FilledIconButton(
                    onClick = { submit() },
                    enabled = (input.isNotBlank() || pendingAttachment != null) && !sending
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = lang["common.send"])
                }
            }
        }
    }
}

@Composable
private fun ChatListSheet(
    chats: List<ChatEntity>,
    activeId: Long,
    onOpen: (Long) -> Unit,
    onNew: () -> Unit,
    onDelete: (Long) -> Unit
) {
    val lang = LocalLang.current
    val stamp = remember { SimpleDateFormat("d MMM · HH:mm", Locale.getDefault()) }
    Column(Modifier.padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                lang["chat.chats"],
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onNew) { Text(lang["chat.newChat"]) }
        }
        HorizontalDivider(Modifier.padding(vertical = 6.dp))
        if (chats.isEmpty()) {
            Text(
                lang["chat.newChat"],
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 12.dp)
            )
        }
        chats.forEach { chat ->
            val active = chat.id == activeId
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onOpen(chat.id) }
                    .background(
                        if (active) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surface
                    )
                    .padding(start = 10.dp, end = 2.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        chat.title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        stamp.format(Date(chat.updatedAt)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (chats.size > 1 || !active) {
                    IconButton(onClick = { onDelete(chat.id) }) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = lang["chat.deleteChat"],
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AttachmentChip(attachment: ChatAttachment, label: String, onRemove: (() -> Unit)?) {
    val lang = LocalLang.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(10.dp)
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                if (attachment.isVideo) Icons.Filled.Movie else Icons.Filled.Description,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.size(6.dp))
            Text(
                label,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 200.dp)
            )
            if (onRemove != null) {
                IconButton(onClick = onRemove, modifier = Modifier.size(28.dp)) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = lang["chat.attachmentRemove"],
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(message: ChatMessageEntity) {
    val lang = LocalLang.current
    val isUser = message.role == "user"
    val isSystem = message.role == "system"
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Column(
            horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
            modifier = Modifier.widthIn(max = 330.dp)
        ) {
            Surface(
                color = when {
                    isUser -> MaterialTheme.colorScheme.primaryContainer
                    isSystem || message.error -> MaterialTheme.colorScheme.surfaceVariant
                    else -> MaterialTheme.colorScheme.surface
                },
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    message.attachment?.let { attachment ->
                        AttachmentPreview(attachment)
                        if (message.content.isNotBlank()) Spacer(Modifier.height(6.dp))
                    }
                    if (message.content.isNotBlank()) {
                        Text(
                            message.content,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isUser) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
            if (!isUser && message.provider.isNotBlank()) {
                val label = when (message.provider) {
                    "local" -> lang["chat.localBrain"]
                    "system" -> lang["chat.system"]
                    "autoreply" -> lang["chat.autoReply"]
                    else -> AiProvider.fromId(message.provider).label
                }
                Text(
                    label,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 6.dp, top = 3.dp)
                )
            }
        }
    }
}

@Composable
private fun AttachmentPreview(attachment: ChatAttachment) {
    if (!attachment.isImage) {
        AttachmentChip(attachment = attachment, label = attachment.name, onRemove = null)
        return
    }
    val bitmap = remember(attachment.path) { decodeSampled(attachment.path, 900) }
    if (bitmap == null) {
        AttachmentChip(attachment = attachment, label = attachment.name, onRemove = null)
        return
    }
    Image(
        bitmap = bitmap.asImageBitmap(),
        contentDescription = attachment.name,
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 240.dp)
            .clip(RoundedCornerShape(12.dp))
    )
}

/** Keeps large camera photos from blowing up the chat's memory. */
private fun decodeSampled(path: String, maxDim: Int): Bitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= maxDim || bounds.outHeight / (sample * 2) >= maxDim) {
        sample *= 2
    }
    BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
}.getOrNull()
