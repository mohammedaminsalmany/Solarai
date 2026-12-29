#!/usr/bin/env python3
"""Solar Web 6.4.0 — capture the v64 screenshots required for visual inspection:
  v64-mobile-welcome.png · v64-mobile-chat-empty.png · v64-mobile-chat-thinking.png
  v64-mobile-chat-answer.png · v64-mobile-ideas.png · v64-mobile-tasks.png · v64-mobile-news.png
  v64-mobile-settings.png · v64-mobile-vs-android.png · v64-desktop-check.png · v64-file-single-check.png
Character-pose screens use deterministic fixtures (local assets); the News + search-answer screens use the
real live network so real thumbnails / favicons are shown."""
import os, sys, json
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import test_app as T
from playwright.sync_api import sync_playwright
from PIL import Image, ImageDraw, ImageFont

WEB = T.WEB
SHOTS = T.SHOTS
ANDROID = '/workspace/build/solar-keynote-16m-v2/screens'
os.makedirs(SHOTS, exist_ok=True)

IMGS_CHECK = """() => {
  const out = [];
  document.querySelectorAll('img').forEach(img => {
    const r = img.getBoundingClientRect(); const s = getComputedStyle(img);
    if (r.width === 0 || r.height === 0 || s.display === 'none' || s.visibility === 'hidden') return;
    if (r.bottom <= 0 || r.top >= innerHeight || r.right <= 0 || r.left >= innerWidth) return;
    out.push({ src: (img.getAttribute('src') || '').slice(0, 50), ok: img.complete && img.naturalWidth > 0, w: img.naturalWidth, cls: img.className });
  });
  return out;
}"""


