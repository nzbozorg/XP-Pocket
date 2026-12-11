# Android ARM64 build automation

The **Android ARM64 QEMU and debug APK** workflow builds the native runtime first and fails if either executable or any `DT_NEEDED` dependency is absent. It verifies the packaged APK against the staged ELF files by SHA‑256 and checks the debug signature. The `android-arm64-build-logs` artifact is collected on failure as well as success (if build log files are available). `xp-pocket-arm64-debug` is uploaded only on success. A successful run would prove compilation and packaging, not boot or device compatibility. Do not include Windows media in any artifact. Keep the build for evaluation; before redistributing QEMU-containing binaries, provide the applicable notices and corresponding source for QEMU and its linked components and firmware.

## Build inputs

| Component | Selection and verification |
|---|---|
| Host | GitHub `ubuntu-24.04`; build the upstream Termux Dockerfile from the pinned checkout (`ubuntu:26.04` base) |
| Recipes and port patches | Termux `511fccea92264cb9c4330c9ef893673868021279`, checked after fetch; build dependencies from its recipes without `-I` |
| Engine | QEMU 11.1.4 official source archive; upstream recipe checks SHA‑256 `2ec793f6eb71425797906837e05f7539df2ba580810d5bcfcbb06f2dc9b07458` |
| NDK | Linux r30 archive; pinned Termux bootstrap checks SHA‑256 `753611f410d002cfcd3f3dc2ef49aad532089d3180b436c060a90bf0fcb64df2`; `source.properties` goes in the engine log |
| Native build tools | QEMU uses Meson/Ninja from the pin. Host CMake for recipes that require it is 4.5.1, supplied and checksum-verified by the Termux setup helper. The app itself has no CMake targets. |
| APK SDK | Linux command-line tools `9123335` (fixed SHA‑256), SDK package `platforms;android-35`, build tools `35.0.0`. The Termux container separately installs the SDK packages specified by its pinned setup script. |
| JVM/Gradle | Temurin `17.0.13+11`, Gradle `8.9` (fixed SHA‑256), AGP `8.7.3`, Kotlin `2.0.21` |

This specifies the inputs needed to repeat the procedure, **not** a bit-for-bit reproducible build. The base image tag and apt indexes can move; the job records the built image ID and package versions. Google can revise the package behind `platforms;android-35`; the job records its installed revision. Termux uses its recipe checksums where provided, and Gradle's Maven artifacts are not yet covered by a project verification lockfile. A fully hermetic build still requires digest-pinned OS and SDK snapshots and reviewed Gradle dependency verification metadata. Do not generate a verification allowlist from an untrusted mirror.

## Local Linux procedure

Use an unrestricted x86_64 Linux host with Docker, ample free disk (50 GiB recommended for the builder image and dependency builds), Git, Python 3, GNU binutils, curl and unzip. Install Temurin JDK `17.0.13+11` from its official distribution and set `JAVA_HOME`. Ensure the user can run Docker and has write access to the project and Android SDK directory. Start with a fresh checkout to avoid staged files from a previous build. Run:

```sh
export ANDROID_HOME="$HOME/android-sdk-xp-pocket"
mkdir -p "$ANDROID_HOME"
tools/ci-build-engine.sh
tools/ci-build-apk.sh
```

The container builds the toolchain from the pinned upstream Dockerfile and uses a private NDK copy instead of requiring a FUSE device or privileged container. The APK step downloads and verifies the exact command-line tools and Gradle distributions, installs the required SDK packages, compiles the app, checks ELF hash parity, and verifies the debug signature. Logs go to `build-logs/`; the output on success is `app/build/outputs/apk/debug/app-debug.apk`. Then use the diagnostic tests in [engine.md](engine.md) on physical ARM64 hardware.

## Initial execution status

The workflow was pushed to `arena/891308fd-xp-pocket` (commit `ecdafd7`). GitHub returned no workflow runs on that branch. A manual `gh workflow run android-arm64.yml --ref arena/891308fd-xp-pocket` returned HTTP 404; the workflow is not registered on the default branch at the time of the attempt. This is not a QEMU compile failure: no remote build log exists yet. In this sandbox the local script stops at `Missing build prerequisite: Docker (Linux AMD64)`. No ARM64 executable or APK has been produced. Use the local procedure above or have a repository maintainer make the workflow available through the normal review/default-branch process and rerun it.
