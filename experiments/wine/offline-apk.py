"""Stage already built local debug companions and the pinned graphics ZIP for a single APK."""
from pathlib import Path
import hashlib
import os
import shutil
import sys
import zipfile

pack, dest = map(Path, sys.argv[1:])
catalog = Path('app/src/main/assets/graphics.sha256').read_text().splitlines()
with zipfile.ZipFile(pack) as archive:
    assert len(archive.namelist()) == len(catalog)
    for row in catalog:
        digest, size, name = row.split()
        content = archive.read(name)
        if len(content) != int(size) or hashlib.sha256(content).hexdigest() != digest:
            raise ValueError(name)
dest.mkdir(parents=True, exist_ok=False)
for module in ('wine', 'box64'):
    with zipfile.ZipFile(f'{module}/build/outputs/apk/debug/{module}-debug.apk') as apk:
        for item in apk.namelist():
            if item.startswith(('lib/arm64-v8a/', 'assets/')):
                apk.extract(item, dest)
try:
    os.link(pack, dest / 'assets/graphics.zip')
except OSError:
    shutil.copyfile(pack, dest / 'assets/graphics.zip')
