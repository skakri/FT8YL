package radio.yl3ask.ft8yl.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.view.View;

import androidx.core.content.ContextCompat;

import radio.yl3ask.ft8yl.R;

/** The background and icon a swiped row uncovers, the same in every list. */
public enum SwipeActionRenderer {
    CALL(R.drawable.lucide_send_alert, R.color.ui_accent, R.color.ui_on_accent),
    CONFIRM(R.drawable.lucide_list_checks, R.color.ui_accent, R.color.ui_on_accent),
    HIDE(R.drawable.lucide_eye_off, R.color.ui_selected_surface, R.color.ui_icon),
    DELETE(R.drawable.lucide_trash_2, R.color.m3_error_container, R.color.m3_on_error_container);

    private final int icon, background, tint;

    SwipeActionRenderer(int icon, int background, int tint) {
        this.icon = icon;
        this.background = background;
        this.tint = tint;
    }

    /** Covers only {@code card}, the row itself or a child of it that slides with it. */
    public void draw(Canvas canvas, Context context, View row, View card, float dX) {
        if (dX == 0) return;
        boolean fromLeft = dX > 0;
        int top = row.getTop() + (card == row ? 0 : card.getTop());
        int bottom = top + card.getHeight();
        int left = fromLeft ? row.getLeft() : row.getRight() + (int) dX;
        int right = fromLeft ? row.getLeft() + (int) dX : row.getRight();
        Paint paint = new Paint();
        paint.setColor(ContextCompat.getColor(context, background));
        canvas.drawRect(left, top, right, bottom, paint);

        float density = context.getResources().getDisplayMetrics().density;
        int size = Math.min((int) (20 * density), card.getHeight() - (int) (4 * density));
        int margin = (int) (16 * density);
        // Only draw the icon once the row has moved far enough to show it whole.
        if (Math.abs(dX) <= margin + size) return;
        Drawable image = ContextCompat.getDrawable(context, icon);
        if (image == null) return;
        image = image.mutate();
        image.setTint(ContextCompat.getColor(context, tint));
        int iconTop = top + (card.getHeight() - size) / 2;
        int iconLeft = fromLeft ? row.getLeft() + margin : row.getRight() - margin - size;
        image.setBounds(iconLeft, iconTop, iconLeft + size, iconTop + size);
        image.draw(canvas);
    }
}
