#!/usr/bin/env python3
"""Generate an El Torito ISO from the assembled XP Pocket diagnostic."""
import sys
import pycdlib

image = pycdlib.PyCdlib()
image.new(vol_ident='XP_POCKET_DIAG')
image.add_file(sys.argv[1], iso_path='/BOOT.BIN;1')
image.add_eltorito('/BOOT.BIN;1', boot_load_size=4, media_name='noemul')
image.write(sys.argv[2])
image.close()
