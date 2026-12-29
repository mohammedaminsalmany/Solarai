#!/usr/bin/env python3
"""Render the iOS 17/18 visual blueprint preview (6 iPhone screens matching Solar Android 3.4.7):
  1. Chat Home + Acorn pose      2. Chat Live Answer + Persian refusal   3. Voice Listening waveform
  4. News tab                    5. Ideas tab                             6. Settings
Explicitly labelled "DESIGN BLUEPRINT — NOT AN XCODE SIMULATOR CAPTURE". Output:
  shots/solar-ios-blueprint.png
"""
import os
import subprocess

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
os.chdir(ROOT)
CHROME = '/workspace/.cache/ms-playwright/chromium_headless_shell-1260/chrome-headless-shell-linux64/chrome-headless-shell'
LIBPATH = '/workspace/build/_libs/overlay:/workspace/build/_libs/usr/lib/x86_64-linux-gnu'
W, H = 1340, 2010
OUT = os.path.join(ROOT, 'shots', 'solar-ios-blueprint.png')
HTML_PATH = os.path.join(ROOT, 'tmp', 'blueprint.html')

ASSET = 'file://' + os.path.join(ROOT, 'SolarIOS', 'Assets.xcassets')


def asset(imageset, filename):
    return f'{ASSET}/{imageset}.imageset/{filename}'


POSE_ACORN = asset('PoseAcorn', 'pose_acorn.png')
POSE_BACK = asset('PoseBack', 'pose_back.png')
MARK_IDLE = asset('MarkIdle', 'markidle.png')
MARK_LISTENING = asset('MarkListening', 'marklistening.png')
MARK_THINKING = asset('MarkThinking', 'markthinking.png')
APP_ICON = f'{ASSET}/AppIcon.appiconset/icon_60x60@3x.png'

