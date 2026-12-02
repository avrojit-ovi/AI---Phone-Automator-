package com.kai.harness.automation

import com.kai.harness.data.AutomationEntity
import com.kai.harness.i18n.AppLanguage
import com.kai.harness.i18n.Lang
import com.kai.harness.i18n.LangPack
import org.json.JSONArray
import org.json.JSONObject

/** One executable step of an automation. */
sealed class ActionSpec {
    data class Notify(val message: String) : ActionSpec()
    data class OpenApp(val app: String) : ActionSpec()
    data class Tap(val x: Int, val y: Int) : ActionSpec()
    data class Swipe(
        val fromX: Int,
        val fromY: Int,
        val toX: Int,
        val toY: Int,
        val durationMs: Long = 300L
    ) : ActionSpec()

    data class TypeText(val text: String) : ActionSpec()
    data class Key(val key: String) : ActionSpec()
    data class Wait(val ms: Long) : ActionSpec()
    data object Unlock : ActionSpec()

    fun toJson(): JSONObject = when (this) {
        is Notify -> JSONObject().put("type", "NOTIFY").put("message", message)
        is OpenApp -> JSONObject().put("type", "OPEN_APP").put("app", app)
        is Tap -> JSONObject().put("type", "TAP").put("x", x).put("y", y)
        is Swipe -> JSONObject().put("type", "SWIPE").put("fromX", fromX).put("fromY", fromY)
            .put("toX", toX).put("toY", toY).put("durationMs", durationMs)

        is TypeText -> JSONObject().put("type", "TYPE_TEXT").put("text", text)
        is Key -> JSONObject().put("type", "KEY").put("key", key)
        is Wait -> JSONObject().put("type", "WAIT").put("ms", ms)
        Unlock -> JSONObject().put("type", "UNLOCK")
    }

    fun describe(lang: LangPack = Lang.get(AppLanguage.ENGLISH)): String = when (this) {
        is Notify -> lang.f("action.notify", lang.localize(message))
        is OpenApp -> lang.f("action.openApp", AppCatalog.labelOf(app))
        is Tap -> lang.f("action.tap", x, y)
        is Swipe -> lang.f("action.swipe", fromX, fromY, toX, toY)
        is TypeText -> lang.f("action.type", text)
        is Key -> lang.f("action.key", key)
        is Wait -> lang.f("action.wait", ms)
        Unlock -> lang["action.unlock"]
    }

    companion object {
        fun fromJson(json: JSONObject): ActionSpec? = when (json.optString("type").uppercase()) {
            "NOTIFY" -> Notify(json.optString("message", "K.AI Harness"))
            "OPEN_APP" -> OpenApp(json.optString("app", ""))
            "TAP" -> Tap(json.optInt("x"), json.optInt("y"))
            "SWIPE" -> Swipe(
                json.optInt("fromX"), json.optInt("fromY"),
                json.optInt("toX"), json.optInt("toY"),
                json.optLong("durationMs", 300L)
            )

            "TYPE_TEXT" -> TypeText(json.optString("text", ""))
            "KEY" -> Key(json.optString("key", "HOME").uppercase())
            "WAIT" -> Wait(json.optLong("ms", 1000L))
            "UNLOCK" -> Unlock
            else -> null
        }

        fun toJsonList(actions: List<ActionSpec>): String {
            val array = JSONArray()
            actions.forEach { array.put(it.toJson()) }
            return array.toString()
        }

        fun fromJsonList(raw: String): List<ActionSpec> = runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                array.optJSONObject(index)?.let { fromJson(it) }
            }
        }.getOrDefault(emptyList())
    }
}

data class ParsedAutomation(
    val title: String,
    val triggerType: String,
    val hour: Int = -1,
    val minute: Int = 0,
    val intervalMinutes: Int = 0,
    val requiresUnlock: Boolean = false,
    val actions: List<ActionSpec> = emptyList()
) {
    fun triggerLabel(lang: LangPack = Lang.get(AppLanguage.ENGLISH)): String =
        AutomationText.trigger(triggerType, hour, minute, intervalMinutes, lang)
}

/**
 * Names and labels for stored automations. They are generated from the trigger
 * and actions instead of stored as text, so changing the language renames every
 * automation, including ones created before the switch.
 */
object AutomationText {

    fun time(hour: Int, minute: Int): String = "%02d:%02d".format(hour, minute)

    fun trigger(
        triggerType: String,
        hour: Int,
        minute: Int,
        intervalMinutes: Int,
        lang: LangPack
    ): String = when (triggerType) {
        "DAILY" -> lang.f("trigger.daily", time(hour, minute))
        "INTERVAL" -> lang.f("trigger.interval", intervalMinutes)
        "NOW" -> lang["trigger.now"]
        else -> lang.f("trigger.once", time(hour, minute))
    }

