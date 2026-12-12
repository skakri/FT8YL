package radio.yl3ask.ft8yl.ui;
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

import radio.yl3ask.ft8yl.GeneralVariables;

public class RulerFrequencyView extends View {
    private static final String TAG = "RulerFrequencyView";
    private int rulerWidth = getWidth();
    private int freq = 1000;
    private int spanHz = 3000;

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
        if (radio.yl3ask.ft8yl.GeneralVariables.phoneMode) return;
        Rect mark = new Rect();
        paint.setColor(0xffff0000);
        mark.top = 1;
        mark.left = Math.round(pixelsPerHz * (freq - 50));
        mark.right = Math.round(pixelsPerHz * (freq + 50));
        mark.bottom = (int) (mark.top + 3*getResources().getDisplayMetrics().density);
        canvas.drawRect(mark, paint);
		
		
		
		
		// === Semi-transparent green safe zone ===
        Paint zonePaint = new Paint();
        zonePaint.setColor(Color.GREEN);
        zonePaint.setAlpha(60);  // semi-transparent (0-255)
        zonePaint.setStyle(Paint.Style.FILL);

        boolean isFT4 = GeneralVariables.isFT4; // current mode

        //int safeStartHz   = isFT4 ? 1200 : 1000;
        //int safeEndHz   = isFT4 ? 1800 : 2000;
		
		//int safeEndHz = isFT4 ? 400 : 200;
        //int safeEndHz   = isFT4 ? 2200 : 2500;
		
		int safeStartHz = isFT4 ? 1200 : 1000;
        int safeEndHz   = isFT4 ? 1800 : 2000;

        int cautionStartHz = isFT4 ? 400 : 400;
        int cautionEndHz   = isFT4 ? 2600 : 2600;
		
		
		
		
		
        // === Hz -> screen coordinates ===
        int safeStartX = Math.round(pixelsPerHz * safeStartHz);
        int safeEndX   = Math.round(pixelsPerHz * safeEndHz);
        int cautionStartX = Math.round(pixelsPerHz * cautionStartHz);
        int cautionEndX   = Math.round(pixelsPerHz * cautionEndHz);
		
		// === Yellow semi-transparent outer warning zones ===
        Paint cautionPaint = new Paint();
        cautionPaint.setColor(Color.YELLOW);
        cautionPaint.setAlpha(45);
        cautionPaint.setStyle(Paint.Style.FILL);

        // Left zone
        Rect leftCaution = new Rect(cautionStartX, 0, safeStartX, getHeight());
        canvas.drawRect(leftCaution, cautionPaint);
        // Right zone
        Rect rightCaution = new Rect(safeEndX, 0, cautionEndX, getHeight());
        canvas.drawRect(rightCaution, cautionPaint);

        // === Green safe zone in the middle ===
        Paint safePaint = new Paint();
        safePaint.setColor(Color.GREEN);
        safePaint.setAlpha(70);
        safePaint.setStyle(Paint.Style.FILL);
        Rect safeZone = new Rect(safeStartX, 0, safeEndX, getHeight());
        canvas.drawRect(safeZone, safePaint);
		
		
		

    }

    public void setFreq(int freq) {
        this.freq = freq;
        this.postInvalidate();
    }
}
