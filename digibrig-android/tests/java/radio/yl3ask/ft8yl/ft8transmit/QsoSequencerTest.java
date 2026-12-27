package radio.yl3ask.ft8yl.ft8transmit;

import static radio.yl3ask.ft8yl.AppContext.preferences;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import android.media.AudioTrack;
import android.os.SystemClock;
import radio.yl3ask.ft8yl.connector.AudioDelivery;
import radio.yl3ask.ft8yl.connector.ConnectMode;
import radio.yl3ask.ft8yl.radio.RadioController;
import radio.yl3ask.ft8yl.Ft8DecodedMessage;
import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.RadioState;
import radio.yl3ask.ft8yl.SessionStatus.Stop;
import radio.yl3ask.ft8yl.timer.UtcTimer;
import radio.yl3ask.ft8yl.database.DatabaseOpr;
import radio.yl3ask.ft8yl.log.QSLRecord;

/**
 * Tests of the auto-sequencer: FT8TransmitSignal with the real QsoBook behind it.
 * Messages are decoded in slot 0 (utcTime 0); the transmitter uses slot 1.
 */
public final class QsoSequencerTest {
    private static final RadioState.Writer writer = RadioState.openSession();
    private static final String ME = "YL3ASK";
    private static final String DX = "DL1ABC";

    private static FT8TransmitSignal signal;
    private static final List<QSLRecord> logged = new ArrayList<>();

