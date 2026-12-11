#!/usr/bin/env python3
"""Relocate the link-time ELF closure into Android's extracted APK lib folder."""
import re
import shutil
import subprocess
import sys
from pathlib import Path

SYSTEM = {'libc.so', 'libm.so', 'libdl.so', 'liblog.so', 'libandroid.so', 'libz.so'}


def run(*args):
    return subprocess.check_output(args, text=True)


def relocate(prefix, dest):
    seen = set()

    def stage(src, dst, soname=None):
        if dst in seen:
            return
        seen.add(dst)
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(src.resolve(strict=True), dst)
        dst.chmod(0o755)
        if soname:
            run('patchelf', '--set-soname', soname, str(dst))
        run('patchelf', '--set-rpath', '$ORIGIN', str(dst))
        for needed in run('patchelf', '--print-needed', str(dst)).splitlines():
            local = prefix / 'lib' / needed
            if not local.is_file() and needed in SYSTEM:
                continue
            if not re.fullmatch(r'lib[\w+.-]+\.so(?:[.\d]+)?', needed) or not local.is_file():
                raise RuntimeError(f'Unresolved dependency {needed!r} in {src}')
            # Keep binary identity when Android's installer requires a .so suffix.
            name = needed if needed.endswith('.so') else needed + '.so'
            if name != needed:
                run('patchelf', '--replace-needed', needed, name, str(dst))
            stage(local, dest / 'lib' / name, name)

    for binary in ('qemu-system-i386', 'qemu-img'):
        stage(prefix / 'bin' / binary, dest / 'bin' / binary)


if __name__ == '__main__':
    relocate(*map(Path, sys.argv[1:]))
