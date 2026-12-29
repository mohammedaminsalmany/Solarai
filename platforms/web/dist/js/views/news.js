// Solar Web 7.1.0 — Mobile News tab: exact Solar for Android 3.4.7 News screen (NewsScreen.kt / 3.4.4)
// Header (News + refresh) · worldwide search · 8 category chips · 5 shimmer skeleton cards ·
// article cards (favicon + publisher pill + time + 46 dp thumbnail + title + 1–2 line summary +
// Ask Solar pill + Read in Solar) · Load more footer · sleep-pose empty state.
window.Solar = window.Solar || {}; Solar.Views = Solar.Views || {};

(function () {
  var U = Solar.U;
  var V = {};
  var rootEl = null;
  var cat = 'top';
  var query = '', submitted = '';
  var articles = [];
  var loading = false, loadedOnce = false, offline = false;
  var visibleCount = 24;
  var seq = 0;
  var searchMode = false;

  var CATS = [
    { id: 'top', key: 'news.catTop' },
    { id: 'world', key: 'news.catWorld' },
    { id: 'technology', key: 'news.catTech' },
    { id: 'business', key: 'news.catBusiness' },
    { id: 'science', key: 'news.catScience' },
    { id: 'sports', key: 'news.catSports' },
    { id: 'health', key: 'news.catHealth' },
    { id: 'culture', key: 'news.catCulture' }
  ];

  function favBadge(domain, publisher, cls) {
    var d = domain || '';
    var tint = Solar.Cards.tintFor(d || publisher || '');
    var letter = String(publisher || d || '?').trim().charAt(0).toUpperCase() || '?';
    var img = d && Solar.Search && Solar.Search.faviconUrl
      ? '<img class="source-fav" src="' + U.esc(Solar.Search.faviconUrl(d)) + '" alt="" loading="lazy" referrerpolicy="no-referrer" onerror="this.style.display=\'none\'"/>'
      : '';
    return '<span class="' + cls + '" style="background:' + tint + '"><span class="fav-fb">' + U.esc(letter) + '</span>' + img + '</span>';
  }

  function askPrompt(a) {
    var title = String(a.title || '').trim();
    var src = a.publisher || a.domain || '';
    return 'Summarize this news story in a few clear points and explain why it matters: "' + title + '" (' + src + ') ' + a.url;
  }

  function cardHtml(a, i) {
    var img = a.image && /^https?:\/\//i.test(a.image)
      ? '<img loading="lazy" src="' + U.esc(a.image) + '" alt="" onerror="this.style.display=\'none\'"/>'
      : '';
    var rel = U.androidTimeAgo(a.published);
    return '<article class="news-card2" data-ncard="' + i + '" role="button" tabindex="0">' +
      '<div class="nc-top">' +
        '<span class="nc-src">' + favBadge(a.domain, a.publisher, 'fav') + '<span class="nc-name">' + U.esc(a.publisher || a.domain || U.t('news.title')) + '</span></span>' +
        (rel ? '<span class="nc-time">' + U.esc(rel) + '</span>' : '') +
        '<span class="nc-thumb">' + img + favBadge(a.domain, a.publisher, 'fav') + '</span>' +
      '</div>' +
      '<div class="nc-title">' + U.esc(a.title || '') + '</div>' +
      (a.snippet ? '<div class="nc-snip">' + U.esc(a.snippet) + '</div>' : '') +
      '<div class="nc-actions">' +
        '<button class="nc-ask" type="button" data-nask="' + i + '" aria-label="' + U.esc(U.t('news.askAbout')) + '">' + U.icon('k-chat_round_plus_linear', 14) + U.esc(U.t('news.askSolar')) + '</button>' +
        '<span class="nc-read">' + U.icon('k-globe_linear', 14) + U.esc(U.t('news.readInSolar')) + '</span>' +
      '</div>' +
    '</article>';
  }

  function skeletonHtml(i) {
    return '<div class="nc-skel" data-nskel="' + i + '">' +
      '<div class="sk-row"><span class="sk sk-pill1"></span><span class="sk sk-pill2"></span><span class="sk sk-thumb"></span></div>' +
      '<div class="sk sk-l1"></div><div class="sk sk-l2"></div><div class="sk sk-l3"></div>' +
    '</div>';
  }

  function shownList() {
    var list = articles.slice();
    if (query && query !== submitted) {
      var q = query.trim().toLowerCase();
      list = list.filter(function (a) {
        return (a.title || '').toLowerCase().indexOf(q) >= 0 || (a.publisher || '').toLowerCase().indexOf(q) >= 0 || (a.snippet || '').toLowerCase().indexOf(q) >= 0;
      });
    }
    return list.slice(0, visibleCount);
  }

  function subtitleText() {
    if (loading) return U.t('news.subFetching');
    if (submitted) return U.t('news.subSearch');
    return U.t('news.subDaily');
  }

  function headHtml() {
    var chips = CATS.map(function (c) {
      return '<button class="news-chip ' + (c.id === cat ? 'on' : '') + '" type="button" data-ncat="' + c.id + '">' + U.esc(U.t(c.key)) + '</button>';
    }).join('');
    return '<header class="m-head news-head">' +
      '<div class="m-title-row">' +
        '<div class="m-title-col"><h1 class="m-title">' + U.esc(U.t('news.title')) + '</h1><div class="m-sub" id="news-sub">' + U.esc(subtitleText()) + '</div></div>' +
        '<button class="m-circle-btn' + (loading ? ' spin' : '') + '" type="button" data-nact="refresh" aria-label="' + U.esc(U.t('news.refreshLabel')) + '" title="' + U.esc(U.t('news.refreshLabel')) + '">' + U.icon('k-refresh_linear', 20) + '</button>' +
      '</div>' +
      '<div class="news-search' + (query ? ' has-q' : '') + '">' +
        '<span class="ns-ico">' + U.icon('k-magnifier_linear', 17) + '</span>' +
        '<input id="news-search-input" type="text" placeholder="' + U.esc(U.t('news.searchPlaceholder')) + '" value="' + U.esc(query) + '" aria-label="' + U.esc(U.t('news.searchLabel')) + '" autocomplete="off"/>' +
        (query ? '<button class="ns-clear" type="button" data-nact="clear-search" aria-label="' + U.esc(U.t('news.clearSearch')) + '">' + U.icon('k-close_linear', 14) + '</button>' : '') +
        '<button class="ns-go" type="button" data-nact="search" aria-label="' + U.esc(U.t('news.searchLabel')) + '">' + U.icon('k-magnifier_linear', 16) + '</button>' +
      '</div>' +
      '<div class="news-chips">' + chips + '</div>' +
    '</header>';
  }

  function bodyHtml() {
    if (loading && !loadedOnce) {
      var sk = '';
      for (var i = 0; i < 5; i++) sk += skeletonHtml(i);
      return sk;
    }
    if (loading) {
      var sk2 = '';
      for (var j = 0; j < 5; j++) sk2 += skeletonHtml(j);
      return sk2;
    }
    var list = shownList();
    if (!list.length) {
      var t1 = offline ? U.t('news.noConn') : (submitted ? U.t('news.noMatch', { q: submitted }) : U.t('news.noStories'));
      var t2 = offline ? U.t('news.offlineHint') : U.t('news.refreshHint');
      return '<div class="nc-empty">' +
        '<img src="' + Solar.pose('sleep') + '" alt="' + U.esc(U.t('tasks.solarResting')) + '"/>' +
        '<div class="t1">' + U.esc(t1) + '</div>' +
        '<div class="t2">' + U.esc(t2) + '</div>' +
        '<button class="btn-refresh" type="button" data-nact="refresh">' + U.esc(U.t('news.refresh')) + '</button>' +
      '</div>';
    }
    var html = offline ? '<div class="nc-offline">' + U.esc(U.t('news.offlineSaved')) + '</div>' : '';
    list.forEach(function (a, i) { html += cardHtml(a, i); });
    var moreInPool = visibleCount < articles.length;
    var label = U.t(moreInPool ? 'news.loadMore' : 'news.refreshLatest');
    html += '<div class="nc-load"><button type="button" data-nact="loadmore">' + label + '</button></div>';
    return html;
  }

  function paintScroll() {
    var sc = rootEl.querySelector('.m-scroll');
    var top = sc ? sc.scrollTop : 0;
    rootEl.innerHTML = '<div class="m-page"><div class="m-scroll">' + headHtml() + '<div class="m-body news-body" id="news-body">' + bodyHtml() + '</div></div></div>';
    var inp = rootEl.querySelector('#news-search-input');
    if (inp) {
      inp.addEventListener('input', function () {
        query = inp.value;
        // light-weight live filter — rebuild body only on typing (keeps input focus)
        var body = rootEl.querySelector('#news-body');
        if (body) body.innerHTML = bodyHtml();
        var srch = rootEl.querySelector('.news-search');
        if (srch) srch.classList.toggle('has-q', !!query);
        var sb = rootEl.querySelector('#news-sub');
        if (sb) sb.textContent = subtitleText();
      });
      inp.addEventListener('keydown', function (e) {
        if (e.key === 'Enter') { e.preventDefault(); submitSearch(); }
        if (e.key === 'Escape') { query = ''; submitted = ''; paintScroll(); }
      });
    }
    var sc2 = rootEl.querySelector('.m-scroll');
    if (sc2) sc2.scrollTop = top;
  }

  function paintBody() {
    var body = rootEl.querySelector('#news-body');
    if (body) body.innerHTML = bodyHtml();
    var sb = rootEl.querySelector('#news-sub');
    if (sb) sb.textContent = subtitleText();
  }

  async function load(reset, force) {
    var mySeq = ++seq;
    if (reset) {
      loading = true;
      offline = false;
      loadedOnce = false;
      visibleCount = 24;
      paintScroll();
    }
    try {
      var res = await Solar.News.fetchNews(cat, force !== false);
      if (mySeq !== seq) return;
      var list = (res && res.articles && res.articles.length) ? res.articles : Solar.News.getList(cat);
      articles = list.map(function (a, i) {
        return {
          id: a.id || ('n' + i), title: a.title || '', url: a.url || '',
          publisher: a.publisher || (a.domain ? Solar.News.publisherFromDomain(a.domain) : U.t('news.title')),
          domain: a.domain || (Solar.Search && Solar.Search.domainOf ? Solar.Search.domainOf(a.url) : ''),
          published: a.published || '', image: a.image || '', snippet: a.summary || a.snippet || ''
        };
      });
      searchMode = false;
      offline = false;
    } catch (e) {
      if (mySeq !== seq) return;
      articles = Solar.News.getList(cat).map(function (a) { return Object.assign({}, a, { snippet: a.summary || a.snippet || '' }); });
      offline = true;
    }
    loading = false;
    loadedOnce = true;
    paintScroll();
  }

  async function submitSearch() {
    var q = query.trim();
    if (!q) { submitted = ''; searchMode = false; load(true, false); return; }
    submitted = q;
    var mySeq = ++seq;
    loading = true; loadedOnce = false;
    paintScroll();
    var live = [];
    try {
      if (Solar.Search && Solar.Search.search) {
        var report = await Solar.Search.search(q);
        live = ((report && report.items) || []).map(function (it, i) {
          var d = it.domain || (Solar.Search.domainOf ? Solar.Search.domainOf(it.url) : '');
          return {
            id: 's' + i, title: it.title || '', url: it.url || '',
            publisher: it.publisher || it.source || (Solar.News.publisherFromDomain ? Solar.News.publisherFromDomain(d) : d),
            domain: d, published: it.published || '', image: '', snippet: it.snippet || ''
          };
        }).filter(function (a) { return a.title && /^https?:\/\//i.test(a.url); });
      }
    } catch (e) { live = []; }
    if (mySeq !== seq) return;
    var local = Solar.News.getList(cat).filter(function (a) {
      var s = (a.title + ' ' + (a.publisher || '') + ' ' + (a.summary || '')).toLowerCase();
      return s.indexOf(q.toLowerCase()) >= 0;
    }).map(function (a) {
      return { id: a.id, title: a.title, url: a.url, publisher: a.publisher, domain: a.domain, published: a.published, image: a.image || '', snippet: a.summary || '' };
    });
    var seen = {}, merged = [];
    live.concat(local).forEach(function (a) {
      var k = String(a.url || '').split('?')[0];
      if (!k || seen[k]) return;
      seen[k] = true; merged.push(a);
    });
    articles = merged;
    searchMode = true;
    loadedOnce = true;
    loading = false;
    offline = false;
    paintScroll();
  }

  V.init = function (root) {
    rootEl = root;
    root.addEventListener('click', function (e) {
      var catBtn = e.target.closest('[data-ncat]');
      if (catBtn) {
        var c = catBtn.dataset.ncat;
        if (c !== cat) { cat = c; query = ''; submitted = ''; searchMode = false; load(true, true); }
        return;
      }
      var askBtn = e.target.closest('[data-nask]');
      if (askBtn) {
        e.stopPropagation();
        var a1 = shownList()[parseInt(askBtn.dataset.nask, 10)];
        if (a1) Solar.App.startChatWithPrompt(askPrompt(a1));
        return;
      }
      var cardEl = e.target.closest('[data-ncard]');
      if (cardEl) {
        var a2 = shownList()[parseInt(cardEl.dataset.ncard, 10)];
        if (a2 && /^https?:\/\//i.test(a2.url)) window.open(a2.url, '_blank', 'noopener,noreferrer');
        return;
      }
      var act = e.target.closest('[data-nact]');
      if (act) {
        var a = act.dataset.nact;
        if (a === 'refresh') { load(true, true); return; }
        if (a === 'search') { submitSearch(); return; }
        if (a === 'clear-search') { query = ''; submitted = ''; searchMode = false; load(true, false); return; }
        if (a === 'loadmore') {
          if (visibleCount < articles.length) { visibleCount += 24; paintBody(); }
          else load(true, true);
          return;
        }
      }
    });
    root.addEventListener('keydown', function (e) {
      if (e.key === 'Enter' && e.target && e.target.dataset && e.target.dataset.ncard != null) {
        var a = shownList()[parseInt(e.target.dataset.ncard, 10)];
        if (a && /^https?:\/\//i.test(a.url)) window.open(a.url, '_blank', 'noopener,noreferrer');
      }
    });
  };

  V.render = function () {
    if (!rootEl) return;
    if (!loadedOnce && !loading) { load(true, false); return; }
    paintScroll();
  };

  Solar.Views.news = V;
})();
