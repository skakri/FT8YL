package radio.yl3ask.ft8yl.ft8transmit;

import java.util.ArrayList;
import java.util.List;

/**
 * Contacts whose final message we sent, kept a while in case the other station missed it and
 * asks again. Accessed only under the owning transmitter's QSO lock.
 */
final class FinishedContacts {
    static final long MEMORY_MS = 3 * 60_000L;
    private final List<Contact> contacts = new ArrayList<>();

    /** Our final message, or a repeat for a finished contact, went out. */
    void sent(Contact contact, long now) {
        forget(contact.station.callsign);
        contact.finals++;
        contact.finishedAt = now;
        contacts.add(contact);
    }

    Contact get(String station) {
        for (Contact contact : contacts) if (contact.station.callsign.equalsIgnoreCase(station)) return contact;
        return null;
    }

    Contact forget(String station) {
        Contact contact = get(station);
        contacts.remove(contact);
        return contact;
    }

    void dropExpired(long now) {
        contacts.removeIf(c -> now - c.finishedAt > MEMORY_MS);
    }

    void clear() { contacts.clear(); }
}
