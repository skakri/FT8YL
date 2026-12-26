package radio.yl3ask.ft8yl.log;

import static org.junit.Assert.*;

import org.junit.Test;

public class LogTextTest {
    @Test public void daysNameTheYearOnlyWhenItIsAnother() {
        assertEquals("18 Dec", LogText.day("20261218-081530", 2026));
        assertEquals("18 Dec 2025", LogText.day("20251218-081530", 2026));
        assertEquals("", LogText.day("garbage", 2026));
        assertEquals("", LogText.day(null, 2026));
    }

    @Test public void timeShowsHoursAndMinutes() {
        assertEquals("08:15", LogText.time("20261218-081530"));
        assertEquals("", LogText.time("20261218"));
        assertEquals("", LogText.time(null));
    }

    @Test public void aDayStartsWhereTheDateChanges() {
        assertTrue(LogText.startsDay("20261218-081530", null));
        assertTrue(LogText.startsDay("20261218-081530", "20261219-000100"));
        assertFalse(LogText.startsDay("20261218-081530", "20261218-235900"));
        assertFalse("no heading without a date", LogText.startsDay("", "20261218-235900"));
    }

    @Test public void missingReportsAreBlank() {
        assertEquals("", LogText.report("-120"));
        assertEquals("", LogText.report("-100"));
        assertEquals("", LogText.report(null));
        assertEquals("-07", LogText.report("-07"));
    }

    @Test public void bandIsLowerCase() {
        assertEquals("70cm", LogText.band("70CM"));
        assertEquals("", LogText.band(null));
    }

    @Test public void joinSkipsEmptyParts() {
        assertEquals("Japan  PM95", LogText.join("Japan", null, "", "PM95"));
        assertEquals("", LogText.join(null, ""));
    }

    @Test public void generatedCommentsAreHidden() {
        assertEquals("", LogText.comment("Distance: 4524 km, QSO by FT8YL"));
        assertEquals("", LogText.comment("QSO by FT8CN"));
        assertEquals("", LogText.comment("SWL By FT8CN"));
        assertEquals("", LogText.comment(null));
        assertEquals("nice signal", LogText.comment("nice signal"));
    }
}
