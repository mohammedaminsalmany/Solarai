package app.darlex.workspace

import app.darlex.workspace.data.DeviceFormat
import org.json.JSONObject

/**
 * Solar 2.9.0 — Report an issue: a real local bug / feedback report.
 *
 * A report carries ONLY the category, the short description the user typed, and — when the
 * "Include device & app info" toggle is on — the app version, Android version and device
 * model. Chat contents, saved replies, prompts and secrets are never read or included.
 * Reports are saved as JSON files under filesDir/reports/ and can be shared through the
 * Android share sheet; Solar is local-first and has no upload server.
 */
data class IssueReport(
    val category: String = IssueReports.CAT_BUG,
    val description: String = "",
    val includeDeviceInfo: Boolean = false,
    val appVersion: String = SolarInfo.VERSION,
    val androidVersion: String = "",
    val deviceModel: String = "",
    val createdAt: Long = 0L
)

object IssueReports {
    const val CAT_BUG = "bug"
    const val CAT_FEATURE = "feature"
    const val CAT_PERFORMANCE = "performance"
    const val CAT_OTHER = "other"

    const val APP_SECTION = "issue report"

    val CATEGORIES: List<Pair<String, String>> = listOf(
        CAT_BUG to "Bug",
        CAT_FEATURE to "Feature request",
        CAT_PERFORMANCE to "Performance",
        CAT_OTHER to "Other"
    )

    val CATEGORY_IDS: List<String> = CATEGORIES.map { it.first }

    /** The exact keys a saved report may contain — audited by tests: nothing else. */
    val JSON_KEYS: List<String> = listOf(
        "category", "description", "includeDeviceInfo", "appVersion",
        "androidVersion", "deviceModel", "createdAt"
    )

    fun categoryLabel(id: String): String =
        CATEGORIES.firstOrNull { it.first == normalizeCategory(id) }?.second ?: "Other"

    fun normalizeCategory(id: String?): String =
        if (id != null && CATEGORY_IDS.contains(id)) id else CAT_OTHER

    /** Inline validation message for the description field, or null when it is usable. */
    fun validateDescription(text: String): String? =
        if (text.trim().isEmpty()) "Add a short description of the issue." else null

    fun build(
        category: String,
        description: String,
        includeDeviceInfo: Boolean,
        androidVersion: String = "",
        deviceModel: String = "",
        nowMillis: Long = System.currentTimeMillis()
    ): IssueReport = IssueReport(
        category = normalizeCategory(category),
        description = description.trim(),
        includeDeviceInfo = includeDeviceInfo,
        appVersion = SolarInfo.VERSION,
        androidVersion = if (includeDeviceInfo) androidVersion.trim() else "",
        deviceModel = if (includeDeviceInfo) deviceModel.trim() else "",
        createdAt = nowMillis
    )

    fun toJson(r: IssueReport): JSONObject {
        val o = JSONObject()
        try {
            o.put("category", normalizeCategory(r.category))
            o.put("description", r.description.trim())
            o.put("includeDeviceInfo", r.includeDeviceInfo)
            o.put("appVersion", SolarInfo.VERSION)
            o.put("androidVersion", if (r.includeDeviceInfo) r.androidVersion else "")
            o.put("deviceModel", if (r.includeDeviceInfo) r.deviceModel else "")
            o.put("createdAt", r.createdAt)
        } catch (_: Exception) {}
        return o
    }

    fun fromJson(o: JSONObject): IssueReport = IssueReport(
        category = normalizeCategory(o.optString("category", CAT_OTHER)),
        description = o.optString("description", ""),
        includeDeviceInfo = o.optBoolean("includeDeviceInfo", false),
        appVersion = SolarInfo.VERSION,
        androidVersion = o.optString("androidVersion", ""),
        deviceModel = o.optString("deviceModel", ""),
        createdAt = o.optLong("createdAt", 0L)
    )

    /** File name for a saved report — ASCII digits only. */
    fun fileName(nowMillis: Long): String = "report_" + nowMillis.toString() + ".json"

    /** "Solar 2.9.3 (54) · Android 15 · SM-A356B" preview line for the toggle. */
    fun deviceLine(androidVersion: String, deviceModel: String): String {
        val parts = ArrayList<String>()
        parts.add(SolarInfo.VERSION)
        if (androidVersion.isNotBlank()) parts.add("Android " + androidVersion.trim())
        if (deviceModel.isNotBlank()) parts.add(deviceModel.trim())
        return parts.joinToString(" · ")
    }

    /** Shareable plain-text report. Version/device lines appear only when the toggle was on. */
    fun toText(r: IssueReport): String {
        val sb = StringBuilder()
        sb.append("Solar ").append(SolarInfo.VERSION_NAME).append(" — Issue report\n")
        sb.append("Category: ").append(categoryLabel(r.category)).append('\n')
        sb.append("Description: ").append(r.description.trim()).append('\n')
        if (r.includeDeviceInfo) {
            sb.append("App: ").append(SolarInfo.VERSION).append('\n')
            sb.append("Android: ").append(r.androidVersion.ifBlank { "Unknown" }).append('\n')
            sb.append("Device: ").append(r.deviceModel.ifBlank { "Unknown" }).append('\n')
        }
        if (r.createdAt > 0L) sb.append("Created: ").append(DeviceFormat.dateTime(r.createdAt)).append('\n')
        sb.append("No chat content or secrets are included.")
        return sb.toString()
    }
}
