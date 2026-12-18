#!/usr/bin/env python3
# Copyright (c) 2026 Rezoss
# SPDX-License-Identifier: GPL-3.0-or-later
"""Generate the patch-only SecSettings integration for Anti Doze."""
from pathlib import Path
import datetime
import shutil
import sys

here = Path(__file__).resolve().parent
smali = Path(sys.argv[1])

header = ('From 0000000000000000000000000000000000000000 Mon Sep 17 00:00:00 2001\n'
          'From: UN1CA <unica@local>\nSubject: [PATCH] Add Anti Doze switch and per-app list\n\n'
          'Generated from settings/antidoze/java by antidoze/build.sh.\n\n')

# Ship only our namespace so shared D8/R8 annotations never duplicate.
files = sorted((smali / 'io/mesalabs/unica/antidoze').rglob('*.smali'))
if not files:
    raise SystemExit('Compiled classes missing')
body = ''
for source in files:
    name = 'smali_classes4/' + source.relative_to(smali).as_posix()
    lines = source.read_text().splitlines(keepends=True)
    body += (f'diff --git a/{name} b/{name}\nnew file mode 100644\n'
             f'--- /dev/null\n+++ b/{name}\n@@ -0,0 +1,{len(lines)} @@\n')
    body += ''.join('+' + line for line in lines) + '\n'

path = here.parent / 'smali/system/priv-app/SecSettings/SecSettings.apk/0023-Add-Anti-Doze.patch'
content = header + body
if path.exists() and path.read_text() != content:
    shutil.copy2(path, str(path) + '.bak.' + datetime.datetime.now().strftime('%Y%m%d_%H%M%S_%f'))
path.write_text(content)
print(path)
