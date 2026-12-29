// Solar ChromeOS 1.0.0 — first-visit welcome onboarding (4 steps; mobile = exact Android 3.4.7 WelcomeScreen.kt pure-white text-only copy, desktop Windows-style), fully localized.
// 6.7.0 — Android 3.4.7 WelcomeScreen motion: a persistent skeleton whose step text slides with a
// 56 px horizontal parallax + alpha fade (280 ms FastOutSlowIn) and whose pill dot animates its
// width 20 px ↔ 7 px with a Snappy spring (CSS transition); reduced motion snaps instantly.
window.Solar = window.Solar || {}; Solar.Views = Solar.Views || {};

(function () {
  var U = Solar.U;
  var idx = 0;
  var lastDir = 0;

  var DESKTOP_STEPS = [
    { id: 'meet-solar', kicker: 'welcome.kickerWeb', title: 'welcome.meetTitle', sub: 'welcome.meetSub', bullets: [], pose: 'wave' },
    { id: 'every-screen', kicker: 'welcome.kickerScreens', title: 'welcome.screensTitle', sub: 'welcome.screensSub', bullets: ['welcome.screensB1', 'welcome.screensB2', 'welcome.screensB3'], pose: null },
    { id: 'smart-fast', kicker: 'welcome.kickerSmart', title: 'welcome.smartTitle', sub: 'welcome.smartSub', bullets: ['welcome.smartB1', 'welcome.smartB2', 'welcome.smartB3'], pose: null },
    { id: 'private-yours', kicker: 'welcome.kickerPrivate', title: 'welcome.privateTitle', sub: 'welcome.privateSub', bullets: ['welcome.privateB1', 'welcome.privateB2', 'welcome.privateB3'], pose: null }
  ];

  // Exact Solar for Android 3.4.7 welcomePages copy (WelcomeContent.kt, WELCOME_VERSION = 5)
  var MOBILE_STEPS = [
    { title: 'welcome.meetTitle', sub: 'welcome.mMeetSub' },
    { title: 'welcome.mLiveTitle', sub: 'welcome.mLiveSub' },
    { title: 'welcome.mHomeTitle', sub: 'welcome.mHomeSub' },
    { title: 'welcome.mTabsTitle', sub: 'welcome.mTabsSub' }
  ];

  function isMobile() { return document.body.dataset.layout !== 'desktop'; }
  function reduce() { return !!(Solar.App && Solar.App.reducedMotion && Solar.App.reducedMotion()); }
  function stepsFor() { return isMobile() ? MOBILE_STEPS : DESKTOP_STEPS; }

  function bodyHtml(s, mobile) {
    var html = '';
    if (!mobile) {
      html += '<div class="w-char">' + (s.pose ? '<img src="' + Solar.pose(s.pose) + '" alt="Solar" style="width:100%;height:100%;object-fit:cover;background:#FFF4EF"/>' : '<div style="width:100%;height:100%;background:linear-gradient(135deg,#FF8364,#FF6D4D);display:flex;align-items:center;justify-content:center"><img src="' + Solar.asset('app') + '" alt="Solar" style="width:78%;height:78%;border-radius:22px"/></div>') + '</div>';
      html += '<div class="w-kicker">' + U.esc(U.t(s.kicker)) + '</div>';
    }
    html += '<div class="w-title">' + U.esc(U.t(s.title)) + '</div>';
    html += '<div class="w-sub">' + U.esc(U.t(s.sub)) + '</div>';
    if (!mobile && s.bullets && s.bullets.length) {
      html += '<ul class="w-bullets">' + s.bullets.map(function (b) { return '<li><i></i>' + U.esc(U.t(b)) + '</li>'; }).join('') + '</ul>';
    }
    return html;
  }

  function mount() {
    var root = document.getElementById('welcome-root');
    var mobile = isMobile();
    var steps = stepsFor();
    root.innerHTML = '<div class="welcome" id="welcome-screen">' +
      (mobile ? '' : '<div class="w-top"><div class="w-brand"><img src="' + Solar.asset('app') + '" alt=""/><span>Solar</span></div><div class="w-step" id="w-step"></div></div>') +
      '<div class="w-body" id="w-body"></div>' +
      '<div class="w-foot">' +
        '<div class="w-dots" id="w-dots">' + steps.map(function () { return '<i></i>'; }).join('') + '</div>' +
        '<div class="w-actions">' +
          (mobile ? '' : '<button class="w-btn close" type="button" data-w="close">' + U.esc(U.t('welcome.close')) + '</button>') +
          '<button class="w-btn ' + (mobile ? 'next' : 'continue') + '" type="button" data-w="next" id="w-next"></button>' +
        '</div>' +
      '</div>' +
    '</div>';
  }

  function paint(dir) {
    var root = document.getElementById('welcome-root');
    if (!root) return;
    var mobile = isMobile();
    var steps = stepsFor();
    var s = steps[idx];
    var last = idx === steps.length - 1;
    var body = root.querySelector('#w-body');
    if (!body) { mount(); body = root.querySelector('#w-body'); }
    body.innerHTML = bodyHtml(s, mobile);
    var cls = dir > 0 ? 'w-in-next' : (dir < 0 ? 'w-in-prev' : '');
    body.classList.remove('w-in-next', 'w-in-prev');
    if (cls && !reduce()) { void body.offsetWidth; body.classList.add(cls); }
    var dots = root.querySelectorAll('#w-dots i');
    for (var i = 0; i < dots.length; i++) dots[i].classList.toggle('on', i === idx);
    var nextBtn = root.querySelector('#w-next');
    if (nextBtn) {
      var arrow = (Solar.I18n && Solar.I18n.isRtl()) ? '  \u2190' : '  \u2192';
      nextBtn.textContent = mobile ? (last ? U.t('welcome.getStarted') : U.t('welcome.next') + arrow) : (last ? U.t('welcome.getStarted') + ' \u2192' : U.t('welcome.continue') + ' \u2192');
    }
    var stepEl = root.querySelector('#w-step');
    if (stepEl) stepEl.textContent = (idx + 1) + ' / ' + steps.length;
  }

  function render() {
    if (!document.getElementById('welcome-screen')) mount();
    paint(lastDir);
  }

  function finish() {
    Solar.Store.state.welcomed = true;
    Solar.Store.save();
    var root = document.getElementById('welcome-root');
    if (root) root.innerHTML = '';
    window.removeEventListener('keydown', onKey);
  }

  function next() {
    var steps = stepsFor();
    if (idx >= steps.length - 1) { finish(); return; }
    idx++;
    lastDir = 1;
    paint(1);
  }

  function onKey(e) {
    if (e.key === 'Escape') finish();
    if (e.key === 'Enter' || e.key === 'ArrowRight') next();
  }

  var W = {
    open: function () {
      idx = 0;
      lastDir = 0;
      mount();
      paint(0);
      window.addEventListener('keydown', onKey);
    },
    close: finish,
    isOpen: function () { return !!document.getElementById('welcome-screen'); }
  };

  document.addEventListener('click', function (e) {
    var b = e.target.closest && e.target.closest('[data-w]');
    if (!b) return;
    if (b.dataset.w === 'next') next();
    else if (b.dataset.w === 'close') finish();
  });

  Solar.Views.welcome = W;
})();
