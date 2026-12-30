#!/usr/bin/env bash
# Test-only, no image mounting, no Bionic libraries copied into an APK.
set -euo pipefail
out=${1:?Supply the absolute path to a new AOSP sysroot}
mkdir -p "$out/system/bin" "$out/system/lib64"
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
revision=98857cec0a64b4524a3d1acfa9848dd7a8f3487b
curl --retry 3 -fsSL "https://android.googlesource.com/platform/prebuilts/runtime/+/$revision/mainline/runtime/apex/com.android.runtime-arm64.apex?format=TEXT" -o "$work/runtime.b64"
base64 -d "$work/runtime.b64" > "$work/runtime.apex"
echo "83bf0dce249728dae48149b80d28b48115c54adad95a352120d58a6ac669d1fc  $work/runtime.apex" | sha256sum -c -
unzip -p "$work/runtime.apex" apex_payload.img > "$work/runtime.img"
extract() {
    debugfs -R "dump $1 \"$2\"" "$work/runtime.img"
    test -s "$2"
}
extract /bin/linker64 "$out/system/bin/linker64"
chmod +x "$out/system/bin/linker64"
for lib in libc libdl libm; do
    extract "/lib64/bionic/$lib.so" "$out/system/lib64/$lib.so"
done
