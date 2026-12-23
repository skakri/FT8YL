package radio.yl3ask.ft8yl.ui;

import radio.yl3ask.ft8yl.RadioState;

import android.animation.ValueAnimator;
import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Picture;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;

import radio.yl3ask.ft8yl.FT8Common;
import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.spectrum.SpectrumListener;
import radio.yl3ask.ft8yl.radio.DialFrequency;
import radio.yl3ask.ft8yl.timer.UtcTimer;

/** Renders the receiver's history without shifting or copying the existing pixels. */
public class WaterfallView extends FrameLayout {
    private static final int TILE_ROWS = 64;
    private static final int HISTORY_ROWS = SpectrumListener.HISTORY_ROWS;
    private static final int PREVIEW_OPACITY = 200;
    private static final long LABEL_FADE_MS = 240;
    private static final long LABEL_ENTRY_MS = 250;
    private static final int LABEL_EXIT_MS = 3000;
    private static final float LABEL_DP = 11;
    private static final float MIN_LABEL_DP = 6;
    private static final int SLOT_BOUNDARY_TOLERANCE_MS = 50;
    private static final PathInterpolator LABEL_FADE = new PathInterpolator(0.33f, 0f, 0.67f, 1f);

    /** One published scroll position shared by the GPU and Canvas annotations. */
    static final class ScrollFrame {
        static final ScrollFrame EMPTY = new ScrollFrame(null, 0, 0, 0);
        final SpectrumListener source;
        final long newest;
        private final long started;
        private final float pendingRows;

        ScrollFrame(SpectrumListener source, long newest, long started, float pendingRows) {
            this.source = source;
            this.newest = newest;
            this.started = started;
            this.pendingRows = pendingRows;
        }

        float remainingRows(long now) {
            return Math.max(0, pendingRows - (now - started) / (float) SpectrumListener.HOP_MS);
        }
    }

    private static final class Slot {
        final long utc;
        final int duration;
        final long firstFrame;
        final String label;
        final int sideband;
        long nextSlotFrame = Long.MAX_VALUE;

        Slot(long utc, int duration, long firstFrame, String label, int sideband) {
            this.utc = utc;
            this.duration = duration;
            this.firstFrame = firstFrame;
            this.label = label;
            this.sideband = sideband;
        }
    }

    private static final class MessageOverlay {
        final Slot slot;
        final Picture picture;
        final long dial;
        private final long fadeStarted;
        private final int fromOpacity;
        private final int toOpacity;
        private final long slideStarted;

        MessageOverlay(Slot slot, Picture picture, long dial, long fadeStarted, int fromOpacity, int toOpacity,
                       long slideStarted) {
            this.slot = slot;
            this.picture = picture;
            this.dial = dial;
            this.fadeStarted = fadeStarted;
            this.fromOpacity = fromOpacity;
            this.toOpacity = toOpacity;
            this.slideStarted = slideStarted;
        }

        boolean isSliding(long now) {
            return slideStarted >= 0 && now - slideStarted < LABEL_ENTRY_MS;
        }

        float slideProgress(long now) {
            if (!isSliding(now)) return 1f;
            float fraction = (now - slideStarted) / (float) LABEL_ENTRY_MS;
            return LABEL_FADE.getInterpolation(fraction);
        }

        boolean isFading(long now) {
            return fromOpacity != toOpacity && now - fadeStarted < LABEL_FADE_MS;
        }

        int opacityAt(long now) {
            if (!isFading(now)) return toOpacity;
            float fraction = (now - fadeStarted) / (float) LABEL_FADE_MS;
            return fromOpacity + Math.round((toOpacity - fromOpacity) * LABEL_FADE.getInterpolation(fraction));
        }
    }

