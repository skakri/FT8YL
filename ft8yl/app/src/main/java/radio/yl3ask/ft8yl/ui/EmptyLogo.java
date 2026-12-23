package radio.yl3ask.ft8yl.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.Objects;
import java.util.function.BooleanSupplier;

import radio.yl3ask.ft8yl.R;

/** The logo in one faint colour, in the middle of a list or waterfall with nothing in it yet. */
public final class EmptyLogo extends RecyclerView.ItemDecoration {
    /** The drawing keeps the launcher's margins: the logo itself is about half as high. */
    private static final int SIZE_DP = 200;
    /** Any smaller and the weave would blur. */
    private static final int MIN_SIZE_DP = 64;

    private final Drawable logo;
    private final BooleanSupplier ready;
    private final float density;

    EmptyLogo(Context context, int color, BooleanSupplier ready) {
        logo = Objects.requireNonNull(context.getDrawable(R.drawable.ft8yl_launcher)).mutate();
        logo.setTint(color);
        this.ready = ready;
        density = context.getResources().getDisplayMetrics().density;
    }

    /** Shows it in {@code list} while that has no rows and {@code ready} says none are being loaded. */
    public static void behind(RecyclerView list, BooleanSupplier ready) {
        list.addItemDecoration(new EmptyLogo(list.getContext(),
                list.getContext().getColor(R.color.ui_empty_logo), ready));
    }

    void draw(Canvas canvas, int width, int height) {
        int size = Math.min(Math.round(SIZE_DP * density), Math.min(width, height));
        if (size < MIN_SIZE_DP * density) return;
        int left = (width - size) / 2, top = (height - size) / 2;
        logo.setBounds(left, top, left + size, top + size);
        logo.draw(canvas);
    }

    @Override
    public void onDraw(@NonNull Canvas canvas, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
        if (state.getItemCount() == 0 && ready.getAsBoolean()) draw(canvas, parent.getWidth(), parent.getHeight());
    }
}