# --- tiny inline SVG icon set (Solar line icons, 24 grid, currentColor stroke) ---
ICONS = {
    'menu': '<line x1="4" y1="8" x2="20" y2="8"/><line x1="4" y1="16" x2="20" y2="16"/>',
    'pen': '<path d="M4 20l4.5-1 10-10a2.1 2.1 0 0 0-3-3l-10 10z"/><line x1="14" y1="7" x2="17" y2="10"/>',
    'plus': '<line x1="12" y1="5" x2="12" y2="19"/><line x1="5" y1="12" x2="19" y2="12"/>',
    'mic': '<rect x="9" y="3" width="6" height="11" rx="3"/><path d="M5 11a7 7 0 0 0 14 0"/><line x1="12" y1="18" x2="12" y2="21"/>',
    'up': '<line x1="12" y1="19" x2="12" y2="5"/><path d="M6 11l6-6 6 6"/>',
    'chat': '<path d="M4 5h16v11H9l-5 4z"/>',
    'news': '<rect x="3" y="5" width="18" height="14" rx="2.5"/><line x1="7" y1="9" x2="13" y2="9"/><line x1="7" y1="13" x2="17" y2="13"/><line x1="15" y1="9" x2="17" y2="9"/>',
    'ideas': '<path d="M9 18h6"/><path d="M10 21h4"/><path d="M12 3a6 6 0 0 0-4 10.5c.7.7 1 1.4 1 2.5h6c0-1.1.3-1.8 1-2.5A6 6 0 0 0 12 3z"/>',
    'tasks': '<circle cx="12" cy="12" r="8.5"/><path d="M8.2 12.4l2.6 2.6 5-5.4"/>',
    'copy': '<rect x="9" y="9" width="11" height="11" rx="2"/><path d="M5 15V6a2 2 0 0 1 2-2h9"/>',
    'volume': '<path d="M4 10v4h4l5 4V6L8 10z"/><path d="M16 9a4 4 0 0 1 0 6"/>',
    'refresh': '<path d="M20 12a8 8 0 1 1-2.4-5.7"/><path d="M20 4v5h-5"/>',
    'chev': '<path d="M9 6l6 6-6 6"/>',
    'globe': '<circle cx="12" cy="12" r="8.5"/><path d="M3.5 12h17"/><path d="M12 3.5c3 3 3 14 0 17c-3-3-3-14 0-17z"/>',
    'close': '<line x1="6" y1="6" x2="18" y2="18"/><line x1="18" y1="6" x2="6" y2="18"/>',
    'check': '<path d="M5 12.5l4.5 4.5L19 7.5"/>',
    'search': '<circle cx="11" cy="11" r="6.5"/><line x1="16" y1="16" x2="20" y2="20"/>',
    'bookmark': '<path d="M7 4h10v16l-5-3.5L7 20z"/>',
    'back': '<path d="M14 6l-6 6 6 6"/>',
    'plug': '<path d="M9 3v5M15 3v5"/><path d="M6 8h12v3a6 6 0 0 1-12 0z"/><line x1="12" y1="17" x2="12" y2="21"/>',
    'hand': '<path d="M8 12V6a1.5 1.5 0 0 1 3 0v5m0-6a1.5 1.5 0 0 1 3 0v6m0-5a1.5 1.5 0 0 1 3 0v6m0-3a1.5 1.5 0 0 1 3 0v5a6 6 0 0 1-6 6h-1a7 7 0 0 1-7-7v-4a1.5 1.5 0 0 1 3 0"/>',
    'bell': '<path d="M6 17h12l-1.5-2.5V10a4.5 4.5 0 0 0-9 0v4.5z"/><path d="M10 20a2 2 0 0 0 4 0"/>',
    'devices': '<rect x="3" y="5" width="13" height="10" rx="2"/><rect x="14" y="10" width="7" height="10" rx="1.5"/>',
    'notes': '<rect x="5" y="3.5" width="14" height="17" rx="2.5"/><line x1="8.5" y1="8.5" x2="15.5" y2="8.5"/><line x1="8.5" y1="12.5" x2="15.5" y2="12.5"/><line x1="8.5" y1="16.5" x2="12.5" y2="16.5"/>',
    'lock': '<rect x="5" y="10" width="14" height="10" rx="2.5"/><path d="M8 10V7.5a4 4 0 0 1 8 0V10"/>',
    'archive': '<rect x="3.5" y="5" width="17" height="4" rx="1.2"/><path d="M5 9v9a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V9"/><line x1="10" y1="13" x2="14" y2="13"/>',
    'database': '<ellipse cx="12" cy="6" rx="7" ry="3"/><path d="M5 6v6c0 1.7 3.1 3 7 3s7-1.3 7-3V6"/><path d="M5 12v6c0 1.7 3.1 3 7 3s7-1.3 7-3v-6"/>',
    'help': '<circle cx="12" cy="12" r="8.5"/><path d="M9.5 9.5a2.5 2.5 0 1 1 3.4 2.3c-.9.4-1.1 1-1.1 1.9"/><circle cx="12" cy="16.6" r="0.7" fill="currentColor" stroke="none"/>',
    'shield': '<path d="M12 3.5l7 2.5v5.5c0 4.2-2.9 7.3-7 9c-4.1-1.7-7-4.8-7-9V6z"/>',
    'info': '<circle cx="12" cy="12" r="8.5"/><line x1="12" y1="11" x2="12" y2="16"/><circle cx="12" cy="8" r="0.8" fill="currentColor" stroke="none"/>',
}


def icon(name, size=22, color='#111111', stroke=1.8):
    return (f'<svg width="{size}" height="{size}" viewBox="0 0 24 24" fill="none" stroke="{color}" '
            f'stroke-width="{stroke}" stroke-linecap="round" stroke-linejoin="round">{ICONS[name]}</svg>')


