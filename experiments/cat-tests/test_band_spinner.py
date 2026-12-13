#!/usr/bin/env python3
"""Exercise the FT8/FT4 settings band spinner binding against a small JVM view fake."""
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / "ft8yl/app/src/main/java/radio/yl3ask/ft8yl/ui/OperatingSettings.java"
def method_from(source, signature):
    text = source.read_text()
    start = text.index(signature)
    opening = text.index("{", start)
    level = 1
    end = opening + 1
    while level:
        if text[end] == "{":
            level += 1
        elif text[end] == "}":
            level -= 1
        end += 1
    return text[start:end]

method = "\n".join(method_from(SOURCE, signature) for signature in (
    "    private void showBands() {",
    "    private void showBand(Integer index) {",
    "    private static AdapterView.OnItemSelectedListener selected(IntConsumer onSelected) {"))
lookup = method_from(SOURCE.parent.parent / "database/OperationBand.java",
                     "public static int getIndexByFreq(long freq	,boolean isFT4 , boolean autoadd)")

harness = r'''
import java.util.function.IntConsumer;

class BandSpinnerTest {
    static class View { }
    static class AdapterView<T> {
        interface OnItemSelectedListener {
            void onItemSelected(AdapterView<?> adapter, View view, int index, long id);
            void onNothingSelected(AdapterView<?> adapter);
        }
    }
    static class Spinner extends AdapterView<Object> {
        OnItemSelectedListener listener;
        int selected = -1;
        void setOnItemSelectedListener(OnItemSelectedListener next) {
            listener = next;
            if (next != null && selected >= 0) next.onItemSelected(this, new View(), selected, selected);
        }
        void setAdapter(BandsSpinnerAdapter adapter) {
            selected = adapter == null ? -1 : 0;
            if (listener != null && selected >= 0) listener.onItemSelected(this, new View(), selected, selected);
        }
        void setSelection(int next) {
            if (selected == next) return;
            selected = next;
            if (listener != null && selected >= 0) listener.onItemSelected(this, new View(), selected, selected);
        }
        int getSelectedItemPosition() { return selected; }
    }
    static class Binding { Spinner operationBandSpinner = new Spinner(); }
    static class BandsSpinnerAdapter {
        BandsSpinnerAdapter(Object context) { }
        int getCount() { return OperationBand.bandList.size(); }
        void notifyDataSetChanged() { }
    }
    static class ControlMode { static final int CAT=1, RTS=2, DTR=3; }
    static class MutableBand { void postValue(int i) { } }
    static class GeneralVariables {
        static long band = 7074000;
        static boolean isFT4;
        static int bandListIndex = 0, controlMode = ControlMode.CAT;
        static MutableBand mutableBandChange = new MutableBand();
    }
    static class BaseRigOperation { static String getMeterFromFreq(long hz) { return ""; } }
    static class OperationBand {
        static class Band {
            long band;
            Band(long band, String name) { this.band = band; }
        }
        static java.util.ArrayList<Band> bandList = new java.util.ArrayList<>();
        static void load(long... values) {
            bandList.clear();
            for (long value : values) bandList.add(new Band(value, ""));
        }
        __LOOKUP__
        static long getBandFreq(int index) { return bandList.get(index).band; }
    }
    static class Database { void getAllQSLCallsigns() { } }
    static class ViewModel {
        Database databaseOpr = new Database();
        int catWrites;
        void requestReceiveDial(long hz) { GeneralVariables.band = hz; catWrites++; }
    }
    Binding ui = new Binding();
    BandsSpinnerAdapter bands;
    int shownBand = -1;
    ViewModel model = new ViewModel();
    Object activity = this;
    void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
__METHOD__
    void run() {
        OperationBand.load(14074000, 7074000, 21074000);
        showBands();
        check(GeneralVariables.band == 7074000 && GeneralVariables.bandListIndex == 1, "initial dial changed");
        check(model.catWrites == 0, "opening settings sent CAT");
        ui.operationBandSpinner.setSelection(2);
        check(GeneralVariables.band == 21074000 && model.catWrites == 1, "user selection was ignored");
        showBands();
        check(GeneralVariables.band == 21074000 && model.catWrites == 1, "adapter rebuild sent CAT");
        GeneralVariables.band = 7074000;
        GeneralVariables.bandListIndex = 1;
        ui.operationBandSpinner.setSelection(1);
        check(model.catWrites == 1, "CAT frequency update echoed to radio");
        GeneralVariables.band = 14074000;
        GeneralVariables.bandListIndex = 0;
        showBand(0);
        check(ui.operationBandSpinner.getSelectedItemPosition() == 0 && model.catWrites == 1,
            "CAT band change not shown, or sent back to the radio");
        showBand(2);
        check(ui.operationBandSpinner.getSelectedItemPosition() == 0, "a stale band index moved the list");
        GeneralVariables.band = 7074000;
        GeneralVariables.bandListIndex = 1;
        showBand(1);
        GeneralVariables.band = 7047500;
        GeneralVariables.isFT4 = true;
        OperationBand.load(14080000, 7047500, 21080000);
        showBands();
        check(GeneralVariables.band == 7047500 && model.catWrites == 1, "mode adapter rebuild changed dial");
        GeneralVariables.band = 7035000;
        showBands();
        check(GeneralVariables.band == 7035000 && GeneralVariables.bandListIndex == 3
            && model.catWrites == 1, "unlisted dial changed");
        showBands();
        check(OperationBand.bandList.size() == 4 && model.catWrites == 1,
            "reopening settings duplicated the live dial frequency or sent CAT");
        ui.operationBandSpinner.setSelection(0);
        check(GeneralVariables.band == 14080000 && model.catWrites == 2, "user could not select from unlisted dial");
    }
    public static void main(String[] args) { new BandSpinnerTest().run(); }
}
'''.replace("__METHOD__", method).replace("__LOOKUP__", lookup)

with tempfile.TemporaryDirectory(prefix="ft8yl-band-spinner-") as temporary:
    directory = Path(temporary)
    source = directory / "BandSpinnerTest.java"
    source.write_text(harness)
    subprocess.run(["javac", "-Xlint:all", "-Werror", "-d", str(directory), str(source)], check=True)
    subprocess.run(["java", "-cp", str(directory), "BandSpinnerTest"], check=True)
