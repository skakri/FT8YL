package radio.yl3ask.ft8yl.timer;

/** Test stub: never fires, and the clock only moves when a test sets it. */
public class UtcTimer {
    public static long now = 0;
    public UtcTimer(int periodMs, OnUtcTimer onUtcTimer) { }
    public void start() { }
    public void stop() { }
    public static int sequential(long utc) { return (int) ((utc + 50) / 15000 % 2); }
    public static int sequential(long utc, boolean ft4) { return (int) ((utc + 50) / (ft4 ? 7500 : 15000) % 2); }
    public static int getNowSequential() { return sequential(now); }
    public static long getSystemTime() { return now; }
    public static String getDatetimeStr(long time) { return String.valueOf(time); }
    public static String getYYYYMMDD(long time) { return "20260101"; }
    public static String getTimeHHMMSS(long time) { return "000000"; }
}
