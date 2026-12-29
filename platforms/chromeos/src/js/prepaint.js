// Solar ChromeOS 1.0.0 — pre-paint theme sync (external file: works under the extension CSP too)
(function () {
      try {
        var raw = localStorage.getItem('solar-chromeos-1.0.0') || localStorage.getItem('solar-web-7.1.0') || localStorage.getItem('solar-web-7.0.0');
        var st = raw ? JSON.parse(raw) : null;
        var t = (st && st.theme) || 'system';
        var dark = t === 'dark' || (t === 'system' && window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches);
        document.documentElement.dataset.theme = dark ? 'dark' : 'light';
        document.documentElement.style.backgroundColor = dark ? '#111318' : '#EFF2F7';
        if (st && st.settings && st.settings.reduceMotion) document.documentElement.dataset.reduceMotion = '1';
      } catch (e) {}
      document.documentElement.lang = 'en';
      document.documentElement.dir = 'ltr';
    })();
