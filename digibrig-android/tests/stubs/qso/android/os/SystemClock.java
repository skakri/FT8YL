package android.os;

public final class SystemClock {
    public static long now, tick;
    public static long elapsedRealtime() { now += tick; return now; }
}
