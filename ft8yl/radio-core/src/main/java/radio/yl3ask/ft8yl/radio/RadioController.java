package radio.yl3ask.ft8yl.radio;

import java.io.IOException;
import java.util.Objects;

/** Frequency planning and CAT transactions for one physical radio session. */
public final class RadioController {
    public enum Policy { FIXED_DIAL, CENTER_TONE, FAKE_IT }
    public enum Split { OFF, ON, UNKNOWN }

    public static final class State {
        public final long rxVfo, txVfo, rxHz, txHz;
        public final Split split;
        public final String rxMode, txMode;

        public State(long rxVfo, long txVfo, long rxHz, long txHz, Split split) {
            this(rxVfo, txVfo, rxHz, txHz, split, "", "");
        }

        public State(long rxVfo, long txVfo, long rxHz, long txHz, Split split,
                     String rxMode, String txMode) {
            this.rxVfo = rxVfo;
            this.txVfo = split == Split.OFF ? rxVfo : txVfo;
            this.rxHz = rxHz;
            this.txHz = split == Split.OFF ? rxHz : txHz;
            this.split = Objects.requireNonNull(split);
            this.rxMode = Objects.requireNonNull(rxMode);
            this.txMode = split == Split.OFF ? rxMode : Objects.requireNonNull(txMode);
        }

        public boolean sameRoute(State other) {
            return split == other.split && rxVfo == other.rxVfo && txVfo == other.txVfo;
        }

        public boolean sameState(State other) {
            return sameRoute(other) && rxHz == other.rxHz && txHz == other.txHz
                    && rxMode.equals(other.rxMode) && txMode.equals(other.txMode);
        }
    }

    public interface Backend {
        State read(boolean preparing) throws IOException;
        /** The active dial alone, in as few CAT exchanges as the backend allows. */
        default long readDial() throws IOException { return read(false).rxHz; }
        void writeTx(State route, long hz) throws IOException;
        default void writeSimplex(long hz) throws IOException {
            throw new IOException("Temporary simplex tuning unavailable");
        }
        /** Backends that must switch VFOs can check, write and verify in a single visit.
         * Return false only if unsupported. Mark the write before sending it, in case the ACK is lost. */
        default boolean changeSplitDial(State original, long temporary, boolean restoring,
                                        Runnable markWrite) throws IOException { return false; }
    }

    public static final class Plan {
        public final State state;
        public final Policy policy;
        public final long txDialHz;
        public final float audioHz;
        public final double rfHz;
        private final RadioController owner;
        private final long revision;
        private boolean consumed;

        private Plan(RadioController owner, State state, Policy policy, long dial, float audioHz) {
            this.owner = owner;
            revision = owner.revision;
            this.state = state;
            this.policy = policy;
            txDialHz = dial;
            this.audioHz = audioHz;
            rfHz = dial + (double) audioHz;
        }
    }

    public interface Work { void run() throws IOException; }

    private final Backend radio;
    private long revision;
    private State requiredRoute;

    public void requireRoute(State confirmed) {
        synchronized (radio) {
            requiredRoute = Objects.requireNonNull(confirmed);
            revision++;
        }
    }

    public RadioController(Backend radio) { this.radio = Objects.requireNonNull(radio); }

    public void invalidatePlans() {
        synchronized (radio) { revision++; }
    }

    /** Shared by the settings preview and the actual transmit plan. */
    public static long centeredDial(long rxHz, float offset) {
        return rxHz + (Math.round(offset) / 500) * 500L - 1500;
    }

    public Plan prepare(long rxHz, float offset, Policy policy) throws IOException {
        synchronized (radio) {
            State state = radio.read(true);
            if (requiredRoute != null && !requiredRoute.sameRoute(state))
                throw new IOException("Radio route changed. Confirm split settings before transmitting");
            if (rxHz <= 0 || state.rxHz != rxHz) throw new IOException("Radio receive frequency changed");
            if (state.split == Split.ON && state.txVfo == 0)
                throw new IOException("Split is on, but the radio does not report which VFO transmits."
                        + " Choose the RX / TX pair in the radio settings");
            if (state.split == Split.UNKNOWN || state.txHz <= 0)
                throw new IOException("Radio transmit route could not be verified");
            if (!state.txMode.isEmpty() && !"USB".equals(state.txMode) && !"PKTUSB".equals(state.txMode))
                throw new IOException("Set the radio to USB or data USB before transmitting");
            if (policy == Policy.FAKE_IT && state.split != Split.OFF)
                throw new IOException("Turn radio split off before using Fake It");
            long tx = state.txHz;
            float audio = offset;
            if (policy == Policy.FAKE_IT || (state.split == Split.ON && policy == Policy.CENTER_TONE)) {
                tx = centeredDial(rxHz, offset);
                audio = offset + (rxHz - tx);
            }
            if (tx <= 0 || !Float.isFinite(audio) || audio < 200 || audio > 3000)
                throw new IOException("Transmit tone is outside 200–3000 Hz");
            return new Plan(this, state, policy, tx, audio);
        }
    }

