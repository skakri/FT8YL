package radio.yl3ask.ft8yl.ui;

import android.graphics.Canvas;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import radio.yl3ask.ft8yl.R;

/**
 * Keeps the heading of the topmost visible row pinned to the top of a list while scrolling. The
 * next group's heading pushes it up as it arrives, so it never covers another one.
 */
final class GroupHeaderDecoration extends RecyclerView.ItemDecoration {
    private TextView header;
    private String shownLabel;

    @Override
    public void onDrawOver(@NonNull Canvas canvas, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
        if (parent.getChildCount() == 0 || !(parent.getAdapter() instanceof GroupedRows)) return;
        GroupedRows rows = (GroupedRows) parent.getAdapter();
        View first = parent.getChildAt(0);
        int position = parent.getChildAdapterPosition(first);
        if (position == RecyclerView.NO_POSITION) return;
        // The row's own header is fully on screen: nothing to pin.
        if (first.getTop() >= 0 && rows.startsGroup(position)) return;
        String label = rows.groupLabel(parent.getContext(), position);
        if (label.isEmpty()) return;

        TextView view = header(parent);
        if (!label.equals(shownLabel) || view.getWidth() != parent.getWidth()) {
            shownLabel = label;
            view.setText(label);
            view.measure(View.MeasureSpec.makeMeasureSpec(parent.getWidth(), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
        }

        int offset = 0;
        for (int i = 1; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            int childPosition = parent.getChildAdapterPosition(child);
            if (childPosition == RecyclerView.NO_POSITION || !rows.startsGroup(childPosition)) continue;
            if (child.getTop() < view.getHeight()) offset = child.getTop() - view.getHeight();
            break;
        }
        canvas.save();
        canvas.translate(0, offset);
        view.draw(canvas);
        canvas.restore();
    }

    /** A detached copy of the row's header view, so it looks the same in light and dark mode. */
    private TextView header(RecyclerView parent) {
        if (header == null) {
            View slot = LayoutInflater.from(parent.getContext()).inflate(R.layout.call_list_slot_item, parent, false);
            header = slot.findViewById(R.id.calling_slot_header);
            ((android.view.ViewGroup) slot).removeView(header);
        }
        return header;
    }
}
