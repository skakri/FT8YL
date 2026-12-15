#!/usr/bin/env python3
"""Run the real transmitter and queue tests, including delayed final callbacks."""
from pathlib import Path
import subprocess

ROOT = Path(__file__).resolve().parents[2]


def test_candidate_completion():
    subprocess.run(
        ["cargo", "test", "--locked", "--manifest-path", "digibrig-android/Cargo.toml",
         "--test", "candidate_queue", "--test", "qso_sequencer", "--test", "final_message"],
        cwd=ROOT, check=True,
    )


if __name__ == "__main__":
    test_candidate_completion()
