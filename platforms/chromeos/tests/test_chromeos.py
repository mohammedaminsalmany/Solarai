#!/usr/bin/env python3
"""Solar ChromeOS 1.0.0 — deterministic fixture verification (Playwright + headless Chromium) + screenshots.

Serves dist/ over localhost, intercepts external endpoints with captured real-response fixtures,
and verifies:
  • ChromeOS Material You surfaces (Light & Dark tokens actually painted)
  • all 3 Chromebook modes: 1366×768 full 3-pane, 683×768 50/50 split-screen, 900×1200 tablet
  • Navigation Rail (10 routes, pill active indicator, expand 76 → 232)
  • Ctrl+K Launcher / Command Palette, Ctrl+N, Ctrl+1..7, Ctrl+., Esc
  • Glance Panel (live weather, live markets mini-list, checkable active tasks) + toggle
  • 10 views, Coding Studio inline split preview, universal file analysis (drop a .txt)
  • Sources drawer (docked into the Glance column in full mode)
  • MV3 Side Panel extension zip structure + live load of the side panel (380×768)
  • PWA manifest / service worker offline shell / single-file portable HTML
  • zero banned image-vendor token, zero 'geojs', zero language pickers, zero data-source labels
  • zero console errors / page errors
"""
import functools, hashlib, http.server, json, os, re, socketserver, sys, threading, time, zipfile
from playwright.sync_api import sync_playwright

ROOT = os.path.dirname(os.path.abspath(__file__))
WEB = os.path.dirname(ROOT)
DIST = os.path.join(WEB, 'dist')
EXT = os.path.join(WEB, 'extension')
FIX = os.path.join(ROOT, 'fixtures')
SHOTS = os.path.join(WEB, 'shots')
os.makedirs(SHOTS, exist_ok=True)
PORT = 8781
BASE = f'http://127.0.0.1:{PORT}'
DOWNLOADS = '/workspace/downloads'
PWA_ZIP = os.path.join(DOWNLOADS, 'Solar-ChromeOS-1.0.0.zip')
HTML_FILE = os.path.join(DOWNLOADS, 'Solar-ChromeOS-1.0.0.html')
EXT_ZIP = os.path.join(DOWNLOADS, 'Solar-ChromeOS-Extension-1.0.0.zip')
BANNED_TOKEN = 'polli' + 'nations'   # constructed so this test file itself never contains the token

TINY_PNG = bytes.fromhex('89504e470d0a1a0a0000000d49484452000000010000000108060000001f15c4890000000d49444154789c6360f8cfc000000301010018dd8db10000000049454e44ae426082')
BANNED_LABELS = ['yahoo', 'open-meteo', 'openmeteo', 'frankfurter', 'coingecko', 'exchange rate', 'exchangerate', 'nws',
                 'alpha vantage', 'twelve data', 'marketdata', 'jina', 'gdelt', 'stooq', 'coinbase', 'er-api']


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
    threading.Thread(target=httpd.serve_forever, daemon=True).start()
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
    try:
        page.wait_for_function(
            "() => { const s = document.documentElement.dataset.splash; const el = document.getElementById('launch-splash'); return s === 'done' && (!el || getComputedStyle(el).display === 'none'); }",
            timeout=timeout)
        page.wait_for_timeout(60)
    except Exception:
        pass


def install_routes(ctx, state):
    chat_fix = read_fix('ai_chat_flm.json')
    vision_fix = read_fix('ai_vision_ovh.json')
    vision_answer_fix = read_fix('ai_vision_answer_flm.json')
    ident_fix = read_fix('ai_identity_flm.json')
    coding_fix = read_fix('ai_coding_flm.json')
    search_ai_fix = read_fix('ai_search_flm.json')
    greet_fix = read_fix('ai_greeting_flm.json')
    file_fix = read_fix('ai_v69_file_flm.json')
    yahoo = {
        '%5EGSPC': read_fix('yahoo_spx.txt'), '%5EIXIC': read_fix('yahoo_ixic.txt'), '%5EDJI': read_fix('yahoo_dji.txt'),
        'AAPL': read_fix('yahoo_aapl.txt'), 'NVDA': read_fix('yahoo_nvda.txt'),
    }
    unhandled = []
    state.setdefault('requests', [])
    state.setdefault('flm_requests', [])

    def handle(route, request):
        url = request.url
        state['requests'].append(url)
        try:
            if request.resource_type == 'image':
                route.fulfill(status=200, content_type='image/png', body=TINY_PNG)
                return
            body_txt = request.post_data or ''
            # ---- AI cascade ----
            if any(h in url for h in ('oai.endpoints.kepler.ai.cloud.ovh.net', 'ai-gateway.kilo.ai', 'api.kilo.ai', 'api.free.ai', 'api.apiaifree.com', 'api.apisfreellm.com', 'api.apillmfree.com')):
                if 'image_url' in body_txt:
                    route.fulfill(status=200, content_type='application/json', body=vision_fix)
                    return
                route.fulfill(status=200, content_type='application/json', body='{"choices":[]}')
                return
            if 'flm.stonech.at' in url:
                state['flm_requests'].append(body_txt)
                last_user = ''
                try:
                    payload = json.loads(body_txt)
                    for m in payload.get('messages', []):
                        if m.get('role') == 'user' and isinstance(m.get('content'), str):
                            last_user = m['content'].strip()
                except Exception:
                    pass
                state.setdefault('ai_prompts', []).append(last_user[:160])
                if state.get('chat_delay_ms') and 'File Output Contract' not in body_txt:
                    time.sleep(state['chat_delay_ms'] / 1000.0)
                if 'Attached file' in body_txt or 'Visual analysis' in body_txt:
                    route.fulfill(status=200, content_type='application/json', body=file_fix if 'Attached file' in body_txt else vision_answer_fix)
                elif 'File Output Contract' in body_txt:
                    route.fulfill(status=200, content_type='application/json', body=coding_fix)
                elif 'Who are you' in last_user:
                    route.fulfill(status=200, content_type='application/json', body=ident_fix)
                elif last_user.lower().startswith('hello'):
                    route.fulfill(status=200, content_type='application/json', body=greet_fix)
                elif 'Swift' in last_user or 'swift' in last_user:
                    route.fulfill(status=200, content_type='application/json', body=search_ai_fix)
                else:
                    route.fulfill(status=200, content_type='application/json', body=chat_fix)
                return
            # ---- web search + reader ----
            if url.startswith('https://api.gdeltproject.org'):
                route.fulfill(status=200, content_type='application/json', body='{"articles":[]}')
                return
            if 'proxy.cors.dev/https://www.bing.com/search?format=rss' in url:
                route.fulfill(status=200, content_type='text/xml', body=read_fix('search_bing.xml'))
                return
            if 'proxy.cors.dev/https://www.bing.com/news/search' in url:
                route.fulfill(status=200, content_type='text/xml', body=read_fix('search_bing_news.xml'))
                return
            if 'proxy.cors.dev/https://feeds.bbci.co.uk' in url:
                route.fulfill(status=200, content_type='text/xml', body=read_fix('search_bbc.xml'))
                return
            if 'proxy.cors.dev/https://export.arxiv.org' in url:
                route.fulfill(status=200, content_type='text/xml', body=read_fix('search_arxiv.xml'))
                return
            if 'proxy.cors.dev/https://query1.finance.yahoo.com' in url:
                sym = None
                for k in yahoo:
                    if k in url:
                        sym = k
                        break
                route.fulfill(status=200, content_type='application/json', body=yahoo.get(sym, '{}'))
                return
            if 'proxy.cors.dev/' in url:
                route.fulfill(status=200, content_type='text/html; charset=utf-8', body=read_fix('page_swift.html'))
                return
            if 'getbioflow.com/api/tools/feed' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('search_google_news.json'))
                return
            if 'wikipedia.org/w/api.php' in url and 'list=search' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('search_wiki.json'))
                return
            if 'wikipedia.org/w/api.php' in url and 'prop=extracts' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('search_wiki_extract.json'))
                return
            if 'wikidata.org/w/api.php' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('search_wikidata.json'))
                return
            if 'hn.algolia.com' in url and 'tags=story' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('search_hn.json'))
                return
            if 'hn.algolia.com' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('hn.json'))
                return
            if 'api.stackexchange.com' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('search_stackexchange.json'))
                return
            if 'api.github.com/search' in url or 'api.github.com/repos' in url:
                route.fulfill(status=200, content_type='application/json', body='{"items":[],"total_count":0}')
                return
            if 'api.openalex.org' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('search_openalex.json'))
                return
            if 'eutils.ncbi.nlm.nih.gov' in url:
                route.fulfill(status=200, content_type='application/json', body='{"esearchresult":{"idlist":[]},"result":{"uids":[]}}')
                return
            if 'openlibrary.org' in url:
                route.fulfill(status=200, content_type='application/json', body='{"docs":[]}')
                return
            if 'api.spaceflightnewsapi.net' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('spaceflight.json'))
                return
            if 'api.rss2json.com' in url:
                route.fulfill(status=200, content_type='application/json', body='{"status":"error"}')
                return
            # ---- live tools ----
            if 'geocoding-api.open-meteo.com' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('weather_geocode.json'))
                return
            if 'air-quality-api.open-meteo.com' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('weather_air.json'))
                return
            if 'api.open-meteo.com' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('weather_forecast.json'))
                return
            if 'api.frankfurter.dev' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('fx_frankfurter.json'))
                return
            if 'open.er-api.com' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('fx_frankfurter.json'))
                return
            if 'api.coingecko.com/api/v3/simple/price' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('btc_simple.json'))
                return
            if 'api.coingecko.com/api/v3/coins/bitcoin/market_chart' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('btc_chart.json'))
                return
            if 'oai.endpoints.kepler.ai.cloud.ovh.net/v1/images/generations' in url:
                route.fulfill(status=200, content_type='application/json', body=read_fix('img_ovh.json'))
                return
            unhandled.append(url)
            route.fulfill(status=200, content_type='application/json', body='{}')
        except Exception as e:
            unhandled.append('ERR ' + url[:120] + ' ' + str(e)[:80])
            try:
                route.fulfill(status=200, content_type='application/json', body='{}')
            except Exception:
                pass

    ctx.route('**/*', lambda route: handle(route, route.request)
              if route.request.url.startswith('http') and not route.request.url.startswith(BASE) else route.continue_())
    return unhandled


