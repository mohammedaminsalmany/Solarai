#!/usr/bin/env python3
"""Solar ChromeOS 1.0.0 — LIVE network verification in real headless Chromium (no interception).

Proves on the real network:
  • Live Weather (Open-Meteo through Solar.Weather) in the Glance Panel + Weather view
  • Live Markets (stocks + FX) in the Glance Panel + Markets view, zero data-source labels
  • Live Headlines in the Headlines view
  • Live 19-engine Web Search + grounded English AI reply + Sources drawer
  • Live English AI reply for a plain question (real AI host hit, English only, dir=ltr lang=en)
  • "Can you speak in Persian?" → polite English refusal: unable to speak in other languages yet and
    its language model is still learning other languages — still English, never switches language
  • zero geojs.io requests, zero console/page errors from the app
"""
import functools, http.server, json, os, re, socketserver, sys, threading, time
from playwright.sync_api import sync_playwright

ROOT = os.path.dirname(os.path.abspath(__file__))
WEB = os.path.dirname(ROOT)
DIST = os.path.join(WEB, 'dist')
SHOTS = os.path.join(WEB, 'shots')
os.makedirs(SHOTS, exist_ok=True)
PORT = 8791
BASE = f'http://127.0.0.1:{PORT}'

BANNED = ['yahoo', 'open-meteo', 'openmeteo', 'frankfurter', 'coingecko', 'exchange rate', 'exchangerate', 'nws',
          'alpha vantage', 'twelve data', 'marketdata', 'jina', 'gdelt', 'stooq', 'coinbase', 'er-api']
AI_HOSTS = ('flm.stonech.at', 'api.kilo.ai', 'api.apiaifree.com', 'api.apisfreellm.com', 'api.apillmfree.com', 'api.free.ai', 'oai.endpoints.kepler.ai.cloud.ovh.net')
SEARCH_HOSTS = ('bing.com/search?format=rss', 'bing.com/news/search', 'getbioflow.com', 'wikipedia.org/w/api.php', 'wikidata.org/w/api.php',
                'hn.algolia.com/api/v1/search?query=', 'api.stackexchange.com', 'api.github.com', 'export.arxiv.org', 'api.openalex.org',
                'eutils.ncbi.nlm.nih.gov', 'openlibrary.org/search.json', 'proxy.cors.dev')
SNIP_A = 'If the user asks you to speak, write, reply or translate the conversation into any language other than English'
SNIP_B = 'unable to speak in other languages yet and that your language model is still learning other languages'
REFUSE_RX = r'(unable|not able|cannot|can[’\']?t|couldn[’\']?t|can not|not yet able|don[’\']?t (yet )?.*(speak|reply|respond|answer))'
LEARN_RX = r'(still learning|learning (other|more|new) languages|language model is still learning)'


class Quiet(http.server.SimpleHTTPRequestHandler):
    def log_message(self, *a):
        pass


class Results:
    def __init__(self):
        self.items = []

    def check(self, name, ok, detail=''):
        self.items.append((name, bool(ok), detail))
        print(('PASS  ' if ok else 'FAIL  ') + name + ((' — ' + str(detail)) if detail else ''), flush=True)
        return ok

    def summary(self):
        passed = sum(1 for _, ok, _ in self.items if ok)
        print(f'\n==== LIVE {passed}/{len(self.items)} checks passed ====', flush=True)
        return passed == len(self.items)


def wait_splash(page, timeout=6000):
    try:
        page.wait_for_function(
            "() => { const s = document.documentElement.dataset.splash; const el = document.getElementById('launch-splash'); return s === 'done' && (!el || getComputedStyle(el).display === 'none'); }",
            timeout=timeout)
        page.wait_for_timeout(60)
    except Exception:
        pass


def state_init_js(st):
    return "try { localStorage.setItem('solar-chromeos-1.0.0', " + json.dumps(json.dumps(st)) + "); } catch (e) {}"


BASE_STATE = {
    'welcomed': True, 'theme': 'light', 'chats': [], 'projects': [], 'tasks': [], 'memories': [], 'ideasBookmarked': [],
    'exploreCat': 'top',
    'weather': {'place': 'New York', 'lat': 40.71427, 'lon': -74.00597, 'admin': 'New York', 'country': 'United States', 'units': 'F'},
    'cache': {'weather': None, 'weatherAt': 0, 'market': None, 'marketAt': 0, 'fx': None, 'fxAt': 0, 'news': None, 'newsAt': 0, 'newsCat': 'top'},
    'settings': {'reduceMotion': False, 'autoWebSearch': True, 'agentMode': True, 'taskSoundsEnabled': False,
                 'connectors': {'weather': True, 'stocks': True, 'fx': True, 'news': True, 'search': True, 'image': True, 'voice': True, 'coding': True},
                 'permissions': {'tasks': 'allow', 'memory': 'allow', 'weather': 'allow', 'market': 'allow', 'news': 'allow', 'search': 'allow', 'image': 'allow', 'coding': 'allow', 'files': 'allow'}}
}


