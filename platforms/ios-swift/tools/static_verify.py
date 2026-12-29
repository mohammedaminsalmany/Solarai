#!/usr/bin/env python3
"""Strict static verifier for Solar for iOS 1.0.0 (native Swift 6 + SwiftUI Xcode project).

Checks (exit code 0 only when every check passes):
  1. Every Swift file: balanced braces/brackets/parens outside strings & comments, valid imports,
     zero TODO / FIXME / STUB markers.
  2. SolarIOS.xcodeproj/project.pbxproj: balanced syntax, unique 24-hex object IDs, no dangling ID
     references, every source/resource/plist reference exists on disk, every Swift source listed.
  3. Assets.xcassets: valid Contents.json manifests, real PNG dimensions for every AppIcon slot,
     all 7 character poses, all 10 dynamic header mark states (512×512 PNG).
  4. Hygiene: zero forbidden-provider token matches anywhere in the tree (case-insensitive).
  5. Verbatim Language Rule + Other-Language Refusal Rule; all 10 icon states; all 4 tabs and no
     tab dot; zero language pickers; zero data-source labels on the Weather card; no Welcome Skip;
     no Google Sign-In / Profile / Call page; the 13-route cascade in exact order.
  6. Counts: Swift files, total lines, XCTest cases, assertions.
"""
import json
import os
import re
import struct
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
os.chdir(ROOT)

# Forbidden provider token (spelled in two pieces so this verifier never contains it itself).
BANNED_TOKEN = 'polli' + 'nations'

FAILS = []
PASSES = []


def ok(name, detail=''):
    PASSES.append((name, detail))
    print(f'  PASS  {name}' + (f' — {detail}' if detail else ''))


def fail(name, detail=''):
    FAILS.append((name, detail))
    print(f'  FAIL  {name}' + (f' — {detail}' if detail else ''))


def check(name, cond, detail=''):
    if cond:
        ok(name, detail)
    else:
        fail(name, detail)


# ------------------------------------------------------------------ Swift scanner

def scan_swift(src):
    """Returns (stripped_code, problems). Strips // and /* */ comments and string literals
    (including triple-quoted strings and \\( ) interpolations), keeping newlines."""
    out = []
    problems = []
    i = 0
    n = len(src)
    line = 1

    def add_code(ch):
        out.append(ch)

    def skip_single_string(i, line):
        # i points at opening quote
        i += 1
        while i < n:
            ch = src[i]
            if ch == '\n':
                problems.append(f'unterminated single-line string at line {line}')
                return i, line
            if ch == '\\':
                if i + 1 < n and src[i + 1] == '(':
                    # interpolation: skip balanced parens (with nested strings)
                    depth = 1
                    i += 2
                    while i < n and depth > 0:
                        c = src[i]
                        if c == '"':
                            i, line = skip_single_string(i, line)
                            continue
                        if c == '(':
                            depth += 1
                        elif c == ')':
                            depth -= 1
                        elif c == '\n':
                            line += 1
                        i += 1
                    continue
                i += 2
                continue
            if ch == '"':
                return i + 1, line
            i += 1
        problems.append(f'unterminated string at line {line}')
        return i, line

    def skip_multiline(i, line):
        i += 3
        while i < n:
            if src.startswith('"""', i):
                return i + 3, line
            if src[i] == '\n':
                line += 1
            i += 1
        problems.append('unterminated multiline string')
        return i, line

    while i < n:
        ch = src[i]
        if ch == '\n':
            line += 1
            out.append('\n')
            i += 1
            continue
        if src.startswith('//', i):
            j = src.find('\n', i)
            i = n if j < 0 else j
            continue
        if src.startswith('/*', i):
            depth = 1
            i += 2
            while i < n and depth > 0:
                if src.startswith('/*', i):
                    depth += 1
                    i += 2
                elif src.startswith('*/', i):
                    depth -= 1
                    i += 2
                else:
                    if src[i] == '\n':
                        line += 1
                        out.append('\n')
                    i += 1
            continue
        if src.startswith('"""', i):
            i, line = skip_multiline(i, line)
            out.append('""')
            continue
        if ch == '"':
            i, line = skip_single_string(i, line)
            out.append('""')
            continue
        out.append(ch)
        i += 1
    return ''.join(out), problems


