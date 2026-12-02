package com.kai.harness.ai

import com.kai.harness.automation.ActionSpec
import com.kai.harness.automation.AppCatalog
import com.kai.harness.automation.AutomationText
import com.kai.harness.automation.ParsedAutomation
import com.kai.harness.i18n.AppLanguage
import com.kai.harness.i18n.Lang
import com.kai.harness.i18n.LangPack
import java.util.Calendar

/**
 * Fully offline command understanding. Works without any API key so the app is
 * useful from the very first launch, and it also backstops online models.
 */
object CommandParser {

    private val banglaDigits = mapOf(
        '০' to '0', '১' to '1', '২' to '2', '৩' to '3', '৪' to '4',
        '৫' to '5', '৬' to '6', '৭' to '7', '৮' to '8', '৯' to '9'
    )

    fun normalizeDigits(input: String): String =
        input.map { banglaDigits[it] ?: it }.joinToString("")

    private val timeWithColon = Regex("(\\d{1,2})[:.]\\s*(\\d{2})")
    private val timeWithTa = Regex("(\\d{1,2})\\s*(টা|টায়|টার|টাতেই|tay|tar|ta\\b)")
    private val timeAt = Regex("\\bat\\s+(\\d{1,2})\\b")

    private data class Period(val words: List<String>, val pm: Boolean)

    private val periods = listOf(
        Period(listOf("সকাল", "সকালে", "sokal", "sokale", "morning"), false),
        Period(listOf("দুপুর", "dupur", "noon"), true),
        Period(listOf("বিকাল", "বিকেল", "bikal", "bikel", "afternoon"), true),
        Period(listOf("সন্ধ্যা", "সন্ধ্যে", "sondha", "shondha", "evening"), true),
        Period(listOf("রাত", "রাতে", "raat", "rate", "night"), true)
    )

    private data class TimeMatch(val hour: Int, val minute: Int)

