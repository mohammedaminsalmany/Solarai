package app.darlex.workspace

import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale

/**
 * Solar 2.9.1 — pure Kotlin core behind the five new Settings systems and the full-screen
 * Settings navigation: Devices, Shopping, Wallet, Archived chats and Storage & data.
 *
 * Zero Android imports so every rule (subtotal math, balance math, masked-last-4 validation,
 * archive filtering, device info formatting, ASCII size formatting and the full-screen page
 * gate) is unit-testable on the JVM.
 */

// ============================================================================
// Full-screen Settings navigation (v2.9.1)
// ============================================================================

object SettingsNav {
    /** Settings pages themselves. */
    const val SETTINGS = "settings"

    /** Every Settings section sub-page: always rendered full-screen, never as a rounded sheet. */
    val SUBPAGES: List<String> = listOf(
        "connectors", "permissions", "messaging_channels", "notifications", "browser_settings",
        "voice", "call_assistant", "app_lock", "memory", "devices", "shopping", "wallet", "archived_chats", "storage_data",
        "data_controls", "report_issue", "help_support", "legal_info"
    )

    /**
     * Chat-side pages (Open Search / Saved Replies / Statistics from the command palette) that
     * render full-screen only when they were opened from Settings (`returnPage == "settings"`).
     */
    val SHARED_SUBPAGES: List<String> = listOf("search", "saved", "stats")

    fun isFullScreenSettingsPage(page: String, returnPage: String?): Boolean =
        page == SETTINGS || page in SUBPAGES || (page in SHARED_SUBPAGES && returnPage == SETTINGS)

    /** True when the page still belongs to the rounded 38dp modal-sheet family. */
    fun isModalSubPage(page: String, returnPage: String?): Boolean =
        page != "chat" && !isFullScreenSettingsPage(page, returnPage)
}

// ============================================================================
// Shopping — local shopping list & order tracker
// ============================================================================

data class ShoppingItem(
    val id: String = DataStore.newId(),
    val name: String = "",
    val qty: Int = 1,
    val price: Double = 0.0,
    val note: String = "",
    val checked: Boolean = false,
    val createdAt: Long = 0L
) {
    fun toJson(): JSONObject {
        val o = JSONObject()
        try {
            o.put("id", id)
            o.put("name", name)
            o.put("qty", qty)
            o.put("price", price)
            o.put("note", note)
            o.put("checked", checked)
            o.put("createdAt", createdAt)
        } catch (_: Exception) {}
        return o
    }

    companion object {
        fun fromJson(o: JSONObject): ShoppingItem = ShoppingItem(
            id = o.optString("id", DataStore.newId()).takeIf { it.isNotBlank() } ?: DataStore.newId(),
            name = o.optString("name", "").take(80),
            qty = o.optInt("qty", 1).coerceIn(1, 9999),
            price = o.optDouble("price", 0.0).let { if (it.isNaN() || it < 0.0) 0.0 else it },
            note = o.optString("note", "").take(120),
            checked = o.optBoolean("checked", false),
            createdAt = o.optLong("createdAt", 0L)
        )
    }
}

data class ShoppingSettings(
    val currency: String = ShoppingRules.DEFAULT_CURRENCY,
    val items: List<ShoppingItem> = emptyList()
) {
    fun normalized(): ShoppingSettings = copy(currency = ShoppingRules.normalizeCurrency(currency))

    fun toJson(): JSONObject {
        val o = JSONObject()
        try {
            o.put("currency", ShoppingRules.normalizeCurrency(currency))
            val a = JSONArray()
            for (it in items) a.put(it.toJson())
            o.put("items", a)
        } catch (_: Exception) {}
        return o
    }

    companion object {
        fun fromJson(o: JSONObject?): ShoppingSettings {
            if (o == null) return ShoppingSettings()
            val items = ArrayList<ShoppingItem>()
            val a = o.optJSONArray("items")
            if (a != null) for (i in 0 until a.length()) {
                val io = a.optJSONObject(i)
                if (io != null) items.add(ShoppingItem.fromJson(io))
            }
            return ShoppingSettings(
                currency = ShoppingRules.normalizeCurrency(o.optString("currency", ShoppingRules.DEFAULT_CURRENCY)),
                items = items
            )
        }
    }
}

