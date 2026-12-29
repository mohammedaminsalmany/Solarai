package app.darlex.workspace

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Solar 3.2.0 — one local task in the Tasks tab (persisted in darlex_data.json as `solarTasks`).
 * Optional fields keep older saves 100% backward compatible.
 */
data class SolarTask(
    val id: String = "",
    val title: String = "",
    val done: Boolean = false,
    val priority: String = TasksLogic.PRIORITY_NORMAL,
    val dueAt: Long = 0L,
    val createdAt: Long = 0L,
    val doneAt: Long = 0L
) {
    fun toJson(): JSONObject {
        val o = JSONObject()
        try {
            o.put("id", id)
            o.put("title", title)
            o.put("done", done)
            o.put("priority", TasksLogic.normalizePriority(priority))
            if (dueAt > 0L) o.put("dueAt", dueAt)
            if (createdAt > 0L) o.put("createdAt", createdAt)
            if (doneAt > 0L) o.put("doneAt", doneAt)
        } catch (_: Exception) {}
        return o
    }

    companion object {
        fun fromJson(o: JSONObject?): SolarTask? {
            if (o == null) return null
            val title = o.optString("title", "").trim().take(TasksLogic.TITLE_MAX)
            if (title.isEmpty()) return null
            return SolarTask(
                id = o.optString("id", "").ifBlank { TasksLogic.newId() },
                title = title,
                done = o.optBoolean("done", false),
                priority = TasksLogic.normalizePriority(o.optString("priority", TasksLogic.PRIORITY_NORMAL)),
                dueAt = o.optLong("dueAt", 0L).coerceAtLeast(0L),
                createdAt = o.optLong("createdAt", 0L).coerceAtLeast(0L),
                doneAt = o.optLong("doneAt", 0L).coerceAtLeast(0L)
            )
        }
    }
}

/**
 * Solar 3.2.0 — complete local Tasks manager logic (pure Kotlin, zero Android imports):
 * CRUD, priority, due-date presets and labels, filters, counters, "Clear completed" and JSON
 * round-trip for `darlex_data.json`.
 */
object TasksLogic {
    const val TITLE_MAX = 200
    const val PRIORITY_LOW = "low"
    const val PRIORITY_NORMAL = "normal"
    const val PRIORITY_HIGH = "high"

    const val FILTER_ALL = "all"
    const val FILTER_ACTIVE = "active"
    const val FILTER_DONE = "done"

    data class Priority(val id: String, val label: String, val rank: Int)
    data class Filter(val id: String, val label: String)

    val PRIORITIES: List<Priority> = listOf(
        Priority(PRIORITY_LOW, "Low", 0),
        Priority(PRIORITY_NORMAL, "Normal", 1),
        Priority(PRIORITY_HIGH, "High", 2)
    )
    val FILTERS: List<Filter> = listOf(
        Filter(FILTER_ALL, "All"),
        Filter(FILTER_ACTIVE, "Active"),
        Filter(FILTER_DONE, "Done")
    )

    fun normalizePriority(raw: String?): String {
        val p = (raw ?: "").trim().lowercase(Locale.ROOT)
        return if (p == PRIORITY_LOW || p == PRIORITY_HIGH) p else PRIORITY_NORMAL
    }

    fun priorityLabel(raw: String?): String =
        PRIORITIES.firstOrNull { it.id == normalizePriority(raw) }?.label ?: "Normal"

    fun priorityRank(raw: String?): Int =
        PRIORITIES.firstOrNull { it.id == normalizePriority(raw) }?.rank ?: 1

    fun normalizeFilter(raw: String?): String {
        val f = (raw ?: "").trim().lowercase(Locale.ROOT)
        return if (f == FILTER_ACTIVE || f == FILTER_DONE) f else FILTER_ALL
    }

    fun newId(): String = "t_" + System.currentTimeMillis().toString(36) + "_" + UUID.randomUUID().toString().substring(0, 6)

    /** Adds a task; a blank title is ignored and returns the list unchanged. */
    fun add(
        tasks: List<SolarTask>,
        title: String,
        priority: String = PRIORITY_NORMAL,
        dueAt: Long = 0L,
        now: Long = System.currentTimeMillis(),
        id: String = newId()
    ): List<SolarTask> {
        val clean = (title ?: "").trim().replace(Regex("""\s+"""), " ").take(TITLE_MAX)
        if (clean.isEmpty()) return tasks
        val task = SolarTask(
            id = id.ifBlank { newId() },
            title = clean,
            done = false,
            priority = normalizePriority(priority),
            dueAt = dueAt.coerceAtLeast(0L),
            createdAt = now,
            doneAt = 0L
        )
        return tasks + task
    }

    fun toggle(tasks: List<SolarTask>, id: String, now: Long = System.currentTimeMillis()): List<SolarTask> {
        val idx = tasks.indexOfFirst { it.id == id }
        if (idx < 0) return tasks
        val t = tasks[idx]
        val next = if (t.done) t.copy(done = false, doneAt = 0L) else t.copy(done = true, doneAt = now)
        return tasks.toMutableList().also { it[idx] = next }
    }

