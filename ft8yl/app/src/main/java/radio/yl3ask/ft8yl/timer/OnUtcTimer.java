package radio.yl3ask.ft8yl.timer;

/** Called by {@link UtcTimer} at the start of each UTC period, on a pool thread. */
public interface OnUtcTimer {
    void doOnSecTimer(long utc);
}
