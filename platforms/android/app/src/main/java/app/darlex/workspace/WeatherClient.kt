package app.darlex.workspace

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.core.content.ContextCompat
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Result of one weather lookup (blocking — call from a background dispatcher). */
sealed class WeatherFetch {
    data class Ok(val report: WeatherEngine.WeatherReport, val fromCache: Boolean) : WeatherFetch()
    data class Failed(val failure: WeatherEngine.WeatherFailure) : WeatherFetch()
    object NeedsCity : WeatherFetch()
}

/**
 * Solar 3.4.3 — keyless Open-Meteo weather client (geocoding + forecast + air quality).
 *
 *  - Parallel forecast + air-quality calls, 6 s timeouts each, silent air-quality fallback.
 *  - Unicode / Persian city names: tries `language=en` first and retries with `language=fa`
 *    when the first pass returns zero results (verified live in probe343).
 *  - 15-minute cache per city: in-memory + disk under cacheDir/weather/ so repeat taps and
 *    reopening a chat are instant and survive process death.
 *  - Location fallback ONLY when a location permission is already granted (never prompts;
 *    Solar's manifest declares no location permission, so this stays dormant).
 */
object WeatherClient {

    const val TIMEOUT_S = 6L

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(TIMEOUT_S, TimeUnit.SECONDS)
            .readTimeout(TIMEOUT_S, TimeUnit.SECONDS)
            .writeTimeout(TIMEOUT_S, TimeUnit.SECONDS)
            .callTimeout(TIMEOUT_S + 2, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val pool = Executors.newFixedThreadPool(2) { r ->
        Thread(r, "solar-weather").apply { isDaemon = true }
    }

    private val memory = ConcurrentHashMap<String, WeatherEngine.WeatherReport>()

    private fun key(city: String): String = city.trim().lowercase(Locale.US)

    // ------------------------------------------------------------------ URLs

    fun geocodeUrl(city: String, language: String): String = HttpUrl.Builder()
        .scheme("https").host("geocoding-api.open-meteo.com")
        .addPathSegment("v1").addPathSegment("search")
        .addQueryParameter("name", city)
        .addQueryParameter("count", "5")
        .addQueryParameter("language", language)
        .addQueryParameter("format", "json")
        .build().toString()

    fun forecastUrl(lat: Double, lon: Double): String = HttpUrl.Builder()
        .scheme("https").host("api.open-meteo.com")
        .addPathSegment("v1").addPathSegment("forecast")
        .addQueryParameter("latitude", String.format(Locale.US, "%.4f", lat))
        .addQueryParameter("longitude", String.format(Locale.US, "%.4f", lon))
        .addQueryParameter(
            "current",
            "temperature_2m,relative_humidity_2m,apparent_temperature,is_day,precipitation,weather_code,wind_speed_10m,wind_direction_10m,uv_index"
        )
        .addQueryParameter(
            "hourly",
            "temperature_2m,precipitation_probability,precipitation,weather_code,wind_speed_10m,wind_direction_10m,is_day,relative_humidity_2m,apparent_temperature,uv_index"
        )
        .addQueryParameter(
            "daily",
            "weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,sunrise,sunset,uv_index_max,wind_speed_10m_max"
        )
        .addQueryParameter("timezone", "auto")
        .addQueryParameter("forecast_days", WeatherEngine.DAILY_COUNT.toString())
        .addQueryParameter("wind_speed_unit", "kmh")
        .addQueryParameter("temperature_unit", "celsius")
        .build().toString()

    fun airQualityUrl(lat: Double, lon: Double): String = HttpUrl.Builder()
        .scheme("https").host("air-quality-api.open-meteo.com")
        .addPathSegment("v1").addPathSegment("air-quality")
        .addQueryParameter("latitude", String.format(Locale.US, "%.4f", lat))
        .addQueryParameter("longitude", String.format(Locale.US, "%.4f", lon))
        .addQueryParameter("current", "us_aqi,pm2_5,pm10,ozone")
        .addQueryParameter("timezone", "auto")
        .build().toString()

    // ------------------------------------------------------------------ HTTP

    private fun get(url: String): String? {
        return try {
            val req = Request.Builder().url(url).header("Accept", "application/json").build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                resp.body?.string()
            }
        } catch (_: Exception) {
            null
        }
    }

    // ------------------------------------------------------------------ cache

    private fun cacheDir(context: Context): File = File(context.cacheDir, "weather").apply { mkdirs() }

    private fun readDisk(context: Context, key: String, nowMs: Long): WeatherEngine.WeatherReport? {
        return try {
            val f = File(cacheDir(context), WeatherEngine.cacheFileName(key))
            if (!f.exists()) return null
            val report = WeatherEngine.reportFromJson(JSONObject(f.readText())) ?: return null
            if (!WeatherEngine.isCacheFresh(report.fetchedAt, nowMs)) return null
            report
        } catch (_: Exception) {
            null
        }
    }

