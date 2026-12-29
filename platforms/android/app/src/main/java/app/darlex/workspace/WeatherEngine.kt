package app.darlex.workspace

import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Solar 3.4.3 — the intelligent weather system's pure-Kotlin core (no Android imports).
 *
 *  - [WeatherIntentParser]: natural English + Persian weather-question detection, city
 *    extraction, day hint (today / tomorrow / weekend / weekday) and focus (rain / wind /
 *    temperature / air quality) so the Weather Card can open on the right pill tab.
 *  - WMO weather-code -> condition label + expressive [WeatherIconKind] (day / night aware).
 *  - Unit conversion + formatting (ASCII 0-9 only): °C <-> °F, km/h <-> mph, compass, clocks.
 *  - Open-Meteo JSON parsers (geocoding, forecast, air quality).
 *  - [WeatherReport] JSON round-trip so a Weather Card persists inside DarlexMessage
 *    (darlex_data.json) and re-renders identically after reopening the app.
 *  - [toGroundingBlock]: exact live numbers for Solar's short natural reply, and
 *    [summaryReply]: a local natural fallback if the AI request itself fails.
 */
object WeatherEngine {

    const val DATA_SOURCE = "Open-Meteo"
    const val CACHE_TTL_MS = 15 * 60 * 1000L
    const val NO_CITY_REPLY = "Which city would you like the weather for?"
    const val NOT_FOUND_REPLY = "I couldn't find that place. Try a nearby city or check the spelling."
    const val NETWORK_REPLY = "I couldn't reach the weather service right now. Please try again in a moment."
    const val HOURLY_COUNT = 24
    const val DAILY_COUNT = 7

    // ------------------------------------------------------------------ units & tabs

    enum class TempUnit(val key: String) {
        C("C"), F("F");

        companion object {
            fun fromKey(key: String?): TempUnit =
                if (key?.trim()?.uppercase(Locale.US) == "F") F else C
        }
    }

    enum class WeatherTab(val id: String, val label: String) {
        TEMPERATURE("temperature", "Temperature"),
        PRECIPITATION("precipitation", "Precipitation"),
        WIND("wind", "Wind");

        companion object {
            fun fromId(id: String?): WeatherTab =
                entries.firstOrNull { it.id == id?.trim()?.lowercase(Locale.US) } ?: TEMPERATURE
        }
    }

    enum class WeatherIconKind {
        CLEAR_DAY, CLEAR_NIGHT, PARTLY_CLOUDY_DAY, PARTLY_CLOUDY_NIGHT, CLOUDY, FOG,
        DRIZZLE, RAIN, HEAVY_RAIN, FREEZING_RAIN, SLEET, SNOW, STORM
    }

    enum class WeatherDayHint { NONE, TODAY, TOMORROW, WEEKEND, WEEKDAY }

    enum class WeatherFailure { NOT_FOUND, NETWORK }

    // ------------------------------------------------------------------ data model

    data class WeatherPlace(
        val name: String = "",
        val country: String = "",
        val countryCode: String = "",
        val admin1: String = "",
        val latitude: Double = 0.0,
        val longitude: Double = 0.0,
        val timezone: String = "",
        val population: Int = 0
    )

    data class WeatherNow(
        val tempC: Double = 0.0,
        val feelsC: Double = 0.0,
        val humidity: Int = 0,
        val isDay: Boolean = true,
        val code: Int = 0,
        val icon: WeatherIconKind = WeatherIconKind.CLEAR_DAY,
        val windKmh: Double = 0.0,
        val windDir: Int = 0,
        val uv: Double = 0.0
    )

    data class WeatherHour(
        val time: String = "",
        val hour: Int = 0,
        val hourLabel: String = "",
        val tempC: Double = 0.0,
        val precipProb: Int = 0,
        val precipMm: Double = 0.0,
        val code: Int = 0,
        val icon: WeatherIconKind = WeatherIconKind.CLEAR_DAY,
        val windKmh: Double = 0.0,
        val windDir: Int = 0,
        val isDay: Boolean = true,
        val humidity: Int = 0,
        val feelsC: Double = 0.0,
        val uv: Double = 0.0
    )

    data class WeatherDay(
        val date: String = "",
        val label: String = "",
        val code: Int = 0,
        val icon: WeatherIconKind = WeatherIconKind.CLEAR_DAY,
        val maxC: Double = 0.0,
        val minC: Double = 0.0,
        val precipProb: Int = 0,
        val sunrise: String = "",
        val sunset: String = "",
        val uvMax: Double = 0.0,
        val windMaxKmh: Double = 0.0
    )

    data class WeatherAirQuality(
        val usAqi: Int = 0,
        val pm25: Double = 0.0,
        val pm10: Double = 0.0,
        val ozone: Double = 0.0
    ) {
        val level: String get() = aqiLevel(usAqi)
    }

    data class WeatherReport(
        val location: String = "",
        val region: String = "",
        val country: String = "",
        val countryCode: String = "",
        val latitude: Double = 0.0,
        val longitude: Double = 0.0,
        val timezone: String = "",
        val fetchedAt: Long = 0L,
        val localTime: String = "",
        val now: WeatherNow = WeatherNow(),
        val hours: List<WeatherHour> = emptyList(),
        val days: List<WeatherDay> = emptyList(),
        val air: WeatherAirQuality? = null,
        val initialTab: WeatherTab = WeatherTab.TEMPERATURE,
        val initialDetails: Boolean = false,
        val targetDayIndex: Int = 0,
        val targetLabel: String = ""
    ) {
        val condition: String get() = conditionLabel(now.code)
        val targetDay: WeatherDay? get() = days.getOrNull(targetDayIndex) ?: days.firstOrNull()
    }

    data class WeatherIntent(
        val raw: String = "",
        val city: String? = null,
        val dayHint: WeatherDayHint = WeatherDayHint.NONE,
        val weekday: Int = 0,
        val focus: WeatherTab = WeatherTab.TEMPERATURE,
        val openDetails: Boolean = false,
        val persian: Boolean = false,
        val asksUmbrella: Boolean = false
    )

    // ------------------------------------------------------------------ WMO codes

    private val WMO_LABELS: Map<Int, String> = mapOf(
        0 to "Clear", 1 to "Mainly clear", 2 to "Partly cloudy", 3 to "Overcast",
        45 to "Fog", 48 to "Rime fog",
        51 to "Light drizzle", 53 to "Drizzle", 55 to "Dense drizzle",
        56 to "Freezing drizzle", 57 to "Freezing drizzle",
        61 to "Light rain", 63 to "Rain", 65 to "Heavy rain",
        66 to "Freezing rain", 67 to "Freezing rain",
        71 to "Light snow", 73 to "Snow", 75 to "Heavy snow", 77 to "Snow grains",
        80 to "Light showers", 81 to "Showers", 82 to "Heavy showers",
        85 to "Snow showers", 86 to "Heavy snow showers",
        95 to "Thunderstorm", 96 to "Thunderstorm with hail", 99 to "Thunderstorm with hail"
    )

    fun conditionLabel(code: Int): String = WMO_LABELS[code] ?: "Unknown"

    /** WMO code + day/night flag -> expressive icon kind. */
    fun iconFor(code: Int, isDay: Boolean): WeatherIconKind = when (code) {
        0 -> if (isDay) WeatherIconKind.CLEAR_DAY else WeatherIconKind.CLEAR_NIGHT
        1, 2 -> if (isDay) WeatherIconKind.PARTLY_CLOUDY_DAY else WeatherIconKind.PARTLY_CLOUDY_NIGHT
        3 -> WeatherIconKind.CLOUDY
        45, 48 -> WeatherIconKind.FOG
        51, 53, 55 -> WeatherIconKind.DRIZZLE
        56, 57, 66, 67 -> WeatherIconKind.FREEZING_RAIN
        61, 63, 80, 81 -> WeatherIconKind.RAIN
        65, 82 -> WeatherIconKind.HEAVY_RAIN
        71, 73, 75, 77, 85, 86 -> WeatherIconKind.SNOW
        95, 96, 99 -> WeatherIconKind.STORM
        else -> WeatherIconKind.CLOUDY
    }

