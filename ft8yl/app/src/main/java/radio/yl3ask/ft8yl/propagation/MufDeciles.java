package radio.yl3ask.ft8yl.propagation;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;

/** ITU-R P.1239 tables 2 and 3, packed in hundredths by tools/map/p1239.c. */
public final class MufDeciles {
    private final byte[] factors = new byte[3 * 3 * 19 * 24 * 2];

    public MufDeciles(InputStream input) throws IOException {
        new DataInputStream(input).readFully(factors);
        for (int i = 0; i < factors.length; i += 2) {
            int lower = factors[i] & 255;
            if (lower == 0 || lower >= 100 || (factors[i + 1] & 255) <= 100)
                throw new IOException("Invalid MUF deciles at " + i);
        }
    }

    /** Interpolate absolute latitude and local mean solar time at the path midpoint. */
    double lookup(int month, double r12, double lat, double hour, boolean upper) {
        int season = month >= 11 || month <= 2 ? 0 : month >= 5 && month <= 8 ? 2 : 1;
        if (lat < 0) season = 2 - season;
        int activity = r12 < 50 ? 0 : r12 <= 100 ? 1 : 2;
        double row = Math.min(18, Math.abs(lat) / 5);
        int l = Math.min(17, (int) row);
        double h = hour - 24 * Math.floor(hour / 24);
        int start = ((season * 3 + activity) * 19 + l) * 48 + (upper ? 1 : 0);
        int left = start + 2 * (int) h;
        int right = start + 2 * (((int) h + 1) % 24);
        double f = h - (int) h;
        double low = (1 - f) * (factors[left] & 255) + f * (factors[right] & 255);
        double high = (1 - f) * (factors[left + 48] & 255) + f * (factors[right + 48] & 255);
        return (low + (high - low) * (row - l)) / 100;
    }
}
