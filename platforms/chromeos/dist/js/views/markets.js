// Solar ChromeOS 1.0.0 — Markets view: live Stock Market + Currency Prices cards
// (tabular numerals, sparklines, soft Material You containers, zero data-source labels).
window.Solar = window.Solar || {}; Solar.Views = Solar.Views || {};

(function () {
  var U = Solar.U, S = Solar.Store;
  var M = {};
  var rootEl = null;
  var loading = { market: false, fx: false };
  var lastTry = { market: 0, fx: 0 };

  function T(k, v) { return U.t(k, v); }
  function canTry(k) { return !loading[k] && Date.now() - lastTry[k] > 15000; }

  function skeleton() {
    return '<div class="card"><div class="gl-skeleton" style="height:16px;width:30%"></div>' +
      '<div class="gl-skeleton" style="height:104px;margin-top:12px"></div>' +
      '<div class="gl-skeleton" style="height:104px;margin-top:10px"></div></div>';
  }

  function render() {
    if (!rootEl) return;
    var st = S.state;
    var mk = st.cache.market, fx = st.cache.fx;
    var html = '<div class="page">' +
      '<div class="page-head">' +
        '<div><h1 class="page-title">' + U.esc(T('mk.title')) + '</h1><div class="page-sub">' + U.esc(T('mk.sub')) + '</div></div>' +
        '<div class="head-actions"><button class="icon-btn" type="button" data-mk-refresh="1" title="' + U.esc(T('mk.refresh')) + '" aria-label="' + U.esc(T('mk.refresh')) + '">' + U.icon('i-refresh', 17) + '</button></div>' +
      '</div>' +
      (mk && mk.quotes && mk.quotes.length ? Solar.Cards.market(mk, { id: 'markets' }) : skeleton()) +
      (fx && fx.quotes && fx.quotes.length ? Solar.Cards.fx(fx, { id: 'markets' }) : skeleton()) +
    '</div>';
    rootEl.innerHTML = html;
  }

  async function ensureMarket(force) {
    if (loading.market) return;
    loading.market = true; lastTry.market = Date.now();
    try {
      var snap = await Solar.Markets.fetchStocks();
      if (snap.live) { S.state.cache.market = snap; S.state.cache.marketAt = snap.fetchedAt; S.save(); }
    } catch (e) {}
    loading.market = false;
    if (Solar.App.view === 'markets') render();
    if (Solar.ChromeOS && Solar.ChromeOS.refreshGlance) Solar.ChromeOS.refreshGlance();
  }

  async function ensureFx(force) {
    if (loading.fx) return;
    loading.fx = true; lastTry.fx = Date.now();
    try {
      var snap = await Solar.Markets.fetchFx();
      if (snap.live) { S.state.cache.fx = snap; S.state.cache.fxAt = snap.fetchedAt; S.save(); }
    } catch (e) {}
    loading.fx = false;
    if (Solar.App.view === 'markets') render();
  }

  M.init = function (root) {
    rootEl = root;
    rootEl.addEventListener('click', function (e) {
      var act = e.target.closest('[data-act], [data-mk-refresh]');
      if (!act) return;
      var a = act.dataset.act || '';
      if (a === 'mk-refresh' || act.hasAttribute('data-mk-refresh')) { ensureMarket(true); return; }
      if (a === 'fx-refresh') { ensureFx(true); return; }
    });
  };

  M.render = function () {
    if (!rootEl) return;
    render();
    var st = S.state;
    if ((!st.cache.market || Date.now() - (st.cache.marketAt || 0) > 120000) && canTry('market')) ensureMarket();
    if ((!st.cache.fx || Date.now() - (st.cache.fxAt || 0) > 300000) && canTry('fx')) ensureFx();
  };

  M.refresh = function () {
    if (canTry('market')) ensureMarket(true);
    if (canTry('fx')) ensureFx(true);
  };

  Solar.Views.markets = M;
})();
