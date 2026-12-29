package app.solar.xr

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class ChatMessage(
    val id: String,
    val role: String,           // "user" | "assistant"
    val content: String,
    val reasoning: String = "",
    val thinkMs: Long = 0L,
    val ts: Long = 0L
)

data class Conversation(
    val id: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val messages: List<ChatMessage>
)

data class SolarTask(
    val id: String,
    val text: String,
    val done: Boolean,
    val createdAt: Long
)

data class XrSettings(
    val soundFeedback: Boolean = true,
    val autoRead: Boolean = false,
    val city: String = "New York",
    val lat: Double = 40.7128,
    val lon: Double = -74.0060,
    val dimEnvironment: Boolean = false
)

/**
 * Pure JVM JSON persistence for conversations, tasks and settings (org.json).
 * Used by the on-device repository and verified by the JVM unit tests.
 */
object SolarStore {

    fun encodeConversations(list: List<Conversation>): String {
        val arr = JSONArray()
        for (c in list) {
            val o = JSONObject()
            o.put("id", c.id)
            o.put("title", c.title)
            o.put("createdAt", c.createdAt)
            o.put("updatedAt", c.updatedAt)
            val msgs = JSONArray()
            for (m in c.messages) {
                val mo = JSONObject()
                mo.put("id", m.id)
                mo.put("role", m.role)
                mo.put("content", m.content)
                mo.put("reasoning", m.reasoning)
                mo.put("thinkMs", m.thinkMs)
                mo.put("ts", m.ts)
                msgs.put(mo)
            }
            o.put("messages", msgs)
            arr.put(o)
        }
        return arr.toString()
    }

    fun decodeConversations(raw: String?): List<Conversation> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<Conversation>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val msgs = ArrayList<ChatMessage>()
                val ma = o.optJSONArray("messages")
                if (ma != null) {
                    for (j in 0 until ma.length()) {
                        val mo = ma.optJSONObject(j) ?: continue
                        val content = mo.optString("content", "")
                        val role = mo.optString("role", "user")
                        if (content.isBlank() && mo.optString("reasoning", "").isBlank()) continue
                        msgs.add(
                            ChatMessage(
                                id = mo.optString("id", UUID.randomUUID().toString()),
                                role = role,
                                content = content,
                                reasoning = mo.optString("reasoning", ""),
                                thinkMs = mo.optLong("thinkMs", 0L),
                                ts = mo.optLong("ts", 0L)
                            )
                        )
                    }
                }
                if (msgs.isEmpty()) continue
                out.add(
                    Conversation(
                        id = o.optString("id", UUID.randomUUID().toString()),
                        title = o.optString("title", "Chat"),
                        createdAt = o.optLong("createdAt", 0L),
                        updatedAt = o.optLong("updatedAt", 0L),
                        messages = msgs
                    )
                )
            }
            sortConversations(out)
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun sortConversations(list: List<Conversation>): List<Conversation> =
        list.sortedByDescending { it.updatedAt }

    fun deleteConversation(list: List<Conversation>, id: String): List<Conversation> =
        list.filter { it.id != id }

    fun titleFor(text: String): String {
        val clean = text.replace(Regex("\\s+"), " ").trim()
        if (clean.isEmpty()) return "Chat"
        val cut = if (clean.length > 34) clean.take(34).trimEnd() + "…" else clean
        return cut.replaceFirstChar { it.uppercaseChar() }
    }

    fun encodeTasks(list: List<SolarTask>): String {
        val arr = JSONArray()
        for (t in list) {
            arr.put(JSONObject().put("id", t.id).put("text", t.text).put("done", t.done).put("createdAt", t.createdAt))
        }
        return arr.toString()
    }

    fun decodeTasks(raw: String?): List<SolarTask> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<SolarTask>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val text = o.optString("text", "").trim()
                if (text.isEmpty()) continue
                out.add(
                    SolarTask(
                        id = o.optString("id", UUID.randomUUID().toString()),
                        text = text,
                        done = o.optBoolean("done", false),
                        createdAt = o.optLong("createdAt", 0L)
                    )
                )
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addTask(list: List<SolarTask>, rawText: String, now: Long): Pair<List<SolarTask>, SolarTask?> {
        val text = rawText.replace(Regex("\\s+"), " ").trim()
        if (text.isEmpty()) return list to null
        val task = SolarTask(id = UUID.randomUUID().toString(), text = text, done = false, createdAt = now)
        return (list + task) to task
    }

    fun toggleTask(list: List<SolarTask>, id: String): List<SolarTask> =
        list.map { if (it.id == id) it.copy(done = !it.done) else it }

    fun clearCompleted(list: List<SolarTask>): List<SolarTask> =
        list.filter { !it.done }

    /** Turns a dictated task ("add a task to call mom", "remind me to …") into the task itself. */
    fun cleanVoiceTask(raw: String): String {
        var t = raw.replace(Regex("\\s+"), " ").trim()
        val prefixes = listOf(
            "please add a task to ", "please add task ", "add a task to ", "add a task ", "add task ",
            "add to my task list ", "add to my tasks ", "new task ", "task: ", "task ",
            "remind me to ", "remind me ", "don't forget to ", "remember to ", "note to self: ", "note to self "
        )
        for (p in prefixes) {
            if (t.startsWith(p, ignoreCase = true)) {
                t = t.substring(p.length).trim()
                break
            }
        }
        t = t.trimEnd('.', ',', '!', ';', ':').trim()
        return t.replaceFirstChar { it.uppercaseChar() }
    }

    fun encodeSettings(s: XrSettings): String = JSONObject()
        .put("soundFeedback", s.soundFeedback)
        .put("autoRead", s.autoRead)
        .put("city", s.city)
        .put("lat", s.lat)
        .put("lon", s.lon)
        .put("dimEnvironment", s.dimEnvironment)
        .toString()

    fun decodeSettings(raw: String?): XrSettings {
        if (raw.isNullOrBlank()) return XrSettings()
        return try {
            val o = JSONObject(raw)
            XrSettings(
                soundFeedback = o.optBoolean("soundFeedback", true),
                autoRead = o.optBoolean("autoRead", false),
                city = o.optString("city", "New York").ifBlank { "New York" },
                lat = o.optDouble("lat", 40.7128),
                lon = o.optDouble("lon", -74.0060),
                dimEnvironment = o.optBoolean("dimEnvironment", false)
            )
        } catch (_: Exception) {
            XrSettings()
        }
    }
}