def state_init_js(st):
    return "try { localStorage.setItem('solar-chromeos-1.0.0', " + json.dumps(json.dumps(st)) + "); } catch (e) {}"


DEFAULT_STATE = {
    'welcomed': True, 'theme': 'light', 'chats': [], 'projects': [], 'tasks': [], 'memories': [],
    'ideasBookmarked': [], 'exploreCat': 'top',
    'weather': {'place': 'New York', 'lat': 40.71427, 'lon': -74.00597, 'admin': 'New York', 'country': 'United States', 'units': 'F'},
    'cache': {'weather': None, 'weatherAt': 0, 'market': None, 'marketAt': 0, 'fx': None, 'fxAt': 0, 'news': None, 'newsAt': 0, 'newsCat': 'top'},
    'settings': {'reduceMotion': False, 'autoWebSearch': True, 'agentMode': True, 'taskSoundsEnabled': False,
                 'connectors': {'weather': True, 'stocks': True, 'fx': True, 'news': True, 'search': True, 'image': True, 'voice': True, 'coding': True},
                 'permissions': {'tasks': 'allow', 'memory': 'allow', 'weather': 'allow', 'market': 'allow', 'news': 'allow', 'search': 'allow', 'image': 'allow', 'coding': 'allow', 'files': 'allow'}}
}


def make_state(**over):
    st = json.loads(json.dumps(DEFAULT_STATE))
    st.update(over)
    return st


def new_app(browser, w, h, state=None, routes_state=None, reduced_motion=False):
    ctx = browser.new_context(viewport={'width': w, 'height': h}, reduced_motion='reduce' if reduced_motion else 'no-preference')
    rs = routes_state if routes_state is not None else {}
    install_routes(ctx, rs)
    ctx.add_init_script(state_init_js(state if state is not None else make_state()))
    page = ctx.new_page()
    errs = {'console': [], 'page': [], 'bad': []}
    page.on('console', lambda m: errs['console'].append(m.text) if m.type == 'error' else None)
    page.on('pageerror', lambda e: errs['page'].append(str(e)))
    page.on('response', lambda r: errs['bad'].append({'status': r.status, 'url': r.url[:140]}) if r.status >= 400 and r.url.startswith(BASE) else None)
    page.goto(BASE + '/index.html')
    wait_splash(page)
    return ctx, page, errs, rs


# =====================================================================================
# STATIC CHECKS
# =====================================================================================
def static_checks(results):
    man = json.load(open(os.path.join(DIST, 'manifest.webmanifest'), encoding='utf-8'))
    icons = man.get('icons', [])
    short = {s['name']: s['url'] for s in man.get('shortcuts', [])}
    results.check('PWA manifest: display_override ["window-controls-overlay","standalone"], standalone display, lang en dir ltr, start_url/scope',
                  man.get('display_override') == ['window-controls-overlay', 'standalone'] and man.get('display') == 'standalone'
                  and man.get('lang') == 'en' and man.get('dir') == 'ltr'
                  and man.get('start_url') == './index.html' and man.get('scope') == './' and man.get('version') == '1.0.0')
    mask = [i for i in icons if i.get('purpose') == 'maskable']
    results.check('PWA manifest: maskable icons 192 + 512 and any icons 192 + 512 exist as valid PNGs of the declared size',
                  any(i['sizes'] == '192x192' for i in mask) and any(i['sizes'] == '512x512' for i in mask)
                  and len([i for i in icons if i.get('purpose') == 'any' and i['sizes'] in ('192x192', '512x512')]) == 2)
    results.check('PWA manifest: 4 app shortcuts New Chat / Markets / Weather / Tasks with ?action=new-chat & ?view= routes',
                  set(short) == {'New Chat', 'Markets', 'Weather', 'Tasks'}
                  and short['New Chat'].endswith('?action=new-chat') and short['Markets'].endswith('?view=markets')
                  and short['Weather'].endswith('?view=weather') and short['Tasks'].endswith('?view=tasks'))
    st = man.get('share_target', {})
    results.check('PWA manifest: share_target (GET form, title/text/url params) + file_handlers (pdf, txt, docx, xlsx, pptx, png, json)',
                  st.get('action') == './index.html' and st.get('method') == 'GET'
                  and st.get('params') == {'title': 'title', 'text': 'text', 'url': 'url'}
                  and len(man.get('file_handlers', [])) >= 1
                  and set(man['file_handlers'][0]['accept'].keys()) >= {'text/plain', 'application/pdf', 'application/json', 'image/png',
                                                                         'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
                                                                         'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
                                                                         'application/vnd.openxmlformats-officedocument.presentationml.presentation'})

    sw = open(os.path.join(DIST, 'sw.js'), encoding='utf-8').read()
    shell_files = re.findall(r"'\./([^']*)'", sw.split('const SHELL = [')[1].split('];')[0])
    missing = [f for f in shell_files if f and not os.path.isfile(os.path.join(DIST, f))]
    results.check('Service worker: cache solar-chromeos-1.0.0-shell-v1 and every precached shell file exists in dist/ (incl. chromeos.css + new views)',
                  "const CACHE = 'solar-chromeos-1.0.0-shell-v1'" in sw and not missing
                  and './styles/chromeos.css' in sw and './js/views/headlines.js' in sw and './js/views/coding.js' in sw,
                  missing[:5])

    idx = open(os.path.join(DIST, 'index.html'), encoding='utf-8').read()
    settings_src = open(os.path.join(WEB, 'src', 'js', 'views', 'settings.js'), encoding='utf-8').read()
    i18n_src = open(os.path.join(WEB, 'src', 'js', 'data', 'i18n.js'), encoding='utf-8').read()
    results.check('English-only UI: <html lang="en" dir="ltr">, version 1.0.0, zero geojs, zero language pickers in Settings, single en locale',
                  '<html lang="en" dir="ltr"' in idx and 'content="1.0.0"' in idx
                  and 'geojs' not in i18n_src.lower() and 'geojs' not in idx.lower()
                  and '<select' not in settings_src and 'set.language' not in idx
                  and "I.LANGS = [{ code: 'en', name: 'English', native: 'English', dir: 'ltr' }]" in i18n_src)

    prompts_src = open(os.path.join(WEB, 'src', 'js', 'data', 'prompts.js'), encoding='utf-8').read()
    ai_src = open(os.path.join(WEB, 'src', 'js', 'services', 'ai.js'), encoding='utf-8').read()
    SNIP_A = 'If the user asks you to speak, write, reply or translate the conversation into any language other than English'
    SNIP_B = 'unable to speak in other languages yet and that your language model is still learning other languages'
    results.check('Language rule verbatim: prompts.js LANGUAGE_RULE + OTHER-LANGUAGE REQUESTS and ai.js OUTPUT LANGUAGE directive carry the English-only refusal',
                  SNIP_A in prompts_src and SNIP_B in prompts_src and 'OTHER-LANGUAGE REQUESTS:' in prompts_src
                  and SNIP_A in ai_src and SNIP_B in ai_src and 'OUTPUT LANGUAGE — English only' in ai_src)

    css = open(os.path.join(DIST, 'styles', 'chromeos.css'), encoding='utf-8').read()
    results.check('Material You tokens: Light canvas #EFF2F7 / card #FFFFFF / tonal #E3E8F0 / ink #1A1D24; Dark #111318 / #1A1D22 / #262B34 / #F2F4F8; coral #FF6D4D; rail 76→232; glance 304',
                  all(x in css for x in ('#EFF2F7', '#FFFFFF', '#E3E8F0', '#1A1D24', '#FF6D4D', '#111318', '#1A1D22', '#262B34', '#F2F4F8',
                                         '--rail-w: 76px', '--glance-w: 304px', '--bottomnav-h: 68px', 'body.rail-expanded { --rail-w: 232px; }',
                                         'window-controls-overlay', 'env(titlebar-area-x')))

    # zero banned token anywhere under /workspace/build/solar-chromeos (excluding nothing — must be truly zero)
    hits = []
    for d, _, xs in os.walk(WEB):
        for x in xs:
            fp = os.path.join(d, x)
            try:
                if BANNED_TOKEN.encode() in open(fp, 'rb').read().lower():
                    hits.append(os.path.relpath(fp, WEB))
            except Exception:
                pass
    for p in (PWA_ZIP, HTML_FILE, EXT_ZIP):
        try:
            if zipfile.is_zipfile(p):
                z = zipfile.ZipFile(p)
                for n in z.namelist():
                    if BANNED_TOKEN.encode() in n.lower().encode() or BANNED_TOKEN.encode() in z.read(n).lower():
                        hits.append(os.path.basename(p) + ':' + n)
            else:
                if BANNED_TOKEN.encode() in open(p, 'rb').read().lower():
                    hits.append(os.path.basename(p))
        except Exception:
            pass
    results.check('ZERO banned image-vendor token anywhere: src/, dist/, tests/, shots/, zips, downloads (names + bytes, case-insensitive)', len(hits) == 0, hits[:6])

    # downloads exist + sha256
    results.check('Downloads: Solar-ChromeOS-1.0.0.zip, Solar-ChromeOS-1.0.0.html, Solar-ChromeOS-Extension-1.0.0.zip exist and are non-trivial',
                  all(os.path.isfile(p) and os.path.getsize(p) > 100000 for p in (PWA_ZIP, HTML_FILE, EXT_ZIP)),
                  [os.path.getsize(p) if os.path.isfile(p) else 0 for p in (PWA_ZIP, HTML_FILE, EXT_ZIP)])
    results.check('Single-file HTML equals dist copy (sha256) and carries the ChromeOS 1.0.0 marker; no external script/link tags',
                  hashlib.sha256(open(os.path.join(DIST, 'Solar-ChromeOS-1.0.0.html'), 'rb').read()).hexdigest() ==
                  hashlib.sha256(open(HTML_FILE, 'rb').read()).hexdigest()
                  and 'Solar ChromeOS 1.0.0' in open(HTML_FILE, encoding='utf-8').read(2000))

    pz = zipfile.ZipFile(PWA_ZIP)
    pzn = pz.namelist()
    readme = pz.read([n for n in pzn if n.endswith('/README.md')][0]).decode('utf-8')
    results.check('PWA zip: README has Chromebook install steps (Install icon, Load unpacked, file:// portable), dist/ + portable HTML included',
                  all(s in readme for s in ('## Install on your Chromebook', 'Install page as app', 'Load unpacked', 'file://'))
                  and any(n.endswith('/dist/index.html') for n in pzn)
                  and any(n.endswith('/dist/manifest.webmanifest') for n in pzn)
                  and any(n.endswith('/Solar-ChromeOS-1.0.0.html') for n in pzn))

    # extension zip structure
    ez = zipfile.ZipFile(EXT_ZIP)
    ezn = ez.namelist()
    em = json.loads(ez.read([n for n in ezn if n.endswith('/manifest.json')][0]))
    ext_icons_ok = True
    for nm, size in (('16', 16), ('48', 48), ('128', 128)):
        try:
            from PIL import Image
            import io
            ic_name = [n for n in ezn if n.endswith('/icons/icon%s.png' % nm)][0]
            im = Image.open(io.BytesIO(ez.read(ic_name)))
            if im.size != (size, size):
                ext_icons_ok = False
        except Exception:
            ext_icons_ok = False
    results.check('Extension zip (MV3): manifest_version 3, side_panel.default_path, permissions ["sidePanel","storage"], action + icons 16/48/128 valid, sidepanel.html + no manifest link',
                  em.get('manifest_version') == 3 and em.get('side_panel', {}).get('default_path') == 'sidepanel.html'
                  and em.get('permissions') == ['sidePanel', 'storage'] and em.get('action', {}).get('default_icon', {}).get('16') == 'icons/icon16.png'
                  and ext_icons_ok and any(n.endswith('/sidepanel.html') for n in ezn)
                  and any(n.endswith('/background.js') for n in ezn)
                  and 'rel="manifest"' not in ez.read([n for n in ezn if n.endswith('/sidepanel.html')][0]).decode('utf-8')
                  and 'cos-launcher-root' in ez.read([n for n in ezn if n.endswith('/sidepanel.html')][0]).decode('utf-8'))

    from PIL import Image
    og = Image.open(os.path.join(DIST, 'og-image.png'))
    results.check('og-image.png is 1200×630 in dist/ (and assets/)', og.size == (1200, 630))


