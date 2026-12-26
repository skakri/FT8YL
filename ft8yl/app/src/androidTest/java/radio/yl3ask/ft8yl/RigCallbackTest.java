package radio.yl3ask.ft8yl;

import static radio.yl3ask.ft8yl.AppContext.preferences;
import static radio.yl3ask.ft8yl.AppContext.settings;

import android.app.Application;
import androidx.test.platform.app.InstrumentationRegistry;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.Scanner;
import org.junit.Test;
import org.nanohttpd.protocols.http.IHTTPSession;
import org.nanohttpd.protocols.http.request.Method;
import org.nanohttpd.protocols.http.response.Response;
import radio.yl3ask.ft8yl.html.LogHttpServer;
import radio.yl3ask.ft8yl.rigs.BaseRig;
import radio.yl3ask.ft8yl.rigs.OnRigStateChanged;
import static org.junit.Assert.*;

public class RigCallbackTest {
    private static class Rig extends BaseRig {
        int events, reads, tunes;
        @Override public boolean tuneNetworkReceive(long hz) { tunes++; return true; }
        @Override public boolean isConnected() { return true; }
        @Override public void onReceiveData(byte[] data) {}
        @Override public void readFreqFromRig() { reads++; }
        @Override public String getName() { return "test"; }
        @Override public void SSE_connect(String tag) { events++; }
        @Override public void SSE_disConnect(String tag) { events++; }
        @Override public void SSE_onPttChanged(String tag, boolean on) { events++; }
        @Override public void SSE_onFreqChanged(String tag, long hz) { events++; }
    }

    private static OnRigStateChanged attach(MainViewModel model, Rig rig) {
        model.baseRig = rig;
        rig.setOnRigStateChanged(model.new RigCallbacks());
        return rig.getOnRigStateChanged();
    }

    private static void deliverStaleEvents(OnRigStateChanged old) {
        long band = RadioState.current().band;
        GeneralVariables.btListen = true;
        old.onPttChanged(false);
        old.onRunError("retired");
        assertTrue(GeneralVariables.btListen);
        old.onDisconnected();
        assertTrue(GeneralVariables.btListen);
        GeneralVariables.btListen = false;
        old.onConnected();
        old.onFreqChanged(band + 100);
        assertEquals(band, RadioState.current().band);
        assertFalse(GeneralVariables.btListen);
    }

    private static class Link extends radio.yl3ask.ft8yl.connector.BaseRigConnector {
        boolean closed;
        Link() { super(0); }
        @Override public boolean isConnected() { return !closed; }
        @Override public void disconnect() { closed = true; }
    }

    private static final class Notices extends MainViewModel {
        final java.util.List<String> messages = new java.util.ArrayList<>();

        Notices(Application app) { super(app); }

        @Override void showRigNotice(String message) {
            assertSame(android.os.Looper.getMainLooper(), android.os.Looper.myLooper());
            messages.add(message);
        }
    }

    /** Losing the radio turns TX off, and no reconnection turns it on again. */
    @Test public void reconnectingLeavesTransmitOff() {
        var runner = InstrumentationRegistry.getInstrumentation();
        runner.runOnMainSync(() -> {
            MainViewModel model = new MainViewModel((Application) runner.getTargetContext().getApplicationContext());
            model.ft8TransmitSignal = new radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal(
                    model.databaseOpr, model.transmit, record -> { });
            try {
                for (boolean lost : new boolean[]{true, false}) {
                    OnRigStateChanged callbacks = attach(model, new Rig());
                    model.ft8TransmitSignal.setActivated(true);
                    if (lost) callbacks.onDisconnected(); else model.disconnectRig();
                    assertFalse("TX outlived the connection", model.ft8TransmitSignal.isActivated());
                    attach(model, new Rig()).onConnected();
                    assertFalse("reconnecting turned TX on", model.ft8TransmitSignal.isActivated());
                }
            } finally {
                model.onCleared();
            }
        });
    }

