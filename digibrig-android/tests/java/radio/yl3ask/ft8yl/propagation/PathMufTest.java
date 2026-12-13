package radio.yl3ask.ft8yl.propagation;

import java.io.FileInputStream;
import radio.yl3ask.ft8yl.map.Geodesy;

public class PathMufTest {
    private static void near(double actual, double expected, double tolerance, String what) {
        if (!Double.isFinite(actual) || Math.abs(actual - expected) > tolerance) throw new AssertionError(what + ": " + actual + " vs " + expected);
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) throws Exception {
        Ccir ccir;
        Modip modip;
        try (FileInputStream in = new FileInputStream(args[0])) { ccir = Ccir.read(in); }
        try (FileInputStream in = new FileInputStream(args[1])) { modip = Modip.read(in); }

        // Hop geometry: the height derived from M(3000)F2 gives sec(i) = M(3000)F2 at 3000 km.
        for (double m = 2.4; m <= 4.0; m += 0.2) near(PathMuf.secant(3000, PathMuf.heightFor(m)), m, 1e-6, "M3000 " + m);
        double h = PathMuf.heightFor(3.0);
        check(h > 250 && h < 450, "reflection height for M3000 3.0: " + h);
        check(PathMuf.secant(500, h) < PathMuf.secant(3000, h), "a short hop has a lower MUF");

        // Modip against PyIRI's IGRF values.
        near(modip.at(56.95, 24.11), 59.52, 0.5, "Riga modip");
        near(modip.at(-12.05, -77.04), -2.09, 0.5, "Lima modip");
        near(modip.at(-33.87, 151.21), -51.04, 0.5, "Sydney modip");
        near(modip.at(-25.0, -30.0), -43.74, 0.5, "South Atlantic modip");

        // Solar index: F10.7 to R12 and IG12 as IRI-2020 and PyIRI convert them.
        SolarIndex sun = new SolarIndex(128.1);
        near(sun.r12, 80.3, 0.2, "R12");
        near(sun.ig12, -11.5634 + 1.5332 * sun.r12 - 0.0031 * sun.r12 * sun.r12, 1e-9, "IG12");
        String json = "[{\"time-tag\": \"2026-11\", \"predicted_ssn\": 70.1, \"predicted_f10.7\": 125.0},"
                + " {\"time-tag\": \"2026-12\", \"predicted_ssn\": 68.0, \"predicted_f10.7\": 123.4}]";
        near(SolarIndex.predictedF107(json, 2026, 12), 123.4, 1e-9, "predicted F10.7 for the month");
        near(SolarIndex.predictedF107(json, 2027, 3), 123.4, 1e-9, "nearest month");

        // D-RAP table.
        String drapText = "# Product Valid At : 2026-12-12 15:44 UTC\n"
                + "#\n      -178 -174 -170\n  89 |  0.0  0.1  0.2\n  87 |  1.0  1.1  1.2\n";
        Drap drap = Drap.parse(drapText);
        check(drap != null && "2026-12-12 15:44 UTC".equals(drap.validAt), "D-RAP header");
        near(drap.mhzAt(87.2, -173.0), 1.1, 1e-9, "D-RAP lookup");
        check(Drap.parse("not a table") == null, "D-RAP garbage accepted");

        // A December day at Riga, solar activity as now.
        double[] riga = {56.95, 24.11}, rome = {41.9, 12.5}, out = new double[2];
        long noon = 1797076800000L;              // 2026-12-12 12:00 UTC
        long night = noon - 9 * 3600_000L;       // 03:00 UTC
        PathMuf.Conditions day = new PathMuf.Conditions(new Ionosphere(ccir, modip, sun, 12, 12), null, sun.r12, noon);
        PathMuf.Conditions dark = new PathMuf.Conditions(new Ionosphere(ccir, modip, sun, 12, 3), null, sun.r12, night);

        PathMuf.evaluate(day, riga[0], riga[1], rome[0], rome[1], 14.074, out);
        double dayMuf = out[0];
        check(PathMuf.state(14.074, out[0], out[1]) == PathMuf.State.OPEN, "20 m Riga-Rome at noon: muf " + out[0] + " loss " + out[1]);
        PathMuf.evaluate(dark, riga[0], riga[1], rome[0], rome[1], 14.074, out);
        check(out[0] < dayMuf, "night MUF " + out[0] + " not below noon " + dayMuf);
        check(PathMuf.state(28.074, out[0], out[1]) == PathMuf.State.CLOSED, "10 m open on a winter night");

        PathMuf.evaluate(day, riga[0], riga[1], rome[0], rome[1], 3.573, out);
        check(PathMuf.state(3.573, out[0], out[1]) == PathMuf.State.CLOSED, "80 m at noon not absorbed: " + out[1] + " dB");
        PathMuf.evaluate(dark, riga[0], riga[1], rome[0], rome[1], 3.573, out);
        check(out[1] == 0 && PathMuf.state(3.573, out[0], out[1]) == PathMuf.State.OPEN,
                "80 m at night: muf " + out[0] + " loss " + out[1]);

        // Global HAF already includes both D-layer crossings in a vertical round trip.
        StringBuilder flare = new StringBuilder("#\n");
        StringBuilder lons = new StringBuilder("     ");
        for (int lon = -178; lon <= 178; lon += 4) lons.append(' ').append(lon);
        flare.append(lons).append('\n');
        for (int lat = 89; lat >= -89; lat -= 2) {
            flare.append(lat).append(" |");
            for (int lon = -178; lon <= 178; lon += 4) flare.append(" 30.0");
            flare.append('\n');
        }
        String table = "# Product Valid At : 2026-12-12 12:00 UTC\n" + flare;
        check(Drap.current(table, noon) != null, "current D-RAP");
        check(Drap.current(table, noon - 60000) == null, "future D-RAP");
        check(Drap.current(table, noon + 3600000) == null, "expired D-RAP");
        check(Drap.current(drapText, noon + 224 * 60000L) == null, "truncated grid");
        check(Drap.current(flare.toString(), noon) == null, "missing timestamp");
        check(Drap.current("# X-RAY Warning : NO NEW DATA\n" + table, noon).sensorWarning, "sensor gap");
        check(!Drap.current("# Proton Warning :  \n" + table, noon).sensorWarning, "empty warning");
        PathMuf.Conditions flaring = new PathMuf.Conditions(day.ionosphere, Drap.current(table, noon), sun.r12, noon);
        double distance = Geodesy.distanceKm(riga[0], riga[1], rome[0], rome[1]);
        for (double frequency : new double[]{7.074, 14.074, 30, 60}) {
            PathMuf.evaluate(day, riga[0], riga[1], rome[0], rome[1], frequency, out);
            double quiet = out[1];
            PathMuf.evaluate(flaring, riga[0], riga[1], rome[0], rome[1], frequency, out);
            double ratio = 30 / frequency;
            near(out[1] - quiet, PathMuf.secant(distance, 100) * ratio * Math.sqrt(ratio), 1e-8, "D-RAP scale");
        }
        PathMuf.evaluate(flaring, riga[0], riga[1], rome[0], rome[1], 7.074, out);
        check(out[1] > PathMuf.LOSS_MARGINAL_DB, "flare did not close 40 m");
        System.out.println("Path MUF passed");
    }
}