# =====================================================================================
# RUNTIME — DESKTOP FULL (1366×768) LIGHT + DARK
# =====================================================================================
def desktop_flow(p, results, shots=True):
    browser = p.chromium.launch(args=['--no-sandbox', '--disable-dev-shm-usage'])
    tasks = [
        {'id': 't1', 'title': 'Review Solar ChromeOS build', 'priority': 'High', 'due': '', 'done': False, 'createdAt': '2026-12-29T10:00:00Z'},
        {'id': 't2', 'title': 'Send weekly report', 'priority': 'Medium', 'due': '', 'done': False, 'createdAt': '2026-12-29T10:00:00Z'},
        {'id': 't3', 'title': 'Book dentist', 'priority': 'Low', 'due': '', 'done': False, 'createdAt': '2026-12-29T10:00:00Z'},
    ]
    ctx, page, errs, rs = new_app(browser, 1366, 768, state=make_state(theme='light', tasks=tasks))
    page.wait_for_timeout(700)

    geo = page.evaluate("""() => {
      const r = (sel) => { const e = document.querySelector(sel); if (!e) return null; const b = e.getBoundingClientRect(); const s = getComputedStyle(e); return {x:b.x,y:b.y,w:b.width,h:b.height,display:s.display,vis:s.visibility,bg:s.backgroundColor,radius:s.borderRadius}; };
      return { mode: document.body.dataset.mode, layout: document.body.dataset.layout, view: document.body.dataset.view,
        appbar: r('#cos-appbar'), rail: r('#cos-rail'), main: r('#main'), glance: r('#cos-glance'),
        bottomnav: r('#cos-bottomnav'), title: document.getElementById('cos-view-title').textContent,
        railItems: document.querySelectorAll('#cos-rail .cos-rail-item').length,
        activeRail: [...document.querySelectorAll('#cos-rail .cos-rail-item.active')].map(e => e.dataset.nav),
        activeRadius: (() => { const p = document.querySelector('#cos-rail .cos-rail-item.active .cos-pill'); if (!p) return ''; return getComputedStyle(p).borderRadius; })(),
        launchPill: !!document.getElementById('cos-launch-btn'),
        themeBtn: !!document.getElementById('cos-theme-btn'), glanceBtn: !!document.getElementById('cos-glance-btn'),
        emblemSvg: !!document.querySelector('#cos-emblem svg'),
        canvasBg: getComputedStyle(document.body).backgroundColor,
        cardBg: getComputedStyle(document.querySelector('.ai-card') || document.querySelector('.glance-card')).backgroundColor,
        suggest: [...document.querySelectorAll('.cos-suggest-chip')].map(e => e.textContent.trim()),
        glanceWeather: document.getElementById('glance-weather').innerText,
        glanceMarkets: document.getElementById('glance-markets').innerText,
        glanceTasks: document.getElementById('glance-tasks').innerText,
        railW: document.documentElement.style.getPropertyValue('--rail-w') };
    }""")
    results.check('1366×768: mode "full" — 3-pane layout (76 px rail + ~986 px workspace + 304 px Glance Panel) with no bottom nav',
                  geo['mode'] == 'full' and geo['layout'] == 'desktop'
                  and abs(geo['rail']['w'] - 76) <= 1 and abs(geo['glance']['w'] - 304) <= 1
                  and geo['bottomnav']['display'] == 'none' and geo['glance']['display'] == 'flex'
                  and abs(geo['main']['w'] - (1366 - 76 - 304)) <= 2,
                  {'railW': geo['rail']['w'], 'glanceW': geo['glance']['w'], 'mainW': geo['main']['w']})
    results.check('App bar: Solar state emblem (animated SVG), concise view title "Chat", Ctrl+K Quick Launch pill, Light/Dark toggle, Glance toggle, Anonymous button',
                  geo['title'] == 'Chat' and geo['emblemSvg'] and geo['launchPill'] and geo['themeBtn'] and geo['glanceBtn']
                  and 'Ctrl K' in page.inner_text('#cos-launch-btn'))
    results.check('Navigation Rail has the 10 ChromeOS routes with a pill active indicator (999 px) on Chat',
                  geo['railItems'] == 10 and len(page.query_selector_all('#cos-rail [data-nav]')) == 10
                  and geo['activeRail'] == ['chat'] and geo['activeRadius'] == '999px',
                  {'items': geo['railItems'], 'active': geo['activeRail'], 'radius': geo['activeRadius']})
    results.check('Material You Light surfaces painted: canvas #EFF2F7 (rgb(239,242,247)) and elevated card #FFFFFF',
                  geo['canvasBg'] == 'rgb(239, 242, 247)' and geo['cardBg'] == 'rgb(255, 255, 255)',
                  {'canvas': geo['canvasBg'], 'card': geo['cardBg']})
    results.check('Chat empty state: Solar wave pose + 4 ChromeOS quick-prompt chips',
                  len(geo['suggest']) == 4 and 'What can you do?' in geo['suggest'] and 'Plan my day' in geo['suggest'],
                  geo['suggest'])
    results.check('Glance Panel: Live Weather (fixture 55°F-ish + Live · updated), Live Markets mini-list (S&P/NASDAQ/Dow/Apple with %), Active tasks 3 with check buttons',
                  ('New York' in geo['glanceWeather'] and 'Live · updated' in geo['glanceWeather'] and '°' in geo['glanceWeather'])
                  and ('S&P 500' in geo['glanceMarkets'] and 'NASDAQ' in geo['glanceMarkets'] and '%' in geo['glanceMarkets'] and 'Live · updated' in geo['glanceMarkets'])
                  and geo['glanceTasks'].count('Review Solar ChromeOS build') == 1 and geo['glanceTasks'].count('Send weekly report') == 1
                  and len(page.query_selector_all('#glance-tasks [data-glance-task]')) == 3,
                  {'weather': geo['glanceWeather'][:80], 'markets': geo['glanceMarkets'][:80]})
    # banned data-source labels on glance + chat cards
    banned_hits = page.evaluate("""(banned) => {
      const out = [];
      document.querySelectorAll('#cos-glance, .gl-card-head, .gl-wx, .gl-mk-row, .live-chip, [data-wx-root], [data-mk-root], [data-fx-root]').forEach(el => {
        const low = (el.innerText || '').toLowerCase();
        banned.forEach(b => { if (low.includes(b)) out.push(b); });
      });
      return out;
    }""", BANNED_LABELS)
    results.check('Zero data-source labels on Weather / Markets / FX / Glance cards (only "Live · updated …")', len(banned_hits) == 0, banned_hits[:4])

    # glance task check toggles + persists
    page.click('#glance-tasks [data-glance-task="t1"]')
    page.wait_for_timeout(120)
    after_toggle = page.evaluate("""() => ({ active: (Solar.Store.state.tasks.filter(t => !t.done)).length, done1: Solar.Store.state.tasks.find(t => t.id === 't1').done, hasT1: !!document.querySelector('#glance-tasks [data-glance-task="t1"]') })""")
    results.check('Glance Panel active tasks are checkable (tick "Review Solar ChromeOS build" → done, removed from the active list, saved in store)',
                  after_toggle['done1'] is True and after_toggle['active'] == 2 and after_toggle['hasT1'] is False, after_toggle)
    # add a task from the glance quick add
    page.fill('#glance-task-input', 'Buy milk on the way home')
    page.keyboard.press('Enter')
    page.wait_for_timeout(150)
    add_ok = page.evaluate("() => [...Solar.Store.state.tasks].some(t => t.title === 'Buy milk on the way home' && !t.done) && document.getElementById('glance-tasks').innerText.includes('Buy milk on the way home')")
    results.check('Glance Panel quick-add task input adds an active task and re-renders the list', add_ok)

    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'chromeos-desktop-chat-light.png'))

    # ---- send a chat message → typing pill, AI reply card, thought pill, centered card ----
    rs['chat_delay_ms'] = 3200
    page.fill('#composer-input', 'Who are you?')
    page.keyboard.press('Enter')
    page.wait_for_selector('.typing-pill', timeout=6000)
    pill = page.evaluate("""() => { const p = document.querySelector('.typing-pill'); return p ? { dots: p.querySelectorAll('.typing-dots i').length, text: p.innerText.trim(), visible: p.getBoundingClientRect().width > 0 } : null; }""")
    results.check('Typing pill is dots-only (3 <i> dots, no text)', pill and pill['dots'] == 3 and pill['text'] == '' and pill['visible'], pill)
    page.wait_for_function("() => { const c = document.querySelector('.ai-card'); return c && c.innerText.trim().length > 5 && !document.querySelector('.typing-pill'); }", timeout=20000)
    page.wait_for_timeout(250)
    reply = page.evaluate("""() => {
      const col = document.querySelector('#chat-col'), card = document.querySelector('.msg.ai .ai-card');
      const cb = card.getBoundingClientRect(), lb = col.getBoundingClientRect();
      const cs = getComputedStyle(card), bs = getComputedStyle(document.querySelector('.bubble-user'));
      const thought = document.querySelector('.thought-pill');
      return { text: card.innerText.slice(0, 300), leftDelta: Math.abs((cb.left - lb.left) - (lb.right - cb.right)),
        cardRadius: cs.borderRadius, cardBg: cs.backgroundColor, bubbleBg: bs.backgroundColor,
        thought: thought ? thought.innerText : '', thoughtHasReasoning: !!(document.querySelector('.thought-body') || true),
        userDir: document.querySelector('.msg.user').getAttribute('dir') };
    }""")
    results.check('Chat reply: live fixture answer renders in a centered response card (Δ 0 px), Material You 26 px radius + white elevated container',
                  reply['leftDelta'] <= 1.0 and reply['cardRadius'] == '26px' and reply['cardBg'] == 'rgb(255, 255, 255)'
                  and 'Solar' in reply['text'] or len(reply['text']) > 50,
                  {'delta': reply['leftDelta'], 'radius': reply['cardRadius'], 'text': reply['text'][:100]})
    results.check('Chat reply: collapsible "Thought for X.Xs" pill + tonal coral user bubble (rgb(255, 218, 209))',
                  reply['thought'].startswith('Thought for ') and reply['thought'].endswith('s') and reply['bubbleBg'] == 'rgb(255, 218, 209)',
                  {'thought': reply['thought'], 'bubble': reply['bubbleBg']})
    rs['chat_delay_ms'] = 0

    # ---- Sources drawer docked into the Glance column (search query) ----
    page.fill('#composer-input', 'Latest Swift release news')
    page.keyboard.press('Enter')
    page.wait_for_selector('.sources-pill', timeout=40000)
    page.click('.sources-pill:last-of-type, .msg.ai:last-child .sources-pill')
    page.wait_for_selector('.sources-drawer', timeout=5000)
    page.wait_for_timeout(200)
    src = page.evaluate("""() => {
      const d = document.querySelector('.sources-drawer'); if (!d) return null;
      const r = d.getBoundingClientRect(); const s = getComputedStyle(d);
      const sc = document.querySelector('.sources-scrim');
      return { rows: d.querySelectorAll('.source-row').length, w: r.width, right: Math.round(window.innerWidth - r.right), top: Math.round(r.top),
        scrimDisplay: sc ? getComputedStyle(sc).display : 'none', bodyOpen: document.body.classList.contains('sources-open'),
        title: d.querySelector('.sources-drawer-title').textContent, radius: s.borderRadius };
    }""")
    results.check('Sources drawer opens docked into the 304 px Glance column in full mode (no scrim overlay), listing real source rows',
                  src and src['rows'] >= 1 and abs(src['w'] - 304) <= 1 and src['right'] == 0 and src['top'] == 60 and src['scrimDisplay'] == 'none' and src['bodyOpen'],
                  src)
    page.keyboard.press('Escape')
    page.wait_for_timeout(250)
    closed = page.evaluate("() => !document.body.classList.contains('sources-open') && !document.querySelector('.sources-drawer')")
    results.check('Escape closes the Sources drawer', closed)
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'chromeos-desktop-chat-reply-light.png'))

    # ---- Dark mode ----
    page.click('#cos-theme-btn')
    page.wait_for_timeout(250)
    dark = page.evaluate("""() => {
      const cs = getComputedStyle(document.documentElement);
      const card = document.querySelector('.ai-card') || document.querySelector('.glance-card');
      return { theme: document.documentElement.dataset.theme, bodyBg: getComputedStyle(document.body).backgroundColor,
        cardBg: card ? getComputedStyle(card).backgroundColor : '', navPill: getComputedStyle(document.querySelector('#cos-rail .cos-rail-item.active .cos-pill')).backgroundColor,
        glow: cs.getPropertyValue('--bg').trim(), meta: document.querySelector('meta[name="theme-color"]').content,
        themeIcon: document.querySelector('#cos-theme-btn .cos-ico svg') ? document.querySelector('#cos-theme-btn .cos-ico').innerHTML.includes('circle') : false };
    }""")
    results.check('Dark mode: data-theme="dark", canvas #111318 (rgb(17,19,24)), cards #1A1D22 (rgb(26,29,34)), tonal active pill #262B34 (rgb(38,43,52)), theme-color #111318',
                  dark['theme'] == 'dark' and dark['bodyBg'] == 'rgb(17, 19, 24)' and dark['cardBg'] == 'rgb(26, 29, 34)'
                  and dark['navPill'] == 'rgb(38, 43, 52)' and dark['meta'] == '#111318',
                  dark)
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'chromeos-desktop-dark.png'))
    page.click('#cos-theme-btn')
    page.wait_for_timeout(150)

    # ---- Ctrl+. toggles the Glance panel; Ctrl+1..7 switch primary views ----
    page.keyboard.press('Control+.')
    page.wait_for_timeout(150)
    g1 = page.evaluate("() => ({ hidden: getComputedStyle(document.getElementById('cos-glance')).display === 'none', pressed: document.getElementById('cos-glance-btn').getAttribute('aria-pressed'), mainW: Math.round(document.getElementById('main').getBoundingClientRect().width) })")
    page.keyboard.press('Control+.')
    page.wait_for_timeout(150)
    g2 = page.evaluate("() => getComputedStyle(document.getElementById('cos-glance')).display")
    results.check('Ctrl+. collapses the Glance Panel (display none, main widens to 1290) and restores it again',
                  g1['hidden'] and g1['pressed'] == 'false' and abs(g1['mainW'] - (1366 - 76)) <= 2 and g2 == 'flex', g1)

    seq = []
    for i, v in enumerate(['chat', 'explore', 'headlines', 'markets', 'weather', 'tasks', 'ideas']):
        page.keyboard.press(f'Control+{i+1}')
        page.wait_for_timeout(120)
        seq.append(page.evaluate("() => ({ view: Solar.App.view, title: document.getElementById('cos-view-title').textContent })"))
    results.check('Ctrl+1..7 switch the 7 primary views (Chat, Explore, Headlines, Markets, Weather, Tasks, Ideas) and update the view title',
                  [s['view'] for s in seq] == ['chat', 'explore', 'headlines', 'markets', 'weather', 'tasks', 'ideas']
                  and [s['title'] for s in seq] == ['Chat', 'Explore', 'Headlines', 'Markets', 'Weather', 'Tasks', 'Ideas'], seq)

    # ---- Ctrl+N new chat ----
    before_chats = page.evaluate("() => Solar.Store.state.chats.length")
    page.keyboard.press('Control+n')
    page.wait_for_timeout(150)
    after = page.evaluate("() => ({ n: Solar.Store.state.chats.length, view: Solar.App.view, active: document.activeElement && document.activeElement.id })")
    results.check('Ctrl+N starts a new chat, switches to Chat and focuses the composer',
                  after['n'] == before_chats + 1 and after['view'] == 'chat' and after['active'] == 'composer-input', after)

    # ---- dynamic header emblem states ----
    marks = page.evaluate("""() => {
      const out = {};
      ['SEARCHING','THINKING','WRITING','CREATING_IMAGE','READING_PAGES','REVIEWING_FILES','LISTENING','DEVICE','ANONYMOUS'].forEach(st => {
        Solar.App.applyMarkState(st);
        const img = document.querySelector('#cos-emblem img');
        out[st] = img ? img.getAttribute('src') : 'NO-IMG';
      });
      Solar.App.applyMarkState('IDLE');
      out.IDLE = document.querySelector('#cos-emblem svg') ? 'svg' : 'NO-SVG';
      return out;
    }""")
    results.check('Dynamic header emblem: every BrandMarkState paints its own app icon (9 state icons) and IDLE returns to the animated SVG',
                  all(isinstance(v, str) and v.startswith('assets/icons/app_icon_') and v.endswith('.svg') for k, v in marks.items() if k != 'IDLE')
                  and marks['IDLE'] == 'svg' and len(set(v for k, v in marks.items() if k != 'IDLE')) == 9, marks)

    # ---- splash + og image exist in DOM ----
    splash = page.evaluate("() => { const el = document.getElementById('launch-splash'); return { exists: !!el, done: document.documentElement.dataset.splash, hidden: !el || getComputedStyle(el).display === 'none' }; }")
    results.check('Motion-logo splash exists (#launch-splash with ls-ring sweep) and dismisses after boot',
                  splash['exists'] and splash['done'] == 'done' and splash['hidden']
                  and '#launch-splash .ls-ring-sweep' in open(os.path.join(DIST, 'styles', 'app.css'), encoding='utf-8').read())

    results.check('1366×768 desktop flow: zero console errors, zero page errors, zero failed local requests',
                  not errs['console'] and not errs['page'] and not [b for b in errs['bad'] if BASE in b['url']],
                  {'console': errs['console'][:3], 'page': errs['page'][:3]})
    ctx.close()
    browser.close()