    /** The Digibrig reconnects by itself, for example when the phone changes networks. */
    @Test public void aRouterThatReconnectsKeepsTransmitOnUnlessItWasOnAir() {
        var runner = InstrumentationRegistry.getInstrumentation();
        runner.runOnMainSync(() -> {
            MainViewModel model = new MainViewModel((Application) runner.getTargetContext().getApplicationContext());
            var tx = model.ft8TransmitSignal = new radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal(
                    model.databaseOpr, model.transmit, record -> { });
            Rig rig = new Rig() {
                @Override public radio.yl3ask.ft8yl.rigs.DigibrigLink digibrig() {
                    return new radio.yl3ask.ft8yl.rigs.DigibrigLink() {
                        @Override public radio.yl3ask.ft8yl.digibrig.DigibrigConnector connector() throws java.io.IOException {
                            throw new java.io.IOException("no router in this test");
                        }
                        @Override public void readInitialState() { }
                        @Override public boolean isModeReady() { return false; }
                        @Override public void runIfModeReady(ReadyOperation operation) { }
                    };
                }
            };
            try {
                OnRigStateChanged callbacks = attach(model, rig);
                tx.setActivated(true);
                callbacks.onDisconnected();
                assertTrue("a lost link turned TX off", tx.isActivated());
                assertNotEquals(0, model.linkLostAt);
                assertTrue(model.linkReconnecting);
                callbacks.onConnected();
                assertTrue("reconnecting turned TX off", tx.isActivated());
                assertEquals(0, model.linkLostAt);

                tx.keyed();
                callbacks.onDisconnected();
                assertFalse("TX goes on after the link was lost on air", tx.isActivated());
                assertEquals(SessionStatus.Stop.LINK, tx.stopped());
            } finally {
                model.onCleared();
            }
        });
    }

    /** The reconnection at start is expected; one after a loss, or one the operator made, is news. */
    @Test public void onlyTheConnectionRestoredAtStartIsSilent() {
        var runner = InstrumentationRegistry.getInstrumentation();
        Notices[] made = new Notices[1];
        runner.runOnMainSync(() -> made[0] = new Notices(
                (Application) runner.getTargetContext().getApplicationContext()));
        Notices model = made[0];
        String connected = model.getApplication().getString(R.string.connected_rig);
        String lost = model.getApplication().getString(R.string.disconnect_rig);
        boolean listening = GeneralVariables.btListen;
        try {
            runner.runOnMainSync(() -> {
                Rig rig = new Rig();
                model.baseRig = rig;
                MainViewModel.RigCallbacks restored = model.new RigCallbacks(false, true);
                rig.setOnRigStateChanged(restored);
                restored.onConnected();
            });
            runner.waitForIdleSync();
            assertEquals(java.util.List.of(), model.messages);
            runner.runOnMainSync(() -> {
                GeneralVariables.btListen = true;
                model.baseRig.getOnRigStateChanged().onDisconnected();
                model.baseRig.getOnRigStateChanged().onConnected();
            });
            runner.waitForIdleSync();
            assertEquals(java.util.List.of(lost, connected), model.messages);
            runner.runOnMainSync(() -> attach(model, new Rig()).onConnected());
            runner.waitForIdleSync();
            assertEquals(java.util.List.of(lost, connected, connected), model.messages);
        } finally {
            runner.runOnMainSync(model::onCleared);
            GeneralVariables.btListen = listening;
        }
    }

