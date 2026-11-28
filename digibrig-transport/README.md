# Digibrig transport foundation

This is an independently testable Rust transport for the FT8YL Digibrig
connection. It reuses the protocol implementation from the pinned Digibrig
revision. It is **not integrated with the Android app yet** and cannot be used
to operate a radio from FT8YL on its own.

Run `cargo test --manifest-path digibrig-transport/Cargo.toml` from the
repository root. Tests use an ephemeral loopback server and do not access a
radio. The library also checks for `aarch64-linux-android` using Android NDK
27 and its API 24 compiler; the complete Android app cannot currently be built
from this checkout.

The existing Network mode implements radio-specific protocols, not the
Digibrig QUIC protocol. Digibrig should be a separate connection mode while
the existing radio selection chooses the CAT command set, e.g. Xiegu G90.
The implementation still needs:

- Android JNI bindings, application lifecycle management, secure certificate
  and token provisioning, and discovery with a manual-address fallback.
- Integration with the existing rig connector and UI, without replacing the
  existing network modes. This checkout lacks the Android manifest, layouts,
  Gradle files, and other build resources necessary to validate that work.
- Conversion between the bridge's 48 kHz mono PCM and the app's 12 kHz FT8
  audio, with filtering, playout buffering, and clock-drift handling. Do not
  enable automatic gain, echo cancellation, or audio enhancements.
- Explicit transmit and disconnect handling. The router's serial-line PTT
  lease does not automatically release CAT-controlled PTT after a crash or
  network loss. This must be resolved and tested before relying on unattended
  transmission.

The transport intentionally does not send audio, change modem lines, or issue
CAT commands on connection. Its control reader must not be cancelled in the
middle of a frame. The endpoint must stay alive while its send and receive
halves are used. Audio packets contain sequence numbers; the caller must add
jitter buffering and loss handling.

The Android JNI connector and receive audio work live in `digibrig-android/`
and `ft8cn/app/src/main/java/com/bg7yoz/ft8cn/digibrig/`. They are not yet
wired into the app UI. To exercise JNI against a local synthetic QUIC server:

```sh
cargo build --manifest-path digibrig-android/Cargo.toml
cargo test --manifest-path digibrig-android/Cargo.toml
```

The Java bridge's receive playout uses adaptive buffering and the shared clock
recovery experiment, followed by a stateful 48-to-12 kHz low-pass decimator.
It does not enable automatic gain or other microphone processing.
