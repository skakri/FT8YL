import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import radio.yl3ask.ft8yl.connector.HardwarePttLine;

public final class HardwarePttLineTest {
    interface Checked { void run() throws IOException; }
    static IOException fails(Checked action) throws Exception {
        try { action.run(); throw new AssertionError("expected failure"); }
        catch (IOException expected) { return expected; }
    }
    static final class Port implements HardwarePttLine.Port {
        final List<Boolean> calls = new ArrayList<>();
        boolean failKey;
        int failRelease;
        public void setAsserted(boolean asserted) throws IOException {
            calls.add(asserted);
            if (asserted && failKey) throw new IOException("key failed");
            if (!asserted && failRelease-- > 0) throw new IOException("release failed");
        }
    }
    public static void main(String[] args) throws Exception {
        Port p = new Port(); HardwarePttLine line = new HardwarePttLine(p);
        line.setKeyed(true); line.setKeyed(true); line.close(); line.close();
        if (!p.calls.equals(Arrays.asList(false, true, false))) throw new AssertionError(p.calls);
        fails(() -> line.setKeyed(true));

        Port keyError = new Port(); HardwarePttLine keyLine = new HardwarePttLine(keyError);
        keyError.failKey=true; keyError.failRelease=1;
        IOException failed=fails(() -> keyLine.setKeyed(true));
        if (failed.getSuppressed().length != 1) throw new AssertionError("missing release failure");
        keyLine.close();
        if (!keyError.calls.equals(Arrays.asList(false, true, false, false))) throw new AssertionError(keyError.calls);

        Port offError = new Port(); HardwarePttLine offLine = new HardwarePttLine(offError);
        offLine.setKeyed(true); offError.failRelease=1; fails(() -> offLine.setKeyed(false));
        offLine.close();
        if (!offError.calls.equals(Arrays.asList(false, true, false, false))) throw new AssertionError(offError.calls);

        Port closeError = new Port(); HardwarePttLine closeLine = new HardwarePttLine(closeError);
        closeLine.setKeyed(true); closeError.failRelease=1; fails(closeLine::close);
        if (!closeLine.isClosed()) throw new AssertionError("close failure left lease open");
        fails(() -> closeLine.setKeyed(true));

        Port initial = new Port(); initial.failRelease=1; fails(() -> new HardwarePttLine(initial));
    }
}
