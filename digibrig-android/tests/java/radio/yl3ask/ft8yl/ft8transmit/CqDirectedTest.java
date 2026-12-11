package radio.yl3ask.ft8yl.ft8transmit;

import java.util.HashMap;
import java.util.Map;

public final class CqDirectedTest {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        CqDirected.Place latvia = new CqDirected.Place("EU", 29, "YL");
        CqDirected.Place germany = new CqDirected.Place("EU", 28, "DL");
        CqDirected.Place japan = new CqDirected.Place("AS", 45, "JA");
        Map<String, CqDirected.Place> prefixes = new HashMap<>();
        prefixes.put("JA", japan);
        prefixes.put("DL", germany);
        prefixes.put("YL", latvia);

        // Plain CQs and calls to us are not directed.
        check(CqDirected.mayAnswer("CQ", latvia, germany, prefixes::get), "plain CQ");
        check(CqDirected.mayAnswer("YL3ASK", latvia, germany, prefixes::get), "not a CQ");
        // CQ DX: only from another continent.
        check(!CqDirected.mayAnswer("CQ DX", latvia, germany, prefixes::get), "EU to EU is not DX");
        check(CqDirected.mayAnswer("CQ DX", latvia, japan, prefixes::get), "AS to EU is DX");
        // Continents.
        check(CqDirected.mayAnswer("CQ EU", latvia, japan, prefixes::get), "CQ EU from Japan");
        check(!CqDirected.mayAnswer("CQ NA", latvia, germany, prefixes::get), "CQ NA");
        // Countries by prefix.
        check(!CqDirected.mayAnswer("CQ JA", latvia, germany, prefixes::get), "CQ JA");
        check(CqDirected.mayAnswer("CQ YL", latvia, germany, prefixes::get), "CQ YL from Latvia's view");
        // ITU zones; larger numbers ask for a QSY.
        check(CqDirected.mayAnswer("CQ 29", latvia, germany, prefixes::get), "our ITU zone");
        check(!CqDirected.mayAnswer("CQ 28", latvia, germany, prefixes::get), "another ITU zone");
        check(!CqDirected.mayAnswer("CQ 145", latvia, germany, prefixes::get), "QSY CQ");
        // Open activities and unknown words exclude nobody.
        check(CqDirected.mayAnswer("CQ POTA", latvia, germany, prefixes::get), "POTA");
        check(CqDirected.mayAnswer("CQ TEST", latvia, germany, prefixes::get), "TEST");
        check(CqDirected.mayAnswer("CQ QRP", latvia, germany, prefixes::get), "unknown word");
        // Not knowing where we are, nothing but QSY CQs is filtered.
        check(CqDirected.mayAnswer("CQ JA", null, germany, prefixes::get), "unknown own place");
        check(!CqDirected.mayAnswer("CQ 29", null, germany, prefixes::get), "zone needs our place");
        System.out.println("Directed CQ rules passed");
    }
}
