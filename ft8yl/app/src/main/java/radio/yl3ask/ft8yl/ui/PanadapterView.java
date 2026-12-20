package radio.yl3ask.ft8yl.ui;

import radio.yl3ask.ft8yl.RadioState;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.Log;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import radio.yl3ask.ft8yl.radio.DialFrequency;

import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.digibrig.DigibrigConnector;

/** Wide spectrum. Keep received rows anchored to the RF frequencies they captured. */
public final class PanadapterView extends LinearLayout {
    private final Plot plot;
    private final TextView label;
    private final float density = getResources().getDisplayMetrics().density;
    private MainViewModel model;
    // A close must run before the next read, even across fragment recreation.
    private static final ExecutorService stream = Executors.newSingleThreadExecutor(
            r -> new Thread(r, "iq-spectrum"));
    private long settleAt;
    private Object subscription;
    private boolean reading;
    private static final long CACHE_INTERVAL_MS = 750; // bridge expires a quiet stream after 2 s
    private DigibrigConnector source;
    private long dial;
    private final CaptureWindow capture = new CaptureWindow();

    // IQ02 can have two old replies queued. Each 96 kHz FFT covers 16384
    // samples and advances by 3072. Drain through a complete new window
    // after confirmation, including on IQ03 where the pipeline drains earlier.
    static final class CaptureWindow {
        private static final int DRAIN = 2 + (16384 + 3072 - 1) / 3072;
        private int remaining;
        private int clean;

        void begin(boolean cached) {
            remaining = 0;
            // Trust history only after an ACK for this uninterrupted capture.
            clean = cached ? Plot.ROWS : 0;
        }

        void retuned() {
            remaining = DRAIN;
            clean = 0;
        }

        boolean accept() {
            if (remaining > 0) {
                remaining--;
                return false;
            }
            if (clean < Plot.ROWS) clean++;
            return true;
        }

        int historyLimit() { return clean; }
    }
    private int span;
    private long preview;
    private int tone;
    private int sideband;
    private final TextView lower, higher, hold, home;
    private float offset;

    public PanadapterView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(VERTICAL);
        setClickable(true);
        plot = new Plot(context);
        addView(plot, new LayoutParams(-1, 0, 1));
        LinearLayout bar = new LinearLayout(context);
        addView(bar, new LayoutParams(-1, dp(48)));
        lower = button(bar, 56);
        label = button(bar, 0);
        label.setTextColor(0xffffbf59);
        label.setMaxLines(1);
        label.setAutoSizeTextTypeUniformWithConfiguration(9, 14, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        higher = button(bar, 56);
        hold = button(bar, 52);
        home = button(bar, 48);
        home.setText("AF");
        home.setContentDescription("Return to audio spectrum");
    }

    private int dp(int value) { return Math.round(value * density); }

    private TextView button(LinearLayout bar, int width) {
        TextView button = new TextView(getContext());
        button.setTextColor(0xff77e4ec);
        button.setTextSize(12);
        button.setGravity(android.view.Gravity.CENTER);
        if (width > 0) button.setBackgroundResource(R.drawable.spectrum_header_action);
        bar.addView(button, new LayoutParams(dp(width), -1, width == 0 ? 1 : 0));
        return button;
    }

    void controls(OnTouchListener touch, Runnable down, Runnable up, Runnable toggle, Runnable back) {
        plot.setOnTouchListener(touch);
        lower.setOnClickListener(v -> down.run());
        higher.setOnClickListener(v -> up.run());
        hold.setOnClickListener(v -> toggle.run());
        home.setOnClickListener(v -> back.run());
    }

    void hold(boolean active) {
        hold.setText(active ? "Held" : "Hold");
        hold.setTextColor(active ? 0xffffbf59 : 0xff77e4ec);
        hold.setContentDescription(active ? "Resume automatic return" : "Stay wide");
    }

    void setTone(int hz) {
        tone = hz;
        plot.invalidate();
    }

    void preview(long hz) {
        preview = hz;
        label.setText((hz == 0 || hz == dial ? "RX " : "→ ") +
                DialFrequency.format(hz == 0 ? dial : hz));
        plot.changed = true;
        plot.invalidate();
    }

