#!/bin/sh
# Cross-compile Hamlib and its JNI boundary for Android ARM64.
set -eu
revision=49d0aeb3d6c6f2dd78623f973e057869ee8fa374
repo=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
root=${HAMLIB_BUILD_ROOT:-${XDG_CACHE_HOME:-$HOME/.cache}/ft8yl-hamlib}
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}
ndk_version=$(cat "$repo/ft8yl/ndk-version.txt")
ndk=${ANDROID_NDK_HOME:-$sdk/ndk/$ndk_version}
ndk_revision=$(sed -n 's/^Pkg.Revision = //p' "$ndk/source.properties")
test -n "$ndk_revision"
build_dir="$root/build-$ndk_revision"
case "$(uname -s)" in
    Linux) ndk_host=linux-x86_64 ;;
    Darwin) ndk_host=darwin-x86_64 ;;
    *) echo "Build Hamlib for Android requires a Linux or macOS NDK host" >&2; exit 1 ;;
esac
toolchain=$ndk/toolchains/llvm/prebuilt/$ndk_host/bin
local_tools=${XDG_CACHE_HOME:-$HOME/.cache}/ft8yl-build-tools/usr
if ! command -v libtoolize >/dev/null && [ -x "$local_tools/bin/libtoolize" ]; then
    PATH="$local_tools/bin:$PATH"; export PATH
    ACLOCAL_PATH="$local_tools/share/aclocal"; export ACLOCAL_PATH
    _lt_pkgdatadir="$local_tools/share/libtool"; export _lt_pkgdatadir
fi
for tool in git autoreconf automake libtoolize pkg-config make; do
    command -v "$tool" >/dev/null || { echo "Missing build tool: $tool" >&2; exit 1; }
done
mkdir -p "$root"
if [ ! -d "$root/source/.git" ]; then
    mkdir -p "$root/source"
    git -C "$root/source" init
    git -C "$root/source" remote add origin https://github.com/Hamlib/Hamlib.git
fi
if ! git -C "$root/source" cat-file -e "$revision^{commit}" 2>/dev/null; then
    git -C "$root/source" fetch --depth=1 origin "$revision"
fi
patches="android-private-socket.patch ptt-write-hook.patch icom-direct-vfo-fallback.patch android-serial-writer.patch"
if command -v sha256sum >/dev/null; then sha256=sha256sum; else sha256='shasum -a 256'; fi
stamp_value="$revision $(cd "$repo/hamlib-android" && cat $patches | $sha256)"
# The checkout is shared by every NDK build dir, so the stamp lives with it.
stamp="$root/source/.git/ft8yl-patched"
mkdir -p "$build_dir"
cd "$build_dir"
export AR="$toolchain/llvm-ar" RANLIB="$toolchain/llvm-ranlib"
export CC="$toolchain/aarch64-linux-android28-clang" CXX="$toolchain/aarch64-linux-android28-clang++"
export LDFLAGS='-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384'
# Restore, patch, bootstrap and configure only when the revision or patches change.
if [ ! -f config.status ] || [ "$(cat "$stamp" 2>/dev/null)" != "$stamp_value" ]; then
    rm -f "$stamp"
    # Only ever reset the Hamlib checkout itself, never an enclosing repository.
    test "$(git -C "$root/source" rev-parse --show-toplevel)" = "$(cd "$root/source" && pwd -P)"
    git -C "$root/source" reset --hard -q "$revision"
    for patch in $patches; do
        git -C "$root/source" apply "$repo/hamlib-android/$patch"
    done
    (cd "$root/source" && ./bootstrap)
    "$root/source/configure" --host=aarch64-linux-android --without-libusb --disable-static
    printf '%s\n' "$stamp_value" >"$stamp"
fi
make -j "${HAMLIB_JOBS:-4}"
"$CC" -shared -fPIC -Wall -Wextra -Werror \
    -I "$root/source/include" -I "$build_dir/include" \
    "$repo/hamlib-android/src/hamlib_jni.c" \
    -L "$build_dir/src/.libs" -lhamlib $LDFLAGS \
    -o "$build_dir/libhamlib_jni.so"
out="$repo/ft8yl/app/build/generated/hamlib-jni/arm64-v8a"
mkdir -p "$out"
cp "$build_dir/src/.libs/libhamlib.so" "$out/libhamlib.so"
"$toolchain/llvm-strip" --strip-unneeded "$out/libhamlib.so"
cp "$build_dir/libhamlib_jni.so" "$out/libhamlib_jni.so"
cp "$ndk/toolchains/llvm/prebuilt/$ndk_host/sysroot/usr/lib/aarch64-linux-android/libc++_shared.so" "$out/libc++_shared.so"
printf 'Hamlib libraries staged in %s\n' "$out"
