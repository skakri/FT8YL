"""Summarize JSON lines from run.py by source file, mode and codec."""

import csv
import json
from math import ceil
from pathlib import Path
from statistics import mean
import sys


def percentile(values, p):
    return round(sorted(values)[ceil(p * len(values)) - 1], 3) if values else ""


def stats(group, mode, slots, key):
    hits = total = kept = weak = weak_kept = extras = unknown = 0
    snr, dt, df, error, levels = [], [], [], [], []
    for slot in slots:
        pcm = slot["messages"]["pcm"]
        found = slot["messages"][key]
        truth = slot["truth"]
        total += len(pcm)
        hits += len(found)
        extras += len(found.keys() - pcm.keys())
        if truth:
            unknown += len(found.keys() - truth.keys())
            for msg in found.keys() & truth.keys():
                levels.append(truth[msg][0])
                error.append(abs(found[msg][0] - truth[msg][0]))
        for msg, (db, time, freq) in pcm.items():
            weak += db <= -15
            if msg in found:
                kept += 1
                weak_kept += db <= -15
                s, t, f = found[msg]
                snr.append(abs(s - db))
                dt.append(1000 * abs(t - time))
                df.append(abs(f - freq))
    return dict(
        group=group,
        mode=mode,
        codec=key,
        slots=len(slots),
        pcm=total,
        decoded=hits,
        kept=kept,
        lost=total - kept,
        added=extras,
        retained_pct=round(100 * kept / total, 2) if total else "",
        weak_pcm=weak,
        weak_kept=weak_kept,
        snr_mae_db=round(mean(snr), 3) if snr else "",
        snr_p95_db=percentile(snr, 0.95),
        dt_p95_ms=percentile(dt, 0.95),
        df_p95_hz=percentile(df, 0.95),
        dt_changed=sum(x > 0 for x in dt),
        unexpected=unknown if slots[0]["truth"] else "",
        weakest_true_db=min(levels, default=""),
        truth_mae_db=round(mean(error), 3) if error else "",
    )


if __name__ == "__main__":
    writer = None
    for name in sys.argv[1:]:
        records = [json.loads(line) for line in Path(name).read_text().splitlines()]
        for mode in ("ft8", "ft4"):
            slots = [r for r in records if r["mode"] == mode]
            if not slots:
                continue
            for key in slots[0]["messages"]:
                row = stats(Path(name).stem, mode, slots, key)
                if "lz4" in slots[0]:
                    frames, size, changed = map(
                        sum, zip(*(r["metrics"][key] for r in slots))
                    )
                    row.update(
                        frames=frames,
                        payload_bytes=size,
                        payload_kbps=round(0.8 * size / frames, 3),
                        changed_samples=changed,
                    )
                if writer is None:
                    writer = csv.DictWriter(
                        sys.stdout, fieldnames=row, lineterminator="\n"
                    )
                    writer.writeheader()
                writer.writerow(row)