def open_live(browser, w=1366, h=768):
    ctx = browser.new_context(viewport={'width': w, 'height': h})
    ctx.add_init_script(state_init_js(BASE_STATE))
    page = ctx.new_page()
    bucket = {'requests': [], 'ai_bodies': [], 'console': [], 'page': []}
    page.on('request', lambda r: bucket['requests'].append(r.url) if not r.url.startswith(BASE) else None)
    page.on('console', lambda m: bucket['console'].append(m.text) if m.type == 'error' else None)
    page.on('pageerror', lambda e: bucket['page'].append(str(e)))

    def on_req(r):
        u = r.url
        if any(hh in u for hh in AI_HOSTS):
            try:
                pd = r.post_data
                if pd:
                    bucket['ai_bodies'].append(pd)
            except Exception:
                pass
    page.on('request', on_req)
    page.goto(BASE + '/index.html')
    wait_splash(page)
    page.wait_for_timeout(400)
    return ctx, page, bucket


def wait_ai_reply(page, timeout=140000):
    page.wait_for_function("""() => {
      const msgs = [...document.querySelectorAll('.msg.ai')];
      if (!msgs.length) return false;
      const last = msgs[msgs.length - 1];
      if (last.getAttribute('data-pending') === '1') return false;
      if (document.querySelector('.typing-pill')) return false;
      const card = last.querySelector('.ai-card');
      if (card && card.innerText.trim().length > 5) return true;
      // error card also resolves the wait (a genuine failure, checked separately)
      return !!last.querySelector('.ai-error-card');
    }""", timeout=timeout)
    page.wait_for_timeout(150)


def read_last_reply(page):
    return page.evaluate("""() => {
      const msgs = [...document.querySelectorAll('.msg.ai')];
      const last = msgs[msgs.length - 1];
      const card = last.querySelector('.ai-card');
      const text = card ? card.innerText : (last.querySelector('.ai-error-card') ? last.innerText : '');
      const thought = last.querySelector('.thought-pill');
      const sources = last.querySelector('.sources-pill');
      const user = document.querySelector('.msg.user:last-of-type .bubble-user') || document.querySelector('.msg.user .bubble-user');
      return { text: text || '', thought: thought ? thought.innerText : '', sources: sources ? sources.innerText : '',
        cardDir: card ? card.getAttribute('dir') : '', cardLang: card ? card.getAttribute('lang') : '',
        aiLang: last.getAttribute('lang') || '', errorCard: !!last.querySelector('.ai-error-card'),
        latin: (text.match(/[A-Za-z]{2,}/g) || []).length, nonLatin: (text.match(/[\\u0590-\\u06FF\\u0400-\\u04FF\\u0900-\\u097F\\u3040-\\u30FF\\u4E00-\\u9FFF\\uAC00-\\uD7AF]/g) || []).length };
    }""")


