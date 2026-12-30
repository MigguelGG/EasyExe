#!/usr/bin/env bash
# Manual host experiment. Do not use on Android or against an existing prefix.
set -euo pipefail
ulimit -c 0
cd "$(dirname "$0")/.."
qemu=$(realpath "${1:?qemu-aarch64}")
sysroot=$(realpath "${2:?AOSP Bionic sysroot}")
lab=$(mktemp -d)
echo "Resultados em $lab"
# Reproduce the installed Debian data path resolved relative to the real loader.
mkdir -p "$lab/lib/native" "$lab/rt/x86_64-unix"
unzip -jq box64/build/outputs/apk/debug/box64-debug.apk 'lib/*/libeasyexe_box64.so' -d "$lab/lib/native"
unzip -jq wine/build/outputs/apk/debug/wine-debug.apk 'lib/*/*.so' -d "$lab/lib/native"
mkdir -p "$lab/share/wine"
cp -r wine/build/host/{x86_64-windows,wineserver64} "$lab/rt/"
cp -r wine/build/host/nls "$lab/share/wine/"
cd "$lab"
chmod 500 lib/native/*.so rt/wineserver64
ln -s "$lab/lib/native/libwine_loader.so" rt/wine64
ln -s "$lab/lib/native/libwine_ntdll.so" rt/x86_64-unix/ntdll.so
ln -s "$lab/lib/native/libwine_unwind.so" rt/libunwind.so.8
ln -s "$lab/lib/native/libwine_lzma.so" rt/liblzma.so.5
for test in version boot second-entry; do
    mkdir "$test"
    args=(wineboot.exe --init)
    extra=()
    if [[ $test == version ]]; then args=(--version); fi
    if [[ $test == second-entry ]]; then extra=(WINELOADERNOEXEC=1); fi
    prefix="$lab/$test/prefix"
    exit_code=0
    timeout -k 2s 12s env -i HOME="$lab/$test" TMPDIR="$lab/$test" LANG=C \
        BOX64_NOBANNER=1 BOX64_NORCFILES=1 BOX64_DYNACACHE=0 BOX64_SYSINFO_CACHED=1 \
        BOX64_TRACE_FILE=stderr BOX64_DYNAREC=0 BOX64_LOG=1 BOX64_LD_LIBRARY_PATH="$lab/rt" \
        BOX64_EMULATED_LIBS=liblzma.so.5:libunwind.so.8 WINEDLLPATH="$lab/rt" \
        WINEPREFIX="$prefix" WINELOADER="$lab/rt/wine64" WINESERVER="$lab/rt/wineserver64" \
        "${extra[@]}" "$qemu" -L "$sysroot" -E LD_LIBRARY_PATH="$sysroot/system/lib64" \
        "$lab/lib/native/libeasyexe_box64.so" "$lab/rt/wine64" "${args[@]}" \
        >"$test/stdout" 2>"$test/stderr" || exit_code=$?
    echo "$exit_code" > "$test/exit"
    echo "$test · exit=$exit_code"
    cat "$test/stdout"
    grep -E 'Using emulated|wine:|err:|Pointer tag|uncaught target' "$test/stderr" || true
    if [[ $test == version ]]; then
        [[ $exit_code == 0 ]] && grep -Fx 'wine-10.0 (Debian 10.0~repack-6)' "$test/stdout" >/dev/null || exit 1
    elif [[ $exit_code == 0 && -s $prefix/system.reg && -s $prefix/user.reg && -d $prefix/drive_c/windows ]]; then
        echo "Estrutura inicial presente. Verifique o prefixo antes de prosseguir."
        exit 0
    fi
done
echo "Inicialização do prefixo não confirmada." >&2
exit 1