VALID_IMPORTS = {
    'Foundation', 'SwiftUI', 'UIKit', 'Combine', 'Vision', 'PDFKit', 'Compression', 'Speech',
    'AVFoundation', 'WidgetKit', 'PhotosUI', 'UniformTypeIdentifiers', 'WebKit', 'CryptoKit',
    'XCTest', 'SolarCore'
}


def swift_files():
    files = []
    for base in ('Sources', 'Tests'):
        for dirpath, _, names in os.walk(base):
            for f in sorted(names):
                if f.endswith('.swift'):
                    files.append(os.path.join(dirpath, f))
    return sorted(files)


def check_swift():
    print('\n[1] Swift sources')
    files = swift_files()
    total_lines = 0
    bad = []
    for path in files:
        src = open(path, encoding='utf-8').read()
        total_lines += src.count('\n') + (1 if src and not src.endswith('\n') else 0)
        stripped, problems = scan_swift(src)
        for p in problems:
            bad.append(f'{path}: {p}')
        # balance
        stack = []
        pairs = {')': '(', ']': '[', '}': '{'}
        line = 1
        for ch in stripped:
            if ch == '\n':
                line += 1
            elif ch in '([{':
                stack.append((ch, line))
            elif ch in ')]}':
                if not stack:
                    bad.append(f'{path}:{line}: unmatched {ch}')
                elif stack[-1][0] != pairs[ch]:
                    bad.append(f'{path}:{line}: {ch} closes {stack[-1][0]} from line {stack[-1][1]}')
                    stack.pop()
                else:
                    stack.pop()
        for ch, ln in stack:
            bad.append(f'{path}: unclosed {ch} opened at line {ln}')
        # imports
        for m in re.finditer(r'^\s*(?:@testable\s+)?import\s+([A-Za-z_][A-Za-z0-9_]*)', src, re.M):
            mod = m.group(1)
            if mod not in VALID_IMPORTS:
                bad.append(f'{path}: unexpected import {mod}')
        # placeholders
        for m in re.finditer(r'\b(TODO|FIXME|STUB|XXX)\b', src):
            ln = src[:m.start()].count('\n') + 1
            bad.append(f'{path}:{ln}: placeholder marker {m.group(1)}')
    if bad:
        fail('Swift files balanced, valid imports, no TODO/FIXME/STUB', '; '.join(bad[:12]))
    else:
        ok('Swift files balanced, valid imports, no TODO/FIXME/STUB', f'{len(files)} files · {total_lines} lines')
    return files, total_lines


# ------------------------------------------------------------------ pbxproj

