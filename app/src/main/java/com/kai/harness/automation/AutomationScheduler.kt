package com.kai.harness.automation

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.kai.harness.ai.CommandParser
import com.kai.harness.data.AutomationEntity
import com.kai.harness.data.KaiDatabase
import com.kai.harness.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * Wires automations to AlarmManager (exact daily/once) and WorkManager
 * (intervals + a periodic watchdog). The next due time is stored on the row, so
 * a run the system skipped can be caught up instead of silently lost.
 */
class AutomationScheduler(private val context: Context) {

    private val alarmManager = context.getSystemService(AlarmManager::class.java)
    private val dao = KaiDatabase.get(context).dao()
    private val scope = CoroutineScope(Dispatchers.IO)

    /** [preview] also fires an interval automation once right away (new automations only). */
    fun schedule(entity: AutomationEntity, preview: Boolean = false) {
        // NOW runs immediately from chat; there is nothing to schedule.
        if (entity.triggerType == "NOW") {
            cancel(entity.id)
            return
        }
        if (!entity.enabled) {
            cancel(entity.id)
            return
        }
        if (SettingsRepository.get(context).snapshot().killSwitch) {
            cancel(entity.id)
            return
        }

        if (entity.triggerType == "INTERVAL") {
            scheduleInterval(entity, preview)
        } else {
            scheduleAlarm(entity)
        }
    }

    private fun scheduleAlarm(entity: AutomationEntity) {
        val triggerAt = CommandParser.nextRunMillis(
            entity.triggerType, entity.hour, entity.minute, entity.intervalMinutes
        )
        markNext(entity.id, triggerAt)
        val intent = alarmPendingIntent(entity.id)
        runCatching {
            val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, intent)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, intent)
            }
        }
    }

    private fun scheduleInterval(entity: AutomationEntity, preview: Boolean) {
        val minutes = entity.intervalMinutes.coerceAtLeast(15).toLong()
        val request = PeriodicWorkRequestBuilder<AutomationWorker>(minutes, TimeUnit.MINUTES)
            .setInputData(workDataOf("automationId" to entity.id))
            .addTag(TAG_INTERVAL)
            .build()
        // KEEP, not UPDATE: an app start must not push an already-running interval back.
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "kai_interval_${entity.id}",
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
        val lastRun = if (entity.lastRunAt > 0) entity.lastRunAt else entity.createdAt
        markNext(entity.id, lastRun + minutes * 60_000L)
        if (!preview) return
        runCatching {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                System.currentTimeMillis() + 15_000L,
                alarmPendingIntent(entity.id)
            )
        }
    }

    private fun markNext(id: Long, at: Long) {
        scope.launch { runCatching { dao.setNextRunAt(id, at) } }
    }

    fun cancel(id: Long) {
        runCatching { alarmManager.cancel(alarmPendingIntent(id)) }
        runCatching {
            WorkManager.getInstance(context).cancelUniqueWork("kai_interval_$id")
        }
        markNext(id, 0L)
    }

    suspend fun cancelAll() {
        runCatching {
            dao.allAutomations().forEach { cancel(it.id) }
        }
    }

    /**
     * Reschedules everything and runs any automation whose due time passed while
     * the system had dropped its alarm (phone off, exact alarm denied, OEM kill).
     */
    suspend fun rescheduleAll() {
        if (SettingsRepository.get(context).snapshot().killSwitch) {
            dao.allAutomations().forEach { cancel(it.id) }
            return
        }
        val now = System.currentTimeMillis()
        dao.allAutomations().forEach { entity ->
            if (!entity.enabled) {
                cancel(entity.id)
                return@forEach
            }
            val ranCatchUp = if (entity.nextRunAt in 1..now && entity.lastRunAt < entity.nextRunAt) {
                runCatching { AutomationExecutor(context).runIfDue(entity, "catch-up") }
                    .getOrDefault(false)
            } else {
                false
            }
            val fresh = dao.automationById(entity.id) ?: return@forEach
            if (!fresh.enabled) {
                cancel(fresh.id)
                return@forEach
            }
            if (ranCatchUp && fresh.triggerType == "INTERVAL") {
                // The catch-up already advanced nextRunAt; restart the periodic
                // work so it does not fire a second, almost-immediate run.
                runCatching { WorkManager.getInstance(context).cancelUniqueWork("kai_interval_${fresh.id}") }
                scheduleInterval(fresh, preview = false)
            } else {
                schedule(fresh)
            }
        }
        ensureWatchdog()
    }

    /** A quarter-hourly safety net that survives reboots and app closes. */
    fun ensureWatchdog() {
        val request = PeriodicWorkRequestBuilder<AutomationWatchdog>(15, TimeUnit.MINUTES)
            .addTag(TAG_WATCHDOG)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WATCHDOG_WORK,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    private fun alarmPendingIntent(id: Long): PendingIntent {
        val intent = Intent(context, AutomationAlarmReceiver::class.java).apply {
            action = AutomationAlarmReceiver.ACTION_RUN
            putExtra(AutomationAlarmReceiver.EXTRA_AUTOMATION_ID, id)
        }
        return PendingIntent.getBroadcast(
            context,
            (id * 1000 + 7).toInt().coerceAtLeast(1),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        const val TAG_INTERVAL = "kai_interval"
        const val TAG_WATCHDOG = "kai_watchdog"
        private const val WATCHDOG_WORK = "kai_watchdog"
    }
}
