package com.bg7yoz.ft8cn;

import java.util.Random;

/** Host JNI regression tests for the waterfall only. */
final class Ft8DecodedMessage {
    static native void getFFTDataInt(float[] data, int[] fft, boolean denoise);

    public static void main(String[] args) {
        System.load(args[0]);
        for (int n : new int[]{3840, 1200, 3840}) {
            float[] audio = new float[n];
            int[] bins = new int[n / 2];
            Random random = new Random(42);
            for (int i = 0; i < n; i++)
                audio[i] = (float) (.001 * Math.sin(Math.PI * i / 6) + .0005 * random.nextGaussian());
            getFFTDataInt(audio, bins, false);
            int tone = n / 12;
            int baseline = bins[tone];
            assert baseline > 100;
            for (int i = 0; i < n; i++) audio[i] += .1 * Math.sin(2 * Math.PI * i / 3);
            getFFTDataInt(audio, bins, false);
            assert Math.abs(bins[tone] - baseline) < 10 : bins[tone];
            for (int frame = 0; frame < 750; frame++) {
                getFFTDataInt(audio, bins, true);
                assert bins[tone] > 100 : frame;
                assert bins[tone] > bins[tone - 1] && bins[tone] > bins[tone + 1];
            }
            System.out.println(n + " samples, 1 kHz level " + baseline + " -> " + bins[tone]);
        }
    }
}
