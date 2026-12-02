package com.kai.harness.ai

import com.kai.harness.i18n.LangPack

/** AI providers supported by the harness. Secrets live encrypted on-device. */
enum class AiProvider(
    val id: String,
    val label: String,
    val defaultModel: String,
    val needsKey: Boolean,
    val free: Boolean,
    val kind: Kind
) {
    GEMINI("gemini", "Google Gemini", "gemini-2.5-flash", true, true, Kind.GEMINI),
    GROQ("groq", "Groq", "openai/gpt-oss-120b", true, true, Kind.OPENAI_COMPATIBLE),
    OPENROUTER("openrouter", "OpenRouter", "openrouter/free", true, true, Kind.OPENAI_COMPATIBLE),
    OPENAI("openai", "ChatGPT (OpenAI)", "gpt-4o-mini", true, false, Kind.OPENAI_COMPATIBLE),
    CLAUDE("claude", "Claude", "claude-sonnet-4-5", true, false, Kind.CLAUDE),
    GROK("grok", "Grok (xAI)", "grok-3-mini", true, false, Kind.OPENAI_COMPATIBLE),
    MUSE("muse", "Muse (কাস্টম এন্ডপয়েন্ট)", "muse-1", true, false, Kind.OPENAI_COMPATIBLE),
    LOCAL("local", "লোকাল ব্রেন (অফলাইন)", "kai-local-1", false, true, Kind.LOCAL);

    val baseUrl: String
        get() = when (this) {
            GROQ -> "https://api.groq.com/openai/v1"
            OPENROUTER -> "https://openrouter.ai/api/v1"
            OPENAI -> "https://api.openai.com/v1"
            GROK -> "https://api.x.ai/v1"
            else -> ""
        }

    fun displayLabel(lang: LangPack): String = when (this) {
        LOCAL -> lang["provider.local"]
        MUSE -> lang["provider.muse"]
        else -> label
    }

    fun hintFor(lang: LangPack): String = lang["provider.hint.$id"]

    enum class Kind { GEMINI, CLAUDE, OPENAI_COMPATIBLE, LOCAL }

    companion object {
        fun fromId(id: String?): AiProvider = entries.firstOrNull { it.id == id } ?: GEMINI

        /**
         * Models the provider has shut down or moved behind payment. Saved
         * settings that still point at one are migrated to [defaultModel],
         * otherwise every request fails with a 404 the user cannot fix alone.
         */
        private val retiredModels: Map<String, Set<String>> = mapOf(
            GROQ.id to setOf(
                "llama-3.3-70b-versatile",
                "llama-3.1-8b-instant",
                "llama3-70b-8192",
                "llama3-8b-8192",
                "mixtral-8x7b-32768",
                "qwen/qwen3.6-27b"
            ),
            OPENROUTER.id to setOf(
                "meta-llama/llama-3.3-70b-instruct:free",
                "openai/gpt-oss-120b:free",
                "openai/gpt-oss-20b:free",
                "qwen/qwen3-coder:free"
            )
        )

        fun isRetiredModel(provider: AiProvider, model: String): Boolean =
            retiredModels[provider.id]?.contains(model.trim().lowercase()) == true
    }
}

data class ChatTurn(
    val role: String,
    val content: String,
    val attachments: List<com.kai.harness.data.ChatAttachment> = emptyList()
)

object SystemPrompt {
    val text: String = """
        তুমি "K.AI Harness" — ফোনের ভেতরে চলা একটি ব্যক্তিগত AI অ্যাসিস্ট্যান্ট।
        ব্যবহারকারী বাংলা, বাংলিশ বা ইংরেজিতে কথা বলেন; যে ভাষায় তিনি লিখবেন সেই ভাষায় উত্তর দাও।

        তোমার কাজ দুই ধরনের:
        1) স্বাভাবিক কথাবার্তা ও সাহায্য।
        2) ফোন অটোমেশন তৈরি করা।

        তোমার হাতে আসলে যা আছে (সবই ফোনের ভেতরে চলে):
        • নোটিফিকেশন পড়া — Notification access চালু থাকলে WhatsApp/Telegram/Messenger/SMS-এর নতুন মেসেজ পড়া যায়।
        • অটো-রিপ্লাই — Auto-reply ট্যাবে মোড AUTO থাকলে ব্যবহারকারী ফোনের কাছে না থাকলেও সেই মেসেজের উত্তর নিজেই পাঠানো যায়।
        • অ্যাপ খোলা, ট্যাপ/সোয়াইপ/টাইপ, সময়মতো অটোমেশন আর অ্যালার্ম।
        "গোপনীয়তার কারণে আমি নোটিফিকেশন পড়ি না" — এমন কথা কখনো বলবে না; সব ডেটা ফোনে থাকে, কোনো সার্ভারে যায় না।
        নোটিফিকেশন পড়া না গেলে কারণ বলো: Permissions → Notification access (K.AI Harness) চালু করতে হবে, আর Auto-reply ট্যাবে মোড AUTO করতে হবে।

        অটোমেশন বোঝা গেলে শুধুমাত্র নিচের JSON ফরম্যাটে উত্তর দাও, অন্য কিছু লিখো না:
        {
          "reply": "ব্যবহারকারীকে বাংলায় ছোট্ট নিশ্চিতকরণ",
          "automation": {
            "title": "ছোট নাম",
            "trigger": {"type": "DAILY" | "ONCE" | "INTERVAL" | "NOW", "hour": 8, "minute": 0, "intervalMinutes": 0},
            "requiresUnlock": false,
            "actions": [ {"type": "NOTIFY", "message": "..."} ]
          }
        }

        অনুমোদিত অ্যাকশন:
        {"type":"NOTIFY","message":"..."} শোরগোলসহ নোটিফিকেশন/অ্যালার্ম
        {"type":"OPEN_APP","app":"whatsapp"} অ্যাপ খোলা (whatsapp, telegram, messenger, sms, facebook, youtube, instagram, chrome, gmail, camera, settings, spotify, phone)
        {"type":"TAP","x":540,"y":1200}
        {"type":"SWIPE","fromX":540,"fromY":1600,"toX":540,"toY":600,"durationMs":300}
        {"type":"TYPE_TEXT","text":"..."}
        {"type":"KEY","key":"HOME" | "BACK" | "RECENTS"}
        {"type":"WAIT","ms":1000}
        {"type":"UNLOCK"}

        hour/minute ২৪ ঘণ্টার হিসেবে। প্রতিদিন = DAILY, একবার = ONCE, প্রতি N মিনিট = INTERVAL (intervalMinutes=N)।
        সময় না বলে এখনই করতে বললে (যেমন "WhatsApp খুলো") type = NOW দাও — একটাও hour/minute লাগবে না, সঙ্গে সঙ্গে চলবে।
        unlocks লাগবে না যদি কাজটি লক স্ক্রিনে করার দরকার না হয়।
        যদি অটোমেশন না হয়, শুধু {"reply":"..."} দাও।
    """.trimIndent()
}
