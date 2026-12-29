package app.solar.tv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

data class HourPoint(val time: String, val tempC: Float, val code: Int)

data class DayPoint(val date: String, val code: Int, val hiC: Float, val loC: Float, val precipProb: Int)

data class WeatherSnapshot(
    val place: String,
    val tempC: Float,
    val feelsC: Float,
    val humidity: Int,
    val windKmh: Float,
    val code: Int,
    val isDay: Boolean,
    val hiC: Float,
    val loC: Float,
    val hours: List<HourPoint>,
    val days: List<DayPoint>,
    val usAqi: Int?,
    val aqiCategory: String?,
    val localTime: String
)

data class GeoPlace(val name: String, val admin: String, val country: String, val lat: Double, val lon: Double)

/**
 * Live weather — forecast + air quality. NO provider/source labels ever reach the UI;
 * the weather screen only shows "Live · updated …".
 */
object SolarWeather {

    const val HOURS_LIMIT = 12
    const val DAYS_LIMIT = 7

    fun geoUrl(query: String): String =
        "https://geocoding-api.open-meteo.com/v1/search?name=" + URLEncoder.encode(query, "UTF-8") + "&count=1&language=en&format=json"

    fun forecastUrl(lat: Double, lon: Double): String = String.format(
        Locale.US,
        "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f" +
            "&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,precipitation,weather_code,wind_speed_10m" +
            "&hourly=temperature_2m,precipitation_probability,weather_code,wind_speed_10m,is_day" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,uv_index_max,precipitation_probability_max" +
            "&timezone=auto&forecast_days=8&wind_speed_unit=kmh",
        lat, lon
    )

    fun airUrl(lat: Double, lon: Double): String = String.format(
        Locale.US,
        "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=%.4f&longitude=%.4f&current=us_aqi,pm2_5,pm10,european_aqi&timezone=auto",
        lat, lon
    )

    fun parseForecast(json: String, place: String = ""): WeatherSnapshot? {
        return try {
            val j = JSONObject(json)
            val cur = j.optJSONObject("current") ?: return null
            if (!cur.has("temperature_2m")) return null
            val hourly = j.optJSONObject("hourly")
            val daily = j.optJSONObject("daily")
            val localTime = cur.optString("time", "")
            val tempC = cur.optDouble("temperature_2m", 0.0).toFloat()
            val feelsC = cur.optDouble("apparent_temperature", tempC.toDouble()).toFloat()
            val humidity = cur.optDouble("relative_humidity_2m", 0.0).roundToInt()
            val windKmh = cur.optDouble("wind_speed_10m", 0.0).toFloat()
            val code = cur.optDouble("weather_code", 0.0).roundToInt()
            val isDay = cur.optDouble("is_day", 1.0) > 0.5

            val hours = ArrayList<HourPoint>()
            if (hourly != null) {
                val times = hourly.optJSONArray("time")
                val temps = hourly.optJSONArray("temperature_2m")
                val codes = hourly.optJSONArray("weather_code")
                if (times != null && temps != null) {
                    val nowHour = localTime.take(13)
                    var start = 0
                    for (i in 0 until times.length()) {
                        if (times.optString(i).take(13) >= nowHour) { start = i; break }
                    }
                    var k = start
                    while (k < times.length() && hours.size < HOURS_LIMIT) {
                        hours.add(
                            HourPoint(
                                time = times.optString(k),
                                tempC = temps.optDouble(k, 0.0).toFloat(),
                                code = if (codes != null) codes.optDouble(k, 0.0).roundToInt() else 0
                            )
                        )
                        k++
                    }
                }
            }

            var hi = tempC
            var lo = tempC
            val days = ArrayList<DayPoint>()
            if (daily != null) {
                val maxArr = daily.optJSONArray("temperature_2m_max")
                val minArr = daily.optJSONArray("temperature_2m_min")
                val dayCodes = daily.optJSONArray("weather_code")
                val dayDates = daily.optJSONArray("time")
                val precip = daily.optJSONArray("precipitation_probability_max")
                if (maxArr != null && maxArr.length() > 0) hi = maxArr.optDouble(0, tempC.toDouble()).toFloat()
                if (minArr != null && minArr.length() > 0) lo = minArr.optDouble(0, tempC.toDouble()).toFloat()
                if (dayDates != null && maxArr != null && minArr != null) {
                    val count = minOf(dayDates.length(), maxArr.length(), minArr.length(), DAYS_LIMIT)
                    for (d in 0 until count) {
                        days.add(
                            DayPoint(
                                date = dayDates.optString(d),
                                code = if (dayCodes != null) dayCodes.optDouble(d, 0.0).roundToInt() else 0,
                                hiC = maxArr.optDouble(d, tempC.toDouble()).toFloat(),
                                loC = minArr.optDouble(d, tempC.toDouble()).toFloat(),
                                precipProb = if (precip != null) precip.optDouble(d, 0.0).roundToInt() else 0
                            )
                        )
                    }
                }
            }

            WeatherSnapshot(
                place = place,
                tempC = tempC,
                feelsC = feelsC,
                humidity = humidity,
                windKmh = windKmh,
                code = code,
                isDay = isDay,
                hiC = hi,
                loC = lo,
                hours = hours,
                days = days,
                usAqi = null,
                aqiCategory = null,
                localTime = localTime
            )
        } catch (_: Exception) {
            null
        }
    }

