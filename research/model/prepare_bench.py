"""Export the cached test recordings for Android as 16 kHz mono PCM16LE, up to 6 s.

Run with python -B research/model/prepare_bench.py after populating the audio,
video and model caches. No downloads, model fitting or bundled cues.
"""
import csv
import hashlib
import io
from pathlib import Path
import struct
import tarfile

import numpy as np
from scipy.io import wavfile

from external import soundtracks
from train import HERE, ROOT, inputs

OUT = ROOT / ".cache/bench/samples"
LIMIT = 6 * 16000


def esc_clips():
    # Reuse precisely the PCM supplied to the Java feature extractor, swapping byte order.
    rows, batch = inputs()
    stream = io.BytesIO(batch)
    for name, *_ in rows:
        size, = struct.unpack(">i", stream.read(4))
        pcm = np.frombuffer(stream.read(size * 2), dtype=">i2")
        if len(pcm) != 80000:
            raise ValueError(f"Unexpected length for {name}")
        yield Path(name).stem, pcm.astype("<i2").tobytes()


def barkmeow_clips():
    with (HERE.parent / "audio/clips.csv").open(encoding="utf-8") as file:
        clips = {r["file"]: r["sha256"] for r in csv.DictReader(file)
                 if r["dataset"] == "BarkMeowDB" and not r["repeats"]}
    with tarfile.open(ROOT / ".cache/audio/barkmeow_v0.2.tar.gz") as archive:
        for name, checksum in clips.items():
            blob = archive.extractfile(name).read()
            if hashlib.sha256(blob).hexdigest() != checksum:
                raise ValueError(f"Checksum mismatch for {name}")
            rate, samples = wavfile.read(io.BytesIO(blob))
            if rate != 16000 or samples.ndim != 1 or samples.dtype.kind != "f":
                raise ValueError(f"Unexpected format for {name}")
            x = samples[:LIMIT].astype(float)
            # Attenuate out-of-range float recordings only. Preserve the others' levels.
            x *= 32767 / max(1, np.abs(x).max())
            yield Path(name).stem, np.rint(x).astype("<i2").tobytes()


def main():
    clips = dict(esc_clips())
    clips.update((key, pcm) for key, pcm in soundtracks() if key.isdecimal())
    clips.update(barkmeow_clips())
    if len(clips) != 198 + 7 + 6:
        raise ValueError("Unexpected clip count")
    OUT.mkdir(parents=True, exist_ok=True)
    for key, pcm in clips.items():
        if not 0 < len(pcm) <= 2 * LIMIT or len(pcm) % 2:
            raise ValueError(f"Unexpected PCM length for {key}")
        (OUT / (key + ".pcm")).write_bytes(pcm)
    print(f"{len(clips)} clips, {sum(map(len, clips.values()))} bytes in {OUT}")


if __name__ == "__main__":
    main()
