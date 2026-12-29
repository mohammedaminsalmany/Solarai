// Solar for macOS 6.0.0 — live keyless stock market + currency (FX) engine behind Explore.
// Keyless endpoints (live-probed 2026-12-27/28):
//  • Yahoo Finance chart API — query1.finance.yahoo.com/v8/finance/chart/{symbol}?range=1d&interval=5m
//  • CoinGecko simple price API — Bitcoin fallback only
//  • Frankfurter time-series (api.frankfurter.dev/v1) — FX fallback
//  • Open ExchangeRate (open.er-api.com/v6/latest/USD) — FX last resort
// In live mode every number shown comes straight from these responses (never hardcoded); when
// nothing can be reached the snapshot is live=false with an honest error.
// Parity with Solar for Windows 6.0.0 MarketEngine.cs.
import Foundation

public final class MarketEngine: @unchecked Sendable {
    public static let sourceName = "Yahoo Finance"

    /// The six tickers shown on the Stock Market card (exact order).
    public static let tickers: [(key: String, symbol: String, name: String)] = [
        ("sp500", "^GSPC", "S&P 500"),
        ("nasdaq", "^IXIC", "NASDAQ"),
        ("dow", "^DJI", "Dow Jones"),
        ("aapl", "AAPL", "Apple"),
        ("nvda", "NVDA", "NVIDIA"),
        ("btc", "BTC-USD", "Bitcoin"),
    ]

    /// The six currency pairs shown on the Explore Currency Prices card (exact order).
    /// `invert` is true for AUDUSD=X because Yahoo quotes it as USD per AUD while the card
    /// shows USD/AUD (AUD per USD) like Frankfurter and Open ExchangeRate.
    public static let fxPairs: [(key: String, symbol: String, name: String, base: String, quote: String, invert: Bool)] = [
        ("eurusd", "EURUSD=X", "EUR/USD", "EUR", "USD", false),
        ("gbpusd", "GBPUSD=X", "GBP/USD", "GBP", "USD", false),
        ("usdjpy", "JPY=X", "USD/JPY", "USD", "JPY", false),
        ("usdchf", "CHF=X", "USD/CHF", "USD", "CHF", false),
        ("usdcad", "CAD=X", "USD/CAD", "USD", "CAD", false),
        ("usdaud", "AUDUSD=X", "USD/AUD", "USD", "AUD", true),
    ]

    public static let frankfurterBaseUrl = "https://api.frankfurter.dev/v1/"
    public static let openExchangeRateUrl = "https://open.er-api.com/v6/latest/USD"
    public static let coinGeckoUrl = "https://api.coingecko.com/api/v3/simple/price?ids=bitcoin&vs_currencies=usd&include_24hr_change=true"

    private let session: URLSession

    public init() {
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 15
        config.timeoutIntervalForResource = 30
        config.httpAdditionalHeaders = [
            "User-Agent": "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Solar/5.1 Safari/537.36",
            "Accept": "application/json,text/plain,*/*",
        ]
        self.session = URLSession(configuration: config)
    }

    public static func chartUrl(_ symbol: String) -> String {
        "https://query1.finance.yahoo.com/v8/finance/chart/\(urlEncode(symbol))?range=1d&interval=5m"
    }

    public static func quotePageUrl(_ symbol: String) -> String {
        "https://finance.yahoo.com/quote/\(urlEncode(symbol))"
    }

    public static func frankfurterSeriesUrl(fromUtc: Date, toUtc: Date) -> String {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.timeZone = TimeZone(identifier: "UTC")
        f.dateFormat = "yyyy-MM-dd"
        return frankfurterBaseUrl + f.string(from: fromUtc) + ".." + f.string(from: toUtc) + "?base=USD&symbols=EUR,GBP,JPY,CHF,CAD,AUD"
    }

    private static func urlEncode(_ s: String) -> String {
        s.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? s
    }

