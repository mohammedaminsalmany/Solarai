package app.darlex.workspace

import android.content.Context
import java.time.ZoneId

/**
 * Solar 2.9.7 — process-wide bridge for the daily usage quota.
 *
 * The AI Voice Call foreground service runs in the same process as the ViewModel. While the
 * ViewModel is attached, [record] and [usage] go straight to it so the in-memory state, the
 * Settings card and darlex_data.json always agree. When no ViewModel is attached (the user
 * closed the app but a voice call is still running in the background) the counter is updated
 * directly in darlex_data.json under a single lock, still anchored to the 4:00 AM window.
 *
 * Only the numeric counter is ever touched — no chat content is stored.
 */
object DailyQuotaRuntime {

    @Volatile private var recordSink: ((QuotaAction) -> Unit)? = null
    @Volatile private var usageProvider: (() -> DailyQuotaUsage)? = null
    private val lock = Any()

    /** Called by DarlexViewModel.init; cleared in onCleared. */
    fun register(record: (QuotaAction) -> Unit, usage: () -> DailyQuotaUsage) {
        recordSink = record
        usageProvider = usage
    }

    fun unregister() {
        recordSink = null
        usageProvider = null
    }

    fun isAttached(): Boolean = recordSink != null

    /** Records one completed, successful user-triggered action in today's quota window. */
    fun record(context: Context, action: QuotaAction, count: Int = 1) {
        val sink = recordSink
        if (sink != null) {
            try {
                sink(action)
                return
            } catch (_: Throwable) {}
        }
        try {
            synchronized(lock) {
                val dir = context.applicationContext.filesDir
                val st = DataStore.load(dir)
                val next = DailyQuota.record(st.dailyQuota, action, count, System.currentTimeMillis(), ZoneId.systemDefault())
                DataStore.save(st.copy(dailyQuota = next), dir)
            }
        } catch (_: Throwable) {}
    }

    /** Today's quota usage (live in-memory state when the app is attached, else the saved file). */
    fun usage(context: Context): DailyQuotaUsage {
        val provider = usageProvider
        if (provider != null) {
            try {
                return provider()
            } catch (_: Throwable) {}
        }
        return try {
            val st = DataStore.load(context.applicationContext.filesDir)
            DailyQuota.usage(st.dailyQuota, System.currentTimeMillis(), ZoneId.systemDefault())
        } catch (_: Throwable) {
            DailyQuota.usage(DailyQuotaState(), System.currentTimeMillis(), ZoneId.systemDefault())
        }
    }
}
