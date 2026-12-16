package radio.yl3ask.ft8yl;

import java.util.ArrayList;
import java.util.Collection;

/**
 * A bounded list of messages, oldest first. Readers get copies; rows are removed by identity, so
 * the same text decoded in two slots stays two rows. Its monitor is the history lock: hold it to
 * combine operations atomically.
 */
public final class MessageHistory {
    private final int limit;
    private final ArrayList<Ft8Message> rows = new ArrayList<>();

    public MessageHistory(int limit) { this.limit = limit; }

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
