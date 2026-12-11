#!/usr/bin/env bash
# Run in the Termux package-builder container, with this checkout writable.
set -euo pipefail
project=$(cd "$(dirname "$0")/.." && pwd)
work=$(realpath -m "${1:-$project/.engine}")
for cmd in git dpkg-deb patchelf readelf python3; do
    command -v "$cmd" >/dev/null || { echo "Missing build prerequisite: $cmd" >&2; exit 1; }
done
mkdir -p "$work"
pin=511fccea92264cb9c4330c9ef893673868021279
repo=$work/termux-packages
if [[ ! -d $repo/.git ]]; then
    git init "$repo"
    git -C "$repo" fetch --depth=1 https://github.com/termux/termux-packages "$pin"
    git -C "$repo" checkout --detach FETCH_HEAD
fi
[[ $(git -C "$repo" rev-parse HEAD) == "$pin" ]]
cd "$repo"
pkg=qemu-system-x86-64-headless
recipe=packages/$pkg/build.sh
# Start from the pinned recipe on every run; retain its Bionic patches.
git show "HEAD:$recipe" > "$recipe"
grep -Fx 'TERMUX_PKG_VERSION="1:11.1.4"' "$recipe"
grep -Fx 'TERMUX_PKG_SHA256=2ec793f6eb71425797906837e05f7539df2ba580810d5bcfcbb06f2dc9b07458' "$recipe"
if [[ ${XP_POCKET_COPY_NDK:-0} == 1 ]]; then
    # Hosted runners need no privileged Docker container or /dev/fuse.
    ndk_setup=scripts/build/toolchain/termux_setup_toolchain_30.sh
    git show "HEAD:$ndk_setup" > "$ndk_setup"
    python3 "$project/tools/copy-ndk.py" "$ndk_setup"
fi
sed -i -e 's/--enable-vnc /--disable-vnc /' \
    -e '/--disable-vnc-sasl /d' -e '/--enable-vnc-jpeg /d' \
    -e 's/--enable-spice /--disable-spice /' -e 's/--enable-kvm /--disable-kvm /' \
    -e 's/--target-list="\$QEMU_TARGETS"/--enable-tcg --target-list="i386-softmmu"/' "$recipe"
# Do not create subpackages for targets this build does not produce.
for f in packages/"$pkg"/*.subpackage.sh; do
    case "$f" in */qemu-common.subpackage.sh|*/qemu-utils.subpackage.sh|*/qemu-system-i386-headless.subpackage.sh) ;; *) rm "$f" ;; esac
done
sed -i 's/for i in aarch64 arm i386 m68k ppc ppc64 riscv32 riscv64 x86_64; do/for i in i386; do/' "$recipe"
sed -i '/LDFLAGS+=" -landroid-shmem -llog"/s/-llog/-llog -Wl,-z,max-page-size=16384/' "$recipe"
cp "$recipe" "$work/engine-build.sh"
# No -I: build declared dependencies from the pinned recipes as well.
TERMUX_PKG_API_LEVEL=29 ./build-package.sh -a aarch64 -o "$work/debs" "$pkg"
# Remove only script-owned output from older runs so obsolete files cannot satisfy dependencies.
rm -rf -- "$work/extracted" "$work/runtime"
mkdir -p "$work/extracted"
shopt -s nullglob
for deb in "$work"/debs/*_aarch64.deb "$work"/debs/*_all.deb; do dpkg-deb -x "$deb" "$work/extracted"; done
prefix=$work/extracted/data/data/com.termux/files/usr
python3 "$project/tools/relocate-engine.py" "$prefix" "$work/runtime"
"$project/tools/stage-runtime.sh" "$work/runtime/bin" "$prefix/share/qemu" "$work/runtime/lib"
python3 "$project/tools/verify-engine.py" "$project/app/src/main/jniLibs/arm64-v8a" > "$work/engine-elf.json"
