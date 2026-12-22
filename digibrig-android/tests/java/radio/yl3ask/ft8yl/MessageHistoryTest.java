package radio.yl3ask.ft8yl;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** MessageHistory and QthLookup: the rules the decode and Calling lists rely on. */
public final class MessageHistoryTest {
    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }

    private static List<Ft8Message> batch(int slot, int size) {
        List<Ft8Message> rows = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            Ft8Message message = new Ft8Message("CQ", "YL" + i, "KO26");
            message.utcTime = slot * 15000L;
            rows.add(message);
        }
        return rows;
    }

    public static void main(String[] args) throws Exception {
        // A slot is shown by time offset, then frequency; the decoder's own list keeps its order.
        List<Ft8Message> decoded = batch(1, 4);
        float[][] offsets = {{0.4f, 900}, {-0.3f, 2000}, {0.4f, 500}, {0.1f, 1500}};
        for (int i = 0; i < 4; i++) {
            decoded.get(i).time_sec = offsets[i][0];
            decoded.get(i).freq_hz = offsets[i][1];
        }
        List<Ft8Message> unsorted = new ArrayList<>(decoded);
        check(MessageHistory.slotRows(decoded).equals(List.of(unsorted.get(1), unsorted.get(3),
                unsorted.get(2), unsorted.get(0))), "slot rows are not ordered by time offset, then frequency");
        check(decoded.equals(unsorted), "sorting the rows reordered the decoder's list");

        // Equal-sized batches at the limit: the size stays put but the oldest batch goes.
        MessageHistory history = new MessageHistory(6);
        List<Ft8Message> first = batch(1, 3), second = batch(2, 3), third = batch(3, 3);
        history.addAll(first);
        history.addAll(second);
        ArrayList<Ft8Message> before = history.snapshot();
        history.addAll(third);
        ArrayList<Ft8Message> after = history.snapshot();
        check(before.size() == after.size(), "an equal-sized batch changed the size at the limit");
        check(after.subList(0, 3).equals(second) && after.subList(3, 6).equals(third),
                "trimming did not drop exactly the oldest batch");
        check(before.get(0) == first.get(0), "a snapshot changed after it was taken");

        // Swipe-delete from a view snapshot after a trim already dropped that row.
        check(!history.remove(first.get(1)), "a trimmed row was reported removed");
        check(history.size() == 6, "deleting a trimmed row removed another one");

        // The same text decoded in two slots is two rows; deleting one keeps the other.
        Ft8Message early = new Ft8Message("CQ", "DL1ABC", "JO62");
        Ft8Message late = new Ft8Message("CQ", "DL1ABC", "JO62");
        history.add(early);
        history.add(late);
        check(history.remove(early), "the swiped row was not removed");
        ArrayList<Ft8Message> rows = history.snapshot();
        check(rows.get(rows.size() - 1) == late && !rows.contains(early),
                "deleting one duplicate removed the other");
        check(!history.remove(early), "a row was removed twice");

        // Clear while a location lookup runs: its results must not refresh the cleared list.
        AtomicInteger refreshes = new AtomicInteger();
        java.util.concurrent.CountDownLatch looking = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch resume = new java.util.concurrent.CountDownLatch(1);
        try (QthLookup qth = new QthLookup(6, batch -> {
            looking.countDown();
            try { resume.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }, Runnable::run, refreshes::incrementAndGet)) {
            long ticket;
            synchronized (history) {
                ticket = qth.generation();
                history.addAll(third);
            }
            qth.submit(ticket, third);
            looking.await();
            synchronized (history) {
                qth.clear();
                history.clear();
            }
            qth.submit(ticket, third); // a batch from before the clear
            resume.countDown();
            Thread.sleep(100);
            check(refreshes.get() == 0, "a lookup from before the clear refreshed the list");
        }
        check(history.size() == 0, "clear left rows");

        // Cost at the limit: one batch in, one copy out, as each decode slot does.
        MessageHistory full = new MessageHistory(GeneralVariables.MESSAGE_COUNT);
        for (int slot = 0; slot < 100; slot++) full.addAll(batch(slot, 40));
        List<Ft8Message> next = batch(101, 40);
        int rounds = 2000;
        long start = System.nanoTime();
        for (int i = 0; i < rounds; i++) {
            full.addAll(next);
            full.snapshot();
        }
        long perSlotMicros = (System.nanoTime() - start) / rounds / 1000;
        check(full.size() == GeneralVariables.MESSAGE_COUNT, "the history grew past its limit");
        check(perSlotMicros < 5000, "a decode slot took " + perSlotMicros + " us at the limit");
        System.out.println("Message history tests passed; " + perSlotMicros + " us and one "
                + GeneralVariables.MESSAGE_COUNT + "-row copy per slot at the limit");
    }
}
