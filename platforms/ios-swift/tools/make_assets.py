#!/usr/bin/env python3
"""Build the Solar iOS Assets.xcassets:
  • AppIcon.appiconset — full iOS icon ladder (20…1024) rendered from the real Solar app icon SVG
  • 7 character pose imagesets (PoseWave … PoseBack) copied from the Android 3.4.7 drawable-nodpi PNGs
  • 10 dynamic header mark state imagesets (MarkIdle … MarkDevice) rasterized from the real
    Solar state SVGs (512×512 PNG, transparent background)
  • AccentColor (#FF6D4D)
"""
import json
import os
import shutil
import subprocess
import tempfile
from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS = os.path.join(ROOT, 'SolarIOS', 'Assets.xcassets')
CHROME = '/workspace/.cache/ms-playwright/chromium_headless_shell-1260/chrome-headless-shell-linux64/chrome-headless-shell'
LIBPATH = '/workspace/build/_libs/overlay:/workspace/build/_libs/usr/lib/x86_64-linux-gnu'
ICON_SRC = '/workspace/build/solar-chromeos/src/assets/icons'
POSES_SRC = '/workspace/build/darlex-kotlin/project/app/src/main/res/drawable-nodpi'
TMP = os.path.join(ROOT, 'tmp')
os.makedirs(TMP, exist_ok=True)


def chrome_shot(html_path, out_png, size):
    env = dict(os.environ)
    env['LD_LIBRARY_PATH'] = LIBPATH
    cmd = [CHROME, '--disable-gpu', '--no-sandbox', '--hide-scrollbars',
           '--default-background-color=00000000', '--force-device-scale-factor=1',
           f'--window-size={size},{size}', '--virtual-time-budget=1500', '--force-color-profile=srgb',
           f'--screenshot={out_png}', 'file://' + html_path]
    r = subprocess.run(cmd, capture_output=True, text=True, timeout=120, env=env)
    if r.returncode != 0 or not os.path.exists(out_png):
        print(r.stderr[-400:])
        raise RuntimeError(f'chrome screenshot failed for {html_path}')
    return Image.open(out_png).convert('RGBA')


def write_json(path, obj):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, 'w') as f:
        json.dump(obj, f, indent=2)
        f.write('\n')


def make_app_icon():
    svg = open(os.path.join(ICON_SRC, 'app_icon.svg')).read()
    # Full-bleed square (drop the rounded clip) — iOS applies its own icon mask.
    svg = svg.replace(' clip-path="url(#icon-clip)"', '')
    svg = svg.replace('width="512" height="512"', 'width="1024" height="1024"')
    html = f"<html><body style='margin:0;background:transparent'>{svg}</body></html>"
    html_path = os.path.join(TMP, 'icon_master.html')
    open(html_path, 'w').write(html)
    out = os.path.join(TMP, 'icon_1024.png')
    img = chrome_shot(html_path, out, 1024)
    if img.size != (1024, 1024):
        img = img.resize((1024, 1024), Image.LANCZOS)
    # Flatten any alpha onto the coral background (App Store icons must be opaque).
    flat = Image.new('RGB', (1024, 1024), (255, 109, 77))
    flat.paste(img, mask=img.split()[3])
    flat.save(out)

    icon_dir = os.path.join(ASSETS, 'AppIcon.appiconset')
    os.makedirs(icon_dir, exist_ok=True)
    images = []
    specs = [
        ('iphone', '20x20', '2x', 40), ('iphone', '20x20', '3x', 60),
        ('iphone', '29x29', '2x', 58), ('iphone', '29x29', '3x', 87),
        ('iphone', '40x40', '2x', 80), ('iphone', '40x40', '3x', 120),
        ('iphone', '60x60', '2x', 120), ('iphone', '60x60', '3x', 180),
        ('ipad', '20x20', '1x', 20), ('ipad', '20x20', '2x', 40),
        ('ipad', '29x29', '1x', 29), ('ipad', '29x29', '2x', 58),
        ('ipad', '40x40', '1x', 40), ('ipad', '40x40', '2x', 80),
        ('ipad', '76x76', '2x', 152), ('ipad', '83.5x83.5', '2x', 167),
        ('ios-marketing', '1024x1024', '1x', 1024),
    ]
    written = {}
    for idiom, size, scale, px in specs:
        name = f"icon_{size.replace('.', '_')}@{scale}.png"
        if name not in written:
            flat.resize((px, px), Image.LANCZOS).save(os.path.join(icon_dir, name), 'PNG')
            written[name] = px
        images.append({'idiom': idiom, 'size': size, 'scale': scale, 'filename': name})
    prefix = size = None
    write_json(os.path.join(icon_dir, 'Contents.json'), {'images': images, 'info': {'author': 'xcode', 'version': 1}})
    print('AppIcon:', len(written), 'PNG files')


