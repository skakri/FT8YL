package radio.yl3ask.ft8yl.log;

import static radio.yl3ask.ft8yl.AppContext.preferences;
/**
 * List of worked callsigns in the log
 * @author BGY70Z
 * @date 2023-03-20
 */

import android.annotation.SuppressLint;
import android.content.Context;
import android.view.ContextMenu;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.maidenhead.MaidenheadGrid;
import radio.yl3ask.ft8yl.ui.GroupedRows;

import java.util.ArrayList;

public class LogCallsignAdapter extends RecyclerView.Adapter<LogCallsignAdapter.LogCallsignItemHolder> implements GroupedRows {
    //private ArrayList<QSLCallsignRecord> callsignRecords=new ArrayList<>();
    private final MainViewModel mainViewModel;
    private final Context context;

    public LogCallsignAdapter(Context context,MainViewModel mainViewModel) {
        this.mainViewModel = mainViewModel;
        this.context=context;
    }

    @NonNull
    @Override
    public LogCallsignItemHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new LogCallsignItemHolder(parent);
    }

    @Override public boolean startsGroup(int position) {
        return LogText.startsDay(getRecord(position).getLastTime(),
                position == 0 ? null : getRecord(position - 1).getLastTime());
    }

    @Override public String groupLabel(Context context, int position) {
        String day = LogText.day(getRecord(position).getLastTime(), LogText.thisYear());
        return day.isEmpty() ? "" : context.getString(R.string.log_last_time, day);
    }

    /**
     * Get a record
     * @param position position
     * @return record
     */
    public QSLCallsignRecord getRecord(int position){
        return mainViewModel.callsignRecords.get(position);
    }
    /**
     * Return the query results
     * @param records records
     */
    @SuppressLint("NotifyDataSetChanged")
    public void setQSLCallsignList(ArrayList<QSLCallsignRecord> records){
        int shown = mainViewModel.callsignRecords.size();
        mainViewModel.callsignRecords.addAll(records);
        // A further page must not redraw the rows being scrolled.
        if (shown == 0) notifyDataSetChanged();
        else notifyItemRangeInserted(shown, records.size());
    }

    /**
     * Clear records
     */
    public void clearRecords(){
        mainViewModel.callsignRecords.clear();
    }

    @Override
    public void onBindViewHolder(@NonNull LogCallsignItemHolder holder, int position) {
        QSLCallsignRecord record = holder.record = getRecord(position);
        holder.show(startsGroup(position) ? groupLabel(context, position) : null,
                record.getLastTime(), record.getBand(), record.getMode(), record.isQSL, record.isLotW_QSL);
        holder.call.setText(LogText.join(record.getCallsign(), record.getGrid()));
        holder.distance.setText(MaidenheadGrid.getDistStr(preferences().myMaidenheadGrid, record.getGrid()));
        holder.where.setText(LogText.join(record.where, record.dxccStr));
        if (record.where == null) {
            holder.lookup = GeneralVariables.callsignDatabase.getCallsignInformation(
                    record.getCallsign(), info -> {
                        if (holder.getAdapterPosition() == RecyclerView.NO_POSITION) return;
                        record.where = info.CountryNameEn;
                        record.dxccStr = context.getString(R.string.log_zones, info.CQZone, info.ITUZone);
                        holder.where.setText(LogText.join(record.where, record.dxccStr));
                    });
        }
    }

    @Override
    public void onViewRecycled(@NonNull LogCallsignItemHolder holder) {
        holder.recycled();
    }

    @Override
    public int getItemCount() {
        return mainViewModel.callsignRecords.size();
    }

    static class LogCallsignItemHolder extends LogRow {
        QSLCallsignRecord record;

        LogCallsignItemHolder(@NonNull ViewGroup parent) {
            super(parent);
            card.setOnCreateContextMenuListener(new View.OnCreateContextMenuListener() {
                @Override
                public void onCreateContextMenu(ContextMenu contextMenu, View view
                        , ContextMenu.ContextMenuInfo contextMenuInfo) {
                    view.setTag(record);
                    contextMenu.add(0,2,0
                            ,String.format(GeneralVariables.getStringFromResource(R.string.qsl_qrz_confirmation_s)
                                    ,record.getCallsign())).setActionView(view);
                }
            });
        }
    }
}
