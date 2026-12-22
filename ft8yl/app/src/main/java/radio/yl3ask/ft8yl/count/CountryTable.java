package radio.yl3ask.ft8yl.count;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** DXCC entity and zones of a callsign, from cty.dat, including its per-prefix and per-call zones. */
public final class CountryTable {
    /** Where a station counts: its DXCC entity and its CQ and ITU zones, and the middle of its country. */
    static final class Place {
        final String entity;
        final int cq;
        final int itu;
        final double latitude;
        /** East is positive, unlike in cty.dat. */
        final double longitude;

        Place(String entity, int cq, int itu, double latitude, double longitude) {
            this.entity = entity;
            this.cq = cq;
            this.itu = itu;
            this.latitude = latitude;
            this.longitude = longitude;
        }
    }

    /** Regions cty.dat lists separately (marked *) that count as part of a DXCC entity. */
    private static final Map<String, String> PARENTS = Map.of("4U1V", "OE", "GM/s", "GM",
            "IG9", "I", "IT9", "I", "JW/b", "JW", "TA1", "TA");

    private final Map<String, Place> places = new HashMap<>(40_000);
    private final Map<String, String> names = new HashMap<>();

    /** Reads the whole of cty.dat; the caller closes it. */
    public CountryTable(Reader source) throws IOException {
        BufferedReader lines = new BufferedReader(source);
        Place usual = null;
        for (String line; (line = lines.readLine()) != null; ) {
            if (line.isEmpty()) continue;
            if (!Character.isWhitespace(line.charAt(0))) {
                String[] fields = line.split(":");
                if (fields.length < 8) throw new IOException("Bad cty.dat entry: " + line);
                String prefix = fields[7].trim(), entity;
                if (prefix.startsWith("*")) {
                    entity = PARENTS.get(prefix.substring(1));
                    if (entity == null) throw new IOException("Unknown region in cty.dat: " + prefix);
                } else {
                    entity = prefix;
                    names.put(prefix, fields[0].trim());
                }
                usual = new Place(entity, Integer.parseInt(fields[1].trim()), Integer.parseInt(fields[2].trim()),
                        Double.parseDouble(fields[4].trim()), -Double.parseDouble(fields[5].trim()));
                continue;
            }
            int start = 0;
            for (int i = 0; i < line.length(); i++) {
                char c = line.charAt(i);
                if (c != ',' && c != ';') continue;
                addItem(line.substring(start, i).trim(), usual);
                start = i + 1;
            }
        }
    }

    /** "DL", "=W1AW" or "K0(4)[7]": a prefix or a whole call, with its own zones when they differ. */
    private void addItem(String item, Place usual) {
        int end = item.length(), cq = usual.cq, itu = usual.itu;
        for (int i = 0; i < item.length(); i++) {
            char c = item.charAt(i);
            if (c != '(' && c != '[' && c != '<' && c != '{' && c != '~') continue;
            end = Math.min(end, i);
            if (c == '(') cq = Integer.parseInt(item.substring(i + 1, item.indexOf(')', i)));
            if (c == '[') itu = Integer.parseInt(item.substring(i + 1, item.indexOf(']', i)));
        }
        if (end == 0) return;
        places.put(item.substring(0, end), end == item.length() ? usual
                : new Place(usual.entity, cq, itu, usual.latitude, usual.longitude));
    }

    /** Null for an unknown prefix, and for ships and aircraft, which count for no entity. */
    Place find(String callsign) {
        String call = callsign.trim().toUpperCase(Locale.ROOT);
        Place place = places.get("=" + call);
        if (place != null) return place;
        if (call.endsWith("/MM") || call.endsWith("/AM")) return null;
        for (int length = call.length(); place == null && length > 0; length--) {
            place = places.get(call.substring(0, length));
        }
        return place;
    }

    String name(String entity) { return names.get(entity); }

    /** The number of current DXCC entities. */
    int entities() { return names.size(); }
}
