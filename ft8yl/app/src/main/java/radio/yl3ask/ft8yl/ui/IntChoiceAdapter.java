package radio.yl3ask.ft8yl.ui;

import android.content.Context;
import java.util.function.IntFunction;
import java.util.stream.IntStream;
import radio.yl3ask.ft8yl.R;

/** Spinner positions are UI indices. Stored values can have a different order or unit. */
final class IntChoiceAdapter extends TextChoiceAdapter {
    private final int[] values;
    private final String[] labels;
    private final int fallback;
    private final boolean center;

    private IntChoiceAdapter(int[] values, String[] labels, int fallback, boolean center) {
        this.values = values;
        this.labels = labels;
        this.fallback = fallback;
        this.center = center;
    }

    @Override public int getCount() { return values.length; }
    @Override public Integer getItem(int i) { return values[i]; }
    @Override String label(int i) { return labels == null ? Integer.toString(values[i]) : labels[i]; }
    @Override boolean centered() { return center; }
    int getValue(int i) { return values[i]; }

    int getPosition(int value) {
        for (int i = 0; i < values.length; i++) if (values[i] == value) return i;
        return fallback;
    }

    static IntChoiceAdapter labels(String... labels) {
        return new IntChoiceAdapter(IntStream.range(0, labels.length).toArray(), labels, 0, false);
    }

    static IntChoiceAdapter resource(Context context, int array) {
        return labels(context.getResources().getStringArray(array));
    }

    static IntChoiceAdapter baudRates() {
        return new IntChoiceAdapter(new int[]{4800,9600,14400,19200,38400,43000,56000,57600,115200}, null, 2, false);
    }

    static IntChoiceAdapter dataBits() {
        return new IntChoiceAdapter(new int[]{8,7,6,5}, null, 0, true);
    }

    static IntChoiceAdapter stopBits() {
        return new IntChoiceAdapter(new int[]{1,3,2}, new String[]{"1","1.5","2"}, 0, true);
    }

    static IntChoiceAdapter parity(Context context) {
        return new IntChoiceAdapter(new int[]{0,1,2,3,4}, new String[]{
                context.getString(R.string.serial_parity_none), context.getString(R.string.serial_parity_odd),
                context.getString(R.string.serial_parity_even), context.getString(R.string.serial_parity_mark),
                context.getString(R.string.serial_parity_space)}, 2, true);
    }

    private static IntChoiceAdapter range(int[] values, IntFunction<String> format) {
        return new IntChoiceAdapter(values, IntStream.of(values).mapToObj(format).toArray(String[]::new), 0, false);
    }

    static IntChoiceAdapter delays(Context context) {
        return range(IntStream.range(0, 20).map(i -> i * 10).toArray(),
                v -> context.getString(R.string.milliseconds, v));
    }

    static IntChoiceAdapter replyLimits(Context context) {
        return range(IntStream.rangeClosed(0, 30).toArray(),
                v -> v == 0 ? context.getString(R.string.ignore) : context.getString(R.string.times, v));
    }

    /** The TX watchdog: off, or 5 to 30 minutes in 5-minute steps. */
    static IntChoiceAdapter supervision(Context context) {
        return range(IntStream.rangeClosed(0, 6).map(i -> i * 5 * 60000).toArray(),
                v -> v == 0 ? context.getString(R.string.launch_supervision_ignore) :
                        context.getString(R.string.minutes, v / 60000));
    }

    /**
     * Exclude QSOs windows in time order. The saved numbers keep their old meaning (0 all time,
     * 1/4/8 hours, 4 today, 5 30 days); 6, once 365 days, is now 7 days.
     */
    static IntChoiceAdapter qsoFilters(Context context) {
        String[] labels = context.getResources().getStringArray(R.array.cq_filter_opt_str_array);
        return new IntChoiceAdapter(new int[]{1, 2, 3, 4, 6, 5, 0}, labels, 0, false);
    }

    static int supervisionPosition(int ms) {
        return ms <= 0 ? 0 : Math.min(6, Math.max(1, Math.round(ms / 300000f)));
    }
}
