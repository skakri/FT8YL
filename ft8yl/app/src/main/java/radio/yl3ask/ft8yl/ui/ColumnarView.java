package radio.yl3ask.ft8yl.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

import radio.yl3ask.ft8yl.spectrum.SpectrumListener;

/** Live signal strength for the same frequency range shown by the waterfall. */
public class ColumnarView extends View {
    private final Paint fill = new Paint();
    private final Paint peakPaint = new Paint();
    private final Paint touchPaint = new Paint();
    private final Path spectrum = new Path();
    private final Path peaks = new Path();
    private int[] columns = new int[0];
    private float[] peakY = new float[0];
    private boolean showPeaks;
    private long previousPeakTime;
    private int touchX = -1;
    private int spanHz = SpectrumListener.DISPLAY_MAX_HZ;
    private int sideband;
    /** While transmitting there is no receive spectrum; show what we send instead. */
    private String transmitText;
    private final Paint txLabelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public ColumnarView(Context context, AttributeSet attrs) {
        super(context, attrs);
        peakPaint.setColor(Color.CYAN);
        peakPaint.setStyle(Paint.Style.STROKE);
        peakPaint.setStrokeWidth(1);
        touchPaint.setColor(Color.CYAN);
        touchPaint.setStrokeWidth(2);
        float density = getResources().getDisplayMetrics().scaledDensity;
        txLabelPaint.setColor(Color.CYAN); // matches the spectrum; the view is always on black
        txLabelPaint.setTextAlign(Paint.Align.CENTER);
        txLabelPaint.setTextSize(12 * density);
        txLabelPaint.setFakeBoldText(true);
        txTextPaint.setColor(Color.WHITE);
        txTextPaint.setTextAlign(Paint.Align.CENTER);
        txTextPaint.setTextSize(16 * density);
    }

    public void setTransmitText(String text) {
        if (java.util.Objects.equals(text, transmitText)) return;
        transmitText = text;
        invalidate();
    }

    public void setShowBlock(boolean show) {
        showPeaks = show;
        invalidate();
    }

    public void setWaveData(SpectrumListener.Frame frame) {
        if (frame == null || spanHz != frame.spanHz || sideband != frame.receiveSideband) {
            java.util.Arrays.fill(peakY, getHeight());
            touchX = -1;
        }
        if (frame != null) {
            spanHz = frame.spanHz;
            sideband = frame.receiveSideband;
        }
        int[] bins = frame == null ? null : frame.bins;
        spectrum.rewind();
        peaks.rewind();
        int width = columns.length;
        if (bins != null && bins.length > 0 && width > 0) {
            SpectrumListener.resample(bins, columns);
            float height = getHeight();
            float scale = height * 0.95f / 255f;
            long now = android.os.SystemClock.elapsedRealtime();
            float peakFall = 5f * (now - previousPeakTime) / 160f;
            previousPeakTime = now;
            spectrum.moveTo(0, height);
            for (int x = 0; x < width; x++) {
                float y = height - Math.max(0, Math.min(255, columns[x])) * scale;
                spectrum.lineTo(x, y);
                if (showPeaks) {
                    peakY[x] = Math.min(y, peakY[x] + peakFall);
                    if (x == 0) {
                        peaks.moveTo(x, peakY[x]);
                    } else {
                        peaks.lineTo(x, peakY[x]);
                    }
                }
            }
            spectrum.lineTo(getWidth(), height);
            spectrum.close();
        }
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        columns = new int[w];
        peakY = new float[w];
        java.util.Arrays.fill(peakY, h);
        spectrum.rewind();
        peaks.rewind();
        if (h > 0) {
            fill.setShader(new LinearGradient(0, 0, 0, h, Color.CYAN, Color.BLUE, Shader.TileMode.CLAMP));
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (transmitText != null) {
            float x = getWidth() / 2f, y = getHeight() / 2f;
            canvas.drawText("TRANSMITTING", x, y - txTextPaint.getTextSize() * 0.6f, txLabelPaint);
            canvas.drawText(transmitText, x, y + txTextPaint.getTextSize() * 0.7f, txTextPaint);
            return;
        }
        canvas.drawPath(spectrum, fill);
        if (showPeaks) {
            canvas.drawPath(peaks, peakPaint);
        }
        if (touchX > 0) {
            canvas.drawLine(touchX, 0, touchX, getHeight(), touchPaint);
        }
    }

    public void showFrequencyGuide(int hz) {
        touchX = hz > 0 ? Math.round(hz * (float) getWidth() / spanHz) : -1;
        invalidate();
    }
}