    public static void main(String[] args) throws Exception {
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> { error.printStackTrace(); System.exit(1); });
        java.io.File logs = java.nio.file.Files.createTempDirectory("ft8yl-txlog").toFile();
        TxLog.directory = logs;
        completionAcrossLinks();
        transmitLogLines();
        transmitLogAcrossOutcomes(logs);
        incompleteExchanges();
        networkDelivery();
        selectionDuringDecode();
        sessionIsolation();
        staleFinalAfterReselection();
        answeringACq();
        answeringACqEndingWithRrr();
        directSeventyThreeAfterReport();
        beingCalledWhileCqing();
        callerInQueueIsAnsweredAfterQso();
        autoFollowPicksAStrongerCq();
        callerReplacesUnansweredTarget();
        callerThatMovedOnIsLeft();
        busyStationIsCalledAgainWhenFree();
        channelChangeForgetsStations();
        manualCallContinuesTheContact();
        lateDecodeStillGetsItsSlot();
        silentStationIsDroppedAfterTheLimit();
        failListWithAutoFollow();
        twoCallersAnswerOurCq();
        silentStationKeepsBeingCalledWithoutALimit();
        repeatedRr73IsLoggedOnce();
        repeatFinalBeforeNewQso();
        finalRetryExpires();
        repeatsOfAFinishedContact();
        rr73IsSentOnce();
        repeatInterruptsAnUnansweredCallOnly();
        ownSlotIsIgnoredAndAnswersNeverAre();
        hiddenCallerIsNotQueued();
        followedStationEndingAnotherQsoGetsAFreshCall();
        priorityChangedAfterStartTakesEffect();
        localKeyIsCheckedAgainstItsSlot();
        draggedToneWinsUntilTheNextStation();
        slotWaitsForItsDecode();
        reportOnAirSurvivesATap();
        silenceCountsWithNothingDecoded();
        unusualMessages();
        nearFirstReachesFarStations();
        automationNeverRenewsTheWatchdog();
        watchdogStopsATransmission();
        stopReasonLastsUntilTxIsEnabled();
        oneFailureBeforeKeyingIsRetried();
        transmitStopsAfterEachContact();
        huntOnlyListens();
        operatorPicksWhomToAnswer();
        contestModeNeedsTheOperator();
        goingOnLetsARepeatGoFirst();
        System.out.println("QSO sequencer characterization passed");
        System.exit(0); // FT8TransmitSignal owns a non-daemon thread pool.
    }

    /**
     * The local PTT task keys only if, at that moment, transmit is on, the message is still the
     * one being sent, and it is our slot before the latest start (2.5 s for FT8).
     */
    private static void localKeyIsCheckedAgainstItsSlot() throws Exception {
        fresh();
        preferences().connectMode = ConnectMode.USB_CABLE;
        Ft8Message sending = rx(DX, ME, "-07", 0), other = rx(DX, ME, "RR73", 0);
        java.lang.reflect.Field current = FT8TransmitSignal.class.getDeclaredField("currentMessage");
        current.setAccessible(true);
        current.set(signal, sending);
        signal.sequential = 1;
        signal.setActivated(true);
        UtcTimer.now = 15_000 + 1_000;                 // our slot (odd), 1.0 s in
        check(signal.mayKey(sending), "may not key early in our slot");
        check(signal.msUntilLatestStart() == 1_500, "time to the latest start: " + signal.msUntilLatestStart());
        check(!signal.mayKey(other), "keyed for a message no longer being sent");
        UtcTimer.now = 15_000 + 2_600;                 // past the latest start
        check(!signal.mayKey(sending), "keyed after the latest start");
        check(signal.msUntilLatestStart() == 0, "latest start passed but time left");
        UtcTimer.now = 30_000 + 1_000;                 // the other station's slot
        check(!signal.mayKey(sending), "keyed in the other slot");
        // FT4 slots are 7.5 s with a 1.9 s latest start; the decision uses one reading of the mode.
        writer.mode(false, true);
        writer.mode(false, false);
        UtcTimer.now = 16_000;
        check(!signal.mayKey(sending), "keyed stale FT8 after a mode round trip");
        writer.mode(false, true);
        sending.transmitState = RadioState.current();
        UtcTimer.now = 7_500 + 1_000;                  // our FT4 slot (odd), 1.0 s in
        check(signal.mayKey(sending), "may not key early in our FT4 slot");
        check(signal.msUntilLatestStart() == 900, "FT4 time to the latest start: " + signal.msUntilLatestStart());
        UtcTimer.now = 7_500 + 1_950;                  // past the FT4 latest start, inside FT8's
        check(!signal.mayKey(sending), "keyed after the FT4 latest start");
        UtcTimer.now = 15_000 + 1_000;                 // an even FT4 slot: the other station's
        check(!signal.mayKey(sending), "keyed in the other FT4 slot");
        preferences().connectMode = ConnectMode.DIGIBRIG;
        UtcTimer.now = 7_500 + 1_000;
        check(signal.msUntilLatestStart() == 500, "Digibrig latest start: " + signal.msUntilLatestStart());
        preferences().connectMode = ConnectMode.USB_CABLE;
        writer.mode(false, false);
        UtcTimer.now = 15_000 + 1_000;
        signal.setActivated(false);
        check(!signal.mayKey(sending), "keyed after transmit was turned off");
        UtcTimer.now = 0;
    }

    /** We answer DL1ABC's CQ by hand; it sends a report, then RR73; we reply 73. */
    private static void answeringACq() throws Exception {
        fresh();
        signal.callToCallSign(DX, 0, true, -5, 1200);
        expect(1, DX, "DL1ABC YL3ASK KO26");

        parse(rx(ME, DX, "-10", -7));
        sent(3);
        expect(3, DX, "DL1ABC YL3ASK R-07");
        check(logged.isEmpty(), "logged before RR73");

        parse(rx(ME, DX, "RR73", -8));
        expect(5, DX, "DL1ABC YL3ASK 73");
        check(logged.size() == 1, "RR73 must log the QSO once, got " + logged.size());
        QSLRecord record = logged.get(0);
        check(DX.equals(record.getToCallsign()), "logged callsign " + record.getToCallsign());
        check(record.getReceivedReport() == -10, "received report " + record.getReceivedReport());
        check(record.getSendReport() == -7, "sent report " + record.getSendReport());
        check(GeneralVariables.checkQSLCallsign(DX), "QSO callsign not remembered");

        // Their 73 closes the contact; nobody else is waiting, so we go back to CQ.
        parse(rx(ME, DX, "73", -8));
        expect(6, "CQ", "CQ YL3ASK KO26");
        check(logged.size() == 1, "73 after RR73 logged again");
    }

    /**
     * With TX=RX on, a reply follows the station's frequency until the operator sets the tone;
     * that choice holds for the rest of the QSO, and the next station is followed again.
     */
    private static void draggedToneWinsUntilTheNextStation() throws Exception {
        fresh();
        preferences().synFrequency = true;
        signal.callToCallSign(DX, 0, true, -5, 1200);
        check(txTone() == 1200, "the reply should start on the station's frequency, got " + txTone());
        parse(rx(ME, DX, "-10", -7));
        check(txTone() == 1500, "the reply should follow the station, got " + txTone());
        signal.setBaseFrequency(1800);
        check(txTone() == 1800, "the dragged tone was not used, got " + txTone());
        parse(rx(ME, DX, "RR73", -8));
        check(txTone() == 1800, "following the station overrode the dragged tone, got " + txTone());
        signal.callToCallSign("OH2XYZ", 0, true, -5, 900);
        check(txTone() == 900, "the next station should be followed again, got " + txTone());
    }

    private static float txTone() throws Exception {
        return (Float) field("currentTxFrequency");
    }

    /** RRR is treated exactly like RR73. */
    private static void answeringACqEndingWithRrr() throws Exception {
        fresh();
        signal.callToCallSign(DX, 0, true, -5, 1200);
        parse(rx(ME, DX, "+03", -2));
        sent(3);
        expect(3, DX, "DL1ABC YL3ASK R-02");
        parse(rx(ME, DX, "RRR", -2));
        expect(5, DX, "DL1ABC YL3ASK 73");
        check(logged.size() == 1, "RRR must log the QSO");
        check(logged.get(0).getReceivedReport() == 3, "received report " + logged.get(0).getReceivedReport());
    }

    /** A bare 73 in answer to our R-report logs the QSO and returns to CQ at once. */
    private static void directSeventyThreeAfterReport() throws Exception {
        fresh();
        signal.callToCallSign(DX, 0, true, -5, 1200);
        parse(rx(ME, DX, "-10", -7));
        sent(3);
        parse(rx(ME, DX, "73", -7));
        expect(6, "CQ", "CQ YL3ASK KO26");
        check(logged.size() == 1, "73 must log the QSO, got " + logged.size());
    }

    /**
     * We call CQ and DL1ABC answers with its grid. Even with auto-follow off the caller is queued
     * and answered with a report; its R-report gets RR73; its 73 logs the QSO.
     */
    private static void beingCalledWhileCqing() throws Exception {
        fresh();
        signal.resetToCQ();
        expect(6, "CQ", "CQ YL3ASK KO26");

        parse(rx(ME, DX, "JO62", -12));
        expect(2, DX, "DL1ABC YL3ASK -12");
        check(signal.waitingCount() == 0, "answered caller left in the queue");
        check(signal.noReplyCount() == 0, "reply counter not reset");

        sent(2);
        parse(rx(ME, DX, "R-09", -11));
        expect(4, DX, "DL1ABC YL3ASK RR73");
        // Logging after our RR73 happens on transmit, not here.
        check(logged.isEmpty(), "logged on their R-report");

        parse(rx(ME, DX, "73", -11));
        expect(6, "CQ", "CQ YL3ASK KO26");
        check(logged.size() == 1, "their 73 must log the QSO, got " + logged.size());
        check(logged.get(0).getReceivedReport() == -9, "received report " + logged.get(0).getReceivedReport());
    }

    /** A second caller heard during a QSO is answered as soon as the QSO ends. */
    private static void callerInQueueIsAnsweredAfterQso() throws Exception {
        fresh();
        signal.callToCallSign(DX, 0, true, -5, 1200);
        parse(rx(ME, DX, "-10", -7), rx(ME, "OH2XYZ", "KP20", -15));
        sent(3);
        expect(3, DX, "DL1ABC YL3ASK R-07");
        check(signal.waitingCount() == 1, "second caller not queued");

        parse(rx(ME, DX, "73", -7));
        check(logged.size() == 1, "QSO not logged");
        expect(2, "OH2XYZ", "OH2XYZ YL3ASK -15");
        check(signal.waitingCount() == 0, "queued caller not removed");
    }

    /** With auto-follow on, CQ picks the best-scoring CQ heard and calls it with our grid. */
    private static void autoFollowPicksAStrongerCq() throws Exception {
        fresh();
        preferences().autoFollowCQ = true;
        signal.resetToCQ();
        parse(rx("CQ", "SP5AAA", "KO02", 5), rx("CQ", "OH2XYZ", "KO02", -20));
        expect(1, "SP5AAA", "SP5AAA YL3ASK KO26");
    }

    /** A target that never answered our first call loses out to someone calling us. */
    private static void callerReplacesUnansweredTarget() throws Exception {
        fresh();
        signal.callToCallSign(DX, 0, true, -5, 1200);
        parse(rx(ME, "OH2XYZ", "KP20", -15));
        expect(1, DX, "DL1ABC YL3ASK KO26"); // the operator's choice is called at least once
        sent(1);
        expect(2, "OH2XYZ", "OH2XYZ YL3ASK -15");
    }

    /** We are sending a caller its report when it calls someone else or CQ: take the next caller. */
    private static void callerThatMovedOnIsLeft() throws Exception {
        for (Ft8Message moved : new Ft8Message[]{rx("9K2HN", DX, "JO62", 0), rx("CQ", DX, "JO62", 0)}) {
            fresh();
            preferences().noReplyLimit = 4;
            signal.resetToCQ();
            parse(rx(ME, DX, "JO62", -8));
            sent(2);
            parse(rx(ME, DX, "JO62", 0), rx(ME, "OH2XYZ", "KP20", -16));
            expect(2, DX, "DL1ABC YL3ASK +00");
            parse(moved, rx(ME, "OH2XYZ", "KP20", -13));
            expect(2, "OH2XYZ", "OH2XYZ YL3ASK -13");
            check(!signal.hasFailed(DX), "station that moved on marked as failed");
        }
        // Nobody waiting: back to CQ. If it calls us again it is answered.
        fresh();
        signal.resetToCQ();
        parse(rx(ME, DX, "JO62", -8));
        parse(rx("9K2HN", DX, "JO62", 0));
        expect(6, "CQ", "CQ YL3ASK KO26");
        parse(rx(ME, DX, "JO62", -5));
        expect(2, DX, "DL1ABC YL3ASK -05");

        // A hidden address may still be us.
        parse(rx("<...>", DX, "JO62", -5));
        expect(2, DX, "DL1ABC YL3ASK -05");
        // Ending an earlier contact is not moving on.
        parse(rx("9K2HN", DX, "73", -5));
        expect(2, DX, "DL1ABC YL3ASK -05");
    }

    /** A station we call that works someone else is left alone until it is free, then called again. */
    private static void busyStationIsCalledAgainWhenFree() throws Exception {
        for (Ft8Message free : new Ft8Message[]{rx("9K2HN", DX, "RR73", -3), rx("9K2HN", DX, "73", -3),
                rx("CQ", DX, "JO62", -3)}) {
            fresh();
            preferences().noReplyLimit = 4;
            signal.callToCallSign(DX, 0, true, -5, 1200);
            parse(rx("9K2HN", DX, "-10", 0));
            expect(6, "CQ", "CQ YL3ASK KO26");
            check(!signal.hasFailed(DX), "busy station marked as failed");
            parse(rx("9K2HN", DX, "RRR", 0)); // a plain RRR still waits for their 73
            parse(rx("CQ", "K1ABC", "FN31", 0));
            expect(6, "CQ", "CQ YL3ASK KO26");
            parse(free);
            expect(1, DX, "DL1ABC YL3ASK KO26");
        }

        // Meanwhile Hunt calls another station; the first one is called again as soon as it is free.
        fresh();
        preferences().autoFollowCQ = true;
        signal.callToCallSign(DX, 0, true, -5, 1200);
        parse(rx("9K2HN", DX, "-10", 0), rx("CQ", "K1ABC", "FN31", -10));
        expect(1, "K1ABC", "K1ABC YL3ASK KO26");
        parse(rx("9K2HN", DX, "RR73", 0));
        expect(1, DX, "DL1ABC YL3ASK KO26");
        // K1ABC was put aside for it, and is next once DX is busy again.
        parse(rx("LZ3TB", DX, "-10", 0));
        expect(1, "K1ABC", "K1ABC YL3ASK KO26");
        // An answer is never interrupted for a station that becomes free.
        parse(rx(ME, "K1ABC", "-04", -3), rx("LZ3TB", DX, "RR73", 0));
        expect(3, "K1ABC", "K1ABC YL3ASK R-03");
        parse(rx(ME, "K1ABC", "RR73", -3));
        finishTo("K1ABC", 5);
        // Hunt started that contact, so the operator starts the next one, also with DX.
        parse(rx("CQ", "SP5AAA", "KO02", 5));
        check(pick().idle && pick().callsign().equals("K1ABC"), "went on after a contact Hunt started");

        // Callers go first, and the station we were calling is picked up after them.
        fresh();
        signal.callToCallSign(DX, 0, true, -5, 1200);
        sent(1);
        parse(rx(ME, "OH2XYZ", "KP20", -15));
        expect(2, "OH2XYZ", "OH2XYZ YL3ASK -15");
        parse(rx("CQ", "OH2XYZ", "KP20", -15));
        expect(1, DX, "DL1ABC YL3ASK KO26");

        // Several exchanges at once: such a station takes callers at any time.
        parse(rx("9K2HN", DX, "-10", 0), rx("LZ3TB", DX, "R-10", 0));
        expect(1, DX, "DL1ABC YL3ASK KO26");

        // Choosing CQ, stopping or hiding the station forgets it, and so does not hearing it for long.
        for (String change : new String[]{"cq", "stop", "hide", "expired"}) {
            fresh();
            UtcTimer.now = 0;
            signal.setActivated(true);
            signal.callToCallSign(DX, 0, true, -5, 1200);
            parse(rx("9K2HN", DX, "-10", 0));
            if ("cq".equals(change)) signal.resetToCQ();
            if ("stop".equals(change)) signal.setActivated(false);
            if ("hide".equals(change)) signal.hideCallsign(DX);
            if ("expired".equals(change)) UtcTimer.now = QsoBook.FORGET_MS + 1;
            parse(rx("CQ", DX, "JO62", 0));
            expect(6, "CQ", "CQ YL3ASK KO26");
            signal.setActivated(false);
            UtcTimer.now = 0;
            GeneralVariables.clearHiddenCallsigns();
        }
    }

    /** The target and everyone waiting were heard on the old band, mode or slot. */
    private static void channelChangeForgetsStations() throws Exception {
        long dial = RadioState.current().band;
        int initial = preferences().connectMode;
        for (String change : new String[]{"band", "late band", "decode", "mode", "slot", "tap"}) {
            fresh();
            preferences().connectMode = ConnectMode.USB_CABLE;
            signal.setActivated(true);
            signal.callToCallSign("K1ABC", 0, true, -5, 1200);
            parse(rx("9K2HN", "K1ABC", "-10", 0));
            signal.callToCallSign(DX, 0, true, -5, 1200);
            parse(rx(ME, DX, "-10", -7), rx(ME, "OH2XYZ", "KP20", -15));
            expect(3, DX, "DL1ABC YL3ASK R-07");
            check(signal.waitingCount() == 1, "waiting caller fixture");
            if (change.contains("band") || "decode".equals(change)) writer.tune(dial + 3_000_000);
            if ("band".equals(change)) signal.followRadio();
            if ("late band".equals(change)) signal.runSlot(RadioState.current()); // before anyone told us
            if ("mode".equals(change)) {
                writer.mode(false, true);
                signal.resumeCalling();
            }
            if ("slot".equals(change)) signal.selectSlot(1 - signal.sequential);
            if ("tap".equals(change)) {
                signal.callToCallSign("SP5AAA", signal.sequential, true, -5, 1200);
                expect(1, "SP5AAA", "SP5AAA YL3ASK KO26");
                signal.resetToCQ();
            }
            if (!"decode".equals(change)) expect(6, "CQ", "CQ YL3ASK KO26");
            Ft8Message heard = rx("CQ", "K1ABC", "FN31", 0);
            if (signal.sequential == 0) heard.utcTime = 15000;
            if ("mode".equals(change)) heard.signalFormat = radio.yl3ask.ft8yl.FT8Common.FT4_MODE;
            parse(heard);
            expect(6, "CQ", "CQ YL3ASK KO26");
            check(signal.waitingCount() == 0, change + " kept a caller");
            signal.setActivated(false);
            writer.mode(false, false);
            writer.tune(dial);
        }
        preferences().connectMode = initial;
        // The same slot again keeps them.
        fresh();
        signal.callToCallSign(DX, 0, true, -5, 1200);
        parse(rx(ME, DX, "-10", -7), rx(ME, "OH2XYZ", "KP20", -15));
        signal.selectSlot(signal.sequential);
        expect(2, "OH2XYZ", "OH2XYZ YL3ASK -15");
    }

    /** Calling a station by hand goes on from what it last sent us, with the reports kept for the log. */
    private static void manualCallContinuesTheContact() throws Exception {
        String[][] steps = {{"JO62", "2", "-12"}, {"-10", "3", "R-12"}, {"R-10", "4", "RR73"},
                {"RRR", "5", "73"}, {"RR73", "5", "73"}, {"73", "1", "KO26"}};
        for (String[] step : steps) {
            fresh();
            signal.remember(new ArrayList<>(Arrays.asList(rx(ME, DX, step[0], -12)))); // TX is off
            signal.callToCallSign(DX, 0, true, -12, 1200);
            expect(Integer.parseInt(step[1]), DX, "DL1ABC YL3ASK " + step[2]);
        }

        // Dropped by mistake after the reports: RR73 completes the same contact, logged once.
        fresh();
        signal.setActivated(true);
        signal.resetToCQ();
        parse(rx(ME, DX, "JO62", -12));
        sent(2);
        signal.setActivated(false);
        signal.setActivated(true);
        signal.selectStation("K1ABC");
        parse(rx(ME, DX, "R-09", -11));
        signal.callToCallSign(DX, 0, true, -11, 1200);
        expect(4, DX, "DL1ABC YL3ASK RR73");
        sent(4);
        check(logged.size() == 1 && logged.get(0).getSendReport() == -12
                && logged.get(0).getReceivedReport() == -9, "resumed contact not logged with its reports");
        signal.callToCallSign(DX, 0, true, -11, 1200);
        sent(4);
        check(logged.size() == 1, "resumed contact logged twice");

        // A wrong slot does not lose it. CQ, another contact, another band or time does.
        for (String change : new String[]{"slot", "cq", "other", "band", "late"}) {
            fresh();
            UtcTimer.now = 1;
            long dial = RadioState.current().band;
            parse(rx(ME, DX, "-10", -7));
            if ("slot".equals(change)) signal.selectSlot(1 - signal.sequential);
            if ("cq".equals(change)) parse(rx("CQ", DX, "JO62", -7));
            if ("other".equals(change)) parse(rx("9K2HN", DX, "-10", -7));
            if ("band".equals(change)) writer.tune(dial + 3_000_000);
            if ("late".equals(change)) UtcTimer.now = QsoBook.CONTACT_MS + 2;
            signal.callToCallSign(DX, 0, true, -7, 1200);
            if ("slot".equals(change)) expect(3, DX, "DL1ABC YL3ASK R-07");
            else expect(1, DX, "DL1ABC YL3ASK KO26");
            writer.tune(dial);
            UtcTimer.now = 0;
        }
        signal.setActivated(false);
    }

    /** Our slot starts before the decode is done: the answer in it is what goes out, in every link. */
    private static void slotWaitsForItsDecode() throws Exception {
        int initial = preferences().connectMode;
        for (int link : new int[]{ConnectMode.USB_CABLE, ConnectMode.DIGIBRIG}) {
            preferences().connectMode = link;
            fresh();
            signal.setActivated(true);
            signal.callToCallSign(DX, 0, true, -5, 1200);
            sent(1);
            scenario = TransmitLink.Outcome.SENT;
            UtcTimer.now = 15_000 - 40;
            signal.decoding(0);
            FutureTask<TransmitLink.Outcome> slot = new FutureTask<>(() -> signal.runSlot(RadioState.current()));
            new Thread(slot).start();
            Thread.sleep(100);
            check(!slot.isDone(), "the slot did not wait for its decode");
            parse(rx(ME, DX, "-10", -7));
            if (link != ConnectMode.DIGIBRIG) finishAudio(slot);
            check(slot.get(5, TimeUnit.SECONDS) == TransmitLink.Outcome.SENT, "late answer not sent");
            check(signal.getCurrentMessage().getMessageText().equals("DL1ABC YL3ASK R-07"),
                    "sent " + signal.getCurrentMessage().getMessageText());

            // A decode that never ends costs no more than the wait; stopping ends it at once.
            signal.decoding(0);
            long started = System.nanoTime();
            slot = new FutureTask<>(() -> signal.runSlot(RadioState.current()));
            new Thread(slot).start();
            Thread.sleep(100);
            signal.setActivated(false);
            check(slot.get(5, TimeUnit.SECONDS) == TransmitLink.Outcome.CANCELLED
                    && System.nanoTime() - started < 700_000_000L, "stop waited for the decode");
            signal.setActivated(true);
            started = System.nanoTime();
            slot = new FutureTask<>(() -> signal.runSlot(RadioState.current()));
            new Thread(slot).start();
            if (link != ConnectMode.DIGIBRIG) finishAudio(slot);
            check(slot.get(5, TimeUnit.SECONDS) == TransmitLink.Outcome.SENT, "missing decode stopped the slot");
            check(System.nanoTime() - started >= 700_000_000L, "the slot did not wait");
            signal.setActivated(false);
            scenario = null;
            UtcTimer.now = 0;
        }
        preferences().connectMode = initial;
    }

    private static void finishAudio(FutureTask<?> slot) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
        AudioTrack.latest = null;
        while (!slot.isDone() && System.nanoTime() < deadline) {
            AudioTrack track = AudioTrack.latest;
            if (track != null) track.finish();
            Thread.sleep(5);
        }
    }

    /** The operator taps the station again while our report is on air: RR73 still completes the contact. */
    private static void reportOnAirSurvivesATap() throws Exception {
        fresh();
        signal.callToCallSign(DX, 0, true, -5, 1200);
        sent(1);
        parse(rx(ME, DX, "-10", -7));
        Ft8Message report = command(3);
        QsoBook.Pick onAir = pick();
        long since = book().event();
        signal.callToCallSign("OH2XYZ", 0, true, -5, 1200);
        delivered(report, onAir, since);
        expect(1, "OH2XYZ", "OH2XYZ YL3ASK KO26");
        signal.setActivated(true);
        signal.setActivated(false);
        signal.remember(Arrays.asList(rx(ME, DX, "RR73", -7))); // also with TX off
        check(logged.size() == 1 && logged.get(0).getSendReport() == -7, "RR73 after a tap not logged");
    }

    private static void silenceCountsWithNothingDecoded() throws Exception {
        fresh();
        preferences().noReplyLimit = 2;
        signal.callToCallSign(DX, 0, true, -5, 1200);
        for (int i = 0; i < 2; i++) {
            sent(1);
            parse();
        }
        expect(6, "CQ", "CQ YL3ASK KO26");
    }

    private static void unusualMessages() throws Exception {
        fresh();
        preferences().autoFollowCQ = true;
        signal.resetToCQ();
        // A callsign that starts with CQ is a station, and its contact is not a call for anyone.
        parse(rx("CQ7ABC", DX, "-10", 5), rx(ME, "<...>", "-10", 5), rx(ME, "K1ABC", "R JO62", 5));
        expect(6, "CQ", "CQ YL3ASK KO26");
        signal.callToCallSign("CQ7ABC", 0, true, -5, 1200);
        sent(1);
        parse(rx(ME, "CQ7ABC", "-10", -7));
        sent(3);
        parse(rx(ME, "CQ7ABC", "RR73", -7));
        check(logged.size() == 1, "CQ7ABC not logged");
        check(command(5).getCallsignTo().equals("CQ7ABC"), "addressee " + command(5).getCallsignTo());
        // A hashed compound call is worked under its plain name.
        fresh();
        parse(rx(ME, "<PJ4/K1ABC>", "-10", -7));
        expect(3, "PJ4/K1ABC", "PJ4/K1ABC YL3ASK R-07");
        Ft8Message picked = rx(ME, DX, "-10", -7); // an answer picked from the list, TX off when it came
        signal.replyTo(picked);
        expect(3, DX, "DL1ABC YL3ASK R-07");
    }

    private static void nearFirstReachesFarStations() throws Exception {
        fresh();
        preferences().autoFollowCQ = true;
        preferences().autoFollowCQOrder = 2;
        try {
            signal.resetToCQ();
            parse(rx("CQ", "W1AW", "FN31", 5), rx("CQ", "EA7XYZ", "IM76", -15));
            expect(1, "EA7XYZ", "EA7XYZ YL3ASK KO26");
        } finally {
            preferences().autoFollowCQOrder = 0;
        }
    }

    /** CQs sent and contacts worked one after another keep TX busy, but the operator did none of it. */
    private static void automationNeverRenewsTheWatchdog() throws Exception {
        for (boolean worked : new boolean[]{false, true}) {
            fresh();
            preferences().autoFollowCQ = true;
            signal.setActivated(true);
            long deadline = signal.watchdog.deadline();
            int stops = signal.mutableIsActivated.posts, contacts = 0;
            for (int slot = 0; SystemClock.now + 30_000 < deadline; slot++, SystemClock.now += 30_000) {
                if (!worked) {
                    parse();
                    sent(6);
                    continue;
                }
                String station = "SP" + slot + "ABC";
                parse(rx(ME, station, "JO62", -8));
                sent(2);
                parse(rx(ME, station, "R-09", -8));
                sent(4);
                contacts++;
            }
            check(logged.size() == contacts && (!worked || contacts > 3), "worked " + logged.size());
            check(signal.isActivated() && signal.watchdog.deadline() == deadline, "automation moved the deadline");
            UtcTimer.now += 86_400_000; // a clock correction, either way, is not time passed
            signal.checkWatchdog();
            UtcTimer.now -= 2 * 86_400_000L;
            signal.checkWatchdog();
            check(signal.isActivated() && signal.watchdog.deadline() == deadline, "a clock correction moved the deadline");
            UtcTimer.now = 0;
            signal.callToCallSign(DX, 0, true, -5, 1200);
            sent(1);
            parse(rx(ME, DX, "-10", -7));
            sent(3);
            SystemClock.now = deadline;
            for (int i = 0; i < 3; i++) signal.checkWatchdog();
            check(!signal.isActivated() && signal.watchdog.hasExpired(), "TX outlived the watchdog");
            check(signal.mutableIsActivated.posts == stops + 1, "stopped " + (signal.mutableIsActivated.posts - stops) + " times");

            // Receiving goes on: a final that arrives now still completes its contact, and TX stays off.
            signal.remember(Arrays.asList(rx(ME, DX, "RR73", -7)));
            check(logged.size() == contacts + 1, "a contact heard after the expiration was not logged");
            check(!signal.isActivated(), "a decode turned TX back on");
            FT8TransmitSignal old = signal;
            fresh();
            check(!signal.isActivated() && !signal.watchdog.hasExpired() && old != signal, "a new session started with TX on");
        }
    }

    /** Expiring on air stops the audio and releases PTT once; a queued key is refused at the deadline itself. */
    private static void watchdogStopsATransmission() throws Exception {
        int initial = preferences().connectMode;
        for (int link : new int[]{ConnectMode.USB_CABLE, ConnectMode.NETWORK}) {
            preferences().connectMode = link;
            fresh();
            UtcTimer.now = 15_000;
            signal.setActivated(true);
            releases = 0;
            AudioTrack.onPlay = () -> { }; // audio that is still playing
            int stops = signal.mutableIsActivated.posts;
            FutureTask<TransmitLink.Outcome> slot = new FutureTask<>(() -> signal.runSlot(RadioState.current()));
            new Thread(slot).start();
            long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (!signal.isTransmitting()) {
                check(System.nanoTime() < limit, "transmission did not start");
                Thread.sleep(1);
            }
            Thread.sleep(700); // past the PTT delay, with audio going out
            check(!slot.isDone(), "link " + link + " ended by itself: " + (slot.isDone() ? slot.get() : ""));
            Ft8Message sending = signal.getCurrentMessage();
            UtcTimer.now = 15_500;
            check(signal.mayKey(sending), "may not key before the deadline");
            SystemClock.now = signal.watchdog.deadline();
            check(!signal.mayKey(sending), "keyed at the deadline");
            // Nobody calls checkWatchdog here: the watchdog's own timer does, without a slot timer.
            check(slot.get(3, TimeUnit.SECONDS) == TransmitLink.Outcome.CANCELLED, "transmission not cancelled");
            while (!signal.watchdog.hasExpired() || signal.mutableIsActivated.posts == stops) {
                check(System.nanoTime() < limit, "the timer did not stop TX");
                Thread.sleep(1);
            }
            Thread.sleep(50);
            AudioTrack.onPlay = null;
            check(releases == 1, "PTT released " + releases + " times");
            check(signal.mutableIsActivated.posts == stops + 1, "TX stopped more than once");
            check(signal.runSlot(RadioState.current()) == TransmitLink.Outcome.CANCELLED, "a queued slot was sent");
            UtcTimer.now = 0;
        }
        preferences().connectMode = initial;
    }

    /** The app says why it turned TX off, until the operator turns it on. Their own Stop needs no reason. */
    private static void stopReasonLastsUntilTxIsEnabled() throws Exception {
        fresh();
        signal.setActivated(true);
        signal.setActivated(false);
        check(signal.stopped() == Stop.NONE, "the operator's stop got a reason: " + signal.stopped());
        signal.stopFor(Stop.LINK, null);
        check(signal.stopped() == Stop.NONE, "a lost link stopped a transmitter that was off");

        signal.setActivated(true);
        SystemClock.now = signal.watchdog.deadline();
        signal.checkWatchdog();
        check(signal.stopped() == Stop.TIME && !signal.isActivated(), "watchdog: " + signal.stopped());
        signal.setActivated(false);
        check(signal.stopped() == Stop.TIME, "another stop erased the reason");
        signal.setActivated(true);
        check(signal.stopped() == Stop.NONE, "enabling TX kept the old reason");

        signal.watchdog.setLocked(true);
        SystemClock.now = signal.watchdog.deadline();
        signal.checkWatchdog();
        check(signal.stopped() == Stop.LOCKED, "locked: " + signal.stopped());
        signal.watchdog.setLocked(false);

        // Sending fails a moment before the link is known to be lost: the link is the reason.
        signal.setActivated(true);
        signal.stopFor(Stop.ERROR, "closed");
        check(signal.stopped() == Stop.ERROR && "closed".equals(signal.stopDetail()) && !signal.isActivated(), "error");
        signal.stopFor(Stop.LINK, null);
        check(signal.stopped() == Stop.LINK, "the lost link is not the reason: " + signal.stopped());
        signal.setActivated(true);
        signal.stopFor(Stop.ERROR, "PTT refused");
        SystemClock.now += 60_000;
        signal.stopFor(Stop.LINK, null);
        check(signal.stopped() == Stop.ERROR, "a later loss replaced the reason");
        SystemClock.now = 0;
    }

    /** The operator starts each contact: TX goes off when one is done, and only then. */
    private static void transmitStopsAfterEachContact() throws Exception {
        for (boolean stops : new boolean[]{true, false}) {
            // We called: their RR73 still gets our 73.
            contact(stops);
            signal.callToCallSign(DX, 0, true, -5, 1200);
            sent(1);
            parse(rx(ME, DX, "-10", -7));
            sent(3);
            parse(rx(ME, DX, "RR73", -7));
            check(signal.isActivated(), "off before the 73");
            sent(5);
            done(stops, "our 73");

            // They called, and someone else is waiting: the operator decides about that one.
            contact(stops);
            signal.resetToCQ();
            parse(rx(ME, DX, "JO62", -7));
            sent(2);
            parse(rx(ME, DX, "R-10", -7), rx(ME, "K1ABC", "FN31", -7));
            sent(4);
            done(stops, "our RR73");
            if (!stops) expect(2, "K1ABC", "K1ABC YL3ASK -07");

            // Their 73 needs no answer.
            contact(stops);
            signal.callToCallSign(DX, 0, true, -5, 1200);
            parse(rx(ME, DX, "-10", -7));
            sent(3);
            parse(rx(ME, DX, "73", -7));
            check(signal.isActivated() != stops, "their 73 needs no wait: " + signal.stopped());
        }

        // Each way in which it shows that it needs nothing more.
        for (Ft8Message next : new Ft8Message[]{rx(ME, DX, "73", -7), rx("CQ", DX, "JO62", -7), rx("K1ABC", DX, "-10", -7)}) {
            awaitingRepeat();
            parse(next);
            check(!signal.isActivated() && signal.stopped() == Stop.DONE, "still on after " + next.getMessageText());
        }

        // The operator goes on without waiting.
        awaitingRepeat();
        signal.callToCallSign("K1ABC", 0, true, -5, 1200);
        parse(rx("CQ", "SP5AAA", "KO02", 0));
        parse(rx("CQ", "SP5AAA", "KO02", 0));
        check(signal.isActivated(), "the operator's new call was stopped");
        expect(1, "K1ABC", "K1ABC YL3ASK KO26");

        // Going on is for stations that call us or that the operator picked. A contact Hunt started is the last one.
        contact(false);
        preferences().autoFollowCQ = true;
        parse(rx("CQ", DX, "JO62", -7));
        sent(1);
        parse(rx(ME, DX, "-10", -7));
        sent(3);
        parse(rx(ME, DX, "RR73", -7), rx(ME, "K1ABC", "FN31", -7));
        sent(5);
        done(true, "the 73 of a contact Hunt started");

        // The operator picked the station that Hunt was calling: it is theirs, and TX goes on.
        contact(false);
        preferences().autoFollowCQ = true;
        parse(rx("CQ", DX, "JO62", -7));
        sent(1);
        signal.callToCallSign(DX, 0, true, -7, 1200);
        parse(rx(ME, DX, "-10", -7));
        sent(3);
        parse(rx(ME, DX, "RR73", -7));
        sent(5);
        done(false, "the 73 of a contact the operator picked");

        // Hunt called it in vain. Later it calls us: an answer, and TX goes on.
        contact(false);
        preferences().autoFollowCQ = true;
        preferences().noReplyLimit = 1;
        parse(rx("CQ", DX, "JO62", -7));
        sent(1);
        parse();
        parse(rx(ME, DX, "JO62", -7));
        sent(2);
        parse(rx(ME, DX, "R-10", -7));
        sent(4);
        done(false, "the RR73 to a station that called us");

        // It asks again after TX went off, and the operator turns TX on.
        awaitingRepeat();
        parse();
        parse();
        for (long now : new long[]{0, 15_000}) { // whichever slot it is, Enable TX goes to who asks
            signal.remember(Arrays.asList(rx(ME, DX, "RR73", -7)));
            UtcTimer.now = now;
            enable();
            UtcTimer.now = 0;
            expect(5, DX, "DL1ABC YL3ASK 73");
            sent(5);
            parse();
            parse();
        }
        check(logged.size() == 1, "logged again");
        signal.remember(Arrays.asList(rx(ME, "K1ABC", "FN31", -7)));
        enable();
        expect(2, "K1ABC", "K1ABC YL3ASK -07");

        // No answer is not a contact.
        contact(true);
        preferences().noReplyLimit = 1;
        signal.callToCallSign(DX, 0, true, -5, 1200);
        sent(1);
        parse(rx("CQ", "K1ABC", "FN31", 0));
        expect(6, "CQ", "CQ YL3ASK KO26");
        check(signal.isActivated(), "off without a contact");
        signal.setActivated(false);
    }

    /** Hunt sends nothing until a station calls CQ, in whichever slot. */
    private static void huntOnlyListens() throws Exception {
        for (int theirs : new int[]{0, 1}) {
            listening();
            signal.selectSlot(1);
            silent("nobody heard");
            hearIn(theirs, rx("K1ABC", DX, "-10", -7));
            silent("a station that is busy");
            hearIn(theirs, rx("CQ", DX, "JO62", -7));
            check(signal.sequential == 1 - theirs, "their slot " + theirs + ", ours " + signal.sequential);
            expect(1, DX, "DL1ABC YL3ASK KO26");
            sent(1);
            // Its slot is kept while we work it.
            hearIn(1 - theirs, rx("CQ", "K1ABC", "FN31", 0));
            check(signal.sequential == 1 - theirs && pick().callsign().equals(DX), "left it for another CQ");
        }

        // Its CQ is decoded only after our slot began: still answered in that slot.
        listening();
        signal.selectSlot(0);
        signal.decoding(0);
        UtcTimer.now = 15_000;
        Thread late = new Thread(() -> {
            try { Thread.sleep(150); } catch (InterruptedException ignored) { return; }
            hearIn(0, rx("CQ", DX, "JO62", -7));
        });
        late.start();
        check(signal.runSlot(RadioState.current()) == TransmitLink.Outcome.SENT, "a late CQ missed its slot");
        late.join();
        check(pick().callsign().equals(DX) && pick().station.sentStep == 1, "the late CQ was not answered");

        // No answer: silent again, not CQ.
        listening();
        preferences().noReplyLimit = 1;
        hearIn(0, rx("CQ", DX, "JO62", -7));
        sent(1);
        hearIn(0);
        silent("no answer");

        // Someone calls us, in either slot.
        for (int theirs : new int[]{0, 1}) {
            listening();
            signal.selectSlot(1);
            hearIn(theirs, rx(ME, DX, "JO62", -7));
            check(signal.sequential == 1 - theirs, "a caller in slot " + theirs + " was not heard");
            expect(2, DX, "DL1ABC YL3ASK -07");
        }

        // The CQ button still sends one, then Hunt listens on.
        listening();
        signal.selectCQ();
        check(pick().isCq() && !pick().idle, "the operator's CQ was not sent");
        sent(6);
        silent("after one CQ");

        // It is only Hunt that is silent, and only when asked to be.
        listening();
        preferences().autoFollowCQ = false;
        parse(rx("K1ABC", DX, "-10", -7));
        check(!pick().idle, "silent with Hunt off");
        listening();
        preferences().huntCallsCq = true;
        parse(rx("K1ABC", DX, "-10", -7));
        check(!pick().idle, "silent although it may call CQ");
        signal.setActivated(false);
        UtcTimer.now = 0;
    }

    private static void listening() {
        fresh();
        preferences().autoFollowCQ = true;
        preferences().huntCallsCq = false;
        signal.setActivated(true);
        signal.resetToCQ();
    }

    private static void silent(String when) throws Exception {
        check(pick().isCq() && pick().idle, "not silent: " + when + ", " + pick().callsign() + " " + pick().step);
        long before = UtcTimer.now;
        UtcTimer.now = signal.sequential * 15_000L;
        check(signal.runSlot(RadioState.current()) == TransmitLink.Outcome.CANCELLED, "sent something: " + when);
        UtcTimer.now = before;
    }

    private static void hearIn(int slot, Ft8Message... messages) {
        for (Ft8Message message : messages) message.utcTime = slot * 15_000L;
        signal.parseMessages(slot * 15_000L, Arrays.asList(messages), preferences(), RadioState.current());
    }

    /** Call 1st off: CQ pauses while someone calls, and nothing goes out until the operator picks. */
    private static void operatorPicksWhomToAnswer() throws Exception {
        fresh();
        preferences().callFirst = false;
        signal.setActivated(true);
        signal.resetToCQ();
        play(6, TransmitLink.Outcome.SENT);
        parse(rx(ME, DX, "JO62", -7), rx(ME, "K1ABC", "FN31", -12));
        check(signal.isChoosing() && !signal.isListening(), "CQ did not pause");
        List<Caller> callers = signal.mutableCallers.getValue();
        check(callers.size() == 2 && callers.get(0).callsign.equals(DX) && callers.get(1).snr == -12, "callers: " + callers);
        UtcTimer.now = signal.sequential * 15_000L;
        check(signal.runSlot(RadioState.current()) == TransmitLink.Outcome.CANCELLED, "sent something before the choice");
        UtcTimer.now = 0;
        signal.selectStation("K1ABC");
        expect(2, "K1ABC", "K1ABC YL3ASK -12");
        check(!signal.isChoosing() && signal.mutableCallers.getValue().size() == 1, "after the pick: " + signal.mutableCallers.getValue());
        sent(2);

        // They have gone: CQ goes on by itself.
        fresh();
        preferences().callFirst = false;
        signal.setActivated(true);
        signal.resetToCQ();
        parse(rx(ME, DX, "JO62", -7));
        check(signal.isChoosing(), "no choice");
        UtcTimer.now = QsoBook.CALLER_MS + 15_000;
        signal.parseMessages(UtcTimer.now, new ArrayList<>(), preferences(), RadioState.current());
        check(!signal.isChoosing() && !pick().idle && signal.mutableCallers.getValue().isEmpty(), "CQ did not go on");
        UtcTimer.now = 0;

        // They call while TX is off. Enabling it keeps them and the slot in which they are heard.
        fresh();
        preferences().callFirst = false;
        signal.selectSlot(1);
        signal.remember(Arrays.asList(rx(ME, DX, "JO62", -7)));
        check(signal.mutableCallers.getValue().size() == 1, "not listed with TX off");
        for (long now : new long[]{0, 15_000}) {
            UtcTimer.now = now;
            enable();
            check(signal.isChoosing() && signal.sequential == 1, "enabling TX lost the caller");
            signal.setActivated(false);
        }
        UtcTimer.now = QsoBook.CALLER_MS + 15_000;
        signal.remember(new ArrayList<>());
        check(!signal.isChoosing() && signal.mutableCallers.getValue().isEmpty(), "gone callers still shown with TX off");
        UtcTimer.now = 0;

        // With Call 1st on there is nothing to pick.
        fresh();
        signal.setActivated(true);
        signal.resetToCQ();
        parse(rx(ME, DX, "JO62", -7), rx(ME, "K1ABC", "FN31", -12));
        expect(2, DX, "DL1ABC YL3ASK -07");
        check(signal.mutableCallers.getValue().isEmpty(), "asks although Call 1st is on");
        signal.setActivated(false);
    }

    /** The everyday settings stay as they are, but Contest mode goes by its own. */
    private static void contest() {
        fresh();
        preferences().contestMode = true;
        preferences().autoFollowCQ = true;
        preferences().huntCallsCq = true;
        preferences().callFirst = true;
        preferences().stopAfterContact = false;
        preferences().noReplyLimit = 2;
        signal.setActivated(true);
        signal.resetToCQ();
    }

    private static void contestModeNeedsTheOperator() throws Exception {
        // Nobody is hunted: CQ is repeated.
        contest();
        for (int i = 0; i < 3; i++) {
            play(6, TransmitLink.Outcome.SENT);
            parse(rx("CQ", DX, "JO62", -7));
            check(pick().isCq() && !pick().idle && signal.isActivated(), "CQ is not repeated");
        }
        // A caller is the operator's choice, and the contact ends transmitting.
        parse(rx(ME, DX, "JO62", -7), rx(ME, "K1ABC", "FN31", -9));
        check(signal.isChoosing(), "answered by itself");
        signal.selectStation(DX);
        sent(2);
        parse(rx(ME, DX, "R-10", -7), rx(ME, "K1ABC", "FN31", -9));
        sent(4);
        check(signal.watchdog.renew(), "the watchdog was not running");
        done(true, "a contest contact");
        check(signal.mutableCallers.getValue().size() == 1, "the other caller was forgotten");

        // No answer: TX off, not CQ.
        contest();
        signal.callToCallSign(DX, 0, true, -5, 1200);
        sent(1);
        parse(rx("CQ", "K1ABC", "FN31", 0));
        expect(1, DX, "DL1ABC YL3ASK KO26");
        check(signal.isActivated(), "off with a retry left");
        sent(1);
        parse(rx("CQ", "K1ABC", "FN31", 0));
        check(!signal.isActivated() && signal.stopped() == Stop.ABANDONED, "after the last retry: " + signal.stopped());

        // It works someone else: TX off, and it is not called again when it is free.
        contest();
        signal.callToCallSign(DX, 0, true, -5, 1200);
        sent(1);
        parse(rx("K1ABC", DX, "-10", 0));
        check(!signal.isActivated() && signal.stopped() == Stop.ABANDONED, "it turned away: " + signal.stopped());
        signal.setActivated(true);
        parse(rx("K1ABC", DX, "RR73", 0));
        check(pick().isCq() && !pick().idle, "called again by itself");

        // Late news of an earlier, unfinished contact starts nothing.
        contest();
        signal.callToCallSign(DX, 0, true, -5, 1200);
        parse(rx(ME, DX, "-10", -7));
        sent(3);
        signal.callToCallSign("K1ABC", 0, true, -5, 1200);
        sent(1);
        parse(rx(ME, DX, "-10", -7));
        expect(1, "K1ABC", "K1ABC YL3ASK KO26");

        // Everyday settings were not touched.
        check(preferences().autoFollowCQ && preferences().callFirst && !preferences().stopAfterContact, "settings changed");
        preferences().contestMode = false;
        signal.setActivated(true);
        signal.resetToCQ();
        parse(rx("CQ", "SP5AAA", "KO02", 0));
        expect(3, DX, "DL1ABC YL3ASK R-07"); // Call 1st is back: DX still waits
        signal.setActivated(false);
    }

    /** A contact with DX is done; TX waits in case it asks for our last message again. */
    private static void finish(boolean contest) throws Exception {
        contest();
        preferences().contestMode = contest;
        preferences().autoFollowCQ = false;
        preferences().stopAfterContact = true;
        signal.settingsChanged();
        signal.callToCallSign(DX, 0, true, -5, 1200);
        parse(rx(ME, DX, "R-10", -7));
        sent(4);
        check(signal.isFinishing() && pick().idle, "not waiting");
    }

    /** While it waits, the operator may start the next contact; the finished one still gets its repeat first. */
    private static void goingOnLetsARepeatGoFirst() throws Exception {
        java.util.Map<String, Runnable> ways = new java.util.LinkedHashMap<>();
        ways.put("CQ", () -> signal.goOn());
        ways.put("CQ ", () -> signal.selectCQ());
        ways.put("K1ABC", () -> signal.selectStation("K1ABC"));
        for (boolean contest : new boolean[]{false, true}) {
            for (java.util.Map.Entry<String, Runnable> way : ways.entrySet()) {
                String next = way.getKey().trim();
                // Silence: it goes out after one turn.
                finish(contest);
                way.getValue().run();
                check(signal.isGoingOn() && pick().callsign().equals(next) && !pick().idle, "not next: " + pick().callsign());
                parse();
                check(signal.isActivated() && !signal.isFinishing() && !signal.isGoingOn(), "stopped, or still waiting");
                check(pick().callsign().equals(next) && !pick().idle, "after silence: " + pick().callsign());
                sent(pick().step);

                // The other station's 73 or CQ ends the wait, not TX.
                for (Ft8Message end : new Ft8Message[]{rx(ME, DX, "73", -7), rx("CQ", DX, "JO62", -7)}) {
                    finish(contest);
                    way.getValue().run();
                    parse(end);
                    check(signal.isActivated() && pick().callsign().equals(next) && !pick().idle, "ended by " + end.extraInfo);
                }

                // It asks again, twice: it gets our last message each time, then the choice goes out.
                finish(contest);
                way.getValue().run();
                for (int i = 0; i < 2; i++) {
                    parse(rx(ME, DX, "R-10", -7));
                    check(pick().callsign().equals(DX) && pick().step == 4 && !pick().idle, "the repeat did not go first");
                    sent(4);
                    check(signal.isActivated() && pick().callsign().equals(next), "the choice was forgotten");
                }
                parse();
                check(pick().callsign().equals(next) && !pick().idle && !signal.isGoingOn(), "after the repeats: " + pick().callsign());
            }
        }

        // A caller waits: with Call 1st it is next, without it the operator is asked.
        for (boolean first : new boolean[]{true, false}) {
            finish(false);
            preferences().callFirst = first;
            parse(rx(ME, "K1ABC", "FN31", -9));
            signal.goOn();
            parse(rx(ME, "K1ABC", "FN31", -9));
            check(first ? pick().callsign().equals("K1ABC") : signal.isChoosing(), "caller, Call 1st " + first);
        }

        // Pounce keeps to our slot until the other station had its turn, then hunts.
        finish(false);
        preferences().autoFollowCQ = true;
        preferences().huntCallsCq = false;
        signal.goOn();
        int slot = signal.sequential;
        Ft8Message other = rx("CQ", "SP5AAA", "KO02", 0);
        other.utcTime += 15_000;
        parse(other);
        check(signal.sequential == slot && signal.isGoingOn(), "left the slot of the finished contact");
        parse(rx("CQ", "OH2XYZ", "KP20", 0));
        expect(1, "OH2XYZ", "OH2XYZ YL3ASK KO26");

        // It is good for one contact, Stop TX cancels it, and without a wait it does nothing.
        finish(false);
        signal.goOn();
        parse();
        parse(rx(ME, "K1ABC", "FN31", -9));
        sent(2);
        parse(rx(ME, "K1ABC", "R-10", -9));
        sent(4);
        parse();
        parse();
        check(!signal.isActivated() && signal.stopped() == Stop.DONE, "went on after the next contact");
        finish(false);
        signal.goOn();
        signal.setActivated(false);
        check(!signal.isGoingOn() && !signal.isFinishing(), "Stop TX left it waiting");
        signal.goOn();
        check(!signal.isActivated() && !signal.isGoingOn(), "went on with TX off");
        preferences().contestMode = false;
    }

    /** What the Enable TX button does. */
    private static void enable() {
        check(!signal.isActivated(), "already on");
        if (signal.hasNobodyToAnswer()) signal.restTransmittingAndChangeSeq();
        else signal.resumeCalling();
        signal.setActivated(true);
    }

    /** We sent our 73, and it may have been missed. */
    private static void awaitingRepeat() throws Exception {
        contact(true);
        signal.callToCallSign(DX, 0, true, -5, 1200);
        parse(rx(ME, DX, "-10", -7));
        sent(3);
        parse(rx(ME, DX, "RR73", -7));
        sent(5);
        check(pick().idle, "not waiting");
    }

    private static void contact(boolean stops) {
        fresh();
        preferences().stopAfterContact = stops;
        signal.setActivated(true);
    }

    private static void done(boolean stops, String after) throws Exception {
        check(logged.size() == 1, "logged " + logged.size() + " after " + after);
        if (stops) {
            // It did not hear our last message and asks again, more than once: it gets it each time.
            int last = pick().step;
            for (int i = 0; i < 3; i++) {
                check(signal.isActivated() && signal.isFinishing() && pick().idle, "not waiting after " + after);
                UtcTimer.now = 15_000;
                check(signal.runSlot(RadioState.current()) == TransmitLink.Outcome.CANCELLED, "sent while waiting");
                UtcTimer.now = 0;
                parse(rx("CQ", "SP5AAA", "KO02", 0)); // one turn without it
                check(pick().idle, "one silent turn ended the wait");
                parse(rx(ME, DX, last == 5 ? "RR73" : "R-10", -7), rx("CQ", "SP5AAA", "KO02", 0));
                check(!pick().idle && pick().callsign().equals(DX) && pick().step == last, "no repeat after " + after);
                sent(last);
            }
            check(logged.size() == 1, "a repeat was logged");
            parse();
            parse();
        }
        check(signal.isActivated() != stops, (stops ? "still on after " : "off after ") + after);
        check(signal.stopped() == (stops ? Stop.DONE : Stop.NONE), "reason after " + after + ": " + signal.stopped());
    }

    /** The network can fail for a moment. Nothing went on air, so the next slot gets one more try. */
    private static void oneFailureBeforeKeyingIsRetried() throws Exception {
        int initial = preferences().connectMode;
        preferences().connectMode = ConnectMode.DIGIBRIG;
        try {
            fresh();
            signal.setActivated(true);
            failSlot(new java.io.IOException("read radio mode"));
            check(signal.isActivated() && signal.stopped() == Stop.NONE, "one failed check turned TX off");
            failSlot(new java.io.IOException("read radio mode"));
            check(!signal.isActivated() && signal.stopped() == Stop.ERROR, "second failure: " + signal.stopped());

            // Enabling TX, and every transmission that goes out, allow a retry again.
            signal.setActivated(true);
            failSlot(new java.io.IOException("read radio mode"));
            signal.resetToCQ();
            play(6, TransmitLink.Outcome.SENT);
            failSlot(new java.io.IOException("read radio mode"));
            check(signal.isActivated(), "a sent message did not allow a new retry");

            // The dial may be wrong: no retry, even for the first failure.
            fresh();
            signal.setActivated(true);
            failSlot(controllerFailure());
            check(!signal.isActivated(), "retried with an uncertain dial");

            // A failed check, then the link is declared lost and returns: still the same single retry.
            fresh();
            signal.setActivated(true);
            failSlot(new java.io.IOException("read radio mode"));
            check(signal.holdForLink() && signal.isActivated(), "the lost link turned TX off");
            check(signal.holdForLink(), "the loss is reported twice");
            signal.linkBack();
            signal.resetToCQ();
            play(6, TransmitLink.Outcome.SENT);
            check(signal.isActivated(), "TX off after a good retry");

            // Still no link when our slot comes.
            check(signal.holdForLink(), "a new loss is not held");
            failSlot(new java.io.IOException("Radio mode is not ready"));
            check(!signal.isActivated() && signal.stopped() == Stop.LINK, "link still gone: " + signal.stopped());
            check(!signal.holdForLink() && !signal.isActivated(), "held a transmitter that is off");

            // Lost on air: never go on by itself.
            fresh();
            signal.setActivated(true);
            onKeyed = () -> check(!signal.holdForLink(), "held while on air");
            failure = new java.io.IOException("Digibrig disconnected");
            signal.runSlot(RadioState.current());
            check(!signal.isActivated() && signal.stopped() == Stop.ERROR, "on air: " + signal.stopped());
        } finally {
            failure = null;
            onKeyed = null;
            preferences().connectMode = initial;
        }
    }

    private static java.io.IOException failure;
    private static Runnable onKeyed;

    private static void failSlot(java.io.IOException error) {
        failure = error;
        try { signal.runSlot(RadioState.current()); }
        finally { failure = null; }
        check(!signal.isTransmitAudioActive(), "slot still active");
    }

    /** What begin() throws when it wrote a temporary dial and could not put the original back. */
    private static java.io.IOException controllerFailure() throws Exception {
        var made = RadioController.DialUncertainException.class.getDeclaredConstructor(RadioController.Plan.class, Throwable.class);
        made.setAccessible(true);
        return (java.io.IOException) made.newInstance(null, new java.io.IOException("dial"));
    }

    private static void finishTo(String station, int order) throws Exception {
        expect(order, station, station + " YL3ASK 73");
        sent(order);
    }

    /** The decode ends just before our slot, so the slot starts while the audio is being encoded. */
    private static void lateDecodeStillGetsItsSlot() throws Exception {
        int initial = preferences().connectMode;
        preferences().connectMode = ConnectMode.DIGIBRIG;
        fresh();
        signal.setActivated(true);
        signal.resetToCQ();
        Ft8DecodedMessage.encodeMillis = 100;
        try {
            parse(rx(ME, DX, "JO62", -12));
            play(2, TransmitLink.Outcome.SENT);
        } finally {
            Ft8DecodedMessage.encodeMillis = 0;
            signal.setActivated(false);
            preferences().connectMode = initial;
        }
    }

    /** No reply: after noReplyLimit tries the target goes to the fail list and we call CQ. */
    private static void silentStationIsDroppedAfterTheLimit() throws Exception {
        fresh();
        preferences().noReplyLimit = 3;
        signal.callToCallSign(DX, 0, true, -5, 1200);
        Ft8Message other = rx("CQ", "OH2XYZ", "KP20", -20);
        sent(1);
        parse(other);
        expect(1, DX, "DL1ABC YL3ASK KO26");
        sent(1);
        parse(other);
        expect(1, DX, "DL1ABC YL3ASK KO26");
        check(signal.noReplyCount() == 2, "no-reply count " + signal.noReplyCount());
        parse(other); // nothing went out in the slot before this one
        check(signal.noReplyCount() == 2, "a slot without a call counted");
        sent(1);
        parse(other);
        expect(6, "CQ", "CQ YL3ASK KO26");
        check(signal.hasFailed(DX), "silent station not in fail list");
        check(signal.noReplyCount() == 0, "no-reply count not reset");
        check(logged.isEmpty(), "silent station logged");

        // With auto-follow off the fail list survives the next decode.
        parse(other);
        check(signal.hasFailed(DX), "fail list wiped with auto-follow off");
        expect(6, "CQ", "CQ YL3ASK KO26");
    }

    /**
     * With auto-follow on, a dropped station's CQs are skipped in favour of others, but if it
     * calls us it leaves the fail list and is answered.
     */
    private static void failListWithAutoFollow() throws Exception {
        fresh();
        preferences().autoFollowCQ = true;
        preferences().noReplyLimit = 1;
        signal.callToCallSign(DX, 0, true, -5, 1200);
        sent(1);
        parse(rx("CQ", DX, "JO62", 10), rx("CQ", "OH2XYZ", "KP20", -20));
        // DL1ABC sent CQ instead of answering: that is no reply, and the limit is 1.
        check(signal.hasFailed(DX), "silent station not in fail list");
        expect(1, "OH2XYZ", "OH2XYZ YL3ASK KO26");

        parse(rx(ME, DX, "KO00", -18));
        check(!signal.hasFailed(DX), "caller kept on fail list");
        expect(2, DX, "DL1ABC YL3ASK -18");
    }

    /**
     * Two stations answer our CQ in one slot. Both are queued; the one with the highest step
     * wins, and on a tie the one decoded first (listed first) is answered.
     */
    private static void twoCallersAnswerOurCq() throws Exception {
        fresh();
        preferences().autoFollowCQ = true;
        signal.resetToCQ();
        parse(rx(ME, "OH2XYZ", "KP20", -15), rx(ME, DX, "JO62", -12));
        expect(2, "OH2XYZ", "OH2XYZ YL3ASK -15");
        check(signal.waitingCount() == 1, "other caller not kept");

        fresh();
        signal.resetToCQ();
        parse(rx(ME, "OH2XYZ", "KP20", -15), rx(ME, DX, "R-05", -12));
        expect(4, DX, "DL1ABC YL3ASK RR73");
    }

    /** With noReplyLimit 0 a station that stops mid-QSO is called with the same step forever. */
    private static void silentStationKeepsBeingCalledWithoutALimit() throws Exception {
        fresh();
        signal.callToCallSign(DX, 0, true, -5, 1200);
        parse(rx(ME, DX, "-10", -7));
        for (int i = 0; i < 10; i++) {
            sent(3);
            parse(rx("CQ", "OH2XYZ", "KP20", -20));
        }
        expect(3, DX, "DL1ABC YL3ASK R-07");
        check(signal.noReplyCount() == 10, "no-reply count " + signal.noReplyCount());
        check(logged.isEmpty(), "QSO logged without RR73");
    }

    /** RR73 heard again, after we already sent 73, does not log a second QSO. */
    private static void repeatedRr73IsLoggedOnce() throws Exception {
        fresh();
        signal.callToCallSign(DX, 0, true, -5, 1200);
        parse(rx(ME, DX, "-10", -7));
        sent(3);
        parse(rx(ME, DX, "RR73", -7));
        parse(rx(ME, DX, "RR73", -7));
        parse(rx(ME, DX, "RR73", -7));
        expect(5, DX, "DL1ABC YL3ASK 73");
        check(logged.size() == 1, "repeated RR73 logged " + logged.size() + " times");
    }

    /** Decodes from our own transmit slot change nothing; an answer counts even right after a manual pick. */
    private static void ownSlotIsIgnoredAndAnswersNeverAre() throws Exception {
        fresh();
        signal.callToCallSign(DX, 0, true, -5, 1200);
        Ft8Message ownSlot = rx(ME, DX, "-10", -7);
        ownSlot.utcTime = 15000; // slot 1, which is ours
        parse(ownSlot);
        expect(1, DX, "DL1ABC YL3ASK KO26");

        signal.selectMessage(1);
        parse(rx(ME, DX, "-10", -7));
        expect(3, DX, "DL1ABC YL3ASK R-07");
    }

    // ---------------------------------------------------------------------------------------

    /** Switching auto-follow to "far first" after the transmitter was built changes the pick. */
    private static void priorityChangedAfterStartTakesEffect() throws Exception {
        fresh();
        preferences().autoFollowCQ = true;
        signal.resetToCQ();
        parse(rx("CQ", "SP5AAA", "KO02", 5), rx("CQ", "W1AW", "FN31", -15));
        expect(1, "SP5AAA", "SP5AAA YL3ASK KO26");
        preferences().autoFollowCQOrder = 1; // far first
        try {
            signal.resetToCQ();
            parse(rx("CQ", "SP5AAA", "KO02", 5), rx("CQ", "W1AW", "FN31", -15));
            expect(1, "W1AW", "W1AW YL3ASK KO26");
        } finally {
            preferences().autoFollowCQOrder = 0;
        }
    }

    /** A followed station finishing a QSO with someone else is called afresh with our grid. */
    private static void followedStationEndingAnotherQsoGetsAFreshCall() throws Exception {
        fresh();
        preferences().autoFollowCQ = true;
        synchronized (GeneralVariables.followCallsign) { GeneralVariables.followCallsign.add("OH2XYZ"); }
        try {
            signal.resetToCQ();
            parse(rx("SP5AAA", "OH2XYZ", "RR73", -10));
            expect(1, "OH2XYZ", "OH2XYZ YL3ASK KO26");
        } finally {
            synchronized (GeneralVariables.followCallsign) { GeneralVariables.followCallsign.remove("OH2XYZ"); }
        }
    }

    /** A station hidden with a swipe is not queued or answered until it is cleared. */
    private static void hiddenCallerIsNotQueued() throws Exception {
        fresh();
        signal.callToCallSign(DX, 0, true, -5, 1200);
        signal.hideCallsign("OH2XYZ");
        parse(rx(ME, DX, "-10", -7), rx(ME, "OH2XYZ", "KP20", -15));
        check(signal.waitingCount() == 0, "hidden caller was queued");
        GeneralVariables.clearHiddenCallsigns();
        parse(rx(ME, "OH2XYZ", "KP20", -15));
        check(signal.waitingCount() == 1, "cleared caller not queued");
        signal.hideCallsign("OH2XYZ");
        check(signal.waitingCount() == 0, "swipe left a queued caller");
        check(GeneralVariables.hiddenUntilExpired(0, 3_599_999L, 1) && !GeneralVariables.hiddenUntilExpired(0, 3_600_000L, 1),
                "1 hour hide window");
        check(GeneralVariables.hiddenUntilExpired(0, 86_399_999L, 4) && !GeneralVariables.hiddenUntilExpired(0, 86_400_000L, 4),
                "today hide window");
        long day = 86_400_000L;
        check(GeneralVariables.hiddenUntilExpired(0, 7 * day - 1, 6) && !GeneralVariables.hiddenUntilExpired(0, 7 * day, 6),
                "7 day hide window");
    }

    private static void finish73(long slot) throws Exception {
        UtcTimer.now = Math.max(UtcTimer.now, slot + 13_000);
        sent(5);
        expect(6, "CQ", "CQ YL3ASK KO26");
    }

    /** A 73 for an earlier choice does not use up the one made while it was on air. */
    private static void staleFinalAfterReselection() throws Exception {
        fresh();
        signal.callToCallSign(DX, 0, true, -5, 1200);
        signal.selectMessage(5);
        Ft8Message sent = command(5);
        QsoBook.Pick old = pick();
        long since = book().event();
        signal.resetToCQ();
        signal.callToCallSign(DX, 0, true, -8, 1200);
        signal.selectMessage(5);
        delivered(sent, old, since);
        expect(5, DX, "DL1ABC YL3ASK 73");
    }

    private static void repeatFinalBeforeNewQso() throws Exception {
        for (int slot : new int[]{15000, 7500}) {
            fresh();
            writer.mode(false, slot == 7500);
            preferences().noReplyLimit = 4;
            preferences().autoFollowCQ = true;
            signal.setActivated(true);
            signal.callToCallSign(DX, 0, true, -5, 1200);
            parse(rx(ME, DX, "-10", -7));
            sent(3);
            parse(rx(ME, DX, "RR73", -8));
            // Past the no-reply limit: a station that keeps asking is replying.
            int attempts = 6;
            for (int attempt = 1; attempt <= attempts; attempt++) {
                long tx = (2L * attempt - 1) * slot;
                finish73(tx);
                UtcTimer.now = tx + 2 * slot - 500;
                Ft8Message repeated = rx(ME, DX, "RR73", -8);
                Ft8Message other = rx("CQ", "RM8CZ", "KO85", -3);
                repeated.utcTime = other.utcTime = tx + slot;
                if (attempt < attempts) {
                    parse(other, repeated, repeated);
                    expect(5, DX, "DL1ABC YL3ASK 73");
                    check(pick().station.logged, "retry must not log again");
                    parse(repeated);
                    expect(5, DX, "DL1ABC YL3ASK 73");
                } else {
                    parse(other);
                    expect(1, "RM8CZ", "RM8CZ YL3ASK KO26");
                }
            }
            check(logged.size() == 1, "duplicate QSO from retries");
            signal.setActivated(false);
            UtcTimer.now = 0;
            writer.mode(false, false);
        }
    }

    /** We answered DX, exchanged reports, heard {@code last} and sent our 73 in the slot at 15 s. */
    private static void finished(String last, boolean follow) throws Exception {
        UtcTimer.now = 0;
        fresh();
        preferences().noReplyLimit = 4;
        preferences().autoFollowCQ = follow;
        signal.setActivated(true);
        signal.callToCallSign(DX, 0, true, -5, 1200);
        parse(rx(ME, DX, "-10", -7));
        sent(3);
        parse(rx(ME, DX, last, -8));
        finish73(15000);
    }

    private static void hear(long slot, Ft8Message... messages) {
        for (Ft8Message message : messages) message.utcTime = slot;
        UtcTimer.now = slot + 14500;
        parse(messages);
    }

    /** Whatever a finished contact repeats gets its answer again, and is never logged twice. */
    private static void repeatsOfAFinishedContact() throws Exception {
        for (String last : new String[]{"RRR", "RR73"}) {
            finished(last, false);
            hear(30000, rx(ME, DX, last, -8));
            expect(5, DX, "DL1ABC YL3ASK 73");
            sent(5);
            expect(6, "CQ", "CQ YL3ASK KO26");

            // A slot in which we did not decode them does not end it.
            finished(last, false);
            hear(30000, rx("CQ", "K1ABC", "FN31", -3));
            hear(60000, rx(ME, DX, last, -8));
            expect(5, DX, "DL1ABC YL3ASK 73");
        }
        // They missed our R-report and send theirs again: the same R-report, then 73, one log row.
        finished("RR73", false);
        hear(30000, rx(ME, DX, "-10", -3));
        expect(3, DX, "DL1ABC YL3ASK R-07"); // the report in the log
        sent(3);
        expect(6, "CQ", "CQ YL3ASK KO26");
        hear(60000, rx(ME, DX, "RR73", -8));
        expect(5, DX, "DL1ABC YL3ASK 73");
        check(logged.size() == 1, "finished contact logged " + logged.size() + " times");

        // A 73 picked by hand, on a contact that was never logged, is repeated too.
        UtcTimer.now = 0;
        fresh();
        signal.setActivated(true);
        signal.callToCallSign(DX, 0, true, -5, 1200);
        signal.selectMessage(5);
        finish73(15000);
        hear(60000, rx(ME, DX, "RRR", -8));
        expect(5, DX, "DL1ABC YL3ASK 73");
        check(logged.isEmpty(), "contact without reports logged");

        // Asking again counts whatever it did in between; swiped away, it does not.
        finished("RRR", false);
        hear(30000, rx("K1ABC", DX, "-12", -8));
        expect(6, "CQ", "CQ YL3ASK KO26");
        hear(60000, rx(ME, DX, "RRR", -8));
        expect(5, DX, "DL1ABC YL3ASK 73");
        finished("RRR", false);
        signal.hideCallsign(DX);
        hear(30000, rx(ME, DX, "RRR", -8));
        expect(6, "CQ", "CQ YL3ASK KO26");
        GeneralVariables.clearHiddenCallsigns();
        UtcTimer.now = 0;
    }

    /** RR73 closes the contact with or without a limit; only their R-report brings it back. */
    private static void rr73IsSentOnce() throws Exception {
        for (int limit : new int[]{4, 0}) {
            fresh();
            preferences().noReplyLimit = limit;
            signal.setActivated(true);
            signal.resetToCQ();
            parse(rx(ME, DX, "JO62", -12));
            sent(2);
            parse(rx(ME, DX, "R-09", -11));
            sent(4);
            check(logged.size() == 1, "sent RR73 not logged");
            expect(6, "CQ", "CQ YL3ASK KO26");
            hear(30000, rx(ME, "OH2XYZ", "KP20", -15));
            expect(2, "OH2XYZ", "OH2XYZ YL3ASK -15");
            check(!signal.hasFailed(DX), "worked station marked as failed");
            // They did not get the RR73, and OH2XYZ was silent: one RR73, then back to OH2XYZ.
            sent(2);
            hear(60000, rx(ME, DX, "R-09", -11));
            expect(4, DX, "DL1ABC YL3ASK RR73");
            sent(4);
            expect(2, "OH2XYZ", "OH2XYZ YL3ASK -15");
            check(logged.size() == 1, "repeated RR73 logged again");
        }
        UtcTimer.now = 0;
    }

    private static void repeatInterruptsAnUnansweredCallOnly() throws Exception {
        // Hunt moved on to K1ABC, which has not answered: one slot for the 73, then K1ABC again.
        finished("RRR", true);
        hear(30000, rx("CQ", "K1ABC", "FN31", -3));
        sent(1);
        hear(60000, rx(ME, DX, "RRR", -8));
        expect(5, DX, "DL1ABC YL3ASK 73");
        sent(5);
        expect(1, "K1ABC", "K1ABC YL3ASK KO26");
        check(signal.noReplyCount() == 1, "no-reply count " + signal.noReplyCount());
        hear(90000, rx("CQ", "W1AW", "FN31", -3)); // K1ABC was not called in the slot before this
        check(signal.noReplyCount() == 1, "the 73 counted as a call to K1ABC");
        sent(1);
        hear(120000, rx("CQ", "W1AW", "FN31", -3));
        check(signal.noReplyCount() == 2, "calls to K1ABC are no longer counted");

        // K1ABC answered in the same slot: that contact goes first, and DX can still ask again.
        finished("RRR", true);
        hear(30000, rx("CQ", "K1ABC", "FN31", -3));
        sent(1);
        hear(60000, rx(ME, DX, "RRR", -8), rx(ME, "K1ABC", "-04", -3));
        expect(3, "K1ABC", "K1ABC YL3ASK R-03");
        sent(3);
        hear(90000, rx(ME, DX, "RRR", -8));
        expect(5, DX, "DL1ABC YL3ASK 73");

        // Stopping during the 73 goes back to the interrupted station.
        signal.setActivated(false);
        expect(3, "K1ABC", "K1ABC YL3ASK R-03");
        signal.setActivated(true);
        expect(3, "K1ABC", "K1ABC YL3ASK R-03");
        signal.setActivated(false);
        UtcTimer.now = 0;
    }

    private static void finalRetryExpires() throws Exception {
        for (String change : new String[]{"expired", "band", "other", "73"}) {
            fresh();
            signal.setActivated(true);
            signal.callToCallSign(DX, 0, true, -5, 1200);
            parse(rx(ME, DX, "-10", -7));
            sent(3);
            parse(rx(ME, DX, "RR73", -8));
            finish73(15000);
            Ft8Message repeated = rx(ME, DX, "73".equals(change) ? "73" : "RR73", -7);
            repeated.utcTime = "expired".equals(change) ? 210000 : 30000;
            UtcTimer.now = repeated.utcTime + 14500;
            if ("band".equals(change)) repeated.band++;
            if ("other".equals(change)) repeated.callsignTo = "K1ABC";
            parse(repeated);
            expect(6, "CQ", "CQ YL3ASK KO26");
            check(logged.size() == 1, change + " changed log count");
            signal.setActivated(false);
            UtcTimer.now = 0;
        }
    }

    private static void selectionDuringDecode() throws Exception {
        fresh();
        preferences().autoFollowCQ = true; // only Hunt looks up grids
        signal.callToCallSign(DX, 0, true, -5, 1200);
        parse(rx(ME, DX, "-10", -7));
        sent(3);
        parse(rx(ME, DX, "RR73", -8));
        CountDownLatch lookup = new CountDownLatch(1);
        CountDownLatch resume = new CountDownLatch(1);
        Ft8Message slow = new Ft8Message(1, 0, "CQ", "K1ABC", "FN31") {
            @Override public String getMaidenheadGrid(DatabaseOpr db) {
                lookup.countDown();
                try {
                    check(resume.await(5, TimeUnit.SECONDS), "target change blocked by lookup");
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
                return "FN31";
            }
        };
        slow.utcTime = 0;
        FutureTask<Void> decode = new FutureTask<>(() -> { parse(slow); return null; });
        new Thread(decode).start();
        try {
            check(lookup.await(5, TimeUnit.SECONDS), "missing grid lookup");
            finish73(15000);
            signal.callToCallSign("RM8CZ", 0, true, -9, 1300);
        } finally {
            resume.countDown();
        }
        decode.get(5, TimeUnit.SECONDS);
        expect(1, "RM8CZ", "RM8CZ YL3ASK KO26");
        check(signal.noReplyCount() == 0, "old decode consumed a retry for the new target");
    }

    private static void sessionIsolation() throws Exception {
        fresh();
        preferences().noReplyLimit = 1;
        signal.callToCallSign(DX, 0, true, -5, 1200);
        sent(1);
        parse(rx("CQ", "K1ABC", "FN31", -10));
        signal.selectStation("RM8CZ");
        signal.resumeCalling();
        parse(rx(ME, "OH2XYZ", "KP20", -15));
        expect(1, "RM8CZ", "RM8CZ YL3ASK KO26");
        check(signal.waitingCount() == 1 && signal.hasFailed(DX), "old session fixture");
        signal.selectCQ();
        FT8TransmitSignal old = signal;
        fresh();
        check(signal.waitingCount() == 0 && !signal.hasFailed(DX) && signal.noReplyCount() == 0,
                "new session inherited QSO state");
        check(old.waitingCount() == 1 && old.hasFailed(DX), "new session cleared old session");
        signal.resetToCQ();
        parse(rx(ME, DX, "JO62", -12));
        expect(2, DX, "DL1ABC YL3ASK -12");
    }

    /** The message chosen now, which must be {@code order}, goes out in full. */
    private static void sent(int order) throws Exception {
        check(pick().step == order, "about to send " + order + " but chose " + pick().step + " " + pick().callsign());
        delivered(command(order), pick(), book().event());
    }

    private static Ft8Message command(int order) {
        Ft8Message message = signal.getFunctionCommand(order);
        message.transmitState = RadioState.current();
        message.band = message.transmitState.band;
        return message;
    }

    private static QsoBook book() throws Exception { return (QsoBook) field("book"); }

    private static void delivered(Ft8Message message, QsoBook.Pick pick, long since) throws Exception {
        delivered(message, pick, since, playback());
    }

    private static int playback() throws Exception {
        return ((java.util.concurrent.atomic.AtomicInteger) field("playbackId")).get();
    }

    private static void delivered(Ft8Message message, QsoBook.Pick pick, long since, int playback) throws Exception {
        var method = FT8TransmitSignal.class.getDeclaredMethod("sentSuccessfully", Ft8Message.class, QsoBook.Pick.class,
                long.class, long.class, radio.yl3ask.ft8yl.settings.Settings.class, int.class, Long.class);
        method.setAccessible(true);
        method.invoke(signal, message, pick, since, UtcTimer.now, preferences(), playback, null);
    }

    private static TransmitLink.Outcome scenario;
    private static int releases;
    private static final RadioController controller = new RadioController(new RadioController.Backend() {
        public RadioController.State read(boolean preparing) {
            long hz = RadioState.current().band;
            return new RadioController.State(1, 1, hz, hz, RadioController.Split.OFF);
        }
        public void writeTx(RadioController.State route, long hz) { throw new AssertionError(); }
    });

    private static void play(int order, TransmitLink.Outcome outcome) throws Exception {
        scenario = outcome;
        releases = 0;
        check(pick().step == order, "unexpected order before slot " + order);
        Ft8Message msg = signal.getFunctionCommand(order);
        msg.transmitState = RadioState.current();
        msg.band = msg.transmitState.band;
        msg.modifier = preferences().toModifier;
        msg.freq_hz = txTone();
        if (preferences().connectMode == ConnectMode.DIGIBRIG) {
            signal.prestage();
            var cache = TransmitLink.class.getDeclaredField("preparedWaveforms");
            cache.setAccessible(true);
            PreparedWaveforms waveforms = (PreparedWaveforms) cache.get(field("link"));
            var key = TransmitLink.class.getDeclaredMethod("waveformKey", Ft8Message.class, float.class, boolean.class);
            key.setAccessible(true);
            Object expected = key.invoke(null, msg, msg.freq_hz, RadioState.current().isFT4);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (Ft8DecodedMessage.encodeMillis == 0 && waveforms.get(expected, msg.freq_hz) == null) {
                check(System.nanoTime() < deadline, "waveform unavailable");
                Thread.sleep(1);
            }
        }
        AudioTrack.shortWrite = outcome == TransmitLink.Outcome.FAILED;
        if (scenario == TransmitLink.Outcome.CANCELLED) {
            // Withhold the marker. Stop must interrupt the slot worker and release the track.
            AudioTrack.onPlay = () -> new Thread(() -> signal.setTransmitting(false)).start();
        }
        AudioTrack.latest = null;
        signal.watchdog.renew();
        SystemClock.tick = 2000; // a few reads pass a network transmission, not the watchdog's limit
        try {
            int mode = preferences().connectMode;
            TransmitLink.Outcome actual = signal.runSlot(RadioState.current());
            check(actual == outcome, "link " + mode + " expected " + outcome + " got " + actual);
            if (AudioTrack.latest != null) {
                check(AudioTrack.latest.releases == 1, "audio track release count");
                if (!AudioTrack.shortWrite) AudioTrack.latest.finish();
            }
            check(!signal.isTransmitAudioActive(), "slot still active");
            check(releases == (mode == ConnectMode.DIGIBRIG ? 0 : 1), "unexpected releases " + releases);
            if (outcome == TransmitLink.Outcome.SENT && mode != ConnectMode.NETWORK)
                check(signal.getTransmitPercent() == 50, "missing progress");
        } finally {
            SystemClock.tick = 0;
            AudioTrack.shortWrite = false;
            AudioTrack.onPlay = null;
            scenario = null;
        }
    }

    private static void completionAcrossLinks() throws Exception {
        int initial = preferences().connectMode;
        boolean floats = preferences().audioOutput32Bit;
        for (int link : new int[]{ConnectMode.USB_CABLE, ConnectMode.BLUE_TOOTH,
                ConnectMode.NETWORK, ConnectMode.DIGIBRIG}) {
            preferences().connectMode = link;
            preferences().audioOutput32Bit = link != ConnectMode.BLUE_TOOTH;
            fresh();
            signal.setActivated(true);
            signal.resetToCQ();
            int before = GeneralVariables.qsoCnt;
            parse(rx(ME, DX, "JO62", -12));
            play(2, TransmitLink.Outcome.SENT);
            parse(rx(ME, DX, "R-09", -11), rx(ME, "OH2XYZ", "KP20", -15));
            signal.setActivated(false);
            signal.doTransmit();
            check(logged.isEmpty() && GeneralVariables.qsoCnt == before, "skipped final logged " + link);
            signal.setActivated(true);
            play(4, TransmitLink.Outcome.MISSED);
            play(4, TransmitLink.Outcome.CANCELLED);
            check(logged.isEmpty() && signal.isActivated(), "miss or cancellation advanced QSO");
            play(4, TransmitLink.Outcome.FAILED);
            check(logged.isEmpty() && GeneralVariables.qsoCnt == before, "failed RR73 logged " + link);
            signal.setActivated(true);
            play(4, TransmitLink.Outcome.SENT);
            check(logged.size() == 1 && GeneralVariables.qsoCnt == before + 1, "sent RR73 missing " + link);
            check(logged.get(0).getSendReport() == -12 && logged.get(0).getReceivedReport() == -9,
                    "reports must come from the exchange");
            play(2, TransmitLink.Outcome.SENT); // the next caller's turn
            parse(rx(ME, DX, "R-09", -10));
            play(4, TransmitLink.Outcome.SENT);
            parse(rx(ME, DX, "73", -10));
            expect(2, "OH2XYZ", "OH2XYZ YL3ASK -15");
            check(logged.size() == 1 && GeneralVariables.qsoCnt == before + 1, "duplicate RR73 " + link);

            fresh();
            signal.setActivated(true);
            signal.callToCallSign(DX, 0, true, -5, 1200);
            parse(rx(ME, DX, "-10", -7));
            play(3, TransmitLink.Outcome.SENT);
            parse(rx(ME, DX, "RR73", -8));
            parse(rx(ME, DX, "RR73", -8));
            play(5, TransmitLink.Outcome.FAILED);
            check(logged.size() == 1 && GeneralVariables.qsoCnt == before + 2, "courtesy failure " + link);

            fresh();
            signal.setActivated(true);
            signal.callToCallSign(DX, 0, true, -5, 1200);
            signal.selectMessage(5);
            play(5, TransmitLink.Outcome.SENT);
            check(logged.isEmpty() && GeneralVariables.qsoCnt == before + 2, "manual 73 logged " + link);
        }
        preferences().audioOutput32Bit = floats;
        preferences().connectMode = initial;
    }

    private static void transmitLogLines() {
        Ft8Message cq = signal.getFunctionCommand(6);
        cq.transmitState = RadioState.current();
        cq.band = 7074000;
        cq.freq_hz = 1210.4f;
        // The worker wakes just before the slot: 21:14:29.960 belongs to 21:14:30.
        long early = java.time.Instant.parse("2026-12-22T21:14:29.960Z").toEpochMilli();
        String want = "2026-12-22T21:14:30Z\t7074000\t1210\tFT8\tCQ YL3ASK KO26\n";
        check(TxLog.line(cq, early, null).equals(want), TxLog.line(cq, early, null));
        check(TxLog.line(cq, early + 2000, 7075210L).equals(want), "confirmed frequency on the receive dial");
        check(TxLog.line(cq, early, 7076210L).contains("\t7075000\t1210\t"), "split transmits on its own dial");
    }

    private static List<String> transmitLog(java.io.File directory) throws Exception {
        TxLog.WRITER.submit(() -> { }).get(3, TimeUnit.SECONDS);
        java.io.File file = new java.io.File(directory, TxLog.FILE_NAME);
        return file.exists() ? java.nio.file.Files.readAllLines(file.toPath()) : new ArrayList<>();
    }

    private static void transmitLogAcrossOutcomes(java.io.File directory) throws Exception {
        int initial = preferences().connectMode;
        for (int link : new int[]{ConnectMode.USB_CABLE, ConnectMode.NETWORK, ConnectMode.DIGIBRIG}) {
            preferences().connectMode = link;
            fresh();
            signal.setActivated(true);
            signal.resetToCQ();
            int before = transmitLog(directory).size();
            play(6, TransmitLink.Outcome.MISSED);
            // This test's Digibrig finishes the audio before the stop, which is the late stop below.
            if (link != ConnectMode.DIGIBRIG) play(6, TransmitLink.Outcome.CANCELLED);
            play(6, TransmitLink.Outcome.FAILED);
            check(transmitLog(directory).size() == before, "unsent transmission logged " + link);
            signal.setActivated(true);
            play(6, TransmitLink.Outcome.SENT);
            List<String> lines = transmitLog(directory);
            check(lines.size() == before + 1, "sent transmission missing " + link);
            String line = lines.get(before);
            check(line.equals("1970-01-01T00:00:00Z\t" + RadioState.current().band + "\t" + Math.round(txTone())
                    + "\tFT8\tCQ YL3ASK KO26"), link + ": " + line);

            // A directory that is not there: the write fails, the transmission does not.
            TxLog.directory = new java.io.File(directory, "missing");
            play(6, TransmitLink.Outcome.SENT);
            transmitLog(directory);
            TxLog.directory = directory;
            check(transmitLog(directory).size() == before + 1, "failed write changed the log " + link);
        }
        preferences().connectMode = initial;

        // Stopped once the audio was out: cancelled for the QSO, still on the air.
        Ft8Message cq = signal.getFunctionCommand(6);
        cq.transmitState = RadioState.current();
        cq.band = cq.transmitState.band;
        cq.freq_hz = 1200;
        TransmitLink idle = new TransmitLink(null);
        TransmitLink.Events off = new TransmitLink.Events() {
            @Override public boolean current() { return false; }
            @Override public boolean started() { return false; }
            @Override public void progress(int percent) { }
        };
        int none = transmitLog(directory).size();
        check(idle.send(new TransmitLink.Job(cq, preferences(), 6), off).outcome == TransmitLink.Outcome.CANCELLED
                && transmitLog(directory).size() == none, "cancelled before keying was logged");
        int before = transmitLog(directory).size();
        boolean[] stopped = {false};
        AudioTrack.onRelease = () -> stopped[0] = true;
        try {
            TransmitLink.Result result = new TransmitLink(null).send(new TransmitLink.Job(cq, preferences(), 6),
                    new TransmitLink.Events() {
                        @Override public boolean current() { return !stopped[0]; }
                        @Override public boolean started() { return true; }
                        @Override public void progress(int percent) { }
                    });
            check(result.outcome == TransmitLink.Outcome.CANCELLED, "late stop gave " + result.outcome);
        } finally {
            AudioTrack.onRelease = null;
        }
        check(transmitLog(directory).size() == before + 1, "transmission stopped after its audio is missing");
        for (java.io.File file : directory.listFiles()) file.delete();
        directory.delete();
    }

    private static void incompleteExchanges() throws Exception {
        fresh();
        signal.callToCallSign(DX, 0, true, -5, 1200);
        parse(rx(ME, DX, "-10", -7), rx(ME, "OH2XYZ", "KP20", -15), rx(ME, "K1ABC", "FN31", -8));
        check(signal.waitingCount() == 2, "missing queued callers");
        signal.callToCallSign("OH2XYZ", 0, true, -15, 1200);
        check(signal.waitingCount() == 2, "the station left and the other caller still wait");
        parse(rx(ME, "OH2XYZ", "-05", -7));
        sent(3);
        long dial = RadioState.current().band;
        writer.tune(dial + 1000);
        parse(rx(ME, "OH2XYZ", "RR73", -7));
        writer.tune(dial);
        check(logged.isEmpty(), "acknowledgment from a different dial logged");

        fresh();
        signal.callToCallSign(DX, 0, true, -5, 1200);
        parse(rx(ME, DX, "-10", -7));
        expect(3, DX, "DL1ABC YL3ASK R-07");
        parse(rx(ME, DX, "RR73", -8));
        check(logged.isEmpty(), "preview or old history substituted for a missed report");

        fresh();
        signal.resetToCQ();
        parse(rx(ME, DX, "JO62", -12));
        sent(2);
        parse(rx(ME, DX, "R-09", -11));
        Ft8Message finalMessage = command(4);
        QsoBook.Pick chosen = pick();
        long since = book().event();
        int playback = playback();
        signal.setTransmitting(false);
        delivered(finalMessage, chosen, since, playback);
        check(logged.isEmpty(), "cancelled playback logged");
        writer.tune(finalMessage.band + 1000);
        writer.tune(finalMessage.band);
        delivered(finalMessage, chosen, since);
        check(logged.isEmpty(), "obsolete playback logged after a dial round trip");
        finalMessage.transmitState = RadioState.current();
        finalMessage.extraInfo = "RRR";
        delivered(finalMessage, chosen, since);
        parse(rx("OH2XYZ", DX, "73", -8));
        check(logged.isEmpty(), "plain RRR or unrelated acknowledgment logged");
        parse(rx(ME, DX, "73", -8));
        check(logged.size() == 1, "directed acknowledgment after plain RRR ignored");
        signal.callToCallSign("OH2XYZ", 0, true, -5, 1200);
        finalMessage.extraInfo = "RR73";
        delivered(finalMessage, chosen, since);
        check(logged.size() == 1, "late callback logged the contact again");
        expect(1, "OH2XYZ", "OH2XYZ YL3ASK KO26");
    }

    private static void networkDelivery() throws Exception {
        var flex = new radio.yl3ask.ft8yl.flex.RadioUdpClient(0);
        var icom = new radio.yl3ask.ft8yl.icom.IcomUdpClient();
        try (var socket = new java.net.DatagramSocket(0, java.net.InetAddress.getByName("127.0.0.1"))) {
            socket.setSoTimeout(3000);
            AudioDelivery delivery = new AudioDelivery();
            delivery.expect(2);
            byte[] data = {42};
            flex.sendData(data, "127.0.0.1", socket.getLocalPort(), delivery);
            check(!delivery.complete(), "inactive socket counted");
            flex.setActivated(true);
            icom.setActivated(true);
            flex.sendData(data, "127.0.0.1", socket.getLocalPort(), delivery);
            var packet = new java.net.DatagramPacket(new byte[1], 1);
            socket.receive(packet);
            check(!delivery.complete(), "partial delivery counted");
            icom.sendData(data, "127.0.0.1", socket.getLocalPort(), delivery);
            socket.receive(packet);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (!delivery.complete() && System.nanoTime() < deadline) Thread.sleep(1);
            check(delivery.complete(), "socket writes were not counted");
        } finally {
            flex.setActivated(false);
            icom.setActivated(false);
        }
    }

    private static void fresh() {
        UtcTimer.now = 0;
        preferences().myCallsign = ME;
        preferences().myMaidenheadGrid = "KO26";
        preferences().autoFollowCQ = false;
        preferences().autoFollowCQOrder = 0;
        preferences().noReplyLimit = 0;
        preferences().stopAfterContact = false;
        preferences().huntCallsCq = true;
        preferences().callFirst = true;
        preferences().contestMode = false;
        preferences().synFrequency = false;
        GeneralVariables.QSL_Callsign_list.clear();
        GeneralVariables.clearHiddenCallsigns();
        logged.clear();
        OnDoTransmitted transmitted = (OnDoTransmitted) Proxy.newProxyInstance(
                OnDoTransmitted.class.getClassLoader(), new Class<?>[]{OnDoTransmitted.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "onBeforeTransmit":
                            if (scenario == TransmitLink.Outcome.MISSED)
                                throw new FT8TransmitSignal.KeySkipped("late key");
                            break;
                        case "onAfterTransmit":
                            releases++;
                            break;
                        case "onPrepareDigibrigTransmit":
                            if (scenario == TransmitLink.Outcome.MISSED)
                                throw new radio.yl3ask.ft8yl.digibrig.DigibrigConnector.SlotMissedException();
                            return controller.prepare((long) args[0], (int) args[1], RadioController.Policy.FIXED_DIAL);
                        case "onTransmitDigibrig":
                            if (failure != null && onKeyed == null) throw failure;
                            signal.keyed();
                            if (onKeyed != null) onKeyed.run();
                            if (failure != null) throw failure;
                            ((java.util.function.IntConsumer) args[3]).accept(50);
                            if (scenario == TransmitLink.Outcome.CANCELLED) signal.setTransmitting(false);
                            if (scenario == TransmitLink.Outcome.FAILED) throw new java.io.IOException("simulated failure");
                            break;
                        case "onTransmitByWifi":
                            AudioDelivery delivery = (AudioDelivery) args[1];
                            delivery.expect(2);
                            delivery.packetSent();
                            if (scenario == TransmitLink.Outcome.CANCELLED) signal.setTransmitting(false);
                            if (scenario != TransmitLink.Outcome.FAILED) delivery.packetSent();
                            break;
                    }
                    return method.getReturnType() == boolean.class ? false : null;
                });
        signal = new FT8TransmitSignal(new DatabaseOpr(), transmitted, logged::add);
        check(signal.sequential == 1, "transmitter should start in slot 1");
    }

    private static Ft8Message rx(String to, String from, String extra, int snr) {
        Ft8Message message = new Ft8Message(1, 0, to, from, extra);
        message.utcTime = 0;
        message.snr = snr;
        message.freq_hz = 1500;
        message.transmitState = RadioState.current();
        message.band = message.transmitState.band;
        return message;
    }

    private static void parse(Ft8Message... messages) {
        signal.parseMessages(messages.length == 0 ? 0 : messages[0].utcTime, Arrays.asList(messages), preferences(),
                RadioState.current());
    }

    private static void expect(int order, String target, String text) throws Exception {
        int actualOrder = pick().step;
        String actualTarget = pick().callsign();
        String actualText = signal.getFunctionCommand(actualOrder).getMessageText();
        if (actualOrder != order || !target.equals(actualTarget) || !text.equals(actualText)) {
            throw new AssertionError("expected " + order + " " + target + " [" + text + "], got "
                    + actualOrder + " " + actualTarget + " [" + actualText + "]");
        }
    }

    private static Object field(String name) throws Exception {
        Field field = FT8TransmitSignal.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(signal);
    }

    private static QsoBook.Pick pick() throws Exception {
        return (QsoBook.Pick) field("pick");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
