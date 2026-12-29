// Solar ChromeOS 1.0.0 — Coding view: inline Solar Coding Studio (split code editor + live sandboxed
// iframe preview) with a project picker and one-prompt project creation.
window.Solar = window.Solar || {}; Solar.Views = Solar.Views || {};

(function () {
  var U = Solar.U, S = Solar.Store;
  var C = {};
  var rootEl = null;
  var mountEl = null;
  var selectEl = null;
  var headEl = null;
  var selectedId = null;
  var busy = false;
  var built = false;

  function T(k, v) { return U.t(k, v); }

  var STARTER_HTML = [
    '<!DOCTYPE html>',
    '<html lang="en">',
    '<head>',
    '  <meta charset="utf-8" />',
    '  <meta name="viewport" content="width=device-width, initial-scale=1" />',
    '  <title>New Solar Project</title>',
    '  <style>',
    '    :root { color-scheme: light dark; }',
    '    body { margin: 0; min-height: 100vh; display: grid; place-items: center; font-family: system-ui, sans-serif; background: #EFF2F7; color: #1A1D24; }',
    '    .card { background: #fff; border-radius: 28px; padding: 32px 36px; box-shadow: 0 10px 30px rgba(26,29,36,.08); text-align: center; }',
    '    h1 { margin: 0 0 8px; font-size: 24px; }',
    '    p { margin: 0; color: #4E5666; }',
    '    button { margin-top: 18px; height: 44px; padding: 0 22px; border: none; border-radius: 999px; background: #FF6D4D; color: #fff; font-weight: 700; cursor: pointer; }',
    '  </style>',
    '</head>',
    '<body>',
    '  <main class="card">',
    '    <h1>Hello from Solar Coding Studio</h1>',
    '    <p>Edit index.html on the left — the preview updates live.</p>',
    '    <button id="btn">Tap me</button>',
    '    <p id="out" style="margin-top:12px"></p>',
    '  </main>',
    '  <script>',
    '    let n = 0;',
    '    document.getElementById("btn").addEventListener("click", () => { document.getElementById("out").textContent = "Tapped " + (++n) + " time" + (n === 1 ? "" : "s"); });',
    '  <\/script>',
    '</body>',
    '</html>'
  ].join('\n');

  function projects() { return S.state.projects || []; }

  function emptyHtml() {
    return '<div class="cos-coding-empty">' +
      '<div class="ce-char"><img src="' + Solar.pose('think') + '" alt="Solar"/></div>' +
      '<h2>' + U.esc(T('coding.emptyTitle')) + '</h2>' +
      '<p>' + U.esc(T('coding.emptySub')) + '</p>' +
      '<div class="cos-coding-new">' +
        '<input id="cos-coding-prompt" type="text" placeholder="' + U.esc(T('coding.newPlaceholder')) + '" aria-label="' + U.esc(T('coding.newPlaceholder')) + '" autocomplete="off"/>' +
        '<button class="cos-coding-start" type="button" data-coding="start">' + U.esc(T('coding.start')) + '</button>' +
      '</div>' +
      '<button class="btn ghost" type="button" data-coding="blank">+ Blank index.html</button>' +
    '</div>';
  }

  function busyHtml() {
    return '<div class="cos-coding-empty">' +
      '<div class="ce-char"><img src="' + Solar.pose('think') + '" alt="Solar"/></div>' +
      '<h2>' + U.esc(T('coding.working')) + '</h2>' +
      '<p>' + U.esc(T('coding.sub')) + '</p>' +
      '<div style="width:min(420px,100%);margin-top:14px"><div class="gl-skeleton" style="height:14px"></div><div class="gl-skeleton" style="height:14px;width:78%"></div><div class="gl-skeleton" style="height:14px;width:54%"></div></div>' +
    '</div>';
  }

  function buildShell() {
    if (built || !rootEl) return;
    built = true;
    rootEl.innerHTML =
      '<div class="cos-coding-head" id="cos-coding-head">' +
        '<div class="cos-coding-title"><b>' + U.esc(T('coding.title')) + '</b><small>' + U.esc(T('coding.sub')) + '</small></div>' +
        '<select class="cos-coding-picker" id="cos-coding-proj" aria-label="' + U.esc(T('coding.pickProject')) + '" title="' + U.esc(T('coding.pickProject')) + '"></select>' +
        '<button class="btn coral" type="button" id="cos-coding-new">' + U.icon('i-plus', 15) + ' ' + U.esc(T('coding.newProject')) + '</button>' +
      '</div>' +
      '<div id="cos-coding-mount"></div>';
    headEl = rootEl.querySelector('#cos-coding-head');
    mountEl = rootEl.querySelector('#cos-coding-mount');
    selectEl = rootEl.querySelector('#cos-coding-proj');

    rootEl.addEventListener('click', function (e) {
      var b = e.target.closest('[data-coding]');
      if (b) {
        if (b.dataset.coding === 'start') { startFromInput(); return; }
        if (b.dataset.coding === 'blank') { createBlank(); return; }
      }
      if (e.target.closest('#cos-coding-new')) { promptNew(); return; }
    });
    rootEl.addEventListener('keydown', function (e) {
      if (e.key === 'Enter' && e.target && e.target.id === 'cos-coding-prompt') { e.preventDefault(); startFromInput(); }
    });
    selectEl.addEventListener('change', function () {
      selectedId = selectEl.value;
      paint(true);
    });
  }

  function paint(forceMount) {
    if (!built) buildShell();
    if (!rootEl || !mountEl) return;
    var list = projects();
    if (!list.length) {
      headEl.style.display = 'none';
      if (Solar.Views.studio && Solar.Views.studio.isOpen()) Solar.Views.studio.unmount();
      mountEl.innerHTML = busy ? busyHtml() : emptyHtml();
      return;
    }
    headEl.style.display = 'flex';
    if (!selectedId || !list.some(function (p) { return p.id === selectedId; })) {
      selectedId = list[0].id;
    }
    selectEl.innerHTML = list.map(function (p) {
      return '<option value="' + U.esc(p.id) + '"' + (p.id === selectedId ? ' selected' : '') + '>' + U.esc(p.title || T('coding.starterTitle')) + '</option>';
    }).join('');
    if (busy) { mountEl.innerHTML = busyHtml(); return; }
    var cur = Solar.Views.studio.currentProjectId ? Solar.Views.studio.currentProjectId() : null;
    if (forceMount || cur !== selectedId) {
      var ok = Solar.Views.studio.mount(mountEl, selectedId);
      if (!ok) mountEl.innerHTML = emptyHtml();
    }
  }

  function startFromInput() {
    var inp = rootEl.querySelector('#cos-coding-prompt');
    var q = inp ? inp.value.trim() : '';
    if (!q) { U.notice(T('coding.needsPrompt'), 'warn'); return; }
    createFromPrompt(q);
  }

  function promptNew() {
    Solar.UI.prompt(T('coding.newProject'), '', T('coding.start'), function (v) { createFromPrompt(v); });
  }

  function saveProject(p) {
    S.state.projects.unshift(p);
    S.state.projects = S.state.projects.slice(0, 40);
    S.save();
  }

  function createBlank() {
    var p = {
      id: 'p' + U.uid(9), title: T('coding.starterTitle'), summary: '', prompt: '',
      files: [{ name: 'index.html', content: STARTER_HTML, language: 'HTML', updatedAt: new Date().toISOString() }],
      createdAt: new Date().toISOString(), updatedAt: new Date().toISOString()
    };
    saveProject(p);
    selectedId = p.id;
    paint(true);
  }

  async function createFromPrompt(q) {
    if (busy) return;
    busy = true;
    var prevSelected = selectedId;
    selectedId = null;
    paint(true);
    try {
      var codingPrompt = Solar.Coding.buildCodingPrompt(q);
      var res = await Solar.AI.chat([{ role: 'user', content: codingPrompt }], {
        coding: true, maxTokens: 8192, temperature: 0.25, timeoutMs: 90000, totalBudgetMs: 110000, streamDelayMs: 0
      });
      var raw = res.ok ? (res.text || '') : '';
      if (res.ok && Solar.Coding.needsContinuation(raw)) {
        var cont = await Solar.AI.chat([
          { role: 'user', content: codingPrompt },
          { role: 'assistant', content: raw },
          { role: 'user', content: 'Continue the project from exactly where you stopped. Output only the remaining text and files — keep the exact <<<FILE:name>>> … <<<END>>> format, never repeat a finished file, and end the last file with <<<END>>>.' }
        ], { coding: true, maxTokens: 8192, temperature: 0.25, timeoutMs: 90000, totalBudgetMs: 110000, streamDelayMs: 0 });
        if (cont.ok && cont.text) raw = Solar.Coding.joinContinuation(raw, cont.text);
      }
      if (!res.ok) { busy = false; selectedId = prevSelected; U.notice(res.offline ? T('chat.allRoutesOff') : T('coding.offline'), 'error'); paint(true); return; }
      var parsed = Solar.Coding.parse(raw, q);
      if (!parsed.files.length) { busy = false; selectedId = prevSelected; U.notice(T('coding.failed'), 'error'); paint(true); return; }
      var p = {
        id: 'p' + U.uid(9), title: parsed.title || T('coding.starterTitle'), summary: parsed.summary || '', prompt: q,
        files: parsed.files, createdAt: new Date().toISOString(), updatedAt: new Date().toISOString()
      };
      saveProject(p);
      busy = false;
      selectedId = p.id;
      paint(true);
    } catch (e) {
      busy = false; selectedId = prevSelected;
      U.notice(T('coding.offline'), 'error');
      paint(true);
    }
  }

  C.init = function (root) {
    rootEl = root;
    buildShell();
  };

  C.render = function () {
    if (!rootEl) return;
    buildShell();
    // When the Coding view opens fresh, mount the most recent project
    if (!selectedId && projects().length) selectedId = projects()[0].id;
    paint(false);
  };

  C.open = function (projectId) {
    if (projectId && projects().some(function (p) { return p.id === projectId; })) selectedId = projectId;
    if (Solar.App && Solar.App.setView) Solar.App.setView('coding');
  };

  C.afterClose = function () {
    selectedId = null;
    if (mountEl) mountEl.innerHTML = emptyHtml();
    if (headEl && !projects().length) headEl.style.display = 'none';
  };

  Solar.Views.coding = C;
})();
