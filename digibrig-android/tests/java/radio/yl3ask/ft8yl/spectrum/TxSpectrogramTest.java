package radio.yl3ask.ft8yl.spectrum;

public final class TxSpectrogramTest {
    public static void main(String[] args) throws Exception {
        for (boolean ft4 : new boolean[]{false, true}) {
            int rate = 48000;
            double spacing = ft4 ? 20.833 : 6.25, symbol = ft4 ? 0.048 : 0.16;
            int tones = ft4 ? 4 : 8, length = (int) Math.round(symbol * rate);
            int[] symbols = {0, 3, 7 % tones, 1, 5 % tones, 2};
            float[] samples = new float[symbols.length * length];
            double phase = 0;
            for (int s = 0; s < symbols.length; s++) {
                double hz = 1500 + symbols[s] * spacing;
                for (int n = 0; n < length; n++) {
                    samples[s * length + n] = (float) Math.sin(phase);
                    phase += 2 * Math.PI * hz / rate;
                }
            }
            TxSpectrogram tx = TxSpectrogram.compute(samples, rate, 1500, ft4, -1000, true, 0);
            check(tx.rows.length == symbols.length, "one row per symbol");
            check(tx.symbolMs == (ft4 ? 48 : 160) && tx.dialOffsetHz == -1000 && tx.split, "timing, offset and route kept");
            for (int s = 0; s < symbols.length; s++) {
                float[] row = tx.rows[s];
                int best = 0;
                for (int bin = 1; bin < row.length; bin++) if (row[bin] > row[best]) best = bin;
                double hz = tx.lowHz + best * tx.stepHz, expected = 1500 + symbols[s] * spacing;
                check(Math.abs(hz - expected) <= tx.stepHz, (ft4 ? "FT4" : "FT8") + " symbol " + s + " at " + hz + " Hz, sent " + expected);
                check(row[best] > 0.9f, "the strongest bin is bright");
            }
        }
        // Hold the worker so clear() deterministically wins the race with a queued DFT.
        java.lang.reflect.Field field = TxSpectrogram.class.getDeclaredField("worker");
        field.setAccessible(true);
        java.util.concurrent.ExecutorService worker = (java.util.concurrent.ExecutorService) field.get(null);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        worker.submit(() -> { release.await(); return null; });
        try {
            TxSpectrogram.publish(new float[7680], 48000, 1500, false, 0, false, 1);
            TxSpectrogram.clear();
        } finally {
            release.countDown();
        }
        worker.submit(() -> {}).get(5, java.util.concurrent.TimeUnit.SECONDS);
        check(TxSpectrogram.current() == null, "cleared TX must stay cleared after the DFT finishes");
        System.out.println("TX spectrogram passed");
    }

    private static void check(boolean condition, String what) {
        if (!condition) throw new AssertionError(what);
    }
}
