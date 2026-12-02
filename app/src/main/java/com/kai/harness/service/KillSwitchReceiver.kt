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

/** One-tap kill switch: stops every automation and auto-reply immediately. */
class KillSwitchReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_TOGGLE) return
        val appContext = context.applicationContext
        val settings = SettingsRepository.get(appContext)
        val enabled = !settings.snapshot().killSwitch
        settings.setKillSwitch(enabled)

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val lang = Lang.get(settings.snapshot().language)
                val scheduler = AutomationScheduler(appContext)
                if (enabled) {
                    scheduler.cancelAll()
                } else {
                    scheduler.rescheduleAll()
                }
                if (!enabled) {
                    runCatching { HarnessForegroundService.start(appContext) }
                }
                KaiDatabase.get(appContext).dao().insertLog(
                    ActionLogEntity(
                        kind = "SYSTEM",
                        title = if (enabled) lang["log.killSwitch.on"] else lang["log.killSwitch.off"],
                        detail = if (enabled) lang["log.killSwitch.onDesc"] else lang["log.killSwitch.offDesc"],
                        success = true
                    )
                )
                HarnessForegroundService.refresh(appContext)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_TOGGLE = "com.kai.harness.TOGGLE_KILL_SWITCH"
    }
}
