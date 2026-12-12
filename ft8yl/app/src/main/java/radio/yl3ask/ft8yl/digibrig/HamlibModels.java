package radio.yl3ask.ft8yl.digibrig;

import android.content.Context;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import radio.yl3ask.ft8yl.hamlib.HamlibRig;

/** Model IDs come from the Hamlib build, not FT8YL's legacy CAT profiles. */
public final class HamlibModels {
    public static final String PREFERENCES = "digibrig_hamlib";
    public static final String MODEL_ID = "model_id";
    public static final String DIGITAL_MODE = "digital_mode";
    public static final String G90_ACC = "g90_acc_compatibility";
    private HamlibModels() { }

    public static final class Model {
        public final int id;
        public final String manufacturer;
        public final String name;
        Model(int id, String manufacturer, String name) {
            this.id = id;
            this.manufacturer = manufacturer;
            this.name = name;
        }
        public boolean isG90() {
            return manufacturer.equalsIgnoreCase("Xiegu") && name.equalsIgnoreCase("G90");
        }

        /** Keep the dial on the carrier for AM reception through the upper sideband. */
        public String receiveMode(String requested, boolean phone, boolean compatibility) {
            if (!phone || !compatibility || !isG90()) return requested;
            switch (requested) {
                case "USB": case "AM": return "PKTUSB";
                case "LSB": return "PKTLSB";
                default: return requested;
            }
        }

        /** Only attribute a CAT readback to a mapping this session actually applied. */
        public String originalPhoneMode(String actual, String mapped) {
            return mapped != null && isG90() && actual.equals(receiveMode(mapped, true, true))
                    ? mapped : actual;
        }

        public boolean usesCivAddress() {
            return manufacturer.equalsIgnoreCase("Icom") || manufacturer.equalsIgnoreCase("Xiegu");
        }
        @Override public String toString() { return manufacturer + " " + name; }
    }

    public static List<Model> list() {
        return parse(HamlibRig.listModels());
    }

    public static List<Model> parse(String[] modelLines) {
        List<Model> models = new ArrayList<>();
        for (String line : modelLines) {
            String[] parts = line.split("\\t", -1);
            if (parts.length != 3 || parts[1].isEmpty() || parts[2].isEmpty()) continue;
            try {
                int id = Integer.parseInt(parts[0]);
                if (id > 0) models.add(new Model(id, parts[1], parts[2]));
            } catch (NumberFormatException ignored) { }
        }
        Collections.sort(models, Comparator.comparing(model -> model.toString().toLowerCase(Locale.ROOT)));
        return models;
    }

    /** A saved Hamlib model ID is authoritative; unconfigured radios require selection. */
    public static Model resolve(List<Model> models, int savedId) {
        return byId(models, savedId);
    }

    public static Model resolve(Context context) {
        int saved = context.getApplicationContext().getSharedPreferences(PREFERENCES, 0).getInt(MODEL_ID, 0);
        return resolve(list(), saved);
    }

    public static Model byId(List<Model> models, int id) {
        for (Model model : models) if (model.id == id) return model;
        return null;
    }
}
