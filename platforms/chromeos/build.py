#!/usr/bin/env python3
"""Solar ChromeOS 1.0.0 — build:
  • dist/ static PWA site (index.html, manifest.webmanifest, sw.js, styles/, js/, assets/)
  • release-out/Solar-ChromeOS-1.0.0.html  — single-file portable build (all JS/CSS/icons/poses/fonts inlined)
  • release-out/Solar-ChromeOS-1.0.0.zip   — installable ChromeOS PWA + README with Chromebook install steps
  • release-out/Solar-ChromeOS-Extension-1.0.0.zip — Chrome Manifest V3 Side Panel extension
"""
import base64, hashlib, json, mimetypes, os, re, shutil, sys, zipfile
from PIL import Image

ROOT = os.path.dirname(os.path.abspath(__file__))
SRC = os.path.join(ROOT, 'src')
DIST = os.path.join(ROOT, 'dist')
DOWNLOADS = os.environ.get('SOLAR_DOWNLOADS', os.path.join(ROOT, 'release-out'))
VERSION = '1.0.0'
PWA_ZIP = os.path.join(DOWNLOADS, f'Solar-ChromeOS-{VERSION}.zip')
HTML_OUT = os.path.join(DOWNLOADS, f'Solar-ChromeOS-{VERSION}.html')
EXT_ZIP = os.path.join(DOWNLOADS, f'Solar-ChromeOS-Extension-{VERSION}.zip')

CSS_FILES = ['styles/app.css', 'styles/chromeos.css']

README = """# Solar for ChromeOS 1.0.0

**Solar for ChromeOS 1.0.0** is the Chromebook-native build of Solar — a real, working,
installable **Progressive Web App (PWA)** plus a **Chrome Manifest V3 Side Panel extension**,
with its own **ChromeOS Material You layout and UX** (zero backend — everything runs in the browser).

## What makes it ChromeOS

- **Tonal Material You surfaces** — Light: `#EFF2F7` canvas, `#FFFFFF` elevated cards, `#E3E8F0`
  tonal pills/active nav indicator, `#1A1D24` ink, Solar coral `#FF6D4D` accent. Dark: `#111318`
  canvas, `#1A1D22` cards, `#262B34` pills, `#F2F4F8` ink. Pill radii 24–28 px, soft elevation.
- **3-pane adaptive layout** — (1) Left **Navigation Rail** (72 px compact, expands to 232 px) with a
  pill-shaped active indicator and 10 routes: **Chat · Explore · Headlines · Markets · Weather · Tasks ·
  Ideas · Coding · History · Settings**; (2) center **Workspace Canvas** with a Window-Controls-Overlay-aware
  app bar (Solar state emblem, view title, `Search / Quick Launch (Ctrl+K)` pill, Light/Dark toggle,
  Glance Panel toggle); (3) right collapsible **Glance Panel** (304 px) with live Weather, live Markets
  mini-list, checkable Active Tasks and the Sources drawer when a reply is selected.
- **Responsive Chromebook modes** —
  - **Desktop full (1366×768):** full 3-pane layout.
  - **50/50 split-screen (683×768):** Glance Panel collapses, navigation tightens to the compact icon rail.
  - **Tablet / convertible (900×1200 portrait):** touch-friendly bottom navigation bar + navigation
    drawer with ≥ 44 px touch targets.
- **ChromeOS keyboard shortcuts** — `Ctrl+K` / `Alt+K` / `/` Launcher (jump to any view, run quick
  prompts, toggle Dark mode, new chat, clear completed tasks), `Ctrl+N` New chat, `Ctrl+1…7` primary
  views, `Ctrl+.` Glance Panel, `Esc` closes launchers, drawers and sheets.
- **PWA manifest extras** — `display_override: ["window-controls-overlay", "standalone"]`, maskable
  icons 192/512, app shortcuts (**New Chat · Markets · Weather · Tasks**), `share_target` (share text
  or links to Solar from ChromeOS), `file_handlers` (open text/PDF/DOCX/XLSX/PPTX/images in Solar),
  offline Service Worker cache `solar-chromeos-1.0.0-shell-v1`.

## Install on your Chromebook

1. Unzip `Solar-ChromeOS-1.0.0.zip`.
2. Serve the `dist/` folder over HTTPS or localhost, e.g. `cd dist && python3 -m http.server 8080`
   and open `http://localhost:8080/index.html` in Chrome (or host `dist/` on any static HTTPS host).
3. Click the **Install** icon in Chrome's address bar (or **⋮ → Cast, save and share → Install page as app**),
   then **Install**. Solar opens as its own window with the Window Controls Overlay title bar.
4. Optional — install the **Side Panel extension**: open `chrome://extensions`, enable **Developer mode**,
   click **Load unpacked**, and choose the unzipped `Solar-ChromeOS-Extension-1.0.0/` folder. Click the
   Solar toolbar icon to dock Solar beside any tab.
5. Optional — the single-file `Solar-ChromeOS-1.0.0.html` opens offline straight from `file://`
   (double-click it in the Files app).

## What's inside

- **Chat** — live AI cascade (multiple free live routes, no API key), `<think>` stripping with a
  collapsible **Thought for X.Xs** pill, dots-only typing pill, Sources pill + Sources drawer,
  collapsible reasoning trace, English-only interface (`lang="en" dir="ltr"`, no language pickers).
- **Latest language rule** — Solar understands any language and always answers in clear English. If you
  ask it to speak, write or reply in another language, it politely says in English that it is unable to
  speak in other languages yet and that its language model is still learning other languages.
- **19-engine live Web Search** with deep page reading and grounded answers.
- **Universal file recognition** — images via the live vision cascade + local PDF/DOCX/XLSX/PPTX/CSV/
  JSON/code/ZIP analysis, drag-and-drop and paste.
- **Explore · Headlines · Markets · Weather** — live Open-Meteo weather (hourly chart, 7-day forecast,
  air quality), live stocks + FX with sparklines, live headlines from trusted publishers.
- **Tasks · Ideas · History · Settings · Coding Studio** — checklist with donut, 36 prompt ideas,
  searchable history, settings, and a split code editor with live sandboxed preview + `.zip` export.
- **Voice** — Web Speech API speech-to-text with live waveform and English text-to-speech read aloud.

## Files

- `dist/` — the installable PWA (serve this folder).
- `Solar-ChromeOS-1.0.0.html` — portable single-file build, works offline via `file://`.
- `Solar-ChromeOS-Extension-1.0.0/` — Chrome MV3 Side Panel extension (Load unpacked).

— Solar · Ranfeld R&D Group · Manhattan, New York
"""


