package com.kai.harness.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Telephony

/**
 * Finds the messaging apps installed on this phone. The auto-reply engine only
 * needs a notification with an inline reply action, so anything detected here
 * can be answered — the fixed catalog is just the starting point.
 */
object MessagingApps {

    data class App(val packageName: String, val label: String)

    private val chatKeywords = listOf(
        "whatsapp", "telegram", "messenger", "signal", "viber", "wechat", "kakao",
        "zalo", "imo", "snapchat", "discord", "slack", "teams", "skype", "threema",
        "element", "session", "wickr", "chomp", "textra", "qksms", "yaata",
        "handcent", "messaging", "message", "android.mms", "sms", "chat", "groupme",
        "voxer", "zangi", "botim", "hala"
    )

    /** System packages whose names contain chat-like words but are not chats. */
    private val ignoredPackages = listOf("cellbroadcast", "emergency", "simtoolkit", "stk")

    fun scan(context: Context): List<App> {
        val pm = context.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = runCatching {
            pm.queryIntentActivities(launcher, PackageManager.MATCH_DISABLED_COMPONENTS)
        }.getOrDefault(emptyList())

        val defaultSms = runCatching { Telephony.Sms.getDefaultSmsPackage(context) }.getOrNull()
        val seen = LinkedHashMap<String, App>()
        resolved.forEach { info ->
            val pkg = info.activityInfo?.packageName ?: return@forEach
            if (pkg == context.packageName || pkg in seen) return@forEach
            val label = runCatching {
                info.loadLabel(pm).toString().ifBlank { pkg }
            }.getOrDefault(pkg)
            if (ignoredPackages.any { pkg.contains(it) }) return@forEach
            val haystack = "$pkg ${label.lowercase()}"
            val looksLikeChat = chatKeywords.any { haystack.contains(it) } || pkg == defaultSms
            if (!looksLikeChat) return@forEach
            seen[pkg] = App(pkg, label)
        }
        return seen.values.sortedBy { it.label.lowercase() }
    }
}
