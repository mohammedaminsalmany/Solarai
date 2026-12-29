// Solar ChromeOS 1.0.0 — app shell: ChromeOS 3-pane adaptive layout (full ≥1120 px · split 700–1119 px ·
// tablet portrait/compact bottom navigation), Navigation Rail (76 → 232 px), Glance Panel (304 px),
// ChromeOS Launcher (Ctrl+K / Alt+K / "/"), theme, shortcuts, PWA, launch queue & share target.
window.Solar = window.Solar || {};

(function () {
  var U = Solar.U, S = Solar.Store;
  var App = { view: 'chat', initialized: false, listening: false, mode: 'full' };

  var VIEWS = ['chat', 'explore', 'headlines', 'markets', 'weather', 'tasks', 'ideas', 'coding', 'history', 'settings'];
  var PRIMARY = ['chat', 'explore', 'headlines', 'markets', 'weather', 'tasks', 'ideas'];
  var VIEW_META = {
    chat: { title: 'nav.chat', icon: 'i-tabChat' },
    explore: { title: 'nav.explore', icon: 'i-widget' },
    headlines: { title: 'nav.headlines', icon: 'i-tabNews' },
    markets: { title: 'nav.markets', icon: 'i-chart' },
    weather: { title: 'nav.weather', icon: 'i-sun' },
    tasks: { title: 'nav.tasks', icon: 'i-tabTasks' },
    ideas: { title: 'nav.ideas', icon: 'i-tabIdeas' },
    coding: { title: 'nav.coding', icon: 'i-code' },
    history: { title: 'nav.history', icon: 'i-history' },
    settings: { title: 'nav.settings', icon: 'i-settings' }
  };

  // ---------- dynamic app-bar emblem (BrandMarkState: exact icon per state) ----------
  App.MARK_ICON = {
    ANONYMOUS: 'anon',
    LISTENING: 'listening',
    DEVICE: 'device',
    CREATING_IMAGE: 'painter',
    READING_PAGES: 'reading',
    SEARCHING: 'searching',
    REVIEWING_FILES: 'files',
    WRITING: 'writing',
    THINKING: 'thinking'
  };
  App.mark = {
    state: 'IDLE', generating: false, status: '', creatingImage: false, readingPages: false,
    reviewingFiles: false, writing: false, deviceActive: false
  };

  function phaseIs(label, key) {
    var I = Solar.I18n;
    if (!I) return false;
    return label === I.t(key) || label === I.fallbackKey(key);
  }
  App.brandMarkState = function (f) {
    f = f || {};
    var m = App.mark;
    var label = String(f.label != null ? f.label : (m.status || '')).trim();
    var generating = f.generating != null ? !!f.generating : !!m.generating;
    var anonymous = !!S.state.anonymous;
    var listening = f.listening != null ? !!f.listening : !!App.listening;
    if (anonymous) return 'ANONYMOUS';
    if (listening || phaseIs(label, 'phase.listening') || /^listening\.{3}$/i.test(label)) return 'LISTENING';
    if (!generating) return 'IDLE';
    if (f.deviceActive != null ? f.deviceActive : m.deviceActive) return 'DEVICE';
    if (f.creatingImage != null ? f.creatingImage : m.creatingImage) return 'CREATING_IMAGE';
    if ((f.readingPages != null ? f.readingPages : m.readingPages) || phaseIs(label, 'phase.readingPages') || phaseIs(label, 'phase.readingLink') || /^reading (pages|link)\.{3}$/i.test(label)) return 'READING_PAGES';
    if (phaseIs(label, 'phase.searchingWeb') || /searching/i.test(label)) return 'SEARCHING';
    if (f.reviewingFiles != null ? f.reviewingFiles : m.reviewingFiles) return 'REVIEWING_FILES';
    if ((f.writing != null ? f.writing : m.writing) || phaseIs(label, 'phase.writing') || /^writing\.{3}$/i.test(label)) return 'WRITING';
    return 'THINKING';
  };

  // Animated Solar character (frame strictly still — only eyes & mouth move)
  App.characterSvg = function (size) {
    size = size || 38;
    return '<svg class="mob-char-svg" width="' + size + '" height="' + size + '" viewBox="0 0 512 512" aria-hidden="true">' +
      '<defs>' +
        '<linearGradient id="ch-bg" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#FF8364"/><stop offset="1" stop-color="#FF6D4D"/></linearGradient>' +
        '<linearGradient id="ch-head" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#0E0505"/><stop offset="0.55" stop-color="#1E0807"/><stop offset="1" stop-color="#4A110E"/></linearGradient>' +
        '<linearGradient id="ch-eye" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#FFFFFF"/><stop offset="1" stop-color="#E2DADB"/></linearGradient>' +
        '<clipPath id="ch-clip"><rect x="0" y="0" width="512" height="512" rx="148" ry="148"/></clipPath>' +
      '</defs>' +
      '<g clip-path="url(#ch-clip)">' +
        '<rect x="0" y="0" width="512" height="512" fill="url(#ch-bg)"/>' +
        '<path d="M -10 218 C 35 162, 102 126, 178 122 C 182 88, 198 44, 232 42 C 256 41, 270 60, 272 78 C 286 68, 308 66, 326 84 C 340 99, 344 124, 344 148 C 418 164, 474 198, 522 252 L 522 522 L -10 522 Z" fill="url(#ch-head)"/>' +
        '<g class="ch-eyes">' +
          '<path class="ch-eye-l" d="M 88 308 C 84 300, 92 292, 104 292 L 198 292 C 210 292, 218 300, 214 310 C 206 346, 180 368, 148 368 C 118 368, 94 342, 88 308 Z" fill="url(#ch-eye)"/>' +
          '<path class="ch-eye-r" d="M 298 310 C 294 300, 302 292, 314 292 L 408 292 C 420 292, 428 300, 424 308 C 418 342, 394 368, 364 368 C 332 368, 306 346, 298 310 Z" fill="url(#ch-eye)"/>' +
        '</g>' +
        '<path class="ch-smile" d="M 236 355 C 238 372, 274 372, 276 355" fill="none" stroke="url(#ch-eye)" stroke-width="17" stroke-linecap="round"/>' +
      '</g>' +
    '</svg>';
  };

  function paintMark(state) {
    var ch = document.getElementById('cos-emblem');
    if (!ch) return;
    if (ch.dataset.markState === state) return;
    ch.dataset.markState = state;
    if (state === 'IDLE') {
      ch.innerHTML = App.characterSvg(38);
    } else {
      var key = App.MARK_ICON[state] || 'app';
      var cls = 'cos-emblem-img' + (state === 'LISTENING' ? ' mob-char-listen' : '');
      ch.innerHTML = '<img class="' + cls + '" data-mark-state="' + state + '" src="' + Solar.asset(key) + '" alt="' + state.toLowerCase().replace(/_/g, ' ') + '" width="40" height="40"/>';
    }
  }

  App.renderMark = function () {
    var ch = document.getElementById('cos-emblem');
    if (!ch) return;
    var anon = !!S.state.anonymous;
    var T = function (k) { return Solar.I18n ? Solar.I18n.t(k) : k; };
    ch.title = anon ? T('app.exitAnon') : T('app.enterAnon');
    ch.setAttribute('aria-label', anon ? T('app.exitAnon') : T('app.enterAnon'));
    var state = App.brandMarkState();
    App.mark.state = state;
    paintMark(state);
  };

  App.applyMarkState = function (state) {
    App.mark.state = state;
    var ch = document.getElementById('cos-emblem');
    if (ch) ch.dataset.markState = '';
    paintMark(state);
  };

  App.setMarkFlags = function (patch) {
    patch = patch || {};
    ['generating', 'creatingImage', 'readingPages', 'reviewingFiles', 'writing', 'deviceActive'].forEach(function (k) {
      if (patch[k] != null) App.mark[k] = !!patch[k];
    });
    if (patch.status != null) App.mark.status = patch.status;
    App.renderMark();
  };

  App.resetMarkFlags = function () {
    App.mark.creatingImage = false; App.mark.readingPages = false; App.mark.reviewingFiles = false;
    App.mark.writing = false; App.mark.deviceActive = false;
    App.renderMark();
  };

  // ---------- theme ----------
  App.applyTheme = function () {
    var dark = S.resolvedDark();
    document.documentElement.dataset.theme = dark ? 'dark' : 'light';
    U.$$('meta[name="theme-color"]').forEach(function (m) { m.setAttribute('content', dark ? '#111318' : '#EFF2F7'); });
    var tb = document.getElementById('cos-theme-btn');
    if (tb) {
      var ico = tb.querySelector('.cos-ico');
      if (ico) ico.innerHTML = U.icon(dark ? 'i-sun' : 'i-moon', 20);
      tb.title = U.t('cos.actionTheme');
      tb.setAttribute('aria-label', U.t('cos.actionTheme'));
    }
  };

  App.toggleTheme = function () {
    S.state.theme = S.resolvedDark() ? 'light' : 'dark';
    S.save();
    App.applyTheme();
    App.refreshView();
  };

  // ---------- motion ----------
  App.reducedMotion = function () {
    if (S.state.settings && S.state.settings.reduceMotion) return true;
    try { return !!(window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches); } catch (e) { return false; }
  };
  App.applyMotion = function () {
    document.documentElement.dataset.reduceMotion = (S.state.settings && S.state.settings.reduceMotion) ? '1' : '0';
  };

  // ---------- launch motion-logo splash ----------
  App.SPLASH_HOLD_MS = 1350;
  App.SPLASH_FADE_MS = 320;
  App.SPLASH_REDUCED_HOLD_MS = 420;
  App.SPLASH_REDUCED_FADE_MS = 180;
  App.splashDone = false;
  App.runSplash = function () {
    if (App.splashDone || App._splashStarted) return;
    App._splashStarted = true;
    var el = document.getElementById('launch-splash');
    var html = document.documentElement;
    html.dataset.splash = 'run';
    if (!el) { html.dataset.splash = 'done'; App.splashDone = true; return; }
    var img = document.getElementById('ls-emblem');
    if (img && Solar.asset) {
      var src = Solar.asset('emblem');
      if (src && img.getAttribute('src') !== src) img.setAttribute('src', src);
    }
    var reduce = App.reducedMotion();
    if (reduce) el.classList.add('ls-reduced');
    var hold = reduce ? App.SPLASH_REDUCED_HOLD_MS : App.SPLASH_HOLD_MS;
    var fade = reduce ? App.SPLASH_REDUCED_FADE_MS : App.SPLASH_FADE_MS;
    setTimeout(function () {
      el.classList.add('ls-out');
      el.dataset.splashState = 'out';
      setTimeout(function () {
        el.style.display = 'none';
        el.style.pointerEvents = 'none';
        el.setAttribute('aria-hidden', 'true');
        el.dataset.splashState = 'done';
        html.dataset.splash = 'done';
        html.style.backgroundColor = '';
        App.splashDone = true;
        try { window.dispatchEvent(new CustomEvent('solar:splash-done')); } catch (e) {}
        if (Solar.ChromeOS && Solar.ChromeOS.onSplashDone) Solar.ChromeOS.onSplashDone();
      }, fade);
    }, hold);
  };

  // ---------- responsive ChromeOS modes ----------
  // full   ≥ 1120 px : rail + workspace + 304 px Glance Panel (3-pane)
  // split  700–1119 px (landscape/square, e.g. 683×768 50/50 split): compact rail + workspace, Glance hidden
  // tablet portrait / < 600 px (e.g. 900×1200 convertible): bottom navigation bar + drawer, ≥44 px targets
  App.computeMode = function () {
    var w = window.innerWidth || document.documentElement.clientWidth || 1366;
    var h = window.innerHeight || document.documentElement.clientHeight || 768;
    if (w >= 1120) return 'full';
    if (w < 600) return 'tablet';
    if (h >= w * 1.15) return 'tablet';
    return 'split';
  };

  App.applyMode = function () {
    var mode = App.computeMode();
    var changed = App.mode !== mode;
    App.mode = mode;
    document.body.dataset.mode = mode;
    document.body.dataset.layout = 'desktop';
    if (mode !== 'full') document.body.classList.remove('glance-open');
    App.syncGlanceButton();
    return changed;
  };

  function syncGlanceButton() {
    var b = document.getElementById('cos-glance-btn');
    if (!b) return;
    var on = App.mode === 'full' ? !document.body.classList.contains('glance-collapsed') : document.body.classList.contains('glance-open');
    b.setAttribute('aria-pressed', on ? 'true' : 'false');
    b.title = U.t(on ? 'cos.glanceHide' : 'cos.glanceShow') + ' (Ctrl+.)';
    b.setAttribute('aria-label', U.t(on ? 'cos.glanceHide' : 'cos.glanceShow'));
  }
  App.syncGlanceButton = syncGlanceButton;

  App.toggleGlance = function () {
    if (App.mode === 'full') {
      var collapsed = !document.body.classList.contains('glance-collapsed');
      document.body.classList.toggle('glance-collapsed', collapsed);
      S.state.glanceCollapsed = collapsed;
      S.save();
    } else {
      document.body.classList.toggle('glance-open');
      if (document.body.classList.contains('glance-open') && Solar.ChromeOS) Solar.ChromeOS.refreshGlance();
    }
    syncGlanceButton();
  };

  App.setRail = function (expanded) {
    document.body.classList.toggle('rail-expanded', !!expanded);
    S.state.railExpanded = !!expanded;
    S.save();
    var b = document.getElementById('cos-rail-toggle');
    if (b) {
      b.setAttribute('aria-expanded', expanded ? 'true' : 'false');
      b.title = U.t(expanded ? 'cos.navCollapse' : 'cos.navExpand');
      b.setAttribute('aria-label', U.t(expanded ? 'cos.navCollapse' : 'cos.navExpand'));
    }
  };

  // ---------- navigation drawer (tablet / compact) ----------
  App.openDrawer = function () {
    var d = document.getElementById('cos-drawer');
    if (d) d.hidden = false;
  };
  App.closeDrawer = function () {
    var d = document.getElementById('cos-drawer');
    if (d) d.hidden = true;
  };

  // ---------- header status capsule ----------
  App.setCapsule = function (text, active) {
    var cap = document.getElementById('cos-status');
    var tx = document.getElementById('cos-status-text');
    var T = function (k) { return Solar.I18n ? Solar.I18n.t(k) : k; };
    var brand = T('app.brand');
    var label = (!text || text === 'Solar') ? brand : text;
    if (tx) tx.textContent = label;
    if (cap) cap.hidden = !active;
    App.mark.status = label === brand ? '' : label;
    App.mark.generating = !!active && !App.listening;
    App.renderMark();
  };

  App.setListening = function (on) {
    App.listening = !!on;
    if (on) {
      App.setCapsule(Solar.I18n ? Solar.I18n.t('phase.listening') : 'Listening…', true);
    } else {
      if (App.view === 'chat' && App.mark.generating) {
        /* keep the live phase capsule while a reply is still generating */
      } else {
        App.setCapsule('Solar', false);
      }
    }
    App.updateAnonymousUi();
  };

  // ---------- views / routing ----------
  App.setView = function (name) {
    if (VIEWS.indexOf(name) < 0) name = 'chat';
    if (name !== 'chat' && Solar.Views.chat && Solar.Views.chat.cancelVoice) Solar.Views.chat.cancelVoice();
    App.view = name;
    document.body.dataset.view = name;
    U.$$('.view').forEach(function (v) { v.classList.toggle('active', v.id === 'view-' + name); });
    U.$$('[data-nav]').forEach(function (b) { b.classList.toggle('active', b.dataset.nav === name); });
    var root = document.getElementById('view-' + name);
    var view = Solar.Views[name];
    if (view) {
      if (!view._inited) { view.init(root); view._inited = true; }
      view.render();
    }
    var meta = VIEW_META[name];
    var t = document.getElementById('cos-view-title');
    if (t) t.textContent = U.t(meta.title);
    document.title = 'Solar — ' + U.t(meta.title) + ' · ChromeOS';
    if (name !== 'chat') {
      App.mark.creatingImage = false; App.mark.readingPages = false; App.mark.reviewingFiles = false;
      App.mark.writing = false; App.mark.deviceActive = false;
      App.setCapsule('Solar', false);
    }
    App.updateAnonymousUi();
    if (Solar.ChromeOS && Solar.ChromeOS.onViewChange) Solar.ChromeOS.onViewChange(name);
  };

  App.refreshView = function () {
    var view = Solar.Views[App.view];
    if (view && view.render) view.render();
  };

  App.updateAnonymousUi = function () {
    var anon = !!S.state.anonymous;
    document.body.classList.toggle('anonymous', anon);
    var T = function (k) { return Solar.I18n ? Solar.I18n.t(k) : k; };
    var b1 = document.getElementById('cos-anon-btn');
    if (b1) {
      b1.classList.toggle('on', anon);
      b1.title = anon ? T('app.anonOn') : T('app.anon');
      b1.setAttribute('aria-label', anon ? T('app.exitAnon') : T('app.enterAnon'));
      b1.setAttribute('aria-pressed', anon ? 'true' : 'false');
    }
    App.renderMark();
  };

  App.toggleAnonymous = function () {
    S.setAnonymous(!S.state.anonymous);
    App.updateAnonymousUi();
    App.refreshView();
  };

  App.newChat = function () {
    if (Solar.Views.chat && Solar.Views.chat.cancelVoice) Solar.Views.chat.cancelVoice();
    S.newChat();
    App.setView('chat');
    var view = Solar.Views.chat;
    if (view && view.focusComposer) view.focusComposer();
  };

  App.startChatWithPrompt = function (prompt) {
    if (!S.state.anonymous) S.newChat();
    else S.anonChat = S.makeChat(true);
    App.setView('chat');
    var chat = Solar.Views.chat;
    if (chat && chat.sendPrompt) chat.sendPrompt(prompt);
  };

  App.clearCompletedTasks = function () {
    S.state.tasks = (S.state.tasks || []).filter(function (t) { return !t.done; });
    S.save();
    if (Solar.ChromeOS) Solar.ChromeOS.refreshGlance();
    if (App.view === 'tasks') App.refreshView();
  };

  // ---------- ChromeOS Launcher (Ctrl+K / Alt+K / "/") ----------
  var launcherOpen = false;

  function closeLauncher() {
    var root = document.getElementById('cos-launcher-root');
    if (root) root.innerHTML = '';
    launcherOpen = false;
  }
  App.closeLauncher = closeLauncher;
  App.isLauncherOpen = function () { return launcherOpen; };

  function openLauncher() {
    if (launcherOpen) {
      var ex = document.getElementById('cos-launcher-input');
      if (ex) ex.focus();
      return;
    }
    var root = document.getElementById('cos-launcher-root');
    if (!root) return;
    launcherOpen = true;
    root.innerHTML = '<div id="cos-launcher" class="cos-launcher-scrim">' +
      '<div class="cos-launcher" role="dialog" aria-modal="true" aria-label="' + U.esc(U.t('cos.launcherLabel')) + '">' +
        '<div class="cos-launcher-search">' + U.icon('i-search', 20) +
          '<input id="cos-launcher-input" class="cos-launcher-input" type="text" placeholder="' + U.esc(U.t('cos.launcherPlaceholder')) + '" aria-label="' + U.esc(U.t('cos.launcherLabel')) + '" autocomplete="off" spellcheck="false"/>' +
          '<kbd class="cos-kbd">Esc</kbd>' +
        '</div>' +
        '<div id="cos-launcher-list" class="cos-launcher-list" role="listbox"></div>' +
        '<div class="cos-launcher-foot"><span><kbd>↑</kbd><kbd>↓</kbd> Navigate</span><span><kbd>Enter</kbd> Open</span><span><kbd>Esc</kbd> Close</span><span class="cos-launcher-brand">Solar Launcher · ChromeOS 1.0.0</span></div>' +
      '</div></div>';
    var input = root.querySelector('#cos-launcher-input');
    var list = root.querySelector('#cos-launcher-list');
    var items = [], sel = 0, viewItems = [];

    function build(q) {
      q = (q || '').trim().toLowerCase();
      items = [];
      function add(group, icon, title, sub, key, run) {
        items.push({ group: group, icon: icon, title: title, sub: sub || '', key: key || '', run: run });
      }
      var T = function (k, v) { return U.t(k, v); };
      // Views
      VIEWS.forEach(function (v) {
        var m = VIEW_META[v];
        var pi = PRIMARY.indexOf(v);
        add(T('cos.launcherGroupViews'), m.icon, T(m.title), T('cos.subView'), pi >= 0 ? ('Ctrl+' + (pi + 1)) : '', function () { App.setView(v); });
      });
      // Actions
      add(T('cos.launcherGroupActions'), 'i-chatPlus', T('cos.actionNewChat'), T('cos.subCmd'), 'Ctrl+N', function () { App.newChat(); });
      add(T('cos.launcherGroupActions'), 'i-moon', T('cos.actionTheme'), T('cos.subCmd'), '', function () { App.toggleTheme(); });
      add(T('cos.launcherGroupActions'), 'k-sidebar_minimalistic_linear', T('cos.actionGlance'), T('cos.subCmd'), 'Ctrl+.', function () { App.toggleGlance(); });
      add(T('cos.launcherGroupActions'), 'k-sidebar_open_linear', T('cos.actionRail'), T('cos.subCmd'), '', function () { App.setRail(!document.body.classList.contains('rail-expanded')); });
      add(T('cos.launcherGroupActions'), 'i-ghost', S.state.anonymous ? T('cos.actionAnonOff') : T('cos.actionAnonOn'), T('cos.subCmd'), '', function () { App.toggleAnonymous(); });
      add(T('cos.launcherGroupActions'), 'i-trash', T('cos.actionClearDone'), T('cos.subCmd'), '', function () { App.clearCompletedTasks(); });
      add(T('cos.launcherGroupActions'), 'i-sun', T('cos.actionWeather'), T('cos.subCmd'), '', function () { if (Solar.Views.weather && Solar.Views.weather.refresh) Solar.Views.weather.refresh(); if (Solar.ChromeOS) Solar.ChromeOS.refreshGlance(true); });
      add(T('cos.launcherGroupActions'), 'i-chart', T('cos.actionMarkets'), T('cos.subCmd'), '', function () { if (Solar.Views.markets && Solar.Views.markets.refresh) Solar.Views.markets.refresh(); if (Solar.ChromeOS) Solar.ChromeOS.refreshGlance(true); });
      add(T('cos.launcherGroupActions'), 'i-tabNews', T('cos.actionHeadlines'), T('cos.subCmd'), '', function () { if (Solar.Views.headlines) Solar.Views.headlines.refresh(); });
      // Quick prompts (Ideas catalog)
      (Solar.DATA.IDEAS || []).forEach(function (idea) {
        add(T('cos.launcherGroupIdeas'), U.iconForIdea(idea.icon), idea.title, T('cos.subIdea', { c: idea.cat }), '', function () { App.startChatWithPrompt(idea.prompt); });
      });
      // Chats
      if (!S.state.anonymous) {
        S.state.chats.slice(0, 12).forEach(function (c) {
          add(T('cos.launcherGroupChats'), 'i-chat', c.title || T('app.newChat'), T('cos.subChat', { t: U.timeShortAgo(c.updatedAt) }), '', function () { S.state.activeChatId = c.id; App.setView('chat'); });
        });
      }
      if (q) {
        items = items.filter(function (it) {
          return (it.title + ' ' + it.sub + ' ' + it.group).toLowerCase().indexOf(q) >= 0;
        });
      }
      viewItems = items.slice(0, 40);
      if (!viewItems.length) {
        list.innerHTML = '<div class="cos-launcher-empty">' + U.esc(T('cos.launcherEmpty')) + '</div>';
        return;
      }
      if (sel >= viewItems.length) sel = 0;
      var html = '', lastG = '';
      viewItems.forEach(function (it, i) {
        if (it.group !== lastG) { html += '<div class="cos-launcher-group">' + U.esc(it.group) + '</div>'; lastG = it.group; }
        html += '<button class="cos-launcher-item ' + (i === sel ? 'sel' : '') + '" type="button" role="option" data-li="' + i + '">' +
          '<span class="cos-launcher-ico">' + U.icon(it.icon, 18) + '</span>' +
          '<span class="cos-launcher-txt"><span class="cos-launcher-title">' + U.esc(it.title) + '</span>' +
          (it.sub ? '<span class="cos-launcher-sub">' + U.esc(it.sub) + '</span>' : '') + '</span>' +
          (it.key ? '<span class="cos-launcher-key">' + U.esc(it.key) + '</span>' : '') +
        '</button>';
      });
      list.innerHTML = html;
      var selEl = list.querySelector('.cos-launcher-item.sel');
      if (selEl && selEl.scrollIntoView) { try { selEl.scrollIntoView({ block: 'nearest' }); } catch (e) {} }
    }

    function repaintSel() {
      U.$$('.cos-launcher-item', list).forEach(function (b) { b.classList.toggle('sel', +b.dataset.li === sel); });
      var selEl = list.querySelector('.cos-launcher-item.sel');
      if (selEl && selEl.scrollIntoView) { try { selEl.scrollIntoView({ block: 'nearest' }); } catch (e) {} }
    }

    function run(i) {
      var it = viewItems[i];
      if (!it) return;
      closeLauncher();
      it.run();
    }

    build('');
    input.focus();
    input.addEventListener('input', function () { sel = 0; build(input.value); });
    input.addEventListener('keydown', function (e) {
      if (e.key === 'Escape') { e.preventDefault(); e.stopPropagation(); closeLauncher(); return; }
      if (e.key === 'ArrowDown') { e.preventDefault(); if (viewItems.length) { sel = (sel + 1) % viewItems.length; repaintSel(); } return; }
      if (e.key === 'ArrowUp') { e.preventDefault(); if (viewItems.length) { sel = (sel - 1 + viewItems.length) % viewItems.length; repaintSel(); } return; }
      if (e.key === 'Enter') { e.preventDefault(); run(sel); return; }
    });
    list.addEventListener('click', function (e) {
      var b = e.target.closest('[data-li]');
      if (b) run(+b.dataset.li);
    });
    var scrim = root.querySelector('#cos-launcher');
    scrim.addEventListener('pointerdown', function (e) { if (e.target === scrim) closeLauncher(); });
  }
  App.openLauncher = openLauncher;

  // ---------- shell chrome ----------
  function paintShell() {
    U.$$('[data-ico]').forEach(function (el) {
      var n = el.dataset.ico;
      var size = el.closest('.cos-rail-item, .cos-bn-item, .cos-new-btn') ? 21 : 20;
      el.innerHTML = U.icon(n, size);
    });
    var navIcons = { chat: 'i-tabChat', explore: 'i-widget', headlines: 'i-tabNews', markets: 'i-chart', weather: 'i-sun', tasks: 'i-tabTasks', ideas: 'i-tabIdeas', coding: 'i-code', history: 'i-history', settings: 'i-settings' };
    var dn = document.getElementById('cos-drawer-nav');
    if (dn) {
      var html = '<button class="cos-drawer-item cos-drawer-new" type="button" data-act="new-chat">' +
        '<span class="cos-ico">' + U.icon('i-chatPlus', 21) + '</span><span>' + U.esc(U.t('app.newChat')) + '</span></button>';
      VIEWS.forEach(function (v) {
        html += '<button class="cos-drawer-item" type="button" data-nav="' + v + '">' +
          '<span class="cos-ico">' + U.icon(navIcons[v], 21) + '</span><span>' + U.esc(U.t(VIEW_META[v].title)) + '</span></button>';
      });
      dn.innerHTML = html;
    }
  }

  function bindShell() {
    document.body.addEventListener('click', function (e) {
      var nav = e.target.closest('[data-nav]');
      if (nav) {
        var n = nav.dataset.nav;
        App.closeDrawer();
        App.setView(n);
        return;
      }
      var suggest = e.target.closest('[data-suggest]');
      if (suggest) { App.startChatWithPrompt(suggest.dataset.suggest); return; }
      if (e.target.closest('[data-act="new-chat"]')) { App.closeDrawer(); App.newChat(); return; }
      if (e.target.closest('#cos-rail-toggle')) { App.setRail(!document.body.classList.contains('rail-expanded')); return; }
      if (e.target.closest('#cos-theme-btn')) { App.toggleTheme(); return; }
      if (e.target.closest('#cos-glance-btn')) { App.toggleGlance(); return; }
      if (e.target.closest('#cos-anon-btn') || e.target.closest('#cos-emblem')) { App.toggleAnonymous(); return; }
      if (e.target.closest('#cos-launch-btn')) { openLauncher(); return; }
      if (e.target.closest('[data-act="open-drawer"]')) { App.openDrawer(); return; }
      if (e.target.closest('#cos-drawer-close')) { App.closeDrawer(); return; }
      var dr = document.getElementById('cos-drawer');
      if (dr && !dr.hidden && e.target === dr) { App.closeDrawer(); return; }
    });

    window.addEventListener('keydown', function (e) {
      var mod = e.ctrlKey || e.metaKey;
      var tag = (e.target && e.target.tagName) || '';
      var typing = /INPUT|TEXTAREA|SELECT/.test(tag) || (e.target && e.target.isContentEditable);
      var key = (e.key || '').toLowerCase();

      if (e.key === 'Escape') {
        if (launcherOpen) { closeLauncher(); return; }
        var dr = document.getElementById('cos-drawer');
        if (dr && !dr.hidden) { App.closeDrawer(); return; }
        if (App.mode !== 'full' && document.body.classList.contains('glance-open')) { document.body.classList.remove('glance-open'); syncGlanceButton(); return; }
        if (Solar.Views.chat && Solar.Views.chat.isVoiceListening && Solar.Views.chat.isVoiceListening()) { Solar.Views.chat.cancelVoice(); return; }
        if (Solar.Views.chat && Solar.Views.chat.isSourcesOpen && Solar.Views.chat.isSourcesOpen()) { Solar.Views.chat.closeSourcesDrawer(); return; }
        if (Solar.UI.isPopoverOpen()) { Solar.UI.closePopover(); return; }
        if (Solar.Views.studio && Solar.Views.studio.isOpen && Solar.Views.studio.isOpen()) { Solar.Views.studio.close(); return; }
        return;
      }
      if ((mod || e.altKey) && key === 'k') { e.preventDefault(); openLauncher(); return; }
      if (!mod && !e.altKey && e.key === '/' && !typing) { e.preventDefault(); openLauncher(); return; }
      if (mod && key === 'n') { e.preventDefault(); App.newChat(); return; }
      if (mod && !e.shiftKey && !e.altKey && /^[1-7]$/.test(e.key)) {
        e.preventDefault();
        App.setView(PRIMARY[parseInt(e.key, 10) - 1]);
        return;
      }
      if (mod && e.key === '.') { e.preventDefault(); App.toggleGlance(); return; }
    });

    var resizeTimer = null;
    window.addEventListener('resize', function () {
      clearTimeout(resizeTimer);
      resizeTimer = setTimeout(function () {
        App.applyMode();
      }, 60);
    });

    var mqDark = window.matchMedia('(prefers-color-scheme: dark)');
    var onTheme = function () { if (S.state.theme === 'system') { App.applyTheme(); App.refreshView(); } };
    if (mqDark.addEventListener) mqDark.addEventListener('change', onTheme); else mqDark.addListener(onTheme);

    Solar.TTS.onState = function () { if (App.view === 'chat' && Solar.Views.chat && Solar.Views.chat.onTtsState) Solar.Views.chat.onTtsState(); };
  }

  // ---------- PWA launch params: shortcuts (?view=…, ?action=new-chat), share target, file handlers ----------
  App.handleLaunchParams = function () {
    var sp = new URLSearchParams(location.search || '');
    var v = sp.get('view');
    if (v && VIEWS.indexOf(v) >= 0) App.setView(v);
    if (sp.get('action') === 'new-chat') App.newChat();
    var shareText = [sp.get('title'), sp.get('text'), sp.get('url')].filter(function (x) { return x && String(x).trim(); }).join('\n').trim();
    if (shareText) {
      App.setView('chat');
      if (Solar.Views.chat && Solar.Views.chat.setDraft) Solar.Views.chat.setDraft(shareText);
    }
    if ('launchQueue' in window && typeof window.launchQueue.setConsumer === 'function') {
      window.launchQueue.setConsumer(function (launchParams) {
        var files = (launchParams && launchParams.files) ? launchParams.files : [];
        if (!files.length) return;
        App.setView('chat');
        Promise.all(files.map(function (h) { try { return h.getFile(); } catch (e) { return null; } })).then(function (fl) {
          var list = fl.filter(Boolean);
          if (list.length && Solar.Views.chat && Solar.Views.chat.addFiles) Solar.Views.chat.addFiles(list);
        });
      });
    }
  };

  // =====================================================================================
  // Solar.ChromeOS — Glance Panel (live weather · live markets mini-list · active tasks)
  // and chat-empty quick prompt chips.
  // =====================================================================================
  var G = { weatherLoading: false, marketLoading: false, lastWeatherTry: 0, lastMarketTry: 0 };

  function glanceHead(key, right) {
    return '<div class="gl-card-head"><span class="gl-title">' + U.esc(U.t(key)) + '</span>' + (right || '') + '</div>';
  }

  function glanceWeatherHtml() {
    var snap = S.state.cache.weather;
    var head = glanceHead('cos.glanceWeather', '<button class="gl-link" type="button" data-nav="weather">' + U.esc(U.t('cos.glanceOpen')) + '</button>');
    if (!snap) {
      return head + '<div class="gl-skeleton"></div><div class="gl-skeleton" style="width:62%"></div>';
    }
    var cur = snap.current || {}, d0 = (snap.days || [])[0] || {};
    var unit = S.state.weather.units || 'F';
    var wRaw = Solar.DATA.weatherLabel(cur.code || 0, cur.isDay);
    var wname = Solar.I18n.wmo ? Solar.I18n.wmo(wRaw[0]) : wRaw[0];
    var t = Math.round(unit === 'C' ? cur.tempC : cur.tempC * 9 / 5 + 32);
    var hi = d0.maxC != null ? Solar.Weather.tempUnitText(d0.maxC, unit) : '';
    var lo = d0.minC != null ? Solar.Weather.tempUnitText(d0.minC, unit) : '';
    var upd = snap.fetchedAt ? U.clock(new Date(snap.fetchedAt)) : U.clock(new Date());
    return head +
      '<div class="gl-wx">' +
        '<span class="gl-wx-glyph">' + U.weatherGlyph(wRaw[1], 30) + '</span>' +
        '<div class="gl-wx-main">' +
          '<div class="gl-wx-temp">' + t + '°<span>' + unit + '</span></div>' +
          '<div class="gl-wx-cond">' + U.esc(wname) + '</div>' +
          '<div class="gl-wx-place">' + U.esc(snap.place || '') + (hi ? ' · H ' + hi + ' L ' + lo : '') + '</div>' +
        '</div>' +
      '</div>' +
      '<div class="gl-meta"><span class="live-chip ' + (snap.live !== false ? 'on' : 'saved') + '"><i class="dot"></i> ' +
        U.esc(U.t(snap.live !== false ? 'cards.liveUpdated' : 'cards.savedUpdated', { t: upd })) + '</span></div>';
  }

  function glanceMarketsHtml() {
    var snap = S.state.cache.market;
    var head = glanceHead('cos.glanceMarkets', '<button class="gl-link" type="button" data-nav="markets">' + U.esc(U.t('cos.glanceAll')) + '</button>');
    if (!snap || !snap.quotes || !snap.quotes.length) {
      return head + '<div class="gl-skeleton"></div><div class="gl-skeleton"></div><div class="gl-skeleton" style="width:68%"></div>';
    }
    var tickers = (Solar.DATA.MARKET_TICKERS || []).slice(0, 4);
    var rows = tickers.map(function (t) {
      var q = snap.quotes.filter(function (x) { return x.key === t.key; })[0];
      if (!q) return '';
      var pct = Solar.Markets.changePct(q);
      var up = pct != null ? pct >= 0 : true;
      return '<button class="gl-mk-row" type="button" data-nav="markets">' +
        '<span class="gl-mk-id"><span class="gl-mk-name">' + U.esc(t.name) + '</span><span class="gl-mk-sym">' + U.esc(t.symbol) + '</span></span>' +
        '<span class="gl-mk-px">' + Solar.Markets.priceText(q.price) + '</span>' +
        (pct != null ? '<span class="chg ' + (up ? 'up' : 'down') + '">' + (up ? '▲' : '▼') + ' ' + (up ? '+' : '') + pct.toFixed(2) + '%</span>' : '') +
      '</button>';
    }).join('');
    var upd = snap.fetchedAt ? U.clock(new Date(snap.fetchedAt)) : U.clock(new Date());
    return head + '<div class="gl-mk-list">' + (rows || '<div class="gl-empty">' + U.esc(U.t('cos.glanceLoading')) + '</div>') + '</div>' +
      '<div class="gl-meta"><span class="live-chip ' + (snap.live ? 'on' : 'saved') + '"><i class="dot"></i> ' +
        U.esc(U.t(snap.live ? 'cards.liveUpdated' : 'cards.savedUpdated', { t: upd })) + '</span></div>';
  }

  function glanceTasksHtml() {
    var tasks = S.state.tasks || [];
    var active = tasks.filter(function (t) { return !t.done; });
    var head = glanceHead('cos.glanceTasks', active.length ? '<span class="gl-count">' + active.length + '</span>' : '');
    var rows = active.slice(0, 6).map(function (t) {
      return '<div class="gl-task" data-gl-task-row="' + U.esc(t.id) + '">' +
        '<button class="gl-task-check" type="button" data-glance-task="' + U.esc(t.id) + '" aria-label="' + U.esc(U.t('tasks.toggleTask')) + '" title="' + U.esc(U.t('tasks.toggleTask')) + '">' + U.icon('i-check', 13, '', 2.4) + '</button>' +
        '<span class="gl-task-title">' + U.esc(t.title) + '</span>' +
      '</div>';
    }).join('');
    return head +
      '<div class="gl-task-add"><input id="glance-task-input" type="text" placeholder="' + U.esc(U.t('cos.glanceAddTask')) + '" aria-label="' + U.esc(U.t('cos.glanceAddTask')) + '" autocomplete="off"/>' +
        '<button type="button" data-glance-add="1" aria-label="' + U.esc(U.t('tasks.addTask')) + '">' + U.icon('i-plus', 17) + '</button></div>' +
      (rows || '<div class="gl-empty">' + U.esc(U.t('cos.glanceNoTasks')) + '</div>');
  }

  function renderGlanceWeather() { var el = document.getElementById('glance-weather'); if (el) el.innerHTML = glanceWeatherHtml(); }
  function renderGlanceMarkets() { var el = document.getElementById('glance-markets'); if (el) el.innerHTML = glanceMarketsHtml(); }
  function renderGlanceTasks() { var el = document.getElementById('glance-tasks'); if (el) el.innerHTML = glanceTasksHtml(); }

  function ensureGlanceWeather(force) {
    var st = S.state;
    var fresh = st.cache.weather && Date.now() - (st.cache.weatherAt || 0) < 5 * 60000;
    if (!force && fresh) return;
    if (G.weatherLoading || Date.now() - G.lastWeatherTry < 8000) return;
    G.weatherLoading = true; G.lastWeatherTry = Date.now();
    Solar.Weather.fetchForPlace({ place: st.weather.place, admin: st.weather.admin, country: st.weather.country, lat: st.weather.lat, lon: st.weather.lon })
      .then(function (snap) {
        st.cache.weather = snap; st.cache.weatherAt = snap.fetchedAt; S.save();
        renderGlanceWeather();
        if (App.view === 'weather' && Solar.Views.weather) Solar.Views.weather.render();
      })
      .catch(function () {})
      .then(function () { G.weatherLoading = false; });
  }

  function ensureGlanceMarket(force) {
    var st = S.state;
    var fresh = st.cache.market && Date.now() - (st.cache.marketAt || 0) < 120000;
    if (!force && fresh) return;
    if (G.marketLoading || Date.now() - G.lastMarketTry < 8000) return;
    G.marketLoading = true; G.lastMarketTry = Date.now();
    Solar.Markets.fetchStocks()
      .then(function (snap) {
        if (snap && snap.live) { st.cache.market = snap; st.cache.marketAt = snap.fetchedAt; S.save(); renderGlanceMarkets(); }
      })
      .catch(function () {})
      .then(function () { G.marketLoading = false; });
  }

  function updateGlanceDate() {
    var el = document.getElementById('cos-glance-date');
    if (!el) return;
    try { el.textContent = new Date().toLocaleDateString('en-US', { weekday: 'short', month: 'short', day: 'numeric' }); }
    catch (e) { el.textContent = ''; }
  }

  function decorateChatEmpty() {
    var col = document.getElementById('chat-col');
    if (!col) return;
    var empty = col.querySelector('.chat-empty');
    var existing = col.querySelector('.cos-suggest');
    if (empty && !existing) {
      var box = document.createElement('div');
      box.className = 'cos-suggest';
      box.setAttribute('role', 'group');
      box.setAttribute('aria-label', U.t('cos.suggestLabel'));
      [['cos.suggest1', 'i-wand'], ['cos.suggest2', 'i-tabNews'], ['cos.suggest3', 'i-calendar'], ['cos.suggest4', 'i-bolt']].forEach(function (p) {
        var b = document.createElement('button');
        b.type = 'button';
        b.className = 'cos-suggest-chip';
        b.dataset.suggest = U.t(p[0]);
        b.innerHTML = U.icon(p[1], 15) + '<span>' + U.esc(U.t(p[0])) + '</span>';
        box.appendChild(b);
      });
      empty.appendChild(box);
    } else if (!empty && existing) {
      existing.remove();
    }
  }

  var chatObserver = null;
  var chatObservedEl = null;
  function attachChatObserver() {
    var col = document.getElementById('chat-col');
    if (!col || !window.MutationObserver) return;
    if (chatObservedEl === col) return;
    chatObservedEl = col;
    if (chatObserver) chatObserver.disconnect();
    chatObserver = new MutationObserver(function () { decorateChatEmpty(); });
    chatObserver.observe(col, { childList: true });
  }
  var ChromeOS = {
    init: function () {
      renderGlanceWeather();
      renderGlanceMarkets();
      renderGlanceTasks();
      updateGlanceDate();
      ensureGlanceWeather(false);
      ensureGlanceMarket(false);
      var gl = document.getElementById('cos-glance');
      if (gl) {
        gl.addEventListener('click', function (e) {
          var chk = e.target.closest('[data-glance-task]');
          if (chk) {
            var id = chk.dataset.glanceTask;
            var t = (S.state.tasks || []).filter(function (x) { return x.id === id; })[0];
            if (t) {
              t.done = !t.done;
              S.save();
              renderGlanceTasks();
              if (App.view === 'tasks') App.refreshView();
            }
            return;
          }
          var add = e.target.closest('[data-glance-add]');
          if (add) {
            var inp = document.getElementById('glance-task-input');
            var v = inp ? inp.value.trim() : '';
            if (v) {
              S.addTask(v, 'Medium', '');
              renderGlanceTasks();
              if (App.view === 'tasks') App.refreshView();
            }
          }
        });
        gl.addEventListener('keydown', function (e) {
          if (e.key === 'Enter' && e.target && e.target.id === 'glance-task-input') {
            e.preventDefault();
            var v = e.target.value.trim();
            if (v) {
              S.addTask(v, 'Medium', '');
              renderGlanceTasks();
              if (App.view === 'tasks') App.refreshView();
            }
          }
        });
      }
      attachChatObserver();
    },
    onViewChange: function (name) {
      if (name === 'chat') { attachChatObserver(); decorateChatEmpty(); }
      if (name === 'tasks') renderGlanceTasks();
      if (name === 'weather') ensureGlanceWeather(false);
      if (name === 'markets') ensureGlanceMarket(false);
      updateGlanceDate();
    },
    onSplashDone: function () { updateGlanceDate(); },
    refreshGlance: function (force) {
      renderGlanceWeather();
      renderGlanceMarkets();
      renderGlanceTasks();
      updateGlanceDate();
      if (force) { ensureGlanceWeather(true); ensureGlanceMarket(true); }
      else { ensureGlanceWeather(false); ensureGlanceMarket(false); }
    },
    decorateChatEmpty: decorateChatEmpty
  };
  Solar.ChromeOS = ChromeOS;

  // CSP-safe image fallback: hide broken favicons / thumbnails marked with data-hide-onerror
  document.addEventListener('error', function (e) {
    var el = e.target;
    if (!el || !el.getAttribute) return;
    var mode = el.getAttribute('data-hide-onerror');
    if (!mode) return;
    if (mode === 'parent' && el.parentNode) el.parentNode.style.display = 'none';
    else el.style.display = 'none';
  }, true);

  // ---------- boot ----------
  App.init = function () {
    if (App.initialized) return;
    App.initialized = true;
    S.load();
    if (S.state.glanceCollapsed) document.body.classList.add('glance-collapsed');
    if (S.state.railExpanded) document.body.classList.add('rail-expanded');
    if (Solar.I18n) {
      Solar.I18n.onChange(function () {
        if (!Solar.Views) return;
        Solar.I18n.applyStatic(document);
        App.updateAnonymousUi();
        paintShell();
        App.applyTheme();
        App.syncGlanceButton();
        var v = Solar.Views[App.view];
        if (v && v._inited && v.render) { try { v.render(); } catch (e) {} }
        if (Solar.Views.chat && Solar.Views.chat.refreshComposer) { try { Solar.Views.chat.refreshComposer(); } catch (e2) {} }
        ChromeOS.refreshGlance();
      });
      Solar.I18n.init();
    }
    paintShell();
    App.applyMode();
    App.applyTheme();
    App.applyMotion();
    App.runSplash();
    ChromeOS.init();
    bindShell();
    App.setView('chat');
    App.updateAnonymousUi();
    App.setCapsule('Solar', false);
    App.setRail(document.body.classList.contains('rail-expanded'));
    App.syncGlanceButton();

    if (!S.state.welcomed) Solar.Views.welcome.open();
    App.handleLaunchParams();

    if ('serviceWorker' in navigator && /^https?:/.test(location.protocol)) {
      window.addEventListener('load', function () {
        navigator.serviceWorker.register('sw.js').catch(function () {});
      });
    }
  };

  document.addEventListener('DOMContentLoaded', App.init);
  Solar.App = App;
})();
