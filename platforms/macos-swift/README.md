# Solar for macOS 6.0.0 — Native Swift 6 + SwiftUI + AppKit + Liquid Glass

The complete native macOS 26 (`Tahoe`) **Liquid Glass** project for **Solar for macOS 6.0.0** — a full
feature-for-feature port of Solar for Windows 6.0.0 to Swift 6, SwiftUI and AppKit, with a clean
`#available(macOS 26.0, *)` fallback path for macOS 15 (Sequoia).

- **Bundle ID:** `com.ranfeld.solar.mac`
- **Version:** 6.0.0 (Build 1) · **Powered by Solar Ultra** · Ranfeld R&D Group
- **Deployment target:** macOS 15.0+ · Liquid Glass active on macOS 26.0+
- **Swift:** 6.0 (`SWIFT_VERSION = 6.0`, `SWIFT_STRICT_CONCURRENCY = complete`)
- **Architecture blueprint:** [`solar-macos-architecture.png`](solar-macos-architecture.png)
  (architecture & layout blueprint — **not** a macOS screenshot)

---

## Quick start

### 1. Open in Xcode 26 (macOS 26 Tahoe) and press Run

```bash
open SolarMac.xcodeproj
# choose the "Solar" scheme and a "My Mac" destination, then press ⌘R
```

### 2. Build the universal DMG from Terminal

```bash
chmod +x build-dmg.sh
./build-dmg.sh
# → dist/Solar-6.0.0.dmg   (arm64 + x86_64 universal, ad-hoc signed, drag-to-Applications)
```

### 3. Or let GitHub Actions build it

Push the repository to GitHub and run **Actions → Build Solar for macOS 6.0.0** (also runs on push and
`workflow_dispatch`). The `macos-26` runner runs `swift test`, then `./build-dmg.sh`, and uploads the
`Solar-6.0.0.dmg` (and `Solar-6.0.0-app.zip`) artifacts.

### Swift Package Manager

```bash
swift build        # SolarCore library + Solar executable
swift test         # 20 XCTest cases in SolarCoreTests
```

The Xcode project is the full app build (it bundles `Assets.xcassets`, `Info.plist` and
`Solar.entitlements`); `Package.swift` is for CI tests and command-line development.

---

## Honest status

| Area | Status | Evidence |
|---|---|---|
| Swift source project (39 files · 17,249 lines) | **Created & statically verified** | `tools/static_verify.py` → all checks passed |
| Delimiter balance (`()`, `[]`, `{}` incl. strings/interpolation/comments) | **Verified** | 0 problems across 39 `.swift` files |
| Banned markers (`TODO` `FIXME` `mock` `demo` `stub` `placeholder`) | **None** (only the verbatim prompt phrase "placeholder markers" in `SolarPrompts.swift`) | Verifier output |
| Framework imports vs. APIs used | **Verified** | SwiftUI · AppKit · WebKit · Charts · AVFoundation · PDFKit · UniformTypeIdentifiers · CryptoKit · CommonCrypto · Security · ImageIO |
| Duplicate top-level types / undeclared project symbols / stale static members | **Verified** | 206 top-level types, no duplicates; symbol & member cross-check clean |
| `Info.plist` · `Solar.entitlements` · 3 × `Contents.json` | **Parsed OK** | `plistlib` / `json.load` / `xml.etree` |
| `project.pbxproj` + `Solar.xcscheme` | **Validated** | 101 GUIDs all defined & terminated, all 38 app sources referenced, required build settings present |
| `.github/workflows/build-macos.yml` | **YAML parsed OK** | `yaml.safe_load` |
| `AppIcon.appiconset` | **10 PNGs present** | 16/32/128/256/512 px @1x+@2x (to 1024 px) generated from the Solar app icon |
| Xcode 26 compile / `.app` run / `.dmg` | **NOT done here** | This workspace is a Linux x86_64 sandbox with no `swift`, `swiftc`, `xcodebuild` or macOS SDK. Compile, sign and run with Xcode 26 on macOS 26 (`⌘R`, `./build-dmg.sh`, or GitHub Actions) |

