# Solar for iOS 1.0.0

**Native Swift 6 + SwiftUI iOS app (`app.solar.ios`, iOS 17.0+)** — built as the iPhone/iPad
counterpart of **Solar Android 3.4.7** (chat, live search, Weather Card, Daily News, Ideas,
Tasks, on-device Memory, Voice input + Read aloud, App lock, Daily usage limit, In-App Browser,
WidgetKit widgets). Flat, borderless, gray surfaces with the coral `#FF6D4D` accent, an
icon-only 4-tab bottom bar, floating 34 pt modal cards, 64×28 pill switches, the Solar character
with its 10 dynamic header states and 7 poses, and an English-only interface with the latest
language rule.

> **Environment note.** This source archive was produced and verified in a Linux sandbox that
> has no Xcode / `swiftc` / iOS SDK. Everything here is checked by `tools/static_verify.py`
> (Swift syntax balance, valid imports, pbxproj IDs and file references, real PNG dimensions,
> hygiene rules, counts) and by an Android-parity audit — the first real compile happens in
> Xcode 16/26 or in the bundled GitHub Actions workflow. If the compiler points at a small
> Swift 6 strictness issue, it is a one-line fix; nothing is stubbed or mocked.

---

## 1. Open & run (Xcode 16 or Xcode 26, macOS)

1. Double-click **`SolarIOS.xcodeproj`**.
2. Select the **Solar** scheme → your iPhone (or an iOS 17+ simulator: iPhone 16).
3. In *Signing & Capabilities* pick your Apple Team (the bundle id is `app.solar.ios`; change
   it if you prefer your own reverse-DNS id).
4. Press **⌘R**. First launch shows the pure-white 4-step Welcome → Get started → Chat.

The App Group `group.app.solar.ios` is declared for the **SolarWidgets** extension (QuickBar
4×1 and Daily usage widgets). With a free Personal Team, App Groups may need to be enabled for
both targets in Signing & Capabilities; the app itself runs fine without the widget extension.

### Build from the command line

```bash
./build-ipa.sh simulator      # build + install + launch on a booted iOS Simulator
./build-ipa.sh adhoc          # → Solar-iOS-1.0.0-unsigned.ipa (Sideloadly / AltStore)
DEVELOPMENT_TEAM=ABCDE12345 ./build-ipa.sh archive   # signed archive → TestFlight / App Store Connect
./build-ipa.sh test           # swift test (SolarCoreTests)
./build-ipa.sh clean
```

### GitHub Actions → `.ipa` artifact (no Mac needed)

`.github/workflows/build-ios.yml` runs on **macos-26 (Xcode 26)**:

1. `swift test` — the SolarCoreTests suite (XCTest, ~35 tests).
2. `xcodebuild -project SolarIOS.xcodeproj -scheme Solar -sdk iphoneos -configuration Release`
   with `CODE_SIGNING_ALLOWED=NO` → packages `Payload/Solar.app` into
   **`Solar-iOS-1.0.0-unsigned.ipa`** and uploads it as a build artifact.
3. A simulator build as a second compile check.

Push to `main` (or run the workflow manually) and download the artifact. Install it on an
iPhone with **Sideloadly**, **AltStore/SideStore**, or sign it with your Team and upload via
**Xcode → Organizer → Distribute App → TestFlight / App Store Connect**.

> If the `macos-26` runner label is not yet available on your account, change `runs-on:` to
> `macos-15` (Xcode 16) — the project targets iOS 17 and builds with both toolchains.

### Tests & static verification

```bash
swift test                              # SolarCoreTests (SolarCore compiles on macOS too)
xcodebuild test -project SolarIOS.xcodeproj -scheme Solar -destination 'platform=iOS Simulator,name=iPhone 16'
python3 tools/static_verify.py          # strict static verifier (exit 0 = all checks passed)
```

`tools/gen_icons.py` regenerates `Sources/SolarApp/SolarIconPaths.swift` from the Solar icon
pack, `tools/gen_news_catalog.py` regenerates `Sources/SolarCore/SolarNewsCatalog.swift`, and
`tools/make_assets.py` rebuilds the AppIcon ladder, poses and the 10 mark-state PNGs.

---

## 2. Project layout