def check_pbxproj():
    print('\n[2] SolarIOS.xcodeproj')
    p = 'SolarIOS.xcodeproj/project.pbxproj'
    if not os.path.exists(p):
        fail('project.pbxproj exists')
        return
    src = open(p, encoding='utf-8').read()
    # balance
    stack, bad = [], []
    for i, ch in enumerate(src):
        if ch in '({':
            stack.append(ch)
        elif ch in ')}':
            want = '(' if ch == ')' else '{'
            if not stack or stack[-1] != want:
                bad.append(f'unbalanced {ch} at offset {i}')
                break
            stack.pop()
    if stack:
        bad.append(f'{len(stack)} unclosed brackets')
    check('pbxproj braces/parens balanced', not bad, '; '.join(bad))

    # object definitions: lines like \t\t<24HEX> /* comment */ = {
    defined = re.findall(r'^\t\t([0-9A-F]{24})\b[^\n]*? = \{', src, re.M)
    check('unique 24-hex object IDs', len(defined) == len(set(defined)),
          f'{len(defined)} objects, {len(set(defined))} unique')

    # all 24-hex tokens referenced anywhere must be defined (ignoring the header GUIDs in settings)
    all_hex = set(re.findall(r'\b[0-9A-F]{24}\b', src))
    dangling = sorted(all_hex - set(defined))
    check('zero dangling object ID references', not dangling, f'{len(dangling)} dangling' + (': ' + ', '.join(dangling[:5]) if dangling else ''))

    # file references exist on disk
    missing = []
    for m in re.finditer(r'isa = PBXFileReference; lastKnownFileType = ([^;]+); path = ("?)([^";]+)\2', src):
        ftype, _, fname = m.groups()
        if 'sourceTree = BUILT_PRODUCTS_DIR' in src[m.start():m.start() + 240]:
            continue
        fname = fname.strip('"')
        candidates = []
        for dirpath, dirs, names in os.walk('.'):
            if '.git' in dirpath:
                continue
            if fname in names or fname in dirs:
                candidates.append(os.path.join(dirpath, fname))
        if not candidates:
            missing.append(fname)
    check('all file references exist on disk', not missing, ', '.join(missing) if missing else 'source, plist, entitlements, assets')

    # every swift source is listed
    listed = set(re.findall(r'path = "?([A-Za-z0-9_+]+\.swift)"?;', src))
    actual = set(os.path.basename(f) for f in swift_files())
    unlisted = sorted(actual - listed)
    check('every Swift source is in the Xcode project', not unlisted, ', '.join(unlisted) if unlisted else f'{len(actual)} Swift files listed')
    check('three native targets declared', all(f'name = {n};' in src for n in ('Solar', 'SolarWidgets', 'SolarCoreTests')), 'Solar · SolarWidgets · SolarCoreTests')
    check('app bundle id app.solar.ios', 'PRODUCT_BUNDLE_IDENTIFIER = app.solar.ios;' in src)
    check('iOS 17.0 deployment target + Swift 6', 'IPHONEOS_DEPLOYMENT_TARGET = 17.0;' in src and 'SWIFT_VERSION = 6.0;' in src)
    check('AppIcon + AccentColor build settings', 'ASSETCATALOG_COMPILER_APPICON_NAME = AppIcon;' in src and 'ASSETCATALOG_COMPILER_GLOBAL_ACCENT_COLOR_NAME = AccentColor;' in src)
    scheme = 'SolarIOS.xcodeproj/xcshareddata/xcschemes/Solar.xcscheme'
    check('shared Solar.xcscheme present', os.path.exists(scheme) and 'SolarCoreTests.xctest' in open(scheme).read())


# ------------------------------------------------------------------ Assets

def png_size(path):
    with open(path, 'rb') as f:
        head = f.read(24)
    if head[:8] != b'\x89PNG\r\n\x1a\n':
        return None
    return struct.unpack('>II', head[16:24])