CSS = '''
* { box-sizing: border-box; margin: 0; padding: 0; }
html, body { background: #111318; font-family: "DejaVu Sans", "Noto Sans", "Liberation Sans", "Segoe UI", Arial, sans-serif; color: #E8E9EE; }
.page { width: 1340px; padding: 34px 40px 30px; background:
   radial-gradient(1200px 500px at 20% -5%, #232838 0%, rgba(17,19,24,0) 60%),
   radial-gradient(900px 500px at 90% 10%, #2a2024 0%, rgba(17,19,24,0) 55%), #111318; }
.topbar { display: flex; align-items: flex-start; justify-content: space-between; margin-bottom: 10px; }
.kicker { font-size: 12px; letter-spacing: 2.4px; font-weight: 700; color: #FF6D4D; text-transform: uppercase; }
h1 { font-size: 34px; letter-spacing: -0.6px; font-weight: 800; color: #FFFFFF; margin-top: 6px; }
.sub { font-size: 13.5px; color: #9CA1AE; margin-top: 8px; max-width: 780px; line-height: 1.5; }
.badge { border: 1.5px solid #FF6D4D; color: #FF9A80; background: rgba(255,109,77,0.10); font-weight: 800; font-size: 12px;
         letter-spacing: 1.1px; padding: 10px 14px; border-radius: 12px; text-align: right; line-height: 1.5; max-width: 330px; }
.grid { display: grid; grid-template-columns: repeat(3, 1fr); column-gap: 34px; row-gap: 18px; margin-top: 14px; }
.cell { display: flex; flex-direction: column; align-items: center; }
.phone { width: 390px; height: 844px; border-radius: 54px; background: #F0F0F0; position: relative; overflow: hidden;
         box-shadow: 0 0 0 9px #23262D, 0 0 0 11px #3A3F49, 0 26px 60px rgba(0,0,0,0.55); transform-origin: top center; }
.scaler { width: 372px; height: 806px; }
.scaler .phone { transform: scale(0.953); }
.caption { margin-top: 8px; font-size: 12.5px; color: #B7BCC8; font-weight: 600; letter-spacing: 0.2px; text-align: center; }
.caption b { color: #FF6D4D; }
.statusbar { position: absolute; top: 0; left: 0; right: 0; height: 54px; display: flex; align-items: flex-end; justify-content: space-between;
             padding: 0 30px 8px; font-size: 15px; font-weight: 700; color: #111; z-index: 30; }
.homebar { position: absolute; bottom: 8px; left: 50%; transform: translateX(-50%); width: 134px; height: 5px; border-radius: 3px; background: #111; opacity: 0.85; z-index: 40; }
.scr { position: absolute; inset: 0; background: #F0F0F0; }
.hdr { position: absolute; top: 50px; left: 0; right: 0; height: 58px; display: flex; align-items: center; justify-content: space-between; padding: 0 14px; z-index: 20; }
.cbtn { width: 44px; height: 44px; border-radius: 50%; background: #E6E6E9; display: flex; align-items: center; justify-content: center; }
.hcenter { display: flex; flex-direction: column; align-items: center; gap: 6px; }
.capsule { display: flex; align-items: center; gap: 5px; background: #E6E6E9; color: #111; font-size: 10.5px; font-weight: 600; padding: 3px 11px; border-radius: 99px; }
.capsule .dot { width: 6px; height: 6px; border-radius: 50%; background: #FF6D4D; }
.mark { width: 31px; height: 31px; object-fit: contain; }
.tabbar { position: absolute; left: 0; right: 0; bottom: 0; height: 76px; display: flex; align-items: flex-start; justify-content: space-around;
          padding: 6px 24px 0; background: linear-gradient(to top, #F0F0F0 62%, rgba(240,240,240,0)); z-index: 25; }
.tab { width: 60px; height: 40px; display: flex; align-items: center; justify-content: center; }
.composer { position: absolute; left: 16px; right: 16px; bottom: 84px; height: 54px; border-radius: 27px; background: #E6E6E9; display: flex; align-items: center; padding: 0 6px; z-index: 26; }
.composer .ph { flex: 1; font-size: 15px; color: #7C7F88; padding-left: 2px; }
.sendbtn { width: 38px; height: 38px; border-radius: 50%; background: #FF6D4D; display: flex; align-items: center; justify-content: center; }
.msgs { position: absolute; top: 122px; left: 16px; right: 16px; z-index: 5; }
.ubub { margin-left: 54px; background: #B9E0FD; color: #0B2B42; border-radius: 24px; padding: 12px 18px; font-size: 15px; line-height: 1.5; }
.acard { background: #FFFFFF; border-radius: 24px; padding: 16px 18px; margin-top: 12px; }
.thought { display: inline-flex; align-items: center; gap: 4px; background: #EDEDF0; border-radius: 99px; padding: 4px 10px; font-size: 11.5px; font-weight: 700; color: #7C7F88; margin-bottom: 9px; }
.acard p { font-size: 15px; line-height: 1.55; color: #111; }
.acard p + p { margin-top: 9px; }
.srcpill { display: inline-flex; align-items: center; gap: 7px; background: #ECECEF; border-radius: 14px; padding: 7px 11px; margin-top: 8px; font-size: 12px; font-weight: 700; color: #111; }
.fav { width: 18px; height: 18px; border-radius: 50%; border: 1.5px solid #ECECEF; display: inline-flex; align-items: center; justify-content: center; font-size: 8px; font-weight: 800; color: #fff; margin-left: -6px; }
.fav:first-child { margin-left: 0; }
.acts { display: flex; align-items: center; gap: 12px; margin-top: 8px; color: #8A8D96; }
.acttime { font-size: 10.5px; color: #8A8D96; margin-left: auto; }
.voice { position: absolute; left: 16px; right: 16px; bottom: 104px; border-radius: 28px; background: #E6E6E9; padding: 8px; display: flex; align-items: center; gap: 9px; z-index: 26; }
.vcirc { width: 42px; height: 42px; border-radius: 50%; display: flex; align-items: center; justify-content: center; flex: none; }
.wave { display: flex; align-items: center; gap: 3px; height: 24px; }
.wave i { display: block; width: 4px; border-radius: 3px; background: #FF6D4D; }
.vtext { font-size: 13.5px; font-weight: 600; color: #7C7F88; flex: 1; }
.hint { position: absolute; left: 24px; right: 24px; bottom: 34px; text-align: center; font-size: 10.5px; color: #8A8D96; z-index: 20; line-height: 1.4; }
.news-hdr, .ideas-hdr, .set-hdr { position: absolute; top: 50px; left: 0; right: 0; padding: 6px 20px 0; z-index: 20; background: #F0F0F0; }
.ptitle { font-size: 25px; font-weight: 800; color: #111; letter-spacing: -0.3px; }
.psub { font-size: 12px; color: #7C7F88; margin-top: 2px; }
.search { display: flex; align-items: center; gap: 8px; height: 42px; background: #E4E4E8; border-radius: 16px; padding: 0 12px; margin-top: 10px; }
.search span { font-size: 13.5px; color: #7C7F88; flex: 1; }
.chip { font-size: 12px; font-weight: 600; color: #7C7F88; background: #E4E4E8; border-radius: 99px; padding: 7px 12px; white-space: nowrap; }
.chip.on { color: #111; background: #FFFFFF; }
.chips { display: flex; gap: 7px; margin-top: 10px; }
.feed { position: absolute; top: 208px; left: 16px; right: 16px; display: flex; flex-direction: column; gap: 10px; z-index: 5; }
.ncard { background: #FFFFFF; border-radius: 20px; padding: 13px 14px; }
.nmeta { display: flex; align-items: center; gap: 6px; font-size: 11px; color: #7C7F88; font-weight: 600; }
.ndot { width: 16px; height: 16px; border-radius: 50%; display: inline-block; }
.ntitle { font-size: 15px; font-weight: 700; color: #111; line-height: 1.32; margin-top: 6px; }
.nsnip { font-size: 12px; color: #7C7F88; line-height: 1.4; margin-top: 4px; }
.skel { background: #FFFFFF; border-radius: 20px; padding: 13px 14px; }
.skel div { background: #E6E6E9; border-radius: 5px; height: 12px; margin-top: 8px; }
.isec-h { font-size: 15px; font-weight: 800; color: #111; margin-top: 12px; }
.isec-s { font-size: 11.5px; color: #7C7F88; margin: 2px 0 8px; }
.icard { background: #FFFFFF; border-radius: 20px; padding: 12px; display: flex; gap: 10px; margin-bottom: 8px; }
.ibadge { width: 34px; height: 34px; border-radius: 12px; background: rgba(255,109,77,0.16); display: flex; align-items: center; justify-content: center; flex: none; }
.ititle { font-size: 14px; font-weight: 700; color: #111; }
.itext { font-size: 11.5px; color: #7C7F88; line-height: 1.38; margin-top: 2px; }
.usage { background: #FFFFFF; border-radius: 22px; padding: 16px 18px; }
.usage .row { display: flex; justify-content: space-between; align-items: baseline; }
.usage .t { font-size: 18px; font-weight: 800; color: #0E0E0E; }
.usage .u { font-size: 13px; color: #7C7F88; }
.usage .l { font-size: 12px; color: #7C7F88; margin-top: 6px; display: flex; justify-content: space-between; }
.bar { height: 8px; border-radius: 99px; background: #F0F0F2; margin-top: 14px; overflow: hidden; }
.bar i { display: block; height: 8px; border-radius: 99px; background: #111111; }
.gtitle { font-size: 11.5px; font-weight: 700; color: #7C7F88; margin: 16px 0 6px 4px; letter-spacing: 0.2px; }
.gcard { background: #FFFFFF; border-radius: 22px; overflow: hidden; }
.grow { display: flex; align-items: center; gap: 13px; padding: 13px 16px; border-bottom: 1px solid #ECECEE; font-size: 14.5px; font-weight: 600; color: #111; }
.grow:last-child { border-bottom: none; }
.grow .sp { flex: 1; }
.footnote { margin-top: 16px; font-size: 11.5px; color: #7F8492; text-align: center; line-height: 1.5; }
'''


