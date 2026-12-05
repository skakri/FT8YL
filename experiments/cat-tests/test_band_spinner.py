#!/usr/bin/env python3
"""Exercise the ConfigFragment band spinner binding against a small JVM view fake."""
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / "ft8yl/app/src/main/java/radio/yl3ask/ft8yl/ui/ConfigFragment.java"
text = SOURCE.read_text()
start = text.index("    private void setBandsSpinner() {")
opening = text.index("{", start)
level = 1
end = opening + 1
while level:
    if text[end] == "{":
        level += 1
    elif text[end] == "}":
        level -= 1
    end += 1
method = text[start:end]

harness = r'''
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
        int getCount() { return OperationBand.values.length; }
    }
    static class ControlMode { static final int CAT=1, RTS=2, DTR=3; }
    static class MutableBand { void postValue(int i) { } }
    static class GeneralVariables {
        static long band = 7074000;
        static boolean isFT4;
        static int bandListIndex = 0, controlMode = ControlMode.CAT;
        static MutableBand mutableBandChange = new MutableBand();
    }
    static class OperationBand {
        static long[] values = {14074000, 7074000, 21074000};
        static int getIndexByFreq(long hz, boolean ft4, boolean add) {
            for (int i=0; i<values.length; i++) if (values[i] == hz) return i;
            return -1;
        }
        static long getBandFreq(int index) { return values[index]; }
    }
    static class Database { void getAllQSLCallsigns() { } }
    static class ViewModel {
        Database databaseOpr = new Database();
        int catWrites;
        void setOperationBand() { catWrites++; }
    }
    Binding binding = new Binding();
    BandsSpinnerAdapter bandsSpinnerAdapter;
    ViewModel mainViewModel = new ViewModel();
    Object requireContext() { return this; }
    void writeConfig(String key, String value) { }
    void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
__METHOD__
    void run() {
        setBandsSpinner();
        check(GeneralVariables.band == 7074000 && GeneralVariables.bandListIndex == 1, "initial dial changed");
        check(mainViewModel.catWrites == 0, "opening settings sent CAT");
        binding.operationBandSpinner.setSelection(2);
        check(GeneralVariables.band == 21074000 && mainViewModel.catWrites == 1, "user selection was ignored");
        setBandsSpinner();
        check(GeneralVariables.band == 21074000 && mainViewModel.catWrites == 1, "adapter rebuild sent CAT");
        GeneralVariables.band = 7074000;
        GeneralVariables.bandListIndex = 1;
        binding.operationBandSpinner.setSelection(1);
        check(mainViewModel.catWrites == 1, "CAT frequency update echoed to radio");
        GeneralVariables.band = 7047500;
        GeneralVariables.isFT4 = true;
        OperationBand.values = new long[]{14080000, 7047500, 21080000};
        setBandsSpinner();
        check(GeneralVariables.band == 7047500 && mainViewModel.catWrites == 1, "mode adapter rebuild changed dial");
        GeneralVariables.band = 7035000;
        setBandsSpinner();
        check(GeneralVariables.bandListIndex == -1 && mainViewModel.catWrites == 1, "unlisted dial changed");
        binding.operationBandSpinner.setSelection(0);
        check(GeneralVariables.band == 14080000 && mainViewModel.catWrites == 2, "user could not select from unlisted dial");
    }
    public static void main(String[] args) { new BandSpinnerTest().run(); }
}
'''.replace("__METHOD__", method)

with tempfile.TemporaryDirectory(prefix="ft8yl-band-spinner-") as temporary:
    directory = Path(temporary)
    source = directory / "BandSpinnerTest.java"
    source.write_text(harness)
    subprocess.run(["javac", "-Xlint:all", "-Werror", "-d", str(directory), str(source)], check=True)
    subprocess.run(["java", "-cp", str(directory), "BandSpinnerTest"], check=True)
