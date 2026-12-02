package com.kai.harness.i18n

import androidx.compose.runtime.staticCompositionLocalOf

enum class AppLanguage(val id: String, val nativeLabel: String) {
    ENGLISH("en", "English"),
    BANGLA("bn", "বাংলা");

    companion object {
        fun fromId(id: String?): AppLanguage = entries.firstOrNull { it.id == id } ?: ENGLISH
    }
}

/** Resolves UI/engine text for one language, falling back to English. */
class LangPack(
    val language: AppLanguage,
    private val catalogs: Map<AppLanguage, Map<String, String>>
) {
    private val strings: Map<String, String> get() = catalogs[language].orEmpty()
    private val fallback: Map<String, String> get() = catalogs[AppLanguage.ENGLISH].orEmpty()

    operator fun get(key: String): String = strings[key] ?: fallback[key] ?: key

    fun f(key: String, vararg args: Any?): String =
        runCatching { String.format(get(key), *args) }.getOrDefault(get(key))

    /**
     * Re-renders text the app generated in another language (stored automation
     * names, old log lines) with the current language. Text the user wrote is
     * returned unchanged.
     */
    fun localize(text: String): String {
        if (text.isBlank()) return text
        exact[text]?.let { return get(it) }
        render(text)?.let { return it }

        val glue = COMPOSED.firstOrNull { text.contains(it) }
        if (glue != null) return text.split(glue).joinToString(glue) { localize(it) }

        val arrow = text.lastIndexOf(ARROW)
        if (arrow > 0) {
            return localize(text.substring(0, arrow)) + ARROW + localize(text.substring(arrow + ARROW.length))
        }

        val tag = TAG_PREFIX.find(text)
        if (tag != null && tag.range.last + 1 < text.length) {
            return tag.value + localize(text.substring(tag.range.last + 1))
        }
        return text
    }

    /** Matches a parameterized catalogue value and reformats it in this language. */
    private fun render(text: String): String? {
        for (template in templates) {
            val match = template.regex.matchEntire(text) ?: continue
            val values = match.groupValues.drop(1)
            // A placeholder must not swallow the rest of a composed line such
            // as "Daily 08:00 · Open app: Settings"; that line is split instead.
            if (values.any { value -> COMPOSED.any { value.contains(it) } }) continue
            val args: List<Any> = values.mapIndexed { index, raw ->
                if (template.numeric[index]) raw.toIntOrNull() ?: 0 else raw
            }
            return f(template.key, *args.toTypedArray())
        }
        return null
    }

    private class Template(
        val key: String,
        val regex: Regex,
        val numeric: List<Boolean>,
        val specificity: Int
    )

    /**
     * Catalogue value -> key, for text without placeholders. A few values are
     * shared by two keys, so log keys win: this lookup is mostly used on logs.
     */
    private val exact: Map<String, String> by lazy {
        buildMap {
            for (logKeys in listOf(false, true)) {
                catalogs.values.forEach { catalog ->
                    catalog.forEach { (key, value) ->
                        if (value.isNotBlank() && '%' !in value && key.startsWith("log.") == logKeys) {
                            put(value, key)
                        }
                    }
                }
            }
        }
    }

    /** Catalogue values with %s / %d, most specific first. */
    private val templates: List<Template> by lazy {
        val found = mutableListOf<Template>()
        catalogs.values.forEach { catalog ->
            catalog.forEach { (key, value) ->
                val template = if ('%' in value) buildTemplate(key, value) else null
                if (template != null && found.none { it.key == key && it.regex.pattern == template.regex.pattern }) {
                    found += template
                }
            }
        }
        found.sortedByDescending { it.specificity }
    }

    private fun buildTemplate(key: String, template: String): Template? {
        val pattern = StringBuilder("^")
        val numeric = mutableListOf<Boolean>()
        var literalStart = 0
        var index = 0
        while (index < template.length) {
            val placeholder = template.getOrNull(index + 1)
            if (template[index] == '%' && (placeholder == 's' || placeholder == 'd')) {
                pattern.append(Regex.escape(template.substring(literalStart, index)))
                pattern.append(if (placeholder == 'd') "(\\d+)" else "([\\s\\S]+?)")
                numeric += placeholder == 'd'
                index += 2
                literalStart = index
            } else {
                index++
            }
        }
        pattern.append(Regex.escape(template.substring(literalStart))).append('$')
        return Template(key, Regex(pattern.toString()), numeric, template.length)
    }

    private companion object {
        const val ARROW = " → "
        val COMPOSED = listOf(" | ", " · ")
        val TAG_PREFIX = Regex("^\\[[^\\]]+]\\s*")
    }
}

object Lang {

