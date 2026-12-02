package com.kai.harness.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kai.harness.agent.AssistantEngine
import com.kai.harness.ai.AiProvider
import com.kai.harness.automation.AutomationExecutor
import com.kai.harness.automation.AutomationScheduler
import com.kai.harness.automation.displayTitle
import com.kai.harness.data.ActionLogEntity
import com.kai.harness.data.AutoReplyEntity
import com.kai.harness.data.AutomationEntity
import com.kai.harness.data.KaiDatabase
import com.kai.harness.data.AutomationRepository
import com.kai.harness.data.ChatAttachment
import com.kai.harness.data.ChatEntity
import com.kai.harness.data.ChatMessageEntity
import com.kai.harness.data.ChatRepository
import com.kai.harness.data.LogRepository
import com.kai.harness.data.MemoryEntity
import com.kai.harness.data.MemoryRepository
import com.kai.harness.data.MessagingApps
import com.kai.harness.data.SettingsRepository
import com.kai.harness.i18n.AppLanguage
import com.kai.harness.i18n.Lang
import com.kai.harness.service.HarnessForegroundService
import com.kai.harness.service.NotificationHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class HarnessViewModel(app: Application) : AndroidViewModel(app) {

    private val context = app.applicationContext
    private val settingsRepo = SettingsRepository.get(context)
    private val chatRepo = ChatRepository(context)
    private val automationRepo = AutomationRepository(context)
    private val logRepo = LogRepository(context)
    private val memoryRepo = MemoryRepository(context)
    private val engine = AssistantEngine(context)

    val settings = settingsRepo.state

    val chats: StateFlow<List<ChatEntity>> = chatRepo.chats
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _activeChatId = MutableStateFlow(0L)
    val activeChatId: StateFlow<Long> = _activeChatId.asStateFlow()

    val messages: StateFlow<List<ChatMessageEntity>> = _activeChatId
        .flatMapLatest { id -> if (id <= 0L) flowOf(emptyList()) else chatRepo.messages(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val automations: StateFlow<List<AutomationEntity>> = automationRepo.automations
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val logs: StateFlow<List<ActionLogEntity>> = logRepo.logs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val replies: StateFlow<List<AutoReplyEntity>> = logRepo.replies
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val dao = KaiDatabase.get(context).dao()

    /** The message still waiting for the user's answer in chat, if any. */
    val awaitingReply: StateFlow<AutoReplyEntity?> = dao.observeAwaiting()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val memories: StateFlow<List<MemoryEntity>> = memoryRepo.memories
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _sending = MutableStateFlow(false)
    val sending: StateFlow<Boolean> = _sending.asStateFlow()

    private val _messagingApps = MutableStateFlow<List<MessagingApps.App>>(emptyList())
    val messagingApps: StateFlow<List<MessagingApps.App>> = _messagingApps.asStateFlow()

    init {
        refreshMessagingApps()
        viewModelScope.launch { _activeChatId.value = chatRepo.ensureChat() }
    }

    fun newChat() = viewModelScope.launch { _activeChatId.value = chatRepo.createChat() }

    fun selectChat(id: Long) {
        _activeChatId.value = id
    }

    fun deleteChat(id: Long) = viewModelScope.launch {
        chatRepo.deleteChat(id)
        if (_activeChatId.value == id) _activeChatId.value = chatRepo.ensureChat()
    }

    fun renameChat(id: Long, title: String) = viewModelScope.launch { chatRepo.rename(id, title) }

    /** Scans installed apps so every messaging app on this phone is listed. */
    fun refreshMessagingApps() {
        viewModelScope.launch {
            _messagingApps.value = withContext(Dispatchers.IO) { MessagingApps.scan(context) }
        }
    }

    fun send(text: String, attachment: ChatAttachment? = null) {
        val trimmed = text.trim()
        if ((trimmed.isEmpty() && attachment == null) || _sending.value) return
        viewModelScope.launch {
            _sending.value = true
            try {
                val chatId = if (_activeChatId.value <= 0L) {
                    chatRepo.ensureChat().also { _activeChatId.value = it }
                } else {
                    _activeChatId.value
                }
                engine.send(trimmed, attachment, chatId)
            } finally {
                _sending.value = false
            }
        }
    }

    fun clearChat() = viewModelScope.launch { chatRepo.clear(_activeChatId.value) }

    fun cancelAwaitingReply(item: AutoReplyEntity) = viewModelScope.launch {
        dao.updateReply(item.id, "", "SKIPPED")
    }

    fun toggleAutomation(entity: AutomationEntity) = viewModelScope.launch {
        automationRepo.setEnabled(entity, !entity.enabled)
    }

    fun saveAutomation(entity: AutomationEntity) = viewModelScope.launch {
        automationRepo.update(entity)
        val lang = Lang.get(settingsRepo.snapshot().language)
        logRepo.log("AUTOMATION", lang["log.automation.updated"], entity.displayTitle(lang))
    }

    fun deleteAutomation(entity: AutomationEntity) = viewModelScope.launch {
        automationRepo.delete(entity)
        val lang = Lang.get(settingsRepo.snapshot().language)
        logRepo.log("AUTOMATION", lang["log.automation.deleted"], entity.displayTitle(lang))
    }

    fun runAutomation(entity: AutomationEntity) = viewModelScope.launch {
        AutomationExecutor(context).run(entity, "manual")
    }

    fun setLanguage(language: AppLanguage) {
        settingsRepo.setLanguage(language)
        NotificationHelper.createChannels(getApplication())
        runCatching { HarnessForegroundService.refresh(getApplication()) }
    }

    fun toggleKillSwitch() {
        val next = !settingsRepo.snapshot().killSwitch
        settingsRepo.setKillSwitch(next)
        viewModelScope.launch {
            val scheduler = AutomationScheduler(context)
            runCatching {
                if (next) {
                    scheduler.cancelAll()
                    HarnessForegroundService.stop(context)
                } else {
                    scheduler.rescheduleAll()
                    HarnessForegroundService.start(context)
                }
            }
            val lang = Lang.get(settingsRepo.snapshot().language)
            logRepo.log(
                "SYSTEM",
                lang[if (next) "log.killSwitch.on" else "log.killSwitch.off"],
                lang[if (next) "log.killSwitch.onDesc" else "log.killSwitch.offDesc"],
                success = true
            )
        }
    }

    fun setKillSwitch(enabled: Boolean) {
        if (settingsRepo.snapshot().killSwitch != enabled) toggleKillSwitch()
    }

    fun setProvider(provider: AiProvider) = settingsRepo.setProvider(provider)
    fun setModel(provider: AiProvider, model: String) = settingsRepo.setModel(provider, model)
    fun setApiKey(provider: AiProvider, key: String): Boolean = settingsRepo.setApiKey(provider, key)
    fun setMuseBaseUrl(url: String) = settingsRepo.setMuseBaseUrl(url)
    fun setAutoReplyMode(mode: String) = settingsRepo.setAutoReplyMode(mode)

    /** Turns reply mode on by itself the first time notification access exists. */
    fun primeAutoReply() {
        if (!settingsRepo.snapshot().autoReplyPrimed) settingsRepo.primeAutoReply()
    }
    fun setAppEnabled(pkg: String, enabled: Boolean) = settingsRepo.setAppEnabled(pkg, enabled)
    fun setPin(pin: String) = settingsRepo.setPin(pin)
    fun setUnlockEnabled(value: Boolean) = settingsRepo.setUnlockEnabled(value)
    fun setOnboarded(value: Boolean) = settingsRepo.setOnboarded(value)

    fun keyPreview(provider: AiProvider): String = settingsRepo.maskedKey(provider)

    fun deleteMemory(entity: MemoryEntity) = viewModelScope.launch { memoryRepo.delete(entity) }

    fun clearLogs() = viewModelScope.launch { logRepo.clearLogs() }
}
