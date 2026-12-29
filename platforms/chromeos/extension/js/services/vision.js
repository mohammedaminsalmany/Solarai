// Solar ChromeOS 1.0.0 — Vision: the Android 3.4.7 image & file recognition system, ported to the browser.
// 7.0.0 — universal file analyzer: images + PDF + DOCX/ODT/RTF + PPTX/ODP + XLSX/ODS + CSV/TSV/JSON/XML/YAML/TOML/INI/ENV/HTML/MD/TXT/LOG/SQL/SRT/VTT + 30+ source code languages + ZIP/ZIP-preview + EPUB + audio/video metadata.
//
// What runs LOCALLY in the browser (zero network, zero bundled model bloat):
//   • Image preparation — EXIF-safe decode (createImageBitmap imageOrientation:'from-image'),
//     crisp ≤1536 px JPEG q0.88 vision payload (Android VisionTools.MAX_VISION_SIDE / QUALITY),
//     lightweight preview (≤1024 px), accurate metadata: dimensions, aspect ratio, format, byte
//     size, EXIF orientation, dominant-colour palette (top 5 with hex/name/percent), brightness
//     (Rec. 601 avg) and contrast (luminance std-dev) — same math as Android VisionFusion/VisionTools.
//   • Document intelligence — TXT/MD/JSON/CSV/TSV/log/XML/YAML/HTML/CSS/JS/TS/PY/KT/SWIFT/… parsed
//     to structure + text; PDF page count, Info-dict metadata and embedded text extracted by
//     inflating FlateDecode streams with DecompressionStream + reading Tj/TJ text operators; ZIP
//     central-directory listing (entries, sizes, compression, folders) and DOCX/XLSX/PPTX/EPUB text
//     extracted from their XML members. Everything is honest about what could not be read.
//   • Optional OCR hook — if the browser exposes the Shape Detection API `TextDetector`, its text is
//     attached as an OCR hint. No OCR model is bundled in the single-file web build (it would bloat
//     the portable HTML by megabytes); verbatim text transcription is performed by the live vision
//     model's structured prompt below (Android's ML Kit OCR equivalent).
//
// What runs LIVE (CORS-verified in headless Chromium from a real browser origin, 2026-12-29):
//   • Multi-model pure-vision cascade mirroring Android 3.4.7 AiClient.fetchVisionAnalysis —
//     OVHcloud anonymous vision models (Qwen3.8-27B, qwen3-vl-30b-a3b, nemotron3-omni-30b,
//     Qwen2.5-VL-72B-Instruct, Mistral-Small-3.2-24B-Instruct-2506), the Kilo AI Gateway free
//     pool (openrouter/free, particle-ai/particle-1:free, nvidia/nemotron-3.5-super-vl:free,
//     nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free on both hosts), and api.free.ai (auto).
//     Sends the base64 data-URI image + the Android 960-char structured vision prompt + a metadata
//     hint, rejects refusals/echoes, cools down rate-limited routes, and fuses everything into
//     the protected `[Visual analysis — …]` / `[Attached file — …]` grounding blocks.
window.Solar = window.Solar || {};

