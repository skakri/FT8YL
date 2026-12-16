package radio.yl3ask.ft8yl;

import radio.yl3ask.ft8yl.spectrum.ReceiveSpectrum;

/**
 * Confirmed operating state. Workers take one volatile read and retain that immutable value.
 * The active radio session owns the only writer. Main, CAT and startup threads serialize just
 * the publication here, never a device call, callback or DSP operation.
 */
public final class RadioState {
    public final long band;
    public final boolean isFT4, phoneMode;
    public final ReceiveSpectrum receiveSpectrum;
    public final long generation;
    // A dial-only change invalidates decode/TX, but the waterfall tags each hop with its own dial.
    public final long spectrumContext;
    private final Writer session;

    private RadioState(Writer session, long band, boolean ft4, boolean phone, ReceiveSpectrum spectrum,
                       long generation, long spectrumContext) {
        this.session = session;
        this.band = band;
        this.isFT4 = ft4;
        this.phoneMode = phone;
        this.receiveSpectrum = spectrum;
        this.generation = generation;
        this.spectrumContext = spectrumContext;
    }

    private static volatile RadioState latest =
            new RadioState(null, 14074000L, false, false, ReceiveSpectrum.AUDIO, 0, 0);

    public static RadioState current() { return latest; }

    /** Every transition publishes a fresh instance, including a return to the same settings. */
    public boolean isCurrent() { return latest == this; }
    public boolean sameSession(RadioState other) { return session == other.session; }

    public static synchronized Writer openSession() {
        Writer writer = new Writer();
        replaceSession(writer);
        return writer;
    }

    private static void replaceSession(Writer writer) {
        RadioState old = latest;
        latest = new RadioState(writer, old.band, old.isFT4, false, ReceiveSpectrum.AUDIO,
                old.generation + 1, old.spectrumContext + 1);
    }

    public static final class Writer implements AutoCloseable {
        private Writer() {}

        public boolean active() { return latest.session == this; }

        private boolean publish(long band, boolean ft4, boolean phone, ReceiveSpectrum spectrum, boolean reset) {
            RadioState old = latest;
            if (old.session != this) return false;
            reset |= old.isFT4 != ft4 || old.phoneMode != phone || old.receiveSpectrum != spectrum;
            if (!reset && old.band == band) return false;
            latest = new RadioState(this, band, ft4, phone, spectrum, old.generation + 1,
                    old.spectrumContext + (reset ? 1 : 0));
            return true;
        }

        public void restore(long band, boolean ft4) {
            synchronized (RadioState.class) {
                publish(band, ft4, false, ReceiveSpectrum.AUDIO, true);
            }
        }

        public void mode(boolean phone, boolean ft4) {
            synchronized (RadioState.class) {
                RadioState old = latest;
                publish(old.band, phone ? old.isFT4 : ft4, phone, old.receiveSpectrum, false);
            }
        }

        public boolean tune(long band) {
            synchronized (RadioState.class) {
                RadioState old = latest;
                return publish(band, old.isFT4, old.phoneMode, old.receiveSpectrum, false);
            }
        }

        public boolean receive(long band, ReceiveSpectrum spectrum, boolean routeChanged) {
            synchronized (RadioState.class) {
                RadioState old = latest;
                return publish(band, old.isFT4, old.phoneMode, spectrum, routeChanged);
            }
        }

        public void invalidate() {
            synchronized (RadioState.class) {
                RadioState old = latest;
                publish(old.band, old.isFT4, old.phoneMode, old.receiveSpectrum, true);
            }
        }

        public void disconnect() {
            synchronized (RadioState.class) {
                RadioState old = latest;
                publish(old.band, old.isFT4, old.phoneMode, ReceiveSpectrum.AUDIO, true);
            }
        }

        @Override public void close() {
            synchronized (RadioState.class) {
                if (active()) replaceSession(null);
            }
        }
    }
}
