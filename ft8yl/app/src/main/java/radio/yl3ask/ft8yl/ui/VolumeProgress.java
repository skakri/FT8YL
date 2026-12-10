package radio.yl3ask.ft8yl.ui;
/**
 * Custom view for audio level.
 * @author BGY70Z
 * @date 2023-03-20
 */

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

public class VolumeProgress extends View {
    private Paint mRadarPaint;
    private Paint mValuePaint;

    private Path mLinePath;//outer container shape
    private Path mValuePath;//inner fill shape
    private float mPercent=0.45f;
    private int width,high;

    private int radarColor=Color.WHITE;
    private int valueColor=Color.WHITE;
    private int alarmColor=Color.RED;
    private float alarmValue=0.5f;

    public VolumeProgress(Context context) {
        super(context);
    }

    public VolumeProgress(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public VolumeProgress(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    private int dpToPixel(int dp) {
        return (int) (dp * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        width=w;
        high=h;
        postInvalidate();
        super.onSizeChanged(w, h, oldw, oldh);
    }

    public void setPercent(float percent) {
        mPercent = percent;

        init();
        invalidate();
    }

    public void init() {
        //Draw the outer container
        mRadarPaint = new Paint();
        mRadarPaint.setAntiAlias(true);
        mRadarPaint.setStrokeWidth(dpToPixel(2));
        mRadarPaint.setStyle(Paint.Style.STROKE);
        mRadarPaint.setColor(radarColor);

        //Draw the fill
        mValuePaint = new Paint();
        mValuePaint.setStrokeWidth(dpToPixel(2));
        mValuePaint.setStyle(Paint.Style.FILL_AND_STROKE);


        //Draw the outer container path
        mLinePath = new Path();
        mValuePath = new Path();

    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        //Draw the outer container
        drawLines(canvas);
        //Draw the inner fill
        drawRegion(canvas,mPercent);
    }

    //Draw the outer container, clockwise, O-A-B-C
    public void drawLines(Canvas canvas) {
        mRadarPaint.setColor(radarColor);
        mLinePath.reset();

        float xa = 0;//(float) (mCenterX + width);
        float ya = 0;//(float) (mCenterY);
        mLinePath.moveTo(xa,ya);

        float xb = width;
        float yb = high;
        mLinePath.lineTo(xb, yb);

        float xc =0;
        float yc = high;
        mLinePath.lineTo(xc, yc);

        mLinePath.close();
        canvas.drawPath(mLinePath, mRadarPaint);
    }

    //Draw the overlay, clockwise, O-Q-P-C
    public void drawRegion(Canvas canvas, float percent) {
        if (alarmValue>mPercent) {
            mValuePaint.setColor(valueColor);
        }else {
            mValuePaint.setColor(alarmColor);
        }

        //Intersect lines CB and QH to get point P,
        //where H = (B's Y, Q's X), i.e. on the extension of QP
       float xa=(1f-percent)*width;
       float ya=(1f-percent)*high;
       float xb=width;
       float yb=high;
       float xc=(1f-percent)*width;
       float yc=high;

        mValuePath.moveTo(xa, ya);
        mValuePath.lineTo(xb, yb);
        mValuePath.lineTo(xc, yc);


        mValuePath.close();
        canvas.drawPath(mValuePath, mValuePaint);
    }

    //Intersection point of two lines

    public void setRadarColor(int radarColor) {
        this.radarColor = radarColor;
    }

    public void setValueColor(int valueColor) {
        this.valueColor = valueColor;
    }

    public void setAlarmValue(float alarmValue) {
        this.alarmValue = alarmValue;
    }
}
