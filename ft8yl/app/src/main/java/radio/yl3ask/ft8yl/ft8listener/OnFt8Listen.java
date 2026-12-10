package radio.yl3ask.ft8yl.ft8listener;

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

    /**
     *Event fired when decoding ends
     * @param utc UTC time of the current cycle
     * @param time_sec average time offset for this cycle (seconds)
     * @param sequential current sequence (slot)
     * @param messages message list
     */
    void afterDecode(long utc,float time_sec,int sequential, ArrayList<Ft8Message> messages,boolean isDeep);
}
