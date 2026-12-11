#!/usr/bin/env python3
"""Audit extracted Android engine ELF files or the native payload of a built APK."""
import argparse
import hashlib
import json
import re
import subprocess
import tempfile
import zipfile
from pathlib import Path

SYSTEM = {'libc.so', 'libm.so', 'libdl.so', 'liblog.so', 'libandroid.so', 'libz.so'}
ENTRYPOINTS = {'libqemu-system-i386.so', 'libqemu-img.so'}
ABI_PATH = 'lib/arm64-v8a/'


def require(condition, message):
    if not condition:
        raise ValueError(message)


def inspect(root, page_size):
    objects = {}
    for path in sorted(root.glob('*.so')):
        require(path.name.startswith('lib'), f'{path.name}: invalid APK library name')
        elf = subprocess.check_output(['readelf', '-hWlWdW', str(path)], text=True)
        require(re.search(r'Class:\s+ELF64\b', elf) and re.search(r'Machine:\s+AArch64\b', elf)
                and re.search(r'Type:\s+DYN\b', elf), f'{path.name}: not an AArch64 ELF64 DYN object')
        interp = re.findall(r'Requesting program interpreter: ([^\]]+)', elf)
        want = ['/system/bin/linker64'] if path.name in ENTRYPOINTS else []
        require(interp == want, f'{path.name}: unexpected interpreter {interp}')
        loads = [line.split() for line in elf.splitlines() if line.strip().startswith('LOAD ')]
        require(loads and all(int(seg[-1], 16) >= page_size and
                (int(seg[1], 16) - int(seg[2], 16)) % page_size == 0 for seg in loads),
                f'{path.name}: incompatible ELF segment alignment for {page_size}-byte pages')
        runpath = re.findall(r'\((?:RUNPATH|RPATH)\).*?\[([^\]]+)\]', elf)
        require(runpath == ['$ORIGIN'], f'{path.name}: expected only $ORIGIN, found {runpath}')
        soname = re.findall(r'\(SONAME\).*?\[([^\]]+)\]', elf)
        require(path.name in ENTRYPOINTS or soname == [path.name], f'{path.name}: incorrect SONAME {soname}')
        objects[path.name] = dict(sha256=hashlib.sha256(path.read_bytes()).hexdigest(),
                                  needed=re.findall(r'\(NEEDED\).*?\[([^\]]+)\]', elf))
    require(ENTRYPOINTS <= objects.keys(), f'Missing engine executables: {ENTRYPOINTS - objects.keys()}')
    for name, metadata in objects.items():
        missing = set(metadata['needed']) - objects.keys() - SYSTEM
        require(not missing, f'{name}: unresolved DT_NEEDED {sorted(missing)}')
    return objects


def verify(path, page_size):
    if path.is_dir():
        return inspect(path, page_size)
    with zipfile.ZipFile(path) as apk, tempfile.TemporaryDirectory() as directory:
        root = Path(directory)
        names = apk.namelist()
        require(len(names) == len(set(names)), 'Duplicate APK entries')
        for name in names:
            if name.startswith(ABI_PATH) and name.endswith('.so'):
                basename = name.removeprefix(ABI_PATH)
                require('/' not in basename and '\\' not in basename, f'Invalid APK entry {name}')
                (root / basename).write_bytes(apk.read(name))
        for name in ('bios-256k.bin', 'vgabios-stdvga.bin'):
            require(apk.getinfo(f'assets/firmware/{name}').file_size > 0, f'Missing BIOS asset {name}')
        return inspect(root, page_size)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('path', type=Path)
    parser.add_argument('--page-size', type=int, choices=(4096, 16384), default=16384)
    args = parser.parse_args()
    try:
        print(json.dumps(verify(args.path, args.page_size), indent=2, sort_keys=True))
    except (OSError, ValueError, KeyError, subprocess.CalledProcessError, zipfile.BadZipFile) as exc:
        parser.exit(1, f'Engine verification failed: {exc}\n')
