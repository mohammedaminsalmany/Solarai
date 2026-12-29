#!/usr/bin/env python3
"""Solar Web 6.4.0 — capture the v63 mobile parity screenshots, the desktop check and the
side-by-side Android 3.4.7 vs Solar Web 6.4.0 comparison sheet."""
import os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import test_app as T
from playwright.sync_api import sync_playwright
from PIL import Image, ImageDraw, ImageFont

WEB = T.WEB
SHOTS = T.SHOTS
ANDROID = '/workspace/build/solar-keynote-16m-v2/screens'
os.makedirs(SHOTS, exist_ok=True)


def mobile_shots(p):
    browser = p.chromium.launch(args=['--no-sandbox', '--disable-dev-shm-usage'])
    ctx = browser.new_context(viewport={'width': 390, 'height': 844}, screen={'width': 390, 'height': 844}, is_mobile=True, has_touch=True, device_scale_factor=2, color_scheme='light')
    state = {'requests': []}
    T.install_routes(ctx, state)
    page = ctx.new_page()
    errs = []
    page.on('pageerror', lambda e: errs.append(str(e)))
    page.goto(T.BASE + '/index.html', wait_until='load')
    page.wait_for_timeout(650)

    # 1 Welcome
    page.screenshot(path=os.path.join(SHOTS, 'v63-mobile-welcome.png'))
    for _ in range(4):
        page.click('[data-w="next"]')
        page.wait_for_timeout(130)
    page.wait_for_timeout(450)

    # 2 Chat empty
    page.screenshot(path=os.path.join(SHOTS, 'v63-mobile-chat-empty.png'))

    # 3 Chat answer with Sources pill
    page.fill('#composer-input', 'Latest Swift release news')
    page.press('#composer-input', 'Enter')
    page.wait_for_selector('.msg.ai .sources-pill', timeout=25000)
    page.wait_for_function("() => { const c=document.querySelectorAll('.msg.ai .ai-card'); const a=c[c.length-1]; return a && a.innerText.includes('Swift 6.4'); }", timeout=25000)
    page.wait_for_timeout(400)
    page.screenshot(path=os.path.join(SHOTS, 'v63-mobile-chat-answer.png'))

    # 4 Ideas
    page.click('.tab-btn[data-nav="ideas"]')
    page.wait_for_selector('.idea-card2')
    page.wait_for_timeout(300)
    page.screenshot(path=os.path.join(SHOTS, 'v63-mobile-ideas.png'))

    # 5 Tasks (same sample set as the Android 3.4.7 showcase: Buy milk / Call the bank / Walk the dog)
    page.click('.tab-btn[data-nav="tasks"]')
    page.wait_for_selector('.tasks-head')
    page.click('[data-mact="prio"]')  # Normal -> High
    page.click('[data-mact="due"]')   # No due date -> Due Today
    page.fill('#task-title', 'Buy milk'); page.click('#t-add-btn'); page.wait_for_timeout(200)
    page.fill('#task-title', 'Call the bank'); page.click('#t-add-btn'); page.wait_for_timeout(200)
    page.click('[data-mact="due"]'); page.click('[data-mact="due"]')  # -> Due Tomorrow
    page.fill('#task-title', 'Walk the dog'); page.click('#t-add-btn'); page.wait_for_timeout(200)
    # mark "Walk the dog" done (the third active card, lowest priority -> last)
    cards = page.locator('.t-card')
    for i in range(cards.count()):
        if 'Walk the dog' in cards.nth(i).inner_text():
            cards.nth(i).locator('.t-check-wrap').click()
            break
    page.wait_for_timeout(300)
    page.screenshot(path=os.path.join(SHOTS, 'v63-mobile-tasks.png'))

    # 6 Settings (Android index: Daily usage limit + grouped cards)
    page.click('.tab-btn[data-nav="chat"]'); page.wait_for_timeout(250)
    page.click('#mob-history'); page.wait_for_timeout(450)
    page.click('.hm-settings'); page.wait_for_timeout(500)
    page.screenshot(path=os.path.join(SHOTS, 'v63-mobile-settings.png'))

    print('mobile page errors:', errs[:3])
    ctx.close(); browser.close()


def desktop_check(p):
    browser = p.chromium.launch(args=['--no-sandbox', '--disable-dev-shm-usage'])
    ctx = browser.new_context(viewport={'width': 1280, 'height': 800}, color_scheme='light')
    T.install_routes(ctx, {'requests': []})
    page = ctx.new_page()
    page.goto(T.BASE + '/index.html', wait_until='load')
    page.wait_for_timeout(600)
    page.click('[data-w="close"]'); page.wait_for_timeout(300)
    page.evaluate("""() => {
        const s = Solar.Store;
        const c = s.newChat();
        c.title = 'Today’s technology briefing';
        c.messages.push({ id: 'm1', role: 'user', content: 'What are the five biggest technology stories today?', at: new Date().toISOString() });
        c.messages.push({ id: 'm2', role: 'assistant', at: new Date().toISOString(), sources: [
            { title: 'Reuters — Technology', url: 'https://www.reuters.com/technology/', publisher: 'Reuters', domain: 'reuters.com' },
            { title: 'The Verge — AI', url: 'https://www.theverge.com/ai-artificial-intelligence', publisher: 'The Verge', domain: 'theverge.com' },
            { title: 'BBC News — Technology', url: 'https://www.bbc.com/news/technology', publisher: 'BBC News', domain: 'bbc.com' }
        ], content: 'Here are today’s five biggest technology stories:\\n\\n1. **On-device AI goes mainstream** — New flagship phones ship with dedicated neural accelerators for private, instant answers.\\n\\n2. **Chipmakers expand at home** — New foundry subsidies aim to bring advanced manufacturing closer to customers.\\n\\n3. **Regulators weigh AI rules** — Lawmakers debate how to balance innovation with oversight and safety.\\n\\n4. **Edge models shrink again** — Small open models now run comfortably offline on everyday laptops and phones.\\n\\n5. **Clean energy for data centers** — Cloud providers sign long-term deals to power AI infrastructure with renewables.\\n\\nLet me know if you want a deeper look at any of these.' });
        s.state.activeChatId = c.id;
        s.save();
        Solar.App.setView('chat');
        Solar.Views.chat.render();
    }""")
    page.wait_for_timeout(500)
    page.screenshot(path=os.path.join(SHOTS, 'v63-desktop-check.png'))
    ol = page.evaluate("() => { const o=document.querySelector('#chat-col .ai-card ol'); return {ols: document.querySelectorAll('#chat-col .ai-card ol').length, lis: o ? o.children.length : 0}; }")
    print('desktop ordered list:', ol)
    ctx.close(); browser.close()


def compare_sheet():
    pairs = [
        ('Welcome', '01_welcome.png', 'v63-mobile-welcome.png'),
        ('Chat home', '02_chat_home.png', 'v63-mobile-chat-empty.png'),
        ('News', '04_news.png', 'v63-mobile-news.png'),
        ('Ideas', '05a_ideas.png', 'v63-mobile-ideas.png'),
        ('Tasks', '05b_tasks.png', 'v63-mobile-tasks.png'),
        ('Settings', '08_settings.png', 'v63-mobile-settings.png'),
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
    out = os.path.join(SHOTS, 'v63-mobile-vs-android.png')
    im.save(out)
    print('comparison sheet:', out, im.size)


def main():
    httpd = T.start_server()
    try:
        with sync_playwright() as p:
            mobile_shots(p)
            desktop_check(p)
    finally:
        httpd.shutdown()
    compare_sheet()


if __name__ == '__main__':
    main()
