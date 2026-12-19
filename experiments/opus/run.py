"""Run a paired PCM/Opus experiment. Emit one JSON object per slot, including raw decoder measurements."""

import argparse
import concurrent.futures
import json
from pathlib import Path
import subprocess
import sys
import wave


def read_slot(path, mode):
    frames = 165600 if mode == "ft8" else 70800
    with wave.open(str(path)) as src:
        if (src.getframerate(), src.getnchannels(), src.getsampwidth()) != (
            12000,
            1,
            2,
        ):
            raise ValueError(f"{path}: expected mono 12 kHz PCM16")
        data = src.readframes(frames)
        if len(data) != frames * 2:
            raise ValueError(f"{path}: incomplete capture")
        return data


def run(slot):
    mode, seed, path = slot
    pcm = read_slot(path, mode) if path else b""
    result = dict(
        mode=mode,
        seed=seed,
        name=path.name if path else str(seed),
        **({"lz4": version} if args.pcm else {"opus": version}),
        truth={},
        metrics={},
        messages={},
    )
    profiles = (
        ["pcm12", "mulaw", "scaled12", "scaled8", "lz4", "packed", "rice"]
        if args.pcm
        else [
            f"{profile}-{rate}"
            for profile in ("music", "lowdelay")
            for rate in (24, 32, 48, 64, 96)
        ]
    )
    for key in ["pcm", *profiles]:
        profile, _, rate = key.partition("-")
        command = [
            args.binary,
            str(int(mode == "ft4")),
            str(seed),
            profile,
            rate or "0",
        ]
        proc = subprocess.run(command, input=pcm, capture_output=True)
        if proc.returncode:
            raise RuntimeError(f"{command}: {proc.stderr.decode()}")
        messages = result["messages"][key] = {}
        truth = {}
        for line in proc.stdout.decode().splitlines():
            label, *values = line.split()
            if label == "packet":
                result["metrics"][key] = list(map(int, values))
            elif label == "codec":
                result["metrics"][key] = list(map(float, values))
                actual, delay, *_ = result["metrics"][key]
                if actual != int(rate) or not 0 <= delay <= 10:
                    raise ValueError(f"Unexpected codec output: {line}")
            elif label in ("truth", "found"):
                target = messages if label == "found" else truth
                target[values[0]] = list(map(float, values[1:]))
            else:
                raise ValueError(line)
        if key == "pcm":
            result["truth"] = truth
        elif truth != result["truth"] or key not in result["metrics"]:
            raise ValueError(f"Mismatched benchmark input or missing metrics for {key}")
    return result


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("binary", type=Path)
    parser.add_argument(
        "--pcm", action="store_true", help="compare PCM variants with the pcm build"
    )
    parser.add_argument("--seeds", type=int, default=0, help="synthetic slots per mode")
    parser.add_argument("--ft8", type=Path, nargs="+", default=[])
    parser.add_argument("--ft4", type=Path, nargs="+", default=[])
    parser.add_argument("-j", type=int, default=4)
    args = parser.parse_args()
    args.binary = args.binary.resolve()
    version = subprocess.check_output([args.binary], text=True).strip()
    if sys.byteorder != "little":
        parser.error("little-endian host required")
    slots = []
    for mode in ("ft8", "ft4"):
        slots.extend((mode, 0, path) for path in getattr(args, mode))
        slots.extend((mode, n, None) for n in range(1, args.seeds + 1))
    if not slots:
        parser.error("provide recordings or --seeds")
    with concurrent.futures.ThreadPoolExecutor(args.j) as pool:
        for record in pool.map(run, slots):
            print(json.dumps(record), flush=True)
