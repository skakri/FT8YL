package radio.yl3ask.ft8yl;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;

/**
 * A bounded list of messages, oldest first. Readers get copies; rows are removed by identity, so
 * the same text decoded in two slots stays two rows. Its monitor is the history lock: hold it to
 * combine operations atomically.
 */
public final class MessageHistory {
    private final int limit;
    private final ArrayList<Ft8Message> rows = new ArrayList<>();

    public MessageHistory(int limit) { this.limit = limit; }

    /** One slot's decodes as the lists show them: by time offset, then frequency. */
    public static ArrayList<Ft8Message> slotRows(Collection<Ft8Message> decoded) {
        ArrayList<Ft8Message> sorted = new ArrayList<>(decoded);
        sorted.sort(Comparator.<Ft8Message>comparingDouble(m -> m.time_sec).thenComparingDouble(m -> m.freq_hz));
        return sorted;
    }

    public synchronized void add(Ft8Message message) {
        rows.add(message);
        trim();
    }

    public synchronized void addAll(Collection<Ft8Message> batch) {
        rows.addAll(batch);
        trim();
    }

    /** Removes this row, not an equal one; false if a trim or clear already dropped it. */
    public synchronized boolean remove(Ft8Message message) {
        for (int i = rows.size() - 1; i >= 0; i--) {
            if (rows.get(i) == message) {
                rows.remove(i);
                return true;
            }
        }
        return false;
    }

    /** Whether this row, not an equal one, is in the history. */
    public synchronized boolean contains(Ft8Message message) {
        for (int i = rows.size() - 1; i >= 0; i--) if (rows.get(i) == message) return true;
        return false;
    }

    public synchronized void clear() { rows.clear(); }

    public synchronized int size() { return rows.size(); }

    public synchronized ArrayList<Ft8Message> snapshot() { return new ArrayList<>(rows); }

    private void trim() {
        if (rows.size() > limit) rows.subList(0, rows.size() - limit).clear();
    }
}
