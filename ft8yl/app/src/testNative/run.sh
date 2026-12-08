#!/bin/sh
# Run in a separate process from the live radio session.
set -eu
tests=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
app=$(CDPATH= cd -- "$tests/../.." && pwd)
apk=$app/build/outputs/apk/debug/app-debug.apk
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}
ndk=${ANDROID_NDK_HOME:-$sdk/ndk/$(cat "$app/../ndk-version.txt")}
case "$(uname -s)" in
    Linux) host=linux-x86_64 ;;
    Darwin) host=darwin-x86_64 ;;
    *) echo "Android NDK host required" >&2; exit 1 ;;
esac
tmp=$(mktemp -d)
device_dir=$(adb shell mktemp -d /data/local/tmp/ft8yl-callsigns.XXXXXXXX | tr -d '\r')
cleanup() {
    rm -rf "$tmp"
    adb shell rm -f "$device_dir/check" "$device_dir/libft8tw.so" "$device_dir/libft8yl_callsigns.so"
    adb shell rmdir "$device_dir"
}
trap cleanup EXIT
for lib in libft8tw.so libft8yl_callsigns.so; do
    unzip -p "$apk" "lib/arm64-v8a/$lib" > "$tmp/$lib"
done
"$ndk/toolchains/llvm/prebuilt/$host/bin/aarch64-linux-android28-clang" \
    -Wall -Wextra -Werror "$tests/callsigns_test.c" -L"$tmp" -lft8yl_callsigns -lft8tw -o "$tmp/check"
adb push "$tmp/check" "$tmp/libft8yl_callsigns.so" "$tmp/libft8tw.so" "$device_dir/" >/dev/null
adb shell "LD_LIBRARY_PATH=$device_dir $device_dir/check"
