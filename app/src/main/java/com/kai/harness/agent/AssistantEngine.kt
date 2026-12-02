package com.kai.harness.agent

import android.content.Context
import com.kai.harness.ai.AiClient
import com.kai.harness.ai.AiFailure
import com.kai.harness.ai.AiProvider
import com.kai.harness.ai.ChatTurn
import com.kai.harness.ai.CommandParser
import com.kai.harness.ai.LocalBrain
import com.kai.harness.automation.AutomationExecutor
import com.kai.harness.automation.displayTitle
import com.kai.harness.data.AutoReplyEntity
import com.kai.harness.data.AutomationRepository
import com.kai.harness.data.ChatAttachment
import com.kai.harness.data.ChatRepository
import com.kai.harness.data.KaiDatabase
import com.kai.harness.data.LogRepository
import com.kai.harness.data.MemoryRepository
import com.kai.harness.data.SettingsRepository
import com.kai.harness.data.SettingsSnapshot
import com.kai.harness.i18n.Lang
import com.kai.harness.i18n.LangPack
import com.kai.harness.service.KaiNotificationListener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * One message in: user text goes to the selected model (or the offline brain),
 * and any automation found is persisted and scheduled.
 */
class AssistantEngine(context: Context) {

    private val appContext = context.applicationContext
    private val settings = SettingsRepository.get(appContext)
    private val chat = ChatRepository(appContext)
    private val automations = AutomationRepository(appContext)
    private val logs = LogRepository(appContext)
    private val memory = MemoryRepository(appContext)
    private val dao = KaiDatabase.get(appContext).dao()
    private val client = AiClient()

    suspend fun send(
        userText: String,
        attachment: ChatAttachment? = null,
        chatId: Long = 0L
    ) = withContext(Dispatchers.IO) {
        val text = userText.trim()
        if (text.isBlank() && attachment == null) return@withContext
        val conversation = if (chatId > 0L) chatId else chat.ensureChat()

        val snapshot = settings.snapshot()
        val lang = Lang.get(snapshot.language)
        chat.add(conversation, "user", text, snapshot.provider.id, attachment = attachment)

        if (snapshot.killSwitch) {
            chat.add(conversation, "assistant", lang["chat.killSwitchMessage"], "system", error = true)
            return@withContext
        }

        // A message is waiting for the user's answer: what they type now is the reply.
        val waiting = runCatching { dao.awaitingGuidance() }.getOrNull()
        if (waiting != null) {
            answerGuidance(waiting, text, lang, conversation)
            return@withContext
        }

        val prompt = text.ifBlank { attachment?.name.orEmpty() }

        var answer: LocalBrain.Answer? = null
        var providerUsed = "local"
        var errorNote: String? = null

        val online = snapshot.provider != AiProvider.LOCAL &&
            snapshot.provider.id in snapshot.configuredProviders
        if (online) {
            val history = chat.recent(conversation, 14).map {
                ChatTurn(it.role, it.content, listOfNotNull(it.attachment))
            }
            val result = client.complete(
                provider = snapshot.provider,
                model = snapshot.model,
                apiKey = settings.apiKey(snapshot.provider),
                baseUrlOverride = snapshot.museBaseUrl,
                history = history
            )
            if (result.isSuccess) {
                answer = LocalBrain.parseModelOutput(result.getOrThrow(), lang)
                providerUsed = snapshot.provider.id
            } else {
                errorNote = describeFailure(result.exceptionOrNull(), snapshot, lang)
            }
        }

        if (answer == null) {
            answer = LocalBrain.respond(prompt, lang)
            providerUsed = "local"
        }

        // An attachment on its own is a question about the file, not a command.
        val automation = if (attachment == null) {
            answer.automation ?: CommandParser.parse(prompt, lang)
        } else {
            null
        }
        // Set when the chat actually ran something, so the reply can say so.
        var ranReply: String? = null
        if (automation != null) {
            runCatching {
                val saved = automations.create(automation, text)
                if (saved.triggerType == "NOW") {
                    // No time was given ("open WhatsApp"): do it right away.
                    val ran = AutomationExecutor(appContext).run(saved, "chat")
                    ranReply = if (ran) {
                        lang.f("engine.automationRanNow", saved.displayTitle(lang))
                    } else {
                        lang.f("engine.automationRunFailed", saved.displayTitle(lang))
                    }
                } else {
                    logs.log("AUTOMATION", lang["log.automation.created"], saved.displayTitle(lang))
                }
            }
        } else if (attachment == null && wantsRunLast(prompt)) {
            // "run it now" / "এটা চালাও": run the most recent saved automation.
            val last = automations.all().firstOrNull { it.enabled }
            ranReply = if (last == null) {
                lang["engine.noAutomationToRun"]
            } else {
                val ran = AutomationExecutor(appContext).run(last, "chat")
                if (ran) lang.f("engine.automationRanNow", last.displayTitle(lang))
                else lang.f("engine.automationRunFailed", last.displayTitle(lang))
            }
        }

        val reply = (ranReply ?: answer.text) + (errorNote?.let { lang.f("chat.offlineSuffix", it) } ?: "")
        chat.add(conversation, "assistant", reply, providerUsed, error = errorNote != null)
    }