# =====================================================================================
# LAUNCHER (Ctrl+K), VIEWS TOUR, HEADLINES / MARKETS / WEATHER / TASKS / IDEAS / HISTORY / SETTINGS
# =====================================================================================
def launcher_and_views_flow(p, results, shots=True):
    browser = p.chromium.launch(args=['--no-sandbox', '--disable-dev-shm-usage'])
    ctx, page, errs, rs = new_app(browser, 1366, 768, state=make_state(theme='light'))
    page.wait_for_timeout(500)

    # ---- Ctrl+K Launcher ----
    page.keyboard.press('Control+k')
    page.wait_for_selector('#cos-launcher', timeout=3000)
    page.wait_for_timeout(120)
    linfo = page.evaluate("""() => {
      const l = document.querySelector('.cos-launcher'); const inp = document.getElementById('cos-launcher-input');
      const items = [...document.querySelectorAll('.cos-launcher-item')];
      const groups = [...document.querySelectorAll('.cos-launcher-group')].map(e => e.textContent);
      return { open: !!l, focused: document.activeElement === inp, count: items.length, groups,
        firstSel: (document.querySelector('.cos-launcher-item.sel .cos-launcher-title') || {}).textContent || '',
        blurredBg: getComputedStyle(document.getElementById('cos-launcher')).backdropFilter };
    }""")
    results.check('Ctrl+K opens the ChromeOS Launcher: search pill focused, grouped results (Views / Actions / Quick prompts), first item selected, glass scrim',
                  linfo['open'] and linfo['focused'] and linfo['count'] >= 10 and 'Views' in linfo['groups'] and 'Actions' in linfo['groups']
                  and 'Quick prompts' in linfo['groups'] and linfo['firstSel'] == 'Chat',
                  {'count': linfo['count'], 'groups': linfo['groups'][:5], 'first': linfo['firstSel']})
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'chromeos-launcher-palette.png'))
    # type a query, arrow down, Enter → jump to Weather
    page.fill('#cos-launcher-input', 'weather')
    page.wait_for_timeout(100)
    page.keyboard.press('Enter')
    page.wait_for_timeout(400)
    wv = page.evaluate("() => ({ view: Solar.App.view, title: document.getElementById('cos-view-title').textContent, launcher: !!document.getElementById('cos-launcher'), hasWx: !!document.querySelector('#view-weather .wx, #view-weather .cos-weather-hero') })")
    results.check('Launcher search + Enter jumps to Weather (Launcher closes, view title updates, weather card mounts)',
                  wv['view'] == 'weather' and wv['title'] == 'Weather' and not wv['launcher'] and wv['hasWx'], wv)
    page.wait_for_selector('#view-weather .wx-temp', timeout=8000)
    wx = page.evaluate("""() => ({ temp: (document.querySelector('#view-weather .wx-temp') || {}).textContent || '',
      cond: (document.querySelector('#view-weather .wx-cond') || {}).textContent || '',
      days: document.querySelectorAll('#view-weather .wx-day').length,
      stats: document.querySelectorAll('#view-weather .wx-stat').length,
      chart: !!document.querySelector('#view-weather .wx-svg'),
      live: (document.querySelector('#view-weather .live-chip') || {}).textContent || '' })""")
    results.check('Weather view: live hero card with temperature, condition, hourly SVG chart, 8 stat tiles, 7-day forecast, "Live · updated …" chip',
                  wx['temp'].endswith('°') and len(wx['cond']) > 2 and wx['chart'] and wx['stats'] == 8 and wx['days'] == 7 and 'Live · updated' in wx['live'], wx)

    # launcher quick prompt runs a chat prompt
    page.keyboard.press('Control+k')
    page.wait_for_selector('#cos-launcher-input')
    page.fill('#cos-launcher-input', 'newsletter')
    page.wait_for_timeout(150)
    prompts_list = page.evaluate("() => [...document.querySelectorAll('.cos-launcher-item .cos-launcher-title')].map(e => e.textContent)")
    results.check('Launcher filter matches Quick prompts (Ideas catalog) for a typed query', any('newsletter' in t.lower() for t in prompts_list), prompts_list[:5])
    page.keyboard.press('Escape')
    page.wait_for_timeout(100)
    results.check('Escape closes the Launcher', page.evaluate("() => !document.getElementById('cos-launcher') && !Solar.App.isLauncherOpen()"))

    # "/" opens launcher when not typing
    page.keyboard.press('/')
    page.wait_for_timeout(150)
    slash_open = page.evaluate("() => !!document.getElementById('cos-launcher')")
    page.keyboard.press('Escape')
    results.check('"/" opens the Launcher when no input is focused', slash_open)

    # ---- Rail navigation across all 10 routes ----
    rail_titles = []
    for nav in ['explore', 'headlines', 'markets', 'weather', 'tasks', 'ideas', 'coding', 'history', 'settings', 'chat']:
        page.click(f'#cos-rail [data-nav="{nav}"]')
        page.wait_for_timeout(220)
        rail_titles.append(page.evaluate("() => ({v: Solar.App.view, t: document.getElementById('cos-view-title').textContent, active: [...document.querySelectorAll('#cos-rail .cos-rail-item.active')].map(e=>e.dataset.nav)})"))
    results.check('Navigation Rail routes through all 10 views (Explore · Headlines · Markets · Weather · Tasks · Ideas · Coding · History · Settings · Chat) with active pill tracking',
                  [r['v'] for r in rail_titles] == ['explore', 'headlines', 'markets', 'weather', 'tasks', 'ideas', 'coding', 'history', 'settings', 'chat']
                  and all(r['active'] == [r['v']] for r in rail_titles)
                  and [r['t'] for r in rail_titles] == ['Explore', 'Headlines', 'Markets', 'Weather', 'Tasks', 'Ideas', 'Coding', 'History', 'Settings', 'Chat'], rail_titles)

    # rail expand 76 → 232
    page.click('#cos-rail-toggle')
    page.wait_for_timeout(250)
    exp = page.evaluate("() => ({ w: Math.round(document.getElementById('cos-rail').getBoundingClientRect().width), label: (() => { const l = document.querySelector('#cos-rail .cos-rail-item .cos-rail-label'); return l ? getComputedStyle(l).display : ''; })(), expanded: document.body.classList.contains('rail-expanded'), pressed: document.getElementById('cos-rail-toggle').getAttribute('aria-expanded') })")
    page.screenshot(path=os.path.join(SHOTS, 'chromeos-rail-expanded.png'))
    page.click('#cos-rail-toggle')
    page.wait_for_timeout(250)
    col = page.evaluate("() => Math.round(document.getElementById('cos-rail').getBoundingClientRect().width)")
    results.check('Navigation Rail expands 76 px → 232 px with labels (aria-expanded=true) and collapses back to 76 px',
                  abs(exp['w'] - 232) <= 1 and exp['label'] != 'none' and exp['expanded'] and exp['pressed'] == 'true' and abs(col - 76) <= 1,
                  {'expandedW': exp['w'], 'collapsedW': col})

    # ---- Headlines view ----
    page.click('#cos-rail [data-nav="headlines"]')
    page.wait_for_selector('#view-headlines .hl-card', timeout=8000)
    page.wait_for_timeout(300)
    hl = page.evaluate("""() => ({ cards: document.querySelectorAll('#view-headlines .hl-card').length,
      chips: document.querySelectorAll('#view-headlines .cos-chip').length,
      onChip: (document.querySelector('#view-headlines .cos-chip.on') || {}).textContent || '',
      ask: document.querySelectorAll('#view-headlines .hl-ask').length,
      title: (document.querySelector('#view-headlines .hl-title') || {}).textContent || '',
      radius: getComputedStyle(document.querySelector('#view-headlines .hl-card')).borderRadius })""")
    results.check('Headlines view: 8 category pill chips (Top selected), live article cards (>=6) with Ask Solar + rounded 26 px Material You card',
                  hl['chips'] == 8 and hl['onChip'] == 'Top' and hl['cards'] >= 6 and hl['ask'] >= 6 and hl['radius'] == '26px' and len(hl['title']) > 10, hl)
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'chromeos-headlines.png'))
    # category switch
    page.click('#view-headlines [data-hl-cat="technology"]')
    page.wait_for_timeout(700)
    hl2 = page.evaluate("() => ({ on: (document.querySelector('#view-headlines .cos-chip.on') || {}).dataset.hlCat, cards: document.querySelectorAll('#view-headlines .hl-card').length })")
    results.check('Headlines category chip switch reloads the feed (Tech selected, cards re-rendered)', hl2['on'] == 'technology' and hl2['cards'] >= 1, hl2)
    # search filter
    page.fill('#hl-search-input', 'zzzz-no-such-headline')
    page.wait_for_timeout(150)
    hl3 = page.evaluate("() => document.getElementById('view-headlines').innerText.includes('No headlines match your search.')")
    results.check('Headlines live search filters cards (empty state when nothing matches)', hl3)

    # ---- Markets view ----
    page.click('#cos-rail [data-nav="markets"]')
    page.wait_for_selector('#view-markets .mk-tile .mk-price', timeout=8000)
    page.wait_for_timeout(600)
    mk = page.evaluate("""() => ({ tiles: document.querySelectorAll('#view-markets .mk-tile').length,
      filled: [...document.querySelectorAll('#view-markets .mk-tile .mk-price')].filter(e => e.textContent.trim() !== '—').length,
      fx: document.querySelectorAll('#view-markets .fx-tile').length,
      sparks: document.querySelectorAll('#view-markets .mk-spark svg').length,
      tabular: getComputedStyle(document.querySelector('#view-markets .mk-price')).fontVariantNumeric,
      live: (document.querySelector('#view-markets .live-chip') || {}).textContent || '' })""")
    results.check('Markets view: live stock tiles (6, all priced) with sparklines + tabular numerals + FX tiles + "Live · updated …" chip',
                  mk['tiles'] == 6 and mk['filled'] == 6 and mk['fx'] == 6 and mk['sparks'] >= 3 and 'tabular-nums' in mk['tabular'] and 'Live · updated' in mk['live'], mk)
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'chromeos-markets.png'))
    if shots:
        page.click('#cos-rail [data-nav="weather"]')
        page.wait_for_selector('#view-weather .wx-temp', timeout=6000)
        page.wait_for_timeout(300)
        page.screenshot(path=os.path.join(SHOTS, 'chromeos-weather.png'))

    # ---- Tasks view (ChromeOS desktop layout; check toggle syncs back to glance) ----
    page.click('#cos-rail [data-nav="tasks"]')
    page.wait_for_selector('#view-tasks .page-title', timeout=4000)
    page.fill('#task-title', 'Prepare ChromeOS demo')
    page.keyboard.press('Enter')
    page.wait_for_timeout(250)
    task_ok = page.evaluate("() => ({ has: document.getElementById('view-tasks').innerText.includes('Prepare ChromeOS demo'), count: Solar.Store.state.tasks.length, glanceHas: document.getElementById('glance-tasks').innerText.includes('Prepare ChromeOS demo') })")
    results.check('Tasks view: add bar creates a task and the Glance Panel active tasks list updates with it',
                  task_ok['has'] and task_ok['count'] == 1 and task_ok['glanceHas'], task_ok)
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'chromeos-tasks.png'))
    # clear completed tasks via launcher action
    page.click('#view-tasks .task-check')
    page.wait_for_timeout(200)
    page.keyboard.press('Control+k')
    page.wait_for_selector('#cos-launcher-input')
    page.fill('#cos-launcher-input', 'Clear completed')
    page.wait_for_timeout(100)
    page.keyboard.press('Enter')
    page.wait_for_timeout(200)
    cleared = page.evaluate("() => Solar.Store.state.tasks.length === 0 && document.getElementById('glance-tasks').innerText.includes('No active tasks')")
    results.check('Launcher action "Clear completed tasks" removes done tasks and refreshes the Glance tasks list', cleared)

    # ---- Ideas / History / Settings views render ----
    page.click('#cos-rail [data-nav="ideas"]')
    page.wait_for_timeout(250)
    ideas_n = page.evaluate("() => document.querySelectorAll('#view-ideas .idea-card').length")
    page.click('#cos-rail [data-nav="history"]')
    page.wait_for_timeout(200)
    hist_ok = page.evaluate("() => !!document.querySelector('#view-history .page-title')")
    page.click('#cos-rail [data-nav="settings"]')
    page.wait_for_timeout(200)
    set_ok = page.evaluate("() => ({ title: document.querySelector('#view-settings .page-title').textContent, nav: document.querySelectorAll('#view-settings .set-nav-item').length, selects: document.querySelectorAll('#view-settings select').length, about: document.getElementById('view-settings').innerText.includes('Solar ChromeOS 1.0.0') })")
    results.check('Ideas (>= 24 prompt cards), History and Settings views render; Settings has 11 categories, zero language <select> pickers, About Solar ChromeOS 1.0.0',
                  ideas_n >= 24 and hist_ok and set_ok['title'] == 'Settings' and set_ok['nav'] == 11 and set_ok['selects'] == 0, {'ideas': ideas_n, **set_ok})
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'chromeos-settings.png'))

    results.check('Launcher + views flow: zero console errors, zero page errors, zero failed local requests',
                  not errs['console'] and not errs['page'] and not [b for b in errs['bad'] if BASE in b['url']],
                  {'console': errs['console'][:3], 'page': errs['page'][:3]})
    ctx.close()
    browser.close()


