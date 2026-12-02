package com.kai.harness.service

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import com.kai.harness.data.ActionLogEntity
import com.kai.harness.data.KaiDatabase
import com.kai.harness.data.SettingsRepository
import com.kai.harness.i18n.Lang
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Device admin is only used to lock the screen and survive vendor task killers. */
class KaiDeviceAdminReceiver : DeviceAdminReceiver() {

    override fun onEnabled(context: Context, intent: Intent) {
        log(context, true)
    }

    override fun onDisabled(context: Context, intent: Intent) {
        log(context, false)
    }

    private fun log(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                val lang = Lang.get(SettingsRepository.get(appContext).snapshot().language)
                KaiDatabase.get(appContext).dao().insertLog(
                    ActionLogEntity(
                        kind = "PERMISSION",
                        title = lang[if (enabled) "log.admin.enabled" else "log.admin.disabled"],
                        detail = lang["log.admin.detail"],
                        success = enabled
                    )
                )
            }
        }
    }
}