    private fun writeDisk(context: Context, key: String, report: WeatherEngine.WeatherReport) {
        try {
            val f = File(cacheDir(context), WeatherEngine.cacheFileName(key))
            f.writeText(WeatherEngine.reportToJson(report).toString())
            // Keep the folder small: prune anything older than a day.
            val now = System.currentTimeMillis()
            cacheDir(context).listFiles()?.forEach { c ->
                if (c.isFile && now - c.lastModified() > 24 * 60 * 60 * 1000L) c.delete()
            }
        } catch (_: Exception) {}
    }

    // ------------------------------------------------------------------ geocoding

    fun geocode(city: String): WeatherEngine.WeatherPlace? {
        val name = city.trim()
        if (name.isEmpty()) return null
        for (lang in listOf("en", "fa")) {
            val body = get(geocodeUrl(name, lang)) ?: continue
            WeatherEngine.parsePlace(body)?.let { return it }
        }
        return null
    }

    // ------------------------------------------------------------------ fetch

    private fun fetchForecastAndAir(lat: Double, lon: Double): Pair<String?, String?> {
        val fForecast = pool.submit(Callable { get(forecastUrl(lat, lon)) })
        val fAir = pool.submit(Callable { get(airQualityUrl(lat, lon)) })
        val forecast = try { fForecast.get(TIMEOUT_S + 3, TimeUnit.SECONDS) } catch (_: Exception) { null }
        val air = try { fAir.get(TIMEOUT_S + 3, TimeUnit.SECONDS) } catch (_: Exception) { null }
        return forecast to air
    }

    /** Blocking lookup for a city name. Uses the 15-minute cache unless [allowCache] is false. */
    fun fetch(
        context: Context,
        city: String,
        intent: WeatherIntent?,
        nowMs: Long = System.currentTimeMillis(),
        allowCache: Boolean = true
    ): WeatherFetch {
        val k = key(city)
        if (k.isBlank()) return WeatherFetch.NeedsCity
        if (allowCache) {
            memory[k]?.let { r ->
                if (WeatherEngine.isCacheFresh(r.fetchedAt, nowMs)) return WeatherFetch.Ok(WeatherEngine.withIntent(r, intent), true)
            }
            readDisk(context, k, nowMs)?.let { r ->
                memory[k] = r
                return WeatherFetch.Ok(WeatherEngine.withIntent(r, intent), true)
            }
        }
        val place = geocode(city) ?: return WeatherFetch.Failed(WeatherEngine.WeatherFailure.NOT_FOUND)
        val (forecastBody, airBody) = fetchForecastAndAir(place.latitude, place.longitude)
        if (forecastBody.isNullOrBlank()) return WeatherFetch.Failed(WeatherEngine.WeatherFailure.NETWORK)
        val report = WeatherEngine.parseForecast(forecastBody, airBody, place, intent, nowMs)
            ?: return WeatherFetch.Failed(WeatherEngine.WeatherFailure.NETWORK)
        memory[k] = report
        writeDisk(context, k, report)
        return WeatherFetch.Ok(report, false)
    }

    /** Blocking lookup for raw coordinates (used only when a location permission is already granted). */
    fun fetchByCoords(
        context: Context,
        lat: Double,
        lon: Double,
        intent: WeatherIntent?,
        nowMs: Long = System.currentTimeMillis()
    ): WeatherFetch {
        val place = WeatherEngine.WeatherPlace(
            name = "Your location", country = "", countryCode = "", admin1 = "",
            latitude = lat, longitude = lon, timezone = "", population = 0
        )
        val (forecastBody, airBody) = fetchForecastAndAir(lat, lon)
        if (forecastBody.isNullOrBlank()) return WeatherFetch.Failed(WeatherEngine.WeatherFailure.NETWORK)
        val report = WeatherEngine.parseForecast(forecastBody, airBody, place, intent, nowMs)
            ?: return WeatherFetch.Failed(WeatherEngine.WeatherFailure.NETWORK)
        return WeatherFetch.Ok(report, false)
    }

    /**
     * Last known device coordinates ONLY if a location permission is already granted.
     * Never requests permission — Solar declares no location permission, so this is dormant.
     */
    fun lastKnownCoordsIfGranted(context: Context): Pair<Double, Double>? {
        return try {
            val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
            if (!fine && !coarse) return null
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
            var best: Pair<Long, Pair<Double, Double>>? = null
            for (p in lm.getProviders(true)) {
                val loc = try { lm.getLastKnownLocation(p) } catch (_: SecurityException) { null } ?: continue
                if (best == null || loc.time > best.first) best = loc.time to (loc.latitude to loc.longitude)
            }
            best?.second
        } catch (_: Exception) {
            null
        }
    }

    /** Test/diagnostics hook: forget the in-memory cache. */
    fun clearMemoryCache() = memory.clear()
}