    fun title(
        triggerType: String,
        hour: Int,
        minute: Int,
        intervalMinutes: Int,
        actions: List<ActionSpec>,
        lang: LangPack
    ): String = trigger(triggerType, hour, minute, intervalMinutes, lang) + " · " +
        actions.firstOrNull()?.describe(lang).orEmpty().take(60)
}

fun AutomationEntity.triggerLabel(lang: LangPack): String =
    AutomationText.trigger(triggerType, hour, minute, intervalMinutes, lang)

private fun AutomationEntity.automationTitle(lang: LangPack): String = AutomationText.title(
    triggerType, hour, minute, intervalMinutes, ActionSpec.fromJsonList(actionJson), lang
)

/** Generated names follow the selected language; a name the user typed is kept. */
fun AutomationEntity.displayTitle(lang: LangPack): String {
    if (title.isBlank()) return automationTitle(lang)
    val generated = listOf(
        automationTitle(Lang.get(AppLanguage.ENGLISH)),
        automationTitle(Lang.get(AppLanguage.BANGLA))
    )
    return if (title in generated) automationTitle(lang) else title
}

/** Known chat apps so the assistant can resolve "whatsapp" style names. */
object AppCatalog {
    data class Alias(val key: String, val label: String, val packages: List<String>)

    val aliases: List<Alias> = listOf(
        Alias("whatsapp", "WhatsApp", listOf("com.whatsapp")),
        Alias("whatsapp_business", "WhatsApp Business", listOf("com.whatsapp.w4b")),
        Alias("telegram", "Telegram", listOf("org.telegram.messenger", "org.thunderdog.challegram")),
        Alias("messenger", "Messenger", listOf("com.facebook.orca")),
        Alias("sms", "SMS / Messages", listOf("com.google.android.apps.messaging", "com.samsung.android.messaging", "com.android.mms")),
        Alias("facebook", "Facebook", listOf("com.facebook.katana")),
        Alias("instagram", "Instagram", listOf("com.instagram.android")),
        Alias("youtube", "YouTube", listOf("com.google.android.youtube")),
        Alias("chrome", "Chrome", listOf("com.android.chrome")),
        Alias("gmail", "Gmail", listOf("com.google.android.gm")),
        Alias("camera", "Camera", listOf("com.google.android.GoogleCamera", "com.android.camera", "com.samsung.android.camera")),
        Alias("settings", "Settings", listOf("com.android.settings")),
        Alias("spotify", "Spotify", listOf("com.spotify.music")),
        Alias("phone", "Phone", listOf("com.google.android.dialer", "com.android.dialer", "com.samsung.android.dialer"))
    )

    val chatPackages: List<String> = listOf(
        "com.whatsapp",
        "com.whatsapp.w4b",
        "com.facebook.orca",
        "org.telegram.messenger",
        "com.google.android.apps.messaging",
        "com.samsung.android.messaging",
        "com.android.mms"
    )

    /** Chat apps offered in the auto-reply screen (one row per app). */
    val messagingAliases: List<Alias> =
        aliases.filter { it.key in setOf("whatsapp", "whatsapp_business", "messenger", "telegram", "sms") }

    /** Every package of the messaging apps, used as the default allow-list. */
    val messagingPackages: List<String> = messagingAliases.flatMap { it.packages }

    fun labelOf(key: String): String =
        aliases.firstOrNull { it.key.equals(key, true) }?.label ?: key

    fun match(text: String): String? {
        val lower = text.lowercase()
        return aliases.firstOrNull { alias ->
            lower.contains(alias.key) || lower.contains(alias.label.lowercase()) ||
                extraNames[alias.key].orEmpty().any { lower.contains(it) }
        }?.key
    }

    private val extraNames = mapOf(
        "whatsapp" to listOf("হোয়াটসঅ্যাপ", "হোয়াটসএ্যাপ", "whats app", "watsapp"),
        "telegram" to listOf("টেলিগ্রাম"),
        "messenger" to listOf("মেসেঞ্জার"),
        "sms" to listOf("মেসেজ", "মেসেজিং", "text message"),
        "facebook" to listOf("ফেসবুক"),
        "instagram" to listOf("ইনস্টাগ্রাম", "insta"),
        "youtube" to listOf("ইউটিউব"),
        "gmail" to listOf("জিমেইল", "মেইল"),
        "camera" to listOf("ক্যামেরা"),
        "settings" to listOf("সেটিংস"),
        "spotify" to listOf("স্পটিফাই"),
        "phone" to listOf("ফোন", "ডায়াল")
    )
}
