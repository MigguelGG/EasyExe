#!/usr/bin/env bash
# Debian amd64 guest files only. Never install a Debian package on the host.
set -euo pipefail
cd "$(dirname "$0")"
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
download() {
    local path=$1 hash=$2 out="$work/${1##*/}"
    if [[ -n ${WINE_DEBS:-} ]]; then
        cp "$WINE_DEBS/${path##*/}" "$out"
    else
        curl -fsSL --retry 2 "https://deb.debian.org/debian/pool/main/$path" -o "$out"
    fi
    echo "$hash  $out" | sha256sum -c -
}
download w/wine/wine64_10.0~repack-6_amd64.deb 4cdf8319d873c13210815c1aac18859a56ea21b0b2d35a3388dab881464ed488
download w/wine/libwine_10.0~repack-6_amd64.deb 702c99d2fbaef2a4966667e0cdabd477ed1754c1b3b5d4476606eaf5fd6e1444
download libu/libunwind/libunwind8_1.8.1-0.1_amd64.deb db21a86dd05c93413f0ef36282a9c64d32410d240f332273a53be1408bec1f62
download x/xz-utils/liblzma5_5.8.1-1+deb13u2_amd64.deb b38acab30f295bf1066a6632e31cbd0a1980f2924b38040cda131d5dea5384ec

# Keep corresponding Wine source next to the APK for redistribution.
download w/wine/wine_10.0~repack-6.dsc 473ba1ffd6f51ed3025d1d041edc94296e7bfbc6a82baafd660c841fbd7a5453
download w/wine/wine_10.0~repack.orig.tar.xz e87ff2971c9b2e79fc63341f044d7513e66f3c3782b49609746428caa87c6ee6
download w/wine/wine_10.0~repack-6.debian.tar.xz 2a8343e7da627528a348e591fcf4531a9935512d771f896226b5f375d4898679

lib=build/payload/lib/arm64-v8a
assets=build/payload/assets
mkdir -p "$lib" "$assets/wine" build/source
cp "$work"/wine_*.{dsc,xz} build/source/
cp prepare.sh ../experiments/wine/{ping.c,kernel32.def} build/source/
for pkg in wine64 libunwind8 liblzma5; do
    dpkg-deb -x "$work"/"$pkg"_*.deb "$work"
done
base=usr/lib/x86_64-linux-gnu
dpkg-deb --fsys-tarfile "$work"/libwine_*.deb | tar -xC "$work" \
    "./$base/wine/x86_64-unix/ntdll.so" ./usr/share/wine/wine.inf ./usr/share/doc/libwine/copyright ./usr/share/wine/nls \
    "./$base/wine/x86_64-windows/"{ntdll,kernel32,kernelbase,apisetschema}.dll "./$base/wine/x86_64-windows/wineboot.exe"
cp "$work/usr/share/wine/wine.inf" "$assets/wine/"
echo "8d7db4129d52e45b01cae2a016fea60dd61965a24594b7281d1b7981618b5243  $assets/wine/wine.inf" | sha256sum -c -
cp "$work/usr/lib/wine/wine64" "$lib/libwine_loader.so"
cp "$work/usr/lib/wine/wineserver64" "$lib/libwine_server.so"
cp "$work/usr/share/wine/nls/"{l_intl,locale,sortdefault}.nls "$assets/wine/"
cp "$work/$base/wine/x86_64-unix/ntdll.so" "$lib/libwine_ntdll.so"
cp -L "$work/$base/libunwind.so.8" "$lib/libwine_unwind.so"
cp -L "$work/$base/liblzma.so.5" "$lib/libwine_lzma.so"
for pkg in libwine libunwind8 liblzma5; do
    cp "$work/usr/share/doc/$pkg/copyright" "$assets/$pkg-NOTICES.txt"
done
cp /usr/share/common-licenses/LGPL-2.1 "$assets/LGPL-2.1.txt"
# Fixed guest test only. No Windows installer or arbitrary PE entry point.
cp "$work/$base/wine/x86_64-windows/"*.dll "$assets/wine/"
llvm="${1:?NDK directory}/toolchains/llvm/prebuilt/linux-x86_64/bin"
"$llvm/llvm-dlltool" -m i386:x86-64 -d ../experiments/wine/kernel32.def -l "$work/kernel32.lib"
"$llvm/clang" --target=x86_64-pc-windows-msvc -Os -ffreestanding -fno-stack-protector \
    -c ../experiments/wine/ping.c -o "$work/ping.obj"
"$llvm/lld-link" /timestamp:0 /entry:entry /nodefaultlib /subsystem:console \
    /out:"$assets/wine/ping.exe" "$work/ping.obj" "$work/kernel32.lib"
# Keep the incomplete wineboot dependency set host-only.
mkdir -p build/host/x86_64-windows build/host/nls
cp -r "$work/usr/share/wine/nls/." build/host/nls/
cp "$work/usr/lib/wine/wineserver64" build/host/
cp "$work/$base/wine/x86_64-windows/"* build/host/x86_64-windows/
