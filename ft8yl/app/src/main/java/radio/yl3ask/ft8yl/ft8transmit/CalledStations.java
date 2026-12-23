package radio.yl3ask.ft8yl.ft8transmit;

import java.util.ArrayList;
import java.util.List;

/**
 * Stations we were calling and put aside, because they were working someone else or a caller came
 * first. The longest waiting is called again first. Accessed only under the owning transmitter's
 * QSO lock.
 */
final class CalledStations {
    static final long MEMORY_MS = 5 * 60_000L;

    private static final class Entry {
        final Contact contact;
        long heard;
        boolean busy, freed;

        Entry(Contact contact, boolean busy, long now) {
            this.contact = contact;
            this.busy = busy;
            heard = now;
        }
    }

    interface Activity {
        /** Whether the station is working someone else; null when this decode does not tell. */
        Boolean busy(Contact contact);
    }

    private final List<Entry> entries = new ArrayList<>();

    void add(Contact contact, boolean busy, long now) {
        remove(contact.station.callsign);
        entries.add(new Entry(contact, busy, now));
    }

    void remove(String station) {
        entries.removeIf(e -> e.contact.station.callsign.equalsIgnoreCase(station));
    }

    void clear() { entries.clear(); }

    /** Drop stations not heard for a while and take in a decode. */
    void update(Activity activity, long now) {
        entries.removeIf(e -> now - e.heard > MEMORY_MS);
        for (Entry entry : entries) {
            Boolean busy = activity.busy(entry.contact);
            entry.freed = entry.busy && Boolean.FALSE.equals(busy);
            if (busy == null) continue;
            entry.busy = busy;
            entry.heard = now;
        }
    }

    /** The longest waiting station that is free, or only one that became free in this decode. */
    Contact poll(boolean justFreed) {
        for (Entry entry : entries) {
            if (justFreed ? !entry.freed : entry.busy) continue;
            entries.remove(entry);
            return entry.contact;
        }
        return null;
    }
}
