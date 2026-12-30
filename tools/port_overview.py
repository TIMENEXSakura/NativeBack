#!/usr/bin/env python3
"""Relocate two unmodified Android 17 classes into NativeBack's namespace."""
import argparse
from pathlib import Path
from hashlib import sha256

BASE = Path(__file__).resolve().parents[1]
OUT = BASE / 'bridge/src/main/java/dev/local/nativeback'
FILES = [
    ('android17-release/packages/SystemUI/src/com/android/systemui/recents/RecentsImplementation.java',
     'com.android.systemui.recents', '1c9f6c58f988b7cf8dd750f48c71e4cb3a1898b481ee3cad3226ec5d004e3a60'),
    ('Launcher3-android17-release/src/com/android/launcher3/touch/OverScroll.java',
     'com.android.launcher3.touch', '0f6390636b25c0d4284dc8a33865aac16d41086f79af0e390c830668593e4461'),
]


def run(check):
    for path, package, digest in FILES:
        src = BASE / 'upstream' / path
        raw = src.read_bytes()
        if sha256(raw).hexdigest() != digest:
            raise ValueError('Verify new upstream before porting ' + path)
        original = f'package {package};'
        if raw.decode().count(original) != 1:
            raise ValueError('Expected package missing in ' + path)
        result = ('// Modified for NativeBack. Only the package was relocated to avoid SystemUI class collisions.\n'
                  + raw.decode().replace(original, 'package dev.local.nativeback;'))
        dest = OUT / src.name
        if check:
            if dest.read_bytes() != result.encode():
                raise ValueError('Stale port ' + str(dest))
        else:
            dest.write_bytes(result.encode())
        print(src.name, digest)


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--check', action='store_true')
    run(parser.parse_args().check)
