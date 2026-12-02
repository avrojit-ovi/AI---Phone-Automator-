package com.kai.harness.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.kai.harness.MainActivity
import com.kai.harness.R
import com.kai.harness.data.SettingsRepository
import com.kai.harness.i18n.AppLanguage
import com.kai.harness.i18n.Lang

object NotificationHelper {

    const val CHANNEL_SERVICE = "kai_service"
    const val CHANNEL_ALARM = "kai_alarm"
    const val CHANNEL_APPROVAL = "kai_approval"

    const val SERVICE_NOTIFICATION_ID = 1001
    const val APPROVAL_NOTIFICATION_ID = 2001
    const val QUESTION_NOTIFICATION_ID = 2002

    private fun lang(context: Context) = Lang.get(SettingsRepository.get(context).snapshot().language)

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        val t = lang(context)

        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_SERVICE, t["notif.channel.service"], NotificationManager.IMPORTANCE_LOW).apply {
                description = t["notif.channel.serviceDesc"]
                setShowBadge(false)
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ALARM, t["notif.channel.alarm"], NotificationManager.IMPORTANCE_HIGH).apply {
                description = t["notif.channel.alarmDesc"]
                enableVibration(true)
                setSound(
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                        ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_APPROVAL, t["notif.channel.approval"], NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = t["notif.channel.approvalDesc"]
            }
        )
    }

    private fun contentIntent(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context,
            1,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    fun buildServiceNotification(context: Context, active: Boolean): Notification {
        val t = lang(context)
        val toggleIntent = PendingIntent.getBroadcast(
            context,
            2,
            Intent(context, KillSwitchReceiver::class.java).setAction(KillSwitchReceiver.ACTION_TOGGLE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(context, CHANNEL_SERVICE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(t["notif.service.title"])
            .setContentText(if (active) t["notif.service.active"] else t["notif.service.off"])
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(contentIntent(context))
            .addAction(
                0,
                if (active) t["notif.action.turnOff"] else t["notif.action.turnOn"],
                toggleIntent
            )
            .build()
    }

    fun showAutomationNotification(context: Context, id: Int, title: String, message: String) {
        val notification = NotificationCompat.Builder(context, CHANNEL_ALARM)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(contentIntent(context))
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(id, notification) }
    }

    fun showApprovalNotification(
        context: Context,
        id: Int,
        appLabel: String,
        sender: String,
        incoming: String,
        reply: String
    ) {
        val t = lang(context)
        val sendIntent = PendingIntent.getBroadcast(
            context,
            id,
            Intent(context, ReplyActionReceiver::class.java).apply {
                action = ReplyActionReceiver.ACTION_APPROVE
                putExtra(ReplyActionReceiver.EXTRA_REPLY_ID, id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val skipIntent = PendingIntent.getBroadcast(
            context,
            id + 100000,
            Intent(context, ReplyActionReceiver::class.java).apply {
                action = ReplyActionReceiver.ACTION_SKIP
                putExtra(ReplyActionReceiver.EXTRA_REPLY_ID, id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_APPROVAL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("$appLabel · $sender")
            .setContentText(t.f("notif.draft", reply))
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(t.f("notif.incomingOutgoing", incoming, reply))
            )
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(contentIntent(context))
            .addAction(0, t["notif.action.send"], sendIntent)
            .addAction(0, t["notif.action.cancel"], skipIntent)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(id, notification) }
    }

    /** Tells the user a message is waiting for their answer in the main chat. */
    fun showQuestion(context: Context, sender: String, incoming: String) {
        val t = lang(context)
        val text = t.f("notif.question.text", sender, incoming)
        val notification = NotificationCompat.Builder(context, CHANNEL_APPROVAL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(t["notif.question.title"])
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(contentIntent(context))
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(QUESTION_NOTIFICATION_ID, notification) }
    }

    fun cancel(context: Context, id: Int) {
        runCatching { NotificationManagerCompat.from(context).cancel(id) }
    }
}