    @Test public void networkFailureAndItsDisconnectProduceOneNotice() {
        var runner = InstrumentationRegistry.getInstrumentation();
        Notices[] model = new Notices[1];
        Link refused = new Link() {
            @Override public void connect() {
                getOnConnectorStateChanged().onRunError("login refused");
                getOnConnectorStateChanged().onDisconnected();
            }
        };
        Link next = new Link();
        try {
            runner.runOnMainSync(() -> {
                model[0] = new Notices((Application) runner.getTargetContext().getApplicationContext());
                model[0].attachNetworkRig(new Rig(), false, refused, 60_000);
            });
            runner.runOnMainSync(() -> {
                assertTrue(refused.closed);
                assertNull(model[0].baseRig);
                assertEquals(1, model[0].messages.size());
                assertTrue(model[0].messages.get(0).contains("login refused"));
                model[0].attachNetworkRig(new Rig(), true, next, 60_000);
            });
            // A worker can report an old error even after its transport has closed.
            refused.getOnConnectorStateChanged().onRunError("retired");
            next.getOnConnectorStateChanged().onDisconnected();
            next.getOnConnectorStateChanged().onDisconnected();
            runner.runOnMainSync(() -> {
                assertTrue(next.closed);
                assertEquals(2, model[0].messages.size());
                assertTrue(model[0].messages.get(1).contains(GeneralVariables.getStringFromResource(R.string.disconnect_rig)));
            });
        } finally {
            runner.runOnMainSync(() -> model[0].onCleared());
        }
    }

    @Test public void queuedErrorsRetireWithTheirLinkAndMeterWarningsPreserveListening() {
        var runner = InstrumentationRegistry.getInstrumentation();
        Notices[] model = new Notices[1];
        boolean listening = GeneralVariables.btListen;
        Link replacement = new Link();
        try {
            runner.runOnMainSync(() -> {
                Notices owner = model[0] = new Notices((Application) runner.getTargetContext().getApplicationContext());
                Link old = new Link();
                owner.attachNetworkRig(new Rig(), false, old, 60_000);
                old.getOnConnectorStateChanged().onRunError("queued before reconnect");
                old.getOnRigStateChanged().onMeterWarning(R.string.alc_high_alert);
                owner.disconnectRig();
                owner.attachNetworkRig(new Rig(), false, replacement, 60_000);
                GeneralVariables.btListen = true;
            });
            replacement.getOnRigStateChanged().onMeterWarning(R.string.swr_high_alert);
            runner.runOnMainSync(() -> {
                assertSame(replacement, model[0].baseRig.getConnector());
                assertFalse(replacement.closed);
                assertTrue(GeneralVariables.btListen);
                assertEquals(Collections.singletonList(GeneralVariables.getStringFromResource(R.string.swr_high_alert)),
                        model[0].messages);
            });
        } finally {
            runner.runOnMainSync(() -> model[0].onCleared());
            GeneralVariables.btListen = listening;
        }
    }

    @Test public void wifiLoginFailureClosesTheLinkAndDropsLateUdpErrors() throws Exception {
        var runner = InstrumentationRegistry.getInstrumentation();
        Notices[] model = new Notices[1];
        try (var peer = new java.net.DatagramSocket(0, java.net.InetAddress.getByName("127.0.0.1"))) {
            var wifi = new radio.yl3ask.ft8yl.icom.IComWifiRig("127.0.0.1", peer.getLocalPort(), "", "") {
                @Override public void openAudio() { }
            };
            var link = new radio.yl3ask.ft8yl.connector.IComWifiConnector(0, wifi);
            runner.runOnMainSync(() -> {
                model[0] = new Notices((Application) runner.getTargetContext().getApplicationContext());
                model[0].attachNetworkRig(new Rig(), false, link, 60_000);
            });
            var events = wifi.controlUdp.onStreamEvents;
            events.OnLoginResponse(false);
            events.OnUdpSendIOException(radio.yl3ask.ft8yl.icom.IcomUdpBase.IcomUdpStyle.AudioUdp,
                    new java.io.IOException("late failure"));
            runner.runOnMainSync(() -> {
                assertFalse(link.isConnected());
                assertNull(model[0].baseRig);
                assertEquals(1, model[0].messages.size());
                assertTrue(model[0].messages.get(0).contains(GeneralVariables.getStringFromResource(R.string.loging_failed)));
            });
        } finally {
            runner.runOnMainSync(() -> model[0].onCleared());
        }
    }

