package radio.yl3ask.ft8yl.radio;

import java.math.BigDecimal;
import java.util.Locale;

public final class DialFrequency {
    private DialFrequency() { }

    public static String format(long hz) {
        return String.format(Locale.ROOT, "%02d.%06d", hz / 1000000, hz % 1000000);
    }

    /** Hz from typed MHz. Four digits or more without a decimal point are refused: 14074 was meant as kHz. */
    public static long parse(String mhz) {
        String text = mhz.trim().replace(',', '.');
        if (text.matches("\\d{4,}")) throw new NumberFormatException("Not in MHz");
        long hz = new BigDecimal(text).movePointRight(6).longValueExact();
        if (hz <= 0) throw new NumberFormatException("Frequency must be positive");
        return hz;
    }

    public static long stepForDigit(String dial, int index) {
        if (index < 0 || index >= dial.length() || !Character.isDigit(dial.charAt(index))) return 0;
        long step = 1;
        for (int i = index + 1; i < dial.length(); i++) {
            if (Character.isDigit(dial.charAt(i))) step *= 10;
        }
        return step;
    }

    public static long adjust(long hz, long step, int steps) {
        try {
            return Math.max(1, Math.addExact(hz, Math.multiplyExact(step, steps)));
        } catch (ArithmeticException error) {
            return steps < 0 ? 1 : Long.MAX_VALUE;
        }
    }
    /** Tune so a rightward drag moves existing receive traces to the right. */
    public static long tuneWaterfall(long hz, float pixels, int width, int spanHz, int sideband) {
        if (width <= 0) return hz;
        int offset = Math.round(Math.abs(pixels) * spanHz / width);
        int direction = sideband == 0 ? 1 : -sideband;
        return adjust(hz, 1, (pixels < 0 ? -offset : offset) * direction);
    }

    /** Screen position of a captured row's zero-audio bin relative to the displayed dial. */
    public static float waterfallOffset(long capturedHz, long displayHz, int displaySideband,
                                        int spanHz, int width) {
        return (capturedHz - displayHz) * (displaySideband * (float) width / spanHz);
    }
}