> Nothing in this package claims to be a compiled binary. The source is complete and idiomatic; the
> first compile happens on a Mac with Xcode 26 (see the workflow) — small SDK-level fixes, if any,
> belong to that pass.

---

## Project layout

```
solar-macos/
├── SolarMac.xcodeproj/                 # Xcode 26 project (target "Solar", scheme "Solar")
│   ├── project.pbxproj                 # 38 sources, Assets.xcassets, Info.plist, entitlements
│   └── xcshareddata/xcschemes/Solar.xcscheme
├── SolarMac/
│   ├── Info.plist                      # Solar 6.0.0 · com.ranfeld.solar.mac · ATS · folder usage strings
│   ├── Solar.entitlements              # Sandbox off · network client · user-selected & Downloads read/write
│   └── Assets.xcassets/
│       ├── AppIcon.appiconset/         # 10 real Solar icon PNGs + Contents.json
│       └── AccentColor.colorset/       # #FF6D4D coral
├── Package.swift                       # swift-tools-version 6.0 · SolarCore · Solar · SolarCoreTests
├── Sources/
│   ├── SolarCore/   (24 Swift files · 9,405 lines, no UI imports)
│   │   ├── Models.swift · SolarPalette.swift · SolarPrompts.swift · TextUtil.swift
│   │   ├── AiEngine.swift · CodingEngine.swift · ZipWriter.swift · MarketEngine.swift
│   │   ├── WeatherEngine.swift · Pchip.swift · NewsEngine.swift · NewsCatalog.swift
│   │   ├── SearchEngine.swift · SearchBrain.swift · ImageEngine.swift · SolarStore.swift
│   │   ├── AppLock.swift · MemoryService.swift · ConnectorsData.swift · IdeasData.swift
│   │   ├── BrowserControlService.swift · AgentEngine.swift · DeviceService.swift · MathEval.swift
│   └── SolarApp/    (14 Swift files · 7,337 lines, SwiftUI + AppKit)
│       ├── LiquidGlass.swift            # macOS 26 Liquid Glass design system + macOS 15 fallback
│       ├── SolarMacApp.swift            # @main scenes, windows, menu-bar commands
│       ├── MainView.swift              # 64 pt icon rail, Welcome, Command Palette, App Lock
│       ├── ChatView.swift              # pure white canvas, pills, inline cards, composer
│       ├── ExploreView.swift           # Weather (Swift Charts) → Stocks → FX → News
│       ├── IdeasView.swift · TasksView.swift · HistoryView.swift · SettingsView.swift
│       ├── BrowserWindowView.swift     # native WKWebView multi-tab browser
│       ├── CodingWindowView.swift      # Coding Studio: editor + live preview + console + quick edit
│       ├── MarkdownTextView.swift · VoiceService.swift · AppState.swift
├── Tests/SolarCoreTests/SolarCoreTests.swift   # 20 XCTest cases (507 lines)
├── tools/
│   ├── static_verify.py                # the off-device verification pass (run: python3 tools/static_verify.py)
│   ├── generate_pbxproj.py             # regenerates project.pbxproj + scheme
│   └── make_architecture_png.py        # renders the architecture blueprint PNG
├── .github/workflows/build-macos.yml   # macos-26 CI → swift test → Solar-6.0.0.dmg artifact
├── build-dmg.sh                        # universal Release → Solar.app → ad-hoc sign → Solar-6.0.0.dmg
├── solar-macos-architecture.png        # blueprint diagram (not a screenshot)
└── README.md
```

---

## What's inside (parity with Solar for Windows 6.0.0)

### AI Brain — `AiEngine.swift`
- Exact 9-route live-verified cascade (2026-12-28 probe):
  1. `kilo-solar` — `upstage/solar-mini-4-5-free`
  2. `kilo-openrouter` — `openrouter/free`
  3. `kilo-auto` — `kilo-auto/free`
  4. `kilo-super` — `nvidia/nemotron-3.5-super-vl:free`
  5. `kilo-lightning` — `nvidia/nemotron-3.5-lightning:free`
  6. `ovh-deepseek` — `DeepSeek-V4.1-Flash-1017`
  7. `ovh-gptoss` — `gpt-oss-120b`
  8. `ovh-mistral` — `Mistral-Small-3.2-24B-Instruct-2506`
  9. `pollinations` — `openai`
