// Solar Web 6.8.0 — English read-aloud (speechSynthesis, locked to an English voice)
window.Solar = window.Solar || {};

(function () {
  var T = { speaking: false, currentId: null, onState: null };

  var PREFERRED = ['Samantha', 'Ava', 'Zoe', 'Aria', 'Jenny', 'Google US English', 'Microsoft Aria', 'Microsoft Jenny', 'Karen', 'Daniel', 'Alex', 'Google UK English Female', 'English (United States)'];

  function pickEnglishVoice() {
    if (!window.speechSynthesis) return null;
    var voices = window.speechSynthesis.getVoices() || [];
    var english = voices.filter(function (v) { return /^en([-_]|$)/i.test(v.lang || ''); });
    if (!english.length) return null;
    for (var i = 0; i < PREFERRED.length; i++) {
      var hit = english.filter(function (v) { return (v.name || '').toLowerCase().indexOf(PREFERRED[i].toLowerCase()) >= 0; })[0];
      if (hit) return hit;
    }
    var us = english.filter(function (v) { return /^en[-_]US/i.test(v.lang); })[0];
    return us || english[0];
  }

  function plain(text) {
    return String(text || '')
      .replace(/```[\s\S]*?```/g, ' code block. ')
      .replace(/`([^`]+)`/g, '$1')
      .replace(/!\[[^\]]*\]\([^)]*\)/g, '')
      .replace(/\[([^\]]+)\]\([^)]+\)/g, '$1')
      .replace(/[#>*_~]+/g, ' ')
      .replace(/\s+/g, ' ').trim();
  }

  T.speak = function (text, rate, id) {
    if (!window.speechSynthesis) { Solar.U.notice('Read aloud is not available in this browser', 'warn'); return false; }
    try { window.speechSynthesis.cancel(); } catch (e) {}
    var clean = plain(text).slice(0, 3200);
    if (!clean) return false;
    var u = new SpeechSynthesisUtterance(clean);
    var v = pickEnglishVoice();
    if (v) u.voice = v;
    u.lang = (v && v.lang) || 'en-US';
    u.rate = Math.max(0.6, Math.min(1.5, rate || 1));
    u.pitch = 1;
    u.onstart = function () { T.speaking = true; T.currentId = id || null; if (T.onState) T.onState(true, T.currentId); };
    u.onend = function () { T.speaking = false; T.currentId = null; if (T.onState) T.onState(false, null); };
    u.onerror = function () { T.speaking = false; T.currentId = null; if (T.onState) T.onState(false, null); };
    T.speaking = true; T.currentId = id || null;
    if (T.onState) T.onState(true, T.currentId);
    window.speechSynthesis.speak(u);
    return true;
  };

  T.stop = function () {
    if (window.speechSynthesis) { try { window.speechSynthesis.cancel(); } catch (e) {} }
    T.speaking = false; T.currentId = null;
    if (T.onState) T.onState(false, null);
  };

  if (window.speechSynthesis) {
    // warm the voice list (some browsers load voices asynchronously)
    try { window.speechSynthesis.getVoices(); window.speechSynthesis.onvoiceschanged = function () {}; } catch (e) {}
  }

  Solar.TTS = T;
})();
