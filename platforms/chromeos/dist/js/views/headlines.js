// Solar ChromeOS 1.0.0 — Headlines view: Material You card grid of live headlines,
// category pill chips, live search filter, Ask Solar and Open actions.
window.Solar = window.Solar || {}; Solar.Views = Solar.Views || {};

(function () {
  var U = Solar.U, S = Solar.Store;
  var H = {};
  var rootEl = null;
  var cat = 'top';
  var query = '';
  var articles = [];
  var loading = false, loadedOnce = false, offline = false, liveFlag = false;
  var fetchedAt = 0;
  var visible = 24;
  var seq = 0;
  var lastTry = 0;

  function T(k, v) { return U.t(k, v); }

  function favBadge(a) {
    var d = a.domain || '';
    var tint = Solar.Cards.tintFor(d || a.publisher || '');
    var letter = String(a.publisher || d || '?').trim().charAt(0).toUpperCase() || '?';
    var img = d && Solar.Search && Solar.Search.faviconUrl
      ? '<img class="source-fav" src="' + U.esc(Solar.Search.faviconUrl(d)) + '" alt="" loading="lazy" referrerpolicy="no-referrer" data-hide-onerror="self"/>'
      : '';
    return '<span class="hl-fav" style="background:' + tint + '"><span class="fav-fb">' + U.esc(letter) + '</span>' + img + '</span>';
  }

  function askPrompt(a) {
    var title = String(a.title || '').trim();
    var src = a.publisher || a.domain || '';
    return 'Summarize this news story in a few clear points and explain why it matters: "' + title + '" (' + src + ') ' + a.url;
  }

  function shown() {
    var q = query.trim().toLowerCase();
    var list = articles.slice();
    if (q) list = list.filter(function (a) {
      return (a.title || '').toLowerCase().indexOf(q) >= 0 || (a.publisher || '').toLowerCase().indexOf(q) >= 0 || (a.snippet || '').toLowerCase().indexOf(q) >= 0;
    });
    return list.slice(0, visible);
  }

  function cardHtml(a, i) {
    var img = a.image && /^https?:\/\//i.test(a.image)
      ? '<span class="hl-thumb"><img loading="lazy" src="' + U.esc(a.image) + '" alt="" data-hide-onerror="parent"/></span>'
      : '';
    return '<article class="hl-card" data-hl-card="' + i + '" role="button" tabindex="0">' +
      '<div class="hl-top">' + favBadge(a) +
        '<span class="hl-src"><span class="hl-pub">' + U.esc(a.publisher || a.domain || '') + '</span>' +
        '<span class="hl-age">' + U.esc(U.androidTimeAgo(a.published)) + '</span></span>' + img + '</div>' +
      '<div class="hl-title">' + U.esc(a.title || '') + '</div>' +
      (a.snippet ? '<div class="hl-snip">' + U.esc(a.snippet) + '</div>' : '') +
      '<div class="hl-actions">' +
        '<button class="hl-ask" type="button" data-hl-ask="' + i + '">' + U.icon('i-wand', 14) + ' ' + U.esc(T('hl.askSolar')) + '</button>' +
        '<span class="hl-open">' + U.esc(T('hl.open')) + ' ' + U.icon('i-arrowUp', 12) + '</span>' +
      '</div>' +
    '</article>';
  }

  function chipsHtml() {
    return Solar.DATA.NEWS_CATEGORIES.map(function (c) {
      var key = 'news.cat' + ({ top: 'Top', world: 'World', technology: 'Tech', business: 'Business', science: 'Science', sports: 'Sports', health: 'Health', culture: 'Culture' }[c.key] || 'Top');
      return '<button class="cos-chip ' + (c.key === cat ? 'on' : '') + '" type="button" data-hl-cat="' + c.key + '">' + U.esc(T(key)) + '</button>';
    }).join('');
  }

  function skeletonHtml() {
    var out = '';
    for (var i = 0; i < 4; i++) out += '<div class="hl-card"><div class="gl-skeleton" style="height:16px;width:44%"></div><div class="gl-skeleton" style="height:18px;width:92%"></div><div class="gl-skeleton" style="height:12px;width:70%"></div></div>';
    return out;
  }

  function render() {
    if (!rootEl) return;
    var list = shown();
    var updTxt = fetchedAt ? U.clock(new Date(fetchedAt)) : U.clock(new Date());
    var body;
    if (loading && !loadedOnce) {
      body = skeletonHtml();
    } else if (!list.length) {
      body = '<div class="card"><div class="hist-empty">' + U.esc(T('hl.empty')) + '</div></div>';
    } else {
      body = list.map(cardHtml).join('');
    }
    var more = '';
    if (!loading && list.length) {
      more = '<div class="cos-load-more"><button class="btn" type="button" data-hl-more="1">' +
        U.esc(T(visible < articles.length ? 'hl.loadMore' : 'hl.refreshLatest')) + '</button></div>';
    }
    rootEl.innerHTML = '<div class="page">' +
      '<div class="page-head">' +
        '<div><h1 class="page-title">' + U.esc(T('hl.title')) + '</h1><div class="page-sub">' + U.esc(T('hl.sub')) + '</div></div>' +
        '<div class="head-actions"><button class="icon-btn" type="button" data-hl-refresh="1" title="' + U.esc(T('hl.refresh')) + '" aria-label="' + U.esc(T('hl.refresh')) + '">' + U.icon('i-refresh', 17) + '</button></div>' +
      '</div>' +
      '<div class="cos-chips" role="tablist" aria-label="Headlines categories">' + chipsHtml() + '</div>' +
      '<div class="cos-headlines-tools">' +
        '<label class="cos-search-box">' + U.icon('i-search', 17) +
          '<input id="hl-search-input" type="text" placeholder="' + U.esc(T('hl.searchPlaceholder')) + '" value="' + U.esc(query) + '" aria-label="' + U.esc(T('hl.searchPlaceholder')) + '" autocomplete="off"/>' +
        '</label>' +
        '<span class="cos-updated"><span class="live-chip ' + (liveFlag && !offline ? 'on' : 'saved') + '"><i class="dot"></i> ' +
          U.esc(offline ? T('hl.offline') : T('cards.liveUpdated', { t: updTxt })) + '</span></span>' +
      '</div>' +
      '<div class="cos-headlines-grid">' + body + '</div>' + more +
    '</div>';
    var inp = rootEl.querySelector('#hl-search-input');
    if (inp) {
      inp.addEventListener('input', function () {
        query = inp.value;
        var g = rootEl.querySelector('.cos-headlines-grid');
        var list2 = shown();
        if (g) g.innerHTML = list2.length ? list2.map(cardHtml).join('') : '<div class="card"><div class="hist-empty">' + U.esc(T('hl.empty')) + '</div></div>';
      });
    }
  }

  async function load(force) {
    var mySeq = ++seq;
    loading = true; lastTry = Date.now();
    if (!loadedOnce) render();
    try {
      var res = await Solar.News.fetchNews(cat, force !== false);
      if (mySeq !== seq) return;
      var list = (res && res.articles && res.articles.length) ? res.articles : Solar.News.getList(cat);
      articles = list.map(function (a, i) {
        return {
          id: a.id || ('h' + i), title: a.title || '', url: a.url || '',
          publisher: a.publisher || (a.domain ? Solar.News.publisherFromDomain(a.domain) : ''),
          domain: a.domain || (Solar.Search && Solar.Search.domainOf ? Solar.Search.domainOf(a.url) : ''),
          published: a.published || '', image: a.image || '', snippet: a.summary || a.snippet || ''
        };
      });
      fetchedAt = (res && res.fetchedAt) || Date.now();
      liveFlag = !!(res && res.live);
      offline = false;
      loadedOnce = true;
    } catch (e) {
      if (mySeq !== seq) return;
      articles = Solar.News.getList(cat).map(function (a) { return Object.assign({}, a, { snippet: a.summary || a.snippet || '' }); });
      offline = true; liveFlag = false; loadedOnce = true;
      fetchedAt = fetchedAt || Date.now();
    }
    loading = false;
    render();
  }

  H.init = function (root) {
    rootEl = root;
    rootEl.addEventListener('click', function (e) {
      var c = e.target.closest('[data-hl-cat]');
      if (c) {
        if (c.dataset.hlCat === cat) return;
        cat = c.dataset.hlCat; query = ''; visible = 24; loadedOnce = false;
        load(true);
        return;
      }
      var r = e.target.closest('[data-hl-refresh]');
      if (r) { load(true); return; }
      var ask = e.target.closest('[data-hl-ask]');
      if (ask) {
        e.stopPropagation();
        var a1 = shown()[parseInt(ask.dataset.hlAsk, 10)];
        if (a1) Solar.App.startChatWithPrompt(askPrompt(a1));
        return;
      }
      var more = e.target.closest('[data-hl-more]');
      if (more) {
        if (visible < articles.length) { visible += 24; render(); } else load(true);
        return;
      }
      var card = e.target.closest('[data-hl-card]');
      if (card) {
        var a2 = shown()[parseInt(card.dataset.hlCard, 10)];
        if (a2 && /^https?:\/\//i.test(a2.url)) window.open(a2.url, '_blank', 'noopener,noreferrer');
      }
    });
    rootEl.addEventListener('keydown', function (e) {
      if (e.key === 'Enter' && e.target && e.target.getAttribute && e.target.getAttribute('data-hl-card') != null) {
        var a = shown()[parseInt(e.target.getAttribute('data-hl-card'), 10)];
        if (a && /^https?:\/\//i.test(a.url)) window.open(a.url, '_blank', 'noopener,noreferrer');
      }
    });
  };

  H.render = function () {
    if (!rootEl) return;
    render();
    if (!loadedOnce && !loading) load(false);
    else if (loadedOnce && Date.now() - lastTry > 3 * 60000 && !loading) load(true);
  };

  H.refresh = function () { if (!loading) load(true); };
  H.getList = function () { return articles; };

  Solar.Views.headlines = H;
})();
