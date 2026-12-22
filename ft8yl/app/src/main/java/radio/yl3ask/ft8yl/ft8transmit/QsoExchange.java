package radio.yl3ask.ft8yl.ft8transmit;

/** Reports for one selected contact. Message previews and old display rows are never evidence. */
final class QsoExchange {
    final long band;
    final boolean ft4;
    private Integer sent, received;
    private boolean receivedRReport;

    QsoExchange(long band, boolean ft4) {
        this.band = band;
        this.ft4 = ft4;
    }

    boolean sameChannel(QsoExchange other) { return band == other.band && ft4 == other.ft4; }

    private static Integer report(String text) {
        if (text == null) return null;
        String value = text.trim();
        if (value.startsWith("R")) value = value.substring(1).trim();
        if (!value.matches("[+-][0-9]{2}")) return null;
        return Integer.valueOf(value);
    }

    void heard(String text) {
        Integer value = report(text);
        if (value == null) return;
        received = value;
        receivedRReport = text.trim().startsWith("R");
    }

    /** Called only for a complete local send. Plain RRR still awaits their acknowledgment. */
    boolean sent(String text) {
        Integer value = report(text);
        if (value != null) sent = value;
        return exchanged() && receivedRReport && text != null && "RR73".equalsIgnoreCase(text.trim());
    }

    boolean exchanged() { return sent != null && received != null; }
    int sentReport() { return sent; }
    int receivedReport() { return received; }
}
