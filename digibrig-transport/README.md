# Digibrig transport

This crate reuses the pinned Digibrig QUIC protocol for FT8YL. The Android
client uses it for a separate **Digibrig (RX)** connection mode; the existing
radio selection supplies the CAT command set. FT8/FT4 transmission and PTT
are disabled for this mode until the transmit path is implemented and tested.

From Settings, select CAT and a supported radio model, then Digibrig (RX).
Discovery uses Android DNS-SD and the router's `_digibrig._udp` advertisement.
If discovery fails, enter the router's IP address and port. Import its X.509
certificate and token using the file picker. Discovery only locates a
candidate; the connection verifies the pinned certificate and token. After
successful authentication the app encrypts the pairing using Android Keystore
and stores it in private non-backed-up app storage. Later app launches reconnect
to the saved address. Changing the router's IP may require pairing again.

Receive audio uses 48 kHz mono PCM over QUIC datagrams, adaptive buffering,
clock recovery, and a low-pass conversion to the decoder's 12 kHz sample rate.
The Digibrig path does not use the phone microphone, automatic gain, echo
cancellation, or audio enhancements. The existing clock recovery experiment
can shift a 1500 Hz tone by up to about 1.5 Hz at its correction limit.

Tests use a loopback server and do not access a radio:

```sh
cargo test --manifest-path digibrig-transport/Cargo.toml
cargo build --manifest-path digibrig-android/Cargo.toml
cargo test --manifest-path digibrig-android/Cargo.toml
```

The router's existing serial-line PTT lease cannot automatically release
CAT-controlled PTT after a crash or network loss. This needs explicit handling
and testing as part of transmit support.
