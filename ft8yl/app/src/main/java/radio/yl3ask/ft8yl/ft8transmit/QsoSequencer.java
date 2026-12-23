package radio.yl3ask.ft8yl.ft8transmit;

import radio.yl3ask.ft8yl.settings.Settings;


import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.maidenhead.MaidenheadGrid;

/**
 * Auto-sequencer decisions: how a decoded station scores as the next contact and which step
 * follows a decode. FT8TransmitSignal owns the state and applies the result.
 * Steps are the message numbers 1 grid, 2 report, 3 R-report, 4 RR73/RRR, 5 73, 6 CQ.
 */
final class QsoSequencer {
    /** What to do after a decode. */
    enum Step {
        /** Call the best queued station that called us. */
        CALL_QUEUED,
        /** Call the best-scoring station heard in this decode. */
        CALL_BEST,
        /** The target answered: send the next step. */
        ADVANCE,
        /** The target did not answer: repeat the current step. */
        KEEP_CALLING,
        /** Nothing to do: go back to calling CQ. */
        RETURN_TO_CQ
    }

    /** The priority the weights were last set for; -1 until the first score. */
    private int appliedPriority = -1;
    private double weightCqZone = 20.0;
    private double weightItuZone = 20.0;
    private double weightDxccZone = 20.0;
    private double weightDistance = 1;
    private double weightSnr = 1.0;
    private double weightCallingMe;
    private static final double WEIGHT_FOLLOWED = 1300.0;
    private static final double WEIGHT_CQ = 1.5;
    private static final double WEIGHT_POTA_SOTA = 500;

    /**
     * Applies the auto-follow priority: 0 soonest,
     * 1 far, 2 near, 3 any new zone, 4 new ITU zone, 5 new CQ zone, 6 new DXCC entity.
     * Every call starts from the defaults, so switching priorities never adds weights together.
     */
    void setScoreWeight(int priority) {
        if (priority == appliedPriority) return;
        appliedPriority = priority;
        weightCqZone = 20.0;
        weightItuZone = 20.0;
        weightDxccZone = 20.0;
        weightDistance = 1;
        weightSnr = 1.0;
        switch (priority) {
            case 1:
                weightDistance = 200.0;
                break;
            case 2:
                weightDistance = -200.0;
                break;
            case 3:
                weightCqZone = 201.0;
                weightItuZone = 201.0;
                weightDxccZone = 201.0;
                break;
            case 4:
                weightCqZone = 1.0;
                weightItuZone = 201.0;
                weightDxccZone = 1.0;
                break;
            case 5:
                weightCqZone = 201.0;
                weightItuZone = 1.0;
                weightDxccZone = 1.0;
                break;
            case 6:
                weightCqZone = 1.0;
                weightItuZone = 1.0;
                weightDxccZone = 201.0;
                break;
            default:
                weightSnr = 20.0;
                break;
        }
        weightCallingMe = 1300.0;
    }

    /** The step a message is, with CQ (6) counted as 0 so answering it is step 1. */
    static int heardOrder(Ft8Message msg) {
        int order = GeneralVariables.checkFunOrder(msg);
        return order >= 6 ? 0 : order;
    }

    /**
     * The step a picked station has reached with us: what it sent if it was talking to us,
     * otherwise 0, so a followed station busy with someone else gets a fresh call, not their 73.
     */
    static int orderWithUs(Ft8Message msg, int heardOrder, String myCallsign) {
        return GeneralVariables.checkIsMyCallsign(msg.getCallsignTo(), myCallsign) ? heardOrder : 0;
    }

    /** The step that answers a station heard sending {@code heardOrder}. */
    static int callOrder(int heardOrder) {
        int order = heardOrder + 1;
        return order >= 6 ? 1 : order;
    }

    /** A call to us that still needs an answer (not RR73, RRR or 73) and is not our own. */
    static boolean callsMe(Ft8Message msg, String myCallsign) {
        return GeneralVariables.checkIsMyCallsign(msg.getCallsignTo(), myCallsign)
                && !GeneralVariables.checkFun4(msg.extraInfo)
                && !GeneralVariables.checkFun5(msg.extraInfo)
                && !myCallsign.equals(msg.getCallsignFrom());
    }

