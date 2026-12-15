package radio.yl3ask.ft8yl;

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
        int events;
        @Override public boolean isConnected() { return true; }
        @Override public void setUsbModeToRig() {}
        @Override public void setFreqToRig() {}
        @Override public void onReceiveData(byte[] data) {}
        @Override public void readFreqFromRig() {}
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
        long band = GeneralVariables.band;
        GeneralVariables.btListen = true;
        old.onPttChanged(false);
        old.onRunError("retired");
        assertTrue(GeneralVariables.btListen);
        old.onDisconnected();
        assertTrue(GeneralVariables.btListen);
        GeneralVariables.btListen = false;
        old.onConnected();
        old.onFreqChanged(band + 100);
        assertEquals(band, GeneralVariables.band);
        assertFalse(GeneralVariables.btListen);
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
                long band = GeneralVariables.band;
                attach(model, first).onFreqChanged(band + 100);
                assertSame(next, model.baseRig);
                assertEquals(band, GeneralVariables.band);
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
