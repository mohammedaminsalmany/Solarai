// Solar Web 7.1.0 — app shell: layout (desktop ≥900px / mobile <900px), routing, theme, shortcuts, PWA,
// the launch motion-logo splash (both layouts, every fresh load), and the exact Android 3.4.7
// dynamic header mark state machine (10 BrandMarkState icons).
window.Solar = window.Solar || {};

(function () {
  var U = Solar.U, S = Solar.Store;
  var App = { view: 'chat', initialized: false, listening: false };

  // ---------- 6.6.0 — Android 3.4.7 BrandMarkState: exact icon per header state ----------
  // Verbatim priority from Solar Android 3.4.7 BrandMarkMotion.kt `brandMarkState()`:
  // anonymous > listening > (idle when not generating) > device > creatingImage > readingPages >
  // searching > reviewingFiles > writing > thinking.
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

  // 7.0.0 — phase labels are localized; match both the current UI language and the English key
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

  // Render the 31×31 header mark for one BrandMarkState. Frame is completely still (no jump/wobble).
  function paintMark(state) {
    var ch = document.getElementById('mob-char');
    if (!ch) return;
    if (ch.dataset.markState === state) return;
    ch.dataset.markState = state;
    if (state === 'IDLE') {
      ch.innerHTML = App.characterSvg(31);
    } else {
      var key = App.MARK_ICON[state] || 'app';
      var cls = 'mob-char-img' + (state === 'LISTENING' ? ' mob-char-listen' : '');
      ch.innerHTML = '<img class="' + cls + '" data-mark-state="' + state + '" src="' + Solar.asset(key) + '" alt="' + state.toLowerCase().replace(/_/g, ' ') + '" width="31" height="31"/>';
    }
  }

  App.renderMark = function () {
    var ch = document.getElementById('mob-char');
    if (!ch) return;
    var anon = !!S.state.anonymous;
    var T = function (k) { return Solar.I18n ? Solar.I18n.t(k) : k; };
    ch.title = anon ? T('app.exitAnon') : T('app.enterAnon');
    ch.setAttribute('aria-label', anon ? T('app.exitAnon') : T('app.enterAnon'));
    var state = App.brandMarkState();
    App.mark.state = state;
    paintMark(state);
  };

  // Renders one exact Android header mark state directly (used by the states contact-sheet test hook).
  App.applyMarkState = function (state) {
    App.mark.state = state;
    var ch = document.getElementById('mob-char');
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
  var VIEWS = ['chat', 'explore', 'news', 'ideas', 'tasks', 'history', 'settings'];

  // ---------- animated Solar character (frame strictly still — only eyes & mouth move) ----------
  App.characterSvg = function (size) {
    size = size || 34;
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

  App.applyTheme = function () {
    var dark = S.resolvedDark();
    document.documentElement.dataset.theme = dark ? 'dark' : 'light';
    // 6.8.0 — both media-scoped theme-color metas follow the resolved app theme (#FFFFFF / #0A0A0C)
    U.$$('meta[name="theme-color"]').forEach(function (m) { m.setAttribute('content', dark ? '#0A0A0C' : '#FFFFFF'); });
  };

  // ---------- 6.8.0 — launch motion logo (both mobile & desktop, shown on every fresh load) ----------
  // The overlay is already painted by inline CSS; this only arms the emblem and the timed fade-out:
  // hold ~1.35 s, fade ~0.32 s, then display:none + pointer-events:none + aria-hidden so it never blocks
  // the app. Reduced motion (prefers-reduced-motion OR Settings → Reduce motion) = calm static fade.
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
    if (!el) {
      html.dataset.splash = 'done';
      App.splashDone = true;
      return;
    }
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
      }, fade);
    }, hold);
  };

  App.applyLayout = function () {
    var desktop = window.matchMedia('(min-width: 900px)').matches;
    var wasDesktop = document.body.dataset.layout === 'desktop';
    document.body.dataset.layout = desktop ? 'desktop' : 'mobile';
    // Android mobile tab 2 is News; desktop rail tab 2 is Explore — keep the same position when the layout flips
    if (desktop && App.view === 'news') App.setView('explore');
    else if (!desktop && App.view === 'explore') App.setView('news');
    // 6.7.0 — resizing a desktop session down to mobile closes Coding Studio (mobile has no code editor).
    if (!desktop && Solar.Views.studio && Solar.Views.studio.isOpen && Solar.Views.studio.isOpen()) Solar.Views.studio.close();
    return wasDesktop;
  };

  // 6.7.0 — one reduced-motion check shared by every JS-driven animation:
  // prefers-reduced-motion OR Settings → Appearance → Reduce motion (Android animator scale 0).
  App.reducedMotion = function () {
    if (S.state.settings && S.state.settings.reduceMotion) return true;
    try { return !!(window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches); } catch (e) { return false; }
  };
  App.applyMotion = function () {
    document.documentElement.dataset.reduceMotion = (S.state.settings && S.state.settings.reduceMotion) ? '1' : '0';
  };

  // Android 3.4.7 header status capsule: "Solar" idle, live phase while generating / listening.
  // 6.7.0 — AnimatedContent cross-fade + scaleIn(.92, Snappy) on the label and a Gentle-settled width change.
  App.setCapsule = function (text, active) {
    var cap = document.getElementById('mob-capsule');
    var tx = document.getElementById('mob-capsule-text');
    var T = function (k) { return Solar.I18n ? Solar.I18n.t(k) : k; };
    var brand = T('app.brand');
    var label = (!text || text === 'Solar') ? brand : text;
    var prevLabel = tx ? tx.textContent : label;
    var reduce = App.reducedMotion();
    if (tx && prevLabel !== label) {
      var oldW = cap ? cap.getBoundingClientRect().width : 0;
      if (!reduce && cap) {
        var ghost = document.createElement('span');
        ghost.className = 'cap-ghost';
        ghost.setAttribute('aria-hidden', 'true');
        ghost.textContent = prevLabel;
        cap.appendChild(ghost);
        setTimeout(function () { if (ghost.parentNode) ghost.parentNode.removeChild(ghost); }, 200);
      }
      tx.textContent = label;
      if (!reduce) {
        tx.classList.remove('cap-in'); void tx.offsetWidth; tx.classList.add('cap-in');
        if (cap) {
          var newW = cap.getBoundingClientRect().width;
          if (Math.abs(newW - oldW) > 1 && cap.animate) {
            try {
              // Android animateContentSize(clip = false): let the label overflow while the pill widens
              // (no ellipsis while growing), then settle back to auto width.
              cap.classList.add('cap-sizing');
              var anim = cap.animate([{ width: oldW + 'px' }, { width: newW + 'px' }], { duration: 280, easing: 'cubic-bezier(.22,.98,.30,1.04)' });
              anim.onfinish = function () { cap.classList.remove('cap-sizing'); };
              setTimeout(function () { cap.classList.remove('cap-sizing'); }, 320);
            } catch (e) {}
          }
        }
      }
    }
    if (cap) cap.classList.toggle('active', !!active);
    App.mark.status = label === brand ? '' : label;
    App.mark.generating = !!active && !App.listening;
    App.renderMark();
  };

  // 6.5.0/6.6.0 — Android 3.4.7 listening state: the header capsule reads "Listening…" (with the
  // pulsing dot) and the header mark switches to the listening icon (cupped hands + sound waves).
  // Priority matches Android: anonymous (spy) > listening > every other dynamic state.
  App.setListening = function (on) {
    App.listening = !!on;
    if (on) {
      App.setCapsule(Solar.I18n ? Solar.I18n.t('phase.listening') : 'Listening…', true);
    } else {
      if (App.view === 'chat') App.setCapsule('Solar', false);
      else { App.mark.status = ''; App.mark.generating = false; }
    }
    App.updateAnonymousUi();
  };

  function currentView() { return App.view; }

  App.setView = function (name, opts) {
    if (VIEWS.indexOf(name) < 0) name = 'chat';
    var mobile = document.body.dataset.layout !== 'desktop';
    if (mobile && name === 'explore') name = 'news';
    if (!mobile && name === 'news') name = 'explore';
    var prevView = App.view;
    // Android 3.4.7 — leaving Chat cancels an active voice session.
    if (name !== 'chat' && Solar.Views.chat && Solar.Views.chat.cancelVoice) Solar.Views.chat.cancelVoice();
    App.view = name;
    document.body.dataset.view = name;
    U.$$('.view').forEach(function (v) { v.classList.toggle('active', v.id === 'view-' + name); v.classList.remove('view-in-right', 'view-in-left'); });
    U.$$('[data-nav]').forEach(function (b) { b.classList.toggle('active', b.dataset.nav === name); });
    U.$$('.tab-btn').forEach(function (b) {
      b.classList.toggle('active', b.dataset.nav === name);
      b.classList.remove('tab-pop');
    });
    var root = document.getElementById('view-' + name);
    var view = Solar.Views[name];
    if (view) {
      if (!view._inited) { view.init(root); view._inited = true; }
      view.render(opts || {});
    }
    // 6.7.0 — Android tab switch: tab icon spring bounce 1 → 1.15 → 1 and a 280 ms slide + fade screen transition.
    if (prevView && prevView !== name && !App.reducedMotion()) {
      var order = mobile ? ['chat', 'news', 'ideas', 'tasks'] : ['chat', 'explore', 'ideas', 'tasks', 'history', 'settings'];
      var from = order.indexOf(prevView), to = order.indexOf(name);
      if (root && from >= 0 && to >= 0) {
        root.classList.add(to > from ? 'view-in-right' : 'view-in-left');
        setTimeout(function () { if (root) root.classList.remove('view-in-right', 'view-in-left'); }, 320);
      }
      var tabBtn = document.querySelector('.tab-btn[data-nav="' + name + '"]');
      if (tabBtn && mobile) {
        tabBtn.classList.add('tab-pop');
        setTimeout(function () { if (tabBtn) tabBtn.classList.remove('tab-pop'); }, 460);
      }
    }
    App.updateAnonymousUi();
    if (name !== 'chat') { App.setMarkFlags({ generating: false, creatingImage: false, readingPages: false, reviewingFiles: false, writing: false, deviceActive: false }); App.setCapsule('Solar', false); }
  };

  App.refreshView = function () {
    var view = Solar.Views[App.view];
    if (view) view.render();
  };

  App.updateAnonymousUi = function () {
    var anon = !!S.state.anonymous;
    document.body.classList.toggle('anonymous', anon);
    var b1 = document.getElementById('anon-btn-desk');
    if (b1) {
      var T = function (k) { return Solar.I18n ? Solar.I18n.t(k) : k; };
      b1.classList.toggle('on', anon);
      b1.title = anon ? T('app.anonOn') : T('app.anon');
      b1.setAttribute('aria-label', anon ? T('app.exitAnon') : T('app.enterAnon'));
      b1.setAttribute('aria-pressed', anon ? 'true' : 'false');
    }
    // 6.6.0 — the dynamic header mark follows the exact Android 3.4.7 state priority
    // (anonymous spy icon wins over listening / generating / everything else).
    App.renderMark();
  };

  // 6.6.0 — silent toggle (Android 3.4.7): the header spy icon + back pose are the only feedback.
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

  // ---------- command palette (Ctrl/Cmd+K) ----------
  function openCommandPalette() {
    if (document.getElementById('cmdk')) return;
    var T = function (k) { return Solar.I18n ? Solar.I18n.t(k) : k; };
    var wrap = document.createElement('div');
    wrap.id = 'cmdk';
    wrap.className = 'cmdk-scrim';
    wrap.innerHTML = '<div class="cmdk-card" role="dialog" aria-modal="true" aria-label="' + U.esc(T('app.cmdkLabel')) + '">' +
      '<div class="cmdk-input-row">' + U.icon('i-search', 18) + '<input id="cmdk-input" class="cmdk-input" type="text" placeholder="' + U.esc(T('app.cmdkPlaceholder')) + '" autocomplete="off" /></div>' +
      '<div id="cmdk-list" class="cmdk-list"></div></div>';
    document.body.appendChild(wrap);
    var input = wrap.querySelector('#cmdk-input'), list = wrap.querySelector('#cmdk-list');
    var items = [];
    function build(q) {
      q = (q || '').trim().toLowerCase();
      items = [];
      var cmds = [
        { icon: 'i-chatPlus', title: T('app.newChat'), run: function () { App.newChat(); } },
        { icon: 'i-tabChat', title: T('app.cmdkGoChat'), run: function () { App.setView('chat'); } },
        { icon: 'i-tabNews', title: T('app.cmdkGoExplore'), run: function () { App.setView('explore'); } },
        { icon: 'i-tabIdeas', title: T('app.cmdkGoIdeas'), run: function () { App.setView('ideas'); } },
        { icon: 'i-tabTasks', title: T('app.cmdkGoTasks'), run: function () { App.setView('tasks'); } },
        { icon: 'i-history', title: T('app.cmdkGoHistory'), run: function () { App.setView('history'); } },
        { icon: 'i-settings', title: T('app.cmdkGoSettings'), run: function () { App.setView('settings'); } },
        { icon: 'i-ghost', title: S.state.anonymous ? T('app.cmdkAnonOff') : T('app.cmdkAnonOn'), run: function () { App.toggleAnonymous(); } },
        { icon: 'i-moon', title: T('app.cmdkTheme'), run: function () { S.state.theme = S.resolvedDark() ? 'light' : 'dark'; S.save(); App.applyTheme(); App.refreshView(); } }
      ];
      cmds.forEach(function (c) { if (!q || c.title.toLowerCase().indexOf(q) >= 0) items.push(c); });
      if (!S.state.anonymous) {
        S.state.chats.forEach(function (c) {
          if (q && (c.title || '').toLowerCase().indexOf(q) < 0) return;
          items.push({ icon: 'i-chat', title: c.title || T('app.newChat'), sub: T('app.cmdkChatSub', { t: U.timeShortAgo(c.updatedAt) }), run: function () { S.state.activeChatId = c.id; App.setView('chat'); } });
        });
      }
      (Solar.DATA.IDEAS || []).forEach(function (idea) {
        if (q && (idea.title + ' ' + idea.prompt).toLowerCase().indexOf(q) < 0) return;
        items.push({ icon: Solar.U.iconForIdea(idea.icon), title: idea.title, sub: T('app.cmdkIdeaSub', { c: idea.cat }), run: function () { App.startChatWithPrompt(idea.prompt); } });
      });
      if (!items.length) list.innerHTML = '<div class="cmdk-empty">' + U.esc(T('app.cmdkEmpty')) + '</div>';
      else list.innerHTML = items.slice(0, 12).map(function (it, i) {
        return '<button class="cmdk-item ' + (i === 0 ? 'sel' : '') + '" data-cmdk-i="' + i + '">' + U.icon(it.icon, 17) + '<span class="cmdk-item-title">' + U.esc(it.title) + '</span>' + (it.sub ? '<span class="cmdk-item-sub">' + U.esc(it.sub) + '</span>' : '') + '</button>';
      }).join('');
    }
    build('');
    input.focus();
    input.addEventListener('input', function () { build(input.value); });
    input.addEventListener('keydown', function (e) {
      if (e.key === 'Enter') { e.preventDefault(); if (items[0]) { close(); items[0].run(); } }
    });
    list.addEventListener('click', function (e) {
      var b = e.target.closest('[data-cmdk-i]');
      if (!b) return;
      var it = items[+b.dataset.cmdkI];
      close();
      if (it) it.run();
    });
    function close() { wrap.remove(); window.removeEventListener('keydown', onKey, true); }
    function onKey(e) { if (e.key === 'Escape') { e.stopPropagation(); close(); } }
    window.addEventListener('keydown', onKey, true);
    wrap.addEventListener('pointerdown', function (e) { if (e.target === wrap) close(); });
  }
  App.openCommandPalette = openCommandPalette;

  App.startChatWithPrompt = function (prompt) {
    if (!S.state.anonymous) {
      // start a fresh chat for the prompt
      S.newChat();
    } else S.anonChat = S.makeChat(true);
    App.setView('chat');
    var chat = Solar.Views.chat;
    if (chat && chat.sendPrompt) chat.sendPrompt(prompt);
  };

  // ---------- shell icons ----------
  function paintShell() {
    var q = function (s) { return document.querySelector(s); };
    q('#anon-btn-desk').innerHTML = U.icon('i-ghost', 17);
    q('#mob-history').innerHTML = U.icon('k-menu_2_linear', 24);
    q('#mob-new').innerHTML = U.icon('k-pen_new_round_linear', 24);
    var railNew = q('.rail-new');
    railNew.innerHTML = U.icon('i-plus', 18, 'rail-plus', 2.1);
    var navIcons = { chat: 'i-tabChat', explore: 'i-tabNews', ideas: 'i-tabIdeas', tasks: 'i-tabTasks', history: 'i-history', settings: 'i-settings' };
    U.$$('.rail-btn').forEach(function (b) {
      var n = b.dataset.nav;
      b.innerHTML = U.icon(navIcons[n] || 'i-chat', 20);
    });
    // Android 3.4.7 tab bar: genuine Solar tab icons — linear inactive, bold active, 26 dp, icon only
    var tabIcons = { chat: ['i-tabChat', 'i-tabChatBold'], news: ['i-tabNews', 'i-tabNewsBold'], ideas: ['i-tabIdeas', 'i-tabIdeasBold'], tasks: ['i-tabTasks', 'i-tabTasksBold'] };
    U.$$('.tab-btn').forEach(function (b) {
      var ic = tabIcons[b.dataset.nav];
      b.querySelector('.tab-ico').innerHTML = '<span class="ico-off">' + U.icon(ic[0], 26) + '</span><span class="ico-on">' + U.icon(ic[1], 26) + '</span>';
    });
  }

  function bindShell() {
    document.body.addEventListener('click', function (e) {
      var nav = e.target.closest('[data-nav]');
      if (nav) {
        var n = nav.dataset.nav;
        App.setView(n);
        return;
      }
      var act = e.target.closest('[data-act="new-chat"]');
      if (act) { App.newChat(); return; }
      if (e.target.closest('#anon-btn-desk') || e.target.closest('#mob-char')) { App.toggleAnonymous(); return; }
      if (e.target.closest('#mob-new')) { App.newChat(); return; }
    });

    window.addEventListener('keydown', function (e) {
      var mod = e.ctrlKey || e.metaKey;
      var tag = (e.target && e.target.tagName) || '';
      var typing = /INPUT|TEXTAREA|SELECT/.test(tag) || (e.target && e.target.isContentEditable);
      if (mod && e.key.toLowerCase() === 'k') { e.preventDefault(); openCommandPalette(); return; }
      if (mod && e.key.toLowerCase() === 'n') { e.preventDefault(); App.newChat(); return; }
      if (mod && !e.shiftKey && /^[1-5]$/.test(e.key)) {
        e.preventDefault();
        var order = ['chat', 'explore', 'ideas', 'tasks', 'history'];
        App.setView(order[parseInt(e.key, 10) - 1]);
        return;
      }
      if (e.key === 'Escape') {
        if (Solar.Views.chat && Solar.Views.chat.isVoiceListening && Solar.Views.chat.isVoiceListening()) { Solar.Views.chat.cancelVoice(); return; }
        if (Solar.Views.chat && Solar.Views.chat.isSourcesOpen && Solar.Views.chat.isSourcesOpen()) { Solar.Views.chat.closeSourcesDrawer(); return; }
        if (Solar.UI.isPopoverOpen()) { Solar.UI.closePopover(); return; }
        if (Solar.Views.studio && Solar.Views.studio.isOpen && Solar.Views.studio.isOpen()) { Solar.Views.studio.close(); return; }
      }
    });

    var mqLayout = window.matchMedia('(max-width: 899px)');
    var onLayout = function () { App.applyLayout(); App.refreshView(); };
    if (mqLayout.addEventListener) mqLayout.addEventListener('change', onLayout); else mqLayout.addListener(onLayout);

    var mqDark = window.matchMedia('(prefers-color-scheme: dark)');
    var onTheme = function () { if (S.state.theme === 'system') { App.applyTheme(); App.refreshView(); } };
    if (mqDark.addEventListener) mqDark.addEventListener('change', onTheme); else mqDark.addListener(onTheme);

    // TTS state → chat re-render button
    Solar.TTS.onState = function () { if (App.view === 'chat' && Solar.Views.chat && Solar.Views.chat.onTtsState) Solar.Views.chat.onTtsState(); };
  }

  App.init = function () {
    if (App.initialized) return;
    App.initialized = true;
    S.load();
    // 7.0.0 — English-only UI: no locale detection, no language switching, no IP lookup
    if (Solar.I18n) {
      Solar.I18n.onChange(function () {
        if (!Solar.Views) return;
        Solar.I18n.applyStatic(document);
        App.updateAnonymousUi();
        if (App.view === 'chat') App.setCapsule('Solar', false);
        var v = Solar.Views[App.view];
        if (v && v._inited && v.render) { try { v.render(); } catch (e) {} }
        if (Solar.Views.chat && Solar.Views.chat.refreshComposer) { try { Solar.Views.chat.refreshComposer(); } catch (e2) {} }
      });
      Solar.I18n.init();
    }
    App.applyTheme();
    App.applyMotion();
    App.runSplash();
    App.applyLayout();
    paintShell();
    bindShell();
    App.setView('chat');
    App.updateAnonymousUi();
    App.setCapsule('Solar', false);

    // Welcome onboarding (first visit)
    if (!S.state.welcomed) {
      Solar.Views.welcome.open();
    }

    // PWA service worker
    if ('serviceWorker' in navigator && /^https?:/.test(location.protocol)) {
      window.addEventListener('load', function () {
        navigator.serviceWorker.register('sw.js').catch(function () {});
      });
    }
  };

  document.addEventListener('DOMContentLoaded', App.init);
  Solar.App = App;
})();
