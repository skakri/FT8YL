package radio.yl3ask.ft8yl.ft8transmit;

/** Decide whether a completed message still owns the active contact. */
public final class FinalMessageCompletion {
    private FinalMessageCompletion() { }

    /** One successful final transmission. Only its immediately following RX slot can extend it. */
    static final class Reply {
        final String station;
        final long band, receiveSlot;
        final int slotMs, sent;

        Reply(String station, long band, long txSlot, int slotMs, int sent) {
            this.station = station;
            this.band = band;
            this.receiveSlot = txSlot + slotMs;
            this.slotMs = slotMs;
            this.sent = sent;
        }

        boolean matches(String from, boolean addressedToUs, String text, long dial, long slot, int duration) {
            return addressedToUs && station.equalsIgnoreCase(from) && "RR73".equalsIgnoreCase(text)
                    && dial == band && duration == slotMs && slot == receiveSlot;
        }

        boolean eligible(long now, long dial, int duration, int txParity, int limit) {
            return band == dial && slotMs == duration && now >= receiveSlot
                    && now < receiveSlot + 2L * slotMs
                    && ((receiveSlot / slotMs + 1) & 1) == txParity
                    && (limit == 0 || sent < limit);
        }
    }

    public static boolean shouldReturnToCq(int sentOrder, String sentTarget, boolean freeText,
                                           int currentOrder, String currentTarget) {
        return !freeText && sentOrder == 5 && currentOrder == sentOrder
                && sentTarget != null && !sentTarget.isEmpty()
                && sentTarget.equals(currentTarget);
    }
}