    fun aqiCategory(aqi: Int): String = when {
        aqi <= 50 -> "Good"
        aqi <= 100 -> "Moderate"
        aqi <= 150 -> "Sensitive groups"
        aqi <= 200 -> "Unhealthy"
        aqi <= 300 -> "Very unhealthy"
        else -> "Hazardous"
    }

    fun parseAir(json: String): Pair<Int, String>? {
        return try {
            val cur = JSONObject(json).optJSONObject("current") ?: return null
            if (!cur.has("us_aqi") || cur.isNull("us_aqi")) return null
            val aqi = cur.optDouble("us_aqi", 0.0).roundToInt()
            aqi to aqiCategory(aqi)
        } catch (_: Exception) {
            null
        }
    }

    fun weatherLabel(code: Int, isDay: Boolean): String = when (code) {
        0 -> if (isDay) "Clear sky" else "Clear night"
        1 -> if (isDay) "Mainly clear" else "Mainly clear night"
        2 -> "Partly cloudy"
        3 -> "Overcast"
        45, 48 -> "Fog"
        51, 53, 55 -> "Drizzle"
        56, 57 -> "Freezing drizzle"
        61, 63, 65 -> "Rain"
        66, 67 -> "Freezing rain"
        71, 73, 75 -> "Snow"
        77 -> "Snow grains"
        80, 81, 82 -> "Rain showers"
        85, 86 -> "Snow showers"
        95 -> "Thunderstorm"
        96, 99 -> "Thunderstorm with hail"
        else -> "Weather"
    }

    /** "2026-12-29T15:00" → "3 PM"; "00:00" → "12 AM". */
    fun hourLabel(iso: String): String {
        val m = Regex("T(\\d{2}):").find(iso) ?: return ""
        val h = m.groupValues[1].toIntOrNull() ?: return ""
        val ap = if (h >= 12) "PM" else "AM"
        val h12 = when { h % 12 == 0 -> 12; else -> h % 12 }
        return "$h12 $ap"
    }

    /** Index 0 is always "Today"; later days show the short weekday name ("Wed"). */
    fun dayLabel(isoDate: String, index: Int): String {
        if (index == 0) return "Today"
        return try {
            val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
            val d = parser.parse(isoDate) ?: return ""
            SimpleDateFormat("EEE", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(d)
        } catch (_: Exception) {
            ""
        }
    }

    fun parseGeo(json: String): GeoPlace? {
        return try {
            val arr = JSONObject(json).optJSONArray("results") ?: return null
            if (arr.length() == 0) return null
            val o = arr.getJSONObject(0)
            GeoPlace(
                name = o.optString("name", ""),
                admin = o.optString("admin1", ""),
                country = o.optString("country", ""),
                lat = o.optDouble("latitude", 0.0),
                lon = o.optDouble("longitude", 0.0)
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun get(http: OkHttpClient, url: String, timeoutMs: Long = 12000L): String? {
        return try {
            val req = Request.Builder().url(url).header("Accept", "application/json").header("User-Agent", SolarAiEngine.USER_AGENT).get().build()
            val call = http.newCall(req)
            call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS)
            call.execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun geocode(http: OkHttpClient, query: String): GeoPlace? = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isEmpty()) return@withContext null
        val body = get(http, geoUrl(q), 9000L) ?: return@withContext null
        parseGeo(body)
    }

    suspend fun fetch(http: OkHttpClient, lat: Double, lon: Double, place: String): WeatherSnapshot? = withContext(Dispatchers.IO) {
        val forecast = get(http, forecastUrl(lat, lon), 14000L) ?: return@withContext null
        val snap = parseForecast(forecast, place) ?: return@withContext null
        val airBody = get(http, airUrl(lat, lon), 9000L)
        val air = if (airBody != null) parseAir(airBody) else null
        if (air != null) snap.copy(usAqi = air.first, aqiCategory = air.second) else snap
    }
}
