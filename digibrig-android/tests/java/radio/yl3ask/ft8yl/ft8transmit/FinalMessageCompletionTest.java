package radio.yl3ask.ft8yl.ft8transmit;

public class FinalMessageCompletionTest {
    public static void main(String[] args) {
        if (!FinalMessageCompletion.shouldReturnToCq(5, "K1ABC", false, 5, "K1ABC"))
            throw new AssertionError("completed final 73 must return to CQ");
        if (FinalMessageCompletion.shouldReturnToCq(4, "K1ABC", false, 4, "K1ABC")
                || FinalMessageCompletion.shouldReturnToCq(5, "K1ABC", false, 5, "K2ABC")
                || FinalMessageCompletion.shouldReturnToCq(5, "K1ABC", false, 6, "CQ")
                || FinalMessageCompletion.shouldReturnToCq(5, "K1ABC", true, 5, "K1ABC"))
            throw new AssertionError("must preserve a different message or target");
    }
}
