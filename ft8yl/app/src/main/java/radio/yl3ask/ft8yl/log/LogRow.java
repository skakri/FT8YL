package radio.yl3ask.ft8yl.log;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.database.DatabaseWork;

/** The views of one log row under its day's heading, shared by the contacts and callsigns. */
public class LogRow extends RecyclerView.ViewHolder {
    DatabaseWork.Request lookup;
    /** What a swipe slides: the row without the heading. */
    public final View card;
    final TextView day, sent, rcvd, band, time, mode, call, where, status, distance, note;

    LogRow(ViewGroup parent) {
        super(inflate(parent));
        day = itemView.findViewById(R.id.calling_slot_header);
        card = itemView.findViewById(R.id.logRow);
        sent = itemView.findViewById(R.id.logSent);
        rcvd = itemView.findViewById(R.id.logRcvd);
        band = itemView.findViewById(R.id.logBand);
        time = itemView.findViewById(R.id.logTime);
        mode = itemView.findViewById(R.id.logMode);
        call = itemView.findViewById(R.id.logCall);
        where = itemView.findViewById(R.id.logWhere);
        status = itemView.findViewById(R.id.logStatus);
        distance = itemView.findViewById(R.id.logDistance);
        note = itemView.findViewById(R.id.logNote);
    }

    private static View inflate(ViewGroup parent) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        ViewGroup slot = (ViewGroup) inflater.inflate(R.layout.call_list_slot_item, parent, false);
        inflater.inflate(R.layout.log_row, slot, true);
        return slot;
    }

    /** @param heading the day this row opens, or null */
    void show(String heading, String stamp, String bandName, String modeName, boolean manual, boolean lotw) {
        if (lookup != null) lookup.cancel();
        show(day, heading);
        time.setText(LogText.time(stamp));
        band.setText(LogText.band(bandName));
        mode.setText(modeName);
        if (lotw) status.setText(R.string.log_lotw);
        else if (manual) status.setText(R.string.log_confirmed);
        else status.setText("");
    }

    static void show(TextView view, String text) {
        view.setText(text);
        view.setVisibility(text == null || text.isEmpty() ? View.GONE : View.VISIBLE);
    }

    void recycled() {
        if (lookup != null) lookup.cancel();
        lookup = null;
    }
}