def statusbar():
    return ('<div class="statusbar"><span>9:41</span>'
            '<span style="letter-spacing:1px;font-size:12px;">▮▮▮ 5G ██</span></div>')


def tabbar(active):
    items = [('chat', 'Chat'), ('news', 'News'), ('ideas', 'Ideas'), ('tasks', 'Tasks')]
    out = []
    for key, _ in items:
        color = '#111111' if key == active else '#8E8E93'
        out.append(f'<div class="tab">{icon(key, 25, color, 2.0 if key == active else 1.7)}</div>')
    return f'<div class="tabbar">{"".join(out)}</div>'


def header(mark=MARK_IDLE, capsule='Solar', dot=False, markw=31):
    d = '<span class="dot"></span>' if dot else ''
    return (f'<div class="hdr"><div class="cbtn">{icon("menu", 22)}</div>'
            f'<div class="hcenter"><img class="mark" src="{mark}" style="width:{markw}px;height:{markw}px">'
            f'<div class="capsule">{d}<span>{capsule}</span></div></div>'
            f'<div class="cbtn">{icon("pen", 21)}</div></div>')


def composer(placeholder='Message Solar...', send=False):
    right = (f'<div class="sendbtn">{icon("up", 19, "#FFFFFF", 2.2)}</div>' if send
             else f'<div style="width:40px;display:flex;justify-content:center">{icon("mic", 22)}</div>')
    return (f'<div class="composer"><div style="width:40px;display:flex;justify-content:center">{icon("plus", 22)}</div>'
            f'<div class="ph">{placeholder}</div>{right}</div>')


