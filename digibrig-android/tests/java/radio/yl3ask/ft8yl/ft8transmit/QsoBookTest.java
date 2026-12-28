package radio.yl3ask.ft8yl.ft8transmit;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/** The QSO book by itself: what it logs and sends, in chosen situations and in random ones on the air. */
public final class QsoBookTest {
    private static final long CYCLE = 30_000;
    private static final int SLOT = 1;
    private static QsoBook book;
    private static List<String> logged;
    private static long now;

    public static void main(String[] args) {
        finalsCountWhoeverIsWorked();
        reportSentBeforeAChangeCounts();
        newsDuringASendIsAnswered();
        answerRightAfterAManualChoiceCounts();
        operatorsStepIsKept();
        repeatsShareTheTurns();
        finalGoesBetweenRepeats();
        longestWaiterGoesFirst();
        silentStationRests();
        waitingLongKeepsTheReports();
        severalSignalsAtOnceStillAnswerUs();
        callerThatLeavesIsNotChased();
        callingCqAfterOurReportIsNotLeaving();
        stationAutoCalledIsNotChased();
        pickedStationGetsItsCallsInTotal();
        pickIsForgottenAfterAWhile();
        lateFinalStillCounts();
        operatorPicksTheCaller();
        onAir();
        System.out.println("QSO book tests passed");
    }

    private static void fresh() {
        book = new QsoBook();
        book.useSlot(SLOT);
        logged = new ArrayList<>();
        now = 1_000_000;
    }

    private static Heard us(String from, String text) {
        int step = text.equals("73") ? 5 : text.startsWith("RR") ? 4 : text.matches("R[+-]..") ? 3 : text.matches("[+-]..") ? 2 : 1;
        return new Heard(from, "ME", Heard.Kind.US, step, text, -10, 1500, 1 - SLOT);
    }

    private static Heard cq(String from) { return new Heard(from, "", Heard.Kind.CQ, 6, "JO62", -10, 1500, 1 - SLOT); }

    private static Heard busy(String from) { return new Heard(from, "OTHER", Heard.Kind.OTHER, 2, "-10", -10, 1500, 1 - SLOT); }

    private static Heard ending(String from) { return new Heard(from, "OTHER", Heard.Kind.ENDING, 4, "RR73", -10, 1500, 1 - SLOT); }

    private static void hear(Heard... decode) {
        now += CYCLE / 2;
        for (QsoStation done : book.heard(Arrays.asList(decode), true, 4, now)) logged.add(done.callsign);
    }

    private static QsoBook.Pick pick() { return book.choose(call -> false, now); }

    private static String text(QsoBook.Pick pick) {
        switch (pick.step) {
            case 2: return String.format("%+03d", pick.station.reportToSend());
            case 3: return "R" + String.format("%+03d", pick.station.reportToSend());
            case 4: return "RR73";
            case 5: return "73";
            default: return "KO26";
        }
    }

    private static void send() { send(pick(), book.event()); }

    private static void send(QsoBook.Pick pick, long since) {
        long began = now;
        now += CYCLE / 2;
        if (book.sent(pick, text(pick), since, began, now, null, 1500)) logged.add(pick.callsign());
    }

