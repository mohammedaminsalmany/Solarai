package app.solar.xr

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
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

/** Center SpatialPanel tab: Headlines — category chips + 2-column story grid. */
@Composable
fun HeadlinesPanel(vm: SolarViewModel) {
    val ui by vm.ui.collectAsState()
    val h = ui.headlines

    LaunchedEffect(Unit) {
        vm.loadHeadlines(force = false)
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().height(SpatialTokens.MinTarget),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            BasicText(
                text = stringResource(R.string.headlines_title),
                style = TextStyle(color = SolarColors.Text, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            )
            LiveUpdated(h.updatedAt)
            Spacer(Modifier.weight(1f))
            SpatialChip(
                tag = "headlines_refresh",
                label = stringResource(R.string.headlines_refresh),
                iconRes = R.drawable.solar_refresh_linear,
                height = SpatialTokens.MinTarget,
                fontSize = 14.sp,
                pad = 16.dp
            ) { vm.loadHeadlines(force = true) }
        }

        Spacer(Modifier.height(4.dp))

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (i in SolarNews.CATEGORIES.indices) {
                val labelRes = when (i) {
                    0 -> R.string.category_top
                    1 -> R.string.category_world
                    2 -> R.string.category_technology
                    3 -> R.string.category_business
                    else -> R.string.category_science
                }
                val selected = h.category == i
                SpatialFocusable(
                    tag = "headline_cat_$i",
                    onClick = { vm.loadHeadlines(categoryIndex = i) },
                    modifier = Modifier.height(SpatialTokens.MinTarget),
                    shape = RoundedCornerShape(SpatialTokens.MinTarget / 2),
                    backgroundColor = if (selected) SolarColors.Coral else SolarColors.GlassHigh,
                    focusedBackgroundColor = if (selected) SolarColors.CoralDeep else SolarColors.GlassFocus,
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    contentAlignment = Alignment.Center,
                    content = { _ ->
                        BasicText(
                            text = stringResource(labelRes),
                            maxLines = 1,
                            style = TextStyle(
                                color = if (selected) SolarColors.OnCoral else SolarColors.Text,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        )
                    }
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        if (h.articles.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .glassSurface(RoundedCornerShape(SpatialTokens.CardCorner), SolarColors.GlassHigh, elevation = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                BasicText(
                    text = stringResource(if (h.error) R.string.headlines_failed else R.string.headlines_loading),
                    style = TextStyle(color = SolarColors.Muted, fontSize = 17.sp)
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(items = h.articles, key = { it.id }) { a ->
                    HeadlineCard(
                        article = a,
                        category = stringResource(categoryLabelRes(h.category)),
                        tag = "headline_card_${a.id}",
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
    SpatialFocusable(
        tag = tag,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(128.dp),
        shape = RoundedCornerShape(18.dp),
        backgroundColor = SolarColors.GlassHigh,
        focusedBackgroundColor = SolarColors.GlassFocus,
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
                            .background(SolarColors.CoralSoft)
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
                    style = TextStyle(color = SolarColors.Text, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
                )
            }
        }
    )
}

/** Reading & AI Summary overlay content — shown in a floating panel / centered card over the scene. */
@Composable
fun HeadlineDetailContent(vm: SolarViewModel) {
    val ui by vm.ui.collectAsState()
    val d = ui.headlineDetail ?: return
    val speaking = ui.speakingId == "headline"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .glassSurface(RoundedCornerShape(SpatialTokens.PanelCorner), SolarColors.Glass, elevation = 26.dp)
            .padding(horizontal = 26.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(SolarColors.CoralSoft)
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
            fontSize = 22.sp,
            lineHeight = 28.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 3
        )

        if (d.snippet.isNotBlank()) {
            ContentText(
                text = d.snippet,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = SolarColors.Muted,
                maxLines = 3
            )
        }

        Box(Modifier.fillMaxWidth().height(1.dp).background(SolarColors.Rim))

        SectionLabel("AI Summary")

        if (d.loading) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TypingDotsPill(width = 84.dp, height = 38.dp)
                BasicText(
                    text = stringResource(R.string.headline_summary_loading),
                    style = TextStyle(color = SolarColors.Muted, fontSize = 15.sp)
                )
            }
        } else if (d.summary != null) {
            ContentText(
                text = d.summary,
                fontSize = 16.sp,
                lineHeight = 23.sp,
                color = SolarColors.Text,
                maxLines = 5
            )
        } else {
            BasicText(
                text = stringResource(R.string.headline_summary_failed),
                style = TextStyle(color = SolarColors.Muted, fontSize = 15.sp)
            )
        }

        Spacer(Modifier.height(2.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            SpatialChip(
                tag = "headline_read",
                label = stringResource(if (speaking) R.string.action_stop_reading else R.string.action_read),
                iconRes = if (speaking) R.drawable.solar_stop_linear else R.drawable.solar_volume_loud_linear,
                primary = true,
                height = SpatialTokens.MinTarget,
                fontSize = 15.sp
            ) {
                val body = buildString {
                    append(d.title)
                    if (d.summary != null) append(". ").append(d.summary)
                    else if (d.snippet.isNotBlank()) append(". ").append(d.snippet)
                }
                vm.speak("headline", body)
            }
            SpatialChip(
                tag = "headline_regen",
                label = stringResource(R.string.action_regenerate),
                iconRes = R.drawable.solar_refresh_linear,
                height = SpatialTokens.MinTarget,
                fontSize = 15.sp
            ) { vm.regenerateHeadline() }
            SpatialChip(
                tag = "headline_close",
                label = stringResource(R.string.headline_close),
                iconRes = R.drawable.solar_close_linear,
                height = SpatialTokens.MinTarget,
                fontSize = 15.sp
            ) {
                vm.stopSpeaking()
                vm.closeHeadline()
            }
        }
    }
}
