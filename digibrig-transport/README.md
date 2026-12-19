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

When the router confirms `reliable_tx`, each transmission uses a separate
QUIC stream with a 300 ms write timeout. Older peers keep TX datagrams.
For 12 kHz receive audio FT8YL requests lossless Rice compression. It accepts
both compressed RX1R and uncompressed RX12 datagrams in the same stream.
Older RX12 routers ignore the option. Full-rate 48 kHz audio still uses
local low-pass conversion to the decoder's 12 kHz sample rate.
The Digibrig path does not use the phone microphone, automatic gain, echo
cancellation, or audio enhancements. The existing clock recovery experiment
can shift a 1500 Hz tone by up to about 1.5 Hz at its correction limit.

When the router advertises IQ03, the panadapter requests only the columns
needed for the current display. It keeps the old viewport live until gestures
settle for 120 ms. Each new view receives live rows with up to eight older
rows per response while history fills in. Up to 384 rows are available for
reprojection. A full history refresh at 1440 columns can add about 0.55 MB.
Older IQ02 routers keep sending full rows and the client projects them locally.
Closing the panadapter or transmitting stops the spectrum subscription.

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
the 2 s lease deadline passes. See the CAT PTT watchdog section of the
`digibrig-bridge` README in the Digibrig repository.

### TX loss experiment

Run `cargo test --locked --test tx_loss -- --ignored --nocapture` in this
directory. The test uses only loopback sockets and an ephemeral certificate.
It sends 1,264 synthetic 10 ms frames at up to twice playback speed with a
two-second lead cap. A local relay adds 25 ms each way and drops ten consecutive
large client UDP packets starting at the indicated packet number. The comparison
also includes a clean path and a 350 ms interruption of large client packets.
The TX01 report gives the largest gap between complete frames, the time left
until that frame is due assuming playback starts on frame 24, and changes in
QUIC loss and congestion counters. Loss declarations include non-audio traffic.

The output separates missing frames from frames delivered after nominal playback
deadlines with 40, 80, 120 and 160 ms of startup margin. Each margin uses the
same arrival trace. Results depend on host scheduling. The test uses the Android transport sender, including its length prefix for
variable-size compressed packets. A separate test checks compressed frames,
subsequent transmissions and reconnects. The loss simulation
does not model the sound card, adaptive playout, cancellation or radio timing.

## Slow uplink at startup

Run `cargo test --locked --test tx_loss compare_startup_delivery -- --ignored --nocapture`.
The relay queues the first 16 or 32 large uplink packets at 30 ms per packet,
then releases the backlog. ACKs travel independently. These synthetic profiles
exercise congestion without deliberate loss. Packet boundaries depend on QUIC.

The receiver keeps reading after the first hypothetical router rejection so
the same trace can be evaluated at several buffer depths. For frame arrival
times measured from the first scheduled send, the earliest continuous playback
start at depth N is the larger of the Nth arrival and the largest value of
`arrival[i] - i * 10 ms` over all zero-based frame indices. This uses hindsight.
The excess over the sender's 250 ms drain allowance is a lower bound on how
much earlier delivery would need to begin to preserve the original end time.
It excludes audio device latency, control exchanges, and scheduling overhead.
The router checks a separate deadline relative to the first received frame.
Moving the same trace earlier cannot change that relative deadline.

## Staged TX audio

For reliable connections with `tx_rice`, FT8YL sends independent lossless
48 kHz frames using TX04 for staging or TX05 for ordinary streams. Each
frame carries either tone-predicted Rice residuals or uncompressed PCM.
Older routers use TX03 with a raw prefix and TX01 framing for later audio.
See the [TX benchmark](../experiments/tx/README.md) for payload sizes.

Android uploads 200 frames (two seconds of mono S16LE audio at 48 kHz) while verifying
the CAT route. It waits up to 1.5 s from staging for a TXOK receipt identifying
the exact QUIC stream. The router holds the prefix inactive for at most 2.5 s.
After verification, PTT acknowledgment and the configured delay, GO releases
the prefix. The remaining framed audio begins at sequence 200. Staging and
confirmation do not grant a PTT lease. Android requires staged TX support for
this path. PC audio datagrams remain independent.

Run `cargo test --locked --test tx_loss compare_staged_startup -- --ignored --nocapture`
to compare uplink queues. The experiment uses a mock control reader and a
100 ms wait after arming. The reported start shift is extra time spent before
activation. Activation delay measures the path from the scheduled GO to its
arrival. Late frames are counted against playback starting at GO. These
measurements exclude device latency, real CAT exchanges and slot eligibility.

### Mobile field test on 2026-12-15

FT8YL `31da9ce` and Digibrig `5381247b02` completed eight consecutive FT8
Slot 1 transmissions over mobile data. The slots started between 05:13:45
and 05:17:15 UTC. An earlier cancelled Slot 0 attempt is excluded.

The router received and rendered all 10,112 frames (1,264 per transmission).
The phone confirmed the prefix in 410–505 ms. The minimum sampled playback
reserve was 470 ms. At the longest arrival gap (119 ms), the queue held
1,900 ms of audio. QUIC declared 10 packets lost across the connection
during these transmissions. The router logged eight PTT release writes
and no lease expirations.

Peak sampled smoothed RTT was 52 ms. This run did not reproduce the earlier
2.4 s RTT spike. The measurements cover router playback and serial writes.
They cannot establish RF quality or the exact time the radio unkeyed.
