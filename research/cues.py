"""Build dog-only cues after research/audio/analyze.py --download. See audio/cues.md."""
import csv
import hashlib
import io
from pathlib import Path
import numpy as np
from scipy.io import wavfile
from scipy.signal import resample_poly

ROOT = Path(__file__).resolve().parents[1]
DEST = ROOT / 'app/src/main/res/raw'
CLIPS = [
    ('voice', '1-100032-A-0.wav', 2.13, 2.73),
    ('come', '4-191687-A-0.wav', .22, 1.27),
    ('place', '5-231762-A-0.wav', 0., .98),
    ('sit', '2-118072-A-0.wav', .31, .91),
    ('down', '2-122104-A-0.wav', .12, 1.82),
    ('stand', '3-155312-A-0.wav', 0., 1.55),
    ('heel', '4-184575-A-0.wav', .30, 1.56),
    ('paw', '1-32318-A-0.wav', .07, .57),
    ('fetch', '4-199261-A-0.wav', 0., 1.73),
]


def cut(wav, start, end):
    rate, samples = wavfile.read(io.BytesIO(wav))
    if rate != 44100 or samples.ndim != 1 or not (0 <= start < end <= len(samples) / rate):
        raise ValueError('Unexpected ESC-10 clip or time range')
    signal = resample_poly(samples.astype(float), 160, 441)[round(start*16000):round(end*16000)]
    signal -= signal.mean()
    fade = np.linspace(0, 1, 320)
    signal[:320] *= fade
    signal[-320:] *= fade[::-1]
    # Headroom for sudden onsets. Limit both overall RMS and absolute peak.
    signal *= min(11000 / abs(signal).max(), 2400 / np.sqrt(np.mean(signal**2)))
    return signal.round().astype('<i2').tobytes()


def main():
    with (ROOT / 'research/audio/clips.csv').open(encoding='utf-8') as f:
        checksums = {r['file']: r['sha256'] for r in csv.DictReader(f)
                     if r['dataset'] == 'ESC-10' and r['rights'] == 'CC0'}
    DEST.mkdir(parents=True, exist_ok=True)
    for label, source, start, end in CLIPS:
        wav = (ROOT / '.cache/audio' / source).read_bytes()
        if hashlib.sha256(wav).hexdigest() != checksums.get(source):
            raise ValueError(f'Check the source, rights and SHA-256 for {source}')
        pcm = cut(wav, start, end)
        path = DEST / f'cue_{label}.pcm'
        if not path.exists() or path.read_bytes() != pcm:
            path.write_bytes(pcm)


if __name__ == '__main__':
    main()
