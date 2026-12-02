package com.kai.harness.data

import android.content.Context
import com.kai.harness.automation.ActionSpec
import com.kai.harness.automation.AutomationScheduler
import com.kai.harness.automation.ParsedAutomation
import kotlinx.coroutines.flow.Flow

/**
 * Learned replies: what the user said he wanted sent back. Rules are matched
 * on-device first, so an enriched memory answers without calling any model.
 */
class MemoryRepository(context: Context) {

    private val dao = KaiDatabase.get(context.applicationContext).dao()

    val memories: Flow<List<MemoryEntity>> = dao.observeMemories()

    suspend fun delete(entity: MemoryEntity) = dao.deleteMemory(entity.id)

    suspend fun markUsed(entity: MemoryEntity) = dao.markMemoryUsed(entity.id, System.currentTimeMillis())

    /** Saves what the user typed, replacing the rule for the same trigger. */
    suspend fun learn(
        appPackage: String,
        contact: String,
        incoming: String,
        reply: String
    ): MemoryEntity {
        val cleanReply = reply.trim()
        val cleanIncoming = incoming.trim()
        val cleanContact = contact.trim()
        val existing = dao.allMemories().firstOrNull {
            it.appPackage == appPackage &&
                it.contact.equals(cleanContact, ignoreCase = true) &&
                it.incoming.equals(cleanIncoming, ignoreCase = true)
        }
        if (existing != null) {
            val updated = existing.copy(reply = cleanReply, updatedAt = System.currentTimeMillis())
            dao.upsertMemory(updated)
            return updated
        }
        val entity = MemoryEntity(
            appPackage = appPackage,
            contact = cleanContact,
            incoming = cleanIncoming,
            reply = cleanReply
        )
        return entity.copy(id = dao.upsertMemory(entity))
    }

    /** Closest reply the user taught for this message, or null. */
    suspend fun match(appPackage: String, contact: String, incoming: String): MemoryEntity? {
        val text = incoming.lowercase().trim()
        if (text.isBlank()) return null
        return dao.allMemories()
            .filter { it.appPackage.isEmpty() || it.appPackage == appPackage }
            .filter { it.contact.isEmpty() || samePerson(it.contact, contact) }
            .filter { it.incoming.isNotBlank() }
            .map { it to score(it.incoming, text) }
            .filter { it.second > 0 }
            .maxByOrNull { it.second }
            ?.first
    }

    /** Earlier taught replies, used as style examples for other contacts. */
    suspend fun styleExamples(limit: Int = 4): List<MemoryEntity> =
        dao.allMemories().filter { it.incoming.isNotBlank() && it.reply.isNotBlank() }.take(limit)

    /** Recent exchanged messages with this person, oldest first. */
    suspend fun conversation(appPackage: String, contact: String, limit: Int = 6): List<AutoReplyEntity> {
        if (contact.isBlank()) return emptyList()
        return dao.conversation(appPackage, contact, limit).asReversed()
    }

    private fun score(trigger: String, text: String): Int {
        val needle = trigger.lowercase().trim()
        if (needle.isBlank()) return 0
        if (needle == text) return 100
        if (needle.length >= 3 && text.contains(needle)) return 60 + minOf(needle.length, 20)
        if (text.length >= 3 && needle.contains(text)) return 50
        val tokens = needle.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 2 }
        val hits = tokens.count { text.contains(it) }
        if (tokens.isEmpty() || hits == 0 || hits * 2 < tokens.size) return 0
        return 20 + hits * 15
    }

    private fun samePerson(ruleContact: String, contact: String): Boolean {
        val a = ruleContact.trim()
        val b = contact.trim()
        if (a.length < 2 || b.length < 2) return false
        return a.equals(b, ignoreCase = true) || a.contains(b, ignoreCase = true) || b.contains(a, ignoreCase = true)
    }
}

class AutomationRepository(context: Context) {

    private val appContext = context.applicationContext
    private val dao = KaiDatabase.get(appContext).dao()
    private val scheduler = AutomationScheduler(appContext)

    val automations: Flow<List<AutomationEntity>> = dao.observeAutomations()

    suspend fun create(parsed: ParsedAutomation, prompt: String): AutomationEntity {
        val entity = AutomationEntity(
            title = parsed.title,
            prompt = prompt,
            triggerType = parsed.triggerType,
            hour = parsed.hour,
            minute = parsed.minute,
            intervalMinutes = parsed.intervalMinutes,
            actionJson = ActionSpec.toJsonList(parsed.actions),
            requiresUnlock = parsed.requiresUnlock
        )
        val id = dao.upsertAutomation(entity)
        val saved = entity.copy(id = id)
        scheduler.schedule(saved, preview = true)
        return saved
    }

