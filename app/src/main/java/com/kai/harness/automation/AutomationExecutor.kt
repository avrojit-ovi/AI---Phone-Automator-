package com.kai.harness.automation

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.kai.harness.data.ActionLogEntity
import com.kai.harness.data.AutomationEntity
import com.kai.harness.data.KaiDatabase
import com.kai.harness.data.SettingsRepository
import com.kai.harness.i18n.Lang
import com.kai.harness.i18n.LangPack
import com.kai.harness.service.KaiAccessibilityService
import com.kai.harness.service.NotificationHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Executes one automation, from alarms, workers or manual "run now". */
class AutomationExecutor(private val context: Context) {

    private val settings = SettingsRepository.get(context)
    private val dao = KaiDatabase.get(context).dao()

    /**
     * Scheduled entry point (alarm / worker / catch-up): atomically claims the
     * due time first, so overlapping triggers run it at most once.
     */
    suspend fun runIfDue(entity: AutomationEntity, source: String = "alarm"): Boolean =
        withContext(Dispatchers.IO) {
            val fresh = dao.automationById(entity.id) ?: return@withContext false
            if (!fresh.enabled) return@withContext false
            if (fresh.nextRunAt > 0) {
                val claimed = dao.claimRun(fresh.id, fresh.nextRunAt, System.currentTimeMillis())
                if (claimed == 0) return@withContext false
            }
            run(fresh, source)
        }

    suspend fun run(entity: AutomationEntity, source: String = "alarm"): Boolean = withContext(Dispatchers.IO) {
        val snapshot = settings.snapshot()
        val lang = Lang.get(snapshot.language)

        if (snapshot.killSwitch) {
            dao.insertLog(
                ActionLogEntity(
                    kind = "AUTOMATION",
                    title = entity.displayTitle(lang),
                    detail = lang["log.automation.blocked"],
                    success = false
                )
            )
            return@withContext false
        }

        val actions = ActionSpec.fromJsonList(entity.actionJson)
        val details = mutableListOf<String>()
        var success = true

        if (entity.requiresUnlock && KaiAccessibilityService.isLocked()) {
            val pin = settings.pin()
            val unlocked = if (snapshot.unlockEnabled && pin.isNotBlank()) {
                KaiAccessibilityService.unlock(pin)
            } else {
                false
            }
            if (!unlocked) {
                success = false
                details += lang["log.automation.unlockFailed"]
            } else {
                details += lang["log.automation.unlocked"]
            }
        }

        for (action in actions) {
            val ok = perform(action, entity, lang)
            details += "${action.describe(lang)} → ${if (ok) lang["log.automation.ok"] else lang["log.automation.failed"]}"
            if (!ok) success = false
        }

        dao.insertLog(
            ActionLogEntity(
                kind = "AUTOMATION",
                title = entity.displayTitle(lang),
                detail = "[$source] " + details.joinToString(" | "),
                success = success
            )
        )

        val refreshed = dao.automationById(entity.id)
        if (refreshed != null) {
            val now = System.currentTimeMillis()
            val updated = when (entity.triggerType) {
                "NOW", "ONCE" -> refreshed.copy(enabled = false, lastRunAt = now, nextRunAt = 0L)
                "INTERVAL" -> refreshed.copy(
                    lastRunAt = now,
                    nextRunAt = now + entity.intervalMinutes.coerceAtLeast(15) * 60_000L
                )
                else -> refreshed.copy(
                    lastRunAt = now,
                    nextRunAt = com.kai.harness.ai.CommandParser.nextRunMillis(
                        entity.triggerType, entity.hour, entity.minute, entity.intervalMinutes
                    )
                )
            }
            dao.updateAutomation(updated)
        }
        success
    }

    private suspend fun perform(action: ActionSpec, entity: AutomationEntity, lang: LangPack): Boolean {
        return when (action) {
            is ActionSpec.Notify -> {
                NotificationHelper.showAutomationNotification(
                    context,
                    (System.currentTimeMillis() % 100000).toInt() + 3000,
                    entity.displayTitle(lang),
                    lang.localize(action.message)
                )
                true
            }

            is ActionSpec.OpenApp -> {
                val pkg = resolvePackage(action.app)
                if (pkg == null) {
                    false
                } else {
                    val ok = KaiAccessibilityService.openApp(pkg)
                    delay(1200)
                    ok
                }
            }

            is ActionSpec.Tap -> KaiAccessibilityService.tap(action.x, action.y)
            is ActionSpec.Swipe -> KaiAccessibilityService.swipe(
                action.fromX, action.fromY, action.toX, action.toY, action.durationMs
            )

            is ActionSpec.TypeText -> KaiAccessibilityService.typeText(action.text)
            is ActionSpec.Key -> KaiAccessibilityService.pressKey(action.key)
            is ActionSpec.Wait -> {
                delay(action.ms.coerceIn(0, 30_000))
                true
            }

            ActionSpec.Unlock -> {
                val pin = settings.pin()
                if (pin.isBlank() || !settings.snapshot().unlockEnabled) {
                    false
                } else {
                    KaiAccessibilityService.unlock(pin)
                }
            }
        }
    }

    private fun resolvePackage(key: String): String? {
        if (key.isBlank()) return null
        if (key.contains('.')) return key
        val alias = AppCatalog.aliases.firstOrNull { it.key.equals(key, true) }
        if (alias != null) {
            alias.packages.firstOrNull { isInstalled(it) }?.let { return it }
        }
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val pm = context.packageManager
        val apps = pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
        val wanted = AppCatalog.labelOf(key).lowercase()
        return apps.firstOrNull {
            val label = it.loadLabel(pm).toString().lowercase()
            label.contains(wanted) || it.activityInfo.packageName.contains(key.lowercase())
        }?.activityInfo?.packageName
    }

    private fun isInstalled(pkg: String): Boolean = runCatching {
        context.packageManager.getPackageInfo(pkg, 0)
        true
    }.getOrDefault(false)
}
