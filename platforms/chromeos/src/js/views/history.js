// Solar ChromeOS 1.0.0 — History: desktop 2-column cards (Windows 6.1.0); mobile = exact Android 3.4.7 HistoryOverlay
// (top-right Search + Close, rounded search bar, Clear all + funnel, chat rows, bottom Settings circle + blue Chat pill)
window.Solar = window.Solar || {}; Solar.Views = Solar.Views || {};

(function () {
  var U = Solar.U, S = Solar.Store;
  var V = {};
  var rootEl = null;
  var searchOpen = false, query = '';
  var filter = 'all';

  var FILTERS = [
    { key: 'all', key2: 'hist.filterAll' },
    { key: 'pinned', key2: 'hist.filterPinned' },
    { key: 'today', key2: 'hist.filterToday' },
    { key: 'week', key2: 'hist.filterWeek' }
  ];
  function flabel(f) { return U.t(f.key2); }

  function matches(c) {
    var q = query.trim().toLowerCase();
    if (q) {
      var inTitle = (c.title || '').toLowerCase().indexOf(q) >= 0;
      var inMsg = (c.messages || []).some(function (m) { return (m.content || '').toLowerCase().indexOf(q) >= 0; });
      if (!inTitle && !inMsg) return false;
    }
    if (filter === 'pinned') return !!c.pinned;
    if (filter === 'today') return new Date(c.updatedAt).toDateString() === new Date().toDateString();
    if (filter === 'week') return Date.now() - new Date(c.updatedAt).getTime() < 7 * 86400000;
    return true;
  }

  function sortedChats() {
    var list = (S.state.chats || []).slice();
    list.sort(function (a, b) {
      if (!!b.pinned !== !!a.pinned) return b.pinned ? 1 : -1;
      return new Date(b.updatedAt) - new Date(a.updatedAt);
    });
    return list;
  }

  function renderDesktop() {
    if (!rootEl) return;
    var all = sortedChats();
    var list = all.filter(matches);
    var msgCount = all.reduce(function (a, c) { return a + (c.messages || []).length; }, 0);
    var anon = !!S.state.anonymous;

    var html = '<div class="sub-header"><button class="icon-btn" type="button" data-nav="chat" aria-label="' + U.esc(U.t('set.back')) + '">' + U.icon('i-arrowLeft', 19) + '</button><span class="sub-header-title">' + U.esc(U.t('hist.title')) + '</span></div>' +
      '<div class="page">' +
      '<div class="page-head">' +
        '<div>' +
          '<div class="page-head-row" style="display:flex;align-items:baseline;gap:10px;flex-wrap:wrap"><h1 class="page-title">' + U.esc(U.t('hist.title')) + '</h1><span class="page-sub">' + U.esc(U.t('hist.pageSub')) + '</span></div>' +
          '<div class="page-sub" style="margin-top:6px">' + U.esc(U.t('hist.countLine', { c: all.length, m: msgCount })) + '</div>' +
        '</div>' +
        '<div class="head-actions">' +
          '<span class="search-pill ' + (searchOpen ? 'open' : '') + '">' +
            '<input id="hist-search" type="text" placeholder="' + U.esc(U.t('hist.searchPlaceholder')) + '" value="' + U.esc(query) + '" aria-label="' + U.esc(U.t('hist.search')) + '" />' +
            '<button class="icon-btn" type="button" data-act="hist-search" title="' + U.esc(U.t('hist.search')) + '" aria-label="' + U.esc(U.t('hist.search')) + '">' + U.icon('i-search', 17) + '</button>' +
          '</span>' +
          '<button class="icon-btn" type="button" data-act="hist-filter" title="' + U.esc(U.t('hist.filter')) + '" aria-label="' + U.esc(U.t('hist.filter')) + '">' + U.icon('i-filter', 17) + '</button>' +
        '</div>' +
      '</div>';

    if (anon) {
      html += '<div class="card" style="text-align:center"><div style="font-size:13.5px;font-weight:600;margin-bottom:6px">' + U.esc(U.t('hist.anonOnTitle')) + '</div>' +
        '<div class="page-sub" style="margin-bottom:12px">' + U.esc(U.t('hist.anonOnSub')) + '</div>' +
        '<button class="btn" type="button" data-act="hist-unanon">' + U.esc(U.t('hist.turnOffAnon')) + '</button></div>';
    } else if (!list.length) {
      html += '<div class="hist-empty">' + U.esc(U.t(all.length ? 'hist.noMatchSearch' : 'hist.noConversations')) + '</div>';
    } else {
      html += '<div class="hist-grid">' + list.map(function (c) {
        var n = (c.messages || []).length;
        return '<div class="hist-card" data-chat="' + U.esc(c.id) + '" role="button" tabindex="0">' +
          '<span class="hist-ico">' + U.icon(c.pinned ? 'i-bookmarkBold' : 'i-chat', 17) + '</span>' +
          '<div class="hist-body">' +
            '<div class="hist-title">' + U.esc(c.title || U.t('app.newChat')) + '</div>' +
            '<div class="hist-meta"><span>' + U.esc(U.t('hist.msgsShort', { n: n })) + '</span><span>' + U.icon('i-clock', 11) + ' ' + U.esc(U.t('hist.updated', { t: U.timeShortAgo(c.updatedAt) })) + '</span>' +
            (c.pinned ? '<span class="hist-pin-chip">' + U.icon('i-bookmarkBold', 11) + ' ' + U.esc(U.t('hist.pinned')) + '</span>' : '') + '</div>' +
          '</div>' +
          '<button class="hist-more" type="button" data-act="hist-more" data-cid="' + U.esc(c.id) + '" aria-label="' + U.esc(U.t('hist.chatOptions')) + '">' + U.icon('i-menuDots', 17) + '</button>' +
        '</div>';
      }).join('') + '</div>';
    }
    html += '</div>';
    rootEl.innerHTML = html;

    var inp = rootEl.querySelector('#hist-search');
    if (inp) {
      inp.addEventListener('input', function () { query = inp.value; renderDesktop(); var ni = rootEl.querySelector('#hist-search'); if (ni) { ni.focus(); ni.setSelectionRange(ni.value.length, ni.value.length); } });
      inp.addEventListener('keydown', function (e) { if (e.key === 'Escape') { query = ''; searchOpen = false; renderDesktop(); } });
      if (searchOpen) setTimeout(function () { try { inp.focus(); } catch (e) {} }, 0);
    }
  }


  // =========================================================================================== MOBILE (Android 3.4.7 HistoryOverlay)
  function renderMobile() {
    if (!rootEl) return;
    var all = sortedChats();
    var list = all.filter(matches);
    var anon = !!S.state.anonymous;
    var activeId = S.state.anonymous && S.anonChat ? S.anonChat.id : S.state.activeChatId;
    var filterLabel = FILTERS.filter(function (f) { return f.key === filter; })[0];

    var html = '<div class="hist-m-page">' +
      '<div class="hist-m-mist"></div>' +
      '<div class="hist-m-top">' +
        '<button class="hist-m-iconbtn ' + (searchOpen ? 'on' : '') + '" type="button" data-act="hist-search" aria-label="' + U.esc(U.t(searchOpen ? 'hist.closeSearch' : 'hist.search')) + '">' + U.icon('k-magnifier_linear', 24) + '</button>' +
        '<button class="hist-m-iconbtn" type="button" data-nav="chat" aria-label="' + U.esc(U.t('hist.closeHistory')) + '">' + U.icon('k-close_linear', 24) + '</button>' +
      '</div>';
    if (searchOpen) {
      html += '<div class="hist-m-search">' + U.icon('k-magnifier_linear', 17) +
        '<input id="hist-search" type="text" placeholder="' + U.esc(U.t('hist.searchPlaceholder')) + '" value="' + U.esc(query) + '" aria-label="' + U.esc(U.t('hist.search')) + '"/>' +
        (query ? '<button class="hic-clear" type="button" data-act="hist-clearq" aria-label="' + U.esc(U.t('hist.clearSearch')) + '">' + U.icon('k-close_linear', 15) + '</button>' : '') +
      '</div>';
    }
    html += '<div class="hist-m-filterrow">' +
      (all.length ? '<button class="hist-m-clearall" type="button" data-act="hist-clearall">' + U.esc(U.t('hist.clearAll')) + '</button>' : '') +
      ((filter !== 'all') ? '<button class="hist-m-tag" type="button" data-act="hist-filter">' + U.esc(filterLabel ? flabel(filterLabel) : filter) + '  ✕</button>' : '') +
      '<button class="hist-m-iconbtn hist-m-filt" type="button" data-act="hist-filter" aria-label="' + U.esc(U.t('hist.filterChats')) + '">' + U.icon('k-filter_linear', 22) + '</button>' +
    '</div>';
    html += '<div class="hist-m-list" id="hist-m-list">';
    if (anon) {
      html += '<div class="hist-m-empty">' + U.icon('k-history_linear', 28) +
        '<div>' + U.esc(U.t('hist.anonOnSubM')) + '</div>' +
        '<button class="sys-btn-soft" type="button" data-act="hist-unanon">' + U.esc(U.t('hist.turnOffAnon')) + '</button></div>';
    } else if (!list.length) {
      html += '<div class="hist-m-empty">' + U.icon('k-history_linear', 28) + '<div>' + U.esc(U.t(all.length ? 'hist.noMatch' : 'hist.noConversationsM')) + '</div></div>';
    } else {
      list.forEach(function (c) {
        var msgs = c.messages || [];
        var last = msgs[msgs.length - 1];
        var preview = (last && last.content ? String(last.content) : '').replace(/\s+/g, ' ').trim();
        var meta = U.t('hist.msgsShort', { n: msgs.length }) + ' · ' + U.clock(c.updatedAt);
        html += '<div class="hist-m-row ' + (c.id === activeId ? 'active' : '') + '" data-chat="' + U.esc(c.id) + '" role="button" tabindex="0">' +
          '<div class="hm-body">' +
            '<div class="hm-title">' + (c.pinned ? U.icon('k-pin_linear', 13) : '') + '<span style="overflow:hidden;text-overflow:ellipsis">' + U.esc(c.title || U.t('app.newChat')) + '</span></div>' +
            '<div class="hm-pre">' + U.esc(preview || U.t('hist.noMessages')) + '</div>' +
            '<div class="hm-meta">' + U.esc(meta) + '</div>' +
          '</div>' +
          '<button class="hist-m-more" type="button" data-act="hist-more" data-cid="' + U.esc(c.id) + '" aria-label="' + U.esc(U.t('hist.chatOptions')) + '">' + U.icon('k-menu_dots_vertical_linear', 17) + '</button>' +
        '</div>';
      });
    }
    html += '</div>' +
      '<div class="hist-m-bottom">' +
        '<button class="hm-settings" type="button" data-nav="settings" aria-label="' + U.esc(U.t('hist.openSettings')) + '">' + U.icon('k-settings_linear', 25) + '</button>' +
        '<button class="hm-chatbtn" type="button" data-act="chat-new">' + U.icon('k-pen_new_round_linear', 21) + '<span>' + U.esc(U.t('nav.chat')) + '</span></button>' +
      '</div>' +
    '</div>';
    rootEl.innerHTML = html;

    var inp = rootEl.querySelector('#hist-search');
    if (inp) {
      inp.addEventListener('input', function () { query = inp.value; renderMobile(); var ni = rootEl.querySelector('#hist-search'); if (ni) { ni.focus(); ni.setSelectionRange(ni.value.length, ni.value.length); } });
      inp.addEventListener('keydown', function (e) { if (e.key === 'Escape') { query = ''; searchOpen = false; renderMobile(); } });
      if (searchOpen) setTimeout(function () { try { inp.focus(); } catch (e) {} }, 0);
    }
  }

  function render() {
    if (!rootEl) return;
    if (U.isMobile()) renderMobile(); else renderDesktop();
  }

  function openChat(id) {
    S.state.activeChatId = id;
    S.save();
    Solar.App.setView('chat');
  }

  function openMenu(anchor, c) {
    var html = '' +
      '<button class="pop-item" data-h="pin">' + U.icon(c.pinned ? 'i-bookmark' : 'i-bookmarkBold', 15) + ' ' + U.esc(U.t(c.pinned ? 'hist.unpin' : 'hist.pinTop')) + '</button>' +
      '<button class="pop-item" data-h="rename">' + U.icon('i-pen', 15) + ' ' + U.esc(U.t('hist.rename')) + '</button>' +
      '<button class="pop-item" data-h="export-md">' + U.icon('i-download', 15) + ' ' + U.esc(U.t('hist.exportMd')) + '</button>' +
      '<button class="pop-item" data-h="export-json">' + U.icon('i-data', 15) + ' ' + U.esc(U.t('hist.exportJson')) + '</button>' +
      '<div class="pop-sep"></div>' +
      '<button class="pop-item danger" data-h="delete">' + U.icon('i-trash', 15) + ' ' + U.esc(U.t('ui.delete')) + '</button>';
    Solar.UI.popover(anchor, html, { align: 'right' });
    var pop = document.querySelector('.popover');
    if (!pop) return;
    pop.addEventListener('click', function (e) {
      var b = e.target.closest('[data-h]');
      if (!b) return;
      Solar.UI.closePopover();
      doAction(b.dataset.h, c);
    });
  }

  function chatMarkdown(c) {
    var lines = ['# ' + (c.title || U.t('app.newChat')), '', '_' + U.t('hist.mdUpdated', { t: new Date(c.updatedAt).toLocaleString() }) + '_', ''];
    (c.messages || []).forEach(function (m) {
      if (m.role === 'user') lines.push('**' + U.t('hist.mdYou') + ':** ' + (m.content || '') + '');
      else lines.push('**Solar:** ' + (m.content || '') + '');
      lines.push('');
    });
    return lines.join('\n');
  }

  function doAction(action, c) {
    if (action === 'pin') { c.pinned = !c.pinned; S.save(); render(); return; }
    if (action === 'rename') {
      Solar.UI.prompt(U.t('hist.renameTitle'), c.title || '', U.t('ui.save'), function (v) { c.title = v; S.save(); render(); });
      return;
    }
    if (action === 'export-md') {
      U.download(U.safeFile(c.title) + '.md', chatMarkdown(c), 'text/markdown;charset=utf-8');
      return;
    }
    if (action === 'export-json') {
      U.download(U.safeFile(c.title) + '.json', JSON.stringify(c, null, 2), 'application/json');
      return;
    }
    if (action === 'delete') {
      Solar.UI.confirm(U.t('hist.deleteTitle'), U.t('hist.deleteText', { title: c.title || U.t('app.newChat'), n: (c.messages || []).length }), U.t('ui.delete'), function () {
        S.deleteChat(c.id);
        render();
      });
    }
  }

  V.init = function (root) {
    rootEl = root;
    root.addEventListener('click', function (e) {
      var act = e.target.closest('[data-act]');
      if (act) {
        var a = act.dataset.act;
        if (a === 'hist-search') { searchOpen = !searchOpen; if (!searchOpen) query = ''; render(); var inp = rootEl.querySelector('#hist-search'); if (inp) inp.focus(); return; }
        if (a === 'hist-filter') {
          var html = FILTERS.map(function (f) { return '<button class="pop-item ' + (f.key === filter ? 'on' : '') + '" data-hf="' + f.key + '">' + U.esc(flabel(f)) + (f.key === filter ? '<span class="check">' + U.icon('i-check', 15) + '</span>' : '') + '</button>'; }).join('');
          Solar.UI.popover(act, html, { align: 'right' });
          var pop = document.querySelector('.popover');
          if (pop) pop.addEventListener('click', function (ev) {
            var b = ev.target.closest('[data-hf]');
            if (!b) return;
            filter = b.dataset.hf; Solar.UI.closePopover(); render();
          });
          return;
        }
        if (a === 'hist-unanon') { Solar.App.toggleAnonymous(); render(); return; }
        if (a === 'hist-clearq') { query = ''; render(); return; }
        if (a === 'hist-clearall') {
          Solar.UI.confirm(U.t('hist.clearAllTitle'), U.t('hist.clearAllText', { n: (S.state.chats || []).length }), U.t('hist.clearAll'), function () {
            S.state.chats = []; S.state.activeChatId = null; S.save(); render();
          });
          return;
        }
        if (a === 'chat-new') { Solar.App.newChat(); return; }
        if (a === 'hist-more') {
          e.stopPropagation();
          var c = (S.state.chats || []).filter(function (x) { return x.id === act.dataset.cid; })[0];
          if (c) openMenu(act, c);
          return;
        }
      }
      var card = e.target.closest('[data-chat]');
      if (card) openChat(card.dataset.chat);
    });
    root.addEventListener('keydown', function (e) {
      if (e.key === 'Enter' && e.target.classList && e.target.classList.contains('hist-card')) openChat(e.target.dataset.chat);
    });
  };

  V.render = function () { render(); };
  Solar.Views.history = V;
})();
