package app.solar.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun WeatherScreen(vm: SolarViewModel) {
    val ui by vm.ui.collectAsState()
    val w = ui.weather
    val snap = w.snapshot

    LaunchedEffect(Unit) {
        vm.loadWeather()
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().height(40.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            BasicText(
                text = stringResource(R.string.weather_title),
                style = TextStyle(color = SolarColors.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            )
            LiveUpdated(w.updatedAt)
            Spacer(Modifier.weight(1f))
            TvChip(
                tag = "weather_change_city",
                label = stringResource(R.string.weather_change_city),
                iconRes = R.drawable.solar_pin_linear,
                height = 42.dp,
                fontSize = 14.sp
            ) { vm.openType(TypeMode.CITY) }
        }

        Spacer(Modifier.height(10.dp))

        if (snap == null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(26.dp))
                    .background(SolarColors.Surface),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    WeatherGlyph(code = 3, isDay = true, size = 64.dp)
                    BasicText(
                        text = stringResource(if (w.error) R.string.weather_failed else R.string.weather_loading),
                        style = TextStyle(color = SolarColors.Muted, fontSize = 18.sp)
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().weight(1f),
                horizontalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                // ---------- Left: huge current conditions ----------
                Column(
                    modifier = Modifier
                        .weight(0.95f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(26.dp))
                        .background(SolarColors.Surface)
                        .padding(horizontal = 22.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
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
                            style = TextStyle(color = SolarColors.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        )
                        WeatherGlyph(code = snap.code, isDay = snap.isDay, size = 46.dp)
                    }

                    Row(verticalAlignment = Alignment.Bottom) {
                        BasicText(
                            text = SolarFormat.fmtTempF(snap.tempC),
                            maxLines = 1,
                            style = TextStyle(color = SolarColors.Text, fontSize = 64.sp, fontWeight = FontWeight.Bold, lineHeight = 68.sp)
                        )
                        BasicText(
                            text = SolarFormat.fmtTempC(snap.tempC),
                            modifier = Modifier.padding(start = 10.dp, bottom = 12.dp),
                            style = TextStyle(color = SolarColors.Muted, fontSize = 20.sp, fontWeight = FontWeight.Medium)
                        )
                    }

                    BasicText(
                        text = SolarWeather.weatherLabel(snap.code, snap.isDay),
                        style = TextStyle(color = SolarColors.Coral, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    )

                    BasicText(
                        text = stringResource(R.string.weather_hi_lo, SolarFormat.fmtTempF(snap.hiC), SolarFormat.fmtTempF(snap.loC)),
                        style = TextStyle(color = SolarColors.Text, fontSize = 16.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum")
                    )

                    BasicText(
                        text = stringResource(R.string.weather_feels_like, SolarFormat.fmtTempF(snap.feelsC)),
                        style = TextStyle(color = SolarColors.Muted, fontSize = 15.sp)
                    )

                    Spacer(Modifier.height(2.dp))

                    // AQI pill
                    if (snap.usAqi != null) {
                        val aqi = snap.usAqi
                        val good = aqi <= 50
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (good) SolarColors.GreenBg else SolarColors.AmberBg)
                                .padding(horizontal = 14.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            BasicText(
                                text = stringResource(R.string.weather_aqi, aqi.toString(), snap.aqiCategory ?: SolarWeather.aqiCategory(aqi)),
                                style = TextStyle(
                                    color = if (good) SolarColors.Green else SolarColors.Amber,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFeatureSettings = "tnum"
                                )
                            )
                        }
                    }

                    Spacer(Modifier.weight(1f))

                    Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            IconImage(R.drawable.solar_soundwave_linear, 16.dp, SolarColors.Muted)
                            BasicText(
                                text = stringResource(R.string.weather_wind, "${SolarFormat.toMph(snap.windKmh)} mph"),
                                style = TextStyle(color = SolarColors.Muted, fontSize = 14.sp)
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            IconImage(R.drawable.solar_bolt_linear, 16.dp, SolarColors.Muted)
                            BasicText(
                                text = stringResource(R.string.weather_humidity, "${snap.humidity}%"),
                                style = TextStyle(color = SolarColors.Muted, fontSize = 14.sp)
                            )
                        }
                    }
                }

                // ---------- Right: 12-hour strip + 7-day forecast ----------
                Column(
                    modifier = Modifier
                        .weight(1.25f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(26.dp))
                        .background(SolarColors.Surface)
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SectionLabel(stringResource(R.string.weather_hourly))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        snap.hours.take(SolarWeather.HOURS_LIMIT).forEachIndexed { i, h ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.width(36.dp)
                            ) {
                                BasicText(
                                    text = if (i == 0) "Now" else SolarWeather.hourLabel(h.time),
                                    maxLines = 1,
                                    style = TextStyle(color = if (i == 0) SolarColors.Coral else SolarColors.Muted, fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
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

                    Spacer(Modifier.height(2.dp))
                    SectionLabel(stringResource(R.string.weather_daily))

                    snap.days.take(SolarWeather.DAYS_LIMIT).forEachIndexed { i, d ->
                        Row(
                            modifier = Modifier.fillMaxWidth().height(27.dp),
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
}