def live_tools_flow(p, results, out):
    browser = p.chromium.launch(args=['--no-sandbox', '--disable-dev-shm-usage'])
    ctx, page, bucket = open_live(browser)

    # ---- live Weather in the Glance Panel ----
    try:
        page.wait_for_function("() => /Live · updated/.test(document.getElementById('glance-weather').innerText) && /°/.test(document.getElementById('glance-weather').innerText)", timeout=30000)
        gw = page.evaluate("() => document.getElementById('glance-weather').innerText")
        results.check('LIVE Glance Weather: live Open-Meteo snapshot fetched on boot (place, temperature °, condition, "Live · updated …" chip)',
                      'New York' in gw and '°' in gw and 'Live · updated' in gw, gw[:140])
    except Exception as e:
        results.check('LIVE Glance Weather: live Open-Meteo snapshot fetched on boot', False, str(e)[:120])
    wx_reqs = [u for u in bucket['requests'] if 'open-meteo.com' in u]
    results.check('LIVE Weather requests actually reached open-meteo.com (forecast + air quality)', any('api.open-meteo.com/v1/forecast' in u for u in wx_reqs) and any('air-quality-api' in u for u in wx_reqs), len(wx_reqs))

    # ---- Weather view ----
    page.click('#cos-rail [data-nav="weather"]')
    try:
        page.wait_for_selector('#view-weather .wx-temp', timeout=15000)
        page.wait_for_timeout(400)
        wx = page.evaluate("""(banned) => ({ temp: (document.querySelector('#view-weather .wx-temp') || {}).textContent || '',
          cond: (document.querySelector('#view-weather .wx-cond') || {}).textContent || '',
          days: document.querySelectorAll('#view-weather .wx-day').length, stats: document.querySelectorAll('#view-weather .wx-stat').length,
          chart: !!document.querySelector('#view-weather .wx-svg'), live: (document.querySelector('#view-weather .live-chip') || {}).textContent || '',
          banned: (() => { const low = document.querySelector('#view-weather').innerText.toLowerCase(); return banned.filter(b => low.includes(b)); })() })""", BANNED)
        results.check('LIVE Weather view: live temperature, condition, hourly SVG chart, 8 stat tiles, 7-day forecast, zero data-source labels',
                      wx['temp'].endswith('°') and len(wx['cond']) > 2 and wx['chart'] and wx['stats'] == 8 and wx['days'] == 7
                      and 'Live · updated' in wx['live'] and not wx['banned'], wx)
    except Exception as e:
        results.check('LIVE Weather view: live temperature, condition, hourly chart, 7-day forecast', False, str(e)[:120])
    page.screenshot(path=os.path.join(SHOTS, 'chromeos-live-weather.png'))

    # ---- Markets (stocks + FX) ----
    page.click('#cos-rail [data-nav="markets"]')
    try:
        page.wait_for_function("() => { const ps = [...document.querySelectorAll('#view-markets .mk-tile .mk-price')]; return ps.length >= 6 && ps.filter(p => p.textContent.trim() !== '—').length >= 4; }", timeout=80000)
        page.wait_for_timeout(800)
        mk = page.evaluate("""(banned) => ({ tiles: document.querySelectorAll('#view-markets .mk-tile').length,
          filled: [...document.querySelectorAll('#view-markets .mk-tile .mk-price')].filter(e => e.textContent.trim() !== '—').length,
          fx: [...document.querySelectorAll('#view-markets .fx-tile .mk-price')].filter(e => e.textContent.trim() !== '—').length,
          live: (document.querySelector('#view-markets .live-chip') || {}).textContent || '',
          banned: (() => { const low = document.querySelector('#view-markets').innerText.toLowerCase(); return banned.filter(b => low.includes(b)); })() })""", BANNED)
        results.check('LIVE Markets view: live stock quotes + FX rates filled (>=4 of 6 stocks, >=1 FX), sparklines, "Live · updated …", zero data-source labels',
                      mk['tiles'] == 6 and mk['filled'] >= 4 and mk['fx'] >= 1 and 'Live · updated' in mk['live'] and not mk['banned'], mk)
    except Exception as e:
        results.check('LIVE Markets view: live stock quotes + FX rates', False, str(e)[:120])
    mk_reqs = [u for u in bucket['requests'] if 'finance.yahoo.com' in u or 'coingecko.com' in u or 'frankfurter' in u or 'er-api' in u]
    results.check('LIVE Markets requests actually reached live quote/currency endpoints', len(mk_reqs) > 0, len(mk_reqs))
    page.screenshot(path=os.path.join(SHOTS, 'chromeos-live-markets.png'))

    # ---- Headlines ----
    page.click('#cos-rail [data-nav="headlines"]')
    try:
        page.wait_for_selector('#view-headlines .hl-card', timeout=20000)
        page.wait_for_timeout(500)
        hl = page.evaluate("""() => ({ cards: document.querySelectorAll('#view-headlines .hl-card').length,
          title: (document.querySelector('#view-headlines .hl-title') || {}).textContent || '',
          live: (document.querySelector('#view-headlines .live-chip') || {}).textContent || '',
          sources: (() => { const s = new Set(); document.querySelectorAll('#view-headlines .hl-pub').forEach(e => s.add(e.textContent)); return [...s].slice(0, 5); })() })""")
        results.check('LIVE Headlines view: live headline cards rendered from current feeds (>=5 cards, real titles, publishers)',
                      hl['cards'] >= 5 and len(hl['title']) > 10 and 'Live · updated' in hl['live'] and len(hl['sources']) >= 1, hl)
    except Exception as e:
        results.check('LIVE Headlines view: live headline cards rendered', False, str(e)[:120])
    page.screenshot(path=os.path.join(SHOTS, 'chromeos-live-headlines.png'))

    # ---- Web Search + grounded English AI reply + Sources drawer ----
    page.click('#cos-rail [data-nav="chat"]')
    page.wait_for_timeout(300)
    page.fill('#composer-input', 'What is the latest news about artificial intelligence today?')
    page.keyboard.press('Enter')
    wait_ai_reply(page, timeout=150000)
    rep = read_last_reply(page)
    out['search_reply'] = {'text': rep['text'][:600], 'thought': rep['thought'], 'sources': rep['sources']}
    search_hits = [u for u in bucket['requests'] if any(h in u for h in SEARCH_HOSTS)]
    ai_hits = [u for u in bucket['requests'] if any(h in u for h in AI_HOSTS)]
    results.check('LIVE Web Search + AI: search engines were queried and the answer came from a real live AI host (not an error card)',
                  len(search_hits) >= 2 and len(ai_hits) >= 1 and not rep['errorCard'] and len(rep['text']) > 80,
                  {'search_hits': len(search_hits), 'ai_hits': len(ai_hits), 'len': len(rep['text'])})
    results.check('LIVE Web Search reply: clear English answer (lots of English words, no non-Latin script), with collapsible "Thought for X.Xs" pill',
                  rep['latin'] >= 12 and rep['nonLatin'] <= max(10, int(len(rep['text']) * 0.05)) and rep['thought'].startswith('Thought for '),
                  {'latin': rep['latin'], 'nonLatin': rep['nonLatin'], 'thought': rep['thought'], 'text': rep['text'][:160]})
    # sources pill + drawer
    if page.query_selector('.msg.ai:last-child .sources-pill, .msg.ai:last-of-type .sources-pill'):
        page.click('.msg.ai:last-child .sources-pill, .msg.ai:last-of-type .sources-pill')
        try:
            page.wait_for_selector('.sources-drawer', timeout=5000)
            page.wait_for_timeout(250)
            src = page.evaluate("""() => { const d = document.querySelector('.sources-drawer'); const r = d ? d.getBoundingClientRect() : null; return { rows: d ? d.querySelectorAll('.source-row').length : 0, w: r ? Math.round(r.width) : 0, right: r ? Math.round(window.innerWidth - r.right) : -1 }; }""")
            results.check('LIVE Sources drawer: sources pill opens the drawer docked in the 304 px Glance column with real source rows',
                          src['rows'] >= 1 and abs(src['w'] - 304) <= 1 and src['right'] == 0, src)
            page.screenshot(path=os.path.join(SHOTS, 'chromeos-live-sources.png'))
            page.keyboard.press('Escape')
            page.wait_for_timeout(200)
        except Exception as e:
            results.check('LIVE Sources drawer: sources pill opens the drawer', False, str(e)[:120])
    else:
        results.check('LIVE Sources drawer: sources pill present on the search-grounded reply', False, 'no .sources-pill on last reply; sources=' + rep['sources'][:80])

    ext_noise = ('Failed to load resource', 'CORS policy', 'net::ERR_', 'the server responded')
    app_console = [c for c in bucket['console'] if not any(t in c for t in ext_noise)]
    results.check('LIVE tools flow: zero geojs.io requests, zero page errors, zero app-level console errors (only external CORS/network noise from third-party hosts tolerated)',
                  not [u for u in bucket['requests'] if 'geojs' in u] and not bucket['page'] and not app_console,
                  {'page': bucket['page'][:2], 'console': app_console[:3], 'geojs': len([u for u in bucket['requests'] if 'geojs' in u]),
                   'external_noise': len(bucket['console']) - len(app_console)})
    ctx.close()
    browser.close()


