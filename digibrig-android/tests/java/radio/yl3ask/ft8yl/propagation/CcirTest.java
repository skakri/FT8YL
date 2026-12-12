package radio.yl3ask.ft8yl.propagation;

import java.io.FileInputStream;

public class CcirTest {
    // month, UT hours, lat, lon, modip; foF2 at activity 0 and 100, M(3000)F2 at 0 and 100,
    // computed by PyIRI 0.1.7 from the same coefficients with the same modip.
    private static final double[][] PYIRI = {
            {12, 15.5, 56.95, 24.11, 63.0, 1.441310, 5.288476, 3.263350, 3.120464},
            {6, 12.0, 40.0, -100.0, 52.0, 3.257462, 4.734155, 3.217837, 2.878880},
            {3, 6.0, -33.9, 151.2, -48.0, 6.264779, 9.703633, 3.287673, 2.944548},
            {9, 18.0, 10.0, 77.0, 9.5, 4.849122, 9.823972, 3.170142, 2.856321},
            {1, 0.0, -60.0, -60.0, -45.0, 5.445623, 8.316425, 3.180103, 2.733542},
            {7, 21.25, 0.0, -50.0, -12.0, 7.032793, 10.602111, 3.488860, 2.952572},
            {11, 9.0, 70.0, 20.0, 70.0, 3.279436, 5.928655, 3.477825, 3.152274}
    };

    public static void main(String[] args) throws Exception {
        Ccir ccir;
        try (FileInputStream in = new FileInputStream(args[0])) {
            ccir = Ccir.read(in);
        }
        for (double[] c : PYIRI) {
            int month = (int) c[0];
            double[] f = ccir.foF2Levels(month, c[1], c[2], c[3], c[4]);
            double[] m = ccir.m3000Levels(month, c[1], c[2], c[3], c[4]);
            double[] want = {c[5], c[6], c[7], c[8]}, got = {f[0], f[1], m[0], m[1]};
            for (int i = 0; i < 4; i++) {
                if (Math.abs(got[i] - want[i]) > 1e-4)
                    throw new AssertionError("month " + month + " UT " + c[1] + " at " + c[2] + "," + c[3]
                            + " value " + i + ": " + got[i] + " vs PyIRI " + want[i]);
            }
        }
        // Blending by activity: halfway is the mean of the two levels.
        double[] f = ccir.foF2Levels(12, 12, 56.95, 24.11, 63);
        double mid = ccir.foF2(12, 12, 56.95, 24.11, 63, 50);
        if (Math.abs(mid - (f[0] + f[1]) / 2) > 1e-9) throw new AssertionError("activity blend");
        System.out.println("CCIR maps match PyIRI");
    }
}
