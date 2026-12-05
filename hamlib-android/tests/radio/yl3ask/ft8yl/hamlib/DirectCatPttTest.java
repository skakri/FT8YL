package radio.yl3ask.ft8yl.hamlib;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public final class DirectCatPttTest {
    private static final class Driver implements DirectCatPtt.Driver {
        final List<Boolean> calls = new ArrayList<>();
        boolean failOn;
        boolean failOff;
        @Override public void set(boolean on) throws IOException {
            calls.add(on);
            if ((on && failOn) || (!on && failOff)) throw new IOException(on ? "on" : "off");
        }
    }
    public static void main(String[] args) throws Exception {
        Driver driver = new Driver();
        DirectCatPtt ptt = new DirectCatPtt(driver);
        ptt.set(false);
        ptt.set(true);
        ptt.set(true);
        ptt.close();
        if (!driver.calls.equals(List.of(true, false))) throw new AssertionError(driver.calls);
        ptt.close();
        if (driver.calls.size() != 2) throw new AssertionError("duplicate release");

        driver = new Driver(); driver.failOn = true; ptt = new DirectCatPtt(driver);
        try { ptt.set(true); throw new AssertionError("key failure ignored"); }
        catch (IOException expected) { }
        if (!driver.calls.equals(List.of(true, false))) throw new AssertionError("missing fail-safe release");
        ptt.close();
        if (driver.calls.size() != 2) throw new AssertionError("release should be cleared on success");

        driver = new Driver(); driver.failOn = true; driver.failOff = true; ptt = new DirectCatPtt(driver);
        try { ptt.set(true); throw new AssertionError("key failure ignored"); }
        catch (IOException expected) {
            if (expected.getSuppressed().length != 1) throw new AssertionError("release failure lost");
        }
        driver.failOff = false;
        ptt.close();
        if (!driver.calls.equals(List.of(true, false, false))) throw new AssertionError("release was not retried");

        driver = new Driver(); ptt = new DirectCatPtt(driver); ptt.set(true); driver.failOff = true;
        try { ptt.close(); throw new AssertionError("close failure ignored"); }
        catch (IOException expected) { }
        try { ptt.set(true); throw new AssertionError("keyed with uncertain PTT state"); }
        catch (IOException expected) { }
        driver.failOff = false; ptt.close();
        if (!driver.calls.equals(List.of(true, false, false))) throw new AssertionError("close did not retry release");
    }
}
