"""Local authenticated X11 transport for Termux:X11 or a disposable Linux Xvfb."""
import argparse
import asyncio
import hmac
import os
from pathlib import Path
import secrets
import struct
import tempfile

NUMBER = 131
AUTH = b'MIT-MAGIC-COOKIE-1'


async def pump(reader, writer):
    while data := await reader.read(65536):
        writer.write(data)
        await writer.drain()


async def serve(path, cookie, reader, client):
    upstream = None
    tasks = []
    try:
        # Do not let a local TCP client inherit trusted Unix socket credentials.
        setup = await asyncio.wait_for(reader.readexactly(48), 4)
        if setup[:1] != b'l' or struct.unpack_from('<4H', setup, 2) != (11, 0, len(AUTH), 16):
            return
        if setup[12:30] != AUTH or not hmac.compare_digest(setup[32:], cookie):
            return
        source, upstream = await asyncio.wait_for(asyncio.open_unix_connection(path), 4)
        upstream.write(setup)
        tasks = [asyncio.create_task(pump(reader, upstream)), asyncio.create_task(pump(source, client))]
        await asyncio.wait(tasks, return_when=asyncio.FIRST_COMPLETED)
    except (OSError, asyncio.IncompleteReadError, asyncio.TimeoutError):
        pass
    finally:
        client.close()
        if upstream:
            upstream.close()
        for task in tasks:
            task.cancel()
        await asyncio.gather(*tasks, return_exceptions=True)


async def main(lab):
    os.umask(0o077)
    path = Path('/tmp' if lab else os.environ['TMPDIR']) / f'.X11-unix/X{NUMBER}'
    if path.exists():
        raise SystemExit(f'Display :{NUMBER} ocupado')
    cookie = secrets.token_bytes(16)
    with tempfile.TemporaryDirectory() as tmp:
        auth = Path(tmp) / 'Xauthority'
        # FamilyWild, one display number, authorization name and data.
        fields = (b'', str(NUMBER).encode(), AUTH, cookie)
        auth.write_bytes(b'\xff\xff' + b''.join(struct.pack('>H', len(v)) + v for v in fields))
        slots = asyncio.Semaphore(32)

        async def connect(reader, writer):
            if slots.locked():
                writer.close()
                return
            async with slots:
                await serve(path, cookie, reader, writer)

        async with await asyncio.start_server(connect, '127.0.0.1', 6000 + NUMBER) as server:
            cmd = ['Xvfb', ':131', '-screen', '0', '1024x720x24'] if lab else ['termux-x11', ':131']
            process = await asyncio.create_subprocess_exec(*cmd, '-nolisten', 'tcp', '-auth', str(auth),
                                                           '-noreset', env=dict(os.environ, XAUTHORITY=str(auth)))
            try:
                for _ in range(100):
                    if process.returncode is not None:
                        raise SystemExit(f'Servidor terminou com {process.returncode}')
                    if path.is_socket() and path.stat().st_uid == os.getuid():
                        break
                    await asyncio.sleep(.1)
                else:
                    raise SystemExit(f'Socket indisponível: {path}')
                if lab:
                    print(auth, flush=True)
                else:
                    print('Chave temporária para CONFIG > TESTAR X11 (não compartilhe):', cookie.hex(), flush=True)
                await process.wait()
            finally:
                if process.returncode is None:
                    process.terminate()
                    try:
                        await asyncio.wait_for(process.wait(), 3)
                    except asyncio.TimeoutError:
                        process.kill()
                        await process.wait()


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--xvfb', action='store_true', help='controle Linux, sem Termux')
    try:
        asyncio.run(main(parser.parse_args().xvfb))
    except KeyboardInterrupt:
        pass
