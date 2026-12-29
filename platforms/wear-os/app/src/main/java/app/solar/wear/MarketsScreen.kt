package app.solar.wear

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material.Text

@Composable
fun MarketsScreen(vm: SolarViewModel) {
    val ui by vm.ui.collectAsState()
    val m = ui.markets

    LaunchedEffect(Unit) { vm.loadMarkets() }

    WearScreen {
        item {
            Text(
                text = stringResource(R.string.markets_title),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = SolarColors.Text
            )
        }
        if (m.quotes.isEmpty()) {
            if (m.loading) {
                item { TypingDotsPill() }
                item { Text(stringResource(R.string.markets_loading), fontSize = 11.sp, color = SolarColors.Muted) }
            } else {
                item { Text(stringResource(R.string.markets_failed), fontSize = 12.sp, color = SolarColors.Text) }
                item { SolarCompactChip(label = stringResource(R.string.chat_error_retry), iconRes = R.drawable.solar_refresh_linear, primary = true) { vm.loadMarkets(true) } }
            }
        } else {
            val stocks = m.quotes.filter { !it.isFx }
            val fx = m.quotes.filter { it.isFx }
            if (stocks.isNotEmpty()) {
                item { SectionLabel(stringResource(R.string.markets_stocks)) }
                items(stocks, key = { it.symbol }) { q -> MarketCard(q) }
            }
            if (fx.isNotEmpty()) {
                item { SectionLabel(stringResource(R.string.markets_fx)) }
                items(fx, key = { it.symbol }) { q -> MarketCard(q) }
            }
            item {
                SolarCompactChip(label = "Refresh", iconRes = R.drawable.solar_refresh_linear) { vm.loadMarkets(true) }
            }
            if (m.updatedAt > 0L) {
                item {
                    Text(
                        text = stringResource(R.string.live_updated, SolarFormat.timeShort(m.updatedAt)),
                        fontSize = 9.5.sp,
                        color = SolarColors.Dim
                    )
                }
            }
        }
    }
}

@Composable
private fun MarketCard(q: Quote) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(SolarColors.Surface)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
            ContentText(
                text = q.symbol,
                fontSize = 13.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = SolarColors.Text,
                tabular = true
            )
            Text(
                text = q.name,
                fontSize = 9.5.sp,
                color = SolarColors.Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Start
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            ContentText(
                text = SolarMarkets.priceText(q.price, q.isFx),
                fontSize = 13.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = SolarColors.Text,
                textAlign = TextAlign.End,
                tabular = true
            )
            Spacer(Modifier.height(1.dp))
            val pct = q.changePct
            val up = pct == null || pct >= 0.0
            val bg = if (up) SolarColors.GreenBg else SolarColors.RedBg
            val fg = if (up) SolarColors.Green else SolarColors.Red
            Box(Modifier.clip(RoundedCornerShape(8.dp)).background(bg).padding(horizontal = 5.dp, vertical = 1.dp)) {
                ContentText(
                    text = SolarMarkets.pctText(pct),
                    fontSize = 9.5.sp,
                    lineHeight = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = fg,
                    textAlign = TextAlign.End,
                    tabular = true
                )
            }
        }
    }
}
