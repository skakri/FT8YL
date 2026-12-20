package radio.yl3ask.ft8yl.ui;

import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.LinearGradient;
import android.graphics.Shader;

import java.util.Arrays;

/** Shared display levels for the AF and wide spectra. */
final class SpectrumColors {
    private static final int[] PALETTE = new int[256];
    static {
        for (int i = 0; i < PALETTE.length; i++) {
            PALETTE[i] = Color.rgb(Math.max(0, i - 191) * 255 / 64,
                    Math.min(255, Math.max(0, i - 127) * 4), Math.min(255, i * 2));
        }
    }

    static int color(int level) {
        return PALETTE[Math.max(0, Math.min(255, level))];
    }

    static LinearGradient fill(int height) {
        return new LinearGradient(0, 0, 0, height, Color.CYAN, Color.BLUE, Shader.TileMode.CLAMP);
    }

    static Paint peakPaint() {
        Paint paint = new Paint();
        paint.setColor(Color.CYAN);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1);
        return paint;
    }

    static float peakFall(long elapsedMs) {
        return 5f * elapsedMs / 160f;
    }

    // IQ02 and IQ03 encode half-dB steps. Mirror the AF display in ft8tw.c:
    // ignore edge bins, smooth the median and map a 48 dB range starting
    // 6 dB below the noise floor. Backfill never changes the live estimate.
    static final class IqLevels {
        private final int[] histogram = new int[256];
        private float noise = -1;

        float floor(byte[] row, int start, int width, boolean live, boolean reset) {
            Arrays.fill(histogram, 0);
            int peak = 0;
            int edge = width / 15;
            for (int x = 0; x < width; x++) {
                int value = row[start + x] & 255;
                peak = Math.max(peak, value);
                if (x >= edge && x < width - edge) histogram[value]++;
            }
            int rank = (width - 2 * edge) / 2;
            int median = 0;
            while (median < 255 && rank >= histogram[median]) rank -= histogram[median++];
            float estimate = median;
            if (live) {
                if (!reset && noise >= 0 && Math.abs(noise - median) < 20)
                    estimate = noise + .2f * (median - noise);
                noise = estimate;
            }
            return Math.max(estimate, peak - 130);
        }

        static int level(int value, float floor) {
            if (value == 0) return 0;
            return Math.max(0, Math.min(254, (int)((value - floor + 12) * (254f / 96))));
        }
    }
}