def mobile_shots(p):
    httpd = T.start_server()
    try:
        browser = p.chromium.launch(args=['--no-sandbox', '--disable-dev-shm-usage'])
        # ---------- deterministic fixture context: welcome, chat empty, thinking, ideas, tasks, settings ----------
        ctx = browser.new_context(viewport={'width': 390, 'height': 844}, screen={'width': 390, 'height': 844}, is_mobile=True, has_touch=True, device_scale_factor=2, color_scheme='light')
        T.install_routes(ctx, {'requests': []})
        page = ctx.new_page()
        errs = []
        page.on('pageerror', lambda e: errs.append(str(e)))
        page.goto(T.BASE + '/index.html', wait_until='load')
        page.wait_for_timeout(650)
        page.screenshot(path=os.path.join(SHOTS, 'v64-mobile-welcome.png'))
        for _ in range(4):
            page.click('[data-w="next"]'); page.wait_for_timeout(130)
        page.wait_for_timeout(450)
        print('chat-empty imgs:', json.dumps(page.evaluate(IMGS_CHECK)))
        page.screenshot(path=os.path.join(SHOTS, 'v64-mobile-chat-empty.png'))

        # thinking state: delay the mocked AI reply so the real Thinking… pill + capsule stay on screen
        page.evaluate("() => { window.__origFetchAI = window.fetch; window.fetch = function (u, o) { if (String(u).indexOf('flm.stonech.at') >= 0) return new Promise(function (res) { setTimeout(function () { res(window.__origFetchAI(u, o)); }, 2500); }); return window.__origFetchAI(u, o); }; }")
        page.fill('#composer-input', 'Who is the CEO of Apple?')
        page.press('#composer-input', 'Enter')
        page.wait_for_function("() => { const p=document.querySelector('.msg.ai .typing-pill'); const c=document.getElementById('mob-capsule-text'); return p && p.innerText.indexOf('Thinking') >= 0 && c && c.innerText.trim() === 'Thinking…' && document.getElementById('mob-capsule').classList.contains('active'); }", timeout=8000)
        page.wait_for_timeout(150)
        print('thinking state:', page.evaluate("() => ({pill: (document.querySelector('.msg.ai .typing-pill')||{}).innerText, capsule: (document.getElementById('mob-capsule-text')||{}).innerText})"))
        page.screenshot(path=os.path.join(SHOTS, 'v64-mobile-chat-thinking.png'))
        page.wait_for_function("() => { const a=document.querySelector('.msg.ai .ai-card'); return a && a.innerText.includes('Tim Cook') && !document.querySelector('.msg.ai[data-pending]'); }", timeout=15000)
        page.wait_for_timeout(300)

        # ideas
        page.click('.tab-btn[data-nav="ideas"]')
        page.wait_for_selector('.idea-card2')
        page.wait_for_timeout(350)
        print('ideas imgs:', json.dumps(page.evaluate(IMGS_CHECK)))
        page.screenshot(path=os.path.join(SHOTS, 'v64-mobile-ideas.png'))

        # tasks (same sample set as the Android 3.4.7 showcase: Buy milk / Call the bank / Walk the dog)
        page.click('.tab-btn[data-nav="tasks"]')
        page.wait_for_selector('.tasks-head')
        page.click('[data-mact="prio"]')  # Normal -> High
        page.click('[data-mact="due"]')   # No due date -> Due Today
        page.fill('#task-title', 'Buy milk'); page.click('#t-add-btn'); page.wait_for_timeout(200)
        page.fill('#task-title', 'Call the bank'); page.click('#t-add-btn'); page.wait_for_timeout(200)
        page.click('[data-mact="due"]'); page.click('[data-mact="due"]')  # -> Due Tomorrow
        page.fill('#task-title', 'Walk the dog'); page.click('#t-add-btn'); page.wait_for_timeout(200)
        cards = page.locator('.t-card')
        for i in range(cards.count()):
            if 'Walk the dog' in cards.nth(i).inner_text():
                cards.nth(i).locator('.t-check-wrap').click()
                break
        page.wait_for_timeout(300)
        page.screenshot(path=os.path.join(SHOTS, 'v64-mobile-tasks.png'))

        # settings (Android index: Daily usage limit + grouped cards)
        page.click('.tab-btn[data-nav="chat"]'); page.wait_for_timeout(250)
        page.click('#mob-history'); page.wait_for_timeout(450)
        page.click('.hm-settings'); page.wait_for_timeout(500)
        page.screenshot(path=os.path.join(SHOTS, 'v64-mobile-settings.png'))
        print('mobile fixture page errors:', errs[:3])
        ctx.close()

        # ---------- LIVE context: search answer with real Sources/favicons + live News tab with real thumbnails ----------
        ctx2 = browser.new_context(viewport={'width': 390, 'height': 844}, screen={'width': 390, 'height': 844}, is_mobile=True, has_touch=True, device_scale_factor=2, color_scheme='light')
        page2 = ctx2.new_page()
        errs2 = []
        page2.on('pageerror', lambda e: errs2.append(str(e)))
        page2.goto(T.BASE + '/index.html', wait_until='load')
        page2.wait_for_timeout(600)
        for _ in range(4):
            if page2.locator('#welcome-screen').count() == 0:
                break
            page2.click('[data-w="next"]'); page2.wait_for_timeout(140)
        page2.wait_for_timeout(250)
        page2.fill('#composer-input', 'What happened in tech news today?')
        page2.press('#composer-input', 'Enter')
        page2.wait_for_selector('.msg.ai .sources-pill', timeout=40000)
        page2.wait_for_function("() => { const c=document.querySelectorAll('.msg.ai .ai-card'); const a=c[c.length-1]; return a && a.innerText.length > 120 && !document.querySelector('.msg.ai[data-pending]'); }", timeout=60000)
        page2.wait_for_timeout(800)
        page2.evaluate("() => { const sc=document.getElementById('chat-scroll'); const m=document.querySelector('.msg.ai'); if (sc && m) sc.scrollTop = m.offsetTop - 112; else if (m) m.scrollIntoView({block:'start'}); }")
        page2.wait_for_timeout(400)
        print('live answer:', page2.evaluate("() => { const c=Solar.Store.activeChat(); const m=c.messages[c.messages.length-1]; return {len: (m.content||'').length, thinkMs: m.thinkMs, reasoning: (m.reasoning||'').length, phases: m.searchPhases, sources: (m.sources||[]).length}; }"))
        print('answer imgs:', json.dumps(page2.evaluate(IMGS_CHECK))[:500])
        page2.screenshot(path=os.path.join(SHOTS, 'v64-mobile-chat-answer.png'))
        page2.click('.tab-btn[data-nav="news"]')
        page2.wait_for_selector('.news-card2', timeout=30000)
        page2.wait_for_timeout(1800)
        print('news imgs (visible):', json.dumps(page2.evaluate(IMGS_CHECK))[:600])
        page2.screenshot(path=os.path.join(SHOTS, 'v64-mobile-news.png'))
        print('mobile live page errors:', errs2[:3])
        ctx2.close()
        browser.close()
    finally:
        httpd.shutdown()


