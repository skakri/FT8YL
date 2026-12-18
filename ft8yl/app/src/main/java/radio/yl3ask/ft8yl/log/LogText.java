package radio.yl3ask.ft8yl.log;

/** Readable log times and reports; the log stores UTC as yyyyMMdd or yyyyMMdd-HHmmss. */
final class LogText {
    private static final String[] MONTHS = {
        "Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
    };

    private LogText() {}

    /** "18 Dec 08:15", with the year when it isn't this year; unparsable stamps as stored. */
    static String when(String stamp, int thisYear) {
        String date = date(stamp, thisYear);
        if (date == null) return stamp == null ? "" : stamp;
        String time = time(stamp);
        return time.isEmpty() ? date : date + " " + time;
    }

    /** Start and end, naming the end date only when the QSO crossed midnight. */
    static String span(String on, String off, int thisYear) {
        String start = when(on, thisYear);
        String end = time(off);
        if (end.isEmpty() || date(off, thisYear) == null) return start;
        if (on != null && on.regionMatches(0, off, 0, 8)) return start + "–" + end;
        return start + "–" + when(off, thisYear);
    }

    /** A signal report, blank for the -100/-120 placeholders of a QSO without one. */
    static String report(String rst) {
        if (rst == null || rst.equals("-120") || rst.equals("-100")) return "";
        return rst;
    }

    private static final java.util.regex.Pattern GENERATED =
            java.util.regex.Pattern.compile("(Distance: [^,]*, )?QSO by \\S+|SWL By \\S+");

    /** The operator's comment, blank for the ones the app writes into every QSO. */
    static String comment(String comment) {
        if (comment == null || GENERATED.matcher(comment).matches()) return "";
        return comment;
    }

    /** "20m" from the stored "20M". */
    static String band(String band) {
        return band == null ? "" : band.toLowerCase(java.util.Locale.ROOT);
    }

    /** The non-empty parts, two spaces apart. */
    static String join(String... parts) {
        StringBuilder line = new StringBuilder();
        for (String part : parts) {
            if (part == null || part.isEmpty()) continue;
            if (line.length() > 0) line.append("  ");
            line.append(part);
        }
        return line.toString();
    }

    static int thisYear() {
        return java.time.Year.now(java.time.ZoneOffset.UTC).getValue();
    }

    private static String date(String stamp, int thisYear) {
        if (stamp == null || stamp.length() < 8) return null;
        for (int i = 0; i < 8; i++) if (!Character.isDigit(stamp.charAt(i))) return null;
        int year = Integer.parseInt(stamp.substring(0, 4));
        int month = Integer.parseInt(stamp.substring(4, 6));
        int day = Integer.parseInt(stamp.substring(6, 8));
        if (month < 1 || month > 12) return null;
        String date = day + " " + MONTHS[month - 1];
        return year == thisYear ? date : date + " " + year;
    }

    private static String time(String stamp) {
        if (stamp == null || stamp.length() < 13 || stamp.charAt(8) != '-') return "";
        return stamp.substring(9, 11) + ":" + stamp.substring(11, 13);
    }
}
