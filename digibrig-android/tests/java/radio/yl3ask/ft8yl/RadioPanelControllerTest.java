package radio.yl3ask.ft8yl;

import android.content.SharedPreferences;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import radio.yl3ask.ft8yl.hamlib.HamlibRig;
import radio.yl3ask.ft8yl.radio.RadioController;

/** RadioPanelController against a real HamlibRig on a fake native layer, without Android. */
public final class RadioPanelControllerTest {
    static final class Preferences implements SharedPreferences {
        final Map<String, Object> values = new HashMap<>();
        @Override public String getString(String k, String f) { return (String) values.getOrDefault(k, f); }
        @Override public long getLong(String k, long f) { return (Long) values.getOrDefault(k, f); }
        @Override public int getInt(String k, int f) { return (Integer) values.getOrDefault(k, f); }
        @Override public boolean getBoolean(String k, boolean f) { return (Boolean) values.getOrDefault(k, f); }
        @Override public Editor edit() {
            return new Editor() {
                @Override public Editor putString(String k, String v) { values.put(k, v); return this; }
                @Override public Editor putLong(String k, long v) { values.put(k, v); return this; }
                @Override public Editor putInt(String k, int v) { values.put(k, v); return this; }
                @Override public Editor putBoolean(String k, boolean v) { values.put(k, v); return this; }
                @Override public Editor remove(String k) { values.remove(k); return this; }
                @Override public void apply() { }
            };
        }
    }

    static final class Link implements RadioPanelController.Link {
        volatile HamlibRig rig;
        RadioController.Policy policy = RadioController.Policy.FIXED_DIAL;
        boolean connected = true;
        int invalidations;
        long frequency;
        Link(HamlibRig rig) { this.rig = rig; }
        // A link whose CAT session is gone throws, as HamlibLocalRig and DigibrigConnector do.
        @Override public HamlibRig hamlib() throws IOException {
            if (!connected) throw new IOException("Hamlib CAT session unavailable");
            return rig;
        }
        @Override public boolean isConnected() { return connected; }
        @Override public boolean catSettled() { return true; }
        @Override public void invalidatePreparedTransmit() { invalidations++; }
        @Override public RadioController.Policy txPolicy() { return policy; }
        @Override public void setTxPolicy(RadioController.Policy policy) { this.policy = policy; }
        @Override public void logCatTrace() { }
        @Override public long getFreq() { return frequency; }
        @Override public void setFreq(long hz) { frequency = hz; }
        @Override public boolean tuneNetworkReceive(long hz) { return false; }
    }

