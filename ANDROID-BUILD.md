# Building the current FT8YL source

Run `./build-debug.sh` from the repository root. The debug APK is written to
`ft8yl/app/build/outputs/apk/debug/app-debug.apk`. Alternatively, open `ft8yl`
as a Gradle project in Android Studio.

The current build uses Android SDK platform 37.2, Gradle 9.9.3,
Android Gradle Plugin 9.5.3, a JDK (21 or 25), and Android NDK r30
(see `ft8yl/ndk-version.txt`). With rustup installed, `rust-toolchain.toml` selects
Rust 1.100.1 and the `aarch64-linux-android` target. The script defaults to `~/Android/Sdk` and
`~/.cache/ft8yl-gradle`; set `ANDROID_HOME` and `FT8YL_GRADLE_HOME` to change
those locations. Set `JAVA_HOME` to use a JDK outside the system paths.
Gradle and dependencies are downloaded on the first build.
The debug app ID is `radio.yl3ask.ft8yl`, allowing installation alongside the
official app; its debug signature and app data are separate.

## Reconstruction and limitations

The Java source snapshot in this checkout was last updated on 2026-03-14.
The original matching project files were not included in the current branch.
This build uses layouts, manifest, and the prebuilt `libft8tw.so` and
`libjs8tw.so` recovered from the official FT8TW beta 26.0406 APK, SHA-256
`072bbbf20408f9812503c641ddc474a1a56c81acb6327d998578e18697029991`:

https://github.com/danleetw/FT8TW/releases/download/Beta/ft8tw_uat_26.0406.apk

Compiled APK resources also contained Android library resources; conflicting
library copies were removed so Gradle supplies those from dependencies. Some
resource attributes required repair, and layouts are used with View Binding.
This is a reconstruction rather than the author's original source project.
Only the `arm64-v8a` native libraries were present in that release. The native
DSP sources are unavailable here and are not rebuilt. Android x86_64 emulators
need ARM translation to load the libraries.

FT8YL compiles its FT8/FT4 callsign cache with CMake 3.22.1 and the pinned
NDK. It registers lookup and save callbacks through the bundled decoder's
exported `hash_if` when the Java codec loads. Both operations are bounded
to 550 entries. Hearing a callsign again refreshes it, and ambiguous short
hashes resolve to the most recently heard matching callsign. After building
the debug APK, run `sh ft8yl/app/src/testNative/run.sh` with an ARM64 Android
device attached to exercise the packaged cache at and beyond capacity.

`SseServer` and `ThirdPartyService` were recovered from the APK and adjusted to
compile against NanoHTTPD. `PSKReporter` comes from the 2024 FT8TW history and
has a compatibility adapter for the current call sites; its reporting behavior
and rig-name changes still require verification. The vendored NanoHTTPD source
is from commit `efb2ebf85a2b06f7c508aba9eaad5377e3a01e81`, with its license
alongside the source. Other bundled libraries originate in the FT8CN project.

The Android build compiles and packages the Digibrig Rust library using
`scripts/build-digibrig-android.sh`. Cargo fetches the exact bridge revision
pinned in the manifests and lockfiles. Set `ANDROID_NDK_HOME` to use a different
compatible NDK. Native libraries and APK entries are aligned to 16 KB; actual
operation on a device using 16 KB memory pages still needs testing.

Digibrig CAT, FT8 receive and split transmit were verified on an Android phone
with a G90. The app uses the router's audio, and the router's watchdog released
CAT PTT after the app was killed mid-slot. Guarded CAT transmit requires a
Hamlib backend that can issue a single replayable PTT release command. Other
rig configurations need separate validation.

### Debug log history

Debug builds keep up to four 2 MiB logcat files in the app's private,
non-backed-up `no_backup/debug-logs` directory. They contain messages from the
FT8YL process, including callsigns and other operational details, so treat them
as private. Release builds do not enable this capture. The collector polls every
three seconds; messages immediately before an abrupt process death can be lost.
To retrieve the current file from a connected device:

```sh
adb exec-out run-as radio.yl3ask.ft8yl cat no_backup/debug-logs/logcat.0.txt > ft8yl-debug.log
```

The numbered files are newest first (`logcat.0.txt` is current). They remain
until rotated, app data is cleared, or the app is uninstalled.
