#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Host tests for the KonaBess helper. Needs dtc, an x86_64 magiskboot and the stock firmware.
set -euo pipefail
HERE=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
ROOT=$(cd "$HERE/../../../.." && pwd)
AVB="$ROOT/external/android-tools/vendor/avb/libavb"
STOCK="${1:-$ROOT/out/fw/SM-S918B_EUX/kernel/vendor_boot.img}"
MAGISKBOOT="${MAGISKBOOT:-$ROOT/unica/mods/rezoss/ksu-next/magiskboot}"
WORK=$(mktemp -d /tmp/unica-konabess-tests.XXXXXX)
CXX=(c++ -std=c++17 -O2 -DAVB_COMPILATION -I"$AVB" -I"$AVB/crypto" -Wall -Wextra -Werror -Wno-unused-function)
cc -O2 -DAVB_COMPILATION -I"$AVB" -I"$AVB/crypto" -c "$AVB/crypto/sha256_impl.c" -o "$WORK/sha.o"
install -m 0755 "$MAGISKBOOT" "$WORK/magiskboot"
python3 "$HERE/make-candidates.py" "$STOCK" "$WORK/magiskboot" "$WORK/candidates"
"${CXX[@]}" "$HERE/plan_test.cpp" "$WORK/sha.o" -o "$WORK/plan-test"
"$WORK/plan-test" "$STOCK" "$WORK/candidates"
for image in edit add grow shift; do
    # avbtool resolves the hash descriptor by partition name.
    mkdir -p "$WORK/avb/$image"; cp "$WORK/candidates/$image.target.img" "$WORK/avb/$image/vendor_boot.img"
    python3 "$ROOT/external/android-tools/vendor/avb/avbtool.py" verify_image --image "$WORK/avb/$image/vendor_boot.img" >/dev/null
    echo "PASS avbtool verify_image ($image target, hash descriptor matches)"
done
"${CXX[@]}" -DKONABESS_TEST "$HERE/../native/worker.cpp" "$WORK/sha.o" -o "$WORK/worker-test"
"$WORK/worker-test" "$STOCK" "$WORK/candidates" "$WORK/worker"
python3 - "$WORK/worker/cache/rollback.zip" <<'PY'
import hashlib, sys, zipfile
with zipfile.ZipFile(sys.argv[1]) as z:
    assert z.testzip() is None
    assert hashlib.sha256(z.read('original.img')).hexdigest() == z.read('original.sha256').decode()
    assert b'/tmp/unica-konabess-rollback/restore' in z.read('META-INF/com/google/android/update-binary')
print('PASS recovery ZIP integrity and updater entry')
PY
python3 "$HERE/policy_test.py" "$ROOT"
echo "Test output retained at $WORK"