    fun aqiLevel(aqi: Int): String = when {
        aqi <= 50 -> "Good"
        aqi <= 100 -> "Moderate"
        aqi <= 150 -> "Unhealthy for sensitive groups"
        aqi <= 200 -> "Unhealthy"
        aqi <= 300 -> "Very unhealthy"
        else -> "Hazardous"
    }

    // ------------------------------------------------------------------ units & formatting

    fun toFahrenheit(c: Double): Double = c * 9.0 / 5.0 + 32.0

    fun roundTemp(c: Double, unit: TempUnit): Int =
        (if (unit == TempUnit.F) toFahrenheit(c) else c).roundToInt()

    /** ASCII integer only: "1", "-3", "33". */
    fun tempNumber(c: Double, unit: TempUnit): String = roundTemp(c, unit).toString()

    /** "-3°" — the compact figure used in the summary line and strips. */
    fun tempShort(c: Double, unit: TempUnit): String = tempNumber(c, unit) + "°"

    fun tempSuffix(unit: TempUnit): String = if (unit == TempUnit.F) "°F" else "°C"

    /** "1°C" / "33°F" — the big hero figure. */
    fun tempWithUnit(c: Double, unit: TempUnit): String = tempNumber(c, unit) + tempSuffix(unit)

    fun windValue(kmh: Double, unit: TempUnit): Int =
        if (unit == TempUnit.F) (kmh * 0.621371).roundToInt() else kmh.roundToInt()

    fun windUnitLabel(unit: TempUnit): String = if (unit == TempUnit.F) "mph" else "km/h"

    /** "12 km/h" (°C) or "7 mph" (°F). */
    fun formatWind(kmh: Double, unit: TempUnit): String = "${windValue(kmh, unit)} ${windUnitLabel(unit)}"

    fun compass(deg: Int): String {
        val names = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        val norm = ((deg % 360) + 360) % 360
        return names[((norm + 22.5) / 45.0).toInt() % 8]
    }

    /** Direction the wind blows TOWARD (arrow rotation in degrees clockwise from north). */
    fun windArrowDegrees(fromDeg: Int): Int = (((fromDeg + 180) % 360) + 360) % 360

    /** 0 -> "12 AM", 6 -> "6 AM", 12 -> "12 PM", 13 -> "1 PM". */
    fun hourLabel(hour: Int): String {
        val h = ((hour % 24) + 24) % 24
        val ampm = if (h < 12) "AM" else "PM"
        val h12 = when (h % 12) { 0 -> 12; else -> h % 12 }
        return "$h12 $ampm"
    }

    /** "2026-12-26T07:18" -> "7:18 AM". ISO strings without a timezone are local already. */
    fun clockLabel(iso: String): String {
        val s = iso.trim()
        val t = s.substringAfter('T', "")
        if (t.length < 5) return ""
        val h = t.substring(0, 2).toIntOrNull() ?: return ""
        val m = t.substring(3, 5).toIntOrNull() ?: return ""
        val ampm = if (h < 12) "AM" else "PM"
        val h12 = when (h % 12) { 0 -> 12; else -> h % 12 }
        return String.format(Locale.US, "%d:%02d %s", h12, m, ampm)
    }

    private fun hourOf(iso: String): Int = iso.substringAfter('T', "00:00").take(2).toIntOrNull() ?: 0

    private fun dateOf(iso: String): String = iso.substringBefore('T', "")

    private fun dayNameShort(dateIso: String): String = try {
        val d = LocalDate.parse(dateIso).dayOfWeek
        when (d) {
            DayOfWeek.MONDAY -> "Mon"; DayOfWeek.TUESDAY -> "Tue"; DayOfWeek.WEDNESDAY -> "Wed"
            DayOfWeek.THURSDAY -> "Thu"; DayOfWeek.FRIDAY -> "Fri"; DayOfWeek.SATURDAY -> "Sat"
            DayOfWeek.SUNDAY -> "Sun"
        }
    } catch (_: Exception) { "" }

    fun dayNameFull(dow: Int): String = when (dow) {
        1 -> "Monday"; 2 -> "Tuesday"; 3 -> "Wednesday"; 4 -> "Thursday"
        5 -> "Friday"; 6 -> "Saturday"; 7 -> "Sunday"; else -> ""
    }

    fun weekdayNumber(name: String?): Int = when (name?.trim()?.lowercase(Locale.US)) {
        "monday", "mon" -> 1
        "tuesday", "tue", "tues" -> 2
        "wednesday", "wed", "weds" -> 3
        "thursday", "thu", "thur", "thurs" -> 4
        "friday", "fri" -> 5
        "saturday", "sat" -> 6
        "sunday", "sun" -> 7
        else -> 0
    }

    /** Reference summary line: "High: 8°  Low: 1°  Precip: 10%". */
    fun summaryLine(report: WeatherReport, unit: TempUnit): String {
        val d = report.targetDay ?: return ""
        return "High: ${tempShort(d.maxC, unit)}  Low: ${tempShort(d.minC, unit)}  Precip: ${d.precipProb}%"
    }

    fun precipBarFraction(mm: Double): Float = (mm / 5.0).coerceIn(0.0, 1.0).toFloat()

    fun precipMmLabel(mm: Double): String {
        val v = if (mm < 0.05) 0.0 else mm
        return String.format(Locale.US, "%.1f mm", v)
    }

    /** Cache file name for one city (ASCII only, stable). */
    fun cacheFileName(city: String): String {
        val norm = city.trim().lowercase(Locale.US)
        var h = 1125899906842597L
        for (ch in norm) h = 31 * h + ch.code
        val hex = java.lang.Long.toHexString(h and 0x7fffffffffffffffL)
        val slug = norm.replace(Regex("[^a-z0-9]+"), "-").trim('-').take(24).ifBlank { "city" }
        return "solar_weather_v1_${slug}_$hex.json"
    }

    fun isCacheFresh(savedAt: Long, nowMs: Long, ttlMs: Long = CACHE_TTL_MS): Boolean =
        savedAt > 0L && nowMs >= savedAt && (nowMs - savedAt) < ttlMs

    // ------------------------------------------------------------------ JSON

    fun parsePlace(json: String?): WeatherPlace? {
        if (json.isNullOrBlank()) return null
        return try {
            val arr = JSONObject(json).optJSONArray("results") ?: return null
            if (arr.length() == 0) return null
            val o = arr.optJSONObject(0) ?: return null
            val lat = o.optDouble("latitude", Double.NaN)
            val lon = o.optDouble("longitude", Double.NaN)
            if (lat.isNaN() || lon.isNaN()) return null
            WeatherPlace(
                name = o.optString("name", "").trim(),
                country = o.optString("country", "").trim(),
                countryCode = o.optString("country_code", "").trim(),
                admin1 = o.optString("admin1", "").trim(),
                latitude = lat,
                longitude = lon,
                timezone = o.optString("timezone", "").trim(),
                population = o.optInt("population", 0)
            )
        } catch (_: Exception) {
            null
        }
    }