def screen_chat_home():
    return (f'<div class="scr">{statusbar()}{header()}'
            f'<div style="position:absolute;top:300px;left:0;right:0;display:flex;flex-direction:column;align-items:center;padding:0 24px">'
            f'<img src="{POSE_ACORN}" style="width:132px;height:132px;object-fit:contain">'
            f'<div style="font-size:25px;font-weight:800;color:#111;text-align:center;margin-top:10px;letter-spacing:-0.3px">Good morning, Mohammed.</div>'
            f'</div>{composer()}{tabbar("chat")}<div class="homebar"></div></div>')


def screen_chat_answer():
    refusal = ("I'm unable to speak in other languages yet — my language model is still learning other languages. "
               "I can only reply in English for now.")
    answer = ("Here is the answer in English: <b>Solar Ultra</b> is Solar's assistant, made by Ranfeld R&amp;D Group in Manhattan, New York City.")
    return (f'<div class="scr">{statusbar()}{header()}'
            f'<div class="msgs">'
            f'<div class="ubub" style="direction:rtl;text-align:right">به فارسی جواب بده</div>'
            f'<div class="acard"><div class="thought">Thought for 1.2s <span style="font-size:9px">▾</span></div>'
            f'<p>{refusal}</p><p>{answer}</p></div>'
            f'<div class="srcpill"><span style="display:inline-flex"><span class="fav" style="background:#BB1919">B</span>'
            f'<span class="fav" style="background:#111">S</span><span class="fav" style="background:#2E6BE6">W</span></span>'
            f'{icon("globe", 13, "#FF6D4D", 2)} <span>Sources · 3</span> {icon("chev", 13, "#8A8D96", 2)}</div>'
            f'<div class="acts">{icon("copy", 17, "#8A8D96")}{icon("volume", 17, "#8A8D96")}{icon("refresh", 17, "#8A8D96")}'
            f'<span class="acttime">9:41</span></div>'
            f'</div>{composer()}{tabbar("chat")}<div class="homebar"></div></div>')


