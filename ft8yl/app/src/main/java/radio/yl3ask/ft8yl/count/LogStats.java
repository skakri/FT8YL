package radio.yl3ask.ft8yl.count;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Everything the statistics page shows, added up from one pass over the log. */
public final class LogStats {
    public static final int DAYS = 30;
    public static final int CQ_ZONES = 40;
    public static final int ITU_ZONES = 90;

    /**
     * A grid farther than this from the middle of its station's country was mistyped or misheard.
     * Asiatic Russia, the widest, needs a little over 4000.
     */
    private static final double COUNTRY_KM = 6000;

    /** Kilometres to the middle of a grid. */
    public interface Distance {
        double fromMe(String grid);

        double from(double latitude, double longitude, String grid);
    }

    /** QSOs with one country, zone or band. */
    public static class Tally {
        public final String name;
        public int worked;
        public int confirmed;

        Tally(String name) { this.name = name; }

        void add(boolean isConfirmed) {
            worked++;
            if (isConfirmed) confirmed++;
        }
    }

    public static final class Band extends Tally {
        private final Set<String> entities = new HashSet<>();
        /** The farthest contact with a grid; farCall is null when there is none. */
        public String farCall;
        public String farGrid;
        public String farCountry;
        public double farKm;

        Band(String name) { super(name); }

        public int countries() { return entities.size(); }
    }

    public int qsos;
    public int confirmed;
    /** QSOs on each of the last DAYS UTC days, today last. */
    public final int[] days = new int[DAYS];
    /** QSOs by the UTC hour they started. */
    public final int[] hours = new int[24];
    public final int entities;

    private final CountryTable table;
    private final Distance distance;
    private final Map<String, Long> daysAgo = new HashMap<>();
    private final Map<String, Double> distances = new HashMap<>();
    private final LocalDate today;
    private final Set<String> calls = new HashSet<>();
    private final Map<String, CountryTable.Place> places = new HashMap<>();
    private final Map<String, Tally> countries = new HashMap<>();
    private final Map<Integer, Tally> cqZones = new HashMap<>();
    private final Map<Integer, Tally> ituZones = new HashMap<>();
    private final Map<String, Band> bands = new HashMap<>();

    public LogStats(CountryTable table, LocalDate today, Distance distance) {
        this.table = table;
        this.today = today;
        this.distance = distance;
        entities = table.entities();
    }

    /** One QSO as logged: date yyyyMMdd and time HHmmss in UTC. */
    public void add(String call, String band, String date, String time, String grid, boolean isConfirmed) {
        call = call == null ? "" : call.trim().toUpperCase(Locale.ROOT);
        qsos++;
        if (isConfirmed) confirmed++;
        calls.add(call);
        countTime(date, time);

        CountryTable.Place place = places.computeIfAbsent(call, table::find);
        String country = place == null ? "" : table.name(place.entity);
        if (place != null) {
            countries.computeIfAbsent(place.entity, key -> new Tally(country)).add(isConfirmed);
            cqZones.computeIfAbsent(place.cq, zone -> new Tally(zone.toString())).add(isConfirmed);
            ituZones.computeIfAbsent(place.itu, zone -> new Tally(zone.toString())).add(isConfirmed);
        }

        if (band == null || band.trim().isEmpty()) return;
        Band row = bands.computeIfAbsent(band.trim().toLowerCase(Locale.ROOT), Band::new);
        row.add(isConfirmed);
        if (place != null) row.entities.add(place.entity);
        // RR73 looks like a grid near the north pole, but it is the sign-off.
        if (grid == null || grid.length() < 4 || grid.toUpperCase(Locale.ROOT).startsWith("RR73")) return;
        double km = distances.computeIfAbsent(grid, distance::fromMe);
        if (km > row.farKm && (place == null || distance.from(place.latitude, place.longitude, grid) < COUNTRY_KM)) {
            row.farKm = km;
            row.farCall = call;
            row.farGrid = grid.substring(0, 4).toUpperCase(Locale.ROOT);
            row.farCountry = country;
        }
    }

    private void countTime(String date, String time) {
        long ago = daysAgo.computeIfAbsent(date == null ? "" : date, this::ago);
        if (ago >= 0 && ago < DAYS) days[DAYS - 1 - (int) ago]++;
        if (time == null || time.length() < 4) return;
        int hour = Character.digit(time.charAt(0), 10) * 10 + Character.digit(time.charAt(1), 10);
        if (hour >= 0 && hour < 24) hours[hour]++;
    }

    /** -1 for an imported row without a usable date, which still counts everywhere else. */
    private long ago(String date) {
        try {
            return ChronoUnit.DAYS.between(LocalDate.parse(date, DateTimeFormatter.BASIC_ISO_DATE), today);
        } catch (DateTimeException unusable) {
            return -1;
        }
    }

    public int callsigns() { return calls.size(); }

    /** Most worked first. */
    public List<Tally> countries() { return ranked(countries.values()); }

    public List<Tally> cqZones() { return ranked(cqZones.values()); }

    public List<Tally> ituZones() { return ranked(ituZones.values()); }

    /** Longest wavelength first, so a band keeps its place as the log grows. */
    public List<Band> bands() {
        List<Band> sorted = new ArrayList<>(bands.values());
        sorted.sort(Comparator.comparingDouble((Band band) -> -metres(band.name)).thenComparing(band -> band.name));
        return sorted;
    }

    /** How many of these have a confirmed QSO. */
    public static int confirmed(List<? extends Tally> rows) {
        int count = 0;
        for (Tally row : rows) if (row.confirmed > 0) count++;
        return count;
    }

    private static List<Tally> ranked(Collection<Tally> rows) {
        List<Tally> sorted = new ArrayList<>(rows);
        sorted.sort(Comparator.comparingInt((Tally row) -> -row.worked).thenComparing(row -> row.name));
        return sorted;
    }

    private static double metres(String band) {
        try {
            if (band.endsWith("mm")) return Double.parseDouble(band.substring(0, band.length() - 2)) / 1000;
            if (band.endsWith("cm")) return Double.parseDouble(band.substring(0, band.length() - 2)) / 100;
            if (band.endsWith("m")) return Double.parseDouble(band.substring(0, band.length() - 1));
        } catch (NumberFormatException ignored) {
            // Not a wavelength: listed last.
        }
        return 0;
    }
}
