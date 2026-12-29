// Solar Web 7.1.0 — shared card renderers: Weather, Stock Market, Currency Prices, News
window.Solar = window.Solar || {}; Solar.Views = Solar.Views || {};

(function () {
  var U = Solar.U;
  var Cards = {};

  // ============================================================ WEATHER
  function fmtHour(iso) {
    var m = /T(\d{2}):/.exec(iso || '');
    if (!m) return '';
    var h = parseInt(m[1], 10), ap = h >= 12 ? 'PM' : 'AM';
    h = h % 12; if (h === 0) h = 12;
    return h + ' ' + ap;
  }

  Cards.weatherSummary = function (snap, unit) {
    var cur = snap.current, days = snap.days || [];
    var w = Solar.DATA.weatherLabel(cur.code, cur.isDay);
    var wname = (Solar.I18n && Solar.I18n.wmo) ? Solar.I18n.wmo(w[0]) : w[0];
    if ((!Solar.I18n || Solar.I18n.lang === 'en') && wname) wname = wname.charAt(0).toLowerCase() + wname.slice(1);
    var tC = cur.tempC;
    var word = U.t(tC <= 0 ? 'cards.wordFreezing' : tC < 10 ? 'cards.wordCold' : tC < 18 ? 'cards.wordCool' : tC < 26 ? 'cards.wordMild' : tC < 32 ? 'cards.wordWarm' : 'cards.wordHot');
    var hi = days[0] ? Solar.Weather.tempUnitText(days[0].maxC, unit) : '';
    var lo = days[0] ? Solar.Weather.tempUnitText(days[0].minC, unit) : '';
    var tv = Solar.Weather.tempUnitText(tC, unit);
    if (hi) return U.t('cards.weatherNowHi', { w: wname, word: word, place: snap.place, t: tv, hi: hi, lo: lo });
    return U.t('cards.weatherNow', { w: wname, word: word, place: snap.place, t: tv });
  };

  function weatherChartSvg(snap, metric, unit) {
    var hours = snap.hours || [];
    if (hours.length < 2) return '<div class="wx-chart-empty">' + U.t('cards.hourlyUnavailable') + '</div>';
    var W = 900, H = 190, padL = 0, padR = 44, padT = 16, padB = 26;
    var vals = hours.map(function (h) {
      if (metric === 'precip') return h.precipProb || 0;
      if (metric === 'wind') return unit === 'C' ? h.windKmh : h.windKmh * 0.621371;
      return unit === 'C' ? h.tempC : h.tempC * 9 / 5 + 32;
    });
    var min = Math.min.apply(null, vals), max = Math.max.apply(null, vals);
    if (metric === 'precip') { min = 0; max = Math.max(100, max); }
    if (max - min < (metric === 'precip' ? 10 : 2)) { max = min + (metric === 'precip' ? 10 : 2); }
    var span = max - min;
    var innerW = W - padR, innerH = H - padT - padB;
    var step = innerW / (hours.length - 1);
    var pts = vals.map(function (v, i) { return [i * step, padT + innerH - ((v - min) / span) * innerH]; });

    var svg = '<svg class="wx-svg" viewBox="0 0 ' + W + ' ' + H + '" preserveAspectRatio="none" role="img" aria-label="' + U.esc(U.t('cards.hourlyChart', { m: U.t(metric === 'temp' ? 'cards.temperature' : metric === 'precip' ? 'cards.precipitation' : 'cards.wind') })) + '">';
    svg += '<defs>' +
      '<linearGradient id="wxg-temp" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#FF6D4D" stop-opacity=".28"/><stop offset="1" stop-color="#FF6D4D" stop-opacity="0"/></linearGradient>' +
      '<linearGradient id="wxg-precip" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#4C9AFF" stop-opacity=".85"/><stop offset="1" stop-color="#8FA8FF" stop-opacity=".35"/></linearGradient>' +
      '<linearGradient id="wxg-wind" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#3D9BFF" stop-opacity=".24"/><stop offset="1" stop-color="#3D9BFF" stop-opacity="0"/></linearGradient>' +
      '</defs>';
    // faint horizontal grid
    for (var g = 0; g <= 2; g++) {
      var gy = padT + innerH * g / 2;
      svg += '<line x1="0" y1="' + gy + '" x2="' + innerW + '" y2="' + gy + '" stroke="var(--chart-grid)" stroke-width="1"/>';
    }
    if (metric === 'precip') {
      var bw = Math.max(6, step * 0.42);
      hours.forEach(function (h, i) {
        var v = h.precipProb || 0;
        var bh = Math.max(2, (v / 100) * innerH);
        var x = i * step - bw / 2, y = padT + innerH - bh;
        svg += '<rect x="' + x.toFixed(1) + '" y="' + y.toFixed(1) + '" width="' + bw.toFixed(1) + '" height="' + bh.toFixed(1) + '" rx="' + Math.min(5, bw / 2).toFixed(1) + '" fill="url(#wxg-precip)"/>';
      });
    } else {
      var grad = metric === 'wind' ? 'wxg-wind' : 'wxg-temp';
      var stroke = metric === 'wind' ? '#3D9BFF' : '#FF6D4D';
      // Catmull-Rom spline
      var d = 'M' + pts[0][0].toFixed(1) + ' ' + pts[0][1].toFixed(1);
      for (var i = 0; i < pts.length - 1; i++) {
        var p0 = pts[i - 1] || pts[i], p1 = pts[i], p2 = pts[i + 1], p3 = pts[i + 2] || p2;
        var c1x = p1[0] + (p2[0] - p0[0]) / 6, c1y = p1[1] + (p2[1] - p0[1]) / 6;
        var c2x = p2[0] - (p3[0] - p1[0]) / 6, c2y = p2[1] - (p3[1] - p1[1]) / 6;
        d += ' C' + c1x.toFixed(1) + ' ' + c1y.toFixed(1) + ' ' + c2x.toFixed(1) + ' ' + c2y.toFixed(1) + ' ' + p2[0].toFixed(1) + ' ' + p2[1].toFixed(1);
      }
      var area = d + ' L' + innerW + ' ' + (padT + innerH) + ' L0 ' + (padT + innerH) + ' Z';
      svg += '<path d="' + area + '" fill="url(#' + grad + ')"/>';
      svg += '<path d="' + d + '" fill="none" stroke="' + stroke + '" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"/>';
      pts.forEach(function (p, i) {
        if (i % 1 === 0) svg += '<circle cx="' + p[0].toFixed(1) + '" cy="' + p[1].toFixed(1) + '" r="' + (i === 0 ? 3.6 : 2.6) + '" fill="' + stroke + '" stroke="var(--wx-dot-ring)" stroke-width="1.4"/>';
      });
    }
    // right-side min/max labels
    if (metric === 'precip') {
      svg += '<text x="' + (innerW + 8) + '" y="' + (padT + 10) + '" class="wx-axis">100%</text>';
      svg += '<text x="' + (innerW + 8) + '" y="' + (padT + innerH) + '" class="wx-axis">0%</text>';
    } else {
      var unitTxt = metric === 'temp' ? '°' + unit : (unit === 'C' ? ' km/h' : ' mph');
      svg += '<text x="' + (innerW + 8) + '" y="' + (padT + 8) + '" class="wx-axis">' + Math.round(max) + unitTxt + '</text>';
      svg += '<text x="' + (innerW + 8) + '" y="' + (padT + innerH) + '" class="wx-axis">' + Math.round(min) + unitTxt + '</text>';
    }
    // hover hit areas
    hours.forEach(function (h, i) {
      svg += '<rect class="wx-hit" data-wx-i="' + i + '" x="' + (i * step - step / 2).toFixed(1) + '" y="0" width="' + step.toFixed(1) + '" height="' + (H - padB) + '" fill="transparent"/>';
    });
    svg += '<line class="wx-hover-line" x1="0" y1="' + padT + '" x2="0" y2="' + (padT + innerH) + '" stroke="var(--faint)" stroke-width="1" stroke-dasharray="3 3" style="display:none"/>';
    svg += '<circle class="wx-hover-dot" cx="0" cy="0" r="5" fill="none" stroke="var(--coral)" stroke-width="2" style="display:none"/>';
    svg += '</svg>';
    // x-axis labels
    var labels = '<div class="wx-xaxis">';
    [0, 5, 9, 13, 17, 21].forEach(function (idx) {
      if (idx < hours.length) {
        labels += '<span style="left:' + ((idx * step) / W * 100).toFixed(2) + '%">' + (idx === 0 ? U.t('cards.now') : fmtHour(hours[idx].time)) + '</span>';
      }
    });
    labels += '</div>';
    return svg + labels;
  }
  Cards.weatherChartSvg = weatherChartSvg;
  Cards.fmtHour = fmtHour;

  // opts: { units, metric, compact, showHead, updatedLabel, expandedDays, id }
  Cards.weather = function (snap, opts) {
    opts = opts || {};
    var unit = opts.units || 'F';
    var metric = opts.metric || 'temp';
    var cur = snap.current || {}, days = snap.days || [], hours = snap.hours || [], air = snap.air || null;
    var wRaw = Solar.DATA.weatherLabel(cur.code || 0, cur.isDay);
    var w = [ (Solar.I18n && Solar.I18n.wmo) ? Solar.I18n.wmo(wRaw[0]) : wRaw[0], wRaw[1] ];
    var day0 = days[0] || { maxC: cur.tempC, minC: cur.tempC, precipProb: 0, uv: 0, sunrise: '', sunset: '' };
    var upd = snap.fetchedAt ? U.clock(new Date(snap.fetchedAt)) : U.clock(new Date());
    var live = snap.live !== false;
    var chip = '<span class="live-chip ' + (live ? 'on' : 'saved') + '"><i class="dot"></i> ' + U.esc(U.t(live ? 'cards.liveUpdated' : 'cards.savedUpdated', { t: upd })) + '</span>';
    var html = '<div class="wx" data-wx-root="' + U.esc(opts.id || 'explore') + '">';
    if (opts.showHead !== false) {
      html += '<div class="card-head"><div class="card-title">' + U.esc(U.t('cards.liveWeather')) + '</div>' + chip + (opts.refreshBtn === false ? '' : '<button class="icon-btn sm" data-act="wx-refresh" title="' + U.esc(U.t('cards.refreshWeather')) + '" aria-label="' + U.esc(U.t('cards.refreshWeather')) + '">' + U.icon('i-refresh', 15) + '</button>') + '</div>';
    }
    html += '<div class="wx-now">' +
      '<div class="wx-now-main">' + U.weatherGlyph(w[1], 34) +
        '<span class="wx-temp" data-wx-temp>' + Math.round(unit === 'C' ? cur.tempC : cur.tempC * 9 / 5 + 32) + '°</span>' +
        '<span class="wx-unit-toggle" data-wx-units><button class="' + (unit === 'C' ? 'on' : '') + '" data-unit="C">°C</button><button class="' + (unit === 'F' ? 'on' : '') + '" data-unit="F">°F</button></span>' +
      '</div>' +
      '<div class="wx-place" data-act="wx-place" title="' + U.esc(U.t('cards.changeCity')) + '">' + U.esc(snap.place || 'New York') + (snap.admin && snap.admin !== snap.place ? ', ' + U.esc(snap.admin) : '') + '</div>' +
      '<div class="wx-cond">' + U.esc(w[0]) + '</div>' +
      '<div class="wx-hl">' + U.esc(U.t('cards.highLowPrecip', { h: Solar.Weather.tempUnitText(day0.maxC, unit), l: Solar.Weather.tempUnitText(day0.minC, unit), p: Math.round(day0.precipProb || 0) })) + '</div>' +
    '</div>' +
    '<div class="wx-tabs" role="tablist">' +
      ['temp', 'precip', 'wind'].map(function (m) {
        var lbl = U.t(m === 'temp' ? 'cards.temperature' : m === 'precip' ? 'cards.precipitation' : 'cards.wind');
        return '<button class="wx-tab ' + (metric === m ? 'on' : '') + '" data-wx-metric="' + m + '">' + lbl + '</button>';
      }).join('') +
    '</div>' +
    '<div class="wx-chart" data-wx-chart>' + weatherChartSvg(snap, metric, unit) + '<div class="wx-tip" data-wx-tip></div></div>' +
    '<div class="wx-summary">' + U.esc(Cards.weatherSummary(snap, unit)) + '</div>';

    var windTxt = Solar.Weather.windText(cur.windKmh || 0, unit);
    var aqiTxt = air ? ('US AQI ' + Math.round(air.usAqi) + ' · ' + air.category) : '—';
    var stats = [
      [U.t('cards.feelsLike'), Solar.Weather.tempUnitText(cur.feelsC, unit)],
      [U.t('cards.humidity'), Math.round(cur.humidity || 0) + '%'],
      [U.t('cards.uvIndex'), (cur.uv != null ? Number(cur.uv).toFixed(1) : '—')],
      [U.t('cards.windWord'), windTxt],
      [U.t('cards.sunrise'), day0.sunrise || '—'],
      [U.t('cards.sunset'), day0.sunset || '—'],
      [U.t('cards.airQuality'), aqiTxt],
      ['PM2.5', air ? Number(air.pm25).toFixed(1) : '—']
    ];
    html += '<div class="wx-stats">' + stats.map(function (s) {
      return '<div class="wx-stat"><div class="wx-stat-k">' + s[0] + '</div><div class="wx-stat-v">' + U.esc(s[1]) + '</div></div>';
    }).join('') + '</div>';

    // 7-day forecast
    var allMin = Math.min.apply(null, days.map(function (d) { return d.minC; }));
    var allMax = Math.max.apply(null, days.map(function (d) { return d.maxC; }));
    var rangeSpan = (allMax - allMin) || 1;
    var showDays = opts.expandedDays ? days : days.slice(0, 4);
    html += '<div class="wx-days"><div class="wx-days-title">' + U.esc(U.t('cards.forecast7')) + '</div>';
    showDays.forEach(function (d, i) {
      var wwRaw = Solar.DATA.weatherLabel(d.code, true);
      var ww = [ (Solar.I18n && Solar.I18n.wmo) ? Solar.I18n.wmo(wwRaw[0]) : wwRaw[0], wwRaw[1] ];
      var left = ((d.minC - allMin) / rangeSpan) * 100, width = Math.max(8, ((d.maxC - d.minC) / rangeSpan) * 100);
      html += '<div class="wx-day">' +
        '<span class="wx-day-name">' + U.dayLabel(new Date(d.date + 'T12:00:00'), i) + '</span>' +
        '<span class="wx-day-ico">' + U.weatherGlyph(ww[1], 20) + '</span>' +
        '<span class="wx-day-prob">' + Math.round(d.precipProb || 0) + '%</span>' +
        '<span class="wx-day-bar"><i style="left:' + left.toFixed(1) + '%;width:' + Math.min(100 - left, width).toFixed(1) + '%"></i></span>' +
        '<span class="wx-day-temps">' + Math.round(unit === 'C' ? d.minC : d.minC * 9 / 5 + 32) + '° &nbsp;' + Math.round(unit === 'C' ? d.maxC : d.maxC * 9 / 5 + 32) + '°</span>' +
      '</div>';
    });
    if (days.length > 4) {
      html += '<button class="wx-showall" data-act="wx-showall">' + U.esc(U.t(opts.expandedDays ? 'cards.showFewerDays' : 'cards.showAllDays')) + '</button>';
    }
    html += '</div></div>';
    return html;
  };

  // ============================================================ STOCK MARKET
  Cards.market = function (snap, opts) {
    opts = opts || {};
    if (!snap || !snap.quotes) snap = { quotes: [], live: false, fetchedAt: Date.now() };
    var upd = snap.fetchedAt ? U.clock(new Date(snap.fetchedAt)) : '';
    var live = !!snap.live;
    var html = '<div class="mk" data-mk-root="' + U.esc(opts.id || 'explore') + '">';
    if (opts.showHead !== false) {
      html += '<div class="card-head"><div class="card-title">' + U.esc(U.t('cards.stockMarket')) + '</div>' +
        '<span class="live-chip ' + (live ? 'on' : 'saved') + '"><i class="dot"></i> ' + U.esc(live ? U.t('cards.liveUpdated', { t: upd || U.clock(new Date()) }) : U.t('cards.savedUpdated', { t: upd || U.clock(new Date()) })) + '</span>' +
        '<button class="icon-btn sm" data-act="mk-refresh" title="' + U.esc(U.t('cards.refreshMarket')) + '" aria-label="' + U.esc(U.t('cards.refreshMarket')) + '">' + U.icon('i-refresh', 15) + '</button></div>';
    }
    html += '<div class="mk-grid">';
    Solar.DATA.MARKET_TICKERS.forEach(function (t) {
      var q = snap.quotes.filter(function (x) { return x.key === t.key; })[0];
      if (!q) {
        html += '<div class="mk-tile empty"><div class="mk-top"><span class="mk-name">' + U.esc(t.name) + '</span><span class="mk-sym">' + U.esc(t.symbol) + '</span></div><div class="mk-price">—</div><div class="mk-spark"></div></div>';
        return;
      }
      var pct = Solar.Markets.changePct(q);
      var up = pct != null ? pct >= 0 : true;
      html += '<a class="mk-tile" href="' + U.esc(q.quoteUrl || t.google) + '" target="_blank" rel="noopener noreferrer">' +
        '<div class="mk-top"><span class="mk-name">' + U.esc(t.name) + '</span><span class="mk-sym">' + U.esc(t.symbol) + '</span></div>' +
        '<div class="mk-price">' + Solar.Markets.priceText(q.price) + '</div>' +
        (pct != null ? '<span class="chg ' + (up ? 'up' : 'down') + '">' + (up ? '▲' : '▼') + ' ' + (up ? '+' : '') + pct.toFixed(2) + '%</span>' : '<span class="chg flat">—</span>') +
        '<div class="mk-spark">' + (q.spark && q.spark.length > 1 ? U.sparkline(q.spark, { w: 250, h: 46, up: up }) : '') + '</div>' +
      '</a>';
    });
    html += '</div>';
    html += '<div class="card-foot">' + U.esc(U.t(live ? 'cards.quotesFoot' : 'cards.quotesFootSaved')) + '</div></div>';
    return html;
  };

  // ============================================================ CURRENCY PRICES (FX)
  Cards.fx = function (snap, opts) {
    opts = opts || {};
    if (!snap || !snap.quotes) snap = { quotes: [], live: false, fetchedAt: Date.now() };
    var upd = snap.fetchedAt ? U.clock(new Date(snap.fetchedAt)) : '';
    var live = !!snap.live;
    var html = '<div class="fx" data-fx-root="' + U.esc(opts.id || 'explore') + '">';
    if (opts.showHead !== false) {
      html += '<div class="card-head"><div class="card-title">' + U.esc(U.t('cards.currencyPrices')) + '</div>' +
        '<span class="live-chip ' + (live ? 'on' : 'saved') + '"><i class="dot"></i> ' + U.esc(live ? U.t('cards.liveUpdated', { t: upd || U.clock(new Date()) }) : U.t('cards.savedUpdated', { t: upd || U.clock(new Date()) })) + '</span>' +
        '<button class="icon-btn sm" data-act="fx-refresh" title="' + U.esc(U.t('cards.refreshCurrency')) + '" aria-label="' + U.esc(U.t('cards.refreshCurrency')) + '">' + U.icon('i-refresh', 15) + '</button></div>';
    }
    html += '<div class="fx-grid">';
    Solar.DATA.FX_PAIRS.forEach(function (p) {
      var q = snap.quotes.filter(function (x) { return x.key === p.key; })[0];
      if (!q) {
        html += '<div class="fx-tile empty"><div class="mk-top"><span class="mk-name">' + U.esc(p.name) + '</span><span class="mk-sym">' + U.esc(p.symbol) + '</span></div><div class="mk-price">—</div><div class="mk-note">' + U.esc(U.t('cards.latestUnavailable')) + '</div></div>';
        return;
      }
      var pct = q.hasChange === false ? null : Solar.Markets.changePct(q);
      var up = pct != null ? pct >= 0 : true;
      html += '<a class="fx-tile" href="' + U.esc(q.quoteUrl || p.google) + '" target="_blank" rel="noopener noreferrer">' +
        '<div class="mk-top"><span class="mk-name">' + U.esc(p.name) + '</span><span class="mk-sym">' + U.esc(p.symbol) + '</span></div>' +
        '<div class="mk-price">' + Solar.Markets.fxPriceText(q.price) + '</div>' +
        (pct != null ? '<span class="chg ' + (up ? 'up' : 'down') + '">' + (up ? '▲' : '▼') + ' ' + (up ? '+' : '') + pct.toFixed(2) + '%</span>' : '') +
        (q.spark && q.spark.length > 1 ? '<div class="mk-spark">' + U.sparkline(q.spark, { w: 250, h: 46, up: up }) + '</div>' : '<div class="mk-note">' + U.esc(U.t('cards.latestRate')) + '</div>') +
      '</a>';
    });
    html += '</div>';
    html += '<div class="card-foot">' + U.esc(U.t(live ? 'cards.fxFoot' : 'cards.fxFootSaved')) + '</div></div>';
    return html;
  };

  // ============================================================ NEWS CARD
  var TINTS = ['#FF6D4D', '#3D9BFF', '#7C5CFF', '#1E8E5A', '#E0A030', '#D14343', '#2B8A9E', '#B056C9'];
  Cards.tintFor = function (str) {
    var h = 0; str = String(str || '');
    for (var i = 0; i < str.length; i++) h = (h * 31 + str.charCodeAt(i)) >>> 0;
    return TINTS[h % TINTS.length];
  };

  Cards.newsCard = function (a, index) {
    var hasImg = a.image && /^https?:\/\//i.test(a.image);
    var img = hasImg ? '<img class="news-img-el" loading="lazy" src="' + U.esc(a.image) + '" alt="" onerror="this.style.display=\'none\'"/>' : '';
    var initial = (a.publisher || a.domain || '?').trim().charAt(0).toUpperCase();
    return '<a class="news-card" href="' + U.esc(a.url) + '" target="_blank" rel="noopener noreferrer" data-news-idx="' + index + '">' +
      '<div class="news-img" style="--tint:' + Cards.tintFor(a.domain || a.publisher) + '">' +
        img +
        '<span class="news-initial">' + U.esc(initial) + '</span>' +
        '<span class="news-badge"><i class="news-logo" style="--tint:' + Cards.tintFor(a.domain || a.publisher) + '">' + U.esc(initial) + '</i><span class="news-pub">' + U.esc(a.publisher || a.domain) + '</span><span class="news-age">' + U.timeShortAgo(a.published) + '</span></span>' +
      '</div>' +
      '<div class="news-title">' + U.esc(a.title) + '</div>' +
    '</a>';
  };

  Solar.Cards = Cards;
})();
