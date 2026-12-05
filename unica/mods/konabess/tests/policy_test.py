#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Apply the KonaBess policy to copies of the target policy; check rules, idempotence and init-style compilation."""
from pathlib import Path
import os
import shutil
import subprocess
import sys
import tempfile

root = Path(sys.argv[1])
mod = root / 'unica/mods/konabess'
source = root / 'out/target/dm3q/work_dir'
temp = Path(tempfile.mkdtemp(prefix='unica-konabess-policy.'))
work = temp / 'policy'
for partition in ('system/system', 'vendor', 'system_ext', 'product', 'odm'):
    src = source / partition / 'etc/selinux'
    if src.is_dir():
        shutil.copytree(src, work / partition / 'etc/selinux')
plat = work / 'system/system/etc/selinux'
vendor = work / 'vendor/etc/selinux/vendor_sepolicy.cil'
# A work_dir from a build with the removed Settings GPU worker: drop its blocks (a fresh build has none).
for path in (plat / 'plat_sepolicy.cil', vendor, plat / 'plat_file_contexts', plat / 'plat_property_contexts'):
    text, prefix = path.read_text(), ';' if path.suffix == '.cil' else '#'
    begin, end = f'{prefix} BEGIN UN1CA GPU', f'{prefix} END UN1CA GPU'
    if begin in text:
        before, tail = text.split(begin, 1)
        path.write_text(before.rstrip() + '\n' + tail.split(end, 1)[1])
installer = mod / 'install-policy.py'
subprocess.run([sys.executable, str(installer), str(work)], check=True)
first = {p.relative_to(work): p.read_bytes() for p in work.rglob('*') if p.is_file()}
subprocess.run([sys.executable, str(installer), str(work)], check=True)
assert first == {p.relative_to(work): p.read_bytes() for p in work.rglob('*') if p.is_file()}, 'Policy installer not idempotent'
policy, vpolicy = (plat / 'plat_sepolicy.cil').read_text(), vendor.read_text()
assert '(allow unica_konabess unica_konabess_block (blk_file (read write open getattr ioctl)))' in policy
assert '(allow unica_konabess unica_konabess_vbmeta (blk_file (read open getattr)))' in policy
assert '(allow unica_konabess vendor_sysfs_kgsl (file (read write open getattr)))' in vpolicy
assert '(allow init unica_konabess_block (blk_file (relabelto)))' in vpolicy
for forbidden in ('(allow unica_konabess emmcblk_device ', '(allow unica_konabess block_device (blk_file ',
                  '(allow system_app unica_konabess_block ', '(allow system_app unica_konabess_backup ',
                  '(allow unica_konabess self (capability ', '(allow system_app vendor_sysfs_kgsl '):
    assert forbidden not in policy and forbidden not in vpolicy, forbidden
contexts = (plat / 'plat_file_contexts').read_text()
assert '/dev/block/sda28 u:object_r:unica_konabess_block:s0' in contexts
assert 'sys.unica.konabess.request u:object_r:unica_konabess_prop:s0 exact string' in (plat / 'plat_property_contexts').read_text()
rc = (mod / 'system/etc/init/unica_konabess.rc').read_text()
assert 'seclabel u:r:unica_konabess:s0' in rc and '\n    capabilities\n' in rc and 'disabled' in rc
assert 'system/bin/unica-konabess 0 0 755 capabilities=0x0' in (mod / 'fs_config-system').read_text()
assert '/system/bin/unica-konabess u:object_r:unica_konabess_exec:s0' in (mod / 'file_context-system').read_text()
print('PASS policy idempotence, specific partition access, no generic block or capability grants')

# prophide is applied after konabess (alphabetical); its guarded hook keeps vbmeta readable.
prophide = (root / 'unica/mods/prophide/customize.sh').read_text()
assert 'unica_konabess_vbmeta' in prophide
with (plat / 'plat_sepolicy.cil').open('a') as f:
    if '(type prophide)' not in policy:
        f.write('\n(type prophide)\n(roletype object_r prophide)\n(typeattributeset domain (prophide))\n'
                '(allow prophide emmcblk_device (blk_file (read open getattr ioctl)))\n')
    f.write('(allow prophide unica_konabess_vbmeta (blk_file (read open getattr ioctl)))\n')

compiler = Path(os.environ.get('SECILC') or shutil.which('secilc') or '/nonexistent')
if not compiler.is_file():
    raise SystemExit('Set SECILC to an Android-compatible secilc before completing policy validation')
version = (work / 'vendor/etc/selinux/plat_sepolicy_vers.txt').read_text().strip()
inputs = [plat / 'plat_sepolicy.cil', plat / 'mapping' / (version + '.cil')]
for path in (plat / 'mapping' / (version + '.compat.cil'),
             work / 'system_ext/etc/selinux/system_ext_sepolicy.cil',
             work / 'system_ext/etc/selinux/mapping' / (version + '.cil'),
             work / 'product/etc/selinux/product_sepolicy.cil',
             work / 'product/etc/selinux/mapping' / (version + '.cil'),
             work / 'vendor/etc/selinux/plat_pub_versioned.cil', vendor,
             work / 'odm/etc/selinux/odm_sepolicy.cil'):
    if path.is_file():
        inputs.append(path)
subprocess.run([str(compiler), '-m', '-M', 'true', '-G', '-N', '-c', '30',
                '-o', str(temp / 'policy.bin'), '-f', str(temp / 'file_contexts.bin'),
                *map(str, inputs)], check=True)
print('PASS combined Android runtime SELinux compilation (-N, like init)')
shutil.rmtree(temp)