object ShoppingRules {
    const val DEFAULT_CURRENCY = "USD"

    /** English-only currency picker (ASCII codes, no foreign symbols). */
    val CURRENCIES: List<Pair<String, String>> = listOf(
        "USD" to "USD", "EUR" to "EUR", "GBP" to "GBP", "IRR" to "IRR", "AED" to "AED",
        "TRY" to "TRY", "CAD" to "CAD", "AUD" to "AUD", "JPY" to "JPY", "CNY" to "CNY", "INR" to "INR"
    )

    fun normalizeCurrency(code: String?): String {
        val c = code?.trim()?.uppercase(Locale.ROOT) ?: ""
        return if (CURRENCIES.any { it.first == c }) c else DEFAULT_CURRENCY
    }

    /** ASCII 0-9 money label, e.g. "USD 12.50". */
    fun formatMoney(currency: String, amount: Double): String {
        val safe = if (amount.isNaN() || amount < 0.0) 0.0 else amount
        return EnglishDigits.format("%s %.2f", normalizeCurrency(currency), safe)
    }

    fun parsePrice(input: String): Double? {
        val t = input.trim().replace(",", "")
        if (t.isEmpty()) return 0.0
        val v = t.toDoubleOrNull() ?: return null
        if (v.isNaN() || v.isInfinite() || v < 0.0) return null
        return v
    }

    fun addItem(
        items: List<ShoppingItem>,
        name: String,
        qty: Int = 1,
        price: Double = 0.0,
        note: String = "",
        now: Long = System.currentTimeMillis()
    ): List<ShoppingItem> {
        val n = name.trim()
        if (n.isEmpty()) return items
        val item = ShoppingItem(
            name = n.take(80),
            qty = qty.coerceIn(1, 9999),
            price = if (price.isNaN() || price < 0.0) 0.0 else price,
            note = note.trim().take(120),
            checked = false,
            createdAt = now
        )
        return items + item
    }

    fun toggle(items: List<ShoppingItem>, id: String): List<ShoppingItem> =
        items.map { if (it.id == id) it.copy(checked = !it.checked) else it }

    fun delete(items: List<ShoppingItem>, id: String): List<ShoppingItem> =
        items.filter { it.id != id }

    fun clearChecked(items: List<ShoppingItem>): List<ShoppingItem> =
        items.filter { !it.checked }

    fun count(items: List<ShoppingItem>): Int = items.size

    fun checkedCount(items: List<ShoppingItem>): Int = items.count { it.checked }

    /** Estimated subtotal of every item on the list (qty × unit price). */
    fun subtotal(items: List<ShoppingItem>): Double =
        round2(items.sumOf { it.qty.coerceAtLeast(1) * it.price.coerceAtLeast(0.0) })

    fun round2(v: Double): Double = Math.round(v * 100.0) / 100.0
}

// ============================================================================
// Wallet — local budget & expense wallet
// ============================================================================

data class WalletTransaction(
    val id: String = DataStore.newId(),
    val kind: String = WalletRules.KIND_EXPENSE,
    val amount: Double = 0.0,
    val title: String = "",
    val category: String = "General",
    val ts: Long = 0L
) {
    fun toJson(): JSONObject {
        val o = JSONObject()
        try {
            o.put("id", id)
            o.put("kind", WalletRules.normalizeKind(kind))
            o.put("amount", amount)
            o.put("title", title)
            o.put("category", category)
            o.put("ts", ts)
        } catch (_: Exception) {}
        return o
    }

    companion object {
        fun fromJson(o: JSONObject): WalletTransaction = WalletTransaction(
            id = o.optString("id", DataStore.newId()).takeIf { it.isNotBlank() } ?: DataStore.newId(),
            kind = WalletRules.normalizeKind(o.optString("kind", WalletRules.KIND_EXPENSE)),
            amount = o.optDouble("amount", 0.0).let { if (it.isNaN() || it < 0.0) 0.0 else it },
            title = o.optString("title", "").take(60),
            category = o.optString("category", "General").take(30),
            ts = o.optLong("ts", 0L)
        )
    }
}

