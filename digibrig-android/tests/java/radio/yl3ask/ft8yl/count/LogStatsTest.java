package radio.yl3ask.ft8yl.count;

import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Counts on the statistics page, with the cty.dat the app ships. */
public final class LogStatsTest {
    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }

    private static void place(CountryTable table, String call, String entity, int cq, int itu) {
        CountryTable.Place place = table.find(call);
        check(place != null && place.entity.equals(entity) && place.cq == cq && place.itu == itu,
                call + " is " + (place == null ? "unknown" : place.entity + " " + place.cq + " " + place.itu));
    }

    public static void main(String[] args) throws Exception {
        CountryTable table;
        try (Reader source = Files.newBufferedReader(Path.of(args[0]), java.nio.charset.StandardCharsets.ISO_8859_1)) {
            table = new CountryTable(source);
        }
        check(table.entities() == 340, table.entities() + " DXCC entities");
        place(table, "YL3ASK", "YL", 15, 29);
        place(table, "dl1abc/p", "DL", 14, 28);
        place(table, "W1AW", "K", 5, 8);
        place(table, "K0ABC", "K", 4, 7); // a call area with its own zones
        place(table, "IT9ABC", "I", 15, 28); // Sicily counts as Italy
        place(table, "IG9ABC", "I", 33, 37); // and Lampedusa too, in its own zones
        check(table.find("DL1ABC/MM") == null, "a ship counted for a country");
        check(table.find("") == null, "an empty call has a country");

        Map<String, Double> km = Map.of("JO62", 900.0, "FN31", 6700.0, "RR73", 5000.0, "JO31aa", 1300.0, "AD40", 19090.0);
        LogStats stats = new LogStats(table, LocalDate.of(2026, 12, 22), new LogStats.Distance() {
            @Override public double fromMe(String grid) { return km.getOrDefault(grid, 0.0); }

            // Antarctica is far from everything here; every other grid is where it should be.
            @Override public double from(double latitude, double longitude, String grid) {
                return grid.equals("AD40") ? 19000 : 500;
            }
        });
        stats.add("DL1ABC", "40m", "20261222", "235900", "JO62", true);
        stats.add("DL1ABC", "40M", "20261221", "0800", "JO31aa", false);
        stats.add("DL1ABC", "40m", "20261221", "0800", "AD40", false); // a German in Antarctica
        stats.add("W1AW", "15m", "20261123", "080015", "FN31", false);
        stats.add("LX1AA", "70cm", "20261122", "", "", true); // a day too old for the chart
        stats.add("PA0AA", "40m", "bad", null, "RR73", false); // RR73 is not a grid
        stats.add("QQ0QQ", "", null, "990000", null, false);
        check(stats.qsos == 7 && stats.callsigns() == 5 && stats.confirmed == 2, "totals");

        // JO31 touches several countries; the callsign says which one it was.
        List<LogStats.Tally> countries = stats.countries();
        check(countries.size() == 4 && LogStats.confirmed(countries) == 2, countries.size() + " countries");
        check(countries.get(0).name.equals("Fed. Rep. of Germany") && countries.get(0).worked == 3
                && countries.get(0).confirmed == 1, "Germany");
        check(stats.cqZones().size() == 2 && stats.cqZones().get(0).name.equals("14"), "CQ zones");

        List<LogStats.Band> bands = stats.bands();
        check(bands.size() == 3 && bands.get(0).name.equals("40m") && bands.get(1).name.equals("15m")
                && bands.get(2).name.equals("70cm"), "band order");
        check(bands.get(0).worked == 4 && bands.get(0).countries() == 2, "40m");
        check(bands.get(0).farKm == 1300 && bands.get(0).farGrid.equals("JO31") && bands.get(0).farCall.equals("DL1ABC"), "farthest on 40m");
        check(bands.get(2).farCall == null, "a contact without a grid has a distance");

        check(stats.days[29] == 1 && stats.days[28] == 2 && stats.days[0] == 1, "days");
        check(stats.hours[23] == 1 && stats.hours[8] == 3, "hours");
    }
}
