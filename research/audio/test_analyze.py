import csv
import io
import unittest

import numpy as np
from scipy.io import wavfile

from analyze import HERE, RATE, mark_repeats, measures, mono16k


class CorpusTest(unittest.TestCase):
    def test_stereo_tone_conversion(self):
        x = 0.8 * np.sin(2 * np.pi * 650 * np.arange(44100) / 44100)
        f = io.BytesIO()
        wavfile.write(f, 44100, np.stack((x, x), axis=1).astype(np.float32))
        rate, duration, samples = mono16k(f.getvalue())
        self.assertEqual((rate, duration, len(samples)), (44100, 1, RATE))
        self.assertEqual(measures(samples)["peak_hz"], 650)

    def test_bursts_and_silence(self):
        x = np.sin(2 * np.pi * 1000 * np.arange(RATE) / RATE)
        x[RATE // 5: RATE // 2] = 0
        stats = measures(x)
        self.assertEqual(stats["bursts"], 2)
        self.assertEqual(stats["active_pct"], 70)
        self.assertAlmostEqual(stats["centroid_hz"], 1000, delta=1)
        with self.assertRaises(ValueError):
            measures(np.zeros(320))

    def test_match_ignores_gain_and_polarity(self):
        samples = [np.array(x, dtype=float) for x in ([1, 2], [-2, -4], [2, -1], [1, 2, 0])]
        rows = [dict(file=f"{i}.wav") for i in range(len(samples))]
        mark_repeats(rows, samples)
        self.assertEqual([row["repeats"] for row in rows], ["", "0.wav", "", ""])

    def test_published_catalog(self):
        with (HERE / "clips.csv").open(encoding="utf-8") as f:
            rows = list(csv.DictReader(f))
        self.assertEqual(len(rows), 86)
        self.assertEqual(len({r["sha256"] for r in rows}), 86)
        esc = {r["file"] for r in rows if r["dataset"] == "ESC-10"}
        self.assertEqual(len(esc), 40)
        self.assertEqual({r["repeats"] for r in rows if r["repeats"]}, esc)
        keep = [r for r in rows if not r["repeats"]]
        self.assertEqual(len(keep), 46)
        self.assertAlmostEqual(sum(float(r["seconds"]) for r in keep), 292.811)
        self.assertTrue(all(r["author"] and r["source"] and r["license"] for r in rows))


if __name__ == "__main__":
    unittest.main()