    /** The waterfall is black in light mode too. */
    private final EmptyLogo emptyLogo = new EmptyLogo(getContext(), 0x26ffffff, () -> true);
    private final Bitmap[] tiles = new Bitmap[(HISTORY_ROWS + TILE_ROWS - 1) / TILE_ROWS];
    private final ArrayDeque<Slot> slots = new ArrayDeque<>();
    private final ArrayDeque<MessageOverlay> messages = new ArrayDeque<>();
    private final Rect sourceRect = new Rect();
    private final RectF targetRect = new RectF();
    private final Paint scrollPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint slotLine = new Paint();
    private final Paint timePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint touchPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint guides = new Paint();
    private final Paint messagePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint messageOutline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint messageStrike = new Paint(Paint.ANTI_ALIAS_FLAG);

    private SpectrumListener spectrum;
    private final long[] capturedDial = new long[HISTORY_ROWS];
    private final int[] capturedSideband = new int[HISTORY_ROWS];
    private boolean trackReceiveDial;
    private long dialPreview;
    private long displayDial;
    private int displaySideband;
    private int[] columns = new int[0];
    private int[] pixels = new int[0];
    private int newestRow;
    private int rowCount;
    private int newestSideband;
    private int spanHz = SpectrumListener.DISPLAY_MAX_HZ;
    private long newestFrame;
    private long newestFrameUtc;
    private long lastAnnotation;
    private SpectrumListener.Annotation earlyAnnotation;
    private MessageOverlay earlyOverlay;
    private ScrollFrame scroll = ScrollFrame.EMPTY;
    private WaterfallSurface surface;
    private boolean gpuFailed;
    private boolean markMessages = true;
    private boolean fadeLabelsAtBottom;
    private int touchX = -1;
    private int selectedHz = -1;