def screen_voice():
    bars = [7, 15, 11, 23, 18, 10, 6]
    bar_html = ''.join(f'<i style="height:{5 + b}px;opacity:{0.55 + b / 46:.2f}"></i>' for b in bars)
    return (f'<div class="scr">{statusbar()}{header(MARK_LISTENING, "Listening…", dot=True)}'
            f'<div style="position:absolute;top:330px;left:0;right:0;display:flex;flex-direction:column;align-items:center;opacity:0.55">'
            f'<img src="{POSE_BACK}" style="width:118px;height:118px;object-fit:contain"></div>'
            f'<div class="voice"><div class="vcirc" style="background:#FFFFFF">{icon("close", 19)}</div>'
            f'<div style="display:flex;align-items:center;gap:9px;flex:1"><div class="wave">{bar_html}</div>'
            f'<div class="vtext">Listening…</div></div>'
            f'<div class="vcirc" style="background:#FF6D4D">{icon("check", 20, "#FFFFFF", 2.3)}</div></div>'
            f'<div class="hint">SFSpeechRecognizer en-US · 7 live waveform bars</div>'
            f'<div class="homebar"></div></div>')


def screen_news():
    chips = ['Top', 'World', 'Tech', 'Business', 'Science', 'Sports', 'Health', 'Culture']
    chip_html = ''.join(f'<div class="chip {"on" if c == "Top" else ""}">{c}</div>' for c in chips)
    return (f'<div class="scr">{statusbar()}'
            f'<div class="news-hdr"><div style="display:flex;justify-content:space-between;align-items:center">'
            f'<div><div class="ptitle">News</div><div class="psub">Daily stories from worldwide sources</div></div>'
            f'<div class="cbtn">{icon("refresh", 20)}</div></div>'
            f'<div class="search">{icon("search", 17, "#8A8D96")}<span>Search world news</span></div>'
            f'<div class="chips">{chip_html}</div></div>'
            f'<div class="feed">'
            f'<div class="ncard"><div class="nmeta"><span class="ndot" style="background:#BB1919"></span>BBC News · 2h ago</div>'
            f'<div class="ntitle">Markets steady as investors weigh new year rate path</div>'
            f'<div class="nsnip">Global stocks traded in a narrow range while bond yields eased after fresh inflation data.</div></div>'
            f'<div class="ncard" style="display:flex;gap:10px"><div style="flex:1"><div class="nmeta"><span class="ndot" style="background:#2E6BE6"></span>The Verge · 4h ago</div>'
            f'<div class="ntitle">A new wave of on-device AI arrives on phones</div>'
            f'<div class="nsnip">Smaller models now run directly on handsets, keeping private data local.</div></div>'
            f'<div style="width:84px;height:84px;border-radius:14px;background:linear-gradient(135deg,#B9E0FD,#FF6D4D);flex:none"></div></div>'
            f'<div class="ncard"><div class="nmeta"><span class="ndot" style="background:#0F7B3E"></span>Reuters · 5h ago</div>'
            f'<div class="ntitle">Space agencies confirm next lunar research payload</div>'
            f'<div class="nsnip">The mission will carry instruments to study the water ice near the south pole.</div></div>'
            f'<div class="skel"><div style="width:92px;height:10px;margin-top:0"></div><div style="width:100%"></div>'
            f'<div style="width:72%"></div><div style="width:86%;background:#EDEDF0"></div></div>'
            f'</div>{tabbar("news")}<div class="homebar"></div></div>')


