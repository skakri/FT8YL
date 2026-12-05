package radio.yl3ask.ft8yl.digibrig;

public final class TxSlotTimingTest {
    public static void main(String[] args) {
        if (TxSlotTiming.waitBeforeKey(15000, 15000, 500, 100) != 400) throw new AssertionError("slot start");
        if (TxSlotTiming.waitBeforeKey(14970, 15000, 500, 100) != 430) throw new AssertionError("early boundary");
        if (TxSlotTiming.waitBeforeKey(15700, 15000, 500, 100) != 0) throw new AssertionError("late preparation");
        if (TxSlotTiming.waitBeforeKey(7500, 7500, 0, 100) != 0) throw new AssertionError("zero target");
    }
}