    public WaterfallView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setClickable(true);
        slotLine.setColor(0xff990000);
        slotLine.setStrokeWidth(dp(1));
        timePaint.setColor(Color.CYAN);
        timePaint.setTextSize(dp(10));
        timePaint.setShadowLayer(dp(1), 0, 0, Color.BLACK);
        touchPaint.setColor(Color.CYAN);
        touchPaint.setStrokeWidth(dp(1));
        guides.setColor(Color.GRAY);
        guides.setStrokeWidth(dp(1));
        guides.setPathEffect(new DashPathEffect(new float[]{6, 4}, 0));
        messagePaint.setTextSize(dp(LABEL_DP));
        messagePaint.setTextAlign(Paint.Align.CENTER);
        messageOutline.set(messagePaint);
        messageOutline.setColor(Color.BLACK);
        messageOutline.setStyle(Paint.Style.FILL_AND_STROKE);
        messageOutline.setStrokeWidth(dp(3));
        messageStrike.setStrokeWidth(dp(1));
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        updateSurface();
    }

    @Override
    protected void onVisibilityChanged(android.view.View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE) {
            updateHistory();
        }
    }

    private void updateSurface() {
        if (spectrum == null || !isAttachedToWindow()) {
            if (surface != null) {
                removeView(surface);
                surface = null;
            }
            return;
        }
        if (surface == null && !gpuFailed && isHardwareAccelerated()) {
            ActivityManager manager = getContext().getSystemService(ActivityManager.class);
            if (manager != null && manager.getDeviceConfigurationInfo().reqGlEsVersion >= 0x30000) {
                surface = new WaterfallSurface(getContext(), this::useCanvasAfterGpuFailure);
                addView(surface, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            }
        }
    }

    private void useCanvasAfterGpuFailure() {
        gpuFailed = true;
        if (surface != null) {
            removeView(surface);
            surface = null;
        }
        resetDisplay(getWidth());
        updateHistory();
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }

    public void setSpectrumSource(SpectrumListener source) {
        if (spectrum != source) {
            spectrum = source;
            updateSurface();
            resetDisplay(getWidth());
            updateHistory();
        }
    }

    public void setMarkMessages(boolean enabled) {
        markMessages = enabled;
        invalidate();
    }

    public void setFadeLabelsAtBottom(boolean enabled) {
        fadeLabelsAtBottom = enabled;
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        resetDisplay(w);
        updateHistory();
    }

    private void resetDisplay(int width) {
        Arrays.fill(tiles, null);
        slots.clear();
        messages.clear();
        earlyAnnotation = null;
        earlyOverlay = null;
        columns = new int[surface == null ? width : 0];
        pixels = new int[columns.length];
        newestRow = 0;
        rowCount = 0;
        newestFrame = 0;
        newestFrameUtc = 0;
        lastAnnotation = 0;
        scroll = new ScrollFrame(spectrum, 0, 0, 0);
    }

    public void setTrackReceiveDial(boolean enabled) {
        trackReceiveDial = enabled;
        invalidate();
    }

    public void previewReceiveDial(long hz) {
        dialPreview = hz;
        invalidate();
    }

    public void updateHistory() {
        if (spectrum == null || !isShown() || getWidth() == 0 || getHeight() == 0) {
            return;
        }
        List<SpectrumListener.Frame> frames = spectrum.framesAfter(newestFrame);
        if (!frames.isEmpty() && newestFrame != 0 && frames.get(0).number != newestFrame + 1)
            resetDisplay(getWidth());
        boolean animate = rowCount > 0 && !frames.isEmpty() && frames.size() < HISTORY_ROWS;
        for (SpectrumListener.Frame frame : frames) {
            append(frame);
        }
        long oldest = newestFrame - rowCount + 1;
        while (!slots.isEmpty() && slots.getFirst().nextSlotFrame <= oldest) {
            slots.removeFirst();
        }
        while (!messages.isEmpty() && messages.getFirst().slot.nextSlotFrame <= oldest) {
            messages.removeFirst();
        }
        SpectrumListener.AnnotationUpdate annotations = spectrum.annotationsAfter(lastAnnotation);
        long now = SystemClock.uptimeMillis();
        for (SpectrumListener.Annotation annotation : annotations.completed) {
            if (annotation.frame > newestFrame) break;
            Slot slot = slotFor(annotation);
            if (slot != null) {
                MessageOverlay previous = earlyOverlay != null && earlyOverlay.slot == slot ? earlyOverlay : null;
                messages.addLast(recordMessages(slot, annotation, now, false, previous));
            }
            lastAnnotation = annotation.number;
        }
        if (!frames.isEmpty()) {
            float pendingRows = animate
                    ? Math.min(SpectrumListener.SCROLL_AHEAD_ROWS, scroll.remainingRows(now) + frames.size())
                    : 0;
            scroll = new ScrollFrame(spectrum, newestFrame, now, pendingRows);
        }
        SpectrumListener.Annotation preview = annotations.early;
        Slot previewSlot = preview == null || preview.frame > newestFrame ? null : slotFor(preview);
        if (previewSlot == null) preview = null;
        boolean previewChanged = preview != earlyAnnotation;
        if (previewChanged) {
            earlyAnnotation = preview;
            earlyOverlay = preview == null ? null : recordMessages(previewSlot, preview, now, true, null);
        }
        if (!frames.isEmpty() || !annotations.completed.isEmpty() || previewChanged) {
            invalidate();
        }
    }

    private Slot slotFor(SpectrumListener.Annotation annotation) {
        Ft8Message message = annotation.messages.get(0);
        long utc = message.getSlotStartUtc();
        int duration = message.signalFormat == FT8Common.FT4_MODE
                ? FT8Common.FT4_SLOT_TIME_MILLISECOND : FT8Common.FT8_SLOT_TIME_MILLISECOND;
        Slot matching = null;
        for (Slot slot : slots) {
            if (slot.utc != utc || slot.duration != duration) continue;
            matching = slot;
            if (annotation.frame >= slot.firstFrame && annotation.frame < slot.nextSlotFrame) return slot;
        }
        return matching;
    }

    private void append(SpectrumListener.Frame frame) {
        if (surface == null) {
            appendCanvasRow(frame);
        }

        if (frame.slotDuration == 0) {
            Slot previous = slots.peekLast();
            if (previous != null && previous.nextSlotFrame == Long.MAX_VALUE)
                previous.nextSlotFrame = frame.number;
        } else {
            long slotNumber = Math.floorDiv(frame.utc + SLOT_BOUNDARY_TOLERANCE_MS, frame.slotDuration);
            long slotStart = slotNumber * frame.slotDuration;
            Slot previous = slots.peekLast();
            if (previous == null || previous.nextSlotFrame != Long.MAX_VALUE || previous.utc != slotStart || previous.duration != frame.slotDuration) {
                String label = null;
                if (previous != null && previous.nextSlotFrame == Long.MAX_VALUE) {
                    previous.nextSlotFrame = frame.number;
                    String time = UtcTimer.formatUtcTime(slotStart);
                    if (frame.slotDuration == FT8Common.FT4_SLOT_TIME_MILLISECOND) {
                        time += Math.floorMod(slotStart, 1000) == 500 ? ".5" : ".0";
                    }
                    label = time + " ↑ " + Math.floorMod(slotNumber, 2) + " ↑";
                }
                long firstFrame = frame.number;
                if (previous == null) {
                    // A new view may start with only the latter part of a slot.
                    long elapsedMs = frame.utc + SLOT_BOUNDARY_TOLERANCE_MS - slotStart;
                    firstFrame -= Math.round(elapsedMs / (float) SpectrumListener.HOP_MS);
                }
                slots.addLast(new Slot(slotStart, frame.slotDuration, firstFrame, label, frame.receiveSideband));
            }
        }
        if (spanHz != frame.spanHz) touchX = -1;
        spanHz = frame.spanHz;
        newestSideband = frame.receiveSideband;
        newestFrame = frame.number;
        newestFrameUtc = frame.utc;
        rowCount = Math.min(rowCount + 1, HISTORY_ROWS);
    }

    private void appendCanvasRow(SpectrumListener.Frame frame) {
        newestRow = (newestRow + HISTORY_ROWS - 1) % HISTORY_ROWS;
        int tileNumber = newestRow / TILE_ROWS;
        if (tiles[tileNumber] == null) {
            int rows = Math.min(TILE_ROWS, HISTORY_ROWS - tileNumber * TILE_ROWS);
            tiles[tileNumber] = Bitmap.createBitmap(columns.length, rows, Bitmap.Config.ARGB_8888);
        }
        capturedDial[newestRow] = frame.receiveDialHz;
        capturedSideband[newestRow] = frame.receiveSideband;
        SpectrumListener.resample(frame.bins, columns);
        for (int x = 0; x < columns.length; x++) {
            pixels[x] = SpectrumColors.color(columns[x]);
        }
        tiles[tileNumber].setPixels(pixels, 0, pixels.length, 0, newestRow % TILE_ROWS, pixels.length, 1);
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        displayDial = dialPreview > 0 ? dialPreview : RadioState.current().band;
        displaySideband = trackReceiveDial ? newestSideband : 0;
        if (surface == null) {
            canvas.drawColor(Color.BLACK);
        } else {
            surface.present(scroll, displayDial, displaySideband);
        }
        super.dispatchDraw(canvas);
        if (rowCount == 0) emptyLogo.draw(canvas, getWidth(), getHeight());

        float rowHeight = getHeight() / (float) SpectrumListener.VISIBLE_ROWS;
        long now = SystemClock.uptimeMillis();
        float offset = -rowHeight * scroll.remainingRows(now);
        if (surface == null) {
            drawHistory(canvas, rowHeight, offset);
        }
        for (Slot slot : slots) {
            if (slot.label == null) continue;
            float y = (newestFrame - slot.firstFrame) * rowHeight + offset;
            if (y < 0 || y >= getHeight()) continue;
            canvas.drawLine(0, y, getWidth(), y, slotLine);
            canvas.drawText(slot.label, dp(18), y + dp(14), timePaint);
        }
        boolean labelAnimating = false;
        if (markMessages) {
            for (MessageOverlay overlay : messages) {
                labelAnimating |= drawMessageOverlay(canvas, overlay, rowHeight, offset, now);
            }
            if (earlyOverlay != null) {
                labelAnimating |= drawMessageOverlay(canvas, earlyOverlay, rowHeight, offset, now);
            }
        }
        if (touchX > 0) {
            drawFrequencySelection(canvas);
        }
        if (offset < 0 || labelAnimating) {
            postInvalidateOnAnimation();
        }
    }

    private void drawHistory(Canvas canvas, float rowHeight, float offset) {
        int row = newestRow;
        int drawn = 0;
        while (drawn < rowCount) {
            Bitmap tile = tiles[row / TILE_ROWS];
            int top = row % TILE_ROWS;
            int count = Math.min(rowCount - drawn, tile.getHeight() - top);
            float left = 0;
            boolean reversed = false;
            if (displaySideband != 0) {
                long dial = capturedDial[row];
                int sideband = capturedSideband[row];
                int matching = 1;
                while (matching < count && capturedDial[row + matching] == dial
                        && capturedSideband[row + matching] == sideband) matching++;
                count = matching;
                left = DialFrequency.waterfallOffset(dial, displayDial, displaySideband,
                        spanHz, getWidth());
                reversed = displaySideband != sideband;
                if (reversed) left -= getWidth();
            }
            if (left < getWidth() && left + getWidth() > 0) {
                sourceRect.set(0, top, tile.getWidth(), top + count);
                targetRect.set(left, drawn * rowHeight + offset, left + getWidth(), (drawn + count) * rowHeight + offset);
                int save = canvas.save();
                if (reversed) canvas.scale(-1, 1, targetRect.centerX(), 0);
                canvas.drawBitmap(tile, sourceRect, targetRect, scrollPaint);
                canvas.restoreToCount(save);
            }
            drawn += count;
            row = (row + count) % HISTORY_ROWS;
        }
    }

    private boolean drawMessageOverlay(Canvas canvas, MessageOverlay overlay, float rowHeight,
                                       float offset, long now) {
        Slot slot = overlay.slot;
        if (displaySideband != 0 && slot.sideband != displaySideband) return false;
        float horizontalOffset = displaySideband == 0 ? 0
                : DialFrequency.waterfallOffset(overlay.dial, displayDial, displaySideband,
                        spanHz, getWidth());
        if (Math.abs(horizontalOffset) >= getWidth()) return false;
        boolean receiving = slot.nextSlotFrame == Long.MAX_VALUE;
        float slotEnd;
        if (receiving) {
            // Project the unreceived boundary above the live edge.
            long remainingMs = Math.max(0,
                    slot.utc + slot.duration - SLOT_BOUNDARY_TOLERANCE_MS - newestFrameUtc);
            slotEnd = offset - remainingMs * rowHeight / SpectrumListener.HOP_MS;
        } else {
            slotEnd = (newestFrame - slot.nextSlotFrame) * rowHeight + offset;
        }
        float bottom = (newestFrame - slot.firstFrame) * rowHeight + offset;
        if (slotEnd >= bottom || slotEnd >= getHeight()) return false;

        float center = (slotEnd + bottom) / 2f;
        boolean sliding = overlay.isSliding(now);
        if (sliding) {
            float drift = Math.min(dp(16), (bottom - slotEnd) * 0.12f);
            float roomAboveCenter = Math.max(0, center - Math.max(0, slotEnd));
            center -= Math.min(drift, roomAboveCenter) * 0.5f * (1f - overlay.slideProgress(now));
        }
        boolean animating = overlay.isFading(now) || sliding;
        float opacity = overlay.opacityAt(now) / (float) overlay.toOpacity;
        if (fadeLabelsAtBottom && !receiving) {
            float fadeHeight = rowHeight * LABEL_EXIT_MS / SpectrumListener.HOP_MS;
            float visibleFraction = Math.max(0, Math.min(1, (getHeight() - center) / fadeHeight));
            opacity *= LABEL_FADE.getInterpolation(visibleFraction);
        }
        int alpha = Math.round(opacity * 255);
        if (alpha == 0) return animating;

        int save = canvas.save();
        canvas.clipRect(0, 0, getWidth(), getHeight());
        canvas.translate(horizontalOffset, center - overlay.picture.getHeight() / 2f);
        if (alpha < 255) {
            canvas.saveLayerAlpha(0, 0, overlay.picture.getWidth(), overlay.picture.getHeight(), alpha);
        }
        canvas.drawPicture(overlay.picture);
        canvas.restoreToCount(save);
        return animating;
    }

    /** Shrinks a label of [length] to fit a slot of [slotHeight], down to the smallest readable size. */
    static float labelScale(float length, float slotHeight) {
        return Math.max(MIN_LABEL_DP / LABEL_DP, Math.min(1f, slotHeight / length));
    }

    private MessageOverlay recordMessages(Slot slot, SpectrumListener.Annotation annotation, long now,
                                          boolean preview, MessageOverlay previous) {
        boolean animate = ValueAnimator.areAnimatorsEnabled();
        int opacity = preview ? PREVIEW_OPACITY : 255;
        Picture picture = new Picture();
        Canvas canvas = picture.beginRecording(getWidth(), getHeight());
        float center = getHeight() / 2f;
        float slotHeight = getHeight() * (float) slot.duration / SpectrumListener.HISTORY_MS;
        messageOutline.setAlpha(opacity);
        for (Ft8Message message : annotation.messages) {
            float x = frequencyX(message.freq_hz);
            int color = Color.CYAN;
            if (message.isFollow_Callsign || message.isPotaSota) {
                color = getContext().getColor(R.color.follow_callsign);
            } else if (message.checkIsCQ()) {
                color = getContext().getColor(R.color.cq_callsign);
            } else if (GeneralVariables.checkIsMyCallsign(message.getCallsignFrom())
                    || GeneralVariables.checkIsMyCallsign(message.getCallsignTo())) {
                color = getContext().getColor(R.color.calling_callsign);
            }
            messagePaint.setColor(color);
            messagePaint.setAlpha(opacity);
            String text = message.getMessageText(true);
            int save = canvas.save();
            canvas.rotate(90, x, center);
            float length = messagePaint.measureText(text);
            float scale = labelScale(length + dp(6), slotHeight);
            canvas.scale(scale, scale, x, center);
            canvas.drawText(text, x, center, messageOutline);
            canvas.drawText(text, x, center, messagePaint);
            if (GeneralVariables.checkQSLCallsign(message.getCallsignFrom())) {
                float halfLength = length / 2f;
                messageStrike.setColor(color);
                messageStrike.setAlpha(opacity);
                float strikeY = center - dp(4);
                canvas.drawLine(x - halfLength, strikeY, x + halfLength, strikeY, messageStrike);
            }
            canvas.restoreToCount(save);
        }
        picture.endRecording();

        int fromOpacity = opacity;
        long slideStarted = -1;
        if (animate && preview) {
            fromOpacity = 0;
            slideStarted = now;
        } else if (animate && previous != null) {
            fromOpacity = previous.opacityAt(now);
            slideStarted = previous.slideStarted;
        }
        return new MessageOverlay(slot, picture, annotation.messages.get(0).band, now, fromOpacity, opacity, slideStarted);
    }

    private void drawFrequencySelection(Canvas canvas) {
        boolean onRight = touchX > getWidth() / 2;
        timePaint.setTextAlign(onRight ? Paint.Align.RIGHT : Paint.Align.LEFT);
        canvas.drawText(selectedHz + " Hz", touchX + (onRight ? -dp(4) : dp(4)), dp(28), timePaint);
        timePaint.setTextAlign(Paint.Align.LEFT);
        canvas.drawLine(touchX, 0, touchX, getHeight(), touchPaint);
        // Bracket where a signal sent from this tone would sit: the tone and the bandwidth above it.
        float left = frequencyX(selectedHz);
        float right = frequencyX(selectedHz
                + radio.yl3ask.ft8yl.FT8Common.signalWidthHz(RadioState.current().isFT4));
        canvas.drawLine(left, 0, left, getHeight(), guides);
        canvas.drawLine(right, 0, right, getHeight(), guides);
    }

    private float frequencyX(float hz) {
        return hz * getWidth() / spanHz;
    }

    public void showFrequencyGuide(int hz) {
        selectedHz = hz;
        touchX = hz > 0 ? Math.round(frequencyX(hz)) : -1;
        invalidate();
    }
}