    fun setDone(tasks: List<SolarTask>, id: String, done: Boolean, now: Long = System.currentTimeMillis()): List<SolarTask> {
        return tasks.map { if (it.id == id) it.copy(done = done, doneAt = if (done) now else 0L) else it }
    }

    fun setPriority(tasks: List<SolarTask>, id: String, priority: String): List<SolarTask> {
        val p = normalizePriority(priority)
        return tasks.map { if (it.id == id) it.copy(priority = p) else it }
    }

    fun setDue(tasks: List<SolarTask>, id: String, dueAt: Long): List<SolarTask> {
        return tasks.map { if (it.id == id) it.copy(dueAt = dueAt.coerceAtLeast(0L)) else it }
    }

    fun rename(tasks: List<SolarTask>, id: String, title: String): List<SolarTask> {
        val clean = (title ?: "").trim().replace(Regex("""\s+"""), " ").take(TITLE_MAX)
        if (clean.isEmpty()) return tasks
        return tasks.map { if (it.id == id) it.copy(title = clean) else it }
    }

    fun delete(tasks: List<SolarTask>, id: String): List<SolarTask> = tasks.filterNot { it.id == id }

    /** Removes every completed task; active tasks keep their order. */
    fun clearCompleted(tasks: List<SolarTask>): List<SolarTask> = tasks.filterNot { it.done }

    fun activeCount(tasks: List<SolarTask>): Int = tasks.count { !it.done }

    fun doneCount(tasks: List<SolarTask>): Int = tasks.count { it.done }

    /** "3 active · 2 done" — always ASCII digits. */
    fun counterLabel(tasks: List<SolarTask>): String = "${activeCount(tasks)} active · ${doneCount(tasks)} done"

    fun filter(tasks: List<SolarTask>, filter: String): List<SolarTask> = when (normalizeFilter(filter)) {
        FILTER_ACTIVE -> tasks.filterNot { it.done }
        FILTER_DONE -> tasks.filter { it.done }
        else -> tasks
    }

    /**
     * Display order: active tasks first — higher priority first, then the nearest due date
     * (undated last), then the newest added first; completed tasks follow, most recently done first.
     */
    fun sortForDisplay(tasks: List<SolarTask>): List<SolarTask> {
        val active = tasks.filterNot { it.done }.sortedWith(
            compareByDescending<SolarTask> { priorityRank(it.priority) }
                .thenBy { if (it.dueAt > 0L) it.dueAt else Long.MAX_VALUE }
                .thenByDescending { it.createdAt }
        )
        val done = tasks.filter { it.done }.sortedWith(
            compareByDescending<SolarTask> { it.doneAt }.thenByDescending { it.createdAt }
        )
        return active + done
    }

    // ---- due dates (local-day granularity; dueAt = local start of the due day) ----

    fun startOfLocalDay(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
        val date = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()
        return date.atStartOfDay(zone).toInstant().toEpochMilli()
    }

    fun dayOffset(days: Int, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): Long {
        val date = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(days.toLong())
        return date.atStartOfDay(zone).toInstant().toEpochMilli()
    }

    /** Due-date preset: "today", "tomorrow" or anything else → 0 (none). */
    fun duePreset(kind: String, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): Long =
        when ((kind ?: "").trim().lowercase(Locale.ROOT)) {
            "today" -> dayOffset(0, now, zone)
            "tomorrow" -> dayOffset(1, now, zone)
            else -> 0L
        }

    /** "Today", "Tomorrow", "Overdue" or "Dec 30" (ASCII) — "" when no due date. */
    fun dueLabel(dueAt: Long, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
        if (dueAt <= 0L) return ""
        val due: LocalDate = Instant.ofEpochMilli(dueAt).atZone(zone).toLocalDate()
        val today: LocalDate = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return when {
            due.isBefore(today) -> "Overdue"
            due == today -> "Today"
            due == today.plusDays(1) -> "Tomorrow"
            else -> try {
                SimpleDateFormat("MMM d", Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone(zone) }.format(Date(dueAt))
            } catch (_: Exception) { "" }
        }
    }

    fun isOverdue(task: SolarTask, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): Boolean {
        if (task.done || task.dueAt <= 0L) return false
        return dueLabel(task.dueAt, now, zone) == "Overdue"
    }

    /** The one-tap "Ask Solar" prompt for a task. */
    fun askPrompt(task: SolarTask): String =
        "Help me with this task: \"${task.title.trim()}\". Break it into clear, small steps and tell me what to do first."

    // ---- persistence helpers (root JSON key "solarTasks") ----

    fun toJsonArray(tasks: List<SolarTask>): JSONArray {
        val arr = JSONArray()
        for (t in tasks) arr.put(t.toJson())
        return arr
    }

    fun fromJsonArray(arr: JSONArray?): List<SolarTask> {
        if (arr == null) return emptyList()
        val out = ArrayList<SolarTask>()
        val seen = HashSet<String>()
        for (i in 0 until arr.length()) {
            val t = SolarTask.fromJson(arr.optJSONObject(i)) ?: continue
            if (!seen.add(t.id)) continue
            out.add(t)
        }
        return out
    }
}
