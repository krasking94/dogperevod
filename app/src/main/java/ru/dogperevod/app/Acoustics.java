package ru.dogperevod.app;

import java.util.Arrays;

/** Signal descriptors for mono PCM16. A burst can be any sound, including human speech. */
public final class Acoustics {
    private static final int BANDS = 20;
    private static final int MIN_FRAMES = 4;
    private static final int GAP_FRAMES = 4;
    public static final int FEATURE_COUNT = 2 * BANDS + 4;

    private Acoustics() {}

    public static final class Result {
        public final boolean usable;
        public final double durationSeconds;
        public final double peakDb;
        public final double activeSeconds;
        public final int bursts;
        public final double centroidHz;
        public final boolean clipped;
        private final double[] descriptors;
        private final double[] spectrum;

        private Result(double duration, int peak, double active, int events,
                       double[] descriptors, double[] spectrum) {
            this.durationSeconds = duration;
            this.peakDb = 20 * Math.log10(Math.max(1, peak) / 32768.0);
            this.clipped = peak >= Short.MAX_VALUE;
            this.activeSeconds = active;
            this.bursts = events;
            this.usable = events > 0;
            this.centroidHz = descriptors[2 * BANDS];
            this.descriptors = descriptors;
            this.spectrum = spectrum;
        }

        /**
         * 0..19 mean relative band power (-60..0 dB mapped to 0..1), 20..39 its
         * population standard deviation, 40..41 mean and deviation of the power
         * centroid in Hz, 42..43 mean active time per burst and mean gap in seconds.
         * Returns zeros for unusable clips. Use a single sample rate across a corpus.
         */
        public double[] features() {
            return descriptors.clone();
        }
    }

    /** Uses 20 ms frames. Silence is reported at the 16-bit quantization floor. */
    public static Result analyze(short[] pcm, int sampleRate) {
        if (sampleRate < 8000 || sampleRate > 96000) {
            throw new IllegalArgumentException("Expected a sample rate between 8000 and 96000 Hz");
        }
        int peak = 0;
        for (short sample : pcm) peak = Math.max(peak, Math.abs((int) sample));
        double duration = (double) pcm.length / sampleRate;
        int size = Math.round(sampleRate / 50f);
        double seconds = (double) size / sampleRate;
        int frames = pcm.length / size;
        if (frames < MIN_FRAMES) return empty(duration, peak);

        double[] rms = new double[frames];
        double[] mean = new double[frames];
        for (int f = 0; f < frames; f++) {
            double sum = 0, squares = 0;
            for (int i = f * size; i < (f + 1) * size; i++) {
                double x = pcm[i];
                sum += x;
                squares += x * x;
            }
            mean[f] = sum / size;
            rms[f] = Math.sqrt(Math.max(0, squares / size - mean[f] * mean[f]));
        }
        double[] ordered = rms.clone();
        Arrays.sort(ordered);
        // Ignore isolated peaks. For continuous sounds the low percentile may be the signal.
        double loud = ordered[frames - MIN_FRAMES];
        double floor = ordered[frames / 10];
        double gate = Math.max(80, loud / 25);
        if (loud >= floor * 2) gate = Math.max(gate, Math.min(floor * 2.2, loud * .65));

        Spectrum spectrum = new Spectrum(size, sampleRate);
        int active = 0, bursts = 0, lastEnd = -1, gaps = 0;
        for (int f = 0; f < frames; ) {
            if (rms[f] < gate) {
                f++;
                continue;
            }
            int start = f;
            while (f < frames && rms[f] >= gate) f++;
            if (f - start < MIN_FRAMES) continue;
            if (lastEnd < 0 || start - lastEnd >= GAP_FRAMES) {
                bursts++;
                if (lastEnd >= 0) gaps += start - lastEnd;
            }
            lastEnd = f;
            for (int i = start; i < f; i++) spectrum.add(pcm, i * size, mean[i]);
            active += f - start;
        }
        // Reject nearly stationary broadband noise. A sustained tonal signal can still pass.
        if (active == 0 || (loud < floor * 1.4 && spectrum.concentration / active < .08)) {
            return empty(duration, peak);
        }
        double[] features = spectrum.finish(active);
        features[2 * BANDS + 2] = active * seconds / bursts;
        features[2 * BANDS + 3] = bursts < 2 ? 0 : gaps * seconds / (bursts - 1);
        return new Result(duration, peak, active * seconds, bursts, features, spectrum.power);
    }

    private static Result empty(double duration, int peak) {
        return new Result(duration, peak, 0, 0, new double[FEATURE_COUNT], new double[BANDS]);
    }