/**
 * Display-only saved card: label + last 4 digits + expiry. By construction the model has no
 * field for a full card number or a CVV — those are never accepted nor stored.
 */
data class SavedCard(
    val label: String = "",
    val last4: String = "",
    val expiry: String = ""
) {
    fun toJson(): JSONObject {
        val o = JSONObject()
        try {
            o.put("label", label)
            o.put("last4", last4)
            o.put("expiry", expiry)
        } catch (_: Exception) {}
        return o
    }

    companion object {
        fun fromJson(o: JSONObject): SavedCard {
            val last4 = o.optString("last4", "").filter { it in '0'..'9' }
            return SavedCard(
                label = o.optString("label", "").take(30),
                last4 = if (WalletRules.isValidLast4(last4)) last4 else "",
                expiry = o.optString("expiry", "").take(5)
            )
        }
    }
}

data class WalletData(
    val currency: String = "USD",
    val monthlyBudget: Double = 0.0,
    val transactions: List<WalletTransaction> = emptyList(),
    val cards: List<SavedCard> = emptyList()
) {
    fun normalized(): WalletData = copy(
        currency = WalletRules.normalizeCurrency(currency),
        monthlyBudget = if (monthlyBudget.isNaN() || monthlyBudget < 0.0) 0.0 else WalletRules.round2(monthlyBudget),
        cards = cards.filter { WalletRules.isValidLast4(it.last4) && it.label.isNotBlank() }
    )

    fun toJson(): JSONObject {
        val o = JSONObject()
        try {
            o.put("currency", WalletRules.normalizeCurrency(currency))
            o.put("monthlyBudget", WalletRules.round2(monthlyBudget.coerceAtLeast(0.0)))
            val ta = JSONArray()
            for (t in transactions) ta.put(t.toJson())
            o.put("transactions", ta)
            val ca = JSONArray()
            for (c in cards) ca.put(c.toJson())
            o.put("cards", ca)
        } catch (_: Exception) {}
        return o
    }

    companion object {
        fun fromJson(o: JSONObject?): WalletData {
            if (o == null) return WalletData()
            val txs = ArrayList<WalletTransaction>()
            val ta = o.optJSONArray("transactions")
            if (ta != null) for (i in 0 until ta.length()) {
                val to = ta.optJSONObject(i)
                if (to != null) txs.add(WalletTransaction.fromJson(to))
            }
            val cards = ArrayList<SavedCard>()
            val ca = o.optJSONArray("cards")
            if (ca != null) for (i in 0 until ca.length()) {
                val co = ca.optJSONObject(i)
                if (co != null) {
                    val card = SavedCard.fromJson(co)
                    if (WalletRules.isValidLast4(card.last4) && card.label.isNotBlank()) cards.add(card)
                }
            }
            return WalletData(
                currency = WalletRules.normalizeCurrency(o.optString("currency", "USD")),
                monthlyBudget = o.optDouble("monthlyBudget", 0.0).let { if (it.isNaN() || it < 0.0) 0.0 else it },
                transactions = txs,
                cards = cards
            )
        }
    }
}

data class CardParseResult(val card: SavedCard? = null, val error: String? = null)

object WalletRules {
    const val KIND_INCOME = "income"
    const val KIND_EXPENSE = "expense"