def clean_dist():
    if os.path.isdir(DIST):
        shutil.rmtree(DIST)
    shutil.copytree(SRC, DIST)
    src_og = os.path.join(DIST, 'assets', 'og-image.png')
    root_og = os.path.join(DIST, 'og-image.png')
    if os.path.isfile(src_og) and not os.path.isfile(root_og):
        shutil.copyfile(src_og, root_og)


def collect_files(base=DIST):
    out = []
    for d, _, xs in os.walk(base):
        for x in xs:
            out.append(os.path.join(d, x))
    return sorted(out)


def _png_info(path):
    try:
        with open(path, 'rb') as f:
            if f.read(8) != b'\x89PNG\r\n\x1a\n':
                return None
            f.read(4)
            if f.read(4) != b'IHDR':
                return None
            w = int.from_bytes(f.read(4), 'big')
            h = int.from_bytes(f.read(4), 'big')
            return (w, h) if w > 0 and h > 0 else None
    except Exception:
        return None


def _registry():
    txt = open(os.path.join(SRC, 'js/data/poses.js'), encoding='utf-8').read()
    reg = {}
    for group in ('poses', 'icons'):
        m = re.search(r'\b' + group + r'\s*:\s*\{(.*?)\}', txt, re.S)
        if not m:
            continue
        reg[group] = dict(re.findall(r"(\w+)\s*:\s*'(assets/[^']+)'", m.group(1)))
    return reg


