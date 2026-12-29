package app.solar.xr

import android.app.Application
import android.media.AudioManager
import android.media.ToneGenerator
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

enum class ChatStatus { IDLE, THINKING, SEARCHING, WRITING }
enum class VoiceTarget { NEW_CHAT, ACTIVE_CHAT, NEW_TASK, CITY }
enum class TypeMode { CHAT, TASK, CITY }

data class WeatherUi(
    val loading: Boolean = false,
    val snapshot: WeatherSnapshot? = null,
    val error: Boolean = false,
    val updatedAt: Long = 0L
)

data class HeadlinesUi(
    val loading: Boolean = false,
    val articles: List<NewsArticle> = emptyList(),
    val error: Boolean = false,
    val category: Int = 0,
    val updatedAt: Long = 0L
)

data class MarketsUi(
    val loading: Boolean = false,
    val quotes: List<Quote> = emptyList(),
    val error: Boolean = false,
    val updatedAt: Long = 0L
)

data class HeadlineDetailUi(
    val link: String,
    val title: String,
    val publisher: String,
    val published: Long,
    val snippet: String,
    val summary: String? = null,
    val loading: Boolean = true,
    val error: Boolean = false
)

data class SolarUiState(
    val conversations: List<Conversation> = emptyList(),
    val activeConversationId: String? = null,
    val tasks: List<SolarTask> = emptyList(),
    val settings: XrSettings = XrSettings(),
    val chatStatus: ChatStatus = ChatStatus.IDLE,
    val revealChars: Int = -1,
    val chatError: Boolean = false,
    val weather: WeatherUi = WeatherUi(),
    val headlines: HeadlinesUi = HeadlinesUi(),
    val markets: MarketsUi = MarketsUi(),
    val headlineDetail: HeadlineDetailUi? = null,
    val speakingId: String? = null,
    val tab: SolarTab = SolarTab.CHAT,
    val spaceMode: SpaceMode = SpaceMode.FULL,
    val voiceOpen: Boolean = false,
    val voiceTarget: VoiceTarget = VoiceTarget.NEW_CHAT,
    val typeOpen: Boolean = false,
    val typeMode: TypeMode = TypeMode.CHAT,
    val clearedNotice: Boolean = false
)

class SolarViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = SolarRepository(app)
    private val http = SolarAiEngine.defaultHttp()
    private val ai = SolarAiEngine(http)
    private val tts = SolarTts(app)
    private var tone: ToneGenerator? = null

    private val _ui = MutableStateFlow(
        SolarUiState(
            conversations = repo.loadConversations(),
            tasks = repo.loadTasks(),
            settings = repo.loadSettings()
        )
    )
    val ui: StateFlow<SolarUiState> = _ui.asStateFlow()

    private var chatJob: Job? = null
    private var revealJob: Job? = null

    init {
        tts.onDone = { _ui.update { if (it.speakingId != null) it.copy(speakingId = null) else it } }
    }

    // ---------- Sound feedback (ToneGenerator tick; gated by Settings → Sound feedback) ----------

    private fun ensureTone(): ToneGenerator? {
        if (tone == null) {
            tone = try { ToneGenerator(AudioManager.STREAM_SYSTEM, 35) } catch (_: Exception) { null }
        }
        return tone
    }

    fun focusTick() {
        if (!_ui.value.settings.soundFeedback) return
        try { ensureTone()?.startTone(ToneGenerator.TONE_PROP_BEEP, 18) } catch (_: Exception) {}
    }

    fun click() {
        if (!_ui.value.settings.soundFeedback) return
        try { ensureTone()?.startTone(ToneGenerator.TONE_PROP_ACK, 28) } catch (_: Exception) {}
    }

    // ---------- Navigation / space mode / overlays ----------

    fun go(tab: SolarTab) {
        if (_ui.value.tab != tab) {
            stopSpeaking()
            _ui.update { it.copy(tab = tab, clearedNotice = false) }
            when (tab) {
                SolarTab.WEATHER -> loadWeather()
                SolarTab.MARKETS -> loadMarkets()
                SolarTab.HEADLINES -> loadHeadlines()
                else -> {}
            }
        }
    }

    fun setSpaceMode(mode: SpaceMode) {
        if (_ui.value.spaceMode == mode) return
        click()
        _ui.update { it.copy(spaceMode = mode) }
    }

    fun toggleSpaceMode() {
        val next = if (_ui.value.spaceMode == SpaceMode.FULL) SpaceMode.HOME else SpaceMode.FULL
        setSpaceMode(next)
    }

    fun setDimEnvironment(on: Boolean) {
        val s = _ui.value.settings.copy(dimEnvironment = on)
        _ui.update { it.copy(settings = s) }
        repo.saveSettings(s)
        click()
    }

    fun homeFromBack() {
        if (_ui.value.voiceOpen) { closeVoice(); return }
        if (_ui.value.typeOpen) { closeType(); return }
        if (_ui.value.headlineDetail != null) { closeHeadline(); return }
        if (_ui.value.spaceMode == SpaceMode.HOME && _ui.value.tab != SolarTab.CHAT) { go(SolarTab.CHAT); return }
        if (_ui.value.tab != SolarTab.CHAT) go(SolarTab.CHAT)
    }

    fun openVoice(target: VoiceTarget) {
        click()
        _ui.update { it.copy(voiceOpen = true, voiceTarget = target) }
    }

    fun closeVoice() {
        _ui.update { it.copy(voiceOpen = false) }
    }

    fun openType(mode: TypeMode) {
        click()
        _ui.update { it.copy(typeOpen = true, typeMode = mode) }
    }

    fun closeType() {
        _ui.update { it.copy(typeOpen = false) }
    }

    /** Voice / typed input submitted from an overlay. */
    fun submitInput(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        val cur = _ui.value
        val target = if (cur.voiceOpen) cur.voiceTarget else when (cur.typeMode) {
            TypeMode.CHAT -> VoiceTarget.ACTIVE_CHAT
            TypeMode.TASK -> VoiceTarget.NEW_TASK
            TypeMode.CITY -> VoiceTarget.CITY
        }
        _ui.update { it.copy(voiceOpen = false, typeOpen = false) }
        click()
        when (target) {
            VoiceTarget.NEW_CHAT -> {
                startNewChat()
                _ui.update { it.copy(tab = SolarTab.CHAT) }
                sendMessage(t)
            }
            VoiceTarget.ACTIVE_CHAT -> {
                _ui.update { it.copy(tab = SolarTab.CHAT) }
                sendMessage(t)
            }
            VoiceTarget.NEW_TASK -> {
                addTask(t, fromVoice = cur.voiceOpen || cur.typeMode == TypeMode.TASK)
                _ui.update { it.copy(tab = SolarTab.TASKS) }
            }
            VoiceTarget.CITY -> {
                _ui.update { it.copy(tab = SolarTab.WEATHER) }
                setCity(t)
            }
        }
    }

    /** A Quick Prompt chip on the Chat panel: starts a fresh chat and sends it. */
    fun askQuick(prompt: String) {
        click()
        startNewChat()
        _ui.update { it.copy(tab = SolarTab.CHAT) }
        sendMessage(prompt)
    }

    // ---------- Settings ----------

    fun setSoundFeedback(on: Boolean) {
        val s = _ui.value.settings.copy(soundFeedback = on)
        _ui.update { it.copy(settings = s) }
        repo.saveSettings(s)
        if (on) focusTick()
    }

    fun setAutoRead(on: Boolean) {
        val s = _ui.value.settings.copy(autoRead = on)
        _ui.update { it.copy(settings = s) }
        repo.saveSettings(s)
        if (!on) stopSpeaking()
        click()
    }

    // ---------- Chats ----------

    fun startNewChat() {
        chatJob?.cancel()
        revealJob?.cancel()
        _ui.update { it.copy(activeConversationId = null, chatStatus = ChatStatus.IDLE, revealChars = -1, chatError = false) }
    }

    fun openConversation(id: String) {
        chatJob?.cancel()
        revealJob?.cancel()
        _ui.update { it.copy(activeConversationId = id, chatStatus = ChatStatus.IDLE, revealChars = -1, chatError = false, tab = SolarTab.CHAT) }
        click()
        if (_ui.value.settings.autoRead) {
            val conv = _ui.value.conversations.firstOrNull { it.id == id }
            val last = conv?.messages?.lastOrNull { it.role == "assistant" }
            if (last != null) speak(last.id, last.content)
        }
    }

    fun deleteConversation(id: String) {
        val list = SolarStore.deleteConversation(_ui.value.conversations, id)
        val active = if (_ui.value.activeConversationId == id) null else _ui.value.activeConversationId
        _ui.update { it.copy(conversations = list, activeConversationId = active) }
        repo.saveConversations(list)
        click()
    }

    fun clearChats() {
        chatJob?.cancel()
        revealJob?.cancel()
        _ui.update { it.copy(conversations = emptyList(), activeConversationId = null, chatStatus = ChatStatus.IDLE, revealChars = -1, chatError = false, clearedNotice = true) }
        repo.saveConversations(emptyList())
        click()
    }

    fun sendMessage(rawText: String) {
        val text = rawText.trim()
        if (text.isEmpty()) return
        chatJob?.cancel()
        revealJob?.cancel()
        stopSpeaking()

        val now = System.currentTimeMillis()
        val cur = _ui.value
        val existing = cur.conversations.firstOrNull { it.id == cur.activeConversationId }
        val userMsg = ChatMessage(id = UUID.randomUUID().toString(), role = "user", content = text, ts = now)
        val conv = if (existing == null) {
            Conversation(id = UUID.randomUUID().toString(), title = SolarStore.titleFor(text), createdAt = now, updatedAt = now, messages = listOf(userMsg))
        } else {
            existing.copy(
                messages = existing.messages + userMsg,
                updatedAt = now,
                title = if (existing.messages.isEmpty()) SolarStore.titleFor(text) else existing.title
            )
        }
        persistConversations(listOf(conv) + cur.conversations.filter { it.id != conv.id })
        _ui.update {
            it.copy(
                conversations = listOf(conv) + it.conversations.filter { c -> c.id != conv.id },
                activeConversationId = conv.id,
                chatStatus = ChatStatus.THINKING,
                chatError = false,
                revealChars = -1
            )
        }

        chatJob = viewModelScope.launch {
            val history = conv.messages.map { AiMessage(it.role, it.content) }
            var context: String? = null
            if (SolarSearch.needsGrounding(text)) {
                _ui.update { it.copy(chatStatus = ChatStatus.SEARCHING) }
                context = SolarSearch.gather(http, text)
                _ui.update { it.copy(chatStatus = ChatStatus.THINKING) }
            }
            val outcome = ai.chat(history, SolarAiEngine.ChatOpts(context = context))
            if (!outcome.ok || outcome.text.isBlank()) {
                _ui.update { it.copy(chatStatus = ChatStatus.IDLE, chatError = true) }
                return@launch
            }
            val reply = ChatMessage(
                id = UUID.randomUUID().toString(),
                role = "assistant",
                content = outcome.text,
                reasoning = outcome.reasoning,
                thinkMs = outcome.thinkMs,
                ts = System.currentTimeMillis()
            )
            val latest = _ui.value.conversations.firstOrNull { it.id == conv.id } ?: return@launch
            val updated = latest.copy(messages = latest.messages + reply, updatedAt = System.currentTimeMillis())
            persistConversations(listOf(updated) + _ui.value.conversations.filter { it.id != updated.id })
            _ui.update {
                it.copy(
                    conversations = listOf(updated) + it.conversations.filter { c -> c.id != updated.id },
                    chatStatus = ChatStatus.WRITING,
                    chatError = false,
                    revealChars = 0
                )
            }
            revealJob = launch {
                val total = reply.content.length
                val steps = 26
                val stepDelay = (650L / steps).coerceAtLeast(16L)
                val inc = maxOf(1, total / steps + 1)
                var shown = 0
                while (shown < total) {
                    shown = minOf(total, shown + inc)
                    _ui.update { it.copy(revealChars = shown) }
                    delay(stepDelay)
                }
                _ui.update { it.copy(revealChars = -1, chatStatus = ChatStatus.IDLE) }
                if (_ui.value.settings.autoRead) speak(reply.id, reply.content)
            }
        }
    }

    fun regenerate() {
        val cur = _ui.value
        val conv = cur.conversations.firstOrNull { it.id == cur.activeConversationId } ?: return
        val msgs = conv.messages.toMutableList()
        while (msgs.isNotEmpty() && msgs.last().role == "assistant") msgs.removeAt(msgs.size - 1)
        val lastUser = msgs.lastOrNull() ?: return
        if (lastUser.role != "user") return
        msgs.removeAt(msgs.size - 1)
        val truncated = conv.copy(messages = msgs, updatedAt = System.currentTimeMillis())
        val list = if (msgs.isEmpty()) cur.conversations.filter { it.id != conv.id } else listOf(truncated) + cur.conversations.filter { it.id != conv.id }
        persistConversations(list)
        _ui.update { it.copy(conversations = list, activeConversationId = if (msgs.isEmpty()) null else conv.id) }
        click()
        sendMessage(lastUser.content)
    }

    private fun persistConversations(list: List<Conversation>) {
        repo.saveConversations(SolarStore.sortConversations(list))
    }

    // ---------- Tasks ----------

    fun addTask(rawText: String, fromVoice: Boolean = false) {
        val text = if (fromVoice) SolarStore.cleanVoiceTask(rawText) else rawText.trim()
        if (text.isEmpty()) return
        val (list, task) = SolarStore.addTask(_ui.value.tasks, text, System.currentTimeMillis())
        if (task == null) return
        _ui.update { it.copy(tasks = list) }
        repo.saveTasks(list)
        click()
    }

    fun toggleTask(id: String) {
        val list = SolarStore.toggleTask(_ui.value.tasks, id)
        _ui.update { it.copy(tasks = list) }
        repo.saveTasks(list)
        click()
    }

    fun clearCompleted() {
        val list = SolarStore.clearCompleted(_ui.value.tasks)
        if (list.size == _ui.value.tasks.size) return
        _ui.update { it.copy(tasks = list) }
        repo.saveTasks(list)
        click()
    }

    // ---------- Weather ----------

    fun loadWeather(force: Boolean = false) {
        val w = _ui.value.weather
        val fresh = w.snapshot != null && System.currentTimeMillis() - w.updatedAt < 10 * 60_000L
        if (!force && fresh) return
        if (w.loading) return
        _ui.update { it.copy(weather = it.weather.copy(loading = true, error = false)) }
        viewModelScope.launch {
            val s = SolarWeather.fetch(http, _ui.value.settings.lat, _ui.value.settings.lon, _ui.value.settings.city)
            if (s != null) {
                _ui.update { it.copy(weather = WeatherUi(loading = false, snapshot = s, error = false, updatedAt = System.currentTimeMillis())) }
            } else {
                _ui.update { it.copy(weather = it.weather.copy(loading = false, error = true)) }
            }
        }
    }

    fun setCity(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        _ui.update { it.copy(weather = it.weather.copy(loading = true, error = false)) }
        viewModelScope.launch {
            val geo = SolarWeather.geocode(http, q)
            if (geo == null) {
                _ui.update { it.copy(weather = it.weather.copy(loading = false, error = true)) }
                return@launch
            }
            val label = geo.name.ifBlank { q }
            val s = _ui.value.settings.copy(city = label, lat = geo.lat, lon = geo.lon)
            _ui.update { it.copy(settings = s) }
            repo.saveSettings(s)
            val snap = SolarWeather.fetch(http, geo.lat, geo.lon, label)
            if (snap != null) {
                _ui.update { it.copy(weather = WeatherUi(loading = false, snapshot = snap, error = false, updatedAt = System.currentTimeMillis())) }
            } else {
                _ui.update { it.copy(weather = it.weather.copy(loading = false, error = true)) }
            }
        }
    }

    // ---------- Headlines ----------

    fun loadHeadlines(categoryIndex: Int = _ui.value.headlines.category, force: Boolean = false) {
        val h = _ui.value.headlines
        val fresh = h.articles.isNotEmpty() && h.category == categoryIndex && System.currentTimeMillis() - h.updatedAt < 5 * 60_000L
        if (!force && fresh) return
        val idx = categoryIndex.coerceIn(0, SolarNews.CATEGORIES.size - 1)
        _ui.update { it.copy(headlines = it.headlines.copy(loading = true, error = false, category = idx)) }
        viewModelScope.launch {
            val list = SolarNews.fetch(http, idx)
            if (list.isNotEmpty()) {
                _ui.update { it.copy(headlines = HeadlinesUi(loading = false, articles = list, error = false, category = idx, updatedAt = System.currentTimeMillis())) }
            } else {
                _ui.update { it.copy(headlines = it.headlines.copy(loading = false, error = true)) }
            }
        }
    }

    fun openHeadline(article: NewsArticle) {
        click()
        _ui.update {
            it.copy(
                headlineDetail = HeadlineDetailUi(
                    link = article.link, title = article.title, publisher = article.publisher,
                    published = article.pubDate, snippet = article.snippet, summary = null, loading = true, error = false
                )
            )
        }
        summarizeHeadline()
    }

    fun regenerateHeadline() {
        val d = _ui.value.headlineDetail ?: return
        _ui.update { it.copy(headlineDetail = d.copy(summary = null, loading = true, error = false)) }
        summarizeHeadline()
    }

    private fun summarizeHeadline() {
        val d = _ui.value.headlineDetail ?: return
        viewModelScope.launch {
            val prompt = "Summarize this news story in two or three clear sentences for a reader wearing a spatial headset."
            val context = "[News story excerpt]\nHeadline: " + d.title + "\nSnippet: " + d.snippet.take(480)
            val out = ai.chat(
                listOf(AiMessage("user", prompt)),
                SolarAiEngine.ChatOpts(context = context, maxTokens = 420, temperature = 0.3, budgetMs = 26000L)
            )
            _ui.update { st ->
                val cur = st.headlineDetail ?: return@update st
                if (out.ok && out.text.isNotBlank()) st.copy(headlineDetail = cur.copy(summary = out.text, loading = false, error = false))
                else st.copy(headlineDetail = cur.copy(loading = false, error = true))
            }
        }
    }

    fun closeHeadline() {
        _ui.update { it.copy(headlineDetail = null) }
    }

    // ---------- Markets ----------

    fun loadMarkets(force: Boolean = false) {
        val m = _ui.value.markets
        val fresh = m.quotes.isNotEmpty() && System.currentTimeMillis() - m.updatedAt < 4 * 60_000L
        if (!force && fresh) return
        if (m.loading) return
        _ui.update { it.copy(markets = it.markets.copy(loading = true, error = false)) }
        viewModelScope.launch {
            val res = SolarMarkets.fetchAll(http)
            if (res.quotes.isNotEmpty()) {
                _ui.update { it.copy(markets = MarketsUi(loading = false, quotes = res.quotes, error = false, updatedAt = System.currentTimeMillis())) }
            } else {
                _ui.update { it.copy(markets = it.markets.copy(loading = false, error = true)) }
            }
        }
    }

    // ---------- Text to speech ----------

    fun speak(messageId: String, text: String) {
        if (_ui.value.speakingId == messageId) {
            stopSpeaking()
            return
        }
        click()
        _ui.update { it.copy(speakingId = messageId) }
        tts.speak(text)
    }

    fun stopSpeaking() {
        tts.stop()
        _ui.update { if (it.speakingId != null) it.copy(speakingId = null) else it }
    }

    override fun onCleared() {
        chatJob?.cancel()
        revealJob?.cancel()
        tts.shutdown()
        try { tone?.release() } catch (_: Exception) {}
        tone = null
        super.onCleared()
    }
}
