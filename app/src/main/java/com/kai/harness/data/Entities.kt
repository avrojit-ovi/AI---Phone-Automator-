package com.kai.harness.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/** One conversation. Id 1 is the main chat; others are sub chats. */
@Entity(tableName = "chats")
data class ChatEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

/** A file the user attached to one message; copied into app-private storage. */
data class ChatAttachment(
    val name: String,
    val mime: String,
    val path: String
) {
    val isImage: Boolean get() = mime.startsWith("image/")
    val isVideo: Boolean get() = mime.startsWith("video/")
}

@Entity(tableName = "messages")
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val role: String,
    val content: String,
    val createdAt: Long = System.currentTimeMillis(),
    val provider: String = "",
    val error: Boolean = false,
    @ColumnInfo(defaultValue = "1") val chatId: Long = 1,
    @ColumnInfo(defaultValue = "") val attachmentName: String = "",
    @ColumnInfo(defaultValue = "") val attachmentPath: String = "",
    @ColumnInfo(defaultValue = "") val attachmentMime: String = ""
) {
    val attachment: ChatAttachment?
        get() = if (attachmentPath.isBlank()) null
        else ChatAttachment(attachmentName.ifBlank { "file" }, attachmentMime, attachmentPath)
}

@Entity(tableName = "automations")
data class AutomationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val prompt: String,
    /** NOW (run once from chat) | DAILY | ONCE | INTERVAL */
    val triggerType: String,
    val hour: Int = -1,
    val minute: Int = 0,
    val intervalMinutes: Int = 0,
    val actionJson: String = "[]",
    val enabled: Boolean = true,
    val requiresUnlock: Boolean = false,
    val lastRunAt: Long = 0L,
    /** When the next run is due; lets the app catch up on runs the system missed. */
    val nextRunAt: Long = 0L,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "logs")
data class ActionLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** CHAT | AUTOMATION | AUTO_REPLY | SYSTEM | PERMISSION */
    val kind: String,
    val title: String,
    val detail: String,
    val success: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "auto_replies")
data class AutoReplyEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val appPackage: String,
    val appLabel: String,
    val sender: String,
    val incoming: String,
    val outgoing: String,
    /** SENT | PENDING | ASKED | SAVED | SKIPPED | FAILED */
    val status: String,
    @ColumnInfo(defaultValue = "") val notificationKey: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

/** A reply the user taught, replayed for the same person or the same message. */
@Entity(tableName = "memories")
data class MemoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** App package the rule was learned in; "" matches every app. */
    val appPackage: String = "",
    /** Contact the rule belongs to; "" means anyone. */
    val contact: String = "",
    /** Incoming message this answers; "" is a general style sample. */
    val incoming: String = "",
    val reply: String,
    val uses: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)
