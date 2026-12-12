"""Select CC0 and CC-BY clips from five ESC-10 categories only."""
import csv
import hashlib
import io
from pathlib import Path
import re
from concurrent.futures import ThreadPoolExecutor
from time import sleep
from urllib.request import Request, urlopen

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
CACHE = ROOT / ".cache/model"
AUDIO = ROOT / ".cache/audio"
REV = "33c8ce9eb2cf0b1c2f8bcf322eb349b6be34dbb6"
BASE = f"https://raw.githubusercontent.com/karolpiczak/ESC-50/{REV}/"
CATEGORIES = {"dog", "rooster", "sneezing", "crying_baby", "clock_tick"}


def read(url, hashes, download):
    name = url.split("/")[-1]
    if not re.fullmatch(r"[a-zA-Z0-9_.-]+", name) or name in (".", ".."):
        raise ValueError(name)
    path = AUDIO / name if (AUDIO / name).is_file() else CACHE / name
    if path.is_file():
        data = path.read_bytes()
        if hashlib.sha256(data).hexdigest() != hashes[name]:
            raise ValueError(f"Unexpected SHA-256 for {name}")
        return data
    if not download:
        raise FileNotFoundError(f"Missing {name}. Run research/model/dataset.py first.")
    CACHE.mkdir(parents=True, exist_ok=True)
    for attempt in range(4):
        try:
            with urlopen(Request(url, headers={"User-Agent": "dogperevod-research/1.0"}),
                         timeout=60) as response:
                data = response.read(1_000_000)
            if hashlib.sha256(data).hexdigest() != hashes[name]:
                raise ValueError(f"Unexpected SHA-256 for {name}")
            path.write_bytes(data)
            return data
        except (OSError, ValueError):
            if attempt == 3:
                raise
            sleep(2 ** attempt)


def esc(fetch):
    license_text = fetch(BASE + "LICENSE").decode()
    by_id = {}
    for line in license_text.splitlines():
        if line.startswith("- ["):
            key = line.split("]")[0][3:].removesuffix(".ogg")
            by_id[key] = line.removeprefix("- ")
    rows = csv.DictReader(io.StringIO(fetch(BASE + "meta/esc50.csv").decode()))
    for row in rows:
        if row["esc10"] != "True" or row["category"] not in CATEGORIES:
            continue
        name = row["filename"]
        credit = by_id[name.rsplit("-", 1)[0]]
        if not credit.endswith(("[CC0]", "[CC-BY]")):
            continue
        yield name, row["category"], int(row["fold"]), "esc-" + row["src_file"], credit


def corpus(download=False):
    with (HERE / "evaluation.csv").open(encoding="utf-8") as handle:
        hashes = {row["clip"]: row["sha256"] for row in csv.DictReader(handle)}
    hashes.update({
        "esc50.csv": "ca660da60191a97de289983a05821c9382d852a38a2ba8428980816b68cf6246",
        "LICENSE": "f6aec3a3283a2efdcbb1feff334adad7ab17c097bdec0cbb4eebdb9e16886074",
    })

    def fetch(url):
        return read(url, hashes, download)

    entries = list(esc(fetch))
    if len(entries) != 198:
        raise ValueError("Unexpected ESC-10 selection")
    with ThreadPoolExecutor(max_workers=5) as pool:
        urls = [BASE + "audio/" + row[0] for row in entries]
        for row, data in zip(entries, pool.map(fetch, urls)):
            yield *row, data


if __name__ == "__main__":
    print(sum(1 for _ in corpus(download=True)), "WAV files available")