- 3,000 standard / 8,192 coding tokens, 90 s coding timeout, retry with backoff, per-route health
  cooldowns, multi-turn context, SSE streaming, vision endpoints (`qwen3-vl-30b-a3b`, `Qwen3.8-27B`,
  `nemotron3-omni-30b`, `Qwen2.5-VL-72B-Instruct`, `openrouter/free` ×2), truthful error + **Retry**
  state (zero fake refusals). Offline fast-path: identity, greetings, math, time/date.

### Prompts — `SolarPrompts.swift`
`identityPrompt` · `executionPrompt` · `providerShield` · `crispAnswerPrompt` · `capabilitiesPrompt`
(built-in tools & abilities) · `codingPrompt` (`<<<TITLE>>>` / `<<<SUMMARY>>>` /
`<<<FILE:name>>>…<<<END>>>` multi-file contract) — verbatim 6.0.0 text.

### Coding Studio — `CodingEngine.swift` + `CodingWindowView.swift`
Intent detection · `Task.detached` multi-file parser (FILE markers, JSON map, fenced blocks, raw HTML) ·
HTML/JSON/JS/CSS bracket & syntax checks · bundled `_preview/index.html` generator (inlines CSS/JS and
injects the `window.webkit.messageHandlers.solarConsole` bridge) · projects stored in
`~/Library/Application Support/Solar/Projects/{id}` · pure-Swift stored ZIP export · native window with
Explorer (+ New File, rename, delete, unsaved dot), `NSTextView` editor (line numbers, debounced syntax
colors, Find/Replace, Wrap, Font −/+, Format, Undo/Redo, ⌘S), live `WKWebView` preview
(Split | Code | Preview · Desktop | Tablet | Mobile · Auto-Refresh · Open in Solar Browser · JS console
bridge), collapsible Console/Output drawer with checks, AI Quick-Edit glass bar, `.zip` export.

### Live data engines
- **Market** — Yahoo Finance charts: `^GSPC`, `^IXIC`, `^DJI`, `AAPL`, `NVDA`, `BTC-USD` (CoinGecko fallback).
- **FX** — `EURUSD=X`, `GBPUSD=X`, `JPY=X`, `CHF=X`, `CAD=X`, `AUDUSD=X` (inverted), with
  Frankfurter (`api.frankfurter.dev/v1/`) and Open ExchangeRate (`open.er-api.com/v6/latest/USD`)
  fallbacks; honest "unavailable" state — never fake numbers.
- **Weather** — Open-Meteo geocoding, current, 24 h hourly, 7-day, air quality; WMO descriptions;
  PCHIP monotone cubic curves for Swift Charts; °C/°F.
- **News** — 523 curated feeds (6 regions, 8 categories), XMLParser (+ regex fallback), JSON feeds,
  thumbnails, favicons, dedupe cache, reader extraction.
- **SearchBrain / SearchEngine** — intent routing + DuckDuckGo HTML, Bing RSS, Google News RSS,
  Wikipedia, HN Algolia → `SourceLink[]` for the Sources pill.
- **ImageEngine** — HF Gradio Z-Image-Turbo / FLUX.1-schnell → OVH SDXL → Pollinations → Raphael →
  Nebula cascade, ≥ 512 px validation, cooldowns.
- **AgentEngine** — 9 macOS tools (tasks, memory, live device diagnostics via
  `pmset`/`vm_stat`/`sysctl`/`df`/route, launch apps/folders/System Settings, clipboard, files,
  browser, web search, image generation) with Allow | Ask | Off gates and the Allow once / Deny card.
- **BrowserControlService** — HTTPS enforcement, allowlist/blocklist, `Allow | Ask | Off` for Open
  links · Read content · Click & fill · Downloads, Safe browsing heuristic, activity log, clear data.

