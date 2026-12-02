package com.kai.harness.automation

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.kai.harness.data.KaiDatabase

/** Runs interval automations; WorkManager keeps them alive across reboots. */
class AutomationWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val id = inputData.getLong("automationId", -1L)
        if (id <= 0) {
            KaiDatabase.get(applicationContext).dao().allAutomations()
                .filter { it.enabled && it.triggerType == "INTERVAL" }
                .forEach { AutomationExecutor(applicationContext).runIfDue(it, "workmanager") }
            return Result.success()
        }
        val entity = KaiDatabase.get(applicationContext).dao().automationById(id)
            ?: return Result.success()
        if (!entity.enabled) return Result.success()
        return runCatching {
            AutomationExecutor(applicationContext).runIfDue(entity, "workmanager")
            Result.success()
        }.getOrElse { Result.retry() }
    }
}
