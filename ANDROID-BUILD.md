# Building the current FT8YL source

Run `./build-debug.sh` from the repository root. The debug APK is written to
`ft8cn/app/build/outputs/apk/debug/app-debug.apk`. Alternatively, open `ft8cn`
as a Gradle project in Android Studio.

The verified environment used Java 21, Android SDK platform 35, Gradle 8.9,
Android Gradle Plugin 8.7.3, Rust with the `aarch64-linux-android` target,
and Android NDK 27.1.12297006. Install the Rust target with
`rustup target add aarch64-linux-android`. The script defaults to `~/Android/Sdk` and
`~/.cache/ft8yl-gradle`; set `ANDROID_HOME` and `FT8YL_GRADLE_HOME` to change
those locations. Gradle and dependencies are downloaded on the first build.
The debug app ID is `com.skakri.ft8yl`, allowing installation alongside the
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

`SseServer` and `ThirdPartyService` were recovered from the APK and adjusted to
compile against NanoHTTPD. `PSKReporter` comes from the 2024 FT8TW history and
has a compatibility adapter for the current call sites; its reporting behavior
and rig-name changes still require verification. The vendored NanoHTTPD source
is from commit `efb2ebf85a2b06f7c508aba9eaad5377e3a01e81`, with its license
alongside the source. Other bundled libraries originate in the FT8CN project.

The debug APK was built, installed, and opened in an Android 35 x86_64 emulator
with ARM translation. The main screen and Settings screen opened without a
reported Java crash. This is a startup smoke test only: FT8 decoding, encoding,
CAT, transmit, network services, and operation on a physical device have not
been validated. Digibrig is not integrated into the Android app yet.

The Android build now compiles and packages the Digibrig Rust library using
`scripts/build-digibrig-android.sh`. Set `ANDROID_NDK_HOME` to use a different
compatible NDK. The library and connector are development work and are not
yet connected to the app's radio selection, pairing UI, or transmit path.
