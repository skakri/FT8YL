#!/usr/bin/env python3
"""Exercise the FT8/FT4 settings band spinner rendering against a small JVM view fake."""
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
    "    private void bindBand() {",
    "    private void showBands(BandSelection.State state) {",
    "    private static AdapterView.OnItemSelectedListener selected(IntConsumer onSelected) {"))

harness = r"""
import java.util.Arrays;
import java.util.List;
import java.util.function.IntConsumer;

class BandSpinnerTest {
    static class View { }
    static class AdapterView<T> {
        interface OnItemSelectedListener {
            void onItemSelected(AdapterView<?> adapter, View view, int index, long id);
            void onNothingSelected(AdapterView<?> adapter);
        }
    }
    // Like Android's Spinner: a new adapter or selection reports itself to the listener.
    static class Spinner extends AdapterView<Object> {
        OnItemSelectedListener listener;
        int selected = -1;
        void setOnItemSelectedListener(OnItemSelectedListener next) { listener = next; }
        void setAdapter(BandsSpinnerAdapter adapter) { report(adapter == null ? -1 : 0); }
        void setSelection(int next) { if (selected != next) report(next); }
        void user(int next) { report(next); }
        private void report(int next) {
            selected = next;
            if (listener != null && selected >= 0) listener.onItemSelected(this, new View(), selected, selected);
        }
    }
    static class Binding { Spinner operationBandSpinner = new Spinner(); }
    static class OperationBand { static class Band { final long band; Band(long band) { this.band = band; } } }
    static class BandsSpinnerAdapter {
        final List<OperationBand.Band> rows;
        BandsSpinnerAdapter(List<OperationBand.Band> rows) { this.rows = rows; }
    }
    static class BandSelection {
        static class State {
            final List<OperationBand.Band> rows;
            final long confirmedHz, pendingHz;
            State(List<OperationBand.Band> rows, long confirmedHz, long pendingHz) {
                this.rows = rows; this.confirmedHz = confirmedHz; this.pendingHz = pendingHz;
            }
            int shownRow() {
                for (int i = 0; i < rows.size(); i++) if (pendingHz > 0 && rows.get(i).band == pendingHz) return i;
                for (int i = 0; i < rows.size(); i++) if (rows.get(i).band == confirmedHz) return i;
                return -1;
            }
        }
        State state;
        State getCurrent() { return state; }
    }
    static class ViewModel {
        final BandSelection bands = new BandSelection();
        int requests;
        long requested;
        void requestReceiveDial(long hz) { requests++; requested = hz; }
    }
    Binding ui = new Binding();
    BandsSpinnerAdapter bands;
    AdapterView.OnItemSelectedListener onBand;
    ViewModel model = new ViewModel();
    void check(boolean value, String message) { if (!value) throw new AssertionError(message); }

    static List<OperationBand.Band> rows(long... hz) {
        OperationBand.Band[] bands = new OperationBand.Band[hz.length];
        for (int i = 0; i < hz.length; i++) bands[i] = new OperationBand.Band(hz[i]);
        return Arrays.asList(bands);
    }

    void show(BandSelection.State state) {
        model.bands.state = state;
        showBands(state);
    }
__METHOD__
    void run() {
        List<OperationBand.Band> ft8 = rows(14074000, 7074000, 21074000);
        bindBand();
        show(new BandSelection.State(ft8, 7074000, 0));
        check(ui.operationBandSpinner.selected == 1 && model.requests == 0, "opening the panel tuned the radio");
        show(model.bands.state);
        check(model.requests == 0, "replaying the state tuned the radio");
        ui.operationBandSpinner.user(2);
        check(model.requests == 1 && model.requested == 21074000, "a picked band was not requested");
        show(new BandSelection.State(ft8, 7074000, 21074000)); // pending
        check(ui.operationBandSpinner.selected == 2 && model.requests == 1, "the pending row was sent again");
        show(new BandSelection.State(ft8, 7074000, 0)); // refused or failed: same dial as before
        check(ui.operationBandSpinner.selected == 1 && model.requests == 1, "restoring the confirmed row tuned");
        show(new BandSelection.State(ft8, 14074000, 0)); // CAT tuned elsewhere
        check(ui.operationBandSpinner.selected == 0 && model.requests == 1, "a CAT change was sent back");
        List<OperationBand.Band> ft4 = rows(14080000, 7047500, 21080000, 7035000);
        show(new BandSelection.State(ft4, 7035000, 0)); // mode change around an unlisted dial
        check(ui.operationBandSpinner.selected == 3 && model.requests == 1, "a new row set tuned the radio");
        ui.operationBandSpinner.user(0);
        check(model.requests == 2 && model.requested == 14080000, "could not pick a band from an unlisted dial");
    }
    public static void main(String[] args) { new BandSpinnerTest().run(); }
}
""".replace("__METHOD__", method)

with tempfile.TemporaryDirectory(prefix="ft8yl-band-spinner-") as temporary:
    directory = Path(temporary)
    source = directory / "BandSpinnerTest.java"
    source.write_text(harness)
    subprocess.run(["javac", "-Xlint:all", "-Werror", "-d", str(directory), str(source)], check=True)
    subprocess.run(["java", "-cp", str(directory), "BandSpinnerTest"], check=True)
