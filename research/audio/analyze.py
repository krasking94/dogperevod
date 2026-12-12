"""Measure two complete 'dog' subsets. Download only when explicitly requested."""

import argparse
import csv
import hashlib
import io
import re
import tarfile
from pathlib import Path
from urllib.request import urlopen

import numpy as np
from scipy.io import wavfile
from scipy.signal import resample_poly

HERE = Path(__file__).resolve().parent
CACHE = HERE.parents[1] / ".cache" / "audio"
ESC = "https://raw.githubusercontent.com/karolpiczak/ESC-50/33c8ce9eb2cf0b1c2f8bcf322eb349b6be34dbb6"
BARK = "https://zenodo.org/records/3563990/files/barkmeow_v0.2.tar.gz"
RATE = 16_000


def cached(url, download, sha256):
    path = CACHE / url.rsplit("/", 1)[1]
    if path.exists():
        content = path.read_bytes()
    elif download:
        CACHE.mkdir(parents=True, exist_ok=True)
        with urlopen(url, timeout=90) as response:
            content = response.read(35_000_000)
    else:
        raise FileNotFoundError(f"Missing {path.name}. Run with --download.")
    if hashlib.sha256(content).hexdigest() != sha256:
        raise ValueError(f"Unexpected SHA256 for {path.name}")
    if not path.exists():
        path.write_bytes(content)
    return content


def sources(download):
    metadata = cached(f"{ESC}/meta/esc50.csv", download,
                      "ca660da60191a97de289983a05821c9382d852a38a2ba8428980816b68cf6246")
    credits = cached(f"{ESC}/LICENSE", download,
                     "f6aec3a3283a2efdcbb1feff334adad7ab17c097bdec0cbb4eebdb9e16886074")
    with (HERE / "clips.csv").open(encoding="utf-8") as f:
        hashes = {row["file"]: row["sha256"] for row in csv.DictReader(f)}
    for row in csv.DictReader(io.StringIO(metadata.decode())):
        if row["category"] != "dog" or row["esc10"] != "True":
            continue
        name = row["filename"]
        stem = re.escape(name.removesuffix("-0.wav"))
        match = re.search(rf"\[{stem}\.ogg\]:\s+clip derived from (.*?) \(http://www\."
                          r"(freesound\.org/.*?)\) by (.*?) \[(.*?)\]", credits.decode())
        if not match:
            raise ValueError(f"Missing credit for {name}")
        title, url, author, rights = match.groups()
        file_url = f"{ESC}/audio/{name}"
        yield dict(dataset="ESC-10", file=name, url=file_url, license="CC BY 3.0",
                   original=title, source="https://" + url, author=author, rights=rights,
                   fold=row["fold"]), cached(file_url, download, hashes[name])

    archive = cached(BARK, download,
                     "d47826703a65cb5a2e11f55f1097202641e0d00bd337003168f3e2ce433b8ee4")
    with tarfile.open(fileobj=io.BytesIO(archive)) as bundle:
        for item in sorted(bundle.getmembers(), key=lambda m: m.name):
            if item.isfile() and re.fullmatch(r"barkmeow/dog/dog_\d+\.wav", item.name):
                yield dict(dataset="BarkMeowDB", file=item.name, url=BARK, license="CC BY 4.0",
                           original="", source="https://doi.org/10.5281/zenodo.3563990",
                           author="Dan Suh", rights="", fold=""), bundle.extractfile(item).read()


def mono16k(data):
    rate, samples = wavfile.read(io.BytesIO(data))
    if samples.dtype.kind == "i":
        x = samples.astype(float) / (1 << (8 * samples.itemsize - 1))
    elif samples.dtype.kind == "f":
        x = samples.astype(float)
    else:
        raise ValueError(f"Unexpected WAV sample type {samples.dtype}")
    if x.ndim == 2:
        x = x.mean(axis=1)
    if not len(x) or not np.isfinite(x).all():
        raise ValueError("Empty or invalid samples")
    if rate != RATE:
        x = resample_poly(x, RATE, rate)
    return rate, len(samples) / rate, x


def measures(x):
    # Independent 20 ms frames. A final partial frame is zero-padded.
    size = RATE // 50
    frames = np.pad(x, (0, -len(x) % size)).reshape(-1, size)
    frames -= frames.mean(axis=1, keepdims=True)
    energy = np.mean(frames ** 2, axis=1)
    if not energy.max():
        raise ValueError("No alternating signal")
    active = energy >= energy.max() / 100
    power = abs(np.fft.rfft(frames[active] * np.hanning(size))) ** 2
    freq = np.fft.rfftfreq(size, d=1 / RATE)
    spectrum = power.sum(axis=0)
    spectrum[freq < 100] = 0
    if not spectrum.sum():
        raise ValueError("No energy above 100 Hz")
    return dict(active_pct=round(100 * active.mean(), 2),
                bursts=int(np.count_nonzero(np.diff(active.astype(int), prepend=0) == 1)),
                peak_hz=int(freq[spectrum.argmax()]),
                centroid_hz=round(float(np.average(freq, weights=spectrum)), 1),
                below_2khz_pct=round(float(100 * spectrum[freq < 2000].sum() / spectrum.sum()), 2))


def mark_repeats(rows, samples):
    # SHA256 differs when the same recording is merely converted to another rate.
    for size in {len(x) for x in samples}:
        subset = [i for i, x in enumerate(samples) if len(x) == size]
        matrix = np.stack([samples[i] for i in subset])
        matrix /= np.linalg.norm(matrix, axis=1, keepdims=True)
        cosines = np.abs(matrix @ matrix.T)
        for i, index in enumerate(subset):
            row = rows[index]
            row.update(repeats="", cosine="")
            if i and cosines[i, :i].max() >= .99:
                other = int(cosines[i, :i].argmax())
                row.update(repeats=rows[subset[other]]["file"],
                           cosine=round(float(cosines[i, other]), 8))


def analyze(download=False):
    results = []
    signals = []
    for source, data in sources(download):
        rate, seconds, samples = mono16k(data)
        signals.append(samples)
        results.append(dict(**source, sha256=hashlib.sha256(data).hexdigest(),
                            rate_hz=rate, seconds=seconds, **measures(samples)))
    mark_repeats(results, signals)
    for dataset, expected in [("ESC-10", 40), ("BarkMeowDB", 46)]:
        rows = [row for row in results if row["dataset"] == dataset]
        if len(rows) != expected or len({row["sha256"] for row in rows}) != expected:
            raise ValueError(f"Missing or repeated files in {dataset}")
        print(dataset, len(rows), "clips,", round(sum(r["seconds"] for r in rows), 3), "s")
    keep = [row for row in results if not row["repeats"]]
    print("After deduplication:", len(keep), "clips,", round(sum(r["seconds"] for r in keep), 3), "s")
    for key in ("active_pct", "bursts", "peak_hz", "centroid_hz", "below_2khz_pct"):
        print(key, "p25/50/75", np.percentile([row[key] for row in keep], [25, 50, 75]))
    return results


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--download", action="store_true", help="Fetch missing files (~50 MB)")
    rows = analyze(parser.parse_args().download)
    with (HERE / "clips.csv").open("w", encoding="utf-8", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=list(rows[0]), lineterminator="\n")
        writer.writeheader()
        writer.writerows(rows)
