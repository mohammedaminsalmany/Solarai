# Solar Web 7.1.0

**Solar Web 7.1.0** is the browser version of Solar — a real, working, installable
**Progressive Web App (PWA)** with zero backend. It runs in any modern browser and
looks and behaves like Solar on every screen size:

- **Desktop (≥ 900 px)** — matches **Solar for Windows 6.1.0**: the 64 px flush sidebar rail,
  `Solar` wordmark above the rail, icon-only Anonymous toggle, pure-white Chat canvas with
  `#B7DEFB` user bubbles and `#F4F5F7` answer cards, `Sources · N >` pills with a floating
  Sources drawer, the `+` / coral
  `Send → Stop` composer, Explore (Live Weather → Stock Market → Currency Prices → news),
  Ideas (36 cards · 7 categories), Tasks (donut + breakdown bar), History (2-column cards),
  Settings (vertical category list + 64×28 pill switches) and Coding Studio.
- **Mobile (< 900 px)** — **exactly matches Solar for Android 3.4.7**: #F0F0F0 canvas, white
  24 px answer cards and sky-blue #B9E0FD user bubbles, icon-only 54 px bottom bar
  **Chat · News · Ideas · Tasks** with a 28 dp fog fade, black/white active icon (no dot),
  floating Chat header (48 dp menu circle · still Solar mark + Thinking… / Searching web… /
  Reading pages… / Writing… capsule · New chat pen), 32 px composer with 44 dp +, mic and
  40 dp coral send circle, an Android **News** tab (8 category chips, worldwide search,
  5 shimmer skeleton cards, publisher-favicon article cards with Ask Solar / Read in Solar),
  the **Ideas** catalog (Pinned + six sectioned lists), the **Tasks** screen (counter pill,
  priority/due pills, All·Active·Done, Ask Solar, Clear completed), Android grouped
  **Settings** cards with 64×28 #0061D2 pill switches and a Daily usage limit card, the
  full-screen History overlay (Search/Close, Settings circle + blue Chat pill), floating
  34 px modals and the 4-step pure-white Android Welcome onboarding (no Skip).

## What changed in 7.1.0

