using System.Globalization;
using System.Text.Json;
using Solar.Core.Models;

namespace Solar.Core.Services;

/// <summary>
/// Solar 5.1.0 — live keyless stock market engine behind the Explore page's Stock Market card.
/// Keyless endpoints live-probed from the build sandbox on 2026-12-27:
///  • Yahoo Finance chart API — HTTP 200 JSON for every ticker:
///    query1.finance.yahoo.com/v8/finance/chart/^GSPC?range=1d&amp;interval=5m →
///    meta.regularMarketPrice · meta.chartPreviousClose · timestamp[] · indicators.quote[0].close[]
///    (S&amp;P 500 ^GSPC · NASDAQ ^IXIC · Dow ^DJI · Apple AAPL · NVIDIA NVDA · Bitcoin BTC-USD).
///  • CoinGecko simple price API — HTTP 200 JSON (bitcoin → usd + usd_24h_change), used only as a
///    Bitcoin fallback when the Yahoo chart endpoint fails.
/// Stooq CSV was probed too and returned HTTP 404 from this sandbox, so it is not used.
/// In live mode every number shown comes straight from these responses (never hardcoded); when
/// nothing can be reached the snapshot is Live=false with a friendly Error and the UI shows its
/// graceful offline state.
/// </summary>
public sealed class MarketEngine : IDisposable
{
    public const string SourceName = "Yahoo Finance";

    /// <summary>The six tickers shown on the Stock Market card (exact order).</summary>
    public static readonly (string Key, string Symbol, string Name)[] Tickers =
    {
        ("sp500", "^GSPC", "S&P 500"),
        ("nasdaq", "^IXIC", "NASDAQ"),
        ("dow", "^DJI", "Dow Jones"),
        ("aapl", "AAPL", "Apple"),
        ("nvda", "NVDA", "NVIDIA"),
        ("btc", "BTC-USD", "Bitcoin"),
    };

    private readonly HttpClient _http;

    /* ------------------------------------------------------------------ 6.0.0 — live Currency / FX */

    /// <summary>The six currency pairs shown on the Explore Currency Prices card (exact order).
    /// <c>Invert</c> is true for AUDUSD=X because Yahoo quotes it as USD per AUD while the card
    /// shows USD/AUD (AUD per USD) like Frankfurter and Open ExchangeRate.</summary>
    public static readonly (string Key, string Symbol, string Name, string Base, string Quote, bool Invert)[] FxPairs =
    {
        ("eurusd", "EURUSD=X", "EUR/USD", "EUR", "USD", false),
        ("gbpusd", "GBPUSD=X", "GBP/USD", "GBP", "USD", false),
        ("usdjpy", "JPY=X", "USD/JPY", "USD", "JPY", false),
        ("usdchf", "CHF=X", "USD/CHF", "USD", "CHF", false),
        ("usdcad", "CAD=X", "USD/CAD", "USD", "CAD", false),
        ("usdaud", "AUDUSD=X", "USD/AUD", "USD", "AUD", true),
    };

    /// <summary>6.0.0 — Frankfurter keyless fallback (api.frankfurter.dev v1; the old .app host
    /// 301-redirects here). Live-probed HTTP 200 from the build sandbox on 2026-12-28.</summary>
    public const string FrankfurterBaseUrl = "https://api.frankfurter.dev/v1/";
    /// <summary>6.0.0 — Open ExchangeRate keyless fallback (live-probed HTTP 200 from the sandbox).</summary>
    public const string OpenExchangeRateUrl = "https://open.er-api.com/v6/latest/USD";

    /// <summary>The Frankfurter time-series URL covering the last <paramref name="days"/> calendar
    /// days so every pair gets a real latest rate, previous business-day close and sparkline.</summary>
    public static string FrankfurterSeriesUrl(DateTime fromUtc, DateTime toUtc) =>
        FrankfurterBaseUrl + fromUtc.ToString("yyyy-MM-dd", CultureInfo.InvariantCulture) + ".." + toUtc.ToString("yyyy-MM-dd", CultureInfo.InvariantCulture) + "?base=USD&symbols=EUR,GBP,JPY,CHF,CAD,AUD";

