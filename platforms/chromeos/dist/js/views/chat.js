// Solar ChromeOS 1.0.0 — Chat view: messages, composer, Android-exact voice-to-text, Android 3.4.7 image & file recognition (vision), live cards, search + sources drawer, coding & image cards
window.Solar = window.Solar || {}; Solar.Views = Solar.Views || {};

(function () {
  var U = Solar.U, S = Solar.Store;
  var C = {};

  var rootEl = null;
  var scroller = null, col = null, composerEl = null, inputEl = null, sendBtn = null;
  var replyQuote = null;
  var attachments = [];
  var pendingFileBytes = {}; // attachment id → Uint8Array (in memory only until analyzed)
  var MAX_ATTACH = 10;       // Android 3.4.7: up to 10 attachments
  var busy = false;
  var abortCtl = null;
  var sourceDrawerId = null;
  var expandedDays = {};
  var expandedThought = {};
  var mobileGreet = null, mobileGreetAnon = null, mobileGreetTimer = null;
  var seenMsgIds = {};      // 6.7.0 — ids already on screen (their bubbleEnter has played)

  function isMobile() { return U.isMobile(); }

  // 7.0.0 — English-only UI: every label and response card is English (dir="ltr" lang="en").
  // User message bubbles use dir="auto" so a Persian/Arabic message still reads naturally.
  function T(key, vars) { return (Solar.I18n && Solar.I18n.t) ? Solar.I18n.t(key, vars) : key; }
  function uiLang() { return 'en'; }
  function msgLangFor(m) { return 'en'; }
  function msgT(m, key, vars) { return T(key, vars); }
  function msgDir(m) { return 'ltr'; }

  // 7.0.0 — crisp file-type badges (ext + category) for composer chips and sent bubbles
  function fileMeta(name, type) {
    var ext = (String(name || '').split('.').pop() || '').toLowerCase();
    if (ext === String(name || '').toLowerCase()) ext = '';
    var cat = 'file';
    if (/^image\//.test(type || '') || /^(png|jpe?g|gif|webp|bmp|svg|avif|heic|heif)$/.test(ext)) cat = 'image';
    else if (ext === 'pdf') cat = 'pdf';
    else if (/^(docx?|odt|rtf|pptx?|odp|pages|txt|md|markdown|epub)$/.test(ext)) cat = 'doc';
    else if (/^(xlsx?|ods|csv|tsv)$/.test(ext)) cat = 'sheet';
    else if (/^(json|xml|yaml|yml|toml|ini|env|conf|cfg)$/.test(ext)) cat = 'data';
    else if (/^(js|mjs|cjs|ts|tsx|jsx|py|rb|go|rs|java|kt|kts|swift|c|h|cpp|hpp|cs|php|sh|bash|zsh|sql|html?|css|scss|sass|less|vue|svelte|dart|lua)$/.test(ext)) cat = 'code';
    else if (/^(zip|rar|7z|tar|gz|bz2|xz|jar|apk|epub)$/.test(ext)) cat = 'archive';
    else if (/^(mp3|wav|m4a|ogg|flac|aac|wma|mp4|webm|mov|mkv|avi|m4v)$/.test(ext)) cat = 'media';
    else if (/^text\//.test(type || '') || /^(srt|vtt|log)$/.test(ext)) cat = 'text';
    var badge = ext ? ext.toUpperCase().slice(0, 5) : (cat === 'image' ? 'IMG' : 'FILE');
    return { ext: ext, badge: badge, cat: cat, typeKey: 'chat.fileType.' + (cat === 'file' ? 'file' : cat) };
  }
  function fileBadgeHtml(a, cls) {
    var meta = fileMeta(a.name, a.type);
    return '<span class="attach-badge fb-' + meta.cat + (cls ? ' ' + cls : '') + '">' + U.esc(meta.badge) + '</span>';
  }

  // ---------- weather chart hover (shared by Explore + Chat cards) ----------
  Solar.Cards.weatherHover = function (chartEl, snap, unit, metric) {
    if (!chartEl || chartEl._hoverBound) return;
    chartEl._hoverBound = true;
    var tip = chartEl.querySelector('[data-wx-tip]');
    var line = chartEl.querySelector('.wx-hover-line');
    var dot = chartEl.querySelector('.wx-hover-dot');
    var hours = snap.hours || [];
    if (!hours.length) return;
    var W = 900, H = 190, padT = 16, padB = 26, padR = 44;
    var innerW = W - padR, innerH = H - padT - padB, step = innerW / (hours.length - 1);
    function vals() {
      return hours.map(function (h) {
        if (metric === 'precip') return h.precipProb || 0;
        if (metric === 'wind') return unit === 'C' ? h.windKmh : h.windKmh * 0.621371;
        return unit === 'C' ? h.tempC : h.tempC * 9 / 5 + 32;
      });
    }
    function show(ev) {
      var rect = chartEl.getBoundingClientRect();
      var x = (ev.clientX - rect.left) / rect.width * W;
      var i = Math.round(x / step);
      i = Math.max(0, Math.min(hours.length - 1, i));
      var v = vals();
      var min = Math.min.apply(null, v), max = Math.max.apply(null, v);
      if (metric === 'precip') { min = 0; max = Math.max(100, max); }
      if (max - min < (metric === 'precip' ? 10 : 2)) max = min + (metric === 'precip' ? 10 : 2);
      var span = max - min;
      var px = i * step, py = padT + innerH - ((v[i] - min) / span) * innerH;
      if (line) { line.setAttribute('x1', px); line.setAttribute('x2', px); line.style.display = ''; }
      if (dot) { dot.setAttribute('cx', px); dot.setAttribute('cy', py); dot.style.display = ''; }
      if (tip) {
        var time = i === 0 ? T('cards.now') : Solar.Cards.fmtHour(hours[i].time);
        var txt;
        if (metric === 'precip') txt = time + ' · ' + T('cards.chance', { p: Math.round(v[i]) });
        else if (metric === 'wind') txt = time + ' · ' + (unit === 'C' ? Math.round(v[i]) + ' km/h' : v[i].toFixed(1) + ' mph');
        else txt = time + ' · ' + Math.round(v[i]) + '°' + unit;
        tip.textContent = txt;
        tip.style.display = 'block';
        tip.style.left = (px / W * 100) + '%';
        tip.style.top = (py / H * 100) + '%';
      }
    }
    function hide() {
      if (tip) tip.style.display = 'none';
      if (line) line.style.display = 'none';
      if (dot) dot.style.display = 'none';
    }
    chartEl.addEventListener('pointermove', show);
    chartEl.addEventListener('pointerdown', show);
    chartEl.addEventListener('pointerleave', hide);
  };

  // ---------- helpers ----------
  function currentChat() { return S.ensureChat(); }
  function units() { return S.state.weather.units || 'F'; }

  function greetingIndex() { return Math.floor(Date.now() / 60000) + (S.state.anonymous ? 3 : 0); }

  function scrollBottom() {
    if (!scroller) return;
    requestAnimationFrame(function () { scroller.scrollTop = scroller.scrollHeight + 200; });
  }

  function srcInitials(name) { return String(name || '?').trim().charAt(0).toUpperCase() || '?'; }

  function msgAttachmentsHtml(m) {
    if (!m.attachments || !m.attachments.length) return '';
    var imgs = m.attachments.filter(function (a) { return a.kind === 'image' && a.dataUrl; });
    var files = m.attachments.filter(function (a) { return !(a.kind === 'image' && a.dataUrl); });
    var out = '';
    if (imgs.length) {
      out += '<div class="msg-attaches' + (imgs.length > 1 ? ' multi' : '') + '">' + imgs.map(function (a) {
        return '<button class="msg-photo" type="button" data-act="view-image" data-src="' + U.esc(a.dataUrl) + '" data-name="' + U.esc(a.name) + '" aria-label="' + U.esc(msgT(m, 'chat.openImage', { name: a.name })) + '">' +
          '<img src="' + U.esc(a.dataUrl) + '" alt="' + U.esc(a.name) + '"/></button>';
      }).join('') + '</div>';
    }
    if (files.length) {
      out += '<div class="msg-files">' + files.map(function (a) {
        var meta = fileMeta(a.name, a.type);
        var kindLabel = msgT(m, meta.typeKey);
        return '<div class="msg-attach">' + fileBadgeHtml(a) + '<span class="ma-name">' + U.esc(a.name) + '</span><span class="ma-meta">' + U.esc(kindLabel) + ' · ' + U.esc(a.sizeLabel || '') + '</span></div>';
      }).join('') + '</div>';
    }
    return out;
  }

  // 6.7.0 — loading card: Android 3.4.7 TypingRow pill — 3 animated dots ONLY, zero text inside.
  // The live activity label (Thinking…, Searching web…, Creating image…, …) lives in the mobile header capsule
  // (#mob-capsule) and in the pill's aria-label / data-status for accessibility + diagnostics.
  function typingPillHtml(m) {
    var status = m.status || T('phase.thinking');
    return '<div class="typing-pill" role="status" data-status="' + U.esc(status) + '" aria-label="' + U.esc(status) + '">' +
      '<span class="typing-dots" aria-hidden="true"><i></i><i></i><i></i></span></div>';
  }

  // 6.7.0 — mobile (< 900 px) has NO Coding Studio / code editor: a project's files (e.g. a desktop
  // coding reply resized down to mobile) render as clean inline syntax-highlighted code blocks in chat.
  function codingInlineHtml(m) {
    var proj = m.codeProjectId ? (S.state.projects || []).filter(function (p) { return p.id === m.codeProjectId; })[0] : null;
    if (m.codeStatus === 'failed') return aiErrorCardHtml(m);
    var files = (proj && proj.files) || [];
    if (!files.length) return U.md(m.content || '');
    var title = m.codeTitle || (proj && proj.title) || msgT(m, 'chat.solarCode');
    var sub = m.codeSummary || (proj && proj.summary) || '';
    var out = '<div class="ai-card code-inline-card">' +
      '<div class="code-inline-title">' + U.esc(title) + '</div>' +
      (sub ? '<div class="code-inline-sub">' + U.esc(sub) + '</div>' : '');
    files.forEach(function (f, i) {
      var lang = (f.language || 'code');
      out += '<div class="md-code" data-code-file="' + U.esc(f.name) + '"><div class="md-code-head">' +
        '<span class="md-code-lang">' + U.esc(String(lang).toUpperCase()) + ' · ' + U.esc(f.name) + '</span>' +
        '<button class="md-copy" type="button" data-copy-code="' + i + '">' + U.icon('i-copy', 13) + ' ' + U.esc(msgT(m, 'chat.copy')) + '</button></div>' +
        '<pre dir="ltr"><code dir="ltr">' + U.highlightCode(f.content || '') + '</code></pre></div>';
    });
    out += '</div>';
    return out;
  }

  function codingCardHtml(m) {
    var proj = m.codeProjectId ? (S.state.projects || []).filter(function (p) { return p.id === m.codeProjectId; })[0] : null;
    if (m.codeStatus === 'coding') {
      return '<div class="coding-card" data-code-card="' + U.esc(m.id) + '">' +
        '<div class="code-ic">' + U.icon('i-code', 18) + '</div>' +
        '<div class="code-txt"><div class="code-title">' + U.esc(msgT(m, 'chat.coding')) + '</div><div class="code-sub">' + U.esc(m.codeSummary || msgT(m, 'chat.codingSub')) + '</div>' +
        '<div class="code-progress"><i></i></div></div>' +
      '</div>';
    }
    if (m.codeStatus === 'failed') {
      return '<div class="ai-error-card"><div class="err-ic">' + U.icon('i-code', 16) + '</div>' +
        '<div class="err-txt"><div class="err-title">' + U.esc(msgT(m, 'chat.codeFailedTitle')) + '</div><div class="err-sub">' + U.esc(m.codeError || msgT(m, 'chat.allRoutesOff')) + '</div></div>' +
        '<button class="btn coral sm" data-act="retry-ai" data-mid="' + U.esc(m.id) + '">' + U.esc(msgT(m, 'chat.retry')) + '</button></div>';
    }
    // done
    var chips = (m.codeChips || []).map(function (c) { return '<span class="chip">' + U.esc(c) + '</span>'; }).join('');
    return '<div class="coding-card">' +
      '<div class="code-ic">' + U.icon('i-code', 18) + '</div>' +
      '<div class="code-txt"><div class="code-title">' + U.esc(m.codeTitle || (proj && proj.title) || msgT(m, 'chat.solarProject')) + '</div>' +
      '<div class="code-sub">' + U.esc(m.codeSummary || (proj && proj.summary) || '') + '</div>' +
      (chips ? '<div class="code-chips">' + chips + '</div>' : '') + '</div>' +
      '<button class="open-pill" data-act="open-code" data-pid="' + U.esc(m.codeProjectId || '') + '">' + U.esc(msgT(m, 'chat.open')) + ' ' + U.icon('i-arrowUp', 13) + '</button>' +
    '</div>';
  }

  function artCardHtml(m) {
    if (m.artKind === 'image-failed') {
      return '<div class="ai-error-card"><div class="err-ic">' + U.icon('i-palette', 16) + '</div>' +
        '<div class="err-txt"><div class="err-title">' + U.esc(msgT(m, 'chat.artFailedTitle')) + '</div><div class="err-sub">' + U.esc(m.artError || msgT(m, 'chat.artFailedSub')) + '</div></div>' +
        '<button class="btn coral sm" data-act="retry-image" data-mid="' + U.esc(m.id) + '">' + U.esc(msgT(m, 'chat.retry')) + '</button></div>';
    }
    return '<div class="art-card">' +
      '<img src="' + U.esc(m.artUrl) + '" alt="' + U.esc(m.artPrompt || msgT(m, 'chat.generatedImage')) + '"/>' +
      '<div class="art-caption"><span>' + U.esc(m.artPrompt || '') + '</span><button class="art-dl" data-act="download-art" data-mid="' + U.esc(m.id) + '">' + U.esc(msgT(m, 'chat.download')) + '</button></div>' +
    '</div>';
  }

  function favBoxHtml(s, cls) {
    var d = s.domain || (Solar.Search && Solar.Search.domainOf ? Solar.Search.domainOf(s.url) : '') || '';
    var pub = s.publisher || (d && Solar.Search && Solar.Search.publisherFromDomain ? Solar.Search.publisherFromDomain(d) : d || T('chat.sources'));
    var tint = Solar.Cards.tintFor(d || pub);
    var initial = srcInitials(pub || d);
    var img = d && Solar.Search && Solar.Search.faviconUrl
      ? '<img class="source-fav" src="' + U.esc(Solar.Search.faviconUrl(d)) + '" alt="" loading="lazy" referrerpolicy="no-referrer" data-hide-onerror="self"/>'
      : '';
    return '<span class="' + cls + '" style="background:' + tint + '"><span class="fav-fb">' + U.esc(initial) + '</span>' + img + '</span>';
  }

  function sourcesHtml(m) {
    if (!m.sources || !m.sources.length) return '';
    var open = sourceDrawerId === m.id;
    var favs = '<span class="favs">' + m.sources.slice(0, 3).map(function (s) { return favBoxHtml(s, 'fav'); }).join('') + '</span>';
    var globe = isMobile() ? '<span class="src-globe">' + U.icon('i-globe', 13) + '</span>' : '';
    return '<button class="sources-pill' + (open ? ' open' : '') + '" type="button" data-act="toggle-sources" data-mid="' + U.esc(m.id) + '" aria-expanded="' + (open ? 'true' : 'false') + '">' + favs + globe +
      '<span class="src-label">' + U.esc(msgT(m, 'chat.sourcesN', { n: m.sources.length })) + '</span>' + U.icon('i-arrowLeft', 13, 'chev' + (open ? ' open' : '')) + '</button>';
  }

  function ensureSourcesRoot() {
    var root = document.getElementById('sources-root');
    if (!root) { root = document.createElement('div'); root.id = 'sources-root'; document.body.appendChild(root); }
    return root;
  }

  function renderSourcesDrawer() {
    var root = document.getElementById('sources-root');
    if (!root) return;
    if (!sourceDrawerId) {
      root.innerHTML = '';
      document.body.classList.remove('sources-open');
      return;
    }
    var chat = currentChat();
    var msgs = chat.messages || [];
    var m = msgs.filter(function (x) { return x.id === sourceDrawerId; })[0];
    if (!m || !m.sources || !m.sources.length) {
      sourceDrawerId = null;
      root.innerHTML = '';
      document.body.classList.remove('sources-open');
      return;
    }
    var drawerLang = msgLangFor(m);
    var dt = function (k, v) { return Solar.I18n ? Solar.I18n.tFor(drawerLang, k, v) : k; };
    var rows = m.sources.map(function (s) {
      var d = s.domain || (Solar.Search && Solar.Search.domainOf ? Solar.Search.domainOf(s.url) : '') || '';
      var pub = s.publisher || (d && Solar.Search && Solar.Search.publisherFromDomain ? Solar.Search.publisherFromDomain(d) : '') || d || dt('chat.sources');
      var domLine = isMobile() ? (d || pub) : (pub + (d && d.toLowerCase() !== String(pub).toLowerCase() ? ' · ' + d : ''));
      return '<a class="source-row" href="' + U.esc(s.url) + '" target="_blank" rel="noopener noreferrer">' +
        favBoxHtml(s, 'source-ico') +
        '<span class="source-txt"><span class="source-title">' + U.esc(s.title) + '</span><span class="source-domain">' + U.esc(domLine) + '</span>' +
        (s.snippet ? '<span class="source-snippet">' + U.esc(s.snippet) + '</span>' : '') + '</span>' +
        '<span class="source-go">' + U.icon('i-arrowLeft', 13) + '</span></a>';
    }).join('');
    var subTxt = m.sources.length === 1 ? dt('chat.sourcesOne', { n: m.sources.length }) : dt('chat.sourcesMany', { n: m.sources.length });
    root.innerHTML = '<div class="sources-scrim" data-act="close-sources"></div>' +
      '<aside class="sources-drawer" role="dialog" aria-modal="true" aria-label="' + U.esc(dt('chat.sources')) + '" dir="' + msgDir(m) + '" lang="' + U.esc(Solar.I18n ? Solar.I18n.normalize(drawerLang) : 'en') + '">' +
        '<div class="sources-drawer-head"><div><div class="sources-drawer-title">' + U.esc(dt('chat.sources')) + '</div><div class="sources-drawer-sub">' + U.esc(subTxt) + '</div></div>' +
        '<button class="icon-btn sources-close" type="button" data-act="close-sources" aria-label="' + U.esc(dt('chat.closeSources')) + '">' + U.icon('i-close', 18) + '</button></div>' +
        '<div class="sources-drawer-list">' + rows + '</div>' +
      '</aside>';
    document.body.classList.add('sources-open');
  }

  function closeSourcesDrawer() {
    if (!sourceDrawerId && !document.body.classList.contains('sources-open')) return false;
    var root = document.getElementById('sources-root');
    var drawer = root && root.querySelector('.sources-drawer');
    var scrim = root && root.querySelector('.sources-scrim');
    sourceDrawerId = null;
    var reduce = !!(Solar.App && Solar.App.reducedMotion && Solar.App.reducedMotion());
    if (drawer && !reduce) {
      // 6.7.0 — reverse of the slide-up entrance: card slides down + scrim fades out (170 ms FastOutSlowIn).
      drawer.classList.add('closing');
      if (!isMobile()) drawer.classList.add('side');
      if (scrim) scrim.classList.add('closing');
      document.body.classList.remove('sources-open');
      setTimeout(function () { renderSourcesDrawer(); }, 180);
    } else {
      renderSourcesDrawer();
    }
    if (rootEl) renderMessages();
    return true;
  }
  C.closeSourcesDrawer = closeSourcesDrawer;
  C.isSourcesOpen = function () { return !!sourceDrawerId; };

  // Collapsible real thinking-time indicator: "Thought for X.Xs" (expand to see the reasoning trace)
  // 6.5.0 — every live AI reply carries its real measured thinking time, so the pill always renders
  // once thinkMs is known (reasoning trace when returned, otherwise the real phase timeline).
  function thoughtHtml(m) {
    if (m.thinkMs == null || m.thinkMs < 1) return '';
    var secs = (m.thinkMs / 1000).toFixed(1);
    var open = !!expandedThought[m.id];
    var body = '';
    if (open) {
      var trace = m.reasoning
        ? U.esc(m.reasoning)
        : U.esc(msgT(m, 'chat.thoughtBody', { s: secs })) + (m.searchPhases && m.searchPhases.length > 1 ? ' · ' + U.esc(m.searchPhases.join(' → ')) : '') + '.';
      body = '<div class="thought-body">' + trace + '</div>';
    }
    return '<div class="thought-wrap"><button class="thought-pill' + (open ? ' open' : '') + '" type="button" data-act="toggle-thought" data-mid="' + U.esc(m.id) + '" aria-expanded="' + (open ? 'true' : 'false') + '">' +
      U.icon('i-bolt', 12) + '<span>' + U.esc(msgT(m, 'chat.thoughtFor', { s: secs })) + '</span>' + U.icon('k-alt_arrow_down_linear', 13, 'th-chev') + '</button>' + body + '</div>';
  }

  function actionsHtml(m) {
    var speaking = Solar.TTS.speaking && Solar.TTS.currentId === m.id;
    if (isMobile()) {
      // Android 3.4.7 — clean, subtle inline icon-only row: Copy · Read aloud/Stop · Regenerate (30 dp targets)
      return '<div class="msg-actions">' +
        '<button type="button" data-act="copy" data-mid="' + U.esc(m.id) + '" aria-label="' + U.esc(msgT(m, 'chat.copyResp')) + '" title="' + U.esc(msgT(m, 'chat.copy')) + '">' + U.icon('i-copy', 15.5) + '</button>' +
        '<button type="button" data-act="speak" data-mid="' + U.esc(m.id) + '" aria-label="' + U.esc(speaking ? msgT(m, 'chat.stopReading') : msgT(m, 'chat.readAloud')) + '" title="' + U.esc(speaking ? msgT(m, 'chat.stopReading') : msgT(m, 'chat.readAloud')) + '">' + U.icon('i-sound', 15.5) + '</button>' +
        '<button type="button" data-act="regen" data-mid="' + U.esc(m.id) + '" aria-label="' + U.esc(msgT(m, 'chat.regenerateResp')) + '" title="' + U.esc(msgT(m, 'chat.regenerate')) + '">' + U.icon('i-refresh', 15.5) + '</button>' +
        '<span class="msg-time">' + U.clock(m.at) + '</span>' +
      '</div>';
    }
    return '<div class="msg-actions">' +
      '<button type="button" data-act="reply" data-mid="' + U.esc(m.id) + '">' + U.icon('i-reply', 13) + ' ' + U.esc(msgT(m, 'chat.reply')) + '</button>' +
      '<button type="button" data-act="copy" data-mid="' + U.esc(m.id) + '">' + U.icon('i-copy', 13) + ' ' + U.esc(msgT(m, 'chat.copy')) + '</button>' +
      '<button type="button" data-act="speak" data-mid="' + U.esc(m.id) + '">' + U.icon('i-sound', 13) + ' ' + U.esc(speaking ? msgT(m, 'chat.stopReading') : msgT(m, 'chat.readAloud')) + '</button>' +
      '<button type="button" data-act="regen" data-mid="' + U.esc(m.id) + '">' + U.icon('i-refresh', 13) + ' ' + U.esc(msgT(m, 'chat.regenerate')) + '</button>' +
      '<span class="msg-time">' + U.clock(m.at) + '</span>' +
    '</div>';
  }

  function aiErrorCardHtml(m) {
    var dirAttr = ' dir="' + msgDir(m) + '" lang="' + U.esc(msgLangFor(m)) + '"';
    if (m.aiError === 'vision') {
      return '<div class="ai-error-card"' + dirAttr + '><div class="err-ic">' + U.icon('i-eye', 16) + '</div>' +
        '<div class="err-txt"><div class="err-title">' + U.esc(msgT(m, 'chat.visionFailedTitle')) + '</div><div class="err-sub">' + U.esc(msgT(m, 'chat.visionFailedSub')) + '</div></div>' +
        '<button class="btn coral sm" data-act="retry-ai" data-mid="' + U.esc(m.id) + '">' + U.esc(msgT(m, 'chat.retry')) + '</button></div>';
    }
    return '<div class="ai-error-card"' + dirAttr + '><div class="err-ic">' + U.icon('i-bolt', 16) + '</div>' +
      '<div class="err-txt"><div class="err-title">' + U.esc(msgT(m, 'chat.allRoutesTitle')) + '</div><div class="err-sub">' + U.esc(msgT(m, 'chat.allRoutesSub')) + '</div></div>' +
      '<button class="btn coral sm" data-act="retry-ai" data-mid="' + U.esc(m.id) + '">' + U.esc(msgT(m, 'chat.retry')) + '</button></div>';
  }

  function weatherOptsFor(m) {
    return { units: units(), metric: m.uiMetric || 'temp', showHead: false, refreshBtn: false, expandedDays: !!expandedDays[m.id], id: 'msg-' + m.id };
  }

  function emptyGreeting() {
    var anon = !!S.state.anonymous;
    if (mobileGreet == null || mobileGreetAnon !== anon) {
      mobileGreet = Solar.DATA.pickAndroidGreeting(new Date(), anon, null);
      mobileGreetAnon = anon;
    }
    return mobileGreet;
  }

  function clearGreetingTimer() {
    if (mobileGreetTimer) { clearTimeout(mobileGreetTimer); mobileGreetTimer = null; }
  }

  function scheduleGreetingRotate() {
    clearGreetingTimer();
    if (S.state.settings && S.state.settings.reduceMotion) return;
    mobileGreetTimer = setTimeout(function () {
      if (!isMobile() || !Solar.App || Solar.App.view !== 'chat') return;
      var chat = currentChat();
      if (!chat || (chat.messages || []).length) return;
      mobileGreet = Solar.DATA.pickAndroidGreeting(new Date(), !!S.state.anonymous, mobileGreet);
      var el = document.getElementById('chat-greet');
      if (el) el.textContent = Solar.I18n ? Solar.I18n.greeting(mobileGreet) : mobileGreet;
      scheduleGreetingRotate();
    }, 18000);
  }

  // 6.8.0 — the answer card is a flex column (text vertically centred inside the card), so the
  // streaming cursor is placed INSIDE the last text block (right after the last character) instead
  // of as a sibling flex item that would drop onto its own line.
  function withStreamCursor(html, pending) {
    if (!pending) return html || '';
    var cur = '<span class="stream-cursor" aria-hidden="true">▍</span>';
    if (!html) return '<p>' + cur + '</p>';
    var m = html.match(/^([\s\S]*)(<\/(?:p|li|h[2-5]|blockquote)>)(\s*)$/);
    if (m) return m[1] + cur + m[2] + m[3];
    return html + '<p>' + cur + '</p>';
  }

  function messageHtml(m) {
    var mobile = isMobile();
    var fresh = !seenMsgIds[m.id];
    var hasPill = !!(m.role !== 'user' && m.pending && !m.content);
    var enterCls = fresh ? (hasPill ? ' msg-enter-pill' : ' msg-enter') : '';
    if (m.role === 'user') {
      return '<div class="msg user' + enterCls + '" data-mid="' + U.esc(m.id) + '" dir="auto">' + msgAttachmentsHtml(m) +
        '<div class="bubble-user" dir="auto">' + U.esc(m.content) + '</div></div>';
    }
    var aLang = msgLangFor(m);
    var aDir = msgDir(m);
    var html = '<div class="msg ai' + enterCls + '" data-mid="' + U.esc(m.id) + '" dir="' + aDir + '" lang="' + U.esc(aLang) + '"' + (m.pending ? ' data-pending="1"' : '') + '>';
    if (!m.pending) html += thoughtHtml(m);
    if (mobile) {
      // Android 3.4.7 MessageItem: dots-only loading pill → borderless 24 dp answer card → Sources pill → icon row
      if (m.pending && !m.content) {
        html += typingPillHtml(m);
        if (m.weather) html += '<div class="ai-card">' + Solar.Cards.weather(m.weather, weatherOptsFor(m)) + '</div>';
      } else if (m.codeStatus) {
        // 6.7.0 — mobile never opens Coding Studio; code is written inline on the chat page like Android 3.4.7.
        html += codingInlineHtml(m);
      } else if (m.artKind) {
        html += artCardHtml(m);
      } else if (m.aiError) {
        html += aiErrorCardHtml(m);
      } else {
        var inner = '';
        if (m.weather) inner += Solar.Cards.weather(m.weather, weatherOptsFor(m));
        if (m.content || m.pending) inner += withStreamCursor(U.md(m.content || ''), !!m.pending);
        if (inner) html += '<div class="ai-card" dir="' + aDir + '" lang="' + U.esc(aLang) + '">' + inner + '</div>';
      }
    } else {
      if (m.pending && !m.content) {
        html += typingPillHtml(m);
        if (m.weather) html += '<div class="inline-card">' + Solar.Cards.weather(m.weather, { units: units(), metric: m.uiMetric || 'temp', showHead: false, refreshBtn: false, expandedDays: false, id: 'msg-' + m.id }) + '</div>';
      } else if (m.codeStatus) {
        html += codingCardHtml(m);
      } else if (m.artKind) {
        html += artCardHtml(m);
      } else if (m.aiError) {
        html += aiErrorCardHtml(m);
      } else {
        if (m.content || m.pending) {
          html += '<div class="ai-card" dir="' + aDir + '" lang="' + U.esc(aLang) + '">' + withStreamCursor(U.md(m.content || ''), !!m.pending) + '</div>';
        }
      }
    }
    if (!mobile && m.weather && !(m.pending && !m.content)) {
      html += '<div class="inline-card">' + Solar.Cards.weather(m.weather, { units: units(), metric: m.uiMetric || 'temp', showHead: false, refreshBtn: false, expandedDays: !!expandedDays[m.id], id: 'msg-' + m.id }) + '</div>';
    }
    if (m.market) {
      html += '<div class="inline-card">' + Solar.Cards.market(m.market, { showHead: false, id: 'msg-' + m.id }) + '</div>';
    }
    if (m.searchNote && !m.pending) {
      html += '<div class="search-note">' + U.icon('i-info', 14) + '<span>' + U.esc(m.searchNote) + '</span></div>';
    }
    html += sourcesHtml(m);
    if (!m.pending) html += actionsHtml(m);
    html += '</div>';
    return html;
  }

  function renderMessages() {
    if (!col) return;
    var chat = currentChat();
    var msgs = chat.messages || [];
    if (!msgs.length) {
      clearGreetingTimer();
      if (isMobile()) {
        var anon = !!S.state.anonymous;
        var greet = emptyGreeting();
        col.innerHTML = '<div class="chat-empty">' +
          '<div class="empty-char"><img src="' + Solar.pose(anon ? 'back' : 'acorn') + '" alt="' + U.esc(T(anon ? 'chat.anonPoseAlt' : 'chat.acornAlt')) + '"/></div>' +
          '<div class="greet" id="chat-greet" role="button" tabindex="0">' + U.esc(Solar.I18n ? Solar.I18n.greeting(greet) : greet) + '</div>' +
          (anon ? '<div class="greet-sub">' + U.esc(T('chat.anonActive')) + '</div><div class="greet-sub2">' + U.esc(T('chat.anonNotSaved')) + '</div>' : '') +
        '</div>';
        scheduleGreetingRotate();
      } else {
        var greetD = Solar.DATA.pickGreeting(new Date(), !!S.state.anonymous, greetingIndex());
        col.innerHTML = '<div class="chat-empty">' +
          '<div class="empty-char"><img src="' + Solar.pose('wave') + '" alt="Solar" style="width:100%;height:100%;object-fit:contain"/></div>' +
          '<div class="greet">' + U.esc(Solar.I18n ? Solar.I18n.greeting(greetD) : greetD) + '</div>' +
          (S.state.anonymous ? '<div class="greet-sub">' + U.esc(T('chat.privateChat')) + '</div>' : '') +
        '</div>';
      }
      return;
    }
    clearGreetingTimer();
    col.innerHTML = msgs.map(messageHtml).join('');
    // 6.7.0 — bubbleEnter plays once per new message (Android ChatScreen: enters = index >= lastIndex - 1);
    // already-rendered messages stay put across phase re-renders.
    msgs.forEach(function (m) { seenMsgIds[m.id] = 1; });
    // bind weather chart hover for every weather card in chat
    msgs.forEach(function (m) {
      if (m.weather) {
        var card = col.querySelector('[data-wx-root="msg-' + m.id + '"]');
        if (card) {
          var chart = card.querySelector('[data-wx-chart]');
          Solar.Cards.weatherHover(chart, m.weather, units(), m.uiMetric || 'temp');
        }
      }
    });
  }

  function updateComposer() {
    if (!composerEl) return;
    var mobile = isMobile();
    // reply chip
    var old = composerEl.querySelector('.composer-reply');
    if (old) old.remove();
    if (replyQuote) {
      var chip = document.createElement('div');
      chip.className = 'composer-reply';
      chip.innerHTML = U.icon('i-reply', 13) + '<span>' + U.esc(T('chat.replyTo', { q: replyQuote.snippet })) + '</span><button type="button" data-act="clear-reply" aria-label="' + U.esc(T('chat.cancelReply')) + '">' + U.icon('i-close', 13) + '</button>';
      composerEl.insertBefore(chip, composerEl.firstChild);
    }
    // attachment chips (6.6.0 — Android 3.4.7 photo thumbnails sit just ABOVE the floating composer pill)
    var oldChips = (composerEl.parentNode || composerEl).querySelector('.attach-chips');
    if (oldChips) oldChips.remove();
    if (attachments.length) {
      var wrap = document.createElement('div');
      wrap.className = 'attach-chips';
      wrap.innerHTML = attachments.map(function (a) {
        var isPhoto = a.kind === 'image' && a.dataUrl;
        return '<span class="attach-chip' + (isPhoto ? ' photo' : '') + '" data-cat="' + fileMeta(a.name, a.type).cat + '">' + (isPhoto ? '<img src="' + a.dataUrl + '" alt=""/>' : fileBadgeHtml(a)) +
          '<span class="nm">' + U.esc(a.name) + '</span><button type="button" data-act="rm-attach" data-aid="' + U.esc(a.id) + '" aria-label="' + U.esc(T('chat.removeAttach')) + '">' + U.icon('i-close', 12) + '</button></span>';
      }).join('');
      if (mobile) composerEl.parentNode.insertBefore(wrap, composerEl);
      else composerEl.insertBefore(wrap, composerEl.querySelector('.composer-input'));
    }
    var hasContent = !!(inputEl && inputEl.value.trim()) || attachments.length > 0;
    if (mobile) {
      composerEl.classList.toggle('has-content', hasContent && !busy);
      composerEl.classList.toggle('is-busy', !!busy);
      if (inputEl) inputEl.placeholder = T('chat.placeholderMobile');
    } else {
      composerEl.classList.remove('has-content');
      composerEl.classList.toggle('is-busy', !!busy);
      if (inputEl) inputEl.placeholder = T('chat.placeholderDesk');
    }
    // send button state
    if (sendBtn) {
      if (busy) {
        sendBtn.classList.add('stop');
        sendBtn.innerHTML = '<span class="send-ico">' + U.icon('i-stop', 14, '', 2.2) + '</span><span class="send-lbl"> ' + U.esc(T('chat.stop')) + '</span>';
      } else {
        sendBtn.classList.remove('stop');
        sendBtn.innerHTML = '<span class="send-ico">↑</span><span class="send-lbl"> ' + U.esc(T('chat.send')) + '</span>';
      }
    }
  }

  function autosize() {
    if (!inputEl) return;
    inputEl.style.height = 'auto';
    inputEl.style.height = Math.min(132, Math.max(24, inputEl.scrollHeight)) + 'px';
  }

  function updateTypingStatus(text) {
    if (Solar.App && Solar.App.setCapsule) Solar.App.setCapsule(text, !!busy);
    if (!col) return;
    var chat = currentChat();
    var last = chat.messages[chat.messages.length - 1];
    if (!last) return;
    // 6.7.0 — the pill carries dots only; the live phase label lives in the capsule + aria-label/data-status.
    var pill = col.querySelector('[data-mid="' + last.id + '"] .typing-pill');
    if (pill) { pill.setAttribute('data-status', text); pill.setAttribute('aria-label', text); }
  }

  function setPhase(aMsg, text) {
    aMsg.status = text;
    if (!Array.isArray(aMsg.searchPhases)) aMsg.searchPhases = [];
    if (aMsg.searchPhases[aMsg.searchPhases.length - 1] !== text) aMsg.searchPhases.push(text);
    updateTypingStatus(text);
  }

  function stripSearchSourceTail(text) {
    var s = String(text || '').replace(/\r\n/g, '\n').trimEnd();
    // Keep natural inline source names, never raw markdown links (links live in the Sources drawer).
    // Drop whole parenthetical citation groups like "([News4JAX](news.google.com), [BBC](bbc.co.uk))".
    s = s.replace(/\s*\(\[[^\]\n]+\]\((?:https?:\/\/)?[^\s)]+\)(?:\s*,\s*\[[^\]\n]+\]\((?:https?:\/\/)?[^\s)]+\))*\)/g, '');
    s = s.replace(/\[([^\]\n]+)\]\((?:https?:\/\/)?[^\s)]+\)/g, '$1');
    // Remove model-added “Sources: …” list lines; the Sources pill/drawer carries them.
    s = s.replace(/^[ \t]*(?:[*_#>-]+[ \t]*)?(?:\*\*|__)?Sources?(?:\*\*|__)?[ \t]*:[ \t]*[^\n]*\n?/gim, '');
    s = s.replace(/([.!?])[ \t]*Sources?[ \t]*:[ \t]*[^\n]+/gi, '$1');
    var lines = s.split('\n');
    var idx = -1;
    for (var i = lines.length - 1; i >= Math.max(0, lines.length - 12); i--) {
      if (/^\s*(?:[*_#>-]+\s*)?(?:\*\*|__)?sources?(?:\*\*|__)?\s*:\s*/i.test(lines[i])) { idx = i; break; }
    }
    if (idx > 0 || (idx === 0 && lines.length > 1)) {
      var tail = lines.slice(idx).join('\n');
      if (/^\s*(?:[*_#>-]+\s*)?(?:\*\*|__)?sources?(?:\*\*|__)?\s*:/i.test(tail)) {
        lines = lines.slice(0, idx);
        while (lines.length && !lines[lines.length - 1].trim()) lines.pop();
      }
    } else if (lines.length === 1 && /^\s*(?:\*\*|__)?sources?(?:\*\*|__)?\s*:/i.test(lines[0])) {
      lines = [];
    }
    return lines.join('\n').trim();
  }

  function updateStreamingCard(m) {
    if (!col) return;
    var el = col.querySelector('[data-mid="' + m.id + '"] .ai-card');
    if (!el) return;
    if (m.weather || m.market) { renderMessages(); return; }
    el.innerHTML = withStreamCursor(U.md(m.content || ''), true);
  }

  // ---------- attachments (6.6.0 — Android 3.4.7 image & file recognition pipeline) ----------
  // Images go through Solar.Vision.prepareImage (EXIF-safe decode, ≤1536 px JPEG q0.88 vision
  // payload, ≤1024 px preview, palette/brightness/contrast metadata). Files keep their bytes in
  // memory until send, where Solar.Vision.analyzeFile parses them locally (text/JSON/CSV/code/HTML,
  // PDF, ZIP/DOCX/XLSX/PPTX/EPUB). Up to 10 attachments, like Android 3.4.7.
  async function readAttachment(file) {
    var isImage = /^image\//.test(file.type || '') || /\.(png|jpe?g|gif|webp|bmp|avif|heic|heif)$/i.test(file.name || '');
    if (isImage) {
      try { return await Solar.Vision.prepareImage(file); }
      catch (e) {
        return { id: 'a' + U.uid(8), name: file.name, size: file.size, sizeLabel: Solar.Coding.formatBytes(file.size), type: file.type || '', kind: 'file' };
      }
    }
    var base = { id: 'a' + U.uid(8), name: file.name, size: file.size, sizeLabel: Solar.Coding.formatBytes(file.size), type: file.type || '', kind: 'file' };
    try {
      var buf = await file.arrayBuffer();
      pendingFileBytes[base.id] = new Uint8Array(buf);
      // small cached text for tiny text files so a reloaded chat still has a fallback
      if (buf.byteLength <= 60000 && (/^text\//.test(file.type || '') || /json|xml|javascript|svg/.test(file.type || '') || /\.(txt|md|markdown|json|csv|tsv|log|xml|ya?ml|ini|toml|html?|css|scss|js|mjs|cjs|ts|tsx|jsx|py|rb|go|rs|java|kt|kts|swift|c|h|cpp|hpp|cs|php|sh|bash|zsh|sql|svg|vue|svelte)$/i.test(file.name || ''))) {
        try { base.preText = new TextDecoder('utf-8').decode(new Uint8Array(buf)).slice(0, 60000); } catch (e2) {}
      }
    } catch (e3) {}
    return base;
  }

  async function addFiles(fileList) {
    var files = Array.prototype.slice.call(fileList || []);
    for (var i = 0; i < files.length; i++) {
      if (attachments.length >= MAX_ATTACH) { U.notice(T('chat.maxAttach'), 'warn'); break; }
      try { attachments.push(await readAttachment(files[i])); } catch (e) {}
    }
    updateComposer();
    autosize();
  }

  function openAttachPicker(mode) {
    var inp = document.createElement('input');
    inp.type = 'file';
    if (mode === 'camera') { inp.accept = 'image/*'; inp.setAttribute('capture', 'environment'); }
    else { inp.multiple = true; }
    inp.style.display = 'none';
    document.body.appendChild(inp);
    inp.addEventListener('change', async function () {
      var files = Array.prototype.slice.call(inp.files || []);
      inp.remove();
      await addFiles(files);
    });
    inp.click();
  }

  // 6.6.0 — compact floating image viewer (Android 3.4.7 ImageViewerDialog metrics: dimmed scrim,
  // 26 px card ≤420 px wide / ≤76vh tall, header title + Close ×, picture, footer Close pill).
  function openImageViewer(src, name) {
    if (!src) return;
    var old = document.getElementById('img-viewer');
    if (old) old.remove();
    var wrap = document.createElement('div');
    wrap.id = 'img-viewer';
    wrap.className = 'img-viewer-scrim';
    wrap.setAttribute('role', 'dialog');
    wrap.setAttribute('aria-modal', 'true');
    wrap.innerHTML = '<div class="img-viewer-card">' +
      '<div class="img-viewer-head"><span class="img-viewer-title"></span><button class="img-viewer-close" type="button" aria-label="' + U.esc(T('chat.closeImage')) + '">' + U.icon('i-close', 18) + '</button></div>' +
      '<div class="img-viewer-pic"><img alt=""/></div>' +
      '<div class="img-viewer-foot"><button class="img-viewer-pill" type="button">' + U.esc(T('chat.close')) + '</button></div>' +
    '</div>';
    wrap.querySelector('.img-viewer-title').textContent = name || T('chat.image');
    var img = wrap.querySelector('img');
    img.src = src; img.alt = name || T('chat.image');
    function close() {
      window.removeEventListener('keydown', onKey, true);
      var reduce = !!(Solar.App && Solar.App.reducedMotion && Solar.App.reducedMotion());
      if (reduce) { wrap.remove(); return; }
      wrap.classList.add('closing');
      setTimeout(function () { wrap.remove(); }, 170);
    }
    function onKey(e) { if (e.key === 'Escape') { e.stopPropagation(); close(); } }
    wrap.addEventListener('click', function (e) {
      if (e.target === wrap || e.target.closest('.img-viewer-close') || e.target.closest('.img-viewer-pill')) close();
    });
    window.addEventListener('keydown', onKey, true);
    document.body.appendChild(wrap);
  }

  // Android 3.4.7 composer + sheet: three squircle action cards — Take photo · Upload photo · Attach file
  function openPlusSheetMobile() {
    var html = '<div class="plus-tiles">' +
      '<button class="plus-tile" type="button" data-pop="camera"><span class="pt-box">' + U.icon('i-camera', 30) + '</span><span class="pt-lbl">' + U.esc(T('chat.takePhoto')) + '</span></button>' +
      '<button class="plus-tile" type="button" data-pop="photo"><span class="pt-box">' + U.icon('i-gallery', 30) + '</span><span class="pt-lbl">' + U.esc(T('chat.uploadPhoto')) + '</span></button>' +
      '<button class="plus-tile" type="button" data-pop="file"><span class="pt-box">' + U.icon('k-paperclip_linear', 30) + '</span><span class="pt-lbl">' + U.esc(T('chat.attachFile')) + '</span></button>' +
    '</div>';
    Solar.UI.popover(document.getElementById('composer'), html, { className: 'plus-sheet' });
    var pop = document.querySelector('.popover.plus-sheet');
    if (pop) pop.addEventListener('click', function (ev) {
      var b = ev.target.closest('[data-pop]');
      if (!b) return;
      Solar.UI.closePopover();
      openAttachPicker(b.dataset.pop);
    });
  }

  // ============================================================================
  // 6.5.0 — Voice-to-text rebuilt to match Solar for Android 3.4.7 (SpeechInputController +
  // ChatScreen VoiceCapsule): browser SpeechRecognition (interimResults + continuous), a live
  // interim transcript, real Web Audio API (getUserMedia + AnalyserNode) amplitude-driven
  // 7-bar waveform (gentle idle pulse fallback when the mic meter is unavailable), Android's
  // "Listening…" header capsule + listening header icon, the in-composer Cancel × / waveform /
  // transcript / elapsed timer / Done ✓ capsule, and transcript insertion into the composer
  // (append with space; optional auto-send). Never invents a transcript.
  // ============================================================================
  var VOICE_LANGS = [
    ['en-US', 'English (US)'], ['fa-IR', 'Persian'], ['ar-SA', 'Arabic'], ['es-ES', 'Spanish'],
    ['fr-FR', 'French'], ['de-DE', 'German'], ['tr-TR', 'Turkish'], ['ru-RU', 'Russian'],
    ['zh-CN', 'Chinese'], ['ja-JP', 'Japanese'], ['ko-KR', 'Korean'], ['hi-IN', 'Hindi'],
    ['pt-PT', 'Portuguese'], ['it-IT', 'Italian'], ['nl-NL', 'Dutch']
  ];
  Solar.VOICE_LANGS = VOICE_LANGS;
  var voice = null;       // active session (mirrors Android SpeechInputController.isListening)
  var voiceMeter = null;  // Web Audio meter + animated waveform bars (rmsLevel)

  function voiceErrorText(code) {
    switch (code) {
      case 'network': return T('voice.errNetwork');
      case 'audio-capture': return T('voice.errMic');
      case 'not-allowed':
      case 'service-not-allowed': return T('voice.errPerm');
      case 'no-speech': return T('voice.errNoSpeech');
      case 'language-not-supported': return T('voice.errLang');
      case 'aborted': return T('voice.errAborted');
      case 'busy': return T('voice.errBusy');
      default: return T('voice.errFailed');
    }
  }

  function voicePreview(session) {
    return ((session.finalText || '') + (session.interimText || '')).trim();
  }

  function updateVoiceCapsule() {
    var txt = document.getElementById('vc-text');
    if (!txt || !voice) return;
    var preview = voicePreview(voice);
    txt.textContent = preview || T('phase.listening');
    txt.classList.toggle('is-listening', !preview);
    txt.dataset.state = preview ? 'partial' : 'listening';
    var timer = document.getElementById('vc-timer');
    if (timer) {
      var secs = Math.max(0, Math.floor((Date.now() - voice.startedAt) / 1000));
      timer.textContent = U.pad2(Math.floor(secs / 60)) + ':' + U.pad2(secs % 60);
    }
  }

  // Android 3.4.7 VoiceCapsule waveform math: 7 pill bars, 1300 ms linear phase loop,
  // wave = (cos((phase + i*0.145)*2π)+1)/2, idle = .16+.14*wave, active = (.22+.78*level)*cw*(.55+.45*wave),
  // frac = max(idle, active), height = 5 + 19*frac px, alpha = .42 + .58*frac.
  function paintVoiceBars(now) {
    if (!voiceMeter) return;
    var box = document.getElementById('vc-bars');
    if (!box) { voiceMeter.raf = requestAnimationFrame(paintVoiceBars); return; }
    var bars = box.children;
    var reduce = !!(S.state.settings && S.state.settings.reduceMotion);
    var phase = reduce ? 0.25 : ((now % 1300) / 1300);
    if (!voiceMeter.last) voiceMeter.last = now;
    var dt = Math.min(120, Math.max(0, now - voiceMeter.last));
    voiceMeter.last = now;
    var target = 0;
    if (voiceMeter.analyser && voiceMeter.data) {
      try {
        voiceMeter.analyser.getByteTimeDomainData(voiceMeter.data);
        var sum = 0, n = voiceMeter.data.length;
        for (var s = 0; s < n; s++) { var v = (voiceMeter.data[s] - 128) / 128; sum += v * v; }
        target = Math.min(1, Math.sqrt(sum / n) * 2.4); // same 2.4 gain as Solar's mic visualizer
      } catch (e) { target = 0; }
    } else {
      target = 0.10 + 0.18 * (0.5 + 0.5 * Math.sin(phase * 2 * Math.PI)); // fallback smooth pulse
    }
    voiceMeter.level += (target - voiceMeter.level) * Math.min(1, dt / 90); // 90 ms smoothing
    var level = Math.max(0, Math.min(1, voiceMeter.level));
    for (var i = 0; i < bars.length; i++) {
      var wave = (Math.cos((phase + i * 0.145) * 2 * Math.PI) + 1) / 2;
      var centerWeight = 1 - Math.abs(i - (bars.length - 1) / 2) * 0.11;
      var idle = 0.16 + 0.14 * wave;
      var active = (0.22 + 0.78 * level) * centerWeight * (0.55 + 0.45 * wave);
      var frac = Math.max(0.08, Math.min(1, Math.max(idle, active)));
      bars[i].style.height = (5 + 19 * frac).toFixed(1) + 'px';
      bars[i].style.opacity = (0.42 + 0.58 * frac).toFixed(3);
    }
    voiceMeter.raf = requestAnimationFrame(paintVoiceBars);
  }

  function startVoiceMeter() {
    stopVoiceMeter();
    voiceMeter = { stream: null, ctx: null, analyser: null, data: null, level: 0, raf: 0, last: 0 };
    voiceMeter.raf = requestAnimationFrame(paintVoiceBars);
    var md = navigator.mediaDevices;
    var AC = window.AudioContext || window.webkitAudioContext;
    if (!md || typeof md.getUserMedia !== 'function' || !AC) return; // gentle idle pulse fallback
    try {
      md.getUserMedia({ audio: true }).then(function (stream) {
        if (!voiceMeter) { try { (stream.getTracks ? stream.getTracks() : []).forEach(function (t) { try { t.stop(); } catch (e) {} }); } catch (e) {} return; }
        voiceMeter.stream = stream;
        try {
          var ctx = new AC();
          if (ctx.state === 'suspended' && ctx.resume) { try { ctx.resume(); } catch (e) {} }
          var src = ctx.createMediaStreamSource(stream);
          var analyser = ctx.createAnalyser();
          analyser.fftSize = 256;
          analyser.smoothingTimeConstant = 0.72;
          src.connect(analyser);
          voiceMeter.ctx = ctx;
          voiceMeter.analyser = analyser;
          voiceMeter.data = new Uint8Array(analyser.fftSize);
        } catch (e) { /* keep the idle pulse fallback */ }
      }).catch(function () { /* permission denied or no device — keep the idle pulse fallback */ });
    } catch (e) {}
  }

  function stopVoiceMeter() {
    if (!voiceMeter) return;
    try { if (voiceMeter.raf) cancelAnimationFrame(voiceMeter.raf); } catch (e) {}
    try { if (voiceMeter.stream && voiceMeter.stream.getTracks) voiceMeter.stream.getTracks().forEach(function (t) { try { t.stop(); } catch (e) {} }); } catch (e) {}
    try { if (voiceMeter.ctx && voiceMeter.ctx.close) voiceMeter.ctx.close(); } catch (e) {}
    voiceMeter = null;
  }

  function setVoiceUi(on) {
    if (composerEl) composerEl.classList.toggle('listening', !!on);
    if (composerEl && composerEl.parentNode) composerEl.parentNode.classList.toggle('listening', !!on);
    if (Solar.App && Solar.App.setListening) Solar.App.setListening(!!on);
    if (on) updateVoiceCapsule();
  }

  // Android 3.4.7 ChatScreen speech.onResult: append the transcript to the draft with a space
  // separator, then optionally auto-send when Settings → Voice → Auto-send is on.
  function applyVoiceTranscript(transcript) {
    var cur = inputEl ? (inputEl.value || '') : '';
    var sep = cur && !/\s$/.test(cur) ? ' ' : '';
    var combined = cur + sep + transcript;
    if (inputEl) inputEl.value = combined;
    autosize();
    updateComposer();
    if (S.state.settings && S.state.settings.voiceAutoSend && combined.trim() && !busy) {
      sendFromComposer();
    } else if (inputEl) {
      try { inputEl.focus(); } catch (e) {}
    }
  }

  function finishVoice(deliver) {
    var session = voice;
    if (!session) return;
    var best = '';
    if (deliver) {
      best = String(session.finalText || '').trim();
      if (!best) best = voicePreview(session);
    }
    if (session.stopTimer) { clearTimeout(session.stopTimer); session.stopTimer = null; }
    if (session.tick) { clearInterval(session.tick); session.tick = null; }
    voice = null;
    try { if (session.rec && !session.ended) session.rec.stop(); } catch (e) {}
    stopVoiceMeter();
    setVoiceUi(false);
    if (session.canceled) return;
    if (best) {
      applyVoiceTranscript(best);
    } else if (!session.stopRequested && !session.errorHandled) {
      U.notice(T('voice.errNoSpeech'), 'warn');
    }
  }

  function startVoice() {
    if (voice) return;
    if (S.state.settings && S.state.settings.voiceInput === false) {
      U.notice(T('voice.off'), 'warn');
      return;
    }
    var SR = window.SpeechRecognition || window.webkitSpeechRecognition;
    if (!SR) { U.notice(T('voice.unavailable'), 'warn'); return; }
    var rec;
    try { rec = new SR(); } catch (e) { U.notice(T('voice.unavailable'), 'warn'); return; }
    // 7.0.0 — English-only: speech recognition always uses the English locale (no language picker)
    rec.lang = Solar.I18n ? Solar.I18n.speechLocale() : 'en-US';
    rec.interimResults = true;
    rec.continuous = true;
    rec.maxAlternatives = 1;
    if (inputEl) { try { inputEl.blur(); } catch (e) {} }
    var session = {
      rec: rec, startedAt: Date.now(), finalText: '', interimText: '',
      stopRequested: false, canceled: false, ended: false, errorHandled: false,
      stopTimer: null, tick: null
    };
    voice = session;
    rec.onresult = function (ev) {
      if (voice !== session || session.canceled) return;
      var fin = '', inter = '';
      var res = (ev && ev.results) || [];
      for (var i = 0; i < res.length; i++) {
        var r = res[i];
        var t = (r && r[0] && typeof r[0].transcript === 'string') ? r[0].transcript : '';
        if (r && r.isFinal) fin += t; else inter += t;
      }
      session.finalText = fin;
      session.interimText = inter;
      updateVoiceCapsule();
    };
    rec.onerror = function (ev) {
      if (voice !== session) return;
      var code = (ev && ev.error) || '';
      if (code === 'aborted' && session.canceled) return;
      if (session.stopRequested && (code === 'no-speech' || code === 'no-match')) {
        // Tapping Done and getting “no match” keeps the words already on screen.
        session.errorHandled = true;
        finishVoice(true);
        return;
      }
      session.errorHandled = true;
      var msg = voiceErrorText(code);
      finishVoice(false);
      if (msg) U.notice(msg, /permission/i.test(msg) ? 'error' : 'warn');
    };
    rec.onend = function () {
      if (voice !== session) return;
      session.ended = true;
      finishVoice(true);
    };
    setVoiceUi(true);
    startVoiceMeter();
    session.tick = setInterval(updateVoiceCapsule, 250);
    try {
      rec.start();
    } catch (e) {
      session.errorHandled = true;
      finishVoice(false);
      U.notice(T('voice.couldNotStart'), 'error');
    }
  }

  // User tapped Done ✓ — stop listening and keep whatever was recognized (Android stopAndKeep).
  function doneVoice() {
    var session = voice;
    if (!session || session.stopRequested) return;
    session.stopRequested = true;
    try { session.rec.stop(); } catch (e) {}
    // If the service goes quiet instead of calling onresult/onend, settle on the live text.
    session.stopTimer = setTimeout(function () {
      if (voice === session) finishVoice(true);
    }, 1600);
  }

  // User tapped Cancel × (or pressed Esc / left Chat) — drop everything recognized so far.
  function cancelVoice() {
    var session = voice;
    if (!session) return;
    session.canceled = true;
    if (session.stopTimer) { clearTimeout(session.stopTimer); session.stopTimer = null; }
    if (session.tick) { clearInterval(session.tick); session.tick = null; }
    voice = null;
    try {
      if (session.rec && typeof session.rec.abort === 'function') session.rec.abort();
      else if (session.rec) session.rec.stop();
    } catch (e) {}
    stopVoiceMeter();
    setVoiceUi(false);
  }

  // ---------- intent detection & live context ----------
  function extractCity(text) {
    var m = /\b(?:weather|forecast|temperature|temp|rain|snow|humidity|wind)\b[^.?!]*?\b(?:in|for|at)\s+([A-Z][A-Za-zÀ-ÿ.'\-]+(?:\s+[A-Z][A-Za-zÀ-ÿ.'\-]+){0,2})/.exec(text);
    if (m) return m[1];
    var m2 = /\b(?:in|for)\s+([A-Z][A-Za-zÀ-ÿ.'\-]+(?:\s+[A-Z][A-Za-zÀ-ÿ.'\-]+){0,2})\s*(?:today|right now|tomorrow|now)?\s*[?.!]*$/.exec(text.trim());
    if (m2 && /weather|forecast|temperature|temp|wear|hot|cold|rain|snow/i.test(text)) return m2[1];
    return null;
  }

  function wantsWeather(text) {
    return /\b(weather|forecast|temperature|humidity|what to wear|how (?:hot|cold) is|will it rain|is it (?:going to )?rain|uv index)\b/i.test(text) && !Solar.Coding.isImageIntent(text);
  }
  function wantsMarket(text) {
    return /\b(stock|stocks|stock market|market check|markets today|s&p|s&p 500|nasdaq|dow jones|apple stock|nvidia|bitcoin|btc|share price|ticker)\b/i.test(text) && !Solar.Coding.isImageIntent(text);
  }
  function wantsFx(text) {
    return /\b(currency|currencies|exchange rate|exchange rates|forex|fx|eur\/usd|gbp\/usd|usd\/jpy|usd\/chf|usd\/cad|usd\/aud|euro|dollar rate)\b/i.test(text) && !Solar.Coding.isImageIntent(text);
  }
  function wantsNews(text) {
    return /\b(news|headlines|top stories|current events|what happened today|what's happening in the world)\b/i.test(text) && !Solar.Coding.isImageIntent(text);
  }

  async function marketSnapshot(force) {
    var cache = S.state.cache;
    if (!force && cache.market && cache.market.quotes && cache.market.quotes.length && Date.now() - (cache.marketAt || 0) < 120000) return cache.market;
    var snap = await Solar.Markets.fetchStocks();
    if (snap.live) { cache.market = snap; cache.marketAt = snap.fetchedAt; S.save(); return snap; }
    if (cache.market && cache.market.quotes && cache.market.quotes.length) return Object.assign({}, cache.market, { live: false });
    return snap;
  }

  async function fxSnapshot(force) {
    var cache = S.state.cache;
    if (!force && cache.fx && cache.fx.quotes && cache.fx.quotes.length && Date.now() - (cache.fxAt || 0) < 120000) return cache.fx;
    var snap = await Solar.Markets.fetchFx();
    if (snap.live) { cache.fx = snap; cache.fxAt = snap.fetchedAt; S.save(); return snap; }
    if (cache.fx && cache.fx.quotes && cache.fx.quotes.length) return Object.assign({}, cache.fx, { live: false });
    return snap;
  }

  async function weatherSnapshot(placeName) {
    var st = S.state.weather;
    var usePlace = placeName || st.place || 'New York';
    if (placeName && placeName.toLowerCase() !== String(st.place || '').toLowerCase()) {
      var list = await Solar.Weather.geocode(placeName).catch(function () { return []; });
      if (!list.length) throw new Error('place-not-found');
      var p = list[0];
      return Solar.Weather.fetchForPlace({ place: p.name, admin: p.admin1, country: p.country, lat: p.lat, lon: p.lon });
    }
    if (st.lat != null && st.lon != null) return Solar.Weather.fetchForPlace(st);
    return Solar.Weather.fetchForPlace({ place: 'New York', lat: 40.71427, lon: -74.00597 });
  }
  C.weatherSnapshot = weatherSnapshot;

  function contextBlock(lines) { return lines.join('\n'); }

  // ---------- main turn execution ----------
  async function executeAssistant(chat, aMsg) {
    var msgs = chat.messages;
    var userMsg = null;
    for (var i = msgs.length - 1; i >= 0; i--) if (msgs[i].role === 'user') { userMsg = msgs[i]; break; }
    var userText = userMsg ? userMsg.content : '';
    var reduce = !!S.state.settings.reduceMotion;
    var ctl = new AbortController();
    abortCtl = ctl;
    busy = true;
    aMsg.pending = true;
    aMsg.status = T('phase.thinking');
    aMsg.sources = null;
    aMsg.searchNote = null;
    aMsg.thinkMs = null;
    aMsg.reasoning = null;
    aMsg.searchPhases = [T('phase.thinking')];
    try { if (S.trackUsage) S.trackUsage(10); } catch (e) {}
    if (Solar.App && Solar.App.resetMarkFlags) Solar.App.resetMarkFlags();
    if (isMobile() && Solar.App && Solar.App.setCapsule) Solar.App.setCapsule(T('phase.thinking'), true);
    updateComposer();

    function finish() {
      busy = false; abortCtl = null;
      aMsg.pending = false;
      S.touchChat(chat);
      if (Solar.App && Solar.App.resetMarkFlags) Solar.App.resetMarkFlags();
      if ((aMsg.error || aMsg.aiError) && Solar.App && Solar.App.setCapsule && isMobile()) { Solar.App.setCapsule(T('phase.failed'), false); setTimeout(function () { Solar.App.setCapsule('Solar', false); }, 2000); }
      else if (Solar.App && Solar.App.setCapsule) Solar.App.setCapsule('Solar', false);
      updateComposer();
      renderMessages();
      scrollBottom();
    }

    try {
      // ---------- 0. (6.5.0) NO instant local shortcuts: every message — greetings, identity,
      // math, date/time and everything else — goes straight to the real live AI cascade below.

      // ---------- 0b. (6.6.0) Attachments — Android 3.4.7 image & file recognition ----------
      // Every attached photo goes through Solar.Vision (local metadata + live multi-model vision
      // cascade → protected [Visual analysis — …] block); every file goes through local
      // Solar.Vision.analyzeFile ([Attached file — …] block). Blocks persist on the attachment so
      // follow-ups and reopened chats never re-analyze, exactly like Android's DarlexImage.description.
      var userAtts = (userMsg && userMsg.attachments) ? userMsg.attachments : [];
      function attachmentBlocks(m) {
        if (!m || !m.attachments) return '';
        return m.attachments.map(function (a) { return a.description || a.failedBlock || ''; }).filter(Boolean).join('\n\n');
      }
      if (userAtts.length) {
        var fileAtts = userAtts.filter(function (a) { return a.kind !== 'image'; });
        var imgAtts = userAtts.filter(function (a) { return a.kind === 'image'; });
        if (fileAtts.length) {
          setPhase(aMsg, T('phase.readingFile'));
          if (Solar.App && Solar.App.setMarkFlags) Solar.App.setMarkFlags({ reviewingFiles: true });
          renderMessages(); scrollBottom();
          for (var fi = 0; fi < fileAtts.length; fi++) {
            var fa = fileAtts[fi];
            if (fa.description) continue;
            var fres = await Solar.Vision.analyzeFile(fa, pendingFileBytes[fa.id]);
            if (ctl.signal.aborted) { finish(); return; }
            fa.description = fres.block;
            fa.docKind = fres.kind;
            fa.docSummary = fres.summary;
            delete pendingFileBytes[fa.id];
          }
        }
        if (imgAtts.length) {
          var okImgs = 0, failImgs = [];
          setPhase(aMsg, T('phase.analyzingImage'));
          if (Solar.App && Solar.App.setMarkFlags) Solar.App.setMarkFlags({ reviewingFiles: true });
          renderMessages(); scrollBottom();
          for (var ii = 0; ii < imgAtts.length; ii++) {
            var ia = imgAtts[ii];
            if (ia.description) { okImgs++; continue; }
            var vres = await Solar.Vision.analyzeImage(ia, userText, { signal: ctl.signal });
            if (ctl.signal.aborted) { finish(); return; }
            ia.meta = vres.meta;
            ia.visionRoute = vres.route;   // diagnostics only — never displayed
            ia.visionMs = vres.ms;
            if (vres.cloudOk) { ia.description = vres.block; delete ia.failedBlock; okImgs++; }
            else { ia.failedBlock = vres.block; failImgs.push(ia); }
          }
          if (okImgs === 0) {
            // Android 3.4.7 honesty rule: when no vision route responds, never invent what is in a photo.
            aMsg.aiError = 'vision';
            aMsg.status = '';
            if (Solar.App && Solar.App.resetMarkFlags) Solar.App.resetMarkFlags();
            finish();
            return;
          }
        }
        if (Solar.App && Solar.App.resetMarkFlags) Solar.App.resetMarkFlags();
        setPhase(aMsg, T('phase.thinking'));
        renderMessages(); scrollBottom();
      }
      var attBlocks = attachmentBlocks(userMsg);

      // ---------- 1. Image intent ----------
      if (!userAtts.length && Solar.Coding.isImageIntent(userText) && S.state.settings.connectors.image !== false) {
        var prompt = Solar.Coding.cleanImagePrompt(userText);
        aMsg.artKind = 'image';
        aMsg.artPrompt = prompt;
        aMsg.status = T('phase.creatingImage');
        updateTypingStatus(T('phase.creatingImage'));
        if (Solar.App && Solar.App.setMarkFlags) Solar.App.setMarkFlags({ creatingImage: true });
        renderMessages(); scrollBottom();
        var img = await Solar.Images.generate(prompt);
        if (ctl.signal.aborted) { finish(); return; }
        if (img.ok) {
          aMsg.artUrl = img.dataUrl;
          aMsg.artKind = 'image';
        } else {
          aMsg.artKind = 'image-failed';
          aMsg.artError = img.error || T('chat.artFailedDefault');
        }
        finish();
        return;
      }

      // ---------- 2. Coding intent ----------
      // 6.7.0 — mobile (< 900 px) has NO code editor / Coding Studio: coding requests are answered by the
      // live AI directly in chat as inline fenced markdown code blocks (Android 3.4.7 parity). Desktop keeps Studio.
      var mobileCoding = isMobile() && Solar.Coding.isCodingIntent(userText) && S.state.settings.connectors.coding !== false;
      if (!isMobile() && Solar.Coding.isCodingIntent(userText) && S.state.settings.connectors.coding !== false) {
        aMsg.codeStatus = 'coding';
        aMsg.codeSummary = T('chat.readingRequest');
        setPhase(aMsg, T('phase.coding'));
        if (Solar.App && Solar.App.setMarkFlags) Solar.App.setMarkFlags({ writing: true }); // Android: laptop writing mark while coding
        renderMessages(); scrollBottom();
        var codingPrompt = Solar.Coding.buildCodingPrompt(userText);
        if (attBlocks) codingPrompt += '\n\n' + attBlocks;
        var cResult = await Solar.AI.chat([{ role: 'user', content: codingPrompt }], {
          coding: true, maxTokens: 8192, temperature: 0.25, timeoutMs: 90000, totalBudgetMs: 110000,
          signal: ctl.signal, streamDelayMs: 0,
          onStatus: function (s) { aMsg.codeSummary = T('chat.codingSub'); updateCodingStatus(aMsg); },
          onToken: function (partial) { aMsg._raw = partial; }
        });
        var raw = cResult.ok ? (cResult.text || aMsg._raw || '') : '';
        if (cResult.ok && Solar.Coding.needsContinuation(raw) && !ctl.signal.aborted) {
          aMsg.codeSummary = T('chat.finishingFiles'); updateCodingStatus(aMsg);
          var cont = await Solar.AI.chat([
            { role: 'user', content: codingPrompt },
            { role: 'assistant', content: raw },
            { role: 'user', content: 'Continue the project from exactly where you stopped. Output only the remaining text and files — keep the exact <<<FILE:name>>> … <<<END>>> format, never repeat a finished file, and end the last file with <<<END>>>.' }
          ], { coding: true, maxTokens: 8192, temperature: 0.25, timeoutMs: 90000, totalBudgetMs: 110000, signal: ctl.signal, streamDelayMs: 0 });
          if (cont.ok && cont.text) raw = Solar.Coding.joinContinuation(raw, cont.text);
        }
        delete aMsg._raw;
        if (ctl.signal.aborted) { finish(); return; }
        if (cResult.ok) {
          var parsed = Solar.Coding.parse(raw, userText);
          if (parsed.files.length) {
            var langs = [];
            parsed.files.forEach(function (f) { if (langs.indexOf(f.language) < 0) langs.push(f.language); });
            var project = {
              id: 'p' + U.uid(9), title: parsed.title, summary: parsed.summary, prompt: userText,
              files: parsed.files, createdAt: new Date().toISOString(), updatedAt: new Date().toISOString(), messageId: aMsg.id
            };
            S.state.projects.unshift(project);
            S.state.projects = S.state.projects.slice(0, 40);
            aMsg.codeStatus = 'done';
            aMsg.codeProjectId = project.id;
            aMsg.codeTitle = parsed.title;
            aMsg.codeSummary = parsed.summary;
            aMsg.codeChips = langs;
          } else {
            aMsg.codeStatus = null;
            aMsg.content = raw || '';
          }
        } else {
          aMsg.codeStatus = 'failed';
          aMsg.codeError = cResult.offline ? T('chat.allRoutesOff') : (cResult.error || T('chat.codeFailedDefault'));
        }
        finish();
        return;
      }

      // ---------- 3. Live cards & grounding context ----------
      var ctx = [];
      var pastedUrls = Solar.Search.extractUrls(userText);
      if (!pastedUrls.length && S.state.settings.connectors.weather !== false && wantsWeather(userText)) {
        try {
          aMsg.status = T('phase.checkingWeather'); updateTypingStatus(aMsg.status);
          var placeName = extractCity(userText);
          var wsnap = await weatherSnapshot(placeName);
          aMsg.weather = wsnap;
          var cur = wsnap.current, d0 = wsnap.days[0] || {};
          ctx.push('Live weather snapshot for ' + wsnap.place + ' (use these exact numbers, present them naturally, never mention any data provider): ' +
            Solar.DATA.weatherLabel(cur.code, cur.isDay)[0] + ', ' + Math.round(cur.tempC) + '°C (' + Math.round(cur.tempC * 9 / 5 + 32) + '°F), feels like ' + Math.round(cur.feelsC) + '°C, humidity ' + cur.humidity + '%, wind ' + Math.round(cur.windKmh) + ' km/h, UV ' + cur.uv + ', today high ' + Math.round(d0.maxC) + '°C / low ' + Math.round(d0.minC) + '°C, precipitation chance ' + Math.round(d0.precipProb || 0) + '%' +
            (wsnap.air ? ', air quality US AQI ' + Math.round(wsnap.air.usAqi) + ' (' + wsnap.air.category + ')' : '') + '.');
          renderMessages(); scrollBottom();
        } catch (e) { /* keep going without card */ }
      }
      if (!pastedUrls.length && S.state.settings.connectors.stocks !== false && wantsMarket(userText)) {
        try {
          aMsg.status = T('phase.checkingMarket'); updateTypingStatus(aMsg.status);
          var msnap = await marketSnapshot(false);
          if (msnap && msnap.quotes && msnap.quotes.length) {
            aMsg.market = msnap;
            ctx.push('Live stock market snapshot (exact numbers, never name a data provider): ' + msnap.quotes.map(function (q) {
              var pct = Solar.Markets.changePct(q);
              return q.name + ' (' + q.symbol + ') ' + Solar.Markets.priceText(q.price) + (pct != null ? ' (' + (pct >= 0 ? '+' : '') + pct.toFixed(2) + '%)' : '');
            }).join('; ') + '.');
            renderMessages(); scrollBottom();
          }
        } catch (e) {}
      }
      if (!pastedUrls.length && S.state.settings.connectors.fx !== false && wantsFx(userText)) {
        try {
          aMsg.status = T('phase.checkingCurrency'); updateTypingStatus(aMsg.status);
          var fsnap = await fxSnapshot(false);
          if (fsnap && fsnap.quotes && fsnap.quotes.length) {
            ctx.push('Live currency rates (exact numbers, never name a data provider): ' + fsnap.quotes.map(function (q) {
              var pct = q.hasChange === false ? null : Solar.Markets.changePct(q);
              return q.name + ' ' + Solar.Markets.fxPriceText(q.price) + (pct != null ? ' (' + (pct >= 0 ? '+' : '') + pct.toFixed(2) + '%)' : '');
            }).join('; ') + '.');
          }
        } catch (e) {}
      }
      // ---------- 3b. Massive multi-engine web search + deep page reading ----------
      var priorHistory = chat.messages.filter(function (m) { return m !== aMsg && !m.pending && (m.role === 'user' || m.role === 'assistant'); }).map(function (m) { return { role: m.role, content: m.content || '' }; });
      var wantSearch = !mobileCoding && (pastedUrls.length > 0 || Solar.Search.shouldRun(userText, priorHistory));
      var searchUsed = false;
      if (wantSearch && S.state.settings.connectors.search !== false) {
        searchUsed = true;
        if (pastedUrls.length) {
          setPhase(aMsg, T('phase.readingPages'));
          renderMessages(); scrollBottom();
          var pages = await Solar.Search.readUrls(pastedUrls, { max: 6, maxChars: 3000, timeoutMs: 9000, signal: ctl.signal });
          if (ctl.signal.aborted) { finish(); return; }
          var okPages = pages.filter(function (p) { return p && p.ok; });
          var failCount = pages.length - okPages.length;
          if (okPages.length) {
            aMsg.sources = Solar.Search.sourcesFromPages(okPages);
            ctx.push(Solar.Search.formatPageContext(okPages));
            if (failCount > 0) aMsg.searchNote = failCount === 1 ? T('chat.searchNoteOneLink') : T('chat.searchNoteLinks', { n: failCount });
          } else {
            aMsg.searchNote = T('chat.searchNoteLink');
            ctx.push('[The user pasted ' + pastedUrls.length + ' link(s), but the page content could not be read right now. Tell the user briefly and plainly that the page could not be read, and do not invent its content. URLs: ' + pastedUrls.join(', ') + ']');
          }
          renderMessages(); scrollBottom();
        } else {
          var query = Solar.Search.buildQuery(userText, priorHistory);
          setPhase(aMsg, T('phase.searchingWeb'));
          renderMessages(); scrollBottom();
          var report = null;
          try {
            report = await Solar.Search.search(query, { signal: ctl.signal });
          } catch (e) {
            report = { query: query, items: [], enginesOk: [], enginesFailed: [String(e)], live: false, offline: false, error: 'unreachable' };
          }
          if (ctl.signal.aborted) { finish(); return; }
          if (report && report.items && report.items.length) {
            setPhase(aMsg, T('phase.readingPages'));
            renderMessages(); scrollBottom();
            try { await Solar.Search.deepRead(report, { maxPages: 6, maxChars: 3000, timeoutMs: 9000, signal: ctl.signal }); } catch (e) {}
            if (ctl.signal.aborted) { finish(); return; }
            aMsg.sources = Solar.Search.sourcesFromReport(report, 12);
            ctx.push(Solar.Search.formatContext(report));
            aMsg.searchNote = null;
          } else {
            var offline = !!(report && report.offline);
            var empty = !!(report && report.error === 'empty');
            aMsg.searchNote = offline ? T('chat.searchNoteOffline') : (empty ? T('chat.searchNoteEmpty') : T('chat.searchNoteUnreachable'));
            ctx.push(Solar.Search.formatUnavailableContext(query, offline));
          }
          renderMessages(); scrollBottom();
        }
      }
      if (searchUsed) setPhase(aMsg, T('phase.thinking'));
      if (S.state.memories && S.state.memories.length) {
        ctx.push('Things the user asked Solar to remember: ' + S.state.memories.slice(0, 12).map(function (m) { return m.text; }).join(' | '));
      }
      // ---------- 4. Live AI cascade ----------
      // 6.6.0 — each user message's protected [Visual analysis — …] / [Attached file — …] blocks
      // travel with the conversation (Android stores them on DarlexImage.description), so the
      // chat model always sees the exact evidence and follow-up questions work too.
      var history = chat.messages.filter(function (m) { return m !== aMsg && !m.pending && (m.role === 'user' || m.role === 'assistant') && (m.content || '').trim() && !m.aiError; })
        .map(function (m) {
          var content = m.content || '';
          if (m.role === 'user' && m.attachments && m.attachments.length) {
            var blocks = m.attachments.map(function (a) { return a.description || a.failedBlock || ''; }).filter(Boolean);
            if (blocks.length) content = content + '\n\n' + blocks.join('\n\n');
          }
          // 6.7.0 — mobile coding requests are answered inline: the instruction travels with this turn only.
          if (mobileCoding && m === userMsg) {
            content += '\n\n[The user is on the mobile app. Write the complete, clean, working code directly in your reply inside fenced markdown code blocks with the correct language tag (for example ```html, ```css, ```javascript, ```python, ```kotlin, ```swift). Put each file in its own code block when the request needs more than one language. Keep any explanation brief, and never mention an editor, coding studio, preview pane or files — the code is shown inline in the chat.]';
          }
          return { role: m.role, content: content };
        });
      if (!history.length) history = [{ role: 'user', content: userText + (attBlocks ? '\n\n' + attBlocks : '') }];

      var deep = Solar.AI.isDeepQuestion(userText);
      var res = await Solar.AI.chat(history, {
        context: ctx.length ? ctx.join('\n\n') : null,
        signal: ctl.signal,
        deep: deep,
        statusLabel: T('phase.thinking'),
        streamDelayMs: reduce ? 0 : (searchUsed ? 4 : 9),
        maxTokens: deep ? 8192 : 4096, totalBudgetMs: deep ? 65000 : 55000,
        onStatus: function (s) { aMsg.status = s; updateTypingStatus(s); },
        onToken: function (partial) {
          aMsg.content = partial;
          if (aMsg.status !== T('phase.writing')) { aMsg.status = T('phase.writing'); setPhase(aMsg, T('phase.writing')); }
          var cardEl = col && col.querySelector('[data-mid="' + aMsg.id + '"] .ai-card');
          if (!cardEl) { renderMessages(); scrollBottom(); }
          updateStreamingCard(aMsg);
        }
      });
      if (ctl.signal.aborted) { finish(); return; }
      if (res.ok) {
        aMsg.content = searchUsed ? stripSearchSourceTail(res.text) : res.text;
        if (mobileCoding && !/```/.test(aMsg.content) && aMsg.content) {
          // Ensure a coding answer always lands in a real code block even if the model forgot the fence.
          aMsg.content = '```\n' + aMsg.content + '\n```';
        }
        aMsg.offline = !!res.offline;
        aMsg.thinkMs = res.thinkMs || 0;
        aMsg.reasoning = res.reasoning || '';
      } else {
        aMsg.aiError = 'offline';
        aMsg.content = '';
      }
      finish();
    } catch (err) {
      aMsg.pending = false;
      if (!aMsg.content && !aMsg.weather && !aMsg.market && !aMsg.artKind && !aMsg.codeStatus) aMsg.aiError = 'offline';
      finish();
    }
  }

  function updateCodingStatus(aMsg) {
    if (!col) return;
    var el = col.querySelector('[data-mid="' + aMsg.id + '"] .code-sub');
    if (el) el.textContent = aMsg.codeSummary || 'Coding…';
  }

  // ---------- sending ----------
  async function sendPromptText(text) {
    text = String(text || '').trim();
    if (!text || busy) return;
    var chat = currentChat();
    var at = new Date().toISOString();
    var content = text;
    if (replyQuote) {
      content = '[Replying to Solar: "' + replyQuote.snippet + '"] ' + text;
      replyQuote = null;
    }
    var userMsg = { id: 'm' + U.uid(9), role: 'user', content: content, at: at, attachments: attachments.slice() };
    attachments = [];
    chat.messages.push(userMsg);
    if (chat.title === 'New chat' || !chat.title) chat.title = S.titleFromPrompt(text);
    var aMsg = { id: 'm' + U.uid(9), role: 'assistant', content: '', at: new Date().toISOString(), pending: true, status: T('phase.thinking') };
    chat.messages.push(aMsg);
    S.touchChat(chat);
    renderMessages();
    updateComposer();
    scrollBottom();
    await executeAssistant(chat, aMsg);
  }

  function sendFromComposer() {
    if (busy) return;
    var text = inputEl ? inputEl.value.trim() : '';
    if (!text && !attachments.length) return;
    if (!text && attachments.length) {
      var onlyImages = attachments.every(function (a) { return a.kind === 'image'; });
      text = attachments.length > 1 && !onlyImages ? T('chat.attachedPromptFiles') : T(attachments[0].kind === 'image' ? 'chat.attachedPromptImage' : 'chat.attachedPromptFile');
    }
    inputEl.value = '';
    autosize();
    sendPromptText(text);
  }

  function stopGeneration() {
    if (abortCtl) { try { abortCtl.abort(); } catch (e) {} }
    var chat = currentChat();
    var last = chat.messages[chat.messages.length - 1];
    if (last && last.pending) {
      last.pending = false;
      if (!last.content && !last.weather && !last.market && !last.codeStatus && !last.artKind) last.content = T('chat.stopped');
    }
    busy = false;
    if (Solar.App && Solar.App.resetMarkFlags) Solar.App.resetMarkFlags();
    if (Solar.App && Solar.App.setCapsule) Solar.App.setCapsule('Solar', false);
    updateComposer();
    renderMessages();
    S.touchChat(chat);
  }

  // ---------- delegated events ----------
  function findMsg(id) {
    var chat = currentChat();
    return (chat.messages || []).filter(function (m) { return m.id === id; })[0] || null;
  }

  function onClick(e) {
    var t = e.target;
    if (t.closest && t.closest('#chat-greet')) {
      mobileGreet = Solar.DATA.pickAndroidGreeting(new Date(), !!S.state.anonymous, mobileGreet);
      var gel = document.getElementById('chat-greet');
      if (gel) gel.textContent = Solar.I18n ? Solar.I18n.greeting(mobileGreet) : mobileGreet;
      scheduleGreetingRotate();
      return;
    }
    var metricBtn = t.closest('[data-wx-metric]');
    if (metricBtn) {
      var root = metricBtn.closest('[data-wx-root]');
      var m = root && root.dataset.wxRoot.indexOf('msg-') === 0 ? findMsg(root.dataset.wxRoot.slice(4)) : null;
      if (m) { m.uiMetric = metricBtn.dataset.wxMetric; renderMessages(); }
      return;
    }
    var unitBtn = t.closest('[data-wx-units] button');
    if (unitBtn) {
      S.state.weather.units = unitBtn.dataset.unit; S.save(); renderMessages(); return;
    }
    if (t.closest('[data-act="wx-showall"]')) {
      var r2 = t.closest('[data-wx-root]');
      if (r2 && r2.dataset.wxRoot.indexOf('msg-') === 0) {
        var id2 = r2.dataset.wxRoot.slice(4);
        expandedDays[id2] = !expandedDays[id2];
        renderMessages();
      }
      return;
    }
    if (t.closest('[data-act="mk-refresh"]')) { refreshInlineMarket(); return; }

    var actBtn = t.closest('[data-act]');
    if (actBtn) {
      var act = actBtn.dataset.act;
      var mid = actBtn.dataset.mid;
      var chat = currentChat();
      var m = mid ? findMsg(mid) : null;
      if (act === 'copy' && m) { U.copyText(m.content || '', actBtn); return; }
      if (act === 'view-image') { openImageViewer(actBtn.dataset.src, actBtn.dataset.name); return; }
      if (act === 'speak' && m) {
        if (Solar.TTS.speaking && Solar.TTS.currentId === m.id) Solar.TTS.stop();
        else Solar.TTS.speak(m.content || '', S.state.settings.voiceRate || 1, m.id);
        return;
      }
      if (act === 'reply' && m) { replyQuote = { id: m.id, snippet: (m.content || '').replace(/\s+/g, ' ').slice(0, 70) }; updateComposer(); if (inputEl) inputEl.focus(); return; }
      if (act === 'clear-reply') { replyQuote = null; updateComposer(); return; }
      if (act === 'rm-attach') { delete pendingFileBytes[actBtn.dataset.aid]; attachments = attachments.filter(function (a) { return a.id !== actBtn.dataset.aid; }); updateComposer(); return; }
      if (act === 'toggle-sources' && m) {
        sourceDrawerId = sourceDrawerId === m.id ? null : m.id;
        renderSourcesDrawer();
        renderMessages();
        return;
      }
      if (act === 'toggle-thought' && m) { expandedThought[m.id] = !expandedThought[m.id]; renderMessages(); return; }
      if (act === 'open-code') { if (!isMobile() && Solar.Views.studio) Solar.Views.studio.open(actBtn.dataset.pid); return; }
      if (act === 'download-art' && m) { if (m.artUrl) { var a = document.createElement('a'); a.href = m.artUrl; a.download = 'solar-image-' + U.uid(5) + '.jpg'; a.click(); } return; }
      if (act === 'retry-ai' && m) {
        if (m.aiError === 'vision') {
          if (Solar.Vision && Solar.Vision.clearCooldowns) Solar.Vision.clearCooldowns();
          var rchat = currentChat();
          (rchat.messages || []).forEach(function (um) {
            if (um.role === 'user' && um.attachments) um.attachments.forEach(function (a) { if (a.kind === 'image') { delete a.failedBlock; } });
          });
        }
        m.aiError = null; m.codeStatus = null; m.codeError = null; m.content = ''; m.thinkMs = null; m.reasoning = null;
        executeAssistant(chat, m); return;
      }
      if (act === 'retry-image' && m) {
        m.artKind = 'image'; m.artError = null;
        executeAssistant(chat, m); return;
      }
      if (act === 'regen' && m) {
        var idx = chat.messages.indexOf(m);
        if (idx >= 0) {
          // drop this reply and anything after it
          chat.messages.splice(idx);
          var fresh = { id: 'm' + U.uid(9), role: 'assistant', content: '', at: new Date().toISOString(), pending: true, status: 'Thinking…' };
          chat.messages.push(fresh);
          S.touchChat(chat);
          renderMessages(); scrollBottom();
          executeAssistant(chat, fresh);
        }
        return;
      }
    }
    // copy code buttons
    var copyBtn = t.closest('.md-copy');
    if (copyBtn) {
      var card = copyBtn.closest('.md-code');
      var code = card ? card.querySelector('code') : null;
      if (code) U.copyText(code.textContent || '', copyBtn);
      return;
    }
  }

  async function refreshInlineMarket() {
    var chat = currentChat();
    var msgs = chat.messages || [];
    for (var i = msgs.length - 1; i >= 0; i--) {
      if (msgs[i].market) {
        var snap = await Solar.Markets.fetchStocks();
        if (snap.live) { msgs[i].market = snap; S.state.cache.market = snap; S.state.cache.marketAt = snap.fetchedAt; S.save(); }
        else U.notice(T('chat.quotesOff'), 'error');
        renderMessages();
        return;
      }
    }
  }

  // ---------- public view ----------
  C.init = function (root) {
    rootEl = root;
    ensureSourcesRoot();
    root.innerHTML =
      '<div class="chat-scroll" id="chat-scroll"><div class="chat-col" id="chat-col"></div></div>' +
      '<div class="composer-dock"><div class="composer" id="composer">' +
        '<textarea class="composer-input" id="composer-input" rows="1" placeholder="' + U.esc(T('chat.placeholderDesk')) + '" aria-label="' + U.esc(T('chat.inputLabel')) + '"></textarea>' +
        '<div class="composer-bar">' +
          '<button class="composer-plus" id="composer-plus" type="button" title="' + U.esc(T('chat.attachTitle')) + '" aria-label="' + U.esc(T('chat.attachTitle')) + '">' + U.icon('i-plus', 20) + '</button>' +
          '<div class="spacer"></div>' +
          '<button class="composer-mic" id="composer-mic" type="button" title="' + U.esc(T('chat.voiceTitle')) + '" aria-label="' + U.esc(T('chat.voiceTitle')) + '">' + U.icon('i-mic', 22) + '</button>' +
          '<button class="send-btn" id="composer-send" type="button"><span class="send-ico">↑</span><span class="send-lbl"> ' + U.esc(T('chat.send')) + '</span></button>' +
        '</div>' +
        '<div class="voice-capsule" id="composer-voice" role="group" aria-label="' + U.esc(T('chat.voiceTitle')) + '">' +
          '<button class="vc-btn vc-cancel" id="vc-cancel" type="button" aria-label="' + U.esc(T('chat.cancelVoice')) + '" title="' + U.esc(T('chat.cancelVoice')) + '">' + U.icon('i-close', 19) + '</button>' +
          '<div class="vc-center">' +
            '<div class="vc-bars" id="vc-bars" aria-hidden="true"><i></i><i></i><i></i><i></i><i></i><i></i><i></i></div>' +
            '<span class="vc-text is-listening" id="vc-text" data-state="listening">' + U.esc(T('phase.listening')) + '</span>' +
            '<span class="vc-timer" id="vc-timer">00:00</span>' +
          '</div>' +
          '<button class="vc-btn vc-done" id="vc-done" type="button" aria-label="' + U.esc(T('chat.keepVoice')) + '" title="' + U.esc(T('chat.keepVoice')) + '">' + U.icon('i-check', 20) + '</button>' +
        '</div>' +
      '</div></div>';
    scroller = root.querySelector('#chat-scroll');
    col = root.querySelector('#chat-col');
    composerEl = root.querySelector('#composer');
    inputEl = root.querySelector('#composer-input');
    sendBtn = root.querySelector('#composer-send');

    inputEl.addEventListener('input', function () { autosize(); updateComposer(); });
    inputEl.addEventListener('focus', function () { composerEl.classList.add('focus'); });
    inputEl.addEventListener('blur', function () { composerEl.classList.remove('focus'); });
    inputEl.addEventListener('keydown', function (e) {
      if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); sendFromComposer(); }
    });
    sendBtn.addEventListener('click', function () {
      if (busy) stopGeneration(); else sendFromComposer();
    });
    root.querySelector('#composer-plus').addEventListener('click', function (e) {
      e.stopPropagation();
      if (isMobile()) { openPlusSheetMobile(); return; }
      Solar.UI.popover(e.currentTarget, '<button class="pop-item" data-pop="attach">' + U.icon('i-plus', 16) + ' ' + U.esc(T('chat.attachFileOrImage')) + '</button>', {
        align: 'left',
        onClose: function () {}
      });
      var pop = document.querySelector('.popover');
      if (pop) pop.addEventListener('click', function (ev) {
        if (ev.target.closest('[data-pop="attach"]')) { Solar.UI.closePopover(); openAttachPicker(); }
      });
    });
    var micBtn = root.querySelector('#composer-mic');
    if (micBtn) micBtn.addEventListener('click', function (e) { e.stopPropagation(); startVoice(); });
    var vcCancel = root.querySelector('#vc-cancel');
    if (vcCancel) vcCancel.addEventListener('click', function (e) { e.stopPropagation(); cancelVoice(); });
    var vcDone = root.querySelector('#vc-done');
    if (vcDone) vcDone.addEventListener('click', function (e) { e.stopPropagation(); doneVoice(); });
    root.addEventListener('click', onClick);
    // 6.6.0 — drag & drop + clipboard paste (Ctrl+V / mobile paste) attachments
    var dragDepth = 0;
    function setDropVeil(on) {
      var v = document.getElementById('drop-veil');
      if (on && !v) { v = document.createElement('div'); v.id = 'drop-veil'; v.className = 'drop-veil'; v.textContent = T('chat.dropAttach'); document.body.appendChild(v); }
      else if (!on && v) v.remove();
    }
    function hasFiles(e) { return !!(e.dataTransfer && Array.prototype.indexOf.call(e.dataTransfer.types || [], 'Files') >= 0); }
    document.addEventListener('dragenter', function (e) { if (Solar.App && Solar.App.view === 'chat' && hasFiles(e)) { e.preventDefault(); dragDepth++; setDropVeil(true); } });
    document.addEventListener('dragover', function (e) { if (Solar.App && Solar.App.view === 'chat' && hasFiles(e)) { e.preventDefault(); if (e.dataTransfer) e.dataTransfer.dropEffect = 'copy'; } });
    document.addEventListener('dragleave', function () { if (dragDepth > 0) { dragDepth = Math.max(0, dragDepth - 1); if (!dragDepth) setDropVeil(false); } });
    document.addEventListener('drop', function (e) {
      if (!(Solar.App && Solar.App.view === 'chat')) return;
      if (e.dataTransfer && e.dataTransfer.files && e.dataTransfer.files.length) { e.preventDefault(); dragDepth = 0; setDropVeil(false); addFiles(e.dataTransfer.files); }
    });
    document.addEventListener('paste', function (e) {
      if (!(Solar.App && Solar.App.view === 'chat')) return;
      var dt = e.clipboardData; if (!dt || !dt.items) return;
      var files = [];
      for (var i = 0; i < dt.items.length; i++) { var it = dt.items[i]; if (it.kind === 'file') { var f = it.getAsFile(); if (f) files.push(f); } }
      if (files.length) { e.preventDefault(); addFiles(files); }
    });
    var sroot = ensureSourcesRoot();
    sroot.addEventListener('click', function (e) {
      if (e.target.closest('[data-act="close-sources"]') || e.target.classList.contains('sources-scrim')) {
        closeSourcesDrawer();
      }
    });
  };

  C.render = function () {
    if (!rootEl) return;
    // if the active chat changed, clear per-message UI state
    var chat = currentChat();
    if (C._lastChatId !== chat.id) {
      if (voice) cancelVoice();
      C._lastChatId = chat.id;
      sourceDrawerId = null; expandedDays = {}; expandedThought = {}; replyQuote = null; attachments = []; pendingFileBytes = {}; mobileGreet = null;
      // 6.7.0 — reopening a chat shows its messages already in place (no bubbleEnter replay); only new messages animate.
      seenMsgIds = {};
      (chat.messages || []).forEach(function (m) { seenMsgIds[m.id] = 1; });
      renderSourcesDrawer();
    }
    if (sourceDrawerId && !(chat.messages || []).some(function (m) { return m.id === sourceDrawerId && m.sources && m.sources.length; })) {
      sourceDrawerId = null;
      renderSourcesDrawer();
    }
    renderMessages();
    updateComposer();
    autosize();
    scrollBottom();
  };

  C.focusComposer = function () { if (inputEl) { try { inputEl.focus(); } catch (e) {} } };
  C.sendPrompt = function (prompt) {
    if (Solar.Views.welcome && Solar.Views.welcome.isOpen()) Solar.Views.welcome.close();
    setTimeout(function () { sendPromptText(prompt); }, 30);
  };
  C.onTtsState = function () { renderMessages(); };
  // 7.0.0 — refreshes placeholder + button labels
  C.refreshComposer = function () { if (composerEl) { updateComposer(); autosize(); } };
  // ChromeOS 1.0.0 — share target / file handler support: prefill the composer or attach launched files
  C.setDraft = function (text) {
    if (!inputEl) return;
    inputEl.value = text == null ? '' : String(text);
    autosize(); updateComposer();
    try { inputEl.focus(); inputEl.setSelectionRange(inputEl.value.length, inputEl.value.length); } catch (e) {}
  };
  C.addFiles = function (fileList) { return addFiles(fileList); };
  C.isVoiceListening = function () { return !!voice; };
  C.startVoice = startVoice;
  C.cancelVoice = cancelVoice;
  C.doneVoice = doneVoice;

  Solar.Views.chat = C;
})();