- **Other-language requests: a polite English refusal.** When the user asks Solar to speak, write, reply or
  translate the conversation into any language other than English ("Speak in Persian", "Reply in Spanish",
  "Talk to me in French", "به فارسی جواب بده", "Habla en español" …), Solar answers **in English** that it is
  **unable to speak in other languages yet** and that **its language model is still learning other languages**
  — it never switches languages — and if the request also contains a question, Solar still answers that
  underlying question fully in English. `prompts.js` adds an explicit `OTHER-LANGUAGE REQUESTS` block to
  `LANGUAGE_RULE` (and the Identity prompt's Language bullet), and `ai.js`'s final `OUTPUT LANGUAGE — English only`
  directive (after any grounding context) carries the same rule verbatim. Solar still understands and answers
  questions written in any language, always in clear, natural English, and never names a vendor or other model.
- **Kept intact from 7.0.0 (all green):** English-only UI always `lang="en" dir="ltr"` with zero locale detection,
  zero third-party IP geolocation and zero language pickers; universal file recognition; motion-logo splash; 1200×630
  `og-image.png`; vertically centred cards; dots-only pill; Android 3.4.7 animations; mobile inline code /
  desktop Coding Studio; zero toast capsules; 10 dynamic header icons; 19-engine web search; zero data-source
  labels; ordered lists 1–5; zero third-party image-vendor references.
- **Polish:** version 7.1.0 everywhere — manifest, index meta, `sw.js` cache `solar-web-7.1.0-shell-v1`,
  About Solar, localStorage key `solar-web-7.1.0` (migrates 7.0.0 → 6.1.0 data), backup filename
  `solar-backup-7.1.0.json`, single-file `dist/Solar-Web-7.1.0.html` and `Solar-Web-7.1.0.zip`.

## What changed in 7.0.0

- **English-only interface — always `lang="en" dir="ltr"`.** The entire UI now renders in English on every
  browser locale, timezone and device: `fa-IR` / `Asia/Tehran`, `ar-SA` / `Asia/Riyadh`, `ja-JP` /
  `Asia/Tokyo`, `es-ES` / `Europe/Madrid`, `en-US` / `America/New_York` — all identical English UI.
  Automatic UI language detection and switching are **removed**, the third-party IP geolocation lookup
  is **gone** (zero extra network request at startup), and `src/js/data/i18n.js` is now one compact
  English dictionary (**~39 KB**, down from the 569 KB / 19-language 6.9.0 bundle — the single-file HTML
  and zip are dramatically smaller). Every screen, capsule, card chrome, Welcome/News/Ideas/Tasks/History/
  Settings string and response card (`Solar`, `Thinking…`, `Searching web…`, `Reading pages…`,
  `Analyzing image…`, `Reading file…`, `Creating image…`, `Writing…`, `Listening…`, `Thought for X.Xs`,
  `Sources · N`, `Copy`, `Retry` …) is English `dir="ltr" lang="en"`. Zero language pickers anywhere in
  Settings. User message bubbles use `dir="auto"` so a Persian/Arabic question still reads naturally,
  while Solar's reply card always renders cleanly `dir="ltr" lang="en"` in English.
- **Solar understands any language and always replies in English.** `prompts.js` appends the crisp
  `LANGUAGE RULE`: Solar understands Persian, Arabic, Spanish, French, German, Russian, Chinese,
  Japanese, Korean, Turkish, Hindi and every other language, and no matter what language the user writes
  in it always writes its entire response in clear, natural English — mentioning the relevant English
  words for non-English concepts/terms (quoting original terms only briefly when helpful). `ai.js` adds
  an English-output reminder whenever the user's latest message is written in another language. The
  6.9.0 non-Latin guard that stripped English/Latin words from replies is **removed**.
- **Kept intact from 6.9.0/6.8.0:** universal file recognition (`vision.js`: images, PDF, DOCX/ODT/RTF,
  PPTX/ODP, XLSX/ODS/EPUB, CSV/TSV, JSON/XML/YAML/TOML/INI/ENV/HTML/MD/TXT/LOG/SQL/SRT/VTT, 30+ code
  languages, ZIP, audio/video metadata — up to 10 mixed files per message), the launch motion-logo
  splash, the 1200×630 `og-image.png` + Open Graph / Twitter Card tags, vertically centred response
  cards, the dots-only loading pill, Android 3.4.7 animations, mobile inline code / desktop Coding
  Studio, zero toast capsules, 10 dynamic header icons, 19-engine web search + `Sources · N`, zero
  data-source labels, ordered lists `1. 2. 3. 4. 5.`, zero third-party image-vendor references.
- **Polish:** version 7.0.0 everywhere, localStorage key `solar-web-7.0.0` (migrates 6.9.0 → 6.1.0 data),
  service-worker shell cache `solar-web-7.0.0-shell-v1`, backup filename `solar-backup-7.0.0.json`,
  single-file `dist/Solar-Web-7.0.0.html` and `Solar-Web-7.0.0.zip`, RTL CSS and non-Latin font stacks
  removed.

## Earlier release — what changed in 6.9.0

- **Universal file recognition (far beyond images).** The composer accepts any file type — up to 10 mixed
  attachments in one message (images + PDF + Office + spreadsheets + code + ZIP + audio/video). Every
  attachment gets a crisp file-type badge (PDF · DOC · XLSX · CSV · JSON · PY · ZIP · MP3 …) and, while
  Solar extracts it, the header capsule shows `Reading file…` with the file-reviewing mark. `vision.js`
  now reads: **images** (PNG/JPG/WebP/GIF/BMP/SVG — live multi-model vision cascade), **PDF** (FlateDecode
  streams, page count, embedded text), **DOCX** (headings, paragraphs, tables), **ODT**, **RTF**, **PPTX**
  and **ODP** (slide-by-slide), **XLSX** (sheet names, `dimension`, shared strings, real cell rows), **ODS**
  (sheet names, rows), **CSV/TSV** (headers, row count, per-column numeric min/max/mean stats), **JSON**
  (structure, types, pretty preview), **XML**, **YAML/YML**, **TOML**, **INI**, **ENV**, **HTML** (title,
  description, stripped readable text), **MD**, **TXT**, **LOG**, **SQL**, **SRT/VTT**, **30+ source-code
  languages** (language, line count, top-level symbol/function/class summary + full content), **ZIP**
  (real central-directory entry table + small text-file previews inside), **EPUB**, and **audio/video**
  (MP3, WAV, M4A, OGG, FLAC, MP4, WebM, MOV — real duration/resolution/format/size metadata via
  `<audio>`/`<video>`, with an honest note that audio content cannot be transcribed locally).
- **Pure single-language response cards — any language, zero stray English, full RTL.** Each message's
  language & script is detected (Persian, Arabic, Hebrew, Urdu, Turkish, Spanish, French, German, Italian,
  Portuguese, Russian, Ukrainian, Chinese, Japanese, Korean, Hindi + Unicode script fallback). User bubbles
  and AI cards carry `dir="rtl|ltr"` and `lang="…"`; code blocks (`pre`, `code`, inline code) stay strictly
  `dir="ltr"`. The system prompt adds a strict `CRITICAL LANGUAGE RULE` (every word in the user's exact
  language, zero English headings/labels/follow-up lines) plus the detected language hint. Card chrome
  (`Thought for X.Xs`, `Sources · N`, `Copy`, `Retry`, error cards, phase captions) renders in the
  detected language too.
- **Automatic full-UI localization + zero language options in Settings.** `src/js/data/i18n.js` ships
  complete, natural translations for **12 core languages** — English, فارسی (fa), العربية (ar), Español,
  Français, Deutsch, Русский, Türkçe, 简体中文, 日本語, 한국어, हिन्दी — covering every visible UI string
  (splash tagline, Welcome, nav rail/tabs, header capsules, composer, + sheet, Explore, News, Ideas,
  Tasks, History, Settings, modals, errors, Coding Studio), plus graceful RTL/partial sets for עברית,
  اردو, Italiano, Português, Українська, Nederlands, Polski. The interface language is **detected
  automatically**: `navigator.languages/language` → device timezone (`Intl…timeZone`) → non-blocking IP
  country lookup (the third-party IP country lookup (removed in 7.0.0), cached in `sessionStorage`, only when the browser locale wasn't
  explicit). All language pickers — including the old "Speech language" selector — are **removed**; the
  microphone locale derives automatically from the detected language (`fa→fa-IR`, `ar→ar-SA`, `ja→ja-JP` …).
  Full RTL CSS mirrors the desktop rail to the right edge, flips directional icons and the pill switch,
  and switches to proper script font stacks for Persian/Arabic/Hebrew/Urdu, CJK and Devanagari.
- **Polish:** version 6.9.0 everywhere, localStorage key `solar-web-6.9.0` (migrates 6.8.0 → 6.1.0 data),
  service-worker shell cache `solar-web-6.9.0-shell-v1` (precaches `js/data/i18n.js`), backup filename
  `solar-backup-6.9.0.json`, single-file `dist/Solar-Web-7.0.0.html` and `Solar-Web-6.9.0.zip`.

## Earlier release — what changed in 6.8.0

- **Motion logo launch splash (mobile + desktop).** Every fresh load opens on a brief, crisp
  `#launch-splash` overlay before Welcome (first run) or Chat (returning): a seamless theme-matched
  backdrop (`#FFFFFF` light / `#0A0A0C` dark, synced by an inline `<head>` script so there is zero
  white/black flash), a soft expanding coral glow halo, a thin clockwise coral ring sweeping around
  the Solar emblem (the real `app_icon.svg`, base64-inlined in the single-file build), and then the
  `Solar` wordmark + tagline gliding in. It holds ~1.35 s, fades out in 320 ms and ends with
  `display:none; pointer-events:none; aria-hidden="true"` so nothing ever blocks taps or clicks.
  With `prefers-reduced-motion` or Settings → Appearance → Reduce motion the splash is a calm
  static frame with a brief 180 ms fade (zero sweep/glide motion).
- **Social-media link preview card (Open Graph + X/Twitter).** `index.html` now carries the full
  preview metadata — `<title>Solar — Private, Thoughtful AI</title>`, the SEO description, `og:type`,
  `og:site_name`, `og:title`, `og:description`, `og:image` (`./og-image.png`, `image/png`, 1200×630,
  alt) and `twitter:card=summary_large_image` with title/description/image/alt, plus media-scoped
  `theme-color` metas for light and dark. A sharp 1200×630 `og-image.png` (at both `dist/og-image.png`
  and `dist/assets/og-image.png`) shows the Solar emblem with a coral ring on a warm light backdrop,
  the Solar title and site introduction, and four feature pills (Live AI · Web Search · Vision · Voice).
- **Response card text is vertically centred inside the card.** `.ai-card` now uses symmetric
  `16px 18px` padding, `display:flex; flex-direction:column; justify-content:center`, and
  `!important` zeroing of the first/last child and list-item margins (the mobile rules had left a
  10 px trailing margin under the last paragraph/list, pushing the text visually to the top).
  Verified programmatically on mobile + desktop for one-line, multi-line, list and code answers:
  top/bottom gap difference ≤ 2 px (mobile before: 16 / 26 px · after: 16 / 16 px).
- **Social crawler note.** X, Telegram, WhatsApp, Discord and iMessage fetch the preview card from
  the public URL; the relative `./og-image.png` only resolves once the site is deployed over HTTPS.
  When hosting, replace `./og-image.png` with the absolute URL (for example
  `https://your-domain.com/og-image.png`) and add
  `<meta property="og:url" content="https://your-domain.com/">`.
- **Polish:** all 6.9.0 version strings, localStorage key `solar-web-6.9.0` (migrates 6.7.0 → 6.1.0
  data), service-worker shell cache `solar-web-6.9.0-shell-v1` (precaches `og-image.png`), and a new
  `emblem` entry in the `poses.js` asset registry.

## What changed in 6.7.0

- **Loading card is dots-only (Android 3.4.7 TypingRow).** The white loading pill next to a pending
  reply now contains **only three animated dots** — no activity text inside it on mobile or desktop.
  Exact Android 3.4.7 math: one shared 1150 ms phase, `wave = (cos((phase + i·0.17)·2π)+1)/2`,
  light dots lerp `#A6A6A6 → #C8C8C8`, dark dots `alpha .28 → .70`, 9.5 px dots, 6.5 px spacing,
  14×20 padding, pure-white 50-radius pill, plus a subtle pill enter spring. The live activity label
  (`Thinking…`, `Searching web…`, `Reading pages…`, `Analyzing image…`, `Reading file…`,
  `Creating image…`, `Writing…`) stays in the mobile header status capsule. Answers that are already
  streaming show Android's blinking coral cursor (`▍`, 520 ms reverse) at the end of the text.
- **Android 3.4.7 animations ported to CSS/WAAPI** (`SolarMotion.kt` tokens: Snappy 0.78/520,
  Gentle 0.86/300, Bouncy 0.62/420; Fade 180 ms, Slide 280 ms FastOutSlowIn):
  - Loading-card 3-dot wave stagger + subtle pill enter spring.
  - Header status capsule cross-fade + scaleIn(.92, Snappy) + Gentle width settle + pulsing coral dot;
    the header icon swap stays frame-still.
  - Message bubbles & AI cards enter with fade + 10 px rise + scale .96 → 1 (GentleSpring).
  - Tab bar icons: press scale .90, 1 → 1.15 → 1 spring bounce, 180 ms tint cross-fade, plus a
    280 ms 12 % slide + fade screen transition between Chat · News · Ideas · Tasks (and desktop views).
  - Floating 34 px modal cards (sheets, popovers, dialogs, Sources drawer, image viewer): slide-up +
    scrim fade in, and the reverse slide-down + scrim fade-out on close.
  - Composer trailing button morph: Mic ↔ coral ↑ Send ↔ Stop scaleIn(.72, BouncySpring) + fade.
  - 64×28 `#0061D2` pill switch: 200 ms thumb slide (21 px travel) + track colour ease.
  - News skeleton shimmer sweep (1150 ms linear, 420 dp sweep / 140 dp band).
  - Character mark: frame completely still — only eyes (look + blink) and smile animate.
  - Welcome 4-step pager: 56 px horizontal parallax + alpha fade per step, dot width 20 ↔ 7 px spring,
    180 ms dot colour ease; button label swaps Next → ↔ Get started.
  - Every animation honors both `prefers-reduced-motion` and Settings → Appearance → Reduce motion.
- **No code editor on mobile (< 900 px).** Coding requests on mobile no longer open Coding Studio, no
  `Coding…` card, no `Open in Coding Studio` / `Open` pill anywhere on mobile (the studio root, the
  mobile `+` menu's triggers, the mobile Connectors / Tool permissions rows and the studio API are all
  gone on mobile). Instead Solar writes the complete code **inline on the chat page** — dark
  `#14141A` syntax-highlighted code blocks (Android 3.4.7 `highlightCode`: `#E6E6F0` base,
  `#8B93A7` comments, `#3DDC97` strings, `#E9B44C` numbers, coral `#FF6D4D` keywords), a language
  pill in the header and a Copy button that flips to green ✓. A desktop coding reply resized down
  to mobile renders its project files inline as code blocks instead of a broken button.
  Desktop (≥ 900 px) keeps the full Coding Studio (explorer, editor, live preview, .zip export).
- **Polish:** all 6.7.0 version strings, localStorage key `solar-web-6.7.0` (migrates 6.6.0 →
  6.1.0 data), service-worker shell cache `solar-web-6.7.0-shell-v1`.

## What changed in 6.6.0

- **No more task-notification toast capsules.** Every routine confirmation capsule is gone
  (Copied, Anonymous chat on/off, New chat, Pinned/Unpinned, Saved, Deleted, Cleared, Bookmarked,
  Exported, Applied, Refreshing…, Speech language set, …). Feedback is quiet and inline: the Copy
  button icon flips to ✓ for ~1.2 s, the header spy / back pose switches for anonymous mode, the
  bookmark fills coral, a deleted chat leaves History. Only genuine errors/warnings surface, in
  one quiet inline card above the composer (Android 3.4.7 NoticeHost) — never a floating toast.
- **Exact Android 3.4.7 dynamic header app icon.** The mobile header mark now follows Android
  3.4.7's `BrandMarkState` priority word for word: anonymous spy > listening > idle > device >
  creating image (painter) > reading pages (open paper) > searching web (detective glass) >
  reviewing files (smokey glasses — while a photo/file is analyzed) > writing (laptop) > thinking
  (think pose). All 10 Android 3.4.7 `app_icon_*.svg` artworks are embedded verbatim: `app_icon.svg`,
  `app_icon_anonymous.svg`, `app_icon_listening.svg`, `app_icon_device.svg`, `app_icon_painter.svg`,
  `app_icon_reading_page.svg`, `app_icon_thinking.svg`, `app_icon_files.svg`, `app_icon_writing.svg`,
  `app_icon_think_pose.svg` — frame-still swaps, no jumping or wobbling.
- **Android 3.4.7 image & file recognition ported to the browser (Vision).**
  - Image preparation: EXIF-safe decode, crisp ≤1536 px JPEG q0.88 vision payload, ≤1024 px preview,
    accurate metadata (dimensions, aspect ratio, format, byte size, EXIF orientation, top-5 colour
    palette with hex/name/percent, brightness, contrast).
  - Live CORS-verified multi-model vision cascade (OVHcloud anonymous vision models · Kilo AI
    Gateway free pool on both hosts · api.free.ai) with Android's 960-character structured vision
    prompt, refusal rejection and per-route cooldowns, fused with the local facts into the protected
    `[Visual analysis — …]` / `[Attached file — …]` grounding blocks that travel with the chat.
  - Local document intelligence: TXT/MD/JSON/CSV/TSV/HTML/XML/CSS/JS/TS/PY/KT/SWIFT/… structure +
    text, PDF page count / Info metadata / FlateDecode text extraction, ZIP central-directory
    listing and DOCX/XLSX/PPTX/EPUB XML text — parsed in the browser with zero libraries.
  - Composer photo thumbnails (56 dp) with × remove, up to 10 attachments, drag-and-drop, clipboard
    paste (Ctrl+V / mobile paste), sent-bubble photo thumbnails (188 dp single / 126 dp grid) that
    open a compact floating image viewer, `Analyzing image…` / `Reading file…` status in the header
    capsule + typing pill + files morphing header icon, and an honest Retry card when no vision
    route responds (Solar never guesses what is in a photo).
- **Polish:** all 6.6.0 version strings, localStorage key `solar-web-6.6.0` (migrates 6.5.0 →
  6.1.0 data), service-worker shell cache `solar-web-6.6.0-shell-v1`, all 10 state icons
  precached and base64-inlined into `Solar-Web-6.6.0.html`.

## What changed in 6.5.0

- **Every message goes to the real AI after thinking — zero canned shortcuts.** All instant
  local answer paths were removed (`tryLocalAnswer`, greeting shortcuts, identity shortcuts,
  math evaluator, date/time shortcuts). `Hello`, `hi`, `Who are you?`, `What is 18 * 24?`,
  `What time is it?` and everything else now show the real `Thinking…` state in both the typing
  `•••` pill and the mobile header status capsule, call the live CORS-verified AI cascade,
  stream the reply, and render the collapsible `Thought for X.Xs` pill (real measured duration,
  reasoning trace when returned, zero leaked `<think>` tags). If every live route fails or the
  browser is offline, Solar shows an honest error + Retry card — never a canned or hypothetical
  reply.
- **Voice-to-text rebuilt to match Solar for Android 3.4.7.** Browser `SpeechRecognition`
  (`interimResults: true`, `continuous: true`) with a live interim transcript, real Web Audio
  API (`getUserMedia` + `AnalyserNode`) amplitude-driven 7-bar waveform (Android 3.4.7
  VoiceCapsule math, gentle idle-pulse fallback when the mic meter is unavailable), the
  Android `Listening…` header capsule (pulsing dot) + listening header icon (cupped hands +
  sound waves, `app_icon_listening.svg`), and the in-composer listening capsule: Cancel × ·
  live waveform + transcript · Done ✓ (transcript appended to the composer draft with a space;
  optional Auto-send). Desktop shows the composer microphone in the Windows 6.1.0 slot and an
  elapsed timer while listening. Unsupported browsers and denied microphone permission get an
  honest message — a transcript is never faked. Settings → Voice controls Speech input ON/OFF,
  Auto-send, language (15 Android languages) and Read aloud.
- **Polish:** all 6.5.0 version strings, localStorage key `solar-web-6.5.0` (migrates 6.4.0 /
  6.3.0 / 6.2.0 / 6.1.0 data), service-worker shell cache `solar-web-6.5.0-shell-v1`, new
  listening icon precached.
- **Zero third-party AI/image vendor references** anywhere — verified with a tree-wide
  case-insensitive search over `src/` and `dist/` (0 matches).

## What changed in 6.4.0

- **Character images load everywhere (HTTP, installed PWA and the single-file HTML).** Every
  pose and icon now goes through one registry (`js/data/poses.js` → `Solar.pose()` /
  `Solar.asset()`), so `build.py` inlines **every** pose (acorn, back, think, sleep, wave, walk,
  jump) and icon as a data URI into `Solar-Web-6.4.0.html` — including the dynamically composed
  paths (Chat empty acorn/back pose, welcome wave pose) that 6.3.0 missed. The build now fails if
  any pose/icon is missing, invalid, or leaves a relative path in the single file. The service
  worker precaches all poses, icons and fonts for offline use.
- **Genuine thinking before answering.** Every real question now shows `Thinking…` in both the
  typing pill and the mobile header status capsule, running through
  `Thinking… → (Searching web… → Reading pages…) → Thinking… → Writing…`. Deep questions
  (why/how/explain/compare/plan/code, long prompts) are routed first to reasoning-capable free
  routes (kilo-auto, kilo-openrouter, …) with 8 192 max tokens and a structured "Think before you
  answer" system instruction; replies stream into the answer card as they are written. A compact,
  collapsible `Thought for X.Xs` pill shows the real thinking duration (expand to read the
  model's reasoning trace), and raw `<think>` blocks never reach the answer body.
- **Polish:** cleaner source-link stripping, all 6.4.0 version strings and localStorage key
  (`solar-web-6.4.0`, migrates 6.3.0 / 6.2.0 / 6.1.0 data), service-worker shell cache
  `solar-web-6.4.0-shell-v1`.
- **Zero third-party AI/image vendor references** anywhere — verified with a tree-wide
  case-insensitive search over `src/` and `dist/` (0 matches).

## What's inside this folder

- `dist/` — the complete static site, ready to host anywhere:
  `index.html`, `manifest.webmanifest`, `sw.js`, `assets/…`, `styles/app.css`, `js/…`
- `dist/Solar-Web-7.1.0.html` — a portable **single-file** copy of the whole app
  (open it directly by double-clicking; everything is inlined, no server needed)
- `dist/og-image.png` — the 1200×630 social link preview card (also at `dist/assets/og-image.png`)
- `README.md` — this file

## Run it locally

Any static file server works. From this folder:

```bash
# Python 3
cd dist
python3 -m http.server 8080
# then open http://localhost:8080

# or Node
npx serve dist
```

> A local server (or HTTPS) is needed for the **service worker / install prompt**. Opening
> `dist/index.html` via `file://` also works for the app itself, and
> `dist/Solar-Web-7.1.0.html` works everywhere as a single file.

## Deploy it (free, HTTPS included)

- **GitHub Pages** — create a repository, upload the **contents of `dist/`** to the branch
  root (or `/docs` and enable Settings → Pages → Deploy from branch). Your app is live at
  `https://<user>.github.io/<repo>/`.
- **Netlify** — drag & drop the `dist` folder onto https://app.netlify.com/drop (or set
  “Publish directory” to `dist`).
- **Vercel** — `vercel deploy dist` (or import the repo and set Output Directory to `dist`).
- **Cloudflare Pages** — upload `dist` as the build output (Framework preset: None).
- Any Apache/Nginx/static host: copy `dist/` to the web root.

All paths are relative, so it works in a sub-folder too.

## Install as an app

Open the hosted site in Chrome / Edge → the address-bar **Install** icon (or ⋮ menu →
“Install app” / “Add to Home Screen” on Android / Share → “Add to Home Screen” on iOS Safari).
Solar then opens in its own window and keeps working offline for the app shell.

## Features (all real, no demos)

- **Massive web search & deep reading (6.2.0)** — every factual, current-event, price,
  people/company or explicit `search …` question fans out in parallel across verified
  live CORS engines (Bing Web, Google News, Bing News, BBC News, Wikipedia EN/FA/AR,
  Wikidata, Hacker News, Stack Exchange, GitHub, arXiv, OpenAlex, PubMed, Open Library,
  Spaceflight News, iTunes, TVmaze, Crossref, Europe PMC), deduplicates by canonical URL,
  ranks for relevance/freshness with source-diversity caps, reads up to 6 top pages in
  depth, and grounds Solar's answer in them with natural inline source mentions.
  Live status cycles `Thinking… → Searching web… → Reading pages… → Writing…`; a `Sources · N >`
  pill opens a floating Sources drawer (desktop side card, mobile 34 px bottom sheet)
  with favicons, titles, domains, snippets and tap-to-open links. Pasted URLs (http/https/
  www./bare domain, up to 6) are read directly and summarized. Greetings, identity, pure
  math, simple evergreen concepts and coding tasks skip web search. Unreachable/empty
  searches are reported honestly — sources are never fabricated.
- **Chat with live AI** — a browser-native cascade of keyless routes verified for CORS
  (live-probed 2026-12-29). Solar's identity prompt is applied verbatim; hidden reasoning
  (`<think>` blocks) is stripped from answers and shown only inside the collapsible
  `Thought for X.Xs` pill, provider names are never shown, and an honest **Retry** card
  appears when every route is unreachable. Every message — including greetings, identity,
  math and date/time — goes to the live AI cascade after thinking; there are no canned
  local shortcut answers.
- **Voice-to-text (Android 3.4.7 parity)** — tap the composer microphone: `Listening…` header
  capsule + listening icon, in-composer Cancel × · live waveform · interim transcript ·
  Done ✓ capsule; transcript lands in the composer for review/edit (or auto-sends when
  Settings → Voice → Auto-send is on). Speech language and Speech input ON/OFF live in
  Settings → Voice.
- **Live Weather** — current conditions, hourly Temperature / Precipitation / Wind chart
  with hover values, °C/°F toggle, 7-day forecast, AQI & PM2.5. Tap the city to change it.
  No data-source labels are displayed anywhere.
- **Live Stock Market** — S&P 500, NASDAQ, Dow Jones, Apple, NVIDIA, Bitcoin with prices,
  change pills and sparklines. **Live Currency Prices** — EUR/USD, GBP/USD, USD/JPY,
  USD/CHF, USD/CAD, USD/AUD. Cached snapshots are shown as “Saved quotes / Saved rates”
  when offline. No provider names in the UI.
- **News** — on mobile the Android 3.4.7 News tab: live BBC/Spaceflight/Hacker News feeds
  through the verified relay plus a curated real-headline snapshot, 8 category chips,
  worldwide search, 5 shimmer skeleton cards and Ask Solar / Read in Solar cards.
  On desktop Explore shows the live headlines row (16 live cards).
- **Ideas** — desktop: 36 prompt cards across 7 categories with search, category popup and
  bookmarks; mobile: the Android 3.4.7 catalog (Pinned + Daily Starters, Research & News,
  Writing & Editing, Code & Tech, Planning & Productivity, Creative & Fun).
- **Tasks** — desktop: add bar (title, priority, due date), completion donut, stacked
  breakdown bar, filters; mobile: the Android 3.4.7 Tasks screen (counter pill, add bar
  with 44 dp + circle, priority and due pills, All · Active · Done, Clear completed,
  Ask Solar); full CRUD persisted in `localStorage`.
- **History** — 2-column cards, search pill, filter popup, `⋯` menu with Pin, Rename,
  Export Markdown, Export JSON and Delete.
- **Coding Studio (desktop ≥ 900 px only)** — coding requests in Chat build complete multi-file projects
  (`index.html` + `styles.css` + `app.js`, …) shown as a `Coding…` card that flips to an
  `Open` pill. On mobile (< 900 px) code is written inline in Chat as syntax-highlighted code blocks. The studio has a file explorer, syntax-highlighted editor, live sandboxed
  iframe preview with Desktop / Tablet / Mobile device toggle, console checks, Copy File,
  Open in New Tab, **Export .zip**, Save and “Ask Solar to change…” apply bar.
- **Image generation** — real AI images from a prompt (CORS-verified routes) shown in a
  card with Download; honest Retry card if every route is busy.
- **Attachments & Vision** — `+` → Take photo / Upload photo / Attach file, drag-and-drop, or
  paste a screenshot: photos are analyzed by the live multi-model vision cascade (objects, scenes,
  UI, charts, receipts, verbatim text) with local metadata; TXT/MD/JSON/CSV/code/HTML/PDF/ZIP/
  Office files are parsed locally; sent photos open in a floating image viewer.
- **Read aloud** — `speechSynthesis` locked to an English voice; speed control in
  Settings → Voice & Audio.
- **Anonymous chat** — one click; nothing in that session is saved or shown in History.
- **Settings** — Appearance (Light / Dark / System follows `prefers-color-scheme`),
  Agent, Device, Browser, Voice & Audio, Chat History, Memory, Connectors,
  Privacy & Security, Data & Backup (export / import backup) and About Solar
  (`Solar · Ranfeld R&D Group · Manhattan, New York`).
- **Keyboard shortcuts (desktop)** — `Ctrl/Cmd+K` command palette · `Ctrl/Cmd+N` new chat ·
  `Ctrl/Cmd+1…5` tabs · `Esc` closes popups / Coding Studio.
- **PWA** — manifest, icons (192/512/maskable/apple-touch), service-worker offline shell.

## Privacy

Everything Solar saves (chats, tasks, memories, projects, settings) lives only in this
browser's `localStorage` under the key `solar-web-6.9.0` (6.7.0 / 6.6.0 / 6.5.0 / 6.4.0 / 6.3.0 / 6.2.0 / 6.1.0 data migrates on first load). Nothing is uploaded to a Solar
server. Only the live tools you enable (AI, weather, markets, news, images) make direct
requests from your browser to their public endpoints. Anonymous mode saves nothing.

— Solar · Ranfeld R&D Group · Manhattan, New York
