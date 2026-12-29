// Solar ChromeOS 1.0.0 — Tasks: desktop = add bar + completion donut + breakdown bar (Windows 6.1.0);
// mobile (< 900 px) = exact Solar for Android 3.4.7 Tasks screen (TasksScreen.kt: header + live
// counter pill, add bar with 44 dp coral + circle, priority / due pills, All · Active · Done
// filters, Clear completed, 20 dp task cards with check circle, priority dot, Ask Solar, delete).
window.Solar = window.Solar || {}; Solar.Views = Solar.Views || {};

(function () {
  var U = Solar.U, S = Solar.Store;
  var V = {};
  var rootEl = null;
  var filter = 'all';
  var draft = { title: '', priority: 'Medium', due: '' };
  // Android mobile state
  var mFilter = 'all';
  var mDraft = { title: '', priority: 'Normal', dueKind: 'none' };

  function isMobile() { return U.isMobile(); }
  function syncGlance() { if (Solar.ChromeOS && Solar.ChromeOS.refreshGlance) Solar.ChromeOS.refreshGlance(); }

  function todayIso() { var d = new Date(); return d.getFullYear() + '-' + U.pad2(d.getMonth() + 1) + '-' + U.pad2(d.getDate()); }
  function isoOffset(days) { var d = new Date(); d.setDate(d.getDate() + days); return d.getFullYear() + '-' + U.pad2(d.getMonth() + 1) + '-' + U.pad2(d.getDate()); }

  function parseDue(s) {
    if (!s) return null;
    var m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(s.trim());
    if (!m) return null;
    var d = new Date(+m[1], +m[2] - 1, +m[3]);
    if (isNaN(d.getTime())) return null;
    return d;
  }

  // ---- Android priority helpers (web stores Low | Medium | High; Android shows Low | Normal | High) ----
  function normPriority(p) {
    var s = String(p || '').toLowerCase();
    if (s === 'high') return 'High';
    if (s === 'low') return 'Low';
    return 'Normal';
  }
  function storePriority(p) { return p === 'Normal' ? 'Medium' : p; }
  function priorityRank(p) { var n = normPriority(p); return n === 'High' ? 2 : n === 'Low' ? 0 : 1; }
  function priorityDotClass(p) { var n = normPriority(p); return n === 'High' ? 'high' : n === 'Low' ? 'low' : 'normal'; }

  function dueLabel(t, today) {
    if (!t.due) return '';
    if (t.due === today) return U.t('tasks.today');
    if (t.due === isoOffset(1)) return U.t('tasks.tomorrow');
    var d = parseDue(t.due);
    if (!d) return '';
    if (t.due < today) return U.t('tasks.overdue');
    try {
      var loc = (Solar.I18n && Solar.I18n.lang) || 'en';
      if (loc !== 'en') return new Intl.DateTimeFormat(loc, { month: 'short', day: 'numeric' }).format(d);
    } catch (e) {}
    var mo = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'][d.getMonth()];
    return mo + ' ' + d.getDate();
  }
  function prioText(p) {
    var n = normPriority(p);
    return U.t(n === 'High' ? 'tasks.high' : n === 'Low' ? 'tasks.low' : (U.isMobile() ? 'tasks.normal' : 'tasks.medium'));
  }
  function prioTextMobile(p) { var n = normPriority(p); return U.t(n === 'High' ? 'tasks.high' : n === 'Low' ? 'tasks.low' : 'tasks.normal'); }

  function counts() {
    var tasks = S.state.tasks || [];
    var done = tasks.filter(function (t) { return t.done; }).length;
    var high = tasks.filter(function (t) { return !t.done && t.priority === 'High'; }).length;
    var med = tasks.filter(function (t) { return !t.done && t.priority === 'Medium'; }).length;
    var low = tasks.filter(function (t) { return !t.done && t.priority === 'Low'; }).length;
    return { total: tasks.length, done: done, active: tasks.length - done, high: high, med: med, low: low };
  }

  function donutSvg(pct) {
    var r = 26, c = 2 * Math.PI * r;
    var dash = c * pct;
    return '<svg viewBox="0 0 66 66" aria-hidden="true">' +
      '<circle cx="33" cy="33" r="' + r + '" fill="none" stroke="var(--fill2)" stroke-width="6"/>' +
      (pct > 0 ? '<circle cx="33" cy="33" r="' + r + '" fill="none" stroke="var(--coral)" stroke-width="6" stroke-linecap="round" stroke-dasharray="' + dash.toFixed(1) + ' ' + c.toFixed(1) + '"/>' : '') +
    '</svg>';
  }

  function visibleTasks() {
    var tasks = (S.state.tasks || []).slice();
    return tasks.filter(function (t) {
      if (filter === 'active') return !t.done;
      if (filter === 'done') return t.done;
      if (filter === 'high') return !t.done && t.priority === 'High';
      return true;
    });
  }

  // =========================================================================================== DESKTOP
  function renderDesktop() {
    var tasks = S.state.tasks || [];
    var c = counts();
    var pct = c.total ? c.done / c.total : 0;
    var list = visibleTasks();
    var today = todayIso();

    var html = '<div class="page">' +
      '<div class="page-head">' +
        '<div><h1 class="page-title">' + U.esc(U.t('tasks.title')) + '</h1><div class="page-sub">' + U.esc(U.t('tasks.pageSub')) + '</div></div>' +
        '<div class="head-actions"><button class="btn sm" type="button" data-act="ask-solar">' + U.icon('i-wand', 14) + ' ' + U.esc(U.t('tasks.askSolar')) + '</button></div>' +
      '</div>' +
      '<div class="task-add">' +
        '<input class="title" id="task-title" type="text" placeholder="' + U.esc(U.t('tasks.addPlaceholder')) + '" value="' + U.esc(draft.title) + '" aria-label="' + U.esc(U.t('tasks.taskTitle')) + '" />' +
        '<select class="prio" id="task-prio" aria-label="' + U.esc(U.t('tasks.priority')) + '">' +
          ['Low', 'Medium', 'High'].map(function (p) { return '<option value="' + p + '"' + (draft.priority === p ? ' selected' : '') + '>' + U.esc(U.t(p === 'Low' ? 'tasks.low' : p === 'High' ? 'tasks.high' : 'tasks.medium')) + '</option>'; }).join('') +
        '</select>' +
        '<input class="due" id="task-due" type="text" placeholder="' + U.esc(U.t('tasks.duePlaceholder')) + '" value="' + U.esc(draft.due) + '" aria-label="' + U.esc(U.t('tasks.dueDate')) + '" />' +
        '<button class="btn coral" type="button" data-act="add-task">' + U.icon('i-plus', 15) + ' ' + U.esc(U.t('tasks.add')) + '</button>' +
      '</div>' +
      '<div class="card task-hero-card">' +
        '<div class="task-hero">' +
          '<div class="donut-wrap">' + donutSvg(pct) + '<div class="donut-pct">' + Math.round(pct * 100) + '%</div></div>' +
          '<div class="task-hero-main">' +
            '<div class="task-hero-title">' + U.esc(U.t('tasks.doneOf', { d: c.done, t: c.total })) + '</div>' +
            '<div class="breakdown-bar">' +
              '<i class="seg-done" style="width:' + (c.total ? c.done / c.total * 100 : 0) + '%"></i>' +
              '<i class="seg-high" style="width:' + (c.total ? c.high / c.total * 100 : 0) + '%"></i>' +
              '<i class="seg-med" style="width:' + (c.total ? c.med / c.total * 100 : 0) + '%"></i>' +
              '<i class="seg-low" style="width:' + (c.total ? c.low / c.total * 100 : 0) + '%"></i>' +
            '</div>' +
            '<div class="filter-pills">' +
              '<button class="fpill ' + (filter === 'all' ? 'on' : '') + '" data-filter="all"><i style="background:var(--coral)"></i>' + U.esc(U.t('tasks.allN', { n: c.total })) + '</button>' +
              '<button class="fpill ' + (filter === 'active' ? 'on' : '') + '" data-filter="active"><i style="background:#3D9BFF"></i>' + U.esc(U.t('tasks.activeN', { n: c.active })) + '</button>' +
              '<button class="fpill ' + (filter === 'done' ? 'on' : '') + '" data-filter="done"><i style="background:var(--coral)"></i>' + U.esc(U.t('tasks.doneN', { n: c.done })) + '</button>' +
              '<button class="fpill ' + (filter === 'high' ? 'on' : '') + '" data-filter="high"><i style="background:var(--amber)"></i>' + U.esc(U.t('tasks.highN', { n: c.high })) + '</button>' +
              '<button class="clear-done" type="button" data-act="clear-done">' + U.icon('i-trash', 13) + ' ' + U.esc(U.t('tasks.clearCompleted')) + '</button>' +
            '</div>' +
          '</div>' +
        '</div>' +
      '</div>' +
      '<div class="task-list">' + (list.length ? list.map(function (t) {
        var due = parseDue(t.due);
        var overdue = due && !t.done && t.due < today;
        var meta = t.done ? '<span>' + U.esc(U.t('tasks.doneWord')) + ' · ' + (due ? U.shortDate(due) : U.shortDate(t.createdAt)) + '</span>'
          : (due ? '<span class="' + (overdue ? 'overdue' : '') + '">' + U.shortDate(due) + (overdue ? ' · ' + U.esc(U.t('tasks.overdueLower')) : '') + '</span>' : '<span>' + U.esc(U.t('tasks.noDue')) + '</span>');
        return '<div class="task-row ' + (t.done ? 'done' : '') + '" data-task="' + U.esc(t.id) + '">' +
          '<button class="task-check" type="button" data-act="toggle" data-tid="' + U.esc(t.id) + '" aria-label="' + U.esc(U.t('tasks.toggleTask')) + '">' + U.icon('i-check', 13, '', 2.4) + '</button>' +
          '<div class="task-body"><div class="task-title">' + U.esc(t.title) + '</div><div class="task-meta">' + meta + '</div></div>' +
          '<span class="task-chip ' + t.priority.toLowerCase() + '">' + U.esc(prioText(t.priority)) + '</span>' +
          (due ? '<span class="task-date">' + U.icon('i-calendar', 13) + ' ' + U.shortDate(due) + '</span>' : '') +
          '<button class="task-del" type="button" data-act="del" data-tid="' + U.esc(t.id) + '" aria-label="' + U.esc(U.t('tasks.deleteTask')) + '">' + U.icon('i-trash', 15) + '</button>' +
        '</div>';
      }).join('') : '<div class="task-empty">' + U.esc(U.t(tasks.length ? 'tasks.noTasksView' : 'tasks.noTasksYet')) + '</div>') + '</div>' +
    '</div>';

    rootEl.innerHTML = html;

    var ti = rootEl.querySelector('#task-title');
    var pi = rootEl.querySelector('#task-prio');
    var di = rootEl.querySelector('#task-due');
    if (ti) {
      ti.addEventListener('input', function () { draft.title = ti.value; });
      ti.addEventListener('keydown', function (e) { if (e.key === 'Enter') addTask(); });
      if (V._focusTitle) { V._focusTitle = false; ti.focus(); }
    }
    if (pi) pi.addEventListener('change', function () { draft.priority = pi.value; });
    if (di) di.addEventListener('input', function () { draft.due = di.value; });
  }

  function addTask() {
    var ti = rootEl.querySelector('#task-title');
    var title = (ti ? ti.value : draft.title || '').trim();
    if (!title) { if (ti) ti.focus(); return; }
    var dueRaw = (rootEl.querySelector('#task-due') || {}).value || '';
    var due = parseDue(dueRaw) ? dueRaw.trim() : '';
    var prio = (rootEl.querySelector('#task-prio') || {}).value || 'Medium';
    S.addTask(title, prio, due);
    draft = { title: '', priority: 'Medium', due: '' };
    renderDesktop();
    syncGlance();
    var ni = rootEl.querySelector('#task-title'); if (ni) ni.focus();
  }

  // =========================================================================================== MOBILE (Android 3.4.7)
  function androidSort(tasks) {
    var active = tasks.filter(function (t) { return !t.done; }).sort(function (a, b) {
      var pr = priorityRank(b.priority) - priorityRank(a.priority);
      if (pr) return pr;
      var ad = a.due || '9999-99-99', bd = b.due || '9999-99-99';
      if (ad !== bd) return ad < bd ? -1 : 1;
      return new Date(b.createdAt) - new Date(a.createdAt);
    });
    var done = tasks.filter(function (t) { return t.done; }).sort(function (a, b) {
      var da = new Date(a.doneAt || a.createdAt), db = new Date(b.doneAt || b.createdAt);
      return (db - da) || (new Date(b.createdAt) - new Date(a.createdAt));
    });
    return active.concat(done);
  }

  function androidShown() {
    var list = androidSort(S.state.tasks || []);
    if (mFilter === 'active') return list.filter(function (t) { return !t.done; });
    if (mFilter === 'done') return list.filter(function (t) { return t.done; });
    return list;
  }

  function taskCardHtml(t, today) {
    var p = normPriority(t.priority);
    var dLabel = dueLabel(t, today);
    var overdue = !t.done && t.due && t.due < today;
    return '<div class="t-card ' + (t.done ? 'done' : '') + '" data-mtask="' + U.esc(t.id) + '">' +
      '<button class="t-check-wrap" type="button" data-mtoggle="' + U.esc(t.id) + '" aria-label="' + U.esc(U.t(t.done ? 'tasks.markActive' : 'tasks.markDone')) + '">' +
        '<span class="t-check">' + U.icon('k-check_linear', 12) + '</span></button>' +
      '<div class="t-body">' +
        '<div class="t-title">' + U.esc(t.title) + '</div>' +
        '<div class="t-meta"><span class="dot ' + priorityDotClass(p) + '"></span><span>' + U.esc(U.t(p === 'High' ? 'tasks.high' : p === 'Low' ? 'tasks.low' : 'tasks.normal')) + '</span>' +
          (dLabel ? '<span style="margin-left:3px;' + (overdue ? 'color:var(--down);font-weight:600' : (dLabel === U.t('tasks.today') ? 'font-weight:600' : '')) + '">' + U.esc(dLabel) + '</span>' : '') +
        '</div>' +
      '</div>' +
      (!t.done ? '<button class="t-ask" type="button" data-mask="' + U.esc(t.id) + '">' + U.icon('k-chat_round_plus_linear', 13) + U.esc(U.t('tasks.askSolar')) + '</button>' : '') +
      '<button class="t-del" type="button" data-mdel="' + U.esc(t.id) + '" aria-label="' + U.esc(U.t('tasks.deleteTask')) + '">' + U.icon('k-trash_bin_minimalistic_linear', 16) + '</button>' +
    '</div>';
  }

  function renderMobile() {
    var tasks = S.state.tasks || [];
    var activeCount = tasks.filter(function (t) { return !t.done; }).length;
    var doneCount = tasks.filter(function (t) { return t.done; }).length;
    var shown = androidShown();
    var today = todayIso();
    var prioDot = mDraft.priority === 'High' ? 'high' : mDraft.priority === 'Low' ? 'low' : 'normal';
    var dueTxt = mDraft.dueKind === 'today' ? U.t('tasks.dueToday') : mDraft.dueKind === 'tomorrow' ? U.t('tasks.dueTomorrow') : U.t('tasks.noDue');
    var canAdd = !!String(mDraft.title || '').trim();

    var html = '<div class="m-page"><div class="m-scroll">' +
      '<header class="m-head tasks-head">' +
        '<div class="m-title-row">' +
          '<div class="m-title-col"><h1 class="m-title">' + U.esc(U.t('tasks.title')) + '</h1><div class="m-sub">' + U.esc(U.t('tasks.mSub')) + '</div></div>' +
          '<span class="t-counter" id="t-counter">' + U.esc(U.t('tasks.counter', { a: activeCount, d: doneCount })) + '</span>' +
        '</div>' +
        '<div class="tasks-add-wrap">' +
          '<div class="t-add-row">' +
            '<div class="t-input-wrap"><input class="t-input" id="task-title" type="text" placeholder="' + U.esc(U.t('tasks.addPlaceholderM')) + '" value="' + U.esc(mDraft.title) + '" aria-label="' + U.esc(U.t('tasks.addTaskLabel')) + '" maxlength="200" autocomplete="off"/></div>' +
            '<button class="t-add-btn' + (canAdd ? ' can' : '') + '" id="t-add-btn" type="button" data-mact="add" aria-label="' + U.esc(U.t('tasks.addTask')) + '">' + U.icon('k-add_linear', 21) + '</button>' +
          '</div>' +
          '<div class="t-pills">' +
            '<button class="t-pill" type="button" data-mact="prio" aria-label="' + U.esc(U.t('tasks.changePriority')) + '"><span class="dot ' + prioDot + '"></span><span>' + U.esc(U.t('tasks.prioLabel', { p: prioTextMobile(mDraft.priority) })) + '</span></button>' +
            '<button class="t-pill" type="button" data-mact="due" aria-label="' + U.esc(U.t('tasks.changeDue')) + '">' + U.icon('k-calendar_linear', 13) + '<span>' + U.esc(dueTxt) + '</span></button>' +
          '</div>' +
        '</div>' +
        '<div class="t-filter-row">' +
          '<div class="t-fpills">' +
            ['all', 'active', 'done'].map(function (f) {
              var lbl = U.t(f === 'all' ? 'tasks.all' : f === 'active' ? 'tasks.active' : 'tasks.doneWord');
              return '<button class="t-fpill ' + (mFilter === f ? 'on' : '') + '" type="button" data-mfilter="' + f + '">' + U.esc(lbl) + '</button>';
            }).join('') +
          '</div>' +
          (doneCount > 0 ? '<button class="t-clear" type="button" data-mact="clear">' + U.esc(U.t('tasks.clearCompleted')) + '</button>' : '') +
        '</div>' +
      '</header>' +
      '<div class="m-body tasks-body" id="tasks-body">';

    if (!shown.length) {
      var t1 = U.t(!tasks.length ? 'tasks.emptyYet' : (activeCount === 0 ? 'tasks.emptyAllDone' : (mFilter === 'done' ? 'tasks.emptyNothingDone' : 'tasks.emptyNoActive')));
      var t2 = U.t(!tasks.length ? 'tasks.emptyHint1' : 'tasks.emptyHint2');
      html += '<div class="t-empty2"><img src="' + Solar.pose('sleep') + '" alt="' + U.esc(U.t('tasks.solarResting')) + '"/><div class="t1">' + U.esc(t1) + '</div><div class="t2">' + U.esc(t2) + '</div></div>';
    } else {
      shown.forEach(function (t) { html += taskCardHtml(t, today); });
    }
    html += '</div></div></div></div>';
    rootEl.innerHTML = html;

    var inp = rootEl.querySelector('#task-title');
    if (inp) {
      inp.addEventListener('input', function () {
        mDraft.title = inp.value;
        var btn = rootEl.querySelector('#t-add-btn');
        if (btn) btn.classList.toggle('can', !!inp.value.trim());
      });
      inp.addEventListener('keydown', function (e) { if (e.key === 'Enter') { e.preventDefault(); addTaskMobile(); } });
    }
  }

  function addTaskMobile() {
    var inp = rootEl.querySelector('#task-title');
    var title = (inp ? inp.value : mDraft.title || '').trim();
    if (!title) { if (inp) inp.focus(); return; }
    var due = mDraft.dueKind === 'today' ? isoOffset(0) : mDraft.dueKind === 'tomorrow' ? isoOffset(1) : '';
    S.addTask(title.slice(0, 200), storePriority(mDraft.priority), due);
    mDraft = { title: '', priority: 'Normal', dueKind: 'none' };
    renderMobile();
    var ni = rootEl.querySelector('#task-title');
    if (ni) ni.focus();
  }

  function render() {
    if (!rootEl) return;
    if (isMobile()) renderMobile(); else renderDesktop();
  }

  // =========================================================================================== EVENTS
  V.init = function (root) {
    rootEl = root;
    root.addEventListener('click', function (e) {
      if (isMobile()) {
        var actM = e.target.closest('[data-mact]');
        if (actM) {
          var a = actM.dataset.mact;
          if (a === 'add') { addTaskMobile(); return; }
          if (a === 'prio') { mDraft.priority = mDraft.priority === 'Normal' ? 'High' : mDraft.priority === 'High' ? 'Low' : 'Normal'; renderMobile(); return; }
          if (a === 'due') { mDraft.dueKind = mDraft.dueKind === 'none' ? 'today' : mDraft.dueKind === 'today' ? 'tomorrow' : 'none'; renderMobile(); return; }
          if (a === 'clear') {
            S.state.tasks = (S.state.tasks || []).filter(function (t) { return !t.done; });
            S.save(); renderMobile(); syncGlance(); return;
          }
        }
        var fBtn = e.target.closest('[data-mfilter]');
        if (fBtn) { mFilter = fBtn.dataset.mfilter; renderMobile(); return; }
        var tgl = e.target.closest('[data-mtoggle]');
        if (tgl) {
          var t1 = (S.state.tasks || []).filter(function (x) { return x.id === tgl.dataset.mtoggle; })[0];
          if (t1) { t1.done = !t1.done; t1.doneAt = t1.done ? new Date().toISOString() : null; S.save(); renderMobile(); syncGlance(); }
          return;
        }
        var del = e.target.closest('[data-mdel]');
        if (del) {
          S.state.tasks = (S.state.tasks || []).filter(function (x) { return x.id !== del.dataset.mdel; });
          S.save(); renderMobile(); syncGlance(); return;
        }
        var ask = e.target.closest('[data-mask]');
        if (ask) {
          var t2 = (S.state.tasks || []).filter(function (x) { return x.id === ask.dataset.mask; })[0];
          if (t2) Solar.App.startChatWithPrompt(U.t('tasks.askPrompt', { title: t2.title.trim() }));
          return;
        }
        return;
      }
      var act = e.target.closest('[data-act]');
      if (act) {
        var a2 = act.dataset.act;
        if (a2 === 'add-task') { addTask(); return; }
        if (a2 === 'toggle') {
          var t = (S.state.tasks || []).filter(function (x) { return x.id === act.dataset.tid; })[0];
          if (t) { t.done = !t.done; t.doneAt = t.done ? new Date().toISOString() : null; S.save(); renderDesktop(); syncGlance(); }
          return;
        }
        if (a2 === 'del') {
          S.state.tasks = (S.state.tasks || []).filter(function (x) { return x.id !== act.dataset.tid; });
          S.save(); renderDesktop(); syncGlance(); return;
        }
        if (a2 === 'clear-done') {
          S.state.tasks = (S.state.tasks || []).filter(function (x) { return !x.done; });
          S.save(); renderDesktop(); syncGlance(); return;
        }
        if (a2 === 'ask-solar') {
          Solar.App.startChatWithPrompt(U.t('tasks.planPrompt'));
          return;
        }
      }
      var fp = e.target.closest('[data-filter]');
      if (fp) { filter = fp.dataset.filter; renderDesktop(); return; }
    });
  };

  V.render = function () { render(); };
  Solar.Views.tasks = V;
})();
