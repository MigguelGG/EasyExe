#!/usr/bin/env bash
set -euo pipefail
llvm="${1:?NDK}/toolchains/llvm/prebuilt/linux-x86_64/bin"
out="${2:?output.exe}"
src=$(dirname "$0")
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
cat "$src/kernel32.def" > "$work/child.def"
printf '\n%s\n' GetCommandLineW GetModuleFileNameW CreateProcessW WaitForSingleObject GetExitCodeProcess CloseHandle >> "$work/child.def"
"$llvm/llvm-dlltool" -m i386:x86-64 -d "$work/child.def" -l "$work/child.lib"
"$llvm/clang" --target=x86_64-pc-windows-msvc -Os -ffreestanding -fno-stack-protector -c "$src/child.c" -o "$work/child.obj"
"$llvm/lld-link" /timestamp:0 /entry:entry /nodefaultlib /subsystem:console /out:"$out" "$work/child.obj" "$work/child.lib"