def desktop_check(p):
    httpd = T.start_server()
    try:
        browser = p.chromium.launch(args=['--no-sandbox', '--disable-dev-shm-usage'])
        ctx = browser.new_context(viewport={'width': 1280, 'height': 800}, color_scheme='light')
        page = ctx.new_page()
        page.goto(T.BASE + '/index.html', wait_until='load')
        page.wait_for_timeout(600)
        page.click('[data-w="close"]'); page.wait_for_timeout(300)
        page.evaluate("""() => {
            const s = Solar.Store;
            const c = s.newChat();
            c.title = 'Today’s technology briefing';
            c.messages.push({ id: 'm1', role: 'user', content: 'What are the five biggest technology stories today?', at: new Date().toISOString() });
            c.messages.push({ id: 'm2', role: 'assistant', at: new Date().toISOString(), thinkMs: 4200, reasoning: 'I compared the live headlines, clustered the five most consequential stories, checked the facts against the attached pages, and ordered them by impact before writing.',
              sources: [
                { title: 'Reuters — Technology', url: 'https://www.reuters.com/technology/', publisher: 'Reuters', domain: 'reuters.com' },
                { title: 'The Verge — AI', url: 'https://www.theverge.com/ai-artificial-intelligence', publisher: 'The Verge', domain: 'theverge.com' },
                { title: 'BBC News — Technology', url: 'https://www.bbc.com/news/technology', publisher: 'BBC News', domain: 'bbc.com' }
            ], content: 'Here are today’s five biggest technology stories:\\n\\n1. **On-device AI goes mainstream** — New flagship phones ship with dedicated neural accelerators for private, instant answers.\\n\\n2. **Chipmakers expand at home** — New foundry subsidies aim to bring advanced manufacturing closer to customers.\\n\\n3. **Regulators weigh AI rules** — Lawmakers debate how to balance innovation with oversight and safety.\\n\\n4. **Edge models shrink again** — Small open models now run comfortably offline on everyday laptops and phones.\\n\\n5. **Clean energy for data centers** — Cloud providers sign long-term deals to power AI infrastructure with renewables.\\n\\nLet me know if you want a deeper look at any of these.' });
            s.state.activeChatId = c.id;
            s.save();
            Solar.App.setView('chat');
            Solar.Views.chat.render();
        }""")
        page.wait_for_timeout(1200)
        page.screenshot(path=os.path.join(SHOTS, 'v64-desktop-check.png'))
        ol = page.evaluate("() => { const o=document.querySelector('#chat-col .ai-card ol'); return {ols: document.querySelectorAll('#chat-col .ai-card ol').length, lis: o ? o.children.length : 0, thought: (document.querySelector('.thought-pill')||{}).innerText||'', imgs: document.querySelectorAll('#chat-col img').length}; }")
        print('desktop ordered list + thought:', ol)
        ctx.close()
        browser.close()
    finally:
        httpd.shutdown()