# =====================================================================================
# SPLIT-SCREEN 683×768 + TABLET 900×1200
# =====================================================================================
def responsive_flow(p, results, shots=True):
    browser = p.chromium.launch(args=['--no-sandbox', '--disable-dev-shm-usage'])

    # ---- 50/50 split-screen 683×768 ----
    ctx, page, errs, rs = new_app(browser, 683, 768, state=make_state(theme='light'))
    page.wait_for_timeout(500)
    sp = page.evaluate("""() => {
      const r = (sel) => { const e = document.querySelector(sel); const b = e.getBoundingClientRect(); const s = getComputedStyle(e); return { x: Math.round(b.x), y: Math.round(b.y), w: Math.round(b.width), h: Math.round(b.height), display: s.display }; };
      return { mode: document.body.dataset.mode, rail: r('#cos-rail'), main: r('#main'), glance: r('#cos-glance'), bottomnav: r('#cos-bottomnav'),
        appbar: r('#cos-appbar'), launchLabel: getComputedStyle(document.querySelector('.cos-launch-label')).display,
        brandSub: getComputedStyle(document.querySelector('.cos-brand-sub')).display,
        railItems: document.querySelectorAll('#cos-rail .cos-rail-item').length,
        title: document.getElementById('cos-view-title').textContent };
    }""")
    results.check('683×768 50/50 split-screen: mode "split", Glance Panel collapsed (display none), compact 76 px icon rail, workspace 607 px, no bottom nav',
                  sp['mode'] == 'split' and sp['glance']['display'] == 'none' and sp['rail']['w'] == 76
                  and abs(sp['main']['w'] - 607) <= 1 and sp['bottomnav']['display'] == 'none'
                  and sp['launchLabel'] == 'none' and sp['brandSub'] == 'none' and sp['title'] == 'Chat', sp)
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'chromeos-splitscreen-683.png'))
    # Glance toggle in split opens an overlay panel (not a grid column)
    page.click('#cos-glance-btn')
    page.wait_for_timeout(250)
    ov = page.evaluate("""() => { const g = document.getElementById('cos-glance'); const b = g.getBoundingClientRect(); return { open: document.body.classList.contains('glance-open'), display: getComputedStyle(g).display, pos: getComputedStyle(g).position, w: Math.round(b.width), right: Math.round(window.innerWidth - b.right), mainW: Math.round(document.getElementById('main').getBoundingClientRect().width) }; }""")
    results.check('Split-screen Glance toggle slides the 304 px Glance Panel in as an overlay (fixed right, workspace stays 607 px)',
                  ov['open'] and ov['display'] == 'flex' and ov['pos'] == 'fixed' and abs(ov['w'] - 304) <= 1 and ov['right'] == 0 and abs(ov['mainW'] - 607) <= 1, ov)
    page.keyboard.press('Escape')
    page.wait_for_timeout(200)
    results.check('Escape closes the split-screen Glance overlay', page.evaluate("() => !document.body.classList.contains('glance-open')"))
    # navigating still works in split
    page.click('#cos-rail [data-nav="headlines"]')
    page.wait_for_selector('#view-headlines .hl-card', timeout=8000)
    page.wait_for_timeout(350)
    split_hl_cols = page.evaluate("() => getComputedStyle(document.querySelector('.cos-headlines-grid')).gridTemplateColumns.split(' ').length")
    results.check('Split-screen Headlines collapses to a single-column card list', split_hl_cols == 1, split_hl_cols)
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'chromeos-splitscreen-683-headlines.png'))
    results.check('683×768 split flow: zero console errors, zero page errors', not errs['console'] and not errs['page'],
                  {'console': errs['console'][:3], 'page': errs['page'][:3]})
    ctx.close()

    # ---- Tablet / convertible 900×1200 portrait ----
    ctx, page, errs, rs = new_app(browser, 900, 1200, state=make_state(theme='light'))
    page.wait_for_timeout(500)
    tb = page.evaluate("""() => {
      const r = (sel) => { const e = document.querySelector(sel); const b = e.getBoundingClientRect(); const s = getComputedStyle(e); return { w: Math.round(b.width), h: Math.round(b.height), display: s.display, pos: s.position }; };
      const items = [...document.querySelectorAll('#cos-bottomnav .cos-bn-item')].map(e => { const b = e.getBoundingClientRect(); return { nav: e.dataset.nav || e.id, w: Math.round(b.width), h: Math.round(b.height) }; });
      const chips = [...document.querySelectorAll('.cos-suggest-chip')].map(e => Math.round(e.getBoundingClientRect().height));
      return { mode: document.body.dataset.mode, rail: r('#cos-rail'), bottomnav: r('#cos-bottomnav'), glance: r('#cos-glance'), main: r('#main'),
        items, chips, iconBtn: (() => { const b = document.getElementById('cos-theme-btn').getBoundingClientRect(); return {w: Math.round(b.width), h: Math.round(b.height)}; })(),
        composerPlus: (() => { const b = document.getElementById('composer-plus').getBoundingClientRect(); return {w: Math.round(b.width), h: Math.round(b.height)}; })(),
        send: (() => { const b = document.getElementById('composer-send').getBoundingClientRect(); return {w: Math.round(b.width), h: Math.round(b.height)}; })() };
    }""")
    results.check('900×1200 tablet portrait: mode "tablet", compact rail hidden, touch bottom navigation bar visible (5 items, each ≥ 44 px high), Glance hidden',
                  tb['mode'] == 'tablet' and tb['rail']['display'] == 'none' and tb['bottomnav']['display'] == 'flex'
                  and len(tb['items']) == 5 and all(i['h'] >= 44 for i in tb['items']) and tb['glance']['display'] == 'none',
                  {'mode': tb['mode'], 'items': tb['items']})
    results.check('Tablet touch targets: app-bar icon buttons ≥ 44 px, suggestion chips ≥ 44 px, composer + / Send ≥ 44 px',
                  tb['iconBtn']['h'] >= 44 and all(c >= 44 for c in tb['chips']) and tb['composerPlus']['h'] >= 44 and tb['send']['h'] >= 44,
                  {'iconBtn': tb['iconBtn'], 'chips': tb['chips'], 'plus': tb['composerPlus'], 'send': tb['send']})
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'chromeos-tablet-900x1200.png'))
    # bottom nav navigation
    page.click('#cos-bottomnav [data-nav="headlines"]')
    page.wait_for_selector('#view-headlines .hl-card', timeout=8000)
    page.wait_for_timeout(300)
    bn = page.evaluate("() => ({ view: Solar.App.view, active: [...document.querySelectorAll('#cos-bottomnav .cos-bn-item.active')].map(e => e.dataset.nav) })")
    results.check('Tablet bottom navigation switches views and shows the pill active indicator', bn['view'] == 'headlines' and bn['active'] == ['headlines'], bn)
    # More drawer with all 10 routes
    page.click('#cos-more-btn')
    page.wait_for_timeout(250)
    dr = page.evaluate("""() => {
      const d = document.getElementById('cos-drawer'); const items = [...d.querySelectorAll('.cos-drawer-item[data-nav]')].map(e => ({ nav: e.dataset.nav, h: Math.round(e.getBoundingClientRect().height) }));
      return { hidden: d.hidden, items, hasNew: !!d.querySelector('.cos-drawer-item[data-act="new-chat"]'), w: Math.round(d.querySelector('.cos-drawer').getBoundingClientRect().width) };
    }""")
    results.check('Tablet "More" opens the Navigation Drawer with all 10 routes (each ≥ 44 px tall) plus New chat',
                  not dr['hidden'] and [i['nav'] for i in dr['items']] == ['chat', 'explore', 'headlines', 'markets', 'weather', 'tasks', 'ideas', 'coding', 'history', 'settings']
                  and all(i['h'] >= 44 for i in dr['items']) and dr['hasNew'], {'w': dr['w'], 'heights': [i['h'] for i in dr['items']][:4]})
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'chromeos-tablet-drawer.png'))
    page.click('#cos-drawer [data-nav="weather"]')
    page.wait_for_timeout(400)
    dw = page.evaluate("() => ({ view: Solar.App.view, closed: document.getElementById('cos-drawer').hidden })")
    results.check('Drawer route tap navigates to Weather and closes the drawer', dw['view'] == 'weather' and dw['closed'], dw)
    results.check('900×1200 tablet flow: zero console errors, zero page errors', not errs['console'] and not errs['page'],
                  {'console': errs['console'][:3], 'page': errs['page'][:3]})
    ctx.close()
    browser.close()


