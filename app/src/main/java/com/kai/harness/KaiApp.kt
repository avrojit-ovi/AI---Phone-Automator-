package com.kai.harness

import android.app.Application
import com.kai.harness.automation.AutomationScheduler
import com.kai.harness.data.SettingsRepository
import com.kai.harness.service.HarnessForegroundService
import com.kai.harness.service.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class KaiApp : Application() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.createChannels(this)
        val settings = SettingsRepository.get(this)
        if (settings.snapshot().onboarded && !settings.snapshot().killSwitch) {
            runCatching { HarnessForegroundService.start(this) }
        }
        scope.launch {
            runCatching { AutomationScheduler(this@KaiApp).rescheduleAll() }
        }
        runCatching { AutomationScheduler(this).ensureWatchdog() }
    }
}