    @Test public void delayedNetworkReadCannotReachReplacement() {
        var runner = InstrumentationRegistry.getInstrumentation();
        MainViewModel[] model = new MainViewModel[1];
        Rig first = new Rig(), next = new Rig();
        Link firstLink = new Link(), nextLink = new Link(), refused = new Link();
        runner.runOnMainSync(() -> {
            model[0] = new MainViewModel((Application) runner.getTargetContext().getApplicationContext());
            model[0].attachNetworkRig(first, false, firstLink, 100);
            model[0].disconnectRig();                       // immediate reconnect
            model[0].attachNetworkRig(next, false, nextLink, 100);
        });
        try {
            android.os.SystemClock.sleep(400);
            runner.runOnMainSync(() -> {
                assertTrue("old transport left open", firstLink.closed);
                assertEquals("delayed read reached the retired rig", 0, first.reads);
                assertEquals("replacement missed its first read", 1, next.reads);
                assertSame(next, model[0].baseRig);
                // A route that no longer matches the saved profile is refused and its link closed.
                model[0].disconnectRig();
                model[0].attachNetworkRig(null, false, refused, 100);
                assertTrue(refused.closed);
                assertNull(model[0].baseRig);
            });
        } finally {
            runner.runOnMainSync(() -> model[0].onCleared());
        }
    }

    @Test public void connectionsLeaveTheSavedControlModeAlone() {
        var runner = InstrumentationRegistry.getInstrumentation();
        runner.runOnMainSync(() -> {
            int savedControl = preferences().controlMode, savedConnect = preferences().connectMode;
            String savedIp = preferences().icomIp;
            MainViewModel model = new MainViewModel((Application) runner.getTargetContext().getApplicationContext());
            try {
                settings().load("ctrMode", String.valueOf(radio.yl3ask.ft8yl.database.ControlMode.RTS));
                settings().load("connectMode", String.valueOf(radio.yl3ask.ft8yl.connector.ConnectMode.USB_CABLE));
                settings().load("icomIp", "127.0.0.1");
                // A network login refused because the saved profile is local: nothing changes.
                model.connectWifiRig(radio.yl3ask.ft8yl.rigs.NetworkRoute.ICOM);
                assertNull(model.baseRig);
                assertEquals(radio.yl3ask.ft8yl.database.ControlMode.RTS, preferences().controlMode);
                // A connected network rig keys over CAT without touching the saved RTS choice.
                model.attachNetworkRig(new Rig(), false, new Link(), 60_000);
                assertEquals(radio.yl3ask.ft8yl.database.ControlMode.CAT, model.liveControlMode());
                assertEquals(radio.yl3ask.ft8yl.database.ControlMode.RTS, preferences().controlMode);
                // Back to the saved local profile.
                model.disconnectRig();
                assertEquals(radio.yl3ask.ft8yl.database.ControlMode.RTS, model.liveControlMode());
            } finally {
                model.onCleared();
                settings().load("ctrMode", String.valueOf(savedControl));
                settings().load("connectMode", String.valueOf(savedConnect));
                settings().load("icomIp", savedIp);
            }
        });
    }

    @Test public void dialFromAnEarlierConnectionIsRefused() {
        var runner = InstrumentationRegistry.getInstrumentation();
        MainViewModel[] model = new MainViewModel[1];
        Rig first = new Rig(), next = new Rig();
        radio.yl3ask.ft8yl.RadioPanelController.RadioPanelState[] panels = new radio.yl3ask.ft8yl.RadioPanelController.RadioPanelState[2];
        runner.runOnMainSync(() -> {
            model[0] = new MainViewModel((Application) runner.getTargetContext().getApplicationContext());
            model[0].attachNetworkRig(first, false, new Link(), 60_000);
            panels[0] = model[0].panel.panel(null, new long[0], false, true, model[0].link(), null);
            model[0].disconnectRig();
            model[0].attachNetworkRig(next, false, new Link(), 60_000);
            panels[1] = model[0].panel.panel(null, new long[0], false, true, model[0].link(), null);
            assertFalse(panels[1].sameSession(panels[0]));
            // The same frequency as before, from a snapshot of the old connection.
            model[0].requestSpectrumDial(panels[0], false, 7_074_000);
        });
        try {
            android.os.SystemClock.sleep(300);
            runner.runOnMainSync(() -> {
                assertEquals("a stale panel tuned the new connection", 0, next.tunes + first.tunes);
                model[0].requestSpectrumDial(panels[1], false, 7_074_000);
            });
            android.os.SystemClock.sleep(300);
            runner.runOnMainSync(() -> assertEquals("the current panel was refused", 1, next.tunes));
        } finally {
            runner.runOnMainSync(() -> model[0].onCleared());
        }
    }

