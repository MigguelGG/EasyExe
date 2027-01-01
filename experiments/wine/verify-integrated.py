"""Compare the actual signed APK with the pinned graphics pack and freshly built modules."""
from pathlib import Path
import sys
import hashlib
from zipfile import ZipFile

apk, stage = map(Path, sys.argv[1:])
required = {'assets/wine/wine.inf', 'assets/graphics.zip', 'assets/box64.properties',
            'lib/arm64-v8a/libeasyexe_box64.so', 'lib/arm64-v8a/libwine_server.so'}
with ZipFile(apk) as package:
    names = package.namelist()
    cursor = package.read("dev/easyexe/x11/cursor.bdf")
    if hashlib.sha256(cursor).hexdigest() != "308e987d461e1458860e179467924566d7a0e1c4c7046d8abe0cb86271e6ca53":
        raise ValueError("Fonte X11 cursor divergente")
    if len(names) != len(set(names)) or package.testzip() or not required.issubset(names):
        raise ValueError('APK incompleto ou corrompido')
    for path in stage.rglob('*'):
        if path.is_file():
            name = path.relative_to(stage).as_posix()
            if package.read(name) != path.read_bytes():
                raise ValueError(f'Conteúdo divergente: {name}')
    if any('qemu' in name.lower() or name.endswith(('.py', '.deb')) for name in names):
        raise ValueError('Arquivo de laboratório no APK')
print(f'APK integrado verificado: {apk.stat().st_size} bytes')
