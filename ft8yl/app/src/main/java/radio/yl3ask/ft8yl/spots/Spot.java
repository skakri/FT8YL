package radio.yl3ask.ft8yl.spots;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** One PSK Reporter reception report from the MQTT feed. */
public final class Spot {
    public static final int NO_SNR = Integer.MIN_VALUE;
    public final long sequence;
    public final long hz;
    /** Reported strength in dB, or {@link #NO_SNR}. */
    public final int snr;
    /** Unix seconds; when the transmission started where known, else when it was reported. */
    public final long time;
    public final String sender, senderLocator, receiver, receiverLocator;

    private Spot(long sequence, long hz, int snr, long time, String sender, String senderLocator,
                 String receiver, String receiverLocator) {
        this.sequence = sequence;
        this.hz = hz;
        this.snr = snr;
        this.time = time;
        this.sender = sender;
        this.senderLocator = senderLocator;
        this.receiver = receiver;
        this.receiverLocator = receiverLocator;
    }

    /** Parses the feed's flat JSON object; null without the fields a map dot needs. */
    public static Spot parse(String json) {
        Long sq = number(json, "sq"), f = number(json, "f"), rp = number(json, "rp");
        Long t = number(json, "t_tx");
        if (t == null) t = number(json, "t");
        String sc = text(json, "sc"), sl = text(json, "sl"), rc = text(json, "rc"), rl = text(json, "rl");
        if (sq == null || t == null || sc == null || rc == null || rl == null || rl.length() < 4) return null;
        return new Spot(sq, f == null ? 0 : f, rp == null ? NO_SNR : rp.intValue(), t, sc, sl, rc, rl);
    }

    private static Long number(String json, String key) {
        Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*(-?\\d+)").matcher(json);
        return m.find() ? Long.parseLong(m.group(1)) : null;
    }

    private static String text(String json, String key) {
        Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        return m.find() ? m.group(1) : null;
    }
}
