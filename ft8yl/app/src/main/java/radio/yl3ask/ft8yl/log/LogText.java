package radio.yl3ask.ft8yl.log;

/** Readable log times and reports; the log stores UTC as yyyyMMdd or yyyyMMdd-HHmmss. */
final class LogText {
    private static final String[] MONTHS = {
        "Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
    };

    private LogText() {}

    /** True if the contact at {@code stamp} opens a new day after {@code previous}, null for none. */
    static boolean startsDay(String stamp, String previous) {
        String day = day(stamp, 0);
        return !day.isEmpty() && !day.equals(day(previous, 0));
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

    /** "18 Dec", with the year when it isn't this year; blank for an unparsable stamp. */
    static String day(String stamp, int thisYear) {
        if (stamp == null || stamp.length() < 8) return "";
        for (int i = 0; i < 8; i++) if (!Character.isDigit(stamp.charAt(i))) return "";
        int year = Integer.parseInt(stamp.substring(0, 4));
        int month = Integer.parseInt(stamp.substring(4, 6));
        int day = Integer.parseInt(stamp.substring(6, 8));
        if (month < 1 || month > 12) return "";
        String date = day + " " + MONTHS[month - 1];
        return year == thisYear ? date : date + " " + year;
    }

    /** "08:15", blank for a stamp without a time. */
    static String time(String stamp) {
        if (stamp == null || stamp.length() < 13 || stamp.charAt(8) != '-') return "";
        return stamp.substring(9, 11) + ":" + stamp.substring(11, 13);
    }
}
