package tw.vic.elitemic;

import java.util.Arrays;
import java.util.Locale;

/** Numbers that tell a thin, broken or gated voice from a clean one. Plain arithmetic on 16-bit mono samples. */
final class SoundCheck {
    static final int RATE = 16000;
    private static final int FRAME = RATE / 50; // 20 ms
    private static final int SIZE = 512;
    final double speechDb, noiseDb, highKhz, highShare;
    final int zeroRuns, zeroMs, drops, clipped, speechMs;

    SoundCheck(short[] pcm, int length) {
        int frames = length / FRAME;
        double[] level = new double[frames];
        int clips = 0;
        for (int f = 0; f < frames; f++) {
            double sum = 0;
            for (int i = f * FRAME; i < (f + 1) * FRAME; i++) {
                sum += (double) pcm[i] * pcm[i];
                if (Math.abs((int) pcm[i]) >= 32700) clips++;
            }
            level[f] = sum == 0 ? -100 : 10 * Math.log10(sum / FRAME / (32768.0 * 32768.0));
        }
        double[] sorted = level.clone();
        Arrays.sort(sorted);
        double loud = frames == 0 ? -100 : sorted[(int) (frames * .9)];
        double quiet = frames == 0 ? -100 : sorted[(int) (frames * .1)];
        double gate = Math.max(loud - 25, quiet + (loud - quiet) * .4);
        int first = 0, last = frames - 1;
        while (first < frames && level[first] < gate) first++;
        while (last > first && level[last] < gate) last--;
        boolean voice = frames > 0 && loud > -60 && first < last;
        // Exact silence inside the sentence: lost packets, or a headset that shut its microphone.
        int runs = 0, zeros = 0, run = 0;
        if (voice) for (int i = first * FRAME; i <= (last + 1) * FRAME; i++) {
            if (i < (last + 1) * FRAME && pcm[i] == 0) { run++; continue; }
            if (run >= RATE / 200) { runs++; zeros += run; } // 5 ms
            run = 0;
        }
        // The voice vanishes within 20 ms and comes back within 300 ms. Speech does this too, so compare between microphones.
        int sudden = 0;
        if (voice) for (int f = first + 1; f <= last; f++) {
            if (level[f - 1] < loud - 12 || level[f] > level[f - 1] - 25) continue;
            for (int back = f + 1; back <= Math.min(last, f + 15); back++) if (level[back] > loud - 12) { sudden++; f = back; break; }
        }
        // Average spectrum of the spoken frames.
        double[] power = new double[SIZE / 2];
        if (voice) for (int f = first; f <= last; f++) {
            if (level[f] < loud - 15 || f * FRAME + SIZE > length) continue;
            double[] re = new double[SIZE], im = new double[SIZE];
            for (int i = 0; i < SIZE; i++) re[i] = pcm[f * FRAME + i] * (.5 - .5 * Math.cos(2 * Math.PI * i / (SIZE - 1)));
            fft(re, im);
            for (int i = 0; i < power.length; i++) power[i] += re[i] * re[i] + im[i] * im[i];
        }
        int band = SIZE * 250 / RATE; // 250 Hz
        double top = 0, reach = 0, low = 0, high = 0;
        for (int b = 1; b < power.length / band; b++) top = Math.max(top, sum(power, b * band, band));
        for (int b = 1; b < power.length / band; b++) {
            double here = sum(power, b * band, band);
            if (top > 0 && here > top * 1e-5) reach = (b + 1) * .25; // within 50 dB of the strongest band
            if (b >= 17 && b < 28) high += here; else if (b < 14) low += here; // 4.25-7 kHz against 0.25-3.5 kHz
        }
        speechDb = loud; noiseDb = quiet; clipped = clips;
        zeroRuns = runs; zeroMs = zeros * 1000 / RATE; drops = sudden;
        highKhz = reach; highShare = low == 0 || high == 0 ? -99 : 10 * Math.log10(high / low);
        speechMs = voice ? (last - first + 1) * 20 : 0;
    }
    private static double sum(double[] from, int start, int count) {
        double total = 0;
        for (int i = start; i < start + count; i++) total += from[i];
        return total;
    }
    private static void fft(double[] re, double[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) { double t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t; }
        }
        for (int span = 2; span <= n; span <<= 1) for (int i = 0; i < n; i += span) for (int k = 0; k < span / 2; k++) {
            double angle = -2 * Math.PI * k / span, c = Math.cos(angle), s = Math.sin(angle);
            int a = i + k, b = a + span / 2;
            double x = re[b] * c - im[b] * s, y = re[b] * s + im[b] * c;
            re[b] = re[a] - x; im[b] = im[a] - y; re[a] += x; im[a] += y;
        }
    }
    boolean heard() { return speechMs > 1500; }
    @Override public String toString() {
        if (!heard()) return String.format(Locale.ROOT, "沒收到講話（最大 %.0f dB，底噪 %.0f dB，完全靜音 %d 毫秒）", speechDb, noiseDb, zeroMs);
        return String.format(Locale.ROOT, "講話 %.0f dB，底噪 %.0f dB；高音到 %.1f kHz（%.0f dB）；斷音 %d 次共 %d 毫秒；突然變小 %d 次；爆音 %d；講了 %.1f 秒",
            speechDb, noiseDb, highKhz, highShare, zeroRuns, zeroMs, drops, clipped, speechMs / 1000.0);
    }

    /** A plain WAV file around the samples. */
    static byte[] wav(short[] pcm, int length) {
        java.nio.ByteBuffer out = java.nio.ByteBuffer.allocate(44 + length * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        out.put("RIFF".getBytes()).putInt(36 + length * 2).put("WAVEfmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 1)
            .putInt(RATE).putInt(RATE * 2).putShort((short) 2).putShort((short) 16).put("data".getBytes()).putInt(length * 2);
        for (int i = 0; i < length; i++) out.putShort(pcm[i]);
        return out.array();
    }
}
