// Solar ChromeOS 1.0.0 — Settings: ChromeOS Material You category list (11 categories);
// mobile (< 900 px) = exact Solar for Android 3.4.7 Settings (Daily usage limit card + four grouped
// 22 dp cards: Connections & channels · App & security · Shopping & wallet · Data & support, and
// full-screen foggy-header sub-pages with 22 dp SysCards and 64×28 pill switches).
// 7.0.0 — English-only UI; ZERO language-change controls: every string is English and speech locale is always en-US.
window.Solar = window.Solar || {}; Solar.Views = Solar.Views || {};

(function () {
  var U = Solar.U, S = Solar.Store;
  var V = {};
  var rootEl = null;
  var page = 'appearance';
  var deferredInstall = null;

  function T(key, vars) { return U.t(key, vars); }

  window.addEventListener('beforeinstallprompt', function (e) { e.preventDefault(); deferredInstall = e; });

  var PAGES = [
    { key: 'appearance', labelKey: 'set.appearance', icon: 'i-sun' },
    { key: 'agent', labelKey: 'set.agent', icon: 'i-bolt' },
    { key: 'device', labelKey: 'set.device', icon: 'i-devices' },
    { key: 'browser', labelKey: 'set.browser', icon: 'i-globe' },
    { key: 'voice', labelKey: 'set.voiceAudio', icon: 'i-sound' },
    { key: 'history', labelKey: 'set.chatHistory', icon: 'i-clock' },
    { key: 'memory', labelKey: 'set.memory', icon: 'i-shield' },
    { key: 'connectors', labelKey: 'set.connectors', icon: 'i-plug' },
    { key: 'privacy', labelKey: 'set.privacySec', icon: 'i-lock' },
    { key: 'data', labelKey: 'set.dataBackup', icon: 'i-data' },
    { key: 'about', labelKey: 'set.aboutSolar', icon: 'i-info' }
  ];

  var CONNECTORS = [
    { key: 'weather' },
    { key: 'stocks' },
    { key: 'fx' },
    { key: 'news' },
    { key: 'search' },
    { key: 'image' },
    { key: 'voice' },
    { key: 'coding' }
  ];

  var AGENT_TOOLS = [
    { key: 'tasks' },
    { key: 'memory' },
    { key: 'weather' },
    { key: 'market' },
    { key: 'news' },
    { key: 'search' },
    { key: 'image' },
    { key: 'coding' },
    { key: 'files' }
  ];

  function sw(path) {
    var v = !!getPath('settings.' + path);
    return '<button class="switch ' + (v ? 'on' : '') + '" type="button" role="switch" aria-checked="' + (v ? 'true' : 'false') + '" data-switch="settings.' + path + '" aria-label="' + U.esc(T('set.toggle')) + '"></button>';
  }
  function swAnon() {
    var v = !!S.state.anonymous;
    return '<button class="switch ' + (v ? 'on' : '') + '" type="button" role="switch" aria-checked="' + (v ? 'true' : 'false') + '" data-act="set-anon" aria-label="' + U.esc(T('set.anonChat')) + '"></button>';
  }
  function swConn(key) {
    var v = S.state.settings.connectors[key] !== false;
    return '<button class="switch ' + (v ? 'on' : '') + '" type="button" role="switch" aria-checked="' + (v ? 'true' : 'false') + '" data-switch="settings.connectors.' + key + '" aria-label="' + U.esc(T('set.toggleConnector')) + '"></button>';
  }

  function getPath(path) {
    var parts = path.split('.'), cur = S.state;
    for (var i = 0; i < parts.length; i++) { if (cur == null) return undefined; cur = cur[parts[i]]; }
    return cur;
  }
  function setPath(path, value) {
    var parts = path.split('.'), cur = S.state;
    for (var i = 0; i < parts.length - 1; i++) { if (cur[parts[i]] == null) cur[parts[i]] = {}; cur = cur[parts[i]]; }
    cur[parts[parts.length - 1]] = value;
    S.save();
  }

  function section(title, sub, rowsHtml) {
    return '<div class="set-section"><div class="set-sec-title">' + U.esc(title) + '</div>' + (sub ? '<div class="set-sec-sub">' + U.esc(sub) + '</div>' : '') + rowsHtml + '</div>';
  }
  function row(title, sub, control) {
    return '<div class="set-row"><div class="set-row-txt"><div class="set-row-title">' + U.esc(title) + '</div>' + (sub ? '<div class="set-row-sub">' + U.esc(sub) + '</div>' : '') + '</div><div class="set-row-control">' + control + '</div></div>';
  }

  function segTheme() {
    var t = S.state.theme || 'system';
    return '<div class="seg" data-seg="theme">' +
      [['light', 'set.light'], ['dark', 'set.dark'], ['system', 'set.system']].map(function (x) {
        return '<button type="button" class="' + (t === x[0] ? 'on' : '') + '" data-set-theme="' + x[0] + '">' + U.esc(T(x[1])) + '</button>';
      }).join('') + '</div>';
  }

  function browserName() {
    var ua = navigator.userAgent || '';
    return /Edg\//.test(ua) ? 'Microsoft Edge' : /OPR\//.test(ua) ? 'Opera' : /Chrome\//.test(ua) ? 'Chrome' : /Safari\//.test(ua) ? 'Safari' : /Firefox\//.test(ua) ? 'Firefox' : T('set.browser');
  }
  function deviceCells() {
    var standalone = window.matchMedia('(display-mode: standalone)').matches || navigator.standalone;
    return [
      [T('set.platform'), navigator.platform || T('set.deviceWord')],
      [T('set.browser'), browserName()],
      [T('set.screen'), window.screen.width + ' × ' + window.screen.height],
      [T('set.viewport'), window.innerWidth + ' × ' + window.innerHeight],
      [T('set.language'), T('set.english')],
      [T('set.timezone'), (Intl.DateTimeFormat().resolvedOptions().timeZone || T('set.local'))],
      [T('set.connection'), navigator.onLine ? T('set.online') : T('set.offline')],
      [T('set.installedApp'), standalone ? T('set.yesStandalone') : T('set.noBrowser')],
      [T('set.serviceWorker'), ('serviceWorker' in navigator) ? T('set.supported') : T('set.notSupported')],
      [T('set.storageUsed'), storageSize()]
    ];
  }

  function pageHtml() {
    var st = S.state.settings;
    if (page === 'appearance') {
      return section(T('set.appearance'), T('set.appearanceSub'),
        row(T('set.theme'), T('set.themeSub'), segTheme()) +
        row(T('set.reduceMotion'), T('set.reduceMotionSub'), sw('reduceMotion')) +
        row(T('set.ambient'), T('set.ambientSub'), sw('ambient'))
      );
    }
    if (page === 'agent') {
      var perms = AGENT_TOOLS.map(function (t) {
        var cur = (st.permissions && st.permissions[t.key]) || 'allow';
        var opts = [['allow', 'set.allow'], ['ask', 'set.ask'], ['off', 'set.off']];
        return row(T('set.tool.' + t.key), T('set.tool.' + t.key + 'Sub'), '<div class="seg" data-perm="' + t.key + '">' + opts.map(function (o) {
          return '<button type="button" class="' + (cur === o[0] ? 'on' : '') + '" data-perm-key="' + t.key + '" data-perm-val="' + o[0] + '">' + U.esc(T(o[1])) + '</button>';
        }).join('') + '</div>');
      }).join('');
      return section(T('set.aiAgent'), T('set.aiAgentSub'),
        row(T('set.agentMode'), T('set.agentModeSub'), sw('agentMode'))) +
        section(T('set.toolPerms'), T('set.toolPermsSub'), perms) +
        section(T('set.agentActivity'), T('set.agentActivitySub'), '<div class="set-row"><div class="set-row-sub">' + U.esc(T('set.noAgentActivity')) + '</div></div>');
    }
    if (page === 'device') {
      var cells = deviceCells();
      return section(T('set.device'), T('set.deviceSub'),
        '<div class="dev-grid">' + cells.map(function (c) { return '<div class="dev-cell"><div class="dev-k">' + U.esc(c[0]) + '</div><div class="dev-v">' + U.esc(String(c[1])) + '</div></div>'; }).join('') + '</div>');
    }
    if (page === 'browser') {
      return section(T('set.browserControl'), T('set.browserControlSub'),
        row(T('set.openNewTab'), T('set.openNewTabSub'), sw('openLinksNewTab')) +
        row(T('set.strictHttps'), T('set.strictHttpsSub'), sw('strictHttps'))) +
        section(T('set.browserActivity'), T('set.browserActivitySub'), '<div class="set-row"><div class="set-row-sub">' + U.esc(T('set.noBrowserActivity')) + '</div></div>');
    }
    if (page === 'voice') {
      var rate = Number(st.voiceRate || 1).toFixed(2);
      // 7.0.0 — no language selector: the microphone locale is always English (en-US)
      return section(T('set.speechInput'), T('set.speechInputSub'),
        row(T('set.sttInput'), T('set.sttInputSub'), sw('voiceInput')) +
        row(T('set.autoSend'), T('set.autoSendSub'), sw('voiceAutoSend'))) +
        section(T('set.voiceAudio'), T('set.voiceAudioSub'),
        row(T('set.readAloudVoice'), T('set.readAloudVoiceSub'), sw('voiceOn')) +
        row(T('set.speakRate'), T('set.speakRateSub'), '<input class="range" type="range" min="0.6" max="1.5" step="0.05" value="' + rate + '" data-set-range="settings.voiceRate" aria-label="' + U.esc(T('set.speakRate')) + '" /><span style="font-size:12px;color:var(--sub);min-width:36px">' + rate + '×</span>') +
        row(T('set.testVoice'), T('set.testVoiceSub'), '<button class="btn sm" type="button" data-act="test-voice">' + U.icon('i-sound', 14) + ' ' + U.esc(T('set.testVoice')) + '</button>') +
        row(T('set.taskSounds'), T('set.taskSoundsSub'), sw('taskSounds')));
    }
    if (page === 'history') {
      return section(T('set.chatHistory'), T('set.chatHistorySub'),
        row(T('set.saveHistory'), T('set.saveHistorySub'), sw('history')) +
        row(T('set.exportAllChats'), T('set.exportAllChatsSub'), '<button class="btn sm" type="button" data-act="export-chats">' + U.icon('i-download', 14) + ' ' + U.esc(T('set.exportJson')) + '</button>') +
        row(T('set.clearAllChats'), T('set.clearAllChatsSub'), '<button class="btn sm danger" type="button" data-act="clear-chats">' + U.icon('i-trash', 14) + ' ' + U.esc(T('set.clearChats')) + '</button>'));
    }
    if (page === 'memory') {
      var mems = S.state.memories || [];
      var listHtml = mems.length ? mems.map(function (m) {
        return '<div class="mem-row">' + U.icon('i-shield', 14) + '<span>' + U.esc(m.text) + '</span><button class="task-del" type="button" data-act="mem-del" data-mid="' + U.esc(m.id) + '" aria-label="' + U.esc(T('set.deleteMemory')) + '">' + U.icon('i-trash', 14) + '</button></div>';
      }).join('') : '<div class="set-row-sub" style="padding:6px 0">' + U.esc(T('set.noMemories')) + '</div>';
      return section(T('set.memory'), T('set.memorySub'),
        row(T('set.enableMemory'), T('set.enableMemorySub'), sw('memory')) +
        row(T('set.addMemory'), T('set.addMemorySub'), '<button class="btn sm" type="button" data-act="mem-add">' + U.icon('i-plus', 14) + ' ' + U.esc(T('set.addMemoryBtn')) + '</button>')) +
        section(T('set.savedMemories'), T('set.savedMemoriesSub', { n: (S.state.memories || []).length }), listHtml);
    }
    if (page === 'connectors') {
      return section(T('set.connectors'), T('set.connectorsSub'),
        CONNECTORS.map(function (c) { return row(T('set.conn.' + c.key), T('set.conn.' + c.key + 'Sub'), swConn(c.key)); }).join(''));
    }
    if (page === 'privacy') {
      return section(T('set.privacySec'), T('set.privacySecSub'),
        row(T('set.anonChat'), T('set.anonChatSub'), swAnon()) +
        row(T('set.clearAllData'), T('set.clearAllDataSub'), '<button class="btn sm danger" type="button" data-act="clear-all">' + U.icon('i-trash', 14) + ' ' + U.esc(T('set.clearAllDataBtn')) + '</button>')) +
        section(T('set.storageRule'), T('set.storageRuleSub'), '');
    }
    if (page === 'data') {
      return section(T('set.dataBackup'), T('set.dataBackupSub'),
        row(T('set.whereData'), T('set.whereDataSub'), '<span class="live-chip saved">' + U.esc(T('set.thisBrowserOnly')) + '</span>') +
        row(T('set.storageUsed'), T('set.storageUsedSub'), '<span style="font-size:12.5px;color:var(--sub)">' + U.esc(storageSize()) + '</span>') +
        row(T('set.exportBackup'), T('set.exportBackupSub'), '<button class="btn sm" type="button" data-act="export-backup">' + U.icon('i-download', 14) + ' ' + U.esc(T('set.exportBackup')) + '</button>') +
        row(T('set.importBackup'), T('set.importBackupSub'), '<button class="btn sm" type="button" data-act="import-backup">' + U.icon('i-upload', 14) + ' ' + U.esc(T('set.importBackup')) + '</button>') +
        row(T('set.clearAllData'), T('set.clearAllDataSubM'), '<button class="btn sm danger" type="button" data-act="clear-all">' + U.icon('i-trash', 14) + ' ' + U.esc(T('set.clearAllDataBtn')) + '</button>'));
    }
    // about
    return section(T('set.aboutSolar'), '',
      '<div class="set-about-head"><div class="set-about-ico"><img src="' + Solar.asset('app') + '" alt="Solar"/></div>' +
        '<div><div class="set-about-name">Solar ChromeOS 1.0.0</div>' +
        '<div class="set-about-line">' + U.esc(T('set.aboutLine')) + '</div>' +
        '<div class="set-about-line">' + U.esc(T('set.aboutTagline')) + '</div></div></div>' +
      '<div class="set-about-foot">' + U.esc(T('set.aboutFoot')) + '</div>') +
      section(T('set.appSection'), T('set.appSectionSub'),
        row(T('set.installApp'), T('set.installAppSub'), '<button class="btn sm coral" type="button" data-act="install-app">' + U.icon('i-download', 14) + ' ' + U.esc(T('set.installApp')) + '</button>') +
        row(T('set.welcomeTour'), T('set.welcomeTourSub'), '<button class="btn sm" type="button" data-act="replay-welcome">' + U.icon('i-play', 14) + ' ' + U.esc(T('set.replayWelcome')) + '</button>') +
        row(T('set.shortcuts'), T('set.shortcutsSub'), ''));
  }

  function storageSize() {
    try {
      var raw = localStorage.getItem('solar-chromeos-1.0.0') || localStorage.getItem('solar-web-7.1.0') || '';
      var bytes = new Blob([raw]).size;
      return Solar.Coding.formatBytes(bytes);
    } catch (e) { return '—'; }
  }

  function renderDesktop() {
    if (!rootEl) return;
    var html = '<div class="sub-header"><button class="icon-btn" type="button" data-nav="chat" aria-label="' + U.esc(T('set.back')) + '">' + U.icon('i-arrowLeft', 19) + '</button><span class="sub-header-title">' + U.esc(T('set.title')) + '</span></div>' +
      '<div class="page">' +
      '<div class="page-head"><div><h1 class="page-title">' + U.esc(T('set.title')) + '</h1><div class="page-sub">' + U.esc(T('set.subtitle')) + '</div></div></div>' +
      '<div class="set-layout">' +
        '<nav class="set-nav" aria-label="' + U.esc(T('set.categories')) + '">' + PAGES.map(function (p) {
          return '<button class="set-nav-item ' + (p.key === page ? 'on' : '') + '" type="button" data-set-page="' + p.key + '">' + U.icon(p.icon, 16) + ' ' + U.esc(T(p.labelKey)) + '</button>';
        }).join('') + '</nav>' +
        '<div class="set-panel">' + pageHtml() + '</div>' +
      '</div></div>';
    rootEl.innerHTML = html;
  }

  function applySideEffects(path) {
    if (path === 'theme') Solar.App.applyTheme();
    if (path === 'settings.reduceMotion') { if (Solar.App && Solar.App.applyMotion) Solar.App.applyMotion(); }
    if (path === 'settings.connectors.voice' || path === 'settings.voiceOn') {
      if (getPath('settings.connectors.voice') === false || getPath('settings.voiceOn') === false) Solar.TTS.stop();
    }
    if (path === 'settings.voiceInput' && getPath(path) === false && Solar.Views.chat && Solar.Views.chat.cancelVoice) Solar.Views.chat.cancelVoice();
  }


  // =========================================================================================== MOBILE (Android 3.4.7 Settings)
  var mPage = 'main';
  var mDuOpen = false;

  var M_TITLES = {
    connectors: 'set.connectors', permissions: 'set.permissions', messaging_channels: 'set.messaging', devices: 'set.devices',
    memory: 'set.memory', notifications: 'set.notifications', browser: 'set.browser', voice: 'set.voiceWord', call_assistant: 'set.callAssistant',
    app_lock: 'set.appLock', shopping: 'set.shopping', wallet: 'set.wallet', data_controls: 'set.dataControls', archived_chats: 'set.archivedChats',
    storage_data: 'set.storageData', report_issue: 'set.reportIssue', help_support: 'set.helpSupport', legal_info: 'set.legalInfo',
    appearance: 'set.appearance', about: 'set.aboutSolar'
  };

  var M_GROUPS = [
    { titleKey: 'set.grpConn', rows: [
      ['connectors', 'k-plug_linear'], ['permissions', 'k-hand_linear'],
      ['messaging_channels', 'k-chat_round_linear'], ['devices', 'k-devices_linear']
    ]},
    { titleKey: 'set.grpSecurity', rows: [
      ['memory', 'k-bookmark_linear'], ['notifications', 'k-bell_linear'],
      ['browser', 'k-globe_linear'], ['voice', 'k-volume_loud_linear'],
      ['call_assistant', 'k-phone_linear'], ['app_lock', 'k-lock_password_linear']
    ]},
    { titleKey: 'set.grpShopping', rows: [
      ['shopping', 'k-bag_linear'], ['wallet', 'k-wallet_linear']
    ]},
    { titleKey: 'set.grpData', rows: [
      ['data_controls', 'k-lock_linear'], ['archived_chats', 'k-archive_linear'],
      ['storage_data', 'k-database_linear'], ['report_issue', 'k-info_circle_linear'],
      ['help_support', 'k-help_linear'], ['legal_info', 'k-shield_check_linear']
    ]},
    { titleKey: 'set.grpWeb', rows: [
      ['appearance', 'k-palette_linear'], ['about', 'k-info_circle_linear']
    ]}
  ];

  function msw(path, label) {
    var v = !!getPath(path);
    return '<button class="switch ' + (v ? 'on' : '') + '" type="button" role="switch" aria-checked="' + (v ? 'true' : 'false') + '" data-switch="' + path + '" aria-label="' + U.esc(label || T('set.toggle')) + '"></button>';
  }

  function mSysToggle(title, desc, path, icon) {
    return '<div class="sys-toggle">' +
      (icon ? '<span class="sys-badge">' + U.icon(icon, 15) + '</span>' : '') +
      '<div class="txt"><div class="tt">' + U.esc(title) + '</div>' + (desc ? '<div class="ts">' + U.esc(desc) + '</div>' : '') + '</div>' +
      msw(path, title) +
    '</div>';
  }

  function mSysCard(title, sub, icon, inner) {
    return '<div class="sys-card">' +
      (title ? '<div class="sys-head"><span class="sys-badge">' + U.icon(icon || 'k-info_circle_linear', 15) + '</span><span class="sys-title">' + U.esc(title) + '</span></div>' : '') +
      (sub ? '<div class="sys-sub">' + U.esc(sub) + '</div>' : '') +
      inner +
    '</div>';
  }

  function mSlider(label, path, value, min, max, step) {
    return '<div class="sys-slider">' +
      '<div class="sl-top"><span>' + U.esc(label) + '</span><span data-slv="' + path + '">' + Number(value).toFixed(1) + '</span></div>' +
      '<input class="sys-range" type="range" min="' + min + '" max="' + max + '" step="' + step + '" value="' + value + '" data-mslider="' + path + '" aria-label="' + U.esc(label) + '"/>' +
    '</div>';
  }

  function mDailyUsage() {
    var u = S.usageState ? S.usageState() : { units: 0 };
    var pct = Math.min(100, Math.round(u.units / 1000 * 100));
    var left = Math.max(0, 100 - pct);
    var d = new Date(); var h = d.getHours();
    var resetIn = (h < 4 ? 4 - h : 28 - h);
    return '<button class="du-card" type="button" data-mact="du-toggle" aria-label="' + U.esc(T('set.dailyUsage')) + '">' +
      '<div class="du-row1"><span class="du-title">' + U.esc(T('set.dailyUsage')) + '</span><span class="du-used">' + U.esc(T('set.usedPct', { p: pct })) + '</span></div>' +
      '<div class="du-row2"><span>' + U.esc(T('set.leftPct', { p: left })) + '</span><span class="du-reset">' + U.esc(T('set.resetNote')) + '</span></div>' +
      '<div class="du-track"><div class="du-fill" style="width:' + pct + '%"></div></div>' +
      (mDuOpen ? '<div class="du-detail">' + U.esc(T('set.usageDetail', { h: resetIn, u: u.units })) + '</div>' : '') +
    '</button>';
  }

  function mMainHtml() {
    var html = mDailyUsage();
    M_GROUPS.forEach(function (g) {
      html += '<div class="s-group"><div class="s-group-title">' + U.esc(T(g.titleKey)) + '</div><div class="s-card">' +
        g.rows.map(function (r) {
          return '<button class="s-row" type="button" data-mpage="' + r[0] + '"><span class="s-ico">' + U.icon(r[1], 22) + '</span><span class="s-lbl">' + U.esc(T(M_TITLES[r[0]])) + '</span><span class="s-chev">' + U.icon('k-arrow_left_linear', 16) + '</span></button>';
        }).join('') + '</div></div>';
    });
    return html;
  }

  function mSubHtml() {
    var st = S.state.settings;
    var mems = S.state.memories || [];
    var chats = (S.state.chats || []).filter(function (c) { return (c.messages || []).length; }).slice(0, 5);
    switch (mPage) {
      case 'connectors': {
        // 7.0.0 — mobile has NO Coding Studio / code editor: its connector is desktop-only.
        var cons = CONNECTORS.filter(function (c) { return c.key !== 'coding'; }).map(function (c) { return [c.key, T('set.conn.' + c.key), T('set.conn.' + c.key + 'Sub')]; });
        return mSysCard(T('set.connectors'), T('set.connectorsSub'), 'k-plug_linear', cons.map(function (c, i) {
          var v = st.connectors[c[0]] !== false;
          return (i ? '<div class="sys-div"></div>' : '') + '<div class="sys-toggle"><div class="txt"><div class="tt">' + U.esc(c[1]) + '</div><div class="ts">' + U.esc(c[2]) + '</div></div>' +
            '<button class="switch ' + (v ? 'on' : '') + '" type="button" role="switch" aria-checked="' + (v ? 'true' : 'false') + '" data-switch="settings.connectors.' + c[0] + '" aria-label="' + U.esc(T('set.toggleConnector') + ' ' + c[1]) + '"></button></div>';
        }).join(''));
      }
      case 'permissions': {
        return mSysCard(T('set.toolPerms'), T('set.toolPermsSub'), 'k-hand_linear', AGENT_TOOLS.filter(function (t) { return t.key !== 'coding'; }).map(function (t, i) {
          var cur = (st.permissions && st.permissions[t.key]) || 'allow';
          var chips = [['allow', 'set.allow'], ['ask', 'set.ask'], ['off', 'set.off']].map(function (o) {
            return '<button class="sys-chip-btn ' + (cur === o[0] ? 'on' : '') + '" type="button" data-perm-key="' + t.key + '" data-perm-val="' + o[0] + '">' + U.esc(T(o[1])) + '</button>';
          }).join('');
          return (i ? '<div class="sys-div"></div>' : '') + '<div><div class="tt" style="font-size:13.5px;font-weight:500">' + U.esc(T('set.tool.' + t.key)) + '</div><div class="ts" style="font-size:11.2px;color:var(--sub);line-height:15px">' + U.esc(T('set.tool.' + t.key + 'Sub')) + '</div><div class="sys-chip-row" style="margin-top:8px">' + chips + '</div></div>';
        }).join(''));
      }
      case 'messaging_channels': {
        return mSysCard(T('set.messaging'), T('set.messagingSub'), 'k-chat_round_linear',
          mSysToggle(T('set.sendText'), T('set.sendTextSub'), 'settings.messaging.sms', 'k-chat_round_linear') + '<div class="sys-div"></div>' +
          mSysToggle(T('set.placeCalls'), T('set.placeCallsSub'), 'settings.messaging.calls', 'k-phone_linear') + '<div class="sys-div"></div>' +
          mSysToggle(T('set.emailDrafts'), T('set.emailDraftsSub'), 'settings.messaging.email', 'k-letter_linear') +
          '<div class="sys-div"></div><div class="sys-sub">' + U.esc(T('set.messagingNote')) + '</div>');
      }
      case 'devices': {
        var cells = deviceCells().slice(0, 8);
        return mSysCard(T('set.devices'), T('set.deviceSub'), 'k-devices_linear', cells.map(function (c, i) {
          return (i ? '<div class="sys-div"></div>' : '') + '<div class="sys-row"><span>' + U.esc(c[0]) + '</span><span class="val">' + U.esc(String(c[1])) + '</span></div>';
        }).join(''));
      }
      case 'memory': {
        var memList = mems.length ? mems.map(function (m, i) {
          return '<div class="sys-list-item">' +
            '<div class="li-txt"><span class="sys-tag ' + (i === 0 ? 'coral' : '') + '">' + U.esc(T(i === 0 ? 'set.profile' : 'set.note')) + '</span><div class="li-t">' + U.esc(m.text) + '</div><div class="li-s">' + U.esc(T(i === 0 ? 'set.pinnedProfile' : 'set.noteSaved')) + '</div></div>' +
            '<button class="sys-icon-btn" type="button" data-act="mem-edit" data-mid="' + U.esc(m.id) + '" aria-label="' + U.esc(T('set.editMemory')) + '">' + U.icon('k-pen_linear', 15) + '</button>' +
            '<button class="sys-icon-btn" type="button" data-act="mem-del" data-mid="' + U.esc(m.id) + '" aria-label="' + U.esc(T('set.deleteMemory')) + '">' + U.icon('k-trash_bin_minimalistic_linear', 15) + '</button>' +
          '</div>' + (i < mems.length - 1 ? '<div class="sys-div"></div>' : '');
        }).join('') : '<div class="sys-sub">' + U.esc(T('set.noMemoriesM')) + '</div>';
        var sums = chats.length ? chats.map(function (c, i) {
          var lastAi = (c.messages || []).slice().reverse().filter(function (m) { return m.role === 'assistant' && m.content; })[0];
          var snip = lastAi ? String(lastAi.content).replace(/\s+/g, ' ').slice(0, 90) : '';
          var dstr = new Date(c.updatedAt).toLocaleDateString(Solar.I18n ? Solar.I18n.lang : 'en', { month: 'short', day: 'numeric', year: 'numeric' });
          return '<div class="sys-list-item"><div class="li-txt"><div class="li-t">' + U.esc(c.title || T('app.newChat')) + '</div><div class="li-s">' + U.esc(dstr) + ' · ' + U.esc(T('set.messagesN', { n: (c.messages || []).length })) + '</div>' + (snip ? '<div class="li-s" style="margin-top:2px">' + U.esc(snip) + '</div>' : '') + '</div></div>';
        }).join('') : '<div class="sys-sub">' + U.esc(T('set.noConvSummaries')) + '</div>';
        return mSysCard(T('set.memory'), T('set.memorySubM'), 'k-bookmark_linear',
            mSysToggle(T('set.enableMemory'), T('set.enableMemorySub'), 'settings.memory', null) + '<div class="sys-div"></div>' +
            mSysToggle(T('set.rememberChats'), T('set.rememberChatsSub'), 'settings.memoryAutoLearn', null) + '<div class="sys-div"></div>' +
            '<div class="sys-row"><span>' + U.esc(T('set.memConvCount', { m: mems.length, c: chats.length })) + '</span></div>') +
          mSysCard(T('set.savedMemories'), '', 'k-bookmark_linear', memList + '<div class="sys-div"></div><button class="sys-btn-coral" type="button" data-act="mem-add" style="align-self:flex-start">' + U.icon('k-add_linear', 14) + U.esc(T('set.addMemoryBtn')) + '</button>') +
          mSysCard(T('set.convSummaries'), '', 'k-notes_linear', sums) +
          mSysCard(T('set.privacySec'), T('set.privacySecSub'), 'k-shield_check_linear', '');
      }
      case 'notifications': {
        return mSysCard(T('set.notifications'), T('set.notifSub'), 'k-bell_linear',
          mSysToggle(T('set.notifEnable'), T('set.notifEnableSub'), 'settings.notifEnabled', null) + '<div class="sys-div"></div>' +
          mSysToggle(T('set.notifReply'), T('set.notifReplySub'), 'settings.notifReplyAlerts', null) + '<div class="sys-div"></div>' +
          mSysToggle(T('set.notifAnon'), T('set.notifAnonSub'), 'settings.notifAnonReminder', null));
      }
      case 'browser': {
        return mSysCard(T('set.browserControl'), T('set.browserControlSubM'), 'k-globe_linear',
            mSysToggle(T('set.browserControl'), T('set.browserControlToggleSub'), 'settings.browserControl', 'k-globe_linear') + '<div class="sys-div"></div>' +
            mSysToggle(T('set.pauseSensitive'), T('set.pauseSensitiveSub'), 'settings.browserConfirmSensitive', 'k-shield_check_linear') + '<div class="sys-div"></div>' +
            mSysToggle(T('set.autoDismiss'), T('set.autoDismissSub'), 'settings.browserAutoDismiss', 'k-close_linear')) +
          mSysCard(T('set.webSearchReader'), T('set.webSearchReaderSub'), 'k-globe_linear',
            mSysToggle(T('set.autoWebSearch'), T('set.autoWebSearchSub'), 'settings.autoWebSearch', 'k-magnifier_linear') + '<div class="sys-div"></div>' +
            mSysToggle(T('set.bgReader'), T('set.bgReaderSub'), 'settings.pageReaderEnabled', 'k-document_text_linear') + '<div class="sys-div"></div>' +
            mSysToggle(T('set.jsRendering'), T('set.jsRenderingSub'), 'settings.jsRendering', 'k-code_linear') + '<div class="sys-div"></div>' +
            mSysToggle(T('set.openNewTab'), T('set.openNewTabSubM'), 'settings.openLinksNewTab', 'k-link_linear') + '<div class="sys-div"></div>' +
            mSysToggle(T('set.strictHttps'), T('set.strictHttpsSubM'), 'settings.strictHttps', 'k-shield_lock_linear'));
      }
      case 'voice': {
        var rate = Number(st.voiceRate == null ? 1 : st.voiceRate).toFixed(1);
        var pitch = Number(st.voicePitch == null ? 1 : st.voicePitch).toFixed(1);
        var vol = Number(st.voiceVolume == null ? 1 : st.voiceVolume).toFixed(1);
        // 7.0.0 — no language selector here either: speech locale is always English (en-US)
        return mSysCard(T('set.speechInput'), T('set.speechInputSub'), 'k-volume_loud_linear',
            mSysToggle(T('set.sttInput'), T('set.sttInputSubM'), 'settings.voiceInput', null) + '<div class="sys-div"></div>' +
            mSysToggle(T('set.autoSend'), T('set.autoSendSubM'), 'settings.voiceAutoSend', null)) +
          mSysCard(T('set.readAloud'), T('set.readAloudSubM'), 'k-volume_loud_linear',
            mSysToggle(T('set.autoReadAloud'), T('set.autoReadAloudSub'), 'settings.autoSpeak', null) + '<div class="sys-div"></div>' +
            '<div class="sys-row"><span>' + U.esc(T('set.voiceWord')) + '</span><span class="val">' + U.esc(T('set.english')) + '</span></div><div class="sys-div"></div>' +
            mSlider(T('set.speechRate'), 'settings.voiceRate', rate, 0.5, 2, 0.1) +
            mSlider(T('set.pitch'), 'settings.voicePitch', pitch, 0.5, 2, 0.1) +
            mSlider(T('set.volume'), 'settings.voiceVolume', vol, 0.1, 1, 0.1) +
            '<div class="sys-div"></div>' +
            '<div class="sys-row" style="justify-content:flex-start"><button class="sys-btn-coral" type="button" data-act="test-voice">' + U.icon('k-play_linear', 14) + U.esc(T('set.testVoice')) + '</button><span class="sys-sub" style="flex:1">' + U.esc(T('set.voiceNote')) + '</span></div>') +
          mSysCard(T('set.taskSounds'), T('set.taskSoundsSub'), 'k-soundwave_linear',
            mSysToggle(T('set.playTaskSounds'), T('set.playTaskSoundsSub'), 'settings.taskSoundsEnabled', null));
      }
      case 'call_assistant': {
        return mSysCard(T('set.callAssistant'), T('set.callSub'), 'k-phone_linear',
            mSysToggle(T('set.answerAnonCalls'), T('set.answerAnonCallsSub'), 'settings.callAssistant', null) + '<div class="sys-div"></div>' +
            mSysToggle(T('set.includeUnsaved'), T('set.includeUnsavedSub'), 'settings.callUnsaved', null) + '<div class="sys-div"></div>' +
            mSysToggle(T('set.saveTranscripts'), T('set.saveTranscriptsSub'), 'settings.callSaveTranscript', null));
      }
      case 'app_lock': {
        return mSysCard(T('set.appLock'), T('set.appLockSub'), 'k-lock_password_linear',
          mSysToggle(T('set.appLock'), T('set.appLockToggleSub'), 'settings.appLock', null) + '<div class="sys-div"></div>' +
          mSysToggle(T('set.useDeviceLock'), T('set.useDeviceLockSub'), 'settings.appLockDevice', null));
      }
      case 'shopping':
        return mSysCard(T('set.shopping'), T('set.shoppingSub'), 'k-bag_linear', '<div class="sys-sub">' + U.esc(T('set.comingSoon')) + '</div>');
      case 'wallet':
        return mSysCard(T('set.wallet'), T('set.walletSub'), 'k-wallet_linear', '<div class="sys-sub">' + U.esc(T('set.comingSoon')) + '</div>');
      case 'data_controls': {
        var chatsN = (S.state.chats || []).length, msgN = (S.state.chats || []).reduce(function (a, c) { return a + (c.messages || []).length; }, 0);
        return mSysCard(T('set.dataControls'), T('set.dataControlsSub'), 'k-lock_linear',
            '<div class="sys-row"><span>' + U.esc(T('set.whereData')) + '</span><span class="val">localStorage · solar-chromeos-1.0.0</span></div><div class="sys-div"></div>' +
            '<div class="sys-row"><span>' + U.esc(T('set.chatsMsgCount', { c: chatsN, m: msgN })) + '</span><span class="val">' + storageSize() + '</span></div>' +
            '<div class="sys-div"></div><div class="sys-chip-row" style="flex-wrap:wrap">' +
              '<button class="sys-btn-soft" type="button" data-act="export-backup">' + U.icon('k-download_linear', 14) + U.esc(T('set.exportBackup')) + '</button>' +
              '<button class="sys-btn-soft" type="button" data-act="import-backup">' + U.icon('k-upload_linear', 14) + U.esc(T('set.importBackup')) + '</button>' +
              '<button class="sys-btn-soft" type="button" data-act="export-chats">' + U.icon('k-download_linear', 14) + U.esc(T('set.exportChats')) + '</button>' +
              '<button class="sys-btn-danger" type="button" data-act="clear-chats">' + U.icon('k-trash_bin_minimalistic_linear', 14) + U.esc(T('set.clearChats')) + '</button>' +
            '</div>' +
            '<div class="sys-div"></div><button class="sys-btn-danger" type="button" data-act="clear-all" style="align-self:flex-start">' + U.icon('k-trash_bin_minimalistic_linear', 14) + U.esc(T('set.resetAllData')) + '</button>');
      }
      case 'archived_chats': {
        return mSysCard(T('set.archivedChats'), '', 'k-archive_linear', '<div class="sys-sub">' + U.esc(T('set.archivedSub')) + '</div>');
      }
      case 'storage_data': {
        var chatsN2 = (S.state.chats || []).length;
        return mSysCard(T('set.storageData'), T('set.storageDataSub'), 'k-database_linear',
            '<div class="sys-row"><span>' + U.esc(T('set.storageUsed')) + '</span><span class="val">' + storageSize() + '</span></div><div class="sys-div"></div>' +
            '<div class="sys-row"><span>' + U.esc(T('set.conversations')) + '</span><span class="val">' + chatsN2 + '</span></div><div class="sys-div"></div>' +
            '<div class="sys-chip-row" style="flex-wrap:wrap">' +
              '<button class="sys-btn-soft" type="button" data-act="export-backup">' + U.icon('k-download_linear', 14) + U.esc(T('set.exportBackup')) + '</button>' +
              '<button class="sys-btn-soft" type="button" data-act="import-backup">' + U.icon('k-upload_linear', 14) + U.esc(T('set.importBackup')) + '</button>' +
              '<button class="sys-btn-danger" type="button" data-act="clear-all">' + U.icon('k-trash_bin_minimalistic_linear', 14) + U.esc(T('set.clearAllDataBtn')) + '</button>' +
            '</div>');
      }
      case 'report_issue':
        return mSysCard(T('set.reportIssue'), T('set.reportIssueSub'), 'k-info_circle_linear',
          '<textarea class="sys-textarea" id="report-text" placeholder="' + U.esc(T('set.whatHappened')) + '"></textarea>' +
          '<button class="sys-btn-coral" type="button" data-act="report-copy" style="align-self:flex-start">' + U.icon('k-copy_linear', 14) + ' ' + U.esc(T('set.copyReport')) + '</button>');
      case 'help_support': {
        var faqs = [
          [T('set.faq1q'), T('set.faq1a')],
          [T('set.faq2q'), T('set.faq2a')],
          [T('set.faq3q'), T('set.faq3a')],
          [T('set.faq4q'), T('set.faq4a')]
        ];
        return mSysCard(T('set.helpSupport'), '', 'k-help_linear', faqs.map(function (f) {
          return '<div><div class="sys-help-item">' + U.esc(f[0]) + '</div><div class="sys-help-a">' + U.esc(f[1]) + '</div></div>';
        }).join('') + '<div class="sys-help-a" style="border-bottom:none">Solar ChromeOS 1.0.0 · ' + U.esc(T('set.aboutLine')) + '</div>');
      }
      case 'legal_info':
        return mSysCard(T('set.legalInfo'), '', 'k-shield_check_linear',
          '<div class="sys-help-item">' + U.esc(T('set.legalPrivacy')) + '</div><div class="sys-help-a">' + U.esc(T('set.legalPrivacyText')) + '</div>' +
          '<div class="sys-help-item">' + U.esc(T('set.legalTerms')) + '</div><div class="sys-help-a">' + U.esc(T('set.legalTermsText')) + '</div>' +
          '<div class="sys-help-a" style="border-bottom:none">' + U.esc(T('set.aboutFoot')) + '</div>');
      case 'appearance': {
        var t = S.state.theme || 'system';
        var seg = [['light', 'set.light'], ['dark', 'set.dark'], ['system', 'set.system']].map(function (x) {
          return '<button class="sys-chip-btn ' + (t === x[0] ? 'on' : '') + '" type="button" data-set-theme="' + x[0] + '">' + U.esc(T(x[1])) + '</button>';
        }).join('');
        return mSysCard(T('set.appearance'), T('set.appearanceSubM'), 'k-palette_linear',
            '<div class="sys-row"><span>' + U.esc(T('set.theme')) + '</span><span class="sys-chip-row">' + seg + '</span></div><div class="sys-div"></div>' +
            mSysToggle(T('set.reduceMotion'), T('set.reduceMotionSubM'), 'settings.reduceMotion', null) + '<div class="sys-div"></div>' +
            mSysToggle(T('set.ambient'), T('set.ambientSubM'), 'settings.ambient', null));
      }
      case 'about':
        return mSysCard(T('set.aboutSolar'), '', 'k-info_circle_linear',
            '<div class="sys-set-about"><img src="' + Solar.asset('app') + '" alt="Solar"/><div><div class="nm">Solar ChromeOS 1.0.0</div><div class="ln">' + U.esc(T('set.aboutLine')) + '</div><div class="ln">' + U.esc(T('set.aboutTagline')) + '</div></div></div>' +
            '<div class="sys-div"></div>' +
            '<button class="sys-btn-coral" type="button" data-act="install-app" style="align-self:flex-start">' + U.icon('k-download_linear', 14) + ' ' + U.esc(T('set.installApp')) + '</button>' +
            '<button class="sys-btn-soft" type="button" data-act="replay-welcome" style="align-self:flex-start">' + U.icon('k-play_linear', 14) + ' ' + U.esc(T('set.replayWelcome')) + '</button>' +
            '<div class="sys-sub">' + U.esc(T('set.aboutFoot')) + '</div>');
      default:
        return '';
    }
  }

  function renderMobile() {
    if (!rootEl) return;
    var title = mPage === 'main' ? T('set.title') : T(M_TITLES[mPage] || 'set.title');
    var body = mPage === 'main' ? mMainHtml() : mSubHtml();
    rootEl.innerHTML = '<div class="m-page"><div class="m-scroll">' +
      '<header class="m-head"><div class="m-head-wrap"><div class="m-head-title">' +
        '<button class="m-back" type="button" data-mback="1" aria-label="' + U.esc(T(mPage === 'main' ? 'set.backChat' : 'set.backSettings')) + '">' + U.icon('k-arrow_left_linear', 20) + '</button>' +
        '<div class="m-ht">' + U.esc(title) + '</div>' +
      '</div></div></header>' +
      '<div class="m-body settings-body" id="settings-body">' + body + '</div>' +
    '</div></div>';
  }

  function render() {
    if (!rootEl) return;
    if (U.isMobile()) renderMobile(); else renderDesktop();
  }

  V.init = function (root) {
    rootEl = root;
    root.addEventListener('click', function (e) {
      var t = e.target;
      var mback = t.closest && t.closest('[data-mback]');
      if (mback) {
        if (mPage === 'main') Solar.App.setView('chat'); else { mPage = 'main'; render(); }
        return;
      }
      var mact = t.closest && t.closest('[data-mact]');
      if (mact && mact.dataset.mact === 'du-toggle') { mDuOpen = !mDuOpen; render(); return; }
      var mpage = t.closest && t.closest('[data-mpage]');
      if (mpage) { mPage = mpage.dataset.mpage; render(); var sc = rootEl.querySelector('.m-scroll'); if (sc) sc.scrollTop = 0; return; }
      var navItem = t.closest('[data-set-page]');
      if (navItem) { page = navItem.dataset.setPage; render(); return; }
      var themeBtn = t.closest('[data-set-theme]');
      if (themeBtn) { S.state.theme = themeBtn.dataset.setTheme; S.save(); Solar.App.applyTheme(); render(); return; }
      var swBtn = t.closest('[data-switch]');
      if (swBtn) {
        var path = swBtn.dataset.switch;
        var parts = path.split('.');
        var key = parts[parts.length - 1];
        var parent = getPath(parts.slice(0, -1).join('.')) || {};
        parent[key] = !parent[key];
        S.save();
        applySideEffects(path);
        render();
        return;
      }
      var permBtn = t.closest('[data-perm-val]');
      if (permBtn) {
        S.state.settings.permissions[permBtn.dataset.permKey] = permBtn.dataset.permVal;
        S.save(); render(); return;
      }
      var act = t.closest('[data-act]');
      if (act) {
        var a = act.dataset.act;
        if (a === 'set-anon') { Solar.App.toggleAnonymous(); render(); return; }
        if (a === 'test-voice') { Solar.TTS.speak(T('voice.testPhrase'), Number(S.state.settings.voiceRate || 1), 'test'); return; }
        if (a === 'export-chats') { U.download('solar-chats.json', JSON.stringify(S.state.chats || [], null, 2), 'application/json'); return; }
        if (a === 'clear-chats') {
          Solar.UI.confirm(T('set.clearChatsTitle'), T('set.clearChatsText'), T('set.clearChats'), function () {
            S.state.chats = []; S.state.activeChatId = null; S.save(); render();
          });
          return;
        }
        if (a === 'export-backup') { U.download('solar-chromeos-backup-1.0.0.json', JSON.stringify(S.state, null, 2), 'application/json'); return; }
        if (a === 'import-backup') { importBackup(); return; }
        if (a === 'clear-all') {
          Solar.UI.confirm(T('set.clearAllTitle'), T('set.clearAllText'), T('set.eraseEverything'), function () {
            S.resetAll(); S.save(); Solar.App.applyTheme(); Solar.App.updateAnonymousUi(); render();
          });
          return;
        }
        if (a === 'mem-add') { Solar.UI.prompt(T('set.addMemory'), '', T('set.addMemoryBtn'), function (v) { S.addMemory(v); render(); }); return; }
        if (a === 'mem-edit') {
          var em = (S.state.memories || []).filter(function (m) { return m.id === act.dataset.mid; })[0];
          if (em) Solar.UI.prompt(T('set.editMemory'), em.text, T('ui.save'), function (v) { em.text = v; S.save(); render(); });
          return;
        }
        if (a === 'mem-del') { S.state.memories = (S.state.memories || []).filter(function (m) { return m.id !== act.dataset.mid; }); S.save(); render(); return; }
        if (a === 'report-copy') {
          var ta = rootEl.querySelector('#report-text');
          var txt = (ta && ta.value.trim()) ? ta.value.trim() : T('set.reportDefault');
          U.copyText(txt, act); return;
        }
        if (a === 'install-app') { installApp(); return; }
        if (a === 'replay-welcome') { Solar.Views.welcome.open(); return; }
      }
    });
    root.addEventListener('input', function (e) {
      var mr = e.target.closest && e.target.closest('[data-mslider]');
      if (mr) {
        var mv = Math.round(parseFloat(mr.value) * 10) / 10;
        setPath(mr.dataset.mslider, mv);
        var lab = rootEl.querySelector('[data-slv="' + mr.dataset.mslider + '"]');
        if (lab) lab.textContent = mv.toFixed(1);
        return;
      }
      var r = e.target.closest('[data-set-range]');
      if (r) {
        var v = parseFloat(r.value);
        setPath(r.dataset.setRange, v);
        render();
      }
    });
  };

  async function installApp() {
    if (deferredInstall) {
      try {
        deferredInstall.prompt();
        await deferredInstall.userChoice;
        deferredInstall = null;
      } catch (e) { U.notice(T('set.installNote'), 'warn'); }
    } else {
      U.notice(T('set.installNote'), 'warn');
    }
  }

  function importBackup() {
    var inp = document.createElement('input');
    inp.type = 'file'; inp.accept = 'application/json,.json';
    inp.style.display = 'none';
    document.body.appendChild(inp);
    inp.addEventListener('change', function () {
      var f = inp.files && inp.files[0];
      inp.remove();
      if (!f) return;
      var fr = new FileReader();
      fr.onload = function () {
        try {
          var j = JSON.parse(fr.result);
          if (!j || typeof j !== 'object' || !Array.isArray(j.chats)) throw new Error('bad');
          S.state = Object.assign(S.state, j);
          S.save();
          Solar.App.applyTheme(); Solar.App.updateAnonymousUi(); render();
        } catch (e) { U.notice(T('set.backupError'), 'error'); }
      };
      fr.readAsText(f);
    });
    inp.click();
  }

  V.render = function () { render(); };
  V.open = function (p) { if (p) { page = p; mPage = p; } };
  Solar.Views.settings = V;
})();
