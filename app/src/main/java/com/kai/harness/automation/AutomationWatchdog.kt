package com.kai.harness.automation

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/**
 * Quarter-hourly safety net: reschedules every automation and runs any whose due
 * time was missed, so a throttled alarm does not mean a lost automation.
 */
class AutomationWatchdog(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = runCatching {
        AutomationScheduler(applicationContext).rescheduleAll()
        Result.success()
    }.getOrElse { Result.retry() }
}
