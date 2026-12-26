package radio.yl3ask.ft8yl;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.Intent;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.function.BooleanSupplier;
import org.junit.Test;
import radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal;
import radio.yl3ask.ft8yl.rigs.BaseRig;
import static org.junit.Assert.*;

/** The posted session notification and alerts. Run on an emulator with a callsign and no radio. */
public class SessionNotificationTest {
    private static final int SESSION = 802, STOPPED = 804, CALLED = 805, PTT = 806;
    private final android.app.Instrumentation runner = InstrumentationRegistry.getInstrumentation();
    private final AppContext app = (AppContext) runner.getTargetContext().getApplicationContext();

    private static final class Rig extends BaseRig {
        volatile boolean connected = true;
        @Override public boolean isConnected() { return connected; }
        @Override public void onReceiveData(byte[] data) { }
        @Override public void readFreqFromRig() { }
        @Override public String getName() { return "test"; }
        @Override public void SSE_connect(String tag) { }
        @Override public void SSE_disConnect(String tag) { }
        @Override public void SSE_onPttChanged(String tag, boolean on) { }
        @Override public void SSE_onFreqChanged(String tag, long hz) { }
    }

    private void await(String description, BooleanSupplier condition) {
        for (int i = 0; i < 100; i++) {
            boolean[] ready = new boolean[1];
            runner.runOnMainSync(() -> ready[0] = condition.getAsBoolean());
            if (ready[0]) return;
            SystemClock.sleep(100);
        }
        fail(description + "; shown: " + title(SESSION) + ", " + title(STOPPED) + ", " + title(CALLED));
    }

    private Notification shown(int id) {
        for (StatusBarNotification posted : app.getSystemService(NotificationManager.class).getActiveNotifications())
            if (posted.getId() == id) return posted.getNotification();
        return null;
    }

    private String title(int id) {
        Notification posted = shown(id);
        return posted == null ? null : String.valueOf(posted.extras.getCharSequence(Notification.EXTRA_TITLE));
    }

    private void awaitTitle(int id, String expected) {
        await("Expected " + expected, () -> java.util.Objects.equals(expected, title(id)));
    }

    private static Ft8Message call(String from, String extra) {
        return new Ft8Message(1, 0, AppContext.preferences().myCallsign, from, extra);
    }

    @Test public void followsTheSessionAndAlertsOnlyWhenAway() {
        app.startActivity(new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        await("Session startup", () -> app.session != null
                && Boolean.TRUE.equals(app.session.model.coreInitialized.getValue()));
        MainViewModel model = app.session.model;
        FT8TransmitSignal tx = model.ft8TransmitSignal;
        try {
            await("On screen", radio.yl3ask.ft8yl.ui.ToastMessage::onScreen);
            await("Session notification", () -> shown(SESSION) != null);
            AppContext.settings().setAutoFollowCQ(false); // Hunt would wait in silence
            runner.runOnMainSync(tx::settingsChanged);
            runner.runOnMainSync(() -> tx.setActivated(true));
            awaitTitle(SESSION, "Calling CQ");
            assertEquals("Stop TX", shown(SESSION).actions[0].title.toString());
            assertEquals(Notification.VISIBILITY_PUBLIC, shown(SESSION).visibility);

            // On screen, an unexpected stop is told by a notice in the app.
            runner.runOnMainSync(() -> tx.stopFor(SessionStatus.Stop.ERROR, "PTT refused"));
            awaitTitle(SESSION, "TX stopped, radio error");
            assertNull(shown(SESSION).actions);
            assertNull("alerted while the app was on screen", shown(STOPPED));

            // Away: the lost link is alerted once, and TX stays off when it returns.
            runner.getUiAutomation().performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME);
            await("In the background", () -> !radio.yl3ask.ft8yl.ui.ToastMessage.onScreen());
            Rig rig = new Rig();
            runner.runOnMainSync(() -> {
                tx.setActivated(true);
                model.baseRig = rig;
                rig.setOnRigStateChanged(model.new RigCallbacks());
                rig.connected = false;
                rig.getOnRigStateChanged().onDisconnected();
            });
            awaitTitle(SESSION, "Radio disconnected");
            awaitTitle(STOPPED, "Radio disconnected, TX is off");
            assertNotEquals(0, model.linkLostAt);
            runner.runOnMainSync(() -> {
                rig.connected = true;
                rig.getOnRigStateChanged().onConnected();
            });
            awaitTitle(SESSION, "TX stopped, link was lost");
            assertNotNull("the alert went away with TX still off", shown(STOPPED));

            // Enabling TX ends the alert; the operator's own stop makes none, nor does a deliberate disconnect.
            runner.runOnMainSync(() -> tx.setActivated(true));
            await("Alert removed", () -> shown(STOPPED) == null);
            runner.runOnMainSync(() -> {
                tx.setActivated(false);
                model.disconnectRig();
            });
            SystemClock.sleep(1500);
            assertNull(shown(STOPPED));
            assertFalse(title(SESSION), title(SESSION).startsWith("Radio disconnected"));

            // Only a call that waits for an answer is one.
            FT8ForegroundService.incomingCall(call("DL1ABC", "73"));
            FT8ForegroundService.incomingCall(call("R9SAP", "-12"));
            awaitTitle(CALLED, "R9SAP is calling you");
            assertEquals("R9SAP is calling you", title(SESSION));
            FT8ForegroundService.pttStuck();
            awaitTitle(PTT, "Radio may still be transmitting");
        } finally {
            runner.runOnMainSync(() -> {
                tx.setActivated(false);
                model.disconnectRig();
                app.stopService(new Intent(app, FT8ForegroundService.class));
            });
            await("Shutdown", () -> app.session == null);
            app.getSystemService(NotificationManager.class).cancelAll();
        }
    }