    void viewport(int hz) {
        RadioState state = RadioState.current();
        int side = state.receiveSpectrum.sideband;
        if (!state.phoneMode && side == 0) side = 1;
        if (span == hz && sideband == side) return;
        sideband = side;
        span = hz;
        int audio = state.receiveSpectrum.spanHz(state.phoneMode);
        offset = sideband * Math.min(audio / 2f, (80000 - span) / 2f);
        String step = SpectrumNavigation.kHz(span / 2);
        lower.setText("−" + step + "k");
        higher.setText("+" + step + "k");
        lower.setContentDescription("Tune down " + step + " kHz");
        higher.setContentDescription("Tune up " + step + " kHz");
        settleAt = SystemClock.uptimeMillis() + 120;
        plot.changed = true;
        plot.invalidate();
    }

    void start(MainViewModel model) {
        if (subscription != null) return;
        this.model = model;
        subscription = new Object();
        dial = RadioState.current().band;
        capture.begin(false);
        preview(0);
        plot.clear();
        poll.run();
    }

    void showWide(boolean show) {
        setVisibility(show ? VISIBLE : GONE);
        if (show) {
            preview(0);
            plot.clear();
        }
        // Wake a sleeping AF heartbeat. A pending read wakes itself on completion.
        if (subscription != null && !reading) {
            removeCallbacks(poll);
            poll.run();
        }
    }

    void confirmDial(long frequency) {
        if (dial == frequency) return;
        dial = frequency;
        capture.retuned();
        // An earlier command may finish while another drag owns the display.
        preview(preview);
    }

    void stop() {
        removeCallbacks(poll);
        closeSource();
        subscription = null;
        reading = false;
        model = null;
    }

    @Override protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    private void closeSource() {
        DigibrigConnector old = source;
        source = null;
        capture.begin(false);
        if (old != null) stream.execute(() -> {
            try { old.spectrumRow(0, 0, 0, 0, false); } catch (IOException ignored) { }
        });
    }

