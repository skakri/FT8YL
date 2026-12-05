#!/bin/sh
# Validate the shipped decoder JNI ABI in an isolated Android process.
set -eu
if [ "$#" -ne 1 ]; then
    echo "Usage: $0 FT8_12KHZ_S16LE_PCM" >&2
    exit 2
fi
repo=$(CDPATH= cd -- "$(dirname "$0")/../.." && pwd)
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}
d8=${D8:-$sdk/build-tools/36.0.0/d8}
tmp=$(mktemp -d)
cleanup() {
    adb shell rm -f /data/local/tmp/ft8yl-codec-abi.dex /data/local/tmp/ft8yl-codec-abi-ft8.so /data/local/tmp/ft8yl-codec-abi-js8.so /data/local/tmp/ft8yl-codec-abi-clean.pcm >/dev/null 2>&1 || true
    rm -rf "$tmp"
}
trap cleanup EXIT HUP INT TERM
mkdir -p "$tmp/classes" "$tmp/dex"
javac -Xlint:all -Werror -d "$tmp/classes" \
    "$repo"/experiments/codec-abi/src/radio/yl3ask/ft8yl/*.java \
    "$repo"/ft8yl/app/src/main/java/com/bg7yoz/ft8cn/Ft8DecodedMessage.java \
    "$repo"/ft8yl/app/src/main/java/com/bg7yoz/ft8cn/Js8DecodedMessage.java \
    "$repo"/experiments/codec-abi/src/CodecSmoke.java
"$d8" --output "$tmp/dex" \
    "$tmp"/classes/radio/yl3ask/ft8yl/*.class \
    "$tmp"/classes/com/bg7yoz/ft8cn/*.class "$tmp/classes/CodecSmoke.class"
adb push "$tmp/dex/classes.dex" /data/local/tmp/ft8yl-codec-abi.dex
adb push "$repo/ft8yl/app/src/main/jniLibs/arm64-v8a/libft8tw.so" /data/local/tmp/ft8yl-codec-abi-ft8.so
adb push "$repo/ft8yl/app/src/main/jniLibs/arm64-v8a/libjs8tw.so" /data/local/tmp/ft8yl-codec-abi-js8.so
adb push "$1" /data/local/tmp/ft8yl-codec-abi-clean.pcm
adb shell 'CLASSPATH=/data/local/tmp/ft8yl-codec-abi.dex app_process /system/bin CodecSmoke'
