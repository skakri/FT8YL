#!/bin/sh
set -eu
repo_dir=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
sdk_dir=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}
ndk_dir=${ANDROID_NDK_HOME:-$sdk_dir/ndk/27.1.12297006}
case "$(uname -s)" in
    Linux) ndk_host=linux-x86_64 ;;
    Darwin) ndk_host=darwin-x86_64 ;;
    *) echo "Build Digibrig for Android requires a Linux or macOS NDK host" >&2; exit 1 ;;
esac
toolchain=$ndk_dir/toolchains/llvm/prebuilt/$ndk_host/bin
compiler=$toolchain/aarch64-linux-android23-clang
if [ ! -x "$compiler" ]; then
    echo "Android NDK compiler not found: $compiler (set ANDROID_NDK_HOME)" >&2
    exit 1
fi
export CC_aarch64_linux_android=$compiler
export AR_aarch64_linux_android=$toolchain/llvm-ar
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER=$compiler
# NDK r27 defaults to 4 KB ELF segments; Android also runs with 16 KB pages.
export RUSTFLAGS="${RUSTFLAGS:-} -C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-Wl,-z,common-page-size=16384"
cargo build --locked --manifest-path "$repo_dir/digibrig-android/Cargo.toml" --target aarch64-linux-android --release
output_dir=$repo_dir/ft8yl/app/build/generated/digibrig-jni/arm64-v8a
mkdir -p "$output_dir"
cp "$repo_dir/digibrig-android/target/aarch64-linux-android/release/libdigibrig_android.so" "$output_dir/"