def file_single_check(p):
    path = '/workspace/downloads/Solar-Web-6.4.0.html'
    browser = p.chromium.launch(args=['--no-sandbox', '--disable-dev-shm-usage'])
    ctx = browser.new_context(viewport={'width': 390, 'height': 844}, screen={'width': 390, 'height': 844}, is_mobile=True, has_touch=True, device_scale_factor=2, color_scheme='light')
    ctx.route('**/*', lambda route: route.continue_() if route.request.url.startswith('file://') else route.abort())
    page = ctx.new_page()
    errs = []
    page.on('pageerror', lambda e: errs.append(str(e)))
    page.goto('file://' + path, wait_until='load')
    page.wait_for_timeout(700)
    for _ in range(4):
        if page.locator('#welcome-screen').count() == 0:
            break
        page.click('[data-w="next"]'); page.wait_for_timeout(140)
    page.wait_for_timeout(400)
    print('file-single chat-empty imgs:', json.dumps(page.evaluate(IMGS_CHECK)))
    page.screenshot(path=os.path.join(SHOTS, 'v64-file-single-check.png'))
    print('file-single page errors:', errs[:3])
    ctx.close()
    browser.close()


def compare_sheet():
    pairs = [
        ('Welcome', '01_welcome.png', 'v64-mobile-welcome.png'),
        ('Chat home', '02_chat_home.png', 'v64-mobile-chat-empty.png'),
        ('News', '04_news.png', 'v64-mobile-news.png'),
        ('Ideas', '05a_ideas.png', 'v64-mobile-ideas.png'),
        ('Tasks', '05b_tasks.png', 'v64-mobile-tasks.png'),
        ('Settings', '08_settings.png', 'v64-mobile-settings.png'),
    ]
    W, H = 280, 606
    gap, margin, top = 22, 30, 96
    label_h = 26
    sheet_w = margin * 2 + len(pairs) * W + (len(pairs) - 1) * gap
    sheet_h = top + label_h + H + 26 + label_h + H + 54
    im = Image.new('RGB', (sheet_w, sheet_h), (244, 244, 242))
    d = ImageDraw.Draw(im)
    font_path = '/workspace/zendex-v2/app/src/main/res/font/inter.ttf'
    def f(sz, bold=False):
        try: return ImageFont.truetype(font_path, sz)
        except Exception: return ImageFont.load_default()
    ink = (15, 17, 21); muted = (95, 95, 110); coral = (255, 109, 77)
    d.text((margin, 24), 'Solar for Android 3.4.7', fill=coral, font=f(28))
    d.text((margin + 330, 24), 'vs', fill=muted, font=f(22))
    d.text((margin + 372, 24), 'Solar Web 6.4.0 mobile (390 × 844 @2x)', fill=ink, font=f(28))
    d.text((margin, 62), 'Top row: real Solar 3.4.7 screens (tokens, copy and icons from the 3.4.7 Compose source)   ·   Bottom row: new Solar Web 6.4.0 mobile captures', fill=muted, font=f(15))
    for i, (name, andr, web) in enumerate(pairs):
        x = margin + i * (W + gap)
        y0 = top
        d.text((x + 2, y0), 'ANDROID 3.4.7 · ' + name, fill=muted, font=f(13))
        a = Image.open(os.path.join(ANDROID, andr)).convert('RGB').resize((W, H), Image.Resampling.LANCZOS)
        im.paste(a, (x, y0 + label_h))
        d.rectangle([x, y0 + label_h, x + W - 1, y0 + label_h + H - 1], outline=(222, 222, 226))
        y1 = y0 + label_h + H + 26
        d.text((x + 2, y1), 'SOLAR WEB 6.4.0 · ' + name, fill=(200, 70, 44), font=f(13))
        w = Image.open(os.path.join(SHOTS, web)).convert('RGB').resize((W, H), Image.Resampling.LANCZOS)
        im.paste(w, (x, y1 + label_h))
        d.rectangle([x, y1 + label_h, x + W - 1, y1 + label_h + H - 1], outline=(222, 222, 226))
    d.text((margin, sheet_h - 34), 'Solar Web 6.4.0 · mobile < 900 px matches Solar for Android 3.4.7 · desktop ≥ 900 px stays Solar for Windows 6.1.0', fill=muted, font=f(14))
    out = os.path.join(SHOTS, 'v64-mobile-vs-android.png')
    im.save(out)
    print('comparison sheet:', out, im.size)


def main():
    with sync_playwright() as p:
        mobile_shots(p)
        desktop_check(p)
        file_single_check(p)
    compare_sheet()


if __name__ == '__main__':
    main()
