package app.solar.wear

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.CompactChip
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material.Text
import androidx.navigation.NavHostController

@Composable
fun HeadlinesScreen(nav: NavHostController, vm: SolarViewModel) {
    val ui by vm.ui.collectAsState()
    val h = ui.headlines

    LaunchedEffect(Unit) { vm.loadHeadlines() }

    WearScreen {
        item {
            Text(
                text = stringResource(R.string.headlines_title),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = SolarColors.Text
            )
        }
        item {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SolarNews.CATEGORIES.forEachIndexed { i, (name, _) ->
                    val selected = h.category == i
                    CompactChip(
                        onClick = { vm.loadHeadlines(i, force = true) },
                        label = {
                            Text(
                                text = categoryLabel(i),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (selected) SolarColors.OnCoral else SolarColors.Text
                            )
                        },
                        colors = if (selected) ChipDefaults.primaryChipColors(backgroundColor = SolarColors.Coral, contentColor = SolarColors.OnCoral)
                        else ChipDefaults.secondaryChipColors(backgroundColor = SolarColors.SurfaceHigh, contentColor = SolarColors.Text)
                    )
                }
            }
        }
        if (h.articles.isEmpty()) {
            if (h.loading) {
                item { TypingDotsPill() }
                item { Text(stringResource(R.string.headlines_loading), fontSize = 11.sp, color = SolarColors.Muted) }
            } else {
                item { Text(stringResource(R.string.headlines_failed), fontSize = 12.sp, color = SolarColors.Text) }
                item { SolarCompactChip(label = stringResource(R.string.chat_error_retry), iconRes = R.drawable.solar_refresh_linear, primary = true) { vm.loadHeadlines(h.category, force = true) } }
            }
        } else {
            items(h.articles, key = { it.id }) { a ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(SolarColors.Surface)
                        .clickable {
                            vm.openHeadline(a)
                            nav.navigate("headline") { launchSingleTop = true }
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    ContentText(
                        text = a.title,
                        fontSize = 12.5.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SolarColors.Text,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Start
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = SolarFormat.relativeTime(a.pubDate),
                        fontSize = 9.5.sp,
                        color = SolarColors.Muted,
                        textAlign = TextAlign.Start
                    )
                }
            }
            item {
                Text(
                    text = stringResource(R.string.headline_tap_hint),
                    fontSize = 9.5.sp,
                    color = SolarColors.Dim
                )
            }
        }
    }
}

@Composable
fun HeadlineDetailScreen(nav: NavHostController, vm: SolarViewModel) {
    val ui by vm.ui.collectAsState()
    val d = ui.headlineDetail

    if (d == null) {
        LaunchedEffect(Unit) { nav.popBackStack() }
        return
    }

    WearScreen {
        item {
            ContentText(
                text = d.title,
                fontSize = 14.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = SolarColors.Text,
                textAlign = TextAlign.Center
            )
        }
        item {
            Text(
                text = d.publisher + " \u00B7 " + SolarFormat.relativeTime(d.published),
                fontSize = 9.5.sp,
                color = SolarColors.Muted
            )
        }
        item {
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(SolarColors.Surface)
                    .padding(12.dp)
            ) {
                when {
                    d.loading -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                        TypingDotsPill()
                    }
                    d.summary != null -> Column(horizontalAlignment = Alignment.Start) {
                        SectionLabel(stringResource(R.string.headline_summary_title))
                        Spacer(Modifier.height(4.dp))
                        ContentText(
                            text = d.summary,
                            fontSize = 13.sp,
                            lineHeight = 17.sp,
                            color = SolarColors.Text,
                            textAlign = TextAlign.Start
                        )
                    }
                    else -> ContentText(
                        text = d.snippet.ifBlank { d.title },
                        fontSize = 12.5.sp,
                        lineHeight = 16.sp,
                        color = SolarColors.Text,
                        textAlign = TextAlign.Start
                    )
                }
            }
        }
        if (d.summary != null && d.snippet.isNotBlank()) {
            item {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(SolarColors.SurfaceHigh)
                        .padding(10.dp)
                ) {
                    ContentText(
                        text = d.snippet,
                        fontSize = 10.5.sp,
                        lineHeight = 14.sp,
                        color = SolarColors.Muted,
                        textAlign = TextAlign.Start
                    )
                }
            }
        }
        item {
            SolarCompactChip(
                label = stringResource(R.string.action_regenerate),
                iconRes = R.drawable.solar_refresh_linear
            ) { vm.regenerateHeadline() }
        }
    }
}

@Composable
private fun categoryLabel(index: Int): String = when (index) {
    0 -> stringResource(R.string.category_top)
    1 -> stringResource(R.string.category_world)
    2 -> stringResource(R.string.category_technology)
    3 -> stringResource(R.string.category_business)
    else -> stringResource(R.string.category_science)
}
