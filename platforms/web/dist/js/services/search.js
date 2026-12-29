// Solar Web 6.8.0 — Massive multi-engine SearchBrain + deep page reader (browser-native, CORS-verified)
window.Solar = window.Solar || {};

(function () {
  var S = {};
  var PROXY = 'https://proxy.cors.dev/';
  var FEED_JSON = 'https://getbioflow.com/api/tools/feed?url=';
  var MAX_RESULTS = 12;
  var MAX_PAGES = 6;
  var MAX_PAGE_CHARS = 3000;
  var MAX_CONTEXT_CHARS = 23000;
  var ENGINE_TIMEOUT = 8000;
  var cooldown = {};

  // ---------------------------------------------------------------- basic helpers
  function nowIso() { return new Date().toISOString(); }

  function cleanText(s) {
    if (s == null) return '';
    var t = String(s);
    t = t.replace(/<script[\s\S]*?<\/script>/gi, ' ').replace(/<style[\s\S]*?<\/style>/gi, ' ');
    t = t.replace(/<[^>]+>/g, ' ');
    try {
      var ta = document.createElement('textarea');
      ta.innerHTML = t;
      t = ta.value;
    } catch (e) {}
    return t.replace(/\u00a0/g, ' ').replace(/\s+/g, ' ').trim();
  }

  function truncate(s, n) {
    s = String(s || '').replace(/\s+/g, ' ').trim();
    if (s.length <= n) return s;
    var cut = s.slice(0, Math.max(0, n - 1));
    var sp = cut.lastIndexOf(' ');
    if (sp > n * 0.62) cut = cut.slice(0, sp);
    return cut.replace(/[\s,.;:!?\-–—]+$/, '') + '…';
  }

  function isHttp(url) {
    return typeof url === 'string' && /^https?:\/\//i.test(url.trim());
  }

  function tidyUrl(url) {
    var u = String(url || '').trim().replace(/[.,;:!?\s]+$/g, '');
    while (/[)\]}]$/.test(u)) {
      var last = u.slice(-1);
      var open = last === ')' ? '(' : (last === ']' ? '[' : '{');
      var oc = u.split(open).length - 1, cc = u.split(last).length - 1;
      if (cc > oc) u = u.slice(0, -1); else break;
    }
    u = u.replace(/[.,;:!?\s]+$/g, '');
    if (!u) return '';
    if (u.indexOf('//') === 0) u = 'https:' + u;
    if (!/^https?:\/\//i.test(u)) u = 'https://' + u;
    try { return new URL(u).href; } catch (e) { return ''; }
  }

  function hostOf(url) {
    try { return new URL(url).hostname.toLowerCase().replace(/^www\./, ''); } catch (e) { return ''; }
  }

  function domainOf(url) {
    var h = hostOf(url);
    return h || '';
  }

  function publisherFromDomain(domain) {
    if (Solar.News && Solar.News.publisherFromDomain) return Solar.News.publisherFromDomain(domain);
    var d = String(domain || '').toLowerCase().replace(/^www\./, '');
    var root = d.split('.')[0] || d;
    root = root.replace(/[-_]+/g, ' ');
    return root.replace(/\b\w/g, function (m) { return m.toUpperCase(); }) || 'Source';
  }

  function faviconUrl(domain) {
    var d = String(domain || '').trim().toLowerCase().replace(/^www\./, '');
    if (!d) return '';
    return 'https://www.google.com/s2/favicons?domain=' + encodeURIComponent(d) + '&sz=32';
  }

  function publisherDomain(publisher) {
    var p = String(publisher || '').trim().toLowerCase();
    if (!p) return '';
    var map = (Solar.News && Solar.News.PUBLISHER_BY_DOMAIN) || {};
    var keys = Object.keys(map);
    for (var i = 0; i < keys.length; i++) {
      if (String(map[keys[i]]).toLowerCase() === p) return keys[i];
    }
    return '';
  }

  function canonicalKey(url) {
    try {
      var u = new URL(url);
      var host = u.hostname.toLowerCase().replace(/^www\./, '');
      var path = u.pathname.replace(/\/+$/, '').toLowerCase();
      if (host === 'news.google.com') return 'gnews:' + path;
      return host + path;
    } catch (e) { return String(url || '').toLowerCase(); }
  }

  function titleKey(title) {
    var k = String(title || '').toLowerCase().replace(/[^a-z0-9\u0600-\u06FF]+/g, ' ').trim();
    return k;
  }

  function pubDateLabel(when) {
    if (!when) return '';
    var d = new Date(when);
    if (isNaN(d.getTime())) return '';
    var now = Date.now();
    var age = (now - d.getTime()) / 86400000;
    if (age >= 0 && age < 1) return 'today';
    if (age >= 1 && age < 7) return Math.round(age) + 'd ago';
    if (age >= 7 && age < 365) return Math.round(age / 7) + 'w ago';
    return d.toISOString().slice(0, 10);
  }

  function timeoutFetch(url, ms, opts) {
    opts = opts || {};
    var ctrl = new AbortController();
    var timedOut = false;
    var to = setTimeout(function () { timedOut = true; ctrl.abort(); }, ms || ENGINE_TIMEOUT);
    var parent = opts.signal;
    var onAbort = function () { ctrl.abort(); };
    if (parent) {
      if (parent.aborted) ctrl.abort();
      else parent.addEventListener('abort', onAbort, { once: true });
    }
    var init = { method: opts.method || 'GET', headers: opts.headers || {}, cache: 'no-store', credentials: 'omit', redirect: 'follow', signal: ctrl.signal };
    return fetch(url, init).then(function (res) {
      return res;
    }, function (err) {
      if (timedOut) { var e = new Error('Request timed out'); e.timeout = true; throw e; }
      throw err;
    }).finally(function () {
      clearTimeout(to);
      if (parent) parent.removeEventListener('abort', onAbort);
    });
  }

  async function fetchText(url, ms, opts) {
    var res = await timeoutFetch(url, ms || ENGINE_TIMEOUT, opts);
    if (!res.ok) {
      var e = new Error('HTTP ' + res.status);
      e.status = res.status;
      throw e;
    }
    return await res.text();
  }

  async function fetchJson(url, ms, opts) {
    var text = await fetchText(url, ms, opts);
    return JSON.parse(text);
  }

  function cooldownEngine(id, err) {
    var ms = 45000;
    if (err && err.status === 429) ms = 180000;
    else if (err && (err.status === 401 || err.status === 403)) ms = 300000;
    else if (err && err.timeout) ms = 45000;
    cooldown[id] = Date.now() + ms;
  }

  // ---------------------------------------------------------------- XML / feed helpers
  function parseXml(text) {
    if (!text || typeof DOMParser === 'undefined') return null;
    try {
      var doc = new DOMParser().parseFromString(text, 'text/xml');
      if (!doc || doc.getElementsByTagName('parsererror').length) return null;
      return doc;
    } catch (e) { return null; }
  }

  function childText(el, names) {
    if (!el) return '';
    names = Array.isArray(names) ? names : [names];
    var kids = el.children || [];
    for (var i = 0; i < kids.length; i++) {
      var ln = (kids[i].localName || kids[i].nodeName || '').toLowerCase();
      if (names.indexOf(ln) >= 0) return cleanText(kids[i].textContent || '');
    }
    return '';
  }

  function rssItems(xmlText) {
    var doc = parseXml(xmlText);
    if (!doc) return [];
    var out = [];
    var nodes = doc.getElementsByTagName('item');
    for (var i = 0; i < nodes.length; i++) {
      var n = nodes[i];
      var title = childText(n, 'title');
      var link = childText(n, ['link']);
      if (!link) {
        var lk = n.getElementsByTagName('link')[0];
        if (lk && lk.getAttribute('href')) link = lk.getAttribute('href');
      }
      if (!title || !link) continue;
      out.push({
        title: title,
        url: tidyUrl(link),
        snippet: truncate(childText(n, ['description', 'summary', 'content']), 320),
        published: childText(n, ['pubdate', 'date', 'published', 'updated']),
        source: childText(n, ['source', 'creator'])
      });
    }
    return out.filter(function (x) { return x.title && x.url; });
  }

  function atomEntries(xmlText) {
    var doc = parseXml(xmlText);
    if (!doc) return [];
    var out = [];
    var nodes = doc.getElementsByTagName('entry');
    for (var i = 0; i < nodes.length; i++) {
      var n = nodes[i];
      var title = childText(n, 'title');
      var link = '';
      var links = n.getElementsByTagName('link');
      for (var j = 0; j < links.length; j++) {
        var href = links[j].getAttribute('href') || '';
        var rel = (links[j].getAttribute('rel') || '').toLowerCase();
        if (href && (!rel || rel === 'alternate')) { link = href; break; }
        if (!link && href) link = href;
      }
      if (!link) link = childText(n, 'id');
      if (!title || !link) continue;
      out.push({
        title: title,
        url: tidyUrl(link),
        snippet: truncate(childText(n, ['summary', 'content']), 320),
        published: childText(n, ['published', 'updated'])
      });
    }
    return out.filter(function (x) { return x.title && x.url; });
  }

  // ---------------------------------------------------------------- query helpers / smart gate
  function extractTerms(q) {
    var stop = { the:1,a:1,an:1,is:1,are:1,was:1,were:1,to:1,of:1,in:1,on:1,for:1,and:1,or:1,what:1,when:1,who:1,how:1,why:1,where:1,which:1,do:1,does:1,did:1,can:1,could:1,will:1,would:1,should:1,you:1,your:1,me:1,my:1,i:1,it:1,its:1,please:1,about:1,latest:1,new:1,news:1,today:1,current:1,recent:1 };
    var m = String(q || '').toLowerCase().match(/[a-z0-9\u0600-\u06FF]{2,}/g) || [];
    var out = [], seen = {};
    for (var i = 0; i < m.length; i++) {
      var w = m[i];
      if (stop[w]) continue;
      if (!seen[w]) { seen[w] = 1; out.push(w); }
    }
    return out;
  }

  function hasPersian(t) { return /[\u0600-\u06FF]/.test(String(t || '')); }
  function isNewsQuery(q) {
    return /\b(news|headlines?|today|tonight|breaking|latest|recent|current|world|politics|election|business|market|economy|sports?|weather|happened|happening|announced|release[ds]?|launch(ed)?|update[ds]?)\b/i.test(q);
  }
  function isTechnicalQuery(q) {
    return /\b(github|repo|repository|code|coding|programming|programmer|developer|software|api|sdk|framework|library|package|npm|pip|python|javascript|typescript|java|kotlin|swift|rust|golang|go lang|react|node|css|html|sql|bug|error|exception|exception|open ?source|compiler|runtime|linux|android|ios|macos|windows|electron|compose|docker|kubernetes|ai model|llm)\b/i.test(q);
  }
  function isSpaceQuery(q) {
    return /\b(space|spaceflight|nasa|spacex|starship|rocket|rockets|satellite|astronomy|asteroid|moon|mars|jupiter|saturn|orbit|launch|astronaut|telescope|galaxy|exoplanet)\b/i.test(q);
  }
  function isMediaQuery(q) {
    return /\b(movie|film|tv|television|show|series|season|episode|actor|actress|cast|director|song|album|music|singer|artist|podcast|app|game|anime|manga|book|author|novel)\b/i.test(q);
  }
  function isResearchQuery(q) {
    return /\b(research|study|studies|paper|papers|journal|scientific|science|academic|thesis|literature|cite|citation|clinical trial|meta-analysis|experiment|theory|university)\b/i.test(q);
  }
  function isHealthQuery(q) {
    return /\b(health|medical|medicine|disease|symptom|symptoms|treatment|drug|vaccine|cancer|diabetes|virus|infection|patient|doctor|clinical|brain|heart|sleep|nutrition|diet|fitness|mental)\b/i.test(q);
  }
  function isBookQuery(q) {
    return /\b(book|books|author|novel|novelist|writer|poet|poetry|literature|library|isbn|poem|essay|memoir|biography|published)\b/i.test(q);
  }

  function entityQuery(q) {
    var t = String(q || '').replace(/[?!.,]+$/g, '').trim();
    t = t.replace(/^(who|what|when|where|which|whose|how|is|are|was|were|did|does|do|has|have|will|can)\b\s*/i, '');
    t = t.replace(/^(is|are|was|were) the\b\s*/i, '');
    t = t.replace(/\b(latest|newest|current|recent|today|tonight|news|headlines?|updates?|release[ds]?|launched?|announced?)\b/gi, ' ').replace(/\s+/g, ' ').trim();
    var words = t.split(/\s+/).filter(Boolean).slice(0, 5);
    return words.join(' ') || String(q || '').trim();
  }

  function arxivQuery(q) {
    var terms = extractTerms(q).slice(0, 4);
    if (!terms.length) terms = [String(q || '').replace(/[^A-Za-z0-9]+/g, ' ').trim().split(/\s+/)[0] || 'science'];
    return terms.map(function (t) { return 'all:' + encodeURIComponent(t); }).join('+AND+');
  }

  function cleanQueryText(prompt) {
    var q = String(prompt || '').replace(/[’‘]/g, "'").replace(/\s+/g, ' ').trim();
    if (!q) return '';
    q = q.replace(/\b(news|headlines?|updates?)\s+(about|on|regarding|of)\s+/i, '$1 ');
    var lead = [
      /^(hey|hi|hello|ok|okay|so|well|now)\b[\s,!]+/i,
      /^(please|pls|plz|kindly)\b[\s,!]+/i,
      /^(can|could|would|will|may) you( please)?\b[\s,!]+/i,
      /^(could|can|may) i (ask|know|get)\b[\s,!]+/i,
      /^(tell|show|give|teach|let) me( please)?( about| what| who| when| where| how| the| if)?\b[\s,!]+/i,
      /^(i want to know|i'd like to know|i would like to know|i need to know|i'd like to see|do you know|do you have|i'm wondering|i was wondering|i wonder|wondering|let me know|find out|verify)\b[\s,!]+/i,
      /^(explain|describe|summari[sz]e|list|name|define|overview of)\b[\s,!]+/i,
      /^(what happened|what's happening|what is happening)( in| with| to| for)?\b[\s,!]*/i,
      /^(what is|what's|whats|what are|what was|what were|what will|what would|what does|what do|what did)\b[\s,!]+/i,
      /^(who is|who's|who was|who were|who are|who won|who wins|who will win)\b[\s,!]+/i,
      /^(when is|when was|when did|when will|when does|when do|when's)\b[\s,!]+/i,
      /^(where is|where was|where are|where's|where can i find)\b[\s,!]+/i,
      /^(which|whose|whom)\b[\s,!]+/i,
      /^(how much is|how much are|how much does|how much do|how much was|how much|how many|how old is|how old was|how tall is|how big is|how far is|how long is|how fast is|how hot is|how cold is|how is|how's|how are|how do|how does|how did|how can|how to)\b[\s,!]+/i,
      /^(is|are|was|were|do|does|did|has|have|had|can|could|will|would) (there|it|the|any)\b[\s,!]+/i,
      /^(search( for| the web| online| the internet)?|look up|lookup|google( for)?|bing( for)?|find( online| on the web| information( about| on)?| info( about| on)?| details( about| on)?)?|check online|search online|browse( for)?)\b[\s,!]+/i,
      /^(and|but|also|now|so|ok so)\b[\s,!]+/i,
      /^(about|on|regarding|as for)\b[\s,!]+/i,
      /^the\s+(?=\S+\s+\S+)/i,
      /^(سلام|درود|لطفا|لطفاً|میشه|می‌شه|می‌تونی|می‌تونی برام|می‌خوام بدونم|میخوام بدونم|بگو|برام بگو|بگو به من|به من بگو|آیا|خب|خب پس)(\s+سولار)?[\s،,!؟]+/i
    ];
    for (var guard = 0; guard < 8; guard++) {
      var changed = false;
      for (var i = 0; i < lead.length; i++) {
        var m = lead[i].exec(q);
        if (m && m[0].length) { q = q.slice(m[0].length).trim(); changed = true; }
      }
      if (!changed) break;
    }
    q = q.replace(/\b(right now|at the moment|at this moment|as of now|as of today|for me|please|pls|plz|thanks|thank you|if possible|currently|today's|today|tonight|now|asap)\b/gi, ' ');
    q = q.replace(/\s+/g, ' ').trim();
    q = q.replace(/^['’]s\b\s*/i, '');
    q = q.replace(/^[\s?؟!.,،;:"'()\-–—]+|[\s?؟!.,،;:"'()\-–—]+$/g, '');
    return q.replace(/\s+/g, ' ').trim();
  }

  function previousUserText(history, current) {
    var cur = String(current || '').trim();
    if (!history || !history.length) return '';
    for (var i = history.length - 1; i >= 0; i--) {
      var m = history[i];
      if (!m || m.role !== 'user') continue;
      var t = String(m.content || '').trim();
      if (!t || t === cur) continue;
      return t;
    }
    return '';
  }

  function isEllipticalPrompt(text) {
    if (/\b(it|its|it's|they|them|their|theirs|he|him|his|she|her|hers|this|that|these|those|there)\b/i.test(text)) return true;
    var words = String(text || '').toLowerCase().replace(/[^a-z0-9\u0600-\u06FF\s]/g, ' ').split(/\s+/).filter(function (w) { return w && w.length > 1 && !/^(the|a|an|is|are|was|were|of|to|in|on|for|and|or|what|when|who|how|why)$/.test(w); });
    if (words.length <= 2) return true;
    return /^(and|what about|how about|also|but|or|plus)\b/i.test(text);
  }

  function buildQuery(prompt, history) {
    var raw = String(prompt || '').trim();
    if (!raw) return '';
    var q = cleanQueryText(raw);
    if (!q) q = raw.replace(/\s+/g, ' ').trim();
    if (history && history.length && isEllipticalPrompt(q.toLowerCase())) {
      var prev = previousUserText(history, raw);
      if (prev) {
        var p = cleanQueryText(prev);
        if (!p) p = prev;
        if (p) {
          var seen = {};
          p.toLowerCase().split(/\W+/).forEach(function (w) { if (w) seen[w] = 1; });
          var skip = { it:1, its:1, "it's":1, they:1, them:1, their:1, he:1, him:1, his:1, she:1, her:1, this:1, that:1, these:1, those:1, one:1, ones:1 };
          var extra = [];
          q.split(/\s+/).forEach(function (tok) {
            var k = tok.toLowerCase().replace(/[.,?!؟]/g, '');
            if (k.length > 1 && !skip[k] && !seen[k]) { seen[k] = 1; extra.push(tok); }
          });
          q = (p + (extra.length ? ' ' + extra.join(' ') : '')).trim();
        }
      }
    }
    q = q.replace(/^(?:the\s+)?(?:latest|newest|current|new)\s+version\s+of\s+(.+)$/i, 'latest $1 version');
    if (q.length > 160) {
      var cut = q.lastIndexOf(' ', 160);
      q = q.slice(0, cut > 60 ? cut : 160).trim();
    }
    return q;
  }

  // Ported from Solar.Core SearchBrain (Windows 6.1.0 / Android 3.4.7).
  var GREETING_ONLY = /^(hi|hello|hey|yo|salam|سلام|درود|صبح بخیر|عصر بخیر|شب بخیر|good (morning|afternoon|evening)|thanks|thank you|thx|ok|okay|ممنون|مرسی|تشکر|سپاس|بله|باشه|اوکی)(?:[\s,!،?؟]+(?:there|how are you(?: doing)?|how's it going|what's up|whats up|who are you|you there|are you there|darlex|solar|چطوری|خوبی|حالت چطوره|سولار))*[!.,،?؟\s]*$/i;
  var GREETING_START = /^(hi|hello|hey|yo|good (morning|afternoon|evening)|salam|سلام)\b/i;
  var FOLLOW_UP_ONLY = /^(yes|yeah|yep|no|nope|ok|okay|sure|continue|go on|keep going|more|shorter|longer|again|try again|regenerate|explain( more| further)?|elaborate|simplify|summari[sz]e|make it (shorter|longer|simpler|clearer)|more (detail|details)|tell me more|how so|why|really|perfect|great|good|nice|cool|awesome|ادامه( بده)?|بیشتر|کوتاه‌تر|کوتاه تر|توضیح بده|خلاصه کن|بعدی)[!.?؟\s]*$/i;
  var GENERAL_CONCEPT = /^(how|why)\s+(does|do|did|is|are|can|could|should|would|will)\b|^(explain|describe|define|tell me about|compare|summarize|what's the difference between|what is the difference between)\b/i;
  var GENERAL_WHAT_IS = /^(what|who)\s+(is|are|was|were|does|do|did)\s+(a|an|the)?\s*\w+/i;
  var IDENTITY_ONLY = /^(who are you|who r u|what are you|what are your (capabilities|abilities|features)|what can you do|what is your name|what's your name|whats your name|who made you|who created you|who developed you|who built you|who owns you|who is your (developer|maker|creator|owner)|what (language )?model are you( using)?|what model (are you|do you use|powers you)|which (language )?model( are you| do you use)?|what company (developed|made|built|owns) you|what company are you from|where are you( based| located| from)?|where do you live|what is your (location|company|developer)|introduce yourself|tell me about yourself|what is your full introduction|give me your (full )?introduction|are you (an? )?(ai|artificial intelligence|human|robot|chatgpt|gpt|gemini|claude)|are you (really )?solar|what is solar( ultra)?|who is solar)\b.*[?.!؟\s]*$/i;
  var SMALL_TALK_ONLY = /^(how are you(?: doing)?|how's it going|how do you do|what's up|whats up|who are you|you there|are you there)[!.،?؟\s]*$/i;
  var REWRITE_ONLY = /^(rewrite|rephrase|paraphrase|translate|proofread|polish|shorten|summari[sz]e|make (this|it) (more )?(polite|formal|casual|concise|shorter|clearer))\b|^(fix|correct|improve|edit|update)\b.*\b(grammar|spelling|typos|text|paragraph|email|sentence|essay|letter|message|code|prompt)\b|^(ترجمه|بازنویسی|ویرایش|اصلاح|خلاصه)(\s|$)/i;
  var CODE_TASK = /^(write|create|implement|build|fix|debug|refactor|generate|code|make|add|change|modify)\b.*\b(function|class|method|code|script|program|app|component|composable|query|sql|regex|algorithm|bug|error|exception|test|endpoint|api)\b/i;
  var EXPLICIT_SEARCH = /\b(search|google|look up|lookup|online|on the internet|news|weather|forecast|price|prices|stock|score|release date|today|tonight|yesterday|tomorrow)\b/i;
  var ADVICE_ONLY = /\b(explain|define the concept|how to (write|make|create|build|code|fix|learn)|how (do|can|should) (i|you) (learn|write|make|create|build|code|fix)|write (a|an|some)|give me (an? )?(example|idea)|recipe for|suggest (some )?ideas?|motivat|essay|poem|story)\b/i;
  var LIVE_CODING = /\b(latest|newest|current|release date|changelog|change ?log|what's new|whats new|deprecated|migration|upgrade guide|breaking changes)\b/i;
  var QUESTION_WORD = /^(who|what|when|where|which|whose|how|is|are|was|were|did|does|do|has|have|will|can)\b/i;
  var WEB_STRONG = /\b(news|headline|headlines|today|tonight|yesterday|tomorrow|latest|recent|recently|current|currently|now|nowadays|weather|forecast|temperature|humidity|rainfall|snowfall|storm|hurricane|earthquake|price|prices|pricing|cost|stock|stocks|share price|market cap|marketcap|ticker|nasdaq|dow jones|s&p 500|crypto|cryptocurrency|bitcoin|btc|ethereum|eth|dogecoin|solana|xrp|ripple|cardano|tether|binance|exchange rate|exchange rates|forex|usd|eur|gbp|jpy|cny|aed|irr|score|scores|scoreboard|livescore|fixture|fixtures|standings|league table|tournament|match result|match score|live match|final score|release|released|release date|trailer|teaser|premiere|updated|upgraded|version|versions|specs|specifications|launch|launched|announced|announcement|trending|breaking|live (news|scores?|results?|updates?|stream|coverage|match|price)|polls|election|elections|search|google|bing|look up|lookup)\b/i;
  var WEB_TIME = /\b(this week|this month|this year|next week|next month|right now|at the moment|as of (today|now)|so far|up to date|up-to-date|these days)\b/i;
  var WEB_FACT = /\b(who is|who was|who's|who are|who won|who wins|who will win|who leads|who owns|who made|who created|who invented|who discovered|who wrote|who sings|who plays|what happened|what's happening|what is happening|what is the current|what is the latest|what's the latest|what is the newest|what year|what date|what's new|when did|when is|when was|when's|when will|when does|where is|where was|where's|where are|where can i (find|buy|watch|stream)|how much|how old is|how old was|how tall is|how far is|how big is|how long is|how fast is|how hot is|how cold is|how many people|look up|find online|search online|search the web|on the web|on the internet|check online|population of|capital of|ceo of|founder of|owner of|net worth|president of|prime minister|mayor of|governor of|leader of|head of|richest|weather in|weather for|weather like|forecast for|temperature in|score of|score for|result of|results of|final score|next (game|match|event|release|launch|episode|season)|release date|release time|current version|latest version|newest version|current price|latest price|stock price|share price|market cap|exchange rate)\b/i;
  var WEB_YEAR = /\b20(2[4-9]|30)\b/;
  var WEB_I18N = /(اخبار|خبر|امروز|امشب|دیروز|فردا|الان|الآن|اکنون|فعلی|جدیدترین|آخرین|تازه‌ترین|تازه ترین|به‌روزرسانی|بروزرسانی|قیمت|نرخ|قیمت ارز|نرخ ارز|ارز دیجیتال|دلار|یورو|درهم|پوند|بیت‌کوین|بیت کوین|بیتکوین|اتریوم|بورس|سهام|رمزارز|هوا|آب و هوا|آب‌وهوا|پیش‌بینی هوا|پیش بینی هوا|دما|باران|برف|نتیجه|نتایج|بازی|لیگ|امتیاز|جدول|گلزنی|گل اول|نسخه|انتشار|منتشر|رونمایی|معرفی|جستجو|جست‌وجو|سرچ|گوگل|اینترنت|آنلاین|رئیس‌جمهور|رئیس جمهور|نخست‌وزیر|نخست وزیر|مدیرعامل|مدیر عامل|بنیان‌گذار|بنیانگذار|مالک|چه کسی|کیست|چیست|کجاست|چند|چه زمانی|چه موقع|أخبار|اليوم|الآن|الطقس|سعر|أسعار|نتيجة|نتائج|مباراة|أحدث|آخر|بحث|جوجل|رئيس|من هو|متى|أين|نسخة)/;
  var WEB_BROAD = /\b(meaning|definition|biography|history of|founded|founder|capital|population|net worth|height|born|died|cast|episode|episodes|season|schedule|timetable|timezone|distance|directions|near me|best |top \d+|review|reviews|comparison|compare|vs\.?|versus|symptoms|causes|treatment|side effects|ingredients|recipe|how to|tutorial|guide|requirements|compatibility|specifications|specs|features|pricing|free trial|discount|coupon|open now|opening hours|address|phone number|contact|tickets?|booking|trailer|lyrics|album|box office|election|poll|ranking|rankings|leaderboard|table|fixtures?|results?)\b|(معنی|تعریف|تاریخچه|بنیان‌گذار|جمعیت|قد|متولد|بیوگرافی|بازیگران|فصل|زمان‌بندی|فاصله|آدرس|شماره تلفن|ساعت کاری|قیمت|بلیط|نقد|مقایسه)/i;
  var URL_RE = /(?:(?:https?:\/\/|www\.)[^\s<>"']+|\b[a-z0-9][a-z0-9\-]*(?:\.[a-z0-9\-]+)*\.(?:com|org|net|io|ai|dev|app|ir|co|uk|gov|edu|me|tv|news|info|biz|xyz|tech|online|site|store|blog)(?:\/[^\s<>"']*)?)/gi;

  function extractUrls(text) {
    var list = [];
    var raw = String(text || '');
    var m;
    URL_RE.lastIndex = 0;
    while ((m = URL_RE.exec(raw))) {
      var u = tidyUrl(m[0]);
      if (!u || u.length < 6) continue;
      if (!list.some(function (x) { return x.toLowerCase() === u.toLowerCase(); })) list.push(u);
    }
    return list;
  }

  function isPureMath(prompt) {
    var raw = String(prompt || '').trim();
    if (!raw) return false;
    var t = raw.toLowerCase().replace(/^(what is|what's|whats|what are|calculate|compute|evaluate|solve|how much is|how much|please)\b/, '').trim();
    t = t.replace(/[?=]/g, '').trim();
    if (!t || !/\d/.test(t)) return false;
    t = t.replace(/×/g, '*').replace(/÷/g, '/');
    var pct = /^([\d.]+)\s*%\s*of\s*([\d.]+)$/.exec(t);
    if (pct) return true;
    if (!/^[-+*/%().,\s\d]+$/.test(t)) return false;
    if (!/[+\-*/%]/.test(t)) return false;
    return true;
  }

  function looksLikeEntityQuestion(raw) {
    var t = String(raw || '').trim();
    if (t.indexOf('?') < 0 || t.length > 140) return false;
    var lower = t.toLowerCase();
    if (ADVICE_ONLY.test(lower)) return false;
    if (!QUESTION_WORD.test(lower)) return false;
    var words = t.split(/\s+/);
    for (var i = 1; i < words.length; i++) {
      var w = words[i].replace(/^[.,?!'"():;\-]+|[.,?!'"():;\-]+$/g, '');
      if (w.length >= 2 && /[A-Z]/.test(w[0]) && /[A-Za-z]/.test(w.slice(1))) return true;
    }
    return false;
  }

  function shouldRun(prompt, history) {
    var raw = String(prompt || '').trim();
    if (!raw) return false;
    var text = raw.toLowerCase();
    if (GREETING_ONLY.test(text)) return false;
    if (text.length <= 48 && GREETING_START.test(text) && !WEB_STRONG.test(text) && !WEB_FACT.test(text)) return false;
    if (FOLLOW_UP_ONLY.test(text)) return false;
    if (IDENTITY_ONLY.test(text)) return false;
    if (SMALL_TALK_ONLY.test(text)) return false;
    if (extractUrls(raw).length > 0) return true;
    if (isPureMath(text)) return false;
    var i18n = WEB_I18N.test(text);
    var fresh = WEB_STRONG.test(text) || WEB_TIME.test(text);
    var fact = WEB_FACT.test(text) || WEB_YEAR.test(text);
    if (text.indexOf('```') >= 0 && !fresh && !i18n && !EXPLICIT_SEARCH.test(text) && !fact) return false;
    if (REWRITE_ONLY.test(text) && !fresh && !i18n && !fact && raw.indexOf('?') < 0) return false;
    if (CODE_TASK.test(text) && !i18n && !fact && !EXPLICIT_SEARCH.test(text)) {
      var liveAsk = WEB_TIME.test(text) || raw.indexOf('?') >= 0 || LIVE_CODING.test(text);
      if (!liveAsk) return false;
    }
    if (fresh || i18n) return true;
    if (fact) return true;
    if (GENERAL_CONCEPT.test(text)) return false;
    if (looksLikeEntityQuestion(raw)) return true;
    if (WEB_BROAD.test(text)) return true;
    if (GENERAL_WHAT_IS.test(text) && !fresh && !fact && !i18n) return false;
    if (!ADVICE_ONLY.test(text) && (raw.indexOf('?') >= 0 || QUESTION_WORD.test(text))) {
      var words = text.trim().split(/\s+/);
      if (words.length >= 2 && raw.length >= 8 && raw.length <= 400) return true;
    }
    if (history && history.length && isEllipticalPrompt(text)) {
      var prev = previousUserText(history, raw);
      if (prev && shouldRun(prev, null)) return true;
    }
    return false;
  }

  // ---------------------------------------------------------------- engine implementations
  async function runBingWeb(q, opts) {
    var feed = 'https://www.bing.com/search?format=rss&count=10&q=' + encodeURIComponent(q);
    var text = await fetchText(PROXY + feed, opts.timeoutMs || 7000, { signal: opts.signal });
    return rssItems(text).slice(0, 10).map(function (it) {
      var d = domainOf(it.url);
      return { title: it.title, url: it.url, snippet: it.snippet, published: it.published, publisher: it.source || publisherFromDomain(d), domain: d };
    });
  }

  function unwrapBingLink(link) {
    var u = tidyUrl(link);
    if (!u) return '';
    try {
      var x = new URL(u);
      if (/bing\.com$/i.test(x.hostname) && /\/news\/apiclick/i.test(x.pathname)) {
        var target = x.searchParams.get('url');
        if (isHttp(target)) return tidyUrl(target);
      }
    } catch (e) {}
    return u;
  }

  async function runBingNews(q, opts) {
    var feed = 'https://www.bing.com/news/search?format=rss&q=' + encodeURIComponent(q);
    var text = await fetchText(PROXY + feed, opts.timeoutMs || 7000, { signal: opts.signal });
    return rssItems(text).slice(0, 10).map(function (it) {
      var url = unwrapBingLink(it.url);
      var d = domainOf(url);
      return { title: it.title, url: url, snippet: it.snippet, published: it.published, publisher: it.source || publisherFromDomain(d), domain: d };
    }).filter(function (x) { return x.title && x.url; });
  }

  async function runBBC(q, opts) {
    var feed = 'https://feeds.bbci.co.uk/news/rss.xml';
    var text = await fetchText(PROXY + feed, opts.timeoutMs || 7000, { signal: opts.signal });
    return rssItems(text).slice(0, 10).map(function (it) {
      return { title: it.title, url: it.url, snippet: it.snippet, published: it.published, publisher: 'BBC News', domain: domainOf(it.url) || 'bbc.com' };
    });
  }

  async function runGoogleNews(q, opts) {
    // Google News RSS expects '+' for spaces; %20 can make the feed unreadable through relays.
    var qEnc = encodeURIComponent(q).replace(/%20/g, '+');
    var feed = 'https://news.google.com/rss/search?hl=en-US&gl=US&ceid=US:en&q=' + qEnc;
    var url = FEED_JSON + encodeURIComponent(feed) + '&limit=10';
    var j = await fetchJson(url, opts.timeoutMs || 7500, { signal: opts.signal });
    var items = (j && j.items) || [];
    var out = [];
    items.forEach(function (it) {
      var title = cleanText(it.title || '');
      var link = tidyUrl(it.link || '');
      if (!title || !link) return;
      var pub = '';
      var dash = title.lastIndexOf(' - ');
      if (dash > 10) {
        pub = title.slice(dash + 3).trim();
        title = title.slice(0, dash).trim();
      }
      var summary = cleanText(it.summary || it.description || '');
      if (summary === title || summary.indexOf(title) === 0 && summary.length < title.length + 8) summary = '';
      var d = publisherDomain(pub) || domainOf(link) || 'news.google.com';
      out.push({ title: title, url: link, snippet: truncate(summary, 280), published: it.publishedAt || it.pubDate || '', publisher: pub || publisherFromDomain(d), domain: d });
    });
    return out;
  }

  async function runWikipedia(q, opts, lang) {
    var api = 'https://' + lang + '.wikipedia.org/w/api.php?action=query&list=search&srlimit=6&format=json&origin=*&srsearch=' + encodeURIComponent(q);
    var j = await fetchJson(api, opts.timeoutMs || 6000, { signal: opts.signal });
    var arr = (j && j.query && j.query.search) || [];
    return arr.map(function (r) {
      return {
        title: cleanText(r.title || ''),
        url: 'https://' + lang + '.wikipedia.org/wiki/' + encodeURIComponent(String(r.title || '').replace(/ /g, '_')),
        snippet: truncate(cleanText(r.snippet || ''), 300),
        published: '',
        publisher: 'Wikipedia',
        domain: lang + '.wikipedia.org'
      };
    }).filter(function (x) { return x.title && x.url; });
  }

  async function runWikidata(q, opts) {
    var eq = entityQuery(q);
    var api = 'https://www.wikidata.org/w/api.php?action=wbsearchentities&search=' + encodeURIComponent(eq) + '&language=en&uselang=en&limit=6&format=json&origin=*';
    var j = await fetchJson(api, opts.timeoutMs || 6000, { signal: opts.signal });
    var arr = (j && j.search) || [];
    return arr.map(function (r) {
      var label = cleanText(r.label || r.id || '');
      var desc = cleanText(r.description || '');
      var url = isHttp(r.concepturi) ? r.concepturi : 'https://www.wikidata.org/wiki/' + encodeURIComponent(r.id || '');
      return { title: label, url: url, snippet: truncate(desc, 260), published: '', publisher: 'Wikidata', domain: 'wikidata.org' };
    }).filter(function (x) { return x.title && x.url; });
  }

  async function runHN(q, opts) {
    var api = 'https://hn.algolia.com/api/v1/search?query=' + encodeURIComponent(q) + '&tags=story&hitsPerPage=8';
    var j = await fetchJson(api, opts.timeoutMs || 6000, { signal: opts.signal });
    return (j && j.hits || []).map(function (h) {
      var url = isHttp(h.url) ? h.url : ('https://news.ycombinator.com/item?id=' + (h.objectID || ''));
      var d = domainOf(url);
      var extra = cleanText(h.story_text || '');
      var meta = (h.points != null ? h.points + ' points' : '') + (h.num_comments != null ? ' · ' + h.num_comments + ' comments' : '');
      return {
        title: cleanText(h.title || ''),
        url: url,
        snippet: truncate((extra ? extra + ' · ' : '') + meta, 300),
        published: h.created_at || '',
        publisher: d === 'news.ycombinator.com' ? 'Hacker News' : publisherFromDomain(d),
        domain: d || 'news.ycombinator.com'
      };
    }).filter(function (x) { return x.title && x.url; });
  }

  async function runStackExchange(q, opts) {
    var api = 'https://api.stackexchange.com/2.3/search/advanced?order=desc&sort=relevance&q=' + encodeURIComponent(q) + '&site=stackoverflow&pagesize=6&filter=withbody';
    var j = await fetchJson(api, opts.timeoutMs || 6500, { signal: opts.signal });
    return (j && j.items || []).map(function (it) {
      return {
        title: cleanText(it.title || ''),
        url: isHttp(it.link) ? it.link : '',
        snippet: truncate(cleanText(it.body || ''), 300),
        published: it.creation_date ? new Date(it.creation_date * 1000).toISOString() : '',
        publisher: 'Stack Overflow',
        domain: 'stackoverflow.com'
      };
    }).filter(function (x) { return x.title && x.url; });
  }

  async function runGithubRepos(q, opts) {
    var api = 'https://api.github.com/search/repositories?q=' + encodeURIComponent(q) + '&per_page=6';
    var j = await fetchJson(api, opts.timeoutMs || 6500, { signal: opts.signal });
    return (j && j.items || []).map(function (it) {
      var meta = [];
      if (it.language) meta.push(it.language);
      if (it.stargazers_count != null) meta.push('★ ' + it.stargazers_count);
      if (it.description) meta.unshift(cleanText(it.description));
      return {
        title: it.full_name || '',
        url: isHttp(it.html_url) ? it.html_url : '',
        snippet: truncate(meta.join(' · '), 300),
        published: it.updated_at || '',
        publisher: 'GitHub', domain: 'github.com'
      };
    }).filter(function (x) { return x.title && x.url; });
  }

  async function runGithubIssues(q, opts) {
    var api = 'https://api.github.com/search/issues?q=' + encodeURIComponent(q) + '&per_page=6';
    var j = await fetchJson(api, opts.timeoutMs || 6500, { signal: opts.signal });
    return (j && j.items || []).map(function (it) {
      var body = truncate(cleanText(it.body || ''), 220);
      return {
        title: cleanText(it.title || ''),
        url: isHttp(it.html_url) ? it.html_url : '',
        snippet: truncate(body + (it.state ? ' · ' + it.state : ''), 300),
        published: it.created_at || '',
        publisher: 'GitHub', domain: 'github.com'
      };
    }).filter(function (x) { return x.title && x.url; });
  }

  async function runArxiv(q, opts) {
    var url = 'https://export.arxiv.org/api/query?search_query=' + arxivQuery(q) + '&start=0&max_results=5';
    var text = await fetchText(PROXY + url, opts.timeoutMs || 7500, { signal: opts.signal });
    return atomEntries(text).slice(0, 5).map(function (it) {
      return { title: it.title, url: it.url, snippet: it.snippet, published: it.published, publisher: 'arXiv', domain: 'arxiv.org' };
    });
  }

  async function runOpenAlex(q, opts) {
    var api = 'https://api.openalex.org/works?search=' + encodeURIComponent(q) + '&per-page=6';
    var j = await fetchJson(api, opts.timeoutMs || 7500, { signal: opts.signal });
    return (j && j.results || []).map(function (w) {
      var url = '';
      if (w.doi) url = tidyUrl(w.doi);
      if (!url && w.primary_location && isHttp(w.primary_location.landing_page_url)) url = w.primary_location.landing_page_url;
      if (!url && isHttp(w.id)) url = w.id;
      if (!url) return null;
      var abstract = '';
      if (w.abstract_inverted_index) {
        var pos = {};
        Object.keys(w.abstract_inverted_index).forEach(function (word) {
          (w.abstract_inverted_index[word] || []).forEach(function (i) { pos[i] = word; });
        });
        var keys = Object.keys(pos).map(Number).sort(function (a, b) { return a - b; });
        abstract = keys.map(function (k) { return pos[k]; }).join(' ');
      }
      var venue = (w.primary_location && w.primary_location.source && w.primary_location.source.display_name) || '';
      var d = domainOf(url);
      return {
        title: cleanText(w.display_name || w.title || ''),
        url: url,
        snippet: truncate(cleanText(abstract || ([venue, w.publication_year].filter(Boolean).join(' · '))), 300),
        published: w.publication_date || (w.publication_year ? w.publication_year + '-01-01' : ''),
        publisher: venue || 'OpenAlex',
        domain: d || 'openalex.org'
      };
    }).filter(function (x) { return x && x.title && x.url; });
  }

  async function runPubMed(q, opts) {
    var base = 'https://eutils.ncbi.nlm.nih.gov/entrez/eutils/';
    var es = await fetchJson(base + 'esearch.fcgi?db=pubmed&term=' + encodeURIComponent(q) + '&retmode=json&retmax=6', 5000, { signal: opts.signal });
    var ids = (es && es.esearchresult && es.esearchresult.idlist) || [];
    if (!ids.length) return [];
    var sum = await fetchJson(base + 'esummary.fcgi?db=pubmed&id=' + encodeURIComponent(ids.join(',')) + '&retmode=json', 5000, { signal: opts.signal });
    var res = (sum && sum.result) || {};
    var order = res.uids || ids;
    var out = [];
    order.forEach(function (id) {
      var r = res[id];
      if (!r) return;
      var title = cleanText((r.title || '').replace(/<[^>]+>/g, ''));
      if (!title) return;
      var journal = cleanText(r.fulljournalname || r.source || '');
      var date = r.pubdate || r.epubdate || '';
      out.push({
        title: title,
        url: 'https://pubmed.ncbi.nlm.nih.gov/' + encodeURIComponent(id) + '/',
        snippet: truncate([journal, date, r.sortfirstauthor].filter(Boolean).join(' · '), 280),
        published: date,
        publisher: journal || 'PubMed',
        domain: 'pubmed.ncbi.nlm.nih.gov'
      });
    });
    return out;
  }

  async function runOpenLibrary(q, opts) {
    var api = 'https://openlibrary.org/search.json?q=' + encodeURIComponent(q) + '&limit=6&fields=title,key,author_name,first_publish_year,subject';
    var j = await fetchJson(api, opts.timeoutMs || 7000, { signal: opts.signal });
    return (j && j.docs || []).map(function (d) {
      var authors = Array.isArray(d.author_name) ? d.author_name.slice(0, 2).join(', ') : '';
      var subjects = Array.isArray(d.subject) ? d.subject.slice(0, 3).join(', ') : '';
      return {
        title: cleanText(d.title || ''),
        url: 'https://openlibrary.org' + (d.key || ''),
        snippet: truncate([authors, d.first_publish_year ? 'first published ' + d.first_publish_year : '', subjects].filter(Boolean).join(' · '), 280),
        published: d.first_publish_year ? String(d.first_publish_year) : '',
        publisher: 'Open Library',
        domain: 'openlibrary.org'
      };
    }).filter(function (x) { return x.title && x.url; });
  }

  async function runSpaceflight(q, opts) {
    var api = 'https://api.spaceflightnewsapi.net/v4/articles/?search=' + encodeURIComponent(q) + '&limit=6';
    var j = await fetchJson(api, opts.timeoutMs || 6000, { signal: opts.signal });
    return (j && j.results || []).map(function (a) {
      var d = domainOf(a.url) || 'spaceflightnewsapi.net';
      return {
        title: cleanText(a.title || ''),
        url: isHttp(a.url) ? a.url : '',
        snippet: truncate(cleanText(a.summary || ''), 300),
        published: a.published_at || '',
        publisher: a.news_site || publisherFromDomain(d),
        domain: d
      };
    }).filter(function (x) { return x.title && x.url; });
  }

  async function runItunes(q, opts) {
    var api = 'https://itunes.apple.com/search?term=' + encodeURIComponent(q) + '&media=all&limit=6';
    var j = await fetchJson(api, opts.timeoutMs || 6500, { signal: opts.signal });
    return (j && j.results || []).map(function (it) {
      var title = cleanText(it.trackName || it.collectionName || it.artistName || '');
      var url = it.trackViewUrl || it.collectionViewUrl || it.artistViewUrl || '';
      var d = domainOf(url);
      return {
        title: title,
        url: isHttp(url) ? url : '',
        snippet: truncate([it.artistName, it.kind, it.primaryGenreName, it.releaseDate ? String(it.releaseDate).slice(0, 10) : ''].filter(Boolean).join(' · '), 260),
        published: it.releaseDate || '',
        publisher: 'iTunes', domain: d || 'itunes.apple.com'
      };
    }).filter(function (x) { return x.title && x.url; });
  }

  async function runTVMaze(q, opts) {
    var api = 'https://api.tvmaze.com/search/shows?q=' + encodeURIComponent(q);
    var arr = await fetchJson(api, opts.timeoutMs || 6500, { signal: opts.signal });
    return (Array.isArray(arr) ? arr : []).map(function (it) {
      var sh = it && it.show || {};
      return {
        title: cleanText(sh.name || ''),
        url: isHttp(sh.url) ? sh.url : '',
        snippet: truncate(cleanText(sh.summary || [sh.type, sh.language, sh.premiered].filter(Boolean).join(' · ')), 280),
        published: sh.premiered || '',
        publisher: 'TVmaze', domain: 'tvmaze.com'
      };
    }).filter(function (x) { return x.title && x.url; });
  }

  async function runCrossref(q, opts) {
    var api = 'https://api.crossref.org/works?query=' + encodeURIComponent(q) + '&rows=6&select=title,URL,DOI,abstract,container-title,published';
    var j = await fetchJson(api, opts.timeoutMs || 7500, { signal: opts.signal });
    return ((j && j.message && j.message.items) || []).map(function (it) {
      var title = Array.isArray(it.title) ? it.title[0] : (it.title || '');
      var url = it.URL || (it.DOI ? 'https://doi.org/' + it.DOI : '');
      var container = Array.isArray(it['container-title']) ? it['container-title'][0] : (it['container-title'] || '');
      var pub = '';
      var dp = it.published && it.published['date-parts'];
      if (dp && dp[0]) pub = dp[0].join('-');
      var abstract = cleanText(it.abstract || '');
      return {
        title: cleanText(title || ''),
        url: isHttp(url) ? url : '',
        snippet: truncate(abstract || container, 300),
        published: pub,
        publisher: container || 'Crossref',
        domain: domainOf(url) || 'crossref.org'
      };
    }).filter(function (x) { return x.title && x.url; });
  }

  async function runEuropePMC(q, opts) {
    var api = 'https://www.ebi.ac.uk/europepmc/webservices/rest/search?query=' + encodeURIComponent(q) + '&format=json&pageSize=6';
    var j = await fetchJson(api, opts.timeoutMs || 7500, { signal: opts.signal });
    return ((j && j.resultList && j.resultList.result) || []).map(function (r) {
      var url = r.doi ? 'https://doi.org/' + r.doi : (r.pmid ? 'https://pubmed.ncbi.nlm.nih.gov/' + r.pmid + '/' : '');
      if (!url && r.id) url = 'https://europepmc.org/article/' + (r.source || 'MED') + '/' + r.id;
      var d = domainOf(url) || 'europepmc.org';
      return {
        title: cleanText(r.title || ''),
        url: isHttp(url) ? url : '',
        snippet: truncate(cleanText(r.abstractText || [r.journalTitle, r.pubYear].filter(Boolean).join(' · ')), 300),
        published: r.pubYear ? r.pubYear + '-01-01' : '',
        publisher: r.journalTitle || 'Europe PMC',
        domain: d
      };
    }).filter(function (x) { return x.title && x.url; });
  }

  var ENGINES = [
    { id: 'bing-web', name: 'Bing Web', weight: 1.28, timeout: 7000, run: runBingWeb },
    { id: 'google-news', name: 'Google News', weight: 1.32, timeout: 7500, run: runGoogleNews },
    { id: 'bing-news', name: 'Bing News', weight: 1.22, timeout: 7000, run: runBingNews, when: isNewsQuery },
    { id: 'bbc-news', name: 'BBC News', weight: 1.06, timeout: 7000, run: runBBC, when: isNewsQuery },
    { id: 'wikipedia-en', name: 'Wikipedia EN', weight: 1.38, timeout: 6000, run: function (q, o) { return runWikipedia(q, o, 'en'); } },
    { id: 'wikipedia-fa', name: 'Wikipedia FA', weight: 1.30, timeout: 6000, run: function (q, o) { return runWikipedia(q, o, 'fa'); }, when: hasPersian },
    { id: 'wikipedia-ar', name: 'Wikipedia AR', weight: 1.30, timeout: 6000, run: function (q, o) { return runWikipedia(q, o, 'ar'); }, when: hasPersian },
    { id: 'wikidata', name: 'Wikidata', weight: 0.98, timeout: 6000, run: runWikidata },
    { id: 'hacker-news', name: 'Hacker News', weight: 0.94, timeout: 6000, run: runHN, when: function (q) { return isTechnicalQuery(q) || isNewsQuery(q); } },
    { id: 'stackexchange', name: 'Stack Exchange', weight: 0.92, timeout: 6500, run: runStackExchange, when: isTechnicalQuery },
    { id: 'github-repos', name: 'GitHub Repositories', weight: 0.96, timeout: 6500, run: runGithubRepos, when: isTechnicalQuery },
    { id: 'github-issues', name: 'GitHub Issues', weight: 0.90, timeout: 6500, run: runGithubIssues, when: isTechnicalQuery },
    { id: 'arxiv', name: 'arXiv', weight: 1.02, timeout: 7500, run: runArxiv, when: function (q) { return isTechnicalQuery(q) || isResearchQuery(q) || isSpaceQuery(q) || isHealthQuery(q); } },
    { id: 'openalex', name: 'OpenAlex', weight: 0.98, timeout: 7500, run: runOpenAlex, when: function (q) { return isTechnicalQuery(q) || isResearchQuery(q) || isHealthQuery(q) || isSpaceQuery(q); } },
    { id: 'pubmed', name: 'PubMed', weight: 0.94, timeout: 7000, run: runPubMed, when: function (q) { return isHealthQuery(q) || isResearchQuery(q); } },
    { id: 'openlibrary', name: 'Open Library', weight: 0.82, timeout: 7000, run: runOpenLibrary, when: isBookQuery },
    { id: 'spaceflight', name: 'Spaceflight News', weight: 0.98, timeout: 6000, run: runSpaceflight, when: isSpaceQuery },
    { id: 'itunes', name: 'iTunes', weight: 0.78, timeout: 6500, run: runItunes, when: isMediaQuery },
    { id: 'tvmaze', name: 'TVmaze', weight: 0.74, timeout: 6500, run: runTVMaze, when: isMediaQuery },
    { id: 'crossref', name: 'Crossref', weight: 0.90, timeout: 7500, run: runCrossref, when: isResearchQuery },
    { id: 'europepmc', name: 'Europe PMC', weight: 0.92, timeout: 7500, run: runEuropePMC, when: isHealthQuery }
  ];

  // ---------------------------------------------------------------- search + ranking
  function isPrimaryWebEngine(engines) {
    return engines && engines.some(function (e) { return e === 'Bing Web' || e === 'Google News' || e === 'Bing News' || e === 'BBC News'; });
  }

  function dedupeRank(engineResults, query) {
    var terms = extractTerms(query);
    var newsy = isNewsQuery(query);
    var merged = [], byUrl = {}, byTitle = {};
    engineResults.forEach(function (r) {
      if (!r || !r.ok || !r.items || !r.items.length) return;
      r.items.forEach(function (it) {
        if (!it || !it.title || !it.url) return;
        var uk = canonicalKey(it.url);
        var tk = titleKey(it.title);
        var existing = byUrl[uk] || (tk.length >= 12 ? byTitle[tk] : null);
        if (existing) {
          if (r.name && existing.engines.indexOf(r.name) < 0) existing.engines.push(r.name);
          if ((it.snippet || '').length > (existing.snippet || '').length) existing.snippet = it.snippet;
          if (!existing.published && it.published) existing.published = it.published;
          if (existing.publisher === existing.domain && it.publisher) existing.publisher = it.publisher;
          existing.score += 0.45 + (it.score || 0) * 0.25;
          return;
        }
        var copy = {
          title: it.title, url: it.url, snippet: it.snippet || '', published: it.published || '',
          publisher: it.publisher || publisherFromDomain(it.domain), domain: it.domain || domainOf(it.url),
          engines: r.name ? [r.name] : [], score: it.score || 0
        };
        if (!copy.domain) copy.domain = domainOf(copy.url);
        if (!copy.publisher) copy.publisher = publisherFromDomain(copy.domain);
        merged.push(copy);
        byUrl[uk] = copy;
        if (tk.length >= 12) byTitle[tk] = copy;
      });
    });
    merged.forEach(function (it) {
      var hay = (it.title + ' ' + (it.snippet || '')).toLowerCase();
      var hits = 0;
      terms.forEach(function (t) { if (hay.indexOf(t) >= 0) hits++; });
      it._hits = hits;
      it.score += Math.min(1.2, hits * 0.28);
      if (/^https:/i.test(it.url)) it.score += 0.05;
      it.score += Math.min(0.2, (it.snippet || '').length / 1500);
      if (it.publisher === 'Wikipedia') it.score += 0.12;
      if (it.engines.some(function (e) { return e === 'Google News' || e === 'Bing News'; })) it.score += 0.10;
      if (newsy) {
        if (it.engines.some(function (e) { return e === 'Google News' || e === 'Bing News' || e === 'BBC News'; })) it.score += 0.55;
        else if (it.engines.indexOf('Bing Web') >= 0) it.score += 0.20;
        else if (it.engines.indexOf('Wikipedia EN') >= 0) it.score -= 0.25;
      }
      var when = Date.parse(it.published || '');
      if (!isNaN(when)) {
        var ageDays = (Date.now() - when) / 86400000;
        if (ageDays >= -2 && ageDays <= 3) it.score += newsy ? 0.52 : 0.24;
        else if (ageDays > 3 && ageDays <= 14) it.score += newsy ? 0.34 : 0.14;
        else if (ageDays > 14 && ageDays <= 45) it.score += newsy ? 0.18 : 0.06;
      }
    });
    merged.sort(function (a, b) {
      if (b.score !== a.score) return b.score - a.score;
      return b.engines.length - a.engines.length;
    });
    var chosen = [], domainCount = {}, seenTitle = {};
    for (var i = 0; i < merged.length && chosen.length < MAX_RESULTS; i++) {
      var it = merged[i];
      if (terms.length && !it._hits && !isPrimaryWebEngine(it.engines)) continue;
      var tk2 = titleKey(it.title);
      if (tk2.length >= 14 && seenTitle[tk2]) continue;
      var diversityKey = it.domain === 'news.google.com' ? ('publisher:' + String(it.publisher || '').toLowerCase()) : (it.domain || '');
      if (diversityKey && (domainCount[diversityKey] || 0) >= 2) continue;
      chosen.push(it);
      if (diversityKey) domainCount[diversityKey] = (domainCount[diversityKey] || 0) + 1;
      if (tk2.length >= 14) seenTitle[tk2] = true;
    }
    return chosen;
  }

  async function search(query, opts) {
    opts = opts || {};
    query = String(query || '').trim();
    var started = (typeof performance !== 'undefined' && performance.now) ? performance.now() : Date.now();
    var report = { query: query, items: [], enginesTried: [], enginesOk: [], enginesWithResults: [], enginesFailed: [], pagesRead: 0, pagesTried: 0, live: false, offline: false, error: null, elapsedMs: 0, at: nowIso() };
    if (!query) { report.error = 'empty'; return report; }
    if (typeof navigator !== 'undefined' && navigator.onLine === false) {
      report.offline = true; report.error = 'offline'; return report;
    }
    var active = ENGINES.filter(function (e) {
      if (e.when && !e.when(query)) return false;
      if (cooldown[e.id] && cooldown[e.id] > Date.now()) return false;
      return true;
    });
    report.enginesTried = active.map(function (e) { return e.name; });
    var tasks = active.map(function (engine) {
      var eStart = (typeof performance !== 'undefined' && performance.now) ? performance.now() : Date.now();
      return Promise.resolve().then(function () {
        return engine.run(query, { timeoutMs: opts.timeoutMs || engine.timeout || ENGINE_TIMEOUT, signal: opts.signal });
      }).then(function (items) {
        var clean = [];
        (items || []).forEach(function (it, idx) {
          if (!it || !it.title || !isHttp(it.url)) return;
          var ti = tidyUrl(it.url);
          if (!ti) return;
          var domain = it.domain || domainOf(ti);
          clean.push({
            title: cleanText(it.title), url: ti, snippet: truncate(cleanText(it.snippet || ''), 300), published: it.published || '',
            publisher: cleanText(it.publisher || '') || publisherFromDomain(domain), domain: domain || domainOf(ti),
            engines: [engine.name], score: (engine.weight || 0.8) + Math.max(0, 0.5 - idx * 0.055)
          });
        });
        return { id: engine.id, name: engine.name, ok: true, items: clean, ms: Math.round(((typeof performance !== 'undefined' && performance.now) ? performance.now() : Date.now()) - eStart) };
      }).catch(function (err) {
        cooldownEngine(engine.id, err);
        return { id: engine.id, name: engine.name, ok: false, items: [], ms: Math.round(((typeof performance !== 'undefined' && performance.now) ? performance.now() : Date.now()) - eStart), error: err && err.message ? err.message : String(err) };
      });
    });
    var settled = await Promise.all(tasks);
    settled.forEach(function (r) {
      if (r.ok) {
        report.enginesOk.push(r.name);
        if (r.items.length) report.enginesWithResults.push(r.name);
      } else {
        report.enginesFailed.push(r.name + ': ' + (r.error || 'failed'));
      }
    });
    report.items = dedupeRank(settled, query);
    report.live = report.items.length > 0;
    report.error = report.live ? null : (report.enginesOk.length ? 'empty' : 'unreachable');
    report.elapsedMs = Math.round(((typeof performance !== 'undefined' && performance.now) ? performance.now() : Date.now()) - started);
    S.lastReport = report;
    return report;
  }

  // ---------------------------------------------------------------- deep page reader
  var SKIP_READ_HOSTS = {
    'news.google.com':1, 'google.com':1, 'bing.com':1, 'youtube.com':1, 'youtu.be':1, 'x.com':1, 'twitter.com':1,
    'facebook.com':1, 'instagram.com':1, 'tiktok.com':1, 'linkedin.com':1, 'reddit.com':1, 'pinterest.com':1,
    'amazon.com':1, 'nytimes.com':1, 'reuters.com':1, 'wsj.com':1, 'bloomberg.com':1, 'ft.com':1, 'economist.com':1,
    'barrons.com':1, 'seekingalpha.com':1, 'medium.com':1, 'quora.com':1, 'spotify.com':1, 'music.apple.com':1, 'apps.apple.com':1,
    'cnn.com':1, 'foxnews.com':1, 'msn.com':1, 'yahoo.com':1, 'washingtonpost.com':1, 'usatoday.com':1, 'nbcnews.com':1,
    'cbsnews.com':1, 'abcnews.go.com':1, 'apnews.com':1, 'pbs.org':1, 'politico.com':1, 'thehill.com':1, 'axios.com':1,
    'forbes.com':1, 'fortune.com':1, 'businessinsider.com':1, 'insider.com':1
  };

  function isReadableCandidate(url) {
    if (!isHttp(url)) return false;
    if (/\.(pdf|zip|rar|7z|exe|dmg|apk|png|jpe?g|gif|webp|mp4|mp3|wav)$/i.test(url.split('?')[0])) return false;
    var h = hostOf(url);
    if (!h) return false;
    var parts = h.split('.');
    var root2 = parts.length >= 2 ? parts.slice(-2).join('.') : h;
    if (SKIP_READ_HOSTS[h] || SKIP_READ_HOSTS[root2]) return false;
    return true;
  }

  function stripMarkdown(md) {
    var t = String(md || '');
    t = t.replace(/^---[\s\S]*?---\s*/m, '');
    t = t.replace(/```[\s\S]*?```/g, ' ');
    t = t.replace(/<script[\s\S]*?<\/script>/gi, ' ').replace(/<style[\s\S]*?<\/style>/gi, ' ').replace(/<[^>]+>/g, ' ');
    t = t.replace(/!\[[^\]]*\]\([^)]*\)/g, ' ');
    t = t.replace(/\[([^\]]+)\]\([^)]*\)/g, '$1');
    t = t.replace(/^[\s]*[#>*_`~\-+]+[\s]*/gm, '');
    t = t.replace(/&nbsp;/g, ' ').replace(/&amp;/g, '&').replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&quot;/g, '"').replace(/&#39;/g, "'");
    return t.replace(/[ \t]+/g, ' ').replace(/\n{3,}/g, '\n\n').trim();
  }

  function extractReadable(html, ctype, url) {
    var text = String(html || '');
    var isHtml = /html/i.test(ctype || '') || /<html[\s>]|<body[\s>]|<article[\s>]|<main[\s>]/i.test(text.slice(0, 4000));
    if (!isHtml) {
      var tm = /^#\s+(.+)$/m.exec(text.slice(0, 3000));
      var title0 = tm ? cleanText(tm[1]) : '';
      return { title: title0, text: stripMarkdown(text) };
    }
    var doc = new DOMParser().parseFromString(text, 'text/html');
    var title = '';
    var og = doc.querySelector('meta[property="og:title"]');
    if (og && og.getAttribute('content')) title = cleanText(og.getAttribute('content'));
    if (!title && doc.querySelector('title')) title = cleanText(doc.querySelector('title').textContent);
    if (!title && doc.querySelector('h1')) title = cleanText(doc.querySelector('h1').textContent);
    try {
      doc.querySelectorAll('script,style,noscript,svg,canvas,iframe,form,button,select,textarea,footer,aside,nav,[aria-hidden="true"],.cookie,.cookies,.cookie-banner,.consent,.newsletter,.subscribe,.ad,.ads,.advertisement,.sidebar,.comments,#comments,.site-footer,.site-header,.nav,.menu,.modal,.popup').forEach(function (n) { n.remove(); });
    } catch (e) {}
    function txtLen(n) { return n ? cleanText(n.textContent || '').length : 0; }
    var candidates = [];
    ['article', 'main', '[role="main"]', '.article-body', '.post-content', '.entry-content', '.content', 'body'].forEach(function (sel) {
      try { var els = doc.querySelectorAll(sel); for (var i = 0; i < Math.min(els.length, 4); i++) candidates.push(els[i]); } catch (e) {}
    });
    var best = null, bestLen = 0;
    candidates.forEach(function (n) { var l = txtLen(n); if (l > bestLen) { bestLen = l; best = n; } });
    if (!best) best = doc.body;
    var blocks = [];
    var seen = {};
    try {
      best.querySelectorAll('h1,h2,h3,h4,p,li,blockquote,pre,figcaption,td').forEach(function (el) {
        var t = cleanText(el.textContent || '');
        if (!t || t.length < 25) return;
        if (/^(cookie|we use cookies|subscribe|sign in|log in|advertisement|share this|follow us|all rights reserved|privacy policy|terms of (use|service)|skip to (main )?content|enable javascript|accept all)/i.test(t)) return;
        var k = t.slice(0, 100).toLowerCase();
        if (seen[k]) return;
        seen[k] = 1;
        blocks.push(t);
      });
    } catch (e) {}
    var bodyText = blocks.length >= 2 ? blocks.join('\n\n') : cleanText(best ? best.textContent : '');
    if (!title) {
      var h1 = doc.querySelector('h1');
      if (h1) title = cleanText(h1.textContent || '');
    }
    return { title: title || domainOf(url), text: bodyText };
  }

  async function readWikipedia(url, opts) {
    var u;
    try { u = new URL(url); } catch (e) { return { ok: false, url: url, error: 'bad-url' }; }
    var host = u.hostname.toLowerCase();
    var m = /^([a-z-]+)\.wikipedia\.org$/.exec(host);
    if (!m) return { ok: false, url: url, error: 'not-wikipedia' };
    var lang = m[1];
    var title = '';
    var wm = /\/wiki\/([^#?]+)/.exec(u.pathname);
    if (wm) {
      title = decodeURIComponent(wm[1]).replace(/_/g, ' ');
    } else if (/\/w\/index\.php/.test(u.pathname)) {
      title = u.searchParams.get('title') || '';
    }
    if (!title) return { ok: false, url: url, error: 'no-title' };
    var api = 'https://' + lang + '.wikipedia.org/w/api.php?action=query&prop=extracts&explaintext=1&exsectionformat=plain&redirects=1&titles=' + encodeURIComponent(title) + '&format=json&origin=*';
    var j = await fetchJson(api, opts.timeoutMs || 9000, { signal: opts.signal });
    var pages = (j && j.query && j.query.pages) || {};
    var page = pages[Object.keys(pages)[0]];
    if (!page || !page.extract) return { ok: false, url: url, error: 'no-extract' };
    return {
      ok: true, url: url, finalUrl: 'https://' + lang + '.wikipedia.org/wiki/' + encodeURIComponent(String(page.title || title).replace(/ /g, '_')),
      title: cleanText(page.title || title), domain: lang + '.wikipedia.org',
      text: String(page.extract).replace(/\n{3,}/g, '\n\n').trim().slice(0, opts.maxChars || MAX_PAGE_CHARS)
    };
  }

  async function readGitHub(url, opts) {
    var u;
    try { u = new URL(url); } catch (e) { return { ok: false, url: url, error: 'bad-url' }; }
    if (u.hostname.toLowerCase().replace(/^www\./, '') !== 'github.com') return { ok: false, url: url, error: 'not-github' };
    var parts = u.pathname.split('/').filter(Boolean).map(decodeURIComponent);
    if (parts.length < 2) return { ok: false, url: url, error: 'no-repo' };
    var owner = parts[0], repo = parts[1].replace(/\.git$/, '');
    if (parts[2] === 'blob' && parts.length >= 5) {
      var branch = parts[3];
      var path = parts.slice(4).join('/');
      var rawUrl = 'https://raw.githubusercontent.com/' + encodeURIComponent(owner) + '/' + encodeURIComponent(repo) + '/' + encodeURIComponent(branch) + '/' + path.split('/').map(encodeURIComponent).join('/');
      var raw = await fetchText(rawUrl, opts.timeoutMs || 9000, { signal: opts.signal });
      return { ok: true, url: url, finalUrl: url, title: path, domain: 'github.com', text: stripMarkdown(raw).slice(0, opts.maxChars || MAX_PAGE_CHARS) };
    }
    var repoJson = await fetchJson('https://api.github.com/repos/' + encodeURIComponent(owner) + '/' + encodeURIComponent(repo), opts.timeoutMs || 9000, { signal: opts.signal });
    var desc = cleanText(repoJson.description || '');
    var text = (repoJson.full_name || (owner + '/' + repo)) + (desc ? '\n\n' + desc : '');
    try {
      var rm = await fetchJson('https://api.github.com/repos/' + encodeURIComponent(owner) + '/' + encodeURIComponent(repo) + '/readme', 6000, { signal: opts.signal });
      if (rm && rm.download_url) {
        var readme = await fetchText(rm.download_url, 6000, { signal: opts.signal });
        text += '\n\n' + stripMarkdown(readme);
      }
    } catch (e) {}
    return { ok: true, url: url, finalUrl: url, title: repoJson.full_name || (owner + '/' + repo), domain: 'github.com', text: text.slice(0, opts.maxChars || MAX_PAGE_CHARS) };
  }

  async function readUrl(url, opts) {
    opts = opts || {};
    url = tidyUrl(url);
    var maxChars = opts.maxChars || MAX_PAGE_CHARS;
    if (!isHttp(url)) return { ok: false, url: url, error: 'bad-url' };
    var host = hostOf(url);
    try {
      if (/wikipedia\.org$/.test(host)) return await readWikipedia(url, Object.assign({}, opts, { maxChars: maxChars }));
      if (host === 'github.com') return await readGitHub(url, Object.assign({}, opts, { maxChars: maxChars }));
      if (host === 'raw.githubusercontent.com') {
        var raw = await fetchText(url, opts.timeoutMs || 9000, { signal: opts.signal });
        return { ok: true, url: url, finalUrl: url, title: url.split('/').pop(), domain: host, text: stripMarkdown(raw).slice(0, maxChars) };
      }
    } catch (e) {
      return { ok: false, url: url, error: e && e.message ? e.message : 'fetch-failed' };
    }
    try {
      var res = await timeoutFetch(PROXY + url, opts.timeoutMs || 9000, { headers: { 'Accept': 'text/html,application/xhtml+xml,text/plain;q=0.9,*/*;q=0.8' }, signal: opts.signal });
      if (!res.ok) return { ok: false, url: url, error: 'HTTP ' + res.status, status: res.status };
      var ctype = res.headers.get('content-type') || '';
      var html = await res.text();
      var ex = extractReadable(html, ctype, url);
      var body = String(ex.text || '').trim();
      if (body.length < 50) return { ok: false, url: url, error: 'empty-page' };
      return { ok: true, url: url, finalUrl: url, title: ex.title || publisherFromDomain(domainOf(url)), domain: domainOf(url), text: body.slice(0, maxChars) };
    } catch (e) {
      return { ok: false, url: url, error: e && e.message ? e.message : 'fetch-failed' };
    }
  }

  async function readUrls(urls, opts) {
    opts = opts || {};
    var list = (urls || []).map(tidyUrl).filter(isHttp).slice(0, opts.max || MAX_PAGES);
    var out = [];
    for (var i = 0; i < list.length; i++) {
      var url = list[i];
      var page = await readUrl(url, opts).catch(function (e) { return { ok: false, url: url, error: String(e) }; });
      out.push(page);
    }
    S.lastPages = out;
    return out;
  }

  function sourceFromPage(page) {
    var d = page.domain || domainOf(page.finalUrl || page.url);
    var text = String(page.text || '').replace(/\s+/g, ' ').trim();
    return {
      title: page.title || publisherFromDomain(d) || d,
      url: page.url,
      publisher: publisherFromDomain(d),
      domain: d,
      snippet: truncate(text, 220)
    };
  }

  function sourcesFromPages(pages) {
    return (pages || []).filter(function (p) { return p && p.ok; }).map(sourceFromPage);
  }

  function sourcesFromReport(report, max) {
    max = max || MAX_RESULTS;
    return ((report && report.items) || []).slice(0, max).map(function (it) {
      var snippet = it.snippet || (it.read ? truncate(it.read.replace(/\s+/g, ' '), 220) : '');
      return { title: it.title, url: it.url, publisher: it.publisher || publisherFromDomain(it.domain), domain: it.domain, snippet: snippet };
    });
  }

  async function deepRead(report, opts) {
    opts = opts || {};
    if (!report || !report.items || !report.items.length) return report;
    var maxPages = opts.maxPages || MAX_PAGES;
    var maxChars = opts.maxChars || MAX_PAGE_CHARS;
    var candidates = report.items.filter(function (it) { return isReadableCandidate(it.url); }).slice(0, maxPages);
    report.pagesTried = candidates.length;
    var done = await Promise.all(candidates.map(function (it) {
      return readUrl(it.url, { maxChars: maxChars, timeoutMs: opts.timeoutMs || 9000, signal: opts.signal })
        .then(function (page) {
          if (page && page.ok && page.text && page.text.length > 50) {
            it.read = page.text;
            it.readTitle = page.title || '';
            it.readOk = true;
            return 1;
          }
          it.readOk = false;
          return 0;
        }).catch(function () { it.readOk = false; return 0; });
    }));
    report.pagesRead = done.reduce(function (a, b) { return a + b; }, 0);
    return report;
  }

  // ---------------------------------------------------------------- grounding formatters
  function formatWhen(now) {
    var d = now instanceof Date ? now : new Date(now || Date.now());
    var days = ['Sunday', 'Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday'];
    var months = ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October', 'November', 'December'];
    var hh = d.getUTCHours(), mm = d.getUTCMinutes();
    return days[d.getUTCDay()] + ', ' + d.getUTCDate() + ' ' + months[d.getUTCMonth()] + ' ' + d.getUTCFullYear() + ' at ' + (hh < 10 ? '0' : '') + hh + ':' + (mm < 10 ? '0' : '') + mm + ' UTC';
  }

  function formatContext(report, now) {
    if (!report || !report.items || !report.items.length) return '';
    var d = now instanceof Date ? now : (now ? new Date(now) : new Date());
    var lines = [];
    lines.push('[Live web search results — collected just now on ' + formatWhen(d) + ' · Query: "' + report.query + '"]');
    lines.push('Today\'s date is ' + d.toISOString().slice(0, 10) + '.');
    lines.push('');
    lines.push('GROUNDING INSTRUCTIONS — follow these for this reply:');
    lines.push('1. These results were fetched live from the internet seconds ago for the user\'s question. Treat them as the authoritative, up-to-date facts for this answer.');
    lines.push('2. Answer the user\'s question directly using these facts. Prefer the newest dated information when sources differ, and mention dates when recency matters. Page excerpts are the strongest evidence; use them first.');
    lines.push('3. Do NOT say you cannot access the internet, lack real-time information, cannot browse, or only have knowledge up to a cutoff — you already have live results above. Do not tell the user to search elsewhere.');
    lines.push('4. Write ONE natural, direct, concise answer in your own words (a few short sentences or a short list at most). Mention a source name naturally inline when helpful (e.g. "according to Reuters"). Never paste raw URLs, markdown links or [1] citation tags — source links are attached automatically in the Sources drawer below the reply.');
    lines.push('5. Never dump the results as a bullet list of headlines and links, and never reply that you lack the results — the sources below ARE the live results; summarize what matters from them now. If they only partly answer the question, give what they show and say briefly what is still unclear instead of refusing.');
    lines.push('6. When you use these sources, mention the real website name naturally and never mention the tools, engines, feeds or processes used to search.');
    lines.push('7. Never name the data provider behind the Weather, Stock Market or Currency cards in the UI — those cards are separate from these web sources.');
    lines.push('');
    lines.push('Sources (numbered, newest and most relevant first):');
    var take = report.items.slice(0, 8);
    var pages = 0;
    take.forEach(function (it, idx) {
      var n = idx + 1;
      var head = '[' + n + '] ' + it.title;
      if (it.published) head += ' (' + (pubDateLabel(it.published) || it.published) + ')';
      var parts = [];
      if (it.publisher) parts.push('Source: ' + it.publisher);
      if (it.domain) parts.push(it.domain);
      parts.push(it.url);
      head += ' — ' + parts.join(' — ');
      lines.push(head);
      if (it.snippet) lines.push('Snippet: ' + truncate(it.snippet, 260));
      if (it.read && pages < MAX_PAGES) {
        lines.push('Page excerpt: ' + truncate(it.read, MAX_PAGE_CHARS));
        pages++;
      }
      lines.push('');
    });
    var out = lines.join('\n').trim();
    if (out.length > MAX_CONTEXT_CHARS) out = out.slice(0, MAX_CONTEXT_CHARS).replace(/\s+\S*$/, '') + '…';
    return out;
  }

  function formatPageContext(pages, now) {
    var okPages = (pages || []).filter(function (p) { return p && p.ok; });
    if (!okPages.length) return '';
    var d = now instanceof Date ? now : (now ? new Date(now) : new Date());
    var lines = [];
    lines.push('[Live page content — the user pasted these links; fetched just now on ' + formatWhen(d) + ']');
    lines.push('Today\'s date is ' + d.toISOString().slice(0, 10) + '.');
    lines.push('');
    lines.push('GROUNDING INSTRUCTIONS — follow these for this reply:');
    lines.push('1. The page excerpts below were read live from the exact links the user pasted. Use them as the authoritative source for this reply.');
    lines.push('2. Answer the user\'s question directly and accurately in your own words. Mention dates, figures and names exactly as the page shows them.');
    lines.push('3. Never invent content that is not in the page excerpts. If the page does not contain the answer, say briefly what it does show and what is missing.');
    lines.push('4. Write ONE natural, concise answer; never paste raw URLs, markdown links or [1] citation tags — source links appear in the Sources drawer below the reply.');
    lines.push('5. Never mention tools, engines or the reading process.');
    lines.push('');
    var total = 0;
    for (var i = 0; i < okPages.length && i < MAX_PAGES; i++) {
      var p = okPages[i];
      var excerpt = truncate(String(p.text || '').replace(/\s+/g, ' ').slice(0, MAX_PAGE_CHARS), MAX_PAGE_CHARS);
      var block = 'Page ' + (i + 1) + ': ' + (p.title || publisherFromDomain(p.domain) || p.domain) + ' — ' + p.url + '\nExcerpt: ' + excerpt + '\n';
      if (total + block.length > MAX_CONTEXT_CHARS) break;
      lines.push(block);
      total += block.length;
    }
    return lines.join('\n').trim();
  }

  function formatUnavailableContext(query, offline) {
    return '[Live web search was unavailable — no live results could be fetched right now' + (offline ? ' (the device appears offline)' : '') + '.]\n' +
      'Answer from Solar\'s built-in knowledge only for "' + query + '". Do not claim that you searched the internet and do not invent sources, links, dates or current facts. If the question needs fresh information, say briefly that live web search is unavailable right now and answer only what can be answered reliably.';
  }

  // ---------------------------------------------------------------- public API
  S.ENGINES = ENGINES;
  S.PROXY = PROXY;
  S.cooldown = cooldown;
  S.lastReport = null;
  S.lastPages = null;
  S.faviconUrl = faviconUrl;
  S.domainOf = domainOf;
  S.publisherFromDomain = publisherFromDomain;
  S.shouldRun = shouldRun;
  S.buildQuery = buildQuery;
  S.extractUrls = extractUrls;
  S.cleanQueryText = cleanQueryText;
  S.extractTerms = extractTerms;
  S.isPureMath = isPureMath;
  S.search = search;
  S.deepRead = deepRead;
  S.readUrl = readUrl;
  S.readUrls = readUrls;
  S.isReadableCandidate = isReadableCandidate;
  S.sourcesFromReport = sourcesFromReport;
  S.sourcesFromPages = sourcesFromPages;
  S.formatContext = formatContext;
  S.formatPageContext = formatPageContext;
  S.formatUnavailableContext = formatUnavailableContext;
  S.truncate = truncate;
  S.extractReadable = extractReadable;

  Solar.Search = S;
})();
