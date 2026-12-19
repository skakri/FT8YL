# RX12 compression experiment

**Rice coding preserved every sample and gave the smallest average payload in
each group.** The nine field slots averaged 44.82 kbit/s, a 76.7% saving over
192 kbit/s PCM16. On 63 public FT8 slots it saved 10.7%. Budget for the full
PCM rate when sizing a link. The savings depend strongly on the input level.

## Paired replay

The same [233 slots and decoder settings](README.md) as the Opus run, on
FT8YL commit `148e5c4`. All PCM message payloads and their reported SNR,
time and frequency matched the saved baseline. The three lossless paths
returned all 30,906,000 samples bit for bit and reproduced all 2,293 baseline
decodes. See [the complete results](pcm.csv) for the other groups and metrics.

| Format | Field kbit/s | Field kept /155 | Weak kept /16 | Public FT8 kbit/s | Public kept /1253 |
|---|---:|---:|---:|---:|---:|
| Original PCM16 | 192.00 | 155 | 16 | 192.00 | 1253 |
| Fixed PCM12 | 144.00 | 34 | 0 | 144.00 | 1248 |
| G.711 µ-law | 96.00 | 109 | 0 | 96.00 | 1219 |
| Scaled 12-bit | 144.80 | 155 | 16 | 144.80 | 1248 |
| Scaled 8-bit | 96.80 | 155 | 16 | 96.80 | 1237 |
| LZ4 | 155.94 | 155 | 16 | 192.65 | 1253 |
| Lossless bit packing | 54.15 | 155 | 16 | 179.22 | 1253 |
| Lossless Rice | 44.82 | 155 | 16 | 171.36 | 1253 |

Weak means a PCM report of −15 dB or below. Only matching payloads count
as retained. For example, µ-law produced 110 field decodes, one of which
was absent from PCM. The status of that additional message is unknown.

The field WAVs had sample standard deviations of 2.2–4.6 PCM counts and
absolute peaks of 10–73 out of 32,768. Rounding to multiples of 16 erased much
of the signal. Scaled 8-bit happened to fit every field sample exactly. On
the louder public FT8 files it lost 16 messages and changed matched SNRs by
0.55 dB on average in absolute terms. No synthetic run added an unexpected
payload. The only recorded FT4 slot contained 11 PCM decodes, all retained
by every variant.

## Packet model

Each 10 ms frame carries 120 mono samples. Rates include byte padding and
codec control bytes. The common eight-byte RX12 header adds 6.4 kbit/s to
each rate before QUIC/IP. All frames are independent.

* Fixed PCM12 rounds to the nearest 16 counts, ties away from zero, and
  saturates at the positive limit. G.711 µ-law uses one byte per sample.
* Scaled PCM stores a one-byte shift, discarding only the low bits needed
  to fit the frame's signed range into 8 or 12 bits.
* Lossless packing stores one width byte then exactly that many bits per
  folded signed sample. A silent frame needs just the width byte.
* Rice chooses the smallest encoded length over sample values or differences
  from the previous sample in the frame and parameters 0–14. The predictor
  resets to zero. A byte selects the predictor and parameter or raw fallback.
* LZ4 uses liblz4 1.10.0 on each 240-byte PCM block with a one-byte selector
  and raw fallback. Its sizes can differ from the router's 48 kHz Rust codec.

The C benchmark reads only test-generated packets. The Rust implementation
checks packet bounds and falls back to ordinary RX12 whenever Rice would
save no bytes. Router CPU load and end-to-end latency remain unmeasured.

## AUX OUT and production codec replay

Two 153-second captures on 2026-12-19 used the same 48 to 12 kHz filter.
RMS is the median of one-second windows after filtering. Rates here include
the application header and all frames, excluding QUIC, UDP and IP overhead.
Plain RX12 uses 198.4 kbit/s.

| AUX OUT | RMS dBFS | Peak counts | Rust Rice kbit/s | Nine-slot benchmark decodes kept |
|---|---:|---:|---:|---:|
| 7 | −80.35 | 73 | 49.40 | 155/155 |
| 10 | −74.79 | 135 | 60.37 | 175/175 |

The Rust codec reproduced all 3,672,000 samples exactly. Neither capture
clipped or needed a raw frame. The slots were recorded about 18 minutes
apart, so changes in band activity confound comparisons between settings.

## Reproduce

Install liblz4 development headers and use the public checkouts pinned in
[the original benchmark](README.md). The PCM build does not require libopus.
Run from the repo root in Bash.

```bash
b=experiments/opus
out=$(mktemp -d)
sh "$b/build.sh" "$out/bench" pcm
python3 "$b/run.py" "$out/bench" --pcm --seeds 80 > "$out/synth.jsonl"
mapfile -t files < <(python3 "$b/fixtures.py" ../ft8_lib)
python3 "$b/run.py" "$out/bench" --pcm --ft8 "${files[@]}" ../wsjtx/samples/FT8/210703_133430.wav \
    --ft4 ../wsjtx/samples/FT4/000000_000002.wav > "$out/public.jsonl"
python3 "$b/report.py" "$out/public.jsonl" "$out/synth.jsonl" > "$out/pcm.csv"
```

For separate field replay, pass `--pcm --ft8 /path/to/slots/*.wav` and save
the resulting JSONL outside Git. PCM metrics are frame count, payload byte
count and number of samples differing from the original. The harness aborts
on a lossless mismatch.
