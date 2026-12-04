#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Fail a build for unreviewed HWUI binaries; never re-pin layouts automatically."""
import hashlib
import json
from pathlib import Path
import struct
import sys

here = Path(__file__).resolve().parent
root = Path(sys.argv[1])
for layout in json.loads((here / 'native/layouts.json').read_text()):
    path = root / 'system/system' / layout['abi'] / 'libhwui.so'
    data = path.read_bytes()
    if hashlib.sha256(data).hexdigest() != layout['sha256']:
        raise SystemExit(f'Unreviewed HWUI binary: {path}')
    code = bytes.fromhex(layout['code_bytes'])
    if data[layout['code_file_offset']:layout['code_file_offset']+len(code)] != code:
        raise SystemExit(f'HWUI renderer selector changed: {path}')
    if struct.unpack_from('<I',data,layout['cache_file_offset'])[0] != 0x80:
        raise SystemExit(f'HWUI renderer cache changed: {path}')
    print(f"Verified {layout['abi']} HWUI build {layout['build_id']}")