    /// <summary>Fetches all six live currency pairs: Yahoo Finance primary, Frankfurter time-series
    /// fallback, Open ExchangeRate last resort. Never throws; offline returns Live=false with an
    /// honest Error and zero invented numbers.</summary>
    public async Task<FxSnapshot> GetFxAsync(CancellationToken ct = default)
    {
        var snap = new FxSnapshot { FetchedAt = DateTime.Now, Live = false, Source = SourceName };
        try
        {
            var byKey = new Dictionary<string, FxQuote>(StringComparer.OrdinalIgnoreCase);
            var used = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
            var tasks = FxPairs.Select(p => FetchFxYahooAsync(p.Key, p.Symbol, p.Name, p.Base, p.Quote, p.Invert, ct)).ToArray();
            var results = await Task.WhenAll(tasks);
            foreach (var q in results)
                if (q is not null) { byKey[q.Key] = q; used.Add("Yahoo Finance"); }

            if (byKey.Count < FxPairs.Length)
            {
                var fr = await FetchFrankfurterAsync(ct);
                if (fr is not null)
                {
                    foreach (var q in fr.Quotes.Where(q => !byKey.ContainsKey(q.Key)))
                    {
                        byKey[q.Key] = q;
                        used.Add("Frankfurter");
                    }
                }
            }
            if (byKey.Count < FxPairs.Length)
            {
                var oe = await FetchOpenExchangeRatesAsync(ct);
                if (oe is not null)
                {
                    foreach (var q in oe.Quotes.Where(q => !byKey.ContainsKey(q.Key)))
                    {
                        byKey[q.Key] = q;
                        used.Add("Open ExchangeRate");
                    }
                }
            }
            foreach (var p in FxPairs)
                if (byKey.TryGetValue(p.Key, out var q)) snap.Quotes.Add(q);
            snap.Live = snap.Quotes.Count > 0;
            var order = new[] { "Yahoo Finance", "Frankfurter", "Open ExchangeRate" };
            snap.Source = string.Join(" · ", order.Where(used.Contains));
            if (snap.Source.Length == 0) snap.Source = SourceName;
            if (!snap.Live) snap.Error = "Currency prices could not be reached right now.";
        }
        catch (Exception)
        {
            snap.Live = false;
            snap.Error = "Currency prices could not be reached right now.";
        }
        snap.FetchedAt = DateTime.Now;
        return snap;
    }

    private async Task<FxQuote?> FetchFxYahooAsync(string key, string symbol, string name, string baseCur, string quoteCur, bool invert, CancellationToken ct)
    {
        try
        {
            using var cts = CancellationTokenSource.CreateLinkedTokenSource(ct);
            cts.CancelAfter(9000);
            using var res = await _http.GetAsync(ChartUrl(symbol), cts.Token);
            if (!res.IsSuccessStatusCode) return null;
            var json = await res.Content.ReadAsStringAsync(cts.Token);
            return ParseFxYahoo(key, symbol, name, baseCur, quoteCur, invert, json);
        }
        catch (Exception)
        {
            return null;
        }
    }

    private async Task<FxSnapshot?> FetchFrankfurterAsync(CancellationToken ct)
    {
        try
        {
            using var cts = CancellationTokenSource.CreateLinkedTokenSource(ct);
            cts.CancelAfter(8000);
            var today = DateTime.UtcNow.Date;
            var url = FrankfurterSeriesUrl(today.AddDays(-9), today);
            using var res = await _http.GetAsync(url, cts.Token);
            if (!res.IsSuccessStatusCode) return null;
            var json = await res.Content.ReadAsStringAsync(cts.Token);
            return ParseFrankfurter(json);
        }
        catch (Exception)
        {
            return null;
        }
    }

