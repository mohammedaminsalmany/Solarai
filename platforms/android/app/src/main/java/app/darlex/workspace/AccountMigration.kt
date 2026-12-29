package app.darlex.workspace

import java.io.File
import java.nio.charset.StandardCharsets

/**
 * Solar 3.1.0 — the user account & profile system was removed.
 *
 * Upgrading from 2.10.1–3.0.0 must never lose a single chat, memory, summary or screened call
 * that lived in an old `account_<id>.json` file. On the first launch after the update this
 * migration merges every legacy account file back into the single local `darlex_data.json`
 * (union by id, newest wins, zero duplicates), renames the legacy files to `*.migrated`
 * backups and writes a marker so the migration runs exactly once.
 *
 * Pure Kotlin (no Android imports) so the JVM unit tests can prove zero data loss.
 */
data class AccountMigrationResult(
    val ran: Boolean = false,
    val accountFilesMerged: Int = 0,
    val chatsMerged: Int = 0,
    val memoriesMerged: Int = 0,
    val summariesMerged: Int = 0,
    val screenedCallsMerged: Int = 0
)

object AccountMigration {
    const val ACCOUNTS_FILE = "darlex_accounts.json"
    const val ACCOUNT_FILE_PREFIX = "account_"
    const val DONE_MARKER = "account_migration_v1.done"
    const val MIGRATED_SUFFIX = ".migrated"

    fun markerFile(dir: File): File = File(dir, DONE_MARKER)

    /** Every legacy `account_<id>.json` file still waiting to be merged (ignores *.migrated). */
    fun legacyAccountFiles(dir: File): List<File> {
        val list = dir.listFiles() ?: return emptyList()
        return list.filter { f ->
            f.isFile && f.name.startsWith(ACCOUNT_FILE_PREFIX) && f.name.endsWith(".json")
        }.sortedBy { it.name }
    }

    fun hasLegacyData(dir: File): Boolean =
        File(dir, ACCOUNTS_FILE).exists() || legacyAccountFiles(dir).isNotEmpty()