def verify_assets():
    errors = []
    reg = _registry()
    poses = reg.get('poses', {})
    icons = reg.get('icons', {})
    disk_poses = sorted(x for x in os.listdir(os.path.join(SRC, 'assets/poses')) if x.endswith('.png'))
    reg_files = sorted(os.path.basename(v) for v in poses.values())
    if disk_poses != reg_files:
        errors.append(f'poses.js registry does not match src/assets/poses: disk={disk_poses} registry={reg_files}')
    for key, rel in poses.items():
        if not _png_info(os.path.join(SRC, rel)):
            errors.append(f'pose "{key}" is not a valid PNG: {rel}')
    for key, rel in icons.items():
        p = os.path.join(SRC, rel)
        if not os.path.isfile(p) or os.path.getsize(p) == 0:
            errors.append(f'icon "{key}" missing or empty: {rel}')
    pat = re.compile(r"Solar\.(pose|asset)\(([^)]*)\)")
    for d, _, xs in os.walk(os.path.join(SRC, 'js')):
        for x in xs:
            if not x.endswith('.js'):
                continue
            p = os.path.join(d, x)
            txt = open(p, encoding='utf-8').read()
            for m in pat.finditer(txt):
                kind, args = m.group(1), m.group(2)
                for k in re.findall(r"'([A-Za-z0-9_]+)'", args):
                    table = poses if kind == 'pose' else icons
                    if k not in table:
                        errors.append(f'Solar.{kind}({k!r}) in {os.path.relpath(p, ROOT)} is not registered')
    # manifest icons must exist with the declared sizes
    man = json.load(open(os.path.join(SRC, 'manifest.webmanifest'), encoding='utf-8'))
    for ic in man.get('icons', []):
        p = os.path.join(SRC, ic['src'])
        if not os.path.isfile(p):
            errors.append(f'manifest icon missing: {ic["src"]}')
            continue
        if ic.get('sizes', '').endswith('x' + ic.get('sizes', '').split('x')[-1]) and 'x' in ic['sizes']:
            try:
                w, h = [int(v) for v in ic['sizes'].split('x')]
                info = _png_info(p)
                if info != (w, h):
                    errors.append(f'manifest icon {ic["src"]} is {info}, declared {ic["sizes"]}')
            except ValueError:
                pass
    # og image 1200x630
    if _png_info(os.path.join(SRC, 'assets/og-image.png')) != (1200, 630):
        errors.append('assets/og-image.png must be a valid 1200x630 PNG')
    return errors


def build_single_file():
    data_uris = {}

    def data_uri(rel):
        if rel in data_uris:
            return data_uris[rel]
        path = os.path.join(SRC, rel)
        if not os.path.isfile(path):
            return None
        mime = mimetypes.guess_type(path)[0] or 'application/octet-stream'
        if rel.endswith('.ttf'):
            mime = 'font/ttf'
        if rel.endswith('.svg'):
            mime = 'image/svg+xml'
        b64 = base64.b64encode(open(path, 'rb').read()).decode('ascii')
        data_uris[rel] = f'data:{mime};base64,{b64}'
        return data_uris[rel]

    html = open(os.path.join(SRC, 'index.html'), encoding='utf-8').read()

    # 1) inline every stylesheet (app.css then chromeos.css) with fonts as data URIs
    def css_sub(m):
        href = m.group(1)
        css = open(os.path.join(SRC, href), encoding='utf-8').read()
        base = os.path.dirname(href)

        def css_url(mm):
            rel = os.path.normpath(os.path.join(base, mm.group(1))).replace(os.sep, '/')
            du = data_uri(rel)
            return f'url("{du}")' if du else mm.group(0)
        css = re.sub(r"url\(['\"]?([^'\")]+)['\"]?\)", css_url, css)
        return '<style data-src="' + href + '">\n' + css + '\n</style>'

    html = re.sub(r'<link rel="stylesheet" href="([^"]+)"\s*/?>', css_sub, html)
    html = re.sub(r'<link rel="manifest"[^>]*>\s*', '', html)
    # inline the tiny pre-paint theme script in place (stays before <link> styles)
    pre = open(os.path.join(SRC, 'js/prepaint.js'), encoding='utf-8').read()
    html = html.replace('<script src="js/prepaint.js"></script>', '<script>\n' + pre + '\n</script>')

    # 2) inline every script in order
    scripts = []

    def script_sub(m):
        src = m.group(1)
        scripts.append(open(os.path.join(SRC, src), encoding='utf-8').read())
        return ''
    html = re.sub(r'<script defer src="([^"]+)"></script>\s*', script_sub, html)
    bundle = '\n;\n'.join(scripts)

    def asset_sub(m):
        rel = m.group(0)
        du = data_uri(rel)
        return du if du else m.group(0)
    bundle = re.sub(r'assets/[A-Za-z0-9_\-./]+\.(?:png|svg|ttf)', asset_sub, bundle)
    html = html.replace('</body>', '<script>\n' + bundle + '\n</script>\n</body>')
    html = re.sub(r'assets/[A-Za-z0-9_\-./]+\.(?:png|svg|ttf)', asset_sub, html)
    html = html.replace('<!DOCTYPE html>', f'<!DOCTYPE html>\n<!-- Solar ChromeOS {VERSION} — portable single-file build · Ranfeld R&D Group · Manhattan, New York -->', 1)
    out = os.path.join(DIST, f'Solar-ChromeOS-{VERSION}.html')
    open(out, 'w', encoding='utf-8').write(html)
    os.makedirs(DOWNLOADS, exist_ok=True)
    shutil.copyfile(out, HTML_OUT)
    return out


