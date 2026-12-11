#!/usr/bin/env bash
# Build the upstream builder image from the same revision as the engine recipes.
set -euo pipefail
project=$(cd "$(dirname "$0")/.." && pwd)
cd "$project"
mkdir -p build-logs
command -v docker >/dev/null || { echo 'Missing build prerequisite: Docker (Linux AMD64)' >&2; exit 1; }
docker info >/dev/null
work=$(mktemp -d)
container=''
trap 'if [[ -n $container ]]; then docker rm -f "$container" >/dev/null; fi; rm -rf "$work"' EXIT
pin=511fccea92264cb9c4330c9ef893673868021279
image="xp-pocket-builder:${pin:0:12}"
git init -q "$work/termux"
git -C "$work/termux" fetch --depth=1 https://github.com/termux/termux-packages "$pin"
git -C "$work/termux" checkout --detach FETCH_HEAD
[[ $(git -C "$work/termux" rev-parse HEAD) == "$pin" ]]
DOCKER_BUILDKIT=1 docker build --progress=plain -t "$image" "$work/termux/scripts" 2>&1 | tee build-logs/builder-image.log
docker image inspect --format '{{.Id}}' "$image" > build-logs/builder-image-id.txt
# The container receives only the build scripts, not the working tree or credentials.
container=$(docker create --platform linux/amd64 -v "$project/tools:/input:ro" "$image" bash -ec '
    sudo install -d -o builder -g builder /data
    cd "$HOME"
    mkdir -p xp-pocket
    cp -a /input xp-pocket/tools
    cd xp-pocket
    dpkg-query -W > host-packages.txt
    cat "$HOME/lib/android-ndk-r30/source.properties"
    XP_POCKET_COPY_NDK=1 tools/build-engine.sh
')
docker start -a "$container" 2>&1 | tee build-logs/engine.log
[[ $(docker inspect --format '{{.State.ExitCode}}' "$container") == 0 ]]
out=/home/builder/xp-pocket
for dir in jniLibs assets/firmware; do
    mkdir -p "app/src/main/$dir"
    docker cp "$container:$out/app/src/main/$dir/." "app/src/main/$dir/"
done
for file in engine-elf.json engine-build.sh; do
    docker cp "$container:$out/.engine/$file" "build-logs/$file"
done
docker cp "$container:$out/host-packages.txt" build-logs/host-packages.txt
python3 tools/verify-engine.py app/src/main/jniLibs/arm64-v8a > build-logs/staged-elf.json
cmp build-logs/engine-elf.json build-logs/staged-elf.json