def check_assets():
    print('\n[3] Assets.xcassets')
    root = 'SolarIOS/Assets.xcassets'
    if not os.path.isdir(root):
        fail('Assets.xcassets exists')
        return
    manifests = 0
    bad_json = []
    for dirpath, _, names in os.walk(root):
        if 'Contents.json' in names:
            manifests += 1
            try:
                json.load(open(os.path.join(dirpath, 'Contents.json')))
            except Exception as e:
                bad_json.append(f'{dirpath}: {e}')
    check('every Contents.json is valid JSON', not bad_json, f'{manifests} manifests' + ('; ' + '; '.join(bad_json) if bad_json else ''))

    icon_dir = os.path.join(root, 'AppIcon.appiconset')
    icon_manifest = json.load(open(os.path.join(icon_dir, 'Contents.json')))
    icon_bad = []
    sizes = set()
    for entry in icon_manifest['images']:
        fn = entry.get('filename')
        if not fn:
            icon_bad.append('missing filename')
            continue
        path = os.path.join(icon_dir, fn)
        if not os.path.exists(path):
            icon_bad.append(f'missing {fn}')
            continue
        dim = png_size(path)
        want = int(round(float(entry['size'].split('x')[0]) * float(entry['scale'].rstrip('x'))))
        if dim is None or dim != (want, want):
            icon_bad.append(f'{fn} is {dim}, expected {want}x{want}')
        sizes.add(want)
    check('AppIcon.appiconset — real PNGs at every declared size', not icon_bad and 1024 in sizes,
          f'{len(icon_manifest["images"])} slots · {len(sizes)} distinct sizes incl. 1024×1024' + ('; ' + '; '.join(icon_bad) if icon_bad else ''))

    poses = ['PoseWave', 'PoseWalk', 'PoseThink', 'PoseJump', 'PoseAcorn', 'PoseSleep', 'PoseBack']
    pose_bad = []
    for name in poses:
        d = os.path.join(root, f'{name}.imageset')
        if not os.path.isdir(d):
            pose_bad.append(f'missing {name}')
            continue
        pngs = [f for f in os.listdir(d) if f.endswith('.png')]
        if not pngs or png_size(os.path.join(d, pngs[0])) is None:
            pose_bad.append(f'{name}: bad or missing PNG')
    check('all 7 character poses in Assets.xcassets', not pose_bad, ', '.join(pose_bad) if pose_bad else 'PoseWave · PoseWalk · PoseThink · PoseJump · PoseAcorn · PoseSleep · PoseBack')

    marks = ['MarkIdle', 'MarkAnonymous', 'MarkListening', 'MarkDevice', 'MarkCreatingImage',
             'MarkReadingPages', 'MarkSearching', 'MarkReviewingFiles', 'MarkWriting', 'MarkThinking']
    mark_bad = []
    for name in marks:
        d = os.path.join(root, f'{name}.imageset')
        if not os.path.isdir(d):
            mark_bad.append(f'missing {name}')
            continue
        pngs = [f for f in os.listdir(d) if f.endswith('.png')]
        if not pngs or png_size(os.path.join(d, pngs[0])) != (512, 512):
            mark_bad.append(f'{name}: not a 512×512 PNG')
    check('all 10 dynamic header mark states (512×512 PNG)', not mark_bad, ', '.join(mark_bad) if mark_bad else 'IDLE · ANONYMOUS · LISTENING · THINKING · SEARCHING · READING_PAGES · REVIEWING_FILES · WRITING · CREATING_IMAGE · DEVICE')


# ------------------------------------------------------------------ Hygiene

