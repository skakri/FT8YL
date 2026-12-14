package radio.yl3ask.ft8yl.ui;

import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;
import radio.yl3ask.ft8yl.R;

abstract class TextChoiceAdapter extends BaseAdapter {
    abstract String label(int position);
    boolean centered() { return false; }
    @Override public long getItemId(int position) { return position; }

    @Override public View getView(int position, View recycled, ViewGroup parent) {
        TextView row = recycled instanceof TextView ? (TextView) recycled :
                (TextView) LayoutInflater.from(parent.getContext()).inflate(R.layout.choice_spinner_item, parent, false);
        row.setGravity(centered() ? Gravity.CENTER : Gravity.START | Gravity.CENTER_VERTICAL);
        row.setText(label(position));
        return row;
    }
}
