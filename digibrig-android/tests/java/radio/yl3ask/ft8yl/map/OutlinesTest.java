package radio.yl3ask.ft8yl.map;

import java.io.FileInputStream;
import java.util.List;

public class OutlinesTest {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) throws Exception {
        Outlines outlines;
        try (FileInputStream in = new FileInputStream(args[0])) {
            outlines = Outlines.read(in);
        }
        List<short[]> land = outlines.layers.get(Outlines.LAND);
        List<short[]> borders = outlines.layers.get(Outlines.BORDERS);
        check(land.size() > 1000 && borders.size() > 300, "layer sizes " + land.size() + " " + borders.size());

        // Riga is on land, in the ring of Eurasia; the middle of the Pacific is not on any land.
        int ringsWithRiga = 0, ringsWithPacific = 0;
        for (short[] ring : land) {
            if (Outlines.encloses(ring, 56.95, 24.11)) ringsWithRiga++;
            if (Outlines.encloses(ring, 0, -150)) ringsWithPacific++;
        }
        check(ringsWithRiga == 1, "Riga in " + ringsWithRiga + " land rings");
        check(ringsWithPacific == 0, "Pacific in " + ringsWithPacific + " land rings");

        // Projected outlines stay inside the rim, and long edges are split along their great circle.
        AzimuthalProjection map = new AzimuthalProjection(56.95, 24.11);
        for (short[] ring : land) {
            for (float[] run : Outlines.project(ring, true, map)) {
                for (int i = 0; i < run.length; i += 2)
                    check(Math.hypot(run[i], run[i + 1]) <= AzimuthalProjection.RIM_KM + 1, "point beyond the rim");
            }
        }
        short[] longEdge = {0, 0, 0, 9000}; // along the equator from 0 to 90 degrees east
        List<float[]> runs = Outlines.project(longEdge, false, map);
        check(runs.size() == 1 && runs.get(0).length / 2 == 91, "long edge points: " + runs.get(0).length / 2);

        // A line crossing near the antipode wraps around the rim and is cut there.
        AzimuthalProjection equator = new AzimuthalProjection(0, 0);
        short[] acrossAntipode = {100, 17900, -100, -17900}; // passes beside 0, 180
        check(Outlines.project(acrossAntipode, false, equator).size() >= 2, "wrap not cut");
        System.out.println("Outlines passed");
    }
}
