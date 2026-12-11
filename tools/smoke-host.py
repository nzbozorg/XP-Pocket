#!/usr/bin/env python3
"""Exercise real local QEMU on Linux. This does not validate Android."""
import json
import socket
import subprocess
import sys
import tempfile
import time
from pathlib import Path

from PIL import Image


class MonitorError(Exception):
    pass


def qmp(path, name, **arguments):
    with socket.socket(socket.AF_UNIX) as sock:
        sock.settimeout(2)
        sock.connect(str(path))
        with sock.makefile('rwb') as stream:
            assert 'QMP' in json.loads(stream.readline())
            for execute, args in [('qmp_capabilities', {}), (name, arguments)]:
                stream.write(json.dumps(dict(execute=execute, arguments=args, id=execute)).encode() + b'\n')
                stream.flush()
                while True:
                    reply = json.loads(stream.readline())
                    if reply.get('id') == execute:
                        if 'return' not in reply:
                            raise MonitorError(reply)
                        break


def boot(root, iso, disk, expected, first):
    monitor = root / 'qmp.sock'
    monitor.unlink(missing_ok=True)
    frame = root / 'frame.png'
    serial = root / ('guest-1.log' if first else 'guest-2.log')
    args = ['qemu-system-i386', '-machine', 'pc', '-accel', 'tcg,thread=single',
            '-cpu', 'pentium3', '-smp', '1', '-m', '128', '-display', 'none', '-vga', 'std',
            '-serial', f'file:{serial}', '-parallel', 'none', '-monitor', 'none', '-nic', 'none',
            '-qmp', f'unix:{monitor},server=on,wait=off', '-boot', 'order=c,once=d',
            '-drive', f'file={disk},if=ide,index=0,format=qcow2',
            '-drive', f'file={iso},if=ide,index=2,media=cdrom,format=raw,readonly=on']
    with subprocess.Popen(args) as child:
        try:
            def wait_for(mask):
                end = time.monotonic() + 25
                while time.monotonic() < end:
                    assert child.poll() is None, f'QEMU exited: {child.returncode}'
                    try:
                        qmp(monitor, 'screendump', filename=str(frame), format='png')
                    except (FileNotFoundError, ConnectionRefusedError, MonitorError):
                        time.sleep(0.1)
                        continue
                    with Image.open(frame) as image:
                        rgb = image.convert('RGB').getpixel((image.width - 2, 2))
                        observed = tuple(c > 80 for c in rgb)
                        if observed == mask:
                            print(f'Observed VGA marker {rgb}', flush=True)
                            return
                    time.sleep(0.1)
                raise AssertionError(f'Missing VGA marker {mask}')

            wait_for(expected)
            if first:
                qmp(monitor, 'send-key', keys=[dict(type='qcode', data='w')])
                wait_for((False, True, False))
            qmp(monitor, 'quit')
            assert child.wait(timeout=10) == 0
            assert ('Disk marker written' if first else 'Disk marker survived restart') in serial.read_text()
        finally:
            if child.poll() is None:
                child.kill()


with tempfile.TemporaryDirectory(prefix='xp-pocket-') as tmp:
    root = Path(tmp)
    disk = root / 'test.qcow2'
    iso = Path(sys.argv[1]).resolve(strict=True)
    subprocess.run(['qemu-system-i386', '--version'], check=True)
    subprocess.run(['qemu-img', 'create', '-f', 'qcow2', str(disk), '4G'], check=True)
    boot(root, iso, disk, (False, False, True), True)
    boot(root, iso, disk, (False, True, True), False)
    print('Linux host only: diagnostic boot, QMP keyboard, VGA, clean quit and QCOW2 persistence passed.')
