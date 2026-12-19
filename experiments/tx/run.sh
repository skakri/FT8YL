#!/bin/sh
set -eu
cd "$(dirname "$0")/../.."
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
cpp=ft8yl/app/src/main/cpp
lib=$cpp/ft8_lib
cc -ffunction-sections -Wl,--gc-sections -O3 -ffast-math -I"$lib" -I"$cpp/ft8tw" experiments/tx/generate.c \
   "$cpp/ft8tw/signal.c" "$lib"/ft8/constants.c "$lib"/ft8/crc.c \
   "$lib"/ft8/encode.c "$lib"/ft8/message.c "$lib"/ft8/text.c -lm -o "$out/generate"
sh experiments/opus/build.sh "$out/decode" pcm
cargo build --manifest-path digibrig-transport/Cargo.toml --locked --release --example tx_sizes
python3 experiments/tx/run.py "$out" "${CARGO_TARGET_DIR:-digibrig-transport/target}/release/examples/tx_sizes"