    private async Task<FxSnapshot?> FetchOpenExchangeRatesAsync(CancellationToken ct)
    {
        try
        {
            using var cts = CancellationTokenSource.CreateLinkedTokenSource(ct);
            cts.CancelAfter(8000);
            using var res = await _http.GetAsync(OpenExchangeRateUrl, cts.Token);
            if (!res.IsSuccessStatusCode) return null;
            var json = await res.Content.ReadAsStringAsync(cts.Token);
            return ParseOpenExchangeRates(json);
        }
        catch (Exception)
        {
            return null;
        }
    }

    /// <summary>Parses one Yahoo Finance FX chart response into an FxQuote (null if unusable).</summary>
    public static FxQuote? ParseFxYahoo(string key, string symbol, string name, string baseCur, string quoteCur, bool invert, string json)
    {
        try
        {
            using var doc = JsonDocument.Parse(json);
            if (!doc.RootElement.TryGetProperty("chart", out var chart) || chart.ValueKind != JsonValueKind.Object) return null;
            if (!chart.TryGetProperty("result", out var result) || result.ValueKind != JsonValueKind.Array || result.GetArrayLength() == 0) return null;
            var r = result[0];
            if (r.ValueKind != JsonValueKind.Object || !r.TryGetProperty("meta", out var meta) || meta.ValueKind != JsonValueKind.Object) return null;

            double price = Num(meta, "regularMarketPrice");
            double prev = Num(meta, "chartPreviousClose");
            if (prev <= 0) prev = Num(meta, "previousClose");
            var spark = new List<double>();
            if (r.TryGetProperty("indicators", out var ind) && ind.ValueKind == JsonValueKind.Object &&
                ind.TryGetProperty("quote", out var q) && q.ValueKind == JsonValueKind.Array && q.GetArrayLength() > 0)
            {
                var q0 = q[0];
                if (q0.ValueKind == JsonValueKind.Object && q0.TryGetProperty("close", out var closes) && closes.ValueKind == JsonValueKind.Array)
                    foreach (var c in closes.EnumerateArray())
                        if (c.ValueKind == JsonValueKind.Number && c.GetDouble() > 0) spark.Add(c.GetDouble());
            }
            if (price <= 0 && spark.Count > 0) price = spark[^1];
            if (price <= 0) return null;
            if (prev <= 0) prev = spark.Count > 0 ? spark[0] : price;

            if (invert)
            {
                price = 1.0 / price;
                prev = prev > 0 ? 1.0 / prev : price;
                spark = spark.Select(v => 1.0 / v).ToList();
            }
            if (spark.Count < 2) spark = new List<double> { prev, price };

            long unix = (long)Num(meta, "regularMarketTime");
            var quoteTime = unix > 0 ? DateTimeOffset.FromUnixTimeSeconds(unix).LocalDateTime : DateTime.Now;
            return BuildFxQuote(key, symbol, name, baseCur, quoteCur, price, prev, spark, quoteTime, "Yahoo Finance");
        }
        catch (JsonException)
        {
            return null;
        }
    }

