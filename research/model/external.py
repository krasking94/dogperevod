"""Run the frozen phone scorer on Commons video soundtracks and bundled PCM clips."""
import csv
import hashlib
import io
import struct
import subprocess

import numpy as np

from train import APP, CACHE, HERE, ROOT, features


def soundtracks():
    video = HERE.parent / "video"
    with (video / "tracks.csv").open(encoding="utf-8") as file:
        videos = {r["source"] for r in csv.DictReader(file) if int(r["frames_4fps"]) > 0}
    with (video / "sources.csv").open(encoding="utf-8") as file:
        for row in csv.DictReader(file):
            key = row["id"]
            if not key.isdecimal() or key not in videos:
                continue
            path = ROOT / ".cache/video" / key
            with path.open("rb") as stream:
                digest = hashlib.file_digest(stream, "sha1").hexdigest()
            if "sha1:" + digest != row["digest"]:
                raise ValueError(f"Unexpected source file {key}")
            yield key, decode(path)
    for key in ("cue_voice", "cue_come", "cue_place"):
        yield key, (ROOT / "app/src/main/res/raw" / (key + ".pcm")).read_bytes()


def decode(path):
    return subprocess.check_output(["ffmpeg", "-nostdin", "-loglevel", "error",
                                    "-i", path, "-map", "0:a:0",
                                    "-af", "aresample=16000,atrim=end_sample=96000",
                                    "-ac", "1", "-f", "s16le", "-"])


def analyze(clips):
    batch = io.BytesIO()
    for pcm in clips.values():
        x = np.frombuffer(pcm, dtype="<i2")[:96000]
        if not len(x):
            raise ValueError("Empty audio track")
        batch.write(struct.pack(">i", len(x)))
        batch.write(x.astype(">i2").tobytes())
    batch.write(struct.pack(">i", 0))
    usable, data = features(batch.getvalue(), len(clips))
    subprocess.run(["javac", "--release", "17", "-cp", CACHE, "-d", CACHE,
                    APP / "BarkModel.java", HERE / "Verify.java"], check=True)
    output = subprocess.check_output(["java", "-cp", CACHE, "Verify"], input=batch.getvalue())
    return usable, data, np.frombuffer(output, dtype=">f8")


def main():
    clips = dict(soundtracks())
    usable, data, scores = analyze(clips)
    with (HERE / "external.csv").open("w", encoding="utf-8", newline="") as file:
        writer = csv.writer(file, lineterminator="\n")
        writer.writerow(["source", "seconds", "centroid_hz", "centroid_std_hz", "score"])
        for i, (key, pcm) in enumerate(clips.items()):
            writer.writerow([key, f"{min(len(pcm)/32000, 6):.3f}",
                             f"{data[i, 40]:.1f}" if usable[i] else "",
                             f"{data[i, 41]:.1f}" if usable[i] else "",
                             f"{scores[i]:.6f}" if usable[i] else ""])


if __name__ == "__main__":
    main()
