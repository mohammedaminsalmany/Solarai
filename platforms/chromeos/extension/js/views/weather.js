// Solar ChromeOS 1.0.0 — Weather view: live conditions, hourly chart (temperature / precipitation / wind),
// 7-day forecast and air quality inside a Material You hero card.
window.Solar = window.Solar || {}; Solar.Views = Solar.Views || {};

(function () {
  var U = Solar.U, S = Solar.Store;
  var W = {};
  var rootEl = null;
  var metric = 'temp';
  var expanded = true;
  var loading = false;
  var lastTry = 0;

  function T(k, v) { return U.t(k, v); }

  function render() {
    if (!rootEl) return;
    var snap = S.state.cache.weather;
    var body;
    if (!snap) {
      body = '<div class="cos-weather-hero"><div class="card"><div class="gl-skeleton" style="height:46px;width:34%"></div>' +
        '<div class="gl-skeleton" style="height:160px;margin-top:14px"></div>' +
        '<div class="gl-skeleton" style="height:64px;margin-top:12px"></div></div></div>';
    } else {
      body = '<div class="cos-weather-hero"><div class="card">' + Solar.Cards.weather(snap, {
        units: S.state.weather.units || 'F', metric: metric, showHead: true, refreshBtn: true, expandedDays: expanded, id: 'weather'
      }) + '</div></div>';
    }
    rootEl.innerHTML = '<div class="page">' +
      '<div class="page-head">' +
        '<div><h1 class="page-title">' + U.esc(T('wx.title')) + '</h1><div class="page-sub">' + U.esc(T('wx.sub')) + '</div></div>' +
        '<div class="head-actions"><button class="icon-btn" type="button" data-wx-refresh="1" title="' + U.esc(T('wx.refresh')) + '" aria-label="' + U.esc(T('wx.refresh')) + '">' + U.icon('i-refresh', 17) + '</button></div>' +
      '</div>' + body + '</div>';
    var snap2 = S.state.cache.weather;
    var chart = rootEl.querySelector('[data-wx-root="weather"] [data-wx-chart]');
    if (snap2 && chart) Solar.Cards.weatherHover(chart, snap2, S.state.weather.units || 'F', metric);
  }

  async function ensureWeather(force) {
    if (loading) return;
    loading = true; lastTry = Date.now();
    try {
      var place = S.state.weather;
      var snap = await Solar.Weather.fetchForPlace({ place: place.place, admin: place.admin, country: place.country, lat: place.lat, lon: place.lon });
      S.state.cache.weather = snap; S.state.cache.weatherAt = snap.fetchedAt;
      S.save();
    } catch (e) {}
    loading = false;
    if (Solar.App.view === 'weather') render();
    if (Solar.ChromeOS && Solar.ChromeOS.refreshGlance) Solar.ChromeOS.refreshGlance();
  }

  function changePlace() {
    Solar.UI.prompt(T('expl.changeCity'), S.state.weather.place || 'New York', T('ui.update'), async function (name) {
      try {
        var list = await Solar.Weather.geocode(name);
        if (!list.length) { U.notice(T('expl.cityNotFound', { name: name }), 'warn'); return; }
        var p = list[0];
        S.state.weather.place = p.name; S.state.weather.admin = p.admin1; S.state.weather.country = p.country;
        S.state.weather.lat = p.lat; S.state.weather.lon = p.lon;
        S.save();
        ensureWeather(true);
      } catch (e) { U.notice(T('expl.weatherUnreachable'), 'error'); }
    });
  }

  W.init = function (root) {
    rootEl = root;
    rootEl.addEventListener('click', function (e) {
      var act = e.target.closest('[data-act], [data-wx-refresh]');
      if (act) {
        var a = act.dataset.act || '';
        if (a === 'wx-refresh' || act.hasAttribute('data-wx-refresh')) { ensureWeather(true); return; }
        if (a === 'wx-place') { changePlace(); return; }
        if (a === 'wx-showall') { expanded = !expanded; render(); return; }
      }
      var mb = e.target.closest('[data-wx-metric]');
      if (mb) { metric = mb.dataset.wxMetric; render(); return; }
      var ub = e.target.closest('[data-wx-units] button');
      if (ub) { S.state.weather.units = ub.dataset.unit; S.save(); render(); return; }
    });
  };

  W.render = function () {
    if (!rootEl) return;
    render();
    var st = S.state;
    if ((!st.cache.weather || Date.now() - (st.cache.weatherAt || 0) > 5 * 60000) && !loading && Date.now() - lastTry > 10000) ensureWeather();
  };

  W.refresh = function () { if (!loading) ensureWeather(true); };

  Solar.Views.weather = W;
})();