### Persistence — `SolarStore.swift`
`~/Library/Application Support/Solar/solar-data.json` · schema v6 migration (all Chat modes ON by
default: Agent, Web search, Browser control + 9 Agent tool permissions = Allow) · PIN lock
(PBKDF2-HMAC-SHA256, 12,000 iterations, CryptoKit/CommonCrypto, random salt) · 43 connectors ·
36 idea cards · JSON backup/restore.

### Liquid Glass design system — `LiquidGlass.swift`
| API | Where |
|---|---|
| `.glassEffect(.regular.tint(…).interactive(), in: shape)` | `solarGlass(in:interactive:tint:)` on macOS 26 — glass pills, omnibox, buttons, ⌘K palette, Quick-Edit bar |
| `GlassEffectContainer(spacing:)` | `SolarGlassContainer` wrapper |
| `.buttonStyle(.glass)` / `.buttonStyle(.glassProminent)` | `SolarGlassButtonStyle` / `SolarProminentGlassButtonStyle` |
| `.scrollEdgeEffectStyle(.soft, for: .top)` | `.solarScrollEdgeFog()` on Explore, Ideas, Tasks, History, Settings |
| `NSGlassEffectView` (via `NSClassFromString`, availability-guarded) | `SolarGlassBackdrop` AppKit bridge |
| macOS 15 fallback | `.ultraThinMaterial` + 0.5 pt hairline stroke (`solarGlass`), tinted capsule/prominent button styles |

Exact palette: Light `#FFFFFF` canvas · `#B7DEFB` user pill · `#F4F5F7` AI card · `#EBEEF2` Sources
pill · `#FF6D4D` coral accent · `#0061D2` switch ON; Dark `#0B0B0D`/`#0C0C0E` canvas · `#1E3A5F` user
pill · `#1B1B1F` AI card · `#232328` Sources pill. `SolarSwitch` is exactly `64 × 28`.

### Windows & navigation
- **Solar** main window (1060×700, min 760×520, hidden title bar): flush 64 pt icon rail (no fog),
  "Solar" label, 7 SF Symbols (New chat · Chat · Explore · Ideas · Tasks · History · Settings),
  ⌘K Command Palette, 4-step Welcome, 1.4 s LaunchLogo, App Lock screen.
- **Solar Browser** window (1120×740): multi-tab `WKWebView`, Private tabs (`nonPersistent` data
  store), smart omnibox + autocomplete popover, SSL security popover, bookmarks bar, History &
  Downloads sidebars, Find-in-Page, Zoom, Print (`NSPrintOperation`), Web Inspector
  (`isInspectable = true`), Start Page, `WKDownloadDelegate` → `~/Downloads/Solar`.
- **Solar Coding Studio** window (1280×800): full IDE described above.

---

## Static verification

```bash
python3 tools/static_verify.py
# Solar for macOS 6.0.0 — static verification
#   Swift files: 39 (24 SolarCore · 14 SolarApp · 1 Tests)
#   Swift lines: 17249 (9405 SolarCore · 7337 SolarApp · 507 Tests)
#   Top-level types declared: 206
#   JSON files parsed: 3 · plists: 2 · YAML workflows: 1 · pbxproj GUIDs: 101 defined
# ALL CHECKS PASSED — every delimiter balanced, zero banned markers, imports complete, manifests valid.
```

## Building & signing notes

- `build-dmg.sh` builds universal `arm64 + x86_64` Release with `xcodebuild`, verifies with `lipo`,
  ad-hoc signs (`codesign --force --deep --sign -`), stages `Solar.app` + `/Applications` symlink and
  creates `dist/Solar-6.0.0.dmg` with `hdiutil` (UDZO), printing SHA-256.
- For distribution to other Macs without Gatekeeper warnings, replace the ad-hoc identity in
  `build-dmg.sh` / the Xcode target with your **Developer ID Application** certificate and run
  `xcrun notarytool submit … && xcrun stapler staple`. The ad-hoc build opens on the build Mac
  directly; elsewhere right-click → Open.
- App Sandbox is off (direct distribution). The entitlements still declare outbound network,
  user-selected file and Downloads read/write access. Solar does **not** request microphone, camera
  or speech-recognition permissions (Read-Aloud uses `AVSpeechSynthesizer`, matching Windows 6.0.0).