    /**
     * Stations left out of scoring: excluded prefixes, the current target, and stations on the
     * fail list unless they are calling us.
     */
    static boolean ignores(Ft8Message msg, String target, boolean failed, Settings slot) {
        String myCallsign = slot.myCallsign;
        String from = msg.getCallsignFrom();
        if (failed
                && !(GeneralVariables.checkIsMyCallsign(msg.getCallsignTo(), myCallsign)
                && !GeneralVariables.checkFun4(msg.extraInfo)
                && !GeneralVariables.checkFun5(msg.extraInfo))) {
            return true;
        }
        if (GeneralVariables.checkIsExcludeCallsign(from)) return true;
        // Hidden with a swipe: not queued or picked until the Exclude QSOs window passes.
        if (GeneralVariables.isHiddenCallsign(from, slot.qsoFilterOpt)) return true;
        return target != null && target.equals(from);
    }

    /**
     * How much we want this station next. Followed stations and stations calling us (more the
     * further along they are) rank first; then CQs from stations not yet worked, by POTA/SOTA,
     * new zones, distance and signal. Only a score above 0 makes a station a candidate.
     */
    double score(Ft8Message msg, int heardOrder, int snr, String grid, String myGrid,
                 String myCallsign) {
        double score = 0;
        if (GeneralVariables.callsignInFollow(msg.getCallsignFrom()) && !msg.isQSL_Callsign) {
            score += WEIGHT_FOLLOWED;
        }
        if (callsMe(msg, myCallsign)) score += weightCallingMe * heardOrder;
        if (msg.getCallsignTo().equals("") && !msg.isQSL_Callsign) {
            score += WEIGHT_CQ;
            if (msg.isPotaSota) score += WEIGHT_POTA_SOTA;
            if (msg.fromCq) score += weightCqZone;
            if (msg.fromItu) score += weightItuZone;
            if (msg.fromDxcc) score += weightDxccZone;
            int km = (int) MaidenheadGrid.getDist(grid, myGrid) / 1000;
            score += km * weightDistance;
            score += (snr + 30) * weightSnr;
        }
        return score;
    }

    /** Whether no reply this time ends the attempt (a limit of 0 means keep calling). */
    static boolean givesUp(int noReplyCount, int noReplyLimit) {
        return noReplyCount >= noReplyLimit && noReplyLimit > 0;
    }

    /** Hearing RR73/RRR (4) or 73 (5) from the target logs the QSO, once. */
    static boolean logsQso(int replyOrder, boolean alreadyLogged) {
        return (replyOrder == 4 || replyOrder == 5) && !alreadyLogged;
    }

    /** RR73 and 73 end the contact for us once sent; a plain RRR still waits for their 73. */
    static boolean isFinal(String text) {
        return text != null && (text.trim().equalsIgnoreCase("RR73") || text.trim().equals("73"));
    }

    /** Partway through a contact with someone else. A hashed address could still be us. */
    static boolean worksAnother(Ft8Message msg, String myCallsign) {
        String to = msg.getCallsignTo();
        int order = GeneralVariables.checkFunOrder(msg);
        return order >= 1 && order <= 4 && !isFinal(msg.extraInfo) && to != null && !to.trim().isEmpty()
                && !to.contains("...") && !GeneralVariables.checkIsMyCallsign(to, myCallsign);
    }

    /** Next step while calling CQ. */
    static Step whileCallingCq(boolean haveBest, boolean queueEmpty) {
        if (!queueEmpty) return Step.CALL_QUEUED;
        return haveBest ? Step.CALL_BEST : Step.RETURN_TO_CQ;
    }

    /** Next step after the target answered with {@code replyOrder}. */
    static Step afterReply(int replyOrder, boolean queueEmpty) {
        if (replyOrder + 1 != 6) return Step.ADVANCE;
        return queueEmpty ? Step.RETURN_TO_CQ : Step.CALL_QUEUED;
    }

    /** Next step when the target did not answer at {@code order}. */
    static Step withoutReply(int order, boolean queueEmpty) {
        // Before the target has answered at all, someone who called us is a better bet.
        return (order == 1 || order == 6) && !queueEmpty ? Step.CALL_QUEUED : Step.KEEP_CALLING;
    }
}
