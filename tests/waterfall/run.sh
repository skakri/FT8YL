#!/bin/sh
set -eu
cd "$(dirname "$0")"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
jdk=$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")
mkdir "$tmp/android"
echo '#define __android_log_print(...) ((void)0)' > "$tmp/android/log.h"
src=../../ft8yl/app/src/main/cpp
lib=$src/ft8_lib
cc -shared -fPIC -O3 -ffast-math -I"$tmp" -I"$jdk/include" -I"$jdk/include/linux" -I"$lib" \
    "$src/ft8tw/ft8tw.c" "$lib/common/monitor.c" "$lib"/fft/*.c "$lib"/ft8/*.c -lm -o "$tmp/fft.so"
javac -d "$tmp" Ft8DecodedMessage.java
java -ea -cp "$tmp" com.bg7yoz.ft8cn.Ft8DecodedMessage "$tmp/fft.so"
python3 test_timing.py
