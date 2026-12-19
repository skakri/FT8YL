"""List distinct, native 12 kHz FT8 test WAVs in an ft8_lib checkout."""

import hashlib
from pathlib import Path
import sys
import wave

seen = set()
for path in sorted((Path(sys.argv[1]) / "test/wav").rglob("*.wav")):
    with wave.open(str(path)) as src:
        if (
            src.getframerate(),
            src.getnchannels(),
            src.getsampwidth(),
            src.getnframes(),
        ) != (12000, 1, 2, 180000):
            continue
        key = hashlib.sha256(src.readframes(165600)).digest()
        if key not in seen:
            print(path)
            seen.add(key)
