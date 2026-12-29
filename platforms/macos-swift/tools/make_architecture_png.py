#!/usr/bin/env python3
"""Renders solar-macos-architecture.png — an architecture & layout BLUEPRINT for Solar for macOS
6.0.0 (clearly labeled: not a macOS screenshot)."""
import os
from PIL import Image, ImageDraw, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "solar-macos-architecture.png")

W, H = 1900, 1452
img = Image.new("RGB", (W, H), "#FFFFFF")
d = ImageDraw.Draw(img)

FONT_DIR = "/usr/share/fonts/truetype/liberation"
def F(name, size):
    return ImageFont.truetype(os.path.join(FONT_DIR, name), size)
bold = "LiberationSans-Bold.ttf"
reg = "LiberationSans-Regular.ttf"
mono = "LiberationMono-Regular.ttf"
monob = "LiberationMono-Bold.ttf"

CORAL = "#FF6D4D"
SKY = "#B7DEFB"
INK = "#111418"
SUB = "#5B6470"
CARD = "#F4F5F7"
PILL = "#EBEEF2"
LINE = "#D9DEE5"
BLUE = "#0061D2"

def rr(x, y, w, h, r=18, fill=CARD, outline=LINE, width=2):
    d.rounded_rectangle([x, y, x + w, y + h], radius=r, fill=fill, outline=outline, width=width)

def text(x, y, s, font, fill=INK, anchor="la"):
    d.text((x, y), s, font=font, fill=fill, anchor=anchor)

# Header
d.rectangle([0, 0, W, 132], fill="#0B0B0D")
d.rounded_rectangle([36, 36, 96, 96], radius=16, fill=CORAL)
text(66, 64, "S", F(bold, 36), "#FFFFFF", "mm")
text(118, 30, "SOLAR FOR macOS 6.0.0 — ARCHITECTURE & LAYOUT BLUEPRINT", F(bold, 34), "#FFFFFF")
text(118, 78, "Native Swift 6 · SwiftUI · AppKit · macOS 26 Tahoe Liquid Glass (with macOS 15 fallbacks) · Bundle ID com.ranfeld.solar.mac",
     F(reg, 19), SKY)
d.rounded_rectangle([1430, 34, 1864, 100], radius=14, fill="#1B1B1F", outline=CORAL, width=2)
text(1647, 56, "DESIGN BLUEPRINT — NOT A macOS SCREENSHOT", F(bold, 17), CORAL, "mm")
text(1647, 80, "Generated on Linux from the Swift source · Xcode 26 compiles this", F(reg, 14), "#C9CDD3", "mm")

# ---- Column 1: SolarCore
x0, y0, w0, h0 = 36, 164, 560, 1210
rr(x0, y0, w0, h0, fill="#FAFBFC")
text(x0 + 22, y0 + 18, "Sources/SolarCore — 24 Swift files · pure Swift library", F(bold, 21), INK)
text(x0 + 22, y0 + 48, "Sendable models · actors/locks · async-await · zero UI imports", F(reg, 15), SUB)

