// Solar ChromeOS 1.0.0 — shared utilities (DOM, icons, markdown, formatting, downloads)
window.Solar = window.Solar || {};

(function () {
  var U = {};

  // 7.0.0 — i18n helper (falls back to the key itself when the dictionary isn't loaded yet)
  U.t = function (k, v) { return (Solar.I18n && Solar.I18n.t) ? Solar.I18n.t(k, v) : k; };
  U.tIn = function (lang, k, v) { return (Solar.I18n && Solar.I18n.tIn) ? Solar.I18n.tIn(lang, k, v) : k; };

  U.$ = function (sel, root) { return (root || document).querySelector(sel); };
  U.$$ = function (sel, root) { return Array.prototype.slice.call((root || document).querySelectorAll(sel)); };

  U.esc = function (s) {
    return String(s == null ? '' : s)
      .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;').replace(/'/g, '&#39;');
  };

  U.uid = function (len) {
    var c = 'abcdefghijklmnopqrstuvwxyz0123456789', s = '';
    len = len || 10;
    for (var i = 0; i < len; i++) s += c[Math.floor(Math.random() * c.length)];
    return s;
  };

  // Solar stroke icons (24x24, stroke 1.6, round caps — same geometry as the Windows/Android app)
  U.icon = function (name, size, cls, sw) {
    var paths = (Solar.DATA.ICONS || {})[name];
    if (!paths) paths = Solar.DATA.ICONS['i-help'] || [];
    size = size || 18;
    var body = paths.map(function (d) { return '<path d="' + d + '"/>'; }).join('');
    return '<svg class="ico ' + (cls || '') + '" width="' + size + '" height="' + size + '" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="' + (sw || 1.6) + '" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">' + body + '</svg>';
  };

  U.pad2 = function (n) { return n < 10 ? '0' + n : '' + n; };

  U.clock = function (d) {
    d = d instanceof Date ? d : new Date(d);
    try {
      var loc = (Solar.I18n && Solar.I18n.lang) || 'en';
      if (loc !== 'en') return new Intl.DateTimeFormat(loc, { hour: '2-digit', minute: '2-digit' }).format(d);
    } catch (e) {}
    var h = d.getHours(), m = d.getMinutes(), ap = h >= 12 ? 'PM' : 'AM';
    h = h % 12; if (h === 0) h = 12;
    return h + ':' + U.pad2(m) + ' ' + ap;
  };

  U.hms = function (d) {
    d = d instanceof Date ? d : new Date(d);
    return d.getHours() + ':' + U.pad2(d.getMinutes());
  };

  U.dayLabel = function (d, index) {
    d = d instanceof Date ? d : new Date(d);
    if (index === 0) return U.t('tasks.today');
    if (index === 1) return U.t('tasks.tomorrow');
    return U.shortDate(d);
  };

  U.shortDate = function (d) {
    d = d instanceof Date ? d : new Date(d);
    try {
      var loc = (Solar.I18n && Solar.I18n.lang) || 'en';
      if (loc !== 'en') return new Intl.DateTimeFormat(loc, { weekday: 'short', month: 'short', day: 'numeric' }).format(d);
    } catch (e) {}
    var wd = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'][d.getDay()];
    var mo = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'][d.getMonth()];
    return wd + ', ' + mo + ' ' + d.getDate();
  };

  U.timeAgo = function (when) {
    if (!when) return '';
    var delta = (Date.now() - new Date(when).getTime()) / 1000;
    if (delta < 45) return U.t('time.justNow');
    if (delta < 3600) return U.t('time.mAgo', { n: Math.max(1, Math.round(delta / 60)) });
    if (delta < 86400) return U.t('time.hAgo', { n: Math.round(delta / 3600) });
    if (delta < 86400 * 30) return U.t('time.dAgo', { n: Math.round(delta / 86400) });
    return U.shortDate(when);
  };

  U.timeShortAgo = function (when) {
    if (!when) return '';
    var delta = (Date.now() - new Date(when).getTime()) / 1000;
    if (delta < 60) return U.t('time.justNow');
    if (delta < 3600) return U.t('time.mAgo', { n: Math.floor(delta / 60) });
    if (delta < 86400) return U.t('time.hAgo', { n: Math.floor(delta / 3600) });
    return U.t('time.dAgo', { n: Math.floor(delta / 86400) });
  };

  U.fmtNum = function (v, digits) {
    if (v == null || isNaN(v)) return '—';
    return Number(v).toLocaleString('en-US', { minimumFractionDigits: digits || 0, maximumFractionDigits: digits == null ? 2 : digits });
  };

  U.clamp = function (v, a, b) { return Math.max(a, Math.min(b, v)); };

  // layout helper: mobile (< 900 px) mirrors Solar for Android 3.4.7, desktop mirrors Solar for Windows 6.1.0
  U.isMobile = function () { return document.body.dataset.layout !== 'desktop'; };

  // Android NewsRepository.relativeTime — ASCII digits: just now / 5m ago / 3h ago / 2d ago / Dec 24
  U.androidTimeAgo = function (when) {
    if (!when) return '';
    var t = new Date(when).getTime();
    if (!isFinite(t)) return '';
    var diff = Date.now() - t;
    if (diff < 60000) return U.t('time.justNow');
    var min = Math.floor(diff / 60000);
    if (min < 60) return U.t('time.mAgo', { n: min });
    var h = Math.floor(min / 60);
    if (h < 24) return U.t('time.hAgo', { n: h });
    var d = Math.floor(h / 24);
    if (d < 7) return U.t('time.dAgo', { n: d });
    try {
      var loc = (Solar.I18n && Solar.I18n.lang) || 'en';
      if (loc !== 'en') return new Intl.DateTimeFormat(loc, { month: 'short', day: 'numeric' }).format(new Date(t));
    } catch (e) {}
    var mo = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'][new Date(t).getMonth()];
    return mo + ' ' + new Date(t).getDate();
  }; 

  U.tempCtoF = function (c) { return c * 9 / 5 + 32; };
  U.kmhToMph = function (k) { return k * 0.621371; };

  U.titles = function (s) {
    return String(s || '').replace(/\b\w/g, function (m) { return m.toUpperCase(); });
  };

  // ---- 6.7.0 — Android 3.4.7 MarkdownText highlightCode (MarkdownText.kt: TOKEN_RE + KEYWORDS) ----
  // base #E6E6F0 · comment #8B93A7 · string #3DDC97 · number #E9B44C · keyword = coral accent, semibold
  var HL_KEYWORDS = {};
  ('fun val var class object interface if else when for while return import package private public protected internal override ' +
   'suspend data sealed null true false this in is as try catch finally throw new def lambda None True False from ' +
   'with yield async await pass elif except raise print const let function export default extends super typeof instanceof ' +
   'switch case break continue do void int float double long char bool boolean struct impl fn pub mut use mod match ' +
   'enum trait where static final abstract synchronized volatile native throws unsigned signed short byte sizeof typedef ' +
   'namespace template typename using open companion lateinit vararg operator inline typealias annotation inner out String List Map'
  ).split(' ').forEach(function (k) { HL_KEYWORDS[k] = 1; });
  var HL_TOKEN_RE = /\/\/[^\n]*|#[^\n]*|\/\*[\s\S]*?\*\/|"(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*'|\b\d+(?:\.\d+)?\b|\b[A-Za-z_][A-Za-z0-9_]*\b/g;
  U.highlightCode = function (code) {
    var src = String(code == null ? '' : code);
    var out = '', last = 0, m;
    HL_TOKEN_RE.lastIndex = 0;
    while ((m = HL_TOKEN_RE.exec(src))) {
      if (m.index > last) out += U.esc(src.slice(last, m.index));
      var tok = m[0];
      var cls = '';
      if (tok.indexOf('//') === 0 || tok.charAt(0) === '#' || tok.indexOf('/*') === 0) cls = 'tok-c';
      else if (tok.charAt(0) === '"' || tok.charAt(0) === "'") cls = 'tok-s';
      else if (/^\d/.test(tok)) cls = 'tok-n';
      else if (HL_KEYWORDS[tok]) cls = 'tok-k';
      out += cls ? '<span class="' + cls + '">' + U.esc(tok) + '</span>' : U.esc(tok);
      last = m.index + tok.length;
    }
    if (last < src.length) out += U.esc(src.slice(last));
    return out;
  };

  // ---- safe markdown → HTML (input escaped first) ----
  U.md = function (src) {
    if (!src) return '';
    src = String(src).replace(/\r\n/g, '\n');
    var blocks = [];
    // fenced code blocks
    src = src.replace(/```([A-Za-z0-9#+.\-]*)\n?([\s\S]*?)```/g, function (m, lang, code) {
      var i = blocks.length;
      blocks.push({ lang: (lang || 'code').toLowerCase(), code: code.replace(/\n$/, '') });
      return '\u0000BLOCK' + i + '\u0000';
    });
    var text = U.esc(src);

    // tables (simple GFM pipe tables)
    text = text.replace(/(?:^|\n)((?:\s*\|.+\|\s*\n)+)/g, function (m, tbl) {
      var rows = tbl.trim().split('\n').map(function (r) {
        return r.trim().replace(/^\|/, '').replace(/\|$/, '').split('|').map(function (c) { return c.trim(); });
      }).filter(function (r) { return !r.every(function (c) { return /^:?-{2,}:?$/.test(c); }); });
      if (rows.length < 1) return m;
      var html = '<div class="md-table-wrap"><table class="md-table">';
      rows.forEach(function (r, i) {
        html += '<tr>' + r.map(function (c) { return (i === 0 ? '<th>' : '<td>') + U.inlineMd(c) + (i === 0 ? '</th>' : '</td>'); }).join('') + '</tr>';
      });
      return '\n' + html + '</table></div>\n';
    });

    var lines = text.split('\n'), out = [], inUl = false, inOl = false, inQuote = false;
    function closeLists() {
      if (inUl) { out.push('</ul>'); inUl = false; }
      if (inOl) { out.push('</ol>'); inOl = false; }
      if (inQuote) { out.push('</blockquote>'); inQuote = false; }
    }
    lines.forEach(function (line, li) {
      var t = line.trim();
      if (!t) {
        // 6.4.0 — blank lines between list items must NOT split the list: an ordered list
        // written as "1. ...\n\n2. ...\n\n3. ..." stays ONE <ol> so it numbers 1. 2. 3. …
        var nxt = '';
        for (var k = li + 1; k < lines.length; k++) { if (lines[k].trim()) { nxt = lines[k].trim(); break; } }
        var nextUl = /^[-*•]\s+/.test(nxt) && !/^\*{3,}$/.test(nxt);
        var nextOl = /^\d+[.)]\s+/.test(nxt);
        if ((inUl && nextUl) || (inOl && nextOl)) return;
        closeLists();
        return;
      }
      if (/^\u0000BLOCK\d+\u0000$/.test(t)) { closeLists(); out.push(t); return; }
      if (/^<div class="md-table-wrap">/.test(t)) { closeLists(); out.push(t); return; }
      var hm = t.match(/^(#{1,4})\s+(.*)$/);
      if (hm) { closeLists(); var lv = Math.min(4, hm[1].length) + 1; out.push('<h' + lv + '>' + U.inlineMd(hm[2]) + '</h' + lv + '>'); return; }
      if (/^(-{3,}|\*{3,})$/.test(t)) { closeLists(); out.push('<hr/>'); return; }
      if (/^&gt;\s?/.test(t)) { if (!inQuote) { closeLists(); out.push('<blockquote>'); inQuote = true; } out.push('<p>' + U.inlineMd(t.replace(/^&gt;\s?/, '')) + '</p>'); return; }
      var ul = t.match(/^[-*•]\s+(.*)$/);
      if (ul) { if (inOl) { out.push('</ol>'); inOl = false; } if (inQuote) { out.push('</blockquote>'); inQuote = false; } if (!inUl) { out.push('<ul>'); inUl = true; } out.push('<li>' + U.inlineMd(ul[1]) + '</li>'); return; }
      var ol = t.match(/^\d+[.)]\s+(.*)$/);
      if (ol) { if (inUl) { out.push('</ul>'); inUl = false; } if (inQuote) { out.push('</blockquote>'); inQuote = false; } if (!inOl) { out.push('<ol>'); inOl = true; } out.push('<li>' + U.inlineMd(ol[1]) + '</li>'); return; }
      closeLists();
      out.push('<p>' + U.inlineMd(t) + '</p>');
    });
    closeLists();
    var html = out.join('\n');
    html = html.replace(/\u0000BLOCK(\d+)\u0000/g, function (m, i) {
      var b = blocks[+i];
      return '<div class="md-code" dir="ltr"><div class="md-code-head"><span class="md-code-lang">' + U.esc((b.lang || 'code').toUpperCase()) + '</span>' +
        '<button class="md-copy" type="button" data-copy-code="' + i + '">' + U.icon('i-copy', 13) + ' ' + U.esc(U.t('chat.copy')) + '</button></div>' +
        '<pre dir="ltr"><code dir="ltr">' + U.highlightCode(b.code) + '</code></pre></div>';
    });
    return html;
  };

  U.inlineMd = function (s) {
    // s is already HTML-escaped
    s = s.replace(/`([^`]+)`/g, function (m, c) { return '<code class="md-inline" dir="ltr">' + c + '</code>'; });
    s = s.replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>');
    s = s.replace(/__([^_]+)__/g, '<strong>$1</strong>');
    s = s.replace(/(^|[\s(])\*([^*\n]+)\*/g, '$1<em>$2</em>');
    s = s.replace(/\[([^\]]+)\]\((https?:\/\/[^\s)]+)\)/g, '<a href="$2" target="_blank" rel="noopener noreferrer">$1</a>');
    s = s.replace(/(^|[\s(])(https?:\/\/[^\s<)]+)/g, '$1<a href="$2" target="_blank" rel="noopener noreferrer">$2</a>');
    return s;
  };

  // ---- error / warning notice only (6.6.0: NO task-notification toast capsules) ----
  // Android 3.4.7 `noticeAllowed(kind)` — routine action confirmations (copied, saved, pinned,
  // anonymous on/off, new chat, deleted, cleared, bookmarked…) are completely silent; only genuine
  // problems surface, in one quiet inline card above the composer (never a floating toast pill).
  U.notice = function (text, kind, ms) {
    kind = kind === 'error' ? 'error' : 'warn';
    var root = document.getElementById('notice-root');
    if (!root || !text) return;
    var el = document.createElement('div');
    el.className = 'notice ' + kind;
    el.setAttribute('role', 'alert');
    el.innerHTML = '<span class="notice-dot" aria-hidden="true"></span><span class="notice-text"></span>' +
      '<button class="notice-x" type="button" aria-label="' + U.esc(U.t('ui.dismiss')) + '">' + U.icon('i-close', 15) + '</button>';
    el.querySelector('.notice-text').textContent = text;
    el.querySelector('.notice-x').addEventListener('click', function () { el.remove(); });
    root.innerHTML = '';
    root.appendChild(el);
    // keep one inline notice alive long enough to read, then fade it away quietly
    setTimeout(function () {
      if (!el.parentNode) return;
      el.classList.add('out');
      setTimeout(function () { el.remove(); }, 200);
    }, ms || 4200);
  };

  // ---- clipboard + download ----
  // 6.6.0 — silent copy: the pressed button itself is the feedback (icon flips to ✓ for ~1.2 s).
  U.copyFeedback = function (btnEl) {
    if (!btnEl || !btnEl.isConnected) return;
    if (btnEl._copyTimer) clearTimeout(btnEl._copyTimer);
    if (btnEl.getAttribute('data-orig-html') == null) btnEl.setAttribute('data-orig-html', btnEl.innerHTML);
    var hasText = (btnEl.textContent || '').trim().length > 0;
    btnEl.classList.add('copied');
    btnEl.innerHTML = U.icon('i-check', 14) + (hasText ? ' <span>' + U.esc(U.t('chat.copied')) + '</span>' : '');
    btnEl._copyTimer = setTimeout(function () {
      btnEl.classList.remove('copied');
      var orig = btnEl.getAttribute('data-orig-html');
      if (orig != null) { btnEl.innerHTML = orig; btnEl.removeAttribute('data-orig-html'); }
      btnEl._copyTimer = null;
    }, 1200);
  };
  U.copyText = function (text, btnEl) {
    if (navigator.clipboard && navigator.clipboard.writeText) {
      return navigator.clipboard.writeText(text).then(function () { U.copyFeedback(btnEl); }, function () { U.fallbackCopy(text); U.copyFeedback(btnEl); });
    }
    U.fallbackCopy(text);
    U.copyFeedback(btnEl);
    return Promise.resolve();
  };
  U.fallbackCopy = function (text) {
    var ta = document.createElement('textarea');
    ta.value = text; ta.style.position = 'fixed'; ta.style.opacity = '0';
    document.body.appendChild(ta); ta.select();
    try { document.execCommand('copy'); } catch (e) {}
    ta.remove();
  };

  U.download = function (name, content, mime) {
    var blob = content instanceof Blob ? content : new Blob([content], { type: mime || 'text/plain;charset=utf-8' });
    var url = URL.createObjectURL(blob);
    var a = document.createElement('a');
    a.href = url; a.download = name;
    document.body.appendChild(a); a.click(); a.remove();
    setTimeout(function () { URL.revokeObjectURL(url); }, 1500);
  };

  U.safeFile = function (s) {
    return String(s || 'solar').replace(/[\\/:*?"<>|]+/g, '-').replace(/\s+/g, ' ').trim().slice(0, 60) || 'solar';
  };

  // ---- tiny ZIP writer (stored, CRC32) for Coding Studio "Export .zip" ----
  function crc32(buf) {
    var table = crc32.table;
    if (!table) {
      table = crc32.table = new Uint32Array(256);
      for (var n = 0; n < 256; n++) {
        var c = n;
        for (var k = 0; k < 8; k++) c = (c & 1) ? (0xEDB88320 ^ (c >>> 1)) : (c >>> 1);
        table[n] = c >>> 0;
      }
    }
    var crc = 0xFFFFFFFF;
    for (var i = 0; i < buf.length; i++) crc = table[(crc ^ buf[i]) & 0xFF] ^ (crc >>> 8);
    return (crc ^ 0xFFFFFFFF) >>> 0;
  }
  U.zipStore = function (files) {
    var enc = new TextEncoder();
    var parts = [], central = [], offset = 0;
    function u16(v) { return [v & 255, (v >> 8) & 255]; }
    function u32(v) { return [v & 255, (v >> 8) & 255, (v >> 16) & 255, (v >>> 24) & 255]; }
    files.forEach(function (f) {
      var nameB = enc.encode(f.name);
      var data = typeof f.content === 'string' ? enc.encode(f.content) : f.content;
      var crc = crc32(data);
      var local = [].concat([0x50, 0x4b, 0x03, 0x04], u16(20), u16(0), u16(0), u16(0), u16(0), u32(crc), u32(data.length), u32(data.length), u16(nameB.length), u16(0));
      parts.push(new Uint8Array(local), nameB, data);
      var cd = [].concat([0x50, 0x4b, 0x01, 0x02], u16(20), u16(20), u16(0), u16(0), u16(0), u16(0), u32(crc), u32(data.length), u32(data.length), u16(nameB.length), u16(0), u16(0), u16(0), u16(0), u32(0), u32(offset));
      central.push(new Uint8Array(cd), nameB);
      offset += local.length + nameB.length + data.length;
    });
    var cdStart = offset, cdSize = 0;
    central.forEach(function (c) { cdSize += c.length; parts.push(c); });
    parts.push(new Uint8Array([].concat([0x50, 0x4b, 0x05, 0x06], u16(0), u16(0), u16(files.length), u16(files.length), u32(cdSize), u32(cdStart), u16(0))));
    return new Blob(parts, { type: 'application/zip' });
  };

  // ---- SVG sparkline / line chart helpers ----
  U.sparkline = function (values, opts) {
    opts = opts || {};
    var w = opts.w || 240, h = opts.h || 44, pad = opts.pad == null ? 2 : opts.pad;
    var vals = (values || []).filter(function (v) { return typeof v === 'number' && isFinite(v); });
    if (vals.length < 2) return '';
    var min = Math.min.apply(null, vals), max = Math.max.apply(null, vals), span = (max - min) || 1;
    var step = (w - pad * 2) / (vals.length - 1);
    var pts = vals.map(function (v, i) { return [pad + i * step, h - pad - ((v - min) / span) * (h - pad * 2)]; });
    // smooth path (Catmull-Rom → bezier)
    var d = 'M' + pts[0][0].toFixed(1) + ' ' + pts[0][1].toFixed(1);
    for (var i = 0; i < pts.length - 1; i++) {
      var p0 = pts[i - 1] || pts[i], p1 = pts[i], p2 = pts[i + 1], p3 = pts[i + 2] || p2;
      var c1x = p1[0] + (p2[0] - p0[0]) / 6, c1y = p1[1] + (p2[1] - p0[1]) / 6;
      var c2x = p2[0] - (p3[0] - p1[0]) / 6, c2y = p2[1] - (p3[1] - p1[1]) / 6;
      d += ' C' + c1x.toFixed(1) + ' ' + c1y.toFixed(1) + ' ' + c2x.toFixed(1) + ' ' + c2y.toFixed(1) + ' ' + p2[0].toFixed(1) + ' ' + p2[1].toFixed(1);
    }
    var gid = 'sg' + U.uid(5);
    var area = d + ' L' + pts[pts.length - 1][0].toFixed(1) + ' ' + h + ' L' + pts[0][0].toFixed(1) + ' ' + h + ' Z';
    var col = opts.color || (opts.up ? 'var(--up)' : 'var(--down)');
    return '<svg class="spark" viewBox="0 0 ' + w + ' ' + h + '" preserveAspectRatio="none" aria-hidden="true">' +
      '<defs><linearGradient id="' + gid + '" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="' + col + '" stop-opacity="0.20"/><stop offset="1" stop-color="' + col + '" stop-opacity="0"/></linearGradient></defs>' +
      '<path d="' + area + '" fill="url(#' + gid + ')"/>' +
      '<path d="' + d + '" fill="none" stroke="' + col + '" stroke-width="' + (opts.sw || 1.8) + '" stroke-linecap="round" stroke-linejoin="round" vector-effect="non-scaling-stroke"/></svg>';
  };

  // Simple weather glyph (SVG drawn in Solar's soft flat style)
  U.weatherGlyph = function (kind, size) {
    size = size || 26;
    var s = size;
    var sun = '<circle cx="13" cy="13" r="6" fill="#FFB13D"/><g stroke="#FFB13D" stroke-width="2" stroke-linecap="round"><line x1="13" y1="1.5" x2="13" y2="4"/><line x1="13" y1="22" x2="13" y2="24.5"/><line x1="1.5" y1="13" x2="4" y2="13"/><line x1="22" y1="13" x2="24.5" y2="13"/><line x1="4.8" y1="4.8" x2="6.6" y2="6.6"/><line x1="19.4" y1="19.4" x2="21.2" y2="21.2"/><line x1="4.8" y1="21.2" x2="6.6" y2="19.4"/><line x1="19.4" y1="6.6" x2="21.2" y2="4.8"/></g>';
    var moon = '<path d="M16.5 15.6A9 9 0 0 1 8.4 4.8a9.4 9.4 0 1 0 8.1 10.8Z" fill="#8FA8FF"/>';
    var cloud = '<path d="M7 20h10.5a4.5 4.5 0 0 0 .6-8.96A6.5 6.5 0 0 0 5.6 12.3 3.9 3.9 0 0 0 7 20Z" fill="#C9CFD8"/>';
    var rain = '<g stroke="#3D9BFF" stroke-width="2" stroke-linecap="round"><line x1="8" y1="14" x2="7" y2="17"/><line x1="12.5" y1="14" x2="11.5" y2="17"/><line x1="17" y1="14" x2="16" y2="17"/></g>';
    var snow = '<g fill="#7FB6FF"><circle cx="8" cy="15.5" r="1.5"/><circle cx="12.5" cy="15.5" r="1.5"/><circle cx="17" cy="15.5" r="1.5"/></g>';
    var inner;
    switch (kind) {
      case 'sun': inner = sun; break;
      case 'moon': inner = moon; break;
      case 'partly': inner = '<g transform="translate(3,-2) scale(.72)">' + sun + '</g><g transform="translate(3,3) scale(.82)">' + cloud + '</g>'; break;
      case 'cloud': inner = cloud; break;
      case 'fog': inner = cloud + '<g stroke="#A9B0BA" stroke-width="1.8" stroke-linecap="round"><line x1="5" y1="21.5" x2="19" y2="21.5"/></g>'; break;
      case 'drizzle': inner = '<g transform="translate(0,-2) scale(1,.86)">' + cloud + '</g>' + rain; break;
      case 'rain': inner = '<g transform="translate(0,-2) scale(1,.86)">' + cloud + '</g>' + rain; break;
      case 'snow': inner = '<g transform="translate(0,-2) scale(1,.86)">' + cloud + '</g>' + snow; break;
      case 'storm': inner = '<g transform="translate(0,-2) scale(1,.86)">' + cloud + '</g><path d="M13 13l-2.5 4h3l-1.5 4 4-5h-3l1.5-3Z" fill="#FFB13D"/>'; break;
      default: inner = cloud;
    }
    return '<svg class="wglyph" width="' + s + '" height="' + s + '" viewBox="0 0 26 26" aria-hidden="true">' + inner + '</svg>';
  };

  U.iconForIdea = function (name) {
    // map idea icon ids to stroke icons that exist in our set
    var map = { 'i-magic': 'i-wand', 'i-notes': 'i-notes', 'i-chartBold': 'i-chart', 'k-shield_check_linear': 'i-shield', 'i-tabNews': 'i-tabNews', 'i-tabTasks': 'i-tabTasks' };
    return map[name] || name;
  };

  Solar.U = U;
})();
