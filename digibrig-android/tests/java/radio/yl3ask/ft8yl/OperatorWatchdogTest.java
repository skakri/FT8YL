package radio.yl3ask.ft8yl;

import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** The operator watchdog by itself: its limits, its deadline, and who wins at the deadline. */
public final class OperatorWatchdogTest {
    private static final AtomicLong clock = new AtomicLong(5_000);
    private static volatile int limit = 180_000;

    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }

    private static OperatorWatchdog armed() {
        limit = 180_000;
        OperatorWatchdog watchdog = new OperatorWatchdog(clock::get, () -> limit);
        watchdog.arm();
        return watchdog;
    }

    public static void main(String[] args) throws Exception {
        limits();
        expiresAtTheLimit();
        onlyTheOperatorStartsIt();
        changingTheLimitRenewsNothing();
        aShortLockIsNotAnUnattendedPhone();
        renewalAndExpirationNeverBothWin();
        System.out.println("Operator watchdog tests passed");
    }

    private static void limits() {
        long[][] cases = {{0, 180_000}, {-1, 180_000}, {Long.MIN_VALUE, 180_000}, {1, 60_000}, {60_000, 60_000},
                {119_999, 60_000}, {240_000, 180_000}, {900_000, 900_000}, {1_800_000, 900_000},
                {5_700_000, 900_000}, {Long.MAX_VALUE, 900_000}};
        for (long[] c : cases)
            check(OperatorWatchdog.validLimit(c[0]) == c[1], c[0] + " loads as " + OperatorWatchdog.validLimit(c[0]));
        for (int choice : OperatorWatchdog.choices())
            check(OperatorWatchdog.validLimit(choice) == choice, choice + " is on offer but not kept");
    }

    private static void expiresAtTheLimit() {
        OperatorWatchdog watchdog = armed();
        long start = clock.get();
        check(watchdog.deadline() == start + 180_000, "deadline");
        clock.addAndGet(179_999);
        check(watchdog.authorized() && watchdog.remainingMs() == 1 && !watchdog.expire(), "expired early");
        clock.incrementAndGet();
        check(!watchdog.authorized() && watchdog.remainingMs() == 0 && watchdog.deadline() == 0, "outlived its limit");
        check(watchdog.hasExpired(), "expiration not on record");
        check(!watchdog.renew(), "renewed after the time was up");
        check(watchdog.expire() && !watchdog.expire(), "expiration not reported exactly once");
        watchdog.disarm();
        check(watchdog.hasExpired(), "turning TX off hid the expiration");
        watchdog.arm();
        check(watchdog.authorized() && !watchdog.hasExpired(), "enabling TX did not start again");
        clock.addAndGet(8 * 3_600_000L); // the device slept
        check(!watchdog.authorized() && watchdog.expire(), "survived a night's sleep");
    }

    private static void onlyTheOperatorStartsIt() {
        limit = 180_000;
        OperatorWatchdog watchdog = new OperatorWatchdog(clock::get, () -> limit);
        check(!watchdog.authorized() && !watchdog.renew() && !watchdog.expire() && !watchdog.hasExpired(),
                "a new session was authorized");
        watchdog.arm();
        watchdog.disarm();
        check(!watchdog.renew() && !watchdog.authorized(), "a renewal turned TX on");
        clock.addAndGet(180_000);
        check(!watchdog.expire() && !watchdog.hasExpired(), "TX that was off expired");
    }

    private static void changingTheLimitRenewsNothing() {
        OperatorWatchdog watchdog = armed();
        clock.addAndGet(150_000);
        limit = 900_000;
        check(watchdog.remainingMs() == 30_000, "a longer limit extended the time: " + watchdog.remainingMs());
        check(watchdog.renew() && watchdog.remainingMs() == 900_000, "the next renewal ignored the new limit");
        clock.addAndGet(120_000);
        limit = 60_000;
        check(!watchdog.authorized(), "a shorter limit did not apply at once");
        limit = 900_000;
        check(!watchdog.authorized() && watchdog.expire(), "a longer limit brought TX back");
        limit = 0;
        watchdog.arm();
        check(watchdog.remainingMs() == 180_000, "0 turned the watchdog off");
    }

    private static void aShortLockIsNotAnUnattendedPhone() {
        OperatorWatchdog watchdog = armed();
        long start = clock.get();
        watchdog.setLocked(true);
        check(watchdog.remainingMs() == 60_000, "a lock leaves " + watchdog.remainingMs());
        clock.addAndGet(40_000);
        watchdog.setLocked(true); // still the same lock
        check(watchdog.remainingMs() == 20_000, "the lock started over");
        watchdog.setLocked(false);
        check(watchdog.deadline() == start + 180_000, "a short lock changed the deadline");

        clock.addAndGet(110_000);
        watchdog.setLocked(true);
        check(watchdog.remainingMs() == 30_000, "a lock extended the time");
        watchdog.setLocked(false);

        watchdog.renew();
        watchdog.setLocked(true);
        clock.addAndGet(60_000);
        watchdog.setLocked(false); // unlocked before the timer looked
        check(!watchdog.authorized() && watchdog.expire() && watchdog.hasExpired(), "an unattended phone went on");

        watchdog.setLocked(true);
        clock.addAndGet(300_000);
        watchdog.arm(); // the operator is back before the unlock was noticed
        check(watchdog.authorized(), "enabling TX was undone by the old lock");
    }

    /** At the deadline either the renewal counts and TX goes on, or TX stops once and stays off. */
    private static void renewalAndExpirationNeverBothWin() throws Exception {
        int renewals = 0;
        for (int round = 0; round < 4_000; round++) {
            OperatorWatchdog watchdog = armed();
            clock.addAndGet(179_999);
            CyclicBarrier start = new CyclicBarrier(3);
            AtomicBoolean renewed = new AtomicBoolean();
            AtomicInteger expirations = new AtomicInteger();
            Thread operator = new Thread(() -> { arrive(start); renewed.set(watchdog.renew()); });
            Thread[] timers = {new Thread(() -> { arrive(start); clock.incrementAndGet();
                        if (watchdog.expire()) expirations.incrementAndGet(); }),
                    new Thread(() -> { arrive(start); if (watchdog.expire()) expirations.incrementAndGet(); })};
            operator.start();
            for (Thread timer : timers) timer.start();
            operator.join();
            for (Thread timer : timers) timer.join();
            check(expirations.get() == (renewed.get() ? 0 : 1),
                    "renewed " + renewed + " with " + expirations + " expirations");
            check(watchdog.authorized() == renewed.get(), "authorized without a renewal");
            if (renewed.get()) renewals++;
        }
        System.out.println(renewals + " of 4000 races went to the operator");
    }

    private static void arrive(CyclicBarrier barrier) {
        try { barrier.await(); } catch (Exception e) { throw new AssertionError(e); }
    }
}
