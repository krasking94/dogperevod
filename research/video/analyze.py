"""Measure full tracks and compare example video audio with reviewed play sessions."""

import csv
import json
import subprocess
import tempfile
from collections import Counter, defaultdict
from pathlib import Path
from zipfile import ZipFile

import numpy as np

from fetch import CACHE, HERE, catalog, verify

RATE = 16000
WINDOW = 320  # 20 ms


def save(filename, rows):
    with (HERE / filename).open("w", encoding="utf-8", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=list(rows[0]), lineterminator="\n")
        writer.writeheader()
        writer.writerows(rows)


def decode(path, *args):
    return subprocess.check_output(
        ["ffmpeg", "-nostdin", "-v", "error", "-xerror", "-i", str(path), *args, "-"]
    )


def audio(path):
    pcm = decode(path, "-map", "0:a:0", "-ac", "1", "-ar", str(RATE), "-f", "f32le")
    return np.frombuffer(pcm, dtype="<f4")


def envelope(pcm):
    """Relative level in complete 20 ms blocks, with a -120 dB floor."""
    blocks = pcm[:len(pcm) // WINDOW * WINDOW].reshape(-1, WINDOW)
    return 10 * np.log10(np.maximum(np.mean(blocks ** 2, axis=1, dtype=float), 1e-12))


def centroid(pcm):
    """Power-weighted spectral centroid in Hz, including short final blocks."""
    if len(pcm) % WINDOW:
        pcm = np.pad(pcm, (0, WINDOW - len(pcm) % WINDOW))
    blocks = pcm.reshape(-1, WINDOW)
    spectrum = np.zeros(WINDOW // 2 + 1)
    taper = np.hanning(WINDOW)
    for start in range(0, len(blocks), 2048):
        batch = blocks[start:start + 2048] * taper
        spectrum += np.sum(abs(np.fft.rfft(batch)) ** 2, axis=0)
    if not spectrum.sum():
        raise ValueError("Silent track or event")
    return float(spectrum @ np.fft.rfftfreq(WINDOW, 1 / RATE) / spectrum.sum())


def track(src, path, pcm):
    frames = 0
    change = ""
    info = subprocess.check_output([
        "ffprobe", "-v", "error", "-show_entries", "stream=codec_type", "-of", "json", str(path)
    ])
    if any(s["codec_type"] == "video" for s in json.loads(info)["streams"]):
        data = decode(path, "-map", "0:v:0", "-vf",
                      "setpts=PTS-STARTPTS,fps=4,scale=160:90,format=gray", "-f", "rawvideo")
        gray = np.frombuffer(data, dtype=np.uint8).reshape(-1, 90, 160)
        frames = len(gray)
        change = round(float(np.mean(np.abs(np.diff(gray.astype(np.int16), axis=0)))) / 255 * 100, 2)
    levels = envelope(pcm)
    return dict(source=src, file=path.name, seconds=round(len(pcm) / RATE, 3),
                frames_4fps=frames, frame_change_pct=change,
                p95_dbfs=round(float(np.percentile(levels, 95)), 2),
                centroid_hz=round(centroid(pcm))), levels


def best_offset(sample, session):
    """Pearson correlation of sample level with each equally long session window."""
    n = len(sample)
    centered = sample - sample.mean()
    baseline = session - session.mean()
    sums = np.correlate(baseline, np.ones(n))
    squares = np.correlate(baseline ** 2, np.ones(n))
    denom = np.linalg.norm(centered) * np.sqrt(np.maximum(squares - sums ** 2 / n, 0))
    corr = np.correlate(baseline, centered) / np.maximum(denom, 1e-12)
    i = int(np.argmax(corr))
    parts = zip(np.array_split(sample, 2), np.array_split(session[i:i+n], 2))
    weaker_half = min(np.corrcoef(a, b)[0, 1] for a, b in parts)
    return float(corr[i]), float(weaker_half), i * WINDOW / RATE


def reviewed_events(archive):
    sessions = {}
    for name in archive.namelist():
        if "/SecondLayer/P-" not in name or not name.endswith(".Table"):
            continue
        rows = archive.read(name).decode("utf-8-sig").splitlines()
        sessions[Path(name).stem] = [
            (float(r["tmin"]), float(r["tmax"]), r["text"].strip())
            for r in csv.DictReader(rows, delimiter="\t") if r["tier"] == "calls"
        ]
    return sessions


def analyze_play(work, measurements):
    clips = {}
    with ZipFile(CACHE / "play01") as videos:
        for member in sorted(videos.namelist()):
            p = work / Path(member).name
            if p.suffix == ".mp4" and p.name.startswith("P-"):
                p.write_bytes(videos.read(member))
                row, levels = track("play01", p, audio(p))
                measurements.append(row)
                clips[p.name[:4]] = levels

    with ZipFile(CACHE / "play04") as annotations:
        events = reviewed_events(annotations)
    with (CACHE / "play05").open(encoding="utf-8-sig") as metadata:
        expected = {Path(r["Audio_file"]).stem for r in csv.DictReader(metadata, delimiter=";")}
    stats = defaultdict(list)
    matches = defaultdict(list)
    with ZipFile(CACHE / "play03") as recordings:
        for member in sorted(recordings.namelist()):
            p = work / Path(member).name
            if p.suffix.lower() != ".wav" or not p.name.startswith("P-"):
                continue
            dog = p.name[:4]
            p.write_bytes(recordings.read(member))
            pcm = audio(p)
            row, levels = track("play03", p, pcm)
            measurements.append(row)
            matches[dog].append((*best_offset(clips[dog], levels), p.stem))
            for t1, t2, label in events[p.stem]:
                a, b = round(t1 * RATE), round(t2 * RATE)
                if not 0 <= a < b <= len(pcm):
                    raise ValueError((p.stem, label, t1, t2, len(pcm) / RATE))
                stats[label].append((dog, t2 - t1, centroid(pcm[a:b])))
            p.unlink()

    found = {m[-1] for candidates in matches.values() for m in candidates}
    if expected != found or set(events) != expected or set(matches) != set(clips):
        raise ValueError("Mismatched participants, sessions or annotations")

    alignments = []
    for dog, candidates in sorted(matches.items()):
        corr, half, start, key = max(candidates)
        end = start + len(clips[dog]) * WINDOW / RATE
        accepted = corr >= 0.8 and half >= 0.6
        counts = Counter(label for a, b, label in events[key] if start <= (a+b)/2 < end)
        alignments.append(dict(clip=dog, best_r=round(corr, 3), min_half_r=round(half, 3),
                               session=key if accepted else "", start_s=round(start, 2) if accepted else "",
                               calls=json.dumps(counts, sort_keys=True) if accepted else ""))

    summary = []
    for label, values in sorted(stats.items()):
        dogs, durations, centers = zip(*values)
        q1, median, q3 = [round(x * 1000) for x in np.percentile(durations, [25, 50, 75])]
        summary.append(dict(label=label, events=len(values), dogs=len(set(dogs)), q25_ms=q1,
                            median_ms=median, q75_ms=q3, median_centroid_hz=round(np.median(centers))))
    return summary, alignments


if __name__ == "__main__":
    entries = catalog()
    for e in entries:
        verify(CACHE / e["id"], e)
    rows = []
    for entry in entries:
        if entry["id"].isdigit():
            path = CACHE / entry["id"]
            rows.append(track(entry["id"], path, audio(path))[0])
    with tempfile.TemporaryDirectory(dir=CACHE) as folder:
        labels, offsets = analyze_play(Path(folder), rows)
    save("tracks.csv", rows)
    save("events.csv", labels)
    save("alignment.csv", offsets)
