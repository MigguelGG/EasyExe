"""Compare the actual signed APK with the pinned graphics pack and freshly built modules."""
from pathlib import Path
import sys
from zipfile import ZipFile

apk, stage = map(Path, sys.argv[1:])
required = {'assets/wine/wine.inf', 'assets/graphics.zip', 'assets/box64.properties',
            'lib/arm64-v8a/libeasyexe_box64.so', 'lib/arm64-v8a/libwine_server.so'}
with ZipFile(apk) as package:
    names = package.namelist()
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
