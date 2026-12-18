package radio.yl3ask.ft8yl.log;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class LogTextTest {
    @Test public void timeShowsDayMonthAndMinutes() {
        assertEquals("18 Dec 08:15", LogText.when("20261218-081530", 2026));
    }

    @Test public void otherYearsShowTheYear() {
        assertEquals("18 Dec 2025 08:15", LogText.when("20251218-081530", 2026));
        assertEquals("3 Jan 2025", LogText.when("20250103", 2026));
    }

    @Test public void unparsableTimeIsShownAsStored() {
        assertEquals("", LogText.when(null, 2026));
        assertEquals("garbage", LogText.when("garbage", 2026));
    }

    @Test public void sameDayQsoShowsTheEndTimeOnly() {
        assertEquals("18 Dec 08:15–08:16",
                LogText.span("20261218-081530", "20261218-081645", 2026));
    }

    @Test public void qsoOverMidnightShowsBothDates() {
        assertEquals("18 Dec 23:59–19 Dec 00:01",
                LogText.span("20261218-235930", "20261219-000110", 2026));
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
