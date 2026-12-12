# Prebuilt native libraries packaged in the APK

| File | Source | SHA-256 | Licence |
|---|---|---|---|
| `arm64-v8a/libc++_shared.so` | Android NDK r27d (`Pkg.Revision = 27.3.13750724`), `toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/lib/aarch64-linux-android/libc++_shared.so`, unmodified | `d523468d62d9b603cb3354294d70d4b2feabf2c3f1e43b0c96c9aabf32813708` | Apache-2.0 WITH LLVM-exception (LLVM project) |
| `armeabi-v7a/libc++_shared.so` | Android NDK r27d (`Pkg.Revision = 27.3.13750724`), `toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/lib/arm-linux-androideabi/libc++_shared.so`, copied unmodified during CI | SHA-256 is printed in the CI log | Apache-2.0 WITH LLVM-exception (LLVM project) |
| `arm64-v8a/libcs_e4mc.so` | e4mc tunnel of the CS Engine (Horizon), release `cs-engine-latest` of `JoooaoooDVD/cs-engine`, file `libcs_e4mc-arm64-v8a.so`, unmodified — the same library CS Launcher Plus ships, so worlds hosted from either launcher use the same relay protocol | `bb5e32f7a814267c3663ab7d293b09679a7a0fc567265b33018432f5c9da594f` | MIT, © 2026 Ludovic Marie and the Horizon contributors (`assets/licenses/cs_e4mc-MIT.txt`) |
| `arm64-v8a/libunpack200.so` | OpenJDK 8 `unpack200` built for Android (bionic), taken unmodified from CS Launcher Plus (`JoooaoooDVD/CSL2`, `app_cs/src/main/jniLibs/arm64-v8a/libunpack200.so`); source `openjdk/jdk8u`, `jdk/src/share/native/com/sun/java/util/jar/pack` | `53ffd39dd7f13fc95073483456e85883fef926e73b532a2598f7f0a62d496ccf` | GPL-2.0 with Classpath Exception (`assets/licenses/OpenJDK-GPL-2.0-with-Classpath-Exception.txt`) |

## Why it is here

The bundled Java 25 runtime (AngelAuraMC `jre25-android-arm64`) is built with NDK r27d and links 33 of its
libraries (including `libjvm.so`) against the shared C++ runtime, which the runtime archive does not include.
Without it Minecraft 26.x fails with `libjvm.so: dlopen failed: library "libc++_shared.so" not found`.
The launcher preloads this copy with `RTLD_GLOBAL` before `libjvm.so` (`AndroidRuntimeEnv.build(cxxShared=…)`),
so the dynamic linker resolves the runtime's `DT_NEEDED` entry to it. The exact NDK release matches the one the
runtime was built with, so every C++ symbol the runtime imports is present (checked with `llvm-nm`).

The matching ARM32 copy is also packaged from the same NDK release for `armeabi-v7a`. CI verifies that both ABI copies are present and that every runtime/component `DT_NEEDED` entry resolves.

The ARM32 runtime preparation removes only an incorrectly packaged AArch64 `libawt_xawt.so` desktop X11 backend; Android uses the headless AWT backend. The preparation script rejects any other unexpected non-ARM32 ELF rather than silently dropping it.

The app's own native code is built with `ANDROID_STL=none` and does not use it.

`tools/check_bundle_needed.py` verifies, for every ABI, that each shared library in the APK, the bundled
runtimes and the bundled components only needs system libraries, libraries from the same archive, or
libraries in the APK. It runs in CI after `assembleDebug`.

To update: extract the same path from the NDK release matching the runtime's build (see `.comment` /
`readelf -p .comment libjvm.so` for the clang version) and update the hash above.

## libcs_e4mc.so

Publishes the local port of a world opened to LAN under a public `*.e4mc.link` address through the e4mc relay
network (QUIC), and applies the host's join policy (player limit, allowed names, kicks) at the relay. Its JNI exports
are bound to `com.craftstudio.cslauncher.e4mc.E4mcNative` (the class name is part of the exported symbol names, so the
binding keeps that package). arm64-v8a only — on other ABIs the launcher says hosting is unavailable on this device.
All 11 exports were checked with `llvm-nm -D`; it only needs `liblog`, `libdl` and `libc`.

## libunpack200.so

Java 8 runtime images can ship their class libraries Pack200-compressed (`lib/rt.jar.pack`,
`lib/charsets.jar.pack`, …); Java 9 replaced the format with jimage, so only Java 8 archives have them.
The JVM cannot read a `.pack` file, so `RuntimeManager.install` expands every one of them with this tool
(`Pack200.unpack`, `unpack200 -r in.pack out.jar`) before the runtime is offered to a profile.

It is an **executable**, not a library: Android only lets an app start binaries from its native library
directory, and packaging one as `lib*.so` is what makes the system extract it there (the app uses
`jniLibs.useLegacyPackaging = true`). Its ELF interpreter is `/system/bin/linker64` and it only needs
`libc.so` and `libdl.so`. The AngelAuraMC Android builds Pro bundles are already expanded, so this runs
only for runtimes the user imports from Settings → Runtimes.
