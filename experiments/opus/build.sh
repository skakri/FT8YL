#!/bin/sh
set -eu
here=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
cpp=$here/../../ft8yl/app/src/main/cpp
lib=$cpp/ft8_lib
# Match the app's decoder flags. Override OPUS_CFLAGS and OPUS_LIBS for a local libopus.
cc -O3 -ffast-math -I"$lib" -I"$cpp/ft8tw" \
    ${OPUS_CFLAGS:-$(pkg-config --cflags opus)} \
    "$here/bench.c" "$cpp"/ft8tw/signal.c "$cpp"/ft8tw/slot.c \
    "$lib"/common/monitor.c "$lib"/fft/kiss_fft.c "$lib"/fft/kiss_fftr.c \
    "$lib"/ft8/constants.c "$lib"/ft8/crc.c "$lib"/ft8/decode.c "$lib"/ft8/encode.c \
    "$lib"/ft8/ldpc.c "$lib"/ft8/message.c "$lib"/ft8/text.c \
    ${OPUS_LIBS:-$(pkg-config --libs opus)} -lm -o "${1:?output binary path}"
