// Solar Web 6.8.0 — live Stock Market & Currency Prices (CORS-verified routes, no provider names in UI)
window.Solar = window.Solar || {};

(function () {
  var M = {};

  function timeoutFetch(url, ms, opts) {
    var ctrl = new AbortController();
    var to = setTimeout(function () { ctrl.abort(); }, ms || 15000);
    opts = opts || {};
    opts.signal = ctrl.signal;
    return fetch(url, opts).finally(function () { clearTimeout(to); });
  }

  // ---- quote chart via a CORS-enabled public relay (raw JSON, no provider names in UI) ----
  function yahooChartUrl(symbol) {
    return 'https://query1.finance.yahoo.com/v8/finance/chart/' + encodeURIComponent(symbol) + '?range=1d&interval=5m';
  }

  function extractJson(text) {
    var i = text.indexOf('{"chart"');
    if (i < 0) i = text.indexOf('{');
    if (i < 0) return null;
    var body = text.slice(i);
    try { return JSON.parse(body); } catch (e) {}
    var end = body.lastIndexOf('}');
    if (end > 0) { try { return JSON.parse(body.slice(0, end + 1)); } catch (e2) {} }
    return null;
  }

  function parseYahooChart(json) {
    try {
      var r = json.chart && json.chart.result && json.chart.result[0];
      if (!r || !r.meta) return null;
      var price = r.meta.regularMarketPrice, prev = r.meta.chartPreviousClose || r.meta.previousClose || 0;
      if (!(price > 0)) return null;
      var closes = [];
      var q = r.indicators && r.indicators.quote && r.indicators.quote[0] && r.indicators.quote[0].close;
      if (Array.isArray(q)) closes = q.filter(function (v) { return typeof v === 'number' && isFinite(v); });
      return { price: price, prev: prev, spark: closes };
    } catch (e) { return null; }
  }

  async function fetchChartViaReader(symbol, ms) {
    var res = await timeoutFetch('https://proxy.cors.dev/' + yahooChartUrl(symbol), ms || 14000, { headers: { 'Accept': 'application/json' } });
    if (!res.ok) throw new Error('reader ' + res.status);
    var text = await res.text();
    var json = extractJson(text);
    if (!json) throw new Error('reader parse');
    var p = parseYahooChart(json);
    if (!p) throw new Error('reader empty');
    return p;
  }

  async function fetchBtcCoinGecko() {
    var res = await timeoutFetch('https://api.coingecko.com/api/v3/simple/price?ids=bitcoin&vs_currencies=usd&include_24hr_change=true', 12000, { headers: { 'Accept': 'application/json' } });
    if (!res.ok) throw new Error('cg ' + res.status);
    var j = await res.json();
    var p = j.bitcoin && j.bitcoin.usd;
    if (!(p > 0)) throw new Error('cg empty');
    var pct = j.bitcoin.usd_24h_change || 0;
    return { price: p, prev: p / (1 + pct / 100), spark: [p / (1 + pct / 100), p], changePct: pct };
  }

  async function fetchBtcSpark() {
    // short 1-day sparkline for Bitcoin (CoinGecko market chart)
    try {
      var res = await timeoutFetch('https://api.coingecko.com/api/v3/coins/bitcoin/market_chart?vs_currency=usd&days=1', 12000, { headers: { 'Accept': 'application/json' } });
      if (!res.ok) return null;
      var j = await res.json();
      var prices = (j.prices || []).map(function (p) { return p[1]; });
      return prices.length > 4 ? prices.filter(function (_, i) { return i % Math.ceil(prices.length / 48) === 0; }) : null;
    } catch (e) { return null; }
  }

  async function fetchAaplFallback() {
    var res = await timeoutFetch('https://api.marketdata.app/v1/stocks/quotes/AAPL/', 10000, { headers: { 'Accept': 'application/json' } });
    if (res.status > 299) throw new Error('md ' + res.status);
    var j = await res.json();
    var p = j.last && j.last[0];
    if (!(p > 0)) throw new Error('md empty');
    var pct = (j.changepct && j.changepct[0] || 0) * 100;
    return { price: p, prev: p - (j.change && j.change[0] || 0), spark: [], changePct: pct };
  }

  M.fetchStocks = async function () {
    var tickers = Solar.DATA.MARKET_TICKERS;
    var quotes = [];
    var live = 0;
    var results = await Promise.all(tickers.map(async function (t) {
      try {
        if (t.key === 'btc') {
          try {
            var cg = await fetchBtcCoinGecko();
            if (cg && cg.price) {
              var spark = await fetchBtcSpark();
              if (spark) cg.spark = spark;
              return { key: t.key, symbol: t.symbol, name: t.name, price: cg.price, prev: cg.prev, spark: cg.spark, quoteUrl: t.google, live: true };
            }
          } catch (e) {}
        }
        var chart = await fetchChartViaReader(t.symbol, 14000);
        return { key: t.key, symbol: t.symbol, name: t.name, price: chart.price, prev: chart.prev, spark: chart.spark, quoteUrl: t.google, live: true };
      } catch (e) {
        if (t.key === 'aapl') {
          try {
            var fb = await fetchAaplFallback();
            return { key: t.key, symbol: t.symbol, name: t.name, price: fb.price, prev: fb.prev, spark: fb.spark, quoteUrl: t.google, live: true };
          } catch (e2) {}
        }
        return null;
      }
    }));
    results.forEach(function (q) { if (q) { quotes.push(q); live++; } });
    // keep canonical order
    quotes.sort(function (a, b) { return tickers.findIndex(function (t) { return t.key === a.key; }) - tickers.findIndex(function (t) { return t.key === b.key; }); });
    return { quotes: quotes, live: live > 0, fetchedAt: Date.now() };
  };

  // ---- Currency Prices (FX) ----
  function isoDate(d) {
    return d.getFullYear() + '-' + Solar.U.pad2(d.getMonth() + 1) + '-' + Solar.U.pad2(d.getDate());
  }

  function convertUsdRates(rates, key) {
    var g = function (c) { return rates[c] || 0; };
    switch (key) {
      case 'eurusd': return g('EUR') > 0 ? 1 / g('EUR') : 0;
      case 'gbpusd': return g('GBP') > 0 ? 1 / g('GBP') : 0;
      case 'usdjpy': return g('JPY');
      case 'usdchf': return g('CHF');
      case 'usdcad': return g('CAD');
      case 'usdaud': return g('AUD');
      default: return 0;
    }
  }

  M.parseFrankfurterSeries = function (j) {
    var ratesObj = j && j.rates;
    if (!ratesObj) return null;
    var dates = Object.keys(ratesObj).sort();
    if (!dates.length) return null;
    var quotes = [];
    Solar.DATA.FX_PAIRS.forEach(function (p) {
      var vals = [];
      dates.forEach(function (d) {
        var v = convertUsdRates(ratesObj[d] || {}, p.key);
        if (v > 0) vals.push(v);
      });
      if (!vals.length) return;
      var price = vals[vals.length - 1];
      var hasPrev = vals.length >= 2;
      var prev = hasPrev ? vals[vals.length - 2] : price;
      quotes.push({ key: p.key, symbol: p.symbol, name: p.name, price: price, prev: prev, hasChange: hasPrev, spark: vals.length >= 2 ? vals : [], quoteUrl: p.google, live: true });
    });
    return quotes.length ? { quotes: quotes, live: true, fetchedAt: Date.now() } : null;
  };

  M.parseOpenErApi = function (j) {
    if (!j || !j.rates) return null;
    var quotes = [];
    Solar.DATA.FX_PAIRS.forEach(function (p) {
      var price = convertUsdRates(j.rates, p.key);
      if (!(price > 0)) return;
      quotes.push({ key: p.key, symbol: p.symbol, name: p.name, price: price, prev: price, hasChange: false, spark: [], quoteUrl: p.google, live: true });
    });
    return quotes.length ? { quotes: quotes, live: true, fetchedAt: Date.now() } : null;
  };

  M.fetchFx = async function () {
    var end = new Date();
    var start = new Date(end.getTime() - 12 * 86400000);
    try {
      var url = 'https://api.frankfurter.dev/v1/' + isoDate(start) + '..' + isoDate(end) + '?base=USD&symbols=EUR,GBP,JPY,CHF,CAD,AUD';
      var res = await timeoutFetch(url, 15000, { headers: { 'Accept': 'application/json' } });
      if (res.ok) {
        var j = await res.json();
        var parsed = M.parseFrankfurterSeries(j);
        if (parsed) return parsed;
      }
    } catch (e) {}
    try {
      var res2 = await timeoutFetch('https://open.er-api.com/v6/latest/USD', 15000, { headers: { 'Accept': 'application/json' } });
      if (res2.ok) {
        var j2 = await res2.json();
        var parsed2 = M.parseOpenErApi(j2);
        if (parsed2) return parsed2;
      }
    } catch (e2) {}
    return { quotes: [], live: false, fetchedAt: Date.now() };
  };

  M.fxPriceText = function (price) {
    if (!(price > 0)) return '—';
    var abs = Math.abs(price);
    return price.toLocaleString('en-US', { minimumFractionDigits: abs >= 10 ? 2 : 4, maximumFractionDigits: abs >= 10 ? 2 : 4 });
  };

  M.priceText = function (price) {
    if (!(price > 0)) return '—';
    return price.toLocaleString('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
  };

  M.changePct = function (q) {
    if (!q || !(q.prev > 0)) return null;
    return (q.price - q.prev) / q.prev * 100;
  };

  Solar.Markets = M;
})();
