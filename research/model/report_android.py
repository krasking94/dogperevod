"""Parse the text stream produced by our test-only Android instrumentation."""
import collections
import csv
from pathlib import Path

HERE = Path(__file__).resolve().parent
LOG = HERE.parents[1] / ".cache/bench.log"


def main():
    text = LOG.read_text(encoding="utf-8-sig")
    if "INSTRUMENTATION_CODE: -1" not in text or "checked=9 cues + 261 samples" not in text:
        raise ValueError("Incomplete Android benchmark")
    with (HERE / "evaluation.csv").open(encoding="utf-8") as file:
        groups = {Path(r["clip"]).stem: r["category"] for r in csv.DictReader(file)}
    groups.update({f"cue_{stem}": "app" for stem in "voice come place sit down stand heel paw fetch".split()})
    with (HERE / "external.csv").open(encoding="utf-8") as file:
        groups.update({r["source"]: "video" for r in csv.DictReader(file) if r["source"].isdigit()})
    groups.update({f"dog_{i}": "barkmeow" for i in [0, 10, 21, 38, 39, 40]})
    groups.update({f"cat_{i}": "barkmeow_cat" for i in range(50)})
    stats = collections.defaultdict(collections.Counter)
    rows = {}
    for line in text.splitlines():
        if line.startswith("INSTRUMENTATION_STATUS: sample="):
            name, *values = line.split("=", 1)[1].strip().split(",")
            key = Path(name).stem
            if key in rows or len(values) != 9:
                raise ValueError(name)
            stats[groups[key]][values[-1]] += 1
            rows[key] = [key, groups[key], *values]
    if rows.keys() != groups.keys():
        raise ValueError(rows.keys() ^ groups.keys())
    with (HERE / "android.csv").open("w", newline="", encoding="utf-8") as file:
        writer = csv.writer(file, lineterminator="\n")
        writer.writerow("id,group,usable,dog,bark,yip,howl,bow_wow,growling,whimper,result".split(","))
        writer.writerows(rows[k] for k in sorted(rows))
    for k, counts in stats.items():
        print(k, dict(counts))


if __name__ == "__main__":
    main()
