# Does Opus preserve FT8YL decodes?

See also [the PCM and lossless comparison](PCM.md) on the same recordings.

**Keep PCM for digital RX.** At 48 kbit/s both Opus profiles lost 15 of
155 FT8 messages on the field recording. At 96 kbit/s Restricted Low Delay
lost four, three of them from the 16 messages with PCM reports at or below
−15 dB. The public recordings show larger changes in SNR than the field sample.
Even matching message counts can hide different decoded stations.

## Paired replay, 2026-12-19

Each cell gives the number of PCM decodes retained by Music / Restricted Low
Delay. Each slot counts separately. See [results.csv](results.csv) for losses,
additions, timing and signal reports by profile.

| Input | PCM | 24 kbit/s | 32 | 48 | 64 | 96 |
|---|---:|---:|---:|---:|---:|---:|
| 9 field FT8 slots | 155 | 111 / 112 | 122 / 127 | 140 / 140 | 142 / 144 | 149 / 151 |
| 63 public FT8 slots | 1253 | 774 / 785 | 889 / 888 | 1070 / 1075 | 1163 / 1161 | 1229 / 1224 |
| 1 public FT4 slot | 11 | 8 / 8 | 8 / 9 | 11 / 11 | 11 / 11 | 11 / 11 |
| 80 synthetic FT8 slots | 542 | 511 / 507 | 524 / 519 | 537 / 536 | 540 / 538 | 540 / 539 |
| 80 synthetic FT4 slots | 332 | 306 / 304 | 315 / 312 | 325 / 325 | 324 / 326 | 329 / 328 |

* On the field sample, Music at 48 kbit/s retained 11 of 16 weak messages.
  Mean absolute SNR change across its 140 matches was 1.38 dB, with 4.51 dB
  at the 95th percentile. Six timing estimates changed. The weakest PCM decode
  was −18.61 dB. The weakest retained at any tested rate was −17.01 dB.
* On public FT8, Music at 48 kbit/s retained 6 of 17 weak messages and changed
  matched reports by 6.69 dB on average in absolute terms. At 96 kbit/s it
  retained 14 of 17 and the mean difference fell to 0.98 dB. The weakest
  PCM decode was −24.77 dB, versus −19.52 retained at 48 and −24.44 at 96.
* Eight isolated signals per synthetic slot rotate through −21, −19, −17, −15,
  −12, −9, −4 and +6 dB in white Gaussian noise. Each mode has 640 known
  transmissions. No unexpected payloads decoded in any synthetic run. These
  slots overestimate retention on real FT8. The single public FT4 file provides
  little evidence about real FT4 performance.

### Method

Host replay used FT8YL at `6f52ae6` and libopus 1.6.1. Input is mono 12 kHz
PCM16, 192 kbit/s. Ten-millisecond packets use constant bitrate, the music
signal hint, and either `OPUS_APPLICATION_AUDIO` or
`OPUS_APPLICATION_RESTRICTED_LOWDELAY`. DTX and in-band FEC are off. All
observed Opus packets used CELT. The encoder starts fresh per slot. The harness
drains one final frame and removes the reported lookahead (6.5 or 2.5 ms).
This isolates coding effects under perfect delivery. Rates exclude framing,
QUIC and IP. Continuous coding, loss recovery and end-to-end delay remain untested.

The harness calls the app's C slot decoder with its 100–3000 Hz search band,
Fast FT8 preview at 11.3 seconds and Balanced final at 13.8 seconds carrying
the preview results. FT4 uses a single Balanced decode at 5.9 seconds.
Compare exact 77-bit payloads per slot before Android display filtering.
An additional payload on a recording could be genuine. Only synthetic tests
have ground truth. Report differences are absolute, over shared payloads only.
Timing and frequency use the decoder's candidate grid. Weak means PCM SNR
at or below −15 dB. The JSON metrics array contains payload kbit/s, lookahead
ms, mean encode and decode CPU microseconds per frame and fraction CELT.

The field sample came from a 153-second, mono 48 kHz S16_LE ALSA capture
on the Digibrig router. The same 127-tap decimator as RX12 and signed 16-bit
rounding produced the input. Nine 13.8-second windows start 12.5 seconds
into the recording and repeat every 15 seconds, approximately 20:13–20:15 UTC.
No private recordings or decoded payloads are included here.

### Reproduce

Use a little-endian host with Python 3, a C compiler, pkg-config and libopus
development headers. Run from the repository root with local checkouts of
[ft8_lib](https://github.com/kgoba/ft8_lib/tree/9fec6ca39886edbf96f4f5e71edc76da5074e871)
and [WSJT-X](https://github.com/WSJTX/wsjtx/tree/967c85a6119110788b0df3782cf796485b2cee14)
at the linked commits. The fixture selector takes 62 distinct, native
12 kHz, 15-second WAV files from ft8_lib.

```bash
b=experiments/opus
out=$(mktemp -d)
sh "$b/build.sh" "$out/bench"
python3 "$b/run.py" "$out/bench" --seeds 80 > "$out/synth.jsonl"
mapfile -t files < <(python3 "$b/fixtures.py" ../ft8_lib)
python3 "$b/run.py" "$out/bench" --ft8 "${files[@]}" ../wsjtx/samples/FT8/210703_133430.wav \
    --ft4 ../wsjtx/samples/FT4/000000_000002.wav > "$out/public.jsonl"
python3 "$b/report.py" "$out/public.jsonl" "$out/synth.jsonl" > "$out/results.csv"
```

For field input use `--ft8 /path/to/slots/*.wav` and report the resulting
JSONL separately. Keep the WAV and JSONL files private.

### Router cost

The standalone `cpu.c` probe reads raw mono 12 kHz signed 16-bit input in
13.8-second blocks. Build with the target C compiler, libopus headers and
library, e.g. `cc -O3 cpu.c $(pkg-config --cflags --libs opus) -o cpu`.
It prints the same codec metrics as the host harness for each profile and rate.

On the Cortex-A7 OpenWrt router, floating-point libopus v1.6.1 built with
NEON support took 665–676 µs to encode a 10 ms frame at 48 kbit/s across
both profiles and the first two field slots, about 6.7% of one core. At
96 kbit/s it took 692–709 µs. These are slot averages of process CPU time.
The probe also decoded each packet locally. This excludes transport and FIR
costs. The third block was interrupted and excluded. A capture overrun
coincided with the start of the probe during resumed listening. Run CPU
tests with the router idle. All audio for the comparisons was captured earlier.