    /// <summary>Parses a Frankfurter time-series response (or flat latest response) into USD-based
    /// FX quotes: latest rate, previous business-day close and the daily sparkline.</summary>
    public static FxSnapshot ParseFrankfurter(string json)
    {
        var snap = new FxSnapshot { FetchedAt = DateTime.Now, Live = false, Source = "Frankfurter" };
        try
        {
            using var doc = JsonDocument.Parse(json);
            var root = doc.RootElement;
            if (!root.TryGetProperty("rates", out var ratesEl) || ratesEl.ValueKind != JsonValueKind.Object) return snap;
            string? firstDate = root.TryGetProperty("start_date", out var sd) ? sd.GetString() : null;
            string? lastDate = root.TryGetProperty("end_date", out var ed) ? ed.GetString() : null;
            // Is the rates object a date → rates map (time-series) or a flat currency → rate map?
            bool isSeries = false;
            foreach (var p in ratesEl.EnumerateObject())
            {
                if (p.Value.ValueKind == JsonValueKind.Object) { isSeries = true; break; }
                break;
            }
            var series = new SortedDictionary<string, Dictionary<string, double>>(StringComparer.Ordinal);
            if (isSeries)
            {
                foreach (var day in ratesEl.EnumerateObject())
                {
                    if (day.Value.ValueKind != JsonValueKind.Object) continue;
                    var map = new Dictionary<string, double>(StringComparer.OrdinalIgnoreCase);
                    foreach (var cur in day.Value.EnumerateObject())
                        if (cur.Value.ValueKind == JsonValueKind.Number) map[cur.Name] = cur.Value.GetDouble();
                    if (map.Count > 0) series[day.Name] = map;
                }
            }
            else
            {
                var map = new Dictionary<string, double>(StringComparer.OrdinalIgnoreCase);
                foreach (var cur in ratesEl.EnumerateObject())
                    if (cur.Value.ValueKind == JsonValueKind.Number) map[cur.Name] = cur.Value.GetDouble();
                if (map.Count == 0) return snap;
                series[(lastDate ?? DateTime.UtcNow.ToString("yyyy-MM-dd", CultureInfo.InvariantCulture))] = map;
            }
            if (series.Count == 0) return snap;
            var dates = series.Keys.ToList();
            string lastKey = lastDate is not null && series.ContainsKey(lastDate) ? lastDate : dates[^1];
            string? prevKey = dates.Count >= 2 ? dates[^2] : null;
            DateTime quoteTime;
            if (!DateTime.TryParseExact(lastKey, "yyyy-MM-dd", CultureInfo.InvariantCulture, DateTimeStyles.None, out quoteTime))
                quoteTime = DateTime.Now;

            foreach (var (key, symbol, name, baseCur, quoteCur, invert) in FxPairs)
            {
                // Frankfurter always reports X per 1 USD; convert to the pair's quote-per-base direction.
                var values = new List<double>();
                foreach (var dk in dates)
                    if (TryConvertUsdRates(series[dk], key, out var v) && v > 0) values.Add(v);
                if (values.Count == 0) continue;
                double price = values[^1];
                bool hasPrev = values.Count >= 2;
                double prev = hasPrev ? values[^2] : price;
                var spark = values.Count >= 2 ? values : new List<double>();
                var q = BuildFxQuote(key, symbol, name, baseCur, quoteCur, price, prev, spark, quoteTime, "Frankfurter", hasChange: hasPrev);
                snap.Quotes.Add(q);
            }
            snap.Live = snap.Quotes.Count > 0;
        }
        catch (JsonException) { }
        return snap;
    }

    /// <summary>Parses an Open ExchangeRate latest response (base USD) as a last-resort honest
    /// quote list: current rates only, no invented previous close or change.</summary>
    public static FxSnapshot ParseOpenExchangeRates(string json)
    {
        var snap = new FxSnapshot { FetchedAt = DateTime.Now, Live = false, Source = "Open ExchangeRate" };
        try
        {
            using var doc = JsonDocument.Parse(json);
            var root = doc.RootElement;
            if (root.TryGetProperty("result", out var res) && res.ValueKind == JsonValueKind.String && !string.Equals(res.GetString(), "success", StringComparison.OrdinalIgnoreCase)) return snap;
            if (!root.TryGetProperty("rates", out var ratesEl) || ratesEl.ValueKind != JsonValueKind.Object) return snap;
            var rates = new Dictionary<string, double>(StringComparer.OrdinalIgnoreCase);
            foreach (var cur in ratesEl.EnumerateObject())
                if (cur.Value.ValueKind == JsonValueKind.Number) rates[cur.Name] = cur.Value.GetDouble();
            double unix = Num(root, "time_last_update_unix");
            var quoteTime = unix > 0 ? DateTimeOffset.FromUnixTimeSeconds((long)unix).LocalDateTime : DateTime.Now;
            foreach (var (key, symbol, name, baseCur, quoteCur, invert) in FxPairs)
            {
                if (!TryConvertUsdRates(rates, key, out var price) || price <= 0) continue;
                snap.Quotes.Add(BuildFxQuote(key, symbol, name, baseCur, quoteCur, price, price, new List<double>(), quoteTime, "Open ExchangeRate", hasChange: false));
            }
            snap.Live = snap.Quotes.Count > 0;
        }
        catch (JsonException) { }
        return snap;
    }