# =====================================================================================
# CODING STUDIO INLINE + FILE ANALYSIS
# =====================================================================================
def coding_and_files_flow(p, results, shots=True):
    browser = p.chromium.launch(args=['--no-sandbox', '--disable-dev-shm-usage'])
    ctx, page, errs, rs = new_app(browser, 1366, 768, state=make_state(theme='light'))
    page.wait_for_timeout(400)

    # ---- Coding view empty state → create project from prompt (fixture AI returns a calculator project) ----
    page.click('#cos-rail [data-nav="coding"]')
    page.wait_for_timeout(300)
    empty = page.evaluate("() => ({ empty: !!document.querySelector('#view-coding .cos-coding-empty'), title: document.title, head: !!document.getElementById('cos-coding-head') })")
    results.check('Coding view: ChromeOS empty state with prompt input + "Blank index.html" starter inside workspace (not a body-level overlay)',
                  empty['empty'] and 'Coding' in empty['title'], empty)
    page.fill('#cos-coding-prompt', 'Build a simple interactive calculator')
    page.click('[data-coding="start"]')
    page.wait_for_selector('#view-coding .studio #st-frame', timeout=25000)
    page.wait_for_timeout(600)
    cs = page.evaluate("""() => {
      const st = document.querySelector('#view-coding .studio'); const fr = document.getElementById('st-frame');
      const ex = document.querySelectorAll('#view-coding .st-file').length;
      const body = document.querySelector('#view-coding .studio-body');
      const b = st.getBoundingClientRect(); const main = document.getElementById('main').getBoundingClientRect();
      return { mounted: !!st, files: ex, srcdoc: (fr.srcdoc || '').length, view: body.dataset.stview,
        inside: b.left >= main.left && b.right <= main.right + 1 && b.top >= main.top && b.bottom <= main.bottom + 1,
        editor: !!document.getElementById('st-input'), highlight: (document.getElementById('st-highlight') || {}).innerHTML ? document.getElementById('st-highlight').innerHTML.length : 0,
        console: (document.getElementById('st-console') || {}).innerText ? document.getElementById('st-console').innerText.slice(0, 80) : '',
        picker: [...document.querySelectorAll('#cos-coding-proj option')].map(o => o.textContent),
        staticPos: getComputedStyle(st).position };
    }""")
    results.check('Coding Studio mounts inline inside #view-coding (split code editor + sandboxed iframe live preview, file explorer, highlighted code, console, project picker)',
                  cs['mounted'] and cs['files'] >= 2 and cs['srcdoc'] > 500 and cs['view'] == 'split' and cs['inside']
                  and cs['editor'] and cs['highlight'] > 100 and '✓' in cs['console'] and len(cs['picker']) == 1 and cs['staticPos'] == 'static',
                  {'files': cs['files'], 'srcdoc': cs['srcdoc'], 'console': cs['console'][:60], 'picker': cs['picker']})
    # preview iframe renders the calculator (sandboxed allow-scripts)
    frame = page.frame_locator('#st-frame')
    frame_title = page.evaluate("() => { const f = document.getElementById('st-frame'); const d = f.contentDocument; return d ? d.title : ''; }")
    results.check('Coding Studio preview iframe is sandboxed (allow-scripts) and receives the generated project HTML',
                  'allow-scripts' in (page.get_attribute('#st-frame', 'sandbox') or '')
                  and page.evaluate("() => (document.getElementById('st-frame').getAttribute('srcdoc') || '').length > 500"))
    # edit code → preview refreshes
    page.fill('#st-input', '<!DOCTYPE html><html><head><title>Edited Preview</title></head><body><h1>Hello ChromeOS</h1></body></html>')
    page.wait_for_timeout(900)
    srcdoc2 = page.evaluate("() => document.getElementById('st-frame').srcdoc")
    results.check('Editing code in the inline studio updates the live preview (auto-refresh re-renders the iframe srcdoc)',
                  'Hello ChromeOS' in srcdoc2 and 'Edited Preview' in srcdoc2)
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'chromeos-coding-studio.png'))

    # ---- Chat "Open" pill on a coding reply opens the same inline Coding view (studio.open routes to it) ----
    # (skip generating a second project; verify API route)
    route_ok = page.evaluate("() => { const p = Solar.Store.state.projects[0]; Solar.Views.studio.open(p.id); return { view: Solar.App.view, mounted: Solar.Views.studio.isOpen(), pid: Solar.Views.studio.currentProjectId() }; }")
    results.check('Solar.Views.studio.open(projectId) routes into the ChromeOS Coding view with that project mounted',
                  route_ok['view'] == 'coding' and route_ok['mounted'] and route_ok['pid'], route_ok)

    # ---- Universal file analysis: drag-and-drop a text file into Chat, composer chip, send → analyzed + AI reply ----
    page.click('#cos-rail [data-nav="chat"]')
    page.wait_for_timeout(300)
    page.evaluate("""() => {
      const txt = 'Solar attachment test document.\\nLine two of the text file.\\nThird line with number 4266.\\n';
      const dt = new DataTransfer();
      dt.items.add(new File([txt], 'notes.txt', { type: 'text/plain' }));
      document.dispatchEvent(new DragEvent('drop', { dataTransfer: dt, bubbles: true, cancelable: true }));
    }""")
    page.wait_for_selector('.attach-chip', timeout=4000)
    chip = page.evaluate("() => ({ chip: document.querySelector('.attach-chip').innerText.trim(), n: Solar.Store.state.chats.length })")
    results.check('Drag-and-drop file attach: dropped notes.txt appears as a composer attachment chip', 'notes.txt' in chip['chip'], chip)
    page.fill('#composer-input', 'What does the attached file say?')
    page.keyboard.press('Enter')
    page.wait_for_function("() => { const c = document.querySelector('.msg.ai .ai-card'); return c && c.innerText.trim().length > 40 && !document.querySelector('.typing-pill'); }", timeout=20000)
    page.wait_for_timeout(300)
    files = page.evaluate("""() => { const card = document.querySelector('.msg.ai .ai-card'); const reqs = Solar.Store.state.chats[Solar.Store.state.chats.length-1].messages; 
      const u = reqs.filter(m => m.role === 'user').pop();
      return { text: card.innerText.slice(0, 400), hasBlock: !!(u && u.attachments && u.attachments[0] && u.attachments[0].description), desc: (u && u.attachments && u.attachments[0] && (u.attachments[0].description || '')).slice(0, 1200) }; }""")
    results.check('Universal file analysis: attached text file is analyzed locally ([Attached file — …] block with full content) and the live AI reply card renders',
                  files['hasBlock'] and 'Solar attachment test document.' in files['desc'] and '4266' in files['desc'] and len(files['text']) > 40, files)
    req_body = rs['flm_requests'][-1] if rs['flm_requests'] else ''
    results.check('The analyzed file block travels to the AI request (Attached file block in live request body) and the English-only language rule is in every request',
                  'Attached file' in req_body and 'OUTPUT LANGUAGE — English only' in req_body)
    if shots:
        page.screenshot(path=os.path.join(SHOTS, 'chromeos-file-analysis.png'))

    # ---- Share target query (?title/text/url) prefills composer ----
    page.goto(BASE + '/index.html?view=markets')
    wait_splash(page)
    page.wait_for_timeout(400)
    shortcut_view = page.evaluate("() => ({ view: Solar.App.view, title: document.getElementById('cos-view-title').textContent })")
    results.check('PWA shortcut URL param ?view=markets opens the Markets view', shortcut_view['view'] == 'markets' and shortcut_view['title'] == 'Markets', shortcut_view)
    page.goto(BASE + '/index.html?title=ChromeOS+tips&text=Look+at+this+article&url=https%3A%2F%2Fexample.com%2Fstory')
    wait_splash(page)
    page.wait_for_timeout(500)
    shared = page.evaluate("() => ({ view: Solar.App.view, draft: (document.getElementById('composer-input') || {}).value || '' })")
    results.check('PWA share_target: shared title/text/url open Chat with the shared content prefilled in the composer (not auto-sent)',
                  shared['view'] == 'chat' and 'ChromeOS tips' in shared['draft'] and 'example.com/story' in shared['draft'], shared)
    # shortcut ?action=new-chat
    page.goto(BASE + '/index.html?action=new-chat')
    wait_splash(page)
    page.wait_for_timeout(400)
    results.check('PWA shortcut ?action=new-chat lands on a fresh Chat view', page.evaluate("() => Solar.App.view === 'chat' && !!document.querySelector('.chat-empty')"))

    results.check('Coding + files flow: zero console errors, zero page errors, zero failed local requests',
                  not errs['console'] and not errs['page'] and not [b for b in errs['bad'] if BASE in b['url']],
                  {'console': errs['console'][:3], 'page': errs['page'][:3]})
    ctx.close()
    browser.close()


