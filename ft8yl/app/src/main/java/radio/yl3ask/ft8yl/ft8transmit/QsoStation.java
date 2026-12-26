package radio.yl3ask.ft8yl.ft8transmit;

/**
 * Everything known about one station: what it last sent us, what we really sent it, and whether we
 * are waiting for it. {@link QsoBook} owns and changes it; events are the book's running count.
 */
final class QsoStation {
    final String callsign;
    float frequency;
    int snr, sequence;

    /** Its last message to us that still counts (1 to 4), or 0. */
    int heardStep;
    long heardEvent;
    /** The last event our transmissions to it took into account. */
    long answeredEvent;
    int sentStep;

    Integer theirReport, ourReport;
    /** Its report came with an R: it has ours. */
    boolean theyHaveReport;
    /** We sent RR73 or 73. */
    boolean closed;
    boolean logged;
    long started;
    Long rfHz;
    int toneHz;

    /** Event of its first call to us that we have not answered, or 0. */
    long waitingSince;
    /** Event at which we started calling it, or 0. */
    long callingSince;
    /** The operator chose it, not Hunt. */
    boolean picked;
    /** Hunt called it by itself: transmitting ends with this contact. */
    boolean hunted;
    /** A caller the operator passed over: it may still be picked, but holds up nothing. */
    boolean passed;
    /** Clock time at which the operator or Hunt chose it. */
    long chosenAt;
    /** Working someone else, and just became free in the latest decode. */
    boolean busy, freed;
    /** Our calls in a row that went out and were not answered. */
    int noReply;
    boolean awaiting, gaveUp;

    /** Clock times: anything heard from or sent to it, and the last message between us. */
    long seenAt, contactAt;

    QsoStation(String callsign) { this.callsign = callsign; }

    /** It asked for a message we have not sent. */
    boolean owed() { return heardStep > 0 && heardEvent > answeredEvent; }

    /** The contact is over unless it asks again. */
    boolean finished() { return closed || logged; }

    /** Worth sending to: we are calling it, or a contact is under way. */
    boolean open() { return owed() || (!gaveUp && !finished() && (callingSince > 0 || heardStep > 0)); }

    /** The message it is waiting for: ours follows from its last one; our grid if it sent none. */
    int nextStep() { return heardStep + 1; }

    boolean exchanged() { return theirReport != null && ourReport != null; }

    /** A new contact with the same station. */
    void restart() {
        heardStep = sentStep = noReply = 0;
        theirReport = ourReport = null;
        theyHaveReport = closed = logged = awaiting = gaveUp = hunted = false;
        started = waitingSince = 0;
        rfHz = null;
    }

    /** The report to send; once the contact is logged, the one in the log. */
    int reportToSend() { return logged ? ourReport : snr; }
}
