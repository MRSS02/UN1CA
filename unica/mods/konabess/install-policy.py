#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Install the KonaBess helper policy; preserve existing consumers of the two relabelled block nodes."""
from pathlib import Path
import hashlib
import re
import sys

work = Path(sys.argv[1])
source = Path(__file__).resolve().parent / 'selinux'
platform = work / 'system/system/etc/selinux'
vendor = work / 'vendor/etc/selinux/vendor_sepolicy.cil'
TAG = 'UN1CA KONABESS'
for required in ('(type emmcblk_device)', '(type vendor_sysfs_kgsl)', '(type vendor_sysfs_kgsl_gpuclk)', '(type vendor_sysfs_kgsl_gpubusy)'):
    if required not in vendor.read_text():
        raise SystemExit(f'KonaBess helper: unsupported vendor policy, missing {required}')

def strip(old, prefix):
    begin, end = f'{prefix} BEGIN {TAG}', f'{prefix} END {TAG}'
    if begin in old:
        before, tail = old.split(begin, 1)
        if end not in tail:
            raise SystemExit('KonaBess helper: incomplete previous policy block')
        _, after = tail.split(end, 1)
        old = before + after
    return old.rstrip()

plat = platform / 'plat_sepolicy.cil'
plat_old, vendor_old = strip(plat.read_text(), ';'), strip(vendor.read_text(), ';')
labels = ('unica_konabess_block', 'unica_konabess_vbmeta')
# Keep every existing emmcblk_device consumer (vold, recovery tools, prophide if
# applied earlier, ...) working on sda28/sde20 after they get specific labels.
# Only simple positive attribute lists are cloned; anything else is refused.
extra = []
for line in (plat_old + '\n' + vendor_old).splitlines():
    if re.search(r'\bemmcblk_device\b', line):
        match = re.fullmatch(r'\(typeattributeset (\S+) \(([^()]*)\)\)', line)
        if line.startswith('(typeattributeset '):
            if not match or set(match[2].split()) & {'and', 'or', 'not', 'all'}:
                raise SystemExit('KonaBess helper: unsupported block attribute expression')
            extra.append(f'(typeattributeset {match[1]} ({" ".join(labels)}))')
        elif re.match(r'^\(allowx? \S+ emmcblk_device ', line):
            extra.extend(line.replace(' emmcblk_device ', f' {label} ', 1) for label in labels)
extra += ['(allow init emmcblk_device (blk_file (relabelfrom)))'] + [f'(allow init {label} (blk_file (relabelto)))' for label in labels]

def block(payload, prefix):
    return f'\n\n{prefix} BEGIN {TAG}\n{payload.rstrip()}\n{prefix} END {TAG}\n'

updates = {
    plat: plat_old + block((source / 'konabess.cil').read_text(), ';'),
    vendor: vendor_old + block('\n'.join(dict.fromkeys(extra)) + '\n' + (source / 'vendor.cil').read_text(), ';'),
}
for name, dest in [('file_contexts', 'plat_file_contexts'), ('property_contexts', 'plat_property_contexts')]:
    target = platform / dest
    updates[target] = strip(target.read_text(), '#') + block((source / name).read_text(), '#')
for target, value in updates.items():
    target.write_text(value)
# A changed hash makes init recompile the split policy instead of using the precompiled one.
identifier = hashlib.sha256(plat.read_bytes() + vendor.read_bytes()).hexdigest()
(platform / 'plat_sepolicy_and_mapping.sha256').write_text(identifier + '\n')
print('Installed KonaBess helper domain, request IPC, /cache backup and two specific block labels')
