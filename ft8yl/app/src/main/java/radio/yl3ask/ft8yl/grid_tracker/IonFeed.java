package radio.yl3ask.ft8yl.grid_tracker;

import android.util.Log;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.function.Consumer;

/** Confined to a download worker. Neither radio startup nor local map rendering waits for this. */
final class IonFeed {
    interface Source { String fetch(long slot) throws IOException; }

    private static final int MAX_BYTES = 128 * 1024;
    private final File cache;
    private final Source source;
    private IonSnapshot current;

    IonFeed(File directory) {
        this(directory, slot -> SpaceWeather.download("https://propo.yl3ask.radio/api/ion/" + slot, MAX_BYTES));
    }

    IonFeed(File directory, Source source) {
        this.cache = new File(directory, "propotrack-ion.json");
        this.source = source;
    }

    void update(long now, Consumer<IonSnapshot> publish) {
        if (current == null) {
            current = IonSnapshot.EMPTY;
            try {
                if (cache.isFile() && cache.length() <= MAX_BYTES) {
                    current = IonSnapshot.parse(new String(Files.readAllBytes(cache.toPath()), StandardCharsets.UTF_8), now);
                }
            } catch (IOException ignored) { /* Cache eviction is normal. */ }
        }
        if (current.usable(now)) publish.accept(current);
        long slot = now - now % IonSnapshot.SLOT;
        for (int i = 0; i < 3; i++, slot -= IonSnapshot.SLOT) {
            if (Thread.currentThread().isInterrupted() || (current.time <= now && slot <= current.time)) return;
            try {
                String text = source.fetch(slot);
                if (Thread.currentThread().isInterrupted()) return;
                IonSnapshot next = IonSnapshot.parse(text, now);
                if (next.time != slot || !next.usable(now)) continue;
                current = next;
                publish.accept(next);
                File tmp = File.createTempFile("ion", ".tmp", cache.getParentFile());
                try {
                    Files.write(tmp.toPath(), text.getBytes(StandardCharsets.UTF_8));
                    Files.move(tmp.toPath(), cache.toPath(), StandardCopyOption.ATOMIC_MOVE);
                } finally {
                    tmp.delete();
                }
                return;
            } catch (FileNotFoundException pending) {
                // A new ten-minute slot can take a minute or two to reach the edge.
            } catch (IOException | RuntimeException unavailable) {
                Log.i("IonFeed", "Using local propagation inputs (" + unavailable.getMessage() + ")");
                return;
            }
        }
    }
}