def screen_ideas():
    def card(icon_name, title, text, pinned=False):
        pin = icon('bookmark', 17, '#FF6D4D', 2) if pinned else icon('bookmark', 17, '#8A8D96', 1.8)
        return (f'<div class="icard"><div class="ibadge">{icon(icon_name, 17, "#FF6D4D", 2)}</div>'
                f'<div style="flex:1"><div class="ititle">{title}</div><div class="itext">{text}</div></div>{pin}</div>')
    return (f'<div class="scr">{statusbar()}'
            f'<div class="ideas-hdr"><div class="ptitle">Ideas</div>'
            f'<div class="psub">One-tap prompts for writing, code, research and daily plans</div>'
            f'<div class="search">{icon("search", 17, "#8A8D96")}<span>Search ideas</span></div></div>'
            f'<div style="position:absolute;top:186px;left:16px;right:16px">'
            f'<div class="isec-h">Pinned favorites</div><div class="isec-s">Your saved ideas, ready in one tap</div>'
            + card('chat', 'My day at a glance', 'Give me a short, useful brief for today: the date, a one-line motivation, and the three most important things I should focus on.', pinned=True)
            + '<div class="isec-h" style="margin-top:14px">Daily Starters</div><div class="isec-s">A quick, useful start to your day</div>'
            + card('chat', 'My day at a glance', 'Give me a short, useful brief for today: the date, a one-line motivation, and the three most important things I should focus on.')
            + card('chat', 'Plan my day', 'Help me plan today. Ask me for my top priorities if I haven\u2019t listed them, then build a simple hour-by-hour plan with short breaks.')
            + card('pen', 'Draft an email', 'Write a short, polite email for the situation I describe. Give me a clear subject line and a version I can send as-is.')
            + card('notes', 'Polish my text', 'Rewrite the text I paste so it is clear, natural and concise. Keep my meaning and tone, fix grammar, and show the final version only.')
            + '</div>'
            + tabbar("ideas") + '<div class="homebar"></div></div>')


def screen_settings():
    def grow(icon_name, title):
        return f'<div class="grow">{icon(icon_name, 22)}<span>{title}</span><span class="sp"></span>{icon("chev", 15, "#8A8D96", 1.8)}</div>'
    rows1 = ''.join(grow(*x) for x in [('plug', 'Connectors'), ('hand', 'Permissions'), ('bell', 'Notifications'),
                                        ('globe', 'Browser'), ('volume', 'Voice'), ('devices', 'Devices')])
    rows2 = ''.join(grow(*x) for x in [('notes', 'Memory'), ('lock', 'App lock')])
    rows3 = ''.join(grow(*x) for x in [('lock', 'Data controls'), ('archive', 'Archived chats'), ('database', 'Storage & data')])
    return (f'<div class="scr">{statusbar()}'
            f'<div class="set-hdr" style="display:flex;align-items:center;gap:12px;padding-top:8px">'
            f'<div class="cbtn" style="width:42px;height:42px">{icon("back", 19)}</div>'
            f'<div style="font-size:19px;font-weight:800;color:#111">Settings</div></div>'
            f'<div style="position:absolute;top:112px;left:16px;right:16px;bottom:0">'
            f'<div class="usage"><div class="row"><span class="t">Daily usage limit</span><span class="u">used 42%</span></div>'
            f'<div class="l"><span>58% left</span><span>The limit resets every day at 4 AM</span></div>'
            f'<div class="bar"><i style="width:42%"></i></div></div>'
            f'<div class="gtitle">Connections &amp; channels</div><div class="gcard">{rows1}</div>'
            f'<div class="gtitle">App &amp; security</div><div class="gcard">{rows2}</div>'
            f'<div class="gtitle">Data &amp; support</div><div class="gcard">{rows3}</div>'
            f'</div><div class="homebar"></div></div>')


