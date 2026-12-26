package radio.yl3ask.ft8yl.propagation;

import java.io.FileInputStream;
import radio.yl3ask.ft8yl.map.Geodesy;
import radio.yl3ask.ft8yl.map.AzimuthalProjection;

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

        MufDeciles deciles;
        try (FileInputStream in = new FileInputStream(args[3])) { deciles = new MufDeciles(in); }
        // Output from tools/map/p1239.c (ITU MUFVariability).
        double[][] expected = {{0.755, 1.285, 0.731884058}, {0.7275, 1.2225, 0.5},
                {0.7625, 1.2325, 0.259398496}};
        for (int i = 0; i < 3; i++) {
            double hour = i == 0 ? -0.25 : 12.25;
            int month = 1 + 3 * i, ssn = 25 + 50 * i;
            double lower = deciles.lookup(month, ssn, 56.25, hour, false);
            double upper = deciles.lookup(month, ssn, 56.25, hour, true);
            near(lower, expected[i][0], 1e-8, "ITU lower");
            near(upper, expected[i][1], 1e-8, "ITU upper");
            near(PathMuf.probability(9 + i, 10, lower, upper), expected[i][2], 1e-8, "ITU support");
            near(deciles.lookup((month + 5) % 12 + 1, ssn, -56.25, hour + 24, true),
                    upper, 1e-8, "southern season");
        }

        // ITU C reference uses radius 6371.009 km vs the map's 6371.393 km.
        var rows = java.nio.file.Files.readAllLines(java.nio.file.Path.of(args[2]));
        check(rows.size() == 10, "P.533 fixture count");
        for (String line : rows.subList(1, rows.size())) {
            double[] v = java.util.Arrays.stream(line.split(",")).mapToDouble(Double::parseDouble).toArray();
            double elevation = PathMuf.elevation(v[0]);
            near(elevation, v[4], 0.00002, "ITU elevation " + v[0]);
            near(PathMuf.incidence(elevation), v[5], 0.00002, "ITU incidence " + v[0]);
            near(PathMuf.maxHop(v[1], v[2], v[3]), v[6], 1e-7, "ITU range " + v[1]);
        }

        // Hop geometry: the height derived from M(3000)F2 gives sec(i) = M(3000)F2 at 3000 km.
        for (double m = 2.4; m <= 4.0; m += 0.2) near(PathMuf.secant(3000, PathMuf.heightFor(m)), m, 1e-6, "M3000 " + m);
        check(PathMuf.maxHop(4, 8, 3) < 4000, "dynamic F2 range");
        near(PathMuf.maxHop(3, 8, 3), 4000, 0, "basic MUF range cap");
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
        PathMuf.Conditions day = new PathMuf.Conditions(new Ionosphere(ccir, modip, deciles, sun, 12, 12), null, sun.r12, noon);
        PathMuf.Conditions dark = new PathMuf.Conditions(new Ionosphere(ccir, modip, deciles, sun, 12, 3), null, sun.r12, night);

        PathMuf.evaluate(day, riga[0], riga[1], rome[0], rome[1], 14.074, out);
        double dayMuf = out[0];
        check(PathMuf.state(14.074, out[0], out[1]) == PathMuf.State.OPEN, "20 m Riga-Rome at noon: muf " + out[0] + " loss " + out[1]);
        PathMuf.evaluate(dark, riga[0], riga[1], rome[0], rome[1], 14.074, out);
        check(out[0] < dayMuf, "night MUF " + out[0] + " not below noon " + dayMuf);
        check(PathMuf.state(28.074, out[0], out[1]) == PathMuf.State.CLOSED, "10 m open on a winter night");

        PathMuf.evaluate(day, riga[0], riga[1], rome[0], rome[1], 3.573, out);
        check(PathMuf.state(3.573, out[0], out[1]) == PathMuf.State.MARGINAL, "80 m at noon not absorbed: " + out[1] + " dB");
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
        String[][] causes = {
                {"#  X-RAY Message : Normal X-ray Background\n#  Proton Message : Normal Proton Background\n#  X-RAY Warning :  ", null},
                {"#  X-RAY Message : Moderate Flare", "flare absorption"},
                {"#  Proton Message : Minor Proton Event", "proton absorption"},
                {"#  X-RAY Message : Strong Flare\n#  Proton Message : Severe Event", "flare and proton absorption"},
                {"#  X-RAY Warning : NO NEW X-RAY FLUX FOR 15 MINUTES", null},
                {"#  X-RAY Warning : NO NEW X-RAY FLUX FOR 16 MINUTES", "X-ray data late"},
                {"#  X-RAY Warning : NO NEW X-RAY FLUX FOR 2 HOURS", "X-ray data late"}};
        for (String[] c : causes)
            check(java.util.Objects.equals(Drap.current(c[0] + "\n" + table, noon).cause, c[1]), "D-RAP cause: " + c[0]);
        PathMuf.Conditions flaring = new PathMuf.Conditions(day.ionosphere, Drap.current(table, noon), sun.r12, noon);
        double distance = Geodesy.distanceKm(riga[0], riga[1], rome[0], rome[1]);
        for (double frequency : new double[]{7.074, 14.074, 30, 60}) {
            PathMuf.evaluate(day, riga[0], riga[1], rome[0], rome[1], frequency, out);
            double quiet = out[1];
            PathMuf.evaluate(flaring, riga[0], riga[1], rome[0], rome[1], frequency, out);
            double ratio = 30 / frequency;
            near(out[1] - quiet, 1 / Math.cos(PathMuf.incidence(PathMuf.elevation(distance))) * ratio * Math.sqrt(ratio), 1e-8, "D-RAP scale");
        }
        PathMuf.evaluate(flaring, riga[0], riga[1], rome[0], rome[1], 7.074, out);
        check(out[1] > PathMuf.LOSS_OPEN_DB, "flare did not weaken 40 m");
        near(PathMuf.probability(8.5, 10, 0.85, 1.15), 0.9, 1e-10, "lower decile");
        near(PathMuf.probability(10, 10, 0.85, 1.15), 0.5, 1e-10, "median");
        near(PathMuf.probability(11.5, 10, 0.85, 1.15), 0.1, 1e-10, "upper decile");
        check(MufShade.colour(0) == 0 && MufShade.colour(1) == 0x9628cc90, "overlay endpoints");
        check(MufShade.colour(0.45) != MufShade.colour(0.55), "continuous colour");

        AzimuthalProjection projection = new AzimuthalProjection(riga[0], riga[1]);
        PathMuf.Evaluator forecast = new PathMuf.Evaluator(projection, dark, 7.074);
        for (int km = 4000; km <= 20000; km += 4000) {
            double before = forecast.cellSupport(1 - km, 0, 100);
            double after = forecast.cellSupport(-1 - km, 0, 100);
            near(before, after, 0.01, "support at hop boundary " + km);
            forecast.support(-km - 1, 0);
            check(forecast.hops * PathMuf.MAX_HOP_KM >= km + 1, "overlong hop");
        }
        check(forecast.support(21000, 0) == 0, "outside projection");

        PathMuf.Conditions storm = new PathMuf.Conditions(dark.ionosphere, null, sun.r12, night, 8);
        double quiet = new PathMuf.Evaluator(projection, dark, 3.573).support(0, 2000);
        double disturbed = new PathMuf.Evaluator(projection, storm, 3.573).support(0, 2000);
        check(disturbed < quiet && disturbed >= 0, "Kp does not reduce polar support");
        // A three-hop, 9000 km path. Only the outbound crossing of the middle hop lies in the absorbing strip.
        double[] middle = new double[2];
        projection.inverse(-3600, 0, middle);
        StringBuilder strip = new StringBuilder("#\n     -180 -90 0 90 180\n");
        for (int lat = 90; lat >= -90; lat--) {
            String v = Math.abs(lat - middle[0]) < 1 ? " 7" : " 0";
            strip.append(lat).append(" |").append(v.repeat(5)).append('\n');
        }
        Drap band = Drap.parse(strip.toString());
        check(band != null, "absorption strip");
        PathMuf.Conditions affected = new PathMuf.Conditions(dark.ionosphere, band, sun.r12, night);
        PathMuf.Evaluator normal = new PathMuf.Evaluator(projection, dark, 3.573);
        PathMuf.Evaluator extra = new PathMuf.Evaluator(projection, affected, 3.573);
        normal.support(-9000, 0);
        extra.support(-9000, 0);
        check(normal.loss >= 4, "three hops include two ground reflections");
        check(normal.hops == 3 && extra.hops == 3, "unexpected mode " + normal.hops + "/" + extra.hops);
        near(extra.loss - normal.loss, 0.5 / Math.cos(PathMuf.incidence(PathMuf.elevation(3000))) * Math.pow(7 / 3.573, 1.5),
                1e-7, "interior crossing absorption");
        try (MufShade.Renderer renderer = new MufShade.Renderer(4)) {
            int[] reference = new int[67 * 67], parallel = new int[reference.length];
            MufShade.compute(projection, storm, 7.074, 67, reference, -12000, 11000, 350);
            renderer.render(projection, storm, 7.074, 67, 67, parallel, -12000, 11000, 350);
            check(java.util.Arrays.equals(reference, parallel), "parallel raster changed pixels");

            MufShade.Window landscape = new MufShade.Window(0, 0, 23450, 10800, 67);
            check(landscape.width == 67 && landscape.height == 33, "landscape crop");
            int[] crop = new int[landscape.width * landscape.height];
            renderer.render(projection, storm, 7.074, 67, 33, crop, landscape.left, landscape.top, landscape.cell);
            var square = new int[reference.length];
            MufShade.compute(projection, storm, 7.074, 67, square, -11725, 11725, 350);
            check(java.util.Arrays.equals(crop, java.util.Arrays.copyOfRange(square, 17 * 67, 50 * 67)),
                    "landscape pixels");
            MufShade.Window edge = new MufShade.Window(19000, 0, 6000, 16000, 320);
            near(edge.left + edge.width * edge.cell, (float) AzimuthalProjection.RIM_KM, 0.01, "east edge");
            check(edge.left <= 16000 && edge.width > 0, "edge coverage");

            // Supersede a large render and immediately reuse the same pool.
            var coordinator = java.util.concurrent.Executors.newSingleThreadExecutor();
            try {
                var started = new java.util.concurrent.CountDownLatch(1);
                var stale = coordinator.submit(() -> {
                    started.countDown();
                    renderer.render(projection, day, 14.074, 1024, 1024, new int[1024 * 1024],
                            -16000, 16000, 30);
                });
                started.await();
                check(stale.cancel(true), "stale render already finished");
                int[] next = new int[reference.length];
                coordinator.submit(() -> renderer.render(projection, storm, 7.074, 67, 67, next,
                        -12000, 11000, 350)).get(5, java.util.concurrent.TimeUnit.SECONDS);
                check(java.util.Arrays.equals(reference, next), "render after cancellation");
            } finally {
                coordinator.shutdownNow();
            }
        }
        System.out.println("Path MUF passed");
    }
}