    private val english: Map<String, String> = mapOf(
        // navigation / common
        "tab.chat" to "Chat",
        "tab.automations" to "Automations",
        "tab.autoreply" to "Auto-reply",
        "tab.settings" to "Settings",
        "common.free" to "Free",
        "common.active" to "Active",
        "common.allOff" to "All off",
        "common.save" to "Save",
        "common.cancel" to "Cancel",
        "common.delete" to "Delete",
        "common.edit" to "Edit",
        "common.runNow" to "Run now",
        "common.send" to "Send",
        "common.message" to "Message",
        "common.never" to "Never run yet",

        // chat
        "chat.empty.title" to "I'm your phone assistant",
        "chat.empty.subtitle" to "Speak in English, Bangla or Banglish — I'll act and build automations.",
        "chat.tip" to "Tip: grant Accessibility and Notification access so I can act on my own.",
        "chat.permissionSetup" to "Permission setup",
        "chat.input.placeholder" to "Type in English, Bangla or Banglish…",
        "chat.chats" to "Chats",
        "chat.newChat" to "New chat",
        "chat.deleteChat" to "Delete this chat",
        "chat.attach" to "Attach",
        "chat.attachPhoto" to "Photo or video",
        "chat.attachFile" to "Any file",
        "chat.attachmentRemove" to "Remove attachment",
        "chat.attachmentTooBig" to "Couldn't attach that file (empty or over 25 MB).",
        "chat.localBrain" to "Local brain",
        "chat.system" to "System",
        "chat.suggestion1" to "Wake me up every day at 8 am",
        "chat.suggestion2" to "Open WhatsApp every day at 9 am",
        "chat.suggestion3" to "What can you do?",
        "chat.suggestion4" to "Remind me to drink water every 30 minutes",
        "chat.killSwitchMessage" to "Kill switch is on — automations and auto-replies are stopped. Turn it off with the power button above.",
        "chat.offlineSuffix" to "\n\n⚠️ Online model: %s\nAnswered with the local brain.",
        "chat.autoReply" to "Auto-reply",
        "chat.pendingReply" to "Waiting for your answer to %s — the message below gets your reply.",
        "chat.pendingReplyCancel" to "Cancel",
        "chat.modelError.auth" to "The API key was rejected. Check it in Settings → AI model.",
        "chat.modelError.model" to "\"%s\" is no longer available on this provider. Pick another model in Settings → AI model.",
        "chat.modelError.rate" to "The provider is limiting requests right now. Try again in a minute.",
        "chat.modelError.quota" to "This API key has run out of credit.",
        "chat.modelError.empty" to "The model sent an empty answer. Try again.",
        "chat.modelError.network" to "Couldn't reach the provider — check your internet connection.",
        "chat.modelError.generic" to "%s",

        // automations
        "automations.title" to "Automations",
        "automations.count" to "%d saved · say it in chat to build a new one",
        "automations.killSwitchWarning" to "Kill switch is on — no automation will run. Turn it off on the Chat screen.",
        "automations.empty.title" to "No automations yet.",
        "automations.empty.subtitle" to "Write in chat — \"Wake me up every day at 8 am\" — and it is created instantly.",
        "automations.lastRun" to "Last: %s",
        "automations.editTitle" to "Edit automation",
        "automations.name" to "Name",
        "automations.type.daily" to "Daily",
        "automations.type.once" to "Once",
        "automations.type.interval" to "Every N min",
        "automations.hour" to "Hour (0-23)",
        "automations.minute" to "Minute",
        "automations.intervalMinutes" to "Interval in minutes",
        "automations.unlockRow" to "Unlock the screen if locked",
        "automations.actions" to "Actions:",
        "trigger.daily" to "Daily %s",
        "trigger.once" to "Once · %s",
        "trigger.interval" to "Every %d minutes",
        "trigger.now" to "Now",

        // actions
        "action.notify" to "Notification: %s",
        "action.openApp" to "Open app: %s",
        "action.tap" to "Tap (%d, %d)",
        "action.swipe" to "Swipe (%d,%d → %d,%d)",
        "action.type" to "Type: %s",
        "action.key" to "Key: %s",
        "action.wait" to "Wait %dms",
        "action.unlock" to "Unlock screen",

        // auto reply
        "autoreply.title" to "Auto-reply",
        "autoreply.subtitle" to " Replies in your style when notifications arrive. Everything stays on this phone.",
        "autoreply.mode" to "Mode",
        "autoreply.mode.off" to "Off",
        "autoreply.mode.auto" to "Auto",
        "autoreply.mode.approve" to "With approval",
        "autoreply.mode.offDesc" to "Auto-reply is off.",
        "autoreply.mode.autoDesc" to "Sends a reply by itself when a notification arrives.",
        "autoreply.mode.approveDesc" to "Drafts a reply and asks you before sending.",
        "autoreply.noAccess.title" to "Notification access is not granted",
        "autoreply.noAccess.desc" to "Auto-reply needs notification access to work.",
        "autoreply.openSettings" to "Turn on",
        "autoreply.status.on" to "Notification access is on",
        "autoreply.status.listening" to "Listening: messages are read as soon as their notification arrives.",
        "autoreply.status.notListening" to "Access is on, but the listener is not connected. Reopen the app, or turn K.AI Harness off and on in Notification access.",
        "autoreply.lastRead" to "Last message read: %s · \"%s\"",
        "autoreply.mode.offHint" to "Mode is off, so messages are only read, never answered. Choose Auto to answer while you are away from the phone.",
        "autoreply.fallback" to "I'm away from the phone right now — I'll reply as soon as I can.",
        "engine.notifications" to "Yes — with Notification access on (Permissions → Notification access) I read WhatsApp, Telegram, Messenger and SMS notifications as they arrive. On the Auto-reply tab choose Auto and I answer by myself while you are away, or With approval and I ask you first. Everything stays on this phone.",
        "autoreply.apps" to "Which apps get replies",
        "autoreply.recent" to "Recent auto-replies",
        "autoreply.empty" to "No auto-reply yet. Keep a mode enabled above.",
        "autoreply.incoming" to "Incoming: %s",
        "autoreply.outgoing" to "Reply: %s",
        "autoreply.privacy" to "Privacy: message text is only used to write the reply. It is never stored on a server.",
        "autoreply.status.sent" to "Sent",
        "autoreply.status.pending" to "Waiting",
        "autoreply.status.failed" to "Failed",
        "autoreply.status.skipped" to "Cancelled",
        "autoreply.status.asked" to "Asked you",
        "autoreply.status.saved" to "Saved",
        "autoreply.waiting" to "Waiting for your reply in Chat",
        "autoreply.apps.found" to "Messaging apps found on this phone (%d)",
        "autoreply.apps.none" to "No messaging app found. Any app that shows a reply button in its notification will still be answered.",
        "autoreply.apps.rescan" to "Scan the phone again",
        "autoreply.memory" to "Learned replies",
        "autoreply.memory.empty" to "Nothing learned yet. When a message arrives and I don't know your reply, I'll ask you in Chat — whatever you type is saved here and reused.",
        "autoreply.memory.anyone" to "Anyone",
        "autoreply.memory.used" to "used %d×",
        "autoreply.memory.said" to "They said: %s",

        // settings
        "settings.title" to "Settings",
        "settings.language" to "Language",
        "settings.languageDesc" to "Choose the language used across the app. Default: English.",
        "settings.section.ai" to "AI model",
        "settings.model" to "Model",
        "settings.saveModel" to "Save model",
        "settings.apiKey" to "API key",
        "settings.keyPlaceholder" to "Paste your key here",
        "settings.keySaved" to "Saved: %s",
        "settings.saveKey" to "Save key",
        "settings.keySaveFailed" to "The key could not be saved on this phone. Try again.",
        "settings.clear" to "Clear",
        "settings.getKey" to "Get key",
        "settings.localNoKey" to "This model needs no API key — everything runs on the phone.",
        "settings.museUrl" to "Muse / custom base URL",
        "settings.saveUrl" to "Save URL",
        "settings.encryptionNote" to "Keys are encrypted with the Android Keystore and stay on this phone. Nothing is uploaded.",
        "settings.freeGuide.title" to "How to get a free API key",
        "settings.freeGuide.body" to "1. Open aistudio.google.com/apikey in your browser (signs in with your Google account).\n2. Tap \"Create API key\" and copy it.\n3. Pick Gemini above, paste the key and save.\nAlternative: get free keys at console.groq.com/keys or openrouter.ai/keys.",
        "settings.section.security" to "Security",
        "settings.killSwitch" to "Kill switch",
        "settings.killSwitchDesc" to "One tap stops every automation and auto-reply",
        "settings.pin" to "Device PIN",
        "settings.pinSet" to "PIN is saved encrypted",
        "settings.pinUnset" to "Set a PIN to unlock the lock screen",
        "settings.change" to "Change",
        "settings.set" to "Set",
        "settings.unlock" to "Unlock screen automatically",
        "settings.unlockDesc" to "Runs scheduled automations even while locked (needs Device Admin + PIN)",
        "settings.unlockHint" to "To enable, set a PIN and grant Device Admin.",
        "settings.section.permissions" to "Permissions",
        "settings.section.logs" to "Logs and data",
        "settings.viewLogs" to "All logs",
        "settings.clearChat" to "Clear chat",
        "settings.clearLogs" to "Clear logs",
        "settings.section.privacy" to "Privacy",
        "settings.privacyBody" to "K.AI Harness has no server. Chats, automations, logs and API keys all live on this phone. Your message is sent only to the AI endpoint you chose. The PIN is never sent anywhere.",
        "settings.pinDialog.title" to "Set a device PIN",
        "settings.pinDialog.label" to "PIN / passcode",
        "settings.pinDialog.desc" to "The PIN is encrypted and stays on this phone; it is only used to unlock the screen for automations.",
        "settings.permission.accessibility" to "Accessibility",
        "settings.permission.notifications" to "Notification access",
        "settings.permission.admin" to "Device Admin",
        "settings.permission.overlay" to "Display over other apps",
        "settings.permission.battery" to "Battery optimisation off",
        "settings.permission.notif" to "Notifications",
        "settings.savedKeys" to "key saved",
        "settings.openPermissionSetup" to "Open permission setup",

        // permissions
        "perm.welcome.title" to "Welcome to K.AI Harness",
        "perm.welcome.desc" to "Your personal phone assistant. Grant the permissions below step by step and I can open apps, tap, type and reply to messages. Chat works even without them.",
        "perm.header.title" to "Permission setup",
        "perm.header.desc" to "A green tick next to a step means it is done. The state refreshes when you come back.",
        "perm.step1.title" to "Accessibility service",
        "perm.step1.desc" to "The most important permission: open apps, tap, swipe, type and enter your PIN on the lock screen. Settings → Installed apps → K.AI Harness → turn on.",
        "perm.step1.action" to "Accessibility settings",
        "perm.step2.title" to "Notification access",
        "perm.step2.desc" to "Reads WhatsApp, Telegram, Messenger and SMS notifications to write auto-replies. Settings → Notification access → K.AI Harness → Allow.",
        "perm.step2.action" to "Notification settings",
        "perm.step3.title" to "Device Admin",
        "perm.step3.desc" to "Runs automations while the phone is locked and can lock the screen. The PIN stays encrypted on your phone.",
        "perm.step3.action" to "Enable Device Admin",
        "perm.step4.title" to "Display over other apps",
        "perm.step4.desc" to "Shows permission or status prompts while an automation runs (optional).",
        "perm.step4.action" to "Overlay settings",
        "perm.step5.title" to "Ignore battery optimisation",
        "perm.step5.desc" to "Keeps automations on time even when the phone sleeps. Tap Allow in the dialog.",
        "perm.step5.action" to "Battery permission",
        "perm.step6.title" to "Show notifications",
        "perm.step6.desc" to "For alarm notifications and auto-reply approvals.",
        "perm.step6.action" to "Allow",
        "perm.status.done" to "Done",
        "perm.status.pending" to "To do",
        "perm.done.start" to "Get started",
        "perm.done.ok" to "Done",
        "perm.footnote" to "You can change any of these later in Settings → Permissions.",

        // logs
        "logs.title" to "Activity log",
        "logs.subtitle" to "Every automation and auto-reply is recorded here",
        "logs.clear" to "Clear",
        "logs.empty" to "No logs yet.",
        "logs.kind.automation" to "Automation",
        "logs.kind.autoreply" to "Auto-reply",
        "logs.kind.chat" to "Chat",
        "logs.kind.permission" to "Permission",
        "logs.kind.system" to "System",

        // engine
        "engine.greeting" to "Hello! I'm K.AI Harness — the AI inside your phone. Tell me what to do and I can also build automations.",
        "engine.identity" to "I'm K.AI Harness, a phone-local AI assistant: I can open apps, tap/swipe/type, auto-reply to notifications and run scheduled automations. All data stays on your phone.",
        "engine.capabilities" to "What I can do:\n• Open apps — \"Open WhatsApp every day at 9 am\"\n• Alarms — \"Wake me up every day at 8 am\"\n• Type / tap / swipe\n• Auto-reply on WhatsApp, Telegram, Messenger, SMS\n\nAdd any API key in Settings for richer conversation.",
        "engine.time" to "It is %s now.",
        "engine.date" to "Today is %s.",
        "engine.thanks" to "You're welcome! Ask me anything else.",
        "engine.apiKey" to "You can paste keys in Settings → AI model. Free keys from Gemini, Groq or OpenRouter are enough. Keys are encrypted with the Keystore and stay on this phone.",
        "engine.fallback" to "I'm running on the local offline brain, so I can't answer this in depth. Add a free API key (Gemini/Groq/OpenRouter) in Settings → AI model for full answers. I can still build automations — e.g. \"Wake me up every day at 8 am\".",
        "engine.replyAsked" to "📩 %s sent: \"%s\"\n\nWhat should I reply? Type it — I'll send it and remember it. (Write \"cancel\" to skip.)",
        "engine.replyLearnedSent" to "Sent it and saved your reply. Next time I'll answer this kind of message on my own.",
        "engine.replyLearnedSaved" to "Saved to memory. The message is no longer on screen, so send it from the app — next time I'll reply on my own.",
        "engine.replyCancelled" to "Okay, cancelled. Nothing was sent.",
        "engine.automationCreated" to "Done! %s — %s is now active. You can change it from the Automations tab.",
        "engine.automationRanNow" to "Done — running now: %s",
        "engine.automationRunFailed" to "I tried to run it now, but it didn't work. Check that Accessibility is on (Permissions) and look in Logs. (%s)",
        "engine.noAutomationToRun" to "There's no saved automation to run yet. Tell me what to do first, like \"Open WhatsApp\".",
        "engine.defaultReminder" to "K.AI Harness reminder",
        "engine.wakeMorning" to "Good morning! Time to wake up.",
        "engine.wakeOffice" to "It's office time — get ready.",
        "engine.wakePrayer" to "It's prayer time — please wake up.",

        // logs written by the engine
        "log.automation.created" to "New automation created",
        "log.automation.updated" to "Automation updated",
        "log.automation.deleted" to "Automation deleted",
        "log.killSwitch.on" to "Kill switch on",
        "log.killSwitch.onDesc" to "All automations and auto-replies stopped",
        "log.killSwitch.off" to "Kill switch off",
        "log.killSwitch.offDesc" to "Automations are active again",
        "log.boot.title" to "Phone restarted",
        "log.boot.detail" to "Automations rescheduled",
        "log.admin.enabled" to "Device Admin enabled",
        "log.admin.disabled" to "Device Admin disabled",
        "log.admin.detail" to "K.AI Harness device admin",
        "log.autoReply.sent" to "Reply sent: %s",
        "log.autoReply.asked" to "Needs your reply — asked in chat",
        "log.autoReply.remembered" to "Saved to memory, could not send: %s",
        "log.autoReply.failed" to "Reply could not be sent (no reply action found)",
        "log.autoReply.approved" to "Sent after approval: %s",
        "log.autoReply.cancelled" to "Cancelled by the user",
        "log.autoReply.gone" to "Could not send — the notification is gone",
        "log.automation.blocked" to "Kill switch on — nothing was run",
        "log.automation.unlockFailed" to "Could not unlock the lock screen — check Unlock settings",
        "log.automation.unlocked" to "Screen unlocked",
        "log.automation.ok" to "OK",
        "log.automation.failed" to "failed",
        "log.automation.noService" to "Accessibility service is off",
        "log.system.error" to "Automation #%d failed to run",

        // notifications
        "notif.channel.service" to "K.AI Harness service",
        "notif.channel.serviceDesc" to "Keeps the harness running in the background",
        "notif.channel.alarm" to "Automations and alarms",
        "notif.channel.alarmDesc" to "Automation notifications and alarms",
        "notif.channel.approval" to "Auto-reply approvals",
        "notif.channel.approvalDesc" to "Asks your permission before sending a reply",
        "notif.service.title" to "K.AI Harness",
        "notif.service.active" to "Automations and auto-reply are active",
        "notif.service.off" to "All automations stopped (kill switch)",
        "notif.action.turnOff" to "Stop everything",
        "notif.action.turnOn" to "Turn back on",
        "notif.action.send" to "Send",
        "notif.action.cancel" to "Cancel",
        "notif.newMessage" to "New message",
        "notif.draft" to "Reply: %s",
        "notif.question.title" to "Reply needed",
        "notif.question.text" to "%s: %s — answer in Chat",
        "notif.incomingOutgoing" to "Incoming: %s\n\nDraft reply: %s",

        // providers
        "provider.local" to "Local brain (offline)",
        "provider.muse" to "Muse (custom endpoint)",
        "provider.hint.gemini" to "Get a free key at aistudio.google.com/apikey",
        "provider.hint.groq" to "Get a free key at console.groq.com/keys",
        "provider.hint.openrouter" to "Get a free key at openrouter.ai/keys (free models)",
        "provider.hint.openai" to "https://platform.openai.com/api-keys",
        "provider.hint.claude" to "https://console.anthropic.com/settings/keys",
        "provider.hint.grok" to "https://console.x.ai",
        "provider.hint.muse" to "Set a Muse-compatible base URL and key",
        "provider.hint.local" to "No API key needed — runs fully on the phone"
    )

