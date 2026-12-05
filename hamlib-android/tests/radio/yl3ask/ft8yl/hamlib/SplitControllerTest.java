package radio.yl3ask.ft8yl.hamlib;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class SplitControllerTest {
    static final class FakeRig implements SplitController.Rig {
        long rx = 7074000, tx = 21074000;
        boolean split = true;
        String fail;
        final List<String> calls = new ArrayList<>();
        void call(String operation) throws IOException {
            calls.add(operation);
            if (operation.equals(fail)) throw new IOException(operation);
        }
        public boolean isSplit() throws IOException { call("getSplit"); return split; }
        public void enableSplit() throws IOException { call("enableSplit"); split = true; }
        public long readHz() throws IOException { call("getRx"); return rx; }
        public void setSplitHz(long hz) throws IOException { call("setTx"); tx = hz; split = false; }
        public long readSplitHz() throws IOException { call("getTx"); split = false; return tx; }
    }
    public static void main(String[] args) throws Exception {
        FakeRig rig = new FakeRig(); SplitController controller = new SplitController(rig);
        controller.transmit(7074000, 500, (audio, dial) -> {
            if (audio != 1500 || dial != 7073000 || !rig.split) throw new AssertionError("wrong transmit state");
            rig.calls.add("key");
        });
        List<String> expected = Arrays.asList("getSplit", "getRx", "enableSplit", "setTx", "getTx", "enableSplit", "getRx", "getSplit", "getTx", "enableSplit", "key");
        if (!rig.calls.equals(expected)) throw new AssertionError(rig.calls);
        for (String failing : Arrays.asList("getSplit", "getRx", "enableSplit", "setTx", "getTx")) {
            FakeRig broken = new FakeRig(); broken.fail = failing;
            try {
                new SplitController(broken).transmit(7074000, 2500, (a,b) -> { throw new AssertionError("keyed after " + failing); });
                throw new AssertionError("failure ignored: " + failing);
            } catch (IOException expectedFailure) { }
        }
        final FakeRig simplex = new FakeRig(); simplex.split = false;
        new SplitController(simplex).transmit(7074000, 1500, (audio,dial) -> {
            if (audio != 1500 || dial != 7074000 || simplex.split) throw new AssertionError("simplex changed");
        });
        FakeRig changed = new FakeRig(); SplitController guarded = new SplitController(changed);
        long tx = guarded.prepare(7074000, 1500);
        changed.split = false;
        try {
            guarded.verifyAndRun(7074000, tx, guarded.preparedSplit(), () -> { throw new AssertionError("keyed after split changed"); });
            throw new AssertionError("lost split not detected");
        } catch (IOException expectedFailure) { }
        FakeRig retuned = new FakeRig(); SplitController checked = new SplitController(retuned);
        long prepared = checked.prepare(7074000, 1500);
        retuned.tx = 21074000;
        try {
            checked.verifyAndRun(7074000, prepared, checked.preparedSplit(), () -> { throw new AssertionError("keyed after TX VFO changed"); });
            throw new AssertionError("changed TX VFO not detected");
        } catch (IOException expectedFailure) { }
    }
}