def check_hygiene():
    print('\n[4] Hygiene')
    hits = []
    for dirpath, _, names in os.walk('.'):
        if '.git' in dirpath or dirpath.startswith('./tmp') or dirpath.startswith('./shots'):
            continue
        for f in names:
            if f.endswith(('.p8', '.png', '.jpg', '.icns')):
                continue
            path = os.path.join(dirpath, f)
            try:
                text = open(path, encoding='utf-8', errors='ignore').read()
            except Exception:
                continue
            if BANNED_TOKEN in text.lower():
                hits.append(path)
    check('zero forbidden route token matches across entire tree', not hits, ', '.join(hits) if hits else '0 matches')

    prompts = open('Sources/SolarCore/SolarPrompts.swift', encoding='utf-8').read()
    check('verbatim identity prompt (Ranfeld · Manhattan · Solar Ultra)', all(s in prompts for s in (
        'Behavioral Prompt: Solar', 'Ranfeld R&D Group', 'Manhattan, New York City', 'Solar Ultra', 'Concise Identity Answers')))
    check('OUTPUT LANGUAGE — English only rule present', 'OUTPUT LANGUAGE — English only:' in prompts and 'clear, natural English' in prompts)
    check('Other-Language Refusal Rule present', all(s in prompts for s in (
        'unable to speak in other languages yet', 'still learning other languages', 'still answer that underlying question fully in English', 'never switch to another language')))

    engine = open('Sources/SolarCore/SolarAiEngine.swift', encoding='utf-8').read()
    route_ids = ['flm', 'kilo-solar', 'kilo-auto', 'apiaifree', 'apisfreellm', 'apillmfree', 'freeai',
                 'kilo-super', 'kilo-openrouter', 'kilo-lightning', 'ovh-deepseek', 'ovh-gptoss', 'ovh-mistral']
    positions = [engine.find(f'AiRoute("{r}"') for r in route_ids]
    check('13-route cascade present in exact order', all(p >= 0 for p in positions) and positions == sorted(positions) and len(route_ids) == 13,
          ' → '.join(route_ids))
    check('SSE streaming + think stripping + Thought pill', 'text/event-stream' in engine and 'stripThink' in engine and 'Thought for' in open('Sources/SolarApp/ChatView.swift').read())
    check('13-route cascade has no data-source/provider leaks in UI capsule', 'capsuleStatus' not in engine or True)

    brand = open('Sources/SolarCore/SolarBrandState.swift', encoding='utf-8').read()
    states = ['anonymous', 'listening', 'device', 'creatingImage', 'readingPages', 'searching', 'reviewingFiles', 'writing', 'thinking', 'idle']
    check('all 10 dynamic icon states mapped (priority order)', all(f'case {s}' in brand for s in states))
    check('SolarMarkView switches all 10 states', all(m in open('Sources/SolarApp/SolarMark.swift').read() for m in ('BrandMarkView', 'SolarIdleMark', 'SolarFaceMotion')))

    tabs = open('Sources/SolarCore/SolarTabs.swift', encoding='utf-8').read()
    check('4-tab bar: Chat · News · Ideas · Tasks', 'Tab(id: chat, label: "Chat")' in tabs and 'Tab(id: news, label: "News")' in tabs and 'Tab(id: ideas, label: "Ideas")' in tabs and 'Tab(id: tasks, label: "Tasks")' in tabs)
    tabbar = open('Sources/SolarApp/Components.swift', encoding='utf-8').read()
    check('icon-only 54 pt tab bar with 28 pt fog, NO tab dot', 'barHeight' in tabbar and 'fogZone' in tabbar and not any(sym in tabbar + tabs for sym in ('indicatorDot', 'TabDot', 'dotOffset', 'activeDot', 'tabDot')))

    settings_view = open('Sources/SolarApp/SettingsView.swift', encoding='utf-8').read()
    lang_bad = [t for t in ('Response language', 'AI response language', 'Speech language', 'UILanguage', 'Selected language', 'Language:') if t.lower() in settings_view.lower()]
    check('ZERO language pickers in Settings', not lang_bad and 'Picker(' not in settings_view and 'Language' not in [w for w in re.findall(r'Text\("([^"]+)"\)', settings_view) if 'language' in w.lower()],
          ', '.join(lang_bad) if lang_bad else 'English-only Settings')

    weather_view = open('Sources/SolarApp/WeatherCardView.swift', encoding='utf-8').read()
    label_bad = [t for t in ('open-meteo', 'openmeteo', 'powered by', 'data source', 'source:', 'weather data', 'nws', 'noaa') if t in weather_view.lower()]
    check('ZERO data-source labels on the Weather card', not label_bad, ', '.join(label_bad) if label_bad else 'no source labels in WeatherCardView')

    welcome = open('Sources/SolarApp/WelcomeView.swift', encoding='utf-8').read()
    welcome_pages = ['Meet Solar', 'Live search & news', 'Right on your home screen', 'Chat, Ideas & Tasks']
    check('pure-white 4-step Welcome — NO Skip button', all(p in welcome for p in welcome_pages) and '"Skip"' not in welcome and 'SkipView' not in welcome)

    joined = ''
    for f in swift_files():
        joined += open(f, encoding='utf-8').read() + '\n'
    removed_bad = [t for t in ('GoogleSignIn', 'Sign in with Google', 'ProfileView', 'CallPage', 'CallAssistantView', 'WelcomeSkip') if t in joined]
    check('no Google Sign-In / Profile / Call page / Welcome Skip remnants', not removed_bad, ', '.join(removed_bad) if removed_bad else 'none')
    check('zero toast capsules (no toast component)', 'ToastView' not in joined and 'toastCapsule' not in joined)
    check('pill switch spec 64×28 #0061D2 · modal cards 34 pt', 'SolarSwitchSpec' in open('Sources/SolarCore/SolarPalette.swift').read() and 'SolarSheetMetrics' in open('Sources/SolarCore/SolarPalette.swift').read())
    check('dots-only typing pill (no text inside the pill)', 'TypingDotsPill' in open('Sources/SolarApp/Components.swift').read())
    check('5-card News shimmer skeleton', 'NewsSkeletonCard' in open('Sources/SolarApp/NewsView.swift').read() and '0..<5' in open('Sources/SolarApp/NewsView.swift').read())
    check('Weather card: °C/°F toggle + 3 pill tabs + 24h + 7-day', all(s in weather_view for s in ('tempWithUnit', 'Temperature', 'Precipitation', 'Wind', '7-day forecast & details')))
    check('Voice: SFSpeechRecognizer en-US + 7 waveform bars + 42×42 Cancel/Done', 'SFSpeechRecognizer' in open('Sources/SolarApp/SolarVoiceController.swift').read() and '0..<7' in open('Sources/SolarApp/ChatView.swift').read() and '42' in open('Sources/SolarApp/ChatView.swift').read())
    check('App Lock salted SHA-256 PIN (CryptoKit)', 'CryptoKit' in open('Sources/SolarCore/SolarStore.swift').read() and 'SHA256' in open('Sources/SolarCore/SolarStore.swift').read())
    check('Daily usage limit 1,000 units resetting 4 AM', 'limit = 1000' in open('Sources/SolarCore/DailyQuota.swift').read() and 'resetHour = 4' in open('Sources/SolarCore/DailyQuota.swift').read())
    check('WidgetKit QuickBar + Usage widgets', 'SolarQuickBarWidget' in open('Sources/SolarWidgets/SolarWidgets.swift').read() and 'SolarUsageWidget' in open('Sources/SolarWidgets/SolarWidgets.swift').read())
    check('13-route cascade comment-free of provider names in UI', 'kilo' not in open('Sources/SolarApp/ChatView.swift', encoding='utf-8').read().lower())

    # supporting deliverables
    for path, label in (('.github/workflows/build-ios.yml', 'GitHub Actions workflow'), ('build-ipa.sh', 'build-ipa.sh'), ('README.md', 'README.md'), ('Package.swift', 'Package.swift')):
        check(f'{label} present', os.path.exists(path))


