#!/usr/bin/env bash
# Linux x86-64 control only. Never send input to the caller's desktop.
set -euo pipefail
umask 077
[[ $(uname -m) == x86_64 && $# == 2 ]] || { echo "Usage: $0 <extracted Debian root> <Notepad2.exe>"; exit 2; }
src=$(realpath "$(dirname "$0")")
dist=$(realpath "$1")
exe=$(realpath "$2")
echo "c6086336a827a9852ee5cf6f46ffb7b1fccf82f194132a0c8a217d1240654f9f  $exe" | sha256sum -c -
work=$(mktemp -d)
unset TMPDIR  # Debian Wine frees its temporary directory string on startup.
export HOME="$work" XAUTHORITY="$work/auth" DISPLAY=:182
touch "$XAUTHORITY"
xauth add "$DISPLAY" . "$(mcookie)"
Xvfb "$DISPLAY" -nolisten tcp -auth "$XAUTHORITY" -screen 0 1024x720x24 >"$work/xlog" 2>&1 &
export XVFB_PID=$!
export WINEPREFIX="$work/session/prefix" WINEARCH=win64 WINEDLLOVERRIDES='mscoree,mshtml='
export WINESERVER="$dist/usr/lib/wine/wineserver64" WINELOADER="$dist/usr/lib/wine/wine64"
export WINEDLLPATH="$dist/usr/lib/x86_64-linux-gnu/wine"
cleanup() {
    "$WINESERVER" -k >/dev/null 2>&1 || true
    kill "$XVFB_PID" 2>/dev/null || true
    wait "$XVFB_PID" 2>/dev/null || true
    rm -rf -- "$work"
}
trap cleanup EXIT
sleep 1
kill -0 "$XVFB_PID"
xwininfo -root >/dev/null
bash "$src/host-prefix.sh" "$dist" "$work/session"
cp "$exe" "$WINEPREFIX/drive_c/Notepad2.exe"
printf 'texto\n' > "$WINEPREFIX/drive_c/editor.txt"
timeout 130 "$WINELOADER" 'C:\Notepad2.exe' 'C:\editor.txt' >"$work/editor.log" 2>&1 &
editor=$!
python3 "$src/editor-test.py" || { tail -20 "$work/editor.log"; exit 1; }
if [[ -n ${SCREENSHOT:-} ]]; then import -window root "$SCREENSHOT"; fi
"$WINESERVER" -k
wait "$editor" || true
