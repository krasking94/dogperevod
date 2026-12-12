import io
import unittest
from zipfile import ZipFile

import numpy as np

from analyze import RATE, WINDOW, best_offset, centroid, envelope, reviewed_events


class Measurements(unittest.TestCase):
    def test_tone_and_level(self):
        y = np.sin(2 * np.pi * 1000 * np.arange(RATE) / RATE)
        self.assertAlmostEqual(centroid(y), 1000, delta=1)
        np.testing.assert_allclose(envelope(y), -3.0103, atol=0.001)

    def test_offset_with_other_levels(self):
        session = np.random.default_rng(14).normal(size=3000)
        score, half, start = best_offset(session[321:821] + 10, session)
        self.assertAlmostEqual(score, 1)
        self.assertAlmostEqual(half, 1)
        self.assertAlmostEqual(start, 321 * WINDOW / RATE)

    def test_exclude_speech_and_strip_bom_and_spaces(self):
        with ZipFile(io.BytesIO(), "w") as archive:
            archive.writestr("a/SecondLayer/P-01.Table",
                             "\ufefftmin\ttier\ttext\ttmax\n0\tnoise\tHuman\t1\n1\tcalls\tGrowl\u00a0\t2")
            self.assertEqual(reviewed_events(archive), {"P-01": [(1., 2., "Growl")]})


if __name__ == "__main__":
    unittest.main()
