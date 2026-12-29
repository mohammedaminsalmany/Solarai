// Solar ChromeOS 1.0.0 — Ideas: desktop = 36-card grid across 7 categories with search + bookmarks (Windows 6.1.0);
// mobile (< 900 px) = exact Solar for Android 3.4.7 Ideas hub (IdeasScreen.kt: Pinned + six sectioned catalog
// sections, 20 dp cards, 34 dp accent icon box, bookmark pin, still 58 dp thinking pose).
window.Solar = window.Solar || {}; Solar.Views = Solar.Views || {};

(function () {
  var U = Solar.U, S = Solar.Store;
  var V = {};
  var rootEl = null;
  var cat = 'All', searchOpen = false, query = '';

  function isMobile() { return U.isMobile(); }

  function filtered() {
    var q = query.trim().toLowerCase();
    return Solar.DATA.IDEAS.filter(function (idea) {
      if (cat !== 'All' && idea.cat !== cat) return false;
      if (q && (idea.title + ' ' + idea.prompt + ' ' + idea.cat).toLowerCase().indexOf(q) < 0) return false;
      return true;
    });
  }

  function bookmarked(id) { return (S.state.ideasBookmarked || []).indexOf(id) >= 0; }

  function androidCatalog() {
    var catData = Solar.DATA.ANDROID_IDEAS || { sections: [] };
    var all = [];
    catData.sections.forEach(function (sec) { sec.ideas.forEach(function (it) { all.push(Object.assign({ section: sec.title }, it)); }); });
    return { sections: catData.sections, all: all };
  }

  function androidCardHtml(idea) {
    var pinned = bookmarked(idea.id);
    return '<button class="idea-card2" type="button" data-android-idea="' + U.esc(idea.id) + '" aria-label="' + U.esc(U.t('ideas.sendToSolar', { title: idea.title })) + '">' +
      '<span class="ic-box">' + U.icon('k-notes_linear', 17) + '</span>' +
      '<span class="ic-txt"><span class="ic-t">' + U.esc(idea.title) + '</span><span class="ic-p">' + U.esc(idea.text) + '</span></span>' +
      '<span class="ic-pin ' + (pinned ? 'on' : '') + '" role="button" tabindex="0" data-android-pin="' + U.esc(idea.id) + '" aria-label="' + U.esc(U.t(pinned ? 'ideas.unpinIdea' : 'ideas.pinIdea')) + '">' +
        U.icon(pinned ? 'k-bookmark_bold' : 'k-bookmark_linear', 17) + '</span>' +
    '</button>';
  }

  function renderMobile() {
    var catData = androidCatalog();
    var favIds = (S.state.ideasBookmarked || []);
    var pinned = catData.all.filter(function (it) { return favIds.indexOf(it.id) >= 0; });
    var html = '<div class="m-page"><div class="m-scroll">' +
      '<header class="m-head ideas-head"><div class="m-title-row">' +
        '<div class="m-title-col"><h1 class="m-title">' + U.esc(U.t('ideas.title')) + '</h1><div class="m-sub">' + U.esc(U.t('ideas.subM')) + '</div></div>' +
        '<img class="ideas-pose" src="' + Solar.pose('think') + '" alt="' + U.esc(U.t('ideas.title')) + '"/>' +
      '</div></header>' +
      '<div class="m-body ideas-body">';
    if (pinned.length) {
      html += '<div class="idea-sec"><div class="idea-sec-t">' + U.esc(U.t('ideas.pinned')) + '</div><div class="idea-sec-s">' + U.esc(U.t('ideas.savedIdeas')) + '</div></div>';
      pinned.forEach(function (it) { html += androidCardHtml(it); });
    }
    catData.sections.forEach(function (sec) {
      html += '<div class="idea-sec"><div class="idea-sec-t">' + U.esc(sec.title) + '</div><div class="idea-sec-s">' + U.esc(sec.tagline) + '</div></div>';
      sec.ideas.forEach(function (it) { html += androidCardHtml(it); });
    });
    html += '</div></div></div>';
    rootEl.innerHTML = html;
  }

  function renderDesktop() {
    var list = filtered();
    var catKey = { 'All': 'ideas.catAll', 'Writing': 'ideas.catWriting', 'Coding': 'ideas.catCoding', 'Research': 'ideas.catResearch', 'Productivity': 'ideas.catProductivity', 'Creative': 'ideas.catCreative', 'Daily': 'ideas.catDaily' };
    V._catsHtml = Solar.DATA.IDEA_CATEGORIES.map(function (c) {
      return '<button class="pop-item ' + (c === cat ? 'on' : '') + '" data-id-cat="' + U.esc(c) + '">' + U.esc(catKey[c] ? U.t(catKey[c]) : c) + (c === cat ? '<span class="check">' + U.icon('i-check', 15) + '</span>' : '') + '</button>';
    }).join('');
    rootEl.innerHTML = '<div class="page">' +
      '<div class="page-head">' +
        '<div><h1 class="page-title">' + U.esc(U.t('ideas.title')) + '</h1><div class="page-sub">' + U.esc(U.t('ideas.subD')) + '</div></div>' +
        '<div class="head-actions">' +
          '<span class="search-pill ' + (searchOpen ? 'open' : '') + '">' +
            '<input id="idea-search" type="text" placeholder="' + U.esc(U.t('ideas.searchPlaceholder')) + '" value="' + U.esc(query) + '" aria-label="' + U.esc(U.t('ideas.search')) + '" />' +
            '<button class="icon-btn" type="button" data-act="idea-search" title="' + U.esc(U.t('ideas.search')) + '" aria-label="' + U.esc(U.t('ideas.search')) + '">' + U.icon('i-search', 17) + '</button>' +
          '</span>' +
          '<button class="icon-btn" type="button" data-act="idea-cat" title="' + U.esc(U.t('ideas.category')) + '" aria-label="' + U.esc(U.t('ideas.category')) + '">' + U.icon('i-slider', 17) + '</button>' +
        '</div>' +
      '</div>' +
      (list.length ? '<div class="ideas-grid">' + list.map(function (idea) {
        var bm = bookmarked(idea.id);
        return '<div class="idea-card" data-idea="' + U.esc(idea.id) + '" role="button" tabindex="0">' +
          '<div class="idea-top"><span class="idea-ico">' + U.icon(U.iconForIdea(idea.icon), 16) + '</span>' +
            '<span class="idea-cat">' + U.icon(U.iconForIdea(idea.icon), 12) + ' ' + U.esc(idea.cat) + '</span>' +
            '<button class="idea-bookmark ' + (bm ? 'on' : '') + '" type="button" data-bookmark="' + U.esc(idea.id) + '" title="' + U.esc(U.t(bm ? 'ideas.removeBookmark' : 'ideas.bookmarkIdea')) + '" aria-label="' + U.esc(U.t('ideas.bookmark')) + '">' +
              U.icon(bm ? 'i-bookmarkBold' : 'i-bookmark', 16) + '</button></div>' +
          '<div class="idea-title">' + U.esc(idea.title) + '</div>' +
          '<div class="idea-prompt">' + U.esc(idea.prompt) + '</div>' +
        '</div>';
      }).join('') + '</div>' : '<div class="hist-empty">' + U.esc(U.t('ideas.noMatch')) + '</div>') +
    '</div>';

    var inp = rootEl.querySelector('#idea-search');
    if (inp) {
      inp.addEventListener('input', function () { query = inp.value; renderDesktop(); var ni = rootEl.querySelector('#idea-search'); if (ni) { ni.focus(); ni.setSelectionRange(ni.value.length, ni.value.length); } });
      inp.addEventListener('keydown', function (e) { if (e.key === 'Escape') { query = ''; searchOpen = false; renderDesktop(); } });
      if (searchOpen) setTimeout(function () { try { inp.focus(); } catch (e) {} }, 0);
    }
  }

  function render() {
    if (!rootEl) return;
    if (isMobile()) renderMobile(); else renderDesktop();
  }

  V.init = function (root) {
    rootEl = root;
    root.addEventListener('click', function (e) {
      if (isMobile()) {
        var pinEl = e.target.closest('[data-android-pin]');
        if (pinEl) {
          e.stopPropagation();
          var pid = pinEl.dataset.androidPin;
          var arr = S.state.ideasBookmarked || (S.state.ideasBookmarked = []);
          var pi = arr.indexOf(pid);
          if (pi >= 0) arr.splice(pi, 1); else arr.push(pid);
          S.save();
          renderMobile();
          return;
        }
        var aCard = e.target.closest('[data-android-idea]');
        if (aCard) {
          var found = androidCatalog().all.filter(function (x) { return x.id === aCard.dataset.androidIdea; })[0];
          if (found) Solar.App.startChatWithPrompt(found.text);
          return;
        }
        return;
      }
      var bm = e.target.closest('[data-bookmark]');
      if (bm) {
        e.stopPropagation();
        var id = bm.dataset.bookmark;
        var arr2 = S.state.ideasBookmarked || (S.state.ideasBookmarked = []);
        var i = arr2.indexOf(id);
        if (i >= 0) arr2.splice(i, 1); else arr2.push(id);
        S.save();
        renderDesktop();
        return;
      }
      var act = e.target.closest('[data-act]');
      if (act) {
        if (act.dataset.act === 'idea-search') { searchOpen = !searchOpen; if (!searchOpen) query = ''; renderDesktop(); var inp = rootEl.querySelector('#idea-search'); if (inp) inp.focus(); return; }
        if (act.dataset.act === 'idea-cat') {
          Solar.UI.popover(act, V._catsHtml || '', { className: 'cat-pop' });
          var pop = document.querySelector('.popover');
          if (pop) pop.addEventListener('click', function (ev) {
            var b = ev.target.closest('[data-id-cat]');
            if (!b) return;
            cat = b.dataset.idCat; Solar.UI.closePopover(); renderDesktop();
          });
          return;
        }
      }
      var card = e.target.closest('[data-idea]');
      if (card) {
        var idea = Solar.DATA.IDEAS.filter(function (x) { return x.id === card.dataset.idea; })[0];
        if (idea) Solar.App.startChatWithPrompt(idea.prompt);
      }
    });
    root.addEventListener('keydown', function (e) {
      if (e.key === 'Enter' && e.target.classList && e.target.classList.contains('idea-card')) e.target.click();
    });
  };

  V.render = function () { render(); };
  Solar.Views.ideas = V;
})();
