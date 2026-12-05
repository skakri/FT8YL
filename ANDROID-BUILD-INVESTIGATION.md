# Android build investigation

The `release` checkout at `c27d524e22fee6a8b108b600dc12063b567118ea`
contains FT8TW Java sources and assets, but does not contain its Android Gradle
project, Android manifest, resources, native sources, or all Java sources. It
cannot currently produce an FT8TW APK from source.

The parent [FT8CN project](https://github.com/N0BOY/FT8CN) includes a complete
older Android project; its resources and native library are for FT8CN and do
not match this fork. In particular, the FT8TW code loads `libft8tw.so` and
`libjs8tw.so`, while that project contains `libft8cn.so`.

## Recovery experiment

A temporary reconstruction was attempted outside this checkout using:

- FT8CN commit `a98fbfaec379a0c7a07d2a50c27be223aef948d8` for the
  Gradle project and older third-party dependencies.
- The official [FT8TW 26.1029 beta APK](https://github.com/danleetw/FT8TW/releases/download/Beta/ft8tw_uat_26.1029.apk)
  (SHA-256 `10563372470417a0cf11651791e99e182d5536e323622cc8770618c5b0a299aa`)
  for reconstructed resources and prebuilt ARM native libraries. These are
  compiled release artifacts, not original editable source; the APK also
  bundles dependency resources which require reconciliation.
- Android SDK 35, Java 21, Gradle 8.9, and Android Gradle Plugin 8.7.3.

After resolving resource merger and manifest conflicts experimentally, the
build reached Java compilation but failed. The checkout references classes that
are missing, including `SseServer`, `RxLevelBarView`, `TxVolumeBarView`,
`PSKReporter`, and `ThirdPartyService`. Older versions of the last two appear
in Git history, but their compatibility with this version has not been
established. Third-party dependencies also differ from the old FT8CN project;
for example, this code uses the newer `org.nanohttpd.protocols.http` API.
The compiler stopped after reporting 100 errors, so this list is not complete.

The reconstructed manifest, layouts, and binary libraries have not been added
to this repository: they have not been validated as a source-equivalent,
reproducible project, and the native libraries do not supply their source.
No APK was produced or installed.

A reliable build needs the matching FT8TW Android project, including its
manifest, layouts, Gradle configuration, missing Java files, and matching native
sources or explicitly versioned native libraries. Once those are available,
reconcile them with this checkout and build a baseline before integrating
Digibrig. The standalone `digibrig-transport` crate remains separately
buildable and tested.

## Historical buildable baseline

Git tag history includes a complete older FT8TW Android project at commit
`ce9af2d80b92fb47b3135bf2c1a614b15df7ae0b` (November 2024), including
original layouts, manifest, Gradle files, `PSKReporter`, `ThirdPartyService`,
and prebuilt `libft8cn.so`. It is not an ancestor of the current release
branch, which starts from a separate clean history. It lacks later FT8TW
features and the newer native libraries, so it does not make the 2026 tree
buildable.

A separate worktree at `../FT8YL-legacy` on branch `digibrig-legacy` builds
this older project successfully with updated Android build tooling; see
`../FT8YL-legacy/DIGIBRIG-BUILD.md`. It is a possible integration baseline,
not a replacement for a build of the current release. Upstream issue
[#134](https://github.com/danleetw/FT8TW/issues/134) also records the missing
current project files; no complete current project is provided there.

## Current checkout builds

The 2026-03-14 Java snapshot was matched more closely to the 26.0406 APK than
initially assumed. Resources and missing components were reconstructed from
that release and the older Git history. The current checkout now builds and
opens on an emulator. See `ANDROID-BUILD.md` for provenance, commands, and
remaining validation. The reconstruction is not the original Android project.