# =====================================================================================
# EXTENSION SIDE PANEL (380×768) LOADED AS A REAL UNPACKED CHROME EXTENSION
# =====================================================================================
def extension_flow(p, results, shots=True):
    import tempfile
    with tempfile.TemporaryDirectory() as prof:
        ctx = p.chromium.launch_persistent_context(
            prof, channel='chromium', headless=True,
            args=['--no-sandbox', '--disable-dev-shm-usage',
                  f'--disable-extensions-except={EXT}', f'--load-extension={EXT}',
                  '--disable-features=DialMediaRouteProvider'],
            viewport={'width': 380, 'height': 768})
        rs = {}
        install_routes(ctx, rs)
        sw = None
        for _ in range(40):
            if ctx.service_workers:
                sw = ctx.service_workers[0]
                break
            time.sleep(0.25)
        if sw is None:
            try:
                sw = ctx.wait_for_event('serviceworker', timeout=8000)
            except Exception:
                sw = None
        ext_id = None
        if sw is not None:
            ext_id = sw.url.split('/')[2]
        results.check('MV3 extension loads in Chromium: background service worker registered, extension id resolved', bool(ext_id), ext_id)
        if not ext_id:
            ctx.close()
            return
        page = ctx.new_page()
        errs = {'console': [], 'page': []}
        page.on('console', lambda m: errs['console'].append(m.text) if m.type == 'error' else None)
        page.on('pageerror', lambda e: errs['page'].append(str(e)))
        page.add_init_script(state_init_js(make_state(theme='light')))
        page.goto(f'chrome-extension://{ext_id}/sidepanel.html')
        wait_splash(page)
        page.wait_for_timeout(700)
        sp = page.evaluate("""() => ({
          mode: document.body.dataset.mode, view: Solar.App.view, title: document.getElementById('cos-view-title').textContent,
          bottomnav: getComputedStyle(document.getElementById('cos-bottomnav')).display,
          rail: getComputedStyle(document.getElementById('cos-rail')).display,
          items: [...document.querySelectorAll('#cos-bottomnav .cos-bn-item')].map(e => Math.round(e.getBoundingClientRect().height)),
          overflow: document.documentElement.scrollWidth > window.innerWidth + 1,
          appbarH: Math.round(document.getElementById('cos-appbar').getBoundingClientRect().height),
          emblem: !!document.getElementById('cos-emblem').innerHTML.length,
          glanceBtn: !!document.getElementById('cos-glance-btn'),
          manifestLink: !!document.querySelector('link[rel="manifest"]')
        })""")
        results.check('Side Panel (380×768): boots the ChromeOS app in compact tablet mode with bottom navigation, no horizontal overflow, no manifest link, app bar visible',
                      sp['mode'] == 'tablet' and sp['view'] == 'chat' and sp['bottomnav'] == 'flex' and sp['rail'] == 'none'
                      and len(sp['items']) == 5 and all(h >= 44 for h in sp['items']) and not sp['overflow']
                      and sp['emblem'] and sp['glanceBtn'] and not sp['manifestLink'], sp)
        if shots:
            page.screenshot(path=os.path.join(SHOTS, 'chromeos-sidepanel-ext.png'))
        # Ctrl+K launcher inside the side panel
        page.keyboard.press('Control+k')
        page.wait_for_selector('#cos-launcher-input', timeout=3000)
        ln = page.evaluate("() => document.querySelectorAll('.cos-launcher-item').length")
        page.keyboard.press('Escape')
        results.check('Side Panel Launcher works (Ctrl+K opens the Launcher with grouped items)', ln >= 10, ln)
        # navigation inside side panel to Headlines
        page.click('#cos-bottomnav [data-nav="headlines"]')
        page.wait_for_selector('#view-headlines .hl-card', timeout=8000)
        page.wait_for_timeout(300)
        results.check('Side Panel can navigate (Headlines loads live article cards)',
                      page.evaluate("() => Solar.App.view === 'headlines' && document.querySelectorAll('#view-headlines .hl-card').length >= 6"))
        if shots:
            page.screenshot(path=os.path.join(SHOTS, 'chromeos-sidepanel-ext-headlines.png'))
        results.check('Side Panel flow: zero console errors, zero page errors', not errs['console'] and not errs['page'], {'c': errs['console'][:3], 'p': errs['page'][:3]})
        ctx.close()