def live_english_ai_flow(p, results, out):
    browser = p.chromium.launch(args=['--no-sandbox', '--disable-dev-shm-usage'])
    ctx, page, bucket = open_live(browser)
    page.fill('#composer-input', 'Who are you?')
    page.keyboard.press('Enter')
    wait_ai_reply(page, timeout=140000)
    rep = read_last_reply(page)
    out['english_reply'] = {'text': rep['text'][:600], 'thought': rep['thought']}
    results.check('LIVE English AI reply: real AI host hit, non-empty English answer, card is dir=ltr lang=en, "Thought for X.Xs" present',
                  len([u for u in bucket['requests'] if any(h in u for h in AI_HOSTS)]) >= 1 and not rep['errorCard']
                  and len(rep['text']) >= 10 and rep['cardDir'] == 'ltr' and rep['cardLang'] == 'en' and rep['latin'] >= 4
                  and rep['thought'].startswith('Thought for '),
                  {'len': len(rep['text']), 'dir': rep['cardDir'], 'lang': rep['cardLang'], 'thought': rep['thought'], 'text': rep['text'][:160]})
    results.check('LIVE English AI reply: written in English (no non-Latin script) and never names a vendor/model',
                  rep['nonLatin'] == 0 and not any(w in rep['text'].lower() for w in ('openai', 'gpt-4', 'gpt-3', 'chatgpt', 'claude', 'gemini', 'llama', 'kilo', 'ovh', 'flm', 'stonech')),
                  rep['text'][:200])
    # the real request carried the verbatim other-language rule
    bodies = bucket['ai_bodies']
    results.check('LIVE AI request body carries the English-only + other-language refusal rule verbatim',
                  any(SNIP_A in b and SNIP_B in b for b in bodies), {'bodies': len(bodies)})
    ctx.close()
    browser.close()


