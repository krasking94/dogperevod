"""Offline frequency-band audit of the unresampled ESC-10 WAV files."""
import csv
import hashlib
import io
from pathlib import Path

import numpy as np
from scipy.io import wavfile

HERE = Path(__file__).resolve().parent
CACHE = HERE.parents[1] / ".cache"
RATE = 44100
SIZE, HOP = 1764, 882  # 40 ms, 20 ms
WINDOW = np.hanning(SIZE + 1)[:-1]  # periodic Hann
BANDS = {"main": (100, 8000), "18_20": (18000, 20000), "20_21p5": (20000, 21500)}
MIN_FRAMES = 5


def band_power(x):
    frames = np.lib.stride_tricks.sliding_window_view(x, SIZE)[::HOP]
    spectrum = np.abs(np.fft.rfft(frames * WINDOW)) ** 2
    # One-sided mean-square scaling. All three bands omit DC and Nyquist.
    spectrum *= 2 / (SIZE * np.sum(WINDOW**2))
    return {key: spectrum[:, lo * SIZE // RATE:hi * SIZE // RATE].sum(axis=1)
            for key, (lo, hi) in BANDS.items()}


def db(num, den):
    if num <= 0 or den <= 0:
        return ""
    return round(float(10 * np.log10(num / den)), 3)


def measure(x):
    bands = band_power(x)
    ref = bands["main"]
    if ref.max() <= 0:
        raise ValueError("Empty reference band")
    active = ref >= ref.max() * .01
    # Keep low-energy windows away from transients and omit near-digital silence.
    near = np.convolve(active.astype(int), np.ones(7, dtype=int), mode="same") > 0
    quiet = ~near & (ref <= ref.max() * .001) & (ref >= 1e-8)
    paired = min(active.sum(), quiet.sum()) >= MIN_FRAMES
    result = {"active_n": int(active.sum()), "quiet_n": int(quiet.sum()), "paired": int(paired)}
    for key, p in bands.items():
        if key != "main":
            result[f"full_{key}_db"] = db(p.sum(), ref.sum())
            result[f"active_{key}_db"] = db(p[active].sum(), ref[active].sum())
            result[f"quiet_{key}_db"] = db(p[quiet].sum(), ref[quiet].sum()) if paired else ""
        result[f"delta_{key}_db"] = db(p[active].mean(), p[quiet].mean()) if paired else ""
    return result


def load():
    with (HERE.parent / "model/evaluation.csv").open(encoding="utf-8") as file:
        for row in csv.DictReader(file):
            name = row["clip"]
            if name != Path(name).name or not name.endswith(".wav"):
                raise ValueError(name)
            paths = [CACHE / sub / name for sub in ("audio", "model")]
            path = next((p for p in paths if p.is_file()), None)
            if path is None:
                raise FileNotFoundError(f"{name}: populate the audio and model caches first")
            data = path.read_bytes()
            if hashlib.sha256(data).hexdigest() != row["sha256"]:
                raise ValueError(f"SHA-256 mismatch for {name}")
            rate, pcm = wavfile.read(io.BytesIO(data))
            if rate != RATE or pcm.shape != (RATE * 5,) or pcm.dtype != np.int16:
                raise ValueError(f"Unexpected WAV format for {name}")
            yield dict(clip=name, category=row["category"], source=row["source"],
                       rail_samples=int(np.count_nonzero((pcm == -32768) | (pcm == 32767))),
                       **measure(pcm.astype(float) / 32768))


def report(rows):
    for group in ("dog", "controls", "rooster", "crying_baby", "sneezing", "clock_tick"):
        subset = [r for r in rows if (r["category"] != "dog" if group == "controls"
                                      else r["category"] == group)]
        pairs = [r for r in subset if r["paired"]]
        print(group, len(subset), "sources", len({r["source"] for r in subset}),
              "rail", sum(r["rail_samples"] > 0 for r in subset), "pairs", len(pairs))
        for key in ("full_18_20_db", "full_20_21p5_db", "delta_main_db",
                    "delta_18_20_db", "delta_20_21p5_db"):
            valid = [r for r in subset if r[key] != ""]
            if not valid:
                continue
            values = [r[key] for r in valid]
            by_source = [np.median([r[key] for r in valid if r["source"] == s])
                         for s in {r["source"] for r in valid}]
            print(" ", key, "p25/50/75", np.percentile(values, [25, 50, 75]).round(3),
                  "source median", np.median(by_source).round(3))
        rises = [r for r in pairs if r["delta_20_21p5_db"] != "" and r["delta_20_21p5_db"] >= 6]
        print("  +6 dB or more", len(rises), "including rails", sum(r["rail_samples"] > 0 for r in rises))


def self_check():
    # Synthetic numeric arrays only. Each tone sits on an exact FFT bin.
    t = np.arange(RATE * 5) / RATE
    x = sum(amp * np.sin(2 * np.pi * freq * t)
            for freq, amp in [(1000, .5), (19000, .005), (21000, .0005)])
    row = measure(x)
    assert row["full_18_20_db"] == -40 and row["full_20_21p5_db"] == -60
    assert not row["paired"] and row["delta_20_21p5_db"] == ""
    x[RATE * 2:] *= .01
    row = measure(x)
    assert row["paired"] and abs(row["delta_20_21p5_db"] - 40) < .5


if __name__ == "__main__":
    self_check()
    rows = list(load())
    if len(rows) != 198 or len({r["clip"] for r in rows}) != 198:
        raise ValueError("Unexpected input manifest")
    report(rows)
    with (HERE / "bands.csv").open("w", encoding="utf-8", newline="") as file:
        writer = csv.DictWriter(file, fieldnames=list(rows[0]), lineterminator="\n")
        writer.writeheader()
        writer.writerows(rows)
