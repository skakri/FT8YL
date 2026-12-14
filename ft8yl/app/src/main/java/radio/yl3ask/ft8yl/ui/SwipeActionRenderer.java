package radio.yl3ask.ft8yl.ui;

import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.view.View;

public final class SwipeActionRenderer {
    private SwipeActionRenderer() {}

    public static void draw(Canvas canvas, View row, float dx, Drawable background, Drawable icon) {
        if (dx == 0 || icon == null) return;
        int inset = (row.getHeight() - icon.getIntrinsicHeight()) / 2;
        int edge = dx > 0 ? row.getLeft() : row.getRight();
        int end = edge + (int) dx;
        background.setBounds(Math.min(edge, end), row.getTop(), Math.max(edge, end), row.getBottom());
        int left = dx > 0 ? edge + inset : edge - inset - icon.getIntrinsicWidth();
        int top = row.getTop() + inset;
        icon.setBounds(left, top, left + icon.getIntrinsicWidth(), top + icon.getIntrinsicHeight());
        background.draw(canvas);
        icon.draw(canvas);
    }
}
