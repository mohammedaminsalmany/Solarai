package app.solar.tv

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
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
import androidx.tv.foundation.ExperimentalTvFoundationApi
import androidx.tv.foundation.lazy.grid.TvGridCells
import androidx.tv.foundation.lazy.grid.TvLazyVerticalGrid
import androidx.tv.foundation.lazy.grid.items

@OptIn(ExperimentalTvFoundationApi::class)
@Composable
fun HeadlinesScreen(vm: SolarViewModel) {
    val ui by vm.ui.collectAsState()
    val h = ui.headlines

    LaunchedEffect(Unit) {
        vm.loadHeadlines(force = false)
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().height(44.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            BasicText(
                text = stringResource(R.string.headlines_title),
                style = TextStyle(color = SolarColors.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            )
            LiveUpdated(h.updatedAt)
            Spacer(Modifier.weight(1f))
            TvChip(
                tag = "headlines_refresh",
                label = stringResource(R.string.headlines_refresh),
                iconRes = R.drawable.solar_refresh_linear,
                height = 42.dp,
                fontSize = 14.sp
            ) { vm.loadHeadlines(force = true) }
        }

        Spacer(Modifier.height(8.dp))

        // Category chips row
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            for (i in SolarNews.CATEGORIES.indices) {
                val labelRes = when (i) {
                    0 -> R.string.category_top
                    1 -> R.string.category_world
                    2 -> R.string.category_technology
                    3 -> R.string.category_business
                    else -> R.string.category_science
                }
                val selected = h.category == i
                TvFocusable(
                    tag = "headline_cat_$i",
                    onClick = { vm.loadHeadlines(categoryIndex = i) },
                    modifier = Modifier.height(46.dp),
                    shape = RoundedCornerShape(23.dp),
                    backgroundColor = if (selected) SolarColors.Coral else SolarColors.SurfaceHigh,
                    focusedBackgroundColor = if (selected) SolarColors.CoralDeep else SolarColors.SurfaceFocus,
                    scaleUp = 1.05f,
                    contentPadding = PaddingValues(horizontal = 22.dp),
                    contentAlignment = Alignment.Center,
                    content = { _ ->
                        BasicText(
                            text = stringResource(labelRes),
                            maxLines = 1,
                            style = TextStyle(
                                color = if (selected) SolarColors.OnCoral else SolarColors.Text,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        )
                    }
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        if (h.articles.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(24.dp))
                    .background(SolarColors.Surface),
                contentAlignment = Alignment.Center
            ) {
                BasicText(
                    text = stringResource(if (h.error) R.string.headlines_failed else R.string.headlines_loading),
                    style = TextStyle(color = SolarColors.Muted, fontSize = 18.sp)
                )
            }
        } else {
            TvLazyVerticalGrid(
                columns = TvGridCells.Fixed(3),
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(count = h.articles.size, key = { h.articles[it].id }) { index ->
                    val a = h.articles[index]
                    HeadlineCard(
                        article = a,
                        category = stringResource(categoryLabelRes(h.category)),
                        tag = "headline_card_$index",
                        onClick = { vm.openHeadline(a) }
                    )
                }
            }
        }
    }
}

private fun categoryLabelRes(index: Int): Int = when (index) {
    0 -> R.string.category_top
    1 -> R.string.category_world
    2 -> R.string.category_technology
    3 -> R.string.category_business
    else -> R.string.category_science
}

@Composable
private fun HeadlineCard(
    article: NewsArticle,
    category: String,
    tag: String,
    onClick: () -> Unit
) {
    TvFocusable(
        tag = tag,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(146.dp),
        shape = RoundedCornerShape(18.dp),
        backgroundColor = SolarColors.Surface,
        focusedBackgroundColor = SolarColors.SurfaceFocus,
        contentPadding = PaddingValues(14.dp),
        content = { _ ->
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
                        style = TextStyle(color = SolarColors.Muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    )
                }
                BasicText(
                    text = article.title,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = SolarColors.Text, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
                )
            }
        }
    )
}

/** Clean Reading & AI Summary modal — opened by D-pad Center on any headline card (Home shelf or grid). */
@Composable
fun HeadlineModal(vm: SolarViewModel) {
    val ui by vm.ui.collectAsState()
    val d = ui.headlineDetail ?: return
    val speaking = ui.speakingId == "headline"

    Box(
        modifier = Modifier.fillMaxSize().background(SolarColors.Scrim),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .width(760.dp)
                .clip(RoundedCornerShape(32.dp))
                .background(SolarColors.Surface)
                .padding(horizontal = 32.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(SolarColors.Coral.copy(alpha = 0.16f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    BasicText(
                        text = stringResource(R.string.headline_summary_title).uppercase(),
                        style = TextStyle(color = SolarColors.Coral, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    )
                }
                BasicText(
                    text = d.publisher + " \u00B7 " + SolarFormat.relativeTime(d.published),
                    style = TextStyle(color = SolarColors.Muted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                )
            }

            ContentText(
                text = d.title,
                fontSize = 24.sp,
                lineHeight = 30.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 3
            )

            if (d.snippet.isNotBlank()) {
                ContentText(
                    text = d.snippet,
                    fontSize = 15.sp,
                    lineHeight = 21.sp,
                    color = SolarColors.Muted,
                    maxLines = 3
                )
            }

            Box(Modifier.fillMaxWidth().height(1.dp).background(SolarColors.Outline))

            SectionLabel("AI Summary")

            if (d.loading) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TypingDotsPill(width = 84.dp, height = 38.dp)
                    BasicText(
                        text = stringResource(R.string.headline_summary_loading),
                        style = TextStyle(color = SolarColors.Muted, fontSize = 16.sp)
                    )
                }
            } else if (d.summary != null) {
                ContentText(
                    text = d.summary,
                    fontSize = 18.sp,
                    lineHeight = 25.sp,
                    color = SolarColors.Text,
                    maxLines = 5
                )
            } else {
                BasicText(
                    text = stringResource(R.string.headline_summary_failed),
                    style = TextStyle(color = SolarColors.Muted, fontSize = 16.sp)
                )
            }

            Spacer(Modifier.height(2.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                TvChip(
                    tag = "headline_read",
                    label = stringResource(if (speaking) R.string.action_stop_reading else R.string.action_read),
                    iconRes = if (speaking) R.drawable.solar_stop_linear else R.drawable.solar_volume_loud_linear,
                    primary = true,
                    height = 50.dp,
                    fontSize = 16.sp
                ) {
                    val body = buildString {
                        append(d.title)
                        if (d.summary != null) append(". ").append(d.summary)
                        else if (d.snippet.isNotBlank()) append(". ").append(d.snippet)
                    }
                    vm.speak("headline", body)
                }
                TvChip(
                    tag = "headline_regen",
                    label = stringResource(R.string.action_regenerate),
                    iconRes = R.drawable.solar_refresh_linear,
                    height = 50.dp,
                    fontSize = 16.sp
                ) { vm.regenerateHeadline() }
                TvChip(
                    tag = "headline_close",
                    label = stringResource(R.string.headline_close),
                    iconRes = R.drawable.solar_close_linear,
                    height = 50.dp,
                    fontSize = 16.sp
                ) {
                    vm.stopSpeaking()
                    vm.closeHeadline()
                }
            }
        }
    }
}
