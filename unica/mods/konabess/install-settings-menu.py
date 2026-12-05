#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Remove the Settings > Battery and performance KonaBess Next entry when this mod is disabled."""
from pathlib import Path
import re
import sys

KEY = 'unica_konabess'

def configure(path, active):
    if path.is_dir():
        for menu in sorted(path.glob('unica_*.xml')):
            configure(menu, active)
        return
    if active:
        return
    old = path.read_text()
    # Drop the row and the card separator placed directly above it.
    pattern = (r'(    <com\.samsung\.android\.settings\.widget\.SecInsetCategoryPreference />\n)?'
               r'    <SecPreference[^>]*android:key="' + KEY + r'"[^>]*>\s*'
               r'<intent[^>]*/>\s*</SecPreference>\n')
    new, count = re.subn(pattern, '', old)
    if count > 1 or f'android:key="{KEY}"' in new:
        raise ValueError('Unexpected KonaBess Next preference structure')
    if old != new:
        path.write_text(new)

if __name__ == '__main__':
    root = Path(__file__).resolve().parent
    configure(Path(sys.argv[1]), not (root / 'disable').exists())
