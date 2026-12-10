package radio.yl3ask.ft8yl.ui;
/**
 * RadioGroup that wraps its children onto new lines
 * The stock RadioGroup cannot wrap RadioButtons when the layout is too narrow; this one can
 * @author BGY70Z
 * @date 2023-08-30
 */
import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.RadioGroup;

public class RadioGroupFt8cn extends RadioGroup {
    public RadioGroupFt8cn(Context context) {
        super(context);
    }

    public RadioGroupFt8cn(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int widthSize = MeasureSpec.getSize(widthMeasureSpec);
        int widthMode = MeasureSpec.getMode(widthMeasureSpec);
        int heightSize = MeasureSpec.getSize(heightMeasureSpec);
        int heightMode = MeasureSpec.getMode(heightMeasureSpec);

        //Measure children via ViewGroup
        measureChildren(widthMeasureSpec, heightMeasureSpec);

        //Max width
        int maxWidth = 0;
        //Accumulated height
        int totalHeight = 0;

        //Accumulated width of the current row
        int lineWidth = 0;
        //Max height of the current row
        int maxLineHeight = 0;
        //Row width and height before wrapping
        int oldHeight;
        int oldWidth;

        int count = getChildCount();
        //Assume widthMode and heightMode are both AT_MOST
        for (int i = 0; i < count; i++) {
            View child = getChildAt(i);
            MarginLayoutParams params = (MarginLayoutParams) child.getLayoutParams();
            //Tallest in this row
            oldHeight = maxLineHeight;
            //Current max width
            oldWidth = maxWidth;

            int deltaX = child.getMeasuredWidth() + params.leftMargin + params.rightMargin;
            if (lineWidth + deltaX + getPaddingLeft() + getPaddingRight() > widthSize) {//wrap: height grows
                //Compare with the max width so far; the current child's width is excluded, hence oldWidth
                maxWidth = Math.max(lineWidth, oldWidth);
                //Reset width
                lineWidth = deltaX;
                //Add height
                totalHeight += oldHeight;
                //Reset row height: this view starts the next row, so the row height is its height plus margin
                maxLineHeight = child.getMeasuredHeight() + params.topMargin + params.bottomMargin;

            } else {
                //No wrap: add width
                lineWidth += deltaX;
                //No wrap: update row max height
                int deltaY = child.getMeasuredHeight() + params.topMargin + params.bottomMargin;
                maxLineHeight = Math.max(maxLineHeight, deltaY);
            }
            if (i == count - 1) {
                //The next row's height was not added above; for the last row, add its max height too
                totalHeight += maxLineHeight;
                //Compare the last row with the widest earlier row
                maxWidth = Math.max(lineWidth, oldWidth);
            }
        }

        //Add the container's padding
        maxWidth += getPaddingLeft() + getPaddingRight();
        totalHeight += getPaddingTop() + getPaddingBottom();
        setMeasuredDimension(widthMode == MeasureSpec.EXACTLY ? widthSize : maxWidth,
                heightMode == MeasureSpec.EXACTLY ? heightSize : totalHeight);

    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int count = getChildCount();
        //pre is the accumulated position of all previous children
        int preLeft = getPaddingLeft();
        int preTop = getPaddingTop();
        //Max height of each row
        int maxHeight = 0;
        for (int i = 0; i < count; i++) {
            View child = getChildAt(i);
            MarginLayoutParams params = (MarginLayoutParams) child.getLayoutParams();
            //r-l is the container width. Wrap when the children's accumulated width exceeds it.
            if (preLeft + params.leftMargin + child.getMeasuredWidth() + params.rightMargin + getPaddingRight() > (r - l)) {
                //Reset
                preLeft = getPaddingLeft();
                //Use the tallest child's height
                preTop = preTop + maxHeight;
                maxHeight = getChildAt(i).getMeasuredHeight() + params.topMargin + params.bottomMargin;
            } else { //no wrap: compute max height
                maxHeight = Math.max(maxHeight, child.getMeasuredHeight() + params.topMargin + params.bottomMargin);
            }
            //left coordinate
            int left = preLeft + params.leftMargin;
            //top coordinate
            int top = preTop + params.topMargin;
            int right = left + child.getMeasuredWidth();
            int bottom = top + child.getMeasuredHeight();
            //Lay out the child
            child.layout(left, top, right, bottom);
            //preLeft after layout
            preLeft += params.leftMargin + child.getMeasuredWidth() + params.rightMargin;

        }


    }
}