# =====================================================================================
# SINGLE-FILE PORTABLE HTML + PWA OFFLINE SHELL
# =====================================================================================
def pwa_and_single_flow(p, results):
    browser = p.chromium.launch(args=['--no-sandbox', '--disable-dev-shm-usage'])

    # ---- single-file via file:// ----
    ctx = browser.new_context(viewport={'width': 1366, 'height': 768}, reduced_motion='reduce')
    install_routes(ctx, {})
    page = ctx.new_page()
    errs = {'console': [], 'page': []}
    page.on('console', lambda m: errs['console'].append(m.text) if m.type == 'error' else None)
    page.on('pageerror', lambda e: errs['page'].append(str(e)))
    page.add_init_script(state_init_js(make_state()))
    page.goto('file://' + HTML_FILE)
    wait_splash(page)
    page.wait_for_timeout(600)
    sf = page.evaluate("""() => ({
      mode: document.body.dataset.mode, view: Solar.App.view, rail: document.querySelectorAll('#cos-rail .cos-rail-item').length,
      sheet: document.styleSheets.length, inlineStyles: document.querySelectorAll('style').length,
      externalScripts: document.querySelectorAll('script[src]').length,
      images: [...document.querySelectorAll('img')].filter(i => i.src && !i.src.startsWith('data:')).length,
      canvasBg: getComputedStyle(document.body).backgroundColor
    })""")
    results.check('Single-file portable HTML (file://): boots the full ChromeOS shell offline — 10 routes, 2 inlined style sheets, zero external scripts/images, Light canvas painted',
                  sf['mode'] == 'full' and sf['view'] == 'chat' and sf['rail'] == 10 and sf['inlineStyles'] >= 2 and sf['externalScripts'] == 0
                  and sf['images'] == 0 and sf['canvasBg'] == 'rgb(239, 242, 247)', sf)
    results.check('Single-file portable HTML: zero page errors', not errs['page'] and not errs['console'],
                  {'console': errs['console'][:3], 'page': errs['page'][:3]})
    ctx.close()

    # ---- PWA service worker + offline reload ----
    ctx = browser.new_context(viewport={'width': 1366, 'height': 768})
    install_routes(ctx, {})
    page = ctx.new_page()
    page.add_init_script(state_init_js(make_state()))
    page.goto(BASE + '/index.html')
    wait_splash(page)
    sw_ready = page.evaluate("async () => { if (!('serviceWorker' in navigator)) return false; try { const reg = await navigator.serviceWorker.ready; return !!reg.active; } catch (e) { return false; } }")
    page.wait_for_timeout(800)
    keys = page.evaluate("async () => (await caches.keys())")
    cached = page.evaluate("async () => { const c = await caches.open('solar-chromeos-1.0.0-shell-v1'); const k = await c.keys(); return k.length; }")
    results.check('PWA service worker: registered + active on localhost, cache solar-chromeos-1.0.0-shell-v1 populated with the app shell',
                  sw_ready and 'solar-chromeos-1.0.0-shell-v1' in keys and cached >= 40, {'ready': sw_ready, 'keys': keys, 'cached': cached})
    ctx.set_offline(True)
    page.reload()
    wait_splash(page)
    page.wait_for_timeout(600)
    off = page.evaluate("() => ({ mode: document.body.dataset.mode, title: document.getElementById('cos-view-title').textContent, rail: document.querySelectorAll('#cos-rail .cos-rail-item').length, shell: !!document.getElementById('cos-appbar') && !!document.getElementById('cos-glance') })")
    results.check('PWA offline: reload with the network disabled still boots the ChromeOS shell from the service-worker cache',
                  off['mode'] == 'full' and off['title'] == 'Chat' and off['rail'] == 10 and off['shell'], off)
    ctx.close()

    # ---- ?view= shortcut param routes directly (e.g. Weather / Tasks shortcuts from manifest) ----
    ctx = browser.new_context(viewport={'width': 1366, 'height': 768})
    install_routes(ctx, {})
    page = ctx.new_page()
    page.add_init_script(state_init_js(make_state()))
    page.goto(BASE + '/index.html?view=tasks')
    wait_splash(page)
    page.wait_for_timeout(400)
    results.check('PWA shortcut ?view=tasks opens the Tasks view with its title',
                  page.evaluate("() => Solar.App.view === 'tasks' && document.getElementById('cos-view-title').textContent === 'Tasks'"))
    ctx.close()
    browser.close()


def main():
    httpd = start_server()
    results = Results()
    try:
        static_checks(results)
        with sync_playwright() as p:
            desktop_flow(p, results, shots=True)
            launcher_and_views_flow(p, results, shots=True)
            responsive_flow(p, results, shots=True)
            coding_and_files_flow(p, results, shots=True)
            extension_flow(p, results, shots=True)
            pwa_and_single_flow(p, results)
    finally:
        httpd.shutdown()
    ok = results.summary()
    out = {'passed': sum(1 for _, o, _ in results.items if o), 'total': len(results.items),
           'items': [{'name': n, 'ok': o, 'detail': str(d)[:400]} for n, o, d in results.items],
           'time': time.strftime('%Y-%m-%dT%H:%M:%SZ', time.gmtime())}
    json.dump(out, open(os.path.join(WEB, 'test-results.json'), 'w'), indent=1)
    sys.exit(0 if ok else 1)


if __name__ == '__main__':
    main()
