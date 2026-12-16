package radio.yl3ask.ft8yl.ui;

import radio.yl3ask.ft8yl.RadioState;
/**
 * Frequency ruler custom view.
 * @author BGY70Z
 * @date 2023-03-20
 */

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Color;


import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;

import androidx.annotation.Nullable;

import radio.yl3ask.ft8yl.MainViewModel;

public class RulerFrequencyView extends View {
    private static final String TAG = "RulerFrequencyView";
    private int rulerWidth = getWidth();
    private int freq = 1000;
    private int spanHz = 3000;
    private final Paint zonePaint = new Paint();
    private final Paint sentPaint = new Paint();
    private radio.yl3ask.ft8yl.RadioPanelController.RadioPanelState radioPanel;

    public void setSpanHz(int hz) {
        if (spanHz == hz) return;
        spanHz = hz;
        invalidate();
    }

    public RulerFrequencyView(Context context) {
        super(context);
    }

    public RulerFrequencyView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    public RulerFrequencyView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        //Log.d(TAG, String.format("onDraw: rulerWidth:%d,getWidth:%d", rulerWidth, getWidth()));
        drawRuler(canvas);
        super.onDraw(canvas);
    }

    /**
     * Convert dp to pixels
     *
     * @param dp dp value
     * @return pixels
     */
    private int dpToPixel(int dp) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp
                , getResources().getDisplayMetrics());
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        //Log.d(TAG, String.format("onSizeChanged: rulerWidth:%d,getWidth:%d", w, getWidth()));
        rulerWidth = w;
        super.onSizeChanged(w, h, oldw, oldh);
    }

    @SuppressLint({"DefaultLocale", "ResourceAsColor"})
    public void drawRuler(Canvas canvas) {
        int top = 1;
        //rulerWidth=getRight();
        float pixelsPerHz = rulerWidth / (float) spanHz;
        int lineWidth = Math.max(1, dpToPixel(1));
        int lineHeight = dpToPixel(2);
        Rect rect = new Rect();
        Paint paint = new Paint();
        paint.setColor(Color.CYAN);
        Paint labels = new Paint(Paint.ANTI_ALIAS_FLAG);
        labels.setTextSize(dpToPixel(8));
        labels.setColor(Color.CYAN);
        int interval = pixelsPerHz * 500 < labels.measureText("5000Hz") * 1.5f ? 1000 : 500;
        for (int hz = 0; hz <= spanHz; hz += 100) {
            boolean major = hz % interval == 0;
            int x = Math.round(hz * pixelsPerHz);
            rect.set(x, top, x + lineWidth, top + lineHeight * (major ? 3 : 1));
            canvas.drawRect(rect, paint);
            if (major) {
                labels.setTextAlign(hz == 0 ? Paint.Align.LEFT : hz == spanHz ? Paint.Align.RIGHT : Paint.Align.CENTER);
                canvas.drawText(hz + "Hz", x, rect.bottom + dpToPixel(8), labels);
            }
        }
        //Main line
        rect.top = 1;
        rect.left = 0;
        rect.right = rulerWidth;
        rect.bottom = (int) (rect.top + 2*getResources().getDisplayMetrics().density);
        canvas.drawRect(rect, paint);

        //Current frequency range marker, red block
        if (RadioState.current().phoneMode) return;
        Rect mark = new Rect();
        paint.setColor(0xffff0000);
        mark.top = 1;
        // The signal occupies the base tone and the bandwidth above it.
        mark.left = Math.round(pixelsPerHz * freq);
        mark.right = Math.round(pixelsPerHz * (freq + radio.yl3ask.ft8yl.FT8Common.signalWidthHz(RadioState.current().isFT4)));
        mark.bottom = (int) (mark.top + 3*getResources().getDisplayMetrics().density);
        canvas.drawRect(mark, paint);
		
		
		
		
        // Receive in the top half. Below it, the transmitter's zones on this axis, moved by the TX
        // dial's offset from the RX dial so the tone marker shows where the transmission lands.
        int half = getHeight() / 2;
        drawSentAudio(canvas, pixelsPerHz, half);
        drawZones(canvas, pixelsPerHz, 0, half, 0, 0, 200, 2800, 3000);
        radio.yl3ask.ft8yl.RadioPanelController.RadioPanelState panel = radioPanel;
        long txOffset = panel == null ? 0 : panel.txDialOffsetHz(freq);
        drawZones(canvas, pixelsPerHz, half, getHeight(), txOffset, 1000, 1500, 2500, 2800);
    }

    /**
     * Green from {@code safeStart} to {@code safeEnd} Hz of audio, yellow out to the caution edges,
     * shifted by {@code offsetHz}. Receive: the SSB filter passes about 200-2800 Hz and rolls off
     * beyond. Transmit: below 1500 Hz a tone's 2nd harmonic falls inside the passband and goes out
     * on the air if the audio chain distorts; above about 2500 Hz the transmit filter rolls off.
     */
    private void drawZones(Canvas canvas, float pixelsPerHz, int top, int bottom, long offsetHz,
                           int cautionStart, int safeStart, int safeEnd, int cautionEnd) {
        zonePaint.setColor(Color.YELLOW);
        zonePaint.setAlpha(45);
        canvas.drawRect(x(pixelsPerHz, cautionStart + offsetHz), top, x(pixelsPerHz, safeStart + offsetHz), bottom, zonePaint);
        canvas.drawRect(x(pixelsPerHz, safeEnd + offsetHz), top, x(pixelsPerHz, cautionEnd + offsetHz), bottom, zonePaint);
        zonePaint.setColor(Color.GREEN);
        zonePaint.setAlpha(70);
        canvas.drawRect(x(pixelsPerHz, safeStart + offsetHz), top, x(pixelsPerHz, safeEnd + offsetHz), bottom, zonePaint);
    }

    private java.util.function.Supplier<radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal> transmitter = () -> null;

    /** The session whose transmission this view draws. */
    public void setTransmitter(java.util.function.Supplier<radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal> transmitter) {
        this.transmitter = transmitter;
    }

    /**
     * While transmitting, a waterfall of the sent audio under the zones, newest symbol at the top,
     * where it lands on the air: behind the transmit band when sent through split or Fake It,
     * otherwise behind the receive band. It shows only once the audio is on air.
     */
    private void drawSentAudio(Canvas canvas, float pixelsPerHz, int half) {
        radio.yl3ask.ft8yl.spectrum.TxSpectrogram tx = radio.yl3ask.ft8yl.spectrum.TxSpectrogram.current();
        radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal signal = transmitter.get();
        boolean transmitting = signal != null && signal.isTransmitAudioActive();
        if (transmitting) postInvalidateDelayed(tx == null ? 100 : tx.symbolMs / 2);
        if (tx == null || !transmitting) return;
        long played = android.os.SystemClock.elapsedRealtime() - tx.startMs;
        int shown = (int) Math.min(tx.rows.length, played < 0 ? 0 : played / tx.symbolMs + 1);
        int top = tx.split ? half : 0;
        for (int line = 0; line < half && line < shown; line++) {
            float[] row = tx.rows[shown - 1 - line];
            for (int bin = 0; bin < row.length; bin++) {
                float level = row[bin];
                if (level < 0.05f) continue;
                float hz = tx.lowHz + bin * tx.stepHz + tx.dialOffsetHz;
                sentPaint.setColor(waterfallColor(level));
                canvas.drawRect(pixelsPerHz * hz, top + line, pixelsPerHz * (hz + tx.stepHz), top + line + 1, sentPaint);
            }
        }
    }

    /** Dark blue through cyan to white, as on the waterfall. */
    private static int waterfallColor(float level) {
        if (level < 0.5f) {
            float t = level * 2;
            return Color.rgb(0, Math.round(255 * t), Math.round(128 + 127 * t));
        }
        float t = (level - 0.5f) * 2;
        return Color.rgb(Math.round(255 * t), 255, 255);
    }

    private static float x(float pixelsPerHz, long hz) {
        return pixelsPerHz * hz;
    }

    public void setRadioPanel(radio.yl3ask.ft8yl.RadioPanelController.RadioPanelState panel) {
        radioPanel = panel;
        invalidate();
    }

    public void setFreq(int freq) {
        this.freq = freq;
        this.postInvalidate();
    }
}
