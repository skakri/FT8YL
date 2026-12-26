package radio.yl3ask.ft8yl.ft8transmit;

import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.maidenhead.MaidenheadGrid;

/** How much Hunt wants to call a station it heard. {@link QsoBook} decides whether it may. */
final class CqScore {
    /** The priority the weights were last set for; -1 until the first score. */
    private int appliedPriority = -1;
    private double weightCqZone = 20.0;
    private double weightItuZone = 20.0;
    private double weightDxccZone = 20.0;
    private double weightDistance = 1;
    private double weightSnr = 1.0;
    private static final double WEIGHT_FOLLOWED = 1300.0;
    private static final double WEIGHT_CQ = 1.5;
    private static final double WEIGHT_POTA_SOTA = 500;

    /**
     * Applies the auto-follow priority: 0 soonest,
     * 1 far, 2 near, 3 any new zone, 4 new ITU zone, 5 new CQ zone, 6 new DXCC entity.
     * Every call starts from the defaults, so switching priorities never adds weights together.
     */
    void setPriority(int priority) {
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
    }

    /**
     * Followed stations rank first, then CQs by POTA/SOTA, new zones, distance and signal.
     * Negative infinity for a station already worked, or one that is neither calling CQ nor followed.
     */
    double of(Ft8Message msg, String grid, String myGrid) {
        boolean followed = GeneralVariables.callsignInFollow(msg.getCallsignFrom()), cq = msg.checkIsCQ();
        if (msg.isQSL_Callsign || !(followed || cq)) return Double.NEGATIVE_INFINITY;
        double score = followed ? WEIGHT_FOLLOWED : 0;
        if (cq) {
            score += WEIGHT_CQ;
            if (msg.isPotaSota) score += WEIGHT_POTA_SOTA;
            if (msg.fromCq) score += weightCqZone;
            if (msg.fromItu) score += weightItuZone;
            if (msg.fromDxcc) score += weightDxccZone;
            int km = (int) MaidenheadGrid.getDist(grid, myGrid) / 1000;
            score += km * weightDistance;
            score += (msg.snr + 30) * weightSnr;
        }
        return score;
    }
}