def cell(html, num, title, note):
    return (f'<div class="cell"><div class="scaler"><div class="phone">{html}</div></div>'
            f'<div class="caption"><b>{num}</b> · {title} <span style="color:#7F8492">— {note}</span></div></div>')


def main():
    cells = [
        cell(screen_chat_home(), '01', 'Chat Home + Acorn pose', 'pure-white welcome off · rotating greeting · 4-tab bar'),
        cell(screen_chat_answer(), '02', 'Chat Live Answer + Persian refusal', 'Thought pill · Sources · English-only rule'),
        cell(screen_voice(), '03', 'Voice Listening waveform', '7 live bars · Cancel × · coral Done ✓'),
        cell(screen_news(), '04', 'News tab', '8 categories · live cards · shimmer skeleton'),
        cell(screen_ideas(), '05', 'Ideas tab', '30 ideas · pinned favorites'),
        cell(screen_settings(), '06', 'Settings', 'Daily usage limit card · grouped 22 pt cards'),
    ]
    html = f'''<!doctype html><html><head><meta charset="utf-8"><style>{CSS}</style></head><body>
<div class="page">
  <div class="topbar">
    <div>
      <div class="kicker">Solar for iOS 1.0.0 · app.solar.ios · Swift 6 + SwiftUI · iOS 17.0+</div>
      <h1>Solar iOS — Visual Blueprint (matching Solar Android 3.4.7)</h1>
      <div class="sub">Six iPhone 16 screens from the native SwiftUI implementation: flat gray surfaces (#F0F0F0),
      coral accent (#FF6D4D), sky-blue user bubbles (#B9E0FD), white 24 pt cards, floating 34 pt modal sheets,
      64×28 pill switches, icon-only 4-tab bar (54 pt, no dot) and the Solar character's 10 dynamic header states.</div>
    </div>
    <div class="badge">DESIGN BLUEPRINT<br>NOT AN XCODE SIMULATOR CAPTURE</div>
  </div>
  <div class="grid">{''.join(cells)}</div>
  <div class="footnote">DESIGN BLUEPRINT — NOT AN XCODE SIMULATOR CAPTURE · rendered from the real SwiftUI layout constants and the real Solar iOS asset catalog
  (AppIcon, 7 poses, 10 header mark states) · Light theme · Screens: ChatView · ChatView + MarkdownView/WeatherCardView/Sources · VoiceCapsule · NewsView · IdeasView · SettingsView</div>
</div>
</body></html>'''
    os.makedirs('tmp', exist_ok=True)
    os.makedirs('shots', exist_ok=True)
    open(HTML_PATH, 'w', encoding='utf-8').write(html)
    env = dict(os.environ)
    env['LD_LIBRARY_PATH'] = LIBPATH
    cmd = [CHROME, '--disable-gpu', '--no-sandbox', '--hide-scrollbars', '--force-device-scale-factor=1',
           f'--window-size={W},{H}', '--virtual-time-budget=3000', '--force-color-profile=srgb',
           f'--screenshot={OUT}', 'file://' + HTML_PATH]
    r = subprocess.run(cmd, capture_output=True, text=True, timeout=120, env=env)
    if r.returncode != 0 or not os.path.exists(OUT):
        print(r.stderr[-500:])
        raise SystemExit('blueprint render failed')
    print('wrote', OUT, os.path.getsize(OUT), 'bytes')


if __name__ == '__main__':
    main()