    /// <summary>Converts a USD-based rate map (X per 1 USD) into the pair's quote-per-base value.</summary>
    private static bool TryConvertUsdRates(Dictionary<string, double> usdRates, string pairKey, out double value)
    {
        value = 0;
        double Get(string code) => usdRates.TryGetValue(code, out var v) ? v : 0;
        switch (pairKey.ToLowerInvariant())
        {
            case "eurusd": { double eur = Get("EUR"); value = eur > 0 ? 1.0 / eur : 0; return value > 0; }
            case "gbpusd": { double gbp = Get("GBP"); value = gbp > 0 ? 1.0 / gbp : 0; return value > 0; }
            case "usdjpy": value = Get("JPY"); return value > 0;
            case "usdchf": value = Get("CHF"); return value > 0;
            case "usdcad": value = Get("CAD"); return value > 0;
            case "usdaud": value = Get("AUD"); return value > 0;
            default: return false;
        }
    }

    private static FxQuote BuildFxQuote(string key, string symbol, string name, string baseCur, string quoteCur,
        double price, double prev, List<double> spark, DateTime quoteTime, string source, bool? hasChange = null)
    {
        bool has = hasChange ?? prev > 0;
        double change = has ? price - prev : 0;
        double pct = has && prev > 0 ? change / prev * 100.0 : 0;
        return new FxQuote
        {
            Key = key, Symbol = symbol, Name = name, Base = baseCur, Quote = quoteCur,
            Price = price, PreviousClose = prev, Change = change, HasChange = has, ChangePercent = pct,
            Spark = spark, QuoteTime = quoteTime, Source = source, QuoteUrl = QuotePageUrl(symbol),
        };
    }

    /// <summary>6.0.0 — FX price formatting: 4 decimals under 10 (1.0670), 2 decimals above (162.67).</summary>
    public static string FxPriceText(double price)
    {
        double abs = Math.Abs(price);
        return price.ToString(abs >= 10 ? "N2" : "N4", CultureInfo.InvariantCulture);
    }

    public static string FxChangePercentText(double pct) => ChangePercentText(pct);

    public MarketEngine(HttpMessageHandler? handler = null)
    {
        _http = handler is null
            ? HttpUtil.CreateClient(TimeSpan.FromSeconds(6), TimeSpan.FromSeconds(15))
            : new HttpClient(handler) { Timeout = TimeSpan.FromSeconds(15) };
        _http.DefaultRequestHeaders.UserAgent.ParseAdd("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Solar/5.1 Safari/537.36");
        _http.DefaultRequestHeaders.Accept.ParseAdd("application/json,text/plain,*/*");
    }

    /// <summary>The exact Yahoo Finance chart URL probed HTTP 200 from the sandbox.</summary>
    public static string ChartUrl(string symbol) =>
        "https://query1.finance.yahoo.com/v8/finance/chart/" + Uri.EscapeDataString(symbol) + "?range=1d&interval=5m";

    /// <summary>The public quote page opened in the In-App Browser when a ticker is clicked.</summary>
    public static string QuotePageUrl(string symbol) =>
        "https://finance.yahoo.com/quote/" + Uri.EscapeDataString(symbol);

    /// <summary>The keyless CoinGecko simple-price fallback used for Bitcoin only.</summary>
    public const string CoinGeckoUrl = "https://api.coingecko.com/api/v3/simple/price?ids=bitcoin&vs_currencies=usd&include_24hr_change=true";