    // One outstanding read at most. A slow UI cannot queue a backlog of frames.
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (subscription == null) return;
            DigibrigConnector link = model.receiveDigibrig();
            boolean tx = model.isTransmitAudioActive();
            if (link != source || tx || (link != null && !link.isConnected())) closeSource();
            if (tx || link == null || !link.isConnected()) {
                plot.status(tx ? "TX, paused" : "Waiting for Digibrig");
                postDelayed(this, 200);
                return;
            }
            boolean af = getVisibility() != VISIBLE;
            if (!af && plot.pixels == null) {
                postOnAnimation(this);
                return;
            }
            RadioState state = RadioState.current();
            long frequency = state.band;
            confirmDial(frequency);
            source = link;
            Object owner = subscription;
            long requested = SystemClock.uptimeMillis();
            // Keep the previous view live during a gesture. A settled change
            // requests one new projection and its history, never one per move.
            boolean settling = plot.count != 0 && requested < settleAt;
            int requestSpan = settling ? plot.imageSpan : span;
            float requestOffset = settling ? plot.imageOffset : offset;
            int width = af ? 0 : plot.pixels.length;
            boolean restore = plot.count < Plot.ROWS;
            boolean tuning = model.receiveDialBusy();
            reading = true;
            stream.execute(() -> {
                try {
                    long started = SystemClock.uptimeMillis();
                    byte[] row = link.spectrumRow(frequency, width, requestSpan, requestOffset, restore);
                    long ready = SystemClock.uptimeMillis();
                    post(() -> {
                        if (subscription != owner) return;
                        reading = false;
                        boolean current = !model.isTransmitAudioActive() && model.receiveDigibrig() == link
                                && state.isCurrent();
                        if (af) {
                            capture.begin(current && row != null && !tuning && !model.receiveDialBusy());
                            if (getVisibility() == VISIBLE) run();
                            else postDelayed(this, CACHE_INTERVAL_MS);
                            return;
                        }
                        if (current && getVisibility() == VISIBLE && plot.pixels.length == width) {
                            long delivered = SystemClock.uptimeMillis();
                            // Report delays of at least three row periods, before drawing.
                            if (delivered - requested >= 3 * Plot.ROW_MS)
                                Log.i("Digibrig", "Spectrum delay worker_ms=" + (started - requested)
                                        + " read_ms=" + (ready - started) + " ui_ms=" + (delivered - ready));
                            if (tuning || model.receiveDialBusy()) capture.retuned();
                            else if (capture.accept())
                                plot.append(row, requestSpan, requestOffset, capture.historyLimit());
                        }
                        run();
                    });
                } catch (IOException error) {
                    post(() -> {
                        if (subscription != owner) return;
                        reading = false;
                        closeSource();
                        plot.status("I/Q unavailable: check card and bridge");
                        postDelayed(this, 2500);
                    });
                }
            });
        }
    };

    // The full-resolution history lives on the router (in native code for IQ02).
    final class Plot extends View {
        static final int ROWS = 384;
        static final float ROW_MS = 32f; // 3072 samples at 96 kHz
        final Paint filter = new Paint(Paint.FILTER_BITMAP_FLAG);
        final String[] ticksText = new String[9];
        long lastDraw;
        float pending;
        float[] trace, target, peakY;
        final Paint peakPaint = SpectrumColors.peakPaint();
        final Path peaks = new Path();
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path line = new Path();
        final Paint fill = new Paint();
        final SpectrumColors.IqLevels levels = new SpectrumColors.IqLevels();
        final Rect src = new Rect();
        final RectF dst = new RectF();
        Bitmap image;
        int[] pixels;
        int head, count;
        boolean changed = true;
        // The bridge forgets its raw rows on retune. Keep each displayed row's
        // original projection so repeated moves do not resample or crop it.
        final double[] centers = new double[ROWS];
        final int[] widthsHz = new int[ROWS];
        int imageSpan;
        float imageOffset;
        String message;

        Plot(Context context) {
            super(context);
        }

        void status(String text) { message = text; invalidate(); }

        void clear() {
            count = head = 0;
            java.util.Arrays.fill(widthsHz, 0);
            if (image != null) image.eraseColor(Color.BLACK);
            imageSpan = span;
            imageOffset = offset;
            lastDraw = 0;
            pending = 0;
            changed = true;
            status("Connecting I/Q…");
        }

        void append(byte[] batch, int rowSpan, float rowOffset, int historyLimit) {
            boolean resetTrace = count == 0 || centers[head] != dial + (double)rowOffset
                    || rowSpan != imageSpan;
            imageSpan = rowSpan;
            imageOffset = rowOffset;
            if (count > 0) pending = Math.min(4, pending + 1);
            head = (head + ROWS - 1) % ROWS;
            count = Math.min(count + 1, ROWS);
            // Native validates the header and expands narrow views to screen width.
            int age = (batch[0] & 255) * 256 + (batch[1] & 255);
            // A zoom can replay rows omitted during a tune. Only replace
            // ages known to belong to the clean part of this capture.
            int past = Math.min(batch[3] & 255, Math.max(0, historyLimit - age));
            render(batch, 4, head, true, resetTrace);
            if (resetTrace) {
                System.arraycopy(target, 0, trace, 0, trace.length);
                System.arraycopy(target, 0, peakY, 0, peakY.length);
            }
            for (int i = 0; i < past; i++) {
                int slot = (head + age + i) % ROWS;
                render(batch, 4 + (i + 1) * pixels.length, slot, false, false);
            }
            if (past > 0) count = Math.max(count, age + past);
            status(null);
        }

        private void render(byte[] batch, int base, int slot, boolean live, boolean reset) {
            float floor = levels.floor(batch, base, pixels.length, live, reset);
            for (int x = 0; x < pixels.length; x++) {
                int level = SpectrumColors.IqLevels.level(batch[base + x] & 255, floor);
                pixels[x] = SpectrumColors.color(level);
                if (live) target[x] = top * (1 - level * (.95f / 255));
            }
            centers[slot] = dial + (double)imageOffset;
            widthsHz[slot] = imageSpan;
            image.setPixels(pixels, 0, pixels.length, 0, slot, pixels.length, 1);
        }

        int top;
        @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            if (w == 0 || h == 0) return;
            int newTop = Math.max(1, Math.min(dp(72), h / 4));
            fill.setShader(SpectrumColors.fill(newTop));
            if (pixels != null && pixels.length == Math.min(w, 2048) && top > 0) {
                for (int i = 0; i < pixels.length; i++) {
                    peakY[i] *= newTop / (float) top;
                    trace[i] *= newTop / (float) top;
                    target[i] *= newTop / (float) top;
                }
                top = newTop;
                return;
            }
            top = newTop;
            pixels = new int[Math.min(w, 2048)];
            peakY = new float[pixels.length];
            trace = new float[pixels.length];
            target = new float[pixels.length];
            image = Bitmap.createBitmap(pixels.length, ROWS, Bitmap.Config.ARGB_8888);
            clear();
        }

        private void history(Canvas c, double center, float origin, float pitch) {
            float pixelsPerHz = getWidth() / (float)span;
            for (int age = 0; age < count;) {
                int start = (head + age) % ROWS;
                int limit = Math.min(ROWS, start + count - age);
                int end = start + 1;
                while (end < limit && centers[end] == centers[start]
                        && widthsHz[end] == widthsHz[start]) end++;
                float mid = getWidth() * .5f + (float)(centers[start] - center) * pixelsPerHz;
                float half = widthsHz[start] * .5f * pixelsPerHz;
                int next = age + end - start;
                if (half > 0 && mid + half > 0 && mid - half < getWidth()) {
                    src.set(0, start, pixels.length, end);
                    dst.set(mid - half, origin + age * pitch, mid + half, origin + next * pitch);
                    c.drawBitmap(image, src, dst, filter);
                }
                age = next;
            }
        }

        @Override protected void onDraw(Canvas c) {
            if (image == null) return;
            int w = getWidth(), h = getHeight(), y = top + dp(28);
            int ticks = Math.max(2, Math.min(8, w / dp(90)));
            long shown = preview > 0 ? preview : dial;
            if (changed) {
                if (count == 0) {
                    imageSpan = span;
                    imageOffset = offset;
                }
                for (int i = 0; i <= ticks; i++) {
                    double hz = shown + (double)offset + (i / (double)ticks - .5) * span;
                    ticksText[i] = String.format(Locale.ROOT, "%.4f", hz / 1e6);
                }
                changed = false;
            }
            paint.setStyle(Paint.Style.FILL);
            if (count > 0) {
                long now = getDrawingTime();
                float elapsed = lastDraw == 0 ? 0 : Math.min(64, now - lastDraw);
                lastDraw = now;
                if (message == null) {
                    // Hold about one row of jitter margin. Speed up slightly
                    // after delayed frames and ease to a stop on starvation.
                    float speed = Math.min(1.5f, .8f + .2f * pending);
                    pending = Math.max(0, pending - elapsed * speed / ROW_MS);
                }
                float pitch = (h-y)/(float)(ROWS-4);
                float origin = y - pending * pitch;
                double center = shown + (double)offset;
                c.save();
                c.clipRect(0, y, w, h);
                history(c, center, origin, pitch);
                c.restore();
                // Until the first row at the new dial arrives, the live trace
                // still belongs to the previous capture, just like its row.
                c.save();
                c.translate(w * (.5f + (float)(centers[head] - center) / span), 0);
                c.scale(imageSpan / (float)span, 1);
                c.translate(-w / 2f, 0);
                float blend = 1 - (float)Math.exp(-elapsed / 45f);
                float fall = SpectrumColors.peakFall((long)elapsed);
                peaks.rewind();
                line.rewind();
                line.moveTo(0, top);
                for (int i = 0; i < trace.length; i++) {
                    trace[i] += (target[i] - trace[i]) * blend;
                    float x = i * (float)w / trace.length;
                    line.lineTo(x, trace[i]);
                    peakY[i] = Math.min(target[i], peakY[i] + fall);
                    if (i == 0) peaks.moveTo(x, peakY[i]);
                    else peaks.lineTo(x, peakY[i]);
                }
                if (pending > 0 && message == null && subscription != null) postInvalidateOnAnimation();
                line.lineTo(w, top);
                line.close();
                c.drawPath(line, fill);
                c.drawPath(peaks, peakPaint);
                c.restore();
            }
            paint.setTextSize(dp(11));
            for (int i = 0; i <= ticks; i++) {
                float x = w * i / (float)ticks;
                paint.setTextAlign(i == 0 ? Paint.Align.LEFT : i == ticks ? Paint.Align.RIGHT : Paint.Align.CENTER);
                paint.setColor(0xffb3cbd3);
                c.drawText(ticksText[i], x, y-dp(9), paint);
            }
            float center = w * (.5f - offset/span);
            RadioState state = RadioState.current();
            if (sideband != 0) {
                float edge = center + sideband * state.receiveSpectrum.spanHz(state.phoneMode) * (float)w / span;
                paint.setColor(0x24ffbf59);
                c.drawRect(Math.min(center, edge), y, Math.max(center, edge), h, paint);
                paint.setColor(0x99ffbf59);
                c.drawLine(edge, y, edge, h, paint);
                if (!state.phoneMode && tone > 0) {
                    float x = center + sideband * tone * (float)w / span;
                    paint.setColor(0xff77efbc);
                    c.drawLine(x, y, x, h, paint);
                }
            }
            paint.setColor(0x99ffbf59);
            c.drawLine(center, y, center, h, paint);
            if (message != null) {
                paint.setTextSize(dp(14));
                paint.setTextAlign(Paint.Align.CENTER);
                paint.setColor(0xe6081217);
                c.drawRect(0,h/2f-dp(20),w,h/2f+dp(20),paint);
                paint.setColor(Color.WHITE);
                c.drawText(message,w/2f,h/2f+dp(5),paint);
            }
        }
    }
}
