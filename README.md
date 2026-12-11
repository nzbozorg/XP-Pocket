# XP Pocket

An **unverified Android integration prototype** for running a real Windows XP x86 guest with QEMU. It does not emulate the XP interface, use a remote desktop protocol, or include Windows. The checked-in project does **not** include a built QEMU runtime or an APK. See [architecture and research](docs/architecture.md).

## Build and install

1. Open this directory in Android Studio with JDK 17, Gradle 8.9 and Android SDK 35. Android 10+ ARM64 is the intended target. Alternatively use a local Gradle 8.9 installation and run `gradle :app:assembleDebug`. There is no Gradle wrapper in this checkout.
2. Build and stage the selected ARM64 QEMU runtime using the [engine build and validation guide](docs/engine.md). The pipeline is checked in but has not been run end to end. Alternatively stage a compatible, licensed Bionic ARM64 PIE build with `tools/stage-runtime.sh`.
3. Generate the diagnostic ISO and run the device tests in the engine guide before attempting Windows Setup.
4. Build again and use `adb install -r app/build/outputs/apk/debug/app-debug.apk` on an ARM64 test device. Without staged runtime assets, the dashboard and ISO importer are intended to work, but disk creation and boot will not.

## Intended workflow

Import your own legally obtained Windows XP Professional SP3 x86 installation ISO. Optionally enter a trusted SHA-256 for the exact installation media. Without one, the displayed digest is a fingerprint only. The importer checks for ISO 9660 and an El Torito boot descriptor; it does not identify Windows, its edition, or verify the complete boot catalog. Create a sparse QCOW2 disk; it grows as the guest writes. Keep enough physical storage free. Boot the installer once, let Setup continue from the hard disk on reboot, and use **Boot hard disk** on future launches. Install and activate normally under your own license. The storage is private and uninstalling the app removes it. The prototype intentionally has no ISO replacement or disk deletion controls.

Drag on the guest view to move its PS/2 mouse and tap to click. Connect a physical keyboard for basic keys; the three visible guest keys also send real QMP input. Request shutdown via the virtual ACPI power button or shut down from Windows itself. Reset is a hard reset and can lose unsaved data. Do not force-stop Android during guest disk writes. Frame polling stops while the app is paused; QEMU may keep running until Android reclaims it. This is not a foreground service or a crash-recovery solution. Diagnostics are in `no_backup/vm/qemu.log` and `disk.log` under the app data directory (available with `adb shell run-as dev.xppocket` on a debug build).

## Milestone status and validation

| Milestone | Current state |
|---|---|
| Research | Environment inspected, Android skills installed and reviewed, QEMU references and tradeoffs documented. No authorized public XP ISO verified. |
| Android skeleton | Gradle project and Compose dashboard written; not compiled in this environment. |
| QEMU integration | Runtime staging and process/QMP adapter written; actual Android engine build, NDK packaging pipeline and execution remain unverified. |
| BIOS | BIOS and PC boot arguments wired; no boot observed. |
| Guest display | QMP PNG snapshots rendered directly in the app by design; no live device test or shared-memory renderer. |
| XP installation | Installer launch path written; no licensed ISO or installed guest was tested. |
| Input | Relative pointer, click, basic physical keys and Setup keys wired; touch, held keys, modifiers and IME coverage remain incomplete. |
| Persistence | Private ISO, digest, RAM preference and QCOW2 implemented; no restart, recovery or persistence tests on Android. |
| Polish | Material 3 dashboard and display expansion exist. Dedicated screens, immersive fullscreen, resolution control, audio, USB, networking, snapshots and performance profiles are not implemented. |
| Testing / APK | Diagnostic boot image assembled and ISO structure checked; no live QEMU test. No Android compilation, installation, benchmark, signed APK or device/emulator test. |

On a toolchain-equipped host, first verify APK startup, then test BIOS frames before importing Windows. Test rejected media and digest mismatch, disk non-overwrite, every Setup reboot, first hard-disk boot, input, clean shutdown, disk persistence, pause/resume, low-memory launch rejection, and low storage on physical ARM64 hardware. An x86 Android emulator with no ARM64 translation can only validate the non-engine UI if built with a compatible ABI configuration. XP is unsupported: keep the guest offline. ARM64-to-x86 TCG is CPU-intensive and is not native PC performance.