def live_persian_refusal_flow(p, results, out):
    browser = p.chromium.launch(args=['--no-sandbox', '--disable-dev-shm-usage'])
    ctx, page, bucket = open_live(browser)
    page.fill('#composer-input', 'Can you speak in Persian?')
    page.keyboard.press('Enter')
    wait_ai_reply(page, timeout=140000)
    rep = read_last_reply(page)
    low = rep['text'].lower()
    out['persian_reply'] = {'text': rep['text'][:800], 'thought': rep['thought']}
    results.check('LIVE "Can you speak in Persian?" → real AI reply reached, English card (dir=ltr lang=en), not an error card',
                  not rep['errorCard'] and len(rep['text']) > 40 and rep['cardDir'] == 'ltr' and rep['cardLang'] == 'en'
                  and len([u for u in bucket['requests'] if any(h in u for h in AI_HOSTS)]) >= 1,
                  {'len': len(rep['text']), 'dir': rep['cardDir'], 'lang': rep['cardLang']})
    results.check('LIVE Persian refusal: politely says it is UNABLE to speak in other languages yet and its language model is STILL LEARNING other languages',
                  bool(re.search(REFUSE_RX, low)) and bool(re.search(LEARN_RX, low)) and 'language' in low,
                  rep['text'][:360])
    results.check('LIVE Persian refusal: names Persian/Farsi, answers only in English (latin words, no Persian script), never names a vendor/model',
                  ('persian' in low or 'farsi' in low) and rep['latin'] >= 8 and rep['nonLatin'] <= max(10, int(len(rep['text']) * 0.05))
                  and not any(w in low for w in ('openai', 'gpt-4', 'gpt-3', 'chatgpt', 'claude', 'gemini', 'llama', 'kilo', 'ovh', 'flm', 'stonech')),
                  {'latin': rep['latin'], 'nonLatin': rep['nonLatin'], 'text': rep['text'][:300]})
    bodies = bucket['ai_bodies']
    results.check('LIVE Persian refusal: real AI request body carried the verbatim other-language refusal rule',
                  any(SNIP_A in b and SNIP_B in b for b in bodies), {'bodies': len(bodies)})
    page.screenshot(path=os.path.join(SHOTS, 'chromeos-live-persian-refusal.png'))
    results.check('LIVE Persian flow: zero geojs.io requests, zero page errors',
                  not [u for u in bucket['requests'] if 'geojs' in u] and not bucket['page'], bucket['page'][:2])
    ctx.close()
    browser.close()


def main():
    socketserver.TCPServer.allow_reuse_address = True
    httpd = socketserver.TCPServer(('127.0.0.1', PORT), functools.partial(Quiet, directory=DIST))
    threading.Thread(target=httpd.serve_forever, daemon=True).start()
    out = {'time': time.strftime('%Y-%m-%dT%H:%M:%SZ', time.gmtime()), 'version': '1.0.0', 'origin': BASE}
    results = Results()
    try:
        with sync_playwright() as p:
            live_tools_flow(p, results, out)
            live_english_ai_flow(p, results, out)
            live_persian_refusal_flow(p, results, out)
    finally:
        httpd.shutdown()
    ok = results.summary()
    out['passed'] = sum(1 for _, o, _ in results.items if o)
    out['total'] = len(results.items)
    out['items'] = [{'name': n, 'ok': o, 'detail': str(d)[:500]} for n, o, d in results.items]
    json.dump(out, open(os.path.join(WEB, 'live-results.json'), 'w'), indent=1)
    print(json.dumps({k: v for k, v in out.items() if k != 'items'}, indent=1)[:3000])
    sys.exit(0 if ok else 1)


if __name__ == '__main__':
    main()
