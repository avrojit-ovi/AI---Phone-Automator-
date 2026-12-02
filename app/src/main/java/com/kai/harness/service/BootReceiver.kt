package com.kai.harness.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.kai.harness.automation.AutomationScheduler
import com.kai.harness.data.ActionLogEntity
import com.kai.harness.data.KaiDatabase
import com.kai.harness.data.SettingsRepository
import com.kai.harness.i18n.Lang
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Restarts the harness after reboot / app update. */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) return

        val appContext = context.applicationContext
        val settings = SettingsRepository.get(appContext)
        if (!settings.snapshot().killSwitch) {
            runCatching { HarnessForegroundService.start(appContext) }
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                AutomationScheduler(appContext).rescheduleAll()
                val lang = Lang.get(settings.snapshot().language)
                KaiDatabase.get(appContext).dao().insertLog(
                    ActionLogEntity(
                        kind = "SYSTEM",
                        title = lang["log.boot.title"],
                        detail = lang["log.boot.detail"],
                        success = true
                    )
                )
            } finally {
                pending.finish()
            }
        }
    }
}
