#!/usr/bin/env bash
# Native x86-64 Linux control. Keep Wine's files shared, only persist writable prefixes.
set -euo pipefail
umask 077
[[ $(uname -m) == x86_64 && $# == 2 ]] || { echo "Uso: $0 <pacotes-extraídos> <pasta-privada>" >&2; exit 2; }
dist=$(realpath "$1")/usr
work=$(realpath -m "$2")
bin="$dist/lib/wine"
dlls="$dist/lib/x86_64-linux-gnu/wine"
[[ -x "$bin/wine64" && -x "$bin/wineserver64" && -f "$dlls/x86_64-unix/ntdll.so" ]]
[[ -r "$dist/share/wine/wine/nls/l_intl.nls" && "$bin/wineserver" -ef "$bin/wineserver64" ]]
prefix="$work/prefix"
if [[ ! -e $work ]]; then
    mkdir -m 700 "$work"
    mkdir "$work/home" "$work/logs" "$prefix"
    echo 'Wine-10.0-amd64' > "$work/runtime"
fi
[[ -O "$work" && -O "$prefix" && ! -L "$prefix" && $(cat "$work/runtime") == Wine-10.0-amd64 ]]
[[ $(stat -c %a "$work") == 700 ]]
exec 9>"$work/lock"
flock -n 9 || exit 3
run() {
    local label=$1 expected=$2 code=0
    shift 2
    timeout -k 3 75 env -i HOME="$work/home" PATH=/usr/bin:/bin LANG=C.UTF-8 \
        DISPLAY="${DISPLAY:-}" XAUTHORITY="${XAUTHORITY:-$work/home/.Xauthority}" \
        WINEPREFIX="$prefix" WINEARCH=win64 WINEDEBUG=err+all WINEDLLOVERRIDES='mscoree,mshtml=' \
        WINESERVER="$bin/wineserver64" WINELOADER="$bin/wine64" WINEDLLPATH="$dlls" \
        "$@" >"$work/logs/$label.out" 2>"$work/logs/$label.err" 9>&- || code=$?
    echo "$label exit=$code" | tee "$work/logs/$label.status"
    if [[ $code != "$expected" ]]; then tail -10 "$work/logs/$label.err" >&2; exit 1; fi
}
run version 0 "$bin/wine64" --version
grep -Fx 'wine-10.0 (Debian 10.0~repack-6)' "$work/logs/version.out"
if [[ ! -f "$work/ready" ]]; then
    [[ $(df -Pk "$work" | awk 'END{print $4}') -gt 800000 ]] || { echo "Reserve 800 MiB." >&2; exit 1; }
    mkdir -p "$prefix/drive_c/windows/system32"
    cp "$dist/x86_64-w64-mingw32/lib/zlib1.dll" "$prefix/drive_c/windows/system32/"
    run init 0 "$bin/wine64" wineboot.exe --init
    run shutdown 0 "$bin/wineserver64" -w
fi
for file in system.reg user.reg userdef.reg drive_c/windows/system32/cmd.exe; do
    [[ -s "$prefix/$file" ]] || { echo "Prefixo incompleto: $file" >&2; exit 1; }
done
if [[ ! -f "$work/ready" ]]; then
    run write 0 "$bin/wine64" reg.exe add 'HKCU\Software\EasyExeTest' /v State /t REG_SZ /d persistent-x64 /f
    run flush 0 "$bin/wineserver64" -w
fi
run read 0 "$bin/wine64" reg.exe query 'HKCU\Software\EasyExeTest' /v State
grep -F 'persistent-x64' "$work/logs/read.out"
run console 47 "$bin/wine64" cmd.exe /d /c 'echo easyexe-windows-x64/1 %PROCESSOR_ARCHITECTURE% & exit /b 47'
tr -d '\r' < "$work/logs/console.out" | grep -Ex 'easyexe-windows-x64/1 AMD64 *'
run wait 0 "$bin/wineserver64" -w
touch "$work/ready"
