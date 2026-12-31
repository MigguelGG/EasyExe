"""Linux-only reproduction of the Bionic loader and Wine's automatic boot.
Usage: python3 experiments/wine/notepad2-arm64.py QEMU BIONIC DEBIAN_ROOT NOTEPAD2
Requires the debug Box64 APK, prepared Wine Lab and extracted Debian guest files.
"""
import hashlib
import os
from pathlib import Path
import resource
import shlex
import shutil
import signal
import subprocess
import sys
import tempfile
import time
import zipfile


def stop_relay(relay):
    # Wine can detach helper processes using setsid. Match only this unique
    # laboratory argv[0] and this uid, never a process name shared by other tests.
    for cmd in Path('/proc').glob('[0-9]*/cmdline'):
        try:
            if cmd.stat().st_uid != os.getuid():
                continue
            args = cmd.read_bytes().split(b'\0')
            if args[1:3] == [b'-0', os.fsencode(relay)]:
                os.kill(int(cmd.parent.name), signal.SIGKILL)
        except (PermissionError, ProcessLookupError, FileNotFoundError):
            continue


def main():
    qemu, sysroot, deb, editor = [Path(arg).resolve(strict=True) for arg in sys.argv[1:]]
    if hashlib.sha256(editor.read_bytes()).hexdigest() != 'c6086336a827a9852ee5cf6f46ffb7b1fccf82f194132a0c8a217d1240654f9f':
        raise SystemExit('Expected official Notepad2 portable 4.2.25 x64')
    os.umask(0o077)
    resource.setrlimit(resource.RLIMIT_CORE, (0, 0))
    work = Path(tempfile.mkdtemp(prefix='ee30-'))
    print('Logs and prefix:', work, flush=True)
    guest = deb / 'usr/lib/x86_64-linux-gnu/wine'
    pe = guest / 'x86_64-windows'
    lib = work / 'lib/wine'
    lib.mkdir(parents=True)
    (work / 'share').symlink_to(deb / 'usr/share')
    (lib / 'wine64').symlink_to(deb / 'usr/lib/wine/wine64')
    (lib / 'wineserver64').symlink_to(deb / 'usr/lib/wine/wineserver64')
    payload = Path('wine/build/payload/lib/arm64-v8a').resolve(strict=True)
    for name, file in [('liblzma.so.5', 'lzma'), ('libunwind.so.8', 'unwind')]:
        (work / name).symlink_to(payload / ('libwine_' + file + '.so'))
    prefix = work / 'p'
    drive = prefix / 'drive_c'
    system = drive / 'windows/system32'
    system.mkdir(parents=True)
    (prefix / 'dosdevices').mkdir()
    (prefix / 'dosdevices/c:').symlink_to('../drive_c')
    shutil.copyfile(editor, drive / 'Notepad2.exe')
    for file in pe.iterdir():
        if file.suffix in ('.exe', '.dll', '.drv'):
            (system / file.name).symlink_to(file)
    for name in ('wineboot.exe', 'winspool.drv', 'zlib1.dll', 'msvcp60.dll', 'services.exe'):
        if not (system / name).is_file():
            raise SystemExit('Missing ' + name)
    engine = work / 'box64'
    with zipfile.ZipFile('box64/build/outputs/apk/debug/box64-debug.apk') as apk:
        engine.write_bytes(apk.read('lib/arm64-v8a/libeasyexe_box64.so'))
    engine.chmod(0o500)
    relay = work / 'relay'
    args = [qemu, '-0', relay, '-R', '512G', '-L', sysroot, '-E',
            'LD_LIBRARY_PATH=' + str(sysroot / 'system/lib64'), engine]
    relay.write_text('#!/bin/sh\nexec ' + shlex.join(map(str, args)) + ' "$@"\n')
    relay.chmod(0o500)
    env = dict(HOME=work, TMPDIR=work, LANG='C', WINEPREFIX=prefix,
               WINELOADER=lib / 'wine64', WINESERVER=lib / 'wineserver64',
               WINEDLLPATH=guest, WINEDEBUG='+loaddll,+wineboot',
               BOX64_EASYEXE_WINE='10.0~repack-6', BOX64_LD_LIBRARY_PATH=work,
               BOX64_EMULATED_LIBS='liblzma.so.5:libunwind.so.8', BOX64_NOBANNER='1',
               BOX64_NORCFILES='1', BOX64_DYNACACHE='0', BOX64_SYSINFO_CACHED='1',
               BOX64_TRACE_FILE='stderr', BOX64_DYNAREC='0', BOX64_LOG='0',
               BOX64_SHOWSEGV='1', BOX64_SHOWBT='1')
    children = []
    try:
        with (work / 'server.log').open('wb') as log:
            server = subprocess.Popen([relay, env['WINESERVER'], '-f', '-p0', '-d1'],
                                      env=env, stderr=log, start_new_session=True)
            children.append(server)
            for _ in range(500):
                if server.poll() is not None:
                    raise SystemExit('Server stopped')
                if b'EasyExe: glibc SIGCHLD installed' in (work / 'server.log').read_bytes():
                    break
                time.sleep(.02)
            else:
                raise SystemExit('Server startup timeout')
            with (work / 'client.log').open('wb') as out:
                client = subprocess.Popen([relay, env['WINELOADER'], r'C:\Notepad2.exe'],
                                          env=dict(env, WINELOADERNOEXEC='1'),
                                          stderr=out, start_new_session=True)
                children.append(client)
                print('Client exit:', client.wait(timeout=60), flush=True)
            print('Server exit:', server.wait(timeout=12))
    except subprocess.TimeoutExpired as exc:
        raise SystemExit(f'Timeout after {exc.timeout}s: {exc.cmd[1]}')
    finally:
        for child in reversed(children):
            try:
                os.killpg(child.pid, signal.SIGKILL)
            except ProcessLookupError:
                pass
            child.wait()
        stop_relay(relay)
    # A clean exit alone does not prove that a usable window appeared.
    raise SystemExit('No Android display backend. Inspect boot, child exits and faults in logs.')


if __name__ == '__main__':
    main()
