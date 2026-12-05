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
        if (HamlibModels.resolve(models, 0) != null)
            throw new AssertionError("unmatched profile was guessed");
    }
}
