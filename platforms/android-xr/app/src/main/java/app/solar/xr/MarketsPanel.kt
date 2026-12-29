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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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

/** Center SpatialPanel tab: Markets — all 8 symbols (4 stocks + 4 FX) with sparklines. */
@Composable
fun MarketsPanel(vm: SolarViewModel) {
    val ui by vm.ui.collectAsState()
    val m = ui.markets

    LaunchedEffect(Unit) {
        vm.loadMarkets(force = false)
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().height(SpatialTokens.MinTarget),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            BasicText(
                text = stringResource(R.string.markets_title),
                style = TextStyle(color = SolarColors.Text, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            )
            LiveUpdated(m.updatedAt)
            Spacer(Modifier.weight(1f))
            SpatialChip(
                tag = "markets_refresh",
                label = stringResource(R.string.markets_refresh),
                iconRes = R.drawable.solar_refresh_linear,
                height = SpatialTokens.MinTarget,
                fontSize = 14.sp,
                pad = 16.dp
            ) { vm.loadMarkets(force = true) }
        }

        Spacer(Modifier.height(8.dp))

        if (m.quotes.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .glassSurface(RoundedCornerShape(SpatialTokens.CardCorner), SolarColors.GlassHigh, elevation = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                BasicText(
                    text = stringResource(if (m.error) R.string.markets_failed else R.string.markets_loading),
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
                items(items = m.quotes, key = { it.symbol }) { q ->
                    QuoteCard(quote = q, tag = "market_quote_${q.symbol}")
                }
            }
        }
    }
}

@Composable
private fun QuoteCard(quote: Quote, tag: String) {
    val pct = quote.changePct
    val positive = (pct ?: 0.0) >= 0.0
    SpatialFocusable(
        tag = tag,
        onClick = { },
        modifier = Modifier.fillMaxWidth().height(112.dp),
        shape = RoundedCornerShape(20.dp),
        backgroundColor = SolarColors.GlassHigh,
        focusedBackgroundColor = SolarColors.GlassFocus,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        content = { _ ->
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    BasicText(
                        text = quote.symbol,
                        maxLines = 1,
                        style = TextStyle(color = SolarColors.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    )
                    BasicText(
                        text = quote.name,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = SolarColors.Muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    BasicText(
                        text = SolarMarkets.priceText(quote.price, quote.isFx),
                        maxLines = 1,
                        style = TextStyle(
                            color = SolarColors.Text,
                            fontSize = if (quote.price >= 100.0) 26.sp else 24.sp,
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum"
                        )
                    )
                    if (quote.spark.size >= 2) {
                        Sparkline(
                            values = quote.spark,
                            positive = positive,
                            modifier = Modifier.width(64.dp).height(24.dp)
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (positive) SolarColors.GreenBg else SolarColors.RedBg)
                        .padding(horizontal = 10.dp, vertical = 3.dp)
                ) {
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
        }
    )
}
