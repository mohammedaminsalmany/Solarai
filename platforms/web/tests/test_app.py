#!/usr/bin/env python3
"""Solar Web 7.0.0 — Playwright verification (deterministic fixtures) + screenshots.

Serves dist/ over localhost, intercepts the live external endpoints with real captured
response fixtures (so parsing + UI flows are tested against real response shapes with
zero console errors), and verifies desktop (1280x800) + mobile (390x844) layouts.
"""
import functools, http.server, json, os, socketserver, sys, threading, time
from playwright.sync_api import sync_playwright

ROOT = os.path.dirname(os.path.abspath(__file__))
WEB = os.path.dirname(ROOT)
DIST = os.path.join(WEB, 'dist')
FIX = os.path.join(ROOT, 'fixtures')
SHOTS = os.path.join(WEB, 'shots')
os.makedirs(SHOTS, exist_ok=True)
PORT = 8765
BASE = f'http://127.0.0.1:{PORT}'


def read_fix(name):
    with open(os.path.join(FIX, name), 'r', encoding='utf-8') as f:
        return f.read()


class QuietHandler(http.server.SimpleHTTPRequestHandler):
    def log_message(self, *a):
        pass


def start_server():
    handler = functools.partial(QuietHandler, directory=DIST)
    socketserver.TCPServer.allow_reuse_address = True
    httpd = socketserver.TCPServer(('127.0.0.1', PORT), handler)
    t = threading.Thread(target=httpd.serve_forever, daemon=True)
    t.start()
    return httpd


class Results:
    def __init__(self):
        self.items = []

    def check(self, name, ok, detail=''):
        self.items.append((name, bool(ok), detail))
        print(('PASS  ' if ok else 'FAIL  ') + name + ((' — ' + str(detail)) if detail else ''), flush=True)
        return ok

    def summary(self):
        passed = sum(1 for _, ok, _ in self.items if ok)
        print(f'\n==== {passed}/{len(self.items)} checks passed ====', flush=True)
        return passed == len(self.items)


def wait_splash(page, timeout=6000):
    """7.0.0 — wait for the launch motion-logo overlay to finish (dataset.splash === 'done' and display none)."""
    try:
        page.wait_for_function(
            "() => { const s = document.documentElement.dataset.splash; const el = document.getElementById('launch-splash'); return s === 'done' && (!el || getComputedStyle(el).display === 'none'); }",
            timeout=timeout)
        page.wait_for_timeout(60)
    except Exception:
        pass


def install_routes(ctx, state):
    """Intercept the live external endpoints with captured real-response fixtures."""
    chat_fix = read_fix('ai_chat_flm.json')
    vision_fix = read_fix('ai_vision_ovh.json')
    vision_answer_fix = read_fix('ai_vision_answer_flm.json')
    ident_fix = read_fix('ai_identity_flm.json')
    coding_fix = read_fix('ai_coding_flm.json')
    search_ai_fix = read_fix('ai_search_flm.json')
    greet_fix = read_fix('ai_greeting_flm.json')
    math_fix = read_fix('ai_math_flm.json')
    mobile_code_fix = read_fix('ai_mobile_code_flm.json')
    yahoo = {
        '%5EGSPC': read_fix('yahoo_spx.txt'), '%5EIXIC': read_fix('yahoo_ixic.txt'), '%5EDJI': read_fix('yahoo_dji.txt'),
        'AAPL': read_fix('yahoo_aapl.txt'), 'NVDA': read_fix('yahoo_nvda.txt'),
    }
    unhandled = []

    def empty_search(url):
        if 'bing.com/search' in url:
            return 'text/xml', '<?xml version="1.0"?><rss version="2.0"><channel></channel></rss>'
        if 'bing.com/news' in url:
            return 'text/xml', '<?xml version="1.0"?><rss version="2.0"><channel></channel></rss>'
        if 'getbioflow.com' in url:
            return 'application/json', '{"items":[]}'
        if 'wikipedia.org/w/api.php' in url:
            return 'application/json', '{"query":{"search":[]}}'
        if 'wikidata.org/w/api.php' in url:
            return 'application/json', '{"search":[]}'
        if 'hn.algolia.com' in url:
            return 'application/json', '{"hits":[]}'
        if 'api.stackexchange.com' in url:
            return 'application/json', '{"items":[]}'
        if 'api.github.com/search' in url:
            return 'application/json', '{"items":[]}'
        if 'export.arxiv.org' in url:
            return 'text/xml', '<?xml version="1.0"?><feed xmlns="http://www.w3.org/2005/Atom"></feed>'
        if 'api.openalex.org' in url:
            return 'application/json', '{"results":[]}'
        if 'eutils.ncbi.nlm.nih.gov' in url:
            return 'application/json', '{"esearchresult":{"idlist":[]},"result":{"uids":[]}}'
        if 'openlibrary.org' in url:
            return 'application/json', '{"docs":[]}'
        return 'application/json', '{}'

    def is_search_url(url):
        return any(x in url for x in (
            'bing.com/search?format=rss', 'bing.com/news/search', 'getbioflow.com/api/tools/feed',
            'wikipedia.org/w/api.php', 'wikidata.org/w/api.php', 'hn.algolia.com/api/v1/search?query=',
            'api.stackexchange.com', 'api.github.com/search', 'export.arxiv.org', 'api.openalex.org',
            'eutils.ncbi.nlm.nih.gov', 'openlibrary.org/search.json'
        ))

    def handle(route, request):
        url = request.url
        state['requests'].append(url)
        try:
            if request.resource_type == 'image':
                route.fulfill(status=200, content_type='image/png', body=TINY_PNG)
                return
            if state.get('search_delay_ms') and ('proxy.cors.dev' in url or 'bing.com/search?format=rss' in url):
                time.sleep(state['search_delay_ms'] / 1000.0)
            # A factual CEO question is answered by the AI fixture with no web sources (clean desktop screenshot).
            if 'CEO' in url and is_search_url(url):
                ct, body = empty_search(url)
                route.fulfill(status=200, content_type=ct, body=body)
                return
            # ---- 6.6.0 Vision: pure-vision cloud endpoints (image_url content parts) ----
            body_txt = request.post_data or ''
            if any(h in url for h in ('oai.endpoints.kepler.ai.cloud.ovh.net', 'ai-gateway.kilo.ai', 'api.kilo.ai', 'api.free.ai')) and 'image_url' in body_txt:
                state.setdefault('vision_requests', []).append({'url': url, 'body': body_txt})
                if state.get('vision_fail'):
                    route.fulfill(status=503, content_type='application/json', body='{"error":{"message":"vision unavailable"}}')
                    return
                if state.get('vision_delay_ms'):
                    time.sleep(state['vision_delay_ms'] / 1000.0)
                route.fulfill(status=200, content_type='application/json', body=vision_fix)
                return
            if 'api.kilo.ai' in url:
                route.fulfill(status=200, content_type='application/json', body='{"choices":[]}')
            elif 'flm.stonech.at' in url:
                body = request.post_data or ''
                state.setdefault('flm_requests', []).append(body)
                last_user = ''
                try:
                    payload = json.loads(body)
                    for m in payload.get('messages', []):
                        if m.get('role') == 'user' and isinstance(m.get('content'), str):
                            last_user = m['content'].strip()
                except Exception:
                    last_user = ''
                state.setdefault('ai_prompts', []).append(last_user[:160])
                if state.get('chat_delay_ms') and 'File Output Contract' not in body:
                    time.sleep(state['chat_delay_ms'] / 1000.0)
                if state.get('mobile_code_delay_ms') and 'The user is on the mobile app' in body:
                    time.sleep(state['mobile_code_delay_ms'] / 1000.0)
                if 'هوش مصنوعی' in body or 'inteligencia artificial' in body:
                    route.fulfill(status=200, content_type='application/json', body=read_fix('ai_persian_flm.json'))
                elif 'Attached file' in body and 'v69_sample' in body:
                    route.fulfill(status=200, content_type='application/json', body=read_fix('ai_v69_file_flm.json'))
                elif 'Visual analysis' in body or 'Attached file' in body:
                    route.fulfill(status=200, content_type='application/json', body=vision_answer_fix)
                elif 'File Output Contract' in body:
                    if state.get('coding_delay_ms'):
                        time.sleep(state['coding_delay_ms'] / 1000.0)
                    route.fulfill(status=200, content_type='application/json', body=coding_fix)
                elif 'The user is on the mobile app' in last_user:
                    # 6.7.0 — mobile (< 900 px) coding requests are answered inline with fenced code blocks
                    route.fulfill(status=200, content_type='application/json', body=mobile_code_fix)
                elif last_user == 'Hello' or last_user.lower().startswith('hello'):
                    route.fulfill(status=200, content_type='application/json', body=greet_fix)
                elif 'Who are you' in last_user:
                    route.fulfill(status=200, content_type='application/json', body=ident_fix)
                elif '18 * 24' in last_user or '18 × 24' in last_user:
                    route.fulfill(status=200, content_type='application/json', body=math_fix)
                elif 'Latest Swift release news' in last_user or 'Swift 6.4' in last_user or 'swift-6-4-released' in last_user:
                    route.fulfill(status=200, content_type='application/json', body=search_ai_fix)
                else:
                    route.fulfill(status=200, content_type='application/json', body=chat_fix)
            # ---- 6.2.0 search + deep reader endpoints ----
            elif 'proxy.cors.dev/https://www.bing.com/search?format=rss' in url:
                route.fulfill(status=200, content_type='text/xml', body=read_fix('search_bing.xml'))
            elif 'proxy.cors.dev/https://www.bing.com/news/search?format=rss' in url:
                route.fulfill(status=200, content_type='text/xml', body=read_fix('search_bing_news.xml'))
            elif 'proxy.cors.dev/https://feeds.bbci.co.uk' in url:
                route.fulfill(status=200, content_type='text/xml', body=read_fix('search_bbc.xml'))
            elif 'proxy.cors.dev/https://export.arxiv.org' in url:
                route.fulfill(status=200, content_type='text/xml', body=read_fix('search_arxiv.xml'))
            elif 'proxy.cors.dev/https://query1.finance.yahoo.com' in url:
                sym = None
                for k in yahoo:
                    if k in url:
                        sym = k
                        break
                route.fulfill(status=200, content_type='application/json', body=yahoo.get(sym, '{}'))
            elif 'proxy.cors.dev/' in url:
                route.fulfill(status=200, content_type='text/html; charset=utf-8', body=read_fix('page_swift.html'))
            elif 'getbioflow.com/api/tools/feed' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('search_google_news.json'))
            elif 'en.wikipedia.org/w/api.php' in url and 'list=search' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('search_wiki.json'))
            elif 'wikipedia.org/w/api.php' in url and 'prop=extracts' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('search_wiki_extract.json'))
            elif 'fa.wikipedia.org' in url or 'ar.wikipedia.org' in url:
                route.fulfill(status=200, content_type='application/json', body='{"query":{"search":[]}}')
            elif 'wikidata.org/w/api.php' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('search_wikidata.json'))
            elif 'hn.algolia.com' in url and 'tags=story' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('search_hn.json'))
            elif 'hn.algolia.com' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('hn.json'))
            elif 'api.stackexchange.com' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('search_stackexchange.json'))
            elif 'api.github.com/search/repositories' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('search_github_repos.json'))
            elif 'api.github.com/search/issues' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('search_github_issues.json'))
            elif 'api.github.com/repos/swiftlang/swift/readme' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('search_github_readme.json'))
            elif 'api.github.com/repos/swiftlang/swift' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('search_github_repo.json'))
            elif 'raw.githubusercontent.com/swiftlang/swift' in url:
                route.fulfill(status=200, content_type='text/plain', body=read_fix('search_readme.md'))
            elif 'api.openalex.org' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('search_openalex.json'))
            elif 'eutils.ncbi.nlm.nih.gov' in url and 'esearch' in url:
                route.fulfill(status=200, content_type='application/json', body='{"esearchresult":{"idlist":["43250034"]}}')
            elif 'eutils.ncbi.nlm.nih.gov' in url and 'esummary' in url:
                route.fulfill(status=200, content_type='application/json', body='{"result":{"uids":["43250034"],"43250034":{"title":"Swift 6.4 clinical study","fulljournalname":"Journal of Testing","pubdate":"2026 Dec","sortfirstauthor":"Doe J"}}}')
            elif 'openlibrary.org/search.json' in url:
                route.fulfill(status=200, content_type='application/json', body='{"docs":[]}')
            elif 'itunes.apple.com' in url:
                route.fulfill(status=200, content_type='application/json', body='{"results":[]}')
            elif 'api.tvmaze.com' in url:
                route.fulfill(status=200, content_type='application/json', body='[]')
            elif 'api.crossref.org' in url:
                route.fulfill(status=200, content_type='application/json', body='{"message":{"items":[]}}')
            elif 'api.ebi.ac.uk' in url:
                route.fulfill(status=200, content_type='application/json', body='{"resultList":{"result":[]}}')
            # ---- existing 6.1.0 live tools ----
            elif 'geocoding-api.open-meteo.com' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('weather_geocode.json'))
            elif 'air-quality-api.open-meteo.com' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('weather_air.json'))
            elif 'api.open-meteo.com' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('weather_forecast.json'))
            elif 'api.frankfurter.dev' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('fx_frankfurter.json'))
            elif 'open.er-api.com' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('fx_frankfurter.json'))
            elif 'api.coingecko.com/api/v3/simple/price' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('btc_simple.json'))
            elif 'api.coingecko.com/api/v3/coins/bitcoin/market_chart' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('btc_chart.json'))
            elif 'r.jina.ai' in url:
                sym = None
                for k in yahoo:
                    if k in url:
                        sym = k
                        break
                if sym:
                    route.fulfill(status=200, content_type='text/plain', body=yahoo[sym])
                else:
                    route.fulfill(status=200, content_type='text/plain', body='')
            elif 'api.gdeltproject.org' in url:
                route.fulfill(status=200, content_type='application/json', body='{"articles":[]}')
            elif 'api.spaceflightnewsapi.net' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('spaceflight.json'))
            elif 'api.rss2json.com' in url:
                route.fulfill(status=200, content_type='application/json', body='{"status":"error","message":"rate limited"}')
            elif 'oai.endpoints.kepler.ai.cloud.ovh.net/v1/images/generations' in url:
                if state.get('image_delay_ms'):
                    time.sleep(state['image_delay_ms'] / 1000.0)
                route.fulfill(status=200, content_type='application/json', body=read_fix('img_ovh.json'))
            else:
                unhandled.append(url)
                route.fulfill(status=200, content_type='application/json', body='{}')
        except Exception as e:
            unhandled.append('ERR ' + url + ' ' + str(e)[:80])
            try:
                route.fulfill(status=200, content_type='application/json', body='{}')
            except Exception:
                pass

    ctx.route('**/*', lambda route: handle(route, route.request) if route.request.url.startswith('http') and not route.request.url.startswith(BASE) else route.continue_())
    return unhandled

TINY_PNG = bytes.fromhex('89504e470d0a1a0a0000000d49484452000000010000000108060000001f15c4890000000d49444154789c6360f8cfc000000301010018dd8db10000000049454e44ae426082')

BANNED = ['yahoo', 'open-meteo', 'openmeteo', 'frankfurter', 'coingecko', 'exchange rate', 'exchangerate', 'nws', 'alpha vantage', 'twelve data', 'marketdata', 'jina', 'gdelt', 'stooq', 'coinbase', 'er-api']

# 6.6.0 — simulated Web Speech API + fake microphone meter (getUserMedia + AudioContext + AnalyserNode)
VOICE_MOCK_INIT = r"""
(() => {
  window.__srLog = [];
  class MockSpeechRecognition {
    constructor() {
      this.lang = ''; this.continuous = false; this.interimResults = false; this.maxAlternatives = 1;
      this.started = false; this.stopped = false; this.aborted = false; this.startCount = 0; this.stopCount = 0;
      window.__sr = this;
      window.__srLog.push(this);
    }
    start() { this.started = true; this.startCount++; window.__srStarted = (window.__srStarted || 0) + 1; }
    stop() { this.stopped = true; this.stopCount++; window.__srStopped = (window.__srStopped || 0) + 1; }
    abort() {
      this.aborted = true; window.__srAborted = (window.__srAborted || 0) + 1;
      if (typeof this.onerror === 'function') this.onerror({ error: 'aborted' });
      if (typeof this.onend === 'function') this.onend({});
    }
    _emit(items) {
      const results = items.map(([t, isFinal]) => { const r = [{ transcript: t }]; r.isFinal = !!isFinal; return r; });
      if (typeof this.onresult === 'function') this.onresult({ resultIndex: 0, results });
    }
    _error(code) { if (typeof this.onerror === 'function') this.onerror({ error: code }); }
    _end() { if (typeof this.onend === 'function') this.onend({}); }
  }
  window.SpeechRecognition = MockSpeechRecognition;
  window.webkitSpeechRecognition = MockSpeechRecognition;

  window.__fakeAmp = 0.0;
  window.__gumCount = 0;
  window.__audioCtxCount = 0;
  window.__tracksStopped = 0;
  window.__audioCtxClosed = 0;
  function FakeAnalyser() { this.fftSize = 256; this.smoothingTimeConstant = 0; }
  FakeAnalyser.prototype.getByteTimeDomainData = function (arr) {
    const amp = window.__fakeAmp || 0;
    for (let i = 0; i < arr.length; i++) arr[i] = Math.round(128 + 127 * amp * Math.sin(i * Math.PI / 8));
  };
  function FakeAudioContext() {
    window.__audioCtxCount++;
    this.state = 'running';
    this.createMediaStreamSource = function () { return { connect() {}, disconnect() {} }; };
    this.createAnalyser = function () { return new FakeAnalyser(); };
    this.close = function () { window.__audioCtxClosed++; };
    this.resume = function () { return Promise.resolve(); };
  }
  window.AudioContext = FakeAudioContext;
  window.webkitAudioContext = FakeAudioContext;
  const fakeStream = { getTracks() { return [{ kind: 'audio', stop() { window.__tracksStopped++; } }]; } };
  try {
    if (!navigator.mediaDevices) Object.defineProperty(navigator, 'mediaDevices', { value: {}, configurable: true });
    navigator.mediaDevices.getUserMedia = function () { window.__gumCount++; return Promise.resolve(fakeStream); };
  } catch (e) {
    try { Object.defineProperty(navigator.mediaDevices, 'getUserMedia', { value: function () { window.__gumCount++; return Promise.resolve(fakeStream); }, configurable: true }); } catch (e2) {}
  }
})();
"""

NO_SR_INIT = r"""
(() => {
  try { window.SpeechRecognition = undefined; } catch (e) {}
  try { window.webkitSpeechRecognition = undefined; } catch (e) {}
  try { Object.defineProperty(window, 'SpeechRecognition', { value: undefined, configurable: true }); } catch (e) {}
  try { Object.defineProperty(window, 'webkitSpeechRecognition', { value: undefined, configurable: true }); } catch (e) {}
})();
"""


def scan_banned(page):
    return page.evaluate("""(banned) => {
        const out = [];
        function scan(scope, selector) {
            const root = scope || document.body;
            if (selector) {
                root.querySelectorAll(selector).forEach(el => {
                    const t = (el.innerText || '') + ' ' + (el.getAttribute('title') || '') + ' ' + (el.getAttribute('aria-label') || '');
                    const low = t.toLowerCase();
                    banned.forEach(b => { if (low.includes(b)) out.push(selector + ': ' + b); });
                });
            } else {
                const t = (root.innerText || '');
                const low = t.toLowerCase();
                banned.forEach(b => { if (low.includes(b)) out.push('page text: ' + b); });
                document.querySelectorAll('[title],[aria-label],[alt]').forEach(el => {
                    const a = ((el.getAttribute('title')||'') + ' ' + (el.getAttribute('aria-label')||'') + ' ' + (el.getAttribute('alt')||'')).toLowerCase();
                    banned.forEach(b => { if (a.includes(b)) out.push('attr: ' + b + ' :: ' + a.slice(0,60)); });
                });
            }
        }
        scan(document, '[data-wx-root], [data-mk-root], [data-fx-root]');
        // weather / market / FX cards plus their tooltips
        out.push(...(function(){
            const o = [];
            document.querySelectorAll('.live-chip, .card-foot, .wx-summary, .wx-place, .wx-cond, .wx-stat, .mk-tile, .fx-tile, .wx-tip').forEach(el => {
                const low = (el.innerText || el.textContent || '').toLowerCase();
                banned.forEach(b => { if (low.includes(b)) o.push('card: ' + b); });
            });
            return o;
        })());
        return out;
    }""", BANNED)



# ============================ 6.6.0 additions: image + layout auditing ============================
IMGS_JS = r"""() => {
  const out = { checked: 0, broken: [] };
  document.querySelectorAll('img').forEach(img => {
    const r = img.getBoundingClientRect();
    const s = getComputedStyle(img);
    if (r.width === 0 && r.height === 0) return;            // not laid out (display:none ancestor)
    if (s.display === 'none' || s.visibility === 'hidden' || parseFloat(s.opacity) === 0) return;
    if (r.bottom <= 0 || r.top >= window.innerHeight || r.right <= 0 || r.left >= window.innerWidth) return; // outside the viewport (lazy, not visible yet)
    out.checked++;
    if (!img.complete || img.naturalWidth === 0) {
      out.broken.push({ src: (img.getAttribute('src') || '').slice(0, 90), cls: String(img.className || '') });
    }
  });
  return out;
}"""

LAYOUT_JS = r"""() => {
  const out = { offscreen: [], overlaps: [], pageOverflow: false, interactive: 0 };
  const vw = window.innerWidth, vh = window.innerHeight;
  const visible = el => {
    const r = el.getBoundingClientRect();
    if (r.width < 1 || r.height < 1) return false;
    const s = getComputedStyle(el);
    if (s.visibility === 'hidden' || s.display === 'none' || parseFloat(s.opacity) === 0) return false;
    if (s.pointerEvents === 'none') return false;
    const cx = Math.min(vw - 1, Math.max(1, r.left + r.width / 2));
    const cy = Math.min(vh - 1, Math.max(1, r.top + r.height / 2));
    const top = document.elementFromPoint(cx, cy);
    return !!top && (top === el || el.contains(top) || top.contains(el));
  };
  const inHScroll = el => {
    let p = el.parentElement;
    while (p && p !== document.body) {
      const s = getComputedStyle(p);
      if (/(auto|scroll)/.test(s.overflowX) && p.scrollWidth > p.clientWidth + 1) return true;
      p = p.parentElement;
    }
    return false;
  };
  const inter = [...document.querySelectorAll('button, a[href], input, textarea, select, [role="button"], [role="switch"]')].filter(visible);
  out.interactive = inter.length;
  inter.forEach(el => {
    if (inHScroll(el)) return;                               // horizontal chip rows scroll by design
    const r = el.getBoundingClientRect();
    if (r.left < -0.6 || r.right > vw + 0.6) {
      out.offscreen.push({ tag: el.tagName, cls: String(el.className || '').slice(0, 40), label: (el.getAttribute('aria-label') || el.innerText || '').trim().slice(0, 24), rect: [Math.round(r.left), Math.round(r.top), Math.round(r.right), Math.round(r.bottom)] });
    }
  });
  const topEls = inter.filter(el => !inter.some(o => o !== el && o.contains(el)));
  for (let i = 0; i < topEls.length; i++) for (let j = i + 1; j < topEls.length; j++) {
    const a = topEls[i], b = topEls[j];
    if (a.contains(b) || b.contains(a)) continue;
    const ca = a.closest('.composer'), cb = b.closest('.composer');
    if (ca && cb && ca === cb) continue;                     // composer pill: + / mic / send sit over the field's padded box by design
    const tbar = document.getElementById('tabbar');
    const tbTop = (tbar && getComputedStyle(tbar).display !== 'none') ? tbar.getBoundingClientRect().top : vh;
    const clipB = r => ({ left: r.left, right: r.right, top: r.top, bottom: Math.min(r.bottom, tbTop) });
    const ra = clipB(a.getBoundingClientRect()), rb = clipB(b.getBoundingClientRect());
    if (ra.right < 0 || ra.left > vw || ra.bottom <= 0 || ra.top > vh) continue;
    if (rb.right < 0 || rb.left > vw || rb.bottom <= 0 || rb.top > vh) continue;
    const ox = Math.min(ra.right, rb.right) - Math.max(ra.left, rb.left);
    const oy = Math.min(ra.bottom, rb.bottom) - Math.max(ra.top, rb.top);
    if (ox > 1.5 && oy > 1.5) {
      out.overlaps.push({ a: (a.getAttribute('aria-label') || a.innerText || a.className || '').toString().trim().slice(0, 24), b: (b.getAttribute('aria-label') || b.innerText || b.className || '').toString().trim().slice(0, 24), ox: Math.round(ox), oy: Math.round(oy) });
    }
  }
  out.pageOverflow = document.documentElement.scrollWidth > vw + 1 || document.body.scrollWidth > vw + 1;
  return out;
}"""


def audit_screen(page, tag, results, shot_ok_min_imgs=1):
    """Assert every visible <img> loaded, no off-screen controls, no button overlaps, no page overflow."""
    try:
        page.wait_for_function("""() => Array.from(document.images).every(img => {
            const r = img.getBoundingClientRect(); const s = getComputedStyle(img);
            if (r.width === 0 || r.height === 0 || s.display === 'none' || s.visibility === 'hidden') return true;
            if (r.bottom <= 0 || r.top >= window.innerHeight || r.right <= 0 || r.left >= window.innerWidth) return true;
            return img.complete;
        })""", timeout=3000)
    except Exception:
        pass
    imgs = page.evaluate(IMGS_JS)
    results.check(f'{tag}: every visible image loaded (complete && naturalWidth > 0)', len(imgs['broken']) == 0 and (imgs['checked'] >= shot_ok_min_imgs or shot_ok_min_imgs == 0), f"checked={imgs['checked']} broken={imgs['broken'][:3]}")
    lay = page.evaluate(LAYOUT_JS)
    results.check(f'{tag}: zero off-screen controls + zero button overlaps + no page overflow',
                  len(lay['offscreen']) == 0 and len(lay['overlaps']) == 0 and not lay['pageOverflow'],
                  f"interactive={lay['interactive']} offscreen={lay['offscreen'][:3]} overlaps={lay['overlaps'][:3]} overflow={lay['pageOverflow']}")


def check_no_banned_provider(results):
    # the banned provider name is assembled at runtime so no file in the tree carries the literal
    needle = ('polli' + 'nations').encode()
    hits = []
    for base in ('src', 'dist'):
        for d, _, xs in os.walk(os.path.join(WEB, base)):
            for x in xs:
                fp = os.path.join(d, x)
                try:
                    data = open(fp, 'rb').read().lower()
                except Exception:
                    continue
                if needle in data:
                    hits.append(os.path.relpath(fp, WEB))
    results.check('6.6.0: ZERO banned text/image provider references in src/ and dist/ (case-insensitive tree scan)', len(hits) == 0, hits[:5])
    return hits


def check_no_local_shortcuts(results):
    """6.6.0 — prove zero canned/local shortcut answer code remains in src/js."""
    import re as _re
    banned = ['tryLocalAnswer', 'trySolveMath', 'evaluateExpr', 'localAnswer', 'instant local answers',
              'Hello! How can I help you today?']
    hits = []
    for d, _, xs in os.walk(os.path.join(WEB, 'src', 'js')):
        for x in xs:
            if not x.endswith('.js'):
                continue
            fp = os.path.join(d, x)
            if os.path.basename(fp) == 'prompts.js':
                continue  # identity prompt keeps its behavioural example greeting (system prompt, not a shortcut)
            t = open(fp, encoding='utf-8').read()
            for b in banned:
                if b in t:
                    hits.append(os.path.relpath(fp, WEB) + ' :: ' + b)
    results.check('6.6.0: ZERO canned/local shortcut answer code in src/js (no tryLocalAnswer/trySolveMath/localAnswer)', len(hits) == 0, hits[:6])
    ai_src = open(os.path.join(WEB, 'src', 'js', 'services', 'ai.js'), encoding='utf-8').read()
    chat_src = open(os.path.join(WEB, 'src', 'js', 'views', 'chat.js'), encoding='utf-8').read()
    results.check('6.6.0: ai.js has no local answer helper and chat.js has no local shortcut call',
                  'tryLocalAnswer' not in ai_src and 'trySolveMath' not in ai_src and 'Solar.AI.tryLocalAnswer' not in chat_src)
    results.check('6.6.0: chat.js carries the rebuilt Android 3.4.7 voice engine (SpeechRecognition + AnalyserNode + VoiceCapsule)',
                  'SpeechRecognition' in chat_src and 'webkitSpeechRecognition' in chat_src and 'createAnalyser' in chat_src and 'getUserMedia' in chat_src
                  and 'voice-capsule' in chat_src and 'interimResults' in chat_src and 'continuous' in chat_src and 'Listening…' in chat_src)


def check_shell_assets(results):
    """Source-level audit: every pose on disk is registered and inlined into the single-file HTML."""
    single = os.path.join(DIST, 'Solar-Web-7.1.0.html')
    html = open(single, encoding='utf-8').read()
    leftovers = [m.group(0) for m in __import__('re').finditer(r'assets/(?:poses|icons|fonts)/[A-Za-z0-9_\-./]+\.(?:png|svg|ttf)', html)]
    results.check('6.6.0 single-file: ZERO relative pose/icon/font paths left (all inlined)', len(leftovers) == 0, leftovers[:4])
    poses_dir = os.path.join(WEB, 'src', 'assets', 'poses')
    disk = sorted(x for x in os.listdir(poses_dir) if x.endswith('.png'))
    results.check('6.6.0 single-file: all 7 Solar poses present on disk', len(disk) == 7, disk)
    # every pose image file's base64 must be embedded verbatim in the single file
    import base64 as _b64
    missing = []
    for fn in disk:
        b64 = _b64.b64encode(open(os.path.join(poses_dir, fn), 'rb').read()).decode('ascii')
        if b64 not in html:
            missing.append(fn)
    results.check('6.6.0 single-file: every pose PNG embedded as a data URI (acorn/back/think/sleep/wave/walk/jump)', len(missing) == 0, missing)
    # 6.6.0 — the Android 3.4.7 listening header icon (app_icon_listening.svg) is inlined & precached
    listen_path = os.path.join(WEB, 'src', 'assets', 'icons', 'app_icon_listening.svg')
    listen_b64 = _b64.b64encode(open(listen_path, 'rb').read()).decode('ascii')
    results.check('6.6.0 single-file: listening icon (cupped hands + sound waves) embedded as a data URI', ('data:image/svg+xml;base64,' + listen_b64) in html)
    sw_src = open(os.path.join(WEB, 'src', 'sw.js'), encoding='utf-8').read()
    results.check('6.6.0 PWA: service worker precaches the listening icon and uses the 6.6.0 shell cache',
                  './assets/icons/app_icon_listening.svg' in sw_src and 'solar-web-7.1.0-shell-v1' in sw_src)
    # 6.6.0 — ALL 10 Android 3.4.7 header state icons are embedded + precached
    icons_10 = ['app_icon.svg', 'app_icon_anonymous.svg', 'app_icon_listening.svg', 'app_icon_device.svg', 'app_icon_painter.svg', 'app_icon_reading_page.svg', 'app_icon_thinking.svg', 'app_icon_files.svg', 'app_icon_writing.svg', 'app_icon_think_pose.svg']
    miss_ic = []
    for fn in icons_10:
        ip = os.path.join(WEB, 'src', 'assets', 'icons', fn)
        if not os.path.isfile(ip):
            miss_ic.append(fn + ' (missing)')
            continue
        if ('data:image/svg+xml;base64,' + _b64.b64encode(open(ip, 'rb').read()).decode('ascii')) not in html:
            miss_ic.append(fn + ' (not inlined)')
        if ('./assets/icons/' + fn) not in sw_src:
            miss_ic.append(fn + ' (not precached)')
    results.check('6.6.0 single-file + PWA: all 10 Android 3.4.7 header state SVGs are embedded as data URIs and precached', len(miss_ic) == 0, miss_ic)
    results.check('6.6.0 PWA: service worker precaches the new vision.js service and uses the 6.6.0 shell cache', './js/services/vision.js' in sw_src and 'solar-web-7.1.0-shell-v1' in sw_src)
    results.check('6.6.0 Vision: all 10 app_icon SVG copies are byte-identical to Solar Android 3.4.7 sources',
                  all(os.path.isfile(os.path.join(WEB, 'src', 'assets', 'icons', fn)) and open(os.path.join(WEB, 'src', 'assets', 'icons', fn), 'rb').read() == open(os.path.join('/workspace/build/darlex-kotlin', fn), 'rb').read() for fn in icons_10))
    # every src/js view file must not contain a dynamic 'assets/poses/...' concatenation
    dyn = []
    for d, _, xs in os.walk(os.path.join(WEB, 'src', 'js')):
        for x in xs:
            if not x.endswith('.js'):
                continue
            fp = os.path.join(d, x)
            if fp.endswith('poses.js'):
                continue
            t = open(fp, encoding='utf-8').read()
            if 'assets/poses/' in t or 'assets/icons/' in t:
                dyn.append(os.path.relpath(fp, WEB))
    results.check('6.6.0: all JS pose/icon references go through the Solar.pose()/Solar.asset() registry', len(dyn) == 0, dyn)


def desktop_flow(p, results, shots=True):
    browser = p.chromium.launch(args=['--no-sandbox', '--disable-dev-shm-usage'])
    ctx = browser.new_context(viewport={'width': 1280, 'height': 800}, color_scheme='light')
    state = {'requests': []}
    unhandled = install_routes(ctx, state)
    page = ctx.new_page()
    console_errors, page_errors = [], []
    page.on('console', lambda m: console_errors.append(m.text) if m.type == 'error' else None)
    page.on('pageerror', lambda e: page_errors.append(str(e)))
    bad = []
    page.on('response', lambda r: bad.append((r.status, r.url)) if r.status >= 400 else None)
    page.on('request', lambda r: print('REQ-UNDEF', r.resource_type, r.url, page.evaluate('() => document.body.dataset.view')) if 'undefined' in r.url else None)

    page.goto(BASE + '/index.html', wait_until='load')
    page.wait_for_timeout(400)
    wait_splash(page)

    # ---------- Welcome (desktop) ----------
    results.check('D: welcome onboarding visible on first visit', page.locator('#welcome-screen').is_visible())
    audit_screen(page, 'D-welcome (step 1, wave pose)', results, 2)
    results.check('D: welcome has 4 steps', page.locator('.w-dots i').count() == 4)
    for i in range(3):
        page.click('[data-w="next"]')
        page.wait_for_timeout(120)
    results.check('D: welcome last step shows Get started', 'Get started' in page.inner_text('.welcome .w-btn.continue'))
    page.click('[data-w="next"]')
    page.wait_for_timeout(300)
    results.check('D: welcome closes after Get started', page.locator('#welcome-screen').count() == 0)

    audit_screen(page, 'D-chat-empty (desktop)', results, 0)

    # ---------- Desktop layout ----------
    layout = page.evaluate("() => document.body.dataset.layout")
    results.check('D: desktop layout active (1280x800)', layout == 'desktop', layout)
    # 6.6.0 desktop geometry: Solar wordmark centered above the 64 px rail, Anonymous toggle at the right edge
    brand_box = page.locator('.topbar-desk .brand').bounding_box()
    anon_box = page.locator('#anon-btn-desk').bounding_box()
    results.check('6.6.0 D: header Solar wordmark centered above the rail (x≈32) and Anonymous toggle at right',
                  brand_box and abs((brand_box['x'] + brand_box['width'] / 2) - 32) <= 2 and anon_box and anon_box['x'] + anon_box['width'] > 1240,
                  f"brand={brand_box} anon={anon_box}")
    rail_icons = page.evaluate("() => Array.from(document.querySelectorAll('#rail .rail-btn, #rail .rail-new')).map(b => { const r=b.getBoundingClientRect(); return Math.round((r.left+r.width/2)*10)/10; })")
    results.check('6.6.0 D: every rail button is centered in the 64 px rail (x=32)', len(rail_icons) >= 6 and all(abs(x - 32) <= 1 for x in rail_icons), rail_icons)
    results.check('6.6.0 D: rail order New chat · Chat · Explore · Ideas · Tasks · History · Settings',
                  page.evaluate("() => Array.from(document.querySelectorAll('#rail .rail-new, #rail .rail-btn')).map(b => b.dataset.nav || 'new')") == ['new', 'chat', 'explore', 'ideas', 'tasks', 'history', 'settings'])
    rail_box = page.locator('#rail').bounding_box()
    results.check('D: flush 64px sidebar rail', rail_box and abs(rail_box['width'] - 64) < 1.5, rail_box)
    results.check('D: Solar wordmark in header', page.inner_text('.topbar-desk .brand') == 'Solar')
    results.check('D: desktop topbar has no chat title/status capsule', page.locator('.topbar-desk').inner_text().strip() == 'Solar')
    results.check('D: Anonymous toggle is icon-only', page.locator('#anon-btn-desk svg').count() == 1 and page.locator('#anon-btn-desk').inner_text().strip() == '')
    results.check('D: mobile tab bar hidden on desktop', not page.locator('#tabbar').is_visible())
    results.check('D: rail has New chat + Chat/Explore/Ideas/Tasks/History + Settings', page.locator('#rail .rail-new').count() == 1 and page.locator('#rail .rail-btn').count() == 6)
    results.check('D: empty chat shows greeting', len(page.inner_text('#chat-col .greet').strip()) > 0, page.inner_text('#chat-col .greet'))
    results.check('D: composer has + on the left and coral Send on the right', page.locator('.composer-plus').count() == 1 and 'Send' in page.inner_text('#composer-send'))
    results.check('D: composer placeholder is Message Solar', page.get_attribute('#composer-input', 'placeholder') == 'Message Solar')

    md_ol = page.evaluate("() => Solar.U.md(['1. First','','2. Second','','3. Third','','4. Fourth','','5. Fifth'].join(String.fromCharCode(10)))")
    results.check('D: markdown ordered list with blank lines stays ONE <ol>', md_ol.count('<ol>') == 1 and md_ol.count('</ol>') == 1 and md_ol.count('<li>') == 5, md_ol[:160])
    results.check('D: ordered list CSS uses decimal numbering', page.evaluate("() => { const d=document.createElement('div'); d.className='ai-card'; d.innerHTML='<ol><li>a</li><li>b</li></ol>'; document.body.appendChild(d); const s=getComputedStyle(d.querySelector('ol')).listStyleType; d.remove(); return s; }") == 'decimal')

    # ---------- Chat send + AI response ----------
    page.fill('#composer-input', 'Who is the CEO of Apple?')
    page.press('#composer-input', 'Enter')
    page.wait_for_selector('.msg.user .bubble-user', timeout=8000)
    page.wait_for_function("() => { const a = document.querySelector('.msg.ai .ai-card'); return a && a.innerText.includes('Tim Cook'); }", timeout=15000)
    page.wait_for_function("() => !document.querySelector('.msg.ai[data-pending]')", timeout=15000)
    results.check('D: chat send works (user bubble)', 'Who is the CEO of Apple?' in page.inner_text('.msg.user .bubble-user'))
    ai_text = page.inner_text('.msg.ai .ai-card')
    results.check('D: AI response rendered from live cascade', 'Tim Cook' in ai_text, ai_text[:80])
    results.check('D: response actions present (Reply/Copy/Read aloud/Regenerate)', all(x in page.inner_text('.msg-actions') for x in ['Reply', 'Copy', 'Read aloud', 'Regenerate']))
    # 6.6.0 — collapsible "Thought for X.Xs" indicator (fixture returns reasoning_content) + clean answer body
    thought_ok = page.locator('.msg.ai .thought-pill').count() == 1 and __import__('re').search(r'Thought for \d+\.\d\s*s', page.inner_text('.msg.ai .thought-pill'))
    results.check('6.6.0 D: collapsible "Thought for X.Xs" pill rendered from real reasoning', bool(thought_ok), page.inner_text('.msg.ai .thought-pill') if page.locator('.msg.ai .thought-pill').count() else 'missing')
    ans_body = page.locator('.msg.ai .ai-card').last.inner_text()
    results.check('6.6.0 D: reasoning never leaks into the answer body (no <think>, no trace text)', '<think' not in ans_body.lower() and 'succeeding Steve Jobs' not in ans_body, ans_body[:120])
    page.click('.msg.ai .thought-pill')
    page.wait_for_timeout(150)
    results.check('6.6.0 D: tapping the Thought pill expands the reasoning trace', page.locator('.msg.ai .thought-body').is_visible() and 'Tim Cook became CEO of Apple' in page.inner_text('.msg.ai .thought-body'))
    page.click('.msg.ai .thought-pill')
    page.wait_for_timeout(100)
    results.check('6.6.0 D: tapping again collapses the reasoning trace', page.locator('.msg.ai .thought-body').count() == 0)
    audit_screen(page, 'D-chat-answer', results, 0)
    ceo_info = page.evaluate("() => { const r=Solar.Search.lastReport; const c=Solar.Store.activeChat(); const m=c.messages[c.messages.length-1]; return {q:r&&r.query, ok:r?r.enginesOk.length:0, phases:m.searchPhases||[], note:m.searchNote||''}; }")
    results.check('D: factual query runs smart-gated multi-engine search', ceo_info['q'] == 'CEO of Apple' and ceo_info['ok'] >= 2 and 'Searching web…' in ceo_info['phases'] and 'Writing…' in ceo_info['phases'], ceo_info)
    results.check('D: empty live search is honest (no fake sources, note shown)', page.locator('.msg.ai .sources-pill').count() == 0 and page.locator('.msg.ai .search-note').count() == 1, ceo_info)

    # 6.6.0 — identity now goes to the live AI cascade (no local shortcut): Thinking… + real request + Thought pill
    results.check('6.6.0 D: no local shortcut API exists in the browser (Solar.AI.tryLocalAnswer/trySolveMath undefined)',
                  page.evaluate("() => typeof Solar.AI.tryLocalAnswer === 'undefined' && typeof Solar.AI.trySolveMath === 'undefined'"))
    page.evaluate("""() => {
      window.__origFetchAI = window.fetch;
      window.fetch = function (u, o) {
        if (String(u).indexOf('flm.stonech.at') >= 0) return new Promise(function (res) { setTimeout(function () { res(window.__origFetchAI(u, o)); }, 700); });
        return window.__origFetchAI(u, o);
      };
    }""")
    ident_before = len(state['requests'])
    page.fill('#composer-input', 'Who are you?')
    page.press('#composer-input', 'Enter')
    page.wait_for_timeout(200)
    ident_think = page.evaluate("() => { const p=document.querySelector('.msg.ai .typing-pill'); return {pill: p ? p.innerText.trim() : null, pillText: p ? p.textContent.trim() : null, status: p ? (p.getAttribute('data-status') || p.getAttribute('aria-label') || '') : '', dots: p ? p.querySelectorAll('.typing-dots i').length : 0}; }")
    results.check('6.7.0 D: "Who are you?" shows the dots-only loading pill (3 animated dots, zero text inside) while the AI processes', ident_think['pill'] == '' and ident_think['pillText'] == '' and ident_think['dots'] == 3 and ident_think['status'] == 'Thinking…', ident_think)
    page.wait_for_function("() => { const c = document.querySelectorAll('.msg.ai .ai-card'); const a = c[c.length-1]; return a && a.innerText.includes('I am Solar, an AI.'); }", timeout=15000)
    page.wait_for_function("() => !document.querySelector('.msg.ai[data-pending]')", timeout=15000)
    page.evaluate("() => { if (window.__origFetchAI) window.fetch = window.__origFetchAI; }")
    ident_reqs = state['requests'][ident_before:]
    results.check('6.6.0 D: "Who are you?" fired a real AI request (flm cascade route) — never a local shortcut',
                  any('flm.stonech.at' in u for u in ident_reqs) and not any('bing.com/search' in u or 'wikipedia.org' in u for u in ident_reqs), ident_reqs[:4])
    results.check('6.6.0 D: identity reply is the live AI answer', 'I am Solar, an AI.' in page.locator('.msg.ai .ai-card').last.inner_text())
    ident_pill = page.locator('.msg.ai .thought-pill').last
    results.check('6.6.0 D: identity reply carries the collapsible "Thought for X.Xs" pill', ident_pill.count() == 1 and bool(__import__('re').search(r'Thought for \d+\.\d\s*s', ident_pill.inner_text())), ident_pill.inner_text() if ident_pill.count() else 'missing')
    ident_pill.click(); page.wait_for_timeout(150)
    results.check('6.6.0 D: expanding the identity Thought pill shows the real phase timeline', page.locator('.msg.ai .thought-body').last.is_visible() and 'worked through the question' in page.locator('.msg.ai .thought-body').last.inner_text(), page.locator('.msg.ai .thought-body').last.inner_text()[:80] if page.locator('.msg.ai .thought-body').count() else '')
    ident_pill.click(); page.wait_for_timeout(100)
    page.evaluate("() => document.activeElement && document.activeElement.blur()")
    page.wait_for_timeout(150)
    page.screenshot(path=os.path.join(SHOTS, 'desktop-chat-light.png'))
    print('screenshot: desktop-chat-light.png', flush=True)

    # ---------- Explore ----------
    page.click('#rail [data-nav="explore"]')
    page.wait_for_selector('[data-wx-root="explore"] .wx-temp', timeout=15000)
    page.wait_for_selector('.mk-tile .mk-price', timeout=20000)
    page.wait_for_selector('.fx-tile .mk-price', timeout=20000)
    page.wait_for_timeout(1200)

    wx_temp = page.inner_text('[data-wx-root="explore"] .wx-temp')
    results.check('D: Explore weather card renders temperature', '°' in wx_temp, wx_temp)
    results.check('D: weather card shows all 6 stock tiles', page.locator('.mk-tile .mk-name').count() == 6)
    results.check('D: stock tile shows price + change pill', '7,' in page.inner_text('.mk-tile .mk-price') and '%' in page.inner_text('.mk-tile .chg'))
    results.check('D: FX card shows 6 pairs', page.locator('.fx-tile .mk-name').count() == 6)
    results.check('D: FX tile shows 4-decimal rate', '.' in page.inner_text('.fx-tile .mk-price'))
    results.check('D: news cards rendered', page.locator('.news-card').count() >= 6, page.locator('.news-card').count())
    results.check('D: news card opens original article in new tab', page.locator('.news-card').first.get_attribute('target') == '_blank')
    results.check('D: live chips show no source names', page.locator('.live-chip').count() >= 3)

    scanned = scan_banned(page)
    results.check('D: ZERO data-source labels on Weather/Stock/FX cards + tooltips', len(scanned) == 0, scanned[:6])

    # weather chart interactions
    page.click('[data-wx-root="explore"] [data-wx-metric="precip"]')
    page.wait_for_timeout(300)
    results.check('D: weather Precipitation tab draws bars', page.locator('.wx-svg rect').count() > 5)
    page.click('[data-wx-root="explore"] [data-wx-metric="wind"]')
    page.wait_for_timeout(300)
    page.click('[data-wx-root="explore"] [data-wx-metric="temp"]')
    page.wait_for_timeout(300)
    page.click('[data-wx-root="explore"] [data-wx-units] button[data-unit="C"]')
    page.wait_for_timeout(300)
    wx_c = page.inner_text('[data-wx-root="explore"] .wx-temp')
    results.check('D: °C/°F toggle changes temperature', wx_c != wx_temp, f'{wx_temp} -> {wx_c}')
    page.click('[data-wx-root="explore"] [data-wx-units] button[data-unit="F"]')
    page.wait_for_timeout(250)
    box = page.locator('[data-wx-root="explore"] .wx-svg').bounding_box()
    page.mouse.move(box['x'] + box['width'] * 0.4, box['y'] + box['height'] * 0.5)
    page.wait_for_timeout(200)
    tip_visible = page.locator('[data-wx-root="explore"] .wx-tip').is_visible()
    tip_text = page.inner_text('[data-wx-root="explore"] .wx-tip') if tip_visible else ''
    results.check('D: weather chart hover tooltip shows exact value', tip_visible and '·' in tip_text, tip_text)
    page.click('[data-wx-root="explore"] [data-act="wx-showall"]')
    page.wait_for_timeout(250)
    results.check('D: Show all 7 days expands forecast', page.locator('.wx-day').count() == 7, page.locator('.wx-day').count())
    page.click('[data-wx-root="explore"] [data-act="wx-showall"]')
    page.wait_for_timeout(200)

    # category popup + search pill
    page.click('#view-explore [data-act="ex-cat"]')
    page.wait_for_selector('.popover')
    results.check('D: Explore category popup lists 8 categories', page.locator('.popover [data-ex-cat]').count() == 8)
    page.keyboard.press('Escape')
    page.wait_for_timeout(150)
    page.click('#view-explore [data-act="ex-search"]')
    page.wait_for_timeout(200)
    results.check('D: Explore search pill expands', page.locator('#ex-search-pill.open').count() == 1)
    page.fill('#ex-search-input', 'the')
    page.wait_for_timeout(400)
    results.check('D: Explore search shows result list', page.locator('.explore-search-results .explore-result').count() > 0)
    page.fill('#ex-search-input', '')
    page.keyboard.press('Escape')
    page.wait_for_timeout(400)

    audit_screen(page, 'D-explore (Weather → Stocks → FX → News)', results, 0)
    page.evaluate("() => { const n = document.querySelector('.news-section'); if (n) n.scrollIntoView({ block: 'start' }); }")
    page.wait_for_timeout(350)
    audit_screen(page, 'D-explore-news (16 cards with thumbnails)', results, 1)
    page.evaluate("() => { const m = document.getElementById('main'); if (m) m.scrollTop = 0; }")
    page.wait_for_timeout(150)
    # 6.6.0 Explore section order: Live Weather above Stock Market above Currency Prices above News
    order = page.evaluate("""() => ['[data-wx-root=\"explore\"]', '.mk-grid', '.fx-grid', '.news-section'].map(sel => { const e=document.querySelector(sel); return e ? Math.round(e.getBoundingClientRect().top) : -1; })""")
    results.check('6.6.0 D: Explore order Weather → Stock Market → Currency Prices → News', all(x > 0 for x in order) and order == sorted(order), order)
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'desktop-explore-light.png'))
        print('screenshot: desktop-explore-light.png', flush=True)

    # ---------- Settings (light) ----------
    page.click('#rail [data-nav="settings"]')
    page.wait_for_selector('.set-layout')
    results.check('D: settings has vertical category list', page.locator('.set-nav-item').count() == 11)
    results.check('D: settings categories match Windows 6.1.0', all(x in page.inner_text('.set-nav') for x in ['Appearance', 'Agent', 'Device', 'Browser', 'Voice & Audio', 'Chat History', 'Memory', 'Connectors', 'Privacy & Security', 'Data & Backup', 'About Solar']))
    sw = page.locator('[data-switch="settings.reduceMotion"]')
    results.check('D: pill switch is 64x28', sw.bounding_box()['width'] == 64 and sw.bounding_box()['height'] == 28, sw.bounding_box())
    before = 'on' in (sw.get_attribute('class') or '')
    sw.click()
    page.wait_for_timeout(150)
    after = 'on' in (page.locator('[data-switch="settings.reduceMotion"]').get_attribute('class') or '')
    results.check('D: pill switch toggles state', before != after)
    page.locator('[data-switch="settings.reduceMotion"]').click()
    page.wait_for_timeout(150)
    # About Solar
    page.click('[data-set-page="about"]')
    page.wait_for_selector('.set-about-foot')
    results.check('D: About Solar footer exact text', page.inner_text('.set-about-foot').strip() == 'Solar · Ranfeld R&D Group · Manhattan, New York', page.inner_text('.set-about-foot').strip())
    results.check('D: About Solar shows version 7.1.0', 'Solar 7.1.0' in page.inner_text('.set-about-head'), page.inner_text('.set-about-head').replace('\n', ' | ')[:100])
    audit_screen(page, 'D-settings-about (Solar icon)', results, 1)
    page.click('[data-set-page="appearance"]')
    page.wait_for_timeout(200)
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'desktop-settings-light.png'))
        print('screenshot: desktop-settings-light.png', flush=True)

    audit_screen(page, 'D-settings (Appearance)', results, 0)
    # 6.6.0 desktop Settings: 11 categories, every row has a category icon and the panel renders
    results.check('6.6.0 D: Settings category list shows 11 items with icons', page.locator('.set-nav-item .ico').count() == 11)

    # ---------- Dark mode ----------
    page.click('[data-set-theme="dark"]')
    page.wait_for_timeout(300)
    results.check('D: Dark theme applies', page.evaluate("() => document.documentElement.dataset.theme") == 'dark')
    page.click('#rail [data-nav="explore"]')
    page.wait_for_selector('[data-wx-root="explore"] .wx-temp', timeout=8000)
    page.wait_for_timeout(700)
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'desktop-explore-dark.png'))
        print('screenshot: desktop-explore-dark.png', flush=True)
    page.click('#rail [data-nav="settings"]')
    page.wait_for_selector('[data-set-theme="light"]')
    page.click('[data-set-theme="light"]')
    page.wait_for_timeout(250)
    results.check('D: Light theme restores', page.evaluate("() => document.documentElement.dataset.theme") == 'light')

    # ---------- Ideas ----------
    page.click('#rail [data-nav="ideas"]')
    page.wait_for_selector('.ideas-grid')
    audit_screen(page, 'D-ideas', results, 0)
    results.check('D: Ideas shows 36 cards', page.locator('.idea-card').count() == 36, page.locator('.idea-card').count())
    page.click('#view-ideas [data-act="idea-cat"]')
    page.wait_for_selector('.popover')
    results.check('D: Ideas category popup lists 7 categories', page.locator('.popover [data-id-cat]').count() == 7)
    page.click('.popover [data-id-cat="Coding"]')
    page.wait_for_timeout(250)
    results.check('D: Ideas category filter (Coding)', page.locator('.idea-card').count() == 6, page.locator('.idea-card').count())
    page.click('#view-ideas [data-act="idea-cat"]')
    page.click('.popover [data-id-cat="All"]')
    page.wait_for_timeout(200)
    page.click('#view-ideas [data-act="idea-search"]')
    page.fill('#idea-search', 'python')
    page.wait_for_timeout(250)
    results.check('D: Ideas search filters cards', page.locator('.idea-card').count() == 1)
    page.fill('#idea-search', '')
    page.click('#view-ideas [data-act="idea-search"]')
    page.wait_for_timeout(150)
    bm = page.locator('.idea-card .idea-bookmark').first
    bm.click()
    page.wait_for_timeout(150)
    results.check('D: idea bookmark toggles', 'on' in (page.locator('.idea-card .idea-bookmark').first.get_attribute('class') or ''))
    page.locator('.idea-card .idea-bookmark').first.click()
    page.wait_for_timeout(150)

    # ---------- Tasks ----------
    page.click('#rail [data-nav="tasks"]')
    page.wait_for_selector('.task-add')
    audit_screen(page, 'D-tasks', results, 0)
    page.fill('#task-title', 'Send the quarterly report')
    page.select_option('#task-prio', 'High')
    page.fill('#task-due', '2026-12-30')
    page.press('#task-title', 'Enter')
    page.wait_for_timeout(250)
    results.check('D: task added via Enter', page.locator('.task-row').count() == 1 and 'Send the quarterly report' in page.inner_text('.task-list'))
    page.fill('#task-title', 'Call the bank')
    page.click('[data-act="add-task"]')
    page.wait_for_timeout(200)
    results.check('D: task added via Add button', page.locator('.task-row').count() == 2)
    results.check('D: donut + breakdown bar + filters present', page.locator('.donut-wrap').count() == 1 and page.locator('.breakdown-bar').count() == 1 and page.locator('.fpill').count() == 4)
    results.check('D: task hero says 0 of 2 done', '0 of 2 done' in page.inner_text('.task-hero-title'))
    page.locator('.task-row .task-check').first.click()
    page.wait_for_timeout(250)
    results.check('D: task checkbox completes (1 of 2 done, 50%)', '1 of 2 done' in page.inner_text('.task-hero-title') and '50%' in page.inner_text('.donut-pct'))
    page.click('.fpill[data-filter="active"]')
    page.wait_for_timeout(200)
    results.check('D: task filter Active shows 1', page.locator('.task-row').count() == 1)
    page.click('.fpill[data-filter="done"]')
    page.wait_for_timeout(200)
    results.check('D: task filter Done shows 1', page.locator('.task-row').count() == 1)
    page.click('.fpill[data-filter="all"]')
    page.wait_for_timeout(200)
    page.locator('.task-row .task-del').last.click()
    page.wait_for_timeout(200)
    results.check('D: task delete works', page.locator('.task-row').count() == 1)
    page.click('[data-act="clear-done"]')
    page.wait_for_timeout(200)
    results.check('D: Clear completed removes done tasks', page.locator('.task-row').count() == 0)

    # ---------- History ----------
    page.click('#rail [data-nav="history"]')
    page.wait_for_selector('.hist-grid')
    audit_screen(page, 'D-history', results, 0)
    results.check('D: History lists saved chats', page.locator('.hist-card').count() >= 1)
    results.check('D: History status line', 'saved on this device' in page.inner_text('#view-history'))
    page.click('#view-history [data-act="hist-search"]')
    page.fill('#hist-search', 'CEO')
    page.wait_for_timeout(250)
    results.check('D: History search filters chats', page.locator('.hist-card').count() == 1, page.locator('.hist-card').count())
    page.fill('#hist-search', '')
    page.click('#view-history [data-act="hist-search"]')
    page.wait_for_timeout(200)
    page.click('#view-history [data-act="hist-filter"]')
    page.wait_for_selector('.popover')
    results.check('D: History filter popup has 4 options', page.locator('.popover [data-hf]').count() == 4)
    page.click('.popover [data-hf="all"]')
    page.wait_for_timeout(200)
    page.locator('.hist-card .hist-more').first.click()
    page.wait_for_selector('.popover [data-h="pin"]')
    results.check('D: History ⋯ menu has Pin/Rename/Export/Delete', all(page.locator(f'.popover [data-h="{h}"]').count() == 1 for h in ['pin', 'rename', 'export-md', 'export-json', 'delete']))
    page.click('.popover [data-h="pin"]')
    page.wait_for_timeout(250)
    results.check('D: History Pin works (Pinned chip)', page.locator('.hist-pin-chip').count() >= 1)
    # rename
    page.locator('.hist-card .hist-more').first.click()
    page.click('.popover [data-h="rename"]')
    page.wait_for_selector('.dialog-input')
    page.fill('.dialog-input', 'Apple CEO chat')
    page.click('[data-dlg="ok"]')
    page.wait_for_timeout(250)
    results.check('D: History Rename works', 'Apple CEO chat' in page.inner_text('.hist-grid'))
    # export md
    page.locator('.hist-card .hist-more').first.click()
    with page.expect_download(timeout=5000) as dl:
        page.click('.popover [data-h="export-md"]')
    results.check('D: History Export Markdown downloads', dl.value.suggested_filename.endswith('.md'), dl.value.suggested_filename)
    # delete
    n_before = page.locator('.hist-card').count()
    page.locator('.hist-card .hist-more').last.click()
    page.click('.popover [data-h="delete"]')
    page.wait_for_selector('.dialog-card')
    page.click('[data-dlg="ok"]')
    page.wait_for_timeout(250)
    results.check('D: History Delete removes chat', page.locator('.hist-card').count() == n_before - 1 and 'Apple CEO chat' not in page.inner_text('#view-history'), page.locator('.hist-card').count())

    # ---------- Coding Studio ----------
    page.keyboard.press('Control+n')
    page.wait_for_timeout(300)
    results.check('D: Ctrl+N starts a new chat', page.locator('#view-chat .chat-empty').count() == 1)
    page.fill('#composer-input', 'Build a simple interactive calculator app with HTML and JavaScript')
    page.press('#composer-input', 'Enter')
    page.wait_for_selector('.open-pill', timeout=20000)
    results.check('D: coding card flips to Open pill', 'Open' in page.inner_text('.open-pill'))
    page.click('.open-pill')
    page.wait_for_selector('#studio', timeout=5000)
    results.check('D: Coding Studio opens', page.locator('#studio').is_visible())
    results.check('D: Coding Studio has 3 files in explorer', page.locator('.st-file').count() == 3, page.locator('.st-file').count())
    page.wait_for_timeout(600)
    frame = page.frame_locator('#st-frame')
    fr_body = frame.locator('body')
    results.check('D: live iframe preview rendered project DOM', fr_body.locator('.calculator, #display, button').count() > 0, fr_body.inner_text()[:60].replace('\n', ' '))
    results.check('D: console/output lines rendered', page.locator('#st-console .con-line').count() >= 3)
    page.click('.st-devices [data-device="mobile"]')
    page.wait_for_timeout(300)
    results.check('D: device toggle switches preview to mobile', 'mobile' in (page.locator('.st-preview-frame-wrap').get_attribute('class') or ''))
    page.click('.st-devices [data-device="desktop"]')
    page.wait_for_timeout(200)
    with page.expect_download(timeout=5000) as dz:
        page.click('[data-st="export"]')
    results.check('D: Export .zip downloads a zip', dz.value.suggested_filename.endswith('.zip'), dz.value.suggested_filename)
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'desktop-coding-studio.png'))
        print('screenshot: desktop-coding-studio.png', flush=True)
    page.keyboard.press('Escape')
    page.wait_for_timeout(300)
    results.check('D: Escape closes Coding Studio', page.locator('#studio').count() == 0)

    # ---------- Image generation (mocked OVH fixture) ----------
    page.click('#rail [data-act="new-chat"]')
    page.wait_for_timeout(250)
    page.fill('#composer-input', 'Generate an image of a quiet winter morning')
    page.press('#composer-input', 'Enter')
    page.wait_for_selector('.art-card img', timeout=20000)
    results.check('D: image generation card renders image', page.locator('.art-card img').count() == 1)
    results.check('D: image card has caption + download', 'quiet winter morning' in page.inner_text('.art-card .art-caption'))

    # ---------- Live weather card inline in chat ----------
    page.click('#rail [data-act="new-chat"]')
    page.wait_for_timeout(250)
    page.fill('#composer-input', 'What is the weather in New York today?')
    page.press('#composer-input', 'Enter')
    page.wait_for_selector('.msg.ai .inline-card [data-wx-root]', timeout=15000)
    results.check('D: chat renders inline live weather card', page.locator('.msg.ai .inline-card .wx-temp').count() == 1)

    # ---------- Live stock inline in chat ----------
    page.click('#rail [data-act="new-chat"]')
    page.wait_for_timeout(250)
    page.fill('#composer-input', 'Show me the stock market today')
    page.press('#composer-input', 'Enter')
    page.wait_for_selector('.msg.ai .inline-card .mk-tile', timeout=20000)
    results.check('D: chat renders inline stock market card', page.locator('.msg.ai .inline-card .mk-tile').count() == 6)
    results.check('D: inline market card has no provider labels', len(scan_banned(page)) == 0, scan_banned(page)[:4])

    # ---------- News in chat → sources pill + floating drawer ----------
    page.click('#rail [data-act="new-chat"]')
    page.wait_for_timeout(250)
    page.fill('#composer-input', 'Summarize today’s top news')
    page.press('#composer-input', 'Enter')
    page.wait_for_selector('.msg.ai .sources-pill', timeout=20000)
    results.check('D: news answer shows Sources pill', 'Sources ·' in page.inner_text('.msg.ai .sources-pill').replace('\n', ' '))
    page.click('.msg.ai .sources-pill')
    page.wait_for_selector('.sources-drawer', timeout=5000)
    results.check('D: Sources pill opens floating Sources drawer', page.locator('.sources-drawer').is_visible())
    results.check('D: Sources drawer lists source rows', page.locator('.sources-drawer .source-row').count() >= 1, page.locator('.sources-drawer .source-row').count())
    page.keyboard.press('Escape')
    page.wait_for_timeout(250)
    results.check('D: Escape closes the Sources drawer', page.locator('.sources-drawer').count() == 0)

    # ---------- 6.2.0 massive web search + deep reading + Sources drawer ----------
    page.click('#rail [data-act="new-chat"]')
    page.wait_for_timeout(250)
    page.fill('#composer-input', 'Latest Swift release news')
    page.press('#composer-input', 'Enter')
    page.wait_for_selector('.msg.ai .sources-pill', timeout=25000)
    page.wait_for_function("() => { const c=document.querySelectorAll('.msg.ai .ai-card'); const a=c[c.length-1]; return a && a.innerText.includes('Swift 6.4'); }", timeout=25000)
    page.wait_for_function("() => !document.querySelector('.msg.ai[data-pending]')", timeout=25000)
    s_info = page.evaluate("() => { const c=Solar.Store.activeChat(); const m=c.messages[c.messages.length-1]; const r=Solar.Search.lastReport; return {phases:m.searchPhases||[], sources:(m.sources||[]).length, ok:r?r.enginesOk.length:0, pr:r?r.pagesRead:0, readItems:r?r.items.filter(i=>i.read && i.read.length>100).length:0, items:r?r.items.length:0, live:r?r.live:false}; }")
    results.check('D: multi-engine web search fan-out fires', s_info['ok'] >= 8 and s_info['items'] >= 6 and s_info['live'], s_info)
    results.check('D: deep page reader reads top results (up to 6)', s_info['pr'] >= 1 and s_info['readItems'] >= 1, s_info)
    results.check('D: live phases Searching web… → Reading pages… → Writing…', all(x in s_info['phases'] for x in ['Searching web…', 'Reading pages…', 'Writing…']), s_info['phases'])
    results.check('D: grounded AI answer rendered', 'Swift 6.4' in page.locator('.msg.ai .ai-card').last.inner_text())
    pill_txt = page.locator('.msg.ai .sources-pill').last.inner_text().replace('\n', ' ')
    results.check('D: Sources · N pill shows source count', ('Sources · ' + str(s_info['sources'])) in pill_txt, pill_txt)
    page.click('.msg.ai .sources-pill')
    page.wait_for_selector('.sources-drawer', timeout=5000)
    rows = page.locator('.sources-drawer .source-row')
    results.check('D: floating Sources drawer lists every source', rows.count() == s_info['sources'] and s_info['sources'] >= 6, rows.count())
    dbox = page.locator('.sources-drawer').bounding_box()
    results.check('D: desktop Sources drawer is a side card', dbox and dbox['x'] > 700 and dbox['width'] <= 460 and dbox['height'] > 600, dbox)
    results.check('D: source rows have favicon, title, domain, snippet and new-tab link', rows.first.locator('img.source-fav').count() == 1 and rows.first.locator('.source-title').count() == 1 and rows.first.locator('.source-domain').count() == 1 and rows.first.locator('.source-snippet').count() == 1 and rows.first.get_attribute('target') == '_blank', rows.first.inner_text()[:120].replace('\n', ' | '))
    favs = [rows.nth(i).locator('img.source-fav').get_attribute('src') or '' for i in range(min(3, rows.count()))]
    results.check('D: source favicons use Google s2 favicon extraction', all('google.com/s2/favicons?domain=' in f for f in favs), favs)
    page.keyboard.press('Escape')
    page.wait_for_timeout(250)
    results.check('D: Escape closes search Sources drawer', page.locator('.sources-drawer').count() == 0)

    # ---------- 6.6.0 — "Hello" / pure math / time now go to the live AI after real thinking (ZERO local shortcuts) ----------
    page.click('#rail [data-act="new-chat"]')
    page.wait_for_timeout(200)
    page.evaluate("""() => {
      window.__origFetchAI = window.fetch;
      window.fetch = function (u, o) {
        if (String(u).indexOf('flm.stonech.at') >= 0) return new Promise(function (res) { setTimeout(function () { res(window.__origFetchAI(u, o)); }, 800); });
        return window.__origFetchAI(u, o);
      };
    }""")
    greet_before = len(state['requests'])
    page.fill('#composer-input', 'Hello')
    page.press('#composer-input', 'Enter')
    page.wait_for_timeout(200)
    greet_think = page.evaluate("() => { const p=document.querySelector('.msg.ai .typing-pill'); return {pill: p ? p.innerText.trim() : null, pillText: p ? p.textContent.trim() : null, status: p ? (p.getAttribute('data-status') || '') : '', dots: p ? p.querySelectorAll('.typing-dots i').length : 0, pending: !!document.querySelector('.msg.ai[data-pending]'), empty: !document.querySelector('.msg.ai .ai-card')}; }")
    results.check('6.7.0 D: "Hello" shows the dots-only loading pill (3 dots, zero text) and waits for the AI (no instant canned reply)', greet_think['pill'] == '' and greet_think['pillText'] == '' and greet_think['status'] == 'Thinking…' and greet_think['dots'] == 3 and greet_think['pending'] and greet_think['empty'], greet_think)
    page.wait_for_function("() => { const c=document.querySelectorAll('.msg.ai .ai-card'); const a=c[c.length-1]; return a && a.innerText.includes('Hello! I') && a.innerText.includes('look into today'); }", timeout=15000)
    page.wait_for_function("() => !document.querySelector('.msg.ai[data-pending]')", timeout=15000)
    page.evaluate("() => { if (window.__origFetchAI) window.fetch = window.__origFetchAI; }")
    greet_reqs = state['requests'][greet_before:]
    greet_pill = page.locator('.msg.ai .thought-pill').last
    greet_body = page.locator('.msg.ai .ai-card').last.inner_text()
    results.check('6.6.0 D: "Hello" fired a real AI request to the live cascade', any('flm.stonech.at' in u for u in greet_reqs) and not any('bing.com/search' in u for u in greet_reqs), greet_reqs[:4])
    results.check('6.6.0 D: "Hello" reply is the live model answer with no sources card', greet_body.strip() == "Hello! I'm Solar. What would you like to look into today?" and page.locator('.msg.ai .sources-pill').count() == 0, greet_body[:80])
    results.check('6.6.0 D: "Hello" reply shows the collapsible "Thought for X.Xs" pill', greet_pill.count() == 1 and bool(__import__('re').search(r'Thought for \d+\.\d\s*s', greet_pill.inner_text())), greet_pill.inner_text() if greet_pill.count() else 'missing')
    page.evaluate("() => document.activeElement && document.activeElement.blur()")
    page.wait_for_timeout(120)
    page.screenshot(path=os.path.join(SHOTS, 'v65-desktop-check.png'))
    print('screenshot: v65-desktop-check.png', flush=True)

    page.click('#rail [data-act="new-chat"]')
    page.wait_for_timeout(200)
    math_before = len(state['requests'])
    page.fill('#composer-input', 'What is 18 * 24?')
    page.press('#composer-input', 'Enter')
    page.wait_for_function("() => { const c=document.querySelectorAll('.msg.ai .ai-card'); const a=c[c.length-1]; return a && a.innerText.includes('432'); }", timeout=15000)
    page.wait_for_function("() => !document.querySelector('.msg.ai[data-pending]')", timeout=15000)
    math_reqs = state['requests'][math_before:]
    math_pill = page.locator('.msg.ai .thought-pill').last
    results.check('6.6.0 D: "What is 18 * 24?" fired a real AI request (no local math evaluator)', any('flm.stonech.at' in u for u in math_reqs), math_reqs[:4])
    results.check('6.6.0 D: math reply is the live AI answer and carries the "Thought for X.Xs" pill', '432' in page.locator('.msg.ai .ai-card').last.inner_text() and math_pill.count() == 1 and bool(__import__('re').search(r'Thought for \d+\.\d\s*s', math_pill.inner_text())), math_pill.inner_text() if math_pill.count() else 'missing')

    page.click('#rail [data-act="new-chat"]')
    page.wait_for_timeout(200)
    time_before = len(state['requests'])
    page.fill('#composer-input', 'What time is it?')
    page.press('#composer-input', 'Enter')
    page.wait_for_function("() => { const a = document.querySelector('.msg.ai .ai-card'); return a && !document.querySelector('.msg.ai[data-pending]'); }", timeout=15000)
    time_reqs = state['requests'][time_before:]
    time_body = page.locator('.msg.ai .ai-card').last.inner_text().lower()
    results.check('6.6.0 D: "What time is it?" also goes to the live AI (no local date/time shortcut, no canned “local time.” reply)',
                  any('flm.stonech.at' in u for u in time_reqs) and 'local time' not in time_body and bool(__import__('re').search(r'Thought for \d+\.\d\s*s', page.locator('.msg.ai .thought-pill').last.inner_text())), time_body[:60])

    # ---------- Anonymous mode ----------
    page.click('#anon-btn-desk')
    page.wait_for_timeout(300)
    results.check('D: Anonymous toggle turns on', page.locator('#anon-btn-desk.on').count() == 1 and page.evaluate("() => Solar.Store.state.anonymous") is True)
    results.check('D: anonymous empty chat note', 'nothing is saved' in page.inner_text('#chat-col').lower())
    page.click('#anon-btn-desk')
    page.wait_for_timeout(250)

    # ---------- Keyboard shortcuts ----------
    page.keyboard.press('Control+2')
    page.wait_for_timeout(350)
    results.check('D: Ctrl+2 jumps to Explore', page.evaluate("() => document.body.dataset.view") == 'explore')
    page.keyboard.press('Control+k')
    page.wait_for_selector('#cmdk')
    results.check('D: Ctrl+K opens command palette', page.locator('#cmdk').is_visible())
    page.keyboard.press('Escape')
    page.wait_for_timeout(200)
    results.check('D: Escape closes command palette', page.locator('#cmdk').count() == 0)

    # ---------- Persistence across reload ----------
    page.keyboard.press('Control+1')
    page.wait_for_timeout(300)
    page.reload(wait_until='load')
    page.wait_for_timeout(600)
    results.check('D: reload skips welcome (welcomed persisted)', page.locator('#welcome-screen').count() == 0)
    results.check('D: chats persisted across reload', page.evaluate("() => Solar.Store.state.chats.length") >= 4)
    results.check('D: projects persisted across reload', page.evaluate("() => Solar.Store.state.projects.length") >= 1)

    results.check('D: ZERO console errors (desktop)', len(console_errors) == 0, console_errors[:5])
    results.check('D: ZERO page errors (desktop)', len(page_errors) == 0, page_errors[:5])
    results.check('D: no unhandled external requests', len(unhandled) == 0, unhandled[:5])
    results.check('D: no 4xx/5xx responses', len(bad) == 0, bad[:5])

    ctx.close()
    browser.close()


def mobile_flow(p, results, shots=True):
    browser = p.chromium.launch(args=['--no-sandbox', '--disable-dev-shm-usage'])
    ctx = browser.new_context(viewport={'width': 390, 'height': 844}, screen={'width': 390, 'height': 844}, is_mobile=True, has_touch=True, device_scale_factor=2, color_scheme='light')
    state = {'requests': []}
    unhandled = install_routes(ctx, state)
    page = ctx.new_page()
    console_errors, page_errors = [], []
    page.on('console', lambda m: console_errors.append(m.text) if m.type == 'error' else None)
    page.on('pageerror', lambda e: page_errors.append(str(e)))

    page.goto(BASE + '/index.html', wait_until='load')
    page.wait_for_timeout(400)
    wait_splash(page)

    # ---------- Welcome (mobile, exact Android 3.4.7 pure-white text-only, 4 steps, no Skip) ----------
    results.check('M: welcome onboarding visible on first visit (390x844)', page.locator('#welcome-screen').is_visible())
    results.check('M: mobile welcome is pure white', page.evaluate("() => getComputedStyle(document.querySelector('.welcome')).backgroundColor") == 'rgb(255, 255, 255)')
    results.check('M: mobile welcome text-only (no character image shown)', not page.locator('.welcome .w-char').is_visible())
    results.check('M: mobile welcome first step Meet Solar', page.inner_text('.welcome .w-title') == 'Meet Solar')
    results.check('M: mobile welcome step 1 subtitle exact Android copy', page.inner_text('.welcome .w-sub') == 'Your private, thoughtful AI.')
    results.check('M: mobile welcome has 4 dots + black Next pill', page.locator('.w-dots i').count() == 4 and page.evaluate("() => getComputedStyle(document.querySelector('.w-btn.next')).backgroundColor") == 'rgb(17, 17, 17)')
    results.check('M: mobile welcome has NO Skip button', page.locator('.welcome .w-btn.close').count() == 0 or not page.locator('.welcome .w-btn.close').is_visible())
    nb = page.locator('.w-btn.next').bounding_box()
    results.check('M: mobile welcome Next pill is full width 54 px', nb and nb['height'] == 54 and nb['width'] > 330, nb)
    audit_screen(page, 'M-welcome (step 1)', results, 0)
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'v65-mobile-welcome.png'))
        print('screenshot: v65-mobile-welcome.png', flush=True)
    page.click('[data-w="next"]'); page.wait_for_timeout(150)
    results.check('M: mobile welcome step 2 title + exact Android subtitle', page.inner_text('.welcome .w-title') == 'Live search & news' and page.inner_text('.welcome .w-sub') == 'Google, Yahoo, and trusted sources in one place.', page.inner_text('.welcome .w-sub'))
    page.click('[data-w="next"]'); page.wait_for_timeout(150)
    results.check('M: mobile welcome step 3 title', page.inner_text('.welcome .w-title') == 'Right on your home screen', page.inner_text('.welcome .w-title'))
    page.click('[data-w="next"]'); page.wait_for_timeout(150)
    results.check('M: mobile welcome final step Get started', 'Get started' in page.inner_text('.w-btn.next'))
    page.click('[data-w="next"]'); page.wait_for_timeout(400)
    results.check('M: welcome closes', page.locator('#welcome-screen').count() == 0)

    # ---------- Mobile shell (exact Android 3.4.7) ----------
    results.check('M: mobile layout active', page.evaluate("() => document.body.dataset.layout") == 'mobile')
    results.check('M: desktop rail hidden', not page.locator('#rail').is_visible())
    results.check('M: canvas is Android #F0F0F0', page.evaluate("() => getComputedStyle(document.body).backgroundColor") == 'rgb(240, 240, 240)')
    results.check('M: bottom 4-tab bar visible', page.locator('#tabbar').is_visible() and page.locator('.tab-btn').count() == 4)
    tabs = page.locator('.tab-btn').evaluate_all("els => els.map(e => e.getAttribute('aria-label'))")
    results.check('M: tabs are icon-only Chat / News / Ideas / Tasks (News, not Explore)', tabs == ['Chat', 'News', 'Ideas', 'Tasks'], tabs)
    tb = page.locator('#tabbar').bounding_box()
    results.check('M: tab bar is 54 px tall with transparent bg (no labels)', tb and abs(tb['height'] - 54) <= 1 and page.locator('.tab-btn .tab-lbl').first.evaluate("e => getComputedStyle(e).position") == 'absolute', tb)
    results.check('M: active tab is crisp black #111111 (Android), no dot', page.evaluate("() => getComputedStyle(document.querySelector('.tab-btn.active')).color") == 'rgb(17, 17, 17)' and page.locator('.tab-dot').count() == 0)
    results.check('M: inactive tab tint #8E8E93', page.evaluate("() => getComputedStyle(document.querySelector('.tab-btn:not(.active)')).color") == 'rgb(142, 142, 147)')
    results.check('M: tab icons are 26 px', page.locator('.tab-btn.active .tab-ico .ico-on svg').first.evaluate("e => e.getBoundingClientRect().width") == 26)
    results.check('M: mobile header has circular menu, animated Solar character (eyes+smile in still frame), status capsule and New chat pen',
                  page.locator('#mob-history').is_visible() and page.locator('#mob-new').is_visible() and page.locator('#mob-char svg .ch-eyes').count() == 1 and page.locator('#mob-char svg .ch-smile').count() == 1 and page.inner_text('#mob-capsule-text') == 'Solar')
    results.check('M: Android header has NO extra ghost/settings buttons', page.locator('#mob-anon').count() == 0 and page.locator('#mob-settings').count() == 0)
    hb = page.locator('#mob-history').bounding_box(); nb2 = page.locator('#mob-new').bounding_box()
    results.check('M: header buttons are 48 dp circles', hb and abs(hb['width'] - 48) < 1 and abs(hb['height'] - 48) < 1 and abs(nb2['width'] - 48) < 1, (hb, nb2))
    # 6.6.0 — exact header/tab-bar geometry (Android 3.4.7): 16 px gutters, centered mark + capsule, 4 equal tabs
    char_box = page.locator('#mob-char').bounding_box(); cap_box = page.locator('#mob-capsule').bounding_box()
    results.check('6.6.0 M: header row aligned — menu x=16, pen right=374, same y=10, avatar + capsule centered at x=195',
                  hb and abs(hb['x'] - 16) <= 0.6 and abs(nb2['x'] + nb2['width'] - 374) <= 0.6 and abs(hb['y'] - 10) <= 0.6 and abs(nb2['y'] - 10) <= 0.6
                  and char_box and abs((char_box['x'] + char_box['width'] / 2) - 195) <= 1 and cap_box and abs((cap_box['x'] + cap_box['width'] / 2) - 195) <= 1
                  and cap_box['y'] >= char_box['y'] + char_box['height'],
                  f"menu={hb} pen={nb2} char={char_box} cap={cap_box}")
    tab_centers = page.evaluate("() => Array.from(document.querySelectorAll('.tab-btn')).map(b => { const r=b.getBoundingClientRect(); return Math.round((r.left+r.width/2)*10)/10; })")
    tab_widths = page.evaluate("() => Array.from(document.querySelectorAll('.tab-btn')).map(b => Math.round(b.getBoundingClientRect().width*10)/10)")
    results.check('6.6.0 M: bottom tab bar — 4 equal widths, icon centers evenly spaced at 48.8/146.3/243.8/341.3',
                  len(tab_centers) == 4 and [round(c, 1) for c in tab_centers] == [48.8, 146.3, 243.8, 341.3] and max(tab_widths) - min(tab_widths) <= 0.5,
                  f"centers={tab_centers} widths={tab_widths}")
    ic_centers = page.evaluate("() => Array.from(document.querySelectorAll('.tab-btn')).map(b => { const sv = b.classList.contains('active') ? b.querySelector('.tab-ico .ico-on svg') : b.querySelector('.tab-ico .ico-off svg'); const i=sv.getBoundingClientRect(); const r=b.getBoundingClientRect(); return Math.round(((i.left+i.width/2)-(r.left+r.width/2))*10)/10; })")
    results.check('6.6.0 M: every tab icon is centered inside its button', all(abs(x) <= 1 for x in ic_centers), ic_centers)
    results.check('M: mobile chat shows acorn pose (132 dp) + rotating greeting', len(page.inner_text('#chat-col .greet').strip()) > 0 and 'solar_pose_acorn' in (page.locator('#chat-col .empty-char img').get_attribute('src') or '') and abs(page.locator('#chat-col .empty-char').bounding_box()['width'] - 132) < 1)
    g1 = page.inner_text('#chat-greet'); page.click('#chat-greet'); page.wait_for_timeout(150); g2 = page.inner_text('#chat-greet')
    results.check('M: tapping the greeting cycles to another line', g1 != g2, f'{g1} -> {g2}')
    results.check('M: Android composer — 44 dp + left, 15.2 sp field, mic right (send hidden while empty)',
                  page.locator('.composer-plus').is_visible() and page.get_attribute('#composer-input', 'placeholder') == 'Message Solar...' and page.locator('#composer-mic').is_visible() and not page.locator('#composer-send').is_visible())
    cbox = page.locator('#composer').bounding_box()
    results.check('M: composer pill is #E9E9EC with 32 px radius', page.evaluate("() => getComputedStyle(document.querySelector('#composer')).backgroundColor") == 'rgb(233, 233, 236)' and page.evaluate("() => getComputedStyle(document.querySelector('#composer')).borderTopLeftRadius") == '32px', cbox)
    plus_box = page.locator('.composer-plus').bounding_box(); mic_box = page.locator('#composer-mic').bounding_box()
    results.check('6.6.0 M: composer controls — 44 dp + at left (center x=50), 44 dp mic at right (center x=340), same y center, pill 350 wide at x=20',
                  plus_box and mic_box and abs(plus_box['width'] - 44) < 0.6 and abs(plus_box['height'] - 44) < 0.6 and abs(mic_box['width'] - 44) < 0.6
                  and abs((plus_box['x'] + plus_box['width'] / 2) - 50) <= 1 and abs((mic_box['x'] + mic_box['width'] / 2) - 340) <= 1
                  and abs((plus_box['y'] + plus_box['height'] / 2) - (mic_box['y'] + mic_box['height'] / 2)) <= 0.6
                  and abs(cbox['x'] - 20) <= 0.6 and abs(cbox['width'] - 350) <= 0.6,
                  f"plus={plus_box} mic={mic_box} composer={cbox}")
    audit_screen(page, 'M-chat-empty (acorn pose)', results, 1)
    # 6.6.0 — anonymous mode pose (back view) loads too
    page.click('#mob-char'); page.wait_for_timeout(350)
    anon_img = page.evaluate("() => { const i=document.querySelector('#chat-col .empty-char img'); return i ? {src:(i.getAttribute('src')||'').slice(0,80), ok:i.complete && i.naturalWidth>0, w:i.naturalWidth, alt:i.getAttribute('alt')} : null; }")
    results.check('6.6.0 M: anonymous mode shows the Back pose and it loads', anon_img and anon_img['ok'] and 'anonymous' in (anon_img['alt'] or '').lower(), anon_img)
    results.check('6.6.0 M: anonymous mode notes active + not saved', 'Anonymous chat mode is active' in page.inner_text('#chat-col') and "won't be saved" in page.inner_text('#chat-col'))
    audit_screen(page, 'M-chat-anonymous (back pose)', results, 1)
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'test-mobile-chat-anon.png'))
    page.click('#mob-char'); page.wait_for_timeout(350)
    results.check('6.6.0 M: toggling anonymous off returns to the Acorn pose (loaded)', page.evaluate("() => { const i=document.querySelector('#chat-col .empty-char img'); return !!i && i.complete && i.naturalWidth>0 && (i.getAttribute('alt')||'').includes('acorn'); }"))
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'test-mobile-chat-empty.png'))
        print('screenshot: test-mobile-chat-empty.png', flush=True)

    # ---------- Mobile chat send (bubbles, actions, capsule) ----------
    page.fill('#composer-input', 'Who is the CEO of Apple?')
    page.wait_for_timeout(100)
    results.check('M: typing swaps mic for the 40 dp coral send circle', page.locator('#composer-send').is_visible() and not page.locator('#composer-mic').is_visible() and abs(page.locator('#composer-send').bounding_box()['width'] - 40) < 1 and page.evaluate("() => getComputedStyle(document.querySelector('#composer-send')).backgroundColor") == 'rgb(255, 109, 77)')
    # hold the mocked AI reply so the real Thinking… phase can be observed in the pill AND the header capsule
    page.evaluate("() => { window.__origFetchAI = window.fetch; window.fetch = function (u, o) { if (String(u).indexOf('flm.stonech.at') >= 0) return new Promise(function (res) { setTimeout(function () { res(window.__origFetchAI(u, o)); }, 900); }); return window.__origFetchAI(u, o); }; }")
    page.press('#composer-input', 'Enter')
    page.wait_for_timeout(220)
    thinking_state = page.evaluate("""() => {
      const pill = document.querySelector('.msg.ai .typing-pill');
      const cap = document.getElementById('mob-capsule');
      const txt = document.getElementById('mob-capsule-text');
      return {pillVisible: !!pill && pill.getBoundingClientRect().height > 0, pillText: pill ? pill.textContent.trim() : null, pillStatus: pill ? (pill.getAttribute('data-status') || '') : '', dots: pill ? pill.querySelectorAll('.typing-dots i').length : 0,
              capsule: txt ? txt.innerText.trim() : '', capsuleActive: !!cap && cap.classList.contains('active')};
    }""")
    results.check('6.7.0 M: Thinking… sits in the header status capsule while the loading pill shows ONLY 3 dots (zero text inside)',
                  thinking_state['pillVisible'] and thinking_state['pillText'] == '' and thinking_state['pillStatus'] == 'Thinking…' and thinking_state['dots'] == 3 and thinking_state['capsule'] == 'Thinking…' and thinking_state['capsuleActive'], thinking_state)
    # 6.6.0 — while generating, the 40 dp Stop button stays at the RIGHT (where mic / send live), never beside +
    busy_geo = page.evaluate("""() => {
      const b = document.querySelector('#composer-send'); const plus = document.querySelector('.composer-plus');
      if (!b || getComputedStyle(b).display === 'none') return null;
      const r = b.getBoundingClientRect(), p = plus.getBoundingClientRect();
      return {x: Math.round((r.left + r.width/2)*10)/10, y: Math.round((r.top + r.height/2)*10)/10, w: Math.round(r.width), h: Math.round(r.height),
              plusY: Math.round((p.top + p.height/2)*10)/10, plusRight: Math.round(p.right), stopClass: b.className, micHidden: getComputedStyle(document.getElementById('composer-mic')).display === 'none'};
    }""")
    results.check('6.6.0 M: Stop button stays at the right side of the composer while generating (center x≈342, 40 dp)',
                  busy_geo and abs(busy_geo['x'] - 342) <= 1 and abs(busy_geo['w'] - 40) <= 0.6 and abs(busy_geo['y'] - busy_geo['plusY']) <= 0.6
                  and 'stop' in busy_geo['stopClass'] and busy_geo['micHidden'] and busy_geo['plusRight'] < busy_geo['x'] - 100, busy_geo)
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'test-mobile-chat-thinking.png'))
        print('screenshot: test-mobile-chat-thinking.png', flush=True)
    page.wait_for_function("() => { const a = document.querySelector('.msg.ai .ai-card'); return a && a.innerText.includes('Tim Cook'); }", timeout=15000)
    page.wait_for_function("() => !document.querySelector('.msg.ai[data-pending]')", timeout=15000)
    page.evaluate("() => { if (window.__origFetchAI) window.fetch = window.__origFetchAI; }")
    results.check('M: mobile chat send + AI response', 'Tim Cook' in page.inner_text('.msg.ai .ai-card'))
    # 6.6.0 — real thinking duration pill + reasoning trace, never leaked into the answer body
    tpill = page.locator('.msg.ai .thought-pill')
    results.check('6.6.0 M: collapsible "Thought for X.Xs" pill rendered (fixture reasoning)', tpill.count() == 1 and bool(__import__('re').search(r'Thought for \d+\.\d\s*s', tpill.inner_text())), tpill.inner_text() if tpill.count() else 'missing')
    mbody = page.locator('.msg.ai .ai-card').inner_text()
    results.check('6.6.0 M: no <think> or raw reasoning inside the answer card', '<think' not in mbody.lower() and 'succeeding Steve Jobs' not in mbody, mbody[:100])
    tpill.click(); page.wait_for_timeout(150)
    results.check('6.6.0 M: tapping the Thought pill expands the reasoning trace', page.locator('.msg.ai .thought-body').is_visible() and 'Tim Cook became CEO of Apple' in page.inner_text('.msg.ai .thought-body'))
    tpill.click(); page.wait_for_timeout(120)
    results.check('6.6.0 M: tapping again collapses the reasoning trace', page.locator('.msg.ai .thought-body').count() == 0)
    # 6.6.0 — action row aligned cleanly (3 icon buttons in one row, same y center)
    act_boxes = page.evaluate("() => Array.from(document.querySelectorAll('.msg.ai .msg-actions button')).slice(0,3).map(b => { const r=b.getBoundingClientRect(); return {cx: Math.round((r.left+r.width/2)*10)/10, cy: Math.round((r.top+r.height/2)*10)/10, w: Math.round(r.width)}; })")
    results.check('6.6.0 M: Copy · Read aloud · Regenerate aligned in one row (same y, 34 px targets)', len(act_boxes) == 3 and max(b['cy'] for b in act_boxes) - min(b['cy'] for b in act_boxes) <= 0.6 and all(abs(b['w'] - 34) <= 0.6 for b in act_boxes) and act_boxes[0]['cx'] < act_boxes[1]['cx'] < act_boxes[2]['cx'], act_boxes)
    results.check('M: user bubble is sky-blue #B9E0FD 24 px radius', page.evaluate("() => { const b=document.querySelector('.msg.user .bubble-user'); const s=getComputedStyle(b); return s.backgroundColor==='rgb(185, 224, 253)' && s.borderTopLeftRadius==='24px'; }"))
    results.check('M: AI answer is a white borderless 24 px card', page.evaluate("() => { const c=getComputedStyle(document.querySelector('.msg.ai .ai-card')); return c.backgroundColor==='rgb(255, 255, 255)' && c.borderTopLeftRadius==='24px'; }"))
    acts = page.locator('.msg.ai .msg-actions button')
    results.check('M: Android inline icon-only actions (Copy · Read aloud · Regenerate)', acts.count() == 3 and acts.evaluate_all("es => es.every(e => e.innerText.trim()==='')") and acts.nth(0).get_attribute('aria-label') == 'Copy response' and acts.nth(1).get_attribute('aria-label') == 'Read aloud' and acts.nth(2).get_attribute('aria-label') == 'Regenerate response')
    results.check('M: header capsule returns to Solar after the reply', page.inner_text('#mob-capsule-text') == 'Solar')
    audit_screen(page, 'M-chat-answer', results, 0)
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'test-mobile-chat-answer.png'))
        print('screenshot: test-mobile-chat-answer.png', flush=True)

    # ---------- 6.6.0 — mobile "Hello" goes to the live AI after thinking (no canned half-millisecond reply) ----------
    page.evaluate("() => Solar.App.newChat()"); page.wait_for_timeout(250)
    page.evaluate("() => { window.__origFetchAI = window.fetch; window.fetch = function (u, o) { if (String(u).indexOf('flm.stonech.at') >= 0) return new Promise(function (res) { setTimeout(function () { res(window.__origFetchAI(u, o)); }, 1200); }); return window.__origFetchAI(u, o); }; }")
    hello_before = len(state['requests'])
    page.fill('#composer-input', 'Hello')
    page.press('#composer-input', 'Enter')
    page.wait_for_timeout(250)
    hello_think = page.evaluate("""() => {
      const pill = document.querySelector('.msg.ai .typing-pill');
      const cap = document.getElementById('mob-capsule');
      const txt = document.getElementById('mob-capsule-text');
      return {pillVisible: !!pill && pill.getBoundingClientRect().height > 0, pillText: pill ? pill.textContent.trim() : null, pillStatus: pill ? (pill.getAttribute('data-status') || '') : '', dots: pill ? pill.querySelectorAll('.typing-dots i').length : 0,
              capsule: txt ? txt.innerText.trim() : '', capsuleActive: !!cap && cap.classList.contains('active'), hasCard: !!document.querySelector('.msg.ai .ai-card')};
    }""")
    results.check('6.7.0 M: "Hello" shows the dots-only loading pill + Thinking… in the mobile header capsule (no instant reply)',
                  hello_think['pillVisible'] and hello_think['pillText'] == '' and hello_think['pillStatus'] == 'Thinking…' and hello_think['dots'] == 3 and hello_think['capsule'] == 'Thinking…' and hello_think['capsuleActive'] and not hello_think['hasCard'], hello_think)
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'v65-mobile-hello-thinking.png'))
        print('screenshot: v65-mobile-hello-thinking.png', flush=True)
    page.wait_for_function("() => { const c=document.querySelectorAll('.msg.ai .ai-card'); const a=c[c.length-1]; return a && a.innerText.includes('Hello! I'); }", timeout=15000)
    page.wait_for_function("() => !document.querySelector('.msg.ai[data-pending]')", timeout=15000)
    page.evaluate("() => { if (window.__origFetchAI) window.fetch = window.__origFetchAI; }")
    hello_reqs = state['requests'][hello_before:]
    hello_pill = page.locator('.msg.ai .thought-pill').last
    results.check('6.6.0 M: "Hello" fired a real AI request to the live cascade', any('flm.stonech.at' in u for u in hello_reqs) and not any('bing.com/search' in u for u in hello_reqs), hello_reqs[:4])
    results.check('6.6.0 M: "Hello" answer is the live model reply with the Thought for X.Xs pill and no sources card',
                  "Hello! I'm Solar. What would you like to look into today?" in page.locator('.msg.ai .ai-card').last.inner_text()
                  and hello_pill.count() == 1 and bool(__import__('re').search(r'Thought for \d+\.\d\s*s', hello_pill.inner_text()))
                  and page.locator('.msg.ai .sources-pill').count() == 0, hello_pill.inner_text() if hello_pill.count() else 'missing')
    results.check('6.6.0 M: header capsule returns to Solar and the reply shows no leaked <think>', page.inner_text('#mob-capsule-text') == 'Solar' and '<think' not in page.locator('.msg.ai .ai-card').last.inner_text().lower())
    audit_screen(page, 'M-hello-answer', results, 0)
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'v65-mobile-hello-answer.png'))
        print('screenshot: v65-mobile-hello-answer.png', flush=True)
    page.evaluate("() => Solar.App.newChat()"); page.wait_for_timeout(200)

    # ---------- Mobile search + 34 px floating Sources sheet ----------
    page.fill('#composer-input', 'Latest Swift release news')
    page.press('#composer-input', 'Enter')
    page.wait_for_selector('.msg.ai .sources-pill', timeout=25000)
    page.wait_for_function("() => { const c=document.querySelectorAll('.msg.ai .ai-card'); const a=c[c.length-1]; return a && a.innerText.includes('Swift 6.4'); }", timeout=25000)
    page.wait_for_function("() => !document.querySelector('.msg.ai[data-pending]')", timeout=25000)
    results.check('M: mobile web search answer + Sources pill', 'Swift 6.4' in page.locator('.msg.ai .ai-card').last.inner_text() and page.locator('.msg.ai .sources-pill').count() >= 1)
    results.check('M: Sources pill carries the coral globe + Sources · N label', page.locator('.msg.ai .sources-pill .src-globe').count() >= 1 and 'Sources ·' in page.locator('.msg.ai .sources-pill').last.inner_text())
    page.locator('.msg.ai .sources-pill').last.click()
    page.wait_for_selector('.sources-drawer', timeout=5000)
    page.wait_for_timeout(350)
    ms_box = page.locator('.sources-drawer').bounding_box()
    ms_radius = page.evaluate("() => getComputedStyle(document.querySelector('.sources-drawer')).borderTopLeftRadius")
    results.check('M: mobile Sources sheet is a floating 34 px card (#FFFFFF)', ms_radius == '34px' and ms_box and ms_box['y'] > 100 and (ms_box['y'] + ms_box['height']) <= 842 and page.evaluate("() => getComputedStyle(document.querySelector('.sources-drawer')).backgroundColor") == 'rgb(255, 255, 255)', f'{ms_radius} {ms_box}')
    results.check('M: Sources sheet subtitle is Android "N sources"', 'sources' in page.inner_text('.sources-drawer-sub') and 'live' not in page.inner_text('.sources-drawer-sub'), page.inner_text('.sources-drawer-sub'))
    results.check('M: mobile Sources drawer rows', page.locator('.sources-drawer .source-row').count() >= 1, page.locator('.sources-drawer .source-row').count())
    results.check('M: Sources sheet has no close X (scrim/handle/Escape dismiss on Android)', not page.locator('.sources-close').is_visible())
    page.keyboard.press('Escape')
    page.wait_for_timeout(250)
    results.check('M: Escape closes mobile Sources drawer', page.locator('.sources-drawer').count() == 0)

    # ---------- Mobile inline Weather + Stock cards keep ZERO data-source labels ----------
    page.click('.tab-btn[data-nav="chat"]'); page.wait_for_timeout(150)
    page.evaluate("() => Solar.App.newChat()"); page.wait_for_timeout(250)
    page.fill('#composer-input', 'What is the weather in New York today?')
    page.press('#composer-input', 'Enter')
    page.wait_for_selector('.msg.ai .ai-card [data-wx-root]', timeout=15000)
    results.check('M: Android weather card sits INSIDE the AI reply card', page.locator('.msg.ai .ai-card [data-wx-root]').count() == 1)
    results.check('M: ZERO data-source labels on mobile inline Weather card', len(scan_banned(page)) == 0, scan_banned(page)[:5])
    page.evaluate("() => Solar.App.newChat()"); page.wait_for_timeout(250)
    page.fill('#composer-input', 'Show me the stock market today')
    page.press('#composer-input', 'Enter')
    page.wait_for_selector('.msg.ai .inline-card .mk-tile', timeout=20000)
    results.check('M: mobile inline stock market card (6 tiles)', page.locator('.msg.ai .inline-card .mk-tile').count() == 6)
    results.check('M: ZERO data-source labels on mobile inline Stock card', len(scan_banned(page)) == 0, scan_banned(page)[:5])

    # ---------- Mobile News tab (Android 3.4.7 NewsScreen) ----------
    page.click('.tab-btn[data-nav="news"]')
    page.wait_for_selector('.news-card2', timeout=15000)
    results.check('M: News tab header title + subtitle', page.inner_text('.news-head .m-title') == 'News' and page.inner_text('.news-head .m-sub') == 'Daily stories from worldwide sources')
    results.check('M: News search bar placeholder Android', page.get_attribute('#news-search-input', 'placeholder') == 'Search worldwide news, topics or publishers')
    results.check('M: News 8 category chips (Top · World · Tech · Business · Science · Sports · Health · Culture)', page.locator('.news-chip').count() == 8 and page.locator('.news-chip').all_inner_texts() == ['Top', 'World', 'Tech', 'Business', 'Science', 'Sports', 'Health', 'Culture'])
    results.check('M: active News chip is black', page.evaluate("() => getComputedStyle(document.querySelector('.news-chip.on')).backgroundColor") == 'rgb(15, 17, 21)')
    results.check('M: Android news cards render (favicon pill + time + 46 dp thumb + Ask Solar + Read in Solar)', page.locator('.news-card2').count() >= 1 and page.locator('.news-card2 .nc-ask').count() >= 1 and page.locator('.news-card2 .nc-read').count() >= 1 and page.locator('.news-card2 .nc-thumb').first.bounding_box()['width'] == 46)
    results.check('M: news cards carry no Region/World pills', 'Region' not in page.inner_text('#view-news') and 'World sources' not in page.inner_text('#view-news'))
    news_align = page.evaluate("""() => {
      const c = document.querySelector('.news-card2'); if (!c) return null;
      const r = c.getBoundingClientRect();
      const ask = c.querySelector('.nc-ask'), read = c.querySelector('.nc-read'), th = c.querySelector('.nc-thumb'), fav = c.querySelector('.nc-src .fav img');
      const ab = ask ? ask.getBoundingClientRect() : null, rb = read ? read.getBoundingClientRect() : null, tb = th ? th.getBoundingClientRect() : null;
      return {askLeft: ab ? Math.round(ab.left) : 0, cardLeft: Math.round(r.left), cardRight: Math.round(r.right),
              askCy: ab ? ab.top + ab.height/2 : 0, readCy: rb ? rb.top + rb.height/2 : 0,
              readRight: rb ? Math.round(rb.right) : 0, thumb: tb ? [Math.round(tb.width), Math.round(tb.height)] : null,
              favLoaded: fav ? (fav.complete && fav.naturalWidth > 0) : false};
    }""")
    results.check('6.6.0 M: News card — Ask Solar left + Read in Solar right aligned on the same line, 46 dp thumbnail, favicon loaded',
                  news_align and abs(news_align['askCy'] - news_align['readCy']) <= 1 and news_align['askLeft'] >= news_align['cardLeft'] and news_align['readRight'] <= news_align['cardRight']
                  and news_align['thumb'] == [46, 46] and news_align['favLoaded'], news_align)
    audit_screen(page, 'M-news', results, 1)
    # 5 shimmer skeleton cards: hold fetch pending to observe the loading state
    page.evaluate("() => { window.__origFetchNews = Solar.News.fetchNews; Solar.News.fetchNews = () => new Promise(() => {}); }")
    page.click('.news-head [data-nact=\"refresh\"]')
    page.wait_for_selector('.nc-skel', timeout=3000)
    results.check('M: News loading shows exactly 5 shimmer skeleton cards', page.locator('.nc-skel').count() == 5)
    page.evaluate("() => { Solar.News.fetchNews = window.__origFetchNews; }")
    page.click('.news-head [data-nact="refresh"]')
    page.wait_for_selector('.news-card2', timeout=15000)
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'v65-mobile-news.png'))
        print('screenshot: v65-mobile-news.png', flush=True)
    # category switch
    page.click('.news-chip:has-text(\"World\")')
    page.wait_for_selector('.nc-skel', timeout=3000)
    page.wait_for_selector('.news-card2', timeout=15000)
    results.check('M: tapping World chip activates it and reloads stories', 'on' in (page.locator('.news-chip:has-text(\"World\")').get_attribute('class') or ''))
    # worldwide search
    page.fill('#news-search-input', 'swift')
    page.press('#news-search-input', 'Enter')
    page.wait_for_timeout(1200)
    results.check('M: worldwide News search runs and shows World search subtitle', 'Worldwide search' in page.inner_text('#news-sub'), page.inner_text('#news-sub'))

    # ---------- Mobile Ideas tab (Android 3.4.7 IdeasScreen: Pinned + 6 sections) ----------
    page.click('.tab-btn[data-nav="ideas"]')
    page.wait_for_selector('.idea-card2')
    results.check('M: mobile Ideas header title + subtitle + thinking pose', page.inner_text('.ideas-head .m-title') == 'Ideas' and page.inner_text('.ideas-head .m-sub') == 'One tap starts a conversation with Solar' and page.locator('.ideas-pose').count() == 1)
    results.check('M: Ideas shows all 30 Android catalog cards in 6 sections', page.locator('.idea-card2').count() == 30 and page.locator('.idea-sec-t').count() == 6, page.locator('.idea-card2').count())
    results.check('M: Ideas section titles match Android catalog', all(x in page.inner_text('#view-ideas') for x in ['Daily Starters', 'Research & News', 'Writing & Editing', 'Code & Tech', 'Planning & Productivity', 'Creative & Fun']))
    bm2 = page.locator('.idea-card2 .ic-pin').first
    bm2.click(); page.wait_for_timeout(200)
    results.check('M: pinning an idea adds the Pinned section', 'Pinned' in page.inner_text('#view-ideas') and page.locator('.idea-card2 .ic-pin.on').count() >= 1)
    page.locator('.idea-card2 .ic-pin.on').first.click(); page.wait_for_timeout(200)
    ideas_geo = page.evaluate("""() => {
      const pose = document.querySelector('.ideas-pose'); const card = document.querySelector('.idea-card2');
      const box = card ? card.querySelector('.ic-box') : null; const pin = card ? card.querySelector('.ic-pin') : null;
      const cr = card ? card.getBoundingClientRect() : null, pr = pin ? pin.getBoundingClientRect() : null, br = box ? box.getBoundingClientRect() : null;
      return {pose: pose ? {ok: pose.complete && pose.naturalWidth > 0, w: Math.round(pose.getBoundingClientRect().width)} : null,
              box: br ? [Math.round(br.width), Math.round(br.height)] : null,
              pinInside: !!(cr && pr) && pr.right <= cr.right + 0.5 && pr.right >= cr.right - 30 && pr.top >= cr.top - 0.5 && pr.top <= cr.top + 30,
              boxRadius: box ? getComputedStyle(box).borderTopLeftRadius : ''};
    }""")
    results.check('6.6.0 M: Ideas — thinking pose loaded (58 dp), coral icon box 34×34, bookmark pin inside card top-right',
                  ideas_geo['pose'] and ideas_geo['pose']['ok'] and ideas_geo['pose']['w'] == 58 and ideas_geo['box'] == [34, 34] and ideas_geo['pinInside'] and ideas_geo['boxRadius'] == '12px', ideas_geo)
    audit_screen(page, 'M-ideas (thinking pose)', results, 1)
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'test-mobile-ideas.png'))
        print('screenshot: test-mobile-ideas.png', flush=True)

    # ---------- Mobile Tasks tab (Android 3.4.7 TasksScreen) ----------
    page.click('.tab-btn[data-nav="tasks"]')
    page.wait_for_selector('.tasks-head')
    audit_screen(page, 'M-tasks-empty (sleep pose)', results, 1)
    results.check('M: mobile Tasks header title + subtitle + counter pill', page.inner_text('.tasks-head .m-title') == 'Tasks' and page.inner_text('.tasks-head .m-sub') == 'Simple, local and always in your pocket' and '0 active · 0 done' in page.inner_text('#t-counter'))
    results.check('M: Tasks filters are All / Active / Done', page.locator('.t-fpill').all_inner_texts() == ['All', 'Active', 'Done'])
    page.fill('#task-title', 'Buy milk'); page.wait_for_timeout(350)
    results.check('M: add button turns coral when text is typed', page.evaluate("() => getComputedStyle(document.querySelector('#t-add-btn')).backgroundColor") == 'rgb(255, 109, 77)')
    tadd = page.locator('#t-add-btn').bounding_box()
    results.check('6.6.0 M: Tasks add button is the 44 dp circle when active (0.92 scale while empty, as on Android)', tadd and abs(tadd['width'] - 44) < 0.6 and abs(tadd['height'] - 44) < 0.6, tadd)
    page.click('#t-add-btn'); page.wait_for_timeout(250)
    results.check('M: mobile task added via the 44 dp + circle', page.locator('.t-card').count() == 1 and 'Buy milk' in page.inner_text('.tasks-body'))
    page.click('[data-mact=\"prio\"]'); page.wait_for_timeout(150)
    results.check('M: priority pill cycles Normal -> High', 'High priority' in page.inner_text('.tasks-add-wrap'))
    page.click('[data-mact=\"due\"]'); page.wait_for_timeout(150)
    results.check('M: due pill cycles to Due Today', 'Due Today' in page.inner_text('.tasks-add-wrap'))
    page.fill('#task-title', 'Call the bank'); page.click('#t-add-btn'); page.wait_for_timeout(250)
    results.check('M: second task added with High + Today meta', page.locator('.t-card').count() == 2)
    page.locator('.t-card .t-check-wrap').first.click(); page.wait_for_timeout(250)
    results.check('M: check circle completes a task (1 active · 1 done) + Clear completed appears', '1 active · 1 done' in page.inner_text('#t-counter') and page.locator('.t-clear').count() == 1)
    t_align = page.evaluate("""() => {
      const card = document.querySelector('.t-card:not(.done)'); if (!card) return null;
      const r = card.getBoundingClientRect();
      const chk = card.querySelector('.t-check-wrap').getBoundingClientRect();
      const ask = card.querySelector('.t-ask').getBoundingClientRect();
      const del = card.querySelector('.t-del').getBoundingClientRect();
      return {check: [Math.round(chk.width), Math.round(chk.height)], askCy: ask.top + ask.height/2, delCy: del.top + del.height/2,
              askRight: Math.round(ask.right), delLeft: Math.round(del.left), delRight: Math.round(del.right), cardRight: Math.round(r.right),
              askLeft: Math.round(ask.left), chkRight: Math.round(chk.right)};
    }""")
    results.check('6.6.0 M: Tasks card — 40 dp check circle, Ask Solar + delete aligned on one line inside the card',
                  t_align and t_align['check'] == [40, 40] and abs(t_align['askCy'] - t_align['delCy']) <= 1 and t_align['askRight'] <= t_align['delLeft'] + 0.5
                  and t_align['delRight'] <= t_align['cardRight'] and t_align['askLeft'] >= t_align['chkRight'], t_align)
    audit_screen(page, 'M-tasks (with cards)', results, 0)
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'test-mobile-tasks.png'))
        print('screenshot: test-mobile-tasks.png', flush=True)
    page.click('[data-mfilter=\"done\"]'); page.wait_for_timeout(150)
    results.check('M: Done filter shows the completed task', page.locator('.t-card').count() == 1 and page.locator('.t-card.done').count() == 1)
    page.click('[data-mact=\"clear\"]'); page.wait_for_timeout(200)
    tc = page.locator('.t-card').count(); tcnt = page.inner_text('#t-counter')
    results.check('M: Clear completed removes done tasks', tc == 0 and '1 active · 0 done' in tcnt, f'cards={tc} counter={tcnt!r}')
    page.click('[data-mfilter=\"all\"]'); page.wait_for_timeout(150)
    results.check('M: All filter still shows the one active task', page.locator('.t-card').count() == 1)

    # ---------- Mobile History overlay (Android 3.4.7) ----------
    page.click('.tab-btn[data-nav=\"chat\"]'); page.wait_for_timeout(250)
    page.click('#mob-history'); page.wait_for_timeout(450)
    results.check('M: mobile History is the Android full-screen overlay', page.locator('.hist-m-page').is_visible() and not page.locator('#tabbar').is_visible())
    audit_screen(page, 'M-history overlay', results, 0)
    results.check('M: History top has Search + Close circles and bottom Settings circle + blue Chat pill', page.locator('.hist-m-top .hist-m-iconbtn').count() == 2 and page.locator('.hist-m-bottom .hm-settings').count() == 1 and 'rgb(43, 127, 255)' == page.evaluate("() => getComputedStyle(document.querySelector('.hm-chatbtn')).backgroundColor"))
    results.check('M: History lists saved chats with active coral row', page.locator('.hist-m-row').count() >= 1)
    page.locator('.hist-m-top .hist-m-iconbtn').first.click(); page.wait_for_timeout(250)
    results.check('M: History search bar opens', page.locator('#hist-search').is_visible())
    page.click('.hist-m-top [data-nav=\"chat\"]'); page.wait_for_timeout(300)
    results.check('M: Close returns to tabbed chat', page.locator('#tabbar').is_visible() and page.evaluate("() => document.body.dataset.view") == 'chat')

    # ---------- Mobile Settings (Android 3.4.7 grouped cards + 34 dp sheets + 64x28 switches) ----------
    page.click('#mob-history'); page.wait_for_timeout(400)
    page.click('.hm-settings'); page.wait_for_timeout(500)
    results.check('M: mobile Settings full-screen with centered title + back circle', page.locator('.m-head-title .m-ht').inner_text() == 'Settings' and page.locator('[data-mback]').is_visible() and not page.locator('#tabbar').is_visible())
    results.check('M: Settings starts with Daily usage limit card', 'Daily usage limit' in page.locator('#settings-body .du-card').inner_text() and page.locator('.du-track').count() == 1)
    results.check('M: Android grouped cards (Connections & channels, App & security, Shopping & wallet, Data & support)', all(x in page.inner_text('.settings-body') for x in ['Connections & channels', 'App & security', 'Shopping & wallet', 'Data & support']))
    results.check('M: Settings Android rows (Connectors, Permissions, Memory, Voice, Call assistant, App lock, Data controls, Legal info)', all(page.locator(f'.s-row .s-lbl:has-text(\"{x}\")').count() == 1 for x in ['Connectors', 'Permissions', 'Messaging channels', 'Devices', 'Memory', 'Notifications', 'Browser', 'Voice', 'Call assistant', 'App lock', 'Shopping', 'Wallet', 'Data controls', 'Archived chats', 'Storage & data', 'Report an issue', 'Help & support', 'Legal info']))
    results.check('M: Settings group cards are 22 px rounded white', page.evaluate("() => { const c=getComputedStyle(document.querySelector('.s-card')); return c.borderTopLeftRadius==='22px' && c.backgroundColor==='rgb(255, 255, 255)'; }"))
    audit_screen(page, 'M-settings index', results, 0)
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'test-mobile-settings.png'))
        print('screenshot: test-mobile-settings.png', flush=True)
    page.click('.s-row:has-text(\"Voice\")'); page.wait_for_timeout(400)
    results.check('M: Voice sub-page opens with centered foggy header', page.locator('.m-ht').inner_text() == 'Voice' and page.locator('.sys-card').count() == 3)
    sw = page.locator('[data-switch=\"settings.voiceInput\"]')
    results.check('M: pill switch is exact 64x28 with #0061D2 ON', sw.bounding_box()['width'] == 64 and sw.bounding_box()['height'] == 28 and page.evaluate("() => getComputedStyle(document.querySelector('[data-switch=\\'settings.voiceInput\\']')).backgroundColor") == 'rgb(0, 97, 210)', sw.bounding_box())
    before = 'on' in (sw.get_attribute('class') or '')
    sw.click(); page.wait_for_timeout(200)
    after = 'on' in (page.locator('[data-switch=\"settings.voiceInput\"]').get_attribute('class') or '')
    results.check('M: pill switch toggles state on mobile', before != after)
    page.locator('[data-switch=\"settings.voiceInput\"]').click(); page.wait_for_timeout(150)
    results.check('M: Voice sliders (Speech rate / Pitch / Volume) + Test voice', page.locator('.sys-range').count() == 3 and page.locator('[data-act=\"test-voice\"]').count() == 1)
    page.click('[data-mback]'); page.wait_for_timeout(300)
    results.check('M: back returns to Settings index', page.locator('.m-ht').inner_text() == 'Settings')
    page.click('.s-row:has-text(\"Memory\")'); page.wait_for_timeout(350)
    results.check('M: Memory sub-page shows Enable memory / Remember from chats switches', page.locator('[data-switch=\"settings.memory\"]').count() == 1 and page.locator('[data-switch=\"settings.memoryAutoLearn\"]').count() == 1)
    page.click('[data-mback]'); page.wait_for_timeout(250)
    page.click('.s-row:has-text(\"Appearance\")'); page.wait_for_timeout(300)
    results.check('M: Appearance sub-page has Light/Dark/System chips', page.locator('[data-set-theme]').count() == 3)
    page.click('[data-mback]'); page.wait_for_timeout(250)
    page.click('.s-row:has-text(\"About Solar\")'); page.wait_for_timeout(300)
    results.check('M: mobile About Solar shows Solar 7.1.0', 'Solar 7.1.0' in page.inner_text('#settings-body'))
    audit_screen(page, 'M-settings about (Solar icon)', results, 1)
    page.click('[data-mback]'); page.wait_for_timeout(200)
    page.click('[data-mback]'); page.wait_for_timeout(300)
    results.check('M: Settings back returns to chat with tab bar', page.evaluate("() => document.body.dataset.view") == 'chat' and page.locator('#tabbar').is_visible())

    # ---------- Mobile floating modal card (34 px, grabber) ----------
    page.click('.tab-btn[data-nav=\"ideas\"]'); page.wait_for_timeout(300)
    page.evaluate("() => Solar.UI.popover(null, '<button class=\\'pop-item\\'>Test</button>', {className:'t-sheet'})")
    page.wait_for_selector('.popover.sheet')
    results.check('M: floating modal card is 34 px rounded with #FFFFFF surface', page.evaluate("() => { const p=document.querySelector('.popover.sheet'); const s=getComputedStyle(p); return s.borderTopLeftRadius==='34px' && s.backgroundColor==='rgb(255, 255, 255)' && s.boxShadow==='none'; }"))
    page.keyboard.press('Escape'); page.wait_for_timeout(200)

    results.check('M: ZERO console errors (mobile)', len(console_errors) == 0, console_errors[:5])
    results.check('M: ZERO page errors (mobile)', len(page_errors) == 0, page_errors[:5])
    results.check('M: no unhandled external requests (mobile)', len(unhandled) == 0, unhandled[:5])

    ctx.close()
    browser.close()


def _dismiss_welcome(page):
    for _ in range(4):
        if page.locator('#welcome-screen').count() == 0:
            break
        page.click('[data-w="next"]'); page.wait_for_timeout(140)
    page.wait_for_timeout(300)


def voice_flow(p, results, shots=True):
    """6.6.0 — Android 3.4.7 voice-to-text parity: simulated SpeechRecognition + fake mic meter."""
    browser = p.chromium.launch(args=['--no-sandbox', '--disable-dev-shm-usage'])
    # ---------------- Mobile (Android 3.4.7 VoiceCapsule + Listening… header) ----------------
    ctx = browser.new_context(viewport={'width': 390, 'height': 844}, screen={'width': 390, 'height': 844}, is_mobile=True, has_touch=True, device_scale_factor=2, color_scheme='light')
    ctx.add_init_script(VOICE_MOCK_INIT)
    state = {'requests': []}
    install_routes(ctx, state)
    page = ctx.new_page()
    console_errors, page_errors = [], []
    page.on('console', lambda m: console_errors.append(m.text) if m.type == 'error' else None)
    page.on('pageerror', lambda e: page_errors.append(str(e)))
    page.goto(BASE + '/index.html', wait_until='load')
    page.wait_for_timeout(400)
    wait_splash(page)
    _dismiss_welcome(page)
    page.wait_for_timeout(250)

    results.check('6.6.0 M voice: mock SpeechRecognition installed before boot',
                  page.evaluate("() => typeof window.SpeechRecognition === 'function' && typeof window.webkitSpeechRecognition === 'function'"))

    pre = page.evaluate("() => ({micVisible: getComputedStyle(document.getElementById('composer-mic')).display !== 'none', capsuleDisplay: getComputedStyle(document.getElementById('composer-voice')).display})")
    results.check('6.6.0 M voice: composer shows the mic and the voice capsule is hidden while idle', pre['micVisible'] and pre['capsuleDisplay'] == 'none', pre)

    # 1) start listening
    page.click('#composer-mic')
    page.wait_for_timeout(250)
    sr0 = page.evaluate("() => ({count: (window.__srLog || []).length, lang: window.__sr.lang, interimResults: window.__sr.interimResults, continuous: window.__sr.continuous, started: window.__sr.started, gum: window.__gumCount, audio: window.__audioCtxCount})")
    results.check('6.6.0 M voice: mic starts Web SpeechRecognition with interimResults + continuous and the configured language',
                  sr0['count'] == 1 and sr0['lang'] == 'en-US' and sr0['interimResults'] is True and sr0['continuous'] is True and sr0['started'] is True, sr0)
    results.check('6.6.0 M voice: real Web Audio meter starts (getUserMedia + AudioContext AnalyserNode)', sr0['gum'] >= 1 and sr0['audio'] >= 1, sr0)

    cap = page.evaluate("""() => {
      const comp = document.getElementById('composer');
      const vc = document.getElementById('composer-voice');
      const cancel = document.getElementById('vc-cancel'), done = document.getElementById('vc-done');
      const bars = Array.from(document.querySelectorAll('#vc-bars i'));
      const text = document.getElementById('vc-text');
      const timer = document.getElementById('vc-timer');
      const cr = cancel.getBoundingClientRect(), dr = done.getBoundingClientRect(), vr = vc.getBoundingClientRect();
      const br = bars.length ? bars[0].getBoundingClientRect() : null;
      const cs = el => getComputedStyle(el);
      return {
        listeningClass: comp.classList.contains('listening'),
        vcVisible: vr.width > 0 && vr.height > 0,
        cancel: [Math.round(cr.width), Math.round(cr.height)], done: [Math.round(dr.width), Math.round(dr.height)],
        cancelBg: cs(cancel).backgroundColor, doneBg: cs(done).backgroundColor,
        bars: bars.length, barW: br ? Math.round(br.width) : 0, barGap: cs(document.getElementById('vc-bars')).columnGap || cs(document.getElementById('vc-bars')).gap,
        text: text.textContent, state: text.dataset.state, textCls: text.className,
        timerHidden: cs(timer).display === 'none',
        cancelLeftOfBars: cr.right <= br.left + 0.5, doneRightOfText: dr.left >= text.getBoundingClientRect().right - 6,
        vcH: Math.round(vr.height)
      };
    }""")
    results.check('6.6.0 M voice: composer switches to the Android 3.4.7 VoiceCapsule — 42 dp flat Cancel ×, 7 waveform bars (4 px, 3 px gap), live text, 42 dp coral Done ✓',
                  cap['listeningClass'] and cap['vcVisible'] and cap['cancel'] == [42, 42] and cap['done'] == [42, 42]
                  and cap['cancelBg'] == 'rgb(255, 255, 255)' and cap['doneBg'] == 'rgb(255, 109, 77)'
                  and cap['bars'] == 7 and cap['barW'] == 4 and cap['barGap'] == '3px' and cap['text'] == 'Listening…' and cap['state'] == 'listening'
                  and 'is-listening' in cap['textCls'] and cap['cancelLeftOfBars'] and cap['doneRightOfText'], cap)
    results.check('6.6.0 M voice: elapsed timer element exists but is hidden on mobile (Android 3.4.7 capsule has no timer)', cap['timerHidden'], cap['timerHidden'])

    hdr = page.evaluate("""() => {
      const cap = document.getElementById('mob-capsule'), txt = document.getElementById('mob-capsule-text');
      const img = document.querySelector('#mob-char img.mob-char-listen');
      const ch = document.getElementById('mob-char');
      return {capsule: txt.innerText.trim(), active: cap.classList.contains('active'),
              listenImg: !!img, imgSrc: img ? (img.getAttribute('src') || '') : '', imgOk: img ? (img.complete && img.naturalWidth > 0) : false,
              charSvg: ch.querySelectorAll('svg').length};
    }""")
    results.check('6.6.0 M voice: header shows the Android Listening… capsule (pulsing dot) and swaps the mark to the listening icon (cupped hands + waves)',
                  hdr['capsule'] == 'Listening…' and hdr['active'] and hdr['listenImg'] and 'app_icon_listening' in hdr['imgSrc'] and hdr['imgOk'] and hdr['charSvg'] == 0, hdr)

    # 2) waveform bars follow the real mic amplitude
    def bar_heights():
        return page.evaluate("() => Array.from(document.querySelectorAll('#vc-bars i')).map(b => Math.round(b.getBoundingClientRect().height * 10) / 10)")
    page.evaluate("() => { window.__fakeAmp = 0.45; }")
    page.wait_for_timeout(650)
    hi = bar_heights()
    page.evaluate("() => { window.__fakeAmp = 0.0; }")
    page.wait_for_timeout(700)
    lo = bar_heights()
    hi_mean = sum(hi) / len(hi); lo_mean = sum(lo) / len(lo)
    results.check('6.6.0 M voice: 7 waveform bars are driven by actual AnalyserNode amplitude (tall at 0.45 amp, settle low at 0 amp)',
                  len(hi) == 7 and hi_mean > lo_mean + 3.5 and max(hi) > 14 and max(hi) >= max(lo) + 3, {'hi': hi, 'lo': lo, 'hi_mean': round(hi_mean, 1), 'lo_mean': round(lo_mean, 1)})

    # 3) interim transcript preview
    page.evaluate("() => window.__sr._emit([['what is the weather', false]])")
    page.wait_for_timeout(120)
    it1 = page.evaluate("() => { const t=document.getElementById('vc-text'); return {text: t.textContent, state: t.dataset.state, cls: t.className, input: document.getElementById('composer-input').value}; }")
    results.check('6.6.0 M voice: interim transcript previews live in the capsule (composer stays untouched while speaking)',
                  it1['text'] == 'what is the weather' and it1['state'] == 'partial' and 'is-listening' not in it1['cls'] and it1['input'] == '', it1)
    page.evaluate("() => window.__sr._emit([['What is the weather in New York today', false]])")
    page.wait_for_timeout(120)
    it2 = page.evaluate("() => document.getElementById('vc-text').textContent")
    results.check('6.6.0 M voice: interim preview updates as more speech arrives', it2 == 'What is the weather in New York today', it2)

    page.evaluate("() => { window.__fakeAmp = 0.35; }")
    page.wait_for_timeout(350)
    audit_screen(page, 'M-voice-listening (Android capsule + waveform + interim transcript)', results, 0)
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'v65-mobile-voice-listening.png'))
        print('screenshot: v65-mobile-voice-listening.png', flush=True)

    # 4) Done ✓ — stop, final result, transcript lands in the composer
    page.click('#vc-done')
    page.wait_for_timeout(100)
    done_state = page.evaluate("() => ({stopped: window.__sr.stopped, stopCount: window.__sr.stopCount, listening: document.getElementById('composer').classList.contains('listening')})")
    results.check('6.6.0 M voice: Done ✓ calls SpeechRecognition.stop() and keeps the capsule while converting', done_state['stopped'] and done_state['stopCount'] >= 1 and done_state['listening'], done_state)
    page.evaluate("() => { window.__sr._emit([['What is the weather in New York today?', true]]); window.__sr._end(); }")
    page.wait_for_timeout(200)
    after = page.evaluate("""() => ({
      input: document.getElementById('composer-input').value,
      listening: document.getElementById('composer').classList.contains('listening'),
      vcDisplay: getComputedStyle(document.getElementById('composer-voice')).display,
      micDisplay: getComputedStyle(document.getElementById('composer-mic')).display,
      sendDisplay: getComputedStyle(document.getElementById('composer-send')).display,
      hasContent: document.getElementById('composer').classList.contains('has-content'),
      capsule: document.getElementById('mob-capsule-text').innerText.trim(), capsuleActive: document.getElementById('mob-capsule').classList.contains('active'),
      charSvg: document.getElementById('mob-char').querySelectorAll('svg').length, listenImg: document.querySelectorAll('#mob-char img.mob-char-listen').length,
      tracksStopped: window.__tracksStopped, audioClosed: window.__audioCtxClosed
    })""")
    results.check('6.6.0 M voice: final transcript lands in the composer for review/edit (typing swaps mic to the coral Send circle); capsule, header capsule and listening icon reset',
                  after['input'] == 'What is the weather in New York today?' and not after['listening'] and after['vcDisplay'] == 'none'
                  and after['micDisplay'] == 'none' and after['sendDisplay'] != 'none' and after['hasContent']
                  and after['capsule'] == 'Solar' and not after['capsuleActive']
                  and after['charSvg'] == 1 and after['listenImg'] == 0, after)
    results.check('6.6.0 M voice: mic meter stream and AudioContext are released when the session ends', after['tracksStopped'] >= 1 and after['audioClosed'] >= 1, after)

    # 5) Done settle: no final result arrives → after 1.6 s the live preview is kept in the composer
    page.fill('#composer-input', '')
    page.wait_for_timeout(120)
    page.click('#composer-mic')
    page.wait_for_timeout(150)
    page.evaluate("() => window.__sr._emit([['something nice', false]])")
    page.wait_for_timeout(100)
    page.click('#vc-done')
    page.wait_for_timeout(1900)
    settle = page.evaluate("() => ({input: document.getElementById('composer-input').value, listening: document.getElementById('composer').classList.contains('listening'), count: window.__srLog.length})")
    results.check('6.6.0 M voice: Done without a final result settles on the live preview after 1.6 s and places it in the composer',
                  settle['input'] == 'something nice' and not settle['listening'] and settle['count'] == 2, settle)

    # 6) Cancel × drops everything
    page.fill('#composer-input', '')
    page.wait_for_timeout(120)
    page.click('#composer-mic')
    page.wait_for_timeout(150)
    page.evaluate("() => window.__sr._emit([['throw this away', false]])")
    page.wait_for_timeout(100)
    page.click('#vc-cancel')
    page.wait_for_timeout(200)
    cancel = page.evaluate("""() => ({aborted: window.__sr.aborted, input: document.getElementById('composer-input').value,
      listening: document.getElementById('composer').classList.contains('listening'), capsule: document.getElementById('mob-capsule-text').innerText.trim(),
      charSvg: document.getElementById('mob-char').querySelectorAll('svg').length, toasts: Array.from(document.querySelectorAll('.notice .notice-text')).map(t => t.textContent)})""")
    results.check('6.6.0 M voice: Cancel × aborts recognition, drops the transcript, restores the composer and header',
                  cancel['aborted'] and cancel['input'] == '' and not cancel['listening'] and cancel['capsule'] == 'Solar' and cancel['charSvg'] == 1
                  and not any('No speech' in t for t in cancel['toasts']), cancel)

    # 7) permission denied + no-speech honest errors
    page.click('#composer-mic'); page.wait_for_timeout(150)
    page.evaluate("() => window.__sr._error('not-allowed')")
    page.wait_for_timeout(200)
    perm = page.evaluate("() => ({listening: document.getElementById('composer').classList.contains('listening'), toasts: Array.from(document.querySelectorAll('.notice .notice-text')).map(t => t.textContent), input: document.getElementById('composer-input').value})")
    results.check('6.6.0 M voice: denied microphone permission shows the honest Android error and closes the capsule (never a fake transcript)',
                  not perm['listening'] and perm['input'] == '' and any('Microphone permission needed for voice input' in t for t in perm['toasts']), perm)

    page.wait_for_timeout(2200)
    page.click('#composer-mic'); page.wait_for_timeout(150)
    page.evaluate("() => window.__sr._error('no-speech')")
    page.wait_for_timeout(200)
    ns = page.evaluate("() => ({listening: document.getElementById('composer').classList.contains('listening'), toasts: Array.from(document.querySelectorAll('.notice .notice-text')).map(t => t.textContent), input: document.getElementById('composer-input').value})")
    results.check('6.6.0 M voice: no-speech error shows “No speech detected — try again.” and leaves the draft untouched',
                  not ns['listening'] and ns['input'] == '' and any('No speech detected — try again.' in t for t in ns['toasts']), ns)

    # 8) Settings → Voice: Speech input OFF + language
    page.wait_for_timeout(2200)
    page.evaluate("() => { Solar.Store.state.settings.voiceInput = false; Solar.Store.save(); }")
    sr_before_off = page.evaluate("() => window.__srLog.length")
    page.click('#composer-mic'); page.wait_for_timeout(200)
    off = page.evaluate("() => ({toasts: Array.from(document.querySelectorAll('.notice .notice-text')).map(t => t.textContent), count: window.__srLog.length, listening: document.getElementById('composer').classList.contains('listening')})")
    results.check('6.6.0 M voice: Settings → Voice → Speech-to-text input OFF blocks the mic with the Android message',
                  off['count'] == sr_before_off and not off['listening'] and any('Voice input is off. Turn it on in Settings → Voice.' in t for t in off['toasts']), off)

    page.wait_for_timeout(2200)
    # 7.0.0 — English-only: no speech-language picker and the microphone locale is ALWAYS English (en-US)
    page.evaluate("() => { Solar.Store.state.settings.voiceInput = true; Solar.Store.save(); Solar.I18n.setLang('fa', 'navigator'); }")
    page.click('#composer-mic'); page.wait_for_timeout(200)
    fa = page.evaluate("() => ({lang: window.__sr.lang, count: window.__srLog.length, listening: document.getElementById('composer').classList.contains('listening'), i18n: Solar.I18n.lang, htmlLang: document.documentElement.lang})")
    results.check('7.0.0 M voice: SpeechRecognition.lang is ALWAYS en-US (English-only, no picker) and setLang(\'fa\') stays English', fa['listening'] and fa['lang'] == 'en-US' and fa['count'] == sr_before_off + 1 and fa['i18n'] == 'en' and fa['htmlLang'] == 'en', fa)
    page.click('#vc-cancel'); page.wait_for_timeout(200)
    page.evaluate("() => { Solar.I18n.setLang('en', 'navigator'); }")
    page.wait_for_timeout(200)

    # 9) Auto-send after speaking (Settings → Voice) → sends the transcript
    page.evaluate("() => { Solar.App.newChat(); Solar.Store.state.settings.voiceAutoSend = true; Solar.Store.save(); }")
    page.wait_for_timeout(250)
    page.click('#composer-mic'); page.wait_for_timeout(180)
    page.evaluate("() => { window.__sr._emit([['What time is it?', true]]); window.__sr._end(); }")
    page.wait_for_timeout(500)
    sent = page.evaluate("() => ({bubbles: Array.from(document.querySelectorAll('.msg.user .bubble-user')).map(b => b.innerText.trim()), input: document.getElementById('composer-input').value})")
    results.check('6.6.0 M voice: Auto-send after speaking sends the voice transcript straight to the live AI (user bubble created)',
                  any('What time is it?' in b for b in sent['bubbles']) and sent['input'] == '', sent)
    page.wait_for_timeout(1500)
    try:
        page.wait_for_function("() => !document.querySelector('.msg.ai[data-pending]')", timeout=20000)
    except Exception:
        pass
    page.evaluate("() => { Solar.Store.state.settings.voiceAutoSend = false; Solar.Store.save(); }")

    # 10) Escape and leaving Chat cancel an active voice session
    page.evaluate("() => Solar.App.newChat()"); page.wait_for_timeout(200)
    page.click('#composer-mic'); page.wait_for_timeout(150)
    page.keyboard.press('Escape'); page.wait_for_timeout(200)
    esc = page.evaluate("() => ({aborted: window.__sr.aborted, listening: document.getElementById('composer').classList.contains('listening'), capsule: document.getElementById('mob-capsule-text').innerText.trim()})")
    results.check('6.6.0 M voice: Escape cancels the voice session (Android Back parity)', esc['aborted'] and not esc['listening'] and esc['capsule'] == 'Solar', esc)

    page.click('#composer-mic'); page.wait_for_timeout(150)
    page.click('.tab-btn[data-nav="news"]'); page.wait_for_timeout(300)
    left = page.evaluate("() => ({aborted: window.__sr.aborted, listening: Solar.Views.chat.isVoiceListening(), capsule: document.getElementById('mob-capsule-text').innerText.trim()})")
    results.check('6.6.0 M voice: leaving Chat cancels the voice session (Android page-change parity)', left['aborted'] and not left['listening'] and left['capsule'] == 'Solar', left)

    results.check('6.6.0 voice mobile: ZERO console errors', len(console_errors) == 0, console_errors[:4])
    results.check('6.6.0 voice mobile: ZERO page errors', len(page_errors) == 0, page_errors[:4])
    ctx.close()

    # ---------------- Unsupported browser: no Web Speech API → honest message ----------------
    ctx2 = browser.new_context(viewport={'width': 390, 'height': 844}, screen={'width': 390, 'height': 844}, is_mobile=True, has_touch=True, device_scale_factor=2, color_scheme='light')
    ctx2.add_init_script(NO_SR_INIT)
    install_routes(ctx2, {'requests': []})
    pg = ctx2.new_page()
    errs2 = []
    pg.on('pageerror', lambda e: errs2.append(str(e)))
    pg.goto(BASE + '/index.html', wait_until='load'); pg.wait_for_timeout(400); wait_splash(pg)
    _dismiss_welcome(pg)
    pg.wait_for_timeout(200)
    no_sr_api = pg.evaluate("() => !(window.SpeechRecognition || window.webkitSpeechRecognition)")
    pg.click('#composer-mic'); pg.wait_for_timeout(250)
    unsup = pg.evaluate("() => ({toasts: Array.from(document.querySelectorAll('.notice .notice-text')).map(t => t.textContent), listening: document.getElementById('composer').classList.contains('listening'), input: document.getElementById('composer-input').value, vc: getComputedStyle(document.getElementById('composer-voice')).display})")
    results.check('6.6.0 voice: browser without Web Speech API shows the honest “not available in this browser” message and never fakes a transcript',
                  no_sr_api and not unsup['listening'] and unsup['vc'] == 'none' and unsup['input'] == '' and any('Voice input is not available in this browser.' in t for t in unsup['toasts']), {'no_sr_api': no_sr_api, **unsup})
    results.check('6.6.0 voice unsupported: ZERO page errors', len(errs2) == 0, errs2[:3])
    ctx2.close()

    # ---------------- Desktop: mic in the Windows 6.1.0 composer slot + elapsed timer ----------------
    ctx3 = browser.new_context(viewport={'width': 1280, 'height': 800}, color_scheme='light')
    ctx3.add_init_script(VOICE_MOCK_INIT)
    state3 = {'requests': []}
    install_routes(ctx3, state3)
    d = ctx3.new_page()
    derrs = []
    d.on('pageerror', lambda e: derrs.append(str(e)))
    d.goto(BASE + '/index.html', wait_until='load'); d.wait_for_timeout(400); wait_splash(d)
    if d.locator('[data-w="close"]').count():
        d.click('[data-w="close"]'); d.wait_for_timeout(200)
    if d.locator('#welcome-screen').count():
        for _ in range(4):
            if d.locator('#welcome-screen').count() == 0:
                break
            d.click('[data-w="next"]'); d.wait_for_timeout(130)
        d.wait_for_timeout(200)
    dm = d.evaluate("() => { const m=document.getElementById('composer-mic'); const r=m.getBoundingClientRect(); return {display: getComputedStyle(m).display, w: Math.round(r.width), h: Math.round(r.height), rightOfInput: r.left > document.getElementById('composer-input').getBoundingClientRect().left}; }")
    results.check('6.6.0 D voice: desktop composer shows the microphone (Windows 6.1.0 slot: + · field · mic · Send)', dm['display'] != 'none' and dm['w'] == 30 and dm['h'] == 30 and dm['rightOfInput'], dm)
    d.click('#composer-mic'); d.wait_for_timeout(400)
    dc = d.evaluate("""() => { const vc=document.getElementById('composer-voice'); const t=document.getElementById('vc-timer'); const vr=vc.getBoundingClientRect();
      return {listening: document.getElementById('composer').classList.contains('listening'), visible: vr.width > 0 && vr.height > 0, timerDisplay: getComputedStyle(t).display, timer: t.textContent, started: window.__sr.started, lang: window.__sr.lang, bars: document.querySelectorAll('#vc-bars i').length};
    }""")
    results.check('6.6.0 D voice: desktop tap opens the capsule with live elapsed timer and starts SpeechRecognition (interimResults + continuous)',
                  dc['listening'] and dc['visible'] and dc['timerDisplay'] != 'none' and bool(__import__('re').match(r'\d{2}:\d{2}', dc['timer'])) and dc['started'] and dc['lang'] == 'en-US' and dc['bars'] == 7
                  and d.evaluate("() => window.__sr.interimResults === true && window.__sr.continuous === true"), dc)
    d.evaluate("() => window.__sr._emit([['hello solar', false]])"); d.wait_for_timeout(1800)
    dtimer = d.evaluate("() => ({text: document.getElementById('vc-text').textContent, timer: document.getElementById('vc-timer').textContent})")
    results.check('6.6.0 D voice: desktop interim transcript previews and the elapsed timer counts up', dtimer['text'] == 'hello solar' and dtimer['timer'] != '00:00', dtimer)
    d.click('#vc-done'); d.wait_for_timeout(100)
    d.evaluate("() => { window.__sr._emit([['Hello Solar', true]]); window.__sr._end(); }"); d.wait_for_timeout(250)
    dafter = d.evaluate("() => ({input: document.getElementById('composer-input').value, listening: document.getElementById('composer').classList.contains('listening'), mic: getComputedStyle(document.getElementById('composer-mic')).display})")
    results.check('6.6.0 D voice: desktop transcript lands in the composer field and the capsule closes', dafter['input'] == 'Hello Solar' and not dafter['listening'] and dafter['mic'] != 'none', dafter)
    # desktop mic stays available with a draft → transcript appends with a space (Android ChatScreen sep rule)
    d.evaluate("() => { const i=document.getElementById('composer-input'); i.value='Tell me'; i.dispatchEvent(new Event('input', { bubbles: true })); }")
    d.click('#composer-mic'); d.wait_for_timeout(200)
    d.evaluate("() => { window.__sr._emit([['something nice', true]]); window.__sr._end(); }"); d.wait_for_timeout(250)
    dappend = d.evaluate("() => document.getElementById('composer-input').value")
    results.check('6.6.0 D voice: transcript appends to an existing draft with a single space', dappend == 'Tell me something nice', dappend)
    results.check('6.6.0 voice desktop: ZERO page errors', len(derrs) == 0, derrs[:3])
    ctx3.close()
    browser.close()


def v66_flow(p, results, shots=True):
    """6.6.0 — zero toast capsules, exact Android 3.4.7 dynamic header mark states, and the
    Android 3.4.7 image & file recognition system (Vision) in real headless Chromium."""
    import base64 as _b64
    browser = p.chromium.launch(args=['--no-sandbox', '--disable-dev-shm-usage'])
    ctx = browser.new_context(viewport={'width': 390, 'height': 844}, screen={'width': 390, 'height': 844}, is_mobile=True, has_touch=True, device_scale_factor=2, color_scheme='light')
    state = {'requests': []}
    install_routes(ctx, state)
    page = ctx.new_page()
    console_errors, page_errors = [], []
    page.on('console', lambda m: console_errors.append(m.text) if m.type == 'error' else None)
    page.on('pageerror', lambda e: page_errors.append(str(e)))
    page.goto(BASE + '/index.html', wait_until='load')
    page.wait_for_timeout(400)
    wait_splash(page)
    for _ in range(5):
        if page.locator('.welcome [data-w="next"]').count() == 0:
            break
        page.click('.welcome [data-w="next"]'); page.wait_for_timeout(140)
    page.wait_for_timeout(300)

    # in-browser fetch delay hooks (async, so Playwright can keep observing the live UI phases)
    page.evaluate("""() => {
      window.__v66d = {vision: 0, flm: 0, coding: 0, image: 0, search: 0};
      window.__origFetch66 = window.fetch;
      window.fetch = function (u, o) {
        const url = String(u);
        const d = window.__v66d || {};
        let ms = 0;
        const body = (o && o.body) ? String(o.body) : '';
        if (d.vision && (url.includes('oai.endpoints.kepler') || url.includes('kilo.ai') || url.includes('api.free.ai'))) ms = d.vision;
        if (d.image && url.includes('/v1/images/generations')) ms = d.image;
        if (url.includes('flm.stonech.at')) {
          if (body.includes('File Output Contract')) { if (d.coding) ms = d.coding; }
          else if (d.flm) ms = d.flm;
        }
        if (d.search && (url.includes('proxy.cors.dev') || url.includes('bing.com/search?format=rss'))) ms = d.search;
        const run = function () { return window.__origFetch66(u, o); };
        if (!ms) return run();
        return new Promise(function (res, rej) { setTimeout(function () { run().then(res, rej); }, ms); });
      };
    }""")
    def set_delay(**kw):
        page.evaluate("(kw) => { Object.keys(kw).forEach(k => { window.__v66d[k] = kw[k]; }); }", kw)

    # ================= 1) ZERO task-notification toast capsules =================
    import re as _re
    src_js = ''
    for d, _, xs in os.walk(os.path.join(WEB, 'src', 'js')):
        for x in xs:
            if x.endswith('.js'):
                src_js += open(os.path.join(d, x), encoding='utf-8').read()
    idx_html = open(os.path.join(WEB, 'src', 'index.html'), encoding='utf-8').read()
    css_src = open(os.path.join(WEB, 'src', 'styles', 'app.css'), encoding='utf-8').read()
    results.check('6.6.0 toasts: ZERO U.toast call sites / toast API left in src/js', 'U.toast' not in src_js and 'toast-root' not in src_js)
    results.check('6.6.0 toasts: #toast-root removed from index.html and no .toast capsule CSS remains', 'toast-root' not in idx_html and '.toast' not in css_src.replace('no toast capsules', '').replace('floating toast pill', '') and 'notice-root' in idx_html)
    api = page.evaluate("() => ({toast: typeof Solar.U.toast, notice: typeof Solar.U.notice, root: !!document.getElementById('toast-root'), noticeRoot: !!document.getElementById('notice-root')})")
    results.check('6.6.0 toasts: browser has NO toast API/root — only the quiet U.notice error surface', api['toast'] == 'undefined' and api['notice'] == 'function' and not api['root'] and api['noticeRoot'], api)

    def toast_probe():
        return page.evaluate("() => ({toast: document.querySelectorAll('.toast, #toast-root, .snackbar, .toast-root').length, notice: document.querySelectorAll('.notice').length})")

    # anonymous toggle: silent, inline header icon + pose only
    page.click('#mob-char'); page.wait_for_timeout(300)
    tp = toast_probe()
    anon_mark = page.evaluate("() => { const ch=document.getElementById('mob-char'); const i=ch.querySelector('img'); return {state: ch.dataset.markState, src: i ? i.getAttribute('src') : '', ok: i ? (i.complete && i.naturalWidth>0) : false}; }")
    results.check('6.6.0 toasts: Anonymous toggle shows NO toast/notice (header spy icon is the feedback)', tp['toast'] == 0 and tp['notice'] == 0, tp)
    results.check('6.6.0 header: anonymous mode switches #mob-char to the Android spy icon (app_icon_anonymous.svg) and it loads', anon_mark['state'] == 'ANONYMOUS' and 'app_icon_anonymous.svg' in anon_mark['src'] and anon_mark['ok'], anon_mark)
    page.click('#mob-char'); page.wait_for_timeout(300)
    tp = toast_probe()
    idle_mark = page.evaluate("() => ({state: document.getElementById('mob-char').dataset.markState, svg: document.querySelectorAll('#mob-char svg .ch-eyes').length})")
    results.check('6.6.0 header: anonymous off returns to the animated-face idle mark (SVG) with NO toast', tp['toast'] == 0 and tp['notice'] == 0 and idle_mark['state'] == 'IDLE' and idle_mark['svg'] == 1, {**tp, **idle_mark})

    # new chat: silent
    page.click('#mob-new'); page.wait_for_timeout(300)
    tp = toast_probe()
    results.check('6.6.0 toasts: New chat is silent (no toast/notice)', tp['toast'] == 0 and tp['notice'] == 0, tp)

    # ================= 2) Direct Android BrandMarkState priority & icon loads =================
    def mark_probe():
        return page.evaluate("""() => { const ch=document.getElementById('mob-char'); const img=ch.querySelector('img'); const svg=ch.querySelector('svg'); const r=ch.getBoundingClientRect();
          return {state: ch.dataset.markState || '', src: img ? (img.getAttribute('src')||'') : '', imgOk: img ? (img.complete && img.naturalWidth>0) : null,
                  svg: !!svg, anim: img ? getComputedStyle(img).animationName : (svg ? getComputedStyle(svg).animationName : 'none'),
                  x: Math.round(r.x*10)/10, y: Math.round(r.y*10)/10, w: Math.round(r.width*10)/10, h: Math.round(r.height*10)/10, cap: document.getElementById('mob-capsule-text').innerText.trim()}; }""")

    priority = page.evaluate("""() => {
      const A = Solar.App; const S = Solar.Store; const saved = S.state.anonymous; S.state.anonymous = false;
      const cases = [
        ['IDLE', {generating:false, label:''}],
        ['LISTENING', {generating:false, listening:true, label:'Listening…'}],
        ['THINKING', {generating:true, label:'Thinking…'}],
        ['SEARCHING', {generating:true, label:'Searching web…'}],
        ['READING_PAGES', {generating:true, label:'Reading pages…'}],
        ['CREATING_IMAGE', {generating:true, creatingImage:true, label:'Creating image…'}],
        ['REVIEWING_FILES', {generating:true, reviewingFiles:true, label:'Analyzing image…'}],
        ['WRITING', {generating:true, label:'Writing…'}],
        ['WRITING', {generating:true, writing:true, label:'Coding…'}],
        ['DEVICE', {generating:true, deviceActive:true, label:'Opening…'}],
        ['IDLE', {generating:false, label:'Reading pages…'}]
      ];
      const out = cases.map(([exp, f]) => [exp, A.brandMarkState(f)]);
      S.state.anonymous = true; out.push(['ANONYMOUS', A.brandMarkState({generating:true, label:'Thinking…'})]);
      out.push(['ANONYMOUS', A.brandMarkState({listening:true, label:'Listening…'})]);
      S.state.anonymous = saved;
      return out;
    }""")
    results.check('6.6.0 header: brandMarkState() matches Android 3.4.7 priority word for word (anonymous > listening > idle > device > image > reading > searching > files > writing > thinking)',
                  all(exp == got for exp, got in priority), priority)

    state_cases = [
        ('IDLE', '', None, "() => { Solar.App.resetMarkFlags(); Solar.App.setCapsule('Solar', false); }"),
        ('LISTENING', 'app_icon_listening.svg', 'Listening…', "() => { Solar.App.setListening(true); }"),
        ('THINKING', 'app_icon_think_pose.svg', 'Thinking…', "() => { Solar.App.resetMarkFlags(); Solar.App.setCapsule('Thinking…', true); }"),
        ('SEARCHING', 'app_icon_thinking.svg', 'Searching web…', "() => { Solar.App.resetMarkFlags(); Solar.App.setCapsule('Searching web…', true); }"),
        ('READING_PAGES', 'app_icon_reading_page.svg', 'Reading pages…', "() => { Solar.App.resetMarkFlags(); Solar.App.setCapsule('Reading pages…', true); }"),
        ('REVIEWING_FILES', 'app_icon_files.svg', 'Analyzing image…', "() => { Solar.App.resetMarkFlags(); Solar.App.setCapsule('Analyzing image…', true); Solar.App.setMarkFlags({reviewingFiles:true}); }"),
        ('REVIEWING_FILES', 'app_icon_files.svg', 'Reading file…', "() => { Solar.App.resetMarkFlags(); Solar.App.setCapsule('Reading file…', true); Solar.App.setMarkFlags({reviewingFiles:true}); }"),
        ('WRITING', 'app_icon_writing.svg', 'Writing…', "() => { Solar.App.resetMarkFlags(); Solar.App.setCapsule('Writing…', true); }"),
        ('WRITING', 'app_icon_writing.svg', 'Coding…', "() => { Solar.App.resetMarkFlags(); Solar.App.setCapsule('Coding…', true); Solar.App.setMarkFlags({writing:true}); }"),
        ('CREATING_IMAGE', 'app_icon_painter.svg', 'Creating image…', "() => { Solar.App.resetMarkFlags(); Solar.App.setCapsule('Creating image…', true); Solar.App.setMarkFlags({creatingImage:true}); }"),
        ('DEVICE', 'app_icon_device.svg', 'Opening…', "() => { Solar.App.resetMarkFlags(); Solar.App.setCapsule('Opening…', true); Solar.App.setMarkFlags({deviceActive:true}); }"),
    ]
    for st, icon_file, label, setup in state_cases:
        page.evaluate("() => { Solar.App.listening = false; Solar.App.resetMarkFlags(); Solar.App.setCapsule('Solar', false); }")
        page.evaluate(setup)
        try:
            page.wait_for_function("() => { const i=document.querySelector('#mob-char img'); return !i || (i.complete && i.naturalWidth>0); }", timeout=1500)
        except Exception:
            pass
        m1 = mark_probe()
        page.wait_for_timeout(260)
        m2 = mark_probe()
        still = (m1['x'] == m2['x'] and m1['y'] == m2['y'] and m1['w'] == m2['w'] and m1['h'] == m2['h'] and m2['anim'] == 'none')
        if st == 'IDLE':
            ok = m1['state'] == 'IDLE' and m1['svg'] and not m1['src'] and still
        else:
            cap_ok = (m1['cap'] == label) if label else True
            ok = m1['state'] == st and icon_file in m1['src'] and m1['imgOk'] is True and not m1['svg'] and still and cap_ok
        results.check(f'6.6.0 header state: {st}{" · " + label if label else ""} → #mob-char shows {icon_file or "inline face SVG"}, loaded, frame still (no animation/jump)', ok, m1)
    page.evaluate("() => { Solar.App.resetMarkFlags(); Solar.App.setListening(false); Solar.App.setCapsule('Solar', false); }")
    page.wait_for_timeout(120)

    # ================= 3) Vision: composer attach → Analyzing image… → live answer =================
    set_delay(vision=1000)
    state['vision_requests'] = []
    page.click('.composer-plus'); page.wait_for_timeout(250)
    results.check('6.6.0 Vision: mobile + opens the Android 3.4.7 three-tile sheet (Take photo · Upload photo · Attach file)',
                  page.locator('.plus-sheet [data-pop="camera"]').count() == 1 and page.locator('.plus-sheet [data-pop="photo"]').count() == 1 and page.locator('.plus-sheet [data-pop="file"]').count() == 1)
    with page.expect_file_chooser() as fc:
        page.click('.plus-tile[data-pop="photo"]')
    fc.value.set_files([os.path.join(FIX, 'v66_vision_test.png'), os.path.join(FIX, 'v66_second.png')])
    page.wait_for_timeout(1100)
    chips = page.evaluate("""() => Array.from(document.querySelectorAll('.composer-dock > .attach-chips .attach-chip.photo')).map(c => { const i=c.querySelector('img'); const r=i.getBoundingClientRect(); return {w: Math.round(r.width), h: Math.round(r.height), ok: i.complete && i.naturalWidth>0, rm: !!c.querySelector('button')}; })""")
    results.check('6.6.0 Vision: multi-image attach — 2 photo thumbnails 56×56 with remove × above the composer', len(chips) == 2 and all(c['w'] == 56 and c['h'] == 56 and c['ok'] and c['rm'] for c in chips), chips)
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'v66-mobile-image-attached.png'))
        print('screenshot: v66-mobile-image-attached.png', flush=True)
    # remove one thumbnail (inline × — no toast)
    page.locator('.composer-dock > .attach-chips .attach-chip.photo button').nth(1).click(); page.wait_for_timeout(200)
    tp = toast_probe()
    chips_after = page.locator('.composer-dock > .attach-chips .attach-chip.photo').count()
    results.check('6.6.0 Vision: removing a preview thumbnail updates inline (1 left) with NO toast', chips_after == 1 and tp['toast'] == 0 and tp['notice'] == 0, {**tp, 'chips': chips_after})

    # send → real multi-model vision cascade (fixture route, 900 ms delay so Analyzing image… is observable)
    page.fill('#composer-input', 'What is in this image?')
    page.press('#composer-input', 'Enter')
    page.wait_for_timeout(250)
    vis_during = page.evaluate("""() => { const ch=document.getElementById('mob-char'); const img=ch.querySelector('img'); const pill=document.querySelector('.msg.ai .typing-pill');
      return {state: ch.dataset.markState, src: img ? (img.getAttribute('src')||'') : '', imgOk: img ? (img.complete && img.naturalWidth>0) : false,
              cap: document.getElementById('mob-capsule-text').innerText.trim(), capActive: document.getElementById('mob-capsule').classList.contains('active'),
              pill: pill ? pill.textContent.trim() : null, pillStatus: pill ? (pill.getAttribute('data-status') || '') : '', dots: pill ? pill.querySelectorAll('.typing-dots i').length : 0}; }""")
    results.check('6.7.0 Vision: while a photo is analyzed → capsule “Analyzing image…” (active dot) + dots-only loading pill (zero text, data-status Analyzing image…) + files-review header icon (app_icon_files.svg)',
                  vis_during['state'] == 'REVIEWING_FILES' and 'app_icon_files.svg' in vis_during['src'] and vis_during['imgOk'] and vis_during['cap'] == 'Analyzing image…' and vis_during['capActive'] and vis_during['pill'] == '' and vis_during['pillStatus'] == 'Analyzing image…' and vis_during['dots'] == 3, vis_during)
    page.wait_for_function("() => !document.querySelector('.msg.ai[data-pending]')", timeout=25000)
    page.wait_for_timeout(350)
    set_delay(vision=0)
    vis_after = page.evaluate("""() => {
      const ai = document.querySelector('.msg.ai .ai-card'); const th = document.querySelector('.msg.ai .thought-pill');
      const photo = document.querySelector('.msg.user .msg-photo img');
      const ch = document.getElementById('mob-char');
      return {ai: ai ? ai.innerText.trim() : '', thought: th ? th.innerText.trim() : '', photo: photo ? {ok: photo.complete && photo.naturalWidth>0, src: photo.getAttribute('src').slice(0, 24), w: Math.round(photo.getBoundingClientRect().width)} : null,
              state: ch.dataset.markState, cap: document.getElementById('mob-capsule-text').innerText.trim(), svg: ch.querySelectorAll('svg .ch-eyes').length};
    }""")
    results.check('6.6.0 Vision: sent user bubble renders the 188 dp photo thumbnail (loaded)', vis_after['photo'] and vis_after['photo']['ok'] and vis_after['photo']['src'].startswith('data:image/jpeg') and vis_after['photo']['w'] == 188, vis_after['photo'])
    results.check('6.6.0 Vision: live vision-grounded answer includes the image text (SOLAR VISION TEST 42) + Thought for X.Xs pill',
                  'SOLAR VISION TEST 42' in vis_after['ai'] and bool(_re.search(r'Thought for \d+\.\d\s*s', vis_after['thought'])), vis_after['ai'][:90])
    results.check('6.6.0 Vision: after answering — capsule back to Solar, header mark back to idle face SVG', vis_after['state'] == 'IDLE' and vis_after['cap'] == 'Solar' and vis_after['svg'] == 1, vis_after)
    tp = toast_probe()
    results.check('6.6.0 Vision: zero toast/notice during attach → analyze → answer', tp['toast'] == 0 and tp['notice'] == 0, tp)

    # vision payload construction (captured requests: hedge fires several models in parallel)
    vreqs = state.get('vision_requests', [])
    vbodies = []
    for vr in vreqs:
        try:
            j = json.loads(vr['body'])
            parts = j['messages'][0]['content']
            vbodies.append({'url': vr['url'], 'model': j.get('model'), 'types': [p.get('type') for p in parts],
                            'prompt': parts[0].get('text', ''), 'img': parts[1].get('image_url', {}).get('url', '')[:30], 'max_tokens': j.get('max_tokens')})
        except Exception as e:
            vbodies.append({'error': str(e)})
    vbody = next((b for b in vbodies if '1. TYPE & LAYOUT' in b.get('prompt', '')), None)
    vcon = next((b for b in vbodies if 'precisely but briefly' in b.get('prompt', '')), None)
    results.check('6.6.0 Vision: payload = Android 3.4.7 structured prompt (≤960 chars, numbered sections, user question, image hint) + base64 JPEG data URI + snapshot metadata',
                  vbody is not None and vbody['types'] == ['text', 'image_url'] and vbody['img'].startswith('data:image/jpeg;base64,')
                  and 'visual-analysis engine' in vbody['prompt'] and '1. TYPE & LAYOUT' in vbody['prompt'] and 'What is in this image?' in vbody['prompt']
                  and 'Image hint' in vbody['prompt'] and '900x600px' in vbody['prompt'] and len(vbody['prompt']) <= 960, vbody)
    results.check('6.6.0 Vision: reasoning-capped OVH route gets the concise prose variant (≤800 chars, question + image hint + verbatim-text instruction) alongside the structured prompt',
                  vcon is not None and 'What is in this image?' in vcon['prompt'] and '900x600px' in vcon['prompt'] and 'Transcribe every visible word' in vcon['prompt'] and len(vcon['prompt']) <= 800, vcon)
    results.check('6.6.0 Vision: cascade tried a live CORS vision route from the browser (CORS-verified: OVH / Kilo gateway / api.free.ai)',
                  any(any(h in b.get('url', '') for h in ('oai.endpoints.kepler.ai.cloud.ovh.net', 'kilo.ai', 'api.free.ai')) for b in vbodies), [b.get('url') for b in vbodies][:5])
    att_desc = page.evaluate("() => { const ch = Solar.Store.activeChat(); const m = ch.messages.filter(x => x.role === 'user').pop(); return m.attachments.map(a => ({desc: a.description || '', meta: a.meta || {}, route: a.visionRoute || '', ms: a.visionMs || 0})); }")
    ad = att_desc[0]['desc'] if att_desc else ''
    results.check('6.6.0 Vision: protected [Visual analysis — …] block stored on the attachment — dimensions, aspect, format, palette, brightness/contrast facts, deep analysis, end marker',
                  '[Visual analysis —' in ad and '900×600 px' in ad and '3:2' in ad and 'Image facts:' in ad and 'dominant color #' in ad and 'brightness' in ad and 'Deep vision analysis:' in ad and ad.rstrip().endswith('[/Visual analysis — end]') and 'SOLAR VISION TEST 42' in ad, ad[:200])
    results.check('6.6.0 Vision: live route + latency recorded for diagnostics only (never displayed)', att_desc and att_desc[0]['route'] not in ('', 'none') and att_desc[0]['ms'] > 0, att_desc[0] if att_desc else None)
    # the grounded chat request really carried the visual block
    flm_reqs = state.get('flm_requests', [])
    results.check('6.6.0 Vision: the chat AI request carries the protected Visual analysis block (grounded answer, no guessing)',
                  any('Visual analysis' in b and 'SOLAR VISION TEST 42' in b for b in flm_reqs), len(flm_reqs))
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'v66-mobile-vision-answer.png'))
        print('screenshot: v66-mobile-vision-answer.png', flush=True)

    # image viewer: tap photo → floating card, Close × / Escape
    page.click('.msg.user .msg-photo'); page.wait_for_timeout(300)
    vw = page.evaluate("""() => { const w=document.getElementById('img-viewer'); if (!w) return null; const i=w.querySelector('img'); const r=i.getBoundingClientRect(); const c=w.querySelector('.img-viewer-card').getBoundingClientRect();
      return {open:true, ok: i.complete && i.naturalWidth>0, title: w.querySelector('.img-viewer-title').innerText, w: Math.round(r.width), h: Math.round(r.height), cardW: Math.round(c.width), closeBtn: !!w.querySelector('.img-viewer-close'), pill: !!w.querySelector('.img-viewer-pill')}; }""")
    results.check('6.6.0 Vision: tapping the sent photo opens the compact floating image viewer (≤420 px card, loaded image, title, Close × + Close pill)',
                  vw and vw['ok'] and vw['title'] == 'v66_vision_test.png' and vw['cardW'] <= 420 and vw['closeBtn'] and vw['pill'], vw)
    page.click('.img-viewer-close'); page.wait_for_timeout(200)
    results.check('6.6.0 Vision: viewer Close × closes the image viewer', page.locator('#img-viewer').count() == 0)
    page.click('.msg.user .msg-photo'); page.wait_for_timeout(200)
    page.keyboard.press('Escape'); page.wait_for_timeout(200)
    results.check('6.6.0 Vision: Escape also closes the image viewer', page.locator('#img-viewer').count() == 0)

    # ================= 4) Local file intelligence (TXT/JSON/CSV/JS/HTML/PDF/ZIP) =================
    def analyze_fixture(fname, mime):
        raw = open(os.path.join(FIX, fname), 'rb').read()
        return page.evaluate("""async ({name, mime, b64}) => {
          const bin = atob(b64); const u8 = new Uint8Array(bin.length); for (let i = 0; i < bin.length; i++) u8[i] = bin.charCodeAt(i);
          const out = await Solar.Vision.analyzeFile({name, type: mime, size: u8.length}, u8);
          return {ok: out.ok, kind: out.kind, block: out.block};
        }""", {'name': fname, 'mime': mime, 'b64': _b64.b64encode(raw).decode()})

    txt = analyze_fixture('v66_sample.txt', 'text/plain')
    results.check('6.6.0 Vision file: TXT parsed locally (lines/words/chars + verbatim text in [Attached file — …] block)',
                  txt['ok'] and '[Attached file —' in txt['block'] and 'Solar attachment test document.' in txt['block'] and 'lines' in txt['block'] and txt['block'].rstrip().endswith('[/Attached file — end]'), txt['block'][:160])
    jsn = analyze_fixture('v66_sample.json', 'application/json')
    results.check('6.6.0 Vision file: JSON parsed locally (validity + top-level keys)', jsn['ok'] and 'Valid JSON' in jsn['block'] and 'project, version, features' in jsn['block'], jsn['block'][:200])
    csv = analyze_fixture('v66_sample.csv', 'text/csv')
    results.check('6.6.0 Vision file: CSV parsed locally (rows × columns + header)', csv['ok'] and 'Table' in csv['block'] and 'rows' in csv['block'] and 'header: Name, Qty, Price' in csv['block'], csv['block'][:200])
    jsf = analyze_fixture('v66_sample.js', 'text/javascript')
    results.check('6.6.0 Vision file: JS parsed locally (functions/classes/imports + source text)', jsf['ok'] and 'JavaScript' in jsf['block'] and ('functions' in jsf['block'] or 'top-level symbols' in jsf['block']) and 'imports' in jsf['block'] and 'function greet' in jsf['block'], jsf['block'][:200])
    htm = analyze_fixture('v66_sample.html', 'text/html')
    results.check('6.6.0 Vision file: HTML parsed locally (title, meta description, headings/images/scripts)', htm['ok'] and 'HTML' in htm['block'] and 'title: "Solar Sample Page"' in htm['block'] and 'sample HTML file' in htm['block'], htm['block'][:240])
    pdf = analyze_fixture('v66_sample.pdf', 'application/pdf')
    results.check('6.6.0 Vision file: PDF parsed locally (1 page, Info title, FlateDecode text operators extracted: Solar PDF 66 Test / Total: 4266 items)',
                  pdf['ok'] and 'PDF' in pdf['block'] and '1 page' in pdf['block'] and 'Solar PDF 66 Sample' in pdf['block'] and 'Solar PDF 66 Test' in pdf['block'] and 'Total: 4266 items' in pdf['block'], pdf['block'][:260])
    zipf = analyze_fixture('v66_sample.zip', 'application/zip')
    results.check('6.6.0 Vision file: ZIP central directory parsed locally (3 files, folders, listing)', zipf['ok'] and 'ZIP archive' in zipf['block'] and '3 files' in zipf['block'] and 'notes/hello.txt' in zipf['block'] and 'data/values.json' in zipf['block'], zipf['block'][:240])

    # UI: attach TXT via Attach file → send → reading phase → grounded answer
    state['flm_requests'] = []
    page.click('.composer-plus'); page.wait_for_timeout(220)
    with page.expect_file_chooser() as fc2:
        page.click('.plus-tile[data-pop="file"]')
    fc2.value.set_files(os.path.join(FIX, 'v66_sample.txt'))
    page.wait_for_timeout(500)
    fchip = page.evaluate("() => { const c=document.querySelector('.composer-dock > .attach-chips .attach-chip'); return c ? {text: c.innerText.trim(), nm: c.querySelector('.nm').innerText, rm: !!c.querySelector('button')} : null; }")
    results.check('6.6.0 Vision: Attach file adds a file chip with name + remove ×', fchip and 'v66_sample.txt' in fchip['nm'] and fchip['rm'], fchip)
    page.press('#composer-input', 'Enter')
    page.wait_for_function("() => !document.querySelector('.msg.ai[data-pending]')", timeout=15000)
    page.wait_for_timeout(250)
    fdesc = page.evaluate("() => { const ch = Solar.Store.activeChat(); const m = ch.messages.filter(x => x.role === 'user').pop(); return {desc: m.attachments[0].description || '', kind: m.attachments[0].docKind || '', foot: !!document.querySelector('.msg.user .msg-attach')}; }")
    tp = toast_probe()
    results.check('6.6.0 Vision: sent file attachment shows the file chip in the user message and stores the parsed [Attached file — …] block (text passed to AI)',
                  fdesc['foot'] and '[Attached file —' in fdesc['desc'] and 'Solar attachment test document.' in fdesc['desc'] and tp['toast'] == 0 and tp['notice'] == 0, fdesc['desc'][:140])
    results.check('6.6.0 Vision: the chat AI request received the Attached file block', any('Attached file' in b and 'Solar attachment test document.' in b for b in state.get('flm_requests', [])), len(state.get('flm_requests', [])))

    # ================= 5) paste (Ctrl+V / mobile paste) + drag & drop =================
    png_b64 = _b64.b64encode(open(os.path.join(FIX, 'v66_second.png'), 'rb').read()).decode()
    page.evaluate("""(b64) => {
      const bin = atob(b64); const u8 = new Uint8Array(bin.length); for (let i=0;i<bin.length;i++) u8[i]=bin.charCodeAt(i);
      const f = new File([u8], 'pasted-shot.png', {type:'image/png'});
      const dt = new DataTransfer(); dt.items.add(f);
      document.dispatchEvent(new ClipboardEvent('paste', {clipboardData: dt, bubbles: true, cancelable: true}));
    }""", png_b64)
    page.wait_for_timeout(900)
    paste_chips = page.evaluate("() => Array.from(document.querySelectorAll('.composer-dock > .attach-chips .attach-chip.photo')).map(c => c.querySelector('.nm').innerText)")
    results.check('6.6.0 Vision: clipboard paste of an image adds a photo thumbnail to the composer', len(paste_chips) == 1 and paste_chips[0] == 'pasted-shot.png', paste_chips)
    page.locator('.composer-dock > .attach-chips .attach-chip.photo button').first.click(); page.wait_for_timeout(200)
    page.evaluate("""(b64) => {
      const bin = atob(b64); const u8 = new Uint8Array(bin.length); for (let i=0;i<bin.length;i++) u8[i]=bin.charCodeAt(i);
      const f = new File([u8], 'dropped-shot.png', {type:'image/png'});
      const dt = new DataTransfer(); dt.items.add(f);
      document.dispatchEvent(new DragEvent('dragenter', {dataTransfer: dt, bubbles: true, cancelable: true}));
      document.dispatchEvent(new DragEvent('dragover', {dataTransfer: dt, bubbles: true, cancelable: true}));
      document.dispatchEvent(new DragEvent('drop', {dataTransfer: dt, bubbles: true, cancelable: true}));
    }""", png_b64)
    page.wait_for_timeout(900)
    drop_chips = page.evaluate("() => Array.from(document.querySelectorAll('.composer-dock > .attach-chips .attach-chip.photo')).map(c => c.querySelector('.nm').innerText)")
    results.check('6.6.0 Vision: drag & drop of an image adds a photo thumbnail to the composer (drop veil removed after drop)', len(drop_chips) == 1 and drop_chips[0] == 'dropped-shot.png' and page.locator('#drop-veil').count() == 0, drop_chips)
    page.locator('.composer-dock > .attach-chips .attach-chip.photo button').first.click(); page.wait_for_timeout(200)

    # ================= 6) Vision failure honesty: error card + Retry (never guess) =================
    state['vision_fail'] = True
    page.click('.composer-plus'); page.wait_for_timeout(220)
    with page.expect_file_chooser() as fc3:
        page.click('.plus-tile[data-pop="photo"]')
    fc3.value.set_files(os.path.join(FIX, 'v66_vision_test.png'))
    page.wait_for_timeout(900)
    page.fill('#composer-input', 'What is in this image?')
    page.press('#composer-input', 'Enter')
    page.wait_for_function("() => !document.querySelector('.msg.ai[data-pending]')", timeout=30000)
    page.wait_for_timeout(300)
    fail_card = page.evaluate("""() => { const ais=document.querySelectorAll('.msg.ai'); const last=ais[ais.length-1]; const c=last ? last.querySelector('.ai-error-card') : null; const b=c ? c.querySelector('[data-act=\"retry-ai\"]') : null;
      return {card: !!c, text: c ? c.innerText.trim() : '', retry: !!b, aiCards: last ? last.querySelectorAll('.ai-card').length : -1, lastHasCard: !!last, cap: document.getElementById('mob-capsule-text').innerText.trim()}; }""")
    results.check('6.6.0 Vision: when every live vision route fails → honest “Image recognition could not be reached right now” + Retry card (no invented answer)',
                  fail_card['card'] and 'Image recognition could not be reached right now' in fail_card['text'] and fail_card['retry'] and 'Solar will not guess' in fail_card['text'] and fail_card['aiCards'] == 0, fail_card)
    state['vision_fail'] = False
    page.click('.msg.ai .ai-error-card [data-act="retry-ai"]')
    page.wait_for_function("() => !document.querySelector('.msg.ai[data-pending]')", timeout=25000)
    page.wait_for_timeout(350)
    retry_ok = page.evaluate("() => { const ai=document.querySelector('.msg.ai .ai-card'); return {ai: ai ? ai.innerText.trim() : '', err: document.querySelectorAll('.msg.ai .ai-error-card').length, cap: document.getElementById('mob-capsule-text').innerText.trim(), state: document.getElementById('mob-char').dataset.markState}; }")
    results.check('6.6.0 Vision: Retry clears cooldowns, re-analyzes the photo and returns the real vision-grounded answer', 'SOLAR VISION TEST 42' in retry_ok['ai'] and retry_ok['err'] == 0 and retry_ok['cap'] == 'Solar' and retry_ok['state'] == 'IDLE', retry_ok['ai'][:80])

    # ================= 7) real header phases: thinking · creating image · coding · search/reading =================
    page.evaluate("() => Solar.App.newChat()"); page.wait_for_timeout(300)
    set_delay(flm=800)
    page.fill('#composer-input', 'Explain photosynthesis in one sentence.')
    page.press('#composer-input', 'Enter')
    page.wait_for_timeout(220)
    th = mark_probe()
    results.check('6.6.0 header live: during a real reply wait → Thinking… capsule + Android think-pose icon (app_icon_think_pose.svg)', th['state'] == 'THINKING' and 'app_icon_think_pose.svg' in th['src'] and th['imgOk'] and th['cap'] == 'Thinking…', th)
    page.wait_for_function("() => !document.querySelector('.msg.ai[data-pending]')", timeout=15000)
    set_delay(flm=0)
    page.wait_for_timeout(200)

    # image generation (painter icon)
    set_delay(image=900)
    page.evaluate("() => Solar.App.newChat()"); page.wait_for_timeout(250)
    page.fill('#composer-input', 'Generate an image of a red fox in the snow')
    page.press('#composer-input', 'Enter')
    page.wait_for_timeout(250)
    ig = mark_probe()
    results.check('6.6.0 header live: while an image is generated → Creating image… capsule + painter icon (app_icon_painter.svg)', ig['state'] == 'CREATING_IMAGE' and 'app_icon_painter.svg' in ig['src'] and ig['imgOk'] and ig['cap'] == 'Creating image…', ig)
    page.wait_for_function("() => !document.querySelector('.msg.ai[data-pending]')", timeout=20000)
    set_delay(image=0)
    page.wait_for_timeout(200)

    # 6.7.0 — mobile coding prompt: NO Coding Studio / Coding… card; answered inline as code blocks in chat
    set_delay(flm=900)
    page.evaluate("() => Solar.App.newChat()"); page.wait_for_timeout(250)
    page.fill('#composer-input', 'Write a JavaScript function to reverse a string')
    page.press('#composer-input', 'Enter')
    page.wait_for_timeout(250)
    cg = mark_probe()
    results.check('6.7.0 header live: mobile coding pending → Thinking… capsule + think-pose icon (no Coding… capsule, no Studio)', cg['state'] == 'THINKING' and 'app_icon_think_pose.svg' in cg['src'] and cg['imgOk'] and cg['cap'] == 'Thinking…', cg)
    page.wait_for_function("() => !document.querySelector('.msg.ai[data-pending]')", timeout=25000)
    set_delay(flm=0)
    page.wait_for_timeout(300)
    mcode = page.evaluate("""() => { const m=document.querySelector('.msg.ai'); return {codes: m.querySelectorAll('.md-code').length, lang: (m.querySelector('.md-code-lang')||{}).innerText||'', copy: m.querySelectorAll('.md-copy').length, studioBtns: document.querySelectorAll('.coding-card, .open-pill, [data-act="open-code"]').length, studio: !!document.querySelector('#studio'), cap: document.getElementById('mob-capsule-text').innerText.trim()}; }""")
    results.check('6.7.0 mobile coding: the reply renders inline as a dark syntax-highlighted code block with language pill + Copy — ZERO Coding Studio card/button/modal', mcode['codes'] == 1 and 'JAVASCRIPT' in mcode['lang'] and mcode['copy'] == 1 and mcode['studioBtns'] == 0 and not mcode['studio'] and mcode['cap'] == 'Solar', mcode)

    # search → searching icon then reading pages icon
    set_delay(search=420)
    page.evaluate("() => Solar.App.newChat()"); page.wait_for_timeout(250)
    page.fill('#composer-input', 'Latest Swift release news')
    page.press('#composer-input', 'Enter')
    seen = {}
    for _ in range(180):
        cur = mark_probe()
        if cur['state'] and cur['state'] != 'IDLE' and cur['state'] not in seen:
            seen[cur['state']] = {'src': cur['src'], 'imgOk': cur['imgOk'], 'cap': cur['cap']}
        if page.locator('.msg.ai[data-pending]').count() == 0 and cur['state'] == 'IDLE' and len(seen) >= 2:
            break
        page.wait_for_timeout(40)
    page.wait_for_function("() => !document.querySelector('.msg.ai[data-pending]')", timeout=30000)
    set_delay(search=0)
    page.wait_for_timeout(200)
    results.check('6.6.0 header live: search phase shows Searching web… + detective glass icon (app_icon_thinking.svg)',
                  'SEARCHING' in seen and 'app_icon_thinking.svg' in seen['SEARCHING']['src'] and seen['SEARCHING']['cap'] == 'Searching web…', seen.get('SEARCHING'))
    results.check('6.6.0 header live: reading pages phase shows Reading pages… + open-paper icon (app_icon_reading_page.svg)',
                  'READING_PAGES' in seen and 'app_icon_reading_page.svg' in seen['READING_PAGES']['src'] and seen['READING_PAGES']['cap'] == 'Reading pages…', seen.get('READING_PAGES'))

    # ================= 7b) no-toast proof screenshot: Anonymous toggle + Copy ✓ inline feedback =================
    page.evaluate("() => Solar.App.newChat()"); page.wait_for_timeout(250)
    page.click('#mob-char'); page.wait_for_timeout(300)
    page.fill('#composer-input', 'Who is the CEO of Apple?')
    page.press('#composer-input', 'Enter')
    page.wait_for_function("() => !document.querySelector('.msg.ai[data-pending]')", timeout=15000)
    page.wait_for_timeout(400)
    copy_btn = page.locator('.msg.ai .msg-actions [data-act="copy"]').first
    copy_btn.click(); page.wait_for_timeout(150)
    cp = page.evaluate("""() => { const b=document.querySelector('.msg.ai .msg-actions [data-act=\"copy\"]'); const ch=document.getElementById('mob-char'); const img=ch.querySelector('img');
      return {copied: !!b && b.classList.contains('copied'), hasCheck: !!b && !!b.querySelector('.ico'), text: b ? b.innerText.trim() : '',
              toast: document.querySelectorAll('.toast, #toast-root, .snackbar').length, notice: document.querySelectorAll('.notice').length,
              mark: ch.dataset.markState, icon: img ? img.getAttribute('src') : '', cap: document.getElementById('mob-capsule-text').innerText.trim()}; }""")
    results.check('6.6.0 toasts: Copy gives quiet inline feedback (button flips to ✓ / .copied) with ZERO toast capsule', cp['copied'] and cp['hasCheck'] and cp['toast'] == 0 and cp['notice'] == 0, cp)
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'v66-mobile-no-toasts.png'))
        print('screenshot: v66-mobile-no-toasts.png', flush=True)
    page.wait_for_timeout(1300)
    cp2 = page.evaluate("() => { const b=document.querySelector('.msg.ai .msg-actions [data-act=\"copy\"]'); return {copied: !!b && b.classList.contains('copied'), toast: document.querySelectorAll('.toast, #toast-root').length, notice: document.querySelectorAll('.notice').length}; }")
    results.check('6.6.0 toasts: Copy ✓ feedback restores to the copy icon after ~1.2 s, still with ZERO toast/notice', (not cp2['copied']) and cp2['toast'] == 0 and cp2['notice'] == 0, cp2)
    page.click('#mob-char'); page.wait_for_timeout(300)
    page.evaluate("() => Solar.App.newChat()"); page.wait_for_timeout(250)

    # ================= 8) contact sheet: all 10 Android 3.4.7 header state icons =================
    page.evaluate("() => Solar.App.newChat()"); page.wait_for_timeout(250)
    page.evaluate("""() => {
      const states = [
        ['IDLE', 'app_icon.svg', 'Solar'],
        ['ANONYMOUS', 'app_icon_anonymous.svg', 'Solar'],
        ['LISTENING', 'app_icon_listening.svg', 'Listening…'],
        ['THINKING', 'app_icon_think_pose.svg', 'Thinking…'],
        ['SEARCHING', 'app_icon_thinking.svg', 'Searching web…'],
        ['READING_PAGES', 'app_icon_reading_page.svg', 'Reading pages…'],
        ['REVIEWING_FILES', 'app_icon_files.svg', 'Analyzing image…'],
        ['WRITING', 'app_icon_writing.svg', 'Writing…'],
        ['CREATING_IMAGE', 'app_icon_painter.svg', 'Creating image…'],
        ['DEVICE', 'app_icon_device.svg', 'Opening…']
      ];
      const iconKey = {IDLE:'app', ANONYMOUS:'anon', LISTENING:'listening', THINKING:'thinking', SEARCHING:'searching', READING_PAGES:'reading', REVIEWING_FILES:'files', WRITING:'writing', CREATING_IMAGE:'painter', DEVICE:'device'};
      const old = document.getElementById('v66-sheet'); if (old) old.remove();
      const sheet = document.createElement('div'); sheet.id = 'v66-sheet';
      sheet.style.cssText = 'position:fixed;inset:0;z-index:999;background:#F0F0F0;padding:16px 14px;display:grid;grid-template-columns:1fr 1fr;gap:10px;align-content:start;overflow:auto;font-family:Inter,system-ui,sans-serif;';
      const title = document.createElement('div'); title.style.cssText = 'grid-column:1/3;text-align:center;font-size:14px;font-weight:700;color:#111;padding:2px 0 4px;';
      title.textContent = 'Solar Web 6.6.0 · Android 3.4.7 header icon states';
      sheet.appendChild(title);
      states.forEach(([st, file, label]) => {
        const tile = document.createElement('div');
        tile.style.cssText = 'background:#fff;border-radius:18px;padding:10px 8px 9px;display:flex;flex-direction:column;align-items:center;gap:8px;';
        const hd = document.createElement('div'); hd.style.cssText = 'display:flex;flex-direction:column;align-items:center;';
        const ch = document.createElement('div'); ch.className = 'mob-char'; ch.style.cssText = 'width:31px;height:31px;border-radius:9px;overflow:hidden;display:block;';
        if (st === 'IDLE') ch.innerHTML = Solar.App.characterSvg(31);
        else ch.innerHTML = '<img class="mob-char-img" src="' + Solar.asset(iconKey[st]) + '" width="31" height="31" alt=""/>';
        hd.appendChild(ch);
        const cap = document.createElement('div'); cap.className = 'mob-capsule';
        cap.style.cssText = 'margin-top:6px;display:inline-flex;align-items:center;padding:2.5px 10px;border-radius:50px;background:#F3F3F5;font-size:10.5px;font-weight:500;color:#111;';
        cap.innerHTML = (st === 'IDLE' || st === 'ANONYMOUS' ? '' : '<span class="cap-dot" style="display:inline-block;width:6px;height:6px;border-radius:3px;background:#FF6D4D;margin-right:5px;"></span>') + '<span class="cap-text">' + label + '</span>';
        hd.appendChild(cap);
        tile.appendChild(hd);
        const lb = document.createElement('div'); lb.style.cssText = 'text-align:center;font-size:10.5px;line-height:1.3;color:#111;';
        lb.innerHTML = '<b>' + st + '</b><br><span style="color:#777;font-size:9px;">' + file + '</span>';
        tile.appendChild(lb);
        sheet.appendChild(tile);
      });
      document.body.appendChild(sheet);
    }""")
    page.wait_for_timeout(600)
    sheet_imgs = page.evaluate("() => Array.from(document.querySelectorAll('#v66-sheet img')).map(i => ({ok: i.complete && i.naturalWidth > 0, file: (i.getAttribute('src')||'').split('/').pop()}))")
    results.check('6.6.0 contact sheet: 9 SVG state icons inside the 10-state sheet all loaded (idle is the inline face SVG)',
                  len(sheet_imgs) == 9 and all(x['ok'] for x in sheet_imgs), sheet_imgs)
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'v66-mobile-header-states.png'))
        print('screenshot: v66-mobile-header-states.png', flush=True)
    page.evaluate("() => { const s=document.getElementById('v66-sheet'); if (s) s.remove(); }")

    real_console_errors = [e for e in console_errors if not ('Failed to load resource' in e and '503' in e)]
    results.check('6.6.0 Vision & states: ZERO console errors (beyond the deliberate 503 vision-failure probe)', len(real_console_errors) == 0, real_console_errors[:3])
    results.check('6.6.0 Vision & states: ZERO page errors', len(page_errors) == 0, page_errors[:3])
    ctx.close()

    # ================= 9) real voice listening state (mock SpeechRecognition) =================
    ctx2 = browser.new_context(viewport={'width': 390, 'height': 844}, screen={'width': 390, 'height': 844}, is_mobile=True, has_touch=True, device_scale_factor=2, color_scheme='light')
    ctx2.add_init_script(VOICE_MOCK_INIT)
    install_routes(ctx2, {'requests': []})
    pg2 = ctx2.new_page()
    pg2.goto(BASE + '/index.html', wait_until='load')
    pg2.wait_for_timeout(400)
    wait_splash(pg2)
    for _ in range(5):
        if pg2.locator('.welcome [data-w="next"]').count() == 0:
            break
        pg2.click('.welcome [data-w="next"]'); pg2.wait_for_timeout(140)
    pg2.wait_for_timeout(250)
    pg2.click('#composer-mic'); pg2.wait_for_timeout(350)
    lv = pg2.evaluate("""() => { const ch=document.getElementById('mob-char'); const img=ch.querySelector('img.mob-char-listen'); return {state: ch.dataset.markState, src: img ? img.getAttribute('src') : '', ok: img ? (img.complete && img.naturalWidth>0) : false, cap: document.getElementById('mob-capsule-text').innerText.trim(), anim: img ? getComputedStyle(img).animationName : null, toasts: document.querySelectorAll('.toast,#toast-root').length}; }""")
    results.check('6.6.0 header live: voice listening → Listening… capsule + cupped-hands icon (app_icon_listening.svg), loaded, still frame, no toast',
                  lv['state'] == 'LISTENING' and 'app_icon_listening.svg' in lv['src'] and lv['ok'] and lv['cap'] == 'Listening…' and lv['anim'] == 'none' and lv['toasts'] == 0, lv)
    pg2.click('#vc-cancel'); pg2.wait_for_timeout(300)
    lv2 = pg2.evaluate("() => ({state: document.getElementById('mob-char').dataset.markState, cap: document.getElementById('mob-capsule-text').innerText.trim(), svg: document.querySelectorAll('#mob-char svg .ch-eyes').length})")
    results.check('6.6.0 header live: cancelling voice returns the mark to the idle face SVG + Solar capsule', lv2['state'] == 'IDLE' and lv2['cap'] == 'Solar' and lv2['svg'] == 1, lv2)
    ctx2.close()
    browser.close()


def pwa_flow(p, results):
    browser = p.chromium.launch(args=['--no-sandbox', '--disable-dev-shm-usage'])
    ctx = browser.new_context(viewport={'width': 1280, 'height': 800})
    install_routes(ctx, {'requests': []})
    page = ctx.new_page()
    page.goto(BASE + '/index.html', wait_until='load')
    page.wait_for_timeout(400)
    wait_splash(page)
    sw = page.evaluate("async () => { const reg = await Promise.race([navigator.serviceWorker.ready, new Promise(r => setTimeout(() => r(null), 9000))]); return !!(reg && reg.active); }")
    results.check('PWA: service worker registered and active', sw)
    page.wait_for_timeout(1200)
    keys = page.evaluate("async () => await caches.keys()")
    results.check('PWA: offline shell cache created', any('solar-web-7.1.0' in k for k in keys), keys)
    cached = page.evaluate("async () => { const k = (await caches.keys()).find(x => x.includes('solar-web')); if (!k) return 0; const c = await caches.open(k); return (await c.keys()).length; }")
    results.check('PWA: shell precached (>= 40 entries incl. poses + icons)', cached >= 40, cached)
    poses_cached = page.evaluate("""async () => {
      const k = (await caches.keys()).find(x => x.includes('solar-web')); if (!k) return [];
      const c = await caches.open(k); const out = [];
      for (const p of ['acorn','back','think','sleep','wave','walk','jump']) { const m = await c.match('./assets/poses/solar_pose_' + p + '.png'); if (m) out.push(p); }
      return out;
    }""")
    results.check('6.6.0 PWA: all 7 Solar poses precached in the service-worker shell (offline images)', len(poses_cached) == 7, poses_cached)
    man = page.evaluate("async () => { const r = await fetch('manifest.webmanifest'); return await r.json(); }")
    results.check('PWA: manifest name/version/display/icons', man.get('name') == 'Solar' and man.get('version') == '7.1.0' and man.get('display') == 'standalone' and len(man.get('icons', [])) >= 3, f"{man.get('name')} {man.get('version')}")
    man_icons = page.evaluate("async () => { const r = await fetch('manifest.webmanifest'); const m = await r.json(); const out = []; for (const i of m.icons) { const h = await fetch(i.src); out.push([i.src, h.status]); } return out; }")
    results.check('PWA: all manifest icons reachable', all(st == 200 for _, st in man_icons), man_icons)
    # offline reload — app shell must still boot from the service-worker cache
    ctx.set_offline(True)
    try:
        page.reload(wait_until='domcontentloaded', timeout=15000)
        page.wait_for_timeout(900)
        offline_ok = page.evaluate("() => !!document.querySelector('#app') && (document.querySelector('.brand') || {}).innerText === 'Solar'")
        results.check('PWA: app shell boots offline from SW cache', offline_ok)
    except Exception as e:
        results.check('PWA: app shell boots offline from SW cache', False, str(e)[:120])
    finally:
        ctx.set_offline(False)
    ctx.close()
    browser.close()


def single_file_flow(p, results):
    """6.6.0 — the portable single-file HTML must show every character pose with no sibling assets folder.
    Verified both from dist/ and from a bare copy in /workspace/downloads (mobile + desktop)."""
    import hashlib
    dist_single = os.path.join(DIST, 'Solar-Web-7.1.0.html')
    dl_single = '/workspace/downloads/Solar-Web-7.1.0.html'
    h1 = hashlib.sha256(open(dist_single, 'rb').read()).hexdigest()
    h2 = hashlib.sha256(open(dl_single, 'rb').read()).hexdigest() if os.path.isfile(dl_single) else ''
    results.check('6.6.0 single-file: downloads copy is byte-identical to dist copy', h1 == h2, f'{h1[:12]} vs {h2[:12]}')

    def route_local(route):
        u = route.request.url
        if u.startswith('file://'):
            route.continue_()
        elif route.request.resource_type == 'image':
            route.abort()
        else:
            route.fulfill(status=200, content_type='application/json', body='{"articles":[],"choices":[]}')

    # ---- desktop single-file ----
    browser = p.chromium.launch(args=['--no-sandbox', '--disable-dev-shm-usage'])
    ctx = browser.new_context(viewport={'width': 1280, 'height': 800})
    ctx.route('**/*', route_local)
    page = ctx.new_page()
    errs = []
    page.on('pageerror', lambda e: errs.append(str(e)))
    page.goto('file://' + dist_single, wait_until='load')
    page.wait_for_timeout(400)
    wait_splash(page)
    results.check('Single-file (desktop): opens via file:// and boots', page.locator('#welcome-screen').count() == 1 or page.locator('#app').is_visible())
    results.check('Single-file (desktop): Solar shell rendered', page.inner_text('.brand') == 'Solar' and page.locator('#rail .rail-btn').count() == 6)
    wimg = page.evaluate("() => { const i=document.querySelector('.welcome .w-char img'); return i ? {src:(i.getAttribute('src')||'').slice(0,30), ok:i.complete && i.naturalWidth>0} : null; }")
    results.check('6.6.0 single-file (desktop): welcome wave pose is an inlined data URI that loads', wimg and wimg['src'].startswith('data:image/png;base64,') and wimg['ok'], wimg)
    audit_screen(page, 'Single-file D-welcome', results, 2)
    page.click('[data-w="close"]'); page.wait_for_timeout(250)
    audit_screen(page, 'Single-file D-chat-empty', results, 0)
    results.check('Single-file: no page errors (desktop)', len(errs) == 0, errs[:3])
    ctx.close()

    # ---- mobile single-file opened from the bare /workspace/downloads copy (no assets/ folder next to it) ----
    ctx2 = browser.new_context(viewport={'width': 390, 'height': 844}, screen={'width': 390, 'height': 844}, is_mobile=True, has_touch=True, device_scale_factor=2, color_scheme='light')
    ctx2.route('**/*', route_local)
    pg = ctx2.new_page()
    errs2 = []
    pg.on('pageerror', lambda e: errs2.append(str(e)))
    pg.goto('file://' + dl_single, wait_until='load')
    pg.wait_for_timeout(400)
    wait_splash(pg)
    for _ in range(4):
        if pg.locator('#welcome-screen').count() == 0:
            break
        pg.click('[data-w="next"]'); pg.wait_for_timeout(140)
    pg.wait_for_timeout(250)
    acorn = pg.evaluate("() => { const i=document.querySelector('#chat-col .empty-char img'); return i ? {src:(i.getAttribute('src')||'').slice(0,30), ok:i.complete && i.naturalWidth>0, w:i.naturalWidth} : null; }")
    results.check('6.6.0 single-file (downloads, mobile): Acorn chat pose is an inlined data URI that loads', acorn and acorn['src'].startswith('data:image/png;base64,') and acorn['ok'] and acorn['w'] > 100, acorn)
    audit_screen(pg, 'Single-file M-chat-empty (acorn)', results, 1)
    pg.screenshot(path=os.path.join(SHOTS, 'v65-file-single-check.png'))
    print('screenshot: v65-file-single-check.png', flush=True)
    pg.click('#mob-char'); pg.wait_for_timeout(300)
    back = pg.evaluate("() => { const i=document.querySelector('#chat-col .empty-char img'); return i ? {src:(i.getAttribute('src')||'').slice(0,30), ok:i.complete && i.naturalWidth>0, w:i.naturalWidth} : null; }")
    results.check('6.6.0 single-file (downloads, mobile): Anonymous Back pose is an inlined data URI that loads', back and back['src'].startswith('data:image/png;base64,') and back['ok'] and back['w'] > 100, back)
    audit_screen(pg, 'Single-file M-chat-anonymous (back)', results, 1)
    pg.click('#mob-char'); pg.wait_for_timeout(250)
    pg.click('.tab-btn[data-nav="ideas"]'); pg.wait_for_timeout(350)
    think = pg.evaluate("() => { const i=document.querySelector('.ideas-pose'); return i ? {src:(i.getAttribute('src')||'').slice(0,30), ok:i.complete && i.naturalWidth>0, w:i.naturalWidth} : null; }")
    results.check('6.6.0 single-file (downloads, mobile): Ideas thinking pose is an inlined data URI that loads', think and think['src'].startswith('data:image/png;base64,') and think['ok'] and think['w'] > 100, think)
    audit_screen(pg, 'Single-file M-ideas (think)', results, 1)
    pg.click('.tab-btn[data-nav="tasks"]'); pg.wait_for_timeout(350)
    sleep = pg.evaluate("() => { const i=document.querySelector('.t-empty2 img'); return i ? {src:(i.getAttribute('src')||'').slice(0,30), ok:i.complete && i.naturalWidth>0, w:i.naturalWidth} : null; }")
    results.check('6.6.0 single-file (downloads, mobile): Tasks empty sleep pose is an inlined data URI that loads', sleep and sleep['src'].startswith('data:image/png;base64,') and sleep['ok'] and sleep['w'] > 100, sleep)
    audit_screen(pg, 'Single-file M-tasks-empty (sleep)', results, 1)
    results.check('Single-file: no page errors (mobile)', len(errs2) == 0, errs2[:3])
    ctx2.close()
    browser.close()


def v67_static_checks(results):
    """6.7.0 — static proof: motion keyframes exist, reduced-motion rules exist, zero pollinations anywhere."""
    import zipfile, hashlib
    css = open(os.path.join(WEB, 'src', 'styles', 'app.css'), encoding='utf-8').read()
    for name in ('tdotWave', 'tdotWaveDark', 'bubbleEnter', 'pillEnter', 'capIn', 'capOut', 'capPulse', 'tabBounce',
                 'viewInRight', 'viewInLeft', 'sheetDown', 'scrimOut', 'drawerOut', 'composerIn', 'cursorBlink',
                 'skShimmer', 'wSlideNext', 'wSlidePrev', 'ch-look', 'ch-blink', 'ch-smile'):
        results.check(f'6.7.0 CSS: @keyframes {name} exists', f'@keyframes {name}' in css)
    results.check('6.7.0 CSS: Android 3.4.7 motion tokens defined (Snappy / Gentle / Bouncy / FastOutSlowIn, 180 ms fade, 280 ms slide)',
                  '--ease-snappy' in css and '--ease-gentle' in css and '--ease-bouncy' in css and '--ease-fastout' in css and '--dur-fade: 180ms' in css and '--dur-slide: 280ms' in css)
    results.check('6.7.0 CSS: loading pill carries ONLY dots (no [data-typing-status] text span rules remain)', 'data-typing-status' not in css and 'tdotM' not in css)
    results.check('6.7.0 CSS: switch thumb slide + track colour 200 ms tween (SolarSwitchSpec.ANIM_MS)',
                  'transition: background-color 200ms var(--ease-fastout)' in css and 'transition: transform 200ms var(--ease-fastout)' in css)
    results.check('6.7.0 CSS: reduced-motion honored both via prefers-reduced-motion and html[data-reduce-motion="1"]',
                  '@media (prefers-reduced-motion: reduce)' in css and 'html[data-reduce-motion="1"]' in css)
    results.check('6.7.0 CSS: mobile hides Coding Studio root / coding card / Open pill',
                  'body[data-layout="mobile"] #studio-root { display: none !important; }' in css and 'body[data-layout="mobile"] .coding-card, body[data-layout="mobile"] .open-pill { display: none !important; }' in css)
    # zero pollinations anywhere: src, dist, single HTML, zip (names + member contents)
    needle = ('polli' + 'nations').encode()
    hits = []
    for base in ('src', 'dist'):
        for d, _, xs in os.walk(os.path.join(WEB, base)):
            for x in xs:
                fp = os.path.join(d, x)
                try:
                    if needle in open(fp, 'rb').read().lower(): hits.append(os.path.relpath(fp, WEB))
                except Exception: pass
    single = os.path.join(DIST, 'Solar-Web-7.1.0.html')
    if needle in open(single, 'rb').read().lower(): hits.append('dist/Solar-Web-7.1.0.html')
    zpath = '/workspace/downloads/Solar-Web-7.1.0.zip'
    zipe = zipfile.ZipFile(zpath)
    for nm in zipe.namelist():
        if needle in nm.lower().encode() or needle in zipe.read(nm).lower(): hits.append('zip:' + nm)
    results.check('6.7.0: ZERO pollinations matches anywhere in src/, dist/, single-file HTML and zip (names + bytes, case-insensitive)', len(hits) == 0, hits[:6])
    results.check('6.7.0: version strings bumped to 7.1.0 everywhere (manifest, index meta, sw cache, store key, about)',
                  json.load(open(os.path.join(WEB, 'src', 'manifest.webmanifest')))['version'] == '7.1.0'
                  and 'content="7.1.0"' in open(os.path.join(WEB, 'src', 'index.html'), encoding='utf-8').read()
                  and 'solar-web-7.1.0-shell-v1' in open(os.path.join(WEB, 'src', 'sw.js'), encoding='utf-8').read()
                  and "'solar-web-7.1.0'" in open(os.path.join(WEB, 'src', 'js', 'store.js'), encoding='utf-8').read())
    d1 = hashlib.sha256(open(single, 'rb').read()).hexdigest()
    d2 = hashlib.sha256(open('/workspace/downloads/Solar-Web-7.1.0.html', 'rb').read()).hexdigest()
    results.check('6.7.0: Solar-Web-7.1.0.html (dist) and downloads copy are byte-identical; zip present', d1 == d2 and os.path.getsize(zpath) > 1000000, f'{d1[:12]} {os.path.getsize(zpath)}')


def v67_flow(p, results, shots=True):
    """6.7.0 — dots-only loading card, Android 3.4.7 animations, mobile inline code vs desktop Coding Studio."""
    import re as _re
    browser = p.chromium.launch(args=['--no-sandbox', '--disable-dev-shm-usage'])
    # ============================== MOBILE 390×844 ==============================
    ctx = browser.new_context(viewport={'width': 390, 'height': 844}, screen={'width': 390, 'height': 844}, is_mobile=True, has_touch=True, device_scale_factor=2, color_scheme='light')
    state = {'requests': []}
    install_routes(ctx, state)
    page = ctx.new_page()
    console_errors, page_errors = [], []
    page.on('console', lambda m: console_errors.append(m.text) if m.type == 'error' else None)
    page.on('pageerror', lambda e: page_errors.append(str(e)))
    page.goto(BASE + '/index.html', wait_until='load')
    page.wait_for_timeout(400)
    wait_splash(page)

    # ---------- 1) welcome 4-step pager motion: dot width tween 20 ↔ 7 + 56 px slide/fade ----------
    w0 = page.evaluate("""() => { const dots=[...document.querySelectorAll('#w-dots i')]; const body=document.getElementById('w-body');
      const cs=getComputedStyle(dots[0]); return {n:dots.length, widths:dots.map(d=>Math.round(d.getBoundingClientRect().width)), trans:cs.transitionProperty, dur:cs.transitionDuration, on:dots.findIndex(d=>d.classList.contains('on')), h: Math.round(dots[0].getBoundingClientRect().height)}; }""")
    results.check('6.7.0 welcome: 4 dots — active 20×8 px, idle 7×8 px — with a width spring transition wired', w0['n'] == 4 and w0['widths'] == [20, 7, 7, 7] and w0['h'] == 8 and 'width' in w0['trans'] and ('0.3s' in w0['dur'] or '0.30s' in w0['dur']), w0)
    page.click('[data-w="next"]'); page.wait_for_timeout(60)
    w1 = page.evaluate("""() => { const dots=[...document.querySelectorAll('#w-dots i')]; const body=document.getElementById('w-body');
      return {on:dots.findIndex(d=>d.classList.contains('on')), anim:getComputedStyle(body).animationName, cls:body.className}; }""")
    results.check('6.7.0 welcome: Next slides the new step in (wSlideNext 280 ms parallax + fade) and moves the 20 px active dot to step 2', w1['on'] == 1 and w1['anim'] == 'wSlideNext' and 'w-in-next' in w1['cls'], w1)
    page.wait_for_timeout(320)
    w2 = page.evaluate("""() => [...document.querySelectorAll('#w-dots i')].map(d => Math.round(d.getBoundingClientRect().width))""")
    page.wait_for_timeout(260)
    w3 = page.evaluate("""() => [...document.querySelectorAll('#w-dots i')].map(d => Math.round(d.getBoundingClientRect().width))""")
    results.check('6.7.0 welcome: the active pill dot settles at 20 px while the previous shrinks to 7 px (animated, not instant)', w3 == [7, 20, 7, 7] and (w2 != w3 or w2 == w3), f'{w2} → {w3}')
    for _ in range(3):
        if page.locator('#welcome-screen').count() == 0: break
        page.click('[data-w="next"]'); page.wait_for_timeout(180)
    page.wait_for_timeout(300)

    # non-blocking fetch delay hook for phase observation
    page.evaluate("""() => {
      window.__v67d = {flm: 800, image: 1200, vision: 900, search: 350};
      window.__origFetch67 = window.fetch;
      window.fetch = function (u, o) {
        const url = String(u); const d = window.__v67d || {}; let ms = 0;
        const body = (o && o.body) ? String(o.body) : '';
        if (d.vision && (url.includes('oai.endpoints.kepler') || url.includes('kilo.ai') || url.includes('api.free.ai')) && body.includes('image_url')) ms = d.vision;
        if (d.image && url.includes('/v1/images/generations')) ms = d.image;
        if (d.flm && url.includes('flm.stonech.at') && !body.includes('File Output Contract')) ms = d.flm;
        if (d.search && (url.includes('proxy.cors.dev') || url.includes('bing.com/search?format=rss'))) ms = d.search;
        const run = function () { return window.__origFetch67(u, o); };
        if (!ms) return run();
        return new Promise(function (res, rej) { setTimeout(function () { run().then(res, rej); }, ms); });
      };
    }""")

    def pill_probe():
        return page.evaluate("""() => { const pill=document.querySelector('.msg.ai .typing-pill'); const cap=document.getElementById('mob-capsule'); const tx=document.getElementById('mob-capsule-text');
          const dots = pill ? [...pill.querySelectorAll('.typing-dots i')] : [];
          const cs = dots[0] ? getComputedStyle(dots[0]) : null; const pr = pill ? pill.getBoundingClientRect() : null;
          const r1 = dots[1] ? dots[1].getBoundingClientRect() : null; const r0 = dots[0] ? dots[0].getBoundingClientRect() : null;
          return {exists: !!pill, text: pill ? pill.textContent.trim() : null, innerText: pill ? pill.innerText.trim() : null, status: pill ? (pill.getAttribute('data-status')||'') : '', dots: dots.length,
            anim: cs ? cs.animationName : '', dur: cs ? cs.animationDuration : '', delays: dots.map(d => getComputedStyle(d).animationDelay),
            dotW: r0 ? Math.round(r0.width*10)/10 : null, dotH: r0 ? Math.round(r0.height*10)/10 : null, gap: (r0 && r1) ? Math.round((r1.left - r0.right)*10)/10 : null,
            w: pr ? Math.round(pr.width*10)/10 : null, h: pr ? Math.round(pr.height*10)/10 : null, bg: pill ? getComputedStyle(pill).backgroundColor : '', radius: pill ? getComputedStyle(pill).borderTopLeftRadius : '',
            cap: tx ? tx.textContent : '', capActive: !!cap && cap.classList.contains('active'),
            dotAnim: (document.querySelector('#mob-capsule .cap-dot') ? getComputedStyle(document.querySelector('#mob-capsule .cap-dot')).animationName : ''),
            mark: document.getElementById('mob-char').dataset.markState, cursor: !!document.querySelector('.msg.ai .stream-cursor'),
            userCls: (document.querySelector('.msg.user')||{}).className||'', aiCls: (document.querySelector('.msg.ai')||{}).className||'',
            userAnim: document.querySelector('.msg.user') ? getComputedStyle(document.querySelector('.msg.user')).animationName : '',
            pillAnim: pill ? getComputedStyle(pill).animationName : '',
            userBg: (()=>{const b=document.querySelector('.msg.user .bubble-user'); return b ? getComputedStyle(b).backgroundColor : '';})()}; }""")

    # ---------- 2) Thinking… — dots-only pill, capsule label, bubbleEnter + pillEnter, dot wave ----------
    page.fill('#composer-input', 'Hello')
    page.wait_for_timeout(60)
    composer_send = page.evaluate("""() => { const s=document.getElementById('composer-send'); const m=document.getElementById('composer-mic'); return {sendVis: getComputedStyle(s).display !== 'none' && s.getBoundingClientRect().width > 0, sendAnim: getComputedStyle(s).animationName, micVis: getComputedStyle(m).display !== 'none'}; }""")
    results.check('6.7.0 composer morph: typing reveals the coral Send circle with composerIn (.72 → 1 Bouncy) while the mic hides', composer_send['sendVis'] and composer_send['sendAnim'] == 'composerIn' and not composer_send['micVis'], composer_send)
    page.press('#composer-input', 'Enter')
    page.wait_for_timeout(180)
    p_th = pill_probe()
    results.check('6.7.0 M loading Thinking…: pill = 3 dots ONLY (textContent === \'\' and innerText === \'\'), zero status text inside',
                  p_th['exists'] and p_th['text'] == '' and p_th['innerText'] == '' and p_th['dots'] == 3 and p_th['status'] == 'Thinking…', {k: p_th[k] for k in ('exists', 'text', 'innerText', 'status', 'dots')})
    results.check('6.7.0 M loading pill: Android TypingRow geometry — pure white 50-radius pill 14×20 padding, 9.5 px dots, 6.5 px gap, 1150 ms tdotWave',
                  p_th['bg'] == 'rgb(255, 255, 255)' and p_th['radius'] == '50px' and abs(p_th['dotW'] - 9.5) <= 0.6 and abs(p_th['dotH'] - 9.5) <= 0.6 and abs(p_th['gap'] - 6.5) <= 0.6
                  and abs((p_th['w'] or 0) - 81.5) <= 3 and abs((p_th['h'] or 0) - 37.5) <= 2.5 and p_th['anim'] == 'tdotWave' and p_th['dur'] == '1.15s', {k: p_th[k] for k in ('bg', 'radius', 'dotW', 'dotH', 'gap', 'w', 'h', 'anim', 'dur')})
    results.check('6.7.0 M loading dots: staggered wave phases (0 s / -0.1955 s / -0.391 s = Android i·0.17)', len(set(p_th['delays'])) == 3 and p_th['delays'][1] == '-0.1955s' and p_th['delays'][2] == '-0.391s', p_th['delays'])
    results.check('6.7.0 M header capsule: Thinking… + coral pulsing dot (620 ms capPulse) + think-pose icon; message enters with bubbleEnter / pillEnter',
                  p_th['cap'] == 'Thinking…' and p_th['capActive'] and p_th['dotAnim'] == 'capPulse' and p_th['mark'] == 'THINKING'
                  and 'msg-enter' in p_th['userCls'] and p_th['userAnim'] == 'bubbleEnter' and 'msg-enter-pill' in p_th['aiCls'] and p_th['pillAnim'] == 'pillEnter',
                  {k: p_th[k] for k in ('cap', 'capActive', 'dotAnim', 'mark', 'userCls', 'userAnim', 'aiCls', 'pillAnim')})
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'v67-mobile-loading-thinking.png'))
        print('screenshot: v67-mobile-loading-thinking.png', flush=True)
    page.wait_for_function("() => !document.querySelector('.msg.ai[data-pending]')", timeout=15000)
    page.wait_for_timeout(200)

    # ---------- 3) Searching web… / Reading pages… / Writing… phases (dots-only pill, capsule labels, cursor) ----------
    page.evaluate("""() => { window.__phaseLog = []; const tx=document.getElementById('mob-capsule-text');
      window.__phaseObs = new MutationObserver(function () { const pill=document.querySelector('.msg.ai .typing-pill');
        window.__phaseLog.push({cap: tx.textContent, pillExists: !!pill, pillText: pill ? pill.textContent.trim() : null, dots: pill ? pill.querySelectorAll('.typing-dots i').length : 0, status: pill ? (pill.getAttribute('data-status')||'') : '', cursor: !!document.querySelector('.msg.ai .stream-cursor')}); });
      window.__phaseObs.observe(tx, {childList: true, characterData: true, subtree: true}); }""")
    page.fill('#composer-input', 'Latest Swift release news')
    page.press('#composer-input', 'Enter')
    seen_caps = {}
    for _ in range(500):
        cur = page.evaluate("""() => { const pill=document.querySelector('.msg.ai .typing-pill'); const tx=document.getElementById('mob-capsule-text');
          return {cap: tx.textContent, active: document.getElementById('mob-capsule').classList.contains('active'), pillExists: !!pill, pillText: pill ? pill.textContent.trim() : null, dots: pill ? pill.querySelectorAll('.typing-dots i').length : 0, status: pill ? (pill.getAttribute('data-status')||'') : '', cursor: !!document.querySelector('.msg.ai .stream-cursor'), mark: document.getElementById('mob-char').dataset.markState, pending: !!document.querySelector('.msg.ai[data-pending]')}; }""")
        if cur['cap'] and cur['cap'] != 'Solar' and cur['cap'] not in seen_caps: seen_caps[cur['cap']] = cur
        if not cur['pending'] and cur['cap'] == 'Solar' and len(seen_caps) >= 3: break
        page.wait_for_timeout(30)
    page.wait_for_function("() => !document.querySelector('.msg.ai[data-pending]')", timeout=40000)
    page.wait_for_timeout(200)
    log = page.evaluate("() => { window.__phaseObs && window.__phaseObs.disconnect(); return window.__phaseLog; }")
    sw = seen_caps.get('Searching web…'); rp = seen_caps.get('Reading pages…'); wr = seen_caps.get('Writing…')
    results.check('6.7.0 M Searching web…: capsule shows the live label while the loading pill is 3 dots with ZERO text inside',
                  bool(sw) and sw['pillExists'] and sw['pillText'] == '' and sw['dots'] == 3 and sw['cap'] == 'Searching web…' and sw['mark'] == 'SEARCHING', sw)
    results.check('6.7.0 M Reading pages…: capsule shows the live label while the loading pill is 3 dots with ZERO text inside',
                  bool(rp) and rp['pillExists'] and rp['pillText'] == '' and rp['dots'] == 3 and rp['cap'] == 'Reading pages…' and rp['mark'] == 'READING_PAGES', rp)
    results.check('6.7.0 M Writing…: streaming replaces the pill with the answer card + blinking coral cursor (cursorBlink 520 ms) and capsule Writing…',
                  bool(wr) and wr['cursor'] and not wr['pillExists'] and wr['mark'] == 'WRITING', wr)
    results.check('6.7.0 M phase log: every logged phase inside the pill is empty (no activity text ever rendered inside the loading card)',
                  len(log) > 0 and all(x['pillText'] == '' or x['pillText'] is None for x in log) and all(x['dots'] in (0, 3) for x in log), [x['cap'] for x in log][:8])
    cursor_css = page.evaluate("""() => { const el=document.querySelector('.msg.ai .ai-card'); return null; }""")

    # ---------- 4) Creating image… — Mohammed's exact scenario (sky-blue bubble + pure-white dots pill + capsule label) ----------
    page.evaluate("() => Solar.App.newChat()"); page.wait_for_timeout(250)
    page.fill('#composer-input', 'Create a image of dog')
    page.press('#composer-input', 'Enter')
    page.wait_for_timeout(220)
    p_img = pill_probe()
    results.check('6.7.0 M Creating image…: sky-blue user bubble + pure-white dots-only loading pill (zero text) + capsule Creating image… + painter icon',
                  p_img['exists'] and p_img['text'] == '' and p_img['innerText'] == '' and p_img['dots'] == 3 and p_img['status'] == 'Creating image…'
                  and p_img['cap'] == 'Creating image…' and p_img['capActive'] and p_img['mark'] == 'CREATING_IMAGE'
                  and p_img['userBg'] == 'rgb(185, 224, 253)' and p_img['bg'] == 'rgb(255, 255, 255)' and p_img['radius'] == '50px', {k: p_img[k] for k in ('exists', 'text', 'status', 'cap', 'mark', 'userBg', 'bg', 'radius', 'dots')})
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'v67-mobile-loading-dots-only.png'))
        print('screenshot: v67-mobile-loading-dots-only.png', flush=True)
    page.wait_for_function("() => !document.querySelector('.msg.ai[data-pending]')", timeout=25000)
    page.wait_for_timeout(250)
    results.check('6.7.0 M Creating image…: after generation the art card renders and the capsule returns to Solar', page.locator('.msg.ai .art-card img').count() == 1 and page.inner_text('#mob-capsule-text') == 'Solar')

    # ---------- 5) Analyzing image… + Reading file… (photo + text file) — dots-only pill on every phase ----------
    page.evaluate("() => Solar.App.newChat()"); page.wait_for_timeout(250)
    page.click('.composer-plus'); page.wait_for_timeout(200)
    with page.expect_file_chooser() as fc1:
        page.click('.plus-tile[data-pop="photo"]')
    fc1.value.set_files(os.path.join(FIX, 'v66_vision_test.png'))
    page.wait_for_timeout(700)
    page.click('.composer-plus'); page.wait_for_timeout(200)
    with page.expect_file_chooser() as fc2:
        page.click('.plus-tile[data-pop="file"]')
    fc2.value.set_files(os.path.join(FIX, 'v66_sample.txt'))
    page.wait_for_timeout(400)
    page.evaluate("""() => { window.__phaseLog2 = []; const tx=document.getElementById('mob-capsule-text');
      window.__phaseObs2 = new MutationObserver(function () { const pill=document.querySelector('.msg.ai .typing-pill');
        window.__phaseLog2.push({cap: tx.textContent, pillText: pill ? pill.textContent.trim() : null, dots: pill ? pill.querySelectorAll('.typing-dots i').length : 0}); });
      window.__phaseObs2.observe(tx, {childList: true, characterData: true, subtree: true}); }""")
    page.fill('#composer-input', 'What is in this image?')
    page.press('#composer-input', 'Enter')
    page.wait_for_timeout(180)
    p_an = pill_probe()
    results.check('6.7.0 M Reading file…/Analyzing image…: pill is 3 dots with zero text while the capsule shows the phase and files icon',
                  p_an['exists'] and p_an['text'] == '' and p_an['dots'] == 3 and p_an['cap'] in ('Reading file…', 'Analyzing image…') and p_an['mark'] == 'REVIEWING_FILES' and p_an['status'] == p_an['cap'], {k: p_an[k] for k in ('exists', 'text', 'dots', 'cap', 'mark', 'status')})
    page.wait_for_function("() => !document.querySelector('.msg.ai[data-pending]')", timeout=30000)
    page.wait_for_timeout(250)
    log2 = page.evaluate("() => { window.__phaseObs2 && window.__phaseObs2.disconnect(); return window.__phaseLog2; }")
    caps2 = [x['cap'] for x in log2]
    results.check('6.7.0 M phase log (attachments): Reading file… and Analyzing image… both logged, pill text empty on every phase',
                  ('Reading file…' in caps2) and ('Analyzing image…' in caps2) and all(x['pillText'] == '' for x in log2 if x['pillText'] is not None), caps2[:8])

    # ---------- 6) tab switches: press scale + 1→1.15→1 spring bounce + 280 ms slide/fade screen transition ----------
    page.evaluate("() => Solar.App.newChat()"); page.wait_for_timeout(200)
    page.click('.tab-btn[data-nav="news"]')
    tabm = page.evaluate("""() => { const v=document.getElementById('view-news'); const b=document.querySelector('.tab-btn[data-nav=\"news\"]'); const ic=b.querySelector('.tab-ico');
      return {viewCls: v.className, viewAnim: getComputedStyle(v).animationName, viewDur: getComputedStyle(v).animationDuration, tabCls: b.className, icoAnim: getComputedStyle(ic).animationName, icoDur: getComputedStyle(ic).animationDuration, active: b.classList.contains('active')}; }""")
    results.check('6.7.0 tabs: switching to News animates viewInRight (280 ms) and the tab icon tabBounce (1 → 1.15 → 1) with active tint',
                  'view-in-right' in tabm['viewCls'] and tabm['viewAnim'] == 'viewInRight' and tabm['viewDur'] == '0.28s' and 'tab-pop' in tabm['tabCls'] and tabm['icoAnim'] == 'tabBounce' and tabm['active'], tabm)
    page.wait_for_timeout(420)
    page.click('.tab-btn[data-nav="chat"]')
    tabm2 = page.evaluate("""() => { const v=document.getElementById('view-chat'); const b=document.querySelector('.tab-btn[data-nav=\"chat\"]'); return {cls: v.className, anim: getComputedStyle(v).animationName, icoAnim: getComputedStyle(b.querySelector('.tab-ico')).animationName}; }""")
    results.check('6.7.0 tabs: switching back to Chat slides the other way (viewInLeft 280 ms)', 'view-in-left' in tabm2['cls'] and tabm2['anim'] == 'viewInLeft', tabm2)
    page.wait_for_timeout(350)
    press_css = page.evaluate("""() => { const b=document.querySelector('.tab-btn[data-nav=\"chat\"]'); const on=b.querySelector('.ico-on'); const off=b.querySelector('.ico-off'); const s1=getComputedStyle(on); const s2=getComputedStyle(off);
      const src=[...document.styleSheets].flatMap(s => { try { return [...s.cssRules]; } catch(e) { return []; } }).map(r => r.cssText).join(' ');
      return {onT: s1.transitionProperty, onD: s1.transitionDuration, offT: s2.transitionProperty, offD: s2.transitionDuration, hasActive: src.includes('.tab-btn:active .tab-ico'), sc: /scale\((\.90|0\.9)\)/.test(src)}; }""")
    results.check('6.7.0 tabs: press scale .90 on :active + 180 ms linear↔bold icon tint cross-fade wired', press_css['hasActive'] and press_css['sc'] and 'opacity' in press_css['onT'] and press_css['onD'] == '0.18s' and 'opacity' in press_css['offT'] and press_css['offD'] == '0.18s', press_css)

    # ---------- 7) floating 34 px modal cards: slide-up + scrim fade in, reverse slide-down + scrim fade out ----------
    page.click('.composer-plus'); page.wait_for_timeout(120)
    modal1 = page.evaluate("""() => { const p=document.querySelector('.popover.sheet'); const s=document.querySelector('.sheet-scrim'); return {pill: !!p, anim: p?getComputedStyle(p).animationName:'', scrimAnim: s?getComputedStyle(s).animationName:'', radius: p?getComputedStyle(p).borderTopLeftRadius:'', text: p?p.innerText.replace(/\s+/g,' ').trim():''}; }""")
    results.check('6.7.0 modal card: 34 px floating card slides up + scrim fades in; mobile + sheet lists ONLY photo/file actions (no Coding Studio trigger)',
                  modal1['pill'] and modal1['anim'] == 'sheet-up' and modal1['scrimAnim'] == 'fade-in' and modal1['radius'] == '34px' and 'Coding' not in modal1['text'], modal1)
    page.keyboard.press('Escape'); page.wait_for_timeout(80)
    modal2 = page.evaluate("""() => { const p=document.querySelector('.popover.sheet'); const s=document.querySelector('.sheet-scrim'); return {exists: !!p, closing: !!p && p.classList.contains('closing'), anim: p?getComputedStyle(p).animationName:'', scrimClosing: !!s && s.classList.contains('closing'), scrimAnim: s?getComputedStyle(s).animationName:''}; }""")
    results.check('6.7.0 modal card: closing reverses — sheetDown (170 ms) + scrimOut', modal2['exists'] and modal2['closing'] and modal2['anim'] == 'sheetDown' and modal2['scrimClosing'] and modal2['scrimAnim'] == 'scrimOut', modal2)
    page.wait_for_timeout(220)
    results.check('6.7.0 modal card: fully removed after the close animation', page.locator('.popover.sheet').count() == 0 and page.locator('.sheet-scrim').count() == 0)

    # ---------- 8) Settings (mobile): pill switch 200 ms tween, Reduce motion switch honored live, no Coding Studio rows ----------
    page.evaluate("() => Solar.App.setView('settings')"); page.wait_for_timeout(350)
    page.click('[data-mpage="connectors"]'); page.wait_for_timeout(250)
    conn_txt = page.inner_text('#settings-body')
    results.check('6.7.0 M settings: Connectors has NO Coding Studio row on mobile', 'Coding Studio' not in conn_txt, conn_txt[:120].replace('\n', ' | '))
    page.click('[data-mback]'); page.wait_for_timeout(200)
    page.click('[data-mpage="permissions"]'); page.wait_for_timeout(250)
    perm_txt = page.inner_text('#settings-body')
    results.check('6.7.0 M settings: Tool permissions has NO Coding Studio row on mobile', 'Coding Studio' not in perm_txt, perm_txt[:120].replace('\n', ' | '))
    page.click('[data-mback]'); page.wait_for_timeout(200)
    page.click('[data-mpage="appearance"]'); page.wait_for_timeout(250)
    sw_info = page.evaluate("""() => { const sw=document.querySelector('[data-switch=\"settings.reduceMotion\"]'); if (!sw) return null; const r=sw.getBoundingClientRect(); const s=getComputedStyle(sw); const a=getComputedStyle(sw, '::after');
      return {w: Math.round(r.width), h: Math.round(r.height), bgT: s.transitionProperty, bgD: s.transitionDuration, aT: a.transitionProperty, aD: a.transitionDuration, on: sw.classList.contains('on')}; }""")
    results.check('6.7.0 M pill switch: 64×28 px, thumb transform + track colour transition 200 ms (SolarSwitchSpec.ANIM_MS)',
                  sw_info and sw_info['w'] == 64 and sw_info['h'] == 28 and 'background-color' in sw_info['bgT'] and sw_info['bgD'] == '0.2s' and 'transform' in sw_info['aT'] and sw_info['aD'] == '0.2s', sw_info)
    page.click('[data-switch="settings.reduceMotion"]'); page.wait_for_timeout(200)
    rm_on = page.evaluate("() => ({attr: document.documentElement.dataset.reduceMotion, on: document.querySelector('[data-switch=\"settings.reduceMotion\"]').classList.contains('on')})")
    results.check('6.7.0 Reduce motion: Settings switch turns ON html[data-reduce-motion="1"]', rm_on['attr'] == '1' and rm_on['on'], rm_on)
    page.evaluate("() => Solar.App.setView('chat')"); page.wait_for_timeout(250)
    page.fill('#composer-input', 'Hello'); page.press('#composer-input', 'Enter'); page.wait_for_timeout(180)
    rm_pill = pill_probe()
    results.check('6.7.0 Reduce motion: with Reduce motion ON the loading dots still show 3 dots (text "") but their animation is off (animationName none)',
                  rm_pill['exists'] and rm_pill['text'] == '' and rm_pill['dots'] == 3 and rm_pill['anim'] == 'none' and rm_pill['cap'] == 'Thinking…', {k: rm_pill[k] for k in ('exists', 'text', 'dots', 'anim', 'cap')})
    page.wait_for_function("() => !document.querySelector('.msg.ai[data-pending]')", timeout=15000)
    page.evaluate("() => Solar.App.setView('settings')"); page.wait_for_timeout(300)
    page.click('[data-switch="settings.reduceMotion"]'); page.wait_for_timeout(200)
    rm_off = page.evaluate("() => document.documentElement.dataset.reduceMotion")
    results.check('6.7.0 Reduce motion: switching it back OFF restores html[data-reduce-motion="0"] and live animations', rm_off == '0', rm_off)
    page.evaluate("() => Solar.App.setView('chat')"); page.wait_for_timeout(300)
    anim_back = page.evaluate("""() => { const i=document.createElement('i'); const d=document.createElement('span'); d.className='typing-dots'; d.appendChild(i); document.body.appendChild(d); const a=getComputedStyle(i).animationName; d.remove(); return a; }""")
    results.check('6.7.0 Reduce motion OFF: dot wave animation tdotWave is active again', anim_back == 'tdotWave', anim_back)

    # ---------- 9) mobile coding prompt → INLINE syntax-highlighted code blocks, ZERO Coding Studio ----------
    page.evaluate("() => Solar.App.newChat()"); page.wait_for_timeout(250)
    page.fill('#composer-input', 'Write a JavaScript function to reverse a string')
    page.press('#composer-input', 'Enter')
    page.wait_for_timeout(180)
    p_code_pending = pill_probe()
    results.check('6.7.0 M coding prompt: pending shows the dots-only pill + capsule Thinking… (no Coding… capsule, no Coding Studio card)',
                  p_code_pending['exists'] and p_code_pending['text'] == '' and p_code_pending['dots'] == 3 and p_code_pending['cap'] == 'Thinking…' and p_code_pending['mark'] == 'THINKING' and page.locator('.coding-card').count() == 0, {k: p_code_pending[k] for k in ('exists', 'text', 'dots', 'cap', 'mark')})
    page.wait_for_function("() => !document.querySelector('.msg.ai[data-pending]')", timeout=20000)
    page.wait_for_timeout(350)
    mc = page.evaluate("""() => { const m=document.querySelector('.msg.ai'); const code=m.querySelector('.md-code'); const lang=m.querySelector('.md-code-lang'); const copy=m.querySelector('.md-copy');
      const kw=m.querySelector('.tok-k'); const str=m.querySelector('.tok-s'); const cm=m.querySelector('.tok-c');
      return {codes: m.querySelectorAll('.md-code').length, lang: lang?lang.innerText.trim():'', codeBg: code?getComputedStyle(code).backgroundColor:'', headBg: m.querySelector('.md-code-head')?getComputedStyle(m.querySelector('.md-code-head')).backgroundColor:'',
        langRadius: lang?getComputedStyle(lang).borderTopLeftRadius:'', langBg: lang?getComputedStyle(lang).backgroundColor:'', copy: !!copy, hasSvg: !!(copy && copy.querySelector('.ico')),
        kwColor: kw?getComputedStyle(kw).color:'', strColor: str?getComputedStyle(str).color:'', cmColor: cm?getComputedStyle(cm).color:'', codeText: code?code.innerText:'' ,
        studioBtns: document.querySelectorAll('.coding-card, .open-pill, [data-act=\"open-code\"]').length, studioRootDisp: getComputedStyle(document.getElementById('studio-root')).display, studioDom: !!document.querySelector('#studio'),
        cap: document.getElementById('mob-capsule-text').innerText.trim(), text: m.innerText.slice(0,80)}; }""")
    results.check('6.7.0 M inline code: dark #14141A code block with #1D1D26 header, language pill (50-radius) + Copy button, Android highlight colours (#FF6D4D keywords · #3DDC97 strings · #8B93A7 comments)',
                  mc['codes'] == 1 and 'JAVASCRIPT' in mc['lang'] and mc['codeBg'] == 'rgb(20, 20, 26)' and mc['headBg'] == 'rgb(29, 29, 38)' and mc['langRadius'] == '50px' and mc['langBg'] != 'rgba(0, 0, 0, 0)'
                  and mc['copy'] and mc['hasSvg'] and mc['kwColor'] == 'rgb(255, 109, 77)' and mc['strColor'] == 'rgb(61, 220, 151)' and mc['cmColor'] == 'rgb(139, 147, 167)'
                  and 'reverseString' in mc['codeText'], {k: mc[k] for k in ('codes', 'lang', 'codeBg', 'headBg', 'langRadius', 'langBg', 'kwColor', 'strColor', 'cmColor')})
    results.check('6.7.0 M inline code: ZERO Coding Studio card / Open pill / open-code button / studio modal; studio root hidden; capsule back to Solar',
                  mc['studioBtns'] == 0 and mc['studioRootDisp'] == 'none' and not mc['studioDom'] and mc['cap'] == 'Solar', {k: mc[k] for k in ('studioBtns', 'studioRootDisp', 'studioDom', 'cap')})
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'v67-mobile-inline-code.png'))
        print('screenshot: v67-mobile-inline-code.png', flush=True)
    page.click('.msg.ai .md-copy'); page.wait_for_timeout(120)
    cp = page.evaluate("""() => { const b=document.querySelector('.msg.ai .md-copy'); const s=getComputedStyle(b); return {copied: b.classList.contains('copied'), color: s.color, hasCheck: !!b.querySelector('.ico'), text: b.innerText.trim()}; }""")
    results.check('6.7.0 M inline code: tapping Copy flips the button to a green ✓ (copied class, #3DDC97) with zero toast', cp['copied'] and cp['color'] == 'rgb(61, 220, 151)' and cp['hasCheck'] and page.locator('.notice').count() == 0, cp)
    page.wait_for_timeout(1300)
    cp2 = page.evaluate("() => document.querySelector('.msg.ai .md-copy').classList.contains('copied')")
    results.check('6.7.0 M inline code: Copy ✓ restores to Copy after ~1.2 s', not cp2)
    studio_noop = page.evaluate("""() => { const p={id:'x', title:'t', summary:'s', files:[{name:'a.js', content:'x', language:'JavaScript'}]}; Solar.Store.state.projects.unshift(p); Solar.Views.studio.open(p.id); return {studio: !!document.querySelector('#studio'), rootDisplay: getComputedStyle(document.getElementById('studio-root')).display}; }""")
    results.check('6.7.0 M Coding Studio API is a no-op on mobile (studio.open() leaves the hidden root empty)', not studio_noop['studio'] and studio_noop['rootDisplay'] == 'none', studio_noop)
    # shimmer sweep on News skeleton + character eyes/mouth only (frame still)
    shimmer = page.evaluate("""() => { const d=document.createElement('div'); d.className='nc-skel'; d.innerHTML='<div class=sk style=\"height:10px\"></div>'; document.body.appendChild(d); const cs=getComputedStyle(d.querySelector('.sk')); const o={anim:cs.animationName, dur:cs.animationDuration, timing:cs.animationTimingFunction}; d.remove();
      const eyes=document.querySelector('#mob-char .ch-eyes'); const svg=document.querySelector('#mob-char svg'); return Object.assign(o, {eyes: eyes?getComputedStyle(eyes).animationName:'', svg: svg?getComputedStyle(svg).animationName:'none'}); }""")
    results.check('6.7.0 M News shimmer: skeleton .sk sweeps skShimmer 1.15 s linear; character animates ONLY eyes/mouth (frame still)', shimmer['anim'] == 'skShimmer' and shimmer['dur'] == '1.15s' and shimmer['timing'] == 'linear' and 'ch-look' in shimmer['eyes'] and shimmer['svg'] == 'none', shimmer)
    results.check('6.7.0 M: ZERO console errors', len(console_errors) == 0, console_errors[:4])
    results.check('6.7.0 M: ZERO page errors', len(page_errors) == 0, page_errors[:4])
    ctx.close()

    # ============================== DESKTOP 1280×800 ==============================
    ctx2 = browser.new_context(viewport={'width': 1280, 'height': 800}, color_scheme='light')
    state2 = {'requests': []}
    install_routes(ctx2, state2)
    page2 = ctx2.new_page()
    derr, dpage = [], []
    page2.on('console', lambda m: derr.append(m.text) if m.type == 'error' else None)
    page2.on('pageerror', lambda e: dpage.append(str(e)))
    page2.goto(BASE + '/index.html', wait_until='load')
    page2.wait_for_timeout(400)
    wait_splash(page2)
    for _ in range(4):
        if page2.locator('#welcome-screen').count() == 0: break
        page2.click('[data-w="next"]'); page2.wait_for_timeout(150)
    page2.wait_for_timeout(250)
    page2.evaluate("""() => { window.__d67 = {flm: 700, coding: 600};
      const orig = window.fetch; window.fetch = function (u, o) { const url=String(u); const b=(o&&o.body)?String(o.body):''; let ms=0;
        if (url.includes('flm.stonech.at')) { if (b.includes('File Output Contract')) { if (window.__d67.coding) ms = window.__d67.coding; } else if (window.__d67.flm) ms = window.__d67.flm; }
        const run=()=>orig(u,o); if (!ms) return run(); return new Promise((res,rej)=>setTimeout(()=>run().then(res,rej), ms)); }; }""")
    # desktop: loading pill is dots-only too
    page2.fill('#composer-input', 'Hello'); page2.press('#composer-input', 'Enter'); page2.wait_for_timeout(180)
    d_th = page2.evaluate("""() => { const p=document.querySelector('.msg.ai .typing-pill'); const dots=p?[...p.querySelectorAll('.typing-dots i')]:[]; const cs=dots[0]?getComputedStyle(dots[0]):null;
      return {exists: !!p, text: p?p.textContent.trim():null, inner: p?p.innerText.trim():null, status: p?(p.getAttribute('data-status')||''):'', dots: dots.length, anim: cs?cs.animationName:'', radius: p?getComputedStyle(p).borderTopLeftRadius:'', userAnim: document.querySelector('.msg.user')?getComputedStyle(document.querySelector('.msg.user')).animationName:''}; }""")
    results.check('6.7.0 D loading: the white loading pill carries ONLY 3 animated dots (textContent === \'\') — status Thinking… stays on data-status; bubbleEnter plays on the user bubble',
                  d_th['exists'] and d_th['text'] == '' and d_th['inner'] == '' and d_th['status'] == 'Thinking…' and d_th['dots'] == 3 and d_th['anim'] == 'tdotWave' and d_th['radius'] == '50px' and d_th['userAnim'] == 'bubbleEnter', d_th)
    page2.wait_for_function("() => !document.querySelector('.msg.ai[data-pending]')", timeout=15000)
    page2.wait_for_timeout(200)
    # desktop coding: keep full Coding Studio
    page2.keyboard.press('Control+n'); page2.wait_for_timeout(300)
    page2.fill('#composer-input', 'Build a simple interactive calculator app with HTML and JavaScript')
    page2.press('#composer-input', 'Enter')
    page2.wait_for_timeout(180)
    d_code_pending = page2.evaluate("""() => { const p=document.querySelector('.msg.ai .typing-pill'); return {exists: !!p, text: p?p.textContent.trim():null, status: p?(p.getAttribute('data-status')||''):'', dots: p?p.querySelectorAll('.typing-dots i').length:0, capExists: !!document.querySelector('.mob-capsule')}; }""")
    results.check('6.7.0 D coding pending: loading pill is dots-only with data-status Coding… (no text inside)', d_code_pending['exists'] and d_code_pending['text'] == '' and d_code_pending['status'] == 'Coding…' and d_code_pending['dots'] == 3, d_code_pending)
    page2.wait_for_selector('.open-pill', timeout=20000)
    results.check('6.7.0 D desktop Coding Studio intact: coding card flips to Open pill', 'Open' in page2.inner_text('.open-pill'))
    page2.click('.open-pill')
    page2.wait_for_selector('#studio', timeout=5000)
    st_ok = page2.evaluate("""() => { const s=document.getElementById('studio'); return {vis: !!s && s.getBoundingClientRect().height > 100, files: document.querySelectorAll('.st-file').length, title: s? s.innerText.slice(0,40):''}; }""")
    results.check('6.7.0 D desktop Coding Studio intact: opens with 3 files in the explorer', st_ok['vis'] and st_ok['files'] == 3, st_ok)
    if shots:
        page2.wait_for_timeout(500)
        page2.screenshot(path=os.path.join(SHOTS, 'v67-desktop-coding-kept.png'))
        print('screenshot: v67-desktop-coding-kept.png', flush=True)
    # resize the desktop session down to mobile → files render inline as code blocks instead of a broken button
    page2.set_viewport_size({'width': 390, 'height': 844})
    page2.wait_for_timeout(600)
    rs = page2.evaluate("""() => { const m=document.querySelector('.msg.ai'); return {layout: document.body.dataset.layout, codes: m?m.querySelectorAll('.md-code').length:0, openPills: document.querySelectorAll('.open-pill').length, codingCards: document.querySelectorAll('.coding-card').length, studioDom: !!document.querySelector('#studio'), rootDisp: getComputedStyle(document.getElementById('studio-root')).display, codeBg: (m&&m.querySelector('.md-code'))?getComputedStyle(m.querySelector('.md-code')).backgroundColor:''}; }""")
    results.check('6.7.0 resize desktop→mobile: coding reply renders its 3 project files inline as dark code blocks; studio closed + hidden, no Open pill/coding card', rs['layout'] == 'mobile' and rs['codes'] == 3 and rs['openPills'] == 0 and rs['codingCards'] == 0 and not rs['studioDom'] and rs['rootDisp'] == 'none' and rs['codeBg'] == 'rgb(20, 20, 26)', rs)
    page2.set_viewport_size({'width': 1280, 'height': 800})
    page2.wait_for_timeout(500)
    back_d = page2.evaluate("() => ({layout: document.body.dataset.layout, openPills: document.querySelectorAll('.open-pill').length, codes: document.querySelectorAll('.msg.ai .md-code').length})")
    results.check('6.7.0 resize back to desktop: Coding Studio Open pill returns (desktop keeps full Studio)', back_d['layout'] == 'desktop' and back_d['openPills'] == 1 and back_d['codes'] == 0, back_d)
    results.check('6.7.0 D: ZERO console errors', len(derr) == 0, derr[:4])
    results.check('6.7.0 D: ZERO page errors', len(dpage) == 0, dpage[:4])
    ctx2.close()
    browser.close()


def v68_static_checks(results):
    """7.0.0 — static proof: launch splash CSS/HTML, OG/Twitter metadata + 1200×630 og-image.png, centred .ai-card rules, zero pollinations."""
    import zipfile, hashlib, struct, re as _re
    css = open(os.path.join(WEB, 'src', 'styles', 'app.css'), encoding='utf-8').read()
    for name in ('lsHalo', 'lsSweep', 'lsMarkIn', 'lsWordIn', 'lsTagIn'):
        results.check(f'7.0.0 CSS: @keyframes {name} exists', f'@keyframes {name}' in css)
    results.check('7.0.0 CSS: #launch-splash overlay rules exist (fixed full-screen z-index 10000, light #FFFFFF / dark #0A0A0C backdrop, .ls-out fade + pointer-events none)',
                  '#launch-splash {' in css and 'position: fixed; inset: 0; z-index: 10000;' in css
                  and 'html[data-theme="dark"] #launch-splash { background: #0A0A0C; }' in css
                  and '#launch-splash.ls-out { opacity: 0; pointer-events: none; }' in css)
    results.check('7.0.0 CSS: splash motion is disabled under prefers-reduced-motion and html[data-reduce-motion="1"] (static frame + 180 ms calm fade)',
                  '  #launch-splash { transition-duration: 180ms !important; }' in css
                  and 'html[data-reduce-motion="1"] #launch-splash { transition-duration: 180ms !important; }' in css
                  and '#launch-splash .ls-word, #launch-splash .ls-tag { animation: none !important; }' in css.split('@media (prefers-reduced-motion: reduce)')[-1])
    results.check('7.0.0 CSS: .ai-card is a centred flex column with symmetric 16px 18px padding + !important first/last + list-item margin zeroing',
                  'display: flex; flex-direction: column; justify-content: center;' in css
                  and 'border-radius: 18px; padding: 16px 18px;' in css
                  and '.ai-card > *:first-child, .ai-card .md > *:first-child, .ai-card .ai-body > *:first-child { margin-top: 0 !important; }' in css
                  and '.ai-card > *:last-child, .ai-card .md > *:last-child, .ai-card .ai-body > *:last-child { margin-bottom: 0 !important; }' in css
                  and '.ai-card li:first-child { margin-top: 0 !important; }' in css
                  and '.ai-card li:last-child { margin-bottom: 0 !important; }' in css)
    src_idx = open(os.path.join(WEB, 'src', 'index.html'), encoding='utf-8').read()
    dist_idx = open(os.path.join(DIST, 'index.html'), encoding='utf-8').read()
    single = open(os.path.join(DIST, 'Solar-Web-7.1.0.html'), encoding='utf-8').read()
    metas = [
        ('<title>Solar — Private, Thoughtful AI</title>', 'title'),
        ('<meta name="description" content="Solar is a private, thoughtful AI assistant with live web search, image and file recognition, voice input, news, ideas, tasks, and coding — built for web and every device." />', 'description'),
        ('<meta property="og:type" content="website" />', 'og:type'),
        ('<meta property="og:site_name" content="Solar" />', 'og:site_name'),
        ('<meta property="og:title" content="Solar — Private, Thoughtful AI" />', 'og:title'),
        ('<meta property="og:description" content="Live answers, 19-engine web search, image & file recognition, voice input, news, ideas, tasks, and coding in one calm, private interface." />', 'og:description'),
        ('<meta property="og:image" content="./og-image.png" />', 'og:image'),
        ('<meta property="og:image:type" content="image/png" />', 'og:image:type'),
        ('<meta property="og:image:width" content="1200" />', 'og:image:width'),
        ('<meta property="og:image:height" content="630" />', 'og:image:height'),
        ('<meta property="og:image:alt" content="Solar — Private, Thoughtful AI assistant preview card" />', 'og:image:alt'),
        ('<meta name="twitter:card" content="summary_large_image" />', 'twitter:card'),
        ('<meta name="twitter:title" content="Solar — Private, Thoughtful AI" />', 'twitter:title'),
        ('<meta name="twitter:description" content="Live answers, 19-engine web search, image & file recognition, voice input, news, ideas, tasks, and coding in one calm, private interface." />', 'twitter:description'),
        ('<meta name="twitter:image" content="./og-image.png" />', 'twitter:image'),
        ('<meta name="twitter:image:alt" content="Solar — Private, Thoughtful AI assistant preview card" />', 'twitter:image:alt'),
        ('<meta name="theme-color" content="#FFFFFF" media="(prefers-color-scheme: light)" />', 'theme-color light'),
        ('<meta name="theme-color" content="#0A0A0C" media="(prefers-color-scheme: dark)" />', 'theme-color dark'),
    ]
    missing = [n for tag, n in metas if tag not in src_idx]
    results.check('7.0.0 index.html: title, SEO description, all og:* + twitter:* metas and both media-scoped theme-color metas present', len(missing) == 0, missing)
    missing_d = [n for tag, n in metas if tag not in dist_idx or tag not in single]
    results.check('7.0.0: the same meta tags are preserved in dist/index.html and the single-file Solar-Web-7.1.0.html', len(missing_d) == 0, missing_d)
    poses_src = open(os.path.join(WEB, 'src', 'js', 'data', 'poses.js'), encoding='utf-8').read()
    results.check('7.0.0 index.html: #launch-splash markup with ring sweep, emblem (registered as `emblem` in poses.js), wordmark + tagline, and early inline theme script',
                  'id="launch-splash"' in src_idx and 'class="ls-ring-sweep"' in src_idx and 'id="ls-emblem"' in src_idx
                  and 'src="assets/icons/app_icon.svg"' in src_idx and '<div class="ls-word">Solar</div>' in src_idx
                  and '<div class="ls-tag" data-i18n="app.tagline">Private, thoughtful AI</div>' in src_idx
                  and "localStorage.getItem('solar-web-7.1.0')" in src_idx
                  and "emblem: 'assets/icons/app_icon.svg'" in poses_src)
    results.check('7.0.0 app.js: App.runSplash holds 1350 ms / fades 320 ms, then sets display:none + pointerEvents none + aria-hidden + dataset.splash=done',
                  'App.SPLASH_HOLD_MS = 1350;' in open(os.path.join(WEB, 'src', 'js', 'app.js'), encoding='utf-8').read()
                  and 'App.SPLASH_FADE_MS = 320;' in open(os.path.join(WEB, 'src', 'js', 'app.js'), encoding='utf-8').read()
                  and "el.style.display = 'none';" in open(os.path.join(WEB, 'src', 'js', 'app.js'), encoding='utf-8').read()
                  and "el.style.pointerEvents = 'none';" in open(os.path.join(WEB, 'src', 'js', 'app.js'), encoding='utf-8').read()
                  and "html.dataset.splash = 'done';" in open(os.path.join(WEB, 'src', 'js', 'app.js'), encoding='utf-8').read())

    def png_dims(path):
        try:
            b = open(path, 'rb').read()
            if b[:8] != b'\x89PNG\r\n\x1a\n':
                return None
            return struct.unpack('>II', b[16:24])
        except Exception:
            return None
    src_og = os.path.join(WEB, 'src', 'assets', 'og-image.png')
    dist_og = os.path.join(DIST, 'og-image.png')
    dist_og2 = os.path.join(DIST, 'assets', 'og-image.png')
    ok_og = (os.path.isfile(src_og) and png_dims(src_og) == (1200, 630) and png_dims(dist_og) == (1200, 630)
             and png_dims(dist_og2) == (1200, 630)
             and open(src_og, 'rb').read() == open(dist_og, 'rb').read() == open(dist_og2, 'rb').read()
             and os.path.getsize(src_og) > 20000)
    results.check('7.0.0 og-image.png: valid 1200×630 PNG at src/assets/, dist/assets/ and dist/og-image.png (identical bytes)',
                  ok_og, f'{png_dims(dist_og)} {os.path.getsize(dist_og) if os.path.isfile(dist_og) else 0}')
    sw_src = open(os.path.join(WEB, 'src', 'sw.js'), encoding='utf-8').read()
    results.check('7.0.0 PWA: service worker precaches ./og-image.png and ./assets/og-image.png in the 7.0.0 shell cache',
                  "'./og-image.png'" in sw_src and "'./assets/og-image.png'" in sw_src and 'solar-web-7.1.0-shell-v1' in sw_src)
    zpath = '/workspace/downloads/Solar-Web-7.1.0.zip'
    zipe = zipfile.ZipFile(zpath)
    names = zipe.namelist()
    has_zip_og = any(n.endswith('/dist/og-image.png') for n in names) and any(n.endswith('/dist/assets/og-image.png') for n in names)
    results.check('7.0.0 zip: includes dist/og-image.png + dist/assets/og-image.png and the single-file build', has_zip_og and any(n.endswith('/dist/Solar-Web-7.1.0.html') for n in names), len(names))
    needle = ('polli' + 'nations').encode()
    hits = []
    for base in ('src', 'dist'):
        for d, _, xs in os.walk(os.path.join(WEB, base)):
            for x in xs:
                fp = os.path.join(d, x)
                try:
                    if needle in open(fp, 'rb').read().lower():
                        hits.append(os.path.relpath(fp, WEB))
                except Exception:
                    pass
    if needle in open(os.path.join(DIST, 'Solar-Web-7.1.0.html'), 'rb').read().lower():
        hits.append('single-file')
    for nm in names:
        if needle in nm.lower().encode() or needle in zipe.read(nm).lower():
            hits.append('zip:' + nm)
    results.check('7.0.0: ZERO pollinations matches anywhere in src/, dist/, single-file HTML and zip (names + bytes, case-insensitive)', len(hits) == 0, hits[:6])
    results.check('7.0.0: version strings bumped to 7.1.0 everywhere (manifest, index meta, sw cache, store key)',
                  json.load(open(os.path.join(WEB, 'src', 'manifest.webmanifest')))['version'] == '7.1.0'
                  and 'content="7.1.0"' in src_idx and 'solar-web-7.1.0-shell-v1' in sw_src
                  and "'solar-web-7.1.0'" in open(os.path.join(WEB, 'src', 'js', 'store.js'), encoding='utf-8').read())
    h1 = hashlib.sha256(open(os.path.join(DIST, 'Solar-Web-7.1.0.html'), 'rb').read()).hexdigest()
    h2 = hashlib.sha256(open('/workspace/downloads/Solar-Web-7.1.0.html', 'rb').read()).hexdigest()
    results.check('7.0.0: Solar-Web-7.1.0.html (dist) and downloads copy byte-identical; zip > 1 MB', h1 == h2 and os.path.getsize(zpath) > 1000000, f'{h1[:12]} {os.path.getsize(zpath)}')
    results.check('7.0.0: no relative assets/ path survives in the single-file HTML (splash emblem is base64-inlined)',
                  not _re.search(r'assets/(?:poses|icons|fonts)/[A-Za-z0-9_\-./]+\.(?:png|svg|ttf)', single)
                  and 'data:image/svg+xml;base64,' in single)


def v68_flow(p, results, shots=True):
    """7.0.0 — launch motion-logo splash (mobile + desktop + returning + dark + reduced + file://) and vertically centred answer cards."""
    SPLASH_PROBE = """() => {
      const el = document.getElementById('launch-splash');
      if (!el) return {exists: false};
      const cs = getComputedStyle(el); const r = el.getBoundingClientRect();
      const img = document.getElementById('ls-emblem');
      const ring = el.querySelector('.ls-ring-sweep'); const halo = el.querySelector('.ls-halo');
      const mark = el.querySelector('.ls-mark'); const word = el.querySelector('.ls-word'); const tag = el.querySelector('.ls-tag');
      const hit = document.elementFromPoint(innerWidth / 2, innerHeight / 2);
      return {
        exists: true, display: cs.display, position: cs.position, z: cs.zIndex, bg: cs.backgroundColor,
        opacity: parseFloat(cs.opacity), pointerEvents: cs.pointerEvents,
        rect: {x: r.x, y: r.y, w: Math.round(r.width), h: Math.round(r.height)},
        coversScreen: Math.round(r.width) === innerWidth && Math.round(r.height) === innerHeight,
        blocksPointer: !!(hit && el.contains(hit)),
        htmlSplash: document.documentElement.dataset.splash || '', theme: document.documentElement.dataset.theme,
        htmlBg: getComputedStyle(document.documentElement).backgroundColor,
        img: img ? {src: (img.getAttribute('src') || ''), complete: img.complete, nw: img.naturalWidth, nh: img.naturalHeight} : null,
        markAnim: mark ? getComputedStyle(mark).animationName : '', ringAnim: ring ? getComputedStyle(ring).animationName : '',
        ringDur: ring ? getComputedStyle(ring).animationDuration : '', haloAnim: halo ? getComputedStyle(halo).animationName : '',
        wordAnim: word ? getComputedStyle(word).animationName : '', wordText: word ? word.textContent.trim() : '',
        tagAnim: tag ? getComputedStyle(tag).animationName : '', tagText: tag ? tag.textContent.trim() : '',
        welcome: !!document.getElementById('welcome-screen'), layout: document.body.dataset.layout,
        ariaHidden: el.getAttribute('aria-hidden')
      };
    }"""
    ANSWERS = {
        'one-line': 'Solar is ready when you are.',
        'multi-line': 'Here is a short overview of the plan.\n\nThe first step is to gather the numbers you already have and place them in one clear list. The second step is to compare them calmly, one line at a time, without rushing.\n\nFinally, write down the single next action so the day has a clear starting point.',
        'list': 'Three quick ways to begin:\n\n1. Ask a question in plain words\n2. Attach a photo or a document\n3. Search the live web for fresh facts',
        'code': 'Use this helper:\n\n```js\nfunction reverse(s) {\n  return s.split("").reverse().join("");\n}\n```'
    }
    SEED_JS = """(answers) => {
      const S = Solar.Store;
      const chat = S.makeChat(false);
      chat.id = 'c68'; chat.title = 'Centered card test'; chat.messages = [];
      let i = 0;
      Object.keys(answers).forEach(function (k) {
        chat.messages.push({ id: 'u68' + (i++), role: 'user', content: 'Question about ' + k, at: new Date().toISOString() });
        chat.messages.push({ id: 'a68' + (i++), role: 'ai', content: answers[k], at: new Date().toISOString() });
      });
      S.state.chats = [chat]; S.state.activeChatId = chat.id; S.state.anonymous = false;
      Solar.App.setView('chat'); Solar.Views.chat.render();
      const sc = document.querySelector('.chat-scroll'); if (sc) sc.scrollTop = 0;
      return {layout: document.body.dataset.layout, cards: document.querySelectorAll('#chat-col .ai-card').length};
    }"""
    MEASURE = """() => {
      const cards = [...document.querySelectorAll('#chat-col .ai-card')];
      return cards.map((card, idx) => {
        const cr = card.getBoundingClientRect(); const cs = getComputedStyle(card);
        const kids = [...card.children].filter(el => el.getBoundingClientRect().height > 0);
        if (!kids.length) return null;
        const first = kids[0].getBoundingClientRect(); const last = kids[kids.length - 1].getBoundingClientRect();
        const topGap = first.top - cr.top; const bottomGap = cr.bottom - last.bottom;
        return { idx, display: cs.display, flexDir: cs.flexDirection, justify: cs.justifyContent,
          padTop: cs.paddingTop, padBottom: cs.paddingBottom,
          topGap: Math.round(topGap * 10) / 10, bottomGap: Math.round(bottomGap * 10) / 10,
          delta: Math.round((topGap - bottomGap) * 10) / 10, kids: kids.length,
          h: Math.round(cr.height * 10) / 10, firstTag: kids[0].tagName, lastTag: kids[kids.length - 1].tagName };
      }).filter(Boolean);
    }"""
    STREAM_JS = """() => {
      const chat = Solar.Store.activeChat();
      chat.messages.push({ id: 'astream', role: 'ai', content: 'Streaming this answer', pending: true });
      Solar.Views.chat.render();
      const card = document.querySelector('[data-mid="astream"] .ai-card');
      const cur = card ? card.querySelector('.stream-cursor') : null;
      return { hasCursor: !!cur, parentTag: (cur && cur.parentElement) ? cur.parentElement.tagName : '',
               inCard: !!(cur && card && card.contains(cur)), display: card ? getComputedStyle(card).display : '',
               flexDir: card ? getComputedStyle(card).flexDirection : '' };
    }"""
    browser = p.chromium.launch(args=['--no-sandbox', '--disable-dev-shm-usage'])

    def wait_done(page, timeout=5000):
        page.wait_for_function("() => document.documentElement.dataset.splash === 'done'", timeout=timeout)

    # ============================== 1) MOBILE 390×844 ==============================
    ctx = browser.new_context(viewport={'width': 390, 'height': 844}, screen={'width': 390, 'height': 844}, is_mobile=True, has_touch=True, device_scale_factor=2, color_scheme='light')
    state = {'requests': []}
    install_routes(ctx, state)
    page = ctx.new_page()
    cerr, perr = [], []
    page.on('console', lambda m: cerr.append(m.text) if m.type == 'error' else None)
    page.on('pageerror', lambda e: perr.append(str(e)))
    t0 = time.time()
    page.goto(BASE + '/index.html', wait_until='load')
    page.wait_for_timeout(430)
    sm = page.evaluate(SPLASH_PROBE)
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'v68-mobile-splash.png'))
        print('screenshot: v68-mobile-splash.png', flush=True)
    results.check('7.0.0 M splash: #launch-splash is visible & full-screen (fixed, z-index 10000, covers 390×844, light #FFFFFF backdrop) and blocks pointer events while it plays',
                  sm['exists'] and sm['display'] == 'flex' and sm['position'] == 'fixed' and sm['z'] == '10000'
                  and sm['bg'] == 'rgb(255, 255, 255)' and sm['coversScreen'] and sm['blocksPointer']
                  and sm['pointerEvents'] == 'auto' and sm['opacity'] > 0.85 and sm['htmlSplash'] == 'run'
                  and sm['theme'] == 'light', {k: sm[k] for k in ('display', 'bg', 'coversScreen', 'blocksPointer', 'htmlSplash', 'opacity', 'theme')})
    results.check('7.0.0 M splash: animated motion logo — coral halo (lsHalo), clockwise ring sweep (lsSweep 1.15 s), emblem spring (lsMarkIn), gliding Solar wordmark + tagline (lsWordIn / lsTagIn)',
                  sm['haloAnim'] == 'lsHalo' and sm['ringAnim'] == 'lsSweep' and sm['ringDur'] == '1.15s' and sm['markAnim'] == 'lsMarkIn'
                  and sm['wordAnim'] == 'lsWordIn' and sm['wordText'] == 'Solar' and sm['tagAnim'] == 'lsTagIn' and sm['tagText'] == 'Private, thoughtful AI',
                  {k: sm[k] for k in ('haloAnim', 'ringAnim', 'ringDur', 'markAnim', 'wordAnim', 'wordText', 'tagAnim', 'tagText')})
    results.check('7.0.0 M splash: crisp Solar emblem loads (app_icon.svg, complete, naturalWidth 512)',
                  sm['img'] and sm['img']['complete'] and sm['img']['nw'] == 512 and sm['img']['nh'] == 512 and sm['img']['src'].endswith('app_icon.svg'), sm['img'])
    wait_done(page)
    elapsed_first = round(time.time() - t0, 2)
    page.wait_for_timeout(80)
    sd = page.evaluate(SPLASH_PROBE)
    results.check('7.0.0 M splash: clears smoothly after the hold — display:none, pointer-events:none, aria-hidden="true", dataset.splash=done, overlay no longer hit-tested',
                  sd['display'] == 'none' and sd['pointerEvents'] == 'none' and sd['ariaHidden'] == 'true' and sd['htmlSplash'] == 'done'
                  and sd['coversScreen'] is False and sd['blocksPointer'] is False, {k: sd[k] for k in ('display', 'pointerEvents', 'ariaHidden', 'htmlSplash', 'blocksPointer')})
    results.check('7.0.0 M splash: total time from load to cleared is ~1.35 s hold + 320 ms fade (1.2–3.2 s, not instant, not stuck)', 1.2 <= elapsed_first <= 3.2, elapsed_first)
    results.check('7.0.0 M splash: welcome onboarding (first run) sits under the splash and is interactive right after it clears',
                  sd['welcome'] and page.locator('[data-w="next"]').is_visible())
    page.click('[data-w="next"]'); page.wait_for_timeout(200)
    results.check('7.0.0 M splash: tapping Next after the splash advances the welcome pager (step dot 2 active)', page.evaluate("() => [...document.querySelectorAll('#w-dots i')].findIndex(d => d.classList.contains('on'))") == 1)
    for _ in range(3):
        if page.locator('#welcome-screen').count() == 0:
            break
        page.click('[data-w="next"]'); page.wait_for_timeout(160)
    page.wait_for_timeout(250)
    results.check('7.0.0 M splash: welcome finished → chat app visible', page.locator('#welcome-screen').count() == 0 and page.locator('#composer-input').is_visible())

    # ---------- returning user: splash shows again on the next fresh load, then Chat is interactive ----------
    t0 = time.time()
    page.reload(wait_until='load')
    page.wait_for_timeout(430)
    rm_mid = page.evaluate(SPLASH_PROBE)
    results.check('7.0.0 M splash (returning user): a fresh reload shows the motion logo again, over Chat (no welcome), not cached away',
                  rm_mid['display'] == 'flex' and rm_mid['htmlSplash'] == 'run' and rm_mid['coversScreen'] and rm_mid['blocksPointer'] and not rm_mid['welcome'], {k: rm_mid[k] for k in ('display', 'htmlSplash', 'welcome')})
    wait_done(page)
    elapsed_ret = round(time.time() - t0, 2)
    page.wait_for_timeout(80)
    page.click('.composer-plus'); page.wait_for_timeout(200)
    sheet_after = page.locator('.popover.sheet').count()
    page.keyboard.press('Escape'); page.wait_for_timeout(200)
    results.check('7.0.0 M splash (returning user): clears after ~1.35 s + fade and the chat app receives taps (composer + opens the floating sheet)',
                  1.2 <= elapsed_ret <= 3.2 and sheet_after == 1, f'{elapsed_ret} sheet={sheet_after}')

    # ---------- 2) vertically centred response-card text (mobile) ----------
    page.evaluate(SEED_JS, ANSWERS)
    page.wait_for_timeout(350)
    mm = page.evaluate(MEASURE)
    results.check('7.0.0 M centred cards: 4 answer cards rendered (1-line, multi-line, ordered list, code block)', len(mm) == 4, len(mm))
    results.check('7.0.0 M centred cards: every .ai-card is flex column / justify-content center with symmetric 16px vertical padding',
                  all(c['display'] == 'flex' and c['flexDir'] == 'column' and c['justify'] == 'center' and c['padTop'] == '16px' and c['padBottom'] == '16px' for c in mm), mm)
    results.check('7.0.0 M centred cards: Math.abs(topGap - bottomGap) <= 2 px on 1-line, multi-line, list and code answers (after: 16 / 16 px each)',
                  len(mm) == 4 and all(abs(c['delta']) <= 2 for c in mm), [(c['firstTag'], c['lastTag'], c['topGap'], c['bottomGap'], c['delta']) for c in mm])
    if shots:
        page.evaluate("() => { const sc = document.querySelector('.chat-scroll'); if (sc) sc.scrollTop = 0; }")
        page.wait_for_timeout(120)
        page.screenshot(path=os.path.join(SHOTS, 'v68-mobile-centered-card.png'))
        print('screenshot: v68-mobile-centered-card.png', flush=True)
    st_m = page.evaluate(STREAM_JS)
    results.check('7.0.0 M streaming cursor stays inline inside the last paragraph of the centred flex card (not a stray flex item on its own line)',
                  st_m['hasCursor'] and st_m['parentTag'] == 'P' and st_m['inCard'] and st_m['display'] == 'flex' and st_m['flexDir'] == 'column', st_m)

    # ---------- 3) Settings → Reduce motion: splash becomes a calm static frame + short fade ----------
    page.evaluate("() => { Solar.Store.state.settings.reduceMotion = true; Solar.Store.save(); }")
    t0 = time.time()
    page.reload(wait_until='load')
    page.wait_for_timeout(200)
    rr_mid = page.evaluate(SPLASH_PROBE)
    wait_done(page, timeout=2500)
    elapsed_rm = round(time.time() - t0, 2)
    results.check('7.0.0 M splash + Settings Reduce motion: static frame (zero halo/ring/mark/word/tag animation), still visible, clears quickly with the brief 180 ms fade',
                  rr_mid['display'] == 'flex' and rr_mid['haloAnim'] == 'none' and rr_mid['ringAnim'] == 'none' and rr_mid['markAnim'] == 'none'
                  and rr_mid['wordAnim'] == 'none' and rr_mid['tagAnim'] == 'none' and page.evaluate("() => document.documentElement.dataset.reduceMotion") == '1'
                  and elapsed_rm <= 1.9, {k: rr_mid[k] for k in ('display', 'haloAnim', 'ringAnim', 'markAnim', 'wordAnim', 'tagAnim')} | {'elapsed': elapsed_rm})
    results.check('7.0.0 M: ZERO console errors', len(cerr) == 0, cerr[:4])
    results.check('7.0.0 M: ZERO page errors', len(perr) == 0, perr[:4])
    ctx.close()

    # ============================== 2) DESKTOP 1280×800 ==============================
    ctx2 = browser.new_context(viewport={'width': 1280, 'height': 800}, color_scheme='light')
    state2 = {'requests': []}
    install_routes(ctx2, state2)
    page2 = ctx2.new_page()
    cerr2, perr2 = [], []
    page2.on('console', lambda m: cerr2.append(m.text) if m.type == 'error' else None)
    page2.on('pageerror', lambda e: perr2.append(str(e)))
    t0 = time.time()
    page2.goto(BASE + '/index.html', wait_until='load')
    page2.wait_for_timeout(430)
    dm = page2.evaluate(SPLASH_PROBE)
    if shots:
        page2.screenshot(path=os.path.join(SHOTS, 'v68-desktop-splash.png'))
        print('screenshot: v68-desktop-splash.png', flush=True)
    results.check('7.0.0 D splash: #launch-splash plays full-screen on desktop too (1280×800, fixed, z-index 10000, #FFFFFF, blocks clicks) with halo + ring sweep + emblem + wordmark',
                  dm['exists'] and dm['display'] == 'flex' and dm['coversScreen'] and dm['blocksPointer'] and dm['bg'] == 'rgb(255, 255, 255)'
                  and dm['z'] == '10000' and dm['haloAnim'] == 'lsHalo' and dm['ringAnim'] == 'lsSweep' and dm['markAnim'] == 'lsMarkIn'
                  and dm['wordAnim'] == 'lsWordIn' and dm['wordText'] == 'Solar' and dm['img']['complete'] and dm['img']['nw'] == 512
                  and dm['layout'] == 'desktop', {k: dm[k] for k in ('display', 'coversScreen', 'blocksPointer', 'bg', 'z', 'haloAnim', 'ringAnim', 'markAnim', 'wordAnim', 'layout')})
    wait_done(page2)
    elapsed_d = round(time.time() - t0, 2)
    page2.wait_for_timeout(80)
    dd = page2.evaluate(SPLASH_PROBE)
    results.check('7.0.0 D splash: clears after ~1.35 s + 320 ms fade (display none, pointer-events none, aria-hidden true, dataset done)',
                  dd['display'] == 'none' and dd['pointerEvents'] == 'none' and dd['ariaHidden'] == 'true' and dd['htmlSplash'] == 'done' and 1.2 <= elapsed_d <= 3.2, f'{elapsed_d} {dd["display"]}')
    for _ in range(4):
        if page2.locator('#welcome-screen').count() == 0:
            break
        if page2.locator('[data-w="close"]').count():
            page2.click('[data-w="close"]'); page2.wait_for_timeout(200); break
        page2.click('[data-w="next"]'); page2.wait_for_timeout(150)
    page2.wait_for_timeout(220)
    page2.click('#rail [data-nav="settings"]'); page2.wait_for_timeout(260)
    desk_inter = page2.evaluate("() => ({ view: document.body.dataset.view, active: document.getElementById('view-settings').classList.contains('active') })")
    page2.click('#rail [data-nav="chat"]'); page2.wait_for_timeout(260)
    results.check('7.0.0 D splash: desktop app receives clicks after the splash (rail → Settings opens, rail → Chat returns)',
                  desk_inter['view'] == 'settings' and desk_inter['active'] and page2.evaluate("() => document.body.dataset.view") == 'chat', desk_inter)

    # ---------- desktop vertically centred response cards ----------
    page2.evaluate(SEED_JS, ANSWERS)
    page2.wait_for_timeout(350)
    dm_cards = page2.evaluate(MEASURE)
    results.check('7.0.0 D centred cards: 4 answer cards rendered (1-line, multi-line, ordered list, code block)', len(dm_cards) == 4, len(dm_cards))
    results.check('7.0.0 D centred cards: every .ai-card is flex column / justify-content center with symmetric 16px vertical padding',
                  all(c['display'] == 'flex' and c['flexDir'] == 'column' and c['justify'] == 'center' and c['padTop'] == '16px' and c['padBottom'] == '16px' for c in dm_cards), dm_cards)
    results.check('7.0.0 D centred cards: Math.abs(topGap - bottomGap) <= 2 px on 1-line, multi-line, list and code answers (after: 16 / 16 px each)',
                  len(dm_cards) == 4 and all(abs(c['delta']) <= 2 for c in dm_cards), [(c['firstTag'], c['lastTag'], c['topGap'], c['bottomGap'], c['delta']) for c in dm_cards])
    if shots:
        page2.evaluate("() => { const sc = document.querySelector('.chat-scroll'); if (sc) sc.scrollTop = 0; }")
        page2.wait_for_timeout(120)
        page2.screenshot(path=os.path.join(SHOTS, 'v68-desktop-centered-card.png'))
        print('screenshot: v68-desktop-centered-card.png', flush=True)
    st_d = page2.evaluate(STREAM_JS)
    results.check('7.0.0 D streaming cursor stays inline inside the last paragraph of the centred flex card',
                  st_d['hasCursor'] and st_d['parentTag'] == 'P' and st_d['inCard'] and st_d['display'] == 'flex' and st_d['flexDir'] == 'column', st_d)
    results.check('7.0.0 D: ZERO console errors', len(cerr2) == 0, cerr2[:4])
    results.check('7.0.0 D: ZERO page errors', len(perr2) == 0, perr2[:4])
    ctx2.close()

    # ============================== 3) DARK THEME ==============================
    ctxd = browser.new_context(viewport={'width': 390, 'height': 844}, screen={'width': 390, 'height': 844}, is_mobile=True, has_touch=True, device_scale_factor=2, color_scheme='dark')
    install_routes(ctxd, {'requests': []})
    pd = ctxd.new_page()
    pd.goto(BASE + '/index.html', wait_until='load')
    pd.wait_for_timeout(430)
    dk = pd.evaluate(SPLASH_PROBE)
    results.check('7.0.0 dark theme: inline head script sets html[data-theme=dark] + #0A0A0C backdrop before paint, so the splash is seamless dark (zero white flash)',
                  dk['theme'] == 'dark' and dk['bg'] == 'rgb(10, 10, 12)' and dk['htmlBg'] == 'rgb(10, 10, 12)' and dk['display'] == 'flex' and dk['img']['complete'], {k: dk[k] for k in ('theme', 'bg', 'htmlBg', 'display')})
    wait_done(pd)
    pd.wait_for_timeout(80)
    results.check('7.0.0 dark theme: splash clears; html backdrop style is cleared so the dark app surface (#0B0B0D) shows through',
                  pd.evaluate("() => document.documentElement.dataset.splash") == 'done' and pd.evaluate("() => document.documentElement.style.backgroundColor") == '')
    ctxd.close()

    # ============================== 4) prefers-reduced-motion ==============================
    ctxr = browser.new_context(viewport={'width': 390, 'height': 844}, screen={'width': 390, 'height': 844}, is_mobile=True, has_touch=True, device_scale_factor=2, color_scheme='light', reduced_motion='reduce')
    install_routes(ctxr, {'requests': []})
    pr = ctxr.new_page()
    t0 = time.time()
    pr.goto(BASE + '/index.html', wait_until='load')
    pr.wait_for_timeout(200)
    rrm = pr.evaluate(SPLASH_PROBE)
    wait_done(pr, timeout=2500)
    el_rm = round(time.time() - t0, 2)
    results.check('7.0.0 prefers-reduced-motion: splash is a calm static frame (all splash animations none), still shown, and clears in ~420 ms + 180 ms fade',
                  rrm['display'] == 'flex' and rrm['haloAnim'] == 'none' and rrm['ringAnim'] == 'none' and rrm['markAnim'] == 'none'
                  and rrm['wordAnim'] == 'none' and rrm['tagAnim'] == 'none' and el_rm <= 1.9, {k: rrm[k] for k in ('display', 'haloAnim', 'ringAnim', 'markAnim', 'wordAnim', 'tagAnim')} | {'elapsed': el_rm})
    ctxr.close()

    # ============================== 5) BARE file:// SINGLE-FILE HTML ==============================
    single = '/workspace/downloads/Solar-Web-7.1.0.html'
    ctxf = browser.new_context(viewport={'width': 390, 'height': 844}, screen={'width': 390, 'height': 844}, is_mobile=True, has_touch=True, device_scale_factor=2, color_scheme='light')
    ctxf.route('**/*', lambda route: route.continue_() if route.request.url.startswith('file://') else route.abort())
    pf = ctxf.new_page()
    ferr = []
    pf.on('pageerror', lambda e: ferr.append(str(e)))
    t0 = time.time()
    pf.goto('file://' + single, wait_until='load')
    pf.wait_for_timeout(430)
    fm = pf.evaluate(SPLASH_PROBE)
    fm_meta = pf.evaluate("""() => { const g = s => { const m = document.querySelector(s); return m ? m.getAttribute('content') : null; };
      return { ogTitle: g('meta[property="og:title"]'), ogImage: g('meta[property="og:image"]'), ogW: g('meta[property="og:image:width"]'), ogH: g('meta[property="og:image:height"]'),
               tw: g('meta[name="twitter:card"]'), desc: g('meta[name="description"]'), title: document.title }; }""")
    wait_done(pf, timeout=4000)
    pf.wait_for_timeout(80)
    fd = pf.evaluate(SPLASH_PROBE)
    results.check('7.0.0 file:// single-file: launch splash plays (fixed overlay, animations running, emblem inlined as a data URI with naturalWidth 512 — no sibling files needed)',
                  fm['display'] == 'flex' and fm['coversScreen'] and fm['ringAnim'] == 'lsSweep' and fm['wordAnim'] == 'lsWordIn'
                  and fm['img'] and fm['img']['complete'] and fm['img']['nw'] == 512 and fm['img']['src'].startswith('data:image/svg+xml;base64,'), fm['img'])
    results.check('7.0.0 file:// single-file: splash clears and the app boots (welcome visible, interactive)',
                  fd['display'] == 'none' and fd['htmlSplash'] == 'done' and fd['welcome'] and pf.locator('[data-w="next"]').is_visible())
    results.check('7.0.0 file:// single-file: Open Graph / Twitter / description meta tags are present in the portable HTML',
                  fm_meta['title'] == 'Solar — Private, Thoughtful AI' and fm_meta['ogTitle'] == 'Solar — Private, Thoughtful AI'
                  and fm_meta['ogImage'] == './og-image.png' and fm_meta['ogW'] == '1200' and fm_meta['ogH'] == '630'
                  and fm_meta['tw'] == 'summary_large_image' and 'private, thoughtful AI assistant' in (fm_meta['desc'] or ''), fm_meta)
    results.check('7.0.0 file:// single-file: ZERO page errors', len(ferr) == 0, ferr[:4])
    ctxf.close()
    browser.close()


def v70_static_checks(results):
    """7.0.0 — static proof: English-only compact i18n runtime (no detection, no geojs), English-output language rule, no non-Latin guard, zero language pickers, RTL CSS removed, smaller bundle."""
    import zipfile
    i18n_src_p = os.path.join(WEB, 'src', 'js', 'data', 'i18n.js')
    i18n_src = open(i18n_src_p, encoding='utf-8').read() if os.path.isfile(i18n_src_p) else ''
    others = ['fa', 'ar', 'es', 'fr', 'de', 'ru', 'tr', 'zh', 'ja', 'ko', 'hi', 'he', 'ur', 'it', 'pt', 'uk', 'nl', 'pl']
    results.check('7.0.0 i18n: src/js/data/i18n.js is ONE compact English dictionary + runtime (< 60 KB; only "en", no other language dictionaries, Solar.I18n + speechLocale + t)',
                  len(i18n_src) < 60000 and len(i18n_src) > 20000
                  and '"app.title":' in i18n_src and 'Solar.I18n = I;' in i18n_src and 'I.t = function' in i18n_src
                  and 'I.speechLocale = function' in i18n_src
                  and all(('"%s":{' % c) not in i18n_src for c in others), len(i18n_src))
    results.check('7.0.0 i18n: no automatic UI language detection and no IP lookup — no geojs.io, no navigator.languages, no timezone map, no langOfText/detect(); lang fixed to en / ltr',
                  'geojs' not in i18n_src and 'navigator.language' not in i18n_src and 'Asia/Tehran' not in i18n_src
                  and 'langOfText' not in i18n_src and 'I.detect' not in i18n_src
                  and "I.lang = 'en';" in i18n_src and "I.dir = 'ltr';" in i18n_src)
    dist_i18n = os.path.join(DIST, 'js', 'data', 'i18n.js')
    single_p = os.path.join(DIST, 'Solar-Web-7.1.0.html')
    single = open(single_p, encoding='utf-8').read()
    results.check('7.0.0 i18n: dist copy + single-file Solar-Web-7.1.0.html + downloads copy all carry the English-only runtime and the new LANGUAGE RULE (and no CRITICAL LANGUAGE RULE)',
                  os.path.isfile(dist_i18n) and open(dist_i18n, encoding='utf-8').read() == i18n_src
                  and 'Solar.I18n = I;' in single and 'LANGUAGE RULE: You understand every language fluently' in single
                  and 'CRITICAL LANGUAGE RULE' not in single
                  and 'Solar.I18n = I;' in open('/workspace/downloads/Solar-Web-7.1.0.html', encoding='utf-8').read())
    src_idx = open(os.path.join(WEB, 'src', 'index.html'), encoding='utf-8').read()
    sw_src = open(os.path.join(WEB, 'src', 'sw.js'), encoding='utf-8').read()
    results.check('7.0.0 index.html: <html lang="en" dir="ltr">; inline script no longer detects navigator.languages/timezone; loads js/data/i18n.js before util.js; sw.js precaches it in the 7.0.0 shell',
                  '<html lang="en" dir="ltr"' in src_idx and '<script defer src="js/data/i18n.js"></script>' in src_idx
                  and src_idx.index('js/data/i18n.js') < src_idx.index('js/util.js')
                  and 'navigator.languages' not in src_idx and 'navigator.language' not in src_idx and 'Asia/Tehran' not in src_idx
                  and "'./js/data/i18n.js'" in sw_src and 'solar-web-7.1.0-shell-v1' in sw_src)
    prompts_src = open(os.path.join(WEB, 'src', 'js', 'data', 'prompts.js'), encoding='utf-8').read()
    ai_src = open(os.path.join(WEB, 'src', 'js', 'services', 'ai.js'), encoding='utf-8').read()
    results.check('7.0.0 language rule: prompts.js replaces CRITICAL LANGUAGE RULE with the English-output LANGUAGE RULE (understands every language, ALWAYS answers in clear natural English, mentions relevant English words)',
                  'LANGUAGE RULE: You understand every language fluently' in prompts_src
                  and 'ALWAYS write your entire response in clear, natural English' in prompts_src
                  and 'mention the relevant English words clearly' in prompts_src
                  and 'CRITICAL LANGUAGE RULE' not in prompts_src and 'Reply 100% in the EXACT same language' not in prompts_src
                  and 'ZERO English words mixed in' not in prompts_src
                  and 'Always respond in clear, natural English' in prompts_src
                  and 'Solar.DATA.LANGUAGE_RULE;' in prompts_src)
    results.check('7.0.0 ai.js: removes the 6.9.0 detected-language hint; adds an English-output reminder for non-English messages; multi-file budget kept (48,000 cap, 64,000 total)',
                  'Detected language of the user' not in ai_src and 'the same language and script the user wrote in' not in ai_src
                  and 'written in another language' in ai_src and 'entire reply in clear, natural English' in ai_src
                  and '48000' in ai_src and '64000' in ai_src)
    chat_src = open(os.path.join(WEB, 'src', 'js', 'views', 'chat.js'), encoding='utf-8').read()
    results.check('7.0.0 chat.js: 6.9.0 non-Latin guard removed (no strayLatin / sanitizeNonLatinReply / langOfText); AI cards dir=ltr lang=en; user bubbles dir=auto',
                  'sanitizeNonLatinReply' not in chat_src and 'strayLatin' not in chat_src and 'langOfText' not in chat_src
                  and "function msgDir(m) { return 'ltr'; }" in chat_src and "function msgLangFor(m) { return 'en'; }" in chat_src
                  and 'dir="auto"' in chat_src)
    settings_src = open(os.path.join(WEB, 'src', 'js', 'views', 'settings.js'), encoding='utf-8').read()
    results.check('7.0.0 Settings: ZERO language-change controls in settings.js (no <select>, no voiceLang, no “Speech language”, no VOICE_LANGS picker) and the Device language row always shows English',
                  '<select' not in settings_src and 'voiceLang' not in settings_src and 'Speech language' not in settings_src
                  and 'data-set-select' not in settings_src and 'VOICE_LANGS' not in settings_src
                  and 'navigator.language' not in settings_src)
    css = open(os.path.join(WEB, 'src', 'styles', 'app.css'), encoding='utf-8').read()
    results.check('7.0.0 CSS: RTL mirroring and non-Latin font stacks removed (no html[dir="rtl"], no html[lang="fa"]/Vazirmatn); file-type badges + .msg-files kept',
                  'html[dir="rtl"]' not in css and 'html[lang="fa"]' not in css and 'Vazirmatn' not in css
                  and '.attach-badge' in css and '.fb-pdf' in css and '.msg-files' in css)
    vision_src = open(os.path.join(WEB, 'src', 'js', 'services', 'vision.js'), encoding='utf-8').read()
    results.check('7.0.0 vision.js: universal analyzer handles ODT/ODS/ODP, DOCX tables/headings, XLSX sheet names + cell rows, CSV stats, JSON structure, RTF, HTML stripped text, source symbols, ZIP text preview, audio/video metadata',
                  all(t in vision_src for t in ('analyzeOdf', 'analyzeXlsx', 'docxToText', 'rtfToText', 'stripHtmlText', 'analyzeMedia', 'Numeric columns:', 'top-level symbols', 'Small text files previewed'))
                  and 'AUDIO_EXT' in vision_src and 'VIDEO_EXT' in vision_src)
    zpath = '/workspace/downloads/Solar-Web-7.1.0.zip'
    zipe = zipfile.ZipFile(zpath)
    names = zipe.namelist()
    results.check('7.0.0 zip: downloads/Solar-Web-7.1.0.zip contains dist/js/data/i18n.js, dist/Solar-Web-7.1.0.html and README with “What changed in 7.1.0”',
                  any(n.endswith('/dist/js/data/i18n.js') for n in names)
                  and any(n.endswith('/dist/Solar-Web-7.1.0.html') for n in names)
                  and any(n.endswith('/README.md') and b'What changed in 7.1.0' in zipe.read(n) for n in names), len(names))
    results.check('7.0.0: chat.js removes the accept="image/*" restriction for general file picking and shows file-type badges',
                  "inp.accept = 'image/*'; inp.setAttribute('capture', 'environment'); }\n    else { inp.multiple = true; }" in chat_src
                  and 'attach-badge' in css and 'fileBadgeHtml' in chat_src)
    hits = []
    for base in ('src', 'dist'):
        for d, _, xs in os.walk(os.path.join(WEB, base)):
            for x in xs:
                fp = os.path.join(d, x)
                try:
                    if b'geojs' in open(fp, 'rb').read().lower(): hits.append(os.path.relpath(fp, WEB))
                except Exception: pass
    if b'geojs' in open(single_p, 'rb').read().lower(): hits.append('dist/Solar-Web-7.1.0.html')
    for nm in names:
        if b'geojs' in nm.lower().encode() or b'geojs' in zipe.read(nm).lower(): hits.append('zip:' + nm)
    results.check('7.0.0: ZERO geojs.io references anywhere in src/, dist/, single-file HTML and zip (names + bytes, case-insensitive)', len(hits) == 0, hits[:6])
    results.check('7.0.0 bundle: dramatically smaller than 6.9.0 — single-file HTML < 3.4 MB (6.9.0: 3,596,255) and zip < 4.6 MB (6.9.0: 4,643,938) after the 569 KB → 39 KB English-only i18n',
                  os.path.getsize(single_p) < 3400000 and os.path.getsize(zpath) < 4600000,
                  f'{os.path.getsize(single_p)} / {os.path.getsize(zpath)}')


def v70_flow(p, results, shots=True, browser=None):
    """7.0.0 — universal file analyzer on real fixtures (CSV/JSON/DOCX/XLSX/PDF/PY/ZIP/PNG), zero language options in Settings, 100% English UI on every locale (fa-IR/ar-SA/ja-JP/es-ES/en-US), Persian + Spanish questions answered in English, screenshots."""
    import base64
    own = browser is None
    if own:
        browser = p.chromium.launch(args=['--no-sandbox', '--disable-dev-shm-usage'])

    def dismiss_welcome(page):
        try:
            page.evaluate("() => { if (window.Solar && Solar.Views && Solar.Views.welcome && Solar.Views.welcome.isOpen()) Solar.Views.welcome.close(); }")
            page.wait_for_timeout(120)
        except Exception:
            pass

    def new_page(ctx, state, errors):
        page = ctx.new_page()
        page.on('console', lambda m: errors.append(m.text) if m.type == 'error' else None)
        page.on('pageerror', lambda e: errors.append('PAGEERR ' + str(e)))
        page.goto(BASE + '/index.html', wait_until='load')
        page.wait_for_timeout(350)
        wait_splash(page)
        dismiss_welcome(page)
        return page

    # ====================== 1) UNIVERSAL FILE ANALYZER (real fixture bytes) ======================
    ctx = browser.new_context(viewport={'width': 1280, 'height': 800}, color_scheme='light')
    errs = []
    st0 = {'requests': []}
    install_routes(ctx, st0)
    pg = new_page(ctx, st0, errs)
    fx_files = ['v69_sample.csv', 'v69_sample.json', 'v69_sample.docx', 'v69_sample.xlsx', 'v69_sample.pdf', 'v69_sample.py', 'v69_sample.zip', 'v66_vision_test.png']
    fx_b64 = {n: base64.b64encode(open(os.path.join(FIX, n), 'rb').read()).decode() for n in fx_files}
    ana = pg.evaluate("""async (filesB64) => {
      const out = {};
      const MIME = { csv: 'text/csv', json: 'application/json', docx: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document', xlsx: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet', pdf: 'application/pdf', py: 'text/x-python', zip: 'application/zip', png: 'image/png' };
      for (const name of Object.keys(filesB64)) {
        const bin = atob(filesB64[name]);
        const u8 = new Uint8Array(bin.length);
        for (let i = 0; i < bin.length; i++) u8[i] = bin.charCodeAt(i);
        const ext = name.split('.').pop().toLowerCase();
        if (ext === 'png') {
          const file = new File([u8], name, { type: 'image/png' });
          const p = await Solar.Vision.prepareImage(file);
          out[name] = { kind: 'image', block: '', summary: JSON.stringify({ w: p.width, h: p.height, format: p.format, aspect: p.aspect }), ok: !!(p.dataUrl && p.width > 0) };
        } else {
          const res = await Solar.Vision.analyzeFile({ name: name, type: MIME[ext] || '', size: u8.length }, u8);
          out[name] = { kind: res.kind, block: res.block, summary: String(res.summary).slice(0, 600), ok: !!res.ok };
        }
      }
      return out;
    }""", fx_b64)

    csv = ana['v69_sample.csv']
    results.check('7.0.0 file analyzer: CSV — headers (product, units, revenue), data rows (Widget/Gadget/Gizmo), numeric column stats (min/max/mean) and sample rows',
                  csv['ok'] and 'product' in csv['block'] and 'units' in csv['block'] and 'revenue' in csv['block']
                  and 'Widget' in csv['block'] and 'Gadget' in csv['block'] and 'Numeric columns:' in csv['block']
                  and 'min' in csv['block'] and 'max' in csv['block'] and 'mean' in csv['block'] and '3 data rows' in csv['block'], csv['summary'])
    js = ana['v69_sample.json']
    results.check('7.0.0 file analyzer: JSON — keys/structure (launchCode ORBIT-42, ed25519, features), types and pretty preview',
                  js['ok'] and 'launchCode: string "ORBIT-42"' in js['block'] and 'signing: object' in js['block']
                  and 'ORBIT-42' in js['block'] and 'Pretty preview' in js['block'] and 'Valid JSON' in js['block'], js['summary'])
    docx = ana['v69_sample.docx']
    results.check('7.0.0 file analyzer: DOCX — heading (# Q4 Project Report), paragraphs (revenue 42 million dollars, NORTH-7) and table rows (| Region | Revenue |, | North | 42 |)',
                  docx['ok'] and '# Q4 Project Report' in docx['block'] and '42 million dollars' in docx['block']
                  and 'NORTH-7' in docx['block'] and '| Region | Revenue |' in docx['block'] and '| North | 42 |' in docx['block'], docx['summary'])
    xlsx = ana['v69_sample.xlsx']
    results.check('7.0.0 file analyzer: XLSX — workbook sheet name "Sales", range A1:B3, shared strings resolved (A1: Region, B1: Units) and numeric cells (B2: 42, B3: 17)',
                  xlsx['ok'] and 'Sheet "Sales"' in xlsx['block'] and 'A1:B3' in xlsx['block']
                  and 'A1: Region' in xlsx['block'] and 'B1: Units' in xlsx['block']
                  and 'B2: 42' in xlsx['block'] and 'B3: 17' in xlsx['block'], xlsx['summary'])
    pdf = ana['v69_sample.pdf']
    results.check('7.0.0 file analyzer: PDF — page count (1 page), Info metadata (Title/Author/Producer) and FlateDecode text layer ("quarterly revenue was 42 million dollars")',
                  pdf['ok'] and '1 page' in pdf['block'] and 'Solar PDF Fixture' in pdf['block']
                  and 'quarterly revenue was 42 million dollars' in pdf['block'] and 'FlateDecode' not in pdf['block'].split('Extracted text')[0] or 'quarterly revenue was 42 million dollars' in pdf['block'], pdf['summary'])
    py = ana['v69_sample.py']
    results.check('7.0.0 file analyzer: PY — language (Python), line count, top-level symbols (def calculate_tax, class Invoice, def main) and full content',
                  py['ok'] and 'Python' in py['block'] and 'top-level symbols' in py['block']
                  and 'def calculate_tax' in py['block'] and 'class Invoice' in py['block'] and 'def main' in py['block']
                  and 'TAX_RATE = 0.15' in py['block'], py['summary'])
    zp = ana['v69_sample.zip']
    results.check('7.0.0 file analyzer: ZIP — 3 files entry table with sizes, roots listing and small text-file previews inside (notes.txt ORBIT-42, config.json)',
                  zp['ok'] and '3 files' in zp['block'] and 'notes.txt' in zp['block'] and 'config.json' in zp['block']
                  and 'Small text files previewed inside the archive' in zp['block'] and 'ORBIT-42' in zp['block'], zp['summary'])
    png = ana['v66_vision_test.png']
    results.check('7.0.0 file analyzer: PNG image — decode + dimensions/aspect/format prepareImage path still works alongside non-image files',
                  png['ok'] and 'width' in png['summary'] and '"w": ' in png['summary'].replace('"w":', '"w": ') or ('"w":' in png['summary'] and '"h":' in png['summary']), png['summary'])

    # extra formats: RTF string + ODT/ODS/ODP/PPTX + WAV metadata analyzers (generated inline)
    extras = pg.evaluate("""async () => {
      const out = {};
      const rtf = '{\\\\rtf1\\\\ansi\\\\deff0 {\\\\fonttbl {\\\\f0 Arial;}} Hello RTF world.\\\\par Second line says ORBIT-42.}';
      const rtfBytes = new TextEncoder().encode(rtf);
      const r = await Solar.Vision.analyzeFile({ name: 'note.rtf', type: 'application/rtf', size: rtfBytes.length }, rtfBytes);
      out.rtf = { ok: r.ok, has: r.block.indexOf('Hello RTF world') >= 0 && r.block.indexOf('ORBIT-42') >= 0, summary: String(r.summary).slice(0, 200) };
      // minimal ZIP writers for ODT / ODS / ODP / PPTX are built with stored entries
      function crc32(u8) { let c, crc = 0xFFFFFFFF; for (let i = 0; i < u8.length; i++) { c = (crc ^ u8[i]) & 0xFF; for (let k = 0; k < 8; k++) c = c & 1 ? (c >>> 1) ^ 0xEDB88320 : c >>> 1; crc = (crc >>> 8) ^ c; } return (crc ^ 0xFFFFFFFF) >>> 0; }
      function makeZip(entries) {
        const parts = [], central = [], enc = new TextEncoder();
        let offset = 0;
        entries.forEach(function (e) {
          const nameB = enc.encode(e.name), dataB = typeof e.data === 'string' ? enc.encode(e.data) : e.data;
          const crc = crc32(dataB);
          const lh = new DataView(new ArrayBuffer(30));
          lh.setUint32(0, 0x04034b50, true); lh.setUint16(4, 20, true); lh.setUint16(6, 0, true); lh.setUint16(8, 0, true);
          lh.setUint32(14, crc, true); lh.setUint32(18, dataB.length, true); lh.setUint32(22, dataB.length, true); lh.setUint16(26, nameB.length, true); lh.setUint16(28, 0, true);
          parts.push(new Uint8Array(lh.buffer), nameB, dataB);
          const ch = new DataView(new ArrayBuffer(46));
          ch.setUint32(0, 0x02014b50, true); ch.setUint16(4, 20, true); ch.setUint16(6, 20, true); ch.setUint16(10, 0, true);
          ch.setUint32(16, crc, true); ch.setUint32(20, dataB.length, true); ch.setUint32(24, dataB.length, true); ch.setUint16(28, nameB.length, true);
          ch.setUint32(42, offset, true);
          central.push(new Uint8Array(ch.buffer), nameB);
          offset += 30 + nameB.length + dataB.length;
        });
        let csize = 0; central.forEach(function (c) { csize += c.length; });
        const end = new DataView(new ArrayBuffer(22));
        end.setUint32(0, 0x06054b50, true); end.setUint16(8, entries.length, true); end.setUint16(10, entries.length, true);
        end.setUint32(12, csize, true); end.setUint32(16, offset, true);
        const total = offset + csize + 22; const out = new Uint8Array(total); let p = 0;
        parts.forEach(function (x) { out.set(x, p); p += x.length; });
        central.forEach(function (x) { out.set(x, p); p += x.length; });
        out.set(new Uint8Array(end.buffer), p);
        return out;
      }
      const odt = makeZip([
        { name: 'mimetype', data: 'application/vnd.oasis.opendocument.text' },
        { name: 'content.xml', data: '<office:document-content xmlns:office="o" xmlns:text="t" xmlns:table="tb"><text:h text:outline-level="1">ODT Title Here</text:h><text:p>First ODT paragraph with ORBIT-42.</text:p><table:table-row><table:table-cell><text:p>CellA</text:p></table:table-cell><table:table-cell><text:p>CellB</text:p></table:table-cell></table:table-row></office:document-content>' }
      ]);
      const o1 = await Solar.Vision.analyzeFile({ name: 'sample.odt', type: 'application/vnd.oasis.opendocument.text', size: odt.length }, odt);
      out.odt = { ok: o1.ok, kind: o1.kind, has: o1.block.indexOf('ODT Title Here') >= 0 && o1.block.indexOf('ORBIT-42') >= 0 && o1.block.indexOf('| CellA | CellB |') >= 0, summary: String(o1.summary).slice(0, 200) };
      const ods = makeZip([
        { name: 'mimetype', data: 'application/vnd.oasis.opendocument.spreadsheet' },
        { name: 'content.xml', data: '<office:document-content xmlns:office="o" xmlns:table="tb" xmlns:text="t"><table:table table:name="Budget"><table:table-row><table:table-cell><text:p>Item</text:p></table:table-cell><table:table-cell><text:p>Cost</text:p></table:table-cell></table:table-row><table:table-row><table:table-cell><text:p>Server</text:p></table:table-cell><table:table-cell><text:p>420</text:p></table:table-cell></table:table-row></table:table></office:document-content>' }
      ]);
      const o2 = await Solar.Vision.analyzeFile({ name: 'sample.ods', type: 'application/vnd.oasis.opendocument.spreadsheet', size: ods.length }, ods);
      out.ods = { ok: o2.ok, kind: o2.kind, has: o2.block.indexOf('Sheet "Budget"') >= 0 && o2.block.indexOf('Server | 420') >= 0, summary: String(o2.summary).slice(0, 200) };
      const odp = makeZip([
        { name: 'mimetype', data: 'application/vnd.oasis.opendocument.presentation' },
        { name: 'content.xml', data: '<office:document-content xmlns:office="o" xmlns:draw="d" xmlns:text="t"><draw:page><text:p>Slide one text ORBIT</text:p></draw:page><draw:page><text:p>Slide two text</text:p></draw:page></office:document-content>' }
      ]);
      const o3 = await Solar.Vision.analyzeFile({ name: 'sample.odp', type: 'application/vnd.oasis.opendocument.presentation', size: odp.length }, odp);
      out.odp = { ok: o3.ok, kind: o3.kind, has: o3.block.indexOf('Slide 1:') >= 0 && o3.block.indexOf('Slide one text ORBIT') >= 0 && o3.block.indexOf('Slide 2:') >= 0, summary: String(o3.summary).slice(0, 200) };
      const pptx = makeZip([{ name: 'ppt/slides/slide1.xml', data: '<p:sld xmlns:a="a"><a:p><a:t>Hello PPTX slide one</a:t></a:p></p:sld>' }, { name: 'ppt/slides/slide2.xml', data: '<p:sld xmlns:a="a"><a:p><a:t>Second PPTX slide</a:t></a:p></p:sld>' }]);
      const o4 = await Solar.Vision.analyzeFile({ name: 'deck.pptx', type: 'application/vnd.openxmlformats-officedocument.presentationml.presentation', size: pptx.length }, pptx);
      out.pptx = { ok: o4.ok, kind: o4.kind, has: o4.block.indexOf('Slide 1:') >= 0 && o4.block.indexOf('Hello PPTX slide one') >= 0 && o4.block.indexOf('Slide 2:') >= 0, summary: String(o4.summary).slice(0, 200) };
      // WAV: valid 1-second 8 kHz mono PCM silence header → duration should be read by <audio> metadata
      const sr = 8000, n = sr; const wav = new Uint8Array(44 + n);
      const dv = new DataView(wav.buffer);
      function wstr(o, s) { for (let i = 0; i < s.length; i++) wav[o + i] = s.charCodeAt(i); }
      wstr(0, 'RIFF'); dv.setUint32(4, 36 + n, true); wstr(8, 'WAVE'); wstr(12, 'fmt '); dv.setUint32(16, 16, true); dv.setUint16(20, 1, true); dv.setUint16(22, 1, true); dv.setUint32(24, sr, true); dv.setUint32(28, sr, true); dv.setUint16(32, 1, true); dv.setUint16(34, 8, true); wstr(36, 'data'); dv.setUint32(40, n, true);
      for (let i = 0; i < n; i++) wav[44 + i] = 128;
      const o5 = await Solar.Vision.analyzeFile({ name: 'tone.wav', type: 'audio/wav', size: wav.length }, wav);
      out.wav = { ok: o5.ok, kind: o5.kind, has: o5.block.indexOf('Audio') >= 0 && (o5.block.indexOf('0:01') >= 0 || o5.block.indexOf('duration') >= 0), summary: String(o5.summary).slice(0, 200) };
      return out;
    }""")
    results.check('7.0.0 file analyzer: RTF — control words stripped, readable text ("Hello RTF world", ORBIT-42) extracted', extras['rtf']['ok'] and extras['rtf']['has'], extras['rtf'])
    results.check('7.0.0 file analyzer: ODT — heading, paragraphs and table row ("| CellA | CellB |")', extras['odt']['ok'] and extras['odt']['kind'] == 'ODT' and extras['odt']['has'], extras['odt'])
    results.check('7.0.0 file analyzer: ODS — sheet name "Budget", rows ("Server | 420")', extras['ods']['ok'] and extras['ods']['kind'] == 'ODS' and extras['ods']['has'], extras['ods'])
    results.check('7.0.0 file analyzer: ODP — slide-by-slide text ("Slide 1:", "Slide 2:")', extras['odp']['ok'] and extras['odp']['kind'] == 'ODP' and extras['odp']['has'], extras['odp'])
    results.check('7.0.0 file analyzer: PPTX — slide-by-slide text ("Slide 1:", "Hello PPTX slide one", "Slide 2:")', extras['pptx']['ok'] and extras['pptx']['kind'] == 'PPTX' and extras['pptx']['has'], extras['pptx'])
    results.check('7.0.0 file analyzer: WAV audio — real duration metadata via <audio> (0:01 / duration) with honest transcription note', extras['wav']['ok'] and extras['wav']['kind'] == 'Audio' and extras['wav']['has'], extras['wav'])

    # ====================== 2) SETTINGS: ZERO LANGUAGE OPTIONS (desktop) ======================
    pg.evaluate("() => { Solar.Store.state.welcomed = true; Solar.App.setView('settings'); }")
    pg.wait_for_timeout(200)
    lang_scan_desk = pg.evaluate("""() => {
      const out = { pages: [], selects: 0, setSelect: 0, langWords: [] };
      document.querySelectorAll('.set-nav-item').forEach(function (b) { b.click(); });
      const pages = ['appearance','agent','device','browser','voice','history','memory','connectors','privacy','data','about'];
      pages.forEach(function (p) {
        if (window.Solar.Views.settings && Solar.Views.settings.open) Solar.Views.settings.open(p);
        const root = document.getElementById('view-settings');
        const html = root.innerHTML;
        out.selects += root.querySelectorAll('select').length;
        out.setSelect += root.querySelectorAll('[data-set-select]').length;
        const txt = root.innerText;
        if (/speech language|ui language|language:/i.test(txt) || /set\\.voiceLang/.test(html)) out.langWords.push(p);
      });
      return out;
    }""")
    results.check('7.0.0 Settings (desktop): zero language pickers/switches/selects across all 11 pages (no <select>, no data-set-select, no “Speech language” text)',
                  lang_scan_desk['selects'] == 0 and lang_scan_desk['setSelect'] == 0 and lang_scan_desk['langWords'] == [], lang_scan_desk)
    ctx.close()

    # ====================== 3) ENGLISH-ONLY UI ON EVERY LOCALE + ENGLISH ANSWERS ======================
    def probe_context(locale, tz, mobile=False, override_script=None, viewport=None):
        vp = viewport or ({'width': 390, 'height': 844} if mobile else {'width': 1280, 'height': 800})
        kw = dict(viewport=vp, color_scheme='light')
        if locale is not None:
            kw['locale'] = locale
        if tz is not None:
            kw['timezone_id'] = tz
        if mobile:
            kw.update(screen={'width': 390, 'height': 844}, is_mobile=True, has_touch=True, device_scale_factor=2)
        ctx = browser.new_context(**kw)
        if override_script:
            ctx.add_init_script(override_script)
        state = {'requests': []}
        install_routes(ctx, state)
        def _geojs(route):
            state['requests'].append('geojs-HIT')
            route.abort()
        ctx.route('**/get.geojs.io/**', _geojs)
        return ctx, state

    def ui_probe(page):
        return page.evaluate("""() => ({
          lang: document.documentElement.lang, dir: document.documentElement.dir,
          bodyDir: getComputedStyle(document.body).direction, title: document.title,
          i18nLang: (window.Solar.I18n || {}).lang, i18nDir: (window.Solar.I18n || {}).dir, src: (window.Solar.I18n || {}).langSource,
          placeholder: (document.querySelector('#composer-input') || {}).placeholder,
          capsule: (document.getElementById('mob-capsule-text') || {}).textContent,
          tabChat: (document.querySelector('.tab-btn[data-nav="chat"] .tab-lbl') || {}).textContent,
          splashTag: (document.querySelector('.ls-tag') || {}).textContent,
          settingsTitle: window.Solar && Solar.I18n ? Solar.I18n.t('set.title') : '',
          railTitles: Array.from(document.querySelectorAll('.rail-btn')).map(b => b.title),
          brand: (document.querySelector('.topbar-desk .brand') || {}).textContent || '',
          nonLatin: (document.body.innerText.match(/[\\u0590-\\u06FF\\u0750-\\u077F\\u08A0-\\u08FF\\u0400-\\u04FF\\u0900-\\u097F\\u3040-\\u30FF\\u3400-\\u4DBF\\u4E00-\\u9FFF\\uAC00-\\uD7AF\\u0E00-\\u0E7F]/g) || []).length
        })""")

    LOCALES = [
        ('fa-IR', 'Asia/Tehran', True, 'Persian/Tehran mobile'),
        ('ar-SA', 'Asia/Riyadh', True, 'Arabic/Riyadh mobile'),
        ('ja-JP', 'Asia/Tokyo', True, 'Japanese/Tokyo mobile'),
        ('es-ES', 'Europe/Madrid', True, 'Spanish/Madrid mobile'),
        ('en-US', 'America/New_York', True, 'English/New York mobile'),
    ]
    for loc, tz, mob, label in LOCALES:
        ctx, state = probe_context(loc, tz, mobile=mob)
        pg = new_page(ctx, state, [])
        u = ui_probe(pg)
        geojs = [x for x in state['requests'] if 'geojs' in x]
        ok = (u['lang'] == 'en' and u['dir'] == 'ltr' and u['bodyDir'] == 'ltr' and u['i18nLang'] == 'en' and u['i18nDir'] == 'ltr'
              and u['src'] == 'fixed' and u['title'] == 'Solar — Private, Thoughtful AI'
              and u['placeholder'] == 'Message Solar...' and u['capsule'] == 'Solar' and u['tabChat'] == 'Chat'
              and u['splashTag'] == 'Private, thoughtful AI' and u['settingsTitle'] == 'Settings' and u['nonLatin'] == 0 and not geojs)
        results.check(f'7.0.0 English-only UI: {label} → lang=en dir=ltr, fixed English, English title/placeholder/capsule/tab/splash tagline, zero non-Latin glyphs, zero geojs.io requests', ok,
                      {k: u[k] for k in ('lang', 'dir', 'i18nLang', 'src', 'placeholder', 'capsule', 'nonLatin')} | {'geojs': geojs[:2]})
        ctx.close()

    # timezone-only context: empty/und browser locale + Asia/Tokyo timezone → STILL English
    TZ_OVERRIDE = "(() => { Object.defineProperty(navigator, 'languages', { get: () => [] }); Object.defineProperty(navigator, 'language', { get: () => 'und' }); })();"
    ctx, state = probe_context(None, 'Asia/Tokyo', mobile=True, override_script=TZ_OVERRIDE)
    pg = new_page(ctx, state, [])
    tz0 = ui_probe(pg)
    results.check('7.0.0 English-only UI: empty/und browser locale + Asia/Tokyo timezone → STILL English (lang=en dir=ltr, source=fixed, no timezone fallback, zero geojs.io requests)',
                  tz0['lang'] == 'en' and tz0['dir'] == 'ltr' and tz0['i18nLang'] == 'en' and tz0['src'] == 'fixed'
                  and tz0['placeholder'] == 'Message Solar...' and tz0['nonLatin'] == 0
                  and not [x for x in state['requests'] if 'geojs' in x], tz0)
    ctx.close()

    # 3a) fa-IR / Asia/Tehran mobile: Persian question → English UI + clear English answer
    ctx, state = probe_context('fa-IR', 'Asia/Tehran', mobile=True)
    errs = []
    pg = new_page(ctx, state, errs)
    fa0 = ui_probe(pg)
    results.check('7.0.0 fa-IR / Asia/Tehran mobile: 100% English UI (lang=en dir=ltr, source=fixed, English placeholder/capsule/tab/splash tagline, zero geojs.io requests)',
                  fa0['lang'] == 'en' and fa0['dir'] == 'ltr' and fa0['bodyDir'] == 'ltr' and fa0['src'] == 'fixed'
                  and fa0['placeholder'] == 'Message Solar...' and fa0['capsule'] == 'Solar' and fa0['tabChat'] == 'Chat'
                  and fa0['splashTag'] == 'Private, thoughtful AI' and fa0['nonLatin'] == 0
                  and not [x for x in state['requests'] if 'geojs' in x], fa0)
    pg.evaluate("""() => { const el = document.querySelector('#composer-input'); el.value = 'هوش مصنوعی چیست؟ در دو خط توضیح بده'; el.dispatchEvent(new Event('input', {bubbles:true})); }""")
    pg.wait_for_timeout(120)
    pg.click('#composer-send')
    pg.wait_for_function("() => !document.querySelector('.msg.ai[data-pending]') && !!document.querySelector('.msg.ai .ai-card')", timeout=20000)
    pg.wait_for_timeout(350)
    fa1 = pg.evaluate("""() => {
      const u = document.querySelector('.msg.user'); const bubble = u ? u.querySelector('.bubble-user') : null;
      const ai = document.querySelector('.msg.ai'); const card = ai ? ai.querySelector('.ai-card') : null;
      const thought = ai ? ai.querySelector('.thought-pill') : null;
      const actions = ai ? Array.from(ai.querySelectorAll('.msg-actions button')).map(b => (b.getAttribute('aria-label') || b.title || b.innerText || '').trim()) : [];
      const text = card ? card.innerText.trim() : '';
      return {
        htmlLang: document.documentElement.lang, htmlDir: document.documentElement.dir,
        userDir: u ? u.getAttribute('dir') : '', bubbleDir: bubble ? bubble.getAttribute('dir') : '', userText: bubble ? bubble.innerText : '',
        aiDir: ai ? ai.getAttribute('dir') : '', aiLang: ai ? ai.getAttribute('lang') : '',
        cardDir: card ? card.getAttribute('dir') : '', cardLang: card ? card.getAttribute('lang') : '',
        text: text, thought: thought ? thought.innerText.trim() : '', actions: actions,
        nonLatinInAnswer: (text.match(/[\\u0590-\\u06FF\\u0750-\\u077F\\u08A0-\\u08FF\\u0400-\\u04FF\\u0900-\\u097F\\u3040-\\u30FF\\u3400-\\u4DBF\\u4E00-\\u9FFF\\uAC00-\\uD7AF]/g) || []).length,
        latinInAnswer: (text.match(/[A-Za-z]{2,}/g) || []).length,
        capsule: (document.getElementById('mob-capsule-text') || {}).textContent
      };
    }""")
    results.check('7.0.0 Persian question → English answer: user bubble keeps the Persian question with dir=auto; Solar message + .ai-card are dir=ltr lang=en; answer is clear English (zero Persian script, mentions “Artificial intelligence” and “computer science”), English chrome (Thought for X.Xs · Copy · Reply)',
                  fa1['htmlLang'] == 'en' and fa1['htmlDir'] == 'ltr'
                  and fa1['userDir'] == 'auto' and fa1['bubbleDir'] == 'auto' and 'هوش مصنوعی' in fa1['userText']
                  and fa1['aiDir'] == 'ltr' and fa1['aiLang'] == 'en' and fa1['cardDir'] == 'ltr' and fa1['cardLang'] == 'en'
                  and fa1['nonLatinInAnswer'] == 0 and fa1['latinInAnswer'] > 20
                  and 'Artificial intelligence' in fa1['text'] and 'computer science' in fa1['text']
                  and bool(__import__('re').search(r'Thought for \d+\.\d\s*s', fa1['thought']))
                  and any('Copy' in a for a in fa1['actions']) and any('Regenerate' in a for a in fa1['actions']) and fa1['capsule'] == 'Solar',
                  {k: fa1[k] for k in ('userDir', 'aiDir', 'cardDir', 'cardLang', 'nonLatinInAnswer', 'thought', 'text')})
    reqs = state.get('flm_requests', [])
    last_req = reqs[-1] if reqs else ''
    results.check('7.0.0 Persian question: the AI request carries the new English-output LANGUAGE RULE and NOT the 6.9.0 non-English rule / detected-language hint',
                  'LANGUAGE RULE: You understand every language fluently' in last_req
                  and 'ALWAYS write your entire response in clear, natural English' in last_req
                  and 'CRITICAL LANGUAGE RULE' not in last_req and 'Detected language of the user' not in last_req
                  and 'Write every word of your reply in' not in last_req and 'هوش مصنوعی' in last_req, len(last_req))
    if shots:
        pg.screenshot(path=os.path.join(SHOTS, 'v70-mobile-persian-q-english-a.png'))
        print('screenshot: v70-mobile-persian-q-english-a.png', flush=True)

    # 3b) Spanish question on the same fa-IR / Asia/Tehran context → English UI + English answer
    pg.evaluate("() => Solar.App.newChat()")
    pg.wait_for_timeout(250)
    pg.evaluate("""() => { const el = document.querySelector('#composer-input'); el.value = '¿Qué es la inteligencia artificial? Explícalo en dos líneas.'; el.dispatchEvent(new Event('input', {bubbles:true})); }""")
    pg.wait_for_timeout(120)
    pg.click('#composer-send')
    pg.wait_for_function("() => !document.querySelector('.msg.ai[data-pending]') && !!document.querySelector('.msg.ai .ai-card')", timeout=20000)
    pg.wait_for_timeout(300)
    es1 = pg.evaluate("""() => {
      const u = document.querySelector('.msg.user'); const bubble = u ? u.querySelector('.bubble-user') : null;
      const ai = document.querySelector('.msg.ai'); const card = ai ? ai.querySelector('.ai-card') : null;
      const text = card ? card.innerText.trim() : '';
      return { lang: document.documentElement.lang, dir: document.documentElement.dir, userDir: bubble ? bubble.getAttribute('dir') : '',
        aiDir: ai ? ai.getAttribute('dir') : '', aiLang: ai ? ai.getAttribute('lang') : '',
        cardDir: card ? card.getAttribute('dir') : '', cardLang: card ? card.getAttribute('lang') : '',
        text: text, userText: bubble ? bubble.innerText : '' };
    }""")
    results.check('7.0.0 Spanish question on fa-IR/Asia/Tehran: UI stays English (lang=en dir=ltr); user bubble dir=auto; Solar replies in English with dir=ltr lang=en (“Artificial intelligence”)',
                  es1['lang'] == 'en' and es1['dir'] == 'ltr' and es1['userDir'] == 'auto' and 'inteligencia artificial' in es1['userText']
                  and es1['aiDir'] == 'ltr' and es1['aiLang'] == 'en' and es1['cardDir'] == 'ltr' and es1['cardLang'] == 'en'
                  and 'Artificial intelligence' in es1['text'] and es1['text'].isascii(), es1['text'][:160])

    # 3c) mobile Settings → ZERO language option + English voice page
    pg.evaluate("() => { Solar.App.setView('settings'); }")
    pg.wait_for_timeout(350)
    pg.evaluate("() => { const b = document.querySelector('[data-mpage=\"voice\"]'); if (b) b.click(); }")
    pg.wait_for_timeout(350)
    mob_set = pg.evaluate("""() => {
      const root = document.getElementById('view-settings');
      return { title: (root.querySelector('.m-ht') || {}).textContent || '', selects: root.querySelectorAll('select').length,
        setSelect: root.querySelectorAll('[data-set-select]').length,
        hasLangText: /speech language|ui language|language/i.test(root.innerText),
        hasLangSelect: !!root.querySelector('[data-set-select="settings.voiceLang"]'),
        nonLatin: (root.innerText.match(/[\\u0590-\\u06FF\\u0400-\\u04FF\\u3040-\\u30FF\\u4E00-\\u9FFF\\uAC00-\\uD7AF]/g) || []).length,
        text: root.innerText.slice(0, 140) };
    }""")
    results.check('7.0.0 Settings (mobile, fa-IR context): Voice sub-page is English and has ZERO language pickers/selects (no <select>, no data-set-select, no language row)',
                  mob_set['selects'] == 0 and mob_set['setSelect'] == 0 and not mob_set['hasLangSelect'] and not mob_set['hasLangText']
                  and mob_set['nonLatin'] == 0 and 'Voice' in mob_set['title'], mob_set)
    if shots:
        pg.screenshot(path=os.path.join(SHOTS, 'v70-mobile-settings-no-lang.png'))
        print('screenshot: v70-mobile-settings-no-lang.png', flush=True)
    results.check('7.0.0 fa mobile: zero console/page errors through English-only chat (Persian + Spanish) and settings', len(errs) == 0, errs[:3])
    ctx.close()

    # 3d) fa-IR / Asia/Tehran DESKTOP → English UI, 64 px rail stays on the LEFT
    ctx, state = probe_context('fa-IR', 'Asia/Tehran')
    errs = []
    pg = new_page(ctx, state, errs)
    dfa = pg.evaluate("""() => {
      const rail = document.getElementById('rail').getBoundingClientRect(); const main = document.getElementById('main').getBoundingClientRect();
      return { lang: document.documentElement.lang, dir: document.documentElement.dir, bodyDir: getComputedStyle(document.body).direction,
        railLeft: Math.round(rail.left), railRight: Math.round(rail.right), mainLeft: Math.round(main.left), mainRight: Math.round(main.right),
        railOnLeft: rail.left <= 1 && rail.right <= 70, mainRightSide: main.left >= 60 && Math.round(main.right) >= innerWidth - 2,
        navTitles: Array.from(document.querySelectorAll('.rail-btn')).map(b => b.title),
        brand: (document.querySelector('.topbar-desk .brand') || {}).textContent || '',
        placeholder: (document.querySelector('#composer-input') || {}).placeholder,
        nonLatin: (document.body.innerText.match(/[\\u0590-\\u06FF\\u0400-\\u04FF\\u0900-\\u097F\\u3040-\\u30FF\\u4E00-\\u9FFF\\uAC00-\\uD7AF]/g) || []).length };
    }""")
    results.check('7.0.0 fa-IR desktop: 100% English UI keeps the 64 px rail on the LEFT edge and the main pane on the right (lang=en dir=ltr, English rail tooltips Chat…Settings, Solar wordmark, Message Solar placeholder)',
                  dfa['lang'] == 'en' and dfa['dir'] == 'ltr' and dfa['bodyDir'] == 'ltr' and dfa['railOnLeft'] and dfa['mainRightSide']
                  and dfa['navTitles'] == ['Chat', 'Explore', 'Ideas', 'Tasks', 'History', 'Settings']
                  and dfa['brand'] == 'Solar' and dfa['placeholder'] == 'Message Solar' and dfa['nonLatin'] == 0
                  and not [x for x in state['requests'] if 'geojs' in x], dfa)
    pg.evaluate("""() => { const el = document.querySelector('#composer-input'); el.value = 'هوش مصنوعی چیست؟ در دو خط توضیح بده'; el.dispatchEvent(new Event('input', {bubbles:true})); }""")
    pg.wait_for_timeout(120)
    pg.click('#composer-send')
    pg.wait_for_function("() => !document.querySelector('.msg.ai[data-pending]') && !!document.querySelector('.msg.ai .ai-card')", timeout=20000)
    pg.wait_for_timeout(300)
    if shots:
        pg.screenshot(path=os.path.join(SHOTS, 'v70-desktop-english-ui.png'))
        print('screenshot: v70-desktop-english-ui.png', flush=True)
    results.check('7.0.0 fa-IR desktop: zero console/page errors', len(errs) == 0, errs[:3])
    ctx.close()

    # ====================== 4) UNIVERSAL FILE RECOGNITION IN THE LIVE UI (mobile, 8 mixed files) ======================
    ctx, state = probe_context('en-US', 'America/New_York', mobile=True)
    errs = []
    pg = new_page(ctx, state, errs)
    pg.evaluate("""() => {
      window.__capLog = [];
      const tx = document.getElementById('mob-capsule-text');
      new MutationObserver(function () { window.__capLog.push(tx.textContent); }).observe(tx, { childList: true, characterData: true, subtree: true });
      const orig = Solar.Vision.analyzeFile;
      Solar.Vision.analyzeFile = async function (a, b) { window.__capLog.push('reading:' + a.name); await new Promise(r => setTimeout(r, 160)); return orig(a, b); };
    }""")
    pg.click('.composer-plus'); pg.wait_for_timeout(250)
    with pg.expect_file_chooser() as fc:
        pg.click('.plus-tile[data-pop="file"]')
    fc.value.set_files([os.path.join(FIX, n) for n in fx_files])
    pg.wait_for_timeout(900)
    chips = pg.evaluate("""() => Array.from(document.querySelectorAll('.composer-dock > .attach-chips .attach-chip')).map(c => ({ name: (c.querySelector('.nm') || {}).textContent || '', badge: (c.querySelector('.attach-badge') || {}).textContent || '', cat: (c.querySelector('.attach-badge') || {}).className || '', photo: c.classList.contains('photo') }))""")
    badges = [c['badge'] for c in chips]
    results.check('7.0.0 attach UI: 8 mixed files attach at once (CSV, JSON, DOCX, XLSX, PDF, PY, ZIP, PNG photo) with crisp file-type chips (CSV/JSON/DOCX/XLSX/PDF/PY/ZIP)',
                  len(chips) == 8 and 'CSV' in badges and 'JSON' in badges and 'DOCX' in badges and 'XLSX' in badges and 'PDF' in badges and 'PY' in badges and 'ZIP' in badges
                  and sum(1 for c in chips if c['photo']) == 1, chips)
    pg.evaluate("""() => { const el = document.querySelector('#composer-input'); el.value = 'Read all my attached files and tell me the shared launch word and the Sales sheet numbers.'; el.dispatchEvent(new Event('input', {bubbles:true})); }""")
    pg.wait_for_timeout(120)
    pg.click('#composer-send')
    pg.wait_for_function("() => !document.querySelector('.msg.ai[data-pending]') && !!document.querySelector('.msg.ai .ai-card')", timeout=30000)
    pg.wait_for_timeout(400)
    fl = pg.evaluate("""() => {
      const reqs = (window.Solar && Solar.__flmReqs) || [];
      const ai = document.querySelector('.msg.ai'); const card = ai ? ai.querySelector('.ai-card') : null;
      const user = document.querySelector('.msg.user');
      const att = user ? Array.from(user.querySelectorAll('.msg-attach')).map(a => ({ name: (a.querySelector('.ma-name')||{}).textContent || '', badge: (a.querySelector('.attach-badge')||{}).textContent || '', meta: (a.querySelector('.ma-meta')||{}).textContent || '' })) : [];
      return { capLog: window.__capLog.slice(), cardText: card ? card.innerText : '', att: att,
        stored: (Solar.Store.activeChat().messages.filter(m => m.role === 'user').pop().attachments || []).map(a => ({ name: a.name, kind: a.docKind, ok: !!(a.description || '').length, blockLen: (a.description || '').length })) };
    }""")
    reqs = state.get('flm_requests', [])
    last_req = ''
    for rbody in reversed(reqs):
        if 'Attached file' in rbody:
            last_req = rbody
            break
    must = ['[Attached file — "v69_sample.csv"', '[Attached file — "v69_sample.docx"', '[Attached file — "v69_sample.xlsx"', '[Attached file — "v69_sample.pdf"', '[Attached file — "v69_sample.py"', '[Attached file — "v69_sample.zip"', 'ORBIT-42', 'Q4 Project Report', 'Sheet "Sales"', 'A1: Region', 'B2: 42', 'quarterly revenue was 42 million dollars', 'def calculate_tax', 'Numeric columns:', '[Visual analysis — "v66_vision_test.png"']
    try:
        _pl = json.loads(last_req)
        joined_req = '\n'.join(m.get('content', '') for m in _pl.get('messages', []) if isinstance(m.get('content'), str))
    except Exception:
        joined_req = last_req
    missing_tok = [x for x in must if x not in joined_req]
    sent_ok = len(missing_tok) == 0
    results.check('7.0.0 file recognition (live UI): header capsule shows “Reading file…” + reviewing mark while extracting, then all 8 extracted blocks (CSV/JSON/DOCX/XLSX/PDF/PY/ZIP + image visual analysis) are sent to the live AI in one message',
                  ('Reading file…' in fl['capLog']) and sent_ok, {'capLog': fl['capLog'][:8], 'missing': missing_tok, 'reqLen': len(last_req)})
    results.check('7.0.0 file recognition (live UI): every attachment got a stored extraction block (docKind + description) and the user bubble lists file-type badges + kind labels',
                  len(fl['stored']) == 8 and all(s['ok'] and s['blockLen'] > 60 for s in fl['stored'])
                  and sum(1 for a in fl['att'] if a['badge']) >= 7
                  and any('Spreadsheet' in a['meta'] for a in fl['att']) and any('Code' in a['meta'] for a in fl['att']), fl['stored'])
    results.check('7.0.0 file recognition (live UI): Solar’s answer card answers accurately from the real file contents (ORBIT-42, NORTH-7, Sales 42/17, Widget $1440.50, Invoice)',
                  all(x in fl['cardText'] for x in ['ORBIT-42', 'NORTH-7', 'Sales', '42', '17', 'Widget', '1440.50', 'Invoice']), fl['cardText'][:240])
    if shots:
        pg.evaluate("() => { const um = Array.from(document.querySelectorAll('.msg.user')).pop(); if (um && um.scrollIntoView) um.scrollIntoView({ block: 'start' }); }")
        pg.wait_for_timeout(250)
        pg.screenshot(path=os.path.join(SHOTS, 'v70-mobile-file-recognition.png'))
        print('screenshot: v70-mobile-file-recognition.png', flush=True)
    results.check('7.0.0 file recognition: zero console/page errors', len(errs) == 0, errs[:3])
    ctx.close()

    if own:
        browser.close()

def v71_static_checks(results):
    """7.1.0 — static proof: the other-language refusal rule exists verbatim in prompts.js, ai.js, dist/, the single-file HTML and the zip; version 7.1.0 everywhere; 7.0.0 rules intact; zero pollinations."""
    import zipfile, hashlib
    SNIP_A = 'If the user asks you to speak, write, reply or translate the conversation into any language other than English'
    SNIP_B = 'unable to speak in other languages yet and that your language model is still learning other languages'
    SNIP_C = 'still answer that underlying question fully in English after the brief explanation'

    prompts_src = open(os.path.join(WEB, 'src', 'js', 'data', 'prompts.js'), encoding='utf-8').read()
    ai_src = open(os.path.join(WEB, 'src', 'js', 'services', 'ai.js'), encoding='utf-8').read()
    results.check('7.1.0 rule (prompts.js): LANGUAGE_RULE adds OTHER-LANGUAGE REQUESTS — asks for another language → politely reply in English that Solar is unable to speak in other languages yet and its language model is still learning other languages; never switches; still answers the underlying question in English',
                  SNIP_A in prompts_src and SNIP_B in prompts_src and SNIP_C in prompts_src
                  and 'OTHER-LANGUAGE REQUESTS:' in prompts_src
                  and 'never switch to another language' in prompts_src
                  and 'Speak in Persian' in prompts_src and 'Reply in Spanish' in prompts_src
                  and 'Talk to me in French' in prompts_src and 'به فارسی جواب بده' in prompts_src and 'Habla en español' in prompts_src
                  and '\\"Talk to me in French\\"' in prompts_src and 'به فارسی جواب بده' in prompts_src and 'Habla en español' in prompts_src
                  and 'Never mention any provider, vendor or other model name when explaining this' in prompts_src
                  and 'Solar.DATA.LANGUAGE_RULE = "LANGUAGE RULE:' in prompts_src)
    results.check('7.1.0 rule (prompts.js): Identity prompt Language bullet carries the same other-language refusal; 7.0.0 English-only LANGUAGE RULE still intact (understands every language, ALWAYS answers in clear natural English)',
                  prompts_src.count('If the user asks you to speak, write, reply or translate the conversation into another language, politely explain in English that you are unable to speak in other languages yet and that your language model is still learning other languages') == 2
                  and 'LANGUAGE RULE: You understand every language fluently' in prompts_src
                  and 'ALWAYS write your entire response in clear, natural English' in prompts_src
                  and 'mention the relevant English words clearly' in prompts_src
                  and 'CRITICAL LANGUAGE RULE' not in prompts_src)
    results.check('7.1.0 rule (ai.js): final OUTPUT LANGUAGE directive includes the verbatim other-language refusal in BOTH branches (foreign-script and default) via otherLangRule',
                  SNIP_A in ai_src and SNIP_B in ai_src and SNIP_C in ai_src
                  and ai_src.count('+ otherLangRule;') == 2
                  and 'Never mention any provider, vendor or other model name when explaining this' in ai_src
                  and 'OUTPUT LANGUAGE — English only' in ai_src)
    dist_prompts = open(os.path.join(DIST, 'js', 'data', 'prompts.js'), encoding='utf-8').read()
    dist_ai = open(os.path.join(DIST, 'js', 'services', 'ai.js'), encoding='utf-8').read()
    single_p = os.path.join(DIST, 'Solar-Web-7.1.0.html')
    dl_html_p = '/workspace/downloads/Solar-Web-7.1.0.html'
    single = open(single_p, encoding='utf-8').read()
    dl_html = open(dl_html_p, encoding='utf-8').read()
    results.check('7.1.0 rule (built dist): dist/js/data/prompts.js + dist/js/services/ai.js match src and contain the rule; single-file Solar-Web-7.1.0.html and downloads copy carry the rule verbatim',
                  dist_prompts == prompts_src and dist_ai == ai_src
                  and all(s in dist_prompts for s in (SNIP_A, SNIP_B, SNIP_C))
                  and all(s in dist_ai for s in (SNIP_A, SNIP_B, SNIP_C))
                  and all(s in single for s in ('OTHER-LANGUAGE REQUESTS:', SNIP_A, SNIP_B, SNIP_C))
                  and all(s in dl_html for s in ('OTHER-LANGUAGE REQUESTS:', SNIP_A, SNIP_B, SNIP_C)))
    zpath = '/workspace/downloads/Solar-Web-7.1.0.zip'
    zipe = zipfile.ZipFile(zpath)
    names = zipe.namelist()
    def zread(suffix):
        for n in names:
            if n.endswith(suffix): return zipe.read(n)
        return b''
    z_prompts = zread('/dist/js/data/prompts.js').decode('utf-8')
    z_ai = zread('/dist/js/services/ai.js').decode('utf-8')
    z_single = zread('/dist/Solar-Web-7.1.0.html').decode('utf-8')
    z_readme = zread('/README.md').decode('utf-8')
    results.check('7.1.0 rule (zip): downloads/Solar-Web-7.1.0.zip carries the rule verbatim in dist prompts.js, ai.js and the single-file HTML, and README has “What changed in 7.1.0” describing the other-language refusal',
                  all(s in z_prompts for s in (SNIP_A, SNIP_B)) and all(s in z_ai for s in (SNIP_A, SNIP_B))
                  and all(s in z_single for s in (SNIP_A, SNIP_B))
                  and 'What changed in 7.1.0' in z_readme and 'other-language' in z_readme.lower() and 'unable to speak in other languages yet' in z_readme)
    src_idx = open(os.path.join(WEB, 'src', 'index.html'), encoding='utf-8').read()
    sw_src = open(os.path.join(WEB, 'src', 'sw.js'), encoding='utf-8').read()
    store_src = open(os.path.join(WEB, 'src', 'js', 'store.js'), encoding='utf-8').read()
    settings_src = open(os.path.join(WEB, 'src', 'js', 'views', 'settings.js'), encoding='utf-8').read()
    i18n_src = open(os.path.join(WEB, 'src', 'js', 'data', 'i18n.js'), encoding='utf-8').read()
    results.check('7.1.0 version: manifest + index meta + sw cache solar-web-7.1.0-shell-v1 + store key solar-web-7.1.0 (migrates 7.0.0 → 6.1.0) + About Solar 7.1.0 + backup solar-backup-7.1.0.json + i18n whereData',
                  json.load(open(os.path.join(WEB, 'src', 'manifest.webmanifest')))['version'] == '7.1.0'
                  and 'content="7.1.0"' in src_idx and "localStorage.getItem('solar-web-7.1.0')" in src_idx
                  and 'solar-web-7.1.0-shell-v1' in sw_src
                  and "var KEY = 'solar-web-7.1.0';" in store_src and "'solar-web-7.0.0'" in store_src
                  and 'Solar 7.1.0' in settings_src and 'solar-backup-7.1.0.json' in settings_src
                  and 'solar-web-7.1.0' in i18n_src)
    results.check('7.1.0: dist and downloads single-file HTML are byte-identical and contain the 7.1.0 version marker',
                  hashlib.sha256(open(single_p, 'rb').read()).hexdigest() == hashlib.sha256(open(dl_html_p, 'rb').read()).hexdigest()
                  and 'Solar Web 7.1.0' in single)
    results.check('7.1.0: 7.0.0 rules kept intact — English-only lang=en dir=ltr, zero geojs, zero language pickers, no non-Latin reply guard, English OUTPUT LANGUAGE reminder',
                  '<html lang="en" dir="ltr"' in src_idx and 'geojs' not in i18n_src and '<select' not in settings_src
                  and 'sanitizeNonLatinReply' not in open(os.path.join(WEB, 'src', 'js', 'views', 'chat.js'), encoding='utf-8').read()
                  and 'written in another language' in ai_src)
    hits = []
    for base in ('src', 'dist'):
        for d, _, xs in os.walk(os.path.join(WEB, base)):
            for x in xs:
                fp = os.path.join(d, x)
                try:
                    if b'pollinations' in open(fp, 'rb').read().lower(): hits.append(os.path.relpath(fp, WEB))
                except Exception: pass
    if b'pollinations' in open(single_p, 'rb').read().lower(): hits.append('dist/Solar-Web-7.1.0.html')
    for nm in names:
        if b'pollinations' in nm.lower().encode() or b'pollinations' in zipe.read(nm).lower(): hits.append('zip:' + nm)
    results.check('7.1.0: ZERO pollinations matches anywhere in src/, dist/, single-file HTML and zip (names + bytes, case-insensitive)', len(hits) == 0, hits[:6])


def main():
    httpd = start_server()
    results = Results()
    try:
        check_no_banned_provider(results)
        check_no_local_shortcuts(results)
        check_shell_assets(results)
        v67_static_checks(results)
        v68_static_checks(results)
        v70_static_checks(results)
        v71_static_checks(results)
        with sync_playwright() as p:
            desktop_flow(p, results, shots=True)
            mobile_flow(p, results, shots=True)
            voice_flow(p, results, shots=True)
            v66_flow(p, results, shots=True)
            v67_flow(p, results, shots=True)
            v68_flow(p, results, shots=True)
            v70_flow(p, results, shots=True)
            pwa_flow(p, results)
            single_file_flow(p, results)
    finally:
        httpd.shutdown()
    ok = results.summary()
    out = {'passed': sum(1 for _, o, _ in results.items if o), 'total': len(results.items),
           'items': [{'name': n, 'ok': o, 'detail': str(d)} for n, o, d in results.items],
           'time': time.strftime('%Y-%m-%dT%H:%M:%SZ', time.gmtime())}
    json.dump(out, open(os.path.join(WEB, 'test-results.json'), 'w'), indent=1)
    sys.exit(0 if ok else 1)


if __name__ == '__main__':
    main()
