package radio.yl3ask.ft8yl.callsign;

/**
 * Callback for callsign location lookup, since database operations are asynchronous
 *
 * @author BG7YOZ
 * @date 2023-03-20
 *
 */
public interface OnAfterQueryCallsignLocation {
    void doOnAfterQueryCallsignLocation(CallsignInfo callsignInfo);
}
