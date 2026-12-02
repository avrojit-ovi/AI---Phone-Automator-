package com.kai.harness.ai

import android.content.Context
import com.kai.harness.data.AutoReplyEntity
import com.kai.harness.data.MemoryEntity
import com.kai.harness.data.MemoryRepository
import com.kai.harness.data.SettingsRepository

/**
 * Writes the reply for one incoming message. A reply the user taught wins;
 * otherwise the online model sees the recent conversation and the user's
 * earlier examples. Returns null when there is nothing to personalise a reply
 * with — the caller then asks the user instead of sending a generic line.
 */
object ReplyComposer {

    private val system = """
        তুমি ব্যবহারকারীর হয়ে একটি ব্যক্তিগত চ্যাটে উত্তর দিচ্ছ।
        শর্ত:
        • ব্যবহারকারী আগে যেভাবে উত্তর দিতে বলেছেন (উদাহরণ), সেভাবেই লিখো।
        • আগের কথোপকথন দেখে প্রসঙ্গ মিলিয়ে উত্তর দাও।
        • যে ভাষায় মেসেজ এসেছে (বাংলা/বাংলিশ/ইংরেজি) সেই ভাষাতেই ছোট উত্তর, সর্বোচ্চ ২ বাক্য।
        • শুধু উত্তরের টেক্সট লেখো, কোনো ব্যাখ্যা বা উদ্ধৃতি চিহ্ন নয়।
        • কখনো টাকা, OTP, পাসওয়ার্ড বা ব্যক্তিগত তথ্য চাইবে না বা দেবে না।
    """.trimIndent()

    suspend fun compose(
        context: Context,
        appLabel: String,
        appPackage: String,
        contact: String,
        incoming: String
    ): String? {
        val settings = SettingsRepository.get(context)
        val snapshot = settings.snapshot()
        val memory = MemoryRepository(context)

        memory.match(appPackage, contact, incoming)?.let { learned ->
            memory.markUsed(learned)
            return learned.reply
        }

        val provider = snapshot.provider
        if (provider == AiProvider.LOCAL || provider.id !in snapshot.configuredProviders) return null

        val prompt = buildPrompt(
            appLabel = appLabel,
            contact = contact,
            incoming = incoming,
            history = memory.conversation(appPackage, contact),
            examples = memory.styleExamples()
        )
        val result = AiClient().complete(
            provider = provider,
            model = snapshot.model,
            apiKey = settings.apiKey(provider),
            baseUrlOverride = snapshot.museBaseUrl,
            history = listOf(ChatTurn("user", prompt)),
            system = system
        )
        val text = result.getOrNull()?.let(::clean).orEmpty()
        return text.takeIf { it.isNotBlank() && it.length <= 280 }
    }

    private fun buildPrompt(
        appLabel: String,
        contact: String,
        incoming: String,
        history: List<AutoReplyEntity>,
        examples: List<MemoryEntity>
    ): String = buildString {
        append("অ্যাপ: ").append(appLabel).append('\n')
        if (contact.isNotBlank()) append("যার সাথে কথা: ").append(contact).append('\n')

        if (history.isNotEmpty()) {
            append("\nআগের কথোপকথন:\n")
            history.takeLast(6).forEach { turn ->
                if (turn.outgoing.isNotBlank()) append("আমি: ").append(turn.outgoing.take(200)).append('\n')
                if (turn.incoming.isNotBlank()) append("সে: ").append(turn.incoming.take(200)).append('\n')
            }
        }

        if (examples.isNotEmpty()) {
            append("\nব্যবহারকারী আগে যেভাবে উত্তর দিতে বলেছেন:\n")
            examples.take(4).forEach { example ->
                append("সে: ").append(example.incoming.take(120)).append('\n')
                append("আমি: ").append(example.reply.take(120)).append('\n')
            }
        }

        append("\nনতুন মেসেজ: ").append(incoming.take(400))
        append("\n\nশুধু এই মেসেজের উত্তর লেখো।")
    }

    private fun clean(raw: String): String =
        LocalBrain.parseModelOutput(raw).text.trim().trim('"').replace(Regex("\\s+"), " ").trim()
}