def make_poses():
    poses = ['wave', 'walk', 'think', 'jump', 'acorn', 'sleep', 'back']
    for p in poses:
        src = os.path.join(POSES_SRC, f'solar_pose_{p}.png')
        d = os.path.join(ASSETS, f'Pose{p.capitalize()}.imageset')
        os.makedirs(d, exist_ok=True)
        shutil.copyfile(src, os.path.join(d, f'pose_{p}.png'))
        write_json(os.path.join(d, 'Contents.json'), {
            'images': [
                {'filename': f'pose_{p}.png', 'idiom': 'universal', 'scale': '1x'},
                {'idiom': 'universal', 'scale': '2x'},
                {'idiom': 'universal', 'scale': '3x'},
            ],
            'info': {'author': 'xcode', 'version': 1},
        })
    print('Poses:', len(poses))


def make_marks():
    marks = [
        ('MarkIdle', 'app_icon.svg'),
        ('MarkAnonymous', 'app_icon_anonymous.svg'),
        ('MarkListening', 'app_icon_listening.svg'),
        ('MarkDevice', 'app_icon_device.svg'),
        ('MarkCreatingImage', 'app_icon_painter.svg'),
        ('MarkReadingPages', 'app_icon_reading_page.svg'),
        ('MarkSearching', 'app_icon_thinking.svg'),
        ('MarkReviewingFiles', 'app_icon_files.svg'),
        ('MarkWriting', 'app_icon_writing.svg'),
        ('MarkThinking', 'app_icon_think_pose.svg'),
    ]
    for name, svg_file in marks:
        svg = open(os.path.join(ICON_SRC, svg_file)).read()
        html = f"<html><body style='margin:0;background:transparent'>{svg}</body></html>"
        html_path = os.path.join(TMP, f'{name}.html')
        open(html_path, 'w').write(html)
        out = os.path.join(TMP, f'{name}.png')
        img = chrome_shot(html_path, out, 512)
        if img.size != (512, 512):
            img = img.resize((512, 512), Image.LANCZOS)
        d = os.path.join(ASSETS, f'{name}.imageset')
        os.makedirs(d, exist_ok=True)
        img.save(os.path.join(d, f'{name.lower()}.png'), 'PNG')
        write_json(os.path.join(d, 'Contents.json'), {
            'images': [
                {'filename': f'{name.lower()}.png', 'idiom': 'universal', 'scale': '1x'},
                {'idiom': 'universal', 'scale': '2x'},
                {'idiom': 'universal', 'scale': '3x'},
            ],
            'info': {'author': 'xcode', 'version': 1},
        })
    print('Marks:', len(marks))


def make_root_and_accent():
    write_json(os.path.join(ASSETS, 'Contents.json'), {'info': {'author': 'xcode', 'version': 1}})
    write_json(os.path.join(ASSETS, 'AccentColor.colorset', 'Contents.json'), {
        'colors': [
            {'idiom': 'universal', 'color': {'color-space': 'srgb', 'components': {'red': '1.000', 'green': '0.427', 'blue': '0.302', 'alpha': '1.000'}}},
        ],
        'info': {'author': 'xcode', 'version': 1},
    })


if __name__ == '__main__':
    make_root_and_accent()
    make_app_icon()
    make_poses()
    make_marks()
    print('assets written to', ASSETS)