    suspend fun setEnabled(entity: AutomationEntity, enabled: Boolean) {
        val updated = entity.copy(enabled = enabled)
        dao.updateAutomation(updated)
        if (enabled) scheduler.schedule(updated) else scheduler.cancel(updated.id)
    }

    suspend fun update(entity: AutomationEntity) {
        dao.updateAutomation(entity)
        scheduler.cancel(entity.id)
        if (entity.enabled) scheduler.schedule(entity)
    }

    suspend fun delete(entity: AutomationEntity) {
        scheduler.cancel(entity.id)
        dao.deleteAutomation(entity.id)
    }

    suspend fun all(): List<AutomationEntity> = dao.allAutomations()
}

class LogRepository(context: Context) {
    private val dao = KaiDatabase.get(context.applicationContext).dao()

    val logs: Flow<List<ActionLogEntity>> = dao.observeLogs()
    val replies: Flow<List<AutoReplyEntity>> = dao.observeReplies()

    suspend fun log(kind: String, title: String, detail: String, success: Boolean = true) {
        dao.insertLog(ActionLogEntity(kind = kind, title = title, detail = detail, success = success))
    }

    suspend fun recordReply(reply: AutoReplyEntity) = dao.insertReply(reply)
    suspend fun clearLogs() = dao.clearLogs()
}

class ChatRepository(context: Context) {

    private val dao = KaiDatabase.get(context.applicationContext).dao()

    val chats: Flow<List<ChatEntity>> = dao.observeChats()

    fun messages(chatId: Long): Flow<List<ChatMessageEntity>> = dao.observeMessages(chatId)

    /** Newest conversation, or a fresh main chat when there is none yet. */
    suspend fun ensureChat(): Long = dao.allChats().firstOrNull()?.id ?: createChat("Main chat")

    suspend fun createChat(title: String = ""): Long {
        val now = System.currentTimeMillis()
        return dao.insertChat(
            ChatEntity(title = title.trim().ifBlank { "New chat" }, createdAt = now, updatedAt = now)
        )
    }

    suspend fun rename(id: Long, title: String) =
        dao.renameChat(id, title.trim().ifBlank { "Chat" }, System.currentTimeMillis())

    suspend fun deleteChat(id: Long) {
        val files = attachmentPaths(id)
        dao.deleteChat(id)
        dao.clearMessages(id)
        files.forEach(AttachmentStore::delete)
    }

    suspend fun add(
        chatId: Long,
        role: String,
        content: String,
        provider: String,
        error: Boolean = false,
        attachment: ChatAttachment? = null
    ): Long {
        val inserted = dao.insertMessage(
            ChatMessageEntity(
                role = role,
                content = content,
                provider = provider,
                error = error,
                chatId = chatId,
                attachmentName = attachment?.name.orEmpty(),
                attachmentPath = attachment?.path.orEmpty(),
                attachmentMime = attachment?.mime.orEmpty()
            )
        )
        dao.touchChat(chatId, System.currentTimeMillis())
        // The first user message names the conversation, the way chat apps do.
        if (role == "user" && dao.allMessages(chatId).size == 1) {
            val hint = content.trim().ifBlank { attachment?.name.orEmpty() }
            if (hint.isNotBlank()) dao.renameChat(chatId, autoTitle(hint), System.currentTimeMillis())
        }
        return inserted
    }

    suspend fun recent(chatId: Long, limit: Int = 16): List<ChatMessageEntity> =
        dao.allMessages(chatId).takeLast(limit)

    suspend fun clear(chatId: Long) {
        val files = attachmentPaths(chatId)
        dao.clearMessages(chatId)
        files.forEach(AttachmentStore::delete)
    }

    /** Files copied for this chat's messages, so deleting the chat removes them too. */
    private suspend fun attachmentPaths(chatId: Long): List<String> =
        dao.allMessages(chatId).map { it.attachmentPath }.filter { it.isNotBlank() }.distinct()

    private fun autoTitle(text: String): String {
        val flat = text.replace(Regex("\\s+"), " ").trim()
        return if (flat.length <= 42) flat else flat.take(40).trimEnd() + "…"
    }
}
