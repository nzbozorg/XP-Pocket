#!/usr/bin/env python3
"""Replace the Termux r30 FUSE overlay with a private copy on hosted CI."""
import re
import sys
from pathlib import Path

path = Path(sys.argv[1])
pattern = r'\tif ! mountpoint -q "\$\{TERMUX_STANDALONE_TOOLCHAIN\}"; then\n\t\tfuse-overlayfs [\s\S]*?\n\tfi\n'
replacement = '''\tif [ ! -f "$TERMUX_STANDALONE_TOOLCHAIN/.termux-standalone-toolchain" ]; then
\t\tcp -a --reflink=auto "$NDK/toolchains/llvm/prebuilt/linux-x86_64/." "$TERMUX_STANDALONE_TOOLCHAIN/"
\tfi
'''
text, count = re.subn(pattern, lambda _: replacement, path.read_text())
if count != 1:
    sys.exit(f'Expected exactly one r30 FUSE overlay block, found {count}')
path.write_text(text)