    /// <summary>Fetches all six live quotes concurrently. Never throws: an unreachable market returns
    /// a Live=false snapshot with an Error message (the UI's graceful offline state).</summary>
    public async Task<MarketSnapshot> GetAsync(CancellationToken ct = default)
    {
        var snap = new MarketSnapshot { FetchedAt = DateTime.Now, Live = false, Source = SourceName };
        try
        {
            var tasks = Tickers.Select(t => FetchOneAsync(t.Key, t.Symbol, t.Name, ct)).ToArray();
            var results = await Task.WhenAll(tasks);
            var byKey = new Dictionary<string, MarketQuote>();
            foreach (var q in results)
                if (q is not null) byKey[q.Key] = q;

            // Bitcoin fallback: CoinGecko simple price when the Yahoo BTC-USD chart failed.
            if (!byKey.ContainsKey("btc"))
            {
                var btc = await FetchBtcFallbackAsync(ct);
                if (btc is not null) byKey["btc"] = btc;
            }

            foreach (var t in Tickers)
                if (byKey.TryGetValue(t.Key, out var q)) snap.Quotes.Add(q);
            snap.Live = snap.Quotes.Count > 0;
            if (!snap.Live) snap.Error = "Market data could not be reached right now.";
        }
        catch (Exception)
        {
            snap.Live = false;
            snap.Error = "Market data could not be reached right now.";
        }
        snap.FetchedAt = DateTime.Now;
        return snap;
    }

    private async Task<MarketQuote?> FetchOneAsync(string key, string symbol, string name, CancellationToken ct)
    {
        try
        {
            using var cts = CancellationTokenSource.CreateLinkedTokenSource(ct);
            cts.CancelAfter(9000);
            using var res = await _http.GetAsync(ChartUrl(symbol), cts.Token);
            if (!res.IsSuccessStatusCode) return null;
            var json = await res.Content.ReadAsStringAsync(cts.Token);
            return ParseChart(key, symbol, name, json);
        }
        catch (Exception)
        {
            return null;
        }
    }

    private async Task<MarketQuote?> FetchBtcFallbackAsync(CancellationToken ct)
    {
        try
        {
            using var cts = CancellationTokenSource.CreateLinkedTokenSource(ct);
            cts.CancelAfter(7000);
            using var res = await _http.GetAsync(CoinGeckoUrl, cts.Token);
            if (!res.IsSuccessStatusCode) return null;
            var json = await res.Content.ReadAsStringAsync(cts.Token);
            return ParseCoinGecko("btc", "BTC-USD", "Bitcoin", json);
        }
        catch (Exception)
        {
            return null;
        }
    }

    /// <summary>Parses one Yahoo Finance chart response into a MarketQuote (null if unusable).</summary>
    public static MarketQuote? ParseChart(string key, string symbol, string name, string json)
    {
        try
        {
            using var doc = JsonDocument.Parse(json);
            if (!doc.RootElement.TryGetProperty("chart", out var chart) || chart.ValueKind != JsonValueKind.Object) return null;
            if (!chart.TryGetProperty("result", out var result) || result.ValueKind != JsonValueKind.Array || result.GetArrayLength() == 0) return null;
            var r = result[0];
            if (r.ValueKind != JsonValueKind.Object || !r.TryGetProperty("meta", out var meta) || meta.ValueKind != JsonValueKind.Object) return null;

            double price = Num(meta, "regularMarketPrice");
            double prev = Num(meta, "chartPreviousClose");
            if (prev <= 0) prev = Num(meta, "previousClose");

            var spark = new List<double>();
            if (r.TryGetProperty("indicators", out var ind) && ind.ValueKind == JsonValueKind.Object &&
                ind.TryGetProperty("quote", out var q) && q.ValueKind == JsonValueKind.Array && q.GetArrayLength() > 0)
            {
                var q0 = q[0];
                if (q0.ValueKind == JsonValueKind.Object && q0.TryGetProperty("close", out var closes) && closes.ValueKind == JsonValueKind.Array)
                {
                    foreach (var c in closes.EnumerateArray())
                        if (c.ValueKind == JsonValueKind.Number) spark.Add(c.GetDouble());
                }
            }

            if (price <= 0 && spark.Count > 0) price = spark[^1];
            if (price <= 0) return null;
            if (prev <= 0) prev = spark.Count > 0 ? spark[0] : price;
            if (spark.Count < 2) spark = new List<double> { prev, price };

            long unix = (long)Num(meta, "regularMarketTime");
            var quoteTime = unix > 0 ? DateTimeOffset.FromUnixTimeSeconds(unix).LocalDateTime : DateTime.Now;
            string currency = meta.TryGetProperty("currency", out var cur) && cur.ValueKind == JsonValueKind.String ? (cur.GetString() ?? "USD") : "USD";
            return BuildQuote(key, symbol, name, price, prev, spark, quoteTime, currency);
        }
        catch (JsonException)
        {
            return null;
        }
    }