    val KINDS: List<Pair<String, String>> = listOf(KIND_EXPENSE to "Expense", KIND_INCOME to "Income")

    val CURRENCIES: List<Pair<String, String>> = ShoppingRules.CURRENCIES

    val CATEGORIES: List<Pair<String, String>> = listOf(
        "general" to "General", "food" to "Food", "transport" to "Transport", "bills" to "Bills",
        "shopping" to "Shopping", "health" to "Health", "education" to "Education", "fun" to "Fun", "other" to "Other"
    )

    fun normalizeCurrency(code: String?): String = ShoppingRules.normalizeCurrency(code)
    fun normalizeKind(kind: String?): String = if (kind == KIND_INCOME) KIND_INCOME else KIND_EXPENSE
    fun normalizeCategory(c: String?): String {
        val raw = c?.trim().orEmpty()
        val hit = CATEGORIES.firstOrNull { it.first.equals(raw, ignoreCase = true) || it.second.equals(raw, ignoreCase = true) }
        return hit?.second ?: "General"
    }

    fun formatMoney(currency: String, amount: Double): String = ShoppingRules.formatMoney(currency, amount)

    /** Signed ASCII label for a transaction row: "+USD 20.00" or "-USD 5.50". */
    fun formatSigned(currency: String, kind: String, amount: Double): String =
        (if (normalizeKind(kind) == KIND_INCOME) "+" else "-") + formatMoney(currency, amount)

    fun parseAmount(input: String): Double? = ShoppingRules.parsePrice(input)

    fun round2(v: Double): Double = Math.round(v * 100.0) / 100.0

    fun validateTransaction(kind: String, amount: Double, title: String): String? {
        if (amount.isNaN() || amount.isInfinite() || amount <= 0.0) return "Enter an amount greater than 0."
        if (title.trim().isEmpty()) return "Add a short title."
        return null
    }

    fun addTransaction(
        data: WalletData,
        kind: String,
        amount: Double,
        title: String,
        category: String,
        now: Long = System.currentTimeMillis()
    ): WalletData {
        if (validateTransaction(kind, amount, title) != null) return data
        val tx = WalletTransaction(
            kind = normalizeKind(kind),
            amount = round2(amount),
            title = title.trim().take(60),
            category = normalizeCategory(category),
            ts = now
        )
        return data.copy(transactions = listOf(tx) + data.transactions)
    }

    fun deleteTransaction(data: WalletData, id: String): WalletData =
        data.copy(transactions = data.transactions.filter { it.id != id })

    fun totalIncome(txs: List<WalletTransaction>): Double =
        round2(txs.filter { normalizeKind(it.kind) == KIND_INCOME }.sumOf { it.amount })

    fun totalExpenses(txs: List<WalletTransaction>): Double =
        round2(txs.filter { normalizeKind(it.kind) != KIND_INCOME }.sumOf { it.amount })

    /** Current balance = all income minus all expenses. */
    fun balance(data: WalletData): Double = round2(totalIncome(data.transactions) - totalExpenses(data.transactions))

