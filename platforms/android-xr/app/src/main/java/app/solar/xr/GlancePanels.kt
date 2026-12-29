package app.solar.xr

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Full Space LEFT SpatialPanel — "Markets & Headlines" glance deck: live market quotes and the
 * top headlines at a glance. Tapping a quote opens Markets in the center panel; tapping a headline
 * opens its Reading & AI Summary overlay.
 */
@Composable
fun LeftGlancePanel(vm: SolarViewModel) {
    val ui by vm.ui.collectAsState()
    val m = ui.markets
    val h = ui.headlines

    LaunchedEffect(Unit) {
        vm.loadMarkets()
        vm.loadHeadlines()
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().height(30.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconImage(R.drawable.solar_chart_2_bold, 18.dp, SolarColors.Coral)
            BasicText(
                text = stringResource(R.string.panel_glance_sub).uppercase(),
                style = TextStyle(color = SolarColors.Coral, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            )
            Spacer(Modifier.weight(1f))
            LiveUpdated(m.updatedAt)
        }

        Spacer(Modifier.height(6.dp))
        SectionLabel(stringResource(R.string.panel_markets))
        Spacer(Modifier.height(4.dp))

        if (m.quotes.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(116.dp)
                    .glassSurface(RoundedCornerShape(18.dp), SolarColors.GlassHigh, elevation = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                BasicText(
                    text = stringResource(if (m.error) R.string.markets_failed else R.string.markets_loading),
                    style = TextStyle(color = SolarColors.Muted, fontSize = 13.sp)
                )
            }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                m.quotes.take(4).forEach { q ->
                    GlanceQuoteRow(q) { vm.go(SolarTab.MARKETS) }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        SectionLabel(stringResource(R.string.panel_headlines))
        Spacer(Modifier.height(4.dp))

        if (h.articles.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .glassSurface(RoundedCornerShape(18.dp), SolarColors.GlassHigh, elevation = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                BasicText(
                    text = stringResource(if (h.error) R.string.headlines_failed else R.string.headlines_loading),
                    style = TextStyle(color = SolarColors.Muted, fontSize = 13.sp)
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(items = h.articles.take(5), key = { it.id }) { a ->
                    GlanceHeadlineRow(a) { vm.openHeadline(a) }
                }
            }
        }
    }
}

@Composable
private fun GlanceQuoteRow(q: Quote, onClick: () -> Unit) {
    val pct = q.changePct
    val positive = (pct ?: 0.0) >= 0.0
    SpatialFocusable(
        tag = "glance_quote_${q.symbol}",
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(SpatialTokens.MinTarget),
        shape = RoundedCornerShape(16.dp),
        backgroundColor = SolarColors.GlassHigh,
        focusedBackgroundColor = SolarColors.GlassFocus,
        contentPadding = PaddingValues(horizontal = 12.dp),
        content = { _ ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BasicText(
                    text = q.symbol,
                    maxLines = 1,
                    modifier = Modifier.width(66.dp),
                    style = TextStyle(color = SolarColors.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                )
                if (q.spark.size >= 2) {
                    Sparkline(values = q.spark, positive = positive, modifier = Modifier.width(42.dp).height(18.dp))
                }
                Spacer(Modifier.weight(1f))
                BasicText(
                    text = SolarMarkets.priceText(q.price, q.isFx),
                    maxLines = 1,
                    style = TextStyle(color = SolarColors.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")
                )
                BasicText(
                    text = SolarMarkets.pctText(pct),
                    maxLines = 1,
                    style = TextStyle(
                        color = if (positive) SolarColors.Green else SolarColors.Red,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum"
                    )
                )
            }
        }
    )
}

@Composable
private fun GlanceHeadlineRow(a: NewsArticle, onClick: () -> Unit) {
    SpatialFocusable(
        tag = "glance_headline_${a.id}",
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(72.dp),
        shape = RoundedCornerShape(16.dp),
        backgroundColor = SolarColors.GlassHigh,
        focusedBackgroundColor = SolarColors.GlassFocus,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        content = { _ ->
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                BasicText(
                    text = a.title,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = SolarColors.Text, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold)
                )
                BasicText(
                    text = SolarFormat.relativeTime(a.pubDate),
                    style = TextStyle(color = SolarColors.Muted, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                )
            }
        }
    )
}

/**
 * Full Space RIGHT SpatialPanel — "Live Weather + Active Tasks + Sources" spatial companion.
 */
@Composable
fun RightCompanionPanel(vm: SolarViewModel) {
    val ui by vm.ui.collectAsState()
    val w = ui.weather
    val snap = w.snapshot
    val tasks = ui.tasks.filter { !it.done }
    val m = ui.markets
    val h = ui.headlines

    LaunchedEffect(Unit) {
        vm.loadWeather()
        vm.loadMarkets()
        vm.loadHeadlines()
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().height(30.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconImage(R.drawable.solar_sun_linear, 18.dp, SolarColors.Coral)
            BasicText(
                text = stringResource(R.string.panel_companion_sub).uppercase(),
                style = TextStyle(color = SolarColors.Coral, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            )
            Spacer(Modifier.weight(1f))
            LiveUpdated(w.updatedAt)
        }

        Spacer(Modifier.height(6.dp))
        SectionLabel(stringResource(R.string.panel_live_weather))
        Spacer(Modifier.height(4.dp))

        SpatialFocusable(
            tag = "companion_weather",
            onClick = { vm.go(SolarTab.WEATHER) },
            modifier = Modifier.fillMaxWidth().height(112.dp),
            shape = RoundedCornerShape(18.dp),
            backgroundColor = SolarColors.GlassHigh,
            focusedBackgroundColor = SolarColors.GlassFocus,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            content = { _ ->
                if (snap == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        BasicText(
                            text = stringResource(if (w.error) R.string.weather_failed else R.string.weather_loading),
                            style = TextStyle(color = SolarColors.Muted, fontSize = 13.sp)
                        )
                    }
                } else {
                    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        WeatherGlyph(code = snap.code, isDay = snap.isDay, size = 46.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.Bottom) {
                                BasicText(
                                    text = SolarFormat.fmtTempF(snap.tempC),
                                    style = TextStyle(color = SolarColors.Text, fontSize = 34.sp, fontWeight = FontWeight.Bold, lineHeight = 36.sp)
                                )
                                BasicText(
                                    text = SolarFormat.fmtTempC(snap.tempC),
                                    modifier = Modifier.padding(start = 6.dp, bottom = 5.dp),
                                    style = TextStyle(color = SolarColors.Muted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                )
                            }
                            BasicText(
                                text = SolarWeather.weatherLabel(snap.code, snap.isDay),
                                maxLines = 1,
                                style = TextStyle(color = SolarColors.Coral, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            )
                            BasicText(
                                text = snap.place + " \u00B7 " + stringResource(R.string.weather_hi_lo, SolarFormat.fmtTempF(snap.hiC), SolarFormat.fmtTempF(snap.loC)),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = TextStyle(color = SolarColors.Muted, fontSize = 11.sp, fontFeatureSettings = "tnum")
                            )
                        }
                    }
                }
            }
        )

        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel(stringResource(R.string.panel_active_tasks))
            BasicText(
                text = stringResource(R.string.panel_tasks_open, tasks.size),
                style = TextStyle(color = SolarColors.Muted, fontSize = 11.sp)
            )
        }
        Spacer(Modifier.height(4.dp))

        if (tasks.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .glassSurface(RoundedCornerShape(16.dp), SolarColors.GlassHigh, elevation = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                BasicText(
                    text = stringResource(R.string.panel_no_tasks),
                    style = TextStyle(color = SolarColors.Muted, fontSize = 13.sp)
                )
            }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                tasks.take(3).forEach { t ->
                    SpatialFocusable(
                        tag = "companion_task_${t.id}",
                        onClick = { vm.toggleTask(t.id) },
                        modifier = Modifier.fillMaxWidth().height(SpatialTokens.MinTarget),
                        shape = RoundedCornerShape(16.dp),
                        backgroundColor = SolarColors.GlassHigh,
                        focusedBackgroundColor = SolarColors.GlassFocus,
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        content = { _ ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Box(
                                    Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .border(2.dp, SolarColors.Outline, CircleShape)
                                )
                                BasicText(
                                    text = t.text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                    style = TextStyle(color = SolarColors.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                )
                            }
                        }
                    )
                }
            }
        }

        Spacer(Modifier.weight(1f))
        SectionLabel(stringResource(R.string.panel_sources))
        Spacer(Modifier.height(4.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glassSurface(RoundedCornerShape(16.dp), SolarColors.GlassHigh, elevation = 4.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            SourceStatusRow(stringResource(R.string.weather_title), w.updatedAt)
            SourceStatusRow(stringResource(R.string.markets_title), m.updatedAt)
            SourceStatusRow(stringResource(R.string.headlines_title), h.updatedAt)
        }
    }
}

@Composable
private fun SourceStatusRow(name: String, updatedAt: Long) {
    Row(
        modifier = Modifier.fillMaxWidth().height(20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(if (updatedAt > 0L) SolarColors.Green else SolarColors.Dim))
        BasicText(
            text = name,
            style = TextStyle(color = SolarColors.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        )
        Spacer(Modifier.weight(1f))
        if (updatedAt > 0L) {
            LiveUpdated(updatedAt)
        } else {
            BasicText(
                text = "\u2014",
                style = TextStyle(color = SolarColors.Dim, fontSize = 12.sp)
            )
        }
    }
}
