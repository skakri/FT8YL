# Decoder comparison experiment

This isolated benchmark compares `mfsk-core` 0.16.2 with the existing Android
`libft8tw.so`. The experiment does not link either decoder into the app or
change its decoder. `mfsk-core` is GPL-3.0-only; FT8YL currently has an MIT
license. Review distribution implications before integrating it.

Inputs are little-endian signed 16-bit mono PCM at 12 kHz. Supply recordings
locally; do not commit private recordings. A public busy FT8 reference used in
the first comparison is `test/wav/191111_110615.wav` from
[kgoba/ft8_lib](https://github.com/kgoba/ft8_lib), commit `9fec6ca`. Convert it:

```sh
ffmpeg -i 191111_110615.wav -f s16le -ar 12000 -ac 1 busy.pcm
```

Build the Rust command for Android ARM64 using `cargo ndk` and run on a connected
phone. Supply `ft4` as the second argument for FT4; omit it for FT8:

```sh
cargo ndk -t arm64-v8a build --release --manifest-path experiments/decoder-benchmark/Cargo.toml
adb push experiments/decoder-benchmark/target/aarch64-linux-android/release/ft8yl-mfsk-eval /data/local/tmp/ft8yl-mfsk-eval
adb push busy.pcm /data/local/tmp/ft8yl-bench.pcm
adb shell chmod 755 /data/local/tmp/ft8yl-mfsk-eval
adb shell /data/local/tmp/ft8yl-mfsk-eval /data/local/tmp/ft8yl-bench.pcm
```

The Java harness loads a temporary copy of the app's current native library
under `app_process`, independently of the running app. It reports median native wall time, median CPU time on the calling thread,
and the number of distinct messages for Fast, Standard and Deep. Build with a
JDK and the Android SDK's `d8`; `ANDROID_HOME` must point to the SDK:

```sh
mkdir -p /tmp/ft8yl-bench-classes /tmp/ft8yl-bench-dex
javac --release 11 -cp "$ANDROID_HOME/platforms/android-35/android.jar" -d /tmp/ft8yl-bench-classes experiments/decoder-benchmark/android/com/bg7yoz/ft8cn/*.java
"$ANDROID_HOME/build-tools/36.0.0/d8" --output /tmp/ft8yl-bench-dex /tmp/ft8yl-bench-classes/com/bg7yoz/ft8cn/*.class
adb push /tmp/ft8yl-bench-dex/classes.dex /data/local/tmp/ft8yl-native-bench.dex
./build-debug.sh
unzip -p ft8yl/app/build/outputs/apk/debug/app-debug.apk lib/arm64-v8a/libft8tw.so > /tmp/ft8yl-bench-classes/libft8tw.so
adb push /tmp/ft8yl-bench-classes/libft8tw.so /data/local/tmp/ft8yl-libft8tw.so
adb shell 'CLASSPATH=/data/local/tmp/ft8yl-native-bench.dex app_process /system/bin com.bg7yoz.ft8cn.Bench /data/local/tmp/ft8yl-bench.pcm'
```

The native harness accepts `ft4` after the PCM path. It uses a small test-only
JNI class matching the fields of the app's decode result; it is not a substitute
for a full Android integration test. `generate ft4` on the Rust command writes a
synthetic `ft4-clean.pcm` at 12 kHz; to match FT8YL's current FT4 capture, take
the first 5.9 seconds. Reference results are not infallible ground truth. Compare
message contents, false decodes, time and signal conditions across many slots;
the two decoders can produce different messages and use different processing.

To profile decoding in the running app with Perfetto, capture the
`radio.yl3ask.ft8yl` app trace and filter for `FT8YL FT8 decode`,
`FT8YL FT4 decode`, or `FT8YL FT8 early decode` on `ft8yl-dsp`. The
FT8 and FT4 slices include Java input preparation and result conversion.
Their nested `FT8YL native decode` slice measures the bundled decoder call.