    fun parseAirQuality(json: String?): WeatherAirQuality? {
        if (json.isNullOrBlank()) return null
        return try {
            val cur = JSONObject(json).optJSONObject("current") ?: return null
            if (cur.isNull("us_aqi")) return null
            val aqi = cur.optDouble("us_aqi", Double.NaN)
            if (aqi.isNaN()) return null
            WeatherAirQuality(
                usAqi = aqi.roundToInt(),
                pm25 = round1(cur.optDouble("pm2_5", 0.0)),
                pm10 = round1(cur.optDouble("pm10", 0.0)),
                ozone = round1(cur.optDouble("ozone", 0.0))
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun round1(v: Double): Double = if (v.isNaN() || v.isInfinite()) 0.0 else (v * 10.0).roundToInt() / 10.0

    private fun dbl(arr: JSONArray?, i: Int, fallback: Double = 0.0): Double {
        if (arr == null || i < 0 || i >= arr.length() || arr.isNull(i)) return fallback
        val v = arr.optDouble(i, fallback)
        return if (v.isNaN() || v.isInfinite()) fallback else v
    }

    private fun str(arr: JSONArray?, i: Int, fallback: String = ""): String {
        if (arr == null || i < 0 || i >= arr.length() || arr.isNull(i)) return fallback
        return arr.optString(i, fallback)
    }

    /**
     * Parses an Open-Meteo forecast response (+ optional air-quality response) into a
     * [WeatherReport]: 24 hours from the current hour, 7 daily forecasts and the resolved
     * target day / initial tab from the user's [WeatherIntent].
     */
    fun parseForecast(
        forecastJson: String?,
        airJson: String?,
        place: WeatherPlace,
        intent: WeatherIntent? = null,
        nowMs: Long = System.currentTimeMillis()
    ): WeatherReport? {
        if (forecastJson.isNullOrBlank()) return null
        return try {
            val root = JSONObject(forecastJson)
            val cur = root.optJSONObject("current") ?: return null
            val h = root.optJSONObject("hourly") ?: return null
            val d = root.optJSONObject("daily") ?: return null
            val hTime = h.optJSONArray("time") ?: return null
            val hTemp = h.optJSONArray("temperature_2m")
            val hProb = h.optJSONArray("precipitation_probability")
            val hPrec = h.optJSONArray("precipitation")
            val hCode = h.optJSONArray("weather_code")
            val hWind = h.optJSONArray("wind_speed_10m")
            val hWindDir = h.optJSONArray("wind_direction_10m")
            val hDay = h.optJSONArray("is_day")
            val hHum = h.optJSONArray("relative_humidity_2m")
            val hFeels = h.optJSONArray("apparent_temperature")
            val hUv = h.optJSONArray("uv_index")

            val localTime = cur.optString("time", str(hTime, 0)).trim()
            val nowCode = cur.optInt("weather_code", 0)
            val dayFlag = cur.isNull("is_day") || cur.optInt("is_day", 1) == 1
            val nowTemp = round1(cur.optDouble("temperature_2m", 0.0))
            val now = WeatherNow(
                tempC = nowTemp,
                feelsC = round1(cur.optDouble("apparent_temperature", nowTemp)),
                humidity = cur.optDouble("relative_humidity_2m", 0.0).roundToInt(),
                isDay = dayFlag,
                code = nowCode,
                icon = iconFor(nowCode, dayFlag),
                windKmh = round1(cur.optDouble("wind_speed_10m", 0.0)),
                windDir = cur.optDouble("wind_direction_10m", 0.0).roundToInt(),
                uv = round1(cur.optDouble("uv_index", 0.0))
            )

            // Start the 24-hour strip at the current hour (local time from timezone=auto).
            val curHour = hourOf(localTime)
            val curDate = dateOf(localTime)
            var start = 0
            for (i in 0 until hTime.length()) {
                val t = hTime.optString(i, "")
                if (dateOf(t) == curDate && hourOf(t) == curHour) { start = i; break }
                if (dateOf(t) == curDate && hourOf(t) >= curHour && start == 0 && hourOf(t) > curHour) { start = i; break }
            }
            val hours = ArrayList<WeatherHour>()
            var i = start
            while (i < hTime.length() && hours.size < HOURLY_COUNT) {
                val t = hTime.optString(i, "")
                val code = (hCode?.let { if (i < it.length() && !it.isNull(i)) it.optInt(i, 0) else 0 }) ?: 0
                val isDay = hDay?.let { if (i < it.length() && !it.isNull(i)) it.optInt(i, 1) == 1 else true } ?: true
                val hour = hourOf(t)
                val temp = round1(dbl(hTemp, i))
                hours.add(
                    WeatherHour(
                        time = t,
                        hour = hour,
                        hourLabel = hourLabel(hour),
                        tempC = temp,
                        precipProb = dbl(hProb, i).roundToInt().coerceIn(0, 100),
                        precipMm = round1(dbl(hPrec, i)),
                        code = code,
                        icon = iconFor(code, isDay),
                        windKmh = round1(dbl(hWind, i)),
                        windDir = dbl(hWindDir, i).roundToInt(),
                        isDay = isDay,
                        humidity = dbl(hHum, i).roundToInt(),
                        feelsC = round1(dbl(hFeels, i, temp)),
                        uv = round1(dbl(hUv, i))
                    )
                )
                i++
            }

            val dTime = d.optJSONArray("time")
            val dCode = d.optJSONArray("weather_code")
            val dMax = d.optJSONArray("temperature_2m_max")
            val dMin = d.optJSONArray("temperature_2m_min")
            val dProb = d.optJSONArray("precipitation_probability_max")
            val dRise = d.optJSONArray("sunrise")
            val dSet = d.optJSONArray("sunset")
            val dUv = d.optJSONArray("uv_index_max")
            val dWind = d.optJSONArray("wind_speed_10m_max")
            val days = ArrayList<WeatherDay>()
            if (dTime != null) {
                val n = minOf(dTime.length(), DAILY_COUNT)
                for (k in 0 until n) {
                    val code = if (dCode != null && k < dCode.length() && !dCode.isNull(k)) dCode.optInt(k, 0) else 0
                    val date = dTime.optString(k, "")
                    days.add(
                        WeatherDay(
                            date = date,
                            label = if (k == 0) "Today" else dayNameShort(date),
                            code = code,
                            icon = iconFor(code, true),
                            maxC = round1(dbl(dMax, k)),
                            minC = round1(dbl(dMin, k)),
                            precipProb = dbl(dProb, k).roundToInt().coerceIn(0, 100),
                            sunrise = str(dRise, k),
                            sunset = str(dSet, k),
                            uvMax = round1(dbl(dUv, k)),
                            windMaxKmh = round1(dbl(dWind, k))
                        )
                    )
                }
            }
            if (days.isEmpty()) return null

            val (targetIndex, targetLabel) = resolveTarget(intent?.dayHint ?: WeatherDayHint.NONE, intent?.weekday ?: 0, days)
            WeatherReport(
                location = place.name.ifBlank { place.admin1 },
                region = place.admin1,
                country = place.country,
                countryCode = place.countryCode,
                latitude = place.latitude,
                longitude = place.longitude,
                timezone = root.optString("timezone", place.timezone).ifBlank { place.timezone },
                fetchedAt = nowMs,
                localTime = localTime,
                now = now,
                hours = hours,
                days = days,
                air = parseAirQuality(airJson),
                initialTab = intent?.focus ?: WeatherTab.TEMPERATURE,
                initialDetails = intent?.openDetails ?: false,
                targetDayIndex = targetIndex,
                targetLabel = targetLabel
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun resolveTarget(hint: WeatherDayHint, weekday: Int, days: List<WeatherDay>): Pair<Int, String> {
        if (days.isEmpty()) return 0 to ""
        return when (hint) {
            WeatherDayHint.NONE, WeatherDayHint.TODAY -> 0 to ""
            WeatherDayHint.TOMORROW -> minOf(1, days.lastIndex) to "Tomorrow"
            WeatherDayHint.WEEKEND -> {
                val base = try { LocalDate.parse(days[0].date).dayOfWeek } catch (_: Exception) { null }
                if (base == DayOfWeek.SATURDAY || base == DayOfWeek.SUNDAY) 0 to "Weekend"
                else {
                    val idx = days.indexOfFirst { day ->
                        try { LocalDate.parse(day.date).dayOfWeek == DayOfWeek.SATURDAY } catch (_: Exception) { false }
                    }
                    (if (idx >= 0) idx else 0) to "Weekend"
                }
            }
            WeatherDayHint.WEEKDAY -> {
                val idx = days.indexOfFirst { day ->
                    try { LocalDate.parse(day.date).dayOfWeek.value == weekday } catch (_: Exception) { false }
                }
                if (weekday in 1..7) (if (idx >= 0) idx else 0) to dayNameFull(weekday) else 0 to ""
            }
        }
    }

    /** Re-applies a fresh question's focus/target to a cached report for the same city. */
    fun withIntent(report: WeatherReport, intent: WeatherIntent?): WeatherReport {
        if (intent == null || report.days.isEmpty()) return report
        val (idx, label) = resolveTarget(intent.dayHint, intent.weekday, report.days)
        return report.copy(
            initialTab = intent.focus,
            initialDetails = intent.openDetails,
            targetDayIndex = idx,
            targetLabel = label
        )
    }

    // ------------------------------------------------------------------ report <-> JSON

    fun reportToJson(r: WeatherReport): JSONObject {
        val o = JSONObject()
        try {
            o.put("v", 1)
            o.put("location", r.location)
            o.put("region", r.region)
            o.put("country", r.country)
            o.put("countryCode", r.countryCode)
            o.put("latitude", r.latitude)
            o.put("longitude", r.longitude)
            o.put("timezone", r.timezone)
            o.put("fetchedAt", r.fetchedAt)
            o.put("localTime", r.localTime)
            val n = JSONObject()
            n.put("tempC", r.now.tempC); n.put("feelsC", r.now.feelsC)
            n.put("humidity", r.now.humidity); n.put("isDay", r.now.isDay)
            n.put("code", r.now.code); n.put("icon", r.now.icon.name)
            n.put("windKmh", r.now.windKmh); n.put("windDir", r.now.windDir); n.put("uv", r.now.uv)
            o.put("now", n)
            val ha = JSONArray()
            for (h in r.hours) {
                val ho = JSONObject()
                ho.put("time", h.time); ho.put("hour", h.hour); ho.put("hourLabel", h.hourLabel)
                ho.put("tempC", h.tempC); ho.put("precipProb", h.precipProb); ho.put("precipMm", h.precipMm)
                ho.put("code", h.code); ho.put("icon", h.icon.name)
                ho.put("windKmh", h.windKmh); ho.put("windDir", h.windDir); ho.put("isDay", h.isDay)
                ho.put("humidity", h.humidity); ho.put("feelsC", h.feelsC); ho.put("uv", h.uv)
                ha.put(ho)
            }
            o.put("hours", ha)
            val da = JSONArray()
            for (d in r.days) {
                val dobj = JSONObject()
                dobj.put("date", d.date); dobj.put("label", d.label); dobj.put("code", d.code)
                dobj.put("icon", d.icon.name); dobj.put("maxC", d.maxC); dobj.put("minC", d.minC)
                dobj.put("precipProb", d.precipProb); dobj.put("sunrise", d.sunrise); dobj.put("sunset", d.sunset)
                dobj.put("uvMax", d.uvMax); dobj.put("windMaxKmh", d.windMaxKmh)
                da.put(dobj)
            }
            o.put("days", da)
            r.air?.let { a ->
                val ao = JSONObject()
                ao.put("usAqi", a.usAqi); ao.put("pm25", a.pm25); ao.put("pm10", a.pm10); ao.put("ozone", a.ozone)
                o.put("air", ao)
            }
            o.put("initialTab", r.initialTab.id)
            o.put("initialDetails", r.initialDetails)
            o.put("targetDayIndex", r.targetDayIndex)
            o.put("targetLabel", r.targetLabel)
        } catch (_: Exception) {}
        return o
    }

    fun reportFromJson(o: JSONObject?): WeatherReport? {
        if (o == null) return null
        return try {
            val no = o.optJSONObject("now") ?: return null
            val now = WeatherNow(
                tempC = no.optDouble("tempC", 0.0), feelsC = no.optDouble("feelsC", 0.0),
                humidity = no.optInt("humidity", 0), isDay = no.optBoolean("isDay", true),
                code = no.optInt("code", 0),
                icon = runCatching { WeatherIconKind.valueOf(no.optString("icon", "CLEAR_DAY")) }.getOrDefault(WeatherIconKind.CLEAR_DAY),
                windKmh = no.optDouble("windKmh", 0.0), windDir = no.optInt("windDir", 0), uv = no.optDouble("uv", 0.0)
            )
            val hours = ArrayList<WeatherHour>()
            o.optJSONArray("hours")?.let { ha ->
                for (i in 0 until ha.length()) {
                    val ho = ha.optJSONObject(i) ?: continue
                    hours.add(
                        WeatherHour(
                            time = ho.optString("time", ""), hour = ho.optInt("hour", 0),
                            hourLabel = ho.optString("hourLabel", ""), tempC = ho.optDouble("tempC", 0.0),
                            precipProb = ho.optInt("precipProb", 0), precipMm = ho.optDouble("precipMm", 0.0),
                            code = ho.optInt("code", 0),
                            icon = runCatching { WeatherIconKind.valueOf(ho.optString("icon", "CLEAR_DAY")) }.getOrDefault(WeatherIconKind.CLEAR_DAY),
                            windKmh = ho.optDouble("windKmh", 0.0), windDir = ho.optInt("windDir", 0),
                            isDay = ho.optBoolean("isDay", true), humidity = ho.optInt("humidity", 0),
                            feelsC = ho.optDouble("feelsC", 0.0), uv = ho.optDouble("uv", 0.0)
                        )
                    )
                }
            }
            val days = ArrayList<WeatherDay>()
            o.optJSONArray("days")?.let { da ->
                for (i in 0 until da.length()) {
                    val dobj = da.optJSONObject(i) ?: continue
                    days.add(
                        WeatherDay(
                            date = dobj.optString("date", ""), label = dobj.optString("label", ""),
                            code = dobj.optInt("code", 0),
                            icon = runCatching { WeatherIconKind.valueOf(dobj.optString("icon", "CLEAR_DAY")) }.getOrDefault(WeatherIconKind.CLEAR_DAY),
                            maxC = dobj.optDouble("maxC", 0.0), minC = dobj.optDouble("minC", 0.0),
                            precipProb = dobj.optInt("precipProb", 0), sunrise = dobj.optString("sunrise", ""),
                            sunset = dobj.optString("sunset", ""), uvMax = dobj.optDouble("uvMax", 0.0),
                            windMaxKmh = dobj.optDouble("windMaxKmh", 0.0)
                        )
                    )
                }
            }
            if (days.isEmpty()) return null
            val air = o.optJSONObject("air")?.let { ao ->
                WeatherAirQuality(
                    usAqi = ao.optInt("usAqi", 0), pm25 = ao.optDouble("pm25", 0.0),
                    pm10 = ao.optDouble("pm10", 0.0), ozone = ao.optDouble("ozone", 0.0)
                )
            }
            WeatherReport(
                location = o.optString("location", ""), region = o.optString("region", ""),
                country = o.optString("country", ""), countryCode = o.optString("countryCode", ""),
                latitude = o.optDouble("latitude", 0.0), longitude = o.optDouble("longitude", 0.0),
                timezone = o.optString("timezone", ""), fetchedAt = o.optLong("fetchedAt", 0L),
                localTime = o.optString("localTime", ""), now = now, hours = hours, days = days, air = air,
                initialTab = WeatherTab.fromId(o.optString("initialTab", "temperature")),
                initialDetails = o.optBoolean("initialDetails", false),
                targetDayIndex = o.optInt("targetDayIndex", 0).coerceIn(0, days.size - 1),
                targetLabel = o.optString("targetLabel", "")
            )
        } catch (_: Exception) {
            null
        }
    }

    // ------------------------------------------------------------------ grounding & replies

    private fun clock12FromIso(iso: String): String = clockLabel(iso)

    /**
     * The exact verified live numbers fed to Solar so its short natural reply matches the
     * card identically and never invents a temperature or forecast.
     */
    fun toGroundingBlock(report: WeatherReport, intent: WeatherIntent?, unit: TempUnit = TempUnit.C): String {
        val sb = StringBuilder()
        sb.append("[Live weather — verified ${DATA_SOURCE} data, fetched just now]\n")
        sb.append("Use ONLY these numbers. The interactive Weather Card shown above your reply displays the same figures in ${tempSuffix(unit)}; ")
        sb.append("do not repeat the whole list and do not invent numbers. Answer in 1-2 short, natural sentences that directly answer the question.\n")
        val region = if (report.region.isNotBlank() && report.region != report.location) ", ${report.region}" else ""
        val country = if (report.country.isNotBlank()) ", ${report.country}" else ""
        sb.append("Location: ${report.location}$region$country · local time ${report.localTime.replace('T', ' ')} (${report.timezone})\n")
        val feels = report.now.feelsC
        sb.append("Now: ${tempWithUnit(report.now.tempC, unit)}")
        if (abs(roundTemp(feels, unit) - roundTemp(report.now.tempC, unit)) >= 1) sb.append(" (feels like ${tempShort(feels, unit)})")
        sb.append(" · ${conditionLabel(report.now.code)} · ${if (report.now.isDay) "day" else "night"}")
        sb.append(" · humidity ${report.now.humidity}%")
        sb.append(" · wind ${formatWind(report.now.windKmh, unit)} from ${compass(report.now.windDir)} (${report.now.windDir}°)")
        sb.append(" · UV ${String.format(Locale.US, "%.1f", report.now.uv)}\n")
        val today = report.days.firstOrNull()
        if (today != null) {
            sb.append("Today: High ${tempShort(today.maxC, unit)} / Low ${tempShort(today.minC, unit)} · precipitation chance ${today.precipProb}%")
            if (today.sunrise.isNotBlank()) sb.append(" · sunrise ${clock12FromIso(today.sunrise)}")
            if (today.sunset.isNotBlank()) sb.append(" · sunset ${clock12FromIso(today.sunset)}")
            sb.append(" · UV max ${String.format(Locale.US, "%.1f", today.uvMax)} · max wind ${formatWind(today.windMaxKmh, unit)}\n")
        }
        val target = report.targetDay
        if (report.targetDayIndex > 0 && target != null) {
            sb.append("Target day${if (report.targetLabel.isNotBlank()) " (${report.targetLabel})" else ""}: ${conditionLabel(target.code)} · High ${tempShort(target.maxC, unit)} / Low ${tempShort(target.minC, unit)} · precipitation chance ${target.precipProb}% · max wind ${formatWind(target.windMaxKmh, unit)}\n")
        }
        if (report.hours.isNotEmpty()) {
            val first = report.hours.take(12).joinToString(" · ") { h ->
                val p = if (h.precipProb > 0) " ${h.precipProb}%" else ""
                "${h.hourLabel} ${tempShort(h.tempC, unit)}$p"
            }
            sb.append("Hourly (next 12h): $first\n")
        }
        if (report.days.isNotEmpty()) {
            val week = report.days.joinToString(" · ") { d ->
                "${d.label} ${tempShort(d.maxC, unit)}/${tempShort(d.minC, unit)} ${d.precipProb}% ${conditionLabel(d.code)}"
            }
            sb.append("7-day forecast: $week\n")
        }
        report.air?.let { a ->
            sb.append("Air quality: US AQI ${a.usAqi} (${a.level}) · PM2.5 ${String.format(Locale.US, "%.1f", a.pm25)} · PM10 ${String.format(Locale.US, "%.1f", a.pm10)}\n")
        }
        val focusLine = when {
            intent?.openDetails == true -> "The question is about air quality — mention the AQI reading and what it means for going outside."
            (intent?.focus ?: WeatherTab.TEMPERATURE) == WeatherTab.PRECIPITATION ->
                "The question is about rain/snow/precipitation — answer plainly whether precipitation is likely and, when it matters, the timing from the hourly data."
            (intent?.focus ?: WeatherTab.TEMPERATURE) == WeatherTab.WIND ->
                "The question is about wind — give the wind speed (${windUnitLabel(unit)}) and direction plainly."
            else -> "The question is about temperature/conditions — give the key temperature plainly."
        }
        sb.append("Question focus: $focusLine")
        return sb.toString()
    }

    private fun precipPhrase(prob: Int, whenLabel: String): String = when {
        prob >= 70 -> "There's a ${prob}% chance of precipitation ${whenLabel}."
        prob >= 30 -> "There's a ${prob}% chance of precipitation ${whenLabel}, so keep it in mind."
        prob > 0 -> "Precipitation chance is only ${prob}% ${whenLabel}."
        else -> "No precipitation is expected ${whenLabel}."
    }

    private fun sentenceCase(s: String): String =
        if (s.isEmpty()) s else s.substring(0, 1).uppercase(Locale.US) + s.substring(1)

    /** A local, natural fallback answer derived only from verified numbers. */
    fun summaryReply(report: WeatherReport, intent: WeatherIntent?, unit: TempUnit): String {
        val place = report.location
        val focus = intent?.focus ?: report.initialTab
        val target = report.targetDay
        if (report.targetDayIndex > 0 && target != null) {
            val whenLabel = report.targetLabel.ifBlank { "then" }.lowercase(Locale.US)
            val cond = conditionLabel(target.code).lowercase(Locale.US)
            val windPart = if (focus == WeatherTab.WIND) " Wind up to ${formatWind(target.windMaxKmh, unit)} from ${compass(report.hours.firstOrNull()?.windDir ?: report.now.windDir)}." else ""
            return "$place ${whenLabel}: $cond, high ${tempShort(target.maxC, unit)} and low ${tempShort(target.minC, unit)}. ${precipPhrase(target.precipProb, whenLabel)}$windPart"
        }
        val sb = StringBuilder()
        val nowCond = conditionLabel(report.now.code).lowercase(Locale.US)
        sb.append("It's $nowCond in $place right now at ${tempWithUnit(report.now.tempC, unit)}")
        if (abs(roundTemp(report.now.feelsC, unit) - roundTemp(report.now.tempC, unit)) >= 2) sb.append(", feeling like ${tempShort(report.now.feelsC, unit)}")
        sb.append(".")
        if (target != null) sb.append(" Today: high ${tempShort(target.maxC, unit)}, low ${tempShort(target.minC, unit)}. ${precipPhrase(target.precipProb, "today")}")
        if (focus == WeatherTab.WIND) sb.append(" Wind is ${formatWind(report.now.windKmh, unit)} from the ${compass(report.now.windDir)}.")
        if (intent?.openDetails == true) report.air?.let { sb.append(" Air quality is US AQI ${it.usAqi} (${it.level}).") }
        return sentenceCase(sb.toString())
    }

    fun failureReply(failure: WeatherFailure): String = when (failure) {
        WeatherFailure.NOT_FOUND -> NOT_FOUND_REPLY
        WeatherFailure.NETWORK -> NETWORK_REPLY
    }

    // ------------------------------------------------------------------ intent parser

    /**
     * Natural-language weather intent detector for English and Persian.
     * Returns null for ordinary chat (including idioms such as "weather the storm" and
     * "under the weather").
     */
    object WeatherIntentParser {

        private const val CITY_PAT = "([A-Za-z][A-Za-z'\\-\\.]*(?:\\s+[A-Za-z][A-Za-z'\\-\\.]*){0,3})"
        private const val KEY = "(?:weather|forecast|temperature|temperatures|temp|humidity|precipitation|raining|rain|rains|snowing|snow|windy|wind|winds|showers|drizzle|air quality|aqi|uv index|umbrella|sunny|cloudy|foggy|storm)"
        private const val PREP = "(?:in|for|at|of|near|around)"

        private val EN_WORDS = Regex(
            "\\b(weather|forecast|forecasts|temperature|temperatures|temp|humidity|precipitation|rain|rains|raining|rainy|rainfall|drizzle|drizzling|shower|showers|snow|snows|snowing|snowy|snowfall|sleet|hail|wind|winds|windy|breeze|breezy|gust|gusts|uv|ultraviolet|aqi|umbrella|sunny|cloudy|overcast|fog|foggy|storm|storms|thunderstorm|thunder|freezing|chilly|humid|air quality|pollution|smog)\\b",
            RegexOption.IGNORE_CASE
        )

        private val EN_PHRASES = listOf(
            Regex("\\bhow (?:hot|cold|warm|chilly|cool) (?:is it|does it feel|will it be)\\b", RegexOption.IGNORE_CASE),
            Regex("\\bis it (?:going to |gonna )?(?:rain|snow|be hot|be cold|be warm|be sunny|be windy|be cloudy|be foggy|be humid)\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(?:will|would) it (?:rain|snow|be hot|be cold|be warm|be sunny|be windy|be freezing)\\b", RegexOption.IGNORE_CASE),
            Regex("\\bdo i need (?:an? )?(?:umbrella|jacket|coat|sweater|hat|sunscreen)\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(?:chance|probability|risk) of (?:rain|snow|precipitation)\\b", RegexOption.IGNORE_CASE),
            Regex("\\bwhat(?:'s| is| does) it like outside\\b|\\bhow (?:is it|does it feel) outside\\b", RegexOption.IGNORE_CASE),
            Regex("\\bis it (?:cold|hot|warm|raining|snowing|windy|sunny) outside\\b", RegexOption.IGNORE_CASE),
            Regex("\\bwhat(?:'s| is) the weather\\b", RegexOption.IGNORE_CASE),
            Regex("\\bhow (?:windy|humid|sunny|rainy) is it\\b", RegexOption.IGNORE_CASE)
        )

        private val EN_REJECT = listOf(
            Regex("\\bunder the weather\\b", RegexOption.IGNORE_CASE),
            Regex("\\bweather(?:s|ed|ing)?\\s+(?:the|this|that|a|an|these|those|any|every|each|all|some|such)\\s+(?:storm|worst|night|crisis|recession|downturn|winter|difficult|hard|tough|change|challenge|struggle|trouble|out|through)\\b", RegexOption.IGNORE_CASE),
            Regex("\\bweather(?:proof|proofed|proofing|proofs)\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(?:room|body|water|oven|cpu|gpu|engine|oil|soil|core|surface) temperature\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(?:oven|bake|baking|preheat|cook|cooking|recipe|fever|thermostat|battery|batteries|fridge|freezer|meat|chicken)\\b", RegexOption.IGNORE_CASE),
            Regex("\\bwind (?:down|up|through)\\b|\\bwinded\\b|\\bwinding\\b", RegexOption.IGNORE_CASE),
            Regex("\\brain check\\b", RegexOption.IGNORE_CASE)
        )

        private val EN_PRECIP = Regex(
            "\\b(rain|rains|raining|rainy|rainfall|precip|precipitation|umbrella|shower|showers|drizzle|drizzling|snow|snows|snowing|snowy|snowfall|sleet|hail|wet|thunderstorm|thunder)\\b",
            RegexOption.IGNORE_CASE
        )
        private val EN_WIND = Regex("\\b(wind|winds|windy|breeze|breezy|gust|gusts|wind chill)\\b", RegexOption.IGNORE_CASE)
        private val EN_AIR = Regex("\\b(aqi|air quality|air-quality|pollution|smog|pm2\\.?5|pm10|ozone)\\b", RegexOption.IGNORE_CASE)

        private val EN_CITY_RULES = listOf(
            Regex("(?i)\\b$KEY\\b[^.!?]{0,30}?\\b$PREP\\s+$CITY_PAT"),
            Regex("(?i)\\b$PREP\\s+$CITY_PAT\\s+(?:weather|forecast|temperature)\\b"),
            Regex("(?i)^\\s*(?:what(?:'s| is)\\s+)?(?:the\\s+)?$CITY_PAT\\s+(?:weather|forecast|temperature)\\b"),
            Regex("(?i)\\b(?:weather|forecast)\\s+(?!(?:like|in|for|at|of|today|tonight|tomorrow|now|right|this|next|is|was|will|report|update|condition)\\b)$CITY_PAT"),
            Regex("(?i)\\b(?:hot|cold|warm|chilly|freezing|raining|snowing|windy|sunny|humid)\\b[^.!?]{0,30}?\\b$PREP\\s+$CITY_PAT")
        )

        private val EN_STOP = setOf(
            "the", "a", "an", "and", "or", "of", "to", "in", "on", "at", "for", "from", "by", "with",
            "is", "are", "was", "were", "be", "being", "been", "will", "would", "should", "do", "does", "did",
            "can", "could", "has", "have", "had", "it", "its", "it's", "this", "that", "these", "those",
            "my", "your", "our", "their", "his", "her", "me", "us", "we", "you", "i", "he", "she", "they", "them",
            "there", "here", "what", "whats", "what's", "how", "how's", "when", "where", "why", "which",
            "please", "thanks", "thank", "today", "tonight", "tomorrow", "tmrw", "tomorow", "now", "currently",
            "right", "later", "soon", "weekend", "week", "next", "morning", "afternoon", "evening", "night",
            "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday",
            "mon", "tue", "tues", "wed", "weds", "thu", "thur", "thurs", "fri", "sat", "sun",
            "outside", "around", "nearby", "near", "like", "weather", "forecast", "temperature", "temp",
            "rain", "raining", "rainy", "snow", "snowing", "snowy", "wind", "windy", "hot", "cold", "warm",
            "cool", "chilly", "humidity", "humid", "uv", "aqi", "air", "quality", "precipitation", "degrees",
            "degree", "umbrella", "jacket", "coat", "sweater", "conditions", "condition", "report", "update",
            "info", "information", "news", "look", "check", "tell", "give", "want", "need", "know", "about",
            "today's", "tonight's", "tomorrow's", "day", "days", "pm", "am", "noon", "midnight", "be", "feel",
            "feels", "like", "whats", "s", "t", "d", "m", "ll", "re", "ve"
        )

        private val EN_ALIASES = mapOf(
            "nyc" to "New York", "n.y.c." to "New York", "new york city" to "New York",
            "big apple" to "New York", "la" to "Los Angeles", "l.a." to "Los Angeles",
            "sf" to "San Francisco", "s.f." to "San Francisco", "sfo" to "San Francisco",
            "frisco" to "San Francisco", "dc" to "Washington", "d.c." to "Washington",
            "washington dc" to "Washington", "washington d.c." to "Washington",
            "vegas" to "Las Vegas", "philly" to "Philadelphia", "nola" to "New Orleans"
        )

        // ---- Persian ----
        private const val FA_WORD = "[\u0600-\u06FF]"

        private val FA_WEATHER_TOKENS = setOf(
            "هوا", "هوای", "دما", "دمای", "بارون", "باران", "بارونی", "بارانی", "بارش", "برف", "برفی",
            "رگبار", "رطوبت", "چتر", "طوفان", "آفتاب", "باد", "بادی"
        )
        private val FA_PRECIP = setOf(
            "بارون", "باران", "بارونی", "بارانی", "بارش", "برف", "برفی", "رگبار", "چتر", "نم", "باریدن"
        )
        private val FA_WIND = setOf("باد", "بادی", "طوفان", "بوران", "طوفانی")
        private val FA_AIR_TOKENS = setOf("آلودگی", "شاخص", "کیفیت", "دود", "مه")
        private val FA_STOP = setOf(
            "امروز", "فردا", "پس", "امشب", "الان", "حالا", "هم", "اکنون", "الآن", "این", "اینکه", "که",
            "چطوره", "چطور", "چگونه", "چیه", "چی", "هست", "است", "نیست", "خوب", "خوبه", "بده", "بد",
            "سرد", "گرم", "خنک", "خیس", "میاد", "میآید", "میباره", "میبارد", "بباره", "ببارد", "داره",
            "دارد", "شده", "میشه", "میشود", "آسمان", "وضع", "وضعیت", "در", "توی", "تو", "از", "به",
            "برای", "با", "را", "و", "یا", "اگر", "اگه", "هفته", "آخر", "صبح", "ظهر", "عصر", "شب",
            "بعدازظهر", "بعد", "یک", "دو", "سه", "چهار", "پنج", "جمعه", "شنبه", "یکشنبه", "دوشنبه",
            "سهشنبه", "چهارشنبه", "پنجشنبه", "تا", "بگید", "بگو", "لطفا", "لطفاً", "چه", "چند", "درجه",
            "چقدر", "سرعت", "جهت", "وضعیت"
        )

        private val FA_CITY_MAP = mapOf(
            "تهران" to "Tehran", "مشهد" to "Mashhad", "اصفهان" to "Isfahan", "کرج" to "Karaj",
            "شیراز" to "Shiraz", "تبریز" to "Tabriz", "قم" to "Qom", "اهواز" to "Ahvaz",
            "کرمانشاه" to "Kermanshah", "ارومیه" to "Urmia", "رشت" to "Rasht", "زاهدان" to "Zahedan",
            "همدان" to "Hamadan", "کرمان" to "Kerman", "یزد" to "Yazd", "اردبیل" to "Ardabil",
            "بندرعباس" to "Bandar Abbas", "اراک" to "Arak", "زنجان" to "Zanjan", "سنندج" to "Sanandaj",
            "قزوین" to "Qazvin", "خرم آباد" to "Khorramabad", "گرگان" to "Gorgan", "ساری" to "Sari",
            "بوشهر" to "Bushehr", "بیرجند" to "Birjand", "ایلام" to "Ilam", "شهرکرد" to "Shahrekord",
            "یاسوج" to "Yasuj", "سمنان" to "Semnan", "بجنورد" to "Bojnurd", "آبادان" to "Abadan",
            "خرمشهر" to "Khorramshahr", "کیش" to "Kish", "قشم" to "Qeshm", "دماوند" to "Damavand",
            "لندن" to "London", "پاریس" to "Paris", "نیویورک" to "New York", "توکیو" to "Tokyo",
            "دبی" to "Dubai", "دوبی" to "Dubai", "استانبول" to "Istanbul", "برلین" to "Berlin",
            "مسکو" to "Moscow", "رم" to "Rome", "مادرید" to "Madrid", "تورنتو" to "Toronto",
            "لس آنجلس" to "Los Angeles", "واشنگتن" to "Washington", "سیدنی" to "Sydney",
            "پکن" to "Beijing", "شانگهای" to "Shanghai", "دهلی" to "Delhi", "بمبئی" to "Mumbai",
            "قاهره" to "Cairo", "ریاض" to "Riyadh", "دوحه" to "Doha", "کویت" to "Kuwait City",
            "باکو" to "Baku", "ایروان" to "Yerevan", "تفلیس" to "Tbilisi", "وان" to "Van",
            "آنکارا" to "Ankara", "ازمیر" to "Izmir", "هامبورگ" to "Hamburg", "مونیخ" to "Munich",
            "وین" to "Vienna", "ژنو" to "Geneva", "آمستردام" to "Amsterdam", "بروکسل" to "Brussels",
            "استکهلم" to "Stockholm", "اسلو" to "Oslo", "کپنهاگ" to "Copenhagen", "هلسینکی" to "Helsinki",
            "ورشو" to "Warsaw", "پراگ" to "Prague", "بوداپست" to "Budapest", "آتن" to "Athens",
            "لیسبون" to "Lisbon", "فرانکفورت" to "Frankfurt", "زوریخ" to "Zurich", "ژنو" to "Geneva",
            "تورنتو" to "Toronto", "ونکوور" to "Vancouver", "مونترال" to "Montreal", "شیکاگو" to "Chicago",
            "هیوستون" to "Houston", "میامی" to "Miami", "بوستون" to "Boston", "سیاتل" to "Seattle",
            "سانفرانسیسکو" to "San Francisco", "فلوریدا" to "Florida", "تگزاس" to "Texas"
        )

        private val FA_DAY_TOKENS = mapOf(
            "شنبه" to 6, "یکشنبه" to 7, "دوشنبه" to 1, "سهشنبه" to 2, "چهارشنبه" to 3,
            "پنجشنبه" to 4, "جمعه" to 5
        )

        private fun normalizeFa(s: String): String = s
            .replace('\u200C', ' ')
            .replace('ي', 'ی')
            .replace('ك', 'ک')
            .replace('ة', 'ه')
            .replace(Regex("[\\u064B-\\u065F\\u0670\\u200E\\u200F]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()

        private fun faTokens(norm: String): List<String> =
            norm.split(Regex("[\\s،,؛;:!?؟\\.\\(\\)\\[\\]«»\"'…\\-–—]+")).filter { it.isNotBlank() }

        private fun faDetect(norm: String): Boolean {
            if (norm.isBlank()) return false
            if (Regex("آب\\s*و?\\s*هوا").containsMatchIn(norm)) return true
            val toks = faTokens(norm)
            if (toks.any { it in FA_WEATHER_TOKENS }) return true
            // "کیفیت هوا" / "شاخص هوا"
            if (toks.contains("هوا") && toks.any { it == "کیفیت" || it == "شاخص" || it == "آلودگی" }) return true
            // "دمای Tehran" etc. are covered by token dما above
            return false
        }

        private fun faCityFromTokens(toks: List<String>): String? {
            val n = toks.size
            fun isCityWord(w: String): Boolean = Regex("^[A-Za-z\u0600-\u06FF][A-Za-z\u0600-\u06FF'\\-]*$").matches(w)
            fun collect(from: Int): List<String> {
                val out = ArrayList<String>()
                var i = from
                while (i < n && out.size < 3) {
                    val w = toks[i]
                    if (w.lowercase(Locale.US) in FA_STOP || w in FA_STOP || !isCityWord(w)) break
                    out.add(w); i++
                }
                return out
            }
            fun resolve(words: List<String>): String? {
                if (words.isEmpty()) return null
                for (len in words.size downTo 1) {
                    val phrase = words.take(len).joinToString(" ")
                    if (phrase in FA_CITY_MAP) return FA_CITY_MAP[phrase]
                }
                // Unmapped Persian (or Latin) name: hand it to geocoding as-is.
                return words.joinToString(" ")
            }
            // 1) right after a weather keyword token ("هوای تهران", "دمای مشهد", "باران شیراز")
            for (i in 0 until n) {
                val t = toks[i]
                if (t in FA_WEATHER_TOKENS || t == "آب" || t == "هوای") {
                    var j = i + 1
                    if (t == "آب") {
                        if (j < n && toks[j] == "و") j++
                        if (j < n && (toks[j] == "هوا" || toks[j] == "هوای")) j++ else continue
                    }
                    val words = collect(j)
                    resolve(words)?.let { if (it.isNotBlank()) return it }
                }
            }
            // 2) after در / توی / تو ("هوا در تهران چطوره", "آب و هوا توی شیراز")
            for (i in 0 until n - 1) {
                if (toks[i] == "در" || toks[i] == "توی" || toks[i] == "تو") {
                    val words = collect(i + 1)
                    resolve(words)?.let { if (it.isNotBlank()) return it }
                }
            }
            return null
        }

        private fun parsePersian(raw: String, norm: String): WeatherIntent? {
            val toks = faTokens(norm)
            val joined = " " + toks.joinToString(" ") + " "
            val umbrella = toks.contains("چتر")
            val focus: WeatherTab = when {
                toks.any { it in FA_PRECIP } || umbrella -> WeatherTab.PRECIPITATION
                toks.any { it in FA_WIND } -> WeatherTab.WIND
                else -> WeatherTab.TEMPERATURE
            }
            val air = toks.any { it == "آلودگی" || it == "aqi" || it == "pm2.5" || it == "شاخص" } ||
                (toks.contains("کیفیت") && toks.contains("هوا"))
            val openDetails = air && focus == WeatherTab.TEMPERATURE
            var hint = WeatherDayHint.NONE
            var weekday = 0
            when {
                joined.contains(" فردا ") -> hint = WeatherDayHint.TOMORROW
                joined.contains(" آخر هفته ") || joined.contains(" آخرهفته ") || joined.contains(" آخر هفته ") -> hint = WeatherDayHint.WEEKEND
                toks.any { it in FA_DAY_TOKENS } -> {
                    hint = WeatherDayHint.WEEKDAY
                    weekday = FA_DAY_TOKENS[toks.first { it in FA_DAY_TOKENS }] ?: 0
                }
                joined.contains(" امروز ") || joined.contains(" امشب ") || joined.contains(" الان ") ||
                    joined.contains(" حالا ") || joined.contains(" اکنون ") || joined.contains(" الآن ") -> hint = WeatherDayHint.TODAY
            }
            val city = faCityFromTokens(toks)
            return WeatherIntent(
                raw = raw, city = city, dayHint = hint, weekday = weekday, focus = focus,
                openDetails = openDetails, persian = true, asksUmbrella = umbrella
            )
        }

        private fun cleanCity(candidate: String): String? {
            val words = candidate.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
            val out = ArrayList<String>()
            for (w in words) {
                val core = w.trim('.', ',', '?', '!', ';', ':')
                if (core.isEmpty()) continue
                if (core.lowercase(Locale.US) in EN_STOP) break
                if (!Regex("^[A-Za-z][A-Za-z'\\-\\.]*$").matches(core)) break
                out.add(core)
            }
            if (out.isEmpty()) return null
            var city = out.joinToString(" ")
            if (city.length < 2 || city.length > 48) return null
            val lower = city.lowercase(Locale.US)
            if (lower in EN_ALIASES) return EN_ALIASES[lower]
            val allLower = city.none { it.isUpperCase() }
            if (allLower) {
                city = city.split(" ").joinToString(" ") { w ->
                    if (w.isEmpty()) w else w.substring(0, 1).uppercase(Locale.US) + w.substring(1)
                }
            }
            if (city.lowercase(Locale.US) in EN_ALIASES) return EN_ALIASES[city.lowercase(Locale.US)]
            return city
        }

        private fun extractEnglishCity(text: String): String? {
            // Work on a punctuation-normalized copy that keeps original letter casing.
            val t = text.replace(Regex("[\u2019\u2018]"), "'").replace(Regex("\\s+"), " ").trim()
            for (rule in EN_CITY_RULES) {
                val m = rule.find(t) ?: continue
                val cand = m.groupValues.getOrNull(1).orEmpty()
                cleanCity(cand)?.let { return it }
            }
            return null
        }

        private fun parseEnglish(raw: String): WeatherIntent? {
            val lower = raw.lowercase(Locale.US)
            if (EN_REJECT.any { it.containsMatchIn(raw) }) return null
            val byWord = EN_WORDS.containsMatchIn(raw)
            val byPhrase = EN_PHRASES.any { it.containsMatchIn(raw) }
            if (!byWord && !byPhrase) return null
            val umbrella = Regex("\\b(umbrella|jacket|coat)\\b", RegexOption.IGNORE_CASE).containsMatchIn(raw)
            val air = EN_AIR.containsMatchIn(raw)
            val focus: WeatherTab = when {
                EN_PRECIP.containsMatchIn(raw) -> WeatherTab.PRECIPITATION
                EN_WIND.containsMatchIn(raw) -> WeatherTab.WIND
                else -> WeatherTab.TEMPERATURE
            }
            val openDetails = air && focus == WeatherTab.TEMPERATURE
            var hint = WeatherDayHint.NONE
            var weekday = 0
            val fullDay = Regex("\\b(monday|tuesday|wednesday|thursday|friday|saturday|sunday)\\b", RegexOption.IGNORE_CASE).find(raw)
            val shortDay = Regex("\\b(?:on|next|this)\\s+(mon|tue|tues|wed|weds|thu|thur|thurs|fri|sat|sun)\\b", RegexOption.IGNORE_CASE).find(raw)
            when {
                Regex("\\b(tomorrow|tmrw|tomorow)\\b", RegexOption.IGNORE_CASE).containsMatchIn(raw) -> hint = WeatherDayHint.TOMORROW
                Regex("\\bweekend\\b", RegexOption.IGNORE_CASE).containsMatchIn(raw) -> hint = WeatherDayHint.WEEKEND
                fullDay != null -> { hint = WeatherDayHint.WEEKDAY; weekday = weekdayNumber(fullDay.groupValues[1]) }
                shortDay != null -> { hint = WeatherDayHint.WEEKDAY; weekday = weekdayNumber(shortDay.groupValues[1]) }
                Regex("\\b(today|tonight|now|currently|right now|this morning|this afternoon|this evening)\\b", RegexOption.IGNORE_CASE).containsMatchIn(raw) -> hint = WeatherDayHint.TODAY
            }
            return WeatherIntent(
                raw = raw, city = extractEnglishCity(raw), dayHint = hint, weekday = weekday,
                focus = focus, openDetails = openDetails, persian = false, asksUmbrella = umbrella
            )
        }

        /** Main entry: returns a parsed weather question or null when this is ordinary chat. */
        fun parse(text: String): WeatherIntent? {
            val raw = text.trim()
            if (raw.isEmpty() || raw.length > 400) return null
            val norm = normalizeFa(raw)
            val fa = faDetect(norm)
            if (fa) return parsePersian(raw, norm)
            return parseEnglish(raw)
        }
    }
}

/** Brief-named top-level aliases for the weather core types. */
typealias WeatherIntent = WeatherEngine.WeatherIntent
typealias WeatherPlace = WeatherEngine.WeatherPlace

/** Top-level entry point: [WeatherEngine.WeatherIntentParser] under its brief name. */
object WeatherIntentParser {
    fun parse(text: String): WeatherEngine.WeatherIntent? = WeatherEngine.WeatherIntentParser.parse(text)
}
