package app.solar.wear

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.Text
import androidx.navigation.NavHostController

@Composable
fun WeatherScreen(nav: NavHostController, vm: SolarViewModel) {
    val ui by vm.ui.collectAsState()
    val w = ui.weather

    LaunchedEffect(Unit) { vm.loadWeather() }

    WearScreen {
        item {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = stringResource(R.string.weather_title).uppercase(),
                    fontSize = 10.sp,
                    color = SolarColors.Muted,
                    letterSpacing = 1.2.sp
                )
                Text(
                    text = ui.settings.city,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = SolarColors.Text
                )
            }
        }

        val snap = w.snapshot
        if (snap == null) {
            if (w.loading) {
                item { TypingDotsPill() }
                item { Text(stringResource(R.string.weather_loading), fontSize = 11.sp, color = SolarColors.Muted) }
            } else {
                item { Text(stringResource(R.string.weather_failed), fontSize = 12.sp, color = SolarColors.Text) }
                item { SolarCompactChip(label = stringResource(R.string.chat_error_retry), iconRes = R.drawable.solar_refresh_linear, primary = true) { vm.loadWeather(true) } }
            }
        } else {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    WeatherGlyph(code = snap.code, isDay = snap.isDay, size = 42.dp)
                    Column(horizontalAlignment = Alignment.Start) {
                        Row(verticalAlignment = Alignment.Top) {
                            Text(
                                text = "${SolarFormat.fmtTempF(snap.tempC).dropLast(1)}\u00B0",
                                fontSize = 38.sp,
                                fontWeight = FontWeight.Bold,
                                color = SolarColors.Text
                            )
                            Text(
                                text = "F",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = SolarColors.Muted,
                                modifier = Modifier.padding(top = 7.dp, start = 1.dp)
                            )
                        }
                        Text(
                            text = SolarWeather.weatherLabel(snap.code, snap.isDay) + "  \u00B7  " + SolarFormat.fmtTempC(snap.tempC),
                            fontSize = 11.5.sp,
                            color = SolarColors.Text
                        )
                    }
                }
            }
            item {
                Text(
                    text = stringResource(R.string.weather_hi_lo, SolarFormat.fmtTempF(snap.hiC), SolarFormat.fmtTempF(snap.loC)) + "   \u00B7   " +
                        stringResource(R.string.weather_feels_like, SolarFormat.fmtTempF(snap.feelsC)),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = SolarColors.Text
                )
            }
            item {
                Text(
                    text = stringResource(R.string.weather_wind, "${SolarFormat.toMph(snap.windKmh)} mph") + "   \u00B7   " +
                        stringResource(R.string.weather_humidity, "${snap.humidity}%"),
                    fontSize = 10.5.sp,
                    color = SolarColors.Muted
                )
            }
            if (snap.hours.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .clip(RoundedCornerShape(16.dp))
                            .background(SolarColors.Surface)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        snap.hours.take(6).forEachIndexed { i, h ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = if (i == 0) stringResource(R.string.weather_now) else SolarWeather.hourLabel(h.time),
                                    fontSize = 9.5.sp,
                                    color = SolarColors.Muted,
                                    maxLines = 1
                                )
                                Spacer(Modifier.height(3.dp))
                                WeatherGlyph(code = h.code, isDay = true, size = 18.dp)
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = SolarFormat.fmtTempF(h.tempC),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = SolarColors.Text
                                )
                            }
                        }
                    }
                }
            }
            val aqi = snap.usAqi
            if (aqi != null) {
                item {
                    val cat = snap.aqiCategory ?: SolarWeather.aqiCategory(aqi)
                    val (bg, fg) = aqiColors(aqi)
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(bg)
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.weather_aqi, aqi.toString(), cat),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = fg
                        )
                    }
                }
            }
            item {
                SolarCompactChip(
                    label = stringResource(R.string.weather_change_city),
                    iconRes = R.drawable.solar_pin_linear
                ) {
                    vm.setTypeMode(TypeMode.CITY)
                    nav.navigate("type") { launchSingleTop = true }
                }
            }
            if (w.updatedAt > 0L) {
                item {
                    Text(
                        text = stringResource(R.string.live_updated, SolarFormat.timeShort(w.updatedAt)),
                        fontSize = 9.5.sp,
                        color = SolarColors.Dim
                    )
                }
            }
        }
    }
}

private fun aqiColors(aqi: Int): Pair<Color, Color> = when {
    aqi <= 50 -> SolarColors.GreenBg to SolarColors.Green
    aqi <= 100 -> SolarColors.AmberBg to SolarColors.Amber
    aqi <= 150 -> SolarColors.AmberBg to SolarColors.Amber
    else -> SolarColors.RedBg to SolarColors.Red
}
