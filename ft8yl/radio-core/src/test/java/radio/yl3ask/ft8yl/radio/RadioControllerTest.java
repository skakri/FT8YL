package radio.yl3ask.ft8yl.radio;

import java.io.IOException;
import radio.yl3ask.ft8yl.radio.RadioController.Policy;
import radio.yl3ask.ft8yl.radio.RadioController.Split;
import radio.yl3ask.ft8yl.radio.RadioController.State;

public final class RadioControllerTest {
    private static final long RX = 7074000;
    private static final long TX = 7075000;

    static final class Fake implements RadioController.Backend {
        State state = new State(1, 2, RX, TX, Split.ON);
        int writes;
        boolean rejectNextWrite;
        int failReads;
        int failReadsAfterReject; // reads that fail once a rejected write has gone out
        int reads;
        boolean switchSplit;
        long dialError;

        @Override public State read(boolean preparing) throws IOException {
            if (failReads > 0) { failReads--; throw new IOException("No CAT reply after unkey"); }
            reads++;
            return state;
        }
        @Override public void writeSimplex(long hz) throws IOException {
            writes++;
            hz += dialError;
            dialError = 0;
            state = switchSplit ? new State(1, 2, hz, TX, Split.ON) : new State(state.rxVfo, state.rxVfo, hz, hz, Split.OFF, state.rxMode, state.rxMode);
            lostAcknowledgement();
        }
        @Override public void writeTx(State route, long hz) throws IOException {
            writes++;
            state = new State(route.rxVfo, route.txVfo, route.rxHz, hz, route.split);
            lostAcknowledgement();
        }
        private void lostAcknowledgement() throws IOException {
            if (rejectNextWrite) {
                rejectNextWrite = false;
                failReads = failReadsAfterReject;
                failReadsAfterReject = 0;
                throw new IOException("Acknowledgement lost after write");
            }
        }
    }

    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }

    private static void rejects(RadioController.Work work) throws IOException {
        try {
            work.run();
            throw new AssertionError("Unexpected success");
        } catch (IOException expected) { }
    }

    public static void main(String[] args) throws IOException {
        Fake rig = new Fake();
        RadioController radio = new RadioController(rig);
        RadioController.Plan simplex;
        rig.state = new State(1, 0, RX, 0, Split.OFF);
        simplex = radio.prepare(RX, 700.25f, Policy.CENTER_TONE);
        check(simplex.rfHz == RX + 700.25, "simplex RF");
        radio.transmit(simplex, () -> check(rig.writes == 0, "simplex write"));

        check(RadioController.centeredDial(RX, 1096) == 7073500, "automatic dial preview");
        RadioController.Plan fake = radio.prepare(RX, 700.25f, Policy.FAKE_IT);
        check(fake.rfHz == RX + 700.25 && fake.audioHz == 1700.25f, "Fake It RF preserved");
        check(rig.state.rxHz == RX, "Fake It must not tune during preparation");
        radio.transmit(fake, () -> check(rig.state.rxHz == RX - 1000 && rig.state.split == Split.OFF,
                "Fake It uses the active dial"));
        check(rig.state.rxHz == RX, "Fake It restore");

        RadioController.Plan quick = radio.prepare(RX, 700, Policy.FAKE_IT);
        int reads = rig.reads;
        try (RadioController.Attempt attempt = radio.begin(quick)) {
            check(rig.reads - reads == 2,
                    "Fake It keying should verify the route after tuning");
        }
        check(rig.state.rxHz == RX, "Fake It restore after a quick check");
        RadioController.Plan misread = radio.prepare(RX, 700, Policy.FAKE_IT);
        rig.switchSplit = true;
        rejects(() -> radio.begin(misread));
        check(rig.state.split == Split.ON, "preserve a changed route");
        rig.switchSplit = false;
        rig.state = new State(1, 0, RX, 0, Split.OFF);
        RadioController.Plan wrongDial = radio.prepare(RX, 700, Policy.FAKE_IT);
        rig.dialError = 10;
        rejects(() -> radio.begin(wrongDial));
        rig.dialError = 0;
        check(rig.state.rxHz == RX - 990, "preserve a manual dial change");
        rig.state = new State(1, 0, RX, 0, Split.OFF);
        rejects(() -> radio.transmit(radio.prepare(RX, 2300, Policy.FAKE_IT), () -> {
            throw new IOException("cancelled");
        }));
        check(rig.state.rxHz == RX, "Fake It restore on cancellation");
        radio.transmit(radio.prepare(RX, 700, Policy.FAKE_IT), () -> rig.writeSimplex(RX + 123));
        check(rig.state.rxHz == RX + 123, "Fake It preserves manual retune");
        rig.state = new State(1, 2, RX, TX, Split.ON);
        rejects(() -> radio.prepare(RX, 700, Policy.FAKE_IT));

        for (long rxVfo : new long[]{1, 2}) {
            long txVfo = 3 - rxVfo;
            rig.state = new State(rxVfo, txVfo, RX, TX, Split.ON);
            RadioController.Plan fixed = radio.prepare(RX, 700.25f, Policy.FIXED_DIAL);
            check(fixed.rfHz == TX + 700.25, "fixed split RF");
            int writes = rig.writes;
            radio.transmit(fixed, () -> check(rig.writes == writes, "fixed split write"));
            rejects(() -> radio.begin(fixed));

            RadioController.Plan center = radio.prepare(RX, 700.25f, Policy.CENTER_TONE);
            check(center.rfHz == RX + 700.25, "centered split RF");
            check(rig.state.txHz == TX, "temporary write before begin");
            radio.transmit(center, () -> check(rig.state.txHz == 7073000, "centered split dial"));
            check(rig.state.txHz == 7073000, "the next transmission rewrites the TX dial, so leave it");
            int centered = rig.writes;
            radio.transmit(radio.prepare(RX, 700, Policy.CENTER_TONE), () -> {});
            check(rig.writes == centered, "an unchanged centered dial needs no write");

            rig.state = new State(rxVfo, txVfo, RX, TX, Split.ON);
            RadioController.Plan partial = radio.prepare(RX, 700, Policy.CENTER_TONE);
            rig.rejectNextWrite = true;
            try {
                radio.begin(partial);
                throw new AssertionError("begin accepted a lost write");
            } catch (RadioController.DialUncertainException uncertain) {
                throw new AssertionError("a split TX dial has nothing to restore");
            } catch (IOException expected) { }

            RadioController.Plan swapped = radio.prepare(RX, 700, Policy.FIXED_DIAL);
            rig.state = new State(txVfo, rxVfo, RX, TX + 100, Split.ON);
            rejects(() -> radio.begin(swapped));
            rejects(() -> new RadioController(rig).begin(radio.prepare(RX, 700, Policy.FIXED_DIAL)));
        }
        rig.state = new State(1, 2, RX, TX, Split.ON);
        RadioController.Plan stale = radio.prepare(RX, 700, Policy.FIXED_DIAL);
        radio.invalidatePlans();
        rejects(() -> radio.begin(stale));

        RadioController.Plan delayed = radio.prepare(RX, 700, Policy.CENTER_TONE);
        try (RadioController.Attempt attempt = radio.begin(delayed)) {
            rig.state = new State(2, 1, RX, delayed.txDialHz, Split.ON);
            rejects(attempt::verify);
        }
        check(rig.state.rxVfo == 2 && rig.state.txHz == delayed.txDialHz,
                "a changed route must not be restored using the old VFOs");

        rig.state = new State(1, 0, RX, 0, Split.OFF);
        RadioController.Plan unanswered = radio.prepare(RX, 700, Policy.FAKE_IT);
        RadioController.Attempt retry = radio.begin(unanswered);
        rig.failReads = 1;
        rejects(retry::close);
        check(rig.state.rxHz == unanswered.txDialHz, "failed restore leaves the temporary dial");
        retry.close();
        check(rig.state.rxHz == RX, "a failed restore can be retried");

        RadioController.Plan orphaned = radio.prepare(RX, 700, Policy.FAKE_IT);
        radio.begin(orphaned);
        new RadioController(rig).restoreDial(orphaned.state, orphaned.txDialHz);
        check(rig.state.rxHz == RX, "a new session restores an orphaned temporary dial");

        // begin() failing before any write is not ours to undo: the operator may have tuned the TX
        // dial to exactly the planned temporary frequency.
        rig.state = new State(1, 2, RX, TX, Split.ON);
        RadioController.Plan overtaken = radio.prepare(RX, 700, Policy.CENTER_TONE);
        rig.state = new State(1, 2, RX, overtaken.txDialHz, Split.ON);
        int writesBefore = rig.writes;
        try {
            radio.begin(overtaken);
            throw new AssertionError("begin accepted a changed dial");
        } catch (RadioController.DialUncertainException wrong) {
            throw new AssertionError("a failure before writing was reported as an uncertain dial");
        } catch (IOException expected) {
            check(rig.writes == writesBefore, "begin wrote to a radio whose dial had changed");
        }

        // A write whose acknowledgement is lost, and a restore that cannot be confirmed: uncertain.
        rig.state = new State(1, 0, RX, 0, Split.OFF);
        RadioController.Plan lost = radio.prepare(RX, 700, Policy.FAKE_IT);
        rig.rejectNextWrite = true;
        rig.failReadsAfterReject = 1;
        try {
            radio.begin(lost);
            throw new AssertionError("begin accepted a lost write");
        } catch (RadioController.DialUncertainException uncertain) {
            check(uncertain.plan == lost && rig.state.rxHz == lost.txDialHz, "uncertain dial not reported with its plan");
        }
        radio.restoreDial(lost.state, lost.txDialHz);
        check(rig.state.rxHz == RX, "an uncertain dial is restored on the next try");

        rig.state = new State(0, 0, RX, 0, Split.UNKNOWN);
        rejects(() -> radio.prepare(RX, 700, Policy.FIXED_DIAL));
        rig.state = new State(1, 2, RX, TX, Split.ON, "USB", "LSB");
        rejects(() -> radio.prepare(RX, 700, Policy.FIXED_DIAL));
        check(DialFrequency.format(7074000).equals("07.074000"), "dial formatting");
        check(DialFrequency.parse("14.074005") == 14074005, "manual tuning precision");
        check(DialFrequency.stepForDigit("07.074000", 3) == 100000, "tenths of MHz");
        check(DialFrequency.adjust(7099000, 1000, 1) == 7100000, "dial carry");
        check(DialFrequency.adjust(7100000, 1000, -1) == 7099000, "dial borrow");
        check(DialFrequency.waterfallOffset(7074000, 7074100, 1, 3000, 600) == -20,
                "a 100 Hz USB tune moves history 20 px left");
        check(DialFrequency.waterfallOffset(7074000, 7074100, -1, 3000, 600) == 20,
                "a 100 Hz LSB tune moves history 20 px right");
        check(DialFrequency.waterfallOffset(7074100, 7074100, 1, 3000, 600) == 0,
                "rows already at the current dial stay in place");
        for (int sideband : new int[]{1, -1}) {
            for (int width : new int[]{1080, 2340}) {
                for (float dx : new float[]{-56, 56, width / 2f}) {
                    long target = DialFrequency.tuneWaterfall(RX, dx, width, 3000, sideband);
                    check(Math.abs(DialFrequency.waterfallOffset(RX, target, sideband, 3000, width) - dx) <= .5,
                            "trace follows finger within rounding error");
                }
            }
            long right = DialFrequency.tuneWaterfall(7074000, 20, 600, 3000, sideband);
            long left = DialFrequency.tuneWaterfall(7074000, -20, 600, 3000, sideband);
            check(DialFrequency.waterfallOffset(7074000, right, sideband, 3000, 600) == 20,
                    "rightward drag moves traces right");
            check(DialFrequency.waterfallOffset(7074000, left, sideband, 3000, 600) == -20,
                    "leftward drag moves traces left");
        }
        check(DialFrequency.tuneWaterfall(RX, 100, 1000, 5000, 0) == RX + 500,
                "audio-only drag tunes the dial directly");
        check(DialFrequency.waterfallOffset(RX, RX + 500, 0, 5000, 1000) == 0,
                "AM history stays on the audio scale after retuning");
        DialUpdates<Long> updates = new DialUpdates<>();
        check(updates.offer(7074000L, 10) == 0, "initial update");
        check(updates.take(10) == 7074000L, "initial value");
        check(updates.offer(7074010L, 30) == -1, "one CAT worker");
        check(updates.offer(7074050L, 35) == -1, "newest value replaces queued value");
        check(updates.complete(40) == 70, "rate limit");
        check(updates.take(110) == 7074050L, "trailing value");
        check(updates.complete(130) == -1, "idle completion");
        check(updates.offer(7074070L, 150) == 60, "rate limit across separate gestures");
        updates.discard();
        check(updates.take(210) == null, "session cancellation");
        updates.offer(7074100L, 220);
        check(updates.takeMatching(hz -> hz < 7074000) == null && updates.hasPending(),
                "a target on a different route waits for its own preflight");
        updates.offer(7074200L, 225);
        check(updates.takeMatching(hz -> hz >= 7074000) == 7074200L && !updates.hasPending(),
                "the newest compatible target reuses the preflight");
        check(updates.complete(230) == -1, "an adopted target is not written twice");

        updates.offer(7074100L, 400, true);
        updates.take(400);
        check(updates.preview() == 7074100L, "next drag starts at the in-flight target");
        updates.offer(updates.preview() + 100, 430, true);
        updates.takeMatching(hz -> true);
        updates.complete(470);
        check(updates.preview() == 7074200L && updates.previewTime() == 430,
                "CAT completion leaves the latest preview until settlement");
        updates.clearPreview();
        check(updates.preview() == null, "failure or settlement restores confirmed dial");
        updates.offer(7074300L, 500, true);
        updates.discard();
        check(updates.preview() == null && !updates.hasPending(), "disconnect drops stale targets");
        System.out.println("Radio controller tests passed");
    }
}