    @Test public void delayedEventsCannotReachReplacement() {
        var runner = InstrumentationRegistry.getInstrumentation();
        runner.runOnMainSync(() -> {
            boolean listening = GeneralVariables.btListen;
            MainViewModel model = new MainViewModel((Application) runner.getTargetContext().getApplicationContext());
            try {
                Rig first = new Rig();
                OnRigStateChanged old = attach(model, first);
                old.onPttChanged(false);
                assertEquals(1, first.events);
                model.disconnectRig();
                deliverStaleEvents(old);
                Rig next = new Rig();
                OnRigStateChanged current = attach(model, next);
                deliverStaleEvents(old);
                assertEquals(1, first.events);
                assertEquals(0, next.events);
                current.onPttChanged(false);
                assertEquals(1, next.events);
                GeneralVariables.btListen = true;
                current.onDisconnected();
                assertEquals(2, next.events);
                assertFalse(GeneralVariables.btListen);
                model.disconnectRig();
                deliverStaleEvents(current);
                assertEquals(2, next.events);
            } finally {
                model.onCleared();
                GeneralVariables.btListen = listening;
            }
        });
    }

    @Test public void replacementDuringFrequencyCallbackCannotChangeBand() {
        var runner = InstrumentationRegistry.getInstrumentation();
        runner.runOnMainSync(() -> {
            boolean listening = GeneralVariables.btListen;
            MainViewModel model = new MainViewModel((Application) runner.getTargetContext().getApplicationContext());
            try {
                Rig next = new Rig();
                Rig first = new Rig() {
                    @Override public void SSE_onFreqChanged(String tag, long hz) {
                        model.disconnectRig();
                        attach(model, next);
                    }
                };
                long band = RadioState.current().band;
                attach(model, first).onFreqChanged(band + 100);
                assertSame(next, model.baseRig);
                assertEquals(band, RadioState.current().band);
                assertFalse(GeneralVariables.btListen);
                assertEquals(0, next.events);
            } finally {
                model.disconnectRig();
                model.onCleared();
                GeneralVariables.btListen = listening;
            }
        });
    }

    private static void renderMonitor() throws Exception {
        IHTTPSession request = (IHTTPSession) Proxy.newProxyInstance(IHTTPSession.class.getClassLoader(),
                new Class<?>[]{IHTTPSession.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getUri": return "/DEBUG_MONITOR";
                        case "getMethod": return Method.GET;
                        case "getParameters": return Collections.emptyMap();
                        case "getHeaders": return Collections.singletonMap("authorization", "Basic dTp0ZXN0");
                        default: throw new AssertionError(method.getName());
                    }
                });
        try (Response response = new LogHttpServer(null, 0).serve(request);
             Scanner body = new Scanner(response.getData(), "UTF-8")) {
            assertEquals(200, response.getStatus().getRequestStatus());
            assertTrue(body.useDelimiter("\\A").next().contains("new EventSource"));
        }
    }

    @Test public void monitorRendersAcrossServerLifetime() throws Exception {
        String pin = GeneralVariables.webPin;
        SseServer previous = GeneralVariables.sseServer;
        try {
            GeneralVariables.webPin = "test";
            GeneralVariables.sseServer = null;
            renderMonitor();
            SseServer server = new SseServer(0);
            GeneralVariables.sseServer = server;
            try { renderMonitor(); } finally { server.stop(); }
            renderMonitor();
        } finally {
            GeneralVariables.sseServer = previous;
            GeneralVariables.webPin = pin;
        }
    }
}