    /// <summary>Parses the CoinGecko simple-price response for Bitcoin (price + 24h change).</summary>
    public static MarketQuote? ParseCoinGecko(string key, string symbol, string name, string json)
    {
        try
        {
            using var doc = JsonDocument.Parse(json);
            if (!doc.RootElement.TryGetProperty("bitcoin", out var btc) || btc.ValueKind != JsonValueKind.Object) return null;
            double price = Num(btc, "usd");
            if (price <= 0) return null;
            double pct = Num(btc, "usd_24h_change");
            double prev = pct != 0 ? price / (1.0 + pct / 100.0) : price;
            // Two-point series (previous close → live price) — no fake intraday path when only the price is known.
            return BuildQuote(key, symbol, name, price, prev, new List<double> { prev, price }, DateTime.Now, "USD");
        }
        catch (JsonException)
        {
            return null;
        }
    }

    private static MarketQuote BuildQuote(string key, string symbol, string name, double price, double prev, List<double> spark, DateTime quoteTime, string currency)
    {
        double change = price - prev;
        double pct = prev > 0 ? change / prev * 100.0 : 0;
        return new MarketQuote
        {
            Key = key,
            Symbol = symbol,
            Name = name,
            Price = price,
            PreviousClose = prev,
            Change = change,
            ChangePercent = pct,
            Spark = spark,
            QuoteTime = quoteTime,
            Currency = currency,
            QuoteUrl = QuotePageUrl(symbol),
        };
    }

    /// <summary>Downsamples a sparkline series to at most <paramref name="max"/> points (keeps the
    /// first and last point) so the mini chart stays crisp for crypto's longer 24 h series.</summary>
    public static List<double> Downsample(IReadOnlyList<double> values, int max = 48)
    {
        var list = new List<double>();
        if (values is null || values.Count == 0) return list;
        if (values.Count <= max || max < 2) { list.AddRange(values); return list; }
        for (int i = 0; i < max; i++)
        {
            double pos = i * (values.Count - 1) / (double)(max - 1);
            int idx = (int)Math.Round(pos);
            list.Add(values[Math.Clamp(idx, 0, values.Count - 1)]);
        }
        return list;
    }

    public static string PriceText(double price)
    {
        double abs = Math.Abs(price);
        int digits = abs >= 1 ? 2 : 4;
        return price.ToString(digits == 2 ? "N2" : "N4", CultureInfo.InvariantCulture);
    }

    public static string ChangeText(double change, double pct)
    {
        string sign = change >= 0 ? "+" : "−";
        return $"{sign}{Math.Abs(change).ToString("N2", CultureInfo.InvariantCulture)}  ({sign}{Math.Abs(pct).ToString("N2", CultureInfo.InvariantCulture)}%)";
    }

    public static string ChangePercentText(double pct)
    {
        string sign = pct >= 0 ? "+" : "−";
        return $"{sign}{Math.Abs(pct).ToString("N2", CultureInfo.InvariantCulture)}%";
    }

    private static double Num(JsonElement e, string name)
        => e.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.Number ? v.GetDouble() : 0;

    public void Dispose()
    {
        try { _http.Dispose(); } catch (Exception) { }
    }
}
