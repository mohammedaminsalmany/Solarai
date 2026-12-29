@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.darlex.workspace.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.darlex.workspace.DailyQuota
import app.darlex.workspace.DailyQuotaState
import kotlinx.coroutines.delay
import java.time.ZoneId

/**
 * Solar 2.9.7 — exact colors of the "Daily usage limit" card, matched to Mohammed's reference
 * screenshot (attachments/2026-12-25/1000212652-…jpg): pure white card, near-black title,
 * soft gray "used 55%", very light gray reset line, #F0F0F2 pill track with #111111 fill.
 * Dark mode keeps the same clean hierarchy on the elevated dark surface.
 */
object DailyUsageCardPalette {
    val TRACK_LIGHT: Color = Color(0xFFF0F0F2)
    val TRACK_DARK: Color = Color(0xFF26262B)
    val FILL_LIGHT: Color = Color(0xFF111111)
    val FILL_DARK: Color = Color(0xFFF5F5F7)
    val USED_TEXT_LIGHT: Color = Color(0xFF9A9A9A)
    val USED_TEXT_DARK: Color = Color(0xFF8D8D98)
    val RESET_TEXT_LIGHT: Color = Color(0xFFB3B3B3)
    val RESET_TEXT_DARK: Color = Color(0xFF6E6E79)
}

/** Bar geometry sampled from the reference: full-width pill, 8 dp tall, 50% rounded ends. */
object DailyUsageCardGeometry {
    const val BAR_HEIGHT_DP = 8
    const val CARD_RADIUS_DP = 22
    const val NARROW_STACK_WIDTH_DP = 270
}

/**
 * Minimalist "Daily usage limit" card at the very top of Settings (v2.9.7).
 *
 * English LTR, ASCII 0-9, flat rounded card (zero shadow / border), Light & Dark:
 *   Daily usage limit                            used 55%
 *   45% left               The limit resets every day at 4 AM
 *   ▓▓▓▓▓▓▓▓▓▓▓▓░░░░░░░░░░ (rounded pill progress bar)
 *
 * Tapping the card toggles a compact breakdown (units per activity, 1,000 units/day capacity
 * and the exact "Resets in Xh Ym" countdown). The countdown refreshes quietly every 15 s and
 * triggers the 4:00 AM window check automatically.
 */
@Composable
fun DailyUsageCard(
    quota: DailyQuotaState,
    onRefresh: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val pal = LocalPal.current
    val zone = remember { ZoneId.systemDefault() }
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    var expanded by remember { mutableStateOf(false) }
    val latestQuota by rememberUpdatedState(quota)
    val latestRefresh by rememberUpdatedState(onRefresh)

    LaunchedEffect(Unit) {
        latestRefresh()
        while (true) {
            val t = System.currentTimeMillis()
            nowMs = t
            // Crossing 4:00 AM while Settings is open resets the stored window immediately.
            if (DailyQuota.windowKey(t, zone) != latestQuota.windowKey) latestRefresh()
            delay(15_000L)
        }
    }

    val usage = DailyQuota.usage(quota, nowMs, zone)
    val fraction = (usage.usedPercent / 100f).coerceIn(0f, 1f)
    // v3.3.0 — smooth animated progress bar fill (0 → usedFraction on mount and on updates).
    val animatedFraction by animateFloatAsState(
        targetValue = fraction,
        animationSpec = SolarMotion.GentleSpring,
        label = "dailyUsageFill"
    )
    val track = if (pal.isLight) DailyUsageCardPalette.TRACK_LIGHT else DailyUsageCardPalette.TRACK_DARK
    val fill = if (pal.isLight) DailyUsageCardPalette.FILL_LIGHT else DailyUsageCardPalette.FILL_DARK
    val usedTone = if (pal.isLight) DailyUsageCardPalette.USED_TEXT_LIGHT else DailyUsageCardPalette.USED_TEXT_DARK
    val resetTone = if (pal.isLight) DailyUsageCardPalette.RESET_TEXT_LIGHT else DailyUsageCardPalette.RESET_TEXT_DARK
    val titleTone = if (pal.isLight) Color(0xFF0E0E0E) else Color(pal.text)

    Surface(
        modifier = modifier.fillMaxWidth().pressScale(0.985f),
        shape = RoundedCornerShape(DailyUsageCardGeometry.CARD_RADIUS_DP.dp),
        color = Color(pal.bgElevated),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(DailyUsageCardGeometry.CARD_RADIUS_DP.dp))
                .clickable { expanded = !expanded }
                .animateContentSize(animationSpec = SolarMotion.GentleSpringSize)
                .padding(horizontal = 18.dp, vertical = 16.dp)
        ) {
            // Row 1 — bold title left, soft gray "used X%" right (mirrors the reference in LTR).
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    DailyQuota.TITLE,
                    color = titleTone,
                    fontSize = fsp(18f),
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    usage.usedLabel,
                    color = usedTone,
                    fontSize = fsp(13f),
                    fontWeight = FontWeight.Normal,
                    maxLines = 1
                )
            }

            Spacer(Modifier.height(6.dp))

            // Row 2 — subtle "Y% left" and the 4 AM reset line; stacked on very narrow widths.
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val stacked = maxWidth < DailyUsageCardGeometry.NARROW_STACK_WIDTH_DP.dp
                if (stacked) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            usage.leftLabel,
                            color = usedTone,
                            fontSize = fsp(12.5f),
                            maxLines = 1
                        )
                        Text(
                            usage.resetLabel,
                            color = resetTone,
                            fontSize = fsp(12.5f),
                            maxLines = 2
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            usage.leftLabel,
                            color = usedTone,
                            fontSize = fsp(12.5f),
                            maxLines = 1
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            usage.resetLabel,
                            color = resetTone,
                            fontSize = fsp(12.5f),
                            maxLines = 1
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // Row 3 — sleek rounded pill progress bar (track + filled pill from the left).
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(DailyUsageCardGeometry.BAR_HEIGHT_DP.dp)
                    .clip(RoundedCornerShape(50))
                    .background(track)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animatedFraction)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(50))
                        .background(fill)
                )
            }

            // Optional compact breakdown, toggled by tapping the card.
            if (expanded) {
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        DailyQuota.CAPACITY_LABEL,
                        color = titleTone,
                        fontSize = fsp(12.5f),
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                    Text(
                        usage.countdownLabel,
                        color = usedTone,
                        fontSize = fsp(12.5f),
                        maxLines = 1
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    usage.detailLabel,
                    color = usedTone,
                    fontSize = fsp(11.8f),
                    lineHeight = fsp(16f)
                )
                Spacer(Modifier.height(8.dp))
                for (row in DailyQuota.breakdownRows(quota, nowMs, zone)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            row.label,
                            color = Color(pal.textMuted),
                            fontSize = fsp(12.5f),
                            maxLines = 1
                        )
                        Text(
                            "${row.units} units",
                            color = Color(pal.text),
                            fontSize = fsp(12.5f),
                            fontWeight = FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    usage.remainingLabel,
                    color = usedTone,
                    fontSize = fsp(11.8f),
                    maxLines = 1
                )
            }
        }
    }
}
