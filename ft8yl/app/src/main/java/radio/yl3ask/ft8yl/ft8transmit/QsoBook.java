package radio.yl3ask.ft8yl.ft8transmit;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * One record per station, and the choice of what to send next. Decodes and completed transmissions
 * only add facts to the station they belong to, whoever is being worked; {@link #choose} then reads
 * them. So nothing is lost because a station was not the target when a message arrived.
 * Not thread-safe: the transmitter calls it under its lock.
 */
final class QsoBook {
    /** A caller silent for longer than two of its turns has given up. */
    static final long CALLER_MS = 75_000L;
    /** After this long without a message between us, the next one starts a new contact. */
    static final long CONTACT_MS = 3 * 60_000L;
    static final long FORGET_MS = 5 * 60_000L;
    /** A station we could not reach yet is called again for this long after we chose it. */
    static final long RETURN_MS = 5 * 60_000L;
    /** A station silent for this many of its turns has our final message. */
    static final int QUIET_TURNS = 2;

    /** What to send: a station and step, or CQ (step 6) without a station. */
    static final class Pick {
        final QsoStation station;
        final int step;
        /** One message to a finished contact that asked again, between messages to others. */
        final boolean repeat;
        /** Send nothing: a done contact may still ask for its last message, or Hunt waits for a CQ. */
        final boolean idle;
        /** Idle because the operator is to pick one of the callers. */
        final boolean choosing;

        private Pick(QsoStation station, int step, boolean repeat, boolean idle) {
            this(station, step, repeat, idle, false);
        }

        private Pick(QsoStation station, int step, boolean repeat, boolean idle, boolean choosing) {
            this.station = station;
            this.step = step;
            this.repeat = repeat;
            this.idle = idle;
            this.choosing = choosing;
        }

        boolean isCq() { return station == null; }
        String callsign() { return station == null ? "CQ" : station.callsign; }
    }

    private final Map<String, QsoStation> stations = new LinkedHashMap<>();
    private QsoStation target;
    /** The operator's choice, a station or one CQ; it goes first until it was sent. */
    private QsoStation pinned;
    private boolean pinnedCq;
    private long pinnedAt;
    /** The CQ Hunt would answer, from the latest decode. */
    private Heard best;
    private boolean repeatedLast;
    /** After a contact only its last message is sent again if asked for; always so after one Hunt started. */
    boolean stopAfterContact;
    /** Hunt sends no CQ of its own: with nobody to call it only listens. */
    boolean listenOnly;
    /** Call 1st is off: the operator picks who of the callers is answered. */
    boolean operatorChooses;
    /** Contest mode: every partner is the operator's choice, and losing one ends transmitting. */
    boolean contest;
    /** The partner lost with the latest decode in Contest mode. */
    private QsoStation abandoned;
    private QsoStation finishing;
    /** The operator already started the next contact: it goes out once the finished one had its turn. */
    private boolean goingOn;
    private int quietTurns;
    private boolean over;
    /** Counts everything that happens, so "since" needs no clock. */
    private long event = 1;
    private int slot;

    private static String key(String callsign) { return callsign.trim().toUpperCase(Locale.ROOT); }

    QsoStation find(String callsign) { return stations.get(key(callsign)); }

    private QsoStation open(String callsign, long now) {
        QsoStation station = stations.computeIfAbsent(key(callsign), k -> new QsoStation(callsign.trim()));
        station.seenAt = now;
        return station;
    }

    long event() { return event; }
    QsoStation target() { return target; }
    int noReplyCount() { return target == null ? 0 : target.noReply; }

    // ---- facts ----

    /**
     * Take in one decode. {@code ourTurnNext}: it was the other stations' slot, so a call without an
     * answer in it counts. Returns the contacts it completed.
     */
    List<QsoStation> heard(Collection<Heard> decode, boolean ourTurnNext, int noReplyLimit, long now) {
        event++;
        best = null;
        over = false;
        boolean ended = false; // the contact that was finishing
        abandoned = null;
        List<QsoStation> completed = new ArrayList<>();
        stations.values().removeIf(s -> now - s.seenAt > FORGET_MS && s != target && s != pinned);
        for (QsoStation station : stations.values()) station.freed = false;
        Map<String, String> partners = new HashMap<>();
        Set<String> several = new HashSet<>();
        // One that sends several signals at once may answer us next to its CQ: the answer counts.
        Set<String> answering = new HashSet<>();
        for (Heard h : decode) {
            if (h.kind == Heard.Kind.US) answering.add(key(h.from));
            if (h.kind != Heard.Kind.OTHER && h.kind != Heard.Kind.ENDING) continue;
            String other = partners.putIfAbsent(key(h.from), key(h.partner));
            if (other != null && !other.equals(key(h.partner))) several.add(key(h.from));
        }
        for (Heard h : decode) {
            if (h.kind != Heard.Kind.US && answering.contains(key(h.from))) continue;
            QsoStation station = find(h.from);
            if (station == null && (h.kind != Heard.Kind.US || h.step > 4)) continue;
            // Heard in our own slot, the station we call cannot hear us answer.
            if (station != null && station == target && h.sequence == slot && h.step < 4) continue;
            station = open(h.from, now);
            station.snr = h.snr;
            station.sequence = h.sequence;
            if (h.frequency > 0) station.frequency = h.frequency;
            switch (h.kind) {
                case US:
                    if (heardUs(station, h, now)) completed.add(station);
                    quietTurns = station == finishing ? 0 : quietTurns;
                    over |= endsWith(station) && h.step == 5 && station == target;
                    ended |= h.step == 5 && station == finishing;
                    break;
                case CQ:
                    ended |= station == finishing;
                    movedOn(station);
                    free(station);
                    break;
                case ENDING:
                    free(station);
                    break;
                case OTHER:
                    // Several contacts at once: such a station takes callers at any time.
                    if (several.contains(key(h.from))) break;
                    ended |= station == finishing;
                    movedOn(station);
                    station.busy = true;
                    // Only a station the operator picked is called again when it is free.
                    if (!station.picked) station.callingSince = 0;
                    if (pinned == station) pinned = null;
                    break;
                default:
            }
        }
        if (ourTurnNext) {
            for (QsoStation station : stations.values()) countSilence(station, noReplyLimit);
            if (finishing != null && !finishing.owed() && (goingOn || ++quietTurns >= QUIET_TURNS)) ended = true;
        }
        over |= ended && !goingOn;
        if (over || ended) leaveFinishing();
        if (contest && target != null && (target.gaveUp || target.busy)) {
            abandoned = target;
            target.callingSince = 0;
            target = null;
        }
        return completed;
    }

    private boolean endsWith(QsoStation station) { return stopAfterContact || station.hunted; }

    /** Whether the contact was over with the latest decode, so that transmitting stops. */
    boolean isOver() { return over; }
    QsoStation abandoned() { return abandoned; }
    boolean isFinishing() { return finishing != null; }
    boolean isGoingOn() { return goingOn; }

    private static void free(QsoStation station) {
        station.freed |= station.busy;
        station.busy = false;
    }

    /** Returns whether this message completed the contact. */
    private boolean heardUs(QsoStation station, Heard h, long now) {
        if (h.step == 1) station.hunted = false; // now it calls us
        // A late RR73 or 73 still confirms the report we sent.
        if (longAgo(station, now) && (h.step < 4 || station.finished())) station.restart();
        if (now - station.contactAt > CALLER_MS) station.passed = false;
        station.contactAt = now;
        station.busy = station.awaiting = station.gaveUp = false;
        station.noReply = 0;
        Integer report = Heard.report(h.text);
        if (report != null) {
            station.theirReport = report;
            station.theyHaveReport = h.step == 3;
        }
        if (h.step == 5) {
            // They need nothing more.
            station.heardStep = 0;
            station.waitingSince = station.callingSince = 0;
            station.closed = true;
        } else {
            if (!station.owed()) station.waitingSince = event;
            station.heardStep = h.step;
            station.heardEvent = event;
        }
        // The operator chose before this message came: go by the message.
        if (pinned == station) pinned = null;
        // A finished contact asking again only goes first.
        if (!station.passed && station != finishing) pinnedCq = false;
        return h.step >= 4 && complete(station);
    }

    private static boolean longAgo(QsoStation station, long now) {
        return station.contactAt > 0 && now - station.contactAt > CONTACT_MS;
    }

    /** It called CQ or someone else, so it no longer waits for us. */
    private static void movedOn(QsoStation station) {
        station.waitingSince = 0;
        // We sent our R-report: it may have confirmed that in a message we missed, so keep asking.
        if (station.heardStep != 2 || station.sentStep != 3 || station.owed()) station.heardStep = 0;
    }

    private static void countSilence(QsoStation station, int limit) {
        if (!station.awaiting) return;
        station.awaiting = false;
        if (!station.open()) return;
        if (++station.noReply < limit || limit <= 0) return;
        station.noReply = 0;
        station.callingSince = 0;
        station.gaveUp = true;
    }

    private static boolean complete(QsoStation station) {
        if (station.logged || !station.exchanged()) return false;
        return station.logged = true;
    }

    /**
     * A transmission went out in full. {@code since} is {@link #event} from when it began: news and
     * choices from after that still stand. Returns whether it completed the contact.
     */
    boolean sent(Pick pick, String text, long since, long began, long now, Long rfHz, int toneHz) {
        QsoStation station = pick.station;
        if (station != finishing) leaveFinishing();
        // A repeat goes before the operator's choice and does not use it up.
        if (pinnedAt <= since && !goingOn) unpin();
        best = null;
        repeatedLast = pick.repeat;
        // No longer in the book: hidden, or the band changed meanwhile.
        if (station == null || find(station.callsign) != station) return false;
        station.answeredEvent = Math.max(station.answeredEvent, since);
        station.sentStep = pick.step;
        station.contactAt = station.seenAt = now;
        station.awaiting = !station.owed();
        if (!station.owed()) station.waitingSince = 0;
        if (pick.step <= 2 || station.started == 0) station.started = began;
        station.rfHz = rfHz;
        station.toneHz = toneHz;
        Integer report = Heard.report(text);
        if (report != null) station.ourReport = report;
        if (Heard.isFinal(text)) {
            station.closed = true;
            station.callingSince = 0;
            if (station == finishing) quietTurns = 0;
            if (station == target && !station.owed()) {
                target = null;
                if (endsWith(station)) {
                    finishing = station;
                    goingOn = false;
                    quietTurns = 0;
                }
            }
        }
        return station.theyHaveReport && "RR73".equalsIgnoreCase(text.trim()) && complete(station);
    }

    // ---- the operator ----

    private void pin(QsoStation station) {
        pinned = station;
        pinnedCq = station == null;
        pinnedAt = ++event;
    }

    private void unpin() {
        pinned = null;
        pinnedCq = false;
    }

    /** Call a station by hand, from the message it is waiting for. */
    void call(String callsign, float frequency, int snr, int sequence, long now) {
        boolean known = find(callsign) != null;
        QsoStation station = open(callsign, now);
        if (!known) {
            station.snr = snr;
            station.sequence = sequence;
        }
        if (frequency > 0) station.frequency = frequency;
        if (longAgo(station, now) || (station.finished() && station.heardStep == 0)) station.restart();
        choose(station, now);
    }

    /** Send this step to a station next, as if it had just sent the one before. */
    void chooseStep(QsoStation station, int step, long now) {
        station.heardStep = step - 1;
        station.answeredEvent = event;
        choose(station, now);
    }

    private void choose(QsoStation station, long now) {
        // The station we leave for it is not called again by itself.
        if (target != null && target != station) target.callingSince = 0;
        if (station == finishing) leaveFinishing();
        else goOn();
        station.gaveUp = false;
        station.noReply = 0;
        station.picked = true;
        station.hunted = station.passed = false;
        station.chosenAt = now;
        if (station.callingSince == 0) station.callingSince = ++event;
        aim(station);
        pin(station);
    }

    /**
     * Back to CQ, not returning to stations we were calling. {@code once}: the operator asks for it. One CQ
     * goes out even if someone waits, and those who wait now no longer hold it up.
     */
    void callCq(boolean once) {
        if (once) for (QsoStation station : stations.values()) station.passed = station.owed();
        for (QsoStation station : stations.values()) station.callingSince = 0;
        leaveTarget();
        if (once) goOn(); else leaveFinishing();
        unpin();
        if (once) pin(null);
        best = null;
    }

    /** Go on after the contact that is finishing, with whatever is next by itself. */
    void goOn() { goingOn = finishing != null; }

    private void leaveFinishing() {
        finishing = null;
        goingOn = false;
    }

    /** Transmit was turned off: keep the current contact, but answer no repeats and call nobody else later. */
    void stop() {
        unpin();
        best = null;
        leaveFinishing();
        repeatedLast = false;
        for (QsoStation station : stations.values()) {
            station.awaiting = false;
            station.noReply = 0;
            if (station != target) station.callingSince = 0;
            if (station.finished()) station.answeredEvent = event;
        }
    }

    /** Stations heard so far transmit in the slot we change to: we would not hear them again. */
    void useSlot(int next) {
        if (next == slot) return;
        slot = next;
        callCq(false);
        for (QsoStation station : stations.values()) station.answeredEvent = event;
    }

    /** The operator hid a station; the one being worked is left alone. */
    void hide(String callsign) {
        QsoStation station = find(callsign);
        if (station != target && station != finishing) stations.remove(key(callsign));
    }

    /** Another band or mode: nobody we know of can hear us. */
    void clear() {
        stations.clear();
        target = null;
        leaveFinishing();
        unpin();
        best = null;
        repeatedLast = false;
    }

    private void leaveTarget() {
        // An unfinished contact is not picked up again by itself, only if the station calls.
        if (target != null && !target.owed()) target.gaveUp = true;
        else if (target != null) target.answeredEvent = event;
        target = null;
    }

    private void aim(QsoStation station) {
        if (station.heardStep == 0 && station.callingSince == 0) station.callingSince = ++event;
        target = station;
    }

    // ---- Hunt ----

    /** Whether Hunt may call a station: not one just worked, or that just did not answer us. */
    boolean mayCall(String callsign, long now) {
        QsoStation station = find(callsign);
        if (station == null) return true;
        if (station == target) return false;
        long quiet = now - station.contactAt;
        return station.gaveUp ? quiet > FORGET_MS : !station.finished() || quiet > CONTACT_MS;
    }

    void offer(Heard cq) { best = cq; }

    /** Whether we call this station again by ourselves once it is free. */
    boolean returnsTo(QsoStation station, long now) {
        return station.callingSince > 0 && now - station.chosenAt <= RETURN_MS && station.open();
    }

    boolean hasGivenUp(String callsign) {
        QsoStation station = find(callsign);
        return station != null && station.gaveUp;
    }

    // ---- the choice ----

    /**
     * What to send next. In order: a contact that is finishing, the operator's choice, the contact that
     * just answered, a station that only needs our final message, the longest waiting caller, the contact or
     * call under way, a station we were calling, Hunt's pick, CQ or silence. A contact that repeats itself
     * shares its turns with such final messages. The same facts give the same answer.
     */
    Pick choose(Predicate<String> blocked, long now) {
        if (finishing != null && finishing.owed()) return new Pick(finishing, finishing.nextStep(), true, false);
        if (finishing != null && !goingOn) return new Pick(finishing, finishing.sentStep, false, true);
        if (pinnedCq) return cq();
        if (pinned != null) return next(pinned);
        if (target != null && (!target.open() || (target.finished() && !target.owed()))) target = null;
        QsoStation again = waiting(true, blocked, now);
        if (target != null && target.owed()) {
            boolean stuck = target.sentStep == target.nextStep();
            return stuck && again != null && !repeatedLast ? new Pick(again, again.nextStep(), true, false) : next(target);
        }

        boolean underWay = target != null && target.heardStep > 0 && !target.busy;
        QsoStation caller = underWay ? null : waiting(false, blocked, now);
        // One that keeps repeating gets every other turn at most while others wait.
        if (again != null && !(repeatedLast && (target != null || caller != null)))
            return new Pick(again, again.nextStep(), true, false);
        if (caller != null && !operatorChooses) {
            aim(caller);
            return next(caller);
        }
        if (target != null && target.busy) target = null;
        if (target != null) {
            QsoStation freed = underWay || target.freed || contest ? null : putAside(true, now);
            if (freed != null) target = freed;
            return next(target);
        }
        if (operatorChooses && held(blocked, now)) return new Pick(null, 6, false, true, true);
        if (!contest) target = putAside(false, now);
        if (target != null) return next(target);
        if (best != null) {
            QsoStation station = open(best.from, now);
            station.snr = best.snr;
            station.sequence = best.sequence;
            station.frequency = best.frequency;
            if (station.gaveUp || station.finished() || longAgo(station, now)) station.restart();
            station.picked = false;
            station.hunted = true;
            station.chosenAt = now;
            aim(station);
            return next(station);
        }
        return listenOnly ? new Pick(null, 6, false, true) : cq();
    }

    private static Pick cq() { return new Pick(null, 6, false, false); }
    private static Pick next(QsoStation station) { return new Pick(station, station.nextStep(), false, false); }

    /** Callers other than the target that wait for an answer now. */
    List<String> waiting(Predicate<String> blocked, long now) {
        List<String> names = new ArrayList<>();
        for (QsoStation s : callers(blocked, now)) names.add(s.callsign);
        return names;
    }

    /** The same, the one Call 1st would answer first. */
    List<QsoStation> callers(Predicate<String> blocked, long now) {
        List<QsoStation> callers = new ArrayList<>();
        for (QsoStation s : stations.values()) if (!s.finished() && waits(s, blocked, now)) callers.add(s);
        callers.sort((a, b) -> goesBefore(a, b) ? -1 : goesBefore(b, a) ? 1 : 0);
        return callers;
    }

    /** Stations that did not answer us. */
    List<String> gaveUp() {
        List<String> names = new ArrayList<>();
        for (QsoStation s : stations.values()) if (s.gaveUp) names.add(s.callsign);
        return names;
    }

    private boolean waits(QsoStation station, Predicate<String> blocked, long now) {
        return station != target && station.owed() && station.sequence != slot && now - station.contactAt <= CALLER_MS
                // An RR73 from someone we never sent anything is a wrong decode or meant for another contact.
                && (station.heardStep < 4 || station.sentStep > 0) && !blocked.test(station.callsign);
    }

    /** Whether a caller waits whom the operator has neither picked nor passed over. */
    private boolean held(Predicate<String> blocked, long now) {
        for (QsoStation s : stations.values()) if (!s.finished() && !s.passed && waits(s, blocked, now)) return true;
        return false;
    }

    /** Needs one more message from us and no contact: it is finished, or sent RR73 while we work another. */
    private boolean needsOnlyFinal(QsoStation station) {
        return station.finished() || (target != null && station.heardStep == 4);
    }

    private QsoStation waiting(boolean onlyFinal, Predicate<String> blocked, long now) {
        QsoStation first = null;
        for (QsoStation s : stations.values()) {
            if (needsOnlyFinal(s) != onlyFinal || !waits(s, blocked, now)) continue;
            if (first == null || goesBefore(s, first)) first = s;
        }
        return first;
    }

    /** The longest wait first, then the one further along. */
    private static boolean goesBefore(QsoStation a, QsoStation b) {
        if (a.waitingSince != b.waitingSince) return a.waitingSince < b.waitingSince;
        return a.heardStep > b.heardStep;
    }

    /** The station we have been calling longest that is free, or only one that just became free. */
    private QsoStation putAside(boolean justFreed, long now) {
        QsoStation first = null;
        for (QsoStation s : stations.values()) {
            if (s == target || s.busy || (justFreed && !s.freed) || !returnsTo(s, now)) continue;
            if (first == null || s.callingSince < first.callingSince) first = s;
        }
        return first;
    }
}
