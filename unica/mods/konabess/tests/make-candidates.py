#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Build KonaBess-style candidate images: magiskboot unpack -> dtc round trip -> edit -> repack."""
import re
import shutil
import struct
import subprocess
import sys
from pathlib import Path

stock, magiskboot, out = Path(sys.argv[1]), Path(sys.argv[2]).resolve(), Path(sys.argv[3])
out.mkdir(parents=True, exist_ok=True)
work = out / 'unpack'
shutil.rmtree(work, ignore_errors=True)
work.mkdir()
shutil.copy(stock, work / 'vendor_boot.img')
rc = subprocess.run([magiskboot, 'unpack', 'vendor_boot.img'], cwd=work, capture_output=True).returncode
assert rc in (0, 3), f'magiskboot unpack failed: {rc}'  # 3 = vendor_boot header
blob = (work / 'dtb').read_bytes()
dts, p = [], 0
while p < len(blob):
    assert blob[p:p + 4] == b'\xd0\x0d\xfe\xed'
    size = struct.unpack_from('>I', blob, p + 4)[0]
    (work / f'{len(dts)}.dtb').write_bytes(blob[p:p + size])
    subprocess.run(['dtc', '-q', '-I', 'dtb', '-O', 'dts', '-o', f'{len(dts)}.dts', f'{len(dts)}.dtb'], cwd=work, check=True)
    dts.append((work / f'{len(dts)}.dts').read_text())
    p += size
assert len(dts) == 4, len(dts)

def block(text, header):
    start = text.index(header)
    depth, i = 0, text.index('{', start)
    while True:
        if text[i] == '{':
            depth += 1
        elif text[i] == '}':
            depth -= 1
            if depth == 0:
                return start, i + 2  # include "};"
        i += 1

def pwrlevels(text, n=0):
    bins_start, bins_end = block(text, 'qcom,gpu-pwrlevel-bins {')
    s, e = block(text[bins_start:bins_end], f'qcom,gpu-pwrlevels-{n} {{')
    return bins_start + s, bins_start + e

def pwrlevels0(text):
    return pwrlevels(text, 0)

def edit_freq(text):
    s, e = pwrlevels0(text)
    part = text[s:e].replace('qcom,gpu-freq = <0x2adb11c0>;', 'qcom,gpu-freq = <0x2cb41780>;', 1)
    assert part != text[s:e]
    return text[:s] + part + text[e:]

def add_level(text, n=0, freq=0x2faf0800):
    s, e = pwrlevels(text, n)
    part = text[s:e]
    levels = sorted({int(n) for n in re.findall(r'qcom,gpu-pwrlevel@(\d+) \{', part)}, reverse=True)
    for n in levels:  # renumber top-down so names never collide
        ls, le = block(part, f'qcom,gpu-pwrlevel@{n} {{')
        node = part[ls:le].replace(f'qcom,gpu-pwrlevel@{n} {{', f'qcom,gpu-pwrlevel@{n + 1} {{', 1)
        node = re.sub(r'reg = <0x[0-9a-f]+>;', f'reg = <{hex(n + 1)}>;', node, count=1)
        part = part[:ls] + node + part[le:]
    ls, le = block(part, 'qcom,gpu-pwrlevel@1 {')
    top = part[ls:le].replace('qcom,gpu-pwrlevel@1 {', 'qcom,gpu-pwrlevel@0 {', 1)
    top = re.sub(r'reg = <0x[0-9a-f]+>;', 'reg = <0x00>;', top, count=1)
    top = re.sub(r'qcom,gpu-freq = <0x[0-9a-f]+>;', f'qcom,gpu-freq = <{hex(freq)}>;', top, count=1)
    part = part[:ls] + top + '\n' + part[ls:]
    return text[:s] + part + text[e:]

def grow(text):
    # 15 levels in both bins: the DTB section crosses a 4096-byte page.
    for i in range(5):
        text = add_level(text, 0, 800000000 + 10000000 * (i + 1))
    for i in range(6):
        text = add_level(text, 1, 700000000 + 10000000 * (i + 1))
    return text

def foreign(text):
    new = re.sub(r'model = "([^"]*)";', r'model = "\1 tuned";', text, count=1)
    assert new != text
    return new

cases = {
    'same': {},
    'edit': {0: edit_freq},
    'add': {0: add_level},
    'grow': {0: grow},
    'foreign': {0: lambda t: foreign(edit_freq(t))},
    'dtb2': {2: edit_freq},
}
for name, edits in cases.items():
    case = out / name
    shutil.rmtree(case, ignore_errors=True)
    shutil.copytree(work, case)
    joined = b''
    for i, text in enumerate(dts):
        if i in edits:
            text = edits[i](text)
        (case / f'{i}.dts').write_text(text)
        subprocess.run(['dtc', '-q', '-I', 'dts', '-O', 'dtb', '-o', f'{i}.dtb', f'{i}.dts'], cwd=case, check=True)
        joined += (case / f'{i}.dtb').read_bytes()
    (case / 'dtb').write_bytes(joined)
    subprocess.run([magiskboot, 'repack', 'vendor_boot.img', 'new.img'], cwd=case, check=True, capture_output=True)
    shutil.copy(case / 'new.img', out / f'{name}.img')
    print(f'candidate {name}: {(out / f"{name}.img").stat().st_size} bytes')
