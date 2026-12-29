package app.solar.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.foundation.ExperimentalTvFoundationApi
import androidx.tv.foundation.lazy.list.TvLazyRow
import androidx.tv.foundation.lazy.list.items
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class QuickPrompt(val labelRes: Int, val queryRes: Int, val iconRes: Int)

val QUICK_PROMPTS: List<QuickPrompt> = listOf(
    QuickPrompt(R.string.home_prompt_briefing, R.string.home_prompt_briefing_q, R.drawable.solar_tab_news_linear),
    QuickPrompt(R.string.home_prompt_weather, R.string.home_prompt_weather_q, R.drawable.solar_sun_linear),
    QuickPrompt(R.string.home_prompt_tech, R.string.home_prompt_tech_q, R.drawable.solar_devices_linear),
    QuickPrompt(R.string.home_prompt_stocks, R.string.home_prompt_stocks_q, R.drawable.solar_chart_2_linear),
    QuickPrompt(R.string.home_prompt_ai, R.string.home_prompt_ai_q, R.drawable.solar_magic_wand_3_linear)
)

@OptIn(ExperimentalTvFoundationApi::class)
@Composable
fun HomeScreen(vm: SolarViewModel) {
    val ui by vm.ui.collectAsState()
    val greeting = remember { SolarFormat.greetingForHour(Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) }
    val dateLine = remember { SimpleDateFormat("EEEE \u00B7 MMM d", Locale.US).format(Date()) }

    LaunchedEffect(Unit) {
        vm.loadWeather()
        vm.loadMarkets()
        vm.loadHeadlines()
    }

    Column(Modifier.fillMaxSize()) {
        // ---------- Cinematic header: Solar emblem + greeting ----------
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            SolarEmblem(size = 58.dp, state = SolarState.IDLE, animateEyes = true, animateSmile = true)
            Column(Modifier.weight(1f)) {
                BasicText(
                    text = greeting,
                    style = TextStyle(color = SolarColors.Text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                )
                BasicText(
                    text = stringResource(R.string.home_hello),
                    style = TextStyle(color = SolarColors.Muted, fontSize = 15.sp, fontWeight = FontWeight.Normal)
                )
            }
            BasicText(
                text = dateLine,
                style = TextStyle(color = SolarColors.Muted, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            )
        }

        Spacer(Modifier.height(12.dp))

        // ---------- Hero row: Ask Solar (focus-default) · Type · Live Weather · Market glance ----------
        Row(
            modifier = Modifier.fillMaxWidth().height(112.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Giant coral Ask Solar voice button — focus-default on launch
            TvFocusable(
                tag = "home_ask",
                onClick = { vm.openVoice(VoiceTarget.NEW_CHAT) },
                modifier = Modifier.weight(1.35f).fillMaxHeight(),
                shape = RoundedCornerShape(24.dp),
                backgroundColor = SolarColors.Coral,
                focusedBackgroundColor = SolarColors.CoralDeep,
                contentPadding = PaddingValues(horizontal = 20.dp),
                content = { _ ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier.size(54.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.20f)),
                            contentAlignment = Alignment.Center
                        ) {
                            IconImage(R.drawable.solar_microphone_linear, 30.dp, SolarColors.OnCoral)
                        }
                        Column {
                            BasicText(
                                text = stringResource(R.string.home_ask),
                                maxLines = 1,
                                style = TextStyle(color = SolarColors.OnCoral, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                            )
                            BasicText(
                                text = stringResource(R.string.home_ask_sub),
                                maxLines = 1,
                                style = TextStyle(color = SolarColors.OnCoral.copy(alpha = 0.88f), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            )
                        }
                    }
                }
            )

            // Type pill
            TvFocusable(
                tag = "home_type",
                onClick = { vm.openType(TypeMode.CHAT) },
                modifier = Modifier.weight(0.55f).fillMaxHeight(),
                shape = RoundedCornerShape(24.dp),
                backgroundColor = SolarColors.Surface,
                focusedBackgroundColor = SolarColors.SurfaceFocus,
                contentAlignment = Alignment.Center,
                content = { _ ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        IconImage(R.drawable.solar_keyboard_linear, 30.dp, SolarColors.Coral)
                        BasicText(
                            text = stringResource(R.string.home_type),
                            maxLines = 1,
                            style = TextStyle(color = SolarColors.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        )
                    }
                }
            )

            // Compact Live Weather widget card
            TvFocusable(
                tag = "home_weather",
                onClick = { vm.go(TvTab.WEATHER) },
                modifier = Modifier.weight(1.0f).fillMaxHeight(),
                shape = RoundedCornerShape(24.dp),
                backgroundColor = SolarColors.Surface,
                focusedBackgroundColor = SolarColors.SurfaceFocus,
                contentPadding = PaddingValues(horizontal = 16.dp),
                content = { _ ->
                    val snap = ui.weather.snapshot
                    if (snap != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            WeatherGlyph(snap.code, snap.isDay, 42.dp)
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    BasicText(
                                        text = SolarFormat.fmtTempF(snap.tempC),
                                        maxLines = 1,
                                        style = TextStyle(color = SolarColors.Text, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                                    )
                                    BasicText(
                                        text = SolarWeather.weatherLabel(snap.code, snap.isDay),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(bottom = 5.dp),
                                        style = TextStyle(color = SolarColors.Muted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                    )
                                }
                                BasicText(
                                    text = snap.place + " \u00B7 H " + SolarFormat.fmtTempF(snap.hiC) + "  L " + SolarFormat.fmtTempF(snap.loC),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = TextStyle(color = SolarColors.Muted, fontSize = 12.sp)
                                )
                                LiveUpdated(ui.weather.updatedAt)
                            }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            SectionLabel(stringResource(R.string.home_live_weather))
                            BasicText(
                                text = stringResource(if (ui.weather.error) R.string.weather_failed else R.string.home_loading),
                                maxLines = 2,
                                style = TextStyle(color = SolarColors.Muted, fontSize = 14.sp)
                            )
                        }
                    }
                }
            )

            // Top market glance strip
            TvFocusable(
                tag = "home_markets",
                onClick = { vm.go(TvTab.MARKETS) },
                modifier = Modifier.weight(1.05f).fillMaxHeight(),
                shape = RoundedCornerShape(24.dp),
                backgroundColor = SolarColors.Surface,
                focusedBackgroundColor = SolarColors.SurfaceFocus,
                contentPadding = PaddingValues(horizontal = 14.dp),
                content = { _ ->
                    val quotes = ui.markets.quotes
                    Column(verticalArrangement = Arrangement.Center) {
                        SectionLabel(stringResource(R.string.home_market_glance))
                        Spacer(Modifier.height(4.dp))
                        if (quotes.isEmpty()) {
                            BasicText(
                                text = stringResource(if (ui.markets.error) R.string.markets_failed else R.string.home_loading),
                                maxLines = 2,
                                style = TextStyle(color = SolarColors.Muted, fontSize = 13.sp)
                            )
                        } else {
                            quotes.take(3).forEach { q ->
                                val pct = q.changePct
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    BasicText(
                                        text = q.symbol,
                                        maxLines = 1,
                                        style = TextStyle(color = SolarColors.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    )
                                    BasicText(
                                        text = SolarMarkets.priceText(q.price, q.isFx) + "  " + SolarMarkets.pctText(pct),
                                        maxLines = 1,
                                        style = TextStyle(
                                            color = if ((pct ?: 0.0) >= 0.0) SolarColors.Green else SolarColors.Red,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            fontFeatureSettings = "tnum"
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            )
        }

        Spacer(Modifier.height(12.dp))

        // ---------- Quick Prompts shelf (one D-pad Center press sends straight to Chat) ----------
        SectionLabel(stringResource(R.string.home_quick_prompts))
        Spacer(Modifier.height(6.dp))
        TvLazyRow(
            modifier = Modifier.fillMaxWidth().height(68.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(horizontal = 2.dp)
        ) {
            items(count = QUICK_PROMPTS.size, key = { it }) { index ->
                val p = QUICK_PROMPTS[index]
                val label = stringResource(p.labelRes)
                val query = stringResource(p.queryRes)
                TvFocusable(
                    tag = "home_prompt_$index",
                    onClick = { vm.askFromHome(query) },
                    modifier = Modifier.width(198.dp).height(64.dp),
                    shape = RoundedCornerShape(18.dp),
                    backgroundColor = SolarColors.Surface,
                    focusedBackgroundColor = SolarColors.SurfaceFocus,
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    content = { _ ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(11.dp)
                        ) {
                            IconImage(p.iconRes, 24.dp, SolarColors.Coral)
                            BasicText(
                                text = label,
                                maxLines = 2,
                                style = TextStyle(color = SolarColors.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 19.sp)
                            )
                        }
                    }
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // ---------- Live Headlines shelf: large 16:9 poster-style cards ----------
        SectionLabel(stringResource(R.string.home_live_headlines))
        Spacer(Modifier.height(6.dp))
        val h = ui.headlines
        if (h.articles.isEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().height(126.dp).clip(RoundedCornerShape(20.dp)).background(SolarColors.Surface),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                BasicText(
                    text = stringResource(if (h.error) R.string.headlines_failed else R.string.headlines_loading),
                    style = TextStyle(color = SolarColors.Muted, fontSize = 16.sp)
                )
            }
        } else {
            TvLazyRow(
                modifier = Modifier.fillMaxWidth().height(128.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(horizontal = 2.dp)
            ) {
                items(count = h.articles.size, key = { h.articles[it].id }) { index ->
                    val a = h.articles[index]
                    val catName = SolarNews.CATEGORIES.getOrNull(h.category)?.first ?: "Top"
                    HeadlinePosterCard(
                        article = a,
                        category = catName,
                        tag = "home_headline_$index",
                        onClick = { vm.openHeadline(a) }
                    )
                }
            }
        }
    }
}

@Composable
fun HeadlinePosterCard(
    article: NewsArticle,
    category: String,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: androidx.compose.ui.unit.Dp = 236.dp,
    height: androidx.compose.ui.unit.Dp = 124.dp
) {
    TvFocusable(
        tag = tag,
        onClick = onClick,
        modifier = modifier.width(width).height(height),
        shape = RoundedCornerShape(18.dp),
        backgroundColor = SolarColors.Surface,
        focusedBackgroundColor = SolarColors.Surface,
        contentPadding = PaddingValues(14.dp),
        content = { _ ->
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFF23242E), Color(0xFF16161A))
                        )
                    )
            ) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(SolarColors.Coral.copy(alpha = 0.16f))
                                .padding(horizontal = 9.dp, vertical = 3.dp)
                        ) {
                            BasicText(
                                text = category.uppercase(),
                                style = TextStyle(color = SolarColors.Coral, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                            )
                        }
                        BasicText(
                            text = SolarFormat.relativeTime(article.pubDate),
                            style = TextStyle(color = SolarColors.Muted, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                        )
                    }
                    BasicText(
                        text = article.title,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = SolarColors.Text, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold)
                    )
                }
            }
        }
    )
}
