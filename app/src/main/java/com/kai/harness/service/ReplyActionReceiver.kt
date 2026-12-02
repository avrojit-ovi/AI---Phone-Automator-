package com.kai.harness.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.kai.harness.data.ActionLogEntity
import com.kai.harness.data.AutoReplyEntity
import com.kai.harness.data.KaiDatabase
import com.kai.harness.data.MemoryRepository
import com.kai.harness.data.SettingsRepository
import com.kai.harness.i18n.Lang
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Handles the send / cancel buttons on approval notifications. */
class ReplyActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(EXTRA_REPLY_ID, -1)
        if (id <= 0) return
        val appContext = context.applicationContext
        val approve = intent.action == ACTION_APPROVE
        val item = PendingReplies.get(id)
        NotificationHelper.cancel(appContext, id)
        if (item == null) return

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val lang = Lang.get(SettingsRepository.get(appContext).snapshot().language)
                val sent = if (approve) KaiNotificationListener.sendPending(id) else false
                if (!approve) PendingReplies.remove(id)
                if (approve && sent) {
                    MemoryRepository(appContext).learn(
                        appPackage = item.appPackage,
                        contact = item.sender,
                        incoming = item.incoming,
                        reply = item.reply
                    )
                }
                val dao = KaiDatabase.get(appContext).dao()
                dao.insertReply(
                    AutoReplyEntity(
                        appPackage = item.appPackage,
                        appLabel = item.appLabel,
                        sender = item.sender,
                        incoming = item.incoming,
                        outgoing = item.reply,
                        status = when {
                            !approve -> "SKIPPED"
                            sent -> "SENT"
                            else -> "FAILED"
                        }
                    )
                )
                dao.insertLog(
                    ActionLogEntity(
                        kind = "AUTO_REPLY",
                        title = "${item.appLabel} · ${item.sender.ifBlank { lang["common.message"] }}",
                        detail = when {
                            !approve -> lang["log.autoReply.cancelled"]
                            sent -> lang.f("log.autoReply.approved", item.reply)
                            else -> lang["log.autoReply.gone"]
                        },
                        success = sent
                    )
                )
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_APPROVE = "com.kai.harness.APPROVE_REPLY"
        const val ACTION_SKIP = "com.kai.harness.SKIP_REPLY"
        const val EXTRA_REPLY_ID = "reply_id"
    }
}