```
SolarIOS.xcodeproj/            Xcode project (targets: Solar · SolarWidgets · SolarCoreTests) + shared scheme
SolarIOS/
  Info.plist                   app.solar.ios · iOS 17.0 · solar:// deep links · permission strings
  Solar.entitlements           App Group group.app.solar.ios (widgets)
  SolarWidgets.entitlements    App Group proof for the widget extension
  SolarWidgets-Info.plist      WidgetKit extension (com.apple.widgetkit-extension)
  Assets.xcassets/
    AppIcon.appiconset/        full iOS icon ladder 20…1024 px (opaque, rendered from the Solar icon SVG)
    PoseWave/Walk/Think/Jump/Acorn/Sleep/Back   the 7 character poses (transparent PNGs)
    MarkIdle · MarkAnonymous · MarkListening · MarkThinking · MarkSearching ·
    MarkReadingPages · MarkReviewingFiles · MarkWriting · MarkCreatingImage · MarkDevice
                               the 10 dynamic header states (512×512 PNGs of the Solar state art)
    AccentColor                #FF6D4D
Sources/SolarCore/             engines & data — Foundation + Apple frameworks, no UI
  SolarPalette.swift           exact Android 3.4.7 tokens: #F0F0F0 / #0A0A0C, #FFFFFF / #1B1B1F,
                               #B9E0FD / #1E3A5F bubbles, coral accent, switch/sheet/tab metrics
  SolarPrompts.swift           verbatim "Behavioral Prompt: Solar" · Execution & Continuity ·
                               OUTPUT LANGUAGE English-only + Other-Language Refusal · sanitizer · reply parser
  SolarAiEngine.swift          the 13-route live cascade (SSE stream + JSON fallback, think stripping,
                               reasoning capture, retry-after + cooldowns, sanitizing)
  SolarSearchEngine.swift      parallel 14-source live fan-out + page reader + grounding + Sources
  SolarVisionEngine.swift      Apple Vision OCR/classify/barcodes/faces + PDFKit + DOCX/XLSX/PPTX/ZIP + cloud cascade
  SolarWeatherEngine.swift     weather intent (EN + FA), WMO labels, °C/°F, Open-Meteo client, grounding
  SolarNewsEngine.swift        8 categories, worldwide fan-out, round-robin merge, dedupe/rank, cache
  SolarNewsCatalog.swift       525 curated feeds · 79 Google News editions (ported from Android 3.4.7)
  SolarStore.swift             JSON persistence, App Lock salted SHA-256 PIN (CryptoKit), exports
  SolarMemory.swift            remember/forget commands, secret scrubbing, BM25-like retrieval
  DailyQuota.swift             1,000 weighted units/day, 4:00 AM window, labels & breakdown
  SolarGreetings.swift         the 26-line rotating greeting pool + anonymous pool
  IdeasCatalog.swift           30 verbatim ideas in 6 sections + pinned favorites
  SolarTabs.swift              4-tab model + visibility rule + Settings page registry
  SolarBrandState.swift        10 header states, strict priority mapping, layer alphas
  SolarModels.swift            conversations, messages, sources, attachments, tasks, settings
  TextUtil.swift               HTML/entities, markdown→speech, link/domain extraction, speech chunking
Sources/SolarApp/              SwiftUI app (@main SolarIOSApp in MainView.swift)
  Theme.swift                  Color(hex:) (incl. Android #AARRGGBB) + palette environment
  SolarIcon.swift / SolarIconPaths.swift   genuine Solar icon pack renderer (Iconify vectors)
  SolarMark.swift              still Solar mark: vector idle face (eyes/mouth only) + 10-state cross-fade
  Components.swift             icon-only 4-tab bar (54 pt, 28 pt fog, no dot), 64×28 pill switch,
                               floating 34 pt modal card, mist scrims, dots-only typing pill
  AppState.swift               chat pipeline (memory · weather · search · vision · attachments · AI · quota)
  MainView.swift               RootView, tab scaffold, overlays, App Lock keypad
  ChatView.swift               header, home (Acorn/Back pose + greetings), message cards, Thought pill,
                               Sources pill/sheet, code blocks, composer, Listening capsule
  MarkdownView.swift           mobile markdown + dark #14141A code cards with Copy ✓
  WeatherCardView.swift        inline Weather Card — zero data-source labels
  NewsView.swift · IdeasView.swift · TasksView.swift · HistoryView.swift
  SettingsView.swift           Daily usage card + grouped cards + Memory/App lock/Data controls/
                               Connectors/Notifications/Browser/Voice/Devices/Archived/Storage/Help/Legal/About
  InAppBrowserView.swift       WKWebView with an unconditional top bar
  SolarVoiceController.swift   SFSpeechRecognizer (en-US) + AVAudioEngine RMS · AVSpeechSynthesizer (en-US)
  WelcomeView.swift            pure-white 4-step welcome (no Skip button)
  WidgetSnapshot.swift         writes the App Group usage snapshot + reloads WidgetKit timelines
Sources/SolarWidgets/          WidgetKit extension: SolarQuickBarWidget (4×1) + SolarUsageWidget (4×2)
Tests/SolarCoreTests/          SolarCoreTests (XCTest)
tools/                         static_verify.py · generate_pbxproj.py · gen_icons.py · gen_news_catalog.py · make_assets.py
.github/workflows/build-ios.yml
build-ipa.sh · Package.swift
```

