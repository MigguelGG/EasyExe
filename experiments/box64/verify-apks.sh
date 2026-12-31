#!/usr/bin/env bash
# Run from the repository root. Pass signed APKs explicitly for a release.
set -euo pipefail
tools="${ANDROID_HOME:?}/build-tools/35.0.0"
app=${1:-app/build/outputs/apk/debug/app-debug.apk}
module=${2:-box64/build/outputs/apk/debug/box64-debug.apk}
wine=${3:-}
signer() {
    "$tools/apksigner" verify --print-certs "$1" | sed -n 's/Signer #1 certificate SHA-256 digest: //p'
}
primary=$(signer "$app")
test -n "$primary"
for apk in "$app" "$module" ${wine:+"$wine"}; do
    test "$primary" = "$(signer "$apk")"
    "$tools/zipalign" -c -P 16 4 "$apk"
    echo "$(stat -c%s "$apk") bytes · $apk"
    "$tools/aapt" dump xmltree "$apk" AndroidManifest.xml | grep 'extractNativeLibs.*0xffffffff'
    unzip -l "$apk" | grep -E 'lib/|properties$|NOTICES'
done
python3 - "$app" "$module" "$wine" <<'PY'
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
    if b'wineSigaction=1' not in module.read('assets/box64.properties').splitlines():
        raise SystemExit('Missing Wine signal adapter flag')
    if b"wineGuestRx=1" not in module.read("assets/box64.properties").splitlines():
        raise SystemExit("Missing guest RX adapter flag")
    if not module.read('assets/BOX64-NOTICES.txt').startswith(b'Box64 0.4.4'):
        raise SystemExit('Missing license notices')
    if any('libwine_' in name for name in app.namelist() + module.namelist()):
        raise SystemExit('Unexpected Wine duplicate')
    if sys.argv[3]:
        with zipfile.ZipFile(sys.argv[3]) as wine:
            expected = {'lib/arm64-v8a/libwine_' + key + '.so' for key in ('loader','ntdll','unwind','lzma','server')}
            if {name for name in wine.namelist() if name.startswith('lib/')} != expected:
                raise SystemExit('Wrong Wine payload')
            for name in ('l_intl.nls', 'locale.nls', 'sortdefault.nls'):
                if not wine.read('assets/wine/' + name):
                    raise SystemExit('Missing Wine NLS data')
            for name in ('libwine-NOTICES','libunwind8-NOTICES','liblzma5-NOTICES','LGPL-2.1'):
                if not wine.read('assets/' + name + '.txt'):
                    raise SystemExit('Missing Wine notices')
            guests = {'assets/wine/' + name for name in
                      ('ntdll.dll', 'kernel32.dll', 'kernelbase.dll', 'apisetschema.dll', 'ping.exe')}
            if {name for name in wine.namelist() if name.lower().endswith(('.exe','.dll'))} != guests:
                raise SystemExit('Unexpected Wine guest set')
            if any(not wine.read(name).startswith(b'MZ') for name in guests):
                raise SystemExit('Invalid PE header')
            if any('qemu' in name.lower() or name.endswith(('.deb','.xz')) for name in wine.namelist()):
                raise SystemExit('Unexpected host test files')
PY
