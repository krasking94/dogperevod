"""Build three dog-only cues. Run after research/audio/analyze.py --download."""
from pathlib import Path
import numpy as np
from scipy.io import wavfile
from scipy.signal import resample_poly

ROOT = Path(__file__).resolve().parents[1]
DEST = ROOT / 'app/src/main/res/raw'
DEST.mkdir(parents=True, exist_ok=True)
clips = [
    ('voice', '1-100032-A-0.wav', 2.13, 2.73),
    ('come', '4-191687-A-0.wav', .22, 1.27),
    ('place', '5-231762-A-0.wav', 0., .98),
]
for label, source, start, end in clips:
    rate, samples = wavfile.read(ROOT / '.cache/audio' / source)
    assert rate == 44100 and samples.ndim == 1
    signal = resample_poly(samples.astype(float), 160, 441)[round(start*16000):round(end*16000)]
    signal -= signal.mean()
    fade = np.linspace(0, 1, 320)
    signal[:320] *= fade
    signal[-320:] *= fade[::-1]
    # Headroom for sudden onsets. Limit both overall RMS and absolute peak.
    signal *= min(11000 / abs(signal).max(), 2400 / np.sqrt(np.mean(signal**2)))
    signal.round().astype('<i2').tofile(DEST / f'cue_{label}.pcm')
