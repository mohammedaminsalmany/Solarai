#!/usr/bin/env python3
"""Generate Sources/SolarApp/SolarIconPaths.swift from the genuine Solar icon pack
(Iconify Solar vectors used by Solar ChromeOS 1.0.0's icons.js) plus the Android
vector drawables where needed (microphone).

Output: a compact [Double] command stream per icon.
  0 = moveTo(x, y)          -> 2 numbers
  1 = lineTo(x, y)          -> 2 numbers
  2 = cubicTo(c1x, c1y, c2x, c2y, x, y) -> 6 numbers
  3 = closePath()           -> 0 numbers
All coordinates are in the 24x24 viewBox, arcs flattened to cubic Béziers.
"""
import json
import math
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ICONS_JS = '/workspace/build/solar-chromeos/src/js/data/icons.js'
ANDROID_DRAWABLES = '/workspace/build/darlex-kotlin/project/app/src/main/res/drawable'
OUT = os.path.join(ROOT, 'Sources/SolarApp/SolarIconPaths.swift')


def tokenize(d):
    return re.findall(r'[MmLlHhVvCcSsQqTtAaZz]|[-+]?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?', d)


def arc_to_cubics(x1, y1, rx, ry, phi_deg, large_arc, sweep, x2, y2):
    """Endpoint -> center parameterization, then split into <= 90 degree cubic arcs."""
    if rx == 0 or ry == 0:
        return [('L', x2, y2)]
    phi = math.radians(phi_deg % 360.0)
    cosphi, sinphi = math.cos(phi), math.sin(phi)
    dx2, dy2 = (x1 - x2) / 2.0, (y1 - y2) / 2.0
    x1p = cosphi * dx2 + sinphi * dy2
    y1p = -sinphi * dx2 + cosphi * dy2
    rx, ry = abs(rx), abs(ry)
    lam = (x1p * x1p) / (rx * rx) + (y1p * y1p) / (ry * ry)
    if lam > 1:
        s = math.sqrt(lam)
        rx *= s
        ry *= s
    num = rx * rx * ry * ry - rx * rx * y1p * y1p - ry * ry * x1p * x1p
    den = rx * rx * y1p * y1p + ry * ry * x1p * x1p
    if den == 0:
        return [('L', x2, y2)]
    co = max(0.0, num / den)
    coeff = math.sqrt(co) * (-1.0 if large_arc == sweep else 1.0)
    cxp = coeff * (rx * y1p / ry)
    cyp = coeff * (-ry * x1p / rx)
    cx = cosphi * cxp - sinphi * cyp + (x1 + x2) / 2.0
    cy = sinphi * cxp + cosphi * cyp + (y1 + y2) / 2.0

    def ang(ux, uy, vx, vy):
        dot = ux * vx + uy * vy
        det = ux * vy - uy * vx
        return math.atan2(det, dot)

    theta1 = ang(1, 0, (x1p - cxp) / rx, (y1p - cyp) / ry)
    dtheta = ang((x1p - cxp) / rx, (y1p - cyp) / ry, (-x1p - cxp) / rx, (-y1p - cyp) / ry)
    if sweep == 0 and dtheta > 0:
        dtheta -= 2 * math.pi
    elif sweep == 1 and dtheta < 0:
        dtheta += 2 * math.pi
    segs = max(1, int(math.ceil(abs(dtheta) / (math.pi / 2.0))))
    delta = dtheta / segs
    t = (4.0 / 3.0) * math.tan(delta / 4.0)
    out = []
    for i in range(segs):
        th1 = theta1 + i * delta
        th2 = th1 + delta
        c1, s1 = math.cos(th1), math.sin(th1)
        c2, s2 = math.cos(th2), math.sin(th2)
        ex1, ey1 = c1 - t * s1, s1 + t * c1
        ex2, ey2 = c2 + t * s2, s2 - t * c2
        px1 = cosphi * rx * ex1 - sinphi * ry * ey1 + cx
        py1 = sinphi * rx * ex1 + cosphi * ry * ey1 + cy
        px2 = cosphi * rx * ex2 - sinphi * ry * ey2 + cx
        py2 = sinphi * rx * ex2 + cosphi * ry * ey2 + cy
        x = cosphi * rx * c2 - sinphi * ry * s2 + cx
        y = sinphi * rx * c2 + cosphi * ry * s2 + cy
        out.append(('C', px1, py1, px2, py2, x, y))
    return out


