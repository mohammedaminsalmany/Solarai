// Solar ChromeOS 1.0.0 — popovers, sheets, confirms (Android 3.4.7 floating 34 px modal cards: slide-up + scrim fade in, reverse on close)
window.Solar = window.Solar || {};

(function () {
  var UI = {};
  var openPopover = null;

  function animMs() { return (Solar.App && Solar.App.reducedMotion && Solar.App.reducedMotion()) ? 0 : 170; }
  function dismiss(el, scrim) {
    if (!el) return;
    var ms = animMs();
    if (!ms) { el.remove(); if (scrim) scrim.remove(); return; }
    el.classList.add('closing');
    if (scrim) scrim.classList.add('closing');
    setTimeout(function () { el.remove(); if (scrim) scrim.remove(); }, ms);
  }
  UI.dismiss = dismiss;

  UI.closePopover = function () {
    if (openPopover) {
      var p = openPopover;
      openPopover = null;
      dismiss(p.el, p.scrim);
    }
  };

  UI.isPopoverOpen = function () { return !!openPopover; };

  // 6.7.0 — a closing popover lingers ~170 ms for its reverse slide-down; purge it before a new one
  // opens so document.querySelector('.popover') always resolves to the live popover.
  UI.purgeClosing = function () {
    Solar.U.$$('.popover.closing, .sheet-scrim.closing').forEach(function (el) { el.remove(); });
  };

  // A floating 34px-rounded card (desktop popup anchored to an element; mobile bottom sheet)
  UI.popover = function (anchor, html, opts) {
    opts = opts || {};
    UI.closePopover();
    UI.purgeClosing();
    var el = document.createElement('div');
    el.className = 'popover ' + (opts.className || '');
    el.setAttribute('role', 'menu');
    el.innerHTML = html;
    var scrim = null;
    if (document.body.dataset.layout !== 'desktop') {
      scrim = document.createElement('div');
      scrim.className = 'sheet-scrim';
      document.body.appendChild(scrim);
      el.classList.add('sheet');
    }
    document.body.appendChild(el);

    function place() {
      if (!anchor || el.classList.contains('sheet')) return;
      var r = (anchor && anchor.getBoundingClientRect) ? anchor.getBoundingClientRect() : (anchor || { left: 0, right: 0, top: 0, bottom: 0, width: 0 });
      var vw = window.innerWidth, vh = window.innerHeight;
      var w = el.offsetWidth, h = el.offsetHeight;
      var left = r.right - w;
      if (opts.align === 'left') left = r.left;
      if (opts.center) left = r.left + r.width / 2 - w / 2;
      left = Math.max(12, Math.min(vw - w - 12, left));
      var top = r.bottom + 8;
      if (top + h > vh - 12) top = Math.max(12, r.top - h - 8);
      el.style.left = left + 'px';
      el.style.top = top + 'px';
    }
    place();
    window.addEventListener('resize', place);
    function outside(e) {
      if (el.contains(e.target)) return;
      if (anchor && anchor.contains && anchor.contains(e.target)) return;
      close();
    }
    function onKey(e) { if (e.key === 'Escape') { e.stopPropagation(); close(); } }
    function close() {
      window.removeEventListener('pointerdown', outside, true);
      window.removeEventListener('resize', place);
      window.removeEventListener('keydown', onKey, true);
      if (openPopover && openPopover.el === el) openPopover = null;
      dismiss(el, scrim);
      if (opts.onClose) opts.onClose();
    }
    setTimeout(function () {
      window.addEventListener('pointerdown', outside, true);
      window.addEventListener('keydown', onKey, true);
    }, 0);
    if (scrim) scrim.addEventListener('click', close);
    openPopover = { el: el, close: close, scrim: scrim };
    return openPopover;
  };

  // Simple centred dialog (desktop) / floating sheet (mobile) for rename, confirm, etc.
  UI.dialog = function (opts) {
    UI.closePopover();
    UI.purgeClosing();
    var wrap = document.createElement('div');
    wrap.className = 'dialog-scrim';
    wrap.innerHTML =
      '<div class="dialog-card" role="dialog" aria-modal="true">' +
      '<div class="dialog-title">' + Solar.U.esc(opts.title || '') + '</div>' +
      '<div class="dialog-body">' + (opts.bodyHtml || '') + '</div>' +
      '<div class="dialog-actions">' +
      (opts.cancelText === null ? '' : '<button class="btn ghost" data-dlg="cancel">' + Solar.U.esc(opts.cancelText || Solar.U.t('ui.cancel')) + '</button>') +
      '<button class="btn coral" data-dlg="ok">' + Solar.U.esc(opts.okText || Solar.U.t('ui.ok')) + '</button>' +
      '</div></div>';
    document.body.appendChild(wrap);
    var input = wrap.querySelector('input');
    if (input) { input.focus(); input.select(); }
    function close() {
      window.removeEventListener('keydown', onKey, true);
      var ms = animMs();
      if (!ms) { wrap.remove(); return; }
      wrap.classList.add('closing');
      setTimeout(function () { wrap.remove(); }, ms);
    }
    function ok() {
      if (opts.onOk) { var v = opts.onOk(input ? input.value : null, wrap); if (v === false) return; }
      close();
    }
    function onKey(e) {
      if (e.key === 'Escape') { close(); }
      if (e.key === 'Enter' && input) { e.preventDefault(); ok(); }
    }
    window.addEventListener('keydown', onKey, true);
    wrap.addEventListener('click', function (e) {
      if (e.target === wrap) close();
      var b = e.target.closest('[data-dlg]');
      if (!b) return;
      if (b.dataset.dlg === 'ok') ok(); else close();
    });
    return { close: close };
  };

  UI.confirm = function (title, text, okText, onOk) {
    UI.dialog({ title: title, bodyHtml: '<p class="dialog-text">' + Solar.U.esc(text) + '</p>', okText: okText || Solar.U.t('ui.confirm'), onOk: function () { onOk(); } });
  };

  UI.prompt = function (title, value, okText, onOk) {
    UI.dialog({
      title: title,
      bodyHtml: '<input class="dialog-input" type="text" value="' + Solar.U.esc(value || '') + '" />',
      okText: okText || Solar.U.t('ui.save'),
      onOk: function (v) { if (v == null || !String(v).trim()) return false; onOk(String(v).trim()); }
    });
  };

  Solar.UI = UI;
})();
