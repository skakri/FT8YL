# Digibrig transport

This crate reuses the pinned Digibrig QUIC protocol for FT8YL. The Android
client uses it for a separate **Digibrig** connection mode that receives and
transmits through the router. The selected Hamlib radio model supplies the CAT
command set; CAT travels over the same authenticated QUIC session.

From Settings, select CAT and a Hamlib radio model, then Digibrig.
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

Transmit sends 48 kHz PCM over the same session and keys the radio with CAT
PTT under the router's watchdog lease (`digibrig-android/src/lib.rs`). Before
keying, the client hands the router Hamlib's unkey command and waits for the
lease to be acknowledged. It then refreshes the lease every 200 ms. If the app
crashes or the network drops, the router sends the unkey command itself once
the 750 ms lease deadline passes. See the CAT PTT watchdog section of the
`digibrig-bridge` README in the Digibrig repository.
