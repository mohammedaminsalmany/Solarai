// Solar ChromeOS 1.0.0 — Solar Coding Studio: explorer, editor, live sandboxed preview, console, .zip export
window.Solar = window.Solar || {}; Solar.Views = Solar.Views || {};

(function () {
  var U = Solar.U, S = Solar.Store;
  var rootEl = null;
  var project = null;
  var activeFileIdx = 0;
  var stView = 'split';        // split | code | preview
  var device = 'desktop';      // desktop | tablet | mobile
  var autoRefresh = true;
  var consoleOpen = true;
  var refreshTimer = null;
  var saveTimer = null;

  var KW = {
    JavaScript: 'const|let|var|function|return|if|else|for|while|do|switch|case|break|continue|new|class|extends|this|typeof|instanceof|import|export|from|default|async|await|try|catch|finally|throw|null|undefined|true|false|in|of|delete|yield|static|get|set|super',
    TypeScript: 'const|let|var|function|return|if|else|for|while|new|class|extends|this|typeof|import|export|from|default|async|await|try|catch|throw|null|undefined|true|false|interface|type|enum|public|private|readonly|as|implements',
    Python: 'def|class|return|if|elif|else|for|while|import|from|as|with|try|except|finally|raise|lambda|None|True|False|and|or|not|in|is|pass|break|continue|yield|async|await|global|nonlocal|assert|del|self',
    CSS: 'important|media|keyframes|import|font-face|root|supports|from|to',
    'C#': 'using|namespace|class|struct|public|private|protected|static|void|int|string|bool|double|var|new|return|if|else|for|foreach|while|switch|case|break|continue|try|catch|finally|throw|null|true|false|this|base|override|virtual|async|await|interface|enum|record|get|set|const|readonly'
  };

  function hl(code, lang) {
    lang = lang || 'Text';
    if (lang === 'HTML' || lang === 'XML' || lang === 'SVG') return hlHtml(code);
    if (lang === 'CSS') return hlGeneric(code, 'CSS', /\/\*[\s\S]*?\*\//);
    if (lang === 'Markdown') return U.esc(code);
    if (KW[lang]) {
      var comment = lang === 'Python' ? /#[^\n]*/ : /\/\/[^\n]*|\/\*[\s\S]*?\*\//;
      return hlGeneric(code, lang, comment);
    }
    return hlGeneric(code, null, /\/\/[^\n]*|\/\*[\s\S]*?\*\/|#[^\n]*/);
  }

  function hlGeneric(code, lang, commentRx) {
    var kw = lang && KW[lang] ? KW[lang] : null;
    var parts = [];
    parts.push(commentRx.source);
    parts.push('"(?:[^"\\\\\\n]|\\\\.)*"|\'(?:[^\'\\\\\\n]|\\\\.)*\'|`(?:[^`\\\\]|\\\\.)*`');
    parts.push('\\b\\d+(?:\\.\\d+)?\\b');
    if (lang === 'CSS') parts.push('[.#]?[A-Za-z-]+(?=\\s*\\{)');
    if (kw) parts.push('\\b(?:' + kw + ')\\b');
    var rx = new RegExp('(' + parts.join(')|(') + ')', 'g');
    var out = '', last = 0, m;
    while ((m = rx.exec(code))) {
      out += U.esc(code.slice(last, m.index));
      var tok = m[0];
      var cls;
      if (m[1]) cls = 'tk-com';
      else if (m[2]) cls = 'tk-str';
      else if (m[3]) cls = 'tk-num';
      else if (lang === 'CSS' && m[4]) cls = 'tk-tag';
      else if (kw && m[5]) cls = 'tk-kw';
      else cls = 'tk-plain';
      out += '<span class="' + cls + '">' + U.esc(tok) + '</span>';
      last = m.index + tok.length;
    }
    out += U.esc(code.slice(last));
    return out;
  }

  function hlHtml(code) {
    var rx = /(<!--[\s\S]*?-->)|(<\/?)([A-Za-z][\w-]*)((?:\s+[^<>]*?)?)(\/?>)|([^<]+)|(<)/g;
    var out = '', m;
    while ((m = rx.exec(code))) {
      if (m[1]) { out += '<span class="tk-com">' + U.esc(m[1]) + '</span>'; continue; }
      if (m[2] !== undefined) {
        var attrs = m[4] || '';
        var attrsHtml = U.esc(attrs).replace(/([A-Za-z-]+)(=)(&quot;[^&]*?&quot;|&#39;[^&]*?&#39;)/g, '<span class="tk-attr">$1</span>$2<span class="tk-str">$3</span>');
        out += '<span class="tk-punct">' + U.esc(m[2]) + '</span><span class="tk-tag">' + U.esc(m[3]) + '</span>' + attrsHtml + '<span class="tk-punct">' + U.esc(m[5]) + '</span>';
        continue;
      }
      if (m[6] !== undefined) { out += U.esc(m[6]); continue; }
      if (m[7]) out += U.esc(m[7]);
    }
    return out;
  }

  function curFile() { return project && project.files ? project.files[activeFileIdx] || null : null; }

  function previewHtml() { return Solar.Coding.buildPreviewHtml(project); }

  function renderConsole() {
    var con = rootEl.querySelector('#st-console');
    if (!con) return;
    var checks = Solar.Coding.consoleChecks(project);
    var lines = checks.map(function (c) { return '<div class="con-line ' + c.kind + '">' + (c.kind === 'ok' ? '✓ ' : '⚠ ') + U.esc(c.text) + '</div>'; }).join('');
    var files = project.files || [];
    var totalLines = files.reduce(function (a, f) { return a + f.content.split('\n').length; }, 0);
    var bytes = files.reduce(function (a, f) { return a + f.content.length; }, 0);
    lines += '<div class="con-line">' + files.length + ' files · ' + totalLines + ' lines total · ' + bytes + ' chars</div>';
    con.innerHTML = '<div class="con-head"><span>' + U.esc(U.t('studio.consoleOutput')) + '</span><button type="button" data-st="clear-console" style="font-size:11px;color:var(--sub)">' + U.esc(U.t('studio.clear')) + '</button></div>' + lines;
    con.classList.toggle('open', consoleOpen);
  }

  function refreshPreview() {
    var frame = rootEl.querySelector('#st-frame');
    if (frame && project) frame.srcdoc = previewHtml();
    var wrap = rootEl.querySelector('.st-preview-frame-wrap');
    if (wrap) { wrap.className = 'st-preview-frame-wrap ' + (device === 'desktop' ? '' : device); }
    var zoom = rootEl.querySelector('[data-dev-zoom]');
    if (zoom) zoom.textContent = U.t('studio.zoom', { device: U.t(device === 'desktop' ? 'studio.desktop' : device === 'tablet' ? 'studio.tablet' : 'studio.mobile') });
  }

  function schedulePreview() {
    if (!autoRefresh) return;
    clearTimeout(refreshTimer);
    refreshTimer = setTimeout(function () { refreshPreview(); renderConsole(); }, 500);
  }

  function persist() {
    clearTimeout(saveTimer);
    saveTimer = setTimeout(function () {
      project.updatedAt = new Date().toISOString();
      var i = S.state.projects.findIndex(function (p) { return p.id === project.id; });
      if (i >= 0) S.state.projects[i] = project;
      S.save();
    }, 250);
  }

  function renderShell() {
    if (!rootEl || !project) return;
    rootEl.innerHTML =
      '<div class="studio" id="studio">' +
        '<div class="studio-titlebar">' +
          '<div class="st-ico"><img src="' + Solar.asset('app') + '" alt="" style="width:100%;height:100%"/></div>' +
          '<span class="st-name">' + U.esc(U.t('studio.name')) + '</span><span class="st-sub">— ' + U.esc(project.title) + '</span>' +
          '<button class="icon-btn studio-close" type="button" data-st="close" aria-label="' + U.esc(U.t('studio.close')) + '">' + U.icon('i-close', 18) + '</button>' +
        '</div>' +
        '<div class="studio-toolbar">' +
          '<div class="studio-tabs">' +
            ['split', 'code', 'preview'].map(function (v) { return '<button type="button" class="' + (stView === v ? 'on' : '') + '" data-st-view="' + v + '">' + U.esc(U.t(v === 'split' ? 'studio.split' : v === 'code' ? 'studio.code' : 'studio.preview')) + '</button>'; }).join('') +
          '</div>' +
          '<span class="spacer"></span>' +
          '<button class="st-btn ' + (autoRefresh ? 'on' : '') + '" type="button" data-st="auto"><span style="width:7px;height:7px;border-radius:4px;background:currentColor;display:inline-block"></span> Auto-Refresh</button>' +
          '<button class="st-btn" type="button" data-st="refresh">' + U.icon('i-refresh', 14) + '<span>' + U.esc(U.t('studio.refresh')) + '</span></button>' +
          '<button class="st-btn" type="button" data-st="copy">' + U.icon('i-copy', 14) + '<span>' + U.esc(U.t('studio.copyFile')) + '</span></button>' +
          '<button class="st-btn" type="button" data-st="open-tab">' + U.icon('i-globe', 14) + '<span>' + U.esc(U.t('studio.openNewTab')) + '</span></button>' +
          '<button class="st-btn" type="button" data-st="export">' + U.icon('i-download', 14) + '<span>Export .zip</span></button>' +
          '<button class="st-btn" type="button" data-st="console">' + U.icon('i-doc', 14) + '<span>' + U.esc(U.t('studio.console')) + '</span>' + (consoleOpen ? '' : '') + '</button>' +
          '<button class="st-btn coral" type="button" data-st="save">' + U.icon('i-check', 14) + '<span>' + U.esc(U.t('studio.saveFile')) + '</span></button>' +
        '</div>' +
        '<div class="studio-body" data-stview="' + stView + '">' +
          '<div class="studio-explorer">' +
            '<div class="st-explorer-head"><span>' + U.esc(U.t('studio.explorer')) + '</span><button type="button" data-st="new-file" style="font-size:11px;font-weight:600;color:var(--text)">' + U.esc(U.t('studio.newFile')) + '</button></div>' +
            '<div id="st-files"></div>' +
          '</div>' +
          '<div class="studio-editor">' +
            '<div class="st-editor-head"><span class="st-fname" id="st-fname"></span><span class="st-lang" id="st-lang"></span><span id="st-saved" style="margin-left:auto;font-size:11px;color:var(--faint)">' + U.esc(U.t('studio.saved')) + '</span></div>' +
            '<div class="st-editor-scroll" id="st-editor-scroll">' +
              '<pre class="st-gutter" id="st-gutter"></pre>' +
              '<div class="st-code-wrap"><pre class="st-code-pre" id="st-highlight" aria-hidden="true"></pre><textarea class="st-code-area" id="st-input" wrap="off" spellcheck="false" autocomplete="off" autocapitalize="off" aria-label="' + U.esc(U.t('studio.codeEditor')) + '"></textarea></div>' +
            '</div>' +
          '</div>' +
          '<div class="studio-preview">' +
            '<div class="st-preview-head"><span style="font-weight:600;font-size:10.5px;letter-spacing:.06em;color:var(--faint)">' + U.esc(U.t('studio.previewUpper')) + '</span>' +
              '<span class="st-preview-url">solar://preview/' + U.esc(entryName()) + '</span>' +
              '<span class="st-devices">' +
                ['desktop', 'tablet', 'mobile'].map(function (d) { return '<button type="button" class="' + (device === d ? 'on' : '') + '" data-device="' + d + '">' + U.esc(U.t(d === 'desktop' ? 'studio.desktop' : d === 'tablet' ? 'studio.tablet' : 'studio.mobile')) + '</button>'; }).join('') +
              '</span>' +
              '<span data-dev-zoom style="font-size:11px;color:var(--faint)">' + U.esc(U.t('studio.zoom', { device: U.t('studio.desktop') })) + '</span>' +
            '</div>' +
            '<div class="st-preview-stage"><div class="st-preview-frame-wrap"><iframe id="st-frame" title="' + U.esc(U.t('studio.livePreview')) + '" sandbox="allow-scripts allow-modals allow-popups allow-forms"></iframe></div></div>' +
          '</div>' +
        '</div>' +
        '<div class="studio-console open" id="st-console"></div>' +
        '<div class="studio-ask">' + U.icon('i-wand', 16) +
          '<input id="st-ask-input" type="text" placeholder="' + U.esc(U.t('studio.askPlaceholder')) + '" aria-label="' + U.esc(U.t('studio.askLabel')) + '"/>' +
          '<button class="st-btn coral" type="button" data-st="apply">' + U.esc(U.t('studio.apply')) + '</button>' +
        '</div>' +
      '</div>';
    renderFiles();
    loadActiveFile();
    refreshPreview();
    renderConsole();
    bindEditor();
  }

  function entryName() {
    if (!project || !project.files) return 'index.html';
    var e = project.files.filter(function (f) { return f.name.toLowerCase() === 'index.html'; })[0] || project.files[0];
    return e ? e.name : 'index.html';
  }

  function renderFiles() {
    var box = rootEl.querySelector('#st-files');
    if (!box || !project) return;
    box.innerHTML = project.files.map(function (f, i) {
      var ic = f.language === 'HTML' ? 'i-globe' : f.language === 'CSS' ? 'i-palette' : f.language === 'JavaScript' ? 'i-code' : 'i-doc';
      return '<button class="st-file ' + (i === activeFileIdx ? 'on' : '') + '" type="button" data-file="' + i + '">' +
        '<span class="st-file-ic">' + U.icon(ic, 15) + '</span><span>' + U.esc(f.name) + '</span>' +
        '<span class="st-file-actions">' + U.icon('i-pen', 12) + '</span></button>';
    }).join('');
  }

  function loadActiveFile() {
    var f = curFile();
    if (!f) return;
    var fn = rootEl.querySelector('#st-fname'), lang = rootEl.querySelector('#st-lang');
    if (fn) fn.textContent = f.name;
    if (lang) lang.textContent = f.language;
    var ta = rootEl.querySelector('#st-input'), pre = rootEl.querySelector('#st-highlight'), gutter = rootEl.querySelector('#st-gutter');
    if (ta) ta.value = f.content;
    updateHighlight();
  }

  function updateHighlight() {
    var f = curFile();
    var ta = rootEl.querySelector('#st-input'), pre = rootEl.querySelector('#st-highlight'), gutter = rootEl.querySelector('#st-gutter');
    if (!f || !ta || !pre) return;
    pre.innerHTML = hl(ta.value, f.language) + '\n';
    var lines = ta.value.split('\n').length;
    var g = '';
    for (var i = 1; i <= lines; i++) g += i + '\n';
    if (gutter) gutter.textContent = g;
  }

  function bindEditor() {
    var ta = rootEl.querySelector('#st-input');
    if (!ta) return;
    ta.addEventListener('input', function () {
      var f = curFile();
      if (!f) return;
      f.content = ta.value;
      f.updatedAt = new Date().toISOString();
      updateHighlight();
      var saved = rootEl.querySelector('#st-saved');
      if (saved) { saved.textContent = U.t('studio.saving'); }
      persist();
      clearTimeout(saveTimer);
      saveTimer = setTimeout(function () {
        var s = rootEl.querySelector('#st-saved'); if (s) s.textContent = U.t('studio.saved');
      }, 400);
      schedulePreview();
    });
    ta.addEventListener('scroll', function () { /* full-size textarea scrolls with the container */ });
  }

  function close() {
    var wasInline = !!(rootEl && rootEl.id === 'cos-coding-mount');
    if (rootEl) rootEl.innerHTML = '';
    project = null;
    window.removeEventListener('keydown', onKey);
    document.body.classList.remove('studio-open');
    if (wasInline && Solar.Views.coding && Solar.Views.coding.afterClose) Solar.Views.coding.afterClose();
  }

  function onKey(e) {
    if (e.key === 'Escape' && project) { e.stopPropagation(); close(); }
  }

  function doAction(a) {
    if (!project) return;
    if (a === 'close') { close(); return; }
    if (a === 'auto') { autoRefresh = !autoRefresh; renderShell(); return; }
    if (a === 'refresh') { refreshPreview(); renderConsole(); return; }
    if (a === 'copy') { var f = curFile(); if (f) U.copyText(f.content, rootEl && rootEl.querySelector('[data-st="copy"]')); return; }
    if (a === 'open-tab') {
      var blob = new Blob([previewHtml()], { type: 'text/html' });
      window.open(URL.createObjectURL(blob), '_blank', 'noopener');
      return;
    }
    if (a === 'export') {
      var zip = U.zipStore(project.files.map(function (f) { return { name: f.name, content: f.content }; }));
      U.download(U.safeFile(project.title) + '.zip', zip, 'application/zip');
      return;
    }
    if (a === 'console') { consoleOpen = !consoleOpen; renderConsole(); return; }
    if (a === 'clear-console') { var con = rootEl.querySelector('#st-console'); if (con) con.innerHTML = ''; return; }
    if (a === 'save') {
      project.updatedAt = new Date().toISOString();
      var i = S.state.projects.findIndex(function (p) { return p.id === project.id; });
      if (i >= 0) S.state.projects[i] = project;
      S.save();
      var saved = rootEl.querySelector('#st-saved'); if (saved) saved.textContent = 'Saved';
      refreshPreview(); renderConsole();
      return;
    }
    if (a === 'new-file') {
      Solar.UI.prompt(U.t('studio.newFileName'), 'page2.html', U.t('ui.create'), function (name) {
        var nm = name.replace(/[<>:"|?*\\]+/g, '-').replace(/^\/+/, '');
        if (project.files.some(function (f) { return f.name === nm; })) { U.notice(U.t('studio.fileExists'), 'warn'); return; }
        project.files.push({ name: nm, content: '', language: Solar.Coding.languageOf(nm), updatedAt: new Date().toISOString() });
        activeFileIdx = project.files.length - 1;
        persist();
        renderShell();
      });
      return;
    }
    if (a === 'apply') { applyAsk(); return; }
  }

  async function applyAsk() {
    var inp = rootEl.querySelector('#st-ask-input');
    var q = inp ? inp.value.trim() : '';
    if (!q) return;
    var btn = rootEl.querySelector('[data-st="apply"]');
    if (btn) { btn.textContent = U.t('studio.working'); btn.disabled = true; }
    try {
      var existing = project.files.map(function (f) { return '<<<FILE:' + f.name + '>>>\n' + f.content + '\n<<<END>>>'; }).join('\n');
      var res = await Solar.AI.chat([{ role: 'user', content: Solar.Coding.buildCodingPrompt(q, existing) }], {
        coding: true, maxTokens: 8192, temperature: 0.25, timeoutMs: 90000, totalBudgetMs: 110000, streamDelayMs: 0
      });
      if (!res.ok) { U.notice(U.t('studio.routesOff'), 'error'); return; }
      var parsed = Solar.Coding.parse(res.text || '', q);
      if (!parsed.files.length) { U.notice(U.t('studio.cannotApply'), 'error'); return; }
      parsed.files.forEach(function (nf) {
        var ex = project.files.filter(function (f) { return f.name.toLowerCase() === nf.name.toLowerCase(); })[0];
        if (ex) { ex.content = nf.content; ex.updatedAt = new Date().toISOString(); }
        else project.files.push(nf);
      });
      project.updatedAt = new Date().toISOString();
      var idx = S.state.projects.findIndex(function (p) { return p.id === project.id; });
      if (idx >= 0) S.state.projects[idx] = project;
      S.save();
      if (inp) inp.value = '';
      renderShell();
    } finally {
      if (btn) { btn.textContent = U.t('studio.apply'); btn.disabled = false; }
    }
  }

  var boundRoot = null;
  function initRoot(container) {
    rootEl = container || document.getElementById('studio-root');
    if (!rootEl) return;
    if (boundRoot === rootEl) return;
    boundRoot = rootEl;
    rootEl.addEventListener('click', function (e) {
      if (!project) return;
      var b = e.target.closest('[data-st]');
      if (b) {
        var a = b.dataset.st;
        if (a === 'clear-console') { var con = rootEl.querySelector('#st-console'); if (con) con.innerHTML = ''; return; }
        doAction(a); return;
      }
      var v = e.target.closest('[data-st-view]');
      if (v) { stView = v.dataset.stView; renderShell(); return; }
      var d = e.target.closest('[data-device]');
      if (d) {
        device = d.dataset.device;
        U.$$('.st-devices button', rootEl).forEach(function (x) { x.classList.toggle('on', x.dataset.device === device); });
        refreshPreview();
        return;
      }
      var f = e.target.closest('[data-file]');
      if (f) { activeFileIdx = +f.dataset.file; renderFiles(); loadActiveFile(); return; }
    });
    rootEl.addEventListener('keydown', function (e) {
      if (e.key === 'Enter' && e.target && e.target.id === 'st-ask-input') { e.preventDefault(); applyAsk(); }
    });
  }

  function loadProject(projectId, container) {
    initRoot(container);
    if (!rootEl) return false;
    var p = (S.state.projects || []).filter(function (x) { return x.id === projectId; })[0];
    if (!p) p = S.state.projects && S.state.projects[0];
    if (!p) return false;
    project = JSON.parse(JSON.stringify(p));
    activeFileIdx = Math.max(0, project.files.findIndex(function (f) { return f.name.toLowerCase() === 'index.html'; }));
    if (activeFileIdx < 0) activeFileIdx = 0;
    stView = 'split'; device = 'desktop'; consoleOpen = true;
    renderShell();
    return true;
  }

  var St = {
    // ChromeOS inline mount: render the Coding Studio inside #view-coding's mount node
    mount: function (container, projectId) {
      var ok = loadProject(projectId, container);
      if (ok) document.body.classList.add('studio-open');
      return ok;
    },
    unmount: function () {
      if (rootEl) rootEl.innerHTML = '';
      project = null;
      window.removeEventListener('keydown', onKey);
      document.body.classList.remove('studio-open');
    },
    currentProjectId: function () { return project ? project.id : null; },
    open: function (projectId) {
      if (Solar.Views.coding && Solar.Views.coding.open) { Solar.Views.coding.open(projectId); return; }
      if (Solar.U.isMobile()) return;
      if (!loadProject(projectId, document.getElementById('studio-root'))) { U.notice(U.t('studio.noProject'), 'warn'); return; }
      window.addEventListener('keydown', onKey);
      document.body.classList.add('studio-open');
    },
    close: close,
    isOpen: function () { return !!project; }
  };

  Solar.Views.studio = St;
})();
