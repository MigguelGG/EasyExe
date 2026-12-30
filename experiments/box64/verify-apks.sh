#!/usr/bin/env bash
# Run from the repository root after both debug builds.
set -euo pipefail
tools="${ANDROID_HOME:?}/build-tools/35.0.0"
app=app/build/outputs/apk/debug/app-debug.apk
module=box64/build/outputs/apk/debug/box64-debug.apk
signer() {
    "$tools/apksigner" verify --print-certs "$1" | sed -n 's/Signer #1 certificate SHA-256 digest: //p'
}
primary=$(signer "$app")
test -n "$primary" && test "$primary" = "$(signer "$module")" || exit 1
for apk in "$app" "$module"; do
    echo "$(stat -c%s "$apk") bytes · $apk"
    "$tools/aapt" dump xmltree "$apk" AndroidManifest.xml | grep 'extractNativeLibs.*0xffffffff'
    unzip -l "$apk" | grep -E 'lib/|properties$|NOTICES'
done
python3 - "$app" "$module" <<'PY'
import sys, zipfile
with zipfile.ZipFile(sys.argv[1]) as app, zipfile.ZipFile(sys.argv[2]) as module:
    if any('qemu' in name.lower() for name in app.namelist() + module.namelist()):
        raise SystemExit('Unexpected QEMU content in APK')
    if any('libeasyexe_box64' in name or 'libeasyexe_x64' in name for name in app.namelist()):
        raise SystemExit('Optional component duplicated in main APK')
    expected = {'lib/arm64-v8a/libeasyexe_box64.so', 'lib/arm64-v8a/libeasyexe_x64.so'}
    expected.update({'lib/arm64-v8a/libeasyexe_unix.so', 'lib/arm64-v8a/libeasyexe_shared.so'})
    if {name for name in module.namelist() if name.startswith('lib/')} != expected:
        raise SystemExit('Unexpected module ABI or dependencies')
    if not module.read('assets/BOX64-NOTICES.txt').startswith(b'Box64 0.4.4'):
        raise SystemExit('Missing license notices')
PY