    private val bangla: Map<String, String> = mapOf(
        "tab.chat" to "চ্যাট",
        "tab.automations" to "অটোমেশন",
        "tab.autoreply" to "অটো-রিপ্লাই",
        "tab.settings" to "সেটিংস",
        "common.free" to "ফ্রি",
        "common.active" to "সক্রিয়",
        "common.allOff" to "সব বন্ধ",
        "common.save" to "সেভ",
        "common.cancel" to "বাতিল",
        "common.delete" to "ডিলিট",
        "common.edit" to "এডিট",
        "common.runNow" to "এখন চালান",
        "common.send" to "পাঠান",
        "common.message" to "মেসেজ",
        "common.never" to "এখনো চালানো হয়নি",

        "chat.empty.title" to "আমি আপনার ফোনের সহকারী",
        "chat.empty.subtitle" to "বাংলা, বাংলিশ বা ইংরেজিতে বলুন — আমি কাজ করব, অটোমেশন বানাব।",
        "chat.tip" to "টিপস: অ্যাক্সেসিবিলিটি ও নোটিফিকেশন অনুমতি দিলে আমি নিজে থেকেই কাজ করতে পারব।",
        "chat.permissionSetup" to "অনুমতি সেটআপ",
        "chat.input.placeholder" to "বাংলা, বাংলিশ বা English-এ লিখুন…",
        "chat.chats" to "চ্যাটগুলো",
        "chat.newChat" to "নতুন চ্যাট",
        "chat.deleteChat" to "এই চ্যাটটা মুছুন",
        "chat.attach" to "ফাইল",
        "chat.attachPhoto" to "ছবি বা ভিডিও",
        "chat.attachFile" to "যেকোনো ফাইল",
        "chat.attachmentRemove" to "অ্যাটাচমেন্ট সরান",
        "chat.attachmentTooBig" to "ফাইলটা যোগ করা গেল না (খালি বা ২৫ MB-এর বেশি)।",
        "chat.localBrain" to "লোকাল ব্রেন",
        "chat.system" to "সিস্টেম",
        "chat.suggestion1" to "প্রতিদিন সকাল ৮টায় আমাকে জাগিয়ে দাও",
        "chat.suggestion2" to "প্রতিদিন সকাল ৯টায় WhatsApp খুলে দাও",
        "chat.suggestion3" to "তুমি কী কী করতে পারো?",
        "chat.suggestion4" to "প্রতি ৩০ মিনিটে আমাকে পানি খাওয়ার কথা মনে করিয়ে দাও",
        "chat.killSwitchMessage" to "Kill switch চালু আছে — অটোমেশন ও অটো-রিপ্লাই বন্ধ। উপরের সুইচ বন্ধ করলে আবার চালু হবে।",
        "chat.offlineSuffix" to "\n\n⚠️ অনলাইন মডেল: %s\nলোকাল ব্রেনে উত্তর দিলাম।",
        "chat.autoReply" to "অটো-রিপ্লাই",
        "chat.pendingReply" to "%s-এর উত্তর অপেক্ষা করছে — নিচের মেসেজটার উত্তর যাবে।",
        "chat.pendingReplyCancel" to "বাতিল",
        "chat.modelError.auth" to "API key গ্রহণ করা হয়নি। সেটিংস → AI মডেল-এ key টা আবার চেক করুন।",
        "chat.modelError.model" to "এই প্রোভাইডারে \"%s\" মডেলটা আর নেই। সেটিংস → AI মডেল থেকে অন্য মডেল বেছে নিন।",
        "chat.modelError.rate" to "প্রোভাইডার এখন রিকোয়েস্ট লিমিট করছে। এক মিনিট পরে আবার চেষ্টা করুন।",
        "chat.modelError.quota" to "এই API key-এর ক্রেডিট শেষ।",
        "chat.modelError.empty" to "মডেল ফাঁকা উত্তর পাঠিয়েছে। আবার চেষ্টা করুন।",
        "chat.modelError.network" to "প্রোভাইডারের সাথে যোগাযোগ হচ্ছে না — ইন্টারনেট কানেকশন চেক করুন।",
        "chat.modelError.generic" to "%s",

        "automations.title" to "অটোমেশন",
        "automations.count" to "%dটি সেভ করা আছে · চ্যাটে বললেই নতুন অটোমেশন তৈরি হবে",
        "automations.killSwitchWarning" to "Kill switch চালু — কোনো অটোমেশন চলবে না। চ্যাট স্ক্রিনের পাওয়ার বাটনে বন্ধ করুন।",
        "automations.empty.title" to "এখনো কোনো অটোমেশন নেই।",
        "automations.empty.subtitle" to "চ্যাটে লিখুন — \"প্রতিদিন সকাল ৮টায় আমাকে জাগিয়ে দাও\" — ব্যাস, অটোমেশন তৈরি হয়ে যাবে।",
        "automations.lastRun" to "শেষ: %s",
        "automations.editTitle" to "অটোমেশন এডিট",
        "automations.name" to "নাম",
        "automations.type.daily" to "প্রতিদিন",
        "automations.type.once" to "একবার",
        "automations.type.interval" to "প্রতি N মিনিট",
        "automations.hour" to "ঘণ্টা (0-23)",
        "automations.minute" to "মিনিট",
        "automations.intervalMinutes" to "কত মিনিট পরপর",
        "automations.unlockRow" to "লক থাকলে নিজে আনলক করবে",
        "automations.actions" to "অ্যাকশন:",
        "trigger.daily" to "প্রতিদিন %s",
        "trigger.once" to "একবার · %s",
        "trigger.interval" to "প্রতি %d মিনিটে",
        "trigger.now" to "এখনই",

        "action.notify" to "নোটিফিকেশন: %s",
        "action.openApp" to "অ্যাপ খোলা: %s",
        "action.tap" to "ট্যাপ (%d, %d)",
        "action.swipe" to "সোয়াইপ (%d,%d → %d,%d)",
        "action.type" to "টাইপ: %s",
        "action.key" to "কি: %s",
        "action.wait" to "অপেক্ষা %dms",
        "action.unlock" to "স্ক্রিন আনলক",

        "autoreply.title" to "অটো-রিপ্লাই",
        "autoreply.subtitle" to " নোটিফিকেশন এলে আপনার স্টাইলে উত্তর দেবে। সব ডেটা ফোনেই থাকে।",
        "autoreply.mode" to "মোড",
        "autoreply.mode.off" to "বন্ধ",
        "autoreply.mode.auto" to "অটো",
        "autoreply.mode.approve" to "অনুমতি নিয়ে",
        "autoreply.mode.offDesc" to "অটো-রিপ্লাই বন্ধ আছে।",
        "autoreply.mode.autoDesc" to "নোটিফিকেশন এলেই নিজে থেকে উত্তর পাঠাবে।",
        "autoreply.mode.approveDesc" to "উত্তর তৈরি হবে, কিন্তু পাঠানোর আগে অনুমতি চাইবে।",
        "autoreply.noAccess.title" to "নোটিফিকেশন অ্যাক্সেস দেওয়া নেই",
        "autoreply.noAccess.desc" to "অটো-রিপ্লাই কাজ করতে হলে নোটিফিকেশন অ্যাক্সেস দিতে হবে।",
        "autoreply.openSettings" to "চালু করুন",
        "autoreply.status.on" to "নোটিফিকেশন অ্যাক্সেস চালু আছে",
        "autoreply.status.listening" to "শোনা হচ্ছে: নোটিফিকেশন এলেই মেসেজ পড়া হচ্ছে।",
        "autoreply.status.notListening" to "অ্যাক্সেস চালু আছে, কিন্তু লিসেনার সংযুক্ত নয়। অ্যাপটি আবার খুলুন, অথবা Notification access-এ K.AI Harness বন্ধ করে আবার চালু করুন।",
        "autoreply.lastRead" to "শেষ পড়া মেসেজ: %s · \"%s\"",
        "autoreply.mode.offHint" to "মোড বন্ধ আছে, তাই মেসেজ শুধু পড়া হচ্ছে, উত্তর দেওয়া হচ্ছে না। ফোনের কাছে না থাকলেও উত্তর চাইলে Auto বেছে নিন।",
        "autoreply.fallback" to "এখন ফোনের কাছে নেই — ফিরে এসে উত্তর দিচ্ছি।",
        "engine.notifications" to "হ্যাঁ — Permissions → Notification access চালু থাকলে WhatsApp, Telegram, Messenger আর SMS-এর নোটিফিকেশন এলেই পড়ি। Auto-reply ট্যাবে Auto দিলে আপনি ফোনের কাছে না থাকলেও আমি নিজেই উত্তর পাঠাই; With approval দিলে আগে আপনাকে জিজ্ঞেস করি। সব কিছু ফোনেই থাকে, কোথাও আপলোড হয় না।",
        "autoreply.apps" to "কোন অ্যাপে উত্তর দেবে",
        "autoreply.recent" to "সাম্প্রতিক অটো-রিপ্লাই",
        "autoreply.empty" to "এখনো কোনো অটো-রিপ্লাই হয়নি। উপরের মোড চালু রাখুন।",
        "autoreply.incoming" to "আসা: %s",
        "autoreply.outgoing" to "উত্তর: %s",
        "autoreply.privacy" to "গোপনীয়তা: মেসেজের টেক্সট শুধু উত্তর লেখার জন্য ব্যবহৃত হয়। কোনো সার্ভারে জমা রাখা হয় না।",
        "autoreply.status.sent" to "পাঠানো",
        "autoreply.status.pending" to "অপেক্ষায়",
        "autoreply.status.failed" to "ব্যর্থ",
        "autoreply.status.skipped" to "বাতিল",
        "autoreply.status.asked" to "আপনাকে জিজ্ঞেস",
        "autoreply.status.saved" to "মনে রাখা",
        "autoreply.waiting" to "চ্যাটে আপনার উত্তরের অপেক্ষায়",
        "autoreply.apps.found" to "এই ফোনে মেসেজিং অ্যাপ পাওয়া গেছে (%d)",
        "autoreply.apps.none" to "কোনো মেসেজিং অ্যাপ পাওয়া যায়নি। তবু যে অ্যাপের নোটিফিকেশনে রিপ্লাই বাটন থাকে সেটাতেও উত্তর দেওয়া হবে।",
        "autoreply.apps.rescan" to "আবার স্ক্যান করুন",
        "autoreply.memory" to "শেখা রিপ্লাই",
        "autoreply.memory.empty" to "এখনো কিছু শেখা হয়নি। কোনো মেসেজ এলে আর আপনার উত্তর না জানলে চ্যাটে জিজ্ঞেস করব — আপনি যা লিখবেন তা এখানে জমা থাকবে, পরেরবার নিজেই ব্যবহার করব।",
        "autoreply.memory.anyone" to "সবাই",
        "autoreply.memory.used" to "%d বার ব্যবহৃত",
        "autoreply.memory.said" to "সে বলেছিল: %s",

        "settings.title" to "সেটিংস",
        "settings.language" to "ভাষা",
        "settings.languageDesc" to "অ্যাপের ভাষা বদলান। ডিফল্ট: English।",
        "settings.section.ai" to "AI মডেল",
        "settings.model" to "মডেল",
        "settings.saveModel" to "মডেল সেভ",
        "settings.apiKey" to "API key",
        "settings.keyPlaceholder" to "এখানে key পেস্ট করুন",
        "settings.keySaved" to "সেভ আছে: %s",
        "settings.saveKey" to "key সেভ",
        "settings.keySaveFailed" to "key এই ফোনে সেভ করা যায়নি। আবার চেষ্টা করুন।",
        "settings.clear" to "মুছুন",
        "settings.getKey" to "key নিন",
        "settings.localNoKey" to "এই মডেলে কোনো API key লাগে না — সব হিসাব ফোনেই হয়।",
        "settings.museUrl" to "Muse / কাস্টম বেস URL",
        "settings.saveUrl" to "URL সেভ",
        "settings.encryptionNote" to "key গুলো Android Keystore দিয়ে এনক্রিপ্ট হয়ে শুধু এই ফোনে থাকে। কোনো সার্ভারে যায় না।",
        "settings.freeGuide.title" to "ফ্রি API key কীভাবে নেবেন",
        "settings.freeGuide.body" to "১. ব্রাউজারে aistudio.google.com/apikey খুলুন (আপনার Google অ্যাকাউন্টে লগইন থাকলে সরাসরি যাবে)।\n২. \"Create API key\" চাপুন, key কপি করুন।\n৩. উপরে Gemini বেছে নিয়ে key পেস্ট করে সেভ করুন।\nবিকল্প: console.groq.com/keys বা openrouter.ai/keys থেকেও ফ্রি key নিতে পারবেন।",
        "settings.section.security" to "নিরাপত্তা",
        "settings.killSwitch" to "Kill switch",
        "settings.killSwitchDesc" to "এক ট্যাপে সব অটোমেশন ও অটো-রিপ্লাই বন্ধ",
        "settings.pin" to "ডিভাইস PIN",
        "settings.pinSet" to "PIN এনক্রিপ্ট হয়ে সেভ আছে",
        "settings.pinUnset" to "লক স্ক্রিন আনলক করতে PIN সেট করুন",
        "settings.change" to "বদলান",
        "settings.set" to "সেট করুন",
        "settings.unlock" to "নিজে স্ক্রিন আনলক",
        "settings.unlockDesc" to "লক থাকলেও নির্ধারিত অটোমেশন চালাবে (Device Admin + PIN লাগবে)",
        "settings.unlockHint" to "চালু করতে PIN সেট করুন ও Device Admin অনুমতি দিন।",
        "settings.section.permissions" to "অনুমতি",
        "settings.section.logs" to "লগ ও ডেটা",
        "settings.viewLogs" to "সব লগ দেখুন",
        "settings.clearChat" to "চ্যাট মুছুন",
        "settings.clearLogs" to "লগ মুছুন",
        "settings.section.privacy" to "গোপনীয়তা",
        "settings.privacyBody" to "K.AI Harness-এর কোনো সার্ভার নেই। চ্যাট, অটোমেশন, লগ, API key — সব এই ফোনে। শুধু আপনি যে AI মডেল বেছে নেবেন তার endpoint-এ আপনার মেসেজ পাঠানো হয়। PIN কোনোদিন কোথাও পাঠানো হয় না।",
        "settings.pinDialog.title" to "ডিভাইস PIN সেট করুন",
        "settings.pinDialog.label" to "PIN / পাসকোড",
        "settings.pinDialog.desc" to "PIN এনক্রিপ্ট হয়ে এই ফোনে থাকবে; শুধু অটোমেশনের জন্য স্ক্রিন আনলক করতে ব্যবহৃত হয়।",
        "settings.permission.accessibility" to "অ্যাক্সেসিবিলিটি",
        "settings.permission.notifications" to "নোটিফিকেশন অ্যাক্সেস",
        "settings.permission.admin" to "Device Admin",
        "settings.permission.overlay" to "অন্য অ্যাপের ওপরে",
        "settings.permission.battery" to "ব্যাটারি অপটিমাইজেশন বন্ধ",
        "settings.permission.notif" to "নোটিফিকেশন",
        "settings.savedKeys" to "key সেভ আছে",
        "settings.openPermissionSetup" to "অনুমতি সেটআপ খুলুন",

        "perm.welcome.title" to "K.AI Harness-এ স্বাগতম",
        "perm.welcome.desc" to "আপনার ব্যক্তিগত ফোন-অ্যাসিস্ট্যান্ট। নিচের অনুমতিগুলো ধাপে ধাপে দিলে আমি অ্যাপ খুলতে, ট্যাপ করতে, টাইপ করতে আর মেসেজের উত্তর দিতে পারব। কিছু না দিলেও চ্যাট চলবে।",
        "perm.header.title" to "অনুমতি সেটআপ",
        "perm.header.desc" to "প্রতিটি অনুমতির পাশে সবুজ টিক মানে কাজ শেষ। ফিরে এলে অবস্থা নিজেই আপডেট হবে।",
        "perm.step1.title" to "অ্যাক্সেসিবিলিটি সার্ভিস",
        "perm.step1.desc" to "অ্যাপ খোলা, স্ক্রিনে ট্যাপ, সোয়াইপ, লেখা আর লক স্ক্রিনে PIN দেওয়ার জন্য সবচেয়ে জরুরি অনুমতি। সেটিংস → ইনস্টল করা অ্যাপ → K.AI Harness → চালু করুন।",
        "perm.step1.action" to "অ্যাক্সেসিবিলিটি সেটিংস",
        "perm.step2.title" to "নোটিফিকেশন অ্যাক্সেস",
        "perm.step2.desc" to "WhatsApp, Telegram, Messenger, SMS-এর নোটিফিকেশন পড়ে অটো-রিপ্লাই লেখার জন্য। সেটিংস → নোটিফিকেশন অ্যাক্সেস → K.AI Harness → Allow।",
        "perm.step2.action" to "নোটিফিকেশন সেটিংস",
        "perm.step3.title" to "Device Admin",
        "perm.step3.desc" to "লক থাকা ফোনে অটোমেশন চালানো ও স্ক্রিন লক করার জন্য। PIN শুধু আপনার ফোনে এনক্রিপ্ট হয়ে থাকবে।",
        "perm.step3.action" to "Device Admin চালু",
        "perm.step4.title" to "অন্য অ্যাপের ওপরে দেখানো",
        "perm.step4.desc" to "অটোমেশন চলার সময় অনুমতি বা স্টেটাস দেখানোর জন্য (ঐচ্ছিক)।",
        "perm.step4.action" to "ওভারলে সেটিংস",
        "perm.step5.title" to "ব্যাটারি অপটিমাইজেশন বন্ধ",
        "perm.step5.desc" to "ফোন ঘুমালেও অটোমেশন সময়মতো চলবে। ডায়ালগে Allow চাপুন।",
        "perm.step5.action" to "ব্যাটারি অনুমতি",
        "perm.step6.title" to "নোটিফিকেশন দেখানোর অনুমতি",
        "perm.step6.desc" to "অ্যালার্ম ও অটো-রিপ্লাই অনুমোদনের নোটিফিকেশনের জন্য।",
        "perm.step6.action" to "অনুমতি দিন",
        "perm.status.done" to "সম্পন্ন",
        "perm.status.pending" to "বাকি",
        "perm.done.start" to "শুরু করুন",
        "perm.done.ok" to "ঠিক আছে",
        "perm.footnote" to "পরে সেটিংস → অনুমতি থেকে যেকোনো সময় বদলাতে পারবেন।",

        "logs.title" to "অ্যাক্টিভিটি লগ",
        "logs.subtitle" to "প্রতিটি অটোমেশন ও অটো-রিপ্লাই এখানে জমা থাকে",
        "logs.clear" to "মুছুন",
        "logs.empty" to "এখনো কোনো লগ নেই।",
        "logs.kind.automation" to "অটোমেশন",
        "logs.kind.autoreply" to "অটো-রিপ্লাই",
        "logs.kind.chat" to "চ্যাট",
        "logs.kind.permission" to "অনুমতি",
        "logs.kind.system" to "সিস্টেম",

        "engine.greeting" to "হ্যালো! আমি K.AI Harness — আপনার ফোনের ভেতরের ব্যক্তিগত AI। বলুন কী করতে হবে, আমি অটোমেশনও বানিয়ে দিতে পারি।",
        "engine.identity" to "আমি K.AI Harness। একটা ফোন-লোকাল AI অ্যাসিস্ট্যান্ট: অ্যাপ খুলতে, ট্যাপ/সোয়াইপ/টাইপ করতে, নোটিফিকেশনে অটো-রিপ্লাই দিতে আর সময়মতো অটোমেশন চালাতে পারি। সব ডেটা শুধু আপনার ফোনেই থাকে।",
        "engine.capabilities" to "আমি যা করতে পারি:\n• অ্যাপ খোলা — \"প্রতিদিন সকাল ৯টায় WhatsApp খুলে দাও\"\n• অ্যালার্ম — \"প্রতিদিন সকাল ৮টায় আমাকে জাগিয়ে দাও\"\n• টাইপ/ট্যাপ/সোয়াইপ\n• WhatsApp, Telegram, Messenger, SMS-এ অটো-রিপ্লাই\n\nযেকোনো API key বসালে আরও স্বাভাবিক কথাবার্তাও বলব।",
        "engine.time" to "এখন সময় %s।",
        "engine.date" to "আজ %s।",
        "engine.thanks" to "আপনাকেও ধন্যবাদ! আর কিছু লাগলে বলুন।",
        "engine.apiKey" to "সেটিংস → AI মডেল থেকে key বসাতে পারবেন। Gemini, Groq আর OpenRouter-এর ফ্রি key দিয়েই কাজ চলবে। key গুলো Keystore দিয়ে এনক্রিপ্ট হয়ে শুধু এই ফোনেই থাকে — কোথাও পাঠানো হয় না।",
        "engine.fallback" to "আমি এখন লোকাল (অফলাইন) ব্রেনে চলছি, তাই এই প্রশ্নের গভীর উত্তর দিতে পারছি না। সেটিংস → AI মডেল-এ একটা ফ্রি API key (Gemini/Groq/OpenRouter) বসালে আমি পুরো সামর্থ্যে উত্তর দিতে পারব। তবে অটোমেশন তৈরি করতে পারি — যেমন \"প্রতিদিন সকাল ৮টায় আমাকে জাগিয়ে দাও\"।",
        "engine.replyAsked" to "📩 %s লিখেছে: \"%s\"\n\nকী উত্তর দেব? রিপ্লাইটা লিখুন — পাঠিয়ে দেব আর মনে রাখব। (বাদ দিতে চাইলে \"বাতিল\" লিখুন।)",
        "engine.replyLearnedSent" to "পাঠিয়ে দিয়েছি আর আপনার উত্তরটা মনে রাখলাম। পরেরবার এমন মেসেজে নিজেই উত্তর দেব।",
        "engine.replyLearnedSaved" to "মনে রাখলাম। মেসেজটা আর স্ক্রিনে নেই, তাই অ্যাপ থেকে নিজে পাঠিয়ে দিন — পরেরবার আমি নিজেই উত্তর দেব।",
        "engine.replyCancelled" to "ঠিক আছে, বাতিল করলাম। কিছু পাঠানো হয়নি।",
        "engine.automationCreated" to "ঠিক আছে! %s — %s চালু করে দিলাম। প্রয়োজনে অটোমেশন ট্যাব থেকে বদলাতে পারবেন।",
        "engine.automationRanNow" to "হয়ে গেছে — এখনই চালাচ্ছি: %s",
        "engine.automationRunFailed" to "এখনই চালাতে গেলাম, কিন্তু কাজ হলো না। অ্যাক্সেসিবিলিটি চালু আছে কিনা দেখুন (অনুমতি) আর লগ চেক করুন। (%s)",
        "engine.noAutomationToRun" to "চালানোর মতো কোনো সেভ করা অটোমেশন নেই। প্রথমে বলুন কী করতে হবে, যেমন \"WhatsApp খুলো\"।",
        "engine.defaultReminder" to "K.AI Harness রিমাইন্ডার",
        "engine.wakeMorning" to "শুভ সকাল! ওঠার সময় হয়েছে।",
        "engine.wakeOffice" to "অফিসের সময় হয়েছে, প্রস্তুত হন।",
        "engine.wakePrayer" to "নামাজের সময় হয়েছে — উঠে পড়ুন।",

        "log.automation.created" to "নতুন অটোমেশন তৈরি",
        "log.automation.updated" to "অটোমেশন আপডেট",
        "log.automation.deleted" to "অটোমেশন ডিলিট",
        "log.killSwitch.on" to "Kill switch চালু",
        "log.killSwitch.onDesc" to "সব অটোমেশন ও অটো-রিপ্লাই বন্ধ",
        "log.killSwitch.off" to "Kill switch বন্ধ",
        "log.killSwitch.offDesc" to "অটোমেশন আবার চালু",
        "log.boot.title" to "ফোন রিস্টার্ট হয়েছে",
        "log.boot.detail" to "অটোমেশন আবার শিডিউল করা হয়েছে",
        "log.admin.enabled" to "Device Admin চালু হয়েছে",
        "log.admin.disabled" to "Device Admin বন্ধ হয়েছে",
        "log.admin.detail" to "K.AI Harness ডিভাইস অ্যাডমিন",
        "log.autoReply.sent" to "উত্তর পাঠানো হয়েছে: %s",
        "log.autoReply.asked" to "আপনার উত্তর দরকার — চ্যাটে জিজ্ঞেস করা হয়েছে",
        "log.autoReply.remembered" to "মনে রাখা হয়েছে, পাঠানো যায়নি: %s",
        "log.autoReply.failed" to "উত্তর পাঠানো যায়নি (রিপ্লাই অ্যাকশন মিলেছে না)",
        "log.autoReply.approved" to "অনুমোদনের পর পাঠানো হয়েছে: %s",
        "log.autoReply.cancelled" to "ব্যবহারকারী বাতিল করেছেন",
        "log.autoReply.gone" to "পাঠানো যায়নি — নোটিফিকেশন আর পাওয়া যাচ্ছে না",
        "log.automation.blocked" to "Kill switch চালু — কিছুই চালানো হয়নি",
        "log.automation.unlockFailed" to "লক স্ক্রিন খোলা যায়নি — Unlock সেটিংস দেখুন",
        "log.automation.unlocked" to "স্ক্রিন আনলক হয়েছে",
        "log.automation.ok" to "ঠিক আছে",
        "log.automation.failed" to "ব্যর্থ",
        "log.automation.noService" to "Accessibility সার্ভিস বন্ধ",
        "log.system.error" to "অটোমেশন #%d চালাতে সমস্যা",

        "notif.channel.service" to "K.AI Harness সার্ভিস",
        "notif.channel.serviceDesc" to "ব্যাকগ্রাউন্ডে চালু থাকার নোটিফিকেশন",
        "notif.channel.alarm" to "অটোমেশন ও অ্যালার্ম",
        "notif.channel.alarmDesc" to "অটোমেশনের নোটিফিকেশন, অ্যালার্ম",
        "notif.channel.approval" to "অটো-রিপ্লাই অনুমোদন",
        "notif.channel.approvalDesc" to "পাঠানোর আগে অনুমতি চাওয়ার নোটিফিকেশন",
        "notif.service.title" to "K.AI Harness",
        "notif.service.active" to "অটোমেশন ও অটো-রিপ্লাই সক্রিয়",
        "notif.service.off" to "সব অটোমেশন বন্ধ (kill switch)",
        "notif.action.turnOff" to "সব বন্ধ করুন",
        "notif.action.turnOn" to "আবার চালু করুন",
        "notif.action.send" to "পাঠান",
        "notif.action.cancel" to "বাতিল",
        "notif.newMessage" to "নতুন মেসেজ",
        "notif.draft" to "উত্তর: %s",
        "notif.question.title" to "উত্তর দরকার",
        "notif.question.text" to "%s: %s — চ্যাটে গিয়ে উত্তর দিন",
        "notif.incomingOutgoing" to "আসা: %s\n\nখসড়া উত্তর: %s",

        "provider.local" to "লোকাল ব্রেন (অফলাইন)",
        "provider.muse" to "Muse (কাস্টম এন্ডপয়েন্ট)",
        "provider.hint.gemini" to "https://aistudio.google.com/apikey থেকে ফ্রি key নিন",
        "provider.hint.groq" to "https://console.groq.com/keys থেকে ফ্রি key নিন",
        "provider.hint.openrouter" to "https://openrouter.ai/keys থেকে ফ্রি key নিন (ফ্রি মডেল)",
        "provider.hint.openai" to "https://platform.openai.com/api-keys",
        "provider.hint.claude" to "https://console.anthropic.com/settings/keys",
        "provider.hint.grok" to "https://console.x.ai",
        "provider.hint.muse" to "Muse কম্প্যাটিবল বেস URL ও key দিন",
        "provider.hint.local" to "কোনো key লাগে না — সম্পূর্ণ ফোনে চলে"
    )

    private val catalogs = mapOf(AppLanguage.ENGLISH to english, AppLanguage.BANGLA to bangla)
    private val packs = AppLanguage.entries.associateWith { LangPack(it, catalogs) }

    fun get(language: AppLanguage): LangPack = packs.getValue(language)
}

/** Current language pack, provided once at the Compose root. */
val LocalLang = staticCompositionLocalOf { Lang.get(AppLanguage.ENGLISH) }