---

## 3. Android 3.4.7 parity checklist

**Visual system** — Light canvas `#F0F0F0`, dark `#0A0A0C`; `#FFFFFF` / `#1B1B1F` cards;
sky-blue `#B9E0FD` / `#1E3A5F` user bubbles; coral `#FF6D4D` accent; flat borderless surfaces;
icon-only bottom bar (**Chat · News · Ideas · Tasks**, 54 pt, 28 pt fog, **no tab dot**);
floating detached **34 pt** modal cards (10/14/13 margins, 30×3 grabber, 22 %/55 % scrim);
**64×28** pill switches (`#0061D2` / `#66676B`, white 38.5×23.5 thumb, 21 travel, 200 ms);
**zero toast capsules**; dots-only `● ● ●` typing pill; capsule cross-fade; message entrance;
News 5-card shimmer skeleton; in-page poses are still while the home header mark animates only
its eyes and smile.

**Header mark (10 states, strict priority)** — `ANONYMOUS > LISTENING > DEVICE >
CREATING_IMAGE > READING_PAGES > SEARCHING > REVIEWING_FILES > WRITING > THINKING > IDLE`.
The live capsule reads `Solar` → `Thinking…` → `Searching web…` / `Reading pages…` /
`Writing…` / `Listening…` / `Failed`, with the pulsing coral dot only while active.

**Welcome** — pure-white 4-step text flow (Meet Solar · Live search & news · Right on your home
screen · Chat, Ideas & Tasks), 20×8 active dot pill, black pill button `Next  →` /
`Get started`, **no Skip**.

**Chat** — floating chrome (menu circle → full-screen History · mark/capsule · New chat pen
circle); rotating 26-line greeting with the Acorn pose (Back pose in Anonymous mode, whose
messages are never saved); swipe/long-press → Reply, Copy, Delete with quoted chips; collapsible
`Thought for X.Xs` pill; Sources pill card with up to 3 favicons → Sources sheet → In-App
Browser; Copy · Read aloud / Stop · Regenerate under each reply; inline code blocks (dark
`#14141A` + Copy ✓, long blocks collapsed); floating pill composer `+` → sheet (Take photo ·
Upload photo · Attach file) → field → mic / coral send / red stop; Listening capsule with 7
live waveform bars, 42×42 Cancel ×, coral Done ✓; weather questions show the inline Weather Card
(°C | °F toggle, Temperature | Precipitation | Wind pills, 24-hour strip, 7-day forecast &
details incl. AQI) with **zero data-source labels**.

**AI cascade** — 13 live key-free routes in exact order: `flm` → `kilo-solar` → `kilo-auto` →
`apiaifree` → `apisfreellm` → `apillmfree` → `freeai` → `kilo-super` → `kilo-openrouter` →
`kilo-lightning` → `ovh-deepseek` → `ovh-gptoss` → `ovh-mistral`. SSE streaming (JSON
fallback), `<think>` stripping, reasoning captured for the Thought pill, Retry-After / 429 /
402 / 404 / 400 / 403 handling with per-route cooldowns, reasoning-only token boost, last-resort
untried route, provider-name sanitizer so the answer is always Solar Ultra.

