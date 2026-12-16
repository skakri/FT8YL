package radio.yl3ask.ft8yl;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import radio.yl3ask.ft8yl.database.OperationBand;
import static org.junit.Assert.*;

public class BandSelectionTest {
    private static final long M40 = 7074000, M20 = 14074000, M40_FT4 = 7047500, ODD = 7076000, ODDER = 7078000;

    private static BandSelection selection() {
        List<OperationBand.Band> ft8 = Arrays.asList(new OperationBand.Band(M40, "40m"), new OperationBand.Band(M20, "20m"));
        List<OperationBand.Band> ft4 = Arrays.asList(new OperationBand.Band(M40_FT4, "40m"));
        return new BandSelection(isFt4 -> isFt4 ? ft4 : ft8);
    }

    private static long shownHz(BandSelection bands) {
        BandSelection.State state = bands.getCurrent();
        return state.rows.get(state.shownRow()).band;
    }

    @Test public void anUnlistedDialIsAddedOncePerMode() {
        BandSelection bands = selection();
        bands.reload(false, ODD);
        assertEquals(3, bands.getCurrent().rows.size());
        assertEquals(ODD, shownHz(bands));
        bands.confirmed(ODDER); // another unlisted dial replaces it rather than piling up
        assertEquals(3, bands.getCurrent().rows.size());
        assertEquals(ODDER, shownHz(bands));
        bands.confirmed(M20);
        assertEquals(2, bands.getCurrent().rows.size());
        bands.reload(true, ODD); // FT4 has its own list, with the same dial once
        assertEquals(2, bands.getCurrent().rows.size());
        assertEquals(ODD, shownHz(bands));
    }

    @Test public void refusalShowsTheConfirmedRowAgain() {
        BandSelection bands = selection();
        bands.reload(false, M40);
        BandSelection.State before = bands.getCurrent();
        bands.refused(); // e.g. while transmitting: the spinner already moved to another row
        BandSelection.State after = bands.getCurrent();
        assertNotEquals("an unchanged state would not re-render the spinner", before, after);
        assertEquals(M40, after.confirmedHz);
        assertEquals(0, after.pendingHz);
        assertEquals(M40, shownHz(bands));
    }

    @Test public void failedTuneEndsItsRequest() {
        BandSelection bands = selection();
        bands.reload(false, M40);
        long request = bands.request(M20);
        assertEquals(M20, shownHz(bands)); // pending, also after rotation: the session owns it
        bands.finished(request); // CAT failed or the command was dropped
        assertEquals(0, bands.getCurrent().pendingHz);
        assertEquals(M40, shownHz(bands));
    }

    @Test public void aStaleCompletionLeavesTheLatestRequest() {
        BandSelection bands = selection();
        bands.reload(false, M40);
        long first = bands.request(M20);
        bands.request(ODD);
        bands.finished(first);
        assertEquals(ODD, bands.getCurrent().pendingHz);
        bands.confirmed(M40); // a poll of the old dial while the new request runs
        assertEquals(ODD, bands.getCurrent().pendingHz);
        bands.confirmed(ODD);
        assertEquals(0, bands.getCurrent().pendingHz);
        assertEquals(ODD, shownHz(bands));
    }

    @Test public void offlineTuningConfirmsAtOnce() {
        BandSelection bands = selection();
        bands.reload(false, M40);
        long request = bands.request(M20);
        bands.confirmed(M20);
        bands.finished(request);
        assertEquals(M20, bands.getCurrent().confirmedHz);
        assertEquals(0, bands.getCurrent().pendingHz);
        bands.request(M20); // the dial in use is not a pending request
        assertEquals(0, bands.getCurrent().pendingHz);
    }
}
