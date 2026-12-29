package app.solar.xr

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Center SpatialPanel tab: Weather — current conditions, next 12 hours, 7-day forecast. */
@Composable
fun WeatherPanel(vm: SolarViewModel) {
    val ui by vm.ui.collectAsState()
    val w = ui.weather
    val snap = w.snapshot

    LaunchedEffect(Unit) {
        vm.loadWeather()
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().height(SpatialTokens.MinTarget),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            BasicText(
                text = stringResource(R.string.weather_title),
                style = TextStyle(color = SolarColors.Text, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            )
            LiveUpdated(w.updatedAt)
            Spacer(Modifier.weight(1f))
            SpatialChip(
                tag = "weather_change_city",
                label = stringResource(R.string.weather_change_city),
                iconRes = R.drawable.solar_pin_linear,
                height = SpatialTokens.MinTarget,
                fontSize = 14.sp,
                pad = 16.dp
            ) { vm.openType(TypeMode.CITY) }
        }

        Spacer(Modifier.height(8.dp))

        if (snap == null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .glassSurface(RoundedCornerShape(SpatialTokens.CardCorner), SolarColors.GlassHigh, elevation = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    WeatherGlyph(code = 3, isDay = true, size = 64.dp)
                    BasicText(
                        text = stringResource(if (w.error) R.string.weather_failed else R.string.weather_loading),
                        style = TextStyle(color = SolarColors.Muted, fontSize = 17.sp)
                    )
                }
            }
        } else {
            // ---------- Current conditions ----------
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .glassSurface(RoundedCornerShape(SpatialTokens.CardCorner), SolarColors.GlassHigh, elevation = 6.dp)
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    BasicText(
                        text = snap.place,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = SolarColors.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    )
                    WeatherGlyph(code = snap.code, isDay = snap.isDay, size = 44.dp)
                }
                Row(verticalAlignment = Alignment.Bottom) {
                    BasicText(
                        text = SolarFormat.fmtTempF(snap.tempC),
                        maxLines = 1,
                        style = TextStyle(color = SolarColors.Text, fontSize = 64.sp, fontWeight = FontWeight.Bold, lineHeight = 66.sp)
                    )
                    BasicText(
                        text = SolarFormat.fmtTempC(snap.tempC),
                        modifier = Modifier.padding(start = 10.dp, bottom = 12.dp),
                        style = TextStyle(color = SolarColors.Muted, fontSize = 19.sp, fontWeight = FontWeight.Medium)
                    )
                    Spacer(Modifier.weight(1f))
                    BasicText(
                        text = SolarWeather.weatherLabel(snap.code, snap.isDay),
                        modifier = Modifier.padding(bottom = 14.dp),
                        style = TextStyle(color = SolarColors.Coral, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    BasicText(
                        text = stringResource(R.string.weather_hi_lo, SolarFormat.fmtTempF(snap.hiC), SolarFormat.fmtTempF(snap.loC)),
                        style = TextStyle(color = SolarColors.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum")
                    )
                    BasicText(
                        text = stringResource(R.string.weather_feels_like, SolarFormat.fmtTempF(snap.feelsC)),
                        style = TextStyle(color = SolarColors.Muted, fontSize = 14.sp)
                    )
                    if (snap.usAqi != null) {
                        val aqi = snap.usAqi
                        val good = aqi <= 50
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (good) SolarColors.GreenBg else SolarColors.AmberBg)
                                .padding(horizontal = 10.dp, vertical = 3.dp)
                        ) {
                            BasicText(
                                text = stringResource(R.string.weather_aqi, aqi.toString(), snap.aqiCategory ?: SolarWeather.aqiCategory(aqi)),
                                style = TextStyle(
                                    color = if (good) SolarColors.Green else SolarColors.Amber,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFeatureSettings = "tnum"
                                )
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        IconImage(R.drawable.solar_soundwave_linear, 15.dp, SolarColors.Muted)
                        BasicText(
                            text = stringResource(R.string.weather_wind, "${SolarFormat.toMph(snap.windKmh)} mph"),
                            style = TextStyle(color = SolarColors.Muted, fontSize = 13.sp)
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        IconImage(R.drawable.solar_bolt_linear, 15.dp, SolarColors.Muted)
                        BasicText(
                            text = stringResource(R.string.weather_humidity, "${snap.humidity}%"),
                            style = TextStyle(color = SolarColors.Muted, fontSize = 13.sp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // ---------- Next 12 hours ----------
            SectionLabel(stringResource(R.string.weather_hourly))
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                snap.hours.take(SolarWeather.HOURS_LIMIT).forEachIndexed { i, h ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.width(38.dp)
                    ) {
                        BasicText(
                            text = if (i == 0) "Now" else SolarWeather.hourLabel(h.time),
                            maxLines = 1,
                            style = TextStyle(color = if (i == 0) SolarColors.Coral else SolarColors.Muted, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                        )
                        WeatherGlyph(code = h.code, isDay = true, size = 22.dp)
                        BasicText(
                            text = SolarFormat.fmtTempF(h.tempC),
                            maxLines = 1,
                            style = TextStyle(color = SolarColors.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            SectionLabel(stringResource(R.string.weather_daily))
            Spacer(Modifier.height(2.dp))

            Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.SpaceEvenly) {
                snap.days.take(SolarWeather.DAYS_LIMIT).forEachIndexed { i, d ->
                    Row(
                        modifier = Modifier.fillMaxWidth().height(28.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        BasicText(
                            text = SolarWeather.dayLabel(d.date, i),
                            modifier = Modifier.width(64.dp),
                            maxLines = 1,
                            style = TextStyle(
                                color = if (i == 0) SolarColors.Coral else SolarColors.Text,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            WeatherGlyph(code = d.code, isDay = true, size = 20.dp)
                            BasicText(
                                text = if (d.precipProb > 0) stringResource(R.string.weather_rain, d.precipProb.toString()) else "",
                                modifier = Modifier.width(72.dp),
                                maxLines = 1,
                                style = TextStyle(color = SolarColors.Muted, fontSize = 12.sp, fontFeatureSettings = "tnum")
                            )
                        }
                        BasicText(
                            text = SolarFormat.fmtTempF(d.hiC) + "  /  " + SolarFormat.fmtTempF(d.loC),
                            maxLines = 1,
                            style = TextStyle(color = SolarColors.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum", textAlign = TextAlign.End)
                        )
                    }
                }
            }
        }
    }
}
