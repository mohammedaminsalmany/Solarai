// Solar ChromeOS 1.0.0 — local persistence (localStorage) + app state
window.Solar = window.Solar || {};

(function () {
  var KEY = 'solar-chromeos-1.0.0';
  var LEGACY_KEYS = ['solar-web-7.1.0', 'solar-web-7.0.0', 'solar-web-6.9.0', 'solar-web-6.8.0', 'solar-web-6.7.0', 'solar-web-6.6.0', 'solar-web-6.5.0', 'solar-web-6.4.0', 'solar-web-6.3.0', 'solar-web-6.2.0', 'solar-web-6.1.0'];
  var USAGE_KEY = 'solar-chromeos-1.0.0-usage';

  function defaults() {
    return {
      version: 1,
      welcomed: false,
      theme: 'system',
      glanceCollapsed: false,
      railExpanded: false,
      anonymous: false,
      chats: [],
      activeChatId: null,
      tasks: [],
      ideasBookmarked: [],
      projects: [],
      memories: [],
      exploreCat: 'top',
      historyFilter: 'all',
      settings: {
        reduceMotion: false,
        ambient: true,
        openLinksNewTab: true,
        strictHttps: true,
        history: true,
        memory: true,
        memoryAutoLearn: true,
        voiceOn: true,
        voiceRate: 1.0,
        voicePitch: 1.0,
        voiceVolume: 1.0,
        voiceInput: true,
        voiceAutoSend: false,
        autoSpeak: false,
        taskSounds: true,
        taskSoundsEnabled: false,
        agentMode: true,
        notifEnabled: true,
        notifReplyAlerts: true,
        notifAnonReminder: false,
        browserControl: true,
        browserConfirmSensitive: true,
        browserAutoDismiss: true,
        autoWebSearch: true,
        pageReaderEnabled: true,
        jsRendering: false,
        appLock: false,
        appLockDevice: false,
        callAssistant: true,
        callUnsaved: false,
        callSaveTranscript: true,
        messaging: { sms: true, calls: true, email: true },
        connectors: { weather: true, stocks: true, fx: true, news: true, search: true, image: true, voice: true, coding: true },
        permissions: { tasks: 'allow', memory: 'allow', weather: 'allow', market: 'allow', news: 'allow', search: 'allow', image: 'allow', coding: 'allow', files: 'allow' }
      },
      weather: { place: 'New York', lat: 40.71427, lon: -74.00597, admin: 'New York', country: 'United States', units: 'F' },
      cache: { weather: null, weatherAt: 0, market: null, marketAt: 0, fx: null, fxAt: 0, news: null, newsAt: 0, newsCat: 'top' }
    };
  }

  function merge(base, over) {
    if (!over || typeof over !== 'object') return base;
    Object.keys(over).forEach(function (k) {
      if (over[k] && typeof over[k] === 'object' && !Array.isArray(over[k]) && base[k] && typeof base[k] === 'object' && !Array.isArray(base[k])) {
        merge(base[k], over[k]);
      } else {
        base[k] = over[k];
      }
    });
    return base;
  }

  var S = {
    state: defaults(),
    anonChat: null,

    load: function () {
      try {
        var raw = localStorage.getItem(KEY);
        if (!raw) {
          for (var li = 0; li < LEGACY_KEYS.length && !raw; li++) raw = localStorage.getItem(LEGACY_KEYS[li]);
        }
        if (raw) {
          var parsed = JSON.parse(raw);
          S.state = merge(defaults(), parsed);
        }
      } catch (e) { S.state = defaults(); }
      // migrate the daily-usage counter from older 6.x builds
      try {
        if (!localStorage.getItem(USAGE_KEY)) {
          for (var ui = 0; ui < LEGACY_KEYS.length; ui++) {
            var oldUsage = localStorage.getItem(LEGACY_KEYS[ui] + '-usage');
            if (oldUsage) { localStorage.setItem(USAGE_KEY, oldUsage); break; }
          }
        }
      } catch (e) {}
      // heal malformed arrays
      ['chats', 'tasks', 'ideasBookmarked', 'projects', 'memories'].forEach(function (k) { if (!Array.isArray(S.state[k])) S.state[k] = []; });
      return S.state;
    },

    save: function () {
      try {
        localStorage.setItem(KEY, JSON.stringify(S.state));
        return true;
      } catch (e) {
        // storage full: drop heavy caches and retry once
        try {
          S.state.cache.weather = null; S.state.cache.market = null; S.state.cache.fx = null; S.state.cache.news = null;
          localStorage.setItem(KEY, JSON.stringify(S.state));
          return true;
        } catch (e2) { return false; }
      }
    },

    resetAll: function () {
      try { localStorage.removeItem(KEY); } catch (e) {}
      S.state = defaults();
      S.anonChat = null;
    },

    // ---- theme ----
    resolvedDark: function () {
      var t = S.state.theme;
      if (t === 'dark') return true;
      if (t === 'light') return false;
      return window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches;
    },

    // ---- chats ----
    activeChat: function () {
      if (S.state.anonymous) {
        if (!S.anonChat) S.anonChat = S.makeChat(true);
        return S.anonChat;
      }
      var id = S.state.activeChatId;
      var c = S.state.chats.filter(function (x) { return x.id === id; })[0];
      if (!c) {
        c = S.state.chats[0] || null;
        if (!c) { c = S.makeChat(false); S.state.chats.unshift(c); }
        S.state.activeChatId = c.id;
      }
      return c;
    },

    findChat: function (id) {
      if (S.state.anonymous && S.anonChat && S.anonChat.id === id) return S.anonChat;
      return S.state.chats.filter(function (x) { return x.id === id; })[0] || null;
    },

    makeChat: function (anonymous) {
      var now = new Date().toISOString();
      return { id: 'c' + Solar.U.uid(9), title: (Solar.I18n ? Solar.I18n.t('app.newChat') : 'New chat'), pinned: false, createdAt: now, updatedAt: now, messages: [], anonymous: !!anonymous };
    },

    newChat: function () {
      if (S.state.anonymous) {
        S.anonChat = S.makeChat(true);
        return S.anonChat;
      }
      var c = S.makeChat(false);
      S.state.chats.unshift(c);
      S.state.activeChatId = c.id;
      S.save();
      return c;
    },

    ensureChat: function () {
      if (S.state.anonymous) {
        if (!S.anonChat) S.anonChat = S.makeChat(true);
        return S.anonChat;
      }
      if (!S.state.chats.length) {
        var c = S.makeChat(false);
        S.state.chats.unshift(c);
        S.state.activeChatId = c.id;
      }
      if (!S.state.chats.some(function (x) { return x.id === S.state.activeChatId; })) S.state.activeChatId = S.state.chats[0].id;
      return S.activeChat();
    },

    touchChat: function (chat) {
      chat.updatedAt = new Date().toISOString();
      if (!S.state.anonymous) S.save();
    },

    deleteChat: function (id) {
      S.state.chats = S.state.chats.filter(function (c) { return c.id !== id; });
      if (S.state.activeChatId === id) S.state.activeChatId = null;
      S.save();
    },

    setAnonymous: function (on) {
      S.state.anonymous = !!on;
      if (on) S.anonChat = S.makeChat(true);
      S.save();
    },

    titleFromPrompt: function (text) {
      var t = String(text || '').replace(/\s+/g, ' ').trim().replace(/^(please\s+|can you\s+|could you\s+)/i, '');
      if (!t) return (Solar.I18n ? Solar.I18n.t('app.newChat') : 'New chat');
      return t.length > 42 ? t.slice(0, 41).trim() + '…' : t;
    },

    // ---- tasks ----
    addTask: function (title, priority, due) {
      var t = { id: 't' + Solar.U.uid(8), title: title, priority: priority || 'Medium', due: due || '', done: false, createdAt: new Date().toISOString() };
      S.state.tasks.push(t);
      S.save();
      return t;
    },

    // ---- daily usage (Android 3.4.7 Daily quota: 1,000 units/day, resets at 4:00 AM local) ----
    USAGE_LIMIT: 1000,
    USAGE_RESET_HOUR: 4,
    usageWindowKey: function (t) {
      var d = new Date(t == null ? Date.now() : t);
      if (d.getHours() < 4) d.setDate(d.getDate() - 1);
      return d.getFullYear() + '-' + (d.getMonth() + 1) + '-' + d.getDate();
    },
    usageState: function () {
      try {
        var j = JSON.parse(localStorage.getItem(USAGE_KEY) || 'null');
        var key = S.usageWindowKey();
        if (!j || j.key !== key) return { key: key, units: 0 };
        return { key: key, units: Math.max(0, Number(j.units) || 0) };
      } catch (e) { return { key: S.usageWindowKey(), units: 0 }; }
    },
    trackUsage: function (units) {
      try {
        var u = S.usageState();
        u.units = Math.min(S.USAGE_LIMIT, u.units + (units || 0));
        localStorage.setItem(USAGE_KEY, JSON.stringify(u));
        return u;
      } catch (e) { return S.usageState(); }
    },

    // ---- memories ----
    addMemory: function (text) {
      var m = { id: 'm' + Solar.U.uid(8), text: text, at: new Date().toISOString() };
      S.state.memories.unshift(m);
      S.save();
      return m;
    }
  };

  Solar.Store = S;
})();
