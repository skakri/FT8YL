package radio.yl3ask.ft8yl.ui;

import android.content.Context;
import android.view.View;
import android.view.Window;
import androidx.activity.ComponentDialog;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

abstract class DeviceSelectionDialog extends ComponentDialog {
    DeviceSelectionDialog(Context context) { super(context); }

    protected final void configureList(RecyclerView list, View moreBelow, View moreAbove) {
        list.setLayoutManager(new LinearLayoutManager(getContext()));
        Runnable refresh = () -> {
            moreBelow.setVisibility(list.canScrollVertically(1) ? View.VISIBLE : View.GONE);
            moreAbove.setVisibility(list.canScrollVertically(-1) ? View.VISIBLE : View.GONE);
        };
        list.addOnLayoutChangeListener((v, l, t, r, b, pl, pt, pr, pb) -> refresh.run());
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrolled(RecyclerView view, int dx, int dy) { refresh.run(); }
        });
    }

    @Override public void show() {
        super.show();
        Window window = getWindow();
        android.util.DisplayMetrics screen = getContext().getResources().getDisplayMetrics();
        boolean landscape = screen.widthPixels > screen.heightPixels;
        window.setLayout((int) (screen.widthPixels * (landscape ? .6 : .8)),
                (int) (screen.heightPixels * (landscape ? .6 : .5)));
    }
}
