package radio.yl3ask.ft8yl;

import static radio.yl3ask.ft8yl.AppContext.preferences;
import static radio.yl3ask.ft8yl.AppContext.settings;

import androidx.test.platform.app.InstrumentationRegistry;
import android.view.ContextThemeWrapper;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import org.junit.Test;
import radio.yl3ask.ft8yl.connector.ConnectMode;
import radio.yl3ask.ft8yl.database.RigNameList;
import radio.yl3ask.ft8yl.icom.IComWifiRig;
import radio.yl3ask.ft8yl.icom.XieGuWifiRig;
import radio.yl3ask.ft8yl.rigs.IcomRig;
import radio.yl3ask.ft8yl.rigs.NetworkRoute;
import radio.yl3ask.ft8yl.ui.LoginIcomRadioDialog;
import static org.junit.Assert.*;

public class NetworkRouteTest {
    private final RigNameList models = new RigNameList(
            InstrumentationRegistry.getInstrumentation().getTargetContext());

    private NetworkRoute restore(String name, int savedId) {
        int position = models.getIndexByName(name);
        assertTrue(name, position > 0);
        int instruction = models.getRigNameByIndex(position).instructionSet;
        assertEquals(savedId, instruction);
        return NetworkRoute.forProfile(ConnectMode.NETWORK, instruction);
    }

    @Test public void onlyRadiosWithTheirOwnServerAreListed() {
        NetworkRoute x6100 = restore("XIEGU X6100(U-DIG)", 13);
        assertEquals(NetworkRoute.XIEGU, x6100);
        assertTrue(x6100.login("localhost", 50001, "user", "pass") instanceof XieGuWifiRig);
        assertEquals(NetworkRoute.XIEGU, restore("XIEGU X6200(U-DIG)", 13));
        assertEquals(NetworkRoute.FLEX, restore("FlexRadio 6000 series", 12));
        // Radios that need a computer or another server in between use Digibrig instead.
        for (String gone : new String[]{"ICOM IC-7300", "ICOM IC-756PRO", "XIEGU G90S(U-DIG)", "XIEGU G90S(USB)"}) {
            int position = models.getIndexByName(gone);
            assertEquals(gone, 0, position);
            assertEquals(NetworkRoute.UNAVAILABLE, NetworkRoute.forProfile(ConnectMode.NETWORK,
                    models.getRigNameByIndex(position).instructionSet));
        }
        // FT8CNS (20) and the server-only legacy Icom route (22) are gone.
        assertEquals(NetworkRoute.UNAVAILABLE, NetworkRoute.forProfile(ConnectMode.NETWORK, 20));
        assertEquals(NetworkRoute.UNAVAILABLE, NetworkRoute.forProfile(ConnectMode.NETWORK, 22));
    }

    @Test public void icomProfilesPairLoginWithIcomControl() {
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        try {
            for (String name : new String[]{"ICOM IC-705", "ICOM IC-7610", "ICOM IC-9700"}) {
                NetworkRoute route = restore(name, 0);
                assertEquals(NetworkRoute.ICOM, route);
                assertTrue(route.login("localhost", 50001, "user", "pass") instanceof IComWifiRig);
                assertTrue(route.createRig(0xa4, scheduler) instanceof IcomRig);
            }
        } finally {
            scheduler.shutdownNow();
        }
    }

    @Test public void loginButtonDispatchesOnceAndRejectsChangedSelection() {
        android.app.Instrumentation runner = InstrumentationRegistry.getInstrumentation();
        runner.runOnMainSync(() -> {
            ContextThemeWrapper context = new ContextThemeWrapper(runner.getTargetContext(), R.style.Theme_FT8YL);
            int previousMode = preferences().connectMode;
            int previousInstruction = preferences().instructionSet;
            String previousPassword = preferences().icomPassword;
            try {
                settings().load("connectMode", String.valueOf(ConnectMode.NETWORK));
                settings().load("icomPassword", "test");
                for (int id : new int[]{0, 13}) {
                    settings().load("instruction", String.valueOf(id));
                    NetworkRoute route = NetworkRoute.forProfile(ConnectMode.NETWORK, id);
                    ArrayList<NetworkRoute> attempts = new ArrayList<>();
                    LoginIcomRadioDialog dialog = new LoginIcomRadioDialog(context, route,
                            attempts::add);
                    dialog.create();
                    android.view.View button = dialog.findViewById(R.id.icomLoginButton);
                    assertTrue(button.isEnabled());
                    button.performClick();
                    assertEquals(java.util.Collections.singletonList(route), attempts);
                    settings().load("instruction", String.valueOf(9));
                    button.performClick();
                    assertEquals(1, attempts.size());
                    TextView help = dialog.findViewById(R.id.selectIcomHelpMessage);
                    assertEquals(context.getString(R.string.network_selection_changed), help.getText().toString());
                }
            } finally {
                settings().load("connectMode", String.valueOf(previousMode));
                settings().load("instruction", String.valueOf(previousInstruction));
                settings().load("icomPassword", previousPassword);
            }
        });
    }

    @Test public void savedNetworkInstructionCannotSelectALocalTransport() {
        for (int mode : new int[]{ConnectMode.USB_CABLE, ConnectMode.BLUE_TOOTH, ConnectMode.DIGIBRIG}) {
            for (int instruction : new int[]{0, 9, 13, 22}) {
                assertEquals(NetworkRoute.UNAVAILABLE, NetworkRoute.forProfile(mode, instruction));
            }
        }
        assertEquals(NetworkRoute.UNAVAILABLE, NetworkRoute.forProfile(ConnectMode.NETWORK, 999));
    }
}