(function () {
  var V = {};

  V.MAX_VISION_SIDE = 1536;
  V.VISION_JPEG_QUALITY = 0.88;
  V.PREVIEW_SIDE = 1024;
  V.PREVIEW_QUALITY = 0.84;
  V.MAX_CLOUD_PROMPT_CHARS = 960;
  V.MAX_CLOUD_CHARS = 5600;
  V.MAX_FILE_TEXT = 9000;
  V.MAX_BLOCK_CHARS = 11500;
  V.VISUAL_MARKER = '[Visual analysis —';
  V.VISUAL_END = '[/Visual analysis — end]';
  V.FILE_MARKER = '[Attached file —';
  V.FILE_END = '[/Attached file — end]';

  // ---------------------------------------------------------------------------------------------
  // Live vision cascade (all routes browser-CORS verified — see probe/vision_probe.json)
  // ---------------------------------------------------------------------------------------------
  var OVH = 'https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/chat/completions';
  var KILO = 'https://api.kilo.ai/api/gateway/chat/completions';
  var KILO_ALT = 'https://ai-gateway.kilo.ai/api/v1/chat/completions';
  var FREEAI = 'https://api.free.ai/v1/chat/completions';

  // Order: the hedge group races in parallel (first valid, complete analysis wins): the fast OVH
  // anonymous vision model (when it completes), the Kilo AI Gateway free vision pool on the
  // alternate host, and api.free.ai (fast + reliable). Phase 2 falls through the remaining Kilo
  // hosts/models, the other OVH anonymous vision models (strict 1/model/year quota → long
  // cooldown) and api.free.ai as a last resort.
  V.ROUTES = [
    { id: 'ovh-qwen3.8-27b',     url: OVH,      model: 'Qwen3.8-27B',                                     maxTokens: 1400, timeoutMs: 22000, cooldownMs: 62000, concise: true },
    { id: 'kiloalt-openrouter',  url: KILO_ALT, model: 'openrouter/free',                                  maxTokens: 1300, timeoutMs: 26000, cooldownMs: 8000 },
    { id: 'kiloalt-particle',    url: KILO_ALT, model: 'particle-ai/particle-1:free',                      maxTokens: 1300, timeoutMs: 26000, cooldownMs: 8000 },
    { id: 'freeai-auto',         url: FREEAI,   model: 'auto',                                            maxTokens: 1400, timeoutMs: 32000, cooldownMs: 15000 },
    { id: 'kilo-openrouter',     url: KILO,     model: 'openrouter/free',                                  maxTokens: 1300, timeoutMs: 45000, cooldownMs: 8000 },
    { id: 'kilo-particle',       url: KILO,     model: 'particle-ai/particle-1:free',                      maxTokens: 1300, timeoutMs: 45000, cooldownMs: 8000 },
    { id: 'kiloalt-super-vl',    url: KILO_ALT, model: 'nvidia/nemotron-3.5-super-vl:free',                maxTokens: 1400, timeoutMs: 24000, cooldownMs: 8000 },
    { id: 'kiloalt-nano-omni',   url: KILO_ALT, model: 'nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free', maxTokens: 1400, timeoutMs: 24000, cooldownMs: 8000 },
    { id: 'kilo-super-vl',       url: KILO,     model: 'nvidia/nemotron-3.5-super-vl:free',                maxTokens: 1400, timeoutMs: 24000, cooldownMs: 8000 },
    { id: 'kilo-nano-omni',      url: KILO,     model: 'nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free', maxTokens: 1400, timeoutMs: 24000, cooldownMs: 8000 },
    { id: 'ovh-qwen3-vl',        url: OVH,      model: 'qwen3-vl-30b-a3b',                                 maxTokens: 1500, timeoutMs: 22000, cooldownMs: 24 * 3600000 },
    { id: 'ovh-nemotron3-omni',  url: OVH,      model: 'nemotron3-omni-30b',                               maxTokens: 1600, timeoutMs: 22000, cooldownMs: 24 * 3600000 },
    { id: 'ovh-qwen2.5-vl',      url: OVH,      model: 'Qwen2.5-VL-72B-Instruct',                          maxTokens: 1200, timeoutMs: 22000, cooldownMs: 24 * 3600000 },
    { id: 'ovh-mistral-small',   url: OVH,      model: 'Mistral-Small-3.2-24B-Instruct-2506',              maxTokens: 1200, timeoutMs: 22000, cooldownMs: 24 * 3600000 }
  ];

  var cooldown = {};
  V.cooldown = cooldown;
  V.clearCooldowns = function () { for (var k in cooldown) { if (Object.prototype.hasOwnProperty.call(cooldown, k)) delete cooldown[k]; } };
  V.lastResult = null; // diagnostics only (never shown in the UI): { route, ms, ok }

  function sleep(ms, signal) {
    return new Promise(function (resolve) {
      var t = setTimeout(resolve, ms);
      if (signal) signal.addEventListener('abort', function () { clearTimeout(t); resolve(); }, { once: true });
    });
  }

  // Android VisionFusion.visionPrompt — exhaustive structured observation + user question +
  // metadata/OCR hint, always ≤ 960 chars (OVH anonymous endpoint rejects >1000 chars).
  V.visionPrompt = function (question, hint) {
    var q = String(question == null ? '' : question).trim();
    var base = 'You are a precise visual-analysis engine. Examine the attached image exhaustively; report only what is visible; never mention tools, models, providers or policies; never guess. Use numbered sections:\n' +
      '1. TYPE & LAYOUT: photo/screenshot/receipt/scan/chart/sign/UI/drawing; structure, regions.\n' +
      '2. VISIBLE TEXT: transcribe, verbatim, every piece of visible text in reading order — exact spelling, numbers, punctuation, capitalization, line breaks; keep non-Latin scripts + translation.\n' +
      '3. NUMBERS, TABLES & CHARTS: exact values, rows/columns, axis labels, legends, totals, trends.\n' +
      '4. OBJECTS, PEOPLE & SHAPES: color, size, count, position (top-left, center, bottom-right…), relationships.\n' +
      '5. COLORS & STYLE: dominant/accent colors, lighting, background, style.\n' +
      '6. ANOMALIES: errors, warnings, watermarks, logos, timestamps, small details.\n';
    var section7 = q ? '7. ANSWER: "' : '7. SUMMARY: concise, specific description of the whole image.';
    var tail = q ? '"\n' : '\n';
    var hintPrefix = 'Image hint (verify against the image): ';
    var fixedLen = base.length + section7.length + tail.length;
    var room = Math.max(60, V.MAX_CLOUD_PROMPT_CHARS - fixedLen);
    var qText = q ? q.replace(/\n/g, ' ').slice(0, Math.min(180, Math.max(20, Math.floor(room / 2)))) : '';
    var hintRaw = String(hint || '').trim().replace(/\n/g, ' ');
    var hintRoom = V.MAX_CLOUD_PROMPT_CHARS - fixedLen - qText.length;
    var hintText = (hintRaw && hintRoom > hintPrefix.length + 20) ? hintRaw.slice(0, hintRoom - hintPrefix.length - 1) : '';
    var out = base + section7 + qText + tail;
    if (hintText) out += hintPrefix + hintText + '\n';
    return out;
  };

  // Short prose variant for reasoning models with a tight anonymous completion cap (OVH
  // Qwen3.8-27B stops at 500 tokens incl. hidden reasoning): asking for ≤120 words keeps the
  // hidden reasoning short so the visible text / shapes / table all fit before the cap.
  V.visionPromptConcise = function (question, hint) {
    var q = String(question == null ? '' : question).trim().replace(/\n/g, ' ');
    var p = 'Look at the image and describe it precisely but briefly (max 120 words). Transcribe every visible word and number exactly. Mention objects, shapes, colors, positions and any table or chart data. ';
    if (q) p += 'Answer this question about it: "' + q.slice(0, 150) + '". ';
    var h = String(hint || '').trim().replace(/\n/g, ' ');
    if (h) p += 'Image hint (verify against the image): ' + h.slice(0, 110) + '. ';
    p += 'Report only what is visible; never guess. Plain prose, no numbered sections.';
    return p.slice(0, 800);
  };

  // Android VisionTools.cleanDescription
  V.cleanDescription = function (raw) {
    var t = String(raw || '').trim();
    if (t.indexOf('```') === 0) {
      t = t.replace(/^```[^\n]*\n?/, '').replace(/```\s*$/, '').trim();
    }
    t = t.replace(/[ \t]+/g, ' ').replace(/\n{3,}/g, '\n\n').trim().replace(/^"+|"+$/g, '').trim();
    if (t.length > 4000) t = t.slice(0, 3980).trimEnd() + '…';
    return t;
  };

  // Android VisionFusion.isUnhelpfulCloudReply — refusals / echoes are rejected so the cascade
  // moves on instead of feeding a non-answer back to the user.
  V.isUnhelpfulCloudReply = function (text) {
    var t = String(text || '').trim().toLowerCase();
    if (t.length < 25) return true;
    var bad = [
      "i can't see", 'i cannot see', "i'm unable to see", 'i am unable to see',
      "i can't view", 'i cannot view', "i'm unable to view", 'i am unable to view',
      'no image was provided', 'no image provided', 'no image attached', 'there is no image',
      'please provide the image', 'please upload the image', 'please attach the image',
      "i don't have the ability to view", 'i do not have the ability to view',
      "i'm unable to analyze images", 'i cannot analyze images', "i can't analyze images",
      'image is not visible', 'cannot see the image', "can't see the image",
      'as an ai, i cannot', 'as an ai language model'
    ];
    for (var i = 0; i < bad.length; i++) if (t.indexOf(bad[i]) >= 0) return true;
    if (t.indexOf('[visual analysis') === 0) return true;
    return false;
  };

  function parseVisionReply(raw) {
    try {
      var j = typeof raw === 'string' ? JSON.parse(raw) : raw;
      if (!j || !Array.isArray(j.choices) || !j.choices.length) return { text: '', finish: '' };
      var ch = j.choices[0];
      var m = ch.message || {};
      var c = m.content;
      var text = '';
      if (typeof c === 'string') text = c;
      else if (Array.isArray(c)) c.forEach(function (p) { if (p && typeof p.text === 'string') text += p.text; });
      else if (typeof ch.text === 'string') text = ch.text;
      // 6.6.0 — strip hidden <think> blocks; reasoning never appears in the visual analysis
      text = String(text).replace(/<(think|thinking|reasoning)>[\s\S]*?<\/\1>/gi, '');
      return { text: text.trim(), finish: String(ch.finish_reason || '') };
    } catch (e) { return { text: '', finish: '' }; }
  }

  function retryHintMs(res, body) {
    var ra = res && res.headers && res.headers.get ? res.headers.get('retry-after') : null;
    if (ra) {
      var s = parseFloat(ra);
      if (!isNaN(s) && s > 0 && s <= 60) return Math.round(s * 1000);
    }
    var m = /retry[^0-9]{0,12}(\d+)\s*(ms|milliseconds?|s|sec)/i.exec(body || '');
    if (m) {
      var n = parseInt(m[1], 10);
      var total = /^m/i.test(m[2]) ? n : n * 1000;
      if (total > 0 && total <= 60000) return total;
    }
    return 0;
  }

  async function attemptVision(route, dataUrl, prompt, signal, concisePrompt) {
    var ctrl = new AbortController();
    var timedOut = false;
    var to = setTimeout(function () { timedOut = true; ctrl.abort(); }, route.timeoutMs || 24000);
    var onAbort = function () { ctrl.abort(); };
    if (signal) signal.addEventListener('abort', onAbort, { once: true });
    var t0 = Date.now();
    var promptText = (route.concise && concisePrompt) ? concisePrompt : prompt;
    try {
      var body = {
        model: route.model,
        messages: [{
          role: 'user',
          content: [
            { type: 'text', text: promptText },
            { type: 'image_url', image_url: { url: dataUrl } }
          ]
        }],
        max_tokens: route.maxTokens || 1300,
        temperature: 0.15,
        stream: false
      };
      var res = await fetch(route.url, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', 'Accept': 'application/json' },
        body: JSON.stringify(body),
        signal: ctrl.signal
      });
      var raw = '';
      try { raw = await res.text(); } catch (e) {}
      var ms = Date.now() - t0;
      if (res.ok) {
        var parsed = parseVisionReply(raw);
        var text = parsed.text;
        if (!text) return { kind: 'empty', ms: ms };
        // A reply cut off at the token cap (finish_reason "length") is incomplete — never accept a
        // half-sentence visual analysis (e.g. reasoning models with a 500-token anonymous cap).
        if (parsed.finish === 'length') return { kind: 'unhelpful', ms: ms };
        var cleaned = V.cleanDescription(text);
        if (Solar.AI && Solar.AI.sanitize) cleaned = Solar.AI.sanitize(cleaned);
        if (V.isUnhelpfulCloudReply(cleaned)) return { kind: 'unhelpful', ms: ms };
        return { kind: 'ok', text: cleaned, route: route.id, ms: ms };
      }
      if (res.status === 429) {
        return { kind: 'rate', ms: ms, retryMs: retryHintMs(res, raw) || route.cooldownMs || 15000 };
      }
      if (res.status >= 400 && res.status < 500) return { kind: 'permanent', ms: ms, status: res.status };
      return { kind: 'transient', ms: ms, status: res.status, retryMs: retryHintMs(res, raw) };
    } catch (e) {
      return { kind: (signal && signal.aborted && !timedOut) ? 'aborted' : 'network', ms: Date.now() - t0 };
    } finally {
      clearTimeout(to);
      if (signal) signal.removeEventListener('abort', onAbort);
    }
  }

  function applyCooldown(route, out) {
    if (out.kind === 'ok') return;
    if (out.kind === 'rate') cooldown[route.id] = Date.now() + Math.max(5000, Math.min(120000, out.retryMs || 12000));
    else if (out.kind === 'permanent') cooldown[route.id] = Date.now() + 600000;
    else if (out.kind === 'transient' || out.kind === 'network') cooldown[route.id] = Date.now() + (out.retryMs && out.retryMs <= 8000 ? out.retryMs : 6000);
    else if (out.kind === 'unhelpful') cooldown[route.id] = Date.now() + 4000;
  }

  function successCooldown(route) {
    // OVH anonymous quota is strict: Qwen3.8-27B is 2 requests/minute (62 s), the other OVH
    // vision models are 1 request/model/year (24 h) — conserve them once they answer.
    if (route.cooldownMs > 600000) cooldown[route.id] = Date.now() + route.cooldownMs;
    else if (route.cooldownMs > 60000) cooldown[route.id] = Date.now() + route.cooldownMs;
  }

  function routeById(id) { for (var i = 0; i < V.ROUTES.length; i++) if (V.ROUTES[i].id === id) return V.ROUTES[i]; return null; }

  // Phase 1 runs the three fastest live-verified browser-CORS vision models as a parallel hedge
  // (first valid analysis wins, the rest are aborted) so one slow/flaky model never stalls the
  // turn. Phase 2 falls through the remaining models sequentially if every hedge attempt failed.
  var HEDGE_IDS = ['ovh-qwen3.8-27b', 'kiloalt-openrouter', 'kiloalt-particle', 'freeai-auto'];

  V.analyzeCloud = async function (dataUrl, prompt, opts) {
    opts = opts || {};
    var budgetMs = opts.budgetMs || 52000;
    var deadline = Date.now() + budgetMs;
    var started = Date.now();
    var attempts = 0;

    function finishOk(out) {
      successCooldown(routeById(out.route));
      V.lastResult = { ok: true, route: out.route, ms: Date.now() - started, latencyMs: out.ms, attempts: attempts };
      return { ok: true, text: out.text, route: out.route, ms: Date.now() - started, latencyMs: out.ms };
    }

    // ---- Phase 1: parallel hedge over the fastest live-verified models ----
    var hedgeRoutes = HEDGE_IDS.map(routeById).filter(function (r) {
      return r && !(cooldown[r.id] && cooldown[r.id] > Date.now());
    });
    if (hedgeRoutes.length) {
      attempts += hedgeRoutes.length;
      var raceOut = await new Promise(function (resolve) {
        var pending = hedgeRoutes.length, done = false;
        var ctrls = hedgeRoutes.map(function () { return new AbortController(); });
        var onOuter = function () { ctrls.forEach(function (c) { try { c.abort(); } catch (e) {} }); };
        if (opts.signal) opts.signal.addEventListener('abort', onOuter, { once: true });
        function settle(res) {
          if (done) return;
          if (res && res.kind === 'ok') {
            done = true;
            ctrls.forEach(function (c) { try { c.abort(); } catch (e) {} });
            resolve(res);
            return;
          }
          pending--;
          if (pending <= 0) { done = true; resolve(null); }
        }
        hedgeRoutes.forEach(function (route, i) {
          attemptVision(route, dataUrl, prompt, ctrls[i].signal, opts.concisePrompt).then(function (out) {
            applyCooldown(route, out);
            settle(out);
          }, function () { settle(null); });
        });
      });
      if (opts.signal && opts.signal.aborted) return { ok: false, route: 'aborted', ms: Date.now() - started };
      if (raceOut) return finishOk(raceOut);
    }

    // ---- Phase 2: remaining routes, sequentially, within the budget ----
    for (var i = 0; i < V.ROUTES.length; i++) {
      if (opts.signal && opts.signal.aborted) return { ok: false, route: 'aborted', ms: Date.now() - started };
      if (Date.now() > deadline - 1500) break;
      var route = V.ROUTES[i];
      if (HEDGE_IDS.indexOf(route.id) >= 0) continue;
      if (cooldown[route.id] && cooldown[route.id] > Date.now()) continue;
      attempts++;
      var out = await attemptVision(route, dataUrl, prompt, opts.signal, opts.concisePrompt);
      if (out.kind === 'ok') return finishOk({ text: out.text, route: route.id, ms: out.ms });
      applyCooldown(route, out);
    }
    V.lastResult = { ok: false, route: 'none', ms: Date.now() - started, attempts: attempts };
    return { ok: false, text: '', route: 'none', ms: Date.now() - started };
  };

  // ---------------------------------------------------------------------------------------------
  // Metadata helpers (Android VisionFusion + VisionTools port)
  // ---------------------------------------------------------------------------------------------
  V.colorName = function (hex) {
    var h = String(hex || '').replace('#', '');
    if (h.length !== 6) return null;
    var r = parseInt(h.slice(0, 2), 16), g = parseInt(h.slice(2, 4), 16), b = parseInt(h.slice(4, 6), 16);
    if (isNaN(r) || isNaN(g) || isNaN(b)) return null;
    var max = Math.max(r, g, b), min = Math.min(r, g, b), light = Math.floor((max + min) / 2);
    if (max - min < 28) {
      if (light < 40) return 'black';
      if (light < 110) return 'dark gray';
      if (light < 180) return 'gray';
      return 'white';
    }
    var hue;
    if (max === r) hue = 60 * (((g - b) / (max - min)) % 6);
    else if (max === g) hue = 60 * ((b - r) / (max - min) + 2);
    else hue = 60 * ((r - g) / (max - min) + 4);
    if (hue < 0) hue += 360;
    if (hue < 15 || hue >= 345) return 'red';
    if (hue < 45) return 'orange';
    if (hue < 70) return 'yellow';
    if (hue < 160) return 'green';
    if (hue < 200) return 'cyan';
    if (hue < 255) return 'blue';
    if (hue < 290) return 'purple';
    return 'pink';
  };

  V.formatFileSize = function (bytes) {
    bytes = Number(bytes) || 0;
    if (bytes <= 0) return 'unknown size';
    if (bytes < 1024) return bytes + ' B';
    if (bytes < 1024 * 1024) return Math.round(bytes / 1024) + ' KB';
    return (bytes / (1024 * 1024)).toFixed(1) + ' MB';
  };

  V.aspectRatioLabel = function (w, h) {
    if (!w || !h) return '?';
    var a = w, b = h;
    while (b) { var t = a % b; a = b; b = t; }
    var g = a <= 0 ? 1 : a;
    var rw = w / g, rh = h / g;
    return (rw <= 32 && rh <= 32) ? (rw + ':' + rh) : ((w / h).toFixed(2) + ':1');
  };

  function brightnessWord(p) { return p < 33 ? 'dark' : (p > 66 ? 'bright' : 'medium brightness'); }
  function contrastWord(p) { return p < 18 ? 'low' : (p < 42 ? 'medium' : 'high'); }

  // Palette + brightness + contrast from an ImageData sample (Android VisionFusion algorithms).
  function computeStats(imageData) {
    var px = imageData.data;
    var counts = new Int32Array(4096), sumR = new Float64Array(4096), sumG = new Float64Array(4096), sumB = new Float64Array(4096);
    var total = 0, lumSum = 0, lumSq = 0;
    for (var i = 0; i < px.length; i += 4) {
      var a = px[i + 3];
      if (a < 128) continue;
      var r = px[i], g = px[i + 1], b = px[i + 2];
      var key = ((r >> 4) << 8) | ((g >> 4) << 4) | (b >> 4);
      counts[key]++; sumR[key] += r; sumG[key] += g; sumB[key] += b; total++;
      var l = 0.299 * r + 0.587 * g + 0.114 * b;
      lumSum += l; lumSq += l * l;
    }
    if (!total) return { palette: [], brightness: 0, contrast: 0 };
    var brightness = Math.round((lumSum / total) * 100 / 255);
    var mean = lumSum / total;
    var variance = Math.max(0, lumSq / total - mean * mean);
    var contrast = Math.round((Math.sqrt(variance) / 127.5) * 100);
    brightness = Math.max(0, Math.min(100, brightness));
    contrast = Math.max(0, Math.min(100, contrast));

    // top buckets → merge perceptually close clusters (max channel diff ≤ 28) → top 5
    var order = [];
    for (var k = 0; k < 4096; k++) if (counts[k] > 0) order.push(k);
    order.sort(function (x, y) { return counts[y] - counts[x]; });
    var clusters = [];
    for (var oi = 0; oi < order.length && clusters.length < 24; oi++) {
      var kk = order[oi], n = counts[kk];
      var sr = sumR[kk], sg = sumG[kk], sb = sumB[kk];
      var ar = sr / n, ag = sg / n, ab = sb / n;
      var match = null;
      for (var ci = 0; ci < clusters.length; ci++) {
        var c = clusters[ci];
        if (Math.max(Math.abs(c.r / c.n - ar), Math.abs(c.g / c.n - ag), Math.abs(c.b / c.n - ab)) <= 28) { match = c; break; }
      }
      if (match) { match.r += sr; match.g += sg; match.b += sb; match.n += n; }
      else clusters.push({ r: sr, g: sg, b: sb, n: n });
    }
    clusters.sort(function (x, y) { return y.n - x.n; });
    var palette = [];
    for (var j = 0; j < clusters.length && palette.length < 5; j++) {
      var cl = clusters[j];
      var pct = Math.round(cl.n * 100 / total);
      if (j >= 3 && pct < 1) continue;
      var rr = Math.round(cl.r / cl.n), gg = Math.round(cl.g / cl.n), bb = Math.round(cl.b / cl.n);
      var hex = '#' + [rr, gg, bb].map(function (v) { var s = v.toString(16).toUpperCase(); return s.length < 2 ? '0' + s : s; }).join('');
      palette.push({ hex: hex, name: V.colorName(hex) || 'unknown', percent: pct });
    }
    return { palette: palette, brightness: brightness, contrast: contrast };
  }

  // EXIF orientation (JPEG APP1) → readable name (Android VisionFusion.exifOrientationName).
  function exifOrientationName(u8) {
    try {
      if (!u8 || u8.length < 4 || u8[0] !== 0xFF || u8[1] !== 0xD8) return 'upright';
      var i = 2;
      while (i + 4 < u8.length) {
        if (u8[i] !== 0xFF) break;
        var marker = u8[i + 1];
        var len = (u8[i + 2] << 8) | u8[i + 3];
        if (marker === 0xE1 && i + 10 < u8.length && u8[i + 4] === 0x45 && u8[i + 5] === 0x78 && u8[i + 6] === 0x69 && u8[i + 7] === 0x66) {
          var tiff = i + 10;
          var little = u8[tiff] === 0x49 && u8[tiff + 1] === 0x49;
          function u16(o) { return little ? (u8[o] | (u8[o + 1] << 8)) : ((u8[o] << 8) | u8[o + 1]); }
          function u32(o) { return little ? (u8[o] | (u8[o + 1] << 8) | (u8[o + 2] << 16) | (u8[o + 3] << 24)) >>> 0 : ((u8[o] << 24) | (u8[o + 1] << 16) | (u8[o + 2] << 8) | u8[o + 3]) >>> 0; }
          var ifd = tiff + u32(tiff + 4);
          var entries = u16(ifd);
          for (var e = 0; e < entries; e++) {
            var off = ifd + 2 + e * 12;
            if (off + 12 > u8.length) break;
            if (u16(off) === 0x0112) {
              var val = u16(off + 8);
              return ({ 2: 'mirrored horizontally', 3: 'rotated 180°', 4: 'mirrored vertically', 5: 'transposed', 6: 'rotated 90°', 7: 'transverse', 8: 'rotated 270°' })[val] || 'upright';
            }
          }
          return 'upright';
        }
        if (marker === 0xDA) break;
        i += 2 + len;
      }
    } catch (e) {}
    return 'upright';
  }

  // ---------------------------------------------------------------------------------------------
  // Image preparation (composer attachments → preview + crisp vision payload + metadata)
  // ---------------------------------------------------------------------------------------------
  function decodeImage(file) {
    return new Promise(function (resolve, reject) {
      if (window.createImageBitmap) {
        window.createImageBitmap(file, { imageOrientation: 'from-image' }).then(function (bmp) { resolve(bmp); }, function () { decodeViaImg(file).then(resolve, reject); });
      } else decodeViaImg(file).then(resolve, reject);
    });
  }
  function decodeViaImg(file) {
    return new Promise(function (resolve, reject) {
      var url = URL.createObjectURL(file);
      var img = new Image();
      img.onload = function () { resolve(img); };
      img.onerror = function () { URL.revokeObjectURL(url); reject(new Error('decode')); };
      img.src = url;
    });
  }

  function drawScaled(src, sw, sh, maxSide) {
    var longest = Math.max(sw, sh);
    var scale = longest > maxSide ? (maxSide / longest) : 1;
    var w = Math.max(1, Math.round(sw * scale)), h = Math.max(1, Math.round(sh * scale));
    var cv = document.createElement('canvas');
    cv.width = w; cv.height = h;
    var ctx = cv.getContext('2d');
    ctx.imageSmoothingEnabled = true;
    ctx.imageSmoothingQuality = 'high';
    ctx.drawImage(src, 0, 0, w, h);
    return cv;
  }

  function dataUrlToImage(dataUrl) {
    return new Promise(function (resolve, reject) {
      var img = new Image();
      img.onload = function () { resolve(img); };
      img.onerror = function () { reject(new Error('decode')); };
      img.src = dataUrl;
    });
  }

  async function browserOcr(src, sw, sh) {
    if (typeof window.TextDetector !== 'function') return '';
    try {
      var det = new window.TextDetector();
      var blocks = await det.detect(src);
      return (blocks || []).map(function (b) { return b.rawText || ''; }).filter(Boolean).join('\n').slice(0, 1200);
    } catch (e) { return ''; }
  }

  // Public: prepare an image File into an attachment object (preview + stats + vision payload).
  V.prepareImage = async function (file) {
    var bytes = file.size || 0;
    var name = file.name || 'image';
    var ext = (name.split('.').pop() || '').toLowerCase();
    var format = (file.type && file.type.indexOf('image/') === 0) ? file.type.split('/')[1].toUpperCase() : (ext || 'IMAGE').toUpperCase();
    if (format === 'JPEG') format = 'JPG';
    var att = {
      id: 'a' + Solar.U.uid(8), name: name, size: bytes, sizeLabel: V.formatFileSize(bytes),
      type: file.type || '', kind: 'image', format: format, bytes: bytes
    };
    var head = new Uint8Array(await file.slice(0, 262144).arrayBuffer().catch(function () { return new ArrayBuffer(0); }));
    att.orientation = exifOrientationName(head);

    var src, sw, sh;
    try {
      src = await decodeImage(file);
      sw = src.width || src.naturalWidth; sh = src.height || src.naturalHeight;
    } catch (e) {
      // Unsupported-in-browser format (e.g. HEIC on some builds): keep the raw file as a preview fallback
      var fr = await new Promise(function (resolve) {
        var r = new FileReader();
        r.onload = function () { resolve(r.result); }; r.onerror = function () { resolve(null); };
        r.readAsDataURL(file);
      });
      att.kind = 'image'; att.dataUrl = fr || ''; att.width = 0; att.height = 0;
      att.aspect = '?'; att.brightness = 0; att.contrast = 0; att.palette = [];
      att.decodeFailed = true;
      return att;
    }

    att.width = sw; att.height = sh;
    att.aspect = V.aspectRatioLabel(sw, sh);

    // Metadata sample (max 128 px, alpha preserved)
    try {
      var sampleCv = drawScaled(src, sw, sh, 128);
      var imgData = sampleCv.getContext('2d').getImageData(0, 0, sampleCv.width, sampleCv.height);
      var st = computeStats(imgData);
      att.palette = st.palette; att.brightness = st.brightness; att.contrast = st.contrast;
    } catch (e) { att.palette = []; att.brightness = 0; att.contrast = 0; }

    // Preview data URL (persisted, ≤1024 px q0.84)
    try {
      var prevCv = drawScaled(src, sw, sh, V.PREVIEW_SIDE);
      att.dataUrl = prevCv.toDataURL('image/jpeg', V.PREVIEW_QUALITY);
    } catch (e) { att.dataUrl = ''; }

    // Crisp vision payload (≤1536 px q0.88 — Android VisionTools.VISION_JPEG_QUALITY) — kept in
    // memory only (non-enumerable so it never bloats localStorage chat history).
    try {
      var visCv = drawScaled(src, sw, sh, V.MAX_VISION_SIDE);
      var visionUrl = visCv.toDataURL('image/jpeg', V.VISION_JPEG_QUALITY);
      Object.defineProperty(att, 'visionDataUrl', { value: visionUrl, writable: true, enumerable: false, configurable: true });
    } catch (e) {}

    // Optional browser OCR hint (Shape Detection API)
    try { att.ocrHint = await browserOcr(src, sw, sh); } catch (e) { att.ocrHint = ''; }
    try { if (src.close) src.close(); } catch (e) {}
    return att;
  };

  // ---------------------------------------------------------------------------------------------
  // Local document intelligence (text / code / PDF / ZIP / DOCX / XLSX / PPTX / EPUB)
  // ---------------------------------------------------------------------------------------------
  var TEXT_EXT = /^(txt|md|markdown|json|csv|tsv|log|xml|yaml|yml|ini|toml|html?|css|scss|sass|less|js|mjs|cjs|ts|tsx|jsx|py|rb|go|rs|java|kt|kts|swift|c|h|cpp|hpp|cc|cxx|cs|php|sh|bash|zsh|sql|svg|vue|svelte|dart|lua|r|pl|pm|fs|vb|m|mm|asm|bat|ps1|gradle|properties|env|conf|cfg|rtf|srt|vtt|yaml|toml|dockerfile|tex|bib|nix|tf|proto|graphql|gql)$/i;
  var CODE_EXT = /^(js|mjs|cjs|ts|tsx|jsx|py|rb|go|rs|java|kt|kts|swift|c|h|cpp|hpp|cc|cxx|cs|php|sh|bash|zsh|sql|css|scss|sass|less|vue|svelte|dart|lua|r|pl|pm|fs|vb|m|mm|asm|bat|ps1|gradle|html?|xml)$/i;
  var AUDIO_EXT = /^(mp3|wav|m4a|aac|ogg|oga|flac|opus|wma|aiff?)$/i;
  var VIDEO_EXT = /^(mp4|webm|mov|mkv|avi|m4v|ogv|3gp|mpe?g)$/i;

  function extOf(name) { var m = /\.([A-Za-z0-9]+)$/.exec(String(name || '')); return m ? m[1].toLowerCase() : ''; }

  function decodeText(u8) {
    try { return new TextDecoder('utf-8', { fatal: false }).decode(u8); }
    catch (e) { var s = ''; for (var i = 0; i < u8.length; i++) s += String.fromCharCode(u8[i]); return s; }
  }

  function languageOf(ext) {
    var map = {
      js: 'JavaScript', mjs: 'JavaScript', cjs: 'JavaScript', ts: 'TypeScript', tsx: 'TypeScript', jsx: 'JavaScript',
      py: 'Python', rb: 'Ruby', go: 'Go', rs: 'Rust', java: 'Java', kt: 'Kotlin', kts: 'Kotlin', swift: 'Swift',
      c: 'C', h: 'C header', cpp: 'C++', hpp: 'C++ header', cs: 'C#', php: 'PHP', sh: 'Shell', bash: 'Shell',
      sql: 'SQL', html: 'HTML', htm: 'HTML', css: 'CSS', scss: 'SCSS', sass: 'Sass', less: 'Less', json: 'JSON', xml: 'XML', svg: 'SVG',
      md: 'Markdown', markdown: 'Markdown', csv: 'CSV', tsv: 'TSV', yaml: 'YAML', yml: 'YAML', vue: 'Vue', svelte: 'Svelte',
      dart: 'Dart', lua: 'Lua', r: 'R', pl: 'Perl', pm: 'Perl', fs: 'F#', vb: 'Visual Basic', m: 'Objective-C', mm: 'Objective-C++',
      asm: 'Assembly', bat: 'Batch', ps1: 'PowerShell', gradle: 'Gradle', properties: 'Properties', toml: 'TOML', ini: 'INI', env: 'ENV',
      conf: 'Config', cfg: 'Config', rtf: 'RTF', srt: 'SubRip', vtt: 'WebVTT', log: 'Log', txt: 'Text', tex: 'LaTeX', bib: 'BibTeX',
      nix: 'Nix', tf: 'Terraform', proto: 'Protobuf', graphql: 'GraphQL', gql: 'GraphQL', dockerfile: 'Dockerfile', epub: 'EPUB'
    };
    return map[ext] || (ext ? ext.toUpperCase() : 'Text');
  }

  function splitDelim(line, delim) {
    var out = [], cur = '', q = false;
    for (var i = 0; i < line.length; i++) {
      var c = line[i];
      if (c === '"') { if (q && line[i + 1] === '"') { cur += '"'; i++; } else q = !q; continue; }
      if (c === delim && !q) { out.push(cur); cur = ''; continue; }
      cur += c;
    }
    out.push(cur);
    return out;
  }

  function stripHtmlText(html) {
    return String(html)
      .replace(/<script[\s\S]*?<\/script>/gi, ' ').replace(/<style[\s\S]*?<\/style>/gi, ' ')
      .replace(/<noscript[\s\S]*?<\/noscript>/gi, ' ').replace(/<!--[\s\S]*?-->/g, ' ')
      .replace(/<(?:br|\/p|\/div|\/li|\/h[1-6]|\/tr)\b[^>]*>/gi, '\n')
      .replace(/<[^>]+>/g, ' ')
      .replace(/&nbsp;/g, ' ').replace(/&amp;/g, '&').replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&quot;/g, '"').replace(/&#39;|&apos;/g, "'").replace(/&#(\d+);/g, function (m, n) { return String.fromCharCode(+n); })
      .replace(/[ \t]+/g, ' ').replace(/\n\s+/g, '\n').replace(/\n{3,}/g, '\n\n').trim();
  }

  function rtfToText(rtf) {
    var t = String(rtf || '');
    t = t.replace(/\{\\fonttbl[\s\S]*?\}\s*\}/g, ' ').replace(/\{\\colortbl[\s\S]*?\}/g, ' ').replace(/\{\\stylesheet[\s\S]*?\}/g, ' ');
    t = t.replace(/\{\\\*[^{}]*\}/g, ' ');
    t = t.replace(/\\par[d]?\b/g, '\n').replace(/\\line\b/g, '\n').replace(/\\tab\b/g, '\t');
    t = t.replace(/\\'([0-9a-fA-F]{2})/g, function (m, h) { return String.fromCharCode(parseInt(h, 16)); });
    t = t.replace(/\\u(-?\d+)\??/g, function (m, n) { return String.fromCharCode((+n + 65536) % 65536); });
    t = t.replace(/\\[a-zA-Z]+-?\d* ?/g, '').replace(/[{}]/g, '');
    return t.replace(/[ \t]+\n/g, '\n').replace(/\n{3,}/g, '\n\n').trim();
  }

  function summarizeTextFile(name, ext, text) {
    var lines = text.split(/\r?\n/);
    var nonEmpty = lines.filter(function (l) { return l.trim(); });
    var words = text.trim() ? text.trim().split(/\s+/).length : 0;
    var facts = [];
    facts.push(languageOf(ext) + ' · ' + lines.length + ' lines · ' + words.toLocaleString('en-US') + ' words · ' + text.length.toLocaleString('en-US') + ' chars');
    try {
      if (ext === 'json') {
        var j = JSON.parse(text);
        var top = Array.isArray(j) ? ('array of ' + j.length + ' items') : (j && typeof j === 'object' ? ('object with ' + Object.keys(j).length + ' keys: ' + Object.keys(j).slice(0, 20).join(', ')) : typeof j);
        facts.push('Valid JSON · ' + top);
        if (j && typeof j === 'object' && !Array.isArray(j)) {
          var sub = Object.keys(j).slice(0, 14).map(function (k) {
            var v = j[k];
            var vt = Array.isArray(v) ? 'array[' + v.length + ']' : (v === null ? 'null' : typeof v);
            return k + ': ' + vt + (typeof v === 'string' ? ' "' + v.slice(0, 40) + '"' : ((typeof v === 'number' || typeof v === 'boolean') ? ' ' + v : ''));
          });
          facts.push('Structure: ' + sub.join(' · '));
        } else if (Array.isArray(j) && j.length) {
          facts.push('First item: ' + JSON.stringify(j[0]).slice(0, 400));
        }
        facts.push('Pretty preview:\n' + JSON.stringify(j, null, 2).slice(0, 1500));
      } else if (ext === 'csv' || ext === 'tsv') {
        var delim = ext === 'tsv' ? '\t' : (text.indexOf('\t') >= 0 && text.indexOf(',') < 0 ? '\t' : ',');
        var rows = nonEmpty.slice(0, 5000).map(function (l) { return splitDelim(l, delim); });
        var header = (rows[0] || []).map(function (c) { return String(c).trim().replace(/^"|"$/g, ''); });
        var dataRows = rows.slice(1);
        var cols = 0;
        rows.slice(0, 60).forEach(function (r) { if (r.length > cols) cols = r.length; });
        facts.push('Table · ' + dataRows.length + ' data rows × ' + cols + ' columns' + (header.length ? ' · header: ' + header.slice(0, 16).join(', ') : ''));
        var stats = [];
        for (var ci = 0; ci < Math.min(cols, 10); ci++) {
          var nums = [], filled = 0;
          for (var ri = 0; ri < dataRows.length && ri < 500; ri++) {
            var cell = String((dataRows[ri] || [])[ci] == null ? '' : dataRows[ri][ci]).trim().replace(/^"|"$/g, '').replace(/[$,%]/g, '');
            if (!cell) continue;
            filled++;
            var nv = Number(cell);
            if (cell !== '' && isFinite(nv)) nums.push(nv);
          }
          if (filled > 0 && nums.length >= Math.max(1, Math.floor(filled * 0.6))) {
            var sum = nums.reduce(function (a2, b2) { return a2 + b2; }, 0);
            stats.push((header[ci] || ('col ' + (ci + 1))) + ': min ' + Math.min.apply(null, nums) + ', max ' + Math.max.apply(null, nums) + ', mean ' + (sum / nums.length).toFixed(2));
          }
        }
        if (stats.length) facts.push('Numeric columns: ' + stats.join(' · '));
        facts.push('First rows:\n' + rows.slice(0, 7).map(function (r, i) {
          if (i === 0) return 'H: ' + r.join(' | ');
          return 'r' + i + ': ' + r.join(' | ');
        }).join('\n'));
      } else if (ext === 'html' || ext === 'htm') {
        var tm = /<title[^>]*>([\s\S]*?)<\/title>/i.exec(text);
        var dm = /<meta[^>]+name=["']description["'][^>]+content=["']([^"']*)["']/i.exec(text);
        var scripts = (text.match(/<script\b/gi) || []).length;
        var styles = (text.match(/<link[^>]+stylesheet\b/gi) || []).length;
        var headings = (text.match(/<h[1-6]\b/gi) || []).length;
        var imgs = (text.match(/<img\b/gi) || []).length;
        facts.push('HTML · ' + headings + ' headings · ' + imgs + ' images · ' + scripts + ' scripts · ' + styles + ' stylesheets' +
          (tm ? ' · title: "' + tm[1].trim().slice(0, 120) + '"' : '') + (dm ? ' · description: "' + dm[1].trim().slice(0, 160) + '"' : ''));
        var stripped = stripHtmlText(text);
        facts.push('Readable text (' + stripped.length.toLocaleString('en-US') + ' chars): ' + stripped.slice(0, 1000));
      } else if (ext === 'rtf') {
        var rtxt = rtfToText(text);
        facts.push('RTF document · ' + (rtxt ? (rtxt.length.toLocaleString('en-US') + ' chars of readable text') : 'no readable text') + (rtxt ? ' · first line: "' + rtxt.split(/\n/)[0].slice(0, 100) + '"' : ''));
      } else if (ext === 'md' || ext === 'markdown') {
        var hs = (text.match(/^#{1,6}\s+.+$/gm) || []);
        facts.push('Markdown · ' + hs.length + ' headings · ' + (text.match(/\[[^\]]+\]\([^)]+\)/g) || []).length + ' links · ' + (text.match(/```/g) || []).length / 2 + ' code blocks' +
          (hs.length ? ' · headings: ' + hs.slice(0, 8).map(function (h) { return '"' + h.replace(/^#+\s*/, '').slice(0, 60) + '"'; }).join(', ') : ''));
      } else if (ext === 'xml' || ext === 'svg') {
        var rm = /<([A-Za-z_][\w:.-]*)[\s>]/.exec(text);
        facts.push((ext === 'svg' ? 'SVG' : 'XML') + ' · root <' + (rm ? rm[1] : '?') + '> · ' + (text.match(/<[A-Za-z_][^>]*>/g) || []).length + ' tags');
        if (ext === 'svg') {
          var vb = /viewBox="([^"]+)"/.exec(text) || /width="([^"]+)"[^>]*height="([^"]+)"/.exec(text);
          if (vb) facts.push('SVG geometry: ' + vb[0].slice(0, 80));
        }
      } else if (/^(yaml|yml|toml|ini|env|conf|cfg|properties)$/.test(ext)) {
        var kv = text.match(/^\s*(?:export\s+)?([A-Za-z0-9_.\-\[\]"']+)\s*[:=]/gm) || [];
        var keys = kv.map(function (s2) { return s2.replace(/^\s*(export\s+)?/, '').replace(/\s*[:=]\s*$/, '').trim(); }).slice(0, 24);
        facts.push((ext === 'yaml' || ext === 'yml' ? 'YAML' : 'Config') + ' · ' + kv.length + ' key/value entries' + (keys.length ? ' · keys: ' + keys.join(', ') : ''));
      } else if (ext === 'srt' || ext === 'vtt') {
        var ts = text.match(/\d{2}:\d{2}:\d{2}[.,]\d{3}\s*-->\s*\d{2}:\d{2}:\d{2}[.,]\d{3}/g) || [];
        var cues = text.match(/^\s*\d+\s*$/gm) || [];
        facts.push((ext === 'srt' ? 'SubRip subtitles' : 'WebVTT subtitles') + ' · ' + Math.max(ts.length, cues.length) + ' cue(s)' + (ts[0] ? ' · first ' + ts[0].replace(/\s+/g, ' ') : ''));
        var firstCue = text.split(/\r?\n\r?\n/).slice(0, 3).join('\n\n');
        if (firstCue) facts.push('First cues:\n' + firstCue.slice(0, 500));
      } else if (ext === 'sql') {
        var stmts = (text.match(/;\s*(?:\r?\n|$)/g) || []).length;
        var tbls = []; var trx = /\b(?:from|join|into|update|table)\s+[`"\[]?([A-Za-z_][\w.]*)/gi, tmm;
        while ((tmm = trx.exec(text))) if (tbls.indexOf(tmm[1]) < 0) tbls.push(tmm[1]);
        facts.push('SQL · ~' + stmts + ' statements · tables/views: ' + (tbls.slice(0, 14).join(', ') || '—'));
        facts.push('First statements:\n' + nonEmpty.slice(0, 5).join('\n').slice(0, 700));
      } else if (ext === 'log') {
        var errs = (text.match(/\b(error|exception|fatal|fail(?:ed)?|warn(?:ing)?)\b/gi) || []).length;
        facts.push('Log file · ' + nonEmpty.length + ' log lines · ' + errs + ' error/warning matches' + (nonEmpty.length ? ' · first: "' + nonEmpty[0].slice(0, 120) + '"' : '') + (nonEmpty.length > 1 ? ' · last: "' + nonEmpty[nonEmpty.length - 1].slice(0, 120) + '"' : ''));
      } else if (CODE_EXT.test(ext)) {
        var syms = [];
        for (var li = 0; li < lines.length && syms.length < 44; li++) {
          var L = lines[li], mx;
          if ((mx = /^\s*(?:export\s+)?(?:default\s+)?(?:async\s+)?function\s*\*?\s*([A-Za-z_$][\w$]*)/.exec(L))) syms.push('fn ' + mx[1] + ' (L' + (li + 1) + ')');
          else if ((mx = /^\s*(?:export\s+)?(?:default\s+)?(?:abstract\s+)?class\s+([A-Za-z_$][\w$]*)/.exec(L))) syms.push('class ' + mx[1] + ' (L' + (li + 1) + ')');
          else if ((mx = /^\s*(?:async\s+)?def\s+([A-Za-z_]\w*)/.exec(L))) syms.push('def ' + mx[1] + ' (L' + (li + 1) + ')');
          else if ((mx = /^\s*(?:private\s+|public\s+|internal\s+|protected\s+)?(?:static\s+)?(?:abstract\s+)?(?:data\s+)?(?:class|interface|enum|object|struct|protocol|record)\s+([A-Za-z_]\w*)/.exec(L))) syms.push('type ' + mx[1] + ' (L' + (li + 1) + ')');
          else if ((mx = /^\s*(?:pub\s+)?(?:async\s+)?(?:fun|fn|func)\s+(?:\([^)]*\)\s*)?([A-Za-z_]\w*)/.exec(L))) syms.push('fn ' + mx[1] + ' (L' + (li + 1) + ')');
          else if ((mx = /^\s*(?:export\s+)?(?:const|let|var)\s+([A-Za-z_$][\w$]*)\s*=\s*(?:async\s*)?(?:\([^)]*\)|[A-Za-z_$][\w$]*)\s*=>/.exec(L))) syms.push('arrow ' + mx[1] + ' (L' + (li + 1) + ')');
          else if ((mx = /^\s*(?:function|func)\s+\([^)]*\)\s*([A-Za-z_]\w*)\s*\{/.exec(L))) syms.push('method ' + mx[1] + ' (L' + (li + 1) + ')');
        }
        var imports = (text.match(/^\s*(?:import|require|#include|using|package)\b.*$/gm) || []).length;
        facts.push('Code · ' + syms.length + ' top-level symbols · ' + imports + ' imports');
        if (syms.length) facts.push('Symbols: ' + syms.slice(0, 28).join(' · '));
      }
    } catch (e) { if (ext === 'json') facts.push('Invalid JSON — ' + String(e.message || e).slice(0, 120)); }
    return facts.join('\n');
  }

  // ---- PDF (pure browser: FlateDecode via DecompressionStream + text operators + Info dict) ----
  function bytesToLatin1(u8) {
    var out = '';
    var step = 0x8000;
    for (var i = 0; i < u8.length; i += step) {
      out += String.fromCharCode.apply(null, u8.subarray(i, Math.min(u8.length, i + step)));
    }
    return out;
  }

  function decodePdfLiteral(s) {
    var out = '';
    for (var i = 0; i < s.length; i++) {
      var c = s[i];
      if (c !== '\\') { out += c; continue; }
      i++;
      if (i >= s.length) break;
      var n = s[i];
      if (n === 'n') out += '\n';
      else if (n === 'r') out += '\r';
      else if (n === 't') out += '\t';
      else if (n === 'b') out += '\b';
      else if (n === 'f') out += '\f';
      else if (n === '(' || n === ')' || n === '\\') out += n;
      else if (n === '\n') { /* line continuation */ }
      else if (n >= '0' && n <= '7') {
        var oct = n;
        for (var k = 0; k < 2 && i + 1 < s.length && s[i + 1] >= '0' && s[i + 1] <= '7'; k++) { oct += s[++i]; }
        out += String.fromCharCode(parseInt(oct, 8));
      } else out += n;
    }
    return out;
  }

  function decodePdfHex(hex) {
    var h = hex.replace(/\s+/g, '');
    if (h.length % 2) h += '0';
    var bytes = new Uint8Array(h.length / 2);
    for (var i = 0; i < bytes.length; i++) bytes[i] = parseInt(h.substr(i * 2, 2), 16) || 0;
    if (bytes.length >= 2 && bytes[0] === 0xFE && bytes[1] === 0xFF) {
      var out = '';
      for (var j = 2; j + 1 < bytes.length; j += 2) out += String.fromCharCode((bytes[j] << 8) | bytes[j + 1]);
      return out;
    }
    try { return new TextDecoder('windows-1252').decode(bytes); } catch (e) { return bytesToLatin1(bytes); }
  }

  function extractPdfTextOperators(content) {
    // Scans a PDF content stream for text-showing operators (Tj / TJ / ' / ") and builds lines.
    var out = [];
    var line = '';
    var i = 0, n = content.length;
    function flush() { if (line.trim()) out.push(line.trim()); line = ''; }
    while (i < n) {
      var c = content[i];
      if (c === '(') {
        var depth = 1, j = i + 1, buf = '';
        while (j < n && depth > 0) {
          var ch = content[j];
          if (ch === '\\') { buf += ch + (content[j + 1] || ''); j += 2; continue; }
          if (ch === '(') depth++;
          else if (ch === ')') { depth--; if (depth === 0) break; }
          buf += ch; j++;
        }
        // operator right after string?
        var rest = content.slice(j + 1, j + 8);
        if (/^\s*(Tj|TJ|'|")/.test(rest)) line += decodePdfLiteral(buf);
        i = j + 1;
        continue;
      }
      if (c === '<' && content[i + 1] !== '<') {
        var end = content.indexOf('>', i);
        if (end > i) {
          var hex = content.slice(i + 1, end);
          if (/^[0-9A-Fa-f\s]+$/.test(hex)) {
            var rest2 = content.slice(end + 1, end + 8);
            if (/^\s*(Tj|TJ|'|")/.test(rest2)) line += decodePdfHex(hex);
          }
          i = end + 1;
          continue;
        }
      }
      if (c === 'T' && (content[i + 1] === 'd' || content[i + 1] === 'D' || content[i + 1] === '*')) { flush(); i += 2; continue; }
      if (c === 'E' && content[i + 1] === 'T') { flush(); i += 2; continue; }
      if (c === '[' || c === ']') { i++; continue; }
      if (content.startsWith('TJ', i) || content.startsWith('Tj', i)) { i += 2; continue; }
      if ((c === "'" || c === '"') && (i === 0 || /\s/.test(content[i - 1]))) { flush(); i++; continue; }
      if (c === '\n' || c === '\r') { flush(); }
      i++;
    }
    flush();
    return out.join('\n');
  }

  async function inflateBytes(u8, fmt) {
    if (typeof DecompressionStream === 'undefined') return null;
    // Some PDF writers leave trailing whitespace/EOL bytes after the zlib stream — Chromium's
    // DecompressionStream rejects those as a stream error, so try trimmed tails as fallbacks.
    var variants = [u8];
    var end = u8.length;
    while (end > 0 && (u8[end - 1] === 0x0A || u8[end - 1] === 0x0D || u8[end - 1] === 0x20)) end--;
    if (end < u8.length) variants.push(u8.subarray(0, end));
    for (var t = 1; t <= 4 && end - t > 0; t++) variants.push(u8.subarray(0, end - t));
    for (var i = 0; i < variants.length; i++) {
      try {
        var stream = new Blob([variants[i]]).stream().pipeThrough(new DecompressionStream(fmt));
        var ab = await new Response(stream).arrayBuffer();
        return new Uint8Array(ab);
      } catch (e) {}
    }
    return null;
  }

  function pdfInfoValue(latin, key) {
    var rx = new RegExp('/' + key + '\\s*(\\(((?:\\\\.|[^\\\\()])*)\\)|<([0-9A-Fa-f\\s]+)>)');
    var m = rx.exec(latin);
    if (!m) return '';
    if (m[2] != null) return decodePdfLiteral(m[2]).replace(/\s+/g, ' ').trim();
    if (m[3]) return decodePdfHex(m[3]).replace(/\s+/g, ' ').trim();
    return '';
  }

  async function analyzePdf(u8, name) {
    var latin = bytesToLatin1(u8);
    var pages = (latin.match(/\/Type\s*\/Page(?![s\w])/g) || []).length;
    var title = pdfInfoValue(latin, 'Title'), author = pdfInfoValue(latin, 'Author'), prod = pdfInfoValue(latin, 'Producer'), creator = pdfInfoValue(latin, 'Creator');
    // Walk stream objects
    var streams = [];
    var rx = /stream\r?\n/g, m;
    while ((m = rx.exec(latin)) && streams.length < 400) {
      var start = m.index + m[0].length;
      var endIdx = latin.indexOf('endstream', start);
      if (endIdx < 0) break;
      var dictStart = Math.max(0, m.index - 400);
      var dict = latin.slice(dictStart, m.index);
      streams.push({ start: start, end: endIdx, flate: /\/FlateDecode/.test(dict), isImage: /\/Subtype\s*\/Image/.test(dict), isFont: /\/Type\s*\/Font/.test(dict) });
      rx.lastIndex = endIdx + 9;
    }
    var textParts = [];
    var totalLen = 0;
    for (var si = 0; si < streams.length; si++) {
      var st = streams[si];
      if (st.isImage || st.isFont) continue;
      if (totalLen > 900000) break;
      var rawBytes = u8.subarray(st.start, st.end);
      var bytes = rawBytes;
      if (st.flate) {
        var inf = await inflateBytes(rawBytes, 'deflate');
        if (!inf) inf = await inflateBytes(rawBytes, 'deflate-raw');
        if (!inf) continue;
        bytes = inf;
      }
      totalLen += bytes.length;
      var content = bytesToLatin1(bytes);
      if (!/\bTj\b|\bTJ\b/.test(content)) continue;
      var t = extractPdfTextOperators(content);
      if (t && t.trim()) textParts.push(t.trim());
    }
    var text = textParts.join('\n').replace(/\n{3,}/g, '\n\n').trim();
    var facts = [];
    facts.push('PDF · ' + (pages ? pages + ' page' + (pages === 1 ? '' : 's') : 'page count unknown') + ' · ' + V.formatFileSize(u8.length));
    if (title) facts.push('Title: "' + title.slice(0, 160) + '"');
    if (author) facts.push('Author: ' + author.slice(0, 120));
    if (prod || creator) facts.push('Producer: ' + (prod || creator).slice(0, 120));
    facts.push(text ? ('Embedded text layer: ' + text.length.toLocaleString('en-US') + ' chars extracted locally') :
      'No embedded text layer found (scanned / image-only PDF — text recognition would need the vision model)');
    var block = V.FILE_MARKER + ' "' + String(name || 'file').replace(/"/g, "'") + '" · ' + V.formatFileSize(u8.length) + ' · PDF]\n' +
      facts.join('\n') + '\n' +
      (text ? ('Extracted text (verbatim, first ' + Math.min(V.MAX_FILE_TEXT, text.length).toLocaleString('en-US') + ' chars):\n```\n' + text.slice(0, V.MAX_FILE_TEXT) + '\n```\n') : '') +
      V.FILE_END;
    return { block: block, summary: facts.join(' · '), kind: 'PDF' };
  }

  // ---- ZIP (central directory) + DOCX / XLSX / PPTX / EPUB text via inflated XML ----
  function zipEntries(u8) {
    var end = -1;
    for (var i = u8.length - 22; i >= Math.max(0, u8.length - 65558); i--) {
      if (u8[i] === 0x50 && u8[i + 1] === 0x4B && u8[i + 2] === 0x05 && u8[i + 3] === 0x06) { end = i; break; }
    }
    if (end < 0) return null;
    var dv = new DataView(u8.buffer, u8.byteOffset, u8.byteLength);
    var count = dv.getUint16(end + 10, true);
    var cdOff = dv.getUint32(end + 16, true);
    var entries = [];
    var p = cdOff;
    for (var n = 0; n < count && p + 46 <= u8.length; n++) {
      if (dv.getUint32(p, true) !== 0x02014b50) break;
      var method = dv.getUint16(p + 10, true);
      var compSize = dv.getUint32(p + 20, true);
      var uncompSize = dv.getUint32(p + 24, true);
      var nameLen = dv.getUint16(p + 28, true);
      var extraLen = dv.getUint16(p + 30, true);
      var commentLen = dv.getUint16(p + 32, true);
      var localOff = dv.getUint32(p + 42, true);
      var name = decodeText(u8.subarray(p + 46, p + 46 + nameLen));
      entries.push({ name: name, method: method, compSize: compSize, uncompSize: uncompSize, localOff: localOff });
      p += 46 + nameLen + extraLen + commentLen;
      if (entries.length > 600) break;
    }
    return { count: count, entries: entries };
  }

  async function zipReadEntry(u8, entry) {
    var dv = new DataView(u8.buffer, u8.byteOffset, u8.byteLength);
    var lo = entry.localOff;
    if (dv.getUint32(lo, true) !== 0x04034b50) return null;
    var nameLen = dv.getUint16(lo + 26, true);
    var extraLen = dv.getUint16(lo + 28, true);
    var start = lo + 30 + nameLen + extraLen;
    var data = u8.subarray(start, start + entry.compSize);
    if (entry.method === 0) return data;
    if (entry.method === 8) {
      var out = await inflateBytes(data, 'deflate-raw');
      return out || null;
    }
    return null;
  }

  function decodeXmlEntities(t) {
    return String(t == null ? '' : t)
      .replace(/&amp;/g, '&').replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&quot;/g, '"').replace(/&apos;/g, "'")
      .replace(/&#x([0-9a-fA-F]+);/g, function (m, h) { return String.fromCharCode(parseInt(h, 16)); })
      .replace(/&#(\d+);/g, function (m, n) { return String.fromCharCode(+n); });
  }

  function xmlToText(xml) {
    var t = String(xml)
      .replace(/<\/(w:p|a:p|text:p|text:h|row|c:tx|si)>/gi, '\n')
      .replace(/<(w:tab|w:br|text:line-break|text:s)\b[^>]*\/?>/gi, ' ')
      .replace(/<\/w:tc>/gi, ' | ')
      .replace(/<[^>]+>/g, ' ')
      .replace(/&amp;/g, '&').replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&quot;/g, '"').replace(/&#160;/g, ' ');
    t = t.replace(/[ \t]+/g, ' ').split('\n').map(function (s2) { return s2.trim(); }).filter(Boolean).join('\n');
    return t;
  }

  // DOCX word/document.xml → headings, paragraphs and "| cell | cell |" table rows (in document order)
  function docxToText(xml) {
    var tables = [];
    var xml2 = String(xml).replace(/<w:tbl[\s>][\s\S]*?<\/w:tbl>/g, function (tbl) {
      var rows = [];
      var trRx = /<w:tr[\s>][\s\S]*?<\/w:tr>/g, tr;
      while ((tr = trRx.exec(tbl))) {
        var cells = [];
        var tcRx = /<w:tc[\s>][\s\S]*?<\/w:tc>/g, tc;
        while ((tc = tcRx.exec(tr[0]))) {
          var txt = '';
          var tRx = /<w:t(?:\s[^>]*)?>([\s\S]*?)<\/w:t>/g, tm;
          while ((tm = tRx.exec(tc[0]))) txt += decodeXmlEntities(tm[1]);
          txt = txt.replace(/\s+/g, ' ').trim();
          if (txt) cells.push(txt);
        }
        if (cells.length) rows.push('| ' + cells.join(' | ') + ' |');
      }
      if (!rows.length) return '';
      var idx = tables.push(rows.join('\n')) - 1;
      return '<w:p><w:t>@@TBL' + idx + '@@</w:t></w:p>';
    });
    var out = [];
    var pRx = /<w:p[\s>][\s\S]*?<\/w:p>/g, m;
    while ((m = pRx.exec(xml2)) && out.join('\n').length < 30000) {
      var p = m[0];
      var style = (/<w:pStyle[^>]*w:val="([^"]+)"/.exec(p) || [])[1] || '';
      var text = '';
      var tRx2 = /<w:t(?:\s[^>]*)?>([\s\S]*?)<\/w:t>|<w:tab\b[^>]*\/>|<w:br\b[^>]*\/>/g, tm2;
      while ((tm2 = tRx2.exec(p))) {
        if (tm2[1] != null) {
          var mm = /^@@TBL(\d+)@@$/.exec(tm2[1]);
          if (mm) text += tables[+mm[1]] + '\n';
          else text += decodeXmlEntities(tm2[1]);
        } else text += ' ';
      }
      text = text.replace(/\u00a0/g, ' ');
      var clean = text.replace(/[ \t]+/g, ' ').replace(/\n\s+/g, '\n').trim();
      if (!clean) continue;
      if (clean.indexOf('| ') === 0) out.push(clean);
      else if (/^Heading\s*\d/i.test(style) || /^Title$/i.test(style)) out.push((style.match(/\d/) && style.match(/\d/)[0] > 1 ? new Array(+style.match(/\d/)[0] + 1).join('#') : '#') + ' ' + clean.replace(/\s+/g, ' '));
      else if (/^List/i.test(style)) out.push('• ' + clean.replace(/\s+/g, ' '));
      else out.push(clean.replace(/\s+/g, ' '));
    }
    return out.join('\n');
  }

  async function analyzeXlsx(u8, files) {
    var shared = [];
    var ssEntry = files.filter(function (e) { return e.name === 'xl/sharedStrings.xml'; })[0];
    if (ssEntry) {
      var sb = await zipReadEntry(u8, ssEntry);
      if (sb) {
        var sxml = decodeText(sb);
        var siRx = /<si[\s>][\s\S]*?<\/si>/g, si;
        while ((si = siRx.exec(sxml))) {
          var t = '';
          var tRx = /<t[^>]*>([\s\S]*?)<\/t>/g, tm;
          while ((tm = tRx.exec(si[0]))) t += decodeXmlEntities(tm[1]);
          shared.push(t);
        }
      }
    }
    var relMap = {};
    var relEntry = files.filter(function (e) { return e.name === 'xl/_rels/workbook.xml.rels'; })[0];
    if (relEntry) {
      var rb = await zipReadEntry(u8, relEntry);
      if (rb) {
        var rxml = decodeText(rb);
        var rRx = /<Relationship\b[^>]*Id="([^"]+)"[^>]*Target="([^"]+)"/g, rm;
        while ((rm = rRx.exec(rxml))) relMap[rm[1]] = rm[2];
      }
    }
    var sheets = [];
    var wbEntry = files.filter(function (e) { return e.name === 'xl/workbook.xml'; })[0];
    if (wbEntry) {
      var wb = await zipReadEntry(u8, wbEntry);
      if (wb) {
        var wxml = decodeText(wb);
        var sRx = /<sheet\b[^>]*name="([^"]+)"[^>]*?r:id="([^"]+)"[^>]*\/?>/g, sm;
        while ((sm = sRx.exec(wxml))) sheets.push({ name: decodeXmlEntities(sm[1]), rid: sm[2] });
        if (!sheets.length) {
          var sRx2 = /<sheet\b[^>]*name="([^"]+)"[^>]*\/?>/g;
          while ((sm = sRx2.exec(wxml))) sheets.push({ name: decodeXmlEntities(sm[1]), rid: '' });
        }
      }
    }
    var sheetFiles = files.filter(function (e) { return /^xl\/worksheets\/sheet\d+\.xml$/.test(e.name); }).sort(function (x, y) { return parseInt(x.name.match(/\d+/)[0], 10) - parseInt(y.name.match(/\d+/)[0], 10); });
    if (!sheets.length) sheets = sheetFiles.map(function (e, i) { return { name: 'Sheet' + (i + 1), rid: '' }; });
    var out = [];
    var totalRows = 0;
    for (var si2 = 0; si2 < sheets.length && si2 < 8; si2++) {
      var sh = sheets[si2];
      var target = '';
      if (sh.rid && relMap[sh.rid]) {
        target = relMap[sh.rid].replace(/^\/?xl\//, '').replace(/^\.\.\//, '');
        if (target.indexOf('worksheets/') < 0) target = 'worksheets/' + target.replace(/^\/+/, '');
        target = 'xl/' + target;
      }
      var sf = files.filter(function (e) { return e.name === target; })[0] || sheetFiles[si2];
      if (!sf) continue;
      var xb = await zipReadEntry(u8, sf);
      if (!xb) continue;
      var xx = decodeText(xb);
      var dim = (/<dimension\b[^>]*ref="([^"]+)"/.exec(xx) || [])[1] || '';
      var rows = [];
      var rowRx = /<row\b[^>]*>([\s\S]*?)<\/row>/g, rw;
      var rowCount = (xx.match(/<row\b/g) || []).length;
      while ((rw = rowRx.exec(xx)) && rows.length < 36) {
        var cells = [];
        var cRx = /<c\b([^>]*?)(?:\/>|>([\s\S]*?)<\/c>)/g, cm;
        while ((cm = cRx.exec(rw[1]))) {
          var attrs = cm[1] || '', inner = cm[2] || '';
          var refM = /\br="([A-Z]+\d+)"/.exec(attrs);
          var ref = refM ? refM[1] : '';
          var typ = (/\bt="([^"]+)"/.exec(attrs) || [])[1] || 'n';
          var v = '';
          var vm = /<v[^>]*>([\s\S]*?)<\/v>/.exec(inner);
          if (typ === 's' && vm) v = shared[+vm[1]] || '';
          else if (typ === 'inlineStr') {
            var im = /<t[^>]*>([\s\S]*?)<\/t>/g, it;
            var ism = /<is>([\s\S]*?)<\/is>/.exec(inner);
            var src = ism ? ism[1] : '';
            while ((it = im.exec(src))) v += decodeXmlEntities(it[1]);
          } else if (typ === 'str' && vm) v = decodeXmlEntities(vm[1]);
          else if (typ === 'b' && vm) v = vm[1] === '1' ? 'TRUE' : 'FALSE';
          else if (vm) v = vm[1];
          v = String(v).replace(/\s+/g, ' ').trim();
          if (v !== '') cells.push((ref ? ref + ': ' : '') + v);
        }
        if (cells.length) rows.push('r' + (rows.length + 1) + ': ' + cells.join(' | '));
      }
      totalRows += rowCount;
      out.push('Sheet "' + sh.name + '"' + (dim ? ' · range ' + dim : '') + ' · ' + rowCount + ' rows');
      if (rows.length) out.push(rows.join('\n'));
    }
    return { sheets: sheets.map(function (x) { return x.name; }), totalRows: totalRows, text: out.join('\n').slice(0, V.MAX_FILE_TEXT) };
  }

  // ODT / ODS / ODP — content.xml in the OpenDocument zip
  async function analyzeOdf(u8, files, ext) {
    var mt = '';
    var me = files.filter(function (e) { return e.name === 'mimetype'; })[0];
    if (me) { var mb = await zipReadEntry(u8, me); if (mb) mt = decodeText(mb).trim(); }
    var kind = (ext === 'odt' || /opendocument\.text/.test(mt)) ? 'ODT' : (ext === 'ods' || /opendocument\.spreadsheet/.test(mt)) ? 'ODS' : (ext === 'odp' || /opendocument\.presentation/.test(mt)) ? 'ODP' : 'ODF';
    var ce = files.filter(function (e) { return e.name === 'content.xml'; })[0];
    if (!ce) return null;
    var cb = await zipReadEntry(u8, ce);
    if (!cb) return null;
    var xml = decodeText(cb);
    var facts = [], text = '';
    if (kind === 'ODS') {
      var tables = [];
      var tRx = /<table:table\b[^>]*table:name="([^"]*)"[^>]*>([\s\S]*?)<\/table:table>/g, tm;
      while ((tm = tRx.exec(xml))) {
        var rows = [];
        var rRx = /<table:table-row\b[^>]*>([\s\S]*?)<\/table:table-row>/g, rm;
        while ((rm = rRx.exec(tm[2])) && rows.length < 60) {
          var cells = [];
          var cRx = /<table:table-cell\b([^>]*?)(?:\/>|>([\s\S]*?)<\/table:table-cell>)/g, cm;
          while ((cm = cRx.exec(rm[1]))) {
            var rep = parseInt((/number-columns-repeated="(\d+)"/.exec(cm[1] || '') || [])[1] || '1', 10) || 1;
            var ct = '';
            if (cm[2]) {
              var pRx = /<text:p[\s>][\s\S]*?<\/text:p>/g, pm;
              while ((pm = pRx.exec(cm[2]))) ct += (ct ? ' ' : '') + decodeXmlEntities(pm[0].replace(/<[^>]+>/g, ''));
            }
            ct = ct.replace(/\s+/g, ' ').trim();
            if (rep > 20) rep = 1;
            for (var rp = 0; rp < rep; rp++) { cells.push(ct); if (cells.length > 30) break; }
          }
          while (cells.length && cells[cells.length - 1] === '') cells.pop();
          if (cells.length) rows.push(cells);
        }
        tables.push({ name: decodeXmlEntities(tm[1] || ('Sheet' + (tables.length + 1))), rows: rows });
      }
      var lines = [];
      tables.slice(0, 6).forEach(function (tb) {
        lines.push('Sheet "' + tb.name + '" · ' + tb.rows.length + ' rows × ' + ((tb.rows[0] || []).length) + ' columns');
        tb.rows.slice(0, 30).forEach(function (r, ri) { lines.push('r' + (ri + 1) + ': ' + r.join(' | ')); });
      });
      text = lines.join('\n');
      facts.push('ODS spreadsheet · ' + tables.length + ' sheet' + (tables.length === 1 ? '' : 's') + ': ' + tables.map(function (x) { return x.name; }).join(', '));
    } else if (kind === 'ODP') {
      var pages = xml.split(/<draw:page\b/).slice(1);
      var pl = [];
      pages.forEach(function (p, i) {
        var ptxt = xmlToText('<x>' + p.replace(/<\/draw:page>[\s\S]*$/, '') + '</x>');
        if (ptxt) pl.push('Slide ' + (i + 1) + ':\n' + ptxt);
      });
      text = pl.join('\n\n').slice(0, V.MAX_FILE_TEXT);
      facts.push('ODP presentation · ' + pages.length + ' slide' + (pages.length === 1 ? '' : 's'));
    } else {
      var hx = xml.replace(/<text:h[^>]*text:outline-level="(\d)"[^>]*>([\s\S]*?)<\/text:h>/g, function (m, lvl, inner) {
        return '\n' + new Array(+lvl + 1).join('#') + ' ' + decodeXmlEntities(inner.replace(/<[^>]+>/g, '')) + '\n';
      });
      // table rows → "| a | b |"
      hx = hx.replace(/<table:table-row\b[^>]*>[\s\S]*?<\/table:table-row>/g, function (row) {
        var cells = [];
        var tcRx = /<table:table-cell\b[^>]*>([\s\S]*?)<\/table:table-cell>/g, tc;
        while ((tc = tcRx.exec(row))) {
          var ct2 = decodeXmlEntities(tc[1].replace(/<[^>]+>/g, ' ')).replace(/\s+/g, ' ').trim();
          if (ct2) cells.push(ct2);
        }
        return cells.length ? '\n<text:p>' + '| ' + cells.join(' | ') + ' |' + '</text:p>\n' : '';
      });
      text = xmlToText(hx).slice(0, V.MAX_FILE_TEXT);
      facts.push('ODT document · ' + text.split('\n').length + ' paragraphs/headings · ' + text.length.toLocaleString('en-US') + ' chars');
    }
    if (text) facts.push('Extracted text:\n' + text);
    return { kind: kind, text: text, facts: facts };
  }

  async function analyzeZip(u8, name, ext) {
    var z = zipEntries(u8);
    if (!z) return null;
    var entries = z.entries;
    var files = entries.filter(function (e) { return !/\/$/.test(e.name); });
    var dirs = entries.filter(function (e) { return /\/$/.test(e.name); });
    var totalUncomp = 0, totalComp = 0;
    files.forEach(function (e) { totalUncomp += e.uncompSize; totalComp += e.compSize; });
    var facts = [];
    var kind = ext === 'zip' ? 'ZIP' : ext.toUpperCase();
    facts.push(kind + ' archive · ' + files.length + ' files · ' + dirs.length + ' folders · ' + V.formatFileSize(totalUncomp) + ' uncompressed (' + V.formatFileSize(totalComp) + ' compressed)');
    var roots = {};
    entries.forEach(function (e) { var r = e.name.split('/')[0]; roots[r] = (roots[r] || 0) + 1; });
    var rootKeys = Object.keys(roots).slice(0, 8).map(function (k) { return k + (roots[k] > 1 || entries.some(function (e) { return e.name === k + '/' || e.name.indexOf(k + '/') === 0; }) ? '/' : ''); });
    facts.push('Top-level: ' + rootKeys.join(', '));
    facts.push('Listing (first ' + Math.min(40, files.length) + '): ' + files.slice(0, 40).map(function (e) { return e.name + ' (' + V.formatFileSize(e.uncompSize) + ')'; }).join(', '));

    var extracted = '';
    var isDocx = files.some(function (e) { return e.name === 'word/document.xml'; });
    var isXlsx = files.some(function (e) { return e.name === 'xl/workbook.xml'; });
    var isPptx = files.some(function (e) { return /^ppt\/slides\/slide\d+\.xml$/.test(e.name); });
    var isEpub = files.some(function (e) { return e.name === 'mimetype' || /\.opf$/.test(e.name); });
    var isOdf = files.some(function (e) { return e.name === 'content.xml' && /^(odt|ods|odp|odg|odf)$/.test(ext); });

    if (isOdf) {
      var od = await analyzeOdf(u8, files, ext);
      if (od) {
        kind = od.kind;
        facts.push.apply(facts, od.facts);
        extracted = od.text || '';
      }
    } else if (isDocx) {
      kind = 'DOCX';
      var de = files.filter(function (e) { return e.name === 'word/document.xml'; })[0];
      if (de) {
        var db = await zipReadEntry(u8, de);
        if (db) {
          extracted = docxToText(decodeText(db)).slice(0, V.MAX_FILE_TEXT);
          facts.push('DOCX document text extracted locally: ' + extracted.length.toLocaleString('en-US') + ' chars (headings, paragraphs, tables)');
        }
      }
    } else if (isXlsx) {
      kind = 'XLSX';
      var xr = await analyzeXlsx(u8, files);
      if (xr) {
        extracted = xr.text || '';
        facts.push('XLSX workbook · ' + xr.sheets.length + ' sheet' + (xr.sheets.length === 1 ? '' : 's') + ': ' + xr.sheets.join(', ') + ' · ~' + xr.totalRows + ' rows total');
      }
    } else if (isPptx) {
      kind = 'PPTX';
      var slideFiles = files.filter(function (e) { return /^ppt\/slides\/slide\d+\.xml$/.test(e.name); })
        .sort(function (x, y) { return parseInt(x.name.match(/\d+/)[0], 10) - parseInt(y.name.match(/\d+/)[0], 10); }).slice(0, 30);
      var sparts = [];
      for (var wi2 = 0; wi2 < slideFiles.length; wi2++) {
        var eb2 = await zipReadEntry(u8, slideFiles[wi2]);
        if (!eb2) continue;
        var stxt = xmlToText(decodeText(eb2));
        if (stxt) sparts.push('Slide ' + (wi2 + 1) + ':\n' + stxt);
        if (sparts.join('\n').length > V.MAX_FILE_TEXT) break;
      }
      extracted = sparts.join('\n\n').slice(0, V.MAX_FILE_TEXT);
      facts.push('PPTX presentation · ' + slideFiles.length + ' slide' + (slideFiles.length === 1 ? '' : 's') + ' · text extracted locally: ' + extracted.length.toLocaleString('en-US') + ' chars');
    } else if (isEpub) {
      kind = 'EPUB';
      var epFiles = files.filter(function (e) { return /\.(xhtml|html|htm)$/i.test(e.name); }).slice(0, 30);
      var eparts = [];
      for (var ei = 0; ei < epFiles.length; ei++) {
        var ebb = await zipReadEntry(u8, epFiles[ei]);
        if (!ebb) continue;
        var et = stripHtmlText(decodeText(ebb)).slice(0, 3000);
        if (et) eparts.push(et);
        if (eparts.join('\n').length > V.MAX_FILE_TEXT) break;
      }
      extracted = eparts.join('\n').slice(0, V.MAX_FILE_TEXT);
      facts.push('EPUB book text extracted locally: ' + extracted.length.toLocaleString('en-US') + ' chars from ' + epFiles.length + ' HTML parts');
    } else if (ext === 'zip') {
      // generic ZIP: preview small text files inside
      var textExts = /\.(txt|md|markdown|json|csv|tsv|log|xml|ya?ml|ini|toml|env|conf|cfg|js|mjs|cjs|ts|tsx|jsx|py|rb|go|rs|java|kt|kts|swift|c|h|cpp|hpp|cs|php|sh|bash|sql|html?|css|scss|vue|svelte|dart|lua|srt|vtt|rtf)$/i;
      var small = files.filter(function (e) { return textExts.test(e.name) && e.uncompSize > 0 && e.uncompSize <= 80000; })
        .sort(function (x, y) { return y.uncompSize - x.uncompSize; }).slice(0, 3);
      var prev = [];
      for (var pi = 0; pi < small.length; pi++) {
        var pb = await zipReadEntry(u8, small[pi]);
        if (!pb) continue;
        var pt = decodeText(pb);
        if (pt.indexOf('\u0000') >= 0) continue;
        var summ = summarizeTextFile(small[pi].name, extOf(small[pi].name), pt).split('\n').slice(0, 3).join(' · ');
        prev.push('File "' + small[pi].name + '": ' + summ + '\n```\n' + pt.slice(0, 1500) + '\n```');
        if (prev.join('\n').length > 4500) break;
      }
      if (prev.length) {
        extracted = prev.join('\n\n');
        facts.push('Small text files previewed inside the archive: ' + small.length);
      } else {
        facts.push('No small text files found inside this archive to preview.');
      }
    }
    var block = V.FILE_MARKER + ' "' + String(name || 'file').replace(/"/g, "'") + '" · ' + V.formatFileSize(u8.length) + ' · ' + kind + ']\n' +
      facts.join('\n') + '\n' +
      (extracted ? ((isDocx || isXlsx || isPptx || isEpub || isOdf ? 'Extracted text:\n' : '') + '```\n' + extracted + '\n```\n') : '') +
      V.FILE_END;
    return { block: block, summary: facts[0], kind: kind };
  }

  // Audio / video — real metadata probe via <audio>/<video> elements (duration, resolution, format, size)
  function analyzeMedia(u8, name, ext, size) {
    return new Promise(function (resolve) {
      var isVideo = VIDEO_EXT.test(ext);
      var el;
      try { el = document.createElement(isVideo ? 'video' : 'audio'); } catch (e) { resolve(null); return; }
      el.preload = 'metadata'; el.muted = true;
      var url = '';
      try { url = URL.createObjectURL(new Blob([u8], { type: isVideo ? 'video/' + ext : 'audio/' + ext })); } catch (e2) { resolve(null); return; }
      var done = false;
      function finish(meta) { if (done) return; done = true; try { URL.revokeObjectURL(url); } catch (e3) {} resolve(meta); }
      var to = setTimeout(function () { finish(null); }, 5000);
      el.addEventListener('loadedmetadata', function () {
        clearTimeout(to);
        var dur = isFinite(el.duration) ? el.duration : 0;
        var mm = Math.floor(dur / 60), ss = Math.floor(dur % 60);
        var durTxt = mm + ':' + (ss < 10 ? '0' : '') + ss;
        var kind = isVideo ? 'Video' : 'Audio';
        var facts = [];
        facts.push(kind + ' · ' + (ext || 'media').toUpperCase() + ' · ' + V.formatFileSize(size) + ' · duration ' + durTxt + ' (' + dur.toFixed(1) + ' s)');
        if (isVideo) {
          var vw = el.videoWidth || 0, vh = el.videoHeight || 0;
          facts.push('Resolution: ' + (vw && vh ? (vw + '×' + vh + ' px (' + V.aspectRatioLabel(vw, vh) + ')') : 'unknown'));
        }
        facts.push('Note: the browser can read only container metadata here — spoken words/audio content cannot be transcribed locally; describe only the exact metadata above and say the audio content itself is not available.');
        var block = V.FILE_MARKER + ' "' + String(name || 'media').replace(/"/g, "'") + '" · ' + V.formatFileSize(size) + ' · ' + (ext ? ext.toUpperCase() : kind.toUpperCase()) + ']\n' +
          facts.join('\n') + '\n' + V.FILE_END;
        finish({ ok: true, block: block, summary: facts[0], kind: kind });
      });
      el.addEventListener('error', function () { clearTimeout(to); finish(null); });
      el.src = url;
    });
  }

  // Public: analyze one file attachment (bytes provided in memory by the composer, or text fallback).
  V.analyzeFile = async function (att, bytes) {
    var name = att.name || 'file';
    var ext = extOf(name);
    if (ext === 'rtf' || /rtf/.test(att.type || '')) ext = 'rtf';
    var u8 = bytes ? (bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes)) : null;
    var size = att.size || (u8 ? u8.length : 0);
    if (!u8) {
      var b = V.FILE_MARKER + ' "' + String(name).replace(/"/g, "'") + '" · ' + V.formatFileSize(size) + ']\n' +
        (att.text ? ('File text (cached):\n```\n' + String(att.text).slice(0, V.MAX_FILE_TEXT) + '\n```\n') : 'The file bytes are no longer available in this browser session.\n') +
        V.FILE_END;
      return { ok: !!(att.text), block: b, summary: 'Cached text', kind: languageOf(ext) };
    }
    var magic = '';
    if (u8.length >= 4) magic = String.fromCharCode(u8[0], u8[1], u8[2], u8[3]);
    // PDF
    if (ext === 'pdf' || magic.indexOf('%PDF') === 0) {
      var res = { block: '' };
      try { res = await analyzePdf(u8, name); } catch (e) { res.block = ''; }
      if (res.block) return { ok: true, block: res.block, summary: res.summary, kind: res.kind };
      return { ok: false, block: V.FILE_MARKER + ' "' + name + '" · ' + V.formatFileSize(size) + ' · PDF]\nCould not parse this PDF locally.\n' + V.FILE_END, summary: 'PDF', kind: 'PDF' };
    }
    // ZIP / Office / OpenDocument / EPUB
    if (ext === 'zip' || ext === 'docx' || ext === 'xlsx' || ext === 'pptx' || ext === 'epub' || ext === 'odt' || ext === 'ods' || ext === 'odp' || ext === 'jar' || ext === 'apk' || (magic.charCodeAt(0) === 0x50 && magic.charCodeAt(1) === 0x4B)) {
      try {
        var zr = await analyzeZip(u8, name, ext || 'zip');
        if (zr) return { ok: true, block: zr.block, summary: zr.summary, kind: zr.kind };
      } catch (e) {}
    }
    // Audio / video metadata (duration, resolution, format, size)
    if (AUDIO_EXT.test(ext) || VIDEO_EXT.test(ext)) {
      try {
        var mres = await analyzeMedia(u8, name, ext, size);
        if (mres) return mres;
      } catch (eM) {}
      var mb = V.FILE_MARKER + ' "' + String(name).replace(/"/g, "'") + '" · ' + V.formatFileSize(size) + ' · ' + (ext ? ext.toUpperCase() : 'MEDIA') + ']\n' +
        (VIDEO_EXT.test(ext) ? 'Video' : 'Audio') + ' file · ' + (ext || 'media').toUpperCase() + ' · ' + V.formatFileSize(size) + '\n' +
        'The browser could not decode this media container — only the format and size are known; the audio/video content is not available.\n' +
        V.FILE_END;
      return { ok: false, block: mb, summary: (VIDEO_EXT.test(ext) ? 'Video' : 'Audio') + ' · ' + (ext || '').toUpperCase(), kind: VIDEO_EXT.test(ext) ? 'Video' : 'Audio' };
    }
    // Text / code
    var isText = TEXT_EXT.test(ext) || /^text\//.test(att.type || '') || /json|xml|javascript|svg|rtf/.test(att.type || '');
    if (isText) {
      var text = (ext === 'rtf') ? rtfToText(bytesToLatin1(u8.subarray(0, 400000))) : decodeText(u8.subarray(0, 400000));
      if (text.indexOf('\u0000') >= 0 && ext !== 'pdf') return { ok: false, block: V.FILE_MARKER + ' "' + name + '" · ' + V.formatFileSize(size) + ' · ' + languageOf(ext) + ']\nBinary content — not a plain text file.\n' + V.FILE_END, summary: 'Binary', kind: languageOf(ext) };
      var lines = summarizeTextFile(name, ext, text);
      var excerpt = text.slice(0, V.MAX_FILE_TEXT);
      var blk = V.FILE_MARKER + ' "' + String(name).replace(/"/g, "'") + '" · ' + V.formatFileSize(size) + ' · ' + languageOf(ext) + ']\n' +
        'File analysis:\n' + lines + '\n' +
        'Extracted text' + (text.length > excerpt.length ? ' (first ' + excerpt.length.toLocaleString('en-US') + ' of ' + text.length.toLocaleString('en-US') + ' chars)' : '') + ':\n```\n' + excerpt + '\n```\n' +
        V.FILE_END;
      return { ok: true, block: blk, summary: lines, kind: languageOf(ext) };
    }
    // Unknown binary — hex signature + size, honest note
    var sig = [];
    for (var h = 0; h < Math.min(16, u8.length); h++) { var sx = u8[h].toString(16).toUpperCase(); sig.push(sx.length < 2 ? '0' + sx : sx); }
    var ub = V.FILE_MARKER + ' "' + String(name).replace(/"/g, "'") + '" · ' + V.formatFileSize(size) + ' · ' + (ext ? ext.toUpperCase() : 'binary file') + ']\n' +
      'File analysis: binary file, signature ' + sig.join(' ') + '. This file type cannot be read as text in the browser; its content is unknown.\n' +
      V.FILE_END;
    return { ok: false, block: ub, summary: 'Binary file', kind: (ext ? ext.toUpperCase() : 'FILE') };
  };

  // ---------------------------------------------------------------------------------------------
  // Fusion: [Visual analysis — "name" · WxH px (ratio) · size] block (Android VisionFusion.formatBlock)
  // ---------------------------------------------------------------------------------------------
  V.buildVisualBlock = function (att, cloudText, cloudOk, question, ocrText) {
    var name = String(att.name || 'image').replace(/"/g, "'");
    var head = V.VISUAL_MARKER + ' "' + name + '"';
    if (att.width && att.height) head += ' · ' + att.width + '×' + att.height + ' px (' + att.aspect + ')';
    if (att.size) head += ' · ' + V.formatFileSize(att.size);
    head += ']';
    var out = [head];
    var q = String(question || '').trim();
    if (q) out.push('User\'s question about this image: "' + q.replace(/\n/g, ' ').slice(0, 600) + '"');
    var facts = [];
    var pal = att.palette || [];
    if (pal.length) {
      facts.push('dominant color ' + pal[0].hex + ' (' + pal[0].name + ', ' + pal[0].percent + '%)');
      if (pal.length > 1) facts.push('palette ' + pal.slice(1).map(function (c) { return c.hex + ' (' + c.name + ', ' + c.percent + '%)'; }).join(', '));
    }
    if (att.width && att.height) {
      facts.push('brightness ' + att.brightness + '% (' + brightnessWord(att.brightness) + ')');
      facts.push('contrast ' + att.contrast + '% (' + contrastWord(att.contrast) + ')');
    }
    if (att.orientation && att.orientation !== 'upright') facts.push('camera ' + att.orientation + ' (decoded upright)');
    if (att.format) facts.push('format ' + att.format);
    if (facts.length) out.push('Image facts: ' + facts.join('; '));
    if (ocrText) out.push('Exact text read by browser OCR:\n```\n' + String(ocrText).slice(0, 1200) + '\n```');
    else out.push('Exact text read in-browser (OCR): no browser OCR engine is available in this web build — whatever text is visible is transcribed by the deep vision analysis below.');
    if (cloudOk && cloudText) out.push('Deep vision analysis:\n' + String(cloudText).slice(0, V.MAX_CLOUD_CHARS));
    else out.push('Deep vision analysis: unavailable right now — rely only on the exact facts above and honestly say that any detail not listed there could not be recognized.');
    out.push(V.VISUAL_END);
    var block = out.join('\n');
    if (block.length > V.MAX_BLOCK_CHARS) block = block.slice(0, V.MAX_BLOCK_CHARS - V.VISUAL_END.length - 4).trimEnd() + '…\n' + V.VISUAL_END;
    return block;
  };

  // Metadata hint handed to the cloud vision prompt (stays under the 960-char prompt cap).
  function metadataHint(att, ocrText) {
    var parts = [];
    if (att.width && att.height) parts.push(att.width + 'x' + att.height + 'px ' + att.aspect);
    if (att.format) parts.push(att.format);
    if (att.palette && att.palette.length) parts.push('dominant ' + att.palette[0].hex + ' ' + att.palette[0].name + ' ' + att.palette[0].percent + '%');
    if (att.width) parts.push('brightness ' + att.brightness + '% contrast ' + att.contrast + '%');
    var hint = parts.join(', ');
    if (ocrText) hint += (hint ? '; ' : '') + 'OCR: ' + String(ocrText).replace(/\n/g, ' ');
    return hint;
  }

  // Public: the full Android 3.4.7 multi-engine image recognition pipeline for one attachment.
  // Returns { ok, block, cloudOk, cloudText, route, ms, meta } — never invents image content.
  V.analyzeImage = async function (att, question, opts) {
    opts = opts || {};
    if (opts.onStatus) opts.onStatus('Analyzing image…');
    var dataUrl = att.visionDataUrl || att.dataUrl;
    var ocrText = att.ocrHint || '';
    var cloud = { ok: false, text: '', route: 'none', ms: 0 };
    if (dataUrl && navigator.onLine !== false && !(opts.signal && opts.signal.aborted)) {
      var hint = metadataHint(att, ocrText);
      var prompt = V.visionPrompt(question, hint);
      var concisePrompt = V.visionPromptConcise(question, hint);
      cloud = await V.analyzeCloud(dataUrl, prompt, { signal: opts.signal, budgetMs: opts.budgetMs || 52000, concisePrompt: concisePrompt });
    }
    var block = V.buildVisualBlock(att, cloud.text, cloud.ok, question, ocrText);
    return {
      ok: !!cloud.ok, block: block, cloudOk: !!cloud.ok, cloudText: cloud.text || '',
      route: cloud.route || 'none', ms: cloud.ms || 0,
      meta: { width: att.width, height: att.height, aspect: att.aspect, format: att.format, bytes: att.bytes, brightness: att.brightness, contrast: att.contrast, palette: att.palette, orientation: att.orientation }
    };
  };

  Solar.Vision = V;
})();
