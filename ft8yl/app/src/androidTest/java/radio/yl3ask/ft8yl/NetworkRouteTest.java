package radio.yl3ask.ft8yl;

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
        int position = models.getIndexByName(name, -1);
        assertTrue(name, position > 0);
        int instruction = models.getRigNameByIndex(position).instructionSet;
        assertEquals(savedId, instruction);
        return NetworkRoute.forProfile(ConnectMode.NETWORK, instruction);
    }

    @Test public void g90UsbNeverEntersLoginAndExistingServerRoutesRemain() {
        assertEquals(NetworkRoute.UNAVAILABLE, restore("XIEGU G90S(USB)", 9));
        assertEquals(NetworkRoute.XIEGU, restore("XIEGU G90S(U-DIG)", 13));
        NetworkRoute x6100 = restore("XIEGU X6100(U-DIG)", 13);
        assertEquals(NetworkRoute.XIEGU, x6100);
        assertTrue(x6100.login("localhost", 50001, "user", "pass") instanceof XieGuWifiRig);
        assertEquals(NetworkRoute.FLEX, restore("FlexRadio 6000 series", 12));
        assertEquals(NetworkRoute.FT8CNS, NetworkRoute.forProfile(ConnectMode.NETWORK, 20));
    }

    @Test public void bothIcomProfilesPairLoginWithIcomControl() {
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        try {
            NetworkRoute legacy = restore("ICOM IC-756PRO", 22);
            NetworkRoute modern = restore("ICOM IC-705", 0);
            assertEquals(NetworkRoute.LEGACY_ICOM, legacy);
            assertEquals(NetworkRoute.ICOM, modern);
            for (NetworkRoute route : new NetworkRoute[]{legacy, modern}) {
                assertTrue(route.login("localhost", 50001, "user", "pass") instanceof IComWifiRig);
                assertTrue(route.createRig(0x5c, scheduler) instanceof IcomRig);
            }
        } finally {
            scheduler.shutdownNow();
        }
    }

    @Test public void loginButtonDispatchesOnceAndRejectsChangedSelection() {
        android.app.Instrumentation runner = InstrumentationRegistry.getInstrumentation();
        runner.runOnMainSync(() -> {
            ContextThemeWrapper context = new ContextThemeWrapper(runner.getTargetContext(), R.style.Theme_FT8YL);
            int previousMode = GeneralVariables.connectMode;
            int previousInstruction = GeneralVariables.instructionSet;
            String previousPassword = GeneralVariables.icomPassword;
            try {
                GeneralVariables.connectMode = ConnectMode.NETWORK;
                GeneralVariables.icomPassword = "test";
                for (int id : new int[]{0, 13, 22}) {
                    GeneralVariables.instructionSet = id;
                    NetworkRoute route = NetworkRoute.forProfile(ConnectMode.NETWORK, id);
                    ArrayList<NetworkRoute> attempts = new ArrayList<>();
                    LoginIcomRadioDialog dialog = new LoginIcomRadioDialog(context, route,
                            attempts::add, (key, value) -> fail("Rendering wrote " + key));
                    dialog.create();
                    android.view.View button = dialog.findViewById(R.id.icomLoginButton);
                    assertTrue(button.isEnabled());
                    button.performClick();
                    assertEquals(java.util.Collections.singletonList(route), attempts);
                    GeneralVariables.instructionSet = 9;
                    button.performClick();
                    assertEquals(1, attempts.size());
                    TextView help = dialog.findViewById(R.id.selectIcomHelpMessage);
                    assertEquals(context.getString(R.string.network_selection_changed), help.getText().toString());
                }
            } finally {
                GeneralVariables.connectMode = previousMode;
                GeneralVariables.instructionSet = previousInstruction;
                GeneralVariables.icomPassword = previousPassword;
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
