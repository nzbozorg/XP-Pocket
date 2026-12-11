#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p build-logs
python3 tools/verify-engine.py app/src/main/jniLibs/arm64-v8a > build-logs/pre-apk-elf.json
: "${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK directory}"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
curl --fail --location --retry 3 -o "$work/sdk.zip" https://dl.google.com/android/repository/commandlinetools-linux-9123335_latest.zip
printf '%s  %s\n' 0bebf59339eaa534f4217f8aa0972d14dc49e7207be225511073c661ae01da0a "$work/sdk.zip" | sha256sum -c -
unzip -q "$work/sdk.zip" -d "$work"
sdkmanager=$work/cmdline-tools/bin/sdkmanager
# yes will normally exit with SIGPIPE once sdkmanager has read the licenses.
accept_licenses() { yes | "$sdkmanager" --sdk_root="$ANDROID_HOME" --licenses; return "${PIPESTATUS[1]}"; }
(set +e; accept_licenses) > build-logs/sdk-licenses.log 2>&1 || { cat build-logs/sdk-licenses.log; exit 1; }
"$sdkmanager" --sdk_root="$ANDROID_HOME" 'platforms;android-35' 'build-tools;35.0.0' 2>&1 | tee build-logs/sdk.log
for package in platforms/android-35 build-tools/35.0.0; do
    cat "$ANDROID_HOME/$package/source.properties"
done > build-logs/sdk-components.txt
curl --fail --location --retry 3 -o "$work/gradle.zip" https://services.gradle.org/distributions/gradle-8.9-bin.zip
printf '%s  %s\n' d725d707bfabd4dfdc958c624003b3c80accc03f7037b5122c4b1d0ef15cecab "$work/gradle.zip" | sha256sum -c -
unzip -q "$work/gradle.zip" -d "$work"
"$work/gradle-8.9/bin/gradle" --no-daemon --console=plain :app:assembleDebug > build-logs/gradle.log 2>&1 || { tail -80 build-logs/gradle.log; exit 1; }
apk=app/build/outputs/apk/debug/app-debug.apk
python3 tools/verify-engine.py "$apk" > build-logs/apk-elf.json
cmp build-logs/pre-apk-elf.json build-logs/apk-elf.json
"$ANDROID_HOME/build-tools/35.0.0/apksigner" verify --verbose "$apk" > build-logs/apk-signature.txt
sha256sum "$apk" > build-logs/apk-sha256.txt
