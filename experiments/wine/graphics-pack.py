"""Build a local test pack on Debian 13 amd64. Use a fresh, disposable host-prefix.sh registry only."""
import hashlib
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import zipfile

root, prefix, output, catalog, editor = map(Path, sys.argv[1:])
wine = root / 'usr/lib/x86_64-linux-gnu/wine'
share = root / 'usr/share/wine'
pe = """actxprxy.dll advapi32.dll combase.dll comctl32.dll comdlg32.dll coml2.dll
compstui.dll explorer.exe gdi32.dll imm32.dll msimg32.dll msvcp60.dll msvcrt.dll
ole32.dll oleaut32.dll plugplay.exe propsys.dll rpcrt4.dll rpcss.exe sechost.dll
services.exe setupapi.dll shcore.dll shell32.dll shlwapi.dll svchost.exe ucrtbase.dll
user32.dll userenv.dll uxtheme.dll wevtsvc.dll win32u.dll windowscodecs.dll
wineboot.exe winemenubuilder.exe winex11.drv winspool.drv ws2_32.dll zlib1.dll
version.dll winmm.dll wininet.dll crypt32.dll oleacc.dll mpr.dll wintrust.dll
normaliz.dll imagehlp.dll psapi.dll shfolder.dll usp10.dll winhttp.dll""".split()
libs = """libX11.so.6 libXau.so.6 libXcomposite.so.1 libXcursor.so.1 libXdmcp.so.6
libXext.so.6 libXfixes.so.3 libXi.so.6 libXinerama.so.1 libXrandr.so.2 libXrender.so.1
libXxf86vm.so.1 libbrotlicommon.so.1 libbrotlidec.so.1 libbz2.so.1.0 libexpat.so.1
libfontconfig.so.1 libfreetype.so.6 libpng16.so.16 libxcb.so.1 libz.so.1""".split()
packages = """libx11-6 libxau6 libxcomposite1 libxcursor1 libxdmcp6 libxext6 libxfixes3
libxi6 libxinerama1 libxrandr2 libxrender1 libxxf86vm1 libbrotli1 libbz2-1.0 libexpat1
libfontconfig1 libfreetype6 libpng16-16t64 libxcb1 zlib1g fonts-dejavu-core""".split()


def registry(name):
    text = (prefix / name).read_text()
    host = re.search(r'^"ComputerName"="([^"]+)"', (prefix / 'system.reg').read_text(), re.M)[1]
    text = re.sub(re.escape(host), 'EASYEXE', text, flags=re.I)
    text = re.sub(r'(?im)^"MachineGuid"=.*\n', '', text)
    text = re.sub(r'(?ms)^\[Software\\\\EasyExeTest\].*?(?=^\[|\Z)', '', text)
    text = re.sub(r'(?i)(\\\\users\\\\)[^"\\\n]+', r'\g<1>easyexe', text)
    text = re.sub(r'(?m)^"USERNAME"=".*"', '"USERNAME"="easyexe"', text)
    if re.search(r'/home/|/tmp/|/dev/shm|/workspace/', text):
        raise ValueError('Use a clean registry')
    return text.encode()


with zipfile.ZipFile(output, 'w', zipfile.ZIP_DEFLATED) as archive, catalog.open('w') as manifest:
    def add(name, data):
        assert re.fullmatch('[a-zA-Z0-9_.-]+', name) and name not in archive.namelist()
        archive.writestr(name, data)
        print(hashlib.sha256(data).hexdigest(), len(data), name, file=manifest)

    for name in pe:
        add(name, (wine / 'x86_64-windows' / name).read_bytes())
    for name in ['win32u.so', 'winex11.so', 'winspool.so', 'ws2_32.so']:
        add(name, (wine / 'x86_64-unix' / name).read_bytes())
    for name in libs:
        add(name, (Path('/usr/lib/x86_64-linux-gnu') / name).read_bytes())
    for path in sorted((share / 'nls').glob('*.nls')):
        if path.name not in ('l_intl.nls', 'locale.nls', 'sortdefault.nls'):
            add(path.name, path.read_bytes())
    add('DejaVuSans.ttf', Path('/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf').read_bytes())
    for name in ['system.reg', 'user.reg', 'userdef.reg']:
        add(name, registry(name))
    add('timestamp', (prefix / '.update-timestamp').read_bytes())
    with tempfile.TemporaryDirectory() as tmp:
        shim = Path(tmp) / 'compat.so'
        subprocess.run(['cc', '-shared', '-fPIC', '-O2', '-nostdlib',
                        Path(__file__).with_name('x11-compat.c'), '-o', shim], check=True)
        add(shim.name, shim.read_bytes())
    notices = subprocess.check_output(['dpkg-query', '-W', *packages])
    for pkg in packages + ['libwine', 'libz-mingw-w64']:
        base = root if pkg not in packages else Path('/')
        notices += b'\n' + pkg.encode() + b'\n' + (base / 'usr/share/doc' / pkg / 'copyright').read_bytes()
    original = editor.read_bytes()
    if hashlib.sha256(original).hexdigest() != '37a62f7e891335a1e671f444cefe761fcd814a2fa1a3141fe2501d8433d8920b':
        raise ValueError('Expected official Notepad2 4.2.25 x64 portable ZIP with license')
    add('Notepad2.zip', original)
    add('NOTICES.txt', notices + Path('/usr/share/common-licenses/LGPL-2.1').read_bytes())
