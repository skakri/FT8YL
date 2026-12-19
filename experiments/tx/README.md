# Digibrig TX audio replay

**Keep the 48 kHz waveform and test tone prediction plus Rice on the router.**
It reproduced all 10,183,680 original 48 kHz samples in this offline run.
The 12 kHz alternative saves more bandwidth but changes the waveform and
requires interpolation before playback.

Mean payload kbit/s over 12 equally weighted cases per mode, including codec
control bytes and excluding stream framing, QUIC, UDP and IP overhead.
These are averages over audio duration. Pre-staging sends data ahead of
playback, so instantaneous throughput can be higher.

| Audio path | FT8 | FT4 |
|---|---:|---:|
| 48 kHz PCM16 | 768.0 | 768.0 |
| Current staged TX, two raw seconds then LZ4 | 736.4 | 756.1 |
| 48 kHz LZ4 for every frame | 715.9 | 750.5 |
| 48 kHz second differences + Rice | 516.4 | 518.6 |
| 48 kHz fitted tone + Rice | 108.2 | 130.4 |
| 12 kHz PCM16 | 192.0 | 192.0 |
| 12 kHz existing RX Rice | 177.8 | 178.0 |
| 12 kHz second differences + Rice | 171.1 | 171.6 |
| 12 kHz fitted tone + Rice | 36.7 | 54.4 |

The Rice paths compress the prefix too. Each independent 10 ms
block stores two initial PCM16 samples and a control byte. Predict the next
sample as `round(c * last) - previous`. Second differences use c = 2.
The fitted version estimates c by least squares over that block and sends
it as a signed Q14 integer in two bytes. Rice code the signed residuals
using the smallest bit budget for k = 0 through 14. Use raw PCM when the
block would expand. The 48 kHz fitted predictor uses the production TX04/TX05 codec.
The host example verifies reconstructed samples against the input.
The other predictors remain offline experiments. The benchmark excludes
network overhead and router timing.

## Signal checks

The app's native generator produced six CQ messages per mode at base
frequencies 200, 750.25, 1500, 2250.5, 2900 and 3000 Hz, each at 25% and
100% gain. PCM quantization follows TransmitAudio. The 12 kHz alternative
uses zero insertion and a gain-four, 127-tap Blackman-windowed sinc at
4.8 kHz, centered offline to remove its 63-sample delay. A streaming
implementation must carry filter state and account for that delay.

* Whole-burst FFT energy above 6 kHz stayed below −86.7 dB relative to total
  power. Energy outside the tone range plus a 100 Hz margin rose by at most
  0.85 dB. These are digital measurements before the sound card and radio.
* At unity gain the interpolated waveform needed 3,559 sample clamps during
  PCM16 conversion. At 25% gain it needed none. The 12 kHz codec itself
  reproduced its own input exactly.
* Both paths passed through the same low-pass filter and decimation to
  12 kHz before adding matched Gaussian noise at six nominal SNRs from
  −21 to −6 dB in 2500 Hz. The decoder checked the transmitted payload
  in five paired trials per level and case. The 3000 Hz case was excluded
  from decoding because its higher tones exceed the decoder search window.

| Mode | Paired trials | 48 kHz hits | 12 kHz hits | Lost | Added |
|---|---:|---:|---:|---:|---:|
| FT8 | 300 | 243 | 243 | 0 | 0 |
| FT4 | 300 | 105 | 104 | 3 | 2 |

All five changes occurred at −15 or −12 dB. This small synthetic sample
does not establish a sensitivity difference. The 48 kHz lossless path
has identical input to the reference decoder by construction.

## Reproduce

From the repository root with Linux, a C compiler, liblz4 development
headers, Cargo, Python 3 and NumPy installed, run the following command.

```sh
sh experiments/tx/run.sh > /tmp/tx.csv
```

[Per-case results](results.csv) include relative whole-burst error power
(`error_db`), power outside the expanded tone range (`outside`), power at
or above 6 kHz (`high`) and paired payload counts by negative SNR magnitude.
No device access or radio transmission is involved.
