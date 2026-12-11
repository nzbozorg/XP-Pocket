#!/usr/bin/env bash
set -euo pipefail
root=$(cd "$(dirname "$0")/.." && pwd)
out=$(realpath -m "${1:-$root/app/src/androidTest/assets/diagnostic.iso}")
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/iso" "$(dirname "$out")"
as --32 -o "$tmp/boot.o" "$root/tests/diagnostic.S"
ld -m elf_i386 -Ttext 0x7c00 --oformat binary -o "$tmp/iso/boot.bin" "$tmp/boot.o"
test "$(wc -c < "$tmp/iso/boot.bin")" -eq 2048
python3 "$root/tools/diagnostic-iso.py" "$tmp/iso/boot.bin" "$out"
