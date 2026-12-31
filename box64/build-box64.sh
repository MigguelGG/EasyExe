#!/usr/bin/env bash
set -euo pipefail
ndk=$1 patch_file=$2 guest_src=$3 dest=$4/arm64-v8a assets=$5
work=$(mktemp -d "$6/box64.XXXXXXXX")
trap 'rm -rf -- "$work"' EXIT
cd "$work"
revision=2f130fab1d6e1a4ee8a71dc60cfdfcc839ad192a
digest=ce844041092de3f44316bd1c033a3cc10024e5f798c1a8e8a58f046c6d967981
archive=${BOX64_ARCHIVE:-"$work/box64.tar.gz"}
if [[ -z ${BOX64_ARCHIVE:-} ]]; then
    curl -fsSL --retry 3 "https://codeload.github.com/ptitSeb/box64/tar.gz/$revision" -o "$archive"
fi
echo "$digest  $archive" | sha256sum -c -
mkdir -p src "$dest" "$assets"
tar -xzf "$archive" --strip-components=1 -C src
patch -d src -p1 --fuzz=0 < "$patch_file"
export SOURCE_DATE_EPOCH=1785663119
cmake -S src -B build -G Ninja -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-29 -DANDROID=ON -DTERMUX=OFF \
    -DNOLOADADDR=ON -DBOX32=OFF -DARM_DYNAREC=ON -DNOGIT=ON -DCMAKE_BUILD_TYPE=Release
cmake --build build --target box64 -j3
llvm="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
engine="$dest/libeasyexe_box64.so"
guest="$dest/libeasyexe_x64.so"
"$llvm/llvm-strip" --strip-all -o "$engine" build/box64
"$llvm/clang" --target=x86_64-linux-gnu -fuse-ld=lld -nostdlib -static \
    -Wl,--build-id=none,-s,-z,noexecstack,-z,max-page-size=16384 "$guest_src" -o "$guest"
# Link against the host's x86-64 glibc ABI only. No host libraries are copied.
unix="$dest/libeasyexe_unix.so"
shared="$dest/libeasyexe_shared.so"
cc=("$llvm/clang" --target=x86_64-linux-gnu -fuse-ld=lld -nostdlib
    -Wl,--build-id=none,-s,-z,noexecstack,-z,max-page-size=16384,-z,now,-z,defs)
"${cc[@]}" -fPIC -shared -Os -Wl,-soname,libeasyexe_shared.so "$8" "$9" -o "$shared"
"${cc[@]}" -pie -Wl,--dynamic-linker=/lib64/ld-linux-x86-64.so.2 "$7" "$9" -o "$unix"
for elf in "$unix" "$shared"; do
    test "$("$llvm/llvm-readelf" -d "$elf" | sed -n 's/.*NEEDED.*\[\(.*\)\]/\1/p')" = "libc.so.6"
done
# Fail the build if the Android ABI acquires another runtime dependency.
test "$("$llvm/llvm-readelf" -d "$engine" | sed -n 's/.*NEEDED.*\[\(.*\)\]/\1/p' | LC_ALL=C sort | xargs)" = "libc.so libdl.so libm.so"
cat > "$assets/box64.properties" <<MANIFEST
version=0.4.4
wineLoader=1
wineServer=1
wineSigaction=1
wineGuestRx=1
sha256=$(sha256sum "$engine" | cut -d' ' -f1)
guestSha256=$(sha256sum "$guest" | cut -d' ' -f1)
unixSha256=$(sha256sum "$unix" | cut -d' ' -f1)
sharedSha256=$(sha256sum "$shared" | cut -d' ' -f1)
MANIFEST
