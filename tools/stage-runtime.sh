#!/usr/bin/env bash
set -euo pipefail
if [[ $# != 2 && $# != 3 ]]; then echo 'Usage: stage-runtime.sh ANDROID_ARM64_BIN_DIR QEMU_FIRMWARE_DIR [RELOCATED_LIB_DIR]' >&2; exit 2; fi
bin_dir=$(realpath "$1")
firmware_dir=$(realpath "$2")
lib_dir=${3:+$(realpath "$3")}
cd "$(dirname "$0")/.."
for name in qemu-system-i386 qemu-img; do
    elf=$(LC_ALL=C readelf -h "$bin_dir/$name")
    [[ $elf == *AArch64* && $elf == *DYN* ]] || { echo "Expected an ARM64 PIE: $name" >&2; exit 1; }
    headers=$(LC_ALL=C readelf -l "$bin_dir/$name")
    [[ $headers == *'interpreter: /system/bin/linker64]'* ]] || { echo "Expected the Android ARM64 linker: $name" >&2; exit 1; }
done
for name in bios-256k.bin vgabios-stdvga.bin; do test -s "$firmware_dir/$name"; done
for name in qemu-system-i386 qemu-img; do
    install -Dm755 "$bin_dir/$name" "app/src/main/jniLibs/arm64-v8a/lib$name.so"
done
for name in bios-256k.bin vgabios-stdvga.bin; do
    install -Dm644 "$firmware_dir/$name" "app/src/main/assets/firmware/$name"
done

if [[ -n $lib_dir ]]; then
    shopt -s nullglob
    for lib in "$lib_dir"/lib*.so; do
        LC_ALL=C readelf -h "$lib" | grep -q AArch64
        install -Dm755 "$lib" "app/src/main/jniLibs/arm64-v8a/${lib##*/}"
    done
fi
