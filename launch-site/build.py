#!/usr/bin/env python3
"""Assemble /workspace/downloads/Solar-Launch-Experience.html from src/ parts."""
import base64, io, os, random, re
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
SRC = os.path.join(HERE, "src")
OUT = "/workspace/downloads/Solar-Launch-Experience.html"


def b64(path):
    return base64.b64encode(open(path, "rb").read()).decode("ascii")


def qr_modules():
    """Deterministic QR-flavoured module field for the QR scene (19x19 grid)."""
    rnd = random.Random(84)
    cell, ox, oy, size = 10, 76, 64, 8.4
    out = []
    def in_finder(r, c):
        return (r <= 7 and c <= 7) or (r <= 7 and c >= 11) or (r >= 11 and c <= 7)
    for r in range(19):
        for c in range(19):
            if in_finder(r, c):
                continue
            if rnd.random() < 0.46:
                out.append(
                    f'<rect class="svg-ink" x="{ox + c * cell:.1f}" y="{oy + r * cell:.1f}" width="{size}" height="{size}" rx="1.6"/>'
                )
    # three finder patterns (7 cells = 70px)
    for (fr, fc) in ((0, 0), (0, 12), (12, 0)):
        x, y = ox + fc * cell, oy + fr * cell
        out.append(f'<rect class="svg-ink" x="{x}" y="{y}" width="70" height="70" rx="9"/>')
        out.append(f'<rect class="svg-hole" x="{x + 10}" y="{y + 10}" width="50" height="50" rx="6"/>')
        out.append(f'<rect class="svg-ink" x="{x + 20}" y="{y + 20}" width="30" height="30" rx="5"/>')
    return "\n".join(out)


def wave_bars():
    """Deterministic waveform bars for the audio/video scene."""
    rnd = random.Random(12)
    out = []
    n, x0, step, base = 36, 66, 11.8, 214
    for i in range(n):
        # smooth-ish envelope with jitter
        env = 0.35 + 0.65 * abs(__import__("math").sin(i * 0.42)) * (0.55 + 0.45 * rnd.random())
        h = int(18 + env * 122)
        cls = "svg-bar-coral bar-run" if i % 9 == 4 else "svg-bar bar-run"
        out.append(
            f'<rect class="{cls}" x="{x0 + i * step:.1f}" y="{base - h}" width="6" height="{h}" rx="3" '
            f'style="animation-delay: calc(var(--d) * -0.1s); --d: {i % 7}"/>'
        )
    return "\n".join(out)


def build():
    css = open(os.path.join(SRC, "styles.css")).read()
    css = css.replace("%%FONT_BRICOLAGE%%", b64(os.path.join(HERE, "fonts", "bricolage-v.woff2")))
    css = css.replace("%%FONT_INSTRUMENT%%", b64(os.path.join(HERE, "fonts", "instrument-v.woff2")))

    body = open(os.path.join(SRC, "body.html")).read()
    for pose in ("wave", "think", "acorn", "jump", "sleep"):
        token = f"%%POSE_{pose.upper()}%%"
        if token in body:
            body = body.replace(token, b64(os.path.join(HERE, f"pose_{pose}.webp")))
    body = body.replace("%%QRMODS%%", qr_modules()).replace("%%WAVEBARS%%", wave_bars())

    icons = open(os.path.join(SRC, "icons.html")).read()
    mark = open(os.path.join(SRC, "mark.html")).read()
    js = open(os.path.join(SRC, "app.js")).read()

    # favicon from the Solar icon raster, resized
    icon_png = "/workspace/build/darlex-kotlin/project/app/src/main/res/drawable-nodpi/darlex_icon.png"
    im = Image.open(icon_png).convert("RGBA").resize((64, 64), Image.LANCZOS)
    buf = io.BytesIO(); im.save(buf, "PNG", optimize=True)
    fav = base64.b64encode(buf.getvalue()).decode("ascii")

    html = f"""<!doctype html>
<html lang="en" data-theme="light">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<title>Solar — Your everyday AI. Quietly capable.</title>
<meta name="description" content="Solar is a calm, quietly capable everyday AI — weather, news, vision, files, voice, privacy, and motion, all live in one offline showcase.">
<link rel="icon" type="image/png" href="data:image/png;base64,{fav}">
<script>try{{if(localStorage.getItem('solar-launch-theme')==='dark')document.documentElement.dataset.theme='dark';}}catch(e){{}}</script>
<style>
{css}
</style>
</head>
<body>
<svg aria-hidden="true" focusable="false" width="0" height="0" style="position:absolute;width:0;height:0;overflow:hidden"><defs>
{mark}
{icons}
</defs></svg>
{body}
<script>
{js}
</script>
</body>
</html>
"""
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, "w", encoding="utf-8") as fh:
        fh.write(html)
    print("wrote", OUT, len(html.encode("utf-8")), "bytes")


if __name__ == "__main__":
    build()
