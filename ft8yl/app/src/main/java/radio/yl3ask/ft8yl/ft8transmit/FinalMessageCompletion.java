package radio.yl3ask.ft8yl.ft8transmit;

/** Decide whether a completed message still owns the active contact. */
public final class FinalMessageCompletion {
    private FinalMessageCompletion() { }

    public static boolean shouldReturnToCq(int sentOrder, String sentTarget, boolean freeText,
                                           int currentOrder, String currentTarget) {
        return !freeText && sentOrder == 5 && currentOrder == sentOrder
                && sentTarget != null && !sentTarget.isEmpty()
                && sentTarget.equals(currentTarget);
    }
}
