package radio.yl3ask.ft8yl.ui;

import android.content.Context;

/** A list adapter whose rows stand under headings, such as decodes by slot and contacts by day. */
public interface GroupedRows {
    /** True if the row at this position shows its group's heading. */
    boolean startsGroup(int position);

    /** The heading of the group this row belongs to, empty for none. */
    String groupLabel(Context context, int position);
}
