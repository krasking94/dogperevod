"""Download the pinned research files to the local cache. No app dependency."""

import csv
import hashlib
import time
from pathlib import Path
from urllib.request import Request, urlopen

HERE = Path(__file__).resolve().parent
CACHE = HERE.parents[1] / ".cache" / "video"
HEADERS = {"User-Agent": "DogPerevod/0.1 (https://github.com/krasking94/dogperevod)"}


def catalog():
    with (HERE / "sources.csv").open(encoding="utf-8", newline="") as f:
        return list(csv.DictReader(f))


def verify(path, entry):
    algorithm, digest = entry["digest"].split(":")
    with path.open("rb") as f:
        actual = hashlib.file_digest(f, algorithm).hexdigest()
    if path.stat().st_size != int(entry["bytes"]) or actual != digest:
        raise ValueError(f"Unexpected file size or digest for {entry['id']}")


def download(entry):
    key = entry["id"]
    if not key.removeprefix("play").isdecimal():
        raise ValueError(key)
    target = CACHE / key
    if target.exists():
        verify(target, entry)
        return
    url = entry["url"]
    if not url.startswith(("https://upload.wikimedia.org/", "https://zenodo.org/")):
        raise ValueError(url)
    temp = target.with_suffix(".part")
    print("Fetching", key, url, flush=True)
    with urlopen(Request(url, headers=HEADERS), timeout=90) as src, temp.open("wb") as dst:
        while chunk := src.read(1024 * 1024):
            dst.write(chunk)
            if dst.tell() > int(entry["bytes"]):
                raise ValueError(f"File too large for {key}")
    verify(temp, entry)
    temp.replace(target)
    time.sleep(0.5)


if __name__ == "__main__":
    CACHE.mkdir(exist_ok=True, parents=True)
    failed = []
    for item in sorted(catalog(), key=lambda x: int(x["bytes"])):
        try:
            download(item)
        except (OSError, ValueError) as e:
            print(item["id"], e)
            failed.append(item["id"])
    if failed:
        raise SystemExit(f"Failed files: {failed}")
    print("All files verified.")
