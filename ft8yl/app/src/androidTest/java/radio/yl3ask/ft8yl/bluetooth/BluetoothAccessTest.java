package radio.yl3ask.ft8yl.bluetooth;

import android.Manifest;
import android.content.ContextWrapper;
import android.content.pm.PackageManager;
import android.os.Build;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import static org.junit.Assert.*;

public class BluetoothAccessTest {
    private static class Unavailable extends ContextWrapper {
        final int permission;
        String checked;
        boolean queried;

        Unavailable(int permission) {
            super(InstrumentationRegistry.getInstrumentation().getTargetContext());
            this.permission = permission;
        }

        @Override public int checkSelfPermission(String name) {
            checked = name;
            return permission;
        }

        @Override public Object getSystemService(String name) {
            queried = true;
            return null;
        }
    }

    @Test public void absentBluetoothServiceHasNoConnectedProfile() {
        Unavailable context = new Unavailable(PackageManager.PERMISSION_GRANTED);
        assertFalse(BluetoothAccess.headsetConnected(context));
        assertTrue(context.queried);
        assertThrows(IllegalStateException.class, () -> BluetoothAccess.requireAdapter(context));
    }

    @Test public void permissionCheckedBeforeBluetoothAccess() {
        Unavailable context = new Unavailable(PackageManager.PERMISSION_DENIED);
        assertThrows(SecurityException.class, () -> BluetoothAccess.requireAdapter(context));
        assertFalse(BluetoothAccess.headsetConnected(context));
        assertEquals(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                ? Manifest.permission.BLUETOOTH_CONNECT : Manifest.permission.BLUETOOTH, context.checked);
        assertFalse(context.queried);
    }
}
