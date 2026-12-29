/* Solar — Interactive Launch Experience
   Everything here runs offline in one file. No network, no tracking. */
(function () {
  'use strict';

  var $ = function (sel, root) { return (root || document).querySelector(sel); };
  var $$ = function (sel, root) { return Array.prototype.slice.call((root || document).querySelectorAll(sel)); };
  var mqReduce = window.matchMedia ? window.matchMedia('(prefers-reduced-motion: reduce)') : null;
  function reduced() { return !!(mqReduce && mqReduce.matches); }
  function clamp(v, a, b) { return Math.max(a, Math.min(b, v)); }
  function svgUse(id, cls) {
    return '<svg class="' + (cls || 'ic') + '" aria-hidden="true"><use href="#' + id + '"/></svg>';
  }

  /* ============================================================
     Theme (persisted)
     ============================================================ */
  var THEME_KEY = 'solar-launch-theme';
  var themeBtn = $('#themeToggle');
  function applyTheme(theme, persist) {
    document.documentElement.dataset.theme = theme;
    var dark = theme === 'dark';
    if (themeBtn) {
      themeBtn.setAttribute('aria-pressed', String(dark));
      themeBtn.setAttribute('aria-label', dark ? 'Switch to light mode' : 'Switch to dark mode');
      themeBtn.setAttribute('title', dark ? 'Switch to light mode' : 'Switch to dark mode');
    }
    if (persist) { try { localStorage.setItem(THEME_KEY, theme); } catch (e) {} }
  }
  applyTheme(document.documentElement.dataset.theme === 'dark' ? 'dark' : 'light', false);
  if (themeBtn) {
    themeBtn.addEventListener('click', function () {
      var next = document.documentElement.dataset.theme === 'dark' ? 'light' : 'dark';
      applyTheme(next, true);
      playChime('toggle');
    });
  }

  /* ============================================================
     Sound engine — gentle Web Audio chimes
     ============================================================ */
  var audioCtx = null;
  var soundsOn = true;
  function getCtx() {
    if (audioCtx) {
      if (audioCtx.state === 'suspended') { try { audioCtx.resume(); } catch (e) {} }
      return audioCtx;
    }
    var AC = window.AudioContext || window.webkitAudioContext;
    if (!AC) return null;
    try { audioCtx = new AC(); } catch (e) { audioCtx = null; }
    return audioCtx;
  }
  function tone(ctx, t0, freq, dur, opts) {
    opts = opts || {};
    var o = ctx.createOscillator();
    var g = ctx.createGain();
    o.type = opts.type || 'sine';
    o.frequency.setValueAtTime(freq, t0);
    if (opts.endFreq) o.frequency.exponentialRampToValueAtTime(opts.endFreq, t0 + dur);
    var tail = o;
    if (opts.filter) {
      var f = ctx.createBiquadFilter();
      f.type = 'lowpass';
      f.frequency.value = opts.filter;
      o.connect(f);
      tail = f;
    }
    tail.connect(g);
    g.connect(ctx.destination);
    var peak = opts.gain || 0.07;
    g.gain.setValueAtTime(0.0001, t0);
    g.gain.exponentialRampToValueAtTime(peak, t0 + Math.min(0.018, dur * 0.3));
    g.gain.exponentialRampToValueAtTime(0.0001, t0 + dur);
    o.start(t0);
    o.stop(t0 + dur + 0.03);
  }
  function playChime(name) {
    if (!soundsOn) return;
    var ctx = getCtx();
    if (!ctx) return;
    var t = ctx.currentTime + 0.012;
    try {
      if (name === 'send') {
        tone(ctx, t, 587.33, 0.15, { type: 'triangle', gain: 0.075, filter: 3400 });
        tone(ctx, t + 0.09, 880, 0.22, { type: 'triangle', gain: 0.065, filter: 3400 });
      } else if (name === 'complete') {
        [523.25, 659.25, 783.99].forEach(function (f, i) {
          tone(ctx, t + i * 0.085, f, 0.5, { type: 'sine', gain: 0.08, filter: 2400 });
        });
      } else if (name === 'toggle') {
        tone(ctx, t, 1320, 0.045, { type: 'triangle', gain: 0.05, filter: 3000 });
        tone(ctx, t + 0.05, 990, 0.06, { type: 'triangle', gain: 0.045, filter: 3000 });
      } else if (name === 'pop') {
        tone(ctx, t, 560, 0.13, { type: 'sine', gain: 0.1, endFreq: 170 });
      }
    } catch (e) {}
  }

  /* ============================================================
     Header: scroll state + scroll-spy
     ============================================================ */
  var topBar = $('#topBar');
  var navItems = $$('#pillNav .nav-item');
  var spyIds = navItems.map(function (a) { return a.getAttribute('href').slice(1); });
  var spySections = spyIds.map(function (id) { return document.getElementById(id); }).filter(Boolean);
  var spyTick = false;
  function updateSpy() {
    spyTick = false;
    if (topBar) topBar.classList.toggle('is-scrolled', window.scrollY > 8);
    var probe = window.scrollY + (window.innerWidth <= 900 ? 150 : 110);
    var currentId = null;
    for (var i = 0; i < spySections.length; i++) {
      var sec = spySections[i];
      if (sec.offsetTop <= probe) currentId = sec.id;
    }
    // Near the bottom, light up the last section that is actually visible
    if (window.innerHeight + window.scrollY >= document.documentElement.scrollHeight - 4) {
      currentId = spyIds[spyIds.length - 1];
    }
    navItems.forEach(function (a) {
      var on = currentId && a.getAttribute('href') === '#' + currentId;
      a.classList.toggle('is-active', !!on);
      if (on) a.setAttribute('aria-current', 'location'); else a.removeAttribute('aria-current');
    });
  }
  window.addEventListener('scroll', function () {
    if (!spyTick) { spyTick = true; requestAnimationFrame(updateSpy); }
  }, { passive: true });
  window.addEventListener('resize', function () {
    if (!spyTick) { spyTick = true; requestAnimationFrame(updateSpy); }
  });
  navItems.forEach(function (a) {
    a.addEventListener('click', function () {
      navItems.forEach(function (b) { b.classList.remove('is-active'); b.removeAttribute('aria-current'); });
      a.classList.add('is-active');
      a.setAttribute('aria-current', 'location');
    });
  });

  /* ============================================================
     Hero: greeting, character parallax spring
     ============================================================ */
  var heroGreeting = $('#heroGreeting');
  if (heroGreeting) {
    var hr = new Date().getHours();
    heroGreeting.textContent = hr < 5 ? 'Good night.' : hr < 12 ? 'Good morning.' : hr < 17 ? 'Good afternoon.' : hr < 21 ? 'Good evening.' : 'Good night.';
  }

  (function heroParallax() {
    var mark = $('#heroMark');
    var stage = $('#markStage');
    var bubble = $('#heroBubble');
    if (!mark || !stage) return;
    var fine = window.matchMedia && window.matchMedia('(hover: hover) and (pointer: fine)').matches;
    if (!fine) return;
    var tx = 0, ty = 0, x = 0, y = 0, vx = 0, vy = 0, raf = 0, active = false;
    var K = 120, C = 16;
    function render() {
      stage.style.transform = 'rotateX(' + (-y * 9).toFixed(2) + 'deg) rotateY(' + (x * 12).toFixed(2) + 'deg)';
      if (bubble) bubble.style.transform = 'translate3d(' + (x * 10).toFixed(1) + 'px,' + (y * 8).toFixed(1) + 'px,34px)';
    }
    function step() {
      var h = 1 / 120;
      vx += (-K * (x - tx) - C * vx) * h;
      vy += (-K * (y - ty) - C * vy) * h;
      x += vx * h; y += vy * h;
      render();
      if (Math.abs(x - tx) < 0.0008 && Math.abs(y - ty) < 0.0008 && Math.abs(vx) < 0.004 && Math.abs(vy) < 0.004) {
        x = tx; y = ty; vx = 0; vy = 0; render(); raf = 0; active = false;
        return;
      }
      raf = requestAnimationFrame(step);
    }
    function kick() { if (!active && !reduced()) { active = true; raf = requestAnimationFrame(step); } }
    mark.addEventListener('pointermove', function (e) {
      if (reduced()) return;
      var r = mark.getBoundingClientRect();
      tx = clamp(((e.clientX - r.left) / r.width - 0.5) * 2, -1, 1);
      ty = clamp(((e.clientY - r.top) / r.height - 0.5) * 2, -1, 1);
      kick();
    });
    mark.addEventListener('pointerleave', function () {
      tx = 0; ty = 0; kick();
    });
    render();
  })();

  /* ============================================================
     Weather card
     ============================================================ */
  (function weather() {
    var chart = $('#wChart');
    if (!chart) return;
    var HOURS = ['Now', '8 PM', '9 PM', '10 PM', '11 PM', '12 AM', '1 AM', '2 AM', '3 AM', '4 AM'];
    var TEMP_C = [3, 3, 2, 2, 1, 1, 0, 0, -1, -1];
    var FEEL_C = [1, 1, 0, 0, -1, -2, -3, -3, -4, -4];
    var PRECIP = [5, 5, 10, 10, 15, 20, 20, 15, 10, 10];
    var WIND_KPH = [14, 13, 16, 18, 20, 19, 16, 14, 12, 11];
    var COND = ['Clear', 'Clear', 'Clear', 'Mostly clear', 'Mostly clear', 'Partly cloudy', 'Partly cloudy', 'Cloudy', 'Cloudy', 'Light snow'];

    var state = { unit: 'c', mode: 'temp', sel: 0 };
    var modes = ['temp', 'precip', 'wind'];
    var bars = [];

    function toF(c) { return c * 9 / 5 + 32; }
    function convTemp(c) { return state.unit === 'c' ? Math.round(c) : Math.round(toF(c)); }
    function degLabel() { return state.unit === 'c' ? '°C' : '°F'; }
    function windVal(kph) { return state.unit === 'c' ? Math.round(kph) : Math.round(kph * 0.621371); }
    function windUnit() { return state.unit === 'c' ? 'km/h' : 'mph'; }
    function rawVal(i, mode) {
      if (mode === 'temp') return state.unit === 'c' ? TEMP_C[i] : toF(TEMP_C[i]);
      if (mode === 'precip') return PRECIP[i];
      return windVal(WIND_KPH[i]);
    }
    function fmtVal(i, mode) {
      if (mode === 'temp') return convTemp(TEMP_C[i]) + degLabel();
      if (mode === 'precip') return PRECIP[i] + '%';
      return windVal(WIND_KPH[i]) + ' ' + windUnit();
    }
    function heightFor(i, mode) {
      var vals = TEMP_C.map(function (_, k) { return rawVal(k, mode); });
      var mn = Math.min.apply(null, vals), mx = Math.max.apply(null, vals);
      var span = mx - mn || 1;
      return 22 + 60 * ((vals[i] - mn) / span);
    }

    HOURS.forEach(function (h, i) {
      var b = document.createElement('button');
      b.type = 'button';
      b.className = 'w-bar';
      b.setAttribute('aria-pressed', 'false');
      var fill = document.createElement('span');
      fill.className = 'w-bar-fill';
      var lab = document.createElement('span');
      lab.className = 'w-lab';
      lab.textContent = h;
      b.appendChild(fill);
      b.appendChild(lab);
      b.addEventListener('click', function () { select(i); });
      chart.appendChild(b);
      bars.push({ el: b, fill: fill, label: lab });
    });

    var tempEl = $('#wTemp'), degEl = $('#wDeg'), feelsEl = $('#wFeels'), readEl = $('#wRead');
    var numState = {};
    function tweenNum(el, to, fmt) {
      if (!el) return;
      var elId = el.id || (el.id = 'n' + Math.random().toString(36).slice(2));
      var st = numState[elId];
      if (!st) {
        var parsed = parseFloat(String(el.textContent).replace(/[^0-9.\-]/g, ''));
        st = numState[elId] = { v: isNaN(parsed) ? to : parsed, raf: 0 };
      }
      if (st.raf) cancelAnimationFrame(st.raf);
      if (reduced()) { st.v = to; el.textContent = fmt(to); return; }
      var from = st.v, t0 = performance.now(), dur = 340;
      function frame(now) {
        var p = clamp((now - t0) / dur, 0, 1);
        var e = 1 - Math.pow(1 - p, 3);
        st.v = from + (to - from) * e;
        el.textContent = fmt(st.v);
        if (p < 1) st.raf = requestAnimationFrame(frame); else { st.v = to; st.raf = 0; el.textContent = fmt(to); }
      }
      st.raf = requestAnimationFrame(frame);
    }

    function paintBars() {
      bars.forEach(function (b, i) {
        b.fill.style.height = heightFor(i, state.mode).toFixed(1) + '%';
      });
    }
    function paintSelected() {
      bars.forEach(function (b, i) {
        var on = i === state.sel;
        b.el.classList.toggle('is-on', on);
        b.el.setAttribute('aria-pressed', String(on));
        b.el.setAttribute('aria-label', HOURS[i] + ': ' + fmtVal(i, 'temp') + ', ' + COND[i]);
      });
    }
    function paintReadout() {
      var i = state.sel, txt;
      if (state.mode === 'temp') {
        txt = HOURS[i] + ' · ' + fmtVal(i, 'temp') + ' · feels like ' + convTemp(FEEL_C[i]) + degLabel() + ' · ' + COND[i];
      } else if (state.mode === 'precip') {
        txt = HOURS[i] + ' · ' + PRECIP[i] + '% chance of precipitation · ' + COND[i];
      } else {
        txt = HOURS[i] + ' · wind ' + windVal(WIND_KPH[i]) + ' ' + windUnit() + ' · ' + COND[i];
      }
      readEl.textContent = txt;
    }
    function paintNow(animate) {
      if (animate) {
        tweenNum(tempEl, convTemp(TEMP_C[0]), function (v) { return String(Math.round(v)); });
        tweenNum(feelsEl, convTemp(FEEL_C[0]), function (v) { return 'Feels like ' + Math.round(v) + degLabel(); });
      } else {
        tempEl.textContent = convTemp(TEMP_C[0]);
        feelsEl.textContent = 'Feels like ' + convTemp(FEEL_C[0]) + degLabel();
      }
      degEl.textContent = degLabel();
      paintBars();
      paintSelected();
      paintReadout();
    }
    function select(i) {
      state.sel = i;
      paintSelected();
      paintReadout();
    }

    $$('#weatherPanel [data-unit]').forEach(function (btn) {
      btn.addEventListener('click', function () {
        if (state.unit === btn.dataset.unit) return;
        state.unit = btn.dataset.unit;
        $$('#weatherPanel [data-unit]').forEach(function (b) {
          var on = b.dataset.unit === state.unit;
          b.classList.toggle('is-on', on);
          b.setAttribute('aria-pressed', String(on));
        });
        paintNow(true);
      });
    });

    var wSeg = $('#wSeg');
    $$('#wSeg [data-mode]').forEach(function (btn, idx) {
      btn.addEventListener('click', function () {
        state.mode = btn.dataset.mode;
        $$('#wSeg [data-mode]').forEach(function (b) { b.setAttribute('aria-selected', String(b === btn)); });
        wSeg.style.setProperty('--idx', String(modes.indexOf(state.mode)));
        paintBars();
        paintReadout();
      });
    });

    paintNow(false);
    // set initial bar heights after layout so the first paint animates in from a small height
    bars.forEach(function (b) { b.fill.style.height = '12%'; });
    requestAnimationFrame(function () { requestAnimationFrame(paintBars); });
  })();

  /* ============================================================
     Chat micro-sandbox
     ============================================================ */
  (function chat() {
    var stage = $('#chatStage');
    if (!stage) return;
    var capsule = $('#chatCapsule');
    var form = $('#chatForm');
    var input = $('#chatInput');
    var quoteChip = $('#quoteChip');
    var quotePreview = $('#quotePreview');
    var quick = $('#quickPrompts');
    var resetBtn = $('#chatReset');

    var SEED = [
      { from: 'ai', text: 'Good evening. Want the short version of the day, or the long one?' },
      { from: 'me', text: 'Summarize the news I missed today.' }
    ];
    var quote = null;
    var busy = false;
    var timers = [];
    var capsuleTimer = 0;

    function later(fn, ms) { var id = setTimeout(fn, ms); timers.push(id); return id; }
    function clearTimers() { timers.forEach(clearTimeout); timers = []; clearTimeout(capsuleTimer); }

    function setCapsule(text) {
      if (!capsule) return;
      capsule.classList.add('is-swapping');
      clearTimeout(capsuleTimer);
      capsuleTimer = setTimeout(function () {
        capsule.textContent = text;
        capsule.classList.remove('is-swapping');
      }, 120);
    }
    function scrollDown() {
      if (reduced()) { stage.scrollTop = stage.scrollHeight; return; }
      try { stage.scrollTo({ top: stage.scrollHeight, behavior: 'smooth' }); }
      catch (e) { stage.scrollTop = stage.scrollHeight; }
    }

    function makeReplyBtn(msgEl) {
      var b = document.createElement('button');
      b.type = 'button';
      b.className = 'reply-btn';
      b.textContent = 'Reply';
      b.setAttribute('aria-label', 'Reply to this message');
      b.addEventListener('click', function () { attachQuote(msgEl); });
      return b;
    }

    function addMessage(opts) {
      var isMe = opts.from === 'me';
      var msg = document.createElement('div');
      msg.className = 'msg ' + (isMe ? 'from-me' : 'from-ai') + (opts.isNew ? ' is-new' : '');
      if (opts.id) msg.dataset.id = opts.id;

      if (isMe) {
        var hint = document.createElement('span');
        hint.className = 'swipe-hint';
        hint.setAttribute('aria-hidden', 'true');
        hint.innerHTML = svgUse('i-reply');
        msg.appendChild(hint);
      }
      if (opts.quote) {
        var q = document.createElement('div');
        q.className = 'msg-quote';
        q.innerHTML = svgUse('i-reply');
        var qs = document.createElement('span');
        qs.textContent = '“' + opts.quote + '”';
        q.appendChild(qs);
        msg.appendChild(q);
      }
      var bubble = document.createElement('div');
      bubble.className = 'bubble ' + (isMe ? 'me is-swipe' : 'ai');
      if (opts.typing) {
        bubble.classList.add('typing');
        bubble.innerHTML = '<i></i><i></i><i></i>';
      } else {
        bubble.textContent = opts.text || '';
      }
      msg.appendChild(bubble);
      if (!opts.typing) msg.appendChild(makeReplyBtn(msg));
      stage.appendChild(msg);
      scrollDown();
      return msg;
    }

    function attachQuote(msgEl) {
      var bubble = $('.bubble', msgEl);
      var text = bubble ? bubble.textContent.trim() : '';
      if (!text) return;
      quote = text;
      quotePreview.textContent = '“' + text + '”';
      quoteChip.hidden = false;
      playChime('pop');
      try { input.focus({ preventScroll: true }); } catch (e) { input.focus(); }
    }
    function clearQuote() {
      quote = null;
      quoteChip.hidden = true;
      quotePreview.textContent = '';
    }
    $('#quoteClear').addEventListener('click', clearQuote);

    function answerFor(text, quoted) {
      var t = text.toLowerCase();
      var a;
      if (t.indexOf('remind') !== -1) a = 'Set for 6:00 PM — I’ll nudge you then.';
      else if (t.indexOf('18%') !== -1 || t.indexOf('percent') !== -1) a = '18% of 240 is 43.2.';
      else if (t.indexOf('good night') !== -1 || t.indexOf('goodnight') !== -1) a = 'Good night. I’ll have the morning brief ready when you are.';
      else if (t.indexOf('news') !== -1 || t.indexOf('summar') !== -1) a = 'Three stories matter today: a transit vote, a storm moving east, and a quiet deal in chips. Want the one-paragraph version?';
      else a = 'Noted. I’ll keep it short: tell me what to handle first, and I’ll take it from there.';
      if (quoted) {
        var shortQ = quoted.length > 28 ? quoted.slice(0, 28).trim() + '…' : quoted;
        a = 'About “' + shortQ + '” — ' + a.charAt(0).toLowerCase() + a.slice(1);
      }
      return a;
    }

    function send(text) {
      var clean = (text || '').replace(/\s+/g, ' ').trim();
      if (!clean) return;
      if (busy) return;
      busy = true;
      var quoted = quote;

      addMessage({ from: 'me', text: clean, quote: quoted, isNew: true });
      clearQuote();
      input.value = '';
      playChime('send');
      setCapsule('Thinking…');

      later(function () { setCapsule('Writing…'); }, 520);

      var typingMsg = null;
      later(function () {
        typingMsg = addMessage({ from: 'ai', typing: true, isNew: true });
      }, 420);

      later(function () {
        setCapsule('Solar');
        var ans = answerFor(clean, quoted);
        if (typingMsg) {
          var bubble = $('.bubble', typingMsg);
          bubble.classList.remove('typing');
          bubble.textContent = ans;
          typingMsg.appendChild(makeReplyBtn(typingMsg));
          typingMsg.classList.remove('is-new');
          void typingMsg.offsetWidth;
          typingMsg.classList.add('is-new');
          scrollDown();
        }
        busy = false;
      }, 1080);
    }

    form.addEventListener('submit', function (e) {
      e.preventDefault();
      send(input.value);
    });
    quick.addEventListener('click', function (e) {
      var chip = e.target.closest('[data-prompt]');
      if (!chip) return;
      send(chip.dataset.prompt);
    });

    // Swipe-to-reply on your own bubbles (pointer events, vertical scroll untouched)
    var drag = null;
    stage.addEventListener('pointerdown', function (e) {
      var bubble = e.target.closest('.bubble.me');
      if (!bubble) return;
      drag = { bubble: bubble, msg: bubble.closest('.msg'), id: e.pointerId, x: e.clientX, y: e.clientY, dx: 0, on: false };
      try { bubble.setPointerCapture(e.pointerId); } catch (err) {}
    });
    stage.addEventListener('pointermove', function (e) {
      if (!drag || e.pointerId !== drag.id) return;
      var dx = e.clientX - drag.x, dy = e.clientY - drag.y;
      if (!drag.on) {
        if (Math.abs(dx) < 8) return;
        if (Math.abs(dy) > Math.abs(dx)) { drag = null; return; }
        drag.on = true;
        drag.msg.classList.add('is-dragging');
        drag.bubble.classList.add('is-dragging');
      }
      // only leftwards pulls, with gentle resistance
      drag.dx = Math.min(0, dx) * (dx < -44 ? 0.92 : 0.5);
      drag.bubble.style.transform = 'translateX(' + drag.dx.toFixed(1) + 'px)';
      if (e.cancelable) e.preventDefault();
    }, { passive: false });
    function endDrag(e) {
      if (!drag || (e && e.pointerId !== undefined && e.pointerId !== drag.id)) return;
      var d = drag;
      drag = null;
      if (d.on && d.dx < -40) attachQuote(d.msg);
      d.bubble.style.transform = '';
      d.bubble.classList.remove('is-dragging');
      d.msg.classList.remove('is-dragging');
    }
    stage.addEventListener('pointerup', endDrag);
    stage.addEventListener('pointercancel', endDrag);

    function resetChat() {
      clearTimers();
      busy = false;
      clearQuote();
      setCapsule('Solar');
      stage.innerHTML = '';
      SEED.forEach(function (m) { addMessage({ from: m.from, text: m.text }); });
      stage.scrollTop = 0;
    }
    resetBtn.addEventListener('click', resetChat);

    resetChat();
  })();

  /* ============================================================
     News numbers + balanced region explorer
     ============================================================ */
  (function news() {
    var statEls = $$('#stats .stat-n');
    var statsWrap = $('#stats');
    var sourcesEl = $('#sources');
    var noteEl = $('#regionNote');
    var regionSeg = $('#regionSeg');
    if (!sourcesEl) return;

    var PALETTE = ['#2F5D62', '#8A3B2E', '#3E4A7A', '#5C6B3B', '#7A4E2D', '#474750'];
    var REGIONS = {
      americas: { label: 'Americas', list: [
        ['R', 'Reuters', 'Business'], ['A', 'The Associated Press', 'World'], ['N', 'NPR', 'Briefing'],
        ['C', 'CBC News', 'Canada'], ['G', 'The Globe and Mail', 'Canada'], ['L', 'La Nación', 'Argentina'] ] },
      europe: { label: 'Europe', list: [
        ['B', 'BBC News', 'World'], ['L', 'Le Monde', 'France'], ['D', 'Der Spiegel', 'Germany'],
        ['E', 'El País', 'Spain'], ['F', 'Frankfurter Allgemeine', 'Germany'], ['G', 'The Guardian', 'UK'] ] },
      me: { label: 'Middle East', list: [
        ['J', 'Al Jazeera', 'World'], ['N', 'The National', 'UAE'], ['H', 'Haaretz', 'Israel'],
        ['A', 'Arab News', 'Saudi Arabia'], ['T', 'The New Arab', 'UK'], ['R', 'Rudaw', 'Iraq'] ] },
      apac: { label: 'Asia-Pacific', list: [
        ['N', 'NHK World', 'Japan'], ['S', 'The Straits Times', 'Singapore'], ['H', 'The Hindu', 'India'],
        ['M', 'The Sydney Morning Herald', 'Australia'], ['S', 'South China Morning Post', 'Hong Kong'], ['J', 'The Japan Times', 'Japan'] ] },
      africa: { label: 'Africa', list: [
        ['A', 'Africanews', 'Pan-African'], ['M', 'Mail & Guardian', 'South Africa'], ['E', 'The EastAfrican', 'Kenya'],
        ['P', 'Premium Times', 'Nigeria'], ['J', 'Jeune Afrique', 'Pan-African'], ['D', 'Daily Maverick', 'South Africa'] ] }
    };
    var regionKeys = Object.keys(REGIONS);

    function renderRegion(key) {
      var r = REGIONS[key];
      sourcesEl.innerHTML = '';
      r.list.forEach(function (item, i) {
        var pill = document.createElement('div');
        pill.className = 'src';
        pill.style.setProperty('--i', i);
        var mono = document.createElement('span');
        mono.className = 'mono';
        mono.style.setProperty('--c', PALETTE[i % PALETTE.length]);
        mono.setAttribute('aria-hidden', 'true');
        mono.textContent = item[0];
        var name = document.createElement('span');
        name.textContent = item[1];
        pill.appendChild(mono);
        pill.appendChild(name);
        pill.title = item[1] + ' · ' + item[2];
        sourcesEl.appendChild(pill);
      });
      noteEl.textContent = r.label + ' · 6 publishers shown of 311 · read in ' + (key === 'americas' ? 'English, Spanish' : key === 'europe' ? 'English, French, German, Spanish' : key === 'me' ? 'Arabic, Hebrew, English' : key === 'apac' ? 'English, Japanese, Chinese' : 'English, French');
    }
    $$('#regionSeg [data-region]').forEach(function (btn) {
      btn.addEventListener('click', function () {
        $$('#regionSeg [data-region]').forEach(function (b) { b.setAttribute('aria-selected', String(b === btn)); });
        regionSeg.style.setProperty('--idx', String(regionKeys.indexOf(btn.dataset.region)));
        renderRegion(btn.dataset.region);
      });
    });
    renderRegion('americas');

    function runCounters() {
      statEls.forEach(function (el) {
        var to = parseInt(el.dataset.to, 10) || 0;
        var suffix = el.dataset.suffix || '';
        if (reduced()) { el.textContent = to.toLocaleString('en-US') + suffix; return; }
        el.textContent = '0' + suffix;
        var t0 = performance.now(), dur = 1100;
        function frame(now) {
          var p = clamp((now - t0) / dur, 0, 1);
          var e = 1 - Math.pow(1 - p, 3);
          el.textContent = Math.round(to * e).toLocaleString('en-US') + suffix;
          if (p < 1) requestAnimationFrame(frame);
        }
        requestAnimationFrame(frame);
      });
    }
    if ('IntersectionObserver' in window && statsWrap) {
      var io = new IntersectionObserver(function (entries) {
        entries.forEach(function (en) {
          if (en.isIntersecting) { io.disconnect(); runCounters(); }
        });
      }, { threshold: 0.3 });
      io.observe(statsWrap);
    } else {
      runCounters();
    }
  })();

  /* ============================================================
     Vision & Files switcher
     ============================================================ */
  (function vision() {
    var stage = $('#vfStage');
    if (!stage) return;
    var caption = $('#vfCaption');
    var COPY = {
      ocr: 'Text lifted from a photo or scan.',
      qr: 'Links and barcodes read in one pass.',
      objects: 'Objects boxed and named as they appear.',
      faces: 'Faces found, counted, and grouped — never named.',
      labels: 'Everyday things described in plain words.',
      pdf: 'Pages, scans, and forms read in order.',
      office: 'Word, slide, and sheet files read in place.',
      table: 'Tables kept as tables — rows, columns, totals.',
      code: '30+ languages, read with their structure intact.',
      zip: 'Archives listed and searched without unpacking.',
      media: 'Audio and video turned into notes with time marks.'
    };
    var groups = [
      { seg: $('#visionSeg'), keys: ['ocr', 'qr', 'objects', 'faces', 'labels'] },
      { seg: $('#filesSeg'), keys: ['pdf', 'office', 'table', 'code', 'zip', 'media'] }
    ];
    function show(key) {
      $$('.scene', stage).forEach(function (s) { s.classList.toggle('is-on', s.dataset.scene === key); });
      caption.textContent = COPY[key] || '';
      groups.forEach(function (g) {
        var idx = g.keys.indexOf(key);
        g.seg.classList.toggle('is-idle', idx === -1);
        $$('button', g.seg).forEach(function (b, i) {
          var on = i === idx;
          b.setAttribute('aria-selected', String(on));
          b.tabIndex = on || idx === -1 ? 0 : -1;
        });
        if (idx !== -1) g.seg.style.setProperty('--idx', String(idx));
      });
    }
    groups.forEach(function (g) {
      $$('button', g.seg).forEach(function (b) {
        b.addEventListener('click', function () { show(b.dataset.scene); });
      });
    });
    show('ocr');
  })();

  /* ============================================================
     Bottom sheet + permission demo
     ============================================================ */
  var sheetEl = $('#sheet'), scrimEl = $('#sheetScrim');
  var sheetTitle = $('#sheetTitle'), sheetBody = $('#sheetBody'), sheetClose = $('#sheetClose');
  var lastFocus = null;
  var sheetOpen = false;
  function fillSheet(cfg) {
    sheetTitle.textContent = cfg.title;
    sheetBody.innerHTML = '';
    cfg.items.forEach(function (it) {
      var row;
      if (it.icon) {
        row = document.createElement('button');
        row.type = 'button';
        row.className = 'sheet-item';
        row.addEventListener('click', function () { closeSheet(); });
      } else {
        row = document.createElement('div');
        row.className = 'sheet-item';
      }
      var tile = document.createElement('span');
      if (it.mono) {
        tile.className = 'mono';
        tile.style.setProperty('--c', it.color || '#474750');
        tile.textContent = it.mono;
      } else {
        tile.className = 'mono alt';
        tile.innerHTML = svgUse('i-' + it.icon, 'ic');
      }
      tile.setAttribute('aria-hidden', 'true');
      var main = document.createElement('span');
      main.className = 'si-main';
      var b = document.createElement('b'); b.textContent = it.name;
      var sm = document.createElement('small'); sm.textContent = it.sub || '';
      main.appendChild(b); main.appendChild(sm);
      row.appendChild(tile); row.appendChild(main);
      if (it.tag) {
        var tag = document.createElement('span');
        tag.className = 'si-tag';
        tag.textContent = it.tag;
        row.appendChild(tag);
      }
      sheetBody.appendChild(row);
    });
  }
  function openSheet(cfg) {
    lastFocus = document.activeElement;
    fillSheet(cfg);
    sheetEl.hidden = false;
    scrimEl.hidden = false;
    requestAnimationFrame(function () {
      sheetEl.classList.add('is-open');
      scrimEl.classList.add('is-open');
    });
    document.documentElement.classList.add('no-scroll');
    sheetOpen = true;
    try { sheetClose.focus({ preventScroll: true }); } catch (e) { sheetClose.focus(); }
  }
  function closeSheet() {
    if (!sheetOpen) return;
    sheetOpen = false;
    sheetEl.classList.remove('is-open');
    scrimEl.classList.remove('is-open');
    document.documentElement.classList.remove('no-scroll');
    setTimeout(function () {
      sheetEl.hidden = true;
      scrimEl.hidden = true;
    }, 360);
    if (lastFocus && lastFocus.focus) { try { lastFocus.focus({ preventScroll: true }); } catch (e) {} }
  }
  if (sheetEl) {
    sheetClose.addEventListener('click', closeSheet);
    scrimEl.addEventListener('click', closeSheet);
    document.addEventListener('keydown', function (e) {
      if (!sheetOpen) return;
      if (e.key === 'Escape') { closeSheet(); return; }
      if (e.key === 'Tab') {
        var f = $$('button, [href], input, [tabindex]:not([tabindex="-1"])', sheetEl).filter(function (el) { return !el.disabled && el.offsetParent !== null; });
        if (!f.length) return;
        var first = f[0], last = f[f.length - 1];
        if (e.shiftKey && document.activeElement === first) { e.preventDefault(); last.focus(); }
        else if (!e.shiftKey && document.activeElement === last) { e.preventDefault(); first.focus(); }
      }
    });
  }

  var SOURCES_SHEET = {
    title: 'Sources · 4',
    items: [
      { mono: 'R', color: '#2F5D62', name: 'Reuters', sub: 'Morning briefing · world', tag: 'Page read' },
      { mono: 'A', color: '#8A3B2E', name: 'The Associated Press', sub: 'Transit vote · politics', tag: 'Page read' },
      { mono: 'B', color: '#3E4A7A', name: 'BBC News', sub: 'Storm track · weather', tag: 'Page read' },
      { mono: 'G', color: '#5C6B3B', name: 'The Guardian', sub: 'Chip deal · business', tag: 'Page read' }
    ]
  };
  var NOTE_SHEET = {
    title: 'Quick note',
    items: [
      { icon: 'copy', name: 'Copy summary', sub: 'Paste it anywhere' },
      { icon: 'notes', name: 'Save to notes', sub: 'Kept in your workspace' },
      { icon: 'share', name: 'Share', sub: 'Send as a link' }
    ]
  };

  (function permission() {
    var log = $('#permLog');
    if (!log) return;
    var actions = $('#permActions'), resetBtn = $('#permReset'), title = $('#permTitle');
    var timers = [];
    function clearTimers() { timers.forEach(clearTimeout); timers = []; }
    function addLog(text, icon, kind) {
      var li = document.createElement('li');
      if (kind) li.className = kind;
      var ic = document.createElement('span');
      ic.className = 'log-ic';
      ic.innerHTML = svgUse('i-' + icon);
      var span = document.createElement('span');
      span.textContent = text;
      li.appendChild(ic); li.appendChild(span);
      log.appendChild(li);
    }
    function reset() {
      clearTimers();
      log.innerHTML = '';
      actions.hidden = false;
      resetBtn.hidden = true;
      title.textContent = 'Open and read this page?';
    }
    $('#permAllow').addEventListener('click', function () {
      clearTimers();
      actions.hidden = true;
      resetBtn.hidden = false;
      title.textContent = 'Reading — just this once';
      addLog('Permission granted · this once', 'check');
      timers.push(setTimeout(function () { addLog('Opening news.example', 'globe'); }, 380));
      timers.push(setTimeout(function () { addLog('Reading · 3 pages', 'doc'); }, 800));
      timers.push(setTimeout(function () {
        addLog('Done — answer ready, with 4 sources', 'check', 'is-final');
        title.textContent = 'Done. Here’s what I read.';
        playChime('complete');
      }, 1240));
    });
    $('#permDeny').addEventListener('click', function () {
      clearTimers();
      actions.hidden = true;
      resetBtn.hidden = false;
      title.textContent = 'Stopped. Nothing was sent.';
      addLog('Denied — nothing was opened or sent', 'close', 'is-deny');
      playChime('toggle');
    });
    resetBtn.addEventListener('click', reset);
    $('#openSources').addEventListener('click', function () { openSheet(SOURCES_SHEET); });
  })();

  var sheetDemoBtn = $('#openSheetDemo');
  if (sheetDemoBtn) sheetDemoBtn.addEventListener('click', function () { openSheet(NOTE_SHEET); });

  /* ============================================================
     Privacy & Memory Studio
     ============================================================ */
  (function privacy() {
    var preview = $('#privacyPreview');
    if (!preview) return;
    var state = { memory: true, anon: false, lock: false, https: true, safe: true };
    var rowsEl = $('#pvRows'), titleEl = $('#pvTitle'), subEl = $('#pvSub'), iconEl = $('#pvIcon');

    function render() {
      var anon = state.anon;
      preview.classList.toggle('is-anon', anon);
      iconEl.innerHTML = anon ? svgUse('i-ghost', 'ic') : '<svg><use href="#ic-mark"/></svg>';
      titleEl.textContent = anon ? 'Anonymous mode' : (state.memory ? 'Solar · Standard' : 'Solar · Fresh start');
      if (anon) subEl.textContent = 'Messages kept in memory only';
      else subEl.textContent = (state.memory ? 'Memory on' : 'Memory off') + ' · ' + (state.https ? 'safer links on' : 'links open as written');

      var rows = [];
      if (anon) rows.push(['ghost', 'Anonymous chat mode is active', 'Nothing is saved — everything ends with this chat.']);
      if (state.memory && !anon) rows.push(['bookmark', 'Remembers', 'your name, and how you like replies.']);
      if (!state.memory && !anon) rows.push(['notes', 'Starts fresh', 'nothing carries over between chats.']);
      if (state.lock) rows.push(['lock', 'App Lock on', 'asks for your code when the app opens.']);
      if (state.https) rows.push(['shield', 'Strict HTTPS on', 'unencrypted links are upgraded or blocked.']);
      else rows.push(['shield', 'Strict HTTPS off', 'links open as written.']);
      if (state.safe) rows.push(['shieldLock', 'Safe Browsing on', 'known bad sites flagged before loading.']);
      else rows.push(['shieldLock', 'Safe Browsing off', 'sites are not checked first.']);

      rowsEl.innerHTML = '';
      if (!rows.length) {
        var empty = document.createElement('div');
        empty.className = 'pv-empty';
        empty.textContent = 'Default privacy — nothing extra is on.';
        rowsEl.appendChild(empty);
        return;
      }
      rows.forEach(function (r) {
        var row = document.createElement('div');
        row.className = 'pv-row';
        row.innerHTML = svgUse('i-' + r[0]);
        var txt = document.createElement('div');
        var b = document.createElement('b'); b.textContent = r[1];
        var s = document.createElement('span'); s.textContent = ' ' + r[2];
        txt.appendChild(b); txt.appendChild(s);
        row.appendChild(txt);
        rowsEl.appendChild(row);
      });
    }
    $$('#privacyList .switch').forEach(function (sw) {
      sw.addEventListener('click', function () {
        var key = sw.dataset.key;
        var next = sw.getAttribute('aria-checked') !== 'true';
        sw.setAttribute('aria-checked', String(next));
        state[key] = next;
        render();
        playChime('toggle');
      });
    });
    render();
  })();

  /* ============================================================
     Voice & task sounds
     ============================================================ */
  (function sound() {
    var master = $('#sndMaster');
    if (master) {
      master.addEventListener('click', function () {
        soundsOn = master.getAttribute('aria-checked') !== 'true';
        master.setAttribute('aria-checked', String(soundsOn));
        if (soundsOn) playChime('toggle');
      });
    }
    $$('#sndGrid .snd').forEach(function (btn) {
      btn.addEventListener('click', function () {
        playChime(btn.dataset.snd);
        btn.classList.remove('is-ringing');
        void btn.offsetWidth;
        btn.classList.add('is-ringing');
        setTimeout(function () { btn.classList.remove('is-ringing'); }, 460);
      });
    });

    var readBtn = $('#readBtn'), eq = $('#eq'), readText = $('#readText'), hint = $('#voiceHint');
    if (!readBtn) return;
    var speaking = false, fallback = 0, startedAt = 0;
    var HINT_DEFAULT = 'Uses the English voice already on your device.';
    function setReadUI(on) {
      speaking = on;
      eq.classList.toggle('is-live', on);
      readBtn.innerHTML = on
        ? svgUse('i-stop') + '<span>Stop</span>'
        : svgUse('i-sound') + '<span>Read aloud</span>';
    }
    function stopRead() {
      clearTimeout(fallback);
      try { if (window.speechSynthesis) window.speechSynthesis.cancel(); } catch (e) {}
      setReadUI(false);
      hint.textContent = HINT_DEFAULT;
    }
    function speechEnded(errored) {
      // If the voice could not start at all, keep the equalizer going as a short preview
      // instead of flipping the button back before anyone can see it.
      if (errored && speaking && performance.now() - startedAt < 600) {
        clearTimeout(fallback);
        hint.textContent = 'Read-aloud preview — no English voice is available here.';
        fallback = setTimeout(stopRead, 2400);
        return;
      }
      if (speaking) stopRead();
    }
    function startRead() {
      var text = readText.textContent.replace(/[“”]/g, '');
      startedAt = performance.now();
      setReadUI(true);
      hint.textContent = 'Speaking…';
      var synth = window.speechSynthesis;
      if (!synth || typeof window.SpeechSynthesisUtterance === 'undefined') {
        hint.textContent = 'Read-aloud preview — this browser has no speech voice.';
        fallback = setTimeout(stopRead, 2400);
        return;
      }
      try {
        synth.cancel();
        var u = new window.SpeechSynthesisUtterance(text);
        u.lang = 'en-US';
        u.rate = 0.98;
        u.pitch = 1;
        u.onend = function () { speechEnded(false); };
        u.onerror = function () { speechEnded(true); };
        synth.speak(u);
        fallback = setTimeout(function () { if (speaking) stopRead(); }, Math.min(16000, 2500 + text.length * 70));
      } catch (e) {
        hint.textContent = 'Read-aloud preview — speech could not start here.';
        fallback = setTimeout(stopRead, 2400);
      }
    }
    readBtn.addEventListener('click', function () {
      if (speaking) stopRead(); else startRead();
    });
  })();

  /* ============================================================
     Motion playground: light/dark split + spring
     ============================================================ */
  (function splitDemo() {
    var demo = $('#splitDemo');
    if (!demo) return;
    var handle = $('#splitHandle');
    var light = $('#splitLight'), dark = $('#splitDark');
    var tpl = document.getElementById('miniTpl');
    if (tpl && light && dark) {
      light.appendChild(tpl.content.cloneNode(true));
      dark.appendChild(tpl.content.cloneNode(true));
    }
    var value = 50;
    function setSplit(v) {
      value = clamp(v, 4, 96);
      demo.style.setProperty('--split', value.toFixed(1));
      handle.setAttribute('aria-valuenow', String(Math.round(value)));
      handle.setAttribute('aria-valuetext', Math.round(value) + '% light, ' + Math.round(100 - value) + '% dark');
    }
    function fromEvent(e) {
      var r = demo.getBoundingClientRect();
      setSplit(((e.clientX - r.left) / r.width) * 100);
    }
    var pid = null, dragOn = false, startX = 0, onHandle = false;
    demo.addEventListener('pointerdown', function (e) {
      if (e.button !== undefined && e.button !== 0) return;
      pid = e.pointerId;
      startX = e.clientX;
      onHandle = !!(e.target.closest && e.target.closest('#splitHandle'));
      dragOn = false;
      try { demo.setPointerCapture(pid); } catch (err) {}
      if (onHandle) { dragOn = true; fromEvent(e); }
    });
    demo.addEventListener('pointermove', function (e) {
      if (pid === null || e.pointerId !== pid) return;
      if (!dragOn) {
        if (Math.abs(e.clientX - startX) < 6) return;
        dragOn = true;
      }
      fromEvent(e);
      if (e.cancelable) e.preventDefault();
    });
    demo.addEventListener('pointerup', function (e) {
      if (pid === null || e.pointerId !== pid) return;
      if (!dragOn && !onHandle) fromEvent(e); // a simple tap places the seam
      pid = null; dragOn = false; onHandle = false;
    });
    demo.addEventListener('pointercancel', function () { pid = null; dragOn = false; onHandle = false; });
    handle.addEventListener('keydown', function (e) {
      if (e.key === 'ArrowLeft') { setSplit(value - 4); e.preventDefault(); }
      else if (e.key === 'ArrowRight') { setSplit(value + 4); e.preventDefault(); }
      else if (e.key === 'Home') { setSplit(4); e.preventDefault(); }
      else if (e.key === 'End') { setSplit(96); e.preventDefault(); }
    });
    setSplit(50);
  })();

  (function springDemo() {
    var track = $('#springTrack');
    if (!track) return;
    var block = $('#springBlock');
    var go = $('#springGo'), back = $('#springBack');
    var stiff = $('#stiff'), damp = $('#damp');
    var stiffVal = $('#stiffVal'), dampVal = $('#dampVal');
    var readout = $('#springState'), note = $('#springNote');
    var NOTE_DEFAULT = 'Stiffness and damping drive a live spring — the readout shows how long it takes to settle.';

    var sp = { x: 0, v: 0, target: 0, k: 180, c: 20, atEnd: false, raf: 0, t0: 0, last: 0, moving: false };
    function maxTravel() { return Math.max(0, track.clientWidth - block.offsetWidth - 16); }
    function fit() { return clamp(sp.x, 0, maxTravel()); }
    function paint() { block.style.transform = 'translate3d(' + fit().toFixed(2) + 'px,0,0)'; }
    function labelKind() {
      var z = sp.c / (2 * Math.sqrt(sp.k));
      return z < 0.72 ? 'Bouncy' : z < 1.05 ? 'Balanced' : 'Crisp';
    }
    function paintLabel(extra) { readout.textContent = labelKind() + (extra ? ' · ' + extra : ''); }
    function stop() { if (sp.raf) cancelAnimationFrame(sp.raf); sp.raf = 0; sp.moving = false; }

    function frame(ts) {
      if (!sp.moving) return;
      if (!sp.last) sp.last = ts;
      var dt = Math.min(0.034, (ts - sp.last) / 1000);
      sp.last = ts;
      if (dt <= 0) { sp.raf = requestAnimationFrame(frame); return; }
      var n = Math.max(1, Math.ceil(dt / (1 / 180)));
      var h = dt / n;
      for (var i = 0; i < n; i++) {
        var a = -sp.k * (sp.x - sp.target) - sp.c * sp.v;
        sp.v += a * h;
        sp.x += sp.v * h;
      }
      paint();
      if (Math.abs(sp.x - sp.target) < 0.15 && Math.abs(sp.v) < 0.6) {
        sp.x = sp.target; sp.v = 0;
        paint();
        var secs = (ts - sp.t0) / 1000;
        paintLabel('settles in ' + secs.toFixed(2) + ' s');
        sp.moving = false; sp.raf = 0;
        return;
      }
      sp.raf = requestAnimationFrame(frame);
    }
    function run() {
      stop();
      sp.t0 = performance.now(); sp.last = 0;
      if (reduced()) {
        sp.x = sp.target; sp.v = 0; paint();
        paintLabel('instant · reduced motion');
        return;
      }
      sp.moving = true;
      sp.raf = requestAnimationFrame(frame);
    }

    go.addEventListener('click', function () {
      var max = maxTravel();
      sp.atEnd = !sp.atEnd;
      sp.target = sp.atEnd ? max : 0;
      note.textContent = NOTE_DEFAULT;
      run();
    });
    back.addEventListener('click', function () {
      sp.atEnd = false;
      sp.target = 0;
      run();
    });
    function syncSliders() {
      sp.k = parseInt(stiff.value, 10);
      sp.c = parseInt(damp.value, 10);
      stiffVal.textContent = String(sp.k);
      dampVal.textContent = String(sp.c);
      paintLabel('');
    }
    stiff.addEventListener('input', syncSliders);
    damp.addEventListener('input', syncSliders);

    window.addEventListener('resize', function () {
      if (!sp.moving) {
        if (sp.atEnd) { sp.x = maxTravel(); sp.target = sp.x; paint(); }
        else paint();
      }
    });
    syncSliders();
    paint();
  })();

  /* ============================================================
     Ledger widgets
     ============================================================ */
  (function ledger() {
    // Rotating greeting
    var greet = $('#greetMini');
    if (greet) {
      var greetings = ['Good morning.', 'Good afternoon.', 'Good evening.', 'Good night.'];
      var gi = (new Date().getHours() < 12 ? 0 : new Date().getHours() < 17 ? 1 : new Date().getHours() < 21 ? 2 : 3);
      greet.textContent = greetings[gi];
      setInterval(function () {
        greet.classList.add('is-off');
        setTimeout(function () {
          gi = (gi + 1) % greetings.length;
          greet.textContent = greetings[gi];
          greet.classList.remove('is-off');
        }, 220);
      }, 3000);
    }

    // Daily usage meter
    var usageNow = $('#usageNow'), usagePct = $('#usagePct'), usageFill = $('#usageFill'), usageBar = $('#usageBar'), usageSpend = $('#usageSpend'), usageReset = $('#usageReset');
    if (usageFill) {
      var used = 620, LIMIT = 1000, COST = 18;
      function paintUsage() {
        var pct = Math.round(used / LIMIT * 100);
        usageNow.textContent = used.toLocaleString('en-US');
        usagePct.textContent = pct + '%';
        usageFill.style.width = pct + '%';
        usageBar.setAttribute('aria-valuenow', String(used));
        if (used >= LIMIT) {
          usageReset.textContent = 'Limit reached · resets 4 AM';
          usageSpend.disabled = true;
          usageSpend.textContent = 'Limit reached';
        }
      }
      paintUsage();
      usageFill.style.width = '0%';
      if ('IntersectionObserver' in window) {
        var ioU = new IntersectionObserver(function (entries) {
          entries.forEach(function (en) { if (en.isIntersecting) { ioU.disconnect(); usageFill.style.width = Math.round(used / LIMIT * 100) + '%'; } });
        }, { threshold: 0.4 });
        ioU.observe(usageFill);
      } else {
        usageFill.style.width = Math.round(used / LIMIT * 100) + '%';
      }
      usageSpend.addEventListener('click', function () {
        if (used >= LIMIT) return;
        used = Math.min(LIMIT, used + COST);
        paintUsage();
        if (used >= LIMIT) playChime('complete'); else playChime('toggle');
      });
    }

    // SVG redraw
    var drawBox = $('#drawBox'), drawReplay = $('#drawReplay');
    if (drawBox && drawReplay) {
      drawReplay.addEventListener('click', function () {
        drawBox.classList.remove('replay');
        void drawBox.getBoundingClientRect();
        drawBox.classList.add('replay');
      });
    }

    // Ideas & tasks
    $$('.task').forEach(function (task) {
      var chk = $('.tcheck', task);
      var label = $('.lbl', task).textContent;
      chk.addEventListener('click', function () {
        var on = chk.getAttribute('aria-pressed') !== 'true';
        chk.setAttribute('aria-pressed', String(on));
        task.classList.toggle('is-done', on);
        chk.setAttribute('aria-label', 'Mark “' + label + '” as ' + (on ? 'not done' : 'done'));
        playChime(on ? 'complete' : 'toggle');
      });
    });

    // Call screening
    var callBox = $('#callBox');
    if (callBox) {
      var callQ = $('#callQ'), callBtns = $('#callBtns');
      var QUESTION = 'Do you want me to answer?';
      callBox.addEventListener('click', function (e) {
        var btn = e.target.closest('[data-call]');
        if (!btn) return;
        var action = btn.dataset.call;
        if (action === 'reset') {
          callQ.textContent = QUESTION;
          callBtns.innerHTML = '<button class="btn primary small" type="button" data-call="answer">Answer</button><button class="btn ghost small" type="button" data-call="decline">Decline</button>';
          return;
        }
        if (action === 'answer') {
          callQ.textContent = 'Answered — Solar is screening and will share a summary.';
          playChime('complete');
        } else {
          callQ.textContent = 'Declined — Solar will say you’ll call back.';
          playChime('pop');
        }
        callBtns.innerHTML = '<button class="btn ghost small" type="button" data-call="reset">Reset</button>';
      });
    }

    // 44 connector switches
    var connGrid = $('#connGrid'), connFoot = $('#connFoot');
    if (connGrid) {
      var ON = 12, TOTAL = 44;
      for (var i = 0; i < TOTAL; i++) {
        var b = document.createElement('button');
        b.type = 'button';
        b.className = 'csw';
        b.setAttribute('aria-pressed', String(i < ON));
        b.setAttribute('aria-label', 'Connector ' + (i + 1));
        b.title = 'Connector ' + (i + 1);
        connGrid.appendChild(b);
      }
      function paintConn() {
        var on = $$('.csw[aria-pressed="true"]', connGrid).length;
        connFoot.textContent = on + ' of ' + TOTAL + ' on';
      }
      connGrid.addEventListener('click', function (e) {
        var sw = e.target.closest('.csw');
        if (!sw) return;
        sw.setAttribute('aria-pressed', String(sw.getAttribute('aria-pressed') !== 'true'));
        paintConn();
        playChime('toggle');
      });
      paintConn();
    }
  })();

  // First spy pass
  updateSpy();
})();
