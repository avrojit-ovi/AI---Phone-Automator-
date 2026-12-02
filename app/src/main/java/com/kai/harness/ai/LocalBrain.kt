package com.kai.harness.ai

import com.kai.harness.automation.ActionSpec
import com.kai.harness.automation.ParsedAutomation
import com.kai.harness.i18n.AppLanguage
import com.kai.harness.i18n.Lang
import com.kai.harness.i18n.LangPack
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Offline assistant used when no API key is configured or the network fails. */
object LocalBrain {

    data class Answer(val text: String, val automation: ParsedAutomation? = null, val usedOffline: Boolean = true)

    fun respond(userText: String, lang: LangPack = Lang.get(AppLanguage.ENGLISH)): Answer {
        val automation = CommandParser.parse(userText, lang)
        if (automation != null) {
            val detail = automation.actions.joinToString(", ") { it.describe(lang) }
            return Answer(
                text = lang.f("engine.automationCreated", automation.triggerLabel(lang), detail),
                automation = automation
            )
        }

        val text = userText.lowercase()
        val locale = if (lang.language == AppLanguage.BANGLA) Locale.forLanguageTag("bn-BD") else Locale.ENGLISH
        val reply = when {
            containsAny(text, "হ্যালো", "হাই", "hello", "hi", "সালাম", "assalamu", "salam", "hey") ->
                lang["engine.greeting"]

            containsAny(text, "তুমি কে", "কে তুমি", "your name", "who are you", "তোমার নাম", "yourself") ->
                lang["engine.identity"]

            containsAny(text, "কী করতে পারো", "কি করতে পারো", "what can you do", "সাহায্য", "help", "capabilities") ->
                lang["engine.capabilities"]

            containsAny(text, "কয়টা বাজে", "সময় কত", "what time", "time koto", "current time") ->
                lang.f("engine.time", SimpleDateFormat("hh:mm a", locale).format(Date()))

            containsAny(text, "আজ কী বার", "আজকের তারিখ", "date", "আজ কি বার", "today") ->
                lang.f("engine.date", SimpleDateFormat("EEEE, d MMMM yyyy", locale).format(Date()))

            containsAny(text, "নোটিফিকেশন", "notification", "notif") ->
                lang["engine.notifications"]

            containsAny(text, "api key", "কী দিয়ে", "gemini", "groq", "openrouter") ->
                lang["engine.apiKey"]

            containsAny(text, "ধন্যবাদ", "thanks", "thank you") ->
                lang["engine.thanks"]

            else -> lang["engine.fallback"]
        }
        return Answer(reply)
    }

    private fun containsAny(text: String, vararg needles: String): Boolean =
        needles.any { text.contains(it) }

    /** Parses the strict JSON contract requested from online models. */
    fun parseModelOutput(
        raw: String,
        lang: LangPack = Lang.get(AppLanguage.ENGLISH)
    ): Answer {
        val jsonText = extractJsonObject(raw) ?: return Answer(raw.trim())
        return runCatching {
            val obj = JSONObject(jsonText)
            val reply = obj.optString("reply").ifBlank { raw.trim() }
            val automationJson = obj.optJSONObject("automation")
            val automation = automationJson?.let { parseAutomation(it, reply, lang) }
            Answer(reply, automation, usedOffline = false)
        }.getOrElse { Answer(raw.trim(), usedOffline = false) }
    }

    private fun parseAutomation(obj: JSONObject, reply: String, lang: LangPack): ParsedAutomation? {
        val trigger = obj.optJSONObject("trigger")
        val type = trigger?.optString("type", "ONCE")?.uppercase() ?: "ONCE"
        val hour = trigger?.optInt("hour", -1) ?: -1
        val minute = trigger?.optInt("minute", 0) ?: 0
        val interval = trigger?.optInt("intervalMinutes", 0) ?: 0
        if (type != "NOW" && type != "INTERVAL" && hour < 0) return null
        if (type == "INTERVAL" && interval <= 0) return null

        val actions = mutableListOf<ActionSpec>()
        val array = obj.optJSONArray("actions")
        if (array != null) {
            for (index in 0 until array.length()) {
                array.optJSONObject(index)?.let { ActionSpec.fromJson(it)?.let(actions::add) }
            }
        }
        if (actions.isEmpty()) actions += ActionSpec.Notify(reply.take(120))

        return ParsedAutomation(
            title = obj.optString("title").ifBlank { "AI" }.take(60),
            triggerType = type,
            hour = hour,
            minute = minute,
            intervalMinutes = interval,
            requiresUnlock = obj.optBoolean("requiresUnlock", false),
            actions = actions
        )
    }

    private fun extractJsonObject(raw: String): String? {
        val start = raw.indexOf('{')
        if (start < 0) return null
        var depth = 0
        for (index in start until raw.length) {
            when (raw[index]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return raw.substring(start, index + 1)
                }
            }
            Unit
        }
        return null
    }
}
