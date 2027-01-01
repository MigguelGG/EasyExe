"""Linux laboratory. Present the Android loopback transport as a Unix display to XCB."""
import argparse
import asyncio
import os
from pathlib import Path
import socket
import tempfile


async def pump(source, sink):
    while data := await source.read(65536):
        sink.write(data)
        await sink.drain()


async def forward(reader, client):
    tasks = []
    remote = None
    try:
        source, remote = await asyncio.open_connection('127.0.0.1', 6131)
        tasks = [asyncio.create_task(pump(source, client)), asyncio.create_task(pump(reader, remote))]
        await asyncio.wait(tasks, return_when=asyncio.FIRST_COMPLETED)
    except OSError:
        pass
    finally:
        client.close()
        if remote:
            remote.close()
        for task in tasks:
            task.cancel()
        await asyncio.gather(*tasks, return_exceptions=True)


async def main(abstract):
    os.umask(0o077)
    path = Path('/tmp/.X11-unix/X132')
    auth = Path(os.environ['XAUTHORITY'])
    if auth.stat().st_uid != os.getuid() or auth.stat().st_mode & 0o077:
        raise SystemExit('Use the private file from x11-server.py --xvfb')
    record = auth.read_bytes()
    if not record.startswith(b'\xff\xff\0\0\0\x03131\0\x12MIT-MAGIC-COOKIE-1\0\x10') or len(record) != 47:
        raise SystemExit('Unexpected authority')
    with tempfile.TemporaryDirectory() as tmp:
        alias = Path(tmp) / 'Xauthority'
        alias.write_bytes(record[:6] + b'132' + record[9:])
        # bind manually so asyncio cannot remove another process's socket
        with socket.socket(socket.AF_UNIX, socket.SOCK_STREAM) as sock:
            sock.bind(("\0" if abstract else "") + str(path))
            try:
                async with await asyncio.start_unix_server(forward, sock=sock) as server:
                    print(alias, flush=True)
                    await server.serve_forever()
            finally:
                if not abstract:
                    path.unlink(missing_ok=True)


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--abstract', action='store_true', help='use a Linux abstract socket like Android')
    try:
        asyncio.run(main(parser.parse_args().abstract))
    except KeyboardInterrupt:
        pass
