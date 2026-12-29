package app.solar.wear

import android.content.Context
import java.io.File

/** On-device JSON files (conversations.json, tasks.json, settings.json) in the app's private space. */
class SolarRepository(context: Context) {
    private val dir: File = context.filesDir
    private val conversationsFile = File(dir, "conversations.json")
    private val tasksFile = File(dir, "tasks.json")
    private val settingsFile = File(dir, "settings.json")

    fun loadConversations(): List<Conversation> = SolarStore.decodeConversations(read(conversationsFile))
    fun saveConversations(list: List<Conversation>) = write(conversationsFile, SolarStore.encodeConversations(list))

    fun loadTasks(): List<SolarTask> = SolarStore.decodeTasks(read(tasksFile))
    fun saveTasks(list: List<SolarTask>) = write(tasksFile, SolarStore.encodeTasks(list))

    fun loadSettings(): WearSettings = SolarStore.decodeSettings(read(settingsFile))
    fun saveSettings(s: WearSettings) = write(settingsFile, SolarStore.encodeSettings(s))

    private fun read(f: File): String? = try {
        if (f.exists()) f.readText() else null
    } catch (_: Exception) {
        null
    }

    private fun write(f: File, text: String) {
        try {
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(text)
            if (f.exists()) f.delete()
            tmp.renameTo(f)
        } catch (_: Exception) {}
    }
}