    static final class Host implements RadioPanelController.Host {
        volatile Link link;
        volatile long connection = 1;
        volatile boolean transmitting;
        volatile RadioPanelController.ReceiveControls controls;
        volatile int controlReads;
        final List<RadioPanelController.RadioPanelState> panels = new ArrayList<>();
        final List<String> errors = new ArrayList<>(), notices = new ArrayList<>();
        int prestaged;
        final Map<String, Preferences> preferences = new HashMap<>();
        @Override public RadioPanelController.Link link() { return link; }
        @Override public long connection() { return connection; }
        @Override public boolean closed() { return false; }
        @Override public boolean transmitting() { return transmitting; }
        @Override public boolean dialBusy() { return false; }
        @Override public void confirmReceive(RadioPanelController.Link owner, long hz,
                radio.yl3ask.ft8yl.spectrum.ReceiveSpectrum spectrum, boolean changed) {
            owner.setFreq(hz);
        }
        @Override public void invalidateDsp() { }
        @Override public synchronized void reportError(String message) { errors.add(message); }
        @Override public synchronized void notice(String message) { notices.add(message); }
        @Override public void post(Runnable task) { task.run(); }
        @Override public synchronized void prestage() { prestaged++; }
        @Override public synchronized void publish(RadioPanelController.RadioPanelState panel) { panels.add(panel); }
        @Override public void publishControls(RadioPanelController.ReceiveControls controls) {
            this.controls = controls;
            if (controls != null) controlReads++;
        }
        @Override public SharedPreferences preferences(String name) {
            return preferences.computeIfAbsent(name, n -> new Preferences());
        }
        synchronized RadioPanelController.RadioPanelState last() { return panels.isEmpty() ? null : panels.get(panels.size() - 1); }
    }

    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }

    private static void settle(RadioPanelController panel) throws Exception {
        panel.commands().submit(() -> { }).get(); // the command queue is single-threaded
    }

    public static void main(String[] args) throws Exception {
        Host host = new Host();
        RadioPanelController panel = new RadioPanelController(host);
        try {
            HamlibRig rig = new HamlibRig(1, "/dev/fake", -1);
            Link link = new Link(rig);
            host.link = link;
            panel.connected("usb/test", radio.yl3ask.ft8yl.digibrig.HamlibModels.parse(new String[]{"3088\tXiegu\tG90"}).get(0));

            // Reapply on connect confirms the route, which transmitting requires.
            try { panel.requireValidated(link); throw new AssertionError("transmit allowed before the route was confirmed"); }
            catch (IOException expected) { }
            setMode("CW");
            panel.reapplySettings(() -> true);
            settle(panel);
            check(!rig.read(false).rxMode.equals("CW"), "connecting did not set the mode");
            check(host.notices.isEmpty(), "setting up a new connection is not news: " + host.notices);
            panel.requireValidated(link);
            check(host.prestaged == 1, "confirming the route did not prestage the transmission");
            check(host.last() != null && host.last().hasRadio(), "reapply did not publish the panel");

            // Keying checks the confirmed route without another CAT poll.
            int reads = readCount();
            panel.requireValidated(link);
            check(readCount() == reads, "the key-time check polled the radio");

            // A write command, such as reapplying on demand, drops a transmit plan prepared before it.
            RadioController.Plan plan = rig.controller().prepare(7074000, 1500, RadioController.Policy.FIXED_DIAL);
            int invalidations = link.invalidations;
            panel.reapplySettings(() -> true);
            settle(panel);
            check(link.invalidations == invalidations + 1, "the prepared transmission was not invalidated");
            try { rig.controller().begin(plan); throw new AssertionError("a plan from before reapply keyed"); }
            catch (IOException expected) { }

            // Someone turned the mode on the radio itself: putting it back is worth telling.
            setMode("CW");
            panel.reapplySettings(() -> true);
            settle(panel);
            check(host.notices.equals(List.of("Radio settings restored")), "changed settings: " + host.notices);

            // The check before a prestaged transmission applies the same saved settings.
            check(panel.settingsCheck(() -> true).apply(rig) == RadioController.Policy.FIXED_DIAL,
                    "the prestage check returned another policy");
            try { panel.settingsCheck(() -> false).apply(rig); throw new AssertionError("a retired connection reapplied"); }
            catch (IOException expected) { }

            // A prestaged preparation reads each radio value once: the settings check and the plan
            // share their reads (a G90 answered 26 CAT queries for five values before).
            int separate = readCount();
            panel.settingsCheck(() -> true).apply(rig);
            rig.controller().prepare(7074000, 1500, RadioController.Policy.FIXED_DIAL);
            separate = readCount() - separate;
            int shared = readCount();
            rig.coalesceReads(() -> {
                panel.settingsCheck(() -> true).apply(rig);
                return rig.controller().prepare(7074000, 1500, RadioController.Policy.FIXED_DIAL);
            });
            shared = readCount() - shared;
            check(shared <= 3, "a preparation read the radio " + shared + " times (separately " + separate + ")");
            System.out.println("Preparation reads: " + separate + " separately, " + shared + " shared");
            // In split, a read also covers VFO B's dial and mode: still once each.
            setSplit(true);
            int splitSeparate = readCount();
            rig.read(true);
            rig.controller().prepare(7074000, 1500, RadioController.Policy.FIXED_DIAL);
            splitSeparate = readCount() - splitSeparate;
            int splitShared = readCount();
            rig.coalesceReads(() -> {
                rig.read(true);
                return rig.controller().prepare(7074000, 1500, RadioController.Policy.FIXED_DIAL);
            });
            splitShared = readCount() - splitShared;
            setSplit(false);
            check(splitShared <= 5, "a split preparation read the radio " + splitShared + " times (separately " + splitSeparate + ")");
            System.out.println("Split preparation reads: " + splitSeparate + " separately, " + splitShared + " shared");
            // Outside a preparation every read goes to the radio.
            int fresh = readCount();
            rig.getFrequency();
            rig.getFrequency();
            check(readCount() - fresh == 2, "a read outside a preparation was answered from memory");

            // Mode, AGC and RF gain: opened during a transmission they are read once it is over.
            host.transmitting = true;
            panel.refreshReceiveControls();
            settle(panel);
            check(host.controls == null, "CAT was read during a transmission");
            host.transmitting = false;
            panel.retryReceiveControls();
            settle(panel);
            check(host.controls != null, "a read dropped by a transmission was never made up for");
            int controlReads = host.controlReads;
            panel.retryReceiveControls();
            settle(panel);
            check(host.controlReads == controlReads, "controls that are known were read again");
            // Asking again keeps what is known while the radio transmits.
            host.transmitting = true;
            panel.refreshReceiveControls();
            settle(panel);
            check(host.controls != null, "opening the controls during a transmission lost them");
            host.transmitting = false;
            panel.connectionLost();
            check(host.controls == null, "a lost radio kept its controls");
            panel.retryReceiveControls();
            settle(panel);
            check(host.controls != null, "a returning radio did not get its controls back");
            panel.reapplySettings(() -> true);
            settle(panel);

            // A failed read keeps the last panel; the session is still there.
            RadioPanelController.RadioPanelState shown = host.last();
            setFail(true);
            panel.queue(r -> r.read(false), false);
            settle(panel);
            settle(panel); // the refresh it queues
            setFail(false);
            check(host.errors.size() == 1, "the failure was not reported");
            check(host.last() != null && host.last().sameSession(shown), "a failed read cleared the panel");

            // Losing the session clears it.
            link.connected = false;
            panel.queue(r -> { throw new IOException("gone"); }, false);
            settle(panel);
            check(host.last() == null, "a lost session kept its panel");

            // A snapshot from an earlier connection is refused, even at the same frequency.
            link.connected = true;
            panel.refresh();
            settle(panel);
            RadioPanelController.RadioPanelState old = host.last();
            host.connection = 2;
            try {
                panel.applyDial(old, false, 7074000, current -> null);
                throw new AssertionError("a stale snapshot tuned the radio");
            } catch (IOException expected) {
                check(expected.getMessage().contains("session"), expected.getMessage());
            }
            link.policy = RadioController.Policy.FAKE_IT;
            panel.refresh();
            settle(panel);
            check(host.last().policy == link.policy, "panel ignored the active link policy");

            // The serial transport can reconnect without replacing the outer link.
            host.connection = old.connection;
            java.util.concurrent.CountDownLatch gate = new java.util.concurrent.CountDownLatch(1);
            panel.commands().submit(() -> { gate.await(); return null; });
            java.util.concurrent.atomic.AtomicBoolean ran = new java.util.concurrent.atomic.AtomicBoolean();
            panel.queue(backend -> ran.set(true), false);
            link.rig = new HamlibRig(1, "/dev/replaced", -1);
            gate.countDown();
            settle(panel);
            check(!ran.get(), "queued CAT write followed the replacement");
            try { panel.requireValidated(link); throw new AssertionError("replacement inherited validation"); }
            catch (IOException expected) { }
            try {
                panel.applyDial(old, false, old.radio.rxHz, current -> null);
                throw new AssertionError("old panel tuned a replacement backend");
            } catch (IOException expected) { }
            panel.reapplySettings(() -> true);
            settle(panel);
            panel.requireValidated(link);
            check(link.policy == RadioController.Policy.FIXED_DIAL, "replacement kept the previous policy");
            check(!host.last().sameSession(old), "replacement kept the old panel identity");

            // Native network controls have no CAT backend and never inherit split policy.
            host.link = new Link(null);
            host.connection++;
            panel.disconnected();
            panel.refresh();
            settle(panel);
            check(host.last().hasRadio() && !host.last().cat && host.last().radio == null,
                    "an absent backend exposed CAT controls");
            try { panel.requireValidated(host.link); throw new AssertionError("missing backend validated"); }
            catch (IOException expected) { }
            System.out.println("Radio panel controller tests passed");
        } finally {
            panel.close();
        }
    }

    private static int readCount() throws Exception {
        java.lang.reflect.Field field = Class.forName("radio.yl3ask.ft8yl.hamlib.HamlibNative").getDeclaredField("reads");
        field.setAccessible(true);
        return field.getInt(null);
    }

    private static void setSplit(boolean on) throws Exception {
        java.lang.reflect.Field field = Class.forName("radio.yl3ask.ft8yl.hamlib.HamlibNative").getDeclaredField("split");
        field.setAccessible(true);
        field.setBoolean(null, on);
    }

    private static void setMode(String mode) throws Exception {
        java.lang.reflect.Field field = Class.forName("radio.yl3ask.ft8yl.hamlib.HamlibNative").getDeclaredField("mode");
        field.setAccessible(true);
        field.set(null, mode);
    }

    private static void setFail(boolean fail) throws Exception {
        java.lang.reflect.Field field = Class.forName("radio.yl3ask.ft8yl.hamlib.HamlibNative").getDeclaredField("fail");
        field.setAccessible(true);
        field.setBoolean(null, fail);
    }
}
