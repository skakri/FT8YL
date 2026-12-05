package radio.yl3ask.ft8yl.hamlib;

import java.io.Closeable;
import java.io.IOException;

/** Tracks uncertain local CAT keys so orderly teardown attempts a release. */
final class DirectCatPtt implements Closeable {
    interface Driver { void set(boolean on) throws IOException; }
    private final Driver driver;
    private boolean possiblyKeyed;
    private boolean confirmedKeyed;

    DirectCatPtt(Driver driver) { this.driver = driver; }

    void set(boolean on) throws IOException {
        if (on && confirmedKeyed) return;
        if (!on && !possiblyKeyed) return;
        if (on && possiblyKeyed) throw new IOException("PTT state is uncertain; release it before keying");
        if (on) possiblyKeyed = true;
        else confirmedKeyed = false;
        try {
            driver.set(on);
            if (on) confirmedKeyed = true;
            else possiblyKeyed = false;
        } catch (IOException | RuntimeException failure) {
            if (on) {
                try { set(false); } catch (IOException | RuntimeException release) { failure.addSuppressed(release); }
            }
            throw failure;
        }
    }

    @Override public void close() throws IOException {
        if (possiblyKeyed) set(false);
    }
}
