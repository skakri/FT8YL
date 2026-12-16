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
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.lifecycle.SavedStateHandle;

import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.digibrig.DigibrigConnector;

/** Independent, read-only view of the G90 quadrature output. */
public final class PanadapterView extends LinearLayout {
    private final Plot plot;
    private final TextView label;
    private final float density = getResources().getDisplayMetrics().density;
    private MainViewModel model;
    // A close must run before the next read, even across fragment recreation.
    private static final ExecutorService stream = Executors.newSingleThreadExecutor(
            r -> new Thread(r, "iq-spectrum"));
    private static final ExecutorService history = Executors.newSingleThreadExecutor(
            r -> new Thread(r, "iq-history"));
    private Object subscription;
    private DigibrigConnector source;
    private long dial;
    private int span = 80000;
    private float offset;

    public PanadapterView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(VERTICAL);
        setClickable(true);
        plot = new Plot(context);
        addView(plot, new LayoutParams(-1, 0, 1));
        LinearLayout bar = new LinearLayout(context);
        addView(bar, new LayoutParams(-1, dp(48)));
        button(bar, "−", "Zoom out", () -> zoom(span * 2, .5f));
        label = new TextView(context);
        label.setTextColor(0xffc7dce2);
        label.setTextSize(12);
        label.setGravity(android.view.Gravity.CENTER);
        bar.addView(label, new LayoutParams(0, -1, 1));
        button(bar, "+", "Zoom in", () -> zoom(span / 2, .5f));
        button(bar, "Reset", "Center and reset zoom", () -> zoom(80000, .5f));
    }

    private int dp(int value) { return Math.round(value * density); }

    private void button(LinearLayout bar, String text, String description, Runnable action) {
        TextView button = new TextView(getContext());
        button.setText(text);
        button.setTextColor(0xff77e4ec);
        button.setTextSize(text.length() == 1 ? 21 : 13);
        button.setContentDescription(description);
        button.setGravity(android.view.Gravity.CENTER);
        button.setBackgroundResource(R.drawable.spectrum_header_action);
        button.setOnClickListener(v -> action.run());
        bar.addView(button, new LayoutParams(dp(text.length() == 1 ? 48 : 64), -1));
    }

    private SavedStateHandle viewport;

    void restoreViewport(SavedStateHandle state) {
        viewport = state;
        Integer width = state.get("iq.span");
        Float center = state.get("iq.offset");
        offset = center == null ? 0f : center;
        zoom(width == null ? 80000 : width, .5f);
    }

    private void zoom(int hz, float anchor) {
        int next = Math.max(2500, Math.min(80000, hz));
        offset += (anchor - .5f) * (span - next);
        span = next;
        int limit = (80000 - span) / 2;
        offset = Math.min(limit, Math.max(-limit, offset));
        if (viewport != null) {
            viewport.set("iq.span", span);
            viewport.set("iq.offset", offset);
        }
        label.setText(String.format(Locale.ROOT, "%.1f kHz  ·  %+.1f kHz", span / 1000f, offset / 1000f));
        plot.changed = true;
        plot.invalidate();
    }

    void start(MainViewModel model) {
        if (subscription != null) return;
        this.model = model;
        subscription = new Object();
        zoom(span, .5f);
        plot.clear();
        poll.run();
    }

    void stop() {
        removeCallbacks(poll);
        closeSource();
        subscription = null;
        model = null;
    }

    @Override protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    private void closeSource() {
        DigibrigConnector old = source;
        source = null;
        if (old != null) stream.execute(() -> {
            try { old.spectrumRow(false); } catch (IOException ignored) { }
        });
    }

    // One outstanding read at most. A slow UI cannot queue a backlog of frames.
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (subscription == null) return;
            DigibrigConnector link = model.receiveDigibrig();
            boolean tx = model.isTransmitAudioActive();
            if (link != source || tx) closeSource();
            if (tx || link == null || !link.isConnected()) {
                plot.status(tx ? "TX  ·  paused" : "Waiting for Digibrig");
                postDelayed(this, 200);
                return;
            }
            RadioState state = RadioState.current();
            long frequency = state.band;
            if (dial != frequency || source == null && plot.count == 0) {
                dial = frequency;
                plot.clear();
            }
            source = link;
            Object owner = subscription;
            long requested = SystemClock.uptimeMillis();
            stream.execute(() -> {
                try {
                    long started = SystemClock.uptimeMillis();
                    byte[] row = link.spectrumRow(true);
                    long ready = SystemClock.uptimeMillis();
                    post(() -> {
                        if (subscription != owner) return;
                        if (!model.isTransmitAudioActive() && model.receiveDigibrig() == link
                                && state.isCurrent()) {
                            long delivered = SystemClock.uptimeMillis();
                            // Report delays of at least three row periods, before drawing.
                            if (delivered - requested >= 3 * Plot.ROW_MS)
                                Log.i("Digibrig", "Spectrum delay worker_ms=" + (started - requested)
                                        + " read_ms=" + (ready - started) + " ui_ms=" + (delivered - ready));
                            plot.append(row);
                        }
                        run();
                    });
                } catch (IOException error) {
                    post(() -> {
                        if (subscription != owner) return;
                        plot.status("I/Q unavailable · check card and bridge");
                        postDelayed(this, 2500);
                    });
                }
            });
        }
    };

    // Preserve full resolution in the ring so a zoom also applies to past rows.
    private final class Plot extends View {
        static final int ROWS = 384;
        static final float ROW_MS = 32f; // 3072 samples at 96 kHz
        final Paint filter = new Paint(Paint.FILTER_BITMAP_FLAG);
        final String[] ticksText = new String[9];
        long lastDraw;
        float pending;
        float[] trace, target;
        final byte[][] rows = new byte[ROWS][];
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path line = new Path();
        final int[] colors = new int[256];
        final Rect src = new Rect();
        final RectF dst = new RectF();
        final ScaleGestureDetector pinch;
        Bitmap image;
        int[] pixels;
        int head, count;
        boolean changed = true;
        boolean projecting, rebuild;
        int[] scratch;
        int imageSpan;
        float imageOffset;
        long generation;
        float lastX;
        String message;

        Plot(Context context) {
            super(context);
            int[] stops = {0xff081217,0xff0a2853,0xff126aa2,0xff19ceb8,0xfff0e677,0xffff8643};
            for (int i = 0; i < colors.length; i++) {
                float t = Math.max(0, Math.min(4.999f, (i - 32) / 18f));
                int j = (int)t;
                colors[i] = androidx.core.graphics.ColorUtils.blendARGB(stops[j], stops[j+1], t-j);
            }
            pinch = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScale(ScaleGestureDetector d) {
                    zoom(Math.round(span / d.getScaleFactor()), d.getFocusX() / getWidth());
                    return true;
                }
            });
        }

        void status(String text) { message = text; invalidate(); }

        void clear() {
            generation++;
            rebuild = false;
            count = head = 0;
            imageSpan = span;
            imageOffset = offset;
            lastDraw = 0;
            pending = 0;
            changed = true;
            status("Connecting I/Q…");
        }

        void append(byte[] row) {
            // Moving the ring head must leave the visible history in place.
            // Advance it fractionally on display frames, independent of QUIC bursts.
            if (count > 0) pending = Math.min(4, pending + 1);
            head = (head + ROWS - 1) % ROWS;
            rows[head] = row;
            count = Math.min(count + 1, ROWS);
            if (image != null) render(head);
            status(null);
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            pinch.onTouchEvent(event);
            if (event.getActionMasked() == MotionEvent.ACTION_MOVE && event.getPointerCount() == 1) {
                offset += (lastX - event.getX()) * span / getWidth();
                zoom(span, .5f);
            }
            lastX = event.getX(event.getActionMasked() == MotionEvent.ACTION_POINTER_UP
                    && event.getActionIndex() == 0 ? 1 : 0);
            return true;
        }

        private void project(byte[] bins, int width, int spanHz, float center,
                             int[] output, int base, float[] levels, int height) {
            float first = bins.length * (.5f + (center - spanHz * .5f) / 96000f);
            float step = spanHz * (float)bins.length / (96000f * width);
            for (int x = 0; x < width; x++) {
                int start = (int)(first + x * step);
                int end = (int)(first + (x+1) * step);
                int peak = bins[start] & 255;
                for (int k = start+1; k < end; k++) peak = Math.max(peak, bins[k] & 255);
                output[base + x] = colors[peak];
                if (levels != null)
                    levels[x] = height * (1 - Math.min(1, Math.max(0, (peak - 26) / 110f)));
            }
        }

        private void render(int index) {
            // Keep incoming rows aligned with the currently displayed bitmap.
            project(rows[index], pixels.length, imageSpan, imageOffset, pixels, 0,
                    index == head ? target : null, top);
            if (index == head && (changed || count == 1))
                System.arraycopy(target, 0, trace, 0, trace.length);
            image.setPixels(pixels, 0, pixels.length, 0, index, pixels.length, 1);
        }

        private void reproject() {
            if (projecting || subscription == null || image == null || count == 0) return;
            if (!rebuild && imageSpan == span && imageOffset == offset) return;
            // Each JNI read returns a new immutable row. Snapshot references only,
            // and coalesce gesture events while one projection is in flight.
            projecting = true;
            long version = generation;
            int width = pixels.length, nextSpan = span, first = head, size = count;
            float nextOffset = offset;
            byte[][] snapshot = rows.clone();
            if (scratch == null || scratch.length != width * ROWS) scratch = new int[width * ROWS];
            int[] buffer = scratch;
            history.execute(() -> {
                for (int i = 0; i < size; i++) {
                    int slot = (first + i) % ROWS;
                    project(snapshot[slot], width, nextSpan, nextOffset, buffer, slot * width, null, 0);
                }
                post(() -> {
                    projecting = false;
                    if (subscription == null) return;
                    if (version == generation) {
                        image.setPixels(buffer, 0, width, 0, 0, width, ROWS);
                        rebuild = false;
                        imageSpan = nextSpan;
                        imageOffset = nextOffset;
                        changed = true;
                        // Refresh the trace and only the rows received since the snapshot.
                        for (int i = 0; i < count; i++) {
                            int slot = (head + i) % ROWS;
                            if (i > 0 && snapshot[slot] == rows[slot]) break;
                            render(slot);
                        }
                        invalidate();
                    }
                    reproject();
                });
            });
        }

        int top;
        @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            if (w == 0 || h == 0) return;
            generation++;
            top = Math.min(dp(105), h / 4);
            pixels = new int[Math.min(w, 2048)];
            trace = new float[pixels.length];
            target = new float[pixels.length];
            image = Bitmap.createBitmap(pixels.length, ROWS, Bitmap.Config.ARGB_8888);
            imageSpan = span;
            rebuild = count > 0;
            imageOffset = offset;
            changed = true;
        }

        private void strip(Canvas c, int start, int length, float y, float height) {
            if (length == 0) return;
            src.set(0, start, pixels.length, start + length);
            dst.set(0, y, getWidth(), y + height);
            c.drawBitmap(image, src, dst, filter);
        }

        @Override protected void onDraw(Canvas c) {
            if (image == null) return;
            int w = getWidth(), h = getHeight(), y = top + dp(28);
            int ticks = w >= dp(600) ? 8 : 4;
            if (changed) {
                if (count == 0) {
                    imageSpan = span;
                    imageOffset = offset;
                }
                reproject();
                for (int i = 0; i <= ticks; i++) {
                    double hz = dial + (double)imageOffset + (i / (double)ticks - .5) * imageSpan;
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
                int n = Math.min(ROWS-head, count);
                float pitch = (h-y)/(float)(ROWS-4);
                float origin = y - pending * pitch;
                c.save();
                c.clipRect(0, y, w, h);
                strip(c, head, n, origin, n*pitch);
                strip(c, 0, count-n, origin+n*pitch, (count-n)*pitch);
                c.restore();
                float blend = 1 - (float)Math.exp(-elapsed / 45f);
                line.rewind();
                for (int i = 0; i < trace.length; i++) {
                    trace[i] += (target[i] - trace[i]) * blend;
                    if (i == 0) line.moveTo(0, trace[i]);
                    else line.lineTo(i * (float)w / trace.length, trace[i]);
                }
                if (pending > 0 && message == null && subscription != null) postInvalidateOnAnimation();
                paint.setColor(0xff77e4ec);
                paint.setStrokeWidth(density);
                paint.setStyle(Paint.Style.STROKE);
                c.drawPath(line, paint);
                paint.setStyle(Paint.Style.FILL);
            }
            paint.setTextSize(dp(11));
            for (int i = 0; i <= ticks; i++) {
                float x = w * i / (float)ticks;
                paint.setTextAlign(i == 0 ? Paint.Align.LEFT : i == ticks ? Paint.Align.RIGHT : Paint.Align.CENTER);
                paint.setColor(0xffb3cbd3);
                c.drawText(ticksText[i], x, y-dp(9), paint);
            }
            float center = w * (.5f - imageOffset/imageSpan);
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