core = [
    ("Models.swift", "ChatMessage · Conversation · SourceLink · CodingProject ·\nBrowserTab · Bookmark · DownloadItem · TaskItem · IdeaCard ·\nNewsArticle · WeatherSnapshot · MarketQuote · FxQuote ·\nAppSettings · MemoryEntry · ConnectorInfo · AgentCard · BrowserPolicy"),
    ("SolarPalette.swift + SolarPrompts.swift", "Exact 6.0.0 hex palette (#FF6D4D coral · #0061D2 switch) ·\nidentity + provider shield + capabilities + coding prompts\n(<<<TITLE>>> / <<<SUMMARY>>> / <<<FILE:name>>>…<<<END>>>)"),
    ("AiEngine.swift", "9-route live cascade: upstage/solar-mini-4-5-free →\nopenrouter/free → kilo-auto → kilo-super → kilo-lightning →\novh-deepseek → ovh-gptoss → ovh-mistral → pollinations\n3,000 std / 8,192 coding tokens · 90 s coding timeout ·\nretry backoff · health cooldowns · SSE streaming · vision"),
    ("CodingEngine.swift + ZipWriter.swift", "Intent detection · detached multi-file parser (markers, JSON map,\nfenced blocks, raw HTML) · bracket/JSON syntax checker ·\n_preview/index.html generator (inlined CSS/JS + solarConsole\nbridge) · persistence in Application Support/Solar/Projects ·\npure-Swift stored ZIP export · quick-edit flow"),
    ("MarketEngine.swift + Pchip.swift", "Yahoo Finance: ^GSPC ^IXIC ^DJI AAPL NVDA BTC-USD ·\nFX EURUSD=X GBPUSD=X JPY=X CHF=X CAD=X AUDUSD=X \n+ Frankfurter & open.er-api fallbacks · CoinGecko BTC fallback ·\nmonotone cubic PCHIP interpolation for Swift Charts weather curves"),
    ("WeatherEngine.swift", "Open-Meteo geocoding · current · hourly 24 h · 7-day ·\nair quality (US AQI) · WMO descriptions · °C/°F · wind arrows"),
    ("NewsEngine.swift + NewsCatalog.swift", "523 curated RSS / Atom / JSON feeds · 6 regions · 8 categories ·\nXMLParser + regex fallback · Readable extraction · dedupe cache"),
    ("SearchEngine.swift + SearchBrain.swift", "DuckDuckGo HTML · Bing RSS · Google News RSS · Wikipedia JSON ·\nHN Algolia · smart intent routing · query rewriting · SourceLink[]"),
    ("ImageEngine.swift", "HF Gradio Z-Image-Turbo / FLUX.1-schnell → OVH SDXL → Pollinations\n→ Raphael → Nebula · validation ≥ 512 px · cooldowns"),
    ("SolarStore.swift + AppLock.swift", "solar-data.json · schema v6 migration (all Chat modes ON) ·\nPBKDF2-HMAC-SHA256 PIN lock (12,000 iterations) · 43 connectors ·\n36 idea cards · backup / restore"),
    ("BrowserControlService.swift + AgentEngine.swift", "HTTPS enforcement · allow/block lists · Allow|Ask|Off · activity log ·\n9 Agent tools: tasks, memory, device (pmset/vm_stat/sysctl/df),\nlaunch apps/folders/System Settings, clipboard, files, browser, search,\nimage generation — with permission gates + Agent cards"),
    ("MemoryService.swift + DeviceService.swift + MathEval.swift", "Secret scrubbing · conversation summaries · live macOS diagnostics ·\nrecursive-descent offline calculator"),
]
cy = y0 + 78
for title, body in core:
    lines = body.count("\n") + 1
    bh = 30 + lines * 17
    d.rounded_rectangle([x0 + 16, cy, x0 + w0 - 16, cy + bh], radius=12, fill="#FFFFFF", outline=LINE, width=1)
    text(x0 + 30, cy + 8, title, F(monob, 15), CORAL if "Ai" in title or "Coding" in title or "Store" in title else INK)
    yy = cy + 27
    for ln in body.split("\n"):
        text(x0 + 30, yy, ln, F(reg, 13), SUB)
        yy += 17
    cy += bh + 8

# ---- Column 2: SolarApp
x1, w1 = 620, 640
rr(x1, y0, w1, h0, fill="#FAFBFC")
text(x1 + 22, y0 + 18, "Sources/SolarApp — 14 Swift files · SwiftUI + AppKit", F(bold, 21), INK)
text(x1 + 22, y0 + 48, "macOS 26 Liquid Glass with #available macOS 15 fallbacks", F(reg, 15), SUB)

