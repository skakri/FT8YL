package radio.yl3ask.ft8yl.digibrig;

import java.util.List;

public final class HamlibModelsTest {
    public static void main(String[] args) {
        List<HamlibModels.Model> models = HamlibModels.parse(new String[] {
                "12\tXiegu\tG90", "8\tIcom\tIC-7300", "invalid\tXiegu\tG90", "9\t\tMissing" });
        if (models.size() != 2 || models.get(0).id != 8) throw new AssertionError("models not parsed/sorted");
        if (HamlibModels.resolve(models, 0) != null)
            throw new AssertionError("unconfigured model was guessed");
        if (HamlibModels.resolve(models, 8).id != 8)
            throw new AssertionError("saved selection was overridden");
        if (HamlibModels.resolve(models, 99) != null)
            throw new AssertionError("unknown saved model was silently replaced");
        HamlibModels.Model g90 = HamlibModels.byId(models, 12);
        if (!g90.isG90()) throw new AssertionError("G90 not recognized");
        for (String[] mapping : new String[][] {
                {"USB", "PKTUSB"}, {"LSB", "PKTLSB"}, {"AM", "PKTUSB"}, {"FM", "FM"},
                {"CW", "CW"}, {"PKTUSB", "PKTUSB"}, {"PKTLSB", "PKTLSB"}}) {
            String requested = mapping[0];
            if (!g90.receiveMode(requested, true, true).equals(mapping[1]))
                throw new AssertionError("incorrect G90 mapping for " + requested);
            if (!g90.receiveMode(requested, false, true).equals(requested)
                    || !g90.receiveMode(requested, true, false).equals(requested))
                throw new AssertionError("compatibility leaked outside enabled Phone mode");
        }
        for (String requested : new String[]{"USB", "LSB", "AM"}) {
            String actual = g90.receiveMode(requested, true, true);
            String original = g90.originalPhoneMode(actual, requested);
            if (!original.equals(requested) || !g90.receiveMode(original, true, false).equals(requested))
                throw new AssertionError("toggle off did not restore " + requested);
        }
        if (!g90.originalPhoneMode("PKTUSB", null).equals("PKTUSB")
                || !g90.originalPhoneMode("FM", "AM").equals("FM"))
            throw new AssertionError("mislabelled native or externally changed mode");
        for (HamlibModels.Model other : HamlibModels.parse(new String[] {
                "9\tXiegu\tX6100", "10\tOther\tG90", "11\tXiegu\tG90S"})) {
            if (other.isG90() || !other.receiveMode("AM", true, true).equals("AM"))
                throw new AssertionError("compatibility applied to " + other);
        }
    }
}
