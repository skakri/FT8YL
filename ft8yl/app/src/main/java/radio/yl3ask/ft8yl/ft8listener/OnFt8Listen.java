package radio.yl3ask.ft8yl.ft8listener;

import radio.yl3ask.ft8yl.RadioState;

import radio.yl3ask.ft8yl.settings.Settings;

import radio.yl3ask.ft8yl.Ft8Message;

import java.util.ArrayList;

/**
 * Receives notifications when listening starts and after a decode completes.
 *
 * @author BGY70Z
 */
public interface OnFt8Listen {
    /**
     * Event fired when listening starts
     * @param utc current UTC time
     */
    void beforeListen(long utc);

    /** Temporary receive rows for the decode list. An empty list clears them. */
    default void onEarlyDecode(ArrayList<Ft8Message> messages) {}

    /** Final decode with the mode and elapsed time of this same slot. */
    void afterDecode(long utc, float offsetSeconds, RadioState radio, long durationMs,
                     ArrayList<Ft8Message> messages, boolean isDeep, Settings slotSettings);
}
