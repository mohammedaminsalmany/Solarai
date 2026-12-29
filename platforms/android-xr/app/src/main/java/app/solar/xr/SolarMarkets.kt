package app.solar.xr

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

data class Quote(
    val symbol: String,
    val name: String,
    val price: Double,
    val prev: Double,
    val spark: List<Double> = emptyList(),
    val isFx: Boolean = false
) {
    val changePct: Double? get() = if (prev > 0.0 && price > 0.0) (price - prev) / prev * 100.0 else null
}

data class MarketsResult(val quotes: List<Quote>, val live: Boolean)

/**
 * Live Stocks + FX quotes (no provider/source labels in the UI — only "Live · updated …").
 */
object SolarMarkets {
    val STOCKS: List<Pair<String, String>> = listOf(
        "AAPL" to "Apple",
        "NVDA" to "NVIDIA",
        "MSFT" to "Microsoft",
        "GOOGL" to "Alphabet"
    )
    val FX_PAIRS: List<Pair<String, String>> = listOf(
        "EUR/USD" to "EUR",
        "GBP/USD" to "GBP",
        "USD/JPY" to "JPY",
        "USD/CHF" to "CHF"
    )

    private const val FX_SYMBOLS = "EUR,GBP,JPY,CHF"

    fun yahooChartUrl(symbol: String): String =
        "https://query1.finance.yahoo.com/v8/finance/chart/$symbol?range=1d&interval=5m"

    fun parseYahooChart(json: String): Quote? {
        return try {
            val i = json.indexOf("{\"chart\"")
            val body = if (i > 0) json.substring(i) else json
            val j = JSONObject(body)
            val result = j.getJSONObject("chart").getJSONArray("result").getJSONObject(0)
            val meta = result.optJSONObject("meta") ?: return null
            val price = meta.optDouble("regularMarketPrice", 0.0)
            val prev = meta.optDouble("chartPreviousClose", meta.optDouble("previousClose", 0.0))
            if (!(price > 0.0)) return null
            val spark = ArrayList<Double>()
            val quote = result.optJSONObject("indicators")?.optJSONArray("quote")?.optJSONObject(0)
            val closes = quote?.optJSONArray("close")
            if (closes != null) {
                for (k in 0 until closes.length()) {
                    if (!closes.isNull(k)) {
                        val v = closes.optDouble(k, Double.NaN)
                        if (!v.isNaN()) spark.add(v)
                    }
                }
            }
            val symbol = meta.optString("symbol", "")
            Quote(symbol = symbol, name = symbol, price = price, prev = if (prev > 0) prev else price, spark = spark, isFx = false)
        } catch (_: Exception) {
            null
        }
    }

    /** Converts a USD-based rate table into the display pair value (EUR/USD → 1/EUR, USD/JPY → JPY). */
    fun convertUsdRates(rates: JSONObject, quote: String): Double {
        fun g(code: String) = rates.optDouble(code, 0.0)
        return when (quote) {
            "EUR/USD" -> if (g("EUR") > 0) 1.0 / g("EUR") else 0.0
            "GBP/USD" -> if (g("GBP") > 0) 1.0 / g("GBP") else 0.0
            "USD/JPY" -> g("JPY")
            "USD/CHF" -> g("CHF")
            else -> 0.0
        }
    }

    fun parseFrankfurterSeries(json: String): List<Quote> {
        return try {
            val ratesObj = JSONObject(json).optJSONObject("rates") ?: return emptyList()
            val dates = ratesObj.keys().asSequence().toList().sorted()
            if (dates.isEmpty()) return emptyList()
            val out = ArrayList<Quote>()
            for ((pair, _) in FX_PAIRS) {
                val vals = ArrayList<Double>()
                for (d in dates) {
                    val day = ratesObj.optJSONObject(d) ?: continue
                    val v = convertUsdRates(day, pair)
                    if (v > 0.0) vals.add(v)
                }
                if (vals.isEmpty()) continue
                val price = vals.last()
                val prev = if (vals.size >= 2) vals[vals.size - 2] else price
                out.add(Quote(symbol = pair, name = fxLabel(pair), price = price, prev = prev, spark = vals, isFx = true))
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun parseFrankfurterLatest(json: String): List<Quote> {
        return try {
            val rates = JSONObject(json).optJSONObject("rates") ?: return emptyList()
            val out = ArrayList<Quote>()
            for ((pair, _) in FX_PAIRS) {
                val price = convertUsdRates(rates, pair)
                if (price > 0.0) out.add(Quote(symbol = pair, name = fxLabel(pair), price = price, prev = price, isFx = true))
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Short label for an FX pair: the non-USD currency (EUR/USD → EUR, USD/JPY → JPY). */
    fun fxLabel(pair: String): String =
        if (pair.startsWith("USD/")) pair.substringAfter("/") else pair.substringBefore("/")

    fun priceText(price: Double, isFx: Boolean): String {
        if (!(price > 0.0)) return "\u2014"
        val decimals = if (isFx && price < 10.0) 4 else 2
        return String.format(Locale.US, "%,.${decimals}f", price)
    }

    fun pctText(pct: Double?): String {
        if (pct == null) return "\u2014"
        val arrow = if (pct >= 0) "\u25B2 +" else "\u25BC "
        return arrow + String.format(Locale.US, "%.2f%%", pct)
    }

    private fun isoDate(offsetDays: Int): String {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US)
        cal.add(Calendar.DAY_OF_YEAR, offsetDays)
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(cal.time)
    }

    private fun get(http: OkHttpClient, url: String, timeoutMs: Long = 10000L): String? {
        return try {
            val req = Request.Builder().url(url)
                .header("Accept", "application/json")
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 15; Android XR) AppleWebKit/537.36 Chrome/131.0 Safari/537.36")
                .get().build()
            val call = http.newCall(req)
            call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS)
            call.execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchStock(http: OkHttpClient, symbol: String): Quote? {
        val direct = get(http, yahooChartUrl(symbol), 9000L)
        if (direct != null) {
            val q = parseYahooChart(direct)
            if (q != null) return q.copy(symbol = symbol)
        }
        val viaProxy = get(http, "https://proxy.cors.dev/" + yahooChartUrl(symbol), 11000L)
        if (viaProxy != null) {
            val q = parseYahooChart(viaProxy)
            if (q != null) return q.copy(symbol = symbol)
        }
        return null
    }

    private fun fetchFx(http: OkHttpClient): List<Quote> {
        val seriesUrl = "https://api.frankfurter.dev/v1/" + isoDate(-10) + ".." + isoDate(0) + "?base=USD&symbols=" + FX_SYMBOLS
        val series = get(http, seriesUrl, 10000L)
        if (series != null) {
            val parsed = parseFrankfurterSeries(series)
            if (parsed.isNotEmpty()) return parsed
        }
        val latest = get(http, "https://api.frankfurter.dev/v1/latest?base=USD&symbols=" + FX_SYMBOLS, 10000L)
        if (latest != null) return parseFrankfurterLatest(latest)
        return emptyList()
    }

    suspend fun fetchAll(http: OkHttpClient): MarketsResult = withContext(Dispatchers.IO) {
        coroutineScope {
            val stockJobs = STOCKS.map { (symbol, label) ->
                async { fetchStock(http, symbol)?.let { it.copy(name = label) } }
            }
            val fxJob = async { fetchFx(http) }
            val stocks = stockJobs.mapNotNull { it.await() }
            val fx = fxJob.await()
            val all = stocks + fx
            MarketsResult(quotes = all, live = all.isNotEmpty())
        }
    }
}
