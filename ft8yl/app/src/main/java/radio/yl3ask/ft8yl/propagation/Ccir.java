package radio.yl3ask.ft8yl.propagation;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * CCIR numerical maps of the F2 layer's critical frequency (foF2) and the M(3000)F2 factor
 * (Jones and Gallet; ITU-R P.1239; as in IRI), the monthly median ionosphere for a time of day,
 * place and level of solar activity. Coefficients: assets/ccir.bin, built by
 * tools/map/build_ccir.py from the ccirMM.asc files shipped with PyIRI and IRI.
 */
public final class Ccir {
    private static final int FOF2_ROWS = 76, FOF2_TERMS = 13, M3000_ROWS = 49, M3000_TERMS = 9;
    private static final int FOF2_SIZE = FOF2_ROWS * FOF2_TERMS, M3000_SIZE = M3000_ROWS * M3000_TERMS;
    /** Highest power of sin(modip) for each longitude harmonic. */
    private static final int[] FOF2_Q = {11, 11, 8, 4, 1, 0, 0, 0, 0};
    private static final int[] M3000_Q = {6, 7, 5, 2, 1, 0, 0};

    /** Per month: foF2 at solar activity 0 and 100, M(3000)F2 at 0 and 100. */
    private final float[][][] fof2 = new float[12][2][FOF2_SIZE];
    private final float[][][] m3000 = new float[12][2][M3000_SIZE];

    private Ccir() { }

    public static Ccir read(InputStream input) throws IOException {
        DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(input));
        byte[] magic = new byte[4];
        in.readFully(magic);
        if (!new String(magic, java.nio.charset.StandardCharsets.US_ASCII).equals("CCIR") || in.readUnsignedByte() != 1)
            throw new IOException("not a CCIR coefficient file");
        Ccir ccir = new Ccir();
        for (int month = 0; month < 12; month++) {
            for (int level = 0; level < 2; level++)
                for (int i = 0; i < FOF2_SIZE; i++) ccir.fof2[month][level][i] = in.readFloat();
            for (int level = 0; level < 2; level++)
                for (int i = 0; i < M3000_SIZE; i++) ccir.m3000[month][level][i] = in.readFloat();
        }
        return ccir;
    }

    /**
     * foF2 in MHz. {@code month} 1-12, {@code utHours} 0-24, degrees, {@code modip} the modified dip
     * latitude, {@code ig12} the ionospheric index (12-month smoothed).
     */
    public double foF2(int month, double utHours, double lat, double lon, double modip, double ig12) {
        double[] levels = foF2Levels(month, utHours, lat, lon, modip);
        return levels[0] + (levels[1] - levels[0]) * ig12 / 100;
    }

    /** M(3000)F2; {@code r12} the 12-month smoothed sunspot number. */
    public double m3000(int month, double utHours, double lat, double lon, double modip, double r12) {
        double[] levels = m3000Levels(month, utHours, lat, lon, modip);
        // P.1239-3 section 3.1 holds M(3000)F2 at its value for an R12 of 160.
        return levels[0] + (levels[1] - levels[0]) * Math.min(160, r12) / 100;
    }

    /** foF2 at solar activity 0 and 100. */
    public double[] foF2Levels(int month, double utHours, double lat, double lon, double modip) {
        float[][] c = fof2[month - 1];
        return new double[]{gamma(c[0], 6, FOF2_Q, FOF2_ROWS, FOF2_TERMS, utHours, lat, lon, modip),
                gamma(c[1], 6, FOF2_Q, FOF2_ROWS, FOF2_TERMS, utHours, lat, lon, modip)};
    }

    /** M(3000)F2 at solar activity 0 and 100. */
    public double[] m3000Levels(int month, double utHours, double lat, double lon, double modip) {
        float[][] c = m3000[month - 1];
        return new double[]{gamma(c[0], 4, M3000_Q, M3000_ROWS, M3000_TERMS, utHours, lat, lon, modip),
                gamma(c[1], 4, M3000_Q, M3000_ROWS, M3000_TERMS, utHours, lat, lon, modip)};
    }

    /**
     * IRI's GAMMA1: a Fourier series in universal time ({@code harmonics} deep) for each of
     * {@code rows} geographic functions of modip, latitude and longitude.
     */
    private static double gamma(float[] sfe, int harmonics, int[] q, int rows, int terms,
                                double utHours, double lat, double lon, double modip) {
        double hour = Math.toRadians(15 * utHours - 180);
        double[] s = new double[harmonics], c = new double[harmonics];
        s[0] = Math.sin(hour);
        c[0] = Math.cos(hour);
        for (int i = 1; i < harmonics; i++) {
            c[i] = c[0] * c[i - 1] - s[0] * s[i - 1];
            s[i] = c[0] * s[i - 1] + s[0] * c[i - 1];
        }
        double[] coef = new double[rows];
        for (int i = 0; i < rows; i++) {
            int mi = i * terms;
            double v = sfe[mi];
            for (int j = 0; j < harmonics; j++) v += sfe[mi + 2 * j + 1] * s[j] + sfe[mi + 2 * j + 2] * c[j];
            coef[i] = v;
        }
        double sum = coef[0];
        double ss = Math.sin(Math.toRadians(modip)), s3 = ss;
        double[] sinPowers = new double[q[0] + 2];
        sinPowers[0] = 1;
        for (int j = 1; j <= q[0]; j++) {
            sum += coef[j] * ss;
            sinPowers[j] = ss;
            ss *= s3;
        }
        sinPowers[q[0] + 1] = ss;
        int np = q[0];
        ss = Math.cos(Math.toRadians(lat));
        s3 = ss;
        for (int j = 1; j < q.length; j++) {
            double angle = Math.toRadians(lon * j);
            double cosLon = Math.cos(angle), sinLon = Math.sin(angle);
            for (int l = 0; l <= q[j]; l++) {
                sum += coef[++np] * sinPowers[l] * ss * cosLon;
                sum += coef[++np] * sinPowers[l] * ss * sinLon;
            }
            ss *= s3;
        }
        return sum;
    }
}