def parse_path(d):
    """Return list of segments as tuples in absolute 24x24 coords."""
    toks = tokenize(d)
    i = 0
    segs = []
    cx = cy = 0.0
    sx = sy = 0.0
    last_ctrl = None
    last_cmd = None
    cmd = None

    def num():
        nonlocal i
        v = float(toks[i])
        i += 1
        return v

    while i < len(toks):
        if re.match(r'[A-Za-z]', toks[i]):
            cmd = toks[i]
            i += 1
            if cmd in ('Z', 'z'):
                segs.append(('Z',))
                cx, cy = sx, sy
                last_ctrl = None
                last_cmd = cmd
                continue
        # implicit repeat of previous command
        rel = cmd.islower()
        c = cmd.upper()
        if c == 'M':
            x, y = num(), num()
            if rel:
                x += cx
                y += cy
            segs.append(('M', x, y))
            cx, cy = x, y
            sx, sy = x, y
            last_ctrl = None
            last_cmd = 'M'
            # subsequent pairs are implicit L
            cmd = 'l' if rel else 'L'
        elif c == 'L':
            x, y = num(), num()
            if rel:
                x += cx
                y += cy
            segs.append(('L', x, y))
            cx, cy = x, y
            last_ctrl = None
        elif c == 'H':
            x = num()
            if rel:
                x += cx
            segs.append(('L', x, cy))
            cx = x
            last_ctrl = None
        elif c == 'V':
            y = num()
            if rel:
                y += cy
            segs.append(('L', cx, y))
            cy = y
            last_ctrl = None
        elif c == 'C':
            x1, y1, x2, y2, x, y = num(), num(), num(), num(), num(), num()
            if rel:
                x1 += cx; y1 += cy; x2 += cx; y2 += cy; x += cx; y += cy
            segs.append(('C', x1, y1, x2, y2, x, y))
            last_ctrl = (x2, y2)
            cx, cy = x, y
        elif c == 'S':
            x2, y2, x, y = num(), num(), num(), num()
            if rel:
                x2 += cx; y2 += cy; x += cx; y += cy
            if last_cmd in ('C', 'S', 'c', 's') and last_ctrl:
                x1, y1 = 2 * cx - last_ctrl[0], 2 * cy - last_ctrl[1]
            else:
                x1, y1 = cx, cy
            segs.append(('C', x1, y1, x2, y2, x, y))
            last_ctrl = (x2, y2)
            cx, cy = x, y
        elif c == 'Q':
            qx, qy, x, y = num(), num(), num(), num()
            if rel:
                qx += cx; qy += cy; x += cx; y += cy
            segs.append(('C', cx + 2.0 / 3 * (qx - cx), cy + 2.0 / 3 * (qy - cy),
                         x + 2.0 / 3 * (qx - x), y + 2.0 / 3 * (qy - y), x, y))
            last_ctrl = (qx, qy)
            cx, cy = x, y
        elif c == 'T':
            x, y = num(), num()
            if rel:
                x += cx; y += cy
            if last_cmd in ('Q', 'T', 'q', 't') and last_ctrl:
                qx, qy = 2 * cx - last_ctrl[0], 2 * cy - last_ctrl[1]
            else:
                qx, qy = cx, cy
            segs.append(('C', cx + 2.0 / 3 * (qx - cx), cy + 2.0 / 3 * (qy - cy),
                         x + 2.0 / 3 * (qx - x), y + 2.0 / 3 * (qy - y), x, y))
            cx, cy = x, y
            last_ctrl = (qx, qy)
        elif c == 'A':
            rx, ry, phi = num(), num(), num()
            large = int(num()) != 0
            sweep = int(num()) != 0
            x, y = num(), num()
            if rel:
                x += cx; y += cy
            segs.extend(arc_to_cubics(cx, cy, rx, ry, phi, large, sweep, x, y))
            cx, cy = x, y
            last_ctrl = None
        else:
            break
        last_cmd = cmd
    return segs


def segs_to_stream(segs):
    out = []
    for s in segs:
        if s[0] == 'M':
            out += [0, round(s[1], 3), round(s[2], 3)]
        elif s[0] == 'L':
            out += [1, round(s[1], 3), round(s[2], 3)]
        elif s[0] == 'C':
            out += [2] + [round(v, 3) for v in s[1:]]
        elif s[0] == 'Z':
            out += [3]
    return out


def convert_paths(path_list):
    stream = []
    for d in path_list:
        stream += segs_to_stream(parse_path(d))
    return stream


def android_drawable_paths(name):
    """Extract pathData attributes from an Android vector drawable XML."""
    p = os.path.join(ANDROID_DRAWABLES, name)
    txt = open(p).read()
    return re.findall(r'android:pathData="([^"]+)"', txt)


def main():
    src = open(ICONS_JS).read()
    data = json.loads(re.search(r'ICONS\s*=\s*(\{.*\});', src, re.S).group(1))
    icons = {}
    for key, paths in sorted(data.items()):
        if not key.startswith('k-'):
            continue
        icons[key] = convert_paths(paths)
    # Fill gaps from the genuine Android vector drawables (same Solar pack).
    extra = {
        'k-microphone_linear': 'solar_microphone_linear.xml',
        'k-microphone_off_linear': 'solar_microphone_off_linear.xml',
        'k-volume_loud_linear': 'solar_volume_loud_linear.xml',
    }
    for key, xml in extra.items():
        if key not in icons and os.path.exists(os.path.join(ANDROID_DRAWABLES, xml)):
            icons[key] = convert_paths(android_drawable_paths(xml))

    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    lines = []
    lines.append('// Solar ios 1.0.0 — genuine Solar icon pack vectors (Iconify Solar, 24x24 viewBox).')
    lines.append('// GENERATED by tools/gen_icons.py from the Solar pack path data — do not edit by hand.')
    lines.append('// Command stream: 0 move(x,y) · 1 line(x,y) · 2 cubic(c1x,c1y,c2x,c2y,x,y) · 3 close().')
    lines.append('import Foundation')
    lines.append('')
    lines.append('public enum SolarIconData {')
    lines.append('    public static let count = %d' % len(icons))
    lines.append('    public static let icons: [String: [Double]] = [')
    for key in sorted(icons):
        stream = icons[key]
        lines.append('        "%s": [%s],' % (key, ', '.join('%g' % v for v in stream)))
    lines.append('    ]')
    lines.append('}')
    open(OUT, 'w').write('\n'.join(lines) + '\n')
    print('wrote', OUT, 'icons:', len(icons), 'bytes:', os.path.getsize(OUT))


if __name__ == '__main__':
    main()