    /**
     * begin() wrote the temporary TX dial and could not confirm the original back: only then is a
     * later {@link #restoreDial} ours to do. A failure before any write is a plain IOException,
     * since the dial may since be the operator's.
     */
    public static final class DialUncertainException extends IOException {
        private static final long serialVersionUID = 1L;
        public final transient Plan plan; // never serialized; only read by the rig that caught it

        DialUncertainException(Plan plan, Throwable cause) {
            super(cause.getMessage(), cause);
            this.plan = plan;
        }
    }

    /** Verify the route and apply any temporary dial immediately before keying. */
    public Attempt begin(Plan plan) throws IOException {
        synchronized (radio) {
            if (plan.owner != this || plan.revision != revision || plan.consumed) throw new IOException("Transmit preparation expired");
            plan.consumed = true;
            Attempt attempt = new Attempt(plan);
            try {
                boolean change = plan.txDialHz != plan.state.txHz;
                if (change && plan.state.split == Split.ON && radio.changeSplitDial(
                        plan.state, plan.txDialHz, false, () -> attempt.wrote = true)) return attempt;
                if (!plan.state.sameState(radio.read(false)))
                    throw new IOException("Radio route or dial changed before transmit");
                if (change) {
                    attempt.wrote = true;
                    if (plan.policy == Policy.FAKE_IT) {
                        radio.writeSimplex(plan.txDialHz);
                        // Mode and split were read just before, and a dial write cannot change
                        // them. Confirming only the dial saves two CAT round trips before keying.
                        if (radio.readDial() != plan.txDialHz)
                            throw new IOException("Radio transmit route or dial did not match");
                    } else {
                        radio.writeTx(plan.state, plan.txDialHz);
                        attempt.verify();
                    }
                }
                return attempt;
            } catch (IOException | RuntimeException error) {
                try {
                    attempt.close();
                } catch (IOException restoreError) {
                    DialUncertainException uncertain = new DialUncertainException(plan, error);
                    uncertain.addSuppressed(restoreError);
                    throw uncertain;
                }
                throw error;
            }
        }
    }

    public final class Attempt implements AutoCloseable {
        private final Plan plan;
        private boolean closed, wrote;

        private Attempt(Plan plan) { this.plan = plan; }

        public void verify() throws IOException {
            synchronized (radio) {
                State expected = new State(plan.state.rxVfo, plan.state.txVfo,
                        plan.policy == Policy.FAKE_IT ? plan.txDialHz : plan.state.rxHz,
                        plan.txDialHz, plan.state.split, plan.state.rxMode, plan.state.txMode);
                if (closed || plan.revision != revision || !expected.sameState(radio.read(false)))
                    throw new IOException("Radio transmit route or dial did not match");
            }
        }

        public Plan plan() { return plan; }

        /** Stays open if the restore fails, so it can be retried. */
        @Override public void close() throws IOException {
            synchronized (radio) {
                if (closed) return;
                if (wrote) restoreDial(plan.state, plan.txDialHz);
                closed = true;
            }
        }
    }

    /**
     * Put back the original TX dial if the radio still shows the temporary one on the
     * original route. Works from any controller of the same radio, e.g. after a reconnect.
     */
    public void restoreDial(State original, long temporaryHz) throws IOException {
        synchronized (radio) {
            if (temporaryHz == original.txHz) return;
            if (original.split == Split.ON && radio.changeSplitDial(original, temporaryHz, true, () -> {})) return;
            State current = radio.read(false);
            if (!original.sameRoute(current)) return;
            if (original.split == Split.OFF) {
                if (current.rxHz != temporaryHz) return;
                radio.writeSimplex(original.rxHz);
                if (!original.sameState(radio.read(false)))
                    throw new IOException("Original receive dial could not be restored");
                return;
            }
            if (current.rxHz != original.rxHz) return;
            if (current.txHz != temporaryHz) return;
            radio.writeTx(original, original.txHz);
            if (!original.sameState(radio.read(false)))
                throw new IOException("Original transmit dial could not be restored");
        }
    }

    public void transmit(Plan plan, Work work) throws IOException {
        synchronized (radio) {
            Attempt attempt = begin(plan);
            try (attempt) {
                work.run();
            }
        }
    }
}