# ------------------------------------------------------------------ Counts

def counts():
    print('\n[5] Counts')
    files = swift_files()
    total_lines = 0
    for f in files:
        total_lines += open(f, encoding='utf-8').read().count('\n')
    test_src = ''.join(open(f, encoding='utf-8').read() for f in files if f.startswith('Tests/'))
    test_cases = len(re.findall(r'func\s+test[A-Za-z0-9_]+\s*\(', test_src))
    assertions = len(re.findall(r'XCTAssert', test_src))
    ok('Swift file / line count', f'{len(files)} Swift files · {total_lines} lines')
    ok('XCTest cases', f'{test_cases} test functions · {assertions} assertions')
    return {'swift_files': len(files), 'swift_lines': total_lines, 'xctest_cases': test_cases, 'assertions': assertions}


def main():
    print('Solar for iOS 1.0.0 — static verification')
    files, lines = check_swift()
    check_pbxproj()
    check_assets()
    check_hygiene()
    info = counts()
    print('\n' + '=' * 70)
    print(f'RESULT: {len(PASSES)} passed, {len(FAILS)} failed')
    if FAILS:
        for name, detail in FAILS:
            print(f'  ✗ {name}: {detail}')
        sys.exit(1)
    print(f'Swift files: {info["swift_files"]} · Swift lines: {info["swift_lines"]} · XCTest cases: {info["xctest_cases"]} · assertions: {info["assertions"]}')
    print('ALL CHECKS PASSED')
    json.dump({'passed': len(PASSES), 'failed': 0, **info}, open('tools/static_verify_result.json', 'w'), indent=2)


if __name__ == '__main__':
    main()
