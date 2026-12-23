package radio.yl3ask.ft8yl.ft8transmit;

/**
 * One station being worked, or "CQ": everything that belongs to that QSO and to no other.
 * Changed only under the owning transmitter's QSO lock.
 */
final class Contact {
    final TransmitCallsign station;
    final QsoExchange exchange;
    /** The message we send next: 1 grid, 2 report, 3 R-report, 4 RR73, 5 73, 6 CQ. */
    volatile int order;
    /** Calls in a row without an answer. */
    int noReply;
    /** The station has called or answered us. */
    boolean calledUs;
    boolean logged;
    long started;
    Long rfHz;
    /** Put aside for a finished contact's repeat, so the next slot is not a missing answer. */
    boolean interrupted;

    /** Transmissions since our final message, counting it; 0 while the contact is open. */
    int finals;
    long finishedAt;
    /** The receive slot in which a finished contact asked for a repeat. */
    long askedSlot;

    Contact(TransmitCallsign station, QsoExchange exchange, int order) {
        this.station = station;
        this.exchange = exchange;
        this.order = order;
    }

    boolean isCq() {
        return station.callsign == null || station.callsign.isEmpty() || "CQ".equalsIgnoreCase(station.callsign);
    }

    boolean finished() { return finals > 0; }
}