    private static void expect(String station, int step) {
        QsoBook.Pick pick = pick();
        check(pick.callsign().equals(station) && pick.step == step,
                "expected " + station + " " + step + ", got " + pick.callsign() + " " + pick.step);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    /** We called DX, it gave a report and we sent ours: only its RR73 is missing. */
    private static void awaitingFinal() {
        fresh();
        book.call("DX", 1500, -10, 0, now);
        send();
        hear(us("DX", "-05"));
        expect("DX", 3);
        send();
    }

    private static void finalsCountWhoeverIsWorked() {
        for (String text : new String[]{"RR73", "RRR", "73"}) {
            for (String change : new String[]{"none", "gave up", "another", "cq", "stop", "slot"}) {
                awaitingFinal();
                if (change.equals("gave up")) {
                    for (int i = 0; i < 4; i++) { hear(); if (i < 3) send(); }
                    expect("CQ", 6);
                }
                if (change.equals("another")) { book.call("OTHER", 1500, -10, 0, now); send(); }
                if (change.equals("cq")) { book.callCq(true); send(); }
                if (change.equals("stop")) book.stop();
                if (change.equals("slot")) { book.useSlot(1 - SLOT); book.useSlot(SLOT); }
                hear(us("DX", text));
                check(logged.equals(Arrays.asList("DX")), text + " after " + change + " logged " + logged);
                if (!text.equals("73")) {
                    expect("DX", 5);
                    send();
                }
                check(!pick().callsign().equals("DX"), "still sending after " + text + " and " + change);
                hear(us("DX", text));
                check(logged.size() == 1, "logged twice");
            }
        }
    }

    private static void reportSentBeforeAChangeCounts() {
        for (String change : new String[]{"tap", "another", "cq", "decode"}) {
            fresh();
            book.call("DX", 1500, -10, 0, now);
            send();
            hear(us("DX", "-05"));
            QsoBook.Pick onAir = pick();
            long since = book.event();
            if (change.equals("tap")) book.call("DX", 1500, -10, 0, now);
            if (change.equals("another")) book.call("OTHER", 1500, -10, 0, now);
            if (change.equals("cq")) book.callCq(true);
            if (change.equals("decode")) book.heard(Arrays.asList(us("DX", "-06")), true, 4, now);
            send(onAir, since);
            if (change.equals("decode")) expect("DX", 3); // it was sent too late for the newer report
            hear(us("DX", "RR73"));
            check(logged.equals(Arrays.asList("DX")), change + " during the report: logged " + logged);
        }
    }

    /** The final arrives while we repeat our report: it is logged at once and still gets its 73. */
    private static void newsDuringASendIsAnswered() {
        awaitingFinal();
        hear();
        QsoBook.Pick onAir = pick();
        long since = book.event();
        for (QsoStation done : book.heard(Arrays.asList(us("DX", "RR73")), true, 4, now)) logged.add(done.callsign);
        send(onAir, since);
        check(logged.size() == 1, "logged " + logged);
        expect("DX", 5);
    }

    private static void answerRightAfterAManualChoiceCounts() {
        awaitingFinal();
        book.chooseStep(book.target(), 3, now);
        hear(us("DX", "RR73"));
        expect("DX", 5);
        check(logged.size() == 1, "answer after a manual choice not logged");

        fresh();
        book.callCq(true);
        expect("CQ", 6);
        hear(us("DX", "JO62"));
        expect("DX", 2);
    }

    /** The operator heard what we did not decode: the chosen step repeats until the station answers. */
    private static void operatorsStepIsKept() {
        fresh();
        book.call("DX", 1500, -10, 0, now);
        send();
        book.chooseStep(book.target(), 3, now);
        for (int i = 0; i < 3; i++) {
            expect("DX", 3);
            send();
            hear();
        }
        // A station that is busy, chosen or not, is left alone.
        fresh();
        book.call("DX", 1500, -10, 0, now);
        hear(new Heard("DX", "OTHER", Heard.Kind.OTHER, 2, "-10", -10, 1500, 0));
        expect("CQ", 6);
    }

    /** A finished station that never hears our 73 does not keep others from being answered. */
    /**
     * Some stations send several signals in one slot. RN3YN answered three times next to its own CQ,
     * and we called others (7 MHz, 2026-12-26 05:27).
     */
    private static void severalSignalsAtOnceStillAnswerUs() {
        Heard answer = us("DX", "-22"), other = new Heard("DX", "OK2JKO", Heard.Kind.OTHER, 1, "KO73", -10, 900, 1 - SLOT);
        for (Heard[] slot : new Heard[][]{{answer, cq("DX")}, {cq("DX"), answer}, {answer, other}, {other, answer},
                {answer, other, cq("DX")}}) {
            for (boolean gaveUp : new boolean[]{false, true}) {
                fresh();
                book.call("DX", 1500, -10, 0, now);
                for (int i = 0; i < (gaveUp ? 4 : 1); i++) {
                    send();
                    if (gaveUp) hear(cq("DX"));
                }
                if (gaveUp) check(pick().isCq(), "still calling");
                hear(slot);
                expect("DX", 3);
                send();
                hear(us("DX", "RR73"), cq("DX"));
                check(logged.equals(Arrays.asList("DX")), "logged " + logged);
                expect("DX", 5);
            }
        }
    }

    private static void repeatsShareTheTurns() {
        awaitingFinal();
        int finals = 0, reports = 0;
        for (int i = 0; i < 8; i++) {
            hear(us("DX", "RR73"), us("NEW", "KO00"));
            QsoBook.Pick next = pick();
            if (next.callsign().equals("DX")) finals++;
            if (next.callsign().equals("NEW")) reports++;
            send();
        }
        check(finals >= 2 && reports >= 3, finals + " finals and " + reports + " reports");
        // Alone, it is answered every time.
        for (int i = 0; i < 4; i++) {
            awaitingFinal();
            for (int j = 0; j <= i; j++) { hear(us("DX", "RR73")); expect("DX", 5); send(); }
        }
    }

    /** SV7LWI sent RR73 six times while we kept answering a station that did not hear us (7 MHz, 2026-12-28 19:26). */
    private static void finalGoesBetweenRepeats() {
        for (boolean chooses : new boolean[]{false, true}) {
            fresh();
            book.operatorChooses = chooses;
            book.call("DX", 1500, -10, 0, now);
            send();
            book.call("STUCK", 1500, -10, 0, now);
            send();
            // The contact under way moves on first.
            hear(us("STUCK", "-24"), us("DX", "RR73"));
            expect("STUCK", 3);
            send();
            // It did not hear that: the 73 goes out, and the contact goes on after it.
            hear(us("STUCK", "-24"), us("DX", "RR73"));
            expect("DX", 5);
            send();
            hear(us("STUCK", "-24"), us("DX", "RR73"));
            expect("STUCK", 3);
            send();
            hear(cq("STUCK"), us("DX", "RR73"));
            expect("DX", 5);
            send();
            hear();
            expect("STUCK", 3);
            check(logged.isEmpty(), "logged without our report: " + logged);
        }
    }

    private static void longestWaiterGoesFirst() {
        awaitingFinal();
        hear(us("SECOND", "KO00"));
        send();
        hear(us("THIRD", "R-10"), us("SECOND", "KO00"));
        send();
        hear(us("DX", "73"), us("THIRD", "R-10"), us("SECOND", "KO00"));
        expect("SECOND", 2);
        send();
        // It called once and went quiet: its turn has passed.
        awaitingFinal();
        hear(us("SECOND", "KO00"));
        for (int i = 0; i < 2; i++) { send(); hear(); }
        send();
        hear(us("DX", "73"));
        expect("CQ", 6);
    }

    private static void silentStationRests() {
        fresh();
        book.call("DX", 1500, -10, 0, now);
        for (int i = 0; i < 4; i++) { expect("DX", 1); send(); hear(cq("DX")); }
        expect("CQ", 6);
        check(!book.mayCall("DX", now), "Hunt may call a station that just did not answer");
        check(book.mayCall("DX", now + QsoBook.FORGET_MS), "Hunt may never call it again");
        hear(us("DX", "-05")); // but its answer still counts
        expect("DX", 3);
    }

    private static void waitingLongKeepsTheReports() {
        fresh();
        hear(us("DX", "JO62"));
        send();
        book.call("OTHER", 1500, -10, 0, now);
        for (int i = 0; i < 10; i++) { hear(us("OTHER", "-05"), us("DX", "R-11")); send(); }
        hear(us("OTHER", "73"), us("DX", "R-11"));
        expect("DX", 4);
        send();
        check(logged.contains("DX"), "a caller that waited for minutes was not logged");
    }

    /** It answered our CQ, then turned to others: we called it 15 times in 36 minutes (7 MHz, 2026-12-26 21:29). */
    private static void callerThatLeavesIsNotChased() {
        for (String first : new String[]{"JO62", "-05"}) {
            fresh();
            hear(us("DX", first));
            int ours = pick().step;
            send();
            hear(busy("DX"));
            for (Heard next : new Heard[]{ending("DX"), busy("DX"), ending("DX"), cq("DX")}) {
                expect("CQ", 6);
                send();
                hear(next);
            }
            expect("CQ", 6);
            hear(us("DX", first));
            expect("DX", ours);
        }
        // Someone who waits goes before CQ.
        fresh();
        hear(us("DX", "-05"));
        send();
        hear(busy("DX"), us("NEW", "KO00"));
        expect("NEW", 2);
    }

    /** It is free and may have missed our report: the calls it has left still go out. */
    private static void callingCqAfterOurReportIsNotLeaving() {
        fresh();
        hear(us("DX", "-05"));
        for (int i = 0; i < 4; i++) { expect("DX", 3); send(); hear(cq("DX")); }
        expect("CQ", 6);
    }

    private static void stationAutoCalledIsNotChased() {
        fresh();
        hear(cq("DX"));
        book.offer(cq("DX"));
        expect("DX", 1);
        send();
        hear(busy("DX"));
        expect("CQ", 6);
        hear(ending("DX"));
        expect("CQ", 6);
        // Hunt may answer its next CQ: on from our report, or from the start when that is long ago.
        for (int turns : new int[]{1, 8}) {
            fresh();
            hear(us("DX", "-05"));
            send();
            for (int i = 0; i < turns; i++) { hear(busy("DX")); send(); }
            hear(cq("DX"));
            check(book.mayCall("DX", now), "Hunt may not answer its CQ");
            book.offer(cq("DX"));
            expect("DX", turns == 1 ? 3 : 1);
        }
    }

    /** The operator picked it: it is called when it is free, but turning to others does not renew its calls. */
    private static void pickedStationGetsItsCallsInTotal() {
        for (boolean answered : new boolean[]{false, true}) {
            fresh();
            book.call("DX", 1500, -10, 0, now);
            if (answered) { send(); hear(us("DX", "-05")); }
            int calls = 0;
            for (int i = 0; i < 9; i++) {
                if (pick().callsign().equals("DX")) calls++;
                send();
                hear(i % 2 == 0 ? busy("DX") : ending("DX"));
                if (i == 1) expect("DX", answered ? 3 : 1);
            }
            check(calls == 4, calls + " calls, answered: " + answered);
            expect("CQ", 6);
        }
    }

    private static void pickIsForgottenAfterAWhile() {
        for (int turns : new int[]{8, 11}) {
            fresh();
            book.call("DX", 1500, -10, 0, now);
            for (int i = 0; i < turns; i++) { send(); hear(busy("DX")); expect("CQ", 6); }
            check(book.returnsTo(book.find("DX"), now) == (turns == 8), "after " + turns + " turns");
            hear(ending("DX"));
            if (turns == 8) expect("DX", 1); else expect("CQ", 6);
        }
    }

    /** Its RR73 confirms the report we sent, however long it worked others in between. */
    private static void operatorPicksTheCaller() {
        fresh();
        book.operatorChooses = true;
        book.callCq(false);
        expect("CQ", 6);
        check(!pick().idle, "no CQ before anyone called");
        hear(us("A", "JO62"), us("B", "KO02"));
        paused("two callers");
        check(book.waiting(call -> false, now).equals(Arrays.asList("A", "B")), "list");
        hear(us("B", "KO02"));
        paused("still two");
        book.call("B", 1500, -10, 1 - SLOT, now);
        expect("B", 2);
        send();
        // A keeps calling and C joins: B is not left for them.
        hear(us("A", "JO62"), us("C", "KO02"));
        expect("B", 2);
        hear(us("B", "R-05"), us("A", "JO62"));
        expect("B", 4);
        send();
        paused("the contact is over, A and C still wait");

        // Going on with CQ: those callers do not hold it up again, a new one does.
        book.callCq(true);
        check(pick().isCq() && !pick().idle, "no CQ when told to go on");
        send();
        hear(us("A", "JO62"), us("C", "KO02"));
        check(pick().isCq() && !pick().idle, "held up by callers that were passed over");
        check(book.waiting(call -> false, now).contains("A"), "a passed caller left the list");
        hear(us("D", "KO02"));
        paused("a new caller");

        // Each caller goes 75 s after its own last message; CQ goes on after the last one.
        fresh();
        book.operatorChooses = true;
        book.callCq(false);
        hear(us("A", "JO62"));
        long a = now;
        hear();
        hear(us("B", "KO02"));
        long b = now;
        now = a + QsoBook.CALLER_MS + 1;
        paused("B still waits");
        check(book.waiting(call -> false, now).equals(Arrays.asList("B")), "A did not expire by itself");
        now = b + QsoBook.CALLER_MS + 1;
        check(pick().isCq() && !pick().idle, "CQ did not go on");

        // A station we are calling is not left for a caller.
        fresh();
        book.operatorChooses = true;
        book.call("DX", 1500, -10, 1 - SLOT, now);
        send();
        hear(us("A", "JO62"));
        expect("DX", 1);

        // Nor does Hunt go on while callers wait.
        fresh();
        book.operatorChooses = true;
        hear(us("A", "JO62"), cq("DX"));
        book.offer(cq("DX"));
        paused("Hunt went on");

        // A finished contact that asks again needs no choice.
        fresh();
        book.operatorChooses = true;
        book.call("A", 1500, -10, 1 - SLOT, now);
        send();
        hear(us("A", "-05"));
        send();
        hear(us("A", "RR73"));
        expect("A", 5);
        send();
        hear(us("A", "RR73"));
        expect("A", 5);
    }

    private static void paused(String when) {
        QsoBook.Pick pick = pick();
        check(pick.isCq() && pick.idle && pick.choosing, "not waiting for a choice: " + when + ", " + pick.callsign() + " " + pick.step);
    }

    private static void lateFinalStillCounts() {
        for (String text : new String[]{"RR73", "RRR", "73"}) {
            awaitingFinal();
            for (int i = 0; i < 12; i++) { hear(busy("DX")); send(); }
            hear(us("DX", text));
            check(logged.equals(Arrays.asList("DX")), "late " + text + " logged " + logged);
            if (!text.equals("73")) { expect("DX", 5); send(); }
            for (int i = 0; i < 12; i++) { hear(busy("DX")); send(); }
            hear(us("DX", text));
            check(logged.size() == 1, "logged twice");
        }
    }

    // ---- random contacts ----

    /** A partner that follows the usual sequence, and what was really exchanged with it. */
    private static final class Partner {
        final String call;
        final boolean callsUs;
        int step, tries, finals;
        boolean quit;
        // The truth, as far as we could know it.
        boolean sentReport, heardReport, heardRReport, complete;
        long last;

        Partner(String call, boolean callsUs) {
            this.call = call;
            this.callsUs = callsUs;
            step = callsUs ? 1 : 0;
        }

        void hear(String text) {
            if (text == null) {
                if (step > 0 && ++tries > 6) quit = true;
                return;
            }
            tries = 0;
            if (text.equals("73")) quit = true;
            else if (text.equals("RR73")) step = 5;
            else if (text.startsWith("R")) step = 4;
            else if (text.matches("[+-]..")) step = 3;
            else step = 2;
        }

        Heard say() {
            if (quit) return null;
            switch (step) {
                case 0: return cq(call);
                case 1: return us(call, "JO62");
                case 2: return us(call, "-11");
                case 3: return us(call, "R-11");
                case 4: if (++finals > 1) quit = true; return us(call, "RR73");
                default: quit = true; return us(call, "73");
            }
        }

        /** After a long pause, a message from them or our grid starts a new contact. */
        private void touch(boolean mayRestart) {
            if (mayRestart && last > 0 && now - last > QsoBook.CONTACT_MS) sentReport = heardReport = heardRReport = false;
            last = now;
        }

        void weHeard(Heard h) {
            if (h.kind != Heard.Kind.US) return;
            touch(h.step < 4);
            if (h.step == 2 || h.step == 3) { heardReport = true; heardRReport = h.step == 3; }
            if (h.step >= 4 && sentReport && heardReport) complete = true;
        }

        void weSent(String text) {
            touch(text.equals("KO26"));
            if (Heard.report(text) != null) sentReport = true;
            if (text.equals("RR73") && sentReport && heardRReport) complete = true;
        }
    }

    /**
     * Lost messages in both directions, decodes that end after our slot began, slots we could not
     * send in, and an operator who keeps tapping. Every contact that was completed is logged once,
     * nothing else is, and the book always comes back to CQ.
     */
    private static void onAir() {
        int completed = 0;
        for (int seed = 0; seed < 60_000; seed++) {
            Random random = new Random(seed);
            fresh();
            double loss = random.nextInt(5) / 10.0, late = random.nextInt(3) / 10.0;
            boolean operator = random.nextInt(3) == 0;
            int limit = 1 + random.nextInt(5);
            book.stopAfterContact = random.nextBoolean();
            book.contest = random.nextInt(8) == 0;
            book.operatorChooses = book.contest || random.nextInt(4) == 0;
            if (book.contest) book.stopAfterContact = true;
            List<Partner> partners = new ArrayList<>();
            for (String call : new String[]{"DL1ABC", "K1ABC", "OH2XYZ", "SP5AAA"})
                if (partners.isEmpty() || random.nextBoolean()) partners.add(new Partner(call, random.nextBoolean()));
            Map<String, Integer> rows = new HashMap<>();
            QsoBook.Pick last = null;
            for (int cycle = 0; cycle < 60; cycle++) {
                boolean quiet = cycle >= 45;
                List<Heard> decode = new ArrayList<>();
                for (Partner partner : partners) {
                    Heard said = quiet ? null : partner.say();
                    if (said != null && random.nextDouble() >= loss) decode.add(said);
                }
                now = 1_000_000 + cycle * CYCLE + 14_600;
                boolean isLate = random.nextDouble() < late;
                if (!isLate) take(decode, partners, limit, rows);
                if (operator && !quiet && random.nextInt(5) == 0) tap(random, partners);
                now += 400;
                last = pick();
                check(last.isCq() || last.step >= 1 && last.step <= 5, "step " + last.step + ", seed " + seed);
                check(!book.operatorChooses || last.isCq() || last.repeat || last.station.picked || last.station.hunted || last.station.finished(),
                        "answered " + last.callsign() + " without being told to, seed " + seed);
                check(!book.contest || last.isCq() || last.repeat || last.station.picked && !last.station.hunted || last.station.finished(),
                        "called " + last.callsign() + " by itself in Contest mode, seed " + seed);
                check(!book.isFinishing() || last.idle || last.repeat || book.isGoingOn(),
                        "left a contact that is finishing by itself, seed " + seed);
                QsoBook.Pick again = pick();
                check(again.station == last.station && again.step == last.step, "choice changed by itself, seed " + seed);
                long since = book.event();
                String text = text(last);
                if (isLate) take(decode, partners, limit, rows);
                if (operator && !quiet && random.nextInt(12) == 0) tap(random, partners);
                now += 13_000;
                boolean sent = random.nextInt(12) != 0 && !last.idle;
                if (sent) {
                    for (Partner partner : partners) if (partner.call.equals(last.callsign())) partner.weSent(text);
                    if (book.sent(last, text, since, now - 13_000, now, null, 1500)) rows.merge(last.callsign(), 1, Integer::sum);
                }
                for (Partner partner : partners)
                    partner.hear(sent && partner.call.equals(last.callsign()) && random.nextDouble() >= loss ? text : null);
            }
            check(last.isCq(), "still calling " + last.callsign() + " in an empty band, seed " + seed);
            for (Partner partner : partners) {
                int count = rows.getOrDefault(partner.call, 0);
                check(count == (partner.complete ? 1 : 0), partner.call + (partner.complete ? " completed" : " not completed")
                        + " but logged " + count + " times, seed " + seed);
                if (partner.complete) completed++;
            }
        }
        check(completed > 50_000, "the simulation completed only " + completed + " contacts");
        System.out.println(completed + " simulated contacts logged once each");
    }

    private static void take(List<Heard> decode, List<Partner> partners, int limit, Map<String, Integer> rows) {
        for (Heard h : decode) for (Partner partner : partners) if (partner.call.equals(h.from)) partner.weHeard(h);
        for (QsoStation done : book.heard(decode, true, limit, now)) rows.merge(done.callsign, 1, Integer::sum);
        if (book.isOver() || book.abandoned() != null) book.stop();
        if (book.contest) return;
        Set<String> mayCall = new HashSet<>();
        for (Heard h : decode) if (h.kind == Heard.Kind.CQ && book.mayCall(h.from, now) && mayCall.add(h.from)) book.offer(h);
    }

    private static void tap(Random random, List<Partner> partners) {
        switch (random.nextInt(5)) {
            case 4: book.goOn(); break;
            case 0: book.callCq(true); break;
            case 1: book.stop(); break;
            default: book.call(partners.get(random.nextInt(partners.size())).call, 1500, -10, 0, now);
        }
    }
}
