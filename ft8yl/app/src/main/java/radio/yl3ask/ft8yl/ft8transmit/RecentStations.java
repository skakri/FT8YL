package radio.yl3ask.ft8yl.ft8transmit;

import java.util.HashMap;
import java.util.Map;

import radio.yl3ask.ft8yl.Ft8Message;

/**
 * What stations last sent us and the contacts we left, so calling one by hand continues from there.
 * Accessed only under the owning transmitter's QSO lock.
 */
final class RecentStations {
    static final long MEMORY_MS = FinishedContacts.MEMORY_MS;

    private static final class Entry<T> {
        final T value;
        final long at;

        Entry(T value, long at) {
            this.value = value;
            this.at = at;
        }
    }

    private final Map<String, Entry<Ft8Message>> heard = new HashMap<>();
    private final Map<String, Entry<Contact>> left = new HashMap<>();

    void heard(Ft8Message message, long now) { heard.put(message.getCallsignFrom(), new Entry<>(message, now)); }

    void left(Contact contact, long now) { left.put(contact.station.callsign, new Entry<>(contact, now)); }

    /** The station's last message to us, unless it has moved on since. */
    Ft8Message lastFrom(String station, long now) { return fresh(heard.get(station), now); }

    Contact contactWith(String station, long now) { return fresh(left.get(station), now); }

    void movedOn(String station) { heard.remove(station); }

    void dropExpired(long now) {
        heard.values().removeIf(e -> now - e.at > MEMORY_MS);
        left.values().removeIf(e -> now - e.at > MEMORY_MS);
    }

    void clear() {
        heard.clear();
        left.clear();
    }

    private static <T> T fresh(Entry<T> entry, long now) {
        return entry == null || now - entry.at > MEMORY_MS ? null : entry.value;
    }
}