def verify_single(out):
    html = open(out, encoding='utf-8').read()
    errors = []
    for m in re.finditer(r'assets/(?:poses|icons|fonts)/[A-Za-z0-9_\-./]+\.(?:png|svg|ttf)', html):
        errors.append('relative asset path left in single file: ' + m.group(0))
    if re.search(r'<script[^>]+src=', html):
        errors.append('external script tag left in single file')
    if re.search(r'<link[^>]+rel="stylesheet"', html):
        errors.append('external stylesheet left in single file')
    reg = _registry()
    for group in ('poses', 'icons'):
        for key, rel in reg.get(group, {}).items():
            p = os.path.join(SRC, rel)
            mime = mimetypes.guess_type(p)[0] or 'application/octet-stream'
            if rel.endswith('.svg'):
                mime = 'image/svg+xml'
            b64 = base64.b64encode(open(p, 'rb').read()).decode('ascii')
            if f'data:{mime};base64,{b64}' not in html:
                errors.append(f'{group}/{key} ({rel}) is NOT inlined as a data URI in the single-file HTML')
    need = len(set(reg.get('poses', {}).values()) | set(reg.get('icons', {}).values()))
    have = len(set(re.findall(r'data:image/[a-z+]+;base64,[A-Za-z0-9+/=]+', html)))
    if have < need:
        errors.append(f'only {have} distinct image data URIs inlined, expected at least {need}')
    if 'Solar ChromeOS 1.0.0' not in html:
        errors.append('single-file version marker missing')
    return errors


