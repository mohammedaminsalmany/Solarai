package app.darlex.workspace

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import java.time.ZoneId

/**
 * Solar 3.0.0 — home screen widgets (3.2.0: the AI-call action was replaced by News;
 * 3.2.1: receivers exported="true", strict RemoteViews-only layouts, pre-rendered PNG icons and
 * real widget preview images so Samsung One UI / Pixel Launcher always load them;
 * 3.2.3: every widget action icon is a genuine Iconify Solar pack icon — solar:pen-new-square-linear
 * (New chat), solar:document-text-linear (News), solar:microphone-3-linear (Voice input),
 * solar:camera-linear (Take photo) — pre-rendered as crisp PNGs for 100% RemoteViews compatibility).
 *
 *  - [SolarQuickBarWidget] (4×1, `widget_solar_quickbar`): Solar character mark + four quick
 *    actions — New chat, News, Voice input, Take photo. Every action uses an explicit
 *    immutable PendingIntent into [MainActivity] (the same four actions as the launcher
 *    long-press shortcuts).
 *  - [SolarUsageWidget] (4×2, `widget_solar_usage`): live Daily usage limit card (`used X% ·
 *    Y% left · resets at 4:00 AM` + the same rounded pill progress bar as Settings) with New chat
 *    and News buttons. [refresh] pushes a fresh snapshot on every quota change and the
 *    app's 4 AM window rollover; the widget's own 30-minute update and every wake also re-read
 *    the persisted quota from disk and normalize it against the current 4 AM window.
 */
object SolarWidgets {

    /** Explicit immutable PendingIntent (FLAG_IMMUTABLE required on Android 12+ / API 31+). */
    fun pendingIntent(ctx: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(ctx, MainActivity::class.java).apply {
            this.action = action
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getActivity(ctx, requestCode, intent, flags)
    }

    fun usageFor(quota: DailyQuotaState, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): DailyQuotaUsage =
        WidgetUsage.usageFor(quota, now, zone)

    /** Reads the persisted quota (darlex_data.json) and normalizes it against the 4 AM window. */
    fun usageFor(ctx: Context): DailyQuotaUsage {
        val quota = try { DataStore.load(ctx.filesDir).dailyQuota } catch (_: Exception) { DailyQuotaState() }
        return usageFor(quota)
    }

    fun quickBarViews(ctx: Context): RemoteViews {
        val views = RemoteViews(ctx.packageName, R.layout.widget_solar_quickbar)
        views.setOnClickPendingIntent(R.id.widgetQuickBarMark, pendingIntent(ctx, QuickActions.ACTION_OPEN_APP, 100))
        views.setOnClickPendingIntent(R.id.widgetBtnNewChat, pendingIntent(ctx, QuickActions.ACTION_NEW_CHAT, 101))
        views.setOnClickPendingIntent(R.id.widgetBtnNews, pendingIntent(ctx, QuickActions.ACTION_NEWS, 102))
        views.setOnClickPendingIntent(R.id.widgetBtnVoice, pendingIntent(ctx, QuickActions.ACTION_VOICE_INPUT, 103))
        views.setOnClickPendingIntent(R.id.widgetBtnPhoto, pendingIntent(ctx, QuickActions.ACTION_TAKE_PHOTO, 104))
        return views
    }

    fun usageViews(ctx: Context, usage: DailyQuotaUsage): RemoteViews {
        val views = RemoteViews(ctx.packageName, R.layout.widget_solar_usage)
        views.setOnClickPendingIntent(R.id.widgetUsageRoot, pendingIntent(ctx, QuickActions.ACTION_OPEN_APP, 200))
        views.setOnClickPendingIntent(R.id.widgetUsageNewChat, pendingIntent(ctx, QuickActions.ACTION_NEW_CHAT, 201))
        views.setOnClickPendingIntent(R.id.widgetUsageNews, pendingIntent(ctx, QuickActions.ACTION_NEWS, 202))
        views.setTextViewText(R.id.widgetUsageUsed, usage.usedLabel)
        // "used X% · Y% left · resets at 4 AM" on the summary line; the used label also sits in the header.
        views.setTextViewText(R.id.widgetUsageLeft, WidgetUsage.leftLine(usage))
        views.setProgressBar(R.id.widgetUsageBar, 100, usage.usedPercent.coerceIn(0, 100), false)
        return views
    }

    /** "resets at 4 AM" — exact short reset text of the usage widget. */
    const val RESET_SHORT = WidgetUsage.RESET_SHORT

    fun resetLine(@Suppress("UNUSED_PARAMETER") usage: DailyQuotaUsage): String = WidgetUsage.RESET_SHORT

    private fun updateUsageWidgets(ctx: Context, usage: DailyQuotaUsage) {
        try {
            val mgr = AppWidgetManager.getInstance(ctx) ?: return
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, SolarUsageWidget::class.java))
            if (ids == null || ids.isEmpty()) return
            val views = usageViews(ctx, usage)
            for (id in ids) mgr.updateAppWidget(id, views)
        } catch (_: Throwable) {}
    }

    /** Pushes fresh Quick Bar views onto every placed instance (e.g. after an app update). */
    fun refreshQuickBars(ctx: Context) {
        try {
            val mgr = AppWidgetManager.getInstance(ctx) ?: return
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, SolarQuickBarWidget::class.java))
            if (ids == null || ids.isEmpty()) return
            val views = quickBarViews(ctx)
            for (id in ids) mgr.updateAppWidget(id, views)
        } catch (_: Throwable) {}
    }

    /** Called by the ViewModel whenever the quota changes (also covers the 4 AM rollover). */
    fun refresh(ctx: Context, quota: DailyQuotaState) {
        try { updateUsageWidgets(ctx, usageFor(quota)) } catch (_: Throwable) {}
    }

    /** Re-reads the persisted quota and refreshes every Daily usage widget instance. */
    fun refreshAll(ctx: Context) {
        try { updateUsageWidgets(ctx, usageFor(ctx)) } catch (_: Throwable) {}
        refreshQuickBars(ctx)
    }
}

class SolarQuickBarWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        try {
            val views = SolarWidgets.quickBarViews(context)
            for (id in appWidgetIds) appWidgetManager.updateAppWidget(id, views)
        } catch (_: Throwable) {}
    }

    /** Re-push the layout after a One UI resize so the bar never stays blank. */
    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: android.os.Bundle?) {
        try { appWidgetManager.updateAppWidget(appWidgetId, SolarWidgets.quickBarViews(context)) } catch (_: Throwable) {}
    }

    override fun onEnabled(context: Context) {
        SolarWidgets.refreshAll(context)
    }
}

class SolarUsageWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        try {
            val views = SolarWidgets.usageViews(context, SolarWidgets.usageFor(context))
            for (id in appWidgetIds) appWidgetManager.updateAppWidget(id, views)
        } catch (_: Throwable) {}
    }

    /** Re-read the persisted quota and re-push after a resize / options change. */
    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: android.os.Bundle?) {
        try { appWidgetManager.updateAppWidget(appWidgetId, SolarWidgets.usageViews(context, SolarWidgets.usageFor(context))) } catch (_: Throwable) {}
    }

    override fun onEnabled(context: Context) {
        SolarWidgets.refreshAll(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        try { super.onReceive(context, intent) } catch (_: Throwable) {}
    }
}
