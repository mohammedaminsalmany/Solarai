// Solar ChromeOS 1.0.0 — Explore: Live Weather → Stock Market → Currency Prices → news cards
window.Solar = window.Solar || {}; Solar.Views = Solar.Views || {};

(function () {
  var U = Solar.U, S = Solar.Store;
  var E = {};
  var rootEl = null;
  var wxMetric = 'temp';
  var wxExpanded = false;
  var loading = { weather: false, market: false, fx: false, news: false };
  var lastTry = { weather: 0, market: 0, fx: 0, news: 0 };
  var searchOpen = false, query = '';
  var newsResult = null;
  function canTry(k) { return !loading[k] && Date.now() - lastTry[k] > 30000; }

  function cat() { return S.state.exploreCat || 'top'; }
  var CAT_KEYS = { top: 'news.catTop', world: 'news.catWorld', technology: 'news.catTech', business: 'news.catBusiness', science: 'news.catScience', sports: 'news.catSports', health: 'news.catHealth', culture: 'news.catCulture' };
  function catLabel(k) { return U.t(CAT_KEYS[k] || 'news.catTop'); }

  function weatherHtml() {
    var snap = S.state.cache.weather;
    if (!snap) {
      if (canTry('weather')) ensureWeather();
      return '<div class="card explore-loading"><div class="skeleton sk-temp"></div><div class="skeleton sk-line" style="width:40%"></div><div class="skeleton sk-line" style="width:70%"></div><div class="skeleton" style="height:150px;margin-top:14px"></div></div>';
    }
    return '<div class="card">' + Solar.Cards.weather(snap, {
      units: S.state.weather.units || 'F', metric: wxMetric, showHead: true, refreshBtn: true, expandedDays: wxExpanded, id: 'explore'
    }) + '</div>';
  }

  function marketHtml() {
    var snap = S.state.cache.market;
    if (!snap || !snap.quotes || !snap.quotes.length) {
      if (canTry('market')) ensureMarket();
      return '<div class="card explore-loading"><div class="skeleton sk-line" style="width:30%"></div><div class="skeleton" style="height:120px;margin-top:10px"></div></div>';
    }
    return '<div class="card">' + Solar.Cards.market(snap, { id: 'explore' }) + '</div>';
  }

  function fxHtml() {
    var snap = S.state.cache.fx;
    if (!snap || !snap.quotes || !snap.quotes.length) {
      if (canTry('fx')) ensureFx();
      return '<div class="card explore-loading"><div class="skeleton sk-line" style="width:34%"></div><div class="skeleton" style="height:120px;margin-top:10px"></div></div>';
    }
    return '<div class="card">' + Solar.Cards.fx(snap, { id: 'explore' }) + '</div>';
  }

  function newsList() {
    if (query.trim()) {
      var all = Solar.News.getList(cat()).concat(Solar.DATA.NEWS_FALLBACK || []);
      var q = query.trim().toLowerCase();
      var seen = {}, out = [];
      all.forEach(function (a) {
        if (out.length >= 14) return;
        if (seen[a.url]) return;
        if ((a.title || '').toLowerCase().indexOf(q) >= 0 || (a.publisher || '').toLowerCase().indexOf(q) >= 0) { seen[a.url] = 1; out.push(a); }
      });
      return out;
    }
    return Solar.News.getList(cat());
  }

  function newsHtml() {
    if (!S.state.cache.news || S.state.cache.newsCat !== cat()) {
      if (canTry('news')) ensureNews(false);
    }
    var list = newsList();
    var html = '';
    if (query.trim()) {
      html += '<div class="explore-search-results"><div class="pop-label" style="padding-left:2px">' + U.esc(U.t('expl.newsResults', { n: list.length })) + '</div>';
      if (!list.length) html += '<div class="hist-empty">' + U.esc(U.t('expl.noStoriesMatch', { q: query })) + '</div>';
      list.forEach(function (a) {
        html += '<a class="explore-result" href="' + U.esc(a.url) + '" target="_blank" rel="noopener noreferrer"><span class="er-title">' + U.esc(a.title) + '</span><span class="er-pub">' + U.esc(a.publisher) + ' · ' + U.timeShortAgo(a.published) + '</span></a>';
      });
      html += '</div>';
    }
    html += '<div class="news-row">' + list.slice(0, 16).map(function (a, i) { return Solar.Cards.newsCard(a, i); }).join('') + '</div>';
    return html;
  }

  function render() {
    if (!rootEl) return;
    var cats = Solar.DATA.NEWS_CATEGORIES.map(function (c) {
      return '<button class="pop-item ' + (c.key === cat() ? 'on' : '') + '" data-ex-cat="' + c.key + '">' + U.esc(catLabel(c.key)) + (c.key === cat() ? '<span class="check">' + U.icon('i-check', 15) + '</span>' : '') + '</button>';
    }).join('');
    E._catsHtml = cats;
    rootEl.innerHTML = '<div class="page">' +
      '<div class="page-head">' +
        '<div><h1 class="page-title">' + U.esc(U.t('expl.title')) + '</h1><div class="page-sub">' + U.esc(U.t('expl.pageSub')) + '</div></div>' +
        '<div class="head-actions">' +
          '<span class="search-pill ' + (searchOpen ? 'open' : '') + '" id="ex-search-pill">' +
            '<input id="ex-search-input" type="text" placeholder="' + U.esc(U.t('expl.searchPlaceholder')) + '" value="' + U.esc(query) + '" aria-label="' + U.esc(U.t('news.searchLabel')) + '" />' +
            '<button class="icon-btn" type="button" data-act="ex-search" title="' + U.esc(U.t('hist.search')) + '" aria-label="' + U.esc(U.t('hist.search')) + '">' + U.icon('i-search', 17) + '</button>' +
          '</span>' +
          '<button class="icon-btn" type="button" data-act="ex-cat" title="' + U.esc(U.t('expl.newsCategory')) + '" aria-label="' + U.esc(U.t('expl.newsCategory')) + '">' + U.icon('i-slider', 17) + '</button>' +
          '<button class="icon-btn" type="button" data-act="ex-refresh" title="' + U.esc(U.t('expl.refresh')) + '" aria-label="' + U.esc(U.t('expl.refresh')) + '">' + U.icon('i-refresh', 17) + '</button>' +
        '</div>' +
      '</div>' +
      weatherHtml() + marketHtml() + fxHtml() +
      '<div class="news-section">' + newsHtml() + '</div>' +
    '</div>';

    // bind weather hover
    var snap = S.state.cache.weather;
    var chart = rootEl.querySelector('[data-wx-root="explore"] [data-wx-chart]');
    if (snap && chart) Solar.Cards.weatherHover(chart, snap, S.state.weather.units || 'F', wxMetric);

    var si = rootEl.querySelector('#ex-search-input');
    if (si) {
      si.addEventListener('input', function () { query = si.value; var sc = rootEl.querySelector('#chat-scroll'); render(); var ni = rootEl.querySelector('#ex-search-input'); if (ni) { ni.focus(); ni.setSelectionRange(ni.value.length, ni.value.length); } });
      si.addEventListener('keydown', function (e) { if (e.key === 'Escape') { query = ''; searchOpen = false; render(); } });
      if (searchOpen && !query) setTimeout(function () { try { si.focus(); } catch (e) {} }, 0);
    }
  }

  function reload() { render(); }

  async function ensureWeather(force) {
    if (loading.weather) return;
    loading.weather = true; lastTry.weather = Date.now();
    try {
      var place = S.state.weather;
      var snap = await Solar.Weather.fetchForPlace({ place: place.place, admin: place.admin, country: place.country, lat: place.lat, lon: place.lon });
      S.state.cache.weather = snap; S.state.cache.weatherAt = snap.fetchedAt;
      S.save();
    } catch (e) {
      if (!S.state.cache.weather && S.state.weather.place) {
        // keep any previous snapshot; nothing else to do
      }
    }
    loading.weather = false;
    if (Solar.App.view === 'explore') reload();
  }

  async function ensureMarket(force) {
    if (loading.market) return;
    loading.market = true; lastTry.market = Date.now();
    try {
      var snap = await Solar.Markets.fetchStocks();
      if (snap.live) { S.state.cache.market = snap; S.state.cache.marketAt = snap.fetchedAt; S.save(); }
    } catch (e) {}
    loading.market = false;
    if (Solar.App.view === 'explore') reload();
  }

  async function ensureFx(force) {
    if (loading.fx) return;
    loading.fx = true; lastTry.fx = Date.now();
    try {
      var snap = await Solar.Markets.fetchFx();
      if (snap.live) { S.state.cache.fx = snap; S.state.cache.fxAt = snap.fetchedAt; S.save(); }
    } catch (e) {}
    loading.fx = false;
    if (Solar.App.view === 'explore') reload();
  }

  async function ensureNews(force) {
    if (loading.news) return;
    loading.news = true; lastTry.news = Date.now();
    try {
      var c = cat();
      var res = await Solar.News.fetchNews(c, !!force);
      S.state.cache.news = res.articles.slice(0, 24); S.state.cache.newsAt = res.fetchedAt; S.state.cache.newsCat = c;
      S.save();
    } catch (e) {}
    loading.news = false;
    if (Solar.App.view === 'explore') reload();
  }

  function isStale(at, ms) { return !at || Date.now() - at > (ms || 5 * 60000); }

  E.init = function (root) {
    rootEl = root;
    root.addEventListener('click', function (e) {
      var t = e.target;
      var act = t.closest('[data-act]');
      if (act) {
        var a = act.dataset.act;
        if (a === 'ex-search') {
          searchOpen = !searchOpen;
          if (!searchOpen) query = '';
          render();
          var inp = rootEl.querySelector('#ex-search-input');
          if (inp) inp.focus();
          return;
        }
        if (a === 'ex-cat') {
          Solar.UI.popover(act, E._catsHtml || '', { className: 'cat-pop' });
          var pop = document.querySelector('.popover');
          if (pop) pop.addEventListener('click', function (ev) {
            var b = ev.target.closest('[data-ex-cat]');
            if (!b) return;
            S.state.exploreCat = b.dataset.exCat; S.save();
            Solar.UI.closePopover();
            loading.news = false;
            ensureNews(true);
            render();
          });
          return;
        }
        if (a === 'ex-refresh') {
          ensureWeather(true); ensureMarket(true); ensureFx(true);
          loading.news = false; ensureNews(true);
          return;
        }
        if (a === 'wx-refresh') { ensureWeather(true); return; }
        if (a === 'wx-place') { changePlace(); return; }
        if (a === 'mk-refresh') { ensureMarket(true); return; }
        if (a === 'fx-refresh') { ensureFx(true); return; }
        if (a === 'wx-showall') { wxExpanded = !wxExpanded; render(); return; }
      }
      var mb = t.closest('[data-wx-metric]');
      if (mb) { wxMetric = mb.dataset.wxMetric; render(); return; }
      var ub = t.closest('[data-wx-units] button');
      if (ub) { S.state.weather.units = ub.dataset.unit; S.save(); render(); return; }
    });
  };

  function changePlace() {
    Solar.UI.prompt(U.t('expl.changeCity'), S.state.weather.place || 'New York', U.t('ui.update'), async function (name) {
      try {
        var list = await Solar.Weather.geocode(name);
        if (!list.length) { U.notice(U.t('expl.cityNotFound', { name: name }), 'warn'); return; }
        var p = list[0];
        S.state.weather.place = p.name; S.state.weather.admin = p.admin1; S.state.weather.country = p.country;
        S.state.weather.lat = p.lat; S.state.weather.lon = p.lon;
        S.save();
        loading.weather = false;
        ensureWeather(true);
      } catch (e) { U.notice(U.t('expl.weatherUnreachable'), 'error'); }
    });
  }

  E.render = function () {
    if (!rootEl) return;
    render();
    var st = S.state;
    if (st.weather && st.weather.lat != null && isStale(st.cache.weatherAt, 5 * 60000) && canTry('weather')) ensureWeather();
    if (isStale(st.cache.marketAt, 2 * 60000) && canTry('market')) ensureMarket();
    if (!st.cache.fx && canTry('fx')) ensureFx();
    if ((!st.cache.news || st.cache.newsCat !== cat()) && canTry('news')) ensureNews(false);
  };

  Solar.Views.explore = E;
})();