def build_pwa_zip():
    os.makedirs(DOWNLOADS, exist_ok=True)
    open(os.path.join(ROOT, 'README.md'), 'w', encoding='utf-8').write(README)
    with zipfile.ZipFile(PWA_ZIP, 'w', zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        z.writestr(f'Solar-ChromeOS-{VERSION}/README.md', README)
        for f in collect_files(DIST):
            rel = os.path.relpath(f, DIST).replace(os.sep, '/')
            z.write(f, f'Solar-ChromeOS-{VERSION}/dist/{rel}')
        # the portable single-file HTML rides along too
        z.write(HTML_OUT, f'Solar-ChromeOS-{VERSION}/Solar-ChromeOS-{VERSION}.html')
    return PWA_ZIP


EXT_MANIFEST = {
    "manifest_version": 3,
    "name": "Solar for ChromeOS — Side Panel",
    "short_name": "Solar",
    "version": VERSION,
    "description": "Solar — your calm AI assistant, docked in a Chrome side panel beside any tab. Live search, weather, markets, headlines, tasks and Coding Studio.",
    "minimum_chrome_version": "116",
    "permissions": ["sidePanel", "storage"],
    "action": {
        "default_title": "Open Solar in the Side Panel",
        "default_icon": {
            "16": "icons/icon16.png",
            "48": "icons/icon48.png",
            "128": "icons/icon128.png"
        }
    },
    "side_panel": { "default_path": "sidepanel.html" },
    "background": { "service_worker": "background.js" },
    "icons": {
        "16": "icons/icon16.png",
        "48": "icons/icon48.png",
        "128": "icons/icon128.png"
    }
}

EXT_BACKGROUND = """// Solar for ChromeOS — Side Panel: the toolbar action opens Solar docked beside the active tab.
function enablePanelOnActionClick() {
  if (chrome.sidePanel && chrome.sidePanel.setPanelBehavior) {
    chrome.sidePanel.setPanelBehavior({ openPanelOnActionClick: true }).catch(function () {});
  }
}
chrome.runtime.onInstalled.addListener(enablePanelOnActionClick);
if (chrome.runtime.onStartup) chrome.runtime.onStartup.addListener(enablePanelOnActionClick);
enablePanelOnActionClick();

// Fallback: if panel-on-action-click behaviour is unavailable, open on click directly (user gesture).
if (chrome.action && chrome.action.onClicked) {
  chrome.action.onClicked.addListener(function (tab) {
    if (tab && tab.windowId != null && chrome.sidePanel && chrome.sidePanel.open) {
      chrome.sidePanel.open({ windowId: tab.windowId }).catch(function () {});
    }
  });
}
"""


def build_extension():
    ext_root = os.path.join(ROOT, 'extension')
    if os.path.isdir(ext_root):
        shutil.rmtree(ext_root)
    os.makedirs(os.path.join(ext_root, 'icons'), exist_ok=True)
    # manifest + background
    json.dump(EXT_MANIFEST, open(os.path.join(ext_root, 'manifest.json'), 'w'), indent=2)
    open(os.path.join(ext_root, 'background.js'), 'w', encoding='utf-8').write(EXT_BACKGROUND)
    # icons 16/48/128
    base_icon = Image.open(os.path.join(SRC, 'assets/icons/icon-192.png')).convert('RGBA')
    for n in (16, 48, 128):
        base_icon.resize((n, n), Image.LANCZOS).save(os.path.join(ext_root, 'icons', f'icon{n}.png'))
    # side panel page = the ChromeOS app (index.html works standalone; service-worker registration is skipped off http(s))
    shutil.copyfile(os.path.join(DIST, 'index.html'), os.path.join(ext_root, 'sidepanel.html'))
    for sub in ('js', 'styles', 'assets'):
        shutil.copytree(os.path.join(DIST, sub), os.path.join(ext_root, sub))
    # drop files the side panel never asks for, to keep the extension lean
    for rel in ('assets/og-image.png', 'assets/icons/maskable-192.png', 'assets/icons/maskable-512.png'):
        p = os.path.join(ext_root, rel)
        if os.path.isfile(p):
            os.remove(p)
    # the extension sidepanel page should not reference manifest.webmanifest
    sp = os.path.join(ext_root, 'sidepanel.html')
    txt = open(sp, encoding='utf-8').read().replace('<link rel="manifest" href="manifest.webmanifest" />', '')
    open(sp, 'w', encoding='utf-8').write(txt)

    with zipfile.ZipFile(EXT_ZIP, 'w', zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        for f in collect_files(ext_root):
            rel = os.path.relpath(f, ext_root).replace(os.sep, '/')
            z.write(f, f'Solar-ChromeOS-Extension-{VERSION}/{rel}')
    return EXT_ZIP


def main():
    errors = verify_assets()
    if errors:
        print('ASSET VERIFICATION FAILED:', flush=True)
        for e in errors:
            print('  -', e, flush=True)
        sys.exit(1)
    clean_dist()
    single = build_single_file()
    serr = verify_single(single)
    if serr:
        print('SINGLE-FILE VERIFICATION FAILED:', flush=True)
        for e in serr:
            print('  -', e, flush=True)
        sys.exit(1)
    pzip = build_pwa_zip()
    ezip = build_extension()
    files = collect_files(DIST)
    total = sum(os.path.getsize(f) for f in files)
    print(f'dist files: {len(files)}  total: {total:,} bytes')
    print(f'single-file: {single}  {os.path.getsize(single):,} bytes')
    print(f'pwa zip: {pzip}  {os.path.getsize(pzip):,} bytes  ({len(zipfile.ZipFile(pzip).namelist())} entries)')
    print(f'ext zip: {ezip}  {os.path.getsize(ezip):,} bytes  ({len(zipfile.ZipFile(ezip).namelist())} entries)')
    for p in (single, pzip, ezip):
        print(os.path.basename(p), hashlib.sha256(open(p, 'rb').read()).hexdigest())


if __name__ == '__main__':
    main()
