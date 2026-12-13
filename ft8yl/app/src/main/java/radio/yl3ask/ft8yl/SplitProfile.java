package radio.yl3ask.ft8yl;

import android.content.SharedPreferences;
import java.io.IOException;
import radio.yl3ask.ft8yl.hamlib.HamlibRig;
import radio.yl3ask.ft8yl.radio.RadioController;

/** Per connection and model. Never persist a temporary FT8 dial or a polled route. */
final class SplitProfile {
    private final SharedPreferences preferences;
    private final String key;

    SplitProfile(SharedPreferences preferences, String endpoint, int model, int address) {
        this.preferences = preferences;
        key = endpoint + "/" + model + "/" + address + "/";
    }

    RadioController.Policy restore(HamlibRig rig) throws IOException {
        String saved = preferences.getString(key + "policy", null);
        if (saved == null) return RadioController.Policy.FIXED_DIAL;
        RadioController.Policy policy;
        try {
            policy = RadioController.Policy.valueOf(saved);
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Choose a split policy for this radio", invalid);
        }
        apply(rig, preferences.getLong(key + "rx", 0), preferences.getLong(key + "tx", 0), policy);
        return policy;
    }

    void save(HamlibRig rig, long rx, long tx, RadioController.Policy policy) throws IOException {
        apply(rig, rx, tx, policy);
        preferences.edit().putLong(key + "rx", rx).putLong(key + "tx", tx)
                .putString(key + "policy", policy.name()).apply();
    }

    private static void apply(HamlibRig rig, long rx, long tx, RadioController.Policy policy) throws IOException {
        if ((tx == 0 && policy == RadioController.Policy.CENTER_TONE)
                || (tx != 0 && policy == RadioController.Policy.FAKE_IT))
            throw new IOException("Choose a compatible split policy");
        rig.configureRoute(rx, tx);
    }
}