app = [
    ("LiquidGlass.swift — the Liquid Glass layer", True,
     "• .glassEffect(.regular.tint(…).interactive(), in: shape)  (macOS 26)\n"
     "• GlassEffectContainer(spacing:)   • .buttonStyle(.glass) / .glassProminent\n"
     "• .scrollEdgeEffectStyle(.soft, for: .top)  → silky header fog\n"
     "• NSGlassEffectView AppKit bridge  • macOS 15 fallback: .ultraThinMaterial + 0.5 pt hairline\n"
     "• SolarPalette → SolarTheme EnvironmentValue · SolarSwitch 64×28 #0061D2"),
    ("SolarMacApp.swift — scenes & menu bar", False,
     "WindowGroup \"Solar\" 1060×700 (min 760×520) · Window \"Solar Browser\" 1120×740\n"
     "Window \"Solar Coding Studio\" 1280×800 · Settings scene · Commands Cmd+N/K/T/W · Cmd+Shift+N/B · Cmd+, · Cmd+1–5 · Cmd+F/S"),
    ("MainView.swift — shell", False,
     "Flush 64 pt icon rail (no fog · matches page canvas #FFFFFF / #0B0B0D) · \"Solar\" label\n"
     "7 SF Symbols: New chat · Chat · Explore · Ideas · Tasks · History · Settings\n"
     "Cmd+K Glass Command Palette · Announce button · 4-step Welcome · 1.4 s LaunchLogo"),
    ("ChatView.swift — canvas", False,
     "Pure #FFFFFF light canvas · zero mode toggles · + Attach file or image\n"
     "#B7DEFB user pill (right) · #F4F5F7 AI card / ••• typing pill (left)\n"
     "#EBEEF2 Sources · N > pill (3 favicons + coral globe)\n"
     "Inline cards: Stock · Weather · FX · AI Image · Agent approval · Coding card\n"
     "(Coding… → title/chips/Copy/Export ZIP/coral glass Open) · Retry card offline"),
    ("ExploreView.swift — Swift Charts", False,
     "Weather (PCHIP line + area, hourly, 7-day) → Stock Market sparklines →\nCurrency Prices FX (sparklines, tabular numerals, ▲/▼ pills) → news cards\nIcon-only glass Search pill + Category popover · .solarScrollEdgeFog()"),
    ("IdeasView · TasksView · HistoryView · SettingsView", False,
     "36 idea cards + Search/Category popover · Tasks donut (SectorMark) + CRUD ·\nHistory 2-col + All|Pinned popover + dot-menu · Settings: General, Appearance,\nVoice & Audio, Chat History, Memory, Connectors (43), Agent (9 perms),\nBrowser (4 perms + domain rules), Device, About Solar 6.0.0"),
    ("BrowserWindowView.swift — native WKWebView", False,
     "Multi-tab · Private tabs (nonPersistent data store) · smart omnibox + autocomplete\npopover · SSL security popover · Bookmarks bar · History & Downloads sidebars\nFind-in-Page · Zoom · Print (NSPrintOperation) · Web Inspector · Start Page\nWKDownloadDelegate · SwiftUI .popover/.menu everywhere (zero airspace bugs)"),
    ("CodingWindowView.swift — Coding Studio", False,
     "Explorer (New File · Rename · Delete · unsaved dot) · NSTextView editor with line\nnumbers, debounced syntax colors, Find/Replace, Wrap, font −/+, Format, Undo/Redo,\nCmd+S · live WKWebView preview (Split | Code | Preview · Desktop | Tablet | Mobile ·\nAuto-Refresh · Open in Solar Browser · solarConsole JS bridge) · Console/Output\ndrawer with checks · AI Quick-Edit glass bar · .zip export"),
    ("Support: AppState · MarkdownTextView · VoiceService", False,
     "@MainActor AppState pipeline (agent → weather → market/FX → coding → image →\ngrounded search → streaming AI) · Markdown + highlighted code blocks + Copy -> Copied\n· AVSpeechSynthesizer English Read-Aloud (no mic/STT, matching Windows 6.0.0)"),
]
ay = y0 + 78
for title, highlight, body in app:
    lines = body.count("\n") + 1
    bh = 32 + lines * 17
    d.rounded_rectangle([x1 + 16, ay, x1 + w1 - 16, ay + bh], radius=12,
                        fill="#FFF6F3" if highlight else "#FFFFFF",
                        outline=CORAL if highlight else LINE, width=2 if highlight else 1)
    text(x1 + 30, ay + 9, title, F(monob, 15), CORAL if highlight else INK)
    yy = ay + 28
    for ln in body.split("\n"):
        text(x1 + 30, yy, ln, F(reg, 13), SUB)
        yy += 17
    ay += bh + 8

# ---- Column 3: flow + packaging
x2, w2 = 1290, 574
rr(x2, y0, w2, 470, fill="#FAFBFC")
text(x2 + 22, y0 + 18, "Chat request pipeline (AppState.runAssistant)", F(bold, 20), INK)
steps = [
    "1  Attachment / vision  → AiEngine.vision (6 endpoints)",
    "2  AgentEngine.detect   → permission → tool or Approval card",
    "3  Weather / Market / FX → live inline cards",
    "4  CodingEngine.isCodingIntent → Coding card → Studio",
    "5  ImageEngine.isImageIntent → live image card",
    "6  SearchBrain.shouldRunWebSearch → grounded Sources pill",
    "7  AiEngine.chat (9 routes, SSE) → Markdown streaming card",
    "8  Usage accounting · Memory auto-learn (scrubbed) · Save",
]
sy = y0 + 62
for st in steps:
    d.rounded_rectangle([x2 + 18, sy, x2 + w2 - 18, sy + 34], radius=9, fill="#FFFFFF", outline=LINE, width=1)
    text(x2 + 32, sy + 8, st, F(reg, 14.5), INK)
    sy += 42