    fun isSameMonth(ts: Long, nowMs: Long): Boolean {
        val a = Calendar.getInstance()
        val b = Calendar.getInstance()
        a.timeInMillis = ts
        b.timeInMillis = nowMs
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.MONTH) == b.get(Calendar.MONTH)
    }

    /** Expenses recorded in the same calendar month as [nowMs]. */
    fun monthlySpending(data: WalletData, nowMs: Long): Double =
        round2(data.transactions.filter { normalizeKind(it.kind) == KIND_EXPENSE && isSameMonth(it.ts, nowMs) }.sumOf { it.amount })

    /** Budget remaining for this month, or the current balance when no monthly budget is set. */
    fun budgetRemaining(data: WalletData, nowMs: Long): Double =
        if (data.monthlyBudget > 0.0) round2(data.monthlyBudget - monthlySpending(data, nowMs)) else balance(data)

    fun savedCardCount(data: WalletData): Int = data.cards.size

    // ---- Masked last-4 validation — full PANs and CVVs are rejected, never stored ----

    fun isValidLast4(s: String): Boolean = s.length == 4 && s.all { it in '0'..'9' }

    fun isValidExpiry(s: String): Boolean {
        val m = Regex("^(\\d{2})/(\\d{2})$").find(s.trim()) ?: return false
        val month = m.groupValues[1].toInt()
        return month in 1..12
    }

    /** True when the typed input looks like a full card number (more than the last 4 digits). */
    fun looksLikeFullPan(raw: String): Boolean = raw.filter { it in '0'..'9' }.length > 4

    /** True when the typed input could be a 3-digit security code (CVV) — also refused. */
    fun looksLikeCvv(raw: String): Boolean {
        val digits = raw.filter { it in '0'..'9' }
        return digits.length == 3
    }

    /**
     * Accepts ONLY a friendly label, exactly the last 4 digits and an MM/YY expiry.
     * A 12–19 digit PAN, a 3-digit CVV or anything longer than 4 digits is rejected.
     */
    fun parseCard(label: String, last4Input: String, expiry: String): CardParseResult {
        val l = label.trim()
        val digits = last4Input.filter { it in '0'..'9' }
        if (l.isEmpty()) return CardParseResult(error = "Add a card label.")
        if (digits.isEmpty()) return CardParseResult(error = "Enter the last 4 digits.")
        if (digits.length > 4) return CardParseResult(error = "Only the last 4 digits can be saved. Full card numbers and CVVs are never stored.")
        if (looksLikeCvv(last4Input)) return CardParseResult(error = "That looks like a 3-digit security code (CVV). Only the last 4 digits of the card are allowed.")
        if (!isValidExpiry(expiry)) return CardParseResult(error = "Use MM/YY for the expiry date.")
        return CardParseResult(card = SavedCard(label = l.take(30), last4 = digits, expiry = expiry.trim()))
    }

    /** ASCII display label for a saved card, e.g. "Visa · **** 4242 · 08/27". */
    fun describeCard(card: SavedCard): String = card.label + " · **** " + card.last4 + " · " + card.expiry

    fun addCard(data: WalletData, label: String, last4Input: String, expiry: String): Pair<WalletData, String?> {
        val parsed = parseCard(label, last4Input, expiry)
        if (parsed.card == null) return data to (parsed.error ?: "Couldn't save that card.")
        return data.copy(cards = data.cards + parsed.card) to null
    }

    fun deleteCard(data: WalletData, index: Int): WalletData =
        if (index !in data.cards.indices) data else data.copy(cards = data.cards.filterIndexed { i, _ -> i != index })
}

// ============================================================================
// Devices — local device info formatters (pure)
// ============================================================================

object DevicesInfo {
    const val STATUS_CONNECTED = "Connected · This device"

    /** "Samsung Galaxy A35" from Build.MANUFACTURER + Build.MODEL (never doubled when the model starts with the brand). */
    fun phoneTitle(manufacturer: String, model: String): String {
        val m = manufacturer.trim()
        val md = model.trim()
        return when {
            m.isEmpty() && md.isEmpty() -> "Android phone"
            md.isEmpty() -> m
            m.isEmpty() -> md
            md.lowercase(Locale.ROOT).startsWith(m.lowercase(Locale.ROOT)) -> md
            else -> "$m $md"
        }
    }

    fun nicknameOrDefault(nickname: String, manufacturer: String, model: String): String =
        nickname.trim().ifEmpty { phoneTitle(manufacturer, model) }

    fun nicknameError(raw: String): String? =
        if (raw.trim().length > 40) "Keep the nickname under 40 characters." else null

    fun androidLine(androidVersion: String, solarVersion: String = SolarInfo.VERSION_NAME + " (" + SolarInfo.VERSION_CODE + ")"): String =
        "Android " + androidVersion.trim().ifBlank { "Unknown" } + " · Solar " + solarVersion

