# Solar for ChromeOS 1.0.0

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
