package com.kai.harness.service

import android.app.Notification
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.app.RemoteInput
import com.kai.harness.ai.ReplyComposer
import com.kai.harness.data.ActionLogEntity
import com.kai.harness.data.AutoReplyEntity
import com.kai.harness.data.ChatRepository
import com.kai.harness.data.KaiDao
import com.kai.harness.data.KaiDatabase
import com.kai.harness.data.SettingsRepository
import com.kai.harness.i18n.Lang
import com.kai.harness.i18n.LangPack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Reads messaging notifications and replies through the notification's own
 * RemoteInput action — the same channel the user's keyboard notification reply
 * uses, so no private app APIs are touched.
 */
class KaiNotificationListener : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val recent = ConcurrentHashMap<String, Long>()
    private val automatedMarkers = listOf(
        "otp", "one-time", "one time password", "verification", "security code",
        "passcode", "your code is", "do not share", "do not disclose",
        "for security", "sequence when prompted",
        // Android hides the body of sensitive notifications (OTPs, bank alerts),
        // so the only text we get is this placeholder: never answer it.
        "sensitive notification content hidden", "contents hidden", "content hidden"
    )

    override fun onListenerConnected() {
        instance = this
        connected.value = true
        // Messages that arrived before the service was bound are still there:
        // read them now instead of only waiting for the next one.
        sweepActive()
    }

    private fun sweepActive() {
        val active = runCatching { activeNotifications }.getOrNull() ?: return
        val now = System.currentTimeMillis()
        active.forEach { sbn ->
            // Only fresh messages: a re-bound listener must not answer the same
            // old notification again after the app was restarted.
            if (sbn != null && now - sbn.postTime < 2 * 60_000L) {
                sbn.notification?.let { runCatching { handle(sbn, it) } }
            }
        }
    }

    override fun onListenerDisconnected() {
        connected.value = false
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        connected.value = false
        scope.cancel()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn?.notification ?: return
        runCatching { handle(sbn, notification) }
    }

    private fun handle(sbn: StatusBarNotification, notification: Notification) {
        val context = applicationContext
        val settings = SettingsRepository.get(context)
        val snapshot = settings.snapshot()
        if (snapshot.killSwitch) return
        if (sbn.packageName == packageName) return
        if (sbn.packageName in snapshot.disabledApps) return
        // Group summaries carry another conversation's text and their reply
        // action belongs to that conversation, so answering them misfires.
        if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return

        // Inline reply is the real capability check, so any app that offers one
        // can be answered, even if the phone scan did not recognise it.
        if (notification.actions?.any { !it.remoteInputs.isNullOrEmpty() } != true) return

        val extras = notification.extras ?: return
        val sender = (extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)
            ?: extras.getCharSequence(Notification.EXTRA_TITLE))?.toString()?.trim().orEmpty()
        val incoming = messageText(extras)
        if (incoming.isBlank()) return

        val dedupeKey = "${sbn.key}|${incoming.hashCode()}"
        val now = System.currentTimeMillis()
        recent.entries.removeIf { now - it.value > 5 * 60_000L }
        if (recent.putIfAbsent(dedupeKey, now) != null) return

        val appLabel = appLabel(sbn.packageName)
        val key = sbn.key
        val lang = Lang.get(snapshot.language)
        // Shown on the Auto-reply screen, so a granted permission visibly works.
        lastReadState.value = LastRead(appLabel, sender, incoming, now)
        if (snapshot.autoReplyMode == "OFF") return
        // Codes and security alerts are machine-sent: answering them is useless
        // and would look like the phone was compromised.
        if (looksAutomated("$sender $incoming")) return

        scope.launch {
            val dao = KaiDatabase.get(context).dao()
            val composed = ReplyComposer.compose(context, appLabel, sbn.packageName, sender, incoming)
            if (composed == null && snapshot.autoReplyMode == "APPROVE") {
                askUser(context, dao, sbn.key, sbn.packageName, appLabel, sender, incoming, lang)
                return@launch
            }
            // AUTO with nothing learned and no model: still answer, because the
            // user is away from the phone and expects a reply.
            val reply = composed ?: lang["autoreply.fallback"]

            if (snapshot.autoReplyMode == "APPROVE") {
                val id = PendingReplies.nextId()
                PendingReplies.add(
                    PendingReplies.Item(id, key, sbn.packageName, appLabel, sender, incoming, reply)
                )
                NotificationHelper.showApprovalNotification(
                    context, id, appLabel, sender.ifBlank { lang["notif.newMessage"] }, incoming, reply
                )
                dao.insertReply(
                    AutoReplyEntity(
                        appPackage = sbn.packageName,
                        appLabel = appLabel,
                        sender = sender,
                        incoming = incoming,
                        outgoing = reply,
                        status = "PENDING",
                        notificationKey = key
                    )
                )
            } else {
                val sent = sendReply(key, reply)
                dao.insertReply(
                    AutoReplyEntity(
                        appPackage = sbn.packageName,
                        appLabel = appLabel,
                        sender = sender,
                        incoming = incoming,
                        outgoing = reply,
                        status = if (sent) "SENT" else "FAILED",
                        notificationKey = key
                    )
                )
                dao.insertLog(
                    ActionLogEntity(
                        kind = "AUTO_REPLY",
                        title = "$appLabel · ${sender.ifBlank { lang["common.message"] }}",
                        detail = if (sent) lang.f("log.autoReply.sent", reply)
                        else lang["log.autoReply.failed"],
                        success = sent
                    )
                )
            }
        }
    }

    /**
     * No learned reply and no model to write one: keep the message and ask the
     * user in the main chat. Whatever they type there is learned and sent.
     */
    private suspend fun askUser(
        context: Context,
        dao: KaiDao,
        notificationKey: String,
        appPackage: String,
        appLabel: String,
        sender: String,
        incoming: String,
        lang: LangPack
    ) {
        dao.clearAsking()
        dao.insertReply(
            AutoReplyEntity(
                appPackage = appPackage,
                appLabel = appLabel,
                sender = sender,
                incoming = incoming,
                outgoing = "",
                status = "ASKED",
                notificationKey = notificationKey
            )
        )
        val chatRepo = ChatRepository(context)
        chatRepo.add(
            chatRepo.ensureChat(),
            "assistant",
            lang.f("engine.replyAsked", sender.ifBlank { appLabel }, incoming),
            "autoreply"
        )
        dao.insertLog(
            ActionLogEntity(
                kind = "AUTO_REPLY",
                title = "$appLabel · ${sender.ifBlank { lang["common.message"] }}",
                detail = lang["log.autoReply.asked"],
                success = true
            )
        )
        NotificationHelper.showQuestion(context, sender.ifBlank { appLabel }, incoming)
    }

    /** Sends text through the app's own RemoteInput reply action. */
    fun sendReply(notificationKey: String, reply: String): Boolean {
        val sbn = runCatching {
            activeNotifications?.firstOrNull { it.key == notificationKey }
        }.getOrNull() ?: return false

        val action = sbn.notification.actions
            ?.firstOrNull { !it.remoteInputs.isNullOrEmpty() } ?: return false
        val remoteInput = action.remoteInputs?.firstOrNull() ?: return false

        val intent = Intent()
        val bundle = Bundle().apply { putCharSequence(remoteInput.resultKey, reply) }
        RemoteInput.addResultsToIntent(arrayOf(remoteInput), intent, bundle)
        return runCatching {
            action.actionIntent.send(this, 0, intent)
            true
        }.getOrDefault(false)
    }

    private fun messageText(extras: Bundle): String {
        val big = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
        val normal = extras.getCharSequence(Notification.EXTRA_TEXT)
        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
        val raw = big ?: normal ?: lines?.joinToString(" ")
        return raw?.toString()?.trim().orEmpty()
    }

    private fun looksAutomated(text: String): Boolean {
        val lower = text.lowercase()
        return automatedMarkers.any { lower.contains(it) }
    }

    private fun appLabel(pkg: String): String = runCatching {
        val pm = packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    /** The last incoming message this service read, for the UI status card. */
    data class LastRead(
        val appLabel: String,
        val sender: String,
        val text: String,
        val at: Long
    )

    companion object {
        private val connected = MutableStateFlow(false)
        val connectedState: StateFlow<Boolean> = connected

        private val lastReadState = MutableStateFlow<LastRead?>(null)
        val lastRead: StateFlow<LastRead?> = lastReadState.asStateFlow()

        @Volatile
        private var instance: KaiNotificationListener? = null

        fun isConnected(): Boolean = connected.value

        fun sendPending(id: Int): Boolean {
            val listener = instance ?: return false
            val item = PendingReplies.remove(id) ?: return false
            return listener.sendReply(item.notificationKey, item.reply)
        }

        /** Used when the user answers a question in the main chat. */
        fun sendTo(notificationKey: String, reply: String): Boolean =
            instance?.sendReply(notificationKey, reply) ?: false
    }
}
