"""Run ONLY on a private Xvfb with the disposable editor.txt fixture open."""
import ctypes as c
import os
from pathlib import Path
import re
import subprocess
import time

def tree():
    return subprocess.check_output(['xwininfo', '-root', '-tree'], text=True)

if os.environ.get('DISPLAY') != ':182' or 'Xvfb' not in Path('/proc/' + str(int(os.environ['XVFB_PID'])) + '/comm').read_text():
    raise SystemExit('Requires the isolated test display')
path = Path(os.environ['WINEPREFIX']) / 'drive_c/editor.txt'
if path.read_bytes() != b'texto\n':
    raise SystemExit('Unexpected fixture')
for _ in range(90):
    match = re.search(r'(0x[0-9a-f]+) "editor.txt - Notepad2": \("notepad2.exe" "notepad2.exe"\)', tree())
    if match:
        break
    time.sleep(1)
if not match:
    raise SystemExit('No editor window')
print(match[0])
x = c.CDLL('libX11.so.6')
xt = c.CDLL('libXtst.so.6')
x.XOpenDisplay.restype = c.c_void_p
d = c.c_void_p(x.XOpenDisplay(None))
if not d:
    raise SystemExit('Cannot open Xvfb')
window = int(match[1], 16)
x.XSetInputFocus(d, window, 2, 0)
x.XSync(d, 0)

def key(code, down):
    xt.XTestFakeKeyEvent(d, x.XKeysymToKeycode(d, code), down, 0)
    x.XFlush(d)
    time.sleep(.035)

def type_key(code, ctrl=False):
    if ctrl:
        key(0xffe3, 1)
    key(code, 1)
    key(code, 0)
    if ctrl:
        key(0xffe3, 0)

type_key(ord('a'), True)
for letter in 'easyexe 031':
    type_key(ord(letter))
type_key(0xff08)  # backspace
type_key(ord('0'))
type_key(ord('s'), True)
time.sleep(1)
out = path.read_bytes()
print('Ctrl+A, type, backspace, edit, Ctrl+S:', out)
if out != b'easyexe 030':
    raise SystemExit('File content mismatch')
