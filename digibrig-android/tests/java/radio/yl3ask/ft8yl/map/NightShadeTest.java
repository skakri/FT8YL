package radio.yl3ask.ft8yl.map;

public class NightShadeTest {
    private static final int SIZE = 101; // odd, so the middle cell is the QTH

    private static int alphaAtKm(int[] argb, double eastKm, double northKm) {
        double cell = 2 * AzimuthalProjection.RIM_KM / SIZE;
        int col = (int) ((eastKm + AzimuthalProjection.RIM_KM) / cell);
        int row = (int) ((AzimuthalProjection.RIM_KM - northKm) / cell);
        return argb[row * SIZE + col] >>> 24;
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        AzimuthalProjection riga = new AzimuthalProjection(56.95, 24.11);
        int[] argb = new int[SIZE * SIZE];

        // Noon at the QTH: clear here, night near the antipode (the rim).
        NightShade.compute(riga, new double[]{56.95, 24.11}, SIZE, argb);
        check(alphaAtKm(argb, 0, 0) == 0, "noon not clear");
        check(alphaAtKm(argb, 0, AzimuthalProjection.RIM_KM - 400) == NightShade.NIGHT_ALPHA, "antipode not dark");
        check(argb[0] == 0, "corner beyond the rim shaded");

        // Midnight at the QTH (sun over the antipode): fully dark here.
        NightShade.compute(riga, new double[]{-56.95, 24.11 - 180}, SIZE, argb);
        check(alphaAtKm(argb, 0, 0) == NightShade.NIGHT_ALPHA, "midnight not dark");

        // Sunrise at an equatorial QTH, sun 90 degrees east: the terminator runs through the QTH and
        // its antipode. West is night, east is day, and the QTH itself is on the line.
        AzimuthalProjection equator = new AzimuthalProjection(0, 0);
        NightShade.compute(equator, new double[]{0, 90}, SIZE, argb);
        check(alphaAtKm(argb, -3000, 0) == NightShade.NIGHT_ALPHA, "west of the sunrise line not dark");
        check(alphaAtKm(argb, 3000, 0) == 0, "east of the sunrise line not clear");
        int onLine = alphaAtKm(argb, 0, 0);
        check(onLine < NightShade.NIGHT_ALPHA / 2, "the QTH on the line is not in twilight: " + onLine);
        // Along the line, north and south of the QTH, it is twilight too, not night or day throughout.
        check(alphaAtKm(argb, 0, 8000) < NightShade.NIGHT_ALPHA, "line north of the QTH is full night");
        System.out.println("Night shade passed");
    }
}
