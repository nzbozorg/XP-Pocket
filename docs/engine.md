# ARM64 engine handoff

## Comparison and source

[Vectras `StartVM.java`](https://github.com/xoureldeen/Vectras-VM-Android/blob/master/app/src/main/java/com/vectras/vm/StartVM.java) builds QEMU commands with i386 among the targets. Its display selector includes Unix-socket VNC and TCP SPICE; neither provides an acceptable direct framebuffer for XP Pocket. Its [9.2.4 recipe](https://github.com/xoureldeen/Vectras-VM-Android/blob/master/qemu/9.2.4/build.sh) targets an Alpine build environment and enables GTK/SDL and downstream 3dfx modifications. XP Pocket does not copy Vectras code or binaries. It starts Android/Bionic QEMU directly using argv (not a shell), reads its VGA surface through local QMP PNG dumps, and draws decoded images in the app. There is no VNC, SPICE, RDP, PRoot, or Termux installation involved at runtime. Polling attempts a new frame 150 ms after the preceding capture while the app is visible; it is not a shared-memory or high-refresh renderer.

- **Selected runtime:** [upstream QEMU v11.1.4](https://github.com/qemu/qemu/tree/v11.1.4), GPL-2.0 for QEMU as a whole, with component notices and different firmware/library licenses. Source archive SHA-256 from the pinned recipe: `2ec793f6eb71425797906837e05f7539df2ba580810d5bcfcbb06f2dc9b07458`. This value was read from the recipe, not independently checked against a downloaded archive here.
- **Android port:** [Termux build recipes at `511fccea92264cb9c4330c9ef893673868021279`](https://github.com/termux/termux-packages/tree/511fccea92264cb9c4330c9ef893673868021279/packages/qemu-system-x86-64-headless). Use the recipe and Android patches as build inputs, not the Termux app or its binary installation paths. No redistribution has taken place. Archive the exact source, patches, build scripts, and applicable license notices for all redistributed components before shipping any binaries.
- **ABI/config:** Bionic `arm64-v8a` (builder architecture `aarch64`, API 29 requested), `i386-softmmu` only, TCG enabled, PNG/pixman retained. VNC, SPICE, KVM, GTK, and SDL off. Other inherited recipe options and patches are recorded in the generated `.engine/engine-build.sh`; this is not a minimal QEMU feature build. At runtime: `pc` (i440FX/PIIX family), single-thread TCG, Pentium III, one vCPU, default SeaBIOS, standard VGA, PS/2, IDE QCOW2 and optional IDE CD; network disabled.

## Build sequence (not yet executed end to end)

1. Use a Linux x86_64 build host with Docker and access to the Termux build dependencies, Android SDK/NDK, and upstream source hosts. Use the official Termux package-builder image, pinning its digest in your build record. Run its `scripts/run-docker.sh` from the pinned Termux checkout or provision the equivalent builder environment, bind-mounting this project writable (for example, as `/xp-pocket`). In that container, as the builder user, install `patchelf` and `binutils` if missing and run `/xp-pocket/tools/build-engine.sh`.
2. The script fetches the pinned recipes, applies the i386/headless options, builds packages and dependencies, extracts the `.deb` files without installing them, relocates the ELF dependency closure, and stages the binaries and firmware into the app. It fails for unresolved link-time dependencies. It does not catch `dlopen()` dependencies, compiled-in paths, or every Android linker/SELinux restriction. Container/NDK provenance, dependency archives, final ELF segment alignment, and outputs must be recorded/verified before calling the build reproducible across hosts or supporting 16 KiB devices.
3. With JDK 17, Gradle 8.9, and Android SDK 35, run `gradle :app:assembleDebug` and inspect the APK for both executables, their dependencies, and firmware. Do not distribute outputs until runtime tests pass.
4. On the host, install GNU binutils and `pycdlib==1.14.0`, then run `tools/build-diagnostic.sh` to generate the test asset. With a physical ARM64 Android device attached, run `gradle :app:connectedDebugAndroidTest`. The diagnostic test uses a separate app-private `diag` directory and asserts VGA color changes around a real BIOS keyboard read and a real HDD sector write. It then quits QEMU and relaunches against the same QCOW2 to confirm the marker survived. PNGs are saved under `no_backup/diag`. No Windows ISO is needed. For a separate manual SeaBIOS check, boot from a newly created blank disk (no installer); verify the BIOS/no-boot screen and capture it. Check mouse input with a PS/2-capable guest and verify ACPI shutdown separately: the diagnostic tests QMP `quit`, not guest ACPI power-off.
5. To test without Android, the Linux CI workflow installs host QEMU and runs `tools/smoke-host.py`. This validates the diagnostic fixture and matching PC/QMP options, not the ARM64 runtime or Android process/Surface behavior.

## Observed results in this checkout

The 16-bit test program assembled and linked to 2,048 bytes; generated ISO parsed back with an El Torito no-emulation entry loading four sectors. Shell syntax, Python syntax, and diff whitespace checks passed. QEMU 11.1.4's `screendump` schema was checked against upstream. No Linux host QEMU executable, Docker, `patchelf`, Android build tools, or physical Android device is available here; fetching a Linux QEMU release binary was blocked when redirected to GitHub's release asset host. Neither smoke suite has run. No native runtime, SeaBIOS capture, APK, Windows boot, mouse result, or persistence result has been produced here.

### Build attempt and verification gates

The pinned build was invoked in this sandbox. After installing a temporary `patchelf` from PyPI, it fetched the pinned checkout and confirmed the QEMU recipe version. The actual builder stopped before compilation with `ERROR: NDK (/home/user/lib/android-ndk-r30) not pointing at a directory!`. The pinned checkout expects **NDK r30** (`scripts/properties.sh`). Use its `scripts/setup-android-sdk.sh` on an unrestricted Linux builder, or use the official package-builder image with that NDK already installed; if installed elsewhere, set `NDK` to its absolute directory. The build also needs `git`, `dpkg-deb`, `patchelf`, GNU `readelf`, Python 3, and access to the upstream dependency archives. The SDK is separate from the NDK: use SDK platform 35, JDK 17, Gradle 8.9 and platform-tools (`adb`) for the APK and device tests. Docker/Podman, JDK, Android SDK/NDK, Gradle and `adb` are absent here, and there is no attached hardware.

After `tools/build-engine.sh`, retain `.engine/engine-elf.json`. After assembling the debug APK, verify the **packaged** runtime and compare it with the staged report:

```sh
python3 tools/verify-engine.py app/build/outputs/apk/debug/app-debug.apk > .engine/apk-elf.json
cmp .engine/engine-elf.json .engine/apk-elf.json
```

This checks AArch64 ELF type, the executable interpreter, 16 KiB load alignment, local `$ORIGIN` lookup, SONAMEs, the `DT_NEEDED` closure, and presence of the required firmware. It cannot prove that Android accepts the program, resolves dynamic symbol versions or `dlopen` libraries, or that firmware actually boots. The verifier accepted synthetic metadata fixtures and rejected an injected missing dependency; no actual Android ELF was available to audit here.

After running the Android test, collect evidence from the test-only directory (keep the output local if the VM contains user data):

```sh
adb exec-out run-as dev.xppocket tar -C no_backup -cf - diag > diagnostic-evidence.tar
```

The test saves `argv-*.json`, QEMU stderr/stdout per launch, `qmp-version.json`, actual `01-boot.png` through `03-persisted.png`, and `guest-*.log` from COM1. VGA markers and serial text verify different parts of the boot/write/persistence sequence. The diagnostic frames are evidence of diagnostic guest execution, not screenshots of SeaBIOS itself. For that separate visual requirement, capture the app while booting a blank disk and check the actual SeaBIOS screen before running the diagnostic. No such evidence exists yet.

### Display research and decision

The upstream [QEMU Display1 protocol](https://github.com/qemu/qemu/blob/v11.1.4/ui/dbus-display1.xml) offers full `Scanout` followed by dirty-rectangle `Update` messages. Its Unix DMA-BUF modes require compatible graphics buffers and Android renderer import; they are not a drop-in export for software VGA. D-Bus dirty updates are viable but introduce GDBus peer transport and still copy pixel payloads. For software VGA on Android, a small QEMU `DisplayChangeListener` backend could instead copy dirty regions to a double-buffered shared mapping and notify the Android process via private Unix IPC. Pass mapping FDs explicitly, renegotiate on resolution/stride changes, and never expose partially written buffers. An Android native consumer could present them to `ANativeWindow`, releasing the surface on pause or destruction. The producer should stop copying when there is no attached consumer and resume with a full refresh.

Keep QMP PNG polling as the reference path until the same VGA, input and persistence tests pass on a device. Existing polling is confined to the visible activity and already stops on pause. No faster renderer is claimed or enabled by this milestone.