    /** Saves the user's answer as a learned reply, sends it if possible and confirms. */
    private suspend fun answerGuidance(
        item: AutoReplyEntity,
        text: String,
        lang: LangPack,
        conversation: Long
    ) {
        val cancel = text.equals("cancel", true) || text == "বাতিল" || text == "ক্যানসেল"
        if (cancel) {
            dao.updateReply(item.id, "", "SKIPPED")
            chat.add(conversation, "assistant", lang["engine.replyCancelled"], "autoreply")
            return
        }

        memory.learn(item.appPackage, item.sender, item.incoming, text)
        val sent = item.notificationKey.isNotBlank() &&
            KaiNotificationListener.sendTo(item.notificationKey, text)
        dao.updateReply(item.id, text, if (sent) "SENT" else "SAVED")
        logs.log(
            "AUTO_REPLY",
            "${item.appLabel} · ${item.sender.ifBlank { lang["common.message"] }}",
            if (sent) lang.f("log.autoReply.sent", text) else lang["log.autoReply.remembered"],
            success = sent
        )
        chat.add(
            conversation,
            "assistant",
            lang[if (sent) "engine.replyLearnedSent" else "engine.replyLearnedSaved"],
            "autoreply"
        )
    }

    /** Turns a failed online call into one short line in the app's language. */
    private fun describeFailure(error: Throwable?, snapshot: SettingsSnapshot, lang: LangPack): String =
        when {
            error is AiFailure -> when (error.kind) {
                AiFailure.Kind.AUTH -> lang["chat.modelError.auth"]
                AiFailure.Kind.MODEL -> lang.f("chat.modelError.model", snapshot.model)
                AiFailure.Kind.RATE_LIMIT -> lang["chat.modelError.rate"]
                AiFailure.Kind.QUOTA -> lang["chat.modelError.quota"]
                AiFailure.Kind.EMPTY -> lang["chat.modelError.empty"]
                AiFailure.Kind.NETWORK -> lang["chat.modelError.network"]
                AiFailure.Kind.OTHER -> lang.f("chat.modelError.generic", error.detail)
            }

            error is UnknownHostException || error is ConnectException || error is SocketTimeoutException ->
                lang["chat.modelError.network"]

            else -> lang.f("chat.modelError.generic", error?.message?.take(160) ?: "")
        }

    private fun wantsRunLast(text: String): Boolean {
        val lower = text.lowercase()
        return listOf("run it", "run now", "চালাও", "চালিয়ে দাও", "চালাও তো", "start it")
            .any { lower.contains(it) }
    }
}