    private func get(_ urlString: String, timeout: TimeInterval) async -> Data? {
        guard let url = URL(string: urlString) else { return nil }
        var request = URLRequest(url: url)
        request.timeoutInterval = timeout
        request.setValue("application/json,text/plain,*/*", forHTTPHeaderField: "Accept")
        do {
            let (data, response) = try await session.data(for: request)
            guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) else { return nil }
            return data
        } catch {
            return nil
        }
    }

    /* ------------------------------------------------------------------ stocks */

    public func get() async -> MarketSnapshot {
        var snap = MarketSnapshot()
        snap.fetchedAt = Date()
        snap.live = false
        snap.source = MarketEngine.sourceName
        let tickers = MarketEngine.tickers
        var quotesByKey: [String: MarketQuote] = [:]
        await withTaskGroup(of: MarketQuote?.self) { group in
            for t in tickers {
                group.addTask { [self] in
                    guard let data = await get(MarketEngine.chartUrl(t.symbol), timeout: 9),
                          let json = String(data: data, encoding: .utf8) else { return nil }
                    return MarketEngine.parseChart(key: t.key, symbol: t.symbol, name: t.name, json: json)
                }
            }
            for await q in group {
                if let q = q { quotesByKey[q.key] = q }
            }
        }
        if quotesByKey["btc"] == nil {
            if let data = await get(MarketEngine.coinGeckoUrl, timeout: 7),
               let json = String(data: data, encoding: .utf8),
               let btc = MarketEngine.parseCoinGecko(key: "btc", symbol: "BTC-USD", name: "Bitcoin", json: json) {
                quotesByKey["btc"] = btc
            }
        }
        for t in tickers {
            if let q = quotesByKey[t.key] { snap.quotes.append(q) }
        }
        snap.live = !snap.quotes.isEmpty
        if !snap.live { snap.error = "Market data could not be reached right now." }
        snap.fetchedAt = Date()
        return snap
    }

    /// Parses one Yahoo Finance chart response into a MarketQuote (nil if unusable).
    public static func parseChart(key: String, symbol: String, name: String, json: String) -> MarketQuote? {
        guard let data = json.data(using: .utf8),
              let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let chart = root["chart"] as? [String: Any],
              let result = chart["result"] as? [[String: Any]],
              let r = result.first,
              let meta = r["meta"] as? [String: Any] else { return nil }

        var price = num(meta, "regularMarketPrice")
        var prev = num(meta, "chartPreviousClose")
        if prev <= 0 { prev = num(meta, "previousClose") }

        var spark: [Double] = []
        if let ind = r["indicators"] as? [String: Any],
           let q = ind["quote"] as? [[String: Any]],
           let q0 = q.first,
           let closes = q0["close"] as? [Any] {
            for c in closes {
                if let v = c as? NSNumber, v.doubleValue.isFinite {
                    spark.append(v.doubleValue)
                }
            }
        }
        if spark.isEmpty && price <= 0 { return nil }
        if price <= 0, let last = spark.last { price = last }
        if price <= 0 { return nil }
        if prev <= 0 { prev = spark.first ?? price }
        if spark.count < 2 { spark = [prev, price] }

        let unix = num(meta, "regularMarketTime")
        let quoteTime = unix > 0 ? Date(timeIntervalSince1970: unix) : Date()
        let currency = (meta["currency"] as? String) ?? "USD"
        return buildQuote(key: key, symbol: symbol, name: name, price: price, prev: prev,
                          spark: spark, quoteTime: quoteTime, currency: currency)
    }

    /// Parses the CoinGecko simple-price response for Bitcoin (price + 24h change).
    public static func parseCoinGecko(key: String, symbol: String, name: String, json: String) -> MarketQuote? {
        guard let data = json.data(using: .utf8),
              let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let btc = root["bitcoin"] as? [String: Any] else { return nil }
        let price = num(btc, "usd")
        if price <= 0 { return nil }
        let pct = num(btc, "usd_24h_change")
        let prev = pct != 0 ? price / (1.0 + pct / 100.0) : price
        // Two-point series (previous close → live price) — no fake intraday path when only the price is known.
        return buildQuote(key: key, symbol: symbol, name: name, price: price, prev: prev,
                          spark: [prev, price], quoteTime: Date(), currency: "USD")
    }

    private static func buildQuote(key: String, symbol: String, name: String, price: Double, prev: Double,
                                   spark: [Double], quoteTime: Date, currency: String) -> MarketQuote {
        let change = price - prev
        let pct = prev > 0 ? change / prev * 100.0 : 0
        var q = MarketQuote()
        q.key = key
        q.symbol = symbol
        q.name = name
        q.price = price
        q.previousClose = prev
        q.change = change
        q.changePercent = pct
        q.spark = spark
        q.quoteTime = quoteTime
        q.currency = currency
        q.quoteUrl = quotePageUrl(symbol)
        return q
    }

    /* ------------------------------------------------------------------ 6.0.0 — live Currency / FX */

    /// Fetches all six live currency pairs: Yahoo Finance primary, Frankfurter time-series
    /// fallback, Open ExchangeRate last resort. Never throws; offline returns live=false with an
    /// honest error and zero invented numbers.
    public func getFx() async -> FxSnapshot {
        var snap = FxSnapshot()
        snap.fetchedAt = Date()
        snap.live = false
        snap.source = MarketEngine.sourceName
        var byKey: [String: FxQuote] = [:]
        var used = Set<String>()
        let pairs = MarketEngine.fxPairs
        await withTaskGroup(of: FxQuote?.self) { group in
            for p in pairs {
                group.addTask { [self] in
                    guard let data = await get(MarketEngine.chartUrl(p.symbol), timeout: 9),
                          let json = String(data: data, encoding: .utf8) else { return nil }
                    return MarketEngine.parseFxYahoo(key: p.key, symbol: p.symbol, name: p.name,
                                                     baseCur: p.base, quoteCur: p.quote, invert: p.invert, json: json)
                }
            }
            for await q in group {
                if let q = q {
                    byKey[q.key] = q
                    used.insert("Yahoo Finance")
                }
            }
        }
        if byKey.count < pairs.count {
            let today = utcDate()
            let from = Calendar(identifier: .gregorian).date(byAdding: .day, value: -9, to: today) ?? today
            if let data = await get(MarketEngine.frankfurterSeriesUrl(fromUtc: from, toUtc: today), timeout: 8),
               let json = String(data: data, encoding: .utf8) {
                let fr = MarketEngine.parseFrankfurter(json)
                for q in fr.quotes where byKey[q.key] == nil {
                    byKey[q.key] = q
                    used.insert("Frankfurter")
                }
            }
        }
        if byKey.count < pairs.count {
            if let data = await get(MarketEngine.openExchangeRateUrl, timeout: 8),
               let json = String(data: data, encoding: .utf8) {
                let oe = MarketEngine.parseOpenExchangeRates(json)
                for q in oe.quotes where byKey[q.key] == nil {
                    byKey[q.key] = q
                    used.insert("Open ExchangeRate")
                }
            }
        }
        for p in pairs {
            if let q = byKey[p.key] { snap.quotes.append(q) }
        }
        snap.live = !snap.quotes.isEmpty
        let order = ["Yahoo Finance", "Frankfurter", "Open ExchangeRate"]
        let sources = order.filter { used.contains($0) }
        snap.source = sources.isEmpty ? MarketEngine.sourceName : sources.joined(separator: " · ")
        if !snap.live { snap.error = "Currency prices could not be reached right now." }
        snap.fetchedAt = Date()
        return snap
    }

    private static func utcDate() -> Date {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = TimeZone(identifier: "UTC") ?? .current
        let comps = cal.dateComponents([.year, .month, .day], from: Date())
        return cal.date(from: comps) ?? Date()
    }

    /// Parses one Yahoo Finance FX chart response into an FxQuote (nil if unusable).
    public static func parseFxYahoo(key: String, symbol: String, name: String, baseCur: String,
                                    quoteCur: String, invert: Bool, json: String) -> FxQuote? {
        guard let data = json.data(using: .utf8),
              let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let chart = root["chart"] as? [String: Any],
              let result = chart["result"] as? [[String: Any]],
              let r = result.first,
              let meta = r["meta"] as? [String: Any] else { return nil }

        var price = num(meta, "regularMarketPrice")
        var prev = num(meta, "chartPreviousClose")
        if prev <= 0 { prev = num(meta, "previousClose") }
        var spark: [Double] = []
        if let ind = r["indicators"] as? [String: Any],
           let q = ind["quote"] as? [[String: Any]],
           let q0 = q.first,
           let closes = q0["close"] as? [Any] {
            for c in closes {
                if let v = c as? NSNumber {
                    let d = v.doubleValue
                    if d.isFinite && d > 0 { spark.append(d) }
                }
            }
        }
        if price <= 0, let last = spark.last { price = last }
        if price <= 0 { return nil }
        if prev <= 0 { prev = spark.first ?? price }

        if invert {
            price = 1.0 / price
            prev = prev > 0 ? 1.0 / prev : price
            spark = spark.map { 1.0 / $0 }
        }
        if spark.count < 2 { spark = [prev, price] }

        let unix = num(meta, "regularMarketTime")
        let quoteTime = unix > 0 ? Date(timeIntervalSince1970: unix) : Date()
        return buildFxQuote(key: key, symbol: symbol, name: name, baseCur: baseCur, quoteCur: quoteCur,
                            price: price, prev: prev, spark: spark, quoteTime: quoteTime,
                            source: "Yahoo Finance", hasChange: nil)
    }

    /// Parses a Frankfurter time-series response (or flat latest response) into USD-based
    /// FX quotes: latest rate, previous business-day close and the daily sparkline.
    public static func parseFrankfurter(_ json: String) -> FxSnapshot {
        var snap = FxSnapshot()
        snap.fetchedAt = Date()
        snap.live = false
        snap.source = "Frankfurter"
        guard let data = json.data(using: .utf8),
              let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let ratesEl = root["rates"] as? [String: Any] else { return snap }
        let lastDate = root["end_date"] as? String

        // Is the rates object a date → rates map (time-series) or a flat currency → rate map?
        var isSeries = false
        for (_, value) in ratesEl {
            isSeries = value is [String: Any]
            break
        }
        var series: [String: [String: Double]] = [:]
        if isSeries {
            for (day, value) in ratesEl {
                guard let mapObj = value as? [String: Any] else { continue }
                var map: [String: Double] = [:]
                for (cur, v) in mapObj {
                    if let n = v as? NSNumber { map[cur] = n.doubleValue }
                }
                if !map.isEmpty { series[day] = map }
            }
        } else {
            var map: [String: Double] = [:]
            for (cur, v) in ratesEl {
                if let n = v as? NSNumber { map[cur] = n.doubleValue }
            }
            if map.isEmpty { return snap }
            let key = lastDate ?? dateKeyUTC()
            series[key] = map
        }
        if series.isEmpty { return snap }
        let dates = series.keys.sorted()
        let lastKey = (lastDate != nil && series[lastDate!] != nil) ? lastDate! : dates[dates.count - 1]
        let df = DateFormatter()
        df.locale = Locale(identifier: "en_US_POSIX")
        df.timeZone = TimeZone(identifier: "UTC")
        df.dateFormat = "yyyy-MM-dd"
        let quoteTime = df.date(from: lastKey) ?? Date()

        for p in fxPairs {
            // Frankfurter always reports X per 1 USD; convert to the pair's quote-per-base direction.
            var values: [Double] = []
            for dk in dates {
                guard let dayMap = series[dk] else { continue }
                var v = 0.0
                if tryConvertUsdRates(dayMap, pairKey: p.key, out: &v), v > 0 { values.append(v) }
            }
            if values.isEmpty { continue }
            let price = values[values.count - 1]
            let hasPrev = values.count >= 2
            let prev = hasPrev ? values[values.count - 2] : price
            let spark = values.count >= 2 ? values : []
            let q = buildFxQuote(key: p.key, symbol: p.symbol, name: p.name, baseCur: p.base, quoteCur: p.quote,
                                 price: price, prev: prev, spark: spark, quoteTime: quoteTime,
                                 source: "Frankfurter", hasChange: hasPrev)
            snap.quotes.append(q)
        }
        snap.live = !snap.quotes.isEmpty
        return snap
    }

    /// Parses an Open ExchangeRate latest response (base USD) as a last-resort honest
    /// quote list: current rates only, no invented previous close or change.
    public static func parseOpenExchangeRates(_ json: String) -> FxSnapshot {
        var snap = FxSnapshot()
        snap.fetchedAt = Date()
        snap.live = false
        snap.source = "Open ExchangeRate"
        guard let data = json.data(using: .utf8),
              let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return snap }
        if let result = root["result"] as? String, result.lowercased() != "success" { return snap }
        guard let ratesEl = root["rates"] as? [String: Any] else { return snap }
        var rates: [String: Double] = [:]
        for (cur, v) in ratesEl {
            if let n = v as? NSNumber { rates[cur] = n.doubleValue }
        }
        let unix = num(root, "time_last_update_unix")
        let quoteTime = unix > 0 ? Date(timeIntervalSince1970: unix) : Date()
        for p in fxPairs {
            var price = 0.0
            guard tryConvertUsdRates(rates, pairKey: p.key, out: &price), price > 0 else { continue }
            snap.quotes.append(buildFxQuote(key: p.key, symbol: p.symbol, name: p.name, baseCur: p.base,
                                            quoteCur: p.quote, price: price, prev: price, spark: [],
                                            quoteTime: quoteTime, source: "Open ExchangeRate", hasChange: false))
        }
        snap.live = !snap.quotes.isEmpty
        return snap
    }

    /// Converts a USD-based rate map (X per 1 USD) into the pair's quote-per-base value.
    public static func tryConvertUsdRates(_ usdRates: [String: Double], pairKey: String, out value: inout Double) -> Bool {
        value = 0
        func get(_ code: String) -> Double { usdRates[code] ?? 0 }
        switch pairKey.lowercased() {
        case "eurusd":
            let eur = get("EUR")
            value = eur > 0 ? 1.0 / eur : 0
            return value > 0
        case "gbpusd":
            let gbp = get("GBP")
            value = gbp > 0 ? 1.0 / gbp : 0
            return value > 0
        case "usdjpy": value = get("JPY"); return value > 0
        case "usdchf": value = get("CHF"); return value > 0
        case "usdcad": value = get("CAD"); return value > 0
        case "usdaud": value = get("AUD"); return value > 0
        default: return false
        }
    }

    private static func buildFxQuote(key: String, symbol: String, name: String, baseCur: String, quoteCur: String,
                                     price: Double, prev: Double, spark: [Double], quoteTime: Date,
                                     source: String, hasChange: Bool?) -> FxQuote {
        let has = hasChange ?? prev > 0
        let change = has ? price - prev : 0
        let pct = has && prev > 0 ? change / prev * 100.0 : 0
        var q = FxQuote()
        q.key = key
        q.symbol = symbol
        q.name = name
        q.base = baseCur
        q.quote = quoteCur
        q.price = price
        q.previousClose = prev
        q.change = change
        q.hasChange = has
        q.changePercent = pct
        q.spark = spark
        q.quoteTime = quoteTime
        q.source = source
        q.quoteUrl = quotePageUrl(symbol)
        return q
    }

    private static func dateKeyUTC() -> String {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.timeZone = TimeZone(identifier: "UTC")
        f.dateFormat = "yyyy-MM-dd"
        return f.string(from: Date())
    }

    /* ------------------------------------------------------------------ formatting */

    private static func formatNumber(_ value: Double, decimals: Int) -> String {
        let f = NumberFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.numberStyle = .decimal
        f.minimumFractionDigits = decimals
        f.maximumFractionDigits = decimals
        f.usesGroupingSeparator = true
        return f.string(from: NSNumber(value: value)) ?? String(format: "%.\(decimals)f", value)
    }

    /// 6.0.0 — FX price formatting: 4 decimals under 10 (1.0670), 2 decimals above (162.67).
    public static func fxPriceText(_ price: Double) -> String {
        let abs = Swift.abs(price)
        return formatNumber(price, decimals: abs >= 10 ? 2 : 4)
    }

    public static func fxChangePercentText(_ pct: Double) -> String {
        changePercentText(pct)
    }

    public static func priceText(_ price: Double) -> String {
        let abs = Swift.abs(price)
        return formatNumber(price, decimals: abs >= 1 ? 2 : 4)
    }

    public static func changeText(_ change: Double, _ pct: Double) -> String {
        let sign = change >= 0 ? "+" : "−"
        return "\(sign)\(formatNumber(Swift.abs(change), decimals: 2))  (\(sign)\(formatNumber(Swift.abs(pct), decimals: 2))%)"
    }

    public static func changePercentText(_ pct: Double) -> String {
        let sign = pct >= 0 ? "+" : "−"
        return "\(sign)\(formatNumber(Swift.abs(pct), decimals: 2))%"
    }

    /// Down-samples a sparkline series to at most `max` points (keeps the first and last point).
    public static func downsample(_ values: [Double], max: Int = 48) -> [Double] {
        if values.isEmpty { return [] }
        if values.count <= max || max < 2 { return values }
        var list: [Double] = []
        for i in 0..<max {
            let pos = Double(i) * Double(values.count - 1) / Double(max - 1)
            let idx = min(max(0, Int(pos.rounded())), values.count - 1)
            list.append(values[idx])
        }
        return list
    }

    private static func num(_ dict: [String: Any], _ key: String) -> Double {
        if let n = dict[key] as? NSNumber { return n.doubleValue }
        return 0
    }
}