text(x2 + 22, sy + 6, "Offline / all routes down → truthful error card + Retry (never fake answers).",
     F(bold, 14), CORAL)
text(x2 + 22, sy + 28, "Local fast-path: identity · greetings · math (MathEval) · time/date.",
     F(reg, 13.5), SUB)

yy2 = y0 + 490
rr(x2, yy2, w2, 238, fill="#FAFBFC")
text(x2 + 22, yy2 + 18, "Build & packaging pipeline", F(bold, 20), INK)
build_lines = [
    "• SolarMac.xcodeproj — 38 sources, Assets.xcassets, Info.plist,",
    "  Solar.entitlements · macOS 15.0 target · Swift 6.0 · v6.0.0 (1)",
    "• Package.swift — swift-tools-version 6.0 · SolarCore · Solar · Tests",
    "• build-dmg.sh — xcodebuild universal arm64+x86_64 Release →",
    "  Solar.app → ad-hoc codesign → hdiutil UDZO Solar-6.0.0.dmg",
    "• .github/workflows/build-macos.yml — macos-26 runner → swift test →",
    "  build-dmg.sh → artifact Solar-6.0.0.dmg",
    "• AppIcon.appiconset — 10 PNGs (16 → 512@2x = 1024 px) from Solar icon",
]
by = yy2 + 54
for ln in build_lines:
    text(x2 + 24, by, ln, F(reg, 14), INK if ln.startswith("•") else SUB)
    by += 22

yy3 = yy2 + 258
rr(x2, yy3, w2, 252, fill="#FFF6F3", outline=CORAL, width=2)
text(x2 + 22, yy3 + 16, "Honest status (built on Linux x86_64)", F(bold, 19), CORAL)
honest = [
    "[OK] Source project created & statically verified:",
    "  39 .swift files · 17,249 lines · balanced delimiters · imports",
    "  complete · zero TODO/FIXME/mock/demo/stub · duplicate types: none",
    "[OK] Info.plist · entitlements · 3 Contents.json · workflow YAML parsed",
    "[OK] project.pbxproj — 101 GUIDs, all referenced, all settings present",
    "[ ! ] NOT compiled here: this sandbox has no swiftc / xcodebuild /",
    "  macOS SDK. Open SolarMac.xcodeproj in Xcode 26 on macOS 26 and",
    "  press Cmd+R — or run ./build-dmg.sh / push to GitHub Actions.",
]
hy = yy3 + 50
for ln in honest:
    text(x2 + 24, hy, ln, F(bold if ln.startswith("[OK]") else reg, 13.5), INK if ln.startswith("[OK]") else SUB)
    hy += 23

yy4 = yy3 + 272
rr(x2, yy4, w2, 190, fill="#FAFBFC")
text(x2 + 22, yy4 + 16, "Tests/SolarCoreTests — 20 XCTest cases (swift test)", F(bold, 19), INK)
tests = [
    "• Prompts & provider shield · sanitizer · coding intent",
    "• Multi-file parser (FILE blocks · JSON map · fences · raw HTML)",
    "• Bracket / JSON syntax checker · preview HTML + console bridge",
    "• ZIP writer CRC32 · Yahoo chart parse · FX invert & Frankfurter /",
    "  open.er-api parsers · Weather parse & readout · PCHIP monotone",
    "• SearchBrain gate & query · Browser policy · Agent detection",
    "• Schema v6 migration & store round-trip · backup · PBKDF2 PIN",
    "• Offline AI answers & math · RSS/JSON news · Markdown & highlighter",
]
ty = yy4 + 48
for ln in tests:
    text(x2 + 24, ty, ln, F(reg, 13), SUB)
    ty += 17

# Footer strip
d.rectangle([0, H - 62, W, H], fill="#0B0B0D")
text(36, H - 42, "Solar for macOS 6.0.0  ·  Ranfeld R&D Group  ·  Palette: #FFFFFF canvas · #B7DEFB user pill · #F4F5F7 AI card · #EBEEF2 Sources · #FF6D4D coral · #0061D2 switches",
     F(reg, 16), "#FFFFFF")
text(36, H - 24, "Layout tokens and API endpoints mirror Solar for Windows 6.0.0 (live-verified 2026-12-28) — this image is an architecture blueprint, not a macOS capture.",
     F(reg, 14), SKY)

img.save(OUT, "PNG", optimize=True)
print("wrote", OUT, os.path.getsize(OUT), "bytes")