    private fun activeChatIdFromAccountsFile(dir: File): String? {
        val f = File(dir, ACCOUNTS_FILE)
        if (!f.exists()) return null
        return try {
            val o = org.json.JSONObject(f.readText(StandardCharsets.UTF_8))
            o.optString("activeAccountId", "").trim().takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }

    /** Removes duplicate messages inside a chat (same role, timestamp and content). */
    private fun dedupeMessages(chat: DarlexChat): DarlexChat {
        if (chat.messages.size < 2) return chat
        val seen = HashSet<String>()
        val out = ArrayList<DarlexMessage>(chat.messages.size)
        for (m in chat.messages) {
            val key = m.role + "|" + m.ts + "|" + m.content + "|" + (m.shown ?: "")
            if (seen.add(key)) out.add(m)
        }
        return if (out.size == chat.messages.size) chat else chat.copy(messages = out)
    }

    private fun newerChat(local: DarlexChat, remote: DarlexChat): DarlexChat {
        val winner = when {
            remote.updatedAt > local.updatedAt -> remote
            local.updatedAt > remote.updatedAt -> local
            remote.messages.size > local.messages.size -> remote
            else -> local
        }
        return dedupeMessages(winner)
    }

    /**
     * Deterministic merge of [remote]'s content into [local]: union by id, newest record wins,
     * device-level fields of [local] (settings, prompts, saved replies, quota, onboarding) are
     * never touched.
     */
    fun mergeStates(local: DarlexState, remote: DarlexState): DarlexState {
        val chatById = LinkedHashMap<String, DarlexChat>()
        for (c in local.chats) chatById[c.id] = c
        for (c in remote.chats) {
            val cur = chatById[c.id]
            chatById[c.id] = if (cur == null) c else newerChat(cur, c)
        }
        val chats = chatById.values.sortedByDescending { it.updatedAt }

        val memById = LinkedHashMap<String, MemoryItem>()
        for (m in local.memoryItems) memById[m.id] = m
        for (m in remote.memoryItems) {
            val cur = memById[m.id]
            memById[m.id] = if (cur == null) m else if (m.updatedAt > cur.updatedAt) m else cur
        }
        val memories = SolarMemory.capItems(memById.values.sortedByDescending { it.updatedAt })

        val sumById = LinkedHashMap<String, ChatMemorySummary>()
        for (s in local.chatMemorySummaries) sumById[s.chatId] = s
        for (s in remote.chatMemorySummaries) {
            val cur = sumById[s.chatId]
            sumById[s.chatId] = if (cur == null) s else if (s.updatedAt > cur.updatedAt) s else cur
        }
        val summaries = SolarMemory.capSummaries(sumById.values.sortedByDescending { it.updatedAt })

        val calls = ScreenedCalls.merge(local.screenedCalls, remote.screenedCalls)

        val localActive = local.activeChatId?.takeIf { id -> chats.any { it.id == id } }
        val remoteActive = remote.activeChatId?.takeIf { id -> chats.any { it.id == id } }
        return local.copy(
            chats = chats,
            memoryItems = memories,
            chatMemorySummaries = summaries,
            screenedCalls = calls,
            activeChatId = localActive ?: remoteActive
        )
    }

    private fun writeMarker(dir: File) {
        try {
            dir.mkdirs()
            markerFile(dir).writeText("migrated v1 " + System.currentTimeMillis() + "\n", StandardCharsets.UTF_8)
        } catch (_: Exception) {}
    }

    /**
     * Runs the one-time legacy-account merge. Safe to call on every launch: a completed marker
     * makes it a no-op. When nothing legacy exists it just writes the marker. If saving fails
     * nothing is renamed or marked, so the next launch retries.
     */
    fun migrate(dir: File): AccountMigrationResult {
        if (markerFile(dir).exists()) return AccountMigrationResult()
        val files = legacyAccountFiles(dir)
        val meta = File(dir, ACCOUNTS_FILE)
        if (files.isEmpty() && !meta.exists()) {
            writeMarker(dir)
            return AccountMigrationResult()
        }
        val before = DataStore.load(dir)
        var merged = before
        var mergedFiles = 0
        for (f in files) {
            val content = try { DataStore.loadFile(f) } catch (_: Exception) { DarlexState() }
            val hasContent = content.chats.isNotEmpty() || content.memoryItems.isNotEmpty() ||
                content.chatMemorySummaries.isNotEmpty() || content.screenedCalls.isNotEmpty()
            if (hasContent) {
                merged = mergeStates(merged, content)
                mergedFiles++
            }
        }
        // Prefer an account's active chat only when the main file has none.
        if (merged.activeChatId == null && activeChatIdFromAccountsFile(dir) != null) {
            val fav = merged.chats.firstOrNull { it.id == activeChatIdFromAccountsFile(dir) }
            if (fav != null) merged = merged.copy(activeChatId = fav.id)
        }
        // Save the merged workspace into the single local darlex_data.json.
        if (!DataStore.save(merged, dir)) return AccountMigrationResult()
        // Keep every legacy file as a *.migrated backup (never deleted).
        for (f in files) {
            try { f.renameTo(File(dir, f.name + MIGRATED_SUFFIX)) } catch (_: Exception) {}
        }
        if (meta.exists()) {
            try { meta.renameTo(File(dir, meta.name + MIGRATED_SUFFIX)) } catch (_: Exception) {}
        }
        writeMarker(dir)
        return AccountMigrationResult(
            ran = true,
            accountFilesMerged = mergedFiles,
            chatsMerged = (merged.chats.size - before.chats.size).coerceAtLeast(0),
            memoriesMerged = (merged.memoryItems.size - before.memoryItems.size).coerceAtLeast(0),
            summariesMerged = (merged.chatMemorySummaries.size - before.chatMemorySummaries.size).coerceAtLeast(0),
            screenedCallsMerged = (merged.screenedCalls.size - before.screenedCalls.size).coerceAtLeast(0)
        )
    }
}
