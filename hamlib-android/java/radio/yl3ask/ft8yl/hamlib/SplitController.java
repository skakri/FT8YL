package radio.yl3ask.ft8yl.hamlib;

import java.io.IOException;

/** Serializes the split-frequency sequence used by WSJT-X's Hamlib transceiver. */
public final class SplitController {
    public interface Rig {
        boolean isSplit() throws IOException;
        default boolean readSplitForPreparation() throws IOException { return isSplit(); }
        void enableSplit() throws IOException;
        long readHz() throws IOException;
        void setSplitHz(long hz) throws IOException;
        long readSplitHz() throws IOException;
    }
    public interface CheckedWork { void run() throws IOException; }
    public interface KeyedWork { void transmit(int audioHz, long txDialHz) throws IOException; }
    private final Rig rig;
    private boolean preparedSplit;
    public SplitController(Rig rig) { this.rig = rig; }

    public long prepare(long receiveHz, int requestedAudioHz) throws IOException {
        synchronized (rig) {
            if (receiveHz <= 0 || requestedAudioHz < 200 || requestedAudioHz > 3000)
                throw new IOException("Invalid FT8 frequency");
            boolean split = rig.readSplitForPreparation();
            preparedSplit = split;
            if (rig.readHz() != receiveHz) throw new IOException("Radio receive frequency changed");
            if (!split) return receiveHz;
            long transmitHz = receiveHz + (requestedAudioHz / 500) * 500 - 1500;
            // WSJT-X establishes Hamlib's TX VFO before setting its frequency,
            // then enables split again after VFO operations, which can disable it.
            rig.enableSplit();
            rig.setSplitHz(transmitHz);
            if (rig.readSplitHz() != transmitHz) throw new IOException("Radio transmit frequency did not match");
            rig.enableSplit();
            return transmitHz;
        }
    }
    public boolean preparedSplit() { return preparedSplit; }
    public void verifyAndRun(long receiveHz, long transmitHz, boolean expectedSplit, CheckedWork work) throws IOException {
        synchronized (rig) {
            if (rig.readHz() != receiveHz) throw new IOException("Radio receive frequency changed");
            boolean split = rig.isSplit();
            if (split != expectedSplit || (!split && transmitHz != receiveHz))
                throw new IOException("Radio split changed");
            if (split) {
                if (rig.readSplitHz() != transmitHz) throw new IOException("Radio transmit frequency changed");
                // Reading the other VFO can itself disable split on some radios.
                rig.enableSplit();
            }
            work.run();
        }
    }
    public void transmit(long receiveHz, int requestedAudioHz, KeyedWork work) throws IOException {
        synchronized (rig) {
            long tx = prepare(receiveHz, requestedAudioHz);
            verifyAndRun(receiveHz, tx, preparedSplit, () -> work.transmit((int)(requestedAudioHz + receiveHz - tx), tx));
        }
    }
}
