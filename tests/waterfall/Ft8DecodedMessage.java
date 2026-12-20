package com.bg7yoz.ft8cn;

import java.util.Random;

/** Host JNI regression tests for the waterfall only. */
final class Ft8DecodedMessage {
    static native float getFFTDataInt(float[] data, int[] fft, float previousNoise, boolean autoFloor);

    public static void main(String[] args) {
        System.load(args[0]);
        // The broadcast transform includes the top of the demodulated audio
        // passband. Keep levels below saturation so the peak is unambiguous.
        for (int hz : new int[]{1000, 4000, 4500, 5000}) {
            float[] audio = new float[960];
            int[] bins = new int[1921];
            Random random = new Random(42);
            for (int i = 0; i < audio.length; i++)
                audio[i] = (float) (.001 * Math.sin(2 * Math.PI * hz * i / 12000)
                        + .0005 * random.nextGaussian());
            getFFTDataInt(audio, bins, -200, true);
            int peak = 0;
            for (int i = 1; i < bins.length; i++) if (bins[i] > bins[peak]) peak = i;
            assert Math.abs(peak - hz * 1920 / 5000) <= 1 : peak;
            assert bins[peak] > 100;
            System.out.println("Broadcast " + hz + " Hz, peak bin " + peak);
        }
        for (int n : new int[]{3840, 1200, 3840}) {
            float[] audio = new float[n];
            int padded = n == 3840 ? 7680 : 4800;
            int[] bins = new int[padded / 4 + 1];
            float noise = -200;
            Random random = new Random(42);
            for (int i = 0; i < n; i++)
                audio[i] = (float) (.001 * Math.sin(Math.PI * i / 6) + .0005 * random.nextGaussian());
            noise = getFFTDataInt(audio, bins, noise, true);
            int tone = padded / 12;
            int baseline = bins[tone];
            assert baseline > 100;
            for (int i = 0; i < n; i++) audio[i] += .1 * Math.sin(2 * Math.PI * i / 3);
            noise = getFFTDataInt(audio, bins, noise, true);
            assert Math.abs(bins[tone] - baseline) < 10 : bins[tone];
            for (int frame = 0; frame < 750; frame++) {
                noise = getFFTDataInt(audio, bins, noise, true);
                assert bins[tone] > 100 : frame;
                assert bins[tone] > bins[tone - 1] && bins[tone] > bins[tone + 1];
            }
            // A small broadband step should settle gradually, and a reset
            // should read the new noise immediately without prior history.
            for (int i = 0; i < n; i++) audio[i] *= 2;
            float held = getFFTDataInt(audio, bins, noise, false);
            assert held == noise;
            int fixedLevel = bins[tone];
            float initial = getFFTDataInt(audio, bins, -200, false);
            assert initial > noise + 4;
            assert fixedLevel > bins[tone] + 15;
            float smoothed = getFFTDataInt(audio, bins, noise, true);
            float reset = getFFTDataInt(audio, bins, -200, true);
            assert noise < smoothed && smoothed < reset;
            assert reset - noise > 4 && reset - noise < 8;
            // A tone between the original bins should peak on the new grid.
            int target = tone + 1;
            random.setSeed(42);
            for (int i = 0; i < n; i++)
                audio[i] = (float) (.001 * Math.sin(2 * Math.PI * target * i / padded)
                        + .0005 * random.nextGaussian());
            getFFTDataInt(audio, bins, -200, true);
            int peak = 0;
            for (int i = 1; i < bins.length; i++) if (bins[i] > bins[peak]) peak = i;
            assert peak == target : peak;
            System.out.println(n + " samples, 1 kHz level " + baseline + ", off-grid peak " + peak);
        }
    }
}
