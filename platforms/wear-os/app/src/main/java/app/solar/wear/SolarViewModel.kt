package app.solar.wear

import android.app.Application
import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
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
enum class VoiceTarget { NEW_CHAT, ACTIVE_CHAT, NEW_TASK }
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
    val settings: WearSettings = WearSettings(),
    val chatStatus: ChatStatus = ChatStatus.IDLE,
    val revealChars: Int = -1,
    val chatError: Boolean = false,
    val weather: WeatherUi = WeatherUi(),
    val headlines: HeadlinesUi = HeadlinesUi(),
    val markets: MarketsUi = MarketsUi(),
    val headlineDetail: HeadlineDetailUi? = null,
    val speakingId: String? = null,
    val voiceTarget: VoiceTarget = VoiceTarget.NEW_CHAT,
    val typeMode: TypeMode = TypeMode.CHAT
)

class SolarViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = SolarRepository(app)
    private val http = SolarAiEngine.defaultHttp()
    private val ai = SolarAiEngine(http)
    private val tts = SolarTts(app)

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

    // ---------- Haptics ----------

    private fun haptic(ms: Long = 12L) {
        if (!_ui.value.settings.haptics) return
        try {
            val ctx = getApplication<Application>()
            val vib: Vibrator? =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    (ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)
                }
            if (vib != null && vib.hasVibrator()) {
                vib.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        } catch (_: Exception) {}
    }

    // ---------- Settings / modes ----------

    fun setHaptics(on: Boolean) {
        val s = _ui.value.settings.copy(haptics = on)
        _ui.update { it.copy(settings = s) }
        repo.saveSettings(s)
        if (on) haptic()
    }

    fun setAutoRead(on: Boolean) {
        val s = _ui.value.settings.copy(autoRead = on)
        _ui.update { it.copy(settings = s) }
        repo.saveSettings(s)
        if (!on) stopSpeaking()
        haptic()
    }

    fun setVoiceTarget(t: VoiceTarget) { _ui.update { it.copy(voiceTarget = t) } }
    fun setTypeMode(m: TypeMode) { _ui.update { it.copy(typeMode = m) } }

    // ---------- Chats ----------

    fun startNewChat() {
        chatJob?.cancel()
        revealJob?.cancel()
        _ui.update { it.copy(activeConversationId = null, chatStatus = ChatStatus.IDLE, revealChars = -1, chatError = false) }
    }

    fun openConversation(id: String) {
        chatJob?.cancel()
        revealJob?.cancel()
        _ui.update { it.copy(activeConversationId = id, chatStatus = ChatStatus.IDLE, revealChars = -1, chatError = false) }
    }

    fun deleteConversation(id: String) {
        val list = SolarStore.deleteConversation(_ui.value.conversations, id)
        val active = if (_ui.value.activeConversationId == id) null else _ui.value.activeConversationId
        _ui.update { it.copy(conversations = list, activeConversationId = active) }
        repo.saveConversations(list)
        haptic(18)
    }

    fun clearChats() {
        chatJob?.cancel()
        revealJob?.cancel()
        _ui.update { it.copy(conversations = emptyList(), activeConversationId = null, chatStatus = ChatStatus.IDLE, revealChars = -1, chatError = false) }
        repo.saveConversations(emptyList())
        haptic(24)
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
        haptic()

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
        haptic()
    }

    fun toggleTask(id: String) {
        val list = SolarStore.toggleTask(_ui.value.tasks, id)
        _ui.update { it.copy(tasks = list) }
        repo.saveTasks(list)
        haptic(16)
    }

    fun clearCompleted() {
        val list = SolarStore.clearCompleted(_ui.value.tasks)
        if (list.size == _ui.value.tasks.size) return
        _ui.update { it.copy(tasks = list) }
        repo.saveTasks(list)
        haptic(20)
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
        _ui.update { it.copy(headlines = it.headlines.copy(loading = true, error = false, category = idx), headlineDetail = null) }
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
            val prompt = "Summarize this news story in one or two short, clear sentences for a smartwatch reader."
            val context = "[News story excerpt]\nHeadline: " + d.title + "\nSnippet: " + d.snippet.take(480)
            val out = ai.chat(
                listOf(AiMessage("user", prompt)),
                SolarAiEngine.ChatOpts(context = context, maxTokens = 360, temperature = 0.3, budgetMs = 26000L)
            )
            _ui.update { st ->
                val cur = st.headlineDetail ?: return@update st
                if (out.ok && out.text.isNotBlank()) st.copy(headlineDetail = cur.copy(summary = out.text, loading = false, error = false))
                else st.copy(headlineDetail = cur.copy(loading = false, error = true))
            }
        }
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
        super.onCleared()
    }
}
