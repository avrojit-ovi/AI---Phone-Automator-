package com.kai.harness.automation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.kai.harness.data.ActionLogEntity
import com.kai.harness.data.KaiDatabase
import com.kai.harness.data.SettingsRepository
import com.kai.harness.i18n.Lang
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Fires for exact daily/once automations, works while the phone is locked. */
class AutomationAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(EXTRA_AUTOMATION_ID, -1L)
        if (id <= 0) return
        val pending = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val dao = KaiDatabase.get(appContext).dao()
                val entity = dao.automationById(id) ?: return@launch
                if (!entity.enabled) return@launch
                AutomationExecutor(appContext).runIfDue(entity, "alarm")
                if (entity.triggerType == "DAILY") {
                    val refreshed = dao.automationById(id)
                    if (refreshed != null && refreshed.enabled) {
                        AutomationScheduler(appContext).schedule(refreshed)
                    }
                }
            } catch (t: Throwable) {
                val lang = Lang.get(SettingsRepository.get(appContext).snapshot().language)
                runCatching {
                    KaiDatabase.get(appContext).dao().insertLog(
                        ActionLogEntity(
                            kind = "SYSTEM",
                            title = lang.f("log.system.error", id),
                            detail = t.message ?: t.javaClass.simpleName,
                            success = false
                        )
                    )
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_RUN = "com.kai.harness.RUN_AUTOMATION"
        const val EXTRA_AUTOMATION_ID = "automation_id"
    }
}
