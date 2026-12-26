package radio.yl3ask.ft8yl.ui;

import android.os.Handler;
import android.os.Looper;
import android.view.View;

import com.google.android.material.snackbar.BaseTransientBottomBar;
import com.google.android.material.snackbar.Snackbar;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.function.Predicate;

/** Displays one app notice at a time in the active screen. */
public final class ToastMessage {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final int MAX_PENDING = 3;
    private static final int NOTICE_MS = 3500;
    private static final int FREQUENCY_MS = 1900;

    // All presentation and queue state is confined to the main thread.
    private static final ArrayDeque<String> pending = new ArrayDeque<>();
    private static WeakReference<View> host = new WeakReference<>(null);
    private static WeakReference<View> anchor = new WeakReference<>(null);
    private static Snackbar visible;
    private static String visibleMessage;
    private static boolean visibleFrequency;
    private static boolean dismissing;
    private static Predicate<String> txStrip;

    private ToastMessage() { }

    public static void attach(View root, View bottomNavigation) { attach(root, bottomNavigation, null); }

    /** {@code strip} shows a transmit notice in the open transmit controls, or returns false. */
    public static void attach(View root, View bottomNavigation, Predicate<String> strip) {
        onMain(() -> {
            if (host.get() == root) return;
            reset();
            txStrip = strip;
            host = new WeakReference<>(root);
            anchor = new WeakReference<>(bottomNavigation);
            root.post(() -> {
                if (host.get() == root && visible == null) showNext();
            });
        });
    }

    public static void detach(View root) {
        onMain(() -> {
            if (host.get() != root) return;
            reset();
            txStrip = null;
            host.clear();
            anchor.clear();
        });
    }

    /** Whether a notice would be seen now. Main thread. */
    public static boolean onScreen() { return host.get() != null; }

    /** A notice about calling: inside the transmit controls while they are open, else like any other. */
    public static void showTx(String message) {
        onMain(() -> {
            if (txStrip == null || !txStrip.test(message)) show(message);
        });
    }

    public static void show(String message) { show(message, false); }

    public static void show(String message, boolean replace) {
        if (message == null || message.trim().isEmpty()) return;
        onMain(() -> {
            if (host.get() == null) return;
            if (replace) pending.clear();
            if (!visibleFrequency && !dismissing && message.equals(visibleMessage)) return;
            if (!pending.contains(message)) {
                if (pending.size() >= MAX_PENDING) pending.removeFirst();
                pending.addLast(message);
            }
            if (visible == null) showNext();
            else if (replace || visibleFrequency) dismissVisible();
        });
    }

    public static void showFrequency(String message) {
        onMain(() -> {
            if (dismissing || !pending.isEmpty() || (visible != null && !visibleFrequency)) return;
            if (visible == null) present(message, true);
            else {
                visibleMessage = message;
                visible.setText(message).show();
            }
        });
    }

    public static void clearFrequency() {
        onMain(() -> {
            if (visibleFrequency) dismissVisible();
        });
    }

    private static void dismissVisible() {
        if (visible == null || dismissing) return;
        dismissing = true;
        visible.dismiss();
    }

    private static void showNext() {
        View root = host.get();
        if (root == null || !root.isAttachedToWindow()) return;
        String next = pending.pollFirst();
        if (next != null) present(next, false);
    }

    /** As wide as its text, centred at the bottom, instead of a bar across the screen. */
    private static void wrapWidth(View view) {
        android.view.ViewGroup.LayoutParams params = view.getLayoutParams();
        params.width = android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
        int gravity = android.view.Gravity.BOTTOM | android.view.Gravity.CENTER_HORIZONTAL;
        if (params instanceof android.widget.FrameLayout.LayoutParams) {
            ((android.widget.FrameLayout.LayoutParams) params).gravity = gravity;
        } else if (params instanceof androidx.coordinatorlayout.widget.CoordinatorLayout.LayoutParams) {
            ((androidx.coordinatorlayout.widget.CoordinatorLayout.LayoutParams) params).gravity = gravity;
        }
        view.setLayoutParams(params);
    }

    private static void present(String message, boolean frequency) {
        View root = host.get();
        if (root == null || !root.isAttachedToWindow()) return;
        Snackbar notice = Snackbar.make(root, message, frequency ? FREQUENCY_MS : NOTICE_MS);
        notice.setAnimationMode(BaseTransientBottomBar.ANIMATION_MODE_FADE);
        notice.setBackgroundTint(0xff26343d);
        notice.setTextColor(0xfff0f5f7);
        notice.setTextMaxLines(4);
        notice.getView().setOnClickListener(v -> notice.dismiss());
        wrapWidth(notice.getView());
        View bottomNavigation = anchor.get();
        if (bottomNavigation != null && bottomNavigation.isShown()) notice.setAnchorView(bottomNavigation);
        notice.addCallback(new Snackbar.Callback() {
            @Override public void onDismissed(Snackbar dismissed, int event) {
                if (visible != dismissed) return;
                visible = null;
                visibleMessage = null;
                visibleFrequency = false;
                dismissing = false;
                showNext();
            }
        });
        visible = notice;
        visibleMessage = message;
        visibleFrequency = frequency;
        notice.show();
    }

    private static void reset() {
        pending.clear();
        Snackbar old = visible;
        visible = null;
        visibleMessage = null;
        visibleFrequency = false;
        dismissing = false;
        if (old != null) old.dismiss();
    }

    private static void onMain(Runnable operation) {
        if (Looper.myLooper() == MAIN.getLooper()) operation.run();
        else MAIN.post(operation);
    }
}