**Language rule** — the UI is English-only with ZERO language pickers in Settings. The system
prompt carries the verbatim `OUTPUT LANGUAGE — English only` rule plus the Other-Language
Refusal rule: Solar understands any language and always replies in clear, natural English; if
asked to speak/write/reply/translate in another language it politely explains in English that
it is unable to speak in other languages yet and that its language model is still learning
other languages — and still answers the underlying question in English. Foreign-script user
turns get a `[Reply in clear, natural English only.]` reminder.

**Search** — parallel fan-out to Bing News RSS, Google News RSS, BBC, Wikipedia (EN/FA/AR),
Wikidata, Hacker News (Algolia), Stack Exchange, GitHub, arXiv, PubMed, Spaceflight News and
DuckDuckGo; up to 6 pages read (search hits + up to 6 pasted links, 3,000 chars each) with a
readable-text fallback; 12-source cap → Sources.

**Vision & files** — on-device Apple Vision (`VNRecognizeTextRequest` accurate OCR with
Latin/Persian/Arabic languages, `VNClassifyImageRequest`, `VNDetectBarcodesRequest`,
`VNDetectFaceRectanglesRequest`) fused with a cloud vision cascade; PDFKit page-by-page PDF
text; DOCX / XLSX / PPTX / ODT / EPUB via a pure-Swift ZIP reader (stored + deflate); CSV /
JSON / XML / HTML / SVG / 30+ code formats; attachments share a 14,000-char protected budget.

**News** — 8 categories (Top · World · Tech · Business · Science · Sports · Health · Culture),
525 curated publisher feeds + 79 Google News editions + Bing/Google/Yahoo/GDELT/Spaceflight/HN
sources, worldwide search, round-robin source mixing, dedupe + freshness/tiered per-source
caps, 5 shimmer skeleton cards, favicons and thumbnails, 10-minute cache (served offline).

**Ideas · Tasks · History** — 30 verbatim ideas in 6 sections with pinned favorites and search;
tasks with quick-add, priority, notes, due date, filters, Clear completed; full-screen History
with search, date groups (Today · Yesterday · Previous 7 Days · Older), pin, archive, delete.

**Settings** — Daily usage limit card (used %, % left, “The limit resets every day at 4 AM”,
8 pt pill bar, tap to expand the per-activity breakdown + countdown + `1,000 units/day`);
grouped 22 pt cards; Connectors, Permissions, Notifications, Browser, Voice, Devices, Memory,
App lock (4-digit PIN, salted SHA-256 via CryptoKit), Data controls (ShareLink exports:
backup .json, chats .md, chats .csv, settings .json; Clear all chats; Reset settings),
Archived chats, Storage & data (clear news cache), Help & support, Legal info, About Solar.

**Quota** — 1,000 weighted units/day resetting 4:00 AM local: chat 1 · web 2 · files 3 ·
image 5 · voice 1. Only completed, successful turns are recorded.

**Widgets & shortcuts** — WidgetKit QuickBar (New chat · News · Voice · Photo via
`solar://new-chat|news|voice|photo`) and Daily usage widget; the same deep links work from
Shortcuts/app icons.

---

## 4. Privacy & behaviour notes

* No account, no sign-in, no cloud sync. Chats, tasks, ideas, memories, settings and the
  attachment folder live in the app's Application Support directory; exports never include the
  App Lock PIN hash.
* Permissions (Microphone, Speech Recognition, Photos, Camera, Files) are requested only at the
  moment you use that feature.
* Every network endpoint is HTTPS; there are no cleartext exceptions in Info.plist.
* AI answers come from free public routes that are rate-limited and can change; when every
  route is unreachable Solar shows an honest error instead of inventing a reply.

## 5. What was not verified in the build sandbox

* No Xcode compile/run (Linux sandbox) — the Swift sources passed the static verifier only.
* No on-device run: haptics, SFSpeechRecognizer, Apple Vision, WidgetKit and the App Group
  first-run experience need a real iPhone or simulator.
* Live AI/search/news/weather endpoints were not called from this sandbox run; the request
  URLs, models, headers and parsers follow the live-verified Solar Android 3.4.7 / Solar XR
  1.0.0 implementations.