    /** Heuristic distance in [0, 1], or positive infinity if either recording is unusable. */
    public static double distance(Result a, Result b) {
        if (!a.usable || !b.usable) return Double.POSITIVE_INFINITY;
        double spectral = 0;
        for (int i = 0; i < BANDS; i++) {
            double d = Math.sqrt(a.spectrum[i]) - Math.sqrt(b.spectrum[i]);
            spectral += d * d;
        }
        // Hellinger distance of normalized spectra plus relative timing differences.
        double[] x = a.descriptors, y = b.descriptors;
        return .65 * Math.sqrt(spectral / 2)
                + .15 * relative(x[2 * BANDS + 2], y[2 * BANDS + 2])
                + .10 * relative(x[2 * BANDS + 3], y[2 * BANDS + 3])
                + .10 * relative(a.bursts, b.bursts);
    }

    private static double relative(double a, double b) {
        return a == b ? 0 : Math.abs(a - b) / Math.max(a, b);
    }

    /** Reuses the same FFT and band buffers for all frames of one recording. */
    private static final class Spectrum {
        final double[] real, imag, window, bandIndex;
        final double[] frame = new double[BANDS];
        final double[] power = new double[BANDS];
        final double[] stats = new double[FEATURE_COUNT];
        final double binHz;
        double concentration;

        Spectrum(int size, int sampleRate) {
            int n = Integer.highestOneBit(size - 1) * 2;
            real = new double[n];
            imag = new double[n];
            binHz = (double) sampleRate / n;
            window = new double[size];
            for (int i = 0; i < size; i++) {
                window[i] = .5 - .5 * Math.cos(2 * Math.PI * i / (size - 1));
            }
            // Log-spaced triangular filters, center frequencies 80 * 2^(i/3) Hz.
            bandIndex = new double[n / 2 + 1];
            for (int k = 1; k < bandIndex.length; k++) {
                double index = 3 * Math.log(k * binHz / 80) / Math.log(2);
                bandIndex[k] = Math.max(0, Math.min(BANDS - 1, index));
            }
        }

        void add(short[] pcm, int offset, double mean) {
            for (int i = 0; i < window.length; i++) real[i] = (pcm[offset + i] - mean) * window[i];
            Arrays.fill(real, window.length, real.length, 0);
            Arrays.fill(imag, 0);
            Arrays.fill(frame, 0);
            fft(real, imag);
            double total = 0, weighted = 0, strongest = 0;
            for (int k = 1; k < bandIndex.length; k++) {
                double p = real[k] * real[k] + imag[k] * imag[k];
                total += p;
                weighted += p * k;
                strongest = Math.max(strongest, p);
                int band = (int) bandIndex[k];
                double fraction = bandIndex[k] - band;
                frame[band] += p * (1 - fraction);
                if (band + 1 < BANDS) frame[band + 1] += p * fraction;
            }
            if (total == 0) return;
            concentration += strongest / total;
            for (int i = 0; i < BANDS; i++) {
                double ratio = frame[i] / total;
                power[i] += ratio;
                double logPower = 1 + Math.log10(Math.max(1e-6, ratio)) / 6;
                stats[i] += logPower;
                stats[i + BANDS] += logPower * logPower;
            }
            double center = weighted / total * binHz;
            stats[2 * BANDS] += center;
            stats[2 * BANDS + 1] += center * center;
        }

        double[] finish(int count) {
            for (int i = 0; i < BANDS; i++) {
                power[i] /= count;
                finishPair(i, i + BANDS, count);
            }
            finishPair(2 * BANDS, 2 * BANDS + 1, count);
            return stats;
        }

        void finishPair(int mean, int deviation, int count) {
            stats[mean] /= count;
            double variance = stats[deviation] / count - stats[mean] * stats[mean];
            stats[deviation] = Math.sqrt(Math.max(0, variance));
        }
    }

    /** Unscaled in-place FFT. Supply real samples of power-of-two length and zero imaginary input. */
    static void fft(double[] real, double[] imag) {
        int n = real.length;
        // Bit-reversed input order. Imaginary inputs start at zero.
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n / 2;
            while ((j & bit) != 0) {
                j ^= bit;
                bit >>= 1;
            }
            j |= bit;
            if (i < j) {
                double t = real[i];
                real[i] = real[j];
                real[j] = t;
            }
        }
        for (int width = 2; width <= n; width *= 2) {
            double angle = -2 * Math.PI / width;
            double cos = Math.cos(angle), sin = Math.sin(angle);
            double wr = 1, wi = 0;
            for (int k = 0; k < width / 2; k++) {
                for (int i = k; i < n; i += width) {
                    int j = i + width / 2;
                    double r = wr * real[j] - wi * imag[j];
                    double im = wr * imag[j] + wi * real[j];
                    real[j] = real[i] - r;
                    imag[j] = imag[i] - im;
                    real[i] += r;
                    imag[i] += im;
                }
                double next = wr * cos - wi * sin;
                wi = wr * sin + wi * cos;
                wr = next;
            }
        }
    }
}