    private void hear(FT8TransmitSignal tx, String... callers) {
        java.util.List<Ft8Message> heard = new java.util.ArrayList<>();
        for (String caller : callers) {
            Ft8Message message = call(caller, "JO62");
            message.utcTime = (1 - tx.sequential) * 15_000L;
            message.transmitState = RadioState.current();
            message.band = message.transmitState.band;
            heard.add(message);
        }
        tx.remember(heard);
    }

    /** Call 1st off: the alert names who waits now, and does not come back once it was dismissed. */
    @Test public void theCallerAlertFollowsTheCallers() {
        app.startActivity(new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        await("Session startup", () -> app.session != null
                && Boolean.TRUE.equals(app.session.model.coreInitialized.getValue()));
        FT8TransmitSignal tx = app.session.model.ft8TransmitSignal;
        String station = AppContext.preferences().myCallsign;
        try {
            AppContext.settings().setMyCallsign("N0CALL");
            AppContext.settings().setCallFirst(false);
            await("On screen", radio.yl3ask.ft8yl.ui.ToastMessage::onScreen);
            await("Session notification", () -> shown(SESSION) != null);
            runner.runOnMainSync(() -> {
                tx.resetToCQ();
                tx.setActivated(true);
            });
            runner.getUiAutomation().performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME);
            await("In the background", () -> !radio.yl3ask.ft8yl.ui.ToastMessage.onScreen());
            hear(tx, "DL1ABC");
            awaitTitle(CALLED, "DL1ABC is calling you");
            hear(tx, "DL1ABC", "K1ABC");
            awaitTitle(SESSION, "2 stations are calling you");
            awaitTitle(CALLED, "2 stations are calling you");

            app.getSystemService(NotificationManager.class).cancel(CALLED);
            await("Dismissed", () -> shown(CALLED) == null);
            hear(tx, "R9SAP");
            awaitTitle(SESSION, "3 stations are calling you");
            SystemClock.sleep(1500);
            assertNull("a dismissed alert came back", shown(CALLED));
        } finally {
            AppContext.settings().setCallFirst(true);
            AppContext.settings().setMyCallsign(station);
            runner.runOnMainSync(() -> {
                tx.setActivated(false);
                app.stopService(new Intent(app, FT8ForegroundService.class));
            });
            await("Shutdown", () -> app.session == null);
            app.getSystemService(NotificationManager.class).cancelAll();
        }
    }
}