    fun batteryLine(percent: Int, charging: Boolean): String = when {
        percent < 0 || percent > 100 -> "Battery level unavailable"
        charging -> "Battery $percent% · Charging"
        else -> "Battery $percent%"
    }

    /**
     * Honest paired-device status. On Android 12+ (API 31) listing paired Bluetooth devices
     * needs the runtime BLUETOOTH_CONNECT permission, which Solar NEVER asks for on launch —
     * the status says so and the names stay hidden until the user taps Check paired devices.
     */
    fun pairedStatus(apiLevel: Int, permissionGranted: Boolean, bluetoothAvailable: Boolean, pairedNames: List<String>): String = when {
        !bluetoothAvailable -> "Bluetooth is not available on this device."
        apiLevel >= 31 && !permissionGranted -> "Bluetooth permission not granted — tap Check paired devices to allow it. No device names are read until then."
        pairedNames.isEmpty() -> "No paired Bluetooth devices found."
        pairedNames.size == 1 -> "1 paired Bluetooth device"
        else -> pairedNames.size.toString() + " paired Bluetooth devices"
    }
}

// ============================================================================
// Storage & data — real size / breakdown formatting (pure)
// ============================================================================

data class StorageRow(val label: String, val value: String, val detail: String)

object StorageInfo {
    /** ASCII 0-9 size label (B / KB / MB), pinned to Locale.US. */
    fun formatSize(bytes: Long): String {
        val b = bytes.coerceAtLeast(0L)
        return when {
            b < 1024L -> "$b B"
            b < 1048576L -> EnglishDigits.format("%.1f KB", b / 1024.0)
            else -> EnglishDigits.format("%.1f MB", b / 1048576.0)
        }
    }

    fun fileCount(dir: java.io.File): Int = try {
        if (!dir.exists()) 0 else dir.walkTopDown().count { it.isFile }
    } catch (_: Throwable) { 0 }

    fun dirBytes(dir: java.io.File): Long = try {
        if (!dir.exists()) 0L else dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    } catch (_: Throwable) { 0L }

    fun breakdown(
        dataBytes: Long,
        activeChats: Int,
        archivedChats: Int,
        generatedFiles: Int,
        generatedBytes: Long,
        browserCacheEntries: Int,
        reportFiles: Int,
        reportBytes: Long
    ): List<StorageRow> = listOf(
        StorageRow("Chats & messages", formatSize(dataBytes), "$activeChats active · $archivedChats archived"),
        StorageRow("Generated images", formatSize(generatedBytes), "$generatedFiles " + (if (generatedFiles == 1) "file" else "files")),
        StorageRow("Browser reader cache", "$browserCacheEntries " + (if (browserCacheEntries == 1) "entry" else "entries"), "Cached pages in memory"),
        StorageRow("Issue reports", formatSize(reportBytes), "$reportFiles " + (if (reportFiles == 1) "file" else "files"))
    )
}

// ============================================================================
// Archived chats — pure archive helpers
// ============================================================================

object ChatArchive {
    fun active(chats: List<DarlexChat>): List<DarlexChat> = chats.filter { !it.archived }
    fun archived(chats: List<DarlexChat>): List<DarlexChat> = chats.filter { it.archived }
    fun activeCount(chats: List<DarlexChat>): Int = chats.count { !it.archived }
    fun archivedCount(chats: List<DarlexChat>): Int = chats.count { it.archived }

    fun setArchived(chats: List<DarlexChat>, id: String, archived: Boolean): List<DarlexChat> =
        chats.map { if (it.id == id) it.copy(archived = archived) else it }

    fun toggleArchived(chats: List<DarlexChat>, id: String): List<DarlexChat> =
        chats.map { if (it.id == id) it.copy(archived = !it.archived) else it }
}
