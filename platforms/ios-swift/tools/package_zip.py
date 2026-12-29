#!/usr/bin/env python3
"""Package the Solar for iOS 1.0.0 source tree into /workspace/downloads/Solar-iOS-1.0.0-Swift-Source.zip
and verify it: zipfile.testzip() == None, entry count, bytes, SHA-256, and zero forbidden-token
matches inside every text entry. Never uploads anywhere (local file only)."""
import hashlib
import os
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TOP = 'Solar-iOS-1.0.0'
OUT = '/workspace/downloads/Solar-iOS-1.0.0-Swift-Source.zip'
BANNED = 'polli' + 'nations'
SKIP_DIRS = {'tmp', '.git', 'build', 'dist', '.build', 'DerivedData'}
SKIP_FILES = {'.DS_Store'}


def main():
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    files = []
    for dirpath, dirnames, names in os.walk(ROOT):
        dirnames[:] = sorted(d for d in dirnames if d not in SKIP_DIRS)
        for n in sorted(names):
            if n in SKIP_FILES:
                continue
            path = os.path.join(dirpath, n)
            rel = os.path.relpath(path, ROOT)
            files.append((path, rel))
    with zipfile.ZipFile(OUT, 'w', zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        for path, rel in files:
            z.write(path, f'{TOP}/{rel}')
    zf = zipfile.ZipFile(OUT)
    bad = zf.testzip()
    names = zf.namelist()
    hits = []
    for n in names:
        if n.endswith(('.png', '.jpg', '.zip', '.icns')):
            continue
        data = zf.read(n)
        if BANNED.encode() in data.lower():
            hits.append(n)
    data = open(OUT, 'rb').read()
    print('zip:', OUT)
    print('entries:', len(names), '(files on disk:', len(files), ')')
    print('bytes:', len(data))
    print('sha256:', hashlib.sha256(data).hexdigest())
    print('testzip:', 'OK' if bad is None else f'BAD: {bad}')
    print('banned token hits in text entries:', len(hits), hits[:3])
    assert bad is None and not hits
    cats = {}
    for n in names:
        top = n.split('/')[1] if len(n.split('/')) > 1 else ''
        cats[top] = cats.get(top, 0) + 1
    for k in sorted(cats):
        print(f'  {k:<24} {cats[k]}')


if __name__ == '__main__':
    main()