    private fun findTime(text: String): TimeMatch? {
        val lower = normalizeDigits(text).lowercase()

        timeWithColon.find(lower)?.let { match ->
            var hour = match.groupValues[1].toIntOrNull() ?: return@let
            val minute = match.groupValues[2].toIntOrNull() ?: 0
            val period = periods.firstOrNull { p -> p.words.any { lower.contains(it) } }
            if (period != null) hour = applyPeriod(hour, period.pm, lower)
            return TimeMatch(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
        }

        val numberMatch = timeWithTa.find(lower) ?: timeAt.find(lower)
        if (numberMatch != null) {
            var hour = numberMatch.groupValues[1].toIntOrNull() ?: return null
            val period = periods.firstOrNull { p -> p.words.any { lower.contains(it) } }
            if (period != null) {
                hour = applyPeriod(hour, period.pm, lower)
            } else if (hour in 1..7 && (lower.contains("ঘুম") || lower.contains("wake"))) {
                hour += 12
            }
            return TimeMatch(hour.coerceIn(0, 23), 0)
        }
        return null
    }

    private fun applyPeriod(hour: Int, pm: Boolean, text: String): Int {
        if (!pm) return if (hour == 12) 0 else hour
        if (hour == 12 && (text.contains("রাত") || text.contains("raat"))) return 0
        return if (hour in 1..11) hour + 12 else hour
    }

    private val dailyWords = listOf(
        "প্রতিদিন", "প্রতিদিনই", "রোজ", "daily", "everyday", "every day", "প্রতি দিন", "pratidin", "protidin"
    )
    private val intervalMinute = Regex("(প্রতি|every)\\s*(\\d{1,3})\\s*(মিনিট|minute|min|মিনিটে|minutes)")
    private val intervalHour = Regex("(প্রতি|every)\\s*(\\d{1,2})\\s*(ঘন্টা|ঘণ্টা|hour|hours|ঘন্টায়|ঘণ্টায়)")

    private val wakeWords = listOf(
        "জাগা", "জাগাও", "জাগিয়ে", "ঘুম থেকে", "উঠতে", "অ্যালার্ম", "alarm", "wake", "উঠানো", "জাগাবে"
    )
    private val unlockWords = listOf("আনলক", "unlock", "লক খুলে", "পিন দিয়ে")
    private val typeWords = listOf(
        "টাইপ", "type", "লিখে দাও", "লিখো", "লিখে", "type koro", "lekho",
        "পাঠিয়ে দাও"
    )

    fun looksLikeAutomation(raw: String): Boolean {
        val text = normalizeDigits(raw).lowercase()
        val hasTime = findTime(raw) != null || intervalMinute.containsMatchIn(text) || intervalHour.containsMatchIn(text)
        val hasImmediateAction = wakeWords.any { text.contains(it) } ||
            AppCatalog.match(text) != null ||
            typeWords.any { text.contains(it) }
        val hasAction = hasImmediateAction ||
            text.contains("অটোমেশন") || text.contains("automation") ||
            text.contains("সোয়াইপ") || text.contains("swipe") || text.contains("ট্যাপ") || text.contains("tap")
        // No time mentioned + a real action ("open WhatsApp", "type hi") means:
        // do it right now, not as a scheduled automation.
        return hasAction && (hasTime || hasImmediateAction)
    }

    fun parse(raw: String, lang: LangPack = Lang.get(AppLanguage.ENGLISH)): ParsedAutomation? {
        if (!looksLikeAutomation(raw)) return null
        val text = normalizeDigits(raw).lowercase()

        var trigger = "ONCE"
        var hour = -1
        var minute = 0
        var interval = 0

        intervalMinute.find(text)?.let { match ->
            trigger = "INTERVAL"
            interval = match.groupValues[2].toIntOrNull() ?: 30
        }
        if (trigger == "ONCE") {
            intervalHour.find(text)?.let { match ->
                trigger = "INTERVAL"
                interval = (match.groupValues[2].toIntOrNull() ?: 1) * 60
            }
        }

        val time = findTime(raw)
        if (trigger != "INTERVAL") {
            if (time != null) {
                hour = time.hour
                minute = time.minute
                trigger = if (dailyWords.any { text.contains(it) }) "DAILY" else "ONCE"
            } else {
                trigger = "NOW"
            }
        }

        val actions = mutableListOf<ActionSpec>()
        val wantsWake = wakeWords.any { text.contains(it) }
        val appKey = AppCatalog.match(text)
        val wantsUnlock = unlockWords.any { text.contains(it) }

        when {
            wantsWake -> {
                actions += ActionSpec.Notify(wakeMessage(text, lang))
                if (wantsUnlock) actions += ActionSpec.Unlock
            }

            appKey != null -> {
                if (wantsUnlock) actions += ActionSpec.Unlock
                actions += ActionSpec.OpenApp(appKey)
                // "open WhatsApp and type 'hi'" / "send hi on WhatsApp": type after opening.
                val payload = if (typeWords.any { text.contains(it) }) extractTypedText(raw) else ""
                if (payload.isNotBlank()) {
                    actions += ActionSpec.Wait(1500)
                    actions += ActionSpec.TypeText(payload)
                }
            }

            typeWords.any { text.contains(it) } -> {
                val payload = extractTypedText(raw)
                if (payload.isNotBlank()) {
                    if (wantsUnlock) actions += ActionSpec.Unlock
                    actions += ActionSpec.TypeText(payload)
                }
            }
        }

        if (actions.isEmpty()) {
            actions += ActionSpec.Notify(lang["engine.defaultReminder"])
        }

        return ParsedAutomation(
            title = AutomationText.title(trigger, hour, minute, interval, actions, lang),
            triggerType = trigger,
            hour = hour,
            minute = minute,
            intervalMinutes = interval,
            requiresUnlock = wantsUnlock,
            actions = actions
        )
    }

    private fun wakeMessage(text: String, lang: LangPack): String = when {
        text.contains("নামাজ") || text.contains("namaz") || text.contains("prayer") -> lang["engine.wakePrayer"]
        text.contains("অফিস") || text.contains("office") -> lang["engine.wakeOffice"]
        else -> lang["engine.wakeMorning"]
    }

    private fun extractTypedText(raw: String): String {
        val quoted = Regex("[\"“”'](.+?)[\"“”']").find(raw)
        if (quoted != null) return quoted.groupValues[1].trim()
        val colon = raw.indexOf(':')
        if (colon >= 0 && colon < raw.length - 1) return raw.substring(colon + 1).trim()
        val after = Regex("(?i)(type|টাইপ|লিখে দাও|লিখো|lekho|পাঠাও|send)\\s+(.+)").find(raw)
        return after?.groupValues?.get(2)?.trim().orEmpty()
    }

    fun nextRunMillis(trigger: String, hour: Int, minute: Int, intervalMinutes: Int): Long {
        val calendar = Calendar.getInstance()
        return when (trigger) {
            "INTERVAL" -> System.currentTimeMillis() + (intervalMinutes.coerceAtLeast(1) * 60_000L)
            else -> {
                calendar.set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
                calendar.set(Calendar.MINUTE, minute.coerceIn(0, 59))
                calendar.set(Calendar.SECOND, 0)
                calendar.set(Calendar.MILLISECOND, 0)
                if (calendar.timeInMillis <= System.currentTimeMillis() + 1000) {
                    calendar.add(Calendar.DAY_OF_YEAR, 1)
                }
                calendar.timeInMillis
            }
        }
    }
}
