package app.solar.wear

import android.content.ComponentName
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders
import androidx.wear.protolayout.DimensionBuilders
import androidx.wear.protolayout.LayoutElementBuilders as L
import androidx.wear.protolayout.ModifiersBuilders as M
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

/**
 * Solar Wear OS Tile — glanceable Solar badge + one-tap Voice "Ask Solar" (coral) shortcut,
 * with Weather and Tasks shortcuts beneath it.
 */
class SolarTileService : TileService() {

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        val tile = TileBuilders.Tile.Builder()
            .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(buildLayout()))
            .setResourcesVersion(RESOURCES_VERSION)
            .setFreshnessIntervalMillis(30L * 60L * 1000L)
            .build()
        return ImmediateFuture(tile)
    }

    override fun onTileResourcesRequest(requestParams: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> {
        val resources = ResourceBuilders.Resources.Builder()
            .setVersion(RESOURCES_VERSION)
            .addIdToImageMapping(
                "solar_badge",
                ResourceBuilders.ImageResource.Builder()
                    .setAndroidResourceByResId(
                        ResourceBuilders.AndroidImageResourceByResId.Builder()
                            .setResourceId(R.drawable.ic_tile_solar)
                            .build()
                    )
                    .build()
            )
            .build()
        return ImmediateFuture(resources)
    }

    private fun launch(extra: String): ActionBuilders.Action =
        ActionBuilders.launchAction(
            ComponentName(this, MainActivity::class.java),
            mapOf(MainActivity.EXTRA_SOLAR_ACTION to ActionBuilders.stringExtra(extra))
        )

    private fun clickable(id: String, extra: String): M.Clickable =
        M.Clickable.Builder().setId(id).setOnClick(launch(extra)).build()

    private fun text(
        value: String,
        size: Float,
        color: Int,
        weight: Int = L.FONT_WEIGHT_NORMAL,
        align: Int = L.TEXT_ALIGN_CENTER,
        maxLines: Int = 1
    ): L.Text = L.Text.Builder()
        .setText(value)
        .setMaxLines(maxLines)
        .setMultilineAlignment(align)
        .setOverflow(L.TEXT_OVERFLOW_ELLIPSIZE_END)
        .setFontStyle(
            L.FontStyle.Builder()
                .setSize(DimensionBuilders.sp(size))
                .setWeight(weight)
                .setColor(ColorBuilders.argb(color))
                .build()
        )
        .build()

    private fun buildLayout(): L.LayoutElement {
        val badge = L.Image.Builder()
            .setResourceId("solar_badge")
            .setWidth(DimensionBuilders.dp(40f))
            .setHeight(DimensionBuilders.dp(40f))
            .setContentScaleMode(L.CONTENT_SCALE_MODE_FIT)
            .build()

        val header = L.Row.Builder()
            .setWidth(DimensionBuilders.expand())
            .setVerticalAlignment(L.VERTICAL_ALIGN_CENTER)
            .addContent(badge)
            .addContent(L.Spacer.Builder().setWidth(DimensionBuilders.dp(8f)).build())
            .addContent(
                L.Column.Builder()
                    .addContent(text("Solar", 15f, 0xFFF5F5F7.toInt(), L.FONT_WEIGHT_BOLD, L.TEXT_ALIGN_START))
                    .addContent(text("Ask anything", 11f, 0xFF9A9AA3.toInt(), L.FONT_WEIGHT_NORMAL, L.TEXT_ALIGN_START))
                    .build()
            )
            .build()

        val askButton = L.Box.Builder()
            .setWidth(DimensionBuilders.expand())
            .setHeight(DimensionBuilders.dp(48f))
            .setHorizontalAlignment(L.HORIZONTAL_ALIGN_CENTER)
            .setVerticalAlignment(L.VERTICAL_ALIGN_CENTER)
            .addContent(text("Ask Solar", 14f, 0xFFFFFFFF.toInt(), L.FONT_WEIGHT_BOLD))
            .setModifiers(
                M.Modifiers.Builder()
                    .setBackground(
                        M.Background.Builder()
                            .setColor(ColorBuilders.argb(0xFFFF6D4D.toInt()))
                            .setCorner(M.Corner.Builder().setRadius(DimensionBuilders.dp(24f)).build())
                            .build()
                    )
                    .setClickable(clickable("ask", MainActivity.ACTION_VOICE))
                    .build()
            )
            .build()

        val shortcuts = L.Row.Builder()
            .setWidth(DimensionBuilders.expand())
            .addContent(chip("Weather", "weather", MainActivity.ACTION_WEATHER))
            .addContent(L.Spacer.Builder().setWidth(DimensionBuilders.dp(6f)).build())
            .addContent(chip("Tasks", "tasks", MainActivity.ACTION_TASKS))
            .build()

        return L.Column.Builder()
            .setWidth(DimensionBuilders.expand())
            .setHeight(DimensionBuilders.expand())
            .setModifiers(
                M.Modifiers.Builder()
                    .setBackground(
                        M.Background.Builder()
                            .setColor(ColorBuilders.argb(0xFF18181C.toInt()))
                            .setCorner(M.Corner.Builder().setRadius(DimensionBuilders.dp(28f)).build())
                            .build()
                    )
                    .setPadding(
                        M.Padding.Builder()
                            .setStart(DimensionBuilders.dp(12f))
                            .setEnd(DimensionBuilders.dp(12f))
                            .setTop(DimensionBuilders.dp(12f))
                            .setBottom(DimensionBuilders.dp(12f))
                            .build()
                    )
                    .build()
            )
            .addContent(header)
            .addContent(L.Spacer.Builder().setHeight(DimensionBuilders.dp(8f)).build())
            .addContent(askButton)
            .addContent(L.Spacer.Builder().setHeight(DimensionBuilders.dp(6f)).build())
            .addContent(shortcuts)
            .build()
    }

    private fun chip(label: String, id: String, extra: String): L.Box = L.Box.Builder()
        .setWidth(DimensionBuilders.expand())
        .setHeight(DimensionBuilders.dp(42f))
        .setHorizontalAlignment(L.HORIZONTAL_ALIGN_CENTER)
        .setVerticalAlignment(L.VERTICAL_ALIGN_CENTER)
        .addContent(text(label, 12f, 0xFFF5F5F7.toInt(), L.FONT_WEIGHT_MEDIUM))
        .setModifiers(
            M.Modifiers.Builder()
                .setBackground(
                    M.Background.Builder()
                        .setColor(ColorBuilders.argb(0xFF222228.toInt()))
                        .setCorner(M.Corner.Builder().setRadius(DimensionBuilders.dp(21f)).build())
                        .build()
                )
                .setClickable(clickable(id, extra))
                .build()
        )
        .build()

    companion object {
        private const val RESOURCES_VERSION = "1"
    }
}

/** Minimal completed ListenableFuture (avoids pulling the full Guava library into the watch APK). */
private class ImmediateFuture<T>(private val value: T) : ListenableFuture<T> {
    override fun addListener(listener: Runnable, executor: Executor) { executor.execute(listener) }
    override fun cancel(mayInterruptIfRunning: Boolean): Boolean = false
    override fun isCancelled(): Boolean = false
    override fun isDone(): Boolean = true
    override fun get(): T = value
    override fun get(timeout: Long, unit: TimeUnit): T = value
}
