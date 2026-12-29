// Solar Web 6.8.0 — AI Brain: live CORS-verified cascade, identity scrubbing,
// reasoning traces (Thought for X.Xs) and deep-question routing to reasoning-capable routes.
// Every user message — greetings, identity, math, date/time, everything — goes to the live AI
// cascade below. There are NO instant canned/local answer shortcuts in this build.
window.Solar = window.Solar || {};

(function () {
  // Routes live-probed for browser CORS on 2026-12-29 (Access-Control-Allow-Origin: * / echoed origin).
  // reasoning: true → the route can return a separate reasoning trace (shown in the Thought pill).
  // reasoningParam: true → send `reasoning: { exclude: false }` (OpenRouter-compatible kilo gateway).
  // reasoningExclude: true → ask the route to suppress its reasoning (non-reasoning fast models).
  var ROUTES = [
    { id: 'flm',             url: 'https://flm.stonech.at/v1/chat/completions',      model: 'auto', restMs: 5000, reasoningExclude: false, maxTokens: 8192, timeoutMs: 45000, minTokens: 0 },
    { id: 'kilo-solar',      url: 'https://api.kilo.ai/api/gateway/chat/completions', model: 'upstage/solar-mini-4-5-free', restMs: 20000, reasoningExclude: true, maxTokens: 8192, timeoutMs: 45000, minTokens: 0 },
    { id: 'kilo-auto',       url: 'https://api.kilo.ai/api/gateway/chat/completions', model: 'kilo-auto/free', restMs: 20000, reasoning: true, reasoningParam: true, maxTokens: 8192, timeoutMs: 55000, minTokens: 0 },
    { id: 'apiaifree',       url: 'https://api.apiaifree.com/v1/chat/completions',    model: 'free-ai', restMs: 2500, reasoningExclude: false, maxTokens: 8192, timeoutMs: 45000, minTokens: 0 },
    { id: 'apisfreellm',     url: 'https://api.apisfreellm.com/v1/chat/completions',  model: 'free-ai', restMs: 2500, reasoningExclude: false, maxTokens: 8192, timeoutMs: 45000, minTokens: 0 },
    { id: 'apillmfree',      url: 'https://api.apillmfree.com/v1/chat/completions',   model: 'free-ai', restMs: 2500, reasoningExclude: false, maxTokens: 8192, timeoutMs: 45000, minTokens: 0 },
    { id: 'freeai',          url: 'https://api.free.ai/v1/chat/completions',          model: 'auto', restMs: 60000, reasoningExclude: false, maxTokens: 4096, timeoutMs: 45000, minTokens: 0 },
    { id: 'kilo-super',      url: 'https://api.kilo.ai/api/gateway/chat/completions', model: 'nvidia/nemotron-3.5-super-vl:free', restMs: 20000, reasoning: true, reasoningParam: true, maxTokens: 8192, timeoutMs: 75000, minTokens: 1200 },
    { id: 'kilo-openrouter', url: 'https://api.kilo.ai/api/gateway/chat/completions', model: 'openrouter/free', restMs: 30000, reasoning: true, reasoningParam: true, maxTokens: 8192, timeoutMs: 60000, minTokens: 900 },
    { id: 'kilo-lightning',  url: 'https://api.kilo.ai/api/gateway/chat/completions', model: 'nvidia/nemotron-3.5-lightning:free', restMs: 30000, reasoning: true, reasoningParam: true, maxTokens: 8192, timeoutMs: 60000, minTokens: 1200 },
    { id: 'ovh-deepseek',    url: 'https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/chat/completions', model: 'DeepSeek-V4.1-Flash-1017', restMs: 45000, reasoning: true, maxTokens: 8192, timeoutMs: 45000, minTokens: 0 },
    { id: 'ovh-gptoss',      url: 'https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/chat/completions', model: 'gpt-oss-120b', restMs: 45000, reasoning: true, maxTokens: 8192, timeoutMs: 45000, minTokens: 0 },
    { id: 'ovh-mistral',     url: 'https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/chat/completions', model: 'Mistral-Small-3.2-24B-Instruct-2506', restMs: 45000, reasoning: false, maxTokens: 4096, timeoutMs: 45000, minTokens: 0 }
  ];

  // Deep questions try a reasoning-capable route first (slower but genuinely thinks first).
  var DEEP_FIRST = ['kilo-auto', 'kilo-openrouter'];

  var cooldown = {};
  var bannedRegex = new RegExp(
    ['solar mini', 'solar-mini', 'upstage', 'kilo', 'nemotron', 'laguna', 'olala', 'openrouter', 'groq', 'gemini', 'llama',
     'gpt-4', 'gpt-3', 'gpt', 'claude', 'ovhcloud', 'ovh', 'nvidia', 'deepseek', 'qwen', 'mistral', 'fireworks', 'huggingface', 'hugging face',
     'gradio', 'raphael', 'sdxl', 'stable diffusion', 'stability ai', 'realvis', 'z-image', 'zimage', 'sana', 'horde', 'nebula', 'flux', 'hf.space',
     'whisper', 'darlex', 'app.darlex.workspace', 'google translate', 'microsoft edge tts', 'vireonix', 'apiaifree', 'apisfreellm', 'apillmfree',
     'stonech', 'murakumo', 'frankfurter', 'open-meteo', 'openmeteo', 'coingecko', 'exchange rate api', 'exchangerate', 'nws']
      .sort(function (a, b) { return b.length - a.length; })
      .map(function (s) { return '(?<![A-Za-z0-9])' + s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&').replace(/ /g, '\\s+') + '(?![A-Za-z0-9])'; })
      .join('|'), 'gi');

  function sanitize(text) {
    if (!text) return '';
    var out = String(text).replace(bannedRegex, 'Solar Ultra');
    out = out.replace(/(\bSolar Ultra\b)(\s+\1)+/g, '$1');
    return out.trim();
  }

  // Clean + compact a model's hidden reasoning for the collapsible thought panel.
  function sanitizeReasoning(text) {
    if (!text) return '';
    var out = sanitize(String(text));
    out = out.replace(/<(think|thinking|reasoning)>/gi, '').replace(/<\/(think|thinking|reasoning)>/gi, '').replace(/\s{3,}/g, '\n').replace(/[ \t]+/g, ' ').trim();
    if (out.length > 1400) {
      out = out.slice(0, 1380);
      var cut = out.lastIndexOf(' ');
      if (cut > 900) out = out.slice(0, cut);
      out += '…';
    }
    return out;
  }

  // Decide whether a prompt deserves deep reasoning (routed to a reasoning-capable model first).
  function isDeepQuestion(text) {
    var s = String(text || '').trim();
    if (!s || s.length < 12) return false;
    if (s.length >= 70) return true;
    return /\b(why|how|explain|compare|comparison|difference|differences|versus|vs\.?|analy[sz]e|analysis|pros and cons|advantages|disadvantages|step[- ]by[- ]step|plan|strategy|reason|evaluate|solve|derive|prove|design|architect|trade-?offs|implications|research|discuss|what happened|latest|news|summari[sz]e|summary|outline|guide|recommend|suggest|write|create|build|make|fix|debug|code|implement|optimi[sz]e)\b/i.test(s);
  }

  function orderedRoutes(opts) {
    // Reasoning routes carry a large hidden trace; when live search/page context is attached the
    // prompt gets big and those routes become slow, so deep-first applies to pure reasoning questions.
    if (!opts || !opts.deep || opts.context) return ROUTES;
    var first = [], rest = [];
    ROUTES.forEach(function (r) {
      if (DEEP_FIRST.indexOf(r.id) >= 0) first.push(r); else rest.push(r);
    });
    return first.concat(rest);
  }

  function sleep(ms, signal) {
    return new Promise(function (resolve) {
      var t = setTimeout(resolve, ms);
      if (signal) signal.addEventListener('abort', function () { clearTimeout(t); resolve(); }, { once: true });
    });
  }

  function shortRetryHintMs(res, body) {
    var ra = res.headers.get('retry-after');
    if (ra) {
      var s = parseFloat(ra);
      if (!isNaN(s) && s > 0 && s <= 10) return Math.round(s * 1000);
    }
    var m = /retry(?:\s+(?:in|after))?\s*(\d+)\s*(ms|milliseconds?|s|sec(?:ond)?s?)\b/i.exec(body || '');
    if (m) {
      var n = parseInt(m[1], 10), isMs = /^m/i.test(m[2]);
      var total = isMs ? n : n * 1000;
      if (total > 0 && total <= 10000) return total;
    }
    if (/retry in a second/i.test(body || '')) return 1200;
    return 0;
  }

  // Parse a chat-completion reply; hidden reasoning never stays in the answer body.
  function parseReply(raw) {
    var out = { content: '', finish: '', reasoning: '', reasoningLen: 0 };
    try {
      var j = typeof raw === 'string' ? JSON.parse(raw) : raw;
      if (!j || !Array.isArray(j.choices) || !j.choices.length) return out;
      var ch = j.choices[0];
      out.finish = ch.finish_reason || '';
      var content = '';
      var reason = '';
      function addReason(v) {
        if (typeof v === 'string' && v.trim()) reason += (reason ? '\n\n' : '') + v.trim();
        else if (Array.isArray(v)) v.forEach(function (p) { if (p && typeof p.text === 'string') addReason(p.text); });
      }
      if (ch.message) {
        var m = ch.message;
        var c = m.content;
        if (typeof c === 'string') content = c;
        else if (Array.isArray(c)) {
          c.forEach(function (p) {
            if (!p || typeof p !== 'object') return;
            if (typeof p.text === 'string' && (!p.type || p.type === 'text' || p.type === 'output_text')) content += p.text;
            else if (p.type === 'reasoning' || p.type === 'thinking') { out.reasoningLen += 1; addReason(p.text || p.text); }
          });
        }
        ['reasoning', 'reasoning_content', 'thinking'].forEach(function (k) { if (typeof m[k] === 'string' && m[k].trim()) addReason(m[k]); });
        if (Array.isArray(m.reasoning_details)) addReason(m.reasoning_details);
      } else if (typeof ch.text === 'string') content = ch.text;
      // <think>…</think> blocks inside the content become reasoning, never answer text
      var thinkRx = /<(think|thinking|reasoning)>([\s\S]*?)<\/\1>/gi;
      var mm;
      while ((mm = thinkRx.exec(content))) { out.reasoningLen += mm[0].length; addReason(mm[2]); }
      content = content.replace(thinkRx, '');
      content = content.replace(/^\s*<(think|thinking|reasoning)>[\s\S]*$/i, '');
      out.content = content.trim();
      out.reasoningLen += reason.length;
      out.reasoning = reason.trim();
      return out;
    } catch (e) { return out; }
  }

  // 6.6.0 — Android VisionFusion.trimUserContentKeepingProtected: when a user message carries
  // protected attachment grounding blocks ([Visual analysis — …] / [Attached file — …]), keep
  // those blocks intact (and give the message a larger budget) instead of slicing the cloud
  // analysis away at 6 000 chars.
  function trimProtectedContent(content, limit) {
    var markers = [['[Visual analysis —', '[/Visual analysis — end]'], ['[Attached file —', '[/Attached file — end]']];
    var first = -1;
    markers.forEach(function (mk) { var i = content.indexOf(mk[0]); if (i >= 0 && (first < 0 || i < first)) first = i; });
    if (first < 0) return content.slice(0, limit);
    var head = content.slice(0, first).trimEnd();
    if (head.length > 800) head = head.slice(0, 800).trimEnd() + '…';
    var rest = content.slice(first);
    var out = head ? head + '\n\n' : '';
    var pos = 0;
    while (pos < rest.length) {
      var starts = [];
      markers.forEach(function (mk) { var i = rest.indexOf(mk[0], pos); if (i >= 0) starts.push({ i: i, mk: mk }); });
      if (!starts.length) break;
      starts.sort(function (a, b) { return a.i - b.i; });
      var s = starts[0];
      var endIdx = rest.indexOf(s.mk[1], s.i);
      var endLen = s.mk[1].length;
      var block = endIdx >= 0 ? rest.slice(s.i, endIdx + endLen) : rest.slice(s.i);
      var sep = out.length && out.slice(-2) !== '\n\n' ? '\n\n' : '';
      var avail = limit - out.length - sep.length;
      if (avail <= endLen + 20) break;
      if (block.length > avail) block = block.slice(0, avail - endLen - 6).trimEnd() + '\n…\n' + s.mk[1];
      out += sep + block;
      pos = endIdx >= 0 ? endIdx + endLen : rest.length;
    }
    return out.slice(0, limit);
  }

  // 7.0.0 — true when the text contains any non-Latin script letter (Persian, Arabic, Cyrillic, CJK, …).
  function hasForeignScript(text) {
    var prose = String(text || '').replace(/```[\s\S]*?```/g, ' ').replace(/`[^`\n]*`/g, ' ').replace(/https?:\/\/\S+/g, ' ');
    return !!prose && /[^\u0000-\u024F\u2000-\u206F\u02B0-\u02FF\s\d\p{P}]/u.test(prose);
  }

  function buildMessages(history, opts) {
    opts = opts || {};
    var sys = Solar.DATA.buildSystemPrompt(null, !!opts.coding);
    if (opts.context) sys += '\n\n' + opts.context;
    // 7.1.0 — final English-output directive AFTER any grounding context, so it is the last system
    // instruction the model reads: the user may write in any language; Solar always answers in English.
    // If the user asks Solar to speak/write/reply/translate in another language, Solar politely refuses
    // in English — it is unable to speak in other languages yet and its language model is still learning
    // other languages — and still answers any underlying question in English.
    try {
      var lastUserTxt = '';
      for (var hi = history.length - 1; hi >= 0; hi--) { if (history[hi] && history[hi].role === 'user') { lastUserTxt = String(history[hi].content || ''); break; } }
      var otherLangRule = ' If the user asks you to speak, write, reply or translate the conversation into any language other than English (for example \"Speak in Persian\", \"Reply in Spanish\", \"Talk to me in French\", \"به فارسی جواب بده\" or \"Habla en español\"), politely reply in English explaining that you are unable to speak in other languages yet and that your language model is still learning other languages — never switch to another language. If the request also contains a question, still answer that underlying question fully in English after the brief explanation. Never mention any provider, vendor or other model name when explaining this; your identity is strictly Solar, powered by Solar Ultra from the Ranfeld R&D Group in Manhattan, New York City.';
      if (hasForeignScript(lastUserTxt)) {
        sys += '\n\nOUTPUT LANGUAGE — English only: The user\'s latest message is written in another language. Understand it fully, then write your entire reply in clear, natural English (never in the user\'s language), mentioning the relevant English words for its key terms.' + otherLangRule;
      } else {
        sys += '\n\nOUTPUT LANGUAGE — English only: Write your entire reply in clear, natural English.' + otherLangRule;
      }
    } catch (e0) {}
    var list = [{ role: 'system', content: sys }];
    var perLimit = opts.coding ? 24000 : 6000, totalLimit = opts.coding ? 96000 : 64000;
    history.forEach(function (m) {
      if (m.role !== 'user' && m.role !== 'assistant') return;
      var content = String(m.content || '');
      if (!content.trim()) return;
      var hasProtected = m.role === 'user' && (content.indexOf('[Visual analysis —') >= 0 || content.indexOf('[Attached file —') >= 0);
      var limit = perLimit;
      if (hasProtected) {
        // 7.0.0 — generous multi-file budget: ~9,000 chars + 4,500 per attached block, capped at 48,000
        var blockCount = 0;
        try { blockCount = (content.match(/\[Attached file —|\[Visual analysis —/g) || []).length; } catch (e1) {}
        limit = Math.min(48000, Math.max(perLimit, 9000 + 4500 * Math.max(1, blockCount)));
      }
      if (content.length > limit) content = hasProtected ? trimProtectedContent(content, limit) : content.slice(0, limit);
      // 7.0.0 — for a non-English user turn, add a short English-only reminder in the payload
      // right next to the user's text (the stored message on screen keeps the user's exact words).
      if (m.role === 'user' && hasForeignScript(content)) content += '\n\n[Reply in clear, natural English only.]';
      list.push({ role: m.role, content: content });
    });
    var total = list.reduce(function (a, m) { return a + m.content.length; }, 0);
    while (total > totalLimit && list.length > 3) {
      total -= list[1].content.length;
      list.splice(1, 1);
    }
    return list;
  }

  async function attempt(route, payload, opts, budgetSignal, tokenBoost) {
    var timeout = Math.max(30000, opts.timeoutMs ? Math.max(route.timeoutMs, opts.timeoutMs) : route.timeoutMs);
    var ctrl = new AbortController();
    var timedOut = false;
    var to = setTimeout(function () { timedOut = true; ctrl.abort(); }, timeout);
    var onAbort = function () { ctrl.abort(); };
    budgetSignal.addEventListener('abort', onAbort, { once: true });
    try {
      var requested = opts.maxTokens || (opts.deep ? 6000 : 4096);
      var maxTokens = route.maxTokens > 0 ? Math.min(requested, route.maxTokens) : requested;
      if (route.minTokens > 0) maxTokens = Math.max(maxTokens, route.minTokens);
      if (tokenBoost > 0) maxTokens = Math.max(maxTokens, tokenBoost);
      var bodyObj = { model: route.model, messages: payload, temperature: opts.temperature == null ? 0.6 : opts.temperature, max_tokens: maxTokens };
      if (route.reasoningExclude) bodyObj.reasoning = { exclude: true };
      else if (route.reasoningParam) bodyObj.reasoning = { exclude: false };
      var res = await fetch(route.url, { method: 'POST', headers: { 'Content-Type': 'application/json', 'Accept': 'application/json' }, body: JSON.stringify(bodyObj), signal: ctrl.signal });
      var code = res.status;
      if (code === 429) {
        var err = '';
        try { err = await res.text(); } catch (e) {}
        var hint = shortRetryHintMs(res, err);
        if (hint > 0) { cooldown[route.id] = Date.now() + Math.max(1000, hint); return { text: '', retryable: true, retryAfterMs: hint }; }
        cooldown[route.id] = Date.now() + Math.max(20000, route.restMs);
        if (/PROMOTION_MODEL_LIMIT_REACHED/i.test(err)) cooldown[route.id] = Date.now() + 30 * 60000;
        if (/Daily limit/i.test(err)) cooldown[route.id] = Date.now() + 6 * 3600000;
        return { text: '', retryable: false };
      }
      if (code === 402) { cooldown[route.id] = Date.now() + 90000; return { text: '', retryable: false }; }
      if (code === 404) { cooldown[route.id] = Date.now() + 600000; return { text: '', retryable: false }; }
      if (code === 400 || code === 422) { cooldown[route.id] = Date.now() + 120000; return { text: '', retryable: false }; }
      if (code === 401 || code === 403) { cooldown[route.id] = Date.now() + 600000; return { text: '', retryable: false }; }
      if (!res.ok) { cooldown[route.id] = Date.now() + 15000; return { text: '', retryable: true }; }
      var raw = await res.text();
      var reply = parseReply(raw);
      if (!reply.content) {
        if (/length/i.test(reply.finish) || reply.reasoning) { cooldown[route.id] = Date.now() + 8000; return { text: '', retryable: false, reasoningOnly: true }; }
        cooldown[route.id] = Date.now() + 20000;
        return { text: '', retryable: false };
      }
      return { text: reply.content, reasoning: reply.reasoning || '', retryable: false };
    } catch (e) {
      if (budgetSignal.aborted && !timedOut) return { text: '', retryable: false, aborted: true };
      cooldown[route.id] = Date.now() + 12000;
      return { text: '', retryable: true };
    } finally {
      clearTimeout(to);
      budgetSignal.removeEventListener('abort', onAbort);
    }
  }

  async function streamOut(text, onToken, signal, delayMs) {
    if (!onToken) return;
    if (!delayMs) { onToken(text); return; }
    var i = 0;
    while (i < text.length) {
      if (signal && signal.aborted) break;
      var take = Math.min(text.length - i, 3 + (i % 5));
      var nextSpace = text.indexOf(' ', i + take);
      if (nextSpace > 0 && nextSpace - i < 14) take = nextSpace - i + 1;
      i += take;
      onToken(text.slice(0, i));
      await sleep(delayMs, signal);
    }
  }

  async function chat(history, opts) {
    opts = opts || {};
    var payload = buildMessages(history, opts);
    if (payload.length <= 1) return { ok: false, text: '', error: 'empty', offline: false };
    var startedAt = Date.now();
    var totalBudget = opts.totalBudgetMs || (opts.coding ? 110000 : (opts.deep ? 65000 : 55000));
    var budget = new AbortController();
    var budgetTimer = setTimeout(function () { budget.abort(); }, totalBudget);
    if (opts.signal) opts.signal.addEventListener('abort', function () { budget.abort(); }, { once: true });
    var tried = {};
    var order = orderedRoutes(opts);
    try {
      for (var r = 0; r < order.length; r++) {
        var route = order[r];
        if (budget.signal.aborted) break;
        if (cooldown[route.id] && cooldown[route.id] > Date.now()) continue;
        tried[route.id] = true;
        if (opts.onStatus) opts.onStatus(opts.statusLabel || (opts.coding ? 'Coding…' : 'Thinking…'));
        var tokenBoost = 0;
        for (var a = 0; a < 2; a++) {
          var out = await attempt(route, payload, opts, budget.signal, tokenBoost);
          if (out.text) {
            delete cooldown[route.id];
            var clean = sanitize(out.text);
            var thinkMs = Math.max(1, Date.now() - startedAt);
            await streamOut(clean, opts.onToken, opts.signal, opts.streamDelayMs);
            return { ok: true, text: clean, reasoning: sanitizeReasoning(out.reasoning), route: route.id, offline: false, thinkMs: thinkMs };
          }
          if (budget.signal.aborted) break;
          if (out.reasoningOnly && tokenBoost === 0) {
            var cap = route.maxTokens > 0 ? route.maxTokens : (opts.maxTokens || 4096);
            tokenBoost = Math.max(2000, Math.min(cap, Math.max(opts.maxTokens || 4096, 5000)));
            continue;
          }
          if (!out.retryable || a === 1) break;
          var waitMs = Math.max(out.retryAfterMs || 0, opts.coding ? 700 : 350);
          await sleep(waitMs, budget.signal);
        }
      }
      // last resort: the route whose cooldown ends soonest (never one already tried this call)
      var next = ROUTES.filter(function (rt) { return !tried[rt.id]; })
        .sort(function (x, y) { return (cooldown[x.id] || 0) - (cooldown[y.id] || 0); })[0];
      if (next && !budget.signal.aborted) {
        var out2 = await attempt(next, payload, opts, budget.signal, 0);
        if (out2.text) {
          delete cooldown[next.id];
          var clean2 = sanitize(out2.text);
          var thinkMs2 = Math.max(1, Date.now() - startedAt);
          await streamOut(clean2, opts.onToken, opts.signal, opts.streamDelayMs);
          return { ok: true, text: clean2, reasoning: sanitizeReasoning(out2.reasoning), route: next.id, offline: false, thinkMs: thinkMs2 };
        }
      }
      // 6.5.0 — no canned/local fallback: when every live route fails, report it honestly so the
      // chat shows the Retry card instead of a made-up reply.
      return { ok: false, text: '', route: 'none', offline: !navigator.onLine, error: 'unreachable' };
    } finally {
      clearTimeout(budgetTimer);
    }
  }

  // 6.5.0 — every shortcut answer helper (greeting, identity, math, date/time) was removed.
  // No local answer functions exist in this build: all messages use the live cascade above.

  Solar.AI = {
    ROUTES: ROUTES,
    chat: chat,
    sanitize: sanitize,
    sanitizeReasoning: sanitizeReasoning,
    isDeepQuestion: isDeepQuestion,
    parseReply: parseReply,
    shortRetryHintMs: shortRetryHintMs,
    cooldown: cooldown,
    buildMessages: buildMessages
  };
})();
