"""Paired offline TX replay. No radio, QUIC or Android device required."""

import csv
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import subprocess
import sys

import numpy as np

tools, sizes = Path(sys.argv[1]), sys.argv[2]
t = np.arange(-63, 64)
fir = np.sinc(0.2 * t) * np.blackman(len(t))
fir /= fir.sum()


def pcm(x):
    return np.clip(np.floor(x.astype(float) + 0.5), -32768, 32767).astype("<i2")


def generate(ft4, hz, text, rate, gain):
    data = subprocess.check_output(
        [tools / "generate", str(ft4), str(rate), str(hz), text]
    )
    payload, raw = data.split(b"\n", 1)
    samples = pcm(np.frombuffer(raw, np.float32) * np.float32(gain * 32768))
    assert samples.size % (rate // 100) == 0
    lengths = subprocess.check_output([sizes, str(rate)], input=samples.tobytes())
    return (
        payload,
        samples,
        [int(n) * 0.008 * rate / samples.size for n in lengths.split()],
    )


def spectrum(x, hz, ft4):
    # Include the waveform ramps. A whole-burst FFT avoids arbitrary block cuts.
    power = abs(np.fft.rfft(x.astype(float))) ** 2
    freq = np.fft.rfftfreq(len(x), 1 / 48000)
    upper = hz + (3 / 0.048 if ft4 else 7 / 0.16)
    outside = (freq < hz - 100) | (freq > upper + 100)
    return [
        10 * np.log10(power[mask].sum() / power.sum())
        for mask in (outside, freq >= 6000)
    ]


def replay(x, ft4, payload, seed, snr):
    # Matched noise and alignment on both paths in 2500 Hz.
    signal = np.convolve(x, fir, mode="same")[::4]
    signal /= np.sqrt(np.mean(signal**2))
    n = 70800 if ft4 else 165600
    slot = np.random.default_rng(seed).standard_normal(n)
    start = 2400 if ft4 else 6000
    slot[start : start + len(signal)] += signal * np.sqrt(
        2500 / 6000 * 10 ** (snr / 10)
    )
    output = subprocess.check_output(
        [tools / "decode", str(ft4), "0", "pcm", "0"],
        input=pcm(slot * 1000).tobytes(),
        stderr=subprocess.DEVNULL,
    )
    return int(
        any(line.startswith(b"found " + payload + b" ") for line in output.splitlines())
    )


def cases():
    for ft4 in (0, 1):
        for i, hz in enumerate((200, 750.25, 1500, 2250.5, 2900, 3000)):
            for gain in (0.25, 1.0):
                text = f"CQ K{i + 1}ABC FN31"
                payload, ref, a = generate(ft4, hz, text, 48000, gain)
                target, low, b = generate(ft4, hz, text, 12000, gain)
                assert payload == target and len(ref) == 4 * len(low)
                up = np.zeros(len(ref))
                up[::4] = low
                filtered = np.convolve(up, 4 * fir, mode="same")
                clipped = np.count_nonzero(
                    (filtered >= 32767.5) | (filtered < -32768.5)
                )
                out = pcm(filtered)
                delta = out.astype(float) - ref
                error_db = 10 * np.log10(
                    np.mean(delta**2) / np.mean(ref.astype(float) ** 2)
                )
                # At 3000 Hz the modulated tones exceed the decoder's search window.
                hits = [""] * (4 * len(levels))
                if hz < 3000:
                    base = 1000 * ft4 + 100 * i + 50 * int(gain)
                    hits = []

                    def pair(case):
                        seed, snr = case
                        return [replay(x, ft4, payload, seed, snr) for x in (ref, out)]

                    with ThreadPoolExecutor(max_workers=6) as pool:
                        for j, snr in enumerate(levels):
                            cases_at_level = [
                                (base + j * 5 + seed, snr) for seed in range(5)
                            ]
                            pairs = list(pool.map(pair, cases_at_level))
                            hits.extend(
                                [
                                    *np.sum(pairs, axis=0),
                                    pairs.count([1, 0]),
                                    pairs.count([0, 1]),
                                ]
                            )
                yield [
                    "FT4" if ft4 else "FT8",
                    hz,
                    gain,
                    *a,
                    b[0],
                    *b[2:],
                    *spectrum(ref, hz, ft4),
                    *spectrum(out, hz, ft4),
                    error_db,
                    clipped,
                    *hits,
                ]


levels = [-21, -19, -17, -15, -12, -6]
writer = csv.writer(sys.stdout, lineterminator="\n")
writer.writerow(
    "mode hz gain lz4_48 staged_48 diff2_48 tone_48 rice_12 diff2_12 tone_12 "
    "outside48_db high48_db outside12_db high12_db error_db clipped".split()
    + [
        f"{name}_{-snr}"
        for snr in levels
        for name in ("hits48", "hits12", "lost", "added")
    ]
)
for row in cases():
    writer.writerow(
        [round(x, 3) if isinstance(x, (float, np.floating)) else x for x in row]
    )
    sys.stdout.flush()
